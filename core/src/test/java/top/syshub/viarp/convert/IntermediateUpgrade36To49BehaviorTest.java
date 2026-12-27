package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 36–49 的行为测试：只通过 ResourcePackUpgrader.upgrade 进入，只检查真实落盘产物。
 */
class IntermediateUpgrade36To49BehaviorTest extends PackUpgradeFixture {

    private static final String MC = "assets/minecraft/";
    private static final String CORE = MC + "shaders/core/";
    private static final String POST = MC + "shaders/post/";
    private static final String POST_EFFECT = MC + "post_effect/";
    private static final String PROGRAM = MC + "shaders/program/";
    private static final String ITEM_MODELS = MC + "models/item/";
    private static final String GUI = MC + "textures/gui/sprites/";
    private static final int SLOT_BACKGROUND = 0xFF8B8B8B;

    // ------------------------------------------------------------------ 36

    @Test
    void format36NamespacesBareCoreProgramIdsWithoutTouchingCustomShaders() throws IOException {
        writePack(35);
        writeText(CORE + "rendertype_text.json", "{\"vertex\":\"rendertype_text\",\"fragment\":\"rendertype_text\","
                + "\"samplers\":[{\"name\":\"Sampler0\"}],\"uniforms\":[]}");
        writeText(CORE + "rendertype_custom.json", "{\"vertex\":\"custom:core/foo\",\"fragment\":\"rendertype_custom\"}");
        String alreadyNamespaced = "{\"vertex\":\"minecraft:core/rendertype_gui\",\"fragment\":\"minecraft:core/rendertype_gui\"}";
        writeText(CORE + "rendertype_gui.json", alreadyNamespaced);
        String customCore = "{\"vertex\":\"rendertype_text\",\"fragment\":\"rendertype_text\"}";
        String customPost = "{\"passes\":[{\"name\":\"box_blur\",\"output\":\"minecraft:main\"}]}";
        String customProgram = "{\"vertex\":\"blur\",\"fragment\":\"box_blur\"}";
        writeText("assets/custom_pack/shaders/core/rendertype_text.json", customCore);
        writeText("assets/custom_pack/shaders/post/blur.json", customPost);
        writeText("assets/custom_pack/shaders/program/box_blur.json", customProgram);

        upgrade(36);

        Map<String, Object> program = json(CORE + "rendertype_text.json");
        assertThat(program.get("vertex")).isEqualTo("minecraft:core/rendertype_text");
        assertThat(program.get("fragment")).isEqualTo("minecraft:core/rendertype_text");
        assertThat(map(list(program.get("samplers")).get(0)).get("name")).isEqualTo("Sampler0");
        Map<String, Object> customRef = json(CORE + "rendertype_custom.json");
        assertThat(customRef.get("vertex")).isEqualTo("custom:core/foo");
        assertThat(customRef.get("fragment")).isEqualTo("minecraft:core/rendertype_custom");
        assertThat(readText(CORE + "rendertype_gui.json")).isEqualTo(alreadyNamespaced);
        assertThat(readText("assets/custom_pack/shaders/core/rendertype_text.json")).isEqualTo(customCore);
        assertThat(readText("assets/custom_pack/shaders/post/blur.json")).isEqualTo(customPost);
        assertThat(readText("assets/custom_pack/shaders/program/box_blur.json")).isEqualTo(customProgram);
    }

    @Test
    void format36MergesEntityAndTerrainCoreProgramsWithAlphaCutoffDefines() throws IOException {
        writePack(35);
        writeText(CORE + "rendertype_entity_cutout.json", "{\"vertex\":\"rendertype_entity_cutout\","
                + "\"fragment\":\"rendertype_entity_cutout\",\"samplers\":[{\"name\":\"Sampler0\"}]}");
        writeText(CORE + "rendertype_cutout_mipped.json", "{\"vertex\":\"rendertype_cutout_mipped\","
                + "\"fragment\":\"rendertype_cutout_mipped\"}");

        upgrade(36);

        Map<String, Object> cutout = json(CORE + "rendertype_entity_cutout.json");
        assertThat(cutout.get("vertex")).isEqualTo("minecraft:core/entity");
        assertThat(cutout.get("fragment")).isEqualTo("minecraft:core/entity");
        assertThat(map(map(cutout.get("defines")).get("values")).get("ALPHA_CUTOUT")).isEqualTo("0.1");
        assertThat(map(list(cutout.get("samplers")).get(0)).get("name")).isEqualTo("Sampler0");
        Map<String, Object> mipped = json(CORE + "rendertype_cutout_mipped.json");
        assertThat(mipped.get("vertex")).isEqualTo("minecraft:core/terrain");
        assertThat(mipped.get("fragment")).isEqualTo("minecraft:core/terrain");
        assertThat(map(map(mipped.get("defines")).get("values")).get("ALPHA_CUTOUT")).isEqualTo("0.5");
    }

    @Test
    void format36FillsMissingMergedFlagsAndPreservesAuthorDefines() throws IOException {
        writePack(35);
        writeText(CORE + "rendertype_eyes.json", "{\"vertex\":\"rendertype_eyes\",\"fragment\":\"rendertype_eyes\","
                + "\"defines\":{\"flags\":[\"CUSTOM\"]}}");
        writeText(CORE + "rendertype_breeze_wind.json", "{\"vertex\":\"rendertype_breeze_wind\","
                + "\"fragment\":\"rendertype_breeze_wind\",\"defines\":{\"values\":{\"ALPHA_CUTOUT\":\"0.33\"},"
                + "\"flags\":[\"AUTHOR\"]}}");

        upgrade(36);

        Map<String, Object> eyes = json(CORE + "rendertype_eyes.json");
        assertThat(eyes.get("vertex")).isEqualTo("minecraft:core/entity");
        assertThat(eyes.get("fragment")).isEqualTo("minecraft:core/entity");
        assertThat(strings(map(eyes.get("defines")).get("flags")))
                .contains("CUSTOM", "EMISSIVE", "NO_OVERLAY", "NO_CARDINAL_LIGHTING");
        Map<String, Object> breeze = json(CORE + "rendertype_breeze_wind.json");
        assertThat(breeze.get("vertex")).isEqualTo("minecraft:core/entity");
        Map<String, Object> breezeDefines = map(breeze.get("defines"));
        assertThat(map(breezeDefines.get("values")).get("ALPHA_CUTOUT")).isEqualTo("0.33");
        assertThat(strings(breezeDefines.get("flags"))).contains("AUTHOR", "APPLY_TEXTURE_MATRIX",
                "NO_CARDINAL_LIGHTING", "NO_OVERLAY");
    }

    @Test
    void format36MovesAndRewritesLegacyAndExistingPostChains() throws IOException {
        writePack(35);
        writeText(POST + "blur.json", "{\"targets\":{\"swap\":{}},\"passes\":[{\"name\":\"box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],\"output\":\"swap\","
                + "\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[1.0,0.0]}]}]}");
        writeText(POST + "custom.json", "{\"passes\":[{\"program\":\"custom:my_prog\",\"output\":\"minecraft:main\"}]}");
        writeText(POST_EFFECT + "creeper.json", "{\"passes\":[{\"name\":\"creeper\",\"output\":\"minecraft:main\"}]}");

        upgrade(36);

        assertThat(exists(POST + "blur.json")).isFalse();
        Map<String, Object> blur = json(POST_EFFECT + "blur.json");
        Map<String, Object> pass = map(list(blur.get("passes")).get(0));
        assertThat(pass.get("program")).isEqualTo("minecraft:post/box_blur");
        assertThat(pass).doesNotContainKey("name");
        assertThat(map(list(pass.get("inputs")).get(0)).get("sampler_name")).isEqualTo("In");
        assertThat(pass.get("output")).isEqualTo("swap");
        assertThat(map(list(pass.get("uniforms")).get(0)).get("name")).isEqualTo("BlurDir");
        assertThat(exists(POST + "custom.json")).isFalse();
        assertThat(map(list(json(POST_EFFECT + "custom.json").get("passes")).get(0)).get("program"))
                .isEqualTo("custom:my_prog");
        Map<String, Object> creeper = map(list(json(POST_EFFECT + "creeper.json").get("passes")).get(0));
        assertThat(creeper.get("program")).isEqualTo("minecraft:post/creeper");
        assertThat(creeper).doesNotContainKey("name");
        assertThat(exists(POST + "creeper.json")).isFalse();
    }

    @Test
    void format36RemovesLegacyChainsWithExistingCounterpartOrNoPasses() throws IOException {
        writePack(35);
        writeText(POST + "invert.json", "{\"passes\":[{\"name\":\"invert\",\"output\":\"minecraft:main\"}]}");
        String own = "{\"passes\":[{\"program\":\"minecraft:post/invert\",\"output\":\"minecraft:main\"}]}";
        writeText(POST_EFFECT + "invert.json", own);
        writeText(POST + "empty.json", "{\"targets\":{\"swap\":{}}}");
        String modernEmpty = "{\"targets\":{\"swap\":{}}}";
        writeText(POST_EFFECT + "empty.json", modernEmpty);

        upgrade(36);

        assertThat(exists(POST + "invert.json")).isFalse();
        assertThat(readText(POST_EFFECT + "invert.json")).isEqualTo(own);
        assertThat(exists(POST + "empty.json")).isFalse();
        assertThat(readText(POST_EFFECT + "empty.json")).isEqualTo(modernEmpty);
    }

