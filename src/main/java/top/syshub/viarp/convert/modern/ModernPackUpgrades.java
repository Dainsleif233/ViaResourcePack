package top.syshub.viarp.convert.modern;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import top.syshub.viarp.convert.UpgradeWorkspace;
import top.syshub.viarp.json.Json;
import top.syshub.viarp.json.JsonAccess;
import top.syshub.viarp.pack.PackFormat;

/** 现代格式的增量内容规则；只处理已选 overlay 投影后的 assets/。 */
public final class ModernPackUpgrades {

    private static final String VANILLA = UpgradeWorkspace.VANILLA;
    /** light 物品的旧单模型/单贴图引用；item/light_00 这类带后缀的新模型不算。 */
    private static final Pattern LIGHT_ITEM_REFERENCE =
            Pattern.compile("(?:minecraft:)?item/light(?![A-Za-z0-9_.-])");
    private static final String LEGACY_PALETTE = "trims/color_palettes/";
    private static final List<String> TRIM_MATERIALS = Arrays.asList("amethyst", "copper", "diamond", "emerald",
            "gold", "iron", "lapis", "netherite", "quartz", "redstone", "resin");
    private static final List<String> DARK_PALETTES = Arrays.asList("copper_darker", "diamond_darker",
            "gold_darker", "iron_darker", "netherite_darker");
    // 注册入口、贴图源、新注册 ID；格式 97 并非所有旧贴图都与旧入口同名。
    private static final String[][] MAP_RENAMES_96 = {
            {"ancient_city_map", "ancient_city_map", "buried_ancient_city_map"},
            {"mineshaft_map", "mineshaft_map", "buried_mineshaft_map"},
            {"abandoned_campsite_map", "abandoned_campsite_map", "abandoned_camp_map"}
    };
    private static final String[][] MAP_RENAMES_97 = {
            {"ocean_explorer_map", "ocean_monument_map", "ocean_monument_map"},
            {"woodland_explorer_map", "woodland_mansion_map", "woodland_mansion_map"},
            {"trial_explorer_map", "trial_chamber_map", "buried_trial_chambers_map"},
            {"jungle_explorer_map", "jungle_temple_map", "jungle_pyramid_map"},
            {"swamp_explorer_map", "swamp_hut_map", "swamp_hut_map"}
    };
    // 67.0：链条方块/物品改名为 iron_chain，资源路径整体挪动；旧包覆写要跟着改名。
    private static final String[][] CHAIN_RENAMES_67 = {
            {"blockstates/chain.json", "blockstates/iron_chain.json"},
            {"items/chain.json", "items/iron_chain.json"},
            {"models/block/chain.json", "models/block/iron_chain.json"},
            {"models/item/chain.json", "models/item/iron_chain.json"}
    };
    private static final String[][] CHAIN_TEXTURE_RENAMES_67 = {
            {"textures/block/chain.png", "textures/block/iron_chain.png"},
            {"textures/item/chain.png", "textures/item/iron_chain.png"}
    };
    // 102.0：冰锥模型与交叉贴图去掉 down 段，attached 变体改成 icicle_base_<thickness>；旧路径不再被原版引用。
    private static final String[][] ICICLE_RENAMES_102 = {
            {"block/icicle_down_base", "block/icicle_base"},
            {"block/icicle_down_frustum", "block/icicle_frustum"},
            {"block/icicle_down_middle", "block/icicle_middle"},
            {"block/icicle_down_tip", "block/icicle_tip"},
            {"block/icicle_down_tip_merge", "block/icicle_tip_merge"},
            {"block/icicle_down_base_base", "block/icicle_base_base"},
            {"block/icicle_down_frustum_base", "block/icicle_base_frustum"},
            {"block/icicle_down_middle_base", "block/icicle_base_middle"},
            {"block/icicle_down_tip_base", "block/icicle_base_tip"},
            {"block/icicle_down_tip_merge_base", "block/icicle_base_tip_merge"}
    };
    // 71.0 的 MipmapStrategy.CODEC 只接受这些序列化名；未知值会让该纹理的 metadata 解析失败。
    private static final List<String> MIPMAP_STRATEGIES_71 = Arrays.asList(
            "auto", "mean", "cutout", "strict_cutout", "dark_cutout");
    // 88.0：sign/bed 模板模型统一加 template_ 前缀；旧 id 不再被原版引用，包内 parent 引用要跟着改。
    private static final List<String> RETIRED_TEMPLATE_MODELS_88 = Arrays.asList(
            "block/sign_rot_0", "block/sign_rot_1", "block/sign_rot_2", "block/sign_rot_3",
            "block/wall_sign",
            "block/hanging_sign_rot_0", "block/hanging_sign_rot_1", "block/hanging_sign_rot_2",
            "block/hanging_sign_rot_3",
            "block/attached_hanging_sign_rot_0", "block/attached_hanging_sign_rot_1",
            "block/attached_hanging_sign_rot_2", "block/attached_hanging_sign_rot_3",
            "block/wall_hanging_sign", "block/bed_head", "block/bed_foot");
    // 88.0 删除了引用这两个 GUI sprite 的好友联机界面；sprite id 已不存在。
    private static final List<String> RETIRED_GUI_SPRITES_88 = Arrays.asList(
            "textures/gui/sprites/friends/multiplayer/invite.png",
            "textures/gui/sprites/friends/multiplayer/join_request.png");
    // 100.0：社交交互界面拆成 friends / player interactions，这些 GUI 精灵不再被引用。
    // button*.png 仍在用，只删 png 已删的边车。
    private static final List<String> RETIRED_GUI_SPRITES_100 = Arrays.asList(
            "textures/gui/sprites/friends/loading.png",
            "textures/gui/sprites/friends/loading.png.mcmeta",
            "textures/gui/sprites/friends/remove.png",
            "textures/gui/sprites/pause_menu/social_interactions.png",
            "textures/gui/sprites/toast/social_interactions.png");
    // 100.0 移除了 minecraft:item_snowball 粒子类型，对应的粒子描述没有消费者。
    private static final List<String> RETIRED_PARTICLE_DEFINITIONS_100 = Arrays.asList(
            "particles/item_snowball.json");
    // 100.2：冰锥模板模型加 template_ 前缀；旧 id 不再被原版引用，包内 parent 引用要跟着改。
    private static final String[][] ICICLE_TEMPLATE_RENAMES_100 = {
            {"block/icicle", "block/template_icicle"},
            {"block/icicle_base", "block/template_icicle_base"}
    };

