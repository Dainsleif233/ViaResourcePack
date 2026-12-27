package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.ViaRpConfig;
import top.syshub.viarp.ViaRpPaths;
import top.syshub.viarp.cache.ConversionCache;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackSelection;

/** 模组运行期可观察行为：服务器包下载去重与本地/服务器转换产物。 */
class ModConversionBehaviorTest {

    private static final String SHA1 = "0123456789abcdef0123456789abcdef01234567";

    @TempDir
    Path temp;

    @Test
    void serverPackShortcutSubstitutesCachedArtifactOnceOnSha1Hit() {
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
    void serverPackShortcutFallsBackOnMissInvalidHashOrExistingUrlCache() {
        File keyFile = temp.resolve("url-key-2").toFile();
        ServerPackShortcut.noteDeclaredHash(SHA1);
        assertThat(ServerPackShortcut.shouldSkipDownload(keyFile, false, hash -> null)).isFalse();
        assertThat(ServerPackShortcut.wasSubstituted(keyFile)).isFalse();

        ServerPackShortcut.noteDeclaredHash(SHA1);
        assertThat(ServerPackShortcut.shouldSkipDownload(keyFile, true, hash -> temp.resolve("unused"))).isTrue();
        assertThat(ServerPackShortcut.wasSubstituted(keyFile)).isFalse();

        AtomicBoolean queried = new AtomicBoolean(false);
        ServerPackShortcut.noteDeclaredHash("not-a-sha1");
        assertThat(ServerPackShortcut.shouldSkipDownload(keyFile, false, hash -> {
            queried.set(true);
            return temp.resolve("unused");
        })).isFalse();
        assertThat(queried.get()).isFalse();
    }

    @Test
    void serverPackShortcutDropsStaleEntriesBeyondCapacity() {
        Path cachedArtifact = temp.resolve("cached.zip");
        File[] files = new File[33];
        for (int i = 0; i < files.length; i++) {
            files[i] = temp.resolve("key-" + i).toFile();
            ServerPackShortcut.noteDeclaredHash(SHA1);
            assertThat(ServerPackShortcut.shouldSkipDownload(files[i], false, hash -> cachedArtifact)).isTrue();
        }
        assertThat(ServerPackShortcut.wasSubstituted(files[0])).isFalse();
        assertThat(ServerPackShortcut.takeSubstitute(files[32])).isEqualTo(cachedArtifact);
    }

    @Test
    void localDirectoryPackProducesStoredZipAndInvalidatesCacheWhenEdited() throws Exception {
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

        ConversionService service = service(game, packs);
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

        ConversionService service = service(game, packs);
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
        assertStoredZipContains(serverOutput, "pack.mcmeta", "\"min_format\": [");
    }

    private static ConversionService service(Path game, Path packs) throws Exception {
        ViaRpPaths paths = paths(game, packs, game.resolve("config/viaresourcepack"));
        ViaRpConfig config = loadConfig(paths.root().resolve("config.json"));
        return new ConversionService(paths, config,
                new ConversionCache(paths.cacheDir()), new PackSelection(paths.optionsFile()), "test");
    }

    private static ViaRpConfig loadConfig(Path file) throws Exception {
        Method load = ViaRpConfig.class.getDeclaredMethod("loadOrCreate", Path.class);
        load.setAccessible(true);
        return (ViaRpConfig) load.invoke(null, file);
    }

    private static void assertStoredZipContains(Path zip, String entryName, String expectedText) throws IOException {
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            assertThat(archive.size()).isGreaterThan(0);
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                assertThat(entry.getMethod()).isEqualTo(ZipEntry.STORED);
                assertThat(entry.getCompressedSize()).isEqualTo(entry.getSize());
            }
            ZipEntry entry = archive.getEntry(entryName);
            assertThat(entry).isNotNull();
            assertThat(new String(archive.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8))
                    .contains(expectedText);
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
}