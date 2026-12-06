package top.syshub.viarp.convert.intermediate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

/**
 * 迁移后处理链 JSON：52 起 pass 由 program 改为独立的 vertex_shader/fragment_shader、uniform 补 type；
 * 57 起 uniform 改为按 UBO 块分组的对象。52 同时清理已无消费者的 shader 程序 JSON。
 * 不改 shader 源文件。
 */
final class PostEffectUpgrades {

    private static final String ASSETS = "assets/minecraft/";
    private static final String SHADERS = ASSETS + "shaders/";
    private static final String EFFECTS = ASSETS + "post_effect/";

    /* ---------------- 57 ---------------- */

    /** 57 的 pass 按 (vertex_shader, fragment_shader) 对齐；uniform 按着色器里的 std140 UBO 块分组，
     *  同一 pass 可以同时写多个块（如 spider 的 RotScaleConfig + SpiderConfig）。 */
    private static final Map<String, PassRule> PASSES_57 = passes57();

    /* ---------------- 52 ---------------- */

    /** 52 已不再由原版 shader 消费的 uniform：包内声明时丢弃，而不是把无效值写进新 pass。 */
    private static final Set<String> REMOVED_UNIFORMS = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("Gray", "Offset", "ColorScale", "Saturation")));

    /** 由管线提供的 uniform，不能从旧 program 复制；旧 program 里它们是默认值，新管线会自行设置。 */
    private static final Set<String> PIPELINE_UNIFORMS = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("ProjMat", "InSize", "OutSize")));

    private static final Map<String, Program> PROGRAMS = programs();

    private PostEffectUpgrades() {
    }

    static void apply(PackFormat entered, UpgradeWorkspace workspace) throws IOException {
        int boundary = entered.major();
        if (entered.minor() != 0 || (boundary != 52 && boundary != 57)) {
            return;
        }
        List<String> effects = new ArrayList<String>();
        Set<String> packed = new HashSet<String>();
        for (String file : workspace.files()) {
            packed.add(file.toLowerCase(Locale.ROOT));
            if (file.matches("assets/[^/]+/post_effect/.+\\.json")) {
                effects.add(file);
            }
        }
        if (effects.isEmpty()) {
            return;
        }
        String context = "Format " + boundary + " post effect";
        boolean filtered = false;
        if (workspace.hasFile("pack.mcmeta")) {
            Map<String, Object> metadata = workspace.readObject("pack.mcmeta", context);
            filtered = metadata == null || metadata.containsKey("filter");
        }
        for (String file : effects) {
            if (boundary == 52) {
                migrate52File(file, filtered, packed, workspace);
            } else {
                migrate57File(file, filtered, packed, workspace);
            }
        }
    }

    /** 52 起 shaders/core 与 shaders/post 下的程序 JSON 无人读取；只清理原版命名空间。 */
    static void removeDeadPrograms(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if ((file.startsWith(SHADERS + "core/") || file.startsWith(SHADERS + "post/"))
                    && file.endsWith(".json")) {
                workspace.warnFormat(52, file,
                        "shader program JSON has no consumer in the 52 rendering pipeline; removed dead file");
                workspace.deleteFile(file);
            }
        }
    }

    /* ---------------- 52：post_effect pass 迁移 ---------------- */

    private static void migrate52File(String file, boolean filtered, Set<String> packed, UpgradeWorkspace workspace)
            throws IOException {
        String context = "Format 52 post effect";
        try {
            Map<String, Object> effect = workspace.readObject(file, context);
            if (effect == null) {
                return;
            }
            List<Object> passes = JsonAccess.array(effect, "passes");
            if (passes == null && effect.containsKey("passes")) {
                throw new UnsupportedEffect("invalid passes");
            }
            if (!needsMigration52(passes)) {
                return;
            }
            if (filtered) {
                throw new UnsupportedEffect("pack filter or unreadable metadata prevents establishing shader fallback");
            }
            migrate52(effect, file, passes, packed, workspace);
            workspace.writeText(file, Json.write(effect) + "\n");
        } catch (UnsupportedEffect e) {
            workspace.deleteFile(file);
            workspace.warn(context + " [" + file + "] " + e.getMessage()
                    + "; the legacy pass structure cannot be consumed by the new pipeline, so the file was removed and the vanilla chain applies");
        }
    }

    private static boolean needsMigration52(List<Object> passes) throws UnsupportedEffect {
        boolean legacy = false;
        if (passes != null) {
            for (Object value : passes) {
                Map<String, Object> pass = asObject(value);
                if (pass == null) {
                    throw new UnsupportedEffect("invalid pass");
                }
                legacy |= pass.containsKey("program");
            }
        }
        return legacy;
    }

    private static void migrate52(Map<String, Object> effect, String file, List<Object> passes,
            Set<String> packed, UpgradeWorkspace workspace) throws UnsupportedEffect {
        if (!hasOnly(effect, "targets", "passes")) {
            throw new UnsupportedEffect("unknown effect fields");
        }
        Set<String> declared = new HashSet<String>();
        if (effect.containsKey("targets")) {
            Map<String, Object> targets = JsonAccess.object(effect, "targets");
            if (targets == null) {
                throw new UnsupportedEffect("invalid targets");
            }
            for (Map.Entry<String, Object> entry : targets.entrySet()) {
                String id = targetId(entry.getKey());
                Map<String, Object> definition = asObject(entry.getValue());
                if (id.isEmpty() || !declared.add(id) || definition == null || !definition.isEmpty()) {
                    throw new UnsupportedEffect("only distinct empty fullscreen targets are verified");
                }
            }
        }
        if (passes == null || passes.isEmpty()) {
            throw new UnsupportedEffect("no passes");
        }
        Set<String> ready = new HashSet<String>();
        String lastOutput = null;
        for (Object value : passes) {
            Map<String, Object> pass = asObject(value);
            if (pass == null || !hasOnly(pass, "program", "inputs", "output", "uniforms")) {
                throw new UnsupportedEffect("unverified shader pair or mixed pass schema");
            }
            String programId = normalize(JsonAccess.string(pass, "program", ""));
            Program program = PROGRAMS.get(programId);
            if (program == null) {
                throw new UnsupportedEffect("unknown shader program " + programId);
            }
            String output = targetId(JsonAccess.string(pass, "output", ""));
            if (output.isEmpty()) {
                throw new UnsupportedEffect("invalid output target");
            }
            List<Object> inputs = JsonAccess.array(pass, "inputs");
            if (inputs == null) {
                throw new UnsupportedEffect("missing inputs");
            }
            Set<String> samplers = new HashSet<String>();
            for (Object inputValue : inputs) {
                Map<String, Object> input = asObject(inputValue);
                if (input == null || !hasOnly(input, "sampler_name", "target", "bilinear", "use_depth_buffer")) {
                    throw new UnsupportedEffect("invalid input");
                }
                String sampler = JsonAccess.string(input, "sampler_name", "");
                String target = targetId(JsonAccess.string(input, "target", ""));
                if (sampler.isEmpty() || !samplers.add(sampler) || target.isEmpty()
                        || (declared.contains(target) && !ready.contains(target))
                        || target.equals(output)
                        || (input.containsKey("bilinear") && !(input.get("bilinear") instanceof Boolean))
                        || (input.containsKey("use_depth_buffer")
                                && !Boolean.FALSE.equals(input.get("use_depth_buffer")))) {
                    throw new UnsupportedEffect(
                            "only a closed target graph with already written inputs is verified");
                }
            }
            if (declared.contains(output)) {
                ready.add(output);
            }
            if (overridden(packed, SHADERS + resourcePath(program.vertex) + ".vsh")
                    || overridden(packed, SHADERS + resourcePath(program.fragment) + ".fsh")
                    || overridden(packed, SHADERS + resourcePath(programId) + ".json")) {
                throw new UnsupportedEffect("uses a pack-supplied shader or program");
            }
            rewrite52Uniforms(pass, program, programId, file, workspace);
            pass.remove("program");
            pass.put("vertex_shader", program.vertex);
            pass.put("fragment_shader", program.fragment);
            lastOutput = output;
        }
        if (declared.contains(lastOutput)) {
            throw new UnsupportedEffect("the last pass must write a vanilla external target");
        }
    }

    private static void rewrite52Uniforms(Map<String, Object> pass, Program program, String programId,
            String file, UpgradeWorkspace workspace) throws UnsupportedEffect {
        List<Object> entries = JsonAccess.array(pass, "uniforms");
        Map<String, List<Object>> declared = new LinkedHashMap<String, List<Object>>();
        double multiplier = 1.0;
        if (entries != null) {
            for (Object entryValue : entries) {
                Map<String, Object> entry = asObject(entryValue);
                if (entry == null || !hasOnly(entry, "name", "values", "RadiusMultiplier")) {
                    throw new UnsupportedEffect("unknown or mixed uniform fields");
                }
                String name = JsonAccess.string(entry, "name", "");
                if (entry.containsKey("RadiusMultiplier")) {
                    Object value = entry.get("RadiusMultiplier");
                    if (!"minecraft:post/box_blur".equals(programId) || !(value instanceof Number)
                            || !Float.isFinite(((Number) value).floatValue())) {
                        throw new UnsupportedEffect("invalid RadiusMultiplier");
                    }
                    multiplier *= ((Number) value).doubleValue();
                }
                ProgramSlot slot = program.slot(name);
                if (slot == null) {
                    if (REMOVED_UNIFORMS.contains(name)) {
                        workspace.warnFormat(52, file,
                                "uniform " + name + " has no consumer in the 52 shader; dropped");
                        continue;
                    }
                    throw new UnsupportedEffect("unknown uniform " + name);
                }
                List<Object> values = JsonAccess.array(entry, "values");
                if (!validValues(values, slot.width) || declared.put(name, values) != null) {
                    throw new UnsupportedEffect("unverified, duplicate or incorrectly sized uniform");
                }
            }
        }
        List<Object> result = new ArrayList<Object>();
        for (ProgramSlot slot : program.slots) {
            List<Object> values = declared.get(slot.name);
            if (values == null && slot.defaultValue != null) {
                values = new ArrayList<Object>(slot.defaultValue);
            }
            if (values == null) {
                throw new UnsupportedEffect("missing explicit value for uniform " + slot.name);
            }
            if ("Radius".equals(slot.name) && multiplier != 1.0) {
                values = scaled(values, multiplier);
            }
            Map<String, Object> uniform = new LinkedHashMap<String, Object>();
            uniform.put("name", slot.name);
            uniform.put("type", slot.type);
            uniform.put("values", values);
            result.add(uniform);
        }
        if (!result.isEmpty() || pass.containsKey("uniforms")) {
            pass.put("uniforms", result);
        }
    }

    private static List<Object> scaled(List<Object> values, double multiplier) {
        List<Object> result = new ArrayList<Object>();
        for (Object value : values) {
            result.add(Float.valueOf(((Number) value).floatValue() * (float) multiplier));
        }
        return result;
    }

    private static String normalize(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }

    private static String resourcePath(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }

    private static Map<String, Program> programs() {
        Map<String, Program> programs = new LinkedHashMap<String, Program>();
        programs.put("minecraft:post/blit", new Program("minecraft:post/blit", "minecraft:post/blit",
                Collections.<String>emptySet(), slot("ColorModulate", 4, 1, 1, 1, 1)));
        programs.put("minecraft:post/invert", new Program("minecraft:post/blit", "minecraft:post/invert",
                Collections.<String>emptySet(), slot("InverseAmount", 1, 0)));
        programs.put("minecraft:post/box_blur", new Program("minecraft:post/blur", "minecraft:post/box_blur",
                Collections.<String>emptySet(), slot("BlurDir", 2, 1, 1), slot("Radius", 1, 5)));
        programs.put("minecraft:post/entity_outline", new Program("minecraft:post/sobel",
                "minecraft:post/entity_sobel", Collections.<String>emptySet()));
        programs.put("minecraft:post/entity_outline_box_blur", new Program("minecraft:post/blur",
                "minecraft:post/entity_outline_box_blur", Collections.<String>emptySet(),
                slot("BlurDir", 2, 1, 1)));
        programs.put("minecraft:post/spider", new Program("minecraft:post/rotscale",
                "minecraft:post/spiderclip", Collections.<String>emptySet(), slot("InScale", 2, 1, 1),
                slot("InOffset", 2, 0, 0), slot("InRotation", 1, 0), slot("Scissor", 4, 0, 0, 1, 1),
                slot("Vignette", 4, 0, 0, 1, 1)));
        programs.put("minecraft:post/color_convolve", new Program("minecraft:post/sobel",
                "minecraft:post/color_convolve", Collections.<String>emptySet(),
                slot("RedMatrix", 3, 1, 0, 0), slot("GreenMatrix", 3, 0, 1, 0),
                slot("BlueMatrix", 3, 0, 0, 1)));
        programs.put("minecraft:post/bits", new Program("minecraft:post/sobel", "minecraft:post/bits",
                Collections.<String>emptySet(), slot("Resolution", 1, 4), slot("MosaicSize", 1, 8)));
        programs.put("minecraft:post/transparency", new Program("minecraft:post/screenquad",
                "minecraft:post/transparency", Collections.<String>emptySet()));
        return Collections.unmodifiableMap(programs);
    }

    private static ProgramSlot slot(String name, int width, Integer... defaultValue) {
        return new ProgramSlot(name, width, defaultValue);
    }

    private static final class Program {
        final String vertex;
        final String fragment;
        final Set<String> dropped;
        final ProgramSlot[] slots;

        Program(String vertex, String fragment, Set<String> dropped, ProgramSlot... slots) {
            this.vertex = vertex;
            this.fragment = fragment;
            this.dropped = dropped;
            this.slots = slots;
        }

        ProgramSlot slot(String name) {
            for (ProgramSlot slot : slots) {
                if (slot.name.equals(name)) {
                    return slot;
                }
            }
            return null;
        }
    }

    private static final class ProgramSlot {
        final String name;
        final String type;
        final int width;
        final List<?> defaultValue;

        ProgramSlot(String name, int width, Integer... defaultValue) {
            this.name = name;
            this.width = width;
            this.type = width == 1 ? "float" : "vec" + width;
            this.defaultValue = defaultValue.length == 0 ? null : Arrays.<Object>asList(defaultValue);
        }
    }

    /* ---------------- 57：uniform 改为按 program 分组的对象 ---------------- */

    private static void migrate57File(String file, boolean filtered, Set<String> packed, UpgradeWorkspace workspace)
            throws IOException {
        String context = "Format 57 post effect";
        try {
            Map<String, Object> effect = workspace.readObject(file, context);
            if (effect == null) {
                return;
            }
            List<Object> passes = JsonAccess.array(effect, "passes");
            if (passes == null && effect.containsKey("passes")) {
                throw new UnsupportedEffect("invalid passes");
            }
            if (!needsMigration57(passes)) {
                return;
            }
            if (filtered) {
                throw new UnsupportedEffect("pack filter or unreadable metadata prevents establishing shader fallback");
            }
            migrate57(effect, file, passes, packed, workspace);
            workspace.writeText(file, Json.write(effect) + "\n");
        } catch (UnsupportedEffect e) {
            workspace.deleteFile(file);
            workspace.warn(context + " [" + file + "] " + e.getMessage()
                    + "; the legacy pass structure cannot be consumed by the new pipeline, so the file was removed and the vanilla chain applies");
        }
    }

    private static boolean needsMigration57(List<Object> passes) throws UnsupportedEffect {
        boolean legacy = false;
        if (passes != null) {
            for (Object value : passes) {
                Map<String, Object> pass = asObject(value);
                if (pass == null) {
                    throw new UnsupportedEffect("invalid pass");
                }
                legacy |= pass.containsKey("program") || pass.get("uniforms") instanceof List;
                if (pass.containsKey("uniforms") && !(pass.get("uniforms") instanceof List)
                        && !(pass.get("uniforms") instanceof Map)) {
                    throw new UnsupportedEffect("invalid uniforms");
                }
            }
        }
        return legacy;
    }

    private static void migrate57(Map<String, Object> effect, String file, List<Object> passes,
            Set<String> packed, UpgradeWorkspace workspace) throws UnsupportedEffect {
        if (!hasOnly(effect, "targets", "passes")) {
            throw new UnsupportedEffect("unknown effect fields");
        }
        Set<String> internal = new HashSet<String>();
        if (effect.containsKey("targets")) {
            Map<String, Object> targets = JsonAccess.object(effect, "targets");
            if (targets == null) {
                throw new UnsupportedEffect("invalid targets");
            }
            for (Map.Entry<String, Object> entry : targets.entrySet()) {
                String id = targetId(entry.getKey());
                if (id.isEmpty() || "minecraft:main".equals(id) || !internal.add(id)
                        || !validTarget57(asObject(entry.getValue()))) {
                    throw new UnsupportedEffect("only distinct internal targets are verified");
                }
            }
        }
        if (passes == null || passes.isEmpty()) {
            throw new UnsupportedEffect("no passes");
        }
        Set<String> ready = new HashSet<String>();
        Set<String> defaulted = new LinkedHashSet<String>();
        String output = "";
        for (Object value : passes) {
            Map<String, Object> pass = asObject(value);
            if (pass == null) {
                throw new UnsupportedEffect("invalid pass");
            }
            PassRule rule = findRule57(pass);
            output = targetId(JsonAccess.string(pass, "output", ""));
            if (output.isEmpty() || !validInputs57(pass, internal, ready, output)) {
                throw new UnsupportedEffect("only a closed target graph with already written inputs is verified");
            }
            ready.add(output);
            if (overridden(packed, SHADERS + "post/" + rule.vertex + ".vsh")
                    || overridden(packed, SHADERS + "post/" + rule.fragment + ".fsh")
                    || overridden(packed, SHADERS + "include/projection.glsl")) {
                throw new UnsupportedEffect("uses a pack-supplied shader, program or include");
            }
            rewritePass57(pass, rule, defaulted);
        }
        if (internal.contains(output)) {
            throw new UnsupportedEffect("the last pass must write a vanilla external target");
        }
        if (!defaulted.isEmpty()) {
            workspace.warnFormat(57, file,
                    "uniform(s) without a value used the shader default 0: " + defaulted);
        }
    }

    private static PassRule findRule57(Map<String, Object> pass) throws UnsupportedEffect {
        if (hasOnly(pass, "vertex_shader", "fragment_shader", "inputs", "output", "uniforms")) {
            String vertex = postPath(JsonAccess.string(pass, "vertex_shader", ""));
            String fragment = postPath(JsonAccess.string(pass, "fragment_shader", ""));
            PassRule rule = vertex.isEmpty() || fragment.isEmpty() ? null : PASSES_57.get(vertex + "|" + fragment);
            if (rule != null) {
                return rule;
            }
        }
        throw new UnsupportedEffect("unverified shader pair or mixed pass schema");
    }

    /** 只认原版命名空间的 post 程序：其他命名空间里的同名文件不是原版着色器。 */
    private static String postPath(String id) {
        int colon = id.indexOf(':');
        if (colon >= 0 && !"minecraft".equals(id.substring(0, colon))) {
            return "";
        }
        String path = colon < 0 ? id : id.substring(colon + 1);
        return path.startsWith("post/") ? path.substring("post/".length()) : "";
    }

    private static boolean validInputs57(Map<String, Object> pass, Set<String> internal, Set<String> ready,
            String output) {
        List<Object> inputs = JsonAccess.array(pass, "inputs");
        if (inputs == null) {
            return false;
        }
        Set<String> samplers = new HashSet<String>();
        for (Object value : inputs) {
            Map<String, Object> input = asObject(value);
            if (input == null || !hasOnly(input, "sampler_name", "target", "bilinear", "use_depth_buffer")) {
                return false;
            }
            String sampler = JsonAccess.string(input, "sampler_name", "");
            String target = targetId(JsonAccess.string(input, "target", ""));
            if (sampler.isEmpty() || !samplers.add(sampler) || target.isEmpty() || target.equals(output)
                    || (internal.contains(target) && !ready.contains(target))
                    || (input.containsKey("bilinear") && !(input.get("bilinear") instanceof Boolean))
                    || (input.containsKey("use_depth_buffer")
                            && !(input.get("use_depth_buffer") instanceof Boolean))) {
                return false;
            }
        }
        return true;
    }

    private static void rewritePass57(Map<String, Object> pass, PassRule rule, Set<String> defaulted)
            throws UnsupportedEffect {
        List<Object> overrides = JsonAccess.array(pass, "uniforms");
        if (overrides == null && pass.containsKey("uniforms")) {
            throw new UnsupportedEffect("mixed or invalid uniform schema");
        }
        Set<String> seen = new HashSet<String>();
        Map<String, List<Object>> declared = new LinkedHashMap<String, List<Object>>();
        if (overrides != null) {
            for (Object entry : overrides) {
                Map<String, Object> uniform = asObject(entry);
                if (uniform == null || !hasOnly(uniform, "name", "type", "values")) {
                    throw new UnsupportedEffect("unknown or mixed uniform fields");
                }
                String name = JsonAccess.string(uniform, "name", "");
                Slot slot = rule.slot(name);
                List<Object> values = JsonAccess.array(uniform, "values");
                if (slot == null || !seen.add(name) || (values != null && !validValues(values, slot.width))
                        || !slot.type.equals(uniform.get("type"))) {
                    throw new UnsupportedEffect("unverified, duplicate or incorrectly typed uniform");
                }
                if (values == null) {
                    defaulted.add(name);
                }
                declared.put(name, values);
            }
        }
        Map<String, List<Object>> blocks = new LinkedHashMap<String, List<Object>>();
        for (BlockRule block : rule.blocks) {
            List<Object> entries = new ArrayList<Object>();
            boolean declaredInBlock = false;
            for (Slot slot : block.slots) {
                declaredInBlock |= seen.contains(slot.name);
                List<Object> values = declared.get(slot.name);
                if (values == null) {
                    values = new ArrayList<Object>();
                    for (int i = 0; i < slot.width; i++) {
                        values.add(Float.valueOf(0.0F));
                    }
                }
                Map<String, Object> uniform = new LinkedHashMap<String, Object>();
                uniform.put("name", slot.name);
                uniform.put("type", slot.type);
                uniform.put("value", slot.width == 1 ? values.get(0) : values);
                entries.add(uniform);
            }
            // 只写旧文件真正声明过的块：没声明的块不绑定，GL 默认值本来就是 0。
            if (declaredInBlock) {
                blocks.put(block.name, entries);
            }
        }
        if (!blocks.isEmpty()) {
            pass.put("uniforms", blocks);
        } else if (pass.containsKey("uniforms")) {
            pass.remove("uniforms");
        }
    }

    /** 原版 post 程序 → 它经 UBO 绑定共享的 uniform 块与成员顺序；来自 57 客户端 assets。 */
    private static Map<String, PassRule> passes57() {
        Map<String, PassRule> rules = new LinkedHashMap<String, PassRule>();
        rule(rules, "blur", "box_blur", block("BlurConfig", field("BlurDir", 2), field("Radius", 1)));
        rule(rules, "sobel", "color_convolve",
                block("ColorConfig", field("RedMatrix", 3), field("GreenMatrix", 3), field("BlueMatrix", 3)));
        rule(rules, "sobel", "bits", block("BitsConfig", field("Resolution", 1), field("MosaicSize", 1)));
        rule(rules, "sobel", "entity_sobel");
        rule(rules, "blur", "entity_outline_box_blur",
                block("BlurConfig", field("BlurDir", 2), field("Radius", 1)));
        rule(rules, "blit", "blit", block("BlitConfig", field("ColorModulate", 4)));
        rule(rules, "blit", "invert", block("InvertConfig", field("InverseAmount", 1)));
        rule(rules, "rotscale", "spiderclip",
                block("RotScaleConfig", field("InScale", 2), field("InOffset", 2), field("InRotation", 1)),
                block("SpiderConfig", field("Scissor", 4), field("Vignette", 4)));
        rule(rules, "screenquad", "transparency");
        return Collections.unmodifiableMap(rules);
    }

    private static void rule(Map<String, PassRule> rules, String vertex, String fragment, BlockRule... blocks) {
        rules.put(vertex + "|" + fragment, new PassRule(vertex, fragment, blocks));
    }

    private static BlockRule block(String name, Slot... slots) {
        return new BlockRule(name, slots);
    }

    private static Slot field(String name, int width) {
        return new Slot(name, width);
    }

    /** 56 的 InternalTarget 尺寸字段可选；57 也只接受 width/height 两个正整数声明。 */
    private static boolean validTarget57(Map<String, Object> definition) {
        if (definition == null) {
            return false;
        }
        for (Map.Entry<String, Object> entry : definition.entrySet()) {
            if (!"width".equals(entry.getKey()) && !"height".equals(entry.getKey())) {
                return false;
            }
            if (!(entry.getValue() instanceof Number)) {
                return false;
            }
            double size = ((Number) entry.getValue()).doubleValue();
            if (!(size >= 1) || size != Math.rint(size)) {
                return false;
            }
        }
        return true;
    }

    /* ---------------- 共用 ---------------- */

    private static boolean validValues(List<Object> values, int count) {
        if (values == null || values.size() != count) {
            return false;
        }
        for (Object value : values) {
            if (!(value instanceof Number) || !Float.isFinite(((Number) value).floatValue())) {
                return false;
            }
        }
        return true;
    }

    private static String targetId(String value) {
        if (!value.matches("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+")) {
            return "";
        }
        return value.indexOf(':') >= 0 ? value : "minecraft:" + value;
    }

    private static boolean overridden(Set<String> packed, String path) {
        return packed.contains(path) || packed.contains(path + ".mcmeta");
    }

    private static boolean hasOnly(Map<String, Object> object, String... keys) {
        return object != null && Arrays.asList(keys).containsAll(object.keySet());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    /** 一个 pass 的着色器对及其 uniform 块布局。 */
    private static final class PassRule {
        final String vertex;
        final String fragment;
        final BlockRule[] blocks;

        PassRule(String vertex, String fragment, BlockRule... blocks) {
            this.vertex = vertex;
            this.fragment = fragment;
            this.blocks = blocks;
        }

        Slot slot(String name) {
            for (BlockRule block : blocks) {
                Slot slot = block.slot(name);
                if (slot != null) {
                    return slot;
                }
            }
            return null;
        }
    }

    private static final class BlockRule {
        final String name;
        final Slot[] slots;

        BlockRule(String name, Slot... slots) {
            this.name = name;
            this.slots = slots;
        }

        Slot slot(String name) {
            for (Slot slot : slots) {
                if (slot.name.equals(name)) {
                    return slot;
                }
            }
            return null;
        }
    }

    private static final class Slot {
        final String name;
        final int width;
        final String type;

        Slot(String name, int width) {
            this.name = name;
            this.width = width;
            this.type = width == 1 ? "float" : "vec" + width;
        }
    }

    private static final class UnsupportedEffect extends Exception {
        UnsupportedEffect(String message) {
            super(message);
        }
    }
}
