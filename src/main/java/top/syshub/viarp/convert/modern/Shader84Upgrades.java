package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradeWorkspace;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * 84.0：原版把移动方块半透明渲染并回 {@code core/block}，旧的
 * {@code core/rendertype_translucent_moving_block} 阶段没有消费者。
 * <p>
 * 不能把覆写改名成 {@code core/block}：那会把只针对移动方块的效果扩大到全部半透明方块，
 * 覆盖原版程序，并与作者自己的 {@code core/block} 覆写冲突（红线 13 的「挪」：目标已存在则删旧保新）。
 */
final class Shader84Upgrades {

    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String REMOVED = "rendertype_translucent_moving_block";
    private static final String REPLACEMENT = "block";
    private static final List<String> STAGES = Arrays.asList(".vsh", ".fsh");

    private Shader84Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String stage : STAGES) {
            String file = CORE + REMOVED + stage;
            if (!workspace.hasFile(file)) {
                continue;
            }
            boolean shadowed = sameContent(workspace, file, CORE + REPLACEMENT + stage);
            workspace.deleteFile(file);
            if (!shadowed) {
                workspace.warn("Format 84.0 [" + file + "] vanilla replaced the moving-block translucent pipeline "
                        + "with core/block; removed unreachable legacy stage");
            }
        }
        warnRemainingReferences(workspace);
    }

    /** 作者自己的 core/block 阶段与旧阶段逐字节相同：删除不丢任何效果，保持安静（红线 15）。 */
    private static boolean sameContent(UpgradeWorkspace workspace, String left, String right) throws IOException {
        if (!workspace.hasFile(right)) {
            return false;
        }
        return Arrays.equals(Files.readAllBytes(workspace.path(left)), Files.readAllBytes(workspace.path(right)));
    }

    /** 包内 JSON 仍引用已删阶段时无法等价改写，保留文件并告警。 */
    private static void warnRemainingReferences(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.endsWith(".json") || !file.startsWith("assets/")) {
                continue;
            }
            String text = workspace.readText(file, "84.0 removed shader reference");
            if (text != null && text.contains(REMOVED)) {
                workspace.warn("Format 84.0 [" + file + "] still references minecraft:core/" + REMOVED
                        + ", which vanilla removed; the reference cannot be rewritten equivalently");
            }
        }
    }
}
