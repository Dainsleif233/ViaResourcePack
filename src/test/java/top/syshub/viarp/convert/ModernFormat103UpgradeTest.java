package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.convert.modern.ModernPackUpgrades;
import top.syshub.viarp.pack.PackFormat;

class ModernFormat103UpgradeTest {

    private static final String SHADERS = "assets/minecraft/shaders/";
    private static final String TERRAIN_VERTEX = SHADERS + "core/terrain.vsh";
    private static final String CHUNK_SECTION = SHADERS + "include/chunksection.glsl";
    private static final String SAMPLE_LIGHTMAP = SHADERS + "include/sample_lightmap.glsl";
    private static final String OIT_SAMPLE = SHADERS + "include/oit_sample.glsl";
    private static final String OIT_COMPOSITE = SHADERS + "core/oit_composite.fsh";
    private static final String WATER_MASK = SHADERS + "core/rendertype_water_mask.fsh";
    private static final String BLIT_DEPTH = SHADERS + "core/blit_depth.fsh";

    private static final String OLD_CHUNK_SECTION = "#ifndef MINECRAFT_CHUNKSECTION_GLSL\n"
            + "#define MINECRAFT_CHUNKSECTION_GLSL\n"
            + "\n"
            + "layout(std140) uniform ChunkSection {\n"
            + "    ivec3 ChunkPosition;\n"
            + "    float ChunkVisibility;\n"
            + "};\n"
            + "\n"
            + "#endif\n";

    private static final String OLD_SAMPLE_LIGHTMAP = "#ifndef MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n"
            + "#define MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n"
            + "\n"
            + "vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
            + "    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));\n"
            + "}\n"
            + "\n"
            + "#endif\n";

    private static final String OLD_WATER_MASK = "#version 330\n"
            + "#extension GL_ARB_separate_shader_objects : require\n"
            + "\n"
            + "#include <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "layout(location = 0) out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    fragColor = ColorModulator;\n"
            + "}\n";

    @TempDir
    Path temp;

    @Test
    void injectsVertexDecodingIntoAnEditedTerrainVertexStage() throws IOException {
        writeText(TERRAIN_VERTEX, "#version 330\n"
                + "layout(location = 0) in vec3 Position;\n"
                + "layout(location = 2) in vec2 UV0;\n"
                + "\n"
                + "void main() {\n"
                + "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n"
                + "    texCoord0 = UV0;\n"
                + "}\n");

        List<String> warnings = apply(103);

        String migrated = readText(TERRAIN_VERTEX);
        assertThat(migrated).contains("uniform usamplerBuffer TerrainVertexBuffer;")
                .contains("struct VertexData {")
                .contains("VertexData vertexData;")
                .contains("vertexData = decodeVertex(TerrainVertexBuffer, BufferStartOffsets, gl_VertexIndex);")
                .contains("vec4(vertexData.position, 1.0)")
                .contains("texCoord0 = vertexData.UV0;")
                .doesNotContain("in vec3 Position")
                .doesNotContain("in vec2 UV0");
        assertThat(warnings).isEmpty();
    }

    @Test
    void renumbersMultiDrawAttributesAndAddsBufferStartOffsets() throws IOException {
        writeText(TERRAIN_VERTEX, "#version 330\n"
                + "#ifdef MULTIDRAW_TERRAIN\n"
                + "layout(location = 4) in ivec3 ChunkPosition;\n"
                + "layout(location = 5) in float ChunkVisibility;\n"
                + "#endif\n"
                + "layout(location = 0) in vec3 Position;\n"
                + "\n"
                + "void main() {\n"
                + "    gl_Position = vec4(Position + vec3(ChunkPosition), ChunkVisibility);\n"
                + "}\n");

        apply(103);

        String migrated = readText(TERRAIN_VERTEX);
        assertThat(migrated).contains("layout(location = 0) in ivec3 ChunkPosition;")
                .contains("layout(location = 1) in float ChunkVisibility;")
                .contains("layout(location = 2) in ivec2 BufferStartOffsets;")
                .contains("vertexData.position + vec3(ChunkPosition)");
    }

    @Test
    void deletesTerrainVertexStageThatDeclaresUnknownAttributes() throws IOException {
        writeText(TERRAIN_VERTEX, "#version 330\n"
                + "layout(location = 0) in vec3 Position;\n"
                + "layout(location = 4) in vec3 CustomAttribute;\n"
                + "\n"
                + "void main() {\n"
                + "    gl_Position = vec4(Position + CustomAttribute, 1.0);\n"
                + "}\n");

        List<String> warnings = apply(103);

        assertThat(exists(TERRAIN_VERTEX)).isFalse();
        assertThat(warnings).anyMatch(w -> w.startsWith("Format 103") && w.contains("terrain.vsh"));
    }

