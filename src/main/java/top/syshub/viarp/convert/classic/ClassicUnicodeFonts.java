package top.syshub.viarp.convert.classic;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 15：仅迁移能从本包字形和宽度完整还原的单色旧字体。 */
final class ClassicUnicodeFonts {
    private static final String VANILLA = UpgradeWorkspace.VANILLA;
    private static final String VANILLA_SIZES = VANILLA + "font/glyph_sizes.bin";
    private static final String VANILLA_TEMPLATE = "minecraft:font/unicode_page_%s.png";
    private static final String FALLBACK = VANILLA + "font/include/unifont.json";
    private static final String OUTPUT = "viarp:font/migration/legacy_unicode/";
    private static final int SIZE_TABLE_BYTES = 65536;
    private static final int MAX_FONT_JSON = 1024 * 1024;
    private static final int MAX_GLYPHS = SIZE_TABLE_BYTES * 2;
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private ClassicUnicodeFonts() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        Set<String> names = new HashSet<String>(files);
        Set<String> occupied = workspace.foldedFiles();
        Budget budget = new Budget();
        int nextId = 0;
        // 23w17a 起 legacy_unicode 解析器被移除：成功转换后，宽度表与字形页在新版已无消费者。
        // consumed 记录被成功迁移吃掉的输入（fold 后），retained 记录仍被存活 provider 引用的输入；删除时取差集。
        Set<String> consumed = new HashSet<String>();
        Set<String> retained = new HashSet<String>();
        for (String file : files) {
            if (!file.matches("assets/[a-z0-9_.-]+/font/[a-z0-9_./-]+\\.json")) {
                continue;
            }
            List<Generated> generated = new ArrayList<Generated>();
            List<String> pendingSizes = new ArrayList<String>();
            List<String> pendingPages = new ArrayList<String>();
            String result;
            try {
                Map<String, Object> root = readDocument(workspace, file);
                if (!(root.get("providers") instanceof List)) {
                    continue;
                }
                List<?> providers = (List<?>) root.get("providers");
                List<Object> replacements = new ArrayList<Object>(providers);
                for (int i = 0; i < providers.size(); i++) {
                    Map<String, Object> provider = JsonAccess.object(providers.get(i));
                    if (provider == null) {
                        continue;
                    }
                    Object type = provider.get("type");
                    recordBitmapReference(provider, type, retained);
                    if (!"legacy_unicode".equals(type) && !"minecraft:legacy_unicode".equals(type)) {
                        continue;
                    }
                    // 目标按整个 providers 列表解码；任一旧 provider 不能转换，就完整保留该定义。
                    String sizes = resourcePath(provider.get("sizes"), "", "");
                    String template = requireTemplate(provider.get("template"));
                    pendingSizes.add(UpgradeWorkspace.fold(sizes));
                    pendingPages.addAll(templatePages(occupied, template));
                    Generated converted = encode(workspace, names, sizes, template, nextId++, budget);
                    checkTarget(workspace, occupied, resourcePath(converted.id, "", ".zip"));
                    generated.add(converted);
                    Map<String, Object> updated = new LinkedHashMap<String, Object>(provider);
                    updated.remove("sizes");
                    updated.remove("template");
                    updated.putAll(converted.provider());
                    replacements.set(i, updated);
                }
                if (generated.isEmpty()) {
                    // 定义未重写：旧输入仍被这个文件引用，不能删除。
                    retained.addAll(pendingSizes);
                    retained.addAll(pendingPages);
                    continue;
                }
                consumed.addAll(pendingSizes);
                consumed.addAll(pendingPages);
                root.put("providers", replacements);
                result = Json.write(root) + "\n";
            } catch (IOException e) {
                // 这里只捕获预检错误；发布失败需让工作树事务失败而不是返回不完整资源包。
                retained.addAll(pendingSizes);
                retained.addAll(pendingPages);
                workspace.warn("Format 15 [" + file + "] font definition not migrated: " + e.getMessage());
                continue;
            }
            for (Generated font : generated) {
                writeZip(workspace, font);
            }
            workspace.writeText(file, result);
        }
        if (hasBareInputs(names)) {
            Generated bare;
            try {
                if (occupied.contains(UpgradeWorkspace.fold(VANILLA + "font/default.json"))
                        || occupied.contains(UpgradeWorkspace.fold(VANILLA + "font/uniform.json"))) {
                    throw new IOException("default/uniform font definition already exists; implicit fallback not inferred or overridden");
                }
                checkTarget(workspace, occupied, FALLBACK);
                bare = encode(workspace, names, VANILLA_SIZES, VANILLA_TEMPLATE, nextId, budget);
                checkTarget(workspace, occupied, resourcePath(bare.id, "", ".zip"));
            } catch (IOException e) {
                workspace.warn("Format 15 legacy default Unicode font: retaining original files; " + e.getMessage());
                deleteConsumedInputs(workspace, files, consumed, retained);
                return;
            }
            consumed.add(UpgradeWorkspace.fold(VANILLA_SIZES));
            consumed.addAll(templatePages(occupied, VANILLA_TEMPLATE));
            writeZip(workspace, bare);
            String result = Json.write(Collections.singletonMap("providers", Collections.singletonList(bare.provider()))) + "\n";
            workspace.writeNewText(FALLBACK, result);
        }
        deleteConsumedInputs(workspace, files, consumed, retained);
    }

    /** 列出包内实际存在的模板字形页（fold 后路径），只有这些是 legacy_unicode 真正读取过的输入。 */
    private static List<String> templatePages(Set<String> occupied, String template) throws IOException {
        List<String> result = new ArrayList<String>();
        for (int page = 0; page < 256; page++) {
            String pagePath = resourcePath(template.replace("%s", String.format(Locale.ROOT, "%02x", page)), "textures/", ".png");
            String folded = UpgradeWorkspace.fold(pagePath);
            if (occupied.contains(folded)) {
                result.add(folded);
            }
        }
        return result;
    }

    /** bitmap provider 的 file 字段在重写后仍然存活，它引用的贴图必须保留。 */
    private static void recordBitmapReference(Map<String, Object> provider, Object type, Set<String> retained) {
        if (!"bitmap".equals(type) && !"minecraft:bitmap".equals(type)) {
            return;
        }
        Object value = provider.get("file");
        if (!(value instanceof String)) {
            return;
        }
        String raw = (String) value;
        if (!raw.endsWith(".png")) {
            raw = raw + ".png";
        }
        try {
            retained.add(UpgradeWorkspace.fold(resourcePath(raw, "textures/", ".png")));
        } catch (IOException ignored) {
            // 无法解析的引用不构成有效消费者。
        }
    }

    /** 删除已被成功转换消费、且无任何存活引用的旧输入；保留仍在使用的文件与孤立 sidecar 一并清理。 */
    private static void deleteConsumedInputs(UpgradeWorkspace workspace, List<String> files, Set<String> consumed, Set<String> retained) throws IOException {
        for (String file : files) {
            String folded = UpgradeWorkspace.fold(file);
            if (!consumed.contains(folded) || retained.contains(folded)) {
                continue;
            }
            workspace.deleteFile(file);
            if (workspace.hasFile(folded + ".mcmeta")) {
                workspace.deleteFile(folded + ".mcmeta");
            }
        }
    }

    private static Map<String, Object> readDocument(UpgradeWorkspace workspace, String file) throws IOException {
        Path path = workspace.path(file);
        if (Files.size(path) > MAX_FONT_JSON) {
            throw new IOException("Font JSON exceeds read limit");
        }
        String raw = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(path))).toString();
        try {
            return Json.parseObjectRejectingDuplicateKeys(raw);
        } catch (StackOverflowError e) {
            throw new IOException("Font JSON nested too deeply", e);
        }
    }

    private static boolean hasBareInputs(Set<String> names) {
        if (names.contains(VANILLA_SIZES)) {
            return true;
        }
        for (String name : names) {
            if (name.matches(VANILLA + "textures/font/unicode_page_[0-9a-f]{2}\\.png")) {
                return true;
            }
        }
        return false;
    }

    private static Generated encode(UpgradeWorkspace workspace, Set<String> names, String sizes, String template,
            int ordinal, Budget budget) throws IOException {
        if (!names.contains(sizes) || Files.size(workspace.path(sizes)) != SIZE_TABLE_BYTES) {
            throw new IOException("Missing or invalid length for 65536-byte glyph width table: " + sizes);
        }
        byte[] widths = Files.readAllBytes(workspace.path(sizes));
        int count = 0;
        for (byte width : widths) {
            if (width != 0) {
                count++;
            }
        }
        if (count == 0) {
            throw new IOException("Width table contains no recoverable glyphs");
        }
        if (count > budget.remainingGlyphs) {
            throw new IOException("Exceeded legacy glyph migration budget");
        }
        budget.remainingGlyphs -= count;
        StringBuilder lines = new StringBuilder(count * 70);
        for (int page = 0; page < 256; page++) {
            int start = page << 8;
            boolean used = false;
            for (int i = start; i < start + 256; i++) {
                used |= widths[i] != 0;
            }
            if (!used) {
                continue;
            }
            String pageKey = String.format(Locale.ROOT, "%02x", page);
            String pagePath = resourcePath(template.replace("%s", pageKey), "textures/", ".png");
            if (!names.contains(pagePath)) {
                throw new IOException("Missing Unicode glyph page; will not infer page contents from other packs or vanilla: " + pagePath);
            }
            UpgradePng.Png size = UpgradePng.dimensions(workspace.path(pagePath));
            if (size.width != 256 || size.height != 256) {
                throw new IOException("Legacy font reader only accepts 256x256 pages: " + pagePath);
            }
            BufferedImage image = UpgradePng.atlas(workspace.path(pagePath), 256, 256);
            for (int bits : image.getColorModel().getComponentSize()) {
                if (bits > 8) {
                    throw new IOException("PNG sample depth exceeds 8 bits; cross-decoder quantization not inferred: " + pagePath);
                }
            }
            for (int codepoint = start; codepoint < start + 256; codepoint++) {
                int widthByte = widths[codepoint] & 255;
                if (widthByte == 0) {
                    continue;
                }
                int left = widthByte >>> 4;
                int right = widthByte & 15;
                if (left > right || (codepoint >= 0xd800 && codepoint <= 0xdfff)) {
                    throw new IOException("Invalid glyph crop or Unicode code point: U+" + Integer.toHexString(codepoint));
                }
                appendHex(lines, codepoint);
                lines.append(':');
                int x = (codepoint & 15) * 16;
                int y = ((codepoint >>> 4) & 15) * 16;
                for (int row = 0; row < 16; row++) {
                    int bits = 0;
                    for (int column = left; column <= right; column++) {
                        int argb = image.getRGB(x + column, y + row);
                        if ((argb >>> 24) == 0) {
                            continue;
                        }
                        if (argb != 0xffffffff) {
                            throw new IOException("有彩色或半透明可见像素，unihex 无法保真："
                                    + pagePath + " U+" + Integer.toHexString(codepoint));
                        }
                        bits |= 1 << (15 - column);
                    }
                    appendHex(lines, bits);
                }
                lines.append('\n');
            }
        }
        byte[] glyphs = lines.toString().getBytes(StandardCharsets.US_ASCII);
        String id = OUTPUT + digest(glyphs) + "-" + ordinal + ".zip";
        return new Generated(id, glyphs, sizeOverrides(widths));
    }

    /** ZIP 由整个资源包栈按名称查找，不同内容不能使用同一名称。 */
    private static String digest(byte[] glyphs) {
        try {
            byte[] sha = MessageDigest.getInstance("SHA-256").digest(glyphs);
            StringBuilder result = new StringBuilder(64);
            for (byte value : sha) {
                result.append(HEX[(value & 255) >>> 4]).append(HEX[value & 15]);
            }
            return UpgradeWorkspace.fold(result.toString());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void appendHex(StringBuilder out, int value) {
        for (int shift = 12; shift >= 0; shift -= 4) {
            out.append(HEX[(value >>> shift) & 15]);
        }
    }

    private static List<Map<String, Object>> sizeOverrides(byte[] widths) {
        List<Map<String, Object>> overrides = new ArrayList<Map<String, Object>>();
        for (int high = widths.length - 1; high >= 0;) {
            if (widths[high] == 0) {
                high--;
                continue;
            }
            int low = high;
            while (low > 0 && widths[low - 1] == widths[high]) {
                low--;
            }
            int width = widths[high] & 255;
            Map<String, Object> entry = new LinkedHashMap<String, Object>();
            entry.put("from", codepointString(low));
            // 1.20 的解码器拒绝 from==to。扩大单点区间时只会触及未列字形或已处理的字形。
            entry.put("to", codepointString(low == high ? (high == 0xd7ff ? 0xe000 : high + 1) : high));
            entry.put("left", width >>> 4);
            entry.put("right", width & 15);
            overrides.add(entry);
            high = low - 1;
        }
        return overrides;
    }

    private static String codepointString(int codepoint) {
        return new String(Character.toChars(codepoint));
    }

    private static void writeZip(UpgradeWorkspace workspace, Generated font) throws IOException {
        Path path = workspace.path(resourcePath(font.id, "", ".zip"));
        Files.createDirectories(path.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path, StandardOpenOption.CREATE_NEW))) {
            ZipEntry entry = new ZipEntry("glyphs.hex");
            entry.setTime(0L);
            zip.putNextEntry(entry);
            zip.write(font.glyphs);
            zip.closeEntry();
        }
    }

    private static String requireTemplate(Object value) throws IOException {
        if (!(value instanceof String)) {
            throw new IOException("Missing legacy font template");
        }
        String template = (String) value;
        int token = template.indexOf('%');
        if (token < 0 || !template.startsWith("%s", token) || template.indexOf('%', token + 2) >= 0) {
            throw new IOException("Only a single %s page index is supported in legacy font template");
        }
        resourcePath(template.replace("%s", "00"), "textures/", ".png");
        return template;
    }

    private static String resourcePath(Object resource, String prefix, String suffix) throws IOException {
        if (!(resource instanceof String)) {
            throw new IOException("Missing legacy font resource location");
        }
        String value = (String) resource;
        int colon = value.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : value.substring(0, colon);
        String path = colon < 0 ? value : value.substring(colon + 1);
        if (!namespace.matches("[a-z0-9_.-]+") || namespace.equals(".") || namespace.equals("..")
                || !path.matches("[a-z0-9_./-]+") || !path.endsWith(suffix)) {
            throw new IOException("Unsupported legacy font resource location: " + value);
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IOException("Unsafe legacy font resource path: " + value);
            }
        }
        return "assets/" + namespace + "/" + prefix + path;
    }

    private static void checkTarget(UpgradeWorkspace workspace, Set<String> occupied, String target) throws IOException {
        if (workspace.isPresent(occupied, target)) {
            throw new IOException("Existing target preserved: " + target);
        }
        if (workspace.hasBlockedParent(occupied, target)) {
            throw new IOException("Target parent path occupied by a resource file: " + target);
        }
    }

    private static final class Budget {
        int remainingGlyphs = MAX_GLYPHS;
    }

    private static final class Generated {
        final String id;
        final byte[] glyphs;
        final List<Map<String, Object>> overrides;

        Generated(String id, byte[] glyphs, List<Map<String, Object>> overrides) {
            this.id = id;
            this.glyphs = glyphs;
            this.overrides = overrides;
        }

        Map<String, Object> provider() {
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("type", "unihex");
            result.put("hex_file", id);
            result.put("size_overrides", overrides);
            return result;
        }
    }
}
