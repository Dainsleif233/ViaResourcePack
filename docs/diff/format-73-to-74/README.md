# Format 73 → 74 源码级变更分析（25w45a → 25w46a）

> 证据基准
> - 版本映射：[pack-version-changes.md](../../../refer/pack-version-changes.md):84（`73.0->74.0: 25w45a->25w46a`）与 :202-203（73.0 = 25w45a、74.0 = 25w46a）。
> - 源码补丁：`refer/diff/73.0-74.0.patch`，5,759 行、110 个文件（110 改 + 0 增 + 0 删）、303 hunk、+1641/−1103，全部位于 `net/minecraft/client/`。补丁没有 `ReportEnvironment` 版本字面量改动，版本边界由双端 JAR 的 `version.json` 确认。
> - 双端快照：25w45a 客户端 JAR sha1 `d9e25f7e65c41e8fa8c69a9f11a6d5132860af64`（31,060,443 B，`pack_version` resource 73.0 / data 93.0，world 4660）→ 25w46a sha1 `b26ec81736baeeb35b4585110ef3b5bf1178c3cf`（31,089,212 B，resource 74.0 / data 93.1，world 4662）。`assets/minecraft` 条目 10,304 → 10,306（新增 2 / 删除 0 / 变更 8）。

## 核心结论

1. 74.0 首发于 25w46a；补丁里没有任何既有资源路径被删除（资产差分删除 0），新增的 2 个文件都是鹦鹉螺 GUI 的新内容。
2. 唯一涉及资源包 JSON Schema 的变化是**放宽与新增**：方块模型元素的 `rotation` 除旧的 `axis`+`angle` 外接受 `x`/`y`/`z` 欧拉角，并取消了旧的绝对值 ≤ 45° 限制；blockstate 的 variant 增加可选 `z` 旋转（缺省 0°）。旧包仍然合法，不需要迁移。
3. 新增运行时守卫：方块模型只要含 blocks 图集以外的精灵，整个模型被拒绝并回退 missing model（日志 warning）；图集装载对跨图集重复精灵打印 warning（「将来会拒绝」）。这是行为变化，不是文件格式变化；模型引用 items 图集的部分可以自动改写（复制贴图并改引用，见 §4.2 P1），其余只能告警。
4. `LiquidBlockRenderer` 不再从水/岩浆方块模型的 `particle` 图标取静止贴图，而是直接使用 `block/water_still`、`block/lava_still` 材质 ⇒ 通过模型 `particle` 定制流体外观的旧做法静默失效；直接覆盖这两张贴图仍然有效。
5. 原版资产侧只有重复注册清理与美术更新：`entity/decorated_pot/decorated_pot_side` 从 blocks 图集移除（它本来就在 decorated_pot 图集里，贴图与消费者都还在），`models/item/decorated_pot.json` 的 `particle` 改为 `block/terracotta`，horse_body/netherite 与鹦鹉螺贴图换美术，语言与 splashes 常规更新。
6. 其余 100 余个文件是渲染与模型烘焙内部重构（`BakedQuad` 改 `Vector3fc` 顶点 + packed UV、`FaceBakery` 重写、`PartCache` interning）、GUI 坐标与按钮重构、新内容（鹦鹉螺界面与实体、音乐 toast 选项）与 Java 清理，不改变资源包定义。
7. 项目现状：`PackFormatHistory` 的 `FORMATS` 含 74，`ModernPackUpgrades` 的 74 分支调用 `BlockModelAtlasUpgrade` 迁移 items 图集引用；其余项 pass-through。按红线 12–14，74.0 没有必须迁移的项，**当前实现即完整**；剩余可选诊断见 §4.2。

## 1. 版本跃迁与文件分组

73.0（25w45a）→ 74.0（25w46a）。110 个文件全部是客户端 Java 源码（补丁不含任何 `assets/`、`data/` 文件）。

