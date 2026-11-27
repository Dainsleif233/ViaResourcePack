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
package top.syshub.viarp.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZipToolTest {

    @TempDir
    Path temp;

    @Test
    void packIsByteForByteReproducibleAcrossIndependentTrees() throws IOException {
        Path treeA = temp.resolve("a");
        Path treeB = temp.resolve("b");
        writeFile(treeA.resolve("z.txt"), "last");
        writeFile(treeA.resolve("assets/minecraft/a.txt"), "first");
        writeFile(treeB.resolve("assets/minecraft/a.txt"), "first");
        writeFile(treeB.resolve("z.txt"), "last");

        Path zipA = temp.resolve("out-a.zip");
        Path zipB = temp.resolve("out-b.zip");
        ZipTool.pack(treeA, zipA);
        ZipTool.pack(treeB, zipB);

        assertThat(Files.readAllBytes(zipA)).isEqualTo(Files.readAllBytes(zipB));

        Path extracted = temp.resolve("extracted");
        ZipTool.extract(zipA, extracted);
        assertThat(Files.readString(extracted.resolve("assets/minecraft/a.txt"))).isEqualTo("first");
        assertThat(Files.readString(extracted.resolve("z.txt"))).isEqualTo("last");
    }

    @Test
    void extractRejectsNonEmptyTargetDirectory() throws IOException {
        Path source = temp.resolve("src");
        writeFile(source.resolve("pack.mcmeta"), "{}");
        Path zip = temp.resolve("pack.zip");
        ZipTool.pack(source, zip);

        Path target = temp.resolve("target");
        writeFile(target.resolve("existing.txt"), "keep");

        assertThatThrownBy(() -> ZipTool.extract(zip, target))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("empty");
    }

    @Test
    void extractRejectsTraversalAndBackslashEntries() throws IOException {
        Path traversal = temp.resolve("traversal.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(traversal))) {
            out.putNextEntry(new ZipEntry("../escape.txt"));
            out.write("bad".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> ZipTool.extract(traversal, temp.resolve("out1")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Invalid ZIP entry path");

        Path backslash = temp.resolve("backslash.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(backslash))) {
            out.putNextEntry(new ZipEntry("assets\\bad.txt"));
            out.write("bad".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> ZipTool.extract(backslash, temp.resolve("out2")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Invalid ZIP entry path");
    }

    @Test
    void extractRejectsCaseAndFileDirectoryCollisions() throws IOException {
        Path caseCollision = temp.resolve("case.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(caseCollision))) {
            out.putNextEntry(new ZipEntry("assets/A.txt"));
            out.write("1".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("assets/a.txt"));
            out.write("2".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> ZipTool.extract(caseCollision, temp.resolve("out-case")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Conflicting ZIP entry path");

        Path dirCollision = temp.resolve("dir.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(dirCollision))) {
            out.putNextEntry(new ZipEntry("assets/node"));
            out.write("file".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("assets/node/child.txt"));
            out.write("child".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> ZipTool.extract(dirCollision, temp.resolve("out-dir")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Conflicting ZIP entry path");
    }

    private static void writeFile(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
