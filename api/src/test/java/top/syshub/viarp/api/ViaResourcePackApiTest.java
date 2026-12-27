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

/** 纯转换公开 API：识别、默认值、两种容器、覆盖策略、错误分类与源包只读。 */
class ViaResourcePackApiTest {

    private static final String BLIT = "assets/minecraft/shaders/core/blit_screen";

    @TempDir
    Path temp;

    @Test
    void exposesLatestTargetAndPublishedFormats() {
        List<PackFormat> targets = ViaResourcePack.supportedTargets();

        assertThat(ViaResourcePack.latestTarget()).isEqualTo(PackFormat.of(104, 0));
        assertThat(targets).contains(PackFormat.of(1), PackFormat.of(34), PackFormat.of(65, 1), PackFormat.of(104, 0));
        assertThat(targets).doesNotContain(PackFormat.of(0), PackFormat.of(0, 1), PackFormat.of(27));
        for (int i = 1; i < targets.size(); i++) {
            assertThat(targets.get(i - 1).compareTo(targets.get(i))).isLessThan(0);
        }
        assertThrows(UnsupportedOperationException.class, () -> targets.add(PackFormat.of(1)));
        assertThat(ViaResourcePack.version()).isNotBlank();
    }

    @Test
    void inspectsDirectoryAndZipWithoutChangingThem() throws IOException {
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
    }

    @Test
    void inspectsLegacyTexturePackAndUnrecognizedSources() throws IOException {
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
        PackInspection futureInspection = ViaResourcePack.inspect(future);
        assertThat(futureInspection.isRecognized()).isFalse();
        assertThat(futureInspection.isUpgradable()).isFalse();
    }

    @Test
    void rejectsUnsupportedTargetsAndUnreadableSources() throws IOException {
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
        assertThat(errorCode(() -> ViaResourcePack.inspect(notZip)))
                .isEqualTo(ErrorCode.INVALID_SOURCE);

        Path broken = temp.resolve("broken-meta");
        write(broken.resolve("pack.mcmeta"), "{not json");
        assertThat(errorCode(() -> ViaResourcePack.inspect(broken)))
                .isEqualTo(ErrorCode.INVALID_SOURCE);
    }

    @Test
    void convertsZipToZipWithExplicitTarget() throws IOException {
        Path source = temp.resolve("source");
        createShadyPack(source, 33);
        Path inputZip = temp.resolve("input.zip");
        ZipTool.pack(source, inputZip);
        String sourceHash = PathIo.sha1(inputZip);
        Path outputZip = temp.resolve("out.zip");

        UpgradeResult result = ViaResourcePack.convert(UpgradeRequest.builder(inputZip, outputZip)
                .target(PackFormat.of(34)).build());

        assertThat(result.source()).isEqualTo(inputZip.toAbsolutePath().normalize());
        assertThat(result.output()).isEqualTo(outputZip.toAbsolutePath().normalize());
        assertThat(result.outputKind()).isEqualTo(PackFileKind.ZIP);
        assertThat(result.sourceFormat()).isEqualTo(PackFormat.of(33));
        assertThat(result.targetFormat()).isEqualTo(PackFormat.of(34));
        assertThat(result.filesChanged()).isEqualTo(4);
        assertThat(result.changedFiles()).containsExactly(
                BLIT + ".fsh", BLIT + ".json", BLIT + ".vsh", "pack.mcmeta");
        assertThat(result.warnings()).isNotEmpty();
        assertThat(result.warnings()).anyMatch(warning -> warning.contains("blit_screen"));
        assertThat(PathIo.sha1(inputZip)).isEqualTo(sourceHash);
        assertThat(outputZip).isRegularFile();
        try (ZipFile zip = new ZipFile(outputZip.toFile())) {
            assertThat(zip.getEntry("pack.mcmeta")).isNotNull();
            assertThat(zip.getEntry(BLIT + ".vsh")).isNull();
            assertThat(zip.getEntry(BLIT + ".fsh")).isNull();
            assertThat(zip.getEntry(BLIT + ".json")).isNull();
        }
        assertThat(ViaResourcePack.inspect(outputZip, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));
    }

    @Test
    void convertsDirectoryToDirectoryWithoutTouchingSource() throws IOException {
        Path source = temp.resolve("source");
        createShadyPack(source, 33);
        String sourceHash = PathIo.sha1(source);
        Path output = temp.resolve("output");

        UpgradeResult result = ViaResourcePack.convert(UpgradeRequest.builder(source, output)
                .target(PackFormat.of(34)).build());

        assertThat(result.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(result.filesChanged()).isEqualTo(4);
        assertThat(result.changedFiles()).containsExactly(
                BLIT + ".fsh", BLIT + ".json", BLIT + ".vsh", "pack.mcmeta");
        assertThat(output).isDirectory();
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
    void forwardsCompressionLevelToZipOutput() throws IOException {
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

        ViaResourcePack.convert(UpgradeRequest.builder(inputZip, stored)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP)
                .compressionLevel(UpgradeRequest.NO_COMPRESSION).build());
        ViaResourcePack.convert(UpgradeRequest.builder(inputZip, best)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP)
                .compressionLevel(UpgradeRequest.BEST_COMPRESSION).build());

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
    }

