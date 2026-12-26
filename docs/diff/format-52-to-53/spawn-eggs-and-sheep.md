# 出生蛋与绵羊毛（52 → 53）

> 本文只记录两种「原版内容定义被重写」的资源变化：出生蛋的双层模型与绵羊毛的 1 → 2 拆分。行号均指 `refer/diff/52-53.patch`。

## 1 出生蛋：双层通用模型 → 每生物扁平模型

### 1.1 52 的定义链

- `assets/minecraft/items/<mob>_spawn_egg.json`（81 个）：

```json
{"model":{"type":"minecraft:model","model":"minecraft:item/template_spawn_egg",
 "tints":[{"type":"minecraft:constant","value":c0},{"type":"minecraft:constant","value":c1}]}}
```

- `assets/minecraft/models/item/template_spawn_egg.json`：

```json
{"parent":"item/generated","textures":{"layer0":"item/spawn_egg","layer1":"item/spawn_egg_overlay"}}
```

- `textures/item/spawn_egg.png`（16×16，调色板）是蛋底色，`spawn_egg_overlay.png`（16×16，RGBA）是斑点；`item/generated` 按层顺序绘制，layer0 乘 `c0`、layer1 乘 `c1`。
- 81 个生物的常量色来自 25w07a 的 `ItemModelGenerators.generateSpawnEgg`（补丁 :312 删除该方法，:324-404 删除 81 行调用）；项目 `spawn-egg-tints.tsv` 与 JAR 内 81 条 tints 逐条一致（81/81）。

### 1.2 53 的定义链

- `items/<mob>_spawn_egg.json` → `{"model":{"type":"minecraft:model","model":"minecraft:item/<mob>_spawn_egg"}}`（81 个全部同构，无 tints）。
- `models/item/<mob>_spawn_egg.json` → `item/generated` + `layer0: minecraft:item/<mob>_spawn_egg`（81 个全部同构）。
- `textures/item/<mob>_spawn_egg.png`：81 张，全部 16×16 调色板。
- `models/item/template_spawn_egg.json`、`textures/item/spawn_egg.png`、`spawn_egg_overlay.png` 从原版删除；53 的 JAR 内对这三个名字的引用为 0（MANIFEST 里的命中只是新文件名 `<mob>_spawn_egg.png` 的子串）。

### 1.3 为什么旧定义仍可自洽

物品模型是数据驱动的：`items/<mob>_spawn_egg.json` 指向哪个模型、该模型的 `layer0/layer1` 指向哪张图，都由 JSON 决定。原版删掉 `template_spawn_egg` 不代表资源包里不能提供同名模型；只要包内同时存在模板、两张贴图和引用模板的 items 条目，旧外观（含染色）就完全照旧。反之，只保留贴图而不重建模板与条目，三张文件都会变成无消费者的死文件，蛋回到原版新外观。

### 1.4 迁移判定：改

- 若包覆写了 `template_spawn_egg.json` 或两张贴图中的任意一张：先确保模板存在且是已验证的双层模型（否则告警），再为每个生物写回 `items/<mob>_spawn_egg.json` 的 tints 版本。
- 作者已经提前适配的路径（新的 items 条目、新模型或新贴图已存在）必须跳过，不覆盖。
- 只有模板、没有贴图的包：模板是死文件，可删并告警；只有一张贴图的包无法构成双层模型，只能告警保留。

### 1.5 项目实现

`IntermediatePackUpgrades.java` 的 `case 53`（:232-234）调用 `SpawnEggUpgrades.apply(workspace)`（`core/src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java`）：

- 只有 `spawn_egg.png` 或 `spawn_egg_overlay.png`（含 `.mcmeta`）被占用时才启动。
- 要求两张贴图都存在、大小写精确、父目录无冲突；拒绝覆写了 `atlases/blocks.json` 或 `atlases/items.json`、`pack.mcmeta` 带 `filter`、`models/item/generated.json` 的包（无法验证精灵来源或双层几何）。
- 模板缺失时写入与 52 原版相同的模板；模板已存在时必须是 `item/generated` + 两层原版贴图的已验证形态。
- 从 `spawn-egg-tints.tsv`（81 条，带 25w07a 客户端 sha1 注释）读取常量色；目标 items 条目、模型或贴图已被占用就跳过该生物。
- 贴图带 `.mcmeta` 时检查 section 字段、帧尺寸、帧数与 `frames` 索引，并做一次有预算的解码，不写回用户图像。
- 单元测试：`core/src/test/java/top/syshub/viarp/convert/IntermediateFormat53UpgradeTest.java`（重建模板与 items 条目、只有一张贴图时告警不迁移）。

### 1.6 已知边界

- 只覆写模板而不覆写贴图的包不会被处理，模板留在包里成为死文件。
- 迁移不删除作者的旧贴图，因为迁移后它们仍被自建模板消费；这是「改」而不是「挪」。
- 原版 81 张新贴图属于**增**，项目不创建、不覆盖。

## 2 绵羊毛：1 张 → 2 张

### 2.1 52 的消费链

`SheepWoolLayer.SHEEP_FUR_LOCATION = textures/entity/sheep/sheep_fur.png`（补丁 :718 删除）；52 的 JAR 里只有 `hbi.class`（SheepWoolLayer）引用它。jeb 染色逻辑也在该图层里（:733 起整段删除）。

### 2.2 53 的消费链

- `SheepWoolLayer` 改读 `textures/entity/sheep/sheep_wool.png`（:719）。
- 新增 `SheepWoolUndercoatLayer`（:755 起）：读 `textures/entity/sheep/sheep_wool_undercoat.png`，只在 `!isInvisible && (isJebSheep() || woolColor != DyeColor.WHITE)` 时渲染。
- 新增 `ModelLayers.SHEEP_WOOL_UNDERCOAT` 与 `SHEEP_BABY_WOOL_UNDERCOAT`（:547-548），烘焙层分别对应成人/幼年（LayerDefinitions :535-536）。
- jeb 染色移到 `SheepRenderState.getWoolColor()/isJebSheep()`（:811-829），两层共用。

### 2.3 逐像素证据（PIL，RGBA，64×32）

| 对比 | 结果 |
|---|---|
| 52 `sheep_fur.png` vs 53 `sheep_wool.png` | 字节完全相同，0 像素差异 |
| 53 `sheep_wool.png` vs `sheep_wool_undercoat.png` | 2048 像素中 2042 不同 |
| 两者不透明区 | 交集 372；仅 undercoat 不透明 95；交集内 RGBA 相同 0 |

结论：`sheep_wool_undercoat.png` 是独立的新美术（内层短毛），不是 wool 的子集、翻版或透明化版本。

### 2.4 迁移判定

- `sheep_fur.png` → `sheep_wool.png`：**挪**（内容完全相同）。`.mcmeta` 成对搬运；目标已存在说明作者提前适配，删旧文件（红线 13）。
- `sheep_wool_undercoat.png`：**增**。红线 12 不创建；把作者 wool 复制成 undercoat 会伪造一张原版并不存在的美术，不能做。

### 2.5 项目实现

`case 53` 目前只调用 `SpawnEggUpgrades`，没有羊毛改名。`docs/research/migration-gaps.md` 的 53 行此前写「可纯改名并据此生成 undercoat」，后半句已被 §2.3 的像素证据否定，应只保留改名。
