package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

/**
 * 经典格式（2–17 以及之后的创意标签页、徽标、墙画规则）的端到端迁移行为。
 */
class ClassicUpgradeBehaviorTest extends PackUpgradeFixture {

    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;
    private static final int YELLOW = 0xFFFFFF00;
    private static final int MAGENTA = 0xFFFF00FF;
    private static final int CYAN = 0xFF00FFFF;
    private static final int ORANGE = 0xFFFFA500;
    private static final int BLACK = 0xFF000000;
    private static final int GRAY = 0xFF808080;
    private static final int DARK_GRAY = 0xFF404040;
    private static final int PINK = 0xFFFFC0CB;

    private static final String MINECRAFT = "assets/minecraft/";
    private static final String TEXTURES = MINECRAFT + "textures/";
    private static final String GUI = TEXTURES + "gui/";
    private static final String SPRITES = GUI + "sprites/";

    private static final String ARROW_OLD = TEXTURES + "entity/arrow.png";
    private static final String ARROW_NEW = TEXTURES + "entity/projectiles/arrow.png";
    private static final String ICONS = GUI + "icons.png";
    private static final String BARS = GUI + "bars.png";
    private static final String CLOCK_MODEL = MINECRAFT + "models/item/clock.json";
    private static final String CLOCK_TEXTURE = TEXTURES + "items/clock.png";
    private static final String FIRE_BLOCKSTATE = MINECRAFT + "blockstates/fire.json";

    // ------------------------------------------------------------------ format 2

    @Test
    void migratesArrowBossBarAndClockAssets() throws IOException {
        writePack(1);
        BufferedImage arrow = image(32, 32);
        fill(arrow, 0, 0, 32, 32, 0xFF00AA00);
        writePng(ARROW_OLD, arrow);
        writeText(ARROW_OLD + ".mcmeta", "{\"animation\":{}}");

        BufferedImage icons = image(256, 256);
        fill(icons, 0, 74, 182, 5, 0xFF444444);
        fill(icons, 0, 79, 182, 5, MAGENTA);
        writePng(ICONS, icons);

        BufferedImage strip = image(16, 16 * 64);
        for (int frame = 0; frame < 64; frame++) {
            fill(strip, 0, frame * 16, 16, 16, 0xFF000000 | (frame << 16));
        }
        writePng(CLOCK_TEXTURE, strip);
        writeText(CLOCK_MODEL, "{\"parent\":\"builtin/clock\",\"textures\":{\"layer0\":\"items/clock\"}}");

        List<String> warnings = upgrade(2);

        assertThat(exists(ARROW_OLD)).isFalse();
        assertThat(exists(ARROW_OLD + ".mcmeta")).isFalse();
        assertThat(readPng(ARROW_NEW).getRGB(0, 0)).isEqualTo(0xFF00AA00);
        assertThat(exists(ARROW_NEW + ".mcmeta")).isTrue();

        BufferedImage bars = readPng(BARS);
        assertThat(bars.getWidth()).isEqualTo(256);
        assertThat(bars.getHeight()).isEqualTo(256);
        assertThat(bars.getRGB(10, 2)).isEqualTo(0xFF444444);
        assertThat(bars.getRGB(10, 7)).isEqualTo(MAGENTA);
        assertThat(bars.getRGB(10, 52)).isEqualTo(0xFF444444);
        assertThat(bars.getRGB(10, 57)).isEqualTo(MAGENTA);

        assertThat(exists(CLOCK_TEXTURE)).isFalse();
        assertThat(readPng(TEXTURES + "items/clock_00.png").getRGB(0, 0)).isEqualTo(0xFF000000);
        assertThat(readPng(TEXTURES + "items/clock_63.png").getRGB(0, 0)).isEqualTo(0xFF3F0000);
        Map<String, Object> clock = readJson(CLOCK_MODEL);
        assertThat(clock.get("parent")).isEqualTo("item/generated");
        assertThat(JsonAccess.object(clock, "textures").get("layer0")).isEqualTo("items/clock_00");
        assertThat(JsonAccess.array(clock, "overrides")).hasSize(65);
        assertThat(exists(MINECRAFT + "models/item/clock_00.json")).isTrue();
        assertThat(exists(MINECRAFT + "models/item/clock_63.json")).isTrue();
        assertThat(warnings).noneMatch(w -> w.contains("arrow.png") || w.contains("clock"));
    }

    @Test
    void removesLegacyTargetsWhenUpgradedCounterpartsAlreadyExist() throws IOException {
        writePack(1);
        BufferedImage oldArrow = image(32, 32);
        fill(oldArrow, 0, 0, 32, 32, RED);
        writePng(ARROW_OLD, oldArrow);
        writeText(ARROW_OLD + ".mcmeta", "{\"animation\":{}}");
        BufferedImage newArrow = image(32, 32);
        fill(newArrow, 0, 0, 32, 32, BLUE);
        writePng(ARROW_NEW, newArrow);

        writePng(CLOCK_TEXTURE, image(16, 16 * 64));
        writeText(CLOCK_TEXTURE + ".mcmeta", "{\"animation\":{}}");
        BufferedImage frameZero = image(16, 16);
        fill(frameZero, 0, 0, 16, 16, GREEN);
        writePng(TEXTURES + "items/clock_00.png", frameZero);

        BufferedImage oldFish = image(16, 16);
        fill(oldFish, 0, 0, 16, 16, RED);
        writePng(TEXTURES + "items/fish_cooked.png", oldFish);
        BufferedImage newFish = image(16, 16);
        fill(newFish, 0, 0, 16, 16, BLUE);
        writePng(TEXTURES + "items/fish_cod_cooked.png", newFish);
        writeText(MINECRAFT + "models/item/cooked_fish.json",
                "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"items/fish_cooked\"}}");

        upgrade(2);

        assertThat(exists(ARROW_OLD)).isFalse();
        assertThat(exists(ARROW_OLD + ".mcmeta")).isFalse();
        assertThat(readPng(ARROW_NEW).getRGB(0, 0)).isEqualTo(BLUE);
        assertThat(exists(ARROW_NEW + ".mcmeta")).isFalse();

        assertThat(exists(CLOCK_TEXTURE)).isFalse();
        assertThat(exists(CLOCK_TEXTURE + ".mcmeta")).isFalse();
        assertThat(readPng(TEXTURES + "items/clock_00.png").getRGB(0, 0)).isEqualTo(GREEN);

        assertThat(exists(TEXTURES + "items/fish_cooked.png")).isFalse();
        assertThat(readPng(TEXTURES + "items/fish_cod_cooked.png").getRGB(0, 0)).isEqualTo(BLUE);
        Map<String, Object> model = readJson(MINECRAFT + "models/item/cooked_fish.json");
        assertThat(JsonAccess.object(model, "textures").get("layer0")).isEqualTo("items/fish_cod_cooked");
    }

    @Test
    void supportsHdScalingForBossBarSlicing() throws IOException {
        writePack(1);
        int scale = 2;
        BufferedImage icons = image(256 * scale, 256 * scale);
        fill(icons, 0, 74 * scale, 182 * scale, 5 * scale, 0xFF333333);
        fill(icons, 0, 79 * scale, 182 * scale, 5 * scale, 0xFFFFFFFF);
        writePng(ICONS, icons);

        upgrade(2);

        BufferedImage bars = readPng(BARS);
        assertThat(bars.getWidth()).isEqualTo(512);
        assertThat(bars.getHeight()).isEqualTo(512);
        assertThat(bars.getRGB(10, 4)).isEqualTo(0xFF333333);
        assertThat(bars.getRGB(10, 14)).isEqualTo(0xFFFFFFFF);
        assertThat(alpha(bars.getRGB(300, 300))).isEqualTo(0);
    }

    @Test
    void cleansFireBlockStateLegacyProperties() throws IOException {
        writePack(1);
        String legacyFire = "{\"variants\":{\"age=0,alt=false,east=false,flip=false,north=false,south=false,upper=1,west=false\":{\"model\":\"fire_floor0\"},"
                + "\"age=0,alt=true,east=false,flip=true,north=false,south=false,upper=0,west=false\":{\"model\":\"fire_floor1\"}}}";
        writeText(FIRE_BLOCKSTATE, legacyFire);

        upgrade(2);

        Map<String, Object> variants = JsonAccess.object(readJson(FIRE_BLOCKSTATE), "variants");
        assertThat(variants).isNotNull().hasSize(2);
        for (String key : variants.keySet()) {
            assertThat(key).doesNotContain("flip=", "alt=", "upper=");
            assertThat(key).contains("up=");
        }
        assertThat(variants.keySet()).anyMatch(k -> k.contains("up=true"));
        assertThat(variants.keySet()).anyMatch(k -> k.contains("up=false"));
    }

    @Test
    void migratesLegacySoundFilesAndEventKeys() throws IOException {
        writePack(1);
        writeText(MINECRAFT + "music/calm1.ogg", "dummy audio");
        writeText(MINECRAFT + "sounds.json",
                "{\"ambient.weather.thunder\":{\"sounds\":[\"weather/thunder1\"]}}");

        upgrade(2);

        assertThat(exists(MINECRAFT + "music/calm1.ogg")).isFalse();
        assertThat(readText(MINECRAFT + "sounds/music/game/calm1.ogg")).isEqualTo("dummy audio");
        Map<String, Object> sounds = readJson(MINECRAFT + "sounds.json");
        assertThat(sounds).doesNotContainKey("ambient.weather.thunder");
        Map<String, Object> thunder = JsonAccess.object(sounds, "entity.lightning.thunder");
        assertThat(JsonAccess.array(thunder, "sounds")).containsExactly("weather/thunder1");
    }

