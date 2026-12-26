# Format 46 → 47 源码级变更分析（1.21.4 → 25w02a）

> 依据 `refer/diff/46-47.patch`（3497 行、74 文件全部为修改、225 hunk、+794/−609，全部位于 `net/minecraft/client/**`）。
> 版本锚点：`ReportEnvironment.java` 补丁 `:2056-2057`（客户端版本串 `"1.21.4"` → `"25w02a"`）。
> 快照比对：1.21.4 客户端 JAR sha1 `a7e5a6024bfd3cd614625aa05629adf760020304`（28,335,587 字节，`pack_version {resource 46, data 61}`，world 4189）；25w02a sha1 `5dc770c10d3769f9f3437a2bd7029b10b9c0d780`（28,433,347 字节，`{resource 47, data 62}`，world 4298，protocol 1073742053，`build_time` 2025-01-08T13:39:30Z）。25w02a JAR：`C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/c_25w02a.jar`。
> 资产比对：`assets/minecraft` 9380 → 9421 条目：新增 45 / 删除 4 / 变更 4（逐文件 sha1）。

## 核心结论

1. **本边界唯一需要「改 / 挪」的原版资源是 Creaking Heart**：46 的布尔 `active` 在 47 拆成三态 `creaking_heart_state`。数据生成器证明 `active=true` 使用 `_active` 模型、47 的 `awake` 使用 `_awake`，两者除纹理引用名外完全相同，纹理字节也完全相同（sha1 相同）；`active=false` 使用的普通模型在 47 对应 `uprooted`。`dormant` 的模型与纹理是 47 新增内容。
2. 资产层的 4 个删除与对应的 4 个新增是同一组改名：`creaking_heart_active(_horizontal).json`、`creaking_heart_active.png`、`creaking_heart_top_active.png` → `*_awake*`。
3. **`pig.png` 画布 64×32 → 64×64 不构成可见变化**：241 个差异像素的 alpha 全部为 0，新增的下半区全透明；普通猪模型的 UV 仍是旧 64×32 布局，旧包提供的 64×32 纹理仍被正确采样，64×64 只为新增的 cold pig 模型留出空间（cold pig 使用独立的 `cold_pig.png`）。
4. 其余资产增量全部是新内容：`leaf_litter`、`wildflowers` 的 blockstate / 模型 / 物品定义与贴图，`particles/tinted_leaves.json` 与 12 张落叶粒子图，`cold_pig.png` / `warm_pig.png`。红线 12：不补。
5. 语言文件：`lang/en_us.json` 新增 3 键、改值 11 键、删除 0 键；`lang/deprecated.json` 的 `removed` 数组有增删。旧包只覆盖个别键时缺键由原版兜底；项目只在原版注册 ID 改名时处理配套语言键，本边界没有这类改名。
6. **74 个 Java 文件全部是内部重构**：加权随机列表换成 `WeightedList`、图集与模型加载改用 `Util.mapValues`、`SectionPos` / `Octree` 坐标、后处理 target 引用、`ClickEvent` 改 sealed interface、猪变体模型与渲染状态等。`ClientItemInfoLoader`、`BlockModel`、`ItemModel`、`ModelDiscovery` 等模型 schema 类不在补丁里 ⇒ 本边界没有 blockstate / item model / atlas / `.mcmeta` 的 schema 变化。
7. **实现**（`case 47`，[IntermediatePackUpgrades.java:198-202](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L198-L202)）：把 `active` 的模型与纹理改名为 `awake`，目标已存在时按「挪」的规则删旧保新；`blockstates/creaking_heart.json`（仅 `assets/minecraft/`）的变体键与 multipart 条件重写为三态，`active=false` 同时保留 `uprooted` 与 `dormant`；`pig.png` 的 2:1 画布补齐为正方形透明画布。单元测试见 [IntermediateFormat47UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat47UpgradeTest.java)。

## 1. 版本跃迁与文件分组

74 个文件全部是修改，没有新增或删除源文件；以下路径省略公共前缀 `net/minecraft/client/`，分组互斥：

