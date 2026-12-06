package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 99.0：全屏四边形顶点阶段改名为 screentriangle，OIT include 的深度改为显式参数。
 * 旧包引用的是已删除的 core/screenquad，覆写的 OIT include 则按 98.0 的 1 参签名调用，
 * 在 99.0 会因参数个数不匹配而编译失败。只迁移旧包已有内容的定义方式：
 * 引用改名（作者自带 screenquad.vsh 时保留）、无消费者的阶段覆写删除、1 参 OIT 接口按原语义补深度。
 */
final class Shader99Upgrades {

    private static final int FORMAT = 99;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String SCREENQUAD_ID = "minecraft:core/screenquad";
    private static final String SCREENTRIANGLE_ID = "minecraft:core/screentriangle";
    private static final String SCREENQUAD_VSH = SHADERS + "core/screenquad.vsh";
    private static final String OIT_ADD = SHADERS + "include/oit_add_transmittance.glsl";
    private static final String OIT_SAMPLE = SHADERS + "include/oit_sample.glsl";
    private static final String CONTEXT = "Format 99 shader";
    private static final String DEPTH = "deviceDepth";

    private static final Pattern TRANSMITTANCE_CALL = Pattern.compile("\\baddTransmittance\\s*\\(([^(),;]*)\\)");
    private static final Pattern TRANSMITTANCE_DEFINITION = Pattern.compile(
            "void\\s+addTransmittance\\s*\\(\\s*float\\s+(\\w+)\\s*\\)\\s*\\{");
    private static final Pattern TRANSMITTANCE_TWO_ARGUMENTS = Pattern.compile(
            "void\\s+addTransmittance\\s*\\([^)]*,[^)]*\\)\\s*\\{");
    private static final Pattern SAMPLE_DEFINITION = Pattern.compile(
            "vec4\\s+sampleColorForAccumulation\\s*\\(\\s*vec4\\s+(\\w+)\\s*\\)\\s*\\{");
    private static final Pattern SAMPLE_TWO_ARGUMENTS = Pattern.compile(
            "vec4\\s+sampleColorForAccumulation\\s*\\([^)]*,[^)]*\\)\\s*\\{");

