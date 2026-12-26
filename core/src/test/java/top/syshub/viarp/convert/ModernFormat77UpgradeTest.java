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
 * 格式 77.0（26.1 Snapshot 2）：原版实体贴图挪进实体子目录；兔子旧贴图因模型重建被删除。
 */
class ModernFormat77UpgradeTest {

    private static final String BAT = "assets/minecraft/textures/entity/bat.png";
    private static final String BAT_META = BAT + ".mcmeta";

    @TempDir
    Path temp;

    @Test
    void movesEntityTextureWithItsMetadata() throws IOException {
        writeModernMcmeta(76, 0);
        writeText(BAT, "bat-pixels");
        writeText(BAT_META, "{\"animation\":{\"frametime\":2}}");

        List<String> warnings = upgrade(77, 0);

        assertThat(readText("assets/minecraft/textures/entity/bat/bat.png")).isEqualTo("bat-pixels");
        assertThat(readText("assets/minecraft/textures/entity/bat/bat.png.mcmeta"))
                .isEqualTo("{\"animation\":{\"frametime\":2}}");
        assertThat(Files.exists(temp.resolve(BAT))).isFalse();
        assertThat(Files.exists(temp.resolve(BAT_META))).isFalse();
        assertThat(warnings).isEmpty();
    }

    @Test
    void movesVariantTextureThatIsOnlyKnownFromTheAssetList() throws IOException {
        writeModernMcmeta(76, 0);
        writeText("assets/minecraft/textures/entity/cat/all_black.png", "cat-pixels");

        upgrade(77, 0);

        assertThat(readText("assets/minecraft/textures/entity/cat/cat_all_black.png")).isEqualTo("cat-pixels");
        assertThat(Files.exists(temp.resolve("assets/minecraft/textures/entity/cat/all_black.png"))).isFalse();
    }

    @Test
    void movesNestedEntityTexture() throws IOException {
        writeModernMcmeta(76, 0);
        writeText("assets/minecraft/textures/entity/turtle/big_sea_turtle.png", "turtle-pixels");

        upgrade(77, 0);

        assertThat(readText("assets/minecraft/textures/entity/turtle/turtle.png")).isEqualTo("turtle-pixels");
        assertThat(Files.exists(temp.resolve("assets/minecraft/textures/entity/turtle/big_sea_turtle.png")))
                .isFalse();
    }

    @Test
    void keepsAnExistingTargetAndDropsTheLegacyFile() throws IOException {
        writeModernMcmeta(76, 0);
        writeText(BAT, "legacy-pixels");
        String adapted = "assets/minecraft/textures/entity/bat/bat.png";
        writeText(adapted, "author-pixels");

        List<String> warnings = upgrade(77, 0);

        assertThat(readText(adapted)).isEqualTo("author-pixels");
        assertThat(Files.exists(temp.resolve(BAT))).isFalse();
        assertThat(warnings).isEmpty();
    }

    @Test
    void deletesRebuiltRabbitTexture() throws IOException {
        writeModernMcmeta(76, 0);
        String rabbit = "assets/minecraft/textures/entity/rabbit/brown.png";
        writeText(rabbit, "rabbit-pixels");
        writeText(rabbit + ".mcmeta", "{\"animation\":{\"frametime\":1}}");

        List<String> warnings = upgrade(77, 0);

        assertThat(Files.exists(temp.resolve(rabbit))).isFalse();
        assertThat(Files.exists(temp.resolve(rabbit + ".mcmeta"))).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("rabbit") && w.contains("rebuilt"));
    }

    @Test
    void leavesCustomNamespacesAlone() throws IOException {
        writeModernMcmeta(76, 0);
        String custom = "assets/mypack/textures/entity/bat.png";
        writeText(custom, "custom-pixels");

        List<String> warnings = upgrade(77, 0);

        assertThat(readText(custom)).isEqualTo("custom-pixels");
        assertThat(warnings).isEmpty();
    }

    @Test
    void doesNothingWithoutLegacyTextures() throws IOException {
        writeModernMcmeta(76, 0);

        List<String> warnings = upgrade(77, 0);

        assertThat(warnings).isEmpty();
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

    private List<String> upgrade(int targetMajor, int targetMinor) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false),
                PackFormat.of(targetMajor, targetMinor), false);
    }
}
