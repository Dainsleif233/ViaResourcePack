package top.syshub.viarp.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.io.PathIo;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackFormat;

/** 纯转换公开 API 的可观察契约：识别、默认值、两种容器、覆盖策略、错误分类与源包只读。 */
class ViaResourcePackApiTest {

    private static final String BLIT = "assets/minecraft/shaders/core/blit_screen";

    @TempDir
    Path temp;

    @Test
    void exposesLatestTargetAndSupportedFormats() {
        List<PackFormat> targets = ViaResourcePack.supportedTargets();

        assertThat(ViaResourcePack.latestTarget()).isEqualTo(PackFormat.of(104, 0));
        assertThat(targets).contains(PackFormat.of(1), PackFormat.of(34), PackFormat.of(65, 1), PackFormat.of(104, 0));
        assertThat(targets).doesNotContain(PackFormat.of(0), PackFormat.of(0, 1), PackFormat.of(27));
        for (int i = 1; i < targets.size(); i++) {
            assertThat(targets.get(i - 1)).isLessThan(targets.get(i));
        }
        assertThrows(UnsupportedOperationException.class, () -> targets.add(PackFormat.of(1)));
        assertThat(ViaResourcePack.version()).isNotBlank();
    }

    @Test
    void inspectsDirectoryZipAndLegacySourcesWithoutChangingThem() throws IOException {
        Path source = temp.resolve("dir-pack");
        createShadyPack(source, 33);
        String before = PathIo.sha1(source);

        PackInspection directory = ViaResourcePack.inspect(source, PackFormat.of(34));
        assertThat(directory.source()).isEqualTo(source.toAbsolutePath().normalize());
        assertThat(directory.inputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(directory.isRecognized()).isTrue();
        assertThat(directory.isLegacyTexturePack()).isFalse();
        assertThat(directory.format()).isEqualTo(PackFormat.of(33));
        assertThat(directory.target()).isEqualTo(PackFormat.of(34));
        assertThat(directory.isUpgradable()).isTrue();
        assertThat(ViaResourcePack.inspect(source, PackFormat.of(33)).isUpgradable()).isFalse();

        Path zip = temp.resolve("pack.zip");
        ZipTool.pack(source, zip);
        PackInspection zipped = ViaResourcePack.inspect(zip);
        assertThat(zipped.inputKind()).isEqualTo(PackFileKind.ZIP);
        assertThat(zipped.target()).isEqualTo(ViaResourcePack.latestTarget());
        assertThat(zipped.isRecognized()).isTrue();
        assertThat(zipped.isUpgradable()).isTrue();
        assertThat(PathIo.sha1(source)).isEqualTo(before);

        Path legacy = temp.resolve("legacy");
        write(legacy.resolve("terrain.png"), "legacy atlas bytes");
        PackInspection legacyInspection = ViaResourcePack.inspect(legacy);
        assertThat(legacyInspection.isRecognized()).isTrue();
        assertThat(legacyInspection.isLegacyTexturePack()).isTrue();
        assertThat(legacyInspection.format()).isEqualTo(PackFormat.of(0));
        assertThat(legacyInspection.isUpgradable()).isTrue();

        Path empty = temp.resolve("empty");
        Files.createDirectories(empty);
        PackInspection unknown = ViaResourcePack.inspect(empty);
        assertThat(unknown.isRecognized()).isFalse();
        assertThat(unknown.isLegacyTexturePack()).isFalse();
        assertThat(unknown.format()).isEqualTo(PackFormat.UNKNOWN);
        assertThat(unknown.isUpgradable()).isFalse();

        Path future = temp.resolve("future");
        write(future.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":999}}");
        assertThat(ViaResourcePack.inspect(future).isUpgradable()).isFalse();
    }

    @Test
    void rejectsInvalidInspectionTargetsAndUnreadableSources() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        assertThat(errorCode(() -> ViaResourcePack.inspect(source, PackFormat.of(27))))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.inspect(source, PackFormat.of(105, 0))))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.inspect(source, PackFormat.UNKNOWN)))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.inspect(temp.resolve("missing"))))
                .isEqualTo(ErrorCode.INVALID_SOURCE);

        Path notZip = temp.resolve("not-a-zip.txt");
        write(notZip, "plain text");
        assertThat(errorCode(() -> ViaResourcePack.inspect(notZip))).isEqualTo(ErrorCode.INVALID_SOURCE);

        Path broken = temp.resolve("broken-meta");
        write(broken.resolve("pack.mcmeta"), "{not json");
        assertThat(errorCode(() -> ViaResourcePack.inspect(broken))).isEqualTo(ErrorCode.INVALID_SOURCE);
    }

    @Test
    void convertsZipAndDirectoryWhilePreservingSources() throws IOException {
        Path source = temp.resolve("source");
        createShadyPack(source, 33);
        Path inputZip = temp.resolve("input.zip");
        ZipTool.pack(source, inputZip);
        String zipHash = PathIo.sha1(inputZip);
        Path outputZip = temp.resolve("out.zip");

        UpgradeResult zipResult = ViaResourcePack.convert(UpgradeRequest.builder(inputZip, outputZip)
                .target(PackFormat.of(34)).build());

        assertThat(zipResult.source()).isEqualTo(inputZip.toAbsolutePath().normalize());
        assertThat(zipResult.output()).isEqualTo(outputZip.toAbsolutePath().normalize());
        assertThat(zipResult.outputKind()).isEqualTo(PackFileKind.ZIP);
        assertThat(zipResult.sourceFormat()).isEqualTo(PackFormat.of(33));
        assertThat(zipResult.targetFormat()).isEqualTo(PackFormat.of(34));
        assertThat(zipResult.filesChanged()).isEqualTo(4);
        assertThat(zipResult.changedFiles()).containsExactly(
                BLIT + ".fsh", BLIT + ".json", BLIT + ".vsh", "pack.mcmeta");
        assertThat(zipResult.warnings()).isNotEmpty();
        assertThat(PathIo.sha1(inputZip)).isEqualTo(zipHash);
        assertThat(outputZip).isRegularFile();
        try (ZipFile zip = new ZipFile(outputZip.toFile())) {
            assertThat(zip.getEntry("pack.mcmeta")).isNotNull();
            assertThat(zip.getEntry(BLIT + ".vsh")).isNull();
            assertThat(zip.getEntry(BLIT + ".fsh")).isNull();
            assertThat(zip.getEntry(BLIT + ".json")).isNull();
        }
        assertThat(ViaResourcePack.inspect(outputZip, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));

        String sourceHash = PathIo.sha1(source);
        Path output = temp.resolve("output");
        UpgradeResult directoryResult = ViaResourcePack.convert(UpgradeRequest.builder(source, output)
                .target(PackFormat.of(34)).build());
        assertThat(directoryResult.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(directoryResult.filesChanged()).isEqualTo(4);
        assertThat(output.resolve(BLIT + ".vsh")).doesNotExist();
        assertThat(output.resolve(BLIT + ".fsh")).doesNotExist();
        assertThat(output.resolve(BLIT + ".json")).doesNotExist();
        assertThat(output.resolve("pack.mcmeta")).exists();
        assertThat(ViaResourcePack.inspect(output, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));
        assertThat(source.resolve(BLIT + ".vsh")).exists();
        assertThat(ViaResourcePack.inspect(source, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(33));
        assertThat(PathIo.sha1(source)).isEqualTo(sourceHash);
    }

    @Test
    void usesDefaultsConvertsAcrossKindsAndProducesReproducibleZip() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        Path defaultOutput = temp.resolve("default-output");

        UpgradeResult defaults = ViaResourcePack.convert(UpgradeRequest.builder(source, defaultOutput).build());
        assertThat(defaults.targetFormat()).isEqualTo(ViaResourcePack.latestTarget());
        assertThat(defaults.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(defaults.filesChanged()).isEqualTo(1);
        assertThat(defaults.changedFiles()).containsExactly("pack.mcmeta");
        assertThat(defaults.warnings()).isEmpty();
        assertThat(ViaResourcePack.inspect(defaultOutput).format()).isEqualTo(ViaResourcePack.latestTarget());

        Path zipOutput = temp.resolve("from-dir.zip");
        UpgradeResult toZip = ViaResourcePack.convert(UpgradeRequest.builder(source, zipOutput)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP).build());
        assertThat(toZip.outputKind()).isEqualTo(PackFileKind.ZIP);
        try (ZipFile zip = new ZipFile(zipOutput.toFile())) {
            assertThat(zip.getEntry("pack.mcmeta")).isNotNull();
            assertThat(zip.getEntry("assets/demo/textures/item/x.png")).isNotNull();
        }

        Path zipSource = temp.resolve("zip-source.zip");
        ZipTool.pack(source, zipSource);
        Path directoryOutput = temp.resolve("from-zip");
        UpgradeResult toDirectory = ViaResourcePack.convert(UpgradeRequest.builder(zipSource, directoryOutput)
                .target(PackFormat.of(34)).outputKind(PackFileKind.DIRECTORY).build());
        assertThat(toDirectory.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(directoryOutput.resolve("pack.mcmeta")).exists();
        assertThat(ViaResourcePack.inspect(directoryOutput, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));

        Path first = temp.resolve("first.zip");
        Path second = temp.resolve("second.zip");
        ViaResourcePack.convert(UpgradeRequest.builder(zipSource, first).target(ViaResourcePack.latestTarget()).build());
        ViaResourcePack.convert(UpgradeRequest.builder(zipSource, second).target(ViaResourcePack.latestTarget()).build());
        assertThat(PathIo.sha1(first)).isEqualTo(PathIo.sha1(second));
    }

    @Test
    void appliesCompressionLevelAndRejectsInvalidLevels() throws IOException {
        assertThat(UpgradeRequest.DEFAULT_COMPRESSION).isEqualTo(-1);
        assertThat(UpgradeRequest.NO_COMPRESSION).isEqualTo(0);
        assertThat(UpgradeRequest.BEST_COMPRESSION).isEqualTo(9);

        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 10000; i++) {
            content.append("abcdefghij");
        }
        write(source.resolve("assets/demo/data.txt"), content.toString());
        Path inputZip = temp.resolve("stored-input.zip");
        ZipTool.pack(source, inputZip, UpgradeRequest.NO_COMPRESSION);
        Path stored = temp.resolve("stored.zip");
        Path best = temp.resolve("best.zip");

        ViaResourcePack.convert(UpgradeRequest.builder(inputZip, stored).target(PackFormat.of(34))
                .outputKind(PackFileKind.ZIP).compressionLevel(UpgradeRequest.NO_COMPRESSION).build());
        ViaResourcePack.convert(UpgradeRequest.builder(inputZip, best).target(PackFormat.of(34))
                .outputKind(PackFileKind.ZIP).compressionLevel(UpgradeRequest.BEST_COMPRESSION).build());

        try (ZipFile archive = new ZipFile(stored.toFile())) {
            assertThat(archive.size()).isGreaterThan(0);
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
                assertThat(entry.getCompressedSize()).isEqualTo(entry.getSize());
            }
        }
        try (ZipFile archive = new ZipFile(best.toFile())) {
            assertThat(archive.size()).isGreaterThan(0);
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                assertThat(entries.nextElement().getMethod()).isEqualTo(ZipEntry.DEFLATED);
            }
        }
        assertThat(Files.size(best)).isLessThan(Files.size(stored));

        Path rejected = temp.resolve("rejected.zip");
        assertThat(UpgradeRequest.builder(source, rejected).build().compressionLevel())
                .isEqualTo(UpgradeRequest.DEFAULT_COMPRESSION);
        for (int invalid : new int[]{-2, 10}) {
            assertThat(errorCode(() -> ViaResourcePack.convert(UpgradeRequest.builder(source, rejected)
                    .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP).compressionLevel(invalid).build())))
                    .isEqualTo(ErrorCode.INVALID_ARGUMENT);
            assertThat(rejected).doesNotExist();
        }
    }

    @Test
    void refusesExistingOutputsUnlessOverwriteIsEnabled() throws IOException {
        Path source = temp.resolve("source");
        createShadyPack(source, 33);
        Path output = temp.resolve("existing-dir");
        write(output.resolve("sentinel.txt"), "keep me");

        UpgradeException refusedDirectory = assertThrows(UpgradeException.class,
                () -> ViaResourcePack.convert(UpgradeRequest.builder(source, output).target(PackFormat.of(34)).build()));
        assertThat(refusedDirectory.code()).isEqualTo(ErrorCode.OUTPUT_EXISTS);
        assertThat(output.resolve("sentinel.txt")).exists();
        assertThat(output.resolve(BLIT + ".vsh")).doesNotExist();

        ViaResourcePack.convert(UpgradeRequest.builder(source, output).target(PackFormat.of(34)).overwrite(true).build());
        assertThat(output.resolve("sentinel.txt")).doesNotExist();
        assertThat(output.resolve(BLIT + ".vsh")).doesNotExist();
        assertThat(ViaResourcePack.inspect(output, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));

        Path zipOutput = temp.resolve("existing.zip");
        write(zipOutput, "sentinel");
        UpgradeException refusedZip = assertThrows(UpgradeException.class,
                () -> ViaResourcePack.convert(UpgradeRequest.builder(source, zipOutput).target(PackFormat.of(34)).build()));
        assertThat(refusedZip.code()).isEqualTo(ErrorCode.OUTPUT_EXISTS);
        assertThat(new String(Files.readAllBytes(zipOutput), StandardCharsets.UTF_8)).isEqualTo("sentinel");
        ViaResourcePack.convert(UpgradeRequest.builder(source, zipOutput).target(PackFormat.of(34)).overwrite(true).build());
        assertThat(ViaResourcePack.inspect(zipOutput, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));

        Path existingDirForZip = temp.resolve("dir-becoming-zip");
        write(existingDirForZip.resolve("sentinel.txt"), "old");
        UpgradeResult toZip = ViaResourcePack.convert(UpgradeRequest.builder(source, existingDirForZip)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP).overwrite(true).build());
        assertThat(toZip.outputKind()).isEqualTo(PackFileKind.ZIP);
        assertThat(existingDirForZip).isRegularFile();
        assertThat(ViaResourcePack.inspect(existingDirForZip, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));

        Path zipSource = temp.resolve("zip-source.zip");
        ZipTool.pack(source, zipSource);
        Path existingFileForDir = temp.resolve("file-becoming-dir");
        write(existingFileForDir, "old");
        UpgradeResult toDirectory = ViaResourcePack.convert(UpgradeRequest.builder(zipSource, existingFileForDir)
                .target(PackFormat.of(34)).outputKind(PackFileKind.DIRECTORY).overwrite(true).build());
        assertThat(toDirectory.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(existingFileForDir).isDirectory();
        assertThat(ViaResourcePack.inspect(existingFileForDir, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));
    }

    @Test
    void reportsUnrecognizedPacksMissingRoutesAndInvalidInputs() throws IOException {
        Path empty = temp.resolve("empty");
        Files.createDirectories(empty);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(empty, temp.resolve("out-unknown")).build())))
                .isEqualTo(ErrorCode.UNRECOGNIZED_PACK);

        Path source = temp.resolve("source");
        createPlainPack(source, 34);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, temp.resolve("out-same")).target(PackFormat.of(34)).build())))
                .isEqualTo(ErrorCode.NO_UPGRADE_ROUTE);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, temp.resolve("out-down")).target(PackFormat.of(33)).build())))
                .isEqualTo(ErrorCode.NO_UPGRADE_ROUTE);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, temp.resolve("out-invalid")).target(PackFormat.of(27)).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(temp.resolve("out-unknown")).doesNotExist();
        assertThat(temp.resolve("out-same")).doesNotExist();
        assertThat(temp.resolve("out-down")).doesNotExist();
        assertThat(temp.resolve("out-invalid")).doesNotExist();

        assertThat(errorCode(() -> ViaResourcePack.convert(null))).isEqualTo(ErrorCode.INVALID_ARGUMENT);
        Path notZip = temp.resolve("broken.zip");
        write(notZip, "not a zip archive");
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(notZip, temp.resolve("out")).build())))
                .isEqualTo(ErrorCode.INVALID_SOURCE);
        assertThat(temp.resolve("out")).doesNotExist();
    }

    @Test
    void rejectsOutputPathsThatOverlapTheSource() throws IOException {
        Path parent = temp.resolve("parent");
        Path source = parent.resolve("pack");
        createPlainPack(source, 33);

        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, source).target(PackFormat.of(34)).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, source.resolve("nested/out")).target(PackFormat.of(34)).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, parent).target(PackFormat.of(34)).overwrite(true).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(source.resolve("pack.mcmeta")).exists();
        assertThat(source.resolve("nested")).doesNotExist();

        Path zip = temp.resolve("zip-source.zip");
        ZipTool.pack(source, zip);
        Path zipParent = temp.resolve("zip-parent");
        Files.createDirectories(zipParent);
        Path innerZip = zipParent.resolve("inner.zip");
        Files.copy(zip, innerZip);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(innerZip, zipParent).target(PackFormat.of(34)).overwrite(true).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(innerZip).exists();
    }

    private static ErrorCode errorCode(org.junit.jupiter.api.function.Executable action) {
        UpgradeException failure = assertThrows(UpgradeException.class, action);
        return failure.code();
    }

    private static void createPlainPack(Path dir, int format) throws IOException {
        write(dir.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":" + format
                + ",\"description\":\"API test\"}}\n");
        write(dir.resolve("assets/demo/textures/item/x.png"), "custom namespace bytes");
    }

    private static void createShadyPack(Path dir, int format) throws IOException {
        write(dir.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":" + format
                + ",\"description\":\"API test\"}}\n");
        write(dir.resolve(BLIT + ".json"), "{}");
        write(dir.resolve(BLIT + ".vsh"), "// old blit vertex shader");
        write(dir.resolve(BLIT + ".fsh"), "// old blit fragment shader");
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }
}