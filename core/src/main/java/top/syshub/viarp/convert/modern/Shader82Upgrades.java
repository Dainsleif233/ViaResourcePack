package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 82.0 的 lightmap include 改名。smooth_lighting.glsl 在 82.0 改名为 sample_lightmap.glsl，
 * 函数 minecraft_sample_lightmap 改名 sample_lightmap；引用旧 include 的覆写会编译失败，
 * 而核心程序全部属于 required pipeline，失败会中止整次资源重载。
 */
final class Shader82Upgrades {
    private static final int FORMAT = 82;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String OLD_INCLUDE = INCLUDE + "smooth_lighting.glsl";
    private static final String NEW_INCLUDE = INCLUDE + "sample_lightmap.glsl";
    private static final String OLD_INCLUDE_ID = "minecraft:smooth_lighting.glsl";
    private static final String NEW_INCLUDE_ID = "minecraft:sample_lightmap.glsl";
    private static final String OLD_FUNCTION = "minecraft_sample_lightmap";
    private static final String NEW_FUNCTION = "sample_lightmap";
    private static final String CRUMBLING_VSH = SHADERS + "core/rendertype_crumbling.vsh";
    private static final String CRUMBLING_FSH = SHADERS + "core/rendertype_crumbling.fsh";
    private static final String TEX_COORD_2 = "texCoord2";
    private static final String TEX_COORD_2_IN = "in vec2 texCoord2;";
    private static final String TEX_COORD_2_OUT = "out vec2 texCoord2;";
    private static final String CONTEXT = "Format 82 shader";
    private static final Pattern OLD_FUNCTION_TOKEN =
            Pattern.compile("(?<![A-Za-z0-9_])" + OLD_FUNCTION + "(?![A-Za-z0-9_])");

    private Shader82Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        rewriteReferences(workspace);
        migratePackInclude(workspace);
        stripUnmatchedTexCoord2(workspace);
    }

    /**
     * include 与函数都是原版命名空间的资源，引用它们的文件可能在任意命名空间，所以全部扫描；
     * 只改精确的 minecraft: 引用，作者自有的 include 与同名函数不动。
     */
    private static void rewriteReferences(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith("assets/") || !folded.contains("/shaders/")) {
                continue;
            }
            if (!folded.endsWith(".vsh") && !folded.endsWith(".fsh") && !folded.endsWith(".glsl")) {
                continue;
            }
            String text = workspace.readText(file, CONTEXT);
            if (text == null) {
                continue;
            }
            String migrated = OLD_FUNCTION_TOKEN.matcher(text.replace(OLD_INCLUDE_ID, NEW_INCLUDE_ID))
                    .replaceAll(NEW_FUNCTION);
            if (!migrated.equals(text)) {
                workspace.writeText(file, migrated);
            }
        }
    }

    /** 包自带的旧 include 在 82.0 已无消费者：目标不存在则改名，已存在则删旧避免遮蔽作者适配。 */
    private static void migratePackInclude(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        String oldFile = findFolded(files, OLD_INCLUDE);
        if (oldFile == null) {
            return;
        }
        if (findFolded(files, NEW_INCLUDE) != null) {
            workspace.deleteFile(oldFile);
            workspace.warnFormat(FORMAT, oldFile, "the pack already ships sample_lightmap.glsl; removed the old "
                    + "include so it cannot shadow the author adaptation");
            return;
        }
        Map<String, String> move = new LinkedHashMap<String, String>();
        move.put(oldFile, NEW_INCLUDE);
        workspace.moveFiles(move);
    }

    /**
     * 82.0 的 crumbling 顶点阶段不再输出 texCoord2。只覆写片元且声明了它时，无配对输出会让链接失败；
     * 正文确实使用它则无法安全改写，只告警。
     */
    private static void stripUnmatchedTexCoord2(UpgradeWorkspace workspace) throws IOException {
        String fsh = findFolded(workspace.files(), CRUMBLING_FSH);
        if (fsh == null) {
            return;
        }
        String text = workspace.readText(fsh, CONTEXT);
        if (text == null || !text.contains(TEX_COORD_2_IN)) {
            return;
        }
        String vsh = findFolded(workspace.files(), CRUMBLING_VSH);
        if (vsh != null) {
            String vertex = workspace.readText(vsh, CONTEXT);
            if (vertex != null && vertex.contains(TEX_COORD_2_OUT)) {
                return;
            }
        }
        int declaration = text.indexOf(TEX_COORD_2_IN);
        int other = text.indexOf(TEX_COORD_2, declaration + TEX_COORD_2_IN.length());
        if (other >= 0) {
            workspace.deleteFile(fsh);
            workspace.warnFormat(FORMAT, fsh, "the 82.0 crumbling vertex stage no longer outputs texCoord2 but "
                    + "this fragment uses it, so it could never link; removed it and the vanilla shader applies");
            return;
        }
        int end = declaration + TEX_COORD_2_IN.length();
        if (end < text.length() && text.charAt(end) == '\n') {
            end++;
        }
        workspace.writeText(fsh, text.substring(0, declaration) + text.substring(end));
    }

    private static String findFolded(List<String> files, String expected) {
        String folded = UpgradeWorkspace.fold(expected);
        for (String file : files) {
            if (UpgradeWorkspace.fold(file).equals(folded)) {
                return file;
            }
        }
        return null;
    }
}