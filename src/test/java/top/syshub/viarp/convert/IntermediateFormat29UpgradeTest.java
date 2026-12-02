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

class IntermediateFormat29UpgradeTest {

    private static final String TEX = "assets/minecraft/textures/";
    private static final String SHADERS = "assets/minecraft/shaders/";

    @TempDir
    Path temp;

    @Test
    void splitsCreditsVignetteAndAllFourInworldGuiTexturesPreservingOriginals() throws IOException {
        writeMcmeta(28);
        byte[] vignette = {1, 2, 3};
        byte[] menuBg = {4, 5, 6};
        byte[] listBg = {7, 8, 9};
        byte[] header = {10, 11};
        byte[] footer = {12, 13};
        String vignetteMeta = "{\"texture\":{\"blur\":false}}";
        String headerMeta = "{\"texture\":{\"clamp\":true}}";

        writeBytes(TEX + "misc/vignette.png", vignette);
        writeText(TEX + "misc/vignette.png.mcmeta", vignetteMeta);
        writeBytes(TEX + "gui/menu_background.png", menuBg);
        writeBytes(TEX + "gui/menu_list_background.png", listBg);
        writeBytes(TEX + "gui/header_separator.png", header);
        writeText(TEX + "gui/header_separator.png.mcmeta", headerMeta);
        writeBytes(TEX + "gui/footer_separator.png", footer);

        List<String> warnings = upgrade(29);

        assertThat(warnings).isEmpty();
        assertThat(readBytes(TEX + "misc/vignette.png")).containsExactly(vignette);
        assertThat(readText(TEX + "misc/vignette.png.mcmeta")).isEqualTo(vignetteMeta);
        assertThat(readBytes(TEX + "misc/credits_vignette.png")).containsExactly(vignette);
        assertThat(readText(TEX + "misc/credits_vignette.png.mcmeta")).isEqualTo(vignetteMeta);

        assertThat(readBytes(TEX + "gui/menu_background.png")).containsExactly(menuBg);
        assertThat(readBytes(TEX + "gui/inworld_menu_background.png")).containsExactly(menuBg);
        assertThat(readBytes(TEX + "gui/menu_list_background.png")).containsExactly(listBg);
        assertThat(readBytes(TEX + "gui/inworld_menu_list_background.png")).containsExactly(listBg);
        assertThat(readBytes(TEX + "gui/header_separator.png")).containsExactly(header);
        assertThat(readBytes(TEX + "gui/inworld_header_separator.png")).containsExactly(header);
        assertThat(readText(TEX + "gui/inworld_header_separator.png.mcmeta")).isEqualTo(headerMeta);
        assertThat(readBytes(TEX + "gui/footer_separator.png")).containsExactly(footer);
        assertThat(readBytes(TEX + "gui/inworld_footer_separator.png")).containsExactly(footer);
    }

    @Test
    void splitsLegacySeparatorAndVignetteAcrossMultiStepUpgradeAndMcmetaOnlySource() throws IOException {
        writeMcmeta(15);
        byte[] header = {21, 22};
        writeBytes(TEX + "gui/header_separator.png", header);
        writeText(TEX + "misc/vignette.png.mcmeta", "{\"texture\":{\"blur\":false}}");

        List<String> warnings = upgrade(32);

        assertThat(warnings).isEmpty();
        assertThat(readBytes(TEX + "gui/inworld_header_separator.png")).containsExactly(header);
        assertThat(temp.resolve(TEX + "misc/credits_vignette.png")).doesNotExist();
        assertThat(readText(TEX + "misc/credits_vignette.png.mcmeta")).isEqualTo("{\"texture\":{\"blur\":false}}");
    }

