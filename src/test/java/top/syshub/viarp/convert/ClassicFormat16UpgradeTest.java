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

class ClassicFormat16UpgradeTest {

    private static final String VILLAGER2 = "assets/minecraft/textures/gui/container/villager2.png";
    private static final String VILLAGER = "assets/minecraft/textures/gui/container/villager.png";

    @TempDir
    Path temp;

    @Test
    void migratesVillager2GuiTextureToVillager() throws IOException {
        byte[] dummyBytes = new byte[]{0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01};
        writeBytes(VILLAGER2, dummyBytes);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(VILLAGER2));
        assertThat(temp.resolve(VILLAGER)).exists();
        assertThat(Files.readAllBytes(temp.resolve(VILLAGER))).isEqualTo(dummyBytes);
        // 保留原旧路径
        assertThat(temp.resolve(VILLAGER2)).exists();
    }

    @Test
    void copiesMcmetaSidecarAlongWithVillagerGui() throws IOException {
        byte[] dummyBytes = new byte[]{1, 2, 3, 4};
        String mcmetaContent = "{\"animation\":{}}";
        writeBytes(VILLAGER2, dummyBytes);
        writeText(VILLAGER2 + ".mcmeta", mcmetaContent);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(VILLAGER2));
        assertThat(temp.resolve(VILLAGER)).exists();
        assertThat(temp.resolve(VILLAGER + ".mcmeta")).exists();
        assertThat(Files.readString(temp.resolve(VILLAGER + ".mcmeta"), StandardCharsets.UTF_8)).isEqualTo(mcmetaContent);
    }

    @Test
    void preservesExistingVillagerTextureWithoutOverwriting() throws IOException {
        byte[] oldBytes = new byte[]{1, 1, 1};
        byte[] existingBytes = new byte[]{2, 2, 2};
        writeBytes(VILLAGER2, oldBytes);
        writeBytes(VILLAGER, existingBytes);

        List<String> warnings = upgrade();

        assertThat(warnings).anyMatch(w -> w.contains(VILLAGER2) && w.contains("already exists; not overwriting"));
        assertThat(Files.readAllBytes(temp.resolve(VILLAGER))).isEqualTo(existingBytes);
    }

    @Test
    void supportsCustomNamespaceVillager2Gui() throws IOException {
        String customSource = "assets/custom_mod/textures/gui/container/villager2.png";
        String customTarget = "assets/custom_mod/textures/gui/container/villager.png";
        byte[] dummyBytes = new byte[]{9, 8, 7};
        writeBytes(customSource, dummyBytes);

        List<String> warnings = upgrade();

        assertThat(warnings).noneMatch(w -> w.contains(customSource));
        assertThat(temp.resolve(customTarget)).exists();
        assertThat(Files.readAllBytes(temp.resolve(customTarget))).isEqualTo(dummyBytes);
    }

    private void writeBytes(String relative, byte[] data) throws IOException {
        Path target = temp.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, data);
        writeMcmeta();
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
            Files.writeString(mcmeta, "{\"pack\":{\"pack_format\":15,\"description\":\"test\"}}", StandardCharsets.UTF_8);
        }
    }

    private List<String> upgrade() throws IOException {
        return ResourcePackUpgrader.upgrade(temp, PackInput.inspect(temp, false), PackFormat.of(16), false);
    }
}
