package top.syshub.viarp.convert.classic;

import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 格式 16：补拆原版 1.20.1→23w31a 已核实的槽位；不处理 widgets.png / icons.png。 */
final class ClassicGuiSheets {

    private static final String GUI = "assets/minecraft/textures/gui/";
    private static final String SPRITES = GUI + "sprites/";
    private static final String[] SHEETS = {
            "bars", "advancements/widgets", "advancements/tabs",
            "container/beacon", "container/creative_inventory/tabs", "container/horse",
            "container/furnace", "container/blast_furnace", "container/smoker",
            "container/brewing_stand", "container/anvil", "container/grindstone",
            "container/smithing", "container/cartography_table", "container/stonecutter",
            "container/loom", "container/enchanting_table", "container/inventory",
            "container/villager2", "container/villager", "container/bundle",
            "container/gamemode_switcher", "container/stats_icons"
    };

    private ClassicGuiSheets() {
    }

    /** 返回本次已保证全部产出精灵存在的源大图路径，调用方据此删除零引用旧图。 */
    static List<String> apply(UpgradeWorkspace workspace) throws IOException {
        List<String> ensured = new ArrayList<String>();
        Set<String> occupied = null;
        List<String> files = null;
        for (String sheet : SHEETS) {
            String source = GUI + sheet + ".png";
            if (!workspace.hasFile(source)) {
                continue;
            }
            if (files == null) {
                files = workspace.files();
                occupied = new HashSet<String>();
                for (String file : files) {
                    occupied.add(UpgradeWorkspace.fold(file));
                }
            }
            // Windows 也只读取实际路径为原版 ID 的输入，不把大写别名视为原版路径。
            if (files.contains(source) && writeMissingSprites(workspace, occupied, source, sheet, sprites(sheet))) {
                ensured.add(source);
            }
        }
        return ensured;
    }

    private static int baseWidth(String sheet) {
        if ("container/villager".equals(sheet) || "container/villager2".equals(sheet)) {
            return 512;
        }
        if ("container/bundle".equals(sheet) || "container/gamemode_switcher".equals(sheet)
                || "container/stats_icons".equals(sheet)) {
            return 128;
        }
        return 256;
    }

    private static int baseHeight(String sheet) {
        if ("container/bundle".equals(sheet) || "container/gamemode_switcher".equals(sheet)
                || "container/stats_icons".equals(sheet)) {
            return 128;
        }
        return 256;
    }

    /** true = 该源图的全部产出精灵已保证存在（源缺失或早已切齐也算），调用方可以删除源图。 */
    private static boolean writeMissingSprites(UpgradeWorkspace workspace, Set<String> occupied, String source,
                                            String sheet, List<Sprite> sprites) throws IOException {
        List<Sprite> missing = new ArrayList<Sprite>();
        boolean blocked = false;
        for (Sprite sprite : sprites) {
            String target = SPRITES + sprite.id + ".png";
            if (workspace.isPresent(occupied, target) || workspace.isPresent(occupied, target + ".mcmeta")) {
                continue;
            }
            if (workspace.hasBlockedParent(occupied, target)) {
                workspace.warn("Format 16 [" + source + "] target directory occupied by a file; retaining legacy image");
                blocked = true;
            } else {
                missing.add(sprite);
            }
        }
        // 有精灵无法落位时仍写出其余缺失项，但源图必须保留（产出不完整）。
        if (missing.isEmpty()) {
            return !blocked;
        }
        if (workspace.isPresent(occupied, source + ".mcmeta")) {
            workspace.warn("Format 16 [" + source + "] cannot safely allocate legacy sidecar to individual sprites; retaining legacy PNG and sidecar");
            return false;
        }
        int baseWidth = baseWidth(sheet);
        int baseHeight = baseHeight(sheet);
        BufferedImage sheetImg;
        try {
            sheetImg = UpgradePng.scaledSheet(workspace.path(source), baseWidth, baseHeight);
        } catch (IOException ex) {
            workspace.warn("Format 16 [" + source + "] cannot split legacy PNG; retaining legacy image (" + ex.getMessage() + ")");
            return false;
        }
        try {
            int scale = sheetImg.getWidth() / baseWidth;
            for (Sprite sprite : missing) {
                String target = SPRITES + sprite.id + ".png";
                BufferedImage cut = sheetImg.getSubimage(sprite.x * scale, sprite.y * scale,
                        sprite.width * scale, sprite.height * scale);
                UpgradePng.writeNew(workspace.path(target), cut);
                occupied.add(UpgradeWorkspace.fold(target));
                if (sprite.border != 0) {
                    // 九宫格是逻辑尺寸，不乘高清纹理的像素倍率。
                    String metadata = "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":" + sprite.width
                            + ",\"height\":" + sprite.height + ",\"border\":" + sprite.border + "}}}\n";
                    workspace.writeNewText(target + ".mcmeta", metadata);
                    occupied.add(UpgradeWorkspace.fold(target + ".mcmeta"));
                }
            }
        } finally {
            sheetImg.flush();
        }
        return !blocked;
    }

