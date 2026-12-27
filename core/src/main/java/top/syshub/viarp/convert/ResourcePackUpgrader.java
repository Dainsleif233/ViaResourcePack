package top.syshub.viarp.convert;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import top.syshub.viarp.convert.classic.ClassicPackUpgrades;
import top.syshub.viarp.convert.intermediate.IntermediatePackUpgrades;
import top.syshub.viarp.convert.legacy.LegacyTextureUpgrade;
import top.syshub.viarp.convert.modern.ModernPackUpgrades;
import top.syshub.viarp.ViaRpLog;
import top.syshub.viarp.io.ResourceFileView;
import top.syshub.viarp.pack.PackFormat;
import top.syshub.viarp.pack.PackMetadata;

/** 升级内部工作树：固定原版源格式视图，逐节点迁移，最后才发布新的格式声明。 */
public final class ResourcePackUpgrader {

    private ResourcePackUpgrader() {
    }

    public static boolean canUpgrade(PackFormat from, PackFormat target) {
        return PackFormatHistory.knows(from) && PackFormatHistory.knows(target)
                && from.compareTo(target) < 0 && target.compareTo(PackFormatHistory.LAST_CLIENT_TARGET) <= 0;
    }

    public static List<String> upgrade(Path workDir, PackInput source, PackFormat target, boolean verbose) throws IOException {
        UpgradeSession session = prepare(workDir, source, target, verbose);
        session.flushPendingWrites();
        return session.warnings();
    }

    /** 完成逐节点迁移但保留有界文本增量，供资源视图发布器直接消费。 */
    public static UpgradeSession prepare(Path workDir, PackInput source, PackFormat target, boolean verbose) throws IOException {
        return prepare(new UpgradeWorkspace(workDir, true), source, target, verbose);
    }

    /** 从只读目录源创建按需物化的工作区；未被 Path 读取或修改的资源不复制到工作树。 */
    public static UpgradeSession prepareDirectory(Path sourceDirectory, Path workDir, PackInput source,
                                                  PackFormat target, boolean verbose) throws IOException {
        Path normalizedSource = sourceDirectory.toAbsolutePath().normalize();
        Path normalizedWork = workDir.toAbsolutePath().normalize();
        if (normalizedSource.startsWith(normalizedWork) || normalizedWork.startsWith(normalizedSource)) {
            throw new IOException("Resource source and workspace must not overlap");
        }
        java.nio.file.Files.createDirectories(normalizedWork);
        WorkspaceSource indexedSource = new DirectoryWorkspaceSource(normalizedSource);
        try {
            return prepare(new UpgradeWorkspace(normalizedWork, indexedSource, true), source, target, verbose);
        } catch (IOException | RuntimeException failure) {
            closeAfterFailure(indexedSource, failure);
            throw failure;
        }
    }

    /** 从 ZIP 中心目录建立只读资源索引；未被 Path 访问的条目不会解压到工作树。 */
    public static UpgradeSession prepareZip(Path archive, Path workDir, PackInput source,
                                            PackFormat target, boolean verbose) throws IOException {
        Path normalizedArchive = archive.toAbsolutePath().normalize();
        Path normalizedWork = workDir.toAbsolutePath().normalize();
        if (normalizedArchive.startsWith(normalizedWork) || normalizedWork.startsWith(normalizedArchive)) {
            throw new IOException("Resource source and workspace must not overlap");
        }
        java.nio.file.Files.createDirectories(normalizedWork);
        WorkspaceSource indexedSource = new ZipWorkspaceSource(normalizedArchive);
        try {
            return prepare(new UpgradeWorkspace(normalizedWork, indexedSource, true), source, target, verbose);
        } catch (IOException | RuntimeException failure) {
            closeAfterFailure(indexedSource, failure);
            throw failure;
        }
    }

