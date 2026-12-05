package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 45 → 46 的物品模型：1.21.4-pre1 把 select 的 holder_type 改名 context_entity_type，
 *  range_dispatch 的 time 删除 natural_only 并改为必填 source，local_time 的 pattern 要求能格式化一次。
 *  前两者解码失败会让整份 ClientItem 失效（物品回退 missing 模型），因此必须迁移；pattern 无法自动修，只告警。
 *  属性 id 是全局注册表（任何命名空间的 items 文件都能引用 minecraft:time），因此扫描全部命名空间。 */
final class ItemModel46Upgrades {

    private static final int FORMAT = 46;
    private static final String SELECT = "minecraft:select";
    private static final String HOLDER_TYPE = "minecraft:holder_type";
    private static final String CONTEXT_ENTITY_TYPE = "minecraft:context_entity_type";
    private static final String TIME = "minecraft:time";
    private static final String LOCAL_TIME = "minecraft:local_time";
    private static final String CONTEXT_DIMENSION = "minecraft:context_dimension";
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String SOURCE = "source";
    private static final String DAYTIME = "daytime";
    private static final String RANDOM = "random";

    private ItemModel46Upgrades() {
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
            List<String> warnings = new ArrayList<String>();
            rewrite(root, changes, warnings);
            if (!changes.isEmpty()) {
                workspace.writeText(file, Json.write(root));
            }
            if (!changes.isEmpty() || !warnings.isEmpty()) {
                List<String> messages = new ArrayList<String>(changes);
                messages.addAll(warnings);
                workspace.warnFormat(FORMAT, file, String.join("; ", messages));
            }
        }
    }

    private static Object rewrite(Object node, List<String> changes, List<String> warnings) {
        if (node instanceof Map) {
            Map<String, Object> object = JsonAccess.object(node);
            for (Map.Entry<String, Object> entry : object.entrySet()) {
                entry.setValue(rewrite(entry.getValue(), changes, warnings));
            }
            return rewriteProperty(object, changes, warnings);
        }
        if (node instanceof List) {
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) node;
            for (int i = 0; i < list.size(); i++) {
                list.set(i, rewrite(list.get(i), changes, warnings));
            }
        }
        return node;
    }

    private static Object rewriteProperty(Map<String, Object> object, List<String> changes, List<String> warnings) {
        String property = namespaced(JsonAccess.string(object, "property", ""));
        if (HOLDER_TYPE.equals(property)) {
            object.put("property", CONTEXT_ENTITY_TYPE);
            changes.add("renamed minecraft:holder_type to minecraft:context_entity_type");
        } else if (TIME.equals(property)) {
            return rewriteTime(object, changes);
        } else if (LOCAL_TIME.equals(property)) {
            checkLocalTime(object, warnings);
        }
        return object;
    }

    /** natural_only=false 时旧代码恒取白天，直接补 source: daytime；缺省或 true 时旧代码按维度是否 natural 分流，
     *  而 JSON 没有 natural 谓词，只能按维度键近似：主世界取 daytime、其余取 random（与原版 clock.json 同构）。 */
    private static Object rewriteTime(Map<String, Object> object, List<String> changes) {
        Object naturalOnly = object.remove("natural_only");
        if (object.containsKey(SOURCE)) {
            if (naturalOnly != null) {
                changes.add("removed the ignored natural_only from range_dispatch/time");
            }
            return object;
        }
        if (Boolean.FALSE.equals(naturalOnly)) {
            object.put(SOURCE, DAYTIME);
            changes.add("range_dispatch/time declared source: daytime (natural_only was false)");
            return object;
        }
        Map<String, Object> daytime = copy(object);
        daytime.put(SOURCE, DAYTIME);
        Map<String, Object> random = copy(object);
        random.put(SOURCE, RANDOM);
        Map<String, Object> wrapper = new LinkedHashMap<String, Object>();
        wrapper.put("type", SELECT);
        wrapper.put("property", CONTEXT_DIMENSION);
        Map<String, Object> caseEntry = new LinkedHashMap<String, Object>();
        caseEntry.put("when", OVERWORLD);
        caseEntry.put("model", daytime);
        List<Object> cases = new ArrayList<Object>();
        cases.add(caseEntry);
        wrapper.put("cases", cases);
        wrapper.put("fallback", random);
        changes.add("wrapped range_dispatch/time in select/context_dimension (overworld keeps daytime, other dimensions keep random)");
        return wrapper;
    }

    private static void checkLocalTime(Map<String, Object> object, List<String> warnings) {
        String pattern = JsonAccess.string(object, "pattern", "");
        try {
            SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
            String zone = JsonAccess.string(object, "time_zone", "");
            if (!zone.isEmpty()) {
                format.setTimeZone(TimeZone.getTimeZone(zone));
            }
            format.format(new Date());
        } catch (RuntimeException e) {
            warnings.add("local_time pattern \"" + pattern
                    + "\" cannot be formatted once, so format 46 rejects the whole item model; fix the pattern by hand");
        }
    }

    private static Map<String, Object> copy(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            copy.put(entry.getKey(), copyValue(entry.getValue()));
        }
        return copy;
    }

    private static Object copyValue(Object value) {
        if (value instanceof Map) {
            return copy(JsonAccess.object(value));
        }
        if (value instanceof List) {
            List<Object> copy = new ArrayList<Object>();
            for (Object element : (List<?>) value) {
                copy.add(copyValue(element));
            }
            return copy;
        }
        return value;
    }

    private static String namespaced(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }
}
