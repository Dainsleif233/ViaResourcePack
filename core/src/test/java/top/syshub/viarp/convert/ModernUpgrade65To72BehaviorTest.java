package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 65.0–72.0 的原版资源包迁移行为：后处理、lightmap、链条改名、terrain 采样、
 * light.glsl、GUI/月亮、LineWidth、mipmap 策略与 terrain/globals 契约。
 */
class ModernUpgrade65To72BehaviorTest extends PackUpgradeFixture {

    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String POST = "assets/minecraft/shaders/post/";
    private static final String POST_EFFECT = "assets/minecraft/post_effect/";
    private static final String INCLUDE = "assets/minecraft/shaders/include/";
    private static final String LIGHTMAP = CORE + "lightmap.fsh";
    private static final String TERRAIN_VSH = CORE + "terrain.vsh";
    private static final String TERRAIN_FSH = CORE + "terrain.fsh";
    private static final String GLOBALS = INCLUDE + "globals.glsl";
    private static final String DYNAMIC_TRANSFORMS = INCLUDE + "dynamictransforms.glsl";
    private static final String LINES = CORE + "rendertype_lines.vsh";
    private static final String MOON = "assets/minecraft/textures/environment/moon_phases.png";
    private static final String MOON_DIR = "assets/minecraft/textures/environment/celestial/moon/";
    private static final String GUI = "assets/minecraft/textures/gui/sprites/container/inventory/";
    private static final String[] MOON_PHASES = {
            "full_moon", "waning_gibbous", "third_quarter", "waning_crescent",
            "new_moon", "waxing_crescent", "first_quarter", "waxing_gibbous"
    };
    private static final String OLD_SAMPLE =
            "clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))";
    private static final String NEW_SAMPLE =
            "clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))";

