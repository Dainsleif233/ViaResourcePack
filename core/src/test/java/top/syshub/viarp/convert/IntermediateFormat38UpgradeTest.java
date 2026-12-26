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

class IntermediateFormat38UpgradeTest {

    private static final String CORE = "assets/minecraft/shaders/core/";

    @TempDir
    Path temp;

    @Test
    void appendsMissingFogColorAndKeepsExistingUniforms() throws IOException {
        writeMcmeta(37);
        writeText(CORE + "rendertype_eyes.json",
                "{\"vertex\":\"minecraft:core/entity\",\"fragment\":\"minecraft:core/entity\",\"uniforms\":["
                        + "{\"name\":\"ModelViewMat\"},{\"name\":\"FogStart\"},{\"name\":\"FogEnd\"},{\"name\":\"FogShape\"}]}");

        List<String> warnings = upgrade(38);

        List<Object> uniforms = JsonAccess.array(readObject(CORE + "rendertype_eyes.json"), "uniforms");
        assertThat(uniformNames(uniforms)).containsExactly("ModelViewMat", "FogStart", "FogEnd", "FogShape", "FogColor");
        Map<String, Object> fogColor = uniform(uniforms, "FogColor");
        assertThat(JsonAccess.string(fogColor, "type", null)).isEqualTo("float");
        assertThat(JsonAccess.integer(fogColor, "count", -1)).isEqualTo(4);
        assertThat(JsonAccess.array(fogColor, "values")).hasSize(4);
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_eyes.json") && w.contains("FogColor"));
    }

    @Test
    void appendsBothFogUniformsToTheEmissiveProgram() throws IOException {
        writeMcmeta(37);
        writeText(CORE + "rendertype_entity_translucent_emissive.json",
                "{\"uniforms\":[{\"name\":\"FogStart\"},{\"name\":\"FogEnd\"}]}");

        List<String> warnings = upgrade(38);

        List<Object> uniforms = JsonAccess.array(readObject(CORE + "rendertype_entity_translucent_emissive.json"), "uniforms");
        assertThat(uniformNames(uniforms)).containsExactly("FogStart", "FogEnd", "FogColor", "FogShape");
        Map<String, Object> fogShape = uniform(uniforms, "FogShape");
        assertThat(JsonAccess.string(fogShape, "type", null)).isEqualTo("int");
        assertThat(JsonAccess.integer(fogShape, "count", -1)).isEqualTo(1);
        assertThat(warnings).anyMatch(w -> w.contains("FogColor and FogShape"));
    }

    @Test
    void keepsAuthorSuppliedFogColorAndWritesNothing() throws IOException {
        writeMcmeta(37);
        String content = "{\"uniforms\":[{\"name\":\"FogStart\"},{\"name\":\"FogEnd\"},"
                + "{\"name\":\"FogColor\",\"type\":\"float\",\"count\":4,\"values\":[1.0,0.5,0.25,1.0]},"
                + "{\"name\":\"FogShape\"}]}";
        writeText(CORE + "rendertype_eyes.json", content);

        List<String> warnings = upgrade(38);

        assertThat(warnings).noneMatch(w -> w.contains("rendertype_eyes.json"));
        assertThat(temp.resolve(CORE + "rendertype_eyes.json")).hasContent(content);
    }

    @Test
    void leavesCustomNamespaceAndUnlistedProgramsAlone() throws IOException {
        writeMcmeta(37);
        String custom = "{\"uniforms\":[{\"name\":\"FogStart\"}]}";
        writeText("assets/mypack/shaders/core/rendertype_eyes.json", custom);
        writeText(CORE + "rendertype_water_mask.json", custom);

        List<String> warnings = upgrade(38);

        assertThat(warnings).noneMatch(w -> w.contains("rendertype_eyes.json") || w.contains("rendertype_water_mask.json"));
        assertThat(temp.resolve("assets/mypack/shaders/core/rendertype_eyes.json")).hasContent(custom);
        assertThat(temp.resolve(CORE + "rendertype_water_mask.json")).hasContent(custom);
    }

    @Test
    void keepsUnparsableJsonAndWarns() throws IOException {
        writeMcmeta(37);
        writeText(CORE + "rendertype_eyes.json", "{");

        List<String> warnings = upgrade(38);

        assertThat(warnings).anyMatch(w -> w.contains("could not be safely parsed"));
        assertThat(temp.resolve(CORE + "rendertype_eyes.json")).hasContent("{");
    }

    @Test
    void warnsWhenTheUniformsArrayIsMissing() throws IOException {
        writeMcmeta(37);
        String content = "{\"vertex\":\"minecraft:core/entity\",\"fragment\":\"minecraft:core/entity\"}";
        writeText(CORE + "rendertype_eyes.json", content);

        List<String> warnings = upgrade(38);

        assertThat(warnings).anyMatch(w -> w.contains("no uniforms array"));
        assertThat(temp.resolve(CORE + "rendertype_eyes.json")).hasContent(content);
    }

    @Test
    void warnsWhenUniformsIsNotAnArray() throws IOException {
        writeMcmeta(37);
        String content = "{\"uniforms\":{\"name\":\"FogColor\"}}";
        writeText(CORE + "rendertype_eyes.json", content);

        List<String> warnings = upgrade(38);

        assertThat(warnings).anyMatch(w -> w.contains("uniforms is not an array"));
        assertThat(temp.resolve(CORE + "rendertype_eyes.json")).hasContent(content);
    }

    private Map<String, Object> readObject(String relative) throws IOException {
        return Json.parseObject(Files.readString(temp.resolve(relative), StandardCharsets.UTF_8));
    }

    private static List<String> uniformNames(List<Object> uniforms) {
        List<String> names = new ArrayList<String>();
        for (Object element : uniforms) {
            names.add(JsonAccess.string(JsonAccess.object(element), "name", ""));
        }
        return names;
    }

    private static Map<String, Object> uniform(List<Object> uniforms, String name) {
        for (Object element : uniforms) {
            Map<String, Object> uniform = JsonAccess.object(element);
            if (uniform != null && name.equals(JsonAccess.string(uniform, "name", null))) {
                return uniform;
            }
        }
        throw new AssertionError("missing uniform " + name);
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
