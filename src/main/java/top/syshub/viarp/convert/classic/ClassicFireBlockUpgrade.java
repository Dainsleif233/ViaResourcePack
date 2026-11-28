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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 2（1.9 / 15w31a）：清洗火方块状态（fire.json）中已废弃的 1.8 属性。
 * <p>
 * 1.8 的 FireBlock 包含 flip（布尔）、alt（布尔）、upper（0..2）三个状态属性；1.9 客户端
 * 在 StateDefinition 中彻底删除了这三个属性，改用 up（布尔）判断上方是否有可燃方块。
 * 若资源包自定义了 fire.json，旧属性会导致 1.9 客户端解析抛出 Unknown property 错误。
 * 本规则将 upper=1/2 映射为 up=true、upper=0 映射为 up=false，剥离失效的 flip/alt，并合并去重变体。
 */
final class ClassicFireBlockUpgrade {

    private ClassicFireBlockUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.endsWith("/blockstates/fire.json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "格式 2");
            if (root == null) {
                continue;
            }
            Map<String, Object> variants = JsonAccess.object(root.get("variants"));
            if (variants == null || variants.isEmpty()) {
                continue;
            }
            boolean needsCleaning = false;
            for (String key : variants.keySet()) {
                if (key.contains("flip=") || key.contains("alt=") || key.contains("upper=")) {
                    needsCleaning = true;
                    break;
                }
            }
            if (!needsCleaning) {
                continue;
            }

            Map<String, Object> newVariants = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Object> entry : variants.entrySet()) {
                String oldKey = entry.getKey();
                Object variantValue = entry.getValue();

                List<String> remaining = new ArrayList<String>();
                boolean up = false;
                boolean hasUpper = false;
                for (String part : oldKey.split(",")) {
                    String token = part.trim();
                    if (token.startsWith("flip=") || token.startsWith("alt=")) {
                        // 忽略 1.8 用于随机旋转变体的废弃布尔属性
                    } else if (token.startsWith("upper=")) {
                        hasUpper = true;
                        String val = token.substring("upper=".length());
                        if ("1".equals(val) || "2".equals(val)) {
                            up = true;
                        }
                    } else if (!token.isEmpty()) {
                        remaining.add(token);
                    }
                }
                if (hasUpper) {
                    remaining.add("up=" + up);
                }
                Collections.sort(remaining);
                String newKey = String.join(",", remaining);

                if (!newVariants.containsKey(newKey)) {
                    newVariants.put(newKey, variantValue);
                } else {
                    Object existing = newVariants.get(newKey);
                    if (existing instanceof List) {
                        @SuppressWarnings("unchecked")
                        List<Object> list = (List<Object>) existing;
                        if (variantValue instanceof List) {
                            for (Object v : (List<?>) variantValue) {
                                if (!list.contains(v)) {
                                    list.add(v);
                                }
                            }
                        } else if (!list.contains(variantValue)) {
                            list.add(variantValue);
                        }
                    } else if (!existing.equals(variantValue)) {
                        List<Object> list = new ArrayList<Object>();
                        list.add(existing);
                        if (variantValue instanceof List) {
                            for (Object v : (List<?>) variantValue) {
                                if (!list.contains(v)) {
                                    list.add(v);
                                }
                            }
                        } else {
                            list.add(variantValue);
                        }
                        newVariants.put(newKey, list);
                    }
                }
            }

            root.put("variants", newVariants);
            workspace.writeText(file, Json.write(root));
        }
    }
}
