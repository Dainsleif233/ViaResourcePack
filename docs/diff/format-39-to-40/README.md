# Format 39 → 40 源码级变更分析（24w39a → 24w40a）

本文档基于反混淆源码补丁 [refer/diff/39-40.patch](../../../refer/diff/39-40.patch)（**68 个客户端类文件**：57 改 + 8 新增 + 3 删除，共 **4329 行** diff、**180** 个 hunk、**+1625 / −851**），结合 `24w39a` / `24w40a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量比对与逐文件 difflib，梳理资源包格式从 **Format 39**（`24w38a` ～ `24w39a`）跃迁至 **Format 40**（`24w40a` 起）的客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w39a"` → `"24w40a"` 为锚点确认（[补丁 :3539-3540](../../../refer/diff/39-40.patch#L3539-L3540)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 39, data 55}` 与 `{resource 40, data 56}`（`world_version` `4069` → `4072`）。Format 40 的首发快照就是 24w40a。同 pack 39 内部的 24w38a → 24w39a 变更（不提升 `pack_version`）见 [format-38-to-39 的附录 A](../format-38-to-39/README.md#附录-a24w38a--24w39a同-pack-39-内部)。*

**核心结论**

1. **本边界在资源侧是纯新增**：`assets/` 新增 **132** 条、删除 **0** 条、改名 **0** 条；变更只有 **2** 条语言文件。**没有任何既有贴图、模型、图集或着色器被改名或删除** —— 旧包已有的内容在 40 中全部继续按原路径解析。
2. **新增的 132 条全部是「苍白橡木 + 嘎枝」这一整套新内容**（红线 12）：24 个 `blockstates`、51 个 `models/block`、24 个 `models/item`、1 个粒子定义、20 张 `textures/block`、6 张 `textures/entity`、1 张 `textures/gui`、5 张 `textures/item`。
3. **因此本边界判定为零影响 / pass-through 即完整**：迁移的职责只覆盖「旧包已有内容在新版定义方式改变」，而 39 里合法存在的每一条路径在 40 中仍然存在且同名，不存在可迁移对象。
4. **唯一需要说明的渲染层重构是 `WardenEmissiveLayer` → `LivingEntityEmissiveLayer`**：监守者的发光层由专用类抽象为通用类，但**五个纹理常量（主贴图、生物发光层、两处脉动斑点、心脏）全部沿用未改名**，旧包覆写监守者的发光贴图仍生效。
5. **`LivingEntityEmissiveLayer` 把「只绘制部分模型」的开关从硬编码改为 `DrawSelector` 回调**：24w40a 新增 `WardenModel.getTendrilsLayerModelParts` / `getHeartLayerModelParts` / `getBioluminescentLayerModelParts` / `getPulsatingSpotsLayerModelParts` 四个选择器 —— 这是**模型部位**层面的重构，不涉及任何资源路径。
6. **新增的 `particles/trail.json` 与它是配套的**：`{ "textures": [ "minecraft:generic_0" ] }`，属新粒子；旧包不可能持有，红线 12。
7. **`ItemBlockRenderTypes` 的改动全部是「给新方块登记渲染通道」**：`PALE_OAK_LEAVES`、`PALE_OAK_SAPLING`、`PALE_OAK_TRAPDOOR`、`PALE_MOSS_CARPET`、`PALE_HANGING_MOSS`、`POTTED_PALE_OAK_SAPLING` 逐个 `put`，**没有任何既有方块的通道被改动**。
8. **项目实现无需覆盖本边界**：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 无 `case 40`，与本边界「零可迁移对象」的判定一致 ⇒ **不是缺口**。

---
## 1. 版本与格式跃迁事实（68 个文件全览）

按职责把 [refer/diff/39-40.patch](../../../refer/diff/39-40.patch) 的 **68** 个文件划分为互斥的 **4 组**（`29 + 23 + 13 + 3 = 68`），路径前缀全部是 `net/minecraft/client/`：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| GUI 与配方书 | 29 | `gui/{Gui,GuiGraphics,Font,BundleMouseActions}`、`gui/components/{AbstractSelectionList,toasts/RecipeToast}`、`gui/font/{FontSet,glyphs/BakedGlyph,glyphs/EmptyGlyph}`、`gui/screens/inventory/**` 6 个熔炉/工作台屏、`gui/screens/options/AccessibilityOptionsScreen`、`gui/screens/recipebook/**` 12 个（新增 `SearchRecipeBookCategory`，删除 `RecipeShownListener`）、`gui/screens/worldselection/WorldCreationUiState` | 无（配方书重构，精灵 id 未改名） |
| 渲染器 / 模型 / 粒子 | 23 | `renderer/**` 15 个（新增 `entity/CreakingRenderer`、`entity/layers/LivingEntityEmissiveLayer`，删除 `entity/layers/WardenEmissiveLayer`，改 `ItemBlockRenderTypes`/`RenderType`/`ShapeRenderer`/`block/model/BlockModel`/`MapRenderer`/`LevelRenderer`/`debug/DebugRenderer`/`entity/{EntityRenderer,EntityRenderers,ItemRenderer,WardenRenderer}`）+ `model/**` 5 个（新增 `CreakingModel`，改 `WardenModel`、`geom/{LayerDefinitions,ModelLayers,PartNames}`）+ `particle/{ParticleEngine,TerrainParticle,TrailParticle(新)}` | **有**（监守者发光层重构成通用层，§2.2） |
| 多人 / 玩家 / 配方数据 | 13 | `multiplayer/**` 10 个（新增 `ClientRecipeContainer`，改 `ClientCommonPacketListenerImpl`/`ClientHandshakePacketListenerImpl`/`ClientLevel`/`ClientPacketListener`/`ClientSuggestionProvider`/`MultiPlayerGameMode`/`RegistryDataCollector`/`SessionSearchTrees`/`chat/report/ReportEnvironment`）、`player/LocalPlayer`、`ClientRecipeBook`、`Options` | 无 |
| 客户端其它 | 3 | `animation/definitions/CreakingAnimation(新)`、`RecipeBookCategories(删)`、`resources/model/MissingBlockModel` | 无 |

> 注意：**补丁只覆盖 `net/minecraft/client/**` 一侧**。这套新内容的数据侧类型（`Creaking`、`CreakingHeartBlockEntity` 等）与方块注册不在补丁范围内，本文结论只依赖 JAR 资产差分与客户端渲染路径。

### 1.1 两个快照的资产与版本比对

| 项目 | 24w39a（format 39） | 24w40a（format 40） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `e7d80731fe16c07a14cb324229f9316746c01812` | `de5a7e4450b63ffa0a488f8e86f368f26e69aaeb` |
| 客户端 JAR 大小 | 27526208 B | 27813689 B |
| `version.json` 的 `pack_version` | `resource 39` / `data 55`（`world_version` 4069） | `resource 40` / `data 56`（`world_version` 4072） |
| JAR 内 `assets/` 条目数 | 8555 | 8687 |
| `assets/` 新增 / 删除 / 变更 | — | **132 / 0 / 2** |
| `shaders/core` JSON 数 | 55 | 55（**零变化**） |
| `shaders/post` 链数量 | 9 | 9（**零变化**） |
| `shaders/program` 文件数 | 0 | 0 |
| `models/equipment` 文件数 | 26 | 26（**零变化**） |
| `textures/entity/equipment` 文件数 | 39 | 39（**零变化**） |
| `lang/en_us.json` 键数 | 6916 | 6967（+51 / −0） |

> 关键：**`reml` 为空数组**。这是「旧包不会被本边界打断」的硬证据 —— 39 里所有既有贴图、模型、图集、着色器在 40 中同名保留。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 132（24） | `blockstates/**`：`creaking_heart`、`pale_hanging_moss`、`pale_moss_block`、`pale_moss_carpet`、`pale_oak_{button,door,fence,fence_gate,hanging_sign,leaves,log,planks,pressure_plate,sapling,sign,slab,stairs,trapdoor,wall_hanging_sign,wall_sign,wood}`、`potted_pale_oak_sapling`、`stripped_pale_oak_log`、`stripped_pale_oak_wood` | 新方块状态（红线 12） |
| 新增 132（51） | `models/block/**`：`creaking_heart{,_active,_active_horizontal,_horizontal}`、`mossy_carpet_side`、`pale_hanging_moss{,_tip}`、`pale_moss_block`、`pale_moss_carpet{,_side_small,_side_tall}`、`pale_oak_*` 全套、`stripped_pale_oak_*` | 新方块模型 |
| 新增 132（24） | `models/item/**`：上述方块对应的物品模型 | 新物品模型 |
| 新增 132（1） | `particles/trail.json` = `{ "textures": [ "minecraft:generic_0" ] }` | 新粒子（§2.3） |
| 新增 132（20） | `textures/block/**`：`creaking_heart{,_active,_top,_top_active}`、`pale_hanging_moss{,_tip}`、`pale_moss_block`、`pale_moss_carpet{,_side_small,_side_tall}`、`pale_oak_{door_bottom,door_top,leaves,log,log_top,planks,sapling,trapdoor}`、`stripped_pale_oak_{log,log_top}` | 新方块贴图 |
| 新增 132（6） | `textures/entity/**`：`boat/pale_oak.png`、`chest_boat/pale_oak.png`、`creaking/creaking.png`、`creaking/creaking_eyes.png`、`signs/hanging/pale_oak.png`、`signs/pale_oak.png` | 新实体贴图（§2.2） |
| 新增 132（1） | `textures/gui/hanging_signs/pale_oak.png` | 新 GUI 贴图 |
| 新增 132（5） | `textures/item/**`：`pale_oak_boat`、`pale_oak_chest_boat`、`pale_oak_door`、`pale_oak_hanging_sign`、`pale_oak_sign` | 新物品贴图 |
| 变更 2 | `lang/deprecated.json`、`lang/en_us.json`（6916 → 6967 键） | 语言新增，无资源语义 |

> 抽样内容：`models/block/creaking_heart.json` = `{ "parent": "block/cube_column", "textures": { "end": "block/creaking_heart_top", "side": "block/creaking_heart" } }`；`models/item/pale_oak_sapling.json` = `{ "parent": "item/generated", "textures": { "layer0": "block/pale_oak_sapling" } }`；`blockstates/creaking_heart.json` 有 `axis=x|y|z` × `creaking=active|disabled|dormant` 的变体矩阵。

---
## 2. 变更分类与红线 12 判定

### 2.1 红线 12：整套苍白橡木与嘎枝内容不迁移

新增的 132 条里，除 2 条语言文件外**全部**是 24w40a 才第一次出现的内容。旧资源包（为 39 或更早设计）不可能持有这些路径下的合法文件，因此：

**判定：属红线 12 的「新版本新增内容」，不迁移、不猜测、不合成。** 原版自带的这套资产即为兜底。

### 2.2 B 类（结构）：`WardenEmissiveLayer` → `LivingEntityEmissiveLayer`

这是本边界唯一涉及既有贴图消费路径的重构。

| 项 | 24w39a | 24w40a |
| :--- | :--- | :--- |
| 发光层实现 | `WardenEmissiveLayer extends RenderLayer<WardenRenderState, WardenModel>`（[补丁 :4242](../../../refer/diff/39-40.patch#L4242) 为删除行） | `LivingEntityEmissiveLayer<S extends LivingEntityRenderState, M extends EntityModel<S>> extends RenderLayer<S, M>`（[:4166](../../../refer/diff/39-40.patch#L4166)） |
| 只绘制部分模型部件 | 层内部对监守者写死 | 构造器接收 `DrawSelector<S,M>` 回调；用 `modelPart.skipDraw` 开关 |
| 监守者五个纹理常量 | `BIOLUMINESCENT_LAYER_TEXTURE`、`PULSATING_SPOTS_TEXTURE_1`、`PULSATING_SPOTS_TEXTURE_2`、`TEXTURE`、`HEART_TEXTURE` | **同名同值，全部沿用未改名** |
| 新增部位选择器 | — | `WardenModel.getTendrilsLayerModelParts` / `getHeartLayerModelParts` / `getBioluminescentLayerModelParts` / `getPulsatingSpotsLayerModelParts`（[补丁 :2738](../../../refer/diff/39-40.patch#L2738) 区段） |

`WardenRenderer` 侧的改动（[补丁 :4072](../../../refer/diff/39-40.patch#L4072) 起）是把 5 个 `new WardenEmissiveLayer(this, <纹理常量>, ...)` 换成 `new LivingEntityEmissiveLayer<>(..., RenderType::entityTranslucentEmissive)`，**传进去的纹理常量一字未改**：

```
-this.addLayer(new WardenEmissiveLayer(this, BIOLUMINESCENT_LAYER_TEXTURE, (wardenRenderState, f) -> 1.0F, WardenModel::getBioluminescentLayerModelParts));
+this.addLayer(new LivingEntityEmissiveLayer<>(this, BIOLUMINESCENT_LAYER_TEXTURE, (wardenRenderState, f) -> 1.0F,
+    WardenModel::getBioluminescentLayerModelParts, RenderType::entityTranslucentEmissive));
```

**判定：零影响 / pass-through 即完整。** 旧包覆写监守者的发光贴图（`textures/entity/warden/warden_bioluminescent_layer.png` 等）仍然生效；本次重构不改任何路径，只改「怎么选模型部位」与「用哪个 RenderType」。

### 2.3 新增粒子 `trail.json`

`assets/minecraft/particles/trail.json` 在 39 中不存在，40 才出现，内容为 `{ "textures": [ "minecraft:generic_0" ] }`，配套新增的 `TrailParticle` 类（[补丁 :3596](../../../refer/diff/39-40.patch#L3596)）。

**判定：红线 12，不迁移。** 注意 37 → 38 那一格已把 `ParticleDefinition` 扩展为可以声明多条 sprite（见 [format-37-to-38 §2.5](../format-37-to-38/README.md)），本边界的单条写法只是用了其中最简单的形态。

### 2.4 零影响（其余改动文件）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 新方块登记渲染通道 | `renderer/ItemBlockRenderTypes.java`（[:3742](../../../refer/diff/39-40.patch#L3742) `+hashMap.put(Blocks.PALE_OAK_LEAVES, renderType2);`，另 `:3750` `PALE_OAK_SAPLING`、`:3758` `PALE_OAK_TRAPDOOR`、`:3766-3767` `PALE_MOSS_CARPET`/`PALE_HANGING_MOSS`、`:3775` `POTTED_PALE_OAK_SAPLING`） | **只新增条目，未改任何既有方块的通道** |
| 新增 `SECONDARY_BLOCK_OUTLINE` 渲染类型 | `renderer/RenderType.java`（[:3858](../../../refer/diff/39-40.patch#L3858)，`:3880` 的访问器） | 内置渲染类型，不开放给资源包 |
| `ShapeRenderer.renderShape` 签名改为收 `int` | `renderer/ShapeRenderer.java` | 纯 Java 侧签名收敛 |
| `BlockModel.MISSING_MATERIAL` 提取为常量 | `renderer/block/model/BlockModel.java`（[:3914](../../../refer/diff/39-40.patch#L3914)）、`resources/model/MissingBlockModel.java`（[:4325](../../../refer/diff/39-40.patch#L4325) 改用） | 缺失材质仍指向 `MissingTextureAtlasSprite`，**紫黑格行为不变** |
| 配方书体系重构（12 个文件，新增 `SearchRecipeBookCategory`，删 `RecipeShownListener`，新增 `ClientRecipeContainer`） | `gui/screens/recipebook/**`、`ClientRecipeBook`、`multiplayer/ClientRecipeContainer` | 精灵 id 全部未改名（`recipe_book/*` 路径保持） |
| 4 个熔炉屏与工作台屏接口收敛 | `gui/screens/inventory/**` | `TEXTURE` 常量路径未变 |
| 新增 `CreakingRenderer` / `CreakingModel` / `CreakingRenderState` / `CreakingAnimation` | `renderer/entity/CreakingRenderer.java`（[:3984](../../../refer/diff/39-40.patch#L3984)）、`:3985` `TEXTURE_LOCATION = ... "textures/entity/creaking/creaking.png"`、`:3986` `EYES_TEXTURE_LOCATION = ... "textures/entity/creaking/creaking_eyes.png"` | 消费的是**新增**贴图（§1.2），不涉及旧路径 |
| `ENCHANTED_GLINT_ITEM` 常量保持；`ITEM_COUNT_BLIT_OFFSET` 改名 | `renderer/entity/ItemRenderer.java`（[:4064](../../../refer/diff/39-40.patch#L4064) 保持 `"textures/misc/enchanted_glint_item.png"`；[:4067](../../../refer/diff/39-40.patch#L4067) 常量名改 `ITEM_DECORATION_BLIT_OFFSET`） | 路径未变，仅常量改名 |
| 网络监听器、玩家、选项、字体字形 | `multiplayer/**`、`player/LocalPlayer`、`Options`、`gui/font/**` | 与资源包无关 |

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| — | 本边界无子文档 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 132 条苍白橡木 / 嘎枝新资产 | 否（红线 12） | 无需实现 | **零影响 / pass-through 即完整** |
| `WardenEmissiveLayer` → `LivingEntityEmissiveLayer` | 否（纹理常量未改名） | 无需实现 | **零影响 / pass-through 即完整** |
| `ItemBlockRenderTypes` 新方块登记 | 否（只增不改） | 无需实现 | **零影响 / pass-through 即完整** |
| `BlockModel.MISSING_MATERIAL` 常量化 | 否（行为不变） | 无需实现 | **零影响 / pass-through 即完整** |
| 配方书 / 熔炉屏精灵 id | 否（未改名） | 无需实现 | **零影响 / pass-through 即完整** |
| 语言 +51 键 | 否（新内容） | 无需实现 | **零影响 / pass-through 即完整** |

### 4.1 为什么本边界「不需要迁移」是结论而不是遗漏

本仓库的迁移职责是「旧包已有内容在新版定义方式改变时的等价适配」。把它落到可检验的判据上就是三问：

1. 旧路径在目标版本是否**失去消费者**？—— 本边界 `reml` 为 0，没有路径消失。
2. 既有定义文件的 **schema** 是否变化？—— `chgl` 只有 2 个语言文件，无 schema 变更。
3. 既有贴图的**尺寸或切片规则**是否变化？—— 无任何贴图被改动。

三问全部为否 ⇒ 无可迁移对象。因此 [IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 没有 `case 40` 是**正确**的，不应记为缺口。

### 4.2 若今后发现 40 节点需要动作，判据是什么

只有当出现下列任一情况时才应新增 `case 40`：目标版本删除了某个旧路径（`reml` 非空）、某定义文件的字段语义改变（`chgl` 命中非语言文件）、或某贴图的尺寸规范变化需要切片。当前三项皆空。

---

## 5. 观察项

1. **`LivingEntityEmissiveLayer` 是通用化的第一步**：它把「发光层 + 只画部分部件」抽象成可复用组合。后续版本若把更多实体（例如蜘蛛、末影人）也接到这个层上，可能出现**新的贴图路径消费**，届时需要重新核对 `textures/entity/<mob>/*` 的消费者。
2. **`BlockModel.MISSING_MATERIAL` 的提取值得记一笔**：它把「缺失材质」从各处零散构造收敛为一个常量，行为仍是 `MissingTextureAtlasSprite` 的紫黑格。若未来这个常量改成别的回退策略，会影响所有模型缺贴图的显示。
3. **本边界没有任何 40 节点的单元测试**：`src/test/java/top/syshub/viarp/convert/` 下最新的 Intermediate 测试是 [IntermediateFormat37UpgradeTest](../../../src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java)。由于本边界无迁移动作，缺测试属可接受。
4. **`textures/entity/creaking/creaking_eyes.png` 的存在意味着发光层与主体贴图分离**：与监守者的组织方式一致，`CreakingRenderer` 用 `EYES_TEXTURE_LOCATION` 单独传。这是新增内容，不影响旧包。
