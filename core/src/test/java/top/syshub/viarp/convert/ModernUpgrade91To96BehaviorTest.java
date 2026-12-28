package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 91–96 格式节点的行为：只通过 ResourcePackUpgrader 升级真实资源包，并检查落盘产物。
 */
class ModernUpgrade91To96BehaviorTest extends PackUpgradeFixture {

    private static final String VANILLA = "assets/minecraft/";
    private static final String SHADERS = VANILLA + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String MODELS = VANILLA + "models/";
    private static final String ITEMS = VANILLA + "items/";
    private static final String TEXTURES = VANILLA + "textures/";
    private static final String LANG = VANILLA + "lang/en_us.json";
    private static final String ITEM_VSH = CORE + "item.vsh";

    private static final String LEGACY_OIT = "void handleOpaquePartDiscards(float alpha) {\n"
            + "    #ifdef OIT\n"
            + "    if (alpha > OIT_OPAQUE_PARTS_THRESHOLD) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    #elif defined(OIT_OPAQUE_PARTS_THRESHOLD)\n"
            + "    if (alpha <= OIT_OPAQUE_PARTS_THRESHOLD) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    #endif\n"
            + "}\n"
            + "\n"
            + "void executeAlphaOnlyPhase(float deviceDepth, float alpha) {\n"
            + "    calculateDepthBounds(deviceDepth);\n"
            + "}\n";

    private static final String LEGACY_BOUNDS = "out vec4 fragColor;\n"
            + "\n"
            + "void calculateDepthBounds(float deviceDepth) {\n"
            + "    float depth = deviceToLinearDepth(deviceDepth);\n"
            + "    fragColor = vec4(-depth, depth, deviceDepth, 0.0);\n"
            + "}\n";

    private static final String LEGACY_DEPTH_SAMPLE = "uniform sampler2D DepthBoundsSampler;\n"
            + "\n"
            + "float normalizeDepth(float depth, float transmittance) {\n"
            + "    float linearDepth = deviceToLinearDepth(depth);\n"
            + "    vec2 depthBoundsSample = texelFetch(DepthBoundsSampler, ivec2(gl_FragCoord.xy), 0).xy;\n"
            + "    vec2 depthBounds = vec2(-depthBoundsSample.x, depthBoundsSample.y);\n"
            + "\n"
            + "    float range = max(depthBounds.y - depthBounds.x, 0.0001);\n"
            + "    float distance = linearDepth - depthBounds.x;\n"
            + "    return max(clamp(distance / range, 0.0, 1.0) * (1.0 - 1.0 / COEFF_COUNT), 0.0);\n"
            + "}\n";

