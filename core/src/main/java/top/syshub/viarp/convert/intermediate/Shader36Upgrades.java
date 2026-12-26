package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 35 -> 36 的着色器边界：核心程序 id 命名空间化、25 套程序合并为共享程序、后处理链搬到 post_effect/。
 *  原版只从 assets/minecraft/ 装载这些入口，自定义命名空间没有消费方，既不该被改也不该被误报。 */
final class Shader36Upgrades {

    private static final int FORMAT = 36;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String POST = SHADERS + "post/";
    private static final String PROGRAM = SHADERS + "program/";
    private static final String POST_EFFECT = UpgradeWorkspace.VANILLA + "post_effect/";
    private static final String CORE_PROGRAM = "minecraft:core/";
    private static final String CONTEXT = "Format 36 shader";
    private static final String[] STAGE_ID_KEYS = {"vertex", "fragment"};
    /** 34a 的 stage 配置里只有它还写着 blend（one/zero），其余的都随 EffectInstance 一起删掉了。 */
    private static final String BOX_BLUR_STAGE = "entity_outline_box_blur";

    /** 24w34a 把 25 套按用途复制出来的核心程序合并进 entity/terrain/glint/gui 四个共享程序，差异改由 defines 表达。
     *  漏掉 defines 不会报错，只会静默按共享程序的默认行为渲染（例如透视剪影与破坏裂纹的 alpha 阈值）。 */
    private static final Map<String, MergedProgram> MERGED_PROGRAMS = mergedPrograms();

