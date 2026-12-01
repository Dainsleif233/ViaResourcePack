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
        // 旧路径清理
        assertThat(temp.resolve(VILLAGER2)).doesNotExist();
    }

    @Test
    void copiesMcmetaSidecarAlongWithVillagerGui() throws IOException {
        BufferedImage villager2 = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        fill(villager2, 0, 0, 10, 10, Color.RED.getRGB());
        writeImage(VILLAGER2, villager2);
        String mcmetaContent = "{\"animation\":{}}";
        writeText(VILLAGER2 + ".mcmeta", mcmetaContent);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(VILLAGER2));
        assertThat(temp.resolve(VILLAGER)).exists();
        assertThat(temp.resolve(VILLAGER + ".mcmeta")).exists();
        assertThat(temp.resolve(VILLAGER2)).doesNotExist();
        assertThat(temp.resolve(VILLAGER2 + ".mcmeta")).doesNotExist();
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

        assertThat(warnings).noneMatch(w -> w.contains(VILLAGER2));
        assertThat(temp.resolve(VILLAGER2)).doesNotExist();
        assertThat(Files.readAllBytes(temp.resolve(VILLAGER))).isEqualTo(Files.readAllBytes(existingTarget));
    }

    @Test
    void keepsCustomNamespaceVillager2GuiUntouched() throws IOException {
        // villager2→villager 换址只发生在原版命名空间；自定义命名空间的贴图归属其自定义界面。
        String customSource = "assets/custom_mod/textures/gui/container/villager2.png";
        byte[] dummyBytes = new byte[]{9, 8, 7};
        writeBytes(customSource, dummyBytes);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(customSource));
        assertThat(temp.resolve(customSource)).exists();
        assertThat(Files.readAllBytes(temp.resolve(customSource))).isEqualTo(dummyBytes);
        assertThat(temp.resolve("assets/custom_mod/textures/gui/container/villager.png")).doesNotExist();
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

    @Test
    void deletesLegacyGuiSheetsAfterFullSpriteSplit() throws IOException {
        // 12 张 1.20.2 起零引用的旧 GUI 大图：全部官方产出精灵落位后应删除。
        BufferedImage widgets = sheet(256);
        fill(widgets, 182, 24, 15, 15, Color.RED.getRGB()); // icon/draft_report 区域
        writeImage("assets/minecraft/textures/gui/widgets.png", widgets);
        writeImage("assets/minecraft/textures/gui/icons.png", sheet(256));
        writeImage("assets/minecraft/textures/gui/checkbox.png", sheet(64));
        writeImage("assets/minecraft/textures/gui/tab_button.png", sheet(256));
        writeImage("assets/minecraft/textures/gui/slider.png", sheet(256));
        writeImage("assets/minecraft/textures/gui/bars.png", sheet(256));
        writeImage("assets/minecraft/textures/gui/advancements/widgets.png", sheet(256));
        writeImage("assets/minecraft/textures/gui/advancements/tabs.png", sheet(256));
        writeImage("assets/minecraft/textures/gui/container/creative_inventory/tabs.png", sheet(256));
        writeImage("assets/minecraft/textures/gui/container/bundle.png", sheet(128));
        writeImage("assets/realms/textures/gui/realms/cross_icon.png", sheet(14, 28));
        writeImage("assets/realms/textures/gui/realms/slot_frame.png", sheet(80));

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("retaining"));

        // 大图与其孤立 sidecar 全部删除
        for (String sheet : new String[]{
                "assets/minecraft/textures/gui/widgets.png",
                "assets/minecraft/textures/gui/icons.png",
                "assets/minecraft/textures/gui/checkbox.png",
                "assets/minecraft/textures/gui/tab_button.png",
                "assets/minecraft/textures/gui/slider.png",
                "assets/minecraft/textures/gui/bars.png",
                "assets/minecraft/textures/gui/advancements/widgets.png",
                "assets/minecraft/textures/gui/advancements/tabs.png",
                "assets/minecraft/textures/gui/container/creative_inventory/tabs.png",
                "assets/minecraft/textures/gui/container/bundle.png",
                "assets/realms/textures/gui/realms/cross_icon.png",
                "assets/realms/textures/gui/realms/slot_frame.png"}) {
            assertThat(temp.resolve(sheet)).doesNotExist();
            assertThat(temp.resolve(sheet + ".mcmeta")).doesNotExist();
        }

        // 关键产出精灵落位（此前缺失的 ping/server_list/draft_report/吸收冻结闪烁心）
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/hud/hotbar.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/button.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/locked_button.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/checkbox.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/tab.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/slider.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/slider_handle.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/icon/draft_report.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/icon/ping_1.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/icon/ping_unknown.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/server_list/pinging_1.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/server_list/incompatible.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/hud/heart/absorbing_full_blinking.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/hud/heart/frozen_half_blinking.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/boss_bar/pink_background.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/advancements/box_obtained.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/container/creative_inventory/tab_top_unselected_1.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/container/bundle/slot.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/cross_button.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/slot_frame.png")).exists();

        // draft_report 像素来自 widgets.png (182,24) 区域
        BufferedImage report = ImageIO.read(temp.resolve(
                "assets/minecraft/textures/gui/sprites/icon/draft_report.png").toFile());
        assertThat(report.getWidth()).isEqualTo(15);
        assertThat(report.getHeight()).isEqualTo(15);
        assertThat(report.getRGB(0, 0)).isEqualTo(Color.RED.getRGB());
    }

    @Test
    void keepsLegacySheetWhenSidecarBlocksSplit() throws IOException {
        // 大图带 sidecar 时无法无损切分：保留原图并跳过切片，绝不删除。
        writeImage("assets/minecraft/textures/gui/widgets.png", sheet(256));
        writeText("assets/minecraft/textures/gui/widgets.png.mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade();

        assertThat(warnings).anyMatch(w -> w.contains("widgets.png"));
        assertThat(temp.resolve("assets/minecraft/textures/gui/widgets.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/widgets.png.mcmeta")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/widget/button.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/gui/sprites/hud/hotbar.png")).doesNotExist();
    }

    private BufferedImage sheet(int size) {
        return new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    }

    private BufferedImage sheet(int width, int height) {
        return new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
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
