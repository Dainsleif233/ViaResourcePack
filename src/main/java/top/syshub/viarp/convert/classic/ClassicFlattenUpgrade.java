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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.convert.classic.ClassicAssetRewriter.ResourceId;
import top.syshub.viarp.json.Json;

/** 格式 4（1.13 扁平化）：状态、纹理路径、模型引用与旧 .lang 语言文件升级。 */
final class ClassicFlattenUpgrade {

    private static final String FLAT_TEXTURE_TABLE = "/viarp/migrations/classic/format-4-textures.tsv";
    // 这些别名另以原版模型或语言记录确认，不能用图像同一性筛掉正式版的重绘。
    private static final Map<String, String> FLAT_TEXTURE_EXCEPTIONS = MigrationTables.pairs(
            "blocks/grass_top", "block/grass_block_top",
            "blocks/grass_side", "block/grass_block_side",
            "blocks/grass_side_overlay", "block/grass_block_side_overlay",
            "blocks/grass_side_snowed", "block/grass_block_snow",
            "blocks/planks_oak", "block/oak_planks",
            "blocks/wool_colored_red", "block/red_wool",
            "blocks/water_still", "block/water_still",
            "items/record_13", "item/music_disc_13",
            "items/dye_powder_red", "item/red_dye",
            "item/rose_red", "item/red_dye");
    private static final String FLAT_LANG_TABLE = "/viarp/migrations/classic/format-4-language.tsv";

