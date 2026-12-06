package top.syshub.viarp.convert.intermediate;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.syshub.viarp.convert.MigrationTables;
import top.syshub.viarp.convert.UpgradePng;
import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.convert.classic.ClassicSoundUpgrades;
import top.syshub.viarp.convert.classic.GuiAtlasUpgrade;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.json.JsonException;
import top.syshub.viarp.pack.PackFormat;

/** 18–64 的小步迁移；按原版实际路径和已确认的结构槽操作。 */
public final class IntermediatePackUpgrades {

    private static final String VANILLA = UpgradeWorkspace.VANILLA;
    private static final String GUI = VANILLA + "textures/gui/";
    /** 1.20.2(18) 真死键：vanilla 各处统一去掉 .title 后缀，旧键不再被任何界面读取，迁值后删除。 */
    private static final Map<String, String> OPTION_LANG_KEYS_18 = MigrationTables.pairs(
            "options.accessibility.title", "options.accessibility",
            "options.chat.title", "options.chat");
    /** options.language 不是死键：18 只把语言选择界面标题拆到 .title，选项主界面按钮仍读旧键——
     *  旧键必须保留，仅向新标题键派生值，删除会让按钮自定义文案静默回退原版。 */
    private static final String OPTION_LANGUAGE_KEY_18 = "options.language";
    private static final String OPTION_LANGUAGE_TITLE_KEY_18 = "options.language.title";
    /** 1.20.3(21) 无障碍引导按钮拆键：CommonButtons.accessibility 只有 onboarding 消费方改读新键，
     *  标题屏与选项主界面按钮仍读旧键——旧键保留，仅向新键派生值。 */
    private static final String ACCESSIBILITY_KEY_21 = "options.accessibility";
    private static final String ACCESSIBILITY_ONBOARDING_KEY_21 = "accessibility.onboarding.accessibility.button";
    /** 1.20.3(22) grass 改注册 ID 为 short_grass：方块与物品的 descriptionId 随注册名变为新键，
     *  旧键 block.minecraft.grass 在 22+ 无任何消费方（原版 lang 文件中的残留不构成读取），
     *  按死键迁值删除，自定义显示名转投新键继续生效。 */
    private static final String GRASS_BLOCK_KEY_22 = "block.minecraft.grass";
    private static final String SHORT_GRASS_BLOCK_KEY_22 = "block.minecraft.short_grass";
    private static final String SCUTE_KEY_24 = "item.minecraft.scute";
    private static final String TURTLE_SCUTE_KEY_24 = "item.minecraft.turtle_scute";
    /** 1.20.5(29) 终末之诗暗角与世界内 GUI 纹理 1 对 2 等价拆分（仅原版命名空间）。 */
    private static final String[][] SPLIT_TEXTURES_29 = {
            { "misc/vignette", "misc/credits_vignette" },
            { "gui/menu_background", "gui/inworld_menu_background" },
            { "gui/menu_list_background", "gui/inworld_menu_list_background" },
            { "gui/header_separator", "gui/inworld_header_separator" },
            { "gui/footer_separator", "gui/inworld_footer_separator" }
    };
    /** 1.20.5(37) 设备贴图重组：马甲 4 张与羊驼装饰 17 张随 EquipmentModel 分层搬到 entity/equipment/。 */
    private static final String[] HORSE_ARMOR_37 = { "leather", "iron", "gold", "diamond" };
    private static final String[] LLAMA_DECOR_37 = {
            "black", "blue", "brown", "cyan", "gray", "green", "light_blue", "light_gray", "lime",
            "magenta", "orange", "pink", "purple", "red", "trader_llama", "white", "yellow"
    };

    /** 1.21.3(43) GUI 槽位图标统一挪到 container/slot/：旧 item/empty_* 与新图逐字节相同。 */
    private static final String[][] SLOT_SPRITE_MOVES_43 = {
            { "item/empty_armor_slot_boots", "gui/sprites/container/slot/boots" },
            { "item/empty_armor_slot_chestplate", "gui/sprites/container/slot/chestplate" },
            { "item/empty_armor_slot_helmet", "gui/sprites/container/slot/helmet" },
            { "item/empty_armor_slot_leggings", "gui/sprites/container/slot/leggings" },
            { "item/empty_armor_slot_shield", "gui/sprites/container/slot/shield" },
            { "item/empty_slot_amethyst_shard", "gui/sprites/container/slot/amethyst_shard" },
            { "item/empty_slot_axe", "gui/sprites/container/slot/axe" },
            { "item/empty_slot_diamond", "gui/sprites/container/slot/diamond" },
            { "item/empty_slot_emerald", "gui/sprites/container/slot/emerald" },
            { "item/empty_slot_hoe", "gui/sprites/container/slot/hoe" },
            { "item/empty_slot_ingot", "gui/sprites/container/slot/ingot" },
            { "item/empty_slot_lapis_lazuli", "gui/sprites/container/slot/lapis_lazuli" },
            { "item/empty_slot_pickaxe", "gui/sprites/container/slot/pickaxe" },
            { "item/empty_slot_quartz", "gui/sprites/container/slot/quartz" },
            { "item/empty_slot_redstone_dust", "gui/sprites/container/slot/redstone_dust" },
            { "item/empty_slot_shovel", "gui/sprites/container/slot/shovel" },
            { "item/empty_slot_smithing_template_armor_trim", "gui/sprites/container/slot/smithing_template_armor_trim" },
            { "item/empty_slot_smithing_template_netherite_upgrade", "gui/sprites/container/slot/smithing_template_netherite_upgrade" },
            { "item/empty_slot_sword", "gui/sprites/container/slot/sword" }
    };
    /** 1.21.3(43) 纹饰材质 item_model_index 整体除以 10（quartz 0.1→0.01 … amethyst 1.0→0.1），
     *  物品模型里 trim_type 谓词的阈值必须同步缩放，否则纹饰覆写全部落空。resin(0.11) 是新材质，不补。 */
    private static final String[] TRIM_ITEM_MODELS_43 = {
            "chainmail_boots", "chainmail_chestplate", "chainmail_helmet", "chainmail_leggings",
            "diamond_boots", "diamond_chestplate", "diamond_helmet", "diamond_leggings",
            "golden_boots", "golden_chestplate", "golden_helmet", "golden_leggings",
            "iron_boots", "iron_chestplate", "iron_helmet", "iron_leggings",
            "leather_boots", "leather_chestplate", "leather_helmet", "leather_leggings",
            "netherite_boots", "netherite_chestplate", "netherite_helmet", "netherite_leggings",
            "turtle_helmet"
    };

    private IntermediatePackUpgrades() {
    }

    public static void apply(PackFormat entered, UpgradeWorkspace workspace) throws IOException {
        if (entered.minor() != 0) {
            return;
        }
        switch (entered.major()) {
            case 18:
                migrateOptionLanguageKeys(workspace);
                break;
            case 20:
                // 23w43a 蝙蝠模型重做：贴图 UV 布局从 64×64 重排为 32×32，旧布局贴图必然取样错位。
                deleteBatTextures(workspace);
                break;
            case 21:
                // 23w45a (CommonButtons)：无障碍引导按钮拆读新语言键，旧键仍被标题屏/选项主界面消费。
                deriveAccessibilityOnboardingKey21(workspace);
                break;
            case 22:
                // 1.20.3-pre1 (683e0e30f)：旧 grass 对应 short_grass，不是 grass_block。
                renameVanillaResource(workspace, 22, "grass", "short_grass", true);
                migrateShortGrassLanguageKey22(workspace);
                break;
            case 24:
                // 24w03a (07a9fef3a)：旧海龟鳞甲改 ID；与新增的 armadillo_scute 无关。
                renameVanillaResource(workspace, 24, "scute", "turtle_scute", false);
                migrateScuteLanguageKey24(workspace);
                // TTF 字体 STB→FreeType 是引擎内部变更，定义字段在新版仍合法解析，保留原样不告警。
                break;
            case 25:
                // 24w05a：自动移植独立云片元与未读 normal 的核心片元，删除致加载失败的旧着色器，其余保留并警告。
                Shader25Upgrades.apply(workspace);
                break;
            case 29:
                // 24w11a：终末之诗暗角与世界内 GUI 纹理 1 对 2 等价拆分；后处理 blur/EFFECTS 清理与诊断。
                splitCreditsVignetteAndInworldGui29(workspace);
                PostEffect29Upgrades.apply(workspace);
                break;
            case 30:
                splitMapIcons(workspace);
                break;
            case 33:
                // 24w18a：不祥试炼刷怪笼事件与音频改名、铜灯双音并为一个、bad_omen_121 精灵并入 bad_omen。
                migrateOminousSounds33(workspace);
                mergeBadOmen121(workspace);
                break;
            case 34:
                // 24w21a：core 的 blend 字段停用（仅非默认值告知）；三个核心程序退役、blit_screen 契约重写，均为死文件。
                Shader34Upgrades.apply(workspace);
                break;
            case 35:
                // 24w33a：后处理链 schema 整份换掉、program 采样器与核心 uniform 改名、云程序重写，外加 bundle 与光效死文件。
                Shader35Upgrades.apply(workspace);
                removeRetiredBundleAndGlint35(workspace);
                break;
            case 36:
                // 24w34a：核心程序 id 命名空间化并把 25 套合并成共享程序、后处理链搬到 post_effect/、stage 配置改放 shaders/post/。
                Shader36Upgrades.apply(workspace);
                break;
            case 37:
                moveEquipmentTextures(workspace);
                break;
            case 38:
                // 24w37a：7 个 core 程序定义补齐雾 uniform（FogColor/FogShape），缺声明会静默丢失雾效。
                Shader38Upgrades.apply(workspace);
                break;
            case 39:
                // 24w38a：未点亮的红石火把改用受光照的 unlit 模板。
                migrateUnlitRedstoneTorchParents(workspace);
                break;
            case 43:
                // 24w44a：GUI 槽位拆成共享槽底 + 图标，Creaking Heart 改布尔状态，纹饰谓词随数据缩放。
                moveTexturePairs(workspace, 43, SLOT_SPRITE_MOVES_43, true);
                GuiSlotSpriteUpgrades.apply(workspace);
                rewriteCreakingHeartProperties43(workspace);
                scaleTrimTypePredicates43(workspace);
                break;
            case 44:
                // 24w45a：装备定义移到 equipment/，纹饰模型去 _darker 后缀，破损鞘翅资源改名，builtin/entity 父级失效。
                moveEquipmentDefinitions(workspace);
                renameDarkerTrimModels(workspace);
                renameVanillaResource(workspace, 44, "broken_elytra", "elytra_broken", false);
                stripBuiltinEntityParents(workspace);
                ItemEntrypointUpgrade.apply(workspace);
                warnAssets(workspace, 44, "OptiFine/CIT is not a vanilla model predicate; custom rules preserved, verify with target version mod",
                        "/optifine/cit/", "/mcpatcher/cit/", "/citresewn/cit/");
                break;
            case 45:
                // 24w46a：.mcmeta 元数据改严格 Codec（坏字段从忽略变成整次重载失败），物品模型删 xmas/shift_down 属性。
                Metadata45Upgrades.apply(workspace);
                ItemModel45Upgrades.apply(workspace);
                break;
            case 46:
                // 1.21.4-pre1：holder_type 改名 context_entity_type，time 必须声明 source，local_time pattern 校验收紧。
                ItemModel46Upgrades.apply(workspace);
                break;
            case 47:
                // 25w02a (9d861cd57)：布尔 active 首次拆为三态，awake 的材质/模型有已知新 ID；猪模型画布扩到 64×64。
                migrateCreakingHeart(workspace);
                expandPigTextureCanvas(workspace);
                break;
            case 48:
                // 25w03a：鞍具拆成装备层；PIG_SADDLE 画布由 64×32 扩为 64×64，旧图必须补成正方形。
                migratePigSaddle(workspace);
                moveTexturePairs(workspace, 48, new String[][] {
                        { "entity/strider/strider_saddle", "entity/equipment/strider_saddle/saddle" }
                }, true);
                MountSaddleUpgrades.apply(workspace);
                break;
            case 49:
                // 25w04a：原版 test_block 的 BlockState 属性 test_block_mode 改名 mode。
                TestBlock49Upgrades.apply(workspace);
                break;
            case 50:
                // 25w05a：温带猪/牛纹理改名，CowModel 与红/棕哞菇画布扩到 64×64。
                migratePigAndCowVariants50(workspace);
                break;
            case 51:
                // 25w06a：鸡纹理由 1 张拆成 3 张变体贴图；后处理顶点着色器的 Position 由像素坐标改为 [0,1] 单位四边形。
                moveTexturePairs(workspace, 51, new String[][] {
                        { "entity/chicken", "entity/chicken/temperate_chicken" }
                }, true);
                Shader51Upgrades.apply(workspace);
                break;
            case 52:
                // 25w07a (02027c155)：渲染管线由代码构建，后处理 pass 改用独立 vertex_shader/fragment_shader，
                // shaders/core 与 shaders/post 下的程序 JSON 不再被读取。
                PostEffectUpgrades.apply(entered, workspace);
                PostEffectUpgrades.removeDeadPrograms(workspace);
                break;
            case 53:
                // 25w08a：绵羊毛贴图改名；落叶堆物品改采样 item/leaf_litter；出生蛋改为每生物扁平贴图。
                moveTexturePairs(workspace, 53, new String[][] {
                        { "entity/sheep/sheep_fur", "entity/sheep/sheep_wool" }
                }, true);
                copyLeafLitterItemTexture(workspace);
                SpawnEggUpgrades.apply(workspace);
                break;
            case 54:
                // 25w10a：光效图拆分——盔甲光效改用 armor 图，物品光效改用早已存在的 item 图。
                copyGlintItemTexture(workspace);
                moveTexturePairs(workspace, 54, new String[][] {
                        { "misc/enchanted_glint_entity", "misc/enchanted_glint_armor" }
                }, true);
                break;
            case 56:
                // 25w15a：沙地风声事件改名为干草堆环境音，OGG 文件不变。
                ClassicSoundUpgrades.migrateEvents(workspace, 56);
                break;
            case 57:
                PostEffectUpgrades.apply(entered, workspace);
                break;
            case 58:
                // 25w17a：定位条圆点改由 waypoint_style 选图；天空/星星从 position 拆成 sky/stars 独立程序。
                migrateLocatorBarDot58(workspace);
                migratePositionSky58(workspace);
                break;
            case 59:
                // 25w18a：定位条箭头改为纵向双帧动画；四个资源加载器改用严格 JSON。
                migrateLocatorBarArrows59(workspace);
                normalizeStrictJson59(workspace);
                break;
            case 60:
                // 25w19a：全景图改立方体贴图（六面必须同尺寸正方形）；状态效果图集并入 GUI 图集；
                // 雾 Uniform 块与 include/fog.glsl 重写；移除 block.dried_ghast.hit 声音事件。
                PanoramaCubeMapUpgrade.upgrade(workspace);
                migrateMobEffectsAtlas(workspace);
                Shader60Upgrades.apply(workspace);
                ClassicSoundUpgrades.migrateEvents(workspace, 60);
                break;
            case 61:
                // 25w20a：core 着色器契约变化（EMISSIVE 守卫、云顶点索引、两个阶段补雾）。
                Shader61Upgrades.apply(workspace);
                break;
            case 63:
                // 1.21.6-pre1：云恢复索引绘制（61 的 6 顶点展开作废）；玩家头拆成独立的 player_head special 类型。
                Shader63Upgrades.apply(workspace);
                ItemModel63Upgrades.apply(workspace);
                break;
            default:
                // 其余发布节点未确认本类能安全执行的迁移；不是完整的语义覆盖声明。
                break;
        }
    }

