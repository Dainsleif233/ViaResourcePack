package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

/**
 * 格式 76.0（26.1 Snapshot 1）：lightmap 的 uniform 块与 main() 整体重写。
 */
class ModernFormat76UpgradeTest {

    private static final String LIGHTMAP = "assets/minecraft/shaders/core/lightmap.fsh";

    @TempDir
    Path temp;

    @Test
    void replacesTheVanillaLightmap() throws IOException {
        writeModernMcmeta(75, 0);
        writeText(LIGHTMAP, vanilla("lightmap-75.0.fsh"));

        List<String> warnings = upgrade(76, 0);

        assertThat(readText(LIGHTMAP)).isEqualTo(vanilla("lightmap-76.0.fsh"));
        assertThat(warnings).noneMatch(w -> w.contains("lightmap"));
    }

    @Test
    void removesAuthorModifiedLightmap() throws IOException {
        writeModernMcmeta(75, 0);
        String modified = vanilla("lightmap-75.0.fsh").replace("fragColor = vec4(color, 1.0);",
                "fragColor = vec4(color * 1.1, 1.0);");
        writeText(LIGHTMAP, modified);

        List<String> warnings = upgrade(76, 0);

        assertThat(temp.resolve(LIGHTMAP)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("removed lightmap shader"));
    }

    @Test
    void leavesAnAdaptedLightmap() throws IOException {
        writeModernMcmeta(75, 0);
        String adapted = vanilla("lightmap-76.0.fsh");
        writeText(LIGHTMAP, adapted);

        List<String> warnings = upgrade(76, 0);

        assertThat(readText(LIGHTMAP)).isEqualTo(adapted);
        assertThat(warnings).noneMatch(w -> w.contains("lightmap"));
    }

    @Test
    void preservesCrlfLineEndings() throws IOException {
        writeModernMcmeta(75, 0);
        writeText(LIGHTMAP, vanilla("lightmap-75.0.fsh").replace("\n", "\r\n"));

        upgrade(76, 0);

        assertThat(readText(LIGHTMAP)).isEqualTo(vanilla("lightmap-76.0.fsh").replace("\n", "\r\n"));
    }

    @Test
    void ignoresCommentsWhenComparing() throws IOException {
        writeModernMcmeta(75, 0);
        writeText(LIGHTMAP, vanilla("lightmap-75.0.fsh").replace("void main() {", "// author note\nvoid main() {"));

        List<String> warnings = upgrade(76, 0);

        assertThat(readText(LIGHTMAP)).isEqualTo(vanilla("lightmap-76.0.fsh"));
        assertThat(warnings).noneMatch(w -> w.contains("lightmap"));
    }

    @Test
    void ignoresOtherNamespaces() throws IOException {
        writeModernMcmeta(75, 0);
        String custom = "assets/mypack/shaders/core/lightmap.fsh";
        writeText(custom, vanilla("lightmap-75.0.fsh"));

        List<String> warnings = upgrade(76, 0);

        assertThat(readText(custom)).isEqualTo(vanilla("lightmap-75.0.fsh"));
        assertThat(warnings).noneMatch(w -> w.contains("lightmap"));
    }

    @Test
    void doesNothingWithoutTheShader() throws IOException {
        writeModernMcmeta(75, 0);

        List<String> warnings = upgrade(76, 0);

        assertThat(warnings).noneMatch(w -> w.contains("lightmap"));
    }

    private String vanilla(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/lightmap/" + name)) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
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
