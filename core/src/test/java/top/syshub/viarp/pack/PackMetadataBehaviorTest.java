package top.syshub.viarp.pack;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.json.JsonException;

/** 公开的 pack.mcmeta 读取、改写与占位包元数据契约。 */
class PackMetadataBehaviorTest {

    @Test
    void readsLegacySingleFormatAndSupportedFormatsRanges() throws IOException {
        PackMetadata legacy = PackMetadata.parse("{\"pack\":{\"pack_format\":4,\"description\":\"old\"}}");

        assertThat(legacy.primaryFormat()).isEqualTo(PackFormat.of(4));
        assertThat(legacy.supports(PackFormat.of(4))).isTrue();
        assertThat(legacy.supports(PackFormat.of(15))).isFalse();
        assertThat(legacy.description("fallback")).isEqualTo("old");

        PackMetadata objectRange = PackMetadata.parse(
                "{\"pack\":{\"pack_format\":18,"
                        + "\"supported_formats\":{\"min_inclusive\":15,\"max_inclusive\":22}}}");

        assertThat(objectRange.primaryFormat()).isEqualTo(PackFormat.of(18));
        assertThat(objectRange.supportedFormats().min()).isEqualTo(PackFormat.of(15));
        assertThat(objectRange.supportedFormats().max()).isEqualTo(PackFormat.of(22));
        assertThat(objectRange.supports(PackFormat.of(15))).isFalse();
        assertThat(objectRange.supports(PackFormat.of(16))).isTrue();
        assertThat(objectRange.supports(PackFormat.of(22))).isTrue();
        assertThat(objectRange.supports(PackFormat.of(23))).isFalse();

        PackMetadata arrayRange = PackMetadata.parse(
                "{\"pack\":{\"pack_format\":32,\"supported_formats\":[32,46]}}");

        assertThat(arrayRange.primaryFormat()).isEqualTo(PackFormat.of(32));
        assertThat(arrayRange.supports(PackFormat.of(34))).isTrue();
        assertThat(arrayRange.supports(PackFormat.of(55))).isFalse();
    }

    @Test
    void readsModernMinorAwareRangeAndIgnoresOverlayFormatsKey() throws IOException {
        PackMetadata minorAware = PackMetadata.parse(
                "{\"pack\":{\"description\":\"new\",\"min_format\":[69,0],\"max_format\":[75,2]}}");

        assertThat(minorAware.primaryFormat()).isEqualTo(PackFormat.of(69, 0));
        assertThat(minorAware.supportedFormats().max()).isEqualTo(PackFormat.of(75, 2));
        assertThat(minorAware.supports(PackFormat.of(75, 2))).isTrue();
        assertThat(minorAware.supports(PackFormat.of(75, 3))).isFalse();
        assertThat(minorAware.canUpgradeTo(PackFormat.of(65, 0))).isFalse();
        assertThat(minorAware.canUpgradeTo(PackFormat.of(75, 1))).isFalse();
        assertThat(minorAware.canUpgradeTo(PackFormat.of(75, 3))).isTrue();

        PackMetadata wildcardMax = PackMetadata.parse(
                "{\"pack\":{\"min_format\":[69],\"max_format\":75,\"formats\":[1,2]}}");

        assertThat(wildcardMax.supports(PackFormat.of(75, 2048))).isTrue();
        assertThat(wildcardMax.canUpgradeTo(PackFormat.of(75, 2048))).isFalse();
        assertThat(wildcardMax.canUpgradeTo(PackFormat.of(76))).isTrue();
        assertThat(wildcardMax.supports(PackFormat.of(2))).isFalse();
    }

    @Test
    void treatsMissingInvalidAndMessyMetadataConsistently() throws IOException {
        PackMetadata missing = PackMetadata.parse("{\"pack\":{\"description\":\"no format\"}}");
        assertThat(missing.hasFormat()).isFalse();
        assertThat(missing.supports(PackFormat.of(15))).isFalse();

        PackMetadata invalid = PackMetadata.parse(
                "{\"pack\":{\"pack_format\":4.00000000000000001,\"description\":\"invalid\"}}");
        assertThat(invalid.hasFormat()).isFalse();
        assertThat(invalid.primaryFormat().isKnown()).isFalse();

        String messy = "\uFEFF{\n"
                + "  // 作者留下的注释\n"
                + "  \"pack\": {\n"
                + "    \"pack_format\": 15,\n"
                + "    \"description\": \"messy\",\n"
                + "  },\n"
                + "}";
        PackMetadata parsed = PackMetadata.parse(messy);
        assertThat(parsed.primaryFormat()).isEqualTo(PackFormat.of(15));
        assertThat(parsed.description("")).isEqualTo("messy");
    }

    @Test
    void rejectsDuplicateKeysAndExcessiveNesting() {
        assertThatThrownBy(() -> PackMetadata.parse("{\"pack\":{\"pack_format\":3,\"pack_format\":4}}"))
                .isInstanceOf(JsonException.class);

        StringBuilder input = new StringBuilder("{\"pack\":{\"pack_format\":4},\"extension\":");
        for (int i = 0; i < 120; i++) {
            input.append('[');
        }
        input.append("null");
        for (int i = 0; i < 120; i++) {
            input.append(']');
        }
        input.append('}');
        assertThatThrownBy(() -> PackMetadata.parse(input.toString()))
                .isInstanceOf(JsonException.class);
    }

