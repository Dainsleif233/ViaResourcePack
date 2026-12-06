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
 * 格式 69.0（25w37a）的着色器消费关系变化：版本行 150 → 330 本身不需要改写，
 * CELESTIAL 换用 position_tex 但 position_tex_color 仍有其它消费者；light.glsl 的接口扩展
 * 令旧覆写可能编译失败，无法合并时删除。
 */
class ModernFormat69UpgradeTest {

    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String LIGHT = "assets/minecraft/shaders/include/light.glsl";

    @TempDir
    Path temp;

    @Test
    void keepsPositionTexColorOverrideQuietly() throws IOException {
        writeModernMcmeta(68, 0);
        writeText(CORE + "position_tex_color.vsh", "#version 150\nvoid main() {}\n");
        writeText(CORE + "position_tex_color.fsh", "#version 150\nvoid main() {}\n");

        List<String> warnings = upgrade(69, 0);

        // 其它管线仍消费 position_tex_color：保持不动，也不发无动作的告警。
        assertThat(temp.resolve(CORE + "position_tex_color.vsh")).exists();
        assertThat(temp.resolve(CORE + "position_tex_color.fsh")).exists();
        assertThat(warnings).noneMatch(w -> w.contains("position_tex_color"));
    }

    @Test
    void keepsPositionTexColorQuietWithoutOverride() throws IOException {
        writeModernMcmeta(68, 0);
        writeText(CORE + "position_tex.vsh", "#version 150\nvoid main() {}\n");

        List<String> warnings = upgrade(69, 0);

        assertThat(warnings).noneMatch(w -> w.contains("position_tex_color"));
    }

    @Test
    void warnsWhenLightIncludeOverrideLacksPerFaceFunctions() throws IOException {
        writeModernMcmeta(68, 0);
        writeText(LIGHT, "#version 150\nvec4 minecraft_mix_light(vec3 a, vec3 b, vec3 n, vec4 c) { return c; }\n");

        List<String> warnings = upgrade(69, 0);

        assertThat(temp.resolve(LIGHT)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 69 [" + LIGHT + "]")
                && w.contains("minecraft_compute_light") && w.contains("PER_FACE_LIGHTING"));
    }

    @Test
    void keepsMergedLightIncludeQuiet() throws IOException {
        writeModernMcmeta(68, 0);
        writeText(LIGHT, "#version 330\nvec2 minecraft_compute_light(vec3 a, vec3 b, vec3 n) { return vec2(0.0); }\n");

        List<String> warnings = upgrade(69, 0);

        assertThat(warnings).noneMatch(w -> w.contains("minecraft_compute_light"));
    }

    @Test
    void ignoresCustomNamespaceShaders() throws IOException {
        writeModernMcmeta(68, 0);
        writeText("assets/mypack/shaders/core/position_tex_color.vsh", "#version 150\nvoid main() {}\n");
        writeText("assets/mypack/shaders/include/light.glsl", "#version 150\n");

        List<String> warnings = upgrade(69, 0);

        // 原版只从 assets/minecraft/ 装载 core 阶段。
        assertThat(warnings).noneMatch(w -> w.contains("position_tex_color") || w.contains("minecraft_compute_light"));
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
