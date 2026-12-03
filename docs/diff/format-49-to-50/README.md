# Format 49 → 50 源码级变更分析（25w04a → 25w05a）

本文档基于反混淆源码补丁 [refer/diff/49-50.patch](../../../refer/diff/49-50.patch)（**44 个客户端类文件**：40 改 + 4 新增 + 0 删除，共 **1703 行** diff、**93** 个 hunk、**+510 / −253**），结合 `25w04a` / `25w05a` 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量 sha1 比对与逐字节贴图实测，梳理资源包格式从 **Format 49** 跃迁至 **Format 50** 的全部变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `25w04a` → `25w05a` 为锚点确认（[补丁 :795-800](../../../refer/diff/49-50.patch#L795-L800)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 49, data 64}` 与 `{resource 50, data 65}`（`world_version` `4308` → `4310`）。**Format 50 的首发快照就是 25w05a**（[refer/pack-version-changes.txt:46](../../../refer/pack-version-changes.txt#L46)）。*

**核心结论**

1. **本边界真正的资源包语义只有一件事：牛与猪的实体贴图被「数据驱动的变体」接管**。`CowRenderer` 删掉硬编码的 `COW_LOCATION = textures/entity/cow/cow.png`，改为读 `cowRenderState.variant.modelAndTexture().asset().texturePath()`（[补丁 :1628、:1655-1656](../../../refer/diff/49-50.patch#L1628-L1656)）；路径从此来自数据包 `cow_variant/*.json` 的 `asset_id`，而不是 Java 常量。
2. **猪是纯改名，牛不是**。`textures/entity/pig/pig.png`（64×64）与新的 `textures/entity/pig/temperate_pig.png` **sha1 完全相同**（`e1020c127b9d`）⇒ 旧包覆写只要改路径就等价；`textures/entity/cow/cow.png`（64×32，`d6b7cc069f2e`）与新的 `temperate_cow.png`（64×64，`c548f8874216`）**不同**，且 `CowModel.createBodyLayer()` 的 `LayerDefinition.create(meshDefinition, 64, 32)` 改成 `64, 64`、头部新增 `texOffs(0, 32)` 的方块、腿改用 `mirror()` builder（[补丁 :1642-1700](../../../refer/diff/49-50.patch#L1642-L1700)）⇒ **旧牛图直接改名会 UV 错位**。
3. **两只哞菇跟着牛一起变**：`brown_mooshroom.png` / `red_mooshroom.png` 从 64×32 变 64×64（`4a7cc18727` → `1cf458fe9e`），同属「旧图不能直接顶替」的一类。
4. **新增内容不迁移**：`bush`、`firefly_bush` 两个方块及其 blockstate / item 定义 / 模型 / 贴图 / 粒子（`firefly`）全部是 25w05a 新加，按红线 12 一律不补齐、不伪造。
5. **24 个 `renderer/blockentity/*` 文件的改动是纯 Java 侧重构**（渲染状态提取、`ModelLayers` 常量），不触碰任何 `assets/` 路径或 JSON 字段。
6. **项目侧没有 50 分支**：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64-L162) 的 `switch` 无 `case 50`，走 `default` 空操作；`temperate`、`entity/cow`、`entity/chicken` 在 `src/main/java` 全库 0 命中。**这是本批四条边界里唯一有实质缺口的一条。**

---

## 1. 版本与格式跃迁事实（44 个文件全览）

按职责把补丁的 **44** 个文件划分为互斥的 **6 组**（`24 + 5 + 3 + 3 + 6 + 3 = 44`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 方块实体渲染器 | 24 | `renderer/blockentity/**`：`BlockEntityRenderer` 接口改 `extractRenderState`，`BlockEntityRenderDispatcher` 与 22 个具体渲染器跟改 | 无（纯 Java 侧渲染状态重构） |
| 模型与层定义 | 5 | `model/CowModel`（几何改 64×64 + 头部件 + `mirror` 腿）、新增 `ColdCowModel` / `WarmCowModel`、`model/geom/{LayerDefinitions,ModelLayers}` | **有**（牛 UV 布局变化，见 §2.3） |
| 实体渲染器 | 3 | `renderer/entity/CowRenderer`、`renderer/entity/state/CowRenderState`（新增）、`renderer/entity/ZombifiedPiglinRenderer` | **有**（贴图路径来源改写，见 §2.1） |
| 数据包与网络 | 3 | `multiplayer/{ClientLevel,ClientPacketListener,chat/report/ReportEnvironment}` | 无 |
| 玩家 / 粒子 / 颜色 / 数据生成 | 6 | `player/LocalPlayer`、`particle/{FireflyParticle（新增）,ParticleEngine}`、`color/block/BlockColors`、`data/models/BlockModelGenerators`、`renderer/ItemBlockRenderTypes` | 无（新增方块注册，属新内容） |
| 屏幕 | 3 | `gui/screens/inventory/{HorseInventoryScreen,TestInstanceBlockEditScreen}`、`gui/screens/worldselection/OptimizeWorldScreen` | 无 |

> 注意：本补丁只覆盖 `net/minecraft/client/**`。**数据包侧**（`*_variant/*.json` 的 `asset_id`）不在补丁内，但对资源包的影响恰恰由它决定——本文的判定以 JAR 内 `data/minecraft/{cow,pig}_variant/*.json` 的实测为准。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w04a（format 49） | 25w05a（format 50） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `6102118fc64fba5ac798225e1c3618c005e01a51` | `5bc08371cd4da86bcd5afd12bea91c890a3c63bb` |
| 客户端 JAR 大小 | 28606348 B | 28652475 B |
| `version.json` 的 `pack_version` | `resource 49` / `data 64`（`world_version` 4308） | `resource 50` / `data 65`（`world_version` 4310） |
| JAR 内 `assets/` 条目数 | 9442 | 9459 |
| `assets/` 新增 / 删除 / 变更 | — | **+19 / −2 / 改 3** |
| `textures/entity/` 下的牛猪图 | `cow/cow.png`、`pig/pig.png` | 新增 `cow/{cold,temperate,warm}_cow.png`、`pig/temperate_pig.png`；删 `cow/cow.png`、`pig/pig.png` |
| 新方块 | — | `bush`、`firefly_bush` |

> 关键：−2 的两张图不是「原版不再需要贴图」，而是**换了名字与目录**（`cow/cow.png` → `cow/temperate_cow.png`、`pig/pig.png` → `pig/temperate_pig.png`）。判断旧包能不能救，取决于新旧两张图**字节是否相同**——猪相同、牛不同，这就是本边界唯一需要分情况处理的地方。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 19 | `blockstates/{bush,firefly_bush}.json`、`items/{bush,firefly_bush}.json`、`models/block/*`（2）、`models/item/*`（2）、`particles/firefly.json`、`textures/block/{bush,firefly_bush,firefly_bush_emissive}.png` + `.mcmeta`、`textures/entity/cow/{cold,temperate,warm}_cow.png`、`textures/entity/pig/temperate_pig.png`、`textures/item/firefly_bush.png`、`textures/particle/firefly.png` | 新方块与新粒子属新内容（红线 12）；四张变体实体图属**原版内容的重组**（见 §2.2 / §2.3） |
| 删除 2 | `textures/entity/cow/cow.png`、`textures/entity/pig/pig.png` | 被上面的变体图取代；牛图另有尺寸变化 |
| 变更 3 | `lang/en_us.json`、`textures/entity/cow/{brown,red}_mooshroom.png` | 语言纯新增键；两张哞菇图 64×32 → 64×64 |

---

## 2. 变更分类与红线 12 判定

本边界属 **A 类（跨命名空间解析结构变化）** 的部分只有一处：实体贴图路径不再由 Java 常量决定，而由 `data/<ns>/<entity>_variant/*.json` 的 `asset_id` 决定——作者可以通过数据包改它，所以这是「解析结构」而非「固定路径」。其余全是原版把自家贴图换名字换尺寸，属 **B 类**，必须钉死 `assets/minecraft/` 精确路径。

### 2.1 A 类：实体贴图路径改由变体数据决定

| 层 | 25w04a（format 49） | 25w05a（format 50） |
| :--- | :--- | :--- |
| 渲染器 | `private static final ResourceLocation COW_LOCATION = ResourceLocation.withDefaultNamespace("textures/entity/cow/cow.png");` 加 `getTextureLocation(...) { return COW_LOCATION; }` | 常量删除；改为 `return cowRenderState.variant == null ? MissingTextureAtlasSprite.getLocation() : cowRenderState.variant.modelAndTexture().asset().texturePath();` |
| 渲染状态 | 复用 `LivingEntityRenderState` | 新增 `CowRenderState`，`extractRenderState` 里写 `cowRenderState.variant = cow.getVariant().value();` |
| 数据源 | 无（纯 Java 常量） | `data/minecraft/cow_variant/{cold,temperate,warm}.json` 的 `asset_id` 字段 |
| 猪 | 早就在用变体（`pig_variant` 自 1.21.5 起） | `pig_variant/temperate.json` 的 `asset_id` 从 `minecraft:entity/pig/pig` 改为 `minecraft:entity/pig/temperate_pig` |

**判定：路径由数据决定，但作者实际只覆写贴图文件。** 对资源包而言可观测的事实是「文件路径变了」：`textures/entity/cow/cow.png` 在 25w05a 已无任何消费者（全 JAR class 常量池 0 命中），`textures/entity/pig/pig.png` 同理。所以处置必须落在路径搬迁上，而不是去改数据包。

### 2.2 B 类（可做）：猪的贴图纯改名

| 项 | 结论 |
| :--- | :--- |
| 旧路径 | `assets/minecraft/textures/entity/pig/pig.png`（64×64，sha1 `e1020c127b9d`，565 B） |
| 新路径 | `assets/minecraft/textures/entity/pig/temperate_pig.png`（64×64，**同 sha1**、同字节数） |
| 判定 | **纯改名，字节完全相同，可直接搬迁（可做）** |

### 2.3 B 类（缺口）：牛的贴图换了尺寸与 UV 布局

| 项 | 25w04a | 25w05a |
| :--- | :--- | :--- |
| 文件 | `textures/entity/cow/cow.png` | `textures/entity/cow/temperate_cow.png` |
| 尺寸 | 64×32 | **64×64** |
| sha1 / 字节数 | `d6b7cc069f2e` / 866 B | `c548f8874216` / 934 B |
| 模型 | `LayerDefinition.create(meshDefinition, 64, 32)` | `LayerDefinition.create(meshDefinition, 64, 64)` |
| 几何 | 头 6 个 box，四条腿复用一个 `CubeListBuilder` | 头新增 `texOffs(0, 32)` 的 `addBox(-3.0F, 0.99F, -7.0F, 6.0F, 3.0F, 2.0F)`；前腿改用独立的 `mirror()` builder |

像素实测：旧图不透明像素 1634 个；把它放到新图左上 64×32 区域后，有 **343 个像素颜色不同**；新图下半 64×32 只有 72 个不透明像素（新增的面部细节）。

**判定：缺口。** 直接把 `cow.png` 改名成 `temperate_cow.png` 会让牛的下半张图全透明（腿与角的 UV 落到空白区），而保留原名则完全没有消费者（渲染器已不再读它）。两者都是错的，**所以正确处置是保留原文件并明确告知无法自动等价**，而不是删掉或硬搬。哞菇两张图同理（`4a7cc18727` → `1cf458fe9e`，64×32 → 64×64）。

### 2.4 零影响与红线 12：新增内容不迁移

| 变化 | 位置 | 判定 |
| :--- | :--- | :--- |
| `bush` 方块（blockstate / item / model / `textures/block/bush.png` / `textures/item/bush.png`） | 25w05a 新增 | **新内容，不迁移**（红线 12） |
| `firefly_bush` 方块加 `firefly_bush_emissive.png` 加 `particles/firefly.json` 加 `FireflyParticle.java` | 25w05a 新增 | **新内容，不迁移**（红线 12） |
| `BlockColors` 给 `BUSH` 注册草色 | [补丁 :49-56](../../../refer/diff/49-50.patch#L49-L56) | 无资源包语义 |
| `ItemBlockRenderTypes` 给 `BUSH` / `FIREFLY_BUSH` 注册 `cutout` | [补丁 :67-70](../../../refer/diff/49-50.patch#L67-L70) | 无资源包语义 |
| `BlockModelGenerators` 新增 `createCrossBlock(BUSH)` / `createCrossBlock(FIREFLY_BUSH)` | [补丁 :4840-4843](../../../refer/diff/49-50.patch#L30-L31) | 数据生成侧，只产出新方块的模型 |
| 24 个 `renderer/blockentity/*` 重构 | 见 §1 分组表 | 无 `assets/` 路径或字段变化 |
| `lang/en_us.json` | 7109 → 7119 键（+10 / −0 / 改 0） | 纯新增键，无删改 |

---

## 3. 子文档索引

本边界不建子文档：资源语义集中在 §2.1–§2.3 三节，篇幅不足以分叉。

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `textures/entity/pig/pig.png` → `pig/temperate_pig.png` | 是（B 类，字节相同） | 无 | **缺口**：旧包覆写留在旧路径，25w05a 起 0 个消费者，猪退回原版默认皮，作者画的猪皮看不见了 |
| `textures/entity/cow/cow.png` → `cow/temperate_cow.png` | 是，但**不能自动等价** | 无 | **缺口（不宜自动处理）**：尺寸 64×32 → 64×64 且 UV 布局重排，只改名会得到半张透明的牛，只能保留并告知 |
| `brown/red_mooshroom.png` 64×32 → 64×64 | 同上 | 无 | **缺口（不宜自动处理）**：同型尺寸变化 |
| 实体贴图路径改由 `*_variant` 的 `asset_id` 决定 | 否（数据驱动，非文件格式） | — | **pass-through 即完整** |
| `bush` / `firefly_bush` / `firefly` 粒子 | 否（新内容） | — | 红线 12：不补齐、不伪造 |
| 24 个 blockentity 渲染器重构 | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64-L162) 的 `switch` **没有 `case 50`**，50 边界整体走 `default` 空操作；该文件 `:131-137` 的 `case 48` 只做马鞍贴图搬迁与 `MountSaddleUpgrades`，与本边界无关。

测试：`src/test/java/top/syshub/viarp/convert/` 下共 30 个测试类，**没有 `IntermediateFormat50UpgradeTest`**。若补 §4 第一行（猪的纯改名），必须同步新建该测试类，断言 `textures/entity/pig/pig.png` 被搬到 `pig/temperate_pig.png` 且**字节不变**。

全部处置只碰 `assets/minecraft/`：`textures/entity/pig/pig.png`、`textures/entity/cow/cow.png`、`textures/entity/cow/{brown,red}_mooshroom.png` 是四个钉死路径。作者自定义命名空间下若有同名贴图（如 `assets/mypack/textures/entity/pig/pig.png`），**不构成覆写、没有消费者**，不在迁移范围内。

### 4.1 为什么猪可做、牛不可做

两条判据必须**同时**满足才能自动搬迁：

1. **新路径有消费者**：`pig_variant/temperate.json` 的 `asset_id` 在 25w05a 已改成 `minecraft:entity/pig/temperate_pig`，而 `cow_variant/temperate.json` 从诞生起就是 `temperate_cow`——两者都成立。
2. **几何契约不变**：猪的 `PigModel` 仍按 `64, 64` 建层、UV 一格未动，新旧两图逐字节相同；牛的 `CowModel` 从 `64, 32` 改到 `64, 64` 并重排了头部与腿的 UV，旧图放进去必错位。

所以「可做」不等于「路径能对上」，而是「路径能对上 **且** 图能直接用」。只按前者写规则，会把猪救回来、把牛弄坏。

---

## 5. 观察项

1. **「贴图被删除」不等于「贴图不再需要」**：本边界 −2 的两张图都换了名字继续用。判断旧包命运要看新名字下那张图的字节是否与旧的一致，只看增删数量会得出「牛猪皮肤全废弃」的错误结论。
2. **数据驱动化会把路径常量变成数据字段，但作者面对的仍是文件路径**：`asset_id` 是可被数据包覆盖的 A 类结构，可对资源包作者而言实际现象只有「文件路径变了」。文档必须把这两层分开写，否则会误导成「要改数据包」。
3. **同一边界内可做与不可做并存是常态**：猪（纯改名）与牛（尺寸加 UV 重排）在同一个快照发生、同属 B 类，却一个是安全改名、一个必须保留。**规则粒度要细到单个实体，不能按边界一律处理。**
4. **`MissingTextureAtlasSprite.getLocation()` 是新兜底**：`variant == null` 时返回缺失贴图而不是崩溃，这降低了「作者什么都没做」的后果，但也意味着旧包覆写失效是**静默**的（看到黑白格而不是报错），这正是它值得写进缺口的理由。
