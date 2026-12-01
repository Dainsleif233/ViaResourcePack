package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class ClassicCreativeTabsUpgradeTest {

    private static final String TABS = "assets/minecraft/textures/gui/container/creative_inventory/tabs.png";
    private static final String TAB_SPRITES =
            "assets/minecraft/textures/gui/sprites/container/creative_inventory/";

    @TempDir
    Path temp;

    @Test
    void migratesOld28PixelTabsTo26Pixel() throws IOException {
        BufferedImage image = createSampleTabs(1);
        writeImage(image);

        upgrade();

        // 26px 布局切分落位后整图删除（1.20.2 起不再读取整图），逐标签精灵各 26x32。
        assertThat(temp.resolve(TABS)).doesNotExist();
        BufferedImage tab1 = readSprite("tab_top_unselected_1");
        // 精灵恰好 26px 宽且整行不透明；若仍按 28px 布局，第 7 个精灵左缘会采到 [156..167] 的透明区
        assertThat(tab1.getWidth()).isEqualTo(26);
        assertThat(isOpaque(tab1, 0, 16)).isTrue();
        assertThat(isOpaque(tab1, 25, 16)).isTrue();

        BufferedImage tab7 = readSprite("tab_top_unselected_7");
        assertThat(tab7.getWidth()).isEqualTo(26);
        assertThat(isOpaque(tab7, 0, 16)).isTrue();
        assertThat(isOpaque(tab7, 25, 16)).isTrue();

        // 右侧滚动条保持独立精灵
        BufferedImage scroller = readSprite("scroller");
        assertThat(scroller.getWidth()).isEqualTo(12);
        assertThat(scroller.getHeight()).isEqualTo(15);
        assertThat(isOpaque(scroller, 3, 5)).isTrue();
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

        // 已是 26px 布局：不重复裁切，七个标签精灵全部 26x32，整图切齐后删除。
        assertThat(temp.resolve(TABS)).doesNotExist();
        for (int col = 1; col <= 7; col++) {
            BufferedImage tab = readSprite("tab_top_unselected_" + col);
            assertThat(tab.getWidth()).isEqualTo(26);
            assertThat(tab.getHeight()).isEqualTo(32);
        }
        BufferedImage tab1 = readSprite("tab_top_unselected_1");
        assertThat(isOpaque(tab1, 0, 16)).isTrue();
        assertThat(isOpaque(tab1, 25, 16)).isTrue();
    }

    @Test
    void supportsHdScalingTabs() throws IOException {
        // 512x512 高清倍率 s = 2
        BufferedImage image = createSampleTabs(2);
        writeImage(image);

        upgrade();

        int s = 2;
        // 高清倍率下逐标签精灵按 26*s x 32*s 落位，整图删除。
        assertThat(temp.resolve(TABS)).doesNotExist();
        BufferedImage tab1 = readSprite("tab_top_unselected_1");
        assertThat(tab1.getWidth()).isEqualTo(26 * s);
        assertThat(tab1.getHeight()).isEqualTo(32 * s);
        assertThat(isOpaque(tab1, 0, 16 * s)).isTrue();
        assertThat(isOpaque(tab1, 26 * s - 1, 16 * s)).isTrue();

        BufferedImage tab7 = readSprite("tab_top_unselected_7");
        assertThat(tab7.getWidth()).isEqualTo(26 * s);
        assertThat(isOpaque(tab7, 0, 16 * s)).isTrue();
        assertThat(isOpaque(tab7, 26 * s - 1, 16 * s)).isTrue();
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

    private BufferedImage readSprite(String name) throws IOException {
        return ImageIO.read(temp.resolve(TAB_SPRITES + name + ".png").toFile());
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
