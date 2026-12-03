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

/** 24w21a：core 的 blend 停用（仅非默认值告知）、三个核心程序退役、blit_screen 契约重写。 */
class IntermediateFormat34UpgradeTest {

    private static final String VANILLA = "assets/minecraft/";
    private static final String CUSTOM = "assets/custom_pack/";
    private static final String CORE = VANILLA + "shaders/core/";
    private static final String PROGRAM = VANILLA + "shaders/program/";

    @TempDir
    Path temp;

    @Test
    void keepsVanillaDefaultBlendWithoutWarning() throws IOException {
        writeMcmeta(33);
        writeText(CORE + "rendertype_text.json", "{\"blend\":{\"func\":\"add\",\"srcrgb\":\"srcalpha\",\"dstrgb\":\"1-srcalpha\"},"
                + "\"vertex\":\"rendertype_text.vsh\",\"fragment\":\"rendertype_text.fsh\"}");

        List<String> warnings = upgrade(34);

        // 值就是原版 59 个 core JSON 共用的那个，混合观感仍由渲染类型复现，告警只会制造噪音。
        assertThat(temp.resolve(CORE + "rendertype_text.json")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void warnsWhenBlendDiffersFromVanillaDefaultAndKeepsFile() throws IOException {
        writeMcmeta(33);
        writeText(CORE + "rendertype_text.json", "{\"blend\":{\"func\":\"add\",\"srcrgb\":\"one\",\"dstrgb\":\"zero\"}}");

        List<String> warnings = upgrade(34);

        // 多余字段不阻断加载，文件保留；但配置的混合因子彻底不再生效，必须告知。
        assertThat(temp.resolve(CORE + "rendertype_text.json")).exists();
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_text.json") && w.contains("no longer parsed")
                && w.contains("differs from the vanilla default"));
    }

    @Test
    void ignoresProgramBlendBecauseEffectInstanceStillParsesIt() throws IOException {
        writeMcmeta(33);
        writeText(PROGRAM + "blur.json", "{\"blend\":{\"func\":\"add\",\"srcrgb\":\"one\",\"dstrgb\":\"zero\"}}");

        List<String> warnings = upgrade(34);

        // 两条链分道：core 的 blend 死了，program 的还活着，不能一刀切。
        assertThat(temp.resolve(PROGRAM + "blur.json")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void deletesRetiredCoreProgramsAndNamesTheirSuccessors() throws IOException {
        writeMcmeta(33);
        writeText(CORE + "position_color_tex.json", "{}");
        writeText(CORE + "position_color_tex.vsh", "// vsh");
        writeText(CORE + "position_color_tex.fsh", "// fsh");
        writeText(CORE + "rendertype_armor_glint.json", "{}");
        writeText(CORE + "rendertype_glint_direct.fsh", "// fsh");

        List<String> warnings = upgrade(34);

        assertThat(temp.resolve(CORE + "position_color_tex.json")).doesNotExist();
        assertThat(temp.resolve(CORE + "position_color_tex.vsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "position_color_tex.fsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_armor_glint.json")).doesNotExist();
        assertThat(temp.resolve(CORE + "rendertype_glint_direct.fsh")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("position_color_tex.vsh") && w.contains("position_tex_color"));
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_armor_glint.json")
                && w.contains("rendertype_armor_entity_glint"));
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_glint_direct.fsh") && w.contains("rendertype_glint"));
    }

    @Test
    void deletesBlitScreenAndExplainsTheNewContract() throws IOException {
        writeMcmeta(33);
        writeText(CORE + "blit_screen.json", "{}");
        writeText(CORE + "blit_screen.vsh", "// old contract");
        writeText(CORE + "blit_screen.fsh", "// old contract");

        List<String> warnings = upgrade(34);

        assertThat(temp.resolve(CORE + "blit_screen.json")).doesNotExist();
        assertThat(temp.resolve(CORE + "blit_screen.vsh")).doesNotExist();
        assertThat(temp.resolve(CORE + "blit_screen.fsh")).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("blit_screen.vsh")
                && w.contains("normalized Position in 0..1"));
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeMcmeta(33);
        writeText(CUSTOM + "shaders/core/blit_screen.json", "{\"blend\":{\"srcrgb\":\"one\"}}");
        writeText(CUSTOM + "shaders/core/rendertype_armor_glint.fsh", "// custom");

        List<String> warnings = upgrade(34);

        // 原版的着色器入口一律走 withDefaultNamespace("shaders/core/...")，其它命名空间没有装载入口，不该被改也不该被误报。
        assertThat(temp.resolve(CUSTOM + "shaders/core/blit_screen.json")).exists();
        assertThat(temp.resolve(CUSTOM + "shaders/core/rendertype_armor_glint.fsh")).exists();
        assertThat(warnings).isEmpty();
    }

    @Test
    void leavesPackUntouchedWithoutShaderOverrides() throws IOException {
        writeMcmeta(33);
        writeText(VANILLA + "textures/gui/sprites/hud/hotbar.png", "png");

        List<String> warnings = upgrade(34);

        assertThat(warnings).isEmpty();
        assertThat(temp.resolve(VANILLA + "textures/gui/sprites/hud/hotbar.png")).exists();
    }

    private String readText(String relative) throws IOException {
        return new String(Files.readAllBytes(temp.resolve(relative)), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
