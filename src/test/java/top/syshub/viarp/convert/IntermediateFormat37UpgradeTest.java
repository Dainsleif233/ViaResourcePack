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

class IntermediateFormat37UpgradeTest {

    @TempDir
    Path temp;

    @Test
    void movesVanillaAndCustomNamespaceArmorTrimTexturesIntoEntityLayerFolders() throws IOException {
        writeMcmeta(36);
        byte[] coastBody = new byte[]{1, 2, 3};
        byte[] coastLegs = new byte[]{4, 5, 6};
        byte[] customBody = new byte[]{7, 8, 9};
        byte[] customLegs = new byte[]{10, 11, 12};

        writeBytes("assets/minecraft/textures/trims/models/armor/coast.png", coastBody);
        writeText("assets/minecraft/textures/trims/models/armor/coast.png.mcmeta", "{\"animation\":{}}");
        writeBytes("assets/minecraft/textures/trims/models/armor/coast_leggings.png", coastLegs);
        writeBytes("assets/mypack/textures/trims/models/armor/royal.png", customBody);
        writeBytes("assets/mypack/textures/trims/models/armor/royal_leggings.png", customLegs);
        writeText("assets/mypack/textures/trims/models/armor/royal_leggings.png.mcmeta", "{\"texture\":{\"blur\":true}}");

        List<String> warnings = upgrade(37);

        assertThat(warnings).noneMatch(w -> w.contains("unknown equipment texture path") || w.contains("trims"));

        assertThat(temp.resolve("assets/minecraft/textures/trims/models/armor/coast.png")).doesNotExist();
        assertThat(temp.resolve("assets/minecraft/textures/trims/models/armor/coast_leggings.png")).doesNotExist();
        assertThat(temp.resolve("assets/mypack/textures/trims/models/armor/royal.png")).doesNotExist();
        assertThat(temp.resolve("assets/mypack/textures/trims/models/armor/royal_leggings.png")).doesNotExist();

        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid/coast.png")).hasBinaryContent(coastBody);
        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid/coast.png.mcmeta"))
                .hasContent("{\"animation\":{}}");
        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid_leggings/coast.png"))
                .hasBinaryContent(coastLegs);
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid/royal.png"))
                .hasBinaryContent(customBody);
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid_leggings/royal.png"))
                .hasBinaryContent(customLegs);
        assertThat(temp.resolve("assets/mypack/textures/trims/entity/humanoid_leggings/royal.png.mcmeta"))
                .hasContent("{\"texture\":{\"blur\":true}}");
    }

    @Test
    void preservesSourceTrimTextureWithWarningWhenTargetAlreadyExists() throws IOException {
        writeMcmeta(36);
        byte[] oldBytes = new byte[]{1, 1};
        byte[] newBytes = new byte[]{2, 2};
        writeBytes("assets/minecraft/textures/trims/models/armor/dune.png", oldBytes);
        writeBytes("assets/minecraft/textures/trims/entity/humanoid/dune.png", newBytes);

        List<String> warnings = upgrade(37);

        assertThat(warnings).anyMatch(w -> w.contains("dune.png") && w.contains("already exists"));
        assertThat(temp.resolve("assets/minecraft/textures/trims/models/armor/dune.png")).hasBinaryContent(oldBytes);
        assertThat(temp.resolve("assets/minecraft/textures/trims/entity/humanoid/dune.png")).hasBinaryContent(newBytes);
    }

    private void writeBytes(String relative, byte[] bytes) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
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
