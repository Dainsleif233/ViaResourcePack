# 落叶堆与干叶颜色（52 → 53）

> 本文覆盖 `leaf_litter` 的物品贴图来源变更、方块染色新增，以及干叶颜色图。行号指 `refer/diff/52-53.patch`。

## 1 落叶堆物品贴图：block → item（改，可等价迁移）

- 52：`models/item/leaf_litter.json` = `item/generated` + `layer0: minecraft:block/leaf_litter`。物品与方块共用同一张 16×16 贴图。
- 53：同一文件的 `layer0` 改为 `minecraft:item/leaf_litter`；新增 `textures/item/leaf_litter.png`。
- 逐字节证据：53 的 `item/leaf_litter.png` 与 **52** 的 `block/leaf_litter.png` 完全相同；与 53 的方块贴图不同（后者改了 117 个像素）。
- 含义：这是「物品贴图从方块路径搬到物品路径」。旧包若覆写了 `textures/block/leaf_litter.png`，它过去同时影响方块与物品；53 之后只影响方块，物品会显示原版新图。
- 迁移：当包覆写了方块贴图、且没有提供 `item/leaf_litter.png`、也没有覆写 `models/item/leaf_litter.json` 时，把作者的方块贴图复制到 `textures/item/leaf_litter.png`（`.mcmeta` 成对）。目标已存在则跳过（作者已适配）。这是**改**，不是纯挪：方块路径仍被方块消费。

## 2 落叶堆方块染色（B 类，不可从资源侧等价还原）

- 4 个 `models/block/template_leaf_litter_*.json` 的 up/down 面新增 `"tintindex": 0`。
- `BlockColors` 为 `Blocks.LEAF_LITTER` 注册 `BiomeColors.getAverageDryFoliageColor`（:283-287），无世界时回退常量 `-10732494`。
- `BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER = (biome, d, e) -> biome.getDryFoliageColor()`（:584），`ClientLevel` 为其建立 BlockTintCache（:559）。
- 影响：旧包覆写的方块贴图现在会被生物群系干叶色相乘。贴图本身没有变化，变化的是原版模型的 tint 声明。
- 为什么不能自动还原：要去掉 tint，只能给包新增 4 个 `template_leaf_litter_*.json` 覆写（或改写方块模型链），这是**增**新文件；红线 12 不允许。作者若在意，可自行覆写模板。项目不处理，只在文档记录。

## 3 干叶颜色图（增）

- 新增 `textures/colormap/dry_foliage.png`：256×256，RGB（无 alpha），与老 `foliage.png` 同类的色彩图。
- 新增 `DryFoliageColorReloadListener`（:892 起）：`SimplePreparableReloadListener<int[]>`，从 `textures/colormap/dry_foliage.png` 读像素（`LegacyStuffWrapper.getPixels`）并调用 `DryFoliageColor.init`；读取失败抛 `IllegalStateException("Failed to load dry foliage color texture")`。
- `Minecraft` 在启动时注册该监听器（:28）。
- 旧包没有这个文件，属于**增**；红线 12 不补齐，交由原版兜底。

## 4 证据汇总

| 项 | 52 | 53 | 判定 |
|---|---|---|---|
| `models/item/leaf_litter.json` | layer0 = block/leaf_litter | layer0 = item/leaf_litter | 改（可迁） |
| `textures/item/leaf_litter.png` | 不存在 | 与 52 方块贴图逐字节相同 | 改的目标 |
| `textures/block/leaf_litter.png` | 16×16 | 同尺寸，117 像素不同 | 原版美术更新，路径不变 |
| `template_leaf_litter_*.json` | 无 tintindex | up/down 加 tintindex 0 | B 类，不迁移 |
| `textures/colormap/dry_foliage.png` | 不存在 | 256×256 RGB | 增 |