    private ClassicFlattenUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        ClassicBlockStates.apply(workspace);
        List<String> files = workspace.files();
        Set<String> original = new HashSet<String>(files);
        Map<String, String> changes = new LinkedHashMap<String, String>();
        String textureDirectory = UpgradeWorkspace.VANILLA + "textures/";
        Map<String, String> textures = unambiguousTextureMoves(workspace, original, textureDirectory);
        for (String file : files) {
            if (file.startsWith(textureDirectory)) {
                String stem = ClassicAssetRewriter.textureStem(file, textureDirectory);
                if (stem != null) {
                    String target = textures.get(stem);
                    if (target != null) {
                        changes.put(file, textureDirectory + target + file.substring(textureDirectory.length() + stem.length()));
                    } else if (stem.startsWith("blocks/") || stem.startsWith("items/")) {
                        // 未核对的 vanilla ID 不冒充新旧同名，否则可能绑定到不同对象。
                        workspace.warnFormat(4, file, "未核对原版 flatten 一对一映射；保留文件与原引用，不猜测目标");
                    }
                }
            } else if (file.startsWith(UpgradeWorkspace.VANILLA + "recipes/")) {
                workspace.warnFormat(4, file, "配方已迁入世界数据包；保留原文件，不转换为数据包");
            } else if (file.startsWith(UpgradeWorkspace.VANILLA + "blockstates/") && file.endsWith(".json")
                    && (file.endsWith("/log.json") || file.endsWith("/log2.json"))) {
                workspace.warnFormat(4, file, "旧状态包含多种目标方块；保留文件名和状态条件，不拆分变种");
            }
        }
        workspace.moveFiles(changes);
        Map<String, String> language = MigrationTables.readMappings(FLAT_LANG_TABLE, "[A-Za-z0-9_.-]+", "[a-z0-9_.-]+");
        ClassicAssetRewriter.rewriteAssets(workspace, 4, UnaryOperator.identity(),
                id -> flattenTextureReference(workspace, id, textures),
                id -> flattenStateModel(id, original), id -> language.getOrDefault(id, id), false);
        ClassicModelOverrides.apply(workspace);
        convertLanguages(workspace, language);
    }

    private static Map<String, String> unambiguousTextureMoves(UpgradeWorkspace workspace, Set<String> files,
                                                              String directory) throws IOException {
        Map<String, String> textures = flattenTextureTable();
        Set<String> occupied = workspace.foldedFiles();
        Map<String, Integer> targets = new HashMap<String, Integer>();
        List<String> present = new ArrayList<String>();
        for (Map.Entry<String, String> pair : textures.entrySet()) {
            String source = directory + pair.getKey() + ".png";
            if (files.contains(source) || files.contains(source + ".mcmeta")) {
                present.add(pair.getKey());
                targets.merge(pair.getValue(), 1, Integer::sum);
            }
        }
        for (String id : present) {
            String mapped = textures.get(id);
            String target = directory + mapped + ".png";
            if (targets.get(mapped) > 1 || workspace.isPresent(occupied, target)
                    || workspace.isPresent(occupied, target + ".mcmeta")) {
                workspace.warnFormat(4, id, "多个旧来源或已有目标纹理/侧车；保留旧纹理和原引用，不覆盖 " + target);
                textures.remove(id);
            }
        }
        return textures;
    }

    private static Map<String, String> flattenTextureTable() throws IOException {
        Map<String, String> textures = MigrationTables.readMappings(FLAT_TEXTURE_TABLE,
                "(?:blocks|items)/[a-z0-9_.-]+", "(?:block|item)/[a-z0-9_.-]+");
        textures.putAll(FLAT_TEXTURE_EXCEPTIONS);
        return textures;
    }

    private static String flattenTextureReference(UpgradeWorkspace workspace, String id, Map<String, String> textures) {
        ResourceId parsed = ResourceId.parse(id);
        if (parsed != null && "minecraft".equals(parsed.namespace) && !textures.containsKey(parsed.path)
                && (parsed.path.startsWith("blocks/") || parsed.path.startsWith("items/"))) {
            workspace.warnFormat(4, id, "旧原版纹理 ID 无已证实的目标映射；保留引用");
        }
        return ClassicAssetRewriter.replaceVanilla(id, textures);
    }

    private static String flattenStateModel(String id, Set<String> original) {
        ResourceId parsed = ResourceId.parse(id);
        if (parsed == null) {
            return id;
        }
        String path = parsed.path;
        if (!path.startsWith("block/") && !path.startsWith("item/") && !path.startsWith("builtin/")) {
            String root = "assets/" + parsed.namespace + "/models/";
            // 不移动自定义模型。仅在同包可见旧布局，或原版的传统裸 ID 时补目录。
            if (!original.contains(root + path + ".json")
                    && (original.contains(root + "block/" + path + ".json")
                    || ("minecraft".equals(parsed.namespace) && path.indexOf('/') < 0))) {
                path = "block/" + path;
            }
        }
        return parsed.withPath(path);
    }

    private static void convertLanguages(UpgradeWorkspace workspace, Map<String, String> language) throws IOException {
        List<String> files = workspace.files();
        Set<String> occupied = workspace.foldedFiles();
        for (String file : files) {
            if (!ClassicAssetRewriter.isAsset(file, "/lang/", ".lang")) {
                continue;
            }
            String locale = file.substring(file.lastIndexOf('/') + 1, file.length() - ".lang".length());
            if (!locale.matches("[a-z0-9_]+")
                    || !file.equals("assets/" + ClassicAssetRewriter.namespace(file) + "/lang/" + locale + ".lang")) {
                workspace.warnFormat(4, file, "无法确认语言文件的 locale；保留旧 .lang");
                continue;
            }
            String target = file.substring(0, file.length() - 5) + ".json";
            if (occupied.contains(UpgradeWorkspace.fold(target))) {
                workspace.warnFormat(4, file, "目标 " + target + " 已存在；保留现有 JSON 和旧 .lang，不合并覆盖");
                continue;
            }
            String raw = workspace.readText(file, "格式 4");
            if (raw == null) {
                continue;
            }
            Map<String, Object> entries = new LinkedHashMap<String, Object>();
            Set<String> ambiguous = new HashSet<String>();
            Set<String> legacyKeys = new LinkedHashSet<String>();
            boolean vanilla = file.startsWith(UpgradeWorkspace.VANILLA);
            try (BufferedReader lines = new BufferedReader(new StringReader(raw))) {
                int lineNumber = 0;
                String line;
                while ((line = lines.readLine()) != null) {
                    lineNumber++;
                    if (line.trim().isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int split = line.indexOf('=');
                    if (split <= 0) {
                        workspace.warnFormat(4, file, "第 " + lineNumber + " 行无有效键值；旧 .lang 保留，JSON 仅含可解析行");
                        continue;
                    }
                    String key = line.substring(0, split);
                    String mapped = vanilla ? language.getOrDefault(key, key) : key;
                    if (vanilla && ("item.record.name".equals(key) || "tile.wood.name".equals(key))) {
                        workspace.warnFormat(4, file, "旧键 " + key + " 对应多个目标对象；以原键保留，不复制到新键");
                    } else if (vanilla && key.equals(mapped) && key.endsWith(".name")
                            && (key.startsWith("tile.") || key.startsWith("item."))) {
                        legacyKeys.add(key);
                    }
                    String value = line.substring(split + 1);
                    if (ambiguous.contains(mapped)) {
                        continue;
                    }
                    if (entries.containsKey(mapped) && !value.equals(entries.get(mapped))) {
                        workspace.warnFormat(4, file, "第 " + lineNumber + " 行翻译键碰撞 " + mapped + "；旧 .lang 保留，JSON 省略冲突项");
                        ambiguous.add(mapped);
                        entries.remove(mapped);
                    } else {
                        entries.put(mapped, value);
                    }
                }
            }
            if (!legacyKeys.isEmpty()) {
                workspace.warnFormat(4, file, "这些旧翻译键没有核准的新键，在 JSON 中按原键保留：" + summarize(legacyKeys));
            }
            workspace.writeText(target, Json.write(entries));
            // 原始字节保留，既便于追查不能翻译的行，也不影响目标的 JSON 语言加载。
            occupied.add(UpgradeWorkspace.fold(target));
        }
    }

    private static String summarize(Set<String> ids) {
        List<String> examples = new ArrayList<String>();
        for (String id : ids) {
            if (examples.size() == 8) {
                break;
            }
            examples.add(id);
        }
        return String.join(", ", examples) + (ids.size() > examples.size() ? "（共 " + ids.size() + " 个）" : "");
    }
}
