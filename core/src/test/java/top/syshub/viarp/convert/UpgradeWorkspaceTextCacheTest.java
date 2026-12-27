package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpgradeWorkspaceTextCacheTest {

    @TempDir
    Path root;

    @Test
    void cachesSuccessfulTextButReturnsFreshMutableJsonMaps() throws Exception {
        Path file = root.resolve("assets/minecraft/model.json");
        Files.createDirectories(file.getParent());
        Files.write(file, "{\"value\":1}".getBytes(StandardCharsets.UTF_8));
        UpgradeWorkspace workspace = new UpgradeWorkspace(root);

        assertThat(workspace.readText("assets/minecraft/model.json", "test")).isEqualTo("{\"value\":1}");
        assertThat(workspace.readText("assets/minecraft/model.json", "test")).isEqualTo("{\"value\":1}");
        assertThat(workspace.cachedTextEntries()).isEqualTo(1);

        Map<String, Object> first = workspace.readObject("assets/minecraft/model.json", "test");
        first.put("changed", Boolean.TRUE);
        Map<String, Object> second = workspace.readObject("assets/minecraft/model.json", "test");
        assertThat(second).doesNotContainKey("changed");
        assertThat(second).isNotSameAs(first);
    }

    @Test
    void everyWorkspaceMutationInvalidatesTheWholeTextCache() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root);
        workspace.writeNewText("assets/minecraft/a.json", "{\"v\":1}");
        workspace.readText("assets/minecraft/a.json", "test");
        workspace.writeText("assets/minecraft/a.json", "{\"v\":2}");
        assertThat(workspace.cachedTextEntries()).isZero();
        assertThat(workspace.readText("assets/minecraft/a.json", "test")).isEqualTo("{\"v\":2}");

        workspace.copyFile("assets/minecraft/a.json", "assets/minecraft/b.json");
        assertThat(workspace.cachedTextEntries()).isZero();
        workspace.readText("assets/minecraft/b.json", "test");
        workspace.moveFiles(Collections.singletonMap("assets/minecraft/b.json", "assets/minecraft/c.json"));
        assertThat(workspace.cachedTextEntries()).isZero();
        assertThat(workspace.readText("assets/minecraft/c.json", "test")).isEqualTo("{\"v\":2}");
        workspace.deleteFile("assets/minecraft/c.json");
        assertThat(workspace.cachedTextEntries()).isZero();
    }

    @Test
    void boundsCachedTextByEstimatedUtf16Size() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root);
        char[] content = new char[1_100_000];
        java.util.Arrays.fill(content, 'x');
        String text = new String(content);
        for (int i = 0; i < 5; i++) {
            workspace.writeNewText("assets/minecraft/" + i + ".txt", text);
        }
        workspace.flushPendingWrites();
        for (int i = 0; i < 5; i++) {
            workspace.readText("assets/minecraft/" + i + ".txt", "test");
        }

        assertThat(workspace.cachedTextBytes()).isLessThanOrEqualTo(8 * 1024 * 1024);
        assertThat(workspace.cachedTextEntries()).isEqualTo(3);
    }

    @Test
    void doesNotCacheInvalidUtf8OrOversizedText() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root);
        Path invalid = root.resolve("bad.txt");
        Files.write(invalid, new byte[] {(byte) 0xC3, (byte) 0x28});
        assertThat(workspace.readText("bad.txt", "test")).isNull();
        assertThat(workspace.cachedTextEntries()).isZero();

        char[] oversized = new char[4 * 1024 * 1024 + 1];
        java.util.Arrays.fill(oversized, 'x');
        workspace.writeNewText("large.txt", new String(oversized));
        assertThat(workspace.readText("large.txt", "test")).isNull();
        assertThat(workspace.cachedTextEntries()).isZero();
    }

    @Test
    void explicitInvalidationCoversDirectTextWrites() throws Exception {
        Path file = root.resolve("sidecar.json");
        Files.write(file, "old".getBytes(StandardCharsets.UTF_8));
        UpgradeWorkspace workspace = new UpgradeWorkspace(root);
        assertThat(workspace.readText("sidecar.json", "test")).isEqualTo("old");
        Files.write(file, "new".getBytes(StandardCharsets.UTF_8));
        workspace.invalidateReadCache();
        assertThat(workspace.readText("sidecar.json", "test")).isEqualTo("new");
    }

    @Test
    void indexedFileSnapshotTracksEveryControlledMutation() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root);
        assertThat(workspace.files()).isEmpty();

        workspace.writeNewText("first.json", "one");
        assertThat(workspace.files()).containsExactly("first.json");
        workspace.writeText("first.json", "two");
        assertThat(workspace.readText("first.json", "test")).isEqualTo("two");

        try (java.io.OutputStream out = workspace.newOutputStream("font.zip", StandardOpenOption.CREATE_NEW)) {
            out.write(new byte[] {1, 2, 3});
        }
        assertThat(workspace.files()).containsExactly("first.json", "font.zip");

        workspace.copyFile("first.json", "copy.json");
        assertThat(workspace.files()).containsExactly("copy.json", "first.json", "font.zip");
        workspace.writeText("first.json", "three");
        workspace.copyFileReplacing("first.json", "copy.json");
        assertThat(workspace.readText("copy.json", "test")).isEqualTo("three");

        Path staged = root.resolveSibling(root.getFileName().toString() + "-staged");
        Files.write(staged, new byte[] {4, 5, 6});
        workspace.moveStagedFile(staged, "moved.png", java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        assertThat(workspace.files()).containsExactly("copy.json", "first.json", "font.zip", "moved.png");

        workspace.moveFiles(Collections.singletonMap("moved.png", "renamed.png"));
        assertThat(workspace.files()).contains("renamed.png").doesNotContain("moved.png");
        workspace.deleteFile("renamed.png");
        assertThat(workspace.files()).doesNotContain("renamed.png");
        Files.deleteIfExists(staged);
    }
}
