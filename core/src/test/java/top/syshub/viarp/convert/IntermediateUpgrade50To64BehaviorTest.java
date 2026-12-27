package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 50–63 的行为测试：只通过 ResourcePackUpgrader.upgrade 进入，只检查真实落盘产物。
 */
class IntermediateUpgrade50To64BehaviorTest extends PackUpgradeFixture {

    private static final String MC = "assets/minecraft/";
    private static final String TEXTURES = MC + "textures/";
    private static final String ENTITY = TEXTURES + "entity/";
    private static final String EFFECTS = MC + "post_effect/";
    private static final String SHADERS = MC + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String POST = SHADERS + "post/";
    private static final String ITEMS = MC + "items/";
    private static final String MODELS = MC + "models/";
    private static final String GUI = TEXTURES + "gui/sprites/";
    private static final String PANORAMA = TEXTURES + "gui/title/background/panorama_";
    private static final String ATLASES = MC + "atlases/";
    private static final String CLOUDS = CORE + "rendertype_clouds.vsh";

    private static final int OPAQUE = 0xFF112233;
    private static final int OTHER = 0xFF445566;

    private static final String OLD_POST_VSH = "void main() {\n"
            + "    vec4 outPos = ProjMat * vec4(Position.xy, 0.0, 1.0);\n"
            + "    gl_Position = vec4(outPos.xy, 0.2, 1.0);\n"
            + "    texCoord = Position.xy / OutSize;\n"
            + "}\n";
    private static final String NEW_POST_VSH = "void main() {\n"
            + "    vec4 outPos = ProjMat * vec4(Position.xy * OutSize, 0.0, 1.0);\n"
            + "    gl_Position = vec4(outPos.xy, 0.2, 1.0);\n"
            + "    texCoord = Position.xy;\n"
            + "}\n";

    private static final String LEGACY_FOG = "#version 150\n"
            + "uniform int FogShape;\n"
            + "uniform float FogStart;\n"
            + "uniform float FogEnd;\n"
            + "float fog_distance(vec3 pos) { return length(pos); }\n"
            + "vec4 linear_fog(vec4 color) { return color; }\n";
    private static final String MODERN_FOG = "#version 150\n"
            + "vec4 apply_fog(vec4 color, float distance) { return color; }\n"
            + "float total_fog_value(float distance, float maxDistance) { return 0.0; }\n";

    private static final String CURRENT_PLAYER_HEAD = "{\n"
            + "  \"model\": {\n"
            + "    \"type\": \"minecraft:special\",\n"
            + "    \"base\": \"minecraft:item/template_skull\",\n"
            + "    \"model\": {\n"
            + "      \"type\": \"minecraft:player_head\"\n"
            + "    }\n"
            + "  }\n"
            + "}\n";

    // ------------------------------------------------------------------ 50

    @Test
    void format50RenamesPigAndCowVariantsAndExpandsCalfCanvases() throws IOException {
        writePack(49);
        writePng(ENTITY + "pig/pig.png", marked(64, 64));
        writePng(ENTITY + "cow/cow.png", marked(64, 32));
        writePng(ENTITY + "cow/red_mooshroom.png", marked(64, 32));
        writePng(ENTITY + "cow/brown_mooshroom.png", marked(64, 32));
        writePng(ENTITY + "cow/cold_cow.png", marked(64, 32));
        writePng("assets/custom_pack/textures/entity/pig/pig.png", marked(64, 64));
        writePng("assets/custom_pack/textures/entity/cow/cow.png", marked(64, 32));

        List<String> warnings = upgrade(50);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(ENTITY + "pig/pig.png")).isFalse();
        BufferedImage pig = readPng(ENTITY + "pig/temperate_pig.png");
        assertThat(pig.getWidth()).isEqualTo(64);
        assertThat(pig.getHeight()).isEqualTo(64);
        assertThat(pig.getRGB(5, 7)).isEqualTo(OTHER);

        assertThat(exists(ENTITY + "cow/cow.png")).isFalse();
        assertCowExpanded("cow/temperate_cow.png");
        assertCowExpanded("cow/red_mooshroom.png");
        assertCowExpanded("cow/brown_mooshroom.png");
        assertThat(readPng(ENTITY + "cow/cold_cow.png").getHeight()).isEqualTo(32);

