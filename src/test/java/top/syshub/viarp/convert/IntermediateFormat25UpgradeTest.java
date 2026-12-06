package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat25UpgradeTest {

    private static final String OLD_CLOUD = "assets/minecraft/shaders/core/position_tex_color_normal.fsh";
    private static final String NEW_CLOUD = "assets/minecraft/shaders/core/rendertype_clouds.fsh";
    private static final String FOG_INCLUDE = "assets/minecraft/shaders/include/fog.glsl";
    private static final String LIGHT_INCLUDE = "assets/minecraft/shaders/include/light.glsl";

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

    private static final String MODERN_FOG_GLSL = "#version 150\n"
            + "float fog_distance(vec3 pos, int shape) {\n"
            + "    return length(pos);\n}\n";

    @TempDir
    Path temp;

    @Test
    void migratesOnlyTheCloudFragmentAndPreservesAuthorCode() throws IOException {
        writePack(24);
        write(OLD_CLOUD, LEGACY_CLOUD);

        List<String> warnings = upgrade(25);

        assertThat(read(NEW_CLOUD)).isEqualTo(CLOUD_INTERFACE + CLOUD_BODY);
        // 退役阶段在新版已无消费者，迁移后必须删除，否则留下永远不会被编译的影子覆写。
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/shaders/core/rendertype_clouds.vsh")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/shaders/core/rendertype_clouds.json")).doesNotExist();
        assertThat(warnings).isEmpty();
    }

    @Test
    void migratesCustomCloudFragmentMathWithoutReadingNormalAndSupportsReleaseSources() throws IOException {
        writePack(22);
        String customCloud = CLOUD_INTERFACE + "in vec4 normal;\n"
                + "\nout vec4 fragColor;\n\nvoid main() {\n"
                + "    vec4 base = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
                + "    base.rgb = mix(base.rgb, vec3(1.0, 0.7, 0.5), 0.25);\n"
                + "    if (base.a * linear_fog_fade(vertexDistance, FogStart, FogEnd) < 0.05) { discard; }\n"
                + "    fragColor = base;\n}\n";
        write(OLD_CLOUD, customCloud);

        assertThat(upgrade(34)).isEmpty();

        assertThat(read(NEW_CLOUD)).isEqualTo(customCloud.replace("in vec4 normal;\n", ""));
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
    }

    @Test
    void migratesStockTemplateToTheLatestVerifiedTargetWithItsLineEndings() throws IOException {
        writePack(15);
        String legacy = LEGACY_CLOUD.replace(" * vec4(0.8, 0.9, 1.0, 1.0)", "").replace("0.35", "0.1")
                .replace("    // Keep the pack author's tint and alpha cutout.\n", "")
                .replace("\n", "\r\n");
        write(OLD_CLOUD, legacy);

        assertThat(upgrade(34)).isEmpty();

        assertThat(read(NEW_CLOUD)).isEqualTo(legacy.replace("in vec4 normal;\r\n", ""));
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
    }

    @Test
    void migratesTheEffectiveSourceOverlayInsteadOfTheBaseFragment() throws IOException {
        write("pack.mcmeta", "{\"pack\":{\"pack_format\":24,\"description\":\"test\"},"
                + "\"overlays\":{\"entries\":[{\"formats\":24,\"directory\":\"overlay\"}]}}");
        write(OLD_CLOUD, LEGACY_CLOUD.replace("0.35", "0.75"));
        write("overlay/" + OLD_CLOUD, LEGACY_CLOUD);

        assertThat(upgrade(25)).isEmpty();

        assertThat(read(NEW_CLOUD)).isEqualTo(CLOUD_INTERFACE + CLOUD_BODY);
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
    }

    @Test
    void stripsUnusedNormalDeclarationFromActiveVanillaCoreFragments() throws IOException {
        writePack(24);
        String solidFsh = "assets/minecraft/shaders/core/rendertype_solid.fsh";
        String entityFsh = "assets/minecraft/shaders/core/rendertype_entity_solid.fsh";
        String legacySolid = SOLID_FSH_HEADER + "in vec4 normal;\n" + SOLID_FSH_BODY;
        String alreadyCleanEntity = "#version 150\nin vec4 vertexColor;\nout vec4 fragColor;\nvoid main() { fragColor = vertexColor; }\n";
        write(solidFsh, legacySolid);
        write(entityFsh, alreadyCleanEntity);

        assertThat(upgrade(25)).isEmpty();

        assertThat(read(solidFsh)).isEqualTo(SOLID_FSH_HEADER + SOLID_FSH_BODY);
        assertThat(read(entityFsh)).isEqualTo(alreadyCleanEntity);
    }

    @Test
    void deletesIncompatibleFogIncludeAndIncompatibleActiveVertexShaderThenSalvagesSafeFragment() throws IOException {
        writePack(24);
        String entityVsh = "assets/minecraft/shaders/core/rendertype_entity_solid.vsh";
        String entityFsh = "assets/minecraft/shaders/core/rendertype_entity_solid.fsh";
        write(FOG_INCLUDE, LEGACY_FOG_GLSL);
        write(entityVsh, "#version 150\n#moj_import <fog.glsl>\n"
                + "in vec3 Position;\nuniform mat4 ModelViewMat;\nuniform mat4 ProjMat;\n"
                + "uniform mat3 IViewRotMat;\nuniform int FogShape;\n"
                + "out float vertexDistance;\nout vec4 vertexColor;\nout vec2 texCoord0;\nout vec4 normal;\n"
                + "void main() {\n"
                + "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n"
                + "    vertexDistance = fog_distance(ModelViewMat, IViewRotMat * Position, FogShape);\n"
                + "}\n");
        write(entityFsh, SOLID_FSH_HEADER + "in vec4 normal;\n" + SOLID_FSH_BODY);

        List<String> warnings = upgrade(32);

        assertThat(temp.resolve(FOG_INCLUDE)).doesNotExist();
        assertThat(temp.resolve(entityVsh)).doesNotExist();
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + FOG_INCLUDE + "]") && s.contains("removed"));
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + entityVsh + "]") && s.contains("removed"));
        // 兼容的片段着色器在移除冲突的 VSH 后得以自动剥离无用 normal 并继续保留。
        assertThat(read(entityFsh)).isEqualTo(SOLID_FSH_HEADER + SOLID_FSH_BODY);
    }

    @Test
    void deletesActiveCustomVertexAndCascadesCustomJsonOnCompileBreakage() throws IOException {
        writePack(24);
        String programJson = "assets/minecraft/shaders/core/rendertype_solid.json";
        String customVsh = "assets/minecraft/shaders/core/my_wave.vsh";
        String localHelper = "assets/minecraft/shaders/core/wave_fog.glsl";
        write(programJson, "{\"vertex\":\"minecraft:my_wave\",\"fragment\":\"rendertype_solid\"}");
        write(customVsh, "#version 150\n#moj_import \"wave_fog.glsl\"\nvoid main() { waveFog(); }\n");
        write(localHelper, "#moj_import <fog.glsl>\n"
                + "uniform mat4 ModelViewMat;\nuniform int FogShape;\nin vec3 Position;\n"
                + "float waveFog() { return fog_distance(ModelViewMat, Position, FogShape); }\n");

        List<String> warnings = upgrade(25);

        assertThat(temp.resolve(customVsh)).doesNotExist();
        assertThat(temp.resolve(programJson)).doesNotExist();
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + customVsh + "]") && s.contains("removed"));
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + programJson + "]") && s.contains("removed"));
    }

    @Test
    void deletesActiveProgramJsonReferencingMissingRetiredVanillaStage() throws IOException {
        writePack(24);
        String programJson = "assets/minecraft/shaders/core/rendertype_entity_cutout.json";
        write(programJson, "{\"vertex\":\"position_tex_color_normal\",\"fragment\":\"rendertype_entity_cutout\"}");

        List<String> warnings = upgrade(25);

        assertThat(temp.resolve(programJson)).doesNotExist();
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + programJson + "]") && s.contains("removed"));
    }

    @Test
    void deletesRetiredStageButWarnsForLoadSafeUnautomatedShadersInFormat25() throws IOException {
        writePack(24);
        String deadProgramJson = "assets/minecraft/shaders/core/position_color_normal.json";
        String emissiveVsh = "assets/minecraft/shaders/core/rendertype_entity_translucent_emissive.vsh";
        String normalReadingFsh = "assets/minecraft/shaders/core/rendertype_cutout.fsh";
        String normalFshBody = SOLID_FSH_HEADER + "in vec4 normal;\nout vec4 fragColor;\n"
                + "void main() { fragColor = vec4(abs(normal.rgb), 1.0); }\n";
        write(deadProgramJson, "{\"vertex\":\"position_color_normal\",\"fragment\":\"position_color_normal\"}");
        write(LIGHT_INCLUDE, "#version 150\nvec4 minecraft_mix_light(vec3 d0, vec3 d1, vec3 n, vec4 c) { return c; }\n");
        write(emissiveVsh, "#version 150\n#moj_import <light.glsl>\nvoid main() { gl_Position = vec4(0.0); }\n");
        write(normalReadingFsh, normalFshBody);

        List<String> warnings = upgrade(25);

        // 退役阶段原版不再查找，删除后由原版程序接管；无法安全迁移的 include/阶段也删除，让原版同名资源接管。
        assertThat(temp.resolve(deadProgramJson)).doesNotExist();
        assertThat(temp.resolve(LIGHT_INCLUDE)).doesNotExist();
        assertThat(temp.resolve(emissiveVsh)).doesNotExist();
        // 读取已消失 normal 的片元无法等价迁移，删除以免留下编译失败的影子覆写。
        assertThat(temp.resolve(normalReadingFsh)).doesNotExist();
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + deadProgramJson + "]"));
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + LIGHT_INCLUDE + "]"));
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + emissiveVsh + "]"));
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + normalReadingFsh + "]"));
    }

    @Test
    void deletesNormalReadingAndOrphanedFragmentsWhoseVertexStageIsGone() throws IOException {
        writePack(24);
        String normalReadingFsh = "assets/minecraft/shaders/core/rendertype_cutout.fsh";
        String normalBody = SOLID_FSH_HEADER + "in vec4 normal;\nout vec4 fragColor;\n"
                + "void main() { fragColor = vec4(abs(normal.rgb), 1.0); }\n";
        String glintVsh = "assets/minecraft/shaders/core/rendertype_entity_glint.vsh";
        String glintFsh = "assets/minecraft/shaders/core/rendertype_entity_glint.fsh";
        String glintFshBody = "#version 150\nin vec4 customGlint;\nout vec4 fragColor;\n"
                + "void main() { fragColor = customGlint; }\n";
        write(normalReadingFsh, normalBody);
        write(glintVsh, "#version 150\n#moj_import <fog.glsl>\nuniform mat4 ModelViewMat;\nuniform int FogShape;\n"
                + "in vec3 Position;\nout vec4 customGlint;\n"
                + "void main() { customGlint = vec4(fog_distance(ModelViewMat, Position, FogShape)); }\n");
        write(glintFsh, glintFshBody);

        List<String> warnings = upgrade(36);

        assertThat(temp.resolve(glintVsh)).doesNotExist();
        assertThat(temp.resolve(normalReadingFsh)).doesNotExist();
        assertThat(temp.resolve(glintFsh)).doesNotExist();
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + glintVsh + "]") && s.contains("removed"));
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + normalReadingFsh + "]") && s.contains("removed"));
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + glintFsh + "]") && s.contains("removed"));
    }

    @Test
    void doesNotSkipCloudMigrationInsideFormat25StepWhenUpgradingAcrossLaterFormats() throws IOException {
        writePack(24);
        write(OLD_CLOUD, LEGACY_CLOUD);

        // 跨到 34 为止：35 会整份重写云程序契约，届时这份迁移产物本身就该被淘汰（见下一个用例）。
        assertThat(upgrade(34)).isEmpty();

        assertThat(read(NEW_CLOUD)).isEqualTo(CLOUD_INTERFACE + CLOUD_BODY);
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
    }

    @Test
    void retiresTheMigratedCloudFragmentOnceFormat35RewritesTheContract() throws IOException {
        writePack(24);
        write(OLD_CLOUD, LEGACY_CLOUD);

        List<String> warnings = upgrade(35);

        // 25 迁出来的片元仍按旧契约采样 Sampler0、读 texCoord0；24w33a 只供 POSITION_COLOR 且不再绑云贴图，
        // 它从「等价迁移产物」退化成无供给方的死文件，35 必须删掉并说明。
        assertThat(temp.resolve(NEW_CLOUD)).doesNotExist();
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
        assertThat(warnings).anyMatch(s -> s.contains("Format 35 [" + NEW_CLOUD + "]")
                && s.contains("POSITION_COLOR only"));
    }

    @Test
    void doesNotOverwriteAnAuthoredDestinationEvenWithDifferentCase() throws IOException {
        writePack(24);
        write(OLD_CLOUD, LEGACY_CLOUD);
        String alias = NEW_CLOUD.replace("rendertype_clouds", "Rendertype_clouds");
        write(alias, "author destination");

        assertThat(upgrade(25)).anyMatch(s -> s.contains("Format 25") && s.contains("destination is occupied"));
        assertThat(read(alias)).isEqualTo("author destination");
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
    }

    @Test
    void doesNotMixTheAuthoredFragmentWithASamePackVertexStage() throws IOException {
        writePack(24);
        write(OLD_CLOUD, LEGACY_CLOUD);
        String vertex = OLD_CLOUD.replace(".fsh", ".vsh");
        write(vertex, "custom vertex");

        List<String> warnings = upgrade(25);
        assertRetainedCloudWith(warnings, vertex);
        // 退役阶段连作者自带的同名顶点阶段一起失效，同属新版无消费者的死文件。
        assertThat(temp.resolve(vertex)).doesNotExist();
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + vertex + "]") && s.contains("removed"));
    }

    @Test
    void retainsCompatibleCustomFogIncludeAndBlocksCloudAssumption() throws IOException {
        writePack(24);
        write(OLD_CLOUD, LEGACY_CLOUD);
        write(FOG_INCLUDE, MODERN_FOG_GLSL);

        assertRetainedCloudWith(upgrade(25), FOG_INCLUDE);
        assertThat(read(FOG_INCLUDE)).isEqualTo(MODERN_FOG_GLSL);
    }

    @Test
    void doesNotAssumeVanillaDependenciesWithAPackFilter() throws IOException {
        write("pack.mcmeta", "{\"pack\":{\"pack_format\":24,\"description\":\"test\"},"
                + "\"filter\":{\"block\":[{\"namespace\":\"minecraft\"}]}}");
        write(OLD_CLOUD, LEGACY_CLOUD);

        assertRetainedCloudWith(upgrade(25), "pack filter");
    }

    @Test
    void doesNotChangeTheFragmentForAnotherCoreProgram() throws IOException {
        writePack(24);
        write(OLD_CLOUD, LEGACY_CLOUD);
        String program = "assets/minecraft/shaders/core/rendertype_solid.json";
        String definition = "{\"fragment\":\"minecraft:rendertype_clouds\"}";
        write(program, definition);

        assertRetainedCloudWith(upgrade(25), "already refers to the destination fragment: " + program);
        assertThat(read(program)).isEqualTo(definition);
    }

    @Test
    void rejectsARealReadOfTheRemovedVaryingInCloudFragment() throws IOException {
        writePack(24);
        String custom = LEGACY_CLOUD.replace("vertexColor * ColorModulator", "vertexColor * normal * ColorModulator");
        write(OLD_CLOUD, custom);

        assertRetainedCloudWith(upgrade(25), "reads removed normal varying");
    }

    @Test
    void doesNotRewriteMacroControlledFragments() throws IOException {
        writePack(24);
        String custom = LEGACY_CLOUD.replace("void main()", "#define CUSTOM_ALPHA 0.35\nvoid main()").replace("< 0.35", "< CUSTOM_ALPHA");
        write(OLD_CLOUD, custom);

        assertRetainedCloudWith(upgrade(25), "macro or unsupported preprocessor directive");
    }

    @Test
    void ignoresSameNameResourcesInCustomNamespaces() throws IOException {
        writePack(24);
        String custom = OLD_CLOUD.replace("/minecraft/", "/my_pack/");
        write(custom, LEGACY_CLOUD);
        write("assets/minecraft/shaders/core/not_a_vanilla_program.vsh", "custom vertex");

        assertThat(upgrade(25)).isEmpty();

        assertThat(temp.resolve(NEW_CLOUD)).doesNotExist();
        assertThat(temp.resolve(NEW_CLOUD.replace("/minecraft/", "/my_pack/"))).doesNotExist();
        assertThat(read(custom)).isEqualTo(LEGACY_CLOUD);
    }

    private void assertRetainedCloudWith(List<String> warnings, String reason) throws IOException {
        assertThat(warnings).anyMatch(s -> s.contains("Format 25 [" + OLD_CLOUD + "]") && s.contains(reason));
        assertThat(temp.resolve(NEW_CLOUD)).doesNotExist();
        // 即便无法自动迁移，退役的云片元本身也已无消费者，同样删除以免留下影子覆写。
        assertThat(temp.resolve(OLD_CLOUD)).doesNotExist();
    }

    private void writePack(int source) throws IOException {
        write("pack.mcmeta", "{\"pack\":{\"pack_format\":" + source + ",\"description\":\"test\"}}");
    }

    private void write(String file, String content) throws IOException {
        Path path = temp.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private String read(String file) throws IOException {
        return Files.readString(temp.resolve(file), StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int target) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(target), false);
    }
}
