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

class IntermediateFormat44UpgradeTest {

    private static final String ITEM_MODELS = "assets/minecraft/models/item/";
    private static final String ITEM_TEXTURES = "assets/minecraft/textures/item/";
    private static final String EQUIPMENT = "assets/minecraft/equipment/";
    private static final String OLD_EQUIPMENT = "assets/minecraft/models/equipment/";

    @TempDir
    Path temp;

    @Test
    void movesBrokenElytraTextureAndModelToTheNewName() throws IOException {
        writeMcmeta(43);
        writeBytes(ITEM_TEXTURES + "broken_elytra.png", new byte[] { 1, 2, 3 });
        writeText(ITEM_TEXTURES + "broken_elytra.png.mcmeta", "{\"texture\":{\"blur\":true}}");
        writeText(ITEM_MODELS + "broken_elytra.json", "{\"parent\":\"item/generated\"}");

        upgrade(44);

        assertThat(temp.resolve(ITEM_TEXTURES + "elytra_broken.png")).exists();
        assertThat(temp.resolve(ITEM_TEXTURES + "elytra_broken.png.mcmeta")).exists();
        assertThat(temp.resolve(ITEM_MODELS + "elytra_broken.json")).exists();
        assertThat(temp.resolve(ITEM_TEXTURES + "broken_elytra.png")).doesNotExist();
        assertThat(temp.resolve(ITEM_TEXTURES + "broken_elytra.png.mcmeta")).doesNotExist();
        assertThat(temp.resolve(ITEM_MODELS + "broken_elytra.json")).doesNotExist();
    }

    @Test
    void removesBrokenElytraSourceWhenTheModernTargetExists() throws IOException {
        writeMcmeta(43);
        writeBytes(ITEM_TEXTURES + "broken_elytra.png", new byte[] { 1, 2, 3 });
        writeBytes(ITEM_TEXTURES + "elytra_broken.png", new byte[] { 9, 9, 9 });

        List<String> warnings = upgrade(44);

        assertThat(temp.resolve(ITEM_TEXTURES + "elytra_broken.png")).exists();
        assertThat(temp.resolve(ITEM_TEXTURES + "broken_elytra.png")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("broken_elytra.png") && w.contains("already exists"));
    }

    @Test
    void stripsBuiltinEntityParentButKeepsDisplay() throws IOException {
        writeMcmeta(43);
        writeText(ITEM_MODELS + "chest.json",
                "{\"parent\":\"builtin/entity\",\"textures\":{\"particle\":\"block/oak_planks\"},"
                        + "\"display\":{\"gui\":{\"rotation\":[30,45,0]}}}");

        List<String> warnings = upgrade(44);

        String text = readText(ITEM_MODELS + "chest.json");
        assertThat(text).doesNotContain("builtin/entity");
        assertThat(text).contains("block/oak_planks");
        assertThat(text).contains("gui");
        assertThat(warnings).anyMatch(w -> w.contains("chest.json") && w.contains("builtin/entity"));
    }

    @Test
    void keepsBuiltinGeneratedParent() throws IOException {
        writeMcmeta(43);
        String content = "{\"parent\":\"builtin/generated\"}";
        writeText(ITEM_MODELS + "generated.json", content);

        upgrade(44);

        assertThat(readText(ITEM_MODELS + "generated.json")).isEqualTo(content);
    }

    @Test
    void movesEquipmentDefinitionIntoTheEquipmentDirectory() throws IOException {
        writeMcmeta(43);
        writeText(OLD_EQUIPMENT + "leather.json",
                "{\"layers\":{\"humanoid\":[{\"texture\":\"minecraft:leather\"}]}}");

        upgrade(44);

        assertThat(temp.resolve(EQUIPMENT + "leather.json")).exists();
        assertThat(temp.resolve(OLD_EQUIPMENT + "leather.json")).doesNotExist();
    }

