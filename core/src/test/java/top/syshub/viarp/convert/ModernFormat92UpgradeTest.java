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

class ModernFormat92UpgradeTest {

    @TempDir
    Path temp;

    private static final String ITEM_VSH = "assets/minecraft/shaders/core/item.vsh";

    private static final String LEGACY_OIT =
            "void handleOpaquePartDiscards(float alpha) {\n"
            + "    #ifdef OIT\n"
            + "    if (alpha > OIT_OPAQUE_PARTS_THRESHOLD) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    #elif defined(OIT_OPAQUE_PARTS_THRESHOLD)\n"
            + "    if (alpha <= OIT_OPAQUE_PARTS_THRESHOLD) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    #endif\n"
            + "}\n"
            + "\n"
            + "void executeAlphaOnlyPhase(float deviceDepth, float alpha) {\n"
            + "    calculateDepthBounds(deviceDepth);\n"
            + "}\n";

    private static final String LEGACY_BOUNDS =
            "out vec4 fragColor;\n"
            + "\n"
            + "void calculateDepthBounds(float deviceDepth) {\n"
            + "    float depth = deviceToLinearDepth(deviceDepth);\n"
            + "    fragColor = vec4(-depth, depth, deviceDepth, 0.0);\n"
            + "}\n";

    private static final String LEGACY_DEPTH_SAMPLE =
            "uniform sampler2D DepthBoundsSampler;\n"
            + "\n"
            + "float normalizeDepth(float depth, float transmittance) {\n"
            + "    float linearDepth = deviceToLinearDepth(depth);\n"
            + "    vec2 depthBoundsSample = texelFetch(DepthBoundsSampler, ivec2(gl_FragCoord.xy), 0).xy;\n"
            + "    vec2 depthBounds = vec2(-depthBoundsSample.x, depthBoundsSample.y);\n"
            + "\n"
            + "    float range = max(depthBounds.y - depthBounds.x, 0.0001);\n"
            + "    float distance = linearDepth - depthBounds.x;\n"
            + "    return max(clamp(distance / range, 0.0, 1.0) * (1.0 - 1.0 / COEFF_COUNT), 0.0);\n"
            + "}\n";

