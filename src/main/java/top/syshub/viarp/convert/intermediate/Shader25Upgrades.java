package top.syshub.viarp.convert.intermediate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/** 格式 24 → 25 的核心着色器迁移与安全边界：可精确移植的自动适配，无法自动化的保留并警告，会导致加载失败的删除并警告。 */
final class Shader25Upgrades {

    private static final int FORMAT = 25;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String FOG_INCLUDE = INCLUDE + "fog.glsl";
    private static final String LIGHT_INCLUDE = INCLUDE + "light.glsl";
    private static final String OLD_CLOUD = CORE + "position_tex_color_normal";
    private static final String NEW_CLOUD_ID = "rendertype_clouds";
    private static final String NEW_CLOUD = CORE + NEW_CLOUD_ID;
    private static final String OLD_CLOUD_FRAGMENT = OLD_CLOUD + ".fsh";
    private static final int MAX_PROGRAMS = 512;
    private static final long MAX_SCAN_BYTES = 32L * 1024 * 1024;
    private static final String[] CLOUD_COMPANIONS = {
            OLD_CLOUD + ".json", OLD_CLOUD + ".vsh", NEW_CLOUD + ".json", NEW_CLOUD + ".vsh", NEW_CLOUD + ".fsh",
            FOG_INCLUDE
    };

    private static final Set<String> VANILLA_INCLUDES = unmodifiableSet(
            "fog.glsl", "light.glsl", "matrix.glsl", "projection.glsl");

    private static final Set<String> RETIRED_VANILLA_STEMS = unmodifiableSet(
            "position_color_normal", "position_tex_color_normal", "position_tex_lightmap_color");

    private static final Set<String> ACTIVE_CORE_PROGRAMS = unmodifiableSet(
            "blit_screen", "particle", "position", "position_color", "position_color_lightmap",
            "position_color_tex", "position_color_tex_lightmap", "position_tex", "position_tex_color",
            "rendertype_armor_cutout_no_cull", "rendertype_armor_entity_glint", "rendertype_armor_glint",
            "rendertype_beacon_beam", "rendertype_breeze_wind", "rendertype_clouds", "rendertype_crumbling",
            "rendertype_cutout", "rendertype_cutout_mipped", "rendertype_end_gateway", "rendertype_end_portal",
            "rendertype_energy_swirl", "rendertype_entity_alpha", "rendertype_entity_cutout",
            "rendertype_entity_cutout_no_cull", "rendertype_entity_cutout_no_cull_z_offset",
            "rendertype_entity_decal", "rendertype_entity_glint", "rendertype_entity_glint_direct",
            "rendertype_entity_no_outline", "rendertype_entity_shadow",
            "rendertype_entity_smooth_cutout", "rendertype_entity_solid", "rendertype_entity_translucent",
            "rendertype_entity_translucent_cull", "rendertype_entity_translucent_emissive", "rendertype_eyes",
            "rendertype_glint", "rendertype_glint_direct", "rendertype_glint_translucent", "rendertype_gui",
            "rendertype_gui_ghost_recipe_overlay", "rendertype_gui_overlay", "rendertype_gui_text_highlight",
            "rendertype_item_entity_translucent_cull", "rendertype_leash", "rendertype_lightning",
            "rendertype_lines", "rendertype_outline", "rendertype_solid", "rendertype_text",
            "rendertype_text_background", "rendertype_text_background_see_through", "rendertype_text_intensity",
            "rendertype_text_intensity_see_through", "rendertype_text_see_through", "rendertype_translucent",
            "rendertype_translucent_moving_block", "rendertype_tripwire", "rendertype_water_mask");

    private static final Set<String> CHANGED_VSH_STEMS = unmodifiableSet(
            "particle", "position", "rendertype_armor_cutout_no_cull", "rendertype_armor_entity_glint",
            "rendertype_armor_glint", "rendertype_breeze_wind", "rendertype_crumbling", "rendertype_cutout",
            "rendertype_cutout_mipped", "rendertype_energy_swirl", "rendertype_entity_alpha",
            "rendertype_entity_cutout", "rendertype_entity_cutout_no_cull",
            "rendertype_entity_cutout_no_cull_z_offset", "rendertype_entity_decal", "rendertype_entity_glint",
            "rendertype_entity_glint_direct", "rendertype_entity_no_outline", "rendertype_entity_shadow",
            "rendertype_entity_smooth_cutout", "rendertype_entity_solid", "rendertype_entity_translucent",
            "rendertype_entity_translucent_cull", "rendertype_entity_translucent_emissive", "rendertype_eyes",
            "rendertype_glint", "rendertype_glint_direct", "rendertype_glint_translucent",
            "rendertype_item_entity_translucent_cull", "rendertype_leash", "rendertype_lightning",
            "rendertype_lines", "rendertype_solid", "rendertype_text", "rendertype_text_background",
            "rendertype_text_intensity", "rendertype_translucent", "rendertype_translucent_moving_block",
            "rendertype_tripwire");

    private static final Set<String> FSH_DROP_NORMAL_STEMS = unmodifiableSet(
            "rendertype_armor_cutout_no_cull", "rendertype_crumbling", "rendertype_cutout",
            "rendertype_cutout_mipped", "rendertype_entity_alpha", "rendertype_entity_cutout",
            "rendertype_entity_cutout_no_cull", "rendertype_entity_cutout_no_cull_z_offset",
            "rendertype_entity_decal", "rendertype_entity_no_outline", "rendertype_entity_smooth_cutout",
            "rendertype_entity_solid", "rendertype_entity_translucent", "rendertype_entity_translucent_cull",
            "rendertype_entity_translucent_emissive", "rendertype_item_entity_translucent_cull",
            "rendertype_solid", "rendertype_translucent", "rendertype_translucent_moving_block",
            "rendertype_tripwire");

