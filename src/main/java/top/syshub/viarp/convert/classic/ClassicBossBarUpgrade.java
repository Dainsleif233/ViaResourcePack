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

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 2（1.9 / 15w31a）：将 1.8 icons.png 中的 Boss 血条切片迁移至独立 bars.png。
 * <p>
 * 1.8 客户端由 GameGui 从 textures/gui/icons.png 的 (0, 74, 182, 5) 和 (0, 79, 182, 5)
 * 渲染单个 Boss 底框与填充条；1.9 删除此代码，改由 BossEventOverlay 从独立的 textures/gui/bars.png
 * (256×256) 渲染多色与分段条。若包内自定义了 icons.png 且未提供 bars.png，本规则将旧血条切片并
 * 填充至新版基础行（支持任意 256 倍率高清自适应）。
 */
final class ClassicBossBarUpgrade {

    private static final String ICONS = UpgradeWorkspace.VANILLA + "textures/gui/icons.png";
    private static final String BARS = UpgradeWorkspace.VANILLA + "textures/gui/bars.png";

    private ClassicBossBarUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        if (!files.contains(ICONS) || files.contains(BARS)) {
            return;
        }
        BufferedImage icons;
        try {
            icons = UpgradePng.scaledSheet(workspace.path(ICONS), 256, 256);
        } catch (IOException failure) {
            workspace.warnFormat(2, ICONS, "无法按 256 栅格读取 icons.png 提取 Boss 血条：" + failure.getMessage());
            return;
        }
        int s = icons.getWidth() / 256;
        int barW = 182 * s;
        int barH = 5 * s;
        BufferedImage emptyBar = icons.getSubimage(0, 74 * s, barW, barH);
        BufferedImage fillBar = icons.getSubimage(0, 79 * s, barW, barH);

        BufferedImage bars = new BufferedImage(256 * s, 256 * s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bars.createGraphics();
        try {
            // 1.9 BossEvent.Color 共 7 种配色（0: PINK ... 6: WHITE），末影龙与凋灵默认使用第 0 行或第 5 行。
            // 将旧包的自定义底框与满血填充条平铺至 7 个基础颜色行（行高 10s，前 5s 底框，后 5s 填充）。
            for (int color = 0; color < 7; color++) {
                g.drawImage(emptyBar, 0, color * 10 * s, null);
                g.drawImage(fillBar, 0, (color * 10 + 5) * s, null);
            }
        } finally {
            g.dispose();
        }
        UpgradePng.writeNew(workspace.path(BARS), bars);
    }
}
