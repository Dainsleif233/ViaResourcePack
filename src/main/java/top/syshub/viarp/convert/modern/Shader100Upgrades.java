package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 100.2：文本着色器把 IS_GUI / IS_SEE_THROUGH 合并成 AFFECTED_BY_FOG_AND_LIGHT，
 * 粒子顶点阶段补 OIT_ALPHA_ONLY guard。
 * 旧包覆写若保留旧宏，GUI 与透视文本会走「世界文本」分支，声明管线没有提供的
 * UV2、Sampler2 与雾 uniform；粒子则在 OIT depth-bounds/transmittance 阶段采样
 * 未绑定的 Sampler2。只迁移旧包已有内容的定义方式，能精确等价改写时才动文件。
 */
final class Shader100Upgrades {

    private static final int FORMAT = 100;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String TEXT_VERTEX = SHADERS + "text.vsh";
    private static final String TEXT_FRAGMENT = SHADERS + "text.fsh";
    private static final String PARTICLE_VERTEX = SHADERS + "particle.vsh";
    private static final String CONTEXT = "Format 100.2 shader";

    /** 旧条件 → 100.2 的宏；整行匹配，四种写法在旧管线上真值完全一致。 */
    private static final String[][] TEXT_CONDITIONS = {
            {"#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)", "#ifdef AFFECTED_BY_FOG_AND_LIGHT"},
            {"#if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)", "#ifdef AFFECTED_BY_FOG_AND_LIGHT"},
            {"#if defined(IS_GUI) || defined(IS_SEE_THROUGH)", "#ifndef AFFECTED_BY_FOG_AND_LIGHT"},
            {"#if defined(IS_SEE_THROUGH) || defined(IS_GUI)", "#ifndef AFFECTED_BY_FOG_AND_LIGHT"}
    };

    private static final String SAMPLER = "uniform sampler2D Sampler2;";
    private static final String LIGHTMAP = "vertexColor = Color * sample_lightmap(Sampler2, UV2);";

    private Shader100Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateTextStage(workspace, TEXT_VERTEX);
        migrateTextStage(workspace, TEXT_FRAGMENT);
        migrateParticleStage(workspace);
    }

    /** 100.2 把 GUI/透视文本合并成 AFFECTED_BY_FOG_AND_LIGHT；只改能精确等价的整行条件。 */
    private static void migrateTextStage(UpgradeWorkspace workspace, String expected) throws IOException {
        String file = findFolded(workspace, expected);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        String migrated = text;
        int changed = 0;
        for (String[] condition : TEXT_CONDITIONS) {
            Matcher matcher = linePattern(condition[0]).matcher(migrated);
            StringBuffer out = new StringBuffer();
            while (matcher.find()) {
                matcher.appendReplacement(out, Matcher.quoteReplacement(
                        matcher.group(1) + condition[1] + matcher.group(2)));
                changed++;
            }
            matcher.appendTail(out);
            migrated = out.toString();
        }
        if (changed > 0) {
            workspace.writeText(file, migrated);
        }
        // 单独使用一个旧宏的条件无法精确等价：新宏把 GUI 与透视合并成同一种状态。
        if (LINE_WITH_OLD_MACRO.matcher(migrated).find()) {
            workspace.warnFormat(FORMAT, file, "100.2 merges IS_GUI and IS_SEE_THROUGH into "
                    + "AFFECTED_BY_FOG_AND_LIGHT; a condition using only one of the old macros has no exact "
                    + "equivalent because GUI and see-through are no longer distinguishable. Kept it unchanged.");
        }
    }

    /** 100.2 只在非 OIT 与 accumulate 阶段绑定 Sampler2，alpha-only 阶段需要 guard。 */
    private static void migrateParticleStage(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, PARTICLE_VERTEX);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains("OIT_ALPHA_ONLY")) {
            return;
        }
        if (occurrences(text, "Sampler2") != 2 || !text.contains(SAMPLER) || !text.contains(LIGHTMAP)) {
            workspace.warnFormat(FORMAT, file, "100.2 binds Sampler2 only outside the OIT alpha-only passes; "
                    + "the 100.1 Sampler2 declaration and lightmap sample could not be identified exactly. "
                    + "Kept it unchanged.");
            return;
        }
        String migrated = replaceLine(text, SAMPLER, new String[]{
                "#ifndef OIT_ALPHA_ONLY",
                SAMPLER,
                "#endif"});
        migrated = replaceLine(migrated, LIGHTMAP, new String[]{
                "#ifndef OIT_ALPHA_ONLY",
                LIGHTMAP,
                "#else",
                "vertexColor = Color;",
                "#endif"});
        workspace.writeText(file, migrated);
    }

    /** 用多行替换一整行：指令行顶格、代码行沿用原缩进（与原版写法一致），行尾沿用原文件。 */
    private static String replaceLine(String text, String line, String[] replacement) {
        Matcher matcher = linePattern(line).matcher(text);
        StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            String indent = matcher.group(1);
            String ending = matcher.group(2);
            StringBuilder block = new StringBuilder();
            for (int i = 0; i < replacement.length; i++) {
                if (i > 0) {
                    block.append('\n');
                }
                block.append(replacement[i].startsWith("#") ? "" : indent).append(replacement[i]).append(ending);
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(block.toString()));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static Pattern linePattern(String line) {
        return Pattern.compile("(?m)^([ \\t]*)" + Pattern.quote(line) + "([ \\t]*\\r?)$");
    }

    private static final Pattern LINE_WITH_OLD_MACRO = Pattern.compile(
            "(?m)^[ \\t]*#(?:if|ifdef|ifndef|elif)\\b.*\\bIS_(?:GUI|SEE_THROUGH)\\b");

    private static int occurrences(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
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
