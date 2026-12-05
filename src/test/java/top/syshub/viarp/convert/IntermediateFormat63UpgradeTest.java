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
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

class IntermediateFormat63UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String CORE = MC + "shaders/core/";
    private static final String CLOUDS = CORE + "rendertype_clouds.vsh";
    private static final String PLAYER_HEAD = MC + "items/player_head.json";

    @TempDir
    Path temp;

    @Test
    void roundTripsTheCloudVertexTable() throws IOException {
        writeMcmeta(60);
        writeText(CLOUDS, clouds());

        List<String> warnings = upgrade(63);

        String migrated = read(CLOUDS);
        assertThat(count(migrated, "vec3(")).isEqualTo(24);
        assertThat(migrated).doesNotContain("gl_InstanceID");
        assertThat(table(migrated)).isEqualTo(table(clouds()));
        assertThat(migrated).contains("int quadVertex = gl_VertexID % 4;");
        assertThat(migrated).contains("int index = (gl_VertexID / 4) * 3;");
        assertThat(migrated).contains("vertices[(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)]");
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_clouds.vsh"));
    }

    @Test
    void keepsAnAlreadyIndexedCloudShader() throws IOException {
        writeMcmeta(62);
        String current = clouds63();
        writeText(CLOUDS, current);

        List<String> warnings = upgrade(63);

        assertThat(read(CLOUDS)).isEqualTo(current);
        assertThat(warnings).noneMatch(w -> w.contains("rendertype_clouds.vsh"));
    }

    @Test
    void warnsOnASixVertexShaderThatIsNotThe61Expansion() throws IOException {
        writeMcmeta(62);
        String partial = clouds61().replace("    vec3(5, 0, 0)\n);", "    vec3(9, 9, 9)\n);");
        writeText(CLOUDS, partial);

        List<String> warnings = upgrade(63);

        assertThat(read(CLOUDS)).isEqualTo(partial);
        assertThat(warnings).anyMatch(w -> w.contains("rendertype_clouds.vsh"));
    }

    @Test
    void rewritesThePlayerHeadSpecialModel() throws IOException {
        writeMcmeta(62);
        writeText(PLAYER_HEAD, head("player", null));

        List<String> warnings = upgrade(63);

        Map<String, Object> inner = specialModel(PLAYER_HEAD);
        assertThat(inner.get("type")).isEqualTo("minecraft:player_head");
        assertThat(inner).doesNotContainKey("kind");
        assertThat(warnings).anyMatch(w -> w.contains("player_head.json") && w.contains("player_head"));
    }

    @Test
    void migratesCustomNamespacesToo() throws IOException {
        writeMcmeta(62);
        writeText("assets/mypack/items/custom_head.json", head("player", null));

        upgrade(63);

        assertThat(specialModel("assets/mypack/items/custom_head.json").get("type")).isEqualTo("minecraft:player_head");
    }

    @Test
    void keepsOtherHeadKinds() throws IOException {
        writeMcmeta(62);
        String skeleton = head("skeleton", null);
        writeText(PLAYER_HEAD, skeleton);

        List<String> warnings = upgrade(63);

        assertThat(read(PLAYER_HEAD)).isEqualTo(skeleton);
        assertThat(warnings).noneMatch(w -> w.contains("player_head.json"));
    }

    @Test
    void keepsAnAlreadyNewPlayerHead() throws IOException {
        writeMcmeta(62);
        String current = "{\n  \"model\": {\n    \"type\": \"minecraft:special\",\n    \"base\": \"minecraft:item/template_skull\",\n    \"model\": {\n      \"type\": \"minecraft:player_head\"\n    }\n  }\n}\n";
        writeText(PLAYER_HEAD, current);

        List<String> warnings = upgrade(63);

        assertThat(read(PLAYER_HEAD)).isEqualTo(current);
        assertThat(warnings).noneMatch(w -> w.contains("player_head.json"));
    }

    @Test
    void warnsOnAPlayerHeadThatCarriesATexture() throws IOException {
        writeMcmeta(62);
        String textured = head("player", "mypack:item/custom_head");
        writeText(PLAYER_HEAD, textured);

        List<String> warnings = upgrade(63);

        assertThat(read(PLAYER_HEAD)).isEqualTo(textured);
        assertThat(warnings).anyMatch(w -> w.contains("player_head.json") && w.contains("texture"));
    }

    private static String head(String kind, String texture) {
        StringBuilder builder = new StringBuilder();
        builder.append("{\n  \"model\": {\n    \"type\": \"minecraft:special\",\n");
        builder.append("    \"base\": \"minecraft:item/template_skull\",\n    \"model\": {\n");
        builder.append("      \"type\": \"minecraft:head\",\n      \"kind\": \"").append(kind).append("\"");
        if (texture != null) {
            builder.append(",\n      \"texture\": \"").append(texture).append("\"");
        }
        builder.append("\n    }\n  }\n}\n");
        return builder.toString();
    }

    private static String clouds() {
        StringBuilder builder = new StringBuilder();
        builder.append("#version 150\n\nconst vec3[] vertices = vec3[](\n");
        for (int face = 0; face < 6; face++) {
            for (int vertex = 0; vertex < 4; vertex++) {
                builder.append("    vec3(").append(face).append(", ").append(vertex).append(", 0)");
                builder.append(face == 5 && vertex == 3 ? "\n" : ",\n");
            }
        }
        builder.append(");\n\nvoid main() {\n");
        builder.append("    int index = gl_InstanceID * 3;\n");
        builder.append("    vec3 faceVertex = vertices[(direction * 4) + (isInsideFace ? 3 - gl_VertexID : gl_VertexID)];\n");
        builder.append("}\n");
        return builder.toString();
    }

    /** 61 展开后的形态：[v0,v1,v2,v2,v3,v0]。 */
    private static String clouds61() {
        StringBuilder builder = new StringBuilder();
        builder.append("#version 150\n\nconst vec3[] vertices = vec3[](\n");
        for (int face = 0; face < 6; face++) {
            int[] order = { 0, 1, 2, 2, 3, 0 };
            for (int i = 0; i < order.length; i++) {
                builder.append("    vec3(").append(face).append(", ").append(order[i]).append(", 0)");
                builder.append(face == 5 && i == 5 ? "\n" : ",\n");
            }
        }
        builder.append(");\n\nvoid main() {\n");
        builder.append("    int quadVertex = gl_VertexID % 6;\n");
        builder.append("    int index = (gl_VertexID / 6) * 3;\n");
        builder.append("    vec3 faceVertex = vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)];\n");
        builder.append("}\n");
        return builder.toString();
    }

    /** 63 原版形态：每面 4 项 + 索引。 */
    private static String clouds63() {
        return clouds().replace("gl_InstanceID * 3", "(gl_VertexID / 4) * 3")
                .replace("    int index = (gl_VertexID / 4) * 3;\n",
                        "    int quadVertex = gl_VertexID % 4;\n    int index = (gl_VertexID / 4) * 3;\n")
                .replace("(direction * 4) + (isInsideFace ? 3 - gl_VertexID : gl_VertexID)",
                        "(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)");
    }

    private static String table(String shader) {
        int start = shader.indexOf("vec3[](") + "vec3[](".length();
        int end = shader.indexOf("\n);", start);
        return shader.substring(start, end);
    }

    private static int count(String text, String needle) {
        int total = 0;
        int from = 0;
        while ((from = text.indexOf(needle, from)) >= 0) {
            total++;
            from += needle.length();
        }
        return total;
    }

    private String read(String relative) throws IOException {
        return Files.readString(temp.resolve(relative), StandardCharsets.UTF_8);
    }

    private Map<String, Object> specialModel(String relative) throws IOException {
        Map<String, Object> root = JsonAccess.object(Json.parse(read(relative)));
        Map<String, Object> outer = JsonAccess.object(root.get("model"));
        return JsonAccess.object(outer.get("model"));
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
