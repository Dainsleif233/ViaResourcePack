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
package top.syshub.viarp.convert.classic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 6：墙的四个方向属性从布尔变成 none/low/tall 枚举。
 *
 * <p>旧写法在低墙和高墙状态里画同一块侧板，所以 {@code true} 迁移成同时匹配
 * {@code low} 与 {@code tall} 的并集，{@code false} 迁移成 {@code none}，接缝和外观都与
 * 旧版一致。{@code up} 仍是布尔属性、栅栏的方向属性也仍是布尔，因此只处理
 * {@code *_wall.json}，也只改 north/east/south/west 四个键。并集只在 multipart 条件里
 * 合法：variants 的键由属性名/值逐对比较决定，遇并集直接抛错，所以那里把旧条件拆成
 * 逐条变体。</p>
 */
final class ClassicWallUpgrade {

    private static final String STATES = "assets/minecraft/blockstates/";
    private static final List<String> SIDES = Arrays.asList("north", "east", "south", "west");
    private static final List<String> WALL_SIDES = Arrays.asList("none", "low", "tall");
    private static final List<String> BOTH_HEIGHTS = Arrays.asList("low", "tall");
    private static final List<String> NO_SIDE = Arrays.asList("none");
    private static final int MAX_VARIANTS = 256;

    private ClassicWallUpgrade() {
    }

    static boolean handles(String file) {
        String name = file.toLowerCase(Locale.ROOT);
        return name.startsWith(STATES) && name.endsWith("_wall.json");
    }

    static void apply(UpgradeWorkspace workspace, int edge) throws IOException {
        for (String file : workspace.files()) {
            if (!handles(file)) {
                continue;
            }
            Map<String, Object> state = workspace.readObject(file, "格式 " + edge);
            if (state == null) {
                continue;
            }
            Result result = new Result();
            String problem = migrateMultipart(state.get("multipart"), result);
            if (problem == null) {
                problem = migrateVariants(state.get("variants"), result);
            }
            if (problem != null) {
                workspace.warnFormat(edge, file, problem + "；保留原状态和图型");
                continue;
            }
            if (result.changed) {
                workspace.writeText(file, Json.write(state));
            }
        }
    }

    private static final class Result {
        private boolean changed;
    }

    /** multipart 的 when 一个方向一个取值；旧布尔就地换成枚举写法。 */
    private static String migrateMultipart(Object multipart, Result result) {
        if (multipart == null) {
            return null;
        }
        if (!(multipart instanceof List)) {
            return "multipart 不是数组";
        }
        for (Object element : (List<?>) multipart) {
            Map<String, Object> part = JsonAccess.object(element);
            if (part == null) {
                return "multipart 元素不是对象";
            }
            Map<String, Object> when = JsonAccess.object(part.get("when"));
            if (when == null) {
                continue;
            }
            Map<String, Object> migrated = new LinkedHashMap<String, Object>();
            boolean rewrote = false;
            for (Map.Entry<String, Object> entry : when.entrySet()) {
                String key = entry.getKey();
                Object raw = entry.getValue();
                String inline = inlineSide(key);
                String side = side(key);
                if (inline != null) {
                    // 旧格式曾把取值写进键里；multipart 只认属性名，这种写法本身已失效。
                    side = inline;
                    raw = inlineValue(key);
                    rewrote = true;
                }
                if (side == null) {
                    migrated.put(key, raw);
                    continue;
                }
                List<String> values = convert(raw);
                if (values == null) {
                    return "方向 " + side + " 出现无法识别的取值 '" + raw + "'";
                }
                String joined = joined(values, "|");
                if (!joined.equals(raw)) {
                    rewrote = true;
                }
                if (migrated.put(side, joined) != null) {
                    return "方向 " + side + " 同时出现两种写法";
                }
            }
            if (rewrote) {
                when.clear();
                when.putAll(migrated);
                result.changed = true;
            }
        }
        return null;
    }

