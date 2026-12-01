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

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class ClassicFormat17UpgradeTest {

    private static final String HANDLE = "assets/minecraft/textures/gui/sprites/widget/slider_handle.png";
    private static final String HANDLE_HIGHLIGHTED = "assets/minecraft/textures/gui/sprites/widget/slider_handle_highlighted.png";

    @TempDir
    Path temp;

    @Test
    void migrates15SliderSheetThrough16ToCompactHandleForFormat17() throws IOException {
        writeMcmeta(15);
        BufferedImage sliderSheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        // left 4 columns [0, 4) in Blue
        fill(sliderSheet, 0, 40, 4, 20, Color.BLUE.getRGB());
        // middle columns in Red
        fill(sliderSheet, 4, 40, 192, 20, Color.RED.getRGB());
        // right 4 columns [196, 200) in Yellow
        fill(sliderSheet, 196, 40, 4, 20, Color.YELLOW.getRGB());
        writeImage("assets/minecraft/textures/gui/slider.png", sliderSheet);

        List<String> warnings = upgrade(17);

        assertThat(warnings).noneMatch(w -> w.contains("slider"));

        Path handlePath = temp.resolve(HANDLE);
        Path mcmetaPath = temp.resolve(HANDLE + ".mcmeta");

        assertThat(handlePath).exists();
        assertThat(mcmetaPath).exists();

        BufferedImage handleImg = ImageIO.read(handlePath.toFile());
        assertThat(handleImg.getWidth()).isEqualTo(8);
        assertThat(handleImg.getHeight()).isEqualTo(20);
        // 左 4 列保留 Blue
        assertThat(handleImg.getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
        assertThat(handleImg.getRGB(3, 0)).isEqualTo(Color.BLUE.getRGB());
        // 右 4 列拼接 Yellow
        assertThat(handleImg.getRGB(4, 0)).isEqualTo(Color.YELLOW.getRGB());
        assertThat(handleImg.getRGB(7, 0)).isEqualTo(Color.YELLOW.getRGB());

        String metaContent = Files.readString(mcmetaPath, StandardCharsets.UTF_8);
        assertThat(metaContent).contains("\"width\":8");
        assertThat(metaContent).contains("\"height\":20");
        assertThat(metaContent).contains("\"border\":{\"left\":2,\"top\":2,\"right\":2,\"bottom\":3}");
    }

    @Test
    void compactsNativeFormat16WideHandleToCompactHandleForFormat17() throws IOException {
        writeMcmeta(16);
        // 模拟一个纯正的 16 包：无 slider.png 大图，直接携带 200x20 的 slider_handle.png
        BufferedImage wideHandle = new BufferedImage(200, 20, BufferedImage.TYPE_INT_ARGB);
        fill(wideHandle, 0, 0, 4, 20, Color.MAGENTA.getRGB());
        fill(wideHandle, 4, 0, 192, 20, Color.GRAY.getRGB());
        fill(wideHandle, 196, 0, 4, 20, Color.CYAN.getRGB());
        writeImage(HANDLE, wideHandle);
        writeText(HANDLE + ".mcmeta", "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":200,\"height\":20,\"border\":3}}}");

        List<String> warnings = upgrade(17);

        assertThat(warnings).noneMatch(w -> w.contains("slider_handle"));

        Path handlePath = temp.resolve(HANDLE);
        Path mcmetaPath = temp.resolve(HANDLE + ".mcmeta");

        BufferedImage handleImg = ImageIO.read(handlePath.toFile());
        assertThat(handleImg.getWidth()).isEqualTo(8);
        assertThat(handleImg.getHeight()).isEqualTo(20);
        // 左 4 列保留 Magenta
        assertThat(handleImg.getRGB(0, 0)).isEqualTo(Color.MAGENTA.getRGB());
        // 右 4 列拼接 Cyan
        assertThat(handleImg.getRGB(4, 0)).isEqualTo(Color.CYAN.getRGB());

        String metaContent = Files.readString(mcmetaPath, StandardCharsets.UTF_8);
        assertThat(metaContent).contains("\"width\":8");
        assertThat(metaContent).contains("\"height\":20");
        assertThat(metaContent).contains("\"border\":{\"left\":2,\"top\":2,\"right\":2,\"bottom\":3}");
    }

    @Test
    void supportsHdScalingWhenCompactingFormat16WideHandle() throws IOException {
        writeMcmeta(16);
        // 2x 高清：400x40 宽手柄
        BufferedImage wideHandle = new BufferedImage(400, 40, BufferedImage.TYPE_INT_ARGB);
        fill(wideHandle, 0, 0, 8, 40, Color.GREEN.getRGB());
        fill(wideHandle, 8, 0, 384, 40, Color.DARK_GRAY.getRGB());
        fill(wideHandle, 392, 0, 8, 40, Color.ORANGE.getRGB());
        writeImage(HANDLE, wideHandle);

        upgrade(17);

        Path handlePath = temp.resolve(HANDLE);
        BufferedImage handleImg = ImageIO.read(handlePath.toFile());
        assertThat(handleImg.getWidth()).isEqualTo(16);
        assertThat(handleImg.getHeight()).isEqualTo(40);
        assertThat(handleImg.getRGB(0, 0)).isEqualTo(Color.GREEN.getRGB());
        assertThat(handleImg.getRGB(8, 0)).isEqualTo(Color.ORANGE.getRGB());

        String metaContent = Files.readString(temp.resolve(HANDLE + ".mcmeta"), StandardCharsets.UTF_8);
        assertThat(metaContent).contains("\"width\":8");
        assertThat(metaContent).contains("\"height\":20");
    }

    @Test
    void retainsAlreadyCompactHandleUntouched() throws IOException {
        writeMcmeta(16);
        BufferedImage compact = new BufferedImage(8, 20, BufferedImage.TYPE_INT_ARGB);
        fill(compact, 0, 0, 8, 20, Color.BLACK.getRGB());
        writeImage(HANDLE, compact);

        upgrade(17);

        Path handlePath = temp.resolve(HANDLE);
        BufferedImage handleImg = ImageIO.read(handlePath.toFile());
        assertThat(handleImg.getWidth()).isEqualTo(8);
        assertThat(handleImg.getHeight()).isEqualTo(20);
        assertThat(handleImg.getRGB(0, 0)).isEqualTo(Color.BLACK.getRGB());
    }

    @Test
    void keepsCustomNamespaceSliderHandleUntouched() throws IOException {
        // 手柄压缩只发生在原版命名空间；自定义命名空间的手柄归属其自定义界面。
        writeMcmeta(16);
        String customHandle = "assets/custom_mod/textures/gui/sprites/widget/slider_handle.png";
        BufferedImage wide = new BufferedImage(200, 20, BufferedImage.TYPE_INT_ARGB);
        fill(wide, 0, 0, 200, 20, Color.PINK.getRGB());
        writeImage(customHandle, wide);

        upgrade(17);

        BufferedImage handleImg = ImageIO.read(temp.resolve(customHandle).toFile());
        assertThat(handleImg.getWidth()).isEqualTo(200);
        assertThat(handleImg.getHeight()).isEqualTo(20);
    }

    @Test
    void migrates15SliderThrough16And17ToFormat18() throws IOException {
        writeMcmeta(15);
        BufferedImage sliderSheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(sliderSheet, 0, 40, 4, 20, Color.BLUE.getRGB());
        fill(sliderSheet, 4, 40, 192, 20, Color.RED.getRGB());
        fill(sliderSheet, 196, 40, 4, 20, Color.YELLOW.getRGB());
        writeImage("assets/minecraft/textures/gui/slider.png", sliderSheet);

        List<String> warnings = upgrade(18);

        assertThat(warnings).noneMatch(w -> w.contains("slider"));
        BufferedImage handleImg = ImageIO.read(temp.resolve(HANDLE).toFile());
        assertThat(handleImg.getWidth()).isEqualTo(8);
        assertThat(handleImg.getHeight()).isEqualTo(20);
        assertThat(handleImg.getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
        assertThat(handleImg.getRGB(4, 0)).isEqualTo(Color.YELLOW.getRGB());
        String metaContent = Files.readString(temp.resolve(HANDLE + ".mcmeta"), StandardCharsets.UTF_8);
        assertThat(metaContent).contains("\"width\":8");
        assertThat(metaContent).contains("\"height\":20");
    }

    @Test
    void compactsWideHandleAndPreservesBlurWhenUpgrading16To18() throws IOException {
        writeMcmeta(16);
        BufferedImage wideHandle = new BufferedImage(200, 20, BufferedImage.TYPE_INT_ARGB);
        fill(wideHandle, 0, 0, 4, 20, Color.MAGENTA.getRGB());
        fill(wideHandle, 4, 0, 192, 20, Color.GRAY.getRGB());
        fill(wideHandle, 196, 0, 4, 20, Color.CYAN.getRGB());
        writeImage(HANDLE, wideHandle);
        writeText(HANDLE + ".mcmeta",
                "{\"texture\":{\"blur\":true},\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":200,\"height\":20,\"border\":3}}}");

        upgrade(18);

        BufferedImage handleImg = ImageIO.read(temp.resolve(HANDLE).toFile());
        assertThat(handleImg.getWidth()).isEqualTo(8);
        assertThat(handleImg.getHeight()).isEqualTo(20);
        assertThat(handleImg.getRGB(0, 0)).isEqualTo(Color.MAGENTA.getRGB());
        assertThat(handleImg.getRGB(4, 0)).isEqualTo(Color.CYAN.getRGB());
        java.util.Map<String, Object> metaRoot = Json.parseObject(
                Files.readString(temp.resolve(HANDLE + ".mcmeta"), StandardCharsets.UTF_8));
        assertThat(JsonAccess.object(metaRoot, "texture")).containsEntry("blur", Boolean.TRUE);
        java.util.Map<String, Object> scaling = JsonAccess.object(JsonAccess.object(metaRoot, "gui"), "scaling");
        assertThat(scaling).containsEntry("width", 8L).containsEntry("height", 20L);
    }

    @Test
    void doesNotBackfillFormat16Or17AssetsWhenUpgrading17To18() throws IOException {
        writeMcmeta(17);
        BufferedImage sliderSheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(sliderSheet, 0, 40, 200, 20, Color.BLUE.getRGB());
        writeImage("assets/minecraft/textures/gui/slider.png", sliderSheet);
        BufferedImage checkmark = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(checkmark, 0, 0, 16, 16, Color.GREEN.getRGB());
        writeImage("assets/minecraft/textures/gui/checkmark.png", checkmark);
        BufferedImage villager2 = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        fill(villager2, 311, 0, 28, 21, Color.YELLOW.getRGB());
        writeImage("assets/minecraft/textures/gui/container/villager2.png", villager2);
        BufferedImage wideHandle = new BufferedImage(200, 20, BufferedImage.TYPE_INT_ARGB);
        fill(wideHandle, 0, 0, 200, 20, Color.RED.getRGB());
        writeImage(HANDLE_HIGHLIGHTED, wideHandle);

        upgrade(18);

        assertThat(temp.resolve(HANDLE)).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/icon/checkmark.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/gui/container/villager.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/gui/checkmark.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/container/villager2.png")).exists();
        BufferedImage retainedHandle = ImageIO.read(temp.resolve(HANDLE_HIGHLIGHTED).toFile());
        assertThat(retainedHandle.getWidth()).isEqualTo(200);
        assertThat(retainedHandle.getHeight()).isEqualTo(20);
    }

    @Test
    void doesNotEmitDuplicateCopyWarningsWhenUpgrading15To18() throws IOException {
        writeMcmeta(15);
        BufferedImage checkmark = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(checkmark, 0, 0, 16, 16, Color.RED.getRGB());
        writeImage("assets/minecraft/textures/gui/checkmark.png", checkmark);
        BufferedImage villager2 = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        fill(villager2, 0, 0, 16, 16, Color.BLUE.getRGB());
        writeImage("assets/minecraft/textures/gui/container/villager2.png", villager2);

        List<String> warnings = upgrade(18);

        assertThat(warnings).noneMatch(w -> w.contains("already exists; not overwriting"));
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/icon/checkmark.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/container/villager.png")).exists();
    }

    @Test
    void ignoresNonAssetSliderHandlePathOutsideAssetsNamespace() throws IOException {
        writeMcmeta(16);
        String nonAsset = "other/dir/textures/gui/sprites/widget/slider_handle.png";
        BufferedImage wide = new BufferedImage(200, 20, BufferedImage.TYPE_INT_ARGB);
        fill(wide, 0, 0, 200, 20, Color.PINK.getRGB());
        writeImage(nonAsset, wide);

        upgrade(17);

        BufferedImage img = ImageIO.read(temp.resolve(nonAsset).toFile());
        assertThat(img.getWidth()).isEqualTo(200);
        assertThat(img.getHeight()).isEqualTo(20);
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
        Path mcmeta = temp.resolve("pack.mcmeta");
        Files.writeString(mcmeta, "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}", StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
