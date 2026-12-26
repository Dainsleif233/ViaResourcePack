package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

/**
 * 65.0 的后处理 pass 不再有顶点属性：引用已删原版顶点着色器的旧链必须改到新的全屏三角形阶段，
 * 无消费者的阶段覆写要删除，保留的旧接口覆写只能报告。
 */
class ModernFormat65UpgradeTest {

    private static final String SHADERS = "assets/minecraft/shaders/";

    @TempDir
    Path temp;

    @Test
    void rewritesPostEffectVertexShadersRemovedInFormat65() throws IOException {
        writeMcmeta(64);
        String effect = "assets/minecraft/post_effect/blur.json";
        writeText(effect, "{\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/blur\"},"
                + "{\"vertex_shader\":\"post/sobel\",\"fragment_shader\":\"minecraft:post/blur\"}]}");

        List<String> warnings = upgrade();

        List<Object> passes = JsonAccess.array(Json.parseObject(readText(effect)), "passes");
        assertThat(JsonAccess.string(JsonAccess.object(passes.get(0)), "vertex_shader", ""))
                .isEqualTo("minecraft:core/screenquad");
        assertThat(JsonAccess.string(JsonAccess.object(passes.get(1)), "vertex_shader", ""))
                .isEqualTo("minecraft:core/screenquad");
        assertThat(warnings).anyMatch(w -> w.contains("Format 65 [" + effect + "]") && w.contains("rewrote 2 pass(es)"));
    }

    @Test
    void keepsRotscaleAndCustomShaderReferences() throws IOException {
        writeMcmeta(64);
        String effect = "assets/minecraft/post_effect/spider.json";
        String original = "{\"passes\":[{\"vertex_shader\":\"minecraft:post/rotscale\",\"fragment_shader\":\"minecraft:post/spiderclip\"},"
                + "{\"vertex_shader\":\"mypack:post/custom\",\"fragment_shader\":\"mypack:post/custom\"}]}";
        writeText(effect, original);

        List<String> warnings = upgrade();

        assertThat(readText(effect)).isEqualTo(original);
        assertThat(warnings).noneMatch(w -> w.contains("Format 65"));
    }

    @Test
    void removesDeadVanillaStageOverridesOnly() throws IOException {
        writeMcmeta(64);
        writeText(SHADERS + "post/blur.vsh", "#version 150\nin vec4 Position;\n");
        writeText(SHADERS + "core/blit_screen.vsh", "#version 150\nin vec3 Position;\n");
        String custom = "assets/mypack/shaders/post/blur.vsh";
        writeText(custom, "#version 150\nin vec4 Position;\n");

        List<String> warnings = upgrade();

        assertThat(temp.resolve(SHADERS + "post/blur.vsh")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "core/blit_screen.vsh")).doesNotExist();
        // 自定义命名空间里的同名文件不参与原版管线，原样保留。
        assertThat(temp.resolve(custom)).exists();
        assertThat(warnings).anyMatch(w -> w.contains("Format 65 [" + SHADERS + "post/blur.vsh]"));
    }

    @Test
    void warnsAboutRetainedLegacyShaderInterfaces() throws IOException {
        writeMcmeta(64);
        String vertex = SHADERS + "post/rotscale.vsh";
        String fragment = SHADERS + "post/custom.fsh";
        writeText(vertex, "#version 150\nin vec4 Position;\nuniform mat4 ProjMat;\n");
        writeText(fragment, "#version 150\nin vec2 sampleStep;\nin vec2 oneTexel;\n");

        List<String> warnings = upgrade();

        assertThat(temp.resolve(vertex)).exists();
        assertThat(temp.resolve(fragment)).exists();
        assertThat(warnings).anyMatch(w -> w.contains("Format 65 [" + vertex + "]") && w.contains("Position"));
        assertThat(warnings).anyMatch(w -> w.contains("Format 65 [" + fragment + "]")
                && w.contains("sampleStep") && w.contains("oneTexel"));
    }

    @Test
    void isIdempotentForAlreadyAdaptedPacks() throws IOException {
        writeMcmeta(64);
        String effect = "assets/minecraft/post_effect/blur.json";
        String adapted = "{\"passes\":[{\"vertex_shader\":\"minecraft:core/screenquad\","
                + "\"fragment_shader\":\"minecraft:post/blur\"}]}";
        writeText(effect, adapted);
        writeText(SHADERS + "post/box_blur.fsh", "#version 150\nuniform sampler2D InSampler;\n");

        List<String> warnings = upgrade();

        assertThat(readText(effect)).isEqualTo(adapted);
        assertThat(warnings).noneMatch(w -> w.contains("Format 65"));
    }

    @Test
    void retainsUnreadablePostEffectJson() throws IOException {
        writeMcmeta(64);
        String effect = "assets/minecraft/post_effect/broken.json";
        writeText(effect, "{\"passes\": [");

        List<String> warnings = upgrade();

        assertThat(readText(effect)).isEqualTo("{\"passes\": [");
        assertThat(warnings).anyMatch(w -> w.contains("Format 65 post effect [" + effect + "]")
                && w.contains("retaining raw text"));
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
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
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(65, 0), false);
    }
}
