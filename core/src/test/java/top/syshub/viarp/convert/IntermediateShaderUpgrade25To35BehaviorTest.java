package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 25–35 的着色器与后处理迁移行为。
 * 每个场景都从公开的 ResourcePackUpgrader 入口升级真实资源包，只检查落盘产物与可见接口。
 */
class IntermediateShaderUpgrade25To35BehaviorTest extends PackUpgradeFixture {

    private static final String VANILLA = "assets/minecraft/";
    private static final String CUSTOM = "assets/custom_pack/";
    private static final String CORE = VANILLA + "shaders/core/";
    private static final String PROGRAM = VANILLA + "shaders/program/";
    private static final String POST = VANILLA + "shaders/post/";
    private static final String FOG_INCLUDE = VANILLA + "shaders/include/fog.glsl";
    private static final String LIGHT_INCLUDE = VANILLA + "shaders/include/light.glsl";

    private static final String OLD_CLOUD = CORE + "position_tex_color_normal.fsh";
    private static final String NEW_CLOUD = CORE + "rendertype_clouds.fsh";

    private static final String CLOUD_INTERFACE = "#version 150\n\n#moj_import <fog.glsl>\n\n"
            + "uniform sampler2D Sampler0;\n\n"
            + "uniform vec4 ColorModulator;\nuniform float FogStart;\nuniform float FogEnd;\nuniform vec4 FogColor;\n\n"
            + "in vec2 texCoord0;\nin float vertexDistance;\nin vec4 vertexColor;\n";
    private static final String CLOUD_BODY = "\nout vec4 fragColor;\n\nvoid main() {\n"
            + "    // Keep the pack author's tint and alpha cutout.\n"
            + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator * vec4(0.8, 0.9, 1.0, 1.0);\n"
            + "    if (color.a < 0.35) {\n        discard;\n    }\n"
            + "    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);\n}\n";
    private static final String LEGACY_CLOUD = CLOUD_INTERFACE + "in vec4 normal;\n" + CLOUD_BODY;

    private static final String SOLID_FSH_HEADER = "#version 150\n\n#moj_import <fog.glsl>\n\n"
            + "uniform sampler2D Sampler0;\nuniform vec4 ColorModulator;\nuniform float FogStart;\n"
            + "uniform float FogEnd;\nuniform vec4 FogColor;\n\n"
            + "in float vertexDistance;\nin vec4 vertexColor;\nin vec2 texCoord0;\n";
    private static final String SOLID_FSH_BODY = "\nout vec4 fragColor;\n\nvoid main() {\n"
            + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator * vec4(0.95, 1.0, 0.95, 1.0);\n"
            + "    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);\n}\n";

    private static final String LEGACY_FOG_GLSL = "#version 150\n"
            + "float fog_distance(mat4 modelViewMat, vec3 pos, int shape) {\n"
            + "    return length((modelViewMat * vec4(pos, 1.0)).xyz);\n}\n";

    @Test
    void format25MigratesCloudFragmentAndPreservesAuthorCode() throws IOException {
        writePack(24);
        writeText(OLD_CLOUD, LEGACY_CLOUD);

        upgrade(25);

        assertThat(readText(NEW_CLOUD)).isEqualTo(CLOUD_INTERFACE + CLOUD_BODY);
        assertThat(exists(OLD_CLOUD)).isFalse();
        assertThat(exists(CORE + "rendertype_clouds.vsh")).isFalse();
        assertThat(exists(CORE + "rendertype_clouds.json")).isFalse();
        assertUpgradedFormat(25, 0);
    }

