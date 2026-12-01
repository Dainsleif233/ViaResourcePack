package top.syshub.viarp.convert.classic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;

/** 声音定义的注册 ID 与 OGG 资源 ID 是两个独立的空间。 */
final class ClassicSoundUpgrades {

    private static final String MINECRAFT = "minecraft";
    private static final String VANILLA = "assets/" + MINECRAFT + "/";
    private static final String SOUND_DEFINITION = "/sounds.json";

    private ClassicSoundUpgrades() {
    }

    static void migrateLegacyFiles(UpgradeWorkspace workspace) throws IOException {
        String table = "/viarp/migrations/classic/format-2-sound-files.tsv";
        Map<String, String> paths = MigrationTables.readMappings(table,
                "(?:sound|records|music)/[A-Za-z0-9_./-]+\\." + "ogg", "sounds/[A-Za-z0-9_./-]+\\." + "ogg");
        List<String> files = workspace.files();
        Set<String> occupied = workspace.foldedFiles();
        Map<String, String> moves = new java.util.LinkedHashMap<String, String>();
        for (String file : files) {
            if (!file.startsWith(VANILLA)) {
                continue;
            }
            String relative = file.substring(VANILLA.length());
            String mapped = paths.get(relative);
            if (mapped == null) {
                // 表外旧声音目录文件无法核实新版路径：保留原样并记录，避免静默滞留。
                if (relative.startsWith("sound/") || relative.startsWith("records/") || relative.startsWith("music/")) {
                    workspace.warnFormat(2, file, "Legacy sound path has no verified format 2 mapping; retaining original file");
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

    static void migrateEvents(UpgradeWorkspace workspace, int edge) throws IOException {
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
            if (root != null && migrateFile(workspace, file, owner, edge, root, aliases)) {
                workspace.writeText(file, Json.write(root));
            }
        }
    }

    private static boolean migrateFile(UpgradeWorkspace workspace, String file, String owner, int edge,
                                       Map<String, Object> root, Map<String, String> aliases) {
        boolean changed = false;
        for (String key : new ArrayList<String>(root.keySet())) {
            Map<String, Object> event = JsonAccess.object(root.get(key));
            if (event == null) {
                continue;
            }
            changed |= migrateReferences(workspace, file, owner, edge, event, aliases);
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
                                             Map<String, Object> event, Map<String, String> aliases) {
        if (!(event.get("sounds") instanceof List)) {
            return false;
        }
        boolean changed = false;
        List<Object> sounds = (List<Object>) event.get("sounds");
        for (int index = 0; index < sounds.size(); index++) {
            Object value = sounds.get(index);
            if (value instanceof String) {
                String previous = (String) value;
                String replacement = reference(workspace, file, owner, edge, previous, false, aliases);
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
                String replacement = reference(workspace, file, owner, edge, previous, "event".equals(type), aliases);
                if (!previous.equals(replacement)) {
                    spec.put("name", replacement);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static String reference(UpgradeWorkspace workspace, String file, String owner, int edge, String previous,
                                    boolean event, Map<String, String> aliases) {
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
        }
        return colon >= 0 || !MINECRAFT.equals(namespace) ? namespace + ":" + path : path;
    }
}
