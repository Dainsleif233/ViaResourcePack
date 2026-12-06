package top.syshub.viarp.convert.modern;

import java.io.IOException;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 91.0 的 OIT 深度边界契约：深度边界附件从 RG32_FLOAT 改为 RGBA32_FLOAT，
 * include/oit_depth_bounds.glsl 要把设备深度写进 b 通道，core/oit_composite.fsh
 * 再把 b 通道写回 gl_FragDepth（合成管线改为 ALWAYS_PASS 并自己写深度）。
 * 旧覆写不会加载失败，但 b 通道未定义、深度缓冲会被写成片元深度，所以按原版写法精确改写；
 * 无法识别的写法保留并告警。
 */
final class Shader91Upgrades {

    private static final int FORMAT = 91;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String DEPTH_BOUNDS = SHADERS + "include/oit_depth_bounds.glsl";
    private static final String COMPOSITE = SHADERS + "core/oit_composite.fsh";
    private static final String CONTEXT = "Format 91 shader";

    private static final String OLD_OUTPUT = "out vec2 fragColor;";
    private static final String NEW_OUTPUT = "out vec4 fragColor;";
    private static final String OLD_ASSIGNMENT = "fragColor = vec2(-depth, depth);";
    private static final String NEW_ASSIGNMENT = "fragColor = vec4(-depth, depth, deviceDepth, 0.0);";

    private static final String SAMPLER = "uniform sampler2D Sampler0;";
    private static final String DEPTH_SAMPLER = "uniform sampler2D DepthBoundsSampler;";
    private static final String OLD_FETCH =
            "vec4 accumulatedColor = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);";
    private static final String NEW_FETCH = "vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);";
    private static final String PIXEL_COORDS = "ivec2 pixelCoords = ivec2(gl_FragCoord.xy);";
    private static final String OLD_TRANSMITTANCE = "sampleTransmittance(ivec2(gl_FragCoord.xy),";
    private static final String NEW_TRANSMITTANCE = "sampleTransmittance(pixelCoords,";
    private static final String DEPTH_WRITE = "gl_FragDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;";

    private Shader91Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateDepthBounds(workspace);
        migrateComposite(workspace);
    }

    private static void migrateDepthBounds(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, DEPTH_BOUNDS);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains(NEW_ASSIGNMENT)) {
            return;
        }
        if (text.contains(OLD_OUTPUT) && text.contains(OLD_ASSIGNMENT)) {
            workspace.writeText(file, text.replace(OLD_OUTPUT, NEW_OUTPUT).replace(OLD_ASSIGNMENT, NEW_ASSIGNMENT));
            return;
        }
        if (text.contains("fragColor")) {
            workspace.warnFormat(FORMAT, file, "the depth bounds attachment is RGBA32_FLOAT and the device depth "
                    + "belongs in its b channel; this variant could not be rewritten. Kept the file unchanged.");
        }
    }

    private static void migrateComposite(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, COMPOSITE);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains("DepthBoundsSampler") || text.contains("gl_FragDepth")) {
            return;
        }
        if (!text.contains(OLD_FETCH) || !text.contains(SAMPLER)) {
            if (text.contains("Sampler0") && text.contains("gl_FragCoord")) {
                workspace.warnFormat(FORMAT, file, "the composite must write the depth bounds b channel back to "
                        + "gl_FragDepth, but this variant could not be identified. Kept the file unchanged.");
            }
            return;
        }
        String migrated = migrateCompositeSource(text);
        if (migrated == null) {
            workspace.warnFormat(FORMAT, file, "the composite must write the depth bounds b channel back to "
                    + "gl_FragDepth, but its main body could not be located. Kept the file unchanged.");
        } else {
            workspace.writeText(file, migrated);
        }
    }

    private static String migrateCompositeSource(String text) {
        String newline = text.indexOf("\r\n") >= 0 ? "\r\n" : "\n";
        int fetch = text.indexOf(OLD_FETCH);
        String indent = indentation(text, fetch);
        String migrated = text.substring(0, fetch)
                + PIXEL_COORDS + newline + indent
                + NEW_FETCH
                + text.substring(fetch + OLD_FETCH.length());
        migrated = migrated.replace(OLD_TRANSMITTANCE, NEW_TRANSMITTANCE);
        int sampler = migrated.indexOf(SAMPLER);
        if (sampler < 0) {
            return null;
        }
        int samplerEnd = sampler + SAMPLER.length();
        migrated = migrated.substring(0, samplerEnd) + newline + DEPTH_SAMPLER + migrated.substring(samplerEnd);
        int end = mainBodyEnd(migrated);
        if (end < 0) {
            return null;
        }
        return migrated.substring(0, end) + indent + DEPTH_WRITE + newline + migrated.substring(end);
    }

    private static String indentation(String text, int position) {
        int start = text.lastIndexOf('\n', position) + 1;
        int end = start;
        while (end < position && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return text.substring(start, end);
    }

    /** main 的收尾大括号位置；注释里的括号不参与配对。 */
    private static int mainBodyEnd(String text) {
        int main = text.indexOf("void main");
        if (main < 0) {
            return -1;
        }
        int open = text.indexOf('{', main);
        if (open < 0) {
            return -1;
        }
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                while (i < text.length() && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < text.length()
                        && !(text.charAt(i) == '*' && text.charAt(i + 1) == '/')) {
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

    private static String findFolded(UpgradeWorkspace workspace, String expected) throws IOException {
        String folded = UpgradeWorkspace.fold(expected);
        for (String file : workspace.files()) {
            if (UpgradeWorkspace.fold(file).equals(folded)) {
                return file;
            }
        }
        return null;
    }
}
