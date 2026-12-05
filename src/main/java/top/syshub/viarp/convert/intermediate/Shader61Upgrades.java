package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 60 → 61 的 core 着色器契约。25w20a 的三处变化都不会让旧覆写编译失败，而是静默画错：
 * <ul>
 * <li>{@code entity.vsh} 的 lightmap 采样加了 {@code #ifndef EMISSIVE}：EMISSIVE 管线改用不含
 * {@code Sampler2} 的 snippet，旧覆写在发光管线上读取未绑定的采样器；</li>
 * <li>{@code rendertype_clouds.vsh} 由「每面 4 顶点 + 实例」改为「每面 6 顶点 + 顶点索引」，
 * {@code CloudRenderer} 已改成非索引的 {@code draw(0, 6 * quadCount)}；</li>
 * <li>{@code rendertype_crumbling} 与 {@code rendertype_translucent_moving_block} 补上了雾。</li>
 * </ul>
 * 原版只从 {@code assets/minecraft/} 装载 core 阶段，所以自定义命名空间不读不改不报。
 * 能证明意图时精确改写，否则只告警保留（与 {@link Shader51Upgrades} 一致）。
 */
final class Shader61Upgrades {

    private static final int FORMAT = 61;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String FOG_INCLUDE = UpgradeWorkspace.VANILLA + "shaders/include/fog.glsl";
    private static final String FOG_IMPORT = "#moj_import <minecraft:fog.glsl>";

    private static final Pattern LIGHTMAP = Pattern.compile(
            "^(\\h*)lightMapColor\\h*=\\h*texelFetch\\(\\h*Sampler2\\h*,\\h*UV2\\h*/\\h*16\\h*,\\h*0\\h*\\)\\h*;$");
    private static final Pattern CLOUD_INDEX = Pattern.compile("^(\\h*)int\\h+index\\h*=\\h*gl_InstanceID\\h*\\*\\h*3\\h*;$");
    private static final Pattern CLOUD_ARRAY = Pattern.compile("^\\h*const\\h+vec3\\[\\]\\h+vertices\\h*=\\h*vec3\\[\\]\\(\\h*$");
    private static final Pattern CLOUD_ENTRY = Pattern.compile("^\\h*vec3\\h*\\(.*\\)\\h*,?\\h*$");
    private static final Pattern CLOUD_VERTEX = Pattern.compile(
            "vertices\\[\\h*\\(\\h*direction\\h*\\*\\h*4\\h*\\)\\h*\\+\\h*\\(\\h*isInsideFace\\h*\\?\\h*3\\h*-\\h*gl_VertexID\\h*:\\h*gl_VertexID\\h*\\)\\h*\\]");
    private static final Pattern POSITION = Pattern.compile(
            "^(\\h*)gl_Position\\h*=\\h*ProjMat\\h*\\*\\h*ModelViewMat\\h*\\*\\h*vec4\\(\\h*Position\\h*,\\h*1\\.0\\h*\\)\\h*;$");
    private static final Pattern DYNAMIC_IMPORT = Pattern.compile("^(\\h*)#moj_import <minecraft:dynamictransforms\\.glsl>$");
    private static final Pattern VSH_OUT = Pattern.compile("^(\\h*)out\\h+vec4\\h+vertexColor\\h*;$");
    private static final Pattern FSH_IN = Pattern.compile("^(\\h*)in\\h+vec4\\h+vertexColor\\h*;$");
    private static final Pattern FSH_COLOR = Pattern.compile("^(\\h*)fragColor\\h*=\\h*color\\h*\\*\\h*ColorModulator\\h*;$");

    private Shader61Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateEntityLightmap(workspace);
        migrateClouds(workspace);
        migrateFog(workspace, "rendertype_crumbling");
        migrateFog(workspace, "rendertype_translucent_moving_block");
    }

    /**
     * 61 的 EMISSIVE 管线不再绑定 Sampler2。旧覆写无条件 texelFetch，结果未定义；
     * 原版的做法就是给这一行加守卫，所以只在能证明是原版结构时照做。
     */
    private static void migrateEntityLightmap(UpgradeWorkspace workspace) throws IOException {
        String file = CORE + "entity.vsh";
        String text = readShader(workspace, file);
        if (text == null) {
            return;
        }
        boolean crlf = hasCrlf(text);
        String normalized = normalize(text);
        if (normalized.contains("EMISSIVE")) {
            return;
        }
        String[] lines = lines(normalized);
        int hit = -1;
        String indent = null;
        for (int i = 0; i < lines.length; i++) {
            Matcher matcher = LIGHTMAP.matcher(lines[i]);
            if (!matcher.matches()) {
                continue;
            }
            if (hit >= 0) {
                warn(workspace, file, "format 61 skips the lightmap fetch when EMISSIVE is defined, but this shader has"
                        + " more than one vanilla lightmap fetch; left it unchanged for a manual migration");
                return;
            }
            hit = i;
            indent = matcher.group(1);
        }
        if (hit < 0) {
            return;
        }
        if (count(normalized, "lightMapColor") != 2 || count(normalized, "Sampler2") != 2) {
            warn(workspace, file, "format 61 skips the lightmap fetch when EMISSIVE is defined, but this shader uses"
                    + " lightMapColor/Sampler2 outside the vanilla declaration and fetch; left it unchanged for a manual"
                    + " migration");
            return;
        }
        List<String> result = new ArrayList<String>();
        for (int i = 0; i < lines.length; i++) {
            if (i == hit) {
                result.add(indent + "#ifndef EMISSIVE");
                result.add(lines[i]);
                result.add(indent + "#endif");
            } else {
                result.add(lines[i]);
            }
        }
        workspace.writeText(file, restore(join(result), crlf));
        warn(workspace, file, "format 61 does not bind Sampler2 on the emissive entity pipeline; guarded the lightmap"
                + " fetch with #ifndef EMISSIVE");
    }

    /**
     * 61 的云改成每面 6 个非索引顶点，顶点表按 [v0,v1,v2,v2,v3,v0] 展开。
     * 展开规则与坐标值无关，所以作者改过的顶点也能保留；但索引表达式和顶点表结构必须完全匹配。
     */
    private static void migrateClouds(UpgradeWorkspace workspace) throws IOException {
        String file = CORE + "rendertype_clouds.vsh";
        String text = readShader(workspace, file);
        if (text == null) {
            return;
        }
        boolean crlf = hasCrlf(text);
        String normalized = normalize(text);
        if (!normalized.contains("gl_InstanceID")) {
            return;
        }
        // 旧表达式里 gl_VertexID 出现两次（? 3 - gl_VertexID : gl_VertexID）。
        if (count(normalized, "gl_InstanceID") != 1 || count(normalized, "gl_VertexID") != 2
                || countMatches(normalized, CLOUD_VERTEX) != 1) {
            warn(workspace, file, "format 61 draws clouds with 6 vertices per face instead of 4 instanced ones, but"
                    + " this shader does not match the legacy vertex expressions exactly; left it unchanged for a"
                    + " manual migration");
            return;
        }
        String[] lines = lines(normalized);
        List<String> result = new ArrayList<String>();
        boolean inArray = false;
        int entries = 0;
        int lastEntry = -1;
        List<String> group = new ArrayList<String>();
        for (String line : lines) {
            if (!inArray) {
                if (CLOUD_ARRAY.matcher(line).matches()) {
                    inArray = true;
                }
                result.add(line);
                continue;
            }
            if (line.trim().startsWith(");")) {
                if (!group.isEmpty()) {
                    warnAmbiguousClouds(workspace, file);
                    return;
                }
                inArray = false;
                result.add(line);
                continue;
            }
            if (CLOUD_ENTRY.matcher(line).matches()) {
                group.add(line);
                if (group.size() == 4) {
                    result.add(withComma(group.get(0), true));
                    result.add(withComma(group.get(1), true));
                    result.add(withComma(group.get(2), true));
                    result.add(withComma(group.get(2), true));
                    result.add(withComma(group.get(3), true));
                    lastEntry = result.size();
                    result.add(withComma(group.get(0), true));
                    entries += 6;
                    group.clear();
                }
            } else {
                if (!group.isEmpty()) {
                    warnAmbiguousClouds(workspace, file);
                    return;
                }
                result.add(line);
            }
        }
        if (inArray || entries != 36) {
            warn(workspace, file, "format 61 draws clouds with 6 vertices per face instead of 4 instanced ones, but"
                    + " the vertex table is not the legacy 24-entry layout; left it unchanged for a manual migration");
            return;
        }
        // 顶点表最后一条不能带逗号（GLSL 数组构造不接受尾逗号）。
        result.set(lastEntry, withComma(result.get(lastEntry), false));
        for (int i = 0; i < result.size(); i++) {
            String line = result.get(i);
            Matcher matcher = CLOUD_INDEX.matcher(line);
            if (matcher.matches()) {
                String indent = matcher.group(1);
                result.set(i, indent + "int quadVertex = gl_VertexID % 6;\n" + indent + "int index = (gl_VertexID / 6) * 3;");
                continue;
            }
            if (CLOUD_VERTEX.matcher(line).find()) {
                result.set(i, CLOUD_VERTEX.matcher(line).replaceFirst(
                        Matcher.quoteReplacement("vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)]")));
            }
        }
        workspace.writeText(file, restore(join(result), crlf));
        warn(workspace, file, "format 61 draws clouds with 6 non-indexed vertices per face; expanded the vertex table"
                + " and rewrote the index expressions");
    }

    /**
     * 61 把雾的绑定移到 GameRenderer，这两个阶段开始应用雾。插值依赖 60 重写后的 fog.glsl；
     * 包内若仍是旧版 include，插入 apply_fog 会编译失败，所以只告警保留。
     */
    private static void migrateFog(UpgradeWorkspace workspace, String stage) throws IOException {
        String vsh = CORE + stage + ".vsh";
        String fsh = CORE + stage + ".fsh";
        String vshText = readShader(workspace, vsh);
        String fshText = readShader(workspace, fsh);
        boolean vertex = isLegacyFogStage(vshText, true);
        boolean fragment = isLegacyFogStage(fshText, false);
        if (!vertex && !fragment) {
            warnPartialFog(workspace, vsh, vshText, true);
            warnPartialFog(workspace, fsh, fshText, false);
            return;
        }
        if (!fogApiAvailable(workspace)) {
            if (vertex) {
                warn(workspace, vsh, "format 61 applies fog to this stage, but the pack still overrides fog.glsl with"
                        + " the pre-60 API; left it unchanged so it keeps compiling");
            }
            if (fragment) {
                warn(workspace, fsh, "format 61 applies fog to this stage, but the pack still overrides fog.glsl with"
                        + " the pre-60 API; left it unchanged so it keeps compiling");
            }
            return;
        }
        if (vertex) {
            migrateFogVertex(workspace, vsh, vshText);
        }
        if (fragment) {
            migrateFogFragment(workspace, fsh, fshText);
        }
    }

    private static void migrateFogVertex(UpgradeWorkspace workspace, String file, String text) throws IOException {
        boolean crlf = hasCrlf(text);
        String[] lines = lines(normalize(text));
        int position = uniqueLine(lines, POSITION);
        int out = uniqueLine(lines, VSH_OUT);
        int imports = countLines(lines, DYNAMIC_IMPORT);
        if (position < 0 || out < 0 || imports != 1) {
            warn(workspace, file, "format 61 applies fog to this stage, but the legacy structure was not matched"
                    + " exactly; left it unchanged for a manual migration");
            return;
        }
        Matcher positionMatcher = POSITION.matcher(lines[position]);
        positionMatcher.matches();
        String indent = positionMatcher.group(1);
        Matcher outMatcher = VSH_OUT.matcher(lines[out]);
        outMatcher.matches();
        String outIndent = outMatcher.group(1);
        List<String> result = new ArrayList<String>();
        for (int i = 0; i < lines.length; i++) {
            if (DYNAMIC_IMPORT.matcher(lines[i]).matches()) {
                result.add(indent + FOG_IMPORT);
            }
            if (i == out) {
                result.add(outIndent + "out float sphericalVertexDistance;");
                result.add(outIndent + "out float cylindricalVertexDistance;");
            }
            if (i == position) {
                result.add(lines[i]);
                if (i + 1 < lines.length && lines[i + 1].trim().isEmpty()) {
                    result.add(lines[i + 1]);
                    i++;
                }
                result.add(indent + "sphericalVertexDistance = fog_spherical_distance(Position);");
                result.add(indent + "cylindricalVertexDistance = fog_cylindrical_distance(Position);");
                continue;
            }
            result.add(lines[i]);
        }
        workspace.writeText(file, restore(join(result), crlf));
        warn(workspace, file, "format 61 applies fog to this stage; added the fog import and distance varyings");
    }

    private static void migrateFogFragment(UpgradeWorkspace workspace, String file, String text) throws IOException {
        boolean crlf = hasCrlf(text);
        String[] lines = lines(normalize(text));
        int color = uniqueLine(lines, FSH_COLOR);
        int in = uniqueLine(lines, FSH_IN);
        int imports = countLines(lines, DYNAMIC_IMPORT);
        if (color < 0 || in < 0 || imports != 1) {
            warn(workspace, file, "format 61 applies fog to this stage, but the legacy structure was not matched"
                    + " exactly; left it unchanged for a manual migration");
            return;
        }
        Matcher colorMatcher = FSH_COLOR.matcher(lines[color]);
        colorMatcher.matches();
        String indent = colorMatcher.group(1);
        Matcher inMatcher = FSH_IN.matcher(lines[in]);
        inMatcher.matches();
        String inIndent = inMatcher.group(1);
        List<String> result = new ArrayList<String>();
        for (int i = 0; i < lines.length; i++) {
            if (DYNAMIC_IMPORT.matcher(lines[i]).matches()) {
                result.add(indent + FOG_IMPORT);
            }
            if (i == in) {
                result.add(inIndent + "in float sphericalVertexDistance;");
                result.add(inIndent + "in float cylindricalVertexDistance;");
            }
            if (i == color) {
                result.add(indent + "color = color * ColorModulator;");
                result.add(indent + "fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance,"
                        + " FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd,"
                        + " FogColor);");
                continue;
            }
            result.add(lines[i]);
        }
        workspace.writeText(file, restore(join(result), crlf));
        warn(workspace, file, "format 61 applies fog to this stage; added the fog import and apply_fog call");
    }

    /** 只在还没有任何雾痕迹、且原版结构完整时判定为可迁移；部分匹配单独告警。 */
    private static boolean isLegacyFogStage(String text, boolean vertex) {
        if (text == null) {
            return false;
        }
        String normalized = normalize(text);
        if (normalized.contains("apply_fog") || normalized.contains("fog.glsl")
                || normalized.contains("sphericalVertexDistance")) {
            return false;
        }
        String[] lines = lines(normalized);
        if (vertex) {
            return uniqueLine(lines, POSITION) >= 0 && uniqueLine(lines, VSH_OUT) >= 0;
        }
        return uniqueLine(lines, FSH_COLOR) >= 0 && uniqueLine(lines, FSH_IN) >= 0;
    }

    private static void warnPartialFog(UpgradeWorkspace workspace, String file, String text, boolean vertex)
            throws IOException {
        if (text == null) {
            return;
        }
        String normalized = normalize(text);
        if (normalized.contains("apply_fog") || normalized.contains("fog.glsl")) {
            return;
        }
        String[] lines = lines(normalized);
        boolean anchor = vertex
                ? uniqueLine(lines, POSITION) >= 0 || uniqueLine(lines, VSH_OUT) >= 0
                : uniqueLine(lines, FSH_COLOR) >= 0 || uniqueLine(lines, FSH_IN) >= 0;
        if (anchor) {
            warn(workspace, file, "format 61 applies fog to this stage, but the legacy structure was not matched"
                    + " exactly; left it unchanged for a manual migration");
        }
    }

    /** 包内覆写 fog.glsl 时，只有 60 之后的新 API 才提供 apply_fog 与 Fog 块。 */
    private static boolean fogApiAvailable(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(FOG_INCLUDE)) {
            return true;
        }
        String text = workspace.readText(FOG_INCLUDE, "Format " + FORMAT);
        return text == null || normalize(text).contains("apply_fog");
    }

    private static void warnAmbiguousClouds(UpgradeWorkspace workspace, String file) {
        warn(workspace, file, "format 61 draws clouds with 6 vertices per face instead of 4 instanced ones, but the"
                + " legacy vertex table could not be grouped exactly; left it unchanged for a manual migration");
    }

    private static void warn(UpgradeWorkspace workspace, String file, String message) {
        workspace.warnFormat(FORMAT, file, message);
    }

    private static String readShader(UpgradeWorkspace workspace, String file) throws IOException {
        if (!workspace.hasFile(file)) {
            return null;
        }
        return workspace.readText(file, "Format " + FORMAT);
    }

    private static boolean hasCrlf(String text) {
        return text.indexOf("\r\n") >= 0;
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n");
    }

    private static String restore(String text, boolean crlf) {
        return crlf ? text.replace("\n", "\r\n") : text;
    }

    private static String[] lines(String text) {
        return text.split("\n", -1);
    }

    private static String join(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines.get(i));
        }
        return builder.toString();
    }

    private static int count(String text, String needle) {
        int total = 0;
        int from = 0;
        while ((from = text.indexOf(needle, from)) >= 0) {
            total++;
            from += needle.length();
        }
        return total;
    }

    private static int countMatches(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        int total = 0;
        while (matcher.find()) {
            total++;
        }
        return total;
    }

    private static int countLines(String[] lines, Pattern pattern) {
        int total = 0;
        for (String line : lines) {
            if (pattern.matcher(line).matches()) {
                total++;
            }
        }
        return total;
    }

    /** 唯一命中返回行号；缺失返回 -1；多行命中返回 -2。 */
    private static int uniqueLine(String[] lines, Pattern pattern) {
        int hit = -1;
        for (int i = 0; i < lines.length; i++) {
            if (pattern.matcher(lines[i]).matches()) {
                if (hit >= 0) {
                    return -2;
                }
                hit = i;
            }
        }
        return hit;
    }

    private static String withComma(String line, boolean comma) {
        String trimmed = line;
        while (!trimmed.isEmpty() && Character.isWhitespace(trimmed.charAt(trimmed.length() - 1))) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        boolean has = trimmed.endsWith(",");
        if (comma && !has) {
            return trimmed + ",";
        }
        if (!comma && has) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
