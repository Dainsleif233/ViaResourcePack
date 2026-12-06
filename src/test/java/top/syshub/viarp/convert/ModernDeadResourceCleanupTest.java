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
    void rewritesMojImportInsteadOfDeletingShadersInFormat93() throws IOException {
        writeModernMcmeta(92, 0);
        writeText(CORE + "block.vsh", "#version 330\n#moj_import <minecraft:fog.glsl>\nin vec3 Position;\n");
        writeText(CORE + "rendertype_cutout.fsh", "#version 150\nout vec4 fragColor;\n");
        writeText("assets/minecraft/shaders/include/custom.glsl", "// author helper\n#moj_import \"other.glsl\"\n");
        writeText("assets/mypack/shaders/core/mine.fsh", "#moj_import <fog.glsl>\n");

        List<String> warnings = upgrade(93, 0);

        // ShaderC 的原生包含指令保留文件：改名为 #include 后旧包仍能编译。
        assertThat(readText(CORE + "block.vsh"))
                .contains("#include <minecraft:fog.glsl>")
                .contains("layout(location = 0) in vec3 Position;");
        assertThat(readText("assets/minecraft/shaders/include/custom.glsl"))
                .isEqualTo("// author helper\n#include \"other.glsl\"\n");
        assertThat(readText("assets/mypack/shaders/core/mine.fsh")).isEqualTo("#include <fog.glsl>\n");
        // 自定义阶段没有原版接口可对照：保留并告警，而不是静默失败。
        assertThat(readText(CORE + "rendertype_cutout.fsh")).isEqualTo("#version 150\nout vec4 fragColor;\n");
        assertThat(warnings).anyMatch(w -> w.contains("Format 93 [" + CORE + "rendertype_cutout.fsh]")
                && w.contains("custom shader stage"));
    }

    @Test
    void replacesMapColorTintInPlaceSoLaterTintIndicesStayStableInFormat95() throws IOException {
        writeModernMcmeta(94, 0);
        String item = "assets/minecraft/items/filled_map.json";
        writeText(item, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/filled_map\","
                + "\"tints\":[{\"type\":\"minecraft:map_color\"},{\"type\":\"minecraft:dye\",\"index\":0}]}}");
        String untouched = "assets/minecraft/items/plain.json";
        writeText(untouched, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/plain\"}}");

        List<String> warnings = upgrade(95, 0);

        List<Object> tints = JsonAccess.array(JsonAccess.object(Json.parseObject(readText(item)), "model"), "tints");
        // tints 按下标对应 tintindex，删掉 map_color 会让 dye 前移，所以原位换成白色常量。
        assertThat(tints).hasSize(2);
        Map<String, Object> neutral = JsonAccess.object(tints.get(0));
        assertThat(JsonAccess.string(neutral, "type", "")).isEqualTo("minecraft:constant");
        assertThat(JsonAccess.integer(neutral, "value", 0)).isEqualTo(-1);
        assertThat(JsonAccess.string(JsonAccess.object(tints.get(1)), "type", "")).isEqualTo("minecraft:dye");
        assertThat(readText(untouched)).doesNotContain("tints");
        assertThat(warnings).anyMatch(w -> w.contains("95.0: replaced 1 map_color tint entry with a neutral constant in " + item));
    }

    @Test
    void removesOitOverridesWhoseCoefficientAbiWasRewrittenInFormat95() throws IOException {
        writeModernMcmeta(94, 0);
        String shaders = "assets/minecraft/shaders/";
        for (String name : new String[] {"include/oit.glsl", "include/oit_common.glsl", "include/oit_sample.glsl",
                "include/oit_depth_sample.glsl", "include/oit_add_transmittance.glsl", "core/oit_composite.fsh"}) {
            writeText(shaders + name, "#version 150\n");
        }
        writeText("assets/minecraft/shaders/include/oit_depth_bounds.glsl", "#version 150\n");
        writeText("assets/mypack/shaders/include/oit.glsl", "custom namespace");

        List<String> warnings = upgrade(95, 0);

        assertThat(temp.resolve("assets/minecraft/shaders/include/oit.glsl")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/shaders/core/oit_composite.fsh")).doesNotExist();
        // 95.0 未改动的深度边界库保持原样；自定义命名空间不参与原版管线。
        assertThat(temp.resolve("assets/minecraft/shaders/include/oit_depth_bounds.glsl")).exists();
        assertThat(readText("assets/mypack/shaders/include/oit.glsl")).isEqualTo("custom namespace");
        assertThat(warnings).anyMatch(w -> w.contains("Format 95 [assets/minecraft/shaders/include/oit.glsl]"));
    }

    @Test
    void cleansFilledMapMarkingsAfterTheLayerRetiresInFormat95() throws IOException {
        writeModernMcmeta(94, 0);
        String texture = "assets/minecraft/textures/item/filled_map_markings.png";
        String model = "assets/minecraft/models/item/filled_map.json";
        writeText(texture, "png");
        writeText(texture + ".mcmeta", "{}");
        writeText(model, "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\"}}");

        List<String> warnings = upgrade(95, 0);

        assertThat(temp.resolve(texture)).doesNotExist();
        assertThat(temp.resolve(texture + ".mcmeta")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 95 [" + texture + "]"));

        // 作者模型仍引用 markings、包又没自带贴图：去掉悬空层，其余纹理保留。
        writeModernMcmeta(94, 0);
        writeText(model, "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\","
                + "\"layer1\":\"item/filled_map_markings\"}}");
        warnings = upgrade(95, 0);

        assertThat(readText(model)).doesNotContain("filled_map_markings").contains("item/filled_map");
        assertThat(warnings).anyMatch(w -> w.contains("Format 95 [" + model + "]"));

        // 作者自带模型和贴图时两者都保留。
        writeModernMcmeta(94, 0);
        writeText(texture, "png");
        writeText(model, "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\","
                + "\"layer1\":\"item/filled_map_markings\"}}");
        upgrade(95, 0);
        assertThat(temp.resolve(texture)).exists();
        assertThat(readText(model)).contains("filled_map_markings");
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