    private static String glsl(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static String vertexShader(Object pass) {
        return JsonAccess.string(JsonAccess.object(pass), "vertex_shader", null);
    }

    // ------------------------------------------------------------------ 65.0

    @Test
    void format65RewritesRemovedPostEffectVertexShadersAndKeepsValidReferences() throws IOException {
        writePack(64);
        String effect = POST_EFFECT + "removed.json";
        writeText(effect, String.join("\n",
                "{",
                "  \"passes\": [",
                "    {\"vertex_shader\": \"minecraft:post/blur\", \"fragment_shader\": \"minecraft:post/blur\"},",
                "    {\"vertex_shader\": \"minecraft:post/sobel\", \"fragment_shader\": \"minecraft:post/blur\"},",
                "    {\"vertex_shader\": \"post/blit\", \"fragment_shader\": \"minecraft:post/blur\"},",
                "    {\"vertex_shader\": \"minecraft:post/invert\", \"fragment_shader\": \"minecraft:post/blur\"},",
                "    {\"vertex_shader\": \"minecraft:post/screenquad\", \"fragment_shader\": \"minecraft:post/blur\"},",
                "    {\"vertex_shader\": \"minecraft:core/blit_screen\", \"fragment_shader\": \"minecraft:post/blur\"}",
                "  ]",
                "}"));
        writeText(POST_EFFECT + "kept.json", "{\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/rotscale\",\"fragment_shader\":\"minecraft:post/spiderclip\"},"
                + "{\"vertex_shader\":\"mypack:post/custom\",\"fragment_shader\":\"mypack:post/custom\"}]}");
        String adaptedEffect = POST_EFFECT + "adapted.json";
        String adaptedSource = "{\"passes\":[{\"vertex_shader\":\"minecraft:core/screenquad\","
                + "\"fragment_shader\":\"minecraft:post/blur\"}]}";
        writeText(adaptedEffect, adaptedSource);
        String otherFragment = POST + "box_blur.fsh";
        String otherFragmentSource = "#version 150\nuniform sampler2D InSampler;\n";
        writeText(otherFragment, otherFragmentSource);

        upgrade(65, 0);

        List<Object> passes = JsonAccess.array(readJson(effect), "passes");
        assertThat(passes).hasSize(6);
        for (Object pass : passes) {
            assertThat(vertexShader(pass)).isEqualTo("minecraft:core/screenquad");
        }
        List<Object> kept = JsonAccess.array(readJson(POST_EFFECT + "kept.json"), "passes");
        assertThat(vertexShader(kept.get(0))).isEqualTo("minecraft:post/rotscale");
        assertThat(vertexShader(kept.get(1))).isEqualTo("mypack:post/custom");
        assertThat(readText(adaptedEffect)).isEqualTo(adaptedSource);
        assertThat(readText(otherFragment)).isEqualTo(otherFragmentSource);
    }

    @Test
    void format65RemovesDeadVanillaStageOverridesOnly() throws IOException {
        writePack(64);
        String[] dead = {
                POST + "blur.vsh", POST + "blit.vsh", POST + "invert.vsh",
                POST + "screenquad.vsh", POST + "sobel.vsh", CORE + "blit_screen.vsh"
        };
        for (String file : dead) {
            writeText(file, "#version 150\nin vec3 Position;\n");
        }
        String custom = "assets/mypack/shaders/post/blur.vsh";
        writeText(custom, "#version 150\nin vec4 Position;\n");

        List<String> warnings = upgrade(65, 0);

        for (String file : dead) {
            assertThat(exists(file)).as(file).isFalse();
        }
        assertThat(readText(custom)).isEqualTo("#version 150\nin vec4 Position;\n");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format65KeepsRetainedLegacyPostShaderInterfacesWithWarnings() throws IOException {
        writePack(64);
        String vertex = POST + "rotscale.vsh";
        String fragment = POST + "custom.fsh";
        String vertexSource = "#version 150\nin vec4 Position;\nuniform mat4 ProjMat;\n"
                + "#moj_import <minecraft:projection.glsl>\n";
        String fragmentSource = "#version 150\nin vec2 sampleStep;\nin vec2 oneTexel;\n";
        writeText(vertex, vertexSource);
        writeText(fragment, fragmentSource);

        List<String> warnings = upgrade(65, 0);

        assertThat(readText(vertex)).isEqualTo(vertexSource);
        assertThat(readText(fragment)).isEqualTo(fragmentSource);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format65RetainsUnreadablePostEffectJson() throws IOException {
        writePack(64);
        String broken = POST_EFFECT + "broken.json";
        writeText(broken, "{\"passes\": [");

        List<String> warnings = upgrade(65, 0);

        assertThat(readText(broken)).isEqualTo("{\"passes\": [");
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 65.2

    @Test
    void format65MinorRewritesLightmapUniformContractAndFoldsBranches() throws IOException {
        writePack(65, 1);
        writeText(LIGHTMAP, glsl(
                "#version 150",
                "",
                "layout(std140) uniform LightmapInfo {",
                "    float AmbientLightFactor;",
                "    float SkyFactor;",
                "    float BlockFactor;",
                "    int UseBrightLightmap;",
                "    float NightVisionFactor;",
                "    float DarknessScale;",
                "    float DarkenWorldFactor;",
                "    float BrightnessFactor;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "",
                "void main() {",
                "    float block_brightness = get_brightness(lightmapInfo.BlockFactor) * lightmapInfo.BlockFactor;",
                "    vec3 color = vec3(block_brightness);",
                "",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = mix(color, vec3(0.99, 1.12, 1.0), 0.25);",
                "        color = clamp(color, 0.0, 1.0);",
                "    } else {",
                "        color += lightmapInfo.SkyLightColor;",
                "        color = mix(color, vec3(0.75), 0.04);",
                "",
                "        vec3 darkened_color = color * vec3(0.7, 0.6, 0.6);",
                "        color = mix(color, darkened_color, lightmapInfo.DarkenWorldFactor);",
                "    }",
                "",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color - vec3(lightmapInfo.DarknessScale), 0.0, 1.0);",
                "    }",
                "",
                "    fragColor = vec4(color, 1.0);",
                "}"));

        List<String> warnings = upgrade(65, 2);

        String result = readText(LIGHTMAP);
        int structStart = result.indexOf("uniform LightmapInfo {");
        int structEnd = result.indexOf("} lightmapInfo;");
        assertThat(structStart).isGreaterThanOrEqualTo(0);
        assertThat(structEnd).isGreaterThan(structStart);
        String struct = result.substring(structStart, structEnd);
        assertThat(struct).doesNotContain("UseBrightLightmap");
        assertThat(struct).contains("    float BrightnessFactor;", "    vec3 SkyLightColor;",
                "    vec3 AmbientColor;");
        assertThat(struct.indexOf("vec3 SkyLightColor;")).isLessThan(struct.indexOf("vec3 AmbientColor;"));
        assertThat(result).doesNotContain("UseBrightLightmap").doesNotContain("curved_level");
        assertThat(result).doesNotContain("vec3(0.99, 1.12, 1.0)");
        assertThat(result).contains(
                "#version 150",
                "    return level / (4.0 - 3.0 * level);",
                "    color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);",
                "    color = clamp(color, 0.0, 1.0);",
                "    color += lightmapInfo.SkyLightColor;",
                "    color = mix(color, vec3(0.75), 0.04);",
                "    vec3 darkened_color = color * vec3(0.7, 0.6, 0.6);",
                "    color = mix(color, darkened_color, lightmapInfo.DarkenWorldFactor);",
                "    color = clamp(color - vec3(lightmapInfo.DarknessScale), 0.0, 1.0);",
                "    fragColor = vec4(color, 1.0);");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format65MinorKeepsAuthorEditsInTheNormalBranch() throws IOException {
        writePack(65, 1);
        writeText(LIGHTMAP, glsl(
                "uniform LightmapInfo {",
                "    float BlockFactor;",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "",
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = vec3(1.0);",
                "    } else {",
                "        color = mix(color, vec3(0.5), 0.04);",
                "    }",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color, 0.0, 1.0);",
                "    }",
                "}"));

        upgrade(65, 2);

        String result = readText(LIGHTMAP);
        assertThat(result).doesNotContain("UseBrightLightmap");
        assertThat(result).contains("vec3 AmbientColor;");
        assertThat(result).contains("color = mix(color, vec3(0.5), 0.04);");
        assertThat(result).contains("color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);");
        assertThat(result).doesNotContain("vec3(1.0)");
        assertThat(result).contains("color = clamp(color, 0.0, 1.0);");
    }

    @Test
    void format65MinorDropsACustomBrightBranch() throws IOException {
        writePack(65, 1);
        writeText(LIGHTMAP, glsl(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = mix(color, vec3(1.0, 0.5, 0.5), 0.25);",
                "    } else {",
                "        color = vec3(0.5);",
                "    }",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color, 0.0, 1.0);",
                "    }",
                "}"));

        List<String> warnings = upgrade(65, 2);

        String result = readText(LIGHTMAP);
        assertThat(result).doesNotContain("UseBrightLightmap");
        assertThat(result).doesNotContain("vec3(1.0, 0.5, 0.5)");
        assertThat(result).contains("color = vec3(0.5);");
        assertThat(result).contains("color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format65MinorPreservesCrlfLineEndings() throws IOException {
        writePack(65, 1);
        String source = glsl(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = vec3(1.0);",
                "    } else {",
                "        color = vec3(0.5);",
                "    }",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color, 0.0, 1.0);",
                "    }",
                "}").replace("\n", "\r\n");
        writeText(LIGHTMAP, source);

        upgrade(65, 2);

        String result = readText(LIGHTMAP);
        assertThat(result).contains("\r\n");
        assertThat(result.replace("\r\n", "")).doesNotContain("\n");
        assertThat(result).contains("    vec3 AmbientColor;\r\n} lightmapInfo;");
        assertThat(result).doesNotContain("UseBrightLightmap");
    }

    @Test
    void format65MinorRemovesUnrecognizedLightmapShaderAndIgnoresCustomNamespace() throws IOException {
        writePack(65, 1);
        String custom = glsl(
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = vec3(1.0);",
                "    }",
                "}");
        writeText(LIGHTMAP, custom);
        String customFile = "assets/mypack/shaders/core/lightmap.fsh";
        writeText(customFile, custom);

        List<String> warnings = upgrade(65, 2);

        assertThat(exists(LIGHTMAP)).isFalse();
        assertThat(readText(customFile)).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format65MinorRemovesPartiallyAdaptedLightmapShader() throws IOException {
        writePack(65, 1);
        writeText(LIGHTMAP, glsl(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "    vec3 AmbientColor;",
                "} lightmapInfo;"));

        List<String> warnings = upgrade(65, 2);

        assertThat(exists(LIGHTMAP)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format65MinorBoundaryDoesNotRunThe65Dot0Or65Dot2Rules() throws IOException {
        writePack(65, 0);
        String lightmap = glsl(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;");
        writeText(LIGHTMAP, lightmap);
        String effect = "{\"passes\":[{\"vertex_shader\":\"minecraft:post/blur\"}]}";
        writeText(POST_EFFECT + "blur.json", effect);
        writeText(POST + "blur.vsh", "#version 150\nin vec3 Position;\n");

        upgrade(65, 1);

        assertThat(readText(LIGHTMAP)).isEqualTo(lightmap);
        assertThat(readText(POST_EFFECT + "blur.json")).isEqualTo(effect);
        assertThat(exists(POST + "blur.vsh")).isTrue();
        assertUpgradedFormat(65, 1);
    }

    // ------------------------------------------------------------------ 67.0

    @Test
    void format67RenamesChainResourcesRewritesExactReferencesAndIsolatesOtherNames() throws IOException {
        writePack(66);
        String mc = "assets/minecraft/";
        writeText(mc + "blockstates/chain.json",
                "{\"variants\":{\"axis=y\":{\"model\":\"minecraft:block/chain\"}}}");
        writeText(mc + "items/chain.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/chain\"}}");
        writeText(mc + "models/block/chain.json",
                "{\"parent\":\"minecraft:block/template_chain\",\"textures\":{\"texture\":\"minecraft:block/chain\"}}");
        writeText(mc + "models/item/chain.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/chain\"}}");
        writeText(mc + "models/block/custom.json", "{\"parent\":\"minecraft:block/chain\"}");
        writeText(mc + "models/block/bare.json", "{\"parent\":\"block/chain\"}");
        writeText(mc + "textures/block/chain.png", "block-pixels");
        writeText(mc + "textures/block/chain.png.mcmeta", "{\"gui\":{\"scaling\":{\"width\":16,\"height\":16}}}");
        writeText(mc + "textures/item/chain.png", "item-pixels");
        String similar = mc + "models/block/similar.json";
        String similarSource = "{\"textures\":{\"a\":\"minecraft:block/copper_chain\","
                + "\"b\":\"minecraft:chain_command_block\",\"c\":\"minecraft:item/chainmail_helmet\"}}";
        writeText(similar, similarSource);
        String otherNamespace = "assets/example/models/block/chain.json";
        String otherSource = "{\"textures\":{\"texture\":\"minecraft:block/chain\"}}";
        writeText(otherNamespace, otherSource);

        upgrade(67, 0);

        String[] oldPaths = {
                "blockstates/chain.json", "items/chain.json", "models/block/chain.json",
                "models/item/chain.json", "textures/block/chain.png",
                "textures/block/chain.png.mcmeta", "textures/item/chain.png"
        };
        for (String old : oldPaths) {
            assertThat(exists(mc + old)).as(old).isFalse();
        }
        Map<String, Object> state = readJson(mc + "blockstates/iron_chain.json");
        Map<String, Object> axis = JsonAccess.object(JsonAccess.object(state, "variants"), "axis=y");
        assertThat(JsonAccess.string(axis, "model", null)).isEqualTo("minecraft:block/iron_chain");
        Map<String, Object> item = readJson(mc + "items/iron_chain.json");
        assertThat(JsonAccess.string(JsonAccess.object(item, "model"), "model", null))
                .isEqualTo("minecraft:item/iron_chain");
        assertThat(JsonAccess.string(JsonAccess.object(readJson(mc + "models/block/iron_chain.json"),
                "textures"), "texture", null)).isEqualTo("minecraft:block/iron_chain");
        assertThat(JsonAccess.string(JsonAccess.object(readJson(mc + "models/item/iron_chain.json"),
                "textures"), "layer0", null)).isEqualTo("minecraft:item/iron_chain");
        assertThat(readText(mc + "textures/block/iron_chain.png")).isEqualTo("block-pixels");
        assertThat(readText(mc + "textures/block/iron_chain.png.mcmeta"))
                .isEqualTo("{\"gui\":{\"scaling\":{\"width\":16,\"height\":16}}}");
        assertThat(readText(mc + "textures/item/iron_chain.png")).isEqualTo("item-pixels");
        assertThat(JsonAccess.string(readJson(mc + "models/block/custom.json"), "parent", null))
                .isEqualTo("minecraft:block/iron_chain");
        assertThat(JsonAccess.string(readJson(mc + "models/block/bare.json"), "parent", null))
                .isEqualTo("block/iron_chain");
        assertThat(readText(similar)).isEqualTo(similarSource);
        assertThat(readText(otherNamespace)).isEqualTo(otherSource);
    }

    @Test
    void format67KeepsRenamedDestinationAndStillMigratesIndependentFiles() throws IOException {
        writePack(66);
        String mc = "assets/minecraft/";
        String destination = "{\"variants\":{\"axis=y\":{\"model\":\"minecraft:block/iron_chain\"}}}";
        writeText(mc + "blockstates/chain.json", "{\"variants\":{}}");
        writeText(mc + "blockstates/iron_chain.json", destination);
        writeText(mc + "textures/block/chain.png", "legacy-block");
        writeText(mc + "textures/block/chain.png.mcmeta", "{\"legacy\":true}");
        writeText(mc + "textures/block/iron_chain.png", "author-block");
        writeText(mc + "items/chain.json", "{\"model\":{\"model\":\"minecraft:item/chain\"}}");

        List<String> warnings = upgrade(67, 0);

        assertThat(exists(mc + "blockstates/chain.json")).isFalse();
        assertThat(readText(mc + "blockstates/iron_chain.json")).isEqualTo(destination);
        assertThat(exists(mc + "textures/block/chain.png")).isFalse();
        assertThat(exists(mc + "textures/block/chain.png.mcmeta")).isFalse();
        assertThat(readText(mc + "textures/block/iron_chain.png")).isEqualTo("author-block");
        assertThat(exists(mc + "items/chain.json")).isFalse();
        assertThat(readText(mc + "items/iron_chain.json"))
                .contains("minecraft:item/iron_chain");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format67RetainsUnreadableJsonWhileStillRenamingChain() throws IOException {
        writePack(66);
        String mc = "assets/minecraft/";
        String broken = mc + "models/block/broken.json";
        String raw = "{\"parent\":\"minecraft:block/chain\"";
        writeText(broken, raw);
        writeText(mc + "textures/item/chain.png", "item-pixels");

        List<String> warnings = upgrade(67, 0);

        assertThat(readText(broken)).isEqualTo(raw);
        assertThat(exists(mc + "textures/item/chain.png")).isFalse();
        assertThat(readText(mc + "textures/item/iron_chain.png")).isEqualTo("item-pixels");
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 68.0

    @Test
    void format68RemovesDeadLightmapStagesOnlyInVanillaNamespace() throws IOException {
        writePack(67);
        for (String name : new String[]{"position_color_lightmap", "position_color_tex_lightmap"}) {
            writeText(CORE + name + ".vsh", "#version 150\nvoid main() {}\n");
            writeText(CORE + name + ".fsh", "#version 150\nvoid main() {}\n");
        }
        String custom = "assets/mypack/shaders/core/position_color_lightmap.vsh";
        writeText(custom, "#version 150\n");

        List<String> warnings = upgrade(68, 0);

        for (String name : new String[]{"position_color_lightmap", "position_color_tex_lightmap"}) {
            assertThat(exists(CORE + name + ".vsh")).as(name + ".vsh").isFalse();
            assertThat(exists(CORE + name + ".fsh")).as(name + ".fsh").isFalse();
        }
        assertThat(readText(custom)).isEqualTo("#version 150\n");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format68RewritesTerrainLightmapSampleToTexelCentersAndKeepsAdaptedShader() throws IOException {
        writePack(67);
        String source = glsl(
                "#version 150",
                "vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {",
                "    return texture(lightMap, " + OLD_SAMPLE + ");",
                "}");
        writeText(TERRAIN_VSH, source);
        String adapted = glsl(
                "#version 150",
                "// " + NEW_SAMPLE,
                "void main() {}");
        String adaptedFile = CORE + "position_tex.vsh";
        writeText(adaptedFile, adapted);

        upgrade(68, 0);

        String migrated = readText(TERRAIN_VSH);
        assertThat(migrated).contains(NEW_SAMPLE).doesNotContain(OLD_SAMPLE);
        assertThat(migrated).contains("#version 150", "vec4 minecraft_sample_lightmap");
        assertThat(readText(adaptedFile)).isEqualTo(adapted);
    }

    @Test
    void format68LeavesCustomTerrainLightmapExpressionAndCustomNamespaceAlone() throws IOException {
        writePack(67);
        String customTerrain = glsl(
                "#version 150",
                "vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {",
                "    return texture(lightMap, clamp(uv / 512.0, vec2(0.0), vec2(1.0)));",
                "}");
        writeText(TERRAIN_VSH, customTerrain);
        String otherTerrain = glsl("#version 150", OLD_SAMPLE);
        String otherFile = "assets/mypack/shaders/core/terrain.vsh";
        writeText(otherFile, otherTerrain);

        List<String> warnings = upgrade(68, 0);

        assertThat(readText(TERRAIN_VSH)).isEqualTo(customTerrain);
        assertThat(readText(otherFile)).isEqualTo(otherTerrain);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 69.0

    @Test
    void format69RemovesLegacyLightIncludeButKeepsPositionTexColorAndCustomNamespace() throws IOException {
        writePack(68);
        String light = INCLUDE + "light.glsl";
        String legacyLight = "#version 150\nvec4 minecraft_mix_light(vec3 a, vec3 b, vec3 n, vec4 c) { return c; }\n";
        writeText(light, legacyLight);
        String customLight = "assets/mypack/shaders/include/light.glsl";
        writeText(customLight, legacyLight);
        String positionVsh = CORE + "position_tex_color.vsh";
        String positionFsh = CORE + "position_tex_color.fsh";
        writeText(positionVsh, "#version 150\nvoid main() {}\n");
        writeText(positionFsh, "#version 150\nvoid main() {}\n");

        List<String> warnings = upgrade(69, 0);

        assertThat(exists(light)).isFalse();
        assertThat(readText(customLight)).isEqualTo(legacyLight);
        assertThat(exists(positionVsh)).isTrue();
        assertThat(exists(positionFsh)).isTrue();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format69KeepsLightIncludeThatAlreadyHasPerFaceFunctions() throws IOException {
        writePack(68);
        String light = INCLUDE + "light.glsl";
        String merged = "#version 330\nvec2 minecraft_compute_light(vec3 a, vec3 b, vec3 n) { return vec2(0.0); }\n";
        writeText(light, merged);

        upgrade(69, 0);

        assertThat(readText(light)).isEqualTo(merged);
    }

    // ------------------------------------------------------------------ 70.0

    @Test
    void format70SlicesMoonPhasesIntoSeparateSpritesAndCarriesSidecar() throws IOException {
        writePack(69);
        BufferedImage moon = new BufferedImage(128, 64, BufferedImage.TYPE_INT_ARGB);
        int[] expected = new int[8];
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 4; col++) {
                int index = row * 4 + col;
                int color = 0xFF000000 | ((0x10 + index) << 16) | ((0x20 + index) << 8) | (0x30 + index);
                expected[index] = color;
                for (int x = 0; x < 32; x++) {
                    for (int y = 0; y < 32; y++) {
                        moon.setRGB(col * 32 + x, row * 32 + y, color);
                    }
                }
            }
        }
        writePng(MOON, moon);
        writeText(MOON + ".mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(70, 0);

        assertThat(exists(MOON)).isFalse();
        assertThat(exists(MOON + ".mcmeta")).isFalse();
        for (int i = 0; i < MOON_PHASES.length; i++) {
            String target = MOON_DIR + MOON_PHASES[i] + ".png";
            assertThat(exists(target)).as(target).isTrue();
            BufferedImage tile = readPng(target);
            assertThat(tile.getWidth()).isEqualTo(32);
            assertThat(tile.getHeight()).isEqualTo(32);
            assertThat(tile.getRGB(0, 0)).isEqualTo(expected[i]);
            assertThat(tile.getRGB(31, 31)).isEqualTo(expected[i]);
            Map<String, Object> meta = readJson(target + ".mcmeta");
            assertThat(JsonAccess.object(meta, "texture").get("blur")).isEqualTo(false);
        }
    }

    @Test
    void format70DiscardsAnimatedMoonSidecarWithoutSlicing() throws IOException {
        writePack(69);
        writePng(MOON, 128, 64);
        writeText(MOON + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(70, 0);

        assertThat(exists(MOON)).isFalse();
        assertThat(exists(MOON + ".mcmeta")).isFalse();
        for (String phase : MOON_PHASES) {
            assertThat(exists(MOON_DIR + phase + ".png")).as(phase).isFalse();
        }
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format70KeepsAnExistingMoonSpriteAndWritesTheMissingPhases() throws IOException {
        writePack(69);
        writePng(MOON, 128, 64);
        String existing = MOON_DIR + "full_moon.png";
        writePng(existing, 16, 16);
        byte[] before = readBytes(existing);

        List<String> warnings = upgrade(70, 0);

        assertThat(readBytes(existing)).isEqualTo(before);
        assertThat(readPng(existing).getWidth()).isEqualTo(16);
        assertThat(readPng(MOON_DIR + "waning_gibbous.png").getWidth()).isEqualTo(32);
        assertThat(exists(MOON)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format70CopiesCelestialAliasesKeepingSourcesAndExistingTargets() throws IOException {
        writePack(69);
        String env = "assets/minecraft/textures/environment/";
        writeBytes(env + "sun.png", new byte[]{1, 2, 3});
        writeBytes(env + "celestial/sun.png", new byte[]{9});
        writeBytes(env + "end_flash.png", new byte[]{4, 5});
        writeText(env + "end_flash.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        List<String> warnings = upgrade(70, 0);

        assertThat(readBytes(env + "sun.png")).containsExactly(1, 2, 3);
        assertThat(readBytes(env + "celestial/sun.png")).containsExactly(9);
        assertThat(readBytes(env + "end_flash.png")).containsExactly(4, 5);
        assertThat(readBytes(env + "celestial/end_flash.png")).containsExactly(4, 5);
        assertThat(readText(env + "celestial/end_flash.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":false}}");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format70MergesSmallGuiEffectBackgroundIntoNineSlice() throws IOException {
        writePack(69);
        BufferedImage small = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        small.setRGB(1, 1, 0xFF112233);
        writePng(GUI + "effect_background_small.png", small);
        byte[] original = readBytes(GUI + "effect_background_small.png");

        upgrade(70, 0);

        assertThat(readBytes(GUI + "effect_background.png")).isEqualTo(original);
        BufferedImage merged = readPng(GUI + "effect_background.png");
        assertThat(merged.getWidth()).isEqualTo(32);
        assertThat(merged.getHeight()).isEqualTo(32);
        assertThat(merged.getRGB(1, 1)).isEqualTo(0xFF112233);
        Map<String, Object> scaling = JsonAccess.object(JsonAccess.object(readJson(
                GUI + "effect_background.png.mcmeta"), "gui"), "scaling");
        assertThat(JsonAccess.string(scaling, "type", null)).isEqualTo("nine_slice");
        assertThat(JsonAccess.integer(scaling, "width", -1)).isEqualTo(32);
        assertThat(JsonAccess.integer(scaling, "height", -1)).isEqualTo(32);
        assertThat(JsonAccess.integer(scaling, "border", -1)).isEqualTo(4);
        assertThat(exists(GUI + "effect_background_small.png")).isFalse();
    }

    @Test
    void format70KeepsExistingMergedGuiBackgroundAndDropsTheLegacySmall() throws IOException {
        writePack(69);
        writePng(GUI + "effect_background_small.png", 32, 32);
        writePng(GUI + "effect_background.png", 16, 16);
        byte[] before = readBytes(GUI + "effect_background.png");

        List<String> warnings = upgrade(70, 0);

        assertThat(readBytes(GUI + "effect_background.png")).isEqualTo(before);
        assertThat(exists(GUI + "effect_background.png.mcmeta")).isFalse();
        assertThat(exists(GUI + "effect_background_small.png")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format70DiscardsLargeGuiBackgroundAndSkipsNineSliceForNonSquareSmall() throws IOException {
        writePack(69);
        writePng(GUI + "effect_background_small.png", 64, 32);
        writePng(GUI + "effect_background_large.png", 120, 32);

        List<String> warnings = upgrade(70, 0);

        assertThat(readPng(GUI + "effect_background.png").getWidth()).isEqualTo(64);
        assertThat(readPng(GUI + "effect_background.png").getHeight()).isEqualTo(32);
        assertThat(exists(GUI + "effect_background.png.mcmeta")).isFalse();
        assertThat(exists(GUI + "effect_background_small.png")).isFalse();
        assertThat(exists(GUI + "effect_background_large.png")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format70RemovesLargeGuiBackgroundWhenNoSmallExists() throws IOException {
        writePack(69);
        writePng(GUI + "effect_background_large.png", 120, 32);

        List<String> warnings = upgrade(70, 0);

        assertThat(exists(GUI + "effect_background.png")).isFalse();
        assertThat(exists(GUI + "effect_background_large.png")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format70MovesLineWidthFromDynamicTransformsToLinesAttribute() throws IOException {
        writePack(69);
        String includeSource = "#version 330\n\nlayout(std140) uniform DynamicTransforms {\n"
                + "    mat4 ModelViewMat;\n    vec4 ColorModulator;\n    vec3 ModelOffset;\n"
                + "    mat4 TextureMat;\n    float LineWidth;\n};\n";
        writeText(DYNAMIC_TRANSFORMS, includeSource);
        String linesSource = "#version 330\n#moj_import <minecraft:dynamictransforms.glsl>\n\n"
                + "in vec3 Position;\n\nvoid main() {\n"
                + "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n"
                + "    vec2 lineOffset = vec2(-1.0, 1.0) * LineWidth / ScreenSize;\n}\n";
        writeText(LINES, linesSource);
        String commentOnly = "#version 330\n// LineWidth is gone\nvoid main() {\n}\n";
        String commentFile = CORE + "comment_only.vsh";
        writeText(commentFile, commentOnly);
        String customInclude = "assets/mypack/shaders/include/dynamictransforms.glsl";
        String customLines = "assets/mypack/shaders/core/rendertype_lines.vsh";
        writeText(customInclude, includeSource);
        writeText(customLines, linesSource);

        upgrade(70, 0);

        String migratedInclude = readText(DYNAMIC_TRANSFORMS);
        assertThat(migratedInclude).doesNotContain("float LineWidth;");
        assertThat(migratedInclude).contains("mat4 TextureMat;", "vec3 ModelOffset;", "mat4 ModelViewMat;");
        String migratedLines = readText(LINES);
        assertThat(migratedLines).contains("in float LineWidth;");
        assertThat(migratedLines.indexOf("in float LineWidth;"))
                .isLessThan(migratedLines.indexOf("void main"));
        assertThat(migratedLines).contains("gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);");
        assertThat(readText(commentFile)).isEqualTo(commentOnly);
        assertThat(readText(customInclude)).isEqualTo(includeSource);
        assertThat(readText(customLines)).isEqualTo(linesSource);
    }

    @Test
    void format70KeepsLinesShaderThatDeclaresItsOwnLineWidthBlock() throws IOException {
        writePack(69);
        String source = "#version 330\nlayout(std140) uniform DynamicTransforms {\n    mat4 TextureMat;\n"
                + "    float LineWidth;\n};\nvoid main() {\n    float w = LineWidth;\n}\n";
        writeText(LINES, source);

        List<String> warnings = upgrade(70, 0);

        assertThat(readText(LINES)).isEqualTo(source);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 71.0

    @Test
    void format71MapsLegacyMipmapFlagsAndKeepsOtherMetadataAndNamespaces() throws IOException {
        writePack(70);
        String leaves = "assets/minecraft/textures/block/leaves.png.mcmeta";
        writeText(leaves, "{\"texture\":{\"blur\":true,\"clamp\":true,\"darkened_cutout_mipmap\":true},"
                + "\"animation\":{\"frametime\":2}}");
        String glass = "assets/minecraft/textures/block/glass.png.mcmeta";
        writeText(glass, "{\"texture\":{\"darkened_cutout_mipmap\":false}}");
        String same = "assets/minecraft/textures/block/same.png.mcmeta";
        writeText(same, "{\"texture\":{\"darkened_cutout_mipmap\":true,\"mipmap_strategy\":\"dark_cutout\"}}");
        String custom = "assets/custompack/textures/block/custom.png.mcmeta";
        writeText(custom, "{\"texture\":{\"darkened_cutout_mipmap\":true}}");

        upgrade(71, 0);

        Map<String, Object> leavesTexture = JsonAccess.object(readJson(leaves), "texture");
        assertThat(JsonAccess.string(leavesTexture, "mipmap_strategy", null)).isEqualTo("dark_cutout");
        assertThat(leavesTexture).doesNotContainKey("darkened_cutout_mipmap");
        assertThat(leavesTexture.get("blur")).isEqualTo(true);
        assertThat(leavesTexture.get("clamp")).isEqualTo(true);
        assertThat(JsonAccess.integer(JsonAccess.object(readJson(leaves), "animation"), "frametime", -1))
                .isEqualTo(2);

        Map<String, Object> glassTexture = JsonAccess.object(readJson(glass), "texture");
        assertThat(JsonAccess.string(glassTexture, "mipmap_strategy", null)).isEqualTo("auto");
        assertThat(glassTexture).doesNotContainKey("darkened_cutout_mipmap");

        Map<String, Object> sameTexture = JsonAccess.object(readJson(same), "texture");
        assertThat(JsonAccess.string(sameTexture, "mipmap_strategy", null)).isEqualTo("dark_cutout");
        assertThat(sameTexture).doesNotContainKey("darkened_cutout_mipmap");

        Map<String, Object> customTexture = JsonAccess.object(readJson(custom), "texture");
        assertThat(JsonAccess.string(customTexture, "mipmap_strategy", null)).isEqualTo("dark_cutout");
        assertThat(customTexture).doesNotContainKey("darkened_cutout_mipmap");
    }

    @Test
    void format71DropsInvalidLegacyAndStrategyValuesAndKeepsConflictingExistingStrategy() throws IOException {
        writePack(70);
        String conflict = "assets/minecraft/textures/block/conflict.png.mcmeta";
        writeText(conflict, "{\"texture\":{\"darkened_cutout_mipmap\":true,\"mipmap_strategy\":\"mean\"}}");
        String invalidLegacy = "assets/minecraft/textures/block/flower.png.mcmeta";
        writeText(invalidLegacy, "{\"texture\":{\"darkened_cutout_mipmap\":\"true\"}}");
        String invalidStrategy = "assets/minecraft/textures/block/invalid.png.mcmeta";
        writeText(invalidStrategy, "{\"texture\":{\"blur\":true,\"mipmap_strategy\":\"fancy\"}}");

        List<String> warnings = upgrade(71, 0);

        Map<String, Object> conflictTexture = JsonAccess.object(readJson(conflict), "texture");
        assertThat(JsonAccess.string(conflictTexture, "mipmap_strategy", null)).isEqualTo("mean");
        assertThat(conflictTexture).doesNotContainKey("darkened_cutout_mipmap");

        Map<String, Object> invalidLegacyTexture = JsonAccess.object(readJson(invalidLegacy), "texture");
        assertThat(invalidLegacyTexture).doesNotContainKey("darkened_cutout_mipmap");
        assertThat(invalidLegacyTexture).doesNotContainKey("mipmap_strategy");

        Map<String, Object> invalidStrategyTexture = JsonAccess.object(readJson(invalidStrategy), "texture");
        assertThat(invalidStrategyTexture).doesNotContainKey("mipmap_strategy");
        assertThat(invalidStrategyTexture.get("blur")).isEqualTo(true);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format71LeavesUnrelatedFilesAloneAndRetainsUnreadableJson() throws IOException {
        writePack(70);
        String model = "assets/minecraft/models/block/not_a_texture.json";
        String modelSource = "{\"texture\":{\"darkened_cutout_mipmap\":true}}";
        writeText(model, modelSource);
        String clean = "assets/minecraft/textures/block/clean.png.mcmeta";
        String cleanSource = "{\"texture\":{\"blur\":false}}";
        writeText(clean, cleanSource);
        String other = "assets/minecraft/sounds/odd.png.mcmeta";
        String otherSource = "{\"texture\":{\"darkened_cutout_mipmap\":true}}";
        writeText(other, otherSource);
        String broken = "assets/minecraft/textures/block/broken.png.mcmeta";
        String brokenSource = "{\"texture\":{\"darkened_cutout_mipmap\":true}";
        writeText(broken, brokenSource);

        List<String> warnings = upgrade(71, 0);

        assertThat(readText(model)).isEqualTo(modelSource);
        assertThat(readText(clean)).isEqualTo(cleanSource);
        assertThat(readText(other)).isEqualTo(otherSource);
        assertThat(readText(broken)).isEqualTo(brokenSource);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 72.0

    @Test
    void format72RewritesTerrainProgramAndGlobalsContract() throws IOException {
        writePack(71);
        writeText(TERRAIN_VSH, glsl(
                "#version 330",
                "#moj_import <minecraft:fog.glsl>",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "#moj_import <minecraft:projection.glsl>",
                "void main() {",
                "    vec3 pos = Position + ModelOffset;",
                "    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);",
                "}"));
        writeText(TERRAIN_FSH, glsl(
                "#version 330",
                "#moj_import <minecraft:fog.glsl>",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "uniform sampler2D Sampler0;",
                "out vec4 fragColor;",
                "void main() {",
                "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;",
                "    fragColor = color;",
                "}"));
        writeText(GLOBALS, glsl(
                "#version 330",
                "layout(std140) uniform Globals {",
                "    vec2 ScreenSize;",
                "    float GlintAlpha;",
                "    float GameTime;",
                "    int MenuBlurRadius;",
                "};"));

        upgrade(72, 0);

        String migratedVsh = readText(TERRAIN_VSH);
        assertThat(migratedVsh).contains("#moj_import <minecraft:globals.glsl>",
                "#moj_import <minecraft:chunksection.glsl>",
                "vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;",
                "#moj_import <minecraft:fog.glsl>",
                "gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);");
        assertThat(migratedVsh).doesNotContain("dynamictransforms").doesNotContain("ModelOffset");
        String migratedFsh = readText(TERRAIN_FSH);
        assertThat(migratedFsh).contains("#moj_import <minecraft:chunksection.glsl>",
                "vec4 color = texture(Sampler0, texCoord0) * vertexColor;",
                "fragColor = color;");
        assertThat(migratedFsh).doesNotContain("dynamictransforms").doesNotContain("ColorModulator");
        String migratedGlobals = readText(GLOBALS);
        assertThat(migratedGlobals.indexOf("ivec3 CameraBlockPos;")).isGreaterThanOrEqualTo(0)
                .isLessThan(migratedGlobals.indexOf("vec3 CameraOffset;"));
        assertThat(migratedGlobals.indexOf("vec3 CameraOffset;"))
                .isLessThan(migratedGlobals.indexOf("vec2 ScreenSize;"));
        assertThat(migratedGlobals).contains(
                "    ivec3 CameraBlockPos;",
                "    vec3 CameraOffset;",
                "    vec2 ScreenSize;",
                "    float GlintAlpha;",
                "    float GameTime;",
                "    int MenuBlurRadius;");
    }

    @Test
    void format72DeletesTerrainOverridesThatKeepOtherDynamicTransformsMembers() throws IOException {
        writePack(71);
        writeText(TERRAIN_VSH, glsl(
                "#version 330",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "void main() {",
                "    vec3 pos = Position + ModelOffset;",
                "    vec3 sway = ModelOffset * 2.0;",
                "}"));
        writeText(TERRAIN_FSH, glsl(
                "#version 330",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "void main() {",
                "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;",
                "    color *= ColorModulator;",
                "}"));
        writeText(GLOBALS, glsl(
                "#version 330",
                "layout(std140) uniform Globals {",
                "    vec2 ScreenSize;",
                "    float Custom;",
                "};"));

        List<String> warnings = upgrade(72, 0);

        assertThat(exists(TERRAIN_VSH)).isFalse();
        assertThat(exists(TERRAIN_FSH)).isFalse();
        assertThat(exists(GLOBALS)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format72KeepsAlreadyAdaptedTerrainAndCustomNamespaceShaders() throws IOException {
        writePack(71);
        String adaptedVsh = glsl(
                "#version 330",
                "#moj_import <minecraft:globals.glsl>",
                "#moj_import <minecraft:chunksection.glsl>",
                "void main() {",
                "    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;",
                "}");
        String adaptedFsh = glsl(
                "#version 330",
                "#moj_import <minecraft:chunksection.glsl>",
                "void main() {",
                "    vec4 color = texture(Sampler0, texCoord0) * vertexColor;",
                "    color = mix(FogColor * vec4(1, 1, 1, color.a), color, ChunkVisibility);",
                "}");
        writeText(TERRAIN_VSH, adaptedVsh);
        writeText(TERRAIN_FSH, adaptedFsh);
        String customVsh = "assets/mypack/shaders/core/terrain.vsh";
        String customVshSource = "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "void main() { vec3 pos = Position + ModelOffset; }\n";
        writeText(customVsh, customVshSource);
        String customGlobals = "assets/mypack/shaders/include/globals.glsl";
        String customGlobalsSource = "layout(std140) uniform Globals {\n    vec2 ScreenSize;\n};\n";
        writeText(customGlobals, customGlobalsSource);

        upgrade(72, 0);

        assertThat(readText(TERRAIN_VSH)).isEqualTo(adaptedVsh);
        assertThat(readText(TERRAIN_FSH)).isEqualTo(adaptedFsh);
        assertThat(readText(customVsh)).isEqualTo(customVshSource);
        assertThat(readText(customGlobals)).isEqualTo(customGlobalsSource);
    }
}
