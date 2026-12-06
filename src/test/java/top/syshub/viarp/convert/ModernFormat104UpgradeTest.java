package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.convert.modern.ModernPackUpgrades;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

/**
 * 104.0：terrain 顶点解码改读第二个纹素，云雾采样加 CLOUDS_IN_FOG 守卫；
 * 语言键 menu.custom_options* 与 menu.custom_screen_info* 只接受原版包。
 * 97.1 是当前客户端目标上限，这里直接进入 104.0 节点验证规则。
 */
class ModernFormat104UpgradeTest {

    private static final String VSH = "assets/minecraft/shaders/core/terrain.vsh";
    private static final String FSH = "assets/minecraft/shaders/core/terrain.fsh";
    private static final String LANG = "assets/minecraft/lang/en_us.json";

    @TempDir
    Path temp;

    @Test
    void migratesTheVanillaTerrainVertexShaderExactly() throws IOException {
        writeText(VSH, vanilla("terrain-103.0.vsh"));

        List<String> warnings = upgrade();

        assertThat(readText(VSH)).isEqualTo(vanilla("terrain-104.0.vsh"));
        assertThat(warnings).isEmpty();
    }

    @Test
    void migratesTheVanillaTerrainFragmentShaderExactly() throws IOException {
        writeText(FSH, vanilla("terrain-103.0.fsh"));

        List<String> warnings = upgrade();

        assertThat(readText(FSH)).isEqualTo(vanilla("terrain-104.0.fsh"));
        assertThat(warnings).isEmpty();
    }

    @Test
    void keepsAnAlreadyMigratedVertexShader() throws IOException {
        String adapted = vanilla("terrain-104.0.vsh");
        writeText(VSH, adapted);

        List<String> warnings = upgrade();

        assertThat(readText(VSH)).isEqualTo(adapted);
        assertThat(warnings).isEmpty();
    }

    @Test
    void warnsAboutACustomVertexDecode() throws IOException {
        String modified = vanilla("terrain-103.0.vsh").replace(
                "int bakedQuadIndex = ((int(colorPacked) << 8) & 0xFF00) | ((posPacked >> 24) & 0xFF);",
                "int bakedQuadIndex = int(packedData1.w);");
        writeText(VSH, modified);

        List<String> warnings = upgrade();

        assertThat(readText(VSH)).isEqualTo(modified);
        assertThat(warnings).anyMatch(w -> w.contains("Format 104 [" + VSH + "]"));
    }

    @Test
    void warnsAboutAPartialCloudGuard() throws IOException {
        String modified = vanilla("terrain-103.0.fsh").replace(
                "    return mix(skyColor, cloudColor.rgb / (cloudColor.a > 0.0 ? cloudColor.a : 1.0), cloudColor.a * cloudsBehind);\n",
                "");
        writeText(FSH, modified);

        List<String> warnings = upgrade();

        assertThat(readText(FSH)).isEqualTo(modified);
        assertThat(warnings).anyMatch(w -> w.contains("Format 104 [" + FSH + "]"));
    }

    @Test
    void preservesCrlfLineEndings() throws IOException {
        writeText(VSH, vanilla("terrain-103.0.vsh").replace("\n", "\r\n"));

        upgrade();

        assertThat(readText(VSH)).isEqualTo(vanilla("terrain-104.0.vsh").replace("\n", "\r\n"));
    }

    @Test
    void removesProtectedLanguageKeys() throws IOException {
        writeText(LANG, "{\n"
                + "  \"menu.custom_options.title\": \"Custom\",\n"
                + "  \"menu.custom_options_extra\": \"Extra\",\n"
                + "  \"menu.custom_screen_info.credits\": \"Credits\",\n"
                + "  \"menu.custom\": \"Keep\"\n"
                + "}\n");

        List<String> warnings = upgrade();

        String migrated = readText(LANG);
        assertThat(migrated)
                .doesNotContain("menu.custom_options")
                .doesNotContain("menu.custom_screen_info")
                .contains("menu.custom");
        assertThat(Json.parseObject(migrated)).containsEntry("menu.custom", "Keep");
        assertThat(warnings).anyMatch(w -> w.contains("Format 104 [" + LANG + "]"));
    }

    @Test
    void keepsLanguageFilesWithoutProtectedKeys() throws IOException {
        String text = "{\n  \"menu.custom\": \"Keep\"\n}\n";
        writeText(LANG, text);

        List<String> warnings = upgrade();

        assertThat(readText(LANG)).isEqualTo(text);
        assertThat(warnings).isEmpty();
    }

    @Test
    void ignoresLanguageFilesInOtherNamespaces() throws IOException {
        String file = "assets/mypack/lang/en_us.json";
        String text = "{\n  \"menu.custom_options.title\": \"Custom\"\n}\n";
        writeText(file, text);

        List<String> warnings = upgrade();

        assertThat(readText(file)).isEqualTo(text);
        assertThat(warnings).isEmpty();
    }

    @Test
    void doesNothingWithoutFiles() throws IOException {
        List<String> warnings = upgrade();

        assertThat(warnings).isEmpty();
    }

    private String vanilla(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/terrain/" + name)) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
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
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        ModernPackUpgrades.apply(PackFormat.of(104, 0), workspace);
        return workspace.warnings();
    }
}
