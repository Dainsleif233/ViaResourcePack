package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 96.0 把 terrain 的块可见度 varying 从「多重绘制下才声明的 flat 拷贝」改成「始终声明的
 * smooth 距离淡入」，并修正了 OIT 采样里平均吸收率的计算顺序。只覆写顶点或片元之一的旧包
 * 会因限定符不一致或缺生产者而链接失败，整次资源重载随之中止，所以能精确改写的必须改写。
 */
final class Shader96Upgrades {

    private static final int FORMAT = 96;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String TERRAIN_VERTEX = SHADERS + "core/terrain.vsh";
    private static final String TERRAIN_FRAGMENT = SHADERS + "core/terrain.fsh";
    private static final String OIT_SAMPLE = SHADERS + "include/oit_sample.glsl";
    private static final String CONTEXT = "Format 96 shader";

    private static final String FLAT_OUT = "layout(location = 4) flat out float ChunkVisibility;";
    private static final String FLAT_IN = "layout(location = 4) flat in float ChunkVisibility;";
    private static final String SMOOTH_OUT = "layout(location = 4) out float chunkVisibility;";
    private static final String SMOOTH_IN = "layout(location = 4) in float chunkVisibility;";
    private static final String OLD_ATTRIBUTE = "layout(location = 5) in float InChunkVisibility;";
    private static final String NEW_ATTRIBUTE = "layout(location = 5) in float ChunkVisibility;";
    private static final String OLD_ASSIGNMENT = "ChunkVisibility = InChunkVisibility;";
    private static final String NEW_ASSIGNMENT =
            "const float chunkFullyVisibleRange = 16.0;\n"
            + "float dist = length(pos);\n"
            + "chunkVisibility = mix(1.0, ChunkVisibility, clamp((dist - chunkFullyVisibleRange) / chunkFullyVisibleRange, 0.0, 1.0));";

    private Shader96Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateTerrainVertex(workspace);
        migrateTerrainFragment(workspace);
        reorderOitSampleAbsorbance(workspace);
    }

    private static void migrateTerrainVertex(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, TERRAIN_VERTEX);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains(SMOOTH_OUT)) {
            return;
        }
        String newline = newline(text);
        String migrated = replaceDeclaration(text, FLAT_OUT, SMOOTH_OUT, newline);
        migrated = replaceLine(migrated, OLD_ATTRIBUTE, NEW_ATTRIBUTE);
        migrated = replaceGuarded(migrated, OLD_ASSIGNMENT, NEW_ASSIGNMENT, newline);
        if (migrated.equals(text)) {
            return;
        }
        boolean complete = !migrated.contains("InChunkVisibility")
                && !migrated.contains("flat out float ChunkVisibility")
                && migrated.contains(SMOOTH_OUT)
                && migrated.contains("chunkVisibility = mix(")
                && Pattern.compile("\\bvec3\\s+pos\\b").matcher(migrated).find();
        if (!complete) {
            workspace.warnFormat(FORMAT, file, "the chunk visibility varying is now an always-declared smooth "
                    + "value faded by distance; this stage still declares it flat or misses the vertex position, "
                    + "so it could not be rewritten and may fail to link. Kept unchanged.");
            return;
        }
        workspace.writeText(file, migrated);
    }

    private static void migrateTerrainFragment(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, TERRAIN_FRAGMENT);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains(SMOOTH_IN)) {
            return;
        }
        String migrated = replaceDeclaration(text, FLAT_IN, SMOOTH_IN, newline(text));
        if (migrated.equals(text)) {
            return;
        }
        migrated = Pattern.compile("\\bChunkVisibility\\b").matcher(migrated).replaceAll("chunkVisibility");
        if (migrated.contains("flat in float ChunkVisibility")) {
            workspace.warnFormat(FORMAT, file, "the chunk visibility varying is now smooth and always declared; "
                    + "this stage still declares it flat and could not be rewritten, so it may fail to link. "
                    + "Kept unchanged.");
            return;
        }
        workspace.writeText(file, migrated);
    }

    /**
     * 96.0 的平均吸收率改用夹紧后的 depth 计算贡献。旧块仍能编译，只是权重略有偏差，
     * 所以只在能逐字识别时改写；作者自定义的算法保持不动。
     */
    private static void reorderOitSampleAbsorbance(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, OIT_SAMPLE);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        String newline = newline(text);
        Pattern pattern = Pattern.compile(
                "(?m)^([ \\t]*)float currentAverageAbsorbanceContribution = currentAbsorbance \\* \\(1 - originalDepth\\);\\r?\\n"
                + "\\1averageAbsorbance -= currentAverageAbsorbanceContribution;\\r?\\n"
                + "\\r?\\n"
                + "\\1float depthMeasuredInBins = originalDepth \\* \\(OIT_NUMBER_OF_DEPTH_BINS - 1\\);\\r?\\n"
                + "\\r?\\n"
                + "\\1float depth = depthMeasuredInBins / OIT_NUMBER_OF_DEPTH_BINS;\\r?\\n");
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder(text.length());
        int last = 0;
        boolean changed = false;
        while (matcher.find()) {
            String indent = matcher.group(1);
            result.append(text, last, matcher.start());
            result.append(indent).append("float depthMeasuredInBins = originalDepth * (OIT_NUMBER_OF_DEPTH_BINS - 1);").append(newline);
            result.append(newline);
            result.append(indent).append("float depth = depthMeasuredInBins / OIT_NUMBER_OF_DEPTH_BINS;").append(newline);
            result.append(newline);
            result.append(indent).append("float currentAverageAbsorbanceContribution = currentAbsorbance * (1 - depth);").append(newline);
            result.append(indent).append("averageAbsorbance -= currentAverageAbsorbanceContribution;").append(newline);
            last = matcher.end();
            changed = true;
        }
        if (!changed) {
            return;
        }
        result.append(text, last, text.length());
        workspace.writeText(file, result.toString());
    }

    /** 先试带 #ifdef MULTIDRAW_TERRAIN 包裹的三行块，再试裸声明。 */
    private static String replaceDeclaration(String text, String declaration, String replacement, String newline) {
        String guarded = replaceGuarded(text, declaration, replacement, newline);
        if (!guarded.equals(text)) {
            return guarded;
        }
        return replaceLine(text, declaration, replacement);
    }

    private static String replaceGuarded(String text, String declaration, String replacement, String newline) {
        Pattern pattern = Pattern.compile("(?m)^([ \\t]*)#ifdef MULTIDRAW_TERRAIN[ \\t]*\\r?\\n\\1"
                + Pattern.quote(declaration) + "[ \\t]*\\r?\\n\\1#endif[ \\t]*$");
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        return text.substring(0, matcher.start()) + indentBlock(replacement, matcher.group(1), newline)
                + text.substring(matcher.end());
    }

    private static String replaceLine(String text, String declaration, String replacement) {
        Pattern pattern = Pattern.compile("(?m)^([ \\t]*)" + Pattern.quote(declaration) + "[ \\t]*$");
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        return text.substring(0, matcher.start()) + matcher.group(1) + replacement + text.substring(matcher.end());
    }

    private static String indentBlock(String block, String indent, String newline) {
        String[] lines = block.split("\\n", -1);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                result.append(newline);
            }
            result.append(indent).append(lines[i]);
        }
        return result.toString();
    }

    private static String newline(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    private static String findFolded(UpgradeWorkspace workspace, String expected) throws IOException {
        String folded = UpgradeWorkspace.fold(expected);
        for (String file : workspace.files()) {
            if (UpgradeWorkspace.fold(file).equals(folded)) {
                return file;
            }
        }
        return null;
    }
}
