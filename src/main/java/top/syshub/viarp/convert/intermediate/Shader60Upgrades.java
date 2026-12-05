package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/** 60：25w19a 重写了 include/fog.glsl 的 Fog 块与函数 API（FogStart/FogEnd 改名、FogShape 删除、
 *  linear_fog/fog_distance 系列换成 apply_fog/total_fog_value 等），旧契约的覆写无法与新的阶段文件共存。 */
final class Shader60Upgrades {
    private static final int FORMAT = 60;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String FOG_INCLUDE = SHADERS + "include/fog.glsl";
    private static final long MAX_SCAN_BYTES = 16L * 1024 * 1024;

    /** 25w18a 及以前的 fog 契约。 */
    private static final Pattern[] LEGACY = patterns(
            "FogShape", "FogStart", "FogEnd", "linear_fog", "linear_fog_fade", "fog_distance");
    /** 25w19a 起的 fog 契约（docs/research/resource-pack-versions/03.md:652-674）。 */
    private static final Pattern[] MODERN = patterns(
            "FogEnvironmentalStart", "FogEnvironmentalEnd", "FogRenderDistanceStart", "FogRenderDistanceEnd",
            "apply_fog", "total_fog_value", "linear_fog_value", "fog_spherical_distance", "fog_cylindrical_distance");

    private Shader60Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Set<String> legacyUsers = legacyUsers(workspace);
        if (workspace.hasFile(FOG_INCLUDE)) {
            String text = workspace.readText(FOG_INCLUDE, "Format 60");
            String masked = text == null ? null : stripComments(text);
            if (masked != null) {
                boolean legacy = matchesAny(masked, LEGACY);
                boolean modern = matchesAny(masked, MODERN);
                if (legacy && !modern) {
                    if (legacyUsers.isEmpty()) {
                        workspace.deleteFile(FOG_INCLUDE);
                        workspace.warnFormat(FORMAT, FOG_INCLUDE,
                                "defines the pre-25w19a fog API and no other shader source references it; removed so the rewritten vanilla include applies");
                    } else {
                        workspace.warnFormat(FORMAT, FOG_INCLUDE,
                                "keeps the pre-25w19a fog API while other shader sources still reference it; retained");
                    }
                } else if (legacy) {
                    workspace.warnFormat(FORMAT, FOG_INCLUDE, "mixes pre- and post-25w19a fog symbols; retained");
                }
            }
        }
        for (String file : legacyUsers) {
            workspace.warnFormat(FORMAT, file,
                    "references the pre-25w19a fog API; 25w19a rewrote include/fog.glsl and this file may fail to compile");
        }
    }

    /** 除 fog.glsl 外仍引用旧 fog 符号的着色器源码；决定是否还能安全删除旧 include。 */
    private static Set<String> legacyUsers(UpgradeWorkspace workspace) throws IOException {
        Set<String> users = new LinkedHashSet<String>();
        long remaining = MAX_SCAN_BYTES;
        boolean budgetReported = false;
        for (String file : workspace.files()) {
            if (!file.startsWith(SHADERS) || file.equals(FOG_INCLUDE)) {
                continue;
            }
            if (!file.endsWith(".vsh") && !file.endsWith(".fsh") && !file.endsWith(".glsl")) {
                continue;
            }
            long size = Files.size(workspace.path(file));
            if (size > remaining) {
                if (!budgetReported) {
                    workspace.warnFormat(FORMAT, file,
                            "shader scan budget exceeded; remaining sources were not checked for the pre-25w19a fog API");
                    budgetReported = true;
                }
                break;
            }
            remaining -= size;
            String text = workspace.readText(file, "Format 60");
            if (text != null && matchesAny(stripComments(text), LEGACY)) {
                users.add(file);
            }
        }
        return users;
    }

    private static Pattern[] patterns(String... symbols) {
        Pattern[] result = new Pattern[symbols.length];
        for (int i = 0; i < symbols.length; i++) {
            result[i] = Pattern.compile("\\b" + Pattern.quote(symbols[i]) + "\\b");
        }
        return result;
    }

    private static boolean matchesAny(String text, Pattern[] patterns) {
        for (Pattern pattern : patterns) {
            if (pattern.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    /** 去掉注释但保留字符串字面量；块注释替换为一个空格，避免拼接出新的标识符。 */
    private static String stripComments(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int index = 0;
        while (index < text.length()) {
            char current = text.charAt(index);
            if (current == '/' && index + 1 < text.length() && text.charAt(index + 1) == '/') {
                while (index < text.length() && text.charAt(index) != '\n') {
                    index++;
                }
            } else if (current == '/' && index + 1 < text.length() && text.charAt(index + 1) == '*') {
                index += 2;
                while (index + 1 < text.length() && !(text.charAt(index) == '*' && text.charAt(index + 1) == '/')) {
                    index++;
                }
                index = Math.min(text.length(), index + 2);
                out.append(' ');
            } else if (current == '"') {
                out.append(current);
                index++;
                while (index < text.length() && text.charAt(index) != '"') {
                    out.append(text.charAt(index));
                    index++;
                }
                if (index < text.length()) {
                    out.append(text.charAt(index));
                    index++;
                }
            } else {
                out.append(current);
                index++;
            }
        }
        return out.toString();
    }
}
