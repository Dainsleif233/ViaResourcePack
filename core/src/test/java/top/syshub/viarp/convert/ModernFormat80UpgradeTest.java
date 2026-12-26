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
 * 格式 80.0（26.1-snapshot-6）的着色器程序重组：三套 core 程序消失，物品渲染拆出 core/item，
 * 实体 alpha/decal 由 core/entity 的 DISSOLVE 宏接管。
 */
class ModernFormat80UpgradeTest {

    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final String OLD_ITEM_VSH = CORE + "rendertype_item_entity_translucent_cull.vsh";
    private static final String OLD_ITEM_FSH = CORE + "rendertype_item_entity_translucent_cull.fsh";
    private static final String ITEM_VSH = CORE + "item.vsh";
    private static final String ITEM_FSH = CORE + "item.fsh";
    private static final String ENTITY_FSH = CORE + "entity.fsh";

    private static final String OLD_ITEM_FRAGMENT = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:fog.glsl>\n"
            + "#moj_import <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "uniform sampler2D Sampler0;\n"
            + "\n"
            + "in float sphericalVertexDistance;\n"
            + "in float cylindricalVertexDistance;\n"
            + "in vec4 vertexColor;\n"
            + "in vec2 texCoord0;\n"
            + "in vec2 texCoord1;\n"
            + "\n"
            + "out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;\n"
            + "    if (color.a < 0.1) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    fragColor = color;\n"
            + "}\n";

    private static final String VANILLA_ENTITY_FRAGMENT = "#version 330\n"
            + "\n"
            + "#moj_import <minecraft:fog.glsl>\n"
            + "#moj_import <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "uniform sampler2D Sampler0;\n"
            + "\n"
            + "in float sphericalVertexDistance;\n"
            + "in float cylindricalVertexDistance;\n"
            + "#ifdef PER_FACE_LIGHTING\n"
            + "in vec4 vertexPerFaceColorBack;\n"
            + "in vec4 vertexPerFaceColorFront;\n"
            + "#else\n"
            + "in vec4 vertexColor;\n"
            + "#endif\n"
            + "\n"
            + "in vec2 texCoord0;\n"
            + "\n"
            + "out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    vec4 color = texture(Sampler0, texCoord0);\n"
            + "#ifdef PER_FACE_LIGHTING\n"
            + "    color *= (gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack) * ColorModulator;\n"
            + "#else\n"
            + "    color *= vertexColor * ColorModulator;\n"
            + "#endif\n"
            + "    fragColor = color;\n"
            + "}\n";

    @TempDir
    Path temp;

    @Test
    void deletesRetiredEntityAlphaAndDecalStages() throws IOException {
        writeModernMcmeta(79, 0);
        for (String name : new String[] {"rendertype_entity_alpha", "rendertype_entity_decal"}) {
            writeText(CORE + name + ".vsh", "#version 330\nvoid main() {}\n");
            writeText(CORE + name + ".fsh", "#version 330\nvoid main() {}\n");
        }

        List<String> warnings = upgrade(80, 0);

        for (String name : new String[] {"rendertype_entity_alpha", "rendertype_entity_decal"}) {
            assertThat(temp.resolve(CORE + name + ".vsh")).doesNotExist();
            assertThat(temp.resolve(CORE + name + ".fsh")).doesNotExist();
            assertThat(warnings).anyMatch(w -> w.contains("Format 80 [" + CORE + name + ".vsh]")
                    && w.contains("DISSOLVE"));
        }
    }

    @Test
    void movesTheItemProgramToCoreItem() throws IOException {
        writeModernMcmeta(79, 0);
        writeText(OLD_ITEM_VSH, "#version 330\nvoid main() {}\n");
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT);

        List<String> warnings = upgrade(80, 0);

