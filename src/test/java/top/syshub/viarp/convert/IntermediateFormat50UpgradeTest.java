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

class IntermediateFormat50UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String ENTITY = MC + "textures/entity/";
    private static final int OPAQUE = 0xFF112233;
    private static final int OTHER = 0xFF445566;

    @TempDir
    Path temp;

    @Test
    void renamesVariantTexturesAndExpandsTheCowCanvas() throws IOException {
        writeMcmeta(49);
        writeImage(ENTITY + "pig/pig.png", marked(64, 64));
        writeImage(ENTITY + "cow/cow.png", marked(64, 32));
        writeImage(ENTITY + "cow/red_mooshroom.png", marked(64, 32));
        writeImage(ENTITY + "cow/brown_mooshroom.png", marked(64, 32));
        writeImage(ENTITY + "cow/cold_cow.png", marked(64, 32));

        List<String> warnings = upgrade(50);

        assertThat(temp.resolve(ENTITY + "pig/pig.png")).doesNotExist();
        BufferedImage pig = readImage(ENTITY + "pig/temperate_pig.png");
        assertThat(pig.getWidth()).isEqualTo(64);
        assertThat(pig.getHeight()).isEqualTo(64);
        assertThat(pig.getRGB(5, 7)).isEqualTo(OTHER);
        assertThat(temp.resolve(ENTITY + "cow/cow.png")).doesNotExist();
        assertCowExpanded("cow/temperate_cow.png");
        assertCowExpanded("cow/red_mooshroom.png");
        assertCowExpanded("cow/brown_mooshroom.png");
        assertThat(readImage(ENTITY + "cow/cold_cow.png").getHeight()).isEqualTo(32);
        assertThat(warnings).anyMatch(w -> w.contains("entity/cow/cow.png") && w.contains("mirrored left leg"));
    }

    @Test
    void keepsAnimatedCowTexturesAtTheLegacySize() throws IOException {
        writeMcmeta(49);
        writeImage(ENTITY + "cow/cow.png", marked(64, 32));
        writeText(ENTITY + "cow/cow.png.mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(50);

        BufferedImage cow = readImage(ENTITY + "cow/temperate_cow.png");
        assertThat(cow.getWidth()).isEqualTo(64);
        assertThat(cow.getHeight()).isEqualTo(32);
        assertThat(temp.resolve(ENTITY + "cow/temperate_cow.png.mcmeta")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("cow.png") && w.contains("animation metadata"));
    }

    @Test
    void removesTheObsoletePairWhenTheModernTextureExists() throws IOException {
        writeMcmeta(49);
        writeImage(ENTITY + "cow/cow.png", marked(64, 32));
        writeImage(ENTITY + "cow/temperate_cow.png", solid(64, 64, OTHER));

        List<String> warnings = upgrade(50);

        assertThat(temp.resolve(ENTITY + "cow/cow.png")).doesNotExist();
        assertThat(readImage(ENTITY + "cow/temperate_cow.png").getRGB(0, 0)).isEqualTo(OTHER);
        assertThat(warnings).anyMatch(w -> w.contains("entity/cow/cow.png") && w.contains("already exists"));
    }

    @Test
    void leavesCustomNamespaceTexturesAlone() throws IOException {
        writeMcmeta(49);
        writeImage("assets/custom_pack/textures/entity/cow/cow.png", marked(64, 32));
        writeImage("assets/custom_pack/textures/entity/pig/pig.png", marked(64, 64));

        upgrade(50);

        assertThat(readImage("assets/custom_pack/textures/entity/cow/cow.png").getHeight()).isEqualTo(32);
        assertThat(temp.resolve("assets/custom_pack/textures/entity/pig/pig.png")).exists();
    }

    private void assertCowExpanded(String relative) throws IOException {
        BufferedImage image = readImage(ENTITY + relative);
        assertThat(image.getWidth()).isEqualTo(64);
        assertThat(image.getHeight()).isEqualTo(64);
        assertThat(image.getRGB(5, 7)).isEqualTo(OTHER);
        assertThat(image.getRGB(5, 31)).isEqualTo(OPAQUE);
        assertThat(image.getRGB(5, 32)).isEqualTo(0);
    }

    private static BufferedImage marked(int width, int height) {
        BufferedImage image = solid(width, height, OPAQUE);
        image.setRGB(5, 7, OTHER);
        return image;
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

    private void writeImage(String relative, BufferedImage image) throws IOException {
        UpgradePng.writeNew(temp.resolve(relative), image);
    }

    private BufferedImage readImage(String relative) throws IOException {
        return javax.imageio.ImageIO.read(temp.resolve(relative).toFile());
    }

    private String readText(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
