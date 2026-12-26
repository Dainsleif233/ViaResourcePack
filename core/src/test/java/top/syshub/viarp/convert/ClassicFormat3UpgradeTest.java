package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class ClassicFormat3UpgradeTest {

    private static final String SHULKER_OLD = "assets/minecraft/textures/entity/shulker/endergolem.png";
    private static final String SHULKER_NEW = "assets/minecraft/textures/entity/shulker/shulker_purple.png";

    @TempDir
    Path temp;

    @Test
    void migratesShulkerTextureFromEndergolemToShulkerPurple() throws IOException {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(10, 10, 0xFF800080);
        writeImage(SHULKER_OLD, image);

        upgrade();

        // 验证旧文件已被删除（1.11+ 已彻底弃用 endergolem.png）
        assertThat(Files.exists(temp.resolve(SHULKER_OLD))).isFalse();
        // 验证移动生成了紫色潜影贝新路径
        assertThat(Files.exists(temp.resolve(SHULKER_NEW))).isTrue();

        BufferedImage result = UpgradePng.scaledSheet(temp.resolve(SHULKER_NEW), 64, 64);
        assertThat(result.getRGB(10, 10)).isEqualTo(0xFF800080);
    }

    @Test
    void deletesEndergolemIfShulkerPurpleAlreadyProvided() throws IOException {
        BufferedImage oldImg = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        oldImg.setRGB(10, 10, 0xFFFF0000); // 红色
        BufferedImage newImg = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        newImg.setRGB(10, 10, 0xFF0000FF); // 蓝色
        writeImage(SHULKER_OLD, oldImg);
        writeImage(SHULKER_NEW, newImg);

        upgrade();

        // 验证新资源已存在时直接删除旧的 endergolem.png
        assertThat(Files.exists(temp.resolve(SHULKER_OLD))).isFalse();
        assertThat(Files.exists(temp.resolve(SHULKER_NEW))).isTrue();

        // 验证不会覆盖已经存在的 shulker_purple.png（依然是蓝色）
        BufferedImage result = UpgradePng.scaledSheet(temp.resolve(SHULKER_NEW), 64, 64);
        assertThat(result.getRGB(10, 10)).isEqualTo(0xFF0000FF);
    }

    @Test
    void lowercasesAssetsAndModelReferences() throws IOException {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        writeImage("assets/minecraft/textures/blocks/Stone.png", img);
        writeText("assets/minecraft/models/block/stone.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"blocks/Stone\"}}");

        upgrade();

        Path stonePath = temp.resolve("assets/minecraft/textures/blocks/stone.png");
        assertThat(Files.exists(stonePath)).isTrue();
        // 验证真实文件系统文件名已转为全小写（避开 Windows 大小写不敏感影响）
        assertThat(stonePath.toRealPath().getFileName().toString()).isEqualTo("stone.png");

        String modelJson = new String(Files.readAllBytes(temp.resolve("assets/minecraft/models/block/stone.json")), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(modelJson);
        Map<String, Object> textures = JsonAccess.object(root.get("textures"));
        assertThat(textures.get("all")).isEqualTo("blocks/stone");
    }

    @Test
    void lowercasesCustomReferenceWhenFileAlreadyLowercase() throws IOException {
        // 大小写不敏感文件系统的打包产物：文件已小写而引用仍带大写；按折叠路径验证存在后改写引用。
        writeImage("assets/custom_mod/textures/items/emerald.png", new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
        writeText("assets/custom_mod/models/item/Emerald.json",
                "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"custom_mod:items/Emerald\"}}");

        upgrade();

        String modelJson = new String(Files.readAllBytes(temp.resolve("assets/custom_mod/models/item/emerald.json")), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(modelJson);
        Map<String, Object> textures = JsonAccess.object(root.get("textures"));
        assertThat(textures.get("layer0")).isEqualTo("custom_mod:items/emerald");
    }

    @Test
    void toleratesDuplicateCaseLocalesInPackMcmeta() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":2,\"description\":\"test\"},\"language\":{\"en_US\":{\"name\":\"English\"},\"en_us\":{\"name\":\"English\"}}}");

        upgrade();

        String mcmeta = new String(Files.readAllBytes(temp.resolve("pack.mcmeta")), StandardCharsets.UTF_8);
        Map<String, Object> root = Json.parseObject(mcmeta);
        Map<String, Object> lang = JsonAccess.object(root.get("language"));
        assertThat(lang).isNotNull();
        assertThat(lang.containsKey("en_us")).isTrue();
        assertThat(lang.containsKey("en_US")).isFalse();
    }

    private void writeImage(String relative, BufferedImage image) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        UpgradePng.writeNew(target, image);
        writeMcmeta();
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
        writeMcmeta();
    }

    private void writeMcmeta() throws IOException {
        Path mcmeta = temp.resolve("pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            Files.write(mcmeta, "{\"pack\":{\"pack_format\":2,\"description\":\"test\"}}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(3), false);
    }
}