    @Test
    void removesEquipmentSourceWhenTheModernDefinitionExists() throws IOException {
        writeMcmeta(43);
        String modern = "{\"layers\":{\"humanoid\":[{\"texture\":\"custom:leather\"}]}}";
        writeText(OLD_EQUIPMENT + "leather.json",
                "{\"layers\":{\"humanoid\":[{\"texture\":\"minecraft:leather\"}]}}");
        writeText(EQUIPMENT + "leather.json", modern);

        List<String> warnings = upgrade(44);

        assertThat(readText(EQUIPMENT + "leather.json")).isEqualTo(modern);
        assertThat(temp.resolve(OLD_EQUIPMENT + "leather.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("leather.json") && w.contains("already exists"));
    }

    @Test
    void renamesDarkerTrimModelAndItsOverridesReferences() throws IOException {
        writeMcmeta(43);
        writeText(ITEM_MODELS + "iron_boots_iron_darker_trim.json",
                "{\"parent\":\"item/generated\",\"textures\":{\"layer1\":\"minecraft:trims/items/boots_trim_iron_darker\"}}");
        writeText(ITEM_MODELS + "iron_boots.json",
                "{\"parent\":\"item/generated\",\"overrides\":[{\"predicate\":{\"trim_type\":0.02},"
                        + "\"model\":\"minecraft:item/iron_boots_iron_darker_trim\"}]}");

        upgrade(44);

        assertThat(temp.resolve(ITEM_MODELS + "iron_boots_iron_trim.json")).exists();
        assertThat(temp.resolve(ITEM_MODELS + "iron_boots_iron_darker_trim.json")).doesNotExist();
        assertThat(readText(ITEM_MODELS + "iron_boots.json")).contains("minecraft:item/iron_boots_iron_trim");
    }

    @Test
    void removesDarkerTrimModelWhenTheModernNameExists() throws IOException {
        writeMcmeta(43);
        writeText(ITEM_MODELS + "iron_boots_iron_darker_trim.json", "{\"parent\":\"item/generated\"}");
        String modern = "{\"parent\":\"item/generated\",\"textures\":{\"layer1\":\"custom:trim\"}}";
        writeText(ITEM_MODELS + "iron_boots_iron_trim.json", modern);

        List<String> warnings = upgrade(44);

        assertThat(readText(ITEM_MODELS + "iron_boots_iron_trim.json")).isEqualTo(modern);
        assertThat(temp.resolve(ITEM_MODELS + "iron_boots_iron_darker_trim.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("iron_boots_iron_darker_trim.json") && w.contains("already exists"));
    }

    @Test
    void writesItemsEntrypointForAPlainModel() throws IOException {
        writeMcmeta(43);
        writeText(ITEM_MODELS + "stone.json", "{\"parent\":\"block/stone\"}");

        upgrade(44);

        assertThat(readText("assets/minecraft/items/stone.json")).contains("minecraft:item/stone");
    }

    @Test
    void keepsAuthorItemsDefinition() throws IOException {
        writeMcmeta(43);
        String author = "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"custom:item/stone\"}}";
        writeText("assets/minecraft/items/stone.json", author);
        writeText(ITEM_MODELS + "stone.json", "{\"parent\":\"block/stone\"}");

        upgrade(44);

        assertThat(readText("assets/minecraft/items/stone.json")).isEqualTo(author);
    }

    @Test
    void namesLegacyPredicatesForASpecialEntrypoint() throws IOException {
        writeMcmeta(43);
        writeText(ITEM_MODELS + "crossbow.json",
                "{\"parent\":\"item/generated\",\"overrides\":["
                        + "{\"predicate\":{\"pulling\":1},\"model\":\"item/crossbow_pulling_0\"},"
                        + "{\"predicate\":{\"charged\":1},\"model\":\"item/crossbow_arrow\"}]}");

        List<String> warnings = upgrade(44);

        assertThat(warnings).anyMatch(w -> w.contains("crossbow.json") && w.contains("pulling")
                && w.contains("charged") && w.contains("condition/select"));
    }

    @Test
    void leavesCustomNamespaceGeometryAlone() throws IOException {
        writeMcmeta(43);
        String content = "{\"parent\":\"custom:block/thing\"}";
        writeText("assets/custom_pack/models/item/thing.json", content);

        upgrade(44);

        assertThat(readText("assets/custom_pack/models/item/thing.json")).isEqualTo(content);
        assertThat(temp.resolve("assets/custom_pack/items/thing.json")).doesNotExist();
    }

    private String readText(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
