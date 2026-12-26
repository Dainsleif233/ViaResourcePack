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

/**
 * 65.2 删掉 lightmap 的 int UseBrightLightmap 并在末尾追加 vec3 AmbientColor：
 * 旧覆写仍能编译但字段整体错位，必须按结构重写；认不出的结构只能告警保留。
 */
class ModernFormat65MinorUpgradeTest {

    private static final String LIGHTMAP = "assets/minecraft/shaders/core/lightmap.fsh";

    @TempDir
    Path temp;

    @Test
    void rewritesTheLightmapUniformContract() throws IOException {
        writeMcmeta();
        writeText(LIGHTMAP, shader(
                "#version 150",
                "",
                "layout(std140) uniform LightmapInfo {",
                "    float AmbientLightFactor;",
                "    float SkyFactor;",
                "    float BlockFactor;",
                "    int UseBrightLightmap;",
                "    float NightVisionFactor;",
                "    float DarknessScale;",
                "    float DarkenWorldFactor;",
                "    float BrightnessFactor;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "",
                "void main() {",
                "    float block_brightness = get_brightness(lightmapInfo.BlockFactor) * lightmapInfo.BlockFactor;",
                "    vec3 color = vec3(block_brightness);",
                "",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = mix(color, vec3(0.99, 1.12, 1.0), 0.25);",
                "        color = clamp(color, 0.0, 1.0);",
                "    } else {",
                "        color += lightmapInfo.SkyLightColor;",
                "        color = mix(color, vec3(0.75), 0.04);",
                "",
                "        vec3 darkened_color = color * vec3(0.7, 0.6, 0.6);",
                "        color = mix(color, darkened_color, lightmapInfo.DarkenWorldFactor);",
                "    }",
                "",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color - vec3(lightmapInfo.DarknessScale), 0.0, 1.0);",
                "    }",
                "",
                "    fragColor = vec4(color, 1.0);",
                "}"));

        List<String> warnings = upgrade();

