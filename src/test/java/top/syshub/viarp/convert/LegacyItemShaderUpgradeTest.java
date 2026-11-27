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
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackFormat;

class LegacyItemShaderUpgradeTest {
    private static final String ITEM = "assets/minecraft/shaders/core/item.vsh";
    private static final String SOURCE = String.join("\n",
            "#version 330",
            "#moj_import <minecraft:light.glsl>",
            "#moj_import <minecraft:fog.glsl>",
            "#moj_import <minecraft:dynamictransforms.glsl>",
            "#moj_import <minecraft:projection.glsl>",
            "#moj_import <minecraft:sample_lightmap.glsl>",
            "in vec3 Position;", "in vec4 Color;", "in vec2 UV0;", "in ivec2 UV1;", "in ivec2 UV2;",
            "in vec3 Normal;", "uniform sampler2D Sampler1;", "uniform sampler2D Sampler2;",
            "out float sphericalVertexDistance;", "out float cylindricalVertexDistance;", "out vec4 vertexColor;",
            "out vec4 lightMapColor;", "out vec4 overlayColor;", "out vec2 texCoord0;",
            "const vec3 MARKER = vec3(254.0, 253.0, 252.0) / 255.0;",
            "bool is_unlit(vec4 color) { return all(lessThanEqual(abs(color.rgb - MARKER), vec3(0.5 / 255.0))); }",
            "void main() {", "    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);",
            "    sphericalVertexDistance = fog_spherical_distance(Position);",
            "    cylindricalVertexDistance = fog_cylindrical_distance(Position);",
            "    if (is_unlit(Color)) {", "        vertexColor = vec4(1.0, 1.0, 1.0, Color.a);",
            "        lightMapColor = vec4(1.0);", "    } else {",
            "        vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);",
            "        lightMapColor = sample_lightmap(Sampler2, UV2);", "    }",
            "    overlayColor = texelFetch(Sampler1, UV1, 0);", "    texCoord0 = UV0;", "}", "");

    @TempDir
    Path temp;

    @Test
    void migratesKnownLegacyInterfaceAndPreservesUserLogic() throws IOException {
        workspace(SOURCE);

        List<String> warnings = upgrade();

        String result = Files.readString(temp.resolve(ITEM));
        assertThat(result).contains("#include <minecraft:light.glsl>")
                .contains("layout(location = 0) in vec3 Position;")
                .contains("layout(location = 6) in vec3 Normal;")
                .contains("layout(location = 2) out vec4 vertexColor;")
                .contains("#ifndef OIT_ALPHA_ONLY\nlayout(location = 3) out vec4 lightMapColor;")
                .contains("#ifdef GLINT_SPECIAL\nlayout(location = 5) in vec2 UV3;")
                .contains("layout(location = 6) out vec2 texCoordGlint;")
                .contains("texCoordGlint = (TextureMat * vec4(UV3, 0.0, 1.0)).xy;")
                .contains("if (is_unlit(Color))")
                .contains("vertexColor = vec4(1.0, 1.0, 1.0, Color.a);")
                .contains("lightMapColor = sample_lightmap(Sampler2, UV2);")
                .doesNotContain("#moj_import");
        assertThat(warnings).noneMatch(warning -> warning.contains("着色器") || warning.contains("item.vsh"));
    }

    @Test
    void migratesDifferentUserLogicWithoutMatchingTheObservedColorMarker() throws IOException {
        String source = SOURCE
                .replace("const vec3 MARKER = vec3(254.0, 253.0, 252.0) / 255.0;\n", "")
                .replace("bool is_unlit(vec4 color) { return all(lessThanEqual(abs(color.rgb - MARKER), vec3(0.5 / 255.0))); }\n", "")
                .replace("if (is_unlit(Color))", "if (Color.a < 0.5)")
                .replace("vertexColor = vec4(1.0, 1.0, 1.0, Color.a);", "vertexColor = Color;")
                .replace("lightMapColor = vec4(1.0);", "lightMapColor = vec4(0.5);")
                .replace("vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);",
                        "vertexColor = Color;");
        workspace(source);

        List<String> warnings = upgrade();

        String result = Files.readString(temp.resolve(ITEM));
        assertThat(result).contains("if (Color.a < 0.5)")
                .contains("vertexColor = Color;")
                .contains("lightMapColor = vec4(0.5);")
                .doesNotContain("254.0, 253.0, 252.0");
        assertThat(warnings).noneMatch(warning -> warning.contains("未自动迁移"));
    }

    @Test
    void leavesStagesBeforeTheVerifiedInterfaceEraUnchanged() throws IOException {
        workspace(SOURCE, 85);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(warnings).anyMatch(warning -> warning.contains(ITEM) && warning.contains("#moj_import"));
    }

    @Test
    void doesNotApplyTheNinetySevenOneInterfaceToAnIntermediateTarget() throws IOException {
        workspace(SOURCE);

        List<String> warnings = ResourcePackUpgrader.upgrade(
                temp, PackInput.inspect(temp, false), PackFormat.of(93, 0), false);

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(warnings).anyMatch(warning -> warning.contains(ITEM) && warning.contains("#moj_import"));
    }

    @Test
    void refusesWhenTheActiveOverlaySuppliesAMatchingIncludeOverride() throws IOException {
        UpgradeWorkspace workspace = workspace(SOURCE);
        String include = "assets/minecraft/shaders/include/light.glsl";
        workspace.writeText("live/" + include, "// pack-specific include\n");
        workspace.writeText("pack.mcmeta", "{\"pack\":{\"min_format\":[88,0],\"max_format\":[88,0],\"description\":\"test\"},"
                + "\"overlays\":{\"entries\":[{\"directory\":\"live\",\"min_format\":[88,0],\"max_format\":[88,0]}]}}");

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(Files.readString(temp.resolve(include))).isEqualTo("// pack-specific include\n");
        assertThat(warnings).anyMatch(warning -> warning.contains("未自动迁移") && warning.contains(include));
    }

    @Test
    void retainsShaderWithUnmappedImportByteForByte() throws IOException {
        String source = SOURCE.replace("#moj_import <minecraft:light.glsl>", "#moj_import <custom:light.glsl>");
        workspace(source);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(source);
        assertThat(warnings).anyMatch(warning -> warning.contains("未支持的导入"));
    }

    @Test
    void retainsShaderWithCustomStageInterfaceByteForByte() throws IOException {
        String source = SOURCE.replace("in vec3 Position;", "in vec4 Position;");
        workspace(source);

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(source);
        assertThat(warnings).anyMatch(warning -> warning.contains("接口"));
    }

    @Test
    void retainsVertexShaderWhenPackAlsoOverridesFragmentStage() throws IOException {
        UpgradeWorkspace workspace = workspace(SOURCE);
        workspace.writeText("assets/minecraft/shaders/core/item.fsh", "#version 330\n");

        List<String> warnings = upgrade();

        assertThat(Files.readString(temp.resolve(ITEM))).isEqualTo(SOURCE);
        assertThat(warnings).anyMatch(warning -> warning.contains("item.fsh"));
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(97, 1), false);
    }

    private UpgradeWorkspace workspace(String source) throws IOException {
        return workspace(source, 88);
    }

    private UpgradeWorkspace workspace(String source, int format) throws IOException {
        UpgradeWorkspace workspace = new UpgradeWorkspace(temp);
        workspace.writeText("pack.mcmeta", "{\"pack\":{\"min_format\":" + format
                + ",\"max_format\":[" + format + ",0],\"description\":\"test\"}}");
        workspace.writeText(ITEM, source);
        return workspace;
    }
}
