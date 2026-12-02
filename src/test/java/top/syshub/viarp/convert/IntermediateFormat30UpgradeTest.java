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

/** 24w12a：地图装饰图标由单张 128x128 大图拆成 textures/map/decorations/*.png。 */
class IntermediateFormat30UpgradeTest {

    private static final String TEX = "assets/minecraft/textures/";
    private static final String LEGACY = TEX + "map/map_icons.png";
    private static final String DECORATIONS = TEX + "map/decorations/";

    @TempDir
    Path temp;

    @Test
    void splitsLegacySheetIntoDecorationsAndRemovesIt() throws IOException {
        writeMcmeta(29);
        writeImage(LEGACY, sampleSheet());

        List<String> warnings = upgrade(30);

        // 34 格逐格落位：第 i 格的颜色只写在那一格。
        assertThat(temp.resolve(DECORATIONS + "player.png")).exists();
        assertThat(temp.resolve(DECORATIONS + "woodland_mansion.png")).exists();
        assertThat(temp.resolve(DECORATIONS + "swamp_hut.png")).exists();
        assertThat(temp.resolve(DECORATIONS + "trial_chambers.png")).doesNotExist();

        BufferedImage player = readImage(DECORATIONS + "player.png");
        assertThat(player.getWidth()).isEqualTo(8);
        assertThat(player.getHeight()).isEqualTo(8);
        assertThat(player.getRGB(0, 0)).isEqualTo(cellColor(0));

        BufferedImage mansion = readImage(DECORATIONS + "woodland_mansion.png");
        assertThat(mansion.getRGB(0, 0)).isEqualTo(cellColor(8));

        BufferedImage swampHut = readImage(DECORATIONS + "swamp_hut.png");
        assertThat(swampHut.getRGB(0, 0)).isEqualTo(cellColor(33));

        // 24w12a 起没有任何读取点，切完即删。
        assertThat(temp.resolve(LEGACY)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("map_icons.png") && w.contains("no longer reads the legacy sheet"));
    }

    @Test
    void splitsEvenWithAuthorSidecarThenRemovesSheetAndSidecar() throws IOException {
        writeMcmeta(29);
        writeImage(LEGACY, sampleSheet());
        // 原版从未给这张图配过边车；作者自加的话，1.20.3 走 SimpleTexture 只认 texture 段，
        // animation 一直不被读取。它不构成拒绝切图的理由。
        writeText(LEGACY + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(30);

        assertThat(temp.resolve(DECORATIONS + "player.png")).exists();
        assertThat(readImage(DECORATIONS + "player.png").getRGB(0, 0)).isEqualTo(cellColor(0));
        assertThat(temp.resolve(DECORATIONS + "swamp_hut.png")).exists();
        // 主图没了，边车失去挂载对象，孤立边车只会变成死文件，一并删除。
        assertThat(temp.resolve(LEGACY)).doesNotExist();
        assertThat(temp.resolve(LEGACY + ".mcmeta")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("map_icons.png") && w.contains("no longer reads the legacy sheet"));
        assertThat(warnings).anyMatch(w -> w.contains("map_icons.png.mcmeta") && w.contains("no per-sprite equivalent"));
    }

    @Test
    void removesLegacySheetEvenWhenItsSizeCannotBeSplit() throws IOException {
        writeMcmeta(29);
        writeImage(LEGACY, new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB));

        List<String> warnings = upgrade(30);

        assertThat(temp.resolve(DECORATIONS + "player.png")).doesNotExist();
        assertThat(temp.resolve(LEGACY)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("cannot split legacy PNG"));
    }

    @Test
    void keepsAuthorSpritesAndStillRemovesLegacySheet() throws IOException {
        writeMcmeta(29);
        writeImage(LEGACY, sampleSheet());
        writeImage(DECORATIONS + "player.png", solid(8, 8, 0xFF00FF00));

        List<String> warnings = upgrade(30);

        // 作者已按新格式手工拆好的精灵不许覆盖。
        assertThat(readImage(DECORATIONS + "player.png").getRGB(0, 0)).isEqualTo(0xFF00FF00);
        // 其余 33 张照常补齐，旧大图照常删除。
        assertThat(readImage(DECORATIONS + "frame.png").getRGB(0, 0)).isEqualTo(cellColor(1));
        assertThat(temp.resolve(LEGACY)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("map_icons.png") && w.contains("no longer reads the legacy sheet"));
    }

    @Test
    void leavesPackUntouchedWhenLegacySheetIsAbsent() throws IOException {
        writeMcmeta(29);

        List<String> warnings = upgrade(30);

        assertThat(warnings).isEmpty();
        assertThat(temp.resolve(DECORATIONS)).doesNotExist();
    }

    /** 128x128 十六列大图，第 i 格整格涂成 cellColor(i)，其余全透明。 */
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

    private void writeImage(String relative, BufferedImage image) throws IOException {
        UpgradePng.writeNew(temp.resolve(relative), image);
    }

    private BufferedImage readImage(String relative) throws IOException {
        return javax.imageio.ImageIO.read(temp.resolve(relative).toFile());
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
