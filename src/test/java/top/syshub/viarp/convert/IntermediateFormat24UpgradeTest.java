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

/** 1.20.5(24) scute → turtle_scute 走共享 renameVanillaResource：锁定双兼容包不冲突的保新删旧行为。 */
class IntermediateFormat24UpgradeTest {

    private static final byte[] OLD_PNG = {5, 6, 7, 8};
    private static final byte[] MODERN_PNG = {3, 1, 4};

    @TempDir
    Path temp;

    @Test
    void keepsModernScuteAndRemovesObsoletePair() throws IOException {
        writeMcmeta(22);
        writeBytes("assets/minecraft/textures/item/scute.png", OLD_PNG);
        writeText("assets/minecraft/textures/item/scute.png.mcmeta", "{\"animation\":{}}");
        writeText("assets/minecraft/models/item/scute.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/scute\"}}");
        writeBytes("assets/minecraft/textures/item/turtle_scute.png", MODERN_PNG);
        writeText("assets/minecraft/models/item/turtle_scute.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/turtle_scute\"}}");

        List<String> warnings = upgrade(24);

        // 与格式 22 grass 同路径：目标被包内现代资源占用时删旧保新，不以路径冲突中止升级。
        assertThat(readBytes("assets/minecraft/textures/item/turtle_scute.png")).containsExactly(MODERN_PNG);
        assertThat(temp.resolve("assets/minecraft/textures/item/scute.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/item/scute.png.mcmeta")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/models/item/scute.json")).doesNotExist();
        assertThat(JsonAccess.object(readJson("assets/minecraft/models/item/turtle_scute.json").get("textures")))
                .containsEntry("layer0", "minecraft:item/turtle_scute");
        assertThat(warnings).anyMatch(warning -> warning.contains("obsolete"));
    }

    @Test
    void renamesScuteWhenTargetFree() throws IOException {
        writeMcmeta(22);
        writeBytes("assets/minecraft/textures/item/scute.png", OLD_PNG);
        writeText("assets/minecraft/models/item/scute.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/scute\"}}");

        List<String> warnings = upgrade(24);

        assertThat(warnings).isEmpty();
        assertThat(readBytes("assets/minecraft/textures/item/turtle_scute.png")).containsExactly(OLD_PNG);
        assertThat(temp.resolve("assets/minecraft/textures/item/scute.png")).doesNotExist();
        assertThat(JsonAccess.object(readJson("assets/minecraft/models/item/turtle_scute.json").get("textures")))
                .containsEntry("layer0", "minecraft:item/turtle_scute");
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
