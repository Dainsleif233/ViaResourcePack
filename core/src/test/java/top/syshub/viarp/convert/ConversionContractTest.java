package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.io.ResourceFileView;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackFormat;

/**
 * 公开转换入口的行为契约：目录/ZIP 输入只读、按需物化、结果一致、可直接从资源视图发布。
 */
class ConversionContractTest extends PackUpgradeFixture {

    private static final String BLIT = "assets/minecraft/shaders/core/blit_screen";
    private static final String CUSTOM = "assets/example/custom.txt";

    @Test
    void prepareDirectoryReadsAMigrationFromAReadOnlySource() throws IOException {
        Path source = temp.resolve("source");
        writeText("source/pack.mcmeta", "{\"pack\":{\"pack_format\":33,\"description\":\"test\"}}");
        writeText("source/" + BLIT + ".json", "{}");
        writeText("source/" + BLIT + ".vsh", "#version 330\n");
        writeText("source/" + BLIT + ".fsh", "#version 330\n");
        writeText("source/" + CUSTOM, "author content");
        String sourceHashBefore = top.syshub.viarp.io.PathIo.sha1(source);

        Path work = temp.resolve("work");
        ResourcePackUpgrader.UpgradeSession session = ResourcePackUpgrader.prepareDirectory(
                source, work, PackInput.inspect(source, false), PackFormat.of(34), false);
        try {
            ResourceFileView resources = session.resources();
            assertThat(resources.files()).contains("pack.mcmeta", CUSTOM);
            assertThat(resources.files()).doesNotContain(BLIT + ".vsh", BLIT + ".fsh", BLIT + ".json");
            try (InputStream in = resources.openInputStream(CUSTOM)) {
                assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("author content");
            }
            assertThat(session.warnings()).isNotEmpty();
        } finally {
            session.close();
        }

        assertThat(top.syshub.viarp.io.PathIo.sha1(source)).isEqualTo(sourceHashBefore);
        assertThat(Files.readString(source.resolve(CUSTOM), StandardCharsets.UTF_8)).isEqualTo("author content");
    }

    @Test
    void directoryAndZipInputsProduceTheSameLogicalResources() throws IOException {
        Path source = temp.resolve("source");
        writeText("source/pack.mcmeta", "{\"pack\":{\"pack_format\":33,\"description\":\"test\"}}");
        writeText("source/" + BLIT + ".json", "{}");
        writeText("source/" + BLIT + ".vsh", "#version 330\n");
        writeText("source/" + BLIT + ".fsh", "#version 330\n");
        writeText("source/" + CUSTOM, "author content");
        Path archive = temp.resolve("input.zip");
        ZipTool.pack(source, archive, ZipTool.NO_COMPRESSION);
        String archiveHashBefore = top.syshub.viarp.io.PathIo.sha1(archive);

        ResourcePackUpgrader.UpgradeSession fromDirectory = ResourcePackUpgrader.prepareDirectory(
                source, temp.resolve("work-dir"), PackInput.inspect(source, false), PackFormat.of(34), false);
        ResourcePackUpgrader.UpgradeSession fromZip = ResourcePackUpgrader.prepareZip(
                archive, temp.resolve("work-zip"), PackInput.inspect(archive, true), PackFormat.of(34), false);
        try {
            assertThat(readAll(fromZip.resources())).isEqualTo(readAll(fromDirectory.resources()));
        } finally {
            fromDirectory.close();
            fromZip.close();
        }
        assertThat(top.syshub.viarp.io.PathIo.sha1(archive)).isEqualTo(archiveHashBefore);
    }

    @Test
    void aPreparedResourceViewCanBePublishedDirectlyAsStoredZip() throws IOException {
        Path source = temp.resolve("source");
        writeText("source/pack.mcmeta", "{\"pack\":{\"pack_format\":33,\"description\":\"test\"}}");
        writeText("source/" + BLIT + ".json", "{}");
        writeText("source/" + BLIT + ".vsh", "#version 330\n");
        writeText("source/" + BLIT + ".fsh", "#version 330\n");
        writeText("source/" + CUSTOM, "author content");
        Path work = temp.resolve("work");
        Path output = temp.resolve("published.zip");

        ResourcePackUpgrader.UpgradeSession session = ResourcePackUpgrader.prepareDirectory(
                source, work, PackInput.inspect(source, false), PackFormat.of(34), false);
        try {
            ZipTool.pack(session.resources(), output, ZipTool.NO_COMPRESSION);
        } finally {
            session.close();
        }

        try (ZipFile zip = new ZipFile(output.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
                assertThat(entry.getCompressedSize()).isEqualTo(entry.getSize());
            }
            assertThat(zip.getEntry(CUSTOM)).isNotNull();
            assertThat(zip.getEntry(BLIT + ".vsh")).isNull();
            assertThat(new String(zip.getInputStream(zip.getEntry(CUSTOM)).readAllBytes(), StandardCharsets.UTF_8))
                    .isEqualTo("author content");
        }
    }

    @Test
    void prepareDirectoryRejectsAnOutputThatOverlapsTheSource() throws IOException {
        Path source = temp.resolve("source");
        writeText("source/pack.mcmeta", "{\"pack\":{\"pack_format\":33,\"description\":\"test\"}}");

        assertThatThrownBy(() -> ResourcePackUpgrader.prepareDirectory(
                source, source.resolve("work"), PackInput.inspect(source, false), PackFormat.of(34), false))
                .isInstanceOf(IOException.class);
    }

    private static TreeMap<String, String> readAll(ResourceFileView view) throws IOException {
        TreeMap<String, String> result = new TreeMap<String, String>();
        List<String> files = new ArrayList<String>(view.files());
        for (String file : files) {
            try (InputStream in = view.openInputStream(file)) {
                result.put(file, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return result;
    }
}
