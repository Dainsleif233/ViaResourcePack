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

class IntermediateFormat61UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String CORE = MC + "shaders/core/";
    private static final String ENTITY = CORE + "entity.vsh";
    private static final String CLOUDS = CORE + "rendertype_clouds.vsh";
    private static final String CRUMBLING = CORE + "rendertype_crumbling";

    @TempDir
    Path temp;

    @Test
    void guardsTheEntityLightmapFetch() throws IOException {
        writeMcmeta(60);
        writeText(ENTITY, shader(
                "#version 150",
                "",
                "uniform sampler2D Sampler2;",
                "",
                "out vec4 lightMapColor;",
                "",
                "void main() {",
                "    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);",
                "}"));

        List<String> warnings = upgrade(61);

        assertThat(read(ENTITY)).contains("    #ifndef EMISSIVE\n    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);\n    #endif");
        assertThat(warnings).anyMatch(w -> w.contains("entity.vsh"));
    }

    @Test
    void keepsAnAlreadyGuardedEntityShader() throws IOException {
        writeMcmeta(60);
        String guarded = shader(
                "#version 150",
                "",
                "uniform sampler2D Sampler2;",
                "",
                "out vec4 lightMapColor;",
                "",
                "void main() {",
                "    #ifndef EMISSIVE",
                "    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);",
                "    #endif",
                "}");
        writeText(ENTITY, guarded);

        List<String> warnings = upgrade(61);

        assertThat(read(ENTITY)).isEqualTo(guarded);
        assertThat(warnings).noneMatch(w -> w.contains("entity.vsh"));
    }

    @Test
    void warnsOnAnEntityShaderThatUsesTheLightmapElsewhere() throws IOException {
        writeMcmeta(60);
        writeText(ENTITY, shader(
                "#version 150",
                "",
                "uniform sampler2D Sampler2;",
                "",
                "out vec4 lightMapColor;",
                "",
                "void main() {",
                "    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);",
                "    lightMapColor.rgb = vec3(1.0);",
                "}"));

        List<String> warnings = upgrade(61);

        assertThat(read(ENTITY)).doesNotContain("#ifndef EMISSIVE");
        assertThat(warnings).anyMatch(w -> w.contains("entity.vsh"));
    }

    @Test
    void expandsTheCloudVertexTable() throws IOException {
        writeMcmeta(60);
        writeText(CLOUDS, clouds());

        List<String> warnings = upgrade(61);

        String migrated = read(CLOUDS);
        assertThat(count(migrated, "vec3(")).isEqualTo(36);
        assertThat(migrated).doesNotContain("gl_InstanceID");
        assertThat(migrated).contains("    vec3(0, 0, 0),\n    vec3(0, 1, 0),\n    vec3(0, 2, 0),\n    vec3(0, 2, 0),\n    vec3(0, 3, 0),\n    vec3(0, 0, 0),");
        assertThat(migrated).contains("vec3(5, 0, 0)\n);");
        assertThat(migrated).contains("int quadVertex = gl_VertexID % 6;\n    int index = (gl_VertexID / 6) * 3;");
        assertThat(migrated).contains("vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)]");
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_clouds.vsh"));
    }

    @Test
    void warnsOnAPartialCloudShader() throws IOException {
        writeMcmeta(60);
        String legacy = clouds().replace("? 3 - gl_VertexID : gl_VertexID)]", "? 3 - gl_VertexID : 0)]");
        writeText(CLOUDS, legacy);

        List<String> warnings = upgrade(61);

        assertThat(read(CLOUDS)).isEqualTo(legacy);
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_clouds.vsh"));
    }

    @Test
    void addsFogToTheCrumblingStages() throws IOException {
        writeMcmeta(60);
        writeText(CRUMBLING + ".vsh", crumblingVertex());
        writeText(CRUMBLING + ".fsh", crumblingFragment());

        List<String> warnings = upgrade(61);

        String vertex = read(CRUMBLING + ".vsh");
        assertThat(vertex).contains("#moj_import <minecraft:fog.glsl>\n#moj_import <minecraft:dynamictransforms.glsl>");
        assertThat(vertex).contains("out float sphericalVertexDistance;\nout float cylindricalVertexDistance;\nout vec4 vertexColor;");
        assertThat(vertex).contains("    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n\n    sphericalVertexDistance = fog_spherical_distance(Position);\n    cylindricalVertexDistance = fog_cylindrical_distance(Position);\n    vertexColor = Color;");
        String fragment = read(CRUMBLING + ".fsh");
        assertThat(fragment).contains("in float sphericalVertexDistance;\nin float cylindricalVertexDistance;\nin vec4 vertexColor;");
        assertThat(fragment).doesNotContain("fragColor = color * ColorModulator;");
        assertThat(fragment).contains("    color = color * ColorModulator;\n    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);");
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_crumbling.vsh"));
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_crumbling.fsh"));
    }

    @Test
    void keepsFogStagesWhenThePackFogIncludeIsLegacy() throws IOException {
        writeMcmeta(60);
        writeText(CRUMBLING + ".fsh", crumblingFragment());
        writeText(MC + "shaders/include/fog.glsl", "float linear_fog(float f) {\n    return f;\n}\n");
        String legacy = read(CRUMBLING + ".fsh");

        List<String> warnings = upgrade(61);

        assertThat(read(CRUMBLING + ".fsh")).isEqualTo(legacy);
        assertThat(warnings).anyMatch(w -> w.contains("fog.glsl"));
    }

    private static String clouds() {
        StringBuilder builder = new StringBuilder();
        builder.append("#version 150\n\nconst vec3[] vertices = vec3[](\n");
        for (int face = 0; face < 6; face++) {
            for (int vertex = 0; vertex < 4; vertex++) {
                builder.append("    vec3(").append(face).append(", ").append(vertex).append(", 0),\n");
            }
        }
        builder.append(");\n\nvoid main() {\n");
        builder.append("    int index = gl_InstanceID * 3;\n");
        builder.append("    vec3 faceVertex = vertices[(direction * 4) + (isInsideFace ? 3 - gl_VertexID : gl_VertexID)];\n");
        builder.append("}\n");
        return builder.toString();
    }

    private static String crumblingVertex() {
        return shader(
                "#version 150",
                "",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "#moj_import <minecraft:projection.glsl>",
                "",
                "in vec3 Position;",
                "in vec4 Color;",
                "",
                "out vec4 vertexColor;",
                "",
                "void main() {",
                "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
                "",
                "    vertexColor = Color;",
                "}");
    }

    private static String crumblingFragment() {
        return shader(
                "#version 150",
                "",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "",
                "uniform sampler2D Sampler0;",
                "",
                "in vec4 vertexColor;",
                "",
                "out vec4 fragColor;",
                "",
                "void main() {",
                "    vec4 color = texture(Sampler0, texCoord0) * vertexColor;",
                "    fragColor = color * ColorModulator;",
                "}");
    }

    private static String shader(String... lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines[i]);
        }
        return builder.toString();
    }

    private static int count(String text, String needle) {
        int total = 0;
        int from = 0;
        while ((from = text.indexOf(needle, from)) >= 0) {
            total++;
            from += needle.length();
        }
        return total;
    }

    private String read(String relative) throws IOException {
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
