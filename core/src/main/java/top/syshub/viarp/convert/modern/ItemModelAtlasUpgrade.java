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
 * 格式 73：blocks 图集拆出 items 图集后，一次物品模型烘焙里的 quad 必须来自同一图集。
 *
 * <p>73.0 的 BlockModelWrapper.detectRenderType 在 quad 跨图集时抛
 * IllegalStateException("Multiple atlases used in model, ...")。材料解析（ModelManager.BLOCK_OR_ITEM）
 * 先试 items 图集再试 blocks 图集，所以 item/&lt;path&gt; 命中 items，block/、entity/ 命中 blocks。
 * 这里把作者自己的另一侧贴图复制到目标目录并改写引用，让整个模型从同一图集解析：平铺模型归
 * items（72.0 的物品渲染类型），带 elements 的 3D 模型归 blocks（方块物品的渲染类型）。
 * 复制不改像素，动画边车一起复制。</p>
 *
 * <p>只在能证明等价时迁移；源贴图不在包内、目标已存在或模型同时被另一方入口使用时保留原引用并告警。</p>
 */
final class ItemModelAtlasUpgrade {

    private static final int FORMAT = 73;
    private static final String CONTEXT = "Format 73 item model";
    private static final String ASSETS = "assets/";
    private static final String MINECRAFT = "minecraft:";
    private static final String ITEM_PREFIX = "item/";
    private static final String BLOCK_PREFIX = "block/";
    private static final String ENTITY_PREFIX = "entity/";
    private static final int MAX_MODEL_DEPTH = 8;

    private ItemModelAtlasUpgrade() {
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
        if (itemModels.isEmpty()) {
            return;
        }
        Set<String> blockChain = reachable(workspace, blockModels);
        Set<String> occupied = workspace.foldedFiles();
        Map<String, Boolean> copied = new LinkedHashMap<String, Boolean>();
        Map<String, Map<String, Object>> cache = new LinkedHashMap<String, Map<String, Object>>();
        for (String id : itemModels) {
            migrate(workspace, id, blockChain, occupied, copied, cache);
        }
    }

