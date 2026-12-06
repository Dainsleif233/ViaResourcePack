package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 65.2 改了 lightmap 的 uniform 契约：删掉 int UseBrightLightmap，末尾追加 vec3 AmbientColor。
 * 旧包覆写的 lightmap.fsh 仍能编译，但从第 4 个标量起全部读错位，
 * 所以按原版 65.2 的结构重写：折叠亮光照分支、收起末尾的黑暗 clamp。
 * 结构不认识时只告警、不猜。
 */
final class Lightmap65Upgrades {

    private static final String LIGHTMAP = "assets/minecraft/shaders/core/lightmap.fsh";
    private static final String BRIGHT_FIELD = "int UseBrightLightmap;";
    private static final String SKY_FIELD = "vec3 SkyLightColor;";
    private static final String AMBIENT_FIELD = "vec3 AmbientColor;";
    private static final String CURVED = "float curved_level = level / (4.0 - 3.0 * level);";
    private static final String OLD_RETURN = "return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);";
    private static final String NEW_RETURN = "return level / (4.0 - 3.0 * level);";
    private static final String BRIGHT_IF = "if (lightmapInfo.UseBrightLightmap != 0) {";
    private static final String DARK_IF = "if (lightmapInfo.UseBrightLightmap == 0) {";
    /** 原版 65.1 亮光照分支的正文；不同说明作者改过，丢弃时要告知。 */
    private static final List<String> BRIGHT_BODY = Arrays.asList(
            "color = mix(color, vec3(0.99, 1.12, 1.0), 0.25);",
            "color = clamp(color, 0.0, 1.0);");

