# Format 48 → 49 源码级变更分析（25w03a → 25w04a）

> 依据 `refer/diff/48-49.patch`（71 文件 = 64 改 + 6 新增 + 1 删除、159 hunk、+787/−421），全部位于 `net/minecraft/client/`。
> 版本锚点：`ReportEnvironment.java` 补丁 :890-893，`"25w03a"` → `"25w04a"`。
> 快照比对：25w03a 客户端 JAR sha1 `9acca901e3564a91250b941cd2c55a55d0b71bca`（28,534,222 B，`pack_version` {resource 48, data 63}，world 4304，protocol 1073742054）→ 25w04a `6102118fc64fba5ac798225e1c3618c005e01a51`（28,606,348 B，{resource 49, data 64}，world 4308，protocol 1073742055）。

## 核心结论

1. **本边界没有任何资源路径的增、删、挪**：两个客户端 JAR 的 `assets/` 各 9442 个文件，逐文件 sha1 比对为**新增 0、删除 0、内容变更 19**（14 份图集 JSON、2 份 `test_block` 定义、1 份弩物品模型、2 份语言文件）；没有任何贴图、模型、着色器、字体或音效文件被增删改。
2. **图集系统是「注册机制重构 + 数据生成器接管」**：`SpriteSources` 从静态 `BiMap` 改为 `LateBoundIdMapper` + `bootstrap()`，`SpriteSourceType` 删除，各 source 改为 record；JSON 字段名与图集 ID 全部不变。
3. **`PalettedPermutations` 新增可选 `separator`（默认 `"_"`）**，旧包不写时与旧硬编码行为逐字等价；原版图集 JSON 改写成全限定 ID 只是新 `AtlasProvider` 的生成结果，`ResourceLocation.CODEC` 仍接受不带命名空间的旧写法。
4. **物品模型侧只有「增」与内部重构**：新增 `component` 条件属性、`RegistryContextSwapper`/`ClientItem.registrySwapper`、`CacheSlot` 与 `valueCodec()`；旧 `items/*.json` 的字段与属性 id 未变。
5. **纹饰/装备把路径拼接收敛到 `LayerType.trimAssetPrefix()` / `trim.layerAssetId(...)`**，但资产侧零变化 ⇒ 解析结果等价。
6. **唯一的「改」是原版 `test_block` 的 BlockState 属性 `test_block_mode` → `mode`**（`blockstates/test_block.json` 与 `items/test_block.json` 的 `block_state_property`）；旧包若覆盖这两个文件会失效，其余一切 pass-through。
7. **项目现状**：`PackFormatHistory.FORMATS` 含 49；`IntermediatePackUpgrades.apply` 对 entered=49 无 `case 49`，落 `default`（pass-through）；本文是 48 → 49 的首份差异文档。

## 1 版本跃迁与文件分组

25w03a → 25w04a，资源包格式 48 → 49，数据包 63 → 64，`world_version` 4304 → 4308。补丁 71 个文件全在 `net/minecraft/client/**`，按目录互斥分组：

| 组 | 文件数 | 内容 |
|---|---|---|
| 图集、精灵与资源贴图管理 | 17 | `renderer/texture/atlas/**` 8、`resources/model/AtlasIds`、`renderer/MaterialMapper`、`renderer/Sheets`、`gui/GuiSpriteManager`、`data/AtlasProvider`、`data/Main`、`resources/{MapDecoration,MobEffect,Painting}TextureManager` |
| 物品模型与特殊渲染 | 27 | `renderer/item/**` 19、`data/models/ItemModelGenerators`、`renderer/special/**` 5、`renderer/blockentity/ConduitRenderer`、`renderer/ItemInHandRenderer` |
| 实体、玩家与装备渲染 | 8 | `renderer/entity/**` 6、`player/LocalPlayer`、`player/ClientInput` |
| GUI 屏幕 | 6 | `gui/screens/**` |
| 资源加载与客户端数据 | 7 | `resources/model/{ClientItemInfoLoader,EquipmentClientInfo,ModelBakery,ModelManager}`、`multiplayer/{CacheSlot,ClientLevel,ClientPacketListener}` |
| 其余 | 6 | `ClientBootstrap`、`KeyboardHandler`、`color/block/BlockColors`、`multiplayer/chat/report/ReportEnvironment`、`particle/{FallingLeavesParticle,ParticleEngine}` |

