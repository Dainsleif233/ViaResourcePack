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
 * 目标格式已无消费者的旧资源必须删除：留着既不会生效，又会让作者误以为自定义仍然存在，
 * 其中无法编译或无法解码的一类还会直接让资源包加载失败。
 */
class ModernDeadResourceCleanupTest {

    private static final String CORE = "assets/minecraft/shaders/core/";

    @TempDir
    Path temp;

    @Test
    void removesTextShaderVariantsReplacedByCoreTextInFormat85() throws IOException {
        writeModernMcmeta(84, 0);
        for (String name : new String[] {"rendertype_text", "rendertype_text_intensity", "rendertype_text_see_through",
                "rendertype_text_intensity_see_through", "rendertype_text_background",
                "rendertype_text_background_see_through"}) {
            writeText(CORE + name + ".vsh", "#version 150\nvoid main() { gl_Position = vec4(0.0); }\n");
            writeText(CORE + name + ".fsh", "#version 150\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n");
        }
        writeText("assets/mypack/shaders/core/rendertype_text.fsh", "custom namespace");

        List<String> warnings = upgrade(85, 0);

        assertThat(temp.resolve(CORE + "rendertype_text.vsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_text.fsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_text_background_see_through.fsh")).doesNotExist();
        // 自定义命名空间里的同名文件不参与原版管线，原样保留。
        assertThat(readText("assets/mypack/shaders/core/rendertype_text.fsh")).isEqualTo("custom namespace");
        assertThat(warnings).anyMatch(w -> w.contains("Format 85 [" + CORE + "rendertype_text.fsh]")
                && w.contains("core/text"));
    }

    @Test
    void removesTextBackgroundStageDrawnByGlyphEffectsInFormat96() throws IOException {
        writeModernMcmeta(95, 0);
        writeText(CORE + "text_background.fsh", "#version 150\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n");

        List<String> warnings = upgrade(96, 0);

        assertThat(temp.resolve(CORE + "text_background.fsh")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 96 [" + CORE + "text_background.fsh]"));
    }

    @Test
    void removesShadersThatCannotCompileBecauseOfMojImportInFormat93() throws IOException {
        writeModernMcmeta(92, 0);
        writeText(CORE + "rendertype_solid.fsh", "#version 150\n#moj_import <fog.glsl>\nout vec4 fragColor;\n");
        writeText(CORE + "rendertype_cutout.fsh", "#version 150\nout vec4 fragColor;\n");
        writeText("assets/minecraft/shaders/include/custom.glsl", "// author helper\n#moj_import \"other.glsl\"\n");
        writeText("assets/mypack/shaders/core/mine.fsh", "#moj_import <fog.glsl>\n");

        List<String> warnings = upgrade(93, 0);

        assertThat(temp.resolve(CORE + "rendertype_solid.fsh")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/shaders/include/custom.glsl")).doesNotExist();
        // 93.0 起所有命名空间的着色器都走 ShaderC，自定义命名空间里带该指令的阶段同样无法编译。
        assertThat(temp.resolve("assets/mypack/shaders/core/mine.fsh")).doesNotExist();
        // 不含该指令的阶段不受影响。
        assertThat(readText(CORE + "rendertype_cutout.fsh")).isEqualTo("#version 150\nout vec4 fragColor;\n");
        assertThat(warnings).anyMatch(w -> w.contains("Format 93 [" + CORE + "rendertype_solid.fsh]")
                && w.contains("line 2") && w.contains("#moj_import"));
    }

    @Test
    void removesMapColorTintThatWouldRejectTheWholeItemDefinitionInFormat95() throws IOException {
        writeModernMcmeta(94, 0);
        String item = "assets/minecraft/items/filled_map.json";
        writeText(item, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/filled_map\","
                + "\"tints\":[{\"type\":\"minecraft:map_color\"},{\"type\":\"minecraft:dye\",\"index\":0}]}}");
        String untouched = "assets/minecraft/items/plain.json";
        writeText(untouched, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/plain\"}}");

        List<String> warnings = upgrade(95, 0);

        List<Object> tints = JsonAccess.array(JsonAccess.object(Json.parseObject(readText(item)), "model"), "tints");
        assertThat(tints).hasSize(1);
        assertThat(JsonAccess.string(JsonAccess.object(tints.get(0)), "type", "")).isEqualTo("minecraft:dye");
        assertThat(readText(untouched)).doesNotContain("tints");
        assertThat(warnings).anyMatch(w -> w.contains("95.0: removed 1 map_color tint entry from " + item));
    }

    @Test
    void removesAtlasesThatVanillaNoLongerRegisters() throws IOException {
        writeModernMcmeta(86, 0);
        writeText("assets/minecraft/atlases/beds.json", "{\"sources\":[]}");
        writeText("assets/minecraft/atlases/signs.json", "{\"sources\":[]}");
        writeText("assets/minecraft/atlases/blocks.json", "{\"sources\":[]}");

        upgrade(86, 1);
        assertThat(temp.resolve("assets/minecraft/atlases/beds.json")).doesNotExist();
        // 仍然注册的图集不受影响。
        assertThat(readText("assets/minecraft/atlases/blocks.json")).isEqualTo("{\"sources\":[]}");

        writeModernMcmeta(86, 1);
        writeText("assets/minecraft/atlases/signs.json", "{\"sources\":[]}");
        upgrade(87, 0);
        assertThat(temp.resolve("assets/minecraft/atlases/signs.json")).doesNotExist();

        writeModernMcmeta(88, 0);
        writeText("assets/minecraft/atlases/armor_trims.json", "{\"sources\":[]}");
        List<String> warnings = upgrade(89, 0);
        assertThat(temp.resolve("assets/minecraft/atlases/armor_trims.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("89.0: removed assets/minecraft/atlases/armor_trims.json"));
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

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
