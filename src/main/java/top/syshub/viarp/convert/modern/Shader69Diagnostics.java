package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradeWorkspace;

import java.io.IOException;

/**
 * 格式 68 → 69 的 core 着色器边界。25w37a 把全部原版着色器的版本行从 150 提升到 330（OpenGL 3.3），
 * GLSL 150 在 3.3 上下文仍然合法，旧覆写不需要改写；真正变化的是两处消费关系：
 * <ul>
 * <li>CELESTIAL 管线从 {@code core/position_tex_color} 改用 {@code core/position_tex}（顶点格式
 * {@code POSITION_TEX_COLOR} → {@code POSITION_TEX}），包内对该阶段的覆写可能已无人读取；</li>
 * <li>{@code include/light.glsl} 新增 {@code minecraft_compute_light} / {@code minecraft_mix_light_separate}
 * （旧 {@code minecraft_mix_light} 保留并委托），包内旧副本缺这两个函数时，定义了
 * {@code PER_FACE_LIGHTING} 的实体程序会因找不到函数而编译失败。</li>
 * </ul>
 * 两处都只告警保留：单处管线证据不足以证明零消费者，也不该替作者改写或删除覆写。
 * 原版只从 {@code assets/minecraft/} 装载 core 阶段，自定义命名空间不读不改不报。
 */
final class Shader69Diagnostics {

    private static final int FORMAT = 69;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String LIGHT_INCLUDE = UpgradeWorkspace.VANILLA + "shaders/include/light.glsl";

    private Shader69Diagnostics() {
    }

    static void inspect(UpgradeWorkspace workspace) throws IOException {
        for (String suffix : new String[] {".vsh", ".fsh"}) {
            String file = CORE + "position_tex_color" + suffix;
            if (workspace.hasFile(file)) {
                workspace.warnFormat(FORMAT, file, "the CELESTIAL pipeline now uses core/position_tex with POSITION_TEX;"
                        + " this override may no longer be consumed by any program - verify the intended effect or delete it");
            }
        }
        if (!workspace.hasFile(LIGHT_INCLUDE)) {
            return;
        }
        String light = workspace.readText(LIGHT_INCLUDE, "Format " + FORMAT);
        if (light != null && !light.contains("minecraft_compute_light")) {
            workspace.warnFormat(FORMAT, LIGHT_INCLUDE, "retained override without minecraft_compute_light;"
                    + " entity programs using PER_FACE_LIGHTING may fail to compile - merge the new functions or delete it");
        }
    }
}
