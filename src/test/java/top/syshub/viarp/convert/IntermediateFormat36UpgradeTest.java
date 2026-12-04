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

/** 24w34a：核心程序 id 命名空间化并合并成共享程序、后处理链搬到 post_effect/、stage 配置搬到 shaders/post/。 */
class IntermediateFormat36UpgradeTest {

    private static final String VANILLA = "assets/minecraft/";
    private static final String CUSTOM = "assets/custom_pack/";
    private static final String CORE = VANILLA + "shaders/core/";
    private static final String PROGRAM = VANILLA + "shaders/program/";
    private static final String POST = VANILLA + "shaders/post/";
    private static final String POST_EFFECT = VANILLA + "post_effect/";

    @TempDir
    Path temp;

    @Test
    void namespacesBareCoreProgramIds() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_text.json", "{\"vertex\":\"rendertype_text\",\"fragment\":\"rendertype_text\","
                + "\"samplers\":[{\"name\":\"Sampler0\"}],\"uniforms\":[]}");

        List<String> warnings = upgrade(36);

        // 裸名在 36 会被当成 minecraft:rendertype_text 去找 shaders/rendertype_text.vsh，必编程序编译失败会崩客户端。
        assertThat(readText(CORE + "rendertype_text.json"))
                .contains("\"vertex\": \"minecraft:core/rendertype_text\"")
                .contains("\"fragment\": \"minecraft:core/rendertype_text\"")
                .contains("Sampler0");
        assertThat(warnings).anyMatch(w -> w.contains("shaders/core/rendertype_text.json")
                && w.contains("no longer prefixes a bare name"));
    }

    @Test
    void mergesDedicatedEntityProgramsIntoTheSharedEntityProgram() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_entity_cutout.json", "{\"vertex\":\"rendertype_entity_cutout\","
                + "\"fragment\":\"rendertype_entity_cutout\",\"samplers\":[{\"name\":\"Sampler0\"}]}");

        List<String> warnings = upgrade(36);

        // 漏掉 ALPHA_CUTOUT 不会报错，只会静默按共享程序的默认行为渲染，所以 defines 必须补上。
        assertThat(readText(CORE + "rendertype_entity_cutout.json"))
                .contains("\"vertex\": \"minecraft:core/entity\"")
                .contains("\"fragment\": \"minecraft:core/entity\"")
                .contains("\"ALPHA_CUTOUT\": \"0.1\"");
        assertThat(warnings).anyMatch(w -> w.contains("merged rendertype_entity_cutout")
                && w.contains("defines"));
    }

    @Test
    void usesTheHalfAlphaCutoutOfTheMippedTerrainProgram() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_cutout_mipped.json", "{\"vertex\":\"rendertype_cutout_mipped\","
                + "\"fragment\":\"rendertype_cutout_mipped\"}");

        upgrade(36);

        // 树叶与草方块走 0.5，写成 0.1 会让远端像素被裁掉。
        assertThat(readText(CORE + "rendertype_cutout_mipped.json"))
                .contains("\"minecraft:core/terrain\"").contains("\"ALPHA_CUTOUT\": \"0.5\"");
    }

    @Test
    void keepsAuthorDeclaredDefinesAndOnlyFillsTheMissingFlags() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_eyes.json", "{\"vertex\":\"rendertype_eyes\",\"fragment\":\"rendertype_eyes\","
                + "\"defines\":{\"flags\":[\"CUSTOM\"]}}");

        upgrade(36);

        String json = readText(CORE + "rendertype_eyes.json");
        assertThat(json).contains("\"minecraft:core/entity\"").contains("\"CUSTOM\"")
                .contains("EMISSIVE").contains("NO_OVERLAY").contains("NO_CARDINAL_LIGHTING");
    }

    @Test
    void leavesCoreDefinitionAloneWhenItIsAlreadyNamespaced() throws IOException {
        writeMcmeta(35);
        String current = "{\"vertex\":\"minecraft:core/rendertype_text\","
                + "\"fragment\":\"minecraft:core/rendertype_text\"}";
        writeText(CORE + "rendertype_text.json", current);

        List<String> warnings = upgrade(36);

        assertThat(readText(CORE + "rendertype_text.json")).isEqualTo(current);
        assertThat(warnings).isEmpty();
    }

    @Test
    void movesLegacyPostChainToPostEffectAndRenamesPassPrograms() throws IOException {
        writeMcmeta(35);
        writeText(POST + "blur.json", "{\"targets\":{\"swap\":{}},\"passes\":[{\"name\":\"box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],\"output\":\"swap\","
                + "\"uniforms\":[{\"name\":\"BlurDir\",\"values\":[1.0,0.0]}]}]}");

        List<String> warnings = upgrade(36);

        // 旧链留在 shaders/post/ 会被当成程序配置解析失败，还会占住 minecraft:post/blur 这个 id，把原版 stage 配置挤掉。
        assertThat(temp.resolve(POST + "blur.json")).doesNotExist();
        assertThat(readText(POST_EFFECT + "blur.json"))
                .contains("\"program\": \"minecraft:post/box_blur\"")
                .doesNotContain("\"name\": \"box_blur\"")
                .contains("\"sampler_name\": \"In\"");
        assertThat(warnings).anyMatch(w -> w.contains("post_effect/blur.json") && w.contains("moved the chain"));
    }

    @Test
    void removesLegacyChainWhenThePackShipsItsOwnPostEffectCounterpart() throws IOException {
        writeMcmeta(35);
        writeText(POST + "invert.json", "{\"passes\":[{\"name\":\"invert\",\"output\":\"minecraft:main\"}]}");
        String own = "{\"passes\":[{\"program\":\"minecraft:post/invert\",\"output\":\"minecraft:main\"}]}";
        writeText(POST_EFFECT + "invert.json", own);

        List<String> warnings = upgrade(36);

        assertThat(temp.resolve(POST + "invert.json")).doesNotExist();
        assertThat(readText(POST_EFFECT + "invert.json")).isEqualTo(own);
        assertThat(warnings).anyMatch(w -> w.contains("shaders/post/invert.json")
                && w.contains("takes the minecraft:post id"));
    }

    @Test
    void rewritesChainsThatAlreadySitInThePostEffectDirectory() throws IOException {
        writeMcmeta(35);
        writeText(POST_EFFECT + "creeper.json", "{\"passes\":[{\"name\":\"creeper\",\"output\":\"minecraft:main\"}]}");

        upgrade(36);

        assertThat(readText(POST_EFFECT + "creeper.json")).contains("\"program\": \"minecraft:post/creeper\"");
    }

    @Test
    void removesTheTwoRetiredCoreDefinitionsAndTheirStages() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_entity_glint_direct.json", "{\"vertex\":\"rendertype_entity_glint_direct\","
                + "\"fragment\":\"rendertype_entity_glint_direct\"}");
        writeText(CORE + "rendertype_entity_glint_direct.fsh", "void main() {}\n");
        writeText(CORE + "rendertype_entity_translucent_cull.json", "{\"vertex\":\"rendertype_entity_translucent_cull\","
                + "\"fragment\":\"rendertype_entity_translucent_cull\"}");

        List<String> warnings = upgrade(36);

        // CoreShaders 的预编译清单里没有这两个 id，34a 把它们的定义与阶段文件一起删了。
        assertThat(temp.resolve(CORE + "rendertype_entity_glint_direct.json")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_entity_glint_direct.fsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_entity_translucent_cull.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_entity_glint_direct.json")
                && w.contains("dropped the rendertype_entity_glint_direct core program"));
    }

    @Test
    void movesProgramDirectoryNextToTheChainsAndNamespacesStageIds() throws IOException {
        writeMcmeta(35);
        writeText(PROGRAM + "box_blur.json", "{\"vertex\":\"blur\",\"fragment\":\"box_blur\","
                + "\"attributes\":[\"Position\"],\"samplers\":[{\"name\":\"InSampler\"}]}");
        writeText(PROGRAM + "box_blur.fsh", "void main() {}\n");

        List<String> warnings = upgrade(36);

        assertThat(temp.resolve(PROGRAM + "box_blur.json")).doesNotExist();
        assertThat(temp.resolve(PROGRAM + "box_blur.fsh")).doesNotExist();
        // 36 的 stage 配置走 ShaderProgramConfig，attributes 与 blend 已从 schema 里去掉。
        assertThat(readText(POST + "box_blur.json"))
                .contains("\"vertex\": \"minecraft:post/blur\"")
                .contains("\"fragment\": \"minecraft:post/box_blur\"")
                .doesNotContain("attributes");
        assertThat(temp.resolve(POST + "box_blur.fsh")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("shaders/program/box_blur.json")
                && w.contains("moved"));
    }

    @Test
    void keepsTheOneStageBlendThatVanillaStillDeclares() throws IOException {
        writeMcmeta(35);
        writeText(PROGRAM + "entity_outline_box_blur.json", "{\"vertex\":\"blur\","
                + "\"fragment\":\"entity_outline_box_blur\",\"blend\":{\"func\":\"add\",\"srcrgb\":\"one\","
                + "\"dstrgb\":\"zero\"}}");

        upgrade(36);

        // 原版 34a 的 entity_outline_box_blur 保留 one/zero 这条 blend，其余 stage 配置的都删掉了。
        assertThat(readText(POST + "entity_outline_box_blur.json")).contains("\"blend\"").contains("\"srcrgb\": \"one\"");
    }

    @Test
    void keepsALoneLiveStageOverride() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_text.fsh", "void main() {}\n");

        List<String> warnings = upgrade(36);

        // rendertype_text 在 34a 仍是活程序；包里只改 .fsh 时不会自带 JSON，不能因此判定成死文件。
        assertThat(temp.resolve(CORE + "rendertype_text.fsh")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsALoneOverrideOfANamespacedStage() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "foo.fsh", "void main() {}\n");

        upgrade(36);

        // 自定义阶段名可能由作者的 JSON 或别的包引用，没有任何证据表明它已死。
        assertThat(temp.resolve(CORE + "foo.fsh")).exists();
    }

    @Test
    void deletesTheStagesThatNoDefinitionCanReferenceAnyMore() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_entity_cutout.fsh", "void main() {}\n");
        writeText(CORE + "lightmap.vsh", "void main() {}\n");

        List<String> warnings = upgrade(36);

        // 34a 把 rendertype_entity_cutout 合并进 entity；lightmap.json 在 35 就已把 vertex 指向 blit_screen。
        assertThat(temp.resolve(CORE + "rendertype_entity_cutout.fsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "lightmap.vsh")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_entity_cutout.fsh") && w.contains("merged"));
        assertThat(warnings).anyMatch(w -> w.contains("lightmap.vsh") && w.contains("retired the program"));
    }

    @Test
    void keepsANamespacedStageIdThatIsNotMinecraft() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_text.json", "{\"vertex\":\"custom:core/foo\",\"fragment\":\"rendertype_text\"}");

        upgrade(36);

        // 自定义命名空间不归本项目迁移；只把裸名补成 minecraft:core/。
        assertThat(readText(CORE + "rendertype_text.json"))
                .contains("\"vertex\": \"custom:core/foo\"")
                .contains("\"fragment\": \"minecraft:core/rendertype_text\"");
    }

    @Test
    void keepsANamespacedPassProgramThatIsNotMinecraft() throws IOException {
        writeMcmeta(35);
        writeText(POST + "blur.json", "{\"passes\":[{\"program\":\"custom:my_prog\",\"output\":\"minecraft:main\"}]}");

        List<String> warnings = upgrade(36);

        assertThat(readText(POST_EFFECT + "blur.json")).contains("\"program\": \"custom:my_prog\"");
        assertThat(warnings).anyMatch(w -> w.contains("left custom:my_prog untouched"));
    }

    @Test
    void removesALegacyChainWithoutPasses() throws IOException {
        writeMcmeta(35);
        writeText(POST + "empty.json", "{\"targets\":{\"swap\":{}}}");

        List<String> warnings = upgrade(36);

        // 没有 passes 的链在 35 不渲染任何东西；留在 shaders/post/ 会被 36 当成 stage 配置解析失败。
        assertThat(temp.resolve(POST + "empty.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("has no passes"));
    }

    @Test
    void removesRetiredDefinitionBeforeRewritingItsIds() throws IOException {
        writeMcmeta(35);
        writeText(CORE + "rendertype_entity_glint_direct.json", "{\"vertex\":\"rendertype_entity_glint_direct\","
                + "\"fragment\":\"rendertype_entity_glint_direct\"}");

        List<String> warnings = upgrade(36);

        // 先改后删会给同一个文件发两条互相矛盾的告警。
        assertThat(warnings).noneMatch(w -> w.contains("rewrote the ids"));
        assertThat(warnings).anyMatch(w -> w.contains("dropped the rendertype_entity_glint_direct core program"));
    }
    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeMcmeta(35);
        String definition = "{\"vertex\":\"rendertype_text\",\"fragment\":\"rendertype_text\"}";
        writeText(CUSTOM + "shaders/core/rendertype_text.json", definition);
        writeText(CUSTOM + "shaders/post/blur.json", "{\"passes\":[{\"name\":\"box_blur\",\"output\":\"minecraft:main\"}]}");
        writeText(CUSTOM + "shaders/program/box_blur.json", "{\"vertex\":\"blur\",\"fragment\":\"box_blur\"}");

        List<String> warnings = upgrade(36);

        // 原版只从 assets/minecraft/ 装载这些入口，自定义命名空间没有消费方。
        assertThat(readText(CUSTOM + "shaders/core/rendertype_text.json")).isEqualTo(definition);
        assertThat(temp.resolve(CUSTOM + "shaders/post/blur.json")).exists();
        assertThat(temp.resolve(CUSTOM + "shaders/program/box_blur.json")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesPackUntouchedWithoutShaderOverrides() throws IOException {
        writeMcmeta(35);
        writeText(VANILLA + "textures/gui/sprites/hud/hotbar.png", "png");

        List<String> warnings = upgrade(36);

        assertThat(warnings).isEmpty();
        assertThat(temp.resolve(VANILLA + "textures/gui/sprites/hud/hotbar.png")).exists();
    }

    private String readText(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