    // 原版 PNG 与旧渲染调用对照见 docs/research/classic-gui-sheets.md。
    private static List<Sprite> sprites(String sheet) {
        List<Sprite> sprites = new ArrayList<Sprite>();
        switch (sheet) {
            case "bars":
                addBossBars(sprites, 0, "pink", "blue", "red", "green", "yellow", "purple", "white");
                addBossBars(sprites, 80, "notched_6", "notched_10", "notched_12", "notched_20");
                break;
            case "advancements/widgets":
                addAdvancementWidgets(sprites);
                break;
            case "advancements/tabs":
                addAdvancementTabs(sprites, "above", 0, 0, 28, 32, "left", "middle", "right");
                addAdvancementTabs(sprites, "below", 84, 0, 28, 32, "left", "middle", "right");
                addAdvancementTabs(sprites, "left", 0, 64, 32, 28, "top", "middle", "bottom");
                addAdvancementTabs(sprites, "right", 96, 64, 32, 28, "top", "middle", "bottom");
                break;
            case "container/beacon":
                sprites.add(new Sprite("container/beacon/button", 0, 219, 22, 22));
                sprites.add(new Sprite("container/beacon/button_selected", 22, 219, 22, 22));
                sprites.add(new Sprite("container/beacon/button_disabled", 44, 219, 22, 22));
                sprites.add(new Sprite("container/beacon/button_highlighted", 66, 219, 22, 22));
                sprites.add(new Sprite("container/beacon/confirm", 90, 220, 18, 18));
                sprites.add(new Sprite("container/beacon/cancel", 112, 220, 18, 18));
                break;
            case "container/creative_inventory/tabs":
                addCreativeTabs(sprites);
                break;
            case "container/horse":
                sprites.add(new Sprite("container/horse/chest_slots", 0, 166, 90, 54));
                sprites.add(new Sprite("container/horse/armor_slot", 0, 220, 18, 18));
                sprites.add(new Sprite("container/horse/saddle_slot", 18, 220, 18, 18));
                sprites.add(new Sprite("container/horse/llama_armor_slot", 36, 220, 18, 18));
                break;
            case "container/furnace":
                sprites.add(new Sprite("container/furnace/lit_progress", 176, 0, 14, 14));
                sprites.add(new Sprite("container/furnace/burn_progress", 176, 14, 24, 16));
                break;
            case "container/blast_furnace":
                sprites.add(new Sprite("container/blast_furnace/lit_progress", 176, 0, 14, 14));
                sprites.add(new Sprite("container/blast_furnace/burn_progress", 176, 14, 24, 16));
                break;
            case "container/smoker":
                sprites.add(new Sprite("container/smoker/lit_progress", 176, 0, 14, 14));
                sprites.add(new Sprite("container/smoker/burn_progress", 176, 14, 24, 16));
                break;
            case "container/brewing_stand":
                sprites.add(new Sprite("container/brewing_stand/fuel_length", 176, 29, 18, 4));
                sprites.add(new Sprite("container/brewing_stand/brew_progress", 176, 0, 9, 28));
                sprites.add(new Sprite("container/brewing_stand/bubbles", 185, 0, 12, 29));
                break;
            case "container/anvil":
                sprites.add(new Sprite("container/anvil/text_field", 0, 166, 110, 16));
                sprites.add(new Sprite("container/anvil/text_field_disabled", 0, 182, 110, 16));
                sprites.add(new Sprite("container/anvil/error", 176, 0, 28, 21));
                break;
            case "container/grindstone":
                sprites.add(new Sprite("container/grindstone/error", 176, 0, 28, 21));
                break;
            case "container/smithing":
                sprites.add(new Sprite("container/smithing/error", 176, 0, 28, 21));
                break;
            case "container/cartography_table":
                sprites.add(new Sprite("container/cartography_table/error", 226, 132, 28, 21));
                sprites.add(new Sprite("container/cartography_table/scaled_map", 176, 66, 66, 66));
                sprites.add(new Sprite("container/cartography_table/duplicated_map", 176, 132, 50, 66));
                sprites.add(new Sprite("container/cartography_table/map", 176, 0, 66, 66));
                sprites.add(new Sprite("container/cartography_table/locked", 52, 214, 10, 14));
                break;
            case "container/stonecutter":
                sprites.add(new Sprite("container/stonecutter/scroller", 176, 0, 12, 15));
                sprites.add(new Sprite("container/stonecutter/scroller_disabled", 188, 0, 12, 15));
                sprites.add(new Sprite("container/stonecutter/recipe", 0, 166, 16, 18));
                sprites.add(new Sprite("container/stonecutter/recipe_selected", 0, 184, 16, 18));
                sprites.add(new Sprite("container/stonecutter/recipe_highlighted", 0, 202, 16, 18));
                break;
            case "container/loom":
                sprites.add(new Sprite("container/loom/banner_slot", 176, 0, 16, 16));
                sprites.add(new Sprite("container/loom/dye_slot", 192, 0, 16, 16));
                sprites.add(new Sprite("container/loom/pattern_slot", 208, 0, 16, 16));
                sprites.add(new Sprite("container/loom/scroller", 232, 0, 12, 15));
                sprites.add(new Sprite("container/loom/scroller_disabled", 244, 0, 12, 15));
                sprites.add(new Sprite("container/loom/pattern", 0, 166, 14, 14));
                sprites.add(new Sprite("container/loom/pattern_selected", 0, 180, 14, 14));
                sprites.add(new Sprite("container/loom/pattern_highlighted", 0, 194, 14, 14));
                sprites.add(new Sprite("container/loom/error", 176, 17, 17, 16));
                break;
            case "container/enchanting_table":
                sprites.add(new Sprite("container/enchanting_table/enchantment_slot", 0, 166, 108, 19));
                sprites.add(new Sprite("container/enchanting_table/enchantment_slot_disabled", 0, 185, 108, 19));
                sprites.add(new Sprite("container/enchanting_table/enchantment_slot_highlighted", 0, 204, 108, 19));
                sprites.add(new Sprite("container/enchanting_table/level_1", 0, 223, 16, 16));
                sprites.add(new Sprite("container/enchanting_table/level_2", 16, 223, 16, 16));
                sprites.add(new Sprite("container/enchanting_table/level_3", 32, 223, 16, 16));
                sprites.add(new Sprite("container/enchanting_table/level_1_disabled", 0, 239, 16, 16));
                sprites.add(new Sprite("container/enchanting_table/level_2_disabled", 16, 239, 16, 16));
                sprites.add(new Sprite("container/enchanting_table/level_3_disabled", 32, 239, 16, 16));
                break;
            case "container/inventory":
                sprites.add(new Sprite("hud/effect_background", 141, 166, 24, 24));
                sprites.add(new Sprite("hud/effect_background_ambient", 165, 166, 24, 24));
                sprites.add(new Sprite("container/inventory/effect_background_large", 0, 166, 120, 32));
                sprites.add(new Sprite("container/inventory/effect_background_small", 0, 198, 32, 32));
                break;
            case "container/villager":
            case "container/villager2":
                addVillagerSprites(sprites);
                break;
            case "container/bundle":
                sprites.add(new Sprite("container/bundle/blocked_slot", 0, 40, 18, 20));
                sprites.add(new Sprite("container/bundle/slot", 0, 0, 18, 20));
                break;
            case "container/gamemode_switcher":
                sprites.add(new Sprite("gamemode_switcher/slot", 0, 75, 26, 26));
                sprites.add(new Sprite("gamemode_switcher/selection", 26, 75, 26, 26));
                break;
            case "container/stats_icons":
                sprites.add(new Sprite("container/slot", 0, 0, 18, 18));
                sprites.add(new Sprite("statistics/block_mined", 54, 18, 18, 18));
                sprites.add(new Sprite("statistics/item_broken", 72, 18, 18, 18));
                sprites.add(new Sprite("statistics/item_crafted", 18, 18, 18, 18));
                sprites.add(new Sprite("statistics/item_used", 36, 18, 18, 18));
                sprites.add(new Sprite("statistics/item_picked_up", 90, 18, 18, 18));
                sprites.add(new Sprite("statistics/item_dropped", 108, 18, 18, 18));
                sprites.add(new Sprite("statistics/header", 0, 18, 18, 18));
                sprites.add(new Sprite("statistics/sort_up", 36, 0, 18, 18));
                sprites.add(new Sprite("statistics/sort_down", 18, 0, 18, 18));
                break;
            default:
                throw new AssertionError(sheet);
        }
        return sprites;
    }