    private static final String LEGACY_SAMPLE = "void main() {\n"
            + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), "
            + "normalizeDepth(gl_FragCoord.z, transmittance), absorbance);\n"
            + "}\n";

    private static final String LEGACY_ADD_TRANSMITTANCE = "void addTransmittance(float alpha) {\n"
            + "    float transmittance = 1.0 - alpha;\n"
            + "    float depth = normalizeDepth(gl_FragCoord.z, transmittance);\n"
            + "}\n";

    private static final String LEGACY_COMMON = "#moj_import <minecraft:projection.glsl>\n"
            + "\n"
            + "float deviceToLinearDepth(float deviceDepth) {\n"
            + "    return deviceDepth;\n"
            + "}\n"
            + "\n"
            + "float toAbsorbance(float transmittance) {\n"
            + "    return max(-log(max(transmittance, 0.00001)), -0.1);\n"
            + "}\n";

    private static final String LEGACY_COMPOSITE = "void main() {\n"
            + "    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);\n"
            + "    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);\n"
            + "    float sampledTransmittance = sampleTransmittance(pixelCoords, 100000.0f, 0);\n"
            + "    float coverage = 1.0 - sampledTransmittance;\n"
            + "    fragColor = vec4(accumulatedColor.rgb, coverage);\n"
            + "    gl_FragDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n"
            + "}\n";

    private static final String DYNAMIC_TRANSFORMS_OLD = join(
            "layout(std140) uniform DynamicTransforms {",
            "    mat4 ModelViewMat;",
            "    vec4 ColorModulator;",
            "    vec3 ModelOffset;",
            "    mat4 TextureMat;",
            "};");

    private static final String GLOBALS_OLD = join(
            "layout(std140) uniform Globals {",
            "    ivec3 CameraBlockPos;",
            "    vec3 CameraOffset;",
            "    vec2 ScreenSize;",
            "    float GlintAlpha;",
            "    float GameTime;",
            "    int MenuBlurRadius;",
            "    int UseRgss;",
            "};");

    private static final String CHUNK_SECTION_OLD = join(
            "layout(std140) uniform ChunkSection {",
            "    mat4 ModelViewMat;",
            "    float ChunkVisibility;",
            "    ivec2 TextureSize;",
            "    ivec3 ChunkPosition;",
            "};");

    private static final String TERRAIN_94_VSH_OLD = join(
            "#version 330",
            "#extension GL_ARB_separate_shader_objects : require",
            "",
            "#include <minecraft:fog.glsl>",
            "#include <minecraft:globals.glsl>",
            "#include <minecraft:chunksection.glsl>",
            "#include <minecraft:projection.glsl>",
            "#include <minecraft:sample_lightmap.glsl>",
            "",
            "layout(location = 0) in vec3 Position;",
            "layout(location = 1) in vec4 Color;",
            "layout(location = 2) in vec2 UV0;",
            "layout(location = 3) in ivec2 UV2;",
            "",
            "#ifndef OIT_ALPHA_ONLY",
            "uniform sampler2D Sampler2;",
            "#endif",
            "",
            "layout(location = 0) out float sphericalVertexDistance;",
            "layout(location = 1) out float cylindricalVertexDistance;",
            "layout(location = 2) out vec4 vertexColor;",
            "layout(location = 3) out vec2 texCoord0;",
            "",
            "void main() {",
            "    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;",
            "    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);",
            "",
            "    sphericalVertexDistance = fog_spherical_distance(pos);",
            "    cylindricalVertexDistance = fog_cylindrical_distance(pos);",
            "    #ifndef OIT_ALPHA_ONLY",
            "    vertexColor = Color * sample_lightmap(Sampler2, UV2);",
            "    #else",
            "    vertexColor = Color;",
            "    #endif",
            "    texCoord0 = UV0;",
            "}");

    private static final String TERRAIN_94_FSH_OLD = join(
            "#version 330",
            "#extension GL_ARB_separate_shader_objects : require",
            "",
            "#include <minecraft:fog.glsl>",
            "#include <minecraft:globals.glsl>",
            "#include <minecraft:chunksection.glsl>",
            "#include <minecraft:texture_sampling.glsl>",
            "#include <minecraft:oit.glsl>",
            "",
            "uniform sampler2D Sampler0;",
            "",
            "layout(location = 0) in float sphericalVertexDistance;",
            "layout(location = 1) in float cylindricalVertexDistance;",
            "layout(location = 2) in vec4 vertexColor;",
            "layout(location = 3) in vec2 texCoord0;",
            "",
            "void main() {",
            "    vec4 color = vertexColor;",
            "    gl_FragColor = color;",
            "}");

    private static final String TERRAIN_96_VSH = join(
            "#version 330",
            "",
            "layout(location = 0) in vec3 Position;",
            "#ifdef MULTIDRAW_TERRAIN",
            "layout(location = 4) in ivec3 ChunkPosition;",
            "layout(location = 5) in float InChunkVisibility;",
            "#endif",
            "",
            "layout(location = 0) out float sphericalVertexDistance;",
            "#ifdef MULTIDRAW_TERRAIN",
            "layout(location = 4) flat out float ChunkVisibility;",
            "#endif",
            "",
            "void main() {",
            "    vec3 pos = Position;",
            "    #ifdef MULTIDRAW_TERRAIN",
            "    ChunkVisibility = InChunkVisibility;",
            "    #endif",
            "}");

    private static final String TERRAIN_96_FSH = join(
            "#version 330",
            "",
            "layout(location = 0) in float sphericalVertexDistance;",
            "#ifdef MULTIDRAW_TERRAIN",
            "layout(location = 4) flat in float ChunkVisibility;",
            "#endif",
            "",
            "layout(location = 0) out vec4 fragColor;",
            "",
            "void main() {",
            "    vec4 color = vec4(1.0);",
            "    color = mix(FogColor * vec4(1, 1, 1, color.a), color, ChunkVisibility);",
            "    fragColor = color;",
            "}");

    // ------------------------------------------------------------------ 91.0

    @Test
    void format91RewritesElementShadeIntoDirectionOverride() throws IOException {
        writePack(90);
        writeText(MODELS + "block/lamp.json",
                "{\"elements\":["
                        + "{\"from\":[0,0,0],\"to\":[16,16,16],\"shade\":false},"
                        + "{\"from\":[0,0,0],\"to\":[16,16,16],\"shade\":true},"
                        + "{\"from\":[0,0,0],\"to\":[16,16,16]}]}");
        writeText(MODELS + "block/odd.json",
                "{\"elements\":[{\"shade\":\"no\"},"
                        + "{\"shade\":false,\"shade_direction_override\":\"north\"},"
                        + "{\"shade\":false,\"shade_direction_override\":\"up\"}]}");
        writeText("assets/mypack/models/block/custom.json", "{\"elements\":[{\"shade\":false}]}");

        List<String> warnings = upgrade(91);

        List<Object> elements = JsonAccess.array(readJson(MODELS + "block/lamp.json"), "elements");
        assertThat(JsonAccess.object(elements.get(0)))
                .doesNotContainKey("shade")
                .containsEntry("shade_direction_override", "up");
        assertThat(JsonAccess.object(elements.get(1)))
                .doesNotContainKey("shade")
                .doesNotContainKey("shade_direction_override");
        assertThat(JsonAccess.object(elements.get(2))).doesNotContainKey("shade");
        List<Object> odd = JsonAccess.array(readJson(MODELS + "block/odd.json"), "elements");
        assertThat(JsonAccess.object(odd.get(0))).containsEntry("shade", "no");
        assertThat(JsonAccess.object(odd.get(1)))
                .containsEntry("shade", Boolean.FALSE)
                .containsEntry("shade_direction_override", "north");
        assertThat(JsonAccess.object(odd.get(2)))
                .doesNotContainKey("shade")
                .containsEntry("shade_direction_override", "up");
        List<Object> custom = JsonAccess.array(
                readJson("assets/mypack/models/block/custom.json"), "elements");
        assertThat(JsonAccess.object(custom.get(0)))
                .doesNotContainKey("shade")
                .containsEntry("shade_direction_override", "up");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format91RemovesUnreferencedLegacyLightItemAndTextureWithSidecar() throws IOException {
        writePack(90);
        writeText(MODELS + "item/light.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/light\"}}");
        writeText(TEXTURES + "item/light.png", "png");
        writeText(TEXTURES + "item/light.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        String light00 = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/light_00\"}}";
        writeText(ITEMS + "light_00.json", light00);

        List<String> warnings = upgrade(91);

        assertThat(exists(MODELS + "item/light.json")).isFalse();
        assertThat(exists(TEXTURES + "item/light.png")).isFalse();
        assertThat(exists(TEXTURES + "item/light.png.mcmeta")).isFalse();
        assertThat(readText(ITEMS + "light_00.json")).isEqualTo(light00);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format91KeepsLegacyLightItemWhenAnotherFileReferencesIt() throws IOException {
        writePack(90);
        String model = "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/light\"}}";
        writeText(MODELS + "item/light.json", model);
        writeText(TEXTURES + "item/light.png", "png");
        writeText(ITEMS + "light.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/light\"}}");

        upgrade(91);

        assertThat(readText(MODELS + "item/light.json")).isEqualTo(model);
        assertThat(exists(TEXTURES + "item/light.png")).isTrue();
    }

    @Test
    void format91MigratesOitDepthBoundsAndComposite() throws IOException {
        writePack(90);
        writeText(INCLUDE + "oit_depth_bounds.glsl", "out vec2 fragColor;\n\n"
                + "void calculateDepthBounds(float deviceDepth) {\n"
                + "    float depth = deviceToLinearDepth(deviceDepth);\n"
                + "    fragColor = vec2(-depth, depth);\n}\n");
        writeText(CORE + "oit_composite.fsh", "#version 330\n\nuniform sampler2D Sampler0;\n\n"
                + "in vec2 texCoord;\n\nout vec4 fragColor;\n\n"
                + "void main() {\n"
                + "    vec4 accumulatedColor = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);\n\n"
                + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), 100000.0f, 0);\n"
                + "    fragColor = vec4(accumulatedColor.rgb, 1.0 - sampledTransmittance);\n}\n");

        upgrade(91);

        assertThat(readText(INCLUDE + "oit_depth_bounds.glsl"))
                .contains("out vec4 fragColor;")
                .contains("fragColor = vec4(-depth, depth, deviceDepth, 0.0);");
        assertThat(readText(CORE + "oit_composite.fsh"))
                .contains("uniform sampler2D Sampler0;\nuniform sampler2D DepthBoundsSampler;")
                .contains("ivec2 pixelCoords = ivec2(gl_FragCoord.xy);\n"
                        + "    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);")
                .contains("sampleTransmittance(pixelCoords, 100000.0f, 0)")
                .contains("    gl_FragDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n}");
    }

    @Test
    void format91KeepsAdaptedOitShaderAndWarnsForUnrecognizedVariants() throws IOException {
        writePack(90);
        String bounds = "out vec4 fragColor;\n\nvoid calculateDepthBounds(float deviceDepth) {\n"
                + "    float depth = deviceToLinearDepth(deviceDepth);\n"
                + "    fragColor = vec4(-depth, depth, deviceDepth, 0.0);\n}\n";
        String composite = "#version 330\n\nuniform sampler2D Sampler0;\n\nout vec4 fragColor;\n\n"
                + "void main() {\n    fragColor = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);\n}\n";
        writeText(INCLUDE + "oit_depth_bounds.glsl", bounds);
        writeText(CORE + "oit_composite.fsh", composite);

        List<String> warnings = upgrade(91);

        assertThat(readText(INCLUDE + "oit_depth_bounds.glsl")).isEqualTo(bounds);
        assertThat(readText(CORE + "oit_composite.fsh")).isEqualTo(composite);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 92.0

    @Test
    void format92MigratesWholeLegacyOitChain() throws IOException {
        writePack(91);
        writeText(INCLUDE + "oit.glsl", LEGACY_OIT);
        writeText(INCLUDE + "oit_depth_bounds.glsl", LEGACY_BOUNDS);
        writeText(INCLUDE + "oit_depth_sample.glsl", LEGACY_DEPTH_SAMPLE);
        writeText(INCLUDE + "oit_sample.glsl", LEGACY_SAMPLE);
        writeText(INCLUDE + "oit_add_transmittance.glsl", LEGACY_ADD_TRANSMITTANCE);
        writeText(INCLUDE + "oit_common.glsl", LEGACY_COMMON);
        writeText(CORE + "oit_composite.fsh", LEGACY_COMPOSITE);
        writeText(CORE + "entity.fsh", "void main() {\n"
                + "    color *= faceVertexColor * ColorModulator;\n"
                + "\n"
                + "    handleOpaquePartDiscards(color.a);\n"
                + "\n"
                + "    #ifdef GLINT\n"
                + "    color.a = max(color.a, GlintAlpha);\n"
                + "    #endif\n"
                + "}\n");
        writeText(CORE + "item.fsh", "void main() {\n"
                + "    color *= vertexColor * ColorModulator;\n"
                + "\n"
                + "    handleOpaquePartDiscards(color.a);\n"
                + "\n"
                + "    gl_FragColor = color;\n"
                + "}\n");

        upgrade(92);

        String oit = readText(INCLUDE + "oit.glsl");
        assertThat(oit).doesNotContain("handleOpaquePartDiscards")
                .contains("calculateDepthBounds(deviceDepth, alpha);");
        assertThat(readText(INCLUDE + "oit_depth_bounds.glsl"))
                .contains("void calculateDepthBounds(float fragmentDeviceDepth, float alpha)")
                .contains("alpha > OIT_FULLY_OPAQUE_ALPHA ? fragmentDeviceDepth : 0.0")
                .contains("fragColor = vec4(-fragmentLinearDepth, fragmentLinearDepth, "
                        + "fragmentDeviceDepth, opaqueFragmentDeviceDepth);");
        String depthSample = readText(INCLUDE + "oit_depth_sample.glsl");
        assertThat(depthSample)
                .contains("const float OIT_HIGH_PRECISION_DEPTH_THRESHOLD = 10.0;")
                .contains("const int OIT_LOW_PRECISION_COEFF_COUNT = 2;")
                .contains("float normalizeDepth(float fragmentDeviceDepth)")
                .doesNotContain("float normalizeDepth(float depth, float transmittance)");
        assertThat(readText(INCLUDE + "oit_sample.glsl"))
                .contains("normalizeDepth(gl_FragCoord.z)")
                .doesNotContain("normalizeDepth(gl_FragCoord.z, transmittance)");
        assertThat(readText(INCLUDE + "oit_add_transmittance.glsl"))
                .contains("normalizeDepth(gl_FragCoord.z)")
                .doesNotContain("normalizeDepth(gl_FragCoord.z, transmittance)");
        assertThat(readText(INCLUDE + "oit_common.glsl"))
                .contains("const float OIT_FULLY_OPAQUE_ALPHA = 0.99;")
                .contains("const float OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE = 0.02;")
                .contains("return clamp(-log(transmittance), 0, 4.0);");
        assertThat(readText(CORE + "entity.fsh")).doesNotContain("handleOpaquePartDiscards");
        assertThat(readText(CORE + "item.fsh")).doesNotContain("handleOpaquePartDiscards");
        String composite = readText(CORE + "oit_composite.fsh");
        assertThat(composite)
                .contains("float coverage = 1.0 - (sampledTransmittance < "
                        + "OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE ? 0.0 : sampledTransmittance);")
                .contains("float closestBoundDeviceDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n"
                        + "    gl_FragDepth = closestBoundDeviceDepth;");
    }

    @Test
    void format92RemovesUnmigratableOitFilesAndOldContractCallers() throws IOException {
        writePack(91);
        writeText(INCLUDE + "oit.glsl", "void helper() {\n    handleOpaquePartDiscards(0.5);\n}\n");
        writeText(INCLUDE + "oit_depth_sample.glsl",
                "uniform sampler2D DepthBoundsSampler;\n"
                        + "\n"
                        + "float normalizeDepth(float depth, float transmittance) {\n"
                        + "    return depth * transmittance;\n"
                        + "}\n");
        writeText(CORE + "entity.fsh", "void main() {\n    handleOpaquePartDiscards(alpha);\n}\n");
        writeText(CORE + "custom.fsh", "void main() {\n"
                + "    float depth = normalizeDepth(gl_FragCoord.z, 0.5);\n"
                + "}\n");
        String commented = "void main() {\n"
                + "    // normalizeDepth(gl_FragCoord.z, 0.5);\n"
                + "    float depth = normalizeDepth(gl_FragCoord.z);\n"
                + "}\n";
        writeText(CORE + "commented.fsh", commented);
        writeText(ITEM_VSH, "#version 330\nout vec2 texCoord0;\n");

        List<String> warnings = upgrade(92);

        assertThat(exists(INCLUDE + "oit.glsl")).isFalse();
        assertThat(exists(INCLUDE + "oit_depth_sample.glsl")).isFalse();
        assertThat(exists(CORE + "entity.fsh")).isFalse();
        assertThat(exists(CORE + "custom.fsh")).isFalse();
        assertThat(exists(ITEM_VSH)).isFalse();
        assertThat(readText(CORE + "commented.fsh")).isEqualTo(commented);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format92KeepsCustomAbsorbanceAddsConstantsAndLeavesAdaptedOrCustomShadersAlone() throws IOException {
        writePack(91);
        writeText(INCLUDE + "oit_common.glsl",
                "#moj_import <minecraft:projection.glsl>\n"
                        + "\n"
                        + "float toAbsorbance(float transmittance) {\n"
                        + "    return pow(1.0 - transmittance, 2.0);\n"
                        + "}\n");
        String bounds = "out vec4 fragColor;\n"
                + "\n"
                + "void calculateDepthBounds(float fragmentDeviceDepth, float alpha) {\n"
                + "    fragColor = vec4(0.0);\n"
                + "}\n";
        String composite = "void main() {\n"
                + "    float coverage = 1.0 - (sampledTransmittance < "
                + "OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE ? 0.0 : sampledTransmittance);\n"
                + "    float closestBoundDeviceDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n"
                + "    gl_FragDepth = closestBoundDeviceDepth;\n"
                + "}\n";
        writeText(INCLUDE + "oit_depth_bounds.glsl", bounds);
        writeText(CORE + "oit_composite.fsh", composite);
        writeText("assets/mypack/shaders/include/oit.glsl", LEGACY_OIT);
        writeText("assets/mypack/shaders/core/oit_composite.fsh", LEGACY_COMPOSITE);

        List<String> warnings = upgrade(92);

        assertThat(readText(INCLUDE + "oit_common.glsl"))
                .contains("return pow(1.0 - transmittance, 2.0);")
                .contains("const float OIT_FULLY_OPAQUE_ALPHA = 0.99;");
        assertThat(readText(INCLUDE + "oit_depth_bounds.glsl")).isEqualTo(bounds);
        assertThat(readText(CORE + "oit_composite.fsh")).isEqualTo(composite);
        assertThat(readText("assets/mypack/shaders/include/oit.glsl")).isEqualTo(LEGACY_OIT);
        assertThat(readText("assets/mypack/shaders/core/oit_composite.fsh")).isEqualTo(LEGACY_COMPOSITE);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format92AddsGlintOutputAndOitAlphaOnlyGuardsToLegacyItemVertex() throws IOException {
        writePack(91);
        writeText(ITEM_VSH, "#version 330\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "uniform sampler2D Sampler2;\n"
                + "out vec4 lightMapColor;\n"
                + "out vec2 texCoord0;\n"
                + "void main() {\n"
                + "    lightMapColor = sample_lightmap(Sampler2, UV2);\n"
                + "    texCoord0 = UV0;\n"
                + "}\n");

        upgrade(92);

        assertThat(readText(ITEM_VSH))
                .contains("#ifndef OIT_ALPHA_ONLY\nuniform sampler2D Sampler2;\n#endif")
                .contains("#ifndef OIT_ALPHA_ONLY\n    lightMapColor = sample_lightmap(Sampler2, UV2);\n#endif")
                .contains("#ifdef GLINT")
                .contains("out vec2 texCoordGlint;")
                .contains("texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;");
    }

    // ------------------------------------------------------------------ 93.0

    @Test
    void format93RewritesImportsDropsIncludeVersionRenamesBuiltinsAndMigratesCustomNamespace() throws IOException {
        writePack(92);
        writeText(CORE + "block.vsh",
                "#version 330\n\n#moj_import <minecraft:projection.glsl>\n\nin vec3 Position;\n");
        writeText(INCLUDE + "helper.glsl", "#version 330\nuniform mat4 ProjMat;\n");
        writeText(CORE + "screenquad.vsh", "#version 330\n\nout vec2 texCoord;\n\nvoid main() {\n"
                + "    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);\n"
                + "#ifdef B3D_DEPTH_IS_ZERO_TO_ONE\n    float depth = 1.0;\n#endif\n}\n");
        writeText("assets/mypack/shaders/core/custom.vsh",
                "#version 330\n#moj_import <mypack:helper.glsl>\nout vec4 color;\n");

        upgrade(93);

        assertThat(readText(CORE + "block.vsh"))
                .contains("#include <minecraft:projection.glsl>")
                .contains("#version 330")
                .doesNotContain("#moj_import");
        assertThat(readText(INCLUDE + "helper.glsl")).isEqualTo("#include <minecraft:projection.glsl>\n");
        assertThat(readText(CORE + "screenquad.vsh"))
                .contains("gl_VertexIndex")
                .contains("#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE")
                .contains("layout(location = 0) out vec2 texCoord;")
                .doesNotContain("gl_VertexID")
                .doesNotContain("B3D_DEPTH_IS_ZERO_TO_ONE");
        assertThat(readText("assets/mypack/shaders/core/custom.vsh"))
                .contains("#include <mypack:helper.glsl>")
                .doesNotContain("#moj_import")
                .doesNotContain("layout(");
    }

    @Test
    void format93AddsLocationsFromVanillaInterfaceAndLeavesDeclaredStageUnchanged() throws IOException {
        writePack(92);
        writeText(CORE + "block.vsh", "#version 330\n\nin vec3 Position;\nin vec4 Color;\nin vec2 UV0;\nin ivec2 UV2;\n"
                + "\nout float sphericalVertexDistance;\nout float cylindricalVertexDistance;\n"
                + "\nout vec4 vertexColor;\nout vec2 texCoord0;\n");
        writeText(CORE + "rendertype_leash.fsh", "#version 330\nflat in vec4 vertexColor;\n");
        String extension = "#extension GL_ARB_separate_shader_objects : require";
        String declared = "#version 330\n" + extension + "\n\nlayout(location = 5) in vec3 Position;\n";
        writeText(CORE + "gui.vsh", declared);

        upgrade(93);

        String block = readText(CORE + "block.vsh");
        assertThat(block)
                .contains("layout(location = 0) in vec3 Position;")
                .contains("layout(location = 1) in vec4 Color;")
                .contains("layout(location = 2) in vec2 UV0;")
                .contains("layout(location = 3) in ivec2 UV2;")
                .contains("layout(location = 0) out float sphericalVertexDistance;")
                .contains("layout(location = 1) out float cylindricalVertexDistance;")
                .contains("layout(location = 2) out vec4 vertexColor;")
                .contains("layout(location = 3) out vec2 texCoord0;");
        assertThat(block.split(extension, -1)).hasSize(2);
        assertThat(block.indexOf(extension)).isGreaterThan(block.indexOf("#version 330"));
        assertThat(readText(CORE + "rendertype_leash.fsh"))
                .contains("layout(location = 2) flat in vec4 vertexColor;");
        assertThat(readText(CORE + "gui.vsh")).isEqualTo(declared);
    }

    @Test
    void format93DeletesUnlocatableStagesAndPlacesUnknownDeclarationsAfterVanillaInterface() throws IOException {
        writePack(92);
        writeText(CORE + "custom_stage.vsh", "#version 330\nout vec4 color;\n");
        writeText(CORE + "block.vsh", "in vec3 Position;\n");
        writeText(CORE + "gui.vsh", "#version 330\nin vec3 Custom;\n");

        List<String> warnings = upgrade(93);

        assertThat(exists(CORE + "custom_stage.vsh")).isFalse();
        assertThat(exists(CORE + "block.vsh")).isFalse();
        assertThat(readText(CORE + "gui.vsh"))
                .contains("layout(location = 8) in vec3 Custom;");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format93MovesBareVanillaUniformsIntoUboIncludesAndKeepsOpaqueSamplers() throws IOException {
        writePack(92);
        writeText(CORE + "rendertype_outline.vsh", join(
                "#version 150",
                "uniform mat4 ModelViewMat;",
                "uniform mat4 ProjMat;",
                "in vec3 Position;",
                "in vec4 Color;",
                "in vec2 UV0;",
                "out vec4 vertexColor;",
                "out vec2 texCoord0;",
                "void main() {",
                "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
                "    vertexColor = Color;",
                "    texCoord0 = UV0;",
                "}"));
        writeText(CORE + "rendertype_outline.fsh", join(
                "#version 150",
                "uniform sampler2D Sampler0;",
                "uniform vec4 ColorModulator;",
                "uniform float GameTime;",
                "in vec4 vertexColor;",
                "in vec2 texCoord0;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = texture(Sampler0, texCoord0) * vertexColor * ColorModulator * GameTime;",
                "}"));
        writeText(CORE + "position_color.vsh", join(
                "#version 330",
                "uniform mat4 ModelViewMat;",
                "uniform mat4 ProjMat;",
                "uniform vec2 ScreenSize;",
                "in vec3 Position;",
                "out vec4 vertexColor;",
                "void main() {",
                "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
                "    vertexColor = vec4(ScreenSize, 0.0, 1.0);",
                "}"));
        writeText(CORE + "position_color.fsh", join(
                "#version 330",
                "uniform vec4 ColorModulator;",
                "uniform float GameTime;",
                "in vec4 vertexColor;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = vertexColor * ColorModulator * GameTime;",
                "}"));
        writeText(CORE + "position_tex.fsh", join(
                "#version 330",
                "uniform sampler2D Sampler0;",
                "uniform vec4 ColorModulator;",
                "uniform float GameTime;",
                "in vec2 texCoord0;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = texture(Sampler0, texCoord0) * ColorModulator * GameTime;",
                "}"));
        writeText(CORE + "rendertype_beacon_beam.vsh", join(
                "#version 330",
                "uniform mat4 ModelViewMat;",
                "uniform mat4 ProjMat;",
                "uniform vec4 ColorModulator;",
                "in vec3 Position;",
                "in vec4 Color;",
                "in vec2 UV0;",
                "out vec4 vertexColor;",
                "out vec2 texCoord0;",
                "void main() {",
                "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
                "    vertexColor = Color * ColorModulator;",
                "    texCoord0 = UV0;",
                "}"));

        List<String> warnings = upgrade(93);

        assertThat(warnings).isEmpty();
        assertThat(readText(CORE + "rendertype_outline.vsh"))
                .contains("#include <minecraft:dynamictransforms.glsl>")
                .contains("#include <minecraft:projection.glsl>")
                .doesNotContain("uniform mat4 ModelViewMat;")
                .doesNotContain("uniform mat4 ProjMat;")
                .contains("gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);");
        assertThat(readText(CORE + "rendertype_outline.fsh"))
                .contains("#include <minecraft:dynamictransforms.glsl>")
                .contains("#include <minecraft:globals.glsl>")
                .contains("uniform sampler2D Sampler0;")
                .doesNotContain("uniform vec4 ColorModulator;")
                .doesNotContain("uniform float GameTime;");
        assertThat(readText(CORE + "position_color.vsh"))
                .contains("#include <minecraft:dynamictransforms.glsl>")
                .contains("#include <minecraft:projection.glsl>")
                .contains("#include <minecraft:globals.glsl>")
                .doesNotContain("uniform mat4 ModelViewMat;");
        assertThat(readText(CORE + "position_color.fsh"))
                .contains("#include <minecraft:dynamictransforms.glsl>")
                .contains("#include <minecraft:globals.glsl>")
                .doesNotContain("uniform vec4 ColorModulator;")
                .doesNotContain("uniform float GameTime;");
        assertThat(readText(CORE + "position_tex.fsh"))
                .contains("#include <minecraft:dynamictransforms.glsl>")
                .contains("#include <minecraft:globals.glsl>")
                .contains("uniform sampler2D Sampler0;")
                .doesNotContain("uniform vec4 ColorModulator;");
        assertThat(readText(CORE + "rendertype_beacon_beam.vsh"))
                .contains("#include <minecraft:dynamictransforms.glsl>")
                .contains("#include <minecraft:projection.glsl>")
                .doesNotContain("uniform mat4 ModelViewMat;")
                .doesNotContain("uniform vec4 ColorModulator;");
    }

    @Test
    void format93UsesVanillaInlineUboDefinitionsForStartupLightmapCloudsAndPostStages() throws IOException {
        writePack(92);
        writeText(CORE + "gui.vsh", join(
                "#version 330",
                "uniform mat4 ModelViewMat;",
                "uniform mat4 ProjMat;",
                "in vec3 Position;",
                "in vec4 Color;",
                "out vec4 vertexColor;",
                "void main() {",
                "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
                "    vertexColor = Color;",
                "}"));
        writeText(CORE + "lightmap.fsh", join(
                "#version 330",
                "uniform float SkyFactor;",
                "uniform float BrightnessFactor;",
                "uniform sampler2D Sampler0;",
                "in vec2 texCoord;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = texture(Sampler0, texCoord) * SkyFactor * BrightnessFactor;",
                "}"));
        writeText(CORE + "clouds.vsh", join(
                "#version 330",
                "uniform mat4 ModelViewMat;",
                "uniform vec4 CloudColor;",
                "uniform vec3 CloudOffset;",
                "uniform vec3 CellSize;",
                "out vec4 vertexColor;",
                "void main() {",
                "    gl_Position = ModelViewMat * vec4(CloudOffset, 1.0);",
                "    vertexColor = CloudColor * vec4(CellSize, 1.0);",
                "}"));
        writeText(SHADERS + "post/box_blur.fsh", join(
                "#version 330",
                "uniform float Radius;",
                "uniform vec2 BlurDir;",
                "uniform vec2 InSize;",
                "uniform vec2 OutSize;",
                "uniform float GameTime;",
                "in vec2 texCoord;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = vec4(Radius, BlurDir.x, InSize.x, OutSize.y) * GameTime;",
                "}"));

        List<String> warnings = upgrade(93);

        assertThat(warnings).isEmpty();
        assertThat(readText(CORE + "gui.vsh"))
                .contains("layout(std140) uniform DynamicTransforms {")
                .contains("layout(std140) uniform Projection {")
                .doesNotContain("#include <minecraft:dynamictransforms.glsl>")
                .doesNotContain("#include <minecraft:projection.glsl>")
                .doesNotContain("uniform mat4 ModelViewMat;")
                .doesNotContain("uniform mat4 ProjMat;");
        assertThat(readText(CORE + "lightmap.fsh"))
                .contains("layout(std140) uniform LightmapInfo {")
                .contains("float SkyFactor;")
                .contains("float BrightnessFactor;")
                .doesNotContain("uniform float SkyFactor;")
                .doesNotContain("lightmapInfo.");
        assertThat(readText(CORE + "clouds.vsh"))
                .contains("layout(std140) uniform CloudInfo {")
                .contains("vec4 CloudColor;")
                .contains("vec3 CloudOffset;")
                .contains("vec3 CellSize;")
                .contains("#include <minecraft:dynamictransforms.glsl>")
                .doesNotContain("uniform vec4 CloudColor;");
        assertThat(readText(SHADERS + "post/box_blur.fsh"))
                .contains("layout(std140) uniform BlurConfig {")
                .contains("vec2 BlurDir;")
                .contains("float Radius;")
                .contains("layout(std140) uniform SamplerInfo {")
                .contains("vec2 OutSize;")
                .contains("vec2 InSize;")
                .contains("#include <minecraft:globals.glsl>")
                .doesNotContain("uniform float Radius;")
                .doesNotContain("uniform float GameTime;");
    }

    @Test
    void format93RoutesModelViewMatIntoChunkSectionWhenTheStageUsesChunkSectionMembers() throws IOException {
        writePack(92);
        writeText(CORE + "terrain.vsh", join(
                "#version 330",
                "uniform mat4 ModelViewMat;",
                "uniform mat4 ProjMat;",
                "uniform vec3 ChunkPosition;",
                "uniform float ChunkVisibility;",
                "uniform vec2 TextureSize;",
                "uniform vec3 CameraOffset;",
                "in vec3 Position;",
                "out vec4 vertexColor;",
                "void main() {",
                "    gl_Position = ProjMat * ModelViewMat * vec4(Position + ChunkPosition + CameraOffset, 1.0);",
                "    vertexColor = vec4(ChunkVisibility, TextureSize, 1.0);",
                "}"));

        List<String> warnings = upgrade(93);

        assertThat(warnings).isEmpty();
        assertThat(readText(CORE + "terrain.vsh"))
                .contains("#include <minecraft:chunksection.glsl>")
                .contains("#include <minecraft:projection.glsl>")
                .contains("#include <minecraft:globals.glsl>")
                .doesNotContain("#include <minecraft:dynamictransforms.glsl>")
                .doesNotContain("uniform mat4 ModelViewMat;")
                .doesNotContain("uniform vec3 ChunkPosition;");
    }

    @Test
    void format93RemovesStagesWithUnmappableBareUniformsAndLeavesOpaqueSamplersAndCustomNamespaces() throws IOException {
        writePack(92);
        writeText(CORE + "position.fsh", join(
                "#version 330",
                "uniform sampler2D Sampler0;",
                "uniform vec3 MyCustomColor;",
                "in float sphericalVertexDistance;",
                "in float cylindricalVertexDistance;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = texture(Sampler0, vec2(sphericalVertexDistance, cylindricalVertexDistance)) * vec4(MyCustomColor, 1.0);",
                "}"));
        writeText(CORE + "position_color.fsh", join(
                "#version 330",
                "uniform sampler2D Sampler0;",
                "in vec4 vertexColor;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = texture(Sampler0, vertexColor.xy) * vertexColor;",
                "}"));
        String custom = join(
                "#version 330",
                "uniform mat4 ModelViewMat;",
                "uniform vec3 MyCustomColor;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = vec4(MyCustomColor, 1.0) * ModelViewMat[0];",
                "}") + "\n";
        writeText("assets/mypack/shaders/core/custom.fsh", custom);

        List<String> warnings = upgrade(93);

        assertThat(exists(CORE + "position.fsh")).isFalse();
        assertThat(warnings)
                .anyMatch(warning -> warning.contains(CORE + "position.fsh"))
                .anyMatch(warning -> warning.contains("non-opaque"));
        assertThat(warnings).noneMatch(warning -> warning.contains("position_color.fsh"));
        assertThat(warnings).noneMatch(warning -> warning.contains("assets/mypack/"));
        assertThat(readText(CORE + "position_color.fsh")).contains("uniform sampler2D Sampler0;");
        assertThat(readText("assets/mypack/shaders/core/custom.fsh")).isEqualTo(custom);
    }

    @Test
    void format93RemovesStandardIncludeOverrideWithBareOwnUboMembersAndWarns() throws IOException {
        writePack(92);
        writeText(INCLUDE + "projection.glsl", "#version 330\nuniform mat4 ProjMat;\n");
        writeText(INCLUDE + "dynamictransforms.glsl", "#version 330\nuniform mat4 ModelViewMat;\n");

        List<String> warnings = upgrade(93);

        assertThat(exists(INCLUDE + "projection.glsl")).isFalse();
        assertThat(exists(INCLUDE + "dynamictransforms.glsl")).isFalse();
        assertThat(warnings)
                .anyMatch(warning -> warning.contains(INCLUDE + "projection.glsl"))
                .anyMatch(warning -> warning.contains(INCLUDE + "dynamictransforms.glsl"));
    }

    @Test
    void format93DoesNotDuplicateExistingUboIncludesAndPreservesCrlf() throws IOException {
        writePack(92);
        String block = join(
                "#version 330",
                "#include <minecraft:dynamictransforms.glsl>",
                "uniform mat4 ModelViewMat;",
                "uniform vec4 ColorModulator;",
                "in vec3 Position;",
                "out vec4 vertexColor;",
                "void main() {",
                "    gl_Position = ModelViewMat * vec4(Position, 1.0);",
                "    vertexColor = ColorModulator;",
                "}") + "\n";
        writeText(CORE + "block.vsh", block.replace("\n", "\r\n"));

        List<String> warnings = upgrade(93);

        assertThat(warnings).isEmpty();
        String migrated = readText(CORE + "block.vsh");
        assertThat(migrated.split("minecraft:dynamictransforms.glsl", -1)).hasSize(2);
        assertThat(migrated)
                .doesNotContain("uniform mat4 ModelViewMat;")
                .doesNotContain("uniform vec4 ColorModulator;");
        assertThat(migrated.replace("\r\n", "")).doesNotContain("\n");
    }

    @Test
    void format93RemovesStageThatNeedsBothChunkSectionAndDynamicTransforms() throws IOException {
        writePack(92);
        writeText(CORE + "terrain.fsh", join(
                "#version 330",
                "uniform sampler2D Sampler0;",
                "uniform vec4 ColorModulator;",
                "uniform float ChunkVisibility;",
                "in vec2 texCoord0;",
                "out vec4 fragColor;",
                "void main() {",
                "    fragColor = texture(Sampler0, texCoord0) * ColorModulator * ChunkVisibility;",
                "}"));

        List<String> warnings = upgrade(93);

        assertThat(exists(CORE + "terrain.fsh")).isFalse();
        assertThat(warnings).anyMatch(warning -> warning.contains(CORE + "terrain.fsh"));
    }

    // ------------------------------------------------------------------ 94.0

    @Test
    void format94ReordersUniformBlocksInIncludesAndInlineCrlfsWhileKeepingUnknownBlockAndCustomNamespace() throws IOException {
        writePack(93);
        writeText(INCLUDE + "globals.glsl", GLOBALS_OLD);
        String unknown = join(
                "layout(std140) uniform DynamicTransforms {",
                "    mat4 ModelViewMat;",
                "    vec3 Custom;",
                "};");
        writeText(INCLUDE + "dynamictransforms.glsl", unknown);
        String gui = "// This is a copy of dynamicimports.glsl and projection.glsl\r\n"
                + DYNAMIC_TRANSFORMS_OLD.replace("\n", "\r\n")
                + "layout(std140) uniform Projection {\r\n    mat4 ProjMat;\r\n};\r\n";
        writeText(CORE + "gui.vsh", gui);
        writeText("assets/mypack/shaders/include/dynamictransforms.glsl", DYNAMIC_TRANSFORMS_OLD);

        List<String> warnings = upgrade(94);

        assertThat(readText(INCLUDE + "globals.glsl")).isEqualTo(join(
                "layout(std140) uniform Globals {",
                "    ivec3 CameraBlockPos;",
                "    float GlintAlpha;",
                "    vec3 CameraOffset;",
                "    float GameTime;",
                "    vec2 ScreenSize;",
                "    int MenuBlurRadius;",
                "    int UseRgss;",
                "};"));
        assertThat(readText(INCLUDE + "dynamictransforms.glsl")).isEqualTo(unknown);
        String migratedGui = readText(CORE + "gui.vsh");
        assertThat(migratedGui)
                .contains("    mat4 ModelViewMat;\r\n    mat4 TextureMat;\r\n    vec4 ColorModulator;")
                .contains("uniform Projection {\r\n    mat4 ProjMat;");
        assertThat(migratedGui.replace("\r\n", "")).doesNotContain("\n");
        assertThat(readText("assets/mypack/shaders/include/dynamictransforms.glsl"))
                .isEqualTo(DYNAMIC_TRANSFORMS_OLD);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format94MovesChunkSectionMembersIntoTheirNewBlock() throws IOException {
        writePack(93);
        writeText(INCLUDE + "chunksection.glsl", CHUNK_SECTION_OLD);

        upgrade(94);

        assertThat(readText(INCLUDE + "chunksection.glsl")).isEqualTo(join(
                "layout(std140) uniform ChunkSection {",
                "    ivec3 ChunkPosition;",
                "    float ChunkVisibility;",
                "};"));
    }

    @Test
    void format94GuardsTerrainIncludesAddsMultiDrawAttributesAndWarnsForAffectedDependents() throws IOException {
        writePack(93);
        writeText(CORE + "terrain.vsh", TERRAIN_94_VSH_OLD);
        writeText(CORE + "terrain.fsh", TERRAIN_94_FSH_OLD);
        writeText(INCLUDE + "chunksection.glsl", CHUNK_SECTION_OLD);
        String dependent = "#version 330\n#include <minecraft:chunksection.glsl>\nvoid main() {\n"
                + "    gl_Position = ModelViewMat * vec4(1.0);\n}\n";
        writeText(CORE + "custom.fsh", dependent);

        List<String> warnings = upgrade(94);

        String vertex = readText(CORE + "terrain.vsh");
        assertThat(vertex)
                .contains("#include <minecraft:terrainglobals.glsl>")
                .contains("#ifndef MULTIDRAW_TERRAIN\n    #include <minecraft:chunksection.glsl>\n#endif")
                .contains("#ifdef MULTIDRAW_TERRAIN\nlayout(location = 4) in ivec3 ChunkPosition;\n"
                        + "layout(location = 5) in float InChunkVisibility;\n#endif")
                .contains("#ifdef MULTIDRAW_TERRAIN\nlayout(location = 4) flat out float ChunkVisibility;\n#endif")
                .contains("    #ifdef MULTIDRAW_TERRAIN\n    ChunkVisibility = InChunkVisibility;\n    #endif\n}");
        String fragment = readText(CORE + "terrain.fsh");
        assertThat(fragment)
                .contains("#include <minecraft:terrainglobals.glsl>")
                .contains("#ifndef MULTIDRAW_TERRAIN\n    #include <minecraft:chunksection.glsl>\n#endif")
                .contains("#ifdef MULTIDRAW_TERRAIN\nlayout(location = 4) flat in float ChunkVisibility;\n#endif");
        assertThat(readText(CORE + "custom.fsh")).isEqualTo(dependent);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format94KeepsTerrainVariantItCannotRecognizeAndWarns() throws IOException {
        writePack(93);
        String custom = join(
                "#version 330",
                "#include <minecraft:chunksection.glsl>",
                "in vec3 Position;",
                "void main() {",
                "    gl_Position = ModelViewMat * vec4(Position, 1.0);",
                "}");
        writeText(CORE + "terrain.vsh", custom);

        List<String> warnings = upgrade(94);

        assertThat(readText(CORE + "terrain.vsh")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format94AddsExplicitDepthGuardToOitIncludes() throws IOException {
        writePack(93);
        writeText(INCLUDE + "oit_add_transmittance.glsl", join(
                "void addTransmittance(float alpha) {",
                "    float transmittance = 1.0 - alpha;",
                "    coeff[0][0] = transmittance;",
                "}"));
        writeText(INCLUDE + "oit_sample.glsl", join(
                "#ifdef OIT_ACCUMULATE",
                "vec4 sampleColorForAccumulation(vec4 color) {",
                "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), 0.5, 0.1);",
                "    return vec4(color.rgb * color.a, color.a) * sampledTransmittance;",
                "}",
                "#endif"));

        upgrade(94);

        assertThat(readText(INCLUDE + "oit_add_transmittance.glsl"))
                .contains("    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
                        + "    gl_FragDepth = gl_FragCoord.z;\n    #endif\n}");
        assertThat(readText(INCLUDE + "oit_sample.glsl"))
                .contains("    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
                        + "    gl_FragDepth = gl_FragCoord.z;\n    #endif\n"
                        + "    float sampledTransmittance =");
    }

    @Test
    void format94ConvertsEquipmentTrimReplacementsAndKeepsUnconvertibleOnes() throws IOException {
        writePack(93);
        writeText(VANILLA + "equipment/pig.json",
                "{\"layers\":{},\"trim_palette_replacements\":{"
                        + "\"minecraft:trim/iron\":\"minecraft:trim/iron_darker\"}}");
        String unknown = "{\"trim_palette_replacements\":{\"minecraft:trim/custom\":\"minecraft:trim/iron\"}}";
        writeText(VANILLA + "equipment/horse.json", unknown);
        String conflict = "{\"trim_palette_replacements\":{\"minecraft:trim/iron\":\"minecraft:trim/iron_darker\"},"
                + "\"trim_overrides\":[]}";
        writeText(VANILLA + "equipment/cow.json", conflict);

        List<String> warnings = upgrade(94);

        Map<String, Object> pig = readJson(VANILLA + "equipment/pig.json");
        assertThat(pig).doesNotContainKey("trim_palette_replacements");
        List<Object> overrides = JsonAccess.array(pig, "trim_overrides");
        assertThat(overrides).hasSize(1);
        Map<String, Object> override = JsonAccess.object(overrides.get(0));
        assertThat(JsonAccess.object(override, "when")).containsEntry("material", "minecraft:iron");
        assertThat(override).containsEntry("palette", "minecraft:trim/iron_darker");
        assertThat(readText(VANILLA + "equipment/horse.json")).isEqualTo(unknown);
        assertThat(readText(VANILLA + "equipment/cow.json")).isEqualTo(conflict);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 95.0

    @Test
    void format95RemovesRetiredOitIncludesButKeepsDepthBoundsAndCustomNamespace() throws IOException {
        writePack(94);
        String[] files = {
                "include/oit.glsl", "include/oit_common.glsl", "include/oit_sample.glsl",
                "include/oit_depth_sample.glsl", "include/oit_add_transmittance.glsl",
                "core/oit_composite.fsh"
        };
        for (String file : files) {
            writeText(SHADERS + file, "#version 150\n");
        }
        String depthBounds = "#version 150\n// depth bounds\n";
        writeText(INCLUDE + "oit_depth_bounds.glsl", depthBounds);
        String custom = "#version 150\n// custom oit\n";
        writeText("assets/mypack/shaders/include/oit.glsl", custom);

        List<String> warnings = upgrade(95);

        for (String file : files) {
            assertThat(exists(SHADERS + file)).isFalse();
        }
        assertThat(readText(INCLUDE + "oit_depth_bounds.glsl")).isEqualTo(depthBounds);
        assertThat(readText("assets/mypack/shaders/include/oit.glsl")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format95ReplacesMapColorTintsInPlaceAcrossNestedItemModelNodes() throws IOException {
        writePack(94);
        writeText(ITEMS + "filled_map.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/filled_map\","
                        + "\"tints\":[{\"type\":\"minecraft:map_color\"},{\"type\":\"minecraft:dye\",\"index\":0}]}}");
        writeText(ITEMS + "nested.json",
                "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:custom\","
                        + "\"cases\":[{\"when\":\"a\",\"model\":{\"type\":\"minecraft:model\","
                        + "\"model\":\"minecraft:item/a\",\"tints\":[{\"type\":\"map_color\"}]}}],"
                        + "\"fallback\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:using_item\","
                        + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/b\","
                        + "\"tints\":[{\"type\":\"minecraft:map_color\"},{\"type\":\"minecraft:constant\",\"value\":3}]},"
                        + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/c\"}}}}");
        writeText("assets/mypack/items/custom.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"mypack:item/x\","
                        + "\"tints\":[{\"type\":\"minecraft:map_color\"}]}}");
        String plain = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/plain\"}}";
        writeText(ITEMS + "plain.json", plain);

        List<String> warnings = upgrade(95);

        List<Object> tints = JsonAccess.array(JsonAccess.object(readJson(ITEMS + "filled_map.json"), "model"), "tints");
        assertThat(tints).hasSize(2);
        assertThat(JsonAccess.string(JsonAccess.object(tints.get(0)), "type", "")).isEqualTo("minecraft:constant");
        assertThat(JsonAccess.integer(JsonAccess.object(tints.get(0)), "value", 0)).isEqualTo(-1);
        assertThat(JsonAccess.string(JsonAccess.object(tints.get(1)), "type", "")).isEqualTo("minecraft:dye");
        Map<String, Object> select = JsonAccess.object(readJson(ITEMS + "nested.json"), "model");
        Map<String, Object> caseModel = JsonAccess.object(JsonAccess.object(JsonAccess.array(select, "cases").get(0)), "model");
        Map<String, Object> caseTint = JsonAccess.object(JsonAccess.array(caseModel, "tints").get(0));
        assertThat(JsonAccess.string(caseTint, "type", "")).isEqualTo("minecraft:constant");
        assertThat(JsonAccess.integer(caseTint, "value", 0)).isEqualTo(-1);
        Map<String, Object> fallback = JsonAccess.object(select, "fallback");
        Map<String, Object> onTrue = JsonAccess.object(fallback, "on_true");
        List<Object> onTrueTints = JsonAccess.array(onTrue, "tints");
        assertThat(JsonAccess.integer(JsonAccess.object(onTrueTints.get(0)), "value", 0)).isEqualTo(-1);
        assertThat(JsonAccess.integer(JsonAccess.object(onTrueTints.get(1)), "value", 0)).isEqualTo(3);
        assertThat(JsonAccess.array(JsonAccess.object(fallback, "on_false"), "tints")).isNull();
        Map<String, Object> custom = JsonAccess.object(readJson("assets/mypack/items/custom.json"), "model");
        Map<String, Object> customTint = JsonAccess.object(JsonAccess.array(custom, "tints").get(0));
        assertThat(JsonAccess.string(customTint, "type", "")).isEqualTo("minecraft:constant");
        assertThat(JsonAccess.integer(customTint, "value", 0)).isEqualTo(-1);
        assertThat(readText(ITEMS + "plain.json")).isEqualTo(plain);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format95RemovesUnreferencedFilledMapMarkingsTextureAndSidecar() throws IOException {
        writePack(94);
        String texture = TEXTURES + "item/filled_map_markings.png";
        writePng(texture, 2, 2);
        writeText(texture + ".mcmeta", "{\"texture\":{\"blur\":true}}");
        String model = "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\"}}";
        writeText(MODELS + "item/filled_map.json", model);

        List<String> warnings = upgrade(95);

        assertThat(exists(texture)).isFalse();
        assertThat(exists(texture + ".mcmeta")).isFalse();
        assertThat(readText(MODELS + "item/filled_map.json")).isEqualTo(model);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format95StripsDanglingMapMarkingsLayerWhenTextureIsAbsent() throws IOException {
        writePack(94);
        writeText(MODELS + "item/filled_map.json",
                "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\","
                        + "\"layer1\":\"item/filled_map_markings\"}}");

        List<String> warnings = upgrade(95);

        Map<String, Object> textures = JsonAccess.object(readJson(MODELS + "item/filled_map.json"), "textures");
        assertThat(textures).containsEntry("layer0", "item/filled_map").doesNotContainKey("layer1");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format95KeepsFilledMapMarkingsWhenPackProvidesAndReferencesIt() throws IOException {
        writePack(94);
        String texture = TEXTURES + "item/filled_map_markings.png";
        writePng(texture, 4, 3);
        String model = "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\","
                + "\"layer1\":\"item/filled_map_markings\"}}";
        writeText(MODELS + "item/filled_map.json", model);

        upgrade(95);

        assertThat(exists(texture)).isTrue();
        assertThat(readPng(texture).getWidth()).isEqualTo(4);
        assertThat(readPng(texture).getHeight()).isEqualTo(3);
        assertThat(readText(MODELS + "item/filled_map.json")).contains("item/filled_map_markings");
    }

    // ------------------------------------------------------------------ 96.0

    @Test
    void format96RewritesTerrainChunkVisibilityIntoDistanceFadeAndRemovesTextBackground() throws IOException {
        writePack(95);
        writeText(CORE + "terrain.vsh", TERRAIN_96_VSH);
        writeText(CORE + "terrain.fsh", TERRAIN_96_FSH);
        writeText(CORE + "text_background.vsh", "#version 150\nvoid main() {}\n");
        writeText(CORE + "text_background.fsh", "#version 150\nvoid main() {}\n");
        String custom = "assets/mypack/shaders/core/text_background.fsh";
        writeText(custom, "#version 150\n// custom\n");
        String customTerrain = "assets/mypack/shaders/core/terrain.vsh";
        String customTerrainText = "#version 330\nflat out float ChunkVisibility;\nvoid main() {}\n";
        writeText(customTerrain, customTerrainText);

        List<String> warnings = upgrade(96);

        String vertex = readText(CORE + "terrain.vsh");
        assertThat(vertex)
                .contains("layout(location = 4) out float chunkVisibility;")
                .contains("layout(location = 5) in float ChunkVisibility;")
                .contains("const float chunkFullyVisibleRange = 16.0;\n"
                        + "    float dist = length(pos);\n"
                        + "    chunkVisibility = mix(1.0, ChunkVisibility, clamp(")
                .doesNotContain("InChunkVisibility")
                .doesNotContain("flat out float ChunkVisibility");
        String fragment = readText(CORE + "terrain.fsh");
        assertThat(fragment)
                .contains("layout(location = 4) in float chunkVisibility;")
                .contains("color, chunkVisibility);")
                .doesNotContain("ChunkVisibility");
        assertThat(exists(CORE + "text_background.vsh")).isFalse();
        assertThat(exists(CORE + "text_background.fsh")).isFalse();
        assertThat(readText(custom)).isEqualTo("#version 150\n// custom\n");
        assertThat(readText(customTerrain)).isEqualTo(customTerrainText);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format96KeepsSmoothTerrainAndCustomOitSampleUntouched() throws IOException {
        writePack(95);
        String vertex = "#version 330\n"
                + "layout(location = 4) out float chunkVisibility;\n\n"
                + "void main() {\n"
                + "    vec3 pos = Position;\n"
                + "    chunkVisibility = 1.0;\n"
                + "}\n";
        String fragment = "#version 330\n"
                + "layout(location = 4) in float chunkVisibility;\n\n"
                + "void main() {\n"
                + "    fragColor = vec4(chunkVisibility);\n"
                + "}\n";
        String sample = "float sampleTransmittance(float currentAbsorbance, float averageAbsorbance, float originalDepth) {\n"
                + "    averageAbsorbance -= currentAbsorbance * (1 - originalDepth);\n"
                + "    return averageAbsorbance;\n"
                + "}\n";
        writeText(CORE + "terrain.vsh", vertex);
        writeText(CORE + "terrain.fsh", fragment);
        writeText(INCLUDE + "oit_sample.glsl", sample);

        upgrade(96);

        assertThat(readText(CORE + "terrain.vsh")).isEqualTo(vertex);
        assertThat(readText(CORE + "terrain.fsh")).isEqualTo(fragment);
        assertThat(readText(INCLUDE + "oit_sample.glsl")).isEqualTo(sample);
    }

    @Test
    void format96WarnsForFlatTerrainVertexWhileReorderingOitSampleAbsorbance() throws IOException {
        writePack(95);
        String vertex = "#version 330\n"
                + "layout(location = 5) in float InChunkVisibility;\n"
                + "flat out float ChunkVisibility;\n\n"
                + "void main() {\n"
                + "    vec3 pos = Position;\n"
                + "    ChunkVisibility = InChunkVisibility;\n"
                + "}\n";
        writeText(CORE + "terrain.vsh", vertex);
        writeText(INCLUDE + "oit_sample.glsl",
                "float sampleTransmittance(float currentAbsorbance, float averageAbsorbance, float originalDepth) {\n"
                        + "    float currentAverageAbsorbanceContribution = currentAbsorbance * (1 - originalDepth);\n"
                        + "    averageAbsorbance -= currentAverageAbsorbanceContribution;\n\n"
                        + "    float depthMeasuredInBins = originalDepth * (OIT_NUMBER_OF_DEPTH_BINS - 1);\n\n"
                        + "    float depth = depthMeasuredInBins / OIT_NUMBER_OF_DEPTH_BINS;\n\n"
                        + "    return averageAbsorbance;\n"
                        + "}\n");

        List<String> warnings = upgrade(96);

        assertThat(readText(CORE + "terrain.vsh")).isEqualTo(vertex);
        assertThat(readText(INCLUDE + "oit_sample.glsl"))
                .contains("float depth = depthMeasuredInBins / OIT_NUMBER_OF_DEPTH_BINS;\n\n"
                        + "    float currentAverageAbsorbanceContribution = currentAbsorbance * (1 - depth);\n"
                        + "    averageAbsorbance -= currentAverageAbsorbanceContribution;")
                .doesNotContain("(1 - originalDepth)");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format96AliasesExplorerMapResourcesAndCopiesTranslations() throws IOException {
        writePack(95);
        writeText(ITEMS + "ancient_city_map.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/ancient_city_map\"}}");
        writeText(MODELS + "item/ancient_city_map.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ancient_city_map\"}}");
        writePng(TEXTURES + "item/ancient_city_map.png", 2, 3);
        writeText(TEXTURES + "item/ancient_city_map.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writeText(MODELS + "item/custom_map.json", "{\"parent\":\"minecraft:item/ancient_city_map\"}");
        writeText(LANG, "{\"item.minecraft.ancient_city_map\":\"Ancient City Map\","
                + "\"item.minecraft.mineshaft_map\":\"Mineshaft Map\","
                + "\"item.minecraft.buried_mineshaft_map\":\"Existing\"}");

        upgrade(96);

        assertThat(exists(ITEMS + "buried_ancient_city_map.json")).isTrue();
        assertThat(readText(ITEMS + "buried_ancient_city_map.json"))
                .contains("minecraft:item/buried_ancient_city_map");
        assertThat(exists(MODELS + "item/buried_ancient_city_map.json")).isTrue();
        assertThat(readText(MODELS + "item/buried_ancient_city_map.json"))
                .contains("minecraft:item/buried_ancient_city_map")
                .doesNotContain("minecraft:item/ancient_city_map");
        assertThat(readPng(TEXTURES + "item/buried_ancient_city_map.png").getWidth()).isEqualTo(2);
        assertThat(readPng(TEXTURES + "item/buried_ancient_city_map.png").getHeight()).isEqualTo(3);
        assertThat(exists(TEXTURES + "item/buried_ancient_city_map.png.mcmeta")).isTrue();
        assertThat(readText(MODELS + "item/custom_map.json"))
                .contains("minecraft:item/buried_ancient_city_map");
        Map<String, Object> lang = readJson(LANG);
        assertThat(lang).containsEntry("item.minecraft.ancient_city_map", "Ancient City Map")
                .containsEntry("item.minecraft.buried_ancient_city_map", "Ancient City Map")
                .containsEntry("item.minecraft.mineshaft_map", "Mineshaft Map")
                .containsEntry("item.minecraft.buried_mineshaft_map", "Existing");
    }

    @Test
    void format96KeepsExistingExplorerMapDestinationAndWarns() throws IOException {
        writePack(95);
        writeText(MODELS + "item/ancient_city_map.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ancient_city_map\"}}");
        String adapted = "{\"parent\":\"minecraft:item/generated\",\"elements\":[]}";
        writeText(MODELS + "item/buried_ancient_city_map.json", adapted);

        List<String> warnings = upgrade(96);

        assertThat(readText(MODELS + "item/buried_ancient_city_map.json")).isEqualTo(adapted);
        assertThat(exists(MODELS + "item/ancient_city_map.json")).isTrue();
        assertThat(warnings).isNotEmpty();
    }

    private static String join(String... lines) {
        return String.join("\n", lines) + "\n";
    }
}
