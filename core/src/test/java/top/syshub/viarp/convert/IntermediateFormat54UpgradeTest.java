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

class IntermediateFormat54UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String ENTITY = MC + "textures/misc/enchanted_glint_entity.png";
    private static final String ARMOR = MC + "textures/misc/enchanted_glint_armor.png";
    private static final String ITEM = MC + "textures/misc/enchanted_glint_item.png";

    @TempDir
    Path temp;

    @Test
    void movesTheGlintPairToTheArmorPath() throws IOException {
        writeMcmeta(53);
        writeImage(ENTITY, 8, 8, 1, 1, 0xFFFF0000);
        writeText(ENTITY + ".mcmeta", "{\"texture\":{\"blur\":true}}");

        upgrade(54);

        assertThat(readImage(ARMOR).getRGB(1, 1)).isEqualTo(0xFFFF0000);
        assertThat(temp.resolve(ARMOR + ".mcmeta")).exists();
        assertThat(temp.resolve(ENTITY)).doesNotExist();
        assertThat(temp.resolve(ENTITY + ".mcmeta")).doesNotExist();
    }

    @Test
    void discardsTheOldGlintWhenTheArmorTextureExists() throws IOException {
        writeMcmeta(53);
        writeImage(ENTITY, 8, 8, 1, 1, 0xFFFF0000);
        writeText(ENTITY + ".mcmeta", "{\"texture\":{\"blur\":false}}");
        writeImage(ARMOR, 8, 8, 2, 2, 0xFF00FF00);

        upgrade(54);

        assertThat(readImage(ARMOR).getRGB(2, 2)).isEqualTo(0xFF00FF00);
        assertThat(temp.resolve(ENTITY)).doesNotExist();
        assertThat(temp.resolve(ENTITY + ".mcmeta")).doesNotExist();
    }

    @Test
    void copiesTheOldGlintToTheItemPathWhenTheItemTextureIsAbsent() throws IOException {
        writeMcmeta(53);
        writeImage(ENTITY, 8, 8, 3, 3, 0xFF123456);
        writeText(ENTITY + ".mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(54);

        assertThat(readImage(ITEM).getRGB(3, 3)).isEqualTo(0xFF123456);
        assertThat(readImage(ARMOR).getRGB(3, 3)).isEqualTo(0xFF123456);
        assertThat(Files.readString(temp.resolve(ITEM + ".mcmeta"), StandardCharsets.UTF_8))
                .isEqualTo(Files.readString(temp.resolve(ARMOR + ".mcmeta"), StandardCharsets.UTF_8));
        assertThat(warnings).anyMatch(w -> w.contains("enchanted_glint_item"));
    }

    @Test
    void keepsAnAuthorItemGlint() throws IOException {
        writeMcmeta(53);
        writeImage(ENTITY, 8, 8, 1, 1, 0xFFFF0000);
        writeImage(ITEM, 8, 8, 4, 4, 0xFF0000FF);

        List<String> warnings = upgrade(54);

        assertThat(readImage(ITEM).getRGB(4, 4)).isEqualTo(0xFF0000FF);
        assertThat(readImage(ARMOR).getRGB(1, 1)).isEqualTo(0xFFFF0000);
        assertThat(warnings).noneMatch(w -> w.contains("enchanted_glint_item"));
    }

    @Test
    void doesNotMixTheOldGlintWithAnAuthorItemSidecar() throws IOException {
        writeMcmeta(53);
        writeImage(ENTITY, 8, 8, 1, 1, 0xFFFF0000);
        writeText(ITEM + ".mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(54);

        assertThat(temp.resolve(ITEM)).doesNotExist();
        assertThat(Files.readString(temp.resolve(ITEM + ".mcmeta"), StandardCharsets.UTF_8))
                .isEqualTo("{\"texture\":{\"blur\":false}}");
        assertThat(readImage(ARMOR).getRGB(1, 1)).isEqualTo(0xFFFF0000);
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
