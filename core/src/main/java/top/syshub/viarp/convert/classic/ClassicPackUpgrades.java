package top.syshub.viarp.convert.classic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.convert.classic.ClassicAssetRewriter.ResourceId;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.json.JsonException;
import top.syshub.viarp.pack.PackFormat;

/** 仅执行有原版依据的迁移子集；依据见 docs/research/classic-pack-formats.md。 */
public final class ClassicPackUpgrades {

    private static final String VANILLA = UpgradeWorkspace.VANILLA;
    private static final String REALMS_CHECKMARK = "assets/realms/textures/gui/realms/checkmark.png";
    private static final String GUI_CHECKMARK = VANILLA + "textures/gui/checkmark.png";
    private static final String GUI_CHECKMARK_SPRITE = VANILLA + "textures/gui/sprites/icon/checkmark.png";
    private static final String GUI_VILLAGER2 = VANILLA + "textures/gui/container/villager2.png";
    private static final String GUI_VILLAGER = VANILLA + "textures/gui/container/villager.png";
    private static final String BLOCK_ATLAS = VANILLA + "atlases/blocks.json";
    private static final String EARLY_TEXTURE_TABLE = "/viarp/migrations/classic/format-2-early-textures.tsv";
    private static final Map<String, String> PATH_TEXTURES = MigrationTables.pairs(
            "block/grass_path_top", "block/dirt_path_top", "block/grass_path_side", "block/dirt_path_side");
    private static final Map<String, String> PATH_MODELS = MigrationTables.pairs(
            "block/grass_path", "block/dirt_path", "item/grass_path", "item/dirt_path");
    private static final Map<String, String> PATH_LANG = MigrationTables.pairs(
            "block.minecraft.grass_path", "block.minecraft.dirt_path");
    /**
     * 1.20.2（23w31a）起客户端不再读取的旧 GUI 大图：官方 Slicer 的全部产出精灵落位后删除。
     * book.png 与 container/* 背景大图仍被新版读取，不在删除之列。
     */
    private static final Set<String> LEGACY_GUI_SHEETS_16 = new LinkedHashSet<String>(Arrays.asList(
            VANILLA + "textures/gui/widgets.png",
            VANILLA + "textures/gui/icons.png",
            VANILLA + "textures/gui/checkbox.png",
            VANILLA + "textures/gui/tab_button.png",
            VANILLA + "textures/gui/slider.png",
            VANILLA + "textures/gui/bars.png",
            VANILLA + "textures/gui/advancements/widgets.png",
            VANILLA + "textures/gui/advancements/tabs.png",
            VANILLA + "textures/gui/container/creative_inventory/tabs.png",
            VANILLA + "textures/gui/container/bundle.png",
            "assets/realms/textures/gui/realms/cross_icon.png",
            "assets/realms/textures/gui/realms/slot_frame.png"));

    private ClassicPackUpgrades() {
    }