    /** 32→33 的声音侧：事件键改名（仅原版命名空间）、7 对 OGG 纯改名、铜灯 turn_off 无对应目标而删除。
     *  自定义命名空间只被动接受指向 minecraft 事件的引用改写，自己的键与文件不动。 */
    private static void migrateOminousSounds33(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> moves = MigrationTables.readMappings(
                "/viarp/migrations/classic/format-33-sound-files.tsv",
                "sounds/[A-Za-z0-9_./-]+\\." + "ogg", "sounds/[A-Za-z0-9_./-]+\\." + "ogg");
        String retired = VANILLA + "sounds/block/copper_bulb/turn_off.ogg";
        boolean dropTurnOff = workspace.hasFile(retired);
        Map<String, String> references = new LinkedHashMap<String, String>(moves);
        if (dropTurnOff) {
            // 文件本身没有等价目标（旧关闭音与 toggle 内容不同），但引用不能留给不存在的文件：
            // 24w18a 的 turn_off 事件就是 toggle.ogg + pitch 0.75，引用改指 toggle 后由事件参数给出音高。
            references.put(retired, VANILLA + "sounds/block/copper_bulb/toggle.ogg");
        }
        // OGG 改名与事件改名同时发生：sounds 数组里的元素就是 sounds/<path>.ogg 的资源路径，
        // 只移文件不改引用等于把声音指向不存在的文件，所以同一次遍历里一起改写。
        ClassicSoundUpgrades.migrateEvents(workspace, 33, references);
        ClassicSoundUpgrades.migrateSoundFiles(workspace, 33, moves);
        if (dropTurnOff) {
            workspace.deleteFile(retired);
            warn(workspace, 33, retired, "24w18a plays the copper bulb switch-off with toggle.ogg at pitch 0.75;"
                    + " the legacy turn_off clip has no equivalent target and is no longer read, removed it and"
                    + " pointed remaining references at toggle.ogg");
        }
    }

    /** 32→33 精灵侧：24w18a 删除 bad_omen_121 并把它的像素搬进 bad_omen，MobEffectTextureManager 的特判也随之消失。
     *  包内只覆盖 121 的包必须在 33 把图接到 bad_omen 才不会丢美术；两者都在时 121 是死文件。 */
    private static void mergeBadOmen121(UpgradeWorkspace workspace) throws IOException {
        String target = VANILLA + "textures/mob_effect/bad_omen.png";
        String legacy = VANILLA + "textures/mob_effect/bad_omen_121.png";
        String targetFold = UpgradeWorkspace.fold(target);
        String legacyFold = UpgradeWorkspace.fold(legacy);
        String targetHit = null;
        String legacyHit = null;
        for (String file : workspace.files()) {
            // 与原版完整路径折叠精确比对：不扫自定义命名空间，也不误命中子目录同名文件。
            String folded = UpgradeWorkspace.fold(file);
            if (folded.equals(targetFold)) {
                targetHit = file;
            } else if (folded.equals(legacyFold)) {
                legacyHit = file;
            }
        }
        String legacyMeta = legacy + ".mcmeta";
        String legacyMetaFold = UpgradeWorkspace.fold(legacyMeta);
        String metaHit = null;
        for (String file : workspace.files()) {
            if (UpgradeWorkspace.fold(file).equals(legacyMetaFold)) {
                metaHit = file;
            }
        }
        if (legacyHit == null) {
            // 只剩孤儿边车（PNG 已缺失）：挂载对象本就不存在，新版更不会有读取点。
            if (metaHit != null) {
                workspace.deleteFile(metaHit);
                warn(workspace, 33, metaHit, "24w18a removed the experimental bad_omen_121 sprite; this sidecar has no"
                        + " texture left to configure, removed it");
            }
            return;
        }
        if (targetHit == null) {
            Map<String, String> moves = new LinkedHashMap<String, String>();
            moves.put(legacyHit, target);
            if (metaHit != null) {
                if (workspace.hasFile(target + ".mcmeta")) {
                    // 目标精灵已被作者自己的边车配置：旧边车的挂载对象即将改名过去，两份边车无法合并，
                    // 旧的那份在 33 起再无读取点。
                    workspace.deleteFile(metaHit);
                    warn(workspace, 33, metaHit, "the target bad_omen.png.mcmeta already exists in the pack; the legacy"
                            + " sprite sidecar cannot be merged onto it and is no longer read, removed it");
                } else {
                    moves.put(metaHit, target + ".mcmeta");
                }
            }
            workspace.moveFiles(moves);
            warn(workspace, 33, legacyHit, "24w18a removed the experimental bad_omen_121 sprite and moved its pixels into"
                    + " bad_omen; the pack only overrode the legacy sprite, so it was renamed to bad_omen");
            return;
        }
        workspace.deleteFile(legacyHit);
        if (metaHit != null) {
            workspace.deleteFile(metaHit);
        }
        warn(workspace, 33, legacyHit, "24w18a removed the experimental bad_omen_121 sprite; the pack also supplies"
                + " bad_omen, so the now unread legacy sprite was removed");
    }

    private static void splitMapIcons(UpgradeWorkspace workspace) throws IOException {
        // 24w11a 枚举 ID + MapRenderer 的 16 列 UV；24w12a MapDecorationTypes 的 asset_id。
        String[] names = { "player", "frame", "red_marker", "blue_marker", "target_x", "target_point",
                "player_off_map", "player_off_limits", "woodland_mansion", "ocean_monument", "white_banner",
                "orange_banner", "magenta_banner", "light_blue_banner", "yellow_banner", "lime_banner",
                "pink_banner", "gray_banner", "light_gray_banner", "cyan_banner", "purple_banner", "blue_banner",
                "brown_banner", "green_banner", "red_banner", "black_banner", "red_x", "desert_village",
                "plains_village", "savanna_village", "snowy_village", "taiga_village", "jungle_temple", "swamp_hut" };
        List<GuiAtlasUpgrade.Sprite> sprites = new ArrayList<GuiAtlasUpgrade.Sprite>();
        for (int i = 0; i < names.length; i++) {
            sprites.add(new GuiAtlasUpgrade.Sprite(names[i], i % 16 * 8, i / 16 * 8, 8, 8));
        }
        String source = VANILLA + "textures/map/map_icons.png";
        if (!workspace.hasFile(source)) {
            return;
        }
        // 24w12a 起 MapRenderer 只按 map_decorations 图集取 sprite，旧大图没有任何读取点：
        // 切图成功也好、坏尺寸挡住也好，它都只剩「留着骗人」一种作用，一律删除。
        // 边车不构成拒绝理由：原版从未给这张图配过 .mcmeta，而作者自加的那份在 1.20.3 走的是普通贴图路径
        // （RenderType.text → SimpleTexture），只认 texture 段，animation 一直不被读取；产出的精灵也不消费
        // 边车的任何字段。拿它挡住切图，换来的只是自定义图标全丢。
        boolean split = GuiAtlasUpgrade.writeSprites(workspace, occupiedFiles(workspace), source,
                VANILLA + "textures/map/decorations/", 128, sprites, true);
        workspace.deleteFile(source);
        if (workspace.hasFile(source + ".mcmeta")) {
            // 原版从未给这张图配过边车，走到这里只可能是作者自己加的。它描述的整表语义（animation / 整表
            // blur）在 34 张独立精灵上没有等价写法；主图已删，留成孤立边车既不会被枚举也再也挂不上任何
            // 贴图，属于纯粹的死文件，一并删掉并留痕。
            workspace.deleteFile(source + ".mcmeta");
            workspace.warnFormat(30, source, "the author-supplied sidecar " + source + ".mcmeta described the whole"
                    + " legacy sheet and had no per-sprite equivalent in the map_decorations atlas; it lost its"
                    + " texture when the sheet was removed, so it was removed as well");
        }
        if (split) {
            workspace.warnFormat(30, source, "map decorations were split into " + VANILLA
                    + "textures/map/decorations/*.png; MapRenderer no longer reads the legacy sheet, removed it");
        } else {
            workspace.warnFormat(30, source, "map decorations could not be split (see the atlas-split warning above),"
                    + " so vanilla map decoration icons now apply; the legacy sheet is no longer read by 24w12a and was"
                    + " removed, split your original by hand if the custom icons must be kept");
        }
    }

