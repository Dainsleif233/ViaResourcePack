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

class IntermediateFormat49UpgradeTest {

    private static final String MC = "assets/minecraft/";

    @TempDir
    Path temp;

    @Test
    void renamesVariantKeysAndMultipartConditions() throws IOException {
        writeMcmeta(48);
        writeText(MC + "blockstates/test_block.json", "{"
                + "\"variants\":{"
                + "\"test_block_mode=accept\":{\"model\":\"minecraft:block/test_block_accept\"},"
                + "\"test_block_mode=fail\":{\"model\":\"minecraft:block/test_block_fail\"}},"
                + "\"multipart\":["
                + "{\"when\":{\"OR\":[{\"test_block_mode\":\"accept\"},{\"axis\":\"x\"}]},\"apply\":{\"model\":\"minecraft:block/x\"}},"
                + "{\"when\":\"test_block_mode=log|start\",\"apply\":{\"model\":\"minecraft:block/y\"}}]}");

        List<String> warnings = upgrade(49);

        Map<String, Object> variants = JsonAccess.object(readJson(MC + "blockstates/test_block.json"), "variants");
        assertThat(variants).containsOnlyKeys("mode=accept", "mode=fail");
        assertThat(JsonAccess.object(variants.get("mode=accept")).get("model"))
                .isEqualTo("minecraft:block/test_block_accept");
        List<?> multipart = JsonAccess.array(readJson(MC + "blockstates/test_block.json"), "multipart");
        Map<String, Object> firstWhen = JsonAccess.object(JsonAccess.object(multipart.get(0)), "when");
        List<?> or = JsonAccess.array(firstWhen, "OR");
        assertThat(JsonAccess.object(or.get(0)).get("mode")).isEqualTo("accept");
        assertThat(JsonAccess.object(or.get(1)).get("axis")).isEqualTo("x");
        assertThat(JsonAccess.object(multipart.get(1)).get("when")).isEqualTo("mode=log|start");
        assertThat(warnings).anyMatch(w -> w.contains("test_block.json") && w.contains("test_block_mode"));
    }

    @Test
    void renamesTheItemModelBlockStateProperty() throws IOException {
        writeMcmeta(48);
        writeText(MC + "items/test_block.json", "{"
                + "\"model\":{\"type\":\"minecraft:select\",\"block_state_property\":\"test_block_mode\","
                + "\"cases\":[{\"when\":\"accept\",\"model\":{\"type\":\"minecraft:model\","
                + "\"model\":\"minecraft:block/test_block_accept\"}}],"
                + "\"fallback\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:block/test_block_start\"},"
                + "\"property\":\"minecraft:block_state\"}}");

        List<String> warnings = upgrade(49);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/test_block.json"), "model");
        assertThat(model.get("block_state_property")).isEqualTo("mode");
        assertThat(model.get("property")).isEqualTo("minecraft:block_state");
        assertThat(warnings).anyMatch(w -> w.contains("items/test_block.json") && w.contains("block_state_property"));
    }

    @Test
    void keepsAuthorAdaptedKeysAndDropsTheObsoleteOnes() throws IOException {
        writeMcmeta(48);
        writeText(MC + "blockstates/test_block.json", "{"
                + "\"variants\":{"
                + "\"test_block_mode=accept\":{\"model\":\"minecraft:block/legacy\"},"
                + "\"mode=accept\":{\"model\":\"minecraft:block/adapted\"}}}");
        writeText(MC + "items/test_block.json", "{"
                + "\"model\":{\"type\":\"minecraft:select\",\"block_state_property\":\"mode\","
                + "\"cases\":[{\"when\":\"accept\",\"model\":{\"type\":\"minecraft:model\","
                + "\"model\":\"minecraft:block/adapted\"}}]}}");

        upgrade(49);

        Map<String, Object> variants = JsonAccess.object(readJson(MC + "blockstates/test_block.json"), "variants");
        assertThat(variants).containsOnlyKeys("mode=accept");
        assertThat(JsonAccess.object(variants.get("mode=accept")).get("model"))
                .isEqualTo("minecraft:block/adapted");
        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/test_block.json"), "model");
        assertThat(model.get("block_state_property")).isEqualTo("mode");
    }

    @Test
    void leavesCustomNamespacesAndOtherBlocksAlone() throws IOException {
        writeMcmeta(48);
        String custom = "assets/custom_pack/blockstates/test_block.json";
        writeText(custom, "{\"variants\":{\"test_block_mode=accept\":{\"model\":\"custom:block/x\"}}}");
        String other = MC + "blockstates/other_block.json";
        writeText(other, "{\"variants\":{\"test_block_mode=accept\":{\"model\":\"minecraft:block/x\"}}}");

        List<String> warnings = upgrade(49);

        Map<String, Object> customVariants = JsonAccess.object(readJson(custom), "variants");
        assertThat(customVariants).containsOnlyKeys("test_block_mode=accept");
        Map<String, Object> otherVariants = JsonAccess.object(readJson(other), "variants");
        assertThat(otherVariants).containsOnlyKeys("test_block_mode=accept");
        assertThat(warnings).noneMatch(w -> w.contains("test_block_mode"));
    }

    private Map<String, Object> readJson(String relative) throws IOException {
        return JsonAccess.object(Json.parse(readText(relative)));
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