    private Shader99Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        String screenquad = findFolded(workspace, SCREENQUAD_VSH);
        rewritePostEffectVertexShaders(workspace, screenquad == null);
        if (screenquad != null) {
            removeUnusedScreenquadOverride(workspace, screenquad);
        }
        migrateTransmittanceDefinition(workspace);
        migrateSampleDefinition(workspace);
        migrateTransmittanceCalls(workspace);
    }

    /** 引用已删除的原版阶段时换成 screentriangle；作者自带该阶段时不改引用。 */
    private static void rewritePostEffectVertexShaders(UpgradeWorkspace workspace, boolean screenquadMissing)
            throws IOException {
        for (String file : workspace.files()) {
            if (!file.matches("assets/[^/]+/post_effect/.+\\.json")) {
                continue;
            }
            Map<String, Object> effect = workspace.readObject(file, "Format 99 post effect");
            if (effect == null) {
                continue;
            }
            List<Object> passes = JsonAccess.array(effect, "passes");
            if (passes == null) {
                continue;
            }
            int changed = 0;
            for (Object value : passes) {
                Map<String, Object> pass = asObject(value);
                if (pass == null) {
                    continue;
                }
                String vertex = JsonAccess.string(pass, "vertex_shader", null);
                if (vertex != null && SCREENQUAD_ID.equals(normalize(vertex))) {
                    if (screenquadMissing) {
                        pass.put("vertex_shader", SCREENTRIANGLE_ID);
                        changed++;
                    }
                }
            }
            if (changed > 0) {
                workspace.writeText(file, Json.write(effect) + "\n");
            }
        }
    }

    /** 作者覆盖的 screenquad 阶段已无后处理引用时删除，避免留下无消费者的影子文件。 */
    private static void removeUnusedScreenquadOverride(UpgradeWorkspace workspace, String file)
            throws IOException {
        for (String candidate : workspace.files()) {
            if (!candidate.matches("assets/[^/]+/post_effect/.+\\.json")) {
                continue;
            }
            String text = workspace.readText(candidate, "Format 99 post effect");
            // 读不出内容时无法证明没有引用，保守保留。
            if (text == null || text.contains("core/screenquad")) {
                return;
            }
        }
        workspace.deleteFile(file);
        workspace.warnFormat(FORMAT, file, "vanilla renamed this fullscreen vertex stage to core/screentriangle; "
                + "no post effect references it, so removed the unreachable override");
    }

    /** 98.0 的 addTransmittance(float) 改为 (float, float deviceDepth)，函数体内按旧语义使用显式深度。 */
    private static void migrateTransmittanceDefinition(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, OIT_ADD);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        if (TRANSMITTANCE_TWO_ARGUMENTS.matcher(text).find()) {
            return;
        }
        Matcher definition = TRANSMITTANCE_DEFINITION.matcher(text);
        if (!definition.find()) {
            if (text.contains("addTransmittance")) {
                workspace.warnFormat(FORMAT, file, "the addTransmittance definition is not the 98.0 one-argument "
                        + "form; 99.0 takes (float transmittance, float deviceDepth). Kept the file unchanged.");
            }
            return;
        }
        String migrated = rewriteFunction(text, definition, "void addTransmittance(float ",
                ", float " + DEPTH + ") {");
        if (migrated == null) {
            workspace.warnFormat(FORMAT, file, "the addTransmittance body could not be read; 99.0 takes "
                    + "(float transmittance, float deviceDepth). Kept the file unchanged.");
            return;
        }
        workspace.writeText(file, migrated);
    }

    /** 98.0 的 sampleColorForAccumulation(vec4) 改为 (vec4, float deviceDepth)，并保留 1 参重载。 */
    private static void migrateSampleDefinition(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, OIT_SAMPLE);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        if (SAMPLE_TWO_ARGUMENTS.matcher(text).find()) {
            return;
        }
        Matcher definition = SAMPLE_DEFINITION.matcher(text);
        if (!definition.find()) {
            if (text.contains("sampleColorForAccumulation")) {
                workspace.warnFormat(FORMAT, file, "the sampleColorForAccumulation definition is not the 98.0 "
                        + "one-argument form; 99.0 takes (vec4 color, float deviceDepth) and keeps a one-argument "
                        + "overload. Kept the file unchanged.");
            }
            return;
        }
        int open = text.indexOf('{', definition.start());
        int close = open < 0 ? -1 : matchingBrace(text, open);
        if (open < 0 || close < 0) {
            workspace.warnFormat(FORMAT, file, "the sampleColorForAccumulation body could not be read; 99.0 takes "
                    + "(vec4 color, float deviceDepth) and keeps a one-argument overload. Kept the file unchanged.");
            return;
        }
        String parameter = definition.group(1);
        String body = text.substring(open, close + 1).replace("gl_FragCoord.z", DEPTH);
        // 重载放在原函数之后，留在同一个 #ifdef 保护块里。
        String overload = "\nvec4 sampleColorForAccumulation(vec4 " + parameter + ") {\n"
                + "    return sampleColorForAccumulation(" + parameter + ", gl_FragCoord.z);\n}";
        String migrated = text.substring(0, definition.start())
                + "vec4 sampleColorForAccumulation(vec4 " + parameter + ", float " + DEPTH + ") {"
                + body + overload + text.substring(close + 1);
        workspace.writeText(file, migrated);
    }

    /**
     * 1 参调用补上 gl_FragCoord.z：98.0 的 include 内部正是用它分箱，改写后逐字等价。
     * 文件自己定义了 1 参 addTransmittance 时，调用属于作者自己的重载，不能按原版签名改写。
     */
    private static void migrateTransmittanceCalls(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.matches("assets/[^/]+/shaders/.+\\.(vsh|fsh|glsl)")) {
                continue;
            }
            String text = workspace.readText(file, CONTEXT);
            if (text == null || text.indexOf("addTransmittance") < 0) {
                continue;
            }
            if (TRANSMITTANCE_DEFINITION.matcher(text).find()) {
                continue;
            }
            Matcher call = TRANSMITTANCE_CALL.matcher(text);
            StringBuffer out = new StringBuffer();
            int changed = 0;
            while (call.find()) {
                String argument = call.group(1);
                if (argument.trim().isEmpty() || isDeclaration(text, call.start())) {
                    call.appendReplacement(out, Matcher.quoteReplacement(call.group(0)));
                    continue;
                }
                call.appendReplacement(out, Matcher.quoteReplacement(
                        "addTransmittance(" + argument + ", gl_FragCoord.z)"));
                changed++;
            }
            if (changed == 0) {
                continue;
            }
            call.appendTail(out);
            workspace.writeText(file, out.toString());
        }
    }

    /** 用给定的新签名替换函数头，并把函数体内的 gl_FragCoord.z 改为显式深度。 */
    private static String rewriteFunction(String text, Matcher definition, String signaturePrefix,
            String signatureSuffix) {
        int open = text.indexOf('{', definition.start());
        int close = open < 0 ? -1 : matchingBrace(text, open);
        if (open < 0 || close < 0 || definition.groupCount() < 1) {
            return null;
        }
        String body = text.substring(open, close + 1).replace("gl_FragCoord.z", DEPTH);
        return text.substring(0, definition.start()) + signaturePrefix + definition.group(1)
                + signatureSuffix + body + text.substring(close + 1);
    }

    private static boolean isDeclaration(String text, int start) {
        int index = start - 1;
        while (index >= 0 && Character.isWhitespace(text.charAt(index))) {
            index--;
        }
        int end = index + 1;
        while (index >= 0 && (Character.isLetterOrDigit(text.charAt(index)) || text.charAt(index) == '_')) {
            index--;
        }
        return "void".equals(text.substring(index + 1, end));
    }

    /** 注释里的括号不参与配对。 */
    private static int matchingBrace(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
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
                i++;
            } else if (c == '{') {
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

    private static String findFolded(UpgradeWorkspace workspace, String expected) throws IOException {
        String folded = UpgradeWorkspace.fold(expected);
        for (String file : workspace.files()) {
            if (UpgradeWorkspace.fold(file).equals(folded)) {
                return file;
            }
        }
        return null;
    }

    private static String normalize(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }
}
