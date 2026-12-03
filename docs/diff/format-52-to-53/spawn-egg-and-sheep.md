# 刷怪蛋与绵羊羊毛：52 → 53 的逐条对照

本文是 [format-52-to-53/README.md](README.md) 的子文档，聚焦本边界两条真正影响资源包作者的定义变更：

1. 刷怪蛋从「共享双层贴图 + `items/` 常量染色」改为「81 张逐生物成品图 + 81 份独立模型」；
2. 绵羊羊毛贴图 `sheep_fur.png` → `sheep_wool.png`（纯改名）与新增的 `sheep_wool_undercoat.png`。

证据来源：补丁 [refer/diff/52-53.patch](../../../refer/diff/52-53.patch)、25w07a / 25w08a 官方客户端 JAR 全量条目比对与 PNG 解码、以及项目内 [SpawnEggUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java) 与 [spawn-egg-tints.tsv](../../../src/main/resources/viarp/migrations/intermediate/spawn-egg-tints.tsv)。

---

## 1. 刷怪蛋：52 的合法写法

52（25w07a）里一个刷怪蛋由**三层**共同构成，作者可以合法覆写其中任意一层：

### 1.1 `items/<id>_spawn_egg.json`（物品入口，81 个）

```json
{
  "model": {
    "type": "minecraft:model",
    "model": "minecraft:item/template_spawn_egg",
    "tints": [
      { "type": "minecraft:constant", "value": -16721153 },
      { "type": "minecraft:constant", "value": -16732673 }
    ]
  }
}
```

上面是 `allay_spawn_egg` 的实测原文（25w07a JAR）。两个 `minecraft:constant` tint 按顺序作用到模型的 `layer0` 与 `layer1`。

### 1.2 `models/item/template_spawn_egg.json`（共享几何，1 个）

```json
{
  "parent": "item/generated",
  "textures": {
    "layer0": "item/spawn_egg",
    "layer1": "item/spawn_egg_overlay"
  }
}
```

### 1.3 两张共享贴图

| 文件 | 尺寸 | 色数 |
| :--- | :--- | :--- |
| `textures/item/spawn_egg.png` | 16×16 | 26 |
| `textures/item/spawn_egg_overlay.png` | 16×16 | 61 |

> 染色是**渲染期**的乘法：同一张 `spawn_egg.png` 配不同 tint 变成不同生物蛋。作者改这张图，等于一次性改掉 81 个蛋的底图；改 overlay 同理。

---

## 2. 刷怪蛋：53 的新形态

25w08a 把上面三层全部替换：

| 层 | 52 | 53 |
| :--- | :--- | :--- |
| 物品入口 | `items/<id>_spawn_egg.json` 带 `tints` | 同名同路径，**删掉整个 `tints` 数组**，`model` 改指 `minecraft:item/<id>_spawn_egg` |
| 模型 | 1 份共享模板 | 81 份 `models/item/<id>_spawn_egg.json`，内容统一为 `parent=minecraft:item/generated` + 单层 `layer0=minecraft:item/<id>_spawn_egg` |
| 贴图 | 2 张共享图层 | 81 张 16×16 成品图，颜色已烘焙 |

