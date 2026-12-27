package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 73.0–81.0 的原版资源包迁移行为：物品/方块图集、Globals、lightmap、实体贴图、
 * 演示界面、物品/实体着色器程序和 81.0 的半透明层与底色精灵。
 */
class ModernUpgrade73To81BehaviorTest extends PackUpgradeFixture {

    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String GLOBALS = "assets/minecraft/shaders/include/globals.glsl";
    private static final String LIGHTMAP = CORE + "lightmap.fsh";
    private static final String ITEM_VSH = CORE + "item.vsh";
    private static final String ITEM_FSH = CORE + "item.fsh";
    private static final String ENTITY_FSH = CORE + "entity.fsh";
    private static final String OLD_ITEM_VSH = CORE + "rendertype_item_entity_translucent_cull.vsh";
    private static final String OLD_ITEM_FSH = CORE + "rendertype_item_entity_translucent_cull.fsh";
    private static final String GUI = "assets/minecraft/textures/gui/";

    private static final String OLD_ITEM_FRAGMENT = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:fog.glsl>\n"
            + "#moj_import <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "uniform sampler2D Sampler0;\n"
            + "\n"
            + "in float sphericalVertexDistance;\n"
            + "in float cylindricalVertexDistance;\n"
            + "in vec4 vertexColor;\n"
            + "in vec2 texCoord0;\n"
            + "in vec2 texCoord1;\n"
            + "\n"
            + "out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
            + "    if (color.a < 0.1) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    fragColor = color;\n"
            + "}\n";

    private static final String VANILLA_ENTITY_FRAGMENT = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:fog.glsl>\n"
            + "#moj_import <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "uniform sampler2D Sampler0;\n"
            + "\n"
            + "in float sphericalVertexDistance;\n"
            + "in float cylindricalVertexDistance;\n"
            + "#ifdef PER_FACE_LIGHTING\n"
            + "in vec4 vertexPerFaceColorBack;\n"
            + "in vec4 vertexPerFaceColorFront;\n"
            + "#else\n"
            + "in vec4 vertexColor;\n"
            + "#endif\n"
            + "\n"
            + "in vec2 texCoord0;\n"
            + "\n"
            + "out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    vec4 color = texture(Sampler0, texCoord0);\n"
            + "#ifdef PER_FACE_LIGHTING\n"
            + "    color *= (gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack) * ColorModulator;\n"
            + "#else\n"
            + "    color *= vertexColor * ColorModulator;\n"
            + "#endif\n"
            + "    fragColor = color;\n"
            + "}\n";

