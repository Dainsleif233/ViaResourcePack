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

class IntermediateFormat39UpgradeTest {

    private static final String MODELS = "assets/minecraft/models/block/";

    @TempDir
    Path temp;

    @Test
    void rewritesBothUnlitTorchParents() throws IOException {
        writeMcmeta(38);
        writeText(MODELS + "redstone_torch_off.json", "{\"parent\":\"minecraft:block/template_redstone_torch\"}");
        writeText(MODELS + "redstone_wall_torch_off.json",
                "{\"parent\":\"minecraft:block/template_redstone_torch_wall\"}");

        List<String> warnings = upgrade(39);

        assertThat(readText(MODELS + "redstone_torch_off.json")).contains("minecraft:block/template_torch_unlit");
        assertThat(readText(MODELS + "redstone_wall_torch_off.json"))
                .contains("minecraft:block/template_torch_wall_unlit");
        assertThat(warnings).anyMatch(w -> w.contains("redstone_torch_off.json") && w.contains("template_torch_unlit"));
        assertThat(warnings).anyMatch(w -> w.contains("redstone_wall_torch_off.json"));
    }

    @Test
    void keepsAModelTheAuthorAlreadyAdapted() throws IOException {
        writeMcmeta(38);
        String content = "{\"parent\":\"minecraft:block/template_torch_unlit\"}";
        writeText(MODELS + "redstone_torch_off.json", content);

        List<String> warnings = upgrade(39);

        assertThat(temp.resolve(MODELS + "redstone_torch_off.json")).hasContent(content);
        assertThat(warnings).noneMatch(w -> w.contains("redstone_torch_off.json"));
    }

    @Test
    void keepsAModelWithADifferentParent() throws IOException {
        writeMcmeta(38);
        String content = "{\"parent\":\"minecraft:block/template_torch\"}";
        writeText(MODELS + "redstone_torch_off.json", content);

        upgrade(39);

        assertThat(temp.resolve(MODELS + "redstone_torch_off.json")).hasContent(content);
    }

    @Test
    void leavesTheLitTorchModelsAlone() throws IOException {
        writeMcmeta(38);
        String content = "{\"parent\":\"minecraft:block/template_redstone_torch\"}";
        writeText(MODELS + "redstone_torch.json", content);

        upgrade(39);

        assertThat(temp.resolve(MODELS + "redstone_torch.json")).hasContent(content);
    }

    @Test
    void leavesCustomNamespaceCopiesAlone() throws IOException {
        writeMcmeta(38);
        String relative = "assets/custom_pack/models/block/redstone_torch_off.json";
        String content = "{\"parent\":\"minecraft:block/template_redstone_torch\"}";
        writeText(relative, content);

        List<String> warnings = upgrade(39);

        assertThat(temp.resolve(relative)).hasContent(content);
        assertThat(warnings).noneMatch(w -> w.contains("redstone_torch_off.json"));
    }

    @Test
    void keepsUnparsableJsonAndWarns() throws IOException {
        writeMcmeta(38);
        String content = "{\"parent\":";
        writeText(MODELS + "redstone_torch_off.json", content);

        List<String> warnings = upgrade(39);

        assertThat(temp.resolve(MODELS + "redstone_torch_off.json")).hasContent(content);
        assertThat(warnings).anyMatch(w -> w.contains("could not be safely parsed"));
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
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