package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradeWorkspace;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** 只报告可定位的原版着色器接口变化，不改写或编译用户 GLSL。 */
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
            String[] names = boundary == 85 ? OLD_TEXT : new String[] {"text_background"};
            String message = boundary == 85
                    ? "vanilla text shader variants consolidated; vertex format and bindings differ. Retaining legacy file; renaming is insufficient."
                    : "vanilla background shader entrypoint removed and drawn via glyph effects; retaining legacy file";
            List<String> files = workspace.files();
            for (String name : names) {
                for (String suffix : new String[] {".vsh", ".fsh"}) {
                    String file = CORE + name + suffix;
                    if (files.contains(file)) {
                        workspace.warn("Format " + boundary + " [" + file + "] " + message);
                    }
                }
            }
        } else if (boundary == 93) {
            boolean stages = false;
            boolean limited = false;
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
                if (stage || file.endsWith(".glsl")) {
                    long bytes = remainingFiles > 0 ? Files.size(workspace.path(file)) : Long.MAX_VALUE;
                    if (remainingFiles == 0 || bytes > remainingBytes) {
                        limited = true;
                        continue;
                    }
                    remainingFiles--;
                    remainingBytes -= bytes;
                    inspectImports(workspace, file);
                }
            }
            if (limited) {
                workspace.warn("Format 93: shader import scan budget exceeded; some unmigrated files skipped, retained unmodified.");
            }
            if (stages) {
                workspace.warn("Format 93: retaining custom shaders. Both render backends now use ShaderC; "
                        + "verify vertex input names, inter-stage locations, types, interpolation, and pipeline bindings.");
            }
        }
    }

    private static void inspectImports(UpgradeWorkspace workspace, String file) throws IOException {
        String source = workspace.readText(file, "Format 93 shader imports");
        if (source == null || !source.contains("moj_import")) {
            return;
        }
        boolean block = false;
        int number = 0;
        int found = 0;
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
                    if (found++ == IMPORT_PREVIEW) {
                        workspace.warn("Format 93 [" + file + "] additional legacy imports omitted; retaining original file");
                        break;
                    }
                    workspace.warn("Format 93 [" + file + ":" + number + "] retaining #moj_import; "
                            + "new #include resolves by resource ID from shaders/include/, not relative to referencing file.");
                }
            }
        }
    }
}
