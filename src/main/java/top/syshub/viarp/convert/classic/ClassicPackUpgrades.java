/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package top.syshub.viarp.convert.classic;

import java.io.IOException;
import java.util.ArrayList;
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
import top.syshub.viarp.pack.PackFormat;

/** 仅执行有原版依据的迁移子集；依据见 docs/research/classic-pack-formats.md。 */
public final class ClassicPackUpgrades {

    private static final String VANILLA = UpgradeWorkspace.VANILLA;
    private static final String REALMS_CHECKMARK = "assets/realms/textures/gui/realms/checkmark.png";
    private static final String GUI_CHECKMARK = VANILLA + "textures/gui/checkmark.png";
    private static final String GUI_CHECKMARK_SPRITE = VANILLA + "textures/gui/sprites/icon/checkmark.png";
    private static final String BLOCK_ATLAS = VANILLA + "atlases/blocks.json";
    private static final String EARLY_TEXTURE_TABLE = "/viarp/migrations/classic/format-2-early-textures.tsv";
    private static final Map<String, String> PATH_TEXTURES = MigrationTables.pairs(
            "block/grass_path_top", "block/dirt_path_top", "block/grass_path_side", "block/dirt_path_side");
    private static final Map<String, String> PATH_MODELS = MigrationTables.pairs(
            "block/grass_path", "block/dirt_path", "item/grass_path", "item/dirt_path");
    private static final Map<String, String> PATH_LANG = MigrationTables.pairs(
            "block.minecraft.grass_path", "block.minecraft.dirt_path");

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
                break;
            case 4:
                ClassicFlattenUpgrade.apply(workspace);
                ClassicSoundUpgrades.migrateEvents(workspace, 4);
                break;
            case 5:
                upgradeEntityTextures(workspace);
                break;
            case 6:
                ClassicWallUpgrade.apply(workspace, 6);
                break;
            case 7:
                renameDirtPath(workspace);
                // 早期格式 7 仍读取旧路径；正式 1.17 只换了路径，保留两端的读取位置。
                copyTexture(workspace, 7, VANILLA + "textures/entity/squid.png",
                        VANILLA + "textures/entity/squid/squid.png");
                break;
            case 8:
                // inventory.png 新增窄布局药效底板，属 A 类单纯新增贴图；旧包缺失时自然回退，无需迁移。
                break;
            case 9:
                // filter 是可选新增的元数据，属 A 类单纯新增；没有旧资源需要据此移动。
                break;
            case 11:
                // 旧资源适配层被移除；再次提示依赖旧 UV 的资源，不能宣称仍由游戏代为修复。
                warnOldEntityLayouts(workspace, 11);
                copyTexture(workspace, 11, REALMS_CHECKMARK, GUI_CHECKMARK);
                break;
            case 12:
                upgradeAtlas(workspace);
                break;
            case 13:
                upgradeGlintAndSmithing(workspace);
                break;
            case 14:
                ClassicLogoUpgrade.apply(workspace, 14);
                workspace.warnFormatFile(14, "assets/realms/textures/gui/realms/invite_icon.png",
                        "Realms 邀请图块布局已变化，需人工调整坐标");
                break;
            case 15:
                ClassicUnicodeFonts.apply(workspace);
                workspace.warnFormatFile(15, VANILLA + "texts/credits.json",
                        "旧版 credits 的 titles 层级及页面呈现需核对 disciplines");
                break;
            case 16:
                copyTexture(workspace, 16, GUI_CHECKMARK, GUI_CHECKMARK_SPRITE);
                GuiAtlasUpgrade.apply(workspace);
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
            Map<String, Object> model = workspace.readObject(file, "格式 2");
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
                workspace.warnFormat(2, file, "旧版钟表/指南针依赖动态帧；保留旧 parent 和贴图，不生成帧模型");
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
                        workspace.warnFormat(2, file, "旧 " + view + " 与显式右手变换不同；采用显式右手变换");
                    }
                    if (!display.containsKey(view + "_lefthand")) {
                        workspace.warnFormat(2, file, view + " 无独立左手变换；使用客户端右手回退，未推测镜像参数");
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
        Set<String> files = new HashSet<String>(workspace.files());
        Set<String> occupied = workspace.foldedFiles();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (String file : files) {
            if (file.endsWith("/textures/entity/arrow.png") || file.endsWith("/textures/entity/arrow.png.mcmeta")) {
                String target = file.replace("/textures/entity/arrow.", "/textures/entity/projectiles/arrow.");
                if (workspace.isPresent(occupied, target)) {
                    workspace.warnFormat(2, file, "已有新名箭矢纹理或侧车，保留两套文件");
                } else {
                    moves.put(file, target);
                }
            }
        }
        if (!moves.isEmpty()) {
            workspace.moveFiles(moves);
        }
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
            if (hasOld && (workspace.isPresent(occupied, target)
                    || workspace.isPresent(occupied, target + ".mcmeta"))) {
                workspace.warnFormat(2, source, "已有新名纹理或侧车，保留两套文件与原引用");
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
                workspace.warnFormat(3, file, "目标资源 ID 不支持原路径中的字符；保留原文件");
                continue;
            }
            String target = UpgradeWorkspace.fold(file);
            if (!file.equals(target)) {
                changes.put(file, target);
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
        Map<String, Object> root = workspace.readObject("pack.mcmeta", "格式 3");
        Map<String, Object> language = root == null ? null : JsonAccess.object(root.get("language"));
        if (language == null) {
            return;
        }
        Map<String, Object> normalized = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : language.entrySet()) {
            String key = entry.getKey();
            String folded = key.matches("[A-Za-z0-9_]+") ? UpgradeWorkspace.fold(key) : key;
            if (normalized.containsKey(folded)) {
                throw new IOException("Pack migration locale collision in pack.mcmeta: " + key + " -> " + folded);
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
        Map<String, String> changes = new LinkedHashMap<String, String>();
        ClassicAssetRewriter.scheduleTextures(changes, textures);
        workspace.moveFiles(changes);
        ClassicAssetRewriter.rewriteAssets(workspace, 5, id -> id,
                id -> ClassicAssetRewriter.replaceVanilla(id, textures), id -> id, id -> id, false);
        ClassicEntityTextures.apply(workspace);
    }

    private static void warnOldEntityLayouts(UpgradeWorkspace workspace, int edge) throws IOException {
        for (String variant : new String[] {"normal", "trapped", "christmas"}) {
            String chest = VANILLA + "textures/entity/chest/" + variant;
            if (workspace.hasFile(chest + "_double.png")
                    && (!workspace.hasFile(chest + "_left.png") || !workspace.hasFile(chest + "_right.png"))) {
                workspace.warnFormat(edge, chest + "_double.png", "原版不再从旧双箱图生成缺少的左右纹理");
            }
        }
    }

    private static void renameDirtPath(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> changes = new LinkedHashMap<String, String>();
        ClassicAssetRewriter.scheduleTextures(changes, PATH_TEXTURES);
        ClassicAssetRewriter.schedule(changes, VANILLA + "models/", ".json", PATH_MODELS);
        ClassicAssetRewriter.schedule(changes, VANILLA + "blockstates/", ".json",
                MigrationTables.pairs("grass_path", "dirt_path"));
        workspace.moveFiles(changes);
        ClassicAssetRewriter.rewriteAssets(workspace, 7,
                id -> ClassicAssetRewriter.replaceVanilla(id, PATH_MODELS),
                id -> ClassicAssetRewriter.replaceVanilla(id, PATH_TEXTURES),
                id -> ClassicAssetRewriter.replaceVanilla(id, PATH_MODELS),
                id -> PATH_LANG.getOrDefault(id, id), false);
        for (String file : workspace.files()) {
            if (file.startsWith(VANILLA + "lang/") && file.endsWith(".json")) {
                Map<String, Object> language = workspace.readObject(file, "格式 7");
                if (language != null && ClassicAssetRewriter.renameKeys(workspace, 7, file, language,
                        id -> PATH_LANG.getOrDefault(id, id))) {
                    workspace.writeText(file, Json.write(language));
                }
            }
        }
        workspace.warnFormatFile(7, VANILLA + "textures/entity/zombie/drowned.png", "新版溺尸手臂镜像 UV 已变");
        workspace.warnFormatFile(7, VANILLA + "textures/entity/zombie/drowned_outer_layer.png",
                "新版溺尸外层手臂镜像 UV 已变");
    }

    /** 原版消费者换址；保留旧路径及其扩展引用，不覆盖显式目标。 */
    private static void copyTexture(UpgradeWorkspace workspace, int format, String source, String target)
            throws IOException {
        if (!workspace.hasFile(source)) {
            return;
        }
        List<String> files = workspace.files();
        if (!files.contains(source)) {
            return;
        }
        Set<String> existing = workspace.foldedFiles();
        if (workspace.isPresent(existing, target) || workspace.isPresent(existing, target + ".mcmeta")) {
            workspace.warnFormat(format, source, "新纹理或侧车已存在，不覆盖 " + target);
            return;
        }
        workspace.copyFile(source, target);
        if (files.contains(source + ".mcmeta")) {
            workspace.copyFile(source + ".mcmeta", target + ".mcmeta");
        }
    }

    private static void upgradeAtlas(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        Set<String> existing = new HashSet<String>(files);
        Set<String> candidates = new LinkedHashSet<String>();
        for (String file : files) {
            if (!ClassicAssetRewriter.isAsset(file, "/models/", ".json")) {
                continue;
            }
            Map<String, Object> model = workspace.readObject(file, "格式 12");
            if (model == null) {
                continue;
            }
            // 只观察模型本身的实值纹理；不会把整包的 PNG 或任意字体和 UI 填入方块图集。
            UnaryOperator<String> capture = id -> {
                ResourceId parsed = ResourceId.parse(id);
                if (parsed != null && id.equals(UpgradeWorkspace.fold(id))
                        && (!"minecraft".equals(parsed.namespace) || !"missingno".equals(parsed.path))
                        && existing.contains("assets/" + parsed.namespace + "/textures/" + parsed.path + ".png")
                        && !defaultBlockAtlas(parsed.path)) {
                    candidates.add(parsed.namespace + ":" + parsed.path);
                }
                return id;
            };
            ClassicAssetRewriter.rewriteModel(model, id -> id, capture);
        }
        if (!candidates.isEmpty()) {
            if (workspace.hasFile(BLOCK_ATLAS) || hasPackFilter(workspace, 12)) {
                workspace.warnFormat(12, BLOCK_ATLAS,
                        "保留现有图集或过滤器；请检查这些包内模型纹理是否已纳入方块图集：" + summarize(candidates));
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
        workspace.warnFormatFile(12, VANILLA + "textures/entity/illager/vex.png", "旧恼鬼皮肤/模型布局需人工重排");
        workspace.warnFormatFile(12, VANILLA + "textures/gui/container/creative_inventory/tabs.png",
                "创造模式标签页布局已变");
    }

    private static boolean defaultBlockAtlas(String path) {
        return path.startsWith("block/") || path.startsWith("item/") || path.startsWith("entity/conduit/")
                || path.equals("entity/bell/bell_body") || path.equals("entity/enchanting_table_book");
    }

    private static boolean hasPackFilter(UpgradeWorkspace workspace, int edge) throws IOException {
        if (!workspace.hasFile("pack.mcmeta")) {
            return false;
        }
        Map<String, Object> metadata = workspace.readObject("pack.mcmeta", "格式 " + edge);
        return metadata == null || metadata.containsKey("filter");
    }

    private static void upgradeGlintAndSmithing(UpgradeWorkspace workspace) throws IOException {
        String smithing = VANILLA + "textures/gui/container/smithing.png";
        String legacy = VANILLA + "textures/gui/container/legacy_smithing.png";
        Set<String> existing = workspace.foldedFiles();
        if (workspace.hasFile(smithing)) {
            if (existing.contains(UpgradeWorkspace.fold(legacy))
                    || existing.contains(UpgradeWorkspace.fold(legacy + ".mcmeta"))) {
                workspace.warnFormat(13, smithing, "目标旧式锻造 GUI 或侧车已存在；保留两套资产，不覆盖");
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
                workspace.warnFormat(13, glint, "保留显式光效目标或侧车，不覆盖 " + target);
                continue;
            }
            workspace.copyFile(glint, target);
            if (workspace.hasFile(glint + ".mcmeta")) {
                workspace.copyFile(glint + ".mcmeta", target + ".mcmeta");
            }
        }
        workspace.warnFormat(13, glint, "保留原光效，并仅填充未提供的新光效位置；新版物品与实体混合效果可能不同");
    }

    private static String summarize(Set<String> ids) {
        List<String> examples = new ArrayList<String>();
        for (String id : ids) {
            if (examples.size() == 8) {
                break;
            }
            examples.add(id);
        }
        return String.join(", ", examples) + (ids.size() > examples.size() ? "（共 " + ids.size() + " 个）" : "");
    }
}
