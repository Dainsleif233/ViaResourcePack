# Format 43 → 44 源码级变更分析（24w44a → 24w45a）

> 依据 `refer/diff/43-44.patch`（23039 行、276 文件 = 143 改 + 117 新增 + 16 删除、515 hunk、+14625/−3444），路径全部位于 `net/minecraft/client/`。版本锚点见 `ReportEnvironment.java` 补丁 :11625 起的「24w44a」→「24w45a」。
> 快照比对：24w44a 客户端 JAR sha1 `aee14fb6019ac3460574eaecdad3b66a96dfd6e6`（27,894,481 B，`pack_version` {resource 43, data 58}，world 4174）；24w45a sha1 `4db71417912fdd7be8aed0792bc09dc70e505ff5`（28,300,237 B，{resource 44, data 59}，world 4177）。

## 核心结论

1. **format 44 的唯一资源包结构变化是物品模型入口体系**：`models/item/<id>.json` 的隐式入口被 `items/<id>.json` 显式定义取代（1385 个条目），`overrides` 与 `parent: builtin/entity` 整体退出物品渲染。
2. 装备定义目录 `models/equipment/` → `equipment/`：26 个文件内容逐键相同，纯移动。
3. `textures/item/broken_elytra.png` 改名 `elytra_broken.png`（197 B 逐字节相同）。
4. 816 个 `models/item` 被删除、24 个新增、97 个变更；旧包对这些被删文件的覆写不再有消费者。
5. 其余全部为 Java 侧重构：GUI 滚动区抽取、方块实体特殊渲染器、实体 render state、数据生成器、模型装载器。
6. 项目已有 `case 44`（`ItemEntrypointUpgrade` + `moveEquipmentDefinitions` + OptiFine 告警），本边界的主体迁移已实现；剩余缺口见 §4。

## 1 版本跃迁与文件分组

276 个文件按目录互斥分组（合计 276）：

| 分组 | 文件数 | 内容 |
|---|---|---|
| `client/renderer/**` | 171 | 物品模型体系（`item/` 17、`item/properties/` 39、`special/` 13）、实体渲染器与 render state、方块实体渲染器、block model |
| `client/gui/**` | 30 | `AbstractScrollArea` 抽取、列表/编辑框/屏幕迁移 |
| `client/data/**` | 28 | 数据生成器（模型、装备、blockstate）跟随新 schema |
| `client/resources/model/**` | 22 | `ModelBakery`、`ModelDiscovery`、`EquipmentAssetManager`、`ItemStackModelLoader` 等 |
| `client/color/**` | 12 | `ItemColors` 删除、`ItemTintSources` 迁入 items 定义 |
| `client/model/**` | 5 | `HumanoidModel`、`PlayerModel`、`DrownedModel`、`SkeletonModel`、`EntityModelSet` |
| `client/multiplayer/**` | 3 | `ClientChunkCache`、`ClientPacketListener`、`ReportEnvironment` |
| `client/player/LocalPlayer` | 1 | 玩家 tick |
| `client/particle/BreakingItemParticle` | 1 | 破坏粒子改用物品渲染状态 |
| `client/main/Main` | 1 | 启动参数 |
| `client/Minecraft` | 1 | 启动装配 |
| `client/ClientBootstrap` | 1 | 资源装配 |

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐文件 sha1 比对：

- **新增 1438**：1385 个 `items/*.json`、24 个 `models/item`、2 个 `models/block`（`end_gateway`、`trapped_chest`）、26 个 `equipment/*.json`、`textures/item/elytra_broken.png`。
- **删除 843**：816 个 `models/item`、26 个 `models/equipment`、`textures/item/broken_elytra.png`。
- **变更 116**：97 个 `models/item`、15 个 `models/block`、`blockstates/end_gateway.json`、`blockstates/trapped_chest.json`、`lang/en_us.json`、`lang/deprecated.json`。

`models/item` 总数 1868 → 1076；45a 中被 items 定义引用的 1065 个，未引用的 11 个都是模板（`generated`、`handheld`、`template_*` 等）。
## 2 变更分类与红线判定

