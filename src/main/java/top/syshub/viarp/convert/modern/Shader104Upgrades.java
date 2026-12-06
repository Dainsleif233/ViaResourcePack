package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 104.0 的 terrain 着色器契约：顶点缓冲把烘焙四边形索引挪到第二个纹素的 y 分量，
 * 旧的位拼接解码（color 的高字节与 position 的 bit 24-31）读到的是别的字段，
 * 面会取到错误的 baked quad（位置偏移与 UV 一起错位）；迷雾的云雾采样改由 CLOUDS_IN_FOG 守卫，
 * 未定义时管线根本不绑定云雾 sampler。两处都是固定文本，可精确改写；
 * 作者改过的覆写保留并告警，不猜。
 */
final class Shader104Upgrades {

    private static final int FORMAT = 104;
    private static final String CONTEXT = "Format 104 shader";
    private static final String VERTEX = UpgradeWorkspace.VANILLA + "shaders/core/terrain.vsh";
    private static final String FRAGMENT = UpgradeWorkspace.VANILLA + "shaders/core/terrain.fsh";

    private static final String PACKED_DATA_1 = "uvec4 packedData1 = texelFetch(vertexBuffer, startOffset);";
    private static final String PACKED_DATA_2 = "uvec4 packedData2 = texelFetch(vertexBuffer, startOffset + 1);";
    private static final String OLD_QUAD_INDEX =
            "int bakedQuadIndex = ((int(colorPacked) << 8) & 0xFF00) | ((posPacked >> 24) & 0xFF);";
    private static final String NEW_QUAD_INDEX = "int bakedQuadIndex = int(packedData2.y);";
    private static final String OLD_LIGHT_COORD =
            "uint lightCoord23 = texelFetch(vertexBuffer, startOffset + 1).r;";
    private static final String NEW_LIGHT_COORD = "uint lightCoord23 = packedData2.r;";

    private static final String CLOUDS_UNIFORM = "uniform sampler2D CloudsSampler;";
    private static final String CLOUDS_DEPTH_UNIFORM = "uniform sampler2D CloudsDepthSampler;";
    private static final String CLOUD_COLOR = "vec4 cloudColor = texelFetch(CloudsSampler, pixelCoords, 0);";
    private static final String CLOUD_DEPTH = "float cloudDepth = texelFetch(CloudsDepthSampler, pixelCoords, 0).r;";
    private static final String CLOUDS_BEHIND = "float cloudsBehind = step(cloudDepth, gl_FragCoord.z);";
    private static final String CLOUD_RETURN = "return mix(skyColor, cloudColor.rgb / (cloudColor.a > 0.0 ? "
            + "cloudColor.a : 1.0), cloudColor.a * cloudsBehind);";
    private static final String GUARD = "CLOUDS_IN_FOG";

