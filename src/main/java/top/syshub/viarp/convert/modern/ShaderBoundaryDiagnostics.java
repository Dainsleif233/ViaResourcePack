package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradeWorkspace;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** 报告并清理目标格式已无消费者的着色器：不可消费的旧阶段直接删除，保留只会留下影子覆写。 */
final class ShaderBoundaryDiagnostics {
    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String[] OLD_TEXT = {
            "rendertype_text", "rendertype_text_intensity", "rendertype_text_see_through",
            "rendertype_text_intensity_see_through", "rendertype_text_background",
            "rendertype_text_background_see_through"
    };
    private static final Pattern IMPORT = Pattern.compile("\\h*#\\h*moj_import\\h*(?:\"[^\"]+\"|<[^>]+>).*");
    private static final int IMPORT_PREVIEW = 4;
    private static final int SCAN_FILES = 512;
    private static final long SCAN_BYTES = 32L * 1024 * 1024;

    private ShaderBoundaryDiagnostics() {
    }

    static void inspect(int boundary, UpgradeWorkspace workspace, String migratedStage) throws IOException {
        if (boundary == 85 || boundary == 96) {
            removeDeadCoreStages(boundary, workspace);
        } else if (boundary == 93) {
            removeUncompilableImports(workspace, migratedStage);
        }
    }

    /**
     * 85.0 的六个文本变体与 96.0 的 text_background 在目标版本已没有对应的原版管线：
     * 包内同名阶段不会被任何程序取用，只会遮蔽新程序的作者预期。删掉让原版 core/text 接管。
     */
    private static void removeDeadCoreStages(int boundary, UpgradeWorkspace workspace) throws IOException {
        String[] names = boundary == 85 ? OLD_TEXT : new String[] {"text_background"};
        String message = boundary == 85
                ? "vanilla replaced the text shader variants with core/text (IS_GUI / IS_SEE_THROUGH / IS_GRAYSCALE); "
                        + "removed unreachable legacy stage so the vanilla program applies"
                : "vanilla removed this background shader stage and draws text backgrounds through glyph effects; "
                        + "removed unreachable legacy stage so the vanilla program applies";
        List<String> files = workspace.files();
        for (String name : names) {
            for (String suffix : new String[] {".vsh", ".fsh"}) {
                String file = CORE + name + suffix;
                if (files.contains(file)) {
                    workspace.deleteFile(file);
                    workspace.warn("Format " + boundary + " [" + file + "] " + message);
                }
            }
        }
    }

    /**
     * 93.0 起所有后端都用 ShaderC 编译，#moj_import 是非法指令。
     * 这样的阶段若被必选管线引用会让整次重载失败，无法修好位置声明前只能删除让原版回退。
     */
    private static void removeUncompilableImports(UpgradeWorkspace workspace, String migratedStage) throws IOException {
        boolean stages = false;
        boolean limited = false;
        int removed = 0;
        int remainingFiles = SCAN_FILES;
        long remainingBytes = SCAN_BYTES;
        for (String file : workspace.files()) {
            if (file.equals(migratedStage) || !file.startsWith("assets/")) {
                continue;
            }
            int slash = file.indexOf('/', "assets/".length());
            if (slash < 0 || !file.startsWith("/shaders/", slash)) {
                continue;
            }
            boolean stage = file.endsWith(".vsh") || file.endsWith(".fsh");
            stages |= stage;
            if (!stage && !file.endsWith(".glsl")) {
                continue;
            }
            long bytes = remainingFiles > 0 ? Files.size(workspace.path(file)) : Long.MAX_VALUE;
            if (remainingFiles == 0 || bytes > remainingBytes) {
                limited = true;
                continue;
            }
            remainingFiles--;
            remainingBytes -= bytes;
            removed += removeImports(workspace, file);
        }
        if (limited) {
            workspace.warn("Format 93: shader import scan budget exceeded; some legacy #moj_import files were not checked.");
        }
        if (stages && removed == 0) {
            workspace.warn("Format 93: custom shaders retained. Both render backends now use ShaderC; "
                    + "vertex inputs and inter-stage locations must be declared in source.");
        }
    }

    private static int removeImports(UpgradeWorkspace workspace, String file) throws IOException {
        String source = workspace.readText(file, "Format 93 shader imports");
        if (source == null || !source.contains("moj_import")) {
            return 0;
        }
        boolean block = false;
        int number = 0;
        int found = 0;
        String first = null;
        try (BufferedReader lines = new BufferedReader(new StringReader(source))) {
            String line;
            while ((line = lines.readLine()) != null) {
                number++;
                char[] visible = line.toCharArray();
                boolean quoted = false;
                for (int i = 0; i < line.length(); i++) {
                    char c = line.charAt(i);
                    char next = i + 1 < line.length() ? line.charAt(i + 1) : 0;
                    if (block) {
                        visible[i] = ' ';
                        if (c == '*' && next == '/') {
                            visible[++i] = ' ';
                            block = false;
                        }
                    } else if (quoted && c == '\\' && next != 0) {
                        i++;
                    } else if (c == '"') {
                        quoted = !quoted;
                    } else if (!quoted && c == '/' && next == '*') {
                        visible[i] = ' ';
                        visible[++i] = ' ';
                        block = true;
                    } else if (!quoted && c == '/' && next == '/') {
                        Arrays.fill(visible, i, visible.length, ' ');
                        break;
                    }
                }
                if (IMPORT.matcher(new String(visible)).matches()) {
                    if (first == null) {
                        first = "line " + number;
                    }
                    if (++found > IMPORT_PREVIEW) {
                        break;
                    }
                }
            }
        }
        if (found == 0) {
            return 0;
        }
        workspace.deleteFile(file);
        workspace.warn("Format 93 [" + file + "] " + first + ": #moj_import is an invalid directive once ShaderC compiles "
                + "every backend; removed the shader that cannot compile so the pack still loads with vanilla fallback");
        return 1;
    }
}
