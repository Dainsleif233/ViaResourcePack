package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.JsonAccess;

/** 格式 33 → 34 的着色器边界：core 的 blend 字段失效告知、三个退役程序与 blit_screen 旧契约的死文件清理。
 *  只处理 assets/minecraft/shaders/core/ 下的原版入口；自定义命名空间的着色器既无装载入口，也不读不改不报。 */
final class Shader34Upgrades {

    private static final int FORMAT = 34;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String BLIT_SCREEN = "blit_screen";
    private static final String[] STAGE_SUFFIXES = {".json", ".vsh", ".fsh"};

    /** 24w21a 把这三个 core 程序连同预加载清单一起删掉：包内同名文件再没有装载入口，是纯影子覆写。
     *  值是各自的后继程序——后继活着且有自己的消费方集合，搬过去等同语义扩张，所以只告知不改名。 */
    private static final Map<String, String> RETIRED_PROGRAMS = retiredPrograms();

    private Shader34Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        deleteRetiredCorePrograms(workspace);
        deleteRetiredBlitScreen(workspace);
        warnIgnoredBlend(workspace);
    }

    private static Map<String, String> retiredPrograms() {
        Map<String, String> programs = new LinkedHashMap<String, String>();
        programs.put("position_color_tex", "position_tex_color");
        programs.put("rendertype_armor_glint", "rendertype_armor_entity_glint");
        programs.put("rendertype_glint_direct", "rendertype_glint");
        return programs;
    }

    private static void deleteRetiredCorePrograms(UpgradeWorkspace workspace) throws IOException {
        for (Map.Entry<String, String> program : RETIRED_PROGRAMS.entrySet()) {
            String stem = program.getKey();
            for (String suffix : STAGE_SUFFIXES) {
                String file = CORE + stem + suffix;
                if (!workspace.hasFile(file)) {
                    continue;
                }
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file,
                        "vanilla removed this core program in format 34 (its preload entry is gone, so the file can never be opened again); "
                                + "removed the unreachable legacy stage so the vanilla program applies. "
                                + "The successor is " + program.getValue()
                                + " with its own consumer set, so the stage was not renamed into it");
            }
        }
    }

    private static void deleteRetiredBlitScreen(UpgradeWorkspace workspace) throws IOException {
        for (String suffix : STAGE_SUFFIXES) {
            String file = CORE + BLIT_SCREEN + suffix;
            if (!workspace.hasFile(file)) {
                continue;
            }
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file,
                    "vanilla rewrote the blit_screen contract in format 34: the vertex stage now gets normalized Position in 0..1 "
                            + "with no ModelViewMat/ProjMat, and neither UV nor Color attributes are supplied; the legacy stage would "
                            + "misplace or black out the whole screen, so it was removed and the vanilla blit program applies. "
                            + "Rewrite by hand against the new contract if the override is still wanted");
        }
    }

    /** blend 自 24w21a 起不再被 ShaderInstance 读取，但多余字段不阻断加载：只有值不等于原版默认时才值得告知。
     *  注意 shaders/program/*.json 的 blend 仍由 EffectInstance 解析，本方法只看 core/。 */
    private static void warnIgnoredBlend(UpgradeWorkspace workspace) throws IOException {
        String corePrefix = UpgradeWorkspace.fold(CORE);
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(corePrefix) || !folded.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "Format 34");
            if (root == null || !root.containsKey("blend")) {
                continue;
            }
            Map<String, Object> blend = JsonAccess.object(root.get("blend"));
            if (blend == null) {
                workspace.warnFormat(FORMAT, file, "blend is no longer parsed from shaders/core definitions in format 34 "
                        + "and this value is not an object; blending is now driven by the render type state, so it does nothing");
                continue;
            }
            if (isVanillaDefaultBlend(blend)) {
                continue;
            }
            workspace.warnFormat(FORMAT, file, "blend is no longer parsed from shaders/core definitions in format 34 "
                    + "and this value differs from the vanilla default (func add, srcrgb srcalpha, dstrgb 1-srcalpha); "
                    + "blending is now driven by the render type state, so the configured factors no longer apply. "
                    + "The file was kept because the extra field does not block loading");
        }
    }

    /** 按 24w20a 的 parseBlendNode 语义还原实际生效的组合，再与 59 个原版 core JSON 共用的默认值比较。
     *  func 缺省等价 add；alpha 的两个键缺省时继承 RGB 通道，所以显式写出同样的 alpha 组合也视为默认。 */
    private static boolean isVanillaDefaultBlend(Map<String, Object> blend) {
        return "add".equals(JsonAccess.string(blend, "func", "add"))
                && "srcalpha".equals(JsonAccess.string(blend, "srcrgb", null))
                && "1-srcalpha".equals(JsonAccess.string(blend, "dstrgb", null))
                && "srcalpha".equals(JsonAccess.string(blend, "srcalpha", "srcalpha"))
                && "1-srcalpha".equals(JsonAccess.string(blend, "dstalpha", "1-srcalpha"));
    }
}
