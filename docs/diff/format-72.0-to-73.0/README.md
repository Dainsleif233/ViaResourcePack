# 72.0 → 73.0：图集拆分与 Identifier 大改名

> 证据基准
> - 官方变更记录：[04.md](../../research/resource-pack-versions/04.md) 的「73.0 · 25w45a」段（:193-206）：blocks 图集拆出 items 图集、物品模型纹理必须来自同一图集、方块模型纹理必须来自 blocks、主菜单全景图换新美术。
> - 源码补丁：`refer/diff/72.0-73.0.patch`，23,844 行、527 个文件（521 改 + 4 增 + 2 删）、1412 hunk、+4299/−4330，全部位于 `net/minecraft/client/`。
> - 版本锚：[pack-version-changes.md](../../../refer/pack-version-changes.md):83（`72.0->73.0: 25w44a->25w45a`）与 :202（73.0 = 25w45a）。本补丁没有版本字面量锚点（`ReportEnvironment` 未改）。
> - 未做双端 JAR 资产差分：补丁不含任何 `assets/`、`data/` 文件；资源路径结论来自补丁内字符串字面量全集多重集差分（方法见 [renames-and-internals.md](renames-and-internals.md)）。

## 核心结论

1. 527 个文件全部在 `net/minecraft/client/`，主体是 `ResourceLocation` → `Identifier` 的大改名和配套内部重构，不是资源包格式变化。
2. 唯一的资源包语义变化是图集拆分：`textures/atlas/blocks.png` 拆出 `textures/atlas/items.png`。`textures/item/` 改由 items 图集拼接（无 mipmap），blocks 图集保留 mipmap（`AtlasManager.AtlasConfig` 对 items 传 `false`、对 blocks 传 `true`）。
3. 物品模型的纹理解析改为「先 items、后 blocks」（`ModelManager.BLOCK_OR_ITEM`）；烘焙后一个物品模型的 quad 若跨图集，直接抛 `IllegalStateException("Multiple atlases used in model, ...")`（`BlockModelWrapper.detectRenderType`）。这是旧包最可能的硬失败；quad 来自 items/blocks 之外的图集时还会抛 `IllegalArgumentException`。
4. 方块模型也走 `BLOCK_OR_ITEM`（`BlockModel` 不再固定传 blocks），因此方块模型引用 `textures/item/` 时贴图从 items 图集取，而方块 RenderType 仍绑定 blocks 图集 → 推断为贴图错位（需游戏内验证）。
5. 除僵尸鹦鹉螺贴图常量从代码移出外，没有既有资源路径改名或删除：全景图路径不变（只换美术），`pack.mcmeta`、字体与模型 JSON 字段名、着色器路径、声音事件 ID 都没有变化。
6. 当前 73.0 分支已做真迁移：`ItemModelAtlasUpgrade` 在能证明等价时把混用模型另一侧的贴图复制进目标图集目录并改写引用（平铺模型归 items，带 `elements` 的 3D 模型归 blocks），源缺失、目标冲突或与方块入口共享时才保留原引用并告警。
7. 仍只记录、不告警：items 图集无 mipmap 的观感差异、自定义命名空间（红线 13 不处理）、僵尸鹦鹉螺的数据驱动贴图路径（需 JAR 证据）。

## 1. 版本跃迁与文件分组

72.0（25w44a）→ 73.0（25w45a）。补丁共 527 个文件，全部是客户端 Java 源码。

### 1.1 文件分组

| 包 | 文件数 | 主要内容 | 与资源包的关系 |
| --- | --- | --- | --- |
| `renderer/` | 241 | entity 141、texture 26、item 10、block 9、special 8、blockentity 5、rendertype 4、debug 4、state 3 等 | 图集拆分、鹦鹉螺渲染器、天空与维度效果 |
| `gui/` | 166 | screens 89、components 50、font 11、layouts 4、spectator 3、render 3 等 | 仅内部 API |
| `resources/` | 33 | model 15、sounds 6 等 | `BLOCK_OR_ITEM`、音效实例改名 |
| 其余 | 87 | multiplayer 19、data 15、model 13、particle 7、sounds 5、searchtree 4、telemetry 3、player 2、根级杂项 14，server/quickplay/main/input/color 各 1 | 粒子图层、`IdentifierSearchTree` 等 |

