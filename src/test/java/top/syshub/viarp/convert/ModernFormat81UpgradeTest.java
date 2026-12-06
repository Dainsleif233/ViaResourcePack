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

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

/**
 * 格式 81.0（26.1-snapshot-7）：方块渲染层改由贴图像素推导，原版把玻璃、玻璃板、
 * 染色玻璃与红石粉模型的纹理钉成 {@code force_translucent}；旧包覆写要跟着钉住。
 */
class ModernFormat81UpgradeTest {

    private static final String GLASS = "assets/minecraft/models/block/glass.json";
    private static final String PANE = "assets/minecraft/models/block/red_stained_glass_pane_post.json";
    private static final String DUST = "assets/minecraft/models/block/redstone_dust_dot.json";

    @TempDir
    Path temp;

    @Test
    void pinsGlassModelTextures() throws IOException {
        writeModernMcmeta(80, 0);
        writeText(GLASS, "{\"parent\":\"minecraft:block/cube_all\","
                + "\"textures\":{\"particle\":\"minecraft:block/glass\",\"all\":\"minecraft:block/glass\"}}");

        upgrade(81, 0);

        Map<String, Object> textures = textures(GLASS);
        assertPinned(textures, "all", "minecraft:block/glass");
        // particle 不参与方块面渲染，原版也没有钉它。
        assertThat(textures.get("particle")).isEqualTo("minecraft:block/glass");
    }

    @Test
    void pinsPaneAndDustModels() throws IOException {
        writeModernMcmeta(80, 0);
        writeText(PANE, "{\"parent\":\"minecraft:block/template_glass_pane_post\","
                + "\"textures\":{\"edge\":\"minecraft:block/red_stained_glass_pane_top\","
                + "\"pane\":\"minecraft:block/red_stained_glass\"}}");
        writeText(DUST, "{\"textures\":{\"particle\":\"block/redstone_dust_dot\","
                + "\"line\":\"block/redstone_dust_dot\",\"overlay\":\"block/redstone_dust_overlay\"}}");

        upgrade(81, 0);

        Map<String, Object> pane = textures(PANE);
        assertPinned(pane, "edge", "minecraft:block/red_stained_glass_pane_top");
        assertPinned(pane, "pane", "minecraft:block/red_stained_glass");
        Map<String, Object> dust = textures(DUST);
        assertPinned(dust, "line", "block/redstone_dust_dot");
        assertPinned(dust, "overlay", "block/redstone_dust_overlay");
        assertThat(dust.get("particle")).isEqualTo("block/redstone_dust_dot");
    }

    @Test
    void keepsAuthorAdaptedEntries() throws IOException {
        writeModernMcmeta(80, 0);
        String adapted = "{\"textures\":{\"all\":{\"sprite\":\"block/glass\",\"force_translucent\":true}}}";
        writeText(GLASS, adapted);

        upgrade(81, 0);

        assertThat(readText(GLASS)).isEqualTo(adapted);
    }

    @Test
    void keepsSlotReferences() throws IOException {
        writeModernMcmeta(80, 0);
        writeText(GLASS, "{\"textures\":{\"pane\":\"block/glass\",\"all\":\"#pane\"}}");

        upgrade(81, 0);

        Map<String, Object> textures = textures(GLASS);
        assertPinned(textures, "pane", "block/glass");
        assertThat(textures.get("all")).isEqualTo("#pane");
    }

    @Test
    void ignoresUnpinnedModels() throws IOException {
        writeModernMcmeta(80, 0);
        String stone = "{\"textures\":{\"all\":\"block/stone\"}}";
        writeText("assets/minecraft/models/block/stone.json", stone);

        upgrade(81, 0);

        assertThat(readText("assets/minecraft/models/block/stone.json")).isEqualTo(stone);
    }

    @Test
    void ignoresOtherNamespaces() throws IOException {
        writeModernMcmeta(80, 0);
        String custom = "{\"textures\":{\"all\":\"mypack:block/glass\"}}";
        writeText("assets/mypack/models/block/glass.json", custom);

        upgrade(81, 0);

        assertThat(readText("assets/mypack/models/block/glass.json")).isEqualTo(custom);
    }

    @Test
    void copiesBannerBaseToTheNewSprite() throws IOException {
        writeModernMcmeta(80, 0);
        writeBytes("assets/minecraft/textures/entity/banner/base.png", new byte[] {1, 2, 3});

        upgrade(81, 0);

        // base.png 在 81.0 仍是图案底图，所以是复制而不是移动。
        assertThat(readBytes("assets/minecraft/textures/entity/banner/base.png")).containsExactly(1, 2, 3);
        assertThat(readBytes("assets/minecraft/textures/entity/banner/banner_base.png")).containsExactly(1, 2, 3);
    }

    @Test
    void copiesShieldBaseWithItsSidecar() throws IOException {
        writeModernMcmeta(80, 0);
        writeBytes("assets/minecraft/textures/entity/shield/base.png", new byte[] {4, 5});
        writeText("assets/minecraft/textures/entity/shield/base.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        upgrade(81, 0);

        assertThat(readBytes("assets/minecraft/textures/entity/shield/shield_base.png")).containsExactly(4, 5);
        assertThat(readText("assets/minecraft/textures/entity/shield/shield_base.png.mcmeta"))
                .isEqualTo("{\"texture\":{\"blur\":false}}");
    }

    @Test
    void keepsAnAdaptedBannerBase() throws IOException {
        writeModernMcmeta(80, 0);
        writeBytes("assets/minecraft/textures/entity/banner/base.png", new byte[] {1});
        writeBytes("assets/minecraft/textures/entity/banner/banner_base.png", new byte[] {9});

        List<String> warnings = upgrade(81, 0);

        assertThat(readBytes("assets/minecraft/textures/entity/banner/banner_base.png")).containsExactly(9);
        assertThat(warnings).noneMatch(w -> w.contains("banner"));
    }

    @Test
    void doesNothingWithoutModels() throws IOException {
        writeModernMcmeta(80, 0);

        List<String> warnings = upgrade(81, 0);

        assertThat(warnings).noneMatch(w -> w.contains("81.0"));
    }

    private static void assertPinned(Map<String, Object> textures, String key, String sprite) {
        Object value = textures.get(key);
        assertThat(value).isInstanceOf(Map.class);
        Map<?, ?> pinned = (Map<?, ?>) value;
        assertThat(pinned.get("sprite")).isEqualTo(sprite);
        assertThat(pinned.get("force_translucent")).isEqualTo(Boolean.TRUE);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> textures(String relative) throws IOException {
        Map<String, Object> root = Json.parseObject(readText(relative));
        return (Map<String, Object>) root.get("textures");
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

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    private byte[] readBytes(String relative) throws IOException {
        return Files.readAllBytes(temp.resolve(relative));
    }

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
