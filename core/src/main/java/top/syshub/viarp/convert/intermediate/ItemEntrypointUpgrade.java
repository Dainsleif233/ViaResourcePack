package top.syshub.viarp.convert.intermediate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 44：把旧版 models/item 入口与 CustomModelData/经典谓词迁至 items/ 定义。 */
final class ItemEntrypointUpgrade {

    private static final String ITEM_ENTRIES = "/viarp/migrations/intermediate/item-entrypoints-44.txt";

    private ItemEntrypointUpgrade() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> vanillaEntries = null;
        Set<String> occupied = workspace.foldedFiles();
        for (String file : workspace.files()) {
            String relative = MigrationTables.assetPath(file);
            if (relative == null || !relative.startsWith("models/item/") || !relative.endsWith(".json")) {
                continue;
            }
            String item = relative.substring("models/item/".length(), relative.length() - ".json".length());
            if (!MigrationTables.resourcePath(item)) {
                continue;
            }
            String assetRoot = file.substring(0, file.length() - relative.length());
            String output = assetRoot + "items/" + item + ".json";
            if (workspace.isPresent(occupied, output)) {
                // 显式新定义优先；不要解析或覆盖作者自己的入口。
                continue;
            }
            Map<String, Object> old = workspace.readObject(file, "Format 44");
            if (old == null) {
                continue;
            }
            Object legacy = old.get("overrides");
            boolean hasOverrides = old.containsKey("overrides")
                    && (!(legacy instanceof List) || !((List<?>) legacy).isEmpty());
            List<String> predicates = hasOverrides ? predicateNames(legacy) : Collections.<String>emptyList();
            String predicateSuffix = predicates.isEmpty() ? "" : " [" + String.join(", ", predicates) + "]";
            if (!UpgradeWorkspace.VANILLA.equals(assetRoot)) {
                if (hasOverrides) {
                    warn(workspace, file, "cannot infer actual item entrypoint from custom geometry file; legacy predicates"
                            + predicateSuffix + " preserved, define items entrypoint manually");
                }
                continue;
            }
            if (vanillaEntries == null) {
                vanillaEntries = loadVanillaEntrypoints();
            }
            String vanillaModel = vanillaEntries.get(item);
            if (vanillaModel == null) {
                if (hasOverrides) {
                    warn(workspace, file, "not a verified vanilla entrypoint; may be a variant or helper model, omitting items definition for legacy predicates"
                            + predicateSuffix);
                }
                continue;
            }
            Map<String, Object> entry;
            if (ClassicItemPredicates.supports(item)) {
                entry = ClassicItemPredicates.convert(item,
                        old.containsKey("overrides") ? legacy : Collections.emptyList());
                if (entry == null) {
                    warn(workspace, file, "only bow pulling/pull or fishing rod cast thresholds are converted; detected"
                            + predicateSuffix + ", legacy model preserved");
                    continue;
                }
            } else {
                if ("-".equals(vanillaModel)) {
                    warn(workspace, file, "vanilla entrypoint for this item requires special handling (tint, condition, or special renderer);"
                            + " legacy predicates" + predicateSuffix + " map to condition/select nodes, legacy model preserved, define manually if needed");
                    continue;
                }
                entry = modelEntry("minecraft:item/" + item);
                if (hasOverrides) {
                    entry = customModelDataDispatch(entry, legacy);
                    if (entry == null) {
                        warn(workspace, file, "only single CustomModelData predicates with finite float thresholds are converted; detected"
                                + predicateSuffix + ", legacy model and predicate preserved for manual adjustment");
                        continue;
                    }
                }
            }
            Map<String, Object> root = new LinkedHashMap<String, Object>();
            root.put("model", entry);
            workspace.writeText(output, Json.write(root));
            occupied.add(UpgradeWorkspace.fold(output));
        }
    }

    private static Map<String, String> loadVanillaEntrypoints() throws IOException {
        InputStream stream = ItemEntrypointUpgrade.class.getResourceAsStream(ITEM_ENTRIES);
        if (stream == null) {
            throw new IOException("Missing item migration resource " + ITEM_ENTRIES);
        }
        Map<String, String> entries = new LinkedHashMap<String, String>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int separator = line.indexOf(' ');
                if (separator < 1) {
                    throw new IOException("Invalid item migration resource row: " + line);
                }
                String id = line.substring(0, separator);
                String model = line.substring(separator + 1);
                if (!MigrationTables.resourcePath(id) || (!"-".equals(model) && !MigrationTables.resourcePath(model))
                        || entries.put(id, model) != null) {
                    throw new IOException("Invalid or duplicate item migration resource row: " + line);
                }
            }
        }
        return entries;
    }

    private static Map<String, Object> modelEntry(String model) {
        Map<String, Object> value = new LinkedHashMap<String, Object>();
        value.put("type", "minecraft:model");
        value.put("model", model);
        return value;
    }

    private static Map<String, Object> customModelDataDispatch(Map<String, Object> fallback, Object overrides) {
        if (!(overrides instanceof List)) {
            return null;
        }
        List<Map<String, Object>> entries = new ArrayList<Map<String, Object>>();
        float laterMinimum = Float.POSITIVE_INFINITY;
        // 旧 BakedOverrides 先试后项；后面已有同样或更低的阈值时，这一项永远不会命中。
        List<?> legacyEntries = (List<?>) overrides;
        for (int i = legacyEntries.size() - 1; i >= 0; i--) {
            Map<String, Object> old = JsonAccess.object(legacyEntries.get(i));
            if (old == null || old.size() != 2 || !MigrationTables.resourceId(old.get("model"))) {
                return null;
            }
            Map<String, Object> predicates = JsonAccess.object(old.get("predicate"));
            if (predicates == null || predicates.size() != 1) {
                return null;
            }
            Object threshold = predicates.containsKey("custom_model_data") ? predicates.get("custom_model_data")
                    : predicates.get("minecraft:custom_model_data");
            if (!(threshold instanceof Number)) {
                return null;
            }
            float value = legacyFloatThreshold((Number) threshold);
            if (!Float.isFinite(value)) {
                return null;
            }
            if (value >= laterMinimum) {
                continue;
            }
            laterMinimum = value;
            String reference = (String) old.get("model");
            Map<String, Object> entry = new LinkedHashMap<String, Object>();
            // 写出可在原版 codec 中往返为同一 float 的十进制阈值。
            BigDecimal encoded = new BigDecimal(Float.toString(value)).stripTrailingZeros();
            entry.put("threshold", encoded.scale() < 0 ? encoded.setScale(0) : encoded);
            entry.put("model", modelEntry(reference.indexOf(':') < 0 ? "minecraft:" + reference : reference));
            entries.add(entry);
        }
        Collections.reverse(entries);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("type", "minecraft:range_dispatch");
        result.put("property", "minecraft:custom_model_data");
        // 旧缺失组件和新缺失组件/索引都读作 0，正常参与阈值匹配，而不是直接走 fallback。
        result.put("index", Integer.valueOf(0));
        result.put("fallback", fallback);
        result.put("entries", entries);
        return result;
    }

    private static float legacyFloatThreshold(Number number) {
        // 严格 JSON 解析保留十进制精度；直接转为 float，不能先经过 double 再舍入。
        float value = Float.parseFloat(number.toString());
        // 旧组件是 int，转 float 后只有正零；旧阈值比较不区分零的符号。
        return value == 0.0f ? 0.0f : value;
    }

    private static List<String> predicateNames(Object overrides) {
        List<String> names = new ArrayList<String>();
        if (!(overrides instanceof List)) {
            return names;
        }
        for (Object entry : (List<?>) overrides) {
            Map<String, Object> old = JsonAccess.object(entry);
            if (old == null) {
                continue;
            }
            Map<String, Object> predicates = JsonAccess.object(old.get("predicate"));
            if (predicates == null) {
                continue;
            }
            for (String name : predicates.keySet()) {
                if (!names.contains(name)) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    private static void warn(UpgradeWorkspace workspace, String file, String message) {
        workspace.warnFormat(44, file, message);
    }
}
