/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