    private static void addBossBars(List<Sprite> sprites, int start, String... names) {
        for (int i = 0; i < names.length; i++) {
            String id = "boss_bar/" + names[i];
            int y = start + i * 10;
            sprites.add(new Sprite(id + "_background", 0, y, 182, 5));
            sprites.add(new Sprite(id + "_progress", 0, y + 5, 182, 5));
        }
    }

    private static void addAdvancementWidgets(List<Sprite> sprites) {
        String[] frames = { "task", "challenge", "goal" };
        String[] states = { "obtained", "unobtained" };
        for (int i = 0; i < states.length; i++) {
            sprites.add(new Sprite("advancements/box_" + states[i], 0, i * 26, 200, 26));
            for (int j = 0; j < frames.length; j++) {
                sprites.add(new Sprite("advancements/" + frames[j] + "_frame_" + states[i],
                        j * 26, 128 + i * 26, 26, 26));
            }
        }
        sprites.add(new Sprite("advancements/title_box", 0, 52, 200, 26, 10));
    }

    private static void addAdvancementTabs(List<Sprite> sprites, String kind, int x, int y, int width, int height,
                                           String... positions) {
        for (int i = 0; i < positions.length; i++) {
            String id = "advancements/tab_" + kind + "_" + positions[i];
            sprites.add(new Sprite(id, x + i * width, y, width, height));
            sprites.add(new Sprite(id + "_selected", x + i * width, y + height, width, height));
        }
    }