| 包 | 文件数 | 主要内容 | 与资源包的关系 |
| --- | --- | --- | --- |
| `renderer/` | 53 | block 12、special 14、blockentity 7、entity 5、item 4、texture 2、rendertype 1、gizmos 1、根级 7（RenderPipelines、RenderTypes、ItemBlockRenderTypes、FaceInfo…） | 模型烘焙、图集、流体与渲染层 |
| `gui/` | 33 | screens 26、components 7 | 坐标局部化、按钮精灵、鹦鹉螺界面、音乐 toast |
| `model/` | 5 | HumanoidModel、SkeletonModel、SpearAnimations、ModelPart、UVPair | 纯内部几何 API |
| `resources/model/` | 4 | AtlasManager、ModelBaker、ModelBakery、ModelManager | 图集重复精灵告警、PartCache |
| 根级 | 4 | Minecraft、MouseHandler、MusicToastDisplayState、Options | 内部清理与选项枚举 |
| `particle/` | 3 | BlockMarker、BreakingItemParticle、TerrainParticle | 按精灵图集选渲染层 |
| `data/` | 2 | AtlasProvider、ItemModelGenerators | 数据生成器 |
| `input/` | 2 | MouseButtonEvent、MouseButtonInfo | 注解 |
| `multiplayer/` | 2 | ClientLevel、ClientPacketListener | 挂载界面与新鹦鹉螺菜单 |
| `player/` | 1 | LocalPlayer | 内部 |
| `server/` | 1 | IntegratedServer | gizmo 收集 |

### 1.1 快照与资产差分

| 项目 | 25w45a（73.0） | 25w46a（74.0） |
| --- | --- | --- |
| 客户端 JAR sha1 | `d9e25f7e65c41e8fa8c69a9f11a6d5132860af64` | `b26ec81736baeeb35b4585110ef3b5bf1178c3cf` |
| JAR 大小 | 31,060,443 B | 31,089,212 B |
| `pack_version` | resource 73.0 / data 93.0 | resource 74.0 / data 93.1 |
| `world_version` | 4660 | 4662 |
| `assets/minecraft` 条目 | 10,304 | 10,306 |

| 差分 | 条目 |
| --- | --- |
| 新增 2 | `textures/gui/container/nautilus.png`、`textures/gui/sprites/container/slot/nautilus_armor_inventory.png` |
| 删除 0 | - |
| 变更 8 | `atlases/blocks.json`、`lang/deprecated.json`、`lang/en_us.json`、`models/item/decorated_pot.json`、`texts/splashes.txt`、`textures/entity/equipment/horse_body/netherite.png`、`textures/entity/nautilus/nautilus.png`、`textures/entity/nautilus/zombie_nautilus.png` |


## 2. 变更分类与红线判定

### 2.1 模型 Schema 放宽（A 类新增，不迁移）

| 变更 | 证据 | 判定 |
| --- | --- | --- |
| `rotation` 接受 `x`/`y`/`z` 欧拉角 | `BlockElement.Deserializer.getRotation`，补丁 :3353-3395 | 纯新增字段；旧的 `axis`+`angle` 仍优先解析 |
| 取消绝对值 ≤ 45° 的限制 | 补丁 :3378-3390（删除 `Mth.abs(f) > 45` 分支） | 旧包中原本非法的模型现在合法；对旧包只有放宽 |
| variant 增加 `z` 旋转 | `Variant.SimpleModelState`，补丁 :4091-4128；`VariantMutator.Z_ROT` :4138 | `z` 缺省 `R0`，旧 blockstate 语义不变 |

### 2.2 运行时守卫与渲染层（B 类行为变化，不可自动迁移）

| 变更 | 证据 | 对旧包的影响 |
| --- | --- | --- |
| 方块模型拒绝非 blocks 图集精灵 | `SimpleModelWrapper.bake`，补丁 :3958-3986 | 73.0 起方块模型纹理解析走 `BLOCK_OR_ITEM`；引用 `item/` 贴图的方块模型从「贴图错位」变成「missing model + 日志 warning」。只能由作者改模型或把贴图放进 `block/` |
| 跨图集重复精灵告警 | `AtlasManager.updateSpriteMaps`，补丁 :5509-5526 | 同一贴图注册进多个图集时打印 warning，并声明将来会拒绝；当前不阻断 |
| 信标渲染层改为 cutout | `ItemBlockRenderTypes`，补丁 :2745-2752（`Blocks.BEACON` 从 `TRANSLUCENT` 移到 `chunkSectionLayer2`） | 信标贴图的半透明像素被硬切；与 78.0 的绊线同理，渲染通道由引擎决定，不可自动迁移 |

### 2.3 消费者变化（B 类，无等价路径）

