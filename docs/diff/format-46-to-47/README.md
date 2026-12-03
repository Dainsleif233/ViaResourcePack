# Format 46 → 47 源码级变更分析（1.21.4 → 25w02a）

本文档基于反混淆源码补丁 [refer/diff/46-47.patch](../../../refer/diff/46-47.patch)（**74 个客户端类文件**：2 新增 + 72 修改 + 0 删除；共 **3498 行** diff、**225** 个 hunk、**+794 / −609**），结合 1.21.4 / 25w02a 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量比对与逐像素核对，梳理资源包格式从 **Format 46**（1.21.4）跃迁至 **Format 47**（25w02a 起）的变化。

*版本锚点：[46-47.patch:2056-2057](../../../refer/diff/46-47.patch#L2056-L2057) 的 `ReportEnvironment` 中 `stringBuilder.append("1.21.4")` → `stringBuilder.append("25w02a")`。*

**核心结论**

1. **本边界资产规模首次明显扩张**：`assets` 条目从 **9380 → 9421**（+45 / −4 / ~4），新增 45 项、删除 4 项。删除项全部是 `creaking_heart` 的旧模型与贴图，新增项里绝大多数是红线 12 的新内容。
2. **`creaking_heart` 的布尔 `active` 被拆成三态 `creaking_heart_state`**：blockstates 变体键从 `active=false|true,axis=x|y|z`（6 条）改为 `axis=x|y|z,creaking_heart_state=awake|dormant|uprooted`（9 条）；模型由 {`creaking_heart`, `_horizontal`, `creaking_heart_active`, `creaking_heart_active_horizontal`} 变为 {`creaking_heart`, `_horizontal`, `creaking_heart_awake`, `creaking_heart_awake_horizontal`, `creaking_heart_dormant`, `creaking_heart_dormant_horizontal`}。旧包写 `active=...` 的资源会**整条变体失配**。
3. **猪的贴图体系改为数据驱动，且画布高度翻倍**：`textures/entity/pig/pig.png` 从 **64×32 变 64×64**，但**可见像素完全没有变** —— 实测把旧 64×32 原样贴到 64×64 左上角，与 25w02a 的新图**可见像素 0 差异**，仅 241 处**全透明**像素的 RGB 残值被清零。所以这是**画布扩容**，不是 UV 重排。真正的破坏在于：模型 `LayerDefinition` 的 `texHeight` 从 32 变 64，而 UV 是 `v / texHeight` 归一化后乘以**贴图实际高度**采样的 —— 旧包若继续提供 64×32 的图，标准化的 v 会被乘上 32，落在目标行的一半，整张图纵向压缩错位。同时贴图改由数据驱动：新增 `data/minecraft/pig_variant/{cold,temperate,warm}.json`，`texture` 值形如 `minecraft:entity/pig/cold_pig` —— **不带 `textures/`、不带 `.png`**。
4. **马与熊猫渲染器的 enum map → `Map.of` 是纯代码重构，贴图路径字符串逐一不变**（[补丁 :3042-3086](../../../refer/diff/46-47.patch#L3042-L3086) / [:3111-3155](../../../refer/diff/46-47.patch#L3111-L3155)）。7 个马的毛色、7 个熊猫表情路径一字未改 ⇒ **零资源包影响**。
5. **`HorseMarkingLayer` 用 `INVISIBLE_TEXTURE` 取代 `null` 表示「无标记」**（[补丁 :3226-3274](../../../refer/diff/46-47.patch#L3226-L3274)）：`Markings.NONE` 由映射 `null` → 映射 `ResourceLocation.withDefaultNamespace("invisible")`，render 判据从 `resourceLocation != null` 改 `resourceLocation != INVISIBLE_TEXTURE`。4 个 markings 路径不变；这一改动只影响 render state 的表示，旧包无从感知。
6. **`leaf_litter` / `wildflowers` / `cold_pig` / `warm_pig` / `tinted_leaves` 全部是红线 12 的新内容**：2 个 blockstates、2 个 items、16 个 models/block、2 个 models/item、1 个 particles、7 张 block 贴图、2 张实体贴图、1 张物品贴图、12 张粒子贴图。旧包不可能定义过这些 id，一律不补齐、不伪造。
7. **`FallingLeavesParticle` 新增 `TintedLeavesProvider`**（[补丁 :2061](../../../refer/diff/46-47.patch#L2061)），读方块色 tint 生成落叶粒子；`particles/tinted_leaves.json` 是配套新定义。属新内容。
8. **`models/block/template_leaf_litter_1..4` 这类模板模型**是新版内部组织方式，旧包没有 `leaf_litter` 这个方块，也就不会引用它。

---

## 1. 版本与格式跃迁事实（74 个文件全览）

按职责把补丁的 **74** 个文件划分为互斥的 **9 组**（24 + 17 + 7 + 6 + 5 + 5 + 4 + 3 + 3 = 74）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 渲染器 | 24 | `renderer/{GameRenderer, ItemBlockRenderTypes, LevelRenderer, LightTexture, Octree, PostChain, PostChainConfig, PostPass, SectionOcclusionGraph, block/*, chunk/*, debug/*, entity/*}` | **部分有**（猪/马/熊猫，见 §2.1 / §2.3） |
| 界面 | 17 | `gui/**` 与 `screens/**`：`Gui`、`GuiGraphics`、`DebugScreenOverlay`、toasts、`AbstractContainerScreen` 等 | 无 |
| 资源 | 7 | `resources/model/{AtlasSet, BlockModelRotation, BlockStateModelLoader, MissingBlockModel, ModelManager, SimpleBakedModel, WeightedBakedModel}` | 无（模型装配实现） |
| 多人 | 6 | `multiplayer/{ClientAdvancements, ClientCommonPacketListenerImpl, ClientLevel, ClientPacketListener, MultiPlayerGameMode}`、`ReportEnvironment` | 无（版本锚点在此） |
| 客户端 | 5 | `GameNarrator`、`KeyboardHandler`、`Minecraft`、`Options`、`Screenshot` | 无 |
| 模型 | 5 | `model/{AdultAndBabyModelPair(新), ColdPigModel(新), PigModel}`、`model/geom/{LayerDefinitions, ModelLayers}` | **有**（猪，见 §2.1） |
| 播放器 | 4 | `player/{ClientInput, KeyboardInput, LocalPlayer, RemotePlayer}` | 无 |
| 数据 | 3 | `data/models/{BlockModelGenerators, ModelTemplates, TexturedModel}` | 无（生成器侧） |
| 其它 | 3 | `color/block/BlockColors`、`particle/{FallingLeavesParticle, ParticleEngine}` | 无（粒子为新内容） |

### 1.1 两个快照的资产与版本比对

| 项目 | 1.21.4（format 46） | 25w02a（format 47） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `a7e5a6024bfd3cd614625aa05629adf760020304` | `5dc770c10d3769f9f3437a2bd7029b10b9c0d780` |
| 客户端 JAR 大小 | 28335587 B | 28433347 B |
| `version.json` 的 `pack_version` | `resource 46` / `data 61` | `resource 47` / `data 62` |
| JAR 内 `assets/` 条目数 | 9380 | 9421 |
| `assets/` 新增 / 删除 / 变更 | — | **45 / 4 / 4** |
| `textures/entity/pig/pig.png` 尺寸 | **64 × 32** | **64 × 64**（画布高度翻倍，可见像素不变） |

> 关键：**`pig.png` 从 64×32 变 64×64 是画布扩容，不是 UV 布局重排**。把旧图原样贴到 64×64 左上角后与新图**可见像素 0 差异**（241 处差异全部是 `alpha=0` 透明像素的 RGB 残值被清零）。改变的是模型侧 `LayerDefinition` 的 `texHeight`（`createBodyLayer` 从 `(mesh, 64, 32)` 改 `(mesh, 64, 64)`，[补丁 :1382-1401](../../../refer/diff/46-47.patch#L1382-L1401)），而 UV 归一化 `v / texHeight` 会乘以贴图实际高度 ⇒ **旧 64×32 的图会被按半高采样，整张图纵向压缩错位**。迁移只需把画布补到 64×64，内容位置不动。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增（blockstates） | `leaf_litter.json`、`wildflowers.json` | 新方块，红线 12 |
| 新增（items） | `leaf_litter.json`、`wildflowers.json` | 新物品入口，红线 12 |
| 新增（models/block） | 16 项：`creaking_heart_awake(_horizontal)`、`creaking_heart_dormant(_horizontal)`、`leaf_litter_1..4`、`template_leaf_litter_1..4` 等 | 前 4 项属 §2.2 的三态拆分，其余为新内容 |
| 新增（models/item） | `leaf_litter.json`、`wildflowers.json` | 新内容 |
| 新增（particles） | `tinted_leaves.json` | 新内容 |
| 新增（textures/block） | 7 张：`creaking_heart_awake.png`、`creaking_heart_dormant.png`、`creaking_heart_top_awake.png`、`creaking_heart_top_dormant.png`、`leaf_litter.png`、`wildflowers.png`、`wildflowers_stem.png` | 前 4 张见 §2.2，后 3 张为新内容 |
| 新增（textures/entity） | `pig/cold_pig.png`、`pig/warm_pig.png` | 新皮肤变体，红线 12 |
| 新增（textures/item、textures/particle） | `wildflowers.png`；`leaf_0..11.png` | 新内容 |
| 删除（models/block） | `creaking_heart_active.json`、`creaking_heart_active_horizontal.json` | 见 §2.2 |
| 删除（textures/block） | `creaking_heart_active.png`、`creaking_heart_top_active.png` | 见 §2.2 |
| 变更（blockstates） | `creaking_heart.json` | 6 变体 → 9 变体 |
| 变更（textures/entity） | `pig/pig.png` | 64×32 → 64×64 画布扩容（可见像素不变） |
| 变更（lang） | `en_us.json` 等 2 个 | 纯文案 |

---

## 2. 变更分类与红线 12 判定

> **分类口径**：**A 类** = 跨命名空间解析结构变更（codec / 注册表 / 判别器层面，任何命名空间的同名定义都受同一条约束，迁移规则可扫全命名空间）；**B 类** = 原版内容自身的资产或消费者变更（必须钉死 `assets/minecraft/` 精确路径，自定义命名空间不读不改）；**C 类** = 静默失效（旧素材被新路径取代，文件还在但已无消费者，按「无法消费即删」处置）。

### 2.1 B 类：猪贴图画布高度翻倍（钉死 `assets/minecraft/textures/entity/pig/pig.png`，旧 64×32 图会纵向错位）

| 项 | 1.21.4（format 46） | 25w02a（format 47） |
| :--- | :--- | :--- |
| 贴图尺寸 | `textures/entity/pig/pig.png` 64 × 32 | **64 × 64**（可见像素位置不变，新增的下半区留给 `cold_pig`） |
| 贴图来源 | 渲染器硬编码常量 `PIG_LOCATION` | 数据驱动 `data/minecraft/pig_variant/*.json` 的 `texture` 字段 |
| 渲染器模型 | `AgeableMobRenderer<Pig, PigRenderState, PigModel>` | `MobRenderer<...>` + `Map<ModelType, AdultAndBabyModelPair<PigModel>>` |
| 模型层尺寸 | `createSaddleLayer` 用 64×32 | `createBodyLayer` 用 **64×64**（`createSaddleLayer` 仍 64×32） |
| 旧包继续提供 64×32 的 `pig.png` 的后果 | 正常（模型 `texHeight` 也是 32，两者自洽） | **纵向压缩错位**：`texHeight` 变 64 而贴图高 32，标准化的 v 被乘上 32，所有部件落到目标行的一半 |

**判定：B 类（能加载、呈现错误），但可无损自动修复。** 旧包覆盖 `textures/entity/pig/pig.png` 是完全合法的（1.21.4 的渲染器就读这个路径，模型 `texHeight` 也是 32，两者匹配）。25w02a 把模型 `texHeight` 改成 64，而 UV 归一化基数是**模型声明的 texHeight**、采样时乘的是**贴图实际高度**，因此继续提供 64×32 的图会让每个部件只采到目标行的一半，整只猪纵向压扁并读到错误像素。

**为什么这次可以自动迁移**：先把 UV 模型说清楚 —— 模型面的 UV 是**按 `LayerDefinition` 声明的纹理尺寸归一化**的，采样用 `[0,1]` 坐标，所以 PNG 的实际像素分辨率不影响映射位置，**只有宽高比必须与声明空间一致**（详见 [format-55-to-56/texture-bytes-not-format.md §5.3](../format-55-to-56/texture-bytes-not-format.md#53-模型-uv-空间未变字节码实证) 对恶魂 64×32→128×64 的字节码实证）。本边界恰好相反：声明空间从 `64×32` 改成 `64×64`，宽高比变了，因此旧 64×32 图不再匹配；而把同一批像素放进 64×64 画布后，`texOffs` 的 u 除以 64、v 除以 64 再乘回 64 高，**逐像素回到原来的坐标**。与 47→48 的马鞍像素搬移不同，这里**没有任何像素需要重排**。原版自己就是这么做的 —— 把 1.21.4 的 `pig.png` 贴到 64×64 左上角，与 25w02a 的官方图可见像素完全一致（只有透明像素的 RGB 残值被清零，不影响渲染）。所以正确处置是**画布扩容**：读入旧图，新建 64×64 透明画布，把旧内容原样贴在 `(0,0)`，其余保持透明，连同 `.mcmeta` 一并写回。对作者是等价保留，不需要请他重绘。

### 2.2 B 类：`creaking_heart` 布尔 `active` 拆为三态（钉死 `assets/minecraft/` 下的 blockstate / 模型 / 贴图）

| 项 | 1.21.4（format 46） | 25w02a（format 47） |
| :--- | :--- | :--- |
| blockstate 变体键 | `active=false|true` + `axis=x|y|z`（6 条） | `axis=x|y|z` + `creaking_heart_state=awake|dormant|uprooted`（9 条） |
| 模型文件 | `creaking_heart`、`creaking_heart_horizontal`、`creaking_heart_active`、`creaking_heart_active_horizontal` | `creaking_heart`、`creaking_heart_horizontal`、`creaking_heart_awake`、`creaking_heart_awake_horizontal`、`creaking_heart_dormant`、`creaking_heart_dormant_horizontal` |
| 贴图 | `creaking_heart_active.png`、`creaking_heart_top_active.png` | `creaking_heart_awake.png`、`creaking_heart_top_awake.png`、`creaking_heart_dormant.png`、`creaking_heart_top_dormant.png` |
| 语义映射 | `active=true` = 激活（有心跳） | `awake` 最接近；`dormant` 是无心跳态（旧版无对应）；`uprooted` 复用旧 `creaking_heart` 模型 |

**判定：B 类，可部分精确映射。** `active=true → creaking_heart_state=awake` 是明确的（贴图与模型都有对应新 ID）；`active=false` 在旧版是「未激活」，新版拆出了 `dormant` 与 `uprooted` 两个不同状态，**无法从旧信息推断该落到哪一个**，必须告警让人工确认。

### 2.3 零影响：马 / 熊猫的 enum map → `Map.of`

| 类 | 改动 | 贴图路径 |
| :--- | :--- | :--- |
| `HorseRenderer` | `Util.make(Maps.newEnumMap(Variant.class), enumMap -> {...})` → `Maps.newEnumMap(Map.of(...))` | 7 个毛色（`horse_white/creamy/chestnut/brown/black/gray/darkbrown`）**逐一不变** |
| `PandaRenderer` | `TEXTURES` 同样从 `Util.make` 改 `Map.of` | 7 个表情（`panda/lazy_panda/worried_panda/playful_panda/brown_panda/weak_panda/aggressive_panda`）**逐一不变** |
| `HorseMarkingLayer` | `null` 表示无标记 → `INVISIBLE_TEXTURE` | 4 个 markings **逐一不变** |

**判定：零影响，pass-through 即完整实现。** 三者都只是把匿名类初始化换成 `Map.of`，路径字符串一个字节没动；`HorseMarkingLayer` 的 `invisible` 是渲染器内部 sentinel，旧包根本不会引用它。

### 2.4 纯新增（红线 12，不迁移）

| 新增内容 | 位置 | 为什么旧包不需要 |
| :--- | :--- | :--- |
| `leaf_litter` 方块与物品（blockstates / items / models / textures） | 资产差分 | 全新方块，旧包不可能定义 |
| `wildflowers` 方块与物品 | 资产差分 | 同上 |
| `cold_pig` / `warm_pig` 实体贴图与 `pig_variant` 数据 | 资产差分 + `data/minecraft/pig_variant/*` | 新皮肤变体机制 |
| `particles/tinted_leaves.json` 与 `leaf_0..11.png` | 资产差分 + [补丁 :2061](../../../refer/diff/46-47.patch#L2061) | 新粒子 |
| `creaking_heart_dormant` 的模型与贴图 | 资产差分 | 新状态，旧版无对应 |
| `AdultAndBabyModelPair`、`ColdPigModel` | [补丁 :1335](../../../refer/diff/46-47.patch#L1335) / [:1347](../../../refer/diff/46-47.patch#L1347) | 纯代码类 |

### 2.5 B 类：失去消费者的旧资产

| 旧资产 | 为什么失去消费者 | 处置 |
| :--- | :--- | :--- |
| `models/block/creaking_heart_active.json`、`creaking_heart_active_horizontal.json` | 变体键从 `active` 改成 `creaking_heart_state`，已无 `active=true` 变体引用它们 | 迁移到 `_awake` 同名（见 §4） |
| `textures/block/creaking_heart_active.png`、`creaking_heart_top_active.png` | 同上，模型迁走后不再被引用 | 迁移到 `_awake` 同名 |

**判定：B 类，但可镜像迁移**（不是必须删除）。这与 47→48 的鞍具贴图不同 —— 后者是**结构性搬移 + UV 拆解**，前者只是**改名**，像素内容完全等价，所以应当搬而不是删。

---

## 3. 子文档索引

本边界没有需要单独展开的子主题，全部内容收在本文件的 §1 与 §2：变更面只有一处资源包可见语义，其余文件为引擎重构或新内容，逐条判定已在 §2 的表格里给出。

## 4. 迁移实现对比与结论

| 变更项 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `creaking_heart` 的 `active` → `creaking_heart_state` | 是（B 类改名 + 状态拆分） | [IntermediatePackUpgrades.java:127-130](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L127-L130) 的 `case 47` → [`migrateCreakingHeart`:537-563](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L537-L563)：贴图 `block/creaking_heart_active` → `block/creaking_heart_awake`、`block/creaking_heart_top_active` → `block/creaking_heart_top_awake`；模型 `block/creaking_heart_active` → `block/creaking_heart_awake`、`block/creaking_heart_active_horizontal` → `block/creaking_heart_awake_horizontal`；再 `rewriteModelReferences`；blockstate 若含 `active=true|false` 则告警 | **已实现**（改名 + 引用重写 + 状态告警） |
| 猪 `pig.png` 画布 64×32 → 64×64（`texHeight` 32→64） | 是（B 类：旧 64×32 图会纵向压缩错位） | 无 | **缺口**（可无损自动修复：画布补到 64×64、内容贴在左上角） |
| 猪贴图改由 `pig_variant/*.json` 驱动 | 否（新机制，旧包无此文件） | — | 正确不处理 |
| 马 / 熊猫 enum map → `Map.of` | 否（路径不变） | — | 零影响，pass-through 即完整 |
| `HorseMarkingLayer` 的 `INVISIBLE_TEXTURE` | 否（内部 sentinel） | — | 零影响，pass-through 即完整 |
| `leaf_litter` / `wildflowers` / `cold_pig` / `warm_pig` / `tinted_leaves` | 否（红线 12） | — | 正确不处理 |
| `creaking_heart_dormant` 新状态 | 否（新内容），但旧 `active=false` 映射需告警 | 已在 `case 47` 告警「cannot infer model for new dormant state」 | 已实现（告警） |
| `resources/model/*` 七件套、`gui/**` 十七件套 | 否 | — | pass-through 正确 |

### 4.1 缺口细节：猪贴图没有处置

`textures/entity/pig/pig.png` 在 1.21.4 是旧包**合法覆盖**的对象，且当时模型 `texHeight` 与图高都是 32，自洽。25w02a 把模型 `texHeight` 改为 64 后：
- 旧包继续提供 64×32 的图 ⇒ UV 归一化分母是 64、采样乘的是 32，所有部件落到**目标行的一半**，整只猪纵向压扁并读到错误像素。
- 旧图在 64×64 画布下的可用区域只剩上半，视觉上缺少下部形体。

当前 `case 47` 只处理 `creaking_heart`，没有触及猪。[MountSaddleUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/MountSaddleUpgrades.java) 已经证明项目能按像素搬运贴图，这里更简单 —— **不需要掩膜、不需要重映射表**，只要扩容画布：

1. 探测 `assets/minecraft/textures/entity/pig/pig.png` 是否存在且**实际像素高度为 32**。
2. 新建 64×64 透明画布，把旧内容原样贴在 `(0,0)`，其余留透明。
3. 写回同名文件（`.mcmeta` 成对处理），并告警说明「画布已从 64×32 扩到 64×64，可见内容未变」。

若旧图高度已是 64（作者已按新格式提供），应**原样保留**、不重复扩容 —— 判断依据是实际像素高度，不是文件是否存在。

---

## 5. 观察项

1. **`pig.png` 是「同名同路径、画布尺寸变而内容不变」的案例**：只看 `assets` 差分里的「64×32 → 64×64」很容易误判成 UV 重排，从而得出「无法自动迁移」的错误结论。**必须做逐像素比对**：把旧图贴到新画布左上角再比，才能区分「扩容」（0 可见差异，可自动修）与「重排」（大量差异，只能告警）。本项目现有的 `pngdim.py` / `chkpng.py` 正是为此准备的。
2. **`creaking_heart` 的三态拆分证明「布尔拆枚举」是本系列反复出现的模式**（更早的 52 也有类似），迁移规则应当抽出可复用的「布尔→枚举键改名」骨架，而不是每个方块写一遍。
3. **`template_leaf_litter_1..4` 之类的模板模型是新版内部组织**：它们出现在 `models/block` 下但不是可被旧包引用的公共 id，检查旧包时不应把它们当成「需要迁移的模型」。
4. **`assets` 从 9380 涨到 9421（+45）在本系列里属于中等规模**：45 项新增里有 40 项是新内容，只有 4 个模型 + 4 张贴图与 `creaking_heart` 三态相关 —— 评估迁移工作量时不能按「+45」直接估算。
5. **`FallingLeavesParticle.TintedLeavesProvider` 读的是方块色 tint**，说明新版粒子会消费生物群系着色；若旧包自定义了 `leaf_litter` 一类方块的 tint，迁移时需同步考虑，但本边界旧包不可能有该方块，暂不成立。
