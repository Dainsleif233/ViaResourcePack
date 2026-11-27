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
package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class ClassicLogoUpgradeTest {

    private static final String LOGO = "assets/minecraft/textures/gui/title/minecraft.png";
    private static final String EASTER_EGG = "assets/minecraft/textures/gui/title/minceraft.png";
    private static final String EDITION = "assets/minecraft/textures/gui/title/edition.png";

    @TempDir
    Path temp;

    @Test
    void migratesStandard256LogoWithSymmetricCropAndEasterEgg() throws IOException {
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        // 前半截 MINEC (0..155)
        for (int y = 0; y < 44; y++) {
            for (int x = 0; x < 155; x++) {
                image.setRGB(x, y, 0xFFFF0000);
            }
        }
        // 后半截 RAFT (0..119)，总宽为 155 + 119 = 274
        for (int y = 45; y < 89; y++) {
            for (int x = 0; x < 119; x++) {
                image.setRGB(x, y, 0xFF0000FF);
            }
        }

        writeImage(LOGO, image);
        List<String> warnings = upgrade();

        // 验证主 Logo 升级为 256x64 (4:1)
        UpgradePng.Png newLogoInfo = UpgradePng.dimensions(temp.resolve(LOGO));
        assertThat(newLogoInfo.width).isEqualTo(256);
        assertThat(newLogoInfo.height).isEqualTo(64);

        // 验证左右对称裁切各 9 像素：
        // 拼合后总宽 274，中心位于 137。裁切窗口为 [137 - 128, 137 + 128] = [9, 265]。
        // 原 p1 (0..155) 经裁切后，前 155 - 9 = 146 像素为红色（MINEC 剩余部分），后续像素为蓝色（RAFT 部分）。
        BufferedImage result = UpgradePng.scaledSheet(temp.resolve(LOGO), 256, 64);
        assertThat(result.getRGB(0, 20)).isEqualTo(0xFFFF0000);
        assertThat(result.getRGB(145, 20)).isEqualTo(0xFFFF0000);
        assertThat(result.getRGB(146, 20)).isEqualTo(0xFF0000FF);
        // 右端第 255 列像素（原图 x = 264）仍属于 RAFT (0..265) 范围，应为蓝色
        assertThat(result.getRGB(255, 20)).isEqualTo(0xFF0000FF);

        // 验证联动生成 Minceraft 彩蛋
        assertThat(Files.exists(temp.resolve(EASTER_EGG))).isTrue();
        UpgradePng.Png easterInfo = UpgradePng.dimensions(temp.resolve(EASTER_EGG));
        assertThat(easterInfo.width).isEqualTo(256);
        assertThat(easterInfo.height).isEqualTo(64);

        assertThat(warnings).noneMatch(w -> w.contains(LOGO));
    }

    @Test
    void supportsHdScalingLogo() throws IOException {
        int s = 8; // 2048x2048 高清材质包
        BufferedImage image = new BufferedImage(256 * s, 256 * s, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 44 * s; y++) {
            for (int x = 0; x < 155 * s; x++) {
                image.setRGB(x, y, 0xFFFF0000);
            }
        }
        for (int y = 45 * s; y < 89 * s; y++) {
            for (int x = 0; x < 119 * s; x++) {
                image.setRGB(x, y, 0xFF0000FF);
            }
        }

        writeImage(LOGO, image);
        upgrade();

        // 验证自适应输出 2048x512 高清贴图
        UpgradePng.Png newLogoInfo = UpgradePng.dimensions(temp.resolve(LOGO));
        assertThat(newLogoInfo.width).isEqualTo(2048);
        assertThat(newLogoInfo.height).isEqualTo(512);
    }

    @Test
    void retainsAlreadyMigrated4to1Logo() throws IOException {
        BufferedImage image = new BufferedImage(256, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(10, 10, 0xFF123456);

        writeImage(LOGO, image);
        upgrade();

        UpgradePng.Png info = UpgradePng.dimensions(temp.resolve(LOGO));
        assertThat(info.width).isEqualTo(256);
        assertThat(info.height).isEqualTo(64);
    }

    @Test
    void migratesAndCentersEditionImage() throws IOException {
        BufferedImage image = new BufferedImage(128, 16, BufferedImage.TYPE_INT_ARGB);
        // 有效文字区域位于左侧 98x14 (0..98)
        for (int y = 0; y < 14; y++) {
            for (int x = 0; x < 98; x++) {
                image.setRGB(x, y, 0xFF00FF00);
            }
        }

        writeImage(EDITION, image);
        upgrade();

        UpgradePng.Png editionInfo = UpgradePng.dimensions(temp.resolve(EDITION));
        assertThat(editionInfo.width).isEqualTo(128);
        assertThat(editionInfo.height).isEqualTo(16);

        // 验证文字区域已水平居中放置：左边距应为 (128 - 98) / 2 = 15
        BufferedImage result = UpgradePng.scaledSheet(temp.resolve(EDITION), 128, 16);
        int alphaLeft = (result.getRGB(0, 7) >>> 24) & 0xFF;
        assertThat(alphaLeft).isEqualTo(0);
        int alphaText = (result.getRGB(15, 7) >>> 24) & 0xFF;
        assertThat(alphaText).isGreaterThan(0);
    }

    @Test
    void retainsMalformedOrNonSquareLogo() throws IOException {
        BufferedImage image = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);
        writeImage(LOGO, image);

        List<String> warnings = upgrade();

        assertThat(warnings).anyMatch(w -> w.contains(LOGO) && w.contains("保留旧图"));
    }

    private void writeImage(String relative, BufferedImage image) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        UpgradePng.writeNew(target, image);
        Files.writeString(temp.resolve("pack.mcmeta"),
                "{\"pack\":{\"pack_format\":13,\"description\":\"test\"}}");
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(97, 1), false);
    }
}