    @Test
    void rejectsCompressionLevelsOutsideTheSupportedRange() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        Path output = temp.resolve("out.zip");

        assertThat(UpgradeRequest.builder(source, output).build().compressionLevel())
                .isEqualTo(UpgradeRequest.DEFAULT_COMPRESSION);
        assertThat(errorCode(() -> ViaResourcePack.convert(UpgradeRequest.builder(source, output)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP)
                .compressionLevel(-2).build()))).isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.convert(UpgradeRequest.builder(source, output)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP)
                .compressionLevel(10).build()))).isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(output).doesNotExist();
    }

    @Test
    void allowsConvertingBetweenDirectoryAndZip() throws IOException {
        Path directorySource = temp.resolve("directory-source");
        createPlainPack(directorySource, 33);
        Path zipOutput = temp.resolve("from-dir.zip");
        UpgradeResult toZip = ViaResourcePack.convert(UpgradeRequest.builder(directorySource, zipOutput)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP).build());
        assertThat(toZip.outputKind()).isEqualTo(PackFileKind.ZIP);
        assertThat(zipOutput).isRegularFile();
        try (ZipFile zip = new ZipFile(zipOutput.toFile())) {
            assertThat(zip.getEntry("pack.mcmeta")).isNotNull();
            assertThat(zip.getEntry("assets/demo/textures/item/x.png")).isNotNull();
        }

        Path zipSource = temp.resolve("zip-source.zip");
        ZipTool.pack(directorySource, zipSource);
        Path directoryOutput = temp.resolve("from-zip");
        UpgradeResult toDirectory = ViaResourcePack.convert(UpgradeRequest.builder(zipSource, directoryOutput)
                .target(PackFormat.of(34)).outputKind(PackFileKind.DIRECTORY).build());
        assertThat(toDirectory.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(directoryOutput).isDirectory();
        assertThat(directoryOutput.resolve("pack.mcmeta")).exists();
        assertThat(ViaResourcePack.inspect(directoryOutput, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));
    }

    @Test
    void usesLatestTargetAndInputKindByDefault() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        Path output = temp.resolve("output");

        UpgradeResult result = ViaResourcePack.convert(UpgradeRequest.builder(source, output).build());

        assertThat(result.targetFormat()).isEqualTo(ViaResourcePack.latestTarget());
        assertThat(result.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(result.filesChanged()).isEqualTo(1);
        assertThat(result.changedFiles()).containsExactly("pack.mcmeta");
        assertThat(result.warnings()).isEmpty();
        assertThat(ViaResourcePack.inspect(output).format()).isEqualTo(ViaResourcePack.latestTarget());
    }

    @Test
    void refusesExistingDirectoryOutputUnlessOverwriteIsEnabled() throws IOException {
        Path source = temp.resolve("source");
        createShadyPack(source, 33);
        Path output = temp.resolve("existing-dir");
        Files.createDirectories(output);
        write(output.resolve("sentinel.txt"), "keep me");

        UpgradeException refused = assertThrows(UpgradeException.class,
                () -> ViaResourcePack.convert(UpgradeRequest.builder(source, output)
                        .target(PackFormat.of(34)).build()));
        assertThat(refused.code()).isEqualTo(ErrorCode.OUTPUT_EXISTS);
        assertThat(output.resolve("sentinel.txt")).exists();
        assertThat(output.resolve(BLIT + ".vsh")).doesNotExist();

        UpgradeResult result = ViaResourcePack.convert(UpgradeRequest.builder(source, output)
                .target(PackFormat.of(34)).overwrite(true).build());
        assertThat(result.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(output.resolve("sentinel.txt")).doesNotExist();
        assertThat(output.resolve(BLIT + ".vsh")).doesNotExist();
        assertThat(ViaResourcePack.inspect(output, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));
    }

    @Test
    void refusesExistingZipOutputUnlessOverwriteIsEnabled() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 33);
        Path inputZip = temp.resolve("input.zip");
        ZipTool.pack(source, inputZip);
        Path outputZip = temp.resolve("existing.zip");
        write(outputZip, "sentinel");

        UpgradeException refused = assertThrows(UpgradeException.class,
                () -> ViaResourcePack.convert(UpgradeRequest.builder(inputZip, outputZip)
                        .target(PackFormat.of(34)).build()));
        assertThat(refused.code()).isEqualTo(ErrorCode.OUTPUT_EXISTS);
        assertThat(new String(Files.readAllBytes(outputZip), StandardCharsets.UTF_8)).isEqualTo("sentinel");

        UpgradeResult result = ViaResourcePack.convert(UpgradeRequest.builder(inputZip, outputZip)
                .target(PackFormat.of(34)).overwrite(true).build());
        assertThat(result.outputKind()).isEqualTo(PackFileKind.ZIP);
        assertThat(ViaResourcePack.inspect(outputZip, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));
    }

    @Test
    void refusesUnrecognizedPacksAndMissingUpgradeRoutes() throws IOException {
        Path empty = temp.resolve("empty");
        Files.createDirectories(empty);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(empty, temp.resolve("out-unknown")).build())))
                .isEqualTo(ErrorCode.UNRECOGNIZED_PACK);

        Path source = temp.resolve("source");
        createPlainPack(source, 34);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, temp.resolve("out-same"))
                        .target(PackFormat.of(34)).build())))
                .isEqualTo(ErrorCode.NO_UPGRADE_ROUTE);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, temp.resolve("out-down"))
                        .target(PackFormat.of(33)).build())))
                .isEqualTo(ErrorCode.NO_UPGRADE_ROUTE);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, temp.resolve("out-invalid"))
                        .target(PackFormat.of(27)).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(temp.resolve("out-unknown")).doesNotExist();
        assertThat(temp.resolve("out-same")).doesNotExist();
        assertThat(temp.resolve("out-down")).doesNotExist();
        assertThat(temp.resolve("out-invalid")).doesNotExist();
    }

    @Test
    void refusesSourceAndOutputPathsThatOverlap() throws IOException {
        Path parent = temp.resolve("parent");
        Path source = parent.resolve("pack");
        createPlainPack(source, 33);

        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, source).target(PackFormat.of(34)).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, source.resolve("nested/out"))
                        .target(PackFormat.of(34)).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(source, parent)
                        .target(PackFormat.of(34)).overwrite(true).build())))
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
                UpgradeRequest.builder(innerZip, zipParent)
                        .target(PackFormat.of(34)).overwrite(true).build())))
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(innerZip).exists();
    }

    @Test
    void rejectsNullRequestAndInvalidSourceInConvert() throws IOException {
        assertThat(errorCode(() -> ViaResourcePack.convert(null))).isEqualTo(ErrorCode.INVALID_ARGUMENT);
        Path notZip = temp.resolve("broken.zip");
        write(notZip, "not a zip archive");
        assertThat(errorCode(() -> ViaResourcePack.convert(
                UpgradeRequest.builder(notZip, temp.resolve("out")).build())))
                .isEqualTo(ErrorCode.INVALID_SOURCE);
        assertThat(temp.resolve("out")).doesNotExist();
    }

    @Test
    void producesReproducibleZipBytes() throws IOException {
        Path source = temp.resolve("source");
        createPlainPack(source, 34);
        Path inputZip = temp.resolve("input.zip");
        ZipTool.pack(source, inputZip);
        Path first = temp.resolve("first.zip");
        Path second = temp.resolve("second.zip");

        ViaResourcePack.convert(UpgradeRequest.builder(inputZip, first).target(ViaResourcePack.latestTarget()).build());
        ViaResourcePack.convert(UpgradeRequest.builder(inputZip, second).target(ViaResourcePack.latestTarget()).build());

        assertThat(PathIo.sha1(first)).isEqualTo(PathIo.sha1(second));
    }

    @Test
    void overwriteReplacesAnExistingPathOfTheOtherKind() throws IOException {
        Path sourceDir = temp.resolve("source-dir");
        createPlainPack(sourceDir, 33);
        Path existingDirForZip = temp.resolve("dir-becoming-zip");
        Files.createDirectories(existingDirForZip);
        write(existingDirForZip.resolve("sentinel.txt"), "old");

        UpgradeResult toZip = ViaResourcePack.convert(UpgradeRequest.builder(sourceDir, existingDirForZip)
                .target(PackFormat.of(34)).outputKind(PackFileKind.ZIP).overwrite(true).build());
        assertThat(toZip.outputKind()).isEqualTo(PackFileKind.ZIP);
        assertThat(existingDirForZip).isRegularFile();
        assertThat(ViaResourcePack.inspect(existingDirForZip, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));

        Path zipSource = temp.resolve("zip-source.zip");
        ZipTool.pack(sourceDir, zipSource);
        Path existingFileForDir = temp.resolve("file-becoming-dir");
        write(existingFileForDir, "old");

        UpgradeResult toDirectory = ViaResourcePack.convert(UpgradeRequest.builder(zipSource, existingFileForDir)
                .target(PackFormat.of(34)).outputKind(PackFileKind.DIRECTORY).overwrite(true).build());
        assertThat(toDirectory.outputKind()).isEqualTo(PackFileKind.DIRECTORY);
        assertThat(existingFileForDir).isDirectory();
        assertThat(ViaResourcePack.inspect(existingFileForDir, PackFormat.of(34)).format()).isEqualTo(PackFormat.of(34));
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