    @Test
    void addsBufferStartOffsetsToTheChunkSectionInclude() throws IOException {
        writeText(CHUNK_SECTION, OLD_CHUNK_SECTION);

        List<String> warnings = apply(103);

        assertThat(readText(CHUNK_SECTION)).contains("float ChunkVisibility;\n    ivec2 BufferStartOffsets;\n};");
        assertThat(warnings).isEmpty();
    }

    @Test
    void deletesChunkSectionIncludeWhoseFieldOrderDiffers() throws IOException {
        writeText(CHUNK_SECTION, "#ifndef MINECRAFT_CHUNKSECTION_GLSL\n"
                + "#define MINECRAFT_CHUNKSECTION_GLSL\n"
                + "\n"
                + "layout(std140) uniform ChunkSection {\n"
                + "    float ChunkVisibility;\n"
                + "    ivec3 ChunkPosition;\n"
                + "};\n"
                + "\n"
                + "#endif\n");

        List<String> warnings = apply(103);

        assertThat(exists(CHUNK_SECTION)).isFalse();
        assertThat(warnings).anyMatch(w -> w.startsWith("Format 103") && w.contains("chunksection.glsl"));
    }

    @Test
    void addsTheVec2SampleLightmapOverload() throws IOException {
        writeText(SAMPLE_LIGHTMAP, OLD_SAMPLE_LIGHTMAP);

        List<String> warnings = apply(103);

        String migrated = readText(SAMPLE_LIGHTMAP);
        assertThat(migrated).contains("vec4 sample_lightmap(sampler2D lightMap, vec2 uv)")
                .contains("clamp(uv + 0.5 / 16.0");
        assertThat(migrated).contains("return sample_lightmap(lightMap, (uv / 255.0));");
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsCustomIvec2LightmapAndWarnsAboutTheNormalisationChange() throws IOException {
        String custom = "#ifndef MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n"
                + "#define MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n"
                + "\n"
                + "vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
                + "    return texture(lightMap, vec2(uv) / 300.0);\n"
                + "}\n"
                + "\n"
                + "#endif\n";
        writeText(SAMPLE_LIGHTMAP, custom);

        List<String> warnings = apply(103);

        String migrated = readText(SAMPLE_LIGHTMAP);
        assertThat(migrated).contains("vec2(uv) / 300.0")
                .contains("vec4 sample_lightmap(sampler2D lightMap, vec2 uv)");
        assertThat(warnings).anyMatch(w -> w.startsWith("Format 103") && w.contains("/255"));
    }

    @Test
    void migratesTheWholeOitClosureToSubpassInputs() throws IOException {
        writeText(OIT_SAMPLE, "uniform sampler2D DepthBoundsSampler;\n"
                + "uniform sampler2D Bins0;\n"
                + "\n"
                + "float sampleTransmittance(ivec2 pos, float depth, float currentTransmittance) {\n"
                + "    return texelFetch(Bins0, pos, 0).x + depth + currentTransmittance;\n"
                + "}\n"
                + "\n"
                + "vec4 sampleColorForAccumulation(vec4 color, float deviceDepth) {\n"
                + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(deviceDepth), 1.0);\n"
                + "    vec4 bins = texelFetch(Bins0, ivec2(gl_FragCoord.xy), 0);\n"
                + "    return color * sampledTransmittance * bins;\n"
                + "}\n");

        List<String> warnings = apply(103);

        String migrated = readText(OIT_SAMPLE);
        assertThat(migrated)
                .contains("layout (input_attachment_index = 0) uniform subpassInput DepthBoundsSampler;")
                .contains("layout (input_attachment_index = 2) uniform subpassInput Bins0;")
                .contains("float sampleTransmittance(float depth, float currentTransmittance)")
                .contains("sampleTransmittance(normalizeDepth(deviceDepth), 1.0)")
                .doesNotContain("texelFetch")
                .doesNotContain("sampler2D");
        assertThat(warnings).isEmpty();
    }

