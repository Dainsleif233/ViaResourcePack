package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 70：LineWidth 由 DynamicTransforms 的 uniform 成员改为顶点属性。
 *
 * <p>70.0 删除了 include/dynamictransforms.glsl 里的 float LineWidth，改由 rendertype_lines.vsh
 * 自己声明 in float LineWidth。覆写旧 include 或旧 vsh 的包会在着色器编译阶段失败（ShaderManager
 * 对必需管线直接抛异常），这里做最小改写。</p>
 */
final class Shader70Upgrades {

    private static final int FORMAT = 70;
    private static final String INCLUDE = UpgradeWorkspace.VANILLA + "shaders/include/dynamictransforms.glsl";
    private static final String LINES = UpgradeWorkspace.VANILLA + "shaders/core/rendertype_lines.vsh";
    private static final Pattern BLOCK_END = Pattern.compile("^\\s*}\\s*;\\s*$");
    private static final Pattern MEMBER = Pattern.compile("^\\s*float\\s+LineWidth\\s*;\\s*$");
    private static final Pattern ATTRIBUTE = Pattern.compile("\\bin\\s+float\\s+LineWidth\\s*;");
    private static final Pattern DECLARATION = Pattern.compile("\\bfloat\\s+LineWidth\\s*;");
    private static final Pattern USE = Pattern.compile("\\bLineWidth\\b");
    private static final Pattern MAIN = Pattern.compile("^\\s*void\\s+main\\s*\\(");

    private Shader70Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateInclude(workspace);
        migrateLines(workspace);
    }

    private static void migrateInclude(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(INCLUDE)) {
            return;
        }
        String text = workspace.readText(INCLUDE, "Format 70");
        if (text == null) {
            return;
        }
        List<String> lines = new ArrayList<String>(Arrays.asList(text.replace("\r\n", "\n").split("\n", -1)));
        int start = indexOfBlockStart(lines);
        if (start < 0) {
            return;
        }
        int end = indexOf(lines, BLOCK_END, start);
        if (end < 0) {
            return;
        }
        for (int i = start + 1; i < end; i++) {
            if (MEMBER.matcher(lines.get(i)).matches()) {
                lines.remove(i);
                workspace.writeText(INCLUDE, String.join("\n", lines));
                workspace.warnFormat(FORMAT, INCLUDE,
                        "removed float LineWidth from the DynamicTransforms block; line width is a vertex attribute since format 70");
                return;
            }
        }
    }

    private static void migrateLines(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(LINES)) {
            return;
        }
        String text = workspace.readText(LINES, "Format 70");
        if (text == null) {
            return;
        }
        String code = stripComments(text);
        if (!USE.matcher(code).find()) {
            return;
        }
        if (ATTRIBUTE.matcher(code).find()) {
            return;
        }
        if (DECLARATION.matcher(code).find()) {
            workspace.warnFormat(FORMAT, LINES,
                    "declares LineWidth itself but the engine no longer sets it; line width reads 0 until it is declared as a vertex attribute");
            return;
        }
        List<String> lines = new ArrayList<String>(Arrays.asList(text.replace("\r\n", "\n").split("\n", -1)));
        int main = indexOf(lines, MAIN, 0);
        if (main < 0) {
            workspace.warnFormat(FORMAT, LINES,
                    "uses LineWidth but no void main was found; cannot add the vertex attribute, review it manually");
            return;
        }
        lines.add(main, "in float LineWidth;");
        workspace.writeText(LINES, String.join("\n", lines));
        workspace.warnFormat(FORMAT, LINES,
                "added in float LineWidth; line width is a vertex attribute since format 70");
    }

    private static int indexOfBlockStart(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.contains("uniform") && line.contains("DynamicTransforms") && line.contains("{")) {
                return i;
            }
        }
        return -1;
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

