package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

/**
 * 格式 70.0（25w41a）：GUI 效果背景合并为 nine_slice，LineWidth 由 uniform 成员改为顶点属性。
 */
class ModernFormat70UpgradeTest {

    private static final String GUI = "assets/minecraft/textures/gui/sprites/container/inventory/";
    private static final String INCLUDE = "assets/minecraft/shaders/include/dynamictransforms.glsl";
    private static final String LINES = "assets/minecraft/shaders/core/rendertype_lines.vsh";
    private static final String MOON = "assets/minecraft/textures/environment/moon_phases.png";
    private static final String MOON_DIR = "assets/minecraft/textures/environment/celestial/moon/";
    private static final String[] PHASES = {
            "full_moon", "waning_gibbous", "third_quarter", "waning_crescent",
            "new_moon", "waxing_crescent", "first_quarter", "waxing_gibbous"
    };

    private static final String NINE_SLICE =
            "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":32,\"height\":32,\"border\":4}}}";

    @TempDir
    Path temp;

    @Test
    void copiesSmallEffectBackgroundAndWritesNineSliceSidecar() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(GUI + "effect_background_small.png", 32, 32);
        byte[] original = Files.readAllBytes(temp.resolve(GUI + "effect_background_small.png"));

        List<String> warnings = upgrade(70, 0);