    private Shader36Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        // 先删退役定义：否则 rewriteCoreProgramIds 会先给它发一条「已改写」，紧接着又被删掉。
        deleteRetiredCoreDefinitions(workspace);
        rewriteCoreProgramIds(workspace);
        migratePostChains(workspace);
        moveProgramDirectory(workspace);
        rewriteStageProgramIds(workspace);
        deleteDeadCoreStages(workspace);
    }

    private static Map<String, MergedProgram> mergedPrograms() {
        Map<String, MergedProgram> programs = new LinkedHashMap<String, MergedProgram>();
        programs.put("rendertype_entity_solid", new MergedProgram("entity", null));
        programs.put("rendertype_armor_cutout_no_cull", new MergedProgram("entity", "0.1", "NO_OVERLAY"));
        programs.put("rendertype_entity_cutout", new MergedProgram("entity", "0.1"));
        programs.put("rendertype_entity_cutout_no_cull", new MergedProgram("entity", "0.1"));
        programs.put("rendertype_entity_cutout_no_cull_z_offset", new MergedProgram("entity", "0.1"));
        programs.put("rendertype_entity_smooth_cutout", new MergedProgram("entity", "0.1"));
        programs.put("rendertype_entity_translucent", new MergedProgram("entity", "0.1"));
        programs.put("rendertype_entity_translucent_emissive", new MergedProgram("entity", "0.1", "EMISSIVE"));
        programs.put("rendertype_entity_no_outline", new MergedProgram("entity", null, "NO_OVERLAY"));
        programs.put("rendertype_eyes", new MergedProgram("entity", null,
                "EMISSIVE", "NO_OVERLAY", "NO_CARDINAL_LIGHTING"));
        programs.put("rendertype_breeze_wind", new MergedProgram("entity", "0.1",
                "APPLY_TEXTURE_MATRIX", "NO_CARDINAL_LIGHTING", "NO_OVERLAY"));
        programs.put("rendertype_energy_swirl", new MergedProgram("entity", "0.1",
                "APPLY_TEXTURE_MATRIX", "NO_CARDINAL_LIGHTING", "NO_OVERLAY", "EMISSIVE"));
        programs.put("rendertype_solid", new MergedProgram("terrain", null));
        programs.put("rendertype_translucent", new MergedProgram("terrain", null));
        programs.put("rendertype_cutout", new MergedProgram("terrain", "0.1"));
        // 树叶与草方块走 0.5，其余裁剪程序是 0.1。
        programs.put("rendertype_cutout_mipped", new MergedProgram("terrain", "0.5"));
        programs.put("rendertype_tripwire", new MergedProgram("terrain", "0.1"));
        programs.put("rendertype_glint", new MergedProgram("glint", null));
        programs.put("rendertype_glint_translucent", new MergedProgram("glint", null));
        programs.put("rendertype_entity_glint", new MergedProgram("glint", null));
        programs.put("rendertype_armor_entity_glint", new MergedProgram("glint", null));
        programs.put("rendertype_gui", new MergedProgram("gui", null));
        programs.put("rendertype_gui_overlay", new MergedProgram("gui", null));
        programs.put("rendertype_gui_text_highlight", new MergedProgram("gui", null));
        programs.put("rendertype_gui_ghost_recipe_overlay", new MergedProgram("gui", null));
        return programs;
    }

    /** 裸名在 24w34a 不再被补 core/ 前缀：它会被解析成 minecraft:<name> 并去找 shaders/<name>.vsh，
     *  必编程序编译失败会让 ShaderManager.apply 抛 "Failed to load required shader programs"，客户端直接崩。 */
    private static void rewriteCoreProgramIds(UpgradeWorkspace workspace) throws IOException {
        String prefix = UpgradeWorkspace.fold(CORE);
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(prefix) || !folded.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, CONTEXT);
            if (root == null) {
                continue;
            }
            List<String> merged = new ArrayList<String>();
            boolean changed = false;
            for (String key : STAGE_ID_KEYS) {
                Object raw = root.get(key);
                if (!(raw instanceof String)) {
                    continue;
                }
                if (!rewritable((String) raw)) {
                    continue;
                }
                String stage = namedPath((String) raw);
                MergedProgram program = MERGED_PROGRAMS.get(stage);
                String target = CORE_PROGRAM + (program == null ? stage : program.program);
                if (!target.equals(raw)) {
                    root.put(key, target);
                    changed = true;
                }
                if (program != null && !merged.contains(stage)) {
                    merged.add(stage);
                }
            }
            changed |= mergeDefines(root, merged);
            if (!changed) {
                continue;
            }
            workspace.writeText(file, Json.write(root) + "\n");
            if (merged.isEmpty()) {
                workspace.warnFormat(FORMAT, file,
                        "format 36 requires namespaced shader ids and no longer prefixes a bare name with shaders/core/: "
                                + "a bare name is read as minecraft:<name> and looks for shaders/<name>.vsh, so the program "
                                + "would fail to compile and the required core programs are compiled at startup; rewrote the ids "
                                + "and kept every other field");
            } else {
                workspace.warnFormat(FORMAT, file,
                        "format 36 merged " + describe(merged) + " into a shared core program and expresses the old "
                                + "differences through defines; rewrote the ids and added the ALPHA_CUTOUT value and flags that "
                                + "reproduce the previous behaviour, because the shared program renders differently otherwise");
            }
        }
    }

    /** 旧链的 pass 只写 name，程序按裸名去 shaders/program/ 找；36 改成必填的命名空间化 program。
     *  链本身也从 shaders/post/ 搬到 post_effect/，否则旧路径会被当成程序配置解析失败并占住 minecraft:post/<name>。 */
    private static void migratePostChains(UpgradeWorkspace workspace) throws IOException {
        Set<String> folded = workspace.foldedFiles();
        String legacyPrefix = UpgradeWorkspace.fold(POST);
        String newPrefix = UpgradeWorkspace.fold(POST_EFFECT);
        for (String file : workspace.files()) {
            String foldedFile = UpgradeWorkspace.fold(file);
            if (!foldedFile.endsWith(".json")) {
                continue;
            }
            boolean legacy = foldedFile.startsWith(legacyPrefix);
            if (!legacy && !foldedFile.startsWith(newPrefix)) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, CONTEXT);
            if (root == null) {
                continue;
            }
            if (JsonAccess.array(root, "passes") == null) {
                if (legacy && root.containsKey("targets")) {
                    // 没有 passes 的链在 35 就不渲染任何东西；留在 shaders/post/ 会被 36 当成 stage 配置解析失败。
                    workspace.deleteFile(file);
                    workspace.warnFormat(FORMAT, file,
                            "the chain has no passes, so it never rendered anything; format 36 would parse it as a stage "
                                    + "config and fail, so it was removed");
                }
                continue;
            }
            List<String> foreign = new ArrayList<String>();
            boolean rewritten = rewritePassPrograms(root, foreign);
            if (!legacy) {
                if (rewritten) {
                    workspace.writeText(file, Json.write(root) + "\n");
                    workspace.warnFormat(FORMAT, file, chainMessage(foreign));
                }
                continue;
            }
            String target = POST_EFFECT + nameOf(file) + ".json";
            if (folded.contains(UpgradeWorkspace.fold(target))) {
                // 旧路径在 36 会被当成程序配置解析，失败后仍占住 minecraft:post/<name>，原版 stage 配置就被挤掉了。
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file,
                        "the pack also ships " + target + "; a chain left at shaders/post/ is parsed as a program config in "
                                + "format 36, fails, and takes the minecraft:post id that the vanilla stage config needs, so the "
                                + "legacy file was removed and the post_effect/ chain applies");
                continue;
            }
            workspace.moveFiles(Collections.singletonMap(file, target));
            workspace.writeText(target, Json.write(root) + "\n");
            folded.remove(UpgradeWorkspace.fold(file));
            folded.add(UpgradeWorkspace.fold(target));
            workspace.warnFormat(FORMAT, target,
                    "format 36 reads post chains only from post_effect/ and every pass names a namespaced program; moved the "
                            + "chain out of shaders/post/ (where a chain would be parsed as a program config and shadow the "
                            + "vanilla one) and " + chainMessage(foreign));
        }
    }

    /** 原版把 stage 配置与它们的 GLSL 从 shaders/program/ 整体搬到 shaders/post/；作者自建程序必须跟着搬，
     *  否则改写后的 minecraft:post/<name> 找不到定义，整条链在创建 pass 时就失败。 */
    private static void moveProgramDirectory(UpgradeWorkspace workspace) throws IOException {
        Set<String> folded = workspace.foldedFiles();
        String prefix = UpgradeWorkspace.fold(PROGRAM);
        Map<String, String> changes = new LinkedHashMap<String, String>();
        Set<String> targets = new LinkedHashSet<String>();
        List<String> blocked = new ArrayList<String>();
        for (String file : workspace.files()) {
            if (!UpgradeWorkspace.fold(file).startsWith(prefix)) {
                continue;
            }
            String target = POST + file.substring(PROGRAM.length());
            if (folded.contains(UpgradeWorkspace.fold(target)) || !targets.add(UpgradeWorkspace.fold(target))) {
                blocked.add(file);
                continue;
            }
            changes.put(file, target);
        }
        for (String file : blocked) {
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file,
                    "format 36 has no shaders/program/ directory and the post counterpart is already taken by the pack, so "
                            + "this file can never be loaded again; removed it. Move the override to shaders/post/ by hand if it "
                            + "still matters");
        }
        if (changes.isEmpty()) {
            return;
        }
        workspace.moveFiles(changes);
        for (Map.Entry<String, String> change : changes.entrySet()) {
            workspace.warnFormat(FORMAT, change.getValue(),
                    "moved " + change.getKey() + " to shaders/post/: format 36 keeps post stage configs and their GLSL next "
                            + "to the post_effect chains instead of in shaders/program/, and a file left there is never read");
        }
    }

    /** 搬家之后 stage 配置仍写着裸名，36 会把它解析成 minecraft:<name> 并去找 shaders/<name>.vsh，
     *  必然 "Could not find shader"，于是链在 createPass 阶段失败、效果静默消失。 */
    private static void rewriteStageProgramIds(UpgradeWorkspace workspace) throws IOException {
        String prefix = UpgradeWorkspace.fold(POST);
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(prefix) || !folded.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, CONTEXT);
            if (root == null || JsonAccess.array(root, "passes") != null) {
                continue;
            }
            boolean changed = false;
            for (String key : STAGE_ID_KEYS) {
                Object raw = root.get(key);
                if (!(raw instanceof String)) {
                    continue;
                }
                if (!rewritable((String) raw)) {
                    continue;
                }
                String target = "minecraft:post/" + namedPath((String) raw);
                if (!target.equals(raw)) {
                    root.put(key, target);
                    changed = true;
                }
            }
            // stage 配置在 36 走 ShaderProgramConfig，只剩 vertex/fragment/samplers/uniforms/defines；
            // attributes 与 blend 已从 schema 里去掉，留着虽然被忽略，但会让文件和目标版本的定义不一致。
            changed |= root.remove("attributes") != null;
            // 原版只给 entity_outline_box_blur 留了 blend，其余 stage 配置的 blend 在 34a 都已消失。
            if (!BOX_BLUR_STAGE.equals(nameOf(file))) {
                changed |= root.remove("blend") != null;
            }
            if (!changed) {
                continue;
            }
            workspace.writeText(file, Json.write(root) + "\n");
            workspace.warnFormat(FORMAT, file,
                    "format 36 resolves post stage programs through namespaced ids under shaders/post/ and its stage config "
                            + "schema no longer has attributes or blend; a bare name is read as minecraft:<name> and looks for "
                            + "shaders/<name>.vsh, which fails the whole chain, so the ids were rewritten and the retired keys dropped");
        }
    }

    private static boolean rewritePassPrograms(Map<String, Object> root, List<String> foreign) {
        List<Object> passes = JsonAccess.array(root, "passes");
        if (passes == null) {
            return false;
        }
        boolean changed = false;
        for (Object item : passes) {
            Map<String, Object> pass = JsonAccess.object(item);
            if (pass == null) {
                continue;
            }
            Object name = pass.get("name");
            Object current = pass.get("program");
            String source = name instanceof String ? (String) name
                    : current instanceof String ? (String) current : null;
            if (source == null) {
                continue;
            }
            String program = postProgram(source, foreign);
            if (!program.equals(current)) {
                changed = true;
            }
            if (name instanceof String) {
                // name 在原位换成 program，其余键顺序保持不变。
                Map<String, Object> ordered = new LinkedHashMap<String, Object>();
                for (Map.Entry<String, Object> entry : pass.entrySet()) {
                    if ("name".equals(entry.getKey())) {
                        ordered.put("program", program);
                    } else {
                        ordered.put(entry.getKey(), entry.getValue());
                    }
                }
                pass.clear();
                pass.putAll(ordered);
            } else {
                pass.put("program", program);
            }
        }
        return changed;
    }

    /** 只把裸名归一化成 minecraft:post/<name>；已经带命名空间的 id 原样保留，其他命名空间不归本项目迁移。 */
    private static String postProgram(String id, List<String> foreign) {
        int colon = id.indexOf(':');
        if (colon >= 0) {
            if (!id.startsWith("minecraft:post/") && !foreign.contains(id)) {
                foreign.add(id);
            }
            return id;
        }
        String path = id.startsWith("post/") ? id.substring(5) : id;
        return "minecraft:post/" + path;
    }

    private static String chainMessage(List<String> foreign) {
        StringBuilder message = new StringBuilder();
        message.append("every bare pass program now names a namespaced id (minecraft:post/<name>) instead of a name "
                + "resolved inside shaders/program/, so it no longer fails on the old key");
        if (!foreign.isEmpty()) {
            message.append("; left ");
            message.append(describe(foreign));
            message.append(" untouched because it already names an id outside minecraft:post/, which format 36 "
                    + "resolves as-is through shaders/<path>");
        }
        return message.toString();
    }

    /** defines 是合并后的程序区分行为的方式；作者自己写过的值优先，只补缺的。 */
    private static boolean mergeDefines(Map<String, Object> root, List<String> merged) {
        if (merged.isEmpty()) {
            return false;
        }
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        List<String> flags = new ArrayList<String>();
        for (String stage : merged) {
            MergedProgram program = MERGED_PROGRAMS.get(stage);
            if (program == null) {
                continue;
            }
            if (program.alphaCutout != null) {
                values.put("ALPHA_CUTOUT", program.alphaCutout);
            }
            for (String flag : program.flags) {
                if (!flags.contains(flag)) {
                    flags.add(flag);
                }
            }
        }
        if (values.isEmpty() && flags.isEmpty()) {
            return false;
        }
        Map<String, Object> defines = JsonAccess.object(root, "defines");
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        if (defines != null) {
            result.putAll(defines);
        }
        boolean changed = false;
        if (!values.isEmpty()) {
            Map<String, Object> current = JsonAccess.object(defines, "values");
            Map<String, Object> declared = current == null
                    ? new LinkedHashMap<String, Object>() : new LinkedHashMap<String, Object>(current);
            for (Map.Entry<String, Object> value : values.entrySet()) {
                if (!declared.containsKey(value.getKey())) {
                    declared.put(value.getKey(), value.getValue());
                    changed = true;
                }
            }
            if (changed) {
                result.put("values", declared);
            }
        }
        if (!flags.isEmpty()) {
            List<Object> current = JsonAccess.array(defines, "flags");
            List<Object> declared = current == null ? new ArrayList<Object>() : new ArrayList<Object>(current);
            for (String flag : flags) {
                if (!declared.contains(flag)) {
                    declared.add(flag);
                    changed = true;
                }
            }
            if (changed) {
                result.put("flags", declared);
            }
        }
        if (!changed) {
            return false;
        }
        // 原版把 defines 摆在 vertex/fragment 之后、samplers 之前；照抄同样的键序，写出的文件才和原版逐键对得上。
        Map<String, Object> ordered = new LinkedHashMap<String, Object>();
        boolean placed = false;
        for (Map.Entry<String, Object> entry : root.entrySet()) {
            if ("defines".equals(entry.getKey())) {
                continue;
            }
            ordered.put(entry.getKey(), entry.getValue());
            if ("fragment".equals(entry.getKey()) || (!root.containsKey("fragment") && "vertex".equals(entry.getKey()))) {
                ordered.put("defines", result);
                placed = true;
            }
        }
        if (!placed) {
            ordered.put("defines", result);
        }
        root.clear();
        root.putAll(ordered);
        return true;
    }

    /** 34a 直接删掉了两个回收站程序的定义：它们的 id 不在 CoreShaders 的预编译清单里，留着也不会被编译。 */
    private static final String[] RETIRED_CORE_DEFINITIONS = {
        "rendertype_entity_glint_direct", "rendertype_entity_translucent_cull"
    };

    /** 35 里就已经指向别的阶段的三个文件（lightmap.json 的 vertex 是 blit_screen、rendertype_end_gateway.json 的
     *  vertex/fragment 是 rendertype_end_portal）：不管包有没有覆盖对应 JSON，它们都不可能再被引用。 */
    private static final String[] KNOWN_DIVERGED_STAGES = {
        "lightmap.vsh", "rendertype_end_gateway.vsh", "rendertype_end_gateway.fsh"
    };

    private static void deleteRetiredCoreDefinitions(UpgradeWorkspace workspace) throws IOException {
        for (String stem : RETIRED_CORE_DEFINITIONS) {
            for (String suffix : new String[] {".json", ".vsh", ".fsh"}) {
                String file = CORE + stem + suffix;
                if (!workspace.hasFile(file)) {
                    continue;
                }
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file,
                        "format 36 dropped the " + stem + " core program entirely: no definition or render type references it, "
                                + "so the pack file can never be compiled again; removed it");
            }
        }
    }

    /** 34a 把 25 套程序合并进共享程序、又把 end_gateway 与 lightmap 的顶点阶段并到 blit_screen 与 end_portal，
     *  作者对这些 stem 的 GLSL 再没有任何定义引用；留着也不会被编译，按「无法消费即删」移除并点名。 */
    private static void deleteDeadCoreStages(UpgradeWorkspace workspace) throws IOException {
        Set<String> referenced = referencedStages(workspace);
        String prefix = UpgradeWorkspace.fold(CORE);
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(prefix)) {
                continue;
            }
            String name = file.substring(file.lastIndexOf('/') + 1);
            int dot = name.lastIndexOf('.');
            String suffix = dot < 0 ? "" : name.substring(dot);
            String stem = dot < 0 ? name : name.substring(0, dot);
            if (!".vsh".equals(suffix) && !".fsh".equals(suffix)) {
                continue;
            }
            if (referenced.contains(UpgradeWorkspace.fold(stem) + suffix)) {
                continue;
            }
            MergedProgram program = MERGED_PROGRAMS.get(stem);
            if (program == null && !isDivergedStage(stem + suffix)) {
                // 只有能证明已无定义会引用的阶段才删：35 的原版定义仍在 34a 生效，凭「包内没人引用」删会
                // 误删只改 .fsh 的常见包（例如 rendertype_text.fsh）。
                continue;
            }
            workspace.deleteFile(file);
            if (program != null) {
                workspace.warnFormat(FORMAT, file,
                        "format 36 merged " + stem + " into minecraft:core/" + program.program + ", which keeps the old behaviour "
                                + "through defines but uses the vanilla GLSL; this override can never be compiled again, so it was "
                                + "removed. Reapply your changes under a different program name if they still matter");
            } else {
                workspace.warnFormat(FORMAT, file,
                        "format 36 retired the program that loaded this stage; no remaining definition references it, so it is "
                                + "never compiled again and the vanilla stage applies. Removed it");
            }
        }
    }

    /** 收集所有还能读到的着色器定义里出现过的阶段引用，用于判定哪些 GLSL 已经无人引用。 */
    private static Set<String> referencedStages(UpgradeWorkspace workspace) throws IOException {
        Set<String> referenced = new LinkedHashSet<String>();
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.endsWith(".json") || folded.indexOf("/shaders/") < 0) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, CONTEXT);
            if (root == null) {
                continue;
            }
            for (String key : STAGE_ID_KEYS) {
                Object raw = root.get(key);
                if (raw instanceof String) {
                    // vertex 只加载 .vsh、fragment 只加载 .fsh；两个都加会因同名 .json 保住不该留的文件（如 lightmap.vsh）。
                    referenced.add(namedPath((String) raw) + ("vertex".equals(key) ? ".vsh" : ".fsh"));
                }
            }
        }
        return referenced;
    }

    /** 只归一化裸名（含 minecraft:<name>）；其他命名空间与作者已写全的目录路径不归本项目迁移，原样保留。 */
    private static boolean rewritable(String id) {
        int colon = id.indexOf(':');
        if (colon < 0) {
            return true;
        }
        if (!"minecraft".equals(id.substring(0, colon))) {
            return false;
        }
        return id.indexOf('/', colon) < 0;
    }

    private static boolean isDivergedStage(String stage) {
        for (String known : KNOWN_DIVERGED_STAGES) {
            if (known.equals(stage)) {
                return true;
            }
        }
        return false;
    }

    /** 去掉可选的命名空间与目录前缀，只留下程序名本身。 */
    private static String namedPath(String id) {
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;
        return path.startsWith("core/") ? path.substring(5) : path.startsWith("post/") ? path.substring(5) : path;
    }

    private static String nameOf(String file) {
        String name = file.substring(file.lastIndexOf('/') + 1);
        return name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
    }

    private static String describe(List<String> names) {
        StringBuilder text = new StringBuilder();
        for (String name : names) {
            if (text.length() > 0) {
                text.append(", ");
            }
            text.append(name);
        }
        return text.toString();
    }

    /** 一条合并记录：目标共享程序，加上复现原行为所需的 defines。 */
    private static final class MergedProgram {

        private final String program;
        private final String alphaCutout;
        private final String[] flags;

        private MergedProgram(String program, String alphaCutout, String... flags) {
            this.program = program;
            this.alphaCutout = alphaCutout;
            this.flags = flags;
        }
    }
}
