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
 * 格式 73.0（25w45a）：blocks 图集拆出 items 图集，物品模型的 quad 跨图集时烘焙抛异常，
 * 迁移把作者贴图复制到目标图集目录并改写引用。
 */
class ModernFormat73UpgradeTest {

    private static final String BLOCKSTATE = "assets/minecraft/blockstates/test_block.json";
    private static final String ITEMS_ENTRY = "assets/minecraft/items/test_item.json";
    private static final String MODEL = "assets/minecraft/models/item/test_item.json";
    private static final String PARENT = "assets/minecraft/models/item/test_parent.json";
    private static final String ITEM_TEXTURE = "assets/minecraft/textures/item/test_base.png";
    private static final String BLOCK_TEXTURE = "assets/minecraft/textures/block/test_overlay.png";
    private static final String COPIED_TEXTURE = "assets/minecraft/textures/item/test_overlay.png";

    @TempDir
    Path temp;

    @Test
    void copiesBlockTextureAndRewritesMixedItemModel() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(MODEL, "{\"parent\":\"minecraft:item/generated\",\"textures\":{"
                + "\"layer0\":\"minecraft:item/test_base\",\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");
        writeText(BLOCK_TEXTURE, "overlay-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(temp.resolve(COPIED_TEXTURE)).exists();
        assertThat(readText(COPIED_TEXTURE)).isEqualTo("overlay-png");
        assertThat(readText(MODEL)).contains("item/test_overlay").doesNotContain("block/test_overlay");
        assertThat(warnings).noneMatch(w -> w.contains("Format 73"));
    }

    @Test
    void copiesSidecarAsWell() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(MODEL, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");
        writeText(BLOCK_TEXTURE, "overlay-png");
        writeText(BLOCK_TEXTURE + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        upgrade(73, 0);

        assertThat(readText(COPIED_TEXTURE + ".mcmeta")).isEqualTo("{\"animation\":{\"frametime\":2}}");
    }

    @Test
    void rewritesParentThatDeclaresTheBlockLayer() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(MODEL, "{\"parent\":\"minecraft:item/test_parent\"}");
        writeText(PARENT, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");
        writeText(BLOCK_TEXTURE, "overlay-png");

        upgrade(73, 0);

        assertThat(readText(PARENT)).contains("item/test_overlay").doesNotContain("block/test_overlay");
    }

    @Test
    void keepsReferenceWhenTargetTextureAlreadyExists() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(MODEL, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");
        writeText(BLOCK_TEXTURE, "overlay-png");
        writeText(COPIED_TEXTURE, "author-item-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(readText(COPIED_TEXTURE)).isEqualTo("author-item-png");
        assertThat(readText(MODEL)).contains("block/test_overlay");
        assertThat(warnings).anyMatch(w -> w.contains("already exists"));
    }

    @Test
    void warnsWhenSourceTextureIsMissing() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(MODEL, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(temp.resolve(COPIED_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("block/test_overlay");
        assertThat(warnings).anyMatch(w -> w.contains("does not exist"));
    }

    @Test
    void leavesModelSharedWithBlockEntrypointAlone() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(BLOCKSTATE, "{\"variants\":{\"\":{\"model\":\"minecraft:item/test_item\"}}}");
        writeText(MODEL, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");
        writeText(BLOCK_TEXTURE, "overlay-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(temp.resolve(COPIED_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("block/test_overlay");
        assertThat(warnings).anyMatch(w -> w.contains("also used by a block entrypoint"));
    }

    @Test
    void leavesCustomNamespaceReferenceAlone() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(MODEL, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"custom:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(temp.resolve(COPIED_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("custom:block/test_overlay");
        assertThat(warnings).noneMatch(w -> w.contains("Format 73"));
    }

    @Test
    void leavesNonMixedModelAlone() throws IOException {
        writeModernMcmeta(72, 0);
        writeItemEntry();
        writeText(MODEL, "{\"textures\":{\"layer0\":\"minecraft:block/test_overlay\"}}");
        writeText(BLOCK_TEXTURE, "overlay-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(temp.resolve(COPIED_TEXTURE)).doesNotExist();
        assertThat(readText(MODEL)).contains("block/test_overlay");
        assertThat(warnings).noneMatch(w -> w.contains("Format 73"));
    }

    @Test
    void leavesUnreferencedModelAlone() throws IOException {
        writeModernMcmeta(72, 0);
        writeText(MODEL, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText(ITEM_TEXTURE, "base-png");
        writeText(BLOCK_TEXTURE, "overlay-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(temp.resolve(COPIED_TEXTURE)).doesNotExist();
        assertThat(warnings).noneMatch(w -> w.contains("Format 73"));
    }

    private void writeItemEntry() throws IOException {
        writeText(ITEMS_ENTRY, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/test_item\"}}");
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
