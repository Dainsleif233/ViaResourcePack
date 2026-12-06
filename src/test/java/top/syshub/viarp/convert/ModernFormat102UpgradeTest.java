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

class ModernFormat102UpgradeTest {

    private static final String MODELS = "assets/minecraft/models/block/";
    private static final String TEXTURES = "assets/minecraft/textures/block/";
    private static final String BLOCKSTATES = "assets/minecraft/blockstates/";
    private static final String TEXT_SHADER = "assets/minecraft/shaders/core/text.fsh";

    private static final String OLD_TEXT_SHADER = "#version 330\n"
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

    @TempDir
    Path temp;

    @Test
    void renamesIcicleModelsTexturesAndReferences() throws IOException {
        writeText(MODELS + "icicle_down_frustum_base.json",
                "{\"parent\":\"minecraft:block/template_icicle_base\",\"textures\":{\"cross\":\"minecraft:block/icicle_down_frustum\",\"side\":\"minecraft:block/icicle_side\"}}");
        writeText(TEXTURES + "icicle_down_frustum.png", "png");
        writeText(TEXTURES + "icicle_down_frustum.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writeText(BLOCKSTATES + "icicle.json",
                "{\"variants\":{\"a\":[{\"model\":\"minecraft:block/icicle_down_frustum\"}],\"b\":[{\"model\":\"minecraft:block/icicle_down_frustum_base\"}]}}");

        List<String> warnings = apply(102);

        assertThat(readText(MODELS + "icicle_base_frustum.json"))
                .contains("minecraft:block/icicle_frustum")
                .contains("minecraft:block/icicle_side");
        assertThat(exists(MODELS + "icicle_down_frustum_base.json")).isFalse();
        assertThat(exists(TEXTURES + "icicle_frustum.png")).isTrue();
        assertThat(exists(TEXTURES + "icicle_frustum.png.mcmeta")).isTrue();
        assertThat(exists(TEXTURES + "icicle_down_frustum.png")).isFalse();
        assertThat(readText(BLOCKSTATES + "icicle.json"))
                .contains("minecraft:block/icicle_frustum")
                .contains("minecraft:block/icicle_base_frustum")
                .doesNotContain("icicle_down");
        assertThat(warnings).noneMatch(w -> w.contains("icicle"));
    }

    @Test
    void keepsAdaptedDestinationAndDropsLegacy() throws IOException {
        writeText(MODELS + "icicle_down_base.json", "{\"parent\":\"minecraft:block/template_icicle\"}");
        String adapted = "{\"parent\":\"minecraft:block/template_icicle\",\"display\":{}}";
        writeText(MODELS + "icicle_base.json", adapted);

        List<String> warnings = apply(102);

        assertThat(exists(MODELS + "icicle_down_base.json")).isFalse();
        assertThat(readText(MODELS + "icicle_base.json")).isEqualTo(adapted);
        assertThat(warnings).anyMatch(w -> w.startsWith("102.0: removed legacy")
                && w.contains("models/block/icicle_base.json"));
    }

    @Test
    void renamesBaseVariantsWithoutPrefixCollision() throws IOException {
        writeText(MODELS + "icicle_down_base.json",
                "{\"parent\":\"minecraft:block/template_icicle\",\"textures\":{\"cross\":\"minecraft:block/icicle_down_base\"}}");
        writeText(MODELS + "icicle_down_base_base.json",
                "{\"parent\":\"minecraft:block/template_icicle_base\",\"textures\":{\"cross\":\"minecraft:block/icicle_down_base_base\"}}");

        apply(102);

        assertThat(readText(MODELS + "icicle_base.json"))
                .contains("\"cross\": \"minecraft:block/icicle_base\"")
                .doesNotContain("icicle_base_base");
        assertThat(readText(MODELS + "icicle_base_base.json"))
                .contains("\"cross\": \"minecraft:block/icicle_base_base\"");
    }

    @Test
    void rewritesOitAccumulationOrderInTextFragment() throws IOException {
        writeText(TEXT_SHADER, OLD_TEXT_SHADER);

        List<String> warnings = apply(102);

        String migrated = readText(TEXT_SHADER);
        assertThat(count(migrated, "sampleColorForAccumulation")).isEqualTo(1);
        assertThat(migrated.indexOf("apply_fog")).isLessThan(migrated.indexOf("sampleColorForAccumulation"));
        assertThat(migrated).contains("    #ifdef AFFECTED_BY_FOG_AND_LIGHT\n    color = apply_fog");
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsCustomTextShaderUnchanged() throws IOException {
        String custom = "#version 330\nvec4 calculateFinalColor(vec4 color) {\n"
                + "    color = sampleColorForAccumulation(color);\n    return color;\n}\n";
        writeText(TEXT_SHADER, custom);

        List<String> warnings = apply(102);

        assertThat(readText(TEXT_SHADER)).isEqualTo(custom);
        assertThat(warnings).isEmpty();
    }

    @Test
    void onlyAppliesAtThe102Node() throws IOException {
        writeText(MODELS + "icicle_down_base.json", "{\"parent\":\"minecraft:block/template_icicle\"}");
        writeText(TEXT_SHADER, OLD_TEXT_SHADER);

        apply(101);

        assertThat(exists(MODELS + "icicle_down_base.json")).isTrue();
        assertThat(count(readText(TEXT_SHADER), "sampleColorForAccumulation")).isEqualTo(2);
    }

    @Test
    void leavesPackWithoutIciclesUnchanged() throws IOException {
        writeText("assets/minecraft/lang/en_us.json", "{}");

        List<String> warnings = apply(102);

        assertThat(warnings).isEmpty();
    }

    private List<String> apply(int major) throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        ModernPackUpgrades.apply(PackFormat.of(major, 0), workspace);
        return workspace.warnings();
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

    private boolean exists(String relative) {
        return Files.exists(temp.resolve(relative));
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }
}
