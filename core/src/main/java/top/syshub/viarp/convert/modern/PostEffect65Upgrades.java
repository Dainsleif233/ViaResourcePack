package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.ResourceIndex;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 65.0 起后处理 pass 用无顶点属性的三角形绘制，旧的顶点着色器与旧接口的阶段覆写都需要重新对齐。
 * 只改旧包已有内容的定义方式：重写指向已删原版着色器的引用、删除无消费者的阶段覆写、报告仍然保留的旧接口。
 */
final class PostEffect65Upgrades {

    private static final String SHADERS = "assets/minecraft/shaders/";
    private static final String SCREENQUAD = "minecraft:core/screenquad";

    /** 65 删除或改写的原版顶点着色器；引用它们的旧后处理链已无法加载。 */
    private static final Set<String> REPLACED_VERTEX_SHADERS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("minecraft:post/blur", "minecraft:post/sobel", "minecraft:post/blit",
                    "minecraft:post/invert", "minecraft:post/screenquad", "minecraft:core/blit_screen")));

    /** 65 已没有消费者的原版顶点着色器覆写。 */
    private static final String[] DEAD_STAGES = {
            "core/blit_screen.vsh", "post/blit.vsh", "post/blur.vsh",
            "post/invert.vsh", "post/screenquad.vsh", "post/sobel.vsh"
    };

    /** 旧后处理顶点阶段提供的接口；片段阶段仍读取它们时会链接失败或画不出东西。 */
    private static final String[][] LEGACY_INTERFACE = {
            {"in vec4 Position", "reads the removed Position vertex attribute"},
            {"minecraft:projection.glsl", "imports the removed projection uniform"},
            {"in vec2 sampleStep", "reads the removed sampleStep varying"},
            {"in vec2 oneTexel", "reads the removed oneTexel varying"}
    };

    private PostEffect65Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.resourceIndex().selectFresh(
                new ResourceIndex.Query().prefix("assets/").suffix(".json"))) {
            if (file.matches("assets/[^/]+/post_effect/.+\\.json")) {
                rewriteVertexShaders(workspace, file);
            }
        }
        removeDeadStages(workspace);
        warnLegacyStages(workspace);
    }

    /** 引用被改写/删除的原版着色器时换成新的全屏三角形阶段；自定义着色器引用不动。 */
    private static void rewriteVertexShaders(UpgradeWorkspace workspace, String file) throws IOException {
        String context = "Format 65 post effect";
        Map<String, Object> effect = workspace.readObject(file, context);
        if (effect == null) {
            return;
        }
        List<Object> passes = JsonAccess.array(effect, "passes");
        if (passes == null) {
            return;
        }
        int changed = 0;
        for (Object value : passes) {
            Map<String, Object> pass = asObject(value);
            if (pass == null) {
                continue;
            }
            String vertex = JsonAccess.string(pass, "vertex_shader", null);
            if (vertex != null && REPLACED_VERTEX_SHADERS.contains(normalize(vertex))) {
                pass.put("vertex_shader", SCREENQUAD);
                changed++;
            }
        }
        if (changed == 0) {
            return;
        }
        workspace.writeText(file, Json.write(effect) + "\n");
        workspace.warnFormat(65, file, "the pre-65 post-processing vertex interface was removed; rewrote "
                + changed + " pass(es) to " + SCREENQUAD);
    }

    /** 原版命名空间下已无消费者的阶段覆写；自定义命名空间不动。 */
    private static void removeDeadStages(UpgradeWorkspace workspace) throws IOException {
        for (String stage : DEAD_STAGES) {
            String file = SHADERS + stage;
            if (!workspace.hasFile(file)) {
                continue;
            }
            workspace.deleteFile(file);
            workspace.warnFormat(65, file, "vanilla removed this post-processing vertex shader; "
                    + "removed the unreachable override so the vanilla stage applies");
        }
    }

    /** 保留的覆写若仍声明旧接口，只报告不删除：无法排除作者已自行适配其他阶段。 */
    private static void warnLegacyStages(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.resourceIndex().selectFresh(
                new ResourceIndex.Query().prefix(SHADERS + "post/"))) {
            if (!file.startsWith(SHADERS + "post/") || !(file.endsWith(".vsh") || file.endsWith(".fsh"))) {
                continue;
            }
            String source = workspace.readText(file, "Format 65 shader interface");
            if (source == null) {
                continue;
            }
            List<String> found = new ArrayList<String>();
            for (String[] marker : LEGACY_INTERFACE) {
                if (source.contains(marker[0])) {
                    found.add(marker[1]);
                }
            }
            if (!found.isEmpty()) {
                workspace.warnFormat(65, file, "still targets the pre-65 post-processing interface ("
                        + String.join(", ", found) + "); it may fail to link or render nothing");
            }
        }
    }

    private static String normalize(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }
}