    private Shader104Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateVertex(workspace);
        migrateFragment(workspace);
    }

    private static void migrateVertex(UpgradeWorkspace workspace) throws IOException {
        String file = exactFile(workspace, VERTEX);
        if (file == null) {
            return;
        }
        String source = workspace.readText(file, CONTEXT);
        if (source == null) {
            return;
        }
        String separator = source.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<String>(Arrays.asList(source.split("\r?\n", -1)));
        int declaration = indexOfTrimmed(lines, PACKED_DATA_1);
        int index = indexOfTrimmed(lines, OLD_QUAD_INDEX);
        int light = indexOfTrimmed(lines, OLD_LIGHT_COORD);
        if (declaration < 0 && index < 0 && light < 0) {
            return;
        }
        if (indexOfContains(lines, "packedData2") >= 0) {
            if (index >= 0 || light >= 0) {
                workspace.warnFormat(FORMAT, file, "it already reads packedData2 but still decodes the baked quad "
                        + "index or the light coordinate from the old fields; retained the file because mixing both "
                        + "layouts would read the wrong values");
            }
            return;
        }
        if (declaration < 0 || index < 0 || light < 0) {
            workspace.warnFormat(FORMAT, file, "the vertex decode does not match the 103.0 layout (packedData1 "
                    + "declaration, baked quad index expression and lightCoord23 fetch must all be present); "
                    + "retained the file instead of guessing");
            return;
        }
        // 从后往前改，避免插入行后下标移动。
        lines.set(light, leading(lines.get(light)) + NEW_LIGHT_COORD);
        lines.set(index, leading(lines.get(index)) + NEW_QUAD_INDEX);
        lines.add(declaration + 1, leading(lines.get(declaration)) + PACKED_DATA_2);
        if (declaration + 2 < lines.size() && !lines.get(declaration + 2).trim().isEmpty()) {
            // 与原版一致：声明块与解码正文之间留一个空行。
            lines.add(declaration + 2, "");
        }
        workspace.writeText(file, String.join(separator, lines));
    }

    private static void migrateFragment(UpgradeWorkspace workspace) throws IOException {
        String file = exactFile(workspace, FRAGMENT);
        if (file == null) {
            return;
        }
        String source = workspace.readText(file, CONTEXT);
        if (source == null) {
            return;
        }
        String separator = source.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<String>(Arrays.asList(source.split("\r?\n", -1)));
        int clouds = indexOfTrimmed(lines, CLOUDS_UNIFORM);
        int depth = indexOfTrimmed(lines, CLOUDS_DEPTH_UNIFORM);
        int color = indexOfTrimmed(lines, CLOUD_COLOR);
        int cloudDepth = indexOfTrimmed(lines, CLOUD_DEPTH);
        int behind = indexOfTrimmed(lines, CLOUDS_BEHIND);
        int ret = indexOfTrimmed(lines, CLOUD_RETURN);
        boolean anyUniform = clouds >= 0 || depth >= 0;
        boolean anyBody = color >= 0 || cloudDepth >= 0 || behind >= 0 || ret >= 0;
        if (!anyUniform && !anyBody) {
            return;
        }
        boolean adapted = indexOfContains(lines, GUARD) >= 0 && indexOfTrimmed(lines, "return skyColor;") >= 0;
        if (adapted) {
            return;
        }
        if (indexOfContains(lines, GUARD) >= 0) {
            workspace.warnFormat(FORMAT, file, "it mentions CLOUDS_IN_FOG but the guarded cloud sampling is not "
                    + "complete (expected #ifdef CLOUDS_IN_FOG around the samplers and an #else return skyColor); "
                    + "retained the file instead of guessing");
            return;
        }
        if (clouds < 0 || depth != clouds + 1 || color < 0 || cloudDepth != color + 1
                || behind != color + 2 || ret != color + 3) {
            workspace.warnFormat(FORMAT, file, "the cloud sampling does not match the 103.0 layout (adjacent "
                    + "CloudsSampler/CloudsDepthSampler uniforms and the four-line sample body); retained the file "
                    + "instead of guessing");
            return;
        }
        // 先改函数体（下标更大），再改 uniform 声明，避免插入行后下标移动。
        String bodyIndent = leading(lines.get(ret));
        lines.add(ret + 1, bodyIndent + "#endif");
        lines.add(ret + 1, bodyIndent + "return skyColor;");
        lines.add(ret + 1, bodyIndent + "#else");
        lines.add(color, leading(lines.get(color)) + "#ifdef " + GUARD);
        String uniformIndent = leading(lines.get(clouds));
        lines.add(depth + 1, uniformIndent + "#endif");
        lines.add(clouds, uniformIndent + "#ifdef " + GUARD);
        workspace.writeText(file, String.join(separator, lines));
    }

    /** 原版按精确路径加载资源：大小写不同的条目本来就不会被使用，不迁移。 */
    private static String exactFile(UpgradeWorkspace workspace, String wanted) throws IOException {
        for (String candidate : workspace.files()) {
            if (wanted.equals(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static int indexOfTrimmed(List<String> lines, String value) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().equals(value)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfContains(List<String> lines, String value) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(value)) {
                return i;
            }
        }
        return -1;
    }

    private static String leading(String line) {
        int end = 0;
        while (end < line.length() && (line.charAt(end) == ' ' || line.charAt(end) == '\t')) {
            end++;
        }
        return line.substring(0, end);
    }
}
