package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import top.syshub.viarp.io.ZipTool;

class UpgradeWorkspaceChangeSetTest {
    @TempDir
    Path root;

    @Test
    void stagesSmallTextUntilAPathReaderOrFinalFlushNeedsDisk() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root, true);
        workspace.writeNewText("first.json", "{\"value\":1}");
        assertThat(root.resolve("first.json")).doesNotExist();
        assertThat(workspace.files()).containsExactly("first.json");
        assertThat(workspace.readText("first.json", "test")).isEqualTo("{\"value\":1}");
        assertThat(root.resolve("first.json")).doesNotExist();

        workspace.writeText("first.json", "{\"value\":2}");
        assertThat(workspace.pendingTextEntries()).isEqualTo(1);
        workspace.path("first.json");
        assertThat(new String(Files.readAllBytes(root.resolve("first.json")), StandardCharsets.UTF_8))
                .isEqualTo("{\"value\":2}");
        assertThat(workspace.pendingTextEntries()).isZero();

        workspace.writeText("first.json", "{\"value\":3}");
        workspace.flushPendingWrites();
        assertThat(new String(Files.readAllBytes(root.resolve("first.json")), StandardCharsets.UTF_8))
                .isEqualTo("{\"value\":3}");
        assertThat(workspace.pendingTextBytes()).isZero();
    }

    @Test
    void flushesLeastRecentlyUsedChangesToStayWithinTheMemoryBudget() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root, true);
        char[] value = new char[1_100_000];
        Arrays.fill(value, 'x');
        String text = new String(value);
        for (int i = 0; i < 4; i++) {
            workspace.writeNewText("" + i + ".txt", text);
        }

        assertThat(workspace.pendingTextBytes()).isLessThanOrEqualTo(8 * 1024 * 1024);
        assertThat(workspace.pendingTextEntries()).isEqualTo(3);
        assertThat(root.resolve("0.txt")).exists();
        assertThat(root.resolve("3.txt")).doesNotExist();

        workspace.flushPendingWrites();
        assertThat(workspace.pendingTextEntries()).isZero();
        for (int i = 0; i < 4; i++) {
            assertThat(new String(Files.readAllBytes(root.resolve("" + i + ".txt")), StandardCharsets.UTF_8))
                    .hasSize(value.length);
        }
    }

    @Test
    void keepsCreateNewAndCopyReplacementSemanticsAcrossPendingChanges() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root, true);
        workspace.writeNewText("source.txt", "new");
        workspace.copyFileReplacing("source.txt", "target.txt");
        assertThat(workspace.readText("target.txt", "test")).isEqualTo("new");
        assertThatThrownBy(() -> workspace.writeNewText("target.txt", "again"))
                .isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
        workspace.flushPendingWrites();
        assertThat(new String(Files.readAllBytes(root.resolve("target.txt")), StandardCharsets.UTF_8))
                .isEqualTo("new");
    }

    @Test
    void largeDirectWriteSupersedesAnOlderPendingValueForTheSamePath() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root, true);
        workspace.writeNewText("value.txt", "old");
        char[] large = new char[4 * 1024 * 1024 + 1];
        Arrays.fill(large, 'n');

        workspace.writeText("value.txt", new String(large));
        assertThat(workspace.pendingTextEntries()).isZero();
        assertThat(Files.size(root.resolve("value.txt"))).isEqualTo(large.length);
        workspace.flushPendingWrites();
        assertThat(Files.size(root.resolve("value.txt"))).isEqualTo(large.length);
    }

    @Test
    void streamsStagedTextDirectlyIntoZipWithoutFlushingTheWorkspace() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root, true);
        workspace.writeNewText("pending.json", "{\"from\":\"memory\"}");
        Files.write(root.resolve("physical.txt"), "disk".getBytes(StandardCharsets.UTF_8));
        Path zip = root.resolveSibling(root.getFileName().toString() + "-view.zip");

        ZipTool.pack(workspace, zip, ZipTool.NO_COMPRESSION);

        assertThat(root.resolve("pending.json")).doesNotExist();
        try (ZipFile packed = new ZipFile(zip.toFile())) {
            assertThat(packed.size()).isEqualTo(2);
            assertThat(read(packed, "pending.json")).isEqualTo("{\"from\":\"memory\"}");
            assertThat(read(packed, "physical.txt")).isEqualTo("disk");
        }
        Path diskZip = root.resolveSibling(root.getFileName().toString() + "-disk.zip");
        workspace.flushPendingWrites();
        ZipTool.pack(root, diskZip, ZipTool.NO_COMPRESSION);
        assertThat(Files.readAllBytes(zip)).containsExactly(Files.readAllBytes(diskZip));
    }

    private static String read(ZipFile zip, String name) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = zip.getInputStream(zip.getEntry(name))) {
            byte[] buffer = new byte[1024];
            for (int count; (count = input.read(buffer)) != -1;) {
                bytes.write(buffer, 0, count);
            }
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }
}