    private Lightmap65Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        // 原版按精确路径加载资源：大小写不同的条目本来就不会被使用，不迁移。
        String file = null;
        for (String candidate : workspace.files()) {
            if (LIGHTMAP.equals(candidate)) {
                file = candidate;
                break;
            }
        }
        if (file == null) {
            return;
        }
        String source = workspace.readText(file, "Format 65.2 lightmap shader");
        if (source == null || !source.contains("UseBrightLightmap")) {
            return;
        }
        if (source.contains("AmbientColor")) {
            workspace.deleteFile(file);
            workspace.warn("65.2: removed partially adapted lightmap shader; it still reads UseBrightLightmap "
                    + "but already declares AmbientColor, so the uniform layout cannot be trusted: " + file);
            return;
        }
        String separator = source.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<String>(Arrays.asList(source.split("\r?\n", -1)));
        List<String> notices = new ArrayList<String>();
        String failure = rewriteStruct(lines);
        if (failure == null) {
            failure = rewriteBrightness(lines);
        }
        if (failure == null) {
            failure = foldBranches(lines, notices);
        }
        if (failure != null) {
            workspace.deleteFile(file);
            workspace.warn("65.2: removed lightmap shader; " + failure + ": " + file);
            return;
        }
        String result = String.join(separator, lines);
        if (result.contains("UseBrightLightmap")) {
            workspace.deleteFile(file);
            workspace.warn("65.2: removed lightmap shader; UseBrightLightmap is still read outside the two known "
                    + "branches: " + file);
            return;
        }
        workspace.writeText(file, result);
        for (String notice : notices) {
            workspace.warn("65.2: " + notice + ": " + file);
        }
        workspace.warn("65.2: rewrote the lightmap uniform contract (UseBrightLightmap removed, AmbientColor "
                + "appended); an old shader reads every later field at the wrong offset: " + file);
    }

    /** 删掉 int 字段并在 SkyLightColor 之后补上 AmbientColor；字段顺序不对就不猜。 */
    private static String rewriteStruct(List<String> lines) {
        int bright = indexOfTrimmed(lines, BRIGHT_FIELD);
        int sky = indexOfTrimmed(lines, SKY_FIELD);
        if (bright < 0 || sky < 0) {
            return "could not find the LightmapInfo fields " + BRIGHT_FIELD + " and " + SKY_FIELD;
        }
        int next = sky + 1;
        while (next < lines.size() && lines.get(next).trim().isEmpty()) {
            next++;
        }
        if (next >= lines.size() || !lines.get(next).trim().startsWith("}")) {
            return SKY_FIELD + " is not the last LightmapInfo field";
        }
        String indent = leading(lines.get(sky));
        lines.remove(bright);
        if (bright < sky) {
            sky--;
        }
        lines.add(sky + 1, indent + AMBIENT_FIELD);
        return null;
    }

    private static String rewriteBrightness(List<String> lines) {
        int curved = indexOfTrimmed(lines, CURVED);
        int ret = indexOfTrimmed(lines, OLD_RETURN);
        if (curved >= 0 && ret == curved + 1) {
            lines.set(curved, leading(lines.get(ret)) + NEW_RETURN);
            lines.remove(ret);
            return null;
        }
        if (indexOfTrimmed(lines, NEW_RETURN) >= 0) {
            return null;
        }
        return "could not find the 65.1 get_brightness body";
    }

    /** 把 if/else 折成常规路径，并收掉末尾的黑暗 clamp；保留作者在常规分支里的改动。 */
    private static String foldBranches(List<String> lines, List<String> notices) {
        int bright = indexOfContains(lines, BRIGHT_IF);
        if (bright < 0 || indexOfContains(lines, BRIGHT_IF, bright + 1) >= 0) {
            return "expected exactly one " + BRIGHT_IF;
        }
        int brightEnd = matchingBrace(lines, bright);
        if (brightEnd < 0) {
            return "unbalanced braces after " + BRIGHT_IF;
        }
        int otherwise = -1;
        for (int i = bright + 1; i < brightEnd; i++) {
            if ("} else {".equals(lines.get(i).trim())) {
                otherwise = i;
                break;
            }
        }
        if (otherwise < 0) {
            return "could not find the else branch of " + BRIGHT_IF;
        }
        List<String> discarded = new ArrayList<String>();
        for (int i = bright + 1; i < otherwise; i++) {
            if (!lines.get(i).trim().isEmpty()) {
                discarded.add(lines.get(i).trim());
            }
        }
        if (!discarded.equals(BRIGHT_BODY)) {
            notices.add("dropped a custom bright-lightmap branch; AmbientColor now supplies the End tint");
        }
        String base = leading(lines.get(bright));
        String inner = firstIndent(lines, otherwise + 1, brightEnd);
        List<String> body = inner == null || !inner.startsWith(base) ? null
                : stripIndent(lines, otherwise + 1, brightEnd, inner.substring(base.length()));
        if (body == null) {
            return "unexpected indentation in the normal lightmap branch";
        }
        List<String> replacement = new ArrayList<String>();
        replacement.add(base + "color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);");
        replacement.add(base + "color = clamp(color, 0.0, 1.0);");
        replacement.add("");
        replacement.addAll(body);
        replace(lines, bright, brightEnd + 1, replacement);

        int dark = indexOfContains(lines, DARK_IF);
        if (dark < 0) {
            return "could not find " + DARK_IF;
        }
        int darkEnd = matchingBrace(lines, dark);
        if (darkEnd < 0) {
            return "unbalanced braces after " + DARK_IF;
        }
        String darkBase = leading(lines.get(dark));
        String clampIndent = firstIndent(lines, dark + 1, darkEnd);
        List<String> clamp = clampIndent == null ? new ArrayList<String>()
                : clampIndent.startsWith(darkBase)
                        ? stripIndent(lines, dark + 1, darkEnd, clampIndent.substring(darkBase.length()))
                        : null;
        if (clamp == null) {
            return "unexpected indentation in the darkness clamp";
        }
        replace(lines, dark, darkEnd + 1, clamp);
        return null;
    }

    private static int matchingBrace(List<String> lines, int start) {
        int depth = 0;
        boolean opened = false;
        for (int i = start; i < lines.size(); i++) {
            String line = lines.get(i);
            for (int c = 0; c < line.length(); c++) {
                char ch = line.charAt(c);
                if (ch == '{') {
                    depth++;
                    opened = true;
                } else if (ch == '}') {
                    depth--;
                    if (depth < 0) {
                        return -1;
                    }
                }
            }
            if (opened && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfTrimmed(List<String> lines, String value) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().equals(value)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfContains(List<String> lines, String value) {
        return indexOfContains(lines, value, 0);
    }

    private static int indexOfContains(List<String> lines, String value, int from) {
        for (int i = from; i < lines.size(); i++) {
            if (lines.get(i).contains(value)) {
                return i;
            }
        }
        return -1;
    }

    private static String leading(String line) {
        int end = 0;
        while (end < line.length() && (line.charAt(end) == ' ' || line.charAt(end) == '\t')) {
            end++;
        }
        return line.substring(0, end);
    }

    private static String firstIndent(List<String> lines, int from, int to) {
        for (int i = from; i < to; i++) {
            if (!lines.get(i).trim().isEmpty()) {
                return leading(lines.get(i));
            }
        }
        return null;
    }

    private static List<String> stripIndent(List<String> lines, int from, int to, String indent) {
        List<String> result = new ArrayList<String>();
        for (int i = from; i < to; i++) {
            String line = lines.get(i);
            if (line.trim().isEmpty()) {
                result.add("");
            } else if (line.startsWith(indent)) {
                result.add(line.substring(indent.length()));
            } else {
                return null;
            }
        }
        return result;
    }

    private static void replace(List<String> lines, int from, int to, List<String> replacement) {
        lines.subList(from, to).clear();
        lines.addAll(from, replacement);
    }
}