    private String vanilla(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/lightmap/" + name)) {
            assertThat(in).as(name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void assertPinned(Map<String, Object> textures, String key, String sprite) {
        Object value = textures.get(key);
        assertThat(value).as(key).isInstanceOf(Map.class);
        Map<?, ?> pinned = (Map<?, ?>) value;
        assertThat(pinned.get("sprite")).isEqualTo(sprite);
        assertThat(pinned.get("force_translucent")).isEqualTo(Boolean.TRUE);
    }

    private Map<String, Object> texturesOf(String relative) throws IOException {
        return JsonAccess.object(readJson(relative), "textures");
    }

    // ------------------------------------------------------------------ 73.0

    @Test
    void format73MigratesMixedItemModelChainIntoItemsAtlasAndCopiesSidecar() throws IOException {
        writePack(72);
        String itemsEntry = "assets/minecraft/items/test_item.json";
        String model = "assets/minecraft/models/item/test_item.json";
        String parent = "assets/minecraft/models/item/test_parent.json";
        writeText(itemsEntry, "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/test_item\"}}");
        writeText(model, "{\"parent\":\"minecraft:item/test_parent\"}");
        writeText(parent, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/test_overlay\"}}");
        writeText("assets/minecraft/textures/item/test_base.png", "base-png");
        writeText("assets/minecraft/textures/block/test_overlay.png", "overlay-png");
        writeText("assets/minecraft/textures/block/test_overlay.png.mcmeta",
                "{\"animation\":{\"frametime\":2}}");

        upgrade(73, 0);

        assertThat(readText("assets/minecraft/textures/item/test_overlay.png")).isEqualTo("overlay-png");
        assertThat(readText("assets/minecraft/textures/item/test_overlay.png.mcmeta"))
                .isEqualTo("{\"animation\":{\"frametime\":2}}");
        assertThat(readText("assets/minecraft/textures/block/test_overlay.png")).isEqualTo("overlay-png");
        Map<String, Object> parentTextures = texturesOf(parent);
        assertThat(parentTextures.get("layer0")).isEqualTo("minecraft:item/test_base");
        assertThat(parentTextures.get("layer1")).isEqualTo("item/test_overlay");
        assertThat(JsonAccess.string(readJson(model), "parent", null))
                .isEqualTo("minecraft:item/test_parent");
    }

    @Test
    void format73MigratesElementsBasedItemModelIntoBlocksAtlas() throws IOException {
        writePack(72);
        writeText("assets/minecraft/items/test_block_item.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/test_block_item\"}}");
        String model = "assets/minecraft/models/item/test_block_item.json";
        writeText(model, "{\"elements\":[],\"textures\":{\"0\":\"minecraft:item/test_base\","
                + "\"particle\":\"minecraft:block/test_overlay\"}}");
        writeText("assets/minecraft/textures/item/test_base.png", "base-png");
        writeText("assets/minecraft/textures/item/test_base.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(73, 0);

        assertThat(readText("assets/minecraft/textures/block/test_base.png")).isEqualTo("base-png");
        assertThat(readText("assets/minecraft/textures/block/test_base.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":false}}");
        assertThat(readText("assets/minecraft/textures/item/test_base.png")).isEqualTo("base-png");
        Map<String, Object> textures = texturesOf(model);
        assertThat(textures.get("0")).isEqualTo("block/test_base");
        assertThat(textures.get("particle")).isEqualTo("minecraft:block/test_overlay");
    }

    @Test
    void format73KeepsReferencesWhenTargetExistsOrSourceIsMissing() throws IOException {
        writePack(72);
        writeText("assets/minecraft/items/test_item.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/test_item\"}}");
        String model = "assets/minecraft/models/item/test_item.json";
        writeText(model, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/overlay_existing\","
                + "\"layer2\":\"minecraft:block/missing\"}}");
        writeText("assets/minecraft/textures/item/test_base.png", "base-png");
        writeText("assets/minecraft/textures/block/overlay_existing.png", "overlay-png");
        writeText("assets/minecraft/textures/item/overlay_existing.png", "author-item-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(readText("assets/minecraft/textures/item/overlay_existing.png"))
                .isEqualTo("author-item-png");
        assertThat(exists("assets/minecraft/textures/item/missing.png")).isFalse();
        Map<String, Object> textures = texturesOf(model);
        assertThat(textures.get("layer0")).isEqualTo("minecraft:item/test_base");
        assertThat(textures.get("layer1")).isEqualTo("minecraft:block/overlay_existing");
        assertThat(textures.get("layer2")).isEqualTo("minecraft:block/missing");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format73LeavesSharedBlockEntrypointCustomNamespaceAndUnreferencedModelsAlone() throws IOException {
        writePack(72);
        writeText("assets/minecraft/items/test_item.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/shared\"}}");
        writeText("assets/minecraft/items/custom_item.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/custom_ref\"}}");
        writeText("assets/minecraft/items/nonmixed_item.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/nonmixed\"}}");
        writeText("assets/minecraft/blockstates/test_block.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:item/shared\"}}}");
        String shared = "assets/minecraft/models/item/shared.json";
        writeText(shared, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/overlay\"}}");
        String custom = "assets/minecraft/models/item/custom_ref.json";
        writeText(custom, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"custom:block/overlay\"}}");
        String unreferenced = "assets/minecraft/models/item/unreferenced.json";
        writeText(unreferenced, "{\"textures\":{\"layer0\":\"minecraft:item/test_base\","
                + "\"layer1\":\"minecraft:block/overlay\"}}");
        String nonMixed = "assets/minecraft/models/item/nonmixed.json";
        writeText(nonMixed, "{\"textures\":{\"layer0\":\"minecraft:block/overlay\"}}");
        writeText("assets/minecraft/textures/item/test_base.png", "base-png");
        writeText("assets/minecraft/textures/block/overlay.png", "overlay-png");

        List<String> warnings = upgrade(73, 0);

        assertThat(exists("assets/minecraft/textures/item/overlay.png")).isFalse();
        assertThat(texturesOf(shared).get("layer1")).isEqualTo("minecraft:block/overlay");
        assertThat(texturesOf(custom).get("layer1")).isEqualTo("custom:block/overlay");
        assertThat(texturesOf(unreferenced).get("layer1")).isEqualTo("minecraft:block/overlay");
        assertThat(texturesOf(nonMixed).get("layer0")).isEqualTo("minecraft:block/overlay");
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 74.0

    @Test
    void format74MigratesBlockVariantsAndMultipartModelsWithParentChainAndSidecar() throws IOException {
        writePack(73);
        writeText("assets/minecraft/blockstates/test_block.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/test_block\"}},"
                        + "\"multipart\":[{\"apply\":{\"model\":\"minecraft:block/test_second\"}}]}");
        String model = "assets/minecraft/models/block/test_block.json";
        writeText(model, "{\"parent\":\"minecraft:block/test_parent\","
                + "\"textures\":{\"all\":\"item/test_texture\"}}");
        String parent = "assets/minecraft/models/block/test_parent.json";
        writeText(parent, "{\"textures\":{\"particle\":\"minecraft:item/test_texture\"}}");
        String second = "assets/minecraft/models/block/test_second.json";
        writeText(second, "{\"textures\":{\"all\":\"minecraft:item/test_texture\"}}");
        writeText("assets/minecraft/textures/item/test_texture.png", "item-png");
        writeText("assets/minecraft/textures/item/test_texture.png.mcmeta",
                "{\"animation\":{\"frametime\":2}}");

        upgrade(74, 0);

        assertThat(readText("assets/minecraft/textures/block/test_texture.png")).isEqualTo("item-png");
        assertThat(readText("assets/minecraft/textures/block/test_texture.png.mcmeta"))
                .isEqualTo("{\"animation\":{\"frametime\":2}}");
        assertThat(readText("assets/minecraft/textures/item/test_texture.png")).isEqualTo("item-png");
        assertThat(texturesOf(model).get("all")).isEqualTo("block/test_texture");
        assertThat(texturesOf(parent).get("particle")).isEqualTo("block/test_texture");
        assertThat(texturesOf(second).get("all")).isEqualTo("block/test_texture");
    }

    @Test
    void format74KeepsReferenceWhenBlockTextureExistsOrItemSourceIsMissing() throws IOException {
        writePack(73);
        writeText("assets/minecraft/blockstates/test_block.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/test_block\"}}}");
        String model = "assets/minecraft/models/block/test_block.json";
        writeText(model, "{\"textures\":{\"all\":\"item/existing\",\"overlay\":\"item/missing\"}}");
        writeText("assets/minecraft/textures/item/existing.png", "item-png");
        writeText("assets/minecraft/textures/block/existing.png", "author-block-png");

        List<String> warnings = upgrade(74, 0);

        assertThat(readText("assets/minecraft/textures/block/existing.png"))
                .isEqualTo("author-block-png");
        assertThat(exists("assets/minecraft/textures/block/missing.png")).isFalse();
        Map<String, Object> textures = texturesOf(model);
        assertThat(textures.get("all")).isEqualTo("item/existing");
        assertThat(textures.get("overlay")).isEqualTo("item/missing");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format74LeavesSharedItemEntrypointCustomNamespaceAndUnreferencedModelsAlone() throws IOException {
        writePack(73);
        writeText("assets/minecraft/blockstates/test_block.json",
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/shared\"}}}");
        writeText("assets/minecraft/items/test_item.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:block/shared\"}}");
        String shared = "assets/minecraft/models/block/shared.json";
        writeText(shared, "{\"textures\":{\"all\":\"minecraft:item/test_texture\"}}");
        String custom = "assets/minecraft/models/block/custom.json";
        writeText(custom, "{\"textures\":{\"all\":\"custom:item/test_texture\"}}");
        String unreferenced = "assets/minecraft/models/block/unreferenced.json";
        writeText(unreferenced, "{\"textures\":{\"all\":\"item/test_texture\"}}");
        writeText("assets/minecraft/textures/item/test_texture.png", "item-png");

        List<String> warnings = upgrade(74, 0);

        assertThat(exists("assets/minecraft/textures/block/test_texture.png")).isFalse();
        assertThat(texturesOf(shared).get("all")).isEqualTo("minecraft:item/test_texture");
        assertThat(texturesOf(custom).get("all")).isEqualTo("custom:item/test_texture");
        assertThat(texturesOf(unreferenced).get("all")).isEqualTo("item/test_texture");
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 75.0

    @Test
    void format75AppendsUseRgssToThe74GlobalsLayout() throws IOException {
        writePack(74);
        writeText(GLOBALS, "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    ivec3 CameraBlockPos;\n"
                + "    vec3 CameraOffset;\n"
                + "    vec2 ScreenSize;\n"
                + "    float GlintAlpha;\n"
                + "    float GameTime;\n"
                + "    int MenuBlurRadius;\n"
                + "};\n");

        upgrade(75, 0);

        String migrated = readText(GLOBALS);
        assertThat(migrated).contains("int MenuBlurRadius;\n    int UseRgss;\n");
        assertThat(migrated).contains("    ivec3 CameraBlockPos;", "    vec3 CameraOffset;",
                "    vec2 ScreenSize;", "    float GlintAlpha;", "    float GameTime;");
        assertThat(migrated.indexOf("ivec3 CameraBlockPos;"))
                .isLessThan(migrated.indexOf("vec2 ScreenSize;"));
        assertThat(migrated.indexOf("int MenuBlurRadius;"))
                .isLessThan(migrated.indexOf("int UseRgss;"));
    }

    @Test
    void format75DeletesAGlobalsOverrideWhoseLayoutDiffers() throws IOException {
        writePack(74);
        writeText(GLOBALS, "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    vec2 ScreenSize;\n"
                + "    float Custom;\n"
                + "};\n");

        List<String> warnings = upgrade(75, 0);

        assertThat(exists(GLOBALS)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format75KeepsAlreadyAdaptedGlobalsAndIgnoresCustomNamespace() throws IOException {
        writePack(74);
        String adapted = "#version 330\n"
                + "layout(std140) uniform Globals {\n"
                + "    ivec3 CameraBlockPos;\n"
                + "    vec3 CameraOffset;\n"
                + "    vec2 ScreenSize;\n"
                + "    float GlintAlpha;\n"
                + "    float GameTime;\n"
                + "    int MenuBlurRadius;\n"
                + "    int UseRgss;\n"
                + "};\n";
        writeText(GLOBALS, adapted);
        String custom = "assets/mypack/shaders/include/globals.glsl";
        String customSource = "layout(std140) uniform Globals {\n    vec2 ScreenSize;\n};\n";
        writeText(custom, customSource);

        upgrade(75, 0);

        assertThat(readText(GLOBALS)).isEqualTo(adapted);
        assertThat(readText(custom)).isEqualTo(customSource);
    }

    // ------------------------------------------------------------------ 76.0

    @Test
    void format76ReplacesTheVanilla75LightmapWithThe76Body() throws IOException {
        writePack(75);
        writeText(LIGHTMAP, vanilla("lightmap-75.0.fsh"));

        upgrade(76, 0);

        assertThat(readText(LIGHTMAP)).isEqualTo(vanilla("lightmap-76.0.fsh"));
    }

    @Test
    void format76IgnoresAuthorCommentsWhenMatchingAndPreservesCrlf() throws IOException {
        writePack(75);
        String source = vanilla("lightmap-75.0.fsh")
                .replace("void main() {", "// author note\nvoid main() {")
                .replace("\n", "\r\n");
        writeText(LIGHTMAP, source);

        upgrade(76, 0);

        assertThat(readText(LIGHTMAP))
                .isEqualTo(vanilla("lightmap-76.0.fsh").replace("\n", "\r\n"));
    }

    @Test
    void format76DeletesAuthorModifiedLightmap() throws IOException {
        writePack(75);
        String modified = vanilla("lightmap-75.0.fsh")
                .replace("fragColor = vec4(color, 1.0);", "fragColor = vec4(color * 1.1, 1.0);");
        writeText(LIGHTMAP, modified);

        List<String> warnings = upgrade(76, 0);

        assertThat(exists(LIGHTMAP)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format76KeepsAlreadyAdaptedLightmapAndIgnoresCustomNamespace() throws IOException {
        writePack(75);
        String adapted = vanilla("lightmap-76.0.fsh");
        writeText(LIGHTMAP, adapted);
        String custom = "assets/mypack/shaders/core/lightmap.fsh";
        String customSource = vanilla("lightmap-75.0.fsh");
        writeText(custom, customSource);

        upgrade(76, 0);

        assertThat(readText(LIGHTMAP)).isEqualTo(adapted);
        assertThat(readText(custom)).isEqualTo(customSource);
    }

    // ------------------------------------------------------------------ 77.0

    @Test
    void format77MovesEntityTexturesAndVariantsWithMetadata() throws IOException {
        writePack(76);
        String bat = "assets/minecraft/textures/entity/bat.png";
        writeText(bat, "bat-pixels");
        writeText(bat + ".mcmeta", "{\"animation\":{\"frametime\":2}}");
        writeText("assets/minecraft/textures/entity/cat/all_black.png", "cat-pixels");
        writeText("assets/minecraft/textures/entity/turtle/big_sea_turtle.png", "turtle-pixels");

        upgrade(77, 0);

        assertThat(readText("assets/minecraft/textures/entity/bat/bat.png")).isEqualTo("bat-pixels");
        assertThat(readText("assets/minecraft/textures/entity/bat/bat.png.mcmeta"))
                .isEqualTo("{\"animation\":{\"frametime\":2}}");
        assertThat(exists(bat)).isFalse();
        assertThat(exists(bat + ".mcmeta")).isFalse();
        assertThat(readText("assets/minecraft/textures/entity/cat/cat_all_black.png"))
                .isEqualTo("cat-pixels");
        assertThat(exists("assets/minecraft/textures/entity/cat/all_black.png")).isFalse();
        assertThat(readText("assets/minecraft/textures/entity/turtle/turtle.png"))
                .isEqualTo("turtle-pixels");
        assertThat(exists("assets/minecraft/textures/entity/turtle/big_sea_turtle.png")).isFalse();
    }

    @Test
    void format77DeletesRebuiltRabbitTexturesAndSidecars() throws IOException {
        writePack(76);
        String[] variants = {
                "brown", "white", "black", "gold", "salt", "white_splotched", "toast", "caerbannog"
        };
        for (String variant : variants) {
            String rabbit = "assets/minecraft/textures/entity/rabbit/" + variant + ".png";
            writeText(rabbit, "rabbit-pixels");
        }
        writeText("assets/minecraft/textures/entity/rabbit/brown.png.mcmeta",
                "{\"animation\":{\"frametime\":1}}");

        List<String> warnings = upgrade(77, 0);

        for (String variant : variants) {
            assertThat(exists("assets/minecraft/textures/entity/rabbit/" + variant + ".png"))
                    .as(variant).isFalse();
        }
        assertThat(exists("assets/minecraft/textures/entity/rabbit/brown.png.mcmeta")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format77KeepsExistingDestinationsAndDropsLegacyFiles() throws IOException {
        writePack(76);
        String bat = "assets/minecraft/textures/entity/bat.png";
        String batMeta = bat + ".mcmeta";
        String target = "assets/minecraft/textures/entity/bat/bat.png";
        writeText(bat, "legacy-pixels");
        writeText(batMeta, "legacy-meta");
        writeText(target, "author-pixels");
        writeText(target + ".mcmeta", "author-meta");

        upgrade(77, 0);

        assertThat(readText(target)).isEqualTo("author-pixels");
        assertThat(readText(target + ".mcmeta")).isEqualTo("author-meta");
        assertThat(exists(bat)).isFalse();
        assertThat(exists(batMeta)).isFalse();
    }

    @Test
    void format77LeavesCustomNamespaceEntityTexturesAlone() throws IOException {
        writePack(76);
        String bat = "assets/mypack/textures/entity/bat.png";
        String rabbit = "assets/mypack/textures/entity/rabbit/brown.png";
        writeText(bat, "custom-bat");
        writeText(rabbit, "custom-rabbit");

        upgrade(77, 0);

        assertThat(readText(bat)).isEqualTo("custom-bat");
        assertThat(readText(rabbit)).isEqualTo("custom-rabbit");
    }

    // ------------------------------------------------------------------ 79.0

    @Test
    void format79RemovesDemoBackgroundAndKeepsOtherGuiAndCustomNamespace() throws IOException {
        writePack(78, 1);
        String demo = GUI + "demo_background.png";
        writeText(demo, "png");
        writeText(demo + ".mcmeta", "{}");
        writeText(GUI + "background.png", "png");
        String custom = "assets/mypack/textures/gui/demo_background.png";
        writeText(custom, "custom-png");

        List<String> warnings = upgrade(79, 0);

        assertThat(exists(demo)).isFalse();
        assertThat(exists(demo + ".mcmeta")).isFalse();
        assertThat(readText(GUI + "background.png")).isEqualTo("png");
        assertThat(readText(custom)).isEqualTo("custom-png");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format79RewritesVanillaLightmapSamplingToTexture() throws IOException {
        writePack(78, 1);
        String entity = CORE + "entity.vsh";
        writeText(entity, "void main() {\n"
                + "    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);\n"
                + "    vec4 other = texelFetch(Sampler2, ivec2(UV2) / 32, 0);\n"
                + "}\n");

        upgrade(79, 0);

        String result = readText(entity);
        assertThat(result).contains("lightMapColor = texture(Sampler2, UV2 / 16);");
        assertThat(result).doesNotContain("lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);");
        assertThat(result).contains("vec4 other = texelFetch(Sampler2, ivec2(UV2) / 32, 0);");
    }

    @Test
    void format79KeepsCustomLightmapSamplingAndCustomNamespaceShaders() throws IOException {
        writePack(78, 1);
        String customSample = "vec4 custom = texelFetch(Sampler2, ivec2(UV2) / 32, 0);\n";
        writeText(CORE + "armor.vsh", customSample);
        String customNamespace = "assets/mypack/shaders/core/entity.vsh";
        String customNamespaceSource = "vec4 light = texelFetch(Sampler2, UV2 / 16, 0);\n";
        writeText(customNamespace, customNamespaceSource);

        upgrade(79, 0);

        assertThat(readText(CORE + "armor.vsh")).isEqualTo(customSample);
        assertThat(readText(customNamespace)).isEqualTo(customNamespaceSource);
    }

    // ------------------------------------------------------------------ 80.0

    @Test
    void format80DeletesRetiredEntityAlphaAndDecalStagesOnlyInVanillaNamespace() throws IOException {
        writePack(79);
        for (String name : new String[]{"rendertype_entity_alpha", "rendertype_entity_decal"}) {
            writeText(CORE + name + ".vsh", "#version 330\nvoid main() {}\n");
            writeText(CORE + name + ".fsh", "#version 330\nvoid main() {}\n");
        }
        String custom = "assets/mypack/shaders/core/rendertype_entity_alpha.vsh";
        writeText(custom, "#version 330\n");

        List<String> warnings = upgrade(80, 0);

        for (String name : new String[]{"rendertype_entity_alpha", "rendertype_entity_decal"}) {
            assertThat(exists(CORE + name + ".vsh")).as(name + ".vsh").isFalse();
            assertThat(exists(CORE + name + ".fsh")).as(name + ".fsh").isFalse();
        }
        assertThat(readText(custom)).isEqualTo("#version 330\n");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format80MovesItemProgramToCoreItemAndStripsUnusedTexCoord1() throws IOException {
        writePack(79);
        String oldVshSource = "#version 330\nvoid main() {}\n";
        writeText(OLD_ITEM_VSH, oldVshSource);
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT);

        upgrade(80, 0);

        assertThat(exists(OLD_ITEM_VSH)).isFalse();
        assertThat(exists(OLD_ITEM_FSH)).isFalse();
        assertThat(readText(ITEM_VSH)).isEqualTo(oldVshSource);
        String migrated = readText(ITEM_FSH);
        assertThat(migrated).isEqualTo(OLD_ITEM_FRAGMENT.replace("in vec2 texCoord1;\n", ""));
        assertThat(migrated).doesNotContain("texCoord1");
        assertThat(migrated).contains("vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;");
    }

    @Test
    void format80MigratesItemFragmentEvenWhenOnlyTheFragmentShaderExists() throws IOException {
        writePack(79);
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT);

        upgrade(80, 0);

        assertThat(exists(OLD_ITEM_FSH)).isFalse();
        assertThat(exists(ITEM_VSH)).isFalse();
        assertThat(readText(ITEM_FSH))
                .isEqualTo(OLD_ITEM_FRAGMENT.replace("in vec2 texCoord1;\n", ""));
    }

    @Test
    void format80KeepsExistingCoreItemAndDeletesLegacyItemStages() throws IOException {
        writePack(79);
        writeText(OLD_ITEM_VSH, "#version 330\nvoid main() {}\n");
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT);
        String adapted = "#version 330\n// adapted\n";
        writeText(ITEM_VSH, adapted);
        writeText(ITEM_FSH, adapted);

        List<String> warnings = upgrade(80, 0);

        assertThat(exists(OLD_ITEM_VSH)).isFalse();
        assertThat(exists(OLD_ITEM_FSH)).isFalse();
        assertThat(readText(ITEM_VSH)).isEqualTo(adapted);
        assertThat(readText(ITEM_FSH)).isEqualTo(adapted);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format80DeletesItemFragmentWhenTexCoord1CannotBeStripped() throws IOException {
        writePack(79);
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT
                .replace("texture(Sampler0, texCoord0)", "texture(Sampler0, texCoord1)"));

        List<String> warnings = upgrade(80, 0);

        assertThat(exists(OLD_ITEM_FSH)).isFalse();
        assertThat(exists(ITEM_FSH)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format80InjectsDissolveIntoTheVanillaEntityFragment() throws IOException {
        writePack(79);
        writeText(ENTITY_FSH, VANILLA_ENTITY_FRAGMENT);

        upgrade(80, 0);

        String migrated = readText(ENTITY_FSH);
        assertThat(migrated).contains(
                "uniform sampler2D DissolveMaskSampler;",
                "#ifdef DISSOLVE",
                "vec4 faceVertexColor = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;",
                "vec4 faceVertexColor = vertexColor;",
                "if (faceVertexColor.a < texture(DissolveMaskSampler, texCoord0).a) {",
                "discard;",
                "faceVertexColor.a = 1.0;",
                "color *= faceVertexColor * ColorModulator;");
        assertThat(migrated).doesNotContain("color *= vertexColor * ColorModulator;");
        assertThat(migrated.indexOf("uniform sampler2D DissolveMaskSampler;"))
                .isLessThan(migrated.indexOf("void main()"));
    }

    @Test
    void format80LeavesCustomizedEntityFragmentAndCustomNamespaceShadersAlone() throws IOException {
        writePack(79);
        String custom = "#version 330\nuniform sampler2D Sampler0;\nvoid main() {\n"
                + "    vec4 color = texture(Sampler0, vec2(0.0));\n"
                + "    color *= vertexColor * ColorModulator;\n}\n";
        writeText(ENTITY_FSH, custom);
        String customEntity = "assets/mypack/shaders/core/entity.fsh";
        writeText(customEntity, VANILLA_ENTITY_FRAGMENT);

        List<String> warnings = upgrade(80, 0);

        assertThat(readText(ENTITY_FSH)).isEqualTo(custom);
        assertThat(readText(customEntity)).isEqualTo(VANILLA_ENTITY_FRAGMENT);
        assertThat(warnings).isNotEmpty();
    }

    // ------------------------------------------------------------------ 81.0

    @Test
    void format81PinsGlassPaneAndDustTexturesWhileKeepingParticleAndSlots() throws IOException {
        writePack(80);
        String glass = "assets/minecraft/models/block/glass.json";
        writeText(glass, "{\"parent\":\"minecraft:block/cube_all\","
                + "\"textures\":{\"particle\":\"minecraft:block/glass\",\"all\":\"minecraft:block/glass\"}}");
        String pane = "assets/minecraft/models/block/red_stained_glass_pane_post.json";
        writeText(pane, "{\"parent\":\"minecraft:block/template_glass_pane_post\","
                + "\"textures\":{\"edge\":\"minecraft:block/red_stained_glass_pane_top\","
                + "\"pane\":\"minecraft:block/red_stained_glass\",\"slot\":\"#pane\"}}");
        String dust = "assets/minecraft/models/block/redstone_dust_dot.json";
        writeText(dust, "{\"textures\":{\"particle\":\"block/redstone_dust_dot\","
                + "\"line\":\"block/redstone_dust_dot\",\"overlay\":\"block/redstone_dust_overlay\"}}");

        upgrade(81, 0);

        Map<String, Object> glassTextures = texturesOf(glass);
        assertPinned(glassTextures, "all", "minecraft:block/glass");
        assertThat(glassTextures.get("particle")).isEqualTo("minecraft:block/glass");
        Map<String, Object> paneTextures = texturesOf(pane);
        assertPinned(paneTextures, "edge", "minecraft:block/red_stained_glass_pane_top");
        assertPinned(paneTextures, "pane", "minecraft:block/red_stained_glass");
        assertThat(paneTextures.get("slot")).isEqualTo("#pane");
        Map<String, Object> dustTextures = texturesOf(dust);
        assertPinned(dustTextures, "line", "block/redstone_dust_dot");
        assertPinned(dustTextures, "overlay", "block/redstone_dust_overlay");
        assertThat(dustTextures.get("particle")).isEqualTo("block/redstone_dust_dot");
    }

    @Test
    void format81LeavesAlreadyAdaptedUnpinnedAndCustomModelsAlone() throws IOException {
        writePack(80);
        String glass = "assets/minecraft/models/block/glass.json";
        String adapted = "{\"textures\":{\"all\":{\"sprite\":\"block/glass\",\"force_translucent\":true}}}";
        writeText(glass, adapted);
        String stone = "assets/minecraft/models/block/stone.json";
        String stoneSource = "{\"textures\":{\"all\":\"block/stone\"}}";
        writeText(stone, stoneSource);
        String custom = "assets/mypack/models/block/glass.json";
        String customSource = "{\"textures\":{\"all\":\"mypack:block/glass\"}}";
        writeText(custom, customSource);

        upgrade(81, 0);

        assertThat(readText(glass)).isEqualTo(adapted);
        assertThat(readText(stone)).isEqualTo(stoneSource);
        assertThat(readText(custom)).isEqualTo(customSource);
    }

    @Test
    void format81CopiesBannerAndShieldBaseSpritesAndKeepsExistingTargets() throws IOException {
        writePack(80);
        String bannerBase = "assets/minecraft/textures/entity/banner/base.png";
        String bannerTarget = "assets/minecraft/textures/entity/banner/banner_base.png";
        writeBytes(bannerBase, new byte[]{1});
        writeBytes(bannerTarget, new byte[]{9});
        String shieldBase = "assets/minecraft/textures/entity/shield/base.png";
        String shieldTarget = "assets/minecraft/textures/entity/shield/shield_base.png";
        writeBytes(shieldBase, new byte[]{4, 5});
        writeText(shieldBase + ".mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(81, 0);

        assertThat(readBytes(bannerBase)).containsExactly(1);
        assertThat(readBytes(bannerTarget)).containsExactly(9);
        assertThat(readBytes(shieldBase)).containsExactly(4, 5);
        assertThat(readBytes(shieldTarget)).containsExactly(4, 5);
        assertThat(readText(shieldTarget + ".mcmeta")).isEqualTo("{\"texture\":{\"blur\":false}}");
    }
}
