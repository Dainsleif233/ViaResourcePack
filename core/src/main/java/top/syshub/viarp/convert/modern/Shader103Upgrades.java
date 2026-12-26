package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 103.0 重写了 terrain 的顶点接口（顶点属性改为 usamplerBuffer 解码）、把 OIT 合成
 * 改成单通道五子通道（sampler2D/texelFetch 改为 subpassInput/subpassLoad），并让水遮罩
 * 写独立的 R32_FLOAT 深度目标。terrain 与 OIT 都是必需管线，旧覆写会让整个资源重载
 * 失败，所以能精确改写的原位改写，改不了的删除并告警，回退原版。
 */
final class Shader103Upgrades {

    private static final int FORMAT = 103;
    private static final String SHADERS = UpgradeWorkspace.VANILLA + "shaders/";
    private static final String INCLUDE = SHADERS + "include/";
    private static final String CORE = SHADERS + "core/";
    private static final String CONTEXT = "Format 103 shader";

    private static final String TERRAIN_VERTEX = CORE + "terrain.vsh";
    private static final String CHUNK_SECTION = INCLUDE + "chunksection.glsl";
    private static final String SAMPLE_LIGHTMAP = INCLUDE + "sample_lightmap.glsl";
    private static final String OIT_SAMPLE = INCLUDE + "oit_sample.glsl";
    private static final String OIT_DEPTH_SAMPLE = INCLUDE + "oit_depth_sample.glsl";
    private static final String OIT_COMPOSITE = CORE + "oit_composite.fsh";
    private static final String OIT_DEPTH_BOUNDS_CULL = CORE + "oit_depth_bounds_cull.fsh";
    private static final String WATER_MASK = CORE + "rendertype_water_mask.fsh";
    private static final String BLIT_DEPTH = CORE + "blit_depth.fsh";

    private static final String[] OIT_FILES = {OIT_SAMPLE, OIT_DEPTH_SAMPLE, OIT_COMPOSITE, OIT_DEPTH_BOUNDS_CULL};

    /** OIT 输入附件索引，必须与 103.0 的 BindGroupLayouts 一致。 */
    private static final Map<String, Integer> OIT_ATTACHMENTS = new LinkedHashMap<String, Integer>();

    static {
        OIT_ATTACHMENTS.put("DepthBoundsSampler", Integer.valueOf(0));
        OIT_ATTACHMENTS.put("AccumulateSampler", Integer.valueOf(1));
        OIT_ATTACHMENTS.put("Bins0", Integer.valueOf(2));
        OIT_ATTACHMENTS.put("Bins1", Integer.valueOf(3));
        OIT_ATTACHMENTS.put("Bins2", Integer.valueOf(4));
        OIT_ATTACHMENTS.put("Bins3", Integer.valueOf(5));
    }

    private static final Pattern ATTRIBUTE = Pattern.compile(
            "^[ \\t]*layout\\s*\\(\\s*location\\s*=\\s*(\\d+)\\s*\\)\\s*in\\s+([A-Za-z0-9_]+)\\s+([A-Za-z0-9_]+)\\s*;[ \\t]*$");
    private static final Pattern FIELD_DECLARATION = Pattern.compile(
            "\\b(?:float|int|uint|bool|double|vec[234]|ivec[234]|uvec[234]|mat[234](?:x[234])?)\\s+");
    private static final Pattern MAIN = Pattern.compile("(?m)^[ \\t]*void\\s+main\\s*\\(");

