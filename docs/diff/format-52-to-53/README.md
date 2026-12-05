# Format 52 → 53 源码级变更分析（25w07a → 25w08a）

> 依据 `refer/diff/52-53.patch`：24 文件 = 22 修改 + 2 新增（`SheepWoolUndercoatLayer.java`、`DryFoliageColorReloadListener.java`）、0 删除，41 hunk，+264/−286。
> 版本锚点：`ReportEnvironment.java` 补丁 :572-573「25w07a」→「25w08a」。
> 快照比对：25w07a 客户端 JAR sha1 `1077e46be47132c81e235d925c6f90881f319a0f`（28,697,309 B，`{resource 52, data 67}`，world 4315）→ 25w08a sha1 `e8340a01da734194c35fd35fbfa93e5bb96627b1`（28,795,414 B，`{resource 53, data 68}`，world 4316）。format 53 首发于 25w08a（25w07a 仍是 52）。

## 核心结论

1. **出生蛋由「双层通用贴图 + 每生物常量染色」改为「每生物一张扁平贴图」**：`models/item/template_spawn_egg.json` 与 `textures/item/{spawn_egg,spawn_egg_overlay}.png` 被删除，81 个 `items/*_spawn_egg.json` 全部由 `template_spawn_egg` + 两个 `minecraft:constant` tint 改为 `item/<mob>_spawn_egg`，并新增 81 个模型与 81 张 16×16 贴图。旧双层模型只要作者自带模板与两张贴图就仍能自洽运行 ⇒ **改**（可等价保留旧定义）。
2. **绵羊毛 1 张拆成 2 张**：`textures/entity/sheep/sheep_fur.png` 被删除，改为 `sheep_wool.png`（与旧图**逐字节相同**）与新的 `sheep_wool_undercoat.png`（与 wool 完全不同：2048 像素中 2042 不同，不透明区不互为子集）⇒ wool 是**挪**，undercoat 是**增**（红线 12 不创建，也不能由作者 wool 推导）。
3. **干叶颜色图新增**：`textures/colormap/dry_foliage.png`（256×256 RGB）+ `DryFoliageColorReloadListener`；落叶堆方块注册 `DRY_FOLIAGE_COLOR_RESOLVER` ⇒ **增**，旧包不受影响。
4. **落叶堆物品贴图从方块贴图改为独立物品贴图**：`models/item/leaf_litter.json` 的 layer0 由 `block/leaf_litter` 改为 `item/leaf_litter`，而新 `item/leaf_litter.png` 与 52 的 `block/leaf_litter.png` **逐字节相同** ⇒ 对覆写过方块贴图的旧包是**改**（可等价复制）；同批 4 个 `template_leaf_litter_*.json` 增加 `tintindex: 0`，方块开始受生物群系干叶色染色 ⇒ B 类，无法只从资源侧等价还原。
5. 其余全是引擎内部重构：截图改为 GPU buffer 回读并删除超大截图、纹理生命周期（`AbstractTexture.getId/releaseId` 移除）、字体纹理、`RenderPipelines` 增加 `depthWrite(false)`、羊渲染状态、狼的包移动、装备染色判定。
6. 项目 `case 53` 已依次做绵羊毛改名、落叶堆物品贴图复制与出生蛋重建（`SpawnEggUpgrades`，保留作者双层贴图与染色）；三者均有单元测试（`IntermediateFormat53UpgradeTest`）。`docs/research/migration-gaps.md` 此前「据此生成 undercoat」的结论已按本文档的像素证据更正。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，24 个文件按目录互斥分组：