    @Test
    void format25PreservesAuthorCloudMathAndCrlfAcrossMultiStepUpgrade() throws IOException {
        writePack(22);
        String customCloud = (CLOUD_INTERFACE + "in vec4 normal;\n"
                + "\nout vec4 fragColor;\n\nvoid main() {\n"
                + "    vec4 base = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
                + "    base.rgb = mix(base.rgb, vec3(1.0, 0.7, 0.5), 0.25);\n"
                + "    if (base.a * linear_fog_fade(vertexDistance, FogStart, FogEnd) < 0.05) { discard; }\n"
                + "    fragColor = base;\n}\n").replace("\n", "\r\n");
        writeText(OLD_CLOUD, customCloud);

        upgrade(34);

        String expected = (CLOUD_INTERFACE + "\nout vec4 fragColor;\n\nvoid main() {\n"
                + "    vec4 base = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
                + "    base.rgb = mix(base.rgb, vec3(1.0, 0.7, 0.5), 0.25);\n"
                + "    if (base.a * linear_fog_fade(vertexDistance, FogStart, FogEnd) < 0.05) { discard; }\n"
                + "    fragColor = base;\n}\n").replace("\n", "\r\n");
        assertThat(readText(NEW_CLOUD)).isEqualTo(expected);
        assertThat(exists(OLD_CLOUD)).isFalse();
        assertUpgradedFormat(34, 0);
    }

