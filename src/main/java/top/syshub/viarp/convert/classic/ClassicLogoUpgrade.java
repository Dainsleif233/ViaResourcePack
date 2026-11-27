/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package top.syshub.viarp.convert.classic;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;

/**
 * 格式 14（23w14a–23w16a）：主菜单 Logo 与副标题自适应自动裁切与居中迁移。
 * <p>
 * 旧版主菜单 Logo (minecraft.png) 采用 256×256 切片垂直堆叠：前半截 (0,0,155s,44s)、后半截 (0,45s,155s,44s)，
 * 旧版屏幕以中心为基准向左右各延展 137s，实际显示总宽为 274s。新版原版统一采用 4:1 的单次绘制完整贴图（基准 256×64，视口 256×44）。
 * 本规则将旧切片拼合为完整 Logo，按目标宽度的一半（128s）从中心向左右对称自动裁切各 9s，无损保留 1:1 原生像素并自适应高清倍率 s。
 */
final class ClassicLogoUpgrade {

    private static final String VANILLA = "assets/minecraft/";
    private static final String LOGO = VANILLA + "textures/gui/title/minecraft.png";
    private static final String EASTER_EGG = VANILLA + "textures/gui/title/minceraft.png";
    private static final String EDITION = VANILLA + "textures/gui/title/edition.png";

