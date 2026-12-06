package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 92.0 的 OIT 契约：深度边界附件的 w 通道改为 alpha 判定的不透明深度，
 * calculateDepthBounds 增加 alpha 参数，normalizeDepth 改为单参并按深度分段，
 * 吸收率与合成覆盖率阈值同时调整。旧覆写会让 OIT 管线编译失败并中止整个资源重载，
 * 所以能精确改写的改写，改不了的删除并告警，回退原版。
 */
final class Shader92Upgrades {

    private static final int FORMAT = 92;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String CORE = SHADERS + "core/";
    private static final String CONTEXT = "Format 92 shader";

    private static final String OIT = INCLUDE + "oit.glsl";
    private static final String DEPTH_BOUNDS = INCLUDE + "oit_depth_bounds.glsl";
    private static final String DEPTH_SAMPLE = INCLUDE + "oit_depth_sample.glsl";
    private static final String SAMPLE = INCLUDE + "oit_sample.glsl";
    private static final String ADD_TRANSMITTANCE = INCLUDE + "oit_add_transmittance.glsl";
    private static final String COMMON = INCLUDE + "oit_common.glsl";
    private static final String COMPOSITE = CORE + "oit_composite.fsh";
    private static final String ENTITY_FRAGMENT = CORE + "entity.fsh";
    private static final String ITEM_FRAGMENT = CORE + "item.fsh";

    private static final String OLD_HANDLE_OPAQUE_PARTS =
            "void handleOpaquePartDiscards(float alpha) {\n"
            + "    #ifdef OIT\n"
            + "    if (alpha > OIT_OPAQUE_PARTS_THRESHOLD) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    #elif defined(OIT_OPAQUE_PARTS_THRESHOLD)\n"
            + "    if (alpha <= OIT_OPAQUE_PARTS_THRESHOLD) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    #endif\n"
            + "}\n";
    private static final String HANDLE_OPAQUE_PARTS = "handleOpaquePartDiscards";
    private static final String OLD_BOUNDS_CALL = "calculateDepthBounds(deviceDepth);";
    private static final String NEW_BOUNDS_CALL = "calculateDepthBounds(deviceDepth, alpha);";

    private static final String NEW_BOUNDS_SIGNATURE =
            "void calculateDepthBounds(float fragmentDeviceDepth, float alpha)";
    private static final String OLD_BOUNDS =
            "void calculateDepthBounds(float deviceDepth) {\n"
            + "    float depth = deviceToLinearDepth(deviceDepth);\n"
            + "    fragColor = vec4(-depth, depth, deviceDepth, 0.0);\n"
            + "}";
    private static final String NEW_BOUNDS =
            "void calculateDepthBounds(float fragmentDeviceDepth, float alpha) {\n"
            + "    float fragmentLinearDepth = deviceToLinearDepth(fragmentDeviceDepth);\n"
            + "    float opaqueFragmentDeviceDepth = alpha > OIT_FULLY_OPAQUE_ALPHA ? fragmentDeviceDepth : 0.0;\n"
            + "    fragColor = vec4(-fragmentLinearDepth, fragmentLinearDepth, fragmentDeviceDepth, opaqueFragmentDeviceDepth);\n"
            + "}";

