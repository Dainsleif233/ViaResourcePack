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

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 从 {@link Json} 解析结果里安全取值的小工具。缺键、类型不符统一返回默认值。 */
public final class JsonAccess {

    private static final BigDecimal INT_MIN = BigDecimal.valueOf(Integer.MIN_VALUE);
    private static final BigDecimal INT_MAX = BigDecimal.valueOf(Integer.MAX_VALUE);

    private JsonAccess() {
        throw new UnsupportedOperationException();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Map<String, Object> parent, String key) {
        if (parent == null) {
            return null;
        }
        Object value = parent.get(key);
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> array(Map<String, Object> parent, String key) {
        if (parent == null) {
            return null;
        }
        Object value = parent.get(key);
        return value instanceof List ? (List<Object>) value : null;
    }

    public static String string(Map<String, Object> parent, String key, String fallback) {
        if (parent == null) {
            return fallback;
        }
        Object value = parent.get(key);
        return value instanceof String ? (String) value : fallback;
    }

    /** 取整数。{@code null}、非数字、{@code NaN} 或不可解析的字符串返回 {@code fallback}，超出 {@code int} 范围的数值夹断到边界。 */
    public static int integer(Map<String, Object> parent, String key, int fallback) {
        if (parent == null) {
            return fallback;
        }
        return integer(parent.get(key), fallback);
    }

    /** 把任意已解析的 JSON 值当整数看。 */
    public static int integer(Object value, int fallback) {
        if (value instanceof BigDecimal) {
            BigDecimal exact = (BigDecimal) value;
            if (exact.compareTo(INT_MIN) <= 0) {
                return Integer.MIN_VALUE;
            }
            if (exact.compareTo(INT_MAX) >= 0) {
                return Integer.MAX_VALUE;
            }
            if (exact.scale() > exact.precision()) {
                return 0;
            }
            return exact.intValue();
        }
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d)) {
                return fallback;
            }
            if (d <= Integer.MIN_VALUE) {
                return Integer.MIN_VALUE;
            }
            if (d >= Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
            return (int) d;
        }
        if (value instanceof Number) {
            long l = ((Number) value).longValue();
            if (l <= Integer.MIN_VALUE) {
                return Integer.MIN_VALUE;
            }
            if (l >= Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
            return (int) l;
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public static boolean hasKey(Map<String, Object> parent, String key) {
        return parent != null && parent.containsKey(key);
    }
}
