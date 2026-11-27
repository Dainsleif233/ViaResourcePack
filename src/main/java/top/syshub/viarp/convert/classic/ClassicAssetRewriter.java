/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package top.syshub.viarp.convert.classic;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 经典格式（2–13）共用的模型、方块状态、声音与命名空间资源 ID 改写辅助。 */
final class ClassicAssetRewriter {

    private ClassicAssetRewriter() {
    }

    static void rewriteAssets(UpgradeWorkspace workspace, int edge, UnaryOperator<String> modelId,
                              UnaryOperator<String> textureId, UnaryOperator<String> stateModelId,
                              UnaryOperator<String> translation, boolean lowercaseSound) throws IOException {
        List<String> assets = workspace.files();
        Set<String> files = lowercaseSound ? new java.util.HashSet<String>(assets) : null;
        for (String file : assets) {
            boolean model = isAsset(file, "/models/", ".json");
            boolean state = isAsset(file, "/blockstates/", ".json")
                    && (edge != 4 || !ClassicBlockStates.handles(file));
            boolean sound = file.startsWith("assets/") && file.equals("assets/" + namespace(file) + "/sounds.json");
            if (!model && !state && !sound) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "格式 " + edge);
            if (root == null) {
                continue;
            }
            boolean changed;
            if (model) {
                changed = rewriteModel(root, modelId, textureId);
            } else if (state) {
                changed = rewriteState(root, stateModelId);
            } else {
                changed = rewriteSounds(workspace, edge, file, root, files, translation, lowercaseSound);
            }
            if (changed) {
                workspace.writeText(file, Json.write(root));
            }
        }
    }

    static boolean rewriteModel(Map<String, Object> root, UnaryOperator<String> modelId,
                                UnaryOperator<String> textureId) {
        boolean changed = rewriteValue(root, "parent", modelId);
        Map<String, Object> textures = JsonAccess.object(root.get("textures"));
        if (textures != null) {
            for (String key : textures.keySet()) {
                changed |= rewriteValue(textures, key, textureId);
            }
        }
        if (root.get("overrides") instanceof List) {
            for (Object value : (List<?>) root.get("overrides")) {
                changed |= rewriteValue(JsonAccess.object(value), "model", modelId);
            }
        }
        if (root.get("elements") instanceof List) {
            for (Object value : (List<?>) root.get("elements")) {
                Map<String, Object> element = JsonAccess.object(value);
                Map<String, Object> faces = element == null ? null : JsonAccess.object(element.get("faces"));
                if (faces != null) {
                    for (Object face : faces.values()) {
                        changed |= rewriteValue(JsonAccess.object(face), "texture", textureId);
                    }
                }
            }
        }
        return changed;
    }

    static boolean rewriteState(Map<String, Object> root, UnaryOperator<String> modelId) {
        boolean changed = false;
        Map<String, Object> variants = JsonAccess.object(root.get("variants"));
        if (variants != null) {
            for (Object entry : variants.values()) {
                changed |= rewriteStateModels(entry, modelId);
            }
        }
        if (root.get("multipart") instanceof List) {
            for (Object entry : (List<?>) root.get("multipart")) {
                Map<String, Object> part = JsonAccess.object(entry);
                if (part != null) {
                    changed |= rewriteStateModels(part.get("apply"), modelId);
                }
            }
        }
        return changed;
    }

    private static boolean rewriteStateModels(Object value, UnaryOperator<String> modelId) {
        if (!(value instanceof List)) {
            return rewriteValue(JsonAccess.object(value), "model", modelId);
        }
        boolean changed = false;
        for (Object model : (List<?>) value) {
            changed |= rewriteValue(JsonAccess.object(model), "model", modelId);
        }
        return changed;
    }

    private static boolean rewriteSounds(UpgradeWorkspace workspace, int edge, String file,
                                         Map<String, Object> root, Set<String> files,
                                         UnaryOperator<String> translation, boolean lowercase) {
        String namespace = namespace(file);
        Map<String, Object> previousKeys = new LinkedHashMap<String, Object>(root);
        boolean changed = lowercase && renameKeys(workspace, edge, file, root,
                id -> id.matches("[A-Za-z0-9_./-]+") ? UpgradeWorkspace.fold(id) : id);
        for (Object value : root.values()) {
            Map<String, Object> event = JsonAccess.object(value);
            if (event == null) {
                continue;
            }
            if ("minecraft".equals(namespace)) {
                changed |= rewriteValue(event, "subtitle", translation);
            }
            if (lowercase && event.get("sounds") instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> sounds = (List<Object>) event.get("sounds");
                for (int index = 0; index < sounds.size(); index++) {
                    Object sound = sounds.get(index);
                    if (sound instanceof String) {
                        String name = lowerSoundId(workspace, (String) sound, false, namespace, previousKeys, files);
                        if (!name.equals(sound)) {
                            sounds.set(index, name);
                            changed = true;
                        }
                    } else {
                        Map<String, Object> spec = JsonAccess.object(sound);
                        if (spec != null) {
                            boolean isEvent = "event".equals(spec.get("type"));
                            changed |= rewriteValue(spec, "name", id -> lowerSoundId(workspace, id, isEvent, namespace,
                                    previousKeys, files));
                        }
                    }
                }
            }
        }
        return changed;
    }

    private static String lowerSoundId(UpgradeWorkspace workspace, String id, boolean event, String owner,
                                       Map<String, Object> previousKeys, Set<String> files) {
        ResourceId parsed = ResourceId.parse(id);
        if (parsed == null || UpgradeWorkspace.fold(id).equals(id)) {
            return id;
        }
        if (event && owner.equalsIgnoreCase(parsed.namespace) && previousKeys.containsKey(parsed.path)) {
            return UpgradeWorkspace.fold(id);
        }
        return lowercaseId(workspace, id, "sounds/", ".ogg", files);
    }

    static String lowercaseId(UpgradeWorkspace workspace, String id, String folder, String suffix,
                              Set<String> files) {
        ResourceId parsed = ResourceId.parse(id);
        String lower = UpgradeWorkspace.fold(id);
        if (parsed == null || lower.equals(id)) {
            return id;
        }
        if ("minecraft".equals(UpgradeWorkspace.fold(parsed.namespace))
                || files.contains("assets/" + parsed.namespace + "/" + folder + parsed.path + suffix)) {
            return lower;
        }
        workspace.warnFormat(3, id, "该自定义资源引用没有可核对的包内路径；保留原 ID");
        return id;
    }

    static boolean rewriteValue(Map<String, Object> root, String key, UnaryOperator<String> rewrite) {
        Object old = root == null ? null : root.get(key);
        if (!(old instanceof String)) {
            return false;
        }
        String updated = rewrite.apply((String) old);
        if (old.equals(updated)) {
            return false;
        }
        root.put(key, updated);
        return true;
    }

    static boolean renameKeys(UpgradeWorkspace workspace, int edge, String file, Map<String, Object> root,
                              UnaryOperator<String> rewrite) {
        Map<String, Object> mapped = new LinkedHashMap<String, Object>();
        boolean changed = false;
        for (Map.Entry<String, Object> entry : root.entrySet()) {
            String key = rewrite.apply(entry.getKey());
            if (mapped.containsKey(key)) {
                workspace.warnFormat(edge, file, "键归并冲突 " + key + "；保留所有原始键和值");
                return false;
            }
            mapped.put(key, entry.getValue());
            changed |= !entry.getKey().equals(key);
        }
        if (changed) {
            root.clear();
            root.putAll(mapped);
        }
        return changed;
    }

    static void scheduleTextures(Map<String, String> changes, Map<String, String> ids) {
        schedule(changes, UpgradeWorkspace.VANILLA + "textures/", ".png", ids);
        schedule(changes, UpgradeWorkspace.VANILLA + "textures/", ".png.mcmeta", ids);
    }

    static void schedule(Map<String, String> changes, String folder, String suffix, Map<String, String> ids) {
        for (Map.Entry<String, String> id : ids.entrySet()) {
            changes.put(folder + id.getKey() + suffix, folder + id.getValue() + suffix);
        }
    }

    static String replaceVanilla(String id, Map<String, String> rules) {
        ResourceId parsed = ResourceId.parse(id);
        if (parsed == null || !"minecraft".equals(parsed.namespace)) {
            return id;
        }
        return parsed.withPath(rules.getOrDefault(parsed.path, parsed.path));
    }

    static String textureStem(String file, String prefix) {
        String suffix = file.endsWith(".png.mcmeta") ? ".png.mcmeta" : ".png";
        return file.endsWith(suffix) ? file.substring(prefix.length(), file.length() - suffix.length()) : null;
    }

    static boolean isAsset(String file, String group, String suffix) {
        return file.startsWith("assets/") && file.startsWith(group, 7 + namespace(file).length()) && file.endsWith(suffix);
    }

    static String namespace(String file) {
        int end = file.indexOf('/', 7);
        return end == -1 ? "" : file.substring(7, end);
    }

    static final class ResourceId {
        final String namespace;
        final String path;
        private final boolean qualified;

        private ResourceId(String namespace, String path, boolean qualified) {
            this.namespace = namespace;
            this.path = path;
            this.qualified = qualified;
        }

        static ResourceId parse(String value) {
            int colon = value.indexOf(':');
            String namespace = colon == -1 ? "minecraft" : value.substring(0, colon);
            String path = value.substring(colon + 1);
            if (!namespace.matches("[A-Za-z0-9_.-]+") || !path.matches("[A-Za-z0-9/_.-]+")) {
                return null;
            }
            return new ResourceId(namespace, path, colon != -1);
        }

        String withPath(String updated) {
            return qualified ? namespace + ":" + updated : updated;
        }
    }
}
