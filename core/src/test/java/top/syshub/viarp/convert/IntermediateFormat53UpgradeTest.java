package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat53UpgradeTest {

    private static final String MC = "assets/minecraft/";

    @TempDir
    Path temp;

    @Test
    void renamesSheepFurToWool() throws IOException {
        writeMcmeta(52);
        writeText(MC + "textures/entity/sheep/sheep_fur.png", "old-fur");
        writeText(MC + "textures/entity/sheep/sheep_fur.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(53);

        assertThat(readText(MC + "textures/entity/sheep/sheep_wool.png")).isEqualTo("old-fur");
        assertThat(readText(MC + "textures/entity/sheep/sheep_wool.png.mcmeta")).contains("blur");
        assertThat(Files.exists(temp.resolve(MC + "textures/entity/sheep/sheep_fur.png"))).isFalse();
        assertThat(Files.exists(temp.resolve(MC + "textures/entity/sheep/sheep_fur.png.mcmeta"))).isFalse();
    }

    @Test
    void removesSheepFurWhenTheWoolTextureAlreadyExists() throws IOException {
        writeMcmeta(52);
        writeText(MC + "textures/entity/sheep/sheep_fur.png", "old-fur");
        writeText(MC + "textures/entity/sheep/sheep_wool.png", "author-wool");

        List<String> warnings = upgrade(53);

        assertThat(readText(MC + "textures/entity/sheep/sheep_wool.png")).isEqualTo("author-wool");
        assertThat(Files.exists(temp.resolve(MC + "textures/entity/sheep/sheep_fur.png"))).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("sheep_fur.png") && w.contains("obsolete texture pair removed"));
    }

    @Test
    void leavesCustomNamespaceSheepTextureAlone() throws IOException {
        writeMcmeta(52);
        writeText("assets/custom_pack/textures/entity/sheep/sheep_fur.png", "custom-fur");

        upgrade(53);

        assertThat(readText("assets/custom_pack/textures/entity/sheep/sheep_fur.png")).isEqualTo("custom-fur");
        assertThat(Files.exists(temp.resolve("assets/custom_pack/textures/entity/sheep/sheep_wool.png"))).isFalse();
    }

    @Test
    void copiesTheBlockLeafLitterTextureToTheItemPath() throws IOException {
        writeMcmeta(52);
        writeText(MC + "textures/block/leaf_litter.png", "author-litter");
        writeText(MC + "textures/block/leaf_litter.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        List<String> warnings = upgrade(53);

        assertThat(readText(MC + "textures/item/leaf_litter.png")).isEqualTo("author-litter");
        assertThat(readText(MC + "textures/item/leaf_litter.png.mcmeta")).contains("blur");
        assertThat(readText(MC + "textures/block/leaf_litter.png")).isEqualTo("author-litter");
        assertThat(warnings).anyMatch(w -> w.contains("item/leaf_litter"));
    }

    @Test
    void skipsTheLeafLitterCopyWhenTheItemModelIsOverridden() throws IOException {
        writeMcmeta(52);
        writeText(MC + "textures/block/leaf_litter.png", "author-litter");
        writeText(MC + "models/item/leaf_litter.json", "{\"parent\":\"minecraft:block/leaf_litter\"}");

        upgrade(53);

        assertThat(Files.exists(temp.resolve(MC + "textures/item/leaf_litter.png"))).isFalse();
    }

    @Test
    void skipsTheLeafLitterCopyWhenTheItemTextureExists() throws IOException {
        writeMcmeta(52);
        writeText(MC + "textures/block/leaf_litter.png", "author-litter");
        writeText(MC + "textures/item/leaf_litter.png", "author-item");

        upgrade(53);

        assertThat(readText(MC + "textures/item/leaf_litter.png")).isEqualTo("author-item");
    }

    @Test
    void rebuildsTheSpawnEggTemplateAndTheItemsEntries() throws IOException {
        writeMcmeta(52);
        writePng(MC + "textures/item/spawn_egg.png", 16, 16);
        writePng(MC + "textures/item/spawn_egg_overlay.png", 16, 16);

        upgrade(53);

        assertThat(Files.exists(temp.resolve(MC + "models/item/template_spawn_egg.json"))).isTrue();
        String cow = readText(MC + "items/cow_spawn_egg.json");
        assertThat(cow).contains("minecraft:item/template_spawn_egg");
        assertThat(cow).contains("minecraft:constant");
        assertThat(Files.exists(temp.resolve(MC + "items/allay_spawn_egg.json"))).isTrue();
    }

    @Test
    void keepsSpawnEggsUntouchedWithoutBothTextures() throws IOException {
        writeMcmeta(52);
        writePng(MC + "textures/item/spawn_egg.png", 16, 16);

        List<String> warnings = upgrade(53);

        assertThat(Files.exists(temp.resolve(MC + "models/item/template_spawn_egg.json"))).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("requires two case-exact"));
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
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes.toByteArray());
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
