package top.syshub.viarp.convert.modern;

import top.syshub.viarp.convert.UpgradeWorkspace;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 93.0 起所有渲染后端都用 ShaderC 编译 GLSL：包含指令从 #moj_import 改为 #include，
 * 且输入输出必须在源码中声明位置。旧包里的着色器按原版 93.0 的接口补全位置；
 * #include 改名、include 中的 #version、内建变量与宏改名是语义等价的纯语法变化，
 * 因此对所有命名空间执行，而位置只对 assets/minecraft 的原版阶段补全。
 * ShaderC 还要求非不透明 uniform 声明在 uniform 块里：原版命名空间里散装的原版 uniform
 * 按 93.0 的 include/UBO 定义迁移，无法归属的旧阶段删除并告警，由原版资源兜底。
 */
final class Shader93Upgrades {
    private static final String MINECRAFT_STAGES = "assets/minecraft/shaders/";
    private static final String EXTENSION = "#extension GL_ARB_separate_shader_objects : require";
    private static final int UNKNOWN_LOCATION = 8;
    private static final Pattern IMPORT = Pattern.compile("^(\\s*)#\\s*moj_import(\\s+.*)$");
    private static final Pattern VERSION = Pattern.compile("^\\s*#\\s*version\\b");
    private static final Pattern DECLARATION = Pattern.compile(
            "^(\\s*)(?:(layout\\s*\\(([^)]*)\\))\\s*)?"
                    + "((?:(?:flat|smooth|noperspective|centroid|sample|invariant)\\s+)*)"
                    + "(in|out)\\s+(\\w+)\\s+(\\w+)\\s*(?:\\[[^\\]]*\\])?\\s*;\\s*$");
    private static final Pattern LOCATION = Pattern.compile("location\\s*=\\s*(\\d+)");
    private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s*[<\"]([^>\"]+)[>\"]");
    private static final Pattern BLOCK_HEADER = Pattern.compile(
            "^\\s*(?:layout\\s*\\([^)]*\\)\\s*)?uniform\\s+(\\w+)\\s*\\{");
    private static final Pattern BARE_UNIFORM = Pattern.compile(
            "^\\s*(?:layout\\s*\\([^)]*\\)\\s*)?uniform\\s+([^;{}]+);\\s*$");
    private static final String CORE_PREFIX = MINECRAFT_STAGES + "core/";
    private static final String INCLUDE_PREFIX = MINECRAFT_STAGES + "include/";
    private static final String POST_PREFIX = MINECRAFT_STAGES + "post/";
    private static final int UNIFORMS_UNCHANGED = 0;
    private static final int UNIFORMS_CHANGED = 1;
    private static final int UNIFORMS_REMOVED = 2;

    /** 93.0 原版把以下块定义在同名 include 里；阶段路径与 UBO 名对应到 include 文件名。 */
    private static final Map<String, String> OWNER_INCLUDES = ownerIncludes();
    private static final Map<String, String> INLINE_BLOCKS = inlineBlocks();
    private static final Map<String, String> UNIFORM_OWNERS = uniformOwners();
    private static final Set<String> CHUNK_SECTION_NAMES = new HashSet<String>(
            Arrays.asList("ChunkVisibility", "TextureSize", "ChunkPosition"));
    private static final Set<String> POST_OWNERS = new HashSet<String>(
            Arrays.asList("SamplerInfo", "BitsConfig", "BlitConfig", "BlurConfig", "ColorConfig",
                    "InvertConfig", "RotScaleConfig", "SpiderConfig"));
    private static final String[] BLOCK_ORDER = {
            "DynamicTransforms", "Projection", "Globals", "Fog", "Lighting", "ChunkSection",
            "SpriteAnimationInfo", "CloudInfo", "LightmapInfo", "SamplerInfo", "BitsConfig",
            "BlitConfig", "BlurConfig", "ColorConfig", "InvertConfig", "RotScaleConfig", "SpiderConfig"
    };

