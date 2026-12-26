package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 79：原版把 core 顶点着色器里的 lightmap 采样从 texelFetch 改成 texture。
 *
 * <p>79.0 在 8 个 core vsh 里把 texelFetch(Sampler2, UV2 / 16, 0) 统一改成
 * texture(Sampler2, UV2 / 16)；Sampler2 仍是 sampler2D，没有 uniform 增删。
 * 旧包对这些着色器的覆写带着旧采样表达式，按红线 13「改」的原则跟随原版改写；
 * 只在表达式确实是原版那一行（允许空白差异）时动手，作者改过的采样保持原样。</p>
 */
final class Shader79Upgrades {

    private static final String VANILLA_CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final Pattern LIGHTMAP_SAMPLE = Pattern.compile(
            "texelFetch\\s*\\(\\s*Sampler2\\s*,\\s*UV2\\s*/\\s*16\\s*,\\s*0\\s*\\)");
    private static final String REPLACEMENT = "texture(Sampler2, UV2 / 16)";

    private Shader79Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.startsWith(VANILLA_CORE) || !file.endsWith(".vsh")) {
                continue;
            }
            String text = workspace.readText(file, "Format 79");
            String migrated = LIGHTMAP_SAMPLE.matcher(text).replaceAll(REPLACEMENT);
            if (!migrated.equals(text)) {
                workspace.writeText(file, migrated);
            }
        }
    }
}
