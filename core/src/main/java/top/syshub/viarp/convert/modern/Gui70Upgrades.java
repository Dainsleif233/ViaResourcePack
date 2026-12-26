package top.syshub.viarp.convert.modern;

import java.io.IOException;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 70：GUI 效果背景由 large/small 两张图合并为一张 nine_slice。
 *
 * <p>70.0 的 effect_background.png 与旧的 effect_background_small.png 逐字节相同，旧 large 的
 * 120x32 宽版设计没有等价目标；旧图在新版已无消费者，这里把可等价的部分搬到新路径并补 nine_slice 边车，
 * 搬不了或已有目标的旧图连同边车删除，避免留下永不生效的影子文件。</p>
 */
final class Gui70Upgrades {

    private static final int FORMAT = 70;
    private static final String DIR = UpgradeWorkspace.VANILLA + "textures/gui/sprites/container/inventory/";
    private static final String SMALL = DIR + "effect_background_small";
    private static final String LARGE = DIR + "effect_background_large";
    private static final String TARGET = DIR + "effect_background";
    private static final String NINE_SLICE =
            "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":32,\"height\":32,\"border\":4}}}";

    private Gui70Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        boolean small = workspace.hasFile(SMALL + ".png");
        boolean large = workspace.hasFile(LARGE + ".png");
        if (!small && !large) {
            return;
        }
        if (small) {
            migrateSmall(workspace);
        }
        if (large) {
            discard(workspace, LARGE, "the wide effect background was merged into the single nine_slice"
                    + " effect_background sprite and has no equivalent");
        }
    }

    private static void migrateSmall(UpgradeWorkspace workspace) throws IOException {
        if (workspace.hasFile(TARGET + ".png")) {
            discard(workspace, SMALL, "the pack already ships effect_background.png");
            return;
        }
        UpgradePng.Png png = UpgradePng.dimensions(workspace.path(SMALL + ".png"));
        workspace.copyFile(SMALL + ".png", TARGET + ".png");
        if (workspace.hasFile(SMALL + ".png.mcmeta")) {
            workspace.deleteFile(SMALL + ".png.mcmeta");
            workspace.warnFormat(FORMAT, SMALL + ".png.mcmeta",
                    "the old sidecar was not copied (the merged sprite needs a gui nine_slice sidecar) and was removed");
        }
        workspace.deleteFile(SMALL + ".png");
        if (workspace.hasFile(TARGET + ".png.mcmeta")) {
            workspace.warnFormat(FORMAT, SMALL + ".png",
                    "copied to effect_background.png, but the pack already provides its own sidecar so no"
                            + " nine_slice metadata was written");
            return;
        }
        if (png.width == 32 && png.height == 32) {
            workspace.writeNewText(TARGET + ".png.mcmeta", NINE_SLICE);
        } else {
            workspace.warnFormat(FORMAT, SMALL + ".png",
                    "copied to effect_background.png but it is " + png.width + "x" + png.height
                            + ", not 32x32; no nine_slice sidecar was written");
        }
    }

    /** 旧路径在 70 之后没有消费者：留着只会遮蔽新精灵，删除并说明。 */
    private static void discard(UpgradeWorkspace workspace, String base, String reason) throws IOException {
        workspace.deleteFile(base + ".png");
        workspace.deleteFile(base + ".png.mcmeta");
        workspace.warnFormat(FORMAT, base + ".png", reason + "; the legacy background has no consumer any more,"
                + " so it was removed and the vanilla sprite applies");
    }
}