| 分组 | 数量 | 文件 |
|---|---|---|
| `renderer/`（含 `entity/`、`texture/`） | 12 | BiomeColors、GameRenderer、RenderPipelines、entity/SheepRenderer、entity/WolfRenderer、entity/layers/EquipmentLayerRenderer、entity/layers/SheepWoolLayer、entity/layers/SheepWoolUndercoatLayer（新增）、entity/state/SheepRenderState、texture/AbstractTexture、texture/TextureAtlas、texture/TextureManager |
| 根（`client/`） | 2 | Minecraft、Screenshot |
| `model/geom/` | 2 | LayerDefinitions、ModelLayers |
| `gui/font/` | 2 | FontSet、FontTexture |
| `data/models/` | 2 | BlockModelGenerators、ItemModelGenerators |
| `multiplayer/` | 2 | ClientLevel、chat/report/ReportEnvironment |
| `color/block/` | 1 | BlockColors |
| `resources/` | 1 | DryFoliageColorReloadListener（新增） |

合计 12+2+2+2+2+2+1+1 = 24。

### 1.1 快照与资产差分

用两个官方客户端 JAR 逐文件比对 `assets/**`（sha1）：

- 条目 9419 → 9581：**新增 166 / 删除 4 / 变更 89**。
- 新增 166 = 81 个 `models/item/<mob>_spawn_egg.json` + 81 张 `textures/item/<mob>_spawn_egg.png`（全部 16×16）+ `textures/colormap/dry_foliage.png` + `textures/entity/sheep/sheep_wool.png` + `textures/entity/sheep/sheep_wool_undercoat.png` + `textures/item/leaf_litter.png`。
- 删除 4 = `models/item/template_spawn_egg.json`、`textures/entity/sheep/sheep_fur.png`、`textures/item/spawn_egg.png`、`textures/item/spawn_egg_overlay.png`。
- 变更 89 = 81 个 `items/*_spawn_egg.json` + `lang/en_us.json` + `lang/deprecated.json` + 4 个 `models/block/template_leaf_litter_*.json` + `models/item/leaf_litter.json` + `textures/block/leaf_litter.png`。
- 语言：en_us 7134 → 7137 键（+3 条狼字幕，−0，改值 0）；deprecated.json 的 `removed` 245 → 246、`renamed` 42 → 42。

## 2 变更分类与红线 12–14 判定

### 2.1 出生蛋：双层染色模型 → 每生物扁平贴图（改）

- 52：`items/<mob>_spawn_egg.json` = `{"model":{"type":"minecraft:model","model":"minecraft:item/template_spawn_egg","tints":[{"type":"minecraft:constant","value":c0},{"type":"minecraft:constant","value":c1}]}}`；`template_spawn_egg.json` = `item/generated` + layer0 `item/spawn_egg`、layer1 `item/spawn_egg_overlay`。81 个生物各有一对常量色，`spawn-egg-tints.tsv` 与 25w07a 逐条一致（81/81）。
- 53：`items/<mob>_spawn_egg.json` = `{"model":{"type":"minecraft:model","model":"minecraft:item/<mob>_spawn_egg"}}`；`models/item/<mob>_spawn_egg.json` = `item/generated` + layer0 `item/<mob>_spawn_egg`（81 个全部同构）。
- 53 的 JAR 里 `template_spawn_egg`、`item/spawn_egg`、`spawn_egg_overlay` 已被 0 处引用（MANIFEST 里的命中只是新文件名 `<mob>_spawn_egg.png` 的子串）；52 里只有 `template_spawn_egg.json` 引用两张贴图。
- 判定：**改**。旧包若覆写了模板或两张贴图，其艺术与染色仍可完整保留：重建 `template_spawn_egg.json` 并为每个生物写回带 tints 的 items 条目即可。详见 [spawn-eggs-and-sheep.md](spawn-eggs-and-sheep.md)。

### 2.2 绵羊毛：1 → 2（挪 + 增）

