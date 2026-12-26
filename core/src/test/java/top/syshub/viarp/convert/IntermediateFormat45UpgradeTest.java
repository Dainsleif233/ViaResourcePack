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

class IntermediateFormat45UpgradeTest {

    private static final String MC = "assets/minecraft/";

    @TempDir
    Path temp;

    @Test
    void removesTheUnknownSizeSentinelAndKeepsPositiveValues() throws IOException {
        writeMcmeta(44);
        writeText(MC + "textures/block/stone.png.mcmeta",
                "{\"animation\":{\"width\":-1,\"height\":-1,\"frametime\":3,\"interpolate\":true}}");

        List<String> warnings = upgrade(45);

        Map<String, Object> animation = JsonAccess.object(readJson(MC + "textures/block/stone.png.mcmeta"), "animation");
        assertThat(animation).doesNotContainKey("width").doesNotContainKey("height");
        assertThat(JsonAccess.integer(animation, "frametime", -1)).isEqualTo(3);
        assertThat(animation.get("interpolate")).isEqualTo(Boolean.TRUE);
        assertThat(warnings).anyMatch(w -> w.contains("stone.png.mcmeta") && w.contains("unknown sentinel"));
    }

    @Test
    void dropsFrameElementsTheCodecRejects() throws IOException {
        writeMcmeta(44);
        writeText(MC + "textures/block/lava.png.mcmeta",
                "{\"animation\":{\"frames\":[0,-1,null,[1],\"x\",{\"index\":2,\"time\":5},{\"index\":-1},{\"index\":1,\"time\":0}]}}");

        upgrade(45);

        List<Object> frames = JsonAccess.array(
                JsonAccess.object(readJson(MC + "textures/block/lava.png.mcmeta"), "animation"), "frames");
        assertThat(frames).hasSize(3);
        assertThat(((Number) frames.get(0)).longValue()).isZero();
        Map<String, Object> second = JsonAccess.object(frames.get(1));
        assertThat(JsonAccess.integer(second, "index", -1)).isEqualTo(2);
        assertThat(JsonAccess.integer(second, "time", -1)).isEqualTo(5);
        Map<String, Object> third = JsonAccess.object(frames.get(2));
        assertThat(JsonAccess.integer(third, "index", -1)).isEqualTo(1);
        assertThat(third).doesNotContainKey("time");
    }

    @Test
    void mapsAnUnknownVillagerHatToNone() throws IOException {
        writeMcmeta(44);
        writeText(MC + "textures/entity/villager/villager.png.mcmeta", "{\"villager\":{\"hat\":\"huge\"}}");

        List<String> warnings = upgrade(45);

        Map<String, Object> villager = JsonAccess.object(
                readJson(MC + "textures/entity/villager/villager.png.mcmeta"), "villager");
        assertThat(JsonAccess.string(villager, "hat", "")).isEqualTo("none");
        assertThat(warnings).anyMatch(w -> w.contains("villager.png.mcmeta"));
    }

    @Test
    void fixesMetadataInEveryNamespaceBecauseTheCodecIsShared() throws IOException {
        writeMcmeta(44);
        writeText("assets/custom_pack/textures/block/stone.png.mcmeta", "{\"animation\":{\"width\":-1}}");

        upgrade(45);

        Map<String, Object> animation = JsonAccess.object(
                readJson("assets/custom_pack/textures/block/stone.png.mcmeta"), "animation");
        assertThat(animation).doesNotContainKey("width");
    }

    @Test
    void removesANonObjectAnimationSection() throws IOException {
        writeMcmeta(44);
        writeText(MC + "textures/block/dirt.png.mcmeta", "{\"animation\":5}");

        upgrade(45);

        assertThat(readJson(MC + "textures/block/dirt.png.mcmeta")).doesNotContainKey("animation");
    }

    @Test
    void leavesValidMetadataUntouched() throws IOException {
        writeMcmeta(44);
        String content = "{\"animation\":{\"width\":16,\"height\":16,\"frametime\":2,\"frames\":[0,{\"index\":1,\"time\":3}]},"
                + "\"villager\":{\"hat\":\"full\"},\"texture\":{\"blur\":true,\"clamp\":true}}";
        writeText(MC + "textures/entity/villager/villager.png.mcmeta", content);

        List<String> warnings = upgrade(45);

        assertThat(temp.resolve(MC + "textures/entity/villager/villager.png.mcmeta")).hasContent(content);
        assertThat(warnings).noneMatch(w -> w.contains("villager.png.mcmeta"));
    }

