package top.syshub.viarp.convert.modern;

import java.io.IOException;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 79：原版删除了演示界面的背景贴图。
 *
 * <p>79.0（26.1-snapshot-5）删除了 DemoIntroScreen，演示界面改为通用弹窗并复用既有的
 * popup/background 精灵。textures/gui/demo_background.png 因此没有任何消费者，旧包里的覆盖
 * 只会成为永不加载的死文件，按红线 13 的「删」处理并记录原因。</p>
 */
final class Gui79Upgrades {

    private static final int FORMAT = 79;
    private static final String BACKGROUND = UpgradeWorkspace.VANILLA + "textures/gui/demo_background.png";
    private static final String METADATA = BACKGROUND + ".mcmeta";

    private Gui79Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(BACKGROUND)) {
            return;
        }
        workspace.deleteFile(BACKGROUND);
        if (workspace.hasFile(METADATA)) {
            workspace.deleteFile(METADATA);
        }
        workspace.warnFormat(FORMAT, BACKGROUND,
                "removed the demo screen background; 79.0 deleted DemoIntroScreen and the demo screen "
                        + "now uses the popup/background sprite, so nothing consumes this texture");
    }
}