    private ModernPackUpgrades() {
    }

    public static void apply(PackFormat entered, UpgradeWorkspace workspace)
            throws IOException {
        int major = entered.major();
        int minor = entered.minor();
        if (major == 65 && minor == 0) {
            PostEffect65Upgrades.apply(workspace);
        } else if (major == 65 && minor == 2) {
            Lightmap65Upgrades.apply(workspace);
        } else if (major == 67 && minor == 0) {
            migrateChainRename(workspace);
        } else if (major == 68 && minor == 0) {
            Shader68Upgrades.apply(workspace);
        } else if (major == 69 && minor == 0) {
            Shader69Diagnostics.inspect(workspace);
        } else if (major == 70 && minor == 0) {
            AliasFiles aliases = new AliasFiles(workspace);
            aliases.texture("environment/sun", "environment/celestial/sun");
            aliases.texture("environment/end_flash", "environment/celestial/end_flash");
            CelestialMoonUpgrade.apply(workspace);
            Gui70Upgrades.apply(workspace);
            Shader70Upgrades.apply(workspace);
        } else if (major == 71 && minor == 0) {
            migrateMipmapMetadata(workspace);
        } else if (major == 73 && minor == 0) {
            if (workspace.hasFile(VANILLA + "atlases/blocks.json")) {
                workspace.warn("73.0: retained custom blocks atlas; review item sprite sources for the separate items atlas.");
            }
            ItemAtlasSplitDiagnostics.inspect(workspace);
        } else if (major == 74 && minor == 0) {
            BlockModelAtlasUpgrade.apply(workspace);
        } else if (major == 75 && minor == 0) {
            Shader75Upgrades.apply(workspace);
        } else if (major == 76 && minor == 0) {
            Lightmap76Upgrades.apply(workspace);
        } else if (major == 77 && minor == 0) {
            EntityTextureMoves77Upgrade.apply(workspace);
        } else if (major == 79 && minor == 0) {
            Gui79Upgrades.apply(workspace);
            Shader79Upgrades.apply(workspace);
        } else if (major == 80 && minor == 0) {
            Shader80Upgrades.apply(workspace);
        } else if (major == 81 && minor == 0) {
            BannerBase81Upgrades.apply(workspace);
            TranslucentModel81Upgrades.apply(workspace);
        } else if (major == 82 && minor == 0) {
            Shader82Upgrades.apply(workspace);
        } else if (major == 83 && minor == 0) {
            SpecialItemTransforms.apply(workspace);
        } else if (major == 84 && minor == 0) {
            Shader84Upgrades.apply(workspace);
        } else if (major == 85 && minor == 0) {
            Shader85Upgrades.apply(workspace);
        } else if ((major == 86 && minor <= 1) || (major == 87 && minor == 0)) {
            EntitySheetUpgrades.apply(entered, workspace);
        } else if (major == 88 && minor == 0) {
            AliasFiles aliases = new AliasFiles(workspace);
            Map<String, String> sprites = new LinkedHashMap<String, String>();
            for (String oldId : Arrays.asList("block/quartz_pillar", "block/purpur_pillar")) {
                addTextureAlias(aliases, sprites, oldId, oldId + "_side");
            }
            Map<String, String> models = new LinkedHashMap<String, String>();
            for (String oldId : RETIRED_TEMPLATE_MODELS_88) {
                String newId = "block/template_" + oldId.substring("block/".length());
                if (aliases.file(VANILLA + "models/" + oldId + ".json", VANILLA + "models/" + newId + ".json")) {
                    models.put(oldId, newId);
                }
            }
            rewriteModelReferences(workspace, sprites, models);
            removeRetiredGuiSprites88(workspace);
        } else if (major == 89 && minor == 0) {
            migrateTrimPalettes(workspace);
            migrateIndentedTemplate(workspace);
        } else if (major == 90 && minor == 0) {
            Shader90Upgrades.apply(workspace);
        } else if (major == 91 && minor == 0) {
            migrateElementShade(workspace);
            migrateLightItem(workspace);
            Shader91Upgrades.apply(workspace);
        } else if (major == 92 && minor == 0) {
            Shader92Upgrades.apply(workspace);
        } else if (major == 93 && minor == 0) {
            Shader93Upgrades.apply(workspace);
        } else if (major == 94 && minor == 0) {
            migrateEquipmentTrimOverrides(workspace);
            Shader94Upgrades.apply(workspace);
        } else if (major == 95 && minor == 0) {
            replaceLegacyMapTints(workspace);
            Shader95Upgrades.apply(workspace);
            removeDeadMapMarkings(workspace);
        } else if (major == 96 && minor == 0) {
            migrateExplorerMaps(workspace, MAP_RENAMES_96);
            Shader96Upgrades.apply(workspace);
        } else if (major == 97 && minor == 0) {
            migrateExplorerMaps(workspace, MAP_RENAMES_97);
        } else if (major == 98 && minor == 0) {
            Shader98Upgrades.apply(workspace);
        } else if (major == 99 && minor == 0) {
            Shader99Upgrades.apply(workspace);
        } else if (major == 100 && minor == 0) {
            removeRetiredResources100(workspace, RETIRED_GUI_SPRITES_100,
                    "the 100.0 social-interaction screens were split into friends and player interactions, so this GUI sprite has no consumer; removed it");
            removeRetiredResources100(workspace, RETIRED_PARTICLE_DEFINITIONS_100,
                    "the item_snowball particle type was removed in 100.0, so this particle definition has no consumer; removed it");
        } else if (major == 100 && minor == 2) {
            migrateIcicleTemplates(workspace);
            Shader100Upgrades.apply(workspace);
        } else if (major == 101 && minor == 0) {
            migrateCubeTopTemplate(workspace);
        } else if (major == 102 && minor == 0) {
            migrateIcicleRename(workspace);
            Shader102Upgrades.apply(workspace);
        } else if (major == 103 && minor == 0) {
            Shader103Upgrades.apply(workspace);
        } else if (major == 104 && minor == 0) {
            Lang104Upgrades.apply(workspace);
            Shader104Upgrades.apply(workspace);
        }

        if (minor == 0 && (major == 85 || major == 96)) {
            ShaderBoundaryDiagnostics.inspect(major, workspace);
        }
        if ((major == 65 && minor == 0) || (major == 69 && minor == 0)
                || (major == 75 && minor == 0) || (major == 84 && minor == 0)
                || (major == 88 && minor == 0) || (major == 97 && minor == 1)) {
            warnUnsupportedExtensions(workspace);
        }
    }

