package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;

/**
 * 格式 77.0（26.1-snapshot-2）：原版实体贴图统一挪进各自的实体子目录
 * （例如 {@code entity/bat.png -> entity/bat/bat.png}）。
 *
 * <p>表里的旧名是 76.0 的路径，也就是格式 50/51/53 迁移之后的名字
 * （{@code temperate_pig}/{@code temperate_cow}/{@code temperate_chicken}/{@code sheep_wool}）；
 * 迁移按节点顺序执行，77.0 永远晚于它们，所以直接用迁移后的旧名是安全的。</p>
 *
 * <p>兔子例外：成人兔子模型被重建（画布 64×32 -> 64×64，UV 布局不同），旧贴图的像素无法
 * 映射到新模型上，按红线 13「改不了就删」直接删除，而不是改名到 {@code rabbit_*.png}。</p>
 */
public final class EntityTextureMoves77Upgrade {

    private static final String TABLE = "/viarp/migrations/modern/format-77-entity-textures.tsv";

    /** 成人兔子模型重建后不再兼容的旧贴图（相对 entity/rabbit 的文件名，不含扩展名）。 */
    private static final List<String> REBUILT_RABBIT_TEXTURES = Arrays.asList(
            "brown", "white", "black", "gold", "salt", "white_splotched", "toast", "caerbannog");

    private EntityTextureMoves77Upgrade() {
    }

    public static void apply(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> moves = MigrationTables.readMappings(TABLE, "[a-z0-9_./-]+", "[a-z0-9_./-]+");
        Set<String> paths = workspace.foldedFiles();
        for (Map.Entry<String, String> move : moves.entrySet()) {
            moveTexture(workspace, paths, move.getKey(), move.getValue());
        }
        for (String variant : REBUILT_RABBIT_TEXTURES) {
            String legacy = UpgradeWorkspace.VANILLA + "textures/entity/rabbit/" + variant + ".png";
            if (!workspace.hasFile(legacy) && !workspace.hasFile(legacy + ".mcmeta")) {
                continue;
            }
            workspace.deleteFile(legacy);
            workspace.deleteFile(legacy + ".mcmeta");
            workspace.warnFormat(77, legacy, "the adult rabbit model was rebuilt with a different texture layout, "
                    + "so the legacy texture cannot be mapped onto it; removed the file");
        }
    }

    private static void moveTexture(UpgradeWorkspace workspace, Set<String> paths, String from, String to)
            throws IOException {
        String source = UpgradeWorkspace.VANILLA + "textures/" + from + ".png";
        String target = UpgradeWorkspace.VANILLA + "textures/" + to + ".png";
        move(workspace, paths, source, target);
        move(workspace, paths, source + ".mcmeta", target + ".mcmeta");
    }

    private static void move(UpgradeWorkspace workspace, Set<String> paths, String from, String to) throws IOException {
        if (!workspace.hasFile(from)) {
            return;
        }
        if (workspace.isOccupied(paths, to)) {
            // 目标处已有文件：作者提前做了适配，按红线 13 删除旧文件，不覆盖目标。
            workspace.deleteFile(from);
            paths.remove(UpgradeWorkspace.fold(from));
            return;
        }
        workspace.copyFile(from, to);
        workspace.deleteFile(from);
        paths.remove(UpgradeWorkspace.fold(from));
        paths.add(UpgradeWorkspace.fold(to));
    }
}
