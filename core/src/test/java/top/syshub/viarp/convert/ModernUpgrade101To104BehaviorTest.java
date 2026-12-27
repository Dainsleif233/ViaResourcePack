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
 * 100.2–104 的行为测试：只通过 ResourcePackUpgrader 公共入口升级真实资源包，检查落盘产物。
 * 每个场景从紧邻的前一个发行格式出发，只验证对应的一个迁移节点。
 */
class ModernUpgrade101To104BehaviorTest extends PackUpgradeFixture {

    private static final String VANILLA = "assets/minecraft/";
    private static final String SHADERS = VANILLA + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String MODELS = VANILLA + "models/block/";
    private static final String TEXTURES = VANILLA + "textures/block/";
    private static final String BLOCKSTATES = VANILLA + "blockstates/";
    private static final String LANG = VANILLA + "lang/en_us.json";

    @Test
    void renamesIcicleTemplatesAndRewritesExactReferencesAt1002() throws IOException {
        writePack(100, 1);
        writeText(MODELS + "icicle.json", "{\"parent\":\"block/cube_all\"}");
        writeText(MODELS + "icicle_base.json", "{\"parent\":\"block/cube_all\"}");
        writeText(MODELS + "icicle_down_base.json", "{\"parent\":\"minecraft:block/icicle\"}");
        writeText(MODELS + "icicle_down_frustum_base.json", "{\"parent\":\"block/icicle_base\"}");
        String longer = "{\"parent\":\"minecraft:block/icicle_tip\"}";
        writeText(MODELS + "custom.json", longer);
        String longest = "{\"parent\":\"minecraft:block/icicle_down_base_base\"}";
        writeText(MODELS + "longer.json", longest);
        String blockstate = "{\"variants\":{\"a\":[{\"model\":\"minecraft:block/icicle_down_base\"}]}}";
        writeText(BLOCKSTATES + "icicle.json", blockstate);

        upgrade(100, 2);

        assertThat(exists(MODELS + "icicle.json")).isFalse();
        assertThat(exists(MODELS + "icicle_base.json")).isFalse();
        assertThat(exists(MODELS + "template_icicle.json")).isTrue();
        assertThat(exists(MODELS + "template_icicle_base.json")).isTrue();
        assertThat(readText(MODELS + "icicle_down_base.json"))
                .contains("minecraft:block/template_icicle");
        assertThat(readText(MODELS + "icicle_down_frustum_base.json"))
                .contains("block/template_icicle_base");
        assertThat(readText(MODELS + "custom.json")).isEqualTo(longer);
        assertThat(readText(MODELS + "longer.json")).isEqualTo(longest);
        assertThat(readText(BLOCKSTATES + "icicle.json")).isEqualTo(blockstate);
    }

