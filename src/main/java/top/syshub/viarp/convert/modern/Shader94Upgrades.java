package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 94.0 的着色器 uniform 契约：DynamicTransforms 与 Globals 的成员重排、ChunkSection 只保留
 * ChunkPosition/ChunkVisibility（ModelViewMat 与 TextureSize 移到新的 TerrainUniform）、
 * terrain 着色器按 MULTIDRAW_TERRAIN 切换实例属性，OIT include 在显式深度模式下写 gl_FragDepth。
 * 旧覆写仍能编译，但会整体错位读到别的成员，所以按原版写法精确改写；无法识别的写法保留并告警。
 */
final class Shader94Upgrades {

    private static final int FORMAT = 94;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String TERRAIN_VERTEX = SHADERS + "core/terrain.vsh";
    private static final String TERRAIN_FRAGMENT = SHADERS + "core/terrain.fsh";
    private static final String OIT_ADD = SHADERS + "include/oit_add_transmittance.glsl";
    private static final String OIT_SAMPLE = SHADERS + "include/oit_sample.glsl";
    private static final String CONTEXT = "Format 94 shader";

    private static final List<String> DYNAMIC_TRANSFORMS = Arrays.asList(
            "mat4 ModelViewMat", "mat4 TextureMat", "vec4 ColorModulator", "vec3 ModelOffset");
    private static final List<String> GLOBALS = Arrays.asList(
            "ivec3 CameraBlockPos", "float GlintAlpha", "vec3 CameraOffset", "float GameTime",
            "vec2 ScreenSize", "int MenuBlurRadius", "int UseRgss");
    private static final List<String> CHUNK_SECTION_OLD = Arrays.asList(
            "mat4 ModelViewMat", "float ChunkVisibility", "ivec2 TextureSize", "ivec3 ChunkPosition");
    private static final List<String> CHUNK_SECTION = Arrays.asList(
            "ivec3 ChunkPosition", "float ChunkVisibility");

    private static final Pattern CHUNK_INCLUDE = Pattern.compile(
            "(?m)^([ \\t]*)#(include|moj_import)[ \\t]*<minecraft:chunksection\\.glsl>[ \\t]*$");
    private static final Pattern IN_LAYOUT = Pattern.compile("(?m)^([ \\t]*)layout\\(location = \\d+\\) in [^\\n]*;$");
    private static final Pattern OUT_LAYOUT = Pattern.compile("(?m)^([ \\t]*)layout\\(location = \\d+\\) out [^\\n]*;$");
    private static final String TERRAIN_INCLUDE = "minecraft:terrainglobals.glsl";
    private static final String MULTIDRAW = "MULTIDRAW_TERRAIN";
    private static final String DEPTH_GUARD = "#ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE";