- 52：`textures/entity/sheep/sheep_fur.png`（64×32，6 色灰度调色板）由 `SheepWoolLayer.SHEEP_FUR_LOCATION` 引用（JAR 内只有 `hbi.class` 一处）。
- 53：`sheep_fur.png` 删除，`SheepWoolLayer` 改读 `sheep_wool.png`；新增 `SheepWoolUndercoatLayer` 与 `ModelLayers.SHEEP_WOOL_UNDERCOAT/SHEEP_BABY_WOOL_UNDERCOAT`，读 `sheep_wool_undercoat.png`，只在 `isJebSheep() || woolColor != WHITE` 且非隐形时渲染。53 里 `sheep_fur` 已 0 处引用。
- 逐像素（PIL，RGBA）：`sheep_fur.png` 与 `sheep_wool.png` **逐字节相同**（64×32，0 像素差异）；`sheep_wool_undercoat.png` 与 wool 2048 像素中 2042 不同，两者不透明区交集 372、仅 undercoat 不透明 95，交集内 0 个像素 RGBA 相同 ⇒ **undercoat 是独立新美术，不是 wool 的子集或变体**。
- 判定：`sheep_fur.png` **挪**到 `sheep_wool.png`（含 `.mcmeta` 成对；目标已存在则删旧，红线 13）；`sheep_wool_undercoat.png` 是**增**，红线 12 不创建。详见 [spawn-eggs-and-sheep.md](spawn-eggs-and-sheep.md)。

### 2.3 落叶堆：物品贴图来源变更 + 方块染色（改 + B 类）

- `models/item/leaf_litter.json` 的 layer0 由 `minecraft:block/leaf_litter` 改为 `minecraft:item/leaf_litter`；新增的 `textures/item/leaf_litter.png`（16×16）与 52 的 `textures/block/leaf_litter.png` **逐字节相同**，而 53 的方块贴图本身改了 117 个像素。
- 4 个 `models/block/template_leaf_litter_*.json` 的上下两面新增 `tintindex: 0`；`BlockColors` 为 `Blocks.LEAF_LITTER` 注册 `getAverageDryFoliageColor`（无世界时回退 `-10732494`）。
- 判定：物品贴图是**改**，可等价迁移（把作者覆写的方块贴图复制到 `item/leaf_litter.png`）；方块染色是 B 类原版模型变更，只有新增模型覆写才能去掉 tint，项目不自动创建 ⇒ 不迁移并记录。详见 [leaf-litter-and-dry-foliage.md](leaf-litter-and-dry-foliage.md)。

### 2.4 干叶颜色图（增）

`textures/colormap/dry_foliage.png`（256×256 RGB）由新增的 `DryFoliageColorReloadListener` 读取（`LegacyStuffWrapper.getPixels` → `DryFoliageColor.init`），`BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER` 与 `ClientLevel` 的 tint cache 配套。旧包没有这个文件，**增**，红线 12 不补齐。

### 2.5 零迁移项

| 变化 | 原因 |
|---|---|
| `textures/block/leaf_litter.png` 原版美术更新（117 像素） | 路径不变，旧包覆写仍生效 |
| `lang/en_us.json` +3 条狼字幕、`deprecated.json` 记录 | 原版语言数据，旧包无对应键 |
| `Screenshot` 改为 GPU buffer 回读、删除 `grabHugeScreenshot` 与 TGA 写入器 | 引擎截图实现，无资源路径 |
| `AbstractTexture.getId/releaseId` 移除、`TextureManager` 不再 `releaseId`、`FontSet/FontTexture/TextureAtlas` 的 `writeAsPNG` 新签名 | 纹理生命周期内部重构 |
| `RenderPipelines` 的 outline 与后处理 snippet 增加 `depthWrite(false)` | 引擎管线状态 |
| `EquipmentLayerRenderer` 不再先判 `ItemTags.DYEABLE`、`SheepRenderState` 收敛 jeb 染色、`WolfRenderer` 改用 `animal.wolf.Wolf` | 纯 Java 行为/包移动 |
| `BlockModelGenerators/ItemModelGenerators` 的出生蛋与落叶堆生成改动 | 数据生成器（开发期工具），不进入客户端资源 |

## 3 子文档索引

