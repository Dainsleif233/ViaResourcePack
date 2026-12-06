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

class ModernFormat97UpgradeTest {

    private static final String ITEMS = "assets/minecraft/items/";
    private static final String MODELS = "assets/minecraft/models/item/";
    private static final String TEXTURES = "assets/minecraft/textures/item/";
    private static final String LANG = "assets/minecraft/lang/en_us.json";

    @TempDir
    Path temp;

    @Test
    void renamesJungleExplorerMapWithItsModelTextureAndLanguageKey() throws IOException {
        writeModernMcmeta(96);
        writeText(ITEMS + "jungle_explorer_map.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/jungle_explorer_map\"}}");
        writeText(MODELS + "jungle_explorer_map.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/jungle_temple_map\"}}");
        writeBytes(TEXTURES + "jungle_temple_map.png", new byte[] {1, 2, 3});
        writeText(TEXTURES + "jungle_temple_map.png.mcmeta", "{\"animation\":{\"frametime\":2}}");
        writeText(LANG, "{\"item.minecraft.jungle_explorer_map\":\"Jungle Explorer Map\"}");

        List<String> warnings = upgrade(97);

        assertThat(readText(ITEMS + "jungle_pyramid_map.json"))
                .contains("minecraft:item/jungle_pyramid_map");
        assertThat(readText(MODELS + "jungle_pyramid_map.json"))
                .contains("minecraft:item/jungle_pyramid_map");
        assertThat(temp.resolve(TEXTURES + "jungle_pyramid_map.png")).exists();
        assertThat(temp.resolve(TEXTURES + "jungle_pyramid_map.png.mcmeta")).exists();
        assertThat(readText(LANG))
                .contains("item.minecraft.jungle_pyramid_map")
                .contains("Jungle Explorer Map");
        assertThat(warnings).noneMatch(w -> w.contains("jungle_"));
    }

    @Test
    void renamesOceanMapWithoutTouchingItsUnchangedTexture() throws IOException {
        writeModernMcmeta(96);
        writeText(ITEMS + "ocean_explorer_map.json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/ocean_explorer_map\"}}");
        writeText(MODELS + "ocean_explorer_map.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ocean_monument_map\"}}");

        List<String> warnings = upgrade(97);

        assertThat(readText(ITEMS + "ocean_monument_map.json"))
                .contains("minecraft:item/ocean_monument_map");
        assertThat(readText(MODELS + "ocean_monument_map.json"))
                .contains("minecraft:item/ocean_monument_map");
        assertThat(temp.resolve(TEXTURES + "ocean_monument_map.png")).doesNotExist();
        assertThat(warnings).noneMatch(w -> w.contains("ocean_"));
    }

    @Test
    void keepsLegacyModelWhenTheDestinationAlreadyExists() throws IOException {
        writeModernMcmeta(96);
        writeText(MODELS + "ocean_explorer_map.json",
                "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ocean_monument_map\"}}");
        String adapted = "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"minecraft:item/ocean_monument_map\"},\"display\":{}}";
        writeText(MODELS + "ocean_monument_map.json", adapted);

        List<String> warnings = upgrade(97);

        assertThat(readText(MODELS + "ocean_monument_map.json")).isEqualTo(adapted);
        assertThat(warnings).anyMatch(w -> w.contains("Retained legacy resource")
                && w.contains("models/item/ocean_monument_map.json"));
    }

    @Test
    void leavesPackWithoutMapsUnchanged() throws IOException {
        writeModernMcmeta(96);

        List<String> warnings = upgrade(97);

        assertThat(temp.resolve("assets")).doesNotExist();
        assertThat(warnings).noneMatch(w -> w.contains("97.0"));
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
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