### 1.2 新增与删除的文件

| 类型 | 文件 | 说明 |
| --- | --- | --- |
| 新增 | `client/model/ZombieNautilusCoralModel.java` | 珊瑚鹦鹉螺模型（新内容） |
| 新增 | `client/renderer/entity/ZombieNautilusRenderer.java` | 按数据注册表变体选择模型与贴图 |
| 新增 | `client/renderer/PanoramicScreenshotParameters.java` | 6 行的 `record PanoramicScreenshotParameters(Vector3fc forwardVector)`，全景截图内部参数 |
| 新增 | `client/searchtree/IdentifierSearchTree.java` | `ResourceLocationSearchTree` 的改名产物 |
| 删除 | `client/renderer/DimensionSpecialEffects.java` | 被 `DimensionType.Skybox` + `EnvironmentAttributes` 取代（数据包维度类型，不属资源包） |
| 删除 | `client/searchtree/ResourceLocationSearchTree.java` | 改名后迁到 `IdentifierSearchTree` |

## 2. 变更分类与红线判定

| 变更 | 证据 | 红线 12（只迁移既有内容的定义变更） | 红线 13（增删改挪） | 结论 |
| --- | --- | --- | --- | --- |
| blocks 图集拆出 items 图集 | `TextureAtlas.LOCATION_ITEMS`、`AtlasManager`、`AtlasProvider`、`ModelManager.BLOCK_OR_ITEM` | 旧包既有物品贴图的组织方式变了，属定义变更，必须适配 | 改：纹理解析顺序变化 | 已迁移：复制贴图并改写引用（见 4.1） |
| 物品模型 quad 跨图集 | `BlockModelWrapper.detectRenderType` 抛 `IllegalStateException` | 旧包合法写法在新版硬失败 | 改：无法自动等价时保留并告警 | 已迁移：平铺归 items、3D 归 blocks |
| 方块模型引用 `textures/item/` | `ModelManager` 的 `BLOCK_OR_ITEM` 先查 items；74.0 的 `SimpleModelWrapper` 直接拒绝 | 旧包合法写法语义变化 | 改 | 74.0 节点已由 `BlockModelAtlasUpgrade` 迁移，73 不重复处理（红线 14） |
| 僵尸鹦鹉螺贴图 | 旧常量删除，`ZombieNautilusVariant` 决定路径 | 旧包覆盖静默失效（C 类） | 挪：目标路径不在包内，不能静态推导 | 文档记录；无 JAR 证据前不动作 |
| 主菜单全景图新美术 | `PanoramaRenderer`/`CubeMap` 路径未变 | 美术替换不是定义变更 | - | 不迁移 |
| `ResourceLocation` → `Identifier` 等改名 | 527 个文件的补丁 | 不涉及资源内容 | - | 不迁移 |

## 3. 子文档索引

| 文档 | 覆盖内容 |
| --- | --- |
| [atlas-split.md](atlas-split.md) | 图集拆分的完整机制：新图集注册、blocks 来源变化、`BLOCK_OR_ITEM` 解析、物品模型渲染类型与硬失败、粒子、旧包场景矩阵 |
| [entity-and-panorama.md](entity-and-panorama.md) | 僵尸鹦鹉螺贴图的数据驱动化、全景图新美术、其它实体渲染改动 |
| [renames-and-internals.md](renames-and-internals.md) | `Identifier` 大改名、字符串字面量差分方法、天空与维度渲染、GUI/字体/音效等内部重构 |

## 4. 当前实现对比与完善方案

### 4.1 现状核对

| 项 | 当前实现 | 评价 |
| --- | --- | --- |
| 分派 | [ModernPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java) 的 `else if (major == 73 && minor == 0)` → [ItemModelAtlasUpgrade.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ItemModelAtlasUpgrade.java) | 已接入 |
| 贴图复制 | 混用模型里非目标图集一侧的贴图复制到目标目录，`.png.mcmeta` 动画边车一起复制 | 像素不变 |
| 模型改写 | 改写声明该贴图的模型文件的 `textures` 条目（可能是 parent） | 引用与贴图一起改 |
| 共享保护 | 平铺模型同时被 blockstate 入口可达时保留原引用并告警 | 避免把方块贴图挪进 items |
| 冲突保护 | 目标贴图已存在时不覆盖，保留原引用并告警 | 不覆盖作者资源 |
| 测试 | [ModernFormat73UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat73UpgradeTest.java) 9 用例 | 通过 |