    private static final String LEGACY_SAMPLE =
            "void main() {\n"
            + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), "
            + "normalizeDepth(gl_FragCoord.z, transmittance), absorbance);\n"
            + "}\n";

    private static final String LEGACY_ADD_TRANSMITTANCE =
            "void addTransmittance(float alpha) {\n"
            + "    float transmittance = 1.0 - alpha;\n"
            + "    float depth = normalizeDepth(gl_FragCoord.z, transmittance);\n"
            + "}\n";

    private static final String LEGACY_COMMON =
            "#moj_import <minecraft:projection.glsl>\n"
            + "\n"
            + "float deviceToLinearDepth(float deviceDepth) {\n"
            + "    return deviceDepth;\n"
            + "}\n"
            + "\n"
            + "float toAbsorbance(float transmittance) {\n"
            + "    return max(-log(max(transmittance, 0.00001)), -0.1);\n"
            + "}\n";

    private static final String LEGACY_COMPOSITE =
            "void main() {\n"
            + "    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);\n"
            + "    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);\n"
            + "    float sampledTransmittance = sampleTransmittance(pixelCoords, 100000.0f, 0);\n"
            + "    float coverage = 1.0 - sampledTransmittance;\n"
            + "    fragColor = vec4(accumulatedColor.rgb, coverage);\n"
            + "    gl_FragDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n"
            + "}\n";

    @Test
    void migratesTheWholeLegacyOitChain() throws IOException {
        writeModernMcmeta(91);
        writeText("assets/minecraft/shaders/include/oit.glsl", LEGACY_OIT);
        writeText("assets/minecraft/shaders/include/oit_depth_bounds.glsl", LEGACY_BOUNDS);
        writeText("assets/minecraft/shaders/include/oit_depth_sample.glsl", LEGACY_DEPTH_SAMPLE);
        writeText("assets/minecraft/shaders/include/oit_sample.glsl", LEGACY_SAMPLE);
        writeText("assets/minecraft/shaders/include/oit_add_transmittance.glsl", LEGACY_ADD_TRANSMITTANCE);
        writeText("assets/minecraft/shaders/include/oit_common.glsl", LEGACY_COMMON);
        writeText("assets/minecraft/shaders/core/oit_composite.fsh", LEGACY_COMPOSITE);
        writeText("assets/minecraft/shaders/core/entity.fsh",
                "void main() {\n"
                        + "    color *= faceVertexColor * ColorModulator;\n"
                        + "\n"
                        + "    handleOpaquePartDiscards(color.a);\n"
                        + "\n"
                        + "    #ifdef GLINT\n"
                        + "    color.a = max(color.a, GlintAlpha);\n"
                        + "    #endif\n"
                        + "}\n");
        writeText("assets/minecraft/shaders/core/item.fsh",
                "void main() {\n"
                        + "    color *= vertexColor * ColorModulator;\n"
                        + "\n"
                        + "    handleOpaquePartDiscards(color.a);\n"
                        + "\n"
                        + "    gl_FragColor = color;\n"
                        + "}\n");

        List<String> warnings = upgrade(92);

        String oit = readText("assets/minecraft/shaders/include/oit.glsl");
        assertThat(oit).doesNotContain("handleOpaquePartDiscards")
                .contains("calculateDepthBounds(deviceDepth, alpha);");
        assertThat(readText("assets/minecraft/shaders/include/oit_depth_bounds.glsl"))
                .contains("void calculateDepthBounds(float fragmentDeviceDepth, float alpha)")
                .contains("alpha > OIT_FULLY_OPAQUE_ALPHA ? fragmentDeviceDepth : 0.0")
                .contains("fragColor = vec4(-fragmentLinearDepth, fragmentLinearDepth, "
                        + "fragmentDeviceDepth, opaqueFragmentDeviceDepth);");
        String depthSample = readText("assets/minecraft/shaders/include/oit_depth_sample.glsl");
        assertThat(depthSample)
                .contains("const float OIT_HIGH_PRECISION_DEPTH_THRESHOLD = 10.0;")
                .contains("const int OIT_LOW_PRECISION_COEFF_COUNT = 2;")
                .contains("float normalizeDepth(float fragmentDeviceDepth)")
                .doesNotContain("float normalizeDepth(float depth, float transmittance)");
        assertThat(readText("assets/minecraft/shaders/include/oit_sample.glsl"))
                .contains("normalizeDepth(gl_FragCoord.z)")
                .doesNotContain("normalizeDepth(gl_FragCoord.z, transmittance)");
        assertThat(readText("assets/minecraft/shaders/include/oit_add_transmittance.glsl"))
                .contains("normalizeDepth(gl_FragCoord.z)")
                .doesNotContain("normalizeDepth(gl_FragCoord.z, transmittance)");
        assertThat(readText("assets/minecraft/shaders/include/oit_common.glsl"))
                .contains("const float OIT_FULLY_OPAQUE_ALPHA = 0.99;")
                .contains("const float OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE = 0.02;")
                .contains("return clamp(-log(transmittance), 0, 4.0);");
        assertThat(readText("assets/minecraft/shaders/core/entity.fsh"))
                .doesNotContain("handleOpaquePartDiscards");
        assertThat(readText("assets/minecraft/shaders/core/item.fsh"))
                .doesNotContain("handleOpaquePartDiscards");
        String composite = readText("assets/minecraft/shaders/core/oit_composite.fsh");
        assertThat(composite)
                .contains("float coverage = 1.0 - (sampledTransmittance < "
                        + "OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE ? 0.0 : sampledTransmittance);")
                .contains("float closestBoundDeviceDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n"
                        + "    gl_FragDepth = closestBoundDeviceDepth;");
        assertThat(warnings).noneMatch(warning -> warning.contains("Format 92"));
    }

    @Test
    void deletesAnOitIncludeThatCannotBeMigrated() throws IOException {
        writeModernMcmeta(91);
        writeText("assets/minecraft/shaders/include/oit_depth_sample.glsl",
                "uniform sampler2D DepthBoundsSampler;\n"
                        + "\n"
                        + "float normalizeDepth(float depth, float transmittance) {\n"
                        + "    return depth * transmittance;\n"
                        + "}\n");

        List<String> warnings = upgrade(92);

        assertThat(temp.resolve("assets/minecraft/shaders/include/oit_depth_sample.glsl")).doesNotExist();
        assertThat(warnings).anyMatch(warning -> warning.contains("oit_depth_sample.glsl")
                && warning.contains("removed"));
    }

    @Test
    void deletesCoreFragmentThatStillCallsTheRemovedFunction() throws IOException {
        writeModernMcmeta(91);
        writeText("assets/minecraft/shaders/core/entity.fsh",
                "void main() {\n"
                        + "    handleOpaquePartDiscards(alpha);\n"
                        + "}\n");

        List<String> warnings = upgrade(92);

        assertThat(temp.resolve("assets/minecraft/shaders/core/entity.fsh")).doesNotExist();
        assertThat(warnings).anyMatch(warning -> warning.contains("entity.fsh")
                && warning.contains("handleOpaquePartDiscards"));
    }

    @Test
    void keepsCustomAbsorbanceWithAWarning() throws IOException {
        writeModernMcmeta(91);
        writeText("assets/minecraft/shaders/include/oit_common.glsl",
                "#moj_import <minecraft:projection.glsl>\n"
                        + "\n"
                        + "float toAbsorbance(float transmittance) {\n"
                        + "    return pow(1.0 - transmittance, 2.0);\n"
                        + "}\n");

        List<String> warnings = upgrade(92);

        assertThat(readText("assets/minecraft/shaders/include/oit_common.glsl"))
                .contains("return pow(1.0 - transmittance, 2.0);")
                .contains("const float OIT_FULLY_OPAQUE_ALPHA = 0.99;");
        assertThat(warnings).anyMatch(warning -> warning.contains("toAbsorbance"));
    }

    @Test
    void deletesLeftoverOldArityCallsAnywhereInTheOitTree() throws IOException {
        writeModernMcmeta(91);
        writeText("assets/minecraft/shaders/core/custom.fsh",
                "void main() {\n"
                        + "    float depth = normalizeDepth(gl_FragCoord.z, 0.5);\n"
                        + "}\n");
        writeText("assets/minecraft/shaders/core/commented.fsh",
                "void main() {\n"
                        + "    // normalizeDepth(gl_FragCoord.z, 0.5);\n"
                        + "    float depth = normalizeDepth(gl_FragCoord.z);\n"
                        + "}\n");

        List<String> warnings = upgrade(92);

        assertThat(temp.resolve("assets/minecraft/shaders/core/custom.fsh")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/shaders/core/commented.fsh")).exists();
        assertThat(warnings).anyMatch(warning -> warning.contains("custom.fsh"));
        assertThat(warnings).noneMatch(warning -> warning.contains("commented.fsh"));
    }

    @Test
    void leavesAdaptedOitShadersAlone() throws IOException {
        writeModernMcmeta(91);
        String bounds = "out vec4 fragColor;\n"
                + "\n"
                + "void calculateDepthBounds(float fragmentDeviceDepth, float alpha) {\n"
                + "    fragColor = vec4(0.0);\n"
                + "}\n";
        String composite = "void main() {\n"
                + "    float coverage = 1.0 - (sampledTransmittance < "
                + "OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE ? 0.0 : sampledTransmittance);\n"
                + "    float closestBoundDeviceDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n"
                + "    gl_FragDepth = closestBoundDeviceDepth;\n"
                + "}\n";
        writeText("assets/minecraft/shaders/include/oit_depth_bounds.glsl", bounds);
        writeText("assets/minecraft/shaders/core/oit_composite.fsh", composite);

        List<String> warnings = upgrade(92);

        assertThat(readText("assets/minecraft/shaders/include/oit_depth_bounds.glsl")).isEqualTo(bounds);
        assertThat(readText("assets/minecraft/shaders/core/oit_composite.fsh")).isEqualTo(composite);
        assertThat(warnings).noneMatch(warning -> warning.contains("Format 92"));
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeModernMcmeta(91);
        writeText("assets/mypack/shaders/include/oit.glsl", LEGACY_OIT);
        writeText("assets/mypack/shaders/core/oit_composite.fsh", LEGACY_COMPOSITE);

        List<String> warnings = upgrade(92);

        assertThat(readText("assets/mypack/shaders/include/oit.glsl")).isEqualTo(LEGACY_OIT);
        assertThat(readText("assets/mypack/shaders/core/oit_composite.fsh")).isEqualTo(LEGACY_COMPOSITE);
        assertThat(warnings).noneMatch(warning -> warning.contains("Format 92"));
    }

    @Test
    void leavesPackUntouchedWithoutShaderOverrides() throws IOException {
        writeModernMcmeta(91);
        writeText("assets/minecraft/textures/block/stone.png", "png");

        List<String> warnings = upgrade(92);

        assertThat(warnings).noneMatch(warning -> warning.contains("Format 92"));
    }


    @Test
    void addsGlintOutputToLegacyItemVertex() throws IOException {
        writeModernMcmeta(91);
        writeText(ITEM_VSH, "#version 330\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "out vec2 texCoord0;\n"
                + "void main() {\n"
                + "    texCoord0 = UV0;\n"
                + "}\n");

        List<String> warnings = upgrade(92);

        String migrated = readText(ITEM_VSH);
        assertThat(migrated).contains("#ifdef GLINT")
                .contains("out vec2 texCoordGlint;")
                .contains("texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;");
        assertThat(warnings).noneMatch(warning -> warning.contains("item.vsh"));
    }

    @Test
    void guardsOitOnlyMembersInLegacyItemVertex() throws IOException {
        writeModernMcmeta(91);
        writeText(ITEM_VSH, "#version 330\n"
                + "#moj_import <minecraft:dynamictransforms.glsl>\n"
                + "uniform sampler2D Sampler2;\n"
                + "out vec4 lightMapColor;\n"
                + "out vec2 texCoord0;\n"
                + "void main() {\n"
                + "    lightMapColor = sample_lightmap(Sampler2, UV2);\n"
                + "    texCoord0 = UV0;\n"
                + "}\n");

        upgrade(92);

        String migrated = readText(ITEM_VSH);
        assertThat(migrated)
                .contains("#ifndef OIT_ALPHA_ONLY\nuniform sampler2D Sampler2;\n#endif")
                .contains("#ifndef OIT_ALPHA_ONLY\n    lightMapColor = sample_lightmap(Sampler2, UV2);\n#endif")
                .contains("#ifdef GLINT");
    }

    @Test
    void removesItemVertexThatCannotAdapt() throws IOException {
        writeModernMcmeta(91);
        writeText(ITEM_VSH, "#version 330\nout vec2 texCoord0;\n");

        List<String> warnings = upgrade(92);

        assertThat(temp.resolve(ITEM_VSH)).doesNotExist();
        assertThat(warnings).anyMatch(warning -> warning.contains("item.vsh"));
    }

    @Test
    void leavesAdaptedItemVertexAlone() throws IOException {
        writeModernMcmeta(91);
        String adapted = "#version 330\n#ifndef OIT_ALPHA_ONLY\nuniform sampler2D Sampler2;\n#endif\n"
                + "out vec2 texCoord0;\n#ifdef GLINT\nout vec2 texCoordGlint;\n#endif\nvoid main() {\n"
                + "    texCoord0 = UV0;\n}\n";
        writeText(ITEM_VSH, adapted);

        List<String> warnings = upgrade(92);

        assertThat(readText(ITEM_VSH)).isEqualTo(adapted);
        assertThat(warnings).noneMatch(warning -> warning.contains("item.vsh"));
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeModernMcmeta(int major) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major
                + ",\"min_format\":[" + major + ",0],\"max_format\":[" + major + ",0],\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetMajor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetMajor, 0), false);
    }
}
