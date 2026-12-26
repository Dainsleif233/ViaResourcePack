package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

class LegacyTextureUpgradeTest {

    @TempDir
    Path temp;

    @Test
    void unstitchesAtlasPreservesLooseOverrideConvertsTxtAnimationAndUpgradesToModern() throws IOException {
        // 1. Create a 256x256 terrain.png with distinct colors in tile (1, 0) [stone] and tile (2, 0) [dirt]
        BufferedImage terrain = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fillTile(terrain, 1, 0, 0xFF777777); // stone
        fillTile(terrain, 2, 0, 0xFF8B5A2B); // dirt
        ImageIO.write(terrain, "png", temp.resolve("terrain.png").toFile());
        Files.writeString(temp.resolve("pack.txt"), "Classic test pack");

        // TSV 声明无格式 1 目标的文件：迁移时应删除并警告。
        Files.createDirectories(temp.resolve("mob"));
        BufferedImage villager = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fillTile(villager, 0, 0, 0xFFAA0000);
        ImageIO.write(villager, "png", temp.resolve("mob/villager.png").toFile());

        // Loose override for stone must win over terrain.png tile (1, 0)
        Path blocksDir = temp.resolve("textures/blocks");
        Files.createDirectories(blocksDir);
        BufferedImage looseStone = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fillTile(looseStone, 0, 0, 0xFF123456);
        ImageIO.write(looseStone, "png", blocksDir.resolve("stone.png").toFile());

        // Legacy 1.5 .txt animation for loose dirt (2 frames stacked vertically: 16x32)
        BufferedImage dirtStrip = new BufferedImage(16, 32, BufferedImage.TYPE_INT_ARGB);
        fillTile(dirtStrip, 0, 0, 0xFF111111);
        fillTile(dirtStrip, 0, 1, 0xFF222222);
        ImageIO.write(dirtStrip, "png", blocksDir.resolve("dirt.png").toFile());
        Files.writeString(blocksDir.resolve("dirt.txt"), "0,1*4\n");

        PackInput detected = PackInput.inspect(temp, false);
        assertThat(detected.format()).isEqualTo(PackFormatHistory.ATLAS_TEXTURES);

        List<String> warnings = ResourcePackUpgrader.upgrade(temp, detected, PackFormat.of(4), false);
        assertThat(warnings).isNotEmpty(); // unmapped tiles in blank terrain.png are expected

        // Loose stone override won over terrain.png
        BufferedImage outStone = ImageIO.read(temp.resolve("assets/minecraft/textures/block/stone.png").toFile());
        assertThat(outStone.getRGB(0, 0)).isEqualTo(0xFF123456);

        // Loose dirt + .txt animation migrated to .png.mcmeta
        Path dirtMcmeta = temp.resolve("assets/minecraft/textures/block/dirt.png.mcmeta");
        assertThat(Files.isRegularFile(dirtMcmeta)).isTrue();
        Map<String, Object> anim = Json.parseObject(Files.readString(dirtMcmeta));
        assertThat(anim).containsKey("animation");

        // 图集大图、已消费的 .txt 帧序列规格、成功读取的 pack.txt 与无目标声明文件在新版均无读取方：删除。
        assertThat(temp.resolve("terrain.png")).doesNotExist();
        assertThat(temp.resolve("pack.txt")).doesNotExist();
        assertThat(blocksDir.resolve("dirt.txt")).doesNotExist();
        assertThat(temp.resolve("mob/villager.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("mob/villager.png") && w.contains("removed"));
        assertThat(warnings).anyMatch(w -> w.contains("terrain.png") && w.contains("removed the original atlas image"));

        // pack.mcmeta generated from pack.txt with format 4
        Map<String, Object> meta = Json.parseObject(Files.readString(temp.resolve("pack.mcmeta")));
        @SuppressWarnings("unchecked")
        Map<String, Object> pack = (Map<String, Object>) meta.get("pack");
        assertThat(pack.get("description")).isEqualTo("Classic test pack");
        assertThat(((Number) pack.get("pack_format")).intValue()).isEqualTo(4);
    }

    @Test
    void detectsLoose15TexturePackWithoutAtlas() throws IOException {
        Path blocksDir = temp.resolve("textures/blocks");
        Files.createDirectories(blocksDir);
        Files.writeString(temp.resolve("pack.txt"), "1.5 loose pack");
        BufferedImage stone = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fillTile(stone, 0, 0, 0xFFAAAAAA);
        ImageIO.write(stone, "png", blocksDir.resolve("stone.png").toFile());

        PackInput detected = PackInput.inspect(temp, false);
        assertThat(detected.format()).isEqualTo(PackFormatHistory.LOOSE_TEXTURES);
    }

    @Test
    void retainsUnreadablePackTxtWithDefaultDescription() throws IOException {
        Files.createDirectories(temp.resolve("textures/blocks"));
        BufferedImage stone = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fillTile(stone, 0, 0, 0xFFAAAAAA);
        ImageIO.write(stone, "png", temp.resolve("textures/blocks/stone.png").toFile());
        StringBuilder oversized = new StringBuilder();
        for (int i = 0; i < 70 * 1024; i++) {
            oversized.append('x');
        }
        Files.writeString(temp.resolve("pack.txt"), oversized.toString());

        List<String> warnings = ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(1), false);

        assertThat(warnings).anyMatch(w -> w.contains("pack.txt could not be read"));
        assertThat(temp.resolve("pack.txt")).exists();
        Map<String, Object> meta = Json.parseObject(Files.readString(temp.resolve("pack.mcmeta")));
        @SuppressWarnings("unchecked")
        Map<String, Object> pack = (Map<String, Object>) meta.get("pack");
        assertThat(pack.get("description")).isEqualTo("Converted legacy texture pack");
    }

    @Test
    void migratesAllGlyphFontPagesToUnicodePageTextures() throws IOException {
        Files.writeString(temp.resolve("pack.txt"), "Font pack");
        Files.createDirectories(temp.resolve("font"));
        byte[] widths = new byte[1 << 16];
        Files.write(temp.resolve("font/glyph_sizes.bin"), widths);
        for (String page : new String[] {"05", "41", "FF"}) {
            BufferedImage tile = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            fillTile(tile, 0, 0, 0xFF00FF00);
            ImageIO.write(tile, "png", temp.resolve("font/glyph_" + page + ".png").toFile());
        }

        List<String> warnings = ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(2), false);

        assertThat(temp.resolve("assets/minecraft/font/glyph_sizes.bin")).exists();
        for (String page : new String[] {"05", "41", "ff"}) {
            assertThat(temp.resolve("assets/minecraft/textures/font/unicode_page_" + page + ".png")).exists();
        }
        assertThat(temp.resolve("font/glyph_05.png")).doesNotExist();
        // 补齐后的纯数字页码同样命中声明：不再落入无法核验清单。
        assertThat(warnings).noneMatch(w -> w.contains("glyph_05"));
        assertThat(warnings).noneMatch(w -> w.contains("glyph_41"));
    }

    private static void fillTile(BufferedImage image, int tileX, int tileY, int argb) {
        int startX = tileX * 16;
        int startY = tileY * 16;
        for (int y = startY; y < startY + 16; y++) {
            for (int x = startX; x < startX + 16; x++) {
                image.setRGB(x, y, argb);
            }
        }
    }
}
