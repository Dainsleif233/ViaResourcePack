package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 72：terrain 程序的 uniform 来源从 DynamicTransforms 改为 ChunkSection（+ Globals），
 * 并且 Globals 块首新增摄像机坐标。
 *
 * <p>72.0（25w44a）的 terrain 管线只提供 Projection 与 ChunkSection，不再上传 DynamicTransforms；
 * include/dynamictransforms.glsl 本身没有变化，所以包内旧覆写仍能编译，但 ModelOffset/ColorModulator
 * 等成员会读到 0（或残留数据）：地形不可见、所有区块叠在原点或全黑。只在固定行可证明时做等价改写，
 * 其余情况告警保留。</p>
 *
 * <p>Globals 在块首插入 ivec3 CameraBlockPos 与 vec3 CameraOffset，按 std140 既有成员整体后移
 * 32 字节；旧副本只有在块内严格是原版四个成员时才插入两行。</p>
 */
final class Shader72Upgrades {

    private static final int FORMAT = 72;
    private static final String CORE = UpgradeWorkspace.VANILLA + "shaders/core/";
    private static final String TERRAIN_VSH = CORE + "terrain.vsh";
    private static final String TERRAIN_FSH = CORE + "terrain.fsh";
    private static final String GLOBALS = UpgradeWorkspace.VANILLA + "shaders/include/globals.glsl";
    private static final String DYNAMIC_IMPORT = "#moj_import <minecraft:dynamictransforms.glsl>";
    private static final String GLOBALS_IMPORT = "#moj_import <minecraft:globals.glsl>";
    private static final String CHUNKSECTION_IMPORT = "#moj_import <minecraft:chunksection.glsl>";
    private static final String OLD_POSITION = "vec3 pos = Position + ModelOffset;";
    private static final String NEW_POSITION = "vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;";
    private static final String OLD_COLOR = "vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;";
    private static final String NEW_COLOR = "vec4 color = texture(Sampler0, texCoord0) * vertexColor;";
    private static final Pattern MEMBER = Pattern.compile("\\b(?:ModelOffset|ColorModulator|TextureMat)\\b");
    private static final Pattern BLOCK_START = Pattern.compile("^\\s*layout\\s*\\(\\s*std140\\s*\\)\\s*uniform\\s+Globals\\s*\\{");
    private static final Pattern BLOCK_END = Pattern.compile("^\\s*}\\s*;\\s*$");
    private static final List<String> OLD_GLOBALS = Arrays.asList(
            "vec2 ScreenSize;", "float GlintAlpha;", "float GameTime;", "int MenuBlurRadius;");
    private static final String CAMERA_BLOCK_POS = "ivec3 CameraBlockPos;";
    private static final String CAMERA_OFFSET = "vec3 CameraOffset;";

