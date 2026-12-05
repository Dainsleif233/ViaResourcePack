package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/** 格式 50 → 51 的着色器边界：后处理顶点着色器的 Position 从像素坐标改成 [0,1] 单位四边形。
 *  25w06a 起 PostPass 与 LightTexture 改用 RenderSystem.getQuadVertices()，原版 6 个 post/*.vsh
 *  同步把投影改成 Position.xy * OutSize、把纹理坐标改成 Position.xy。旧覆写仍能编译，但整图会被
 *  压进左下角，属于静默错误而不是加载失败，所以只能在两条旧表达式同时存在时精确改写，其余告警保留。
 *  这是顶点数据契约（格式级 ABI）变化，不是原版内容变化，因此扫描所有命名空间的 shaders/post/*.vsh。 */
final class Shader51Upgrades {

    private static final int FORMAT = 51;
    private static final String POST = "/shaders/post/";

    /** 旧投影：ProjMat * vec4(Position.xy, ...)，允许任意空白。 */
    private static final Pattern OLD_PROJECTION = Pattern.compile("ProjMat\\s*\\*\\s*vec4\\(\\s*Position\\.xy\\s*,");
    private static final String NEW_PROJECTION = "ProjMat * vec4(Position.xy * OutSize,";

    /** 旧纹理坐标：Position.xy / OutSize。 */
    private static final Pattern OLD_TEXCOORD = Pattern.compile("Position\\.xy\\s*/\\s*OutSize");
    private static final String NEW_TEXCOORD = "Position.xy";

    private Shader51Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!isPostVertexShader(file)) {
                continue;
            }
            String text = workspace.readText(file, "Format 51");
            if (text == null) {
                continue;
            }
            boolean projection = OLD_PROJECTION.matcher(text).find();
            boolean texcoord = OLD_TEXCOORD.matcher(text).find();
            if (!projection && !texcoord) {
                continue;
            }
            if (!projection || !texcoord) {
                workspace.warnFormat(FORMAT, file, "format 51 changed the post vertex shader contract: Position is now a"
                        + " [0,1] unit quad instead of pixel coordinates, so this shader must scale by OutSize before"
                        + " projecting and use Position.xy directly as the texture coordinate. Only one of the two legacy"
                        + " expressions was found, so the intent could not be proven; left the file unchanged for a manual"
                        + " migration (it still compiles but renders into the bottom-left corner)");
                continue;
            }
            String migrated = OLD_TEXCOORD.matcher(OLD_PROJECTION.matcher(text).replaceAll(Matcher.quoteReplacement(NEW_PROJECTION)))
                    .replaceAll(Matcher.quoteReplacement(NEW_TEXCOORD));
            workspace.writeText(file, migrated);
            workspace.warnFormat(FORMAT, file, "format 51 draws post passes with a [0,1] unit quad; rewrote the legacy"
                    + " pixel-space expressions to ProjMat * vec4(Position.xy * OutSize, ...) and texCoord = Position.xy");
        }
    }

    private static boolean isPostVertexShader(String file) {
        String folded = UpgradeWorkspace.fold(file);
        return folded.endsWith(".vsh") && folded.contains(POST);
    }
}
