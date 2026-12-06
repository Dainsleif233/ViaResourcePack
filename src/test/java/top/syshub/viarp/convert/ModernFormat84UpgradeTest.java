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
 * 84.0 删除了 core/rendertype_translucent_moving_block（移动方块改用 core/block）：
 * 旧覆写没有消费者，必须删除；不能改名成 core/block 去扩大效果。
 */
class ModernFormat84UpgradeTest {

    private static final String MINECRAFT = "assets/minecraft/";
    private static final String VSH = MINECRAFT + "shaders/core/rendertype_translucent_moving_block.vsh";
    private static final String FSH = MINECRAFT + "shaders/core/rendertype_translucent_moving_block.fsh";
    private static final String BLOCK_VSH = MINECRAFT + "shaders/core/block.vsh";

    @TempDir
    Path temp;

    @Test
    void removesStagesRemovedFromVanilla() throws IOException {
        writeText(VSH, "void main() {}\n");
        writeText(FSH, "void main() {}\n");

        List<String> warnings = upgrade();

        assertThat(exists(VSH)).isFalse();
        assertThat(exists(FSH)).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains(VSH) && w.contains("removed unreachable legacy stage"));
        assertThat(warnings).anyMatch(w -> w.contains(FSH) && w.contains("removed unreachable legacy stage"));
    }

    @Test
    void removesQuietlyWhenIdenticalToAuthorsBlockStage() throws IOException {
        writeText(VSH, "// author shader\n");
        writeText(BLOCK_VSH, "// author shader\n");

        List<String> warnings = upgrade();

        assertThat(exists(VSH)).isFalse();
        assertThat(exists(BLOCK_VSH)).isTrue();
        assertThat(warnings).noneMatch(w -> w.contains("84.0"));
    }

    @Test
    void warnsAndKeepsBlockStageWhenItDiffers() throws IOException {
        writeText(VSH, "// moving\n");
        writeText(BLOCK_VSH, "// block\n");

        List<String> warnings = upgrade();

        assertThat(exists(VSH)).isFalse();
        assertThat(readText(BLOCK_VSH)).isEqualTo("// block\n");
        assertThat(warnings).anyMatch(w -> w.contains(VSH) && w.contains("removed unreachable legacy stage"));
    }

    @Test
    void keepsStagesInOtherNamespaces() throws IOException {
        String custom = "assets/mypack/shaders/core/rendertype_translucent_moving_block.vsh";
        writeText(custom, "void main() {}\n");

        List<String> warnings = upgrade();

        assertThat(exists(custom)).isTrue();
        assertThat(warnings).noneMatch(w -> w.contains("84.0"));
    }

    @Test
    void isQuietWhenNothingWasOverridden() throws IOException {
        writeText(BLOCK_VSH, "void main() {}\n");

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("84.0"));
    }

    @Test
    void warnsWhenPackJsonStillReferencesRemovedStage() throws IOException {
        String effect = MINECRAFT + "post_effect/custom.json";
        writeText(effect, "{\"passes\":[{\"vertex_shader\":\"minecraft:core/rendertype_translucent_moving_block\"}]}");

        List<String> warnings = upgrade();

        assertThat(readText(effect)).contains("rendertype_translucent_moving_block");
        assertThat(warnings).anyMatch(w -> w.contains(effect) && w.contains("cannot be rewritten equivalently"));
    }

    @Test
    void isIdempotent() throws IOException {
        writeText(VSH, "void main() {}\n");
        upgrade();

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("84.0"));
    }

    private boolean exists(String relative) {
        return Files.exists(temp.resolve(relative));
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
        writeText("pack.mcmeta", "{\"pack\":{\"min_format\":[83,0],\"max_format\":[83,0],\"description\":\"test\"}}");
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(84, 0), false);
    }
}
