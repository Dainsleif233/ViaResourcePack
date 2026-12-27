package top.syshub.viarp.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IoBehaviorTest {

    @TempDir
    Path temp;

    @Test
    void copyDirectoryAndSha1CopiesTreeAndMatchesSha1OfSourceAndCopy() throws IOException {
        Path source = Files.createDirectory(temp.resolve("source"));
        Files.createDirectories(source.resolve("z/sub/empty"));
        Files.write(source.resolve("z/sub/long.bin"), new byte[150000]);
        Files.write(source.resolve("z.txt"), new byte[0]);
        byte[] text = "旧包".getBytes(StandardCharsets.UTF_8);
        Files.write(source.resolve("a.txt"), text);

        Path copy = temp.resolve("copy");
        String hash = PathIo.copyDirectoryAndSha1(source, copy);

        assertThat(hash).isEqualTo("5e7cb75fe4a4b3b307ef1e2690d889789300636a")
                .isEqualTo(PathIo.sha1(source)).isEqualTo(PathIo.sha1(copy));
        assertThat(copy.resolve("z/sub/empty")).isDirectory();
        assertThat(copy.resolve("z.txt")).isEmptyFile();
        assertThat(Files.readAllBytes(copy.resolve("a.txt"))).isEqualTo(text);
    }

    @Test
    void fingerprintMatchesTheBytesActuallyCopiedWhenSourceChanges() throws IOException {
        Path source = Files.createDirectory(temp.resolve("source"));
        Path file = source.resolve("data.txt");
        Files.write(file, new byte[] {1});
        String before = PathIo.sha1(source);
        Files.write(file, new byte[] {2});

        Path copy = temp.resolve("copy");
        String copied = PathIo.copyDirectoryAndSha1(source, copy);

        assertThat(copied).isNotEqualTo(before).isEqualTo(PathIo.sha1(copy));
        assertThat(Files.readAllBytes(copy.resolve("data.txt"))).containsExactly(2);
    }

    @Test
    void packIsByteForByteReproducibleAndExtractRestoresContents() throws IOException {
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
            assertThat(entryNames(archive)).containsExactly("assets/minecraft/a.txt", "z.txt");
        }

        Path extracted = temp.resolve("extracted");
        ZipTool.extract(zipA, extracted);
        assertThat(Files.readString(extracted.resolve("assets/minecraft/a.txt"))).isEqualTo("first");
        assertThat(Files.readString(extracted.resolve("z.txt"))).isEqualTo("last");
    }

    @Test
    void packHonoursCompressionLevelsAndRejectsOutOfRangeValues() throws IOException {
        Path tree = temp.resolve("levels");
        String content = repeat("abcdefghij", 20000);
        writeFile(tree.resolve("data.txt"), content);
        long uncompressedSize = content.length();

        Path stored = temp.resolve("level-0.zip");
        Path fast = temp.resolve("level-1.zip");
        Path defaultZip = temp.resolve("default.zip");
        Path best = temp.resolve("level-9.zip");
        ZipTool.pack(tree, stored, ZipTool.NO_COMPRESSION);
        ZipTool.pack(tree, fast, 1);
        ZipTool.pack(tree, defaultZip);
        ZipTool.pack(tree, best, ZipTool.BEST_COMPRESSION);

        assertStoredDataSize(stored, "data.txt", uncompressedSize);
        long fastSize = assertDeflatedDataSize(fast, "data.txt", uncompressedSize);
        assertDeflatedDataSize(defaultZip, "data.txt", uncompressedSize);
        long bestSize = assertDeflatedDataSize(best, "data.txt", uncompressedSize);
        assertThat(bestSize).isLessThan(fastSize);

        assertThat(ZipTool.isValidCompressionLevel(ZipTool.DEFAULT_COMPRESSION)).isTrue();
        assertThat(ZipTool.isValidCompressionLevel(ZipTool.NO_COMPRESSION)).isTrue();
        assertThat(ZipTool.isValidCompressionLevel(ZipTool.BEST_COMPRESSION)).isTrue();
        assertThat(ZipTool.isValidCompressionLevel(-2)).isFalse();
        assertThat(ZipTool.isValidCompressionLevel(10)).isFalse();

        Path source = Files.createDirectory(temp.resolve("invalid-source"));
        Path low = temp.resolve("low.zip");
        Path high = temp.resolve("high.zip");
        assertThatThrownBy(() -> ZipTool.pack(source, low, -2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ZipTool.pack(source, high, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(low).doesNotExist();
        assertThat(high).doesNotExist();
    }

    @Test
    void extractRestoresSmallLargeAndEmptyEntriesWithExplicitDirectories() throws IOException {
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
    void extractRefusesNonEmptyTargetAndLeavesItsContentsUntouched() throws IOException {
        Path source = temp.resolve("src");
        writeFile(source.resolve("pack.mcmeta"), "{}");
        Path zip = temp.resolve("pack.zip");
        ZipTool.pack(source, zip);

        Path target = temp.resolve("target");
        writeFile(target.resolve("existing.txt"), "keep");

        assertThatThrownBy(() -> ZipTool.extract(zip, target))
                .isInstanceOf(IOException.class);
        assertThat(Files.readString(target.resolve("existing.txt"))).isEqualTo("keep");
        assertThat(target.resolve("pack.mcmeta")).doesNotExist();
    }

    @Test
    void corruptedEntryIsRejectedByExtractAndResourceView() throws IOException {
        Path source = temp.resolve("valid");
        writeFile(source.resolve("small.txt"), "contents");
        Path zip = temp.resolve("bad-crc.zip");
        ZipTool.pack(source, zip, ZipTool.NO_COMPRESSION);

        try (ZipTool.ZipResourceView view = ZipTool.openResourceView(zip)) {
            try (InputStream input = view.openInputStream("small.txt")) {
                assertThat(new String(input.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("contents");
            }
        }

        corruptFirstEntryData(zip);

        Path target = temp.resolve("bad-crc");
        assertThatThrownBy(() -> ZipTool.extract(zip, target))
                .isInstanceOf(IOException.class);
        assertThat(target.resolve("small.txt")).doesNotExist();

        try (ZipTool.ZipResourceView view = ZipTool.openResourceView(zip)) {
            assertThatThrownBy(() -> {
                try (InputStream input = view.openInputStream("small.txt")) {
                    input.readAllBytes();
                }
            }).isInstanceOf(IOException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"../escape.txt", "assets\\bad.txt", "assets/../bad.txt"})
    void extractAndResourceViewRejectUnsafeEntryPaths(String entryName) throws IOException {
        Path zip = temp.resolve("unsafe.zip");
        writeZip(zip, entryName, "bad");

        Path target = temp.resolve("out");
        assertThatThrownBy(() -> ZipTool.extract(zip, target))
                .isInstanceOf(IOException.class);
        assertEmptyDirectory(target);
        assertThatThrownBy(() -> ZipTool.openResourceView(zip))
                .isInstanceOf(IOException.class);
    }

    @Test
    void extractAndResourceViewRejectCaseAndFileDirectoryCollisions() throws IOException {
        assertConflictingZipRejected("case.zip", "assets/A.txt", "assets/a.txt");
        assertConflictingZipRejected("file-directory.zip", "assets/node", "assets/node/child.txt");
    }

    private void assertConflictingZipRejected(String zipName, String first, String second) throws IOException {
        Path zip = temp.resolve(zipName);
        writeZip(zip, first, "1", second, "2");

        Path target = temp.resolve("out-" + zipName);
        assertThatThrownBy(() -> ZipTool.extract(zip, target))
                .isInstanceOf(IOException.class);
        assertEmptyDirectory(target);
        assertThatThrownBy(() -> ZipTool.openResourceView(zip))
                .isInstanceOf(IOException.class);
    }

    private static void writeFile(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void putDeflated(ZipOutputStream out, String name, byte[] contents) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(contents);
        out.closeEntry();
    }

    private static List<String> entryNames(ZipFile archive) {
        List<String> names = new ArrayList<String>();
        Enumeration<? extends ZipEntry> entries = archive.entries();
        while (entries.hasMoreElements()) {
            names.add(entries.nextElement().getName());
        }
        return names;
    }

    private static void assertStoredDataSize(Path zip, String name, long expectedSize) throws IOException {
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            ZipEntry entry = archive.getEntry(name);
            assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
            assertThat(entry.getSize()).isEqualTo(expectedSize);
            assertThat(entry.getCompressedSize()).isEqualTo(expectedSize);
        }
    }

    private static long assertDeflatedDataSize(Path zip, String name, long expectedSize) throws IOException {
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            ZipEntry entry = archive.getEntry(name);
            assertThat(entry.getMethod()).isEqualTo(ZipEntry.DEFLATED);
            assertThat(entry.getSize()).isEqualTo(expectedSize);
            assertThat(entry.getCompressedSize()).isLessThan(expectedSize);
            return entry.getCompressedSize();
        }
    }

    private static void corruptFirstEntryData(Path zip) throws IOException {
        byte[] bytes = Files.readAllBytes(zip);
        ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int dataOffset = 30 + Short.toUnsignedInt(header.getShort(26)) + Short.toUnsignedInt(header.getShort(28));
        bytes[dataOffset] ^= 1;
        Files.write(zip, bytes);
    }

    private static void assertEmptyDirectory(Path directory) throws IOException {
        assertThat(directory).isDirectory();
        try (Stream<Path> entries = Files.list(directory)) {
            assertThat(entries.count()).isZero();
        }
    }

    private static void writeZip(Path zip, String... namesAndContents) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                putDeflated(out, namesAndContents[i],
                        namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static String repeat(String value, int times) {
        StringBuilder out = new StringBuilder(value.length() * times);
        for (int i = 0; i < times; i++) {
            out.append(value);
        }
        return out.toString();
    }
}
