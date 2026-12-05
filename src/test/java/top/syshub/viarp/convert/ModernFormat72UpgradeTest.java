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
 * 格式 72.0（25w44a）：terrain 程序的 uniform 来源从 DynamicTransforms 改为
 * ChunkSection（+ Globals），Globals 块首新增摄像机坐标。
 */
class ModernFormat72UpgradeTest {

    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String GLOBALS = "assets/minecraft/shaders/include/globals.glsl";

    @TempDir
    Path temp;

    @Test
    void rewritesTerrainVertexContract() throws IOException {
        writeModernMcmeta(71, 0);
        writeText(CORE + "terrain.vsh", "#version 330\n"
                + "#moj_import <minecraft:fog.glsl>\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "#moj_import <minecraft:projection.glsl>\n"
                + "void main() {\n"
                + "    vec3 pos = Position + ModelOffset;\n"
                + "    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);\n"
                + "}\n");

        List<String> warnings = upgrade(72, 0);

        String migrated = read(CORE + "terrain.vsh");
        assertThat(migrated).contains("#moj_import <minecraft:globals.glsl>")
                .contains("#moj_import <minecraft:chunksection.glsl>")
                .contains("vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;")
                .doesNotContain("dynamictransforms").doesNotContain("ModelOffset");
        assertThat(warnings).anyMatch(w -> w.contains("Format 72 [" + CORE + "terrain.vsh]")
                && w.contains("ChunkSection"));
    }

    @Test
    void warnsWhenTerrainVertexStillUsesOtherDynamicMembers() throws IOException {
        writeModernMcmeta(71, 0);
        String source = "#version 330\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "void main() {\n"
                + "    vec3 pos = Position + ModelOffset;\n"
                + "    vec3 sway = ModelOffset * 2.0;\n"
                + "}\n";
        writeText(CORE + "terrain.vsh", source);

        List<String> warnings = upgrade(72, 0);

        assertThat(read(CORE + "terrain.vsh")).isEqualTo(source);
        assertThat(warnings).anyMatch(w -> w.contains("Format 72 [" + CORE + "terrain.vsh]")
                && w.contains("DynamicTransforms"));
    }

    @Test
    void rewritesTerrainFragmentColor() throws IOException {
        writeModernMcmeta(71, 0);
        writeText(CORE + "terrain.fsh", "#version 330\n"
                + "#moj_import <minecraft:fog.glsl>\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "uniform sampler2D Sampler0;\n"
                + "out vec4 fragColor;\n"
                + "void main() {\n"
                + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
                + "    fragColor = color;\n"
                + "}\n");

        List<String> warnings = upgrade(72, 0);

        String migrated = read(CORE + "terrain.fsh");
        assertThat(migrated).contains("#moj_import <minecraft:chunksection.glsl>")
                .contains("vec4 color = texture(Sampler0, texCoord0) * vertexColor;")
                .doesNotContain("dynamictransforms").doesNotContain("ColorModulator");
        assertThat(warnings).anyMatch(w -> w.contains("Format 72 [" + CORE + "terrain.fsh]"));
    }

    @Test
    void warnsWhenTerrainFragmentUsesColorModulatorElsewhere() throws IOException {
        writeModernMcmeta(71, 0);
        String source = "#version 330\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "void main() {\n"
                + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
                + "    color *= ColorModulator;\n"
                + "}\n";
        writeText(CORE + "terrain.fsh", source);

        List<String> warnings = upgrade(72, 0);

        assertThat(read(CORE + "terrain.fsh")).isEqualTo(source);
        assertThat(warnings).anyMatch(w -> w.contains("Format 72 [" + CORE + "terrain.fsh]"));
    }

    @Test
    void mergesGlobalsCameraMembers() throws IOException {
        writeModernMcmeta(71, 0);
        writeText(GLOBALS, "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    vec2 ScreenSize;\n"
                + "    float GlintAlpha;\n"
                + "    float GameTime;\n"
                + "    int MenuBlurRadius;\n"
                + "};\n");

        List<String> warnings = upgrade(72, 0);

        String migrated = read(GLOBALS);
        assertThat(migrated.indexOf("ivec3 CameraBlockPos;")).isGreaterThanOrEqualTo(0)
                .isLessThan(migrated.indexOf("vec3 CameraOffset;"));
        assertThat(migrated.indexOf("vec3 CameraOffset;")).isLessThan(migrated.indexOf("vec2 ScreenSize;"));
        assertThat(warnings).anyMatch(w -> w.contains("Format 72 [" + GLOBALS + "]"));
    }

    @Test
    void warnsWhenGlobalsLayoutDiffers() throws IOException {
        writeModernMcmeta(71, 0);
        String source = "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    vec2 ScreenSize;\n"
                + "    float Custom;\n"
                + "};\n";
        writeText(GLOBALS, source);

        List<String> warnings = upgrade(72, 0);

        assertThat(read(GLOBALS)).isEqualTo(source);
        assertThat(warnings).anyMatch(w -> w.contains("Format 72 [" + GLOBALS + "]")
                && w.contains("32 bytes"));
    }

    @Test
    void keepsAlreadyAdaptedTerrainQuiet() throws IOException {
        writeModernMcmeta(71, 0);
        writeText(CORE + "terrain.vsh", "#version 330\n"
                + "#moj_import <minecraft:globals.glsl>\n"
                + "#moj_import <minecraft:chunksection.glsl>\n"
                + "void main() {\n"
                + "    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;\n"
                + "}\n");
        writeText(CORE + "terrain.fsh", "#version 330\n"
                + "#moj_import <minecraft:chunksection.glsl>\n"
                + "void main() {\n"
                + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor;\n"
                + "    color = mix(FogColor * vec4(1, 1, 1, color.a), color, ChunkVisibility);\n"
                + "}\n");

        List<String> warnings = upgrade(72, 0);

        assertThat(warnings).noneMatch(w -> w.contains("terrain.vsh") || w.contains("terrain.fsh"));
    }

    @Test
    void ignoresCustomNamespaceShaders() throws IOException {
        writeModernMcmeta(71, 0);
        writeText("assets/mypack/shaders/core/terrain.vsh", "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "void main() { vec3 pos = Position + ModelOffset; }\n");
        writeText("assets/mypack/shaders/include/globals.glsl", "layout(std140) uniform Globals {\n    vec2 ScreenSize;\n};\n");

        List<String> warnings = upgrade(72, 0);

        // 原版只从 assets/minecraft/ 装载 core 阶段与 include。
        assertThat(warnings).noneMatch(w -> w.contains("terrain.vsh") || w.contains("globals.glsl"));
    }

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private String read(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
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