    @Test
    void format36MovesProgramDirectoryAndRewritesStageProgramIdsAndRetiredKeys() throws IOException {
        writePack(35);
        writeText(PROGRAM + "box_blur.json", "{\"vertex\":\"blur\",\"fragment\":\"box_blur\","
                + "\"attributes\":[\"Position\"],\"blend\":{\"func\":\"add\",\"srcrgb\":\"one\","
                + "\"dstrgb\":\"zero\"},\"samplers\":[{\"name\":\"InSampler\"}]}");
        writeText(PROGRAM + "box_blur.fsh", "void main() {}\n");
        writeText(PROGRAM + "entity_outline_box_blur.json", "{\"vertex\":\"blur\","
                + "\"fragment\":\"entity_outline_box_blur\",\"blend\":{\"func\":\"add\",\"srcrgb\":\"one\","
                + "\"dstrgb\":\"zero\"}}");

        upgrade(36);

        assertThat(exists(PROGRAM + "box_blur.json")).isFalse();
        assertThat(exists(PROGRAM + "box_blur.fsh")).isFalse();
        Map<String, Object> stage = json(POST + "box_blur.json");
        assertThat(stage.get("vertex")).isEqualTo("minecraft:post/blur");
        assertThat(stage.get("fragment")).isEqualTo("minecraft:post/box_blur");
        assertThat(stage).doesNotContainKeys("attributes", "blend");
        assertThat(map(list(stage.get("samplers")).get(0)).get("name")).isEqualTo("InSampler");
        assertThat(readText(POST + "box_blur.fsh")).isEqualTo("void main() {}\n");
        Map<String, Object> outline = json(POST + "entity_outline_box_blur.json");
        assertThat(outline.get("vertex")).isEqualTo("minecraft:post/blur");
        assertThat(outline.get("fragment")).isEqualTo("minecraft:post/entity_outline_box_blur");
        assertThat(map(outline.get("blend")).get("srcrgb")).isEqualTo("one");
    }

    @Test
    void format36RemovesRetiredDefinitionsAndDeadStagesButKeepsLiveOverrides() throws IOException {
        writePack(35);
        writeText(CORE + "rendertype_entity_glint_direct.json", "{\"vertex\":\"rendertype_entity_glint_direct\","
                + "\"fragment\":\"rendertype_entity_glint_direct\"}");
        writeText(CORE + "rendertype_entity_glint_direct.fsh", "void main() {}\n");
        writeText(CORE + "rendertype_entity_translucent_cull.json", "{\"vertex\":\"rendertype_entity_translucent_cull\","
                + "\"fragment\":\"rendertype_entity_translucent_cull\"}");
        writeText(CORE + "rendertype_entity_cutout.fsh", "void main() {}\n");
        writeText(CORE + "lightmap.vsh", "void main() {}\n");
        writeText(CORE + "rendertype_end_gateway.vsh", "void main() {}\n");
        writeText(CORE + "rendertype_end_gateway.fsh", "void main() {}\n");
        writeText(CORE + "rendertype_text.fsh", "void main() {}\n");
        writeText(CORE + "foo.fsh", "void main() {}\n");

        upgrade(36);

        assertThat(exists(CORE + "rendertype_entity_glint_direct.json")).isFalse();
        assertThat(exists(CORE + "rendertype_entity_glint_direct.fsh")).isFalse();
        assertThat(exists(CORE + "rendertype_entity_translucent_cull.json")).isFalse();
        assertThat(exists(CORE + "rendertype_entity_cutout.fsh")).isFalse();
        assertThat(exists(CORE + "lightmap.vsh")).isFalse();
        assertThat(exists(CORE + "rendertype_end_gateway.vsh")).isFalse();
        assertThat(exists(CORE + "rendertype_end_gateway.fsh")).isFalse();
        assertThat(exists(CORE + "rendertype_text.fsh")).isTrue();
        assertThat(exists(CORE + "foo.fsh")).isTrue();
    }

    // ------------------------------------------------------------------ 37

    @Test
    void format37MovesArmorTrimsAndEquipmentTexturesWithSidecarsAcrossNamespaces() throws IOException {
        writePack(36);
        writeBytes(MC + "textures/trims/models/armor/coast.png", new byte[] { 1, 2, 3 });
        writeText(MC + "textures/trims/models/armor/coast.png.mcmeta", "{\"animation\":{}}");
        writeBytes(MC + "textures/trims/models/armor/coast_leggings.png", new byte[] { 4, 5, 6 });
        writeBytes("assets/mypack/textures/trims/models/armor/royal.png", new byte[] { 7, 8, 9 });
        writeBytes("assets/mypack/textures/trims/models/armor/royal_leggings.png", new byte[] { 10, 11, 12 });
        writeText("assets/mypack/textures/trims/models/armor/royal_leggings.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeBytes(MC + "textures/models/armor/turtle_layer_1.png", new byte[] { 13 });
        writeBytes(MC + "textures/entity/horse/armor/horse_armor_iron.png", new byte[] { 14 });
        writeBytes(MC + "textures/entity/llama/decor/trader_llama.png", new byte[] { 15 });
        writeBytes(MC + "textures/entity/llama/decor/red.png", new byte[] { 16 });

        upgrade(37);

        assertThat(exists(MC + "textures/trims/models/armor/coast.png")).isFalse();
        assertThat(exists(MC + "textures/trims/models/armor/coast.png.mcmeta")).isFalse();
        assertThat(exists(MC + "textures/trims/models/armor/coast_leggings.png")).isFalse();
        assertThat(exists("assets/mypack/textures/trims/models/armor/royal.png")).isFalse();
        assertThat(exists("assets/mypack/textures/trims/models/armor/royal_leggings.png")).isFalse();
        assertThat(exists("assets/mypack/textures/trims/models/armor/royal_leggings.png.mcmeta")).isFalse();
        assertThat(readBytes(MC + "textures/trims/entity/humanoid/coast.png")).isEqualTo(new byte[] { 1, 2, 3 });
        assertThat(readText(MC + "textures/trims/entity/humanoid/coast.png.mcmeta")).isEqualTo("{\"animation\":{}}");
        assertThat(readBytes(MC + "textures/trims/entity/humanoid_leggings/coast.png")).isEqualTo(new byte[] { 4, 5, 6 });
        assertThat(readBytes("assets/mypack/textures/trims/entity/humanoid/royal.png")).isEqualTo(new byte[] { 7, 8, 9 });
        assertThat(readBytes("assets/mypack/textures/trims/entity/humanoid_leggings/royal.png"))
                .isEqualTo(new byte[] { 10, 11, 12 });
        assertThat(readText("assets/mypack/textures/trims/entity/humanoid_leggings/royal.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":true}}");
        assertThat(exists(MC + "textures/entity/equipment/humanoid/turtle_scute.png")).isTrue();
        assertThat(exists(MC + "textures/entity/equipment/humanoid/turtle.png")).isFalse();
        assertThat(exists(MC + "textures/models/armor/turtle_layer_1.png")).isFalse();
        assertThat(readBytes(MC + "textures/entity/equipment/horse_body/iron.png")).isEqualTo(new byte[] { 14 });
        assertThat(exists(MC + "textures/entity/horse/armor/horse_armor_iron.png")).isFalse();
        assertThat(readBytes(MC + "textures/entity/equipment/llama_body/trader_llama.png")).isEqualTo(new byte[] { 15 });
        assertThat(readBytes(MC + "textures/entity/equipment/llama_body/red.png")).isEqualTo(new byte[] { 16 });
        assertThat(exists(MC + "textures/entity/llama/decor/trader_llama.png")).isFalse();
        assertThat(exists(MC + "textures/entity/llama/decor/red.png")).isFalse();
    }

    @Test
    void format37KeepsAuthoredTargetEquipmentTexturesAndDeletesObsoleteSources() throws IOException {
        writePack(36);
        writeBytes(MC + "textures/trims/models/armor/dune.png", new byte[] { 1, 1 });
        writeBytes(MC + "textures/trims/entity/humanoid/dune.png", new byte[] { 2, 2 });
        writeBytes(MC + "textures/models/armor/iron_layer_1.png", new byte[] { 3 });
        writeBytes(MC + "textures/entity/equipment/humanoid/iron.png", new byte[] { 4 });

        List<String> warnings = upgrade(37);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(MC + "textures/trims/models/armor/dune.png")).isFalse();
        assertThat(readBytes(MC + "textures/trims/entity/humanoid/dune.png")).isEqualTo(new byte[] { 2, 2 });
        assertThat(exists(MC + "textures/models/armor/iron_layer_1.png")).isFalse();
        assertThat(readBytes(MC + "textures/entity/equipment/humanoid/iron.png")).isEqualTo(new byte[] { 4 });
    }

    @Test
    void format37RewritesArmorTrimsAtlasLegacyEntriesAndKeepsModernEntries() throws IOException {
        writePack(36);
        writeText(MC + "atlases/armor_trims.json", "{\"sources\":[{\"type\":\"paletted_permutations\",\"textures\":["
                + "\"trims/models/armor/coast\","
                + "\"minecraft:trims/models/armor/coast_leggings\","
                + "\"mypack:trims/models/armor/royal\","
                + "\"trims/models/armor/sentry\","
                + "\"minecraft:trims/entity/humanoid/wayfinder\"],"
                + "\"palette_key\":\"trims/color_palettes/trim_palette\","
                + "\"permutations\":{\"quartz\":\"trims/color_palettes/quartz\"}}]}");

        upgrade(37);

        Map<String, Object> source = map(list(json(MC + "atlases/armor_trims.json").get("sources")).get(0));
        assertThat(strings(source.get("textures"))).containsExactly(
                "trims/entity/humanoid/coast",
                "minecraft:trims/entity/humanoid_leggings/coast",
                "mypack:trims/entity/humanoid/royal",
                "trims/entity/humanoid/sentry",
                "minecraft:trims/entity/humanoid/wayfinder");
        assertThat(source.get("palette_key")).isEqualTo("trims/color_palettes/trim_palette");
        assertThat(map(source.get("permutations")).get("quartz")).isEqualTo("trims/color_palettes/quartz");
    }

