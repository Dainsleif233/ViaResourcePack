package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 旧版资源包（无 pack.mcmeta 的贴图包/图集包）到现代资源包的可观察行为。
 */
class LegacyTexturePackBehaviorTest extends PackUpgradeFixture {

    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;
    private static final String BLOCKS = "assets/minecraft/textures/block/";

    @Test
    void unstitchesAtlasPreservesLooseOverrideConvertsTxtAnimationAndMigratesUnknownPaths() throws IOException {
        BufferedImage terrain = image(256, 256);
        fill(terrain, 16, 0, 16, 16, 0xFF777777); // stone tile (1, 0)
        fill(terrain, 32, 0, 16, 16, 0xFF8B5A2B); // dirt tile (2, 0)
        writePng("terrain.png", terrain);
        writeText("pack.txt", "Classic test pack");

        BufferedImage villager = image(16, 16);
        fill(villager, 0, 0, 16, 16, 0xFFAA0000);
        writePng("mob/villager.png", villager);

        BufferedImage looseStone = image(16, 16);
        fill(looseStone, 0, 0, 16, 16, 0xFF123456);
        writePng("textures/blocks/stone.png", looseStone);

        BufferedImage dirtStrip = image(16, 32);
        fill(dirtStrip, 0, 0, 16, 16, 0xFF111111);
        fill(dirtStrip, 0, 16, 16, 16, 0xFF222222);
        writePng("textures/blocks/dirt.png", dirtStrip);
        writeText("textures/blocks/dirt.txt", "0,1*4\n");

        PackInput detected = PackInput.inspect(temp, false);
        assertThat(detected.format()).isEqualTo(PackFormatHistory.ATLAS_TEXTURES);

        List<String> warnings = upgrade(4);

        assertThat(warnings).anyMatch(w -> w.contains("mob/villager.png"));
        assertThat(warnings).anyMatch(w -> w.contains("terrain.png"));

        BufferedImage outStone = readPng(BLOCKS + "stone.png");
        assertThat(outStone.getRGB(0, 0)).isEqualTo(0xFF123456);

        BufferedImage outDirt = readPng(BLOCKS + "dirt.png");
        assertThat(outDirt.getWidth()).isEqualTo(16);
        assertThat(outDirt.getHeight()).isEqualTo(32);
        assertThat(outDirt.getRGB(0, 0)).isEqualTo(0xFF111111);
        assertThat(outDirt.getRGB(0, 16)).isEqualTo(0xFF222222);
        Map<String, Object> animation = Json.parseObject(readText(BLOCKS + "dirt.png.mcmeta"));
        assertThat(animation).containsKey("animation");

        assertThat(exists("terrain.png")).isFalse();
        assertThat(exists("pack.txt")).isFalse();
        assertThat(exists("textures/blocks/dirt.txt")).isFalse();
        assertThat(exists("mob/villager.png")).isFalse();

        Map<String, Object> pack = JsonAccess.object(readJson("pack.mcmeta"), "pack");
        assertThat(pack.get("description")).isEqualTo("Classic test pack");
        assertThat(((Number) pack.get("pack_format")).intValue()).isEqualTo(4);
    }

    @Test
    void detectsLooseTexturePackWithoutAtlas() throws IOException {
        writeText("pack.txt", "1.5 loose pack");
        BufferedImage stone = image(16, 16);
        fill(stone, 0, 0, 16, 16, 0xFFAAAAAA);
        writePng("textures/blocks/stone.png", stone);

        PackInput detected = PackInput.inspect(temp, false);

        assertThat(detected.format()).isEqualTo(PackFormatHistory.LOOSE_TEXTURES);
    }

    @Test
    void retainsUnreadablePackTxtAndFallsBackToDefaultDescription() throws IOException {
        BufferedImage stone = image(16, 16);
        fill(stone, 0, 0, 16, 16, 0xFFAAAAAA);
        writePng("textures/blocks/stone.png", stone);
        StringBuilder oversized = new StringBuilder();
        for (int i = 0; i < 70 * 1024; i++) {
            oversized.append('x');
        }
        writeText("pack.txt", oversized.toString());

        List<String> warnings = upgrade(1);

        assertThat(warnings).anyMatch(w -> w.contains("pack.txt"));
        assertThat(exists("pack.txt")).isTrue();
        Map<String, Object> pack = JsonAccess.object(readJson("pack.mcmeta"), "pack");
        assertThat(pack.get("description")).isEqualTo("Converted legacy texture pack");
    }

    @Test
    void migratesDeclaredLegacyTexturePathsAndRemovesUnusedAssets() throws IOException {
        writeText("pack.txt", "Path pack");
        BufferedImage armor = image(64, 32);
        fill(armor, 0, 0, 64, 32, RED);
        writePng("armor/chain_1.png", armor);
        writeText("armor/chain_1.png.mcmeta", "{\"animation\":{}}");
        BufferedImage achievement = image(16, 16);
        fill(achievement, 0, 0, 16, 16, BLUE);
        writePng("achievement/bg.png", achievement);
        BufferedImage moon = image(32, 32);
        fill(moon, 0, 0, 32, 32, GREEN);
        writePng("environment/moon.png", moon);

        List<String> warnings = upgrade(1);

        String armorTarget = "assets/minecraft/textures/models/armor/chainmail_layer_1.png";
        assertThat(readPng(armorTarget).getRGB(0, 0)).isEqualTo(RED);
        assertThat(exists(armorTarget + ".mcmeta")).isTrue();
        assertThat(exists("armor/chain_1.png")).isFalse();
        assertThat(exists("armor/chain_1.png.mcmeta")).isFalse();
        assertThat(readPng("assets/minecraft/textures/gui/achievement/achievement_background.png").getRGB(0, 0))
                .isEqualTo(BLUE);
        assertThat(exists("achievement/bg.png")).isFalse();
        assertThat(exists("environment/moon.png")).isFalse();
        assertThat(exists("assets/minecraft/textures/environment/moon.png")).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("environment/moon.png"));
        assertUpgradedFormat(1, 0);
    }

    @Test
    void migratesAllGlyphFontPagesToUnicodePageTextures() throws IOException {
        writeText("pack.txt", "Font pack");
        writeBytes("font/glyph_sizes.bin", new byte[1 << 16]);
        for (String page : new String[] {"05", "41", "FF"}) {
            BufferedImage tile = image(16, 16);
            fill(tile, 0, 0, 16, 16, GREEN);
            writePng("font/glyph_" + page + ".png", tile);
        }

        List<String> warnings = upgrade(2);

        assertThat(exists("assets/minecraft/font/glyph_sizes.bin")).isTrue();
        for (String page : new String[] {"05", "41", "ff"}) {
            assertThat(readPng("assets/minecraft/textures/font/unicode_page_" + page + ".png").getRGB(0, 0))
                    .isEqualTo(GREEN);
        }
        for (String page : new String[] {"05", "41", "FF"}) {
            assertThat(exists("font/glyph_" + page + ".png")).isFalse();
        }
        assertThat(warnings).noneMatch(w -> w.contains("glyph_05") || w.contains("glyph_41"));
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
}
