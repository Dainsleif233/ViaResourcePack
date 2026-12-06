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

/**
 * 98.0 的 OIT 契约由小波系数累积改为深度分箱：旧覆写引用已移除的宏或采样器时无法等价改名，
 * 只能删除让原版接管；重复声明深度箱数量的覆写删掉声明即可。
 * 97.1 是当前客户端目标上限，这里直接进入 98.0 节点验证规则。
 */
class ModernFormat98UpgradeTest {

    private static final String INCLUDE = "assets/minecraft/shaders/include/";

    @TempDir
    Path temp;

    @Test
    void removesDuplicateDepthBinDeclaration() throws IOException {
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, join(
                "#include <minecraft:projection.glsl>",
                "",
                "const float OIT_FULLY_OPAQUE_ALPHA = 0.99;",
                "// The number of depth bins is the same number as the number of coefficients.",
                "const int OIT_NUMBER_OF_DEPTH_BINS = OIT_COEFF_COUNT;",
                "",
                "float toAbsorbance(float transmittance) {",
                "    return clamp(-log(max(transmittance, 0.0001)), 0, 4.0);",
                "}"));

        List<String> warnings = upgrade();

        assertThat(readText(file))
                .doesNotContain("OIT_NUMBER_OF_DEPTH_BINS =")
                .contains("const float OIT_FULLY_OPAQUE_ALPHA = 0.99;")
                .contains("// The number of depth bins is the same number as the number of coefficients.")
                .contains("float toAbsorbance(float transmittance) {");
        assertThat(warnings).isEmpty();
    }

    @Test
    void removesDefineWithEquivalentValue() throws IOException {
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, join(
                "#define OIT_NUMBER_OF_DEPTH_BINS 8",
                "float toAbsorbance(float transmittance) {",
                "    return clamp(-log(max(transmittance, 0.0001)), 0, 4.0);",
                "}"));

        List<String> warnings = upgrade();

        assertThat(readText(file))
                .doesNotContain("OIT_NUMBER_OF_DEPTH_BINS")
                .contains("float toAbsorbance(float transmittance) {");
        assertThat(warnings).isEmpty();
    }

    @Test
    void warnsAboutACustomDepthBinCount() throws IOException {
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, join(
                "const int OIT_NUMBER_OF_DEPTH_BINS = 4;",
                "float toAbsorbance(float transmittance) {",
                "    return clamp(-log(max(transmittance, 0.0001)), 0, 4.0);",
                "}"));

        List<String> warnings = upgrade();

        assertThat(readText(file))
                .doesNotContain("OIT_NUMBER_OF_DEPTH_BINS =")
                .contains("float toAbsorbance(float transmittance) {");
        assertThat(warnings).anyMatch(w -> w.contains("Format 98 [" + file + "]") && w.contains("8"));
    }

    @Test
    void removesOldTransmittanceInclude() throws IOException {
        String file = INCLUDE + "oit_add_transmittance.glsl";
        writeText(file, join(
                "layout(location = 0) out vec4 coeff[OIT_COEFF_ATTACHMENT_COUNT];",
                "",
                "void addTransmittance(float transmittance) {",
                "    float coefficients[OIT_COEFF_COUNT];",
                "}"));

        List<String> warnings = upgrade();

        assertThat(temp.resolve(file)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 98 [" + file + "]"));
    }

    @Test
    void removesOldSampleInclude() throws IOException {
        String file = INCLUDE + "oit_sample.glsl";
        writeText(file, join(
                "uniform sampler2D Coeff0;",
                "#if OIT_COEFF_COUNT > 4",
                "uniform sampler2D Coeff1;",
                "#endif"));

        List<String> warnings = upgrade();

        assertThat(temp.resolve(file)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 98 [" + file + "]"));
    }

    @Test
    void keepsAlreadyMigratedIncludes() throws IOException {
        String file = INCLUDE + "oit_sample.glsl";
        String text = join(
                "uniform sampler2D Bins0;",
                "#if OIT_TRANSMITTANCE_TARGET_COUNT > 1",
                "uniform sampler2D Bins1;",
                "#endif");
        writeText(file, text);

        List<String> warnings = upgrade();

        assertThat(readText(file)).isEqualTo(text);
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsDepthSampleThatOnlyUsesTheDepthBinCount() throws IOException {
        String file = INCLUDE + "oit_depth_sample.glsl";
        String text = join(
                "float binCenter(int index) {",
                "    return (float(index) + 0.5) / float(OIT_NUMBER_OF_DEPTH_BINS);",
                "}");
        writeText(file, text);

        List<String> warnings = upgrade();

        assertThat(readText(file)).isEqualTo(text);
        assertThat(warnings).isEmpty();
    }

    @Test
    void removesOverrideThatOnlyDeclaredTheDepthBinCount() throws IOException {
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, join(
                "// keep the vanilla helpers",
                "const int OIT_NUMBER_OF_DEPTH_BINS = OIT_COEFF_COUNT;"));

        List<String> warnings = upgrade();

        assertThat(temp.resolve(file)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 98 [" + file + "]"));
    }

    @Test
    void ignoresCommentMentions() throws IOException {
        String file = INCLUDE + "oit.glsl";
        String text = join(
                "// 97.1 used OIT_COEFF_COUNT coefficients and the Coeff0 sampler.",
                "float sampleTransmittance() {",
                "    return 1.0;",
                "}");
        writeText(file, text);

        List<String> warnings = upgrade();

        assertThat(readText(file)).isEqualTo(text);
        assertThat(warnings).isEmpty();
    }

    @Test
    void ignoresShadersOutsideTheMinecraftNamespace() throws IOException {
        String file = "assets/mypack/shaders/include/oit_sample.glsl";
        String text = join(
                "uniform sampler2D Coeff0;",
                "#if OIT_COEFF_COUNT > 4",
                "uniform sampler2D Coeff1;",
                "#endif");
        writeText(file, text);

        List<String> warnings = upgrade();

        assertThat(readText(file)).isEqualTo(text);
        assertThat(warnings).isEmpty();
    }

    @Test
    void preservesCrlfWhenRemovingTheDeclaration() throws IOException {
        String file = INCLUDE + "oit_common.glsl";
        writeText(file, "#include <minecraft:projection.glsl>\r\n"
                + "const int OIT_NUMBER_OF_DEPTH_BINS = OIT_COEFF_COUNT;\r\n"
                + "float toAbsorbance(float t) {\r\n    return t;\r\n}\r\n");

        List<String> warnings = upgrade();

        assertThat(readText(file)).isEqualTo("#include <minecraft:projection.glsl>\r\n"
                + "float toAbsorbance(float t) {\r\n    return t;\r\n}\r\n");
        assertThat(warnings).isEmpty();
    }

    private static String join(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private List<String> upgrade() throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        ModernPackUpgrades.apply(PackFormat.of(98, 0), workspace);
        return workspace.warnings();
    }
}
