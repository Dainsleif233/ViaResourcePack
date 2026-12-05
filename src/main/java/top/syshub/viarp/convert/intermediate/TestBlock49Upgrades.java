package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 格式 48 → 49：25w04a 把原版 test_block 的 BlockState 属性 test_block_mode 改名 mode。
 * blockstates/test_block.json 的 variant 键与 multipart 条件、items/test_block.json 的
 * block_state_property 都按属性名引用；旧名不存在时整份定义解析失败（方块回退 missing model，
 * 物品模型被丢弃），所以按精确路径迁移。只处理原版命名空间：test_block 是原版方块，
 * 其他命名空间的同名文件没有消费者（红线 13）。
 */
final class TestBlock49Upgrades {

    private static final int FORMAT = 49;
    private static final String OLD_PROPERTY = "test_block_mode";
    private static final String NEW_PROPERTY = "mode";
    private static final String BLOCKSTATE = "blockstates/test_block.json";
    private static final String ITEM_MODEL = "items/test_block.json";
    private static final String VANILLA = "assets/minecraft/";

    private TestBlock49Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.startsWith(VANILLA)) {
                continue;
            }
            String relative = MigrationTables.assetPath(file);
            if (BLOCKSTATE.equals(relative)) {
                rewriteBlockState(workspace, file);
            } else if (ITEM_MODEL.equals(relative)) {
                rewriteItemModel(workspace, file);
            }
        }
    }

    private static void rewriteBlockState(UpgradeWorkspace workspace, String file) throws IOException {
        Map<String, Object> root = workspace.readObject(file, "Format " + FORMAT);
        if (root == null) {
            return;
        }
        boolean changed = false;
        Map<String, Object> variants = JsonAccess.object(root.get("variants"));
        if (variants != null) {
            Map<String, Object> rewritten = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Object> variant : variants.entrySet()) {
                String migrated = renameConditions(variant.getKey(), ",");
                if (migrated == null) {
                    rewritten.put(variant.getKey(), variant.getValue());
                    continue;
                }
                changed = true;
                if (variants.containsKey(migrated) || rewritten.containsKey(migrated)) {
                    // 作者已提前适配：旧键没有消费者，删旧保新。
                    continue;
                }
                rewritten.put(migrated, variant.getValue());
            }
            if (changed) {
                root.put("variants", rewritten);
            }
        }
        if (root.get("multipart") instanceof List) {
            for (Object value : (List<?>) root.get("multipart")) {
                Map<String, Object> part = JsonAccess.object(value);
                if (part == null) {
                    continue;
                }
                Object when = part.get("when");
                Object migrated = renameWhen(when);
                if (migrated != when) {
                    part.put("when", migrated);
                    changed = true;
                }
            }
        }
        if (changed) {
            workspace.writeText(file, Json.write(root));
            workspace.warnFormat(FORMAT, file,
                    "renamed block state property " + OLD_PROPERTY + " to " + NEW_PROPERTY);
        }
    }

    /** 重写 when：字符串按 | 分组、组内按逗号分条件；对象递归处理 OR/AND，属性键改名。 */
    private static Object renameWhen(Object when) {
        if (when instanceof String) {
            String migrated = renameConditions((String) when, "|");
            return migrated == null ? when : migrated;
        }
        Map<String, Object> object = JsonAccess.object(when);
        if (object == null) {
            return when;
        }
        Map<String, Object> rewritten = new LinkedHashMap<String, Object>();
        boolean changed = false;
        for (Map.Entry<String, Object> entry : object.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (("OR".equals(key) || "AND".equals(key)) && value instanceof List) {
                List<Object> items = new ArrayList<Object>();
                boolean itemsChanged = false;
                for (Object item : (List<?>) value) {
                    Object migrated = renameWhen(item);
                    itemsChanged |= migrated != item;
                    items.add(migrated);
                }
                rewritten.put(key, itemsChanged ? items : value);
                changed |= itemsChanged;
            } else if (OLD_PROPERTY.equals(key)) {
                changed = true;
                if (!object.containsKey(NEW_PROPERTY)) {
                    rewritten.put(NEW_PROPERTY, value);
                }
            } else {
                rewritten.put(key, value);
            }
        }
        return changed ? rewritten : when;
    }

    /**
     * 把条件串里的旧属性名换成新名；separator 是同一属性 OR 组之间的分隔符（variant 键没有，when 字符串是 |）。
     * 返回 null 表示没有任何变化，让调用方保留原对象。
     */
    private static String renameConditions(String text, String separator) {
        String[] groups = text.split(Pattern.quote(separator), -1);
        StringBuilder out = new StringBuilder();
        boolean changed = false;
        for (int i = 0; i < groups.length; i++) {
            if (i > 0) {
                out.append(separator);
            }
            String[] conditions = groups[i].split(",", -1);
            for (int j = 0; j < conditions.length; j++) {
                if (j > 0) {
                    out.append(',');
                }
                String condition = conditions[j];
                int equals = condition.indexOf('=');
                if (equals >= 0 && OLD_PROPERTY.equals(condition.substring(0, equals))) {
                    out.append(NEW_PROPERTY).append(condition.substring(equals));
                    changed = true;
                } else {
                    out.append(condition);
                }
            }
        }
        return changed ? out.toString() : null;
    }

    private static void rewriteItemModel(UpgradeWorkspace workspace, String file) throws IOException {
        Map<String, Object> root = workspace.readObject(file, "Format " + FORMAT);
        if (root == null) {
            return;
        }
        List<String> changes = new ArrayList<String>();
        rewriteItemNode(root, changes);
        if (!changes.isEmpty()) {
            workspace.writeText(file, Json.write(root));
            workspace.warnFormat(FORMAT, file, String.join("; ", changes));
        }
    }

    /** 物品模型树里 block_state_property 是属性名的唯一引用点；只改值，不动 property 字段。 */
    private static void rewriteItemNode(Object node, List<String> changes) {
        if (node instanceof Map) {
            Map<String, Object> object = JsonAccess.object(node);
            for (Map.Entry<String, Object> entry : object.entrySet()) {
                Object value = entry.getValue();
                if ("block_state_property".equals(entry.getKey()) && OLD_PROPERTY.equals(value)) {
                    entry.setValue(NEW_PROPERTY);
                    changes.add("renamed block_state_property " + OLD_PROPERTY + " to " + NEW_PROPERTY);
                } else {
                    rewriteItemNode(value, changes);
                }
            }
        } else if (node instanceof List) {
            for (Object element : (List<?>) node) {
                rewriteItemNode(element, changes);
            }
        }
    }
}
