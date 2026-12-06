package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.convert.modern.ModernPackUpgrades;
import top.syshub.viarp.pack.PackFormat;

class ModernFormat100MinorUpgradeTest {

    private static final String MODELS = "assets/minecraft/models/block/";
    private static final String SHADERS = "assets/minecraft/shaders/core/";

    @TempDir
    Path temp;

    /**
     * 100.2 仍高于当前客户端目标（PackFormatHistory.LAST_CLIENT_TARGET 为 97.1），
     * 格式链不会把它走到，所以直接对工作副本执行该节点的规则。
     */
    @Test
    void rewritesIcicleTemplateReferencesAndMovesFiles() throws IOException {
        writeText(MODELS + "icicle.json", "{\"parent\":\"block/cube_all\"}");
        writeText(MODELS + "icicle_base.json", "{\"parent\":\"block/cube_all\"}");
        writeText(MODELS + "icicle_down_base.json", "{\"parent\":\"minecraft:block/icicle\"}");
        writeText(MODELS + "icicle_down_frustum_base.json", "{\"parent\":\"block/icicle_base\"}");

        List<String> warnings = apply(100, 2);

        assertThat(exists(MODELS + "icicle.json")).isFalse();
        assertThat(exists(MODELS + "icicle_base.json")).isFalse();
        assertThat(exists(MODELS + "template_icicle.json")).isTrue();
        assertThat(exists(MODELS + "template_icicle_base.json")).isTrue();
        assertThat(read(MODELS + "icicle_down_base.json")).contains("minecraft:block/template_icicle");
        assertThat(read(MODELS + "icicle_down_frustum_base.json")).contains("block/template_icicle_base");
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsLongerIcicleIds() throws IOException {
        writeText(MODELS + "icicle_down_base.json", "{\"parent\":\"block/icicle_down_base_base\"}");
        writeText(MODELS + "custom.json", "{\"parent\":\"block/icicle_tip\"}");

        List<String> warnings = apply(100, 2);

        assertThat(read(MODELS + "icicle_down_base.json")).contains("block/icicle_down_base_base");
        assertThat(read(MODELS + "custom.json")).contains("block/icicle_tip");
        assertThat(warnings).isEmpty();
    }

    @Test
    void deletesLegacyTemplateWhenTargetExists() throws IOException {
        writeText(MODELS + "icicle.json", "{\"parent\":\"block/cube_all\"}");
        writeText(MODELS + "template_icicle.json", "{\"parent\":\"block/cube_column\"}");

        List<String> warnings = apply(100, 2);

        assertThat(exists(MODELS + "icicle.json")).isFalse();
        assertThat(read(MODELS + "template_icicle.json")).contains("cube_column");
        assertThat(warnings).anyMatch(w -> w.contains("100.2") && w.contains("template_icicle.json"));
    }

    @Test
    void leavesBlockstateOrientationAlone() throws IOException {
        String blockstate = "{\"variants\":{\"attached=true,vertical_direction=up\":{\"model\":\"minecraft:block/icicle_down_base\",\"z\":180}}}";
        writeText("assets/minecraft/blockstates/icicle.json", blockstate);

        List<String> warnings = apply(100, 2);

        assertThat(read("assets/minecraft/blockstates/icicle.json")).isEqualTo(blockstate);
        assertThat(warnings).isEmpty();
    }

    @Test
    void rewritesTextShaderConditions() throws IOException {
        writeText(SHADERS + "text.vsh", "#version 330\n#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\nuniform sampler2D Sampler2;\n#endif\n");
        writeText(SHADERS + "text.fsh", "#version 330\n    #if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)\n    color = apply_fog(color);\n    #endif\n");

        List<String> warnings = apply(100, 2);

        assertThat(read(SHADERS + "text.vsh")).contains("#ifdef AFFECTED_BY_FOG_AND_LIGHT")
                .doesNotContain("IS_GUI").doesNotContain("IS_SEE_THROUGH");
        assertThat(read(SHADERS + "text.fsh")).contains("    #ifdef AFFECTED_BY_FOG_AND_LIGHT")
                .doesNotContain("IS_SEE_THROUGH");
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsSingleMacroConditionsWithWarning() throws IOException {
        String shader = "#version 330\n#ifdef IS_GUI\nuniform sampler2D Sampler2;\n#endif\n";
        writeText(SHADERS + "text.vsh", shader);

        List<String> warnings = apply(100, 2);

        assertThat(read(SHADERS + "text.vsh")).isEqualTo(shader);
        assertThat(warnings).anyMatch(w -> w.contains("100.2") && w.contains("IS_GUI"));
    }

    @Test
    void addsOitAlphaOnlyGuardToParticleStage() throws IOException {
        writeText(SHADERS + "particle.vsh",
                "#version 330\nlayout(location = 3) in ivec2 UV2;\nuniform sampler2D Sampler2;\n"
                        + "void main() {\n    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n}\n");

        List<String> warnings = apply(100, 2);

        String migrated = read(SHADERS + "particle.vsh");
        assertThat(migrated).contains("#ifndef OIT_ALPHA_ONLY\nuniform sampler2D Sampler2;\n#endif");
        assertThat(migrated).contains("#ifndef OIT_ALPHA_ONLY\n    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n#else\n    vertexColor = Color;\n#endif");
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsAlreadyGuardedParticleStage() throws IOException {
        String shader = "#version 330\n#ifndef OIT_ALPHA_ONLY\nuniform sampler2D Sampler2;\n#endif\n";
        writeText(SHADERS + "particle.vsh", shader);

        List<String> warnings = apply(100, 2);

        assertThat(read(SHADERS + "particle.vsh")).isEqualTo(shader);
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesOtherNamespacesAlone() throws IOException {
        String text = "#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n";
        writeText("assets/mypack/shaders/core/text.vsh", text);
        writeText("assets/mypack/models/block/icicle.json", "{\"parent\":\"minecraft:block/icicle\"}");

        List<String> warnings = apply(100, 2);

        assertThat(read("assets/mypack/shaders/core/text.vsh")).isEqualTo(text);
        assertThat(read("assets/mypack/models/block/icicle.json")).contains("minecraft:block/icicle");
        assertThat(exists("assets/mypack/models/block/template_icicle.json")).isFalse();
        assertThat(warnings).isEmpty();
    }

    @Test
    void onlyAppliesAtThe1002Node() throws IOException {
        writeText(MODELS + "icicle.json", "{}");
        writeText(SHADERS + "text.vsh", "#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n");

        List<String> warnings = apply(100, 1);

        assertThat(exists(MODELS + "icicle.json")).isTrue();
        assertThat(read(SHADERS + "text.vsh")).contains("IS_GUI");
        assertThat(warnings).isEmpty();
    }

    @Test
    void isIdempotent() throws IOException {
        writeText(MODELS + "icicle.json", "{}");
        writeText(MODELS + "icicle_down_base.json", "{\"parent\":\"minecraft:block/icicle\"}");
        writeText(SHADERS + "text.vsh", "#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n");
        writeText(SHADERS + "particle.vsh",
                "uniform sampler2D Sampler2;\nvoid main() {\n    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n}\n");

        apply(100, 2);
        String text = read(SHADERS + "text.vsh");
        String particle = read(SHADERS + "particle.vsh");
        List<String> warnings = apply(100, 2);

        assertThat(read(SHADERS + "text.vsh")).isEqualTo(text);
        assertThat(read(SHADERS + "particle.vsh")).isEqualTo(particle);
        assertThat(warnings).isEmpty();
    }

    private List<String> apply(int major, int minor) throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        ModernPackUpgrades.apply(PackFormat.of(major, minor), workspace);
        return workspace.warnings();
    }

    private boolean exists(String relative) {
        return Files.exists(temp.resolve(relative));
    }

    private String read(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }
}
