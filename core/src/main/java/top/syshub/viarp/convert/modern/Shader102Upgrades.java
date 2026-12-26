package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 102.0 把 OIT 累加移到雾计算之后：旧版在两个宏都定义时先累加一次、雾后再累加一次，
 * 新版只累加一次。旧覆写仍能编译，只是混合结果会重复累加，所以只在能逐字识别旧块时
 * 改写；作者自定义的算法保持不动。
 */
final class Shader102Upgrades {

    private static final int FORMAT = 102;
    private static final String TEXT_FRAGMENT = UpgradeWorkspace.VANILLA + "shaders/core/text.fsh";
    private static final String CONTEXT = "Format 102 shader";
    private static final Pattern OLD_OIT_ORDER = Pattern.compile(
            "(?m)^([ \\t]*)#ifdef OIT_ACCUMULATE\\r?\\n"
            + "\\1color = sampleColorForAccumulation\\(color\\);\\r?\\n"
            + "\\1#endif\\r?\\n"
            + "\\r?\\n"
            + "\\1#ifdef AFFECTED_BY_FOG_AND_LIGHT\\r?\\n"
            + "\\r?\\n"
            + "(\\1color = apply_fog\\([^\\r\\n]*\\);\\r?\\n)"
            + "\\r?\\n"
            + "\\1#ifdef OIT_ACCUMULATE\\r?\\n"
            + "\\1color = sampleColorForAccumulation\\(color\\);\\r?\\n"
            + "\\1#endif\\r?\\n"
            + "\\r?\\n"
            + "\\1#endif");

    private Shader102Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, TEXT_FRAGMENT);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        String newline = newline(text);
        Matcher matcher = OLD_OIT_ORDER.matcher(text);
        StringBuilder result = new StringBuilder(text.length());
        int last = 0;
        int matches = 0;
        while (matcher.find()) {
            String indent = matcher.group(1);
            result.append(text, last, matcher.start());
            result.append(indent).append("#ifdef AFFECTED_BY_FOG_AND_LIGHT").append(newline);
            result.append(matcher.group(2));
            result.append(indent).append("#endif").append(newline);
            result.append(newline);
            result.append(indent).append("#ifdef OIT_ACCUMULATE").append(newline);
            result.append(indent).append("color = sampleColorForAccumulation(color);").append(newline);
            result.append(indent).append("#endif");
            last = matcher.end();
            matches++;
        }
        if (matches == 0) {
            return;
        }
        result.append(text, last, text.length());
        String migrated = result.toString();
        if (count(migrated, "sampleColorForAccumulation") != count(text, "sampleColorForAccumulation") - matches) {
            workspace.warnFormat(FORMAT, file, "the OIT accumulation now runs once after fog; the old double "
                    + "accumulation could not be rewritten cleanly. Kept unchanged.");
            return;
        }
        workspace.writeText(file, migrated);
    }

    private static int count(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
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
