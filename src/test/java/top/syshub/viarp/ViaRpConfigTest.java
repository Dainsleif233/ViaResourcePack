package top.syshub.viarp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ViaRpConfigTest {

    @TempDir
    Path temp;

    @Test
    void loadsValidConfigAndFallsBackToDefaultsWhenOversized() throws IOException {
        Path valid = temp.resolve("valid.json");
        Files.write(valid, "{\"enabled\": false, \"verbose\": true}".getBytes(StandardCharsets.UTF_8));
        ViaRpConfig parsed = ViaRpConfig.loadOrCreate(valid);
        assertThat(parsed.enabled()).isFalse();
        assertThat(parsed.verbose()).isTrue();
        assertThat(parsed.convertLocalPacks()).isTrue();

        Path oversized = temp.resolve("oversized.json");
        StringBuilder sb = new StringBuilder(70 * 1024);
        sb.append("{\"enabled\": false, \"pad\": \"");
        for (int i = 0; i < 66 * 1024; i++) {
            sb.append('a');
        }
        sb.append("\"}");
        Files.write(oversized, sb.toString().getBytes(StandardCharsets.UTF_8));

        ViaRpConfig fallback = ViaRpConfig.loadOrCreate(oversized);
        assertThat(fallback.enabled()).isTrue();
        assertThat(fallback.verbose()).isFalse();
    }
}