    private Shader72Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        migrateTerrainVertex(workspace);
        migrateTerrainFragment(workspace);
        migrateGlobals(workspace);
    }

    /** terrain.vsh 的 ModelOffset 来自 DynamicTransforms；新管线只给 ChunkSection 与 Globals。 */
    private static void migrateTerrainVertex(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(TERRAIN_VSH)) {
            return;
        }
        String text = workspace.readText(TERRAIN_VSH, "Format " + FORMAT);
        if (text == null) {
            return;
        }
        String code = stripComments(text);
        if (code.contains("ChunkPosition")) {
            return;
        }
        boolean oldPosition = code.contains(OLD_POSITION);
        if (!oldPosition && !MEMBER.matcher(code).find()) {
            return;
        }
        if (!code.contains(DYNAMIC_IMPORT) || !oldPosition
                || MEMBER.matcher(code.replace(OLD_POSITION, " ")).find()) {
            workspace.warnFormat(FORMAT, TERRAIN_VSH,
                    "reads DynamicTransforms members that the terrain program no longer provides; "
                            + "merge the ChunkSection/Globals contract manually or delete the override");
            return;
        }
        String migrated = replaceLine(text, DYNAMIC_IMPORT, GLOBALS_IMPORT + "\n" + CHUNKSECTION_IMPORT);
        migrated = replaceLine(migrated, OLD_POSITION, NEW_POSITION);
        workspace.writeText(TERRAIN_VSH, migrated);
        workspace.warnFormat(FORMAT, TERRAIN_VSH,
                "rewrote the DynamicTransforms import and the chunk position line; "
                        + "the terrain program now provides ChunkSection and Globals");
    }

    /** terrain.fsh 的 ColorModulator 来自 DynamicTransforms；新管线不再提供。 */
    private static void migrateTerrainFragment(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(TERRAIN_FSH)) {
            return;
        }
        String text = workspace.readText(TERRAIN_FSH, "Format " + FORMAT);
        if (text == null) {
            return;
        }
        String code = stripComments(text);
        if (code.contains("ChunkVisibility")) {
            return;
        }
        if (!MEMBER.matcher(code).find()) {
            return;
        }
        if (!code.contains(OLD_COLOR) || MEMBER.matcher(code.replace(OLD_COLOR, " ")).find()) {
            workspace.warnFormat(FORMAT, TERRAIN_FSH,
                    "reads DynamicTransforms members that the terrain program no longer provides; "
                            + "merge the ChunkSection contract manually or delete the override");
            return;
        }
        String migrated = replaceLine(text, OLD_COLOR, NEW_COLOR);
        if (migrated.contains(DYNAMIC_IMPORT)) {
            migrated = replaceLine(migrated, DYNAMIC_IMPORT, CHUNKSECTION_IMPORT);
        }
        workspace.writeText(TERRAIN_FSH, migrated);
        workspace.warnFormat(FORMAT, TERRAIN_FSH,
                "removed the unbound ColorModulator and pointed the import at ChunkSection; "
                        + "the terrain program no longer provides DynamicTransforms");
    }

    /** Globals 块首新增两个成员，旧副本的 std140 偏移整体后移 32 字节。 */
    private static void migrateGlobals(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile(GLOBALS)) {
            return;
        }
        String text = workspace.readText(GLOBALS, "Format " + FORMAT);
        if (text == null) {
            return;
        }
        boolean hasPosition = text.contains(CAMERA_BLOCK_POS);
        boolean hasOffset = text.contains(CAMERA_OFFSET);
        if (hasPosition && hasOffset) {
            return;
        }
        List<String> lines = new ArrayList<String>(Arrays.asList(text.replace("\r\n", "\n").split("\n", -1)));
        int start = indexOf(lines, BLOCK_START, 0);
        if (start < 0) {
            return;
        }
        int end = indexOf(lines, BLOCK_END, start);
        if (end < 0) {
            workspace.warnFormat(FORMAT, GLOBALS,
                    "Globals block is not terminated; the std140 layout cannot be verified - merge "
                            + "CameraBlockPos and CameraOffset manually");
            return;
        }
        List<String> members = new ArrayList<String>();
        String indent = "    ";
        for (int i = start + 1; i < end; i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("//")) {
                continue;
            }
            if (members.isEmpty()) {
                indent = line.substring(0, line.indexOf(trimmed));
            }
            members.add(trimmed);
        }
        if (hasPosition || hasOffset || !members.equals(OLD_GLOBALS)) {
            workspace.warnFormat(FORMAT, GLOBALS,
                    "Globals block differs from the original layout; ScreenSize/GlintAlpha/GameTime/"
                            + "MenuBlurRadius shifted by 32 bytes - merge CameraBlockPos and CameraOffset "
                            + "manually or delete the override");
            return;
        }
        lines.add(start + 1, indent + CAMERA_OFFSET);
        lines.add(start + 1, indent + CAMERA_BLOCK_POS);
        workspace.writeText(GLOBALS, String.join("\n", lines));
        workspace.warnFormat(FORMAT, GLOBALS,
                "inserted CameraBlockPos and CameraOffset at the head of the Globals block; "
                        + "the engine writes the new std140 layout");
    }

    private static int indexOf(List<String> lines, Pattern pattern, int from) {
        for (int i = from; i < lines.size(); i++) {
            if (pattern.matcher(lines.get(i)).find()) {
                return i;
            }
        }
        return -1;
    }

    private static String replaceLine(String text, String oldLine, String newLines) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().equals(oldLine)) {
                continue;
            }
            String indent = lines[i].substring(0, lines[i].indexOf(oldLine));
            lines[i] = indent + newLines.replace("\n", "\n" + indent);
        }
        return String.join("\n", lines);
    }

    private static String stripComments(String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
    }
}
