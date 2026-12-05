package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat48UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String PIG_OLD = MC + "textures/entity/pig/pig_saddle.png";
    private static final String PIG_NEW = MC + "textures/entity/equipment/pig_saddle/saddle.png";
    private static final String STRIDER_OLD = MC + "textures/entity/strider/strider_saddle.png";
    private static final String STRIDER_NEW = MC + "textures/entity/equipment/strider_saddle/saddle.png";
    private static final String DONKEY_SHEET = MC + "textures/entity/horse/donkey.png";
    private static final String DONKEY_SADDLE = MC + "textures/entity/equipment/donkey_saddle/saddle.png";

    @TempDir
    Path temp;

    @Test
    void padsThePigSaddleCanvasToTheNewSquareModel() throws IOException {
        writeMcmeta(47);
        writeImage(PIG_OLD, 64, 32, 28, 19, 0xFFFF0000);

        upgrade(48);

        BufferedImage result = readImage(PIG_NEW);
        assertThat(result.getWidth()).isEqualTo(64);
        assertThat(result.getHeight()).isEqualTo(64);
        assertThat(result.getRGB(28, 19)).isEqualTo(0xFFFF0000);
        assertThat(result.getRGB(28, 40) >>> 24).isZero();
        assertThat(temp.resolve(PIG_OLD)).doesNotExist();
    }

    @Test
    void discardsTheOldPigSaddleWhenTheModernTextureExists() throws IOException {
        writeMcmeta(47);
        writeImage(PIG_OLD, 64, 32, 28, 19, 0xFFFF0000);
        writeImage(PIG_NEW, 64, 64, 10, 10, 0xFF00FF00);

        upgrade(48);

        assertThat(readImage(PIG_NEW).getRGB(10, 10)).isEqualTo(0xFF00FF00);
        assertThat(temp.resolve(PIG_OLD)).doesNotExist();
    }

    @Test
    void movesAnAlreadySquarePigSaddleWithItsSidecar() throws IOException {
        writeMcmeta(47);
        writeImage(PIG_OLD, 64, 64, 5, 5, 0xFF0000FF);
        writeText(PIG_OLD + ".mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(48);

        assertThat(readImage(PIG_NEW).getRGB(5, 5)).isEqualTo(0xFF0000FF);
        assertThat(temp.resolve(PIG_OLD)).doesNotExist();
        assertThat(temp.resolve(PIG_OLD + ".mcmeta")).doesNotExist();
        assertThat(temp.resolve(PIG_NEW + ".mcmeta")).exists();
    }

    @Test
    void removesAnAnimatedPigSaddleThatCannotBePaddedSafely() throws IOException {
        writeMcmeta(47);
        writeImage(PIG_OLD, 64, 32, 28, 19, 0xFFFF0000);
        writeText(PIG_OLD + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(48);

        assertThat(temp.resolve(PIG_OLD)).doesNotExist();
        assertThat(temp.resolve(PIG_NEW)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("pig_saddle") && w.contains("animation metadata"));
    }

    @Test
    void movesTheStriderSaddleAndDiscardsItOnCollision() throws IOException {
        writeMcmeta(47);
        writeImage(STRIDER_OLD, 64, 128, 1, 2, 0xFF123456);

        upgrade(48);

        assertThat(readImage(STRIDER_NEW).getRGB(1, 2)).isEqualTo(0xFF123456);
        assertThat(temp.resolve(STRIDER_OLD)).doesNotExist();
    }

    @Test
    void discardsTheStriderSaddleWhenTheModernTextureExists() throws IOException {
        writeMcmeta(47);
        writeImage(STRIDER_OLD, 64, 128, 1, 2, 0xFF123456);
        writeImage(STRIDER_NEW, 64, 128, 3, 4, 0xFF654321);

        upgrade(48);

        assertThat(readImage(STRIDER_NEW).getRGB(3, 4)).isEqualTo(0xFF654321);
        assertThat(temp.resolve(STRIDER_OLD)).doesNotExist();
    }

    @Test
    void extractsTheSaddleFromTheDonkeyBodySheet() throws IOException {
        writeMcmeta(47);
        writeDonkeySheet();

        upgrade(48);

        BufferedImage saddle = readImage(DONKEY_SADDLE);
        assertThat(saddle.getRGB(35, 0)).isEqualTo(0xFF112233);
        assertThat(saddle.getRGB(0, 0) >>> 24).isZero();
        assertThat(temp.resolve(DONKEY_SHEET)).exists();
    }

    @Test
    void keepsACustomSaddleAssetAndSkipsExtraction() throws IOException {
        writeMcmeta(47);
        writeDonkeySheet();
        writeText(MC + "equipment/saddle.json", "{\"layers\":{}}");

        List<String> warnings = upgrade(48);

        assertThat(temp.resolve(DONKEY_SADDLE)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("kept custom saddle equipment asset"));
    }

    private void writeDonkeySheet() throws IOException {
        Path target = temp.resolve(DONKEY_SHEET);
        Files.createDirectories(target.getParent());
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        try {
            image.setRGB(35, 0, 0xFF112233);
            image.setRGB(0, 0, 0xFF445566);
            UpgradePng.writeNew(target, image);
        } finally {
            image.flush();
        }
    }

    private BufferedImage readImage(String relative) throws IOException {
        return UpgradePng.image(temp.resolve(relative));
    }

    private void writeImage(String relative, int width, int height, int x, int y, int argb) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        try {
            if (x >= 0) {
                image.setRGB(x, y, argb);
            }
            UpgradePng.writeNew(target, image);
        } finally {
            image.flush();
        }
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
