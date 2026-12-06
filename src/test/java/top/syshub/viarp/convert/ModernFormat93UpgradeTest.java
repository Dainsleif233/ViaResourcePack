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
 * 93.0 起 ShaderC 编译所有后端：#moj_import 改为 #include，输入输出必须声明位置。
 * 旧包按原版 93.0 的接口补全位置，纯语法改名在所有命名空间等价。
 */
class ModernFormat93UpgradeTest {

    private static final String MINECRAFT = "assets/minecraft/";
    private static final String SHADERS = MINECRAFT + "shaders/";
    private static final String BLOCK_VSH = SHADERS + "core/block.vsh";
    private static final String LEASH_FSH = SHADERS + "core/rendertype_leash.fsh";
    private static final String SCREENQUAD_VSH = SHADERS + "core/screenquad.vsh";
    private static final String PROJECTION = SHADERS + "include/projection.glsl";
    private static final String EXTENSION = "#extension GL_ARB_separate_shader_objects : require";

    @TempDir
    Path temp;

    @Test
    void rewritesImportsAndDropsVersionFromIncludes() throws IOException {
        writeText(BLOCK_VSH, "#version 330\n\n#moj_import <minecraft:projection.glsl>\n\nin vec3 Position;\n");
        writeText(PROJECTION, "#version 330\nuniform mat4 ProjMat;\n");

        upgrade();

        assertThat(readText(BLOCK_VSH))
                .contains("#include <minecraft:projection.glsl>")
                .contains("#version 330")
                .doesNotContain("#moj_import");
        assertThat(readText(PROJECTION)).isEqualTo("uniform mat4 ProjMat;\n");
    }

    @Test
    void addsLocationsFromTheVanillaInterface() throws IOException {
        writeText(BLOCK_VSH, "#version 330\n\nin vec3 Position;\nin vec4 Color;\nin vec2 UV0;\nin ivec2 UV2;\n"
                + "\nout float sphericalVertexDistance;\nout float cylindricalVertexDistance;\n"
                + "\nout vec4 vertexColor;\nout vec2 texCoord0;\n");

        upgrade();

        String shader = readText(BLOCK_VSH);
        assertThat(shader)
                .contains("layout(location = 0) in vec3 Position;")
                .contains("layout(location = 1) in vec4 Color;")
                .contains("layout(location = 2) in vec2 UV0;")
                .contains("layout(location = 3) in ivec2 UV2;")
                .contains("layout(location = 0) out float sphericalVertexDistance;")
                .contains("layout(location = 1) out float cylindricalVertexDistance;")
                .contains("layout(location = 2) out vec4 vertexColor;")
                .contains("layout(location = 3) out vec2 texCoord0;");
        assertThat(shader.split(EXTENSION, -1)).hasSize(2);
        assertThat(shader.indexOf(EXTENSION)).isGreaterThan(shader.indexOf("#version 330"));
    }

    @Test
    void keepsInterpolationQualifiers() throws IOException {
        writeText(LEASH_FSH, "#version 330\nflat in vec4 vertexColor;\n");

        upgrade();

        assertThat(readText(LEASH_FSH)).contains("layout(location = 2) flat in vec4 vertexColor;");
    }

    @Test
    void keepsLocationsAndExtensionTheAuthorAlreadyDeclared() throws IOException {
        String shader = "#version 330\n" + EXTENSION + "\n\nlayout(location = 5) in vec3 Position;\n";
        writeText(BLOCK_VSH, shader);

        List<String> warnings = upgrade();

        assertThat(readText(BLOCK_VSH)).isEqualTo(shader);
        assertThat(warnings).noneMatch(w -> w.contains("93"));
    }

    @Test
    void renamesLegacyBuiltinsAndMacros() throws IOException {
        writeText(SCREENQUAD_VSH, "#version 330\n\nout vec2 texCoord;\n\nvoid main() {\n"
                + "    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);\n"
                + "#ifdef B3D_DEPTH_IS_ZERO_TO_ONE\n    float depth = 1.0;\n#endif\n}\n");

        upgrade();

        String shader = readText(SCREENQUAD_VSH);
        assertThat(shader)
                .contains("gl_VertexIndex")
                .contains("#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE")
                .contains("layout(location = 0) out vec2 texCoord;")
                .doesNotContain("gl_VertexID")
                .doesNotContain("B3D_DEPTH_IS_ZERO_TO_ONE");
    }

    @Test
    void warnsAboutCustomStagesWithoutLocations() throws IOException {
        String custom = SHADERS + "core/custom_stage.vsh";
        writeText(custom, "#version 330\nout vec4 color;\n");

        List<String> warnings = upgrade();

        assertThat(readText(custom)).isEqualTo("#version 330\nout vec4 color;\n");
        assertThat(warnings).anyMatch(w -> w.contains(custom) && w.contains("custom shader stage"));
    }

    @Test
    void rewritesSyntaxInOtherNamespacesWithoutGuessingLocations() throws IOException {
        String custom = "assets/mypack/shaders/core/custom.vsh";
        writeText(custom, "#version 330\n#moj_import <mypack:helper.glsl>\nout vec4 color;\n");

        List<String> warnings = upgrade();

        assertThat(readText(custom))
                .contains("#include <mypack:helper.glsl>")
                .doesNotContain("layout(");
        assertThat(warnings).noneMatch(w -> w.contains("93"));
    }

    @Test
    void isIdempotent() throws IOException {
        writeText(BLOCK_VSH, "#version 330\nin vec3 Position;\n");
        upgrade();

        String once = readText(BLOCK_VSH);
        List<String> warnings = upgrade();

        assertThat(readText(BLOCK_VSH)).isEqualTo(once);
        assertThat(warnings).noneMatch(w -> w.contains("93"));
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private List<String> upgrade() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"min_format\":[92,0],\"max_format\":[92,0],\"description\":\"test\"}}");
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(93, 0), false);
    }
}
