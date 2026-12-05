package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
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

class IntermediateFormat47UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String BLOCKSTATES = MC + "blockstates/";
    private static final String MODELS = MC + "models/block/";
    private static final String TEXTURES = MC + "textures/block/";
    private static final int OPAQUE = 0xFF112233;
    private static final int OTHER = 0xFF445566;

    @TempDir
    Path temp;

    @Test
    void renamesCreakingHeartModelsAndTexturesAndRewritesReferences() throws IOException {
        writeMcmeta(46);
        writeImage(TEXTURES + "creaking_heart_active.png", solid(16, 16, OPAQUE));
        writeImage(TEXTURES + "creaking_heart_top_active.png", solid(16, 16, OTHER));
        writeText(MODELS + "creaking_heart_active.json",
                "{\"parent\":\"minecraft:block/cube\",\"textures\":{\"side\":\"minecraft:block/creaking_heart_active\","
                        + "\"end\":\"minecraft:block/creaking_heart_top_active\"}}");
        writeText(BLOCKSTATES + "creaking_heart.json",
                "{\"variants\":{\"axis=y\":{\"model\":\"minecraft:block/creaking_heart_active\"}}}");

        upgrade(47);

        assertThat(temp.resolve(TEXTURES + "creaking_heart_awake.png")).exists();
        assertThat(temp.resolve(TEXTURES + "creaking_heart_active.png")).doesNotExist();
        assertThat(temp.resolve(MODELS + "creaking_heart_awake.json")).exists();
        assertThat(temp.resolve(MODELS + "creaking_heart_active.json")).doesNotExist();
        Map<String, Object> slots = JsonAccess.object(readJson(MODELS + "creaking_heart_awake.json"), "textures");
        assertThat(slots.get("side")).isEqualTo("minecraft:block/creaking_heart_awake");
        assertThat(slots.get("end")).isEqualTo("minecraft:block/creaking_heart_top_awake");
        Map<String, Object> variant = JsonAccess.object(
                JsonAccess.object(readJson(BLOCKSTATES + "creaking_heart.json"), "variants"), "axis=y");
        assertThat(variant.get("model")).isEqualTo("minecraft:block/creaking_heart_awake");
    }

    @Test
    void keepsAuthorAdaptedAssetsAndRemovesTheObsoleteOnes() throws IOException {
        writeMcmeta(46);
        writeImage(TEXTURES + "creaking_heart_active.png", solid(16, 16, OPAQUE));
        writeImage(TEXTURES + "creaking_heart_awake.png", solid(16, 16, OTHER));
        writeText(MODELS + "creaking_heart_active.json", "{\"parent\":\"minecraft:block/cube\"}");
        writeText(MODELS + "creaking_heart_awake.json", "{\"parent\":\"minecraft:block/cube_all\"}");

        List<String> warnings = upgrade(47);

        assertThat(readImage(TEXTURES + "creaking_heart_awake.png").getRGB(0, 0)).isEqualTo(OTHER);
        assertThat(temp.resolve(TEXTURES + "creaking_heart_active.png")).doesNotExist();
        assertThat(readText(MODELS + "creaking_heart_awake.json")).contains("cube_all");
        assertThat(temp.resolve(MODELS + "creaking_heart_active.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("creaking_heart_active.png") && w.contains("already exists"));
        assertThat(warnings).anyMatch(w -> w.contains("creaking_heart_active.json") && w.contains("already exists"));
    }

    @Test
    void splitsActiveIntoThreeStatesKeepingAuthorAdaptedVariants() throws IOException {
        writeMcmeta(46);
        writeText(BLOCKSTATES + "creaking_heart.json", "{\"variants\":{"
                + "\"axis=x,active=true\":{\"model\":\"minecraft:block/creaking_heart_active_horizontal\",\"x\":90,\"y\":90},"
                + "\"axis=y,active=false\":{\"model\":\"minecraft:block/creaking_heart\"},"
                + "\"axis=y,creaking_heart_state=awake\":{\"model\":\"custom:block/special\"}}}");

        List<String> warnings = upgrade(47);

        Map<String, Object> variants = JsonAccess.object(readJson(BLOCKSTATES + "creaking_heart.json"), "variants");
        assertThat(variants).doesNotContainKey("axis=x,active=true");
        Map<String, Object> awake = JsonAccess.object(variants.get("axis=x,creaking_heart_state=awake"));
        assertThat(((Number) awake.get("x")).intValue()).isEqualTo(90);
        assertThat(awake.get("model")).isEqualTo("minecraft:block/creaking_heart_awake_horizontal");
        assertThat(variants).containsKeys("axis=y,creaking_heart_state=uprooted", "axis=y,creaking_heart_state=dormant");
        assertThat(JsonAccess.object(variants.get("axis=y,creaking_heart_state=uprooted")).get("model"))
                .isEqualTo("minecraft:block/creaking_heart");
        assertThat(JsonAccess.object(variants.get("axis=y,creaking_heart_state=dormant")).get("model"))
                .isEqualTo("minecraft:block/creaking_heart");
        assertThat(JsonAccess.object(variants.get("axis=y,creaking_heart_state=awake")).get("model"))
                .isEqualTo("custom:block/special");
        assertThat(warnings).anyMatch(w -> w.contains("creaking_heart.json") && w.contains("creaking_heart_state"));
    }

    @Test
    void rewritesMultipartConditionsIncludingNestedAndStringForms() throws IOException {
        writeMcmeta(46);
        writeText(BLOCKSTATES + "creaking_heart.json", "{\"multipart\":["
                + "{\"when\":{\"OR\":[{\"active\":\"true\"},{\"axis\":\"y\"}]},\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}},"
                + "{\"when\":\"active=false\",\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}},"
                + "{\"when\":{\"active\":false,\"axis\":\"x\"},\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}}]}");

        upgrade(47);

        List<?> multipart = JsonAccess.array(readJson(BLOCKSTATES + "creaking_heart.json"), "multipart");
        Map<String, Object> first = JsonAccess.object(JsonAccess.object(multipart.get(0)), "when");
        List<?> or = JsonAccess.array(first, "OR");
        assertThat(JsonAccess.object(or.get(0)).get("creaking_heart_state")).isEqualTo("awake");
        assertThat(JsonAccess.object(or.get(1)).get("axis")).isEqualTo("y");
        assertThat(JsonAccess.object(multipart.get(1)).get("when"))
                .isEqualTo("creaking_heart_state=uprooted|creaking_heart_state=dormant");
        Map<String, Object> third = JsonAccess.object(JsonAccess.object(multipart.get(2)), "when");
        List<?> and = JsonAccess.array(third, "AND");
        assertThat(JsonAccess.array(JsonAccess.object(and.get(0)), "OR")).hasSize(2);
        assertThat(JsonAccess.object(and.get(1)).get("axis")).isEqualTo("x");
    }

    @Test
    void rewritesCreakingHeartStateInEveryNamespace() throws IOException {
        writeMcmeta(46);
        String custom = "assets/custom_pack/blockstates/creaking_heart.json";
        writeText(custom, "{\"variants\":{\"active=true\":{\"model\":\"custom:block/x\"}}}");

        upgrade(47);

        Map<String, Object> variants = JsonAccess.object(readJson(custom), "variants");
        assertThat(variants).containsKey("creaking_heart_state=awake");
        assertThat(JsonAccess.object(variants.get("creaking_heart_state=awake")).get("model"))
                .isEqualTo("custom:block/x");
    }

    @Test
    void expandsThePigCanvasWithTransparentPixels() throws IOException {
        writeMcmeta(46);
        BufferedImage pig = solid(64, 32, OPAQUE);
        pig.setRGB(5, 7, OTHER);
        writeImage(MC + "textures/entity/pig/pig.png", pig);

        upgrade(47);

        BufferedImage expanded = readImage(MC + "textures/entity/pig/pig.png");
        assertThat(expanded.getWidth()).isEqualTo(64);
        assertThat(expanded.getHeight()).isEqualTo(64);
        assertThat(expanded.getRGB(5, 7)).isEqualTo(OTHER);
        assertThat(expanded.getRGB(5, 31)).isEqualTo(OPAQUE);
        assertThat(expanded.getRGB(5, 32)).isEqualTo(0);
        assertThat(expanded.getRGB(63, 63)).isEqualTo(0);
    }

    @Test
    void expandsHighResolutionPigCanvasProportionally() throws IOException {
        writeMcmeta(46);
        writeImage(MC + "textures/entity/pig/pig.png", solid(128, 64, OPAQUE));

        upgrade(47);

        BufferedImage expanded = readImage(MC + "textures/entity/pig/pig.png");
        assertThat(expanded.getWidth()).isEqualTo(128);
        assertThat(expanded.getHeight()).isEqualTo(128);
        assertThat(expanded.getRGB(0, 0)).isEqualTo(OPAQUE);
        assertThat(expanded.getRGB(0, 64)).isEqualTo(0);
    }

    @Test
    void leavesAnimatedAndAlreadySquarePigTexturesAlone() throws IOException {
        writeMcmeta(46);
        writeImage(MC + "textures/entity/pig/pig.png", solid(64, 32, OPAQUE));
        writeText(MC + "textures/entity/pig/pig.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writeImage(MC + "textures/entity/pig/cold_pig.png", solid(64, 64, OTHER));

        upgrade(47);

        assertThat(readImage(MC + "textures/entity/pig/pig.png").getHeight()).isEqualTo(32);
        assertThat(readImage(MC + "textures/entity/pig/cold_pig.png").getHeight()).isEqualTo(64);
    }

    private static BufferedImage solid(int width, int height, int color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, color);
            }
        }
        return image;
    }

    private void writeImage(String relative, BufferedImage image) throws IOException {
        UpgradePng.writeNew(temp.resolve(relative), image);
    }

    private BufferedImage readImage(String relative) throws IOException {
        return javax.imageio.ImageIO.read(temp.resolve(relative).toFile());
    }

    private Map<String, Object> readJson(String relative) throws IOException {
        return JsonAccess.object(Json.parse(readText(relative)));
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
