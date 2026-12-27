package top.syshub.viarp.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class JsonBehaviorTest {

    @Test
    void lenientParsingAcceptsBomCommentsTrailingCommasAndEscapes() throws JsonException {
        String lenient = "\uFEFF// comment\n{\n"
                + "  \"text\": \"hello\\n\\u0041\\\"world\\\"\",\n"
                + "  \"list\": [1, true, null, {\"k\": \"v\"}],\n"
                + "} /* closed */";
        Map<String, Object> parsed = Json.parseObject(lenient);

        assertThat(parsed.get("text")).isEqualTo("hello\nA\"world\"");
        assertThat(parsed.get("list")).isEqualTo(Arrays.<Object>asList(
                1L, true, null, Collections.singletonMap("k", "v")));
        assertThat(Json.parseObject("{\"a\":1} /**/")).containsEntry("a", Long.valueOf(1L));
    }

    @Test
    void exactParsingPreservesDecimalPrecisionAndHugeNumbers() throws JsonException {
        String strict = "{\"threshold\":0.6500,\"tiny\":1e-5,\"negZero\":-0,\"huge\":99999999999999999999999}";
        Map<String, Object> parsed = Json.parseObjectRejectingDuplicateKeys(strict);

        assertThat(parsed.get("threshold")).isInstanceOf(BigDecimal.class);
        assertThat(parsed.get("threshold").toString()).isEqualTo("0.6500");
        assertThat(parsed.get("tiny").toString()).isEqualTo("0.00001");
        assertThat(parsed.get("negZero")).isEqualTo(-0.0d);
        assertThat(parsed.get("huge")).isEqualTo(new BigDecimal("99999999999999999999999"));

        String serialized = Json.write(parsed);
        assertThat(Json.parseObjectRejectingDuplicateKeys(serialized)).isEqualTo(parsed);
    }

    @Test
    void strictParsingRejectsBomCommentsAndTrailingCommas() throws JsonException {
        assertThatThrownBy(() -> Json.parseStrict("\uFEFF{\"a\":1}"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseStrict("{// comment\n\"a\":1}"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseStrict("{\"a\":1,}"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseStrict("[1,2,]"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseStrict("{\"a\":1} /* comment */"))
                .isInstanceOf(JsonException.class);

        assertThat(Json.parseStrict("{\"a\":[1,2],\"b\":null}"))
                .isEqualTo(Json.parse("{\"a\":[1,2],\"b\":null}"));
    }

    @Test
    void rejectsMalformedNumbersEscapesControlCharsAndUnterminatedComments() {
        String[] invalidInputs = {
            "{\"a\":+1}",
            "{\"a\":01}",
            "{\"a\":-01}",
            "{\"a\":.5}",
            "{\"a\":1.}",
            "{\"a\":1e}",
            "{\"a\":1e+}",
            "\"\\u+041\"",
            "\"\\u-001\"",
            "\"line1\nline2\"",
            "\"nul\0byte\"",
            "{\"a\":1} /* unclosed",
            "{\"a\":1} /*/"
        };
        for (String invalid : invalidInputs) {
            assertThatThrownBy(() -> Json.parse(invalid))
                    .as("input: %s", invalid)
                    .isInstanceOf(JsonException.class);
        }
    }

    @Test
    void rejectsDuplicateKeysNonObjectRootsAndInputsBeyondParserLimits() throws JsonException {
        assertThatThrownBy(() -> Json.parse(null))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseObjectRejectingDuplicateKeys("{\"a\":1,\"a\":2}"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseObject("[]"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parse("{unclosed"))
                .isInstanceOf(JsonException.class);

        assertThatThrownBy(() -> Json.parse("{\"a\":1e500}"))
                .isInstanceOf(JsonException.class);
        assertThat(Json.parseObjectRejectingDuplicateKeys("{\"a\":1e500}").get("a"))
                .isEqualTo(new BigDecimal("1e500"));

        String tooLongNumber = "{\"a\":" + repeat('9', 513) + "}";
        assertThatThrownBy(() -> Json.parse(tooLongNumber))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseObjectRejectingDuplicateKeys(tooLongNumber))
                .isInstanceOf(JsonException.class);

        String oversized = "\"" + repeat('a', Json.MAX_INPUT_CHARS) + "\"";
        assertThatThrownBy(() -> Json.parse(oversized))
                .isInstanceOf(JsonException.class);
    }

    @Test
    void writingBoundsNestingCyclesNonFiniteNumbersAndIndentAmplification() throws JsonException {
        String tooDeep = repeat('[', 1000) + "1" + repeat(']', 1000);
        assertThatThrownBy(() -> Json.parse(tooDeep))
                .isInstanceOf(JsonException.class);

        List<Object> deepValue = Collections.<Object>singletonList("leaf");
        for (int i = 0; i < 1000; i++) {
            deepValue = Collections.<Object>singletonList(deepValue);
        }
        final List<Object> deepInput = deepValue;
        assertThatThrownBy(() -> Json.write(deepInput))
                .isInstanceOf(IllegalArgumentException.class);

        List<Object> cyclicList = new ArrayList<Object>();
        cyclicList.add(cyclicList);
        assertThatThrownBy(() -> Json.write(cyclicList))
                .isInstanceOf(IllegalArgumentException.class);

        Map<String, Object> cyclicMap = new LinkedHashMap<String, Object>();
        cyclicMap.put("self", cyclicMap);
        assertThatThrownBy(() -> Json.write(cyclicMap))
                .isInstanceOf(IllegalArgumentException.class);

        List<Object> sharedSibling = Collections.<Object>singletonList("ok");
        assertThat(Json.parse(Json.write(Arrays.asList(sharedSibling, sharedSibling))))
                .isEqualTo(Arrays.asList(sharedSibling, sharedSibling));

        assertThatThrownBy(() -> Json.write(Double.valueOf(Double.NaN)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.write(Double.valueOf(Double.POSITIVE_INFINITY)))
                .isInstanceOf(IllegalArgumentException.class);

        StringBuilder deepWide = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            deepWide.append('[');
        }
        for (int i = 0; i < 10000; i++) {
            if (i > 0) {
                deepWide.append(',');
            }
            deepWide.append("[]");
        }
        for (int i = 0; i < 20; i++) {
            deepWide.append(']');
        }
        Object parsedDeepWide = Json.parse(deepWide.toString());
        String writtenDeepWide = Json.write(parsedDeepWide);
        assertThat(writtenDeepWide.length()).isLessThan(deepWide.length() * 2);
        assertThat(Json.parse(writtenDeepWide)).isEqualTo(parsedDeepWide);
    }

    @Test
    void jsonAccessReadsMissingWrongTypedAndNumericValues() {
        Map<String, Object> nested = Collections.<String, Object>singletonMap("name", "ok");
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("obj", nested);
        root.put("arr", Arrays.asList("a", "b"));
        root.put("str", "hello");
        root.put("intStr", " 42 ");
        root.put("badInt", "abc");
        root.put("huge", Long.valueOf(Long.MAX_VALUE));
        root.put("bdOverLong", new BigDecimal("9223372036854775808"));
        root.put("bdUnderLong", new BigDecimal("-9223372036854775809"));
        root.put("bdHugeExp", new BigDecimal("1e1000"));
        root.put("bdNegHugeExp", new BigDecimal("-1e1000"));
        root.put("bdTinyExp", new BigDecimal("1e-10000000"));
        root.put("bdFrac", new BigDecimal("42.9"));
        root.put("nan", Double.valueOf(Double.NaN));
        root.put("posInf", Double.valueOf(Double.POSITIVE_INFINITY));
        root.put("negInf", Double.valueOf(Double.NEGATIVE_INFINITY));
        root.put("doubleHuge", Double.valueOf(1e30));

        assertThat(JsonAccess.object(root, "obj")).isEqualTo(nested);
        assertThat(JsonAccess.object((Object) nested)).isEqualTo(nested);
        assertThat(JsonAccess.object((Object) "not-a-map")).isNull();
        assertThat(JsonAccess.object(root, "str")).isNull();
        assertThat(JsonAccess.array(root, "arr")).containsExactly("a", "b");
        assertThat(JsonAccess.string(root, "str", "fallback")).isEqualTo("hello");
        assertThat(JsonAccess.string(root, "arr", "fallback")).isEqualTo("fallback");
        assertThat(JsonAccess.integer(root, "intStr", -1)).isEqualTo(42);
        assertThat(JsonAccess.integer(root, "badInt", -1)).isEqualTo(-1);
        assertThat(JsonAccess.integer(root, "huge", -1)).isEqualTo(Integer.MAX_VALUE);
        assertThat(JsonAccess.integer(root, "bdOverLong", -1)).isEqualTo(Integer.MAX_VALUE);
        assertThat(JsonAccess.integer(root, "bdUnderLong", -1)).isEqualTo(Integer.MIN_VALUE);
        assertThat(JsonAccess.integer(root, "bdHugeExp", -1)).isEqualTo(Integer.MAX_VALUE);
        assertThat(JsonAccess.integer(root, "bdNegHugeExp", -1)).isEqualTo(Integer.MIN_VALUE);
        assertThat(JsonAccess.integer(root, "bdTinyExp", -1)).isEqualTo(0);
        assertThat(JsonAccess.integer(root, "bdFrac", -1)).isEqualTo(42);
        assertThat(JsonAccess.integer(root, "nan", -1)).isEqualTo(-1);
        assertThat(JsonAccess.integer(root, "posInf", -1)).isEqualTo(Integer.MAX_VALUE);
        assertThat(JsonAccess.integer(root, "negInf", -1)).isEqualTo(Integer.MIN_VALUE);
        assertThat(JsonAccess.integer(root, "doubleHuge", -1)).isEqualTo(Integer.MAX_VALUE);
        assertThat(JsonAccess.hasKey(root, "obj")).isTrue();
        assertThat(JsonAccess.hasKey(null, "obj")).isFalse();
    }

    private static String repeat(char c, int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            out.append(c);
        }
        return out.toString();
    }
}