    public static void apply(PackFormat entered, UpgradeWorkspace workspace) throws IOException {
        if (entered.minor() != 0) {
            return;
        }
        switch (entered.major()) {
            case 2:
                upgradeArrowTextures(workspace);
                ClassicBossBarUpgrade.apply(workspace);
                ClassicClockTextures.apply(workspace);
                upgradeModels(workspace);
                ClassicFireBlockUpgrade.apply(workspace);
                ClassicSoundUpgrades.migrateLegacyFiles(workspace);
                ClassicSoundUpgrades.migrateEvents(workspace, 2);
                break;
            case 3:
                lowercaseAssets(workspace);
                moveTexture(workspace, 3, VANILLA + "textures/entity/shulker/endergolem.png",
                        VANILLA + "textures/entity/shulker/shulker_purple.png");
                break;
            case 4:
                ClassicFlattenUpgrade.apply(workspace);
                ClassicSoundUpgrades.migrateEvents(workspace, 4);
                ClassicPaintingUpgrades.apply(workspace);
                break;
            case 5:
                upgradeEntityTextures(workspace);
                break;
            case 6:
                ClassicWallUpgrade.apply(workspace, 6);
                break;
            case 7:
                renameDirtPath(workspace);
                moveTexture(workspace, 7, VANILLA + "textures/entity/squid.png",
                        VANILLA + "textures/entity/squid/squid.png");
                break;
            case 11:
                moveTexture(workspace, 11, REALMS_CHECKMARK, GUI_CHECKMARK);
                break;
            case 12:
                ClassicCreativeTabsUpgrade.apply(workspace);
                upgradeAtlas(workspace);
                break;
            case 13:
                upgradeGlintAndSmithing(workspace);
                break;
            case 14:
                ClassicLogoUpgrade.apply(workspace, 14);
                deleteRealmsInviteIcon(workspace);
                break;
            case 15:
                ClassicUnicodeFonts.apply(workspace);
                upgradeCredits(workspace);
                deleteLegacySmithingGui(workspace);
                break;
            case 16:
                Set<String> ensuredSheets = new HashSet<String>(ClassicWidgetDetails.apply(workspace));
                moveTexture(workspace, 16, GUI_CHECKMARK, GUI_CHECKMARK_SPRITE);
                upgradeVillagerGui(workspace);
                ensuredSheets.addAll(GuiAtlasUpgrade.apply(workspace));
                deleteMigratedGuiSheets(workspace, ensuredSheets);
                break;
            case 17:
                ClassicWidgetDetails.compactSliderHandles(workspace);
                break;
            default:
                // 10 未发行；其余版本由其他迁移组负责。
                break;
        }
    }

    private static void upgradeModels(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        Map<String, String> earlyTextures = renameEarlyTextures(workspace, files);
        // builtin/generated 仍是有效的生成标记。只在整条原版父链均未被包覆盖时替换，
        // 否则可能改变继承语义，或让生成根经由包内模型（包括其他命名空间）指回自己。
        boolean vanillaGenerated = !files.contains(VANILLA + "models/item/generated.json");
        boolean vanillaHandheld = vanillaGenerated && !files.contains(VANILLA + "models/item/handheld.json");
        boolean vanillaHandheldRod = vanillaHandheld && !files.contains(VANILLA + "models/item/handheld_rod.json");
        for (String file : files) {
            if (!ClassicAssetRewriter.isAsset(file, "/models/", ".json")) {
                continue;
            }
            Map<String, Object> model = workspace.readObject(file, "Format 2");
            if (model == null) {
                continue;
            }
            Object parent = model.get("parent");
            boolean rod = file.equals(VANILLA + "models/item/fishing_rod.json");
            boolean changed = ClassicAssetRewriter.rewriteModel(model, id -> id,
                    id -> ClassicAssetRewriter.replaceVanilla(id, earlyTextures));
            if ("builtin/generated".equals(parent) || "minecraft:builtin/generated".equals(parent)) {
                boolean sword = file.equals(VANILLA + "models/item/diamond_sword.json");
                if (rod ? vanillaHandheldRod : sword ? vanillaHandheld : vanillaGenerated) {
                    String target = rod ? "item/handheld_rod" : sword ? "item/handheld" : "item/generated";
                    model.put("parent", ((String) parent).startsWith("minecraft:") ? "minecraft:" + target : target);
                    changed = true;
                }
                if (!model.containsKey("overrides")) {
                    if (file.equals(VANILLA + "models/item/bow.json")) {
                        List<Object> overrides = new ArrayList<Object>();
                        overrides.add(override("pulling", "item/bow_pulling_0", null));
                        overrides.add(override("pulling", "item/bow_pulling_1", 0.65));
                        overrides.add(override("pulling", "item/bow_pulling_2", 0.9));
                        model.put("overrides", overrides);
                        changed = true;
                    } else if (rod) {
                        List<Object> overrides = new ArrayList<Object>();
                        overrides.add(override("cast", "item/fishing_rod_cast", null));
                        model.put("overrides", overrides);
                        changed = true;
                    }
                }
            } else if ("builtin/clock".equals(parent) || "builtin/compass".equals(parent)
                    || "minecraft:builtin/clock".equals(parent) || "minecraft:builtin/compass".equals(parent)) {
                workspace.warnFormat(2, file, "Legacy clock/compass relies on dynamic frames; retaining legacy parent and texture without generating frame models");
            }
            Map<String, Object> display = JsonAccess.object(model.get("display"));
            if (display != null) {
                for (String view : new String[]{"firstperson", "thirdperson"}) {
                    if (JsonAccess.object(display.get(view)) == null) {
                        continue;
                    }
                    Object old = display.remove(view);
                    if (!display.containsKey(view + "_righthand")) {
                        display.put(view + "_righthand", old);
                    } else if (!old.equals(display.get(view + "_righthand"))) {
                        workspace.warnFormat(2, file, "Legacy " + view + " differs from explicit right-hand transform; using explicit right-hand transform");
                    }
                    if (!display.containsKey(view + "_lefthand")) {
                        workspace.warnFormat(2, file, view + " has no independent left-hand transform; using client right-hand fallback without guessing mirror parameters");
                    }
                    changed = true;
                }
            }
            if (changed) {
                workspace.writeText(file, Json.write(model));
            }
        }
    }

