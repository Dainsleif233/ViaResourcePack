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

/**
 * 67.0 把链条方块/物品改名为 iron_chain：旧路径覆写要整体挪到新路径并同步改引用，
 * 目标已存在时删旧保新，且只处理 minecraft 命名空间。
 */
class ModernFormat67UpgradeTest {

    private static final String MINECRAFT = "assets/minecraft/";

    @TempDir
    Path temp;

    @Test
    void renamesChainResourcesAndRewritesReferences() throws IOException {
        writeMcmeta(66);
        writeText(MINECRAFT + "blockstates/chain.json",
                "{\"variants\":{\"axis=y\":{\"model\":\"minecraft:block/chain\"}}}");
        writeText(MINECRAFT + "items/chain.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/chain\"}}");
        writeText(MINECRAFT + "models/block/chain.json",
                "{\"parent\":\"minecraft:block/template_chain\",\"textures\":{\"texture\":\"minecraft:block/chain\"}}");
        writeText(MINECRAFT + "models/item/chain.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/chain\"}}");
        writeText(MINECRAFT + "models/block/custom.json", "{\"parent\":\"minecraft:block/chain\"}");
        writeText(MINECRAFT + "textures/block/chain.png", "png");
        writeText(MINECRAFT + "textures/block/chain.png.mcmeta", "{\"gui\":{\"scaling\":{\"width\":16,\"height\":16}}}");
        writeText(MINECRAFT + "textures/item/chain.png", "png");

        List<String> warnings = upgrade();

        for (String old : new String[]{"blockstates/chain.json", "items/chain.json", "models/block/chain.json",
                "models/item/chain.json", "textures/block/chain.png", "textures/block/chain.png.mcmeta",
                "textures/item/chain.png"}) {
            assertThat(temp.resolve(MINECRAFT + old)).doesNotExist();
        }
        assertThat(temp.resolve(MINECRAFT + "blockstates/iron_chain.json")).exists();
        assertThat(temp.resolve(MINECRAFT + "items/iron_chain.json")).exists();
        assertThat(temp.resolve(MINECRAFT + "models/block/iron_chain.json")).exists();
        assertThat(temp.resolve(MINECRAFT + "models/item/iron_chain.json")).exists();
        assertThat(temp.resolve(MINECRAFT + "textures/block/iron_chain.png")).exists();
        assertThat(temp.resolve(MINECRAFT + "textures/block/iron_chain.png.mcmeta")).exists();
        assertThat(temp.resolve(MINECRAFT + "textures/item/iron_chain.png")).exists();

        Map<String, Object> state = Json.parseObject(readText(MINECRAFT + "blockstates/iron_chain.json"));
        Map<String, Object> axis = JsonAccess.object(JsonAccess.object(state, "variants"), "axis=y");
        assertThat(JsonAccess.string(axis, "model", "")).isEqualTo("minecraft:block/iron_chain");
        Map<String, Object> item = Json.parseObject(readText(MINECRAFT + "items/iron_chain.json"));
        assertThat(JsonAccess.string(JsonAccess.object(item, "model"), "model", ""))
                .isEqualTo("minecraft:item/iron_chain");
        Map<String, Object> custom = Json.parseObject(readText(MINECRAFT + "models/block/custom.json"));
        assertThat(JsonAccess.string(custom, "parent", "")).isEqualTo("minecraft:block/iron_chain");
        assertThat(warnings).noneMatch(w -> w.contains("67.0"));
    }

    @Test
    void keepsRenamedDestinationAndDropsLegacyFiles() throws IOException {
        writeMcmeta(66);
        String destination = "{\"variants\":{\"axis=y\":{\"model\":\"minecraft:block/iron_chain\"}}}";
        writeText(MINECRAFT + "blockstates/chain.json", "{\"variants\":{}}");
        writeText(MINECRAFT + "blockstates/iron_chain.json", destination);

        List<String> warnings = upgrade();

        assertThat(temp.resolve(MINECRAFT + "blockstates/chain.json")).doesNotExist();
        assertThat(readText(MINECRAFT + "blockstates/iron_chain.json")).isEqualTo(destination);
        assertThat(warnings).anyMatch(w -> w.contains("67.0") && w.contains("already exists"));
    }

    @Test
    void leavesOtherNamespacesAlone() throws IOException {
        writeMcmeta(66);
        String custom = "assets/example/models/block/chain.json";
        writeText(custom, "{\"textures\":{\"texture\":\"minecraft:block/chain\"}}");

        List<String> warnings = upgrade();

        assertThat(temp.resolve(custom)).exists();
        Map<String, Object> root = Json.parseObject(readText(custom));
        assertThat(JsonAccess.string(JsonAccess.object(root, "textures"), "texture", ""))
                .isEqualTo("minecraft:block/chain");
        assertThat(warnings).noneMatch(w -> w.contains("67.0"));
    }

    @Test
    void doesNotRewriteSimilarIds() throws IOException {
        writeMcmeta(66);
        String model = MINECRAFT + "models/block/similar.json";
        String original = "{\"textures\":{\"a\":\"minecraft:block/copper_chain\","
                + "\"b\":\"minecraft:chain_command_block\",\"c\":\"minecraft:item/chainmail_helmet\"}}";
        writeText(model, original);

        upgrade();

        assertThat(readText(model)).isEqualTo(original);
    }

    @Test
    void doesNothingWithoutChainResources() throws IOException {
        writeMcmeta(66);
        String other = MINECRAFT + "models/block/stone.json";
        writeText(other, "{\"parent\":\"minecraft:block/cube_all\"}");

        List<String> warnings = upgrade();

        assertThat(readText(other)).isEqualTo("{\"parent\":\"minecraft:block/cube_all\"}");
        assertThat(warnings).noneMatch(w -> w.contains("67.0"));
    }

    @Test
    void isIdempotentForAdaptedPacks() throws IOException {
        writeMcmeta(66);
        String adapted = MINECRAFT + "models/block/iron_chain.json";
        writeText(adapted, "{\"parent\":\"minecraft:block/template_chain\",\"textures\":{\"texture\":\"minecraft:block/iron_chain\"}}");

        List<String> warnings = upgrade();

        assertThat(temp.resolve(adapted)).exists();
        assertThat(warnings).noneMatch(w -> w.contains("67.0"));
    }

    @Test
    void retainsUnreadableJson() throws IOException {
        writeMcmeta(66);
        String broken = MINECRAFT + "models/block/broken.json";
        writeText(broken, "{\"parent\":\"minecraft:block/chain\"");

        List<String> warnings = upgrade();

        assertThat(readText(broken)).isEqualTo("{\"parent\":\"minecraft:block/chain\"");
        assertThat(warnings).anyMatch(w -> w.contains(broken) && w.contains("retaining raw text"));
    }

    private void writeMcmeta(int format) throws IOException {
        // 65.0 起 pack_format 不再是现代格式的声明来源，必须写 min_format/max_format。
        writeText("pack.mcmeta", "{\"pack\":{\"min_format\":[" + format + ",0],\"max_format\":["
                + format + ",0],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(67, 0), false);
    }
}
