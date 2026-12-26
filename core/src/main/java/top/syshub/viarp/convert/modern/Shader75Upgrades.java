package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 75：Globals 块尾新增 int UseRgss，原版 terrain.fsh 开始引用它。
 *
 * <p>75.0（1.21.11-pre1）的 include/globals.glsl 在 MenuBlurRadius 之后追加 UseRgss，
 * 新的 terrain.fsh 又导入 globals 并在主函数读取该成员。包内旧覆写副本缺少声明时，
 * 即使旧 shader 自己不用它，terrain 程序也会因未声明标识符编译失败。这里只在块内
 * 严格是 74.0 的六个成员时于块尾追加一行（默认 0 即旧 sampleNearest 路径），
 * 其余布局告警保留。</p>
 */
final class Shader75Upgrades {

    private static final int FORMAT = 75;
    private static final String GLOBALS = UpgradeWorkspace.VANILLA + "shaders/include/globals.glsl";
    private static final String USE_RGSS = "int UseRgss;";
    private static final Pattern BLOCK_START = Pattern.compile("^\\s*layout\\s*\\(\\s*std140\\s*\\)\\s*uniform\\s+Globals\\s*\\{");
    private static final Pattern BLOCK_END = Pattern.compile("^\\s*}\\s*;\\s*$");
    private static final List<String> EXPECTED_74 = Arrays.asList(
            "ivec3 CameraBlockPos;", "vec3 CameraOffset;", "vec2 ScreenSize;",
            "float GlintAlpha;", "float GameTime;", "int MenuBlurRadius;");

    private Shader75Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(GLOBALS)) {
            return;
        }
        String text = workspace.readText(GLOBALS, "Format " + FORMAT);
        if (text == null || stripComments(text).contains("UseRgss")) {
            return;
        }
        List<String> lines = new ArrayList<String>(Arrays.asList(text.replace("\r\n", "\n").split("\n", -1)));
        int start = indexOf(lines, BLOCK_START, 0);
        if (start < 0) {
            return;
        }
        int end = indexOf(lines, BLOCK_END, start);
        if (end < 0) {
            workspace.deleteFile(GLOBALS);
            workspace.warnFormat(FORMAT, GLOBALS,
                    "Globals block is not terminated, so the std140 layout cannot be verified; removed the override "
                            + "so the vanilla block applies - merge int UseRgss by hand if the customization must be kept");
            return;
        }
        List<String> members = new ArrayList<String>();
        String indent = "    ";
        for (int i = start + 1; i < end; i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("//")) {
                continue;
            }
            if (members.isEmpty()) {
                indent = line.substring(0, line.indexOf(trimmed));
            }
            members.add(trimmed);
        }
        if (!members.equals(EXPECTED_74)) {
            workspace.deleteFile(GLOBALS);
            workspace.warnFormat(FORMAT, GLOBALS,
                    "Globals block differs from the 74.0 layout and terrain.fsh references UseRgss; removed the override "
                            + "so the vanilla block applies - merge int UseRgss at the end of the block by hand if the customization must be kept");
            return;
        }
        lines.add(end, indent + USE_RGSS);
        workspace.writeText(GLOBALS, String.join("\n", lines));
    }

    private static int indexOf(List<String> lines, Pattern pattern, int from) {
        for (int i = from; i < lines.size(); i++) {
            if (pattern.matcher(lines.get(i)).find()) {
                return i;
            }
        }
        return -1;
    }

    private static String stripComments(String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
    }
}