    @Test
    void rewritesFormatDeclarationWhilePreservingOtherContentAndExactNumbers() throws IOException {
        PackMetadata meta = PackMetadata.parse(
                "{\"pack\":{\"pack_format\":9,\"supported_formats\":[9,12],\"description\":\"keep me\"},"
                        + "\"language\":{\"xx\":{\"name\":\"X\",\"region\":\"Y\",\"bidirectional\":false}}}");

        String rewritten = meta.withFormat(PackFormat.of(97, 1));
        PackMetadata reparsed = PackMetadata.parse(rewritten);

        assertThat(reparsed.primaryFormat()).isEqualTo(PackFormat.of(97, 1));
        assertThat(reparsed.supportedFormats().max()).isEqualTo(PackFormat.of(97, 1));
        assertThat(reparsed.description("")).isEqualTo("keep me");

        Map<String, Object> root = Json.parseObject(rewritten);
        Map<String, Object> pack = JsonAccess.object(root, "pack");
        assertThat(root).containsOnlyKeys("pack", "language");
        assertThat(pack).containsOnlyKeys("description", "min_format", "max_format");
        assertThat(pack.get("min_format")).isEqualTo(Arrays.asList(97L, 1L));
        assertThat(pack.get("max_format")).isEqualTo(Arrays.asList(97L, 1L));

        Map<String, Object> expectedXx = new LinkedHashMap<String, Object>();
        expectedXx.put("name", "X");
        expectedXx.put("region", "Y");
        expectedXx.put("bidirectional", false);
        Map<String, Object> expectedLanguage = new LinkedHashMap<String, Object>();
        expectedLanguage.put("xx", expectedXx);
        assertThat(root.get("language")).isEqualTo(expectedLanguage);

        String legacyRewritten = meta.withFormat(PackFormat.of(46));
        assertThat(PackMetadata.parse(legacyRewritten).primaryFormat()).isEqualTo(PackFormat.of(46));
        assertThat(JsonAccess.object(Json.parseObject(legacyRewritten), "pack"))
                .containsOnlyKeys("description", "pack_format");

        PackMetadata precise = PackMetadata.parse(
                "{\"pack\":{\"pack_format\":4,\"description\":\"precise\"},"
                        + "\"extension\":[9223372036854775809,1e400,1.234567890123456789,-0.0,1e-400]}");
        String preciseRewritten = precise.withFormat(PackFormat.of(5));
        assertThat(PackMetadata.parse(preciseRewritten).primaryFormat()).isEqualTo(PackFormat.of(5));
        Map<String, Object> preciseRoot = Json.parseObjectRejectingDuplicateKeys(preciseRewritten);
        assertThat(preciseRoot.get("extension")).isEqualTo(Arrays.asList(
                new BigDecimal("9223372036854775809"),
                new BigDecimal("1e400"),
                new BigDecimal("1.234567890123456789"),
                -0.0d,
                new BigDecimal("1e-400")));
    }

    @Test
    void minimalAndStubMetadataStayMinimalAndKeepOriginalDescription() throws IOException {
        PackMetadata parsedMinimal = PackMetadata.parse(PackMetadata.minimal(PackFormat.of(46), "converted"));
        assertThat(parsedMinimal.primaryFormat()).isEqualTo(PackFormat.of(46));
        assertThat(parsedMinimal.description("")).isEqualTo("converted");

        PackMetadata parsedModernMinimal = PackMetadata.parse(PackMetadata.minimal(PackFormat.of(97, 1), "converted"));
        assertThat(parsedModernMinimal.primaryFormat()).isEqualTo(PackFormat.of(97, 1));
        assertThat(parsedModernMinimal.description("")).isEqualTo("converted");

        PackMetadata modernPack = PackMetadata.parse(
                "{\"pack\":{\"min_format\":79,\"max_format\":100,\"description\":\"Faithful 64x\"},"
                        + "\"overlays\":{\"entries\":[{\"directory\":\"ce_overlay_84\",\"min_format\":84}]}}");
        assertThat(modernPack.hasLegacyPackFormat()).isFalse();
        assertThat(modernPack.hasFormat()).isTrue();
        assertThat(PackMetadata.parse("{\"pack\":{\"pack_format\":34,\"description\":\"old\"}}")
                .hasLegacyPackFormat()).isTrue();

        String stub = modernPack.stub(PackFormat.of(15), "fallback");
        PackMetadata reparsedStub = PackMetadata.parse(stub);
        assertThat(reparsedStub.primaryFormat()).isEqualTo(PackFormat.of(15));
        assertThat(reparsedStub.description("")).isEqualTo("Faithful 64x");
        Map<String, Object> stubRoot = Json.parseObject(stub);
        assertThat(stubRoot).containsOnlyKeys("pack");
        assertThat(JsonAccess.object(stubRoot, "pack")).containsOnlyKeys("pack_format", "description");
        assertThat(stub).doesNotContain("min_format", "max_format", "overlays", "ce_overlay_84");

        PackMetadata componentPack = PackMetadata.parse(
                "{\"pack\":{\"min_format\":79,\"description\":{\"text\":\"CraftEngine\",\"color\":\"gray\"}}}");
        String componentStub = componentPack.stub(PackFormat.of(15), "fallback");
        assertThat(JsonAccess.object(Json.parseObject(componentStub), "pack").get("description"))
                .isEqualTo(Json.parseObject("{\"text\":\"CraftEngine\",\"color\":\"gray\"}"));
        assertThat(PackMetadata.parse(componentStub).primaryFormat()).isEqualTo(PackFormat.of(15));

        PackMetadata noDescription = PackMetadata.parse("{\"pack\":{\"min_format\":79}}");
        String fallbackStub = noDescription.stub(PackFormat.of(15), "not installed");
        assertThat(PackMetadata.parse(fallbackStub).description("")).isEqualTo("not installed");
    }
}
