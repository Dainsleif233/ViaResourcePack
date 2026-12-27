package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 82–90 格式节点的行为：只通过 ResourcePackUpgrader 升级真实资源包，并检查落盘产物。
 */
class ModernUpgrade82To90BehaviorTest extends PackUpgradeFixture {

    private static final String VANILLA = "assets/minecraft/";
    private static final String SHADERS = VANILLA + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String MODELS = VANILLA + "models/";
    private static final String ITEMS = VANILLA + "items/";
    private static final String BLOCKSTATES = VANILLA + "blockstates/";
    private static final String TEXTURES = VANILLA + "textures/";
    private static final String ATLASES = VANILLA + "atlases/";

    private static final String OLD_INCLUDE_TEXT = "#version 330\n"
            + "\n"
            + "vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
            + "    return texture(lightMap, vec2(0.0));\n"
            + "}\n";

    private static final String OLD_ITEM_VSH = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:light.glsl>\n"
            + "#moj_import <minecraft:fog.glsl>\n"
            + "#moj_import <minecraft:dynamictransforms.glsl>\n"
            + "#moj_import <minecraft:projection.glsl>\n"
            + "#moj_import <minecraft:sample_lightmap.glsl>\n"
            + "\n"
            + "in vec3 Position;\n"
            + "in vec4 Color;\n"
            + "in vec2 UV0;\n"
            + "in ivec2 UV1;\n"
            + "in ivec2 UV2;\n"
            + "in vec3 Normal;\n"
            + "\n"
            + "uniform sampler2D Sampler2;\n"
            + "\n"
            + "out float sphericalVertexDistance;\n"
            + "out float cylindricalVertexDistance;\n"
            + "out vec4 vertexColor;\n"
            + "out vec2 texCoord0;\n"
            + "\n"
            + "void main() {\n"
            + "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n"
            + "\n"
            + "    sphericalVertexDistance = fog_spherical_distance(Position);\n"
            + "    cylindricalVertexDistance = fog_cylindrical_distance(Position);\n"
            + "\n"
            + "    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color) * sample_lightmap(Sampler2, UV2);\n"
            + "\n"
            + "    texCoord0 = UV0;\n"
            + "}\n";

    private static final String OLD_ITEM_FSH = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:fog.glsl>\n"
            + "#moj_import <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "uniform sampler2D Sampler0;\n"
            + "\n"
            + "in float sphericalVertexDistance;\n"
            + "in float cylindricalVertexDistance;\n"
            + "in vec4 vertexColor;\n"
            + "in vec2 texCoord0;\n"
            + "\n"
            + "out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    vec4 color = texture(Sampler0, texCoord0);\n"
            + "#ifdef ALPHA_CUTOUT\n"
            + "    if (color.a < ALPHA_CUTOUT) {\n"
            + "        discard;\n"
            + "    }\n"
            + "#endif\n"
            + "\n"
            + "    color *= vertexColor * ColorModulator;\n"
            + "    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);\n"
            + "}\n";

    private static final String BLOCK_FSH_90 = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:fog.glsl>\n"
            + "#moj_import <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "uniform sampler2D Sampler0;\n"
            + "\n"
            + "in float sphericalVertexDistance;\n"
            + "in float cylindricalVertexDistance;\n"
            + "in vec4 vertexColor;\n"
            + "in vec2 texCoord0;\n"
            + "\n"
            + "out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
            + "#ifdef ALPHA_CUTOUT\n"
            + "    if (color.a < ALPHA_CUTOUT) {\n"
            + "        discard;\n"
            + "    }\n"
            + "#endif\n"
            + "    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);\n"
            + "}\n";

    // ------------------------------------------------------------------ 82.0

    @Test
    void format82RenamesLightmapIncludeAndFunctionAcrossNamespaces() throws IOException {
        writePack(81);
        writeText(CORE + "block.vsh", "#version 330\n"
                + "\n"
                + "#moj_import <minecraft:smooth_lighting.glsl>\n"
                + "\n"
                + "in ivec2 UV2;\n"
                + "\n"
                + "void main() {\n"
                + "    vec4 light = minecraft_sample_lightmap(Sampler2, UV2);\n"
                + "}\n");
        writeText("assets/mypack/shaders/core/custom.vsh", "#version 330\n"
                + "#moj_import \"minecraft:smooth_lighting.glsl\"\n"
                + "vec4 mysample_lightmap(sampler2D s, ivec2 uv) { return vec4(0.0); }\n"
                + "vec4 minecraft_sample_lightmap_extra = vec4(1.0);\n"
                + "void main() { vec4 light = minecraft_sample_lightmap(Sampler2, UV2); }\n");
        String authorInclude = "#version 330\n#moj_import <mypack:smooth_lighting.glsl>\nvoid main() {}\n";
        writeText("assets/mypack/shaders/include/author.glsl", authorInclude);

        upgrade(82);

        assertThat(readText(CORE + "block.vsh"))
                .contains("#moj_import <minecraft:sample_lightmap.glsl>")
                .contains("vec4 light = sample_lightmap(Sampler2, UV2);")
                .doesNotContain("smooth_lighting")
                .doesNotContain("minecraft_sample_lightmap");
        assertThat(readText("assets/mypack/shaders/core/custom.vsh"))
                .contains("#moj_import \"minecraft:sample_lightmap.glsl\"")
                .contains("vec4 mysample_lightmap(sampler2D s, ivec2 uv)")
                .contains("vec4 minecraft_sample_lightmap_extra = vec4(1.0);")
                .contains("vec4 light = sample_lightmap(Sampler2, UV2);");
        assertThat(readText("assets/mypack/shaders/include/author.glsl")).isEqualTo(authorInclude);
    }

    @Test
    void format82RenamesPackShippedInclude() throws IOException {
        writePack(81);
        writeText(INCLUDE + "smooth_lighting.glsl", OLD_INCLUDE_TEXT);

        upgrade(82);

        assertThat(exists(INCLUDE + "smooth_lighting.glsl")).isFalse();
        assertThat(readText(INCLUDE + "sample_lightmap.glsl"))
                .contains("vec4 sample_lightmap(sampler2D lightMap, ivec2 uv)")
                .doesNotContain("minecraft_sample_lightmap");
    }

