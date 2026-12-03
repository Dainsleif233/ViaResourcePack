package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.JsonAccess;

/** 格式 34 → 35 的着色器边界：后处理链 schema 整份换掉、program 采样器与核心 uniform 改名、云程序契约重写。
 *  只处理 assets/minecraft/shaders/ 下的原版入口；自定义命名空间没有装载入口，既不该被改也不该被误报。 */
final class Shader35Upgrades {

    private static final int FORMAT = 35;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String CORE = SHADERS + "core/";
    private static final String PROGRAM = SHADERS + "program/";
    private static final String POST = SHADERS + "post/";
    private static final String CLOUDS = "rendertype_clouds";
    private static final String CONTEXT = "Format 35 shader";
    private static final String[] STAGE_SUFFIXES = {".json", ".vsh", ".fsh"};

    /** 24w33a 按链的作用重命名漫反射采样器；尺寸 uniform 由 sampler_name 派生，GLSL 里的 InSize 不用动。
     *  只钉死这些原版程序的文件名——作者自建程序即使用了同名采样器也没有原版后处理链去绑定它。 */
    private static final Map<String, Map<String, String>> PROGRAM_SAMPLER_RENAMES = programSamplerRenames();

    /** 只有这 5 套原版核心程序带区块位移 uniform；rendertype_clouds 是新增的第六套，单独按契约重写处理。 */
    private static final String[] CHUNK_OFFSET_PROGRAMS = {
            "rendertype_solid", "rendertype_translucent", "rendertype_cutout",
            "rendertype_cutout_mipped", "rendertype_tripwire"
    };

