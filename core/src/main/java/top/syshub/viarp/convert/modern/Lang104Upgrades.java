package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;

/**
 * 104.0 起客户端只接受原版包提供的 menu.custom_options* 与 menu.custom_screen_info* 语言键：
 * 非原版来源的这些键在加载时被丢弃并打日志。覆写永远不可能生效，属于没有消费者的资源，
 * 按红线 13 删除并说明原因；其他键与文件内容保持原样。
 */
final class Lang104Upgrades {

    private static final int FORMAT = 104;
    private static final String LANG = UpgradeWorkspace.fold(UpgradeWorkspace.VANILLA + "lang/");
    private static final List<String> PROTECTED = Arrays.asList("menu.custom_options", "menu.custom_screen_info");

    private Lang104Upgrades() {
    }

    static void apply(UpgradeWorkspace workspace) throws IOException {
        for (String file : new ArrayList<String>(workspace.files())) {
            String folded = UpgradeWorkspace.fold(file);
            if (!folded.startsWith(LANG) || !folded.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "Format 104 language");
            if (root == null) {
                continue;
            }
            List<String> removed = new ArrayList<String>();
            for (String key : new ArrayList<String>(root.keySet())) {
                for (String prefix : PROTECTED) {
                    if (key.startsWith(prefix)) {
                        root.remove(key);
                        removed.add(key);
                        break;
                    }
                }
            }
            if (removed.isEmpty()) {
                continue;
            }
            workspace.writeText(file, Json.write(root) + "\n");
            workspace.warnFormat(FORMAT, file, "removed " + removed.size() + " language key(s) beginning with "
                    + PROTECTED + " (" + summarize(removed) + "); the client only accepts these keys from the "
                    + "vanilla pack and drops resource-pack overrides, so they can never take effect");
        }
    }

    private static String summarize(List<String> removed) {
        if (removed.size() <= 3) {
            return String.join(", ", removed);
        }
        return removed.get(0) + ", " + removed.get(1) + ", " + removed.get(2) + ", ...";
    }
}
