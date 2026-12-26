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

class IntermediateFormat51UpgradeTest {

    private static final String MC = "assets/minecraft/";
    private static final String OLD_POST_VSH = "void main() {\n"
            + "    vec4 outPos = ProjMat * vec4(Position.xy, 0.0, 1.0);\n"
            + "    gl_Position = vec4(outPos.xy, 0.2, 1.0);\n"
            + "    texCoord = Position.xy / OutSize;\n"
            + "}\n";
    private static final String NEW_POST_VSH = "void main() {\n"
            + "    vec4 outPos = ProjMat * vec4(Position.xy * OutSize, 0.0, 1.0);\n"
            + "    gl_Position = vec4(outPos.xy, 0.2, 1.0);\n"
            + "    texCoord = Position.xy;\n"
            + "}\n";

    @TempDir
    Path temp;

    @Test
    void movesChickenTextureToTheTemperateVariant() throws IOException {
        writeMcmeta(50);
        writeText(MC + "textures/entity/chicken.png", "old-chicken");

        upgrade(51);

        assertThat(Files.exists(temp.resolve(MC + "textures/entity/chicken/temperate_chicken.png"))).isTrue();
        assertThat(Files.exists(temp.resolve(MC + "textures/entity/chicken.png"))).isFalse();
        assertThat(readText(MC + "textures/entity/chicken/temperate_chicken.png")).isEqualTo("old-chicken");
    }

    @Test
    void removesChickenTextureWhenTheTemperateVariantAlreadyExists() throws IOException {
        writeMcmeta(50);
        writeText(MC + "textures/entity/chicken.png", "old-chicken");
        writeText(MC + "textures/entity/chicken/temperate_chicken.png", "author-chicken");

        List<String> warnings = upgrade(51);

        assertThat(readText(MC + "textures/entity/chicken/temperate_chicken.png")).isEqualTo("author-chicken");
        assertThat(Files.exists(temp.resolve(MC + "textures/entity/chicken.png"))).isFalse();
        assertThat(warnings).anyMatch(w -> w.contains("chicken.png") && w.contains("obsolete texture pair removed"));
    }

    @Test
    void leavesCustomNamespaceChickenTextureAlone() throws IOException {
        writeMcmeta(50);
        writeText("assets/custom_pack/textures/entity/chicken.png", "custom-chicken");

        upgrade(51);

        assertThat(readText("assets/custom_pack/textures/entity/chicken.png")).isEqualTo("custom-chicken");
        assertThat(Files.exists(temp.resolve("assets/custom_pack/textures/entity/chicken/temperate_chicken.png"))).isFalse();
    }

    @Test
    void rewritesLegacyPostShaderPositionSpace() throws IOException {
        writeMcmeta(50);
        writeText(MC + "shaders/post/blur.vsh", OLD_POST_VSH);

        List<String> warnings = upgrade(51);

        assertThat(readText(MC + "shaders/post/blur.vsh")).isEqualTo(NEW_POST_VSH);
        assertThat(warnings).anyMatch(w -> w.contains("shaders/post/blur.vsh") && w.contains("unit quad"));
    }

    @Test
    void rewritesLegacyPostShaderInACustomNamespace() throws IOException {
        writeMcmeta(50);
        writeText("assets/custom_pack/shaders/post/custom.vsh", OLD_POST_VSH);

        upgrade(51);

        assertThat(readText("assets/custom_pack/shaders/post/custom.vsh")).isEqualTo(NEW_POST_VSH);
    }

    @Test
    void warnsButKeepsAPartiallyLegacyPostShader() throws IOException {
        writeMcmeta(50);
        String partial = "void main() {\n    texCoord = Position.xy / OutSize;\n}\n";
        writeText(MC + "shaders/post/partial.vsh", partial);

        List<String> warnings = upgrade(51);

        assertThat(readText(MC + "shaders/post/partial.vsh")).isEqualTo(partial);
        assertThat(warnings).anyMatch(w -> w.contains("shaders/post/partial.vsh") && w.contains("Only one of the two legacy"));
    }

    @Test
    void leavesAnAlreadyMigratedPostShaderAlone() throws IOException {
        writeMcmeta(50);
        writeText(MC + "shaders/post/blur.vsh", NEW_POST_VSH);

        List<String> warnings = upgrade(51);

        assertThat(readText(MC + "shaders/post/blur.vsh")).isEqualTo(NEW_POST_VSH);
        assertThat(warnings).noneMatch(w -> w.contains("shaders/post/blur.vsh"));
    }

    @Test
    void leavesCoreVertexShadersAlone() throws IOException {
        writeMcmeta(50);
        writeText(MC + "shaders/core/rendertype_text.vsh", OLD_POST_VSH);

        upgrade(51);

        assertThat(readText(MC + "shaders/core/rendertype_text.vsh")).isEqualTo(OLD_POST_VSH);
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
