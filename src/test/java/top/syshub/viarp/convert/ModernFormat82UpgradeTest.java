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
 * 格式 82.0（26.1-snapshot-10）的 lightmap include 改名：smooth_lighting.glsl 改名
 * sample_lightmap.glsl，函数 minecraft_sample_lightmap 改名 sample_lightmap。
 */
class ModernFormat82UpgradeTest {

    private static final String SHADERS = "assets/minecraft/shaders/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String OLD_INCLUDE = INCLUDE + "smooth_lighting.glsl";
    private static final String NEW_INCLUDE = INCLUDE + "sample_lightmap.glsl";
    private static final String BLOCK_VSH = SHADERS + "core/block.vsh";
    private static final String CRUMBLING_VSH = SHADERS + "core/rendertype_crumbling.vsh";
    private static final String CRUMBLING_FSH = SHADERS + "core/rendertype_crumbling.fsh";

    private static final String OLD_INCLUDE_TEXT = "#version 330\n"
            + "\n"
            + "vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
            + "    return texture(lightMap, vec2(0.0));\n"
            + "}\n";

    private static final String OLD_BLOCK_VSH = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:smooth_lighting.glsl>\n"
            + "\n"
            + "in ivec2 UV2;\n"
            + "\n"
            + "void main() {\n"
            + "    vec4 light = minecraft_sample_lightmap(Sampler2, UV2);\n"
            + "}\n";

    @TempDir
    Path temp;

    @Test
    void rewritesIncludeAndFunctionInVanillaNamespaceOverride() throws IOException {
        writeModernMcmeta(81, 1);
        writeText(BLOCK_VSH, OLD_BLOCK_VSH);

        List<String> warnings = upgrade(82, 0);

        String migrated = Files.readString(temp.resolve(BLOCK_VSH));
        assertThat(migrated).contains("#moj_import <minecraft:sample_lightmap.glsl>");
        assertThat(migrated).contains("vec4 light = sample_lightmap(Sampler2, UV2);");
        assertThat(migrated).doesNotContain("smooth_lighting").doesNotContain("minecraft_sample_lightmap");
        assertThat(warnings).noneMatch(w -> w.contains("Format 82"));
    }

    @Test
    void rewritesQuotedImportForm() throws IOException {
        writeModernMcmeta(81, 1);
        writeText(BLOCK_VSH, "#version 330\n#moj_import \"minecraft:smooth_lighting.glsl\"\nvoid main() {}\n");

        upgrade(82, 0);

        assertThat(Files.readString(temp.resolve(BLOCK_VSH)))
                .contains("#moj_import \"minecraft:sample_lightmap.glsl\"");
    }

    @Test
    void renamesOnlyWholeIdentifiers() throws IOException {
        writeModernMcmeta(81, 1);
        String text = "#version 330\n"
                + "vec4 mysample_lightmap(sampler2D s, ivec2 uv) { return vec4(0.0); }\n"
                + "vec4 minecraft_sample_lightmap_extra = vec4(1.0);\n"
                + "void main() { vec4 a = mysample_lightmap(Sampler2, UV2); }\n";
        writeText(BLOCK_VSH, text);

        upgrade(82, 0);

        assertThat(Files.readString(temp.resolve(BLOCK_VSH))).isEqualTo(text);
    }

    @Test
    void renamesPackShippedInclude() throws IOException {
        writeModernMcmeta(81, 1);
        writeText(OLD_INCLUDE, OLD_INCLUDE_TEXT);

        upgrade(82, 0);

        assertThat(temp.resolve(OLD_INCLUDE)).doesNotExist();
        assertThat(Files.readString(temp.resolve(NEW_INCLUDE))).contains("vec4 sample_lightmap(");
    }

