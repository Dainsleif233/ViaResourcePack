package top.syshub.viarp.io;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PathIoTest {

    @TempDir
    Path temp;

    @Test
    void hashesTheCopiedBytesUsingTheSameOrderAndLayoutAsTheSource() throws IOException {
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
    void detectsSourceChangesBetweenFingerprintAndCopy() throws IOException {
        Path source = Files.createDirectory(temp.resolve("source"));
        Path file = source.resolve("data.txt");
        Files.write(file, new byte[] {1});
        String before = PathIo.sha1(source);
        Files.write(file, new byte[] {2});

        Path copy = temp.resolve("copy");
        assertThat(PathIo.copyDirectoryAndSha1(source, copy)).isNotEqualTo(before).isEqualTo(PathIo.sha1(copy));
    }
}
