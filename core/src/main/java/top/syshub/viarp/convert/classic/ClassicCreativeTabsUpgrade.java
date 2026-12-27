package top.syshub.viarp.convert.classic;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 12（22w45a–23w07a / 1.19.3）：创造模式物品栏标签页（tabs.png）自适应重排迁移。
 * <p>
 * 在 1.19.2 及更早版本（Format 3~11）中，创造模式标签页每列宽度为 28 像素，列步长为 28 像素（7 列共 196 像素）。
 * 1.19.3（Format 12）原版客户端将标签页宽度与采样步长由 28 像素缩减至 26 像素（7 列共 182 像素）。
 * 若直接在 1.19.3+ 使用旧版 tabs.png，各列将发生 2px、4px...12px 的严重累积向左错位与撕裂。
 * <p>
 * 本规则检测旧版 28 像素布局，以标签页中心轴为基准对称裁切 2 像素（左右各 13 像素），无损保留两侧边框与圆角，
 * 将每行 7 列标签页重排至 26 像素新步长，并完整自适应高清倍率 s。
 */
final class ClassicCreativeTabsUpgrade {

    private static final String TABS = UpgradeWorkspace.VANILLA
            + "textures/gui/container/creative_inventory/tabs.png";

    private ClassicCreativeTabsUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        if (!files.contains(TABS)) {
            return;
        }
        Path path = workspace.path(TABS);
        UpgradePng.Png info = UpgradePng.dimensions(path);
        if (info == null || info.width != info.height || info.width % 256 != 0) {
            return;
        }

        BufferedImage oldImage;
        try {
            oldImage = UpgradePng.scaledSheet(path, 256, 256);
        } catch (IOException e) {
            return;
        }
        if (oldImage == null) {
            return;
        }

        try {
            int s = oldImage.getWidth() / 256;
            // 检测是否为旧版 28 像素布局：
            // 在 26 像素新布局中，7 列标签页止于 x = 182 * s，区域 [184*s, 194*s] 在前 4 行均为透明背景。
            // 在 28 像素旧布局中，第 6 列（第 7 个标签）跨越 [168*s, 195*s]，区域 [184*s, 192*s] 存在实体不透明像素。
            if (!isOld28PixelLayout(oldImage, s)) {
                return;
            }

            BufferedImage newImage = new BufferedImage(oldImage.getWidth(), oldImage.getHeight(),
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = newImage.createGraphics();
            try {
                // 1. 处理 4 行标签页（上未选、上已选、下未选、下已选），每行 7 列
                for (int row = 0; row < 4; row++) {
                    int rowY = row * 32 * s;
                    for (int col = 0; col < 7; col++) {
                        int oldX = col * 28 * s;
                        int newX = col * 26 * s;
                        BufferedImage oldTab = oldImage.getSubimage(oldX, rowY, 28 * s, 32 * s);
                        if (hasVisiblePixels(oldTab)) {
                            // 对称 3-Slice：左半部 13s（保留原图 0..13s），右半部 13s（保留原图 15s..28s，跳过中心 2s 填充区）
                            BufferedImage leftHalf = oldTab.getSubimage(0, 0, 13 * s, 32 * s);
                            BufferedImage rightHalf = oldTab.getSubimage(15 * s, 0, 13 * s, 32 * s);
                            g.drawImage(leftHalf, newX, rowY, null);
                            g.drawImage(rightHalf, newX + 13 * s, rowY, null);
                        }
                    }
                }
                // 2. 拷贝滚动条与禁用滚动条（232*s, 0, 24*s, 32*s）
                g.drawImage(oldImage.getSubimage(232 * s, 0, 24 * s, 32 * s), 232 * s, 0, null);

                // 3. 拷贝下半部分（y >= 128*s）
                g.drawImage(oldImage.getSubimage(0, 128 * s, 256 * s, 128 * s), 0, 128 * s, null);
            } finally {
                g.dispose();
            }

            replaceImage(workspace, TABS, newImage);
        } finally {
            oldImage.flush();
        }
    }

    private static boolean isOld28PixelLayout(BufferedImage image, int s) {
        int probeX = 186 * s;
        int probeW = 6 * s;
        for (int row = 0; row < 4; row++) {
            int rowY = row * 32 * s + 6 * s;
            int rowH = 20 * s;
            if (hasVisiblePixels(image.getSubimage(probeX, rowY, probeW, rowH))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasVisiblePixels(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (((image.getRGB(x, y) >>> 24) & 0xFF) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void replaceImage(UpgradeWorkspace workspace, String targetName, BufferedImage image) throws IOException {
        Path target = workspace.path(targetName);
        Path staging = Files.createTempDirectory(target.getParent(), ".viarp-tabs-");
        Path encoded = staging.resolve("image.png");
        try {
            UpgradePng.writeNew(encoded, image);
            workspace.moveStagedFile(encoded, targetName, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(encoded);
            Files.delete(staging);
        }
    }
}
