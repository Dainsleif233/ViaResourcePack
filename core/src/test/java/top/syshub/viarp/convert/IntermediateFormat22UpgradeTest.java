package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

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

/** 1.20.3(22) grass → short_grass：资产改名、死键语言迁移，以及双兼容包（新旧并存）不冲突。 */
class IntermediateFormat22UpgradeTest {

    private static final byte[] OLD_PNG = {1, 2, 3, 4};
    private static final byte[] MODERN_PNG = {9, 8, 7};

    @TempDir
    Path temp;

    @Test
    void renamesGrassAssetsAndDerivesLanguageKey() throws IOException {
        writeMcmeta(21);
        writeBytes("assets/minecraft/textures/block/grass.png", OLD_PNG);
        writeBytes("assets/minecraft/textures/item/grass.png", OLD_PNG);
        writeText("assets/minecraft/models/block/grass.json",
                "{\"parent\":\"minecraft:block/tinted_cross\",\"textures\":{\"cross\":\"minecraft:block/grass\"}}");
        writeText("assets/minecraft/models/item/grass.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:block/grass\"}}");
        writeText("assets/minecraft/blockstates/grass.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/grass\"}}}");
        writeText("assets/minecraft/lang/en_us.json",
                "{\"block.minecraft.grass\":\"嫩芽\",\"block.minecraft.grass_block\":\"草方块\"}");

        List<String> warnings = upgrade(22);

        assertThat(warnings).isEmpty();
        assertThat(readBytes("assets/minecraft/textures/block/short_grass.png")).containsExactly(OLD_PNG);
        assertThat(readBytes("assets/minecraft/textures/item/short_grass.png")).containsExactly(OLD_PNG);
        assertThat(temp.resolve("assets/minecraft/textures/block/grass.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/item/grass.png")).doesNotExist();
        Map<String, Object> blockModel = readJson("assets/minecraft/models/block/short_grass.json");
        assertThat(blockModel).containsEntry("parent", "minecraft:block/tinted_cross");
        assertThat(JsonAccess.object(blockModel.get("textures"))).containsEntry("cross", "minecraft:block/short_grass");
        assertThat(JsonAccess.object(readJson("assets/minecraft/models/item/short_grass.json").get("textures")))
                .containsEntry("layer0", "minecraft:block/short_grass");
        assertThat(JsonAccess.object(readJson("assets/minecraft/blockstates/short_grass.json").get("variants"))
                .get("") instanceof Map<?, ?>).isTrue();
        @SuppressWarnings("unchecked")
        Map<String, Object> variant = (Map<String, Object>) JsonAccess
                .object(readJson("assets/minecraft/blockstates/short_grass.json").get("variants")).get("");
        assertThat(variant).containsEntry("model", "minecraft:block/short_grass");
        assertThat(temp.resolve("assets/minecraft/blockstates/grass.json")).doesNotExist();
        // 死键迁值删除：22+ 只读新键，旧值转投新键继续生效，无关键保留。
        Map<String, Object> lang = readJson("assets/minecraft/lang/en_us.json");
        assertThat(lang).containsEntry("block.minecraft.short_grass", "嫩芽");
        assertThat(lang).doesNotContainKey("block.minecraft.grass");
        assertThat(lang).containsEntry("block.minecraft.grass_block", "草方块");
    }

    @Test
    void keepsModernTargetAndRemovesObsoleteGrassFiles() throws IOException {
        writeMcmeta(21);
        writeBytes("assets/minecraft/textures/block/grass.png", OLD_PNG);
        writeText("assets/minecraft/textures/block/grass.png.mcmeta", "{\"animation\":{}}");
        writeBytes("assets/minecraft/textures/block/short_grass.png", MODERN_PNG);
        writeText("assets/minecraft/models/block/grass.json", "{\"textures\":{\"cross\":\"minecraft:block/grass\"}}");
        writeText("assets/minecraft/models/block/short_grass.json",
                "{\"textures\":{\"cross\":\"minecraft:block/short_grass\"}}");
        writeText("assets/minecraft/blockstates/grass.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/grass\"}}}");
        writeText("assets/minecraft/blockstates/short_grass.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/short_grass\"}}}");
        // 双兼容包里指向旧 ID 的陈旧引用仍要改写到新资源 ID（命中作者的现代文件）。
        writeText("assets/minecraft/models/block/custom_patch.json",
                "{\"textures\":{\"plant\":\"minecraft:block/grass\"}}");

        List<String> warnings = upgrade(22);

        // 目标已被现代资源占用：删旧保新，不再以迁移路径冲突中止整包升级。
        assertThat(readBytes("assets/minecraft/textures/block/short_grass.png")).containsExactly(MODERN_PNG);
        assertThat(temp.resolve("assets/minecraft/textures/block/grass.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/block/grass.png.mcmeta")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/blockstates/grass.json")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/models/block/grass.json")).doesNotExist();
        assertThat(readJson("assets/minecraft/blockstates/short_grass.json"))
                .containsKey("variants");
        assertThat(JsonAccess.object(readJson("assets/minecraft/models/block/custom_patch.json").get("textures")))
                .containsEntry("plant", "minecraft:block/short_grass");
        assertThat(warnings).anyMatch(warning -> warning.contains("obsolete"));
    }

    @Test
    void preservesCustomNamespaceAssetsButRewritesVanillaReferences() throws IOException {
        writeMcmeta(21);
        writeBytes("assets/custom_pack/textures/block/grass.png", OLD_PNG);
        writeText("assets/custom_pack/models/block/grass.json",
                "{\"textures\":{\"x\":\"minecraft:block/grass\"}}");
        writeText("assets/custom_pack/lang/en_us.json", "{\"block.minecraft.grass\":\"自定义草\"}");

        List<String> warnings = upgrade(22);

        // B 类文件边界：原版命名空间的重命名不触碰自定义命名空间文件。
        assertThat(readBytes("assets/custom_pack/textures/block/grass.png")).containsExactly(OLD_PNG);
        // 指向原版资源的引用改写是跨命名空间的聚合解析，自定义文件同样生效；
        // 语言键迁移只作用于原版命名空间：自定义语言文件保留旧键并警告留痕
        // （vanilla 侧正常改名无冲突不产生警告）。
        assertThat(JsonAccess.object(readJson("assets/custom_pack/models/block/grass.json").get("textures")))
                .containsEntry("x", "minecraft:block/short_grass");
        Map<String, Object> lang = readJson("assets/custom_pack/lang/en_us.json");
        assertThat(lang).containsEntry("block.minecraft.grass", "自定义草");
        assertThat(lang).doesNotContainKey("block.minecraft.short_grass");
        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains("custom_pack/lang/en_us.json").contains("block.minecraft.grass");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private Map<String, Object> readJson(String relative) throws IOException {
        String content = Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
        return Json.parseObject(content);
    }

    private byte[] readBytes(String relative) throws IOException {
        return Files.readAllBytes(temp.resolve(relative));
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