    @Test
    void renamesCompositeAccumulateSamplerToInputAttachment() throws IOException {
        writeText(OIT_COMPOSITE, "uniform sampler2D Sampler0;\n"
                + "\n"
                + "void main() {\n"
                + "    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);\n"
                + "    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);\n"
                + "    fragColor = accumulatedColor;\n"
                + "}\n");

        apply(103);

        assertThat(readText(OIT_COMPOSITE))
                .contains("layout (input_attachment_index = 1) uniform subpassInput AccumulateSampler;")
                .contains("subpassLoad(AccumulateSampler)")
                .doesNotContain("Sampler0");
    }

    @Test
    void deletesOitIncludeThatReadsAnotherPixel() throws IOException {
        writeText(OIT_SAMPLE, "uniform sampler2D Bins0;\n"
                + "\n"
                + "void main() {\n"
                + "    fragColor = texelFetch(Bins0, ivec2(5, 5), 0);\n"
                + "}\n");

        List<String> warnings = apply(103);

        assertThat(exists(OIT_SAMPLE)).isFalse();
        assertThat(warnings).anyMatch(w -> w.startsWith("Format 103") && w.contains("oit_sample.glsl"));
    }

    @Test
    void deletesLegacyWaterMaskFragmentStage() throws IOException {
        writeText(WATER_MASK, OLD_WATER_MASK);

        List<String> warnings = apply(103);

        assertThat(exists(WATER_MASK)).isFalse();
        assertThat(warnings).noneMatch(w -> w.contains("rendertype_water_mask"));
    }

    @Test
    void deletesEditedWaterMaskWithAWarning() throws IOException {
        writeText(WATER_MASK, "#version 330\n"
                + "layout(location = 0) out vec4 fragColor;\n"
                + "void main() {\n"
                + "    fragColor = vec4(0.5);\n"
                + "}\n");

        List<String> warnings = apply(103);

        assertThat(exists(WATER_MASK)).isFalse();
        assertThat(warnings).anyMatch(w -> w.startsWith("Format 103") && w.contains("rendertype_water_mask"));
    }

    @Test
    void deletesBlitDepthOverride() throws IOException {
        writeText(BLIT_DEPTH, "#version 330\n"
                + "uniform sampler2D InSampler;\n"
                + "void main() {\n"
                + "    gl_FragDepth = texture(InSampler, texCoord).r;\n"
                + "}\n");

        List<String> warnings = apply(103);

        assertThat(exists(BLIT_DEPTH)).isFalse();
        assertThat(warnings).anyMatch(w -> w.startsWith("Format 103") && w.contains("blit_depth.fsh"));
    }

    @Test
    void leavesProgramDirectoryBlendAlone() throws IOException {
        String program = "{\"blend\":{\"func\":\"add\"},\"vertex\":\"minecraft:post/foo\"}";
        writeText(SHADERS + "program/foo.json", program);

        List<String> warnings = apply(103);

        assertThat(readText(SHADERS + "program/foo.json")).isEqualTo(program);
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        String terrain = "#version 330\n"
                + "layout(location = 0) in vec3 Position;\n"
                + "void main() {\n"
                + "    gl_Position = vec4(Position, 1.0);\n"
                + "}\n";
        String oit = "uniform sampler2D Bins0;\n"
                + "void main() {\n"
                + "    fragColor = texelFetch(Bins0, ivec2(gl_FragCoord.xy), 0);\n"
                + "}\n";
        writeText("assets/mypack/shaders/core/terrain.vsh", terrain);
        writeText("assets/mypack/shaders/include/oit_sample.glsl", oit);

        List<String> warnings = apply(103);

        assertThat(readText("assets/mypack/shaders/core/terrain.vsh")).isEqualTo(terrain);
        assertThat(readText("assets/mypack/shaders/include/oit_sample.glsl")).isEqualTo(oit);
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesPackWithoutShaderOverridesQuiet() throws IOException {
        writeText("assets/minecraft/lang/en_us.json", "{}");

        List<String> warnings = apply(103);

        assertThat(warnings).isEmpty();
    }

    @Test
    void onlyAppliesAtThe103Node() throws IOException {
        writeText(CHUNK_SECTION, OLD_CHUNK_SECTION);

        apply(102);

        assertThat(readText(CHUNK_SECTION)).isEqualTo(OLD_CHUNK_SECTION);
    }

    private List<String> apply(int major) throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        ModernPackUpgrades.apply(PackFormat.of(major, 0), workspace);
        return workspace.warnings();
    }

    private boolean exists(String relative) {
        return Files.exists(temp.resolve(relative));
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }
}