补丁侧的对应改动：`ItemModelGenerators.generateSpawnEgg(Item, int, int)` 整体删除（[补丁 :312-315](../../../refer/diff/52-53.patch#L312-L315)），81 处调用（[补丁 :324-404](../../../refer/diff/52-53.patch#L324-L404)）逐个替换为：

```java
this.generateFlatItem(Items.ARMADILLO_SPAWN_EGG, ModelTemplates.FLAT_ITEM);
// …其余 80 个同类
```

`generateFlatItem` 生成的就是「单层 `item/generated` + `layer0=<id>`」——与 81 份 `models/item/*_spawn_egg.json` 的实测内容一致。

---

## 3. 旧包覆写在 53 的消费者：全部归零

这是判定「必须迁移」而不是「可以保留」的关键。对 25w08a JAR 做了三组探针（python `zipfile` 逐条目扫描）：

| 探针 | 25w07a | 25w08a |
| :--- | :--- | :--- |
| `assets/**/*.json` 内容含 `item/spawn_egg` 或 `template_spawn_egg` | 82 条（`template_spawn_egg.json` + 81 个 `items/*.json`） | **0 条** |
| `.class` 常量池含 `item/spawn_egg` 或 `template_spawn_egg` | 1 个（`frh.class`） | **0 个** |
| `models/item/template_spawn_egg.json` 存在 | 是 | 否 |
| `textures/item/spawn_egg.png` / `spawn_egg_overlay.png` 存在 | 是 / 是 | 否 / 否 |

> 注意 `items/*_spawn_egg.json` 在 53 仍然存在（81 个），只是**不再引用旧模板与旧图层**。所以旧包里的 `items/*.json` 覆写并非直接失效——它仍然生效，但指向的 `template_spawn_egg` 已不存在，模型解析失败会让该蛋变成紫黑方块；而只覆写贴图的包则是「文件在、无引用」。两种写法都需要处理。

---

## 4. 项目做法：反向重建 53 的入口，不拆图

### 4.1 核心思路

项目不去把这 81 个蛋拆成 81 张成品图（那会永久丢失作者的染色意图），而是**在 53 里重建 52 的绘制配方**：`items/*.json` 仍是数据驱动入口、`minecraft:constant` tint 仍被注册，因此「两层贴图 + 两个常量 tint」可以在 53 完整表达。

**关键前提已实测**：25w08a 的 tint 类型注册类（`fre.class`）常量池里仍是 `constant` / `grass` / `map_color` 三项，与 25w07a（`fqz.class`）完全一致 —— `minecraft:constant` 在 53 没有被移除。

### 4.2 产出

对每个未被占用的蛋 ID：

1. 写 `assets/minecraft/items/<id>.json`：

```json
{"model":{"type":"minecraft:model","model":"minecraft:item/template_spawn_egg","tints":[{"type":"minecraft:constant","value":A},{"type":"minecraft:constant","value":B}]}}
```

2. 若包内没有模板，重建 `assets/minecraft/models/item/template_spawn_egg.json`：

```json
{"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/spawn_egg","layer1":"minecraft:item/spawn_egg_overlay"}}
```

**不产出**逐生物 `models/item/<id>_spawn_egg.json` 与 `textures/item/<id>_spawn_egg.png`。作者原有的两张 PNG 原样留在原地继续被引用。

### 4.3 八条放弃条件（宁可不动，也不改坏）

按 [SpawnEggUpgrades.java:44-109](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L44-L109) 的实际顺序：

| # | 条件 | 判定依据 | 后果 |
| :--- | :--- | :--- | :--- |
| 1 | 四张旧资源全不存在 | `names.occupied` 四次全 false | 直接返回，零成本 |
| 2 | 两张 PNG 非大小写精确 / 父目录有冲突 | `exactFile` + `safeParents` | 保留原样 + 警告 |
| 3 | 包里自带 `atlases/blocks.json` 或 `atlases/items.json` | `occupied` | 放弃（无法验证 sprite 来源） |
| 4 | `pack.mcmeta` 读不出或含 `filter` | `readObject` / `containsKey("filter")` | 放弃（无法验证模板/atlas 可见性） |
| 5 | 覆写了 `models/item/generated.json` | `occupied` | 放弃（无法验证旧的 `item/generated` 几何） |
| 6 | 已有模板但非「可验证双层」 | `verifiedTemplate` | 放弃 |
| 7 | 某个蛋 ID 的 `items/`/`models/item/`/`textures/item/` 已被占用 | 三次 `occupied` | 跳过该 ID，其余继续 |
| 8 | 两张图帧尺寸不等或不可解析 | `textureFrame` 的预算校验 | 放弃 |

第 6 条的 `verifiedTemplate` 判据（[SpawnEggUpgrades.java:111-119](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L111-L119)）：`model.size() == 2`、`parent` 是 `item/generated` 或 `minecraft:item/generated`、`textures` 恰好两个键且 `layer0`/`layer1` 分别等于 `item/spawn_egg`/`item/spawn_egg_overlay`（允许带 `minecraft:` 前缀）。

第 8 条的预算（[SpawnEggUpgrades.java:36-38](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L36-L38)）：`MAX_TEXTURE_PIXELS = 1024×1024`、`MAX_METADATA_BYTES = 64KiB`、`MAX_FRAMES = 4096`；边车只允许 `texture.blur` / `texture.clamp` 两个布尔字段与标准 `animation` 字段（`width`/`height`/`frametime`/`interpolate`/`frames`），其余一律判为不可验证。

### 4.4 tint 取值表

[spawn-egg-tints.tsv](../../../src/main/resources/viarp/migrations/intermediate/spawn-egg-tints.tsv)（84 行 = 3 行注释 + 81 行数据），首两行注释：

```text
# 25w07a (resource pack format 52); 81 vanilla item IDs and opaque signed ARGB constants.
# Source: ...
```

取值规则：`原版 tint 值（0x00RRGGBB）| 0xFF000000`，转成有符号 int。实测两例：

| TSV 行 | 52 补丁原文 | 换算 |
| :--- | :--- | :--- |
| `sheep_spawn_egg	-1579033	-19019` | `generateSpawnEgg(Items.SHEEP_SPAWN_EGG, 15198183, 16758197)` | `15198183 - 16777216 = -1579033`；`16758197 - 16777216 = -19019` |
| `allay_spawn_egg`（JAR 实测 `-16721153` / `-16732673`） | 对应 `generateSpawnEgg(Items.ALLAY_SPAWN_EGG, 56063, 44543)` | `56063 - 16777216 = -16721153`；`44543 - 16777216 = -16732673` |

加载时校验（[SpawnEggUpgrades.java:227-258](../../../src/main/java/top/syshub/viarp/convert/intermediate/SpawnEggUpgrades.java#L227-L258)）：行数必须恰好 **81**、每行 3 列、ID 必须匹配 `[a-z0-9_]+_spawn_egg`、两个值 `>>> 24 == 255`（不透明）、ID 不得重复。任一不满足即抛 `IOException`（属实现侧资源损坏，不是用户包的问题）。

> ARGB 必须不透明是必要的：`minecraft:constant` tint 与纹理 RGBA 相乘，tint 的 alpha 会成为最终 alpha；`0x00RRGGBB` 会让整只蛋透明。

---

## 5. 绵羊羊毛：`sheep_fur` → `sheep_wool`

### 5.1 纯改名，像素完全一致

| 项目 | 25w07a | 25w08a |
| :--- | :--- | :--- |
| 路径 | `textures/entity/sheep/sheep_fur.png` | `textures/entity/sheep/sheep_wool.png` |
| 尺寸 | 64×32 | 64×32 |
| 色数 | 6 | 6 |
| 像素 | 基准 | `convert("RGBA").tobytes()` **完全相等** |
| 消费类 | `hbi.class`（`SHEEP_FUR_LOCATION`） | `hbn.class`（`SHEEP_WOOL_LOCATION`） |
| 补丁行号 | [补丁 :718-719](../../../refer/diff/52-53.patch#L718-L719) | |

⇒ 这是可以直接 `moveTexturePairs` 的一对，不存在 50 节点（猪牛 64×32 → 64×64）那种 UV 重排问题。

### 5.2 新增的 undercoat 层

`textures/entity/sheep/sheep_wool_undercoat.png`（64×32、6 色，**像素与 `sheep_wool` 不同**）由新增的 `SheepWoolUndercoatLayer`（[补丁 :755-790](../../../refer/diff/52-53.patch#L755-L790)）绘制：

```java
public void render(...) {
   if (!sheepRenderState.isInvisible && (sheepRenderState.isJebSheep() || sheepRenderState.woolColor != DyeColor.WHITE)) {
      EntityModel<SheepRenderState> entityModel = sheepRenderState.isBaby ? this.babyModel : this.adultModel;
      coloredCutoutModelCopyLayerRender(entityModel, SHEEP_WOOL_UNDERCOAT_LOCATION, ...);
   }
}
```

- 模型层：`ModelLayers.SHEEP_WOOL_UNDERCOAT` = `register("sheep", "wool_undercoat")`、`SHEEP_BABY_WOOL_UNDERCOAT` = `register("sheep_baby", "wool_undercoat")`（[补丁 :540-551](../../../refer/diff/52-53.patch#L540-L551)）。
- 几何：两者都复用 `layerDefinition41`（羊本体），**不是**羊毛的膨胀模型（`layerDefinition42`）—— 见 [补丁 :528-539](../../../refer/diff/52-53.patch#L528-L539)。
- 绘制顺序：`SheepRenderer` 构造器里 `addLayer(new SheepWoolUndercoatLayer(...))` **在** `addLayer(new SheepWoolLayer(...))` **之前**（[补丁 :654-672](../../../refer/diff/52-53.patch#L654-L672)），即先画内层再画外层。

⇒ 按红线 12，这是新版本新增的渲染层，旧包无法表达也无需表达；不迁移。但排查「染色绵羊颜色不对」时必须先想到这一层：作者只改了 `sheep_wool.png`，非白色绵羊的 undercoat 仍来自原版。

### 5.3 `jeb_` 彩虹逻辑的搬家

52 在图层里做逐帧插值（`SheepWoolLayer` 里的 `DyeColor.values().length` 轮换 + `ARGB.lerp`），53 搬到 `SheepRenderState.getWoolColor()` / `isJebSheep()`（[补丁 :794](../../../refer/diff/52-53.patch#L794) 起），图层只负责取色。这是纯代码位置变更，**不影响贴图定义**：`jeb_` 的实现仍然是把贴图按颜色乘法染色，作者的自定义羊毛图照旧被染色。

---

## 6. 结论速查

| 变更 | 类别 | 目标版本实际行为 | 项目处置 |
| :--- | :--- | :--- | :--- |
| `spawn_egg.png` / `spawn_egg_overlay.png` / `template_spawn_egg.json` 被删 | B 类死文件 | JSON 引用 0 条、class 引用 0 个 | **已实现**：保留作者两层图，重建 `items/<id>.json` 与模板 |
| 81 个 `textures/item/*_spawn_egg.png` + 81 个 `models/item/*_spawn_egg.json` 新增 | 原版新资产 | 原版自带图被作者的两层图覆盖后不再参与 | 不复制、不伪造 |
| `sheep_fur.png` → `sheep_wool.png` | A 类纯改名 | `SheepWoolLayer` 只读新路径 | **缺口**（建议并入 `case 53` 的 `moveTexturePairs`） |
| `sheep_wool_undercoat.png` 新增 | 红线 12 新增 | 仅在 `jeb_` 或非白羊毛时绘制 | 不迁移 |
