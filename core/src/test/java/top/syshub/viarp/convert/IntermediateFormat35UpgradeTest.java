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

/** 24w33a：后处理链 schema 整份换掉、program sampler 与 core uniform 改名、云程序重写、bundle 与光效死文件。 */
class IntermediateFormat35UpgradeTest {

    private static final String VANILLA = "assets/minecraft/";
    private static final String CUSTOM = "assets/custom_pack/";
    private static final String CORE = VANILLA + "shaders/core/";
    private static final String PROGRAM = VANILLA + "shaders/program/";
    private static final String POST = VANILLA + "shaders/post/";

    @TempDir
    Path temp;

    @Test
    void deletesLegacyPostChainButKeepsTheNewSchemaOne() throws IOException {
        writeMcmeta(34);
        // 旧 schema：targets 是数组，pass 用 intarget/outtarget；新 Codec 要 map 与必填 output，必然解析失败。
        writeText(POST + "blur.json", "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"box_blur\","
                + "\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        // 新 schema：targets 是对象，pass 用 inputs/output，24w33a 自己就是这个形状，不能动。
        String migrated = "{\"targets\":{\"swap\":{}},\"passes\":[{\"name\":\"box_blur\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],\"output\":\"swap\"}]}";
        writeText(POST + "invert.json", migrated);

        List<String> warnings = upgrade(35);

        assertThat(temp.resolve(POST + "blur.json")).doesNotExist();
        assertThat(temp.resolve(POST + "invert.json")).exists();
        assertThat(readText(POST + "invert.json")).isEqualTo(migrated);
        assertThat(warnings).anyMatch(w -> w.contains("shaders/post/blur.json")
                && w.contains("can never be loaded again"));
        assertThat(warnings).noneMatch(w -> w.contains("shaders/post/invert.json"));
    }

    @Test
    void acceptsNewSchemaThatOmitsTheTargetsField() throws IOException {
        writeMcmeta(34);
        // targets 在新 Codec 里是 optionalFieldOf，省略它是合法的新写法，不能当成旧 schema 删掉。
        writeText(POST + "creeper.json", "{\"passes\":[{\"name\":\"color_convolve\","
                + "\"inputs\":[{\"sampler_name\":\"In\",\"target\":\"minecraft:main\"}],\"output\":\"minecraft:main\"}]}");

        List<String> warnings = upgrade(35);

        assertThat(temp.resolve(POST + "creeper.json")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void renamesDiffuseSamplerInProgramJsonAndFragmentShader() throws IOException {
        writeMcmeta(34);
        writeText(PROGRAM + "box_blur.json", "{\"samplers\":[{\"name\":\"DiffuseSampler\"}],"
                + "\"uniforms\":[{\"name\":\"InSize\",\"type\":\"float\",\"count\":2,\"values\":[1.0,1.0]}]}");
        writeText(PROGRAM + "box_blur.fsh", "uniform sampler2D DiffuseSampler;\nuniform vec2 InSize;\n"
                + "void main() { fragColor = texture(DiffuseSampler, texCoord); }\n");

        List<String> warnings = upgrade(35);

        // 新链按 sampler_name + "Sampler" 绑定，旧名取不到纹理；尺寸 uniform 由 sampler_name 派生，InSize 不用动。
        assertThat(readText(PROGRAM + "box_blur.json")).contains("InSampler").doesNotContain("DiffuseSampler");
        assertThat(readText(PROGRAM + "box_blur.fsh")).contains("uniform sampler2D InSampler;")
                .contains("texture(InSampler, texCoord)").contains("InSize").doesNotContain("DiffuseSampler");
        assertThat(warnings).anyMatch(w -> w.contains("box_blur.fsh") && w.contains("DiffuseSampler -> InSampler"));
    }

    @Test
    void renamesTransparencyMainSamplersToTheirOwnNames() throws IOException {
        writeMcmeta(34);
        writeText(PROGRAM + "transparency.fsh", "uniform sampler2D DiffuseSampler;\n"
                + "uniform sampler2D DiffuseDepthSampler;\nuniform sampler2D TranslucentSampler;\n");

        List<String> warnings = upgrade(35);

        // 主颜色与主深度在 24w33a 各自独立命名，不能统一改成 InSampler。
        assertThat(readText(PROGRAM + "transparency.fsh")).contains("uniform sampler2D MainSampler;")
                .contains("uniform sampler2D MainDepthSampler;")
                .contains("uniform sampler2D TranslucentSampler;");
        assertThat(warnings).anyMatch(w -> w.contains("MainSampler") && w.contains("MainDepthSampler"));
    }

    @Test
    void renamesChunkOffsetInCoreDefinitionsAndVertexShaders() throws IOException {
        writeMcmeta(34);
        writeText(CORE + "rendertype_solid.json", "{\"uniforms\":[{\"name\":\"ChunkOffset\",\"type\":\"float\","
                + "\"count\":3,\"values\":[0.0,0.0,0.0]}]}");
        writeText(CORE + "rendertype_solid.vsh", "uniform vec3 ChunkOffset;\nvoid main() {\n"
                + "    vec3 pos = Position + ChunkOffset;\n}\n");

        List<String> warnings = upgrade(35);

        // 新版只 set MODEL_OFFSET：旧名取不到 uniform 就恒为 0，区块会全部叠在原点。
        assertThat(readText(CORE + "rendertype_solid.json")).contains("ModelOffset").doesNotContain("ChunkOffset");
        assertThat(readText(CORE + "rendertype_solid.vsh")).contains("uniform vec3 ModelOffset;")
                .contains("Position + ModelOffset").doesNotContain("ChunkOffset");
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_solid.vsh") && w.contains("ChunkOffset -> ModelOffset"));
    }

    @Test
    void renamesOnlyWholeTokensSoSimilarIdentifiersSurvive() throws IOException {
        writeMcmeta(34);
        writeText(CORE + "rendertype_cutout.vsh", "uniform vec3 ChunkOffset;\nuniform vec3 ChunkOffsetExtra;\n");

        upgrade(35);

        // 整词匹配：ChunkOffsetExtra 是另一个 uniform，不能被顺手改成 ModelOffsetExtra。
        assertThat(readText(CORE + "rendertype_cutout.vsh"))
                .isEqualTo("uniform vec3 ModelOffset;\nuniform vec3 ChunkOffsetExtra;\n");
    }

    @Test
    void deletesRetiredCloudProgramAndExplainsTheNewContract() throws IOException {
        writeMcmeta(34);
        writeText(CORE + "rendertype_clouds.json", "{\"samplers\":[{\"name\":\"Sampler0\"}]}");
        writeText(CORE + "rendertype_clouds.vsh", "in vec2 UV0;\nin vec3 Normal;\n");
        writeText(CORE + "rendertype_clouds.fsh", "uniform sampler2D Sampler0;\n");

        List<String> warnings = upgrade(35);

        assertThat(temp.resolve(CORE + "rendertype_clouds.json")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_clouds.vsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_clouds.fsh")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_clouds.fsh")
                && w.contains("POSITION_COLOR only"));
    }

    @Test
    void removesRetiredBundleSpritesAndTheOrphanedGlintSidecar() throws IOException {
        writeMcmeta(34);
        String bundle = VANILLA + "textures/gui/sprites/container/bundle/";
        writeText(bundle + "background.png", "png");
        writeText(bundle + "background.png.mcmeta", "{}");
        writeText(bundle + "blocked_slot.png", "png");
        writeText(bundle + "slot.png", "png");
        writeText(VANILLA + "models/item/bundle_filled.json", "{}");
        writeText(VANILLA + "textures/item/bundle_filled.png", "png");
        writeText(VANILLA + "textures/misc/enchanted_item_glint.png.mcmeta", "{}");

        List<String> warnings = upgrade(35);

        assertThat(temp.resolve(bundle + "background.png")).doesNotExist();
        assertThat(temp.resolve(bundle + "background.png.mcmeta")).doesNotExist();
        assertThat(temp.resolve(bundle + "blocked_slot.png")).doesNotExist();
        assertThat(temp.resolve(bundle + "slot.png")).doesNotExist();
        assertThat(temp.resolve(VANILLA + "models/item/bundle_filled.json")).doesNotExist();
        assertThat(temp.resolve(VANILLA + "textures/item/bundle_filled.png")).doesNotExist();
        assertThat(temp.resolve(VANILLA + "textures/misc/enchanted_item_glint.png.mcmeta")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("container/bundle/slot.png"));
        assertThat(warnings).anyMatch(w -> w.contains("enchanted_item_glint.png.mcmeta")
                && w.contains("never had a main texture"));
    }

    @Test
    void keepsBundleProgressBarBorderAndTheLiveGlintSidecars() throws IOException {
        writeMcmeta(34);
        String bundle = VANILLA + "textures/gui/sprites/container/bundle/";
        writeText(bundle + "bundle_progressbar_border.png", "png");
        writeText(VANILLA + "textures/misc/enchanted_glint_item.png.mcmeta", "{}");
        writeText(VANILLA + "textures/misc/enchanted_glint_entity.png.mcmeta", "{}");

        List<String> warnings = upgrade(35);

        // 24w33a 新引入的进度条边框与两张真图的边车都是活的，不能被顺手清掉。
        assertThat(temp.resolve(bundle + "bundle_progressbar_border.png")).exists();
        assertThat(temp.resolve(VANILLA + "textures/misc/enchanted_glint_item.png.mcmeta")).exists();
        assertThat(temp.resolve(VANILLA + "textures/misc/enchanted_glint_entity.png.mcmeta")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeMcmeta(34);
        writeText(CUSTOM + "shaders/post/blur.json", "{\"targets\":[\"swap\"]}");
        writeText(CUSTOM + "shaders/program/box_blur.fsh", "uniform sampler2D DiffuseSampler;\n");
        writeText(CUSTOM + "shaders/core/rendertype_solid.vsh", "uniform vec3 ChunkOffset;\n");
        writeText(CUSTOM + "shaders/core/rendertype_clouds.fsh", "uniform sampler2D Sampler0;\n");

        List<String> warnings = upgrade(35);

        // 原版入口一律走 withDefaultNamespace，其它命名空间既没有装载入口也不该被改或误报。
        assertThat(readText(CUSTOM + "shaders/post/blur.json")).contains("targets");
        assertThat(readText(CUSTOM + "shaders/program/box_blur.fsh")).contains("DiffuseSampler");
        assertThat(readText(CUSTOM + "shaders/core/rendertype_solid.vsh")).contains("ChunkOffset");
        assertThat(temp.resolve(CUSTOM + "shaders/core/rendertype_clouds.fsh")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesPackUntouchedWithoutShaderOrBundleOverrides() throws IOException {
        writeMcmeta(34);
        writeText(VANILLA + "textures/gui/sprites/hud/hotbar.png", "png");

        List<String> warnings = upgrade(35);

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
