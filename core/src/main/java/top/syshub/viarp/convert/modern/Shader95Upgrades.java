package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 95.0 重写了 OIT 的系数 ABI：Java 注入的宏改为 OIT_WAVELET_RANK / OIT_COEFF_COUNT /
 * OIT_COEFF_ATTACHMENT_COUNT，include 内部由小波累积改为深度分箱，透射率语义也取反了。
 * 包内按 ≤94 写的 OIT 覆写要么引用未定义的宏而编译失败，要么静默算错；算法已换，
 * 机械改名并不等价，所以删除旧覆写让原版实现接管。
 */
final class Shader95Upgrades {

    private static final int FORMAT = 95;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    /** 95.0 改写了这些 OIT 阶段/库；oit_depth_bounds.glsl 在该版本未变，不在其列。 */
    private static final List<String> RETIRED_OIT = Arrays.asList(
            "include/oit.glsl",
            "include/oit_common.glsl",
            "include/oit_sample.glsl",
            "include/oit_depth_sample.glsl",
            "include/oit_add_transmittance.glsl",
            "core/oit_composite.fsh");

    private Shader95Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        for (String relative : RETIRED_OIT) {
            String file = SHADERS + relative;
            if (!files.contains(file)) {
                continue;
            }
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "the OIT coefficient ABI was rewritten (OIT_* pipeline defines, "
                    + "depth-bin accumulators, transmittance semantics); a pre-95 override cannot be adapted "
                    + "and would fail to compile or render wrongly, so the vanilla implementation applies");
        }
    }
}
