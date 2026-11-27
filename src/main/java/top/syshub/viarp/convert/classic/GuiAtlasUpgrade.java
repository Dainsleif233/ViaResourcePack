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

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** 16 与 18 共用；仅拆原版已知坐标的独立 UI 精灵，旧图保留。 */
public final class GuiAtlasUpgrade {

    private static final String GUI = UpgradeWorkspace.VANILLA + "textures/gui/";

    private GuiAtlasUpgrade() {
    }

    public static void apply(UpgradeWorkspace workspace) throws IOException {
        Set<String> occupied = workspace.foldedFiles();
        // 旧 1.20.1 Gui / AbstractWidget UV；23w31a 同名 sprite，按钮有原版 nine_slice。
        writeSprites(workspace, occupied, GUI + "widgets.png", GUI + "sprites/", 256, Arrays.asList(
                new Sprite("hud/hotbar", 0, 0, 182, 22),
                new Sprite("hud/hotbar_selection", 0, 22, 24, 23),
                new Sprite("hud/hotbar_offhand_left", 24, 22, 29, 24),
                new Sprite("hud/hotbar_offhand_right", 53, 22, 29, 24),
                new Sprite("widget/button_disabled", 0, 46, 200, 20, 1),
                new Sprite("widget/button", 0, 66, 200, 20, 3),
                new Sprite("widget/button_highlighted", 0, 86, 200, 20, 3)));
        writeSprites(workspace, occupied, GUI + "icons.png", GUI + "sprites/", 256, hudSprites());
        ClassicGuiSheets.apply(workspace);
    }

    private static List<Sprite> hudSprites() {
        List<Sprite> sprites = new ArrayList<Sprite>(Arrays.asList(
                new Sprite("hud/crosshair", 0, 0, 15, 15),
                new Sprite("hud/crosshair_attack_indicator_full", 68, 94, 16, 16),
                new Sprite("hud/crosshair_attack_indicator_background", 36, 94, 16, 4),
                new Sprite("hud/crosshair_attack_indicator_progress", 52, 94, 16, 4),
                new Sprite("hud/hotbar_attack_indicator_background", 0, 94, 18, 18),
                new Sprite("hud/hotbar_attack_indicator_progress", 18, 94, 18, 18),
                new Sprite("hud/jump_bar_background", 0, 84, 182, 5),
                new Sprite("hud/jump_bar_cooldown", 0, 74, 182, 5),
                new Sprite("hud/jump_bar_progress", 0, 89, 182, 5),
                new Sprite("hud/experience_bar_background", 0, 64, 182, 5),
                new Sprite("hud/experience_bar_progress", 0, 69, 182, 5),
                new Sprite("hud/armor_empty", 16, 9, 9, 9),
                new Sprite("hud/armor_half", 25, 9, 9, 9),
                new Sprite("hud/armor_full", 34, 9, 9, 9),
                new Sprite("hud/air", 16, 18, 9, 9),
                new Sprite("hud/air_bursting", 25, 18, 9, 9),
                new Sprite("hud/food_empty", 16, 27, 9, 9),
                new Sprite("hud/food_full", 52, 27, 9, 9),
                new Sprite("hud/food_half", 61, 27, 9, 9),
                new Sprite("hud/food_empty_hunger", 133, 27, 9, 9),
                new Sprite("hud/food_full_hunger", 88, 27, 9, 9),
                new Sprite("hud/food_half_hunger", 97, 27, 9, 9),
                new Sprite("hud/heart/vehicle_container", 52, 9, 9, 9),
                new Sprite("hud/heart/vehicle_full", 88, 9, 9, 9),
                new Sprite("hud/heart/vehicle_half", 97, 9, 9, 9)));
        // 1.20.1 Gui.HeartType 的列索引；hardcore 是同图集的第二行（y=45）。
        String prefix = "hud/heart/";
        sprites.add(new Sprite(prefix + "container", 16, 0, 9, 9));
        sprites.add(new Sprite(prefix + "container_blinking", 25, 0, 9, 9));
        sprites.add(new Sprite(prefix + "container_hardcore", 16, 45, 9, 9));
        sprites.add(new Sprite(prefix + "container_hardcore_blinking", 25, 45, 9, 9));
        String[] types = { "", "poisoned_", "withered_", "absorbing_", "frozen_" };
        int[] columns = { 52, 88, 124, 160, 178 };
        for (int i = 0; i < types.length; i++) {
            for (int mode = 0; mode < 2; mode++) {
                String name = prefix + types[i] + (mode == 1 ? "hardcore_" : "");
                int y = mode == 1 ? 45 : 0;
                int x = columns[i];
                sprites.add(new Sprite(name + "full", x, y, 9, 9));
                sprites.add(new Sprite(name + "half", x + 9, y, 9, 9));
                // 旧吸收/冻结心形从不使用独立的闪烁列，不能伪造新变体。
                if (i < 3) {
                    sprites.add(new Sprite(name + "full_blinking", x + 18, y, 9, 9));
                    sprites.add(new Sprite(name + "half_blinking", x + 27, y, 9, 9));
                }
            }
        }
        return sprites;
    }

    public static void writeSprites(UpgradeWorkspace workspace, Set<String> occupied, String source,
                                     String directory, int edge, List<Sprite> sprites) throws IOException {
        if (!workspace.hasFile(source)) {
            return;
        }
        List<Sprite> missing = new ArrayList<Sprite>();
        for (Sprite sprite : sprites) {
            String target = directory + sprite.name + ".png";
            if (!workspace.isPresent(occupied, target) && !workspace.isPresent(occupied, target + ".mcmeta")) {
                missing.add(sprite);
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        if (occupied.contains(UpgradeWorkspace.fold(source + ".mcmeta"))) {
            workspace.warn("分图：" + source + " 有元数据，无法无损映射到单个精灵；保留旧 PNG 与侧车");
            return;
        }
        BufferedImage sheet;
        try {
            sheet = UpgradePng.scaledSheet(workspace.path(source), edge, edge);
        } catch (IOException ex) {
            workspace.warn("分图：无法拆分旧 PNG，保留旧图：" + source + "（" + ex.getMessage() + "）");
            return;
        }
        try {
            int scale = sheet.getWidth() / edge;
            for (Sprite sprite : missing) {
                String target = directory + sprite.name + ".png";
                UpgradePng.writeNew(workspace.path(target), sheet.getSubimage(sprite.x * scale, sprite.y * scale,
                        sprite.width * scale, sprite.height * scale));
                occupied.add(UpgradeWorkspace.fold(target));
                if (sprite.border > 0) {
                    workspace.writeText(target + ".mcmeta", "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\","
                            + "\"width\":" + sprite.width + ",\"height\":" + sprite.height
                            + ",\"border\":" + sprite.border + "}}}\n");
                    occupied.add(UpgradeWorkspace.fold(target + ".mcmeta"));
                }
            }
        } finally {
            sheet.flush();
        }
    }

    public static final class Sprite {
        final String name;
        final int x;
        final int y;
        final int width;
        final int height;
        final int border;

        public Sprite(String name, int x, int y, int width, int height) {
            this(name, x, y, width, height, 0);
        }

        public Sprite(String name, int x, int y, int width, int height, int border) {
            this.name = name;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.border = border;
        }
    }
}
