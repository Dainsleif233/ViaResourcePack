package top.syshub.viarp.convert.classic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 声音定义的注册 ID 与 OGG 资源 ID 是两个独立的空间。 */
public final class ClassicSoundUpgrades {

    private static final String MINECRAFT = "minecraft";
    private static final String VANILLA = "assets/" + MINECRAFT + "/";
    private static final String SOUND_DEFINITION = "/sounds.json";

    private ClassicSoundUpgrades() {
    }

    static void migrateLegacyFiles(UpgradeWorkspace workspace) throws IOException {
        String table = "/viarp/migrations/classic/format-2-sound-files.tsv";
        Map<String, String> paths = MigrationTables.readMappings(table,
                "(?:sound|records|music)/[A-Za-z0-9_./-]+\\." + "ogg", "sounds/[A-Za-z0-9_./-]+\\." + "ogg");
        migrateSoundFiles(workspace, 2, paths, true);
    }

    /** 按发行节点表移动 OGG（表内路径相对 assets/minecraft/、含扩展名）。自定义命名空间不参与。 */
    public static void migrateSoundFiles(UpgradeWorkspace workspace, int edge, Map<String, String> paths) throws IOException {
        migrateSoundFiles(workspace, edge, paths, false);
    }

    private static void migrateSoundFiles(UpgradeWorkspace workspace, int edge, Map<String, String> paths,
                                          boolean warnUnmappedLegacy) throws IOException {
        List<String> files = workspace.files();
        Set<String> occupied = workspace.foldedFiles();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (String file : files) {
            if (!file.startsWith(VANILLA)) {
                continue;
            }
            String relative = file.substring(VANILLA.length());
            String mapped = paths.get(relative);
            if (mapped == null) {
                // 表外旧声音目录文件无法核实新版路径：保留原样并记录，避免静默滞留。
                if (warnUnmappedLegacy
                        && (relative.startsWith("sound/") || relative.startsWith("records/") || relative.startsWith("music/"))) {
                    workspace.warnFormat(edge, file, "Legacy sound path has no verified format " + edge
                            + " mapping; retaining original file");
                }
                continue;
            }
            String target = VANILLA + mapped;
            if (workspace.isOccupied(occupied, target) || moves.containsValue(target)) {
                workspace.deleteFile(file);
                continue;
            }
            moves.put(file, target);
            occupied.add(UpgradeWorkspace.fold(target));
        }
        if (!moves.isEmpty()) {
            workspace.moveFiles(moves);
        }
    }

    public static void migrateEvents(UpgradeWorkspace workspace, int edge) throws IOException {
        migrateEvents(workspace, edge, null);
    }

    /** {@code soundFiles} 提供时，同一次遍历里把 sounds 数组里指向原版命名空间的 OGG 引用改成新名——
     *  22+ 的 sounds 数组元素就是 {@code sounds/<path>.ogg} 的资源路径，文件改名后不跟着改会指向不存在的文件。 */
    public static void migrateEvents(UpgradeWorkspace workspace, int edge, Map<String, String> soundFiles)
            throws IOException {
        Map<String, String> fileAliases = new LinkedHashMap<String, String>();
        if (soundFiles != null) {
            for (Map.Entry<String, String> entry : soundFiles.entrySet()) {
                fileAliases.put(stripSoundPath(entry.getKey()), stripSoundPath(entry.getValue()));
            }
        }
        String table = "/viarp/migrations/classic/format-" + edge + "-sound-events.tsv";
        Map<String, String> aliases = MigrationTables.readMappings(table, "[A-Za-z0-9_.-]+", "[a-z0-9_.-]+");
        List<String> files = workspace.files();
        String vanillaFile = VANILLA + "sounds.json";
        Map<String, Object> vanilla = files.contains(vanillaFile)
                ? workspace.readObject(vanillaFile, "Format " + edge) : null;
        for (String file : files) {
            if (!file.matches("assets/[A-Za-z0-9_.-]+/sounds\\.json")) {
                continue;
            }
            String owner = file.substring("assets/".length(), file.length() - SOUND_DEFINITION.length());
            Map<String, Object> root = file.equals(vanillaFile) ? vanilla
                    : workspace.readObject(file, "Format " + edge);
            if (root != null && migrateFile(workspace, file, owner, edge, root, aliases, fileAliases)) {
                workspace.writeText(file, Json.write(root));
            }
        }
    }

