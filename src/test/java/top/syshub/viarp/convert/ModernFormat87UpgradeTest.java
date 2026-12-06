package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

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

/**
 * 格式 87.0（26.2-snapshot-7）：告示牌从实体渲染器改成普通方块模型。
 * 实体贴图要切成方块贴图与编辑界面贴图，旧的单变体方块状态、占位模型和特殊模型类型都要清理。
 */
class ModernFormat87UpgradeTest {

    private static final String TEXTURES = "assets/minecraft/textures/";
    private static final String BLOCKSTATES = "assets/minecraft/blockstates/";
    private static final String MODELS = "assets/minecraft/models/";
    private static final String ITEMS = "assets/minecraft/items/";
    private static final String ATLASES = "assets/minecraft/atlases/";

    @TempDir
    Path temp;

    @Test
    void slicesSignSheetIntoBlockAndEditorTextures() throws IOException {
        writeModernMcmeta(86, 2);
        writeSheet(TEXTURES + "entity/signs/oak.png", 64, 32);
        upgrade(87, 0);

        BufferedImage block = read(TEXTURES + "block/oak_sign.png");
        BufferedImage editor = read(TEXTURES + "gui/signs/oak.png");
        assertThat(block.getWidth()).isEqualTo(32);
        assertThat(block.getHeight()).isEqualTo(32);
        assertThat(editor.getWidth()).isEqualTo(24);
        assertThat(editor.getHeight()).isEqualTo(26);
        assertThat(block.getRGB(0, 0)).isEqualTo(pixel(2, 0));
        assertThat(block.getRGB(0, 1)).isEqualTo(pixel(2, 1));
        // FLIP_Y 片段：目标底边对应源图顶边。
        assertThat(block.getRGB(0, 28)).isEqualTo(pixel(26, 1));
        assertThat(block.getRGB(0, 29)).isEqualTo(pixel(26, 0));
        assertThat(editor.getRGB(0, 0)).isEqualTo(pixel(2, 2));
        assertThat(editor.getRGB(11, 12)).isEqualTo(pixel(2, 16));
    }

    @Test
    void slicesHangingSignSheet() throws IOException {
        writeModernMcmeta(86, 2);
        writeSheet(TEXTURES + "entity/signs/hanging/oak.png", 64, 32);
        upgrade(87, 0);

        BufferedImage hanging = read(TEXTURES + "block/oak_hanging_sign.png");
        assertThat(hanging.getWidth()).isEqualTo(32);
        assertThat(hanging.getHeight()).isEqualTo(32);
        assertThat(hanging.getRGB(0, 16)).isEqualTo(pixel(0, 14));
        assertThat(hanging.getRGB(0, 0)).isEqualTo(pixel(4, 0));
        // FLIP_Y 片段。
        assertThat(hanging.getRGB(2, 26)).isEqualTo(pixel(16, 13));
        assertThat(hanging.getRGB(2, 27)).isEqualTo(pixel(16, 12));
    }

    @Test
    void keepsExistingTargetTexture() throws IOException {
        writeModernMcmeta(86, 2);
        writeSheet(TEXTURES + "entity/signs/oak.png", 64, 32);
        writeText(TEXTURES + "block/oak_sign.png", "author-owned");
        List<String> warnings = upgrade(87, 0);

        assertThat(Files.readString(temp.resolve(TEXTURES + "block/oak_sign.png"))).isEqualTo("author-owned");
        assertThat(warnings).anyMatch(warning -> warning.contains("87.0") && warning.contains("kept existing target"));
    }

    @Test
    void keepsSourceWithAnimationMetadata() throws IOException {
        writeModernMcmeta(86, 2);
        writeSheet(TEXTURES + "entity/signs/oak.png", 64, 32);
        writeText(TEXTURES + "entity/signs/oak.png.mcmeta", "{\"animation\":{}}");
        List<String> warnings = upgrade(87, 0);

        assertThat(temp.resolve(TEXTURES + "block/oak_sign.png")).doesNotExist();
        assertThat(warnings).anyMatch(warning -> warning.contains("87.0") && warning.contains("metadata"));
    }

    @Test
    void removesSignsAtlas() throws IOException {
        writeModernMcmeta(86, 2);
        writeText(ATLASES + "signs.json", "{\"sources\":[{\"type\":\"minecraft:directory\","
                + "\"prefix\":\"entity/signs/\",\"source\":\"entity/signs\"}]}");
        List<String> warnings = upgrade(87, 0);

        assertThat(temp.resolve(ATLASES + "signs.json")).doesNotExist();
        assertThat(warnings).anyMatch(warning -> warning.contains("87.0") && warning.contains("atlases/signs.json"));
    }

