package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import top.syshub.viarp.io.PathIo;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackFormat;

class UpgradeWorkspaceSourceBackedTest {
    @TempDir
    Path root;

    @Test
    void readsDirectorySourceWithoutCopyingUntilPathAccessAndKeepsSourceReadOnly() throws Exception {
        Path sourceRoot = root.resolve("source");
        Path workspaceRoot = root.resolve("workspace");
        Files.createDirectories(sourceRoot.resolve("assets/minecraft"));
        Files.write(sourceRoot.resolve("assets/minecraft/a.json"), "old".getBytes(StandardCharsets.UTF_8));
        UpgradeWorkspace workspace = new UpgradeWorkspace(workspaceRoot, new DirectoryWorkspaceSource(sourceRoot), true);

        assertThat(workspace.files()).containsExactly("assets/minecraft/a.json");
        assertThat(workspace.readText("assets/minecraft/a.json", "test")).isEqualTo("old");
        assertThat(workspaceRoot.resolve("assets/minecraft/a.json")).doesNotExist();

        Path materialized = workspace.path("assets/minecraft/a.json");
        Files.write(materialized, "new".getBytes(StandardCharsets.UTF_8));
        workspace.invalidateReadCache();
        assertThat(workspace.readText("assets/minecraft/a.json", "test")).isEqualTo("new");
        assertThat(new String(Files.readAllBytes(sourceRoot.resolve("assets/minecraft/a.json")),
                StandardCharsets.UTF_8)).isEqualTo("old");
    }

    @Test
    void deleteMoveAndRecreateUpdateTheLogicalSourceOverlay() throws Exception {
        Path sourceRoot = root.resolve("source");
        Path workspaceRoot = root.resolve("workspace");
        Files.createDirectories(sourceRoot.resolve("folder"));
        Files.write(sourceRoot.resolve("folder/old.txt"), "move".getBytes(StandardCharsets.UTF_8));
        Files.write(sourceRoot.resolve("remove.txt"), "remove".getBytes(StandardCharsets.UTF_8));
        UpgradeWorkspace workspace = new UpgradeWorkspace(workspaceRoot, new DirectoryWorkspaceSource(sourceRoot), true);

        workspace.moveFiles(Collections.singletonMap("folder/old.txt", "new.txt"));
        workspace.deleteFile("remove.txt");
        assertThat(workspace.files()).containsExactly("new.txt");
        assertThat(workspace.hasFile("folder/old.txt")).isFalse();
        assertThat(workspace.hasFile("remove.txt")).isFalse();
        assertThat(workspace.readText("new.txt", "test")).isEqualTo("move");
        assertThat(sourceRoot.resolve("folder/old.txt")).exists();

        workspace.writeNewText("remove.txt", "recreated");
        assertThat(workspace.readText("remove.txt", "test")).isEqualTo("recreated");
        workspace.materializeAll();
        assertThat(workspaceRoot.resolve("new.txt")).exists();
        assertThat(workspaceRoot.resolve("remove.txt")).exists();
        assertThat(workspaceRoot.resolve("folder/old.txt")).doesNotExist();
    }

    @Test
    void sourceBackedMigrationPublishesTheSameZipAsMaterializedMigration() throws Exception {
        Path sourceRoot = root.resolve("source");
        Path copyRoot = root.resolve("copy");
        Files.createDirectories(sourceRoot.resolve("assets/example"));
        Files.write(sourceRoot.resolve("pack.mcmeta"),
                "{\"pack\":{\"pack_format\":32,\"description\":\"test\"}}"
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(sourceRoot.resolve("assets/example/value.txt"), "unchanged".getBytes(StandardCharsets.UTF_8));
        PackInput input = PackInput.inspect(sourceRoot, false);
        PathIo.copyDirectory(sourceRoot, copyRoot);
        ResourcePackUpgrader.upgrade(copyRoot, input, PackFormat.of(33), false);
        Path expectedZip = root.resolve("expected.zip");
        ZipTool.pack(copyRoot, expectedZip, ZipTool.NO_COMPRESSION);

        Path zipSource = root.resolve("source.zip");
        ZipTool.pack(sourceRoot, zipSource, ZipTool.DEFAULT_COMPRESSION);
        PackInput zipInput = PackInput.inspect(zipSource, true);
        Path zipOverlayRoot = root.resolve("zip-overlay");
        ResourcePackUpgrader.UpgradeSession zipSession = ResourcePackUpgrader.prepareZip(zipSource, zipOverlayRoot,
                zipInput, PackFormat.of(33), false);
        Path zipOutput = root.resolve("zip-output.zip");
        try {
            assertThat(zipOverlayRoot.resolve("assets/example/value.txt")).doesNotExist();
            ZipTool.pack(zipSession.resources(), zipOutput, ZipTool.NO_COMPRESSION);
        } finally {
            zipSession.close();
        }
        assertThat(PathIo.sha1(zipOutput)).isEqualTo(PathIo.sha1(expectedZip));

        Path overlayRoot = root.resolve("overlay");
        ResourcePackUpgrader.UpgradeSession session = ResourcePackUpgrader.prepareDirectory(sourceRoot, overlayRoot,
                input, PackFormat.of(33), false);
        Path actualZip = root.resolve("actual.zip");
        try {
            ZipTool.pack(session.resources(), actualZip, ZipTool.NO_COMPRESSION);
        } finally {
            session.close();
        }
        assertThat(PathIo.sha1(actualZip)).isEqualTo(PathIo.sha1(expectedZip));
    }
}
