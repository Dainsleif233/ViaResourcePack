package top.syshub.viarp.convert.modern;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.pack.PackFormat;

/**
 * 99.0 把全屏四边形阶段改名为 screentriangle，并给 OIT include 增加显式深度参数。
 * 旧包引用已删除的阶段、按 1 参签名覆写 OIT include 时，都在这里验证等价迁移。
 */
class ModernFormat99UpgradeTest {

    private static final String MINECRAFT = "assets/minecraft/";
    private static final String SHADERS = MINECRAFT + "shaders/";
    private static final String SCREENQUAD_VSH = SHADERS + "core/screenquad.vsh";
    private static final String OIT_ADD = SHADERS + "include/oit_add_transmittance.glsl";
    private static final String OIT_SAMPLE = SHADERS + "include/oit_sample.glsl";
    private static final String BLUR = MINECRAFT + "post_effect/blur.json";

    private static final String BLUR_JSON = "{\n"
            + "  \"passes\": [\n"
            + "    {\n"
            + "      \"vertex_shader\": \"minecraft:core/screenquad\",\n"
            + "      \"fragment_shader\": \"minecraft:post/blur\"\n"
            + "    }\n"
            + "  ]\n"
            + "}\n";

    private static final String OIT_ADD_98 = "#ifndef MINECRAFT_OIT_ADD_TRANSMITTANCE_GLSL\n"
            + "#define MINECRAFT_OIT_ADD_TRANSMITTANCE_GLSL\n"
            + "\n"
            + "void addTransmittance(float transmittance) {\n"
            + "    float depthBinIndexF = normalizeDepth(gl_FragCoord.z) * 10.0;\n"
            + "    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
            + "    gl_FragDepth = gl_FragCoord.z;\n"
            + "    #endif\n"
            + "}\n"
            + "\n"
            + "#endif\n";

    private static final String OIT_SAMPLE_98 = "#ifdef OIT_ACCUMULATE\n"
            + "vec4 sampleColorForAccumulation(vec4 color) {\n"
            + "    float transmittance = 1.0 - color.a;\n"
            + "    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE\n"
            + "    gl_FragDepth = gl_FragCoord.z;\n"
            + "    #endif\n"
            + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), transmittance);\n"
            + "    return vec4(color.rgb * color.a, color.a) * sampledTransmittance;\n"
            + "}\n"
            + "#endif\n";

    @TempDir
    Path temp;

    @Test
    void rewritesScreenquadReferencesWhenTheOverrideIsMissing() throws IOException {
        writeText(BLUR, BLUR_JSON);

        upgrade();

        assertThat(readText(BLUR))
                .contains("\"vertex_shader\": \"minecraft:core/screentriangle\"")
                .doesNotContain("core/screenquad");
    }

    @Test
    void keepsScreenquadReferencesWhenThePackProvidesTheStage() throws IOException {
        writeText(SCREENQUAD_VSH, "#version 330\n");
        writeText(BLUR, BLUR_JSON);

        upgrade();

        assertThat(readText(BLUR)).contains("minecraft:core/screenquad");
        assertThat(Files.exists(temp.resolve(SCREENQUAD_VSH))).isTrue();
    }

    @Test
    void removesTheScreenquadOverrideWhenNothingReferencesIt() throws IOException {
        writeText(SCREENQUAD_VSH, "#version 330\n");

        upgrade();

        assertThat(Files.exists(temp.resolve(SCREENQUAD_VSH))).isFalse();
    }

    @Test
    void addsTheDepthArgumentToTransmittanceCalls() throws IOException {
        String shader = SHADERS + "core/custom.fsh";
        writeText(shader, "#version 330\nvoid main() {\n    addTransmittance(1.0 - alpha);\n}\n");

        upgrade();

        assertThat(readText(shader)).contains("addTransmittance(1.0 - alpha, gl_FragCoord.z);");
    }

    @Test
    void keepsAuthorDefinedTransmittanceOverloads() throws IOException {
        String shader = SHADERS + "core/custom.fsh";
        String text = "void addTransmittance(float value) {\n}\n"
                + "void main() {\n    addTransmittance(0.5);\n}\n";
        writeText(shader, text);

        upgrade();

        assertThat(readText(shader)).isEqualTo(text);
    }

    @Test
    void migratesTheTransmittanceInclude() throws IOException {
        writeText(OIT_ADD, OIT_ADD_98);

        upgrade();

        assertThat(readText(OIT_ADD))
                .contains("void addTransmittance(float transmittance, float deviceDepth) {")
                .contains("normalizeDepth(deviceDepth)")
                .contains("gl_FragDepth = deviceDepth;")
                .doesNotContain("gl_FragCoord.z");
    }

    @Test
    void migratesTheSampleIncludeAndKeepsTheOverloadInsideTheGuard() throws IOException {
        writeText(OIT_SAMPLE, OIT_SAMPLE_98);

        upgrade();

        String migrated = readText(OIT_SAMPLE);
        assertThat(migrated)
                .contains("vec4 sampleColorForAccumulation(vec4 color, float deviceDepth) {")
                .contains("gl_FragDepth = deviceDepth;")
                .contains("normalizeDepth(deviceDepth)")
                .contains("vec4 sampleColorForAccumulation(vec4 color) {\n"
                        + "    return sampleColorForAccumulation(color, gl_FragCoord.z);\n}");
        assertThat(migrated.indexOf("sampleColorForAccumulation(vec4 color) {\n    return"))
                .isLessThan(migrated.lastIndexOf("#endif"));
    }

    @Test
    void rewritesCallsInOtherNamespaces() throws IOException {
        String shader = "assets/mypack/shaders/core/custom.fsh";
        writeText(shader, "void main() {\n    addTransmittance(0.5);\n}\n");

        upgrade();

        assertThat(readText(shader)).contains("addTransmittance(0.5, gl_FragCoord.z);");
    }

    @Test
    void keepsAlreadyAdaptedIncludes() throws IOException {
        String text = "#ifdef OIT_ACCUMULATE\n"
                + "vec4 sampleColorForAccumulation(vec4 color, float deviceDepth) {\n"
                + "    return sampleColorForAccumulation(color, gl_FragCoord.z);\n"
                + "}\n"
                + "#endif\n";
        writeText(OIT_SAMPLE, text);

        upgrade();

        assertThat(readText(OIT_SAMPLE)).isEqualTo(text);
    }

    @Test
    void isIdempotent() throws IOException {
        writeText(BLUR, BLUR_JSON);
        writeText(OIT_ADD, OIT_ADD_98);
        writeText(OIT_SAMPLE, OIT_SAMPLE_98);
        upgrade();

        String blur = readText(BLUR);
        String add = readText(OIT_ADD);
        String sample = readText(OIT_SAMPLE);
        upgrade();

        assertThat(readText(BLUR)).isEqualTo(blur);
        assertThat(readText(OIT_ADD)).isEqualTo(add);
        assertThat(readText(OIT_SAMPLE)).isEqualTo(sample);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void upgrade() throws IOException {
        ModernPackUpgrades.apply(PackFormat.of(99, 0), new UpgradeWorkspace(temp));
    }
}
