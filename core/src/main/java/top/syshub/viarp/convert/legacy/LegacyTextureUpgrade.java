package top.syshub.viarp.convert.legacy;

import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;


import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.convert.UpgradePng.Png;
import top.syshub.viarp.json.Json;

/** 只处理经原版证据确认的旧纹理；两次迁移共用隔离的工作树。 */
public final class LegacyTextureUpgrade {

    private static final String NAMESPACE = "assets/minecraft/";
    private static final String BLOCKS = "textures/blocks/";
    private static final String ITEMS = "textures/items/";
    private static final String GLYPH_WIDTHS = "font/glyph_sizes.bin";
    private static final int GLYPH_WIDTH_BYTES = 1 << 16;
    private static final int GRID = 16;
    private static final int MAX_SIDE = 4096;
    private static final long MAX_PIXELS = (long) MAX_SIDE * MAX_SIDE;
    // 每步最多生成一个上限图像的像素，两步合计不超过 2 × MAX_PIXELS。
    private static final long MAX_COPY_BYTES = 64L * 1024 * 1024;
    private static final int MAX_TEXT_BYTES = 64 * 1024;
    private static final int MAX_FRAMES = 4096;
    private static final int WARNING_PREVIEW = 12;
    private static final Pattern FRAME = Pattern.compile("[0-9]{1,10}(?:\\s*\\*\\s*[0-9]{1,10})?");

    private LegacyTextureUpgrade() {
    }

    /** 和目录/ZIP 轻量识别共用精确大小写白名单，不能把模组贴图当成原版 1.5 散图。 */
    public static boolean isKnownLooseTexture(String path) {
        return inLooseDomain(path) && Rules.PATHS.containsKey(path);
    }

    /** 单改 GUI、护甲或字体的包也可能不包含图集与方块/物品散图。 */
    public static boolean isKnownStandaloneAsset(String path) {
        List<String> targets = path.endsWith(".png") || GLYPH_WIDTHS.equals(path) ? Rules.PATHS.get(path) : null;
        return targets != null && !targets.isEmpty();
    }

    public static void unstitch(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        Set<String> occupied = workspace.foldedFiles();
        Budget budget = new Budget();
        if (files.contains("terrain.png")) {
            unstitchAtlas(workspace, occupied, budget, "terrain.png", BLOCKS, Rules.BLOCK_TILES);
        }
        if (files.contains("gui/items.png")) {
            unstitchAtlas(workspace, occupied, budget, "gui/items.png", ITEMS, Rules.ITEM_TILES);
        }
    }

    private static void unstitchAtlas(UpgradeWorkspace workspace, Set<String> occupied, Budget budget,
                                      String name, String domain, Map<Integer, String> tiles) throws IOException {
        BufferedImage image;
        try {
            image = UpgradePng.atlas(workspace.path(name), GRID, GRID);
        } catch (IOException e) {
            workspace.warn("Legacy atlas " + name + " not split, retaining original image: " + e.getMessage());
            return;
        }
        int width = image.getWidth() / GRID;
        int height = image.getHeight() / GRID;
        int written = 0;
        int protectedTiles = 0;
        int limited = 0;
        try {
            for (Map.Entry<Integer, String> entry : tiles.entrySet()) {
                String target = domain + entry.getValue() + ".png";
                List<String> finalPaths = Rules.PATHS.get(target);
                boolean needed = false;
                for (String finalPath : finalPaths) {
                    if (canPlaceTexture(workspace, occupied, finalPath)) {
                        needed = true;
                        break;
                    }
                }
                if (!needed || !canPlaceTexture(workspace, occupied, target)) {
                    protectedTiles++;
                    continue;
                }
                if (!budget.reserve((long) width * height, 0)) {
                    limited++;
                    continue;
                }
                int index = entry.getKey();
                // 子图沿用原始光栅和色彩模型，不做缩放、混合或精度转换。
                BufferedImage tile = image.getSubimage(index % GRID * width, index / GRID * height, width, height);
                UpgradePng.writeNew(workspace.path(target), tile);
                occupied.add(UpgradeWorkspace.fold(target));
                written++;
            }
        } finally {
            image.flush();
        }
        int unverified = GRID * GRID - tiles.size();
        if (limited == 0) {
            // 格式 1+ 不再读取图集大图：所需瓦片全部落盘后才删除，未切出的瓦片由原版默认资源兜底。
            workspace.deleteFile(name);
        }
        workspace.warn("Legacy atlas " + name + ": extracted " + written + " tiles, " + protectedTiles
                + " tiles not overwritten due to explicit loose textures, sidecars, or path collisions, " + unverified
                + " tiles have no verifiable mapping across versions (including unassigned slots); "
                + (limited == 0
                        ? "removed the original atlas image, unsplit tiles fall back to vanilla or require manual migration."
                        : "retained the original atlas image because " + limited
                                + " tiles exceeded the output pixel budget and were not extracted."));
        workspace.warn("Legacy atlas " + name + ": procedural animations lacking complete frame strips ("
                + (BLOCKS.equals(domain) ? "fire, water, lava, etc." : "clock, compass, etc.")
                + ") are not reconstructed from single tiles; loose textures can still be migrated if present.");
    }

