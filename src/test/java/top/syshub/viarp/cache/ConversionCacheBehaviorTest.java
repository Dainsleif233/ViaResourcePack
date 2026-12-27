package top.syshub.viarp.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import top.syshub.viarp.ViaRpVersion;
import top.syshub.viarp.io.ZipTool;
import top.syshub.viarp.pack.PackFormat;
import top.syshub.viarp.pack.PackMetadata;

/** 转换缓存的可观察行为：键隔离、完整性校验、兼容旧元数据和裁剪。 */
class ConversionCacheBehaviorTest {

    private static final String SHA1_A = "0123456789abcdef0123456789abcdef01234567";
    private static final String SHA1_B = "fedcba9876543210fedcba9876543210fedcba98";
    private static final PackFormat TARGET = PackFormat.of(97, 1);
    private static final String MOD_VERSION = ViaRpVersion.get();

    @TempDir
    Path temp;

    @Test
    void rejectsInvalidKeysAndUnknownVersions() {
        String key = ConversionCache.cacheKey(SHA1_A, true, TARGET, MOD_VERSION);
        assertThat(ConversionCache.cacheKey(SHA1_A, true, TARGET, MOD_VERSION)).isEqualTo(key);
        assertThat(ConversionCache.cacheKey(SHA1_B, true, TARGET, MOD_VERSION)).isNotEqualTo(key);

        ConversionCache cache = new ConversionCache(temp.resolve("cache"));
        assertThatThrownBy(() -> cache.entryDir("not-a-valid-key")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cache.payloadPath("not-a-valid-key", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(cache.lookup("invalid-sha1", true, TARGET, MOD_VERSION)).isNull();
        assertThat(cache.lookup(key, true)).isNull();
    }

    @Test
    void lookupHitsValidZipPayloadAndRejectsCorruptSize() throws IOException {
        ConversionCache cache = new ConversionCache(temp.resolve("cache"));
        String zipKey = ConversionCache.cacheKey(SHA1_A, true, TARGET, MOD_VERSION);
        Path zipPayload = cache.payloadPath(zipKey, true);
        Path staging = temp.resolve("staging-zip");
        Files.createDirectories(staging);
        Files.writeString(staging.resolve("pack.mcmeta"), PackMetadata.minimal(TARGET, "cached zip"));
        ZipTool.pack(staging, zipPayload);
        long zipBytes = Files.size(zipPayload);
        cache.writeMeta(zipKey, new CacheEntryMeta("test.zip", SHA1_A, 123L,
                4, 0, TARGET.major(), TARGET.minor(), 1000L, zipBytes, true, MOD_VERSION));

        assertThat(cache.lookup(SHA1_A, true, TARGET, MOD_VERSION)).isEqualTo(zipPayload);
        assertThat(cache.lookup(zipKey, true)).isEqualTo(zipPayload);
        assertThat(cache.hasCandidate(true, 123L, TARGET, MOD_VERSION)).isTrue();
        assertThat(cache.hasCandidate(true, 999L, TARGET, MOD_VERSION)).isFalse();
        assertThat(cache.lookup(SHA1_A, true, TARGET, MOD_VERSION + "-other")).isNull();

        cache.writeMeta(zipKey, new CacheEntryMeta("test.zip", SHA1_A, 123L,
                4, 0, TARGET.major(), TARGET.minor(), 1000L, zipBytes + 1, true, MOD_VERSION));
        assertThat(cache.lookup(SHA1_A, true, TARGET, MOD_VERSION)).isNull();
    }

    @Test
    void zipSourceKeyCanServeDirectoryPayloadOrZipPayload() throws IOException {
        ConversionCache cache = new ConversionCache(temp.resolve("cache"));
        String key = ConversionCache.cacheKey(SHA1_A, true, TARGET, MOD_VERSION);

        Path dirPayload = cache.payloadPath(key, false);
        Files.createDirectories(dirPayload);
        Files.writeString(dirPayload.resolve("pack.mcmeta"), PackMetadata.minimal(TARGET, "local dir payload"));
        cache.writeMeta(key, new CacheEntryMeta("local.zip", SHA1_A, 123L,
                4, 0, TARGET.major(), TARGET.minor(), 1000L, -1L, true, MOD_VERSION));
        assertThat(cache.lookup(SHA1_A, true, false, TARGET, MOD_VERSION)).isEqualTo(dirPayload);
        assertThat(cache.lookup(key, false)).isEqualTo(dirPayload);
        assertThat(cache.lookup(key, true)).isNull();
        assertThat(cache.hasCandidate(true, 123L, TARGET, MOD_VERSION)).isTrue();

        Path zipPayload = cache.payloadPath(key, true);
        Path staging = temp.resolve("staging-zip");
        Files.createDirectories(staging);
        Files.writeString(staging.resolve("pack.mcmeta"), PackMetadata.minimal(TARGET, "server zip payload"));
        ZipTool.pack(staging, zipPayload);
        long zipBytes = Files.size(zipPayload);
        cache.writeMeta(key, new CacheEntryMeta("server.zip", SHA1_A, 123L,
                4, 0, TARGET.major(), TARGET.minor(), 2000L, zipBytes, true, MOD_VERSION));
        assertThat(cache.lookup(key, true)).isEqualTo(zipPayload);
        assertThat(cache.lookup(key, false)).isEqualTo(dirPayload);
    }

    @Test
    void readsLegacyRulesVersionFromMeta() throws IOException {
        String key = ConversionCache.cacheKey(SHA1_A, true, TARGET, MOD_VERSION);
        Path entryDir = temp.resolve("cache").resolve(key);
        Files.createDirectories(entryDir);
        String metaJson = "{\n"
                + "  \"formatVersion\": 2,\n"
                + "  \"sourcePath\": \"legacy.zip\",\n"
                + "  \"sourceSha1\": \"" + SHA1_A + "\",\n"
                + "  \"sourceSize\": 100,\n"
                + "  \"inputKind\": \"zip\",\n"
                + "  \"fromMajor\": 4,\n"
                + "  \"fromMinor\": 0,\n"
                + "  \"toMajor\": 97,\n"
                + "  \"toMinor\": 1,\n"
                + "  \"rulesVersion\": \"" + MOD_VERSION + "\",\n"
                + "  \"createdAt\": 1000,\n"
                + "  \"payloadSize\": 200\n"
                + "}";
        Files.writeString(entryDir.resolve("meta.json"), metaJson);
        CacheEntryMeta meta = CacheEntryMeta.read(entryDir);
        assertThat(meta.modVersion).isEqualTo(MOD_VERSION);
        assertThat(meta.entryKey()).isEqualTo(key);
    }

    @Test
    void pruneEvictsCorruptAndOldestEntriesUntilUnderBudget() throws IOException {
        Path cacheRoot = temp.resolve("cache");
        ConversionCache cache = new ConversionCache(cacheRoot);
        String oldestKey = ConversionCache.cacheKey(SHA1_A, false, TARGET, MOD_VERSION);
        Path oldestDir = writeSizedDirEntry(cache, oldestKey, SHA1_A, 1000L, 400);
        String newerKey = ConversionCache.cacheKey(SHA1_B, false, TARGET, MOD_VERSION);
        Path newerDir = writeSizedDirEntry(cache, newerKey, SHA1_B, 2000L, 400);
        String corruptKey = ConversionCache.cacheKey("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", false, TARGET, MOD_VERSION);
        Path corruptDir = cache.entryDir(corruptKey);
        Files.createDirectories(corruptDir.resolve("pack"));
        Files.write(corruptDir.resolve("pack/data.bin"), new byte[300]);
        Files.writeString(corruptDir.resolve("meta.json"), "{broken");

        long newerSize = Files.size(newerDir.resolve("meta.json"))
                + Files.size(newerDir.resolve("pack/pack.mcmeta"))
                + Files.size(newerDir.resolve("pack/blob.bin"));
        cache.prune(newerSize + 10L);

        assertThat(Files.exists(corruptDir)).isFalse();
        assertThat(Files.exists(oldestDir)).isFalse();
        assertThat(Files.exists(newerDir)).isTrue();
    }

    private static Path writeSizedDirEntry(ConversionCache cache, String key, String sha1,
                                           long createdAt, int payloadBytes) throws IOException {
        Path payload = cache.payloadPath(key, false);
        Files.createDirectories(payload);
        Files.writeString(payload.resolve("pack.mcmeta"), PackMetadata.minimal(TARGET, "entry"));
        Files.write(payload.resolve("blob.bin"), new byte[payloadBytes]);
        cache.writeMeta(key, new CacheEntryMeta("src", sha1, 0L,
                4, 0, TARGET.major(), TARGET.minor(), createdAt, 0L, false, MOD_VERSION));
        return cache.entryDir(key);
    }
}