`ItemModelAtlasUpgrade` 的实际行为：

- 扫描 `assets/<ns>/items/*.json` 里任意层级的 `model` 引用（含 composite 的子模型），以及 `blockstates/*.json` 的模型入口；
- 对每个物品模型沿 parent 链最多 8 层收集有效 `textures`（生成模型只取 `layer*`，带 `elements` 的模型取全部键）；
- 只有同一条链里同时出现 items 侧（`item/`）与 blocks 侧（`block/`、`entity/`）时才动手；
- 平铺模型统一到 items（72.0 的物品渲染类型），带 `elements` 的 3D 模型统一到 blocks（方块物品的渲染类型）；
- 成功时静默；失败时告警并说明原因（源贴图不存在、目标已存在、与方块入口共享）。

| 仍存在的缺口 | 影响 | 依据 |
| --- | --- | --- |
| items 图集无 mipmap | 高清物品贴图观感变化，无迁移手段 | `AtlasConfig(..., false)` |
| 无法分类的贴图目录 | 例如 `particle/`：图集归属不能从补丁证明，保持原样 | `SpriteGetter` 只证明 items/blocks |
| 自定义命名空间 | 按红线 13 不处理 | AGENTS.md 红线 13 |
| 僵尸鹦鹉螺旧贴图 | 新路径由数据注册表决定，无法静态推导 | `ZombieNautilusRenderer` |
| 图集 JSON 覆盖 | 作者的 `blocks.json` 是消费者声明，不改也不告警 | `AtlasManager` 按文件读取图集定义 |

### 4.2 完善方案（落地状态）

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 混用物品模型：复制贴图 + 改写引用 | 已实现 | 平铺归 items、3D 归 blocks；失败告警 |
| 自定义 blocks 图集告警 | 已移除 | 图集仍有效，没有发生迁移，不应告警 |
| 方块模型引用 item 贴图 | 已由 74.0 的 `BlockModelAtlasUpgrade` 处理 | 红线 14：73 节点不重复处理；73.0 的实际渲染错位仍待游戏内验证 |
| 僵尸鹦鹉螺贴图映射 | 待证据 | 需要 25w44a/25w45a JAR 里的 variant 数据，确认旧贴图能否映射；确认前不动作 |
| 图集 JSON 改写、自动拆图、改模型 | 不做 | 无法保证等价，且会改作者内容 |
| mipmap 观感 | 不实现 | 只记录 |

### 4.3 证据前置

1. 25w44a/25w45a 双端 JAR 里 `ZombieNautilusVariant` 的 `texturePath` 取值（确认旧贴图是否有可映射的新路径）；
2. 方块模型引用 `textures/item/` 时的实际渲染结果（验证 73.0 的 `BLOCK_OR_ITEM` 与方块 RenderType 是否真的错位）。

## 5. 观察项

- 04.md 说「方块模型的纹理必须来自 blocks」，但 `BlockModel` 现在也走 `BLOCK_OR_ITEM`（先 items 后 blocks）：文档描述的是作者约定，代码并不强制。以代码为准，且方块贴图来自 items 图集时的实际渲染结果需游戏内验证。
- `AtlasIds` 不在补丁的文件列表里：`ITEMS` 常量的定义不在本客户端补丁的改动范围内，本节点只是第一次把它接上 items 图集。
- items 图集不生成 mipmap、blocks 生成，这个不对称只影响观感，不构成格式错误。
- 旧包的 `blocks.json` 若仍把 `item` 目录拼进 blocks，属于重复拼接（浪费显存与加载时间），不是错误。
- 僵尸鹦鹉螺的旧贴图路径已不在客户端代码中，旧包对它的覆盖会静默失效；新路径由数据注册表决定，需 JAR/数据包证据才能给出映射。
