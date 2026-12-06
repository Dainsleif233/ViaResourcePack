package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 76.0 重写了 lightmap 的 uniform 契约：LightmapInfo 删掉 AmbientLightFactor，
 * 新增 BlockLightTint 与 NightVisionColor，DarkenWorldFactor 换成
 * BossOverlayWorldDarkeningFactor，std140 块从 60 字节涨到 92 字节，main() 也整体重写。
 * 旧包覆写仍能编译、也不会越界，但除首字段外每个成员都读到错位的数据，
 * 所以只在文件与原版 75.0 一致（去注释、空白归一后）时整份换成原版 76.0；
 * 作者改过就原样保留并告警，不猜他的意图。
 */
final class Lightmap76Upgrades {

    private static final String LIGHTMAP = "assets/minecraft/shaders/core/lightmap.fsh";
    private static final String NIGHT_VISION_FIELD = "vec3 NightVisionColor;";
    private static final List<String> VANILLA_75 = Arrays.asList(
            "#version 330",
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
            "in vec2 texCoord;",
            "",
            "out vec4 fragColor;",
            "",
            "float get_brightness(float level) {",
            "    return level / (4.0 - 3.0 * level);",
            "}",
            "",
            "vec3 notGamma(vec3 color) {",
            "    float maxComponent = max(max(color.x, color.y), color.z);",
            "    float maxInverted = 1.0f - maxComponent;",
            "    float maxScaled = 1.0f - maxInverted * maxInverted * maxInverted * maxInverted;",
            "    return color * (maxScaled / maxComponent);",
            "}",
            "",
            "void main() {",
            "    float block_brightness = get_brightness(floor(texCoord.x * 16) / 15) * lightmapInfo.BlockFactor;",
            "    float sky_brightness = get_brightness(floor(texCoord.y * 16) / 15) * lightmapInfo.SkyFactor;",
            "",
            "    // cubic nonsense, dips to yellowish in the middle, white when fully saturated",
            "    vec3 color = vec3(",
            "        block_brightness,",
            "        block_brightness * ((block_brightness * 0.6 + 0.4) * 0.6 + 0.4),",
            "        block_brightness * (block_brightness * block_brightness * 0.6 + 0.4)",
            "    );",
            "",
            "    color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);",
            "",
            "    color += lightmapInfo.SkyLightColor * sky_brightness;",
            "    color = mix(color, vec3(0.75), 0.04);",
            "",
            "    if (lightmapInfo.AmbientLightFactor == 0.0f) {",
            "        vec3 darkened_color = color * vec3(0.7, 0.6, 0.6);",
            "        color = mix(color, darkened_color, lightmapInfo.DarkenWorldFactor);",
            "    }",
            "",
            "    if (lightmapInfo.NightVisionFactor > 0.0) {",
            "        // scale up uniformly until 1.0 is hit by one of the colors",
            "        float max_component = max(color.r, max(color.g, color.b));",
            "        if (max_component < 1.0) {",
            "            vec3 bright_color = color / max_component;",
            "            color = mix(color, bright_color, lightmapInfo.NightVisionFactor);",
            "        }",
            "    }",
            "",
            "    if (lightmapInfo.AmbientLightFactor == 0.0f) {",
            "        color = color - vec3(lightmapInfo.DarknessScale);",
            "    }",
            "",
            "    color = clamp(color, 0.0, 1.0);",
            "",
            "    vec3 notGamma = notGamma(color);",
            "    color = mix(color, notGamma, lightmapInfo.BrightnessFactor);",
            "    color = mix(color, vec3(0.75), 0.04);",
            "",
            "    fragColor = vec4(color, 1.0);",
            "}"
    );
    private static final List<String> VANILLA_76 = Arrays.asList(
            "#version 330",
            "",
            "layout(std140) uniform LightmapInfo {",
            "    float SkyFactor;",
            "    float BlockFactor;",
            "    float NightVisionFactor;",
            "    float DarknessScale;",
            "    float BossOverlayWorldDarkeningFactor;",
            "    float BrightnessFactor;",
            "    vec3 BlockLightTint;",
            "    vec3 SkyLightColor;",
            "    vec3 AmbientColor;",
            "    vec3 NightVisionColor;",
            "} lightmapInfo;",
            "",
            "in vec2 texCoord;",
            "",
            "out vec4 fragColor;",
            "",
            "float get_brightness(float level) {",
            "    return level / (4.0 - 3.0 * level);",
            "}",
            "",
            "vec3 notGamma(vec3 color) {",
            "    float maxComponent = max(max(color.x, color.y), color.z);",
            "    float maxInverted = 1.0f - maxComponent;",
            "    float maxScaled = 1.0f - maxInverted * maxInverted * maxInverted * maxInverted;",
            "    return color * (maxScaled / maxComponent);",
            "}",
            "",
            "float parabolicMixFactor(float level) {",
            "    return (2.0 * level - 1.0) * (2.0 * level - 1.0);",
            "}",
            "",
            "void main() {",
            "    // Calculate block and sky brightness levels based on texture coordinates",
            "    float block_level = floor(texCoord.x * 16) / 15;",
            "    float sky_level = floor(texCoord.y * 16) / 15;",
            "",
            "    float block_brightness = get_brightness(block_level) * lightmapInfo.BlockFactor;",
            "    float sky_brightness = get_brightness(sky_level) * lightmapInfo.SkyFactor;",
            "",
            "    // Calculate ambient color with or without night vision",
            "    vec3 nightVisionColor = lightmapInfo.NightVisionColor * lightmapInfo.NightVisionFactor;",
            "    vec3 color = max(lightmapInfo.AmbientColor, nightVisionColor);",
            "",
            "    // Add sky light",
            "    color += lightmapInfo.SkyLightColor * sky_brightness;",
            "",
            "    // Add block light",
            "    vec3 BlockLightColor = mix(lightmapInfo.BlockLightTint, vec3(1.0), 0.9 * parabolicMixFactor(block_level));",
            "    color += BlockLightColor * block_brightness;",
            "",
            "    // Apply boss overlay darkening effect",
            "    color = mix(color, color * vec3(0.7, 0.6, 0.6), lightmapInfo.BossOverlayWorldDarkeningFactor);",
            "",
            "    // Apply darkness effect scale",
            "    color = color - vec3(lightmapInfo.DarknessScale);",
            "",
            "    // Apply brightness",
            "    color = clamp(color, 0.0, 1.0);",
            "    vec3 notGamma = notGamma(color);",
            "    color = mix(color, notGamma, lightmapInfo.BrightnessFactor);",
            "",
            "    fragColor = vec4(color, 1.0);",
            "}"
    );
    private static final List<String> NORMALIZED_75 = normalize(VANILLA_75);