    @Test
    void retainsExplicitTargetsWithoutOverwritingOrMixingSidecars() throws IOException {
        writeMcmeta(28);
        byte[] oldVignette = {1, 1};
        byte[] customCredits = {9, 9};
        byte[] oldMenu = {2, 2};
        byte[] customInworldMenu = {8, 8};

        writeBytes(TEX + "misc/vignette.png", oldVignette);
        writeText(TEX + "misc/vignette.png.mcmeta", "{\"texture\":{\"blur\":false}}");
        writeBytes(TEX + "misc/credits_vignette.png", customCredits);
        writeBytes(TEX + "gui/menu_background.png", oldMenu);
        writeBytes(TEX + "gui/inworld_menu_background.png", customInworldMenu);

        List<String> warnings = upgrade(29);

        assertThat(warnings).isEmpty();
        assertThat(readBytes(TEX + "misc/vignette.png")).containsExactly(oldVignette);
        assertThat(readBytes(TEX + "misc/credits_vignette.png")).containsExactly(customCredits);
        assertThat(temp.resolve(TEX + "misc/credits_vignette.png.mcmeta")).doesNotExist();
        assertThat(readBytes(TEX + "gui/inworld_menu_background.png")).containsExactly(customInworldMenu);
    }

    @Test
    void warnsAndPreservesWhenTargetPathIsBlockedByDirectory() throws IOException {
        writeMcmeta(28);
        byte[] menu = {4, 4};
        writeBytes(TEX + "gui/menu_background.png", menu);
        Files.createDirectories(temp.resolve(TEX + "gui/inworld_menu_background.png"));

        List<String> warnings = upgrade(29);

        assertThat(readBytes(TEX + "gui/menu_background.png")).containsExactly(menu);
        assertThat(Files.isDirectory(temp.resolve(TEX + "gui/inworld_menu_background.png"))).isTrue();
        assertThat(warnings).anyMatch(w -> w.contains("Format 29") && w.contains("blocked"));
    }

