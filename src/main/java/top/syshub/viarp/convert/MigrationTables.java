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
package top.syshub.viarp.convert;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** 迁移规则共用的资源定位、映射表读取与基础校验辅助。 */
public final class MigrationTables {

    private MigrationTables() {
    }

    public static Map<String, String> pairs(String... entries) {
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (int i = 0; i < entries.length; i += 2) {
            result.put(entries[i], entries[i + 1]);
        }
        return result;
    }

    public static Map<String, String> readMappings(String resource, String sourcePattern, String targetPattern)
            throws IOException {
        InputStream stream = MigrationTables.class.getResourceAsStream(resource);
        if (stream == null) {
            throw new IOException("Missing migration resource " + resource);
        }
        Map<String, String> mappings = new LinkedHashMap<String, String>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\t", -1);
                if (parts.length != 2 || !parts[0].matches(sourcePattern) || !parts[1].matches(targetPattern)
                        || mappings.put(parts[0], parts[1]) != null) {
                    throw new IOException("Invalid migration mapping in " + resource + ": " + line);
                }
            }
        }
        return mappings;
    }

    /** 提取 {@code assets/<namespace>/} 之后且经过命名空间合法性检查的相对路径。 */
    public static String assetPath(String file) {
        if (!file.startsWith("assets/")) {
            return null;
        }
        int slash = file.indexOf('/', "assets/".length());
        if (slash < 0 || !file.substring("assets/".length(), slash).matches("[a-z0-9_.-]+")) {
            return null;
        }
        return file.substring(slash + 1);
    }

    public static boolean resourceId(Object value) {
        if (!(value instanceof String)) {
            return false;
        }
        String id = (String) value;
        int colon = id.indexOf(':');
        return colon < 0 ? resourcePath(id)
                : id.substring(0, colon).matches("[a-z0-9_.-]+") && resourcePath(id.substring(colon + 1));
    }

    public static boolean resourcePath(String path) {
        if (!path.matches("[a-z0-9_./-]+")) {
            return false;
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return false;
            }
        }
        return true;
    }
}
