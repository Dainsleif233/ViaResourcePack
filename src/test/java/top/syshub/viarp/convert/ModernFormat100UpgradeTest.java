package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.convert.modern.ModernPackUpgrades;
import top.syshub.viarp.pack.PackFormat;

class ModernFormat100UpgradeTest {

    private static final String GUI = "assets/minecraft/textures/gui/sprites/";
    private static final String PARTICLES = "assets/minecraft/particles/";

    @TempDir
    Path temp;

    /**
     * 100.0 仍高于当前客户端目标（PackFormatHistory.LAST_CLIENT_TARGET 为 97.1），
     * 格式链不会把它走到，所以直接对工作副本执行该节点的规则。
     */
    @Test
    void removesRetiredGuiSpritesAndParticleDefinition() throws IOException {
        writeText(GUI + "friends/loading.png", "png");
        writeText(GUI + "friends/loading.png.mcmeta", "{}");
        writeText(GUI + "friends/remove.png", "png");
        writeText(GUI + "pause_menu/social_interactions.png", "png");
        writeText(GUI + "toast/social_interactions.png", "png");
        writeText(GUI + "friends/button.png.mcmeta", "{}");
        writeText(GUI + "friends/background.png", "png");
        writeText(PARTICLES + "item_snowball.json", "{\"textures\":[\"item/snowball\"]}");
        writeText(PARTICLES + "freezing.json", "{\"textures\":[\"freezing\"]}");

        List<String> warnings = apply(100);

        assertThat(exists(GUI + "friends/loading.png")).isFalse();
        assertThat(exists(GUI + "friends/loading.png.mcmeta")).isFalse();
        assertThat(exists(GUI + "friends/remove.png")).isFalse();
        assertThat(exists(GUI + "pause_menu/social_interactions.png")).isFalse();
        assertThat(exists(GUI + "toast/social_interactions.png")).isFalse();
        assertThat(exists(GUI + "friends/button.png.mcmeta")).isTrue();
        assertThat(exists(GUI + "friends/background.png")).isTrue();
        assertThat(exists(PARTICLES + "item_snowball.json")).isFalse();
        assertThat(exists(PARTICLES + "freezing.json")).isTrue();
        assertThat(warnings).anyMatch(w -> w.startsWith("Format 100 [") && w.contains("friends/loading.png]"));
        assertThat(warnings).anyMatch(w -> w.contains("item_snowball.json]"));
        assertThat(warnings).noneMatch(w -> w.contains("button.png"));
    }

    @Test
    void keepsGuiSpritesTheTargetStillUses() throws IOException {
        writeText(GUI + "friends/button.png", "png");
        writeText(GUI + "friends/button.png.mcmeta", "{}");
        writeText(GUI + "widget/loading.png", "png");
        writeText(GUI + "widget/loading.png.mcmeta", "{}");

        List<String> warnings = apply(100);

        assertThat(exists(GUI + "friends/button.png.mcmeta")).isTrue();
        assertThat(exists(GUI + "widget/loading.png.mcmeta")).isTrue();
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesCustomNamespacesAlone() throws IOException {
        writeText("assets/mypack/particles/item_snowball.json", "{\"textures\":[\"item/snowball\"]}");
        writeText("assets/mypack/textures/gui/sprites/friends/loading.png", "png");

        List<String> warnings = apply(100);

        assertThat(exists("assets/mypack/particles/item_snowball.json")).isTrue();
        assertThat(exists("assets/mypack/textures/gui/sprites/friends/loading.png")).isTrue();
        assertThat(warnings).isEmpty();
    }

    @Test
    void onlyAppliesAtThe100Node() throws IOException {
        writeText(GUI + "friends/remove.png", "png");
        writeText(PARTICLES + "item_snowball.json", "{\"textures\":[\"item/snowball\"]}");

        List<String> warnings = apply(99);

        assertThat(exists(GUI + "friends/remove.png")).isTrue();
        assertThat(exists(PARTICLES + "item_snowball.json")).isTrue();
        assertThat(warnings).isEmpty();
    }

    @Test
    void isQuietWhenNothingIsRetired() throws IOException {
        writeText("assets/minecraft/lang/en_us.json", "{}");

        List<String> warnings = apply(100);

        assertThat(warnings).isEmpty();
    }

    private List<String> apply(int major) throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        ModernPackUpgrades.apply(PackFormat.of(major, 0), workspace);
        return workspace.warnings();
    }

    private boolean exists(String relative) {
        return Files.exists(temp.resolve(relative));
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }
}