    /** 把 {@code assets/minecraft/sounds/<path>.ogg} 与 {@code sounds/<path>.ogg} 归一到 sounds 数组里的
     *  {@code <path>} 形式（与 {@link #reference} 解析同一资源命名空间）。 */
    private static String stripSoundPath(String path) {
        String relative = MigrationTables.assetPath(path);
        if (relative == null) {
            relative = path;
        }
        if (relative.startsWith("sounds/")) {
            relative = relative.substring("sounds/".length());
        }
        return relative.endsWith(".ogg") ? relative.substring(0, relative.length() - ".ogg".length()) : relative;
    }

    private static boolean migrateFile(UpgradeWorkspace workspace, String file, String owner, int edge,
                                       Map<String, Object> root, Map<String, String> aliases,
                                       Map<String, String> fileAliases) {
        boolean changed = false;
        for (String key : new ArrayList<String>(root.keySet())) {
            Map<String, Object> event = JsonAccess.object(root.get(key));
            if (event == null) {
                continue;
            }
            changed |= migrateReferences(workspace, file, owner, edge, event, aliases, fileAliases);
            if (MINECRAFT.equals(owner) && aliases.containsKey(key)) {
                String target = aliases.get(key);
                if (!root.containsKey(target)) {
                    root.put(target, event);
                }
                root.remove(key);
                changed = true;
            }
        }
        return changed;
    }

    @SuppressWarnings("unchecked")
    private static boolean migrateReferences(UpgradeWorkspace workspace, String file, String owner, int edge,
                                             Map<String, Object> event, Map<String, String> aliases,
                                             Map<String, String> fileAliases) {
        if (!(event.get("sounds") instanceof List)) {
            return false;
        }
        boolean changed = false;
        List<Object> sounds = (List<Object>) event.get("sounds");
        for (int index = 0; index < sounds.size(); index++) {
            Object value = sounds.get(index);
            if (value instanceof String) {
                String previous = (String) value;
                String replacement = reference(workspace, file, owner, edge, previous, false, aliases, fileAliases);
                if (!previous.equals(replacement)) {
                    sounds.set(index, replacement);
                    changed = true;
                }
            } else {
                Map<String, Object> spec = JsonAccess.object(value);
                if (spec == null || !(spec.get("name") instanceof String)) {
                    continue;
                }
                Object type = spec.get("type");
                if (type != null && !"file".equals(type) && !"event".equals(type)) {
                    continue;
                }
                String previous = (String) spec.get("name");
                String replacement = reference(workspace, file, owner, edge, previous, "event".equals(type), aliases,
                        fileAliases);
                if (!previous.equals(replacement)) {
                    spec.put("name", replacement);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static String reference(UpgradeWorkspace workspace, String file, String owner, int edge, String previous,
                                    boolean event, Map<String, String> aliases, Map<String, String> fileAliases) {
        int colon = previous.indexOf(':');
        if (event && edge == 2 && colon >= 0) {
            // 格式 1 原版把显式前缀作为事件路径的一部分，并不按后来的 ResourceLocation 解析。
            workspace.warnFormat(edge, file, "Unrewritten event reference with explicit prefix from format 1: " + previous);
            return previous;
        }
        String namespace = colon < 0 ? (edge == 2 ? owner : MINECRAFT) : previous.substring(0, colon);
        String path = previous.substring(colon + 1);
        if (!namespace.matches("[A-Za-z0-9_.-]+") || !path.matches("[A-Za-z0-9/_.-]+")) {
            return previous;
        }
        if (event && MINECRAFT.equals(namespace)) {
            path = aliases.getOrDefault(path, path);
        } else if (!event && fileAliases != null && MINECRAFT.equals(namespace)) {
            // OGG 改名的引用侧：原版命名空间的音效路径跟着文件一起改名，自定义命名空间的音效路径不动。
            String soundPath = path.endsWith(".ogg") ? path.substring(0, path.length() - ".ogg".length()) : path;
            String mapped = fileAliases.get(soundPath);
            if (mapped != null) {
                path = path.endsWith(".ogg") ? mapped + ".ogg" : mapped;
            }
        }
        return colon >= 0 || !MINECRAFT.equals(namespace) ? namespace + ":" + path : path;
    }
}