    private static final Set<String> VANILLA_VSH_OUTPUTS = unmodifiableSet(
            "lightMapColor", "overlayColor", "texCoord", "texCoord0", "texCoord1",
            "texCoord2", "texProj0", "vertexColor", "vertexDistance");

    private static final Set<String> CLOUD_FSH_INPUTS = unmodifiableSet(
            "texCoord0", "vertexDistance", "vertexColor", "normal");

    private static final Set<String> CLOUD_FSH_UNIFORMS = unmodifiableSet(
            "Sampler0", "ModelViewMat", "ProjMat", "ColorModulator", "FogStart", "FogEnd", "FogColor", "FogShape");

    private static final Set<String> CLOUD_FSH_FORBIDDEN = unmodifiableSet(
            "fog_distance", "IViewRotMat", "Light0_Direction", "Light1_Direction");

    private static final Set<String> CORE_FSH_FORBIDDEN = unmodifiableSet(
            "fog_distance", "IViewRotMat", "Light0_Direction", "Light1_Direction");

    private static final Set<String> GLSL_RETURN_TYPES = unmodifiableSet(
            "void", "bool", "int", "uint", "float", "double",
            "vec2", "vec3", "vec4", "ivec2", "ivec3", "ivec4",
            "uvec2", "uvec3", "uvec4", "bvec2", "bvec3", "bvec4",
            "mat2", "mat3", "mat4");

    private static final Pattern VERSION_LINE = Pattern.compile("^[ \\t]*#[ \\t]*version[ \\t]+([0-9]+)(?:[ \\t]+.*)?$");
    private static final Pattern IMPORT_LINE = Pattern.compile("^[ \\t]*#[ \\t]*moj_import[ \\t]+(?:<([^>]+)>|\"([^\"]+)\")[ \\t]*$");
    private static final Pattern NORMAL_WORD = Pattern.compile("\\bnormal\\b");
    private static final Pattern NORMAL_DECL = Pattern.compile("in[ \\t\\r\\n]+vec4[ \\t\\r\\n]+normal[ \\t\\r\\n]*;");
    private static final Pattern FOG_DISTANCE = Pattern.compile("\\bfog_distance[ \\t\\r\\n]*\\(");
    private static final Pattern GLOBAL_IO_DECL = Pattern.compile(
            "(?:layout[ \\t\\r\\n]*\\([^)]*\\)[ \\t\\r\\n]*)?\\b(in|uniform)[ \\t\\r\\n]+[A-Za-z_][A-Za-z0-9_]*[ \\t\\r\\n]+([^;{}]+);");
    private static final Pattern IVIEW_OR_LIGHT_WORD = Pattern.compile("\\b(?:IViewRotMat|minecraft_mix_light)\\b");

    private Shader25Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Map<String, Object> metadata = workspace.readObject("pack.mcmeta", "Format 25");
        boolean hasFilter = metadata == null || metadata.containsKey("filter");

        Set<String> warnedOrRemoved = new HashSet<String>();

        // 1. 先检查会导致格式 25 重载失败的 include/fog.glsl，必要时删除让原版 2 参数 fog.glsl 接管。
        handleFogInclude(workspace, warnedOrRemoved);

        // 2. 扫描 core/*.json 建立激活着色器与程序引用关系（后续删或改时保持文件列表最新）。
        Map<String, CoreProgramJson> corePrograms = readCoreProgramJsons(workspace, warnedOrRemoved);
        validateActiveProgramJsonsAgainstRetiredStages(workspace, corePrograms, warnedOrRemoved);

        // 3. 删除会导致编译/重载失败的激活顶点着色器，并级联清理不再可用的自定义 JSON。
        Set<String> orphanedCustomFragments = new HashSet<String>();
        Set<String> deletedActiveVsh = handleActiveVertexShaders(workspace, corePrograms, orphanedCustomFragments,
                warnedOrRemoved);

        // 4. 清理会阻止编译的其他激活片元着色器，并自动修复 20 套原版核心 .fsh 未使用的 normal 声明。
        Set<String> cleanedNormalFsh = new HashSet<String>();
        handleActiveCoreFragments(workspace, corePrograms, hasFilter, deletedActiveVsh,
                orphanedCustomFragments, cleanedNormalFsh, warnedOrRemoved);

        // 5. 自动移植独立的原版旧云片元着色器到 rendertype_clouds.fsh。
        handleCloudFragment(workspace, corePrograms, hasFilter, warnedOrRemoved);

        // 6. 目标版本已没有任何原版程序引用的旧核心阶段属于死文件，删除后让原版同名资源接管。
        deleteRetiredVanillaStages(workspace, warnedOrRemoved);

