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
 * 格式 68.0（25w36a）的着色器变化：两套已无程序入口的 lightmap 阶段被删除，
 * terrain.vsh 的 lightmap 采样改为半纹素偏移（纹素中心）。
 */
class ModernFormat68UpgradeTest {

    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String TERRAIN = CORE + "terrain.vsh";
    private static final String OLD_SAMPLE = "clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))";
    private static final String NEW_SAMPLE = "clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))";

    @TempDir
    Path temp;

    @Test
    void removesDeadLightmapStages() throws IOException {
        writeModernMcmeta(67, 0);
        for (String name : new String[] {"position_color_lightmap", "position_color_tex_lightmap"}) {
            writeText(CORE + name + ".vsh", "#version 150\nvoid main() {}\n");
            writeText(CORE + name + ".fsh", "#version 150\nvoid main() {}\n");
        }

        List<String> warnings = upgrade(68, 0);

        for (String name : new String[] {"position_color_lightmap", "position_color_tex_lightmap"}) {
            assertThat(temp.resolve(CORE + name + ".vsh")).doesNotExist();
            assertThat(temp.resolve(CORE + name + ".fsh")).doesNotExist();
            assertThat(warnings).anyMatch(w -> w.contains("Format 68 [" + CORE + name + ".vsh]"));
        }
    }

    @Test
    void rewritesTerrainLightmapSampleToTexelCenters() throws IOException {
        writeModernMcmeta(67, 0);
        writeText(TERRAIN, "#version 150\n"
                + "vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
                + "    return texture(lightMap, " + OLD_SAMPLE + ");\n"
                + "}\n");

        List<String> warnings = upgrade(68, 0);

        String migrated = Files.readString(temp.resolve(TERRAIN));
        assertThat(migrated).contains(NEW_SAMPLE);
        assertThat(migrated).doesNotContain(OLD_SAMPLE);
        assertThat(warnings).anyMatch(w -> w.contains("Format 68 [" + TERRAIN + "]") && w.contains("texel centers"));
    }

    @Test
    void keepsAlreadyAdaptedTerrainQuiet() throws IOException {
        writeModernMcmeta(67, 0);
        String adapted = "#version 150\n// " + NEW_SAMPLE + "\n";
        writeText(TERRAIN, adapted);

        List<String> warnings = upgrade(68, 0);

        assertThat(Files.readString(temp.resolve(TERRAIN))).isEqualTo(adapted);
        assertThat(warnings).noneMatch(w -> w.contains(TERRAIN));
    }

    @Test
    void warnsWhenTerrainLightmapExpressionDiffers() throws IOException {
        writeModernMcmeta(67, 0);
        String custom = "#version 150\n"
                + "vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
                + "    return texture(lightMap, clamp(uv / 512.0, vec2(0.0), vec2(1.0)));\n"
                + "}\n";
        writeText(TERRAIN, custom);

        List<String> warnings = upgrade(68, 0);

        // 数学已被作者改写：不替换，只提示核对。
        assertThat(Files.readString(temp.resolve(TERRAIN))).isEqualTo(custom);
        assertThat(warnings).anyMatch(w -> w.contains("Format 68 [" + TERRAIN + "]")
                && w.contains("no longer uses the vanilla expression"));
    }

    @Test
    void ignoresCustomNamespaceShaders() throws IOException {
        writeModernMcmeta(67, 0);
        writeText("assets/mypack/shaders/core/position_color_lightmap.vsh", "#version 150\n");
        writeText("assets/mypack/shaders/core/terrain.vsh", "#version 150\n" + OLD_SAMPLE + "\n");

        List<String> warnings = upgrade(68, 0);

        // 原版只从 assets/minecraft/ 装载 core 阶段。
        assertThat(temp.resolve("assets/mypack/shaders/core/position_color_lightmap.vsh")).exists();
        assertThat(warnings).noneMatch(w -> w.contains("Format 68"));
    }

    @Test
    void leavesPackWithoutShadersQuiet() throws IOException {
        writeModernMcmeta(67, 0);

        List<String> warnings = upgrade(68, 0);

        assertThat(warnings).noneMatch(w -> w.contains("Format 68"));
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
