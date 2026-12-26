package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class ModernFormat91UpgradeTest {

    @TempDir
    Path temp;

    @Test
    void rewritesElementShadeIntoDirectionOverride() throws IOException {
        writeModernMcmeta(90);
        writeText("assets/minecraft/models/block/lamp.json",
                "{\"elements\":["
                        + "{\"from\":[0,0,0],\"to\":[16,16,16],\"shade\":false},"
                        + "{\"from\":[0,0,0],\"to\":[16,16,16],\"shade\":true},"
                        + "{\"from\":[0,0,0],\"to\":[16,16,16]}]}");
        writeText("assets/minecraft/models/block/odd.json",
                "{\"elements\":[{\"shade\":\"no\"},"
                        + "{\"shade\":false,\"shade_direction_override\":\"north\"},"
                        + "{\"shade\":false,\"shade_direction_override\":\"up\"}]}");
        writeText("assets/mypack/models/block/custom.json", "{\"elements\":[{\"shade\":false}]}");

        List<String> warnings = upgrade(91);

        List<Object> elements = JsonAccess.array(Json.parseObject(readText("assets/minecraft/models/block/lamp.json")),
                "elements");
        assertThat(JsonAccess.object(elements.get(0))).doesNotContainKey("shade")
                .containsEntry("shade_direction_override", "up");
        assertThat(JsonAccess.object(elements.get(1))).doesNotContainKey("shade")
                .doesNotContainKey("shade_direction_override");
        assertThat(JsonAccess.object(elements.get(2))).doesNotContainKey("shade");

        List<Object> odd = JsonAccess.array(Json.parseObject(readText("assets/minecraft/models/block/odd.json")),
                "elements");
        assertThat(JsonAccess.object(odd.get(0))).containsEntry("shade", "no");
        assertThat(JsonAccess.object(odd.get(1))).containsEntry("shade_direction_override", "north");
        assertThat(JsonAccess.object(odd.get(2))).doesNotContainKey("shade")
                .containsEntry("shade_direction_override", "up");
        assertThat(warnings).anyMatch(w -> w.contains("odd.json"));

        List<Object> custom = JsonAccess.array(
                Json.parseObject(readText("assets/mypack/models/block/custom.json")), "elements");
        assertThat(JsonAccess.object(custom.get(0))).doesNotContainKey("shade")
                .containsEntry("shade_direction_override", "up");
    }

    @Test
    void removesUnreferencedLegacyLightItem() throws IOException {
        writeModernMcmeta(90);
        writeText("assets/minecraft/models/item/light.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/light\"}}");
        writeText("assets/minecraft/textures/item/light.png", "png");
        writeText("assets/minecraft/textures/item/light.png.mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(91);

        assertThat(temp.resolve("assets/minecraft/models/item/light.json")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/item/light.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/item/light.png.mcmeta")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("models/item/light.json"));
    }

    @Test
    void keepsLegacyLightItemWhenSomethingElseUsesIt() throws IOException {
        writeModernMcmeta(90);
        writeText("assets/minecraft/models/item/light.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/light\"}}");
        writeText("assets/minecraft/textures/item/light.png", "png");
        writeText("assets/minecraft/items/light.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/light\"}}");

        List<String> warnings = upgrade(91);

        assertThat(temp.resolve("assets/minecraft/models/item/light.json")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/item/light.png")).exists();
        assertThat(warnings).noneMatch(w -> w.contains("item/light"));
    }

    @Test
    void migratesOitDepthBoundsAndComposite() throws IOException {
        writeModernMcmeta(90);
        writeText("assets/minecraft/shaders/include/oit_depth_bounds.glsl",
                "out vec2 fragColor;\n\nvoid calculateDepthBounds(float deviceDepth) {\n"
                        + "    float depth = deviceToLinearDepth(deviceDepth);\n"
                        + "    fragColor = vec2(-depth, depth);\n}\n");
        writeText("assets/minecraft/shaders/core/oit_composite.fsh",
                "#version 330\n\nuniform sampler2D Sampler0;\n\nin vec2 texCoord;\n\nout vec4 fragColor;\n\n"
                        + "void main() {\n"
                        + "    vec4 accumulatedColor = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);\n\n"
                        + "    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), 100000.0f, 0);\n"
                        + "    fragColor = vec4(accumulatedColor.rgb, 1.0 - sampledTransmittance);\n}\n");

        List<String> warnings = upgrade(91);

        assertThat(readText("assets/minecraft/shaders/include/oit_depth_bounds.glsl"))
                .contains("out vec4 fragColor;")
                .contains("fragColor = vec4(-depth, depth, deviceDepth, 0.0);");
        String composite = readText("assets/minecraft/shaders/core/oit_composite.fsh");
        assertThat(composite)
                .contains("uniform sampler2D Sampler0;\nuniform sampler2D DepthBoundsSampler;")
                .contains("ivec2 pixelCoords = ivec2(gl_FragCoord.xy);\n    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);")
                .contains("sampleTransmittance(pixelCoords, 100000.0f, 0)")
                .contains("    gl_FragDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n}");
        assertThat(warnings).noneMatch(w -> w.contains("oit_"));
    }

    @Test
    void leavesAdaptedOitShadersAlone() throws IOException {
        writeModernMcmeta(90);
        String bounds = "out vec4 fragColor;\n\nvoid calculateDepthBounds(float deviceDepth) {\n"
                + "    float depth = deviceToLinearDepth(deviceDepth);\n"
                + "    fragColor = vec4(-depth, depth, deviceDepth, 0.0);\n}\n";
        String composite = "#version 330\n\nuniform sampler2D Sampler0;\nuniform sampler2D DepthBoundsSampler;\n\n"
                + "void main() {\n    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);\n"
                + "    gl_FragDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;\n}\n";
        writeText("assets/minecraft/shaders/include/oit_depth_bounds.glsl", bounds);
        writeText("assets/minecraft/shaders/core/oit_composite.fsh", composite);

        List<String> warnings = upgrade(91);

        assertThat(readText("assets/minecraft/shaders/include/oit_depth_bounds.glsl")).isEqualTo(bounds);
        assertThat(readText("assets/minecraft/shaders/core/oit_composite.fsh")).isEqualTo(composite);
        assertThat(warnings).noneMatch(w -> w.contains("oit_"));
    }

    @Test
    void warnsForUnrecognizedOitVariants() throws IOException {
        writeModernMcmeta(90);
        writeText("assets/minecraft/shaders/include/oit_depth_bounds.glsl",
                "out vec4 fragColor;\n\nvoid calculateDepthBounds(float deviceDepth) {\n"
                        + "    fragColor = vec4(deviceToLinearDepth(deviceDepth), 0.0, 0.0, 0.0);\n}\n");
        writeText("assets/minecraft/shaders/core/oit_composite.fsh",
                "#version 330\n\nuniform sampler2D Sampler0;\n\nout vec4 fragColor;\n\nvoid main() {\n"
                        + "    fragColor = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);\n}\n");

        List<String> warnings = upgrade(91);

        assertThat(warnings).anyMatch(w -> w.contains("oit_depth_bounds.glsl"));
        assertThat(warnings).anyMatch(w -> w.contains("oit_composite.fsh"));
        assertThat(readText("assets/minecraft/shaders/core/oit_composite.fsh")).contains("ivec2(gl_FragCoord.xy)");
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
