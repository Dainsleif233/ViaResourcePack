package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceSourceTest {
    @TempDir
    Path root;

    @Test
    void snapshotsFilesAndDirectoriesWithoutCopyingContents() throws Exception {
        Files.createDirectories(root.resolve("assets/minecraft"));
        Files.createDirectories(root.resolve("empty"));
        Files.write(root.resolve("assets/minecraft/a.json"), "a".getBytes(StandardCharsets.UTF_8));
        Files.write(root.resolve("z.txt"), "z".getBytes(StandardCharsets.UTF_8));

        DirectoryWorkspaceSource source = new DirectoryWorkspaceSource(root);
        assertThat(source.files()).containsExactly("assets/minecraft/a.json", "z.txt");
        assertThat(source.directories()).containsExactly("assets/", "assets/minecraft/", "empty/");
        assertThat(source.hasFile("assets/minecraft/a.json")).isTrue();
        assertThat(source.hasDirectory("empty")).isTrue();
        assertThat(source.size("z.txt")).isEqualTo(1L);

        Files.write(root.resolve("later.txt"), "later".getBytes(StandardCharsets.UTF_8));
        assertThat(source.files()).doesNotContain("later.txt");
        try (java.io.InputStream input = source.openInputStream("assets/minecraft/a.json")) {
            assertThat(input.read()).isEqualTo('a');
        }
        source.close();
    }
}