分组互斥，合计 17 + 27 + 8 + 6 + 7 + 6 = 71。

6 个新增文件：`resources/model/AtlasIds`、`data/AtlasProvider`、`renderer/MaterialMapper`、`multiplayer/CacheSlot`、`renderer/item/properties/conditional/{ComponentMatches,ItemModelPropertyTest}`；1 个删除：`renderer/texture/atlas/SpriteSourceType`。

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐文件 sha1 比对（临时目录 `C:/Users/Dainsleif/AppData/Local/Temp/viarp-4849`，`a.sha1` / `b.sha1`）：

- 条目 9442 → 9442：**新增 0、删除 0、内容变更 19**。
- 没有任何 PNG/OGG/JSON 被新增或删除，也没有任何贴图、模型、着色器、字体或音效文件内容变化。

| 动作 | 路径 | 说明 |
|---|---|---|
| 变更 ×14 | `atlases/{armor_trims,banner_patterns,beds,blocks,chests,decorated_pot,gui,map_decorations,mob_effects,paintings,particles,shield_patterns,shulker_boxes,signs}.json` | `type`/`resource`/`palette_key`/`permutations`/`textures` 全部改为带 `minecraft:` 前缀的完整 ID；键按字母序重排、2 空格缩进、末尾无换行。图集 ID 与 source 语义不变 |
| 变更 | `blockstates/test_block.json` | variant 属性 `test_block_mode=…` → `mode=…` |
| 变更 | `items/test_block.json` | `select` 的 `block_state_property`: `test_block_mode` → `mode` |
| 变更 | `items/crossbow.json` | 模型树由 `condition(using_item)` 外包改为 `select(charge_type)` 外包，`select`/`condition`/`range_dispatch` 节点都还在 |
| 变更 | `lang/en_us.json` | 新增 13 键、修改 11 键（test block/test instance 命令提示、`entity.minecraft.splash_potion`/`lingering_potion` 等） |
| 变更 | `lang/deprecated.json` | `removed` 列表与 `renamed` 映射更新（原版开发噪音） |

## 2 变更分类与红线判定

### 2.1 图集与精灵源：注册机制重构 + 数据生成器（改，但无需迁移）

- `SpriteSources`：`BiMap<ResourceLocation, SpriteSourceType>` → `LateBoundIdMapper<ResourceLocation, MapCodec<? extends SpriteSource>>`，`ClientBootstrap` 调 `SpriteSources.bootstrap()`；`SpriteSourceType` 删除，`SpriteSource.codec()` 改为返回 `MapCodec`。
- `DirectoryLister`/`SingleFile`/`SourceFilter`/`Unstitcher`/`PalettedPermutations` 改为 record；JSON 字段名逐字不变（`source`、`prefix`、`resource`、`textures`、`palette_key`、`permutations`、`separator`）。
- `PalettedPermutations` 新增 `separator`：`Codec.STRING.optionalFieldOf("separator", "_")`；拼接从硬编码 `"_"` 改为 `resourceLocation.withSuffix(this.separator + key)` ⇒ 旧包不写 separator 时等价。
- `AtlasIds` 集中 14 个图集 ID，值与旧字面量一致；`ModelManager.VANILLA_ATLASES` 改用它。
- 新增 `AtlasProvider` 数据生成器（`data/Main` 注册）：`forMapper` 生成 `DirectoryLister(prefix, prefix + "/")`，`noPrefixMapper` 用于 `gui/sprites`、`map/decorations`、`mob_effect`、`painting`、`particle`；JAR 里 14 份图集 JSON 的重排就是它的输出。
- 判定：schema 未变，旧图集定义继续解析（`"single"` 解析为 `minecraft:single`）。属「改」但无需迁移；`separator` 属「增」，红线 12 不补。

### 2.2 物品模型：新增 component 谓词与注册表上下文缓存（增 + 内部）

