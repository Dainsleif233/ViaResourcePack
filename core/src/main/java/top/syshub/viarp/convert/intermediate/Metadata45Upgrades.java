package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 格式 44 → 45 的 .mcmeta 元数据：24w46a 把 section 解析换成严格 Codec，解析错误不再被吞掉。
 *  24w45a 里 animation/villager 的坏字段只让该 section 作废、贴图照常加载；24w46a 里同样的字节会让
 *  普通贴图的整次资源重载失败（TextureContents.load 不再捕获异常），图集精灵则直接变 missing。
 *  这里把 section 修成新 codec 能接受的形状：能修就修（-1 是旧的 unknown 哨兵、未知 hat 旧行为就是
 *  none、非法帧元素旧实现本来就跳过），修不了就删字段回默认值。元数据 section 的解析与命名空间无关
 *  （任何命名空间的 .mcmeta 都走同一套 codec），因此扫描全部命名空间。 */
final class Metadata45Upgrades {

    private static final int FORMAT = 45;
    private static final String ANIMATION = "animation";
    private static final String VILLAGER = "villager";
    private static final String HAT = "hat";
    private static final List<String> HATS = Arrays.asList("none", "partial", "full");

    private Metadata45Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (file.startsWith("assets/") && file.endsWith(".mcmeta")) {
                migrate(workspace, file);
            }
        }
    }

    private static void migrate(UpgradeWorkspace workspace, String file) throws IOException {
        Map<String, Object> root = workspace.readObject(file, "Format " + FORMAT);
        if (root == null) {
            return;
        }
        List<String> changes = new ArrayList<String>();
        Object animation = root.get(ANIMATION);
        if (animation instanceof Map) {
            sanitizeAnimation(JsonAccess.object(animation), changes);
        } else if (root.containsKey(ANIMATION)) {
            root.remove(ANIMATION);
            changes.add("removed a non-object animation section");
        }
        Object villager = root.get(VILLAGER);
        if (villager instanceof Map) {
            sanitizeVillager(JsonAccess.object(villager), changes);
        } else if (root.containsKey(VILLAGER)) {
            root.remove(VILLAGER);
            changes.add("removed a non-object villager section");
        }
        if (changes.isEmpty()) {
            return;
        }
        workspace.writeText(file, Json.write(root));
        workspace.warnFormat(FORMAT, file, "24w46a parses metadata sections with strict codecs and no longer ignores"
                + " parse errors, which would fail the whole resource reload; adjusted the metadata: "
                + String.join("; ", changes));
    }

    private static void sanitizeAnimation(Map<String, Object> animation, List<String> changes) {
        dropUnlessPositiveInt(animation, "width", changes);
        dropUnlessPositiveInt(animation, "height", changes);
        dropUnlessPositiveInt(animation, "frametime", changes);
        if (animation.containsKey("interpolate") && !(animation.get("interpolate") instanceof Boolean)) {
            animation.remove("interpolate");
            changes.add("removed a non-boolean animation.interpolate");
        }
        if (!animation.containsKey("frames")) {
            return;
        }
        Object frames = animation.get("frames");
        if (!(frames instanceof List)) {
            animation.remove("frames");
            changes.add("removed a non-array animation.frames");
            return;
        }
        List<Object> kept = new ArrayList<Object>();
        int dropped = 0;
        for (Object element : (List<?>) frames) {
            Object frame = sanitizeFrame(element);
            if (frame == null) {
                dropped++;
            } else {
                kept.add(frame);
            }
        }
        if (dropped > 0) {
            animation.put("frames", kept);
            changes.add("removed " + dropped + " animation frame(s) the codec rejects (null, non-integer or negative index)");
        }
    }

    private static void dropUnlessPositiveInt(Map<String, Object> animation, String field, List<String> changes) {
        if (!animation.containsKey(field)) {
            return;
        }
        Object value = animation.get(field);
        Long positive = positiveInt(value);
        if (positive != null) {
            animation.put(field, positive);
            return;
        }
        animation.remove(field);
        if (value instanceof Number && ((Number) value).longValue() == -1L) {
            changes.add("removed animation." + field + " -1 (the old unknown sentinel, the codec only accepts a positive int)");
        } else {
            changes.add("removed animation." + field + " " + value + " (the codec only accepts a positive int)");
        }
    }

    /** 单个帧元素：整数索引或 {index, time} 对象；新 codec 拒绝的元素返回 null（旧实现本来也跳过或报错）。 */
    private static Object sanitizeFrame(Object element) {
        if (element instanceof Number) {
            return nonNegativeInt(element);
        }
        Map<String, Object> frame = JsonAccess.object(element);
        if (frame == null) {
            return null;
        }
        Long index = nonNegativeInt(frame.get("index"));
        if (index == null) {
            return null;
        }
        Map<String, Object> sanitized = new LinkedHashMap<String, Object>(frame);
        sanitized.put("index", index);
        if (sanitized.containsKey("time")) {
            Long time = positiveInt(sanitized.get("time"));
            if (time == null) {
                sanitized.remove("time");
            } else {
                sanitized.put("time", time);
            }
        }
        return sanitized;
    }

    private static void sanitizeVillager(Map<String, Object> villager, List<String> changes) {
        if (!villager.containsKey(HAT)) {
            return;
        }
        Object hat = villager.get(HAT);
        if (hat instanceof String && HATS.contains(hat)) {
            return;
        }
        villager.put(HAT, "none");
        changes.add("set villager.hat " + hat + " to none (unknown names used to fall back to none, the codec now rejects them)");
    }

    /** 正整数的 JSON 表示（Long 或整数值的 Double），其它一律 null。 */
    private static Long positiveInt(Object value) {
        Long candidate = nonNegativeInt(value);
        if (candidate == null || candidate.longValue() == 0L) {
            return null;
        }
        return candidate;
    }

    private static Long nonNegativeInt(Object value) {
        if (!(value instanceof Number)) {
            return null;
        }
        Number number = (Number) value;
        long candidate = number.longValue();
        if (candidate < 0 || number.doubleValue() != (double) candidate) {
            return null;
        }
        return Long.valueOf(candidate);
    }
}
