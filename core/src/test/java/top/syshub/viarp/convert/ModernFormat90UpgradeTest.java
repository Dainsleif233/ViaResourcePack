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

/**
 * 格式 90.0（26.3-snapshot-2）：OIT 三阶段接管半透明绘制，clouds/world_border 改名，
 * transparency 后处理链被删除。
 */
class ModernFormat90UpgradeTest {

    private static final String SHADERS = "assets/minecraft/shaders/";
    private static final String CORE = SHADERS + "core/";

    private static final String BLOCK_FSH = "#version 330\n"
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
            + "    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, "
            + "FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);\n"
            + "}\n";

    @TempDir
    Path temp;

    @Test
    void renamesCloudsAndWorldBorderPrograms() throws IOException {
        writeModernMcmeta(89, 0);
        String fragment = "#version 330\nout vec4 fragColor;\nvoid main() {\n    fragColor = vec4(1.0);\n}\n";
        writeText(CORE + "rendertype_clouds.vsh", "#version 330\nvoid main() {}\n");
        writeText(CORE + "rendertype_clouds.fsh", fragment);
        writeText(CORE + "rendertype_world_border.vsh", "#version 330\nvoid main() {}\n");
        writeText(CORE + "rendertype_world_border.fsh", fragment);

        List<String> warnings = upgrade(90, 0);

        assertThat(temp.resolve(CORE + "rendertype_clouds.vsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_clouds.fsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_world_border.vsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_world_border.fsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "clouds.vsh")).exists();
        assertThat(temp.resolve(CORE + "clouds.fsh")).exists();
        assertThat(temp.resolve(CORE + "world_border.vsh")).exists();
        assertThat(temp.resolve(CORE + "world_border.fsh")).exists();
        assertThat(warnings).noneMatch(w -> w.contains("Format 90"));
    }

    @Test
    void keepsExistingRenamedProgram() throws IOException {
        writeModernMcmeta(89, 0);
        writeText(CORE + "rendertype_clouds.fsh", "#version 330\n// legacy\n");
        writeText(CORE + "clouds.fsh", "#version 330\n// adapted\n");

        List<String> warnings = upgrade(90, 0);

        assertThat(temp.resolve(CORE + "rendertype_clouds.fsh")).doesNotExist();
        assertThat(Files.readString(temp.resolve(CORE + "clouds.fsh"))).contains("adapted");
        assertThat(warnings).anyMatch(w -> w.contains("Format 90") && w.contains("renamed to"));
    }

    @Test
    void deletesLegacyTransparencyPostChain() throws IOException {
        writeModernMcmeta(89, 0);
        writeText("assets/minecraft/post_effect/transparency.json", "{}");
        writeText(SHADERS + "post/transparency.fsh", "#version 330\nvoid main() {}\n");

        List<String> warnings = upgrade(90, 0);

        assertThat(temp.resolve("assets/minecraft/post_effect/transparency.json")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "post/transparency.fsh")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 90") && w.contains("replaced by OIT"));
    }

    @Test
    void injectsOitIntoFoggedFragmentShader() throws IOException {
        writeModernMcmeta(89, 0);
        writeText(CORE + "block.fsh", BLOCK_FSH);

        List<String> warnings = upgrade(90, 0);

        String migrated = Files.readString(temp.resolve(CORE + "block.fsh"));
        assertThat(migrated).contains("#moj_import <minecraft:oit.glsl>");
        assertThat(migrated).contains("#ifndef OIT_ALPHA_ONLY\nout vec4 fragColor;\n#endif");
        assertThat(migrated).contains("viarpOitColor = sampleColorForAccumulation(viarpOitColor);");
        assertThat(migrated).contains("vec4 viarpOitFog = vec4(FogColor.rgb * viarpOitColor.a, FogColor.a);");
        assertThat(migrated).contains("vec4 viarpOitFog = FogColor;");
        assertThat(migrated).contains("executeAlphaOnlyPhase(gl_FragCoord.z, viarpOitColor.a);");
        assertThat(migrated).contains("fragColor = apply_fog(viarpOitColor, sphericalVertexDistance, "
                + "cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, "
                + "FogRenderDistanceEnd, viarpOitFog);");
        assertThat(warnings).noneMatch(w -> w.contains("Format 90"));
    }

    @Test
    void injectsOitIntoPlainColorShader() throws IOException {
        writeModernMcmeta(89, 0);
        writeText(CORE + "position_color.fsh", "#version 330\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "in vec4 vertexColor;\n"
                + "out vec4 fragColor;\n"
                + "void main() {\n"
                + "    vec4 color = vertexColor * ColorModulator;\n"
                + "    fragColor = color;\n"
                + "}\n");

        List<String> warnings = upgrade(90, 0);

        String migrated = Files.readString(temp.resolve(CORE + "position_color.fsh"));
        assertThat(migrated).contains("vec4 viarpOitColor = color;");
        assertThat(migrated).contains("viarpOitColor = sampleColorForAccumulation(viarpOitColor);");
        assertThat(migrated).contains("fragColor = viarpOitColor;");
        assertThat(migrated).doesNotContain("viarpOitFog");
        assertThat(warnings).noneMatch(w -> w.contains("Format 90"));
    }

    @Test
    void migratesEveryAssignmentBranch() throws IOException {
        writeModernMcmeta(89, 0);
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

        List<String> warnings = upgrade(90, 0);

        String migrated = Files.readString(temp.resolve(CORE + "text.fsh"));
        assertThat(count(migrated, "executeAlphaOnlyPhase")).isEqualTo(2);
        assertThat(migrated).contains("viarpOitFog = FogColor;");
        assertThat(warnings).noneMatch(w -> w.contains("Format 90"));
    }

    @Test
    void keepsAdaptedShader() throws IOException {
        writeModernMcmeta(89, 0);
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
        writeText(CORE + "block.fsh", adapted);

        List<String> warnings = upgrade(90, 0);

        assertThat(Files.readString(temp.resolve(CORE + "block.fsh"))).isEqualTo(adapted);
        assertThat(warnings).noneMatch(w -> w.contains("Format 90"));
    }

    @Test
    void keepsShaderThatAssignsInsideLoop() throws IOException {
        writeModernMcmeta(89, 0);
        String loop = "#version 330\n"
                + "out vec4 fragColor;\n"
                + "void main() {\n"
                + "    for (int i = 0; i < 4; i++) {\n"
                + "        fragColor = vec4(float(i));\n"
                + "    }\n"
                + "}\n";
        writeText(CORE + "block.fsh", loop);

        List<String> warnings = upgrade(90, 0);

        assertThat(Files.readString(temp.resolve(CORE + "block.fsh"))).isEqualTo(loop);
        assertThat(warnings).anyMatch(w -> w.contains("Format 90") && w.contains("could not be adapted"));
    }

    @Test
    void keepsShaderWithQualifiedFragmentOutput() throws IOException {
        writeModernMcmeta(89, 0);
        String qualified = "#version 330\n"
                + "layout(location = 0) out vec4 fragColor;\n"
                + "void main() {\n"
                + "    fragColor = vec4(1.0);\n"
                + "}\n";
        writeText(CORE + "block.fsh", qualified);

        List<String> warnings = upgrade(90, 0);

        assertThat(Files.readString(temp.resolve(CORE + "block.fsh"))).isEqualTo(qualified);
        assertThat(warnings).anyMatch(w -> w.contains("Format 90") && w.contains("could not be adapted"));
    }

    @Test
    void keepsShaderWithHelperWritingFragmentOutput() throws IOException {
        writeModernMcmeta(89, 0);
        String helper = "#version 330\n"
                + "out vec4 fragColor;\n"
                + "void tint() {\n"
                + "    fragColor = vec4(1.0);\n"
                + "}\n"
                + "void main() {\n"
                + "    tint();\n"
                + "    fragColor = vec4(0.5);\n"
                + "}\n";
        writeText(CORE + "block.fsh", helper);

        List<String> warnings = upgrade(90, 0);

        assertThat(Files.readString(temp.resolve(CORE + "block.fsh"))).isEqualTo(helper);
        assertThat(warnings).anyMatch(w -> w.contains("Format 90") && w.contains("could not be adapted"));
    }

    @Test
    void preservesCrlfLineEndings() throws IOException {
        writeModernMcmeta(89, 0);
        writeText(CORE + "block.fsh", BLOCK_FSH.replace("\n", "\r\n"));

        upgrade(90, 0);

        String migrated = Files.readString(temp.resolve(CORE + "block.fsh"));
        assertThat(migrated).contains("\r\n");
        assertThat(migrated.replace("\r\n", "")).doesNotContain("\n");
    }

    @Test
    void leavesOtherProgramsUntouched() throws IOException {
        writeModernMcmeta(89, 0);
        String shader = "#version 330\nout vec4 fragColor;\nvoid main() {\n    fragColor = vec4(1.0);\n}\n";
        writeText(CORE + "rendertype_entity_cutout_no_cull.fsh", shader);

        upgrade(90, 0);

        assertThat(Files.readString(temp.resolve(CORE + "rendertype_entity_cutout_no_cull.fsh"))).isEqualTo(shader);
    }

    @Test
    void leavesCustomNamespaceUntouched() throws IOException {
        writeModernMcmeta(89, 0);
        String custom = "assets/mypack/shaders/core/block.fsh";
        writeText(custom, BLOCK_FSH);

        upgrade(90, 0);

        assertThat(Files.readString(temp.resolve(custom))).isEqualTo(BLOCK_FSH);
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

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