    @Test
    void rewritesXmasAsALocalTimeSelect() throws IOException {
        writeMcmeta(44);
        writeText(MC + "items/chest.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:xmas\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/christmas\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/normal\"}}}");

        List<String> warnings = upgrade(45);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/chest.json"), "model");
        assertThat(JsonAccess.string(model, "type", "")).isEqualTo("minecraft:select");
        assertThat(JsonAccess.string(model, "property", "")).isEqualTo("minecraft:local_time");
        assertThat(JsonAccess.string(model, "pattern", "")).isEqualTo("MM-dd");
        Map<String, Object> caseEntry = JsonAccess.object(JsonAccess.array(model, "cases").get(0));
        assertThat(JsonAccess.array(caseEntry, "when")).containsExactly("12-24", "12-25", "12-26");
        assertThat(JsonAccess.string(JsonAccess.object(caseEntry, "model"), "model", ""))
                .isEqualTo("minecraft:item/christmas");
        assertThat(JsonAccess.string(JsonAccess.object(model, "fallback"), "model", ""))
                .isEqualTo("minecraft:item/normal");
        assertThat(warnings).anyMatch(w -> w.contains("chest.json") && w.contains("local_time"));
    }

    @Test
    void rewritesShiftDownAsKeybindDown() throws IOException {
        writeMcmeta(44);
        writeText(MC + "items/shield.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:shift_down\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/shield_blocking\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/shield\"}}}");

        upgrade(45);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/shield.json"), "model");
        assertThat(JsonAccess.string(model, "property", "")).isEqualTo("minecraft:keybind_down");
        assertThat(JsonAccess.string(model, "keybind", "")).isEqualTo("key.sneak");
        assertThat(JsonAccess.string(JsonAccess.object(model, "on_true"), "model", ""))
                .isEqualTo("minecraft:item/shield_blocking");
    }

    @Test
    void rewritesAConditionNestedInsideASelectCase() throws IOException {
        writeMcmeta(44);
        writeText(MC + "items/compass.json", "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:display_context\","
                + "\"cases\":[{\"when\":[\"gui\"],\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:shift_down\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/a\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/b\"}}}]}}");

        upgrade(45);

        Map<String, Object> model = JsonAccess.object(readJson(MC + "items/compass.json"), "model");
        Map<String, Object> nested = JsonAccess.object(JsonAccess.object(JsonAccess.array(model, "cases").get(0)), "model");
        assertThat(JsonAccess.string(nested, "property", "")).isEqualTo("minecraft:keybind_down");
        assertThat(JsonAccess.string(nested, "keybind", "")).isEqualTo("key.sneak");
    }

    @Test
    void rewritesPropertiesInCustomNamespaceItemModels() throws IOException {
        writeMcmeta(44);
        writeText("assets/custom_pack/items/widget.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:xmas\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"custom_pack:item/a\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"custom_pack:item/b\"}}}");

        upgrade(45);

        Map<String, Object> model = JsonAccess.object(readJson("assets/custom_pack/items/widget.json"), "model");
        assertThat(JsonAccess.string(model, "property", "")).isEqualTo("minecraft:local_time");
    }

    @Test
    void leavesOtherItemModelsAndTheModelsDirectoryAlone() throws IOException {
        writeMcmeta(44);
        String plain = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/stone\"}}";
        writeText(MC + "items/stone.json", plain);
        String lookalike = "{\"type\":\"minecraft:condition\",\"property\":\"minecraft:xmas\",\"on_true\":{},\"on_false\":{}}";
        writeText(MC + "models/item/stone.json", lookalike);

        List<String> warnings = upgrade(45);

        assertThat(temp.resolve(MC + "items/stone.json")).hasContent(plain);
        assertThat(temp.resolve(MC + "models/item/stone.json")).hasContent(lookalike);
        assertThat(warnings).noneMatch(w -> w.contains("stone.json"));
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