    /** 原版 93.0 每个阶段的接口：路径|in:名字=位置,...|out:名字=位置,...。 */
    private static final String[] VANILLA_INTERFACES = {
            "core/animate_sprite.vsh|out:fAnimationProgress=0,texCoord0=1",
            "core/animate_sprite_blit.fsh|in:texCoord0=1|out:fragColor=0",
            "core/animate_sprite_interpolate.fsh|in:fAnimationProgress=0,texCoord0=1|out:fragColor=0",
            "core/blit_screen.fsh|in:texCoord=0|out:fragColor=0",
            "core/block.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/block.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/clouds.fsh|in:vertexDistance=0,vertexColor=1|out:fragColor=0",
            "core/clouds.vsh|out:vertexDistance=0,vertexColor=1",
            "core/debug_point.vsh|in:Position=0,Color=1,LineWidth=2|out:vertexColor=0",
            "core/entity.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexPerFaceColorBack=2,vertexPerFaceColorFront=3,vertexColor=2,lightMapColor=4,overlayColor=5,texCoord0=6,texCoordGlint=7|out:fragColor=0",
            "core/entity.vsh|in:Position=0,Color=1,UV0=2,UV1=3,UV2=4,Normal=5|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexPerFaceColorBack=2,vertexPerFaceColorFront=3,vertexColor=2,lightMapColor=4,overlayColor=5,texCoord0=6,texCoordGlint=7",
            "core/glint.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2|out:fragColor=0",
            "core/glint.vsh|in:Position=0,UV0=1|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2",
            "core/gui.fsh|in:vertexColor=0|out:fragColor=0",
            "core/gui.vsh|in:Position=0,Color=1|out:vertexColor=0",
            "core/integrate_depth.fsh|in:texCoord=0",
            "core/item.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,lightMapColor=3,overlayColor=4,texCoord0=5,texCoordGlint=6|out:fragColor=0",
            "core/item.vsh|in:Position=0,Color=1,UV0=2,UV1=3,UV2=4,UV3=5,Normal=6|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,lightMapColor=3,overlayColor=4,texCoord0=5,texCoordGlint=6",
            "core/lightmap.fsh|in:texCoord=0|out:fragColor=0",
            "core/oit_composite.fsh|in:texCoord=0|out:fragColor=0",
            "core/oit_depth_bounds_cull.fsh|in:texCoord=0|out:fragColor=0",
            "core/panorama.fsh|in:texCoord0=0|out:fragColor=0",
            "core/panorama.vsh|in:Position=0|out:texCoord0=0",
            "core/particle.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2,vertexColor=3|out:fragColor=0",
            "core/particle.vsh|in:Position=0,UV0=1,Color=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,texCoord0=2,vertexColor=3",
            "core/position.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1|out:fragColor=0",
            "core/position.vsh|in:Position=0|out:sphericalVertexDistance=0,cylindricalVertexDistance=1",
            "core/position_color.fsh|in:vertexColor=0|out:fragColor=0",
            "core/position_color.vsh|in:Position=0,Color=1|out:vertexColor=0",
            "core/position_tex.fsh|in:texCoord0=0|out:fragColor=0",
            "core/position_tex.vsh|in:Position=0,UV0=1|out:texCoord0=0",
            "core/position_tex_color.fsh|in:texCoord0=0,vertexColor=1|out:fragColor=0",
            "core/position_tex_color.vsh|in:Position=0,UV0=1,Color=2|out:texCoord0=0,vertexColor=1",
            "core/rendertype_beacon_beam.fsh|in:vertexColor=0,texCoord0=1|out:fragColor=0",
            "core/rendertype_beacon_beam.vsh|in:Position=0,Color=1,UV0=2|out:vertexColor=0,texCoord0=1",
            "core/rendertype_crumbling.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/rendertype_crumbling.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/rendertype_end_portal.fsh|in:texProj0=0,sphericalVertexDistance=1,cylindricalVertexDistance=2|out:fragColor=0",
            "core/rendertype_end_portal.vsh|in:Position=0|out:texProj0=0,sphericalVertexDistance=1,cylindricalVertexDistance=2",
            "core/rendertype_entity_shadow.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/rendertype_entity_shadow.vsh|in:Position=0,Color=1,UV0=2|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/rendertype_leash.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/rendertype_leash.vsh|in:Position=0,Color=1,UV2=2|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/rendertype_lightning.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/rendertype_lightning.vsh|in:Position=0,Color=1|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/rendertype_lines.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/rendertype_lines.vsh|in:Position=0,Color=1,Normal=2,LineWidth=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/rendertype_outline.fsh|in:vertexColor=0,texCoord0=1|out:fragColor=0",
            "core/rendertype_outline.vsh|in:Position=0,Color=1,UV0=2|out:vertexColor=0,texCoord0=1",
            "core/rendertype_water_mask.fsh|out:fragColor=0",
            "core/rendertype_water_mask.vsh|in:Position=0",
            "core/screenquad.vsh|out:texCoord=0",
            "core/sky.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1|out:fragColor=0",
            "core/sky.vsh|in:Position=0|out:sphericalVertexDistance=0,cylindricalVertexDistance=1",
            "core/stars.fsh|out:fragColor=0",
            "core/stars.vsh|in:Position=0",
            "core/terrain.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/terrain.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/text.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3|out:fragColor=0",
            "core/text.vsh|in:Position=0,Color=1,UV0=2,UV2=3|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2,texCoord0=3",
            "core/text_background.fsh|in:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2|out:fragColor=0",
            "core/text_background.vsh|in:Position=0,Color=1,UV2=2|out:sphericalVertexDistance=0,cylindricalVertexDistance=1,vertexColor=2",
            "core/world_border.fsh|in:texCoord0=0|out:fragColor=0",
            "core/world_border.vsh|in:Position=0,UV0=1|out:texCoord0=0",
            "post/bits.fsh|in:texCoord=0",
            "post/blit.fsh|in:texCoord=0|out:fragColor=0",
            "post/box_blur.fsh|in:texCoord=0|out:fragColor=0",
            "post/color_convolve.fsh|in:texCoord=0|out:fragColor=0",
            "post/entity_outline_box_blur.fsh|in:texCoord=0|out:fragColor=0",
            "post/entity_sobel.fsh|in:texCoord=0|out:fragColor=0",
            "post/invert.fsh|in:texCoord=0|out:fragColor=0",
            "post/rotscale.vsh|out:texCoord=0,scaledCoord=1",
            "post/spiderclip.fsh|in:texCoord=0,scaledCoord=2|out:fragColor=0",
    };