    private static Map<String, Object> override(String predicate, String model, Double pull) {
        Map<String, Object> predicates = new LinkedHashMap<String, Object>();
        predicates.put(predicate, 1);
        if (pull != null) {
            predicates.put("pull", pull);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("predicate", predicates);
        result.put("model", model);
        return result;
    }

    private static void upgradeArrowTextures(UpgradeWorkspace workspace) throws IOException {
        // 1.9 只换址原版 minecraft: 的箭矢贴图路径；自定义命名空间的 arrow.png 隶属其自定义实体的固定路径。
        // PNG 与 sidecar mcmeta 按同一单元判定，避免贴图换址后 sidecar 与新路径贴图错配。
        String source = VANILLA + "textures/entity/arrow.png";
        String sidecar = source + ".mcmeta";
        String target = VANILLA + "textures/entity/projectiles/arrow.png";
        boolean hasPng = workspace.hasFile(source);
        boolean hasMcmeta = workspace.hasFile(sidecar);
        if (!hasPng && !hasMcmeta) {
            return;
        }
        Set<String> occupied = workspace.foldedFiles();
        if (workspace.isPresent(occupied, target) || workspace.isPresent(occupied, target + ".mcmeta")) {
            // 新路径已被包内同名贴图占用：旧文件连同 sidecar 整体作废，由原版默认贴图兜底。
            workspace.deleteFile(source);
            workspace.deleteFile(sidecar);
            return;
        }
        Map<String, String> moves = new LinkedHashMap<String, String>();
        if (hasPng) {
            moves.put(source, target);
        }
        if (hasMcmeta) {
            moves.put(sidecar, target + ".mcmeta");
        }
        workspace.moveFiles(moves);
    }

    private static Map<String, String> renameEarlyTextures(UpgradeWorkspace workspace, List<String> files)
            throws IOException {
        Map<String, String> candidates = MigrationTables.readMappings(
                EARLY_TEXTURE_TABLE, "items/[a-z0-9_.-]+", "items/[a-z0-9_.-]+");
        Set<String> exact = new HashSet<String>(files);
        Set<String> occupied = workspace.foldedFiles();
        Map<String, String> applied = new LinkedHashMap<String, String>();
        String root = VANILLA + "textures/";
        for (Map.Entry<String, String> entry : candidates.entrySet()) {
            String source = root + entry.getKey() + ".png";
            String target = root + entry.getValue() + ".png";
            boolean hasOld = exact.contains(source) || exact.contains(source + ".mcmeta");
            boolean targetExists = workspace.isPresent(occupied, target)
                    || workspace.isPresent(occupied, target + ".mcmeta");
            if (hasOld && targetExists) {
                workspace.deleteFile(source);
                workspace.deleteFile(source + ".mcmeta");
                applied.put(entry.getKey(), entry.getValue());
            } else if (hasOld) {
                applied.put(entry.getKey(), entry.getValue());
            }
        }
        Map<String, String> moves = new LinkedHashMap<String, String>();
        ClassicAssetRewriter.scheduleTextures(moves, applied);
        workspace.moveFiles(moves);
        return applied;
    }

    private static void lowercaseAssets(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        Set<String> original = new HashSet<String>(files);
        Map<String, String> changes = new LinkedHashMap<String, String>();
        for (String file : files) {
            if (!file.startsWith("assets/")) {
                continue;
            }
            if (!file.matches("assets/[A-Za-z0-9_.-]+/[A-Za-z0-9/_.-]+")) {
                workspace.warnFormat(3, file, "Target resource ID does not support characters from source path; retaining original file");
                continue;
            }
            String target = UpgradeWorkspace.fold(file);
            if (!file.equals(target)) {
                if (original.contains(target)) {
                    workspace.deleteFile(file);
                } else {
                    changes.put(file, target);
                }
            }
        }
        workspace.moveFiles(changes);
        ClassicAssetRewriter.rewriteAssets(workspace, 3,
                id -> ClassicAssetRewriter.lowercaseId(workspace, id, "models/", ".json", original),
                id -> ClassicAssetRewriter.lowercaseId(workspace, id, "textures/", ".png", original),
                id -> lowercaseStateModelId(workspace, id, original),
                id -> id, true);
        lowerLanguageMetadata(workspace);
    }

    private static String lowercaseStateModelId(UpgradeWorkspace workspace, String id, Set<String> files) {
        ResourceId parsed = ResourceId.parse(id);
        String folder = "models/";
        if (parsed != null && !files.contains("assets/" + parsed.namespace + "/models/" + parsed.path + ".json")) {
            folder = "models/block/";
        }
        return ClassicAssetRewriter.lowercaseId(workspace, id, folder, ".json", files);
    }

    private static void lowerLanguageMetadata(UpgradeWorkspace workspace) throws IOException {
        if (!workspace.hasFile("pack.mcmeta")) {
            return;
        }
        Map<String, Object> root = workspace.readObject("pack.mcmeta", "Format 3");
        Map<String, Object> language = root == null ? null : JsonAccess.object(root.get("language"));
        if (language == null) {
            return;
        }
        Map<String, Object> normalized = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : language.entrySet()) {
            String key = entry.getKey();
            String folded = key.matches("[A-Za-z0-9_]+") ? UpgradeWorkspace.fold(key) : key;
            if (normalized.containsKey(folded)) {
                continue;
            }
            normalized.put(folded, entry.getValue());
        }
        if (!normalized.equals(language)) {
            root.put("language", normalized);
            workspace.writeText("pack.mcmeta", Json.write(root));
        }
    }