    @Test
    void removesLegacySignBlockStateAndDeadModel() throws IOException {
        writeModernMcmeta(86, 2);
        writeText(BLOCKSTATES + "oak_sign.json", "{\"variants\":{\"\":{\"model\":\"minecraft:block/oak_sign\"}}}");
        writeText(MODELS + "block/oak_sign.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        upgrade(87, 0);

        assertThat(temp.resolve(BLOCKSTATES + "oak_sign.json")).doesNotExist();
        assertThat(temp.resolve(MODELS + "block/oak_sign.json")).doesNotExist();
    }

    @Test
    void keepsSignBlockStateWithRemovedModelInNonLegacyShape() throws IOException {
        writeModernMcmeta(86, 2);
        writeText(BLOCKSTATES + "oak_sign.json",
                "{\"variants\":{\"rotation=0\":{\"model\":\"minecraft:block/oak_sign\"}}}");
        List<String> warnings = upgrade(87, 0);

        assertThat(temp.resolve(BLOCKSTATES + "oak_sign.json")).exists();
        assertThat(warnings).anyMatch(warning -> warning.contains("87.0") && warning.contains("cannot be rewritten"));
    }

    @Test
    void keepsSignModelStillReferenced() throws IOException {
        writeModernMcmeta(86, 2);
        writeText(MODELS + "block/oak_sign.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        writeText(MODELS + "item/custom_sign.json", "{\"parent\":\"minecraft:block/oak_sign\"}");
        upgrade(87, 0);

        assertThat(temp.resolve(MODELS + "block/oak_sign.json")).exists();
    }

    @Test
    void removesItemModelWithRemovedSignType() throws IOException {
        writeModernMcmeta(86, 2);
        writeText(ITEMS + "oak_sign.json", "{\"model\":{\"type\":\"minecraft:special\","
                + "\"base\":\"minecraft:item/oak_sign\",\"model\":{\"type\":\"minecraft:standing_sign\","
                + "\"wood_type\":\"minecraft:oak\"}}}");
        upgrade(87, 0);

        assertThat(temp.resolve(ITEMS + "oak_sign.json")).doesNotExist();
    }

    @Test
    void keepsItemModelAlreadyUsingPlainModels() throws IOException {
        writeModernMcmeta(86, 2);
        writeText(ITEMS + "oak_sign.json", "{\"model\":{\"type\":\"minecraft:model\","
                + "\"model\":\"minecraft:item/oak_sign\"}}");
        upgrade(87, 0);

        assertThat(temp.resolve(ITEMS + "oak_sign.json")).exists();
    }

    @Test
    void leavesOtherNamespacesAlone() throws IOException {
        writeModernMcmeta(86, 2);
        writeSheet("assets/mypack/textures/entity/signs/oak.png", 64, 32);
        writeText("assets/mypack/blockstates/oak_sign.json",
                "{\"variants\":{\"\":{\"model\":\"mypack:block/oak_sign\"}}}");
        upgrade(87, 0);

        assertThat(temp.resolve("assets/mypack/textures/block/oak_sign.png")).doesNotExist();
        assertThat(temp.resolve("assets/mypack/blockstates/oak_sign.json")).exists();
    }

    @Test
    void isIdempotent() throws IOException {
        writeModernMcmeta(86, 2);
        writeText(BLOCKSTATES + "oak_sign.json", "{\"variants\":{\"\":{\"model\":\"minecraft:block/oak_sign\"}}}");
        writeText(MODELS + "block/oak_sign.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        List<String> first = upgrade(87, 0);
        // 升级会把 pack.mcmeta 改写成目标格式；还原声明才能再走一次同一节点。
        writeModernMcmeta(86, 2);
        List<String> second = upgrade(87, 0);

        assertThat(first).anyMatch(warning -> warning.contains("87.0"));
        assertThat(second).noneMatch(warning -> warning.contains("87.0"));
    }

    private int pixel(int x, int y) {
        return 0xFF000000 | (x << 8) | y;
    }

    private BufferedImage read(String relative) throws IOException {
        return ImageIO.read(temp.resolve(relative).toFile());
    }

    private void writeSheet(String relative, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, pixel(x, y));
            }
        }
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        ImageIO.write(image, "png", target.toFile());
        image.flush();
    }

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
