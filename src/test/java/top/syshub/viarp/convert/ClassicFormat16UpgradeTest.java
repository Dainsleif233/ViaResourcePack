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

class ClassicFormat16UpgradeTest {

    private static final String VILLAGER2 = "assets/minecraft/textures/gui/container/villager2.png";
    private static final String VILLAGER = "assets/minecraft/textures/gui/container/villager.png";

    @TempDir
    Path temp;

    @Test
    void migratesVillager2GuiTextureToVillager() throws IOException {
        BufferedImage villager2 = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        fill(villager2, 0, 0, 10, 10, Color.RED.getRGB());
        writeImage(VILLAGER2, villager2);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(VILLAGER2));
        assertThat(temp.resolve(VILLAGER)).exists();
        // 保留原旧路径
        assertThat(temp.resolve(VILLAGER2)).exists();
        assertThat(Files.readAllBytes(temp.resolve(VILLAGER))).isEqualTo(Files.readAllBytes(temp.resolve(VILLAGER2)));
    }

    @Test
    void copiesMcmetaSidecarAlongWithVillagerGui() throws IOException {
        BufferedImage villager2 = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        fill(villager2, 0, 0, 10, 10, Color.RED.getRGB());
        writeImage(VILLAGER2, villager2);
        String mcmetaContent = "{\"animation\":{}}";
        writeText(VILLAGER2 + ".mcmeta", mcmetaContent);

        List<String> warnings = upgrade();

        assertThat(warnings).anyMatch(w -> w.contains(VILLAGER2) && w.contains("cannot safely allocate legacy sidecar"));
        assertThat(warnings).noneMatch(w -> w.contains("cannot split legacy PNG"));
        assertThat(temp.resolve(VILLAGER)).exists();
        assertThat(temp.resolve(VILLAGER + ".mcmeta")).exists();
        assertThat(Files.readString(temp.resolve(VILLAGER + ".mcmeta"), StandardCharsets.UTF_8)).isEqualTo(mcmetaContent);
    }

    @Test
    void preservesExistingVillagerTextureWithoutOverwriting() throws IOException {
        BufferedImage oldImg = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        fill(oldImg, 0, 0, 10, 10, Color.RED.getRGB());
        writeImage(VILLAGER2, oldImg);

        BufferedImage existingImg = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        fill(existingImg, 0, 0, 10, 10, Color.BLUE.getRGB());
        Path existingTarget = temp.resolve(VILLAGER);
        ImageIO.write(existingImg, "PNG", existingTarget.toFile());

        List<String> warnings = upgrade();

        assertThat(warnings).anyMatch(w -> w.contains(VILLAGER2) && w.contains("already exists; not overwriting"));
        assertThat(warnings).noneMatch(w -> w.contains("cannot split legacy PNG"));
        assertThat(Files.readAllBytes(temp.resolve(VILLAGER))).isEqualTo(Files.readAllBytes(existingTarget));
    }

    @Test
    void supportsCustomNamespaceVillager2Gui() throws IOException {
        String customSource = "assets/custom_mod/textures/gui/container/villager2.png";
        String customTarget = "assets/custom_mod/textures/gui/container/villager.png";
        byte[] dummyBytes = new byte[]{9, 8, 7};
        writeBytes(customSource, dummyBytes);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(customSource));
        assertThat(temp.resolve(customTarget)).exists();
        assertThat(Files.readAllBytes(temp.resolve(customTarget))).isEqualTo(dummyBytes);
    }

    @Test
    void slicesFurnaceAndBrewingStandContainerWidgets() throws IOException {
        // 构造 256x256 furnace.png，在 lit_progress (176, 0, 14, 14) 填充红色，在 burn_progress (176, 14, 24, 16) 填充绿色
        BufferedImage furnace = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(furnace, 176, 0, 14, 14, Color.RED.getRGB());
        fill(furnace, 176, 14, 24, 16, Color.GREEN.getRGB());
        writeImage("assets/minecraft/textures/gui/container/furnace.png", furnace);

        // 构造 256x256 brewing_stand.png，在 fuel_length (176, 29, 18, 4) 填充蓝色
        BufferedImage brewing = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(brewing, 176, 29, 18, 4, Color.BLUE.getRGB());
        writeImage("assets/minecraft/textures/gui/container/brewing_stand.png", brewing);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("furnace") || w.contains("brewing_stand"));

        Path litProgress = temp.resolve("assets/minecraft/textures/gui/sprites/container/furnace/lit_progress.png");
        Path burnProgress = temp.resolve("assets/minecraft/textures/gui/sprites/container/furnace/burn_progress.png");
        Path fuelLength = temp.resolve("assets/minecraft/textures/gui/sprites/container/brewing_stand/fuel_length.png");

        assertThat(litProgress).exists();
        assertThat(burnProgress).exists();
        assertThat(fuelLength).exists();

        BufferedImage litImg = ImageIO.read(litProgress.toFile());
        assertThat(litImg.getWidth()).isEqualTo(14);
        assertThat(litImg.getHeight()).isEqualTo(14);
        assertThat(litImg.getRGB(0, 0)).isEqualTo(Color.RED.getRGB());

        BufferedImage burnImg = ImageIO.read(burnProgress.toFile());
        assertThat(burnImg.getWidth()).isEqualTo(24);
        assertThat(burnImg.getHeight()).isEqualTo(16);
        assertThat(burnImg.getRGB(0, 0)).isEqualTo(Color.GREEN.getRGB());

        BufferedImage fuelImg = ImageIO.read(fuelLength.toFile());
        assertThat(fuelImg.getWidth()).isEqualTo(18);
        assertThat(fuelImg.getHeight()).isEqualTo(4);
        assertThat(fuelImg.getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
    }

    @Test
    void slicesVillagerContainerSpritesFrom512x256Sheet() throws IOException {
        // 构造 512x256 的 villager2.png
        BufferedImage villager2 = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        // out_of_stock: (311, 0, 28, 21) 填黄色
        fill(villager2, 311, 0, 28, 21, Color.YELLOW.getRGB());
        // trade_arrow: (15, 171, 10, 9) 填洋红色
        fill(villager2, 15, 171, 10, 9, Color.MAGENTA.getRGB());
        writeImage(VILLAGER2, villager2);

        upgrade();

        Path outOfStock = temp.resolve("assets/minecraft/textures/gui/sprites/container/villager/out_of_stock.png");
        Path tradeArrow = temp.resolve("assets/minecraft/textures/gui/sprites/container/villager/trade_arrow.png");

        assertThat(outOfStock).exists();
        assertThat(tradeArrow).exists();

        BufferedImage oosImg = ImageIO.read(outOfStock.toFile());
        assertThat(oosImg.getWidth()).isEqualTo(28);
        assertThat(oosImg.getHeight()).isEqualTo(21);
        assertThat(oosImg.getRGB(0, 0)).isEqualTo(Color.YELLOW.getRGB());

        BufferedImage taImg = ImageIO.read(tradeArrow.toFile());
        assertThat(taImg.getWidth()).isEqualTo(10);
        assertThat(taImg.getHeight()).isEqualTo(9);
        assertThat(taImg.getRGB(0, 0)).isEqualTo(Color.MAGENTA.getRGB());
    }

    @Test
    void slicesBundle128x128Sheet() throws IOException {
        BufferedImage bundle = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        // slot: (0, 0, 18, 20) 填青色
        fill(bundle, 0, 0, 18, 20, Color.CYAN.getRGB());
        writeImage("assets/minecraft/textures/gui/container/bundle.png", bundle);

        upgrade();

        Path slot = temp.resolve("assets/minecraft/textures/gui/sprites/container/bundle/slot.png");
        Path blockedSlot = temp.resolve("assets/minecraft/textures/gui/sprites/container/bundle/blocked_slot.png");

        assertThat(slot).exists();
        assertThat(blockedSlot).exists();

        BufferedImage slotImg = ImageIO.read(slot.toFile());
        assertThat(slotImg.getWidth()).isEqualTo(18);
        assertThat(slotImg.getHeight()).isEqualTo(20);
        assertThat(slotImg.getRGB(0, 0)).isEqualTo(Color.CYAN.getRGB());
    }

    @Test
    void slicesSliderIntoWideHandleForFormat16() throws IOException {
        BufferedImage sliderSheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        fill(sliderSheet, 0, 40, 200, 20, Color.RED.getRGB());
        writeImage("assets/minecraft/textures/gui/slider.png", sliderSheet);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("slider"));

        Path handle = temp.resolve("assets/minecraft/textures/gui/sprites/widget/slider_handle.png");
        Path mcmeta = temp.resolve("assets/minecraft/textures/gui/sprites/widget/slider_handle.png.mcmeta");

        assertThat(handle).exists();
        assertThat(mcmeta).exists();

        BufferedImage handleImg = ImageIO.read(handle.toFile());
        assertThat(handleImg.getWidth()).isEqualTo(200);
        assertThat(handleImg.getHeight()).isEqualTo(20);
        assertThat(handleImg.getRGB(0, 0)).isEqualTo(Color.RED.getRGB());

        String metaContent = Files.readString(mcmeta, StandardCharsets.UTF_8);
        assertThat(metaContent).contains("\"border\":3");
        assertThat(metaContent).contains("\"width\":200");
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
        writeMcmeta();
    }

    private void writeBytes(String relative, byte[] data) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, data);
        writeMcmeta();
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
        writeMcmeta();
    }

    private void writeMcmeta() throws IOException {
        Path mcmeta = temp.resolve("pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            Files.writeString(mcmeta, "{\"pack\":{\"pack_format\":15,\"description\":\"test\"}}", StandardCharsets.UTF_8);
        }
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(16), false);
    }
}
