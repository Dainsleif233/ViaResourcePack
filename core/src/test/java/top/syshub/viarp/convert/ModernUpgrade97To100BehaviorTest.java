package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 85–100 的行为测试：只通过 ResourcePackUpgrader 公共入口升级真实资源包，检查落盘产物。
 * 每个场景从紧邻的前一个发行格式出发，只验证对应的一个迁移节点。
 */
class ModernUpgrade97To100BehaviorTest extends PackUpgradeFixture {

    private static final String VANILLA = "assets/minecraft/";
    private static final String SHADERS = VANILLA + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String MODELS = VANILLA + "models/";
    private static final String TEXTURES = VANILLA + "textures/";
    private static final String LANG = VANILLA + "lang/en_us.json";

    @Test
    void removesRetiredVanillaTextShaderVariantsAt85() throws IOException {
        writePack(84);
        String[] variants = {
                "rendertype_text", "rendertype_text_intensity", "rendertype_text_see_through",
                "rendertype_text_intensity_see_through", "rendertype_text_background",
                "rendertype_text_background_see_through"
        };
        for (String variant : variants) {
            writeText(CORE + variant + ".vsh", "#version 150\nvoid main() { gl_Position = vec4(0.0); }\n");
            writeText(CORE + variant + ".fsh", "#version 150\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n");
        }
        String custom = "custom namespace";
        writeText("assets/mypack/shaders/core/rendertype_text.fsh", custom);

        List<String> warnings = upgrade(85);

        for (String variant : variants) {
            assertThat(exists(CORE + variant + ".vsh")).isFalse();
            assertThat(exists(CORE + variant + ".fsh")).isFalse();
        }
        assertThat(readText("assets/mypack/shaders/core/rendertype_text.fsh")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesBedsAtlasAt86Point1() throws IOException {
        writePack(86, 0);
        writeText(VANILLA + "atlases/beds.json", "{\"sources\":[]}");
        String blocks = "{\"sources\":[\"minecraft:blocks\"]}";
        writeText(VANILLA + "atlases/blocks.json", blocks);
        String custom = "{\"sources\":[\"mypack:beds\"]}";
        writeText("assets/mypack/atlases/beds.json", custom);

        List<String> warnings = upgrade(86, 1);

        assertThat(exists(VANILLA + "atlases/beds.json")).isFalse();
        assertThat(readText(VANILLA + "atlases/blocks.json")).isEqualTo(blocks);
        assertThat(readText("assets/mypack/atlases/beds.json")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesSignsAtlasAt87() throws IOException {
        writePack(86, 1);
        writeText(VANILLA + "atlases/signs.json", "{\"sources\":[]}");
        String blocks = "{\"sources\":[\"minecraft:blocks\"]}";
        writeText(VANILLA + "atlases/blocks.json", blocks);

        List<String> warnings = upgrade(87);

        assertThat(exists(VANILLA + "atlases/signs.json")).isFalse();
        assertThat(readText(VANILLA + "atlases/blocks.json")).isEqualTo(blocks);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesArmorTrimsAtlasAt89() throws IOException {
        writePack(88);
        writeText(VANILLA + "atlases/armor_trims.json", "{\"sources\":[]}");
        String blocks = "{\"sources\":[\"minecraft:blocks\"]}";
        writeText(VANILLA + "atlases/blocks.json", blocks);

        List<String> warnings = upgrade(89);

        assertThat(exists(VANILLA + "atlases/armor_trims.json")).isFalse();
        assertThat(readText(VANILLA + "atlases/blocks.json")).isEqualTo(blocks);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void rewritesMojImportAndRemovesUnmappableStageAt93() throws IOException {
        writePack(92);
        writeText(CORE + "block.vsh", "#version 330\n#moj_import <minecraft:fog.glsl>\nin vec3 Position;\n");
        String customInclude = "// author helper\n#moj_import \"other.glsl\"\n";
        writeText(INCLUDE + "custom.glsl", customInclude);
        String customShader = "#moj_import <fog.glsl>\n";
        writeText("assets/mypack/shaders/core/mine.fsh", customShader);
        writeText(CORE + "rendertype_cutout.fsh", "#version 150\nout vec4 fragColor;\n");

        List<String> warnings = upgrade(93);

        assertThat(readText(CORE + "block.vsh"))
                .contains("#include <minecraft:fog.glsl>")
                .contains("layout(location = 0) in vec3 Position;");
        assertThat(readText(INCLUDE + "custom.glsl"))
                .isEqualTo("// author helper\n#include \"other.glsl\"\n");
        assertThat(readText("assets/mypack/shaders/core/mine.fsh"))
                .isEqualTo("#include <fog.glsl>\n");
        assertThat(exists(CORE + "rendertype_cutout.fsh")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void replacesMapColorTintInPlaceAt95() throws IOException {
        writePack(94);
        String item = VANILLA + "items/filled_map.json";
        writeText(item, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/filled_map\","
                + "\"tints\":[{\"type\":\"minecraft:map_color\"},{\"type\":\"minecraft:dye\",\"index\":0}]}}");
        String untouched = VANILLA + "items/plain.json";
        writeText(untouched, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/plain\"}}");

        List<String> warnings = upgrade(95);

        Map<String, Object> model = JsonAccess.object(readJson(item), "model");
        List<Object> tints = JsonAccess.array(model, "tints");
        assertThat(tints).hasSize(2);
        Map<String, Object> first = JsonAccess.object(tints.get(0));
        assertThat(JsonAccess.string(first, "type", "")).isEqualTo("minecraft:constant");
        assertThat(JsonAccess.integer(first, "value", 0)).isEqualTo(-1);
        assertThat(JsonAccess.string(JsonAccess.object(tints.get(1)), "type", "")).isEqualTo("minecraft:dye");
        assertThat(JsonAccess.integer(JsonAccess.object(tints.get(1)), "index", -1)).isEqualTo(0);
        assertThat(readText(untouched)).doesNotContain("tints");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesRetiredOitIncludesAt95() throws IOException {
        writePack(94);
        String[] files = {
                "include/oit.glsl", "include/oit_common.glsl", "include/oit_sample.glsl",
                "include/oit_depth_sample.glsl", "include/oit_add_transmittance.glsl",
                "core/oit_composite.fsh"
        };
        for (String file : files) {
            writeText(SHADERS + file, "#version 150\n");
        }
        String bounds = "#version 150\n// depth bounds remain\n";
        writeText(SHADERS + "include/oit_depth_bounds.glsl", bounds);
        String custom = "custom namespace";
        writeText("assets/mypack/shaders/include/oit.glsl", custom);

        List<String> warnings = upgrade(95);

        for (String file : files) {
            assertThat(exists(SHADERS + file)).isFalse();
        }
        assertThat(readText(SHADERS + "include/oit_depth_bounds.glsl")).isEqualTo(bounds);
        assertThat(readText("assets/mypack/shaders/include/oit.glsl")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesUnreferencedFilledMapMarkingsTextureAt95() throws IOException {
        writePack(94);
        String texture = TEXTURES + "item/filled_map_markings.png";
        String model = MODELS + "item/filled_map.json";
        writePng(texture, 2, 2);
        writeText(texture + ".mcmeta", "{}");
        writeText(model, "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\"}}");

        List<String> warnings = upgrade(95);

        assertThat(exists(texture)).isFalse();
        assertThat(exists(texture + ".mcmeta")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void stripsDanglingFilledMapMarkingsLayerAt95() throws IOException {
        writePack(94);
        String model = MODELS + "item/filled_map.json";
        writeText(model, "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\","
                + "\"layer1\":\"item/filled_map_markings\"}}");

        List<String> warnings = upgrade(95);

        String migrated = readText(model);
        assertThat(migrated).doesNotContain("filled_map_markings").contains("item/filled_map");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void keepsAuthorProvidedFilledMapMarkingsAt95() throws IOException {
        writePack(94);
        String texture = TEXTURES + "item/filled_map_markings.png";
        String model = MODELS + "item/filled_map.json";
        writePng(texture, 4, 3);
        writeText(model, "{\"parent\":\"item/generated\",\"textures\":{\"layer0\":\"item/filled_map\","
                + "\"layer1\":\"item/filled_map_markings\"}}");

        upgrade(95);

        assertThat(exists(texture)).isTrue();
        assertThat(readPng(texture).getWidth()).isEqualTo(4);
        assertThat(readPng(texture).getHeight()).isEqualTo(3);
        assertThat(readText(model)).contains("item/filled_map_markings").contains("item/filled_map");
    }

    @Test
    void removesTextBackgroundStageAt96() throws IOException {
        writePack(95);
        writeText(CORE + "text_background.fsh", "#version 150\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n");
        String custom = "custom namespace";
        writeText("assets/mypack/shaders/core/text_background.fsh", custom);

        List<String> warnings = upgrade(96);

        assertThat(exists(CORE + "text_background.fsh")).isFalse();
        assertThat(readText("assets/mypack/shaders/core/text_background.fsh")).isEqualTo(custom);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void renamesExplorerMapsWithTheirResourcesAt97() throws IOException {
        writePack(96);
        writeText(VANILLA + "items/jungle_explorer_map.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/jungle_explorer_map\"}}");
        writeText(MODELS + "item/jungle_explorer_map.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/jungle_temple_map\"}}");
        writePng(TEXTURES + "item/jungle_temple_map.png", 2, 3);
        writeText(TEXTURES + "item/jungle_temple_map.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writeText(LANG, "{\"item.minecraft.jungle_explorer_map\":\"Jungle Explorer Map\"}");
        writeText(VANILLA + "items/ocean_explorer_map.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/ocean_explorer_map\"}}");
        writeText(MODELS + "item/ocean_explorer_map.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ocean_monument_map\"}}");

        upgrade(97);

        assertThat(readText(VANILLA + "items/jungle_pyramid_map.json"))
                .contains("minecraft:item/jungle_pyramid_map");
        assertThat(readText(MODELS + "item/jungle_pyramid_map.json"))
                .contains("minecraft:item/jungle_pyramid_map");
        assertThat(exists(TEXTURES + "item/jungle_pyramid_map.png")).isTrue();
        assertThat(readPng(TEXTURES + "item/jungle_pyramid_map.png").getWidth()).isEqualTo(2);
        assertThat(readPng(TEXTURES + "item/jungle_pyramid_map.png").getHeight()).isEqualTo(3);
        assertThat(exists(TEXTURES + "item/jungle_pyramid_map.png.mcmeta")).isTrue();
        assertThat(readJson(LANG)).containsEntry("item.minecraft.jungle_pyramid_map", "Jungle Explorer Map");
        assertThat(readText(VANILLA + "items/ocean_monument_map.json"))
                .contains("minecraft:item/ocean_monument_map");
        assertThat(readText(MODELS + "item/ocean_monument_map.json"))
                .contains("minecraft:item/ocean_monument_map");
        assertThat(exists(TEXTURES + "item/ocean_monument_map.png")).isFalse();
    }

    @Test
    void keepsAdaptedExplorerMapDestinationAt97() throws IOException {
        writePack(96);
        String oldModel = MODELS + "item/ocean_explorer_map.json";
        String adaptedModel = MODELS + "item/ocean_monument_map.json";
        writeText(oldModel,
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ocean_monument_map\"}}");
        String adapted = "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ocean_monument_map\"},\"display\":{}}";
        writeText(adaptedModel, adapted);

        List<String> warnings = upgrade(97);

        assertThat(readText(adaptedModel)).isEqualTo(adapted);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesEquivalentDepthBinDeclarationsWhileKeepingCrlfAt98() throws IOException {
        writePack(97, 1);
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, "#include <minecraft:projection.glsl>\r\n"
                + "// The number of depth bins is 8.\r\n"
                + "const int OIT_NUMBER_OF_DEPTH_BINS = OIT_COEFF_COUNT;\r\n"
                + "#define OIT_NUMBER_OF_DEPTH_BINS 8\r\n"
                + "float toAbsorbance(float transmittance) {\r\n"
                + "    return transmittance;\r\n"
                + "}\r\n");

        upgrade(98);

        assertThat(readText(file)).isEqualTo("#include <minecraft:projection.glsl>\r\n"
                + "// The number of depth bins is 8.\r\n"
                + "float toAbsorbance(float transmittance) {\r\n"
                + "    return transmittance;\r\n"
                + "}\r\n");
    }

    @Test
    void removesLocalDepthBinDeclarationWithCustomValueAt98() throws IOException {
        writePack(97, 1);
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, "const int OIT_NUMBER_OF_DEPTH_BINS = 4;\n"
                + "float toAbsorbance(float transmittance) {\n    return transmittance;\n}\n");

        List<String> warnings = upgrade(98);

        assertThat(readText(file)).isEqualTo("float toAbsorbance(float transmittance) {\n"
                + "    return transmittance;\n}\n");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesOverridesUsingRetiredOitCoefficientAbiAt98() throws IOException {
        writePack(97, 1);
        String add = INCLUDE + "oit_add_transmittance.glsl";
        writeText(add, "layout(location = 0) out vec4 coeff[OIT_COEFF_ATTACHMENT_COUNT];\n\n"
                + "void addTransmittance(float transmittance) {\n"
                + "    float coefficients[OIT_COEFF_COUNT];\n}\n");
        String sample = INCLUDE + "oit_sample.glsl";
        String sampleText = "uniform sampler2D Coeff0;\n#if OIT_COEFF_COUNT > 4\n"
                + "uniform sampler2D Coeff1;\n#endif\n";
        writeText(sample, sampleText);
        String custom = "assets/mypack/shaders/include/oit_sample.glsl";
        writeText(custom, sampleText);

        List<String> warnings = upgrade(98);

        assertThat(exists(add)).isFalse();
        assertThat(exists(sample)).isFalse();
        assertThat(readText(custom)).isEqualTo(sampleText);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void keepsAlreadyMigratedAndCommentOnlyOitIncludesAt98() throws IOException {
        writePack(97, 1);
        String sample = INCLUDE + "oit_sample.glsl";
        String sampleText = "uniform sampler2D Bins0;\n"
                + "#if OIT_TRANSMITTANCE_TARGET_COUNT > 1\nuniform sampler2D Bins1;\n#endif\n";
        writeText(sample, sampleText);
        String depth = INCLUDE + "oit_depth_sample.glsl";
        String depthText = "float binCenter(int index) {\n"
                + "    return (float(index) + 0.5) / float(OIT_NUMBER_OF_DEPTH_BINS);\n}\n";
        writeText(depth, depthText);
        String commentOnly = INCLUDE + "oit.glsl";
        String commentText = "// 97.1 used OIT_COEFF_COUNT coefficients and the Coeff0 sampler.\n"
                + "float sampleTransmittance() {\n    return 1.0;\n}\n";
        writeText(commentOnly, commentText);

        upgrade(98);

        assertThat(readText(sample)).isEqualTo(sampleText);
        assertThat(readText(depth)).isEqualTo(depthText);
        assertThat(readText(commentOnly)).isEqualTo(commentText);
    }

    @Test
    void removesOverrideThatOnlyDeclaredDepthBinCountAt98() throws IOException {
        writePack(97, 1);
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, "// keep the vanilla helpers\nconst int OIT_NUMBER_OF_DEPTH_BINS = OIT_COEFF_COUNT;\n");

        List<String> warnings = upgrade(98);

        assertThat(exists(file)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void rewritesScreenquadReferencesWhenOverrideMissingAt99() throws IOException {
        writePack(98);
        writeText(VANILLA + "post_effect/blur.json",
                "{\"passes\":[{\"vertex_shader\":\"minecraft:core/screenquad\",\"fragment_shader\":\"minecraft:post/blur\"}]}");
        writeText(VANILLA + "post_effect/second.json",
                "{\"passes\":[{\"vertex_shader\":\"core/screenquad\",\"fragment_shader\":\"minecraft:post/second\"}]}");

        upgrade(99);

        Map<String, Object> blur = readJson(VANILLA + "post_effect/blur.json");
        Map<String, Object> blurPass = JsonAccess.object(JsonAccess.array(blur, "passes").get(0));
        assertThat(JsonAccess.string(blurPass, "vertex_shader", "")).isEqualTo("minecraft:core/screentriangle");
        Map<String, Object> second = readJson(VANILLA + "post_effect/second.json");
        Map<String, Object> secondPass = JsonAccess.object(JsonAccess.array(second, "passes").get(0));
        assertThat(JsonAccess.string(secondPass, "vertex_shader", "")).isEqualTo("minecraft:core/screentriangle");
        assertThat(exists(CORE + "screenquad.vsh")).isFalse();
    }

    @Test
    void keepsReferencedScreenquadOverrideAt99() throws IOException {
        writePack(98);
        String override = "#version 330\n";
        writeText(CORE + "screenquad.vsh", override);
        writeText(VANILLA + "post_effect/blur.json",
                "{\"passes\":[{\"vertex_shader\":\"minecraft:core/screenquad\",\"fragment_shader\":\"minecraft:post/blur\"}]}");

        upgrade(99);

        assertThat(readText(CORE + "screenquad.vsh")).isEqualTo(override);
        assertThat(readText(VANILLA + "post_effect/blur.json")).contains("minecraft:core/screenquad");
    }

    @Test
    void removesUnreferencedScreenquadOverrideAt99() throws IOException {
        writePack(98);
        writeText(CORE + "screenquad.vsh", "#version 330\n");

        List<String> warnings = upgrade(99);

        assertThat(exists(CORE + "screenquad.vsh")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void addsExplicitDepthToOitIncludesAt99() throws IOException {
        writePack(98);
        String add = INCLUDE + "oit_add_transmittance.glsl";
        writeText(add, "#ifndef MINECRAFT_OIT_ADD_TRANSMITTANCE_GLSL\n"
                + "#define MINECRAFT_OIT_ADD_TRANSMITTANCE_GLSL\n\n"
                + "void addTransmittance(float transmittance) {\n"
                + "    float depthBinIndexF = normalizeDepth(gl_FragCoord.z) * 10.0;\n"
                + "    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
                + "    gl_FragDepth = gl_FragCoord.z;\n"
                + "    #endif\n}\n\n#endif\n");
        String sample = INCLUDE + "oit_sample.glsl";
        writeText(sample, "#ifdef OIT_ACCUMULATE\n"
                + "vec4 sampleColorForAccumulation(vec4 color) {\n"
                + "    float transmittance = 1.0 - color.a;\n"
                + "    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
                + "    gl_FragDepth = gl_FragCoord.z;\n"
                + "    #endif\n"
                + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), transmittance);\n"
                + "    return vec4(color.rgb * color.a, color.a) * sampledTransmittance;\n"
                + "}\n#endif\n");

        upgrade(99);

        assertThat(readText(add))
                .contains("void addTransmittance(float transmittance, float deviceDepth) {")
                .contains("normalizeDepth(deviceDepth)")
                .contains("gl_FragDepth = deviceDepth;")
                .doesNotContain("gl_FragCoord.z");
        String migrated = readText(sample);
        assertThat(migrated)
                .contains("vec4 sampleColorForAccumulation(vec4 color, float deviceDepth) {")
                .contains("gl_FragDepth = deviceDepth;")
                .contains("normalizeDepth(deviceDepth)")
                .contains("vec4 sampleColorForAccumulation(vec4 color) {\n"
                        + "    return sampleColorForAccumulation(color, gl_FragCoord.z);\n}");
        assertThat(migrated.indexOf("sampleColorForAccumulation(vec4 color) {\n    return"))
                .isLessThan(migrated.lastIndexOf("#endif"));
    }

    @Test
    void rewritesSingleArgumentTransmittanceCallsRespectingAuthorOverloadsAt99() throws IOException {
        writePack(98);
        writeText(CORE + "custom.fsh", "#version 330\nvoid main() {\n    addTransmittance(1.0 - alpha);\n}\n");
        writeText("assets/mypack/shaders/core/custom.fsh", "void main() {\n    addTransmittance(0.5);\n}\n");
        String author = "void addTransmittance(float value) {\n}\nvoid main() {\n    addTransmittance(0.5);\n}\n";
        writeText(CORE + "author.fsh", author);

        upgrade(99);

        assertThat(readText(CORE + "custom.fsh")).contains("addTransmittance(1.0 - alpha, gl_FragCoord.z);");
        assertThat(readText("assets/mypack/shaders/core/custom.fsh"))
                .contains("addTransmittance(0.5, gl_FragCoord.z);");
        assertThat(readText(CORE + "author.fsh")).isEqualTo(author);
    }

    @Test
    void removesRetiredGuiSpritesAndParticleDefinitionAt100() throws IOException {
        writePack(99);
        String gui = TEXTURES + "gui/sprites/";
        writePng(gui + "friends/loading.png", 2, 2);
        writeText(gui + "friends/loading.png.mcmeta", "{}");
        writePng(gui + "friends/remove.png", 2, 2);
        writePng(gui + "pause_menu/social_interactions.png", 2, 2);
        writePng(gui + "toast/social_interactions.png", 2, 2);
        writeText(gui + "friends/button.png.mcmeta", "{}");
        writePng(gui + "friends/button.png", 2, 2);
        writePng(gui + "friends/background.png", 2, 2);
        writePng(gui + "widget/loading.png", 2, 2);
        String particles = VANILLA + "particles/";
        writeText(particles + "item_snowball.json", "{\"textures\":[\"item/snowball\"]}");
        String freezing = "{\"textures\":[\"freezing\"]}";
        writeText(particles + "freezing.json", freezing);

        List<String> warnings = upgrade(100);

        assertThat(exists(gui + "friends/loading.png")).isFalse();
        assertThat(exists(gui + "friends/loading.png.mcmeta")).isFalse();
        assertThat(exists(gui + "friends/remove.png")).isFalse();
        assertThat(exists(gui + "pause_menu/social_interactions.png")).isFalse();
        assertThat(exists(gui + "toast/social_interactions.png")).isFalse();
        assertThat(exists(gui + "friends/button.png")).isTrue();
        assertThat(exists(gui + "friends/button.png.mcmeta")).isTrue();
        assertThat(exists(gui + "friends/background.png")).isTrue();
        assertThat(exists(gui + "widget/loading.png")).isTrue();
        assertThat(exists(particles + "item_snowball.json")).isFalse();
        assertThat(readText(particles + "freezing.json")).isEqualTo(freezing);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void leavesCustomNamespaceRetiredNamesAloneAt100() throws IOException {
        writePack(99);
        String particle = "assets/mypack/particles/item_snowball.json";
        String sprite = "assets/mypack/textures/gui/sprites/friends/loading.png";
        writeText(particle, "{\"textures\":[\"item/snowball\"]}");
        writePng(sprite, 2, 2);

        upgrade(100);

        assertThat(exists(particle)).isTrue();
        assertThat(exists(sprite)).isTrue();
    }
}