    @Test
    void keepsExistingSoundTargetsAndUnmappedLegacySounds() throws IOException {
        writePack(1);
        writeText(MINECRAFT + "music/calm1.ogg", "dummy old");
        writeText(MINECRAFT + "sounds/music/game/calm1.ogg", "dummy modern");
        writeText(MINECRAFT + "records/fake_disc.ogg", "dummy audio");
        writeText(MINECRAFT + "sounds.json",
                "{\"ambient.weather.thunder\":{\"sounds\":[\"weather/thunder1\"]},"
                        + "\"entity.lightning.thunder\":{\"sounds\":[\"weather/thunder2\"]}}");

        List<String> warnings = upgrade(2);

        assertThat(exists(MINECRAFT + "music/calm1.ogg")).isFalse();
        assertThat(readText(MINECRAFT + "sounds/music/game/calm1.ogg")).isEqualTo("dummy modern");
        assertThat(exists(MINECRAFT + "records/fake_disc.ogg")).isTrue();
        assertThat(warnings).anyMatch(w -> w.contains("records/fake_disc.ogg"));
        Map<String, Object> sounds = readJson(MINECRAFT + "sounds.json");
        assertThat(sounds).doesNotContainKey("ambient.weather.thunder");
        Map<String, Object> thunder = JsonAccess.object(sounds, "entity.lightning.thunder");
        assertThat(JsonAccess.array(thunder, "sounds")).containsExactly("weather/thunder2");
    }

    // ------------------------------------------------------------------ format 3

    @Test
    void migratesShulkerTextureAndLowercasesMinecraftAssetsAndModels() throws IOException {
        writePack(2);
        BufferedImage shulker = image(64, 64);
        fill(shulker, 0, 0, 64, 64, 0xFF800080);
        writePng(TEXTURES + "entity/shulker/endergolem.png", shulker);
        BufferedImage stone = image(16, 16);
        fill(stone, 0, 0, 16, 16, RED);
        writePng(TEXTURES + "blocks/Stone.png", stone);
        writeText(MINECRAFT + "models/block/stone.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"blocks/Stone\"}}");

        upgrade(3);

        assertThat(exists(TEXTURES + "entity/shulker/endergolem.png")).isFalse();
        assertThat(readPng(TEXTURES + "entity/shulker/shulker_purple.png").getRGB(10, 10)).isEqualTo(0xFF800080);
        assertThat(temp.resolve(TEXTURES + "blocks/stone.png").toRealPath().getFileName().toString())
                .isEqualTo("stone.png");
        assertThat(readPng(TEXTURES + "blocks/stone.png").getRGB(0, 0)).isEqualTo(RED);
        Map<String, Object> model = readJson(MINECRAFT + "models/block/stone.json");
        assertThat(JsonAccess.object(model, "textures").get("all")).isEqualTo("blocks/stone");
    }

    @Test
    void deletesShulkerTextureWhenTargetAlreadyExists() throws IOException {
        writePack(2);
        BufferedImage oldShulker = image(64, 64);
        fill(oldShulker, 0, 0, 64, 64, RED);
        writePng(TEXTURES + "entity/shulker/endergolem.png", oldShulker);
        BufferedImage newShulker = image(64, 64);
        fill(newShulker, 0, 0, 64, 64, BLUE);
        writePng(TEXTURES + "entity/shulker/shulker_purple.png", newShulker);

        upgrade(3);

        assertThat(exists(TEXTURES + "entity/shulker/endergolem.png")).isFalse();
        assertThat(readPng(TEXTURES + "entity/shulker/shulker_purple.png").getRGB(10, 10)).isEqualTo(BLUE);
    }