        assertThat(readPng("assets/custom_pack/textures/entity/pig/pig.png").getWidth()).isEqualTo(64);
        assertThat(readPng("assets/custom_pack/textures/entity/cow/cow.png").getHeight()).isEqualTo(32);
        assertThat(exists("assets/custom_pack/textures/entity/pig/temperate_pig.png")).isFalse();
        assertThat(exists("assets/custom_pack/textures/entity/cow/temperate_cow.png")).isFalse();
    }

    @Test
    void format50KeepsAnimatedCowTextureAndAuthoredTemperateTargets() throws IOException {
        writePack(49);
        writePng(ENTITY + "cow/cow.png", marked(64, 32));
        writeText(ENTITY + "cow/cow.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writePng(ENTITY + "pig/pig.png", marked(64, 64));
        writePng(ENTITY + "pig/temperate_pig.png", solid(64, 64, OTHER));

        List<String> warnings = upgrade(50);

        assertThat(warnings).isNotEmpty();
        BufferedImage cow = readPng(ENTITY + "cow/temperate_cow.png");
        assertThat(cow.getWidth()).isEqualTo(64);
        assertThat(cow.getHeight()).isEqualTo(32);
        assertThat(exists(ENTITY + "cow/temperate_cow.png.mcmeta")).isTrue();
        assertThat(cow.getRGB(5, 7)).isEqualTo(OTHER);
        assertThat(exists(ENTITY + "pig/pig.png")).isFalse();
        assertThat(readPng(ENTITY + "pig/temperate_pig.png").getRGB(0, 0)).isEqualTo(OTHER);
    }

    // ------------------------------------------------------------------ 51

    @Test
    void format51MovesChickenTextureAndRewritesPostVertexShaders() throws IOException {
        writePack(50);
        writeText(ENTITY + "chicken.png", "old-chicken");
        writeText("assets/custom_pack/textures/entity/chicken.png", "custom-chicken");
        writeText(POST + "blur.vsh", OLD_POST_VSH);
        writeText("assets/custom_pack/shaders/post/custom.vsh", OLD_POST_VSH);
        String partial = "void main() {\n    texCoord = Position.xy / OutSize;\n}\n";
        writeText(POST + "partial.vsh", partial);
        writeText(POST + "current.vsh", NEW_POST_VSH);
        writeText(CORE + "rendertype_text.vsh", OLD_POST_VSH);

        List<String> warnings = upgrade(51);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(ENTITY + "chicken.png")).isFalse();
        assertThat(readText(ENTITY + "chicken/temperate_chicken.png")).isEqualTo("old-chicken");
        assertThat(readText("assets/custom_pack/textures/entity/chicken.png")).isEqualTo("custom-chicken");
        assertThat(exists("assets/custom_pack/textures/entity/chicken/temperate_chicken.png")).isFalse();

        assertThat(readText(POST + "blur.vsh")).isEqualTo(NEW_POST_VSH);
        assertThat(readText("assets/custom_pack/shaders/post/custom.vsh")).isEqualTo(NEW_POST_VSH);
        assertThat(readText(POST + "partial.vsh")).isEqualTo(partial);
        assertThat(readText(POST + "current.vsh")).isEqualTo(NEW_POST_VSH);
        assertThat(readText(CORE + "rendertype_text.vsh")).isEqualTo(OLD_POST_VSH);
    }

    @Test
    void format51KeepsAuthoredTemperateChickenAndDeletesObsoleteSource() throws IOException {
        writePack(50);
        writeText(ENTITY + "chicken.png", "old-chicken");
        writeText(ENTITY + "chicken/temperate_chicken.png", "author-chicken");

        List<String> warnings = upgrade(51);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(ENTITY + "chicken/temperate_chicken.png")).isEqualTo("author-chicken");
        assertThat(exists(ENTITY + "chicken.png")).isFalse();
    }

    // ------------------------------------------------------------------ 52

    @Test
    void format52SplitsInvertAndBlitWithDefaultColorModulate() throws IOException {
        writePack(51);
        writeText(EFFECTS + "invert.json", invertEffect51());

        upgrade(52);

        Map<String, Object> invert = pass("invert", 0);
        assertThat(invert).doesNotContainKey("program");
        assertThat(invert.get("vertex_shader")).isEqualTo("minecraft:post/blit");
        assertThat(invert.get("fragment_shader")).isEqualTo("minecraft:post/invert");
        assertThat(uniform52(invert, "InverseAmount").get("type")).isEqualTo("float");
        assertThat(number(values52(invert, "InverseAmount"), 0)).isEqualTo(0.8f);

        Map<String, Object> blit = pass("invert", 1);
        assertThat(uniform52(blit, "ColorModulate").get("type")).isEqualTo("vec4");
        List<?> color = values52(blit, "ColorModulate");
        assertThat(color).hasSize(4);
        for (int i = 0; i < 4; i++) {
            assertThat(number(color, i)).isEqualTo(1.0f);
        }
    }

    @Test
    void format52FoldsBlurRadiusAndMigratesSpiderColorConvolveBitsAndTransparency() throws IOException {
        writePack(51);
        writeText(EFFECTS + "blur.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/box_blur\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[1.0,0.0],\"RadiusMultiplier\":0.5}]},"
                + "{\"program\":\"minecraft:post/box_blur\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\",\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[0.0,1.0]}]}]}");
        writeText(EFFECTS + "spider.json", "{\"targets\":{\"swap\":{},\"blur\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/box_blur\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"blur\",\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[1.0,0.0]}]},"
                + "{\"program\":\"minecraft:post/spider\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"},"
                + "{\"sampler_name\":\"Blur\",\"target\":\"blur\"}],\"output\":\"swap\","
                + "\"uniforms\":[{\"name\":\"InScale\",\"values\":[1.25,2.0]}]},"
                + "{\"program\":\"minecraft:post/blit\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\"}]}");
        writeText(EFFECTS + "creeper.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/color_convolve\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"RedMatrix\",\"values\":[0.0,0.0,0.0]}]},"
                + "{\"program\":\"minecraft:post/bits\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\",\"uniforms\":[{\"name\":\"Resolution\",\"values\":[16.0]}]}]}");
        writeText(EFFECTS + "transparency.json", "{\"targets\":{\"final\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/transparency\",\"inputs\":["
                + "{\"sampler_name\":\"Main\",\"target\":\"minecraft:main\"},"
                + "{\"sampler_name\":\"Translucent\",\"target\":\"minecraft:translucent\"}],"
                + "\"output\":\"final\"},"
                + "{\"program\":\"minecraft:post/blit\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"final\"}],"
                + "\"output\":\"minecraft:main\"}]}");

        upgrade(52);

        Map<String, Object> blur = pass("blur", 0);
        assertThat(uniform52(blur, "BlurDir").get("type")).isEqualTo("vec2");
        assertThat(number(values52(blur, "Radius"), 0)).isEqualTo(2.5f);
        assertThat(number(values52(pass("blur", 1), "Radius"), 0)).isEqualTo(5.0f);

        Map<String, Object> spider = pass("spider", 1);
        assertThat(spider.get("vertex_shader")).isEqualTo("minecraft:post/rotscale");
        assertThat(spider.get("fragment_shader")).isEqualTo("minecraft:post/spiderclip");
        assertThat(number(values52(spider, "InScale"), 1)).isEqualTo(2.0f);
        assertThat(uniform52(spider, "InRotation").get("type")).isEqualTo("float");
        assertThat(number(values52(spider, "Vignette"), 3)).isEqualTo(1.0f);

        Map<String, Object> color = pass("creeper", 0);
        assertThat(uniform52(color, "GreenMatrix").get("type")).isEqualTo("vec3");
        assertThat(number(values52(color, "GreenMatrix"), 1)).isEqualTo(1.0f);
        Map<String, Object> bits = pass("creeper", 1);
        assertThat(uniform52(bits, "MosaicSize").get("type")).isEqualTo("float");
        assertThat(number(values52(bits, "MosaicSize"), 0)).isEqualTo(8.0f);

        Map<String, Object> transparency = pass("transparency", 0);
        assertThat(transparency.get("vertex_shader")).isEqualTo("minecraft:post/screenquad");
        assertThat(transparency.get("fragment_shader")).isEqualTo("minecraft:post/transparency");
    }

    @Test
    void format52RemovesUnmappableEffectsAndDeadPrograms() throws IOException {
        writePack(51);
        writeText(EFFECTS + "custom.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/custom\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\"}]}");
        writeText(EFFECTS + "invert.json", invertEffect51());
        writeText(SHADERS + "post/invert.fsh", "void main() {}\n");
        writeText(EFFECTS + "blur.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/box_blur\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[1.0,0.0]}]}]}");
        writeText(SHADERS + "post/blur.json", "{\"vertex\":\"post/blit\",\"fragment\":\"post/box_blur\"}");
        writeText(EFFECTS + "early.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\"}]}");
        writeText(CORE + "rendertype_text.json", "{}");
        writeText(POST + "old_post.json", "{}");
        writeText("assets/custom_pack/shaders/post/custom.json", "{\"kept\":true}");

        List<String> warnings = upgrade(52);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(EFFECTS + "custom.json")).isFalse();
        assertThat(exists(EFFECTS + "invert.json")).isFalse();
        assertThat(exists(EFFECTS + "blur.json")).isFalse();
        assertThat(exists(EFFECTS + "early.json")).isFalse();
        assertThat(exists(CORE + "rendertype_text.json")).isFalse();
        assertThat(exists(POST + "old_post.json")).isFalse();
        assertThat(readText("assets/custom_pack/shaders/post/custom.json")).isEqualTo("{\"kept\":true}");
    }

    @Test
    void format52RemovesEffectsInAFilteredPack() throws IOException {
        writePack(51);
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":51,\"description\":\"test\"},\"filter\":{\"block\":[]}}");
        String effect = invertEffect51();
        writeText(EFFECTS + "invert.json", effect);

        List<String> warnings = upgrade(52);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(EFFECTS + "invert.json")).isFalse();
    }

    @Test
    void format52LeavesAlreadyMigratedEffectUnchanged() throws IOException {
        writePack(51);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":[{\"vertex_shader\":\"minecraft:post/blit\","
                + "\"fragment_shader\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\","
                + "\"target\":\"minecraft:main\"}],\"output\":\"swap\"}]}";
        writeText(EFFECTS + "invert.json", effect);

        upgrade(52);

        assertThat(readText(EFFECTS + "invert.json")).isEqualTo(effect);
    }

    // ------------------------------------------------------------------ 53

    @Test
    void format53MovesSheepFurAndCopiesLeafLitterWithSidecars() throws IOException {
        writePack(52);
        writeText(ENTITY + "sheep/sheep_fur.png", "old-fur");
        writeText(ENTITY + "sheep/sheep_fur.png.mcmeta", "{\"texture\":{\"blur\":false}}");
        writeText("assets/custom_pack/textures/entity/sheep/sheep_fur.png", "custom-fur");
        writeText(TEXTURES + "block/leaf_litter.png", "author-litter");
        writeText(TEXTURES + "block/leaf_litter.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        List<String> warnings = upgrade(53);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(ENTITY + "sheep/sheep_wool.png")).isEqualTo("old-fur");
        assertThat(readText(ENTITY + "sheep/sheep_wool.png.mcmeta")).contains("blur");
        assertThat(exists(ENTITY + "sheep/sheep_fur.png")).isFalse();
        assertThat(exists(ENTITY + "sheep/sheep_fur.png.mcmeta")).isFalse();
        assertThat(readText("assets/custom_pack/textures/entity/sheep/sheep_fur.png")).isEqualTo("custom-fur");
        assertThat(exists("assets/custom_pack/textures/entity/sheep/sheep_wool.png")).isFalse();

        assertThat(readText(TEXTURES + "item/leaf_litter.png")).isEqualTo("author-litter");
        assertThat(readText(TEXTURES + "item/leaf_litter.png.mcmeta")).contains("blur");
        assertThat(readText(TEXTURES + "block/leaf_litter.png")).isEqualTo("author-litter");
    }

    @Test
    void format53WritesSpawnEggTemplateAndItemsEntries() throws IOException {
        writePack(52);
        writePng(TEXTURES + "item/spawn_egg.png", 16, 16);
        writePng(TEXTURES + "item/spawn_egg_overlay.png", 16, 16);

        upgrade(53);

        assertThat(exists(MODELS + "item/template_spawn_egg.json")).isTrue();
        Map<String, Object> template = readJson(MODELS + "item/template_spawn_egg.json");
        assertThat(template.get("parent")).isEqualTo("minecraft:item/generated");
        Map<String, Object> layers = map(template.get("textures"));
        assertThat(layers.get("layer0")).isEqualTo("minecraft:item/spawn_egg");
        assertThat(layers.get("layer1")).isEqualTo("minecraft:item/spawn_egg_overlay");

        Map<String, Object> cow = readJson(ITEMS + "cow_spawn_egg.json");
        Map<String, Object> cowModel = map(cow.get("model"));
        assertThat(cowModel.get("type")).isEqualTo("minecraft:model");
        assertThat(cowModel.get("model")).isEqualTo("minecraft:item/template_spawn_egg");
        List<?> tints = list(cowModel.get("tints"));
        assertThat(tints).hasSize(2);
        for (Object tint : tints) {
            assertThat(map(tint).get("type")).isEqualTo("minecraft:constant");
        }
        assertThat(exists(ITEMS + "allay_spawn_egg.json")).isTrue();
    }

    @Test
    void format53KeepsAuthoredTargetsAndIncompleteSpawnEggs() throws IOException {
        writePack(52);
        writeText(ENTITY + "sheep/sheep_fur.png", "old-fur");
        writeText(ENTITY + "sheep/sheep_wool.png", "author-wool");
        writeText(TEXTURES + "block/leaf_litter.png", "author-litter");
        writeText(TEXTURES + "item/leaf_litter.png", "author-item");
        writePng(TEXTURES + "item/spawn_egg.png", 16, 16);

        List<String> warnings = upgrade(53);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(ENTITY + "sheep/sheep_wool.png")).isEqualTo("author-wool");
        assertThat(exists(ENTITY + "sheep/sheep_fur.png")).isFalse();
        assertThat(readText(TEXTURES + "item/leaf_litter.png")).isEqualTo("author-item");
        assertThat(readText(TEXTURES + "block/leaf_litter.png")).isEqualTo("author-litter");
        assertThat(exists(MODELS + "item/template_spawn_egg.json")).isFalse();
    }

    // ------------------------------------------------------------------ 54

    @Test
    void format54MovesGlintToArmorAndCopiesItToItem() throws IOException {
        writePack(53);
        String glint = TEXTURES + "misc/enchanted_glint_entity.png";
        writeImage(glint, 8, 8, 3, 3, 0xFF123456);
        writeText(glint + ".mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(54);

        assertThat(warnings).isNotEmpty();
        assertThat(readPng(TEXTURES + "misc/enchanted_glint_armor.png").getRGB(3, 3)).isEqualTo(0xFF123456);
        assertThat(readPng(TEXTURES + "misc/enchanted_glint_item.png").getRGB(3, 3)).isEqualTo(0xFF123456);
        assertThat(readText(TEXTURES + "misc/enchanted_glint_item.png.mcmeta"))
                .isEqualTo(readText(TEXTURES + "misc/enchanted_glint_armor.png.mcmeta"));
        assertThat(exists(glint)).isFalse();
        assertThat(exists(glint + ".mcmeta")).isFalse();
    }

    @Test
    void format54KeepsAuthoredArmorAndItemGlintAndDeletesObsoleteSource() throws IOException {
        writePack(53);
        String glint = TEXTURES + "misc/enchanted_glint_entity.png";
        writeImage(glint, 8, 8, 1, 1, 0xFFFF0000);
        writeText(glint + ".mcmeta", "{\"texture\":{\"blur\":false}}");
        writeImage(TEXTURES + "misc/enchanted_glint_armor.png", 8, 8, 2, 2, 0xFF00FF00);
        writeImage(TEXTURES + "misc/enchanted_glint_item.png", 8, 8, 4, 4, 0xFF0000FF);

        upgrade(54);

        assertThat(readPng(TEXTURES + "misc/enchanted_glint_armor.png").getRGB(2, 2)).isEqualTo(0xFF00FF00);
        assertThat(readPng(TEXTURES + "misc/enchanted_glint_item.png").getRGB(4, 4)).isEqualTo(0xFF0000FF);
        assertThat(exists(glint)).isFalse();
        assertThat(exists(glint + ".mcmeta")).isFalse();
    }

    @Test
    void format54DoesNotCreateItemGlintOverAnAuthorItemSidecar() throws IOException {
        writePack(53);
        String glint = TEXTURES + "misc/enchanted_glint_entity.png";
        String itemMeta = TEXTURES + "misc/enchanted_glint_item.png.mcmeta";
        writeImage(glint, 8, 8, 1, 1, 0xFF123456);
        writeText(glint + ".mcmeta", "{\"texture\":{\"blur\":true}}");
        writeText(itemMeta, "{\"texture\":{\"blur\":false}}");

        upgrade(54);

        assertThat(exists(TEXTURES + "misc/enchanted_glint_item.png")).isFalse();
        assertThat(readText(itemMeta)).isEqualTo("{\"texture\":{\"blur\":false}}");
        assertThat(readPng(TEXTURES + "misc/enchanted_glint_armor.png").getRGB(1, 1)).isEqualTo(0xFF123456);
    }

    // ------------------------------------------------------------------ 56

    @Test
    void format56RenamesSandWindEventAndKeepsPayloadOggAndCustomReferences() throws IOException {
        writePack(55);
        writeText(MC + "sounds.json", "{\"block.sand.wind\":{\"sounds\":[{\"name\":\"block/sand/wind1\","
                + "\"volume\":0.5}]},\"block.sand.place\":{\"sounds\":[\"block/sand/place\"]}}");
        writeText("assets/custom_pack/sounds.json", "{\"block.sand.wind\":{\"sounds\":[\"custom/own\"]},"
                + "\"custom.horn\":{\"sounds\":[{\"type\":\"event\",\"name\":\"block.sand.wind\"}]}}");
        writeText(MC + "sounds/block/sand/wind1.ogg", "wind");

        upgrade(56);

        Map<String, Object> sounds = readJson(MC + "sounds.json");
        assertThat(sounds).doesNotContainKey("block.sand.wind");
        assertThat(sounds).containsKey("block.sand.place");
        Map<String, Object> renamed = map(sounds.get("block.dry_grass.ambient"));
        Map<String, Object> entry = map(list(renamed.get("sounds")).get(0));
        assertThat(entry.get("name")).isEqualTo("block/sand/wind1");
        assertThat(((Number) entry.get("volume")).floatValue()).isEqualTo(0.5f);

        Map<String, Object> custom = readJson("assets/custom_pack/sounds.json");
        assertThat(list(map(custom.get("block.sand.wind")).get("sounds")).get(0)).isEqualTo("custom/own");
        Map<String, Object> horn = map(list(map(custom.get("custom.horn")).get("sounds")).get(0));
        assertThat(horn.get("type")).isEqualTo("event");
        assertThat(horn.get("name")).isEqualTo("block.dry_grass.ambient");
        assertThat(readText(MC + "sounds/block/sand/wind1.ogg")).isEqualTo("wind");
    }

    @Test
    void format56KeepsAuthoredNewEventAndDropsOldKey() throws IOException {
        writePack(55);
        writeText(MC + "sounds.json", "{\"block.sand.wind\":{\"sounds\":[\"a\"]},"
                + "\"block.dry_grass.ambient\":{\"sounds\":[\"b\"]}}");

        upgrade(56);

        Map<String, Object> sounds = readJson(MC + "sounds.json");
        assertThat(sounds).doesNotContainKey("block.sand.wind");
        assertThat(list(map(sounds.get("block.dry_grass.ambient")).get("sounds"))).containsExactly("b");
    }

    // ------------------------------------------------------------------ 57

    @Test
    void format57GroupsBlurAndSpiderUniformsIntoUboBlocksWithDefaults() throws IOException {
        writePack(56);
        writeText(EFFECTS + "blur.json", "{\"targets\":{\"swap\":{\"width\":64,\"height\":64}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[1.0,0.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[0.0,1.0]},"
                + "{\"name\":\"Radius\",\"type\":\"float\",\"values\":[2.0]}]}]}");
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

        Map<String, Object> first = pass("blur", 0);
        assertThat(uniform57(first, "BlurConfig", "BlurDir").get("type")).isEqualTo("vec2");
        assertThat(number(values57(uniform57(first, "BlurConfig", "Radius")), 0)).isEqualTo(0.0f);
        assertThat(number(values57(uniform57(pass("blur", 1), "BlurConfig", "Radius")), 0)).isEqualTo(2.0f);

        Map<String, Object> spider = pass("spider", 1);
        assertThat(names57(block57(spider, "RotScaleConfig"))).containsExactly("InScale", "InOffset", "InRotation");
        assertThat(names57(block57(spider, "SpiderConfig"))).containsExactly("Scissor", "Vignette");
        assertThat(number(values57(uniform57(spider, "RotScaleConfig", "InOffset")), 1)).isEqualTo(0.0f);
        assertThat(number(values57(uniform57(spider, "RotScaleConfig", "InScale")), 1)).isEqualTo(2.0f);
        assertThat(uniform57(spider, "SpiderConfig", "Vignette").get("type")).isEqualTo("vec4");
        assertThat(pass("spider", 2)).doesNotContainKey("uniforms");
    }

    @Test
    void format57MigratesTransparencyAndEntityOutlineWithoutTreatingExternalTargetsAsEarlyReads() throws IOException {
        writePack(56);
        writeText(EFFECTS + "transparency.json", "{\"targets\":{\"final\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/screenquad\",\"fragment_shader\":\"minecraft:post/transparency\","
                + "\"inputs\":[{\"sampler_name\":\"Main\",\"target\":\"minecraft:main\",\"use_depth_buffer\":true},"
                + "{\"sampler_name\":\"Translucent\",\"target\":\"minecraft:translucent\"}],\"output\":\"final\"},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"final\"}],\"output\":\"minecraft:main\"}]}");
        writeText(EFFECTS + "entity_outline.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/entity_outline_box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:entity_outline\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[1.0,0.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:entity_outline\"}]}");

        upgrade(57);

        Map<String, Object> transparency = pass("transparency", 0);
        assertThat(transparency.get("fragment_shader")).isEqualTo("minecraft:post/transparency");
        assertThat(transparency).doesNotContainKey("uniforms");

        assertThat(exists(EFFECTS + "entity_outline.json")).isTrue();
        Map<String, Object> outline = pass("entity_outline", 0);
        assertThat(uniform57(outline, "BlurConfig", "Radius").get("type")).isEqualTo("float");
    }

    @Test
    void format57DefaultsDeclaredUniformWithoutValuesAndWarns() throws IOException {
        writePack(56);
        writeText(EFFECTS + "blur.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"Radius\",\"type\":\"float\"}]},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\"}]}");

        List<String> warnings = upgrade(57);

        assertThat(warnings).isNotEmpty();
        Map<String, Object> first = pass("blur", 0);
        assertThat(number(values57(uniform57(first, "BlurConfig", "Radius")), 0)).isEqualTo(0.0f);
        assertThat(number(values57(uniform57(first, "BlurConfig", "BlurDir")), 0)).isEqualTo(0.0f);
    }

    @Test
    void format57RemovesEffectsWithUnverifiedPairsPackSuppliedShadersOrEarlyReads() throws IOException {
        writePack(56);
        writeText(EFFECTS + "custom.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/custom\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],\"output\":\"swap\","
                + "\"uniforms\":[{\"name\":\"Radius\",\"type\":\"float\",\"values\":[2.0]}]}]}");
        writeText(EFFECTS + "blur.json", blurEffect57());
        writeText(SHADERS + "post/blur.vsh", "void main() {}\n");
        writeText(EFFECTS + "early.json", "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\","
                + "\"uniforms\":[{\"name\":\"ColorModulate\",\"type\":\"vec4\",\"values\":[1.0,1.0,1.0,1.0]}]}]}");

        List<String> warnings = upgrade(57);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(EFFECTS + "custom.json")).isFalse();
        assertThat(exists(EFFECTS + "blur.json")).isFalse();
        assertThat(exists(EFFECTS + "early.json")).isFalse();
    }

    @Test
    void format57LeavesAlreadyMigratedUboEffectUnchanged() throws IOException {
        writePack(56);
        String effect = "{\"targets\":{\"swap\":{}},\"passes\":[{\"vertex_shader\":\"minecraft:post/blit\","
                + "\"fragment_shader\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\","
                + "\"target\":\"minecraft:main\"}],\"output\":\"swap\",\"uniforms\":{\"InvertConfig\":["
                + "{\"name\":\"InverseAmount\",\"type\":\"float\",\"value\":0.8}]}}]}";
        writeText(EFFECTS + "invert.json", effect);

        upgrade(57);

        assertThat(readText(EFFECTS + "invert.json")).isEqualTo(effect);
    }

    // ------------------------------------------------------------------ 58

    @Test
    void format58CarriesLocatorDotIntoWaypointStyleAndCopiesSkyBranch() throws IOException {
        writePack(57);
        writeText(GUI + "hud/locator_bar_player.png", "legacy-dot");
        writeText("assets/custom_pack/textures/gui/sprites/hud/locator_bar_player.png", "custom-dot");
        String position = "#version 150\n\n#ifdef FOG_IS_SKY\n"
                + "    vertexDistance = fog_distance(Position, FOG_SHAPE_CYLINDER);\n"
                + "#else\n    vertexDistance = fog_distance(Position, FogShape);\n#endif\n";
        writeText(CORE + "position.vsh", position);
        writeText("assets/custom_pack/shaders/core/position.vsh", position);

        List<String> warnings = upgrade(58);

        assertThat(warnings).isNotEmpty();
        Map<String, Object> style = readJson(MC + "waypoint_style/default.json");
        assertThat(list(style.get("sprites"))).contains("minecraft:locator_bar_player");
        assertThat(readText(GUI + "hud/locator_bar_dot/locator_bar_player.png")).isEqualTo("legacy-dot");
        assertThat(exists(GUI + "hud/locator_bar_player.png")).isFalse();

        String sky = readText(CORE + "sky.vsh");
        assertThat(sky).startsWith("#version 150\n#define FOG_IS_SKY\n");
        assertThat(sky).contains("FOG_SHAPE_CYLINDER");
        assertThat(readText(CORE + "position.vsh")).isEqualTo(position);
        assertThat(readText("assets/custom_pack/shaders/core/position.vsh")).isEqualTo(position);
        assertThat(exists("assets/custom_pack/shaders/core/sky.vsh")).isFalse();
    }

    @Test
    void format58KeepsAuthoredWaypointStyleAndSkyShaderAndLeavesNonSkyPositionAlone() throws IOException {
        writePack(57);
        writeText(GUI + "hud/locator_bar_player.png", "legacy-dot");
        String style = "{\"sprites\":[\"minecraft:default_0\"]}";
        writeText(MC + "waypoint_style/default.json", style);
        writeText(CORE + "position.vsh", "#version 150\n#ifdef FOG_IS_SKY\n#endif\n");
        writeText(CORE + "sky.vsh", "author-sky");
        String fragment = "#version 150\nvoid main() { }\n";
        writeText(CORE + "position.fsh", fragment);

        List<String> warnings = upgrade(58);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(MC + "waypoint_style/default.json")).isEqualTo(style);
        assertThat(exists(GUI + "hud/locator_bar_dot/locator_bar_player.png")).isFalse();
        assertThat(exists(GUI + "hud/locator_bar_player.png")).isFalse();
        assertThat(readText(CORE + "sky.vsh")).isEqualTo("author-sky");
        assertThat(exists(CORE + "sky.fsh")).isFalse();
        assertThat(readText(CORE + "position.fsh")).isEqualTo(fragment);
    }

    // ------------------------------------------------------------------ 59

    @Test
    void format59StacksArrowFramesAndRewritesOrCreatesSidecars() throws IOException {
        writePack(58);
        String hud = GUI + "hud/";
        writeArrow(hud + "locator_bar_arrow_up.png", 14, 5);
        writeText(hud + "locator_bar_arrow_up.png.mcmeta",
                "{\"gui\":{\"scaling\":{\"type\":\"tile\",\"width\":14,\"height\":5}}}");
        writeArrow(hud + "locator_bar_arrow_down.png", 28, 10);
        String custom = "assets/custom_pack/textures/gui/sprites/hud/";
        writeArrow(custom + "locator_bar_arrow_up.png", 14, 5);
        String customMeta = "{\"gui\":{\"scaling\":{\"type\":\"tile\",\"width\":14,\"height\":5}}}";
        writeText(custom + "locator_bar_arrow_up.png.mcmeta", customMeta);

        List<String> warnings = upgrade(59);

        assertThat(warnings).isNotEmpty();
        BufferedImage up = readPng(hud + "locator_bar_arrow_up.png");
        assertThat(up.getWidth()).isEqualTo(7);
        assertThat(up.getHeight()).isEqualTo(10);
        assertThat(up.getRGB(0, 0)).isEqualTo(0xFFA00000);
        assertThat(up.getRGB(0, 5)).isEqualTo(0xFF00B000);
        Map<String, Object> metadata = readJson(hud + "locator_bar_arrow_up.png.mcmeta");
        assertThat(metadata).doesNotContainKey("gui");
        Map<String, Object> animation = map(metadata.get("animation"));
        assertThat(((Number) animation.get("height")).intValue()).isEqualTo(5);
        List<?> frames = list(animation.get("frames"));
        assertThat(((Number) map(frames.get(0)).get("time")).intValue()).isEqualTo(10);
        assertThat(((Number) map(frames.get(1)).get("time")).intValue()).isEqualTo(4);

        BufferedImage down = readPng(hud + "locator_bar_arrow_down.png");
        assertThat(down.getWidth()).isEqualTo(14);
        assertThat(down.getHeight()).isEqualTo(20);
        assertThat(down.getRGB(0, 0)).isEqualTo(0xFFA00000);
        assertThat(down.getRGB(0, 10)).isEqualTo(0xFF00B000);
        Map<String, Object> downAnimation = map(readJson(hud + "locator_bar_arrow_down.png.mcmeta").get("animation"));
        assertThat(((Number) downAnimation.get("height")).intValue()).isEqualTo(10);

        BufferedImage customImage = readPng(custom + "locator_bar_arrow_up.png");
        assertThat(customImage.getWidth()).isEqualTo(14);
        assertThat(customImage.getHeight()).isEqualTo(5);
        assertThat(readText(custom + "locator_bar_arrow_up.png.mcmeta")).isEqualTo(customMeta);
    }

    @Test
    void format59KeepsArrowsWithExistingFramesOrUnreadableSidecar() throws IOException {
        writePack(58);
        String hud = GUI + "hud/";
        String metadata = "{\"animation\":{\"frames\":[{\"index\":1,\"time\":2}],\"height\":5}}";
        writeArrow(hud + "locator_bar_arrow_up.png", 14, 5);
        writeText(hud + "locator_bar_arrow_up.png.mcmeta", metadata);
        writeArrow(hud + "locator_bar_arrow_down.png", 14, 5);
        writeText(hud + "locator_bar_arrow_down.png.mcmeta", "{oops");

        List<String> warnings = upgrade(59);

        assertThat(warnings).isNotEmpty();
        assertThat(readPng(hud + "locator_bar_arrow_up.png").getWidth()).isEqualTo(14);
        assertThat(readPng(hud + "locator_bar_arrow_up.png").getHeight()).isEqualTo(5);
        assertThat(readText(hud + "locator_bar_arrow_up.png.mcmeta")).isEqualTo(metadata);
        assertThat(readPng(hud + "locator_bar_arrow_down.png").getHeight()).isEqualTo(5);
        assertThat(readText(hud + "locator_bar_arrow_down.png.mcmeta")).isEqualTo("{oops");
    }

    @Test
    void format59NormalizesLenientStrictLoaderJsonAndDropsUnreadableFiles() throws IOException {
        writePack(58);
        String hud = GUI + "hud/";
        writeArrow(hud + "locator_bar_arrow_up.png", 15, 5);
        String strict = "{\"variants\":{\"\":{\"model\":\"minecraft:block/stone\"}}}";
        writeText(MC + "blockstates/stone.json",
                "{ // comment\n  \"variants\": { \"\": { \"model\": \"minecraft:block/stone\" }, }\n}");
        writeText("assets/custom_pack/items/foo.json",
                "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"custom_pack:item/foo\",}}");
        writeText(MC + "blockstates/oak.json", strict);
        String language = "{ // not one of the four loaders\n \"block.minecraft.stone\": \"Stone\", }";
        writeText(MC + "lang/en_us.json", language);
        writeText(MC + "post_effect/broken.json", "{'targets': {}}");

        List<String> warnings = upgrade(59);

        assertThat(warnings).isNotEmpty();
        String blockstate = readText(MC + "blockstates/stone.json");
        Json.parseStrict(blockstate);
        assertThat(Json.parseObject(blockstate).get("variants")).isNotNull();
        String item = readText("assets/custom_pack/items/foo.json");
        Json.parseStrict(item);
        assertThat(Json.parseObject(item).get("model")).isNotNull();
        assertThat(readText(MC + "blockstates/oak.json")).isEqualTo(strict);
        assertThat(readText(MC + "lang/en_us.json")).isEqualTo(language);
        assertThat(exists(MC + "post_effect/broken.json")).isFalse();
        assertThat(readPng(hud + "locator_bar_arrow_up.png").getWidth()).isEqualTo(15);
        assertThat(readPng(hud + "locator_bar_arrow_up.png").getHeight()).isEqualTo(5);
    }

    // ------------------------------------------------------------------ 60

    @Test
    void format60SquaresPanoramaFacesEvenWithStaticSidecar() throws IOException {
        writePack(59);
        writeFaces(8, 4);
        writeText(PANORAMA + "0.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(60);

        for (int i = 0; i < 6; i++) {
            BufferedImage face = readPng(PANORAMA + i + ".png");
            assertThat(face.getWidth()).isEqualTo(8);
            assertThat(face.getHeight()).isEqualTo(8);
        }
        assertThat(readText(PANORAMA + "0.png.mcmeta")).contains("blur");
    }

    @Test
    void format60RemovesAnimatedPanoramaFaces() throws IOException {
        writePack(59);
        writeFaces(8, 4);
        writeText(PANORAMA + "2.png.mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(60);

        assertThat(warnings).isNotEmpty();
        for (int i = 0; i < 6; i++) {
            assertThat(exists(PANORAMA + i + ".png")).isFalse();
        }
    }

    @Test
    void format60RemovesInconsistentPanoramaFaces() throws IOException {
        writePack(59);
        writeFaces(8, 4);
        writePng(PANORAMA + "3.png", 8, 8);

        List<String> warnings = upgrade(60);

        assertThat(warnings).isNotEmpty();
        for (int i = 0; i < 6; i++) {
            assertThat(exists(PANORAMA + i + ".png")).isFalse();
        }
    }

    @Test
    void format60RemovesIncompletePanoramaFaces() throws IOException {
        writePack(59);
        for (int i = 0; i < 3; i++) {
            writePng(PANORAMA + i + ".png", 8, 4);
        }

        List<String> warnings = upgrade(60);

        assertThat(warnings).isNotEmpty();
        for (int i = 0; i < 3; i++) {
            assertThat(exists(PANORAMA + i + ".png")).isFalse();
        }
    }

    @Test
    void format60CreatesGuiAtlasAndMigratesMobEffectSources() throws IOException {
        writePack(59);
        writeText(ATLASES + "mob_effects.json",
                "{\"sources\":[{\"type\":\"directory\",\"source\":\"mob_effect\",\"prefix\":\"\"},"
                        + "{\"type\":\"single\",\"resource\":\"minecraft:textures/mob_effect/custom.png\",\"sprite\":\"custom\"}]}");

        List<String> warnings = upgrade(60);

        assertThat(warnings).isNotEmpty();
        Map<String, Object> gui = readJson(ATLASES + "gui.json");
        List<?> sources = list(gui.get("sources"));
        assertThat(sources).hasSize(3);
        assertThat(map(sources.get(0)).get("source")).isEqualTo("gui/sprites");
        assertThat(map(sources.get(1)).get("prefix")).isEqualTo("mob_effect/");
        assertThat(map(sources.get(2)).get("sprite")).isEqualTo("mob_effect/custom");
        assertThat(exists(ATLASES + "mob_effects.json")).isFalse();
    }

    @Test
    void format60AppendsMobEffectSourcesToExistingGuiAtlas() throws IOException {
        writePack(59);
        writeText(ATLASES + "mob_effects.json",
                "{\"sources\":[{\"type\":\"single\",\"resource\":\"minecraft:textures/mob_effect/custom.png\",\"sprite\":\"custom\"}]}");
        writeText(ATLASES + "gui.json",
                "{\"filter\":{\"type\":\"blur\"},\"sources\":[{\"type\":\"directory\",\"source\":\"gui/sprites\",\"prefix\":\"\"}]}");

        upgrade(60);

        Map<String, Object> gui = readJson(ATLASES + "gui.json");
        assertThat(gui).containsKey("filter");
        assertThat(map(gui.get("filter")).get("type")).isEqualTo("blur");
        List<?> sources = list(gui.get("sources"));
        assertThat(sources).hasSize(2);
        assertThat(map(sources.get(0)).get("source")).isEqualTo("gui/sprites");
        assertThat(map(sources.get(1)).get("sprite")).isEqualTo("mob_effect/custom");
        assertThat(exists(ATLASES + "mob_effects.json")).isFalse();
    }

    @Test
    void format60RemovesUnsupportedMobEffectAtlasWithoutCreatingGuiAtlas() throws IOException {
        writePack(59);
        writeText(ATLASES + "mob_effects.json",
                "{\"sources\":[{\"type\":\"paletted_permutations\",\"resource\":\"minecraft:test\"}]}");

        List<String> warnings = upgrade(60);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(ATLASES + "mob_effects.json")).isFalse();
        assertThat(exists(ATLASES + "gui.json")).isFalse();
    }

    @Test
    void format60RemovesLegacyFogIncludeAndDependentStages() throws IOException {
        writePack(59);
        writeText(SHADERS + "include/fog.glsl", LEGACY_FOG);
        writeText(CORE + "position.vsh",
                "#version 150\n#moj_import <minecraft:fog.glsl>\nvoid main() { gl_Position = linear_fog(vec4(1.0)); }\n");

        List<String> warnings = upgrade(60);

        assertThat(warnings).isNotEmpty();
        assertThat(exists(SHADERS + "include/fog.glsl")).isFalse();
        assertThat(exists(CORE + "position.vsh")).isFalse();
    }

    @Test
    void format60KeepsModernFogInclude() throws IOException {
        writePack(59);
        writeText(SHADERS + "include/fog.glsl", MODERN_FOG);

        upgrade(60);

        assertThat(exists(SHADERS + "include/fog.glsl")).isTrue();
        assertThat(readText(SHADERS + "include/fog.glsl")).isEqualTo(MODERN_FOG);
    }

    @Test
    void format60RemovesDeadSoundEventAndPrunesUnsharedOggButKeepsSharedAndCustom() throws IOException {
        writePack(59);
        writeText(MC + "sounds.json", "{\"block.dried_ghast.hit\":{\"sounds\":["
                + "\"block/dried_ghast/hit1\",\"shared/hit\"]},"
                + "\"block.stone.break\":{\"sounds\":[\"block/stone/break1\"]},"
                + "\"custom.reuse\":{\"sounds\":[\"shared/hit\"]}}");
        writeText(MC + "sounds/block/dried_ghast/hit1.ogg", "hit1");
        writeText(MC + "sounds/block/stone/break1.ogg", "break");
        writeText(MC + "sounds/shared/hit.ogg", "shared");
        writeText("assets/custom/sounds.json", "{\"block.dried_ghast.hit\":{\"sounds\":[\"custom/hit\"]}}");
        writeText("assets/custom/sounds/custom/hit.ogg", "custom");

        List<String> warnings = upgrade(60);

        assertThat(warnings).isNotEmpty();
        Map<String, Object> sounds = readJson(MC + "sounds.json");
        assertThat(sounds).doesNotContainKey("block.dried_ghast.hit");
        assertThat(sounds).containsKey("block.stone.break");
        assertThat(sounds).containsKey("custom.reuse");
        assertThat(exists(MC + "sounds/block/dried_ghast/hit1.ogg")).isFalse();
        assertThat(exists(MC + "sounds/block/stone/break1.ogg")).isTrue();
        assertThat(exists(MC + "sounds/shared/hit.ogg")).isTrue();
        assertThat(readJson("assets/custom/sounds.json")).containsKey("block.dried_ghast.hit");
        assertThat(exists("assets/custom/sounds/custom/hit.ogg")).isTrue();
    }

    // ------------------------------------------------------------------ 61

    @Test
    void format61GuardsLightmapExpandsCloudsAndAddsFogToCrumblingAndMovingBlock() throws IOException {
        writePack(60);
        writeText(CORE + "entity.vsh", entityLightmap());
        writeText(CLOUDS, cloudsLegacy());
        writeText(CORE + "rendertype_crumbling.vsh", crumblingVertex());
        writeText(CORE + "rendertype_crumbling.fsh", crumblingFragment());
        writeText(CORE + "rendertype_translucent_moving_block.vsh", crumblingVertex());
        writeText(CORE + "rendertype_translucent_moving_block.fsh", crumblingFragment());

        List<String> warnings = upgrade(61);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(CORE + "entity.vsh")).contains(
                "    #ifndef EMISSIVE\n    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);\n    #endif");

        String migratedClouds = readText(CLOUDS);
        assertThat(count(migratedClouds, "vec3(")).isEqualTo(36);
        assertThat(migratedClouds).doesNotContain("gl_InstanceID");
        assertThat(migratedClouds).contains("    vec3(0, 0, 0),\n    vec3(0, 1, 0),\n    vec3(0, 2, 0),\n"
                + "    vec3(0, 2, 0),\n    vec3(0, 3, 0),\n    vec3(0, 0, 0),");
        assertThat(migratedClouds).contains("vec3(5, 0, 0)\n);");
        assertThat(migratedClouds).contains("int quadVertex = gl_VertexID % 6;\n    int index = (gl_VertexID / 6) * 3;");
        assertThat(migratedClouds).contains("vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)]");

        String vertex = readText(CORE + "rendertype_crumbling.vsh");
        assertThat(vertex).contains("#moj_import <minecraft:fog.glsl>\n#moj_import <minecraft:dynamictransforms.glsl>");
        assertThat(vertex).contains("out float sphericalVertexDistance;\nout float cylindricalVertexDistance;\nout vec4 vertexColor;");
        assertThat(vertex).contains("    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n\n"
                + "    sphericalVertexDistance = fog_spherical_distance(Position);\n"
                + "    cylindricalVertexDistance = fog_cylindrical_distance(Position);\n"
                + "    vertexColor = Color;");
        String fragment = readText(CORE + "rendertype_crumbling.fsh");
        assertThat(fragment).contains("in float sphericalVertexDistance;\nin float cylindricalVertexDistance;\nin vec4 vertexColor;");
        assertThat(fragment).doesNotContain("fragColor = color * ColorModulator;");
        assertThat(fragment).contains("    color = color * ColorModulator;\n"
                + "    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, "
                + "FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);");

        assertThat(readText(CORE + "rendertype_translucent_moving_block.vsh"))
                .contains("#moj_import <minecraft:fog.glsl>")
                .contains("sphericalVertexDistance = fog_spherical_distance(Position);");
        assertThat(readText(CORE + "rendertype_translucent_moving_block.fsh"))
                .contains("fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, "
                        + "FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);");
    }

    @Test
    void format61LeavesGuardedEntityPartialCloudsAndLegacyFogIncludeStagesUnchanged() throws IOException {
        writePack(60);
        String guarded = shader(
                "#version 150",
                "",
                "uniform sampler2D Sampler2;",
                "",
                "out vec4 lightMapColor;",
                "",
                "void main() {",
                "    #ifndef EMISSIVE",
                "    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);",
                "    #endif",
                "}");
        writeText(CORE + "entity.vsh", guarded);
        String partial = cloudsLegacy().replace("? 3 - gl_VertexID : gl_VertexID)]",
                "? 3 - gl_VertexID : 0)]");
        writeText(CLOUDS, partial);
        String legacyFog = "float linear_fog(float f) {\n    return f;\n}\n";
        writeText(SHADERS + "include/fog.glsl", legacyFog);
        writeText(CORE + "rendertype_crumbling.fsh", crumblingFragment());

        List<String> warnings = upgrade(61);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(CORE + "entity.vsh")).isEqualTo(guarded);
        assertThat(readText(CLOUDS)).isEqualTo(partial);
        assertThat(readText(CORE + "rendertype_crumbling.fsh")).isEqualTo(crumblingFragment());
        assertThat(readText(SHADERS + "include/fog.glsl")).isEqualTo(legacyFog);
    }

    @Test
    void format61LeavesEntityLightmapWithExtraUseUnguarded() throws IOException {
        writePack(60);
        String entity = shader(
                "#version 150",
                "",
                "uniform sampler2D Sampler2;",
                "",
                "out vec4 lightMapColor;",
                "",
                "void main() {",
                "    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);",
                "    lightMapColor.rgb = vec3(1.0);",
                "}");
        writeText(CORE + "entity.vsh", entity);

        List<String> warnings = upgrade(61);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(CORE + "entity.vsh")).isEqualTo(entity);
        assertThat(readText(CORE + "entity.vsh")).doesNotContain("#ifndef EMISSIVE");
    }

    // ------------------------------------------------------------------ 63

    @Test
    void format63RoundTripsSixtyOneCloudExpansionToIndexedTable() throws IOException {
        writePack(60);
        writeText(CLOUDS, cloudsLegacy());

        List<String> warnings = upgrade(63);

        assertThat(warnings).isNotEmpty();
        String migrated = readText(CLOUDS);
        assertThat(count(migrated, "vec3(")).isEqualTo(24);
        assertThat(migrated).doesNotContain("gl_InstanceID");
        assertThat(table(migrated)).isEqualTo(table(cloudsLegacy()));
        assertThat(migrated).contains("int quadVertex = gl_VertexID % 4;");
        assertThat(migrated).contains("int index = (gl_VertexID / 4) * 3;");
        assertThat(migrated).contains("vertices[(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)]");
    }

    @Test
    void format63KeepsAlreadyIndexedCloudShaderUnchanged() throws IOException {
        writePack(62);
        String current = clouds63();
        writeText(CLOUDS, current);

        upgrade(63);

        assertThat(readText(CLOUDS)).isEqualTo(current);
    }

    @Test
    void format63ReportsAndKeepsNonStandardSixVertexCloudShader() throws IOException {
        writePack(62);
        String partial = clouds61().replace("    vec3(5, 0, 0)\n);", "    vec3(9, 9, 9)\n);");
        writeText(CLOUDS, partial);

        List<String> warnings = upgrade(63);

        assertThat(warnings).isNotEmpty();
        assertThat(readText(CLOUDS)).isEqualTo(partial);
    }

    @Test
    void format63RewritesPlayerHeadSpecialModelsAndKeepsOtherOrTexturedHeads() throws IOException {
        writePack(62);
        writeText(ITEMS + "player_head.json", head("player", null));
        writeText("assets/mypack/items/custom_head.json", head("player", null));
        String skeleton = head("skeleton", null);
        writeText(ITEMS + "skeleton_head.json", skeleton);
        writeText(ITEMS + "current_head.json", CURRENT_PLAYER_HEAD);
        String textured = head("player", "mypack:item/custom_head");
        writeText(ITEMS + "textured_head.json", textured);

        List<String> warnings = upgrade(63);

        assertThat(warnings).isNotEmpty();
        Map<String, Object> player = specialModel(ITEMS + "player_head.json");
        assertThat(player.get("type")).isEqualTo("minecraft:player_head");
        assertThat(player).doesNotContainKey("kind");
        Map<String, Object> custom = specialModel("assets/mypack/items/custom_head.json");
        assertThat(custom.get("type")).isEqualTo("minecraft:player_head");
        assertThat(custom).doesNotContainKey("kind");
        assertThat(readText(ITEMS + "skeleton_head.json")).isEqualTo(skeleton);
        assertThat(readText(ITEMS + "current_head.json")).isEqualTo(CURRENT_PLAYER_HEAD);
        assertThat(readText(ITEMS + "textured_head.json")).isEqualTo(textured);
    }

    // ------------------------------------------------------------------ helpers

    private static String invertEffect51() {
        return "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"program\":\"minecraft:post/invert\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"InverseAmount\",\"values\":[0.8]}]},"
                + "{\"program\":\"minecraft:post/blit\",\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],"
                + "\"output\":\"minecraft:main\"}]}";
    }

    private static String blurEffect57() {
        return "{\"targets\":{\"swap\":{}},\"passes\":["
                + "{\"vertex_shader\":\"minecraft:post/blur\",\"fragment_shader\":\"minecraft:post/box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\",\"uniforms\":[{\"name\":\"BlurDir\",\"type\":\"vec2\",\"values\":[1.0,0.0]}]},"
                + "{\"vertex_shader\":\"minecraft:post/blit\",\"fragment_shader\":\"minecraft:post/blit\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"swap\"}],\"output\":\"minecraft:main\"}]}";
    }

    private void assertCowExpanded(String relative) throws IOException {
        BufferedImage image = readPng(ENTITY + relative);
        assertThat(image.getWidth()).isEqualTo(64);
        assertThat(image.getHeight()).isEqualTo(64);
        assertThat(image.getRGB(5, 7)).isEqualTo(OTHER);
        assertThat(image.getRGB(5, 31)).isEqualTo(OPAQUE);
        assertThat(image.getRGB(5, 32)).isEqualTo(0);
    }

    private static BufferedImage marked(int width, int height) {
        BufferedImage image = solid(width, height, OPAQUE);
        image.setRGB(5, 7, OTHER);
        return image;
    }

    private static BufferedImage solid(int width, int height, int color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, color);
            }
        }
        return image;
    }

    private void writeImage(String relative, int width, int height, int x, int y, int argb) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(x, y, argb);
        writePng(relative, image);
    }

    private void writeArrow(String relative, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, x < width / 2 ? 0xFFA00000 : 0xFF00B000);
            }
        }
        writePng(relative, image);
    }

    private void writeFaces(int width, int height) throws IOException {
        for (int i = 0; i < 6; i++) {
            writePng(PANORAMA + i + ".png", width, height);
        }
    }

    private Map<String, Object> pass(String effect, int index) throws IOException {
        Map<String, Object> parsed = readJson(EFFECTS + effect + ".json");
        return map(list(parsed.get("passes")).get(index));
    }

    private static Map<String, Object> uniform52(Map<String, Object> pass, String name) {
        for (Object value : list(pass.get("uniforms"))) {
            Map<String, Object> uniform = map(value);
            if (name.equals(uniform.get("name"))) {
                return uniform;
            }
        }
        throw new AssertionError("missing uniform " + name);
    }

    private static List<?> values52(Map<String, Object> pass, String name) {
        return list(uniform52(pass, name).get("values"));
    }

    private static List<?> block57(Map<String, Object> pass, String block) {
        return list(map(pass.get("uniforms")).get(block));
    }

    private static Map<String, Object> uniform57(Map<String, Object> pass, String block, String name) {
        for (Object value : block57(pass, block)) {
            Map<String, Object> uniform = map(value);
            if (name.equals(uniform.get("name"))) {
                return uniform;
            }
        }
        throw new AssertionError("missing uniform " + block + "." + name);
    }

    private static List<?> values57(Map<String, Object> uniform) {
        Object value = uniform.get("value");
        return value instanceof List ? list(value) : Collections.singletonList(value);
    }

    private static List<String> names57(List<?> entries) {
        List<String> names = new ArrayList<String>();
        for (Object entry : entries) {
            names.add((String) map(entry).get("name"));
        }
        return names;
    }

    private static float number(List<?> values, int index) {
        return ((Number) values.get(index)).floatValue();
    }

    private Map<String, Object> specialModel(String relative) throws IOException {
        Map<String, Object> root = readJson(relative);
        Map<String, Object> outer = map(root.get("model"));
        return map(outer.get("model"));
    }

    private static String head(String kind, String texture) {
        StringBuilder builder = new StringBuilder();
        builder.append("{\n  \"model\": {\n    \"type\": \"minecraft:special\",\n");
        builder.append("    \"base\": \"minecraft:item/template_skull\",\n    \"model\": {\n");
        builder.append("      \"type\": \"minecraft:head\",\n      \"kind\": \"").append(kind).append("\"");
        if (texture != null) {
            builder.append(",\n      \"texture\": \"").append(texture).append("\"");
        }
        builder.append("\n    }\n  }\n}\n");
        return builder.toString();
    }

    private static String entityLightmap() {
        return shader(
                "#version 150",
                "",
                "uniform sampler2D Sampler2;",
                "",
                "out vec4 lightMapColor;",
                "",
                "void main() {",
                "    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);",
                "}");
    }

    private static String crumblingVertex() {
        return shader(
                "#version 150",
                "",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "#moj_import <minecraft:projection.glsl>",
                "",
                "in vec3 Position;",
                "in vec4 Color;",
                "",
                "out vec4 vertexColor;",
                "",
                "void main() {",
                "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
                "",
                "    vertexColor = Color;",
                "}");
    }

    private static String crumblingFragment() {
        return shader(
                "#version 150",
                "",
                "#moj_import <minecraft:dynamictransforms.glsl>",
                "",
                "uniform sampler2D Sampler0;",
                "",
                "in vec4 vertexColor;",
                "",
                "out vec4 fragColor;",
                "",
                "void main() {",
                "    vec4 color = texture(Sampler0, texCoord0) * vertexColor;",
                "    fragColor = color * ColorModulator;",
                "}");
    }

    private static String cloudsLegacy() {
        StringBuilder builder = new StringBuilder();
        builder.append("#version 150\n\nconst vec3[] vertices = vec3[](\n");
        for (int face = 0; face < 6; face++) {
            for (int vertex = 0; vertex < 4; vertex++) {
                builder.append("    vec3(").append(face).append(", ").append(vertex).append(", 0)");
                builder.append(face == 5 && vertex == 3 ? "\n" : ",\n");
            }
        }
        builder.append(");\n\nvoid main() {\n");
        builder.append("    int index = gl_InstanceID * 3;\n");
        builder.append("    vec3 faceVertex = vertices[(direction * 4) + (isInsideFace ? 3 - gl_VertexID : gl_VertexID)];\n");
        builder.append("}\n");
        return builder.toString();
    }

    private static String clouds61() {
        StringBuilder builder = new StringBuilder();
        builder.append("#version 150\n\nconst vec3[] vertices = vec3[](\n");
        for (int face = 0; face < 6; face++) {
            int[] order = { 0, 1, 2, 2, 3, 0 };
            for (int i = 0; i < order.length; i++) {
                builder.append("    vec3(").append(face).append(", ").append(order[i]).append(", 0)");
                builder.append(face == 5 && i == 5 ? "\n" : ",\n");
            }
        }
        builder.append(");\n\nvoid main() {\n");
        builder.append("    int quadVertex = gl_VertexID % 6;\n");
        builder.append("    int index = (gl_VertexID / 6) * 3;\n");
        builder.append("    vec3 faceVertex = vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)];\n");
        builder.append("}\n");
        return builder.toString();
    }

    private static String clouds63() {
        return cloudsLegacy().replace("gl_InstanceID * 3", "(gl_VertexID / 4) * 3")
                .replace("    int index = (gl_VertexID / 4) * 3;\n",
                        "    int quadVertex = gl_VertexID % 4;\n    int index = (gl_VertexID / 4) * 3;\n")
                .replace("(direction * 4) + (isInsideFace ? 3 - gl_VertexID : gl_VertexID)",
                        "(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)");
    }

    private static String table(String shader) {
        int start = shader.indexOf("vec3[](") + "vec3[](".length();
        int end = shader.indexOf("\n);", start);
        return shader.substring(start, end);
    }

    private static int count(String text, String needle) {
        int total = 0;
        int from = 0;
        while ((from = text.indexOf(needle, from)) >= 0) {
            total++;
            from += needle.length();
        }
        return total;
    }

    private static String shader(String... lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines[i]);
        }
        return builder.toString();
    }

    private static Map<String, Object> map(Object value) {
        return JsonAccess.object(value);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value) {
        return (List<Object>) value;
    }
}
