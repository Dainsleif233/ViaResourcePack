package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

class ClassicFormat15UpgradeTest {

    private static final String CREDITS = "assets/minecraft/texts/credits.json";
    private static final String SIZES = "assets/minecraft/font/glyph_sizes.bin";
    private static final String PAGE_00 = "assets/minecraft/textures/font/unicode_page_00.png";
    private static final String PAGE_01 = "assets/minecraft/textures/font/unicode_page_01.png";

    @TempDir
    Path temp;

    @Test
    void migratesLegacyCreditsJsonFromTitlesToDisciplines() throws IOException {
        String legacyJson = "[\n"
                + "  {\n"
                + "    \"section\": \"MOJANG STUDIOS\",\n"
                + "    \"titles\": [\n"
                + "      {\n"
                + "        \"title\": \"Chief Executive Officer\",\n"
                + "        \"names\": [\n"
                + "          \"Jonas Mårtensson\"\n"
                + "        ]\n"
                + "      }\n"
                + "    ]\n"
                + "  }\n"
                + "]";
        writeText(CREDITS, legacyJson);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(CREDITS));

        String resultText = Files.readString(temp.resolve(CREDITS), StandardCharsets.UTF_8);
        Object parsed = Json.parse(resultText);
        assertThat(parsed).isInstanceOf(List.class);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sections = (List<Map<String, Object>>) parsed;
        assertThat(sections).hasSize(1);

        Map<String, Object> section = sections.get(0);
        assertThat(section.get("section")).isEqualTo("MOJANG STUDIOS");
        assertThat(section).doesNotContainKey("titles");
        assertThat(section).containsKey("disciplines");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> disciplines = (List<Map<String, Object>>) section.get("disciplines");
        assertThat(disciplines).hasSize(1);

        Map<String, Object> disc = disciplines.get(0);
        assertThat(disc.get("discipline")).isEqualTo("");
        assertThat(disc).containsKey("titles");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> titles = (List<Map<String, Object>>) disc.get("titles");
        assertThat(titles).hasSize(1);
        assertThat(titles.get(0).get("title")).isEqualTo("Chief Executive Officer");

