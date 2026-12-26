package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat57UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String EFFECTS = MC + "post_effect/";
    private static final String SHADERS = MC + "shaders/";

    @TempDir
    Path temp;

    @Test
    void groupsUniformsByUboBlockAndDefaultsMissingValuesToZero() throws IOException {
        writeMcmeta(56);
        writeText(EFFECTS + "blur.json", "{\"targets\":{\"swap\":{\"width\":64,\"height\":64}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[1.0,0.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[0.0,1.0]},"
                + "{\"name\":\"Radius\",\"type\":\"float\",\"values\":[2.0]}]}]}");

        List<String> warnings = upgrade(57);

        Map<String, Object> first = pass("blur", 0);
        assertThat(uniform(first, "BlurConfig", "BlurDir").get("type")).isEqualTo("vec2");
        assertThat(number(values(uniform(first, "BlurConfig", "Radius")), 0)).isEqualTo(0.0f);
        assertThat(number(values(uniform(pass("blur", 1), "BlurConfig", "Radius")), 0)).isEqualTo(2.0f);
        assertThat(warnings).isEmpty();
    }

    @Test
    void defaultsADeclaredUniformWithoutValuesToZeroAndWarns() throws IOException {
        writeMcmeta(56);
        writeText(EFFECTS + "blur.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"Radius\",\"type\":\"float\"}]},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\"}]}");

        List<String> warnings = upgrade(57);

        Map<String, Object> pass = pass("blur", 0);
        assertThat(number(values(uniform(pass, "BlurConfig", "Radius")), 0)).isEqualTo(0.0f);
        assertThat(number(values(uniform(pass, "BlurConfig", "BlurDir")), 0)).isEqualTo(0.0f);
        assertThat(warnings).anyMatch(w -> w.contains("blur.json") && w.contains("Radius"));
    }

    @Test
    void splitsSpiderPassesIntoRotScaleAndSpiderBlocks() throws IOException {
        writeMcmeta(56);
        writeText(EFFECTS + "spider.json", "{\"targets\":{\"swap\":{},\"blur\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"blur\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[1.0,0.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/rotscale\",\"fragment_shader\":\"minecraft:post/spiderclip\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"},"
                + "{\"sampler_name\":\"Blur\",\"target\":\"blur\"}],\"output\":\"swap\","
                + "\"uniforms\":[{\"name\":\"InScale\",\"type\":\"vec2\",\"values\":[1.25,2.0]},"
                + "{\"name\":\"Scissor\",\"type\":\"vec4\",\"values\":[0.0,0.0,1.0,1.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\"}]}");

        upgrade(57);

        Map<String, Object> spider = pass("spider", 1);
        assertThat(names(block(spider, "RotScaleConfig"))).containsExactly("InScale", "InOffset", "InRotation");
        assertThat(names(block(spider, "SpiderConfig"))).containsExactly("Scissor", "Vignette");
        assertThat(number(values(uniform(spider, "RotScaleConfig", "InOffset")), 1)).isEqualTo(0.0f);
        assertThat(number(values(uniform(spider, "RotScaleConfig", "InScale")), 1)).isEqualTo(2.0f);
        assertThat(uniform(spider, "SpiderConfig", "Vignette").get("type")).isEqualTo("vec4");
        assertThat(pass("spider", 2)).doesNotContainKey("uniforms");
    }

    @Test
    void migratesTransparencyWithDepthBuffersAndManySamplers() throws IOException {
        writeMcmeta(56);
        writeText(EFFECTS + "transparency.json", "{\"targets\":{\"final\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/screenquad\",\"fragment_shader\":\"minecraft:post/transparency\","
                + "\"inputs\":[{\"sampler_name\":\"Main\",\"target\":\"minecraft:main\",\"use_depth_buffer\":true},"
                + "{\"sampler_name\":\"Translucent\",\"target\":\"minecraft:translucent\"}],\"output\":\"final\"},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"final\"}],\"output\":\"minecraft:main\"}]}");

        List<String> warnings = upgrade(57);

        assertThat(pass("transparency", 0).get("fragment_shader")).isEqualTo("minecraft:post/transparency");
        assertThat(pass("transparency", 0)).doesNotContainKey("uniforms");
        assertThat(warnings).noneMatch(w -> w.contains("retaining"));
    }

    @Test
    void migratesEntityOutlineReadingTheExternalTarget() throws IOException {
        writeMcmeta(56);
        writeText(EFFECTS + "entity_outline.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/entity_outline_box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:entity_outline\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[1.0,0.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:entity_outline\"}]}");

        List<String> warnings = upgrade(57);

        assertThat(warnings).noneMatch(w -> w.contains("retaining"));
        assertThat(uniform(pass("entity_outline", 0), "BlurConfig", "Radius")).isNotNull();
    }

    @Test
    void retainsEffectsThatUseAnUnverifiedShaderPair() throws IOException {
        writeMcmeta(56);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/custom\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],\"output\":\"swap\","
                + "\"uniforms\":[{\"name\":\"Radius\",\"type\":\"float\",\"values\":[2.0]}]}]}";
        writeText(EFFECTS + "custom.json", effect);

        List<String> warnings = upgrade(57);

        assertThat(temp.resolve(EFFECTS + "custom.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("post_effect/custom.json") && w.contains("unverified shader pair"));
    }

    @Test
    void retainsEffectsWhoseShaderSourceThePackSupplies() throws IOException {
        writeMcmeta(56);
        String effect = blurEffect();
        writeText(EFFECTS + "blur.json", effect);
        writeText(SHADERS + "post/blur.vsh", "void main() {}\n");

        List<String> warnings = upgrade(57);

        assertThat(temp.resolve(EFFECTS + "blur.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("blur.json") && w.contains("pack-supplied"));
    }

    @Test
    void retainsPassesThatReadATargetBeforeItIsWritten() throws IOException {
        writeMcmeta(56);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\","
                + "\"uniforms\":[{\"name\":\"ColorModulate\",\"type\":\"vec4\",\"values\":[1.0,1.0,1.0,1.0]}]}]}";
        writeText(EFFECTS + "blit.json", effect);

        List<String> warnings = upgrade(57);

        assertThat(temp.resolve(EFFECTS + "blit.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("blit.json") && w.contains("closed target graph"));
    }

    @Test
    void leavesAlreadyMigratedEffectsAlone() throws IOException {
        writeMcmeta(56);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":[{\"vertex_shader\":\"minecraft:post/blit\","
                + "\"fragment_shader\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\","
                + "\"target\":\"minecraft:main\"}],\"output\":\"swap\",\"uniforms\":{\"InvertConfig\":["
                + "{\"name\":\"InverseAmount\",\"type\":\"float\",\"value\":0.8}]}}]}";
        writeText(EFFECTS + "invert.json", effect);

        List<String> warnings = upgrade(57);

        assertThat(readText(EFFECTS + "invert.json")).isEqualTo(effect);
        assertThat(warnings).isEmpty();
    }

    private static String blurEffect() {
        return "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[1.0,0.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\"}]}";
    }

    private Map<String, Object> pass(String effect, int index) throws IOException {
        Map<String, Object> parsed = Json.parseObject(readText(EFFECTS + effect + ".json"));
        return asMap(JsonAccess.array(parsed, "passes").get(index));
    }

    private static List<Object> block(Map<String, Object> pass, String name) {
        return JsonAccess.array(asMap(pass.get("uniforms")), name);
    }

    private static List<String> names(List<Object> entries) {
        List<String> names = new ArrayList<String>();
        for (Object entry : entries) {
            names.add((String) asMap(entry).get("name"));
        }
        return names;
    }

    private static Map<String, Object> uniform(Map<String, Object> pass, String block, String name) {
        for (Object value : block(pass, block)) {
            Map<String, Object> uniform = asMap(value);
            if (name.equals(uniform.get("name"))) {
                return uniform;
            }
        }
        throw new AssertionError("missing uniform " + block + "." + name);
    }

    private static List<?> values(Map<String, Object> uniform) {
        Object value = uniform.get("value");
        return value instanceof List ? (List<?>) value : java.util.Collections.singletonList(value);
    }

    private static float number(List<?> values, int index) {
        return ((Number) values.get(index)).floatValue();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    private String readText(String relative) throws IOException {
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
