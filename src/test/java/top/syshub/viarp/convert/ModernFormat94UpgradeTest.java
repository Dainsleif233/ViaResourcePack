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

class ModernFormat94UpgradeTest {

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
    private static final String TERRAIN_VSH_OLD = join(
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
    private static final String TERRAIN_FSH_OLD = join(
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

    @TempDir
    Path temp;

    @Test
    void reordersUniformBlockMembers() throws IOException {
        writeModernMcmeta(93);
        writeText("assets/minecraft/shaders/include/dynamictransforms.glsl", DYNAMIC_TRANSFORMS_OLD);
        writeText("assets/minecraft/shaders/include/globals.glsl", GLOBALS_OLD);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/shaders/include/dynamictransforms.glsl")).isEqualTo(join(
                "layout(std140) uniform DynamicTransforms {",
                "    mat4 ModelViewMat;",
                "    mat4 TextureMat;",
                "    vec4 ColorModulator;",
                "    vec3 ModelOffset;",
                "};"));
        assertThat(readText("assets/minecraft/shaders/include/globals.glsl")).isEqualTo(join(
                "layout(std140) uniform Globals {",
                "    ivec3 CameraBlockPos;",
                "    float GlintAlpha;",
                "    vec3 CameraOffset;",
                "    float GameTime;",
                "    vec2 ScreenSize;",
                "    int MenuBlurRadius;",
                "    int UseRgss;",
                "};"));
        assertThat(warnings).noneMatch(w -> w.contains("DynamicTransforms") || w.contains("Globals"));
    }

    @Test
    void reordersInlineUniformBlockAndKeepsLineEndings() throws IOException {
        writeModernMcmeta(93);
        String source = "// This is a copy of dynamicimports.glsl and projection.glsl\r\n"
                + DYNAMIC_TRANSFORMS_OLD.replace("\n", "\r\n")
                + "layout(std140) uniform Projection {\r\n    mat4 ProjMat;\r\n};\r\n";
        writeText("assets/minecraft/shaders/core/gui.vsh", source);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/shaders/core/gui.vsh"))
                .contains("    mat4 ModelViewMat;\r\n    mat4 TextureMat;\r\n    vec4 ColorModulator;")
                .contains("uniform Projection {\r\n    mat4 ProjMat;");
        assertThat(warnings).noneMatch(w -> w.contains("gui.vsh"));
    }

    @Test
    void keepsUnknownUniformBlockAndWarns() throws IOException {
        writeModernMcmeta(93);
        String custom = join(
                "layout(std140) uniform DynamicTransforms {",
                "    mat4 ModelViewMat;",
                "    vec3 Custom;",
                "};");
        writeText("assets/minecraft/shaders/include/dynamictransforms.glsl", custom);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/shaders/include/dynamictransforms.glsl")).isEqualTo(custom);
        assertThat(warnings).anyMatch(w -> w.contains("DynamicTransforms") && w.contains("dynamictransforms.glsl"));
    }

