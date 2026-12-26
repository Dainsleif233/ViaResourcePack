package top.syshub.viarp.convert.classic;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 16 与 18 共用；拆原版已知坐标的独立 UI 精灵，全部官方产出落位后由调用方删除旧大图。 */
public final class GuiAtlasUpgrade {

    private static final String GUI = UpgradeWorkspace.VANILLA + "textures/gui/";

    private GuiAtlasUpgrade() {
    }

    /** 返回本次已保证全部产出精灵存在的源大图路径；调用方据此删除 1.20.2 起不再读取的旧图。 */
    public static Set<String> apply(UpgradeWorkspace workspace) throws IOException {
        Set<String> ensured = new HashSet<String>();
        Set<String> occupied = workspace.foldedFiles();
        // 旧 1.20.1 Gui / AbstractWidget UV；23w31a 同名 sprite，按钮有原版 nine_slice。
        if (writeSprites(workspace, occupied, GUI + "widgets.png", GUI + "sprites/", 256, Arrays.asList(
                new Sprite("hud/hotbar", 0, 0, 182, 22),
                new Sprite("hud/hotbar_selection", 0, 22, 24, 23),
                new Sprite("hud/hotbar_offhand_left", 24, 22, 29, 24),
                new Sprite("hud/hotbar_offhand_right", 53, 22, 29, 24),
                new Sprite("widget/button_disabled", 0, 46, 200, 20, 1),
                new Sprite("widget/button", 0, 66, 200, 20, 3),
                new Sprite("widget/button_highlighted", 0, 86, 200, 20, 3),
                new Sprite("icon/draft_report", 182, 24, 15, 15)))) {
            ensured.add(GUI + "widgets.png");
        }
        if (writeSprites(workspace, occupied, GUI + "icons.png", GUI + "sprites/", 256, hudSprites())) {
            ensured.add(GUI + "icons.png");
        }
        ensured.addAll(ClassicGuiSheets.apply(workspace));
        return ensured;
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
                new Sprite("hud/heart/vehicle_half", 97, 9, 9, 9),
                new Sprite("icon/ping_unknown", 0, 216, 10, 8),
                new Sprite("icon/ping_5", 0, 176, 10, 8),
                new Sprite("icon/ping_4", 0, 184, 10, 8),
                new Sprite("icon/ping_3", 0, 192, 10, 8),
                new Sprite("icon/ping_2", 0, 200, 10, 8),
                new Sprite("icon/ping_1", 0, 208, 10, 8),
                new Sprite("server_list/incompatible", 0, 216, 10, 8),
                new Sprite("server_list/unreachable", 0, 216, 10, 8),
                new Sprite("server_list/ping_5", 0, 176, 10, 8),
                new Sprite("server_list/ping_4", 0, 184, 10, 8),
                new Sprite("server_list/ping_3", 0, 192, 10, 8),
                new Sprite("server_list/ping_2", 0, 200, 10, 8),
                new Sprite("server_list/ping_1", 0, 208, 10, 8),
                new Sprite("server_list/pinging_1", 10, 176, 10, 8),
                new Sprite("server_list/pinging_2", 10, 184, 10, 8),
                new Sprite("server_list/pinging_3", 10, 192, 10, 8),
                new Sprite("server_list/pinging_4", 10, 200, 10, 8),
                new Sprite("server_list/pinging_5", 10, 208, 10, 8)));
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
                // 普通毒/凋零心形有独立闪烁列；吸收/冻结没有，官方 Slicer 就从同源区域切出
                // 与非闪烁逐像素相同的变体——照搬官方切法，不引入新像素。
                if (i < 3) {
                    sprites.add(new Sprite(name + "full_blinking", x + 18, y, 9, 9));
                    sprites.add(new Sprite(name + "half_blinking", x + 27, y, 9, 9));
                } else {
                    sprites.add(new Sprite(name + "full_blinking", x, y, 9, 9));
                    sprites.add(new Sprite(name + "half_blinking", x + 9, y, 9, 9));
                }
            }
        }
        return sprites;
    }

    /** true = 该源图的全部产出精灵已保证存在（源缺失或早已切齐也算），调用方可以删除源图。 */
    public static boolean writeSprites(UpgradeWorkspace workspace, Set<String> occupied, String source,
                                     String directory, int edge, List<Sprite> sprites) throws IOException {
        return writeSprites(workspace, occupied, source, directory, edge, sprites, false);
    }

    /**
     * splitDespiteSidecar = true 时忽略源图边车照常切图，由调用方在切图后处置该文件。
     *
     * <p>产出的精灵按图集精灵读取，而图集精灵不消费边车里的 {@code animation} 与 {@code blur}/{@code clamp}：
     * 1.20.3 的 SpriteContents 完全不引用 TextureMetadataSection，26.4.1 也只取 {@code mipmap_strategy} 与
     * {@code alpha_cutoff_bias}。也就是说这些字段本来就没法下发到独立精灵，为此拒绝整张切图只会让作者的
     * 自定义图标全部回退原版。普通贴图（如 24w11a 的 map_icons.png，走 RenderType.text → SimpleTexture）
     * 也只认 texture 段，animation 一直是死字段。
     */
    public static boolean writeSprites(UpgradeWorkspace workspace, Set<String> occupied, String source,
                                     String directory, int edge, List<Sprite> sprites,
                                     boolean splitDespiteSidecar) throws IOException {
        if (!workspace.hasFile(source)) {
            return true;
        }
        List<Sprite> missing = new ArrayList<Sprite>();
        for (Sprite sprite : sprites) {
            String target = directory + sprite.name + ".png";
            if (!workspace.isPresent(occupied, target) && !workspace.isPresent(occupied, target + ".mcmeta")) {
                missing.add(sprite);
            }
        }
        if (missing.isEmpty()) {
            return true;
        }
        if (!splitDespiteSidecar && occupied.contains(UpgradeWorkspace.fold(source + ".mcmeta"))) {
            workspace.warn("Atlas split [" + source + "] has a .mcmeta sidecar (animation or clamp/blur) that cannot be mapped"
                    + " losslessly onto individual sprites; no sprites were generated and the legacy sheet is no longer read by"
                    + " the target version, so the atlas stays inactive until it is split by hand");
            return false;
        }
        BufferedImage sheet;
        try {
            sheet = UpgradePng.scaledSheet(workspace.path(source), edge, edge);
        } catch (IOException ex) {
            workspace.warn("Atlas split: cannot split legacy PNG (" + ex.getMessage() + "); the legacy sheet is no longer read"
                    + " by the target version, so its sprites stay inactive until the sheet is split by hand: " + source);
            return false;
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
        return true;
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