    private static void addCreativeTabs(List<Sprite> sprites) {
        String prefix = "container/creative_inventory/";
        String[] rows = { "top_unselected", "top_selected", "bottom_unselected", "bottom_selected" };
        for (int i = 0; i < rows.length; i++) {
            for (int column = 0; column < 7; column++) {
                sprites.add(new Sprite(prefix + "tab_" + rows[i] + "_" + (column + 1),
                        column * 26, i * 32, 26, 32));
            }
        }
        sprites.add(new Sprite(prefix + "scroller", 232, 0, 12, 15));
        sprites.add(new Sprite(prefix + "scroller_disabled", 244, 0, 12, 15));
    }

    private static void addVillagerSprites(List<Sprite> sprites) {
        sprites.add(new Sprite("container/villager/out_of_stock", 311, 0, 28, 21));
        sprites.add(new Sprite("container/villager/experience_bar_background", 0, 186, 102, 5));
        sprites.add(new Sprite("container/villager/experience_bar_current", 0, 191, 102, 5));
        sprites.add(new Sprite("container/villager/experience_bar_result", 0, 181, 102, 5));
        sprites.add(new Sprite("container/villager/scroller", 0, 199, 6, 27));
        sprites.add(new Sprite("container/villager/scroller_disabled", 6, 199, 6, 27));
        sprites.add(new Sprite("container/villager/trade_arrow_out_of_stock", 25, 171, 10, 9));
        sprites.add(new Sprite("container/villager/trade_arrow", 15, 171, 10, 9));
        sprites.add(new Sprite("container/villager/discount_strikethrough", 0, 176, 9, 2));
    }

    private static final class Sprite {
        final String id;
        final int x;
        final int y;
        final int width;
        final int height;
        final int border;

        Sprite(String id, int x, int y, int width, int height) {
            this(id, x, y, width, height, 0);
        }

        Sprite(String id, int x, int y, int width, int height, int border) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.border = border;
        }
    }
}