    private static void upgradeEntityTextures(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> textures = MigrationTables.pairs("entity/iron_golem", "entity/iron_golem/iron_golem");
        moveTexture(workspace, 5, VANILLA + "textures/entity/iron_golem.png",
                VANILLA + "textures/entity/iron_golem/iron_golem.png");
        ClassicAssetRewriter.rewriteAssets(workspace, 5, id -> id,
                id -> ClassicAssetRewriter.replaceVanilla(id, textures), id -> id, id -> id, false);
        ClassicEntityTextures.apply(workspace);
    }

    private static void renameDirtPath(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> changes = new LinkedHashMap<String, String>();
        ClassicAssetRewriter.scheduleTextures(changes, PATH_TEXTURES);
        ClassicAssetRewriter.schedule(changes, VANILLA + "models/", ".json", PATH_MODELS);
        ClassicAssetRewriter.schedule(changes, VANILLA + "blockstates/", ".json",
                MigrationTables.pairs("grass_path", "dirt_path"));
        safeMoveFiles(workspace, changes);
        ClassicAssetRewriter.rewriteAssets(workspace, 7,
                id -> ClassicAssetRewriter.replaceVanilla(id, PATH_MODELS),
                id -> ClassicAssetRewriter.replaceVanilla(id, PATH_TEXTURES),
                id -> ClassicAssetRewriter.replaceVanilla(id, PATH_MODELS),
                id -> PATH_LANG.getOrDefault(id, id), false);
        // 客户端语言层合并所有命名空间的 lang 文件；引用原版键的自定义 lang 也要跟随键名变更。
        for (String file : workspace.files()) {
            if (ClassicAssetRewriter.isAsset(file, "/lang/", ".json")) {
                Map<String, Object> language = workspace.readObject(file, "Format 7");
                if (language != null && ClassicAssetRewriter.renameKeys(language,
                        id -> PATH_LANG.getOrDefault(id, id))) {
                    workspace.writeText(file, Json.write(language));
                }
            }
        }
    }

