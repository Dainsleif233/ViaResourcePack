package top.syshub.viarp.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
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
        try (ZipFile archive = new ZipFile(zipA.toFile())) {
            List<String> names = new ArrayList<String>();
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                names.add(entries.nextElement().getName());
            }
            assertThat(names).containsExactly("assets/minecraft/a.txt", "z.txt");
        }

        Path extracted = temp.resolve("extracted");
        ZipTool.extract(zipA, extracted);
        assertThat(Files.readString(extracted.resolve("assets/minecraft/a.txt"))).isEqualTo("first");
        assertThat(Files.readString(extracted.resolve("z.txt"))).isEqualTo("last");
    }

    @Test
    void noCompressionLevelWritesEveryEntryAsStored() throws IOException {
        Path tree = temp.resolve("stored");
        writeFile(tree.resolve("assets/minecraft/lang/en_us.json"), "{\"key\":\"value\"}");
        writeFile(tree.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":104}}");
        Path zip = temp.resolve("stored.zip");
        ZipTool.pack(tree, zip, ZipTool.NO_COMPRESSION);

        try (ZipFile archive = new ZipFile(zip.toFile())) {
            assertThat(archive.size()).isEqualTo(2);
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
                assertThat(entry.getCompressedSize()).isEqualTo(entry.getSize());
                assertThat(entry.getSize()).isEqualTo(Files.size(tree.resolve(entry.getName())));
            }
            ZipEntry metadata = archive.getEntry("pack.mcmeta");
            assertThat(metadata).isNotNull();
            assertThat(new String(archive.getInputStream(metadata).readAllBytes(), StandardCharsets.UTF_8))
                    .isEqualTo(Files.readString(tree.resolve("pack.mcmeta")));
        }
    }

    @Test
    void extractsSmallLargeAndEmptyFilesWithSharedAndExplicitDirectories() throws IOException {
        Path zip = temp.resolve("mixed.zip");
        byte[] large = new byte[65537];
        large[65536] = 15;
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            putDeflated(out, "assets/nested/small.txt", new byte[] {1, 2, 3});
            putDeflated(out, "assets/nested/empty.txt", new byte[0]);
            putDeflated(out, "assets/nested/large.bin", large);
            putDeflated(out, "assets/nested/", new byte[0]);
            putDeflated(out, "assets/empty/", new byte[0]);
        }

        Path target = temp.resolve("mixed");
        ZipTool.extract(zip, target);

        assertThat(Files.readAllBytes(target.resolve("assets/nested/small.txt"))).containsExactly(1, 2, 3);
        assertThat(target.resolve("assets/nested/empty.txt")).isEmptyFile();
        assertThat(Files.readAllBytes(target.resolve("assets/nested/large.bin"))).isEqualTo(large);
        assertThat(target.resolve("assets/empty")).isDirectory();
    }

    @Test
    void opensIndexedZipViewAndVerifiesEntryCrcWhenReadToEnd() throws IOException {
        Path source = temp.resolve("view-source");
        writeFile(source.resolve("nested/a.txt"), "alpha");
        writeFile(source.resolve("z.txt"), "omega");
        Path zip = temp.resolve("view.zip");
        ZipTool.pack(source, zip, ZipTool.NO_COMPRESSION);

        try (ZipTool.ZipResourceView view = ZipTool.openResourceView(zip)) {
            assertThat(view.files()).containsExactly("nested/a.txt", "z.txt");
            assertThat(view.directories()).contains("nested/");
            assertThat(view.hasFile("nested/a.txt")).isTrue();
            assertThat(view.hasDirectory("nested")).isTrue();
            assertThat(view.size("nested/a.txt")).isEqualTo(5);
            try (InputStream input = view.openInputStream("nested/a.txt")) {
                assertThat(new String(input.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("alpha");
            }
        }

        byte[] bytes = Files.readAllBytes(zip);
        ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int dataOffset = 30 + Short.toUnsignedInt(header.getShort(26)) + Short.toUnsignedInt(header.getShort(28));
        bytes[dataOffset] ^= 1;
        Files.write(zip, bytes);
        try (ZipTool.ZipResourceView view = ZipTool.openResourceView(zip)) {
            try (InputStream input = view.openInputStream("nested/a.txt")) {
                assertThatThrownBy(input::readAllBytes)
                        .isInstanceOf(IOException.class)
                        .hasMessageContaining("size or checksum");
            }
        }
    }

    @Test
    void rejectsSmallStoredEntryWithWrongChecksumBeforeWritingIt() throws IOException {
        Path source = temp.resolve("valid");
        writeFile(source.resolve("small.txt"), "contents");
        Path zip = temp.resolve("bad-crc.zip");
        ZipTool.pack(source, zip, ZipTool.NO_COMPRESSION);
        byte[] bytes = Files.readAllBytes(zip);
        ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int dataOffset = 30 + Short.toUnsignedInt(header.getShort(26)) + Short.toUnsignedInt(header.getShort(28));
        bytes[dataOffset] ^= 1;
        Files.write(zip, bytes);

        Path target = temp.resolve("bad-crc");
        assertThatThrownBy(() -> ZipTool.extract(zip, target))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("size or checksum");
        assertThat(target.resolve("small.txt")).doesNotExist();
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
    void packWithCompressionLevelUsesStoredForZeroAndDeflateForOneToNine() throws IOException {
        Path tree = temp.resolve("levels");
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            content.append("abcdefghij");
        }
        writeFile(tree.resolve("data.txt"), content.toString());

        Path stored = temp.resolve("level-0.zip");
        Path fast = temp.resolve("level-1.zip");
        Path best = temp.resolve("level-9.zip");
        Path defaultZip = temp.resolve("default.zip");
        ZipTool.pack(tree, stored, ZipTool.NO_COMPRESSION);
        ZipTool.pack(tree, fast, 1);
        ZipTool.pack(tree, best, ZipTool.BEST_COMPRESSION);
        ZipTool.pack(tree, defaultZip);

        long uncompressedSize = Files.size(tree.resolve("data.txt"));
        try (ZipFile archive = new ZipFile(stored.toFile())) {
            ZipEntry entry = archive.getEntry("data.txt");
            assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
            assertThat(entry.getCompressedSize()).isEqualTo(entry.getSize()).isEqualTo(uncompressedSize);
        }
        long fastSize = deflatedDataSize(fast, uncompressedSize);
        long bestSize = deflatedDataSize(best, uncompressedSize);
        deflatedDataSize(defaultZip, uncompressedSize);
        assertThat(bestSize).isLessThan(fastSize);
    }

    @Test
    void rejectsCompressionLevelsOutsideTheDeflaterRange() {
        assertThat(ZipTool.isValidCompressionLevel(ZipTool.DEFAULT_COMPRESSION)).isTrue();
        assertThat(ZipTool.isValidCompressionLevel(ZipTool.NO_COMPRESSION)).isTrue();
        assertThat(ZipTool.isValidCompressionLevel(ZipTool.BEST_COMPRESSION)).isTrue();
        assertThat(ZipTool.isValidCompressionLevel(-2)).isFalse();
        assertThat(ZipTool.isValidCompressionLevel(10)).isFalse();
        assertThatThrownBy(() -> ZipTool.pack(temp, temp.resolve("low.zip"), -2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("compressionLevel");
        assertThatThrownBy(() -> ZipTool.pack(temp, temp.resolve("high.zip"), 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("compressionLevel");
    }

    @Test
    void rejectsTraversalAndBackslashEntries() throws IOException {
        Path traversal = temp.resolve("traversal.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(traversal))) {
            out.putNextEntry(new ZipEntry("../escape.txt"));
            out.write("bad".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> ZipTool.extract(traversal, temp.resolve("out1")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Invalid ZIP entry path");
        assertThatThrownBy(() -> ZipTool.openResourceView(traversal))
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
        assertThatThrownBy(() -> ZipTool.openResourceView(backslash))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Invalid ZIP entry path");
    }

    @Test
    void rejectsCaseAndFileDirectoryCollisions() throws IOException {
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
        assertThatThrownBy(() -> ZipTool.openResourceView(caseCollision))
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
        assertThatThrownBy(() -> ZipTool.openResourceView(dirCollision))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Conflicting ZIP entry path");
    }

    private static void putDeflated(ZipOutputStream out, String name, byte[] contents) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(contents);
        out.closeEntry();
    }

    private static void writeFile(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static long deflatedDataSize(Path zip, long expectedSize) throws IOException {
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            ZipEntry entry = archive.getEntry("data.txt");
            assertThat(entry.getMethod()).isEqualTo(ZipEntry.DEFLATED);
            assertThat(entry.getSize()).isEqualTo(expectedSize);
            assertThat(entry.getCompressedSize()).isLessThan(expectedSize);
            return entry.getCompressedSize();
        }
    }
}
