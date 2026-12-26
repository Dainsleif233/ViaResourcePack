package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 37 → 38 的着色器边界：7 个原版 core 程序定义补齐雾 uniform。
 *  24w37a 的 JSON 是整份覆盖的：旧包覆写时缺声明，ShaderInstance 就不会上传该 uniform，GLSL 保持 0，
 *  雾色 alpha 为 0 等于完全无雾、雾距恒按球面，不报错也不崩溃，所以只能在定义侧补齐。
 *  只处理 assets/minecraft/shaders/core/ 下这 7 个精确文件名；自定义命名空间不读不改不报。 */
final class Shader38Upgrades {

    private static final int FORMAT = 38;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String FOG_COLOR = "FogColor";
    private static final String FOG_SHAPE = "FogShape";

    /** 每个程序在 24w37a 追加的 uniform。36a 全部缺 FogColor；FogShape 只有这两个程序缺。 */
    private static final Map<String, List<String>> REQUIRED_UNIFORMS = requiredUniforms();

    private Shader38Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Map<String, List<String>> byFoldedPath = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, List<String>> program : REQUIRED_UNIFORMS.entrySet()) {
            byFoldedPath.put(UpgradeWorkspace.fold(CORE + program.getKey() + ".json"), program.getValue());
        }
        for (String file : workspace.files()) {
            List<String> required = byFoldedPath.get(UpgradeWorkspace.fold(file));
            if (required != null) {
                migrate(workspace, file, required);
            }
        }
    }

    private static Map<String, List<String>> requiredUniforms() {
        Map<String, List<String>> programs = new LinkedHashMap<String, List<String>>();
        programs.put("rendertype_armor_entity_glint", Collections.singletonList(FOG_COLOR));
        programs.put("rendertype_beacon_beam", Collections.singletonList(FOG_SHAPE));
        programs.put("rendertype_breeze_wind", Collections.singletonList(FOG_COLOR));
        programs.put("rendertype_energy_swirl", Collections.singletonList(FOG_COLOR));
        programs.put("rendertype_entity_translucent_emissive", Arrays.asList(FOG_COLOR, FOG_SHAPE));
        programs.put("rendertype_eyes", Collections.singletonList(FOG_COLOR));
        programs.put("rendertype_lightning", Collections.singletonList(FOG_COLOR));
        return programs;
    }

    private static void migrate(UpgradeWorkspace workspace, String file, List<String> required) throws IOException {
        Map<String, Object> root = workspace.readObject(file, "Format 38");
        if (root == null) {
            return;
        }
        if (!root.containsKey("uniforms")) {
            workspace.warnFormat(FORMAT, file, "the program has no uniforms array, so the fog declarations could not be checked; "
                    + "vanilla added FogColor/FogShape in format 38 and a missing declaration silently disables fog. Retaining the file");
            return;
        }
        List<Object> uniforms = JsonAccess.array(root, "uniforms");
        if (uniforms == null) {
            workspace.warnFormat(FORMAT, file, "uniforms is not an array, so the fog declarations could not be checked; "
                    + "vanilla added FogColor/FogShape in format 38 and a missing declaration silently disables fog. Retaining the file");
            return;
        }
        List<String> appended = new ArrayList<String>();
        for (String name : required) {
            if (hasUniform(uniforms, name)) {
                continue;
            }
            uniforms.add(defaultUniform(name));
            appended.add(name);
        }
        if (appended.isEmpty()) {
            return;
        }
        workspace.writeText(file, Json.write(root));
        workspace.warnFormat(FORMAT, file, "vanilla added " + String.join(" and ", appended) + " to this core program in format 38; "
                + "a missing declaration leaves the uniform at 0, which silently disables fog (FogColor alpha 0) or forces spherical "
                + "fog distance. Appended the default declarations and kept every existing uniform");
    }

    private static boolean hasUniform(List<Object> uniforms, String name) {
        for (Object element : uniforms) {
            Map<String, Object> uniform = JsonAccess.object(element);
            if (uniform != null && name.equals(JsonAccess.string(uniform, "name", null))) {
                return true;
            }
        }
        return false;
    }

    /** 与 24w37a 的原版条目逐字段一致；已有同名条目时一律保留作者的值。 */
    private static Map<String, Object> defaultUniform(String name) {
        Map<String, Object> uniform = new LinkedHashMap<String, Object>();
        uniform.put("name", name);
        if (FOG_COLOR.equals(name)) {
            uniform.put("type", "float");
            uniform.put("count", 4);
            uniform.put("values", Arrays.asList(0.0, 0.0, 0.0, 0.0));
        } else {
            uniform.put("type", "int");
            uniform.put("count", 1);
            uniform.put("values", Collections.singletonList(0));
        }
        return uniform;
    }
}
