/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class ClassicWallUpgradeTest {
    private static final String WALL = "assets/minecraft/blockstates/cobblestone_wall.json";
    private static final String MODERN_WALL = "assets/minecraft/blockstates/polished_blackstone_wall.json";
    private static final String FENCE = "assets/minecraft/blockstates/oak_fence.json";

    @TempDir
    Path temp;

    @Test
    void migratesBooleanSidesToBothHeights() throws IOException {
        write(WALL, "{\"multipart\":["
                + "{\"when\":{\"up\":\"true\"},\"apply\":{\"model\":\"block/cobblestone_wall_post\"}},"
                + "{\"when\":{\"north\":\"true\"},\"apply\":{\"model\":\"block/cobblestone_wall_side\",\"uvlock\":true}},"
                + "{\"when\":{\"east\":\"false\"},\"apply\":{\"model\":\"block/cobblestone_wall_side\",\"y\":90}}]}");

        List<String> warnings = upgrade();

        String result = Files.readString(temp.resolve(WALL));
        assertThat(result).contains("\"up\": \"true\"")
                .contains("\"north\": \"low|tall\"")
                .contains("\"east\": \"none\"")
                .doesNotContain("\"north\": \"true\"");
        assertThat(warnings).noneMatch(warning -> warning.contains(WALL));
    }

    @Test
    void keepsUpAndAlreadyMigratedSidesUntouched() throws IOException {
        String source = "{\"multipart\":[{\"when\":{\"north\":\"low\",\"up\":\"true\"},\"apply\":{\"model\":\"block/a\"}}]}";
        write(MODERN_WALL, source);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(MODERN_WALL))).isEqualTo(source);
        assertThat(warnings).noneMatch(warning -> warning.contains(MODERN_WALL));
    }

    @Test
    void ignoresFencesAndOtherBooleanProperties() throws IOException {
        String source = "{\"multipart\":[{\"when\":{\"north\":\"true\"},\"apply\":{\"model\":\"block/oak_fence_side\"}}]}";
        write(FENCE, source);

        upgrade();

        assertThat(Files.readString(temp.resolve(FENCE))).isEqualTo(source);
    }

    @Test
    void splitsVariantKeysBecauseTheyCannotUseAUnion() throws IOException {
        write(WALL, "{\"variants\":{"
                + "\"north=true,up=true\":{\"model\":\"block/a\"},"
                + "\"north=false,up=false\":{\"model\":\"block/b\"}}}");

        upgrade();

        String result = Files.readString(temp.resolve(WALL));
        assertThat(result).contains("\"north=low,up=true\"").contains("\"north=tall,up=true\"")
                .contains("\"north=none,up=false\"")
                .doesNotContain("north=true");
    }

    @Test
    void splitsBooleanTermsInsideAVariantsUnion() throws IOException {
        write(WALL, "{\"variants\":{\"north=low|true,east=none\":{\"model\":\"block/a\"}}}");

        upgrade();

        String result = Files.readString(temp.resolve(WALL));
        assertThat(result).contains("\"north=low,east=none\"").contains("\"north=tall,east=none\"")
                .doesNotContain("|");
    }

    @Test
    void retainsStateWithAnUnknownSideValue() throws IOException {
        String source = "{\"multipart\":[{\"when\":{\"north\":\"lowest\"},\"apply\":{\"model\":\"block/a\"}}]}";
        write(WALL, source);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(WALL))).isEqualTo(source);
        assertThat(warnings).anyMatch(warning -> warning.contains(WALL) && warning.contains("lowest"));
    }

    @Test
    void retainsMalformedStateByteForByte() throws IOException {
        String source = "{\"multipart\":{\"when\":{\"north\":\"true\"}}}";
        write(WALL, source);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(WALL))).isEqualTo(source);
        assertThat(warnings).anyMatch(warning -> warning.contains(WALL));
    }


    @Test
    void migratesTheReal115CobblestoneWall() throws IOException {
        write(WALL, REAL_115);

        List<String> warnings = upgrade();

        String result = Files.readString(temp.resolve(WALL));
        assertThat(result).contains("\"north\": \"low|tall\"")
                .contains("\"east\": \"low|tall\"")
                .contains("\"south\": \"low|tall\"")
                .contains("\"west\": \"low|tall\"")
                .contains("\"up\": \"true\"");
        assertThat(warnings).noneMatch(warning -> warning.contains(WALL));
    }

    @Test
    void migratedConditionSelectsBothHeightsAndRejectsNone() throws IOException {
        write(WALL, REAL_115);

        upgrade();

        Map<String, Object> state = Json.parseObject(Files.readString(temp.resolve(WALL)));
        List<Map<String, Object>> parts = list(state.get("multipart"));
        Map<String, Object> when = JsonAccess.object(parts.get(1).get("when"));
        List<String> terms = Arrays.asList(((String) when.get("north")).split("\\|", -1));
        assertThat(terms).containsExactly("low", "tall").doesNotContain("none");
    }

    private static final String REAL_115 = "{\n"
            + "    \"multipart\": [\n"
            + "        {   \"when\": { \"up\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_post\" }\n"
            + "        },\n"
            + "        {   \"when\": { \"north\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"uvlock\": true }\n"
            + "        },\n"
            + "        {   \"when\": { \"east\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"y\": 90, \"uvlock\": true }\n"
            + "        },\n"
            + "        {   \"when\": { \"south\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"y\": 180, \"uvlock\": true }\n"
            + "        },\n"
            + "        {   \"when\": { \"west\": \"true\" },\n"
            + "            \"apply\": { \"model\": \"block/cobblestone_wall_side\", \"y\": 270, \"uvlock\": true }\n"
            + "        }\n"
            + "    ]\n"
            + "}\n";

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(97, 1), false);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }

    private void write(String file, String text) throws IOException {
        Path path = temp.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
        Files.writeString(temp.resolve("pack.mcmeta"),
                "{\"pack\":{\"pack_format\":5,\"description\":\"test\"}}");
    }
}
