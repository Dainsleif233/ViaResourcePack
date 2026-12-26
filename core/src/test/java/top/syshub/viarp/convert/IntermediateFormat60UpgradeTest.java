package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat60UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String PANORAMA = MC + "textures/gui/title/background/panorama_";
    private static final String ATLASES = MC + "atlases/";
    private static final String SHADERS = MC + "shaders/";
    private static final String LEGACY_FOG = "#version 150\n"
            + "uniform int FogShape;\n"
            + "uniform float FogStart;\n"
            + "uniform float FogEnd;\n"
            + "float fog_distance(vec3 pos) { return length(pos); }\n"
            + "vec4 linear_fog(vec4 color) { return color; }\n";
    private static final String MODERN_FOG = "#version 150\n"
            + "vec4 apply_fog(vec4 color, float distance) { return color; }\n"
            + "float total_fog_value(float distance, float maxDistance) { return 0.0; }\n";

    @TempDir
    Path temp;

    @Test
    void squaresNonSquarePanoramaFaces() throws IOException {
        writeMcmeta(59);
        writeFaces(8, 4);

        upgrade(60);

        assertThat(dimensions(PANORAMA + "0.png")).containsExactly(8, 8);
        assertThat(dimensions(PANORAMA + "5.png")).containsExactly(8, 8);
    }

    @Test
    void squaresFacesWithStaticSidecar() throws IOException {
        writeMcmeta(59);
        writeFaces(8, 4);
        writeText(PANORAMA + "0.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(60);

        // 60 的 CubeMapTexture 硬编码 blur/clamp，静态边车不再生效，不应阻止正方形化。
        assertThat(dimensions(PANORAMA + "0.png")).containsExactly(8, 8);
        assertThat(temp.resolve(PANORAMA + "0.png.mcmeta")).exists();
    }

    @Test
    void removesAnimatedPanoramaFaces() throws IOException {
        writeMcmeta(59);
        writeFaces(8, 4);
        writeText(PANORAMA + "2.png.mcmeta", "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(60);

        assertThat(temp.resolve(PANORAMA + "2.png")).doesNotExist();
        assertThat(temp.resolve(PANORAMA + "0.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("animation metadata"));
    }

    @Test
    void removesInconsistentPanoramaFaces() throws IOException {
        writeMcmeta(59);
        writeFaces(8, 4);
        writePng(PANORAMA + "3.png", 8, 8);

        List<String> warnings = upgrade(60);

        assertThat(temp.resolve(PANORAMA + "0.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("inconsistent face dimensions"));
    }

    @Test
    void removesIncompletePanorama() throws IOException {
        writeMcmeta(59);
        for (int i = 0; i < 3; i++) {
            writePng(PANORAMA + i + ".png", 8, 4);
        }

        List<String> warnings = upgrade(60);

        assertThat(temp.resolve(PANORAMA + "0.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("incomplete panorama"));
    }

    @Test
    void mergesStatusEffectSourcesIntoNewGuiAtlas() throws IOException {
        writeMcmeta(59);
        writeText(ATLASES + "mob_effects.json",
                "{\"sources\":[{\"type\":\"directory\",\"source\":\"mob_effect\",\"prefix\":\"\"},"
                        + "{\"type\":\"single\",\"resource\":\"minecraft:textures/mob_effect/custom.png\",\"sprite\":\"custom\"}]}");

        List<String> warnings = upgrade(60);

        Map<String, Object> gui = readJson(ATLASES + "gui.json");
        List<?> sources = (List<?>) gui.get("sources");
        // 原版两个目录源 + 自定义单体源：迁移出的目录源与 60 的原版目录源等价，被跳过。
        assertThat(sources).hasSize(3);
        assertThat(asMap(sources.get(0)).get("source")).isEqualTo("gui/sprites");
        assertThat(asMap(sources.get(1)).get("prefix")).isEqualTo("mob_effect/");
        assertThat(asMap(sources.get(2)).get("sprite")).isEqualTo("mob_effect/custom");
        assertThat(temp.resolve(ATLASES + "mob_effects.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("already present"));
    }

    @Test
    void appendsSourcesToExistingGuiAtlasAndKeepsMetadata() throws IOException {
        writeMcmeta(59);
        writeText(ATLASES + "mob_effects.json",
                "{\"sources\":[{\"type\":\"single\",\"resource\":\"minecraft:textures/mob_effect/custom.png\",\"sprite\":\"custom\"}]}");
        writeText(ATLASES + "gui.json",
                "{\"filter\":{\"type\":\"blur\"},\"sources\":[{\"type\":\"directory\",\"source\":\"gui/sprites\",\"prefix\":\"\"}]}");

        upgrade(60);

        Map<String, Object> gui = readJson(ATLASES + "gui.json");
        assertThat(gui).containsKey("filter");
        List<?> sources = (List<?>) gui.get("sources");
        assertThat(sources).hasSize(2);
        assertThat(asMap(sources.get(1)).get("sprite")).isEqualTo("mob_effect/custom");
        assertThat(temp.resolve(ATLASES + "mob_effects.json")).doesNotExist();
    }

    @Test
    void retainsAtlasWithUnsupportedSource() throws IOException {
        writeMcmeta(59);
        writeText(ATLASES + "mob_effects.json",
                "{\"sources\":[{\"type\":\"paletted_permutations\",\"resource\":\"minecraft:test\"}]}");

        List<String> warnings = upgrade(60);

        assertThat(temp.resolve(ATLASES + "mob_effects.json")).doesNotExist();
        assertThat(temp.resolve(ATLASES + "gui.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("only directory and single"));
    }

    @Test
    void removesLegacyFogIncludeWhenUnreferenced() throws IOException {
        writeMcmeta(59);
        writeText(SHADERS + "include/fog.glsl", LEGACY_FOG);

        List<String> warnings = upgrade(60);

        assertThat(temp.resolve(SHADERS + "include/fog.glsl")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("fog.glsl") && w.contains("removed"));
    }

    @Test
    void removesLegacyFogIncludeAndTheStagesThatNeedIt() throws IOException {
        writeMcmeta(59);
        writeText(SHADERS + "include/fog.glsl", LEGACY_FOG);
        writeText(SHADERS + "core/position.vsh",
                "#version 150\n#moj_import <minecraft:fog.glsl>\nvoid main() { gl_Position = linear_fog(vec4(1.0)); }\n");

        List<String> warnings = upgrade(60);

        // 旧 include 与依赖它的阶段都无法在新契约下编译：一并删除，由原版同名资源接管。
        assertThat(temp.resolve(SHADERS + "include/fog.glsl")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "core/position.vsh")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("position.vsh") && w.contains("pre-25w19a"));
        assertThat(warnings).anyMatch(w -> w.contains("fog.glsl") && w.contains("removed"));
    }

    @Test
    void keepsRewrittenFogInclude() throws IOException {
        writeMcmeta(59);
        writeText(SHADERS + "include/fog.glsl", MODERN_FOG);

        List<String> warnings = upgrade(60);

        assertThat(temp.resolve(SHADERS + "include/fog.glsl")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void removesDeadSoundEventAndPrunesItsOgg() throws IOException {
        writeMcmeta(59);
        writeText(MC + "sounds.json", "{\"block.dried_ghast.hit\":{\"sounds\":[\"block/dried_ghast/hit1\"]},"
                + "\"block.stone.break\":{\"sounds\":[\"block/stone/break1\"]}}");
        writeOgg("block/dried_ghast/hit1");
        writeOgg("block/stone/break1");

        List<String> warnings = upgrade(60);

        Map<String, Object> sounds = readJson(MC + "sounds.json");
        assertThat(sounds).doesNotContainKey("block.dried_ghast.hit").containsKey("block.stone.break");
        assertThat(temp.resolve(MC + "sounds/block/dried_ghast/hit1.ogg")).doesNotExist();
        assertThat(temp.resolve(MC + "sounds/block/stone/break1.ogg")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("hit1.ogg"));
    }

    @Test
    void keepsOggSharedWithAnotherEvent() throws IOException {
        writeMcmeta(59);
        writeText(MC + "sounds.json", "{\"block.dried_ghast.hit\":{\"sounds\":[\"shared/hit\"]},"
                + "\"custom.reuse\":{\"sounds\":[\"shared/hit\"]}}");
        writeOgg("shared/hit");

        upgrade(60);

        assertThat(temp.resolve(MC + "sounds/shared/hit.ogg")).exists();
    }

    @Test
    void leavesCustomNamespaceEventUntouched() throws IOException {
        writeMcmeta(59);
        writeText("assets/custom/sounds.json", "{\"block.dried_ghast.hit\":{\"sounds\":[\"custom/hit\"]}}");

        upgrade(60);

        assertThat(readJson("assets/custom/sounds.json")).containsKey("block.dried_ghast.hit");
    }

    private int[] dimensions(String relative) throws IOException {
        BufferedImage image = ImageIO.read(temp.resolve(relative).toFile());
        return new int[] { image.getWidth(), image.getHeight() };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    private Map<String, Object> readJson(String relative) throws IOException {
        return Json.parseObjectRejectingDuplicateKeys(readText(relative));
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private void writePng(String relative, int width, int height) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", target.toFile());
    }

    private void writeFaces(int width, int height) throws IOException {
        for (int i = 0; i < 6; i++) {
            writePng(PANORAMA + i + ".png", width, height);
        }
    }

    private void writeOgg(String path) throws IOException {
        writeText(MC + "sounds/" + path + ".ogg", "ogg");
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
