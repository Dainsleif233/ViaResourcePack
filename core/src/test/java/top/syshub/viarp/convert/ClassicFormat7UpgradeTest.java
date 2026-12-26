package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

class ClassicFormat7UpgradeTest {

    private static final String SQUID_OLD = "assets/minecraft/textures/entity/squid.png";
    private static final String SQUID_NEW = "assets/minecraft/textures/entity/squid/squid.png";

    private static final String GRASS_PATH_BLOCKSTATE = "assets/minecraft/blockstates/grass_path.json";
    private static final String DIRT_PATH_BLOCKSTATE = "assets/minecraft/blockstates/dirt_path.json";

    private static final String GRASS_PATH_TOP = "assets/minecraft/textures/block/grass_path_top.png";
    private static final String DIRT_PATH_TOP = "assets/minecraft/textures/block/dirt_path_top.png";

    @TempDir
    Path temp;

    @Test
    void movesSquidTextureAndDeletesOldSquid() throws IOException {
        writeMcmeta(6);
        BufferedImage squid = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        fill(squid, 0, 0, 64, 32, Color.BLUE.getRGB());
        writeImage(SQUID_OLD, squid);

        List<String> warnings = upgrade(7);

        assertThat(temp.resolve(SQUID_NEW)).exists();
        assertThat(temp.resolve(SQUID_OLD)).doesNotExist();
    }

    @Test
    void dropsPairedTextureSidecarWhenTargetSidecarOccupied() throws IOException {
        writeMcmeta(6);
        BufferedImage top = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(top, 0, 0, 16, 16, Color.GREEN.getRGB());
        writeImage(GRASS_PATH_TOP, top);
        writeText(GRASS_PATH_TOP + ".mcmeta", "{\"animation\":{}}");
        // 目标侧 mcmeta 被占用：整组作废删除，不得把旧贴图迁到被 sidecar 占位的新路径上
        writeText(DIRT_PATH_TOP + ".mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade(7);

        assertThat(temp.resolve(GRASS_PATH_TOP)).doesNotExist();
        assertThat(temp.resolve(GRASS_PATH_TOP + ".mcmeta")).doesNotExist();
        assertThat(temp.resolve(DIRT_PATH_TOP)).doesNotExist();
    }

    @Test
    void deletesOldSquidWhenModernSquidAlreadyExists() throws IOException {
        writeMcmeta(6);
        BufferedImage oldSquid = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        fill(oldSquid, 0, 0, 64, 32, Color.RED.getRGB());
        writeImage(SQUID_OLD, oldSquid);

        BufferedImage modernSquid = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        fill(modernSquid, 0, 0, 64, 32, Color.BLUE.getRGB());
        writeImage(SQUID_NEW, modernSquid);

        List<String> warnings = upgrade(7);

        assertThat(temp.resolve(SQUID_NEW)).exists();
        assertThat(temp.resolve(SQUID_OLD)).doesNotExist();
        BufferedImage result = ImageIO.read(temp.resolve(SQUID_NEW).toFile());
        assertThat(result.getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
    }

    @Test
    void deletesGrassPathWhenDirtPathAlreadyExists() throws IOException {
        writeMcmeta(6);
        writeText(GRASS_PATH_BLOCKSTATE, "{\"variants\":{\"facing=north\":{\"model\":\"block/grass_path\"}}}");
        writeText(DIRT_PATH_BLOCKSTATE, "{\"variants\":{\"facing=north\":{\"model\":\"block/dirt_path\"}}}");

        BufferedImage oldTop = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(oldTop, 0, 0, 16, 16, Color.RED.getRGB());
        writeImage(GRASS_PATH_TOP, oldTop);

        BufferedImage newTop = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fill(newTop, 0, 0, 16, 16, Color.GREEN.getRGB());
        writeImage(DIRT_PATH_TOP, newTop);

        List<String> warnings = upgrade(7);

        assertThat(temp.resolve(GRASS_PATH_BLOCKSTATE)).doesNotExist();
        assertThat(temp.resolve(DIRT_PATH_BLOCKSTATE)).exists();
        assertThat(temp.resolve(GRASS_PATH_TOP)).doesNotExist();
        assertThat(temp.resolve(DIRT_PATH_TOP)).exists();
    }

    @Test
    void renamesVanillaKeysInCustomNamespaceLangFiles() throws IOException {
        writeMcmeta(6);
        // 客户端语言层合并所有命名空间的 lang 文件；自定义命名空间引用的原版键也要跟随改名。
        writeText("assets/custom_mod/lang/en_us.json",
                "{\"block.minecraft.grass_path\":\"Grass Path\",\"gui.custom.title\":\"Custom\"}");

        upgrade(7);

        Map<String, Object> lang = Json.parseObject(
                new String(Files.readAllBytes(temp.resolve("assets/custom_mod/lang/en_us.json")), StandardCharsets.UTF_8));
        assertThat(lang).containsEntry("block.minecraft.dirt_path", "Grass Path");
        assertThat(lang).doesNotContainKey("block.minecraft.grass_path");
        assertThat(lang).containsEntry("gui.custom.title", "Custom");
    }

    @Test
    void keepsExistingNewKeyAndDropsCollidingOldKey() throws IOException {
        writeMcmeta(6);
        // 新键已存在时旧键在新版已无用：保留首个键位的既有值，删除冲突的旧键。
        writeText("assets/minecraft/lang/en_us.json",
                "{\"block.minecraft.dirt_path\":\"Dirt Path\",\"block.minecraft.grass_path\":\"Grass Path\"}");

        upgrade(7);

        Map<String, Object> lang = Json.parseObject(
                new String(Files.readAllBytes(temp.resolve("assets/minecraft/lang/en_us.json")), StandardCharsets.UTF_8));
        assertThat(lang).containsEntry("block.minecraft.dirt_path", "Dirt Path");
        assertThat(lang).doesNotContainKey("block.minecraft.grass_path");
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
