package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

/** 25w15a：block.sand.wind 声音事件改名为 block.dry_grass.ambient（只改事件键，OGG 文件不动）。 */
class IntermediateFormat56UpgradeTest {

    private static final String VANILLA = "assets/minecraft/";
    private static final String CUSTOM = "assets/custom_pack/";

    @TempDir
    Path temp;

    @Test
    void renamesSandWindEventKeyInVanillaSoundsJson() throws IOException {
        writeMcmeta(55);
        writeText(VANILLA + "sounds.json", "{\"block.sand.wind\":{\"sounds\":[{\"name\":\"block/sand/wind1\",\"volume\":0.5}]},"
                + "\"block.sand.place\":{\"sounds\":[\"block/sand/place\"]}}");

        upgrade(56);

        String upgraded = readText(VANILLA + "sounds.json");
        assertThat(upgraded).contains("\"block.dry_grass.ambient\"");
        // 事件内容原样跟着改名，其余事件不动。
        assertThat(upgraded).contains("block/sand/wind1").contains("\"volume\": 0.5");
        assertThat(upgraded).contains("\"block.sand.place\"");
        assertThat(upgraded).doesNotContain("\"block.sand.wind\"");
    }

    @Test
    void newTargetKeyWinsAsAuthoredAndOldKeyIsDropped() throws IOException {
        writeMcmeta(55);
        writeText(VANILLA + "sounds.json", "{\"block.sand.wind\":{\"sounds\":[\"a\"]},"
                + "\"block.dry_grass.ambient\":{\"sounds\":[\"b\"]}}");

        upgrade(56);

        String upgraded = readText(VANILLA + "sounds.json");
        // 新键已存在时只删旧键，作者写的新键内容原样保留（不反向覆盖）。
        assertThat(upgraded).doesNotContain("block.sand.wind");
        assertThat(upgraded).contains("\"b\"").doesNotContain("\"a\"");
    }

    @Test
    void keepsCustomNamespaceOwnKeyButRewritesVanillaEventReference() throws IOException {
        writeMcmeta(55);
        writeText(CUSTOM + "sounds.json", "{\"block.sand.wind\":{\"sounds\":[\"custom/own\"]},"
                + "\"custom.horn\":{\"sounds\":[{\"type\":\"event\",\"name\":\"block.sand.wind\"}]}}");

        upgrade(56);

        String upgraded = readText(CUSTOM + "sounds.json");
        // 自定义命名空间自己的同名键是它自己的资源，不参与原版改名；指向原版事件的引用随改名改写。
        assertThat(upgraded).contains("\"block.sand.wind\"").contains("custom/own");
        assertThat(upgraded).contains("block.dry_grass.ambient");
    }

    @Test
    void leavesOggFilesUntouched() throws IOException {
        writeMcmeta(55);
        writeText(VANILLA + "sounds/block/sand/wind1.ogg", "wind");

        List<String> warnings = upgrade(56);

        // 本节点只改事件键：没有文件映射表，OGG 原地保留。
        assertThat(temp.resolve(VANILLA + "sounds/block/sand/wind1.ogg")).exists();
        assertThat(readText(VANILLA + "sounds/block/sand/wind1.ogg")).isEqualTo("wind");
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesPackUntouchedWithoutSoundsJson() throws IOException {
        writeMcmeta(55);
        writeText(VANILLA + "textures/block/stone.png", "stone");

        List<String> warnings = upgrade(56);

        assertThat(warnings).isEmpty();
        assertThat(readText(VANILLA + "textures/block/stone.png")).isEqualTo("stone");
    }

    private String readText(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
