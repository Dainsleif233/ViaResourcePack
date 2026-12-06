package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 90.0 把半透明绘制改为 OIT（order-independent transparency）：同一条管线按深度边界、
 * 透射率与颜色累积三个阶段各编译一次，片元着色器必须在 alpha-only 阶段只写目标附件、
 * 在累积阶段按透射率加权。旧覆写不认识这些宏，虽然还能编译，但打开「改进的透明度」后
 * 半透明会消失、过亮或遮挡错乱，所以这里注入骨架并保留作者自己的颜色表达式。
 * 同一节点还把 rendertype_clouds/rendertype_world_border 改名为 clouds/world_border，
 * 并删除了被 OIT 取代的 transparency 后处理链。
 */
final class Shader90Upgrades {

    private static final int FORMAT = 90;
    private static final String VANILLA = UpgradeWorkspace.VANILLA;
    private static final String CORE = VANILLA + "shaders/core/";
    private static final String POST = VANILLA + "shaders/post/";
    private static final String LEGACY_POST_EFFECT = VANILLA + "post_effect/transparency.json";
    private static final String LEGACY_POST_SHADER = POST + "transparency.fsh";
    private static final String CONTEXT = "Format 90 shader";
    private static final String OIT_IMPORT = "#moj_import <minecraft:oit.glsl>";
    private static final String FRAGMENT_OUTPUT = "out vec4 fragColor;";

    /** 90.0 改名的程序：旧路径在新版本没有任何入口。 */
    private static final String[][] RENAMES = {
            {"rendertype_clouds.vsh", "clouds.vsh"},
            {"rendertype_clouds.fsh", "clouds.fsh"},
            {"rendertype_world_border.vsh", "world_border.vsh"},
            {"rendertype_world_border.fsh", "world_border.fsh"}
    };

    /** 90.0 接入 OIT 的片元程序（改名后的名字）。 */
    private static final List<String> OIT_FRAGMENTS = Arrays.asList(
            "block", "clouds", "entity", "item", "particle", "position_color",
            "rendertype_beacon_beam", "rendertype_crumbling", "rendertype_entity_shadow",
            "rendertype_lightning", "rendertype_lines", "terrain", "text", "text_background",
            "world_border");