    private static void closeAfterFailure(WorkspaceSource source, Throwable failure) {
        try {
            source.close();
        } catch (IOException closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    private static UpgradeSession prepare(UpgradeWorkspace pack, PackInput source, PackFormat target,
                                          boolean verbose) throws IOException {
        PackFormat from = source.format();
        if (!source.canUpgradeTo(target) || !canUpgrade(from, target)) {
            throw new IOException("No upward route from " + from + " to " + target);
        }
        PackMetadata metadata = source.metadata();
        if (metadata != null) {
            projectOverlays(pack, metadata.overlaysFor(from));
        }
        List<PackFormat> route = PackFormatHistory.route(from, target);
        if (verbose) {
            // config 已主动开启详细日志，不要求另外开启 Minecraft 的 DEBUG 级别。
            ViaRpLog.info("Resource pack migration route: {} -> {}", from, route);
        }
        for (PackFormat entered : route) {
            if (entered.equals(PackFormatHistory.LOOSE_TEXTURES)) {
                LegacyTextureUpgrade.unstitch(pack);
            } else if (entered.major() == 1) {
                LegacyTextureUpgrade.toResourcePack(pack);
            } else if (entered.major() < 18) {
                ClassicPackUpgrades.apply(entered, pack);
            } else if (entered.major() < 65) {
                IntermediatePackUpgrades.apply(entered, pack);
            } else {
                ModernPackUpgrades.apply(entered, pack);
            }
        }
        // 对旧纹理包，格式 1 步骤负责从 pack.txt 生成原有描述。
        String migratedText = pack.readText("pack.mcmeta", "Upgrade result");
        if (migratedText == null) {
            throw new IOException("Cannot verify migrated pack.mcmeta");
        }
        PackMetadata migrated = PackMetadata.parse(migratedText);
        pack.writeText("pack.mcmeta", migrated.withProjectedOverlays(target));
        return new UpgradeSession(pack);
    }

    /** 迁移后的逻辑视图；调用方应在发布完成后丢弃工作区。 */
    public static final class UpgradeSession {
        private final UpgradeWorkspace workspace;

        private UpgradeSession(UpgradeWorkspace workspace) {
            this.workspace = workspace;
        }

        public ResourceFileView resources() {
            return workspace;
        }

        public List<String> warnings() {
            return workspace.warnings();
        }

        public void flushPendingWrites() throws IOException {
            workspace.flushPendingWrites();
        }

        public void materializeAll() throws IOException {
            workspace.materializeAll();
        }

        public void close() throws IOException {
            workspace.closeSource();
        }
    }

    private static void projectOverlays(UpgradeWorkspace pack, List<String> active) throws IOException {
        if (active.isEmpty()) {
            return;
        }
        Map<String, Integer> order = new HashMap<String, Integer>();
        Map<String, String> names = new HashMap<String, String>();
        for (int i = 0; i < active.size(); i++) {
            String name = active.get(i);
            requireSamePath(names, name, name);
            order.put(name, i);
        }

        // 只扫描一次工作树；同路径的精确覆盖只复制声明顺序上的最终赢家。
        List<String> entries = pack.entries(true);
        Map<String, String> sources = new LinkedHashMap<String, String>();
        for (String entry : entries) {
            int separator = entry.indexOf('/');
            if (separator < 0 || entry.endsWith("/")) {
                continue;
            }
            String layer = entry.substring(0, separator);
            String declared = names.get(layer.toLowerCase(Locale.ROOT));
            String destination = entry.substring(separator + 1);
            if (declared == null || !isAssetsPath(destination)) {
                continue;
            }
            if (!layer.equals(declared) || !destination.startsWith("assets/")) {
                throw new IOException("Ambiguous overlay asset path collision: " + declared + " vs " + entry);
            }
            String previous = sources.get(destination);
            if (previous == null || order.get(layer) > order.get(previous.substring(0, previous.indexOf('/')))) {
                sources.put(destination, entry);
            }
        }
        if (sources.isEmpty()) {
            return;
        }

        // 不把不同大小写或文件/目录重名误当原版的精确覆盖。任何碰撞都在第一次复制前失败。
        Map<String, String> layout = new HashMap<String, String>();
        for (String entry : entries) {
            if (isAssetsPath(entry)) {
                registerPath(layout, entry);
            }
        }
        for (String destination : sources.keySet()) {
            String part = destination;
            while (registerPath(layout, part)) {
                int last = part.lastIndexOf('/', part.length() - 2);
                if (last < 0) {
                    break;
                }
                part = part.substring(0, last + 1);
            }
        }
        for (Map.Entry<String, String> source : sources.entrySet()) {
            pack.copyFileReplacing(source.getValue(), source.getKey());
        }
    }

    private static boolean isAssetsPath(String path) {
        return "assets".equalsIgnoreCase(path) || path.regionMatches(true, 0, "assets/", 0, 7);
    }

    private static boolean registerPath(Map<String, String> layout, String path) throws IOException {
        String key = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return requireSamePath(layout, key, path);
    }

    private static boolean requireSamePath(Map<String, String> paths, String key, String path) throws IOException {
        String previous = paths.putIfAbsent(key.toLowerCase(Locale.ROOT), path);
        if (previous != null && !previous.equals(path)) {
            throw new IOException("Ambiguous overlay asset path collision: " + previous + " vs " + path);
        }
        return previous == null;
    }
}