        assertThat(readText(LIGHTMAP)).isEqualTo(shader(
                "#version 150",
                "",
                "layout(std140) uniform LightmapInfo {",
                "    float AmbientLightFactor;",
                "    float SkyFactor;",
                "    float BlockFactor;",
                "    float NightVisionFactor;",
                "    float DarknessScale;",
                "    float DarkenWorldFactor;",
                "    float BrightnessFactor;",
                "    vec3 SkyLightColor;",
                "    vec3 AmbientColor;",
                "} lightmapInfo;",
                "",
                "float get_brightness(float level) {",
                "    return level / (4.0 - 3.0 * level);",
                "}",
                "",
                "void main() {",
                "    float block_brightness = get_brightness(lightmapInfo.BlockFactor) * lightmapInfo.BlockFactor;",
                "    vec3 color = vec3(block_brightness);",
                "",
                "    color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);",
                "    color = clamp(color, 0.0, 1.0);",
                "",
                "    color += lightmapInfo.SkyLightColor;",
                "    color = mix(color, vec3(0.75), 0.04);",
                "",
                "    vec3 darkened_color = color * vec3(0.7, 0.6, 0.6);",
                "    color = mix(color, darkened_color, lightmapInfo.DarkenWorldFactor);",
                "",
                "    color = clamp(color - vec3(lightmapInfo.DarknessScale), 0.0, 1.0);",
                "",
                "    fragColor = vec4(color, 1.0);",
                "}"));
        assertThat(warnings).anyMatch(w -> w.contains("65.2:") && w.contains("rewrote the lightmap uniform contract"));
    }

    @Test
    void keepsAuthorEditsInTheNormalBranch() throws IOException {
        writeMcmeta();
        writeText(LIGHTMAP, shader(
                "uniform LightmapInfo {",
                "    float BlockFactor;",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "",
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = vec3(1.0);",
                "    } else {",
                "        color = mix(color, vec3(0.5), 0.04);",
                "    }",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color, 0.0, 1.0);",
                "    }",
                "}"));

        upgrade();

        String result = readText(LIGHTMAP);
        assertThat(result).contains("color = mix(color, vec3(0.5), 0.04);");
        assertThat(result).doesNotContain("vec3(1.0)");
        assertThat(result).contains("color = clamp(color, 0.0, 1.0);");
    }

    @Test
    void warnsWhenACustomBrightBranchIsDropped() throws IOException {
        writeMcmeta();
        writeText(LIGHTMAP, shader(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = mix(color, vec3(1.0, 0.5, 0.5), 0.25);",
                "    } else {",
                "        color = vec3(0.5);",
                "    }",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color, 0.0, 1.0);",
                "    }",
                "}"));

        List<String> warnings = upgrade();

        assertThat(readText(LIGHTMAP)).contains("color = vec3(0.5);");
        assertThat(warnings).anyMatch(w -> w.contains("65.2:")
                && w.contains("dropped a custom bright-lightmap branch"));
    }

    @Test
    void preservesLineEndings() throws IOException {
        writeMcmeta();
        String source = shader(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;",
                "float get_brightness(float level) {",
                "    float curved_level = level / (4.0 - 3.0 * level);",
                "    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);",
                "}",
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = vec3(1.0);",
                "    } else {",
                "        color = vec3(0.5);",
                "    }",
                "    if (lightmapInfo.UseBrightLightmap == 0) {",
                "        color = clamp(color, 0.0, 1.0);",
                "    }",
                "}").replace("\n", "\r\n");
        writeText(LIGHTMAP, source);

        upgrade();

        String result = readText(LIGHTMAP);
        assertThat(result).contains("\r\n");
        assertThat(result.replace("\r\n", "")).doesNotContain("\n");
        assertThat(result).contains("    vec3 AmbientColor;\r\n} lightmapInfo;");
    }

    @Test
    void isIdempotentForAdaptedShaders() throws IOException {
        writeMcmeta();
        String adapted = shader(
                "uniform LightmapInfo {",
                "    float BlockFactor;",
                "    vec3 SkyLightColor;",
                "    vec3 AmbientColor;",
                "} lightmapInfo;",
                "void main() {",
                "    color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);",
                "}");
        writeText(LIGHTMAP, adapted);

        List<String> warnings = upgrade();

        assertThat(readText(LIGHTMAP)).isEqualTo(adapted);
        assertThat(warnings).noneMatch(w -> w.contains("65.2:"));
    }

    @Test
    void removesUnrecognizedLightmapShader() throws IOException {
        writeMcmeta();
        String custom = shader(
                "void main() {",
                "    if (lightmapInfo.UseBrightLightmap != 0) {",
                "        color = vec3(1.0);",
                "    }",
                "}");
        writeText(LIGHTMAP, custom);

        List<String> warnings = upgrade();

        assertThat(temp.resolve(LIGHTMAP)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("65.2:") && w.contains("removed lightmap shader")
                && w.contains(LIGHTMAP));
    }

    @Test
    void warnsAboutPartiallyAdaptedShaders() throws IOException {
        writeMcmeta();
        String partial = shader(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "    vec3 AmbientColor;",
                "} lightmapInfo;");
        writeText(LIGHTMAP, partial);

        List<String> warnings = upgrade();

        assertThat(temp.resolve(LIGHTMAP)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("65.2:") && w.contains("partially adapted"));
    }

    @Test
    void ignoresCustomNamespaceShaders() throws IOException {
        writeMcmeta();
        String custom = shader(
                "uniform LightmapInfo {",
                "    int UseBrightLightmap;",
                "    vec3 SkyLightColor;",
                "} lightmapInfo;");
        String file = "assets/mypack/shaders/core/lightmap.fsh";
        writeText(file, custom);

        upgrade();

        assertThat(readText(file)).isEqualTo(custom);
    }

    private static String shader(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private void writeMcmeta() throws IOException {
        writeText("pack.mcmeta",
                "{\"pack\":{\"min_format\":[65,1],\"max_format\":[65,1],\"description\":\"test\"}}");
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
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(65, 2), false);
    }
}