    @Test
    void lowercasesCustomModelAndReferenceAndDeduplicatesPackLanguages() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":2,\"description\":\"test\"},"
                + "\"language\":{\"en_US\":{\"name\":\"English\"},\"en_us\":{\"name\":\"English\"}}}");
        writePng("assets/custom_mod/textures/items/emerald.png", 16, 16);
        writeText("assets/custom_mod/models/item/Emerald.json",
                "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"custom_mod:items/Emerald\"}}");

        upgrade(3);

        assertThat(temp.resolve("assets/custom_mod/models/item/emerald.json").toRealPath().getFileName().toString())
                .isEqualTo("emerald.json");
        Map<String, Object> model = readJson("assets/custom_mod/models/item/emerald.json");
        assertThat(JsonAccess.object(model, "textures").get("layer0")).isEqualTo("custom_mod:items/emerald");
        Map<String, Object> language = JsonAccess.object(readJson("pack.mcmeta"), "language");
        assertThat(language).containsKey("en_us");
        assertThat(language).doesNotContainKey("en_US");
    }

    // ------------------------------------------------------------------ format 4

    @Test
    void convertsLegacyLangToJsonAndPreservesExistingLocaleJson() throws IOException {
        writePack(3);
        writeText(MINECRAFT + "lang/en_us.lang", "tile.stone.stone.name=Stone\n");
        writeText(MINECRAFT + "lang/de_de.lang", "tile.stone.stone.name=Stein\n");
        writeText(MINECRAFT + "lang/de_de.json", "{\"block.minecraft.stone\":\"Stein Existing\"}\n");

        upgrade(4);

        assertThat(exists(MINECRAFT + "lang/en_us.lang")).isFalse();
        Map<String, Object> english = readJson(MINECRAFT + "lang/en_us.json");
        assertThat(english.get("block.minecraft.stone")).isEqualTo("Stone");
        assertThat(exists(MINECRAFT + "lang/de_de.lang")).isFalse();
        Map<String, Object> german = readJson(MINECRAFT + "lang/de_de.json");
        assertThat(german.get("block.minecraft.stone")).isEqualTo("Stein Existing");
    }

    @Test
    void slicesPaintingSheetWithoutOverwritingExistingCrops() throws IOException {
        writePack(3);
        BufferedImage sheet = image(256, 256);
        fill(sheet, 0, 0, 16, 16, RED);
        fill(sheet, 16, 0, 16, 16, BLUE);
        writePng(TEXTURES + "painting/paintings_kristoffer_zetterstrand.png", sheet);
        String[] paintings = {
                "kebab", "aztec", "alban", "aztec2", "bomb", "plant", "wasteland",
                "pool", "courbet", "sea", "sunset", "creebet", "wanderer", "graham",
                "match", "bust", "stage", "void", "skull_and_roses", "wither",
                "fighters", "pointer", "pigscene", "burning_skull", "skeleton",
                "donkey_kong", "back"
        };
        for (String painting : paintings) {
            if ("kebab".equals(painting)) {
                continue;
            }
            BufferedImage crop = image(16, 16);
            fill(crop, 0, 0, 16, 16, "aztec".equals(painting) ? GREEN : 0x00000000);
            writePng(TEXTURES + "painting/" + painting + ".png", crop);
        }

        upgrade(4);

        BufferedImage kebab = readPng(TEXTURES + "painting/kebab.png");
        assertThat(kebab.getWidth()).isEqualTo(16);
        assertThat(kebab.getHeight()).isEqualTo(16);
        assertThat(kebab.getRGB(0, 0)).isEqualTo(RED);
        assertThat(readPng(TEXTURES + "painting/aztec.png").getRGB(0, 0)).isEqualTo(GREEN);
        assertThat(exists(TEXTURES + "painting/paintings_kristoffer_zetterstrand.png")).isFalse();
    }

    @Test
    void movesModelOverrideAndDeletesLegacyModel() throws IOException {
        writePack(3);
        writeText(MINECRAFT + "models/block/silver_wool.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"block/light_gray_wool\"}}");

        upgrade(4);

        assertThat(exists(MINECRAFT + "models/block/silver_wool.json")).isFalse();
        Map<String, Object> model = readJson(MINECRAFT + "models/block/light_gray_wool.json");
        assertThat(JsonAccess.object(model, "textures").get("all")).isEqualTo("block/light_gray_wool");
    }

    @Test
    void deletesLegacyModelsAndTexturesWhenModernTargetsExist() throws IOException {
        writePack(3);
        writeText(MINECRAFT + "models/block/silver_wool.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"block/silver_wool\"}}");
        writeText(MINECRAFT + "models/block/light_gray_wool.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"block/existing\"}}");
        BufferedImage legacyStone = image(16, 16);
        fill(legacyStone, 0, 0, 16, 16, RED);
        writePng(TEXTURES + "blocks/stone.png", legacyStone);
        BufferedImage modernStone = image(16, 16);
        fill(modernStone, 0, 0, 16, 16, BLUE);
        writePng(TEXTURES + "block/stone.png", modernStone);

        upgrade(4);

        assertThat(exists(MINECRAFT + "models/block/silver_wool.json")).isFalse();
        Map<String, Object> model = readJson(MINECRAFT + "models/block/light_gray_wool.json");
        assertThat(JsonAccess.object(model, "textures").get("all")).isEqualTo("block/existing");
        assertThat(exists(TEXTURES + "blocks/stone.png")).isFalse();
        assertThat(readPng(TEXTURES + "block/stone.png").getRGB(0, 0)).isEqualTo(BLUE);
    }

    @Test
    void splitsPaintingsAtStep4WhenUpgradingFrom3To5() throws IOException {
        writePack(3);
        BufferedImage sheet = image(256, 256);
        fill(sheet, 0, 0, 16, 16, GREEN);
        writePng(TEXTURES + "painting/paintings_kristoffer_zetterstrand.png", sheet);

        upgrade(5);

        assertThat(readPng(TEXTURES + "painting/kebab.png").getRGB(0, 0)).isEqualTo(GREEN);
        assertThat(exists(TEXTURES + "painting/paintings_kristoffer_zetterstrand.png")).isFalse();
    }

    @Test
    void doesNotRunFormat4PaintingSplitWhenStartingAt4() throws IOException {
        writePack(4);
        BufferedImage sheet = image(256, 256);
        fill(sheet, 0, 0, 16, 16, GREEN);
        writePng(TEXTURES + "painting/paintings_kristoffer_zetterstrand.png", sheet);

        upgrade(5);

        assertThat(exists(TEXTURES + "painting/kebab.png")).isFalse();
        assertThat(readPng(TEXTURES + "painting/paintings_kristoffer_zetterstrand.png").getRGB(0, 0))
                .isEqualTo(GREEN);
    }

    // ------------------------------------------------------------------ format 5

    @Test
    void upscalesChestAndConduitTexturesWithPadding() throws IOException {
        writePack(4);
        BufferedImage normal = image(64, 64);
        normal.setRGB(14, 19, MAGENTA);
        writePng(TEXTURES + "entity/chest/normal.png", normal);
        BufferedImage ender = image(128, 128);
        fill(ender, 28, 38, 2, 2, CYAN);
        writePng(TEXTURES + "entity/chest/ender.png", ender);
        BufferedImage openEye = image(16, 16);
        fill(openEye, 0, 0, 16, 16, GREEN);
        writePng(TEXTURES + "entity/conduit/open_eye.png", openEye);
        BufferedImage closedEye = image(16, 16);
        fill(closedEye, 0, 0, 8, 8, BLUE);
        writePng(TEXTURES + "entity/conduit/closed_eye.png", closedEye);

        List<String> warnings = upgrade(5);

        assertThat(warnings).noneMatch(w -> w.contains("chest/normal.png")
                || w.contains("chest/ender.png") || w.contains("conduit/"));
        assertThat(readPng(TEXTURES + "entity/chest/normal.png").getRGB(28, 32)).isEqualTo(MAGENTA);
        assertThat(readPng(TEXTURES + "entity/chest/ender.png").getRGB(56, 64)).isEqualTo(CYAN);
        BufferedImage migratedOpen = readPng(TEXTURES + "entity/conduit/open_eye.png");
        assertThat(migratedOpen.getWidth()).isEqualTo(32);
        assertThat(migratedOpen.getHeight()).isEqualTo(32);
        assertThat(migratedOpen.getRGB(15, 15)).isEqualTo(GREEN);
        assertThat(alpha(migratedOpen.getRGB(20, 20))).isZero();
        BufferedImage migratedClosed = readPng(TEXTURES + "entity/conduit/closed_eye.png");
        assertThat(migratedClosed.getWidth()).isEqualTo(16);
        assertThat(migratedClosed.getHeight()).isEqualTo(16);
        assertThat(migratedClosed.getRGB(0, 0)).isEqualTo(BLUE);
    }

    @Test
    void upgradesBannerAndShieldPatternsUsingMatchingBase() throws IOException {
        writePack(4);
        BufferedImage bannerBase = image(64, 64);
        fill(bannerBase, 0, 0, 42, 41, CYAN);
        writePng(TEXTURES + "entity/banner_base.png", bannerBase);
        BufferedImage creeper = image(64, 64);
        fill(creeper, 2, 2, 8, 8, 0x80808080);
        writePng(TEXTURES + "entity/banner/creeper.png", creeper);
        BufferedImage shieldBase = image(64, 64);
        fill(shieldBase, 2, 2, 10, 20, ORANGE);
        writePng(TEXTURES + "entity/shield_base.png", shieldBase);
        BufferedImage flower = image(64, 64);
        fill(flower, 2, 2, 10, 20, 0xFFC8C8C8);
        writePng(TEXTURES + "entity/shield/flower.png", flower);

        List<String> warnings = upgrade(5);

        assertThat(warnings).noneMatch(w -> w.contains("banner/") || w.contains("shield/"));
        BufferedImage outBanner = readPng(TEXTURES + "entity/banner/creeper.png");
        int bannerPixel = outBanner.getRGB(2, 2);
        assertThat(alpha(bannerPixel)).isEqualTo(128);
        assertThat(bannerPixel & 0xFFFFFF).isEqualTo(CYAN & 0xFFFFFF);
        assertThat(alpha(outBanner.getRGB(0, 0))).isZero();
        BufferedImage outShield = readPng(TEXTURES + "entity/shield/flower.png");
        int shieldPixel = outShield.getRGB(5, 5);
        assertThat(alpha(shieldPixel)).isEqualTo(200);
        assertThat(shieldPixel & 0xFFFFFF).isEqualTo(ORANGE & 0xFFFFFF);
        assertThat(alpha(outShield.getRGB(0, 0))).isZero();
    }

    @Test
    void retainsChestWithAnimationSidecarAndWarns() throws IOException {
        writePack(4);
        BufferedImage trapped = image(64, 64);
        trapped.setRGB(14, 19, RED);
        writePng(TEXTURES + "entity/chest/trapped.png", trapped);
        writeText(TEXTURES + "entity/chest/trapped.png.mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade(5);

        assertThat(warnings).anyMatch(w -> w.contains("chest/trapped.png"));
        assertThat(readPng(TEXTURES + "entity/chest/trapped.png").getRGB(14, 19)).isEqualTo(RED);
        assertThat(exists(TEXTURES + "entity/chest/trapped.png.mcmeta")).isTrue();
    }

    @Test
    void splitsDoubleChestIntoLeftAndRightAndDeletesSheet() throws IOException {
        writePack(4);
        BufferedImage dbl = image(128, 64);
        fill(dbl, 0, 0, 128, 64, YELLOW);
        writePng(TEXTURES + "entity/chest/normal_double.png", dbl);
        writeText(TEXTURES + "entity/chest/normal_double.png.mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade(5);

        assertThat(warnings).noneMatch(w -> w.contains("normal_double.png"));
        assertThat(exists(TEXTURES + "entity/chest/normal_left.png")).isTrue();
        assertThat(exists(TEXTURES + "entity/chest/normal_right.png")).isTrue();
        assertThat(exists(TEXTURES + "entity/chest/normal_double.png")).isFalse();
        assertThat(exists(TEXTURES + "entity/chest/normal_double.png.mcmeta")).isFalse();
    }

    @Test
    void deletesDoubleChestWhenLeftAndRightAlreadyExist() throws IOException {
        writePack(4);
        BufferedImage dbl = image(128, 64);
        fill(dbl, 0, 0, 128, 64, YELLOW);
        writePng(TEXTURES + "entity/chest/normal_double.png", dbl);
        BufferedImage left = image(64, 64);
        fill(left, 0, 0, 64, 64, RED);
        writePng(TEXTURES + "entity/chest/normal_left.png", left);
        BufferedImage right = image(64, 64);
        fill(right, 0, 0, 64, 64, BLUE);
        writePng(TEXTURES + "entity/chest/normal_right.png", right);

        upgrade(5);

        assertThat(exists(TEXTURES + "entity/chest/normal_double.png")).isFalse();
        assertThat(readPng(TEXTURES + "entity/chest/normal_left.png").getRGB(0, 0)).isEqualTo(RED);
        assertThat(readPng(TEXTURES + "entity/chest/normal_right.png").getRGB(0, 0)).isEqualTo(BLUE);
    }

    // ------------------------------------------------------------------ format 7

    @Test
    void migratesSquidTextureAndRenamesGrassPathLangKeys() throws IOException {
        writePack(6);
        BufferedImage squid = image(64, 32);
        fill(squid, 0, 0, 64, 32, BLUE);
        writePng(TEXTURES + "entity/squid.png", squid);
        writeText("assets/custom_mod/lang/en_us.json",
                "{\"block.minecraft.grass_path\":\"Grass Path\",\"gui.custom.title\":\"Custom\"}");
        writeText(MINECRAFT + "lang/en_us.json",
                "{\"block.minecraft.dirt_path\":\"Dirt Path\",\"block.minecraft.grass_path\":\"Grass Path\"}");

        upgrade(7);

        assertThat(exists(TEXTURES + "entity/squid.png")).isFalse();
        assertThat(readPng(TEXTURES + "entity/squid/squid.png").getRGB(0, 0)).isEqualTo(BLUE);
        Map<String, Object> customLang = readJson("assets/custom_mod/lang/en_us.json");
        assertThat(customLang).containsEntry("block.minecraft.dirt_path", "Grass Path");
        assertThat(customLang).doesNotContainKey("block.minecraft.grass_path");
        assertThat(customLang).containsEntry("gui.custom.title", "Custom");
        Map<String, Object> minecraftLang = readJson(MINECRAFT + "lang/en_us.json");
        assertThat(minecraftLang).containsEntry("block.minecraft.dirt_path", "Dirt Path");
        assertThat(minecraftLang).doesNotContainKey("block.minecraft.grass_path");
    }

    @Test
    void deletesLegacySquidWhenNestedTargetExists() throws IOException {
        writePack(6);
        BufferedImage oldSquid = image(64, 32);
        fill(oldSquid, 0, 0, 64, 32, RED);
        writePng(TEXTURES + "entity/squid.png", oldSquid);
        BufferedImage newSquid = image(64, 32);
        fill(newSquid, 0, 0, 64, 32, BLUE);
        writePng(TEXTURES + "entity/squid/squid.png", newSquid);

        upgrade(7);

        assertThat(exists(TEXTURES + "entity/squid.png")).isFalse();
        assertThat(readPng(TEXTURES + "entity/squid/squid.png").getRGB(0, 0)).isEqualTo(BLUE);
    }

    @Test
    void dropsPairedTextureSidecarWhenTargetSidecarOccupied() throws IOException {
        writePack(6);
        BufferedImage top = image(16, 16);
        fill(top, 0, 0, 16, 16, GREEN);
        String grassTop = TEXTURES + "block/grass_path_top.png";
        String dirtTop = TEXTURES + "block/dirt_path_top.png";
        writePng(grassTop, top);
        writeText(grassTop + ".mcmeta", "{\"animation\":{}}");
        writeText(dirtTop + ".mcmeta", "{\"animation\":{}}");

        upgrade(7);

        assertThat(exists(grassTop)).isFalse();
        assertThat(exists(grassTop + ".mcmeta")).isFalse();
        assertThat(exists(dirtTop)).isFalse();
        assertThat(exists(dirtTop + ".mcmeta")).isTrue();
    }

    @Test
    void movesGrassPathBlockStateAndTextureUnlessDirtPathExists() throws IOException {
        writePack(6);
        String grassState = MINECRAFT + "blockstates/grass_path.json";
        String dirtState = MINECRAFT + "blockstates/dirt_path.json";
        String grassTop = TEXTURES + "block/grass_path_top.png";
        String dirtTop = TEXTURES + "block/dirt_path_top.png";
        writeText(grassState, "{\"variants\":{\"facing=north\":{\"model\":\"block/grass_path\"}}}");
        writeText(dirtState, "{\"variants\":{\"facing=north\":{\"model\":\"block/dirt_path\"}}}");
        BufferedImage oldTop = image(16, 16);
        fill(oldTop, 0, 0, 16, 16, RED);
        writePng(grassTop, oldTop);
        BufferedImage newTop = image(16, 16);
        fill(newTop, 0, 0, 16, 16, GREEN);
        writePng(dirtTop, newTop);

        upgrade(7);

        assertThat(exists(grassState)).isFalse();
        assertThat(exists(dirtState)).isTrue();
        assertThat(exists(grassTop)).isFalse();
        assertThat(readPng(dirtTop).getRGB(0, 0)).isEqualTo(GREEN);
    }

    // ------------------------------------------------------------------ format 13

    @Test
    void migratesGlintCopiesAndRenamesSmithingGui() throws IOException {
        writePack(12);
        String glintOld = TEXTURES + "misc/enchanted_item_glint.png";
        String glintItem = TEXTURES + "misc/enchanted_glint_item.png";
        String glintEntity = TEXTURES + "misc/enchanted_glint_entity.png";
        String smithingOld = GUI + "container/smithing.png";
        String smithingLegacy = GUI + "container/legacy_smithing.png";
        BufferedImage glint = image(32, 32);
        glint.setRGB(5, 5, 0xFF8000FF);
        writePng(glintOld, glint);
        writeText(glintOld + ".mcmeta", "{\"animation\":{\"frametime\":2}}");
        BufferedImage smithing = image(176, 166);
        smithing.setRGB(1, 1, 0xFF123456);
        writePng(smithingOld, smithing);
        writeText(smithingOld + ".mcmeta", "{\"gui\":{}}");

        List<String> warnings = upgrade(13);

        assertThat(exists(glintOld)).isFalse();
        assertThat(exists(glintOld + ".mcmeta")).isFalse();
        assertThat(readPng(glintItem).getRGB(5, 5)).isEqualTo(0xFF8000FF);
        assertThat(readPng(glintEntity).getRGB(5, 5)).isEqualTo(0xFF8000FF);
        assertThat(readText(glintItem + ".mcmeta")).contains("frametime");
        assertThat(readText(glintEntity + ".mcmeta")).contains("frametime");
        assertThat(exists(smithingOld)).isFalse();
        assertThat(exists(smithingOld + ".mcmeta")).isFalse();
        assertThat(readPng(smithingLegacy).getRGB(1, 1)).isEqualTo(0xFF123456);
        assertThat(exists(smithingLegacy + ".mcmeta")).isTrue();
        assertThat(warnings).isEmpty();
    }

    @Test
    void retainsExistingGlintTargetWithoutOverwritingAndStillCopiesEntity() throws IOException {
        writePack(12);
        String glintOld = TEXTURES + "misc/enchanted_item_glint.png";
        String glintItem = TEXTURES + "misc/enchanted_glint_item.png";
        String glintEntity = TEXTURES + "misc/enchanted_glint_entity.png";
        BufferedImage oldImg = image(32, 32);
        oldImg.setRGB(5, 5, GREEN);
        writePng(glintOld, oldImg);
        BufferedImage explicitItem = image(32, 32);
        explicitItem.setRGB(5, 5, RED);
        writePng(glintItem, explicitItem);

        List<String> warnings = upgrade(13);

        assertThat(exists(glintOld)).isFalse();
        assertThat(readPng(glintItem).getRGB(5, 5)).isEqualTo(RED);
        assertThat(readPng(glintEntity).getRGB(5, 5)).isEqualTo(GREEN);
        assertThat(warnings).noneMatch(w -> w.contains(glintOld));
    }

    @Test
    void removesLegacySmithingGuiWhenEnteringFormat15() throws IOException {
        writePack(12);
        String smithingLegacy = GUI + "container/legacy_smithing.png";
        BufferedImage legacy = image(176, 166);
        legacy.setRGB(1, 1, 0xFF123456);
        writePng(smithingLegacy, legacy);
        writeText(smithingLegacy + ".mcmeta", "{\"gui\":{}}");

        List<String> warnings = upgrade(15);

        assertThat(exists(smithingLegacy)).isFalse();
        assertThat(exists(smithingLegacy + ".mcmeta")).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("legacy_smithing.png"));
    }

    // ------------------------------------------------------------------ format 14

    @Test
    void deletesIncompatibleRealmsInviteIconButKeepsOtherNamespaces() throws IOException {
        writePack(13);
        String inviteRealms = "assets/realms/textures/gui/realms/invite_icon.png";
        String inviteCustom = "assets/custom_pack/textures/gui/realms/invite_icon.png";
        writeText(inviteRealms, "old 31x25 layout");
        writeText(inviteRealms + ".mcmeta", "{}");
        writeText(inviteCustom, "author's own texture");

        List<String> warnings = upgrade(14);

        assertThat(warnings).anyMatch(w -> w.contains(inviteRealms));
        assertThat(warnings).noneMatch(w -> w.contains(inviteCustom));
        assertThat(exists(inviteRealms)).isFalse();
        assertThat(exists(inviteRealms + ".mcmeta")).isFalse();
        assertThat(readText(inviteCustom)).isEqualTo("author's own texture");
    }

    // ------------------------------------------------------------------ format 15

    private static final String CREDITS = MINECRAFT + "texts/credits.json";
    private static final String DEFAULT_FONT = MINECRAFT + "font/default.json";
    private static final String FONT_SIZES = MINECRAFT + "font/glyph_sizes.bin";
    private static final String PAGE_00 = MINECRAFT + "textures/font/unicode_page_00.png";
    private static final String PAGE_01 = MINECRAFT + "textures/font/unicode_page_01.png";
    private static final String LEGACY_CREDITS =
            "[{\"section\":\"MOJANG STUDIOS\",\"titles\":[{\"title\":\"Chief Executive Officer\",\"names\":[\"Jonas Mårtensson\"]}]}]";
    private static final String MODERN_CREDITS =
            "[{\"section\":\"MOJANG STUDIOS\",\"disciplines\":[{\"discipline\":\"EXECUTIVE\",\"titles\":[{\"title\":\"Chief Executive Officer\",\"names\":[\"Jonas Mårtensson\"]}]}]}]";

    @Test
    void migratesLegacyCreditsAndUnicodeFontInputsToUnihex() throws IOException {
        writePack(14);
        writeText(CREDITS, LEGACY_CREDITS);
        writeUnicodeFontInputs(-1);

        List<String> warnings = upgrade(15);

        assertThat(warnings).noneMatch(w -> w.contains(CREDITS) || w.contains("font/default.json"));
        Object parsed = Json.parse(readText(CREDITS));
        assertThat(parsed).isInstanceOf(List.class);
        List<?> sections = (List<?>) parsed;
        assertThat(sections).hasSize(1);
        Map<String, Object> section = JsonAccess.object(sections.get(0));
        assertThat(section.get("section")).isEqualTo("MOJANG STUDIOS");
        assertThat(section).doesNotContainKey("titles");
        List<Object> disciplines = JsonAccess.array(section, "disciplines");
        assertThat(disciplines).hasSize(1);
        Map<String, Object> discipline = JsonAccess.object(disciplines.get(0));
        assertThat(discipline.get("discipline")).isEqualTo("");
        List<Object> titles = JsonAccess.array(discipline, "titles");
        assertThat(titles).hasSize(1);
        Map<String, Object> title = JsonAccess.object(titles.get(0));
        assertThat(title.get("title")).isEqualTo("Chief Executive Officer");
        assertThat(JsonAccess.array(title, "names")).containsExactly("Jonas Mårtensson");

        assertThat(exists(FONT_SIZES)).isFalse();
        assertThat(exists(PAGE_00)).isFalse();
        assertThat(exists(PAGE_01)).isFalse();
        List<Object> providers = JsonAccess.array(readJson(DEFAULT_FONT), "providers");
        assertThat(providers).hasSize(1);
        Map<String, Object> provider = JsonAccess.object(providers.get(0));
        assertThat(provider.get("type")).isEqualTo("unihex");
        String hexFile = (String) provider.get("hex_file");
        assertThat(hexFile).startsWith("viarp:font/migration/legacy_unicode/");
        assertThat(exists("assets/viarp/font/migration/legacy_unicode/" + hexFile.substring(hexFile.lastIndexOf('/') + 1)))
                .isTrue();
    }

    @Test
    void preservesModernCreditsAndBitmapReferencedPagesDuringFontMigration() throws IOException {
        writePack(14);
        writeText(CREDITS, MODERN_CREDITS);
        writeUnicodeFontInputs(-1);
        writeText(DEFAULT_FONT, "{\n"
                + "  \"providers\": [\n"
                + "    {\"type\": \"bitmap\", \"file\": \"minecraft:font/unicode_page_00.png\", \"height\": 8, \"ascent\": 7},\n"
                + "    {\"type\": \"legacy_unicode\", \"sizes\": \"minecraft:font/glyph_sizes.bin\", \"template\": \"minecraft:font/unicode_page_%s.png\"}\n"
                + "  ]\n"
                + "}\n");

        List<String> warnings = upgrade(15);

        assertThat(warnings).noneMatch(w -> w.contains(CREDITS) || w.contains("font/default.json"));
        assertThat(readText(CREDITS)).isEqualTo(MODERN_CREDITS);
        assertThat(exists(FONT_SIZES)).isFalse();
        assertThat(exists(PAGE_00)).isTrue();
        assertThat(exists(PAGE_01)).isFalse();
        List<Object> providers = JsonAccess.array(readJson(DEFAULT_FONT), "providers");
        assertThat(providers).hasSize(2);
        assertThat(JsonAccess.object(providers.get(0)).get("type")).isEqualTo("bitmap");
        assertThat(JsonAccess.object(providers.get(1)).get("type")).isEqualTo("unihex");
    }

    @Test
    void retainsMalformedCreditsAndFailingFontInputsWithWarnings() throws IOException {
        writePack(14);
        writeUnicodeFontInputs(128);
        writeText(CREDITS, "{\"invalid\": \"root\"}");

        List<String> warnings = upgrade(15);

        assertThat(warnings).anyMatch(w -> w.contains(CREDITS));
        assertThat(warnings).anyMatch(w -> w.contains("font/default.json"));
        assertThat(readText(CREDITS)).isEqualTo("{\"invalid\": \"root\"}");
        assertThat(exists(FONT_SIZES)).isTrue();
        assertThat(exists(PAGE_00)).isTrue();
        assertThat(exists(PAGE_01)).isTrue();
        List<Object> providers = JsonAccess.array(readJson(DEFAULT_FONT), "providers");
        assertThat(JsonAccess.object(providers.get(0)).get("type")).isEqualTo("legacy_unicode");
    }

    @Test
    void generatesFallbackUnifontDefinitionForBareGlyphInputs() throws IOException {
        writePack(14);
        writeUnicodeFontInputs(-1);
        Files.delete(temp.resolve(DEFAULT_FONT));

        List<String> warnings = upgrade(15);

        assertThat(warnings).noneMatch(w -> w.contains("unifont"));
        assertThat(exists(FONT_SIZES)).isFalse();
        assertThat(exists(PAGE_00)).isFalse();
        assertThat(exists(PAGE_01)).isFalse();
        List<Object> providers = JsonAccess.array(
                readJson(MINECRAFT + "font/include/unifont.json"), "providers");
        assertThat(providers).hasSize(1);
        assertThat(JsonAccess.object(providers.get(0)).get("type")).isEqualTo("unihex");
    }

    // ------------------------------------------------------------------ format 16

    private static final String VILLAGER2 = GUI + "container/villager2.png";
    private static final String VILLAGER = GUI + "container/villager.png";

    @Test
    void migratesVillagerGuiWithSidecarToVillager() throws IOException {
        writePack(15);
        BufferedImage villager2 = image(512, 256);
        fill(villager2, 0, 0, 10, 10, RED);
        writePng(VILLAGER2, villager2);
        writeText(VILLAGER2 + ".mcmeta", "{\"animation\":{}}");
        String customVillager2 = "assets/custom_mod/textures/gui/container/villager2.png";
        byte[] customBytes = new byte[] {9, 8, 7};
        writeBytes(customVillager2, customBytes);

        List<String> warnings = upgrade(16);

        assertThat(warnings).noneMatch(w -> w.contains("villager2.png"));
        assertThat(exists(VILLAGER2)).isFalse();
        assertThat(exists(VILLAGER2 + ".mcmeta")).isFalse();
        assertThat(exists(VILLAGER)).isTrue();
        assertThat(readPng(VILLAGER).getRGB(0, 0)).isEqualTo(RED);
        assertThat(readText(VILLAGER + ".mcmeta")).isEqualTo("{\"animation\":{}}");
        assertThat(exists(customVillager2)).isTrue();
        assertThat(readBytes(customVillager2)).isEqualTo(customBytes);
        assertThat(exists("assets/custom_mod/textures/gui/container/villager.png")).isFalse();
    }

    @Test
    void slicesFurnaceBrewingVillagerAndBundleContainerSprites() throws IOException {
        writePack(15);
        BufferedImage villager2 = image(512, 256);
        fill(villager2, 311, 0, 28, 21, YELLOW);
        fill(villager2, 15, 171, 10, 9, MAGENTA);
        writePng(VILLAGER2, villager2);
        BufferedImage furnace = image(256, 256);
        fill(furnace, 176, 0, 14, 14, RED);
        fill(furnace, 176, 14, 24, 16, GREEN);
        writePng(GUI + "container/furnace.png", furnace);
        BufferedImage brewing = image(256, 256);
        fill(brewing, 176, 29, 18, 4, BLUE);
        writePng(GUI + "container/brewing_stand.png", brewing);
        BufferedImage bundle = image(128, 128);
        fill(bundle, 0, 0, 18, 20, CYAN);
        writePng(GUI + "container/bundle.png", bundle);

        List<String> warnings = upgrade(16);

        assertThat(warnings).noneMatch(w -> w.contains("villager2.png") || w.contains("furnace")
                || w.contains("brewing_stand") || w.contains("bundle"));
        assertThat(readPng(VILLAGER).getRGB(311, 0)).isEqualTo(YELLOW);
        BufferedImage lit = readPng(SPRITES + "container/furnace/lit_progress.png");
        assertThat(lit.getWidth()).isEqualTo(14);
        assertThat(lit.getHeight()).isEqualTo(14);
        assertThat(lit.getRGB(0, 0)).isEqualTo(RED);
        BufferedImage burn = readPng(SPRITES + "container/furnace/burn_progress.png");
        assertThat(burn.getWidth()).isEqualTo(24);
        assertThat(burn.getHeight()).isEqualTo(16);
        assertThat(burn.getRGB(0, 0)).isEqualTo(GREEN);
        BufferedImage fuel = readPng(SPRITES + "container/brewing_stand/fuel_length.png");
        assertThat(fuel.getWidth()).isEqualTo(18);
        assertThat(fuel.getHeight()).isEqualTo(4);
        assertThat(fuel.getRGB(0, 0)).isEqualTo(BLUE);
        BufferedImage outOfStock = readPng(SPRITES + "container/villager/out_of_stock.png");
        assertThat(outOfStock.getWidth()).isEqualTo(28);
        assertThat(outOfStock.getHeight()).isEqualTo(21);
        assertThat(outOfStock.getRGB(0, 0)).isEqualTo(YELLOW);
        BufferedImage tradeArrow = readPng(SPRITES + "container/villager/trade_arrow.png");
        assertThat(tradeArrow.getWidth()).isEqualTo(10);
        assertThat(tradeArrow.getHeight()).isEqualTo(9);
        assertThat(tradeArrow.getRGB(0, 0)).isEqualTo(MAGENTA);
        BufferedImage slot = readPng(SPRITES + "container/bundle/slot.png");
        assertThat(slot.getWidth()).isEqualTo(18);
        assertThat(slot.getHeight()).isEqualTo(20);
        assertThat(slot.getRGB(0, 0)).isEqualTo(CYAN);
        assertThat(exists(SPRITES + "container/bundle/blocked_slot.png")).isTrue();
    }

    @Test
    void preservesExistingVillagerTextureWhenMigrating() throws IOException {
        writePack(15);
        BufferedImage oldImg = image(512, 256);
        fill(oldImg, 0, 0, 10, 10, RED);
        writePng(VILLAGER2, oldImg);
        BufferedImage existingImg = image(512, 256);
        fill(existingImg, 0, 0, 10, 10, BLUE);
        writePng(VILLAGER, existingImg);
        byte[] existingBytes = readBytes(VILLAGER);

        List<String> warnings = upgrade(16);

        assertThat(warnings).noneMatch(w -> w.contains(VILLAGER2));
        assertThat(exists(VILLAGER2)).isFalse();
        assertThat(readBytes(VILLAGER)).isEqualTo(existingBytes);
        assertThat(readPng(VILLAGER).getRGB(0, 0)).isEqualTo(BLUE);
    }

    @Test
    void slicesWidgetSheetsAndWideSliderHandle() throws IOException {
        writePack(15);
        BufferedImage widgets = image(256, 256);
        fill(widgets, 182, 24, 15, 15, RED);
        writePng(GUI + "widgets.png", widgets);
        writePng(GUI + "icons.png", image(256, 256));
        writePng(GUI + "checkbox.png", image(64, 64));
        writePng(GUI + "tab_button.png", image(256, 256));
        BufferedImage slider = image(256, 256);
        fill(slider, 0, 40, 200, 20, RED);
        writePng(GUI + "slider.png", slider);
        writePng(GUI + "bars.png", image(256, 256));
        writePng(GUI + "advancements/widgets.png", image(256, 256));
        writePng(GUI + "advancements/tabs.png", image(256, 256));
        writePng(GUI + "container/creative_inventory/tabs.png", image(256, 256));
        writePng(GUI + "container/bundle.png", image(128, 128));
        writePng("assets/realms/textures/gui/realms/cross_icon.png", image(14, 28));
        writePng("assets/realms/textures/gui/realms/slot_frame.png", image(80, 80));

        List<String> warnings = upgrade(16);

        assertThat(warnings).noneMatch(w -> w.contains("widgets.png") || w.contains("slider.png")
                || w.contains("bundle.png") || w.contains("cross_icon.png") || w.contains("slot_frame.png"));
        for (String sheet : new String[] {
                GUI + "widgets.png",
                GUI + "icons.png",
                GUI + "checkbox.png",
                GUI + "tab_button.png",
                GUI + "slider.png",
                GUI + "bars.png",
                GUI + "advancements/widgets.png",
                GUI + "advancements/tabs.png",
                GUI + "container/creative_inventory/tabs.png",
                GUI + "container/bundle.png",
                "assets/realms/textures/gui/realms/cross_icon.png",
                "assets/realms/textures/gui/realms/slot_frame.png"}) {
            assertThat(exists(sheet)).as(sheet).isFalse();
            assertThat(exists(sheet + ".mcmeta")).as(sheet + ".mcmeta").isFalse();
        }
        for (String sprite : new String[] {
                "hud/hotbar.png", "widget/button.png", "widget/locked_button.png", "widget/checkbox.png",
                "widget/tab.png", "widget/slider.png", "widget/slider_handle.png", "icon/draft_report.png",
                "icon/ping_1.png", "icon/ping_unknown.png", "server_list/pinging_1.png",
                "server_list/incompatible.png", "hud/heart/absorbing_full_blinking.png",
                "hud/heart/frozen_half_blinking.png", "boss_bar/pink_background.png",
                "advancements/box_obtained.png", "container/creative_inventory/tab_top_unselected_1.png",
                "container/bundle/slot.png", "widget/cross_button.png", "widget/slot_frame.png"}) {
            assertThat(exists(SPRITES + sprite)).as(sprite).isTrue();
        }
        BufferedImage report = readPng(SPRITES + "icon/draft_report.png");
        assertThat(report.getWidth()).isEqualTo(15);
        assertThat(report.getHeight()).isEqualTo(15);
        assertThat(report.getRGB(0, 0)).isEqualTo(RED);
        BufferedImage handle = readPng(SPRITES + "widget/slider_handle.png");
        assertThat(handle.getWidth()).isEqualTo(200);
        assertThat(handle.getHeight()).isEqualTo(20);
        assertThat(handle.getRGB(0, 0)).isEqualTo(RED);
        Map<String, Object> scaling = JsonAccess.object(
                JsonAccess.object(readJson(SPRITES + "widget/slider_handle.png.mcmeta"), "gui"), "scaling");
        assertThat(JsonAccess.integer(scaling, "width", -1)).isEqualTo(200);
        assertThat(JsonAccess.integer(scaling, "height", -1)).isEqualTo(20);
        assertThat(JsonAccess.integer(scaling, "border", -1)).isEqualTo(3);
    }

    @Test
    void keepsLegacyGuiSheetWhenAnimationSidecarBlocksSplit() throws IOException {
        writePack(15);
        String widgets = GUI + "widgets.png";
        writePng(widgets, image(256, 256));
        writeText(widgets + ".mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade(16);

        assertThat(warnings).anyMatch(w -> w.contains("widgets.png"));
        assertThat(exists(widgets)).isTrue();
        assertThat(exists(widgets + ".mcmeta")).isTrue();
        assertThat(exists(SPRITES + "widget/button.png")).isFalse();
        assertThat(exists(SPRITES + "hud/hotbar.png")).isFalse();
    }

    // ------------------------------------------------------------------ format 17

    private static final String HANDLE = SPRITES + "widget/slider_handle.png";
    private static final String HANDLE_HIGHLIGHTED = SPRITES + "widget/slider_handle_highlighted.png";

    @Test
    void migratesSliderSheetToCompactHandleForFormat17() throws IOException {
        writePack(15);
        BufferedImage sliderSheet = image(256, 256);
        fill(sliderSheet, 0, 40, 4, 20, BLUE);
        fill(sliderSheet, 4, 40, 192, 20, RED);
        fill(sliderSheet, 196, 40, 4, 20, YELLOW);
        writePng(GUI + "slider.png", sliderSheet);

        List<String> warnings = upgrade(17);

        assertThat(warnings).noneMatch(w -> w.contains("slider"));
        BufferedImage handle = readPng(HANDLE);
        assertThat(handle.getWidth()).isEqualTo(8);
        assertThat(handle.getHeight()).isEqualTo(20);
        assertThat(handle.getRGB(0, 0)).isEqualTo(BLUE);
        assertThat(handle.getRGB(3, 0)).isEqualTo(BLUE);
        assertThat(handle.getRGB(4, 0)).isEqualTo(YELLOW);
        assertThat(handle.getRGB(7, 0)).isEqualTo(YELLOW);
        Map<String, Object> scaling = JsonAccess.object(
                JsonAccess.object(readJson(HANDLE + ".mcmeta"), "gui"), "scaling");
        assertThat(JsonAccess.integer(scaling, "width", -1)).isEqualTo(8);
        assertThat(JsonAccess.integer(scaling, "height", -1)).isEqualTo(20);
        Map<String, Object> border = JsonAccess.object(scaling, "border");
        assertThat(JsonAccess.integer(border, "left", -1)).isEqualTo(2);
        assertThat(JsonAccess.integer(border, "top", -1)).isEqualTo(2);
        assertThat(JsonAccess.integer(border, "right", -1)).isEqualTo(2);
        assertThat(JsonAccess.integer(border, "bottom", -1)).isEqualTo(3);
    }

    @Test
    void compactsWideHandlesAndLeavesCompactOrForeignHandlesUntouched() throws IOException {
        writePack(16);
        BufferedImage wideHandle = image(200, 20);
        fill(wideHandle, 0, 0, 4, 20, MAGENTA);
        fill(wideHandle, 4, 0, 192, 20, GRAY);
        fill(wideHandle, 196, 0, 4, 20, CYAN);
        writePng(HANDLE, wideHandle);
        writeText(HANDLE + ".mcmeta",
                "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":200,\"height\":20,\"border\":3}}}");
        BufferedImage compact = image(8, 20);
        fill(compact, 0, 0, 8, 20, BLACK);
        writePng(HANDLE_HIGHLIGHTED, compact);
        String customHandle = "assets/custom_mod/textures/gui/sprites/widget/slider_handle.png";
        BufferedImage customWide = image(200, 20);
        fill(customWide, 0, 0, 200, 20, PINK);
        writePng(customHandle, customWide);
        String nonAsset = "other/dir/textures/gui/sprites/widget/slider_handle.png";
        BufferedImage nonAssetWide = image(200, 20);
        fill(nonAssetWide, 0, 0, 200, 20, PINK);
        writePng(nonAsset, nonAssetWide);

        List<String> warnings = upgrade(17);

        assertThat(warnings).noneMatch(w -> w.contains("slider_handle"));
        BufferedImage handle = readPng(HANDLE);
        assertThat(handle.getWidth()).isEqualTo(8);
        assertThat(handle.getHeight()).isEqualTo(20);
        assertThat(handle.getRGB(0, 0)).isEqualTo(MAGENTA);
        assertThat(handle.getRGB(4, 0)).isEqualTo(CYAN);
        Map<String, Object> scaling = JsonAccess.object(
                JsonAccess.object(readJson(HANDLE + ".mcmeta"), "gui"), "scaling");
        assertThat(JsonAccess.integer(scaling, "width", -1)).isEqualTo(8);
        assertThat(JsonAccess.integer(scaling, "height", -1)).isEqualTo(20);
        Map<String, Object> border = JsonAccess.object(scaling, "border");
        assertThat(JsonAccess.integer(border, "left", -1)).isEqualTo(2);
        assertThat(JsonAccess.integer(border, "top", -1)).isEqualTo(2);
        assertThat(JsonAccess.integer(border, "right", -1)).isEqualTo(2);
        assertThat(JsonAccess.integer(border, "bottom", -1)).isEqualTo(3);
        BufferedImage highlighted = readPng(HANDLE_HIGHLIGHTED);
        assertThat(highlighted.getWidth()).isEqualTo(8);
        assertThat(highlighted.getHeight()).isEqualTo(20);
        assertThat(highlighted.getRGB(0, 0)).isEqualTo(BLACK);
        BufferedImage custom = readPng(customHandle);
        assertThat(custom.getWidth()).isEqualTo(200);
        assertThat(custom.getHeight()).isEqualTo(20);
        assertThat(custom.getRGB(0, 0)).isEqualTo(PINK);
        BufferedImage nonAssetImage = readPng(nonAsset);
        assertThat(nonAssetImage.getWidth()).isEqualTo(200);
        assertThat(nonAssetImage.getHeight()).isEqualTo(20);
        assertThat(nonAssetImage.getRGB(0, 0)).isEqualTo(PINK);
    }

    @Test
    void supportsHdScalingWhenCompactingWideHandle() throws IOException {
        writePack(16);
        BufferedImage wideHandle = image(400, 40);
        fill(wideHandle, 0, 0, 8, 40, GREEN);
        fill(wideHandle, 8, 0, 384, 40, DARK_GRAY);
        fill(wideHandle, 392, 0, 8, 40, ORANGE);
        writePng(HANDLE, wideHandle);

        upgrade(17);

        BufferedImage handle = readPng(HANDLE);
        assertThat(handle.getWidth()).isEqualTo(16);
        assertThat(handle.getHeight()).isEqualTo(40);
        assertThat(handle.getRGB(0, 0)).isEqualTo(GREEN);
        assertThat(handle.getRGB(8, 0)).isEqualTo(ORANGE);
        Map<String, Object> scaling = JsonAccess.object(
                JsonAccess.object(readJson(HANDLE + ".mcmeta"), "gui"), "scaling");
        assertThat(JsonAccess.integer(scaling, "width", -1)).isEqualTo(8);
        assertThat(JsonAccess.integer(scaling, "height", -1)).isEqualTo(20);
    }

    @Test
    void migratesSliderSheetAndCopiesTextureAssetsWhenUpgrading15To18() throws IOException {
        writePack(15);
        BufferedImage sliderSheet = image(256, 256);
        fill(sliderSheet, 0, 40, 4, 20, BLUE);
        fill(sliderSheet, 4, 40, 192, 20, RED);
        fill(sliderSheet, 196, 40, 4, 20, YELLOW);
        writePng(GUI + "slider.png", sliderSheet);
        BufferedImage checkmark = image(16, 16);
        fill(checkmark, 0, 0, 16, 16, RED);
        writePng(GUI + "checkmark.png", checkmark);
        BufferedImage villager2 = image(512, 256);
        fill(villager2, 0, 0, 16, 16, BLUE);
        fill(villager2, 311, 0, 28, 21, YELLOW);
        writePng(VILLAGER2, villager2);

        List<String> warnings = upgrade(18);

        assertThat(warnings).noneMatch(w -> w.contains("checkmark.png") || w.contains("villager2.png"));
        BufferedImage handle = readPng(HANDLE);
        assertThat(handle.getWidth()).isEqualTo(8);
        assertThat(handle.getHeight()).isEqualTo(20);
        assertThat(handle.getRGB(0, 0)).isEqualTo(BLUE);
        assertThat(handle.getRGB(4, 0)).isEqualTo(YELLOW);
        Map<String, Object> scaling = JsonAccess.object(
                JsonAccess.object(readJson(HANDLE + ".mcmeta"), "gui"), "scaling");
        assertThat(JsonAccess.integer(scaling, "width", -1)).isEqualTo(8);
        assertThat(JsonAccess.integer(scaling, "height", -1)).isEqualTo(20);
        assertThat(readPng(SPRITES + "icon/checkmark.png").getRGB(0, 0)).isEqualTo(RED);
        assertThat(readPng(VILLAGER).getRGB(0, 0)).isEqualTo(BLUE);
    }

    @Test
    void compactsWideHandleAndPreservesBlurWhenUpgrading16To18() throws IOException {
        writePack(16);
        BufferedImage wideHandle = image(200, 20);
        fill(wideHandle, 0, 0, 4, 20, MAGENTA);
        fill(wideHandle, 4, 0, 192, 20, GRAY);
        fill(wideHandle, 196, 0, 4, 20, CYAN);
        writePng(HANDLE, wideHandle);
        writeText(HANDLE + ".mcmeta",
                "{\"texture\":{\"blur\":true},\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":200,\"height\":20,\"border\":3}}}");

        upgrade(18);

        BufferedImage handle = readPng(HANDLE);
        assertThat(handle.getWidth()).isEqualTo(8);
        assertThat(handle.getHeight()).isEqualTo(20);
        assertThat(handle.getRGB(0, 0)).isEqualTo(MAGENTA);
        assertThat(handle.getRGB(4, 0)).isEqualTo(CYAN);
        Map<String, Object> meta = readJson(HANDLE + ".mcmeta");
        assertThat(JsonAccess.object(meta, "texture")).containsEntry("blur", Boolean.TRUE);
        Map<String, Object> scaling = JsonAccess.object(JsonAccess.object(meta, "gui"), "scaling");
        assertThat(JsonAccess.integer(scaling, "width", -1)).isEqualTo(8);
        assertThat(JsonAccess.integer(scaling, "height", -1)).isEqualTo(20);
    }

    @Test
    void upgrading17To18DoesNotBackfillOlderAssets() throws IOException {
        writePack(17);
        BufferedImage sliderSheet = image(256, 256);
        fill(sliderSheet, 0, 40, 200, 20, BLUE);
        writePng(GUI + "slider.png", sliderSheet);
        BufferedImage checkmark = image(16, 16);
        fill(checkmark, 0, 0, 16, 16, GREEN);
        writePng(GUI + "checkmark.png", checkmark);
        BufferedImage villager2 = image(512, 256);
        fill(villager2, 311, 0, 28, 21, YELLOW);
        writePng(VILLAGER2, villager2);
        BufferedImage wideHandle = image(200, 20);
        fill(wideHandle, 0, 0, 200, 20, RED);
        writePng(HANDLE_HIGHLIGHTED, wideHandle);

        upgrade(18);

        assertThat(exists(HANDLE)).isFalse();
        assertThat(exists(SPRITES + "icon/checkmark.png")).isFalse();
        assertThat(exists(VILLAGER)).isFalse();
        assertThat(readPng(GUI + "checkmark.png").getRGB(0, 0)).isEqualTo(GREEN);
        assertThat(exists(VILLAGER2)).isTrue();
        BufferedImage retained = readPng(HANDLE_HIGHLIGHTED);
        assertThat(retained.getWidth()).isEqualTo(200);
        assertThat(retained.getHeight()).isEqualTo(20);
        assertThat(retained.getRGB(0, 0)).isEqualTo(RED);
    }

    // ------------------------------------------------------------------ creative tabs

    private static final String TABS = GUI + "container/creative_inventory/tabs.png";
    private static final String TAB_SPRITES = SPRITES + "container/creative_inventory/";

    @Test
    void migratesOld28PixelTabsAndRegistersCustomNamespaceAtlasTextures() throws IOException {
        writePack(11);
        writePng(TABS, sampleTabs(1));
        writePng(TEXTURES + "block/stone.png", 16, 16);
        writePng("assets/custom_mod/textures/entity/bell/bell_body.png", 16, 16);
        writeText("assets/custom_mod/models/item/bell.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"minecraft:block/stone\",\"layer0\":\"custom_mod:entity/bell/bell_body\"}}");

        upgrade(97, 1);

        assertThat(exists(TABS)).isFalse();
        BufferedImage tab1 = readPng(TAB_SPRITES + "tab_top_unselected_1.png");
        assertThat(tab1.getWidth()).isEqualTo(26);
        assertThat(alpha(tab1.getRGB(0, 16))).isGreaterThan(0);
        assertThat(alpha(tab1.getRGB(25, 16))).isGreaterThan(0);
        BufferedImage tab7 = readPng(TAB_SPRITES + "tab_top_unselected_7.png");
        assertThat(tab7.getWidth()).isEqualTo(26);
        assertThat(alpha(tab7.getRGB(0, 16))).isGreaterThan(0);
        assertThat(alpha(tab7.getRGB(25, 16))).isGreaterThan(0);
        BufferedImage scroller = readPng(TAB_SPRITES + "scroller.png");
        assertThat(scroller.getWidth()).isEqualTo(12);
        assertThat(scroller.getHeight()).isEqualTo(15);
        assertThat(alpha(scroller.getRGB(3, 5))).isGreaterThan(0);
        String atlas = readText(MINECRAFT + "atlases/blocks.json");
        assertThat(atlas).contains("custom_mod:entity/bell/bell_body");
        assertThat(atlas).doesNotContain("block/stone");
    }

    @Test
    void retainsAlready26PixelTabs() throws IOException {
        writePack(11);
        BufferedImage image = image(256, 256);
        for (int col = 0; col < 7; col++) {
            fill(image, col * 26, 0, 26, 32, RED);
        }
        writePng(TABS, image);

        upgrade(97, 1);

        assertThat(exists(TABS)).isFalse();
        for (int col = 1; col <= 7; col++) {
            BufferedImage tab = readPng(TAB_SPRITES + "tab_top_unselected_" + col + ".png");
            assertThat(tab.getWidth()).isEqualTo(26);
            assertThat(tab.getHeight()).isEqualTo(32);
        }
        BufferedImage tab1 = readPng(TAB_SPRITES + "tab_top_unselected_1.png");
        assertThat(alpha(tab1.getRGB(0, 16))).isGreaterThan(0);
        assertThat(alpha(tab1.getRGB(25, 16))).isGreaterThan(0);
    }

    @Test
    void supportsHdScalingTabs() throws IOException {
        writePack(11);
        writePng(TABS, sampleTabs(2));

        upgrade(97, 1);

        int scale = 2;
        assertThat(exists(TABS)).isFalse();
        BufferedImage tab1 = readPng(TAB_SPRITES + "tab_top_unselected_1.png");
        assertThat(tab1.getWidth()).isEqualTo(26 * scale);
        assertThat(tab1.getHeight()).isEqualTo(32 * scale);
        assertThat(alpha(tab1.getRGB(0, 16 * scale))).isGreaterThan(0);
        assertThat(alpha(tab1.getRGB(26 * scale - 1, 16 * scale))).isGreaterThan(0);
        BufferedImage tab7 = readPng(TAB_SPRITES + "tab_top_unselected_7.png");
        assertThat(tab7.getWidth()).isEqualTo(26 * scale);
        assertThat(alpha(tab7.getRGB(0, 16 * scale))).isGreaterThan(0);
        assertThat(alpha(tab7.getRGB(26 * scale - 1, 16 * scale))).isGreaterThan(0);
    }

    // ------------------------------------------------------------------ title logo

    private static final String LOGO = GUI + "title/minecraft.png";
    private static final String EASTER_EGG = GUI + "title/minceraft.png";
    private static final String EDITION = GUI + "title/edition.png";

    @Test
    void migratesStandardLogoWithSymmetricCropAndEasterEgg() throws IOException {
        writePack(13);
        writePng(LOGO, legacyLogo(1));

        List<String> warnings = upgrade(97, 1);

        BufferedImage logo = readPng(LOGO);
        assertThat(logo.getWidth()).isEqualTo(256);
        assertThat(logo.getHeight()).isEqualTo(64);
        assertThat(logo.getRGB(0, 20)).isEqualTo(RED);
        assertThat(logo.getRGB(145, 20)).isEqualTo(RED);
        assertThat(logo.getRGB(146, 20)).isEqualTo(BLUE);
        assertThat(logo.getRGB(255, 20)).isEqualTo(BLUE);
        assertThat(exists(EASTER_EGG)).isTrue();
        BufferedImage easter = readPng(EASTER_EGG);
        assertThat(easter.getWidth()).isEqualTo(256);
        assertThat(easter.getHeight()).isEqualTo(64);
        assertThat(warnings).noneMatch(w -> w.contains(LOGO));
    }

    @Test
    void supportsHdScalingLogo() throws IOException {
        int scale = 8;
        writePack(13);
        writePng(LOGO, legacyLogo(scale));

        upgrade(97, 1);

        BufferedImage logo = readPng(LOGO);
        assertThat(logo.getWidth()).isEqualTo(2048);
        assertThat(logo.getHeight()).isEqualTo(512);
        assertThat(logo.getRGB(0, 20 * scale)).isEqualTo(RED);
        assertThat(logo.getRGB(2047, 20 * scale)).isEqualTo(BLUE);
    }

    @Test
    void retainsAlreadyMigratedLogoAndCentersEditionImage() throws IOException {
        writePack(13);
        BufferedImage logo = image(256, 64);
        logo.setRGB(10, 10, 0xFF123456);
        writePng(LOGO, logo);
        byte[] originalLogo = readBytes(LOGO);
        BufferedImage edition = image(128, 16);
        fill(edition, 0, 0, 98, 14, GREEN);
        writePng(EDITION, edition);

        upgrade(97, 1);

        assertThat(readBytes(LOGO)).isEqualTo(originalLogo);
        assertThat(readPng(LOGO).getWidth()).isEqualTo(256);
        assertThat(readPng(LOGO).getHeight()).isEqualTo(64);
        assertThat(readPng(LOGO).getRGB(10, 10)).isEqualTo(0xFF123456);
        BufferedImage outEdition = readPng(EDITION);
        assertThat(outEdition.getWidth()).isEqualTo(128);
        assertThat(outEdition.getHeight()).isEqualTo(16);
        assertThat(alpha(outEdition.getRGB(0, 7))).isZero();
        assertThat(alpha(outEdition.getRGB(15, 7))).isGreaterThan(0);
    }

    @Test
    void retainsMalformedNonSquareLogoWithWarning() throws IOException {
        writePack(13);
        writePng(LOGO, image(300, 200));
        byte[] original = readBytes(LOGO);

        List<String> warnings = upgrade(97, 1);

        assertThat(warnings).anyMatch(w -> w.contains(LOGO));
        assertThat(readBytes(LOGO)).isEqualTo(original);
        assertThat(readPng(LOGO).getWidth()).isEqualTo(300);
        assertThat(readPng(LOGO).getHeight()).isEqualTo(200);
    }

    // ------------------------------------------------------------------ walls

    private static final String WALL = MINECRAFT + "blockstates/cobblestone_wall.json";
    private static final String MODERN_WALL = MINECRAFT + "blockstates/polished_blackstone_wall.json";
    private static final String FENCE = MINECRAFT + "blockstates/oak_fence.json";
    private static final String REAL_115 = "{\n"
            + "    \"multipart\": [\n"
            + "        {   \"when\": { \"up\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_post\" }\n"
            + "        },\n"
            + "        {   \"when\": { \"north\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"uvlock\": true }\n"
            + "        },\n"
            + "        {   \"when\": { \"east\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"y\": 90, \"uvlock\": true }\n"
            + "        },\n"
            + "        {   \"when\": { \"south\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"y\": 180, \"uvlock\": true }\n"
            + "        },\n"
            + "        {   \"when\": { \"west\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"y\": 270, \"uvlock\": true }\n"
            + "        }\n"
            + "    ]\n"
            + "}\n";

    @Test
    void migratesMultipartBooleanSidesToLowTallOrNone() throws IOException {
        writePack(5);
        writeText(WALL, "{\"multipart\":["
                + "{\"when\":{\"up\":\"true\"},\"apply\":{\"model\":\"block/cobblestone_wall_post\"}},"
                + "{\"when\":{\"north\":\"true\"},\"apply\":{\"model\":\"block/cobblestone_wall_side\",\"uvlock\":true}},"
                + "{\"when\":{\"east\":\"false\"},\"apply\":{\"model\":\"block/cobblestone_wall_side\",\"y\":90}}]}");

        List<String> warnings = upgrade(97, 1);

        String result = readText(WALL);
        assertThat(result).contains("\"up\": \"true\"")
                .contains("\"north\": \"low|tall\"")
                .contains("\"east\": \"none\"")
                .doesNotContain("\"north\": \"true\"");
        assertThat(warnings).noneMatch(w -> w.contains(WALL));
    }

    @Test
    void leavesModernWallsAndFencesUntouched() throws IOException {
        writePack(5);
        String modernSource = "{\"multipart\":[{\"when\":{\"north\":\"low\",\"up\":\"true\"},\"apply\":{\"model\":\"block/a\"}}]}";
        String fenceSource = "{\"multipart\":[{\"when\":{\"north\":\"true\"},\"apply\":{\"model\":\"block/oak_fence_side\"}}]}";
        writeText(MODERN_WALL, modernSource);
        writeText(FENCE, fenceSource);

        List<String> warnings = upgrade(97, 1);

        assertThat(readText(MODERN_WALL)).isEqualTo(modernSource);
        assertThat(readText(FENCE)).isEqualTo(fenceSource);
        assertThat(warnings).noneMatch(w -> w.contains(MODERN_WALL) || w.contains(FENCE));
    }

    @Test
    void expandsBooleanTermsInWallVariantKeysAndUnions() throws IOException {
        writePack(5);
        String unionWall = MINECRAFT + "blockstates/mossy_cobblestone_wall.json";
        writeText(WALL, "{\"variants\":{"
                + "\"north=true,up=true\":{\"model\":\"block/a\"},"
                + "\"north=false,up=false\":{\"model\":\"block/b\"}}}");
        writeText(unionWall, "{\"variants\":{\"north=low|true,east=none\":{\"model\":\"block/a\"}}}");

        upgrade(97, 1);

        String variants = readText(WALL);
        assertThat(variants).contains("\"north=low,up=true\"")
                .contains("\"north=tall,up=true\"")
                .contains("\"north=none,up=false\"")
                .doesNotContain("north=true");
        String union = readText(unionWall);
        assertThat(union).contains("\"north=low,east=none\"")
                .contains("\"north=tall,east=none\"")
                .doesNotContain("|");
    }

    @Test
    void retainsUnknownConditionValueAndMalformedWallWithWarnings() throws IOException {
        writePack(5);
        String unknownSource = "{\"multipart\":[{\"when\":{\"north\":\"lowest\"},\"apply\":{\"model\":\"block/a\"}}]}";
        String malformedSource = "{\"multipart\":{\"when\":{\"north\":\"true\"}}}";
        writeText(WALL, unknownSource);
        writeText(MODERN_WALL, malformedSource);

        List<String> warnings = upgrade(97, 1);

        assertThat(readText(WALL)).isEqualTo(unknownSource);
        assertThat(readText(MODERN_WALL)).isEqualTo(malformedSource);
        assertThat(warnings).anyMatch(w -> w.contains(WALL));
        assertThat(warnings).anyMatch(w -> w.contains(MODERN_WALL));
    }

    @Test
    void migratesReal115WallAndProducesBothHeightCondition() throws IOException {
        writePack(5);
        writeText(WALL, REAL_115);

        List<String> warnings = upgrade(97, 1);

        String result = readText(WALL);
        assertThat(result).contains("\"north\": \"low|tall\"")
                .contains("\"east\": \"low|tall\"")
                .contains("\"south\": \"low|tall\"")
                .contains("\"west\": \"low|tall\"")
                .contains("\"up\": \"true\"");
        assertThat(warnings).noneMatch(w -> w.contains(WALL));
        Map<String, Object> state = Json.parseObject(result);
        List<Object> parts = JsonAccess.array(state, "multipart");
        Map<String, Object> when = JsonAccess.object(JsonAccess.object(parts.get(1)), "when");
        String north = (String) when.get("north");
        assertThat(Arrays.asList(north.split("\\|", -1)))
                .containsExactly("low", "tall")
                .doesNotContain("none");
    }

    // ------------------------------------------------------------------ helpers

    private void writeUnicodeFontInputs(int failingGray) throws IOException {
        writeText(DEFAULT_FONT, "{\n"
                + "  \"providers\": [\n"
                + "    {\"type\": \"legacy_unicode\", \"sizes\": \"minecraft:font/glyph_sizes.bin\", \"template\": \"minecraft:font/unicode_page_%s.png\"}\n"
                + "  ]\n"
                + "}\n");
        byte[] sizes = new byte[65536];
        sizes[0x41] = 0x55;
        writeBytes(FONT_SIZES, sizes);
        writeGrayPage(PAGE_00, 16 + 5, 4 * 16, failingGray);
        writeGrayPage(PAGE_01, -1, -1, 0);
    }

    private void writeGrayPage(String relative, int failX, int failY, int gray) throws IOException {
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < 256; y++) {
            for (int x = 0; x < 256; x++) {
                image.setRGB(x, y, failX == x && failY == y && gray > 0
                        ? (0xFF000000 | (gray << 16) | (gray << 8) | gray)
                        : 0xFFFFFFFF);
            }
        }
        writePng(relative, image);
    }

    private static BufferedImage sampleTabs(int scale) {
        BufferedImage image = image(256 * scale, 256 * scale);
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 7; col++) {
                fill(image, col * 28 * scale, row * 32 * scale, 28 * scale, 32 * scale, 0xFF808080);
            }
        }
        fill(image, 232 * scale, 0, 12 * scale, 15 * scale, 0xFFC8C8C8);
        return image;
    }

    private static BufferedImage legacyLogo(int scale) {
        BufferedImage image = image(256 * scale, 256 * scale);
        fill(image, 0, 0, 155 * scale, 44 * scale, RED);
        fill(image, 0, 45 * scale, 119 * scale, 44 * scale, BLUE);
        return image;
    }


    private static BufferedImage image(int width, int height) {
        return new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    }

    private static void fill(BufferedImage image, int startX, int startY, int width, int height, int argb) {
        for (int y = startY; y < startY + height; y++) {
            for (int x = startX; x < startX + width; x++) {
                image.setRGB(x, y, argb);
            }
        }
    }

    private static int alpha(int argb) {
        return (argb >>> 24) & 0xFF;
    }
}