- 新条件属性 `minecraft:component`（`ComponentMatches`，`predicate` 用 `DataComponentPredicate.singleCodec`），在 `ConditionalItemModelProperties.ID_MAPPER` 注册。
- 抽出 `ItemModelPropertyTest`；`SelectItemModelProperty.valueCodec()`；`ClientItem` 增加 `registrySwapper`，`ClientItemInfoLoader` 用 `PlaceholderLookupProvider` + `ClientRegistryLayer` composite access 解析 `items/*.json`；`ModelBakery` 把 swapper 传进 `BakingContext`。
- 新增 `CacheSlot<C extends Cleaner<C>, D>`：`ClientLevel` 实现 `Cleaner`，`ClientPacketListener` 用 `WeakReference<CacheSlot>` 注册；`SelectItemModel` 与 `ConditionalItemModel` 按 `ClientLevel` 缓存属性解析。
- 判定：全部是「增」或内部结构；旧 `items/*.json` 的字段名与属性 id 未变，无需迁移。

### 2.3 纹饰/装备：路径计算收敛（内部，零资产变化）

- `EquipmentClientInfo.LayerType.trimAssetPrefix()` = `"trims/entity/" + id`。
- `EquipmentLayerRenderer.TrimSpriteKey` 删除 `textureId()`/`getColorPaletteSuffix`（旧：`"trims/entity/" + layerType + "/" + patternAsset + "_" + (overrideArmorAssets 优先 ?: assetName)`），改为 `spriteId()` = `trim.layerAssetId(layerType.trimAssetPrefix(), equipmentAssetId)`。
- `ItemModelGenerators` 用 `MaterialAssetGroup` 生成可纹饰物品，新增 `TRIM_PREFIX_{HELMET,CHESTPLATE,LEGGINGS,BOOTS}`；`TrimMaterialData(assets, materialKey)`；`AtlasProvider` 用这些常量生成 `armor_trims`/`blocks` 的 trim 源。
- 判定：资产侧零增删改（所有 trim 贴图仍在原路径），只是代码把同一路径换了一种算法 ⇒ 无需迁移。

### 2.4 test_block：BlockState 属性改名（唯一的「改」）

- `blockstates/test_block.json` 的 variant 键 `test_block_mode=accept|fail|log|start` → `mode=…`。
- `items/test_block.json` 的 `select` 属性 `block_state_property` 同步改名。
- 属性名是 blockstate/物品模型 JSON 的 schema 内容；旧包若覆盖这两个文件，`test_block_mode` 已不存在于 `minecraft:test_block` 的 BlockState 定义，variant 解析失败（该方块退回 missing model），物品模型也会因找不到属性被丢弃。
- 判定：红线 13 的「改」，理论上可迁移（只对 `minecraft:test_block` 精确路径做属性名替换；不能全局替换字符串，因为其他方块可能恰好有同名属性）。当前实现未处理，记为「可做」小缺口。

### 2.5 其余 Java：渲染/输入/GUI/粒子（零资源格式影响）

- 输入与玩家：`LocalPlayer.applyInput` 重写为 `modifyInput`（移动 0.98 缩放、使用物品 0.2、潜行速度、方形移动归一化；冲刺条件改 `isMovingSlowly`/`isUsingItem`），`ClientInput.scaleMoveDirection` 删除。
- 着色与粒子：移除杜鹃叶着色与 `ClientLevel.getClientLeafTintColor`；`FallingLeavesParticle` 改用 `ColorParticleOption`；`ParticleEngine` 调整。
- 实体渲染：`EntityRenderers` 注册顺序重排（船等）；`CatRenderer`/`FrogRenderer` 用 `assetInfo().texturePath()`，`PigRenderer` 用 `modelAndTexture().asset().texturePath()`（解析出的路径不变）；`PlayerRenderer` 弩持握姿态；马铠改用 `EntityTypeTags.CAN_WEAR_HORSE_ARMOR`。
- GUI：`TestBlockEditScreen`/`TestInstanceBlockEditScreen` 重排；`VideoSettingsScreen` 全屏按钮；`AdvancementTab` 背景走 `ClientAsset.texturePath()`；`CreativeModeInventoryScreen` 空 tooltip 防护。
- 其他：`ItemInHandRenderer` 在使用物品且 bl2 时跳过；`ConduitRenderer.MAPPER`；`KeyboardHandler`；`ClientLevel`/`ClientPacketListener`（见 2.2）。
- 判定：没有任何资源定义变化。

