package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 98.0 的 OIT 契约：Java 注入的宏由 OIT_WAVELET_RANK/OIT_COEFF_COUNT/OIT_COEFF_ATTACHMENT_COUNT
 * 改为 OIT_NUMBER_OF_DEPTH_BINS/OIT_TRANSMITTANCE_TARGET_COUNT，采样 uniform 由 Coeff0..3 改名
 * Bins0..3，系数的小波累积改为直接写深度分箱。引用旧宏的覆写无法等价改名（算法整体重写），
 * 删除后由原版接管；重复声明 OIT_NUMBER_OF_DEPTH_BINS 的覆写必须删掉该声明，
 * 因为目标版本由游戏定义这个宏，再声明会展开成非法的 const int 8。
 */
final class Shader98Upgrades {

    private static final int FORMAT = 98;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String CONTEXT = "Format 98 shader";

    /** 97.1 的 OIT 系数 ABI；98.0 已全部移除。 */
    private static final Pattern OLD_ABI = Pattern.compile(
            "\\b(?:OIT_WAVELET_RANK|OIT_COEFF_COUNT|OIT_COEFF_ATTACHMENT_COUNT)\\b|\\bCoeff[0-3]\\b");
    private static final Pattern DEPTH_BINS_DECLARATION = Pattern.compile(
            "(?m)^[ \\t]*(?:const[ \\t]+int|#[ \\t]*define)[ \\t]+OIT_NUMBER_OF_DEPTH_BINS\\b([^\\n]*)\\n?");
    /** 与目标宏取值等价（8 个深度箱，或旧常量 OIT_COEFF_COUNT 本身）。 */
    private static final Pattern EQUIVALENT_VALUE = Pattern.compile("(?:=\\s*)?(?:OIT_COEFF_COUNT|8)\\s*;?");

    private Shader98Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : shaderFiles(workspace)) {
            String text = workspace.readText(file, CONTEXT);
            if (text == null) {
                continue;
            }
            if (!DEPTH_BINS_DECLARATION.matcher(text).find()) {
                if (OLD_ABI.matcher(stripComments(text)).find()) {
                    removeOverride(workspace, file);
                }
                continue;
            }
            List<String> values = new ArrayList<String>();
            String migrated = removeDeclarations(text, values);
            String code = stripComments(migrated);
            if (OLD_ABI.matcher(code).find()) {
                removeOverride(workspace, file);
                continue;
            }
            if (code.trim().isEmpty()) {
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file, "the override only declared the 97.1 depth bin count; the "
                        + "target defines OIT_NUMBER_OF_DEPTH_BINS itself, so an empty override would hide the "
                        + "vanilla helpers. Removed it.");
                continue;
            }
            if (!equivalent(values)) {
                workspace.warnFormat(FORMAT, file, "the target defines OIT_NUMBER_OF_DEPTH_BINS as 8 (two RGBA "
                        + "targets of four bins); removed the local declaration with a different value. The bin "
                        + "count is fixed by the render target layout.");
            }
            workspace.writeText(file, migrated);
        }
    }

    private static void removeOverride(UpgradeWorkspace workspace, String file) throws IOException {
        workspace.deleteFile(file);
        workspace.warnFormat(FORMAT, file, "it uses the 97.1 OIT coefficient ABI (OIT_WAVELET_RANK, "
                + "OIT_COEFF_COUNT, OIT_COEFF_ATTACHMENT_COUNT or the Coeff0..3 samplers). The target accumulates "
                + "depth bins with OIT_NUMBER_OF_DEPTH_BINS and OIT_TRANSMITTANCE_TARGET_COUNT and samples "
                + "Bins0..3, so the algorithm changed and the override cannot be renamed mechanically. Removed it; "
                + "the vanilla shader takes over.");
    }

    private static String removeDeclarations(String text, List<String> values) {
        Matcher matcher = DEPTH_BINS_DECLARATION.matcher(text);
        StringBuffer out = new StringBuffer(text.length());
        while (matcher.find()) {
            values.add(matcher.group(1));
            matcher.appendReplacement(out, "");
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static boolean equivalent(List<String> values) {
        for (String value : values) {
            String normalized = value;
            int comment = normalized.indexOf("//");
            if (comment >= 0) {
                normalized = normalized.substring(0, comment);
            }
            normalized = normalized.replace("(", "").replace(")", "").trim();
            if (!EQUIVALENT_VALUE.matcher(normalized).matches()) {
                return false;
            }
        }
        return true;
    }

    /** 只看代码：注释里提到旧宏不代表真的用了旧契约。 */
    private static String stripComments(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                while (i < text.length() && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < text.length() && !(text.charAt(i) == '*' && text.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(text.length(), i + 2);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static List<String> shaderFiles(UpgradeWorkspace workspace) throws IOException {
        String prefix = UpgradeWorkspace.fold(SHADERS);
        List<String> files = new ArrayList<String>();
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (folded.startsWith(prefix) && (folded.endsWith(".vsh") || folded.endsWith(".fsh")
                    || folded.endsWith(".glsl"))) {
                files.add(file);
            }
        }
        return files;
    }
}
