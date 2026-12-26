package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 80.0 的着色器程序重组。79.0 的三套 core 程序在 80.0 消失：物品渲染拆出 core/item，
 * 实体 alpha/decal 由 core/entity 的 DISSOLVE 宏接管。旧阶段文件因此要么删、要么挪，
 * 覆写的 entity.fsh 需要补上 DISSOLVE 分支；block.vsh 的 import 调整不影响旧覆写。
 */
final class Shader80Upgrades {
    private static final int FORMAT = 80;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String CONTEXT = "Format 80 shader";
    private static final List<String> RETIRED_STEMS = Arrays.asList(
            "rendertype_entity_alpha", "rendertype_entity_decal");
    private static final String OLD_ITEM_STEM = "rendertype_item_entity_translucent_cull";
    private static final String ITEM_VSH = CORE + "item.vsh";
    private static final String ITEM_FSH = CORE + "item.fsh";
    private static final String ENTITY_FSH = CORE + "entity.fsh";
    private static final String TEX_COORD_1 = "texCoord1";
    private static final String TEX_COORD_1_DECL = "in vec2 texCoord1;";
    private static final String SAMPLER_0 = "uniform sampler2D Sampler0;";
    private static final String DISSOLVE_UNIFORM = "#ifdef DISSOLVE\n"
            + "uniform sampler2D DissolveMaskSampler;\n"
            + "#endif";
    private static final String OLD_FACE_LIGHTING = "#ifdef PER_FACE_LIGHTING\n"
            + "    color *= (gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack) * ColorModulator;\n"
            + "#else\n"
            + "    color *= vertexColor * ColorModulator;\n"
            + "#endif";
    private static final String NEW_FACE_LIGHTING = "#ifdef PER_FACE_LIGHTING\n"
            + "    vec4 faceVertexColor = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;\n"
            + "#else\n"
            + "    vec4 faceVertexColor = vertexColor;\n"
            + "#endif\n"
            + "\n"
            + "#ifdef DISSOLVE\n"
            + "    if (faceVertexColor.a < texture(DissolveMaskSampler, texCoord0).a) {\n"
            + "        discard;\n"
            + "    }\n"
            + "    // The dissolve effect entirely replaces translucency\n"
            + "    faceVertexColor.a = 1.0;\n"
            + "#endif\n"
            + "\n"
            + "    color *= faceVertexColor * ColorModulator;";

    private Shader80Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        deleteRetiredStages(workspace);
        moveItemProgram(workspace);
        injectDissolve(workspace);
    }

    /** 两套程序在 80.0 已无管线入口：留着永远不会被加载，删掉并说明后继契约。 */
    private static void deleteRetiredStages(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        for (String stem : RETIRED_STEMS) {
            for (String suffix : new String[] {".vsh", ".fsh"}) {
                String file = CORE + stem + suffix;
                if (files.contains(file)) {
                    workspace.deleteFile(file);
                    workspace.warnFormat(FORMAT, file, "the program was removed in 80.0; core/entity with the "
                            + "DISSOLVE macro replaces it, so the unreachable stage was removed and the vanilla "
                            + "shader applies");
                }
            }
        }
    }

    /**
     * 物品阶段在 80.0 改由 core/item 承载。契约基本兼容，但 core/item.vsh 不再输出 texCoord1，
     * 只覆写片元阶段时必须先删掉这条未匹配的输入声明，否则链接失败。
     */
    private static void moveItemProgram(UpgradeWorkspace workspace) throws IOException {
        String oldVsh = CORE + OLD_ITEM_STEM + ".vsh";
        String oldFsh = CORE + OLD_ITEM_STEM + ".fsh";
        if (workspace.hasFile(oldVsh)) {
            if (workspace.hasFile(ITEM_VSH)) {
                workspace.deleteFile(oldVsh);
                workspace.warnFormat(FORMAT, oldVsh, "the pack already ships core/item.vsh; removed the retired "
                        + "stage so it cannot shadow the author adaptation");
            } else {
                Map<String, String> move = new LinkedHashMap<String, String>();
                move.put(oldVsh, ITEM_VSH);
                workspace.moveFiles(move);
            }
        }
        if (!workspace.hasFile(oldFsh)) {
            return;
        }
        if (workspace.hasFile(ITEM_FSH)) {
            workspace.deleteFile(oldFsh);
            workspace.warnFormat(FORMAT, oldFsh, "the pack already ships core/item.fsh; removed the retired "
                    + "stage so it cannot shadow the author adaptation");
            return;
        }
        String text = workspace.readText(oldFsh, CONTEXT);
        if (text == null) {
            return;
        }
        String migrated = stripUnmatchedTexCoord1(text);
        if (migrated == null) {
            workspace.deleteFile(oldFsh);
            workspace.warnFormat(FORMAT, oldFsh, "core/item.vsh no longer outputs texCoord1 and this stage uses "
                    + "it, so it cannot link; removed the retired stage and the vanilla item shader applies");
            return;
        }
        workspace.writeNewText(ITEM_FSH, migrated);
        workspace.deleteFile(oldFsh);
    }

    /**
     * 只删掉唯一一条未使用的输入声明；返回 null 表示 texCoord1 在别处被使用，无法安全迁移。
     */
    private static String stripUnmatchedTexCoord1(String text) {
        int first = text.indexOf(TEX_COORD_1);
        if (first < 0) {
            return text;
        }
        if (text.indexOf(TEX_COORD_1, first + 1) >= 0 || !text.contains(TEX_COORD_1_DECL)) {
            return null;
        }
        int start = text.indexOf(TEX_COORD_1_DECL);
        int end = start + TEX_COORD_1_DECL.length();
        if (end < text.length() && text.charAt(end) == '\n') {
            end++;
        }
        return text.substring(0, start) + text.substring(end);
    }

    /**
     * 80.0 的 entity.fsh 在 PER_FACE_LIGHTING 之后新增 DISSOLVE 分支。只替换 79.0 的完整原版片段：
     * 作者改写过光照算式时无法推断意图，只告警；已含 DISSOLVE 的视为已适配。
     */
    private static void injectDissolve(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(ENTITY_FSH)) {
            return;
        }
        String source = workspace.readText(ENTITY_FSH, CONTEXT);
        if (source == null || source.contains("#ifdef DISSOLVE")) {
            return;
        }
        if (count(source, SAMPLER_0) != 1 || count(source, OLD_FACE_LIGHTING) != 1) {
            workspace.warnFormat(FORMAT, ENTITY_FSH, "core/entity.fsh no longer matches the 79.0 vanilla fragment; "
                    + "review it against the DISSOLVE contract so the dissolve effect is not lost");
            return;
        }
        String migrated = source.replace(SAMPLER_0, SAMPLER_0 + "\n\n" + DISSOLVE_UNIFORM);
        migrated = migrated.replace(OLD_FACE_LIGHTING, NEW_FACE_LIGHTING);
        workspace.writeText(ENTITY_FSH, migrated);
    }

    private static int count(String text, String needle) {
        int total = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            total++;
            index = text.indexOf(needle, index + needle.length());
        }
        return total;
    }
}