    private static final Map<String, Interface> INTERFACES = parseInterfaces();

    private Shader93Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.startsWith("assets/")) {
                continue;
            }
            int slash = file.indexOf('/', "assets/".length());
            if (slash < 0 || !file.startsWith("/shaders/", slash)) {
                continue;
            }
            if (!file.endsWith(".vsh") && !file.endsWith(".fsh") && !file.endsWith(".glsl")) {
                continue;
            }
            migrate(workspace, file);
        }
    }

    private static void migrate(UpgradeWorkspace workspace, String file) throws IOException {
        String source = workspace.readText(file, "Format 93 shader");
        if (source == null) {
            return;
        }
        boolean include = file.endsWith(".glsl");
        boolean minecraft = file.startsWith(MINECRAFT_STAGES);
        Interface iface = !include && minecraft ? INTERFACES.get(file.substring(MINECRAFT_STAGES.length())) : null;
        boolean crlf = source.indexOf('\r') >= 0;
        String text = crlf ? source.replace("\r\n", "\n") : source;
        boolean changed = false;
        List<String> lines = new ArrayList<String>();
        for (String line : text.split("\n", -1)) {
            if (include && VERSION.matcher(line).find()) {
                changed = true;
                continue;
            }
            Matcher importer = IMPORT.matcher(line);
            if (importer.matches()) {
                line = importer.group(1) + "#include" + importer.group(2);
                changed = true;
            }
            String replaced = line.replaceAll("\\bgl_VertexID\\b", "gl_VertexIndex")
                    .replaceAll("\\bB3D_DEPTH_IS_ZERO_TO_ONE\\b", "RENDERPEARL_DEPTH_IS_ZERO_TO_ONE");
            if (!replaced.equals(line)) {
                line = replaced;
                changed = true;
            }
            lines.add(line);
        }
        if (iface != null) {
            changed |= completeInterface(workspace, file, lines, iface);
        } else if (!include && minecraft) {
            warnCustomStage(workspace, file, lines);
        }
        if (!workspace.hasFile(file)) {
            return;
        }
        if (minecraft) {
            int uniforms = migrateUniforms(workspace, file, lines);
            if (uniforms == UNIFORMS_REMOVED) {
                return;
            }
            changed |= uniforms == UNIFORMS_CHANGED;
        }
        if (changed) {
            String migrated = join(lines);
            workspace.writeText(file, crlf ? migrated.replace("\n", "\r\n") : migrated);
        }
    }

    /**
     * 只处理原版命名空间的旧式裸 uniform：能归属到 93.0 原版 UBO 的，删掉散装声明并按阶段补 #include
     * 或原版同款内联块；无法归属的直接删文件并告警，避免 ShaderC 因为一条非法 uniform 拒绝整个重载。
     */
    private static int migrateUniforms(UpgradeWorkspace workspace, String file, List<String> lines)
            throws IOException {
        String[] visible = mask(lines);
        Set<String> inlineBlocks = new LinkedHashSet<String>();
        Set<String> includedFiles = new LinkedHashSet<String>();
        for (String line : visible) {
            Matcher block = BLOCK_HEADER.matcher(line);
            if (block.find()) {
                inlineBlocks.add(block.group(1));
            }
            Matcher include = INCLUDE.matcher(line);
            if (include.find()) {
                includedFiles.add(includeFile(include.group(1)));
            }
        }
        Set<String> existingBlocks = new LinkedHashSet<String>(inlineBlocks);
        for (Map.Entry<String, String> entry : OWNER_INCLUDES.entrySet()) {
            if (includedFiles.contains(entry.getValue())) {
                existingBlocks.add(entry.getKey());
            }
        }

        List<Integer> declarationLines = new ArrayList<Integer>();
        List<String> declarationNames = new ArrayList<String>();
        boolean chunkContext = existingBlocks.contains("ChunkSection");
        for (int i = 0; i < visible.length; i++) {
            List<String> names = nonOpaqueUniforms(visible[i]);
            if (names == null || names.isEmpty()) {
                continue;
            }
            declarationLines.add(Integer.valueOf(i));
            declarationNames.addAll(names);
            for (String name : names) {
                if (CHUNK_SECTION_NAMES.contains(name)) {
                    chunkContext = true;
                }
            }
        }
        if (declarationLines.isEmpty()) {
            return UNIFORMS_UNCHANGED;
        }

        Set<String> needed = new LinkedHashSet<String>();
        List<String> unmigratable = new ArrayList<String>();
        List<String> selfIncluded = new ArrayList<String>();
        for (String name : declarationNames) {
            String owner = UNIFORM_OWNERS.get(name);
            if (owner == null) {
                unmigratable.add(name);
                continue;
            }
            if ("ModelViewMat".equals(name) && chunkContext) {
                owner = "ChunkSection";
            }
            if (existingBlocks.contains(owner)
                    || ("ModelViewMat".equals(name) && existingBlocks.contains("ChunkSection"))) {
                continue;
            }
            if (!canProvide(file, owner)) {
                unmigratable.add(name);
                continue;
            }
            String include = OWNER_INCLUDES.get(owner);
            if (include != null && file.equals(INCLUDE_PREFIX + include)) {
                selfIncluded.add(name);
                continue;
            }
            needed.add(owner);
        }

        boolean needsChunk = existingBlocks.contains("ChunkSection") || needed.contains("ChunkSection");
        boolean needsDynamic = existingBlocks.contains("DynamicTransforms")
                || needed.contains("DynamicTransforms");
        boolean conflict = needsChunk && needsDynamic
                && (needed.contains("ChunkSection") || needed.contains("DynamicTransforms"));
        if (!unmigratable.isEmpty() || !selfIncluded.isEmpty() || conflict) {
            List<String> names = new ArrayList<String>();
            names.addAll(unmigratable);
            names.addAll(selfIncluded);
            if (conflict) {
                names.add("ModelViewMat");
            }
            String reason;
            if (conflict) {
                reason = "ChunkSection and DynamicTransforms are both required, and both 93.0 blocks declare "
                        + "ModelViewMat, so they cannot be included together";
            } else if (!selfIncluded.isEmpty()) {
                reason = "the file is itself the 93.0 include that defines this UBO and cannot include itself; "
                        + "the override was removed so the vanilla include applies";
            } else {
                reason = "93.0 has no uniform block for these names";
            }
            workspace.deleteFile(file);
            workspace.warnFormat(93, file, "declares non-opaque uniform(s) outside a uniform block that cannot be "
                    + "migrated (" + joinNames(names) + "): " + reason
                    + "; ShaderC rejects non-opaque uniforms outside a block, so the file was removed and vanilla "
                    + "resources apply");
            return UNIFORMS_REMOVED;
        }
        if (needed.isEmpty()) {
            removeLines(lines, declarationLines);
            return UNIFORMS_CHANGED;
        }

        List<String> additions = new ArrayList<String>();
        for (String owner : BLOCK_ORDER) {
            if (!needed.contains(owner)) {
                continue;
            }
            if (isInlineBlock(file, owner)) {
                String block = INLINE_BLOCKS.get(owner);
                if (block == null) {
                    continue;
                }
                additions.addAll(Arrays.asList(block.split("\n", -1)));
            } else {
                additions.add("#include <minecraft:" + OWNER_INCLUDES.get(owner) + ">");
            }
        }
        int insertAt = insertionPoint(visible);
        Set<Integer> removed = new HashSet<Integer>(declarationLines);
        List<String> result = new ArrayList<String>(lines.size() + additions.size());
        for (int i = 0; i <= lines.size(); i++) {
            if (i == insertAt) {
                result.addAll(additions);
            }
            if (i == lines.size()) {
                break;
            }
            if (!removed.contains(Integer.valueOf(i))) {
                result.add(lines.get(i));
            }
        }
        lines.clear();
        lines.addAll(result);
        return UNIFORMS_CHANGED;
    }

    private static void removeLines(List<String> lines, List<Integer> declarations) {
        Set<Integer> removed = new HashSet<Integer>(declarations);
        List<String> result = new ArrayList<String>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            if (!removed.contains(Integer.valueOf(i))) {
                result.add(lines.get(i));
            }
        }
        lines.clear();
        lines.addAll(result);
    }

    private static int insertionPoint(String[] visible) {
        int point = 0;
        int i = 0;
        while (i < visible.length) {
            String trimmed = visible[i].trim();
            if (trimmed.isEmpty() || trimmed.startsWith("//") || trimmed.startsWith("/*")
                    || trimmed.startsWith("*")) {
                i++;
                continue;
            }
            if (trimmed.startsWith("#version") || trimmed.startsWith("#extension")) {
                point = i + 1;
                i++;
                continue;
            }
            break;
        }
        return point;
    }

    private static boolean canProvide(String file, String owner) {
        if ("CloudInfo".equals(owner)) {
            return file.equals(CORE_PREFIX + "clouds.vsh");
        }
        if ("LightmapInfo".equals(owner)) {
            return file.equals(CORE_PREFIX + "lightmap.fsh");
        }
        if (POST_OWNERS.contains(owner)) {
            return file.startsWith(POST_PREFIX);
        }
        return true;
    }

    private static boolean isInlineBlock(String file, String owner) {
        if ("CloudInfo".equals(owner) || "LightmapInfo".equals(owner) || POST_OWNERS.contains(owner)) {
            return true;
        }
        if ("DynamicTransforms".equals(owner) || "Projection".equals(owner)) {
            String relative = file.substring(MINECRAFT_STAGES.length());
            return "core/gui.vsh".equals(relative) || "core/gui.fsh".equals(relative)
                    || "core/position_tex_color.vsh".equals(relative)
                    || "core/position_tex_color.fsh".equals(relative);
        }
        return false;
    }

    private static String includeFile(String id) {
        String name = id.trim();
        int colon = name.lastIndexOf(':');
        if (colon >= 0) {
            name = name.substring(colon + 1);
        }
        while (name.startsWith("/")) {
            name = name.substring(1);
        }
        if (name.startsWith("include/")) {
            name = name.substring("include/".length());
        }
        return name;
    }

    /**
     * 返回一行里声明的裸非不透明 uniform 名；不是裸 uniform 或只有不透明类型时返回 null。
     * 只解析 masked（已去注释）的可见文本，不会误改注释里的示例。
     */
    private static List<String> nonOpaqueUniforms(String line) {
        Matcher declaration = BARE_UNIFORM.matcher(line);
        if (!declaration.matches()) {
            return null;
        }
        String[] tokens = declaration.group(1).trim().split("\\s+");
        int typeIndex = 0;
        while (typeIndex < tokens.length && isPrecisionQualifier(tokens[typeIndex])) {
            typeIndex++;
        }
        if (typeIndex + 1 >= tokens.length) {
            return null;
        }
        String type = tokens[typeIndex];
        if (isOpaqueType(type)) {
            return null;
        }
        StringBuilder rest = new StringBuilder();
        for (int i = typeIndex + 1; i < tokens.length; i++) {
            if (rest.length() > 0) {
                rest.append(' ');
            }
            rest.append(tokens[i]);
        }
        List<String> names = new ArrayList<String>();
        for (String part : rest.toString().split(",")) {
            String name = part.trim();
            int bracket = name.indexOf('[');
            if (bracket >= 0) {
                name = name.substring(0, bracket).trim();
            }
            int space = name.indexOf(' ');
            if (space >= 0) {
                name = name.substring(0, space);
            }
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        return names;
    }

    private static boolean isPrecisionQualifier(String token) {
        return "lowp".equals(token) || "mediump".equals(token) || "highp".equals(token);
    }

    private static boolean isOpaqueType(String type) {
        return type.startsWith("sampler") || type.startsWith("isampler") || type.startsWith("usampler")
                || type.startsWith("image") || type.startsWith("iimage") || type.startsWith("uimage")
                || type.startsWith("subpassInput") || type.startsWith("isubpassInput")
                || type.startsWith("usubpassInput") || "atomic_uint".equals(type)
                || type.startsWith("accelerationStructure");
    }

    private static String joinNames(List<String> names) {
        StringBuilder joined = new StringBuilder();
        for (String name : names) {
            if (joined.length() > 0) {
                joined.append(", ");
            }
            joined.append(name);
        }
        return joined.toString();
    }

    private static Map<String, String> ownerIncludes() {
        Map<String, String> owners = new LinkedHashMap<String, String>();
        owners.put("DynamicTransforms", "dynamictransforms.glsl");
        owners.put("Projection", "projection.glsl");
        owners.put("Globals", "globals.glsl");
        owners.put("Fog", "fog.glsl");
        owners.put("Lighting", "light.glsl");
        owners.put("ChunkSection", "chunksection.glsl");
        owners.put("SpriteAnimationInfo", "animation_sprite.glsl");
        return owners;
    }

    private static Map<String, String> inlineBlocks() {
        Map<String, String> blocks = new LinkedHashMap<String, String>();
        blocks.put("DynamicTransforms", join(
                "layout(std140) uniform DynamicTransforms {",
                "    mat4 ModelViewMat;",
                "    vec4 ColorModulator;",
                "    vec3 ModelOffset;",
                "    mat4 TextureMat;",
                "};"));
        blocks.put("Projection", join(
                "layout(std140) uniform Projection {",
                "    mat4 ProjMat;",
                "};"));
        blocks.put("CloudInfo", join(
                "layout(std140) uniform CloudInfo {",
                "    vec4 CloudColor;",
                "    vec3 CloudOffset;",
                "    vec3 CellSize;",
                "};"));
        blocks.put("LightmapInfo", join(
                "layout(std140) uniform LightmapInfo {",
                "    float SkyFactor;",
                "    float BlockFactor;",
                "    float NightVisionFactor;",
                "    float DarknessScale;",
                "    float BossOverlayWorldDarkeningFactor;",
                "    float BrightnessFactor;",
                "    vec3 BlockLightTint;",
                "    vec3 SkyLightColor;",
                "    vec3 AmbientColor;",
                "    vec3 NightVisionColor;",
                "};"));
        blocks.put("SamplerInfo", join(
                "layout(std140) uniform SamplerInfo {",
                "    vec2 OutSize;",
                "    vec2 InSize;",
                "};"));
        blocks.put("BitsConfig", join(
                "layout(std140) uniform BitsConfig {",
                "    float Resolution;",
                "    float MosaicSize;",
                "};"));
        blocks.put("BlitConfig", join(
                "layout(std140) uniform BlitConfig {",
                "    vec4 ColorModulate;",
                "};"));
        blocks.put("BlurConfig", join(
                "layout(std140) uniform BlurConfig {",
                "    vec2 BlurDir;",
                "    float Radius;",
                "};"));
        blocks.put("ColorConfig", join(
                "layout(std140) uniform ColorConfig {",
                "    vec3 RedMatrix;",
                "    vec3 GreenMatrix;",
                "    vec3 BlueMatrix;",
                "};"));
        blocks.put("InvertConfig", join(
                "layout(std140) uniform InvertConfig {",
                "    float InverseAmount;",
                "};"));
        blocks.put("RotScaleConfig", join(
                "layout(std140) uniform RotScaleConfig {",
                "    vec2 InScale;",
                "    vec2 InOffset;",
                "    float InRotation;",
                "};"));
        blocks.put("SpiderConfig", join(
                "layout(std140) uniform SpiderConfig {",
                "    vec4 Scissor;",
                "    vec4 Vignette;",
                "};"));
        return blocks;
    }

    private static Map<String, String> uniformOwners() {
        Map<String, String> owners = new LinkedHashMap<String, String>();
        putAll(owners, "DynamicTransforms", "ModelViewMat", "ColorModulator", "ModelOffset", "TextureMat");
        putAll(owners, "Projection", "ProjMat");
        putAll(owners, "Globals", "CameraBlockPos", "CameraOffset", "ScreenSize", "GlintAlpha", "GameTime",
                "MenuBlurRadius", "UseRgss");
        putAll(owners, "Fog", "FogColor", "FogEnvironmentalStart", "FogEnvironmentalEnd",
                "FogRenderDistanceStart", "FogRenderDistanceEnd", "FogSkyEnd", "FogCloudsEnd");
        putAll(owners, "Lighting", "Light0_Direction", "Light1_Direction");
        putAll(owners, "ChunkSection", "ChunkVisibility", "TextureSize", "ChunkPosition");
        putAll(owners, "SpriteAnimationInfo", "ProjectionMatrix", "SpriteMatrix", "UPadding", "VPadding",
                "MipMapLevel");
        putAll(owners, "CloudInfo", "CloudColor", "CloudOffset", "CellSize");
        putAll(owners, "LightmapInfo", "SkyFactor", "BlockFactor", "NightVisionFactor", "DarknessScale",
                "BossOverlayWorldDarkeningFactor", "BrightnessFactor", "BlockLightTint", "SkyLightColor",
                "AmbientColor", "NightVisionColor");
        putAll(owners, "SamplerInfo", "InSize", "OutSize");
        putAll(owners, "BitsConfig", "Resolution", "MosaicSize");
        putAll(owners, "BlitConfig", "ColorModulate");
        putAll(owners, "BlurConfig", "Radius", "BlurDir");
        putAll(owners, "ColorConfig", "RedMatrix", "GreenMatrix", "BlueMatrix");
        putAll(owners, "InvertConfig", "InverseAmount");
        putAll(owners, "RotScaleConfig", "InRotation", "InOffset", "InScale");
        putAll(owners, "SpiderConfig", "Scissor", "Vignette");
        return owners;
    }

    private static void putAll(Map<String, String> owners, String owner, String... names) {
        for (String name : names) {
            owners.put(name, owner);
        }
    }

    private static String join(String... lines) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                text.append('\n');
            }
            text.append(lines[i]);
        }
        return text.toString();
    }

    /** 按原版接口补全缺失的 layout(location)，并补上 varying 需要的扩展声明。 */
    private static boolean completeInterface(UpgradeWorkspace workspace, String file, List<String> lines, Interface iface)
            throws IOException {
        String[] visible = mask(lines);
        int version = -1;
        boolean extension = false;
        boolean declarations = false;
        for (int i = 0; i < visible.length; i++) {
            if (version < 0 && VERSION.matcher(visible[i]).find()) {
                version = i;
            }
            if (visible[i].contains("GL_ARB_separate_shader_objects")) {
                extension = true;
            }
            if (DECLARATION.matcher(visible[i]).matches()) {
                declarations = true;
            }
        }
        if (!declarations) {
            return false;
        }
        if (version < 0) {
            workspace.deleteFile(file);
            workspace.warn("Format 93 [" + file + "] stage declares in/out without a #version directive, so explicit locations "
                    + "cannot be placed; removed it because it cannot compile under ShaderC.");
            return false;
        }
        boolean changed = false;
        Map<String, Integer> unknown = new HashMap<String, Integer>();
        int next = UNKNOWN_LOCATION;
        for (int i = 0; i < visible.length; i++) {
            Matcher declaration = DECLARATION.matcher(visible[i]);
            if (!declaration.matches()) {
                continue;
            }
            String layout = declaration.group(2);
            if (layout != null && LOCATION.matcher(layout).find()) {
                continue;
            }
            String qualifier = declaration.group(5);
            String name = declaration.group(7);
            Integer location = iface.location(qualifier, name);
            if (location == null) {
                String key = qualifier + ":" + name;
                location = unknown.get(key);
                if (location == null) {
                    location = Integer.valueOf(next);
                    next++;
                    unknown.put(key, location);
                }
            }
            String line = lines.get(i);
            if (layout == null) {
                int at = declaration.group(1).length();
                line = line.substring(0, at) + "layout(location = " + location + ") " + line.substring(at);
            } else {
                int at = declaration.start(2) + layout.indexOf('(') + 1;
                line = line.substring(0, at) + "location = " + location + ", " + line.substring(at);
            }
            lines.set(i, line);
            changed = true;
        }
        if (!unknown.isEmpty()) {
            workspace.warn("Format 93 [" + file + "] " + unknown.size()
                    + " custom shader declaration(s) were given locations after the vanilla interface; "
                    + "verify they match the paired stage.");
        }
        if (!extension) {
            lines.add(version + 1, EXTENSION);
            changed = true;
        }
        return changed;
    }

    /** 自定义阶段没有原版接口可对照：有缺位置声明时无法推导位置，删除并告警，不猜测。 */
    private static void warnCustomStage(UpgradeWorkspace workspace, String file, List<String> lines) throws IOException {
        String[] visible = mask(lines);
        for (String line : visible) {
            Matcher declaration = DECLARATION.matcher(line);
            if (declaration.matches()
                    && (declaration.group(2) == null || !LOCATION.matcher(declaration.group(2)).find())) {
                workspace.deleteFile(file);
                workspace.warn("Format 93 [" + file + "] custom shader stage is not part of the vanilla interface; "
                        + "ShaderC requires explicit locations, which could not be derived without guessing, so it was removed.");
                return;
            }
        }
    }

    /** 注释替换为空格（长度不变），避免把注释里的 in/out 当成声明。 */
    private static String[] mask(List<String> lines) {
        String[] masked = new String[lines.size()];
        boolean block = false;
        for (int i = 0; i < lines.size(); i++) {
            char[] visible = lines.get(i).toCharArray();
            boolean quoted = false;
            for (int j = 0; j < visible.length; j++) {
                char c = visible[j];
                char next = j + 1 < visible.length ? visible[j + 1] : 0;
                if (block) {
                    visible[j] = ' ';
                    if (c == '*' && next == '/') {
                        visible[++j] = ' ';
                        block = false;
                    }
                } else if (quoted && c == '\\' && next != 0) {
                    j++;
                } else if (c == '"') {
                    quoted = !quoted;
                } else if (!quoted && c == '/' && next == '*') {
                    visible[j] = ' ';
                    visible[++j] = ' ';
                    block = true;
                } else if (!quoted && c == '/' && next == '/') {
                    Arrays.fill(visible, j, visible.length, ' ');
                    break;
                }
            }
            masked[i] = new String(visible);
        }
        return masked;
    }

    private static String join(List<String> lines) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                text.append('\n');
            }
            text.append(lines.get(i));
        }
        return text.toString();
    }

    private static Map<String, Interface> parseInterfaces() {
        Map<String, Interface> interfaces = new HashMap<String, Interface>();
        for (String entry : VANILLA_INTERFACES) {
            String[] parts = entry.split("\\|");
            Interface iface = new Interface();
            for (int i = 1; i < parts.length; i++) {
                int colon = parts[i].indexOf(':');
                Map<String, Integer> target = iface.channel(parts[i].substring(0, colon));
                for (String declaration : parts[i].substring(colon + 1).split(",")) {
                    int equals = declaration.indexOf('=');
                    target.put(declaration.substring(0, equals), Integer.valueOf(declaration.substring(equals + 1)));
                }
            }
            interfaces.put(parts[0], iface);
        }
        return interfaces;
    }

    private static final class Interface {
        private final Map<String, Integer> inputs = new LinkedHashMap<String, Integer>();
        private final Map<String, Integer> outputs = new LinkedHashMap<String, Integer>();

        private Map<String, Integer> channel(String qualifier) {
            return "in".equals(qualifier) ? inputs : outputs;
        }

        private Integer location(String qualifier, String name) {
            return channel(qualifier).get(name);
        }
    }
}