`LiquidBlockRenderer` 的构造函数改为直接取 `ModelBakery.LAVA_STILL`、`LAVA_FLOW`、`WATER_STILL`、`WATER_FLOW`、`WATER_OVERLAY`（补丁 :2986-3022），`tesselate` 使用固定的 still/flow 精灵（:3024-3033）；`BlockRenderDispatcher` 在资源重载时重建渲染器（:2979-2985）。旧实现是 `blockModelShaper.getBlockModel(Blocks.WATER.defaultBlockState()).particleIcon()`，因此作者可以通过水/岩浆方块模型的 `particle` 定制静止面。74.0 起该路径消失，而覆盖 `textures/block/water_still.png`、`lava_still.png` 仍然有效。

### 2.4 原版资产整理（不涉及旧包定义）

| 变更 | 说明 |
| --- | --- |
| blocks 图集移除 `entity/decorated_pot/decorated_pot_side` | 该贴图同时注册在 `atlases/decorated_pot.json` 的目录源里；25w46a 中文件仍在、仍被 `DecoratedPotRenderer` 引用，属重复注册清理 |
| `models/item/decorated_pot.json` 的 `particle` 改为 `block/terracotta` | 原版模型自身调整；作者覆写自己的模型不受影响 |
| horse_body/netherite、nautilus、zombie_nautilus 贴图 | 原版美术更新，路径与尺寸不变 |
| `lang/en_us.json`、`lang/deprecated.json`、`texts/splashes.txt` | 常规键值更新（en_us 7,737 → 7,747 键，新增 10、改值 1） |

### 2.5 纯 Java 重构与新内容（零影响）

- GUI：`AbstractContainerScreen` 新增 `SLOT_SPRITE = container/slot` 与抽象 `getSlotSpriteLocation()`/`getChestSlotsSpriteLocation()`；`AbstractMountInventoryScreen`、`HorseInventoryScreen` 实现之；新增 `NautilusInventoryScreen`（读 `textures/gui/container/nautilus.png` 与 `container/slot/nautilus_armor_inventory.png`）；`CycleButton` 增加 `SpriteSupplier`，`ImageButton` 构造重载，`NowPlayingToast` 改收字符串，多个界面改用局部坐标变量。
- 选项：`showNowPlayingToast` 布尔项改为 `musicToast` 枚举（`MusicToastDisplayState`: never / pause / pause_and_toast）。
- 模型烘焙：`BakedQuad` 改为 4 个 `Vector3fc` + 4 个 packed UV；`FaceBakery` 重写并结合 `PartCache` interning；`ModelBaker` 增加 `missingBlockModelPart()` 与 `parts()`；`ModelManager.specialBlockModelRenderer()` 直接返回实例。
- 渲染与其它：`RenderPipelines.LINES` 去掉 `withDepthWrite(false)` 并新增 `LINES_TRANSLUCENT`，`SECONDARY_BLOCK_OUTLINE` 加半透明混合；`Minecraft` 的 gizmo 收集提前；`EntityRenderDispatcher`/`ItemInHandRenderer` 去掉 `ItemRenderer` 依赖；`ClientPacketListener` 用 `handleMountScreenOpen` 取代 `handleHorseScreenOpen`；`LocalPlayer`、`HumanoidModel`、`SkeletonModel`、`SpearAnimations`、`GpuWarnlistManager` 等为内部调整。

## 3. 子文档索引

| 文档 | 覆盖内容 |
| --- | --- |
| [block-model-schema.md](block-model-schema.md) | 方块模型 `rotation` 的欧拉角形式、`BlockElementRotation` 的 `RotationValue` 与 `rescale` 推导、variant `z` 旋转、组合顺序与旧语义等价性 |
| [atlas-and-fluid-rendering.md](atlas-and-fluid-rendering.md) | `SimpleModelWrapper` 的非 blocks 图集拒绝、`AtlasManager` 重复精灵告警、decorated_pot 图集清理、`LiquidBlockRenderer` 硬编码 still 贴图、信标渲染层 |
| [gui-and-render-refactors.md](gui-and-render-refactors.md) | GUI 坐标/按钮/鹦鹉螺界面、音乐 toast 选项、模型烘焙内部重构、渲染管线与其余 Java 清理 |

## 4. 迁移实现对比与结论

| 变更 | 类型 | 能否自动迁移 | 项目实现 |
| --- | --- | --- | --- |
| 方块模型 `rotation` 欧拉角、取消 45° 限制 | A 类新增/放宽 | 不需要 | pass-through（旧字段仍优先） |
| variant `z` 旋转 | A 类新增 | 不需要 | pass-through（缺省 0°） |
| 非 blocks 图集精灵被拒绝 | B 类行为 | 可（复制贴图到 block/ 并改写引用，需可达性判定） | 已实现（`BlockModelAtlasUpgrade`，case 74） |
| 跨图集重复精灵告警 | B 类行为 | 不可 | pass-through |
| 信标改 cutout | B 类渲染 | 不可 | pass-through |
| 流体静止贴图固定为 `block/water_still`/`lava_still` | B 类消费者 | 不可等价；只能告警或复制作者 `particle` | pass-through；可选诊断 |
| decorated_pot 图集/模型 particle、美术与语言 | 原版资产 | 不需要 | pass-through |