    private static void safeMoveFiles(UpgradeWorkspace workspace, Map<String, String> changes) throws IOException {
        Set<String> existing = workspace.foldedFiles();
        Set<String> handled = new HashSet<String>();
        Map<String, String> actualMoves = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : changes.entrySet()) {
            String source = entry.getKey();
            String target = entry.getValue();
            if (!handled.add(source)) {
                continue;
            }
            // PNG 与同名 mcmeta 成对判定：目标侧任一文件被占用即整组作废，避免贴图换址后 sidecar 与新贴图错配。
            if (source.endsWith(".png") && changes.containsKey(source + ".mcmeta")) {
                String sidecar = source + ".mcmeta";
                String sidecarTarget = target + ".mcmeta";
                handled.add(sidecar);
                boolean hasPng = workspace.hasFile(source);
                boolean hasMcmeta = workspace.hasFile(sidecar);
                if (!hasPng && !hasMcmeta) {
                    continue;
                }
                if (workspace.isPresent(existing, target) || workspace.isPresent(existing, sidecarTarget)) {
                    workspace.deleteFile(source);
                    workspace.deleteFile(sidecar);
                    continue;
                }
                if (hasPng) {
                    actualMoves.put(source, target);
                    existing.add(UpgradeWorkspace.fold(target));
                }
                if (hasMcmeta) {
                    actualMoves.put(sidecar, sidecarTarget);
                    existing.add(UpgradeWorkspace.fold(sidecarTarget));
                }
                continue;
            }
            if (!workspace.hasFile(source)) {
                continue;
            }
            if (workspace.isPresent(existing, target)) {
                workspace.deleteFile(source);
            } else {
                actualMoves.put(source, target);
                existing.add(UpgradeWorkspace.fold(target));
            }
        }
        workspace.moveFiles(actualMoves);
    }

    /** 原版消费者换址；保留旧路径及其扩展引用，不覆盖显式目标。 */
    private static void moveTexture(UpgradeWorkspace workspace, int format, String source, String target)
            throws IOException {
        if (!workspace.hasFile(source)) {
            return;
        }
        Set<String> existing = workspace.foldedFiles();
        boolean targetExists = workspace.isPresent(existing, target) || workspace.isPresent(existing, target + ".mcmeta");
        if (targetExists) {
            workspace.deleteFile(source);
            workspace.deleteFile(source + ".mcmeta");
            return;
        }
        Map<String, String> moves = new LinkedHashMap<String, String>();
        moves.put(source, target);
        if (workspace.hasFile(source + ".mcmeta")) {
            moves.put(source + ".mcmeta", target + ".mcmeta");
        }
        workspace.moveFiles(moves);
    }

    private static void upgradeAtlas(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        Set<String> existing = new HashSet<String>(files);
        Set<String> candidates = new LinkedHashSet<String>();
        for (String file : files) {
            if (!ClassicAssetRewriter.isAsset(file, "/models/", ".json")) {
                continue;
            }
            Map<String, Object> model = workspace.readObject(file, "Format 12");
            if (model == null) {
                continue;
            }
            // 只观察模型本身的实值纹理；不会把整包的 PNG 或任意字体和 UI 填入方块图集。
            UnaryOperator<String> capture = id -> {
                ResourceId parsed = ResourceId.parse(id);
                if (parsed != null && id.equals(UpgradeWorkspace.fold(id))
                        && (!"minecraft".equals(parsed.namespace) || !"missingno".equals(parsed.path))
                        && existing.contains("assets/" + parsed.namespace + "/textures/" + parsed.path + ".png")
                        && !defaultBlockAtlas(parsed)) {
                    candidates.add(parsed.namespace + ":" + parsed.path);
                }
                return id;
            };
            ClassicAssetRewriter.rewriteModel(model, id -> id, capture);
        }
        if (!candidates.isEmpty()) {
            if (workspace.hasFile(BLOCK_ATLAS) || hasPackFilter(workspace, 12)) {
                workspace.warnFormat(12, BLOCK_ATLAS,
                        "Pack provides custom " + BLOCK_ATLAS + " or filter; review if model textures are included in block atlas: " + summarize(candidates));
            } else {
                List<Object> sources = new ArrayList<Object>();
                for (String id : candidates) {
                    Map<String, Object> single = new LinkedHashMap<String, Object>();
                    single.put("type", "single");
                    single.put("resource", id);
                    sources.add(single);
                }
                Map<String, Object> atlas = new LinkedHashMap<String, Object>();
                atlas.put("sources", sources);
                workspace.writeText(BLOCK_ATLAS, Json.write(atlas));
            }
        }
    }

    /**
     * 原版默认方块图集已覆盖的纹理。目录源（block/、item/）按命名空间无关的目录扫描，
     * 覆盖所有命名空间；single 源只声明 minecraft 的完整资源 ID，自定义命名空间的同名路径不在其内。
     */
    private static boolean defaultBlockAtlas(ResourceId parsed) {
        String path = parsed.path;
        if (path.startsWith("block/") || path.startsWith("item/")) {
            return true;
        }
        return "minecraft".equals(parsed.namespace) && (path.startsWith("entity/conduit/")
                || path.equals("entity/bell/bell_body") || path.equals("entity/enchanting_table_book"));
    }

    private static boolean hasPackFilter(UpgradeWorkspace workspace, int edge) throws IOException {
        if (!workspace.hasFile("pack.mcmeta")) {
            return false;
        }
        Map<String, Object> metadata = workspace.readObject("pack.mcmeta", "Format " + edge);
        return metadata == null || metadata.containsKey("filter");
    }

    /** 逐张删除已完整切齐的旧 GUI 大图及其孤立 sidecar；未切齐的保留原样。 */
    private static void deleteMigratedGuiSheets(UpgradeWorkspace workspace, Set<String> ensuredSheets) throws IOException {
        for (String sheet : LEGACY_GUI_SHEETS_16) {
            if (!ensuredSheets.contains(sheet) || !workspace.hasFile(sheet)) {
                continue;
            }
            workspace.deleteFile(sheet);
            String sidecar = sheet + ".mcmeta";
            if (workspace.hasFile(sidecar)) {
                workspace.deleteFile(sidecar);
            }
        }
    }

    private static void upgradeGlintAndSmithing(UpgradeWorkspace workspace) throws IOException {
        String smithing = VANILLA + "textures/gui/container/smithing.png";
        String legacy = VANILLA + "textures/gui/container/legacy_smithing.png";
        Set<String> existing = workspace.foldedFiles();
        if (workspace.hasFile(smithing)) {
            if (existing.contains(UpgradeWorkspace.fold(legacy))
                    || existing.contains(UpgradeWorkspace.fold(legacy + ".mcmeta"))) {
                workspace.warnFormat(13, smithing, "Target legacy smithing GUI or sidecar already exists; keeping both sets of assets without overwriting");
            } else {
                workspace.moveFiles(MigrationTables.pairs(smithing, legacy, smithing + ".mcmeta", legacy + ".mcmeta"));
            }
        }
        String glint = VANILLA + "textures/misc/enchanted_item_glint.png";
        if (!workspace.hasFile(glint)) {
            return;
        }
        for (String suffix : new String[]{"item", "entity"}) {
            String target = VANILLA + "textures/misc/enchanted_glint_" + suffix + ".png";
            if (existing.contains(UpgradeWorkspace.fold(target))
                    || existing.contains(UpgradeWorkspace.fold(target + ".mcmeta"))) {
                continue;
            }
            workspace.copyFile(glint, target);
            if (workspace.hasFile(glint + ".mcmeta")) {
                workspace.copyFile(glint + ".mcmeta", target + ".mcmeta");
            }
        }
        workspace.deleteFile(glint);
        workspace.deleteFile(glint + ".mcmeta");
    }

    /** 23w14a 邀请图改为 18×30 新布局：客户端只读 realms 命名空间，仅该路径的旧 31×25 布局图失效，删除并警告。 */
    private static void deleteRealmsInviteIcon(UpgradeWorkspace workspace) throws IOException {
        String source = "assets/realms/textures/gui/realms/invite_icon.png";
        if (!workspace.hasFile(source)) {
            return;
        }
        workspace.deleteFile(source);
        workspace.deleteFile(source + ".mcmeta");
        workspace.warnFormat(14, source, "the realms invite icon layout changed at format 14; "
                + "removed the incompatible old texture, vanilla default applies");
    }

    /** 1.20.1(格式 15) 重设计的锻造台界面不再读取 1.19.4 引入的 legacy_smithing 大图，删除失效旧文件。 */
    private static void deleteLegacySmithingGui(UpgradeWorkspace workspace) throws IOException {
        String source = VANILLA + "textures/gui/container/legacy_smithing.png";
        if (!workspace.hasFile(source)) {
            return;
        }
        workspace.deleteFile(source);
        workspace.deleteFile(source + ".mcmeta");
        workspace.warnFormat(15, source, "the redesigned smithing screen stopped reading the legacy smithing GUI texture; "
                + "removed the unused file");
    }

    private static void upgradeVillagerGui(UpgradeWorkspace workspace) throws IOException {
        // 交易界面容器贴图只有原版消费者读取 minecraft: 命名空间；自定义命名空间的 villager2.png 不随原版换址。
        moveTexture(workspace, 16, GUI_VILLAGER2, GUI_VILLAGER);
    }

    private static String summarize(Set<String> ids) {
        List<String> examples = new ArrayList<String>();
        for (String id : ids) {
            if (examples.size() == 8) {
                break;
            }
            examples.add(id);
        }
        return String.join(", ", examples) + (ids.size() > examples.size() ? " (" + ids.size() + " total)" : "");
    }

    private static void upgradeCredits(UpgradeWorkspace workspace) throws IOException {
        // 演职员表仅原版主菜单读取 minecraft: 命名空间；自定义命名空间的同名文件不随原版格式演进。
        if (workspace.hasFile(VANILLA + "texts/credits.json")) {
            migrateCreditsFile(workspace, VANILLA + "texts/credits.json");
        }
    }

    private static void migrateCreditsFile(UpgradeWorkspace workspace, String file) throws IOException {
        String text = workspace.readText(file, "Format 15");
        if (text == null) {
            return;
        }
        try {
            Object parsed = Json.parse(text);
            if (!(parsed instanceof List)) {
                workspace.warnFormat(15, file, "Credits JSON root is not an array; retaining original file");
                return;
            }
            List<?> list = (List<?>) parsed;
            List<Object> migrated = new ArrayList<Object>(list.size());
            boolean changed = false;
            for (Object item : list) {
                if (!(item instanceof Map)) {
                    migrated.add(item);
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> section = (Map<String, Object>) item;
                if (!section.containsKey("disciplines") && section.get("titles") instanceof List) {
                    Map<String, Object> migratedSection = new LinkedHashMap<String, Object>();
                    for (Map.Entry<String, Object> entry : section.entrySet()) {
                        if ("titles".equals(entry.getKey())) {
                            Map<String, Object> discipline = new LinkedHashMap<String, Object>();
                            discipline.put("discipline", "");
                            discipline.put("titles", entry.getValue());
                            migratedSection.put("disciplines", Collections.singletonList(discipline));
                        } else {
                            migratedSection.put(entry.getKey(), entry.getValue());
                        }
                    }
                    migrated.add(migratedSection);
                    changed = true;
                } else {
                    migrated.add(section);
                }
            }
            if (changed) {
                workspace.writeText(file, Json.write(migrated));
            }
        } catch (JsonException ex) {
            workspace.warnFormat(15, file, "Could not parse credits JSON; retaining original file");
        }
    }
}
