package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 74：方块模型引用 items 图集的贴图会被整模型拒绝。
 *
 * <p>74.0 的 SimpleModelWrapper 在任一 quad 的精灵不属于 blocks 图集时打印
 * "Rejecting block model ..." 并换成 missing model。材料解析先试 items 图集再试 blocks 图集，
 * 所以 textures 里的 item/&lt;path&gt; 必然命中 items 图集。这里把作者自己的贴图复制到
 * block/ 下并把引用改成 block/&lt;path&gt;，让同一张图改从 blocks 图集解析。</p>
 *
 * <p>只处理 blockstate 可达的模型，并跳过同时被 items 入口可达的模型与 item 模板，
 * 避免改写影响物品渲染；目标路径已存在时不覆盖，只告警。</p>
 */
final class BlockModelAtlasUpgrade {

    private static final int FORMAT = 74;
    private static final String CONTEXT = "Format 74 block model";
    private static final String ASSETS = "assets/";
    private static final String MINECRAFT = "minecraft:";
    private static final String ITEM_PREFIX = "item/";
    private static final String ITEM_MODELS = "item/";
    private static final String TEXTURES_ITEM = UpgradeWorkspace.VANILLA + "textures/item/";
    private static final String TEXTURES_BLOCK = UpgradeWorkspace.VANILLA + "textures/block/";