    @Test
    void format25MigratesTheEffectiveOverlayCloudFragment() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":24,\"description\":\"test\"},"
                + "\"overlays\":{\"entries\":[{\"formats\":24,\"directory\":\"overlay\"}]}}");
        writeText(OLD_CLOUD, LEGACY_CLOUD.replace("0.35", "0.75"));
        writeText("overlay/" + OLD_CLOUD, LEGACY_CLOUD);

        upgrade(25);

        assertThat(readText(NEW_CLOUD)).isEqualTo(CLOUD_INTERFACE + CLOUD_BODY);
        assertThat(exists(OLD_CLOUD)).isFalse();
    }

    @Test
    void format25StripsUnusedNormalDeclarationFromActiveCoreFragments() throws IOException {
        writePack(24);
        String solidFsh = CORE + "rendertype_solid.fsh";
        String entityFsh = CORE + "rendertype_entity_solid.fsh";
        String legacySolid = SOLID_FSH_HEADER + "in vec4 normal;\n" + SOLID_FSH_BODY;
        String alreadyClean = "#version 150\nin vec4 vertexColor;\nout vec4 fragColor;\n"
                + "void main() { fragColor = vertexColor; }\n";
        writeText(solidFsh, legacySolid);
        writeText(entityFsh, alreadyClean);

        upgrade(25);

        assertThat(readText(solidFsh)).isEqualTo(SOLID_FSH_HEADER + SOLID_FSH_BODY);
        assertThat(readText(entityFsh)).isEqualTo(alreadyClean);
    }

    @Test
    void format25DeletesIncompatibleFogIncludeAndVertexShaderThenSalvagesSafeFragment() throws IOException {
        writePack(24);
        String entityVsh = CORE + "rendertype_entity_solid.vsh";
        String entityFsh = CORE + "rendertype_entity_solid.fsh";
        writeText(FOG_INCLUDE, LEGACY_FOG_GLSL);
        writeText(entityVsh, "#version 150\n#moj_import <fog.glsl>\n"
                + "in vec3 Position;\nuniform mat4 ModelViewMat;\nuniform mat4 ProjMat;\n"
                + "uniform mat3 IViewRotMat;\nuniform int FogShape;\n"
                + "out float vertexDistance;\nout vec4 vertexColor;\nout vec2 texCoord0;\nout vec4 normal;\n"
                + "void main() {\n"
                + "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n"
                + "    vertexDistance = fog_distance(ModelViewMat, IViewRotMat * Position, FogShape);\n"
                + "}\n");
        writeText(entityFsh, SOLID_FSH_HEADER + "in vec4 normal;\n" + SOLID_FSH_BODY);

        List<String> warnings = upgrade(32);

        assertThat(exists(FOG_INCLUDE)).isFalse();
        assertThat(exists(entityVsh)).isFalse();
        assertThat(readText(entityFsh)).isEqualTo(SOLID_FSH_HEADER + SOLID_FSH_BODY);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format25DeletesActiveCustomVertexAndCascadesItsProgramJsonOnCompileBreakage() throws IOException {
        writePack(24);
        String programJson = CORE + "rendertype_solid.json";
        String customVsh = CORE + "my_wave.vsh";
        String localHelper = CORE + "wave_fog.glsl";
        writeText(programJson, "{\"vertex\":\"minecraft:my_wave\",\"fragment\":\"rendertype_solid\"}");
        writeText(customVsh, "#version 150\n#moj_import \"wave_fog.glsl\"\nvoid main() { waveFog(); }\n");
        writeText(localHelper, "#moj_import <fog.glsl>\n"
                + "uniform mat4 ModelViewMat;\nuniform int FogShape;\nin vec3 Position;\n"
                + "float waveFog() { return fog_distance(ModelViewMat, Position, FogShape); }\n");

        List<String> warnings = upgrade(25);

        assertThat(exists(customVsh)).isFalse();
        assertThat(exists(programJson)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format25DeletesLightIncludeRetiredStageJsonAndItsDependentStages() throws IOException {
        writePack(24);
        String deadProgramJson = CORE + "position_color_normal.json";
        String emissiveVsh = CORE + "rendertype_entity_translucent_emissive.vsh";
        String normalReadingFsh = CORE + "rendertype_cutout.fsh";
        String normalFshBody = SOLID_FSH_HEADER + "in vec4 normal;\nout vec4 fragColor;\n"
                + "void main() { fragColor = vec4(abs(normal.rgb), 1.0); }\n";
        writeText(deadProgramJson,
                "{\"vertex\":\"position_color_normal\",\"fragment\":\"position_color_normal\"}");
        writeText(LIGHT_INCLUDE,
                "#version 150\nvec4 minecraft_mix_light(vec3 d0, vec3 d1, vec3 n, vec4 c) { return c; }\n");
        writeText(emissiveVsh, "#version 150\n#moj_import <light.glsl>\nvoid main() { gl_Position = vec4(0.0); }\n");
        writeText(normalReadingFsh, normalFshBody);

        List<String> warnings = upgrade(25);

        assertThat(exists(deadProgramJson)).isFalse();
        assertThat(exists(LIGHT_INCLUDE)).isFalse();
        assertThat(exists(emissiveVsh)).isFalse();
        assertThat(exists(normalReadingFsh)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format25DeletesOrphanedGlintFragmentWhoseVertexStageIsGoneAndNormalReadingCutout() throws IOException {
        writePack(24);
        String normalReadingFsh = CORE + "rendertype_cutout.fsh";
        String normalBody = SOLID_FSH_HEADER + "in vec4 normal;\nout vec4 fragColor;\n"
                + "void main() { fragColor = vec4(abs(normal.rgb), 1.0); }\n";
        String glintVsh = CORE + "rendertype_entity_glint.vsh";
        String glintFsh = CORE + "rendertype_entity_glint.fsh";
        String glintFshBody = "#version 150\nin vec4 customGlint;\nout vec4 fragColor;\n"
                + "void main() { fragColor = customGlint; }\n";
        writeText(normalReadingFsh, normalBody);
        writeText(glintVsh, "#version 150\n#moj_import <fog.glsl>\nuniform mat4 ModelViewMat;\nuniform int FogShape;\n"
                + "in vec3 Position;\nout vec4 customGlint;\n"
                + "void main() { customGlint = vec4(fog_distance(ModelViewMat, Position, FogShape)); }\n");
        writeText(glintFsh, glintFshBody);

        List<String> warnings = upgrade(25);

        assertThat(exists(glintVsh)).isFalse();
        assertThat(exists(normalReadingFsh)).isFalse();
        assertThat(exists(glintFsh)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format25DoesNotOverwriteAuthoredDestinationEvenWithDifferentCase() throws IOException {
        writePack(24);
        writeText(OLD_CLOUD, LEGACY_CLOUD);
        String alias = NEW_CLOUD.replace("rendertype_clouds", "Rendertype_clouds");
        writeText(alias, "author destination");

        List<String> warnings = upgrade(25);

        assertThat(readText(alias)).isEqualTo("author destination");
        assertThat(exists(OLD_CLOUD)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format25RefusesToMigrateCloudFragmentThatReadsRemovedNormal() throws IOException {
        writePack(24);
        String custom = LEGACY_CLOUD.replace(
                "vertexColor * ColorModulator", "vertexColor * normal * ColorModulator");
        writeText(OLD_CLOUD, custom);

        List<String> warnings = upgrade(25);

        assertThat(exists(NEW_CLOUD)).isFalse();
        assertThat(exists(OLD_CLOUD)).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format25IgnoresSameNameCloudAndUnreferencedShaderInCustomAndUnknownNamespaces() throws IOException {
        writePack(24);
        String custom = OLD_CLOUD.replace("/minecraft/", "/my_pack/");
        String unknownVsh = CORE + "not_a_vanilla_program.vsh";
        writeText(custom, LEGACY_CLOUD);
        writeText(unknownVsh, "custom vertex");

        upgrade(25);

        assertThat(exists(NEW_CLOUD)).isFalse();
        assertThat(exists(NEW_CLOUD.replace("/minecraft/", "/my_pack/"))).isFalse();
        assertThat(readText(custom)).isEqualTo(LEGACY_CLOUD);
        assertThat(readText(unknownVsh)).isEqualTo("custom vertex");
    }

    @Test
    void format29DeletesBrokenActivePostEffectsAndTheirDeadRetiredPrograms() throws IOException {
        writePack(28);
        writeText(POST + "blur.json",
                "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"blur\","
                        + "\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        writeText(POST + "entity_outline.json",
                "{\"targets\":[\"swap\",\"final\"],\"passes\":[{\"name\":\"minecraft:blur\","
                        + "\"intarget\":\"swap\",\"outtarget\":\"final\"}]}");
        writeText(POST + "spider.json",
                "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"bumpy\","
                        + "\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        writeText(PROGRAM + "bumpy.json", "{\"vertex\":\"bumpy\",\"fragment\":\"bumpy\"}");

        List<String> warnings = upgrade(29);

        assertThat(exists(POST + "blur.json")).isFalse();
        assertThat(exists(POST + "entity_outline.json")).isFalse();
        assertThat(exists(POST + "spider.json")).isFalse();
        assertThat(exists(PROGRAM + "bumpy.json")).isFalse();
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format29RetainsSelfContainedCustomBlurProgramUsedByActivePostEffect() throws IOException {
        writePack(28);
        writeText(POST + "blur.json",
                "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"blur\","
                        + "\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        writeText(PROGRAM + "blur.json", "{\"vertex\":\"sobel\",\"fragment\":\"blur\"}");
        writeText(PROGRAM + "blur.fsh", "#version 150\nvoid main() {}\n");

        upgrade(29);

        assertThat(exists(POST + "blur.json")).isTrue();
        assertThat(exists(PROGRAM + "blur.json")).isTrue();
        assertThat(exists(PROGRAM + "blur.fsh")).isTrue();
    }

    @Test
    void format29DeletesOrphanedProgramsAndRetiredEffectsWhileIgnoringCustomNamespace() throws IOException {
        writePack(28);
        String customProgram = CUSTOM + "shaders/program/blur.fsh";
        String customPost = CUSTOM + "shaders/post/blur.json";
        writeText(PROGRAM + "blur.json", "{\"vertex\":\"sobel\",\"fragment\":\"blur\"}");
        writeText(PROGRAM + "blur.fsh", "#version 150\nvoid main() {}\n");
        writeText(POST + "antialias.json", "{\"targets\":[],\"passes\":[{\"name\":\"antialias\"}]}");
        writeText(PROGRAM + "antialias.fsh", "#version 150\nvoid main() {}\n");
        writeText(customProgram, "#version 150\nvoid main() {}\n");
        writeText(customPost, "{\"targets\":[],\"passes\":[{\"name\":\"blur\"}]}");

        List<String> warnings = upgrade(29);

        assertThat(exists(PROGRAM + "blur.json")).isFalse();
        assertThat(exists(PROGRAM + "blur.fsh")).isFalse();
        assertThat(exists(POST + "antialias.json")).isFalse();
        assertThat(exists(PROGRAM + "antialias.fsh")).isFalse();
        assertThat(readText(customProgram)).isEqualTo("#version 150\nvoid main() {}\n");
        assertThat(readText(customPost)).isEqualTo("{\"targets\":[],\"passes\":[{\"name\":\"blur\"}]}");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format34KeepsCoreBlendFileButWarnsWhenValuesDifferFromVanillaDefault() throws IOException {
        writePack(33);
        String blend = "{\"blend\":{\"func\":\"add\",\"srcrgb\":\"one\",\"dstrgb\":\"zero\"}}";
        writeText(CORE + "rendertype_text.json", blend);

        List<String> warnings = upgrade(34);

        assertThat(readText(CORE + "rendertype_text.json")).isEqualTo(blend);
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format34DeletesRetiredCoreProgramsAndBlitScreenStages() throws IOException {
        writePack(33);
        String[] retired = {
                CORE + "position_color_tex.json", CORE + "position_color_tex.vsh", CORE + "position_color_tex.fsh",
                CORE + "rendertype_armor_glint.json", CORE + "rendertype_armor_glint.vsh", CORE + "rendertype_armor_glint.fsh",
                CORE + "rendertype_glint_direct.json", CORE + "rendertype_glint_direct.vsh", CORE + "rendertype_glint_direct.fsh",
                CORE + "blit_screen.json", CORE + "blit_screen.vsh", CORE + "blit_screen.fsh"};
        for (String file : retired) {
            writeText(file, "legacy");
        }

        List<String> warnings = upgrade(34);

        for (String file : retired) {
            assertThat(exists(file)).as(file).isFalse();
        }
        assertThat(warnings).isNotEmpty();
        assertUpgradedFormat(34, 0);
    }

    @Test
    void format34LeavesCustomNamespaceBlendAndRetiredNamesAlone() throws IOException {
        writePack(33);
        String customCore = CUSTOM + "shaders/core/";
        writeText(customCore + "blit_screen.json", "{\"blend\":{\"srcrgb\":\"one\"}}");
        writeText(customCore + "rendertype_armor_glint.fsh", "// custom");

        upgrade(34);

        assertThat(readText(customCore + "blit_screen.json"))
                .isEqualTo("{\"blend\":{\"srcrgb\":\"one\"}}");
        assertThat(readText(customCore + "rendertype_armor_glint.fsh")).isEqualTo("// custom");
    }

    @Test
    void format35DeletesLegacyPostChainsButKeepsNewSchemaWithAndWithoutTargets() throws IOException {
        writePack(34);
        writeText(POST + "blur.json",
                "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"box_blur\","
                        + "\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        String withTargets = "{\"targets\":{\"swap\":{}},\"passes\":[{\"name\":\"box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"swap\"}]}";
        String withoutTargets = "{\"passes\":[{\"name\":\"color_convolve\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],"
                + "\"output\":\"minecraft:main\"}]}";
        writeText(POST + "invert.json", withTargets);
        writeText(POST + "creeper.json", withoutTargets);

        List<String> warnings = upgrade(35);

        assertThat(exists(POST + "blur.json")).isFalse();
        assertThat(readText(POST + "invert.json")).isEqualTo(withTargets);
        assertThat(readText(POST + "creeper.json")).isEqualTo(withoutTargets);
        assertThat(warnings).isNotEmpty();
        assertUpgradedFormat(35, 0);
    }

    @Test
    void format35RenamesProgramSamplersInJsonAndFragmentShaders() throws IOException {
        writePack(34);
        writeText(PROGRAM + "box_blur.json",
                "{\"samplers\":[{\"name\":\"DiffuseSampler\"}],"
                        + "\"uniforms\":[{\"name\":\"InSize\",\"type\":\"float\",\"count\":2,\"values\":[1.0,1.0]}]}");
        writeText(PROGRAM + "box_blur.fsh",
                "uniform sampler2D DiffuseSampler;\nuniform vec2 InSize;\n"
                        + "void main() { fragColor = texture(DiffuseSampler, texCoord); }\n");
        writeText(PROGRAM + "transparency.fsh",
                "uniform sampler2D DiffuseSampler;\nuniform sampler2D DiffuseDepthSampler;\n"
                        + "uniform sampler2D TranslucentSampler;\n");

        List<String> warnings = upgrade(35);

        Map<String, Object> program = readJson(PROGRAM + "box_blur.json");
        List<Object> samplers = JsonAccess.array(program, "samplers");
        assertThat(JsonAccess.object(samplers.get(0))).containsEntry("name", "InSampler");
        List<Object> uniforms = JsonAccess.array(program, "uniforms");
        assertThat(JsonAccess.object(uniforms.get(0))).containsEntry("name", "InSize");
        String fragment = readText(PROGRAM + "box_blur.fsh");
        assertThat(fragment)
                .contains("uniform sampler2D InSampler;", "texture(InSampler, texCoord)", "InSize")
                .doesNotContain("DiffuseSampler");
        String transparency = readText(PROGRAM + "transparency.fsh");
        assertThat(transparency)
                .contains("uniform sampler2D MainSampler;",
                        "uniform sampler2D MainDepthSampler;",
                        "uniform sampler2D TranslucentSampler;")
                .doesNotContain("DiffuseSampler", "DiffuseDepthSampler");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format35RenamesChunkOffsetUniformInCoreJsonAndVertexShadersTokenWise() throws IOException {
        writePack(34);
        writeText(CORE + "rendertype_solid.json",
                "{\"uniforms\":[{\"name\":\"ChunkOffset\",\"type\":\"float\","
                        + "\"count\":3,\"values\":[0.0,0.0,0.0]}]}");
        writeText(CORE + "rendertype_solid.vsh",
                "uniform vec3 ChunkOffset;\nvoid main() {\n    vec3 pos = Position + ChunkOffset;\n}\n");
        writeText(CORE + "rendertype_cutout.vsh",
                "uniform vec3 ChunkOffset;\nuniform vec3 ChunkOffsetExtra;\n");

        List<String> warnings = upgrade(35);

        Map<String, Object> core = readJson(CORE + "rendertype_solid.json");
        List<Object> uniforms = JsonAccess.array(core, "uniforms");
        assertThat(JsonAccess.object(uniforms.get(0))).containsEntry("name", "ModelOffset");
        assertThat(readText(CORE + "rendertype_solid.vsh"))
                .contains("uniform vec3 ModelOffset;", "Position + ModelOffset")
                .doesNotContain("ChunkOffset");
        assertThat(readText(CORE + "rendertype_cutout.vsh"))
                .isEqualTo("uniform vec3 ModelOffset;\nuniform vec3 ChunkOffsetExtra;\n");
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format35DeletesRetiredCloudProgramStages() throws IOException {
        writePack(34);
        String[] retired = {
                CORE + "rendertype_clouds.json",
                CORE + "rendertype_clouds.vsh",
                CORE + "rendertype_clouds.fsh"};
        writeText(retired[0], "{\"samplers\":[{\"name\":\"Sampler0\"}]}");
        writeText(retired[1], "in vec2 UV0;\nin vec3 Normal;\n");
        writeText(retired[2], "uniform sampler2D Sampler0;\n");

        List<String> warnings = upgrade(35);

        for (String file : retired) {
            assertThat(exists(file)).as(file).isFalse();
        }
        assertThat(warnings).isNotEmpty();
    }

    @Test
    void format35LeavesCustomNamespacePostProgramAndCoreShadersAlone() throws IOException {
        writePack(34);
        String customPost = CUSTOM + "shaders/post/blur.json";
        String customProgramJson = CUSTOM + "shaders/program/box_blur.json";
        String customProgramFsh = CUSTOM + "shaders/program/box_blur.fsh";
        String customCoreVsh = CUSTOM + "shaders/core/rendertype_solid.vsh";
        String customCloudFsh = CUSTOM + "shaders/core/rendertype_clouds.fsh";
        writeText(customPost, "{\"targets\":[\"swap\"]}");
        writeText(customProgramJson, "{\"samplers\":[{\"name\":\"DiffuseSampler\"}]}");
        writeText(customProgramFsh, "uniform sampler2D DiffuseSampler;\nuniform vec2 InSize;\n");
        writeText(customCoreVsh, "uniform vec3 ChunkOffset;\n");
        writeText(customCloudFsh, "uniform sampler2D Sampler0;\n");

        upgrade(35);

        assertThat(readText(customPost)).isEqualTo("{\"targets\":[\"swap\"]}");
        assertThat(readText(customProgramJson))
                .isEqualTo("{\"samplers\":[{\"name\":\"DiffuseSampler\"}]}");
        assertThat(readText(customProgramFsh))
                .isEqualTo("uniform sampler2D DiffuseSampler;\nuniform vec2 InSize;\n");
        assertThat(readText(customCoreVsh)).isEqualTo("uniform vec3 ChunkOffset;\n");
        assertThat(readText(customCloudFsh)).isEqualTo("uniform sampler2D Sampler0;\n");
    }
}
