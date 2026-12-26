package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 62 → 63 的 core 着色器契约。1.21.6-pre1 把 61 改成「每面 6 个非索引顶点」的云重新改回
 * 「每面 4 顶点 + 索引绘制」，{@code CloudRenderer} 恢复顺序索引缓冲并调用 {@code drawIndexed}。
 * 61 的展开规则是确定的（每组 4 项展开为 {@code [v0,v1,v2,v2,v3,v0]}），所以能在结构完全匹配时
 * 精确逆变换；作者改过的索引表达式或顶点表无法证明意图，只告警保留（与 {@link Shader61Upgrades} 一致）。
 * 原版只从 {@code assets/minecraft/} 装载 core 阶段，所以自定义命名空间不读不改不报。
 */
final class Shader63Upgrades {

    private static final int FORMAT = 63;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";

    private static final Pattern CLOUD_INDEX = Pattern.compile("^(\\h*)int\\h+quadVertex\\h*=\\h*gl_VertexID\\h*%\\h*6\\h*;$");
    private static final Pattern CLOUD_OFFSET = Pattern.compile(
            "^(\\h*)int\\h+index\\h*=\\h*\\(\\h*gl_VertexID\\h*/\\h*6\\h*\\)\\h*\\*\\h*3\\h*;$");
    private static final Pattern CLOUD_ARRAY = Pattern.compile("^\\h*const\\h+vec3\\[\\]\\h+vertices\\h*=\\h*vec3\\[\\]\\(\\h*$");
    private static final Pattern CLOUD_ENTRY = Pattern.compile("^\\h*vec3\\h*\\(.*\\)\\h*,?\\h*$");
    private static final Pattern CLOUD_VERTEX = Pattern.compile(
            "vertices\\[\\h*\\(\\h*direction\\h*\\*\\h*6\\h*\\)\\h*\\+\\h*\\(\\h*isInsideFace\\h*\\?\\h*5\\h*-\\h*quadVertex\\h*:\\h*quadVertex\\h*\\)\\h*\\]");