### 4.1 结论

`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java` 的 `FORMATS` 已含 74；`core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java` 的 74 分支调用 `BlockModelAtlasUpgrade`，其余项 pass-through。按红线 12（只迁移既有内容的定义变更）、红线 13（增不处理、无法改就删）与红线 14（只考虑当前节点），74.0 没有必须改写的旧资源：Schema 只放宽、没有路径删除、没有可映射的改名；§4.2 的 P1 只服务于本来就在 73.0 及更早版本渲染错误的模型（item 图集精灵在方块渲染里 UV 错位），不属于「能正常运行」的等价迁移。**当前实现对 74.0 是完整的。**

### 4.2 完善方案（可选，不改变 pass-through 结论）

1. **P1 方块模型的 item 图集引用（已实现：`BlockModelAtlasUpgrade`）**：从 `assets/*/blockstates/**/*.json` 收集可达模型，并排除同时被 `assets/*/items/**/*.json` 可达的模型（否则会改到物品渲染）。对模型 `textures` 中值为 `minecraft:item/<path>` 的条目：若 `textures/item/<path>.png` 存在且 `textures/block/<path>.png` 不存在，复制 PNG 与 `.mcmeta` 到 `textures/block/`，并把引用改为 `minecraft:block/<path>`。目标已存在、源缺失或模型同时服务物品时只告警。26.1 的 `MaterialBaker` 先试 item 图集再试 block 图集，改写后必然落在 block 图集。测试见 `ModernFormat74UpgradeTest`（9 用例）。
2. **P2 流体静止面诊断**：扫描 `models/block/water.json`、`lava.json` 的 `textures.particle`，不等于 `block/water_still`、`block/lava_still` 时告警。不改文件：`particle` 仍是破坏粒子的图标来源，不属于「无消费者」，删掉只会改变粒子而不恢复流体。
3. **P2 跨图集重复精灵诊断**：扫描作者覆写的 `atlases/*.json`，对同一贴图出现在多个图集的情况提示将来的拒绝风险。当前引擎只 warning，可不做。
4. **P2 台账同步**：把 `docs/research/migration-gaps.md` 的 74.0 行从「缺」改为「仅诊断可做」并写明具体机制（当前行写的是 `FluidStateModelSet`，而本补丁的证据是 `LiquidBlockRenderer` 直接取 `ModelBakery` 材质）。

## 5. 观察项

1. 新欧拉角与 variant `z` 在 74.0 原版资产中均未使用：2,390 个方块模型里欧拉旋转 0 处、单轴旋转 267 处；blockstates 中没有 `z` 字段。新能力只对作者开放。
2. `rescale` 的新公式对单轴旋转取「变换后单位轴的最大分量倒数」；在旧的允许范围（绝对值 ≤ 45°）内最大值恒为 `cos`，与旧公式 `1/cos` 完全一致，因此旧包不受影响。
3. `z = R0` 时 `Quadrant.fromXYZAngles` 退化为 `Y∘X`，与旧 `OctahedralGroup.fromXYAngles` 相同（组合顺序在 26.1 的 `com.mojang.math` 库字节码上核对：`fromXYAngles = rotationY.compose(rotationX)`、`fromXYZAngles = rotationZ.compose(rotationY.compose(rotationX))`）。`com.mojang.math` 不随客户端 JAR 分发，无法直接反编译 25w46a 的库版本。
4. 补丁内新增/删除的带斜杠字符串字面量只有 `container/slot`（43 起已有的通用槽位精灵）、`textures/gui/container/nautilus.png`（新界面）与 `pipeline/...` 渲染管线标识；`BELL_RESOURCE_LOCATION` 改名 `BELL_TEXTURE` 但值 `bell/bell_body` 不变。
5. `models/item/decorated_pot.json` 的 `particle` 变化只影响原版模型；作者覆写该模型时以自己的文件为准。
6. `AtlasManager` 的告警明确写着将来会拒绝重复精灵，属于前瞻性提示，不是 74.0 的现状。
