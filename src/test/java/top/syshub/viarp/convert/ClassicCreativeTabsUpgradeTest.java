package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class ClassicCreativeTabsUpgradeTest {

    private static final String TABS = "assets/minecraft/textures/gui/container/creative_inventory/tabs.png";

    @TempDir
    Path temp;

    @Test
    void migratesOld28PixelTabsTo26Pixel() throws IOException {
        BufferedImage image = createSampleTabs(1);
        writeImage(image);

        upgrade();

        BufferedImage result = UpgradePng.scaledSheet(temp.resolve(TABS), 256, 256);
        // 验证标签页 0 的宽度与位置 (0..25)
        assertThat(isOpaque(result, 0, 16)).isTrue();
        assertThat(isOpaque(result, 25, 16)).isTrue();

        // 验证标签页 1 的起始位置变更为 26 (26..51)
        assertThat(isOpaque(result, 26, 16)).isTrue();
        assertThat(isOpaque(result, 51, 16)).isTrue();

        // 验证标签页 6 (第 7 个标签) 的起始为 156，结束于 181
        assertThat(isOpaque(result, 156, 16)).isTrue();
        assertThat(isOpaque(result, 181, 16)).isTrue();

        // 验证原先 28px 布局下 Tab 6 占用的 [182..195] 区域已清空为透明
        for (int x = 182; x <= 200; x++) {
            assertThat(isOpaque(result, x, 16)).isFalse();
        }

        // 验证右侧滚动条保持原位 (232..243)
        assertThat(isOpaque(result, 235, 5)).isTrue();
    }

    @Test
    void retainsAlready26PixelTabs() throws IOException {
        // 创建一个已经是 26 像素布局的图像 (标签止于 181，182 之后完全透明)
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.RED);
            for (int col = 0; col < 7; col++) {
                g.fillRect(col * 26, 0, 26, 32);
            }
        } finally {
            g.dispose();
        }
        writeImage(image);

        upgrade();

        BufferedImage result = UpgradePng.scaledSheet(temp.resolve(TABS), 256, 256);
        // 标签位置不应被重复裁切
        assertThat(isOpaque(result, 0, 16)).isTrue();
        assertThat(isOpaque(result, 25, 16)).isTrue();
        assertThat(isOpaque(result, 26, 16)).isTrue();
        assertThat(isOpaque(result, 181, 16)).isTrue();
        assertThat(isOpaque(result, 182, 16)).isFalse();
    }

    @Test
    void supportsHdScalingTabs() throws IOException {
        // 512x512 高清倍率 s = 2
        BufferedImage image = createSampleTabs(2);
        writeImage(image);

        upgrade();

        BufferedImage result = UpgradePng.scaledSheet(temp.resolve(TABS), 512, 512);
        int s = 2;
        // Tab 0: [0, 26*s - 1] = [0, 51]
        assertThat(isOpaque(result, 0, 16 * s)).isTrue();
        assertThat(isOpaque(result, 26 * s - 1, 16 * s)).isTrue();

        // Tab 1: [26*s, 52*s - 1] = [52, 103]
        assertThat(isOpaque(result, 26 * s, 16 * s)).isTrue();
        assertThat(isOpaque(result, 52 * s - 1, 16 * s)).isTrue();

        // Tab 6: [156*s, 182*s - 1] = [312, 363]
        assertThat(isOpaque(result, 156 * s, 16 * s)).isTrue();
        assertThat(isOpaque(result, 182 * s - 1, 16 * s)).isTrue();
        assertThat(isOpaque(result, 184 * s, 16 * s)).isFalse();
    }

    @Test
    void addsCustomNamespaceEntityTexturesToBlockAtlas() throws IOException {
        // single 源只声明 minecraft 的完整资源 ID：自定义命名空间的同类路径不被默认图集覆盖，必须登记。
        writeImage(createSampleTabs(1));
        writeTexture("assets/minecraft/textures/block/stone.png");
        writeTexture("assets/custom_mod/textures/entity/bell/bell_body.png");
        writeText("assets/custom_mod/models/item/bell.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"minecraft:block/stone\",\"layer0\":\"custom_mod:entity/bell/bell_body\"}}");

        upgrade();

        String atlas = Files.readString(temp.resolve("assets/minecraft/atlases/blocks.json"));
        assertThat(atlas).contains("custom_mod:entity/bell/bell_body");
        // 目录源按目录扫描覆盖所有命名空间，minecraft:block/stone 无需登记。
        assertThat(atlas).doesNotContain("block/stone");
    }

    private static boolean isOpaque(BufferedImage img, int x, int y) {
        return ((img.getRGB(x, y) >>> 24) & 0xFF) > 0;
    }

    private static BufferedImage createSampleTabs(int s) {
        BufferedImage image = new BufferedImage(256 * s, 256 * s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(128, 128, 128, 255));
            for (int row = 0; row < 4; row++) {
                for (int col = 0; col < 7; col++) {
                    g.fillRect(col * 28 * s, row * 32 * s, 28 * s, 32 * s);
                }
            }
            // 绘制滚动条
            g.setColor(new Color(200, 200, 200, 255));
            g.fillRect(232 * s, 0, 12 * s, 15 * s);
        } finally {
            g.dispose();
        }
        return image;
    }

    private void writeTexture(String relative) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        UpgradePng.writeNew(target, new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
    }

    private void writeText(String relative, String content) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content);
    }

    private void writeImage(BufferedImage image) throws IOException {
        Path target = temp.resolve(TABS);
        Files.createDirectories(target.getParent());
        UpgradePng.writeNew(target, image);
        Files.writeString(temp.resolve("pack.mcmeta"),
                "{\"pack\":{\"pack_format\":11,\"description\":\"test\"}}");
    }

    private void upgrade() throws IOException {
        ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(97, 1), false);
    }
}
