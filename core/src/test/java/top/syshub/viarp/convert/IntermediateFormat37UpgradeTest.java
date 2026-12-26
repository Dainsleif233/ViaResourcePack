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

class IntermediateFormat37UpgradeTest {

    @TempDir
    Path temp;

    @Test
    void movesVanillaAndCustomNamespaceArmorTrimTexturesIntoEntityLayerFolders() throws IOException {
        writeMcmeta(36);
        byte[] coastBody = new byte[]{1, 2, 3};
        byte[] coastLegs = new byte[]{4, 5, 6};
        byte[] customBody = new byte[]{7, 8, 9};
        byte[] customLegs = new byte[]{10, 11, 12};

        writeBytes("assets/minecraft/textures/trims/models/armor/coast.png", coastBody);
        writeText("assets/minecraft/textures/trims/models/armor/coast.png.mcmeta", "{\"animation\":{}}");
        writeBytes("assets/minecraft/textures/trims/models/armor/coast_leggings.png", coastLegs);
        writeBytes("assets/mypack/textures/trims/models/armor/royal.png", customBody);
        writeBytes("assets/mypack/textures/trims/models/armor/royal_leggings.png", customLegs);
        writeText("assets/mypack/textures/trims/models/armor/royal_leggings.png.mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(37);

        assertThat(warnings).noneMatch(w -> w.contains("unknown equipment texture path") || w.contains("trims"));

        assertThat(temp.resolve("assets/minecraft/textures/trims/models/armor/coast.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/trims/models/armor/coast_leggings.png")).doesNotExist();
        assertThat(temp.resolve("assets/mypack/textures/trims/models/armor/royal.png")).doesNotExist();
        assertThat(temp.resolve("assets/mypack/textures/trims/models/armor/royal_leggings.png")).doesNotExist();

        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid/coast.png")).hasBinaryContent(coastBody);
        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid/coast.png.mcmeta"))
                .hasContent("{\"animation\":{}}");
        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid_leggings/coast.png"))
                .hasBinaryContent(coastLegs);
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid/royal.png"))
                .hasBinaryContent(customBody);
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid_leggings/royal.png"))
                .hasBinaryContent(customLegs);
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid_leggings/royal.png.mcmeta"))
                .hasContent("{\"texture\":{\"blur\":true}}");
    }

    @Test
    void removesSourceTrimTextureWhenTargetAlreadyExists() throws IOException {
        writeMcmeta(36);
        byte[] oldBytes = new byte[]{1, 1};
        byte[] newBytes = new byte[]{2, 2};
        writeBytes("assets/minecraft/textures/trims/models/armor/dune.png", oldBytes);
        writeBytes("assets/minecraft/textures/trims/entity/humanoid/dune.png", newBytes);

        List<String> warnings = upgrade(37);

        assertThat(warnings).anyMatch(w -> w.contains("dune.png") && w.contains("already exists"));
        assertThat(temp.resolve("assets/minecraft/textures/trims/models/armor/dune.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid/dune.png")).hasBinaryContent(newBytes);
    }

    @Test
    void renamesTheTurtleArmorLayerToTurtleScute() throws IOException {
        writeMcmeta(36);
        writeBytes("assets/minecraft/textures/models/armor/turtle_layer_1.png", new byte[]{1});

        upgrade(37);

        assertThat(temp.resolve("assets/minecraft/textures/entity/equipment/humanoid/turtle_scute.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/entity/equipment/humanoid/turtle.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/models/armor/turtle_layer_1.png")).doesNotExist();
    }

    @Test
    void movesHorseArmorAndLlamaDecorIntoEquipmentFolders() throws IOException {
        writeMcmeta(36);
        writeBytes("assets/minecraft/textures/entity/horse/armor/horse_armor_iron.png", new byte[]{1});
        writeBytes("assets/minecraft/textures/entity/llama/decor/trader_llama.png", new byte[]{2});
        writeBytes("assets/minecraft/textures/entity/llama/decor/red.png", new byte[]{3});

        upgrade(37);

        assertThat(temp.resolve("assets/minecraft/textures/entity/equipment/horse_body/iron.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/entity/equipment/llama_body/trader_llama.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/entity/equipment/llama_body/red.png")).exists();
        assertThat(temp.resolve("assets/minecraft/textures/entity/horse/armor/horse_armor_iron.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/entity/llama/decor/red.png")).doesNotExist();
    }

    @Test
    void removesSourceEquipmentTextureWhenTargetAlreadyExists() throws IOException {
        writeMcmeta(36);
        writeBytes("assets/minecraft/textures/models/armor/iron_layer_1.png", new byte[]{1});
        writeBytes("assets/minecraft/textures/entity/equipment/humanoid/iron.png", new byte[]{2});

        List<String> warnings = upgrade(37);

        assertThat(warnings).anyMatch(w -> w.contains("iron_layer_1.png") && w.contains("already exists"));
        assertThat(temp.resolve("assets/minecraft/textures/models/armor/iron_layer_1.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/entity/equipment/humanoid/iron.png"))
                .hasBinaryContent(new byte[]{2});
    }

    @Test
    void rewritesArmorTrimsAtlasEntriesToTheEntityFolders() throws IOException {
        writeMcmeta(36);
        writeText("assets/minecraft/atlases/armor_trims.json",
                "{\"sources\":[{\"type\":\"paletted_permutations\",\"textures\":["
                        + "\"trims/models/armor/coast\","
                        + "\"minecraft:trims/models/armor/coast_leggings\","
                        + "\"mypack:trims/models/armor/royal\","
                        + "\"trims/models/armor/sentry\"],"
                        + "\"palette_key\":\"trims/color_palettes/trim_palette\","
                        + "\"permutations\":{\"quartz\":\"trims/color_palettes/quartz\"}}]}");

        List<String> warnings = upgrade(37);

        assertThat(warnings).anyMatch(w -> w.contains("armor_trims.json") && w.contains("4 entries rewritten"));
        String atlas = Files.readString(temp.resolve("assets/minecraft/atlases/armor_trims.json"));
        assertThat(atlas).contains("trims/entity/humanoid/coast");
        assertThat(atlas).contains("minecraft:trims/entity/humanoid_leggings/coast");
        assertThat(atlas).contains("mypack:trims/entity/humanoid/royal");
        assertThat(atlas).contains("trims/entity/humanoid/sentry");
        assertThat(atlas).contains("trims/color_palettes/trim_palette");
        assertThat(atlas).contains("trims/color_palettes/quartz");
        assertThat(atlas).doesNotContain("trims/models/armor/");
    }

    @Test
    void leavesArmorTrimsAtlasAloneWhenItHasNoLegacyEntries() throws IOException {
        writeMcmeta(36);
        String atlas = "{\"sources\":[{\"type\":\"single\",\"resource\":\"minecraft:trims/entity/humanoid/coast\",\"sprite\":\"minecraft:trims/entity/humanoid/coast\"}]}";
        writeText("assets/minecraft/atlases/armor_trims.json", atlas);

        List<String> warnings = upgrade(37);

        assertThat(warnings).noneMatch(w -> w.contains("armor_trims.json"));
        assertThat(temp.resolve("assets/minecraft/atlases/armor_trims.json")).hasContent(atlas);
    }

    private void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
