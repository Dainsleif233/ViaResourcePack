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

/**
 * 格式 86.0（26.2-snapshot-3）：床从实体渲染器加特殊物品模型改成普通方块模型，
 * 旧的物品模型类型、单变体方块状态和占位模型都要清理。
 */
class ModernFormat86UpgradeTest {

    private static final String ITEMS = "assets/minecraft/items/";
    private static final String BLOCKSTATES = "assets/minecraft/blockstates/";
    private static final String MODELS = "assets/minecraft/models/";

    @TempDir
    Path temp;

    @Test
    void removesItemModelWithRemovedBedType() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(ITEMS + "red_bed.json", "{\"model\":{\"type\":\"minecraft:composite\",\"models\":["
                + "{\"type\":\"minecraft:special\",\"base\":\"minecraft:item/red_bed\","
                + "\"model\":{\"type\":\"minecraft:bed\",\"part\":\"head\",\"texture\":\"minecraft:red\"}}]}}");
        upgrade(86, 0);
        assertThat(temp.resolve(ITEMS + "red_bed.json")).doesNotExist();
    }

    @Test
    void keepsItemModelAlreadyUsingBlockModels() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(ITEMS + "red_bed.json", "{\"model\":{\"type\":\"minecraft:model\","
                + "\"model\":\"minecraft:block/red_bed_head\"}}");
        upgrade(86, 0);
        assertThat(temp.resolve(ITEMS + "red_bed.json")).exists();
    }

    @Test
    void removesSingleVariantBedBlockState() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(BLOCKSTATES + "red_bed.json", "{\"variants\":{\"\":{\"model\":\"minecraft:block/bed\"}}}");
        upgrade(86, 0);
        assertThat(temp.resolve(BLOCKSTATES + "red_bed.json")).doesNotExist();
    }

    @Test
    void keepsFacingPartBedBlockState() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(BLOCKSTATES + "red_bed.json", "{\"variants\":{\"facing=north,part=head\":"
                + "{\"model\":\"minecraft:block/red_bed_head\"}}}");
        upgrade(86, 0);
        assertThat(temp.resolve(BLOCKSTATES + "red_bed.json")).exists();
    }

    @Test
    void removesUnreferencedBedModels() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(MODELS + "item/red_bed.json", "{\"parent\":\"minecraft:item/template_bed\"}");
        writeText(MODELS + "item/template_bed.json", "{\"display\":{}}");
        writeText(MODELS + "block/bed.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        upgrade(86, 0);
        assertThat(temp.resolve(MODELS + "item/red_bed.json")).doesNotExist();
        assertThat(temp.resolve(MODELS + "item/template_bed.json")).doesNotExist();
        assertThat(temp.resolve(MODELS + "block/bed.json")).doesNotExist();
    }

    @Test
    void keepsBedModelStillReferenced() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(MODELS + "block/bed.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        writeText(BLOCKSTATES + "custom_bed.json", "{\"variants\":{\"\":{\"model\":\"minecraft:block/bed\"}}}");
        upgrade(86, 0);
        assertThat(temp.resolve(MODELS + "block/bed.json")).exists();
    }

    @Test
    void doesNotCountCandidateSelfReference() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(MODELS + "item/red_bed.json", "{\"parent\":\"minecraft:item/red_bed\"}");
        upgrade(86, 0);
        assertThat(temp.resolve(MODELS + "item/red_bed.json")).doesNotExist();
    }

    @Test
    void doesNotCountAnUnreadableCandidateAsItsOwnConsumer() throws IOException {
        writeModernMcmeta(85, 0);
        Path first = temp.resolve(MODELS + "item/white_bed.json");
        Files.createDirectories(first.getParent());
        Files.write(first, new byte[] {(byte) 0xc3, (byte) 0x28});
        writeText(MODELS + "item/red_bed.json", "{}");

        upgrade(86, 0);

        assertThat(first).doesNotExist();
        assertThat(temp.resolve(MODELS + "item/red_bed.json")).doesNotExist();
    }

    @Test
    void keepsModelsWhenReferenceScanHitsInvalidUtf8() throws IOException {
        writeModernMcmeta(85, 0);
        writeText(MODELS + "block/bed.json", "{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}");
        Path invalid = temp.resolve(BLOCKSTATES + "custom.json");
        Files.createDirectories(invalid.getParent());
        Files.write(invalid, new byte[] {(byte) 0xc3, (byte) 0x28});
        upgrade(86, 0);
        assertThat(temp.resolve(MODELS + "block/bed.json")).exists();
    }

    private void writeModernMcmeta(int major, int minor) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + major + ",\"min_format\":[" + major + "," + minor
                + "],\"max_format\":[" + major + "," + minor + "],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
