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

class ModernFormat96UpgradeTest {

    private static final String CORE = "assets/minecraft/shaders/core/";

    @TempDir
    Path temp;

    @Test
    void rewritesTerrainChunkVisibilityIntoDistanceFade() throws IOException {
        writeModernMcmeta(95);
        writeText(CORE + "terrain.vsh",
                "#version 330\n\n"
                        + "layout(location = 0) in vec3 Position;\n"
                        + "#ifdef MULTIDRAW_TERRAIN\n"
                        + "layout(location = 4) in ivec3 ChunkPosition;\n"
                        + "layout(location = 5) in float InChunkVisibility;\n"
                        + "#endif\n\n"
                        + "layout(location = 0) out float sphericalVertexDistance;\n"
                        + "#ifdef MULTIDRAW_TERRAIN\n"
                        + "layout(location = 4) flat out float ChunkVisibility;\n"
                        + "#endif\n\n"
                        + "void main() {\n"
                        + "    vec3 pos = Position;\n"
                        + "    #ifdef MULTIDRAW_TERRAIN\n"
                        + "    ChunkVisibility = InChunkVisibility;\n"
                        + "    #endif\n"
                        + "}\n");
        writeText(CORE + "terrain.fsh",
                "#version 330\n\n"
                        + "layout(location = 0) in float sphericalVertexDistance;\n"
                        + "#ifdef MULTIDRAW_TERRAIN\n"
                        + "layout(location = 4) flat in float ChunkVisibility;\n"
                        + "#endif\n\n"
                        + "layout(location = 0) out vec4 fragColor;\n\n"
                        + "void main() {\n"
                        + "    vec4 color = vec4(1.0);\n"
                        + "    color = mix(FogColor * vec4(1, 1, 1, color.a), color, ChunkVisibility);\n"
                        + "    fragColor = color;\n"
                        + "}\n");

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
        assertThat(warnings).noneMatch(w -> w.contains("terrain."));
    }

    @Test
    void keepsTerrainStagesAlreadyUsingTheSmoothVarying() throws IOException {
        writeModernMcmeta(95);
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
        writeText(CORE + "terrain.vsh", vertex);
        writeText(CORE + "terrain.fsh", fragment);

        List<String> warnings = upgrade(96);

        assertThat(readText(CORE + "terrain.vsh")).isEqualTo(vertex);
        assertThat(readText(CORE + "terrain.fsh")).isEqualTo(fragment);
        assertThat(warnings).noneMatch(w -> w.contains("terrain."));
    }

    @Test
    void warnsWhenTerrainVertexStillDeclaresTheFlatVarying() throws IOException {
        writeModernMcmeta(95);
        String vertex = "#version 330\n"
                + "layout(location = 5) in float InChunkVisibility;\n"
                + "flat out float ChunkVisibility;\n\n"
                + "void main() {\n"
                + "    vec3 pos = Position;\n"
                + "    ChunkVisibility = InChunkVisibility;\n"
                + "}\n";
        writeText(CORE + "terrain.vsh", vertex);

        List<String> warnings = upgrade(96);

        assertThat(warnings).anyMatch(w -> w.contains("terrain.vsh"));
        assertThat(readText(CORE + "terrain.vsh")).isEqualTo(vertex);
    }

    @Test
    void reordersAverageAbsorbanceInOitSample() throws IOException {
        writeModernMcmeta(95);
        writeText("assets/minecraft/shaders/include/oit_sample.glsl",
                "float sampleTransmittance(float currentAbsorbance, float averageAbsorbance, float originalDepth) {\n"
                        + "    float currentAverageAbsorbanceContribution = currentAbsorbance * (1 - originalDepth);\n"
                        + "    averageAbsorbance -= currentAverageAbsorbanceContribution;\n\n"
                        + "    float depthMeasuredInBins = originalDepth * (OIT_NUMBER_OF_DEPTH_BINS - 1);\n\n"
                        + "    float depth = depthMeasuredInBins / OIT_NUMBER_OF_DEPTH_BINS;\n\n"
                        + "    return averageAbsorbance;\n"
                        + "}\n");

        List<String> warnings = upgrade(96);

        assertThat(readText("assets/minecraft/shaders/include/oit_sample.glsl"))
                .contains("float depth = depthMeasuredInBins / OIT_NUMBER_OF_DEPTH_BINS;\n\n"
                        + "    float currentAverageAbsorbanceContribution = currentAbsorbance * (1 - depth);\n"
                        + "    averageAbsorbance -= currentAverageAbsorbanceContribution;")
                .doesNotContain("(1 - originalDepth)");
        assertThat(warnings).noneMatch(w -> w.contains("oit_sample"));
    }

    @Test
    void keepsCustomOitSampleUntouched() throws IOException {
        writeModernMcmeta(95);
        String sample = "float sampleTransmittance(float currentAbsorbance, float averageAbsorbance, float originalDepth) {\n"
                + "    averageAbsorbance -= currentAbsorbance * (1 - originalDepth);\n"
                + "    return averageAbsorbance;\n"
                + "}\n";
        writeText("assets/minecraft/shaders/include/oit_sample.glsl", sample);

        List<String> warnings = upgrade(96);

        assertThat(readText("assets/minecraft/shaders/include/oit_sample.glsl")).isEqualTo(sample);
        assertThat(warnings).noneMatch(w -> w.contains("oit_sample"));
    }

    @Test
    void leavesOtherNamespacesAlone() throws IOException {
        writeModernMcmeta(95);
        String vertex = "#version 330\n"
                + "#ifdef MULTIDRAW_TERRAIN\n"
                + "layout(location = 4) flat out float ChunkVisibility;\n"
                + "#endif\n"
                + "void main() {\n"
                + "    vec3 pos = Position;\n"
                + "}\n";
        writeText("assets/mypack/shaders/core/terrain.vsh", vertex);

        upgrade(96);

        assertThat(readText("assets/mypack/shaders/core/terrain.vsh")).isEqualTo(vertex);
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
