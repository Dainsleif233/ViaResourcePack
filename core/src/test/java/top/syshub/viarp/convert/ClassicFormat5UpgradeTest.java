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

class ClassicFormat5UpgradeTest {

    private static final String ENTITY = "assets/minecraft/textures/entity/";

    @TempDir
    Path temp;

    @Test
    void upgradesCustomChestAndHdEnderChestTexturesInFormat4Pack() throws IOException {
        writeMcmeta(4);
        BufferedImage normal = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        // SINGLE: {14, 19 -> 28, 19, 14, 14, flipY}; 源 (14,19) -> 目标 (28,32)
        int chestColor = Color.MAGENTA.getRGB();
        normal.setRGB(14, 19, chestColor);
        writeImage(ENTITY + "chest/normal.png", normal);

        BufferedImage ender = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        int enderColor = Color.CYAN.getRGB();
        // 2x 缩放下，{14, 19 -> 28, 19, 14, 14, flipY} 源 [28..30, 38..40] -> 目标 [56..58, 64..66]
        fill(ender, 28, 38, 2, 2, enderColor);
        writeImage(ENTITY + "chest/ender.png", ender);

        List<String> warnings = upgrade(5);

        assertThat(warnings).noneMatch(w -> w.contains("cannot be reliably distinguished"));
        BufferedImage migratedNormal = ImageIO.read(temp.resolve(ENTITY + "chest/normal.png").toFile());
        assertThat(migratedNormal.getRGB(28, 32)).isEqualTo(chestColor);

        BufferedImage migratedEnder = ImageIO.read(temp.resolve(ENTITY + "chest/ender.png").toFile());
        assertThat(migratedEnder.getRGB(56, 64)).isEqualTo(enderColor);
    }

    @Test
    void upgradesCustomBannerAndShieldPatternsUsingMatchingBase() throws IOException {
        writeMcmeta(4);
        BufferedImage bannerBase = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(bannerBase, 0, 0, 42, 41, Color.CYAN.getRGB());
        writeImage(ENTITY + "banner_base.png", bannerBase);

        BufferedImage creeperPattern = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(creeperPattern, 2, 2, 8, 8, new Color(128, 128, 128, 255).getRGB());
        writeImage(ENTITY + "banner/creeper.png", creeperPattern);

        BufferedImage shieldBase = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(shieldBase, 2, 2, 10, 20, Color.ORANGE.getRGB());
        writeImage(ENTITY + "shield_base.png", shieldBase);

        BufferedImage flowerPattern = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(flowerPattern, 2, 2, 10, 20, new Color(200, 200, 200, 255).getRGB());
        writeImage(ENTITY + "shield/flower.png", flowerPattern);

        List<String> warnings = upgrade(5);

        assertThat(warnings).noneMatch(w -> w.contains("cannot be reliably distinguished"));

        BufferedImage outBanner = ImageIO.read(temp.resolve(ENTITY + "banner/creeper.png").toFile());
        int bannerPx = outBanner.getRGB(2, 2);
        assertThat((bannerPx >>> 24) & 255).isEqualTo(128);
        assertThat(bannerPx & 0xFFFFFF).isEqualTo(Color.CYAN.getRGB() & 0xFFFFFF);
        assertThat((outBanner.getRGB(0, 0) >>> 24) & 255).isEqualTo(0);

        BufferedImage outShield = ImageIO.read(temp.resolve(ENTITY + "shield/flower.png").toFile());
        int shieldPx = outShield.getRGB(5, 5);
        assertThat((shieldPx >>> 24) & 255).isEqualTo(200);
        assertThat(shieldPx & 0xFFFFFF).isEqualTo(Color.ORANGE.getRGB() & 0xFFFFFF);
        assertThat((outShield.getRGB(0, 0) >>> 24) & 255).isEqualTo(0);
    }

