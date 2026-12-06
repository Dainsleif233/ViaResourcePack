package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradeWorkspace;

import java.io.IOException;
import java.util.List;

/** 报告并清理目标格式已无消费者的着色器：不可消费的旧阶段直接删除，保留只会留下影子覆写。 */
final class ShaderBoundaryDiagnostics {
    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String[] OLD_TEXT = {
            "rendertype_text", "rendertype_text_intensity", "rendertype_text_see_through",
            "rendertype_text_intensity_see_through", "rendertype_text_background",
            "rendertype_text_background_see_through"
    };
    private ShaderBoundaryDiagnostics() {
    }

    static void inspect(int boundary, UpgradeWorkspace workspace) throws IOException {
        if (boundary == 85 || boundary == 96) {
            removeDeadCoreStages(boundary, workspace);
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
}