    private static final String NEW_DEPTH_SAMPLE_SIGNATURE = "float normalizeDepth(float fragmentDeviceDepth)";
    private static final String DEPTH_SAMPLE_CONSTANTS =
            "const float OIT_HIGH_PRECISION_DEPTH_THRESHOLD = 10.0;\n"
            + "const int OIT_LOW_PRECISION_COEFF_COUNT = 2;";
    private static final String OLD_NORMALIZE_DEPTH =
            "float normalizeDepth(float depth, float transmittance) {\n"
            + "    float linearDepth = deviceToLinearDepth(depth);\n"
            + "    vec2 depthBoundsSample = texelFetch(DepthBoundsSampler, ivec2(gl_FragCoord.xy), 0).xy;\n"
            + "    vec2 depthBounds = vec2(-depthBoundsSample.x, depthBoundsSample.y);\n"
            + "\n"
            + "    float range = max(depthBounds.y - depthBounds.x, 0.0001);\n"
            + "    float distance = linearDepth - depthBounds.x;\n"
            + "    return max(clamp(distance / range, 0.0, 1.0) * (1.0 - 1.0 / COEFF_COUNT), 0.0);\n"
            + "}";
    private static final String NEW_NORMALIZE_DEPTH =
            "float normalizeDepth(float fragmentDeviceDepth) {\n"
            + "    vec4 depthBoundsSample = texelFetch(DepthBoundsSampler, ivec2(gl_FragCoord.xy), 0);\n"
            + "    float closestBoundLinearDepthNegated = depthBoundsSample.r;\n"
            + "    float closestBoundLinearDepth = -closestBoundLinearDepthNegated;\n"
            + "    float furthestBoundLinearDepth = depthBoundsSample.g;\n"
            + "\n"
            + "    float fragmentLinearDepth = deviceToLinearDepth(fragmentDeviceDepth);\n"
            + "    float range = max(furthestBoundLinearDepth - closestBoundLinearDepth, 0.0001);\n"
            + "    float depthWithinBounds = clamp(fragmentLinearDepth - closestBoundLinearDepth, 0.0, range);\n"
            + "\n"
            + "    const float depthFractionWithHighPrecision = float(COEFF_COUNT - OIT_LOW_PRECISION_COEFF_COUNT) / float(COEFF_COUNT);\n"
            + "    float depthWithHighPrecision = depthFractionWithHighPrecision * range;\n"
            + "\n"
            + "    float mappedDepth;\n"
            + "    if (depthWithHighPrecision <= OIT_HIGH_PRECISION_DEPTH_THRESHOLD) {\n"
            + "        mappedDepth = depthWithinBounds / range;\n"
            + "    } else if (depthWithinBounds <= OIT_HIGH_PRECISION_DEPTH_THRESHOLD) {\n"
            + "        mappedDepth = (depthWithinBounds / OIT_HIGH_PRECISION_DEPTH_THRESHOLD) * depthFractionWithHighPrecision;\n"
            + "    } else {\n"
            + "        mappedDepth = depthFractionWithHighPrecision + ((depthWithinBounds - OIT_HIGH_PRECISION_DEPTH_THRESHOLD) / (range - OIT_HIGH_PRECISION_DEPTH_THRESHOLD)) * (1.0 - depthFractionWithHighPrecision);\n"
            + "    }\n"
            + "\n"
            + "    return mappedDepth * (1.0 - 1.0 / COEFF_COUNT);\n"
            + "}";

    private static final String OLD_DEPTH_CALL = "normalizeDepth(gl_FragCoord.z, transmittance)";
    private static final String NEW_DEPTH_CALL = "normalizeDepth(gl_FragCoord.z)";

    private static final String PROJECTION_IMPORT = "#moj_import <minecraft:projection.glsl>";
    private static final String OPAQUE_ALPHA_CONSTANT = "OIT_FULLY_OPAQUE_ALPHA";
    private static final String OPAQUE_TRANSMITTANCE_CONSTANT = "OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE";
    private static final String COMMON_CONSTANTS =
            "const float OIT_FULLY_OPAQUE_ALPHA = 0.99;\n"
            + "const float OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE = 0.02;";
    private static final String OLD_ABSORBANCE = "return max(-log(max(transmittance, 0.00001)), -0.1);";
    private static final String NEW_ABSORBANCE = "return clamp(-log(transmittance), 0, 4.0);";

    private static final String OLD_COVERAGE = "float coverage = 1.0 - sampledTransmittance;";
    private static final String NEW_COVERAGE = "float coverage = 1.0 - (sampledTransmittance < "
            + OPAQUE_TRANSMITTANCE_CONSTANT + " ? 0.0 : sampledTransmittance);";
    private static final String DEPTH_FETCH = "texelFetch(DepthBoundsSampler, pixelCoords, 0).b";
    private static final String OLD_DEPTH_WRITE = "gl_FragDepth = " + DEPTH_FETCH + ";";

    private static final Pattern DEFINITION = Pattern.compile(
            "\\b(?:void|float|int|uint|bool|double|vec[234]|ivec[234]|uvec[234]|mat[234](?:x[234])?)\\s+$");

