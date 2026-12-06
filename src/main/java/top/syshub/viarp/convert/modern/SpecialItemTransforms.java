package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/**
 * 83.0：把 special 渲染器里迁出的内置姿态写进物品模型。
 *
 * <p>83.0 把 shield/trident、conduit、头、铜傀儡雕像、旗帜、床与潜影盒的硬编码姿态搬到了
 * 物品模型 JSON 的 {@code transformation} 字段；旧包覆写这些物品模型时没有该字段，姿态会丢失。
 * 床的 {@code part} 是必填项，缺了会解码失败，所以必须改写成 composite。
 *
 * <p>数值取自 26.1-snapshot-11 客户端 JAR 里由数据生成器写出的原版物品模型
 * （docs/diff/format-82.0-to-83.0/special-renderers.md）。
 */
final class SpecialItemTransforms {

    private static final Pattern ITEM_DEFINITION = Pattern.compile("assets/[a-z0-9_.-]+/items/[a-z0-9_/.-]+[.]json");
    private static final String TRANSFORMATION = "transformation";

    private static final List<Object> NO_ROTATION = Arrays.<Object>asList(0.0, 0.0, 0.0, 1.0);
    private static final List<Object> FLIP_X_ROTATION = Arrays.<Object>asList(1.0, 0.0, 0.0, 0.0);
    private static final List<Object> UNIT_SCALE = Arrays.<Object>asList(1.0, 1.0, 1.0);
    private static final List<Object> MIRROR_Y_Z = Arrays.<Object>asList(1.0, -1.0, -1.0);
    private static final List<Object> ZERO = Arrays.<Object>asList(0.0, 0.0, 0.0);
    private static final List<Object> HALF = Arrays.<Object>asList(0.5, 0.5, 0.5);
    private static final List<Object> BED_ROTATION = Arrays.<Object>asList(0.0, -0.70710677, 0.70710677, 0.0);
    private static final List<Object> BED_SCALE = Arrays.<Object>asList(0.99999994, 0.9999999, 0.9999999);
    private static final List<Object> BED_HEAD = Arrays.<Object>asList(0.99999994, 0.5625, 0.99999994);
    private static final List<Object> BED_FOOT = Arrays.<Object>asList(0.99999994, 0.5625, -5.9604645E-8);
    private static final List<Object> SHULKER_SCALE = Arrays.<Object>asList(0.9995, 0.9995, 0.9995);
    private static final List<Object> SHULKER_TRANSLATION = Arrays.<Object>asList(0.5, 1.4995, 0.5);
    private static final List<Object> BANNER_SCALE = Arrays.<Object>asList(0.6666667, -0.6666667, -0.6666667);

    private SpecialItemTransforms() {
    }