    public static void toResourcePack(UpgradeWorkspace workspace) throws IOException {
        // 该入口只接受旧包。遇到现代元数据时不退回到旧格式或覆盖原声明。
        if (Files.exists(workspace.path("pack.mcmeta"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Legacy texture migration does not overwrite existing pack.mcmeta");
        }
        List<String> files = workspace.files();
        Set<String> exact = new HashSet<String>(files);
        Set<String> occupied = workspace.foldedFiles();
        Budget budget = new Budget();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        List<Placement> placements = new ArrayList<Placement>();
        List<String> unknown = new ArrayList<String>();
        List<String> removed = new ArrayList<String>();
        List<String> conflicts = new ArrayList<String>();
        List<String> obsoleteTexts = new ArrayList<String>();
        for (String source : files) {
            List<String> declaredTargets = Rules.PATHS.get(source);
            if (declaredTargets == null) {
                if (isUnknownLegacyFile(source, exact)) {
                    unknown.add(source);
                }
                continue;
            }
            if (declaredTargets.isEmpty()) {
                removed.add(source);
                continue;
            }
            if (GLYPH_WIDTHS.equals(source) && Files.size(workspace.path(source)) != GLYPH_WIDTH_BYTES) {
                workspace.warn("Legacy glyph width table " + source + " is not 65536 bytes; retaining original file, vanilla glyph widths not replaced.");
                continue;
            }
            boolean png = source.endsWith(".png");
            boolean legacySidecar = png && exact.contains(source + ".mcmeta");
            List<String> targets = new ArrayList<String>();
            for (String target : declaredTargets) {
                if (png ? canPlaceTexture(workspace, occupied, target) : !workspace.isOccupied(occupied, target)) {
                    targets.add(target);
                } else {
                    conflicts.add(source + " -> " + target);
                }
            }
            if (targets.isEmpty()) {
                continue;
            }
            String generated = png ? metadata(workspace, exact, source, targets.get(0), legacySidecar, obsoleteTexts) : null;
            if (png && targets.size() > 1) {
                limitCopies(workspace, budget, source, targets, legacySidecar, generated);
            }
            String primary = targets.get(0);
            for (String target : targets) {
                occupied.add(UpgradeWorkspace.fold(target));
                if (png) {
                    occupied.add(UpgradeWorkspace.fold(target + ".mcmeta"));
                }
            }
            moves.put(source, primary);
            if (legacySidecar) {
                moves.put(source + ".mcmeta", primary + ".mcmeta");
            }
            if (targets.size() > 1 || generated != null) {
                placements.add(new Placement(primary, targets.subList(1, targets.size()), legacySidecar, generated));
            }
        }
        // 先生成 mcmeta 文本：pack.txt 在成功读取后与动画文本一并进入待删除清单。
        String mcmeta = packMetadata(workspace, obsoleteTexts);
        workspace.moveFiles(moves);
        for (Placement placement : placements) {
            placement.write(workspace);
        }
        // 无目标的声明文件与已消费的旧版动画文本在新版均无读取方：删除，交由警告记录去向。
        for (String source : removed) {
            workspace.deleteFile(source);
            workspace.deleteFile(source + ".mcmeta");
        }
        for (String text : obsoleteTexts) {
            workspace.deleteFile(text);
        }
        warnPaths(workspace, "No verifiable format 1 mappings, retaining legacy paths (possible mod/patch or version-specific textures)", unknown);
        warnPaths(workspace, "Vanilla migration declaration has no format 1 target, removed the unused legacy files", removed);
        warnPaths(workspace, "Preserving explicit targets or conflicting paths, not overwriting textures/sidecars", conflicts);
        workspace.writeText("pack.mcmeta", mcmeta);
    }

    private static String metadata(UpgradeWorkspace workspace, Set<String> exact, String source, String target,
                                   boolean legacySidecar, List<String> obsoleteTexts) throws IOException {
        String textFile = replacePngExtension(source, ".txt");
        if (legacySidecar) {
            if (inLooseDomain(source) && exact.contains(textFile)) {
                workspace.warn("Legacy animation " + textFile + " removed; explicit sidecar " + source + ".mcmeta takes precedence");
                obsoleteTexts.add(textFile);
            }
            return null;
        }
        String sampling = samplingMetadata(target);
        if (sampling != null || !inLooseDomain(source) || !exact.contains(textFile)) {
            return sampling;
        }
        try {
            Png png = UpgradePng.dimensions(workspace.path(source));
            String generated = animationMetadata(source, png, readUtf8(workspace.path(textFile)));
            obsoleteTexts.add(textFile);
            return generated;
        } catch (IOException e) {
            // 生成失败时文本是帧序列的唯一记录：保留原文并警告。
            workspace.warn("Legacy animation " + textFile + " did not generate sidecar, preserving original text: " + e.getMessage());
            return null;
        }
    }

    private static String animationMetadata(String source, Png png, String specification) throws IOException {
        if (png.height % png.width != 0) {
            throw new IOException("PNG is not a vertical strip of square frames");
        }
        int frameCount = png.height / png.width;
        if (specification.trim().isEmpty()) {
            if ((source.equals(ITEMS + "clock.png") && frameCount == 64)
                    || (source.equals(ITEMS + "compass.png") && frameCount == 32)) {
                return "{\"animation\":{}}\n";
            }
            throw new IOException("Only vanilla frame counts for clock and compass can use empty definitions");
        }
        List<Object> frames = new ArrayList<Object>();
        for (String line : specification.split("\\r\\n|\\r|\\n")) {
            if (line.trim().isEmpty()) {
                continue;
            }
            for (String token : line.split(",", -1)) {
                String frame = token.trim();
                if (frame.isEmpty()) {
                    continue;
                }
                if (frames.size() >= MAX_FRAMES || !FRAME.matcher(frame).matches()) {
                    throw new IOException("Invalid frame definition or frame list too long");
                }
                int star = frame.indexOf('*');
                long index = Long.parseLong(star < 0 ? frame : frame.substring(0, star).trim());
                long ticks = star < 0 ? 1 : Long.parseLong(frame.substring(star + 1).trim());
                if (index >= frameCount || ticks < 1 || ticks > Integer.MAX_VALUE) {
                    throw new IOException("Frame index or duration out of bounds");
                }
                if (ticks == 1) {
                    frames.add(index);
                } else {
                    Map<String, Long> timed = new LinkedHashMap<String, Long>();
                    timed.put("index", index);
                    timed.put("time", ticks);
                    frames.add(timed);
                }
            }
        }
        if (frames.isEmpty()) {
            throw new IOException("No valid frames");
        }
        return Json.write(Collections.singletonMap("animation", Collections.singletonMap("frames", frames))) + "\n";
    }

    private static String samplingMetadata(String target) {
        // Mojang TextureEnder 同一固定提交的 texture_txt_to_mcmeta.txt：只为存在的目标补缺失侧车。
        switch (target) {
            case NAMESPACE + "textures/misc/enchanted_item_glint.png":
            case NAMESPACE + "textures/misc/pumpkinblur.png":
            case NAMESPACE + "textures/misc/vignette.png":
                return "{\"texture\":{\"blur\":true}}\n";
            case NAMESPACE + "textures/misc/shadow.png":
                return "{\"texture\":{\"clamp\":true}}\n";
            default:
                return null;
        }
    }

    private static void limitCopies(UpgradeWorkspace workspace, Budget budget, String source, List<String> targets,
                                    boolean legacySidecar, String generated) throws IOException {
        Path path = workspace.path(source);
        long pixels;
        long bytes;
        try {
            Png png = UpgradePng.dimensions(path);
            pixels = (long) png.width * png.height;
            bytes = Files.size(path);
            if (legacySidecar) {
                long sidecarBytes = Files.size(workspace.path(source + ".mcmeta"));
                if (sidecarBytes > MAX_TEXT_BYTES) {
                    throw new IOException("Original sidecar exceeds copy budget");
                }
                bytes += sidecarBytes;
            } else if (generated != null) {
                bytes += generated.getBytes(StandardCharsets.UTF_8).length;
            }
        } catch (IOException e) {
            workspace.warn("One-to-many texture " + source + " only migrated to " + targets.get(0) + ": " + e.getMessage());
            targets.subList(1, targets.size()).clear();
            return;
        }
        for (int i = 1; i < targets.size(); i++) {
            if (!budget.reserve(pixels, bytes)) {
                workspace.warn("Additional targets for one-to-many texture " + source + " exceeded copy budget: " + targets.subList(i, targets.size()));
                targets.subList(i, targets.size()).clear();
                break;
            }
        }
    }

    private static String packMetadata(UpgradeWorkspace workspace, List<String> obsoleteTexts) throws IOException {
        String description = "Converted legacy texture pack";
        if (workspace.hasFile("pack.txt")) {
            try {
                String text = readUtf8(workspace.path("pack.txt"));
                String first = text.split("\\r\\n|\\r|\\n", 2)[0];
                if (!first.trim().isEmpty()) {
                    description = first;
                }
                obsoleteTexts.add("pack.txt");
            } catch (IOException e) {
                workspace.warn("pack.txt could not be read as limited-length UTF-8; retaining original and using default description");
            }
        }
        Map<String, Object> metadata = new LinkedHashMap<String, Object>();
        metadata.put("pack_format", 1);
        metadata.put("description", description);
        return Json.write(Collections.singletonMap("pack", metadata)) + "\n";
    }

    private static String readUtf8(Path path) throws IOException {
        if (Files.size(path) > MAX_TEXT_BYTES) {
            throw new IOException("Text exceeds size limit");
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            StringBuilder result = new StringBuilder();
            char[] buffer = new char[2048];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                if (result.length() + count > MAX_TEXT_BYTES) {
                    throw new IOException("Text exceeds size limit");
                }
                result.append(buffer, 0, count);
            }
            return result.length() > 0 && result.charAt(0) == '\uFEFF' ? result.substring(1) : result.toString();
        }
    }

    private static boolean inLooseDomain(String name) {
        return name.startsWith(BLOCKS) || name.startsWith(ITEMS);
    }

    private static String replacePngExtension(String path, String extension) {
        return path.substring(0, path.length() - ".png".length()) + extension;
    }

    private static boolean isUnknownLegacyFile(String source, Set<String> exact) {
        if (source.startsWith("assets/") || source.equals("pack.png") || source.equals("pack.txt")
                || source.equals("terrain.png") || source.equals("gui/items.png")) {
            return false;
        }
        if (source.endsWith(".png.mcmeta")) {
            String png = source.substring(0, source.length() - ".mcmeta".length());
            return !exact.contains(png) || !Rules.PATHS.containsKey(png);
        }
        if (inLooseDomain(source) && source.endsWith(".txt")) {
            String png = source.substring(0, source.length() - ".txt".length()) + ".png";
            return !exact.contains(png) || !isKnownLooseTexture(png);
        }
        String lower = UpgradeWorkspace.fold(source);
        return lower.endsWith(".png") || lower.startsWith("anim/") || lower.startsWith("ctm/")
                || lower.startsWith("mcpatcher/") || lower.startsWith("optifine/");
    }

    private static void warnPaths(UpgradeWorkspace workspace, String message, List<String> paths) {
        if (!paths.isEmpty()) {
            workspace.warn(message + " (" + paths.size() + " items): "
                    + paths.subList(0, Math.min(paths.size(), WARNING_PREVIEW))
                    + (paths.size() > WARNING_PREVIEW ? "..." : ""));
        }
    }

    private static boolean canPlaceTexture(UpgradeWorkspace workspace, Set<String> occupied, String target)
            throws IOException {
        // 孤立目标侧车也不能自动挂到不相关的新纹理上。
        return !workspace.isOccupied(occupied, target) && !workspace.isOccupied(occupied, target + ".mcmeta");
    }

    private static final class Budget {
        private long pixels;
        private long bytes;

        boolean reserve(long addedPixels, long addedBytes) {
            if (addedPixels > MAX_PIXELS - pixels || addedBytes > MAX_COPY_BYTES - bytes) {
                return false;
            }
            pixels += addedPixels;
            bytes += addedBytes;
            return true;
        }
    }

    private static final class Placement {
        final String primary;
        final List<String> copies;
        final boolean existingSidecar;
        final String generatedSidecar;

        Placement(String primary, List<String> copies, boolean existingSidecar, String generatedSidecar) {
            this.primary = primary;
            this.copies = copies;
            this.existingSidecar = existingSidecar;
            this.generatedSidecar = generatedSidecar;
        }

        void write(UpgradeWorkspace workspace) throws IOException {
            if (generatedSidecar != null) {
                workspace.writeText(primary + ".mcmeta", generatedSidecar);
            }
            for (String copy : copies) {
                workspace.copyFile(primary, copy);
                if (existingSidecar || generatedSidecar != null) {
                    workspace.copyFile(primary + ".mcmeta", copy + ".mcmeta");
                }
            }
        }
    }

    private static final class Rules {
        static final Map<String, List<String>> PATHS = readPaths();
        static final Map<Integer, String> BLOCK_TILES;
        static final Map<Integer, String> ITEM_TILES;

        static {
            Map<Integer, String> blocks = new LinkedHashMap<Integer, String>();
            Map<Integer, String> items = new LinkedHashMap<Integer, String>();
            readAtlas(blocks, items);
            BLOCK_TILES = Collections.unmodifiableMap(blocks);
            ITEM_TILES = Collections.unmodifiableMap(items);
        }

        private static void readAtlas(Map<Integer, String> blocks, Map<Integer, String> items) {
            String resource = "/viarp/migrations/legacy/atlas-shared.tsv";
            InputStream input = LegacyTextureUpgrade.class.getResourceAsStream(resource);
            if (input == null) {
                throw new IllegalStateException("Missing legacy atlas rules: " + resource);
            }
            Set<String> sources = new HashSet<String>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] fields = line.split("\t", -1);
                    if (fields.length != 4 || (!"terrain".equals(fields[0]) && !"items".equals(fields[0]))) {
                        throw new IOException("Malformed legacy atlas rule: " + line);
                    }
                    boolean terrain = "terrain".equals(fields[0]);
                    Map<Integer, String> tiles = terrain ? blocks : items;
                    int x = coordinate(fields[1]);
                    int y = coordinate(fields[2]);
                    String source = (terrain ? BLOCKS : ITEMS) + fields[3] + ".png";
                    List<String> targets = PATHS.get(source);
                    if (targets == null || targets.isEmpty() || !sources.add(source)
                            || tiles.put(x + GRID * y, fields[3]) != null) {
                        throw new IOException("Duplicate or unresolved legacy atlas rule: " + line);
                    }
                }
                if (blocks.isEmpty() || items.isEmpty()) {
                    throw new IOException("Missing terrain or item atlas coordinates");
                }
            } catch (IOException e) {
                throw new IllegalStateException("Cannot load legacy atlas rules: " + resource, e);
            }
        }

        private static int coordinate(String field) throws IOException {
            try {
                int value = Integer.parseInt(field);
                if (value >= 0 && value < GRID) {
                    return value;
                }
            } catch (NumberFormatException e) {
                throw new IOException("Invalid legacy atlas coordinate: " + field, e);
            }
            throw new IOException("Out-of-range legacy atlas coordinate: " + field);
        }

        private static Map<String, List<String>> readPaths() {
            String resource = "/viarp/migrations/legacy/texture-paths.tsv";
            InputStream input = LegacyTextureUpgrade.class.getResourceAsStream(resource);
            if (input == null) {
                throw new IllegalStateException("Missing legacy texture path rules: " + resource);
            }
            Map<String, List<String>> paths = new LinkedHashMap<String, List<String>>();
            Set<String> destinations = new HashSet<String>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int tab = line.indexOf('\t');
                    if (tab < 1 || tab == line.length() - 1) {
                        throw new IOException("Malformed legacy texture path rule: " + line);
                    }
                    String source = line.substring(0, tab);
                    List<String> targets = new ArrayList<String>();
                    String mapping = line.substring(tab + 1);
                    if (!mapping.equals("-")) {
                        for (String value : mapping.split(" ")) {
                            String target = "=".equals(value) ? source : value;
                            if (target.isEmpty() || !destinations.add(UpgradeWorkspace.fold(target))) {
                                throw new IOException("Duplicate or empty legacy texture target: " + target);
                            }
                            targets.add(NAMESPACE + target);
                        }
                    }
                    if (paths.put(source, Collections.unmodifiableList(targets)) != null) {
                        throw new IOException("Duplicate legacy texture source: " + source);
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("Cannot load legacy texture path rules: " + resource, e);
            }
            return Collections.unmodifiableMap(paths);
        }
    }
}