    @Test
    void format82DeletesOldIncludeWhenAuthorAlreadyShipsNewOne() throws IOException {
        writePack(81);
        writeText(INCLUDE + "smooth_lighting.glsl", OLD_INCLUDE_TEXT);
        String adapted = "#version 330\nvec4 sample_lightmap(sampler2D s, ivec2 uv) { return vec4(0.0); }\n";
        writeText(INCLUDE + "sample_lightmap.glsl", adapted);

        List<String> warnings = upgrade(82);

        assertThat(exists(INCLUDE + "smooth_lighting.glsl")).isFalse();
        assertThat(readText(INCLUDE + "sample_lightmap.glsl")).isEqualTo(adapted);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format82StripsUnmatchedCrumblingTexCoord2Declaration() throws IOException {
        writePack(81);
        writeText(CORE + "rendertype_crumbling.fsh", "#version 330\n"
                + "in vec2 texCoord0;\n"
                + "in vec2 texCoord2;\n"
                + "out vec4 fragColor;\n"
                + "void main() { fragColor = vec4(texCoord0, 0.0, 1.0); }\n");

        upgrade(82);

        assertThat(readText(CORE + "rendertype_crumbling.fsh"))
                .contains("in vec2 texCoord0;")
                .doesNotContain("texCoord2");
    }

    @Test
    void format82KeepsCrumblingTexCoord2WhenPackShipsPairedVertexStage() throws IOException {
        writePack(81);
        String vertex = "#version 330\nout vec2 texCoord2;\nvoid main() { texCoord2 = vec2(0.0); }\n";
        String fragment = "#version 330\nin vec2 texCoord2;\nout vec4 fragColor;\nvoid main() { fragColor = vec4(texCoord2, 0.0, 1.0); }\n";
        writeText(CORE + "rendertype_crumbling.vsh", vertex);
        writeText(CORE + "rendertype_crumbling.fsh", fragment);

        upgrade(82);

        assertThat(readText(CORE + "rendertype_crumbling.vsh")).isEqualTo(vertex);
        assertThat(readText(CORE + "rendertype_crumbling.fsh")).isEqualTo(fragment);
    }

    @Test
    void format82DeletesCrumblingFragmentThatUsesUnpairedTexCoord2() throws IOException {
        writePack(81);
        writeText(CORE + "rendertype_crumbling.fsh", "#version 330\n"
                + "in vec2 texCoord2;\n"
                + "out vec4 fragColor;\n"
                + "void main() { fragColor = vec4(texCoord2, 0.0, 1.0); }\n");

        List<String> warnings = upgrade(82);

        assertThat(exists(CORE + "rendertype_crumbling.fsh")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 83.0

    @Test
    void format83AddsBuiltInTransformsToLegacySpecialItemLeavesAndKeepsAuthorTransforms() throws IOException {
        writePack(82);
        writeText("assets/mypack/items/emerald_shield.json",
                "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:using_item\","
                        + "\"on_true\":{\"type\":\"minecraft:special\",\"base\":\"mypack:item/emerald_shield_blocking\",\"model\":{\"type\":\"minecraft:shield\"}},"
                        + "\"on_false\":{\"type\":\"special\",\"base\":\"mypack:item/emerald_shield\",\"model\":{\"type\":\"shield\"}}}}");
        writeText(ITEMS + "custom_trident.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"item/my_trident\",\"model\":{\"type\":\"trident\"}}}");
        writeText("assets/mypack/items/heart_conduit.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"mypack:block/heart_conduit\",\"model\":{\"type\":\"conduit\"}}}");
        writeText(ITEMS + "preserved_shield.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"mypack:item/s\",\"transformation\":{\"scale\":[2,2,2]},\"model\":{\"type\":\"shield\"}}}");
        writeText(ITEMS + "invalid_shield.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"../evil\",\"model\":{\"type\":\"shield\"}}}");
        writeText(ITEMS + "extra_renderer_field.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"mypack:item/x\",\"model\":{\"type\":\"shield\",\"extra\":true}}}");

        List<String> warnings = upgrade(83);

        Map<String, Object> shieldModel = JsonAccess.object(readJson("assets/mypack/items/emerald_shield.json"), "model");
        Map<String, Object> onTrueTransform = JsonAccess.object(JsonAccess.object(shieldModel, "on_true"), "transformation");
        Map<String, Object> onFalseTransform = JsonAccess.object(JsonAccess.object(shieldModel, "on_false"), "transformation");
        assertThat(JsonAccess.array(onTrueTransform, "scale")).containsExactly(1L, -1L, -1L);
        assertThat(JsonAccess.array(onFalseTransform, "scale")).containsExactly(1L, -1L, -1L);
        Map<String, Object> tridentTransform = JsonAccess.object(
                JsonAccess.object(readJson(ITEMS + "custom_trident.json"), "model"), "transformation");
        assertThat(JsonAccess.array(tridentTransform, "scale")).containsExactly(1L, -1L, -1L);
        Map<String, Object> conduitTransform = JsonAccess.object(
                JsonAccess.object(readJson("assets/mypack/items/heart_conduit.json"), "model"), "transformation");
        assertThat(JsonAccess.array(conduitTransform, "translation")).containsExactly(0.5, 0.5, 0.5);
        Map<String, Object> preservedTransform = JsonAccess.object(
                JsonAccess.object(readJson(ITEMS + "preserved_shield.json"), "model"), "transformation");
        assertThat(JsonAccess.array(preservedTransform, "scale")).containsExactly(2L, 2L, 2L);
        Map<String, Object> invalidModel = JsonAccess.object(readJson(ITEMS + "invalid_shield.json"), "model");
        Map<String, Object> extraModel = JsonAccess.object(readJson(ITEMS + "extra_renderer_field.json"), "model");
        assertThat(JsonAccess.object(invalidModel, "transformation")).isNull();
        assertThat(JsonAccess.object(extraModel, "transformation")).isNull();
        assertThat(JsonAccess.object(extraModel, "model")).containsEntry("extra", Boolean.TRUE);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format83RewritesBedAndAddsPosesToHeadBannerStatueAndShulkerModels() throws IOException {
        writePack(82);
        writeText(ITEMS + "red_bed.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/red_bed\","
                        + "\"model\":{\"type\":\"minecraft:bed\",\"texture\":\"minecraft:red\"}}}");
        writeText(ITEMS + "already_bed.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/blue_bed\","
                        + "\"model\":{\"type\":\"minecraft:bed\",\"part\":\"foot\",\"texture\":\"minecraft:blue\"}}}");
        writeText(ITEMS + "odd_bed.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/lime_bed\","
                        + "\"model\":{\"type\":\"minecraft:bed\",\"texture\":\"minecraft:lime\",\"extra\":true}}}");
        writeText(ITEMS + "player_head.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/player_head\","
                        + "\"model\":{\"type\":\"minecraft:player_head\"}}}");
        writeText(ITEMS + "white_banner.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/white_banner\","
                        + "\"model\":{\"type\":\"minecraft:banner\",\"color\":\"white\"}}}");
        writeText(ITEMS + "copper_golem_statue.json",
                "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:block_state\","
                        + "\"cases\":[{\"when\":\"sitting\",\"model\":{\"type\":\"minecraft:special\","
                        + "\"base\":\"minecraft:item/template_copper_golem_statue\","
                        + "\"model\":{\"type\":\"minecraft:copper_golem_statue\",\"pose\":\"sitting\"}}}],"
                        + "\"fallback\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/template_copper_golem_statue\","
                        + "\"model\":{\"type\":\"minecraft:copper_golem_statue\",\"pose\":\"standing\"}}}}");
        writeText(ITEMS + "shulker_box.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/shulker_box\","
                        + "\"model\":{\"type\":\"minecraft:shulker_box\",\"texture\":\"minecraft:shulker\",\"orientation\":\"up\"}}}");
        writeText(ITEMS + "sideways_shulker_box.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/shulker_box\","
                        + "\"model\":{\"type\":\"minecraft:shulker_box\",\"texture\":\"minecraft:shulker\",\"orientation\":\"east\"}}}");
        writeText(ITEMS + "oak_sign.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/oak_sign\","
                        + "\"model\":{\"type\":\"minecraft:standing_sign\",\"wood\":\"oak\"}}}");

        List<String> warnings = upgrade(83);

        Map<String, Object> bed = JsonAccess.object(readJson(ITEMS + "red_bed.json"), "model");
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
        assertThat(JsonAccess.string(JsonAccess.object(
                JsonAccess.object(readJson(ITEMS + "already_bed.json"), "model"), "model"), "part", ""))
                .isEqualTo("foot");
        Map<String, Object> oddBed = JsonAccess.object(readJson(ITEMS + "odd_bed.json"), "model");
        assertThat(JsonAccess.string(JsonAccess.object(oddBed, "model"), "part", "")).isEqualTo("head");
        assertThat(readText(ITEMS + "oak_sign.json")).contains("standing_sign");
        Map<String, Object> headTransform = JsonAccess.object(
                JsonAccess.object(readJson(ITEMS + "player_head.json"), "model"), "transformation");
        assertThat(JsonAccess.array(headTransform, "left_rotation")).containsExactly(1L, 0L, 0L, 0L);
        assertThat(JsonAccess.array(headTransform, "translation")).containsExactly(0.5, 0L, 0.5);
        Map<String, Object> bannerTransform = JsonAccess.object(
                JsonAccess.object(readJson(ITEMS + "white_banner.json"), "model"), "transformation");
        assertThat(JsonAccess.array(bannerTransform, "scale")).containsExactly(0.6666667, -0.6666667, -0.6666667);
        Map<String, Object> statue = JsonAccess.object(readJson(ITEMS + "copper_golem_statue.json"), "model");
        Map<String, Object> sitting = JsonAccess.object(JsonAccess.object(JsonAccess.array(statue, "cases").get(0)), "model");
        assertThat(JsonAccess.object(sitting, "transformation")).isNull();
        Map<String, Object> standing = JsonAccess.object(statue, "fallback");
        assertThat(JsonAccess.array(JsonAccess.object(standing, "transformation"), "translation"))
                .containsExactly(0.5, 1.5, 0.5);
        Map<String, Object> shulker = JsonAccess.object(readJson(ITEMS + "shulker_box.json"), "model");
        assertThat(JsonAccess.object(shulker, "model")).doesNotContainKey("orientation");
        assertThat(JsonAccess.array(JsonAccess.object(shulker, "transformation"), "translation"))
                .containsExactly(0.5, 1.4995, 0.5);
        Map<String, Object> sideways = JsonAccess.object(readJson(ITEMS + "sideways_shulker_box.json"), "model");
        assertThat(JsonAccess.object(sideways, "transformation")).isNull();
        assertThat(JsonAccess.object(sideways, "model")).containsEntry("orientation", "east");
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 84.0

    @Test
    void format84RemovesUnreachableTranslucentMovingBlockStagesAndWarns() throws IOException {
        writePack(83);
        writeText(CORE + "rendertype_translucent_moving_block.vsh", "void main() {}\n");
        writeText(CORE + "rendertype_translucent_moving_block.fsh", "void main() {}\n");
        String customPath = "assets/mypack/shaders/core/rendertype_translucent_moving_block.vsh";
        writeText(customPath, "// custom\n");

        List<String> warnings = upgrade(84);

        assertThat(exists(CORE + "rendertype_translucent_moving_block.vsh")).isFalse();
        assertThat(exists(CORE + "rendertype_translucent_moving_block.fsh")).isFalse();
        assertThat(readText(customPath)).isEqualTo("// custom\n");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format84KeepsDifferingBlockStageAndRetainsJsonReferenceWithWarnings() throws IOException {
        writePack(83);
        writeText(CORE + "rendertype_translucent_moving_block.vsh", "// moving\n");
        writeText(CORE + "block.vsh", "// block\n");
        String effect = VANILLA + "post_effect/custom.json";
        writeText(effect, "{\"passes\":[{\"vertex_shader\":\"minecraft:core/rendertype_translucent_moving_block\"}]}");

        List<String> warnings = upgrade(84);

        assertThat(exists(CORE + "rendertype_translucent_moving_block.vsh")).isFalse();
        assertThat(readText(CORE + "block.vsh")).isEqualTo("// block\n");
        assertThat(readText(effect)).contains("rendertype_translucent_moving_block");
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 85.0

    @Test
    void format85DeletesLegacyTextVariantsInVanillaNamespaceAndKeepsCustomNamespace() throws IOException {
        writePack(84);
        String[] programs = {
                "rendertype_text", "rendertype_text_intensity", "rendertype_text_see_through",
                "rendertype_text_intensity_see_through", "rendertype_text_background",
                "rendertype_text_background_see_through"
        };
        for (String program : programs) {
            writeText(CORE + program + ".vsh", "#version 330\nvoid main() {}\n");
            writeText(CORE + program + ".fsh", "#version 330\nvoid main() {}\n");
        }
        String custom = "assets/mypack/shaders/core/rendertype_text.vsh";
        writeText(custom, "#version 330\n// author text stage\n");

        List<String> warnings = upgrade(85);

        for (String program : programs) {
            assertThat(exists(CORE + program + ".vsh")).isFalse();
            assertThat(exists(CORE + program + ".fsh")).isFalse();
        }
        assertThat(readText(custom)).isEqualTo("#version 330\n// author text stage\n");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format85MigratesLegacyItemVertexStageToSplitLightmapAndOverlay() throws IOException {
        writePack(84);
        writeText(CORE + "item.vsh", OLD_ITEM_VSH);

        upgrade(85);

        String migrated = readText(CORE + "item.vsh");
        assertThat(migrated)
                .contains("uniform sampler2D Sampler1;")
                .contains("out vec4 lightMapColor;")
                .contains("out vec4 overlayColor;")
                .contains("vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);")
                .contains("lightMapColor = sample_lightmap(Sampler2, UV2);")
                .contains("overlayColor = texelFetch(Sampler1, UV1, 0);")
                .doesNotContain("* sample_lightmap(Sampler2, UV2)");
    }

    @Test
    void format85MigratesLegacyItemFragmentStageToReadLightmapAndOverlay() throws IOException {
        writePack(84);
        writeText(CORE + "item.fsh", OLD_ITEM_FSH);

        upgrade(85);

        String migrated = readText(CORE + "item.fsh");
        assertThat(migrated)
                .contains("in vec4 lightMapColor;")
                .contains("in vec4 overlayColor;")
                .contains("color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);")
                .contains("color *= lightMapColor;");
    }

    @Test
    void format85RemovesItemVertexStageThatCannotBeSplitAndWarns() throws IOException {
        writePack(84);
        writeText(CORE + "item.vsh", "#version 330\n"
                + "in vec4 Color;\n"
                + "in ivec2 UV2;\n"
                + "uniform sampler2D Sampler2;\n"
                + "out vec4 vertexColor;\n"
                + "void main() {\n"
                + "    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n"
                + "}\n");

        List<String> warnings = upgrade(85);

        assertThat(exists(CORE + "item.vsh")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format85FlipsTransparencyDepthSortForReversedZ() throws IOException {
        writePack(84);
        writeText(SHADERS + "post/transparency.fsh", "#version 330\n"
                + "void main() {\n"
                + "    while (jj > 0 && depth_layers[jj] > depth_layers[ii]) {\n"
                + "        int tmp = depth_layers[ii];\n"
                + "    }\n"
                + "}\n");
        String customPath = "assets/mypack/shaders/post/transparency.fsh";
        String custom = "#version 330\nvoid main() {\n    if (depth_layers[jj] > depth_layers[ii]) {}\n}\n";
        writeText(customPath, custom);

        upgrade(85);

        assertThat(readText(SHADERS + "post/transparency.fsh"))
                .contains("depth_layers[jj] < depth_layers[ii]")
                .doesNotContain("depth_layers[jj] > depth_layers[ii]");
        assertThat(readText(customPath)).isEqualTo(custom);
    }

    // ------------------------------------------------------------------ 86.0 / 86.1

    @Test
    void format86RemovesLegacyBedItemsStatesAndUnreferencedModels() throws IOException {
        writePack(85);
        writeText(ITEMS + "red_bed.json", "{\"model\":{\"type\":\"minecraft:composite\",\"models\":["
                + "{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/red_bed\","
                + "\"model\":{\"type\":\"minecraft:bed\",\"part\":\"head\",\"texture\":\"minecraft:red\"}}]}}");
        writeText(BLOCKSTATES + "red_bed.json", "{\"variants\":{\"\":{\"model\":\"minecraft:block/bed\"}}}");
        writeText(MODELS + "item/red_bed.json", "{\"parent\":\"minecraft:item/red_bed\"}");
        writeText(MODELS + "item/template_bed.json", "{\"display\":{}}");
        writeText(MODELS + "block/bed.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");

        List<String> warnings = upgrade(86);

        assertThat(exists(ITEMS + "red_bed.json")).isFalse();
        assertThat(exists(BLOCKSTATES + "red_bed.json")).isFalse();
        assertThat(exists(MODELS + "item/red_bed.json")).isFalse();
        assertThat(exists(MODELS + "item/template_bed.json")).isFalse();
        assertThat(exists(MODELS + "block/bed.json")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format86KeepsModernBedItemReferencedBlockStateAndReferencedModel() throws IOException {
        writePack(85);
        writeText(ITEMS + "red_bed.json", "{\"model\":{\"type\":\"minecraft:model\","
                + "\"model\":\"minecraft:block/red_bed_head\"}}");
        writeText(BLOCKSTATES + "red_bed.json", "{\"variants\":{\"facing=north,part=head\":"
                + "{\"model\":\"minecraft:block/red_bed_head\"}}}");
        writeText(MODELS + "block/bed.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        writeText(BLOCKSTATES + "custom_bed.json", "{\"variants\":{\"\":{\"model\":\"minecraft:block/bed\"}}}");

        upgrade(86);

        assertThat(exists(ITEMS + "red_bed.json")).isTrue();
        assertThat(exists(BLOCKSTATES + "red_bed.json")).isTrue();
        assertThat(exists(MODELS + "block/bed.json")).isTrue();
    }

    @Test
    void format86SlicesBedEntitySheetIntoBlockModelTexturesAndSharedBlackParts() throws IOException {
        writePack(85);
        writePixelSheet(TEXTURES + "entity/bed/red.png", 64, 64);
        writePixelSheet(TEXTURES + "entity/bed/black.png", 64, 64);

        upgrade(86);

        BufferedImage headUp = readPng(TEXTURES + "block/red_bed_head_up.png");
        assertThat(headUp.getWidth()).isEqualTo(16);
        assertThat(headUp.getHeight()).isEqualTo(16);
        assertThat(headUp.getRGB(5, 6)).isEqualTo(pixel(11, 12));
        BufferedImage footUp = readPng(TEXTURES + "block/red_bed_foot_up.png");
        assertThat(footUp.getRGB(0, 0)).isEqualTo(pixel(6, 28));
        BufferedImage headWest = readPng(TEXTURES + "block/red_bed_head_west.png");
        assertThat(headWest.getRGB(0, 7)).isEqualTo(pixel(5, 6));
        BufferedImage down = readPng(TEXTURES + "block/bed_down.png");
        assertThat(down.getWidth()).isEqualTo(16);
        assertThat(down.getHeight()).isEqualTo(16);
        assertThat(down.getRGB(0, 0)).isEqualTo(pixel(43, 21));
        assertThat(exists(TEXTURES + "block/bed_head_north.png")).isTrue();
        assertThat(exists(TEXTURES + "block/black_bed_head_up.png")).isTrue();
        assertThat(exists(TEXTURES + "entity/bed/red.png")).isTrue();
    }

    @Test
    void format86RemovesBedsAtlasAt86Point1() throws IOException {
        writePack(86, 0);
        writeText(ATLASES + "beds.json", "{\"sources\":[]}");
        String blocks = "{\"sources\":[\"minecraft:blocks\"]}";
        writeText(ATLASES + "blocks.json", blocks);
        writeText("assets/mypack/atlases/beds.json", "{\"sources\":[]}");

        List<String> warnings = upgrade(86, 1);

        assertThat(exists(ATLASES + "beds.json")).isFalse();
        assertThat(readText(ATLASES + "blocks.json")).isEqualTo(blocks);
        assertThat(readText("assets/mypack/atlases/beds.json")).isEqualTo("{\"sources\":[]}");
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 87.0

    @Test
    void format87SlicesSignAndHangingSignSheetsIntoBlockAndEditorTexturesAndIgnoresCustomNamespace() throws IOException {
        writePack(86, 2);
        writePixelSheet(TEXTURES + "entity/signs/oak.png", 64, 32);
        writePixelSheet(TEXTURES + "entity/signs/hanging/oak.png", 64, 32);
        writePixelSheet("assets/mypack/textures/entity/signs/oak.png", 64, 32);
        String customState = "{\"variants\":{\"\":{\"model\":\"mypack:block/oak_sign\"}}}";
        writeText("assets/mypack/blockstates/oak_sign.json", customState);

        upgrade(87);

        BufferedImage block = readPng(TEXTURES + "block/oak_sign.png");
        assertThat(block.getWidth()).isEqualTo(32);
        assertThat(block.getHeight()).isEqualTo(32);
        assertThat(block.getRGB(0, 0)).isEqualTo(pixel(2, 0));
        assertThat(block.getRGB(0, 1)).isEqualTo(pixel(2, 1));
        assertThat(block.getRGB(0, 28)).isEqualTo(pixel(26, 1));
        assertThat(block.getRGB(0, 29)).isEqualTo(pixel(26, 0));
        BufferedImage editor = readPng(TEXTURES + "gui/signs/oak.png");
        assertThat(editor.getWidth()).isEqualTo(24);
        assertThat(editor.getHeight()).isEqualTo(26);
        assertThat(editor.getRGB(0, 0)).isEqualTo(pixel(2, 2));
        assertThat(editor.getRGB(11, 12)).isEqualTo(pixel(2, 16));
        BufferedImage hanging = readPng(TEXTURES + "block/oak_hanging_sign.png");
        assertThat(hanging.getWidth()).isEqualTo(32);
        assertThat(hanging.getHeight()).isEqualTo(32);
        assertThat(hanging.getRGB(0, 16)).isEqualTo(pixel(0, 14));
        assertThat(hanging.getRGB(0, 0)).isEqualTo(pixel(4, 0));
        assertThat(hanging.getRGB(2, 26)).isEqualTo(pixel(16, 13));
        assertThat(hanging.getRGB(2, 27)).isEqualTo(pixel(16, 12));
        assertThat(exists(TEXTURES + "entity/signs/oak.png")).isTrue();
        assertThat(exists(TEXTURES + "entity/signs/hanging/oak.png")).isTrue();
        assertThat(exists("assets/mypack/textures/block/oak_sign.png")).isFalse();
        assertThat(readText("assets/mypack/blockstates/oak_sign.json")).isEqualTo(customState);
    }

    @Test
    void format87KeepsExistingTargetTextureAndWarns() throws IOException {
        writePack(86, 2);
        writePixelSheet(TEXTURES + "entity/signs/oak.png", 64, 32);
        writeText(TEXTURES + "block/oak_sign.png", "author-owned");

        List<String> warnings = upgrade(87);

        assertThat(readText(TEXTURES + "block/oak_sign.png")).isEqualTo("author-owned");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format87RetainsSignSheetWhenSourceHasSidecarMetadata() throws IOException {
        writePack(86, 2);
        String sheet = TEXTURES + "entity/signs/oak.png";
        writePixelSheet(sheet, 64, 32);
        writeText(sheet + ".mcmeta", "{\"animation\":{}}");

        List<String> warnings = upgrade(87);

        assertThat(exists(TEXTURES + "block/oak_sign.png")).isFalse();
        assertThat(exists(sheet)).isTrue();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format87RemovesSignsAtlasAndWarns() throws IOException {
        writePack(86, 2);
        writeText(ATLASES + "signs.json", "{\"sources\":[{\"type\":\"minecraft:directory\","
                + "\"prefix\":\"entity/signs/\",\"source\":\"entity/signs\"}]}");

        List<String> warnings = upgrade(87);

        assertThat(exists(ATLASES + "signs.json")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format87RemovesLegacySignStatesAndDeadModelsWhileKeepingNonLegacyStateAndReferencedModel() throws IOException {
        writePack(86, 2);
        writeText(BLOCKSTATES + "oak_sign.json", "{\"variants\":{\"\":{\"model\":\"minecraft:block/oak_sign\"}}}");
        writeText(MODELS + "block/oak_sign.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        writeText(BLOCKSTATES + "spruce_sign.json",
                "{\"variants\":{\"rotation=0\":{\"model\":\"minecraft:block/spruce_sign\"}}}");
        writeText(MODELS + "block/birch_sign.json", "{\"textures\":{\"particle\":\"minecraft:block/birch_planks\"}}");
        String custom = "{\"parent\":\"minecraft:block/birch_sign\"}";
        writeText(MODELS + "item/custom_sign.json", custom);

        List<String> warnings = upgrade(87);

        assertThat(exists(BLOCKSTATES + "oak_sign.json")).isFalse();
        assertThat(exists(MODELS + "block/oak_sign.json")).isFalse();
        assertThat(exists(BLOCKSTATES + "spruce_sign.json")).isTrue();
        assertThat(exists(MODELS + "block/birch_sign.json")).isTrue();
        assertThat(readText(MODELS + "item/custom_sign.json")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format87RemovesRemovedSignItemModelTypesAndKeepsPlainModels() throws IOException {
        writePack(86, 2);
        writeText(ITEMS + "oak_sign.json", "{\"model\":{\"type\":\"minecraft:special\","
                + "\"base\":\"minecraft:item/oak_sign\",\"model\":{\"type\":\"minecraft:standing_sign\","
                + "\"wood_type\":\"minecraft:oak\"}}}");
        writeText(ITEMS + "birch_sign.json", "{\"model\":{\"type\":\"minecraft:special\","
                + "\"base\":\"minecraft:item/birch_sign\",\"model\":{\"type\":\"minecraft:hanging_sign\","
                + "\"wood_type\":\"minecraft:birch\"}}}");
        String plain = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/oak_sign\"}}";
        writeText(ITEMS + "spruce_sign.json", plain);

        List<String> warnings = upgrade(87);

        assertThat(exists(ITEMS + "oak_sign.json")).isFalse();
        assertThat(exists(ITEMS + "birch_sign.json")).isFalse();
        assertThat(readText(ITEMS + "spruce_sign.json")).isEqualTo(plain);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 88.0

    @Test
    void format88AliasesTemplateModelsRewritesParentsInAnyNamespaceAndRemovesRetiredFriendsSprites() throws IOException {
        writePack(87);
        writeText(MODELS + "block/sign_rot_0.json", "{\"parent\":\"minecraft:block/block\",\"elements\":[]}");
        writeText(MODELS + "block/oak_sign_rot_0.json", "{\"parent\":\"minecraft:block/sign_rot_0\"}");
        writeText("assets/custom_pack/models/block/my_sign.json", "{\"parent\":\"minecraft:block/bed_head\"}");
        writeText(ITEMS + "custom_model.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:block/sign_rot_0\"}}");
        writeText(ITEMS + "custom_special.json",
                "{\"model\":{\"type\":\"minecraft:special\",\"base\":\"minecraft:block/bed_head\","
                        + "\"model\":{\"type\":\"minecraft:shield\"}}}");
        writeText(TEXTURES + "gui/sprites/friends/multiplayer/invite.png", "png");
        writeText(TEXTURES + "gui/sprites/friends/multiplayer/join_request.png", "png");
        writeText(TEXTURES + "gui/sprites/friends/accept.png", "png");

        List<String> warnings = upgrade(88);

        assertThat(exists(MODELS + "block/template_sign_rot_0.json")).isTrue();
        assertThat(readText(MODELS + "block/oak_sign_rot_0.json"))
                .contains("minecraft:block/template_sign_rot_0");
        assertThat(readText("assets/custom_pack/models/block/my_sign.json"))
                .contains("minecraft:block/template_bed_head");
        assertThat(readText(ITEMS + "custom_model.json")).contains("minecraft:block/template_sign_rot_0");
        assertThat(readText(ITEMS + "custom_special.json")).contains("minecraft:block/template_bed_head");
        assertThat(exists(TEXTURES + "gui/sprites/friends/multiplayer/invite.png")).isFalse();
        assertThat(exists(TEXTURES + "gui/sprites/friends/multiplayer/join_request.png")).isFalse();
        assertThat(exists(TEXTURES + "gui/sprites/friends/accept.png")).isTrue();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format88KeepsExistingTemplateTargetAndDoesNotRewriteLegacyReferences() throws IOException {
        writePack(87);
        writeText(MODELS + "block/sign_rot_0.json", "{\"parent\":\"minecraft:block/block\"}");
        String adapted = "{\"parent\":\"minecraft:block/block\",\"elements\":[]}";
        writeText(MODELS + "block/template_sign_rot_0.json", adapted);
        writeText(MODELS + "block/oak_sign_rot_0.json", "{\"parent\":\"minecraft:block/sign_rot_0\"}");

        List<String> warnings = upgrade(88);

        assertThat(readText(MODELS + "block/template_sign_rot_0.json")).isEqualTo(adapted);
        assertThat(readText(MODELS + "block/oak_sign_rot_0.json"))
                .contains("minecraft:block/sign_rot_0\"");
        assertThat(exists(MODELS + "block/sign_rot_0.json")).isTrue();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format88AliasesPillarTexturesWithSidecarAndRewritesModelTextureAndFaceReferences() throws IOException {
        writePack(87);
        writeText(TEXTURES + "block/purpur_pillar.png", "purpur");
        writeText(TEXTURES + "block/purpur_pillar.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeText(TEXTURES + "block/quartz_pillar.png", "quartz");
        writeText(MODELS + "block/purpur_pillar.json",
                "{\"textures\":{\"side\":\"minecraft:block/purpur_pillar\"},"
                        + "\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],"
                        + "\"faces\":{\"up\":{\"texture\":\"minecraft:block/quartz_pillar\"}}}]}");

        upgrade(88);

        assertThat(readText(TEXTURES + "block/purpur_pillar_side.png")).isEqualTo("purpur");
        assertThat(readText(TEXTURES + "block/purpur_pillar_side.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":true}}");
        assertThat(exists(TEXTURES + "block/quartz_pillar_side.png")).isTrue();
        Map<String, Object> model = readJson(MODELS + "block/purpur_pillar.json");
        assertThat(JsonAccess.object(model, "textures"))
                .containsEntry("side", "minecraft:block/purpur_pillar_side");
        Map<String, Object> element = JsonAccess.object(JsonAccess.array(model, "elements").get(0));
        Map<String, Object> face = JsonAccess.object(JsonAccess.object(element, "faces"), "up");
        assertThat(JsonAccess.string(face, "texture", "")).isEqualTo("minecraft:block/quartz_pillar_side");
    }

    // ------------------------------------------------------------------ 89.0

    @Test
    void format89WritesBasePaletteSidecarForTrimTexturesInVanillaAndCustomNamespaces() throws IOException {
        writePack(88);
        writeBytes(TEXTURES + "trims/entity/humanoid/custom_trim.png", new byte[]{1});
        writeBytes(TEXTURES + "trims/entity/humanoid_leggings/custom_trim.png", new byte[]{2});
        writeBytes("assets/mypack/textures/trims/entity/humanoid/mod_trim.png", new byte[]{3});
        writeText("assets/mypack/textures/trims/entity/humanoid/mod_trim.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeBytes(TEXTURES + "trims/entity/humanoid/already_configured.png", new byte[]{4});
        writeText(TEXTURES + "trims/entity/humanoid/already_configured.png.mcmeta",
                "{\"palette\":{\"base_palette\":\"custom:my_palette\"}}");

        upgrade(89);

        assertThat(basePalette(TEXTURES + "trims/entity/humanoid/custom_trim.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");
        assertThat(basePalette(TEXTURES + "trims/entity/humanoid_leggings/custom_trim.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");
        Map<String, Object> modMeta = readJson("assets/mypack/textures/trims/entity/humanoid/mod_trim.png.mcmeta");
        assertThat(JsonAccess.object(modMeta, "texture")).containsEntry("blur", Boolean.TRUE);
        assertThat(JsonAccess.object(modMeta, "palette")).containsEntry("base_palette", "minecraft:trim_base");
        assertThat(basePalette(TEXTURES + "trims/entity/humanoid/already_configured.png.mcmeta"))
                .isEqualTo("custom:my_palette");
    }

    @Test
    void format89UpgradesFormat36TrimTexturesToEntityPathsAndBasePalette() throws IOException {
        writePack(36);
        byte[] body = new byte[]{9, 8};
        byte[] legs = new byte[]{7, 6};
        writeBytes("assets/mypack/textures/trims/models/armor/ancient.png", body);
        writeBytes("assets/mypack/textures/trims/models/armor/ancient_leggings.png", legs);

        upgrade(89);

        assertThat(exists("assets/mypack/textures/trims/models/armor/ancient.png")).isFalse();
        assertThat(exists("assets/mypack/textures/trims/models/armor/ancient_leggings.png")).isFalse();
        assertThat(readBytes("assets/mypack/textures/trims/entity/humanoid/ancient.png")).isEqualTo(body);
        assertThat(readBytes("assets/mypack/textures/trims/entity/humanoid_leggings/ancient.png")).isEqualTo(legs);
        assertThat(basePalette("assets/mypack/textures/trims/entity/humanoid/ancient.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");
        assertThat(basePalette("assets/mypack/textures/trims/entity/humanoid_leggings/ancient.png.mcmeta"))
                .isEqualTo("minecraft:trim_base");
    }

    @Test
    void format89RewritesRetiredFarmlandTemplateParentToIndentedCube() throws IOException {
        writePack(88);
        writeText(MODELS + "block/farmland.json",
                "{\"parent\":\"minecraft:block/template_farmland\",\"textures\":{\"particle\":\"#dirt\","
                        + "\"top\":\"minecraft:block/farmland\",\"dirt\":\"minecraft:block/dirt\"}}");
        writeText("assets/mypack/models/block/custom_soil.json",
                "{\"parent\":\"block/template_farmland\",\"textures\":{\"top\":\"mypack:block/soil_top\","
                        + "\"dirt\":\"mypack:block/soil\"}}");
        String migrated = "{\"parent\":\"minecraft:block/template_cube_bottom_top_indented\"}";
        writeText(MODELS + "block/already_migrated.json", migrated);

        upgrade(89);

        Map<String, Object> farmland = readJson(MODELS + "block/farmland.json");
        assertThat(JsonAccess.string(farmland, "parent", ""))
                .isEqualTo("minecraft:block/template_cube_bottom_top_indented");
        Map<String, Object> textures = JsonAccess.object(farmland, "textures");
        assertThat(textures).containsEntry("bottom", "minecraft:block/dirt")
                .containsEntry("side", "minecraft:block/dirt")
                .containsEntry("dirt", "minecraft:block/dirt")
                .containsEntry("top", "minecraft:block/farmland");
        Map<String, Object> custom = readJson("assets/mypack/models/block/custom_soil.json");
        assertThat(JsonAccess.string(custom, "parent", ""))
                .isEqualTo("minecraft:block/template_cube_bottom_top_indented");
        assertThat(JsonAccess.object(custom, "textures")).containsEntry("side", "mypack:block/soil");
        assertThat(readText(MODELS + "block/already_migrated.json")).isEqualTo(migrated);
    }

    @Test
    void format89AliasesTrimPalettesRewritesAtlasSourcesAndRemovesArmorTrimsAtlas() throws IOException {
        writePack(88);
        writeText(TEXTURES + "trims/color_palettes/trim_palette.png", "base-png");
        writeText(TEXTURES + "trims/color_palettes/trim_palette.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeText(TEXTURES + "trims/color_palettes/iron.png", "iron-png");
        writeText(TEXTURES + "trims/color_palettes/iron_darker.png", "iron-darker-png");
        writeText(TEXTURES + "trims/color_palettes/gold.png", "gold-source");
        writeText(TEXTURES + "palettes/trim/gold.png", "author-gold");
        writeText(ATLASES + "armor_trims.json", "{}");
        writeText(ATLASES + "blocks.json", "{\"sources\":["
                + "{\"type\":\"minecraft:directory\",\"prefix\":\"block/\",\"source\":\"block\"},"
                + "{\"type\":\"minecraft:paletted_permutations\","
                + "\"palette_key\":\"minecraft:trims/color_palettes/trim_palette\","
                + "\"permutations\":{\"iron\":\"minecraft:trims/color_palettes/iron\","
                + "\"gold\":\"minecraft:trims/color_palettes/gold\","
                + "\"custom\":\"custom:trims/color_palettes/weird\"}}]}");
        writeText(MODELS + "block/template_farmland.json", "{\"parent\":\"minecraft:block/block\"}");
        String farmland = "{\"parent\":\"minecraft:block/template_farmland\",\"textures\":{\"dirt\":\"minecraft:block/dirt\"}}";
        writeText(MODELS + "block/farmland.json", farmland);

        List<String> warnings = upgrade(89);

        assertThat(readText(TEXTURES + "palettes/trim_base.png")).isEqualTo("base-png");
        assertThat(readText(TEXTURES + "palettes/trim_base.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":true}}");
        assertThat(readText(TEXTURES + "palettes/trim/iron.png")).isEqualTo("iron-png");
        assertThat(readText(TEXTURES + "palettes/trim/iron_darker.png")).isEqualTo("iron-darker-png");
        assertThat(readText(TEXTURES + "palettes/trim/gold.png")).isEqualTo("author-gold");
        assertThat(exists(TEXTURES + "trims/color_palettes/gold.png")).isTrue();
        assertThat(exists(ATLASES + "armor_trims.json")).isFalse();
        Map<String, Object> blocks = readJson(ATLASES + "blocks.json");
        List<Object> sources = JsonAccess.array(blocks, "sources");
        Map<String, Object> directory = JsonAccess.object(sources.get(0));
        assertThat(JsonAccess.string(directory, "type", "")).isEqualTo("minecraft:directory");
        Map<String, Object> paletteSource = JsonAccess.object(sources.get(1));
        Map<String, Object> permutations = JsonAccess.object(paletteSource, "permutations");
        assertThat(JsonAccess.string(paletteSource, "palette_key", ""))
                .isEqualTo("minecraft:trim_base");
        assertThat(JsonAccess.string(permutations, "iron", "")).isEqualTo("minecraft:trim/iron");
        assertThat(JsonAccess.string(permutations, "gold", "")).isEqualTo("minecraft:trim/gold");
        assertThat(JsonAccess.string(permutations, "custom", ""))
                .isEqualTo("custom:trims/color_palettes/weird");
        assertThat(readText(MODELS + "block/farmland.json")).isEqualTo(farmland);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 90.0

    @Test
    void format90RenamesCloudsAndWorldBorderPrograms() throws IOException {
        writePack(89);
        String fragment = "#version 330\n#moj_import <minecraft:oit.glsl>\nout vec4 fragColor;\n"
                + "void main() { fragColor = vec4(1.0); }\n";
        writeText(CORE + "rendertype_clouds.vsh", "#version 330\nvoid main() {}\n");
        writeText(CORE + "rendertype_clouds.fsh", fragment);
        writeText(CORE + "rendertype_world_border.vsh", "#version 330\nvoid main() {}\n");
        writeText(CORE + "rendertype_world_border.fsh", fragment);
        String custom = "assets/mypack/shaders/core/rendertype_clouds.fsh";
        String customText = "#version 330\n// custom\n";
        writeText(custom, customText);

        upgrade(90);

        assertThat(exists(CORE + "rendertype_clouds.vsh")).isFalse();
        assertThat(exists(CORE + "rendertype_clouds.fsh")).isFalse();
        assertThat(exists(CORE + "rendertype_world_border.vsh")).isFalse();
        assertThat(exists(CORE + "rendertype_world_border.fsh")).isFalse();
        assertThat(exists(CORE + "clouds.vsh")).isTrue();
        assertThat(readText(CORE + "clouds.fsh")).isEqualTo(fragment);
        assertThat(exists(CORE + "world_border.vsh")).isTrue();
        assertThat(readText(CORE + "world_border.fsh")).isEqualTo(fragment);
        assertThat(readText(custom)).isEqualTo(customText);
        assertThat(exists("assets/mypack/shaders/core/clouds.fsh")).isFalse();
    }

    @Test
    void format90DeletesOldProgramWhenRenamedTargetAlreadyExists() throws IOException {
        writePack(89);
        writeText(CORE + "rendertype_clouds.fsh", "#version 330\n// legacy\n");
        String adapted = "#version 330\n#moj_import <minecraft:oit.glsl>\nout vec4 fragColor;\n"
                + "void main() { fragColor = vec4(1.0); }\n";
        writeText(CORE + "clouds.fsh", adapted);

        List<String> warnings = upgrade(90);

        assertThat(exists(CORE + "rendertype_clouds.fsh")).isFalse();
        assertThat(readText(CORE + "clouds.fsh")).isEqualTo(adapted);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format90DeletesLegacyTransparencyPostEffectChain() throws IOException {
        writePack(89);
        writeText(VANILLA + "post_effect/transparency.json", "{}");
        writeText(SHADERS + "post/transparency.fsh", "#version 330\nvoid main() {}\n");

        List<String> warnings = upgrade(90);

        assertThat(exists(VANILLA + "post_effect/transparency.json")).isFalse();
        assertThat(exists(SHADERS + "post/transparency.fsh")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format90InjectsOitIntoFoggedPlainAndBranchingFragmentShaders() throws IOException {
        writePack(89);
        writeText(CORE + "block.fsh", BLOCK_FSH_90);
        writeText(CORE + "position_color.fsh", "#version 330\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "in vec4 vertexColor;\n"
                + "out vec4 fragColor;\n"
                + "void main() {\n"
                + "    vec4 color = vertexColor * ColorModulator;\n"
                + "    fragColor = color;\n"
                + "}\n");
        writeText(CORE + "text.fsh", "#version 330\n"
                + "#moj_import <minecraft:fog.glsl>\n"
                + "in vec4 vertexColor;\n"
                + "in vec2 texCoord0;\n"
                + "out vec4 fragColor;\n"
                + "void main() {\n"
                + "    vec4 color = vertexColor;\n"
                + "    if (texCoord0.x > 0.5) {\n"
                + "        fragColor = color * ColorModulator;\n"
                + "    } else {\n"
                + "        fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, "
                + "FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);\n"
                + "    }\n"
                + "}\n");

        upgrade(90);

        String block = readText(CORE + "block.fsh");
        assertThat(block)
                .contains("#moj_import <minecraft:oit.glsl>")
                .contains("#ifndef OIT_ALPHA_ONLY\nout vec4 fragColor;\n#endif")
                .contains("viarpOitColor = sampleColorForAccumulation(viarpOitColor);")
                .contains("vec4 viarpOitFog = vec4(FogColor.rgb * viarpOitColor.a, FogColor.a);")
                .contains("vec4 viarpOitFog = FogColor;")
                .contains("executeAlphaOnlyPhase(gl_FragCoord.z, viarpOitColor.a);")
                .contains("fragColor = apply_fog(viarpOitColor, sphericalVertexDistance, "
                        + "cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, "
                        + "FogRenderDistanceStart, FogRenderDistanceEnd, viarpOitFog);");
        String plain = readText(CORE + "position_color.fsh");
        assertThat(plain)
                .contains("vec4 viarpOitColor = color;")
                .contains("viarpOitColor = sampleColorForAccumulation(viarpOitColor);")
                .contains("fragColor = viarpOitColor;")
                .doesNotContain("viarpOitFog");
        String branch = readText(CORE + "text.fsh");
        assertThat(count(branch, "executeAlphaOnlyPhase")).isEqualTo(2);
        assertThat(branch).contains("viarpOitFog = FogColor;");
    }

    @Test
    void format90KeepsAlreadyAdaptedUnrelatedAndCustomShadersAndWarnsForUnadaptableOnes() throws IOException {
        writePack(89);
        String adapted = "#version 330\n"
                + "#moj_import <minecraft:oit.glsl>\n"
                + "#ifndef OIT_ALPHA_ONLY\n"
                + "out vec4 fragColor;\n"
                + "#endif\n"
                + "void main() {\n"
                + "    #ifdef OIT_ALPHA_ONLY\n"
                + "    executeAlphaOnlyPhase(gl_FragCoord.z, 1.0);\n"
                + "    #else\n"
                + "    fragColor = vec4(1.0);\n"
                + "    #endif\n"
                + "}\n";
        writeText(CORE + "terrain.fsh", adapted);
        String loop = "#version 330\n"
                + "out vec4 fragColor;\n"
                + "void main() {\n"
                + "    for (int i = 0; i < 4; i++) {\n"
                + "        fragColor = vec4(float(i));\n"
                + "    }\n"
                + "}\n";
        writeText(CORE + "block.fsh", loop);
        String qualified = "#version 330\n"
                + "layout(location = 0) out vec4 fragColor;\n"
                + "void main() {\n"
                + "    fragColor = vec4(1.0);\n"
                + "}\n";
        writeText(CORE + "entity.fsh", qualified);
        String helper = "#version 330\n"
                + "out vec4 fragColor;\n"
                + "void tint() {\n"
                + "    fragColor = vec4(1.0);\n"
                + "}\n"
                + "void main() {\n"
                + "    tint();\n"
                + "    fragColor = vec4(0.5);\n"
                + "}\n";
        writeText(CORE + "item.fsh", helper);
        String unrelated = "#version 330\nout vec4 fragColor;\nvoid main() {\n    fragColor = vec4(1.0);\n}\n";
        writeText(CORE + "rendertype_entity_cutout_no_cull.fsh", unrelated);
        String custom = "#version 330\nout vec4 fragColor;\nvoid main() {\n    fragColor = vec4(1.0);\n}\n";
        writeText("assets/mypack/shaders/core/block.fsh", custom);

        List<String> warnings = upgrade(90);

        assertThat(readText(CORE + "terrain.fsh")).isEqualTo(adapted);
        assertThat(readText(CORE + "block.fsh")).isEqualTo(loop);
        assertThat(readText(CORE + "entity.fsh")).isEqualTo(qualified);
        assertThat(readText(CORE + "item.fsh")).isEqualTo(helper);
        assertThat(readText(CORE + "rendertype_entity_cutout_no_cull.fsh")).isEqualTo(unrelated);
        assertThat(readText("assets/mypack/shaders/core/block.fsh")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    private static int count(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private int pixel(int x, int y) {
        return 0xFF000000 | (x << 8) | y;
    }

    private void writePixelSheet(String relative, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, pixel(x, y));
            }
        }
        writePng(relative, image);
    }

    private String basePalette(String relative) throws IOException {
        return JsonAccess.string(JsonAccess.object(readJson(relative), "palette"), "base_palette", "");
    }
}
