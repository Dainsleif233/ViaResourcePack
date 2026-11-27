/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package top.syshub.viarp.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class JsonAndAccessTest {

    @Test
    void parsesLenientCommentsAndPreservesExactDecimalsInStrictMode() throws JsonException {
        String lenient = "\uFEFF// comment\n{\n"
                + "  \"text\": \"hello\\n\\u0041\\\"world\\\"\",\n"
                + "  \"list\": [1, true, null, {\"k\": \"v\"}],\n"
                + "}";
        Map<String, Object> parsedLenient = Json.parseObject(lenient);
        assertThat(parsedLenient.get("text")).isEqualTo("hello\nA\"world\"");

        String strict = "{\"threshold\":0.6500,\"tiny\":1e-5,\"negZero\":-0,\"huge\":99999999999999999999999}";
        Map<String, Object> parsedStrict = Json.parseObjectRejectingDuplicateKeys(strict);
        assertThat(parsedStrict.get("threshold")).isInstanceOf(BigDecimal.class);
        assertThat(parsedStrict.get("threshold").toString()).isEqualTo("0.6500");
        assertThat(parsedStrict.get("tiny").toString()).isEqualTo("0.00001");
        assertThat(parsedStrict.get("negZero")).isEqualTo(-0.0d);
        assertThat(parsedStrict.get("huge")).isEqualTo(new BigDecimal("99999999999999999999999"));

        String serialized = Json.write(parsedStrict);
        Map<String, Object> reparsed = Json.parseObjectRejectingDuplicateKeys(serialized);
        assertThat(reparsed).isEqualTo(parsedStrict);
    }

    @Test
    void duplicateKeyRejectionThrowsJsonException() {
        assertThatThrownBy(() -> Json.parseObjectRejectingDuplicateKeys("{\"a\":1,\"a\":2}"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parseObject("[]"))
                .isInstanceOf(JsonException.class);
        assertThatThrownBy(() -> Json.parse("{unclosed"))
                .isInstanceOf(JsonException.class);
    }

    @Test
    void jsonAccessHandlesMissingWrongTypedAndNumericValues() {
        Map<String, Object> nested = Collections.<String, Object>singletonMap("name", "ok");
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("obj", nested);
        root.put("arr", Arrays.asList("a", "b"));
        root.put("str", "hello");
        root.put("intStr", " 42 ");
        root.put("badInt", "abc");
        root.put("huge", Long.valueOf(Long.MAX_VALUE));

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
        assertThat(JsonAccess.hasKey(root, "obj")).isTrue();
        assertThat(JsonAccess.hasKey(null, "obj")).isFalse();
    }
}