### 2.1 A 类：items 入口与 equipment 目录（必须迁移）

- `ItemStackModelLoader` 用 `FileToIdConverter.json("items")` 装载 `items/<id>.json`（补丁 :21782），对资源管理器全命名空间枚举；解析失败只 `LOGGER.error("Couldn't parse item model ...")`，条目缺失时物品使用 missing model，不崩溃。
- `EquipmentAssetManager` 用 `FileToIdConverter.json("equipment")`（补丁 :21517）装载装备定义；`EquipmentClientInfo.CODEC` 要求 `layers` 是非空 map。
- `models/equipment/*.json` 与 `equipment/*.json` 内容逐键相同（chainmail、leather、iron、elytra、turtle_scute、trader_llama、red_carpet 实测）⇒ 纯移动，不涉及字段改写。

### 2.2 B 类：overrides 与 builtin 父模型（无法全自动）

- `BlockModel.Deserializer` 删除了 `"overrides"` 的读取（补丁 :12713）；`ItemOverride`、`BakedOverrides`、`ItemProperties`、`ItemPropertyFunction`、`ClampedItemPropertyFunction`、`CompassItemPropertyFunction` 整类删除。手写 Gson 反序列化器对未知键静默忽略，旧模型的 `overrides` 不报错、也不再参与选择。
- tints 从 Java 侧的 `ItemColors` 移到 items 定义里的 `ItemTintSources.CODEC`（`BlockModelWrapper.Unbaked` 的 `tints` 字段，补丁 :17681）。旧资源包本来也无法通过 JSON 设置 tints，因此没有可迁移的 tints 数据。
- 入口切换后，只有 items 定义引用的模型才被消费。旧包覆写 `models/item/<id>.json` 的效果取决于新入口是否仍引用 `item/<id>`：221 个表内「-」条目中 105 个新入口仍自引用（作者模型继续生效），116 个不再自引用（作者模型真死）。
- `builtin/entity` 父模型：`BuiltInModel`、`SpecialModels` 删除，特殊渲染改由 items 定义中的 `minecraft:special` 承载（45a 共 67 处）。旧模型的 `parent: builtin/entity` 解析失败后回退 missing model。

### 2.3 C 类：elytra 贴图改名

- `textures/item/broken_elytra.png` → `elytra_broken.png`，两文件 197 B 逐字节相同；旧 `models/item/elytra.json` 的 `broken` 覆写由新入口的 `condition`（`minecraft:broken`）取代。

### 2.4 无需迁移

- 15 个 `models/block` 变更全部是美术/粒子/shade/UV 细节（`air` 加 missingno particle、`custom_fence_*` 加 particle、`flower_pot_cross_emissive` 加 `shade:false`、`resin_clump` 与 `sculk_vein` 的 north UV 翻转、`template_chiseled_bookshelf_slot_*` 的 texture 改 particle）。
- `blockstates/end_gateway.json` 改指新增的 `block/end_gateway`（原 `block/end_portal`），`blockstates/trapped_chest.json` 改指新增的 `block/trapped_chest`（原 `block/chest`）；旧包覆写这两个 blockstate 仍然合法，路径未变。
- 语言：`en_us.json` 7000 → 7000 键（0 增 0 删，7 个值改动：creaking 字幕与 elytra 字幕）；`deprecated.json` 的 removed 238 → 240。旧包死键无需迁移。
- 其余 Java 文件（GUI、实体渲染、数据生成器、block entity renderer 等）不改变任何资源文件格式。

## 3 子文档索引

| 子文档 | 覆盖内容 |
|---|---|
| [item-model-entrypoints.md](item-model-entrypoints.md) | items 定义的 type 分布、overrides/tints 退出、builtin 父模型、elytra 贴图、1385 个入口的一致性核验 |
| [equipment-and-dead-assets.md](equipment-and-dead-assets.md) | equipment 目录移动与 codec、816 个被删模型、blockstate 与语言变化 |
| [java-render-and-gui-refactors.md](java-render-and-gui-refactors.md) | GUI 滚动区、特殊渲染器、实体 render state、数据生成器与装载器 |