    private Shader92Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateOit(workspace);
        migrateDepthBounds(workspace);
        migrateDepthSample(workspace);
        migrateDepthCallers(workspace);
        migrateCommon(workspace);
        removeOpaquePartDiscards(workspace, ENTITY_FRAGMENT);
        removeOpaquePartDiscards(workspace, ITEM_FRAGMENT);
        migrateItemVertex(workspace);
        migrateComposite(workspace);
        verifyOitContract(workspace);
    }

    private static void migrateOit(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, OIT);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        String migrated = text.replace(withNewline(text, OLD_HANDLE_OPAQUE_PARTS), "");
        migrated = migrated.replace(OLD_BOUNDS_CALL, NEW_BOUNDS_CALL);
        if (hasUnresolvedCall(migrated, HANDLE_OPAQUE_PARTS)
                || hasCallWithArity(migrated, "calculateDepthBounds", 1)) {
            // 留着旧调用就编译不过，整条 OIT 管线失败会中止资源重载。
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "the OIT contract changed (calculateDepthBounds now takes the "
                    + "fragment alpha and handleOpaquePartDiscards is gone); this variant could not be rewritten, "
                    + "so it was removed and the vanilla include applies.");
            return;
        }
        if (!migrated.equals(text)) {
            workspace.writeText(file, migrated);
        }
    }

    private static void migrateDepthBounds(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, DEPTH_BOUNDS);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains(NEW_BOUNDS_SIGNATURE)) {
            return;
        }
        if (text.contains(withNewline(text, OLD_BOUNDS))) {
            workspace.writeText(file, text.replace(withNewline(text, OLD_BOUNDS), withNewline(text, NEW_BOUNDS)));
            return;
        }
        if (text.contains("calculateDepthBounds(")) {
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "calculateDepthBounds now receives the fragment alpha and stores "
                    + "the opaque fragment depth in the w channel; this variant could not be rewritten, so it was "
                    + "removed and the vanilla definition applies.");
        }
    }

    private static void migrateDepthSample(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, DEPTH_SAMPLE);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains(NEW_DEPTH_SAMPLE_SIGNATURE)) {
            if (text != null && text.contains(NEW_DEPTH_SAMPLE_SIGNATURE)
                    && !text.contains(NEW_NORMALIZE_DEPTH)) {
                workspace.warnFormat(FORMAT, file, "normalizeDepth already takes one argument but uses a "
                        + "custom depth mapping; 92.0 maps the depth bounds piecewise with 10 units of high "
                        + "precision. Kept the file unchanged.");
            }
            return;
        }
        if (text.contains(withNewline(text, OLD_NORMALIZE_DEPTH))) {
            String migrated = text.replace(withNewline(text, OLD_NORMALIZE_DEPTH),
                    withNewline(text, NEW_NORMALIZE_DEPTH));
            if (!migrated.contains("const float OIT_HIGH_PRECISION_DEPTH_THRESHOLD")) {
                migrated = migrated.replace(withNewline(text, NEW_NORMALIZE_DEPTH),
                        withNewline(text, DEPTH_SAMPLE_CONSTANTS + "\n\n" + NEW_NORMALIZE_DEPTH));
            }
            workspace.writeText(file, migrated);
            return;
        }
        if (text.contains("normalizeDepth(")) {
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "normalizeDepth now takes only the fragment device depth and "
                    + "samples both depth bounds from the rgba attachment; this variant could not be rewritten, "
                    + "so it was removed and the vanilla definition applies.");
        }
    }

    private static void migrateDepthCallers(UpgradeWorkspace workspace) throws IOException {
        for (String path : new String[] {SAMPLE, ADD_TRANSMITTANCE}) {
            String file = findFolded(workspace, path);
            if (file == null) {
                continue;
            }
            String text = workspace.readText(file, CONTEXT);
            if (text == null) {
                continue;
            }
            String migrated = text.replace(OLD_DEPTH_CALL, NEW_DEPTH_CALL);
            if (hasCallWithArity(migrated, "normalizeDepth", 2)) {
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file, "normalizeDepth now takes only the fragment device depth; "
                        + "this caller still passes the transmittance, so it was removed and the vanilla include applies.");
                continue;
            }
            if (!migrated.equals(text)) {
                workspace.writeText(file, migrated);
            }
        }
    }

    private static void migrateCommon(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, COMMON);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        boolean changed = false;
        if (!text.contains(OPAQUE_ALPHA_CONSTANT) || !text.contains(OPAQUE_TRANSMITTANCE_CONSTANT)) {
            if (!text.contains(PROJECTION_IMPORT)) {
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file, "the OIT contract needs " + OPAQUE_ALPHA_CONSTANT + " and "
                        + OPAQUE_TRANSMITTANCE_CONSTANT + ", which this variant does not declare and could not be "
                        + "inserted into; it was removed and the vanilla include applies.");
                return;
            }
            StringBuilder constants = new StringBuilder();
            if (!text.contains(OPAQUE_ALPHA_CONSTANT)) {
                constants.append("const float OIT_FULLY_OPAQUE_ALPHA = 0.99;");
            }
            if (!text.contains(OPAQUE_TRANSMITTANCE_CONSTANT)) {
                if (constants.length() > 0) {
                    constants.append('\n');
                }
                constants.append("const float OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE = 0.02;");
            }
            text = text.replace(PROJECTION_IMPORT, PROJECTION_IMPORT
                    + withNewline(text, "\n\n" + constants.toString()));
            changed = true;
        }
        if (text.contains(OLD_ABSORBANCE)) {
            text = text.replace(OLD_ABSORBANCE, NEW_ABSORBANCE);
            changed = true;
        } else if (text.contains("float toAbsorbance(") && !text.contains(NEW_ABSORBANCE)) {
            workspace.warnFormat(FORMAT, file, "the absorbance curve changed (clamped to [0, 4]); this custom "
                    + "toAbsorbance was kept as written.");
        }
        if (changed) {
            workspace.writeText(file, text);
        }
    }

    private static void removeOpaquePartDiscards(UpgradeWorkspace workspace, String path) throws IOException {
        String file = findFolded(workspace, path);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains("void " + HANDLE_OPAQUE_PARTS + "(")) {
            // 文件自己定义了这个函数，说明是作者自己的实现，不动。
            return;
        }
        String call = HANDLE_OPAQUE_PARTS + "(color.a);";
        String migrated = removeLinesContaining(text, call);
        if (hasUnresolvedCall(migrated, HANDLE_OPAQUE_PARTS)) {
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "handleOpaquePartDiscards was removed from the vanilla OIT include; "
                    + "this file still calls it in a form that could not be rewritten, so it was removed and the "
                    + "vanilla shader applies.");
            return;
        }
        if (!migrated.equals(text)) {
            workspace.writeText(file, migrated);
        }
    }

    private static void migrateComposite(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, COMPOSITE);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        boolean changed = false;
        if (text.contains(OLD_COVERAGE)) {
            text = text.replace(OLD_COVERAGE, NEW_COVERAGE);
            changed = true;
        } else if (text.contains("float coverage") && !text.contains(NEW_COVERAGE)) {
            workspace.warnFormat(FORMAT, file, "the composite now snaps nearly opaque coverage to zero; this "
                    + "custom coverage expression was kept as written.");
        }
        if (text.contains(OLD_DEPTH_WRITE)) {
            int index = text.indexOf(OLD_DEPTH_WRITE);
            String indent = indentation(text, index);
            String newline = newline(text);
            String replacement = "float closestBoundDeviceDepth = " + DEPTH_FETCH + ";"
                    + newline + indent + "gl_FragDepth = closestBoundDeviceDepth;";
            text = text.substring(0, index) + replacement + text.substring(index + OLD_DEPTH_WRITE.length());
            changed = true;
        } else if (text.contains("gl_FragDepth") && !text.contains("closestBoundDeviceDepth")) {
            workspace.warnFormat(FORMAT, file, "the composite now names the sampled bound depth before writing it; "
                    + "this custom depth write was kept as written.");
        }
        if (changed) {
            workspace.writeText(file, text);
        }
    }

    /** name( 的出现里，有多少是真正的调用（排除返回类型前缀的函数定义）。 */
    private static boolean hasUnresolvedCall(String text, String name) {
        int occurrences = count(text, Pattern.compile("\\b" + Pattern.quote(name) + "\\s*\\("));
        int definitions = count(text, Pattern.compile(
                "\\b(?:void|float|int|uint|bool|double|vec[234]|ivec[234]|uvec[234]|mat[234](?:x[234])?)\\s+"
                        + Pattern.quote(name) + "\\s*\\("));
        return occurrences - definitions > 0 && definitions == 0;
    }

    private static boolean hasCallWithArity(String text, String name, int arity) {
        Matcher matcher = Pattern.compile("\\b" + Pattern.quote(name) + "\\s*\\(").matcher(text);
        while (matcher.find()) {
            int open = text.indexOf('(', matcher.end() - 1);
            int lineStart = text.lastIndexOf('\n', matcher.start()) + 1;
            if (DEFINITION.matcher(text.substring(lineStart, matcher.start())).matches()) {
                continue;
            }
            int close = matchingParen(text, open);
            if (close > open && argumentCount(text.substring(open + 1, close)) == arity) {
                return true;
            }
        }
        return false;
    }

    private static int matchingParen(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int argumentCount(String arguments) {
        if (arguments.trim().isEmpty()) {
            return 0;
        }
        int count = 1;
        int depth = 0;
        for (int i = 0; i < arguments.length(); i++) {
            char c = arguments.charAt(i);
            if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (c == ',' && depth == 0) {
                count++;
            }
        }
        return count;
    }

    private static int count(String text, Pattern pattern) {
        int matches = 0;
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            matches++;
        }
        return matches;
    }

    private static String removeLinesContaining(String text, String needle) {
        String[] lines = text.split("\n", -1);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains(needle)) {
                continue;
            }
            result.append(lines[i]);
            if (i < lines.length - 1) {
                result.append('\n');
            }
        }
        return result.toString();
    }

    private static String withNewline(String text, String snippet) {
        return snippet.replace("\n", newline(text));
    }

    private static String newline(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    private static String indentation(String text, int position) {
        int start = text.lastIndexOf('\n', position) + 1;
        int end = start;
        while (end < position && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return text.substring(start, end);
    }

    private static void verifyOitContract(UpgradeWorkspace workspace) throws IOException {
        List<String> files = new ArrayList<String>(workspace.files());
        String prefix = UpgradeWorkspace.fold(SHADERS);
        for (String file : files) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(prefix)
                    || !(folded.endsWith(".glsl") || folded.endsWith(".vsh") || folded.endsWith(".fsh"))) {
                continue;
            }
            String text = workspace.readText(file, CONTEXT);
            if (text == null) {
                continue;
            }
            String code = stripComments(text);
            if (hasCallWithArity(code, "normalizeDepth", 2)
                    || hasCallWithArity(code, "calculateDepthBounds", 1)
                    || hasUnresolvedCall(code, HANDLE_OPAQUE_PARTS)) {
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file, "the 92.0 OIT contract needs normalizeDepth(deviceDepth), "
                        + "calculateDepthBounds(deviceDepth, alpha) and no handleOpaquePartDiscards; this file still "
                        + "uses the old form, so it was removed and the vanilla version applies.");
            }
        }
    }

    /** 注释替换成空格但保留换行，避免把注释里的示例当成代码。 */
    private static String stripComments(String text) {
        StringBuilder result = new StringBuilder(text.length());
        boolean lineComment = false;
        boolean blockComment = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            char next = i + 1 < text.length() ? text.charAt(i + 1) : '\0';
            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                    result.append(c);
                } else {
                    result.append(' ');
                }
            } else if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    result.append("  ");
                    i++;
                } else {
                    result.append(c == '\n' ? '\n' : ' ');
                }
            } else if (c == '/' && next == '/') {
                lineComment = true;
                result.append("  ");
                i++;
            } else if (c == '/' && next == '*') {
                blockComment = true;
                result.append("  ");
                i++;
            } else {
                result.append(c);
            }
        }
        return result.toString();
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

    /**
     * 92.0 起 item 顶点阶段要多输出 texCoordGlint（GLINT 变体），且 alpha-only 变体不再绑定
     * Sampler1/Sampler2 与 lightMapColor/overlayColor。旧覆写缺这些结构会让 item 管线编译失败、
     * 中止整个资源重载，所以能按原版结构补齐的补齐，补不了就删除并告警。
     */
    private static void migrateItemVertex(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, CORE + "item.vsh");
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        String migrated = text;
        if (!migrated.contains("OIT_ALPHA_ONLY")) {
            String guarded = guardOitAlphaOnly(migrated);
            if (guarded == null) {
                discardItemVertex(workspace, file, "declares the pre-92 item interface without OIT_ALPHA_ONLY guards");
                return;
            }
            migrated = guarded;
        }
        if (!migrated.contains("texCoordGlint")) {
            String glint = addGlintOutput(migrated);
            if (glint == null) {
                discardItemVertex(workspace, file, "does not expose the texCoordGlint output that the 92.0 fragment stage reads");
                return;
            }
            migrated = glint;
        }
        if (!migrated.equals(text)) {
            workspace.writeText(file, migrated);
        }
    }

    /** 把只属于非 alpha-only 变体的声明与赋值包进 #ifndef OIT_ALPHA_ONLY；没有 main 时返回 null。 */
    private static String guardOitAlphaOnly(String text) {
        if (!text.contains("void main")) {
            return null;
        }
        List<String> out = new ArrayList<String>();
        for (String line : text.split("\n", -1)) {
            String trimmed = line.trim();
            boolean declaration = trimmed.equals("uniform sampler2D Sampler1;")
                    || trimmed.equals("uniform sampler2D Sampler2;")
                    || trimmed.equals("out float sphericalVertexDistance;")
                    || trimmed.equals("out float cylindricalVertexDistance;")
                    || trimmed.equals("out vec4 lightMapColor;")
                    || trimmed.equals("out vec4 overlayColor;");
            boolean assignment = (trimmed.contains("sphericalVertexDistance =")
                        || trimmed.contains("cylindricalVertexDistance =")
                        || trimmed.contains("lightMapColor =") || trimmed.contains("overlayColor ="))
                    && !trimmed.startsWith("out ") && !trimmed.startsWith("in ") && !trimmed.startsWith("//");
            if (declaration || assignment) {
                out.add("#ifndef OIT_ALPHA_ONLY");
                out.add(line);
                out.add("#endif");
            } else {
                out.add(line);
            }
        }
        return String.join("\n", out);
    }

    /** 按原版写法补出 GLINT 守卫的 texCoordGlint 声明与赋值；结构不匹配时返回 null。 */
    private static String addGlintOutput(String text) {
        if (!text.contains("dynamictransforms")) {
            return null;
        }
        String[] lines = text.split("\n", -1);
        int lastOut = -1;
        int main = -1;
        int texCoord0 = -1;
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.startsWith("out ")) {
                lastOut = i;
            }
            if (trimmed.startsWith("void main")) {
                main = i;
            }
            if (trimmed.equals("texCoord0 = UV0;")) {
                texCoord0 = i;
            }
        }
        if (lastOut < 0 || main < 0 || texCoord0 < main) {
            return null;
        }
        String anchor = lines[texCoord0];
        String indent = anchor.substring(0, anchor.indexOf("texCoord0"));
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < lines.length; i++) {
            out.add(lines[i]);
            if (i == lastOut) {
                out.add("#ifdef GLINT");
                out.add("out vec2 texCoordGlint;");
                out.add("#endif");
            }
            if (i == texCoord0) {
                out.add("#ifdef GLINT");
                out.add(indent + "texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;");
                out.add("#endif");
            }
        }
        return String.join("\n", out);
    }

    private static void discardItemVertex(UpgradeWorkspace workspace, String file, String reason) throws IOException {
        workspace.deleteFile(file);
        workspace.warnFormat(FORMAT, file, reason
                + "; removed it so the vanilla item shader applies instead of failing the pipeline link");
    }
}
