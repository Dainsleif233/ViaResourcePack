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
package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerPackShortcutTest {

    private static final String SHA1 = "0123456789abcdef0123456789abcdef01234567";

    @TempDir
    Path temp;

    @Test
    void skipsDownloadAndSuppliesCachedArtifactOnSha1Hit() {
        File keyFile = temp.resolve("url-sha1-key").toFile();
        Path cachedArtifact = temp.resolve("converted.zip");

        ServerPackShortcut.noteDeclaredHash(SHA1);
        boolean skip = ServerPackShortcut.shouldSkipDownload(keyFile, false, hash -> cachedArtifact);

        assertThat(skip).isTrue();
        assertThat(ServerPackShortcut.wasSubstituted(keyFile)).isTrue();
        assertThat(ServerPackShortcut.takeSubstitute(keyFile)).isEqualTo(cachedArtifact);
        assertThat(ServerPackShortcut.wasSubstituted(keyFile)).isFalse();
        assertThat(ServerPackShortcut.takeSubstitute(keyFile)).isNull();
    }

    @Test
    void fallsBackToNormalDownloadOnMissOrInvalidHashOrExistingUrlCache() {
        File keyFile = temp.resolve("url-key-2").toFile();

        ServerPackShortcut.noteDeclaredHash(SHA1);
        assertThat(ServerPackShortcut.shouldSkipDownload(keyFile, false, hash -> null)).isFalse();
        assertThat(ServerPackShortcut.wasSubstituted(keyFile)).isFalse();

        // Already on disk under URL key: skip download without substituting
        ServerPackShortcut.noteDeclaredHash(SHA1);
        assertThat(ServerPackShortcut.shouldSkipDownload(keyFile, true, hash -> temp.resolve("unused"))).isTrue();
        assertThat(ServerPackShortcut.wasSubstituted(keyFile)).isFalse();

        // Non-SHA1 hash must not query cache
        AtomicBoolean queried = new AtomicBoolean(false);
        ServerPackShortcut.noteDeclaredHash("not-a-sha1");
        assertThat(ServerPackShortcut.shouldSkipDownload(keyFile, false, hash -> {
            queried.set(true);
            return temp.resolve("unused");
        })).isFalse();
        assertThat(queried.get()).isFalse();
    }

    @Test
    void dropsStaleShortcutsWhenExceedingMaxEntries() {
        Path cachedArtifact = temp.resolve("cached.zip");
        File[] files = new File[33];
        for (int i = 0; i < files.length; i++) {
            files[i] = temp.resolve("key-" + i).toFile();
            ServerPackShortcut.noteDeclaredHash(SHA1);
            assertThat(ServerPackShortcut.shouldSkipDownload(files[i], false, hash -> cachedArtifact)).isTrue();
        }

        // The 33rd insertion triggered prune() before putting key-32, so earlier entries were dropped and key-32 remains.
        assertThat(ServerPackShortcut.wasSubstituted(files[0])).isFalse();
        assertThat(ServerPackShortcut.takeSubstitute(files[32])).isEqualTo(cachedArtifact);
    }
}