    private static final String TERRAIN_DECODE_BLOCK =
            "uniform usamplerBuffer TerrainVertexBuffer;\n"
            + "\n"
            + "vec3 unpackPosition(int packed) {\n"
            + "    return vec3((packed & 0xFF) - 7, ((packed >> 8) & 0xFF) - 7, ((packed >> 16) & 0xFF) - 7) / 15.0f;\n"
            + "}\n"
            + "\n"
            + "vec4 unpackUnorm(uint packed) {\n"
            + "    return vec4((packed & 0xFFu), ((packed >> 8u) & 0xFFu), ((packed >> 16u) & 0xFFu), ((packed >> 24u) & 0xFFu)) / 255.0f;\n"
            + "}\n"
            + "\n"
            + "struct VertexData {\n"
            + "    vec3 position;\n"
            + "    vec4 color;\n"
            + "    vec2 UV0;\n"
            + "    vec2 UV2;\n"
            + "};\n"
            + "\n"
            + "VertexData vertexData;\n"
            + "\n"
            + "VertexData decodeVertex(usamplerBuffer vertexBuffer, ivec2 vertexBufferOffsets, int vertexID) {\n"
            + "    int faceID = vertexID >> 2; // gl_VertexIndex / 4\n"
            + "    int cornerID = vertexID & 3; // gl_VertexIndex % 4\n"
            + "\n"
            + "    int startOffset = vertexBufferOffsets.x + faceID * PER_FACE_INCREMENT;\n"
            + "\n"
            + "    uvec4 packedData1 = texelFetch(vertexBuffer, startOffset);\n"
            + "    int posPacked = int(packedData1.x);\n"
            + "    uint colorPacked = packedData1.y;\n"
            + "    int bakedQuadIndex = ((int(colorPacked) << 8) & 0xFF00) | ((posPacked >> 24) & 0xFF);\n"
            + "\n"
            + "    uint brightnessPacked = packedData1.z;\n"
            + "    uint brightnessShiftVal = 8u * uint(cornerID);\n"
            + "    uint brightnessUint = (brightnessPacked >> brightnessShiftVal) & 0xFFu;\n"
            + "    float brightness = brightnessUint / 255.0;\n"
            + "\n"
            + "    int lightCoordIndex = startOffset + 3 + (cornerID >> 1);\n"
            + "    uint lightCoord01 = packedData1.w;\n"
            + "    uint lightCoord23 = texelFetch(vertexBuffer, startOffset + 1).r;\n"
            + "    uint lightCoordUint = ((cornerID >> 1) == 1) ? lightCoord23 : lightCoord01;\n"
            + "\n"
            + "    uint shiftVal = 16u * (uint(cornerID) & 1u);\n"
            + "    lightCoordUint = (lightCoordUint >> shiftVal) & 0xFFFFu;\n"
            + "    vec2 UV2 = unpackUnorm(lightCoordUint).xy;\n"
            + "\n"
            + "    int bakedQuadBufferIndex = vertexBufferOffsets.y + (bakedQuadIndex * PER_BAKED_FACE_INCREMENT) + cornerID * PER_BAKED_FACE_VERTEX_INCREMENT;\n"
            + "    vec4 bakedPackedData1 = uintBitsToFloat(texelFetch(vertexBuffer, bakedQuadBufferIndex));\n"
            + "    float uv0V = uintBitsToFloat(texelFetch(vertexBuffer, bakedQuadBufferIndex + 1).r);\n"
            + "\n"
            + "    vec3 position = unpackPosition(posPacked) + vec3(bakedPackedData1.x, bakedPackedData1.y, bakedPackedData1.z);\n"
            + "    vec4 color = vec4(unpackUnorm(colorPacked).yzw * brightness, 1.0f) ;\n"
            + "    vec2 UV0 = vec2(bakedPackedData1.w, uv0V);\n"
            + "\n"
            + "    return VertexData(position, color, UV0, UV2);\n"
            + "}";

    private static final String TERRAIN_ASSIGNMENT =
            "vertexData = decodeVertex(TerrainVertexBuffer, BufferStartOffsets, gl_VertexIndex);";