    private static void migrateMipmapMetadata(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            String relative = assetPath(file);
            if (!relative.startsWith("textures/") || !relative.endsWith(".png.mcmeta")) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, file);
            Map<String, Object> texture = JsonAccess.object(root, "texture");
            if (texture == null) {
                continue;
            }
            boolean changed = false;
            Object current = texture.get("mipmap_strategy");
            if (current != null
                    && !(current instanceof String && MIPMAP_STRATEGIES_71.contains(current))) {
                // 71.0 的 codec 只接受这 5 个枚举名；其它值会让整张精灵的 metadata 解析失败并被丢弃。
                texture.remove("mipmap_strategy");
                workspace.warn("71.0: removed invalid texture.mipmap_strategy from " + file
                        + "; the texture falls back to auto.");
                changed = true;
                current = null;
            }
            if (texture.containsKey("darkened_cutout_mipmap")) {
                Object legacy = texture.remove("darkened_cutout_mipmap");
                changed = true;
                if (!(legacy instanceof Boolean)) {
                    workspace.warn("71.0: dropped invalid texture.darkened_cutout_mipmap from " + file);
                } else {
                    String strategy = Boolean.TRUE.equals(legacy) ? "dark_cutout" : "auto";
                    if (current != null && !strategy.equals(current)) {
                        workspace.warn("71.0: texture.mipmap_strategy conflicts with darkened_cutout_mipmap in "
                                + file + "; the existing mipmap_strategy takes precedence.");
                    } else {
                        texture.put("mipmap_strategy", strategy);
                    }
                }
            }
            if (changed) {
                writeObject(workspace, file, root);
            }
        }
    }

    private static void migrateTrimPalettes(UpgradeWorkspace workspace) throws IOException {
        AliasFiles aliases = new AliasFiles(workspace);
        Map<String, String> palettes = new LinkedHashMap<String, String>();
        palettes.put(LEGACY_PALETTE + "trim_palette", "trim_base");
        for (String name : TRIM_MATERIALS) {
            palettes.put(LEGACY_PALETTE + name, "trim/" + name);
        }
        for (String name : DARK_PALETTES) {
            palettes.put(LEGACY_PALETTE + name, "trim/" + name);
        }
        for (Map.Entry<String, String> pair : palettes.entrySet()) {
            aliases.texture(pair.getKey(), "palettes/" + pair.getValue());
        }

        String removedAtlas = VANILLA + "atlases/armor_trims.json";
        // 原版不再注册该图集：定义文件永远不会被解析，删除以免作者误以为自定义来源仍生效。
        if (workspace.hasFile(removedAtlas)) {
            workspace.deleteFile(removedAtlas);
            workspace.warn("89.0: removed " + removedAtlas + "; vanilla no longer registers this atlas, so its "
                    + "sources can never be consumed. Entity trims now use runtime palettes; keep equipment "
                    + "overrides and palette sidecars instead.");
        }
        for (String file : workspace.files()) {
            String relative = assetPath(file);
            if (relative.startsWith("atlases/") && relative.endsWith(".json")) {
                rewritePaletteSources(workspace, file, palettes);
            } else if (relative.startsWith("textures/trims/entity/") && relative.endsWith(".png")
                    && isTrimEntityLayer(relative)) {
                // 该路径仍被装备纹饰定义消费，补上运行期调色板基准即可保持旧观感。
                ensureBasePalette(workspace, file);
            }
        }
    }

    private static void migrateIndentedTemplate(UpgradeWorkspace workspace) throws IOException {
        final String oldTemplate = "block/template_farmland";
        final String newTemplate = "block/template_cube_bottom_top_indented";
        if (workspace.hasFile(VANILLA + "models/" + oldTemplate + ".json")) {
            // 包自带旧模板时 parent 仍能解析，作者也可能改过几何，保持原样。
            return;
        }
        for (String file : workspace.files()) {
            if (!isGeometry(file)) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, file);
            if (root == null || !oldTemplate.equals(vanillaPath(JsonAccess.string(root, "parent", "")))) {
                continue;
            }
            // 89.0 删除了旧模板，几何与 UV 完全相同，只把纹理变量拆成 bottom/side。
            root.put("parent", "minecraft:" + newTemplate);
            Map<String, Object> textures = JsonAccess.object(root, "textures");
            if (textures != null && textures.containsKey("dirt")) {
                Object dirt = textures.get("dirt");
                // 保留 dirt 供 particle 等引用继续解析，只补新模板需要的变量。
                if (!textures.containsKey("bottom")) {
                    textures.put("bottom", dirt);
                }
                if (!textures.containsKey("side")) {
                    textures.put("side", dirt);
                }
            }
            writeObject(workspace, file, root);
        }
    }

    private static void migrateCubeTopTemplate(UpgradeWorkspace workspace) throws IOException {
        final String oldTemplate = "block/cube_top";
        final String newTemplate = "block/cube_bottom_top";
        if (workspace.hasFile(VANILLA + "models/" + oldTemplate + ".json")) {
            // 包自带旧模板时 parent 仍能解析，作者也可能改过几何，保持原样。
            return;
        }
        for (String file : workspace.files()) {
            if (!isGeometry(file)) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, file);
            if (root == null || !oldTemplate.equals(vanillaPath(JsonAccess.string(root, "parent", "")))) {
                continue;
            }
            // 101.0 删除了旧模板：几何相同，但旧模板的 down 面取 #side，新模板取 #bottom，补一个等价的 bottom。
            root.put("parent", "minecraft:" + newTemplate);
            Map<String, Object> textures = JsonAccess.object(root, "textures");
            if (textures == null) {
                textures = new LinkedHashMap<String, Object>();
                root.put("textures", textures);
            }
            Object side = textures.get("side");
            if (!textures.containsKey("bottom")) {
                // 本文件已有 side 时直接复制，避免新模板里多一跳解析。
                textures.put("bottom", side != null ? side : "#side");
            } else if (side != null && !side.equals(textures.get("bottom"))) {
                workspace.warn("101.0: " + file + " defines bottom=" + textures.get("bottom")
                        + " while cube_top rendered the down face from side=" + side
                        + "; kept the author's bottom, so the down face may differ");
            }
            writeObject(workspace, file, root);
        }
    }

    private static boolean isTrimEntityLayer(String relative) {
        return relative.startsWith("textures/trims/entity/humanoid/")
                || relative.startsWith("textures/trims/entity/humanoid_leggings/");
    }

    private static void ensureBasePalette(UpgradeWorkspace workspace, String texture) throws IOException {
        String file = texture + ".mcmeta";
        Map<String, Object> root = workspace.hasFile(file) ? readObject(workspace, file)
                : new LinkedHashMap<String, Object>();
        if (root == null || root.containsKey("palette")) {
            return;
        }
        Map<String, Object> palette = new LinkedHashMap<String, Object>();
        palette.put("base_palette", "minecraft:trim_base");
        root.put("palette", palette);
        writeObject(workspace, file, root);
    }

    private static void rewritePaletteSources(UpgradeWorkspace workspace, String file, Map<String, String> palettes)
            throws IOException {
        Map<String, Object> root = readObject(workspace, file);
        List<Object> sources = JsonAccess.array(root, "sources");
        if (sources == null) {
            return;
        }
        boolean changed = false;
        for (Object value : sources) {
            Map<String, Object> source = JsonAccess.object(value);
            if (!"paletted_permutations".equals(vanillaPath(JsonAccess.string(source, "type", "")))) {
                continue;
            }
            changed |= rewritePaletteField(workspace, file, source, "palette_key", palettes);
            Map<String, Object> permutations = JsonAccess.object(source, "permutations");
            if (permutations != null) {
                for (String key : permutations.keySet()) {
                    changed |= rewritePaletteField(workspace, file, permutations, key, palettes);
                }
            }
        }
        if (changed) {
            writeObject(workspace, file, root);
        }
    }

    private static boolean rewritePaletteField(UpgradeWorkspace workspace, String file, Map<String, Object> object,
                                                String field, Map<String, String> palettes) throws IOException {
        String id = JsonAccess.string(object, field, "");
        if (replaceId(object, field, palettes)) {
            return true;
        }
        // A source pack may already carry the new palette; otherwise it cannot be inferred from the old ID alone.
        if (resourceId(id)) {
            int colon = id.indexOf(':');
            String namespace = colon < 0 ? "minecraft" : id.substring(0, colon);
            String path = colon < 0 ? id : id.substring(colon + 1);
            if (!"trim_base".equals(vanillaPath(id)) && !knownTrimPalette(vanillaPath(id))
                    && !workspace.hasFile("assets/" + namespace + "/textures/palettes/" + path + ".png")) {
                workspace.warn("89.0: retained custom or unresolved palette ID " + id + " in " + file
                        + "; it must resolve under textures/palettes/ on the target.");
            }
        }
        return false;
    }

    private static void migrateEquipmentTrimOverrides(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            String relative = assetPath(file);
            if (!relative.startsWith("equipment/") || !relative.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, file);
            if (root == null || !root.containsKey("trim_palette_replacements")) {
                continue;
            }
            Map<String, Object> replacements = JsonAccess.object(root, "trim_palette_replacements");
            if (root.containsKey("trim_overrides") || replacements == null) {
                workspace.warn("94.0: retained invalid/conflicting equipment trim overrides: " + file);
                continue;
            }
            List<Object> converted = new ArrayList<Object>();
            Set<String> materials = new HashSet<String>();
            for (Map.Entry<String, Object> entry : replacements.entrySet()) {
                String old = vanillaPath(entry.getKey());
                String material = old.startsWith("trim/") ? old.substring(5) : "";
                if (!TRIM_MATERIALS.contains(material) || !materials.add(material) || !(entry.getValue() instanceof String)
                        || !resourceId((String) entry.getValue())) {
                    converted = null;
                    break;
                }
                Map<String, Object> when = new LinkedHashMap<String, Object>();
                when.put("material", "minecraft:" + material);
                Map<String, Object> override = new LinkedHashMap<String, Object>();
                override.put("when", when);
                override.put("palette", entry.getValue());
                converted.add(override);
            }
            if (converted == null) {
                workspace.warn("94.0: retained legacy trim_palette_replacements in " + file
                        + "; choose explicit trim material or pattern IDs for the new ordered trim_overrides.");
                continue;
            }
            root.remove("trim_palette_replacements");
            root.put("trim_overrides", converted);
            writeObject(workspace, file, root);
        }
    }

    private static void migrateElementShade(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!isGeometry(file)) {
                continue;
            }
            Map<String, Object> model = readObject(workspace, file);
            List<Object> elements = JsonAccess.array(model, "elements");
            if (elements == null) {
                continue;
            }
            boolean changed = false;
            for (Object value : elements) {
                Map<String, Object> element = JsonAccess.object(value);
                if (element == null || !element.containsKey("shade")) {
                    continue;
                }
                Object shade = element.get("shade");
                if (!(shade instanceof Boolean) || (element.containsKey("shade_direction_override")
                        && (!Boolean.FALSE.equals(shade) || !"up".equals(element.get("shade_direction_override"))))) {
                    workspace.warn("91.0: retained invalid/conflicting elements[].shade in " + file
                            + "; the target uses shade_direction_override.");
                    continue;
                }
                element.remove("shade");
                if (Boolean.FALSE.equals(shade)) {
                    element.put("shade_direction_override", "up");
                }
                changed = true;
            }
            if (changed) {
                writeObject(workspace, file, model);
            }
        }
    }

    /**
     * 91.0 的 light 物品改为按 block state 的 level 选 item/light_00..15，旧的单模型与单贴图失去消费者。
     * 只有包内没有其它文件引用它们时才删除：作者可能自带 items/light.json，或别的模型仍以它为 parent。
     */
    private static void migrateLightItem(UpgradeWorkspace workspace) throws IOException {
        List<String> files = workspace.files();
        String model = findFolded(files, VANILLA + "models/item/light.json");
        String texture = findFolded(files, VANILLA + "textures/item/light.png");
        if (model == null && texture == null) {
            return;
        }
        for (String file : files) {
            if (file.equals(model) || file.equals(texture) || !file.endsWith(".json")) {
                continue;
            }
            String text = workspace.readText(file, "Format 91 light item");
            if (text != null && LIGHT_ITEM_REFERENCE.matcher(text).find()) {
                return;
            }
        }
        if (model != null) {
            workspace.deleteFile(model);
            workspace.warn("91.0: " + model + " has no consumer; the light item now selects item/light_00..15 by "
                    + "block state level. Removed the legacy model.");
        }
        if (texture != null) {
            workspace.deleteFile(texture);
            workspace.warn("91.0: " + texture + " has no consumer; the light item now uses item/light_00..15. "
                    + "Removed the legacy texture.");
            String metadata = findFolded(files, texture + ".mcmeta");
            if (metadata != null) {
                workspace.deleteFile(metadata);
            }
        }
    }

    private static String findFolded(List<String> files, String expected) {
        String folded = UpgradeWorkspace.fold(expected);
        for (String file : files) {
            if (UpgradeWorkspace.fold(file).equals(folded)) {
                return file;
            }
        }
        return null;
    }

    private static void migrateExplorerMaps(UpgradeWorkspace workspace, String[][] renames) throws IOException {
        AliasFiles aliases = new AliasFiles(workspace);
        Map<String, String> sprites = new LinkedHashMap<String, String>();
        Map<String, String> models = new LinkedHashMap<String, String>();
        for (String[] rename : renames) {
            String oldModel = "item/" + rename[0];
            String oldSprite = "item/" + rename[1];
            String target = "item/" + rename[2];
            if (!oldSprite.equals(target)) {
                addTextureAlias(aliases, sprites, oldSprite, target);
            }
            if (aliases.file(VANILLA + "models/" + oldModel + ".json", VANILLA + "models/" + target + ".json")) {
                models.put(oldModel, target);
            }
            aliases.file(VANILLA + "items/" + rename[0] + ".json", VANILLA + "items/" + rename[2] + ".json");
        }
        rewriteModelReferences(workspace, sprites, models);
        for (String file : workspace.files()) {
            if (!file.startsWith(VANILLA + "lang/") || !file.endsWith(".json")
                    || file.indexOf('/', (VANILLA + "lang/").length()) >= 0) {
                continue;
            }
            Map<String, Object> language = readObject(workspace, file);
            if (language == null) {
                continue;
            }
            boolean changed = false;
            for (String[] rename : renames) {
                Object value = language.get("item.minecraft." + rename[0]);
                String destination = "item.minecraft." + rename[2];
                if (value instanceof String && !language.containsKey(destination)) {
                    language.put(destination, value);
                    changed = true;
                }
            }
            if (changed) {
                writeObject(workspace, file, language);
            }
        }
    }

    /**
     * 67.0 把链条方块与物品改名为 iron_chain：旧路径的文件在新版本没有消费者，
     * 必须整体挪到新路径并同步改写引用；目标已存在说明包已自行适配，删旧保新。
     */
    private static void migrateChainRename(UpgradeWorkspace workspace) throws IOException {
        Set<String> paths = workspace.foldedFiles();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        for (String[] rename : CHAIN_RENAMES_67) {
            planRenameMove(workspace, paths, moves, VANILLA + rename[0], VANILLA + rename[1], false, 67);
        }
        for (String[] rename : CHAIN_TEXTURE_RENAMES_67) {
            planRenameMove(workspace, paths, moves, VANILLA + rename[0], VANILLA + rename[1], true, 67);
        }
        workspace.moveFiles(moves);
        rewriteChainReferences(workspace);
    }

    /**
     * 100.2 把冰锥模板模型改名为 template_icicle(-base)：旧 id 在新版本没有消费者，
     * 必须整体挪到新路径并同步改写引用；目标已存在说明包已自行适配，删旧保新。
     */
    private static void migrateIcicleTemplates(UpgradeWorkspace workspace) throws IOException {
        Set<String> paths = workspace.foldedFiles();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        Map<String, String> replacements = new LinkedHashMap<String, String>();
        for (String[] rename : ICICLE_TEMPLATE_RENAMES_100) {
            planRenameMove(workspace, paths, moves, VANILLA + "models/" + rename[0] + ".json",
                    VANILLA + "models/" + rename[1] + ".json", false, "100.2");
            replacements.put(rename[0], rename[1]);
        }
        workspace.moveFiles(moves);
        rewriteReferencedIds(workspace, replacements, VANILLA);
    }

    /**
     * 102.0 把冰锥模型与交叉贴图去掉 down 段（attached 变体改成 icicle_base_<thickness>）：
     * 旧路径在新版本没有消费者，必须整体挪到新路径并同步改写引用；目标已存在说明包已自行适配，删旧保新。
     */
    private static void migrateIcicleRename(UpgradeWorkspace workspace) throws IOException {
        Set<String> paths = workspace.foldedFiles();
        Map<String, String> moves = new LinkedHashMap<String, String>();
        Map<String, String> replacements = new LinkedHashMap<String, String>();
        for (String[] rename : ICICLE_RENAMES_102) {
            planRenameMove(workspace, paths, moves, VANILLA + "models/" + rename[0] + ".json",
                    VANILLA + "models/" + rename[1] + ".json", false, 102);
            planRenameMove(workspace, paths, moves, VANILLA + "textures/" + rename[0] + ".png",
                    VANILLA + "textures/" + rename[1] + ".png", true, 102);
            replacements.put(rename[0], rename[1]);
        }
        workspace.moveFiles(moves);
        rewriteReferencedIds(workspace, replacements, "assets/");
    }

    /** PNG 与 .mcmeta 侧车作为一个冲突单元，和 {@link AliasFiles} 的口径一致。 */
    private static void planRenameMove(UpgradeWorkspace workspace, Set<String> paths, Map<String, String> moves,
                                       String source, String target, boolean metadata, int format) throws IOException {
        planRenameMove(workspace, paths, moves, source, target, metadata, format + ".0");
    }

    private static void planRenameMove(UpgradeWorkspace workspace, Set<String> paths, Map<String, String> moves,
                                       String source, String target, boolean metadata, String version) throws IOException {
        boolean primary = workspace.hasFile(source);
        boolean sidecar = metadata && workspace.hasFile(source + ".mcmeta");
        if (!primary && !sidecar) {
            return;
        }
        if (workspace.isOccupied(paths, target) || (metadata && workspace.isOccupied(paths, target + ".mcmeta"))) {
            if (primary) {
                workspace.deleteFile(source);
            }
            if (sidecar) {
                workspace.deleteFile(source + ".mcmeta");
            }
            workspace.warn(version + ": removed legacy " + source + (sidecar ? " (+ .mcmeta)" : "")
                    + "; the renamed destination " + target + " already exists and is kept");
            return;
        }
        if (primary) {
            moves.put(source, target);
        }
        if (sidecar) {
            moves.put(source + ".mcmeta", target + ".mcmeta");
        }
    }

    /** 只改写 minecraft 命名空间里的精确资源 ID，不碰 copper_chain、chain_command_block 等同前缀名。 */
    private static void rewriteChainReferences(UpgradeWorkspace workspace) throws IOException {
        Map<String, String> replacements = new LinkedHashMap<String, String>();
        replacements.put("block/chain", "block/iron_chain");
        replacements.put("item/chain", "item/iron_chain");
        rewriteReferencedIds(workspace, replacements, VANILLA);
    }

    /** 逐个 JSON 节点改写精确资源 ID；scope 限定扫描的文件前缀。 */
    private static void rewriteReferencedIds(UpgradeWorkspace workspace, Map<String, String> replacements,
                                             String scope) throws IOException {
        for (String file : workspace.files()) {
            if (!file.startsWith(scope) || !file.endsWith(".json")) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, file);
            if (root != null && rewriteExactIds(root, replacements)) {
                writeObject(workspace, file, root);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean rewriteExactIds(Object node, Map<String, String> replacements) {
        boolean changed = false;
        if (node instanceof Map) {
            for (Map.Entry<String, Object> entry : ((Map<String, Object>) node).entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) {
                    String replacement = exactIdReplacement((String) value, replacements);
                    if (replacement != null) {
                        entry.setValue(replacement);
                        changed = true;
                    }
                } else {
                    changed |= rewriteExactIds(value, replacements);
                }
            }
        } else if (node instanceof List) {
            List<Object> list = (List<Object>) node;
            for (int i = 0; i < list.size(); i++) {
                Object value = list.get(i);
                if (value instanceof String) {
                    String replacement = exactIdReplacement((String) value, replacements);
                    if (replacement != null) {
                        list.set(i, replacement);
                        changed = true;
                    }
                } else {
                    changed |= rewriteExactIds(value, replacements);
                }
            }
        }
        return changed;
    }

    private static String exactIdReplacement(String id, Map<String, String> replacements) {
        int colon = id.indexOf(':');
        if (colon >= 0 && !"minecraft".equals(id.substring(0, colon))) {
            return null;
        }
        String path = colon < 0 ? id : id.substring(colon + 1);
        String replacement = replacements.get(path);
        if (replacement == null) {
            return null;
        }
        return colon < 0 ? replacement : "minecraft:" + replacement;
    }

    private static void addTextureAlias(AliasFiles aliases, Map<String, String> sprites, String from, String to)
            throws IOException {
        if (aliases.texture(from, to)) {
            sprites.put(from, to);
        }
    }

    /** 88.0 删掉了唯一引用这两个 sprite 的好友联机界面：GUI sprite 按 id 取用，id 不在就没有消费者。 */
    private static void removeRetiredGuiSprites88(UpgradeWorkspace workspace) throws IOException {
        for (String relative : RETIRED_GUI_SPRITES_88) {
            String expected = UpgradeWorkspace.fold(VANILLA + relative);
            for (String file : workspace.files()) {
                if (UpgradeWorkspace.fold(file).equals(expected)) {
                    workspace.deleteFile(file);
                    workspace.warnFormat(88, file,
                            "the friends multiplayer screen was removed in 88.0, so this GUI sprite has no consumer; removed it");
                    break;
                }
            }
        }
    }

    /** 100.0 删掉的 id 不再被原版引用：按 id 取用的资源在包里留着只会占位。 */
    private static void removeRetiredResources100(UpgradeWorkspace workspace, List<String> relatives, String reason)
            throws IOException {
        for (String relative : relatives) {
            String file = findFolded(workspace.files(), VANILLA + relative);
            if (file != null) {
                workspace.deleteFile(file);
                workspace.warnFormat(100, file, reason);
            }
        }
    }

    private static void rewriteModelReferences(UpgradeWorkspace workspace, Map<String, String> sprites,
                                               Map<String, String> models) throws IOException {
        if (sprites.isEmpty() && models.isEmpty()) {
            return;
        }
        for (String file : workspace.files()) {
            if (isGeometry(file)) {
                Map<String, Object> root = readObject(workspace, file);
                if (root != null && rewriteGeometry(root, sprites, models)) {
                    writeObject(workspace, file, root);
                }
            } else if (!models.isEmpty() && isItemDefinition(file)) {
                Map<String, Object> root = readObject(workspace, file);
                boolean changed = false;
                for (Map<String, Object> node : itemNodes(root)) {
                    String type = vanillaPath(JsonAccess.string(node, "type", ""));
                    if ("model".equals(type)) {
                        changed |= replaceId(node, "model", models);
                    } else if ("special".equals(type)) {
                        changed |= replaceId(node, "base", models);
                    }
                }
                if (changed) {
                    writeObject(workspace, file, root);
                }
            }
        }
    }

    private static boolean rewriteGeometry(Map<String, Object> model, Map<String, String> sprites,
                                           Map<String, String> models) {
        boolean changed = replaceId(model, "parent", models);
        Map<String, Object> textures = JsonAccess.object(model, "textures");
        if (textures != null) {
            for (String key : textures.keySet()) {
                changed |= replaceId(textures, key, sprites);
            }
        }
        List<Object> elements = JsonAccess.array(model, "elements");
        if (elements != null) {
            for (Object value : elements) {
                Map<String, Object> faces = JsonAccess.object(JsonAccess.object(value), "faces");
                if (faces != null) {
                    for (Object face : faces.values()) {
                        changed |= replaceId(JsonAccess.object(face), "texture", sprites);
                    }
                }
            }
        }
        return changed;
    }

    /**
     * 95.0 移除了 map_color 着色来源：留在 tints 里的旧条目会让整份物品定义在解码时被拒。
     * tints 按下标对应 tintindex，直接删除会让后面的条目前移，所以原位换成白色常量
     * （乘法中性色，对被替换项与删除视觉等价），其余条目和原版回退继续生效。
     */
    private static void replaceLegacyMapTints(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!isItemDefinition(file)) {
                continue;
            }
            Map<String, Object> root = readObject(workspace, file);
            if (root == null) {
                continue;
            }
            int replaced = 0;
            for (Map<String, Object> node : itemNodes(root)) {
                if (!"model".equals(vanillaPath(JsonAccess.string(node, "type", "")))) {
                    continue;
                }
                List<Object> tints = JsonAccess.array(node, "tints");
                if (tints == null) {
                    continue;
                }
                for (int i = 0; i < tints.size(); i++) {
                    if (!"map_color".equals(vanillaPath(JsonAccess.string(JsonAccess.object(tints.get(i)), "type", "")))) {
                        continue;
                    }
                    Map<String, Object> replacement = new LinkedHashMap<String, Object>();
                    replacement.put("type", "minecraft:constant");
                    replacement.put("value", -1);
                    tints.set(i, replacement);
                    replaced++;
                }
            }
            if (replaced == 0) {
                continue;
            }
            writeObject(workspace, file, root);
            workspace.warn("95.0: replaced " + replaced + " map_color tint entr" + (replaced == 1 ? "y" : "ies")
                    + " with a neutral constant in " + file + "; the tint source was removed in format 95 and an "
                    + "unknown tint type rejects the whole item definition");
        }
    }

    /**
     * 95.0 删除了 filled_map 的 markings 层：原版不再提供 textures/item/filled_map_markings.png，
     * models/item/filled_map.json 也只剩 layer0。包内的 markings 贴图若没有任何包内引用就删除；
     * 模型仍引用它、而包又没自带贴图时去掉该层，避免缺纹理。作者自带模型与贴图时保持原样。
     */
    private static void removeDeadMapMarkings(UpgradeWorkspace workspace) throws IOException {
        String texture = VANILLA + "textures/item/filled_map_markings.png";
        if (workspace.hasFile(texture) && !isFilledMapMarkingsReferenced(workspace)) {
            workspace.deleteFile(texture);
            if (workspace.hasFile(texture + ".mcmeta")) {
                workspace.deleteFile(texture + ".mcmeta");
            }
            workspace.warnFormat(95, texture, "vanilla removed the filled_map markings layer in format 95 and no "
                    + "file in the pack references it; removed the unreachable texture");
        }
        String model = VANILLA + "models/item/filled_map.json";
        if (!workspace.hasFile(model) || workspace.hasFile(texture)) {
            return;
        }
        Map<String, Object> root = readObject(workspace, model);
        Map<String, Object> textures = JsonAccess.object(root, "textures");
        if (textures == null) {
            return;
        }
        List<String> removed = new ArrayList<String>();
        for (String key : new ArrayList<String>(textures.keySet())) {
            if ("item/filled_map_markings".equals(vanillaPath(String.valueOf(textures.get(key))))) {
                textures.remove(key);
                removed.add(key);
            }
        }
        if (removed.isEmpty()) {
            return;
        }
        writeObject(workspace, model, root);
        workspace.warnFormat(95, model, "vanilla removed the filled_map markings layer in format 95 and the pack "
                + "does not provide the texture; removed dangling texture entries " + removed);
    }

    /** 任何包内 JSON 提到 markings 就算仍被引用；读不了时保守地当作被引用。 */
    private static boolean isFilledMapMarkingsReferenced(UpgradeWorkspace workspace) throws IOException {
        for (String file : workspace.files()) {
            if (!file.startsWith("assets/") || !file.endsWith(".json")) {
                continue;
            }
            String text;
            try {
                text = workspace.readText(file, "Modern format migration");
            } catch (IOException e) {
                return true;
            }
            if (text.contains("filled_map_markings")) {
                return true;
            }
        }
        return false;
    }

    /** 只访问 vanilla item-model 子节点槽；不深入 NBT、自定义属性、tint 或 special 渲染器对象。 */
    private static List<Map<String, Object>> itemNodes(Map<String, Object> root) {
        List<Map<String, Object>> nodes = new ArrayList<Map<String, Object>>();
        Deque<Map<String, Object>> pending = new ArrayDeque<Map<String, Object>>();
        push(pending, JsonAccess.object(root, "model"));
        while (!pending.isEmpty()) {
            Map<String, Object> node = pending.pop();
            nodes.add(node);
            String type = vanillaPath(JsonAccess.string(node, "type", ""));
            if ("condition".equals(type)) {
                push(pending, JsonAccess.object(node, "on_true"));
                push(pending, JsonAccess.object(node, "on_false"));
            } else if ("select".equals(type) || "range_dispatch".equals(type)) {
                push(pending, JsonAccess.object(node, "fallback"));
                List<Object> entries = JsonAccess.array(node, "select".equals(type) ? "cases" : "entries");
                if (entries != null) {
                    for (Object entry : entries) {
                        push(pending, JsonAccess.object(JsonAccess.object(entry), "model"));
                    }
                }
            } else if ("composite".equals(type)) {
                List<Object> children = JsonAccess.array(node, "models");
                if (children != null) {
                    for (Object child : children) {
                        push(pending, JsonAccess.object(child));
                    }
                }
            }
        }
        return nodes;
    }

    private static void push(Deque<Map<String, Object>> pending, Map<String, Object> child) {
        if (child != null) {
            pending.push(child);
        }
    }

    private static void warnUnsupportedExtensions(UpgradeWorkspace workspace) throws IOException {
        boolean shaders = false;
        boolean extensions = false;
        for (String file : workspace.files()) {
            String relative = assetPath(file);
            shaders |= relative.startsWith("shaders/") || relative.startsWith("post_effect/");
            extensions |= relative.startsWith("optifine/") || relative.startsWith("mcpatcher/")
                    || relative.startsWith("citresewn/");
        }
        if (shaders) {
            workspace.warn("Retained custom shaders/post effects; verify target uniforms, render passes and shader interfaces.");
        }
        if (extensions) {
            workspace.warn("Retained OptiFine/MCPatcher/CIT Resewn assets; verify mod support and any item/texture references.");
        }
    }

    private static boolean isGeometry(String file) {
        String relative = assetPath(file);
        return relative.startsWith("models/") && relative.endsWith(".json");
    }

    private static boolean isItemDefinition(String file) {
        String relative = assetPath(file);
        return relative.startsWith("items/") && relative.endsWith(".json");
    }

    private static String assetPath(String file) {
        int slash = file.startsWith("assets/") ? file.indexOf('/', 7) : -1;
        return slash > 7 ? file.substring(slash + 1) : "";
    }

    private static boolean knownTrimPalette(String path) {
        if (!path.startsWith("trim/")) {
            return false;
        }
        String name = path.substring(5);
        return TRIM_MATERIALS.contains(name) || DARK_PALETTES.contains(name);
    }

    private static boolean resourceId(String id) {
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : id.substring(0, colon);
        String path = id.substring(colon + 1);
        if (!namespace.matches("[a-z0-9_.-]+") || ".".equals(namespace) || "..".equals(namespace)
                || !path.matches("[a-z0-9/_.-]+")) {
            return false;
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return false;
            }
        }
        return true;
    }

    private static String vanillaPath(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id.indexOf(':') < 0 ? id : "";
    }

    private static boolean replaceId(Map<String, Object> owner, String field, Map<String, String> replacements) {
        String id = JsonAccess.string(owner, field, "");
        String replacement = replacements.get(vanillaPath(id));
        if (replacement == null) {
            return false;
        }
        owner.put(field, id.startsWith("minecraft:") ? "minecraft:" + replacement : replacement);
        return true;
    }

    private static Map<String, Object> readObject(UpgradeWorkspace workspace, String file) throws IOException {
        return workspace.readObject(file, "Modern format migration");
    }

    private static void writeObject(UpgradeWorkspace workspace, String file, Map<String, Object> root) throws IOException {
        workspace.writeText(file, Json.write(root) + "\n");
    }

    /** 保留来源供不受管理的 shader/CIT 等引用使用；PNG 和侧车作为一个冲突单元。 */
    private static final class AliasFiles {
        private final UpgradeWorkspace workspace;
        private final Set<String> paths;

        AliasFiles(UpgradeWorkspace workspace) throws IOException {
            this.workspace = workspace;
            this.paths = workspace.foldedFiles();
        }

        boolean texture(String from, String to) throws IOException {
            String source = VANILLA + "textures/" + from + ".png";
            String target = VANILLA + "textures/" + to + ".png";
            String sourceMeta = source + ".mcmeta";
            String targetMeta = target + ".mcmeta";
            boolean png = workspace.hasFile(source);
            boolean metadata = workspace.hasFile(sourceMeta);
            if (!png && !metadata) {
                return true;
            }
            if (workspace.isOccupied(paths, target) || workspace.isOccupied(paths, targetMeta)) {
                warnConflict(source, target);
                return false;
            }
            if (png) {
                copy(source, target);
            }
            if (metadata) {
                copy(sourceMeta, targetMeta);
            }
            return true;
        }

        boolean file(String from, String to) throws IOException {
            if (!workspace.hasFile(from)) {
                return true;
            }
            if (workspace.isOccupied(paths, to)) {
                warnConflict(from, to);
                return false;
            }
            copy(from, to);
            return true;
        }

        private void copy(String from, String to) throws IOException {
            workspace.copyFile(from, to);
            paths.add(UpgradeWorkspace.fold(to));
        }

        private void warnConflict(String from, String to) {
            workspace.warn("Retained legacy resource; migration destination already exists or is blocked: " + from
                    + " -> " + to + ". The target may not use the legacy customization.");
        }
    }
}
