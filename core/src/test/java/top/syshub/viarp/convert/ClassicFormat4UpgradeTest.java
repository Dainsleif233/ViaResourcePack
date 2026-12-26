package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class ClassicFormat4UpgradeTest {

    private static final String LANG_OLD = "assets/minecraft/lang/en_us.lang";
    private static final String LANG_NEW = "assets/minecraft/lang/en_us.json";

    private static final String PAINTING_SHEET = "assets/minecraft/textures/painting/paintings_kristoffer_zetterstrand.png";
    private static final String PAINTING_KEBAB = "assets/minecraft/textures/painting/kebab.png";

    private static final String MODEL_SILVER = "assets/minecraft/models/block/silver_wool.json";
    private static final String MODEL_LIGHT_GRAY = "assets/minecraft/models/block/light_gray_wool.json";

    private static final String TEXTURE_STONE_OLD = "assets/minecraft/textures/blocks/stone.png";
    private static final String TEXTURE_STONE_NEW = "assets/minecraft/textures/block/stone.png";

    @TempDir
    Path temp;

    @Test
    void convertsLangToJsonAndDeletesLegacyLang() throws IOException {
        writeMcmeta(3);
        writeText(LANG_OLD, "tile.stone.stone.name=Stone\n");

        List<String> warnings = upgrade(4);

        assertThat(temp.resolve(LANG_NEW)).exists();
        assertThat(temp.resolve(LANG_OLD)).doesNotExist();
        String json = Files.readString(temp.resolve(LANG_NEW), StandardCharsets.UTF_8);
        assertThat(json).contains("block.minecraft.stone");
    }

    @Test
    void deletesLegacyLangWhenTargetJsonAlreadyExists() throws IOException {
        writeMcmeta(3);
        writeText(LANG_OLD, "tile.stone.stone.name=Stone Old\n");
        writeText(LANG_NEW, "{\"block.minecraft.stone\":\"Stone Existing\"}\n");

        List<String> warnings = upgrade(4);

        assertThat(temp.resolve(LANG_NEW)).exists();
        assertThat(temp.resolve(LANG_OLD)).doesNotExist();
        String json = Files.readString(temp.resolve(LANG_NEW), StandardCharsets.UTF_8);
        assertThat(json).contains("Stone Existing");
    }

    @Test
    void slicesPaintingsSheetAndDeletesOldSheet() throws IOException {
        writeMcmeta(3);
        BufferedImage sheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(sheet, 0, 0, 16, 16, Color.RED.getRGB());
        writeImage(PAINTING_SHEET, sheet);

        List<String> warnings = upgrade(4);

        assertThat(temp.resolve(PAINTING_KEBAB)).exists();
        assertThat(temp.resolve(PAINTING_SHEET)).doesNotExist();
    }

    @Test
    void deletesPaintingSheetWhenCropsAlreadyExist() throws IOException {
        writeMcmeta(3);
        BufferedImage sheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        writeImage(PAINTING_SHEET, sheet);
        // Pre-create all 27 painting sprites
        String[] paintings = {
                "kebab", "aztec", "alban", "aztec2", "bomb", "plant", "wasteland",
                "pool", "courbet", "sea", "sunset", "creebet", "wanderer", "graham",
                "match", "bust", "stage", "void", "skull_and_roses", "wither",
                "fighters", "pointer", "pigscene", "burning_skull", "skeleton",
                "donkey_kong", "back"
        };
        for (String p : paintings) {
            BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            writeImage("assets/minecraft/textures/painting/" + p + ".png", img);
        }

        List<String> warnings = upgrade(4);

        assertThat(temp.resolve(PAINTING_SHEET)).doesNotExist();
    }

    @Test
    void movesModelOverrideAndDeletesLegacyModel() throws IOException {
        writeMcmeta(3);
        writeText(MODEL_SILVER, "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"block/light_gray_wool\"}}");

        List<String> warnings = upgrade(4);

        assertThat(temp.resolve(MODEL_LIGHT_GRAY)).exists();
        assertThat(temp.resolve(MODEL_SILVER)).doesNotExist();
    }

    @Test
    void deletesModelOverrideWhenTargetAlreadyExists() throws IOException {
        writeMcmeta(3);
        writeText(MODEL_SILVER, "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"block/silver_wool\"}}");
        writeText(MODEL_LIGHT_GRAY, "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"block/existing\"}}");

        List<String> warnings = upgrade(4);

        assertThat(temp.resolve(MODEL_LIGHT_GRAY)).exists();
        assertThat(temp.resolve(MODEL_SILVER)).doesNotExist();
        String json = Files.readString(temp.resolve(MODEL_LIGHT_GRAY), StandardCharsets.UTF_8);
        assertThat(json).contains("block/existing");
    }

    @Test
    void deletesLegacyTextureWhenModernTargetAlreadyExists() throws IOException {
        writeMcmeta(3);
        BufferedImage legacyImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(legacyImg, 0, 0, 16, 16, Color.RED.getRGB());
        writeImage(TEXTURE_STONE_OLD, legacyImg);

        BufferedImage modernImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(modernImg, 0, 0, 16, 16, Color.BLUE.getRGB());
        writeImage(TEXTURE_STONE_NEW, modernImg);

        List<String> warnings = upgrade(4);

        assertThat(temp.resolve(TEXTURE_STONE_OLD)).doesNotExist();
        assertThat(temp.resolve(TEXTURE_STONE_NEW)).exists();
    }

    @Test
    void splitsPaintingsDuringStep4WhenUpgrading3To5() throws IOException {
        writeMcmeta(3);
        BufferedImage sheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(sheet, 0, 0, 16, 16, Color.GREEN.getRGB());
        writeImage(PAINTING_SHEET, sheet);

        upgrade(5);

        assertThat(temp.resolve(PAINTING_KEBAB)).exists();
        assertThat(temp.resolve(PAINTING_SHEET)).doesNotExist();
    }

    @Test
    void doesNotRunFormat4PaintingSplitInStep5WhenStartingAtFormat4() throws IOException {
        writeMcmeta(4);
        BufferedImage sheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(sheet, 0, 0, 16, 16, Color.GREEN.getRGB());
        writeImage(PAINTING_SHEET, sheet);

        upgrade(5);

        assertThat(temp.resolve(PAINTING_KEBAB)).doesNotExist();
        assertThat(temp.resolve(PAINTING_SHEET)).exists();
    }

    private void fill(BufferedImage image, int startX, int startY, int w, int h, int rgb) {
        for (int y = startY; y < startY + h; y++) {
            for (int x = startX; x < startX + w; x++) {
                image.setRGB(x, y, rgb);
            }
        }
    }

    private void writeImage(String relative, BufferedImage image) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        ImageIO.write(image, "PNG", target.toFile());
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