    @Test
    void ignoresCustomNamespacesAndRespectsSourceOverlay() throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":28,\"description\":\"test\"},"
                + "\"overlays\":{\"entries\":[{\"formats\":28,\"directory\":\"overlay\"}]}}");
        byte[] baseMenu = {1, 2};
        byte[] overlayMenu = {7, 8};
        byte[] customVignette = {3, 4};
        writeBytes(TEX + "gui/menu_background.png", baseMenu);
        writeBytes("overlay/" + TEX + "gui/menu_background.png", overlayMenu);
        writeBytes("assets/custom_pack/textures/misc/vignette.png", customVignette);

        List<String> warnings = upgrade(29);

        assertThat(warnings).isEmpty();
        assertThat(readBytes(TEX + "gui/inworld_menu_background.png")).containsExactly(overlayMenu);
        assertThat(temp.resolve("assets/custom_pack/textures/misc/credits_vignette.png")).doesNotExist();
    }

    @Test
    void skipsFormat29SplitWhenSourceAlreadyDeclaredAtFormat29() throws IOException {
        writeMcmeta(29);
        writeBytes(TEX + "gui/footer_separator.png", new byte[]{5, 5});

        List<String> warnings = upgrade(32);

        assertThat(warnings).isEmpty();
        assertThat(temp.resolve(TEX + "gui/inworld_footer_separator.png")).doesNotExist();
    }

    @Test
    void deletesBrokenActivePostEffectsReferencingRemovedBlurProgram() throws IOException {
        writeMcmeta(28);
        writeText(SHADERS + "post/blur.json",
                "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"blur\",\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        writeText(SHADERS + "post/entity_outline.json",
                "{\"targets\":[\"swap\",\"final\"],\"passes\":[{\"name\":\"minecraft:blur\",\"intarget\":\"swap\",\"outtarget\":\"final\"}]}");

        List<String> warnings = upgrade(29);

        assertThat(temp.resolve(SHADERS + "post/blur.json")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "post/entity_outline.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 29") && w.contains("post/blur.json") && w.contains("'blur'"));
        assertThat(warnings).anyMatch(w -> w.contains("Format 29") && w.contains("post/entity_outline.json") && w.contains("'blur'"));
    }

    @Test
    void deletesBrokenActivePostEffectAndItsDeadRetiredProgram() throws IOException {
        writeMcmeta(28);
        writeText(SHADERS + "post/spider.json",
                "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"bumpy\",\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        writeText(SHADERS + "program/bumpy.json", "{\"vertex\":\"bumpy\",\"fragment\":\"bumpy\"}");

        List<String> warnings = upgrade(29);

        assertThat(temp.resolve(SHADERS + "post/spider.json")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "program/bumpy.json")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("post/spider.json") && w.contains("bumpy") && w.contains("fails to load"));
        assertThat(warnings).anyMatch(w -> w.contains("program/bumpy.json") && w.contains("removed dead file"));
    }

    @Test
    void retainsSelfContainedCustomBlurProgramUsedByActivePostEffect() throws IOException {
        writeMcmeta(28);
        writeText(SHADERS + "post/blur.json",
                "{\"targets\":[\"swap\"],\"passes\":[{\"name\":\"blur\",\"intarget\":\"minecraft:main\",\"outtarget\":\"swap\"}]}");
        writeText(SHADERS + "program/blur.json", "{\"vertex\":\"sobel\",\"fragment\":\"blur\"}");
        writeText(SHADERS + "program/blur.fsh", "#version 150\nvoid main() {}\n");

        List<String> warnings = upgrade(29);

        assertThat(warnings).isEmpty();
        assertThat(temp.resolve(SHADERS + "post/blur.json")).exists();
        assertThat(temp.resolve(SHADERS + "program/blur.json")).exists();
        assertThat(temp.resolve(SHADERS + "program/blur.fsh")).exists();
    }

    @Test
    void deletesOrphanedBlurProgramAndRetiredEffectsWhileIgnoringCustomNamespace() throws IOException {
        writeMcmeta(28);
        writeText(SHADERS + "program/blur.json", "{\"vertex\":\"sobel\",\"fragment\":\"blur\"}");
        writeText(SHADERS + "program/blur.fsh", "#version 150\nvoid main() {}\n");
        writeText(SHADERS + "post/antialias.json", "{\"targets\":[],\"passes\":[{\"name\":\"antialias\"}]}");
        writeText(SHADERS + "program/antialias.fsh", "#version 150\nvoid main() {}\n");
        writeText("assets/custom_pack/shaders/program/blur.fsh", "#version 150\nvoid main() {}\n");
        writeText("assets/custom_pack/shaders/post/blur.json", "{\"targets\":[],\"passes\":[{\"name\":\"blur\"}]}");

        List<String> warnings = upgrade(29);

        assertThat(temp.resolve(SHADERS + "program/blur.json")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "program/blur.fsh")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "post/antialias.json")).doesNotExist();
        assertThat(temp.resolve(SHADERS + "program/antialias.fsh")).doesNotExist();
        assertThat(temp.resolve("assets/custom_pack/shaders/program/blur.fsh")).exists();
        assertThat(temp.resolve("assets/custom_pack/shaders/post/blur.json")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("program/blur.json") && w.contains("box_blur"));
        assertThat(warnings).anyMatch(w -> w.contains("program/blur.fsh") && w.contains("box_blur"));
        assertThat(warnings).anyMatch(w -> w.contains("post/antialias.json") && w.contains("GameRenderer.EFFECTS"));
        assertThat(warnings).anyMatch(w -> w.contains("program/antialias.fsh") && w.contains("no surviving program references this"));
        assertThat(warnings).noneMatch(w -> w.contains("custom_pack"));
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

    private String readText(String relative) throws IOException {
        return new String(readBytes(relative), StandardCharsets.UTF_8);
    }

    private byte[] readBytes(String relative) throws IOException {
        return Files.readAllBytes(temp.resolve(relative));
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
