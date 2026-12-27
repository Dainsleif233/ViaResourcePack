package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.ViaRpConfig;
import top.syshub.viarp.ViaRpPaths;
import top.syshub.viarp.cache.ConversionCache;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackSelection;

/** 本地包与服务器包统一产出 STORED ZIP。 */
class ConversionServiceOutputTest {

    @TempDir
    Path temp;

    @Test
    void directorySourceProducesStoredZipAndInvalidatesItsCacheOnEdit() throws Exception {
        Path game = temp.resolve("game");
        Path packs = game.resolve("resourcepacks");
        Path source = packs.resolve("old");
        Files.createDirectories(source);
        Files.writeString(source.resolve("pack.mcmeta"),
                "{\"pack\":{\"pack_format\":33,\"description\":\"old pack\"}}");
        Path asset = source.resolve("assets/example/custom.txt");
        Files.createDirectories(asset.getParent());
        Files.writeString(asset, "first");
        Files.writeString(game.resolve("options.txt"), "resourcePacks:[\"file/old\"]\n", StandardCharsets.UTF_8);

        ViaRpPaths paths = paths(game, packs, game.resolve("config/viaresourcepack"));
        ViaRpConfig config = loadConfig(paths.root().resolve("config.json"));
        ConversionService service = new ConversionService(paths, config,
                new ConversionCache(paths.cacheDir()), new PackSelection(paths.optionsFile()), "test");

        Path first = service.resolveLocal(source);
        assertThat(first).isNotEqualTo(source);
        assertStoredZipContains(first, "assets/example/custom.txt", "first");
        assertThat(service.resolveLocal(source)).isEqualTo(first);

        Files.writeString(asset, "other");
        Path second = service.resolveLocal(source);
        assertThat(second).isNotEqualTo(source).isNotEqualTo(first);
        assertStoredZipContains(second, "assets/example/custom.txt", "other");
    }

    @Test
    void localAndServerZipSourcesProduceStoredZip() throws Exception {
        Path game = temp.resolve("game");
        Path packs = game.resolve("resourcepacks");
        Files.createDirectories(packs);
        Path localSource = packs.resolve("old.zip");
        writePackZip(localSource);
        Files.writeString(game.resolve("options.txt"),
                "resourcePacks:[\"file/old.zip\"]\n", StandardCharsets.UTF_8);

        ViaRpPaths paths = paths(game, packs, game.resolve("config/viaresourcepack"));
        ViaRpConfig config = loadConfig(paths.root().resolve("config.json"));
        ConversionService service = new ConversionService(paths, config,
                new ConversionCache(paths.cacheDir()), new PackSelection(paths.optionsFile()), "test");

        Path localOutput = service.resolveLocal(localSource);
        assertThat(localOutput).isNotEqualTo(localSource);
        assertThat(Files.isRegularFile(localOutput)).isTrue();
        assertThat(localOutput.getFileName().toString()).isEqualTo("pack.zip");
        assertStoredZipContains(localOutput, "pack.mcmeta", "\"min_format\": [");

        Path serverSource = temp.resolve("server.zip");
        writePackZip(serverSource);
        Path serverOutput = service.resolve(serverSource, ConversionService.PackKind.SERVER);
        assertThat(serverOutput).isNotEqualTo(serverSource);
        assertThat(Files.isRegularFile(serverOutput)).isTrue();
        assertThat(serverOutput.getFileName().toString()).isEqualTo("pack.zip");
        try (ZipFile archive = new ZipFile(serverOutput.toFile())) {
            assertStoredEntries(archive);
            ZipEntry metadata = archive.getEntry("pack.mcmeta");
            assertThat(metadata).isNotNull();
            assertThat(new String(archive.getInputStream(metadata).readAllBytes(), StandardCharsets.UTF_8))
                    .contains("\"min_format\": [");
        }
    }

    private static void assertStoredZipContains(Path zip, String entryName, String expectedText) throws IOException {
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            assertStoredEntries(archive);
            ZipEntry entry = archive.getEntry(entryName);
            assertThat(entry).isNotNull();
            assertThat(new String(archive.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8))
                    .contains(expectedText);
        }
    }

    private static void assertStoredEntries(ZipFile archive) {
        assertThat(archive.size()).isGreaterThan(0);
        Enumeration<? extends ZipEntry> entries = archive.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
            assertThat(entry.getCompressedSize()).isEqualTo(entry.getSize());
        }
    }

    private static void writePackZip(Path zip) throws IOException {
        Path staging = Files.createTempDirectory(zip.getParent(), "staging-");
        try {
            Files.writeString(staging.resolve("pack.mcmeta"),
                    "{\"pack\":{\"pack_format\":33,\"description\":\"old pack\"}}",
                    StandardCharsets.UTF_8);
            ZipTool.pack(staging, zip);
        } finally {
            deleteRecursively(staging);
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (path == null || !Files.exists(path)) {
            return;
        }
        if (Files.isDirectory(path)) {
            try (java.util.stream.Stream<Path> children = Files.list(path)) {
                for (Path child : (Iterable<Path>) children::iterator) {
                    deleteRecursively(child);
                }
            }
        }
        Files.deleteIfExists(path);
    }

    private static ViaRpPaths paths(Path game, Path packs, Path configRoot) throws Exception {
        Constructor<ViaRpPaths> constructor = ViaRpPaths.class.getDeclaredConstructor(
                Path.class, Path.class, Path.class, Path.class);
        constructor.setAccessible(true);
        return constructor.newInstance(game, packs, configRoot, null);
    }

    private static ViaRpConfig loadConfig(Path file) throws Exception {
        Method method = ViaRpConfig.class.getDeclaredMethod("loadOrCreate", Path.class);
        method.setAccessible(true);
        return (ViaRpConfig) method.invoke(null, file);
    }
}