| 分组 | 数量 | 文件 |
|---|---|---|
| 数据生成与模型定义 | 8 | `data/models/BlockModelGenerators`、`data/models/model/{ModelTemplates,TexturedModel}`、`model/{PigModel,ColdPigModel,AdultAndBabyModelPair}`、`model/geom/{LayerDefinitions,ModelLayers}` |
| 实体渲染与状态 | 10 | `renderer/entity/{HorseRenderer,PandaRenderer,PigRenderer,AbstractBoatRenderer,FrogRenderer,ItemRenderer,LivingEntityRenderer}`、`renderer/entity/layers/HorseMarkingLayer`、`renderer/entity/state/PigRenderState`、`renderer/GameRenderer` |
| 模型加载与图集 | 8 | `resources/model/{AtlasSet,BlockModelRotation,BlockStateModelLoader,MissingBlockModel,ModelManager,SimpleBakedModel,WeightedBakedModel}`、`renderer/block/model/MultiVariant` |
| 区块与渲染管线 | 16 | `renderer/{SectionOcclusionGraph,LevelRenderer,LightTexture,Octree}`、`renderer/chunk/{CompileTaskDynamicQueue,SectionRenderDispatcher}`、`renderer/debug/{ChunkCullingDebugRenderer,SupportBlockRenderer}`、`renderer/{PostChain,PostChainConfig,PostPass,ItemBlockRenderTypes}`、`renderer/block/LiquidBlockRenderer`、`particle/{ParticleEngine,FallingLeavesParticle}`、`color/block/BlockColors` |
| GUI、聊天与提示 | 17 | `gui/{Gui,GuiGraphics}`、`gui/components/{DebugScreenOverlay,events/ContainerEventHandler}`、`gui/components/toasts/{AdvancementToast,Toast,ToastManager}`、`gui/screens/{Screen,AccessibilityOnboardingScreen,DeathScreen}`、`gui/screens/inventory/{AbstractContainerScreen,AnvilScreen,BookViewScreen,CreativeModeInventoryScreen,EnchantmentScreen,InventoryScreen,StructureBlockEditScreen}` |
| 玩家、输入与世界 | 9 | `player/{LocalPlayer,RemotePlayer,ClientInput,KeyboardInput}`、`multiplayer/{ClientLevel,ClientPacketListener,MultiPlayerGameMode,ClientAdvancements,ClientCommonPacketListenerImpl}` |
| 入口、配置与版本锚点 | 6 | `Minecraft`、`Options`、`GameNarrator`、`KeyboardHandler`、`Screenshot`、`multiplayer/chat/report/ReportEnvironment` |
| **合计** | **74** | |

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐文件 sha1 比对（解包目录 `/tmp/a46`、`/tmp/a47`，差分 `/tmp/vrpdiff47/assets.json`）：

- `assets/minecraft` 9380 → 9421：**新增 45、删除 4、变更 4**。
- 删除 4（改名前的旧名）：
  - `models/block/creaking_heart_active.json`
  - `models/block/creaking_heart_active_horizontal.json`
  - `textures/block/creaking_heart_active.png`
  - `textures/block/creaking_heart_top_active.png`
- 新增 45：
  - Creaking Heart：`models/block/creaking_heart_{awake,awake_horizontal,dormant,dormant_horizontal}.json`、`textures/block/creaking_heart_{awake,dormant}.png`、`textures/block/creaking_heart_top_{awake,dormant}.png`
  - leaf_litter：`blockstates/leaf_litter.json`、`items/leaf_litter.json`、`models/item/leaf_litter.json`、`models/block/{leaf_litter_1..4,template_leaf_litter_1..4}.json`、`textures/block/leaf_litter.png`
  - wildflowers：`blockstates/wildflowers.json`、`items/wildflowers.json`、`models/item/wildflowers.json`、`models/block/wildflowers_1..4.json`、`textures/block/{wildflowers,wildflowers_stem}.png`、`textures/item/wildflowers.png`
  - 粒子：`particles/tinted_leaves.json`、`textures/particle/leaf_0..11.png`
  - 猪：`textures/entity/pig/cold_pig.png`、`textures/entity/pig/warm_pig.png`
- 变更 4：
  - `blockstates/creaking_heart.json`：6 个 `active∈{true,false}` 变体 → 9 个 `creaking_heart_state∈{uprooted,dormant,awake}` 变体（详见 [creaking-heart.md](creaking-heart.md)）。
  - `textures/entity/pig/pig.png`：64×32 → 64×64（详见 [pig-and-entity-textures.md](pig-and-entity-textures.md)）。
  - `lang/en_us.json`：新增 `block.minecraft.leaf_litter`、`block.minecraft.wildflowers`、`structure_block.strict`；无删除；改值 11 个：`commands.recipe.give.success.multiple/single`、`commands.recipe.take.success.multiple/single`、`createWorld.customize.buffet.title`（→ "Single Biome Customization"）、`createWorld.customize.presets.list`、`gameMode.hardcore`、`item.modifiers.chest`（"When on Body:" → "When on Chest:"）、`recipe.toast.title`、`subtitles.block.shulker_box.close/open`。
  - `lang/deprecated.json`：`removed` 数组有删除项并新增 `mco.upload.hardcore`；键级没有增删。
- `shaders/`、`atlases/`、`font/` 无变化；`particles/` 只有新增。

## 2. 变更分类与红线 12–14 判定

### 2.1 A 类「改 / 挪」：Creaking Heart 状态拆分（需迁移）

