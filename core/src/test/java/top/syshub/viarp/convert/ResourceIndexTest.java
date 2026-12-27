package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResourceIndexTest {

    @TempDir
    Path root;

    @Test
    void indexesPathsOnceAndSelectsByExactPrefixSuffixAndNamespace() throws Exception {
        write("assets/minecraft/models/block/a.json");
        write("assets/minecraft/models/item/a.json");
        write("assets/custom/models/block/a.json");
        write("data/minecraft/tags/example.json");

        ResourceIndex index = new ResourceIndex(root);
        assertThat(index.files()).containsExactly(
                "assets/custom/models/block/a.json",
                "assets/minecraft/models/block/a.json",
                "assets/minecraft/models/item/a.json",
                "data/minecraft/tags/example.json");
        assertThat(index.select(new ResourceIndex.Query().prefix("assets/minecraft/models/").suffix(".json")))
                .containsExactly("assets/minecraft/models/block/a.json", "assets/minecraft/models/item/a.json");
        assertThat(index.select(new ResourceIndex.Query().namespace("custom").prefix("assets/custom/models/block/")))
                .containsExactly("assets/custom/models/block/a.json");
        assertThat(index.select(new ResourceIndex.Query().exact("assets/minecraft/models/block/a.json")))
                .containsExactly("assets/minecraft/models/block/a.json");
    }

    @Test
    void invalidationSeesFilesAddedAfterTheSnapshot() throws Exception {
        write("assets/minecraft/a.txt");
        ResourceIndex index = new ResourceIndex(root);
        assertThat(index.files()).containsExactly("assets/minecraft/a.txt");
        write("assets/minecraft/b.txt");
        assertThat(index.files()).containsExactly("assets/minecraft/a.txt");
        index.invalidate();
        assertThat(index.files()).containsExactly("assets/minecraft/a.txt", "assets/minecraft/b.txt");
    }

    @Test
    void freshSelectionRefreshesExternalWritesAtRuleBoundaries() throws Exception {
        write("assets/minecraft/shaders/core/lightmap.fsh");
        ResourceIndex index = new ResourceIndex(root);
        assertThat(index.selectFresh(new ResourceIndex.Query().namespace("minecraft")
                .prefix("assets/minecraft/shaders/core/").suffix("lightmap.fsh")))
                .containsExactly("assets/minecraft/shaders/core/lightmap.fsh");
        write("assets/minecraft/shaders/core/lightmap.fsh.mcmeta");
        assertThat(index.selectFresh(new ResourceIndex.Query().namespace("minecraft")
                .prefix("assets/minecraft/shaders/core/").suffix(".mcmeta")))
                .containsExactly("assets/minecraft/shaders/core/lightmap.fsh.mcmeta");
    }

    @Test
    void freshSelectionInvalidatesSnapshotWhenItsPrefixIsAbsent() throws Exception {
        write("assets/minecraft/removed.txt");
        ResourceIndex index = new ResourceIndex(root);
        assertThat(index.files()).containsExactly("assets/minecraft/removed.txt");
        Files.delete(root.resolve("assets/minecraft/removed.txt"));

        assertThat(index.selectFresh(new ResourceIndex.Query().prefix("assets/custom/"))).isEmpty();
        assertThat(index.files()).isEmpty();
    }

    @Test
    void workspaceMutatorsInvalidateTheSharedIndex() throws Exception {
        UpgradeWorkspace workspace = new UpgradeWorkspace(root);
        workspace.writeNewText("assets/minecraft/a.txt", "a");
        assertThat(workspace.resourceIndex().files()).containsExactly("assets/minecraft/a.txt");
        workspace.writeNewText("assets/minecraft/b.txt", "b");
        assertThat(workspace.resourceIndex().files()).containsExactly("assets/minecraft/a.txt", "assets/minecraft/b.txt");
        workspace.deleteFile("assets/minecraft/a.txt");
        assertThat(workspace.resourceIndex().files()).containsExactly("assets/minecraft/b.txt");
    }

    @Test
    void rejectsTraversalAndMalformedQueries() {
        ResourceIndex.Query query = new ResourceIndex.Query();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> query.exact("../escape"))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> query.namespace("my/ns"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void write(String relative) throws Exception {
        Path file = root.resolve(relative.replace('/', java.io.File.separatorChar));
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[] {1});
    }
}
