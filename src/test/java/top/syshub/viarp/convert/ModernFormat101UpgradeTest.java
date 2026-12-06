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

import top.syshub.viarp.convert.modern.ModernPackUpgrades;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class ModernFormat101UpgradeTest {

    @TempDir
    Path temp;

    /**
     * 101.0 仍高于当前客户端目标（PackFormatHistory.LAST_CLIENT_TARGET 为 97.1），
     * 格式链不会把它走到，所以直接对工作副本执行该节点的规则。
     */
    @Test
    void rewritesCubeTopParentAndFillsBottom() throws IOException {
        writeText("assets/minecraft/models/block/jukebox.json",
                "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"top\":\"minecraft:block/jukebox_top\","
                        + "\"side\":\"minecraft:block/jukebox_side\"}}");
        writeText("assets/mypack/models/block/bare.json", "{\"parent\":\"block/cube_top\"}");
        writeText("assets/minecraft/models/block/already.json",
                "{\"parent\":\"minecraft:block/cube_bottom_top\",\"textures\":{\"bottom\":\"#side\"}}");

        List<String> warnings = apply(101);

        Map<String, Object> jukebox = Json.parseObject(readText("assets/minecraft/models/block/jukebox.json"));
        assertThat(JsonAccess.string(jukebox, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        Map<String, Object> jukeboxTextures = JsonAccess.object(jukebox, "textures");
        assertThat(jukeboxTextures).containsEntry("bottom", "minecraft:block/jukebox_side");
        assertThat(jukeboxTextures).containsEntry("top", "minecraft:block/jukebox_top");
        assertThat(jukeboxTextures).containsEntry("side", "minecraft:block/jukebox_side");

        Map<String, Object> bare = Json.parseObject(readText("assets/mypack/models/block/bare.json"));
        assertThat(JsonAccess.string(bare, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        assertThat(JsonAccess.object(bare, "textures")).containsEntry("bottom", "#side");

        Map<String, Object> already = Json.parseObject(readText("assets/minecraft/models/block/already.json"));
        assertThat(JsonAccess.string(already, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        assertThat(JsonAccess.object(already, "textures")).containsOnlyKeys("bottom");
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsTemplateParentWhenPackProvidesIt() throws IOException {
        writeText("assets/minecraft/models/block/cube_top.json",
                "{\"parent\":\"block/cube\",\"textures\":{\"up\":\"#top\",\"down\":\"#side\"}}");
        writeText("assets/minecraft/models/block/jukebox.json",
                "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"top\":\"minecraft:block/jukebox_top\","
                        + "\"side\":\"minecraft:block/jukebox_side\"}}");

        List<String> warnings = apply(101);

        Map<String, Object> jukebox = Json.parseObject(readText("assets/minecraft/models/block/jukebox.json"));
        assertThat(JsonAccess.string(jukebox, "parent", "")).isEqualTo("minecraft:block/cube_top");
        assertThat(JsonAccess.object(jukebox, "textures")).doesNotContainKey("bottom");
        assertThat(warnings).isEmpty();
    }

    @Test
    void warnsWhenBottomConflictsWithSide() throws IOException {
        writeText("assets/minecraft/models/block/conflict.json",
                "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"side\":\"#all\","
                        + "\"bottom\":\"minecraft:block/dirt\"}}");
        writeText("assets/minecraft/models/block/agrees.json",
                "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"side\":\"#all\",\"bottom\":\"#all\"}}");

        List<String> warnings = apply(101);

        Map<String, Object> conflict = Json.parseObject(readText("assets/minecraft/models/block/conflict.json"));
        assertThat(JsonAccess.string(conflict, "parent", "")).isEqualTo("minecraft:block/cube_bottom_top");
        assertThat(JsonAccess.object(conflict, "textures")).containsEntry("bottom", "minecraft:block/dirt");
        assertThat(warnings).anyMatch(w -> w.contains("101.0") && w.contains("conflict.json"));
        assertThat(warnings).noneMatch(w -> w.contains("agrees.json"));
    }

    @Test
    void onlyAppliesAtThe101Node() throws IOException {
        writeText("assets/minecraft/models/block/jukebox.json",
                "{\"parent\":\"minecraft:block/cube_top\",\"textures\":{\"side\":\"minecraft:block/jukebox_side\"}}");

        List<String> warnings = apply(100);

        Map<String, Object> jukebox = Json.parseObject(readText("assets/minecraft/models/block/jukebox.json"));
        assertThat(JsonAccess.string(jukebox, "parent", "")).isEqualTo("minecraft:block/cube_top");
        assertThat(warnings).isEmpty();
    }

    @Test
    void isQuietWhenNothingReferencesTheTemplate() throws IOException {
        writeText("assets/minecraft/models/block/stone.json",
                "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"minecraft:block/stone\"}}");

        List<String> warnings = apply(101);

        assertThat(warnings).isEmpty();
        Map<String, Object> stone = Json.parseObject(readText("assets/minecraft/models/block/stone.json"));
        assertThat(JsonAccess.string(stone, "parent", "")).isEqualTo("block/cube_all");
    }

    private List<String> apply(int major) throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        ModernPackUpgrades.apply(PackFormat.of(major, 0), workspace);
        return workspace.warnings();
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }
}
