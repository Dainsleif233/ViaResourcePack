package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 68.0 的着色器收敛。官方客户端 JAR 比对显示这一节点只动了两个着色器：
 * 删掉两套已无程序入口的 lightmap 阶段，并把 terrain.vsh 的 lightmap 采样
 * 从纹素边界改成纹素中心（半纹素偏移）。前者按「无消费者即删」清理，
 * 后者是旧包既有内容可以直接等价改写的定义变化。
 */
final class Shader68Upgrades {
    private static final String CORE = "assets/minecraft/shaders/core/";
    private static final List<String> DEAD_STAGES = Arrays.asList(
            "position_color_lightmap", "position_color_tex_lightmap");
    private static final String TERRAIN = CORE + "terrain.vsh";
    private static final String OLD_SAMPLE = "clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))";
    private static final String NEW_SAMPLE = "clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))";

    private Shader68Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        removeDeadStages(workspace);
        migrateTerrainLightmap(workspace);
    }

    /** 25w35a 的客户端常量池里这两套已没有任何 core 程序名，阶段文件是死文件；删掉只留原版。 */
    private static void removeDeadStages(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        for (String name : DEAD_STAGES) {
            for (String suffix : new String[] {".vsh", ".fsh"}) {
                String file = CORE + name + suffix;
                if (files.contains(file)) {
                    workspace.deleteFile(file);
                    workspace.warnFormat(68, file, "vanilla no longer defines this lightmap program; removed the "
                            + "unreachable legacy stage so the vanilla shader applies");
                }
            }
        }
    }

    /**
     * 只替换 25w35a 里的完整旧表达式：作者可能改写了同一段数学，或把 uv 采样用在别处，
     * 模糊替换会误伤；已含新偏移的视为作者已适配。
     */
    private static void migrateTerrainLightmap(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(TERRAIN)) {
            return;
        }
        String source = workspace.readText(TERRAIN, "Format 68 terrain lightmap");
        if (source == null || source.contains(NEW_SAMPLE)) {
            return;
        }
        if (!source.contains(OLD_SAMPLE)) {
            if (source.contains("minecraft_sample_lightmap")) {
                workspace.warnFormat(68, TERRAIN, "minecraft_sample_lightmap no longer uses the vanilla expression; "
                        + "review the lightmap UV against the target version");
            }
            return;
        }
        workspace.writeText(TERRAIN, source.replace(OLD_SAMPLE, NEW_SAMPLE));
        workspace.warnFormat(68, TERRAIN, "rewrote minecraft_sample_lightmap to sample lightmap texel centers; "
                + "the old expression landed on texel boundaries");
    }
}
