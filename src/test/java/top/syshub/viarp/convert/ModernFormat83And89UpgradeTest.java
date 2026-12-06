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

class ModernFormat83And89UpgradeTest {

    @TempDir
    Path temp;

    @Test
    void addsTransformationForCustomBaseModelsOnShieldTridentAndConduit() throws IOException {
        writeModernMcmeta(82);
        writeText("assets/mypack/items/emerald_shield.json",
                "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:using_item\","
                        + "\"on_true\":{\"type\":\"minecraft:special\",\"base\":\"mypack:item/emerald_shield_blocking\",\"model\":{\"type\":\"minecraft:shield\"}},"
                        + "\"on_false\":{\"type\":\"special\",\"base\":\"mypack:item/emerald_shield\",\"model\":{\"type\":\"shield\"}}}}");
        writeText("assets/minecraft/items/custom_trident.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"item/my_trident\",\"model\":{\"type\":\"trident\"}}}");
        writeText("assets/mypack/items/heart_conduit.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"mypack:block/heart_conduit\",\"model\":{\"type\":\"conduit\"}}}");
        // 已声明 transformation 的分支应原样保留
        writeText("assets/minecraft/items/preserved_shield.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"mypack:item/s\",\"transformation\":{\"scale\":[2,2,2]},\"model\":{\"type\":\"shield\"}}}");
        // 非法 base 或未知 renderer 字段应保留并诊断
        writeText("assets/minecraft/items/invalid_shield.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"../evil\",\"model\":{\"type\":\"shield\"}}}");
        writeText("assets/minecraft/items/extra_renderer_field.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"mypack:item/x\",\"model\":{\"type\":\"shield\",\"extra\":true}}}");

        List<String> warnings = upgrade(83);

        Map<String, Object> shieldRoot = Json.parseObject(readText("assets/mypack/items/emerald_shield.json"));
        Map<String, Object> shieldModel = JsonAccess.object(shieldRoot, "model");
        Map<String, Object> onTrueTransform = JsonAccess.object(JsonAccess.object(shieldModel, "on_true"), "transformation");
        Map<String, Object> onFalseTransform = JsonAccess.object(JsonAccess.object(shieldModel, "on_false"), "transformation");
        assertThat(onTrueTransform).isNotNull();
        assertThat(JsonAccess.array(onTrueTransform, "scale")).containsExactly(1L, -1L, -1L);
        assertThat(onFalseTransform).isNotNull();
        assertThat(JsonAccess.array(onFalseTransform, "scale")).containsExactly(1L, -1L, -1L);

        Map<String, Object> tridentRoot = Json.parseObject(readText("assets/minecraft/items/custom_trident.json"));
        Map<String, Object> tridentTransform = JsonAccess.object(JsonAccess.object(tridentRoot, "model"), "transformation");
        assertThat(tridentTransform).isNotNull();
        assertThat(JsonAccess.array(tridentTransform, "scale")).containsExactly(1L, -1L, -1L);

        Map<String, Object> conduitRoot = Json.parseObject(readText("assets/mypack/items/heart_conduit.json"));
        Map<String, Object> conduitTransform = JsonAccess.object(JsonAccess.object(conduitRoot, "model"), "transformation");
        assertThat(conduitTransform).isNotNull();
        assertThat(JsonAccess.array(conduitTransform, "translation")).containsExactly(0.5, 0.5, 0.5);

        Map<String, Object> preservedRoot = Json.parseObject(readText("assets/minecraft/items/preserved_shield.json"));
        Map<String, Object> preservedTransform = JsonAccess.object(JsonAccess.object(preservedRoot, "model"), "transformation");
        assertThat(JsonAccess.array(preservedTransform, "scale")).containsExactly(2L, 2L, 2L);

        assertThat(warnings).anyMatch(w -> w.contains("invalid_shield.json"));
        assertThat(warnings).anyMatch(w -> w.contains("extra_renderer_field.json"));
        assertThat(JsonAccess.object(JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/invalid_shield.json")), "model"), "transformation")).isNull();
        assertThat(JsonAccess.object(JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/extra_renderer_field.json")), "model"), "transformation")).isNull();
    }

    @Test
    void writesTheBuiltInPosesIntoLegacySpecialItemModels() throws IOException {
        writeModernMcmeta(82);
        writeText("assets/minecraft/items/red_bed.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/red_bed\","
                        + "\"model\":{\"type\":\"minecraft:bed\",\"texture\":\"minecraft:red\"}}}");
        writeText("assets/minecraft/items/oak_sign.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/oak_sign\","
                        + "\"model\":{\"type\":\"minecraft:standing_sign\",\"wood\":\"oak\"}}}");
        writeText("assets/minecraft/items/player_head.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/player_head\","
                        + "\"model\":{\"type\":\"minecraft:player_head\"}}}");
        writeText("assets/minecraft/items/white_banner.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/white_banner\","
                        + "\"model\":{\"type\":\"minecraft:banner\",\"color\":\"white\"}}}");
        writeText("assets/minecraft/items/copper_golem_statue.json",
                "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:block_state\","
                        + "\"cases\":[{\"when\":\"sitting\",\"model\":{\"type\":\"minecraft:special\","
                        + "\"base\":\"minecraft:item/template_copper_golem_statue\","
                        + "\"model\":{\"type\":\"minecraft:copper_golem_statue\",\"pose\":\"sitting\"}}}],"
                        + "\"fallback\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/template_copper_golem_statue\","
                        + "\"model\":{\"type\":\"minecraft:copper_golem_statue\",\"pose\":\"standing\"}}}}");
        writeText("assets/minecraft/items/shulker_box.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/shulker_box\","
                        + "\"model\":{\"type\":\"minecraft:shulker_box\",\"texture\":\"minecraft:shulker\",\"orientation\":\"up\"}}}");
        writeText("assets/minecraft/items/sideways_shulker_box.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/shulker_box\","
                        + "\"model\":{\"type\":\"minecraft:shulker_box\",\"texture\":\"minecraft:shulker\",\"orientation\":\"east\"}}}");
        writeText("assets/minecraft/items/already_bed.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/blue_bed\","
                        + "\"model\":{\"type\":\"minecraft:bed\",\"part\":\"foot\",\"texture\":\"minecraft:blue\"}}}");
        writeText("assets/minecraft/items/odd_bed.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/lime_bed\","
                        + "\"model\":{\"type\":\"minecraft:bed\",\"texture\":\"minecraft:lime\",\"extra\":true}}}");

        List<String> warnings = upgrade(83);

        Map<String, Object> bed = JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/red_bed.json")), "model");
        assertThat(JsonAccess.string(bed, "type", "")).isEqualTo("minecraft:composite");
        List<Object> halves = JsonAccess.array(bed, "models");
        assertThat(halves).hasSize(2);
        Map<String, Object> head = JsonAccess.object(halves.get(0));
        assertThat(JsonAccess.string(JsonAccess.object(head, "model"), "part", "")).isEqualTo("head");
        assertThat(JsonAccess.array(JsonAccess.object(head, "transformation"), "translation"))
                .containsExactly(0.99999994, 0.5625, 0.99999994);
        Map<String, Object> foot = JsonAccess.object(halves.get(1));
        assertThat(JsonAccess.string(JsonAccess.object(foot, "model"), "part", "")).isEqualTo("foot");
        assertThat(JsonAccess.array(JsonAccess.object(foot, "transformation"), "translation"))
                .containsExactly(0.99999994, 0.5625, -5.9604645E-8);

        Map<String, Object> oddBed = JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/odd_bed.json")), "model");
        assertThat(JsonAccess.string(JsonAccess.object(oddBed, "model"), "part", "")).isEqualTo("head");
        assertThat(warnings).anyMatch(w -> w.contains("odd_bed.json"));

        Map<String, Object> alreadyBed = JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/already_bed.json")), "model");
        assertThat(JsonAccess.string(JsonAccess.object(alreadyBed, "model"), "part", "")).isEqualTo("foot");

        // 标志类 special 的姿态只在 getExtents 里，物品模型不变，也不该告警。
        assertThat(warnings).noneMatch(w -> w.contains("oak_sign.json"));
        assertThat(readText("assets/minecraft/items/oak_sign.json")).contains("standing_sign");

        Map<String, Object> headPose = JsonAccess.object(JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/player_head.json")), "model"), "transformation");
        assertThat(JsonAccess.array(headPose, "left_rotation")).containsExactly(1L, 0L, 0L, 0L);
        assertThat(JsonAccess.array(headPose, "translation")).containsExactly(0.5, 0L, 0.5);

        Map<String, Object> banner = JsonAccess.object(JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/white_banner.json")), "model"), "transformation");
        assertThat(JsonAccess.array(banner, "scale")).containsExactly(0.6666667, -0.6666667, -0.6666667);

        Map<String, Object> statue = JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/copper_golem_statue.json")), "model");
        Map<String, Object> sitting = JsonAccess.object(JsonAccess.object(JsonAccess.array(statue, "cases").get(0)), "model");
        assertThat(JsonAccess.object(sitting, "transformation")).isNull();
        Map<String, Object> standing = JsonAccess.object(statue, "fallback");
        assertThat(JsonAccess.array(JsonAccess.object(standing, "transformation"), "translation")).containsExactly(0.5, 1.5, 0.5);

        Map<String, Object> shulker = JsonAccess.object(JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/shulker_box.json")), "model"), "model");
        assertThat(shulker).doesNotContainKey("orientation");
        Map<String, Object> shulkerTransform = JsonAccess.object(JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/shulker_box.json")), "model"), "transformation");
        assertThat(JsonAccess.array(shulkerTransform, "translation")).containsExactly(0.5, 1.4995, 0.5);

        Map<String, Object> sideways = JsonAccess.object(Json.parseObject(readText("assets/minecraft/items/sideways_shulker_box.json")), "model");
        assertThat(JsonAccess.object(sideways, "transformation")).isNull();
        assertThat(JsonAccess.object(sideways, "model")).containsEntry("orientation", "east");
        assertThat(warnings).anyMatch(w -> w.contains("sideways_shulker_box.json") && w.contains("orientation east"));
    }

    @Test
    void writesBasePaletteSidecarForCustomAndNamespacedEntityTrimTexturesInFormat89() throws IOException {
        writeModernMcmeta(88);
        writeBytes("assets/minecraft/textures/trims/entity/humanoid/custom_trim.png", new byte[]{1});
        writeBytes("assets/minecraft/textures/trims/entity/humanoid_leggings/custom_trim.png", new byte[]{2});
        writeBytes("assets/mypack/textures/trims/entity/humanoid/mod_trim.png", new byte[]{3});
        writeText("assets/mypack/textures/trims/entity/humanoid/mod_trim.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeBytes("assets/minecraft/textures/trims/entity/humanoid/already_configured.png", new byte[]{4});
        writeText("assets/minecraft/textures/trims/entity/humanoid/already_configured.png.mcmeta",
                "{\"palette\":{\"base_palette\":\"custom:my_palette\"}}");

        List<String> warnings = upgrade(89);

        assertThat(warnings).noneMatch(w -> w.contains("retained entity trim texture"));

        assertThat(basePalette("assets/minecraft/textures/trims/entity/humanoid/custom_trim.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");
        assertThat(basePalette("assets/minecraft/textures/trims/entity/humanoid_leggings/custom_trim.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");

        Map<String, Object> modMeta = Json.parseObject(
                readText("assets/mypack/textures/trims/entity/humanoid/mod_trim.png.mcmeta"));
        assertThat(JsonAccess.object(modMeta, "texture")).containsEntry("blur", Boolean.TRUE);
        assertThat(JsonAccess.object(modMeta, "palette")).containsEntry("base_palette", "minecraft:trim_base");

        assertThat(basePalette("assets/minecraft/textures/trims/entity/humanoid/already_configured.png.mcmeta"))
                .isEqualTo("custom:my_palette");
    }

    @Test
    void upgradesFormat36CustomTrimTexturesAllTheWayToFormat89WithEntityPathsAndBasePalette() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":36,\"description\":\"test\"}}");
        byte[] body = new byte[]{9, 8};
        byte[] legs = new byte[]{7, 6};
        writeBytes("assets/mypack/textures/trims/models/armor/ancient.png", body);
        writeBytes("assets/mypack/textures/trims/models/armor/ancient_leggings.png", legs);

        List<String> warnings = upgrade(89);

        assertThat(warnings).noneMatch(w -> w.contains("retained entity trim texture"));
        assertThat(temp.resolve("assets/mypack/textures/trims/models/armor/ancient.png")).doesNotExist();
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid/ancient.png")).hasBinaryContent(body);
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid_leggings/ancient.png")).hasBinaryContent(legs);
        assertThat(basePalette("assets/mypack/textures/trims/entity/humanoid/ancient.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");
        assertThat(basePalette("assets/mypack/textures/trims/entity/humanoid_leggings/ancient.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");
    }

    @Test
    void rewritesRetiredFarmlandTemplateParentInFormat89() throws IOException {
        writeModernMcmeta(88);
        writeText("assets/minecraft/models/block/farmland.json",
                "{\"parent\":\"minecraft:block/template_farmland\",\"textures\":{\"particle\":\"#dirt\","
                        + "\"top\":\"minecraft:block/farmland\",\"dirt\":\"minecraft:block/dirt\"}}");
        writeText("assets/mypack/models/block/custom_soil.json",
                "{\"parent\":\"block/template_farmland\",\"textures\":{\"top\":\"mypack:block/soil_top\","
                        + "\"dirt\":\"mypack:block/soil\"}}");
        writeText("assets/minecraft/models/block/already_migrated.json",
                "{\"parent\":\"minecraft:block/template_cube_bottom_top_indented\"}");

        List<String> warnings = upgrade(89);

        assertThat(warnings).noneMatch(w -> w.contains("template_farmland"));
        Map<String, Object> farmland = Json.parseObject(readText("assets/minecraft/models/block/farmland.json"));
        assertThat(JsonAccess.string(farmland, "parent", ""))
                .isEqualTo("minecraft:block/template_cube_bottom_top_indented");
        Map<String, Object> textures = JsonAccess.object(farmland, "textures");
        assertThat(textures).containsEntry("bottom", "minecraft:block/dirt");
        assertThat(textures).containsEntry("side", "minecraft:block/dirt");
        assertThat(textures).containsEntry("dirt", "minecraft:block/dirt");
        assertThat(textures).containsEntry("top", "minecraft:block/farmland");

        Map<String, Object> custom = Json.parseObject(readText("assets/mypack/models/block/custom_soil.json"));
        assertThat(JsonAccess.string(custom, "parent", ""))
                .isEqualTo("minecraft:block/template_cube_bottom_top_indented");
        assertThat(JsonAccess.object(custom, "textures")).containsEntry("side", "mypack:block/soil");

        assertThat(JsonAccess.string(Json.parseObject(readText("assets/minecraft/models/block/already_migrated.json")),
                "parent", "")).isEqualTo("minecraft:block/template_cube_bottom_top_indented");
    }

    @Test
    void keepsFarmlandTemplateParentWhenPackProvidesTheTemplate() throws IOException {
        writeModernMcmeta(88);
        writeText("assets/minecraft/models/block/template_farmland.json",
                "{\"parent\":\"block/block\",\"textures\":{\"particle\":\"#dirt\"}}");
        writeText("assets/minecraft/models/block/farmland.json",
                "{\"parent\":\"minecraft:block/template_farmland\",\"textures\":{\"dirt\":\"minecraft:block/dirt\"}}");

        upgrade(89);

        Map<String, Object> farmland = Json.parseObject(readText("assets/minecraft/models/block/farmland.json"));
        assertThat(JsonAccess.string(farmland, "parent", "")).isEqualTo("minecraft:block/template_farmland");
        assertThat(JsonAccess.object(farmland, "textures")).doesNotContainKey("bottom");
    }

    private String basePalette(String relative) throws IOException {
        return JsonAccess.string(JsonAccess.object(Json.parseObject(readText(relative)), "palette"), "base_palette", "");
    }

    private void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeModernMcmeta(int major) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major
                + ",\"min_format\":[" + major + ",0],\"max_format\":[" + major + ",0],\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetMajor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetMajor, 0), false);
    }
}
