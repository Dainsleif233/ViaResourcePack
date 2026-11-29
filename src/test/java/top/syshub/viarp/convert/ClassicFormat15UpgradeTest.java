package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.pack.PackFormat;

class ClassicFormat15UpgradeTest {

    private static final String CREDITS = "assets/minecraft/texts/credits.json";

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