    // ------------------------------------------------------------------ 38

    @Test
    void format38AppendsMissingFogUniformsToAffectedCorePrograms() throws IOException {
        writePack(37);
        writeText(CORE + "rendertype_eyes.json", "{\"vertex\":\"minecraft:core/entity\",\"fragment\":\"minecraft:core/entity\","
                + "\"uniforms\":[{\"name\":\"ModelViewMat\"},{\"name\":\"FogStart\"},{\"name\":\"FogEnd\"},{\"name\":\"FogShape\"}]}");
        writeText(CORE + "rendertype_entity_translucent_emissive.json",
                "{\"uniforms\":[{\"name\":\"FogStart\"},{\"name\":\"FogEnd\"}]}");
        writeText(CORE + "rendertype_beacon_beam.json", "{\"uniforms\":[]}");

        upgrade(38);

        List<Object> eyes = list(json(CORE + "rendertype_eyes.json").get("uniforms"));
        assertThat(uniformNames(eyes)).containsExactly("ModelViewMat", "FogStart", "FogEnd", "FogShape", "FogColor");
        Map<String, Object> fogColor = uniform(eyes, "FogColor");
        assertThat(fogColor.get("type")).isEqualTo("float");
        assertThat(((Number) fogColor.get("count")).intValue()).isEqualTo(4);
        assertThat(list(fogColor.get("values"))).hasSize(4);
        List<Object> emissive = list(json(CORE + "rendertype_entity_translucent_emissive.json").get("uniforms"));
        assertThat(uniformNames(emissive)).containsExactly("FogStart", "FogEnd", "FogColor", "FogShape");
        Map<String, Object> fogShape = uniform(emissive, "FogShape");
        assertThat(fogShape.get("type")).isEqualTo("int");
        assertThat(((Number) fogShape.get("count")).intValue()).isEqualTo(1);
        assertThat(list(fogShape.get("values"))).hasSize(1);
        List<Object> beacon = list(json(CORE + "rendertype_beacon_beam.json").get("uniforms"));
        assertThat(uniformNames(beacon)).containsExactly("FogShape");
        assertThat(uniform(beacon, "FogShape").get("type")).isEqualTo("int");
    }

    @Test
    void format38KeepsAuthoredFogUniformsAndUnlistedOrCustomProgramsUntouched() throws IOException {
        writePack(37);
        String authored = "{\"uniforms\":[{\"name\":\"FogStart\"},{\"name\":\"FogEnd\"},"
                + "{\"name\":\"FogColor\",\"type\":\"float\",\"count\":4,\"values\":[1.0,0.5,0.25,1.0]},"
                + "{\"name\":\"FogShape\",\"type\":\"int\",\"count\":1,\"values\":[2]}]}";
        writeText(CORE + "rendertype_eyes.json", authored);
        String colorOnly = "{\"uniforms\":[{\"name\":\"FogColor\",\"type\":\"float\",\"count\":4,\"values\":[0.2,0.3,0.4,1.0]}]}";
        writeText(CORE + "rendertype_energy_swirl.json", colorOnly);
        String unlisted = "{\"uniforms\":[{\"name\":\"FogStart\"}]}";
        writeText(CORE + "rendertype_water_mask.json", unlisted);
        writeText("assets/mypack/shaders/core/rendertype_eyes.json", unlisted);

        upgrade(38);

        assertThat(readText(CORE + "rendertype_eyes.json")).isEqualTo(authored);
        assertThat(readText(CORE + "rendertype_energy_swirl.json")).isEqualTo(colorOnly);
        assertThat(readText(CORE + "rendertype_water_mask.json")).isEqualTo(unlisted);
        assertThat(readText("assets/mypack/shaders/core/rendertype_eyes.json")).isEqualTo(unlisted);
    }

