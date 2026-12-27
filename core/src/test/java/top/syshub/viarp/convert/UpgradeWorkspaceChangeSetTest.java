package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
}