    @Test
    void expandsCustomHdConduitEyeAndSkipsAlreadyPaddedFormat5Eye() throws IOException {
        writeMcmeta(4);
        // 16x16 自定义 2x 高清旧版潮涌核心眼（全画布不透明），应扩展到 32x32
        BufferedImage legacyHdEye = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(legacyHdEye, 0, 0, 16, 16, Color.GREEN.getRGB());
        writeImage(ENTITY + "conduit/open_eye.png", legacyHdEye);

        // 16x16 已采用格式 5 布局（仅左上 8x8 有像素，右/下全透明），应原样保留
        BufferedImage modernCustomEye = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(modernCustomEye, 0, 0, 8, 8, Color.BLUE.getRGB());
        writeImage(ENTITY + "conduit/closed_eye.png", modernCustomEye);

        List<String> warnings = upgrade(5);

        assertThat(warnings).noneMatch(w -> w.contains("conduit"));

        BufferedImage openImg = ImageIO.read(temp.resolve(ENTITY + "conduit/open_eye.png").toFile());
        assertThat(openImg.getWidth()).isEqualTo(32);
        assertThat(openImg.getHeight()).isEqualTo(32);
        assertThat(openImg.getRGB(15, 15)).isEqualTo(Color.GREEN.getRGB());
        assertThat((openImg.getRGB(20, 20) >>> 24) & 255).isEqualTo(0);

        BufferedImage closedImg = ImageIO.read(temp.resolve(ENTITY + "conduit/closed_eye.png").toFile());
        assertThat(closedImg.getWidth()).isEqualTo(16);
        assertThat(closedImg.getHeight()).isEqualTo(16);
        assertThat(closedImg.getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
    }

    @Test
    void retainsCustomChestWhenMcmetaSidecarExists() throws IOException {
        writeMcmeta(4);
        BufferedImage trapped = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        trapped.setRGB(14, 19, Color.RED.getRGB());
        writeImage(ENTITY + "chest/trapped.png", trapped);
        writeText(ENTITY + "chest/trapped.png.mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade(5);

        assertThat(warnings).anyMatch(w -> w.contains("chest/trapped.png") && w.contains("sidecar"));
        BufferedImage img = ImageIO.read(temp.resolve(ENTITY + "chest/trapped.png").toFile());
        assertThat(img.getRGB(14, 19)).isEqualTo(Color.RED.getRGB());
    }

    @Test
    void splitsDoubleChestAndDeletesOldDoubleTexture() throws IOException {
        writeMcmeta(4);
        BufferedImage dbl = new BufferedImage(128, 64, BufferedImage.TYPE_INT_ARGB);
        fill(dbl, 0, 0, 128, 64, Color.YELLOW.getRGB());
        writeImage(ENTITY + "chest/normal_double.png", dbl);
        writeText(ENTITY + "chest/normal_double.png.mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade(5);

        assertThat(warnings).noneMatch(w -> w.contains("normal_double.png"));
        assertThat(temp.resolve(ENTITY + "chest/normal_left.png")).exists();
        assertThat(temp.resolve(ENTITY + "chest/normal_right.png")).exists();
        assertThat(temp.resolve(ENTITY + "chest/normal_double.png")).doesNotExist();
        // 大图拆分后原 sidecar 失去挂载点，孤儿文件一并删除
        assertThat(temp.resolve(ENTITY + "chest/normal_double.png.mcmeta")).doesNotExist();
    }

    @Test
    void deletesDoubleChestWhenLeftAndRightAlreadyExist() throws IOException {
        writeMcmeta(4);
        BufferedImage dbl = new BufferedImage(128, 64, BufferedImage.TYPE_INT_ARGB);
        fill(dbl, 0, 0, 128, 64, Color.YELLOW.getRGB());
        writeImage(ENTITY + "chest/normal_double.png", dbl);
        BufferedImage left = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(left, 0, 0, 64, 64, Color.RED.getRGB());
        writeImage(ENTITY + "chest/normal_left.png", left);
        BufferedImage right = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(right, 0, 0, 64, 64, Color.BLUE.getRGB());
        writeImage(ENTITY + "chest/normal_right.png", right);

        List<String> warnings = upgrade(5);

        assertThat(temp.resolve(ENTITY + "chest/normal_double.png")).doesNotExist();
        assertThat(temp.resolve(ENTITY + "chest/normal_left.png")).exists();
        assertThat(temp.resolve(ENTITY + "chest/normal_right.png")).exists();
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
