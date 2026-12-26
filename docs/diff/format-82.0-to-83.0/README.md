# Format 82.0 → 83.0：26.1-snapshot-10 → 26.1-snapshot-11

> 证据基准
> - 源码补丁：[refer/diff/82.0-83.0.patch](../../../refer/diff/82.0-83.0.patch)：22631 行、412 个文件（238 改 + 104 新增 + 70 删除）、772 个 hunk、+7858/−6223，全部位于 `net/minecraft/client/`，没有 `assets/` 或 `data/`。
> - 版本锚：[refer/pack-version-changes.md](../../../refer/pack-version-changes.md) 的 `:95`（`82.0->83.0: 26.1-snapshot-10->26.1-snapshot-11`）与 `:214` 的对照表；补丁内没有版本字面量（未改 ReportEnvironment 之类）。
> - 官方资源清单：[docs/research/resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 83.0 段（`:403-445`，标题「物品模型映射」）。
> - 资产差分：26.1-snapshot-10 与 26.1-snapshot-11 客户端 JAR（sha1 `70285c18b62ba311a18842ff54e282b75b88612f` / `632526298395b8483b608e9488d4787bfed9e3f6`，从 piston-meta 下载并校验）的 `assets/` 逐一比对：各 10465 个文件、**零增删路径**，97 个文件内容不同（67 个物品模型 + 2 个语言文件 + 28 张贴图），没有着色器、图集或方块模型变化（§1.2）。

## 核心结论

1. 83.0 对资源包可见的变化集中在**物品模型 JSON**：六种物品模型类型（`model`/`special`/`range_dispatch`/`composite`/`select`/`condition`）新增可选 `transformation` 字段；`special` 的 `bed` 新增**必填** `part`，`banner`/`chest`/`standing_sign`/`hanging_sign` 新增带默认值的字段，`shulker_box` 移除 `orientation`；新增 `bell`、`book` 两种 special 类型。
2. 多个 special 渲染器里硬编码的姿态被搬进原版物品模型 JSON（由数据生成器写出）：shield/trident、conduit、头骨/玩家头、铜傀儡雕像、旗帜、床、潜影盒。**覆盖这些物品模型的旧包必须补 `transformation` 才能保持原样**。
3. 唯一会让旧包**加载失败**的是床：`part` 是 `fieldOf`（无默认值），82.0 的床物品模型在 83.0 无法解码。
4. 站立/悬挂告示牌（standing/hanging sign）的特殊渲染姿态并没有被移除（删除的只是 `getExtents` 里的姿态），`attachment` 又有默认值，因此标志类**不需要迁移**。
5. 方块模型管线也引入了 transformation 管线（`BlockModel` 变成接口、新增 `SpecialBlockModelWrapper`/`BlockStateModelWrapper` 等），但补丁里没有任何新的方块模型 JSON 字段名被解析（`"transformation"` 的 6 次出现全在物品模型），对资源包不可见。
6. 412 个文件里的大部分是内部重构：`resources/model` 拆成 `cuboid`/`geometry`/`sprite`、`renderer/block/model` 重排、GUI 渲染状态化与 `RenderPipelines` 调整、粒子层选择、实体模型盒体微调。没有纹理路径、图集、着色器文件或物品模型以外的 JSON Schema 变化。
7. JAR 资产差分确认（§1.2）：内容变化的物品模型恰好是 67 个（16 旗帜 + 16 床 + 17 潜影盒 + 7 头 + 8 铜傀儡雕像 + conduit + shield + trident），其余是 2 个语言文件与 28 张原版贴图；没有任何资源路径被增删。

## 1 版本跃迁与文件分组

版本：`82.0 = 26.1-snapshot-10` → `83.0 = 26.1-snapshot-11`（[refer/pack-version-changes.md](../../../refer/pack-version-changes.md) `:95`、`:214`）。

补丁 412 个文件全部是客户端源码，没有 `assets/` 或 `data/`：

| 分组 | 数量 | 代表文件 | 资源包语义 |
| --- | --- | --- | --- |
| `renderer/` | 272 | `item/*`（物品模型）、`special/*`（special 渲染器）、`block/model/*`（方块模型重排）、`blockentity/*`、`state/*`、`rendertype/*` | 物品模型字段与 special 姿态；其余为渲染状态化内部重构 |
| `gui/` | 45 | `Gui.java`、`GuiGraphics.java`、`render/GuiRenderer.java`、`render/pip/*`、`render/state/*` | 无（GUI 渲染架构重构，sprite ID 不变） |
| `resources/` | 41 | `model/{ModelManager,ModelBakery,ModelDiscovery,...}`、`model/cuboid/*`、`model/geometry/*`、`model/sprite/*` | 无（包拆分与类型搬移；资源路径不变） |
| `particle/` | 17 | `SingleQuadParticle`、`BreakingItemParticle`、`ParticleEngine`、`ParticleResources` | 无（ITEMS 粒子层选择） |
| `model/` | 14 | `animal/{armadillo,equine,goat,panda}`、`object/book/BookModel`、`object/statue/CopperGolemStatueModel`、`LayerDefinitions` | 盒体微调，无画布尺寸变化 |
| `data/` | 14 | `models/{Block,Item}ModelGenerators`、`models/model/ItemModelUtils`、`AtlasProvider` | 数据生成器；姿态值的权威来源 |
| `color/` | 4 | `BlockTintSource`、`GrassColor` 等 | 无 |
| `multiplayer/` | 1 | `ClientPacketListener` | 无 |
| 根 `client/` | 4 | `Camera`、`FramerateLimiter`、`Minecraft`、`Options` | 无 |

### 1.1 字符串字面量差分

对补丁的所有 `+`/`-` 行做引号字面量多重集差分，与资源包有关的新增/移除只有：

| 字面量 | 旧 → 新 | 位置 |
| --- | --- | --- |
| `transformation` | 0 → 6 | 六种物品模型 codec（`SpecialModelWrapper`、`CompositeModel`、`ConditionalItemModel`、`RangeSelectItemModel`、`SelectItemModel`、`CuboidItemModelWrapper`） |
| `part` | 0 → 1 | `BedSpecialRenderer.Unbaked` |
| `chest_type` | 0 → 1 | `ChestSpecialRenderer.Unbaked` |
| `attachment` | 0 → 2 | `BannerSpecialRenderer.Unbaked`、`HangingSignSpecialRenderer.Unbaked` |
| `attachement` | 0 → 1 | `StandingSignSpecialRenderer.Unbaked`（原版拼写错误，见 §5） |
| `orientation` | 1 → 0 | `ShulkerBoxSpecialRenderer.Unbaked` 移除 |
| `bell`、`book`、`open_angle`、`page1`、`page2` | 新增 | 新的 special 类型与字段 |

其余差异都是内部命名（渲染管线、GPU pass、模型部件名等），没有 `textures/`、`models/`、`items/`、`atlases/`、`shaders/` 路径被改名或删除。

### 1.2 JAR 资产差分

对 26.1-snapshot-10 与 26.1-snapshot-11 客户端 JAR 的 `assets/` 做全量比对（脚本与产物在 gitignored 的 `build/viarp-83-evidence/`）：

- 两边各 10465 个文件，**新增 0、删除 0**（路径集合完全相同）。
- 97 个文件内容不同：

| 类别 | 数量 | 文件 |
| --- | --- | --- |
| 物品模型 | 67 | 16 旗帜（`*_banner`）、16 床（`*_bed`）、17 潜影盒（`shulker_box` + 16 色）、7 头（`creeper_head`、`dragon_head`、`piglin_head`、`player_head`、`skeleton_skull`、`wither_skeleton_skull`、`zombie_head`）、8 铜傀儡雕像（`copper_golem_statue` + exposed/oxidized/weathered + 4 个 waxed）、`conduit`、`shield`、`trident` |
| 语言文件 | 2 | `lang/en_us.json`（大量内部键重命名/删除，含 `selectWorld.backupRequiredTooltip`）、`lang/deprecated.json`（`removed`/`renamed` 列表） |
| 贴图 | 28 | 幼年生物贴图（`dolphin_baby`、`goat_baby`、`hoglin_baby`、`pig_warm_baby`、`snifflet`、7 张 `panda/*_baby`、3 张 `wolf_woods*_baby`、`humanoid_baby/chainmail`）、兔子（`rabbit_{black,brown,caerbannog,gold,salt,toast,white,white_splotched}` 与 4 张 `*_baby`）、`zombie_villager/type/plains` |

- 贴图只是原版美术更新：本节点没有任何 `LayerDefinition` 画布/UV 变化（§1 的 model 分组），旧覆写仍然落在同一 UV 布局上，不迁移也不删除。
- 语言键不参与资源定义，项目一贯不迁移（红线 12：新增键不补；被删的键没有消费者）。
- 变化的物品模型正好是 [special-renderers.md](special-renderers.md) 里姿态被搬移的那些类型；`chest`、`standing_sign`、`hanging_sign`、`decorated_pot`、`bell`、`book` 的物品模型**没有变化**，与「不需要迁移」的结论一致。

## 2 红线判定

| 变化 | 类型 | 判定 |
| --- | --- | --- |
| 六种物品模型类型新增 `transformation`（可选） | 增 | 不处理；但 special 渲染器姿态被移除是「改」，旧包覆写需要补等价变换（见 [special-renderers.md](special-renderers.md)） |
| `bed` 的 `part` 必填 | 改（Schema 收紧） | 必须迁移：旧条目已无法解码 |
| `banner`/`chest`/`standing_sign`/`hanging_sign` 新字段 | 增（有默认值） | 不处理：默认值与旧行为一致 |
| `shulker_box` 移除 `orientation` | 改 | 旧值被静默忽略；应把旧 orientation 的等价姿态写进 `transformation` |
| special 渲染器里的硬编码姿态移除 | 改 | 覆盖该物品模型的旧包需要补 `transformation` |
| 新增 `bell`/`book` special 类型与字段 | 增 | 不处理（红线 12） |
| 包拆分、GUI 渲染重构、BlockModel 接口化、粒子层 | 内部实现 | 无资源包语义 |

## 3 子文档索引

| 子文档 | 内容 |
| --- | --- |
| [item-model-transformation.md](item-model-transformation.md) | `transformation` 字段的语义、组合与应用顺序、六种类型的字段位置、当前实现覆盖情况 |
| [special-renderers.md](special-renderers.md) | 逐种 special 类型的旧硬编码姿态、83.0 的等价 JSON 值、新字段与默认值、迁移配方 |
| [renderer-refactor-and-internals.md](renderer-refactor-and-internals.md) | 非物品模型的改动：包拆分、GUI 渲染、方块模型管线、粒子、实体模型、数据生成器 |

## 4 迁移实现对比与完善方案

### 4.1 落地状态

| 检查项 | 现状 |
| --- | --- |
| 83.0 分支 | 已有：`ModernPackUpgrades.java:98-99` → `SpecialItemTransforms.apply(workspace)` |
| 扫描范围 | `assets/*/items/**/*.json`（正则 `ITEM_DEFINITION`），沿 `model`/`condition`/`select`/`range_dispatch`/`composite` 子树遍历 |
| shield / trident / conduit | 加 `transformation`（scale `(1,-1,-1)`；conduit 另加 translation `(0.5,0.5,0.5)`），仅在无祖先 `transformation` 且节点是 `base`+`type`+`model` 精确形状时；否则告警 |
| bed | 已迁移：单个 bed leaf 改写为 `composite`，head/foot 两个 `special` 叶子带 `part` 与 JAR 实测变换；结构不匹配（有祖先变换、额外字段、非法 base）时补 `part: head` 并告警 |
| banner / head / player_head / copper_golem_statue | 已补 `transformation`（铜傀儡只加 standing，其它姿态原版不加） |
| standing_sign / hanging_sign | 不处理、不告警（姿态只在 `getExtents`，物品模型未变） |
| shulker_box | `orientation` 缺失或 `up` 时写 UP 变换并删字段；其它方向告警并保留字段（无法核实变换） |
| chest / decorated_pot | 不处理（正确：没有姿态变化或默认值兜底） |
| 祖先已有 `transformation` | 静默跳过（不叠加） |
| 测试 | `core/src/test/java/top/syshub/viarp/convert/ModernFormat83And89UpgradeTest.java` 的 83 用例（2 个） |

### 4.2 完善方案（已全部落地，保留原始方案与证据）

| 优先级 | 事项 | 证据与做法 |
| --- | --- | --- |
| P0 | bed：`part` 必填，旧条目加载失败 | 把单个 bed leaf 替换为 `composite`：head leaf（`part: head`，`transformation = BedRenderer.modelTransform(SOUTH)`）+ foot leaf（`part: foot`，`transformation = translate(0,0,-1).compose(head)`）。数值来自 83.0 的 `BlockModelGenerators.createBed`（补丁 `:1213-1217`）。不能安全替换结构时至少补 `part: head` 并告警（半张床但可加载） |
| P1 | standing_sign / hanging_sign 的告警是误报 | 渲染姿态没有被移除（删的只是 `getExtents`），`attachment` 默认值保持旧行为 ⇒ 不告警、不改 |
| P1 | shulker_box：旧 `orientation` 被忽略 | 有 `orientation` 时写 `ShulkerBoxRenderer.modelTransform(orientation)`，没有时写 `modelTransform(UP)`（默认值）。UP 可分解为 translation `(0.5,1.4995,0.5)` + scale `(0.9995,-0.9995,-0.9995)` |
| P1 | head / player_head / skull | `SKULL_TRANSFORM` = translation `(0.5,0,0.5)` + left_rotation `rotationX(π)`（补丁 `:932-934`） |
| P1 | copper_golem_statue | translation `(0.5,1.5,0.5)` + scale `(1,-1,-1)`，只对 STANDING 姿态；原版 `select` 的 sitting/running/star 三个 case 都不加，只有 standing 的 `fallback` 分支加（补丁 `:1171`，JAR 已核实） |
| P1 | banner | `freeTransformations(0)` = translation `(0.5,0,0.5)` + scale `(0.6666667,-0.6666667,-0.6666667)`（补丁 `:1186`、`BannerRenderer.modelTransformation`） |
| 已完成 | 26.1-snapshot-10/11 JAR 复核 | 67 个变化的物品模型与 §4.1/§2 的数值逐一对照；原版 JSON 显式写出全部四个变换字段，迁移可直接照抄形状 |
| P2 | 补齐文档与 migration-gaps 行 | 本文件与 §4.3 |

### 4.3 证据基准

- 等价变换已由 26.1-snapshot-10/11 客户端 JAR 核实，不需要再猜姿态值：床的 head 是 translation `(0.99999994,0.5625,0.99999994)` + left_rotation `(0,-0.70710677,0.70710677,0)`，foot 同旋转、translation z ≈ 0；潜影盒 `up` 是 translation `(0.5,1.4995,0.5)` + left_rotation `(1,0,0,0)` + scale `0.9995`；其余见 [special-renderers.md](special-renderers.md)。
- 若要用 16 数字矩阵写法表达其它潜影盒方向，先核对 `Transformation.EXTENDED_CODEC` 的矩阵约定；简单类型可直接写 TRS 对象。

## 5 观察项

- 05.md 的 83.0 段只写了「物品模型映射」，没有提 bed 的 `part` 必填、shulker 的 `orientation` 移除或字段默认值；这些只能从补丁 codec 得到。
- `Transformation` 在整棵物品模型树上组合：父节点写了 `transformation`，子节点会叠加。当前实现对「祖先已有 transformation」的 shield/trident/conduit 静默跳过。
- `standing_sign` 的字段名在原版里拼错成 `attachement`；手写迁移时写 `attachment` 会被 codec 忽略（默认值恰好仍是 ground，所以不会报错）。
- 原版序列化会写出全部四个字段（单位四元数、scale、translation），即使某字段是恒等值；迁移生成 JSON 时照抄这个形状最稳妥（床的 scale 因浮点误差是 `0.99999994` 而不是 1）。
- `bell`/`book` 是新类型，旧包不可能引用，不要为它们造迁移。
