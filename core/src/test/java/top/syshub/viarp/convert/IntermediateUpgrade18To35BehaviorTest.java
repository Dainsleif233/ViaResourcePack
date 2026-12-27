package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 18–35 中语言、模型、地图、音效与贴图的迁移行为。
 * 每个场景都从公开的 ResourcePackUpgrader 入口升级真实资源包，只检查落盘产物。
 */
class IntermediateUpgrade18To35BehaviorTest extends PackUpgradeFixture {

    private static final String VANILLA = "assets/minecraft/";
    private static final String CUSTOM = "assets/custom_pack/";
    private static final String TEX = VANILLA + "textures/";
    private static final String LANG = VANILLA + "lang/";

    @Test
    void format18RewritesOptionLanguageKeysAroundExistingModernKeysAndDerivesLanguageTitle() throws IOException {
        writePack(17);
        writeText(LANG + "en_us.json", "{"
                + "\"options.accessibility.title\":\"Old Accessibility\","
                + "\"options.accessibility\":\"Modern Accessibility\","
                + "\"options.chat.title\":\"Chat Settings...\","
                + "\"options.language\":\"Language...\","
                + "\"menu.quit\":\"Quit Game\"}");

        upgrade(18);

        Map<String, Object> lang = readJson(LANG + "en_us.json");
        assertThat(lang)
                .containsEntry("options.accessibility", "Modern Accessibility")
                .containsEntry("options.chat", "Chat Settings...")
                .containsEntry("options.language", "Language...")
                .containsEntry("options.language.title", "Language...")
                .containsEntry("menu.quit", "Quit Game")
                .doesNotContainKeys("options.accessibility.title", "options.chat.title");
        assertUpgradedFormat(18, 0);
    }

    @Test
    void format18MigratesOptionLanguageKeysInCustomNamespaceLanguageFiles() throws IOException {
        writePack(15);
        writeText("assets/custom_mod/lang/zh_cn.json",
                "{\"options.chat.title\":\"自定义聊天设置\",\"custom.feature\":\"开关\"}");

        upgrade(18);

        Map<String, Object> lang = readJson("assets/custom_mod/lang/zh_cn.json");
        assertThat(lang)
                .containsEntry("options.chat", "自定义聊天设置")
                .containsEntry("custom.feature", "开关")
                .doesNotContainKey("options.chat.title");
        assertUpgradedFormat(18, 0);
    }

    @Test
    void format20RemovesVanillaBatTextureAndCaseVariantSidecar() throws IOException {
        writePack(19);
        writeBytes(TEX + "entity/Bat.png", new byte[]{1, 2, 3});
        writeBytes(TEX + "entity/bat.png.mcmeta", new byte[]{4, 5});
        writeBytes(TEX + "entity/cat.png", new byte[]{6});

        List<String> warnings = upgrade(20);

        assertThat(exists(TEX + "entity/Bat.png")).isFalse();
        assertThat(exists(TEX + "entity/bat.png.mcmeta")).isFalse();
        assertThat(readBytes(TEX + "entity/cat.png")).containsExactly(6);
        assertThat(warnings).isNotEmpty();
        assertUpgradedFormat(20, 0);
    }