        // 7. 对其余仍会被原版消费、但语义已变的着色器保留原文件并警告。
        warnRetainedShaders(workspace, corePrograms, cleanedNormalFsh, warnedOrRemoved);
    }

    private static void handleFogInclude(UpgradeWorkspace workspace, Set<String> warnedOrRemoved) throws IOException {
        if (!workspace.hasFile(FOG_INCLUDE)) {
            return;
        }
        String text = workspace.readText(FOG_INCLUDE, "Format 25");
        String masked = text == null ? null : stripCommentsPreserveLines(text);
        if (masked == null || !inspectFogDistance(masked).hasTwoArgDef) {
            workspace.deleteFile(FOG_INCLUDE);
            workspace.warnFormat(FORMAT, FOG_INCLUDE,
                    "lacks 2-argument fog_distance(vec3, int) required on format 25+ and fails shader compilation; "
                            + "removed incompatible override so vanilla fog.glsl applies");
            warnedOrRemoved.add(FOG_INCLUDE);
        }
    }

    private static Map<String, CoreProgramJson> readCoreProgramJsons(UpgradeWorkspace workspace,
            Set<String> warnedOrRemoved) throws IOException {
        Map<String, CoreProgramJson> result = new LinkedHashMap<String, CoreProgramJson>();
        int remainingFiles = MAX_PROGRAMS;
        long remainingBytes = MAX_SCAN_BYTES;
        for (String file : workspace.files()) {
            if (!file.startsWith(CORE) || !file.endsWith(".json")) {
                continue;
            }
            long size = Files.size(workspace.path(file));
            if (remainingFiles-- == 0 || size > remainingBytes) {
                workspace.warnFormat(FORMAT, file,
                        "core program scan budget exceeded; skipping further shader reference checks");
                break;
            }
            remainingBytes -= size;
            Map<String, Object> json = workspace.readObject(file, "Format 25");
            if (json == null) {
                warnedOrRemoved.add(file);
                result.put(file, new CoreProgramJson(file, null, null, false));
                continue;
            }
            String vertexId = json.get("vertex") instanceof String ? (String) json.get("vertex") : null;
            String fragmentId = json.get("fragment") instanceof String ? (String) json.get("fragment") : null;
            result.put(file, new CoreProgramJson(file,
                    resolveCoreStagePath(vertexId, ".vsh"),
                    resolveCoreStagePath(fragmentId, ".fsh"),
                    true));
        }
        return result;
    }

    private static void validateActiveProgramJsonsAgainstRetiredStages(UpgradeWorkspace workspace,
            Map<String, CoreProgramJson> corePrograms, Set<String> warnedOrRemoved) throws IOException {
        for (String id : ACTIVE_CORE_PROGRAMS) {
            String jsonPath = CORE + id + ".json";
            CoreProgramJson program = corePrograms.get(jsonPath);
            if (program == null || !program.valid) {
                continue;
            }
            if (referencesMissingRetiredStage(workspace, program.vertexPath, ".vsh")
                    || referencesMissingRetiredStage(workspace, program.fragmentPath, ".fsh")) {
                workspace.deleteFile(jsonPath);
                corePrograms.remove(jsonPath);
                workspace.warnFormat(FORMAT, jsonPath,
                        "active core program references a vanilla shader stage removed in format 25; "
                                + "removed broken override so vanilla fallback applies");
                warnedOrRemoved.add(jsonPath);
            }
        }
    }

    private static boolean referencesMissingRetiredStage(UpgradeWorkspace workspace, String stagePath, String suffix)
            throws IOException {
        if (stagePath == null || !stagePath.startsWith(CORE) || !stagePath.endsWith(suffix)) {
            return false;
        }
        String stem = stagePath.substring(CORE.length(), stagePath.length() - suffix.length());
        return RETIRED_VANILLA_STEMS.contains(stem) && !workspace.hasFile(stagePath);
    }

    private static Set<String> handleActiveVertexShaders(UpgradeWorkspace workspace,
            Map<String, CoreProgramJson> corePrograms, Set<String> orphanedCustomFragments,
            Set<String> warnedOrRemoved) throws IOException {
        Set<String> activeVshTargets = collectActiveStagePaths(corePrograms, ".vsh");
        Set<String> deleted = new HashSet<String>();
        for (String vshPath : activeVshTargets) {
            if (!vshPath.startsWith(CORE) || !workspace.hasFile(vshPath)) {
                continue;
            }
            String failure = checkCompileFailureInStageAndImports(workspace, vshPath, new HashSet<String>());
            if (failure != null) {
                workspace.deleteFile(vshPath);
                deleted.add(vshPath);
                warnedOrRemoved.add(vshPath);
                workspace.warnFormat(FORMAT, vshPath,
                        failure + "; removed incompatible vertex shader so pack can load with vanilla fallback");
            }
        }
        if (!deleted.isEmpty()) {
            cascadeDeleteBrokenProgramJsons(workspace, corePrograms, deleted, true, orphanedCustomFragments,
                    warnedOrRemoved);
        }
        return deleted;
    }

    private static void cascadeDeleteBrokenProgramJsons(UpgradeWorkspace workspace,
            Map<String, CoreProgramJson> corePrograms, Set<String> deletedStages, boolean vertex,
            Set<String> orphanedCustomFragments, Set<String> warnedOrRemoved) throws IOException {
        String suffix = vertex ? ".vsh" : ".fsh";
        for (String id : ACTIVE_CORE_PROGRAMS) {
            String jsonPath = CORE + id + ".json";
            CoreProgramJson program = corePrograms.get(jsonPath);
            if (program == null || !program.valid) {
                continue;
            }
            String stage = vertex ? program.vertexPath : program.fragmentPath;
            if (stage != null && deletedStages.contains(stage) && !isVanillaCoreStagePath(stage, suffix)) {
                if (vertex && orphanedCustomFragments != null && program.fragmentPath != null) {
                    orphanedCustomFragments.add(program.fragmentPath);
                }
                workspace.deleteFile(jsonPath);
                corePrograms.remove(jsonPath);
                warnedOrRemoved.add(jsonPath);
                workspace.warnFormat(FORMAT, jsonPath,
                        "referenced incompatible custom stage " + stage
                                + " that was removed; removed JSON override so vanilla fallback applies");
            }
        }
    }

    private static void handleActiveCoreFragments(UpgradeWorkspace workspace,
            Map<String, CoreProgramJson> corePrograms, boolean hasFilter,
            Set<String> deletedActiveVsh, Set<String> orphanedCustomFragments,
            Set<String> cleanedNormalFsh, Set<String> warnedOrRemoved)
            throws IOException {
        Set<String> activeFshTargets = collectActiveStagePaths(corePrograms, ".fsh");
        Set<String> deletedFsh = new HashSet<String>();
        Set<String> existingIncludes = collectExistingIncludes(workspace);

        // 先对所有激活且会直接编译失败的片元（如无效编码、未闭合注释或 3 参数 fog_distance 调用）做防崩溃删除。
        for (String fshPath : activeFshTargets) {
            if (!fshPath.startsWith(CORE) || !workspace.hasFile(fshPath)) {
                continue;
            }
            String failure = checkCompileFailureInStageAndImports(workspace, fshPath, new HashSet<String>());
            if (failure != null) {
                workspace.deleteFile(fshPath);
                deletedFsh.add(fshPath);
                warnedOrRemoved.add(fshPath);
                workspace.warnFormat(FORMAT, fshPath,
                        failure + "; removed incompatible fragment shader so pack can load with vanilla fallback");
            }
        }

        // 再尝试为 20 个已知核心片元剥离未使用的 in vec4 normal; 声明。
        for (String stem : FSH_DROP_NORMAL_STEMS) {
            String fshPath = CORE + stem + ".fsh";
            if (!workspace.hasFile(fshPath)) {
                continue;
            }
            String source = workspace.readText(fshPath, "Format 25");
            if (source == null) {
                continue;
            }
            String masked = stripCommentsPreserveLines(source);
            if (masked == null) {
                continue;
            }
            if (!containsWord(masked, "normal")) {
                // 不含 normal 的自定义片元在 25 上已无此阶段接口冲突，无需改动或误报。
                continue;
            }
            if (hasFilter) {
                warnedOrRemoved.add(fshPath);
                workspace.warnFormat(FORMAT, fshPath,
                        "pack metadata filter or unreadable metadata prevents verifying vanilla vertex interface; retaining original file");
                continue;
            }
            String pairedVertex = resolveActiveVertexForFragment(workspace, corePrograms, stem);
            if (stillPairedWithAuthorVertex(workspace, pairedVertex, deletedActiveVsh)) {
                // 作者自带的顶点阶段仍在包内成对生效，保留该片元与顶点阶段的原有配对，不删 normal。
                warnedOrRemoved.add(fshPath);
                workspace.warnFormat(FORMAT, fshPath,
                        "paired vertex shader " + pairedVertex + " is retained in pack; preserving fragment shader unmodified");
                continue;
            }
            NormalAdaptResult adapted = stripUnusedNormalIfSafe(source, masked, false, existingIncludes);
            if (adapted.status == AdaptStatus.CLEAN_NO_NORMAL) {
                continue;
            }
            if (adapted.status == AdaptStatus.STRIPPED) {
                workspace.writeText(fshPath, adapted.content);
                cleanedNormalFsh.add(fshPath);
                continue;
            }
            String reason = adapted.status == AdaptStatus.READS_NORMAL
                    ? "reads normal varying that vanilla vertex stage no longer outputs in format 25"
                    : adapted.reason;
            // 读取已消失的输入变量在新版无法等价呈现，留着只会形成编译失败的影子覆写。
            workspace.deleteFile(fshPath);
            deletedFsh.add(fshPath);
            warnedOrRemoved.add(fshPath);
            workspace.warnFormat(FORMAT, fshPath,
                    reason + "; removed unmigratable fragment shader so the vanilla program applies");
        }

        // 被删 VSH 连带留下的活跃片元若声明非原版 in 变量，在格式 25 下仅日志告警而不中止加载，保留原件并提示。
        for (String fshPath : activeFshTargets) {
            if (warnedOrRemoved.contains(fshPath) || !fshPath.startsWith(CORE) || !workspace.hasFile(fshPath)) {
                continue;
            }
            String stem = fshPath.substring(CORE.length(), fshPath.length() - ".fsh".length());
            boolean pairedDeleted = deletedActiveVsh.contains(CORE + stem + ".vsh")
                    || orphanedCustomFragments.contains(fshPath);
            if (!pairedDeleted) {
                for (CoreProgramJson program : corePrograms.values()) {
                    if (program.valid && fshPath.equals(program.fragmentPath) && program.vertexPath != null
                            && deletedActiveVsh.contains(program.vertexPath)) {
                        pairedDeleted = true;
                        break;
                    }
                }
            }
            if (!pairedDeleted) {
                continue;
            }
            String text = workspace.readText(fshPath, "Format 25");
            String masked = text == null ? null : stripCommentsPreserveLines(text);
            if (masked != null && hasNonVanillaStageInput(masked)) {
                workspace.deleteFile(fshPath);
                deletedFsh.add(fshPath);
                warnedOrRemoved.add(fshPath);
                workspace.warnFormat(FORMAT, fshPath,
                        "declares custom stage inputs whose paired incompatible vertex shader was removed"
                                + "; removed orphaned fragment shader so the vanilla program applies");
            }
        }

        if (!deletedFsh.isEmpty()) {
            cascadeDeleteBrokenProgramJsons(workspace, corePrograms, deletedFsh, false, null, warnedOrRemoved);
        }
    }

    private static boolean stillPairedWithAuthorVertex(UpgradeWorkspace workspace, String pairedVertex,
            Set<String> deletedActiveVsh) throws IOException {
        if (pairedVertex == null || !pairedVertex.startsWith(CORE) || !workspace.hasFile(pairedVertex)
                || deletedActiveVsh.contains(pairedVertex)) {
            return false;
        }
        // 退役的原版阶段会被删除，不能再算作该片元的配对顶点阶段。
        String stem = coreStem(pairedVertex);
        return stem != null && !RETIRED_VANILLA_STEMS.contains(stem);
    }

    private static boolean hasNonVanillaStageInput(String masked) {
        String topLevel = stripBlockBodies(masked);
        Matcher decl = GLOBAL_IO_DECL.matcher(topLevel);
        while (decl.find()) {
            if (!"in".equals(decl.group(1))) {
                continue;
            }
            for (String item : decl.group(2).split(",")) {
                String name = item.trim();
                int bracket = name.indexOf('[');
                if (bracket >= 0) {
                    name = name.substring(0, bracket).trim();
                }
                if (!name.isEmpty() && !VANILLA_VSH_OUTPUTS.contains(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void handleCloudFragment(UpgradeWorkspace workspace, Map<String, CoreProgramJson> corePrograms,
            boolean hasFilter, Set<String> warnedOrRemoved) throws IOException {
        if (!workspace.hasFile(OLD_CLOUD_FRAGMENT)) {
            return;
        }
        warnedOrRemoved.add(OLD_CLOUD_FRAGMENT);
        Set<String> folded = workspace.foldedFiles();
        for (String companion : CLOUD_COMPANIONS) {
            if (workspace.isOccupied(folded, companion)) {
                retainCloud(workspace, "companion or destination is occupied: " + companion);
                return;
            }
        }
        if (hasFilter) {
            retainCloud(workspace, "cannot assume vanilla cloud dependencies with a pack filter or unreadable metadata");
            return;
        }
        for (CoreProgramJson program : corePrograms.values()) {
            if (!program.valid) {
                retainCloud(workspace, "cannot check core program references in " + program.jsonPath);
                return;
            }
            if ((NEW_CLOUD + ".fsh").equals(program.fragmentPath)) {
                retainCloud(workspace, "another core program already refers to the destination fragment: "
                        + program.jsonPath);
                return;
            }
        }
        String source = workspace.readText(OLD_CLOUD_FRAGMENT, "Format 25");
        if (source == null) {
            return;
        }
        String masked = stripCommentsPreserveLines(source);
        if (masked == null) {
            retainCloud(workspace, "not a recognized vanilla cloud fragment template (unclosed comment or invalid byte)");
            return;
        }
        NormalAdaptResult adapted = stripUnusedNormalIfSafe(source, masked, true, Collections.<String>emptySet());
        if (adapted.status == AdaptStatus.CLEAN_NO_NORMAL) {
            workspace.writeNewText(NEW_CLOUD + ".fsh", source);
            return;
        }
        if (adapted.status == AdaptStatus.STRIPPED) {
            workspace.writeNewText(NEW_CLOUD + ".fsh", adapted.content);
            return;
        }
        retainCloud(workspace, adapted.reason != null
                ? adapted.reason
                : "not a recognized vanilla cloud fragment template (interface, directives or varying usage differ)");
    }

    /**
     * 三个退役 stem 的原版程序在格式 25 已整体消失：包内同名的 .json/.vsh/.fsh 不会再被任何程序取用，
     * 留着只是影子覆写。删掉后按原版 rendition 回退；云片元已在前面迁到 rendertype_clouds.fsh。
     */
    private static void deleteRetiredVanillaStages(UpgradeWorkspace workspace, Set<String> warnedOrRemoved)
            throws IOException {
        for (String file : new ArrayList<String>(workspace.files())) {
            if (!file.startsWith(CORE) || !workspace.hasFile(file)) {
                continue;
            }
            String stem = coreStem(file);
            if (stem == null || !RETIRED_VANILLA_STEMS.contains(stem)) {
                continue;
            }
            boolean explained = warnedOrRemoved.contains(file);
            workspace.deleteFile(file);
            if (explained) {
                continue;
            }
            workspace.warnFormat(FORMAT, file, "position_tex_color_normal".equals(stem)
                    ? "vanilla clouds moved to rendertype_clouds and removed this stage in format 25; "
                            + "removed unreachable legacy stage so the vanilla cloud program applies"
                    : "vanilla removed this unused core shader program in format 25; "
                            + "removed unreachable legacy stage so the vanilla program applies");
        }
    }

    private static String coreStem(String file) {
        for (String suffix : new String[] {".json", ".vsh", ".fsh"}) {
            if (file.endsWith(suffix)) {
                return file.substring(CORE.length(), file.length() - suffix.length());
            }
        }
        return null;
    }

    private static void warnRetainedShaders(UpgradeWorkspace workspace, Map<String, CoreProgramJson> corePrograms,
            Set<String> cleanedNormalFsh, Set<String> warnedOrRemoved) throws IOException {
        for (String file : workspace.files()) {
            if (warnedOrRemoved.contains(file) || cleanedNormalFsh.contains(file) || !file.startsWith(SHADERS)) {
                continue;
            }
            if (LIGHT_INCLUDE.equals(file)) {
                warnedOrRemoved.add(file);
                workspace.warnFormat(FORMAT, file,
                        "vanilla lighting directions stopped being pre-multiplied by view matrix and minecraft_mix_light stopped normalizing inputs; "
                                + "retaining original file");
                continue;
            }
            if (!file.startsWith(CORE) || !file.endsWith(".vsh")) {
                continue;
            }
            String stem = file.substring(CORE.length(), file.length() - ".vsh".length());
            if (isRetainedAffectedVertexShader(workspace, corePrograms, file, stem)) {
                warnedOrRemoved.add(file);
                workspace.warnFormat(FORMAT, file,
                        "vanilla removed IViewRotMat / out normal and changed world-space Position, fog_distance, and lighting contracts; "
                                + "could not safely auto-migrate vertex shader, retaining original file");
            }
        }
    }

    private static boolean isRetainedAffectedVertexShader(UpgradeWorkspace workspace,
            Map<String, CoreProgramJson> corePrograms, String file, String stem) throws IOException {
        if (CHANGED_VSH_STEMS.contains(stem)) {
            return true;
        }
        boolean isActive = false;
        for (String id : ACTIVE_CORE_PROGRAMS) {
            CoreProgramJson program = corePrograms.get(CORE + id + ".json");
            if (program != null && file.equals(program.vertexPath)) {
                isActive = true;
                break;
            }
        }
        if (!isActive) {
            return false;
        }
        String text = workspace.readText(file, "Format 25");
        if (text == null) {
            return true;
        }
        String masked = stripCommentsPreserveLines(text);
        return masked == null || IVIEW_OR_LIGHT_WORD.matcher(masked).find()
                || FOG_DISTANCE.matcher(masked).find() || containsWord(masked, "normal");
    }

    private static String checkCompileFailureInStageAndImports(UpgradeWorkspace workspace, String file,
            Set<String> visiting) throws IOException {
        if (!visiting.add(file)) {
            return null;
        }
        String text = workspace.readText(file, "Format 25");
        if (text == null) {
            return "unreadable or oversized shader source";
        }
        String masked = stripCommentsPreserveLines(text);
        if (masked == null) {
            return "invalid shader source (unclosed comment or null byte)";
        }
        List<String> localImports = new ArrayList<String>();
        boolean hasThreeArgDef = inspectFogDistance(masked).hasThreeArgDef;
        boolean hasThreeArgCall = inspectFogDistance(masked).hasThreeArgCall;

        try (BufferedReader reader = new BufferedReader(new StringReader(masked))) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher imp = IMPORT_LINE.matcher(line);
                if (imp.matches()) {
                    String resolved = resolveImportPath(file, imp.group(1), imp.group(2));
                    if (resolved != null && !FOG_INCLUDE.equals(resolved) && workspace.hasFile(resolved)) {
                        localImports.add(resolved);
                    }
                }
            }
        }

        for (String imported : localImports) {
            String impFailure = checkCompileFailureInStageAndImports(workspace, imported, visiting);
            if (impFailure != null) {
                return "imported GLSL " + imported + " fails format 25+ compilation (" + impFailure + ")";
            }
            String impText = workspace.readText(imported, "Format 25");
            String impMasked = impText == null ? null : stripCommentsPreserveLines(impText);
            if (impMasked != null && inspectFogDistance(impMasked).hasThreeArgDef) {
                hasThreeArgDef = true;
            }
        }
        if (hasThreeArgCall && !hasThreeArgDef) {
            return "calls legacy 3-argument fog_distance which fails shader compilation on format 25+";
        }
        return null;
    }

    private static String resolveImportPath(String importer, String anglePath, String quotePath) {
        if (anglePath != null) {
            String clean = anglePath.trim();
            if (clean.startsWith("minecraft:")) {
                clean = clean.substring("minecraft:".length());
            } else if (clean.indexOf(':') >= 0) {
                return null;
            }
            return normalizePath(INCLUDE + clean);
        }
        if (quotePath != null) {
            int lastSlash = importer.lastIndexOf('/');
            String dir = lastSlash >= 0 ? importer.substring(0, lastSlash + 1) : "";
            return normalizePath(dir + quotePath.trim());
        }
        return null;
    }

    private static String normalizePath(String path) {
        String[] parts = path.split("/");
        List<String> out = new ArrayList<String>(parts.length);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (out.isEmpty()) {
                    return null;
                }
                out.remove(out.size() - 1);
            } else {
                out.add(part);
            }
        }
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) {
                joined.append('/');
            }
            joined.append(out.get(i));
        }
        return joined.toString();
    }

    private static NormalAdaptResult stripUnusedNormalIfSafe(String source, String masked, boolean cloudMode,
            Set<String> presentIncludes) throws IOException {
        if (source.indexOf('\\') >= 0 || source.indexOf('\0') >= 0) {
            return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED, "contains line continuation or null character");
        }
        try (BufferedReader reader = new BufferedReader(new StringReader(masked))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.indexOf('#') < 0) {
                    continue;
                }
                Matcher version = VERSION_LINE.matcher(line);
                if (version.matches()) {
                    if (cloudMode && !"150".equals(version.group(1))) {
                        return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED,
                                "unexpected GLSL version for vanilla cloud fragment");
                    }
                    continue;
                }
                Matcher imp = IMPORT_LINE.matcher(line);
                if (imp.matches() && imp.group(1) != null) {
                    String inc = imp.group(1).trim();
                    if (cloudMode && !"fog.glsl".equals(inc)) {
                        return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED,
                                "unsupported shader import <" + inc + ">");
                    }
                    if (!VANILLA_INCLUDES.contains(inc)) {
                        return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED,
                                "non-vanilla shader import <" + inc + ">");
                    }
                    if (presentIncludes.contains(INCLUDE + inc)) {
                        return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED,
                                "pack overrides imported vanilla include " + INCLUDE + inc);
                    }
                    continue;
                }
                return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED,
                        "contains macro or unsupported preprocessor directive");
            }
        }

        Set<String> forbidden = cloudMode ? CLOUD_FSH_FORBIDDEN : CORE_FSH_FORBIDDEN;
        for (String word : forbidden) {
            if (containsWord(masked, word)) {
                return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED,
                        "references unsupported format 24 symbol: " + word);
            }
        }
        if (cloudMode && !validateCloudDeclarations(masked)) {
            return NormalAdaptResult.fail(AdaptStatus.UNSUPPORTED,
                    "declares non-vanilla cloud shader inputs or uniforms");
        }

        List<int[]> matches = new ArrayList<int[]>();
        Matcher wordMatcher = NORMAL_WORD.matcher(masked);
        while (wordMatcher.find()) {
            matches.add(new int[] { wordMatcher.start(), wordMatcher.end() });
        }
        if (matches.isEmpty()) {
            return new NormalAdaptResult(AdaptStatus.CLEAN_NO_NORMAL, null, null);
        }
        if (matches.size() > 1) {
            return NormalAdaptResult.fail(AdaptStatus.READS_NORMAL, "reads removed normal varying");
        }
        int wordStart = matches.get(0)[0];
        int wordEnd = matches.get(0)[1];
        int declStart = -1;
        int declEnd = -1;
        Matcher declMatcher = NORMAL_DECL.matcher(masked);
        while (declMatcher.find()) {
            if (declMatcher.start() <= wordStart && wordEnd <= declMatcher.end()) {
                declStart = declMatcher.start();
                declEnd = declMatcher.end();
                break;
            }
        }
        if (declStart < 0 || !NORMAL_DECL.matcher(source).region(declStart, declEnd).matches()) {
            return NormalAdaptResult.fail(AdaptStatus.READS_NORMAL,
                    "uses normal outside a standalone in vec4 normal declaration");
        }
        int lineStart = source.lastIndexOf('\n', declStart - 1) + 1;
        int lineEnd = source.indexOf('\n', declEnd);
        int removeStart = declStart;
        int removeEnd = declEnd;
        if (lineEnd >= 0 && source.substring(lineStart, declStart).trim().isEmpty()
                && source.substring(declEnd, lineEnd).trim().isEmpty()) {
            removeStart = lineStart;
            removeEnd = lineEnd + 1;
        }
        String rewritten = source.substring(0, removeStart) + source.substring(removeEnd);
        return new NormalAdaptResult(AdaptStatus.STRIPPED, rewritten, null);
    }

    private static boolean validateCloudDeclarations(String masked) {
        String topLevel = stripBlockBodies(masked);
        Matcher decl = GLOBAL_IO_DECL.matcher(topLevel);
        while (decl.find()) {
            String kind = decl.group(1);
            String vars = decl.group(2);
            Set<String> allowed = "in".equals(kind) ? CLOUD_FSH_INPUTS : CLOUD_FSH_UNIFORMS;
            for (String item : vars.split(",")) {
                String trimmed = item.trim();
                int bracket = trimmed.indexOf('[');
                if (bracket >= 0) {
                    trimmed = trimmed.substring(0, bracket).trim();
                }
                if (trimmed.isEmpty() || !allowed.contains(trimmed)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String stripBlockBodies(String masked) {
        StringBuilder out = new StringBuilder(masked.length());
        int depth = 0;
        for (int i = 0; i < masked.length(); i++) {
            char c = masked.charAt(i);
            if (c == '{') {
                depth++;
                out.append('{');
            } else if (c == '}') {
                if (depth > 0) {
                    depth--;
                }
                out.append('}');
            } else if (depth == 0) {
                out.append(c);
            } else if (c == '\r' || c == '\n') {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static FogUsage inspectFogDistance(String masked) {
        boolean hasTwoArgDef = false;
        boolean hasThreeArgDef = false;
        boolean hasThreeArgCall = false;
        Matcher matcher = FOG_DISTANCE.matcher(masked);
        while (matcher.find()) {
            int nameStart = matcher.start();
            int openParen = matcher.end() - 1;
            int closeParen = findMatchingParen(masked, openParen);
            if (closeParen < 0) {
                continue;
            }
            List<String> args = splitTopLevelArgs(masked.substring(openParen + 1, closeParen));
            if (isFunctionDeclBefore(masked, nameStart) && isDeclEndAfter(masked, closeParen)) {
                if (args.size() == 2 && startsWithType(args.get(0), "vec3") && startsWithType(args.get(1), "int")) {
                    hasTwoArgDef = true;
                } else if (args.size() == 3) {
                    hasThreeArgDef = true;
                }
            } else if (args.size() == 3) {
                hasThreeArgCall = true;
            }
        }
        return new FogUsage(hasTwoArgDef, hasThreeArgDef, hasThreeArgCall);
    }

    private static boolean isFunctionDeclBefore(String masked, int nameStart) {
        int i = nameStart - 1;
        while (i >= 0 && isSpace(masked.charAt(i))) {
            i--;
        }
        int end = i + 1;
        while (i >= 0 && isIdentPart(masked.charAt(i))) {
            i--;
        }
        String token = masked.substring(i + 1, end);
        return GLSL_RETURN_TYPES.contains(token);
    }

    private static boolean isDeclEndAfter(String masked, int closeParen) {
        int i = closeParen + 1;
        while (i < masked.length() && isSpace(masked.charAt(i))) {
            i++;
        }
        return i < masked.length() && (masked.charAt(i) == '{' || masked.charAt(i) == ';');
    }

    private static boolean startsWithType(String param, String expectedType) {
        String[] tokens = param.trim().split("[ \\t\\r\\n]+");
        if (tokens.length < 2) {
            return false;
        }
        int idx = "const".equals(tokens[0]) || "in".equals(tokens[0]) ? 1 : 0;
        return idx + 1 < tokens.length && expectedType.equals(tokens[idx]);
    }

    private static int findMatchingParen(String text, int openParen) {
        int depth = 1;
        for (int i = openParen + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                if (--depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static List<String> splitTopLevelArgs(String params) {
        if (params.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> args = new ArrayList<String>();
        int paren = 0;
        int bracket = 0;
        int start = 0;
        for (int i = 0; i < params.length(); i++) {
            char c = params.charAt(i);
            if (c == '(') {
                paren++;
            } else if (c == ')') {
                if (paren > 0) {
                    paren--;
                }
            } else if (c == '[') {
                bracket++;
            } else if (c == ']') {
                if (bracket > 0) {
                    bracket--;
                }
            } else if (c == ',' && paren == 0 && bracket == 0) {
                args.add(params.substring(start, i));
                start = i + 1;
            }
        }
        args.add(params.substring(start));
        return args;
    }

    private static String stripCommentsPreserveLines(String source) {
        if (source.indexOf('\0') >= 0) {
            return null;
        }
        StringBuilder masked = new StringBuilder(source);
        int length = source.length();
        boolean quoted = false;
        for (int i = 0; i < length; i++) {
            char c = source.charAt(i);
            if (quoted) {
                if (c == '\\' && i + 1 < length) {
                    i++;
                } else if (c == '"' || c == '\n' || c == '\r') {
                    quoted = false;
                }
                continue;
            }
            if (c == '"') {
                quoted = true;
                continue;
            }
            if (c != '/' || i + 1 >= length) {
                continue;
            }
            char next = source.charAt(i + 1);
            int end;
            if (next == '/') {
                end = i + 2;
                while (end < length && source.charAt(end) != '\r' && source.charAt(end) != '\n') {
                    end++;
                }
            } else if (next == '*') {
                int close = source.indexOf("*/", i + 2);
                if (close < 0) {
                    return null;
                }
                end = close + 2;
            } else {
                continue;
            }
            for (; i < end; i++) {
                char ch = source.charAt(i);
                if (ch != '\r' && ch != '\n') {
                    masked.setCharAt(i, ' ');
                }
            }
            i--;
        }
        return masked.toString();
    }

    private static boolean containsWord(String masked, String word) {
        return Pattern.compile("\\b" + Pattern.quote(word) + "\\b").matcher(masked).find();
    }

    private static Set<String> collectActiveStagePaths(Map<String, CoreProgramJson> corePrograms, String suffix) {
        Set<String> paths = new LinkedHashSet<String>();
        for (String id : ACTIVE_CORE_PROGRAMS) {
            CoreProgramJson program = corePrograms.get(CORE + id + ".json");
            if (program == null) {
                paths.add(CORE + id + suffix);
            } else if (program.valid) {
                String resolved = ".vsh".equals(suffix) ? program.vertexPath : program.fragmentPath;
                if (resolved != null) {
                    paths.add(resolved);
                }
            }
        }
        return paths;
    }

    private static String resolveActiveVertexForFragment(UpgradeWorkspace workspace,
            Map<String, CoreProgramJson> corePrograms, String fragmentStem) throws IOException {
        String fshPath = CORE + fragmentStem + ".fsh";
        CoreProgramJson ownJson = corePrograms.get(CORE + fragmentStem + ".json");
        if (ownJson != null && ownJson.valid && ownJson.vertexPath != null && fshPath.equals(ownJson.fragmentPath)) {
            return ownJson.vertexPath;
        }
        for (CoreProgramJson program : corePrograms.values()) {
            if (program.valid && fshPath.equals(program.fragmentPath) && program.vertexPath != null
                    && workspace.hasFile(program.vertexPath)) {
                return program.vertexPath;
            }
        }
        return ownJson == null ? CORE + fragmentStem + ".vsh" : null;
    }

    private static Set<String> collectExistingIncludes(UpgradeWorkspace workspace) throws IOException {
        Set<String> includes = new HashSet<String>();
        for (String file : workspace.files()) {
            if (file.startsWith(INCLUDE)) {
                includes.add(file);
            }
        }
        return includes;
    }

    private static boolean isVanillaCoreStagePath(String stagePath, String suffix) {
        if (!stagePath.startsWith(CORE) || !stagePath.endsWith(suffix)) {
            return false;
        }
        String stem = stagePath.substring(CORE.length(), stagePath.length() - suffix.length());
        return ACTIVE_CORE_PROGRAMS.contains(stem);
    }

    private static String resolveCoreStagePath(String id, String suffix) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : (colon == 0 ? "minecraft" : id.substring(0, colon));
        String name = colon < 0 ? id : id.substring(colon + 1);
        return "assets/" + namespace + "/shaders/core/" + name + suffix;
    }

    private static void retainCloud(UpgradeWorkspace workspace, String reason) {
        workspace.warnFormat(FORMAT, OLD_CLOUD_FRAGMENT,
                "legacy vanilla cloud fragment not migrated: " + reason + "; removed the retired stage so the "
                        + "vanilla cloud program applies");
    }

    private static Set<String> unmodifiableSet(String... values) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(values)));
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n';
    }

    private static boolean isIdentPart(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
    }

    private static final class CoreProgramJson {
        private final String jsonPath;
        private final String vertexPath;
        private final String fragmentPath;
        private final boolean valid;

        private CoreProgramJson(String jsonPath, String vertexPath, String fragmentPath, boolean valid) {
            this.jsonPath = jsonPath;
            this.vertexPath = vertexPath;
            this.fragmentPath = fragmentPath;
            this.valid = valid;
        }
    }

    private static final class FogUsage {
        private final boolean hasTwoArgDef;
        private final boolean hasThreeArgDef;
        private final boolean hasThreeArgCall;

        private FogUsage(boolean hasTwoArgDef, boolean hasThreeArgDef, boolean hasThreeArgCall) {
            this.hasTwoArgDef = hasTwoArgDef;
            this.hasThreeArgDef = hasThreeArgDef;
            this.hasThreeArgCall = hasThreeArgCall;
        }
    }

    private enum AdaptStatus {
        CLEAN_NO_NORMAL,
        STRIPPED,
        READS_NORMAL,
        UNSUPPORTED
    }

    private static final class NormalAdaptResult {
        private final AdaptStatus status;
        private final String content;
        private final String reason;

        private NormalAdaptResult(AdaptStatus status, String content, String reason) {
            this.status = status;
            this.content = content;
            this.reason = reason;
        }

        private static NormalAdaptResult fail(AdaptStatus status, String reason) {
            return new NormalAdaptResult(status, null, reason);
        }
    }
}
