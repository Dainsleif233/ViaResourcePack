package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 62 → 63 的物品模型：1.21.6-pre1 把玩家头从 {@code head} 里拆成独立的 {@code player_head}
 *  special 类型。旧的 {@code {"type":"head","kind":"player"}} 仍能解码（{@code head} 没有删除），
 *  但 {@code SkullSpecialRenderer} 变成无数据渲染器，bake 时固定的 RenderType 不再从 profile 取皮肤，
 *  玩家头会画错，所以必须迁移。{@code player_head} 不接受 texture/animation 字段，带这些字段的节点只告警。
 *  special 模型类型 id 是全局解析的（任何命名空间的 items 文件都能引用 minecraft:head），因此扫描全部命名空间。 */
final class ItemModel63Upgrades {

    private static final int FORMAT = 63;
    private static final String TYPE = "type";
    private static final String KIND = "kind";
    private static final String HEAD = "minecraft:head";
    private static final String PLAYER_HEAD = "minecraft:player_head";
    private static final String PLAYER = "player";

    private ItemModel63Upgrades() {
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
            return rewriteHead(object, changes, warnings);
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

    private static Object rewriteHead(Map<String, Object> object, List<String> changes, List<String> warnings) {
        if (!HEAD.equals(namespaced(JsonAccess.string(object, TYPE, "")))) {
            return object;
        }
        String kind = JsonAccess.string(object, KIND, "");
        if (!PLAYER.equals(kind) && !"minecraft:player".equals(kind)) {
            return object;
        }
        if (object.size() != 2) {
            warnings.add("kept the player head special model because it carries fields that minecraft:player_head"
                    + " cannot express (texture/animation); move them to a head model by hand or drop them");
            return object;
        }
        Map<String, Object> replacement = new LinkedHashMap<String, Object>();
        replacement.put(TYPE, PLAYER_HEAD);
        changes.add("rewrote the player head special model from minecraft:head/player to minecraft:player_head");
        return replacement;
    }

    private static String namespaced(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }
}
