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

/** 格式 79：原版删除了演示界面的背景贴图，失去消费者的旧覆盖应被清理。 */
class ModernFormat79UpgradeTest {

    private static final String GUI = "assets/minecraft/textures/gui/";

    @TempDir
    Path temp;

    @Test
    void removesTheUnusedDemoBackground() throws IOException {
        writeModernMcmeta(78, 1);
        writeText(GUI + "demo_background.png", "png");
        writeText(GUI + "demo_background.png.mcmeta", "{}");

        List<String> warnings = upgrade(79, 0);

        assertThat(Files.exists(temp.resolve(GUI + "demo_background.png"))).isFalse();
        assertThat(Files.exists(temp.resolve(GUI + "demo_background.png.mcmeta"))).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("Format 79 [" + GUI + "demo_background.png]"));
    }

    @Test
    void keepsOtherGuiTextures() throws IOException {
        writeModernMcmeta(78, 1);
        writeText(GUI + "background.png", "png");

        List<String> warnings = upgrade(79, 0);

        assertThat(read(GUI + "background.png")).isEqualTo("png");
        assertThat(warnings).noneMatch(w -> w.contains(GUI + "background.png"));
    }

    @Test
    void ignoresMissingFiles() throws IOException {
        writeModernMcmeta(78, 1);

        List<String> warnings = upgrade(79, 0);

        assertThat(warnings).noneMatch(w -> w.contains("demo_background"));
    }

    @Test
    void ignoresCustomNamespace() throws IOException {
        writeModernMcmeta(78, 1);
        writeText("assets/mypack/textures/gui/demo_background.png", "png");

        List<String> warnings = upgrade(79, 0);

        assertThat(read("assets/mypack/textures/gui/demo_background.png")).isEqualTo("png");
        assertThat(warnings).noneMatch(w -> w.contains("demo_background"));
    }

    @Test
    void followsTheVanillaLightmapSample() throws IOException {
        writeModernMcmeta(78, 1);
        writeText("assets/minecraft/shaders/core/entity.vsh",
                "void main() {\n    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);\n}\n");

        List<String> warnings = upgrade(79, 0);

        assertThat(read("assets/minecraft/shaders/core/entity.vsh"))
                .contains("lightMapColor = texture(Sampler2, UV2 / 16);");
        assertThat(warnings).noneMatch(w -> w.contains("entity.vsh"));
    }

    @Test
    void keepsCustomLightmapSampling() throws IOException {
        writeModernMcmeta(78, 1);
        String source = "vec4 custom = texelFetch(Sampler2, ivec2(UV2) / 32, 0);\n";
        writeText("assets/minecraft/shaders/core/entity.vsh", source);

        upgrade(79, 0);

        assertThat(read("assets/minecraft/shaders/core/entity.vsh")).isEqualTo(source);
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeModernMcmeta(78, 1);
        String source = "vec4 light = texelFetch(Sampler2, UV2 / 16, 0);\n";
        writeText("assets/mypack/shaders/core/entity.vsh", source);

        upgrade(79, 0);

        assertThat(read("assets/mypack/shaders/core/entity.vsh")).isEqualTo(source);
    }

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path file = temp.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private String read(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int major, int minor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(major, minor), false);
    }
}
