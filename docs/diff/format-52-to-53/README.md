# Format 52 → 53 源码级变更分析（25w07a → 25w08a）

本文档基于反混淆源码补丁 [refer/diff/52-53.patch](../../../refer/diff/52-53.patch)（**24 个客户端类文件**：22 改 + 2 新增 + 0 删除，共 **921 行** diff、**41** 个 hunk、**+264 / −286**），结合 `25w07a` / `25w08a` 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量 sha1 比对与逐张 PNG 解码像素比对，梳理资源包格式从 **Format 52**（`25w07a`）跃迁至 **Format 53**（`25w08a` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"25w07a"` → `"25w08a"` 为锚点确认（[补丁 :572-573](../../../refer/diff/52-53.patch#L572-L573)，文件 diff 起点 [补丁 :565](../../../refer/diff/52-53.patch#L565)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 52, data 67}` 与 `{resource 53, data 68}`（`world_version` `4315` → `4316`）。**Format 53 的首发快照就是 25w08a**。*

**核心结论**

1. **本边界是「一个定义被拆成 81+1 份」的形态，不是新增特性**：原版把 `models/item/template_spawn_egg.json` + `textures/item/spawn_egg.png` + `spawn_egg_overlay.png`（两图层 + `items/*.json` 里的 `tints` 常量染色）整体删除，改为 81 个生物各自独立的 `models/item/<id>_spawn_egg.json` + `textures/item/<id>_spawn_egg.png`，`items/<id>_spawn_egg.json` 的 `tints` 段同时消失。旧包覆写的两张共享图层在 25w08a **消费者为 0**（`models/`/`items/` 的 JSON 引用 0 条、class 常量池引用 0 条，实测见 §2.1），是标准的 B 类死文件。
2. **项目对刷怪蛋走的是「反向重建」而非「正向拆图」**：`case 53` → [SpawnEggUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java) 保留作者的双层 PNG 与原始染色，为 81 个蛋各写一份 `items/<id>.json`（`model` 指向 `minecraft:item/template_spawn_egg`，`tints` 为两个 `minecraft:constant`），并在包内缺模板时重建 `models/item/template_spawn_egg.json`。因为 53 的 `items/` 入口仍是「数据驱动模型 + tint 源」结构、`constant` tint 类型在 25w08a 仍注册，这条重建路径在目标版本可运行，且 1:1 复原 52 的观感。见 §4.1。
3. **绵羊羊毛是本边界唯一「纯改名」的贴图定义变更，但项目未实现**：`textures/entity/sheep/sheep_fur.png` → `sheep_wool.png`，两版**逐像素完全一致**（64×32、6 色，实测 §2.2），属可直接改名的一对；新增的 `sheep_wool_undercoat.png` 是红线 12 的新增内容，不迁移。当前 `IntermediatePackUpgrades` 没有 `case 53` 之外的羊毛改名逻辑，旧包覆写的 `sheep_fur.png` 在 53 起成为死文件 → **C 类缺口**。
4. **`leaf_litter` 是隐藏的配色语义翻转**：方块贴图由 21 色彩色稿改为 14 色**全灰**稿，四份 `template_leaf_litter_*.json` 的 `up`/`down` 面新增 `"tintindex": 0`，旧彩色像素被搬到新增的 `textures/item/leaf_litter.png` 只给物品模型用。旧包覆写 `textures/block/leaf_litter.png` 会**被乘上枯叶群系色**，与本边界「只管定义变更」的口径冲突，需人工判定（见 §4.4 与 §5）。
5. **干枯树叶色图是纯新增**：`textures/colormap/dry_foliage.png` + `DryFoliageColorReloadListener`（[补丁 :892](../../../refer/diff/52-53.patch#L892)）构成一条新的`colormap`读取链，旧包不可能有同名文件，按红线 12 不补齐。
6. **其余 20 个类文件改动对资源包零语义影响**：纹理释放路径（`AbstractTexture.releaseId`、`TextureManager.releaseId`、`FontSet.closeTextures` 删除）、`Screenshot` 改回调式、`GameRenderer` 删 `DEPTH_BUFFER_DEBUG`、`RenderPipelines` 补 `withDepthWrite(false)`、`Wolf` 包路径搬迁、`EquipmentLayerRenderer` 去 `ItemTags.DYEABLE` 判断，都不读写任何 `assets/` 文件。

---

## 1. 版本与格式跃迁事实（24 个文件全览）

按职责把 [refer/diff/52-53.patch](../../../refer/diff/52-53.patch) 的 **24** 个文件划分为互斥的 **5 组**（`2 + 6 + 5 + 5 + 6 = 24`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 刷怪蛋与物品模型生成器 | 2 | `data/models/ItemModelGenerators.java`（删 `generateSpawnEgg`，81 处改 `generateFlatItem`）、`data/models/BlockModelGenerators.java`（`leaf_litter` 由方块对象改 `.asItem()`） | **有**（见 §2.1 / §2.4） |
| 绵羊羊毛渲染 | 6 | `entity/SheepRenderer.java`、`entity/layers/SheepWoolLayer.java`、`entity/layers/SheepWoolUndercoatLayer.java`（新增）、`entity/state/SheepRenderState.java`、`model/geom/LayerDefinitions.java`、`model/geom/ModelLayers.java` | **有**（见 §2.2） |
| 干枯树叶颜色 | 5 | `resources/DryFoliageColorReloadListener.java`（新增）、`renderer/BiomeColors.java`、`color/block/BlockColors.java`、`multiplayer/ClientLevel.java`、`Minecraft.java` | **有**（新增 `colormap`，见 §2.3） |
| 纹理与字体生命周期 | 5 | `renderer/texture/AbstractTexture.java`、`TextureAtlas.java`、`TextureManager.java`、`gui/font/FontSet.java`、`FontTexture.java` | 无（纯内部句柄管理） |
| 渲染管线与杂项 | 6 | `renderer/GameRenderer.java`、`renderer/RenderPipelines.java`、`Screenshot.java`、`entity/WolfRenderer.java`、`entity/layers/EquipmentLayerRenderer.java`、`report/ReportEnvironment.java` | 无 |

> **本补丁只覆盖 `net/minecraft/client/**` 一侧**（24 个文件路径前缀全部是 `net/minecraft/client/`）。共享侧（`net/minecraft/world/level/DryFoliageColor`、`ResourceLocation` 等）的改动不在补丁里，涉及时必须用 JAR 字节码交叉验证 —— §2.3 的 `DryFoliageColor` 就是这种情况：`DryFoliageColorColorReloadListener` 调 `DryFoliageColor.init(int[])`，但 `DryFoliageColor` 本身没有源文件。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w07a（format 52） | 25w08a（format 53） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `1077e46be47132c81e235d925c6f90881f319a0f` | `e8340a01da734194c35fd35fbfa93e5bb96627b1` |
| 客户端 JAR 大小 | 28697309 B | 28795414 B |
| `version.json` 的 `pack_version` | `resource 52` / `data 67`（`world_version` 4315） | `resource 53` / `data 68`（`world_version` 4316） |
| JAR 条目总数 | 25630 | 25808 |
| JAR 内 `assets/` 条目数 | 9419 | 9581 |
| `assets/` 新增 / 删除 / 变更 | — | **166 / 4 / 89** |
| `models/item/*_spawn_egg.json` 数 | 1（只有 `template_spawn_egg.json`） | 81 |
| `textures/item/*_spawn_egg.png` 数 | 0（只有共享的 `spawn_egg.png` + `spawn_egg_overlay.png`） | 81 |
| `textures/entity/sheep/` | `sheep_fur.png` | `sheep_wool.png` + `sheep_wool_undercoat.png` |
| `textures/colormap/` | 无 `dry_foliage.png` | 有 `dry_foliage.png` |

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 82（`textures/item/`） | 81 个 `<id>_spawn_egg.png`（16×16，逐生物独立配色）+ `leaf_litter.png` | 前者见 §2.1；后者是从旧 `textures/block/leaf_litter.png` 搬来的彩色像素，见 §2.4 |
| 新增 81（`models/item/`） | 81 个 `<id>_spawn_egg.json`，内容统一为 `{"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/<id>_spawn_egg"}}` | 见 §2.1 |
| 新增 2（`textures/entity/`） | `sheep/sheep_wool.png`、`sheep/sheep_wool_undercoat.png` | 前者与旧 `sheep_fur.png` 逐像素相同；后者是新增内容，见 §2.2 |
| 新增 1（`textures/colormap/`） | `dry_foliage.png` | 新增色图，见 §2.3 |
| 删除 4 | `models/item/template_spawn_egg.json`、`textures/item/spawn_egg.png`、`textures/item/spawn_egg_overlay.png`、`textures/entity/sheep/sheep_fur.png` | 前三者是 B 类死文件（见 §2.1），后者是纯改名（见 §2.2） |
| 变更 81（`items/`） | 81 个 `items/<id>_spawn_egg.json`：删掉整个 `"tints"` 数组，`model` 由 `minecraft:item/template_spawn_egg` 改为 `minecraft:item/<id>_spawn_egg` | 见 §2.1 |
| 变更 4（`models/block/`） | `template_leaf_litter_{1,2,3,4}.json`：`up`/`down` 面新增 `"tintindex": 0` | 见 §2.4 |
| 变更 1（`models/item/`） | `leaf_litter.json`：`layer0` 由 `minecraft:block/leaf_litter` 改为 `minecraft:item/leaf_litter` | 见 §2.4 |
| 变更 1（`textures/block/`） | `leaf_litter.png`：彩色 21 色 → **全灰 14 色**（RGB 通道相等） | 见 §2.4 |
| 变更 2（文案） | `lang/en_us.json`、`lang/deprecated.json` | 原版文案；`deprecated.json` 是客户端 classpath 兼容垫片，不从资源包读取 |

> 说明：Lead 简报里的「81 个 models/item + 82 个 textures/item」实测无误，**82 的第二项是 `leaf_litter.png` 而非第 82 个刷怪蛋**（刷怪蛋贴图恰好 81 张，与 81 个 `items/*_spawn_egg.json` 一一对应）。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类：刷怪蛋模板与两张共享图层在 53 起无任何消费者

| 层 | 25w07a（52） | 25w08a（53） |
| :--- | :--- | :--- |
| `items/<id>.json` | `{"model":{"type":"minecraft:model","model":"minecraft:item/template_spawn_egg","tints":[{"type":"minecraft:constant","value":A},{"type":"minecraft:constant","value":B}]}}` | `{"model":{"type":"minecraft:model","model":"minecraft:item/<id>"}}`（无 `tints`） |
| 几何模型 | 1 份共享 `models/item/template_spawn_egg.json`：`parent=item/generated`，`layer0=item/spawn_egg`、`layer1=item/spawn_egg_overlay` | 81 份 `models/item/<id>_spawn_egg.json`：`parent=minecraft:item/generated`，只有 `layer0` |
| 贴图 | 2 张共享图层（`spawn_egg.png` 26 色 / `spawn_egg_overlay.png` 61 色，均 16×16） | 81 张独立 16×16 成品图（如 `allay` 12 色、`sheep` 16 色、`creeper` 16 色） |
| 染色 | 由 `items/*.json` 的两个 `minecraft:constant` tint 在渲染期逐图层相乘 | 无 tint，颜色已烘焙进 PNG |
| 代码 | `ItemModelGenerators.generateSpawnEgg(Item, int, int)`（[补丁 :312-315](../../../refer/diff/52-53.patch#L312-L315)），内部 `ModelLocationUtils.decorateItemModelLocation("template_spawn_egg")` + `ItemModelUtils.tintedModel(...)` | 方法整体删除；81 处调用（[补丁 :324-404](../../../refer/diff/52-53.patch#L324-L404)）替换为 `this.generateFlatItem(Items.X_SPAWN_EGG, ModelTemplates.FLAT_ITEM)` |

**消费者归零实测**（python `zipfile` 逐条扫 `25w08a` JAR）：

| 探针 | 25w07a | 25w08a |
| :--- | :--- | :--- |
| `assets/**/*.json` 中含 `item/spawn_egg` 或 `template_spawn_egg` 的条目 | 82（模板 + 81 个 `items/*.json`） | **0** |
| `.class` 常量池中含 `item/spawn_egg` 或 `template_spawn_egg` 的类 | 1（`frh.class`） | **0** |
| `models/item/template_spawn_egg.json` 是否存在 | 是 | **否** |
| `textures/item/spawn_egg.png` / `spawn_egg_overlay.png` | 是 / 是 | **否 / 否** |

**判定：需要迁移（B 类死文件 ⇒ 旧覆写必须重建，不能保留原样）。** 旧包在 52 合法覆写的 `spawn_egg.png` / `spawn_egg_overlay.png` / `template_spawn_egg.json` 在 53 起既无 JSON 入口也无类入口，留着只是影子文件；而作者的美术意图（两层染色的蛋）在 53 只有「烘焙成品图」一种表达，无法机械拆成 81 张。

### 2.2 A 类：`sheep_fur.png` → `sheep_wool.png`（纯改名，像素完全一致）

| 项目 | 25w07a | 25w08a |
| :--- | :--- | :--- |
| 路径 | `textures/entity/sheep/sheep_fur.png` | `textures/entity/sheep/sheep_wool.png` |
| 尺寸 / 色数 | 64×32 / 6 色 | 64×32 / 6 色 |
| 像素 | 基准 | **与旧 `sheep_fur.png` 逐像素完全相同**（`Image.convert("RGBA").tobytes()` 相等） |
| 新文件 | — | `textures/entity/sheep/sheep_wool_undercoat.png`（64×32、6 色，像素与 `sheep_wool` **不同**） |
| 消费点 | `SheepWoolLayer.SHEEP_FUR_LOCATION`（`hbi.class`） | `SheepWoolLayer.SHEEP_WOOL_LOCATION`（`hbn.class`）+ `SheepWoolUndercoatLayer.SHEEP_WOOL_UNDERCOAT_LOCATION`（`hbo.class`） |
| 补丁行号 | [补丁 :718-719](../../../refer/diff/52-53.patch#L718-L719)（常量改名）、[补丁 :775](../../../refer/diff/52-53.patch#L775)（undercoat 常量） | |

配套的语义搬家（`jeb_` 彩虹逻辑从图层移到渲染状态）：

- `SheepWoolLayer` 删掉整段 `DyeColor` 轮换 + `ARGB.lerp` 插值，改为 `coloredCutoutModelCopyLayerRender(entityModel, SHEEP_WOOL_LOCATION, ..., sheepRenderState.getWoolColor())`。
- 新增 `SheepRenderState.getWoolColor()` 与 `isJebSheep()`（[补丁 :794](../../../refer/diff/52-53.patch#L794) 起），把 25 tick 循环的插值搬进状态对象。
- 新增 `SheepWoolUndercoatLayer`（[补丁 :755](../../../refer/diff/52-53.patch#L755) 起，34 行）：仅当 `!isInvisible && (isJebSheep() || woolColor != DyeColor.WHITE)` 时用 `SheepFurModel` 渲染 undercoat；`SheepRenderer` 构造器里把它**加在** `SheepWoolLayer` **之前**（先画内层）。

**判定：需要迁移（A 类纯改名 ⇒ 自动改名）。** 两版像素完全一致、尺寸一致，改名不会错位；不迁移的后果是「能加载、不报错，但作者的羊毛美术静默失效」——正是最该补的 C 类静默失效形态。

### 2.3 红线 12：`dry_foliage` 色图属新增内容，不迁移

`DryFoliageColorReloadListener`（[补丁 :892-918](../../../refer/diff/52-53.patch#L892-L918)）是新增的 `SimplePreparableReloadListener<int[]>`，读 `textures/colormap/dry_foliage.png` 后 `DryFoliageColor.init(int[])`；`BiomeColors` 新增 `DRY_FOLIAGE_COLOR_RESOLVER`（[补丁 :584](../../../refer/diff/52-53.patch#L584)）与 `getAverageDryFoliageColor`（[补丁 :592](../../../refer/diff/52-53.patch#L592)），`BlockColors` / `ClientLevel` 相应加一条 tint 缓存。

**判定：新增内容，不迁移（红线 12）。** 52 及更早的包不可能提供`dry_foliage`色图（当时没有这个读取点），缺失时由原版 `colormap/dry_foliage.png` 兜底。

### 2.4 待复核：`leaf_litter` 的「彩色稿 → 灰稿 + tintindex」配色翻转

| 项目 | 25w07a | 25w08a |
| :--- | :--- | :--- |
| `textures/block/leaf_litter.png` | 16×16、21 色、**彩色**（例：`(75,47,38)`、`(113,75,53)`） | 16×16、14 色、**全灰**（RGB 三通道全部相等，例：`(125,125,125)`、`(175,175,175)`） |
| `textures/item/leaf_litter.png` | 不存在 | 新增，**像素与旧的彩色 block 贴图完全相同**（21 色） |
| `models/item/leaf_litter.json` | `layer0 = minecraft:block/leaf_litter` | `layer0 = minecraft:item/leaf_litter` |
| 四份 `template_leaf_litter_*.json` | `up`/`down` 面**无** `tintindex` | 两面都加 `"tintindex": 0` |
| 生成器 | `registerSimpleFlatItemModel(block)`（[补丁 :296](../../../refer/diff/52-53.patch#L296)） | `registerSimpleFlatItemModel(block.asItem())` |
| **tint 源** | **无**（`BlockColors` 里没有 `LEAF_LITTER` 注册） | 新增 `blockColors.register(..., Blocks.LEAF_LITTER)`，回调为 `BiomeColors.getAverageDryFoliageColor(...)`，**无世界上下文时回退常量 `-10732494`**（[补丁 :279-284](../../../refer/diff/52-53.patch#L279-L284)） |

**判定：需要人工判定（本组唯一未决项）。** 旧包覆写 `textures/block/leaf_litter.png` 用的是**彩色**像素，而 53 起该方块在 `BlockColors` 里注册了 `LEAF_LITTER` 的 tint 回调（取 `BiomeColors.getAverageDryFoliageColor`，无世界上下文时回退常量 `-10732494`，即 ARGB `(255, 92, 60, 50)`，与旧贴图最常见的颜色 `(92, 60, 50)` 恰好同一 RGB），四份模板的 `up`/`down` 面也同时加了 `"tintindex": 0`。⇒ **彩色稿被当作亮度图乘上群系色**，观感必然偏色。

这符合 AGENTS.md 红线 12 里「源版本合法存在、新版本改变组织/尺寸规范则必须完整迁移」的情形，但**正确迁移需要把彩色稿转成灰度**（并把原色折算进 tint），这是有损美术变换，有两条独立证据说明它不可行：

1. **原版自己都没做这个折算**：实测旧彩色稿与 53 灰稿的 **alpha 掩码完全相同**（117 个不透明像素一一对应），但灰度值与旧图亮度的比值在 1.5～2.3 之间浮动（旧亮度 54 → 灰度 125，旧亮度 153 → 灰度 234），不是固定倍率。⇒ 灰稿是**重新绘制的**，不是「旧色除以 tint」反推出来的。
2. **tint 源是运行时群系色，不是常量**：`getAverageDryFoliageColor` 逐方块位置查询枯叶群系色，同一张贴图在不同生物群系下乘不同颜色，无法离线确定一个「还原原色」的灰度映射。

因此既不属「已实现」，也不能机械自动处理。处置建议见 §5 第 2 条。

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [spawn-egg-and-sheep.md](spawn-egg-and-sheep.md) | 刷怪蛋 52→53 的完整资产对照（81 个 ID、tint 常量、模板结构）、旧包两种写法的消费者归零实证、`SpawnEggUpgrades` 的反向重建算法与全部拒绝条件、`spawn-egg-tints.tsv` 的取值来源与校验；绵羊 `sheep_fur`→`sheep_wool` 逐像素证据与 undercoat 层的绘制条件 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 刷怪蛋 `spawn_egg.png` + `spawn_egg_overlay.png` + `template_spawn_egg` 失去消费者 | 是（B 类死文件 ⇒ 保留作者两层图，重建 53 的 `items/` 入口） | `IntermediatePackUpgrades` `case 53` → [SpawnEggUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java) | **已实现①** |
| `sheep_fur.png` → `sheep_wool.png` | 是（A 类纯改名 ⇒ 自动改名） | 无 | **缺口②** |
| `sheep_wool_undercoat.png` 新增 | 否（新特性，红线 12） | — | 正确不处理 |
| `textures/colormap/dry_foliage.png` 新增 | 否（新特性，红线 12） | — | 正确不处理 |
| `leaf_litter` 彩色稿 → 灰稿 + `tintindex` | 待判定（配色语义翻转） | 无 | **待复核③** |
| 其余 20 个类文件改动（纹理/字体句柄、截图、渲染管线 depthWrite、包路径搬迁） | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L144-L146) 的 `case 53`，只调用 `SpawnEggUpgrades.apply(workspace)`。**本边界没有任何单元测试**（`src/test/java/top/syshub/viarp/convert/` 下无 `IntermediateFormat52UpgradeTest` / `IntermediateFormat53UpgradeTest`），见 §5 第 4 条。

全部处置只碰 `assets/minecraft/`：`SpawnEggUpgrades` 的常量全部以 `assets/minecraft/` 为前缀（[SpawnEggUpgrades.java:22-32](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L22-L32)），并用大小写折叠的 `EntryNames` 做精确比对，自定义命名空间既不读也不写。

### 4.1 ① 刷怪蛋重建（已实现）

`SpawnEggUpgrades.apply` 的判定顺序（[SpawnEggUpgrades.java:44-109](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L44-L109)）是「先证明可安全重建，再动手」：

1. 四张旧资源（两张 PNG + 两张边车）**全部不存在** ⇒ 直接返回（没覆写过刷怪蛋的包零成本）。
2. 两张 PNG 必须大小写精确且父目录无冲突（`EntryNames.exactFile` / `safeParents`）。
3. 包里若自带 `atlases/blocks.json` 或 `atlases/items.json` ⇒ 放弃（无法验证 sprite 来源）。
4. `pack.mcmeta` 存在但读不出、或含 `filter` 段 ⇒ 放弃（无法验证模板可见性）。
5. `models/item/generated.json` 被覆写 ⇒ 放弃（无法验证旧的 `item/generated` 几何）。
6. 已有 `template_spawn_egg.json` 时必须是**可验证的双层模型**（`verifiedTemplate`：`parent ∈ {item/generated, minecraft:item/generated}`、`textures` 恰好两个键、`layer0=item/spawn_egg`、`layer1=item/spawn_egg_overlay`），否则放弃。
7. 逐个剔除已被包内占用的蛋 ID（`items/`、`models/item/`、`textures/item/` 任一被占即跳过该 ID）。
8. 两张图各自的帧尺寸必须可解析且**相等**（`textureFrame`：预算 `MAX_TEXTURE_PIXELS=1024×1024`、`MAX_METADATA_BYTES=64KiB`、`MAX_FRAMES=4096`；边车只允许 `texture.blur`/`texture.clamp` 布尔与 `animation` 的标准字段）。

通过后写入：

- 81 份 `assets/minecraft/items/<id>.json`：`{"model":{"type":"minecraft:model","model":"minecraft:item/template_spawn_egg","tints":[{"type":"minecraft:constant","value":A},{"type":"minecraft:constant","value":B}]}}`（[SpawnEggUpgrades.java:104-108](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L104-L108)）。
- 包内原本没有模板时，重建 `models/item/template_spawn_egg.json`：`{"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/spawn_egg","layer1":"minecraft:item/spawn_egg_overlay"}}`（[SpawnEggUpgrades.java:31-32](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L31-L32)）。

**为什么这条路成立**：53 删掉的是「原版的模板与两张共享图」，不是「`items/` 入口的 tint 能力」。`items/*.json` 仍是数据驱动模型入口，`minecraft:constant` tint 类型在 25w08a 的 `fre.class` 里仍与 `grass`/`map_color` 一起注册（常量池实测：`['constant','grass','map_color']`），所以「两层贴图 + 两个常量 tint」在 53 完全可表达，等于把 52 的绘制配方原样搬到 53 的入口体系里。**它不产出逐生物 `<id>_spawn_egg.png`，这是有意的**——把两层预烘焙成 81 张成品图会丢掉作者的染色意图（类注释 [SpawnEggUpgrades.java:20](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L20)：「保留作者的双层纹理与原染色，不把两层预烘焙成新版蛋图」）。

tint 取值来自 [spawn-egg-tints.tsv](../../../src/main/resources/viarp/migrations/intermediate/spawn-egg-tints.tsv)（3 行注释 + 81 行数据）；注释写明基准是 `25w07a (resource pack format 52)` 与官方 client SHA-1 `1077e46be47132c81e235d925c6f90881f319a0f`。数值是**不透明有符号 ARGB**，即 `0xFF000000 | 原版 tint`：例如 `sheep_spawn_egg -1579033 -19019` 对应补丁里的 `generateSpawnEgg(Items.SHEEP_SPAWN_EGG, 15198183, 16758197)`（`-16777216 + 15198183 = -1579033`、`-16777216 + 16758197 = -19019`）。加载时校验行数必须恰好 81、每个值 `>>> 24 == 255`、ID 不得重复、且必须匹配 `[a-z0-9_]+_spawn_egg`。

### 4.2 ② `sheep_fur` → `sheep_wool` 缺口

现状：`IntermediatePackUpgrades` 的 `switch` 里与羊毛相关的只有历史节点（`src/main/resources/viarp/migrations/legacy/texture-paths.tsv:392-393` 的 `mob/sheep_fur.png`→`textures/entity/sheep/sheep_fur.png` 是 1.6 时代的 `textures/` 前缀补全，与本次无关）。**没有任何 `case` 处理 `entity/sheep/sheep_fur` → `entity/sheep/sheep_wool`**，`grep -rn 'sheep_wool' src/` 零命中。

目标版本的实际行为：`SheepWoolLayer` 常量已改读 `textures/entity/sheep/sheep_wool.png`（`hbn.class`），旧路径 `textures/entity/sheep/sheep_fur.png` 在 25w08a 的 class 常量池中**零命中**。⇒ 作者的羊毛覆写被原版静默替换，无任何报错。

为什么是「可做」而非「不可做」：两版 PNG **逐像素相同**（64×32、6 色），改名不存在 UV 重排或重采样问题，与已实现的 `case 54`（`moveTexturePairs`）完全同构——把 `{"entity/sheep/sheep_fur","entity/sheep/sheep_wool"}` 加进一个 `case 53` 的 `moveTexturePairs` 调用即可，顺带搬动同名 `.mcmeta` 边车。注意不能把它和 `case 53` 现有的 `SpawnEggUpgrades` 混在一个方法里：两者的放弃条件不同（刷怪蛋会在包里带自定义 atlas 时整体放弃，而羊毛改名与 atlas 无关）。

### 4.3 ③ `leaf_litter` 待复核

现状：`grep -rn 'leaf_litter' src/` 零命中，完全没有规则。

风险量化：旧包若覆写 `textures/block/leaf_litter.png`（彩色 21 色），在 53 会被 `tintindex:0` 乘上枯叶群系色，颜色必定偏移。这与 78.0（tripwire 的渲染通道由引擎决定）不同——那里是同一 PNG 的渲染方式变了，这里是**同一张贴图的颜色空间约定变了**（彩色稿 → 亮度稿 + 外部 tint），属定义变更。

不建议现在就补的理由（两条独立证据）：

- 原版灰稿不是「旧色 / tint」反推的：alpha 掩码 117 像素完全对应，但灰度与旧亮度不成固定倍率（54→125、153→234），说明是重绘。
- tint 是运行时群系色（`getAverageDryFoliageColor`），随位置变化，离线无法确定一个能还原原色的灰度映射。

⇒ 与 `migration-gaps.md` 50 行（猪牛 UV 变化、实测错位）同属「缺 / 不宜自动处理」。建议按「诊断 + 保留并警告」处理，是否升级为自动迁移需 lead 决定。

### 4.4 零影响项

`AbstractTexture` 删 `getId`/`releaseId`（[补丁 :832-866](../../../refer/diff/52-53.patch#L832-L866)，`close()` 承担释放）、`TextureManager` 删 `releaseId` 调用、`TextureAtlas.dumpContents` 改用 `getTexture()` 重载、`FontSet` 删 `closeTextures`、`FontTexture.dumpContents` 换重载、`Screenshot.takeScreenshot` 改回调式、`GameRenderer` 删 `DEPTH_BUFFER_DEBUG` 与 `disableBlend/disableDepthTest`、`RenderPipelines` 给两个 snippet 补 `withDepthWrite(false)`、`Wolf` 从 `world.entity.animal` 搬到 `world.entity.animal.wolf`、`EquipmentLayerRenderer` 去掉 `ItemTags.DYEABLE` 判断：全部只影响 Java 内部调用链，不新增/删除/改名任何 `assets/` 文件，也不改变任何 JSON 字段语义。

---

## 5. 观察项

1. **「一个定义拆成 N 份」是本边界的主要形态，不能用增删文件数判断影响面**：只数 `models/item` 的 +81 会以为这是纯新增内容（红线 12），实际它是「旧模板被删 + 81 份替代品」的重构。判定必须以「旧文件的消费者是否归零」为准：`template_spawn_egg` 与两张共享图层在 25w08a 的 JSON/class 引用均为 **0**。
2. **`leaf_litter` 是本批唯一需要人工裁量的项**：它同时具备「原版自己重做」（贴图改灰、加 tintindex）与「旧包合法素材被重新定义」（彩色稿不再成立）两重性质。按 `docs/research/migration-gaps.md` 的既有口径，50（猪牛 UV 变化）被记为「缺 / 不宜自动处理」，本项应同格处理，但需要在文档里点明「不迁移的后果是静默偏色，而不是加载失败」。
3. **`spawn_egg` 重建的上限是「包里覆写过旧图层」**：如果作者在 52 就直接覆写了 `items/<id>.json`（把某个蛋指到自己的模型），`SpawnEggUpgrades` 会跳过该 ID（第 81-84 行的占用检查），不会覆盖作者更精确的入口。这是正确的优先级，但也意味着「作者只改了一个蛋的 items 入口、同时依赖共享图层」的混合写法的包，那一个蛋会保持作者原样。属设计取舍，不是缺陷。
4. **本边界完全没有测试覆盖**：`src/test/java/top/syshub/viarp/convert/` 有 18/20/21/22/24/25/29/30/33/34/35/37 的 `IntermediateFormat*UpgradeTest`，**没有 52/53/54**。刷怪蛋的 8 条放弃条件（尤其 atlas、`pack.mcmeta.filter`、`item/generated` 覆写三条）全依赖代码评审而非回归测试，建议补 `IntermediateFormat53UpgradeTest`。
5. **`sheep_wool_undercoat` 会改变染色绵羊的观感，但旧包无处表达**：53 的 undercoat 层只在 `jeb_` 或非白色羊毛时绘制，52 没有这一层。旧包即使把 `sheep_wool.png` 改成自定义美术，染色绵羊的 undercoat 仍来自原版 `sheep_wool_undercoat.png`；这属于「新版本新增的渲染层」，按红线 12 不猜测、不补齐，但排查“羊毛颜色不对”类反馈时需要先想到这一层。