| 文档 | 内容 |
|---|---|
| [spawn-eggs-and-sheep.md](spawn-eggs-and-sheep.md) | 出生蛋双层→扁平的证据与迁移边界；绵羊毛 1→2 的逐像素证据、undercoat 判定 |
| [leaf-litter-and-dry-foliage.md](leaf-litter-and-dry-foliage.md) | 落叶堆物品贴图与方块染色；干叶颜色图的加载链 |
| [java-render-texture-refactors.md](java-render-texture-refactors.md) | 截图、纹理/字体生命周期、渲染管线、羊/狼/装备渲染的 Java 重构 |

## 4 迁移实现对比

项目 `PackFormatHistory.FORMATS` 已含 53；`IntermediatePackUpgrades.apply` 的 `case 53` 依次调用 `moveTexturePairs`（`sheep_fur` → `sheep_wool`，目标被占用时删旧）、`copyLeafLitterItemTexture` 与 `SpawnEggUpgrades.apply`。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| 出生蛋 template + 双贴图删除、items 改扁平 | 改 | 能（保留旧双层定义） | 已实现（`SpawnEggUpgrades`：重建 template、按 tints 表写回 81 个 items 条目；有单元测试） |
| `sheep_fur.png` → `sheep_wool.png` | 挪 | 能（逐字节相同） | 已实现（`moveTexturePairs`，PNG 与 `.mcmeta` 成对；目标已存在则删旧并告警） |
| `sheep_wool_undercoat.png` | 增 | 不需要 | 无需迁移（红线 12） |
| `models/item/leaf_litter.json` 的 layer0 → `item/leaf_litter` | 改 | 能（新图 = 旧方块图） | 已实现（`copyLeafLitterItemTexture`：复制作者方块贴图到物品路径；物品模型或物品贴图已被作者覆写时跳过） |
| `template_leaf_litter_*.json` 的 `tintindex` | 改（B 类） | 无法只从资源侧等价还原 | 不迁移（记录） |
| `dry_foliage.png` 颜色图 | 增 | 不需要 | 无需迁移 |
| 落叶堆方块美术、语言键、Java 重构 | 零路径 / 引擎 | 不需要 | 无需迁移 |

### 4.1 结论

- 出生蛋已用「保留旧定义」的方式实现：不预烘焙 81 张新图，而是让作者的 `spawn_egg.png` + `spawn_egg_overlay.png` 继续被自建的模板消费，染色表取自 25w07a 原版常量（81/81 校验一致）。拒绝条件见 [spawn-eggs-and-sheep.md](spawn-eggs-and-sheep.md) §1.5。
- 绵羊毛改名与落叶堆物品贴图都是「路径/引用变更、内容可原样搬运」的 A 类，已按红线 13 的「挪/改」实现：前者成对移动（目标被占用时删旧），后者只在作者未自行适配物品模型/贴图时复制。
- `sheep_wool_undercoat.png` 不能由作者 wool 生成：它与 wool 的美术完全不同，生成它等于伪造新素材（红线 12）。`docs/research/migration-gaps.md` 的 53 行已按本文档更正。

## 5 观察项

1. undercoat 只在染毛或 jeb 羊上渲染，且使用与 wool 不同的烘焙层；旧包只覆写 `sheep_fur.png` 时，改名后的 wool 完全保留，undercoat 仍是原版。
2. `SpawnEggUpgrades` 要求 base 与 overlay 两张贴图都存在且大小写精确；只覆写其中一张、存在自定义 `atlases/{blocks,items}.json`、`pack.mcmeta` 带 `filter` 或覆写 `item/generated` 时只告警保留，不做半套迁移。
3. 出生蛋迁移会检查动画边车与帧尺寸预算；目标条目已存在（作者提前适配）时跳过该生物。
4. 落叶堆的 `tintindex` 会让旧包覆写的方块贴图整体乘上生物群系干叶色；这是原版模型变化，不是加载失败。
5. `textures/colormap/dry_foliage.png` 是 RGB（无 alpha），与老 `foliage.png` 的色彩图读取方式一致。
