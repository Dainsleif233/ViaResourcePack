package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

/**
 * 格式 85.0（26.2-snapshot-1）的着色器接口变化：六个文本变体被 core/text 与
 * core/text_background 接管、item 的顶点/片元跨阶段接口拆开、反向深度让
 * transparency 的排序比较翻转。
 */
class ModernFormat85UpgradeTest {

    private static final String SHADERS = "assets/minecraft/shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String ITEM_VSH = CORE + "item.vsh";
    private static final String ITEM_FSH = CORE + "item.fsh";
    private static final String TRANSPARENCY_FSH = SHADERS + "post/transparency.fsh";
    private static final List<String> OLD_TEXT_PROGRAMS = Arrays.asList(
            "rendertype_text", "rendertype_text_intensity", "rendertype_text_see_through",
            "rendertype_text_intensity_see_through", "rendertype_text_background",
            "rendertype_text_background_see_through");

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

    @TempDir
    Path temp;

    @Test
    void deletesLegacyTextVariantsInVanillaNamespace() throws IOException {
        writeModernMcmeta(84, 0);
        for (String program : OLD_TEXT_PROGRAMS) {
            writeText(CORE + program + ".vsh", "#version 330\nvoid main() {}\n");
            writeText(CORE + program + ".fsh", "#version 330\nvoid main() {}\n");
        }

        List<String> warnings = upgrade(85, 0);

        for (String program : OLD_TEXT_PROGRAMS) {
            assertThat(temp.resolve(CORE + program + ".vsh")).doesNotExist();
            assertThat(temp.resolve(CORE + program + ".fsh")).doesNotExist();
        }
        assertThat(warnings).anyMatch(w -> w.contains("Format 85") && w.contains("core/text"));
    }

    @Test
    void keepsCustomNamespaceTextStages() throws IOException {
        writeModernMcmeta(84, 0);
        String custom = "assets/mypack/shaders/core/rendertype_text.vsh";
        String text = "#version 330\nvoid main() {}\n";
        writeText(custom, text);

        List<String> warnings = upgrade(85, 0);

        assertThat(Files.readString(temp.resolve(custom))).isEqualTo(text);
        assertThat(warnings).noneMatch(w -> w.contains(custom));
    }

    @Test
    void migratesItemVertexStageWhenFragmentIsNew() throws IOException {
        writeModernMcmeta(84, 0);
        writeText(ITEM_VSH, OLD_ITEM_VSH);

        List<String> warnings = upgrade(85, 0);

        String migrated = Files.readString(temp.resolve(ITEM_VSH));
        assertThat(migrated).contains("uniform sampler2D Sampler1;");
        assertThat(migrated).contains("out vec4 lightMapColor;").contains("out vec4 overlayColor;");
        assertThat(migrated).contains("vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);");
        assertThat(migrated).contains("lightMapColor = sample_lightmap(Sampler2, UV2);");
        assertThat(migrated).contains("overlayColor = texelFetch(Sampler1, UV1, 0);");
        assertThat(warnings).noneMatch(w -> w.contains("Format 85"));
    }

    @Test
    void keepsConsistentOldItemPair() throws IOException {
        writeModernMcmeta(84, 0);
        writeText(ITEM_VSH, OLD_ITEM_VSH);
        writeText(ITEM_FSH, OLD_ITEM_FSH);

        List<String> warnings = upgrade(85, 0);

        assertThat(Files.readString(temp.resolve(ITEM_VSH))).isEqualTo(OLD_ITEM_VSH);
        assertThat(Files.readString(temp.resolve(ITEM_FSH))).isEqualTo(OLD_ITEM_FSH);
        assertThat(warnings).noneMatch(w -> w.contains("Format 85"));
    }

    @Test
    void migratesItemFragmentStageWhenVertexIsNew() throws IOException {
        writeModernMcmeta(84, 0);
        writeText(ITEM_FSH, OLD_ITEM_FSH);

        List<String> warnings = upgrade(85, 0);

        String migrated = Files.readString(temp.resolve(ITEM_FSH));
        assertThat(migrated).contains("in vec4 lightMapColor;").contains("in vec4 overlayColor;");
        assertThat(migrated).contains("color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);");
        assertThat(migrated).contains("color *= lightMapColor;");
        assertThat(warnings).noneMatch(w -> w.contains("Format 85"));
    }

    @Test
    void deletesItemVertexStageWhenLightingCannotBeSplit() throws IOException {
        writeModernMcmeta(84, 0);
        String custom = "#version 330\n"
                + "in vec4 Color;\n"
                + "in ivec2 UV2;\n"
                + "uniform sampler2D Sampler2;\n"
                + "out vec4 vertexColor;\n"
                + "void main() {\n"
                + "    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n"
                + "}\n";
        writeText(ITEM_VSH, custom);

        List<String> warnings = upgrade(85, 0);

        assertThat(temp.resolve(ITEM_VSH)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 85 [" + ITEM_VSH + "]")
                && w.contains("cannot link"));
    }

    @Test
    void flipsTransparencyDepthSort() throws IOException {
        writeModernMcmeta(84, 0);
        String fsh = "#version 330\n"
                + "void main() {\n"
                + "    while (jj > 0 && depth_layers[jj] > depth_layers[ii]) {\n"
                + "        int tmp = depth_layers[ii];\n"
                + "    }\n"
                + "}\n";
        writeText(TRANSPARENCY_FSH, fsh);

        List<String> warnings = upgrade(85, 0);

        assertThat(Files.readString(temp.resolve(TRANSPARENCY_FSH)))
                .contains("depth_layers[jj] < depth_layers[ii]")
                .doesNotContain("depth_layers[jj] > depth_layers[ii]");
        assertThat(warnings).noneMatch(w -> w.contains("Format 85"));
    }

    @Test
    void leavesPackWithoutShaderOverridesQuiet() throws IOException {
        writeModernMcmeta(84, 0);

        List<String> warnings = upgrade(85, 0);

        assertThat(warnings).noneMatch(w -> w.contains("Format 85"));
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