## 4 迁移实现对比

项目在 `core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java:176-186` 的 `case 44` 依次调用 `moveEquipmentDefinitions`、`renameDarkerTrimModels`、`renameVanillaResource(... "broken_elytra", "elytra_broken" ...)`、`stripBuiltinEntityParents`、`ItemEntrypointUpgrade.apply` 与 OptiFine/CIT 告警。

| 变更 | 项目实现 | 状态 |
|---|---|---|
| items 入口重建（1385 个） | `ItemEntrypointUpgrade`：表内非「-」条目写 `items/<id>.json`，指向旧包的 `minecraft:item/<id>` | 已实现 |
| `custom_model_data` 谓词 | 转写为 `range_dispatch`（index 0、float 阈值、后项去重） | 已实现 |
| `bow`/`fishing_rod` 经典谓词 | `ClassicItemPredicates.convert` | 已实现 |
| equipment 目录移动 | `moveEquipmentDefinitions`：逐文件 `moveFiles`；目标已存在则删旧保新并告警 | 已实现 |
| 「-」入口（tint/condition/special/composite） | 逐项告警保留旧模型 | 部分：不重建入口 |
| `builtin/entity` 父模型 | `stripBuiltinEntityParents`：删 `parent`，保留 `display`/`textures` 等其余字段 | 已实现 |
| `broken_elytra` → `elytra_broken` 贴图 | `renameVanillaResource(workspace, 44, "broken_elytra", "elytra_broken", false)`（含 `.mcmeta` 与模型引用改写） | 已实现 |
| 16 个 `*_darker_trim` 物品模型改名 | `renameDarkerTrimModels`：整体改名为 `*_trim` 并改写 `overrides` 引用；目标已存在时删旧保新 | 已实现 |
| 旧 `overrides` 的任意谓词 | 仅 `custom_model_data`、`bow`、`fishing_rod` 可转写 | 部分：其余告警并列出谓词名（如 `[pulling, charged]`） |
| 816 个被删 `models/item` | 不删 | 按红线 13 待定：作者模型保留并告警 |
| OptiFine/CIT | `warnAssets` 告警 | 已实现（仅告警） |

### 4.1 结论

主体（入口重建、装备目录、`custom_model_data`）已实现，四个缺口已全部补齐：

1. **`broken_elytra` 贴图改名**：`renameVanillaResource` 把 `broken_elytra` 的 `.png`/`.mcmeta` 与 `models/item` 定义改名为 `elytra_broken`，并改写引用；目标已存在时删旧保新。
2. **`builtin/entity` 父模型**：`stripBuiltinEntityParents` 删掉失效的 `parent`，作者的 `display`、`textures` 等字段保留，物品由 items 定义里的 special 渲染器绘制。
3. **equipment 目标冲突**：不再抛 `IOException` 中止整包；目标处已有现代定义时删除旧文件并告警，符合红线 13「挪」。
4. **非 `custom_model_data` 谓词**：无法自动转写的（`crossbow` 的 `pulling`/`charged`/`firework` 等）告警会列出实际谓词名，便于作者手工映射到 `condition`/`select`。

## 5 观察项

1. `models/item` 从 1868 降到 1076，但 items 定义同时引用 `minecraft:item/*` 1157 次、`minecraft:block/*` 687 次，说明大量物品仍复用旧模型文件；被删的 816 个只是不再被新入口引用。
2. 45a 的 `items` 顶层 type 分布：`special` 59、`select` 47、`condition` 10、`range_dispatch` 3，其余 1266 个是纯 `model`。随包表把这 119 个非纯模型条目与 151 处 tints 全部标为「-」，实测 0 例外。
3. `ItemStackModelLoader` 对坏 JSON 只记 error，不中止资源加载；因此错误的 items 定义不会让游戏崩溃，只会让该物品显示 missing model。
4. `equipment` 26 个文件在 44a 与 45a 内容完全一致，说明这一边界只改目录与 codec，不改字段语义。