    @Test
    void keepsAdaptedIcicleTemplateDestinationAt1002() throws IOException {
        writePack(100, 1);
        writeText(MODELS + "icicle.json", "{\"parent\":\"block/cube_all\"}");
        String adapted = "{\"parent\":\"block/cube_column\"}";
        writeText(MODELS + "template_icicle.json", adapted);

        List<String> warnings = upgrade(100, 2);

        assertThat(exists(MODELS + "icicle.json")).isFalse();
        assertThat(readText(MODELS + "template_icicle.json")).isEqualTo(adapted);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void rewritesTextShaderConditionsAt1002() throws IOException {
        writePack(100, 1);
        String vsh = CORE + "text.vsh";
        String fsh = CORE + "text.fsh";
        writeText(vsh, "#version 330\n#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n"
                + "uniform sampler2D Sampler2;\n#endif\n");
        writeText(fsh, "#version 330\n    #if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)\n"
                + "    color = apply_fog(color);\n    #endif\n");

        upgrade(100, 2);

        assertThat(readText(vsh))
                .contains("#ifdef AFFECTED_BY_FOG_AND_LIGHT")
                .doesNotContain("IS_GUI")
                .doesNotContain("IS_SEE_THROUGH");
        assertThat(readText(fsh))
                .contains("    #ifdef AFFECTED_BY_FOG_AND_LIGHT")
                .contains("    color = apply_fog(color);")
                .doesNotContain("IS_SEE_THROUGH");
    }

    @Test
    void keepsSingleMacroTextConditionAt1002() throws IOException {
        writePack(100, 1);
        String file = CORE + "text.vsh";
        String text = "#version 330\n#ifdef IS_GUI\nuniform sampler2D Sampler2;\n#endif\n";
        writeText(file, text);

        List<String> warnings = upgrade(100, 2);

        assertThat(readText(file)).isEqualTo(text);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void guardsParticleLightmapWithOitAlphaOnlyAt1002() throws IOException {
        writePack(100, 1);
        String file = CORE + "particle.vsh";
        writeText(file, "#version 330\nlayout(location = 3) in ivec2 UV2;\n"
                + "uniform sampler2D Sampler2;\nvoid main() {\n"
                + "    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n}\n");

        upgrade(100, 2);

        String migrated = readText(file);
        assertThat(migrated).contains("#ifndef OIT_ALPHA_ONLY\nuniform sampler2D Sampler2;\n#endif");
        assertThat(migrated).contains("#ifndef OIT_ALPHA_ONLY\n"
                + "    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n"
                + "#else\n    vertexColor = Color;\n#endif");
    }

    @Test
    void keepsAlreadyGuardedParticleAndCustomNamespacesAt1002() throws IOException {
        writePack(100, 1);
        String guarded = "#version 330\n#ifndef OIT_ALPHA_ONLY\nuniform sampler2D Sampler2;\n#endif\n";
        writeText(CORE + "particle.vsh", guarded);
        String customText = "#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n";
        writeText("assets/mypack/shaders/core/text.vsh", customText);
        String customModel = "{\"parent\":\"minecraft:block/icicle\"}";
        writeText("assets/mypack/models/block/icicle.json", customModel);

        upgrade(100, 2);

        assertThat(readText(CORE + "particle.vsh")).isEqualTo(guarded);
        assertThat(readText("assets/mypack/shaders/core/text.vsh")).isEqualTo(customText);
        assertThat(readText("assets/mypack/models/block/icicle.json")).isEqualTo(customModel);
        assertThat(exists("assets/mypack/models/block/template_icicle.json")).isFalse();
    }

    @Test
    void migratesCubeTopModelsIncludingCustomNamespacesAndAgreementAt101() throws IOException {
        writePack(100, 2);
        writeText(MODELS + "jukebox.json",
                "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"top\":\"minecraft:block/jukebox_top\","
                        + "\"side\":\"minecraft:block/jukebox_side\"}}");
        writeText("assets/mypack/models/block/bare.json", "{\"parent\":\"block/cube_top\"}");
        writeText(MODELS + "agrees.json",
                "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"side\":\"#all\",\"bottom\":\"#all\"}}");
        String already = "{\"parent\":\"minecraft:block/cube_bottom_top\",\"textures\":{\"bottom\":\"#side\"}}";
        writeText(MODELS + "already.json", already);

        upgrade(101);

        Map<String, Object> jukebox = readJson(MODELS + "jukebox.json");
        assertThat(JsonAccess.string(jukebox, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        Map<String, Object> textures = JsonAccess.object(jukebox, "textures");
        assertThat(textures)
                .containsEntry("bottom", "minecraft:block/jukebox_side")
                .containsEntry("top", "minecraft:block/jukebox_top")
                .containsEntry("side", "minecraft:block/jukebox_side");
        Map<String, Object> bare = readJson("assets/mypack/models/block/bare.json");
        assertThat(JsonAccess.string(bare, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        assertThat(JsonAccess.object(bare, "textures")).containsEntry("bottom", "#side");
        Map<String, Object> agrees = readJson(MODELS + "agrees.json");
        assertThat(JsonAccess.string(agrees, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        assertThat(JsonAccess.object(agrees, "textures")).containsEntry("bottom", "#all");
        assertThat(readText(MODELS + "already.json")).isEqualTo(already);
    }

    @Test
    void keepsExplicitBottomAndWarnsWhenItDiffersAt101() throws IOException {
        writePack(100, 2);
        String file = MODELS + "conflict.json";
        writeText(file, "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"side\":\"#all\","
                + "\"bottom\":\"minecraft:block/dirt\"}}");

        List<String> warnings = upgrade(101);

        Map<String, Object> conflict = readJson(file);
        assertThat(JsonAccess.string(conflict, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        assertThat(JsonAccess.object(conflict, "textures")).containsEntry("bottom", "minecraft:block/dirt");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void keepsCubeTopParentWhenTemplateProvidedAt101() throws IOException {
        writePack(100, 2);
        writeText(MODELS + "cube_top.json",
                "{\"parent\":\"block/cube\",\"textures\":{\"up\":\"#top\",\"down\":\"#side\"}}");
        String jukebox = "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"top\":\"minecraft:block/jukebox_top\","
                + "\"side\":\"minecraft:block/jukebox_side\"}}";
        writeText(MODELS + "jukebox.json", jukebox);

        upgrade(101);

        Map<String, Object> model = readJson(MODELS + "jukebox.json");
        assertThat(JsonAccess.string(model, "parent", "")).isEqualTo("minecraft:block/cube_top");
        assertThat(JsonAccess.object(model, "textures")).doesNotContainKey("bottom");
    }

    @Test
    void renamesIcicleModelsTexturesAndExactReferencesAt102() throws IOException {
        writePack(101);
        writeText(MODELS + "icicle_down_frustum_base.json",
                "{\"parent\":\"minecraft:block/template_icicle_base\",\"textures\":{"
                        + "\"cross\":\"minecraft:block/icicle_down_frustum\",\"side\":\"minecraft:block/icicle_side\"}}");
        writePng(TEXTURES + "icicle_down_frustum.png", 2, 3);
        writeText(TEXTURES + "icicle_down_frustum.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writeText(BLOCKSTATES + "icicle.json",
                "{\"variants\":{\"a\":[{\"model\":\"minecraft:block/icicle_down_frustum\"}],"
                        + "\"b\":[{\"model\":\"minecraft:block/icicle_down_frustum_base\"}]}}");
        writeText(MODELS + "icicle_down_base.json",
                "{\"parent\":\"minecraft:block/template_icicle\",\"textures\":{\"cross\":\"minecraft:block/icicle_down_base\"}}");
        writeText(MODELS + "icicle_down_base_base.json",
                "{\"parent\":\"minecraft:block/template_icicle_base\",\"textures\":{\"cross\":\"minecraft:block/icicle_down_base_base\"}}");

        upgrade(102);

        assertThat(exists(MODELS + "icicle_down_frustum_base.json")).isFalse();
        assertThat(readText(MODELS + "icicle_base_frustum.json"))
                .contains("minecraft:block/icicle_frustum")
                .contains("minecraft:block/icicle_side");
        assertThat(exists(TEXTURES + "icicle_down_frustum.png")).isFalse();
        assertThat(exists(TEXTURES + "icicle_down_frustum.png.mcmeta")).isFalse();
        assertThat(exists(TEXTURES + "icicle_frustum.png")).isTrue();
        assertThat(exists(TEXTURES + "icicle_frustum.png.mcmeta")).isTrue();
        assertThat(readPng(TEXTURES + "icicle_frustum.png").getWidth()).isEqualTo(2);
        assertThat(readPng(TEXTURES + "icicle_frustum.png").getHeight()).isEqualTo(3);
        assertThat(readText(BLOCKSTATES + "icicle.json"))
                .contains("minecraft:block/icicle_frustum")
                .contains("minecraft:block/icicle_base_frustum")
                .doesNotContain("icicle_down");
        assertThat(readText(MODELS + "icicle_base.json"))
                .contains("\"cross\": \"minecraft:block/icicle_base\"")
                .doesNotContain("icicle_base_base");
        assertThat(readText(MODELS + "icicle_base_base.json"))
                .contains("\"cross\": \"minecraft:block/icicle_base_base\"");
    }

    @Test
    void keepsAdaptedIcicleDestinationAndDeletesLegacyAt102() throws IOException {
        writePack(101);
        writeText(MODELS + "icicle_down_base.json", "{\"parent\":\"minecraft:block/template_icicle\"}");
        String adapted = "{\"parent\":\"minecraft:block/template_icicle\",\"display\":{}}";
        writeText(MODELS + "icicle_base.json", adapted);

        List<String> warnings = upgrade(102);

        assertThat(exists(MODELS + "icicle_down_base.json")).isFalse();
        assertThat(readText(MODELS + "icicle_base.json")).isEqualTo(adapted);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void rewritesOitAccumulationOrderInTextFragmentAt102() throws IOException {
        writePack(101);
        String oldTextShader = "#version 330\n"
                + "vec4 calculateFinalColor(vec4 color) {\n"
                + "    #ifdef OIT_ACCUMULATE\n"
                + "    color = sampleColorForAccumulation(color);\n"
                + "    #endif\n"
                + "\n"
                + "    #ifdef AFFECTED_BY_FOG_AND_LIGHT\n"
                + "\n"
                + "    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);\n"
                + "\n"
                + "    #ifdef OIT_ACCUMULATE\n"
                + "    color = sampleColorForAccumulation(color);\n"
                + "    #endif\n"
                + "\n"
                + "    #endif\n"
                + "\n"
                + "    return color;\n"
                + "}\n";
        String file = CORE + "text.fsh";
        writeText(file, oldTextShader);

        upgrade(102);

        String migrated = readText(file);
        assertThat(count(migrated, "sampleColorForAccumulation")).isEqualTo(1);
        assertThat(migrated.indexOf("apply_fog")).isLessThan(migrated.indexOf("sampleColorForAccumulation"));
        assertThat(migrated).contains("    #ifdef AFFECTED_BY_FOG_AND_LIGHT\n    color = apply_fog");
    }

    @Test
    void keepsAuthorCustomTextFragmentsAt102() throws IOException {
        writePack(101);
        String custom = "#version 330\nvec4 calculateFinalColor(vec4 color) {\n"
                + "    color = sampleColorForAccumulation(color);\n    return color;\n}\n";
        writeText(CORE + "text.fsh", custom);
        String namespace = "assets/mypack/shaders/core/text.fsh";
        String namespaceText = "#ifdef OIT_ACCUMULATE\n    color = sampleColorForAccumulation(color);\n#endif\n";
        writeText(namespace, namespaceText);

        upgrade(102);

        assertThat(readText(CORE + "text.fsh")).isEqualTo(custom);
        assertThat(readText(namespace)).isEqualTo(namespaceText);
    }

    @Test
    void rewritesTerrainVertexAttributesAndInjectsDecodeAt103() throws IOException {
        writePack(102);
        String file = CORE + "terrain.vsh";
        writeText(file, "#version 330\n"
                + "#ifdef MULTIDRAW_TERRAIN\n"
                + "layout(location = 4) in ivec3 ChunkPosition;\n"
                + "layout(location = 5) in float ChunkVisibility;\n"
                + "#endif\n"
                + "layout(location = 0) in vec3 Position;\n"
                + "layout(location = 2) in vec2 UV0;\n"
                + "\n"
                + "void main() {\n"
                + "    gl_Position = ProjMat * ModelViewMat * vec4(Position + vec3(ChunkPosition), 1.0);\n"
                + "    texCoord0 = UV0;\n"
                + "}\n");

        upgrade(103);

        String migrated = readText(file);
        assertThat(migrated)
                .contains("uniform usamplerBuffer TerrainVertexBuffer;")
                .contains("struct VertexData {")
                .contains("VertexData vertexData;")
                .contains("vertexData = decodeVertex(TerrainVertexBuffer, BufferStartOffsets, gl_VertexIndex);")
                .contains("layout(location = 0) in ivec3 ChunkPosition;")
                .contains("layout(location = 1) in float ChunkVisibility;")
                .contains("layout(location = 2) in ivec2 BufferStartOffsets;")
                .contains("vertexData.position + vec3(ChunkPosition)")
                .contains("texCoord0 = vertexData.UV0;")
                .doesNotContain("in vec3 Position")
                .doesNotContain("in vec2 UV0");
    }

    @Test
    void deletesTerrainVertexWithUnknownAttributeAt103() throws IOException {
        writePack(102);
        String file = CORE + "terrain.vsh";
        writeText(file, "#version 330\n"
                + "layout(location = 0) in vec3 Position;\n"
                + "layout(location = 4) in vec3 CustomAttribute;\n\n"
                + "void main() {\n"
                + "    gl_Position = vec4(Position + CustomAttribute, 1.0);\n"
                + "}\n");

        List<String> warnings = upgrade(103);

        assertThat(exists(file)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void addsBufferStartOffsetsToChunkSectionAt103() throws IOException {
        writePack(102);
        String file = INCLUDE + "chunksection.glsl";
        writeText(file, "#ifndef MINECRAFT_CHUNKSECTION_GLSL\n"
                + "#define MINECRAFT_CHUNKSECTION_GLSL\n\n"
                + "layout(std140) uniform ChunkSection {\n"
                + "    ivec3 ChunkPosition;\n"
                + "    float ChunkVisibility;\n"
                + "};\n\n#endif\n");

        upgrade(103);

        assertThat(readText(file)).contains("float ChunkVisibility;\n    ivec2 BufferStartOffsets;\n};");
    }

    @Test
    void deletesChunkSectionWithDifferentFieldOrderAt103() throws IOException {
        writePack(102);
        String file = INCLUDE + "chunksection.glsl";
        writeText(file, "#ifndef MINECRAFT_CHUNKSECTION_GLSL\n"
                + "#define MINECRAFT_CHUNKSECTION_GLSL\n\n"
                + "layout(std140) uniform ChunkSection {\n"
                + "    float ChunkVisibility;\n"
                + "    ivec3 ChunkPosition;\n"
                + "};\n\n#endif\n");

        List<String> warnings = upgrade(103);

        assertThat(exists(file)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void addsVec2LightmapOverloadAt103() throws IOException {
        writePack(102);
        String file = INCLUDE + "sample_lightmap.glsl";
        writeText(file, "#ifndef MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n"
                + "#define MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n\n"
                + "vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
                + "    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));\n"
                + "}\n\n#endif\n");

        upgrade(103);

        assertThat(readText(file))
                .contains("vec4 sample_lightmap(sampler2D lightMap, vec2 uv)")
                .contains("clamp(uv + 0.5 / 16.0")
                .contains("return sample_lightmap(lightMap, (uv / 255.0));");
    }

    @Test
    void keepsCustomLightmapNormalisationAndAddsOverloadAt103() throws IOException {
        writePack(102);
        String file = INCLUDE + "sample_lightmap.glsl";
        writeText(file, "#ifndef MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n"
                + "#define MINECRAFT_SAMPLE_LIGHTMAP_GLSL\n\n"
                + "vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
                + "    return texture(lightMap, vec2(uv) / 300.0);\n"
                + "}\n\n#endif\n");

        List<String> warnings = upgrade(103);

        assertThat(readText(file))
                .contains("vec2(uv) / 300.0")
                .contains("vec4 sample_lightmap(sampler2D lightMap, vec2 uv)");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void migratesOitClosureToSubpassInputsAt103() throws IOException {
        writePack(102);
        String sample = INCLUDE + "oit_sample.glsl";
        writeText(sample, "uniform sampler2D DepthBoundsSampler;\n"
                + "uniform sampler2D Bins0;\n\n"
                + "float sampleTransmittance(ivec2 pos, float depth, float currentTransmittance) {\n"
                + "    return texelFetch(Bins0, pos, 0).x + depth + currentTransmittance;\n"
                + "}\n\n"
                + "vec4 sampleColorForAccumulation(vec4 color, float deviceDepth) {\n"
                + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(deviceDepth), 1.0);\n"
                + "    vec4 bins = texelFetch(Bins0, ivec2(gl_FragCoord.xy), 0);\n"
                + "    return color * sampledTransmittance * bins;\n}\n");
        String composite = CORE + "oit_composite.fsh";
        writeText(composite, "uniform sampler2D Sampler0;\n\n"
                + "void main() {\n"
                + "    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);\n"
                + "    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);\n"
                + "    fragColor = accumulatedColor;\n}\n");

        upgrade(103);

        assertThat(readText(sample))
                .contains("layout (input_attachment_index = 0) uniform subpassInput DepthBoundsSampler;")
                .contains("layout (input_attachment_index = 2) uniform subpassInput Bins0;")
                .contains("float sampleTransmittance(float depth, float currentTransmittance)")
                .contains("sampleTransmittance(normalizeDepth(deviceDepth), 1.0)")
                .doesNotContain("texelFetch")
                .doesNotContain("sampler2D");
        assertThat(readText(composite))
                .contains("layout (input_attachment_index = 1) uniform subpassInput AccumulateSampler;")
                .contains("subpassLoad(AccumulateSampler)")
                .doesNotContain("Sampler0");
    }

    @Test
    void deletesOitIncludeThatReadsAnotherPixelAt103() throws IOException {
        writePack(102);
        String file = INCLUDE + "oit_sample.glsl";
        writeText(file, "uniform sampler2D Bins0;\n\n"
                + "void main() {\n"
                + "    fragColor = texelFetch(Bins0, ivec2(5, 5), 0);\n}");

        List<String> warnings = upgrade(103);

        assertThat(exists(file)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void deletesLegacyWaterMaskAt103() throws IOException {
        writePack(102);
        String file = CORE + "rendertype_water_mask.fsh";
        writeText(file, "#version 330\n"
                + "#extension GL_ARB_separate_shader_objects : require\n\n"
                + "#include <minecraft:dynamictransforms.glsl>\n\n"
                + "layout(location = 0) out vec4 fragColor;\n\n"
                + "void main() {\n    fragColor = ColorModulator;\n}\n");

        upgrade(103);

        assertThat(exists(file)).isFalse();
    }

    @Test
    void deletesEditedWaterMaskAndWarnsAt103() throws IOException {
        writePack(102);
        String file = CORE + "rendertype_water_mask.fsh";
        writeText(file, "#version 330\n"
                + "layout(location = 0) out vec4 fragColor;\n"
                + "void main() {\n    fragColor = vec4(0.5);\n}\n");

        List<String> warnings = upgrade(103);

        assertThat(exists(file)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void deletesBlitDepthOverrideAt103() throws IOException {
        writePack(102);
        String file = CORE + "blit_depth.fsh";
        writeText(file, "#version 330\nuniform sampler2D InSampler;\n"
                + "void main() {\n    gl_FragDepth = texture(InSampler, texCoord).r;\n}\n");

        List<String> warnings = upgrade(103);

        assertThat(exists(file)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void keepsCustomNamespacesAndNonShaderProgramsAt103() throws IOException {
        writePack(102);
        String terrain = "#version 330\nlayout(location = 0) in vec3 Position;\n"
                + "void main() {\n    gl_Position = vec4(Position, 1.0);\n}\n";
        String oit = "uniform sampler2D Bins0;\nvoid main() {\n"
                + "    fragColor = texelFetch(Bins0, ivec2(gl_FragCoord.xy), 0);\n}\n";
        String program = "{\"blend\":{\"func\":\"add\"},\"vertex\":\"minecraft:post/foo\"}";
        writeText("assets/mypack/shaders/core/terrain.vsh", terrain);
        writeText("assets/mypack/shaders/include/oit_sample.glsl", oit);
        writeText(SHADERS + "program/foo.json", program);

        upgrade(103);

        assertThat(readText("assets/mypack/shaders/core/terrain.vsh")).isEqualTo(terrain);
        assertThat(readText("assets/mypack/shaders/include/oit_sample.glsl")).isEqualTo(oit);
        assertThat(readText(SHADERS + "program/foo.json")).isEqualTo(program);
    }

    @Test
    void migratesVanillaTerrainVertexAndFragmentShadersAt104() throws IOException {
        writePack(103);
        String vsh = CORE + "terrain.vsh";
        String fsh = CORE + "terrain.fsh";
        writeText(vsh, resource("terrain-103.0.vsh"));
        writeText(fsh, resource("terrain-103.0.fsh").replace("\n", "\r\n"));

        upgrade(104);

        assertThat(readText(vsh)).isEqualTo(resource("terrain-104.0.vsh"));
        assertThat(readText(fsh)).isEqualTo(resource("terrain-104.0.fsh").replace("\n", "\r\n"));
    }

    @Test
    void keepsUnrecognizedTerrainCustomizationsUnchangedAt104() throws IOException {
        writePack(103);
        String customVsh = resource("terrain-103.0.vsh").replace(
                "int bakedQuadIndex = ((int(colorPacked) << 8) & 0xFF00) | ((posPacked >> 24) & 0xFF);",
                "int bakedQuadIndex = int(packedData1.w);");
        String customFsh = resource("terrain-103.0.fsh").replace(
                "    return mix(skyColor, cloudColor.rgb / (cloudColor.a > 0.0 ? cloudColor.a : 1.0), cloudColor.a * cloudsBehind);\n",
                "");
        writeText(CORE + "terrain.vsh", customVsh);
        writeText(CORE + "terrain.fsh", customFsh);

        List<String> warnings = upgrade(104);

        assertThat(readText(CORE + "terrain.vsh")).isEqualTo(customVsh);
        assertThat(readText(CORE + "terrain.fsh")).isEqualTo(customFsh);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void removesProtectedLanguageKeysAndKeepsOtherEntriesAt104() throws IOException {
        writePack(103);
        writeText(LANG, "{\n"
                + "  \"menu.custom_options.title\": \"Custom\",\n"
                + "  \"menu.custom_options_extra\": \"Extra\",\n"
                + "  \"menu.custom_screen_info.credits\": \"Credits\",\n"
                + "  \"menu.custom\": \"Keep\"\n"
                + "}\n");
        String otherLanguage = "{\n  \"menu.custom\": \"Keep\"\n}\n";
        String otherLangPath = VANILLA + "lang/zh_cn.json";
        writeText(otherLangPath, otherLanguage);

        List<String> warnings = upgrade(104);

        Map<String, Object> migrated = readJson(LANG);
        assertThat(migrated).containsEntry("menu.custom", "Keep");
        assertThat(migrated).doesNotContainKeys(
                "menu.custom_options.title", "menu.custom_options_extra", "menu.custom_screen_info.credits");
        assertThat(readText(otherLangPath)).isEqualTo(otherLanguage);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void ignoresLanguageFilesInOtherNamespacesAt104() throws IOException {
        writePack(103);
        String file = "assets/mypack/lang/en_us.json";
        String text = "{\n  \"menu.custom_options.title\": \"Custom\"\n}\n";
        writeText(file, text);

        upgrade(104);

        assertThat(readText(file)).isEqualTo(text);
    }

    private String resource(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/terrain/" + name)) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static int count(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
