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
 * 格式 75.0（1.21.11-pre1）：Globals 块尾新增 int UseRgss，原版 terrain.fsh 引用它。
 */
class ModernFormat75UpgradeTest {

    private static final String GLOBALS = "assets/minecraft/shaders/include/globals.glsl";

    @TempDir
    Path temp;

    @Test
    void appendsUseRgssToThe74Layout() throws IOException {
        writeModernMcmeta(74, 0);
        writeText(GLOBALS, "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    ivec3 CameraBlockPos;\n"
                + "    vec3 CameraOffset;\n"
                + "    vec2 ScreenSize;\n"
                + "    float GlintAlpha;\n"
                + "    float GameTime;\n"
                + "    int MenuBlurRadius;\n"
                + "};\n");

        List<String> warnings = upgrade(75, 0);

        String migrated = read(GLOBALS);
        assertThat(migrated).contains("int MenuBlurRadius;\n    int UseRgss;\n");
        assertThat(migrated.indexOf("ivec3 CameraBlockPos;")).isLessThan(migrated.indexOf("vec2 ScreenSize;"));
        assertThat(warnings).anyMatch(w -> w.contains("Format 75 [" + GLOBALS + "]") && w.contains("UseRgss"));
    }

    @Test
    void keepsAlreadyAdaptedGlobalsQuiet() throws IOException {
        writeModernMcmeta(74, 0);
        String source = "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    ivec3 CameraBlockPos;\n"
                + "    vec3 CameraOffset;\n"
                + "    vec2 ScreenSize;\n"
                + "    float GlintAlpha;\n"
                + "    float GameTime;\n"
                + "    int MenuBlurRadius;\n"
                + "    int UseRgss;\n"
                + "};\n";
        writeText(GLOBALS, source);

        List<String> warnings = upgrade(75, 0);

        assertThat(read(GLOBALS)).isEqualTo(source);
        assertThat(warnings).noneMatch(w -> w.contains(GLOBALS));
    }

    @Test
    void warnsWhenGlobalsLayoutDiffers() throws IOException {
        writeModernMcmeta(74, 0);
        String source = "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    vec2 ScreenSize;\n"
                + "    float Custom;\n"
                + "};\n";
        writeText(GLOBALS, source);

        List<String> warnings = upgrade(75, 0);

        assertThat(read(GLOBALS)).isEqualTo(source);
        assertThat(warnings).anyMatch(w -> w.contains("Format 75 [" + GLOBALS + "]") && w.contains("UseRgss"));
    }

    @Test
    void ignoresMissingGlobals() throws IOException {
        writeModernMcmeta(74, 0);

        List<String> warnings = upgrade(75, 0);

        assertThat(warnings).noneMatch(w -> w.contains(GLOBALS));
    }

    @Test
    void appendsUseRgssAfterThe72Migration() throws IOException {
        writeModernMcmeta(71, 0);
        writeText(GLOBALS, "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    vec2 ScreenSize;\n"
                + "    float GlintAlpha;\n"
                + "    float GameTime;\n"
                + "    int MenuBlurRadius;\n"
                + "};\n");

        List<String> warnings = upgrade(75, 0);

        String migrated = read(GLOBALS);
        assertThat(migrated.indexOf("ivec3 CameraBlockPos;")).isGreaterThanOrEqualTo(0)
                .isLessThan(migrated.indexOf("vec2 ScreenSize;"));
        assertThat(migrated.indexOf("int MenuBlurRadius;")).isLessThan(migrated.indexOf("int UseRgss;"));
        assertThat(warnings).anyMatch(w -> w.contains("Format 72 [" + GLOBALS + "]"));
        assertThat(warnings).anyMatch(w -> w.contains("Format 75 [" + GLOBALS + "]"));
    }

    @Test
    void ignoresCustomNamespaceShaders() throws IOException {
        writeModernMcmeta(74, 0);
        String source = "layout(std140) uniform Globals {\n    vec2 ScreenSize;\n};\n";
        writeText("assets/mypack/shaders/include/globals.glsl", source);

        List<String> warnings = upgrade(75, 0);

        assertThat(warnings).noneMatch(w -> w.contains("globals.glsl"));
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
