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

class IntermediateFormat58UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String DOT = MC + "textures/gui/sprites/hud/locator_bar_player.png";

    @TempDir
    Path temp;

    @Test
    void carriesTheLocatorDotIntoAWaypointStyle() throws IOException {
        writeMcmeta(57);
        writeText(DOT, "legacy-dot");

        List<String> warnings = upgrade(58);

        assertThat(readText(MC + "waypoint_style/default.json")).contains("minecraft:locator_bar_player");
        assertThat(readText(MC + "textures/gui/sprites/hud/locator_bar_dot/locator_bar_player.png"))
                .isEqualTo("legacy-dot");
        assertThat(readText(DOT)).isEqualTo("legacy-dot");
        assertThat(warnings).anyMatch(w -> w.contains("locator_bar_player.png") && w.contains("waypoint_style"));
    }

    @Test
    void keepsAnAuthorSuppliedWaypointStyle() throws IOException {
        writeMcmeta(57);
        writeText(DOT, "legacy-dot");
        writeText(MC + "waypoint_style/default.json", "{\"sprites\":[\"minecraft:default_0\"]}");

        List<String> warnings = upgrade(58);

        assertThat(readText(MC + "waypoint_style/default.json")).isEqualTo("{\"sprites\":[\"minecraft:default_0\"]}");
        assertThat(Files.exists(temp.resolve(MC + "textures/gui/sprites/hud/locator_bar_dot/locator_bar_player.png")))
                .isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("already ships waypoint_style/default.json"));
    }

    @Test
    void copiesTheFogIsSkyBranchIntoTheSkyProgram() throws IOException {
        writeMcmeta(57);
        String position = "#version 150\n\n#ifdef FOG_IS_SKY\n    vertexDistance = fog_distance(Position, FOG_SHAPE_CYLINDER);\n#else\n    vertexDistance = fog_distance(Position, FogShape);\n#endif\n";
        writeText(MC + "shaders/core/position.vsh", position);

        List<String> warnings = upgrade(58);

        String sky = readText(MC + "shaders/core/sky.vsh");
        assertThat(sky).startsWith("#version 150\n#define FOG_IS_SKY\n");
        assertThat(sky).contains("FOG_SHAPE_CYLINDER");
        assertThat(readText(MC + "shaders/core/position.vsh")).isEqualTo(position);
        assertThat(warnings).anyMatch(w -> w.contains("sky.vsh"));
    }

    @Test
    void warnsWithoutCopyingWhenPositionHasNoSkyBranch() throws IOException {
        writeMcmeta(57);
        writeText(MC + "shaders/core/position.fsh", "#version 150\nvoid main() { }\n");

        List<String> warnings = upgrade(58);

        assertThat(Files.exists(temp.resolve(MC + "shaders/core/sky.fsh"))).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("position.fsh") && w.contains("dragon_rays_depth"));
    }

    @Test
    void keepsAnExistingSkyProgram() throws IOException {
        writeMcmeta(57);
        writeText(MC + "shaders/core/position.vsh", "#version 150\n#ifdef FOG_IS_SKY\n#endif\n");
        writeText(MC + "shaders/core/sky.vsh", "author-sky");

        List<String> warnings = upgrade(58);

        assertThat(readText(MC + "shaders/core/sky.vsh")).isEqualTo("author-sky");
        assertThat(warnings).anyMatch(w -> w.contains("already ships sky.vsh"));
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeMcmeta(57);
        writeText("assets/custom_pack/shaders/core/position.vsh", "#version 150\n#ifdef FOG_IS_SKY\n#endif\n");

        upgrade(58);

        assertThat(readText("assets/custom_pack/shaders/core/position.vsh")).contains("FOG_IS_SKY");
        assertThat(Files.exists(temp.resolve("assets/custom_pack/shaders/core/sky.vsh"))).isFalse();
        assertThat(Files.exists(temp.resolve(MC + "shaders/core/sky.vsh"))).isFalse();
    }

    @Test
    void doesNotCreateAnythingWithoutOverrides() throws IOException {
        writeMcmeta(57);

        upgrade(58);

        assertThat(Files.exists(temp.resolve(MC + "waypoint_style"))).isFalse();
        assertThat(Files.exists(temp.resolve(MC + "shaders/core/sky.vsh"))).isFalse();
        assertThat(Files.exists(temp.resolve(MC + "shaders/core/sky.fsh"))).isFalse();
    }

    private String readText(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private void writeText(String relative, String text) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, text, StandardCharsets.UTF_8);
    }

    private void writeMcmeta(int format) throws IOException {
        writeText("pack.mcmeta", "{\"pack\":{\"pack_format\":" + format + ",\"description\":\"test\"}}");
    }

    private List<String> upgrade(int targetFormat) throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(targetFormat), false);
    }
}
