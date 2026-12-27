package top.syshub.viarp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.pack.PackSelection;

/** 模组外壳可观察行为：版本来源、配置加载/回退与 options.txt 选包。 */
class ModRuntimeBehaviorTest {

    @TempDir
    Path temp;

    @Test
    void versionComesFromBundledMetadata() {
        String version = ViaRpVersion.get();
        assertThat(version).isNotNull().isNotBlank();
        assertThat(version).doesNotContain("${");
    }

    @Test
    void configLoadsValuesAndFallsBackToDefaultsWhenOversized() throws IOException {
        Path valid = temp.resolve("valid.json");
        Files.write(valid, "{\"enabled\": false, \"verbose\": true}".getBytes(StandardCharsets.UTF_8));
        ViaRpConfig parsed = ViaRpConfig.loadOrCreate(valid);
        assertThat(parsed.enabled()).isFalse();
        assertThat(parsed.verbose()).isTrue();
        assertThat(parsed.convertLocalPacks()).isTrue();

        Path oversized = temp.resolve("oversized.json");
        StringBuilder json = new StringBuilder(70 * 1024);
        json.append("{\"enabled\": false, \"pad\": \"");
        for (int i = 0; i < 66 * 1024; i++) {
            json.append('a');
        }
        json.append("\"}");
        Files.write(oversized, json.toString().getBytes(StandardCharsets.UTF_8));

        ViaRpConfig fallback = ViaRpConfig.loadOrCreate(oversized);
        assertThat(fallback.enabled()).isTrue();
        assertThat(fallback.verbose()).isFalse();
    }

    @Test
    void recognizesSelectedPacksFromOptionsWithoutConfusingOtherLists() throws IOException {
        Path options = temp.resolve("options.txt");
        Files.write(options, ("resourcePacks:[\"vanilla\",\"fabric\",\"file/Faithful 64x.zip\"]\n"
                + "incompatibleResourcePacks:[\"file/old.zip\"]\n").getBytes(StandardCharsets.UTF_8));
        PackSelection selection = new PackSelection(options);
        assertThat(selection.isEnabled("Faithful 64x.zip")).isTrue();
        assertThat(selection.isEnabled("Some Other Pack.zip")).isFalse();
        assertThat(selection.isEnabled("old.zip")).isFalse();

        Path legacy = temp.resolve("legacy-options.txt");
        Files.write(legacy, "resourcePacks:[\"legacy.zip\"]\n".getBytes(StandardCharsets.UTF_8));
        assertThat(new PackSelection(legacy).isEnabled("legacy.zip")).isTrue();
    }

    @Test
    void treatsMissingOrMalformedOptionsAsNothingSelected() throws IOException {
        PackSelection missing = new PackSelection(temp.resolve("missing-options.txt"));
        assertThat(missing.isEnabled("anything.zip")).isFalse();
        assertThat(missing.selectedIds()).isEmpty();

        Path malformed = temp.resolve("malformed-options.txt");
        Files.write(malformed, "resourcePacks:not json at all\n".getBytes(StandardCharsets.UTF_8));
        assertThat(new PackSelection(malformed).isEnabled("anything.zip")).isFalse();
    }

    @Test
    void rereadsOptionsAfterChangeEvenWithSameSizeAndTimestamp() throws IOException {
        Path options = temp.resolve("options.txt");
        Files.write(options, "resourcePacks:[]\n".getBytes(StandardCharsets.UTF_8));
        PackSelection selection = new PackSelection(options);
        assertThat(selection.isEnabled("new.zip")).isFalse();

        Files.write(options, "resourcePacks:[\"file/new.zip\"]\n".getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(options, FileTime.fromMillis(System.currentTimeMillis() + 2000L));
        assertThat(selection.isEnabled("new.zip")).isTrue();

        long size = Files.size(options);
        FileTime timestamp = Files.getLastModifiedTime(options);
        Files.write(options, "resourcePacks:[\"file/old.zip\"]\n".getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(options, timestamp);
        assertThat(Files.size(options)).isEqualTo(size);
        assertThat(Files.getLastModifiedTime(options)).isEqualTo(timestamp);
        assertThat(selection.isEnabled("new.zip")).isFalse();
        assertThat(selection.isEnabled("old.zip")).isTrue();
    }
}