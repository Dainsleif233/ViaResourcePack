# Format 43 → 44 源码级变更分析（24w44a → 24w45a）

本文档基于反混淆源码补丁 [refer/diff/43-44.patch](../../../refer/diff/43-44.patch)（**276 个客户端类文件**：117 新增 + 143 改 + 16 删除，共 **23040 行** diff、**515** 个 hunk、**+14625 / −3444**），结合 `24w44a` / `24w45a` 两个官方客户端 JAR 的 `version.json`、JAR 内 **全量条目 sha1 比对**（24633 → 25353 条）、逐文件内容差分与常量池字符串扫描，梳理资源包格式从 **Format 43**（`24w44a`）跃迁至 **Format 44**（`24w45a` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 43, data 58}`（`world_version` 4174）与 `{resource 44, data 59}`（`world_version` 4177）。**Format 44 的首发快照就是 24w45a**。*

**核心结论**

1. **这是物品模型的「入口/几何」二分边界**：`items/<id>.json`（1385 个）成为物品模型入口，`models/item/<id>.json` 降级为被引用的几何。旧包里 1868 个 `models/item/*.json` 中 **816 个被删除**、24 个新增、1052 个保留。旧入口 `models/item/<id>.json` 在 24w45a **不再有隐式消费者**——它只有被某个 `items/*.json` 的 `model` 字段显式引用时才生效。
2. **`builtin/generated` 与 `builtin/entity` 的身份分裂**：`builtin/generated` 保留并改由 `ItemModelGenerator implements UnbakedModel` 承载；`builtin/entity` 随 `SpecialModels` 整类删除而**彻底消失**（JAR 内 `builtin/entity` 在 24w45a 全库 0 命中，24w44a 有 11 个 `models/item/*.json` 依赖它）；`builtin/missing` 从 `SpecialModels.builtinModelId` 迁到 `MissingBlockModel.LOCATION` 常量。
3. **`equipment/` 是纯路径平移**：26 个 `models/equipment/*.json` → `equipment/*.json`，**26/26 逐字节相同**（`A.read(n) == B.read(target)` 全等）。消费者从 `EquipmentModelSet`（`SimpleJsonResourceReloadListener` + `"models/equipment"`）换成 `EquipmentAssetManager`（`"equipment"`）。纹理路径 `textures/entity/equipment/<layer_type>/<texture>.png` 在 44 **未变**（`EquipmentClientInfo.Layer.getTextureLocation` 本边界只是把字符串拼进 `withPath`）。
4. **物品渲染栈整体换血**：`ItemModel`/`BakedModelWithOverrides`/`ItemOverride`/`BakedOverrides`/`ItemPropertyFunction`/`ItemProperties`/`ItemModelShaper`/`ItemColor(s)`/`BlockEntityWithoutLevelRenderer` 共 16 个类删除，替换为 `ItemStackRenderState` + `ItemModel`（`renderer/item/`）+ `properties/{boolean,numeric,select}` 三包 + `special/*` 12 个渲染器。**JSON 侧的唯一后果就是结论 1 的入口迁移**，其余是 Java 侧。
5. **本边界没有任何着色器资产变化**：`assets/minecraft/shaders/**`、`atlases/**`、`sounds/**`、`texts/**` 在 24w44a→24w45a 的**新增/删除/变更命中数全部为 0**。补丁里 `com.mojang` 侧只改了 9 个类（`blaze3d/platform/{GlConst,GlStateManager,GlStateManager$SourceFactor,GlStateManager$DestFactor,GLX,TextureUtil}` 与 `blaze3d/systems/{RenderSystem,RenderSystem$1,RenderSystem$a}`），是 GL 状态后端的类拆分，**不涉及 shader JSON 字段、GLSL 契约或 program 路径** ⇒ 对资源包**零影响**。
6. **两处改名**（旧名在 44 后 0 引用、旧包覆写会静默失效）：`models/item/broken_elytra.json` + `textures/item/broken_elytra.png` → `elytra_broken`（**PNG 逐字节相同**，197 B / sha1 相同；模型 JSON 只改 `layer0` 指向）；`*_<mat>_darker_trim.json` → `*_<mat>_trim.json` **16 个**（diamond/iron/netherite 各 4 + golden 4，**内容逐字节全等**，已实测 16/16）。
7. **`assets/minecraft` 差分规模**：**+1438 / −843 / ~116**。新增主体是 `items/` 1385 与 `equipment/` 26；删除主体是 `models/item/` 816 与 `models/equipment/` 26；变更 116 个全是 `models/item`（97）+ `models/block`（15）+ `blockstates`（2）+ `lang`（2）。
8. **迁移实现：入口重建已落地、死文件与 `builtin/entity` 是缺口**。节点 `44` 收录在 [PackFormatHistory.java](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L21)，[IntermediatePackUpgrades.java](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L121-L126) 的 `case 44` 调用 `moveEquipmentDefinitions`（equipment 平移）+ [ItemEntrypointUpgrade](../../../src/main/java/top/syshub/viarp/convert/intermediate/ItemEntrypointUpgrade.java)（`items/` 入口重建 + `CustomModelData`/`bow`/`fishing_rod` 谓词转写）。**未覆盖**：221 条 `-` 条目中 116 条「新原版入口不再引用 `minecraft:item/<id>`」的物品（作者模型失去消费者，只警告）、21 条无表项的删除模型（含 `broken_elytra` 与 16 个 `_darker_trim`）、`parent: builtin/entity` 的作者模型（在 45 解析不到父模型，退化为缺失模型）。**43→44 目前零单元测试覆盖**。
9. **本边界的判定不能只看资产增删**：816 个被删的 `models/item/*.json` 里，**679 个在随包表里有一条「纯 `minecraft:model`」记录且路径是 `block/*`**（方块物品），说明它们是「薄包装」被新入口直连 `block/*` 取代；只有 `item/<id>` 自引用的 485 条才是「原样保留」。把这两类混为一谈会得出「删了 816 个物品模型 = 大面积破坏」的错误结论。

---

## 1. 版本与格式跃迁事实（276 个文件全览）

按职责把 [refer/diff/43-44.patch](../../../refer/diff/43-44.patch) 的 **276** 个文件划分为互斥的 **12 组**（`171 + 30 + 28 + 22 + 12 + 5 + 3 + 1 + 1 + 1 + 1 + 1 = 276`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 渲染器 | 171 | `renderer/**`：其中 `renderer/item/**` 56（`ItemModel`/`ItemStackRenderState`/`ItemModelResolver`/`ClientItem`/`CompositeModel`/`ConditionalItemModel`/`RangeSelectItemModel`/`SelectItemModel`/`SpecialModelWrapper`/`BlockModelWrapper`/`MissingItemModel` + `properties/{conditional,numeric,select}`），`renderer/special/**` 12 个 `*SpecialRenderer`，其余为实体/方块渲染器与 `ItemRenderer`/`GuiGraphics` 调用点 | **有**（`items/**` 契约，见 §2.1） |
| 界面 | 30 | `gui/**`：`AbstractScrollWidget`→`AbstractScrollArea`、`AbstractSelectionList`/`ObjectSelectionList`/`ContainerObjectSelectionList` 重构、`Screen`/`CreativeModeInventoryScreen`/`LoomScreen` 等改用 `ItemStackRenderState` 绘制物品 | 无（纯 Java API） |
| 数据生成 | 28 | `client/data/**`：`ModelProvider` 新增 `items`/`blockstates` 的 `PathProvider`，新增 `client/data/models/blockstates/**` 9 个生成器与 `models/model/**` 工具类 | 无（datagen 只影响原版自己的产出） |
| 模型加载 | 22 | `resources/model/**`：新增 `ItemStackModelLoader`/`EquipmentAssetManager`/`ModelDebugName`/`ResolvableModel`/`SpriteGetter`；删 `SpecialModels`/`ItemModel`/`EquipmentModelSet`/`BuiltInModel`；`ModelBakery`/`ModelDiscovery`/`UnbakedModel`/`BlockStateModelLoader` 重写 | **有**（结论 1/2/3） |
| 颜色 | 12 | `color/**`：删 `ItemColor`/`ItemColors`，新增 `ItemTintSource`/`ItemTintSources`/`Constant`/`Dye`/`Firework`/`GrassColorSource`/`MapColor`/`Potion`/`CustomModelDataSource` | **有**（`tints` 数组取代 `ItemColors` 硬编码，见 §2.1） |
| 实体模型 | 5 | `model/{HumanoidModel,PlayerModel,SkeletonModel,DrownedModel}.java` + `model/geom/EntityModelSet` | 无（`textures/entity/**` 路径未变） |
| 多人游戏 | 3 | `multiplayer/{ClientChunkCache,ClientPacketListener,chat/report/ReportEnvironment}` | 无（`ReportEnvironment` 版本串是本边界的版本锚点） |
| 粒子 | 1 | `particle/BreakingItemParticle` 改用 `ItemStackRenderState` 取模型 | 无 |
| 玩家 | 1 | `player/LocalPlayer` | 无 |
| 数据入口 | 1 | `data/Main` | 无 |
| 客户端入口 | 1 | `main/Main` | 无 |
| 杂项 | 1 + 1 | `Minecraft` / `ClientBootstrap` | 无 |

> 注意：**本补丁只覆盖 `net/minecraft/client/**` 一侧**。共享侧（`net/minecraft/client/renderer/item/**` 之外的 `DataComponents`、`EquipmentAssets`、`ItemModel` 的 codec 注册表等）不在补丁里，涉及时必须用 JAR 字节码交叉验证 —— §2.1 的 `items/` 加载链与 §2.2 的 `EquipmentClientInfo.CODEC` 都是这样核出来的。

### 1.1 两个快照的资产与版本比对

| 项目 | 24w44a（format 43） | 24w45a（format 44） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `aee14fb6019ac3460574eaecdad3b66a96dfd6e6` | `4db71417912fdd7be8aed0792bc09dc70e505ff5` |
| 客户端 JAR 大小 | 27894481 B | 28300237 B |
| `version.json` 的 `pack_version` | `resource 43` / `data 58`（`world_version` 4174） | `resource 44` / `data 59`（`world_version` 4177） |
| JAR 内条目总数 | 24633 | 25353（+4114 / −3394 / ~7450，含 `.class`） |
| `assets/minecraft` 条目总数 | 8784 | 9379 |
| `assets/minecraft` 新增 / 删除 / 变更 | — | **+1438 / −843 / ~116** |
| `items/` | **0** | **1385** |
| `models/item/` | 1868 | **1076**（−816 / +24） |
| `models/equipment/` → `equipment/` | 26 | 0 → **26** |
| `models/block/` | 2211 | 2213（+2） |
| `blockstates/` | 1097 | 1097（2 个变更，0 增删） |
| `shaders/core/` | 121 | 121（**内容零差异**） |
| `atlases/` | 14 | 14（**内容零差异**） |
| `textures/trims/` | 56 | 56（**零差异**） |

> 关键：本边界 `assets/` 的差分**全部集中在物品模型的组织方式**上，着色器、图集、声音、字幕、纹饰贴图一概未动。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 1385 | `items/*.json` | 物品模型入口，见 §2.1 |
| 新增 26 | `equipment/*.json` | 26/26 与旧 `models/equipment/*.json` **逐字节相同**，见 §2.2 |
| 新增 24 | `models/item/*.json`（8 + 16）：`clock_00`、`compass_16`、`recovery_compass_16`、`elytra_broken`、`wolf_armor_dyed`、`template_chest`、`template_bundle_open_{front,back}` 共 8 个，加 **16 个 trim 模型**（diamond/iron/netherite 各 4 件 `<mat>_<piece>_<mat>_trim`，golden 的 4 件内层用 `gold`） | 21/24 被 `items/*.json` 引用，3 个（`template_chest` 与两个 bundle 模板）只被别的 `models/item` 沿 `parent` 引用，见 §2.4 |
| 新增 2 | `models/block/{end_gateway,trapped_chest}.json` | 原版新增独立方块模型（此前复用 `end_portal`/`chest`），A 类，红线 12 不补齐 |
| 新增 1 | `textures/item/elytra_broken.png` | 与删除的 `broken_elytra.png` **sha1 相同（197 B）** |
| 删除 816 | `models/item/*.json` | 679 条对应「纯 `minecraft:model`」的原版入口（多为 `block/*`），116 条为 `-`，21 条无表项，见 §2.4 |
| 删除 26 | `models/equipment/*.json` | 同一批文件迁到 `equipment/` |
| 删除 1 | `textures/item/broken_elytra.png` | 改名 |
| 变更 97 | `models/item/*.json` | 实测六类（互斥，合计 97）：**① 删 `overrides` 34 个**（bow/crossbow/elytra/fishing_rod/goat_horn/brush/light/全部盔甲件/shield/trident_in_hand/turtle_helmet）；**② 父模型 `builtin/entity` 移除 11 个**（屏蔽 `overrides` 后剩 9 个：chest/conduit/decorated_pot/shield_blocking/template_banner/template_bed/template_shulker_box/template_skull/trident_throwing，shield 与 trident_in_hand 归入①）；**③ 父模型改指模板 37 个**（`item/bundle`→`template_bundle_open_{front,back}` 各 17、`item/chest`→`template_chest` 2、`item/fishing_rod`→`handheld_rod` 1）；**④ 只补 `minecraft:` 前缀 14 个**（potion/filled_map/tipped_arrow/lingering_potion/firework_star/bow_pulling_* 等，语义全等）；**⑤ 补 `particle` 槽 2 个**（`air` 补 `minecraft:missingno`、`spyglass_in_hand` 补 `#spyglass`）；**⑥ 删图层 1 个**（`wolf_armor` 去掉 `layer1`） |
| 变更 15 | `models/block/*.json` | `air` 补 missingno particle、`custom_fence_*` 5 个、`template_chiseled_bookshelf_slot_*` 6 个、`flower_pot_cross_emissive`、`resin_clump`、`sculk_vein` —— 均为原版几何微调 |
| 变更 2 | `blockstates/{end_gateway,trapped_chest}.json` | 重定向到新方块模型（`block/end_portal`→`block/end_gateway`、`block/chest`→`block/trapped_chest`） |
| 变更 2 | `lang/{en_us,deprecated}.json` | 死键/改名，客户端自己消化，见 §2.5 |

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类 + A 类：`items/<id>.json` 成为唯一入口

**加载链（补丁证据）**：新增 [`ItemStackModelLoader`（补丁 :21754）](../../../refer/diff/43-44.patch#L21754)，`private static final FileToIdConverter ITEM_MODEL_LISTER = FileToIdConverter.json("items")`，遍历 `listMatchingResources` 逐个 `ClientItem.CODEC.parse`，失败日志 `"Couldn't parse item model '{}' from pack '{}': {}"`；[`ClientItem`（补丁 :17783）](../../../refer/diff/43-44.patch#L17783) 是 `record ClientItem(Unbaked model)`，字段名 `"model"`；[`ItemModels`（补丁 :18188）](../../../refer/diff/43-44.patch#L18188) 用 `ID_MAPPER.codec(...).dispatch(Unbaked::type, ...)` 注册 7 种类型：`model` / `range_dispatch` / `special` / `composite` / `bundle/selected_item` / `select` / `condition`。`ModelManager.getItemModel` 变成 `bakedItemStackModels.getOrDefault(id, missingItemModel)`。

**`models/item` 侧的身份变化**：`ModelDiscovery.registerStandardModels` 被删（[`补丁 :22191`](../../../refer/diff/43-44.patch#L22191) 删掉了 `resourceLocation.getPath().startsWith("item/")` → `new ItemModel(...)` 的隐式注册），只余 `registerSpecialModels()` 注册 `ItemModelGenerator.GENERATED_ITEM_MODEL_ID`。⇒ **旧入口不再有隐式消费者**，只有被 `items/*.json` 显式引用才生效。

**`tints` 取代 `ItemColors`**：`ItemColor`/`ItemColors` 删除，改为 `items/*.json` 里 `minecraft:model` 的 `tints` 数组（`ItemTintSource` 体系）。1385 个入口的类型分布（实测计数）：`minecraft:model` 1266（其中**纯 model 1164**、带 `tints` 102）、`minecraft:special` 59、`minecraft:select` 47、`minecraft:condition` 10、`minecraft:range_dispatch` 3。

**判定**：

| 子类 | 规模 | 旧包覆写的后果 | 处置 |
| :--- | :--- | :--- | :--- |
| 纯 `minecraft:model`，原版路径 `item/<id>` | 485 | 作者 `models/item/<id>.json` 仍被新入口引用 ⇒ **无需迁移** | — |
| 纯 `minecraft:model`，原版路径 `block/*` | 679 | 新入口直连 `block/*`，作者 `models/item/<id>.json` 失去消费者 ⇒ **C 类静默失效** | 可做：以 `items/<id>.json` 重指作者的 `minecraft:item/<id>`。项目已做 |
| `tints`（102）+ `special/select/condition/range_dispatch`（119） | 221 | 无法从旧 `models/item` 推出 tint/特殊渲染器 ⇒ **不可做**（猜测即伪造） | 只诊断 |
| `items/<id>.json` 里的 `overrides` 谓词 | — | 旧 `BlockModel.Deserializer.getOverrides` 整段删除（[`补丁 :12660`](../../../refer/diff/43-44.patch#L12660)），`overrides` 成为**被忽略的未知字段** ⇒ 自定义模型变体静默失效 | `custom_model_data` → `range_dispatch` 可做；`bow`/`fishing_rod` 可做；其余只诊断 |

### 2.2 C 类（可做）：`models/equipment` → `equipment`

| 层 | 24w44a | 24w45a |
| :--- | :--- | :--- |
| 文件位置 | `assets/*/models/equipment/*.json`（26） | `assets/*/equipment/*.json`（26，**逐字节相同**） |
| 消费者 | `EquipmentModelSet extends SimpleJsonResourceReloadListener`，`super(EquipmentModel.CODEC, "models/equipment")` | `EquipmentAssetManager extends SimpleJsonResourceReloadListener<EquipmentClientInfo>`，`ASSET_LISTER = FileToIdConverter.json("equipment")`，键 `ResourceKey.create(EquipmentAssets.ROOT_ID, entry.getKey())` |
| 调用方 | `CapeLayer`/`HumanoidArmorLayer` 取 `getEquipmentModels()` | 改取 `getEquipmentAssets()` |
| 纹理路径 | `textures/entity/equipment/<layer_type>/<texture>.png` | **同左**（`getTextureLocation` 本边界只是把拼接写进 `withPath`） |

**判定：需要迁移（纯路径平移，A 类可自动做）。** 内容 schema 一字未变：`ExtraCodecs.nonEmptyMap(unboundedMap(LayerType.CODEC, nonEmptyList(Layer.CODEC.listOf()))).fieldOf("layers")`，`Layer` 字段 `texture`（必填）/`dyeable`/`use_player_texture`，`LayerType` 枚举 `humanoid`/`humanoid_leggings`/`wings`/`wolf_body`/`horse_body`/`llama_body`。

### 2.3 B 类：`builtin/*` 三个身份的分裂

| 标识 | 24w44a | 24w45a | 旧包覆写的后果 |
| :--- | :--- | :--- | :--- |
| `builtin/generated` | `SpecialModels.BUILTIN_GENERATED` + `GENERATED_MARKER` | `ItemModelGenerator.GENERATED_ITEM_MODEL_ID`，由 `registerSpecialModels()` 注册，`implements UnbakedModel`（`TEXTURE_SLOTS = addReference("particle","layer0")`） | **仍可作父模型**（`models/item/generated.json` 依旧 `"parent": "builtin/generated"`） |
| `builtin/entity` | `SpecialModels.BUILTIN_BLOCK_ENTITY`，24w44a 有 **11** 个 `models/item/*.json` 依赖 | **整类删除**（`SpecialModels.java` 删 25 行），24w45a 全库 **0 命中** | **父模型解析不到 ⇒ 物品退化为缺失模型**（**不抛异常**：45a 删掉了 44a 的 `BlockModel parent has to be a block model` 类型检查，解析失败只 warn 后回退 `missingModel`）。等价物是 `items/<id>.json` 的 `{"type":"minecraft:special","base":...}`，无法机械推断 |
| `builtin/missing` | `SpecialModels.builtinModelId("missing")` | `MissingBlockModel.LOCATION = withDefaultNamespace("builtin/missing")`，纹理槽 `missingno`，`BlockElementFace` 的 `tintIndex` 由 0 改 −1 | 内部标识，作者无需引用 |

**判定：`builtin/entity` 需要诊断/迁移提示，但不能自动改写。** 24w45a 唯有 `models/item/generated.json` 还引用 `builtin/*`，其余 11 个原版用例全部改写为「`models/item/template_*` + `items/<id>.json` 的 `minecraft:special`」两段式，例如 `chest`：

- 24w44a：`models/item/chest.json` = `{"parent":"builtin/entity","textures":{"particle":"block/oak_planks"},"display":{...}}`
- 24w45a：`models/item/chest.json` = `{"parent":"minecraft:item/template_chest","textures":{"particle":"minecraft:block/oak_planks"}}`，`items/chest.json` = `condition`(`minecraft:xmas`，对 normal/christmas 两种 `special` 贴图二分) + `{"type":"minecraft:special","base":"minecraft:item/chest","model":{"type":"minecraft:chest","texture":"minecraft:normal"}}`

### 2.4 B 类：逐字节相同的纯改名与死文件

| 旧路径 | 新路径 | 证据 | 判定 |
| :--- | :--- | :--- | :--- |
| `models/item/broken_elytra.json` + `textures/item/broken_elytra.png` | `models/item/elytra_broken.json` + `textures/item/elytra_broken.png` | **PNG sha1 相同（197 B）**；模型 JSON 仅 `layer0` 由 `item/broken_elytra` 改为 `minecraft:item/elytra_broken`（等价）；24w45a 全库 `broken_elytra` **0 命中** | 可做（改名 + 改指向） |
| `models/item/<mat>_<piece>_<mat>_darker_trim.json`（16） | `models/item/<mat>_<piece>_<mat>_trim.json` | 16/16 内容归一化后全等（`layer1` 都是 `minecraft:trims/items/<piece>_trim_<mat>_darker`）；旧名全库 0 命中 | 可做（改名） |
| `models/item/{bee_nest,beehive}_{empty,honey}.json`（4） | 无（新入口直连 `block/{bee_nest,beehive}_{empty,honey}`） | 24w44a 里 `models/item/beehive_empty.json` 与 `models/block/beehive_empty.json` **内容全等**；`items/beehive.json` 用 `select`(`block_state_property: honey_level`) 指向 `block/*` | 可做但有歧义（见 §5） |
| `models/item/{clock_?,compass_??,...}` 若干被新品**替换** | 新 `clock_00`/`compass_16`/`recovery_compass_16` | 24w45a 新增而非改名 | 不迁移（A 类） |

### 2.5 零影响

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `ItemModel`/`ItemStackRenderState`/`ItemModelResolver` 体系 | `renderer/item/**` 56 文件 + `ItemRenderer`/`GuiGraphics` 调用点 | 纯 Java 侧；JSON 侧只暴露 `items/` 契约（§2.1） |
| `ItemColor`/`ItemColors` → `ItemTintSource` 体系 | `color/item/**` 11 个新类 | `tints` 是 `items/` 内部字段，旧包不存在该字段 |
| 删除 `BlockEntityWithoutLevelRenderer`/`ItemModelShaper`/`ItemProperties` 等 | 16 个删除文件 | 无 JSON 契约 |
| `AbstractScrollWidget`→`AbstractScrollArea`、清单/选择列表重构 | `gui/**` 30 文件 | 纯 Java 控件 API |
| `client/data/models/**` 生成器重组（`ModelProvider` 新增 `items`/`blockstates` PathProvider） | `client/data/**` 28 文件 | datagen 只影响原版自己产出的 JSON，资源包读取端不变 |
| `blaze3d` GL 状态后端类拆分 | `com.mojang.blaze3d.{platform,systems}` 9 个类 | **无** shader JSON/GLSL 契约字段变化；本边界 `shaders/**` 资产 0 变更 |
| `models/block/` 15 个微调 + 2 个新增 | `air` 补 `missingno` particle、`template_chiseled_bookshelf_slot_*` 等 | 原版几何；作者覆写自己那份时不受影响 |
| `blockstates/{end_gateway,trapped_chest}` 重定向 | 见 §1.2 | 原版内部改指向；作者自己的 blockstate 不动 |
| `lang/{en_us,deprecated}` | 死键/改名 | 客户端忽略旧死键；`deprecated.json` 由 classpath 加载 |
| 实体模型/渲染器（`HumanoidModel` 等 5 + 其余 renderer） | — | `textures/entity/**` 路径未变；`textures/entity/equipment/` 39 个文件两版**零差异** |
| `particle/BreakingItemParticle`、`multiplayer/*`、`player/LocalPlayer`、`Minecraft`、`main/Main` | — | 不读写资源文件 |

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [items-entrypoint.md](items-entrypoint.md) | 1385 个 `items/*.json` 的逐类拆解（1266 `model` / 59 `special` / 47 `select` / 10 `condition` / 3 `range_dispatch`）、816 个被删 `models/item` 的三分类（679 纯/116 `-`/21 无表项）、`ItemStackModelLoader` 与 `ClientItem.CODEC` 的加载链、`overrides` 字段失效的字节码证据、随包表 `item-entrypoints-44.txt` 与 JAR 的 1385/1385 对账 |
| [equipment-assets.md](equipment-assets.md) | `models/equipment` → `equipment` 的 26/26 逐字节证据、`EquipmentClientInfo.CODEC` 逐字段、`LayerType` 六个枚举与纹理路径不变、`EquipmentModelSet` → `EquipmentAssetManager` 的消费者替换、项目 `moveEquipmentDefinitions` 的校验口径与保守分支 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `models/item/<id>.json` 不再是物品入口（679 条 `block/*` 直连） | 是（C 类 ⇒ 生成 `items/<id>.json` 重指作者模型） | `ItemEntrypointUpgrade.apply` | **已实现** |
| `overrides` 的 `custom_model_data` 谓词 | 是（A 类 ⇒ 转 `range_dispatch`） | `ItemEntrypointUpgrade.customModelDataDispatch` | **已实现** |
| `overrides` 的 `bow`(`pulling`/`pull`) 与 `fishing_rod`(`cast`) 谓词 | 是（A 类 ⇒ 转 `condition`+`range_dispatch`） | `ClassicItemPredicates` | **已实现** |
| 221 条 `-` 条目中 116 条「新入口不再引用 `minecraft:item/<id>`」 | 是（C 类） | 只 `warnFormat`，不生成 | **缺口**（无法从旧模型推出 tint/special） |
| 21 条无表项的删除模型（`broken_elytra`、16 `_darker_trim`、4 bee 模型） | 前者与 16 trim 是（纯改名）；bee 4 个有歧义 | 无规则 | **缺口** |
| `models/equipment/*.json` → `equipment/*.json` | 是（C 类 ⇒ 平移） | `IntermediatePackUpgrades.moveEquipmentDefinitions` + `compatibleEquipmentLayers` | **已实现** |
| 作者模型 `parent: builtin/entity` | 否（无法自动推断 special 渲染器），但**会退化为缺失模型** | 无规则，也无警告 | **缺口（建议至少诊断）** |
| `builtin/generated` 父模型 | 否（仍注册） | — | 正确不处理 |
| `tints` 取代 `ItemColors` | 否（旧包无此字段） | — | 正确不处理 |
| `blaze3d` 9 类 / `shaders/**` 0 变更 | 否 | — | 正确不处理 |
| `blockstates`/`models/block`/`lang` 微调 | 否 | — | 正确不处理 |
| 其余约 150 个渲染/界面/数据生成类 | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades.java](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L121-L126) 的 `case 44`，依次调用 `moveEquipmentDefinitions` → `ItemEntrypointUpgrade.apply` → `warnAssets`（OptiFine/CIT 提示）。**43→44 无单元测试**（`src/test/java/top/syshub/viarp/convert/` 下现有 18/20/21/22/24/25/29/30/33/34/35/37 等节点，无 44）。

### 4.1 入口重建（已实现，含一条明确的设计选择）

`ItemEntrypointUpgrade` 遍历工作副本里所有 `assets/*/models/item/*.json`，产物写到同命名空间的 `assets/*/items/<id>.json`：`{"model":{"type":"minecraft:model","model":"minecraft:item/<id>"}}`。

**它故意不用随包表里的 `vanillaModel` 路径作为 `model` 值**，而是固定写回 `minecraft:item/<id>`。这不是笔误：作者那份 `models/item/<id>.json` 仍在包里（转换不删作者文件），所以 `minecraft:item/<id>` 解析到的正是**作者自己的模型**；若改写成表里的 `block/acacia_planks`，作者的 `display`/几何覆写就全丢了。`vanillaModel` 只用于两条判定：是否存在可自动迁移的原版入口（`null` ⇒ 变体/辅助模型，跳过）、以及是否 `-`（无法自动推断）。

三条边界：

1. **作者已有 `items/<id>.json` ⇒ 直接跳过**，不解析、不覆盖（`workspace.foldedFiles()` 查重）。
2. **非 `minecraft` 命名空间一律跳过**：`assets/<ns>/models/item/*.json` 不生成入口，有 `overrides` 时只警告。这是刻意的——旧格式里自定义命名空间的 `models/item` 只是被其它模型按路径当父模型/子模型引用，没有「哪个物品」的对应关系，凭空造一个 `items/` 条目就是伪造。
3. **`-` 条目只警告不生成**，`bow`/`fishing_rod` 例外（在 `-` 判定之前先走 `ClassicItemPredicates`）。

### 4.2 equipment 平移（已实现）

`moveEquipmentDefinitions` 只扫 `models/equipment/*.json`，且**要求根对象只有 `layers` 一个键**、每个 `layers` 键在六个 `LayerType` 之内、每层是非空数组、每项有合法 `texture`、附加字段只允许 `use_player_texture`（布尔）与 `dyeable`（空对象，或仅 `color_when_undyed` 且为 RGB 整数/三元数组）。任一条件不满足就**留在原位并警告**「cannot confirm equipment layers match target codec」。`layers` 不是对象时静默跳过（该目录也可能是普通几何模型目录）。

### 4.3 缺口（未实现）

1. **116 条 `-` 死模型**：`acacia_leaves`、`allay_spawn_egg`、`bee_nest`、`beehive`、`black_banner`、`birch_leaves` … 作者的 `models/item/<id>.json` 在 44 后无消费者，只留一条警告。
2. **21 条无表项**：16 个 `_darker_trim` 是**内容逐字节全等的纯改名**，`broken_elytra` 需连带改 `layer0` 指向（PNG 逐字节相同），二者本可安全迁移却未做；4 个 bee 模型存在歧义（见 §5）。
3. **`parent: builtin/entity`**：24w45a 已无此模型，作者模型的父链解析失败，物品退化为缺失模型（日志只有一条 `Requested a model that was not discovered previously: minecraft:builtin/entity`，不崩游戏），旧版的方块实体渲染器随之丢失。建议加一条「检测到即警告」的诊断（不要自动改写）。
4. **`crossbow`**：`-` 条目里「旧版确实用 `overrides` 表达状态」的常用物品，`ClassicItemPredicates.supports` 只含 `bow`/`fishing_rod`，不含它。作者的 `pulling`/`charged`/`firework` 覆写会**命中 `-` 分支的通用警告**（不是静默），但项目**不生成** `items/crossbow.json`，包内因此回退到原版入口——作者的拉弦/上弦贴图不会生效。

---

## 5. 观察项

1. **「删除 816 个 `models/item`」不等于破坏 816 个物品。** 679 个是方块物品的薄包装，原版 44 把入口直接指向 `block/*`；只有 116 个属于「作者覆写会失去消费者」的真缺口。统计删除数会把这两类混在一起，必须先按随包表的路径形态分桶。
2. **`overrides` 从「解析」退化为「被忽略」是本节最隐蔽的一条。** `BlockModel.Deserializer` 是手写 Gson 反序列化器，未知键不报错（[`补丁 :12660`](../../../refer/diff/43-44.patch#L12660) 只删了 `getOverrides`），所以旧 `overrides` **不会让包加载失败、也不会在日志里出现**，只是静默不生效——正因如此不能靠「新版会报错」兜底。
3. **105 条 `-` 条目其实不需要迁移，但仍会被警告。** 这些物品的新原版入口仍引用 `minecraft:item/<id>`（`black_bed`、`bow`、`potion` 等），作者的模型继续生效；项目的 `-` 分支对它们一律发「define manually if needed」，属于**过度告警**（`potion` 这类只有 tint 的物品尤其不该提示）。
4. **4 个 bee 模型改名有歧义，建议不做。** 24w44a 里 `models/item/beehive_empty.json` 与 `models/block/beehive_empty.json` 内容全等，但作者只覆写 `item/` 那份、还是只覆写 `block/` 那份，结果不同；`items/beehive.json` 用的是 `select`(`honey_level`)，把 `item/beehive_empty` 改名为 `block/beehive_empty` 会**覆盖作者对整块方块皮肤的自定义**（`blockstates/beehive.json` 也指向同一文件）。风险大于收益，宜只诊断。
5. **`bow` 无 `overrides` 时会被写成纯 `model` 入口。** `ClassicItemPredicates.convert` 在 `overrides` 为空时返回 `model(minecraft:item/bow)`，于是包内 `items/bow.json` 覆盖原版的 `condition`+`range_dispatch`，**拉弓三态消失**。这在一份「作者删掉了 pulling 覆写」的包上恰好是作者的意图，但对「作者只换了 `layer0` 贴图、`overrides` 恰好写在别处」的包就是回归。判定依赖旧 `models/item/bow.json` 是否自带 `overrides`，属于**需要保持现状但值得记录**的行为。
6. **`blockstates/{end_gateway,trapped_chest}` 的重定向会惩罚「整份复制原版 blockstate」的包。** 若包内固化了 24w44a 的 `blockstates/trapped_chest.json`（指向 `block/chest`）而只覆写了 `models/block/chest.json`，44 之后陷阱箱会继续用普通箱的皮肤；反之若作者覆写的是 `models/block/trapped_chest.json`，44 之前它根本不会被读。这是「原版内部改指向」而非路径变更，不宜自动改写，但可作为诊断候选。
7. **随包表 `item-entrypoints-44.txt` 是本边界最值得复用的资产。** 1390 行（5 行注释 + 1385 条数据）与 24w45a JAR 的 `items/` 键集**完全相同（集合相等，无缺无多）**，且 1385 条 id 在 24w44a **全部**有 `models/item` 对应物（说明表里没有一条是「新版本新增物品」）。注释里钉住了 ZIP sha1 `4db71417912fdd7be8aed0792bc09dc70e505ff5`，可直接复现。
