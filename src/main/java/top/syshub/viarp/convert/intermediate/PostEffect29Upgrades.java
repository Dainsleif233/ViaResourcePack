package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.JsonAccess;

/** 格式 28 → 29 后处理着色器适配：删除引用已移除原版程序而必然加载失败的激活后处理，
 *  并删除格式 29 起已无任何消费方的死着色器（退役 EFFECTS 后处理与无人引用的退役程序），
 *  一律删除并留警告，不把无消费文件继续留在包里。 */
final class PostEffect29Upgrades {

    private static final int FORMAT = 29;
    private static final String CONTEXT = "Format 29";
    private static final String POST = UpgradeWorkspace.VANILLA + "shaders/post/";
    private static final String PROGRAM = UpgradeWorkspace.VANILLA + "shaders/program/";

    /** 格式 29 仍由引擎按 id 加载的后处理链（其余 20 套随 GameRenderer.EFFECTS 移除而失去消费方）。 */
    private static final List<String> ACTIVE_POST_EFFECTS = Collections.unmodifiableList(Arrays.asList(
            "blur", "entity_outline", "spider", "creeper", "invert", "transparency"));

    /** 1.20.5 客户端 JAR 已删除、且不再被任何后处理链加载的 post/*.json。 */
    private static final Set<String> RETIRED_POST_EFFECTS = unmodifiableSet(
            "antialias", "art", "bits", "blobs", "blobs2", "bumpy", "color_convolve",
            "deconverge", "desaturate", "flip", "fxaa", "green", "notch", "ntsc",
            "outline", "pencil", "phosphor", "scan_pincushion", "sobel", "wobble");

    /** 1.20.5 客户端 JAR 已删除的 program/*.json。 */
    private static final Set<String> RETIRED_PROGRAMS = unmodifiableSet(
            "antialias", "blobs", "blobs2", "blur", "bumpy", "deconverge", "downscale",
            "flip", "fxaa", "notch", "ntsc_decode", "ntsc_encode", "outline",
            "outline_combine", "outline_soft", "outline_watercolor", "overlay",
            "phosphor", "scan_pincushion", "sobel", "wobble");

    /** 1.20.5 客户端 JAR 已删除的 program/*.vsh。 */
    private static final Set<String> RETIRED_PROGRAM_VSH = unmodifiableSet(
            "blobs", "bumpy", "downscale", "flip", "fxaa");

    /** 1.20.5 客户端 JAR 已删除的 program/*.fsh（sobel 只留 .vsh 供 bits/color_convolve/entity_outline 复用）。 */
    private static final Set<String> RETIRED_PROGRAM_FSH = unmodifiableSet(
            "antialias", "blobs", "blobs2", "blur", "bumpy", "deconverge", "downscale",
            "fxaa", "notch", "ntsc_decode", "ntsc_encode", "outline",
            "outline_combine", "outline_soft", "outline_watercolor", "overlay",
            "phosphor", "scan_pincushion", "sobel", "wobble");