    @Test
    void format38PreservesMalformedOrNonArrayUniformsAndWarns() throws IOException {
        writePack(37);
        String broken = "{";
        String missing = "{\"vertex\":\"minecraft:core/entity\",\"fragment\":\"minecraft:core/entity\"}";
        String nonArray = "{\"uniforms\":{\"name\":\"FogColor\"}}";
        writeText(CORE + "rendertype_eyes.json", broken);
        writeText(CORE + "rendertype_breeze_wind.json", missing);
        writeText(CORE + "rendertype_lightning.json", nonArray);

        List<String> warnings = upgrade(38);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(CORE + "rendertype_eyes.json")).isEqualTo(broken);
        assertThat(readText(CORE + "rendertype_breeze_wind.json")).isEqualTo(missing);
        assertThat(readText(CORE + "rendertype_lightning.json")).isEqualTo(nonArray);
    }

    // ------------------------------------------------------------------ 39

    @Test
    void format39RewritesBothUnlitTorchParentsAndLeavesOtherModelsAlone() throws IOException {
        writePack(38);
        writeText(MC + "models/block/redstone_torch_off.json", "{\"parent\":\"minecraft:block/template_redstone_torch\"}");
        writeText(MC + "models/block/redstone_wall_torch_off.json",
                "{\"parent\":\"minecraft:block/template_redstone_torch_wall\"}");
        writeText(MC + "models/block/redstone_torch.json", "{\"parent\":\"minecraft:block/template_redstone_torch\"}");
        String custom = "{\"parent\":\"minecraft:block/template_redstone_torch\"}";
        writeText("assets/custom_pack/models/block/redstone_torch_off.json", custom);

        upgrade(39);

        assertThat(json(MC + "models/block/redstone_torch_off.json").get("parent"))
                .isEqualTo("minecraft:block/template_torch_unlit");
        assertThat(json(MC + "models/block/redstone_wall_torch_off.json").get("parent"))
                .isEqualTo("minecraft:block/template_torch_wall_unlit");
        assertThat(json(MC + "models/block/redstone_torch.json").get("parent"))
                .isEqualTo("minecraft:block/template_redstone_torch");
        assertThat(readText("assets/custom_pack/models/block/redstone_torch_off.json")).isEqualTo(custom);
    }

    @Test
    void format39PreservesMalformedTorchModelAndWarns() throws IOException {
        writePack(38);
        String broken = "{\"parent\":";
        writeText(MC + "models/block/redstone_torch_off.json", broken);
        String adapted = "{\"parent\":\"minecraft:block/template_torch_unlit\"}";
        writeText(MC + "models/block/redstone_wall_torch_off.json", adapted);

        List<String> warnings = upgrade(39);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(MC + "models/block/redstone_torch_off.json")).isEqualTo(broken);
        assertThat(readText(MC + "models/block/redstone_wall_torch_off.json")).isEqualTo(adapted);
    }

    // ------------------------------------------------------------------ 43

    @Test
    void format43MovesEmptySlotSpritesWithSidecarsAndKeepsAuthoredTargets() throws IOException {
        writePack(42);
        writePng(MC + "textures/item/empty_slot_sword.png", solid(16, 16, 0xFFFF0000));
        writeText(MC + "textures/item/empty_slot_sword.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writePng(MC + "textures/item/empty_slot_axe.png", solid(16, 16, 0xFFFF0000));
        writePng(GUI + "container/slot/axe.png", solid(16, 16, 0xFF00FF00));

        upgrade(43);

        assertThat(exists(GUI + "container/slot/sword.png")).isTrue();
        assertThat(readText(GUI + "container/slot/sword.png.mcmeta")).isEqualTo("{\"animation\":{\"frametime\":2}}");
        assertThat(exists(MC + "textures/item/empty_slot_sword.png")).isFalse();
        assertThat(exists(MC + "textures/item/empty_slot_sword.png.mcmeta")).isFalse();
        assertThat(readPng(GUI + "container/slot/axe.png").getRGB(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(exists(MC + "textures/item/empty_slot_axe.png")).isFalse();
    }

    @Test
    void format43SplitsCompositeSlotSheetsIntoIconsAndDropsBackgroundOnlySheets() throws IOException {
        writePack(42);
        BufferedImage merged = solid(16, 16, SLOT_BACKGROUND);
        merged.setRGB(3, 4, 0xFFFF0000);
        merged.setRGB(5, 6, 0xFF0000FF);
        writePng(GUI + "container/loom/banner_slot.png", merged);
        BufferedImage fullSlot = solid(18, 18, SLOT_BACKGROUND);
        fullSlot.setRGB(1 + 7, 1 + 8, 0xFF00FF00);
        writePng(GUI + "container/horse/saddle_slot.png", fullSlot);
        writePng(GUI + "container/horse/armor_slot.png", solid(18, 18, SLOT_BACKGROUND));

        upgrade(43);

        BufferedImage icon = readPng(GUI + "container/slot/banner.png");
        assertThat(icon.getWidth()).isEqualTo(16);
        assertThat(icon.getHeight()).isEqualTo(16);
        assertThat(icon.getRGB(3, 4)).isEqualTo(0xFFFF0000);
        assertThat(icon.getRGB(5, 6)).isEqualTo(0xFF0000FF);
        assertThat(icon.getRGB(0, 0)).isEqualTo(0);
        assertThat(exists(GUI + "container/loom/banner_slot.png")).isFalse();
        BufferedImage saddle = readPng(GUI + "container/slot/saddle.png");
        assertThat(saddle.getWidth()).isEqualTo(16);
        assertThat(saddle.getHeight()).isEqualTo(16);
        assertThat(saddle.getRGB(7, 8)).isEqualTo(0xFF00FF00);
        assertThat(saddle.getRGB(0, 0)).isEqualTo(0);
        assertThat(exists(GUI + "container/horse/saddle_slot.png")).isFalse();
        assertThat(exists(GUI + "container/slot/horse_armor.png")).isFalse();
        assertThat(exists(GUI + "container/horse/armor_slot.png")).isFalse();
    }

    @Test
    void format43KeepsAuthoredSlotIconAndDropsCompositeSheet() throws IOException {
        writePack(42);
        BufferedImage merged = solid(16, 16, SLOT_BACKGROUND);
        merged.setRGB(1, 1, 0xFFFF0000);
        writePng(GUI + "container/loom/dye_slot.png", merged);
        writePng(GUI + "container/slot/dye.png", solid(16, 16, 0xFF00FF00));

        upgrade(43);

        assertThat(readPng(GUI + "container/slot/dye.png").getRGB(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(exists(GUI + "container/loom/dye_slot.png")).isFalse();
    }

    @Test
    void format43RestoresStretchScalingOnlyWhenNineSliceSidecarIsMissing() throws IOException {
        writePack(42);
        writePng(GUI + "toast/system.png", solid(160, 32, 0xFFFF0000));
        writePng(GUI + "advancements/box_obtained.png", solid(64, 64, 0xFFFF0000));
        String nineSlice = "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":160,\"height\":32,\"border\":3}}}";
        writePng(GUI + "toast/tutorial.png", solid(160, 32, 0xFFFF0000));
        writeText(GUI + "toast/tutorial.png.mcmeta", nineSlice);

        upgrade(43);

        assertThat(scaling(GUI + "toast/system.png.mcmeta").get("type")).isEqualTo("stretch");
        assertThat(scaling(GUI + "advancements/box_obtained.png.mcmeta").get("type")).isEqualTo("stretch");
        assertThat(readText(GUI + "toast/tutorial.png.mcmeta")).isEqualTo(nineSlice);
        assertThat(exists(GUI + "toast/system.png")).isTrue();
    }

    @Test
    void format43RewritesCreakingHeartPropertiesAndScalesTrimPredicatesWithCustomIsolation() throws IOException {
        writePack(42);
        writeText(MC + "blockstates/creaking_heart.json", "{\"variants\":{"
                + "\"axis=x,creaking=active\":{\"model\":\"minecraft:block/creaking_heart_active_horizontal\"},"
                + "\"axis=x,creaking=disabled\":{\"model\":\"minecraft:block/creaking_heart_horizontal\"},"
                + "\"axis=y,creaking=dormant\":{\"model\":\"minecraft:block/creaking_heart_active\"}},"
                + "\"multipart\":[{\"when\":{\"OR\":[{\"creaking\":\"active\"},{\"axis\":\"y\"}]},"
                + "\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}}]}");
        writeText(ITEM_MODELS + "iron_chestplate.json", "{\"overrides\":["
                + "{\"predicate\":{\"trim_type\":0.1},\"model\":\"minecraft:item/iron_chestplate_quartz_trim\"},"
                + "{\"predicate\":{\"trim_type\":1.0},\"model\":\"minecraft:item/iron_chestplate_amethyst_trim\"},"
                + "{\"predicate\":{\"custom_model_data\":7},\"model\":\"minecraft:item/custom\"}]}");
        String customBlockstate = "{\"variants\":{\"axis=x,creaking=active\":{\"model\":\"custom:block/x\"}}}";
        String customModel = "{\"overrides\":[{\"predicate\":{\"trim_type\":0.1},\"model\":\"custom:item/x\"}]}";
        writeText("assets/custom_pack/blockstates/creaking_heart.json", customBlockstate);
        writeText("assets/custom_pack/models/item/iron_chestplate.json", customModel);
        writePng("assets/custom_pack/textures/gui/sprites/container/loom/banner_slot.png", solid(16, 16, 0xFFFF0000));

        upgrade(43);

        Map<String, Object> state = json(MC + "blockstates/creaking_heart.json");
        Map<String, Object> variants = map(state.get("variants"));
        assertThat(variants).containsKeys("active=true,axis=x", "active=false,axis=x", "active=true,axis=y");
        assertThat(variants.keySet()).noneMatch(key -> key.contains("creaking="));
        Map<String, Object> when = map(map(list(state.get("multipart")).get(0)).get("when"));
        List<Object> or = list(when.get("OR"));
        assertThat(map(or.get(0)).get("active")).isEqualTo("true");
        assertThat(map(or.get(1)).get("axis")).isEqualTo("y");
        List<Object> overrides = list(json(ITEM_MODELS + "iron_chestplate.json").get("overrides"));
        assertThat(number(map(map(overrides.get(0)).get("predicate")), "trim_type")).isCloseTo(0.01f, within(0.0001f));
        assertThat(number(map(map(overrides.get(1)).get("predicate")), "trim_type")).isCloseTo(0.1f, within(0.0001f));
        assertThat(((Number) map(map(overrides.get(2)).get("predicate")).get("custom_model_data")).intValue()).isEqualTo(7);
        assertThat(readText("assets/custom_pack/blockstates/creaking_heart.json")).isEqualTo(customBlockstate);
        assertThat(readText("assets/custom_pack/models/item/iron_chestplate.json")).isEqualTo(customModel);
        assertThat(exists("assets/custom_pack/textures/gui/sprites/container/loom/banner_slot.png")).isTrue();
    }

    // ------------------------------------------------------------------ 44

    @Test
    void format44RenamesBrokenElytraAssetsToModernName() throws IOException {
        writePack(43);
        writeBytes(MC + "textures/item/broken_elytra.png", new byte[] { 1, 2, 3 });
        writeText(MC + "textures/item/broken_elytra.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeText(ITEM_MODELS + "broken_elytra.json", "{\"parent\":\"item/generated\"}");

        upgrade(44);

        assertThat(readBytes(MC + "textures/item/elytra_broken.png")).isEqualTo(new byte[] { 1, 2, 3 });
        assertThat(readText(MC + "textures/item/elytra_broken.png.mcmeta")).isEqualTo("{\"texture\":{\"blur\":true}}");
        assertThat(json(ITEM_MODELS + "elytra_broken.json").get("parent")).isEqualTo("item/generated");
        assertThat(exists(MC + "textures/item/broken_elytra.png")).isFalse();
        assertThat(exists(MC + "textures/item/broken_elytra.png.mcmeta")).isFalse();
        assertThat(exists(ITEM_MODELS + "broken_elytra.json")).isFalse();
    }

    @Test
    void format44KeepsAuthoredBrokenElytraTargetOnCollisionAndDeletesOld() throws IOException {
        writePack(43);
        writeBytes(MC + "textures/item/broken_elytra.png", new byte[] { 1, 2, 3 });
        writeText(MC + "textures/item/broken_elytra.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeBytes(MC + "textures/item/elytra_broken.png", new byte[] { 9, 9, 9 });

        List<String> warnings = upgrade(44);

        assertThat(warnings).isNotEmpty();
        assertThat(readBytes(MC + "textures/item/elytra_broken.png")).isEqualTo(new byte[] { 9, 9, 9 });
        assertThat(exists(MC + "textures/item/broken_elytra.png")).isFalse();
        assertThat(exists(MC + "textures/item/broken_elytra.png.mcmeta")).isFalse();
    }

    @Test
    void format44StripsBuiltinEntityParentButKeepsGeneratedModels() throws IOException {
        writePack(43);
        writeText(ITEM_MODELS + "chest.json", "{\"parent\":\"builtin/entity\",\"textures\":{\"particle\":\"block/oak_planks\"},"
                + "\"display\":{\"gui\":{\"rotation\":[30,45,0]}}}");
        String generated = "{\"parent\":\"builtin/generated\"}";
        writeText(ITEM_MODELS + "generated.json", generated);

        List<String> warnings = upgrade(44);

        assertThat(warnings).isNotEmpty();
        Map<String, Object> chest = json(ITEM_MODELS + "chest.json");
        assertThat(chest).doesNotContainKey("parent");
        assertThat(map(chest.get("textures")).get("particle")).isEqualTo("block/oak_planks");
        assertThat(map(map(chest.get("display")).get("gui"))).containsKey("rotation");
        assertThat(readText(ITEM_MODELS + "generated.json")).isEqualTo(generated);
    }

    @Test
    void format44MovesEquipmentDefinitionsAndPreservesAuthoredTargetOnCollision() throws IOException {
        writePack(43);
        String leather = "{\"layers\":{\"humanoid\":[{\"texture\":\"minecraft:leather\"}]}}";
        writeText(MC + "models/equipment/leather.json", leather);
        String oldCopper = "{\"layers\":{\"humanoid\":[{\"texture\":\"minecraft:copper\"}]}}";
        String modernCopper = "{\"layers\":{\"humanoid\":[{\"texture\":\"custom:copper\"}]}}";
        writeText(MC + "models/equipment/copper.json", oldCopper);
        writeText(MC + "equipment/copper.json", modernCopper);

        upgrade(44);

        assertThat(exists(MC + "equipment/leather.json")).isTrue();
        assertThat(readText(MC + "equipment/leather.json")).isEqualTo(leather);
        assertThat(exists(MC + "models/equipment/leather.json")).isFalse();
        assertThat(readText(MC + "equipment/copper.json")).isEqualTo(modernCopper);
        assertThat(exists(MC + "models/equipment/copper.json")).isFalse();
    }

    @Test
    void format44RenamesDarkerTrimModelsRewritesOverridesAndKeepsAuthoredTarget() throws IOException {
        writePack(43);
        String darker = "{\"parent\":\"item/generated\",\"textures\":{\"layer1\":\"minecraft:trims/items/boots_trim_iron_darker\"}}";
        writeText(ITEM_MODELS + "iron_boots_iron_darker_trim.json", darker);
        writeText(ITEM_MODELS + "iron_boots.json", "{\"parent\":\"item/generated\",\"overrides\":[{\"predicate\":{\"trim_type\":0.02},"
                + "\"model\":\"minecraft:item/iron_boots_iron_darker_trim\"}]}");
        writeText(ITEM_MODELS + "diamond_boots_diamond_darker_trim.json", "{\"parent\":\"item/generated\"}");
        String modern = "{\"parent\":\"item/generated\",\"textures\":{\"layer1\":\"custom:trim\"}}";
        writeText(ITEM_MODELS + "diamond_boots_diamond_trim.json", modern);

        upgrade(44);

        assertThat(exists(ITEM_MODELS + "iron_boots_iron_trim.json")).isTrue();
        assertThat(json(ITEM_MODELS + "iron_boots_iron_trim.json").get("parent")).isEqualTo("item/generated");
        assertThat(map(json(ITEM_MODELS + "iron_boots_iron_trim.json").get("textures")).get("layer1"))
                .isEqualTo("minecraft:trims/items/boots_trim_iron_darker");
        assertThat(exists(ITEM_MODELS + "iron_boots_iron_darker_trim.json")).isFalse();
        Map<String, Object> override = map(list(json(ITEM_MODELS + "iron_boots.json").get("overrides")).get(0));
        assertThat(override.get("model")).isEqualTo("minecraft:item/iron_boots_iron_trim");
        assertThat(exists(ITEM_MODELS + "diamond_boots_diamond_darker_trim.json")).isFalse();
        assertThat(readText(ITEM_MODELS + "diamond_boots_diamond_trim.json")).isEqualTo(modern);
    }

    @Test
    void format44WritesItemsEntrypointsForPlainAndLegacyPredicatesAndKeepsAuthorEntries() throws IOException {
        writePack(43);
        writeText(ITEM_MODELS + "stone.json", "{\"parent\":\"block/stone\"}");
        String author = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"custom:item/stone\"}}";
        writeText(MC + "items/stone.json", author);
        writeText(ITEM_MODELS + "bow.json", "{\"parent\":\"item/generated\",\"overrides\":["
                + "{\"predicate\":{\"pulling\":1},\"model\":\"item/bow_pulling_0\"},"
                + "{\"predicate\":{\"pulling\":1,\"pull\":0.65},\"model\":\"item/bow_pulling_1\"}]}");
        writeText(ITEM_MODELS + "fishing_rod.json", "{\"parent\":\"item/handheld\",\"overrides\":["
                + "{\"predicate\":{\"cast\":1},\"model\":\"item/fishing_rod_cast\"}]}");
        String crossbow = "{\"parent\":\"item/generated\",\"overrides\":["
                + "{\"predicate\":{\"pulling\":1},\"model\":\"item/crossbow_pulling_0\"},"
                + "{\"predicate\":{\"charged\":1},\"model\":\"item/crossbow_arrow\"}]}";
        writeText(ITEM_MODELS + "crossbow.json", crossbow);
        String customModel = "{\"parent\":\"custom:block/thing\"}";
        writeText("assets/custom_pack/models/item/thing.json", customModel);

        List<String> warnings = upgrade(44);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(MC + "items/stone.json")).isTrue();
        assertThat(readText(MC + "items/stone.json")).isEqualTo(author);
        Map<String, Object> bow = map(json(MC + "items/bow.json").get("model"));
        assertThat(bow.get("type")).isEqualTo("minecraft:condition");
        assertThat(bow.get("property")).isEqualTo("minecraft:using_item");
        assertThat(map(bow.get("on_false")).get("model")).isEqualTo("minecraft:item/bow");
        Map<String, Object> pull = map(bow.get("on_true"));
        assertThat(pull.get("type")).isEqualTo("minecraft:range_dispatch");
        assertThat(pull.get("property")).isEqualTo("minecraft:use_duration");
        assertThat(map(pull.get("fallback")).get("model")).isEqualTo("minecraft:item/bow_pulling_0");
        Map<String, Object> pullEntry = map(list(pull.get("entries")).get(0));
        assertThat(((Number) pullEntry.get("threshold")).intValue()).isEqualTo(13);
        assertThat(map(pullEntry.get("model")).get("model")).isEqualTo("minecraft:item/bow_pulling_1");
        Map<String, Object> rod = map(json(MC + "items/fishing_rod.json").get("model"));
        assertThat(rod.get("type")).isEqualTo("minecraft:condition");
        assertThat(rod.get("property")).isEqualTo("minecraft:fishing_rod/cast");
        assertThat(map(rod.get("on_false")).get("model")).isEqualTo("minecraft:item/fishing_rod");
        assertThat(map(rod.get("on_true")).get("model")).isEqualTo("minecraft:item/fishing_rod_cast");
        assertThat(exists(MC + "items/crossbow.json")).isFalse();
        assertThat(readText(ITEM_MODELS + "crossbow.json")).isEqualTo(crossbow);
        assertThat(readText("assets/custom_pack/models/item/thing.json")).isEqualTo(customModel);
        assertThat(exists("assets/custom_pack/items/thing.json")).isFalse();
    }

    // ------------------------------------------------------------------ 45

    @Test
    void format45SanitizesAnimationAndVillagerMetadataAcrossNamespaces() throws IOException {
        writePack(44);
        writeText(MC + "textures/block/stone.png.mcmeta",
                "{\"animation\":{\"width\":-1,\"height\":-1,\"frametime\":3,\"interpolate\":true}}");
        writeText(MC + "textures/block/lava.png.mcmeta",
                "{\"animation\":{\"frames\":[0,-1,null,[1],\"x\",{\"index\":2,\"time\":5},{\"index\":-1},{\"index\":1,\"time\":0}]}}");
        writeText(MC + "textures/entity/villager/villager.png.mcmeta", "{\"villager\":{\"hat\":\"huge\"}}");
        writeText("assets/custom_pack/textures/block/stone.png.mcmeta", "{\"animation\":{\"width\":-1}}");
        writeText(MC + "textures/block/dirt.png.mcmeta", "{\"animation\":5}");

        upgrade(45);

        Map<String, Object> stone = map(json(MC + "textures/block/stone.png.mcmeta").get("animation"));
        assertThat(stone).doesNotContainKeys("width", "height");
        assertThat(((Number) stone.get("frametime")).intValue()).isEqualTo(3);
        assertThat(stone.get("interpolate")).isEqualTo(Boolean.TRUE);
        List<Object> frames = list(map(json(MC + "textures/block/lava.png.mcmeta").get("animation")).get("frames"));
        assertThat(frames).hasSize(3);
        assertThat(((Number) frames.get(0)).longValue()).isZero();
        Map<String, Object> second = map(frames.get(1));
        assertThat(((Number) second.get("index")).intValue()).isEqualTo(2);
        assertThat(((Number) second.get("time")).intValue()).isEqualTo(5);
        Map<String, Object> third = map(frames.get(2));
        assertThat(((Number) third.get("index")).intValue()).isEqualTo(1);
        assertThat(third).doesNotContainKey("time");
        assertThat(map(json(MC + "textures/entity/villager/villager.png.mcmeta").get("villager")).get("hat"))
                .isEqualTo("none");
        assertThat(map(json("assets/custom_pack/textures/block/stone.png.mcmeta").get("animation")))
                .doesNotContainKey("width");
        assertThat(json(MC + "textures/block/dirt.png.mcmeta")).doesNotContainKey("animation");
    }

    @Test
    void format45LeavesValidAnimationVillagerAndTextureMetadataUntouched() throws IOException {
        writePack(44);
        String content = "{\"animation\":{\"width\":16,\"height\":16,\"frametime\":2,\"frames\":[0,{\"index\":1,\"time\":3}]},"
                + "\"villager\":{\"hat\":\"full\"},\"texture\":{\"blur\":true,\"clamp\":true}}";
        writeText(MC + "textures/entity/villager/villager.png.mcmeta", content);

        upgrade(45);

        assertThat(readText(MC + "textures/entity/villager/villager.png.mcmeta")).isEqualTo(content);
    }

    @Test
    void format45RewritesLegacyItemConditionPropertiesIncludingNestedAndCustomModels() throws IOException {
        writePack(44);
        writeText(MC + "items/chest.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:xmas\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/christmas\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/normal\"}}}");
        writeText(MC + "items/shield.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:shift_down\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/shield_blocking\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/shield\"}}}");
        writeText(MC + "items/compass.json", "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:display_context\","
                + "\"cases\":[{\"when\":[\"gui\"],\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:shift_down\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/a\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/b\"}}}]}}");
        writeText("assets/custom_pack/items/widget.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:xmas\","
                + "\"on_true\":{\"type\":\"minecraft:model\",\"model\":\"custom_pack:item/a\"},"
                + "\"on_false\":{\"type\":\"minecraft:model\",\"model\":\"custom_pack:item/b\"}}}");

        upgrade(45);

        Map<String, Object> xmas = map(json(MC + "items/chest.json").get("model"));
        assertThat(xmas.get("type")).isEqualTo("minecraft:select");
        assertThat(xmas.get("property")).isEqualTo("minecraft:local_time");
        assertThat(xmas.get("pattern")).isEqualTo("MM-dd");
        Map<String, Object> caseEntry = map(list(xmas.get("cases")).get(0));
        assertThat(strings(caseEntry.get("when"))).containsExactly("12-24", "12-25", "12-26");
        assertThat(map(caseEntry.get("model")).get("model")).isEqualTo("minecraft:item/christmas");
        assertThat(map(xmas.get("fallback")).get("model")).isEqualTo("minecraft:item/normal");
        Map<String, Object> shift = map(json(MC + "items/shield.json").get("model"));
        assertThat(shift.get("property")).isEqualTo("minecraft:keybind_down");
        assertThat(shift.get("keybind")).isEqualTo("key.sneak");
        assertThat(map(shift.get("on_true")).get("model")).isEqualTo("minecraft:item/shield_blocking");
        Map<String, Object> compass = map(json(MC + "items/compass.json").get("model"));
        Map<String, Object> nested = map(map(list(compass.get("cases")).get(0)).get("model"));
        assertThat(nested.get("property")).isEqualTo("minecraft:keybind_down");
        assertThat(nested.get("keybind")).isEqualTo("key.sneak");
        assertThat(map(json("assets/custom_pack/items/widget.json").get("model")).get("property"))
                .isEqualTo("minecraft:local_time");
    }

    @Test
    void format45LeavesPlainItemModelsAndGeometryModelsUntouched() throws IOException {
        writePack(44);
        String plain = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/stone\"}}";
        writeText(MC + "items/stone.json", plain);
        String lookalike = "{\"type\":\"minecraft:condition\",\"property\":\"minecraft:xmas\",\"on_true\":{},\"on_false\":{}}";
        writeText(ITEM_MODELS + "stone.json", lookalike);

        upgrade(45);

        assertThat(readText(MC + "items/stone.json")).isEqualTo(plain);
        assertThat(readText(ITEM_MODELS + "stone.json")).isEqualTo(lookalike);
    }

    // ------------------------------------------------------------------ 46

    @Test
    void format46RenamesHolderTypeInEveryNamespaceAndNamespacesBareProperty() throws IOException {
        writePack(45);
        String model = "{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/stone\"}";
        writeText(MC + "items/widget.json", "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:holder_type\","
                + "\"cases\":[{\"when\":\"minecraft:player\",\"model\":" + model + "}],\"fallback\":" + model + "}}");
        writeText("assets/custom_pack/items/widget.json", "{\"model\":{\"type\":\"minecraft:select\","
                + "\"property\":\"holder_type\",\"cases\":[{\"when\":\"minecraft:zombie\",\"model\":" + model + "}],\"fallback\":" + model + "}}");

        upgrade(46);

        Map<String, Object> widget = map(json(MC + "items/widget.json").get("model"));
        assertThat(widget.get("property")).isEqualTo("minecraft:context_entity_type");
        assertThat(map(list(widget.get("cases")).get(0)).get("when")).isEqualTo("minecraft:player");
        assertThat(map(widget.get("fallback")).get("model")).isEqualTo("minecraft:item/stone");
        Map<String, Object> custom = map(json("assets/custom_pack/items/widget.json").get("model"));
        assertThat(custom.get("property")).isEqualTo("minecraft:context_entity_type");
        assertThat(map(list(custom.get("cases")).get(0)).get("when")).isEqualTo("minecraft:zombie");
    }

    @Test
    void format46DeclaresDaytimeAndWrapsImplicitNaturalTimeInDimensionSelect() throws IOException {
        writePack(45);
        String model = "{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/stone\"}";
        writeText(MC + "items/clock_false.json", "{\"model\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\","
                + "\"natural_only\":false,\"scale\":64,\"entries\":[{\"threshold\":0,\"model\":" + model + "}]}}");
        writeText(MC + "items/clock.json", "{\"model\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\","
                + "\"scale\":64,\"entries\":[{\"threshold\":0,\"model\":" + model + "}]}}");

        upgrade(46);

        Map<String, Object> daytime = map(json(MC + "items/clock_false.json").get("model"));
        assertThat(daytime.get("type")).isEqualTo("minecraft:range_dispatch");
        assertThat(daytime.get("source")).isEqualTo("daytime");
        assertThat(daytime).doesNotContainKey("natural_only");
        assertThat(((Number) daytime.get("scale")).intValue()).isEqualTo(64);
        Map<String, Object> select = map(json(MC + "items/clock.json").get("model"));
        assertThat(select.get("type")).isEqualTo("minecraft:select");
        assertThat(select.get("property")).isEqualTo("minecraft:context_dimension");
        Map<String, Object> first = map(list(select.get("cases")).get(0));
        assertThat(first.get("when")).isEqualTo("minecraft:overworld");
        Map<String, Object> overworld = map(first.get("model"));
        assertThat(overworld.get("source")).isEqualTo("daytime");
        assertThat(overworld).doesNotContainKey("natural_only");
        assertThat(((Number) overworld.get("scale")).intValue()).isEqualTo(64);
        assertThat(list(overworld.get("entries"))).hasSize(1);
        Map<String, Object> fallback = map(select.get("fallback"));
        assertThat(fallback.get("source")).isEqualTo("random");
        assertThat(((Number) fallback.get("scale")).intValue()).isEqualTo(64);
        assertThat(list(fallback.get("entries"))).hasSize(1);
    }

    @Test
    void format46KeepsExplicitTimeSourceDropsIgnoredNaturalOnlyAndRewritesNestedModels() throws IOException {
        writePack(45);
        String model = "{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/stone\"}";
        writeText(MC + "items/clock.json", "{\"model\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\","
                + "\"natural_only\":true,\"source\":\"moon_phase\",\"entries\":[]}}");
        writeText(MC + "items/widget.json", "{\"model\":{\"type\":\"minecraft:condition\",\"property\":\"minecraft:damaged\","
                + "\"on_true\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:time\",\"entries\":[]},"
                + "\"on_false\":" + model + "}}");

        upgrade(46);

        Map<String, Object> clock = map(json(MC + "items/clock.json").get("model"));
        assertThat(clock.get("type")).isEqualTo("minecraft:range_dispatch");
        assertThat(clock.get("source")).isEqualTo("moon_phase");
        assertThat(clock).doesNotContainKey("natural_only");
        Map<String, Object> onTrue = map(map(json(MC + "items/widget.json").get("model")).get("on_true"));
        assertThat(onTrue.get("type")).isEqualTo("minecraft:select");
        assertThat(onTrue.get("property")).isEqualTo("minecraft:context_dimension");
    }

    @Test
    void format46PreservesInvalidLocalTimePatternAndLeavesValidPatternsAndOrdinaryModelsUntouched() throws IOException {
        writePack(45);
        String model = "{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/stone\"}";
        String invalid = "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:local_time\","
                + "\"pattern\":\"nn\",\"cases\":[],\"fallback\":" + model + "}}";
        writeText(MC + "items/invalid_clock.json", invalid);
        String valid = "{\"model\":{\"type\":\"minecraft:select\",\"property\":\"minecraft:local_time\","
                + "\"pattern\":\"yyyy-MM-dd HH:mm\",\"time_zone\":\"Asia/Tokyo\",\"cases\":[],\"fallback\":" + model + "}}";
        writeText(MC + "items/valid_clock.json", valid);
        String ordinary = "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/stone\"}}";
        writeText(ITEM_MODELS + "stone.json", ordinary);

        List<String> warnings = upgrade(46);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(MC + "items/invalid_clock.json")).isEqualTo(invalid);
        assertThat(readText(MC + "items/valid_clock.json")).isEqualTo(valid);
        assertThat(map(json(ITEM_MODELS + "stone.json").get("textures")).get("layer0")).isEqualTo("minecraft:item/stone");
    }

    // ------------------------------------------------------------------ 47

    @Test
    void format47RenamesCreakingHeartAssetsAndRewritesModelReferences() throws IOException {
        writePack(46);
        writePng(MC + "textures/block/creaking_heart_active.png", solid(16, 16, 0xFF112233));
        writePng(MC + "textures/block/creaking_heart_top_active.png", solid(16, 16, 0xFF445566));
        writeText(MC + "models/block/creaking_heart_active.json", "{\"parent\":\"minecraft:block/cube\",\"textures\":{"
                + "\"side\":\"minecraft:block/creaking_heart_active\",\"end\":\"minecraft:block/creaking_heart_top_active\"}}");
        writeText(MC + "blockstates/creaking_heart.json",
                "{\"variants\":{\"axis=y\":{\"model\":\"minecraft:block/creaking_heart_active\"}}}");

        upgrade(47);

        assertThat(exists(MC + "textures/block/creaking_heart_awake.png")).isTrue();
        assertThat(exists(MC + "textures/block/creaking_heart_top_awake.png")).isTrue();
        assertThat(exists(MC + "textures/block/creaking_heart_active.png")).isFalse();
        assertThat(exists(MC + "textures/block/creaking_heart_top_active.png")).isFalse();
        assertThat(exists(MC + "models/block/creaking_heart_awake.json")).isTrue();
        assertThat(exists(MC + "models/block/creaking_heart_active.json")).isFalse();
        Map<String, Object> slots = map(json(MC + "models/block/creaking_heart_awake.json").get("textures"));
        assertThat(slots.get("side")).isEqualTo("minecraft:block/creaking_heart_awake");
        assertThat(slots.get("end")).isEqualTo("minecraft:block/creaking_heart_top_awake");
        Map<String, Object> variants = map(json(MC + "blockstates/creaking_heart.json").get("variants"));
        assertThat(map(variants.get("axis=y")).get("model")).isEqualTo("minecraft:block/creaking_heart_awake");
    }

    @Test
    void format47KeepsAuthoredAwakeCreakingHeartAssetsAndDeletesObsoleteOnes() throws IOException {
        writePack(46);
        writePng(MC + "textures/block/creaking_heart_active.png", solid(16, 16, 0xFF112233));
        writePng(MC + "textures/block/creaking_heart_awake.png", solid(16, 16, 0xFF445566));
        writeText(MC + "models/block/creaking_heart_active.json", "{\"parent\":\"minecraft:block/cube\"}");
        String authorModel = "{\"parent\":\"minecraft:block/cube_all\"}";
        writeText(MC + "models/block/creaking_heart_awake.json", authorModel);

        List<String> warnings = upgrade(47);

        assertThat(warnings).isNotEmpty();
        assertThat(readPng(MC + "textures/block/creaking_heart_awake.png").getRGB(0, 0)).isEqualTo(0xFF445566);
        assertThat(exists(MC + "textures/block/creaking_heart_active.png")).isFalse();
        assertThat(readText(MC + "models/block/creaking_heart_awake.json")).isEqualTo(authorModel);
        assertThat(exists(MC + "models/block/creaking_heart_active.json")).isFalse();
    }

    @Test
    void format47SplitsActiveVariantsRewritesMultipartAndLeavesCustomNamespaceAlone() throws IOException {
        writePack(46);
        writeText(MC + "blockstates/creaking_heart.json", "{\"variants\":{"
                + "\"axis=x,active=true\":{\"model\":\"minecraft:block/creaking_heart_active_horizontal\",\"x\":90,\"y\":90},"
                + "\"axis=y,active=false\":{\"model\":\"minecraft:block/creaking_heart\"},"
                + "\"axis=y,creaking_heart_state=awake\":{\"model\":\"custom:block/special\"}},"
                + "\"multipart\":["
                + "{\"when\":{\"OR\":[{\"active\":\"true\"},{\"axis\":\"y\"}]},\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}},"
                + "{\"when\":\"active=false\",\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}},"
                + "{\"when\":{\"active\":false,\"axis\":\"x\"},\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}}]}");
        String custom = "{\"variants\":{\"active=true\":{\"model\":\"custom:block/x\"}}}";
        writeText("assets/custom_pack/blockstates/creaking_heart.json", custom);

        upgrade(47);

        Map<String, Object> root = json(MC + "blockstates/creaking_heart.json");
        Map<String, Object> variants = map(root.get("variants"));
        assertThat(variants).doesNotContainKey("axis=x,active=true");
        assertThat(variants).doesNotContainKey("axis=y,active=false");
        Map<String, Object> awake = map(variants.get("axis=x,creaking_heart_state=awake"));
        assertThat(awake.get("model")).isEqualTo("minecraft:block/creaking_heart_awake_horizontal");
        assertThat(((Number) awake.get("x")).intValue()).isEqualTo(90);
        Map<String, Object> uprooted = map(variants.get("axis=y,creaking_heart_state=uprooted"));
        assertThat(uprooted.get("model")).isEqualTo("minecraft:block/creaking_heart");
        Map<String, Object> dormant = map(variants.get("axis=y,creaking_heart_state=dormant"));
        assertThat(dormant.get("model")).isEqualTo("minecraft:block/creaking_heart");
        assertThat(map(variants.get("axis=y,creaking_heart_state=awake")).get("model")).isEqualTo("custom:block/special");
        List<Object> multipart = list(root.get("multipart"));
        Map<String, Object> firstWhen = map(map(multipart.get(0)).get("when"));
        List<Object> or = list(firstWhen.get("OR"));
        assertThat(map(or.get(0)).get("creaking_heart_state")).isEqualTo("awake");
        assertThat(map(or.get(1)).get("axis")).isEqualTo("y");
        assertThat(map(multipart.get(1)).get("when")).isEqualTo("creaking_heart_state=uprooted|creaking_heart_state=dormant");
        List<Object> and = list(map(map(multipart.get(2)).get("when")).get("AND"));
        assertThat(list(map(and.get(0)).get("OR"))).hasSize(2);
        assertThat(map(and.get(1)).get("axis")).isEqualTo("x");
        assertThat(readText("assets/custom_pack/blockstates/creaking_heart.json")).isEqualTo(custom);
    }

    @Test
    void format47ExpandsPigCanvasToSquarePreservingPixels() throws IOException {
        writePack(46);
        BufferedImage pig = solid(64, 32, 0xFF112233);
        pig.setRGB(5, 7, 0xFF445566);
        writePng(MC + "textures/entity/pig/pig.png", pig);

        upgrade(47);

        BufferedImage expanded = readPng(MC + "textures/entity/pig/pig.png");
        assertThat(expanded.getWidth()).isEqualTo(64);
        assertThat(expanded.getHeight()).isEqualTo(64);
        assertThat(expanded.getRGB(5, 7)).isEqualTo(0xFF445566);
        assertThat(expanded.getRGB(5, 31)).isEqualTo(0xFF112233);
        assertThat(expanded.getRGB(5, 32)).isEqualTo(0);
        assertThat(expanded.getRGB(63, 63)).isEqualTo(0);
    }

    @Test
    void format47ExpandsHighResolutionPigCanvasProportionally() throws IOException {
        writePack(46);
        writePng(MC + "textures/entity/pig/pig.png", solid(128, 64, 0xFF112233));

        upgrade(47);

        BufferedImage expanded = readPng(MC + "textures/entity/pig/pig.png");
        assertThat(expanded.getWidth()).isEqualTo(128);
        assertThat(expanded.getHeight()).isEqualTo(128);
        assertThat(expanded.getRGB(0, 0)).isEqualTo(0xFF112233);
        assertThat(expanded.getRGB(0, 64)).isEqualTo(0);
    }

    @Test
    void format47LeavesAnimatedAndAlreadySquarePigTexturesAlone() throws IOException {
        writePack(46);
        writePng(MC + "textures/entity/pig/pig.png", solid(64, 32, 0xFF112233));
        writeText(MC + "textures/entity/pig/pig.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writePng(MC + "textures/entity/pig/cold_pig.png", solid(64, 64, 0xFF445566));

        upgrade(47);

        assertThat(readPng(MC + "textures/entity/pig/pig.png").getHeight()).isEqualTo(32);
        assertThat(readPng(MC + "textures/entity/pig/cold_pig.png").getHeight()).isEqualTo(64);
    }

    // ------------------------------------------------------------------ 48

    @Test
    void format48PadsPigSaddleCanvasToNewEquipmentPath() throws IOException {
        writePack(47);
        BufferedImage old = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        old.setRGB(28, 19, 0xFFFF0000);
        writePng(MC + "textures/entity/pig/pig_saddle.png", old);

        upgrade(48);

        BufferedImage result = readPng(MC + "textures/entity/equipment/pig_saddle/saddle.png");
        assertThat(result.getWidth()).isEqualTo(64);
        assertThat(result.getHeight()).isEqualTo(64);
        assertThat(result.getRGB(28, 19)).isEqualTo(0xFFFF0000);
        assertThat(result.getRGB(28, 40) >>> 24).isZero();
        assertThat(exists(MC + "textures/entity/pig/pig_saddle.png")).isFalse();
    }

    @Test
    void format48KeepsAuthoredSaddleTargetsOnCollisionAndDeletesObsoleteSources() throws IOException {
        writePack(47);
        BufferedImage pigOld = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        pigOld.setRGB(28, 19, 0xFFFF0000);
        writePng(MC + "textures/entity/pig/pig_saddle.png", pigOld);
        BufferedImage pigNew = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        pigNew.setRGB(10, 10, 0xFF00FF00);
        writePng(MC + "textures/entity/equipment/pig_saddle/saddle.png", pigNew);
        BufferedImage striderOld = new BufferedImage(64, 128, BufferedImage.TYPE_INT_ARGB);
        striderOld.setRGB(1, 2, 0xFF123456);
        writePng(MC + "textures/entity/strider/strider_saddle.png", striderOld);
        BufferedImage striderNew = new BufferedImage(64, 128, BufferedImage.TYPE_INT_ARGB);
        striderNew.setRGB(3, 4, 0xFF654321);
        writePng(MC + "textures/entity/equipment/strider_saddle/saddle.png", striderNew);

        upgrade(48);

        assertThat(readPng(MC + "textures/entity/equipment/pig_saddle/saddle.png").getRGB(10, 10)).isEqualTo(0xFF00FF00);
        assertThat(exists(MC + "textures/entity/pig/pig_saddle.png")).isFalse();
        assertThat(readPng(MC + "textures/entity/equipment/strider_saddle/saddle.png").getRGB(3, 4)).isEqualTo(0xFF654321);
        assertThat(exists(MC + "textures/entity/strider/strider_saddle.png")).isFalse();
    }

    @Test
    void format48MovesAlreadySquarePigSaddleWithSidecar() throws IOException {
        writePack(47);
        BufferedImage square = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        square.setRGB(5, 5, 0xFF0000FF);
        writePng(MC + "textures/entity/pig/pig_saddle.png", square);
        String sidecar = "{\"texture\":{\"blur\":false}}";
        writeText(MC + "textures/entity/pig/pig_saddle.png.mcmeta", sidecar);

        upgrade(48);

        assertThat(readPng(MC + "textures/entity/equipment/pig_saddle/saddle.png").getRGB(5, 5)).isEqualTo(0xFF0000FF);
        assertThat(readText(MC + "textures/entity/equipment/pig_saddle/saddle.png.mcmeta")).isEqualTo(sidecar);
        assertThat(exists(MC + "textures/entity/pig/pig_saddle.png")).isFalse();
        assertThat(exists(MC + "textures/entity/pig/pig_saddle.png.mcmeta")).isFalse();
    }

    @Test
    void format48DiscardsAnimatedPigSaddleThatCannotBePadded() throws IOException {
        writePack(47);
        BufferedImage old = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        old.setRGB(28, 19, 0xFFFF0000);
        writePng(MC + "textures/entity/pig/pig_saddle.png", old);
        writeText(MC + "textures/entity/pig/pig_saddle.png.mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(48);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(MC + "textures/entity/pig/pig_saddle.png")).isFalse();
        assertThat(exists(MC + "textures/entity/pig/pig_saddle.png.mcmeta")).isFalse();
        assertThat(exists(MC + "textures/entity/equipment/pig_saddle/saddle.png")).isFalse();
    }

    @Test
    void format48MovesStriderSaddleToEquipmentPath() throws IOException {
        writePack(47);
        BufferedImage old = new BufferedImage(64, 128, BufferedImage.TYPE_INT_ARGB);
        old.setRGB(1, 2, 0xFF123456);
        writePng(MC + "textures/entity/strider/strider_saddle.png", old);

        upgrade(48);

        assertThat(readPng(MC + "textures/entity/equipment/strider_saddle/saddle.png").getRGB(1, 2)).isEqualTo(0xFF123456);
        assertThat(exists(MC + "textures/entity/strider/strider_saddle.png")).isFalse();
    }

    @Test
    void format48ExtractsDonkeySaddleFromBodySheet() throws IOException {
        writePack(47);
        writeDonkeySheet();

        upgrade(48);

        BufferedImage saddle = readPng(MC + "textures/entity/equipment/donkey_saddle/saddle.png");
        assertThat(saddle.getRGB(35, 0)).isEqualTo(0xFF112233);
        assertThat(saddle.getRGB(0, 0) >>> 24).isZero();
        assertThat(exists(MC + "textures/entity/horse/donkey.png")).isTrue();
        assertThat(readPng(MC + "textures/entity/horse/donkey.png").getRGB(0, 0)).isEqualTo(0xFF445566);
    }

    @Test
    void format48SkipsDonkeyExtractionWhenCustomSaddleDefinitionExists() throws IOException {
        writePack(47);
        writeDonkeySheet();
        String custom = "{\"layers\":{}}";
        writeText(MC + "equipment/saddle.json", custom);

        List<String> warnings = upgrade(48);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(MC + "textures/entity/equipment/donkey_saddle/saddle.png")).isFalse();
        assertThat(readText(MC + "equipment/saddle.json")).isEqualTo(custom);
        assertThat(exists(MC + "textures/entity/horse/donkey.png")).isTrue();
    }

    // ------------------------------------------------------------------ 49

    @Test
    void format49RenamesTestBlockVariantKeysMultipartAndItemBlockStateProperty() throws IOException {
        writePack(48);
        writeText(MC + "blockstates/test_block.json", "{\"variants\":{"
                + "\"test_block_mode=accept\":{\"model\":\"minecraft:block/test_block_accept\"},"
                + "\"test_block_mode=fail\":{\"model\":\"minecraft:block/test_block_fail\"}},"
                + "\"multipart\":["
                + "{\"when\":{\"OR\":[{\"test_block_mode\":\"accept\"},{\"axis\":\"x\"}]},\"apply\":{\"model\":\"minecraft:block/x\"}},"
                + "{\"when\":\"test_block_mode=log|start\",\"apply\":{\"model\":\"minecraft:block/y\"}}]}");
        writeText(MC + "items/test_block.json", "{\"model\":{\"type\":\"minecraft:select\",\"block_state_property\":\"test_block_mode\","
                + "\"cases\":[{\"when\":\"accept\",\"model\":{\"type\":\"minecraft:model\","
                + "\"model\":\"minecraft:block/test_block_accept\"}}],"
                + "\"fallback\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:block/test_block_start\"},"
                + "\"property\":\"minecraft:block_state\"}}");

        upgrade(49);

        Map<String, Object> root = json(MC + "blockstates/test_block.json");
        Map<String, Object> variants = map(root.get("variants"));
        assertThat(variants).containsOnlyKeys("mode=accept", "mode=fail");
        assertThat(map(variants.get("mode=accept")).get("model")).isEqualTo("minecraft:block/test_block_accept");
        List<Object> multipart = list(root.get("multipart"));
        Map<String, Object> firstWhen = map(map(multipart.get(0)).get("when"));
        List<Object> or = list(firstWhen.get("OR"));
        assertThat(map(or.get(0)).get("mode")).isEqualTo("accept");
        assertThat(map(or.get(1)).get("axis")).isEqualTo("x");
        assertThat(map(multipart.get(1)).get("when")).isEqualTo("mode=log|start");
        Map<String, Object> itemModel = map(json(MC + "items/test_block.json").get("model"));
        assertThat(itemModel.get("block_state_property")).isEqualTo("mode");
        assertThat(itemModel.get("property")).isEqualTo("minecraft:block_state");
    }

    @Test
    void format49KeepsAuthoredKeysDropsObsoleteAndLeavesCustomAndOtherBlocksAlone() throws IOException {
        writePack(48);
        writeText(MC + "blockstates/test_block.json", "{\"variants\":{"
                + "\"test_block_mode=accept\":{\"model\":\"minecraft:block/legacy\"},"
                + "\"mode=accept\":{\"model\":\"minecraft:block/adapted\"}}}");
        writeText(MC + "items/test_block.json", "{\"model\":{\"type\":\"minecraft:select\",\"block_state_property\":\"mode\","
                + "\"cases\":[{\"when\":\"accept\",\"model\":{\"type\":\"minecraft:model\","
                + "\"model\":\"minecraft:block/adapted\"}}]}}");
        String custom = "{\"variants\":{\"test_block_mode=accept\":{\"model\":\"custom:block/x\"}}}";
        writeText("assets/custom_pack/blockstates/test_block.json", custom);
        String other = "{\"variants\":{\"test_block_mode=accept\":{\"model\":\"minecraft:block/x\"}}}";
        writeText(MC + "blockstates/other_block.json", other);

        upgrade(49);

        Map<String, Object> variants = map(json(MC + "blockstates/test_block.json").get("variants"));
        assertThat(variants).containsOnlyKeys("mode=accept");
        assertThat(map(variants.get("mode=accept")).get("model")).isEqualTo("minecraft:block/adapted");
        assertThat(map(json(MC + "items/test_block.json").get("model")).get("block_state_property")).isEqualTo("mode");
        assertThat(readText("assets/custom_pack/blockstates/test_block.json")).isEqualTo(custom);
        assertThat(readText(MC + "blockstates/other_block.json")).isEqualTo(other);
    }

    // ------------------------------------------------------------------ helpers

    private static Map<String, Object> map(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) value;
        return result;
    }

    private static List<Object> list(Object value) {
        assertThat(value).isInstanceOf(List.class);
        @SuppressWarnings("unchecked")
        List<Object> result = (List<Object>) value;
        return result;
    }

    private static List<String> strings(Object value) {
        @SuppressWarnings("unchecked")
        List<String> result = (List<String>) (List<?>) list(value);
        return result;
    }

    private static float number(Map<String, Object> object, String key) {
        return ((Number) object.get(key)).floatValue();
    }

    private static List<String> uniformNames(List<Object> uniforms) {
        java.util.ArrayList<String> names = new java.util.ArrayList<String>();
        for (Object element : uniforms) {
            names.add((String) map(element).get("name"));
        }
        return names;
    }

    private static Map<String, Object> uniform(List<Object> uniforms, String name) {
        for (Object element : uniforms) {
            Map<String, Object> uniform = map(element);
            if (name.equals(uniform.get("name"))) {
                return uniform;
            }
        }
        throw new AssertionError("missing uniform " + name);
    }

    private static BufferedImage solid(int width, int height, int argb) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, argb);
            }
        }
        return image;
    }

    private Map<String, Object> json(String relative) throws IOException {
        return readJson(relative);
    }

    private Map<String, Object> scaling(String mcmeta) throws IOException {
        return map(map(json(mcmeta).get("gui")).get("scaling"));
    }

    private void writeDonkeySheet() throws IOException {
        BufferedImage sheet = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        sheet.setRGB(35, 0, 0xFF112233);
        sheet.setRGB(0, 0, 0xFF445566);
        writePng(MC + "textures/entity/horse/donkey.png", sheet);
    }
}