    private Shader35Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        deleteLegacyPostChains(workspace);
        renameProgramSamplers(workspace);
        renameChunkOffset(workspace);
        deleteRetiredCloudProgram(workspace);
    }

    private static Map<String, Map<String, String>> programSamplerRenames() {
        Map<String, Map<String, String>> programs = new LinkedHashMap<String, Map<String, String>>();
        String[] inSampler = {
                "bits", "blit", "box_blur", "color_convolve", "entity_outline",
                "entity_outline_box_blur", "entity_sobel", "invert", "spider", "spiderclip"
        };
        for (String stem : inSampler) {
            Map<String, String> renames = new LinkedHashMap<String, String>();
            renames.put("DiffuseSampler", "InSampler");
            programs.put(stem, renames);
        }
        // transparency 取的是整条排序结果，主颜色与主深度各自独立命名。
        Map<String, String> transparency = new LinkedHashMap<String, String>();
        transparency.put("DiffuseDepthSampler", "MainDepthSampler");
        transparency.put("DiffuseSampler", "MainSampler");
        programs.put("transparency", transparency);
        return programs;
    }

    /** 旧 schema 的键在新 Codec 下必然解析失败（targets 要 map 而旧包写数组、Pass.output 是必填 fieldOf），
     *  失败被 GameRenderer/LevelRenderer 的 catch 吞掉、只让该效果失效 ⇒ 属无法消费，删掉回退原版新链。 */
    private static void deleteLegacyPostChains(UpgradeWorkspace workspace) throws IOException {
        String prefix = UpgradeWorkspace.fold(POST);
        for (String file : workspace.files()) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(prefix) || !folded.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, CONTEXT);
            if (root == null || !isLegacyPostChain(root)) {
                continue;
            }
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file,
                    "vanilla replaced the post-chain schema in format 35: targets is now a map and each pass declares "
                            + "inputs/output instead of intarget/outtarget/auxtargets; the old keys no longer parse, so this "
                            + "chain can never be loaded again and was removed so the vanilla chain applies");
        }
    }

    /** 只有旧键出现才算旧 schema：省略 targets 只写 passes 的链在新 Codec 下是合法的（optionalFieldOf 缺省空 map）。 */
    private static boolean isLegacyPostChain(Map<String, Object> root) {
        if (root.get("targets") instanceof List) {
            return true;
        }
        List<Object> passes = JsonAccess.array(root, "passes");
        if (passes == null) {
            return false;
        }
        for (Object pass : passes) {
            Map<String, Object> node = JsonAccess.object(pass);
            if (node != null && (node.containsKey("intarget") || node.containsKey("outtarget")
                    || node.containsKey("auxtargets"))) {
                return true;
            }
        }
        return false;
    }

    private static void renameProgramSamplers(UpgradeWorkspace workspace) throws IOException {
        for (Map.Entry<String, Map<String, String>> program : PROGRAM_SAMPLER_RENAMES.entrySet()) {
            String message = "vanilla renamed the diffuse sampler of this post program in format 35 ("
                    + describe(program.getValue())
                            + "): the new chain binds the incoming target under the new name and the engine only looks it up "
                            + "there, so a declaration left under the old name would be unbound and the pass would sample "
                            + "nothing; renamed the declaration to keep the pass working";
            renameTokens(workspace, PROGRAM + program.getKey() + ".json", program.getValue(), message);
            renameTokens(workspace, PROGRAM + program.getKey() + ".fsh", program.getValue(), message);
        }
    }

    /** 区块位移在 24w33a 改名：ShaderInstance 只再 set MODEL_OFFSET，旧名取不到 uniform 就恒为 0，
     *  区块不会被平移到世界坐标，而是全部叠在原点——静默错误，不会报错也不会崩。 */
    private static void renameChunkOffset(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> renames = new LinkedHashMap<String, String>();
        renames.put("ChunkOffset", "ModelOffset");
        String message = "vanilla renamed the per-block offset uniform in format 35 (" + describe(renames) + ") and only "
                + "sets the new name; a declaration left under the old name stays at zero, which puts every chunk at the "
                + "world origin. Renamed the uniform so the offset keeps applying";
        for (String stem : CHUNK_OFFSET_PROGRAMS) {
            renameTokens(workspace, CORE + stem + ".json", renames, message);
            renameTokens(workspace, CORE + stem + ".vsh", renames, message);
        }
    }

    /** 云渲染在 24w33a 整份重写：顶点格式降为 POSITION_COLOR、不再绑 clouds.png、片元只剩线性雾。
     *  旧定义的 UV0/Normal 与 Sampler0 都已没有供给方，留着只会用未绑定纹理画出错位云层。 */
    private static void deleteRetiredCloudProgram(UpgradeWorkspace workspace) throws IOException {
        for (String suffix : STAGE_SUFFIXES) {
            String file = CORE + CLOUDS + suffix;
            if (!workspace.hasFile(file)) {
                continue;
            }
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file,
                    "vanilla rewrote the cloud program in format 35: the render type now supplies POSITION_COLOR only, the "
                            + "cloud texture is no longer bound and the fragment stage just fogs the vertex color, so the "
                            + "legacy stage would draw with an unbound sampler and misplaced geometry; removed it and the "
                            + "vanilla cloud program applies. Rewrite by hand against the new contract if the override is "
                            + "still wanted");
        }
    }

    private static void renameTokens(UpgradeWorkspace workspace, String file, Map<String, String> renames,
            String message) throws IOException {
        if (!workspace.hasFile(file)) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        String result = text;
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            result = token(rename.getKey()).matcher(result).replaceAll(rename.getValue());
        }
        if (result.equals(text)) {
            return;
        }
        workspace.writeText(file, result);
        workspace.warnFormat(FORMAT, file, message);
    }

    /** 整词匹配：ChunkOffset 不能命中 ChunkOffsetExtra，DiffuseSampler 也不能命中别的标识符里的一段。 */
    private static Pattern token(String name) {
        return Pattern.compile("(?<![A-Za-z0-9_])" + name + "(?![A-Za-z0-9_])");
    }

    private static String describe(Map<String, String> renames) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            if (text.length() > 0) {
                text.append(", ");
            }
            text.append(rename.getKey()).append(" -> ").append(rename.getValue());
        }
        return text.toString();
    }
}