    private static final String OLD_TERRAIN_VERTEX =
            "#version 330\n"
            + "#extension GL_ARB_separate_shader_objects : require\n"
            + "\n"
            + "#include <minecraft:fog.glsl>\n"
            + "#include <minecraft:globals.glsl>\n"
            + "#include <minecraft:projection.glsl>\n"
            + "#include <minecraft:sample_lightmap.glsl>\n"
            + "#include <minecraft:terrainglobals.glsl>\n"
            + "#ifndef MULTIDRAW_TERRAIN\n"
            + "    #include <minecraft:chunksection.glsl>\n"
            + "#endif\n"
            + "\n"
            + "layout(location = 0) in vec3 Position;\n"
            + "layout(location = 1) in vec4 Color;\n"
            + "layout(location = 2) in vec2 UV0;\n"
            + "layout(location = 3) in ivec2 UV2;\n"
            + "#ifdef MULTIDRAW_TERRAIN\n"
            + "layout(location = 4) in ivec3 ChunkPosition;\n"
            + "layout(location = 5) in float ChunkVisibility;\n"
            + "#endif\n"
            + "\n"
            + "#ifndef OIT_ALPHA_ONLY\n"
            + "uniform sampler2D Sampler2;\n"
            + "#endif\n"
            + "\n"
            + "layout(location = 0) out float sphericalVertexDistance;\n"
            + "layout(location = 1) out float cylindricalVertexDistance;\n"
            + "layout(location = 2) out vec4 vertexColor;\n"
            + "layout(location = 3) out vec2 texCoord0;\n"
            + "layout(location = 4) out float chunkVisibility;\n"
            + "\n"
            + "void main() {\n"
            + "    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;\n"
            + "    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);\n"
            + "\n"
            + "    sphericalVertexDistance = fog_spherical_distance(pos);\n"
            + "    cylindricalVertexDistance = fog_cylindrical_distance(pos);\n"
            + "    #ifndef OIT_ALPHA_ONLY\n"
            + "    vertexColor = Color * sample_lightmap(Sampler2, UV2);\n"
            + "    #else\n"
            + "    vertexColor = Color;\n"
            + "    #endif\n"
            + "    texCoord0 = UV0;\n"
            + "\n"
            + "    const float chunkFullyVisibleRange = 16.0;\n"
            + "    float dist = length(pos);\n"
            + "    chunkVisibility = mix(1.0, ChunkVisibility, clamp((dist - chunkFullyVisibleRange) / chunkFullyVisibleRange, 0.0, 1.0));\n"
            + "}";

    private static final String OLD_WATER_MASK =
            "#version 330\n"
            + "#extension GL_ARB_separate_shader_objects : require\n"
            + "\n"
            + "#include <minecraft:dynamictransforms.glsl>\n"
            + "\n"
            + "layout(location = 0) out vec4 fragColor;\n"
            + "\n"
            + "void main() {\n"
            + "    fragColor = ColorModulator;\n"
            + "}";

    private static final String VEC2_LIGHTMAP_SIGNATURE = "sample_lightmap(sampler2D lightMap, vec2 uv)";
    private static final String IVEC2_LIGHTMAP_SIGNATURE = "sample_lightmap(sampler2D lightMap, ivec2 uv)";
    private static final String NEW_IVEC2_LIGHTMAP =
            "// This is used for lightmap stored anything other than terrain, which is in RG16_SINT\n"
            + "vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {\n"
            + "    return sample_lightmap(lightMap, (uv / 255.0));\n"
            + "}";
    private static final String OLD_IVEC2_BODY =
            "return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));";
    private static final String NEW_IVEC2_BODY = "return sample_lightmap(lightMap, (uv / 255.0));";

    private static final Pattern DEFINITION = Pattern.compile(
            "\\b(?:void|float|int|uint|bool|double|vec[234]|ivec[234]|uvec[234]|mat[234](?:x[234])?)\\s+$");