    private PostEffect29Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> vanillaShaders = collectVanillaShaderFiles(workspace);
        if (vanillaShaders.isEmpty()) {
            return;
        }
        Map<String, ProgramSpec> programSpecs = readProgramSpecs(workspace, vanillaShaders);
        Set<String> activePostPrograms = new HashSet<String>();
        Set<String> handledPosts = new HashSet<String>();
        for (String id : ACTIVE_POST_EFFECTS) {
            String postPath = vanillaShaders.get(POST + id + ".json");
            if (postPath == null) {
                continue;
            }
            inspectActivePostEffect(workspace, postPath, vanillaShaders, programSpecs, activePostPrograms, handledPosts);
        }
        Set<String> livePrograms = deleteDeadPrograms(workspace, vanillaShaders, activePostPrograms);
        Set<String> liveVertex = new HashSet<String>();
        Set<String> liveFragment = new HashSet<String>();
        for (String program : livePrograms) {
            ProgramSpec spec = programSpecs.get(program);
            if (spec == null) {
                continue;
            }
            if (spec.vertex != null) {
                liveVertex.add(spec.vertex);
            }
            if (spec.fragment != null) {
                liveFragment.add(spec.fragment);
            }
        }
        deleteDeadProgramStages(workspace, vanillaShaders, liveVertex, liveFragment);
        deleteRetiredPostEffects(workspace, vanillaShaders, handledPosts);
    }

    private static Map<String, String> collectVanillaShaderFiles(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (folded.startsWith(POST) || folded.startsWith(PROGRAM)) {
                result.put(folded, file);
            }
        }
        return result;
    }

    /** 读取包内自带的 program/*.json，建立程序名到顶点/片元 stage 的映射，供存活判定使用。 */
    private static Map<String, ProgramSpec> readProgramSpecs(UpgradeWorkspace workspace,
            Map<String, String> vanillaShaders) throws IOException {
        Map<String, ProgramSpec> specs = new LinkedHashMap<String, ProgramSpec>();
        for (Map.Entry<String, String> entry : vanillaShaders.entrySet()) {
            String folded = entry.getKey();
            if (!folded.startsWith(PROGRAM) || !folded.endsWith(".json")) {
                continue;
            }
            Map<String, Object> json = workspace.readObject(entry.getValue(), CONTEXT);
            String stem = folded.substring(PROGRAM.length(), folded.length() - ".json".length());
            specs.put(stem, json == null
                    ? new ProgramSpec(null, null)
                    : new ProgramSpec(vanillaId(json.get("vertex")), vanillaId(json.get("fragment"))));
        }
        return specs;
    }

    private static void inspectActivePostEffect(UpgradeWorkspace workspace, String postPath,
            Map<String, String> vanillaShaders, Map<String, ProgramSpec> programSpecs,
            Set<String> activePostPrograms, Set<String> handledPosts) throws IOException {
        Map<String, Object> root = workspace.readObject(postPath, CONTEXT);
        handledPosts.add(postPath);
        List<Object> passes = root == null ? null : JsonAccess.array(root, "passes");
        if (passes == null) {
            return;
        }
        for (Object elem : passes) {
            Map<String, Object> pass = JsonAccess.object(elem);
            String program = pass == null ? null : vanillaId(pass.get("name"));
            if (program == null) {
                continue;
            }
            String programPath = vanillaShaders.get(PROGRAM + program + ".json");
            ProgramSpec spec = programSpecs.get(program);
            if (programPath == null) {
                if (RETIRED_PROGRAMS.contains(program)) {
                    removeBrokenPostEffect(workspace, postPath,
                            "active post-effect references vanilla program '" + program
                                    + "' removed in format 29 and fails to load; removed broken override so vanilla fallback applies");
                    return;
                }
                continue;
            }
            if (spec == null) {
                continue;
            }
            if (missingRetiredStage(vanillaShaders, PROGRAM + spec.vertex + ".vsh", spec.vertex, RETIRED_PROGRAM_VSH)) {
                removeBrokenPostEffect(workspace, postPath,
                        "active post-effect references program '" + program + "' whose vanilla vertex stage '"
                                + spec.vertex + "' was removed in format 29 and fails to load; "
                                + "removed broken override so vanilla fallback applies");
                return;
            }
            if (missingRetiredStage(vanillaShaders, PROGRAM + spec.fragment + ".fsh", spec.fragment,
                    RETIRED_PROGRAM_FSH)) {
                removeBrokenPostEffect(workspace, postPath,
                        "active post-effect references program '" + program + "' whose vanilla fragment stage '"
                                + spec.fragment + "' was removed in format 29 and fails to load; "
                                + "removed broken override so vanilla fallback applies");
                return;
            }
            activePostPrograms.add(program);
        }
    }

    private static boolean missingRetiredStage(Map<String, String> vanillaShaders, String path, String stem,
            Set<String> retiredStems) {
        return stem != null && retiredStems.contains(stem) && !vanillaShaders.containsKey(path);
    }

    private static void removeBrokenPostEffect(UpgradeWorkspace workspace, String postPath, String reason)
            throws IOException {
        workspace.deleteFile(postPath);
        workspace.warnFormat(FORMAT, postPath, reason);
    }

    /** 存活程序：仍在用的非退役程序名，或被包内激活后处理链引用的退役程序；其余退役程序删除并留痕。 */
    private static Set<String> deleteDeadPrograms(UpgradeWorkspace workspace,
            Map<String, String> vanillaShaders, Set<String> activePostPrograms) throws IOException {
        Set<String> live = new HashSet<String>();
        for (Map.Entry<String, String> entry : vanillaShaders.entrySet()) {
            String folded = entry.getKey();
            if (!folded.startsWith(PROGRAM) || !folded.endsWith(".json")) {
                continue;
            }
            String stem = folded.substring(PROGRAM.length(), folded.length() - ".json".length());
            if (!RETIRED_PROGRAMS.contains(stem) || activePostPrograms.contains(stem)) {
                live.add(stem);
                continue;
            }
            workspace.deleteFile(entry.getValue());
            workspace.warnFormat(FORMAT, entry.getValue(), retiredProgramMessage(stem));
        }
        return live;
    }

    private static void deleteDeadProgramStages(UpgradeWorkspace workspace, Map<String, String> vanillaShaders,
            Set<String> liveVertex, Set<String> liveFragment) throws IOException {
        for (Map.Entry<String, String> entry : vanillaShaders.entrySet()) {
            String folded = entry.getKey();
            if (!folded.startsWith(PROGRAM)) {
                continue;
            }
            if (folded.endsWith(".vsh")) {
                String stem = folded.substring(PROGRAM.length(), folded.length() - ".vsh".length());
                if (RETIRED_PROGRAM_VSH.contains(stem) && !liveVertex.contains(stem)) {
                    workspace.deleteFile(entry.getValue());
                    workspace.warnFormat(FORMAT, entry.getValue(), retiredStageMessage(stem) + " vertex stage");
                }
            } else if (folded.endsWith(".fsh")) {
                String stem = folded.substring(PROGRAM.length(), folded.length() - ".fsh".length());
                if (RETIRED_PROGRAM_FSH.contains(stem) && !liveFragment.contains(stem)) {
                    workspace.deleteFile(entry.getValue());
                    workspace.warnFormat(FORMAT, entry.getValue(), retiredStageMessage(stem) + " fragment stage");
                }
            }
        }
    }

    private static void deleteRetiredPostEffects(UpgradeWorkspace workspace, Map<String, String> vanillaShaders,
            Set<String> handledPosts) throws IOException {
        for (Map.Entry<String, String> entry : vanillaShaders.entrySet()) {
            String folded = entry.getKey();
            if (!folded.startsWith(POST) || !folded.endsWith(".json") || handledPosts.contains(entry.getValue())) {
                continue;
            }
            String stem = folded.substring(POST.length(), folded.length() - ".json".length());
            if (!RETIRED_POST_EFFECTS.contains(stem)) {
                continue;
            }
            workspace.deleteFile(entry.getValue());
            workspace.warnFormat(FORMAT, entry.getValue(),
                    "vanilla stopped loading GameRenderer.EFFECTS post shader '" + stem
                            + "' in format 29; removed dead file so vanilla fallback applies");
        }
    }

    private static String retiredProgramMessage(String stem) {
        if ("blur".equals(stem)) {
            return "vanilla replaced program 'blur' with 'box_blur' and 'entity_outline_box_blur' in format 29 "
                    + "(sampleStep vertex interface, linear filtering, and RadiusMultiplier), and no surviving post-effect "
                    + "references it; removed dead file so vanilla fallback applies";
        }
        return "vanilla removed program '" + stem + "' in format 29 and no surviving post-effect references it; "
                + "removed dead file so vanilla fallback applies";
    }

    private static String retiredStageMessage(String stem) {
        if ("blur".equals(stem)) {
            return "vanilla replaced program 'blur' with 'box_blur' in format 29 and no surviving program references this";
        }
        return "vanilla removed this program in format 29 and no surviving program references this";
    }

    private static String vanillaId(Object raw) {
        if (!(raw instanceof String)) {
            return null;
        }
        String id = ((String) raw).trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            return null;
        }
        int colon = id.indexOf(':');
        if (colon >= 0) {
            return "minecraft".equals(id.substring(0, colon)) ? id.substring(colon + 1) : null;
        }
        return id;
    }

    private static Set<String> unmodifiableSet(String... values) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(values)));
    }

    private static final class ProgramSpec {

        private final String vertex;
        private final String fragment;

        private ProgramSpec(String vertex, String fragment) {
            this.vertex = vertex;
            this.fragment = fragment;
        }
    }
}
