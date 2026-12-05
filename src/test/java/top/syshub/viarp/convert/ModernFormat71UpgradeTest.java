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
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

/**
 * 71.0 用 mipmap_strategy 取代 darkened_cutout_mipmap：旧布尔值要等价映射，
 * 非法的新旧值要清掉，否则会让该纹理的 metadata 解析失败。
 */
class ModernFormat71UpgradeTest {

    private static final String MINECRAFT = "assets/minecraft/";

    @TempDir
    Path temp;

    @Test
    void mapsDarkenedCutoutTrueToDarkCutout() throws IOException {
        String file = MINECRAFT + "textures/block/leaves.png.mcmeta";
        writeText(file, "{\"texture\":{\"blur\":true,\"clamp\":true,\"darkened_cutout_mipmap\":true},"
                + "\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade();

        Map<String, Object> texture = texture(file);
        assertThat(JsonAccess.string(texture, "mipmap_strategy", "")).isEqualTo("dark_cutout");
        assertThat(texture).doesNotContainKey("darkened_cutout_mipmap");
        assertThat(texture.get("blur")).isEqualTo(true);
        assertThat(texture.get("clamp")).isEqualTo(true);
        Map<String, Object> root = Json.parseObject(readText(file));
        assertThat(JsonAccess.object(root, "animation")).containsEntry("frametime", 2L);
        assertThat(warnings).noneMatch(w -> w.contains("71.0"));
    }

    @Test
    void mapsExplicitFalseToAutoAndWarns() throws IOException {
        String file = MINECRAFT + "textures/block/glass.png.mcmeta";
        writeText(file, "{\"texture\":{\"darkened_cutout_mipmap\":false}}");

        List<String> warnings = upgrade();

        Map<String, Object> texture = texture(file);
        assertThat(JsonAccess.string(texture, "mipmap_strategy", "")).isEqualTo("auto");
        assertThat(texture).doesNotContainKey("darkened_cutout_mipmap");
        assertThat(warnings).anyMatch(w -> w.contains(file) && w.contains("auto"));
    }

    @Test
    void dropsInvalidLegacyValueWithWarning() throws IOException {
        String file = MINECRAFT + "textures/block/flower.png.mcmeta";
        writeText(file, "{\"texture\":{\"darkened_cutout_mipmap\":\"true\"}}");

        List<String> warnings = upgrade();

        Map<String, Object> texture = texture(file);
        assertThat(texture).doesNotContainKey("darkened_cutout_mipmap");
        assertThat(texture).doesNotContainKey("mipmap_strategy");
        assertThat(warnings).anyMatch(w -> w.contains(file) && w.contains("dropped invalid"));
    }

    @Test
    void keepsExistingStrategyWhenConflicting() throws IOException {
        String file = MINECRAFT + "textures/block/conflict.png.mcmeta";
        writeText(file, "{\"texture\":{\"darkened_cutout_mipmap\":true,\"mipmap_strategy\":\"mean\"}}");

        List<String> warnings = upgrade();

        Map<String, Object> texture = texture(file);
        assertThat(JsonAccess.string(texture, "mipmap_strategy", "")).isEqualTo("mean");
        assertThat(texture).doesNotContainKey("darkened_cutout_mipmap");
        assertThat(warnings).anyMatch(w -> w.contains(file) && w.contains("conflicts"));
    }

    @Test
    void removesLegacyWhenStrategyMatches() throws IOException {
        String file = MINECRAFT + "textures/block/same.png.mcmeta";
        writeText(file, "{\"texture\":{\"darkened_cutout_mipmap\":true,\"mipmap_strategy\":\"dark_cutout\"}}");

        List<String> warnings = upgrade();

        assertThat(JsonAccess.string(texture(file), "mipmap_strategy", "")).isEqualTo("dark_cutout");
        assertThat(texture(file)).doesNotContainKey("darkened_cutout_mipmap");
        assertThat(warnings).noneMatch(w -> w.contains("71.0"));
    }

    @Test
    void removesInvalidStrategy() throws IOException {
        String file = MINECRAFT + "textures/block/invalid.png.mcmeta";
        writeText(file, "{\"texture\":{\"blur\":true,\"mipmap_strategy\":\"fancy\"}}");

        List<String> warnings = upgrade();

        Map<String, Object> texture = texture(file);
        assertThat(texture).doesNotContainKey("mipmap_strategy");
        assertThat(texture.get("blur")).isEqualTo(true);
        assertThat(warnings).anyMatch(w -> w.contains(file) && w.contains("removed invalid"));
    }

    @Test
    void leavesUnrelatedFilesAlone() throws IOException {
        String model = MINECRAFT + "models/block/not_a_texture.json";
        writeText(model, "{\"texture\":{\"darkened_cutout_mipmap\":true}}");
        String clean = MINECRAFT + "textures/block/clean.png.mcmeta";
        writeText(clean, "{\"texture\":{\"blur\":false}}");
        String other = MINECRAFT + "sounds/odd.png.mcmeta";
        writeText(other, "{\"texture\":{\"darkened_cutout_mipmap\":true}}");

        upgrade();

        assertThat(readText(model)).isEqualTo("{\"texture\":{\"darkened_cutout_mipmap\":true}}");
        assertThat(readText(clean)).isEqualTo("{\"texture\":{\"blur\":false}}");
        assertThat(readText(other)).isEqualTo("{\"texture\":{\"darkened_cutout_mipmap\":true}}");
    }

    @Test
    void migratesOtherNamespaces() throws IOException {
        String file = "assets/custompack/textures/block/custom.png.mcmeta";
        writeText(file, "{\"texture\":{\"darkened_cutout_mipmap\":true}}");

        upgrade();

        assertThat(JsonAccess.string(texture(file), "mipmap_strategy", "")).isEqualTo("dark_cutout");
    }

    @Test
    void isIdempotent() throws IOException {
        String file = MINECRAFT + "textures/block/repeat.png.mcmeta";
        writeText(file, "{\"texture\":{\"darkened_cutout_mipmap\":true}}");
        upgrade();
        String once = readText(file);

        writeMcmeta(70);
        upgrade();

        assertThat(readText(file)).isEqualTo(once);
    }

    @Test
    void retainsUnreadableJson() throws IOException {
        String file = MINECRAFT + "textures/block/broken.png.mcmeta";
        writeText(file, "{\"texture\":{\"darkened_cutout_mipmap\":true}");

        List<String> warnings = upgrade();

        assertThat(readText(file)).isEqualTo("{\"texture\":{\"darkened_cutout_mipmap\":true}");
        assertThat(warnings).anyMatch(w -> w.contains(file) && w.contains("retaining raw text"));
    }

    private Map<String, Object> texture(String relative) throws IOException {
        return JsonAccess.object(Json.parseObject(readText(relative)), "texture");
    }

    private void writeMcmeta(int format) throws IOException {
        // 65.0 起 pack_format 不再是现代格式的声明来源，必须写 min_format/max_format。
        writeText("pack.mcmeta", "{\"pack\":{\"min_format\":[" + format + ",0],\"max_format\":["
                + format + ",0],\"description\":\"test\"}}");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private List<String> upgrade() throws IOException {
        writeMcmeta(70);
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(71, 0), false);
    }
}