    private static void renameVanillaResource(UpgradeWorkspace workspace, int format, String from, String to,
                                               boolean block) throws IOException {
        Map<String, String> names = new LinkedHashMap<String, String>();
        names.put("item/" + from, "item/" + to);
        if (block) {
            names.put("block/" + from, "block/" + to);
        }
        Set<String> occupied = occupiedFiles(workspace);
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> name : names.entrySet()) {
            planTexturePair(workspace, occupied, moves, format, name.getKey(), name.getValue());
            planFile(workspace, occupied, moves, format, VANILLA + "models/" + name.getKey() + ".json",
                    VANILLA + "models/" + name.getValue() + ".json");
        }
        if (block) {
            planFile(workspace, occupied, moves, format, VANILLA + "blockstates/" + from + ".json",
                    VANILLA + "blockstates/" + to + ".json");
        }
        workspace.moveFiles(moves);
        rewriteModelReferences(workspace, format, names, names);
    }

    /** 旧→新单文件重命名：目标已被包内同名现代资源占用（含大小写折叠与目录占位）时，旧文件在新版
     *  已失去读取路径，按「无用即删」移除并记录，不再让迁移路径冲突中止整包升级；目标空闲则正常移动。
     *  引用改写不受删除影响，仍统一指向新资源 ID（命中包内现代文件或原版默认资源）。 */
    private static void planFile(UpgradeWorkspace workspace, Set<String> occupied, Map<String, String> moves,
                                 int format, String from, String to) throws IOException {
        if (!workspace.hasFile(from)) {
            return;
        }
        if (occupied(workspace, occupied, to)) {
            warn(workspace, format, from, "modern target resource already exists in the pack; obsolete source removed");
            workspace.deleteFile(from);
            return;
        }
        moves.put(from, to);
    }

    /** 旧→新贴图对（PNG 与 .mcmeta sidecar 成对同命运）：两侧目标都空闲才成对移动；任一目标被占用
     *  说明包内已提供现代贴图，旧贴图成对删除并记录——旧 sidecar 与占位目标 PNG 的动画/滤波规格无法
     *  确认一致，不做移植，避免把旧贴图的 sidecar 拼到作者自选的新 PNG 上。 */
    private static void planTexturePair(UpgradeWorkspace workspace, Set<String> occupied, Map<String, String> moves,
                                        int format, String oldId, String newId) throws IOException {
        String from = VANILLA + "textures/" + oldId + ".png";
        String to = VANILLA + "textures/" + newId + ".png";
        boolean png = workspace.hasFile(from);
        boolean meta = workspace.hasFile(from + ".mcmeta");
        if (!png && !meta) {
            return;
        }
        if (occupied(workspace, occupied, to) || occupied(workspace, occupied, to + ".mcmeta")) {
            warn(workspace, format, png ? from : from + ".mcmeta",
                    "modern target texture already exists in the pack; obsolete texture pair removed");
            if (png) {
                workspace.deleteFile(from);
            }
            if (meta) {
                workspace.deleteFile(from + ".mcmeta");
            }
            return;
        }
        moves.put(from, to);
        moves.put(from + ".mcmeta", to + ".mcmeta");
    }

    private static void moveTexturePairs(UpgradeWorkspace workspace, int format, String[][] pairs) throws IOException {
        moveTexturePairs(workspace, format, pairs, false);
    }

    /** discardOnCollision：目标处已有作者贴图（含 sidecar）时按「挪」的原则删除旧文件，而不是中止整包升级。 */
    private static void moveTexturePairs(UpgradeWorkspace workspace, int format, String[][] pairs,
                                         boolean discardOnCollision) throws IOException {
        Set<String> occupied = occupiedFiles(workspace);
        Map<String, String> files = new LinkedHashMap<String, String>();
        Map<String, String> names = new LinkedHashMap<String, String>();
        for (String[] pair : pairs) {
            if (discardOnCollision) {
                planTexturePair(workspace, occupied, files, format, pair[0], pair[1]);
            } else {
                addTexturePair(workspace, occupied, files, pair[0], pair[1]);
            }
            names.put(pair[0], pair[1]);
        }
        workspace.moveFiles(files);
        rewriteModelReferences(workspace, format, Collections.<String, String>emptyMap(), names);
    }

    private static void addTexturePair(UpgradeWorkspace workspace, Set<String> occupied, Map<String, String> files,
                                       String oldId, String newId) throws IOException {
        String from = VANILLA + "textures/" + oldId + ".png";
        String to = VANILLA + "textures/" + newId + ".png";
        boolean png = workspace.hasFile(from);
        boolean meta = workspace.hasFile(from + ".mcmeta");
        if (!png && !meta) {
            return;
        }
        // 避免旧 PNG 与目标目录中已有的作者侧车混合，反之亦然。批量移动还会拒绝同名冲突。
        if ((png && !meta && occupied(workspace, occupied, to + ".mcmeta"))
                || (meta && !png && occupied(workspace, occupied, to))) {
            throw new IOException("Pack migration texture/sidecar collision: " + from + " -> " + to);
        }
        files.put(from, to);
        files.put(from + ".mcmeta", to + ".mcmeta");
    }

    /** 53：落叶堆物品模型的 layer0 由 block/leaf_litter 改为 item/leaf_litter。作者覆写的方块贴图
     *  要复制一份到物品路径，否则物品退回原版美术；作者已覆写物品模型或物品贴图时说明其已自行适配，
     *  不猜测意图、保持原样。 */
    private static void copyLeafLitterItemTexture(UpgradeWorkspace workspace) throws IOException {
        String source = VANILLA + "textures/block/leaf_litter.png";
        String sourceMeta = source + ".mcmeta";
        if (!workspace.hasFile(source) && !workspace.hasFile(sourceMeta)) {
            return;
        }
        Set<String> occupied = occupiedFiles(workspace);
        String target = VANILLA + "textures/item/leaf_litter.png";
        if (occupied(workspace, occupied, target) || occupied(workspace, occupied, target + ".mcmeta")
                || occupied(workspace, occupied, VANILLA + "models/item/leaf_litter.json")) {
            return;
        }
        if (workspace.hasFile(source)) {
            workspace.copyFile(source, target);
        }
        if (workspace.hasFile(sourceMeta)) {
            workspace.copyFile(sourceMeta, target + ".mcmeta");
        }
        warn(workspace, 53, source, "item model now samples item/leaf_litter; copied the block texture so the item keeps its appearance");
    }

    /** 54：物品光效由 entity 图改为 item 图。作者只覆写了 entity 图时，物品在 54 后会退回原版
     *  美术；复制一份到 item 路径，保持旧包的呈现。作者已有 item 图（格式 13 起就存在）说明其已
     *  自行适配，不覆盖。 */
    private static void copyGlintItemTexture(UpgradeWorkspace workspace) throws IOException {
        String source = VANILLA + "textures/misc/enchanted_glint_entity.png";
        String sourceMeta = source + ".mcmeta";
        if (!workspace.hasFile(source) && !workspace.hasFile(sourceMeta)) {
            return;
        }
        String target = VANILLA + "textures/misc/enchanted_glint_item.png";
        Set<String> occupied = occupiedFiles(workspace);
        if (occupied(workspace, occupied, target) || occupied(workspace, occupied, target + ".mcmeta")) {
            return;
        }
        if (workspace.hasFile(source)) {
            workspace.copyFile(source, target);
        }
        if (workspace.hasFile(sourceMeta)) {
            workspace.copyFile(sourceMeta, target + ".mcmeta");
        }
        warn(workspace, 54, source,
                "item glint now samples misc/enchanted_glint_item; copied the old entity texture so items keep their appearance");
    }

    /** 48：PIG_SADDLE 从 64×32 的 PigModel.createSaddleLayer 换成 64×64 的 PigModel.createBodyLayer。 */
    private static void migratePigSaddle(UpgradeWorkspace workspace) throws IOException {
        String oldId = "entity/pig/pig_saddle";
        String newId = "entity/equipment/pig_saddle/saddle";
        String from = VANILLA + "textures/" + oldId + ".png";
        String to = VANILLA + "textures/" + newId + ".png";
        Set<String> occupied = occupiedFiles(workspace);
        boolean png = workspace.hasFile(from);
        boolean meta = workspace.hasFile(from + ".mcmeta");
        if (png || meta) {
            if (occupied(workspace, occupied, to) || occupied(workspace, occupied, to + ".mcmeta")) {
                warn(workspace, 48, png ? from : from + ".mcmeta",
                        "modern target texture already exists in the pack; obsolete texture pair removed");
                if (png) {
                    workspace.deleteFile(from);
                }
                if (meta) {
                    workspace.deleteFile(from + ".mcmeta");
                }
            } else if (!png) {
                workspace.deleteFile(from + ".mcmeta");
                warn(workspace, 48, from + ".mcmeta",
                        "pig saddle sidecar has no PNG and the old texture is no longer consumed; removed it");
            } else {
                expandPigSaddle(workspace, from, to, meta);
            }
        }
        Map<String, String> names = new LinkedHashMap<String, String>();
        names.put(oldId, newId);
        rewriteModelReferences(workspace, 48, Collections.<String, String>emptyMap(), names);
    }

    /** 旧图只有一半高度；直接挪路径会让新模型按 64×64 归一化 UV 采样时纵向压扁一半。 */
    private static void expandPigSaddle(UpgradeWorkspace workspace, String from, String to, boolean meta)
            throws IOException {
        BufferedImage image;
        try {
            image = UpgradePng.image(workspace.path(from));
        } catch (IOException ex) {
            discardPigSaddle(workspace, from, "could not be read (" + ex.getMessage() + ")");
            return;
        }
        try {
            int width = image.getWidth();
            int height = image.getHeight();
            for (int bits : image.getColorModel().getComponentSize()) {
                if (bits > 8) {
                    discardPigSaddle(workspace, from, "canvas expansion to RGBA8 would lose pixel precision");
                    return;
                }
            }
            if (width == height) {
                Map<String, String> moves = new LinkedHashMap<String, String>();
                moves.put(from, to);
                moves.put(from + ".mcmeta", to + ".mcmeta");
                workspace.moveFiles(moves);
            } else if (width != height * 2) {
                discardPigSaddle(workspace, from, "expected a 2:1 pig saddle sheet, got " + width + "x" + height);
            } else if (meta) {
                Map<String, Object> sidecar = workspace.readObject(from + ".mcmeta", "Format 48");
                if (sidecar == null) {
                    discardPigSaddle(workspace, from, "unreadable pig saddle metadata");
                } else if (sidecar.get("animation") instanceof Map) {
                    warn(workspace, 48, from,
                            "animation metadata prevents safe canvas expansion; obsolete texture pair removed");
                    workspace.deleteFile(from);
                    workspace.deleteFile(from + ".mcmeta");
                } else {
                    writePaddedPigSaddle(workspace, image, from, to);
                    workspace.deleteFile(from + ".mcmeta");
                }
            } else {
                writePaddedPigSaddle(workspace, image, from, to);
            }
        } finally {
            image.flush();
        }
    }

    /** 旧路径在 48 之后没有消费者：迁移不了就删掉，免得留下永不生效的影子贴图。 */
    private static void discardPigSaddle(UpgradeWorkspace workspace, String from, String reason) throws IOException {
        workspace.deleteFile(from);
        workspace.deleteFile(from + ".mcmeta");
        warn(workspace, 48, from, reason + "; the old pig saddle texture has no consumer any more, so it was removed");
    }

    private static void writePaddedPigSaddle(UpgradeWorkspace workspace, BufferedImage image, String from, String to)
            throws IOException {
        int width = image.getWidth();
        int height = image.getHeight();
        BufferedImage padded = new BufferedImage(width, width, BufferedImage.TYPE_INT_ARGB);
        try {
            int[] row = new int[width];
            for (int y = 0; y < height; y++) {
                image.getRGB(0, y, width, 1, row, 0, width);
                padded.setRGB(0, y, width, 1, row, 0, width);
            }
            UpgradePng.writeNew(workspace.path(to), padded);
        } finally {
            padded.flush();
        }
        workspace.deleteFile(from);
    }

    private static void moveEquipmentTextures(UpgradeWorkspace workspace) throws IOException {
        // 24w36a EquipmentModel.Layer 与原版设备资产：仅已知原版材质，含皮革 overlay。
        List<String[]> pairs = new ArrayList<String[]>();
        for (String material : Arrays.asList("leather", "chainmail", "iron", "gold", "diamond", "netherite", "turtle")) {
            // 海龟鳞甲在 24w36a 的 EquipmentModel 里叫 turtle_scute（humanoid/turtle_scute.png），不是 turtle。
            String body = "turtle".equals(material) ? "turtle_scute" : material;
            pairs.add(new String[] { "models/armor/" + material + "_layer_1", "entity/equipment/humanoid/" + body });
            if (!"turtle".equals(material)) {
                pairs.add(new String[] { "models/armor/" + material + "_layer_2",
                        "entity/equipment/humanoid_leggings/" + material });
            }
        }
        pairs.add(new String[] { "models/armor/leather_layer_1_overlay", "entity/equipment/humanoid/leather_overlay" });
        pairs.add(new String[] { "models/armor/leather_layer_2_overlay", "entity/equipment/humanoid_leggings/leather_overlay" });
        pairs.add(new String[] { "entity/elytra", "entity/equipment/wings/elytra" });
        pairs.add(new String[] { "entity/wolf/wolf_armor", "entity/equipment/wolf_body/armadillo_scute" });
        pairs.add(new String[] { "entity/wolf/wolf_armor_overlay", "entity/equipment/wolf_body/armadillo_scute_overlay" });
        for (String material : HORSE_ARMOR_37) {
            pairs.add(new String[] { "entity/horse/armor/horse_armor_" + material,
                    "entity/equipment/horse_body/" + material });
        }
        for (String decor : LLAMA_DECOR_37) {
            pairs.add(new String[] { "entity/llama/decor/" + decor, "entity/equipment/llama_body/" + decor });
        }
        moveTexturePairs(workspace, 37, pairs.toArray(new String[0][]), true);
        moveTrimTextures(workspace);
        rewriteArmorTrimsAtlas(workspace);
        warnAssets(workspace, 37, "unknown equipment texture path does not infer layers, materials, or dye definitions; original preserved", "/textures/models/armor/");
    }

    private static void moveTrimTextures(UpgradeWorkspace workspace) throws IOException {
        String oldPrefix = "textures/trims/models/armor/";
        Set<String> trimStems = new LinkedHashSet<String>();
        for (String file : workspace.files()) {
            String relative = MigrationTables.assetPath(file);
            if (relative == null || !relative.startsWith(oldPrefix)) {
                continue;
            }
            if (file.endsWith(".png.mcmeta")) {
                trimStems.add(file.substring(0, file.length() - ".mcmeta".length()));
            } else if (file.endsWith(".png")) {
                trimStems.add(file);
            }
        }
        if (trimStems.isEmpty()) {
            return;
        }
        Set<String> occupied = occupiedFiles(workspace);
        Set<String> plannedTargets = new HashSet<String>();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (String oldPng : trimStems) {
            String relative = MigrationTables.assetPath(oldPng);
            String nsPrefix = oldPng.substring(0, oldPng.length() - relative.length());
            String name = relative.substring(oldPrefix.length());
            String newRel;
            if (name.endsWith("_leggings.png")) {
                newRel = "textures/trims/entity/humanoid_leggings/"
                        + name.substring(0, name.length() - "_leggings.png".length()) + ".png";
            } else {
                newRel = "textures/trims/entity/humanoid/" + name;
            }
            String newPng = nsPrefix + newRel;
            boolean hasPng = workspace.hasFile(oldPng);
            boolean hasMeta = workspace.hasFile(oldPng + ".mcmeta");
            String foldedPng = UpgradeWorkspace.fold(newPng);
            String foldedMeta = UpgradeWorkspace.fold(newPng + ".mcmeta");
            if (occupied.contains(foldedPng) || occupied.contains(foldedMeta) || !plannedTargets.add(foldedPng)) {
                // 目标处已有作者文件说明其已自行适配：旧文件按「挪」的原则删除，不得覆盖目标。
                warn(workspace, 37, hasPng ? oldPng : oldPng + ".mcmeta",
                        "target trim texture or sidecar already exists in the pack; obsolete source trim texture removed");
                if (hasPng) {
                    workspace.deleteFile(oldPng);
                }
                if (hasMeta) {
                    workspace.deleteFile(oldPng + ".mcmeta");
                }
                continue;
            }
            if (hasPng) {
                moves.put(oldPng, newPng);
            }
            if (hasMeta) {
                moves.put(oldPng + ".mcmeta", newPng + ".mcmeta");
            }
        }
        workspace.moveFiles(moves);
    }

    /** 24w36a 的 armor_trims 图集把 trims/models/armor/<name>[_leggings] 改指 trims/entity/humanoid[_leggings]/<name>；
     *  包覆写该图集时逐条改写，命名空间前缀原样保留（贴图文件本身也已按同一规则搬走）。 */
    private static void rewriteArmorTrimsAtlas(UpgradeWorkspace workspace) throws IOException {
        String expected = UpgradeWorkspace.fold(VANILLA + "atlases/armor_trims.json");
        String file = null;
        for (String candidate : workspace.files()) {
            if (UpgradeWorkspace.fold(candidate).equals(expected)) {
                file = candidate;
                break;
            }
        }
        if (file == null) {
            return;
        }
        Map<String, Object> root = readObject(workspace, 37, file);
        if (root == null) {
            return;
        }
        int rewritten = rewriteTrimAtlas(root);
        if (rewritten == 0) {
            return;
        }
        workspace.writeText(file, Json.write(root));
        warn(workspace, 37, file, "armor trim atlas entries moved under trims/entity/humanoid[_leggings] to match the"
                + " relocated trim textures; " + rewritten + " entr" + (rewritten == 1 ? "y" : "ies") + " rewritten");
    }

    @SuppressWarnings("unchecked")
    private static int rewriteTrimAtlas(Map<String, Object> root) {
        Object sources = root.get("sources");
        if (!(sources instanceof List)) {
            return 0;
        }
        int rewritten = 0;
        for (Object source : (List<Object>) sources) {
            if (!(source instanceof Map)) {
                continue;
            }
            Object textures = ((Map<String, Object>) source).get("textures");
            if (!(textures instanceof List)) {
                continue;
            }
            List<Object> entries = (List<Object>) textures;
            for (int i = 0; i < entries.size(); i++) {
                Object entry = entries.get(i);
                if (!(entry instanceof String)) {
                    continue;
                }
                String target = rewriteTrimPath((String) entry);
                if (target != null) {
                    entries.set(i, target);
                    rewritten++;
                }
            }
        }
        return rewritten;
    }

    private static String rewriteTrimPath(String value) {
        String namespace = "";
        String path = value;
        int colon = value.indexOf(':');
        if (colon >= 0) {
            namespace = value.substring(0, colon + 1);
            path = value.substring(colon + 1);
        }
        String prefix = "trims/models/armor/";
        if (!path.startsWith(prefix)) {
            return null;
        }
        String name = path.substring(prefix.length());
        if (name.endsWith("_leggings")) {
            return namespace + "trims/entity/humanoid_leggings/"
                    + name.substring(0, name.length() - "_leggings".length());
        }
        return namespace + "trims/entity/humanoid/" + name;
    }

    private static final String[] DARKER_TRIM_MODELS_44 = {
            "diamond_boots_diamond_darker_trim", "diamond_chestplate_diamond_darker_trim",
            "diamond_helmet_diamond_darker_trim", "diamond_leggings_diamond_darker_trim",
            "golden_boots_gold_darker_trim", "golden_chestplate_gold_darker_trim",
            "golden_helmet_gold_darker_trim", "golden_leggings_gold_darker_trim",
            "iron_boots_iron_darker_trim", "iron_chestplate_iron_darker_trim",
            "iron_helmet_iron_darker_trim", "iron_leggings_iron_darker_trim",
            "netherite_boots_netherite_darker_trim", "netherite_chestplate_netherite_darker_trim",
            "netherite_helmet_netherite_darker_trim", "netherite_leggings_netherite_darker_trim"
    };

    /** 24w45a：16 个原版纹饰物品模型去掉 _darker 后缀（如 iron_boots_iron_darker_trim → iron_boots_iron_trim），
     *  新 items 定义的 select 分支只引用无后缀名；旧模型整体改名并同步 overrides 引用。 */
    private static void renameDarkerTrimModels(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> names = new LinkedHashMap<String, String>();
        for (String model : DARKER_TRIM_MODELS_44) {
            names.put("item/" + model, "item/" + model.replace("_darker_trim", "_trim"));
        }
        Set<String> occupied = occupiedFiles(workspace);
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> name : names.entrySet()) {
            planFile(workspace, occupied, moves, 44, VANILLA + "models/" + name.getKey() + ".json",
                    VANILLA + "models/" + name.getValue() + ".json");
        }
        workspace.moveFiles(moves);
        rewriteModelReferences(workspace, 44, names, Collections.<String, String>emptyMap());
    }

    private static void moveEquipmentDefinitions(UpgradeWorkspace workspace) throws IOException {
        Set<String> occupied = occupiedFiles(workspace);
        for (String file : workspace.files()) {
            String relative = MigrationTables.assetPath(file);
            if (relative == null || !relative.startsWith("models/equipment/") || !relative.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, 44, file);
            if (root == null) {
                continue;
            }
            Map<String, Object> layers = JsonAccess.object(root.get("layers"));
            if (layers == null) {
                // 这里也可能是普通几何模型目录，不移动没有 layers 的文件。
                continue;
            }
            if (root.size() != 1 || !compatibleEquipmentLayers(layers)) {
                warn(workspace, 44, file, "cannot confirm equipment layers match target codec;"
                        + " the old models/equipment location is no longer read, so the file was removed");
                workspace.deleteFile(file);
                continue;
            }
            String assetRoot = file.substring(0, file.length() - relative.length());
            String destination = assetRoot + relative.substring("models/".length());
            if (occupied(workspace, occupied, destination)) {
                // 红线 13「挪」：目标处已有作者适配过的现代定义，旧文件不再被读取，删旧保新。
                warn(workspace, 44, file, "modern equipment definition already exists at " + destination
                        + "; obsolete source removed");
                workspace.deleteFile(file);
                continue;
            }
            workspace.moveFiles(Collections.singletonMap(file, destination));
            occupied.add(UpgradeWorkspace.fold(destination));
        }
    }

    /** 24w45a：builtin/entity 不再是可解析的模型，物品改由 items 定义里的 special 渲染器绘制。
     *  父模型只承担 display 变换与 particle，去掉失效父级即可保留作者写下的其余字段。 */
    private static void stripBuiltinEntityParents(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            String relative = MigrationTables.assetPath(file);
            if (relative == null || !relative.startsWith("models/item/") || !relative.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, 44, file);
            if (root == null || !"builtin/entity".equals(root.get("parent"))) {
                continue;
            }
            root.remove("parent");
            workspace.writeText(file, Json.write(root));
            warn(workspace, 44, file, "builtin/entity is no longer a model in format 44; removed the parent so the"
                    + " item's special renderer draws it and this model keeps its display transforms");
        }
    }

    private static boolean compatibleEquipmentLayers(Map<String, Object> layers) {
        if (layers.isEmpty()) {
            return false;
        }
        List<String> layerTypes = Arrays.asList("humanoid", "humanoid_leggings", "wings", "wolf_body", "horse_body", "llama_body");
        for (Map.Entry<String, Object> entry : layers.entrySet()) {
            if (!layerTypes.contains(entry.getKey()) || !(entry.getValue() instanceof List)
                    || ((List<?>) entry.getValue()).isEmpty()) {
                return false;
            }
            for (Object value : (List<?>) entry.getValue()) {
                Map<String, Object> layer = JsonAccess.object(value);
                if (layer == null || !MigrationTables.resourceId(layer.get("texture"))) {
                    return false;
                }
                for (String field : layer.keySet()) {
                    if ("texture".equals(field)
                            || ("use_player_texture".equals(field) && layer.get(field) instanceof Boolean)) {
                        continue;
                    }
                    if ("dyeable".equals(field)) {
                        Map<String, Object> dye = JsonAccess.object(layer.get(field));
                        if (dye != null && (dye.isEmpty() || (dye.size() == 1 && rgb(dye.get("color_when_undyed"))))) {
                            continue;
                        }
                    }
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean rgb(Object value) {
        if (value instanceof Long) {
            long rgb = ((Long) value).longValue();
            return rgb >= Integer.MIN_VALUE && rgb <= Integer.MAX_VALUE;
        }
        if (!(value instanceof List) || ((List<?>) value).size() != 3) {
            return false;
        }
        for (Object channel : (List<?>) value) {
            if (!(channel instanceof Number) || !Double.isFinite(((Number) channel).doubleValue())) {
                return false;
            }
        }
        return true;
    }

    private static void migrateCreakingHeart(UpgradeWorkspace workspace) throws IOException {
        Set<String> occupied = occupiedFiles(workspace);
        Map<String, String> textures = new LinkedHashMap<String, String>();
        textures.put("block/creaking_heart_active", "block/creaking_heart_awake");
        textures.put("block/creaking_heart_top_active", "block/creaking_heart_top_awake");
        Map<String, String> models = new LinkedHashMap<String, String>();
        models.put("block/creaking_heart_active", "block/creaking_heart_awake");
        models.put("block/creaking_heart_active_horizontal", "block/creaking_heart_awake_horizontal");
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> texture : textures.entrySet()) {
            // 目标已存在说明作者提前适配：按「挪」的规则删旧保新，不再中止整包升级。
            planTexturePair(workspace, occupied, moves, 47, texture.getKey(), texture.getValue());
        }
        for (Map.Entry<String, String> model : models.entrySet()) {
            planFile(workspace, occupied, moves, 47, VANILLA + "models/" + model.getKey() + ".json",
                    VANILLA + "models/" + model.getValue() + ".json");
        }
        workspace.moveFiles(moves);
        rewriteModelReferences(workspace, 47, models, textures);
        rewriteCreakingHeartState(workspace);
    }

    /** 47：active 布尔拆成三态 creaking_heart_state。active=true 等价 awake；active=false 在旧版同时覆盖
     *  dormant 与 uprooted，两个新状态都沿用旧模型，避免新状态落到缺失模型。作者已提前适配的键不覆盖。
     *  只处理原版命名空间 assets/minecraft/ 的同名文件；自定义命名空间不属于原版状态定义的变更。 */
    private static void rewriteCreakingHeartState(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.startsWith("assets/minecraft/")
                    || !"blockstates/creaking_heart.json".equals(MigrationTables.assetPath(file))) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, 47, file);
            if (root == null) {
                continue;
            }
            boolean changed = false;
            Map<String, Object> variants = JsonAccess.object(root.get("variants"));
            if (variants != null) {
                Map<String, Object> rewritten = new LinkedHashMap<String, Object>();
                for (Map.Entry<String, Object> variant : variants.entrySet()) {
                    String key = variant.getKey();
                    List<String> migrated = creakingVariantKeys(key);
                    if (migrated.isEmpty()) {
                        rewritten.put(key, variant.getValue());
                        continue;
                    }
                    for (String newKey : migrated) {
                        if (!variants.containsKey(newKey) && !rewritten.containsKey(newKey)) {
                            rewritten.put(newKey, variant.getValue());
                        }
                    }
                    changed = true;
                }
                if (changed) {
                    root.put("variants", rewritten);
                }
            }
            if (root.get("multipart") instanceof List) {
                for (Object value : (List<?>) root.get("multipart")) {
                    Map<String, Object> part = JsonAccess.object(value);
                    if (part == null) {
                        continue;
                    }
                    Object when = part.get("when");
                    Object migrated = creakingWhen(when);
                    if (migrated != when) {
                        part.put("when", migrated);
                        changed = true;
                    }
                }
            }
            if (changed) {
                workspace.writeText(file, Json.write(root));
                warn(workspace, 47, file, "boolean active became creaking_heart_state; active=true mapped to awake,"
                        + " active=false kept for uprooted and dormant");
            }
        }
    }

    /** 变体键的 active 映射为三态；空表表示键不含可识别的 active。active=false 生成两个键。 */
    private static List<String> creakingVariantKeys(String key) {
        List<String> parts = new ArrayList<String>();
        String active = null;
        for (String condition : key.split(",")) {
            String[] pair = condition.split("=", 2);
            if (pair.length == 2 && "active".equals(pair[0])) {
                active = pair[1];
            } else {
                parts.add(condition);
            }
        }
        if (!"true".equals(active) && !"false".equals(active)) {
            return Collections.emptyList();
        }
        List<String> states = new ArrayList<String>();
        if ("true".equals(active)) {
            states.add("awake");
        } else {
            states.add("uprooted");
            states.add("dormant");
        }
        List<String> keys = new ArrayList<String>();
        for (String state : states) {
            List<String> sorted = new ArrayList<String>(parts);
            sorted.add("creaking_heart_state=" + state);
            Collections.sort(sorted);
            StringBuilder out = new StringBuilder();
            for (String part : sorted) {
                if (out.length() > 0) {
                    out.append(',');
                }
                out.append(part);
            }
            keys.add(out.toString());
        }
        return keys;
    }

    /** multipart 的 when：字符串在 OR 组内替换；对象递归处理，active=false 用 OR 保留两个状态。 */
    private static Object creakingWhen(Object when) {
        if (when instanceof String) {
            return creakingWhenString((String) when);
        }
        Map<String, Object> object = JsonAccess.object(when);
        if (object == null) {
            return when;
        }
        Map<String, Object> rewritten = new LinkedHashMap<String, Object>();
        boolean changed = false;
        boolean inactive = false;
        for (Map.Entry<String, Object> entry : object.entrySet()) {
            Object value = entry.getValue();
            if (("OR".equals(entry.getKey()) || "AND".equals(entry.getKey())) && value instanceof List) {
                List<Object> items = new ArrayList<Object>();
                for (Object item : (List<?>) value) {
                    Object migrated = creakingWhen(item);
                    changed |= migrated != item;
                    items.add(migrated);
                }
                rewritten.put(entry.getKey(), items);
            } else if ("active".equals(entry.getKey())
                    && (value instanceof Boolean || "true".equals(value) || "false".equals(value))) {
                if (object.containsKey("creaking_heart_state")) {
                    // 作者已提前适配：旧属性没有消费者，丢弃。
                } else if (Boolean.TRUE.equals(value) || "true".equals(value)) {
                    rewritten.put("creaking_heart_state", "awake");
                } else {
                    inactive = true;
                }
                changed = true;
            } else {
                rewritten.put(entry.getKey(), value);
            }
        }
        if (!changed) {
            return when;
        }
        if (!inactive) {
            return rewritten;
        }
        Map<String, Object> states = new LinkedHashMap<String, Object>();
        states.put("OR", Arrays.<Object>asList(Collections.singletonMap("creaking_heart_state", "uprooted"),
                Collections.singletonMap("creaking_heart_state", "dormant")));
        if (rewritten.isEmpty()) {
            return states;
        }
        Map<String, Object> combined = new LinkedHashMap<String, Object>();
        combined.put("AND", Arrays.<Object>asList(states, rewritten));
        return combined;
    }

    private static Object creakingWhenString(String state) {
        if (!state.contains("active=")) {
            return state;
        }
        List<String> groups = new ArrayList<String>();
        for (String group : state.split(",")) {
            List<String> alternatives = new ArrayList<String>();
            for (String alternative : group.split("\\|")) {
                if ("active=true".equals(alternative)) {
                    alternatives.add("creaking_heart_state=awake");
                } else if ("active=false".equals(alternative)) {
                    alternatives.add("creaking_heart_state=uprooted");
                    alternatives.add("creaking_heart_state=dormant");
                } else {
                    alternatives.add(alternative);
                }
            }
            StringBuilder groupText = new StringBuilder();
            for (String alternative : alternatives) {
                if (groupText.length() > 0) {
                    groupText.append('|');
                }
                groupText.append(alternative);
            }
            groups.add(groupText.toString());
        }
        StringBuilder out = new StringBuilder();
        for (String group : groups) {
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(group);
        }
        return out.toString();
    }

    /** 47：猪模型画布从 64×32 扩到 64×64，新增区域完全透明；只扩 2:1 的无动画贴图，原有像素位置不变。 */
    private static void expandPigTextureCanvas(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!"textures/entity/pig/pig.png".equals(MigrationTables.assetPath(file))
                    || workspace.hasFile(file + ".mcmeta")) {
                continue;
            }
            UpgradePng.Png png = UpgradePng.dimensions(workspace.path(file));
            if (png.height * 2 != png.width) {
                continue;
            }
            BufferedImage image = UpgradePng.image(workspace.path(file));
            BufferedImage expanded = new BufferedImage(image.getWidth(), image.getWidth(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = expanded.createGraphics();
            try {
                graphics.drawImage(image, 0, 0, null);
            } finally {
                graphics.dispose();
            }
            UpgradePng.write(workspace.path(file), expanded);
        }
    }

    /** 50：25w05a 把温带猪/牛纹理改名，CowModel 画布由 64×32 改为 64×64，红/棕哞菇同步。
     *  画布只扩 2:1 的无动画贴图，原有像素坐标不变；左腿改为镜像采样与右腿相同的 UV 区域，
     *  单张贴图无法同时满足两侧，扩完保留原图并告警。 */
    private static void migratePigAndCowVariants50(UpgradeWorkspace workspace) throws IOException {
        expandCowTextureCanvas50(workspace, "textures/entity/cow/cow.png");
        expandCowTextureCanvas50(workspace, "textures/entity/cow/red_mooshroom.png");
        expandCowTextureCanvas50(workspace, "textures/entity/cow/brown_mooshroom.png");
        moveTexturePairs(workspace, 50, new String[][] {
                { "entity/pig/pig", "entity/pig/temperate_pig" },
                { "entity/cow/cow", "entity/cow/temperate_cow" }
        }, true);
    }

    private static void expandCowTextureCanvas50(UpgradeWorkspace workspace, String texture) throws IOException {
        String path = VANILLA + texture;
        if (!workspace.hasFile(path)) {
            return;
        }
        if (workspace.hasFile(path + ".mcmeta")) {
            warn(workspace, 50, path, "animation metadata prevents safe canvas expansion; retained at the legacy size");
            return;
        }
        UpgradePng.Png png = UpgradePng.dimensions(workspace.path(path));
        if (png.height * 2 != png.width) {
            return;
        }
        BufferedImage image = UpgradePng.image(workspace.path(path));
        BufferedImage expanded = new BufferedImage(image.getWidth(), image.getWidth(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = expanded.createGraphics();
        try {
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        UpgradePng.write(workspace.path(path), expanded);
        warn(workspace, 50, path, "canvas expanded to " + image.getWidth() + "x" + image.getWidth()
                + "; the mirrored left leg shares the right leg UV region and cannot be fixed in the texture");
    }

    private static void migrateMobEffectsAtlas(UpgradeWorkspace workspace) throws IOException {
        String old = VANILLA + "atlases/mob_effects.json";
        String target = VANILLA + "atlases/gui.json";
        if (!workspace.hasFile(old)) {
            return;
        }
        Map<String, Object> atlas = readObject(workspace, 60, old);
        if (atlas == null) {
            workspace.deleteFile(old);
            warn(workspace, 60, old, "unreadable status effects atlas; the atlas is no longer registered, so the file was removed");
            return;
        }
        Object sources = atlas.get("sources");
        if (atlas.size() != 1 || !(sources instanceof List)) {
            workspace.deleteFile(old);
            warn(workspace, 60, old, "unknown status effects atlas structure; the atlas is no longer registered,"
                    + " so the file was removed - merge its sources into gui.json by hand");
            return;
        }
        List<Object> migrated = new ArrayList<Object>();
        for (Object source : (List<?>) sources) {
            Map<String, Object> entry = migrateMobEffectsSource(JsonAccess.object(source));
            if (entry == null) {
                // 过滤和未知源依赖此前的输出与顺序，不能只复制列表中的一部分。
                workspace.deleteFile(old);
                warn(workspace, 60, old, "only directory and single atlas sources are supported; the atlas is no longer"
                        + " registered, so the file was removed - merge its sources into gui.json by hand");
                return;
            }
            migrated.add(entry);
        }
        if (migrated.isEmpty()) {
            workspace.deleteFile(old);
            return;
        }
        Map<String, Object> gui = new LinkedHashMap<String, Object>();
        List<Object> guiSources = new ArrayList<Object>();
        if (Files.exists(workspace.path(target), LinkOption.NOFOLLOW_LINKS)) {
            Map<String, Object> existing = readObject(workspace, 60, target);
            Object existingSources = existing == null ? null : existing.get("sources");
            if (!(existingSources instanceof List)) {
                workspace.deleteFile(old);
                warn(workspace, 60, old, "existing GUI atlas has no readable sources list; the old atlas is no longer"
                        + " registered, so it was removed - merge its sources into gui.json by hand");
                return;
            }
            gui.putAll(existing);
            guiSources.addAll((List<?>) existingSources);
        } else {
            // 包一旦提供 gui.json 就整份覆盖原版定义：新文件必须自己带上 60 节点原版的全部源，
            // 否则 GUI 的所有精灵都会从图集里消失。见 docs/diff/format-59-to-60/mob-effect-atlas.md。
            guiSources.add(atlasDirectory("gui/sprites", ""));
            guiSources.add(atlasDirectory("mob_effect", "mob_effect/"));
        }
        Set<String> present = new HashSet<String>();
        for (Object source : guiSources) {
            String key = atlasSourceKey(JsonAccess.object(source));
            if (key != null) {
                present.add(key);
            }
        }
        for (Object entry : migrated) {
            String key = atlasSourceKey(JsonAccess.object(entry));
            if (key != null && !present.add(key)) {
                warn(workspace, 60, old, "status effect atlas source already present in GUI atlas; skipped: " + key);
                continue;
            }
            guiSources.add(entry);
        }
        gui.put("sources", guiSources);
        workspace.writeText(target, Json.write(gui));
        // 60 不再注册 mob_effects 图集，旧定义已无消费者（红线 13）。
        workspace.deleteFile(old);
    }

    private static Map<String, Object> atlasDirectory(String source, String prefix) {
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("type", "directory");
        entry.put("source", source);
        entry.put("prefix", prefix);
        return entry;
    }

    private static String atlasSourceKey(Map<String, Object> source) {
        if (source == null) {
            return null;
        }
        Object type = source.get("type");
        if ("directory".equals(type) || "minecraft:directory".equals(type)) {
            return "directory:" + source.get("source") + ":" + source.getOrDefault("prefix", "");
        }
        if ("single".equals(type) || "minecraft:single".equals(type)) {
            Object resource = source.get("resource");
            return "single:" + resource + ":" + source.getOrDefault("sprite", resource);
        }
        return null;
    }

    private static Map<String, Object> migrateMobEffectsSource(Map<String, Object> old) {
        if (old == null) {
            return null;
        }
        Object type = old.get("type");
        Map<String, Object> entry = new LinkedHashMap<String, Object>(old);
        if ("directory".equals(type) || "minecraft:directory".equals(type)) {
            Object source = old.get("source");
            Object prefix = old.get("prefix");
            if (old.size() != 3 || !(source instanceof String) || !MigrationTables.resourcePath((String) source)
                    || !(prefix instanceof String) || !MigrationTables.resourcePath(prefix + "atlas_probe")) {
                return null;
            }
            entry.put("prefix", "mob_effect/" + prefix);
        } else if ("single".equals(type) || "minecraft:single".equals(type)) {
            Object resource = old.get("resource");
            Object sprite = old.getOrDefault("sprite", resource);
            if (old.size() != (old.containsKey("sprite") ? 3 : 2) || !MigrationTables.resourceId(resource) || !MigrationTables.resourceId(sprite)) {
                return null;
            }
            String id = (String) sprite;
            int colon = id.indexOf(':') + 1;
            entry.put("sprite", id.substring(0, colon) + "mob_effect/" + id.substring(colon));
        } else {
            return null;
        }
        return entry;
    }

    private static void rewriteModelReferences(UpgradeWorkspace workspace, int format, Map<String, String> models,
                                               Map<String, String> textures) throws IOException {
        for (String file : workspace.files()) {
            String path = MigrationTables.assetPath(file);
            if (path == null || !path.endsWith(".json")) {
                continue;
            }
            boolean model = path.startsWith("models/") && !path.startsWith("models/equipment/");
            boolean state = !models.isEmpty() && path.startsWith("blockstates/");
            if (!model && !state) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, format, file);
            if (root == null) {
                continue;
            }
            boolean changed = model ? rewriteGeometry(root, models, textures) : rewriteBlockstate(root, models);
            if (changed) {
                workspace.writeText(file, Json.write(root));
            }
        }
    }

    private static boolean rewriteGeometry(Map<String, Object> root, Map<String, String> models, Map<String, String> textures) {
        boolean changed = rewriteId(root, "parent", models);
        Map<String, Object> slots = JsonAccess.object(root.get("textures"));
        if (slots != null) {
            for (String slot : slots.keySet()) {
                changed |= rewriteId(slots, slot, textures);
            }
        }
        if (!models.isEmpty() && root.get("overrides") instanceof List) {
            for (Object override : (List<?>) root.get("overrides")) {
                changed |= rewriteId(JsonAccess.object(override), "model", models);
            }
        }
        if (root.get("elements") instanceof List) {
            for (Object value : (List<?>) root.get("elements")) {
                Map<String, Object> element = JsonAccess.object(value);
                Map<String, Object> faces = element == null ? null : JsonAccess.object(element.get("faces"));
                if (faces != null) {
                    for (Object face : faces.values()) {
                        changed |= rewriteId(JsonAccess.object(face), "texture", textures);
                    }
                }
            }
        }
        return changed;
    }

    private static boolean rewriteBlockstate(Map<String, Object> root, Map<String, String> models) {
        boolean changed = false;
        Map<String, Object> variants = JsonAccess.object(root.get("variants"));
        if (variants != null) {
            for (Object variant : variants.values()) {
                changed |= rewriteVariant(variant, models);
            }
        }
        if (root.get("multipart") instanceof List) {
            for (Object value : (List<?>) root.get("multipart")) {
                Map<String, Object> part = JsonAccess.object(value);
                if (part != null) {
                    changed |= rewriteVariant(part.get("apply"), models);
                }
            }
        }
        return changed;
    }

    private static boolean rewriteVariant(Object value, Map<String, String> models) {
        if (!(value instanceof List)) {
            return rewriteId(JsonAccess.object(value), "model", models);
        }
        boolean changed = false;
        for (Object variant : (List<?>) value) {
            changed |= rewriteId(JsonAccess.object(variant), "model", models);
        }
        return changed;
    }

    private static boolean rewriteId(Map<String, Object> object, String key, Map<String, String> names) {
        if (object == null || !(object.get(key) instanceof String)) {
            return false;
        }
        String old = (String) object.get(key);
        boolean vanilla = old.startsWith("minecraft:");
        String replacement = names.get(vanilla ? old.substring("minecraft:".length()) : old);
        if (replacement == null) {
            return false;
        }
        object.put(key, vanilla ? "minecraft:" + replacement : replacement);
        return true;
    }

    private static Map<String, Object> readObject(UpgradeWorkspace workspace, int format, String file) throws IOException {
        return workspace.readObject(file, "Format " + format);
    }

    private static Set<String> occupiedFiles(UpgradeWorkspace workspace) throws IOException {
        return workspace.foldedFiles();
    }

    private static boolean occupied(UpgradeWorkspace workspace, Set<String> files, String name) throws IOException {
        return workspace.isPresent(files, name);
    }

    private static void warnAssets(UpgradeWorkspace workspace, int format, String message, String... patterns)
            throws IOException {
        for (String file : workspace.files()) {
            String path = MigrationTables.assetPath(file);
            if (path == null) {
                continue;
            }
            for (String pattern : patterns) {
                if (pattern.endsWith("/") ? ("/" + path).startsWith(pattern) : path.endsWith(pattern)) {
                    warn(workspace, format, file, message);
                    return;
                }
            }
        }
    }

    private static void migrateOptionLanguageKeys(UpgradeWorkspace workspace) throws IOException {
        editLanguageJsons(workspace, "Format 18", root -> {
            boolean changed = false;
            for (Map.Entry<String, String> entry : OPTION_LANG_KEYS_18.entrySet()) {
                String oldKey = entry.getKey();
                String newKey = entry.getValue();
                if (root.containsKey(oldKey)) {
                    Object value = root.remove(oldKey);
                    if (!root.containsKey(newKey)) {
                        root.put(newKey, value);
                    }
                    changed = true;
                }
            }
            // 拆键派生：options.language 仍被按钮消费，只补 .title 标题键，两键并存。
            if (root.containsKey(OPTION_LANGUAGE_KEY_18) && !root.containsKey(OPTION_LANGUAGE_TITLE_KEY_18)) {
                root.put(OPTION_LANGUAGE_TITLE_KEY_18, root.get(OPTION_LANGUAGE_KEY_18));
                changed = true;
            }
            return changed;
        });
    }

    /** 1.20.3(23w45a) 无障碍引导按钮拆键：仅 onboarding 消费方改读新键，旧键保留并向新键派生值。 */
    private static void deriveAccessibilityOnboardingKey21(UpgradeWorkspace workspace) throws IOException {
        editLanguageJsons(workspace, "Format 21", root -> {
            if (root.containsKey(ACCESSIBILITY_KEY_21) && !root.containsKey(ACCESSIBILITY_ONBOARDING_KEY_21)) {
                root.put(ACCESSIBILITY_ONBOARDING_KEY_21, root.get(ACCESSIBILITY_KEY_21));
                return true;
            }
            return false;
        });
    }

    /** 1.20.3(22) 草丛拆键：注册 ID 改为 short_grass 后方块与物品读 block.minecraft.short_grass，
     *  旧键无消费方（原版 lang 残留保留不构成读取），按死键迁值删除；目标键已存在则只删旧键。 */
    private static void migrateShortGrassLanguageKey22(UpgradeWorkspace workspace) throws IOException {
        migrateVanillaDeadLanguageKey(workspace, 22, GRASS_BLOCK_KEY_22, SHORT_GRASS_BLOCK_KEY_22);
    }

    /** 原版注册 ID 改名的配套语言键处理：原版命名空间语言文件（assets/minecraft/lang/*.json，
     *  大小写折叠比对前缀）按死键迁值删除，目标键已存在则只删旧键；自定义命名空间不属于本次
     *  原版改名的定义变更，文件保留原样，含旧键时警告留痕（覆写自该格式起失效，交作者取舍）。 */
    private static void migrateVanillaDeadLanguageKey(UpgradeWorkspace workspace, int format,
            String oldKey, String newKey) throws IOException {
        String vanillaLangPrefix = UpgradeWorkspace.fold(VANILLA + "lang/");
        for (String file : workspace.files()) {
            if (!file.startsWith("assets/") || !file.contains("/lang/") || !file.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "Format " + format);
            if (root == null || !root.containsKey(oldKey)) {
                continue;
            }
            if (!UpgradeWorkspace.fold(file).startsWith(vanillaLangPrefix)) {
                warn(workspace, format, file, oldKey + " renamed to " + newKey + " in vanilla namespace; "
                        + "custom namespace language file is outside this rename, key retained for manual review");
                continue;
            }
            Object value = root.remove(oldKey);
            if (!root.containsKey(newKey)) {
                root.put(newKey, value);
            }
            workspace.writeText(file, Json.write(root));
        }
    }

    /** 1.20.5(24) 海龟鳞甲拆键：注册 ID 改为 turtle_scute 后物品读 item.minecraft.turtle_scute，
     *  旧键无消费方（原版 lang 残留保留不构成读取），按死键迁值删除；目标键已存在则只删旧键。 */
    private static void migrateScuteLanguageKey24(UpgradeWorkspace workspace) throws IOException {
        migrateVanillaDeadLanguageKey(workspace, 24, SCUTE_KEY_24, TURTLE_SCUTE_KEY_24);
    }

    /** 遍历语言 JSON（lang 合并是跨命名空间的聚合解析，须扫描全部命名空间的 lang 目录）；
     *  回调返回 true 表示有改动需要回写，坏 JSON/非 UTF-8 由 readObject 警告并保留原文件。 */
    private static void editLanguageJsons(UpgradeWorkspace workspace, String context, LanguageEdit edit) throws IOException {
        for (String file : workspace.files()) {
            if (!file.startsWith("assets/") || !file.contains("/lang/") || !file.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, context);
            if (root == null) {
                continue;
            }
            if (edit.apply(root)) {
                workspace.writeText(file, Json.write(root));
            }
        }
    }

    private interface LanguageEdit {
        boolean apply(Map<String, Object> root);
    }

    /** 1.20.3(23w43a) 重排蝙蝠模型贴图布局（64×64 → 32×32 新 UV）：仅定义在原版 minecraft 命名空间，
     *  旧贴图在新版必然取样错位，删除并由原版默认资源兜底；自定义命名空间不属于本次定义变更，保持原样。 */
    private static void deleteBatTextures(UpgradeWorkspace workspace) throws IOException {
        String vanillaPng = VANILLA + "textures/entity/bat.png";
        String vanillaMeta = vanillaPng + ".mcmeta";
        String pngFold = UpgradeWorkspace.fold(vanillaPng);
        String metaFold = UpgradeWorkspace.fold(vanillaMeta);
        String pngHit = null;
        String metaHit = null;
        for (String file : workspace.files()) {
            // 折叠后与原版完整路径精确比对（含 assets/minecraft/ 前缀）：不扫自定义命名空间，
            // 也不误命中子目录同名文件；大小写变体在大小写不敏感文件系统上同样挡住原版读取，按原版路径一并处理。
            String folded = UpgradeWorkspace.fold(file);
            if (folded.equals(pngFold)) {
                pngHit = file;
            } else if (folded.equals(metaFold)) {
                metaHit = file;
            }
        }
        if (pngHit == null && metaHit == null) {
            return;
        }
        // PNG 与 sidecar 成对清理：孤儿 mcmeta（PNG 已缺失的残留）同样失去挂载点，一并删除并记录。
        warn(workspace, 20, pngHit != null ? pngHit : metaHit, "vanilla re-laid the bat model texture to 32x32 with new UVs; "
                + "removed the incompatible old texture, vanilla default applies until it is repainted");
        if (pngHit != null) {
            workspace.deleteFile(pngHit);
        }
        if (metaHit != null) {
            workspace.deleteFile(metaHit);
        }
    }

    /** 1.20.5(24w11a) 将终末之诗暗角与世界内 GUI 背景/分隔线从原路径 1 对 2 拆分；原路径仍有 HUD/世界外消费者，非覆盖复制且保留原件。 */
    private static void splitCreditsVignetteAndInworldGui29(UpgradeWorkspace workspace) throws IOException {
        copyVanillaTextureSplits(workspace, 29, SPLIT_TEXTURES_29);
    }

    private static void copyVanillaTextureSplits(UpgradeWorkspace workspace, int format, String[][] pairs)
            throws IOException {
        Set<String> occupied = occupiedFiles(workspace);
        for (String[] pair : pairs) {
            String from = VANILLA + "textures/" + pair[0] + ".png";
            String fromMeta = from + ".mcmeta";
            String to = VANILLA + "textures/" + pair[1] + ".png";
            String toMeta = to + ".mcmeta";
            boolean png = workspace.hasFile(from);
            boolean meta = workspace.hasFile(fromMeta);
            if (!png && !meta) {
                continue;
            }
            if (isTargetPathBlocked(workspace, occupied, to) || isTargetPathBlocked(workspace, occupied, toMeta)) {
                warn(workspace, format, png ? from : fromMeta,
                        "target texture path " + to + " is blocked by directory or parent file; preserving original without overwriting");
                continue;
            }
            if (workspace.isPresent(occupied, to) || workspace.isPresent(occupied, toMeta)) {
                continue;
            }
            if (png) {
                workspace.copyFile(from, to);
                occupied.add(UpgradeWorkspace.fold(to));
            }
            if (meta) {
                workspace.copyFile(fromMeta, toMeta);
                occupied.add(UpgradeWorkspace.fold(toMeta));
            }
        }
    }

    private static boolean isTargetPathBlocked(UpgradeWorkspace workspace, Set<String> occupied, String target)
            throws IOException {
        return workspace.hasBlockedParent(occupied, target)
                || Files.isDirectory(workspace.path(target), LinkOption.NOFOLLOW_LINKS);
    }

    /** 34→35 的 bundle 与附魔光效死文件：24w33a 拆掉了它们的消费方，包内同名文件再也读不到。
     *  按完整原版路径折叠精确比对，自定义命名空间不读不改不报。 */
    private static void removeRetiredBundleAndGlint35(UpgradeWorkspace workspace) throws IOException {
        deleteVanillaFile(workspace, 35, "models/item/bundle_filled.json",
                "vanilla dropped the filled-bundle item model override in format 35: bundle.json no longer declares the "
                        + "filled predicate override, so this model can never be selected and was removed");
        deleteVanillaFile(workspace, 35, "textures/item/bundle_filled.png",
                "vanilla dropped the filled-bundle item texture in format 35 together with its model override; nothing "
                        + "samples this texture any more, so it was removed");
        deleteVanillaFile(workspace, 35, "textures/gui/sprites/container/bundle/background.png",
                "vanilla replaced the bundle tooltip background sprite with a single progress-bar border in format 35; "
                        + "the old sprite id is no longer referenced, so it was removed");
        deleteVanillaFile(workspace, 35, "textures/gui/sprites/container/bundle/background.png.mcmeta",
                "the bundle tooltip background sprite it belonged to was retired in format 35; the sidecar has no "
                        + "remaining owner and was removed");
        deleteVanillaFile(workspace, 35, "textures/gui/sprites/container/bundle/blocked_slot.png",
                "vanilla removed the blocked-slot bundle sprite in format 35 (the tooltip now draws a progress bar "
                        + "instead); the sprite id is gone from the code, so it was removed");
        deleteVanillaFile(workspace, 35, "textures/gui/sprites/container/bundle/slot.png",
                "vanilla removed the empty-slot bundle sprite in format 35 (the tooltip now draws a progress bar "
                        + "instead); the sprite id is gone from the code, so it was removed");
        deleteVanillaFile(workspace, 35, "textures/misc/enchanted_item_glint.png.mcmeta",
                "this sidecar never had a main texture: the glint sheet was renamed to enchanted_glint_item/entity long "
                        + "before format 35, so the sidecar was already orphaned and vanilla deleted it; removed the dead file");
    }

    /**
     * 24w38a 把未点亮的红石火把从亮模板拆到 template_torch_unlit(_wall)：旧 parent 仍然存在，
     * 所以不迁移不会加载失败，但会保留 shade:false 的全亮外观。只碰原版命名空间的这两个精确路径；
     * 作者已改写 parent 或自定义命名空间一律不动。
     */
    private static void migrateUnlitRedstoneTorchParents(UpgradeWorkspace workspace) throws IOException {
        rewriteModelParent(workspace, 39, "models/block/redstone_torch_off.json",
                "minecraft:block/template_redstone_torch", "minecraft:block/template_torch_unlit");
        rewriteModelParent(workspace, 39, "models/block/redstone_wall_torch_off.json",
                "minecraft:block/template_redstone_torch_wall", "minecraft:block/template_torch_wall_unlit");
    }

    /** 只改写与给定原版路径折叠相同、且 parent 仍是旧模板的模型；其余情况原样保留。 */
    private static void rewriteModelParent(UpgradeWorkspace workspace, int format, String relative,
            String oldParent, String newParent) throws IOException {
        String expected = UpgradeWorkspace.fold(VANILLA + relative);
        for (String file : workspace.files()) {
            if (!UpgradeWorkspace.fold(file).equals(expected)) {
                continue;
            }
            Map<String, Object> root = workspace.readObject(file, "Format " + format);
            if (root == null || !oldParent.equals(root.get("parent"))) {
                return;
            }
            root.put("parent", newParent);
            workspace.writeText(file, Json.write(root));
            warn(workspace, format, file, "the unlit torch now inherits " + newParent
                    + "; the old template is only used by the lit model and still renders unshaded");
            return;
        }
    }

    /** 只删与给定原版路径折叠相同的那个文件；大小写不同的实际文件按真实名字删，不误伤同名子目录。 */
    private static void deleteVanillaFile(UpgradeWorkspace workspace, int format, String relative, String message)
            throws IOException {
        String expected = UpgradeWorkspace.fold(VANILLA + relative);
        for (String file : workspace.files()) {
            if (!UpgradeWorkspace.fold(file).equals(expected)) {
                continue;
            }
            workspace.deleteFile(file);
            warn(workspace, format, file, message);
            return;
        }
    }

    /** 1.21.3(43)：Creaking Heart 的 creaking 三态改成布尔 active（24w44a）。
     *  active/dormant → true，disabled → false；变体键与 multipart 的 when 同步重写。 */
    private static void rewriteCreakingHeartProperties43(UpgradeWorkspace workspace) throws IOException {
        String file = VANILLA + "blockstates/creaking_heart.json";
        if (!workspace.hasFile(file)) {
            return;
        }
        Map<String, Object> root = readObject(workspace, 43, file);
        if (root == null) {
            return;
        }
        boolean changed = false;
        Map<String, Object> variants = JsonAccess.object(root.get("variants"));
        if (variants != null) {
            Map<String, Object> rewritten = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Object> variant : variants.entrySet()) {
                String key = variant.getKey();
                if (key.contains("creaking=")) {
                    rewritten.put(rewriteCreakingState43(key), variant.getValue());
                    changed = true;
                } else {
                    rewritten.put(key, variant.getValue());
                }
            }
            if (changed) {
                root.put("variants", rewritten);
            }
        }
        if (root.get("multipart") instanceof List) {
            for (Object value : (List<?>) root.get("multipart")) {
                Map<String, Object> part = JsonAccess.object(value);
                Object when = part == null ? null : part.get("when");
                Object rewritten = rewriteCreakingWhen43(when);
                if (part != null && rewritten != when && !rewritten.equals(when)) {
                    part.put("when", rewritten);
                    changed = true;
                }
            }
        }
        if (changed) {
            workspace.writeText(file, Json.write(root));
            warn(workspace, 43, file, "creaking=active|dormant became active=true and creaking=disabled became active=false;"
                    + " variant keys and multipart conditions rewritten");
        }
    }

    private static String rewriteCreakingState43(String state) {
        List<String> parts = new ArrayList<String>();
        for (String condition : state.split(",")) {
            String[] pair = condition.split("=", 2);
            if (pair.length == 2 && "creaking".equals(pair[0])) {
                parts.add("active=" + ("disabled".equals(pair[1]) ? "false" : "true"));
            } else {
                parts.add(condition);
            }
        }
        Collections.sort(parts);
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(part);
        }
        return out.toString();
    }

    /** when 可以是字符串、{"OR":[...]} 或 {"AND":[...]}；其它形状原样保留。 */
    private static Object rewriteCreakingWhen43(Object when) {
        if (when instanceof String) {
            String state = (String) when;
            return state.contains("creaking=") ? rewriteCreakingState43(state) : when;
        }
        Map<String, Object> object = JsonAccess.object(when);
        if (object == null) {
            return when;
        }
        Map<String, Object> rewritten = new LinkedHashMap<String, Object>();
        boolean changed = false;
        for (Map.Entry<String, Object> entry : object.entrySet()) {
            Object value = entry.getValue();
            if (("OR".equals(entry.getKey()) || "AND".equals(entry.getKey())) && value instanceof List) {
                List<Object> items = new ArrayList<Object>();
                for (Object item : (List<?>) value) {
                    Object migrated = rewriteCreakingWhen43(item);
                    changed |= migrated != item;
                    items.add(migrated);
                }
                rewritten.put(entry.getKey(), items);
            } else if ("creaking".equals(entry.getKey()) && value instanceof String) {
                rewritten.put("active", "disabled".equals(value) ? "false" : "true");
                changed = true;
            } else {
                rewritten.put(entry.getKey(), value);
            }
        }
        return changed ? rewritten : when;
    }

    /** 1.21.3(43)：纹饰材质索引整体除以 10，物品模型 trim_type 谓词同步除以 10；其余谓词不动。 */
    private static void scaleTrimTypePredicates43(UpgradeWorkspace workspace) throws IOException {
        for (String name : TRIM_ITEM_MODELS_43) {
            String file = VANILLA + "models/item/" + name + ".json";
            if (!workspace.hasFile(file)) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, 43, file);
            if (root == null || !(root.get("overrides") instanceof List)) {
                continue;
            }
            int scaled = 0;
            for (Object value : (List<?>) root.get("overrides")) {
                Map<String, Object> override = JsonAccess.object(value);
                Map<String, Object> predicate = override == null ? null : JsonAccess.object(override.get("predicate"));
                Object trim = predicate == null ? null : predicate.get("trim_type");
                if (trim instanceof Number) {
                    predicate.put("trim_type", scaleTrimType43((Number) trim));
                    scaled++;
                }
            }
            if (scaled > 0) {
                workspace.writeText(file, Json.write(root));
                warn(workspace, 43, file, scaled + " trim_type predicate threshold(s) divided by 10 to match the rescaled"
                        + " trim material item_model_index; resin is a new material and was not added");
            }
        }
    }

    private static Object scaleTrimType43(Number value) {
        return Double.valueOf(new BigDecimal(value.toString()).movePointLeft(1).doubleValue());
    }

    /** 58(25w17a)：定位条圆点由单张 7×7 + 距离渐隐改为 waypoint_style 选图（9×9 多档）。
     *  旧图是作者给的既有素材，不能丢：复制到 hud/locator_bar_dot/ 并写一份单精灵 waypoint_style。
     *  新版没有 alpha 渐隐、距离档位也无法从一张图推导，这两点损失在告警里说明。
     *  作者已自带 waypoint_style 或目标精灵时视为提前适配，不覆盖。 */
    private static void migrateLocatorBarDot58(UpgradeWorkspace workspace) throws IOException {
        String legacy = VANILLA + "textures/gui/sprites/hud/locator_bar_player.png";
        if (!workspace.hasFile(legacy)) {
            return;
        }
        String style = VANILLA + "waypoint_style/default.json";
        if (workspace.hasFile(style)) {
            discardLocatorDot58(workspace, legacy, "the pack already ships waypoint_style/default.json; keeping the author's"
                    + " adaptation");
            return;
        }
        String target = VANILLA + "textures/gui/sprites/hud/locator_bar_dot/locator_bar_player.png";
        if (workspace.hasFile(target)) {
            discardLocatorDot58(workspace, legacy, "hud/locator_bar_dot/locator_bar_player.png already exists; keeping it");
            return;
        }
        workspace.copyFile(legacy, target);
        workspace.writeNewText(style, "{\n  \"sprites\": [\n    \"minecraft:locator_bar_player\"\n  ]\n}\n");
        warn(workspace, 58, legacy, "carried the legacy locator dot over as a single waypoint sprite"
                + " (hud/locator_bar_dot/locator_bar_player.png + waypoint_style/default.json); the newer renderer"
                + " picks between several 9x9 sprites by distance and no longer fades by distance, so the dot keeps"
                + " one fixed tier and the 7x7 art is scaled to 9x9");
        workspace.deleteFile(legacy);
        if (workspace.hasFile(legacy + ".mcmeta")) {
            workspace.deleteFile(legacy + ".mcmeta");
            warn(workspace, 58, legacy + ".mcmeta", "sprite metadata was not carried over: the waypoint sprite has a"
                    + " different size and the old sidecar may describe frames that no longer line up; removed it"
                    + " together with the unread legacy sprite");
        }
    }

    /** 旧定位点路径在 58 之后不再被读取：作者已适配或无法搬运时删掉，不留影子文件。 */
    private static void discardLocatorDot58(UpgradeWorkspace workspace, String legacy, String reason)
            throws IOException {
        workspace.deleteFile(legacy);
        workspace.deleteFile(legacy + ".mcmeta");
        warn(workspace, 58, legacy, reason + "; the legacy locator dot has no consumer any more, so it was removed");
    }

    /** 58(25w17a)：天空与星星从 position 拆成 core/sky 与 core/stars。
     *  旧 position 覆写里的 FOG_IS_SKY 分支在 58 永远不成立；把它（连同 define）带进 sky.vsh/fsh
     *  才能保住作者对天空的定制。stars 的新管线不再绑定雾 uniform，照搬会拿到 0 值雾把星星涂黑，
     *  所以只告警不迁移。position 本身仍被 dragon_rays_depth 使用，原文件保留。 */
    private static void migratePositionSky58(UpgradeWorkspace workspace) throws IOException {
        String[] stages = { "vsh", "fsh" };
        for (String stage : stages) {
            String source = VANILLA + "shaders/core/position." + stage;
            if (!workspace.hasFile(source)) {
                continue;
            }
            String text = workspace.readText(source, "Format 58");
            if (text.indexOf("FOG_IS_SKY") < 0) {
                warn(workspace, 58, source, "sky and stars now use core/sky and core/stars; this override no longer"
                        + " affects them (position is only used by dragon_rays_depth)");
                continue;
            }
            String target = VANILLA + "shaders/core/sky." + stage;
            if (workspace.hasFile(target)) {
                warn(workspace, 58, source, "the pack already ships sky." + stage + "; keeping the author's"
                        + " adaptation");
                continue;
            }
            workspace.writeNewText(target, defineSky(text));
            warn(workspace, 58, source, "sky now uses core/sky; copied the FOG_IS_SKY branch into sky." + stage
                    + " with the define restored so the author's sky customization keeps applying; stars now uses"
                    + " core/stars without fog and is not migrated");
        }
    }

    /** 把 FOG_IS_SKY 插在 #version 之后（GLSL 要求 #version 首行），旧 #ifdef 分支在 sky 程序里继续成立。 */
    private static String defineSky(String text) {
        int version = text.indexOf("#version");
        if (version < 0) {
            return "#define FOG_IS_SKY\n" + text;
        }
        int lineEnd = text.indexOf('\n', version);
        if (lineEnd < 0) {
            return text + "\n#define FOG_IS_SKY\n";
        }
        return text.substring(0, lineEnd + 1) + "#define FOG_IS_SKY\n" + text.substring(lineEnd + 1);
    }

    /** 59(25w18a)：定位条箭头由 14×5 的横向双帧改为 7×10 的纵向双帧，帧时长改由 animation 边车
     *  描述（第一帧 10 tick、第二帧 4 tick，与旧渲染器的 ticks%14>9 逐 tick 等价）。像素原样重排，
     *  只是把左右两半叠成上下两半，帧高仍取旧图高度。作者已有的 animation 段说明他自行帧化，不猜帧序。 */
    private static void migrateLocatorBarArrows59(UpgradeWorkspace workspace) throws IOException {
        migrateLocatorBarArrow59(workspace, "up");
        migrateLocatorBarArrow59(workspace, "down");
    }

    private static void migrateLocatorBarArrow59(UpgradeWorkspace workspace, String direction) throws IOException {
        String file = GUI + "sprites/hud/locator_bar_arrow_" + direction + ".png";
        if (!workspace.hasFile(file)) {
            return;
        }
        String meta = file + ".mcmeta";
        Map<String, Object> metadata = null;
        if (workspace.hasFile(meta)) {
            metadata = workspace.readObject(meta, "Format 59");
            if (metadata == null) {
                warn(workspace, 59, meta, "metadata could not be parsed; the legacy arrow pair is kept unchanged");
                return;
            }
            if (metadata.containsKey("animation")) {
                return;
            }
        }
        BufferedImage image = UpgradePng.image(workspace.path(file));
        int width = image.getWidth();
        int height = image.getHeight();
        if (width % 2 != 0) {
            warn(workspace, 59, file, "odd width " + width + " cannot be split into two horizontal frames; kept unchanged");
            return;
        }
        int frameWidth = width / 2;
        BufferedImage stacked = new BufferedImage(frameWidth, height * 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                stacked.setRGB(x % frameWidth, x < frameWidth ? y : y + height, image.getRGB(x, y));
            }
        }
        UpgradePng.write(workspace.path(file), stacked);
        if (metadata != null) {
            metadata.remove("gui");
            metadata.put("animation", arrowAnimation59(height));
            workspace.writeText(meta, Json.write(metadata));
        } else if (height != 5) {
            Map<String, Object> root = new LinkedHashMap<String, Object>();
            root.put("animation", arrowAnimation59(height));
            workspace.writeNewText(meta, Json.write(root));
        }
        warn(workspace, 59, file, "stacked the horizontal frames vertically as " + frameWidth + "x" + (height * 2)
                + "; animation is metadata driven now (frame 0: 10 ticks, frame 1: 4 ticks, height " + height + ")"
                + (metadata != null ? " and the sidecar was rewritten"
                        : height != 5 ? " and a sidecar was created" : " and the inherited sidecar already matches"));
    }

    private static Map<String, Object> arrowAnimation59(int frameHeight) {
        List<Object> frames = new ArrayList<Object>();
        frames.add(arrowFrame59(0, 10));
        frames.add(arrowFrame59(1, 4));
        Map<String, Object> animation = new LinkedHashMap<String, Object>();
        animation.put("frames", frames);
        animation.put("height", Long.valueOf(frameHeight));
        return animation;
    }

    private static Map<String, Object> arrowFrame59(int index, int time) {
        Map<String, Object> frame = new LinkedHashMap<String, Object>();
        frame.put("index", Long.valueOf(index));
        frame.put("time", Long.valueOf(time));
        return frame;
    }

    /** 59(25w18a)：post_effect/atlas/blockstate/item 四个加载器改用 Gson 严格模式（前导 BOM 由 Gson 自己跳过）。
     *  旧包里的注释、尾逗号等宽松写法会让整份文件加载失败：能宽松解析的就按严格 JSON 重写；解析不了的
     *  文件在新版已无消费者，删除并记录。加载器不区分命名空间，所以所有命名空间都要处理。 */
    private static void normalizeStrictJson59(UpgradeWorkspace workspace) throws IOException {
        for (String file : new ArrayList<String>(workspace.files())) {
            if (!strictJsonFamily59(file)) {
                continue;
            }
            String text = workspace.readText(file, "Format 59");
            if (text == null) {
                continue;
            }
            if (text.length() > Json.MAX_INPUT_CHARS) {
                warn(workspace, 59, file, "JSON exceeds the migration parser budget; kept unchanged");
                continue;
            }
            try {
                Json.parseStrict(text);
                continue;
            } catch (JsonException notStrict) {
                // 继续：尝试宽松读入后重写。
            }
            Object value;
            try {
                value = Json.parse(text);
            } catch (JsonException broken) {
                workspace.deleteFile(file);
                warn(workspace, 59, file, "lenient JSON could not be parsed either (" + broken.getMessage()
                        + "); removed because the 59 loader rejects it");
                continue;
            }
            String normalized;
            try {
                normalized = Json.write(value);
                Json.parseStrict(normalized);
            } catch (JsonException | IllegalArgumentException failure) {
                workspace.deleteFile(file);
                warn(workspace, 59, file, "could not be re-serialized as strict JSON (" + failure.getMessage()
                        + "); removed because the 59 loader rejects it");
                continue;
            }
            workspace.writeText(file, normalized);
            warn(workspace, 59, file, "accepted lenient JSON (comments or trailing commas); rewritten as strict JSON");
        }
    }

    private static boolean strictJsonFamily59(String file) {
        String path = MigrationTables.assetPath(file);
        if (path == null || !path.endsWith(".json")) {
            return false;
        }
        return path.startsWith("post_effect/") || path.startsWith("atlases/")
                || path.startsWith("blockstates/") || path.startsWith("items/");
    }

    private static void warn(UpgradeWorkspace workspace, int format, String file, String message) {
        workspace.warnFormat(format, file, message);
    }
}
