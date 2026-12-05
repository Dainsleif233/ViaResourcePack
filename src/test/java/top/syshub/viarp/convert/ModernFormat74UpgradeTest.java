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

/**
 * 格式 74.0（25w46a）：方块模型引用 items 图集的贴图会被整模型拒绝，
 * 迁移把作者贴图复制到 block/ 并改写引用。
 */
class ModernFormat74UpgradeTest {

    private static final String BLOCKSTATE = "assets/minecraft/blockstates/test_block.json";
    private static final String MODEL = "assets/minecraft/models/block/test_block.json";
    private static final String PARENT = "assets/minecraft/models/block/test_parent.json";
    private static final String ITEM_TEXTURE = "assets/minecraft/textures/item/test_texture.png";
    private static final String BLOCK_TEXTURE = "assets/minecraft/textures/block/test_texture.png";
    private static final String ITEMS = "assets/minecraft/items/test_item.json";

    @TempDir
    Path temp;

    @Test
    void rewritesItemTextureReferenceAndCopiesTexture() throws IOException {
        writeModernMcmeta(73, 0);
        writeText(BLOCKSTATE, "{\"variants\":{\"\":{\"model\":\"minecraft:block/test_block\"}}}");
        writeText(MODEL, "{\"parent\":\"minecraft:block/test_parent\",\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText(PARENT, "{\"textures\":{\"particle\":\"minecraft:item/test_texture\"}}");
        writeText(ITEM_TEXTURE, "item-png");

        List<String> warnings = upgrade(74, 0);

        assertThat(temp.resolve(BLOCK_TEXTURE)).exists();
        assertThat(readText(BLOCK_TEXTURE)).isEqualTo("item-png");
        assertThat(readText(MODEL)).contains("block/test_texture").doesNotContain("item/test_texture");
        assertThat(readText(PARENT)).contains("block/test_texture").doesNotContain("item/test_texture");
        assertThat(temp.resolve(ITEM_TEXTURE)).exists();
        assertThat(warnings).anyMatch(w -> w.contains("Format 74 [" + MODEL + "]")
                && w.contains("rewrote the reference to block/test_texture"));
    }

    @Test
    void copiesTheSidecarAsWell() throws IOException {
        writeModernMcmeta(73, 0);
        writeBlockstate();
        writeText(MODEL, "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText(ITEM_TEXTURE, "item-png");
        writeText(ITEM_TEXTURE + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        upgrade(74, 0);

        assertThat(readText(BLOCK_TEXTURE + ".mcmeta")).isEqualTo("{\"animation\":{\"frametime\":2}}");
    }

    @Test
    void keepsReferenceWhenBlockTextureAlreadyExists() throws IOException {
        writeModernMcmeta(73, 0);
        writeBlockstate();
        writeText(MODEL, "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText(ITEM_TEXTURE, "item-png");
        writeText(BLOCK_TEXTURE, "author-block-png");

        List<String> warnings = upgrade(74, 0);

        assertThat(readText(BLOCK_TEXTURE)).isEqualTo("author-block-png");
        assertThat(readText(MODEL)).contains("item/test_texture");
        assertThat(warnings).anyMatch(w -> w.contains("already exists"));
    }

    @Test
    void leavesModelSharedWithItemEntrypointAlone() throws IOException {
        writeModernMcmeta(73, 0);
        writeBlockstate();
        writeText(MODEL, "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText(ITEMS, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:block/test_block\"}}");
        writeText(ITEM_TEXTURE, "item-png");

        List<String> warnings = upgrade(74, 0);

        assertThat(temp.resolve(BLOCK_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("item/test_texture");
        assertThat(warnings).anyMatch(w -> w.contains("also used by an item entrypoint"));
    }

    @Test
    void leavesUnreferencedModelAlone() throws IOException {
        writeModernMcmeta(73, 0);
        writeText(MODEL, "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText(ITEM_TEXTURE, "item-png");

        List<String> warnings = upgrade(74, 0);

        assertThat(temp.resolve(BLOCK_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("item/test_texture");
        assertThat(warnings).noneMatch(w -> w.contains("Format 74"));
    }

    @Test
    void leavesCustomNamespaceItemReferenceAlone() throws IOException {
        writeModernMcmeta(73, 0);
        writeBlockstate();
        writeText(MODEL, "{\"textures\":{\"all\":\"custom:item/test_texture\"}}");

        upgrade(74, 0);

        assertThat(temp.resolve(BLOCK_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("custom:item/test_texture");
    }

    @Test
    void warnsWhenSourceTextureIsMissing() throws IOException {
        writeModernMcmeta(73, 0);
        writeBlockstate();
        writeText(MODEL, "{\"textures\":{\"all\":\"item/test_texture\"}}");

        List<String> warnings = upgrade(74, 0);

        assertThat(temp.resolve(BLOCK_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("item/test_texture");
        assertThat(warnings).anyMatch(w -> w.contains("does not exist"));
    }

    @Test
    void handlesMultipartBlockstate() throws IOException {
        writeModernMcmeta(73, 0);
        writeText(BLOCKSTATE, "{\"multipart\":[{\"apply\":{\"model\":\"minecraft:block/test_block\"}}]}");
        writeText(MODEL, "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText(ITEM_TEXTURE, "item-png");

        upgrade(74, 0);

        assertThat(readText(MODEL)).contains("block/test_texture");
    }

    @Test
    void copiesTextureOnceForTwoModels() throws IOException {
        writeModernMcmeta(73, 0);
        writeText(BLOCKSTATE, "{\"variants\":{\"\":[{\"model\":\"minecraft:block/test_block\"},"
                + "{\"model\":\"minecraft:block/test_second\"}]}}");
        writeText(MODEL, "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText("assets/minecraft/models/block/test_second.json",
                "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText(ITEM_TEXTURE, "item-png");

        List<String> warnings = upgrade(74, 0);

        assertThat(readText(MODEL)).contains("block/test_texture");
        assertThat(readText("assets/minecraft/models/block/test_second.json")).contains("block/test_texture");
        assertThat(warnings).noneMatch(w -> w.contains("already exists"));
        assertThat(warnings.stream().filter(w -> w.contains("copied it to")).count()).isEqualTo(2L);
    }

    private void writeBlockstate() throws IOException {
        writeText(BLOCKSTATE, "{\"variants\":{\"\":{\"model\":\"minecraft:block/test_block\"}}}");
    }

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }

    private String readText(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