    /** 仅在向上进入 83.0 时对已经投影的来源资源执行，不改几何模型的 display。 */
    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!ITEM_DEFINITION.matcher(file).matches()) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "83.0 special item models");
            if (migrate(workspace, file, JsonAccess.object(root, "model"))) {
                workspace.writeText(file, Json.write(root) + "\n");
            }
        }
    }

    private static boolean migrate(UpgradeWorkspace workspace, String file, Map<String, Object> model) {
        Deque<Frame> pending = new ArrayDeque<Frame>();
        push(pending, model, false);
        boolean changed = false;
        while (!pending.isEmpty()) {
            Frame frame = pending.pop();
            Map<String, Object> node = frame.model;
            boolean hasTransformation = frame.ancestorHasTransformation || node.containsKey(TRANSFORMATION);
            String type = vanillaPath(node, "type");
            switch (type) {
                case "special":
                    changed |= migrateLeaf(workspace, file, node, hasTransformation);
                    break;
                case "condition":
                    push(pending, JsonAccess.object(node, "on_true"), hasTransformation);
                    push(pending, JsonAccess.object(node, "on_false"), hasTransformation);
                    break;
                case "select":
                case "range_dispatch":
                    push(pending, JsonAccess.object(node, "fallback"), hasTransformation);
                    List<Object> entries = JsonAccess.array(node, "select".equals(type) ? "cases" : "entries");
                    if (entries != null) {
                        for (Object entry : entries) {
                            push(pending, JsonAccess.object(JsonAccess.object(entry), "model"), hasTransformation);
                        }
                    }
                    break;
                case "composite":
                    List<Object> children = JsonAccess.array(node, "models");
                    if (children != null) {
                        for (Object child : children) {
                            push(pending, JsonAccess.object(child), hasTransformation);
                        }
                    }
                    break;
                default:
                    // 不走进 mod 节点、属性、tint 或 special 渲染器自己的参数。
                    break;
            }
        }
        return changed;
    }

    private static boolean migrateLeaf(UpgradeWorkspace workspace, String file, Map<String, Object> node,
            boolean hasTransformation) {
        Map<String, Object> renderer = JsonAccess.object(node, "model");
        String type = vanillaPath(renderer, "type");
        if (type == null) {
            return false;
        }
        switch (type) {
            case "bed":
                return migrateBed(workspace, file, node, renderer, hasTransformation);
            case "shield":
            case "trident":
            case "conduit":
                if (hasTransformation) {
                    // 不能判断是目标姿态还是其他用途；绝不叠加或替换作者提供的字段。
                    return false;
                }
                if (node.size() == 3 && renderer.size() == 1 && MigrationTables.resourceId(node.get("base"))) {
                    node.put(TRANSFORMATION, "conduit".equals(type)
                            ? pose(NO_ROTATION, UNIT_SCALE, HALF)
                            : pose(NO_ROTATION, MIRROR_Y_Z, ZERO));
                    return true;
                }
                warn(workspace, file, type, "leaf does not match a verified legacy schema");
                return false;
            case "shulker_box":
                return migrateShulkerBox(workspace, file, node, renderer, hasTransformation);
            case "banner":
                return addPose(node, hasTransformation, pose(NO_ROTATION, BANNER_SCALE, Arrays.<Object>asList(0.5, 0.0, 0.5)));
            case "head":
            case "player_head":
                return addPose(node, hasTransformation, pose(FLIP_X_ROTATION, UNIT_SCALE, Arrays.<Object>asList(0.5, 0.0, 0.5)));
            case "copper_golem_statue":
                // 原版只给 standing（select 的 fallback）加变换，其它姿态的模型已按无变换重新调整。
                if (isStandingStatue(renderer)) {
                    return addPose(node, hasTransformation, pose(NO_ROTATION, MIRROR_Y_Z, Arrays.<Object>asList(0.5, 1.5, 0.5)));
                }
                return false;
            case "standing_sign":
            case "hanging_sign":
                // 被删的姿态只在 getExtents 里，物品渲染不变；attachment 只用于选模型层。
                return false;
            default:
                // chest / decorated_pot 不需要凭空加入变换；其他 ID 不推测兼容性。
                return false;
        }
    }

    private static boolean migrateBed(UpgradeWorkspace workspace, String file, Map<String, Object> node,
            Map<String, Object> renderer, boolean hasTransformation) {
        if (renderer.containsKey("part")) {
            return false;
        }
        Object base = node.get("base");
        Object texture = renderer.get("texture");
        if (hasTransformation || node.size() != 3 || renderer.size() != 2
                || !MigrationTables.resourceId(base) || !(texture instanceof String)) {
            renderer.put("part", "head");
            warn(workspace, file, "bed", "could not split into head/foot leaves; wrote part=head so the model loads, only one half renders");
            return true;
        }
        node.clear();
        node.put("type", "minecraft:composite");
        List<Object> models = new ArrayList<Object>();
        models.add(bedLeaf(base, "head", texture, BED_HEAD));
        models.add(bedLeaf(base, "foot", texture, BED_FOOT));
        node.put("models", models);
        return true;
    }

    private static boolean migrateShulkerBox(UpgradeWorkspace workspace, String file, Map<String, Object> node,
            Map<String, Object> renderer, boolean hasTransformation) {
        if (hasTransformation) {
            return false;
        }
        Object orientation = renderer.get("orientation");
        if (orientation != null && !"up".equals(orientation)) {
            // 只核实了 up（原版物品模型唯一使用的方向）；不删作者字段，留给人工核对。
            warn(workspace, file, "shulker_box", "cannot verify the transformation of orientation " + orientation
                    + "; the target ignores the field, the box may render upright");
            return false;
        }
        renderer.remove("orientation");
        node.put(TRANSFORMATION, pose(FLIP_X_ROTATION, SHULKER_SCALE, SHULKER_TRANSLATION));
        return true;
    }

    private static boolean addPose(Map<String, Object> node, boolean hasTransformation, Map<String, Object> pose) {
        if (hasTransformation) {
            return false;
        }
        node.put(TRANSFORMATION, pose);
        return true;
    }

    private static Map<String, Object> bedLeaf(Object base, String part, Object texture, List<Object> translation) {
        Map<String, Object> leaf = new LinkedHashMap<String, Object>();
        leaf.put("type", "minecraft:special");
        leaf.put("base", base);
        Map<String, Object> model = new LinkedHashMap<String, Object>();
        model.put("type", "minecraft:bed");
        model.put("part", part);
        model.put("texture", texture);
        leaf.put("model", model);
        leaf.put(TRANSFORMATION, pose(BED_ROTATION, BED_SCALE, translation));
        return leaf;
    }

    private static Map<String, Object> pose(List<Object> leftRotation, List<Object> scale, List<Object> translation) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("left_rotation", leftRotation);
        result.put("right_rotation", NO_ROTATION);
        result.put("scale", scale);
        result.put("translation", translation);
        return result;
    }

    private static boolean isStandingStatue(Map<String, Object> renderer) {
        String pose = JsonAccess.string(renderer, "pose", "");
        return pose.isEmpty() || "standing".equals(pose);
    }

    private static String vanillaPath(Map<String, Object> node, String key) {
        String id = JsonAccess.string(node, key, "");
        return id.startsWith("minecraft:") ? id.substring(10) : id.indexOf(':') < 0 ? id : "";
    }

    private static void warn(UpgradeWorkspace workspace, String file, String renderer, String reason) {
        workspace.warn("83.0: retained special item renderer minecraft:" + renderer + " in " + file + "; " + reason + ".");
    }

    private static void push(Deque<Frame> pending, Map<String, Object> model, boolean ancestorHasTransformation) {
        if (model != null) {
            pending.push(new Frame(model, ancestorHasTransformation));
        }
    }

    private static final class Frame {
        private final Map<String, Object> model;
        private final boolean ancestorHasTransformation;

        private Frame(Map<String, Object> model, boolean ancestorHasTransformation) {
            this.model = model;
            this.ancestorHasTransformation = ancestorHasTransformation;
        }
    }
}