        assertThat(temp.resolve(OLD_ITEM_VSH)).doesNotExist();
        assertThat(temp.resolve(OLD_ITEM_FSH)).doesNotExist();
        assertThat(temp.resolve(ITEM_VSH)).exists();
        // core/item.vsh 不再输出 texCoord1，未使用的输入声明会被删掉。
        assertThat(Files.readString(temp.resolve(ITEM_FSH)))
                .isEqualTo(OLD_ITEM_FRAGMENT.replace("in vec2 texCoord1;\n", ""));
        assertThat(warnings).noneMatch(w -> w.contains("Format 80"));
    }

    @Test
    void deletesTheItemStagesWhenCoreItemAlreadyExists() throws IOException {
        writeModernMcmeta(79, 0);
        writeText(OLD_ITEM_VSH, "#version 330\nvoid main() {}\n");
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT);
        writeText(ITEM_VSH, "#version 330\n// adapted\n");
        writeText(ITEM_FSH, "#version 330\n// adapted\n");

        List<String> warnings = upgrade(80, 0);

        assertThat(temp.resolve(OLD_ITEM_VSH)).doesNotExist();
        assertThat(temp.resolve(OLD_ITEM_FSH)).doesNotExist();
        assertThat(Files.readString(temp.resolve(ITEM_VSH))).contains("adapted");
        assertThat(Files.readString(temp.resolve(ITEM_FSH))).contains("adapted");
        assertThat(warnings).anyMatch(w -> w.contains("Format 80 [" + OLD_ITEM_VSH + "]")
                && w.contains("already ships core/item.vsh"));
    }

    @Test
    void stripsTheUnmatchedTexCoord1WhenOnlyTheFragmentShaderExists() throws IOException {
        writeModernMcmeta(79, 0);
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT);

        List<String> warnings = upgrade(80, 0);

        assertThat(temp.resolve(OLD_ITEM_FSH)).doesNotExist();
        assertThat(Files.readString(temp.resolve(ITEM_FSH))).doesNotContain("texCoord1");
        assertThat(warnings).noneMatch(w -> w.contains("Format 80"));
    }

    @Test
    void removesTheFragmentShaderWhenTexCoord1IsUsed() throws IOException {
        writeModernMcmeta(79, 0);
        writeText(OLD_ITEM_FSH, OLD_ITEM_FRAGMENT.replace("texture(Sampler0, texCoord0)", "texture(Sampler0, texCoord1)"));

        List<String> warnings = upgrade(80, 0);

        assertThat(temp.resolve(OLD_ITEM_FSH)).doesNotExist();
        assertThat(temp.resolve(ITEM_FSH)).doesNotExist();
        assertThat(warnings).anyMatch(w -> w.contains("Format 80 [" + OLD_ITEM_FSH + "]")
                && w.contains("cannot link"));
    }

    @Test
    void injectsDissolveIntoTheVanillaEntityFragment() throws IOException {
        writeModernMcmeta(79, 0);
        writeText(ENTITY_FSH, VANILLA_ENTITY_FRAGMENT);

        List<String> warnings = upgrade(80, 0);

        String migrated = Files.readString(temp.resolve(ENTITY_FSH));
        assertThat(migrated).contains("uniform sampler2D DissolveMaskSampler;");
        assertThat(migrated).contains("vec4 faceVertexColor = gl_FrontFacing");
        assertThat(migrated).contains("color *= faceVertexColor * ColorModulator;");
        assertThat(migrated).doesNotContain("color *= vertexColor * ColorModulator;");
        assertThat(warnings).noneMatch(w -> w.contains("Format 80"));
    }

    @Test
    void leavesCustomizedEntityFragmentAloneWithWarning() throws IOException {
        writeModernMcmeta(79, 0);
        String custom = "#version 330\nuniform sampler2D Sampler0;\nvoid main() {\n"
                + "    vec4 color = texture(Sampler0, vec2(0.0));\n"
                + "    color *= vertexColor * ColorModulator;\n"
                + "}\n";
        writeText(ENTITY_FSH, custom);

        List<String> warnings = upgrade(80, 0);

        assertThat(Files.readString(temp.resolve(ENTITY_FSH))).isEqualTo(custom);
        assertThat(warnings).anyMatch(w -> w.contains("Format 80 [" + ENTITY_FSH + "]")
                && w.contains("no longer matches"));
    }

    @Test
    void leavesCustomNamespaceShadersAlone() throws IOException {
        writeModernMcmeta(79, 0);
        writeText("assets/mypack/shaders/core/rendertype_entity_alpha.vsh", "#version 330\n");
        writeText("assets/mypack/shaders/core/entity.fsh", VANILLA_ENTITY_FRAGMENT);

        List<String> warnings = upgrade(80, 0);

        assertThat(temp.resolve("assets/mypack/shaders/core/rendertype_entity_alpha.vsh")).exists();
        assertThat(Files.readString(temp.resolve("assets/mypack/shaders/core/entity.fsh"))).isEqualTo(VANILLA_ENTITY_FRAGMENT);
        assertThat(warnings).noneMatch(w -> w.contains("Format 80"));
    }

    @Test
    void leavesPackWithoutShaderOverridesQuiet() throws IOException {
        writeModernMcmeta(79, 0);

        List<String> warnings = upgrade(80, 0);

        assertThat(warnings).noneMatch(w -> w.contains("Format 80"));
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