    @Test
    void movesChunkSectionMembersIntoTheirNewBlock() throws IOException {
        writeModernMcmeta(93);
        writeText("assets/minecraft/shaders/include/chunksection.glsl", CHUNK_SECTION_OLD);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/shaders/include/chunksection.glsl")).isEqualTo(join(
                "layout(std140) uniform ChunkSection {",
                "    ivec3 ChunkPosition;",
                "    float ChunkVisibility;",
                "};"));
        assertThat(warnings).noneMatch(w -> w.contains("ChunkSection"));
    }

    @Test
    void guardsTerrainIncludesAndAddsMultiDrawAttributes() throws IOException {
        writeModernMcmeta(93);
        writeText("assets/minecraft/shaders/core/terrain.vsh", TERRAIN_VSH_OLD);
        writeText("assets/minecraft/shaders/core/terrain.fsh", TERRAIN_FSH_OLD);

        List<String> warnings = upgrade(94);

        String vertex = readText("assets/minecraft/shaders/core/terrain.vsh");
        assertThat(vertex)
                .contains("#include <minecraft:terrainglobals.glsl>")
                .contains("#ifndef MULTIDRAW_TERRAIN\n    #include <minecraft:chunksection.glsl>\n#endif")
                .contains("#ifdef MULTIDRAW_TERRAIN\nlayout(location = 4) in ivec3 ChunkPosition;\n"
                        + "layout(location = 5) in float InChunkVisibility;\n#endif")
                .contains("#ifdef MULTIDRAW_TERRAIN\nlayout(location = 4) flat out float ChunkVisibility;\n#endif")
                .contains("    #ifdef MULTIDRAW_TERRAIN\n    ChunkVisibility = InChunkVisibility;\n    #endif\n}");
        String fragment = readText("assets/minecraft/shaders/core/terrain.fsh");
        assertThat(fragment)
                .contains("#include <minecraft:terrainglobals.glsl>")
                .contains("#ifndef MULTIDRAW_TERRAIN\n    #include <minecraft:chunksection.glsl>\n#endif")
                .contains("#ifdef MULTIDRAW_TERRAIN\nlayout(location = 4) flat in float ChunkVisibility;\n#endif");
        assertThat(warnings).noneMatch(w -> w.contains("terrain."));
    }

    @Test
    void keepsTerrainVariantItCannotRecognize() throws IOException {
        writeModernMcmeta(93);
        String custom = join(
                "#version 330",
                "#include <minecraft:chunksection.glsl>",
                "in vec3 Position;",
                "void main() {",
                "    gl_Position = ModelViewMat * vec4(Position, 1.0);",
                "}");
        writeText("assets/minecraft/shaders/core/terrain.vsh", custom);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/shaders/core/terrain.vsh")).isEqualTo(custom);
        assertThat(warnings).anyMatch(w -> w.contains("terrain.vsh"));
    }

    @Test
    void addsExplicitDepthGuardToOitIncludes() throws IOException {
        writeModernMcmeta(93);
        writeText("assets/minecraft/shaders/include/oit_add_transmittance.glsl", join(
                "void addTransmittance(float alpha) {",
                "    float transmittance = 1.0 - alpha;",
                "    coeff[0][0] = transmittance;",
                "}"));
        writeText("assets/minecraft/shaders/include/oit_sample.glsl", join(
                "#ifdef OIT_ACCUMULATE",
                "vec4 sampleColorForAccumulation(vec4 color) {",
                "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), 0.5, 0.1);",
                "    return vec4(color.rgb * color.a, color.a) * sampledTransmittance;",
                "}",
                "#endif"));

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/shaders/include/oit_add_transmittance.glsl"))
                .contains("    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
                        + "    gl_FragDepth = gl_FragCoord.z;\n    #endif\n}");
        assertThat(readText("assets/minecraft/shaders/include/oit_sample.glsl"))
                .contains("    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
                        + "    gl_FragDepth = gl_FragCoord.z;\n    #endif\n"
                        + "    float sampledTransmittance =");
        assertThat(warnings).noneMatch(w -> w.contains("oit_"));
    }

    @Test
    void leavesAlreadyAdaptedOitIncludesAlone() throws IOException {
        writeModernMcmeta(93);
        String add = join(
                "void addTransmittance(float alpha) {",
                "    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE",
                "    gl_FragDepth = gl_FragCoord.z;",
                "    #endif",
                "}");
        String sample = join(
                "vec4 sampleColorForAccumulation(vec4 color) {",
                "    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE",
                "    gl_FragDepth = gl_FragCoord.z;",
                "    #endif",
                "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), 0.5, 0.1);",
                "    return vec4(color.rgb * color.a, color.a) * sampledTransmittance;",
                "}");
        writeText("assets/minecraft/shaders/include/oit_add_transmittance.glsl", add);
        writeText("assets/minecraft/shaders/include/oit_sample.glsl", sample);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/shaders/include/oit_add_transmittance.glsl")).isEqualTo(add);
        assertThat(readText("assets/minecraft/shaders/include/oit_sample.glsl")).isEqualTo(sample);
        assertThat(warnings).noneMatch(w -> w.contains("oit_"));
    }

    @Test
    void ignoresShadersOutsideTheMinecraftNamespace() throws IOException {
        writeModernMcmeta(93);
        writeText("assets/mypack/shaders/include/dynamictransforms.glsl", DYNAMIC_TRANSFORMS_OLD);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/mypack/shaders/include/dynamictransforms.glsl"))
                .isEqualTo(DYNAMIC_TRANSFORMS_OLD);
        assertThat(warnings).noneMatch(w -> w.contains("DynamicTransforms"));
    }

    @Test
    void convertsLegacyEquipmentTrimPaletteReplacements() throws IOException {
        writeModernMcmeta(93);
        writeText("assets/minecraft/equipment/pig.json", "{\"layers\":{},\"trim_palette_replacements\":{"
                + "\"minecraft:trim/iron\":\"minecraft:trim/iron_darker\"}}");

        List<String> warnings = upgrade(94);

        Map<String, Object> root = Json.parseObject(readText("assets/minecraft/equipment/pig.json"));
        assertThat(root).doesNotContainKey("trim_palette_replacements");
        List<Object> overrides = JsonAccess.array(root, "trim_overrides");
        assertThat(overrides).hasSize(1);
        Map<String, Object> override = JsonAccess.object(overrides.get(0));
        assertThat(JsonAccess.object(override, "when")).containsEntry("material", "minecraft:iron");
        assertThat(override).containsEntry("palette", "minecraft:trim/iron_darker");
        assertThat(warnings).noneMatch(w -> w.contains("equipment/pig.json"));
    }

    @Test
    void keepsEquipmentTrimOverridesItCannotConvert() throws IOException {
        writeModernMcmeta(93);
        String unknown = "{\"trim_palette_replacements\":{\"minecraft:trim/custom\":\"minecraft:trim/iron\"}}";
        writeText("assets/minecraft/equipment/pig.json", unknown);
        String conflict = "{\"trim_palette_replacements\":{\"minecraft:trim/iron\":\"minecraft:trim/iron_darker\"},"
                + "\"trim_overrides\":[]}";
        writeText("assets/minecraft/equipment/horse.json", conflict);

        List<String> warnings = upgrade(94);

        assertThat(readText("assets/minecraft/equipment/pig.json")).isEqualTo(unknown);
        assertThat(readText("assets/minecraft/equipment/horse.json")).isEqualTo(conflict);
        assertThat(warnings).anyMatch(w -> w.contains("equipment/pig.json"));
        assertThat(warnings).anyMatch(w -> w.contains("equipment/horse.json"));
    }

    private static String join(String... lines) {
        return String.join("\n", lines) + "\n";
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