    @Test
    void format20LeavesCustomNamespaceBatUntouchedAndRemovesOrphanVanillaSidecar() throws IOException {
        writePack(19);
        writeText(TEX + "entity/bat.png.mcmeta", "{}");
        byte[] customSprite = {1, 2, 3};
        writeBytes(CUSTOM + "textures/entity/bat.png", customSprite);
        writeText(CUSTOM + "textures/entity/bat.png.mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(20);

        assertThat(exists(TEX + "entity/bat.png.mcmeta")).isFalse();
        assertThat(readBytes(CUSTOM + "textures/entity/bat.png")).containsExactly(customSprite);
        assertThat(readText(CUSTOM + "textures/entity/bat.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":true}}");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format21DerivesAccessibilityOnboardingKeyAndKeepsExistingModernKey() throws IOException {
        writePack(20);
        String oldKey = "options.accessibility";
        String newKey = "accessibility.onboarding.accessibility.button";
        writeText(LANG + "en_us.json", "{\"" + oldKey + "\":\"无障碍设置…\",\"menu.quit\":\"退出游戏\"}");
        writeText(LANG + "zh_cn.json", "{\"" + oldKey + "\":\"旧值\",\"" + newKey + "\":\"新值\"}");

        upgrade(21);

        assertThat(readJson(LANG + "en_us.json"))
                .containsEntry(oldKey, "无障碍设置…")
                .containsEntry(newKey, "无障碍设置…")
                .containsEntry("menu.quit", "退出游戏");
        assertThat(readJson(LANG + "zh_cn.json"))
                .containsEntry(oldKey, "旧值")
                .containsEntry(newKey, "新值");
        assertUpgradedFormat(21, 0);
    }

    @Test
    void format21DerivesAccessibilityOnboardingKeyInCustomNamespaceLanguageFiles() throws IOException {
        writePack(20);
        String oldKey = "options.accessibility";
        String newKey = "accessibility.onboarding.accessibility.button";
        writeText(CUSTOM + "lang/en_us.json",
                "{\"" + oldKey + "\":\"Custom Accessibility\",\"custom.feature\":\"开关\"}");

        upgrade(21);

        assertThat(readJson(CUSTOM + "lang/en_us.json"))
                .containsEntry(oldKey, "Custom Accessibility")
                .containsEntry(newKey, "Custom Accessibility")
                .containsEntry("custom.feature", "开关");
    }

    @Test
    void format22RenamesGrassAssetsAndRewritesModelsBlockstatesAndLanguage() throws IOException {
        writePack(21);
        byte[] blockPng = {1, 2, 3, 4};
        byte[] itemPng = {5, 6};
        writeBytes(TEX + "block/grass.png", blockPng);
        writeText(TEX + "block/grass.png.mcmeta", "{\"texture\":{\"blur\":false}}");
        writeBytes(TEX + "item/grass.png", itemPng);
        writeText(VANILLA + "models/block/grass.json",
                "{\"parent\":\"minecraft:block/tinted_cross\",\"textures\":{\"cross\":\"minecraft:block/grass\"}}");
        writeText(VANILLA + "models/block/grass_patch.json", "{\"parent\":\"minecraft:block/grass\"}");
        writeText(VANILLA + "models/item/grass.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:block/grass\"}}");
        writeText(VANILLA + "blockstates/grass.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/grass\"}}}");
        writeText(LANG + "en_us.json",
                "{\"block.minecraft.grass\":\"嫩芽\",\"block.minecraft.grass_block\":\"草方块\"}");

        upgrade(22);

        assertThat(exists(TEX + "block/grass.png")).isFalse();
        assertThat(exists(TEX + "block/grass.png.mcmeta")).isFalse();
        assertThat(exists(TEX + "item/grass.png")).isFalse();
        assertThat(readBytes(TEX + "block/short_grass.png")).containsExactly(blockPng);
        assertThat(readText(TEX + "block/short_grass.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":false}}");
        assertThat(readBytes(TEX + "item/short_grass.png")).containsExactly(itemPng);

        assertThat(exists(VANILLA + "models/block/grass.json")).isFalse();
        Map<String, Object> blockModel = readJson(VANILLA + "models/block/short_grass.json");
        assertThat(blockModel).containsEntry("parent", "minecraft:block/tinted_cross");
        assertThat(JsonAccess.object(blockModel, "textures")).containsEntry("cross", "minecraft:block/short_grass");
        assertThat(readJson(VANILLA + "models/block/grass_patch.json"))
                .containsEntry("parent", "minecraft:block/short_grass");

        assertThat(exists(VANILLA + "models/item/grass.json")).isFalse();
        Map<String, Object> itemModel = readJson(VANILLA + "models/item/short_grass.json");
        assertThat(JsonAccess.object(itemModel, "textures")).containsEntry("layer0", "minecraft:block/short_grass");

        assertThat(exists(VANILLA + "blockstates/grass.json")).isFalse();
        Map<String, Object> state = readJson(VANILLA + "blockstates/short_grass.json");
        assertThat(JsonAccess.object(JsonAccess.object(state, "variants"), ""))
                .containsEntry("model", "minecraft:block/short_grass");

        assertThat(readJson(LANG + "en_us.json"))
                .containsEntry("block.minecraft.short_grass", "嫩芽")
                .containsEntry("block.minecraft.grass_block", "草方块")
                .doesNotContainKey("block.minecraft.grass");
        assertUpgradedFormat(22, 0);
    }

    @Test
    void format22KeepsAuthoredShortGrassTargetsAndDeletesObsoleteGrassFiles() throws IOException {
        writePack(21);
        byte[] modernPng = {3, 1, 4};
        writeBytes(TEX + "block/grass.png", new byte[]{1, 2, 3});
        writeText(TEX + "block/grass.png.mcmeta", "{\"texture\":{\"clamp\":true}}");
        writeText(VANILLA + "models/block/grass.json",
                "{\"textures\":{\"cross\":\"minecraft:block/grass\"}}");
        writeText(VANILLA + "blockstates/grass.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/grass\"}}}");
        writeBytes(TEX + "block/short_grass.png", modernPng);
        writeText(VANILLA + "models/block/short_grass.json",
                "{\"author\":\"keep\",\"textures\":{\"cross\":\"minecraft:block/short_grass\"}}");
        writeText(VANILLA + "blockstates/short_grass.json",
                "{\"author\":\"keep\",\"variants\":{\"\":{\"model\":\"minecraft:block/short_grass\"}}}");
        writeText(VANILLA + "models/block/custom_patch.json",
                "{\"textures\":{\"plant\":\"minecraft:block/grass\"}}");

        List<String> warnings = upgrade(22);

        assertThat(readBytes(TEX + "block/short_grass.png")).containsExactly(modernPng);
        assertThat(exists(TEX + "block/short_grass.png.mcmeta")).isFalse();
        assertThat(exists(TEX + "block/grass.png")).isFalse();
        assertThat(exists(TEX + "block/grass.png.mcmeta")).isFalse();
        assertThat(exists(VANILLA + "models/block/grass.json")).isFalse();
        assertThat(exists(VANILLA + "blockstates/grass.json")).isFalse();
        Map<String, Object> modernModel = readJson(VANILLA + "models/block/short_grass.json");
        assertThat(modernModel).containsEntry("author", "keep");
        assertThat(JsonAccess.object(modernModel, "textures"))
                .containsEntry("cross", "minecraft:block/short_grass");
        Map<String, Object> modernState = readJson(VANILLA + "blockstates/short_grass.json");
        assertThat(modernState).containsEntry("author", "keep");
        assertThat(JsonAccess.object(JsonAccess.object(modernState, "variants"), ""))
                .containsEntry("model", "minecraft:block/short_grass");
        assertThat(JsonAccess.object(readJson(VANILLA + "models/block/custom_patch.json"), "textures"))
                .containsEntry("plant", "minecraft:block/short_grass");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format22PreservesCustomNamespaceAssetsButRewritesVanillaReferencesAndKeepsCustomLanguageKey() throws IOException {
        writePack(21);
        byte[] customPng = {9, 9};
        writeBytes(CUSTOM + "textures/block/grass.png", customPng);
        writeText(CUSTOM + "models/block/grass.json",
                "{\"textures\":{\"x\":\"minecraft:block/grass\"}}");
        writeText(CUSTOM + "blockstates/grass.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/grass\"}}}");
        writeText(CUSTOM + "lang/en_us.json", "{\"block.minecraft.grass\":\"自定义草\"}");

        List<String> warnings = upgrade(22);

        assertThat(readBytes(CUSTOM + "textures/block/grass.png")).containsExactly(customPng);
        assertThat(exists(CUSTOM + "textures/block/short_grass.png")).isFalse();
        assertThat(exists(CUSTOM + "models/block/short_grass.json")).isFalse();
        assertThat(JsonAccess.object(readJson(CUSTOM + "models/block/grass.json"), "textures"))
                .containsEntry("x", "minecraft:block/short_grass");
        Map<String, Object> state = readJson(CUSTOM + "blockstates/grass.json");
        assertThat(JsonAccess.object(JsonAccess.object(state, "variants"), ""))
                .containsEntry("model", "minecraft:block/short_grass");
        assertThat(exists(CUSTOM + "blockstates/short_grass.json")).isFalse();
        assertThat(readJson(CUSTOM + "lang/en_us.json"))
                .containsEntry("block.minecraft.grass", "自定义草")
                .doesNotContainKey("block.minecraft.short_grass");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format24RenamesScuteTextureModelAndLanguageKey() throws IOException {
        writePack(22);
        byte[] scutePng = {5, 6, 7, 8};
        writeBytes(TEX + "item/scute.png", scutePng);
        writeText(TEX + "item/scute.png.mcmeta", "{\"texture\":{\"blur\":false}}");
        writeText(VANILLA + "models/item/scute.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/scute\"}}");
        writeText(VANILLA + "models/item/scute_trim.json",
                "{\"textures\":{\"layer0\":\"minecraft:item/scute\"}}");
        writeText(LANG + "zh_cn.json",
                "{\"item.minecraft.scute\":\"龟壳\",\"item.minecraft.emerald\":\"绿宝石\"}");

        upgrade(24);

        assertThat(exists(TEX + "item/scute.png")).isFalse();
        assertThat(exists(TEX + "item/scute.png.mcmeta")).isFalse();
        assertThat(readBytes(TEX + "item/turtle_scute.png")).containsExactly(scutePng);
        assertThat(readText(TEX + "item/turtle_scute.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":false}}");
        assertThat(exists(VANILLA + "models/item/scute.json")).isFalse();
        assertThat(JsonAccess.object(readJson(VANILLA + "models/item/turtle_scute.json"), "textures"))
                .containsEntry("layer0", "minecraft:item/turtle_scute");
        assertThat(JsonAccess.object(readJson(VANILLA + "models/item/scute_trim.json"), "textures"))
                .containsEntry("layer0", "minecraft:item/turtle_scute");
        assertThat(readJson(LANG + "zh_cn.json"))
                .containsEntry("item.minecraft.turtle_scute", "龟壳")
                .containsEntry("item.minecraft.emerald", "绿宝石")
                .doesNotContainKey("item.minecraft.scute");
        assertUpgradedFormat(24, 0);
    }

    @Test
    void format24KeepsAuthoredModernScuteAndLanguageWhenTargetsExist() throws IOException {
        writePack(22);
        writeBytes(TEX + "item/scute.png", new byte[]{5, 6, 7, 8});
        writeText(TEX + "item/scute.png.mcmeta", "{\"texture\":{\"blur\":false}}");
        writeText(VANILLA + "models/item/scute.json",
                "{\"textures\":{\"layer0\":\"minecraft:item/scute\"}}");
        byte[] modernPng = {3, 1, 4};
        writeBytes(TEX + "item/turtle_scute.png", modernPng);
        writeText(TEX + "item/turtle_scute.png.mcmeta", "{\"texture\":{\"clamp\":true}}");
        writeText(VANILLA + "models/item/turtle_scute.json",
                "{\"author\":\"keep\",\"textures\":{\"layer0\":\"minecraft:item/turtle_scute\"}}");
        writeText(LANG + "en_us.json",
                "{\"item.minecraft.scute\":\"stale\",\"item.minecraft.turtle_scute\":\"modern\","
                        + "\"item.minecraft.emerald\":\"emerald\"}");

        List<String> warnings = upgrade(24);

        assertThat(readBytes(TEX + "item/turtle_scute.png")).containsExactly(modernPng);
        assertThat(readText(TEX + "item/turtle_scute.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"clamp\":true}}");
        assertThat(exists(TEX + "item/scute.png")).isFalse();
        assertThat(exists(TEX + "item/scute.png.mcmeta")).isFalse();
        assertThat(exists(VANILLA + "models/item/scute.json")).isFalse();
        assertThat(readJson(VANILLA + "models/item/turtle_scute.json")).containsEntry("author", "keep");
        assertThat(readJson(LANG + "en_us.json"))
                .containsEntry("item.minecraft.turtle_scute", "modern")
                .containsEntry("item.minecraft.emerald", "emerald")
                .doesNotContainKey("item.minecraft.scute");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format24LeavesCustomNamespaceScuteAssetsAndLanguageKeyAlone() throws IOException {
        writePack(22);
        byte[] customPng = {2, 4, 6};
        writeBytes(CUSTOM + "textures/item/scute.png", customPng);
        writeText(CUSTOM + "models/item/scute.json",
                "{\"textures\":{\"layer0\":\"minecraft:item/scute\"}}");
        writeText(CUSTOM + "lang/en_us.json", "{\"item.minecraft.scute\":\"自定义龟壳\"}");

        List<String> warnings = upgrade(24);

        assertThat(readBytes(CUSTOM + "textures/item/scute.png")).containsExactly(customPng);
        assertThat(exists(CUSTOM + "textures/item/turtle_scute.png")).isFalse();
        assertThat(JsonAccess.object(readJson(CUSTOM + "models/item/scute.json"), "textures"))
                .containsEntry("layer0", "minecraft:item/turtle_scute");
        assertThat(exists(CUSTOM + "models/item/turtle_scute.json")).isFalse();
        assertThat(readJson(CUSTOM + "lang/en_us.json"))
                .containsEntry("item.minecraft.scute", "自定义龟壳")
                .doesNotContainKey("item.minecraft.turtle_scute");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format29SplitsAllFiveLegacyTexturesAndPreservesOriginalsWithSidecars() throws IOException {
        writePack(28);
        byte[] vignette = {1, 2, 3};
        byte[] menuBackground = {4, 5, 6};
        byte[] menuListBackground = {7, 8, 9};
        byte[] header = {10, 11};
        byte[] footer = {12, 13};
        String vignetteMeta = "{\"texture\":{\"blur\":false}}";
        String headerMeta = "{\"texture\":{\"clamp\":true}}";

        writeBytes(TEX + "misc/vignette.png", vignette);
        writeText(TEX + "misc/vignette.png.mcmeta", vignetteMeta);
        writeBytes(TEX + "gui/menu_background.png", menuBackground);
        writeBytes(TEX + "gui/menu_list_background.png", menuListBackground);
        writeBytes(TEX + "gui/header_separator.png", header);
        writeText(TEX + "gui/header_separator.png.mcmeta", headerMeta);
        writeBytes(TEX + "gui/footer_separator.png", footer);

        upgrade(29);

        assertThat(readBytes(TEX + "misc/vignette.png")).containsExactly(vignette);
        assertThat(readText(TEX + "misc/vignette.png.mcmeta")).isEqualTo(vignetteMeta);
        assertThat(readBytes(TEX + "misc/credits_vignette.png")).containsExactly(vignette);
        assertThat(readText(TEX + "misc/credits_vignette.png.mcmeta")).isEqualTo(vignetteMeta);
        assertThat(readBytes(TEX + "gui/menu_background.png")).containsExactly(menuBackground);
        assertThat(readBytes(TEX + "gui/inworld_menu_background.png")).containsExactly(menuBackground);
        assertThat(readBytes(TEX + "gui/menu_list_background.png")).containsExactly(menuListBackground);
        assertThat(readBytes(TEX + "gui/inworld_menu_list_background.png")).containsExactly(menuListBackground);
        assertThat(readBytes(TEX + "gui/header_separator.png")).containsExactly(header);
        assertThat(readBytes(TEX + "gui/inworld_header_separator.png")).containsExactly(header);
        assertThat(readText(TEX + "gui/inworld_header_separator.png.mcmeta")).isEqualTo(headerMeta);
        assertThat(readBytes(TEX + "gui/footer_separator.png")).containsExactly(footer);
        assertThat(readBytes(TEX + "gui/inworld_footer_separator.png")).containsExactly(footer);
        assertUpgradedFormat(29, 0);
    }

    @Test
    void format29KeepsAuthoredTargetsWithoutOverwritingOrMixingSidecars() throws IOException {
        writePack(28);
        byte[] oldVignette = {1, 1};
        byte[] modernCredits = {9, 9};
        byte[] oldMenu = {2, 2};
        byte[] modernInworldMenu = {8, 8};
        writeBytes(TEX + "misc/vignette.png", oldVignette);
        writeText(TEX + "misc/vignette.png.mcmeta", "{\"texture\":{\"blur\":false}}");
        writeBytes(TEX + "misc/credits_vignette.png", modernCredits);
        writeBytes(TEX + "gui/menu_background.png", oldMenu);
        writeBytes(TEX + "gui/inworld_menu_background.png", modernInworldMenu);

        upgrade(29);

        assertThat(readBytes(TEX + "misc/vignette.png")).containsExactly(oldVignette);
        assertThat(readBytes(TEX + "misc/credits_vignette.png")).containsExactly(modernCredits);
        assertThat(exists(TEX + "misc/credits_vignette.png.mcmeta")).isFalse();
        assertThat(readBytes(TEX + "gui/menu_background.png")).containsExactly(oldMenu);
        assertThat(readBytes(TEX + "gui/inworld_menu_background.png")).containsExactly(modernInworldMenu);
    }

    @Test
    void format29PreservesSourceAndWarnsWhenTargetPathIsBlockedByDirectory() throws IOException {
        writePack(28);
        byte[] menu = {4, 4};
        writeBytes(TEX + "gui/menu_background.png", menu);
        Files.createDirectories(temp.resolve(TEX + "gui/inworld_menu_background.png"));

        List<String> warnings = upgrade(29);

        assertThat(readBytes(TEX + "gui/menu_background.png")).containsExactly(menu);
        assertThat(Files.isDirectory(temp.resolve(TEX + "gui/inworld_menu_background.png"))).isTrue();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format29UsesOverlayAndIgnoresCustomNamespaceVignette() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":28,\"description\":\"test\"},"
                + "\"overlays\":{\"entries\":[{\"formats\":28,\"directory\":\"overlay\"}]}}");
        byte[] overlayMenu = {7, 8};
        byte[] customVignette = {3, 4};
        writeBytes(TEX + "gui/menu_background.png", new byte[]{1, 2});
        writeBytes("overlay/" + TEX + "gui/menu_background.png", overlayMenu);
        writeBytes(CUSTOM + "textures/misc/vignette.png", customVignette);

        upgrade(29);

        assertThat(readBytes(TEX + "gui/inworld_menu_background.png")).containsExactly(overlayMenu);
        assertThat(exists(CUSTOM + "textures/misc/credits_vignette.png")).isFalse();
        assertThat(readBytes(CUSTOM + "textures/misc/vignette.png")).containsExactly(customVignette);
    }

    @Test
    void format30SplitsLegacyMapSheetIntoDecorationsAndRemovesSheetAndSidecar() throws IOException {
        writePack(29);
        String sheet = TEX + "map/map_icons.png";
        String decorations = TEX + "map/decorations/";
        writePng(sheet, sampleSheet());
        writeText(sheet + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(30);

        assertThat(exists(decorations + "player.png")).isTrue();
        assertThat(exists(decorations + "woodland_mansion.png")).isTrue();
        assertThat(exists(decorations + "swamp_hut.png")).isTrue();
        assertThat(exists(decorations + "trial_chambers.png")).isFalse();
        BufferedImage player = readPng(decorations + "player.png");
        assertThat(player.getWidth()).isEqualTo(8);
        assertThat(player.getHeight()).isEqualTo(8);
        assertThat(player.getRGB(0, 0)).isEqualTo(cellColor(0));
        assertThat(readPng(decorations + "woodland_mansion.png").getRGB(0, 0)).isEqualTo(cellColor(8));
        assertThat(readPng(decorations + "swamp_hut.png").getRGB(0, 0)).isEqualTo(cellColor(33));
        assertThat(exists(sheet)).isFalse();
        assertThat(exists(sheet + ".mcmeta")).isFalse();
        assertThat(warnings).isNotEmpty();
        assertUpgradedFormat(30, 0);
    }

    @Test
    void format30KeepsAuthoredSpritesAndStillRemovesLegacySheet() throws IOException {
        writePack(29);
        String sheet = TEX + "map/map_icons.png";
        String decorations = TEX + "map/decorations/";
        writePng(sheet, sampleSheet());
        writePng(decorations + "player.png", solid(8, 8, 0xFF00FF00));

        List<String> warnings = upgrade(30);

        assertThat(readPng(decorations + "player.png").getRGB(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(readPng(decorations + "frame.png").getRGB(0, 0)).isEqualTo(cellColor(1));
        assertThat(exists(sheet)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format30RemovesUnsplitLegacySheetWhenDimensionsAreUnsupported() throws IOException {
        writePack(29);
        String sheet = TEX + "map/map_icons.png";
        writePng(sheet, new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB));

        List<String> warnings = upgrade(30);

        assertThat(exists(TEX + "map/decorations/player.png")).isFalse();
        assertThat(exists(sheet)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format33RenamesTrialSpawnerEventKeysAndPathsWhileAuthoredTargetWins() throws IOException {
        writePack(32);
        String soundsPath = VANILLA + "sounds.json";
        writeText(soundsPath, "{"
                + "\"block.trial_spawner.ambient_charged\":{\"sounds\":[\"block/trial_spawner/ambient_charged1\"]},"
                + "\"block.trial_spawner.ambient_ominous\":{\"sounds\":[\"block/trial_spawner/authored_ominous\"]},"
                + "\"block.trial_spawner.charge_activate\":{\"sounds\":[\"block/trial_spawner/charge_activate\"]}"
                + "}");

        upgrade(33);

        Map<String, Object> sounds = readJson(soundsPath);
        assertThat(sounds)
                .containsKeys("block.trial_spawner.ambient_ominous", "block.trial_spawner.ominous_activate")
                .doesNotContainKeys("block.trial_spawner.ambient_charged", "block.trial_spawner.charge_activate");
        assertThat(soundList(sounds, "block.trial_spawner.ambient_ominous"))
                .containsExactly("block/trial_spawner/authored_ominous");
        assertThat(soundList(sounds, "block.trial_spawner.ominous_activate"))
                .containsExactly("block/trial_spawner/ominous_activate");
        assertUpgradedFormat(33, 0);
    }

    @Test
    void format33RewritesCrossNamespaceEventReferenceButKeepsCustomKeys() throws IOException {
        writePack(32);
        String customSounds = CUSTOM + "sounds.json";
        writeText(customSounds, "{\"custom.horn\":{\"sounds\":[{\"type\":\"event\","
                + "\"name\":\"block.trial_spawner.ambient_charged\"}]},"
                + "\"block.trial_spawner.ambient_charged\":{\"sounds\":[\"custom/own\"]}}");

        upgrade(33);

        Map<String, Object> sounds = readJson(customSounds);
        List<Object> hornSounds = soundList(sounds, "custom.horn");
        assertThat(hornSounds).hasSize(1);
        assertThat(JsonAccess.object(hornSounds.get(0)))
                .containsEntry("type", "event")
                .containsEntry("name", "block.trial_spawner.ambient_ominous");
        assertThat(sounds)
                .containsKey("block.trial_spawner.ambient_charged")
                .doesNotContainKey("block.trial_spawner.ambient_ominous");
        assertThat(soundList(sounds, "block.trial_spawner.ambient_charged")).containsExactly("custom/own");
    }

    @Test
    void format33MovesRenamedOggFilesAndKeepsAuthoredTargets() throws IOException {
        writePack(32);
        String spawner = VANILLA + "sounds/block/trial_spawner/";
        String copper = VANILLA + "sounds/block/copper_bulb/";
        writeText(spawner + "ambient_charged3.ogg", "old3");
        writeText(copper + "turn_on.ogg", "click");
        writeText(spawner + "charge_activate.ogg", "legacy");
        writeText(spawner + "ominous_activate.ogg", "modern");

        upgrade(33);

        assertThat(readText(spawner + "ambient_ominous3.ogg")).isEqualTo("old3");
        assertThat(exists(spawner + "ambient_charged3.ogg")).isFalse();
        assertThat(readText(copper + "toggle.ogg")).isEqualTo("click");
        assertThat(exists(copper + "turn_on.ogg")).isFalse();
        assertThat(readText(spawner + "ominous_activate.ogg")).isEqualTo("modern");
        assertThat(exists(spawner + "charge_activate.ogg")).isFalse();
    }

    @Test
    void format33DeletesCopperTurnOffSoundAndRepointsReferences() throws IOException {
        writePack(32);
        String copper = VANILLA + "sounds/block/copper_bulb/";
        String soundsPath = VANILLA + "sounds.json";
        writeText(copper + "turn_off.ogg", "off");
        writeText(soundsPath,
                "{\"block.copper_bulb.turn_off\":{\"sounds\":[\"block/copper_bulb/turn_off\"]}}");

        List<String> warnings = upgrade(33);

        assertThat(exists(copper + "turn_off.ogg")).isFalse();
        Map<String, Object> sounds = readJson(soundsPath);
        assertThat(soundList(sounds, "block.copper_bulb.turn_off"))
                .containsExactly("block/copper_bulb/toggle");
        assertThat(readText(soundsPath)).doesNotContain("block/copper_bulb/turn_off");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format33RenamesSoleBadOmen121SpriteAndSidecar() throws IOException {
        writePack(32);
        String effects = VANILLA + "textures/mob_effect/";
        writeText(effects + "bad_omen_121.png", "sprite121");
        writeText(effects + "bad_omen_121.png.mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(33);

        assertThat(readText(effects + "bad_omen.png")).isEqualTo("sprite121");
        assertThat(JsonAccess.object(readJson(effects + "bad_omen.png.mcmeta"), "texture"))
                .containsEntry("blur", true);
        assertThat(exists(effects + "bad_omen_121.png")).isFalse();
        assertThat(exists(effects + "bad_omen_121.png.mcmeta")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format33KeepsAuthoredBadOmenAndDeletesLegacy121WhenBothExist() throws IOException {
        writePack(32);
        String effects = VANILLA + "textures/mob_effect/";
        writeText(effects + "bad_omen.png", "author");
        writeText(effects + "bad_omen.png.mcmeta", "{\"texture\":{\"clamp\":true}}");
        writeText(effects + "bad_omen_121.png", "sprite121");
        writeText(effects + "bad_omen_121.png.mcmeta", "{}");

        List<String> warnings = upgrade(33);

        assertThat(readText(effects + "bad_omen.png")).isEqualTo("author");
        assertThat(readText(effects + "bad_omen.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"clamp\":true}}");
        assertThat(exists(effects + "bad_omen_121.png")).isFalse();
        assertThat(exists(effects + "bad_omen_121.png.mcmeta")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format33LeavesCustomNamespaceOggAndSpriteAlone() throws IOException {
        writePack(32);
        String effects = VANILLA + "textures/mob_effect/";
        writeText(CUSTOM + "sounds/block/trial_spawner/ambient_charged1.ogg", "custom");
        writeText(CUSTOM + "textures/mob_effect/bad_omen_121.png", "customSprite");
        writeText(effects + "bad_omen.png", "author");

        upgrade(33);

        assertThat(readText(CUSTOM + "sounds/block/trial_spawner/ambient_charged1.ogg")).isEqualTo("custom");
        assertThat(readText(CUSTOM + "textures/mob_effect/bad_omen_121.png")).isEqualTo("customSprite");
        assertThat(readText(effects + "bad_omen.png")).isEqualTo("author");
        assertThat(exists(effects + "bad_omen_121.png")).isFalse();
    }

    @Test
    void format35RemovesRetiredBundleSpritesAndOrphanedGlintSidecar() throws IOException {
        writePack(34);
        String bundle = VANILLA + "textures/gui/sprites/container/bundle/";
        String[] retired = {
                bundle + "background.png",
                bundle + "background.png.mcmeta",
                bundle + "blocked_slot.png",
                bundle + "slot.png",
                VANILLA + "models/item/bundle_filled.json",
                VANILLA + "textures/item/bundle_filled.png",
                VANILLA + "textures/misc/enchanted_item_glint.png.mcmeta"};
        for (String file : retired) {
            writeText(file, "retired");
        }

        List<String> warnings = upgrade(35);

        for (String file : retired) {
            assertThat(exists(file)).as(file).isFalse();
        }
        assertThat(warnings).isNotEmpty();
        assertUpgradedFormat(35, 0);
    }

    @Test
    void format35KeepsLiveBundleProgressBarBorderAndGlintSidecars() throws IOException {
        writePack(34);
        String bundle = VANILLA + "textures/gui/sprites/container/bundle/";
        String[] live = {
                bundle + "bundle_progressbar_border.png",
                VANILLA + "textures/misc/enchanted_glint_item.png.mcmeta",
                VANILLA + "textures/misc/enchanted_glint_entity.png.mcmeta"};
        for (String file : live) {
            writeText(file, "live");
        }

        upgrade(35);

        for (String file : live) {
            assertThat(readText(file)).as(file).isEqualTo("live");
        }
    }

    private static List<Object> soundList(Map<String, Object> sounds, String event) {
        return JsonAccess.array(JsonAccess.object(sounds, event), "sounds");
    }

    private static BufferedImage sampleSheet() {
        BufferedImage sheet = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 34; i++) {
            int ox = i % 16 * 8;
            int oy = i / 16 * 8;
            int color = cellColor(i);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    sheet.setRGB(ox + x, oy + y, color);
                }
            }
        }
        return sheet;
    }

    private static int cellColor(int index) {
        return 0xFF000000 | (index + 1) << 16;
    }

    private static BufferedImage solid(int width, int height, int color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, color);
            }
        }
        return image;
    }
}
