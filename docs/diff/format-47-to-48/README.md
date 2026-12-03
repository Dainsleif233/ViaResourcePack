# Format 47 → 48 源码级变更分析（25w02a → 25w03a）

本文档基于反混淆源码补丁 [refer/diff/47-48.patch](../../../refer/diff/47-48.patch)（**57 个客户端类文件**：8 新增 + 45 修改 + 4 删除；共 **3175 行** diff、**110** 个 hunk、**+1378 / −710**），结合 25w02a / 25w03a 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量比对、逐像素与逐字节核对，梳理资源包格式从 **Format 47**（25w02a）跃迁至 **Format 48**（25w03a 起）的变化。

*版本锚点：[47-48.patch:1677-1678](../../../refer/diff/47-48.patch#L1677-L1678) 的 `ReportEnvironment` 中 `stringBuilder.append("25w02a")` → `stringBuilder.append("25w03a")`。*

**核心结论**

1. **本边界的核心事件是「鞍具贴图从实体图迁到装备资产」**：`textures/entity/pig/pig_saddle.png` 与 `textures/entity/strider/strider_saddle.png` 被删除，改为 8 套 `textures/entity/equipment/<mob>_saddle/saddle.png`，并由新增的 `assets/minecraft/equipment/saddle.json` 定义驱动。旧包覆盖那两张旧路径的贴图**在新版完全不被读取**。
2. **渲染层从 `SaddleLayer` 换成 `SimpleEquipmentLayer`**（[补丁 :2648 删](../../../refer/diff/47-48.patch#L2648) / [:2691 增](../../../refer/diff/47-48.patch#L2691)）：后者不再持贴图路径，而是读 `itemStack.get(DataComponents.EQUIPPABLE)` 的 `assetId` 去查装备资产。**贴图路径从此完全由数据决定**，没有任何硬编码。
3. **`EquipmentClientInfo.LayerType` 一次新增 8 个枚举值**（[补丁 :3155-3175](../../../refer/diff/47-48.patch#L3164-L3171)）：`PIG_SADDLE("pig_saddle")`、`STRIDER_SADDLE`、`CAMEL_SADDLE`、`HORSE_SADDLE`、`DONKEY_SADDLE`、`MULE_SADDLE`、`ZOMBIE_HORSE_SADDLE`、`SKELETON_HORSE_SADDLE`。层名即目录名。
4. **`EquipmentAssetProvider` 为这 8 层注册同一个 `Layer`**（[补丁 :72-96](../../../refer/diff/47-48.patch#L72-L96)）：`new Layer(ResourceLocation.withDefaultNamespace("saddle"))`，对应 `assets/minecraft/equipment/saddle.json` 里每层 `{"texture":"minecraft:saddle"}`，最终解析为 `textures/entity/equipment/<layer>/saddle.png`。
5. **旧贴图与新贴图的等价性是逐像素验证过的，但不是同一份 UV**：`pig_saddle.png`(64×32) 贴到 64×64 左上角与 `equipment/pig_saddle/saddle.png` **逐像素完全相同**；`strider_saddle.png` 与新图 **逐字节相同**。也就是说**猪的旧鞍图仍可无损复用，只是画布要扩到 64×64 且内容留在左上**。
6. **12 张马/驴/骡/骆驼/骷髅马/僵尸马实体贴图只把马鞍 UV 区打透明，没有任何像素重绘**：按 `EquineSaddleModel` 的 5 个部件掩膜 (26,0,10,9,9) / (29,5,1,2,2) / (32,2,0,3,16) / (1,1,6,5,6) / (19,0,4,5,2) 展开实测，`horse_white.png` 掩膜内 244 个不透明像素在 25w03a **全部变透明**（244/244，`donkey` / `mule` 同为 244/244，`camel` 948/948）；掩膜外**双端不透明且颜色不同 = 0**，即原版没有重绘任何一个像素。这意味着**旧马图里画在鞍位上的像素现在被独立模型读取，必须提取到 `equipment/horse_saddle/saddle.png`**。
7. **`test_block` / `test_instance_block` 是 25w03a 首次出现的新方块，且不是「只在开发版存在」**：实测 1.21.4 与 25w02a 均为 0 个文件，25w03a 首次出现 10 + 4 个文件，且 **1.21.5-pre1 / 1.21.5 / 1.21.6-pre1 / 1.21.7-rc2 仍然存在**（lang 键 `block.minecraft.test_block = Test Block` 也在）。⇒ 它们是**正式版保留的测试方块**，但对旧包而言仍是「新版新增内容」，红线 12 不迁移。
8. **`minecraft:component` 是新增的 `select` 属性**（[补丁 :3020](../../../refer/diff/47-48.patch#L3020)），按数据组件值分派；`transient` 组件被显式拒绝（`"Component can't be serialized"`）。纯新增，不迁移。

---

## 1. 版本与格式跃迁事实（57 个文件全览）

按职责把补丁的 **57** 个文件划分为互斥的 **7 组**（31 + 14 + 5 + 3 + 2 + 1 + 1 = 57）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 渲染器 | 31 | `renderer/entity/**`（骆驼/驴/马/猪/炽足兽/亡灵马 + `layers/*` + `state/*`）、`blockentity/*` 三件套、`HorseInventoryScreen` 等 | **有**（鞍具，见 §2.1 / §2.2） |
| 模型 | 14 | `model/{AbstractEquineModel, CamelModel, CamelSaddleModel(新), DonkeyModel, EquineSaddleModel(新), PigModel, PolarBearModel, geom/*}` | **有**（马鞍几何搬走） |
| 界面 | 5 | `gui/**`、`TestBlockEditScreen(新)`、`TestInstanceBlockEditScreen(新)`、`CreateWorldScreen` | 无 |
| 多人 | 3 | `multiplayer/{ClientLevel, ClientPacketListener}`、`ReportEnvironment` | 无（版本锚点） |
| 数据生成 | 2 | `data/models/BlockModelGenerators`、`EquipmentAssetProvider` | **有**（装备资产定义，见 §2.1） |
| 播放器 | 1 | `player/LocalPlayer` | 无 |
| 资源 | 1 | `resources/model/EquipmentClientInfo` | **有**（LayerType 新增 8 项） |

### 1.1 两个快照的资产与版本比对

| 项目 | 25w02a（format 47） | 25w03a（format 48） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `5dc770c10d3769f9f3437a2bd7029b10b9c0d780` | `9acca901e3564a91250b941cd2c55a55d0b71bca` |
| 客户端 JAR 大小 | 28433347 B | 28534222 B |
| `version.json` 的 `pack_version` | `resource 47` / `data 62` | `resource 48` / `data 63` |
| JAR 内 `assets/` 条目数 | 9421 | 9442 |
| `assets/` 新增 / 删除 / 变更 | — | **23 / 2 / 13** |
| `textures/entity/` 下的鞍具贴图 | 2 张（`pig/pig_saddle.png`、`strider/strider_saddle.png`） | 8 张 `equipment/<mob>_saddle/saddle.png` |

> 关键：**25w03a 之前 `assets/minecraft/equipment/` 已经存在**（24w45a 起有 26 个条目，从 `models/equipment/` 搬来）。所以本边界不是「装备资产目录的引入点」，而是在既有目录里新增 `saddle.json` 并扩 `LayerType`。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增（equipment） | `assets/minecraft/equipment/saddle.json` | 8 层定义，见 §2.1 |
| 新增（textures/entity） | 8 张 `equipment/{camel,donkey,horse,mule,pig,skeleton_horse,strider,zombie_horse}_saddle/saddle.png` | 见 §2.1（camel 128×128、strider 64×128、其余 64×64） |
| 删除（textures/entity） | `pig/pig_saddle.png`、`strider/strider_saddle.png` | 失去消费者的旧路径，见 §2.2 |
| 新增（blockstates / items / models/block / textures/block） | `test_block` 与 `test_instance_block` 各 10 + 4 个文件 | 新方块，红线 12 |
| 变更（textures/entity） | 12 张：`camel.png`、`donkey.png`、`mule.png`、`horse_{black,brown,chestnut,creamy,darkbrown,gray,skeleton,white,zombie}.png` | 仅马鞍 UV 区打透明，无重绘，见 §2.3 |
| 变更（lang） | `en_us.json` | 纯文案 |

---

## 2. 变更分类与红线 12 判定

> **分类口径**：**A 类** = 跨命名空间解析结构变更（codec / 注册表 / 判别器层面，任何命名空间的同名定义都受同一条约束，迁移规则可扫全命名空间）；**B 类** = 原版内容自身的资产或消费者变更（必须钉死 `assets/minecraft/` 精确路径，自定义命名空间不读不改）；**C 类** = 静默失效（旧素材被新路径取代，文件还在但已无消费者，按「无法消费即删」处置）。

### 2.1 A 类 + B 类：鞍具从硬编码贴图改为装备资产驱动（解析侧 A 类，资产路径侧 B 类）

| 项 | 25w02a（format 47） | 25w03a（format 48） |
| :--- | :--- | :--- |
| 渲染层 | `SaddleLayer`（持 `ResourceLocation textureLocation`，`RenderType.entityCutoutNoCull`） | `SimpleEquipmentLayer`（持 `EquipmentRenderer` + `LayerType` + `Function<S, ItemStack> itemGetter`） |
| 贴图来源 | 渲染器构造时硬编码 | `itemStack.get(DataComponents.EQUIPPABLE).assetId()` → 查 `equipment/<id>.json` → `textures/entity/equipment/<layer>/<texture>.png` |
| 实体贴图路径 | `textures/entity/pig/pig_saddle.png`、`textures/entity/strider/strider_saddle.png` | `textures/entity/equipment/pig_saddle/saddle.png`、`…/strider_saddle/saddle.png` 等 8 套 |
| 数据定义 | 无 | 新增 `assets/minecraft/equipment/saddle.json`，`{"layers":{"<mob>_saddle":[{"texture":"minecraft:saddle"}]}}` |
| 马铠 | `HorseArmorLayer`（持有 `textures/entity/equipment/horse_body/*.png` 的映射） | 删除，改 `SimpleEquipmentLayer(LayerType.HORSE_BODY, ...)` —— **horse_body 的路径规则不变**，只是驱动方式变了 |

**判定：A 类结构变更。** 关键点在于 **`horse_body` 那批贴图路径没变**（`textures/entity/equipment/horse_body/{iron,gold,diamond,leather}.png` 继续被消费），真正被删的只有猪与炽足兽那两张鞍具图。所以本边界的迁移面比看上去窄得多。

### 2.2 B 类：两张鞍具贴图失去消费者

| 旧资产 | 新位置 | 等价性实测 |
| :--- | :--- | :--- |
| `textures/entity/pig/pig_saddle.png`（64×32） | `textures/entity/equipment/pig_saddle/saddle.png`（64×64） | 旧图贴到 64×64 左上角与目标 **逐像素完全相同** |
| `textures/entity/strider/strider_saddle.png`（64×128） | `textures/entity/equipment/strider_saddle/saddle.png`（64×128） | **逐字节相同** |

**判定：B 类「无法消费即删」的典型，但可无损迁移。** 这两张图在新版**没有任何消费者**（`SaddleLayer` 被删、`SimpleEquipmentLayer` 只查装备资产），留着不会被加载，删掉也不会丢内容 —— 因为新路径下的图已经包含了旧图的全部像素（猪是左上角对齐、炽足兽完全一致）。这是本系列里少见的「删除 + 迁移都安全」的条目。

### 2.3 B 类：马/驴/骡/骆驼实体的鞍位像素被搬走

| 项 | 25w02a（format 47） | 25w03a（format 48） |
| :--- | :--- | :--- |
| 鞍具几何 | 在 `AbstractEquineModel` 内部（7 个部件常量 `SADDLE` / `LEFT_SADDLE_MOUTH` / `LEFT_SADDLE_LINE` / `RIGHT_SADDLE_MOUTH` / `RIGHT_SADDLE_LINE` / `HEAD_SADDLE` / `MOUTH_SADDLE_WRAP`） | 搬到 `EquineSaddleModel`（[补丁 :840 新增](../../../refer/diff/47-48.patch#L840)） |
| 实体图里的鞍位像素 | 被渲染使用 | **被打透明**（`horse_white` 掩膜内 244/244；掩膜外 `both-opaque` 颜色差异 0，无重绘） |
| 鞍具贴图位置 | 与实体图同一张 | `equipment/horse_saddle/saddle.png` 独立一张 |

**判定：B 类。** 这是本边界**最需要人工判断**的一处：旧包如果把马鞍画进了实体图（这是旧版的正确做法），新版会把那部分像素**忽略**（因为掩膜区已被打透明、几何搬走），呈现为「马没有鞍」。必须把旧图掩膜区提取到独立的鞍具贴图才等价。

**掩膜精确性已实测确认**：把 `MountSaddleUpgrades` 的 `EQUINE` 常量按 `Mask` 构造函数里的 box-UV 展开规则（`rectangle(u+d, v, 2*w, d)` + `rectangle(u, v+d, 2*(w+d), h)`）展开成 902 个像素后，`horse_white` / `donkey` / `mule` 的旧图在这块区域里各有 244 个不透明像素，而 25w03a 的官方图在这 902 个像素里不透明数恰好为 **0**；`CAMEL` 掩膜展开 4144 个像素，`camel.png` 旧图 948 个不透明、新图 0。**即官方打透明的区域与项目掩膜逐像素重合**，不存在漏抠或误抠。

项目的 [MountSaddleUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/MountSaddleUpgrades.java) 正是按这个思路实现的：`EQUINE` 掩膜 5 个立方体 (26,0,10,9,9) / (29,5,1,2,2) / (32,2,0,3,16) / (1,1,6,5,6) / (19,0,4,5,2)，从 7 张马图里抠出并校验一致性；`CAMEL` 掩膜 9 个立方体 (74,64,9,5,11) / (92,114,7,3,11) / (0,89,15,12,27) / (98,42,0,7,15) / (84,57,7,7,0) / (60,87,7,8,19) / (21,64,7,14,7) / (50,64,5,5,6) / (74,70,1,2,2)。

### 2.4 A 类（纯新增，红线 12 不迁移）

| 新增项 | 位置 | 为什么旧包不需要 |
| :--- | :--- | :--- |
| `test_block` / `test_instance_block`（blockstates / items / models / textures） | 资产差分 | 新方块，旧包不可能定义；且**正式版仍在用**（1.21.5 / 1.21.7-rc2 实测存在） |
| `minecraft:component` select 属性 | [补丁 :3020](../../../refer/diff/47-48.patch#L3020) | 新属性名 |
| `select` 的 `createCasesFieldCodec` / `validateCases` 抽取 | [补丁 :3086](../../../refer/diff/47-48.patch#L3086) | 内部重构，文案与校验规则不变 |
| `CamelSaddleModel` / `EquineSaddleModel` | [补丁 :707](../../../refer/diff/47-48.patch#L707) / [:840](../../../refer/diff/47-48.patch#L840) | 新模型类，旧包不引用 |
| `BlockEntityWithBoundingBoxRenderer` / `TestInstanceRenderer` | [补丁 :1804](../../../refer/diff/47-48.patch#L1804) / [:2114](../../../refer/diff/47-48.patch#L2114) | 新方块实体渲染器 |
| `LayerType` 的 8 个新枚举值 | [补丁 :3155](../../../refer/diff/47-48.patch#L3164) | 新层名 |
| 骆驼鞍层（旧版骆驼无独立鞍） | [补丁 :2174](../../../refer/diff/47-48.patch#L2174) | 新特性 |

### 2.5 零影响

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `DonkeyRenderer` / `UndeadHorseRenderer` 常量改 `enum Type` | [补丁 :2218](../../../refer/diff/47-48.patch#L2218) / [:2513](../../../refer/diff/47-48.patch#L2513) | `textures/entity/horse/donkey.png`、`mule.png`、`horse_skeleton.png`、`horse_zombie.png` 四个主贴图路径**字符串逐字不变** |
| `HorseArmorLayer` 删除 | [补丁 :2602](../../../refer/diff/47-48.patch#L2602) | `textures/entity/equipment/horse_body/*.png` 仍被 `SimpleEquipmentLayer(LayerType.HORSE_BODY)` 消费 |
| `SaddleableRenderState` 删除、`isSaddled` → `saddle` | [补丁 :2924](../../../refer/diff/47-48.patch#L2924) | 渲染状态字段替换，纯代码 |
| `PigModel` 删 `createSaddleLayer` | [补丁 :920](../../../refer/diff/47-48.patch#L920) | 47 刚加、48 又删的中间态，对外无影响 |
| `StructureBlockRenderer` 删除 | [补丁 :1943](../../../refer/diff/47-48.patch#L1943) | 结构方块编辑界面重构，不涉及资源路径 |

---

## 3. 子文档索引

本边界没有需要单独展开的子主题，全部内容收在本文件的 §1 与 §2：变更面只有一处资源包可见语义，其余文件为引擎重构或新内容，逐条判定已在 §2 的表格里给出。

## 4. 迁移实现对比与结论

| 变更项 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 猪/炽足兽鞍具贴图迁到 `equipment/` | 是（B 类「无法消费即删」） | [IntermediatePackUpgrades.java:131-137](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L131-L137) 的 `case 48`：`moveTexturePairs(workspace, 48, {{"entity/pig/pig_saddle","entity/equipment/pig_saddle/saddle"},{"entity/strider/strider_saddle","entity/equipment/strider_saddle/saddle"}})` + `MountSaddleUpgrades.apply` | **已实现** |
| 马/驴/骡/骆驼实体图的鞍位像素提取 | 是（B 类） | `MountSaddleUpgrades`：按 `EQUINE` / `CAMEL` 掩膜从组合图抠区域，写 `equipment/<mob>_saddle/saddle.png`；掩膜外与全透明像素置 0；`UpgradePng.writeNew` 不覆盖 | **已实现** |
| 7 张马图共享一张鞍具贴图 | 是 | `MountSaddleUpgrades` 要求 7 张全在且掩膜像素一致，否则告警「all seven old coat textures are needed」/「the old coats disagree on saddle pixels or resolution」 | **已实现**（含降级告警） |
| 作者已自带 `equipment/saddle.json` | — | `if (occupied(SADDLE_ASSET) \|\| occupied(SADDLE_ASSET + ".mcmeta")) { warn("kept custom saddle equipment asset; skipped vanilla saddle extraction."); return; }` | **已实现**（尊重作者自定义） |
| `test_block` / `test_instance_block` | 否（红线 12） | — | 正确不处理 |
| `minecraft:component` select 属性 | 否（红线 12） | — | 正确不处理 |
| `CamelSaddleModel` / `EquineSaddleModel` | 否（纯代码） | — | 零影响 |
| `DonkeyRenderer` / `UndeadHorseRenderer` 改 `enum Type` | 否（路径不变） | — | 零影响，pass-through 即完整 |
| `HorseArmorLayer` 删除 | 否（horse_body 路径不变） | — | 零影响，pass-through 即完整 |
| `SaddleableRenderState` 删除 | 否（纯代码） | — | 零影响 |

### 4.1 已实现的边界说明

本边界是四个边界里**项目实现最完整**的一个，`case 48` 覆盖了两条独立路径：

1. **直接改名**（`moveTexturePairs`）：适用于「路径变了但像素完全等价」的猪与炽足兽鞍具图。该方法成对搬 `.png` 与 `.mcmeta`，遇同名冲突抛 `Pack migration texture/sidecar collision`。
2. **掩膜提取**（`MountSaddleUpgrades`）：适用于「旧图混合了多个部件、新版要拆开」的马/驴/骡/骆驼。它只抠掩膜区，掩膜外一律置 0，保证生成的鞍具贴图不含实体颜色残留。

两处的分工是必要的：猪的鞍具图是**独立一张 64×32**（不含实体部件），只需扩画布；马的鞍具像素**画在实体图里**（与毛色混在一起），必须抠出来。设计上把两者分开是对的。

### 4.2 待复核点

- `MountSaddleUpgrades` **不生成 `assets/minecraft/equipment/saddle.json`**，只在作者已有该文件时整体跳过。这意味着：若旧包覆盖了 `pig_saddle.png` 但**没有**自带 `equipment/saddle.json`，迁移后新贴图会被写入，而**装备资产定义仍依赖原版** —— 由于原版 25w03a 自带 `saddle.json`（8 层齐全），这条链是闭合的。但若目标版本的 `saddle.json` 被作者的其他包覆盖或缺失，则新贴图不会被任何 `assetId` 引用。**建议 lead 复核这个隐含依赖**。
- `test_block` 是否真属「仅在开发版存在」需澄清：实测 **1.21.5 / 1.21.6 / 1.21.7-rc2 正式版均保留**，lang 键也在。任务简介里的「只在开发版存在」不成立，文档按实测写。**建议 lead 确认口径**。

---

## 5. 观察项

1. **「贴图迁到 equipment」是本系列的分水岭**：从 48 起，实体装备的外观不再由渲染器硬编码，而由 `assets/minecraft/equipment/*.json` 的 `layers` 描述。后续若再出现类似变更（如盔甲、马铠的进一步拆分），迁移规则应当复用「读装备资产 → 按层找贴图路径」的骨架，而不是逐个渲染器打补丁。
2. **`mount` 掩膜的来源必须可追溯**：`MountSaddleUpgrades` 里 `EQUINE` / `CAMEL` 的 `(u,v,w,h,d)` 数组来自 `EquineSaddleModel` / `CamelSaddleModel` 的 `texOffs`。若后续版本再改模型几何，这些常量会失效 —— 值得在代码里标注来源补丁行号（本仓库当前未标）。
3. **同样是「64×32 → 64×64」，本边界与 46→47 是不同的两类，别混用处置**：`pig_saddle.png` 是**整张图的画布扩容**（内容贴左上角即与新图逐像素相同，用 `moveTexturePairs` 般直接搬即可）；47→48 的马鞍是**像素从实体图里搬出来**（必须按掩膜提取）。而 46→47 的 `pig.png` 经逐像素复核也属前者（可见像素 0 差异，仅有透明像素 RGB 残值被清零），**不需要重绘**。三处都只能靠逐像素比对定性质，尺寸变化本身不提供任何信息。
4. **`test_block` 的存在证明「开发用方块会进正式版」**：这类方块在老资源包里绝无可能定义，但也不该被当作「临时内容」忽略 —— 它们长期占着 id 空间，未来若有包想覆盖它们，需要另一套规则。当前按红线 12 不处理是正确的。
5. **`horse_body` 路径不变是个陷阱**：`HorseArmorLayer` 整类删除看起来像「马铠贴图全部迁移」，实际上 `textures/entity/equipment/horse_body/*.png` 一个都没动。审查迁移规则时必须区分「驱动方式变」与「路径变」，否则会误加不必要的搬运规则。