    @Test
    void deletesOldIncludeWhenTheAuthorAlreadyShipsTheNewOne() throws IOException {
        writeModernMcmeta(81, 1);
        writeText(OLD_INCLUDE, OLD_INCLUDE_TEXT);
        String adapted = "#version 330\nvec4 sample_lightmap(sampler2D s, ivec2 uv) { return vec4(0.0); }\n";
        writeText(NEW_INCLUDE, adapted);

        List<String> warnings = upgrade(82, 0);

        assertThat(temp.resolve(OLD_INCLUDE)).doesNotExist();
        assertThat(Files.readString(temp.resolve(NEW_INCLUDE))).isEqualTo(adapted);
        assertThat(warnings).anyMatch(w -> w.contains("Format 82 [" + OLD_INCLUDE + "]")
                && w.contains("already ships sample_lightmap.glsl"));
    }

    @Test
    void stripsUnmatchedTexCoord2Declaration() throws IOException {
        writeModernMcmeta(81, 1);
        String text = "#version 330\n"
                + "in vec2 texCoord0;\n"
                + "in vec2 texCoord2;\n"
                + "out vec4 fragColor;\n"
                + "void main() { fragColor = vec4(texCoord0, 0.0, 1.0); }\n";
        writeText(CRUMBLING_FSH, text);

        upgrade(82, 0);

        assertThat(Files.readString(temp.resolve(CRUMBLING_FSH)))
                .contains("in vec2 texCoord0;").doesNotContain("texCoord2");
    }

    @Test
    void keepsTexCoord2WhenThePackShipsThePairedVertexStage() throws IOException {
        writeModernMcmeta(81, 1);
        String vsh = "#version 330\nout vec2 texCoord2;\nvoid main() { texCoord2 = vec2(0.0); }\n";
        String fsh = "#version 330\nin vec2 texCoord2;\nout vec4 fragColor;\nvoid main() { fragColor = vec4(texCoord2, 0.0, 1.0); }\n";
        writeText(CRUMBLING_VSH, vsh);
        writeText(CRUMBLING_FSH, fsh);

        List<String> warnings = upgrade(82, 0);

        assertThat(Files.readString(temp.resolve(CRUMBLING_FSH))).isEqualTo(fsh);
        assertThat(warnings).noneMatch(w -> w.contains("Format 82"));
    }

    @Test
    void warnsWhenTexCoord2IsActuallyUsed() throws IOException {
        writeModernMcmeta(81, 1);
        String fsh = "#version 330\nin vec2 texCoord2;\nout vec4 fragColor;\nvoid main() { fragColor = vec4(texCoord2, 0.0, 1.0); }\n";
        writeText(CRUMBLING_FSH, fsh);

        List<String> warnings = upgrade(82, 0);

        assertThat(Files.readString(temp.resolve(CRUMBLING_FSH))).isEqualTo(fsh);
        assertThat(warnings).anyMatch(w -> w.contains("Format 82 [" + CRUMBLING_FSH + "]")
                && w.contains("uses it"));
    }

    @Test
    void rewritesReferencesInsideCustomNamespaceShaders() throws IOException {
        writeModernMcmeta(81, 1);
        String custom = "assets/mypack/shaders/core/custom.vsh";
        writeText(custom, OLD_BLOCK_VSH);

        upgrade(82, 0);

        String migrated = Files.readString(temp.resolve(custom));
        assertThat(migrated).contains("minecraft:sample_lightmap.glsl").contains("sample_lightmap(Sampler2");
    }

    @Test
    void leavesAuthorOwnIncludeAlone() throws IOException {
        writeModernMcmeta(81, 1);
        String custom = "assets/mypack/shaders/include/custom.glsl";
        String text = "#version 330\n#moj_import <mypack:smooth_lighting.glsl>\nvoid main() {}\n";
        writeText(custom, text);

        upgrade(82, 0);

        assertThat(Files.readString(temp.resolve(custom))).isEqualTo(text);
    }

    @Test
    void leavesPackWithoutShaderOverridesQuiet() throws IOException {
        writeModernMcmeta(81, 1);

        List<String> warnings = upgrade(82, 0);

        assertThat(warnings).noneMatch(w -> w.contains("Format 82"));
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