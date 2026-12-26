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

class IntermediateFormat46UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String MODEL = "{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/stone\"}";

    @TempDir
    Path temp;

    @Test
    void renamesHolderTypeToContextEntityType() throws IOException {
        writeMcmeta(45);
        writeText(MC + "items/widget.json", "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:holder_type\","
                + "\"cases\":[{\"when\":\"minecraft:player\",\"model\":" + MODEL + "}],\"fallback\":" + MODEL + "}}");

        List<String> warnings = upgrade(46);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/widget.json"), "model");
        assertThat(JsonAccess.string(model, "property", "")).isEqualTo("minecraft:context_entity_type");
        assertThat(JsonAccess.array(model, "cases")).hasSize(1);
        assertThat(warnings).anyMatch(w -> w.contains("widget.json") && w.contains("holder_type"));
    }

    @Test
    void namespacesABareHolderTypeProperty() throws IOException {
        writeMcmeta(45);
        writeText(MC + "items/widget.json", "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"holder_type\","
                + "\"cases\":[],\"fallback\":" + MODEL + "}}");

        upgrade(46);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/widget.json"), "model");
        assertThat(JsonAccess.string(model, "property", "")).isEqualTo("minecraft:context_entity_type");
    }

    @Test
    void declaresDaytimeWhenNaturalOnlyWasFalse() throws IOException {
        writeMcmeta(45);
        writeText(MC + "items/clock.json", "{\"model\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\","
                + "\"natural_only\":false,\"scale\":64,\"entries\":[{\"threshold\":0,\"model\":" + MODEL + "}]}}");

        upgrade(46);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/clock.json"), "model");
        assertThat(JsonAccess.string(model, "type", "")).isEqualTo("minecraft:range_dispatch");
        assertThat(JsonAccess.string(model, "source", "")).isEqualTo("daytime");
        assertThat(model).doesNotContainKey("natural_only");
    }

    @Test
    void wrapsTimeInADimensionSelectWhenNaturalOnlyWasImplicit() throws IOException {
        writeMcmeta(45);
        writeText(MC + "items/clock.json", "{\"model\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\","
                + "\"scale\":64,\"entries\":[{\"threshold\":0,\"model\":" + MODEL + "}]}}");

        List<String> warnings = upgrade(46);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/clock.json"), "model");
        assertThat(JsonAccess.string(model, "type", "")).isEqualTo("minecraft:select");
        assertThat(JsonAccess.string(model, "property", "")).isEqualTo("minecraft:context_dimension");
        Map<String, Object> first = JsonAccess.object(JsonAccess.array(model, "cases").get(0));
        assertThat(JsonAccess.string(first, "when", "")).isEqualTo("minecraft:overworld");
        Map<String, Object> overworld = JsonAccess.object(first, "model");
        assertThat(JsonAccess.string(overworld, "source", "")).isEqualTo("daytime");
        assertThat(overworld).doesNotContainKey("natural_only");
        assertThat(JsonAccess.integer(overworld, "scale", -1)).isEqualTo(64);
        assertThat(JsonAccess.array(overworld, "entries")).hasSize(1);
        Map<String, Object> fallback = JsonAccess.object(model, "fallback");
        assertThat(JsonAccess.string(fallback, "source", "")).isEqualTo("random");
        assertThat(JsonAccess.integer(fallback, "scale", -1)).isEqualTo(64);
        assertThat(JsonAccess.array(fallback, "entries")).hasSize(1);
        assertThat(warnings).anyMatch(w -> w.contains("clock.json") && w.contains("context_dimension"));
    }

    @Test
    void keepsAnExplicitSourceAndDropsTheIgnoredNaturalOnly() throws IOException {
        writeMcmeta(45);
        writeText(MC + "items/clock.json", "{\"model\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\","
                + "\"natural_only\":true,\"source\":\"moon_phase\",\"entries\":[]}}");

        upgrade(46);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/clock.json"), "model");
        assertThat(JsonAccess.string(model, "type", "")).isEqualTo("minecraft:range_dispatch");
        assertThat(JsonAccess.string(model, "source", "")).isEqualTo("moon_phase");
        assertThat(model).doesNotContainKey("natural_only");
    }

    @Test
    void warnsAboutAPatternThatCannotBeFormattedOnce() throws IOException {
        writeMcmeta(45);
        String original = "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:local_time\","
                + "\"pattern\":\"nn\",\"cases\":[],\"fallback\":" + MODEL + "}}";
        writeText(MC + "items/clock.json", original);

        List<String> warnings = upgrade(46);

        assertThat(readText(MC + "items/clock.json")).isEqualTo(original);
        assertThat(warnings).anyMatch(w -> w.contains("clock.json") && w.contains("local_time") && w.contains("nn"));
    }

    @Test
    void keepsAValidLocalTimePatternUntouched() throws IOException {
        writeMcmeta(45);
        String original = "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:local_time\","
                + "\"pattern\":\"yyyy-MM-dd HH:mm\",\"time_zone\":\"Asia/Tokyo\",\"cases\":[],\"fallback\":" + MODEL + "}}";
        writeText(MC + "items/clock.json", original);

        List<String> warnings = upgrade(46);

        assertThat(readText(MC + "items/clock.json")).isEqualTo(original);
        assertThat(warnings).noneMatch(w -> w.contains("clock.json"));
    }

    @Test
    void rewritesItemsInEveryNamespaceBecauseTheRegistryIsShared() throws IOException {
        writeMcmeta(45);
        writeText("assets/custom_pack/items/widget.json", "{\"model\":{\"type\":\"minecraft:select\","
                + "\"property\":\"minecraft:holder_type\",\"cases\":[],\"fallback\":" + MODEL + "}}");

        upgrade(46);

        Map<String, Object> model = JsonAccess.object(readJson("assets/custom_pack/items/widget.json"), "model");
        assertThat(JsonAccess.string(model, "property", "")).isEqualTo("minecraft:context_entity_type");
    }

    @Test
    void rewritesNestedModels() throws IOException {
        writeMcmeta(45);
        writeText(MC + "items/widget.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:damaged\","
                + "\"on_true\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\",\"entries\":[]},"
                + "\"on_false\":" + MODEL + "}}");

        upgrade(46);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/widget.json"), "model");
        Map<String, Object> onTrue = JsonAccess.object(model, "on_true");
        assertThat(JsonAccess.string(onTrue, "type", "")).isEqualTo("minecraft:select");
        assertThat(JsonAccess.string(onTrue, "property", "")).isEqualTo("minecraft:context_dimension");
    }

    @Test
    void leavesOrdinaryModelsAlone() throws IOException {
        writeMcmeta(45);
        writeText(MC + "models/item/stone.json", "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/stone\"}}");

        List<String> warnings = upgrade(46);

        assertThat(JsonAccess.object(readJson(MC + "models/item/stone.json"), "textures")).containsKey("layer0");
        assertThat(warnings).noneMatch(w -> w.contains("models/item/stone.json"));
    }

    private Map<String, Object> readJson(String relative) throws IOException {
        return JsonAccess.object(Json.parse(readText(relative)));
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