- 46：`PropertyDispatch.properties(AXIS, CreakingHeartBlock.ACTIVE)`；`active=false` 选普通模型，`active=true` 选 `_active` 模型。
- 47：`PropertyDispatch.properties(AXIS, CreakingHeartBlock.STATE)`；`uprooted` 选普通模型，`dormant` 选 `_dormant`，`awake` 选 `_awake`。
- 属性 `active` 在 47 不存在：旧包若覆盖该 blockstate，变体键整体无法解码（加载器记 `Failed to load blockstate definition` 后丢弃该定义），运行时等同覆盖失效。
- 迁移（红线 13 的「改」）：`active=true → creaking_heart_state=awake`；`active=false` 在 46 同时覆盖休眠与拔起，因此 `uprooted` 与 `dormant` 都沿用作者的旧模型（不新建模型/纹理，保持旧包视觉）；作者已写的三态键不覆盖。`dormant` 的原版新资产仍属「增」，按红线 12 不补。详见 [creaking-heart.md](creaking-heart.md)。

### 2.2 B 类「改但可视等价」：pig 纹理画布

- `textures/entity/pig/pig.png` 64×32 → 64×64，差异像素全部透明；普通 `PigModel` 的 UV 未变，旧 64×32 纹理仍正确。
- 迁移按 2:1 → 正方形补齐透明像素（HD 等比例，如 128×64 → 128×128），原有像素不动；带 `.mcmeta` 的动画贴图与已经是正方形的贴图跳过。不补齐也不会错采样，补齐只是与新版画布一致。详见 [pig-and-entity-textures.md](pig-and-entity-textures.md)。

### 2.3 「增」：新方块、新粒子、新纹理、新语言键

- `leaf_litter`、`wildflowers`（新方块 + 新物品 + 新模型 + 新贴图 + 新粒子）以及 cold / warm pig 纹理。
- `en_us.json` 的三个新键与 `structure_block.strict` 界面文本。
- 红线 12：旧包没有这些内容，不猜测、不补齐。

### 2.4 C 类：Java 内部重构（零资源格式变化）

所有模型加载、图集、渲染管线、GUI、输入与网络处理的改动都只改变 Java 实现；没有改 `ClientItemInfoLoader`、`BlockModel`、`ItemModel`、`ModelDiscovery` 等读取资源文件的 schema。详见 [java-and-ui-refactors.md](java-and-ui-refactors.md)。

## 3. 子文档索引

| 子文档 | 覆盖内容 |
|---|---|
| [creaking-heart.md](creaking-heart.md) | Creaking Heart 的 blockstate / 模型 / 纹理对照、`active` 与三态的对应关系、`migrateCreakingHeart` 的迁移实现 |
| [pig-and-entity-textures.md](pig-and-entity-textures.md) | `pig.png` 画布变化、`PigModel` / `ColdPigModel` / `PigRenderer`、马与熊猫渲染器重构、其余实体渲染改动 |
| [java-and-ui-refactors.md](java-and-ui-refactors.md) | 模型加载与图集、后处理、区块渲染、GUI / ClickEvent / toast、玩家输入与网络处理的内部重构 |

## 4. 迁移实现对比

| 变更项 | 47 原版资产 | 当前实现 | 判定 |
|---|---|---|---|
| Creaking `active` 纹理 / 模型改名 | `_active` → `_awake`（4 文件） | `migrateCreakingHeart`（[IntermediatePackUpgrades.java:769-789](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L769-L789)）用 `planTexturePair` / `planFile` 移动（目标已存在则删旧保新）并 `rewriteModelReferences` | **已实现** |
| Creaking blockstate `active` → 三态 | 6 → 9 变体 | `rewriteCreakingHeartState`（[同文件:794-845](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L794-L845)）重写变体键与 multipart 条件，仅处理原版命名空间；`active=false` 生成 `uprooted` 与 `dormant` | **已实现** |
| Creaking `dormant` 模型 / 纹理 | 新增 | 不处理（`dormant` 条件复用作者的旧模型） | 红线 12，正确 |
| pig 画布 64×32 → 64×64 | 新增区全透明 | `expandPigTextureCanvas`（[同文件:976-996](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L976-L996)）补齐透明画布 | **已实现**（不迁移也不会错采样） |
| leaf_litter / wildflowers / 粒子 / cold-warm pig 纹理 | 新增 | 不处理 | 红线 12，正确 |
| `en_us.json` / `deprecated.json` | 键增删改 | 不处理（仅注册 ID 改名时处理语言键） | 正确 |

结论：`case 47`（[IntermediatePackUpgrades.java:198-202](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L198-L202)）完成 Creaking Heart 的改名、引用重写与三态条件迁移，并补齐 pig 画布；单元测试见 [IntermediateFormat47UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat47UpgradeTest.java)。

## 5. 观察项

1. 改名冲突已按红线 13 处理：`planTexturePair` / `planFile` 在目标已存在时删除旧文件并告警，不再让 `moveFiles` 抛出 `IOException` 中止整包转换。
2. blockstate 的 `active` 变体与 multipart 条件都已重写为三态；`active=false` 的旧模型同时服务 `uprooted` 与 `dormant`，旧包在两种状态下保持原来的视觉。
3. `pig.png` 已补齐为正方形透明画布；不补齐也不会错采样，补齐只是与新版画布一致。
4. 47 的单元测试：[IntermediateFormat47UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat47UpgradeTest.java)。