    private BlockModelAtlasUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Set<String> blockModels = new LinkedHashSet<String>();
        Set<String> itemModels = new LinkedHashSet<String>();
        for (String file : workspace.files()) {
            if (!file.endsWith(".json")) {
                continue;
            }
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(ASSETS)) {
                continue;
            }
            if (folded.contains("/blockstates/")) {
                collectBlockstateModels(workspace.readObject(file, CONTEXT), blockModels);
            } else if (folded.contains("/items/")) {
                collectItemModels(workspace.readObject(file, CONTEXT), itemModels);
            }
        }
        if (blockModels.isEmpty()) {
            return;
        }
        Set<String> blockChain = reachable(workspace, blockModels);
        Set<String> itemChain = reachable(workspace, itemModels);
        Set<String> occupied = workspace.foldedFiles();
        Map<String, Boolean> copied = new LinkedHashMap<String, Boolean>();
        Set<String> processed = new HashSet<String>();
        for (String id : blockChain) {
            String file = modelFile(id);
            if (!processed.add(file) || !workspace.hasFile(file)) {
                continue;
            }
            String path = id.substring(id.indexOf(':') + 1);
            boolean shared = itemChain.contains(id) || path.startsWith(ITEM_MODELS);
            migrateModel(workspace, file, shared, occupied, copied);
        }
    }

    private static void collectBlockstateModels(Map<String, Object> root, Set<String> models) {
        Map<String, Object> variants = JsonAccess.object(root, "variants");
        if (variants != null) {
            for (Object variant : variants.values()) {
                collectVariant(variant, models);
            }
        }
        List<Object> multipart = JsonAccess.array(root, "multipart");
        if (multipart != null) {
            for (Object part : multipart) {
                Map<String, Object> object = JsonAccess.object(part);
                if (object != null) {
                    collectVariant(object.get("apply"), models);
                }
            }
        }
    }

    private static void collectVariant(Object value, Set<String> models) {
        if (value instanceof List) {
            for (Object element : (List<?>) value) {
                collectVariant(element, models);
            }
            return;
        }
        String model = JsonAccess.string(JsonAccess.object(value), "model", null);
        if (model != null) {
            models.add(modelId(model));
        }
    }

    private static void collectItemModels(Object node, Set<String> models) {
        if (node instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) node;
            Object model = map.get("model");
            if (model instanceof String) {
                models.add(modelId((String) model));
            }
            for (Object value : map.values()) {
                collectItemModels(value, models);
            }
        } else if (node instanceof List) {
            for (Object value : (List<?>) node) {
                collectItemModels(value, models);
            }
        }
    }

    private static Set<String> reachable(UpgradeWorkspace workspace, Set<String> roots) throws IOException {
        Set<String> seen = new HashSet<String>();
        Set<String> result = new LinkedHashSet<String>();
        Deque<String> pending = new ArrayDeque<String>(roots);
        while (!pending.isEmpty()) {
            String id = pending.removeFirst();
            if (!seen.add(id)) {
                continue;
            }
            String file = modelFile(id);
            if (!workspace.hasFile(file)) {
                continue;
            }
            result.add(id);
            String parent = JsonAccess.string(workspace.readObject(file, CONTEXT), "parent", null);
            if (parent != null) {
                pending.addLast(modelId(parent));
            }
        }
        return result;
    }

    private static void migrateModel(UpgradeWorkspace workspace, String file, boolean shared,
            Set<String> occupied, Map<String, Boolean> copied) throws IOException {
        Map<String, Object> root = workspace.readObject(file, CONTEXT);
        Map<String, Object> textures = JsonAccess.object(root, "textures");
        if (textures == null) {
            return;
        }
        boolean changed = false;
        for (Map.Entry<String, Object> entry : textures.entrySet()) {
            if (!(entry.getValue() instanceof String)) {
                continue;
            }
            String value = (String) entry.getValue();
            String path = itemPath(value);
            if (path == null || path.isEmpty()) {
                continue;
            }
            if (shared) {
                workspace.warnFormat(FORMAT, file, "texture " + value
                        + " resolves from the items atlas and format 74 rejects it, but this model is also used by an"
                        + " item entrypoint; rewriting it would change item rendering, so it was kept");
                continue;
            }
            String source = TEXTURES_ITEM + path + ".png";
            String target = TEXTURES_BLOCK + path + ".png";
            if (!workspace.hasFile(source)) {
                workspace.warnFormat(FORMAT, file, "texture " + value
                        + " resolves from the items atlas and format 74 rejects the model, but " + source
                        + " does not exist; nothing to copy");
                continue;
            }
            String foldedTarget = UpgradeWorkspace.fold(target);
            if (!copied.containsKey(foldedTarget)) {
                if (occupied.contains(foldedTarget)) {
                    workspace.warnFormat(FORMAT, file, "texture " + value
                            + " resolves from the items atlas and format 74 rejects the model, but " + target
                            + " already exists; the reference was kept to avoid overwriting the author's texture");
                    continue;
                }
                workspace.copyFile(source, target);
                if (workspace.hasFile(source + ".mcmeta") && !workspace.hasFile(target + ".mcmeta")) {
                    workspace.copyFile(source + ".mcmeta", target + ".mcmeta");
                }
                occupied.add(foldedTarget);
                copied.put(foldedTarget, Boolean.TRUE);
            }
            entry.setValue("block/" + path);
            changed = true;
            workspace.warnFormat(FORMAT, file, "texture " + value
                    + " resolves from the items atlas, which format 74 rejects; copied it to " + target
                    + " and rewrote the reference to block/" + path);
        }
        if (changed) {
            workspace.writeText(file, Json.write(root));
        }
    }

    private static String itemPath(String value) {
        String rest = value;
        int colon = value.indexOf(':');
        if (colon >= 0) {
            if (!MINECRAFT.equals(value.substring(0, colon + 1))) {
                return null;
            }
            rest = value.substring(colon + 1);
        }
        return rest.startsWith(ITEM_PREFIX) ? rest.substring(ITEM_PREFIX.length()) : null;
    }

    private static String modelId(String reference) {
        return reference.indexOf(':') < 0 ? MINECRAFT + reference : reference;
    }

    private static String modelFile(String id) {
        int colon = id.indexOf(':');
        return ASSETS + id.substring(0, colon) + "/models/" + id.substring(colon + 1) + ".json";
    }
}
