package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.Set;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 81.0（26.1-snapshot-7）：旗帜与盾牌的底色层从 {@code base.png} 拆到独立精灵。
 *
 * <p>80.0 的 {@code BannerRenderer} 用 {@code entity/banner/base.png} 画旗帜骨架、旗面底色层
 * 和图案底图，盾牌也是同一个 {@code entity/shield/base.png} 兼作底色层与图案底图。
 * 81.0 把底色层改成 {@code entity/banner/banner_base.png} 与 {@code entity/shield/shield_base.png}，
 * 而 {@code base.png} 只留给图案底图（{@code BANNER_PATTERN_BASE}/{@code SHIELD_PATTERN_BASE}）。
 * 旧包覆写 {@code base.png} 时，底色层因此在 81.0 悄悄换回原版贴图；这里把旧文件复制到新路径
 * 恢复 80.0 的呈现。</p>
 *
 * <p>{@code base.png} 在 81.0 仍有用途，所以是复制、不是移动；目标已存在说明作者提前适配，
 * 直接保留两边、不覆盖也不告警（红线 15）。</p>
 */
public final class BannerBase81Upgrades {

    private BannerBase81Upgrades() {
    }

    public static void apply(UpgradeWorkspace workspace) throws IOException {
        Set<String> paths = workspace.foldedFiles();
        copyTexture(workspace, paths, "entity/banner/base", "entity/banner/banner_base");
        copyTexture(workspace, paths, "entity/shield/base", "entity/shield/shield_base");
    }

    private static void copyTexture(UpgradeWorkspace workspace, Set<String> paths, String from, String to)
            throws IOException {
        String source = UpgradeWorkspace.VANILLA + "textures/" + from + ".png";
        String target = UpgradeWorkspace.VANILLA + "textures/" + to + ".png";
        boolean png = workspace.hasFile(source);
        boolean metadata = workspace.hasFile(source + ".mcmeta");
        if (!png && !metadata) {
            return;
        }
        if (workspace.isOccupied(paths, target) || workspace.isOccupied(paths, target + ".mcmeta")) {
            return;
        }
        if (png) {
            workspace.copyFile(source, target);
            paths.add(UpgradeWorkspace.fold(target));
        }
        if (metadata) {
            workspace.copyFile(source + ".mcmeta", target + ".mcmeta");
            paths.add(UpgradeWorkspace.fold(target + ".mcmeta"));
        }
    }
}