    private Shader63Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateClouds(workspace);
    }

    /**
     * 61 把每组 4 个顶点展开成 {@code [v0,v1,v2,v2,v3,v0]}，并改成非索引的 6 顶点绘制。
     * 63 恢复 4 顶点 + 索引，所以把每组 6 项收回前 4 项，并还原索引表达式。
     */
    private static void migrateClouds(UpgradeWorkspace workspace) throws IOException {
        String file = CORE + "rendertype_clouds.vsh";
        String text = readShader(workspace, file);
        if (text == null) {
            return;
        }
        boolean crlf = hasCrlf(text);
        String normalized = normalize(text);
        if (!normalized.contains("gl_VertexID") || normalized.contains("gl_InstanceID")) {
            // 已是 63 形式，或还是 60 的实例化形式（由 61 节点负责）。
            return;
        }
        String[] lines = lines(normalized);
        int indexLine = uniqueLine(lines, CLOUD_INDEX);
        int offsetLine = uniqueLine(lines, CLOUD_OFFSET);
        int vertexHits = countMatches(normalized, CLOUD_VERTEX);
        if (indexLine < 0 && offsetLine < 0 && vertexHits == 0) {
            return;
        }
        if (indexLine < 0 || offsetLine < 0 || vertexHits != 1) {
            warnAmbiguous(workspace, file, "the index expressions are not the 61 expansion");
            return;
        }
        List<String> result = new ArrayList<String>();
        boolean inArray = false;
        List<String> group = new ArrayList<String>();
        int entries = 0;
        int lastEntry = -1;
        for (String line : lines) {
            if (!inArray) {
                if (CLOUD_ARRAY.matcher(line).matches()) {
                    inArray = true;
                }
                result.add(line);
                continue;
            }
            if (line.trim().startsWith(");")) {
                if (!group.isEmpty()) {
                    warnAmbiguous(workspace, file, "the vertex table could not be grouped exactly");
                    return;
                }
                inArray = false;
                result.add(line);
                continue;
            }
            if (CLOUD_ENTRY.matcher(line).matches()) {
                group.add(line);
                if (group.size() == 6) {
                    if (!sameEntry(group.get(0), group.get(5)) || !sameEntry(group.get(2), group.get(3))) {
                        warnAmbiguous(workspace, file, "the vertex table is not the 61 [v0,v1,v2,v2,v3,v0] expansion");
                        return;
                    }
                    // 61 的展开是 [v0,v1,v2,v2,v3,v0]：取回 v0,v1,v2,v3（第 4 项是重复的 v2）。
                    result.add(withComma(group.get(0), true));
                    result.add(withComma(group.get(1), true));
                    result.add(withComma(group.get(2), true));
                    result.add(withComma(group.get(4), true));
                    lastEntry = result.size();
                    entries += 4;
                    group.clear();
                }
            } else {
                if (!group.isEmpty()) {
                    warnAmbiguous(workspace, file, "the vertex table could not be grouped exactly");
                    return;
                }
                result.add(line);
            }
        }
        if (inArray || entries != 24) {
            warnAmbiguous(workspace, file, "the vertex table is not the 61 36-entry layout");
            return;
        }
        // 顶点表最后一条不能带逗号（GLSL 数组构造不接受尾逗号）。
        result.set(lastEntry - 1, withComma(result.get(lastEntry - 1), false));
        for (int i = 0; i < result.size(); i++) {
            String line = result.get(i);
            Matcher matcher = CLOUD_INDEX.matcher(line);
            if (matcher.matches()) {
                result.set(i, matcher.group(1) + "int quadVertex = gl_VertexID % 4;");
                continue;
            }
            matcher = CLOUD_OFFSET.matcher(line);
            if (matcher.matches()) {
                result.set(i, matcher.group(1) + "int index = (gl_VertexID / 4) * 3;");
                continue;
            }
            if (CLOUD_VERTEX.matcher(line).find()) {
                result.set(i, CLOUD_VERTEX.matcher(line).replaceFirst(
                        Matcher.quoteReplacement("vertices[(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)]")));
            }
        }
        workspace.writeText(file, restore(join(result), crlf));
        warn(workspace, file, "format 63 draws clouds with 4 indexed vertices per face; collapsed the 61 vertex table"
                + " and rewrote the index expressions");
    }

    private static boolean sameEntry(String left, String right) {
        return stripComma(left).equals(stripComma(right));
    }

    private static String stripComma(String line) {
        String trimmed = line.trim();
        return trimmed.endsWith(",") ? trimmed.substring(0, trimmed.length() - 1).trim() : trimmed;
    }

    private static void warnAmbiguous(UpgradeWorkspace workspace, String file, String detail) {
        warn(workspace, file, "format 63 draws clouds with 4 indexed vertices per face instead of 6, but " + detail
                + "; left it unchanged for a manual migration");
    }

    private static void warn(UpgradeWorkspace workspace, String file, String message) {
        workspace.warnFormat(FORMAT, file, message);
    }

    private static String readShader(UpgradeWorkspace workspace, String file) throws IOException {
        if (!workspace.hasFile(file)) {
            return null;
        }
        return workspace.readText(file, "Format " + FORMAT);
    }

    private static boolean hasCrlf(String text) {
        return text.indexOf("\r\n") >= 0;
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n");
    }

    private static String restore(String text, boolean crlf) {
        return crlf ? text.replace("\n", "\r\n") : text;
    }

    private static String[] lines(String text) {
        return text.split("\n", -1);
    }

    private static String join(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines.get(i));
        }
        return builder.toString();
    }

    private static int countMatches(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        int total = 0;
        while (matcher.find()) {
            total++;
        }
        return total;
    }

    private static int countLines(String[] lines, Pattern pattern) {
        int total = 0;
        for (String line : lines) {
            if (pattern.matcher(line).matches()) {
                total++;
            }
        }
        return total;
    }

    /** 唯一命中返回行号；缺失返回 -1；多行命中返回 -2。 */
    private static int uniqueLine(String[] lines, Pattern pattern) {
        int hit = -1;
        for (int i = 0; i < lines.length; i++) {
            if (pattern.matcher(lines[i]).matches()) {
                if (hit >= 0) {
                    return -2;
                }
                hit = i;
            }
        }
        return hit;
    }

    private static String withComma(String line, boolean comma) {
        String trimmed = line;
        while (!trimmed.isEmpty() && Character.isWhitespace(trimmed.charAt(trimmed.length() - 1))) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        boolean has = trimmed.endsWith(",");
        if (comma && !has) {
            return trimmed + ",";
        }
        if (!comma && has) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