    private Shader94Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateTerrain(workspace, TERRAIN_VERTEX, true);
        migrateTerrain(workspace, TERRAIN_FRAGMENT, false);
        reorderBlocks(workspace, "DynamicTransforms", DYNAMIC_TRANSFORMS);
        reorderBlocks(workspace, "Globals", GLOBALS);
        migrateChunkSection(workspace);
        addDepthGuard(workspace, OIT_ADD, true);
        addDepthGuard(workspace, OIT_SAMPLE, false);
    }

    /** 成员集合不变、只换顺序的块（DynamicTransforms、Globals）。 */
    private static void reorderBlocks(UpgradeWorkspace workspace, String block, List<String> order)
            throws IOException {
        String header = "uniform " + block + " {";
        for (String file : shaderFiles(workspace)) {
            String text = workspace.readText(file, CONTEXT);
            if (text == null || text.indexOf(header) < 0) {
                continue;
            }
            String migrated = rewriteBlocks(text, header, order, order);
            if (migrated == null) {
                workspace.warnFormat(FORMAT, file, "the " + block + " members are not the 93.0 set; the target "
                        + "reordered the block, so every member after the change reads the wrong value. "
                        + "Kept the block unchanged.");
                continue;
            }
            if (!migrated.equals(text)) {
                workspace.writeText(file, migrated);
            }
        }
    }

    /** ChunkSection 只剩 ChunkPosition/ChunkVisibility；ModelViewMat 与 TextureSize 移到 TerrainUniform。 */
    private static void migrateChunkSection(UpgradeWorkspace workspace) throws IOException {
        String header = "uniform ChunkSection {";
        boolean rewritten = false;
        for (String file : shaderFiles(workspace)) {
            String text = workspace.readText(file, CONTEXT);
            if (text == null || text.indexOf(header) < 0) {
                continue;
            }
            String migrated = rewriteBlocks(text, header, CHUNK_SECTION_OLD, CHUNK_SECTION);
            if (migrated == null) {
                workspace.warnFormat(FORMAT, file, "the ChunkSection members are not the 93.0 set; the block now "
                        + "declares only ChunkPosition and ChunkVisibility, while ModelViewMat and TextureSize "
                        + "moved to TerrainUniform. Kept the block unchanged.");
                continue;
            }
            if (!migrated.equals(text)) {
                workspace.writeText(file, migrated);
                rewritten = true;
            }
        }
        if (rewritten) {
            warnChunkSectionDependents(workspace);
        }
    }

    /**
     * 改完 ChunkSection 后，仍从它取 ModelViewMat/TextureSize 的着色器会失去声明。
     * terrain 已经改接 terrainglobals，其余自定义着色器无法在不猜测作者意图的前提下自动改。
     */
    private static void warnChunkSectionDependents(UpgradeWorkspace workspace) throws IOException {
        for (String file : shaderFiles(workspace)) {
            String text = workspace.readText(file, CONTEXT);
            if (text == null || text.indexOf("minecraft:chunksection.glsl") < 0) {
                continue;
            }
            boolean modelView = text.contains("ModelViewMat");
            boolean textureSize = text.contains("TextureSize");
            if (!modelView && !textureSize) {
                continue;
            }
            boolean terrain = text.contains(TERRAIN_INCLUDE) || text.contains("uniform TerrainUniform");
            boolean dynamic = text.contains("minecraft:dynamictransforms.glsl")
                    || text.contains("uniform DynamicTransforms");
            List<String> missing = new ArrayList<String>();
            if (modelView && !terrain && !dynamic) {
                missing.add("ModelViewMat");
            }
            if (textureSize && !terrain) {
                missing.add("TextureSize");
            }
            if (!missing.isEmpty()) {
                workspace.warnFormat(FORMAT, file, "chunksection no longer declares " + String.join(", ", missing)
                        + "; import terrainglobals.glsl (TerrainUniform) or take the value from another block.");
            }
        }
    }

    /**
     * terrain 在 94.0 有普通绘制与多重绘制两条路径：chunksection 只在普通路径下引入，
     * 多重绘制用实例属性提供 ChunkPosition/ChunkVisibility，ModelViewMat 与 TextureSize 来自 TerrainUniform。
     */
    private static void migrateTerrain(UpgradeWorkspace workspace, String expected, boolean vertex)
            throws IOException {
        String file = findFolded(workspace, expected);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || !CHUNK_INCLUDE.matcher(text).find() || text.contains(MULTIDRAW)) {
            return;
        }
        String migrated = migrateTerrainText(text, vertex);
        if (migrated == null) {
            workspace.warnFormat(FORMAT, file, "terrain now draws instanced chunks; the chunk section include must "
                    + "be guarded and ModelViewMat/TextureSize come from TerrainUniform. This variant could not be "
                    + "rewritten; kept unchanged.");
            return;
        }
        workspace.writeText(file, migrated);
    }

    private static String migrateTerrainText(String text, boolean vertex) {
        Matcher include = CHUNK_INCLUDE.matcher(text);
        if (!include.find()) {
            return null;
        }
        String indent = include.group(1);
        String directive = "#" + include.group(2);
        boolean hasTerrainInclude = text.contains(TERRAIN_INCLUDE);
        String result = text;
        if (vertex) {
            result = insertMainAssignment(result);
            if (result == null) {
                return null;
            }
            result = insertAfterLast(result, OUT_LAYOUT, indent + "#ifdef " + MULTIDRAW + "\n"
                    + indent + "layout(location = 4) flat out float ChunkVisibility;\n"
                    + indent + "#endif");
            if (result == null) {
                return null;
            }
        }
        result = insertAfterLast(result, IN_LAYOUT, indent + "#ifdef " + MULTIDRAW + "\n"
                + (vertex ? indent + "layout(location = 4) in ivec3 ChunkPosition;\n"
                        + indent + "layout(location = 5) in float InChunkVisibility;\n"
                        : indent + "layout(location = 4) flat in float ChunkVisibility;\n")
                + indent + "#endif");
        if (result == null) {
            return null;
        }
        Matcher again = CHUNK_INCLUDE.matcher(result);
        if (!again.find()) {
            return null;
        }
        int start = again.start();
        String guard = again.group(1) + "#ifndef " + MULTIDRAW + "\n"
                + again.group(1) + "    " + directive + " <minecraft:chunksection.glsl>\n"
                + again.group(1) + "#endif";
        result = result.substring(0, start) + guard + result.substring(again.end());
        if (!hasTerrainInclude) {
            result = result.substring(0, start) + again.group(1) + directive + " <" + TERRAIN_INCLUDE + ">\n"
                    + result.substring(start);
        }
        return result;
    }

    private static String insertMainAssignment(String text) {
        int main = text.indexOf("void main");
        if (main < 0) {
            return null;
        }
        int open = text.indexOf('{', main);
        int end = open < 0 ? -1 : matchingBrace(text, open);
        if (end < 0) {
            return null;
        }
        String indent = statementIndent(text, end);
        return text.substring(0, end) + indent + "#ifdef " + MULTIDRAW + "\n"
                + indent + "ChunkVisibility = InChunkVisibility;\n"
                + indent + "#endif\n" + text.substring(end);
    }

    private static String insertAfterLast(String text, Pattern pattern, String block) {
        Matcher matcher = pattern.matcher(text);
        int end = -1;
        while (matcher.find()) {
            end = matcher.end();
        }
        if (end < 0) {
            return null;
        }
        int lineEnd = text.indexOf('\n', end);
        lineEnd = lineEnd < 0 ? text.length() : lineEnd + 1;
        return text.substring(0, lineEnd) + block + "\n" + text.substring(lineEnd);
    }

    /** OIT include 在显式深度模式下必须自己写深度，否则深度缓冲会保留错误的片元深度。 */
    private static void addDepthGuard(UpgradeWorkspace workspace, String expected, boolean transmittance)
            throws IOException {
        String file = findFolded(workspace, expected);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains(DEPTH_GUARD)) {
            return;
        }
        String migrated = transmittance ? appendAtFunctionEnd(text, "void addTransmittance")
                : insertBeforeMarker(text, "float sampledTransmittance = sampleTransmittance(");
        if (migrated == null) {
            workspace.warnFormat(FORMAT, file, "the explicit depth guard could not be inserted; when "
                    + "RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE is defined the shader must write gl_FragDepth. "
                    + "Kept the file unchanged.");
            return;
        }
        workspace.writeText(file, migrated);
    }

    private static String appendAtFunctionEnd(String text, String marker) {
        int start = text.indexOf(marker);
        if (start < 0) {
            return null;
        }
        int open = text.indexOf('{', start);
        int end = open < 0 ? -1 : matchingBrace(text, open);
        if (end < 0) {
            return null;
        }
        String indent = statementIndent(text, end);
        return text.substring(0, end) + indent + DEPTH_GUARD + "\n"
                + indent + "gl_FragDepth = gl_FragCoord.z;\n"
                + indent + "#endif\n" + text.substring(end);
    }

    private static String insertBeforeMarker(String text, String marker) {
        int index = text.indexOf(marker);
        if (index < 0) {
            return null;
        }
        int start = text.lastIndexOf('\n', index) + 1;
        String indent = indentation(text, start);
        return text.substring(0, start) + indent + DEPTH_GUARD + "\n"
                + indent + "gl_FragDepth = gl_FragCoord.z;\n"
                + indent + "#endif\n" + text.substring(start);
    }

    /** uniform 块只含单行声明；按声明切分并保留注释、缩进与行尾。 */
    private static String rewriteBlocks(String text, String header, List<String> oldOrder, List<String> newOrder) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (true) {
            int start = text.indexOf(header, from);
            if (start < 0) {
                out.append(text, from, text.length());
                return out.toString();
            }
            int open = text.indexOf('{', start);
            int close = open < 0 ? -1 : text.indexOf('}', open);
            if (open < 0 || close < 0) {
                return null;
            }
            Body body = Body.parse(text.substring(open + 1, close));
            String rewritten;
            if (body.sameSequence(newOrder)) {
                rewritten = body.raw();
            } else if (body.sameSet(oldOrder)) {
                rewritten = body.reorder(newOrder);
                if (rewritten == null) {
                    return null;
                }
            } else {
                return null;
            }
            out.append(text, from, open + 1);
            out.append(rewritten);
            from = close;
        }
    }

    private static String statementIndent(String text, int end) {
        int i = end - 1;
        while (i >= 0 && (text.charAt(i) == '\n' || text.charAt(i) == '\r' || text.charAt(i) == ' '
                || text.charAt(i) == '\t')) {
            i--;
        }
        if (i < 0) {
            return "";
        }
        int start = text.lastIndexOf('\n', i) + 1;
        return indentation(text, start);
    }

    private static String indentation(String text, int start) {
        int end = start;
        while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return text.substring(start, end);
    }

    /** 注释里的括号不参与配对。 */
    private static int matchingBrace(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                while (i < text.length() && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < text.length() && !(text.charAt(i) == '*' && text.charAt(i + 1) == '/')) {
                    i++;
                }
                i++;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static List<String> shaderFiles(UpgradeWorkspace workspace) throws IOException {
        String prefix = UpgradeWorkspace.fold(SHADERS);
        List<String> files = new ArrayList<String>();
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (folded.startsWith(prefix) && (folded.endsWith(".vsh") || folded.endsWith(".fsh")
                    || folded.endsWith(".glsl"))) {
                files.add(file);
            }
        }
        return files;
    }

    private static String findFolded(UpgradeWorkspace workspace, String expected) throws IOException {
        String folded = UpgradeWorkspace.fold(expected);
        for (String file : workspace.files()) {
            if (UpgradeWorkspace.fold(file).equals(folded)) {
                return file;
            }
        }
        return null;
    }

    private static final class Body {
        private final List<Entry> entries;
        private final String trailing;

        private Body(List<Entry> entries, String trailing) {
            this.entries = entries;
            this.trailing = trailing;
        }

        static Body parse(String text) {
            List<Entry> entries = new ArrayList<Entry>();
            Entry current = new Entry();
            int i = 0;
            while (i < text.length()) {
                int end = text.indexOf('\n', i);
                end = end < 0 ? text.length() : end + 1;
                String line = text.substring(i, end);
                int semi = line.indexOf(';');
                if (semi >= 0) {
                    current.declaration = line;
                    current.key = normalize(line.substring(0, semi + 1));
                    entries.add(current);
                    current = new Entry();
                } else {
                    current.leading.append(line);
                }
                i = end;
            }
            return new Body(entries, current.leading.toString());
        }

        boolean sameSequence(List<String> order) {
            if (entries.size() != order.size()) {
                return false;
            }
            for (int i = 0; i < order.size(); i++) {
                if (!order.get(i).equals(entries.get(i).key)) {
                    return false;
                }
            }
            return true;
        }

        boolean sameSet(List<String> order) {
            if (entries.size() != order.size()) {
                return false;
            }
            List<String> keys = new ArrayList<String>();
            for (Entry entry : entries) {
                keys.add(entry.key);
            }
            return keys.containsAll(order);
        }

        String raw() {
            StringBuilder out = new StringBuilder();
            for (Entry entry : entries) {
                out.append(entry.leading).append(entry.declaration);
            }
            return out.append(trailing).toString();
        }

        String reorder(List<String> order) {
            Map<String, Entry> byKey = new LinkedHashMap<String, Entry>();
            for (Entry entry : entries) {
                byKey.put(entry.key, entry);
            }
            if (entries.isEmpty()) {
                return null;
            }
            // '{' 之后的换行/缩进属于第一个声明之前的前缀，重排时不能丢。
            StringBuilder out = new StringBuilder(entries.get(0).leading);
            for (String key : order) {
                Entry entry = byKey.get(key);
                if (entry == null) {
                    return null;
                }
                if (entry != entries.get(0)) {
                    out.append(entry.leading);
                }
                out.append(entry.declaration);
            }
            return out.append(trailing).toString();
        }
    }

    private static final class Entry {
        private final StringBuilder leading = new StringBuilder();
        private String declaration = "";
        private String key;
    }

    private static String normalize(String declaration) {
        int comment = declaration.indexOf("//");
        String text = comment < 0 ? declaration : declaration.substring(0, comment);
        return text.replace(";", " ").trim().replaceAll("\\s+", " ");
    }
}
