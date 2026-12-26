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

class IntermediateFormat52UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String EFFECTS = MC + "post_effect/";
    private static final String SHADERS = MC + "shaders/";

    @TempDir
    Path temp;

    @Test
    void splitsProgramIntoVertexAndFragmentShadersAndCarriesUniformTypes() throws IOException {
        writeMcmeta(51);
        writeText(EFFECTS + "invert.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"InverseAmount\",\"values\":[0.8]}]},"
                + "{\"program\":\"minecraft:post/blit\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\"}]}");

        upgrade(52);

        Map<String, Object> invert = pass("invert", 0);
        assertThat(invert).doesNotContainKey("program");
        assertThat(invert.get("vertex_shader")).isEqualTo("minecraft:post/blit");
        assertThat(invert.get("fragment_shader")).isEqualTo("minecraft:post/invert");
        assertThat(uniform(invert, "InverseAmount").get("type")).isEqualTo("float");
        assertThat(number(values(invert, "InverseAmount"), 0)).isEqualTo(0.8f);
        Map<String, Object> blit = pass("invert", 1);
        assertThat(uniform(blit, "ColorModulate").get("type")).isEqualTo("vec4");
        assertThat(number(values(blit, "ColorModulate"), 3)).isEqualTo(1.0f);
    }

    @Test
    void foldsRadiusMultiplierIntoTheRadiusTheNewShaderReads() throws IOException {
        writeMcmeta(51);
        writeText(EFFECTS + "blur.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/box_blur\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[1.0,0.0],\"RadiusMultiplier\":0.5}]},"
                + "{\"program\":\"minecraft:post/box_blur\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\",\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[0.0,1.0]}]}]}");

        upgrade(52);

        assertThat(uniform(pass("blur", 0), "BlurDir").get("type")).isEqualTo("vec2");
        assertThat(number(values(pass("blur", 0), "Radius"), 0)).isEqualTo(2.5f);
        assertThat(number(values(pass("blur", 1), "Radius"), 0)).isEqualTo(5.0f);
    }

    @Test
    void migratesMultiInputSpiderPassesAndFillsProgramDefaults() throws IOException {
        writeMcmeta(51);
        writeText(EFFECTS + "spider.json", "{\"targets\":{\"swap\":{},\"blur\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/box_blur\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"blur\",\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[1.0,0.0]}]},"
                + "{\"program\":\"minecraft:post/spider\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"},"
                + "{\"sampler_name\":\"Blur\",\"target\":\"blur\"}],\"output\":\"swap\","
                + "\"uniforms\":[{\"name\":\"InScale\",\"values\":[1.25,2.0]}]},"
                + "{\"program\":\"minecraft:post/blit\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\"}]}");

        upgrade(52);

        Map<String, Object> spider = pass("spider", 1);
        assertThat(spider.get("vertex_shader")).isEqualTo("minecraft:post/rotscale");
        assertThat(spider.get("fragment_shader")).isEqualTo("minecraft:post/spiderclip");
        assertThat(number(values(spider, "InScale"), 1)).isEqualTo(2.0f);
        assertThat(uniform(spider, "InRotation").get("type")).isEqualTo("float");
        assertThat(number(values(spider, "Vignette"), 3)).isEqualTo(1.0f);
    }

    @Test
    void migratesColorConvolveAndBitsWithTheirProgramDefaults() throws IOException {
        writeMcmeta(51);
        writeText(EFFECTS + "creeper.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/color_convolve\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"RedMatrix\",\"values\":[0.0,0.0,0.0]}]},"
                + "{\"program\":\"minecraft:post/bits\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\",\"uniforms\":[{\"name\":\"Resolution\",\"values\":[16.0]}]}]}");

        upgrade(52);

        Map<String, Object> color = pass("creeper", 0);
        assertThat(uniform(color, "GreenMatrix").get("type")).isEqualTo("vec3");
        assertThat(number(values(color, "GreenMatrix"), 1)).isEqualTo(1.0f);
        Map<String, Object> bits = pass("creeper", 1);
        assertThat(uniform(bits, "MosaicSize").get("type")).isEqualTo("float");
        assertThat(number(values(bits, "MosaicSize"), 0)).isEqualTo(8.0f);
    }

    @Test
    void migratesTheTransparencyPassWithItsTwelveSamplers() throws IOException {
        writeMcmeta(51);
        writeText(EFFECTS + "transparency.json", "{\"targets\":{\"final\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/transparency\",\"inputs\":["
                + "{\"sampler_name\":\"Main\",\"target\":\"minecraft:main\"},"
                + "{\"sampler_name\":\"Translucent\",\"target\":\"minecraft:translucent\"}],"
                + "\"output\":\"final\"},"
                + "{\"program\":\"minecraft:post/blit\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"final\"}],"
                + "\"output\":\"minecraft:main\"}]}");

        upgrade(52);

        assertThat(pass("transparency", 0).get("vertex_shader")).isEqualTo("minecraft:post/screenquad");
        assertThat(pass("transparency", 0).get("fragment_shader")).isEqualTo("minecraft:post/transparency");
    }

    @Test
    void retainsEffectsThatUseAnUnverifiedShaderProgram() throws IOException {
        writeMcmeta(51);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/custom\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\"}]}";
        writeText(EFFECTS + "custom.json", effect);

        List<String> warnings = upgrade(52);

        assertThat(temp.resolve(EFFECTS + "custom.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("post_effect/custom.json") && w.contains("unknown shader program"));
    }

    @Test
    void retainsEffectsWhoseShaderSourceThePackSupplies() throws IOException {
        writeMcmeta(51);
        String effect = invertEffect();
        writeText(EFFECTS + "invert.json", effect);
        writeText(SHADERS + "post/invert.fsh", "void main() {}\n");

        List<String> warnings = upgrade(52);

        assertThat(temp.resolve(EFFECTS + "invert.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("invert.json") && w.contains("pack-supplied"));
    }

    @Test
    void retainsEffectsWhoseProgramJsonThePackSupplies() throws IOException {
        writeMcmeta(51);
        String effect = invertEffect();
        writeText(EFFECTS + "invert.json", effect);
        writeText(SHADERS + "post/invert.json", "{\"vertex\":\"post/blit\",\"fragment\":\"post/invert\"}");

        List<String> warnings = upgrade(52);

        assertThat(temp.resolve(EFFECTS + "invert.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("invert.json") && w.contains("pack-supplied"));
    }

    @Test
    void removesDeadShaderProgramJsonOnlyInTheVanillaNamespace() throws IOException {
        writeMcmeta(51);
        writeText(SHADERS + "core/rendertype_text.json", "{}");
        writeText(SHADERS + "post/blur.json", "{}");
        writeText("assets/custom_pack/shaders/post/custom.json", "{}");

        List<String> warnings = upgrade(52);

        assertThat(temp.resolve(SHADERS + "core/rendertype_text.json")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "post/blur.json")).doesNotExist();
        assertThat(temp.resolve("assets/custom_pack/shaders/post/custom.json")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("shaders/post/blur.json") && w.contains("removed dead file"));
    }

    @Test
    void leavesAlreadyMigratedEffectsAlone() throws IOException {
        writeMcmeta(51);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":[{\"vertex_shader\":\"minecraft:post/blit\","
                + "\"fragment_shader\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\","
                + "\"target\":\"minecraft:main\"}],\"output\":\"swap\"}]}";
        writeText(EFFECTS + "invert.json", effect);

        List<String> warnings = upgrade(52);

        assertThat(readText(EFFECTS + "invert.json")).isEqualTo(effect);
        assertThat(warnings).isEmpty();
    }

    @Test
    void retainsEffectsWhenThePackIsFiltered() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":51,\"description\":\"test\"},\"filter\":{\"block\":[]}}");
        String effect = invertEffect();
        writeText(EFFECTS + "invert.json", effect);

        List<String> warnings = upgrade(52);

        assertThat(temp.resolve(EFFECTS + "invert.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("pack filter"));
    }

    @Test
    void retainsEffectsWithAnOpenTargetGraph() throws IOException {
        writeMcmeta(51);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":[{\"program\":\"minecraft:post/invert\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\"}]}";
        writeText(EFFECTS + "invert.json", effect);

        List<String> warnings = upgrade(52);

        assertThat(temp.resolve(EFFECTS + "invert.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("closed target graph"));
    }

    private static String invertEffect() {
        return "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"InverseAmount\",\"values\":[0.8]}]},"
                + "{\"program\":\"minecraft:post/blit\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\"}]}";
    }

    private Map<String, Object> pass(String effect, int index) throws IOException {
        Map<String, Object> parsed = Json.parseObject(readText(EFFECTS + effect + ".json"));
        return asMap(JsonAccess.array(parsed, "passes").get(index));
    }

    private static Map<String, Object> uniform(Map<String, Object> pass, String name) {
        for (Object value : JsonAccess.array(pass, "uniforms")) {
            Map<String, Object> uniform = asMap(value);
            if (name.equals(uniform.get("name"))) {
                return uniform;
            }
        }
        throw new AssertionError("missing uniform " + name);
    }

    private static List<?> values(Map<String, Object> pass, String name) {
        return (List<?>) uniform(pass, name).get("values");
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
