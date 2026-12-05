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
import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat59UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String HUD = MC + "textures/gui/sprites/hud/";

    @TempDir
    Path temp;

    @Test
    void stacksTheHorizontalArrowFramesVerticallyAndRewritesTheSidecar() throws IOException {
        writeMcmeta(58);
        writeImage(HUD + "locator_bar_arrow_up.png", 14, 5);
        writeText(HUD + "locator_bar_arrow_up.png.mcmeta",
                "{\"gui\":{\"scaling\":{\"type\":\"tile\",\"width\":14,\"height\":5}}}");

        upgrade(59);

        BufferedImage arrow = readImage(HUD + "locator_bar_arrow_up.png");
        assertThat(arrow.getWidth()).isEqualTo(7);
        assertThat(arrow.getHeight()).isEqualTo(10);
        // 左半帧（x<7）到上半，右半帧到下半。
        assertThat(arrow.getRGB(0, 0)).isEqualTo(0xFFA00000);
        assertThat(arrow.getRGB(0, 5)).isEqualTo(0xFF00B000);
        Map<String, Object> metadata = Json.parseObject(readText(HUD + "locator_bar_arrow_up.png.mcmeta"));
        assertThat(metadata).doesNotContainKey("gui");
        Map<String, Object> animation = asMap(metadata.get("animation"));
        assertThat(((Number) animation.get("height")).intValue()).isEqualTo(5);
        List<?> frames = (List<?>) animation.get("frames");
        assertThat(((Number) asMap(frames.get(0)).get("time")).intValue()).isEqualTo(10);
        assertThat(((Number) asMap(frames.get(1)).get("time")).intValue()).isEqualTo(4);
    }

    @Test
    void leavesTheVanillaSizedArrowWithoutASidecar() throws IOException {
        writeMcmeta(58);
        writeImage(HUD + "locator_bar_arrow_down.png", 14, 5);

        upgrade(59);

        assertThat(readImage(HUD + "locator_bar_arrow_down.png").getHeight()).isEqualTo(10);
        assertThat(temp.resolve(HUD + "locator_bar_arrow_down.png.mcmeta")).doesNotExist();
    }

    @Test
    void createsASidecarForAHighResolutionArrow() throws IOException {
        writeMcmeta(58);
        writeImage(HUD + "locator_bar_arrow_up.png", 28, 10);

        upgrade(59);

        BufferedImage arrow = readImage(HUD + "locator_bar_arrow_up.png");
        assertThat(arrow.getWidth()).isEqualTo(14);
        assertThat(arrow.getHeight()).isEqualTo(20);
        Map<String, Object> animation = asMap(Json.parseObject(readText(HUD + "locator_bar_arrow_up.png.mcmeta"))
                .get("animation"));
        assertThat(((Number) animation.get("height")).intValue()).isEqualTo(10);
    }

    @Test
    void keepsAnArrowThatAlreadyDeclaresFrames() throws IOException {
        writeMcmeta(58);
        writeImage(HUD + "locator_bar_arrow_up.png", 14, 5);
        String metadata = "{\"animation\":{\"frames\":[{\"index\":1,\"time\":2}],\"height\":5}}";
        writeText(HUD + "locator_bar_arrow_up.png.mcmeta", metadata);

        List<String> warnings = upgrade(59);

        assertThat(readImage(HUD + "locator_bar_arrow_up.png").getWidth()).isEqualTo(14);
        assertThat(readText(HUD + "locator_bar_arrow_up.png.mcmeta")).isEqualTo(metadata);
        assertThat(warnings).noneMatch(w -> w.contains("locator_bar_arrow_up"));
    }

    @Test
    void keepsAnOddWidthArrow() throws IOException {
        writeMcmeta(58);
        writeImage(HUD + "locator_bar_arrow_up.png", 15, 5);

        List<String> warnings = upgrade(59);

        assertThat(readImage(HUD + "locator_bar_arrow_up.png").getWidth()).isEqualTo(15);
        assertThat(warnings).anyMatch(w -> w.contains("odd width 15"));
    }

    @Test
    void keepsTheArrowWhenItsSidecarCannotBeParsed() throws IOException {
        writeMcmeta(58);
        writeImage(HUD + "locator_bar_arrow_up.png", 14, 5);
        writeText(HUD + "locator_bar_arrow_up.png.mcmeta", "{oops");

        List<String> warnings = upgrade(59);

        assertThat(readImage(HUD + "locator_bar_arrow_up.png").getHeight()).isEqualTo(5);
        assertThat(warnings).anyMatch(w -> w.contains("legacy arrow pair is kept unchanged"));
    }

    @Test
    void rewritesLenientJsonInTheFourLoaderFamiliesForEveryNamespace() throws IOException {
        writeMcmeta(58);
        writeText(MC + "blockstates/stone.json",
                "{ // comment\n  \"variants\": { \"\": { \"model\": \"minecraft:block/stone\" }, }\n}");
        writeText("assets/custom_pack/items/foo.json",
                "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"custom_pack:item/foo\",}}");

        List<String> warnings = upgrade(59);

        String blockstate = readText(MC + "blockstates/stone.json");
        Json.parseStrict(blockstate);
        assertThat(Json.parseObject(blockstate).get("variants")).isNotNull();
        String item = readText("assets/custom_pack/items/foo.json");
        Json.parseStrict(item);
        assertThat(warnings).anyMatch(w -> w.contains("blockstates/stone.json") && w.contains("rewritten"));
        assertThat(warnings).anyMatch(w -> w.contains("custom_pack/items/foo.json") && w.contains("rewritten"));
    }

    @Test
    void removesJsonThatCannotBeParsedAtAll() throws IOException {
        writeMcmeta(58);
        writeText(MC + "post_effect/broken.json", "{'targets': {}}");

        List<String> warnings = upgrade(59);

        assertThat(temp.resolve(MC + "post_effect/broken.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("post_effect/broken.json") && w.contains("removed"));
    }

    @Test
    void leavesStrictJsonAndOtherFamiliesAlone() throws IOException {
        writeMcmeta(58);
        String strict = "{\"variants\":{\"\":{\"model\":\"minecraft:block/stone\"}}}";
        writeText(MC + "blockstates/stone.json", strict);
        String language = "{ // not one of the four loaders\n \"block.minecraft.stone\": \"Stone\", }";
        writeText(MC + "lang/en_us.json", language);

        List<String> warnings = upgrade(59);

        assertThat(readText(MC + "blockstates/stone.json")).isEqualTo(strict);
        assertThat(readText(MC + "lang/en_us.json")).isEqualTo(language);
        assertThat(warnings).noneMatch(w -> w.contains("blockstates/stone.json") || w.contains("lang/en_us.json"));
    }

    @Test
    void leavesAnArrowInAnotherNamespaceAlone() throws IOException {
        writeMcmeta(58);
        String custom = "assets/custom_pack/textures/gui/sprites/hud/";
        writeImage(custom + "locator_bar_arrow_up.png", 14, 5);
        String metadata = "{\"gui\":{\"scaling\":{\"type\":\"tile\",\"width\":14,\"height\":5}}}";
        writeText(custom + "locator_bar_arrow_up.png.mcmeta", metadata);

        upgrade(59);

        assertThat(readImage(custom + "locator_bar_arrow_up.png").getWidth()).isEqualTo(14);
        assertThat(readText(custom + "locator_bar_arrow_up.png.mcmeta")).isEqualTo(metadata);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    /** 左半帧红、右半帧绿，便于验证左右→上下的重排。 */
    private void writeImage(String relative, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, x < width / 2 ? 0xFFA00000 : 0xFF00B000);
            }
        }
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        javax.imageio.ImageIO.write(image, "PNG", target.toFile());
    }

    private BufferedImage readImage(String relative) throws IOException {
        return javax.imageio.ImageIO.read(temp.resolve(relative).toFile());
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