        assertThat(temp.resolve(GUI + "effect_background.png")).exists();
        assertThat(Files.readAllBytes(temp.resolve(GUI + "effect_background.png"))).isEqualTo(original);
        assertThat(readText(GUI + "effect_background.png.mcmeta")).isEqualTo(NINE_SLICE);
        // 旧图在 70 之后没有消费者：搬完即删，成功时不告警。
        assertThat(temp.resolve(GUI + "effect_background_small.png")).doesNotExist();
        assertThat(warnings).noneMatch(w -> w.contains("effect_background_small"));
    }

    @Test
    void keepsExistingMergedBackground() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(GUI + "effect_background_small.png", 32, 32);
        writePng(GUI + "effect_background.png", 16, 16);
        byte[] before = Files.readAllBytes(temp.resolve(GUI + "effect_background.png"));

        List<String> warnings = upgrade(70, 0);

        assertThat(Files.readAllBytes(temp.resolve(GUI + "effect_background.png"))).isEqualTo(before);
        assertThat(temp.resolve(GUI + "effect_background.png.mcmeta")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("already ships effect_background.png"));
    }

    @Test
    void keepsWideEffectBackgroundWithoutEquivalent() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(GUI + "effect_background_large.png", 120, 32);

        List<String> warnings = upgrade(70, 0);

        assertThat(temp.resolve(GUI + "effect_background.png")).doesNotExist();
        assertThat(temp.resolve(GUI + "effect_background_large.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 70 [" + GUI + "effect_background_large.png]")
                && w.contains("no equivalent"));
    }


    @Test
    void prefersSmallWhenBothEffectBackgroundsExist() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(GUI + "effect_background_small.png", 32, 32);
        writePng(GUI + "effect_background_large.png", 120, 32);

        upgrade(70, 0);

        // 旧图已删，只能按尺寸确认用的是 32x32 的 small 而不是 120x32 的 large。
        BufferedImage merged = ImageIO.read(temp.resolve(GUI + "effect_background.png").toFile());
        assertThat(merged.getWidth()).isEqualTo(32);
        assertThat(merged.getHeight()).isEqualTo(32);
        assertThat(temp.resolve(GUI + "effect_background_small.png")).doesNotExist();
        assertThat(temp.resolve(GUI + "effect_background_large.png")).doesNotExist();
    }

    @Test
    void copiesNonSquareSmallWithoutSidecar() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(GUI + "effect_background_small.png", 64, 32);

        List<String> warnings = upgrade(70, 0);

        assertThat(temp.resolve(GUI + "effect_background.png")).exists();
        assertThat(temp.resolve(GUI + "effect_background.png.mcmeta")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("not 32x32"));
    }

    @Test
    void removesLineWidthFromLegacyDynamicTransforms() throws IOException {
        writeModernMcmeta(69, 0);
        writeText(INCLUDE, "#version 330\n\nlayout(std140) uniform DynamicTransforms {\n    mat4 ModelViewMat;\n"
                + "    vec4 ColorModulator;\n    vec3 ModelOffset;\n    mat4 TextureMat;\n    float LineWidth;\n};\n");

        List<String> warnings = upgrade(70, 0);

        String text = readText(INCLUDE);
        assertThat(text).doesNotContain("float LineWidth;");
        assertThat(text).contains("mat4 TextureMat;").contains("vec3 ModelOffset;");
        assertThat(warnings).anyMatch(w -> w.contains("Format 70 [" + INCLUDE + "]") && w.contains("vertex attribute"));
    }

    @Test
    void addsLineWidthAttributeToLegacyLinesShader() throws IOException {
        writeModernMcmeta(69, 0);
        writeText(LINES, "#version 330\n#moj_import <minecraft:dynamictransforms.glsl>\n\nin vec3 Position;\n\n"
                + "void main() {\n    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n"
                + "    vec2 lineOffset = vec2(-1.0, 1.0) * LineWidth / ScreenSize;\n}\n");

        List<String> warnings = upgrade(70, 0);

        String text = readText(LINES);
        assertThat(text).contains("in float LineWidth;");
        assertThat(text.indexOf("in float LineWidth;")).isLessThan(text.indexOf("void main"));
        assertThat(warnings).anyMatch(w -> w.contains("Format 70 [" + LINES + "]")
                && w.contains("added in float LineWidth"));
    }

    @Test
    void fixesIncludeAndLinesTogether() throws IOException {
        writeModernMcmeta(69, 0);
        writeText(INCLUDE, "layout(std140) uniform DynamicTransforms {\n    mat4 TextureMat;\n    float LineWidth;\n};\n");
        writeText(LINES, "#version 330\nvoid main() {\n    float w = LineWidth;\n}\n");

        upgrade(70, 0);

        assertThat(readText(INCLUDE)).doesNotContain("float LineWidth;");
        assertThat(readText(LINES)).contains("in float LineWidth;");
    }


    @Test
    void keepsLinesShaderThatAlreadyDeclaresTheAttribute() throws IOException {
        writeModernMcmeta(69, 0);
        String source = "#version 330\nin float LineWidth;\nvoid main() {\n    float w = LineWidth;\n}\n";
        writeText(LINES, source);

        List<String> warnings = upgrade(70, 0);

        assertThat(readText(LINES)).isEqualTo(source);
        assertThat(warnings).noneMatch(w -> w.contains(LINES));
    }

    @Test
    void warnsWhenLinesShaderDeclaresLineWidthInItsOwnBlock() throws IOException {
        writeModernMcmeta(69, 0);
        String source = "#version 330\nlayout(std140) uniform DynamicTransforms {\n    mat4 TextureMat;\n"
                + "    float LineWidth;\n};\nvoid main() {\n    float w = LineWidth;\n}\n";
        writeText(LINES, source);

        List<String> warnings = upgrade(70, 0);

        assertThat(readText(LINES)).isEqualTo(source);
        assertThat(warnings).anyMatch(w -> w.contains("Format 70 [" + LINES + "]") && w.contains("reads 0"));
    }

    @Test
    void ignoresLineWidthInComments() throws IOException {
        writeModernMcmeta(69, 0);
        String source = "#version 330\n// LineWidth is gone\nvoid main() {\n}\n";
        writeText(LINES, source);

        List<String> warnings = upgrade(70, 0);

        assertThat(readText(LINES)).isEqualTo(source);
        assertThat(warnings).noneMatch(w -> w.contains(LINES));
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeModernMcmeta(69, 0);
        String include = "layout(std140) uniform DynamicTransforms {\n    float LineWidth;\n};\n";
        writeText("assets/mypack/shaders/include/dynamictransforms.glsl", include);
        writeText("assets/mypack/shaders/core/rendertype_lines.vsh",
                "#version 330\nvoid main() {\n    float w = LineWidth;\n}\n");

        List<String> warnings = upgrade(70, 0);

        assertThat(readText("assets/mypack/shaders/include/dynamictransforms.glsl")).isEqualTo(include);
        assertThat(warnings).noneMatch(w -> w.contains("mypack"));
    }


    @Test
    void leavesPackWithoutOverridesQuiet() throws IOException {
        writeModernMcmeta(69, 0);

        List<String> warnings = upgrade(70, 0);

        assertThat(warnings).noneMatch(w -> w.contains("Format 70"));
    }

    @Test
    void slicesMoonPhasesIntoPerPhaseSprites() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(MOON, 128, 64);

        List<String> warnings = upgrade(70, 0);

        for (String phase : PHASES) {
            assertThat(temp.resolve(MOON_DIR + phase + ".png")).exists();
        }
        // 旧总图在 70 之后没有消费者：切完即删。
        assertThat(temp.resolve(MOON)).doesNotExist();
        assertThat(warnings).noneMatch(w -> w.contains("moon_phases"));
    }

    @Test
    void mapsNonAnimationMoonSidecarToPhaseSprites() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(MOON, 128, 64);
        writeText(MOON + ".mcmeta", "{\"texture\":{\"blur\":false}}");

        List<String> warnings = upgrade(70, 0);

        assertThat(readText(MOON_DIR + "full_moon.png.mcmeta")).contains("\"blur\": false");
        assertThat(temp.resolve(MOON)).doesNotExist();
        // 迁移成功时保持安静（红线 15）。
        assertThat(warnings).noneMatch(w -> w.contains("moon_phases"));
    }

    @Test
    void keepsAnimatedMoonPhases() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(MOON, 128, 64);
        writeText(MOON + ".mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(70, 0);

        assertThat(temp.resolve(MOON_DIR + "full_moon.png")).doesNotExist();
        assertThat(temp.resolve(MOON)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("animated metadata sidecar"));
    }

    @Test
    void keepsExistingMoonSprite() throws IOException {
        writeModernMcmeta(69, 0);
        writePng(MOON, 128, 64);
        writePng(MOON_DIR + "full_moon.png", 16, 16);

        List<String> warnings = upgrade(70, 0);

        assertThat(temp.resolve(MOON_DIR + "waning_gibbous.png")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("kept existing moon sprite"));
    }

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private void writePng(String relative, int width, int height) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(image, "png", target.toFile());
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}