    private ClassicLogoUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace, int edge) throws IOException {
        List<String> files = workspace.files();
        if (files.contains(LOGO)) {
            upgradeLogo(workspace, files, edge);
        }
        if (files.contains(EDITION)) {
            upgradeEdition(workspace, files, edge);
        }
    }

    private static void upgradeLogo(UpgradeWorkspace workspace, List<String> files, int edge) throws IOException {
        Path path = workspace.path(LOGO);
        UpgradePng.Png info = UpgradePng.dimensions(path);

        // 若贴图已经是新版的 4:1 布局，说明包作者已按新版适配，保持原样。
        if (info.width % 256 == 0 && info.height == info.width / 4) {
            return;
        }

        // 旧版贴图必须为等比正方形且边长为 256 的整倍数。
        if (info.width != info.height || info.width % 256 != 0) {
            workspace.warn("进入格式 " + edge + "：" + LOGO + "：尺寸不是 256 整倍数正方形，保留旧图");
            return;
        }

        BufferedImage oldImage;
        try {
            oldImage = UpgradePng.scaledSheet(path, 256, 256);
        } catch (IOException e) {
            workspace.warn("进入格式 " + edge + "：" + LOGO + "：无法解析旧 PNG，保留旧图（" + e.getMessage() + "）");
            return;
        }

        try {
            int s = oldImage.getWidth() / 256;
            int pieceW = 155 * s;
            int pieceH = 44 * s;

            // 提取前半截 MINEC 与后半截 RAFT
            BufferedImage p1 = oldImage.getSubimage(0, 0, pieceW, pieceH);
            BufferedImage p2 = oldImage.getSubimage(0, 45 * s, pieceW, pieceH);

            if (!hasVisiblePixels(p1) && !hasVisiblePixels(p2)) {
                return;
            }

            // 横向拼合为完整旧 Logo（宽 310s，高 44s）
            BufferedImage assembled = new BufferedImage(310 * s, pieceH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = assembled.createGraphics();
            try {
                g.drawImage(p1, 0, 0, null);
                g.drawImage(p2, pieceW, 0, null);
            } finally {
                g.dispose();
            }

            // 计算横向内容边界
            int minX = findMinX(assembled);
            int maxX = findMaxX(assembled);
            if (minX >= maxX) {
                return;
            }

            int targetW = 256 * s;
            int targetH = 64 * s;
            int halfW = targetW / 2; // 左右各取一半宽度：128s
            double center = (minX + maxX) / 2.0;

            int activeW = maxX - minX;
            BufferedImage newLogo = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D gDest = newLogo.createGraphics();
            int srcX = 0;
            int destX = 0;
            try {
                if (activeW <= targetW) {
                    destX = (targetW - activeW) / 2;
                    gDest.drawImage(assembled.getSubimage(minX, 0, activeW, pieceH), destX, 0, null);
                } else {
                    // 左右各取宽度的一半（从中心向左右各取 128s，对称裁切溢出的各 9s）
                    srcX = (int) Math.round(center - halfW);
                    if (srcX < 0) {
                        srcX = 0;
                    }
                    if (srcX + targetW > assembled.getWidth()) {
                        srcX = assembled.getWidth() - targetW;
                    }
                    gDest.drawImage(assembled.getSubimage(srcX, 0, targetW, pieceH), 0, 0, null);
                }
            } finally {
                gDest.dispose();
            }

            replaceImage(path, newLogo);

            // 若包内未提供 minceraft.png，联动生成 Minceraft 经典彩蛋贴图
            if (!hasFileCaseInsensitive(files, EASTER_EGG)) {
                generateEasterEgg(workspace, oldImage, s, pieceH, targetW, targetH, activeW, minX, destX, srcX);
            }
        } finally {
            oldImage.flush();
        }
    }

    private static void generateEasterEgg(UpgradeWorkspace workspace, BufferedImage oldImage, int s,
                                          int pieceH, int targetW, int targetH,
                                          int activeW, int minX, int destX, int srcX) throws IOException {
        // 原版彩蛋切片：交换字母 C 与 E
        BufferedImage easter = new BufferedImage(310 * s, pieceH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = easter.createGraphics();
        try {
            BufferedImage pMine = oldImage.getSubimage(0, 0, 99 * s, pieceH);
            BufferedImage pC = oldImage.getSubimage(129 * s, 0, 27 * s, pieceH);
            BufferedImage pJoint = oldImage.getSubimage(126 * s, 0, 3 * s, pieceH);
            BufferedImage pE = oldImage.getSubimage(99 * s, 0, 26 * s, pieceH);
            BufferedImage pRaft = oldImage.getSubimage(0, 45 * s, 155 * s, pieceH);

            g.drawImage(pMine, 0, 0, null);
            g.drawImage(pC, 99 * s, 0, null);
            g.drawImage(pJoint, (99 + 26) * s, 0, null);
            g.drawImage(pE, (99 + 26 + 3) * s, 0, null);
            g.drawImage(pRaft, 155 * s, 0, null);
        } finally {
            g.dispose();
        }

        BufferedImage newEaster = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gDest = newEaster.createGraphics();
        try {
            if (activeW <= targetW) {
                gDest.drawImage(easter.getSubimage(minX, 0, activeW, pieceH), destX, 0, null);
            } else {
                gDest.drawImage(easter.getSubimage(srcX, 0, targetW, pieceH), 0, 0, null);
            }
        } finally {
            gDest.dispose();
        }

        Path target = workspace.path(EASTER_EGG);
        Files.createDirectories(target.getParent());
        UpgradePng.writeNew(target, newEaster);
    }

    private static void upgradeEdition(UpgradeWorkspace workspace, List<String> files, int edge) throws IOException {
        Path path = workspace.path(EDITION);
        UpgradePng.Png info = UpgradePng.dimensions(path);

        // 旧版与新版 edition 均为 8:1 比例（128s × 16s）
        if (info.width % 128 != 0 || info.height != info.width / 8) {
            workspace.warn("进入格式 " + edge + "：" + EDITION + "：尺寸不符合 8:1 比例，保留旧图");
            return;
        }

        BufferedImage oldImage;
        try {
            oldImage = UpgradePng.scaledSheet(path, 128, 16);
        } catch (IOException e) {
            workspace.warn("进入格式 " + edge + "：" + EDITION + "：无法解析旧 PNG，保留旧图（" + e.getMessage() + "）");
            return;
        }

        try {
            int s = oldImage.getWidth() / 128;
            int minX = findMinX(oldImage);
            int maxX = findMaxX(oldImage);
            if (minX >= maxX) {
                return;
            }

            // 若左右边距已基本对称，说明作者已经是居中贴图，不重复调整
            if (minX > 0 && Math.abs(minX - (oldImage.getWidth() - maxX)) <= 2 * s) {
                return;
            }

            int activeW = maxX - minX;
            int activeH = findActiveHeight(oldImage);
            if (activeH <= 0) {
                return;
            }

            int destX = (oldImage.getWidth() - activeW) / 2;
            BufferedImage newEdition = new BufferedImage(oldImage.getWidth(), oldImage.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = newEdition.createGraphics();
            try {
                g.drawImage(oldImage.getSubimage(minX, 0, activeW, activeH), destX, 0, null);
            } finally {
                g.dispose();
            }

            replaceImage(path, newEdition);
        } finally {
            oldImage.flush();
        }
    }

    private static int findMinX(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                if (((img.getRGB(x, y) >>> 24) & 0xFF) > 0) {
                    return x;
                }
            }
        }
        return w;
    }

    private static int findMaxX(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        for (int x = w - 1; x >= 0; x--) {
            for (int y = 0; y < h; y++) {
                if (((img.getRGB(x, y) >>> 24) & 0xFF) > 0) {
                    return x + 1;
                }
            }
        }
        return 0;
    }

    private static int findActiveHeight(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                if (((img.getRGB(x, y) >>> 24) & 0xFF) > 0) {
                    return y + 1;
                }
            }
        }
        return 0;
    }

    private static boolean hasVisiblePixels(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (((img.getRGB(x, y) >>> 24) & 0xFF) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasFileCaseInsensitive(List<String> files, String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        for (String file : files) {
            if (file.toLowerCase(Locale.ROOT).equals(lower)) {
                return true;
            }
        }
        return false;
    }

    private static void replaceImage(Path target, BufferedImage image) throws IOException {
        Path staging = Files.createTempDirectory(target.getParent(), ".viarp-logo-");
        Path encoded = staging.resolve("image.png");
        try {
            UpgradePng.writeNew(encoded, image);
            Files.move(encoded, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(encoded);
            Files.delete(staging);
        }
    }
}