## 3 迁移实现对比与结论

项目侧现状：`PackFormatHistory.FORMATS`（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java`）已含 49；`ResourcePackUpgrader.upgrade` 对 entered=49 走 `entered.major() < 65` 分支 → `IntermediatePackUpgrades.apply(49, pack)`（`core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java`），其 `case 49` 调用 `TestBlock49Upgrades.apply(pack)`（`core/src/main/java/top/syshub/viarp/convert/intermediate/TestBlock49Upgrades.java`），其余保持 pass-through。

| 变更 | 类别 | 判定 | 项目实现 |
|---|---|---|---|
| 图集 JSON 全限定 ID / 键重排 / 无末尾换行 | 改（非语义） | 旧写法仍被 `ResourceLocation.CODEC` 接受 | pass-through |
| `paletted_permutations.separator` | 增 | 红线 12 不补；缺省 `"_"` 与旧行为一致 | pass-through |
| `SpriteSourceType` 删除、source record 化 | 内部 | 字段名与 type id 不变 | pass-through |
| `component` 条件属性、`valueCodec`、`registrySwapper`、`CacheSlot` | 增/内部 | 不迁移 | pass-through |
| trim 路径计算收敛 | 内部 | 资产零变化 | pass-through |
| 实体渲染器取路径 API 变化 | 内部 | 解析路径不变 | pass-through |
| `items/crossbow.json` 树重构 | 改（原版内部） | schema 不变，作者覆盖仍合法 | pass-through |
| `test_block` 属性 `test_block_mode` → `mode` | 改 | 可迁移（仅 `minecraft:test_block`） | **已实现**（`case 49` → `TestBlock49Upgrades`：`blockstates/test_block.json` 的 variant 键/multipart 条件与 `items/test_block.json` 的 `block_state_property` 精确改名；仅原版命名空间；作者已适配的键删旧保新） |
| `lang/en_us.json` / `deprecated.json` | 改 | 原版开发噪音；包语言是合并覆盖 | pass-through |
| 删除 / 改名资源 | 无 | 无需处置 | pass-through |

### 3.1 结论

本边界的资源包语义变化只有三类：图集注册机制重构（schema 不变）、物品模型新增属性与内部缓存（schema 不变）、`test_block` 属性改名（唯一会让旧包失效的点）。没有「删」，没有「挪」，也没有「改到不可迁移」的对象。因此其余部分 pass-through 在本节点实质等价；`test_block` 覆盖已由 `case 49` 迁移（属性名是唯一引用点，值与原键序不变，作者已适配的新键优先），并记录在 `docs/research/migration-gaps.md` 的 49 行。

## 4 观察要点

1. 图集 JSON 的全限定 ID 是数据生成器的输出，不是 codec 的强制要求；`ResourceLocation.CODEC` 对无命名空间字符串补 `minecraft:`，所以旧包图集文件（含 `"type": "single"`）继续有效。
2. `atlases/armor_trims.json` 的 `textures` 顺序与 `blocks.json` 的 trim 贴图顺序都变了（按生成器遍历顺序），但 `paletted_permutations` 对每条纹理独立生成，顺序无语义。
3. `items/crossbow.json` 只是原版默认模型重排；作者自己的 `items/crossbow.json` 只要 schema 合法就继续生效。
4. `lang/en_us.json` 的增改和 `deprecated.json` 的 `removed`/`renamed` 都是原版开发噪音，资源包语言文件是按键合并覆盖，不需要迁移。
5. `test_block` 是技术方块；只有显式覆盖它的包受影响，且失败表现为 missing model 而不是崩溃。
6. `pack.mcmeta` 的元数据 codec 本边界没有变化（45 才收紧过），因此没有新的元数据兼容断点。
