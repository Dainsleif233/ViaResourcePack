package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 81.0（26.1-snapshot-7）：方块模型的渲染层改由每个面的贴图像素透明度推导，
 * 原来按方块登记的透明层表被删除。
 *
 * <p>80.0 里玻璃、玻璃板、染色玻璃、红石粉这些方块的渲染层来自方块表（TRANSLUCENT），
 * 与贴图本身是否半透明无关；81.0 的 {@code ChunkSectionLayer.byTransparency} 按像素判定，
 * 二值 alpha 的贴图会落到 CUTOUT，于是原版把这 110 个模型里的面纹理改写成
 * {@code {"sprite": ..., "force_translucent": true}}，把渲染层钉回原样。
 * 旧资源包覆写这些模型时仍写字符串形式，丢掉这条钉住信息后渲染层就变了
 * （排序、深度写入、mipmap 边缘的 alpha 测试都不同）。</p>
 *
 * <p>这里只处理原版明确钉住的那 110 个模型路径（玻璃、玻璃板、染色玻璃、红石粉），
 * 把除 {@code particle} 以外的字符串纹理条目改写成同样的对象形式。按模型路径判断而不是
 * 按贴图名：渲染层取决于使用该模型的方块，与贴图叫什么无关，作者换成自定义贴图时同样要钉。
 * {@code particle} 不参与方块面渲染，80.0 也没有渲染层概念，保持原样（原版也没钉它）。
 * 已经是对象形式的条目说明作者或更高版本已适配，不动。</p>
 */
public final class TranslucentModel81Upgrades {

    /** 染色玻璃与染色玻璃板的 16 种颜色，顺序与原版枚举无关，只用于匹配文件名。 */
    private static final List<String> STAINED_COLORS = Arrays.asList(
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");

    /** 玻璃板的 5 个部件模型后缀。 */
    private static final List<String> PANE_PARTS = Arrays.asList("post", "side", "side_alt", "noside", "noside_alt");

    private static final List<String> REDSTONE_DUST_MODELS = Arrays.asList(
            "redstone_dust_dot", "redstone_dust_side", "redstone_dust_side0", "redstone_dust_side1",
            "redstone_dust_side_alt", "redstone_dust_side_alt0", "redstone_dust_side_alt1", "redstone_dust_up");

    private TranslucentModel81Upgrades() {
    }

    public static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!isPinnedModel(file)) {
                continue;
            }
            Map<String, Object> model = workspace.readObject(file, "Format 81");
            Map<String, Object> textures = model == null ? null : JsonAccess.object(model, "textures");
            if (textures == null) {
                continue;
            }
            boolean changed = false;
            for (Map.Entry<String, Object> entry : textures.entrySet()) {
                Object value = entry.getValue();
                if ("particle".equals(entry.getKey()) || !(value instanceof String)
                        || ((String) value).startsWith("#")) {
                    continue;
                }
                Map<String, Object> pinned = new LinkedHashMap<String, Object>();
                pinned.put("sprite", value);
                pinned.put("force_translucent", Boolean.TRUE);
                entry.setValue(pinned);
                changed = true;
            }
            if (changed) {
                workspace.writeText(file, Json.write(model) + "\n");
            }
        }
    }

    private static boolean isPinnedModel(String file) {
        String prefix = UpgradeWorkspace.VANILLA + "models/block/";
        String suffix = ".json";
        if (!file.startsWith(prefix) || !file.endsWith(suffix)) {
            return false;
        }
        String name = file.substring(prefix.length(), file.length() - suffix.length());
        if ("glass".equals(name) || REDSTONE_DUST_MODELS.contains(name)) {
            return true;
        }
        for (String part : PANE_PARTS) {
            if (("glass_pane_" + part).equals(name)) {
                return true;
            }
        }
        for (String color : STAINED_COLORS) {
            if ((color + "_stained_glass").equals(name)) {
                return true;
            }
            for (String part : PANE_PARTS) {
                if ((color + "_stained_glass_pane_" + part).equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }
}