    private Shader103Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateTerrainVertex(workspace);
        migrateChunkSection(workspace);
        migrateSampleLightmap(workspace);
        migrateOit(workspace);
        migrateWaterMask(workspace);
        removeBlitDepth(workspace);
        verifyOitContract(workspace);
    }

    // ------------------------------------------------------------------
    // terrain 顶点接口
    // ------------------------------------------------------------------

    private static void migrateTerrainVertex(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, TERRAIN_VERTEX);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        if (isOldVanilla(text, OLD_TERRAIN_VERTEX)) {
            // 与原版逐字相同，没有作者内容，删掉即恢复 103.0 原版。
            workspace.deleteFile(file);
            return;
        }
        if (text.contains("TerrainVertexBuffer")) {
            return;
        }
        String migrated = rewriteTerrainVertex(text);
        if (migrated == null) {
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "103.0 decodes the terrain vertex from a usamplerBuffer instead of "
                    + "vertex attributes; this vertex stage declares something that could not be rewritten, so it was "
                    + "removed and the vanilla stage applies.");
            return;
        }
        if (!migrated.equals(text)) {
            workspace.writeText(file, migrated);
        }
    }

    private static String rewriteTerrainVertex(String text) {
        String newline = newline(text);
        String[] lines = text.split("\n", -1);
        List<String> kept = new ArrayList<String>();
        boolean declared = false;
        boolean multiDraw = text.contains("MULTIDRAW_TERRAIN");
        int chunkPositionLine = -1;
        int chunkVisibilityLine = -1;
        boolean bufferOffsets = false;
        for (String raw : lines) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            Matcher attribute = ATTRIBUTE.matcher(line);
            if (attribute.matches()) {
                String type = attribute.group(2);
                String name = attribute.group(3);
                if (isTerrainAttribute(name)) {
                    if (!type.equals(terrainAttributeType(name))) {
                        return null;
                    }
                    declared = true;
                    continue;
                }
                if ("ChunkPosition".equals(name)) {
                    chunkPositionLine = kept.size();
                    kept.add(renumber(line, 0));
                    continue;
                }
                if ("ChunkVisibility".equals(name)) {
                    chunkVisibilityLine = kept.size();
                    kept.add(renumber(line, 1));
                    continue;
                }
                if ("BufferStartOffsets".equals(name)) {
                    bufferOffsets = true;
                    kept.add(renumber(line, 2));
                    continue;
                }
                // 认不出的自定义顶点属性在 103.0 的管线里没有对应绑定。
                return null;
            }
            kept.add(line);
        }
        if (!declared) {
            return text;
        }
        if (multiDraw && (chunkPositionLine < 0 || chunkVisibilityLine < 0)) {
            return null;
        }
        if (multiDraw && !bufferOffsets) {
            int at = Math.max(chunkPositionLine, chunkVisibilityLine) + 1;
            String indent = indentation(kept.get(at - 1));
            kept.add(at, indent + "layout(location = 2) in ivec2 BufferStartOffsets;");
        }
        String body = join(kept, newline);
        for (String name : TERRAIN_ATTRIBUTES) {
            if (!canReplaceAttribute(body, name)) {
                return null;
            }
        }
        if (body.contains("vertexData")) {
            return null;
        }
        body = replaceWord(body, "Position", "vertexData.position");
        body = replaceWord(body, "Color", "vertexData.color");
        body = replaceWord(body, "UV0", "vertexData.UV0");
        body = replaceWord(body, "UV2", "vertexData.UV2");

        Matcher main = MAIN.matcher(body);
        if (!main.find()) {
            return null;
        }
        int open = body.indexOf('{', main.end());
        if (open < 0) {
            return null;
        }
        int mainLineStart = body.lastIndexOf('\n', open) + 1;
        String mainIndent = indentation(body.substring(mainLineStart)) + "    ";
        body = body.substring(0, open + 1) + newline + mainIndent + TERRAIN_ASSIGNMENT
                + body.substring(open + 1);
        Matcher again = MAIN.matcher(body);
        if (!again.find()) {
            return null;
        }
        return body.substring(0, again.start()) + TERRAIN_DECODE_BLOCK.replace("\n", newline)
                + newline + newline + body.substring(again.start());
    }

    private static final String[] TERRAIN_ATTRIBUTES = {"Position", "Color", "UV0", "UV2"};

    private static boolean isTerrainAttribute(String name) {
        for (String attribute : TERRAIN_ATTRIBUTES) {
            if (attribute.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static String terrainAttributeType(String name) {
        if ("Position".equals(name)) {
            return "vec3";
        }
        if ("Color".equals(name)) {
            return "vec4";
        }
        if ("UV0".equals(name)) {
            return "vec2";
        }
        return "ivec2";
    }

    /**
     * 属性名必须在替换成字段访问后仍然语义一致：不能出现在预处理指令里，
     * 不能被声明成同名局部变量，也不能当函数名用。
     */
    private static boolean canReplaceAttribute(String text, String name) {
        String word = "\\b" + Pattern.quote(name) + "\\b";
        String[] lines = text.split("\n", -1);
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#") && Pattern.compile(word).matcher(line).find()) {
                return false;
            }
        }
        if (Pattern.compile(FIELD_DECLARATION.pattern() + word).matcher(text).find()) {
            return false;
        }
        return !Pattern.compile(word + "\\s*\\(").matcher(text).find();
    }

    private static String renumber(String line, int location) {
        return line.replaceFirst("location\\s*=\\s*\\d+", "location = " + location);
    }

    // ------------------------------------------------------------------
    // ChunkSection UBO
    // ------------------------------------------------------------------

    private static void migrateChunkSection(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, CHUNK_SECTION);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null || text.contains("BufferStartOffsets")) {
            return;
        }
        String newline = newline(text);
        String[] lines = text.split("\n", -1);
        int position = -1;
        int visibility = -1;
        for (int i = 0; i < lines.length; i++) {
            String line = stripCarriageReturn(lines[i]);
            if (Pattern.compile("^[ \\t]*ivec3\\s+ChunkPosition\\s*;[ \\t]*$").matcher(line).matches()) {
                position = i;
            } else if (Pattern.compile("^[ \\t]*float\\s+ChunkVisibility\\s*;[ \\t]*$").matcher(line).matches()) {
                visibility = i;
            }
        }
        if (position >= 0 && visibility == position + 1 && closesStruct(lines, visibility + 1)) {
            String indent = indentation(lines[visibility]);
            List<String> result = new ArrayList<String>();
            for (int i = 0; i < lines.length; i++) {
                result.add(lines[i]);
                if (i == visibility) {
                    result.add(indent + "ivec2 BufferStartOffsets;" + (lines[i].endsWith("\r") ? "\r" : ""));
                }
            }
            workspace.writeText(file, join(result, newline));
            return;
        }
        if (text.contains("ChunkPosition") || text.contains("ChunkSection")) {
            workspace.deleteFile(file);
            workspace.warnFormat(FORMAT, file, "103.0 adds BufferStartOffsets to the ChunkSection UBO in a fixed "
                    + "std140 order; this variant does not declare the expected ChunkPosition/ChunkVisibility layout, "
                    + "so it was removed and the vanilla include applies.");
        }
    }

    private static boolean closesStruct(String[] lines, int from) {
        for (int i = from; i < lines.length; i++) {
            String line = stripCarriageReturn(lines[i]).trim();
            if (line.isEmpty()) {
                continue;
            }
            return line.startsWith("}");
        }
        return false;
    }

    // ------------------------------------------------------------------
    // sample_lightmap 重载
    // ------------------------------------------------------------------

    private static void migrateSampleLightmap(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, SAMPLE_LIGHTMAP);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        boolean hasVec2 = text.contains(VEC2_LIGHTMAP_SIGNATURE);
        boolean hasIvec2 = text.contains(IVEC2_LIGHTMAP_SIGNATURE);
        if (!hasVec2 && !hasIvec2) {
            return;
        }
        String newline = newline(text);
        boolean changed = false;
        String ivec2Normalisation = hasIvec2 && text.contains(OLD_IVEC2_BODY) ? "old" : "custom";
        if (hasIvec2 && text.contains(OLD_IVEC2_BODY)) {
            text = text.replace(OLD_IVEC2_BODY, NEW_IVEC2_BODY);
            changed = true;
        }
        if (!hasVec2) {
            String block = "// This is used for lightmap stored in terrain vertex format which is in RG8_UNORM\n"
                    + "vec4 sample_lightmap(sampler2D lightMap, vec2 uv) {\n"
                    + "    return texture(lightMap, clamp(uv + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));\n"
                    + "}";
            int at = text.indexOf(IVEC2_LIGHTMAP_SIGNATURE.trim());
            if (at >= 0) {
                at = text.lastIndexOf('\n', at) + 1;
            } else {
                at = text.lastIndexOf("#endif");
            }
            if (at >= 0) {
                text = text.substring(0, at) + block.replace("\n", newline) + newline + newline + text.substring(at);
                changed = true;
            }
        }
        if (changed) {
            workspace.writeText(file, text);
        }
        if (hasIvec2 && "custom".equals(ivec2Normalisation)) {
            workspace.warnFormat(FORMAT, file, "the non-terrain lightmap is now normalised by /255 instead of /256; "
                    + "this custom ivec2 overload was kept as written, only the vec2 overload was added.");
        }
    }

    // ------------------------------------------------------------------
    // OIT 输入附件
    // ------------------------------------------------------------------

    private static void migrateOit(UpgradeWorkspace workspace) throws IOException {
        for (String path : OIT_FILES) {
            String file = findFolded(workspace, path);
            if (file == null) {
                continue;
            }
            String text = workspace.readText(file, CONTEXT);
            if (text == null) {
                continue;
            }
            String migrated = rewriteOit(text);
            if (migrated == null) {
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file, "103.0 turns the OIT targets into subpass inputs (sampler2D and "
                        + "texelFetch became subpassInput and subpassLoad, and sampleTransmittance lost its pixel "
                        + "coordinate); this variant could not be rewritten, so it was removed and the vanilla "
                        + "include applies.");
                continue;
            }
            if (!migrated.equals(text)) {
                workspace.writeText(file, migrated);
            }
        }
    }

    private static String rewriteOit(String text) {
        String migrated = text;
        // 合成阶段的累加纹理从 Sampler0 改名为输入附件 AccumulateSampler。
        if (Pattern.compile("uniform\\s+sampler2D\\s+Sampler0\\s*;").matcher(migrated).find()) {
            migrated = replaceWord(migrated, "Sampler0", "AccumulateSampler");
        }
        for (Map.Entry<String, Integer> entry : OIT_ATTACHMENTS.entrySet()) {
            Pattern uniform = Pattern.compile("(?m)^([ \\t]*)uniform\\s+sampler2D\\s+"
                    + entry.getKey() + "\\s*;");
            Matcher matcher = uniform.matcher(migrated);
            if (matcher.find()) {
                migrated = matcher.replaceFirst("$1layout (input_attachment_index = "
                        + entry.getValue() + ") uniform subpassInput " + entry.getKey() + ";");
            }
        }
        migrated = rewriteTexelFetches(migrated);
        if (migrated == null) {
            return null;
        }
        migrated = rewriteTransmittanceCalls(migrated);
        if (migrated == null) {
            return null;
        }
        migrated = rewriteTransmittanceDefinition(migrated);
        if (migrated == null) {
            return null;
        }
        if (hasOldOitForm(migrated)) {
            return null;
        }
        return migrated;
    }

    private static String rewriteTexelFetches(String text) {
        List<int[]> ranges = new ArrayList<int[]>();
        List<String> replacements = new ArrayList<String>();
        Matcher matcher = Pattern.compile("\\btexelFetch\\s*\\(").matcher(text);
        while (matcher.find()) {
            int open = text.indexOf('(', matcher.end() - 1);
            int close = matchingParen(text, open);
            if (close < 0) {
                return null;
            }
            String[] arguments = splitArguments(text.substring(open + 1, close));
            if (arguments.length != 3) {
                continue;
            }
            String sampler = arguments[0].trim();
            if (!OIT_ATTACHMENTS.containsKey(sampler)) {
                continue;
            }
            if (!arguments[2].trim().equals("0")
                    || !isFragmentPixelExpression(text, arguments[1].trim(), matcher.start())) {
                // 旧代码可以读别的像素，subpassInput 只能读当前片元，无法等价迁移。
                return null;
            }
            ranges.add(new int[] {matcher.start(), close + 1});
            replacements.add("subpassLoad(" + sampler + ")");
        }
        return applyReplacements(text, ranges, replacements);
    }

    private static String rewriteTransmittanceCalls(String text) {
        List<int[]> ranges = new ArrayList<int[]>();
        List<String> replacements = new ArrayList<String>();
        Matcher matcher = Pattern.compile("\\bsampleTransmittance\\s*\\(").matcher(text);
        while (matcher.find()) {
            int lineStart = text.lastIndexOf('\n', matcher.start()) + 1;
            if (DEFINITION.matcher(text.substring(lineStart, matcher.start())).matches()) {
                continue;
            }
            int open = text.indexOf('(', matcher.end() - 1);
            int close = matchingParen(text, open);
            if (close < 0) {
                return null;
            }
            String[] arguments = splitArguments(text.substring(open + 1, close));
            if (arguments.length != 3) {
                continue;
            }
            if (!isFragmentPixelExpression(text, arguments[0].trim(), matcher.start())) {
                return null;
            }
            ranges.add(new int[] {matcher.start(), close + 1});
            replacements.add("sampleTransmittance(" + arguments[1].trim() + ", " + arguments[2].trim() + ")");
        }
        return applyReplacements(text, ranges, replacements);
    }

    private static String rewriteTransmittanceDefinition(String text) {
        Matcher matcher = Pattern.compile("(?m)^([ \\t]*)([A-Za-z0-9_]+)\\s+sampleTransmittance\\s*\\(\\s*ivec2\\s+([A-Za-z0-9_]+)\\s*,\\s*")
                .matcher(text);
        if (!matcher.find()) {
            return text;
        }
        String parameter = matcher.group(3);
        String migrated = text.substring(0, matcher.start()) + matcher.group(1) + matcher.group(2)
                + " sampleTransmittance(" + text.substring(matcher.end());
        Matcher body = Pattern.compile("\\bsampleTransmittance\\s*\\(").matcher(migrated);
        int open = -1;
        while (body.find()) {
            int candidate = migrated.indexOf('(', body.end() - 1);
            int lineStart = migrated.lastIndexOf('\n', body.start()) + 1;
            if (!DEFINITION.matcher(migrated.substring(lineStart, body.start())).matches()) {
                continue;
            }
            int brace = migrated.indexOf('{', candidate);
            if (brace < 0) {
                return null;
            }
            open = brace;
            break;
        }
        if (open < 0) {
            return null;
        }
        int close = matchingBrace(migrated, open);
        if (close < 0) {
            return null;
        }
        if (Pattern.compile("\\b" + Pattern.quote(parameter) + "\\b")
                .matcher(stripComments(migrated.substring(open, close))).find()) {
            // 函数体还在用被删掉的参数，删参数会编译失败。
            return null;
        }
        return migrated;
    }

    private static boolean hasOldOitForm(String text) {
        String code = stripComments(text);
        for (String name : OIT_ATTACHMENTS.keySet()) {
            if (Pattern.compile("uniform\\s+sampler2D\\s+" + name + "\\b").matcher(code).find()
                    || Pattern.compile("texelFetch\\s*\\(\\s*" + name + "\\b").matcher(code).find()) {
                return true;
            }
        }
        return hasCallWithArity(code, "sampleTransmittance", 3);
    }

    private static boolean isFragmentPixelExpression(String text, String expression, int at) {
        String candidate = expression.trim();
        if (candidate.matches("ivec2\\s*\\(\\s*gl_FragCoord(\\.xy)?\\s*\\)")) {
            return true;
        }
        if (!candidate.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            return false;
        }
        Matcher assignment = Pattern.compile("\\bivec2\\s+" + Pattern.quote(candidate) + "\\s*=\\s*([^;]+);")
                .matcher(text);
        int count = 0;
        String value = null;
        while (assignment.find()) {
            count++;
            value = assignment.group(1);
        }
        if (count == 1 && value != null
                && value.trim().matches("ivec2\\s*\\(\\s*gl_FragCoord(\\.xy)?\\s*\\)")) {
            return true;
        }
        return candidate.equals(enclosingIvec2Parameter(text, at));
    }

    /** 调用点所在函数的第一个 ivec2 参数名（旧 OIT 里就是片元坐标）。 */
    private static String enclosingIvec2Parameter(String text, int callIndex) {
        Matcher matcher = Pattern.compile("\\b[A-Za-z0-9_]+\\s+[A-Za-z0-9_]+\\s*\\(([^)]*)\\)\\s*\\{")
                .matcher(text);
        String parameters = null;
        while (matcher.find() && matcher.start() < callIndex) {
            parameters = matcher.group(1);
        }
        if (parameters == null) {
            return null;
        }
        Matcher parameter = Pattern.compile("(?:const\\s+)?ivec2\\s+([A-Za-z0-9_]+)").matcher(parameters);
        return parameter.find() ? parameter.group(1) : null;
    }

    // ------------------------------------------------------------------
    // 水遮罩与 blit_depth
    // ------------------------------------------------------------------

    private static void migrateWaterMask(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, WATER_MASK);
        if (file == null) {
            return;
        }
        String text = workspace.readText(file, CONTEXT);
        if (text == null) {
            return;
        }
        boolean unchanged = isOldVanilla(text, OLD_WATER_MASK);
        workspace.deleteFile(file);
        if (!unchanged) {
            workspace.warnFormat(FORMAT, file, "the water mask now writes the fragment depth into an R32_FLOAT "
                    + "target; the old colour output has no equivalent, so it was removed and the vanilla stage applies.");
        }
    }

    private static void removeBlitDepth(UpgradeWorkspace workspace) throws IOException {
        String file = findFolded(workspace, BLIT_DEPTH);
        if (file == null) {
            return;
        }
        workspace.deleteFile(file);
        workspace.warnFormat(FORMAT, file, "103.0 has no pipeline that reads core/blit_depth any more (the depth "
                + "bounds blit uses core/blit_depth_bounds with an input attachment), so this override has no consumer "
                + "and was removed.");
    }

    private static void verifyOitContract(UpgradeWorkspace workspace) throws IOException {
        List<String> files = new ArrayList<String>(workspace.files());
        String prefix = UpgradeWorkspace.fold(SHADERS);
        for (String file : files) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(prefix)
                    || !(folded.endsWith(".glsl") || folded.endsWith(".vsh") || folded.endsWith(".fsh"))) {
                continue;
            }
            String text = workspace.readText(file, CONTEXT);
            if (text == null) {
                continue;
            }
            if (hasOldOitForm(text)) {
                workspace.deleteFile(file);
                workspace.warnFormat(FORMAT, file, "the 103.0 OIT contract reads the attachments through subpassLoad "
                        + "and sampleTransmittance takes no pixel coordinate; this file still uses the old form, so it "
                        + "was removed and the vanilla version applies.");
            }
        }
    }

    // ------------------------------------------------------------------
    // 通用工具
    // ------------------------------------------------------------------

    private static boolean isOldVanilla(String text, String oldVanilla) {
        return normalise(text).equals(normalise(oldVanilla));
    }

    private static String normalise(String text) {
        StringBuilder result = new StringBuilder();
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        for (String line : lines) {
            int end = line.length();
            while (end > 0 && Character.isWhitespace(line.charAt(end - 1))) {
                end--;
            }
            result.append(line, 0, end).append('\n');
        }
        return result.toString().trim();
    }

    private static String replaceWord(String text, String word, String replacement) {
        return Pattern.compile("\\b" + Pattern.quote(word) + "\\b").matcher(text).replaceAll(Matcher.quoteReplacement(replacement));
    }

    private static String applyReplacements(String text, List<int[]> ranges, List<String> replacements) {
        StringBuilder result = new StringBuilder(text);
        for (int i = ranges.size() - 1; i >= 0; i--) {
            int[] range = ranges.get(i);
            result.replace(range[0], range[1], replacements.get(i));
        }
        return result.toString();
    }

    private static boolean hasCallWithArity(String text, String name, int arity) {
        Matcher matcher = Pattern.compile("\\b" + Pattern.quote(name) + "\\s*\\(").matcher(text);
        while (matcher.find()) {
            int open = text.indexOf('(', matcher.end() - 1);
            int lineStart = text.lastIndexOf('\n', matcher.start()) + 1;
            if (DEFINITION.matcher(text.substring(lineStart, matcher.start())).matches()) {
                continue;
            }
            int close = matchingParen(text, open);
            if (close > open && argumentCount(text.substring(open + 1, close)) == arity) {
                return true;
            }
        }
        return false;
    }

    private static int matchingParen(String text, int open) {
        return matching(text, open, '(', ')');
    }

    private static int matchingBrace(String text, int open) {
        return matching(text, open, '{', '}');
    }

    private static int matching(String text, int open, char start, char end) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == start) {
                depth++;
            } else if (c == end) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String[] splitArguments(String arguments) {
        if (arguments.trim().isEmpty()) {
            return new String[0];
        }
        List<String> parts = new ArrayList<String>();
        int start = 0;
        int depth = 0;
        for (int i = 0; i < arguments.length(); i++) {
            char c = arguments.charAt(i);
            if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(arguments.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(arguments.substring(start));
        return parts.toArray(new String[parts.size()]);
    }

    private static int argumentCount(String arguments) {
        return splitArguments(arguments).length;
    }

    /** 注释替换成空格但保留换行，避免把注释里的示例当成代码。 */
    private static String stripComments(String text) {
        StringBuilder result = new StringBuilder(text.length());
        boolean lineComment = false;
        boolean blockComment = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            char next = i + 1 < text.length() ? text.charAt(i + 1) : '\0';
            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                    result.append(c);
                } else {
                    result.append(' ');
                }
            } else if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    result.append("  ");
                    i++;
                } else {
                    result.append(c == '\n' ? '\n' : ' ');
                }
            } else if (c == '/' && next == '/') {
                lineComment = true;
                result.append("  ");
                i++;
            } else if (c == '/' && next == '*') {
                blockComment = true;
                result.append("  ");
                i++;
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    private static String indentation(String line) {
        int end = 0;
        while (end < line.length() && (line.charAt(end) == ' ' || line.charAt(end) == '\t')) {
            end++;
        }
        return line.substring(0, end);
    }

    private static String stripCarriageReturn(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    private static String join(List<String> lines, String newline) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            result.append(lines.get(i));
            if (i < lines.size() - 1) {
                result.append(newline);
            }
        }
        return result.toString();
    }

    private static String newline(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    private static String findFolded(UpgradeWorkspace workspace, String expected) throws IOException {
        String folded = UpgradeWorkspace.fold(expected);
        for (String file : workspace.files()) {
            if (UpgradeWorkspace.fold(file).equals(folded)) {
                return file;
            }
        }
        return null;
    }
}
