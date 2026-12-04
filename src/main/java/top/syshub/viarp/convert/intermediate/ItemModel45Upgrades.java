package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 44 → 45 的物品模型：24w46a 删除了 condition 的 xmas 与 shift_down 两个属性。
 *  xmas 有精确等价物（原版自己把箱子的 xmas 条件改成 select/local_time），shift_down 没有：
 *  extended_view 只在 GUI 里等价，keybind_down 跟随按键绑定。这里取 keybind_down(key.sneak)，
 *  保住「世界内按住 shift」的行为（默认绑定下 GUI 也等价），并逐文件告警说明这是近似。
 *  属性 id 是全局注册表（任何命名空间的 items 文件都能引用 minecraft:xmas），因此扫描全部命名空间。 */
final class ItemModel45Upgrades {

    private static final int FORMAT = 45;
    private static final String CONDITION = "minecraft:condition";
    private static final String SELECT = "minecraft:select";
    private static final String XMAS = "minecraft:xmas";
    private static final String SHIFT_DOWN = "minecraft:shift_down";
    private static final String LOCAL_TIME = "minecraft:local_time";
    private static final String KEYBIND_DOWN = "minecraft:keybind_down";
    private static final String SNEAK = "key.sneak";
    private static final String PATTERN = "MM-dd";
    private static final List<String> CHRISTMAS = Arrays.asList("12-24", "12-25", "12-26");

    private ItemModel45Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            String relative = MigrationTables.assetPath(file);
            if (relative == null || !relative.startsWith("items/") || !relative.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "Format " + FORMAT);
            if (root == null) {
                continue;
            }
            List<String> changes = new ArrayList<String>();
            rewrite(root, changes);
            if (changes.isEmpty()) {
                continue;
            }
            workspace.writeText(file, Json.write(root));
            workspace.warnFormat(FORMAT, file, "format 45 removed these item model properties; rewrote "
                    + String.join(", ", changes));
        }
    }

    private static void rewrite(Object node, List<String> changes) {
        if (node instanceof Map) {
            Map<String, Object> object = JsonAccess.object(node);
            rewriteCondition(object, changes);
            for (Object value : object.values()) {
                rewrite(value, changes);
            }
        } else if (node instanceof List) {
            for (Object value : (List<?>) node) {
                rewrite(value, changes);
            }
        }
    }

    private static void rewriteCondition(Map<String, Object> object, List<String> changes) {
        if (!CONDITION.equals(namespaced(JsonAccess.string(object, "type", "")))) {
            return;
        }
        String property = namespaced(JsonAccess.string(object, "property", ""));
        if (XMAS.equals(property)) {
            rewriteXmas(object, changes);
        } else if (SHIFT_DOWN.equals(property)) {
            object.put("property", KEYBIND_DOWN);
            object.put("keybind", SNEAK);
            changes.add("minecraft:shift_down as keybind_down(key.sneak), the closest available check");
        }
    }

    /** 条件换成 select/local_time：pattern MM-dd、case 覆盖 12-24/12-25/12-26、fallback 保持原 on_false。 */
    private static void rewriteXmas(Map<String, Object> object, List<String> changes) {
        Object onTrue = object.get("on_true");
        Object onFalse = object.get("on_false");
        if (onTrue == null || onFalse == null) {
            return;
        }
        object.clear();
        object.put("type", SELECT);
        object.put("property", LOCAL_TIME);
        object.put("pattern", PATTERN);
        Map<String, Object> caseEntry = new LinkedHashMap<String, Object>();
        caseEntry.put("when", new ArrayList<Object>(CHRISTMAS));
        caseEntry.put("model", onTrue);
        List<Object> cases = new ArrayList<Object>();
        cases.add(caseEntry);
        object.put("cases", cases);
        object.put("fallback", onFalse);
        changes.add("minecraft:xmas as select/local_time with pattern MM-dd");
    }

    private static String namespaced(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }
}