    private Lightmap76Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        // 原版按精确路径加载资源：大小写不同的条目本来就不会被使用，不迁移。
        String file = null;
        for (String candidate : workspace.files()) {
            if (LIGHTMAP.equals(candidate)) {
                file = candidate;
                break;
            }
        }
        if (file == null) {
            return;
        }
        String source = workspace.readText(file, "Format 76.0 lightmap shader");
        if (source == null) {
            return;
        }
        List<String> lines = normalize(Arrays.asList(source.split("\r?\n", -1)));
        if (lines.contains(NIGHT_VISION_FIELD)) {
            // 已是 76.0 的形式：幂等跳过。
            return;
        }
        if (!lines.equals(NORMALIZED_75)) {
            workspace.deleteFile(file);
            workspace.warn("76.0: removed lightmap shader; it differs from the 75.0 vanilla body and the "
                    + "LightmapInfo layout changed (AmbientLightFactor removed, BlockLightTint and NightVisionColor "
                    + "added), so it reads every later field at the wrong offset: " + file);
            return;
        }
        String separator = source.contains("\r\n") ? "\r\n" : "\n";
        String result = String.join(separator, VANILLA_76);
        if (source.endsWith("\n")) {
            result += separator;
        }
        workspace.writeText(file, result);
    }

    /** 去掉行注释与空行、压缩首尾与内部空白：作者只动注释或缩进时仍按原版处理。 */
    private static List<String> normalize(List<String> lines) {
        List<String> result = new ArrayList<String>();
        for (String line : lines) {
            int comment = line.indexOf("//");
            String content = (comment >= 0 ? line.substring(0, comment) : line).trim();
            if (!content.isEmpty()) {
                result.add(content.replaceAll("\\s+", " "));
            }
        }
        return result;
    }
}