        @SuppressWarnings("unchecked")
        List<String> names = (List<String>) titles.get(0).get("names");
        assertThat(names).containsExactly("Jonas Mårtensson");
    }

    @Test
    void keepsAlreadyMigratedCreditsJsonUntouched() throws IOException {
        String modernJson = "[\n"
                + "  {\n"
                + "    \"section\": \"MOJANG STUDIOS\",\n"
                + "    \"disciplines\": [\n"
                + "      {\n"
                + "        \"discipline\": \"EXECUTIVE\",\n"
                + "        \"titles\": [\n"
                + "          {\n"
                + "            \"title\": \"Chief Executive Officer\",\n"
                + "            \"names\": [\n"
                + "              \"Jonas Mårtensson\"\n"
                + "            ]\n"
                + "          }\n"
                + "        ]\n"
                + "      }\n"
                + "    ]\n"
                + "  }\n"
                + "]";
        writeText(CREDITS, modernJson);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(CREDITS));
        String resultText = Files.readString(temp.resolve(CREDITS), StandardCharsets.UTF_8);
        assertThat(resultText).contains("\"discipline\": \"EXECUTIVE\"");
    }

    @Test
    void retainsMalformedCreditsJsonAndEmitsWarning() throws IOException {
        writeText(CREDITS, "{\"invalid\": \"root\"}");

        List<String> warnings = upgrade();

        assertThat(warnings).anyMatch(w -> w.contains(CREDITS) && w.contains("not an array"));
        assertThat(Files.readString(temp.resolve(CREDITS), StandardCharsets.UTF_8)).isEqualTo("{\"invalid\": \"root\"}");
    }

    @Test
    void deletesUnicodeInputsAfterProviderConversion() throws IOException {
        writeUnicodeInputs(-1);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("font/default.json"));
        assertThat(Files.exists(temp.resolve(SIZES))).isFalse();
        assertThat(Files.exists(temp.resolve(PAGE_00))).isFalse();
        assertThat(Files.exists(temp.resolve(PAGE_01))).isFalse();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> providers = fontProviders("assets/minecraft/font/default.json");
        assertThat(providers).hasSize(1);
        assertThat(providers.get(0).get("type")).isEqualTo("unihex");
        String hexFile = (String) providers.get(0).get("hex_file");
        assertThat(hexFile).startsWith("viarp:font/migration/legacy_unicode/");
        assertThat(Files.exists(temp.resolve("assets/viarp/font/migration/legacy_unicode/"
                + hexFile.substring(hexFile.lastIndexOf('/') + 1)))).isTrue();
    }

    @Test
    void keepsPagesReferencedBySurvivingBitmapProviders() throws IOException {
        writeUnicodeInputs(-1);
        writeText("assets/minecraft/font/default.json", "{\n"
                + "  \"providers\": [\n"
                + "    {\"type\": \"bitmap\", \"file\": \"minecraft:font/unicode_page_00.png\", \"height\": 8, \"ascent\": 7},\n"
                + "    {\"type\": \"legacy_unicode\", \"sizes\": \"minecraft:font/glyph_sizes.bin\", \"template\": \"minecraft:font/unicode_page_%s.png\"}\n"
                + "  ]\n"
                + "}\n");

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("font/default.json"));
        assertThat(Files.exists(temp.resolve(SIZES))).isFalse();
        assertThat(Files.exists(temp.resolve(PAGE_00))).isTrue();
        assertThat(Files.exists(temp.resolve(PAGE_01))).isFalse();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> providers = fontProviders("assets/minecraft/font/default.json");
        assertThat(providers).hasSize(2);
        assertThat(providers.get(0).get("type")).isEqualTo("bitmap");
        assertThat(providers.get(1).get("type")).isEqualTo("unihex");
    }

    @Test
    void keepsInputsWhenConversionFails() throws IOException {
        writeUnicodeInputs(128);

        List<String> warnings = upgrade();

        assertThat(warnings).anyMatch(w -> w.contains("font/default.json"));
        assertThat(Files.exists(temp.resolve(SIZES))).isTrue();
        assertThat(Files.exists(temp.resolve(PAGE_00))).isTrue();
        assertThat(Files.exists(temp.resolve(PAGE_01))).isTrue();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> providers = fontProviders("assets/minecraft/font/default.json");
        assertThat(providers.get(0).get("type")).isEqualTo("legacy_unicode");
    }

    @Test
    void deletesBareUnicodeInputsAfterFallbackConversion() throws IOException {
        writeUnicodeInputs(-1);
        Files.delete(temp.resolve("assets/minecraft/font/default.json"));

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains("unifont"));
        assertThat(Files.exists(temp.resolve(SIZES))).isFalse();
        assertThat(Files.exists(temp.resolve(PAGE_00))).isFalse();
        assertThat(Files.exists(temp.resolve(PAGE_01))).isFalse();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> providers = fontProviders("assets/minecraft/font/include/unifont.json");
        assertThat(providers).hasSize(1);
        assertThat(providers.get(0).get("type")).isEqualTo("unihex");
    }

    private void writeUnicodeInputs(int failingGray) throws IOException {
        writeText("assets/minecraft/font/default.json", "{\n"
                + "  \"providers\": [\n"
                + "    {\"type\": \"legacy_unicode\", \"sizes\": \"minecraft:font/glyph_sizes.bin\", \"template\": \"minecraft:font/unicode_page_%s.png\"}\n"
                + "  ]\n"
                + "}\n");

        byte[] sizes = new byte[65536];
        sizes[0x41] = 0x55;
        writeBinary(SIZES, sizes);

        // 字形 'A' = U+0041 在页 0 的 (16 + 5, 4 * 16) 起 16 行；非白色像素用于触发迁移失败。
        writePage(PAGE_00, 16 + 5, 4 * 16, failingGray);
        writePage(PAGE_01, -1, -1, 0);
    }

    private void writePage(String relative, int failX, int failY, int gray) throws IOException {
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < 256; y++) {
            for (int x = 0; x < 256; x++) {
                // gray <= 0 表示全部涂白（不制造故障像素）。
                image.setRGB(x, y, failX == x && failY == y && gray > 0
                        ? (0xFF000000 | (gray << 16) | (gray << 8) | gray)
                        : 0xFFFFFFFF);
            }
        }
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        ImageIO.write(image, "png", target.toFile());
        writeMcmeta();
    }

    private void writeBinary(String relative, byte[] data) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, data);
        writeMcmeta();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> fontProviders(String fontJson) throws IOException {
        Map<String, Object> root = (Map<String, Object>) Json.parse(
                Files.readString(temp.resolve(fontJson), StandardCharsets.UTF_8));
        return (List<Map<String, Object>>) root.get("providers");
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
        writeMcmeta();
    }

    private void writeMcmeta() throws IOException {
        Path mcmeta = temp.resolve("pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            Files.writeString(mcmeta, "{\"pack\":{\"pack_format\":14,\"description\":\"test\"}}", StandardCharsets.UTF_8);
        }
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(15), false);
    }
}
