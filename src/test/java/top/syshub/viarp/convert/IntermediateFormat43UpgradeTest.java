package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat43UpgradeTest {

    private static final String GUI = "assets/minecraft/textures/gui/sprites/";
    private static final String ITEM_MODELS = "assets/minecraft/models/item/";
    private static final String BLOCKSTATES = "assets/minecraft/blockstates/";
    private static final int BACKGROUND = 0xFF8B8B8B;
    private static final int ICON = 0xFFFF0000;

    @TempDir
    Path temp;

    @Test
    void movesEmptySlotSpritesToTheSharedSlotDirectory() throws IOException {
        writeMcmeta(42);
        writeImage("assets/minecraft/textures/item/empty_slot_sword.png", solid(16, 16, ICON));
        writeText("assets/minecraft/textures/item/empty_slot_sword.png.mcmeta", "{\"animation\":{\"frametime\":2}}");

        upgrade(43);

        assertThat(temp.resolve(GUI + "container/slot/sword.png")).exists();
        assertThat(temp.resolve(GUI + "container/slot/sword.png.mcmeta")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/item/empty_slot_sword.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/item/empty_slot_sword.png.mcmeta")).doesNotExist();
    }

    @Test
    void removesTheOldSpriteWhenTheTargetAlreadyExists() throws IOException {
        writeMcmeta(42);
        writeImage("assets/minecraft/textures/item/empty_slot_axe.png", solid(16, 16, ICON));
        writeImage(GUI + "container/slot/axe.png", solid(16, 16, 0xFF00FF00));

        List<String> warnings = upgrade(43);

        assertThat(readImage(GUI + "container/slot/axe.png").getRGB(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(temp.resolve("assets/minecraft/textures/item/empty_slot_axe.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("empty_slot_axe.png") && w.contains("already exists"));
    }

    @Test
    void splitsAMergedLoomSheetIntoTheIcon() throws IOException {
        writeMcmeta(42);
        BufferedImage merged = solid(16, 16, BACKGROUND);
        merged.setRGB(3, 4, ICON);
        merged.setRGB(5, 6, 0xFF0000FF);
        writeImage(GUI + "container/loom/banner_slot.png", merged);

        List<String> warnings = upgrade(43);

        BufferedImage icon = readImage(GUI + "container/slot/banner.png");
        assertThat(icon.getWidth()).isEqualTo(16);
        assertThat(icon.getRGB(3, 4)).isEqualTo(ICON);
        assertThat(icon.getRGB(5, 6)).isEqualTo(0xFF0000FF);
        assertThat(icon.getRGB(0, 0)).isEqualTo(0);
        assertThat(temp.resolve(GUI + "container/loom/banner_slot.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("banner_slot.png") && w.contains("split the merged slot sheet"));
    }

    @Test
    void dropsAMergedSheetThatOnlyCarriesTheSharedBackground() throws IOException {
        writeMcmeta(42);
        writeImage(GUI + "container/horse/armor_slot.png", solid(18, 18, BACKGROUND));

        List<String> warnings = upgrade(43);

        assertThat(temp.resolve(GUI + "container/slot/horse_armor.png")).doesNotExist();
        assertThat(temp.resolve(GUI + "container/horse/armor_slot.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("armor_slot.png") && w.contains("shared slot background"));
    }

    @Test
    void keepsAnAuthorSuppliedTargetAndDropsTheMergedSheet() throws IOException {
        writeMcmeta(42);
        BufferedImage merged = solid(16, 16, BACKGROUND);
        merged.setRGB(1, 1, ICON);
        writeImage(GUI + "container/loom/dye_slot.png", merged);
        writeImage(GUI + "container/slot/dye.png", solid(16, 16, 0xFF00FF00));

        List<String> warnings = upgrade(43);

        assertThat(readImage(GUI + "container/slot/dye.png").getRGB(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(temp.resolve(GUI + "container/loom/dye_slot.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("dye_slot.png") && w.contains("adapted it first"));
    }

    @Test
    void restoresStretchScalingForAnAuthorOverriddenSprite() throws IOException {
        writeMcmeta(42);
        writeImage(GUI + "toast/system.png", solid(160, 32, ICON));
        writeImage(GUI + "toast/tutorial.png", solid(160, 32, ICON));
        writeText(GUI + "toast/tutorial.png.mcmeta", "{\"gui\":{\"scaling\":{\"type\":\"nine_slice\",\"width\":160,\"height\":32,\"border\":3}}}");

        List<String> warnings = upgrade(43);

        assertThat(readText(GUI + "toast/system.png.mcmeta")).contains("\"stretch\"");
        assertThat(readText(GUI + "toast/tutorial.png.mcmeta")).contains("nine_slice");
        assertThat(warnings).anyMatch(w -> w.contains("toast/system.png") && w.contains("stretch"));
        assertThat(warnings).noneMatch(w -> w.contains("toast/tutorial.png"));
    }

    @Test
    void rewritesCreakingHeartPropertiesAndMultipartConditions() throws IOException {
        writeMcmeta(42);
        writeText(BLOCKSTATES + "creaking_heart.json", "{\"variants\":{"
                + "\"axis=x,creaking=active\":{\"model\":\"minecraft:block/creaking_heart_active_horizontal\"},"
                + "\"axis=x,creaking=disabled\":{\"model\":\"minecraft:block/creaking_heart_horizontal\"},"
                + "\"axis=y,creaking=dormant\":{\"model\":\"minecraft:block/creaking_heart_active\"}},"
                + "\"multipart\":[{\"when\":{\"OR\":[{\"creaking\":\"active\"},{\"axis\":\"y\"}]},"
                + "\"apply\":{\"model\":\"minecraft:block/creaking_heart\"}}]}");

        List<String> warnings = upgrade(43);

        String text = readText(BLOCKSTATES + "creaking_heart.json");
        assertThat(text).contains("\"active=true,axis=x\"");
        assertThat(text).contains("\"active=false,axis=x\"");
        assertThat(text).contains("\"active=true,axis=y\"");
        assertThat(text).doesNotContain("creaking=");
        assertThat(text).contains("\"active\": \"true\"");
        assertThat(warnings).anyMatch(w -> w.contains("creaking_heart.json") && w.contains("active=true"));
    }

    @Test
    void scalesTrimTypePredicatesAndLeavesOtherPredicates() throws IOException {
        writeMcmeta(42);
        writeText(ITEM_MODELS + "iron_chestplate.json", "{\"overrides\":["
                + "{\"predicate\":{\"trim_type\":0.1},\"model\":\"minecraft:item/iron_chestplate_quartz_trim\"},"
                + "{\"predicate\":{\"trim_type\":1.0},\"model\":\"minecraft:item/iron_chestplate_amethyst_trim\"},"
                + "{\"predicate\":{\"custom_model_data\":7},\"model\":\"minecraft:item/custom\"}]}");

        List<String> warnings = upgrade(43);

        String text = readText(ITEM_MODELS + "iron_chestplate.json");
        assertThat(text).contains("\"trim_type\": 0.01");
        assertThat(text).contains("\"trim_type\": 0.1\n");
        assertThat(text).contains("\"custom_model_data\": 7");
        assertThat(text).doesNotContain("0.11");
        assertThat(warnings).anyMatch(w -> w.contains("iron_chestplate.json") && w.contains("divided by 10"));
    }

    @Test
    void leavesCustomNamespaceCopiesAlone() throws IOException {
        writeMcmeta(42);
        String blockstate = "assets/custom_pack/blockstates/creaking_heart.json";
        String model = "assets/custom_pack/models/item/iron_chestplate.json";
        String sprite = "assets/custom_pack/textures/gui/sprites/container/loom/banner_slot.png";
        String content = "{\"variants\":{\"axis=x,creaking=active\":{\"model\":\"custom:block/x\"}}}";
        writeText(blockstate, content);
        writeText(model, "{\"overrides\":[{\"predicate\":{\"trim_type\":0.1},\"model\":\"custom:item/x\"}]}");
        writeImage(sprite, solid(16, 16, ICON));

        upgrade(43);

        assertThat(temp.resolve(blockstate)).hasContent(content);
        assertThat(readText(model)).contains("\"trim_type\":0.1");
        assertThat(temp.resolve(sprite)).exists();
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