    /** variants 的键不支持并集，旧条件要拆成逐条变体。 */
    private static String migrateVariants(Object variants, Result result) {
        if (variants == null) {
            return null;
        }
        Map<String, Object> source = JsonAccess.object(variants);
        if (source == null) {
            return "variants 不是对象";
        }
        Map<String, Object> migrated = new LinkedHashMap<String, Object>();
        boolean rewrote = false;
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            List<String> parts = split(entry.getKey());
            if (parts == null) {
                return "variants 键 '" + entry.getKey() + "' 无法解析";
            }
            boolean legacy = false;
            for (String part : parts) {
                if (inlineSide(part) != null && hasBooleanTerm(inlineValue(part))) {
                    legacy = true;
                }
            }
            if (!legacy) {
                // 已经是 low/tall 的旧键不再改写：键里的并集本来就非法，不能替作者决定取舍。
                migrated.put(entry.getKey(), entry.getValue());
                continue;
            }
            List<List<String>> expanded = new ArrayList<List<String>>();
            expanded.add(new ArrayList<String>());
            for (String part : parts) {
                String side = inlineSide(part);
                if (side == null) {
                    for (List<String> variant : expanded) {
                        variant.add(part);
                    }
                    continue;
                }
                List<String> values = convert(inlineValue(part));
                if (values == null) {
                    return "方向 " + side + " 出现无法识别的取值 '" + inlineValue(part) + "'";
                }
                if (!hasBooleanTerm(inlineValue(part)) && values.size() == 1) {
                    // 已是枚举的取值不在 variants 里展开，只保留原键。
                    for (List<String> variant : expanded) {
                        variant.add(part);
                    }
                    continue;
                }
                if (expanded.size() * values.size() > MAX_VARIANTS) {
                    return "组合超过 " + MAX_VARIANTS + " 条变体";
                }
                List<List<String>> next = new ArrayList<List<String>>();
                for (List<String> variant : expanded) {
                    for (String value : values) {
                        List<String> copy = new ArrayList<String>(variant);
                        copy.add(side + "=" + value);
                        next.add(copy);
                    }
                }
                expanded = next;
            }
            if (expanded.size() == 1 && joined(expanded.get(0), ",").equals(entry.getKey())) {
                migrated.put(entry.getKey(), entry.getValue());
                continue;
            }
            rewrote = true;
            for (List<String> variant : expanded) {
                String key = joined(variant, ",");
                if (migrated.put(key, entry.getValue()) != null) {
                    return "变体 '" + key + "' 由多个旧条件生成";
                }
            }
        }
        if (rewrote) {
            source.clear();
            source.putAll(migrated);
            result.changed = true;
        }
        return null;
    }

    /** 旧布尔与目标枚举都归一成目标取值；并集保持，未知取值返回 null。 */
    private static List<String> convert(Object raw) {
        if (raw instanceof Boolean) {
            return ((Boolean) raw).booleanValue() ? BOTH_HEIGHTS : NO_SIDE;
        }
        if (!(raw instanceof String)) {
            return null;
        }
        List<String> values = new ArrayList<String>();
        for (String term : ((String) raw).trim().split("\\|", -1)) {
            String trimmed = term.trim();
            boolean negated = trimmed.startsWith("!");
            String name = (negated ? trimmed.substring(1) : trimmed).toLowerCase(Locale.ROOT);
            if ("true".equals(name) && !negated) {
                add(values, BOTH_HEIGHTS);
                continue;
            }
            if ("false".equals(name) && !negated) {
                add(values, NO_SIDE);
                continue;
            }
            if (!WALL_SIDES.contains(name)) {
                return null;
            }
            String value = negated ? "!" + name : name;
            if (!values.contains(value)) {
                values.add(value);
            }
        }
        return values.isEmpty() ? null : values;
    }

    private static boolean hasBooleanTerm(String value) {
        for (String term : value.split("\\|", -1)) {
            String name = term.trim();
            if (name.startsWith("!")) {
                name = name.substring(1);
            }
            if ("true".equalsIgnoreCase(name) || "false".equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static void add(List<String> target, List<String> values) {
        for (String value : values) {
            if (!target.contains(value)) {
                target.add(value);
            }
        }
    }

    private static List<String> split(String key) {
        if (key.trim().isEmpty()) {
            return new ArrayList<String>();
        }
        List<String> parts = new ArrayList<String>();
        for (String part : key.split(",", -1)) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            parts.add(trimmed);
        }
        return parts;
    }

    private static String joined(List<String> parts, String separator) {
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (result.length() > 0) {
                result.append(separator);
            }
            result.append(part);
        }
        return result.toString();
    }

    /** 键本身就是一个方向名（multipart 的 when 内部）。 */
    private static String side(String key) {
        String name = key.trim().toLowerCase(Locale.ROOT);
        return SIDES.contains(name) ? name : null;
    }

    /** {@code north=true} 这种把取值写进键里的旧形式，返回方向名。 */
    private static String inlineSide(String part) {
        int equals = part.indexOf('=');
        return equals <= 0 ? null : side(part.substring(0, equals));
    }

    private static String inlineValue(String part) {
        return part.substring(part.indexOf('=') + 1).trim();
    }
}
