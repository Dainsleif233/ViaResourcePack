package top.syshub.viarp.convert.modern;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.pack.PackFormat;

/** 仅重排原版 UV；不改工作树里的旧图、图集、模型或任何侧车。 */
final class EntitySheetUpgrades {

    private static final String VANILLA = "assets/minecraft/";
    private static final String TEXTURES = VANILLA + "textures/";
    private static final String ITEMS = VANILLA + "items/";
    private static final String BLOCKSTATES = VANILLA + "blockstates/";
    private static final String MODELS = VANILLA + "models/";
    private static final String BEDS = "entity/bed/";
    private static final String SIGNS = "entity/signs/";
    private static final String HANGING = SIGNS + "hanging/";

    private static final String[] COLORS = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray",
            "cyan", "purple", "blue", "brown", "green", "red", "black"
    };
    private static final String[] WOODS = {
            "oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak",
            "bamboo", "crimson", "warped"
    };

    private static final PixelOrder COPY = PixelOrder.COPY;
    private static final PixelOrder FLIP_Y = PixelOrder.FLIP_Y;
    private static final PixelOrder FLIP_X = PixelOrder.FLIP_X;
    private static final PixelOrder CW = PixelOrder.CW;
    private static final PixelOrder HALF = PixelOrder.HALF;
    private static final PixelOrder CCW = PixelOrder.CCW;
    private static final PixelOrder TRANSPOSE = PixelOrder.TRANSPOSE;
    private static final PixelOrder ANTI_TRANSPOSE = PixelOrder.ANTI_TRANSPOSE;

    // 85.0 实体长方体展开 → 86.0 模型正交面；窄条是边框，小方块是床腿投影。
    // 每块数据依次为输出原点、源矩形、像素朝向；未覆盖区域留透明。
    private static final Output[] COLORED_BED = {
            bed("head_up", tile(0, 0, 6, 6, 16, 16, COPY)),
            bed("foot_up", tile(0, 0, 6, 28, 16, 16, COPY)),
            bed("foot_south", tile(0, 7, 22, 22, 16, 6, FLIP_Y),
                    tile(0, 13, 53, 3, 3, 3, COPY), tile(3, 13, 56, 3, 3, 3, COPY),
                    tile(10, 13, 59, 15, 3, 3, COPY), tile(13, 13, 50, 15, 3, 3, COPY)),
            bed("foot_west", tile(0, 7, 0, 28, 6, 16, CCW),
                    tile(7, 13, 56, 0, 3, 3, FLIP_Y), tile(10, 13, 59, 3, 3, 3, COPY),
                    tile(13, 13, 50, 3, 3, 3, COPY)),
            bed("foot_east", tile(0, 7, 22, 28, 6, 16, CW),
                    tile(0, 13, 53, 15, 3, 3, COPY), tile(3, 13, 56, 15, 3, 3, COPY),
                    tile(6, 13, 56, 12, 3, 3, TRANSPOSE)),
            bed("head_west", tile(0, 7, 0, 6, 6, 16, CCW),
                    tile(0, 13, 53, 9, 3, 3, COPY), tile(3, 13, 56, 9, 3, 3, COPY),
                    tile(6, 13, 56, 6, 3, 3, ANTI_TRANSPOSE)),
            bed("head_east", tile(0, 7, 22, 6, 6, 16, CW),
                    tile(7, 13, 56, 18, 3, 3, FLIP_X), tile(10, 13, 59, 21, 3, 3, COPY),
                    tile(13, 13, 50, 21, 3, 3, COPY))
    };
    private static final Output[] SHARED_BED = {
            new Output("block/bed_down", 16, 16, tile(0, 0, 28, 6, 16, 16, HALF)),
            new Output("block/bed_head_north", 16, 16, tile(0, 7, 6, 0, 16, 6, HALF),
                    tile(0, 13, 53, 21, 3, 3, COPY), tile(3, 13, 56, 21, 3, 3, COPY),
                    tile(10, 13, 59, 9, 3, 3, COPY), tile(13, 13, 50, 9, 3, 3, COPY))
    };
    private static final Output SIGN_BLOCK = new Output("block/%s_sign", 32, 32,
            tile(0, 0, 2, 0, 24, 14, COPY), tile(24, 2, 26, 2, 2, 12, COPY),
            tile(0, 16, 28, 2, 24, 12, COPY), tile(24, 16, 0, 2, 2, 12, COPY),
            tile(0, 28, 26, 0, 24, 2, FLIP_Y), tile(28, 0, 2, 16, 4, 14, COPY),
            tile(28, 16, 6, 16, 2, 14, COPY), tile(30, 16, 0, 16, 2, 14, COPY),
            tile(28, 30, 4, 14, 2, 2, FLIP_Y));
    private static final Output SIGN_EDITOR = new Output("gui/signs/%s", 24, 26,
            tile(0, 0, 2, 2, 24, 12, COPY), tile(11, 12, 2, 16, 2, 14, COPY));
    private static final Output HANGING_BLOCK = new Output("block/%s_hanging_sign", 32, 32,
            // 牌面、顶、底；横梁；V 形 / 竖直链条。
            tile(0, 16, 0, 14, 32, 10, COPY), tile(2, 14, 2, 12, 14, 2, COPY),
            tile(2, 26, 16, 12, 14, 2, FLIP_Y), tile(0, 0, 4, 0, 16, 6, COPY),
            tile(0, 9, 20, 0, 16, 4, HALF), tile(16, 4, 20, 4, 4, 2, COPY),
            tile(0, 7, 24, 4, 16, 2, COPY), tile(16, 7, 0, 4, 4, 2, COPY),
            tile(20, 0, 14, 6, 12, 6, COPY), tile(22, 7, 0, 6, 9, 6, COPY));

    private EntitySheetUpgrades() {
    }

    static void apply(PackFormat entered, UpgradeWorkspace workspace) throws IOException {
        int major = entered.major();
        int minor = entered.minor();
        if (major == 86 && minor == 1) {
            removeRemovedAtlas(workspace, "86.1", "beds");
        } else if (major == 86 && minor == 0) {
            new Migration(workspace, "86.0").beds();
        } else if (major == 87 && minor == 0) {
            new Migration(workspace, "87.0").signs();
            removeRemovedAtlas(workspace, "87.0", "signs");
        }
    }

    private static String atlas(String id) {
        return VANILLA + "atlases/" + id + ".json";
    }

    /** 原版已不再注册该图集：图集定义文件不会被解析，留着只会误导作者以为还在生效。 */
    private static void removeRemovedAtlas(UpgradeWorkspace workspace, String edge, String id) throws IOException {
        String path = atlas(id);
        if (!workspace.hasFile(path)) {
            return;
        }
        workspace.deleteFile(path);
        workspace.warn(edge + ": removed " + path + "; vanilla no longer registers this atlas, so the definition "
                + "can never be consumed. Block models now sample the per-block textures instead.");
    }

    private static Output bed(String face, Tile... tiles) {
        return new Output("block/%s_bed_" + face, 16, 16, tiles);
    }

    private static Tile tile(int dstX, int dstY, int srcX, int srcY, int width, int height, PixelOrder order) {
        return new Tile(dstX, dstY, srcX, srcY, width, height, order);
    }

    private static final class Migration {
        private final UpgradeWorkspace workspace;
        private final String edge;
        private final List<String> files;
        private final Set<String> originals;
        // 同时索引父目录拼写；不能向 Windows 下碰巧与规范拼写同名的目录输出。
        private final Map<String, String> spelling = new HashMap<String, String>();
        private final Map<String, Integer> modelCandidateBits = new HashMap<String, Integer>();
        private final Map<String, Integer> modelSourceMasks = new HashMap<String, Integer>();
        private final Set<String> unreadableModelSources = new HashSet<String>();
        private int[] modelReferenceCounts;

        Migration(UpgradeWorkspace workspace, String edge) throws IOException {
            this.workspace = workspace;
            this.edge = edge;
            this.files = workspace.files();
            this.originals = new HashSet<String>(files);
            for (String file : files) {
                for (String part = file; !part.isEmpty(); part = parent(part)) {
                    String key = UpgradeWorkspace.fold(part);
                    String previous = spelling.putIfAbsent(key, part);
                    if (previous != null && !previous.equals(part)) {
                        spelling.put(key, "");
                    }
                }
            }
        }

        void beds() throws IOException {
            bedModels();
            Set<String> supported = new HashSet<String>();
            for (String color : COLORS) {
                supported.add(TEXTURES + BEDS + color + ".png");
            }
            warnExtensions(BEDS, supported);
            if (!vanillaAtlasSources("beds", BEDS) || !hasAny(supported)) {
                return;
            }
            for (String color : COLORS) {
                String source = TEXTURES + BEDS + color + ".png";
                if ("black".equals(color)) {
                    slice(source, color, 64, COLORED_BED, SHARED_BED);
                } else {
                    slice(source, color, 64, COLORED_BED);
                }
            }
            warn("bed_down and bed_head_north are shared between all colors and only mapped from black.png; "
                    + "custom per-color undersides, head ends and leg undersides have no equivalent override here.");
        }

        /**
         * 86.0 把床从特殊渲染改成普通方块模型：物品模型里的 minecraft:bed 特殊类型、
         * 单变体的方块状态和失去消费者的占位模型都跟着失效，留着会让资源包解码失败或显示旧结构。
         */
        private void bedModels() throws IOException {
            for (String color : COLORS) {
                removeRemovedBedItem(color);
                removeOldBedState(color);
                removeDeadBedModel(MODELS + "item/" + color + "_bed.json");
            }
            removeDeadBedModel(MODELS + "item/template_bed.json");
            removeDeadBedModel(MODELS + "block/bed.json");
        }

        /** 特殊类型已被删除，客户端按未知类型解码失败；无法等价拆成 head/foot 模型，只能恢复原版。 */
        private void removeRemovedBedItem(String color) throws IOException {
            String path = ITEMS + color + "_bed.json";
            if (!originals.contains(path)) {
                return;
            }
            Map<String, Object> root;
            try {
                root = workspace.readObject(path, "bed item model migration");
            } catch (IOException ex) {
                warn("kept " + path + "; unreadable item definition: " + ex.getMessage());
                return;
            }
            if (root != null && usesRemovedBedType(root)) {
                remove(path, "item definition still uses the minecraft:bed special model type removed in 86.0; "
                        + "the vanilla composite of block/" + color + "_bed_head and _bed_foot is restored");
            }
        }

        /** 旧状态只有一个变体，86.0 需要 facing x part 八个变体；保留只会把同一模型贴在两半上。 */
        private void removeOldBedState(String color) throws IOException {
            String path = BLOCKSTATES + color + "_bed.json";
            if (!originals.contains(path)) {
                return;
            }
            Map<String, Object> root;
            try {
                root = workspace.readObject(path, "bed blockstate migration");
            } catch (IOException ex) {
                warn("kept " + path + "; unreadable blockstate: " + ex.getMessage());
                return;
            }
            Object variants = root == null ? null : root.get("variants");
            if (!(variants instanceof Map)) {
                return;
            }
            for (Object key : ((Map<?, ?>) variants).keySet()) {
                String variant = String.valueOf(key);
                if (!variant.contains("part=") || !variant.contains("facing=")) {
                    remove(path, "blockstate still uses the pre-86.0 bed shape (" + variant + "); the client now "
                            + "selects block/<color>_bed_head and _bed_foot by facing and part");
                    return;
                }
            }
        }

        /** 无消费者的模型删除；任何仍引用它的文件（含无法读取的）都让它保留。 */
        private void removeDeadBedModel(String path) throws IOException {
            if (!originals.contains(path)) {
                return;
            }
            if (!hasModelConsumer(path, true, "bed model cleanup")) {
                remove(path, "no remaining file references this model; 86.0 renders beds from block models");
            }
        }

        private static boolean usesRemovedBedType(Object node) {
            if (node instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) node;
                Object type = map.get("type");
                if (type instanceof String && "bed".equals(vanillaPath((String) type))) {
                    return true;
                }
                for (Object value : map.values()) {
                    if (usesRemovedBedType(value)) {
                        return true;
                    }
                }
            } else if (node instanceof List) {
                for (Object value : (List<?>) node) {
                    if (usesRemovedBedType(value)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static String vanillaPath(String id) {
            return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
        }

        private void remove(String path, String reason) throws IOException {
            workspace.deleteFile(path);
            removeModelSource(path);
            warn("removed " + path + "; " + reason);
        }

        void signs() throws IOException {
            signDefinitions();
            Set<String> supported = new HashSet<String>();
            for (String wood : WOODS) {
                supported.add(TEXTURES + SIGNS + wood + ".png");
                supported.add(TEXTURES + HANGING + wood + ".png");
            }
            warnExtensions(SIGNS, supported);
            if (!vanillaAtlasSources("signs", SIGNS) || !hasAny(supported)) {
                return;
            }
            for (String wood : WOODS) {
                slice(TEXTURES + SIGNS + wood + ".png", wood, 32, new Output[] { SIGN_BLOCK, SIGN_EDITOR });
                slice(TEXTURES + HANGING + wood + ".png", wood, 32, new Output[] { HANGING_BLOCK });
            }
        }

        /**
         * 87.0 把告示牌改成普通方块模型：旧的单变体方块状态、失去消费者的占位模型和
         * 已注销的特殊模型类型都会让资源包解码失败或继续显示旧结构。
         */
        private void signDefinitions() throws IOException {
            for (String wood : WOODS) {
                removeOldSignState(wood, "_sign");
                removeOldSignState(wood, "_wall_sign");
                removeOldSignState(wood, "_hanging_sign");
                removeOldSignState(wood, "_wall_hanging_sign");
                removeDeadSignModel(MODELS + "block/" + wood + "_sign.json");
                removeDeadSignModel(MODELS + "block/" + wood + "_hanging_sign.json");
            }
            removeRemovedSignItems();
        }

        /** 旧状态只有一个默认变体；87.0 按 rotation/attached/facing 选模型，旧模型也没有牌体几何。 */
        private void removeOldSignState(String wood, String suffix) throws IOException {
            String path = BLOCKSTATES + wood + suffix + ".json";
            if (!originals.contains(path)) {
                return;
            }
            Map<String, Object> root;
            try {
                root = workspace.readObject(path, "sign blockstate migration");
            } catch (IOException ex) {
                warn("kept " + path + "; unreadable blockstate: " + ex.getMessage());
                return;
            }
            Object variants = root == null ? null : root.get("variants");
            if (!(variants instanceof Map)) {
                return;
            }
            boolean legacyShape = true;
            boolean removedModel = false;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) variants).entrySet()) {
                if (String.valueOf(entry.getKey()).contains("=")) {
                    legacyShape = false;
                }
                for (String model : modelReferences(entry.getValue())) {
                    if (isRemovedSignModel(model)) {
                        removedModel = true;
                    }
                }
            }
            if (!removedModel) {
                return;
            }
            if (legacyShape) {
                remove(path, "blockstate still uses the pre-87.0 single default variant; the client"
                        + " now selects sign models by rotation, attached and facing");
            } else {
                warn("kept " + path + "; it still references a sign model removed in 87.0 and cannot be"
                        + " rewritten equivalently.");
            }
        }

        private void removeDeadSignModel(String path) throws IOException {
            if (!originals.contains(path)) {
                return;
            }
            if (!hasModelConsumer(path, false, "sign model cleanup")) {
                remove(path, "no remaining file references this model; 87.0 renders signs from block models");
            }
        }

        /** 特殊类型已注销，客户端按未知类型解码失败；原版物品定义两版相同，恢复原版即可。 */
        private void removeRemovedSignItems() throws IOException {
            for (String file : files) {
                if (!file.startsWith(ITEMS) || !file.endsWith(".json")) {
                    continue;
                }
                Map<String, Object> root;
                try {
                    root = workspace.readObject(file, "sign item model migration");
                } catch (IOException ex) {
                    warn("kept " + file + "; unreadable item definition: " + ex.getMessage());
                    continue;
                }
                if (root != null && usesRemovedSignType(root)) {
                    remove(file, "item definition still uses the minecraft:standing_sign or"
                            + " minecraft:hanging_sign special model type removed in 87.0;"
                            + " the vanilla item model is restored");
                }
            }
        }

        private static boolean usesRemovedSignType(Object node) {
            if (node instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) node;
                Object type = map.get("type");
                if (type instanceof String) {
                    String path = vanillaPath((String) type);
                    if ("standing_sign".equals(path) || "hanging_sign".equals(path)) {
                        return true;
                    }
                }
                for (Object value : map.values()) {
                    if (usesRemovedSignType(value)) {
                        return true;
                    }
                }
            } else if (node instanceof List) {
                for (Object value : (List<?>) node) {
                    if (usesRemovedSignType(value)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean isRemovedSignModel(String id) {
            String path = vanillaPath(id);
            if (!path.startsWith("block/")) {
                return false;
            }
            String name = path.substring("block/".length());
            for (String wood : WOODS) {
                if (name.equals(wood + "_sign") || name.equals(wood + "_hanging_sign")) {
                    return true;
                }
            }
            return false;
        }

        private static List<String> modelReferences(Object node) {
            List<String> result = new ArrayList<String>();
            collectModelReferences(node, result);
            return result;
        }

        private static void collectModelReferences(Object node, List<String> out) {
            if (node instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) node;
                Object model = map.get("model");
                if (model instanceof String) {
                    out.add((String) model);
                }
                for (Object value : map.values()) {
                    collectModelReferences(value, out);
                }
            } else if (node instanceof List) {
                for (Object value : (List<?>) node) {
                    collectModelReferences(value, out);
                }
            }
        }

        private boolean hasModelConsumer(String path, boolean beds, String context) throws IOException {
            if (modelReferenceCounts == null) {
                scanModelReferences(beds, context);
            }
            Integer bit = modelCandidateBits.get(path);
            // 无法确认其他 JSON 的引用时保留候选；候选自身不算消费者。
            int unknown = unreadableModelSources.size() - (unreadableModelSources.contains(path) ? 1 : 0);
            return unknown > 0 || bit == null || modelReferenceCounts[bit.intValue()] > 0;
        }

        /** 只扫当前节点一次；不缓存原文，删除引用方时沿用原迁移顺序扣除命中。 */
        private void scanModelReferences(boolean beds, String context) throws IOException {
            List<String> candidates = new ArrayList<String>();
            if (beds) {
                for (String color : COLORS) {
                    candidates.add(MODELS + "item/" + color + "_bed.json");
                }
                candidates.add(MODELS + "item/template_bed.json");
                candidates.add(MODELS + "block/bed.json");
            } else {
                for (String wood : WOODS) {
                    candidates.add(MODELS + "block/" + wood + "_sign.json");
                    candidates.add(MODELS + "block/" + wood + "_hanging_sign.json");
                }
            }
            modelReferenceCounts = new int[candidates.size()];
            String[] references = new String[candidates.size()];
            for (int i = 0; i < candidates.size(); i++) {
                String candidate = candidates.get(i);
                modelCandidateBits.put(candidate, Integer.valueOf(i));
                references[i] = candidate.substring(MODELS.length(), candidate.length() - ".json".length());
            }
            for (String file : workspace.files()) {
                if (!file.endsWith(".json")) {
                    continue;
                }
                String text;
                try {
                    text = workspace.readText(file, context);
                } catch (IOException ex) {
                    unreadableModelSources.add(file);
                    continue;
                }
                if (text == null) {
                    unreadableModelSources.add(file);
                    continue;
                }
                int mask = 0;
                for (int i = 0; i < references.length; i++) {
                    if (!file.equals(candidates.get(i)) && text.contains(references[i])) {
                        mask |= 1 << i;
                    }
                }
                if (mask != 0) {
                    modelSourceMasks.put(file, Integer.valueOf(mask));
                    addModelReferenceCounts(mask, 1);
                }
            }
        }

        private void removeModelSource(String file) {
            unreadableModelSources.remove(file);
            Integer mask = modelSourceMasks.remove(file);
            if (mask != null) {
                addModelReferenceCounts(mask.intValue(), -1);
            }
        }

        private void addModelReferenceCounts(int mask, int delta) {
            while (mask != 0) {
                modelReferenceCounts[Integer.numberOfTrailingZeros(mask)] += delta;
                mask &= mask - 1;
            }
        }

        private boolean hasAny(Set<String> supported) {
            for (String path : supported) {
                if (originals.contains(path)) {
                    return true;
                }
            }
            return false;
        }

        private void warnExtensions(String prefix, Set<String> supported) {
            for (String path : files) {
                if (!path.startsWith("assets/")) {
                    continue;
                }
                int namespaceEnd = path.indexOf('/', "assets/".length());
                if (namespaceEnd < 0 || !UpgradeWorkspace.fold(path.substring(namespaceEnd + 1)).startsWith("textures/" + prefix)) {
                    continue;
                }
                String base = path.endsWith(".mcmeta") ? path.substring(0, path.length() - 7) : path;
                if (!supported.contains(base) || !originals.contains(base)) {
                    warn("retained unsupported old entity-sheet resource " + path + "; no vanilla UV mapping assumed.");
                }
            }
        }

        /** 原版 directory 条目只会提供同路径 PNG；其他来源有可能替换或过滤目标旧精灵。 */
        private boolean vanillaAtlasSources(String atlasId, String prefix) throws IOException {
            String path = atlas(atlasId);
            if (!spelling.containsKey(UpgradeWorkspace.fold(path))) {
                return true;
            }
            if (path.equals(spelling.get(UpgradeWorkspace.fold(path))) && originals.contains(path)) {
                Map<String, Object> atlas = workspace.readObject(path, "Entity sheet migration");
                if (atlas != null) {
                    Object sources = atlas.get("sources");
                    if (atlas.size() == 1 && sources instanceof List && canonicalDirectories((List<?>) sources, prefix)) {
                        return true;
                    }
                }
            }
            warn("retained " + path + "; custom or invalid atlas sources may change old sprite lookup, "
                    + "so no textures were generated for this atlas.");
            return false;
        }

        private static boolean canonicalDirectories(List<?> sources, String prefix) {
            for (Object source : sources) {
                if (!(source instanceof Map)) {
                    return false;
                }
                Map<?, ?> entry = (Map<?, ?>) source;
                Object type = entry.get("type");
                if (entry.size() != 3 || !("directory".equals(type) || "minecraft:directory".equals(type))
                        || !prefix.equals(entry.get("prefix"))
                        || !prefix.substring(0, prefix.length() - 1).equals(entry.get("source"))) {
                    return false;
                }
            }
            return true;
        }

        private void slice(String source, String variant, int height, Output[]... groups) throws IOException {
            if (!originals.contains(source)) {
                return;
            }
            if (!source.equals(spelling.get(UpgradeWorkspace.fold(source))) || spelling.containsKey(UpgradeWorkspace.fold(source + ".mcmeta"))) {
                warn("retained " + source + "; source spelling collision or metadata (including animation) "
                        + "prevents safe slicing.");
                return;
            }
            List<Output> missing = new ArrayList<Output>();
            for (Output[] outputs : groups) {
                for (Output output : outputs) {
                    String target = output.path(variant);
                    if (available(source, target)) {
                        missing.add(output);
                    }
                }
            }
            if (missing.isEmpty()) {
                return;
            }
            BufferedImage sheet = readSheet(source, height);
            if (sheet == null) {
                return;
            }
            try {
                int scale = sheet.getWidth() / 64;
                for (Output output : missing) {
                    String target = output.path(variant);
                    BufferedImage image = output.render(sheet, scale);
                    try {
                        write(target, image);
                    } catch (FileAlreadyExistsException ex) {
                        collision(source, target);
                    } finally {
                        image.flush();
                    }
                }
            } finally {
                sheet.flush();
            }
        }

        private static String parent(String path) {
            int slash = path.lastIndexOf('/');
            return slash < 0 ? "" : path.substring(0, slash);
        }

        private boolean available(String source, String target) throws IOException {
            if (occupied(target) || occupied(target + ".mcmeta")) {
                collision(source, target);
                return false;
            }
            for (String dir = parent(target); !dir.isEmpty(); dir = parent(dir)) {
                String existing = spelling.get(UpgradeWorkspace.fold(dir));
                Path path = workspace.path(dir);
                if ((existing != null && !dir.equals(existing))
                        || (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                                && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))) {
                    collision(source, target);
                    return false;
                }
            }
            return true;
        }

        private boolean occupied(String path) throws IOException {
            return spelling.containsKey(UpgradeWorkspace.fold(path)) || Files.exists(workspace.path(path), LinkOption.NOFOLLOW_LINKS);
        }

        private void collision(String source, String target) {
            warn("kept existing target, sidecar or conflicting path; did not map " + source + " -> " + target);
        }

        private void warn(String text) {
            workspace.warn(edge + ": " + text);
        }

        private BufferedImage readSheet(String source, int height) throws IOException {
            Path path = workspace.path(source);
            try {
                BufferedImage image = UpgradePng.scaledSheet(path, 64, height);
                for (int bits : image.getColorModel().getComponentSize()) {
                    if (bits > 8) {
                        image.flush();
                        warn("retained " + source + "; slicing to RGBA8 would lose pixel precision.");
                        return null;
                    }
                }
                return image;
            } catch (IOException ex) {
                warn("retained " + source + "; expected an integer-scaled 64x" + height
                        + " PNG: " + ex.getMessage());
                return null;
            }
        }

        private void write(String target, BufferedImage image) throws IOException {
            UpgradePng.writeNew(workspace.path(target), image);
            spelling.put(UpgradeWorkspace.fold(target), target);
        }
    }

    private enum PixelOrder {
        COPY, FLIP_Y, FLIP_X, CW, HALF, CCW, TRANSPOSE, ANTI_TRANSPOSE
    }

    private static final class Output {
        private final String pattern;
        private final int width;
        private final int height;
        private final Tile[] tiles;

        Output(String pattern, int width, int height, Tile... tiles) {
            this.pattern = pattern;
            this.width = width;
            this.height = height;
            this.tiles = tiles;
        }

        String path(String variant) {
            return TEXTURES + pattern.replace("%s", variant) + ".png";
        }

        BufferedImage render(BufferedImage sheet, int scale) {
            BufferedImage image = new BufferedImage(width * scale, height * scale, BufferedImage.TYPE_INT_ARGB);
            for (Tile tile : tiles) {
                tile.copy(sheet, image, scale);
            }
            return image;
        }
    }

    private static final class Tile {
        private final int dstX;
        private final int dstY;
        private final int srcX;
        private final int srcY;
        private final int width;
        private final int height;
        private final PixelOrder order;

        Tile(int dstX, int dstY, int srcX, int srcY, int width, int height, PixelOrder order) {
            this.dstX = dstX;
            this.dstY = dstY;
            this.srcX = srcX;
            this.srcY = srcY;
            this.width = width;
            this.height = height;
            this.order = order;
        }

        void copy(BufferedImage sheet, BufferedImage target, int scale) {
            int w = width * scale;
            int h = height * scale;
            int fromX = srcX * scale;
            int fromY = srcY * scale;
            int toX = dstX * scale;
            int toY = dstY * scale;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int u = x;
                    int v = y;
                    switch (order) {
                        case COPY: break;
                        case FLIP_Y: v = h - 1 - y; break;
                        case FLIP_X: u = w - 1 - x; break;
                        case CW: u = h - 1 - y; v = x; break;
                        case HALF: u = w - 1 - x; v = h - 1 - y; break;
                        case CCW: u = y; v = w - 1 - x; break;
                        case TRANSPOSE: u = y; v = x; break;
                        case ANTI_TRANSPOSE: u = h - 1 - y; v = w - 1 - x; break;
                    }
                    target.setRGB(toX + u, toY + v, sheet.getRGB(fromX + x, fromY + y));
                }
            }
        }
    }
}