    private static void migrate(UpgradeWorkspace workspace, String id, Set<String> blockChain,
            Set<String> occupied, Map<String, Boolean> copied, Map<String, Map<String, Object>> cache)
            throws IOException {
        Map<String, String> layers = new LinkedHashMap<String, String>();
        Map<String, String> owners = new LinkedHashMap<String, String>();
        boolean elements = false;
        String model = id;
        for (int depth = 0; depth <= MAX_MODEL_DEPTH && model != null; depth++) {
            String file = modelFile(model);
            if (!workspace.hasFile(file)) {
                break;
            }
            Map<String, Object> root = read(workspace, cache, file);
            if (root == null) {
                return;
            }
            boolean elementModel = root.containsKey("elements");
            elements = elements || elementModel;
            if (root.containsKey("loader")) {
                break;
            }
            Map<String, Object> textures = JsonAccess.object(root, "textures");
            if (textures != null) {
                for (Map.Entry<String, Object> entry : textures.entrySet()) {
                    String key = entry.getKey();
                    if (!(entry.getValue() instanceof String) || !(elementModel || key.startsWith("layer"))) {
                        continue;
                    }
                    if (!layers.containsKey(key)) {
                        layers.put(key, (String) entry.getValue());
                        owners.put(key, file);
                    }
                }
            }
            String parent = JsonAccess.string(root, "parent", null);
            model = parent == null ? null : modelId(parent);
        }
        if (layers.isEmpty()) {
            return;
        }
        boolean items = false;
        boolean blocks = false;
        for (String value : layers.values()) {
            String path = minecraftPath(value);
            if (path == null) {
                continue;
            }
            if (path.startsWith(ITEM_PREFIX)) {
                items = true;
            } else if (path.startsWith(BLOCK_PREFIX) || path.startsWith(ENTITY_PREFIX)) {
                blocks = true;
            }
        }
        if (!items || !blocks) {
            return;
        }
        String targetPrefix = elements ? BLOCK_PREFIX : ITEM_PREFIX;
        String sourceAtlas = elements ? "items" : "blocks";
        Map<String, Map<String, Object>> dirty = new LinkedHashMap<String, Map<String, Object>>();
        for (Map.Entry<String, String> layer : layers.entrySet()) {
            String value = layer.getValue();
            String path = minecraftPath(value);
            if (path == null) {
                continue;
            }
            boolean itemPath = path.startsWith(ITEM_PREFIX);
            boolean blockPath = path.startsWith(BLOCK_PREFIX) || path.startsWith(ENTITY_PREFIX);
            if (!itemPath && !blockPath) {
                continue;
            }
            if (targetPrefix.equals(ITEM_PREFIX) == itemPath) {
                continue;
            }
            String file = owners.get(layer.getKey());
            if (!elements && blockChain.contains(fileToModelId(file))) {
                workspace.warnFormat(FORMAT, file, "texture " + value
                        + " resolves from the blocks atlas, but this model is also used by a block entrypoint;"
                        + " rewriting it would move block sprites to the items atlas, so it was kept");
                continue;
            }
            String rest = path.substring(path.indexOf('/') + 1);
            String targetValue = targetPrefix + rest;
            String source = "assets/minecraft/textures/" + path + ".png";
            String destination = "assets/minecraft/textures/" + targetValue + ".png";
            String foldedTarget = UpgradeWorkspace.fold(destination);
            if (!copied.containsKey(foldedTarget)) {
                if (!workspace.hasFile(source)) {
                    workspace.warnFormat(FORMAT, file, "texture " + value
                            + " resolves from the " + sourceAtlas + " atlas, but " + source
                            + " does not exist; nothing to copy and the model still mixes atlases");
                    continue;
                }
                if (occupied.contains(foldedTarget)) {
                    workspace.warnFormat(FORMAT, file, "texture " + value
                            + " resolves from the " + sourceAtlas + " atlas, but " + destination
                            + " already exists; the reference was kept to avoid overwriting the author's texture");
                    continue;
                }
                workspace.copyFile(source, destination);
                if (workspace.hasFile(source + ".mcmeta") && !workspace.hasFile(destination + ".mcmeta")) {
                    workspace.copyFile(source + ".mcmeta", destination + ".mcmeta");
                }
                occupied.add(foldedTarget);
                copied.put(foldedTarget, Boolean.TRUE);
            }
            Map<String, Object> root = cache.get(file);
            Map<String, Object> textures = JsonAccess.object(root, "textures");
            if (textures == null) {
                continue;
            }
            textures.put(layer.getKey(), targetValue);
            dirty.put(file, root);
        }
        for (Map.Entry<String, Map<String, Object>> entry : dirty.entrySet()) {
            workspace.writeText(entry.getKey(), Json.write(entry.getValue()));
        }
    }

    private static Map<String, Object> read(UpgradeWorkspace workspace,
            Map<String, Map<String, Object>> cache, String file) throws IOException {
        if (cache.containsKey(file)) {
            return cache.get(file);
        }
        Map<String, Object> root = workspace.readObject(file, CONTEXT);
        cache.put(file, root);
        return root;
    }

    private static String minecraftPath(String value) {
        if (value.startsWith(MINECRAFT)) {
            return value.substring(MINECRAFT.length());
        }
        return value.indexOf(':') < 0 ? value : null;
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

    private static String modelId(String reference) {
        return reference.indexOf(':') < 0 ? MINECRAFT + reference : reference;
    }

    private static String modelFile(String id) {
        int colon = id.indexOf(':');
        return ASSETS + id.substring(0, colon) + "/models/" + id.substring(colon + 1) + ".json";
    }

    private static String fileToModelId(String file) {
        String rest = file.substring(ASSETS.length(), file.length() - ".json".length());
        int models = rest.indexOf("/models/");
        return rest.substring(0, models) + ":" + rest.substring(models + "/models/".length());
    }
}