    private static final Pattern MAIN = Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*\\)\\s*\\{");
    private static final Pattern ASSIGNMENT = Pattern.compile("\\bfragColor\\s*=(?!=)");
    private static final Pattern APPLY_FOG = Pattern.compile("^apply_fog\\s*\\(");
    private static final Pattern LOOP_HEADER = Pattern.compile("\\b(for|while|do)\\b");
    private static final Pattern FRAGMENT_OUTPUT_NAME = Pattern.compile("\\bfragColor\\b");

    private Shader90Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        renamePrograms(workspace);
        injectOit(workspace);
        deleteLegacyPostChain(workspace);
    }

    private static void renamePrograms(UpgradeWorkspace workspace) throws IOException {
        Set<String> paths = workspace.foldedFiles();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (String[] rename : RENAMES) {
            String source = CORE + rename[0];
            String target = CORE + rename[1];
            if (!workspace.hasFile(source)) {
                continue;
            }
            if (workspace.isOccupied(paths, target)) {
                // 目标处已有文件说明作者提前做了适配，按红线 13 的「挪」删旧保新。
                workspace.deleteFile(source);
                workspace.warnFormat(FORMAT, source, "the program was renamed to " + target
                        + " and the pack already ships the new path; removed the legacy file");
            } else {
                moves.put(source, target);
            }
        }
        if (!moves.isEmpty()) {
            workspace.moveFiles(moves);
        }
    }

    private static void deleteLegacyPostChain(UpgradeWorkspace workspace) throws IOException {
        for (String file : Arrays.asList(LEGACY_POST_EFFECT, LEGACY_POST_SHADER)) {
            if (!workspace.hasFile(file)) {
                continue;
            }
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "the improved-transparency post chain was replaced by OIT, so this "
                    + "override can never be consumed; removed it so the vanilla OIT composite applies");
        }
    }

    private static void injectOit(UpgradeWorkspace workspace) throws IOException {
        for (String program : OIT_FRAGMENTS) {
            String file = CORE + program + ".fsh";
            if (!workspace.hasFile(file)) {
                continue;
            }
            String source = workspace.readText(file, CONTEXT);
            String migrated = injectOit(source);
            if (migrated == null) {
                workspace.warnFormat(FORMAT, file, "the fragment stage could not be adapted to the OIT passes; with "
                        + "improved transparency enabled this override writes wrong depth bounds or transmittance. "
                        + "Kept the file unchanged.");
            } else if (!migrated.equals(source)) {
                workspace.writeText(file, migrated);
            }
        }
    }

    /**
     * 返回适配后的源码；已适配时原样返回；无法安全注入时返回 null（由调用方告警保留）。
     */
    private static String injectOit(String source) {
        if (hasOit(source)) {
            return source;
        }
        String masked = maskComments(source);
        int[] output = fragmentOutput(masked);
        if (output == null) {
            return null;
        }
        Matcher main = MAIN.matcher(masked);
        if (!main.find()) {
            return null;
        }
        int bodyStart = main.end() - 1;
        int bodyEnd = matchingBrace(masked, bodyStart);
        if (bodyEnd < 0) {
            return null;
        }
        List<int[]> assignments = new ArrayList<int[]>();
        Matcher assignment = ASSIGNMENT.matcher(masked);
        assignment.region(bodyStart + 1, bodyEnd);
        while (assignment.find()) {
            int semicolon = masked.indexOf(';', assignment.end());
            if (semicolon < 0 || semicolon >= bodyEnd || insideLoop(masked, bodyStart, assignment.start())) {
                return null;
            }
            assignments.add(new int[]{assignment.start(), semicolon + 1});
        }
        int position = importPosition(masked);
        // 声明之外只允许 main 里这些赋值；辅助函数或其他成员写法在 alpha-only 阶段会失去 fragColor。
        if (assignments.isEmpty() || position < 0
                || countFragmentOutput(masked) != assignments.size() + 1) {
            return null;
        }
        String newline = source.indexOf("\r\n") >= 0 ? "\r\n" : "\n";
        List<Replacement> replacements = new ArrayList<Replacement>();
        replacements.add(new Replacement(position, position, newline + OIT_IMPORT));
        String indent = indentation(source, output[0]);
        replacements.add(new Replacement(output[0], output[1], "#ifndef OIT_ALPHA_ONLY" + newline + indent
                + FRAGMENT_OUTPUT + newline + "#endif"));
        for (int[] range : assignments) {
            String rewritten = rewriteAssignment(source, masked, range[0], range[1], newline);
            if (rewritten == null) {
                return null;
            }
            replacements.add(new Replacement(range[0], range[1], rewritten));
        }
        StringBuilder result = new StringBuilder(source);
        // 替换点按出现顺序加入：import < 声明 < 各赋值，从后往前套用可保持偏移。
        for (int i = replacements.size() - 1; i >= 0; i--) {
            Replacement replacement = replacements.get(i);
            result.replace(replacement.start, replacement.end, replacement.text);
        }
        return result.toString();
    }

    private static boolean hasOit(String source) {
        return source.contains("OIT_ALPHA_ONLY") || source.contains("executeAlphaOnlyPhase")
                || source.contains(OIT_IMPORT) || source.contains("sampleColorForAccumulation");
    }

    /** 注释一律当空白处理，长度不变，偏移仍可直接用于原文。 */
    private static String maskComments(String source) {
        StringBuilder masked = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '/') {
                while (i < source.length() && source.charAt(i) != '\n') {
                    masked.append(source.charAt(i) == '\r' ? '\r' : ' ');
                    i++;
                }
            } else if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '*') {
                masked.append("  ");
                i += 2;
                while (i < source.length()) {
                    if (source.charAt(i) == '*' && i + 1 < source.length() && source.charAt(i + 1) == '/') {
                        masked.append("  ");
                        i += 2;
                        break;
                    }
                    char inner = source.charAt(i);
                    masked.append(inner == '\n' || inner == '\r' ? inner : ' ');
                    i++;
                }
            } else {
                masked.append(c);
                i++;
            }
        }
        return masked.toString();
    }

    /** 唯一的、独占一行的 {@code out vec4 fragColor;}；带 layout 等限定符时不动。 */
    private static int[] fragmentOutput(String masked) {
        int index = masked.indexOf(FRAGMENT_OUTPUT);
        if (index < 0 || masked.indexOf(FRAGMENT_OUTPUT, index + 1) >= 0) {
            return null;
        }
        int lineStart = masked.lastIndexOf('\n', index) + 1;
        if (!masked.substring(lineStart, index).trim().isEmpty()) {
            return null;
        }
        return new int[]{index, index + FRAGMENT_OUTPUT.length()};
    }

    private static int countFragmentOutput(String masked) {
        int count = 0;
        Matcher matcher = FRAGMENT_OUTPUT_NAME.matcher(masked);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static int matchingBrace(String masked, int open) {
        int depth = 0;
        for (int i = open; i < masked.length(); i++) {
            char c = masked.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** 赋值若在循环体里，alpha-only 阶段会被执行多次，宁可不注入。 */
    private static boolean insideLoop(String masked, int bodyStart, int position) {
        Deque<Boolean> loops = new ArrayDeque<Boolean>();
        int segment = bodyStart + 1;
        int parentheses = 0;
        for (int i = bodyStart + 1; i < position; i++) {
            char c = masked.charAt(i);
            if (c == '(') {
                parentheses++;
            } else if (c == ')') {
                parentheses--;
            } else if (parentheses == 0 && c == '{') {
                loops.push(Boolean.valueOf(LOOP_HEADER.matcher(masked.substring(segment, i)).find()));
                segment = i + 1;
            } else if (parentheses == 0 && c == '}') {
                if (!loops.isEmpty()) {
                    loops.pop();
                }
                segment = i + 1;
            } else if (parentheses == 0 && c == ';') {
                segment = i + 1;
            }
        }
        if (LOOP_HEADER.matcher(masked.substring(segment, position)).find()) {
            return true;
        }
        for (Boolean loop : loops) {
            if (loop.booleanValue()) {
                return true;
            }
        }
        return false;
    }

    /** 插在最后一个顶层 #moj_import 之后；没有时退到 #version 之后。 */
    private static int importPosition(String masked) {
        int result = -1;
        int depth = 0;
        int lineStart = 0;
        while (lineStart < masked.length()) {
            int lineEnd = masked.indexOf('\n', lineStart);
            if (lineEnd < 0) {
                lineEnd = masked.length();
            }
            String line = masked.substring(lineStart, lineEnd).trim();
            if (line.startsWith("#if")) {
                depth++;
            } else if (line.startsWith("#endif")) {
                depth = Math.max(0, depth - 1);
            } else if (line.startsWith("#moj_import") && depth == 0) {
                result = lineEnd;
            }
            lineStart = lineEnd + 1;
        }
        if (result < 0) {
            int version = masked.indexOf("#version");
            if (version < 0) {
                return -1;
            }
            result = masked.indexOf('\n', version);
            if (result < 0) {
                return masked.length();
            }
        }
        return result > 0 && masked.charAt(result - 1) == '\r' ? result - 1 : result;
    }

    private static String indentation(String source, int position) {
        int start = source.lastIndexOf('\n', position) + 1;
        int end = start;
        while (end < source.length() && (source.charAt(end) == ' ' || source.charAt(end) == '\t')) {
            end++;
        }
        return source.substring(start, end);
    }

    /**
     * 把一次 {@code fragColor = ...;} 改写为按阶段分流的块，颜色表达式只求值一次。
     * {@code apply_fog(..., FogColor)} 的结尾按原版口径把雾色也按 alpha 预乘。
     */
    private static String rewriteAssignment(String source, String masked, int start, int end, String newline) {
        int equals = masked.indexOf('=', start);
        if (equals < 0 || equals >= end) {
            return null;
        }
        String expression = source.substring(equals + 1, end - 1).trim();
        if (expression.isEmpty()) {
            return null;
        }
        String indent = indentation(source, start) + "    ";
        String color = uniqueName(source, "viarpOitColor");
        String[] fog = parseFog(expression);
        StringBuilder result = new StringBuilder();
        result.append('{').append(newline);
        result.append(indent).append("vec4 ").append(color).append(" = ")
                .append(fog == null ? expression : fog[0]).append(';').append(newline);
        result.append(indent).append("#ifdef OIT_ALPHA_ONLY").append(newline);
        result.append(indent).append("executeAlphaOnlyPhase(gl_FragCoord.z, ").append(color).append(".a);").append(newline);
        result.append(indent).append("#else").append(newline);
        result.append(indent).append("    #ifdef OIT_ACCUMULATE").append(newline);
        result.append(indent).append("    ").append(color).append(" = sampleColorForAccumulation(")
                .append(color).append(");").append(newline);
        if (fog != null) {
            String fogColor = uniqueName(source, "viarpOitFog");
            result.append(indent).append("    vec4 ").append(fogColor).append(" = vec4(FogColor.rgb * ")
                    .append(color).append(".a, FogColor.a);").append(newline);
            result.append(indent).append("    #else").append(newline);
            result.append(indent).append("    vec4 ").append(fogColor).append(" = FogColor;").append(newline);
            result.append(indent).append("    #endif").append(newline);
            result.append(indent).append("    fragColor = apply_fog(").append(color);
            if (!fog[1].isEmpty()) {
                result.append(", ").append(fog[1]);
            }
            result.append(", ").append(fogColor).append(");").append(newline);
        } else {
            result.append(indent).append("    #endif").append(newline);
            result.append(indent).append("    fragColor = ").append(color).append(';').append(newline);
        }
        result.append(indent).append("#endif").append(newline);
        result.append(indent, 0, indent.length() - 4).append('}');
        return result.toString();
    }

    /** 返回 {颜色参数, 其余参数}；不是以 FogColor 收尾的 apply_fog 调用时返回 null。 */
    private static String[] parseFog(String expression) {
        if (!APPLY_FOG.matcher(expression).find()) {
            return null;
        }
        List<String> arguments = splitArguments(expression);
        if (arguments == null || arguments.size() < 2
                || !"FogColor".equals(arguments.get(arguments.size() - 1))) {
            return null;
        }
        StringBuilder middle = new StringBuilder();
        for (int i = 1; i < arguments.size() - 1; i++) {
            if (middle.length() > 0) {
                middle.append(", ");
            }
            middle.append(arguments.get(i));
        }
        return new String[]{arguments.get(0), middle.toString()};
    }

    private static List<String> splitArguments(String call) {
        int open = call.indexOf('(');
        if (open < 0) {
            return null;
        }
        List<String> arguments = new ArrayList<String>();
        int depth = 0;
        int start = open + 1;
        for (int i = open + 1; i < call.length(); i++) {
            char c = call.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                if (depth == 0) {
                    if (i != call.length() - 1) {
                        return null;
                    }
                    arguments.add(call.substring(start, i).trim());
                    return arguments;
                }
                depth--;
            } else if (c == ',' && depth == 0) {
                arguments.add(call.substring(start, i).trim());
                start = i + 1;
            }
        }
        return null;
    }

    private static String uniqueName(String source, String name) {
        String candidate = name;
        while (source.contains(candidate)) {
            candidate = candidate + "_";
        }
        return candidate;
    }

    private static final class Replacement {
        private final int start;
        private final int end;
        private final String text;

        Replacement(int start, int end, String text) {
            this.start = start;
            this.end = end;
            this.text = text;
        }
    }
}
