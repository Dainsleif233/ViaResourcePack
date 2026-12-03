# `items/` 入口：1385 个 `items/*.json` 与 816 个被删的 `models/item/*.json`

上级文档：[format-43-to-44/README.md](README.md)。本文件只谈**物品模型入口**这条边界，含加载链字节码证据、1385 个入口的逐类拆解、816 个被删模型的三分类、`overrides` 字段失效的确证，以及随包表 `item-entrypoints-44.txt` 与官方 JAR 的 1385/1385 对账。

证据来源：`24w44a`（sha1 `aee14fb6019ac3460574eaecdad3b66a96dfd6e6`）与 `24w45a`（sha1 `4db71417912fdd7be8aed0792bc09dc70e505ff5`）两个客户端 JAR 的 zipfile 全量遍历 + 逐文件字节比对；[refer/diff/43-44.patch](../../../refer/diff/43-44.patch) 的 `ItemStackModelLoader`/`ClientItem`/`ItemModels`/`ModelBakery`/`ModelDiscovery`/`BlockModel` 段。

---

## 1. 加载链：`items/*.json` 怎么被读进来

| 环节 | 类 / 方法 | 证据 |
| :--- | :--- | :--- |
| 枚举文件 | `ItemStackModelLoader.ITEM_MODEL_LISTER = FileToIdConverter.json("items")` | [补丁 :21754](../../../refer/diff/43-44.patch#L21754) |
| 遍历 | `listMatchingResources(PackType.CLIENT_RESOURCES, ITEM_MODEL_LISTER::idToFile, ...)` → `ITEM_MODEL_LISTER.fileToId(resourceLocation)` | 同上 |
| 解析 | `ClientItem.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader))` | 同上 |
| 失败日志 | `"Couldn't parse item model '{}' from pack '{}': {}"`（error）/ `"Failed to open item model {} from pack '{}'"`（warn） | 同上 |
| 结构 | `record ClientItem(Unbaked model)`，`CODEC` 只认字段 `"model"` | [补丁 :17783](../../../refer/diff/43-44.patch#L17783) |
| 类型分派 | `ItemModels.CODEC = ID_MAPPER.codec(ResourceLocation.CODEC).dispatch(Unbaked::type, ...)`；`bootstrap()` 注册 7 种 | [补丁 :18188](../../../refer/diff/43-44.patch#L18188) |
| 烘焙 | `ModelBakery.bakeModels` 返回 `BakingResult(missingModel, blockStateModels, missingItemModel, itemStackModels)`，item 走 `ItemModel.Unbaked.bake(BakingContext)`，失败 `"Unable to bake item model: '{}'"`（warn） | [补丁 :21990](../../../refer/diff/43-44.patch#L21990) |
| 取用 | `public ItemModel getItemModel(ResourceLocation)` = `bakedItemStackModels.getOrDefault(resourceLocation, missingItemModel)` | [补丁 :22345-22346](../../../refer/diff/43-44.patch#L22345-L22346) |
| 解析到具体堆栈 | `ItemModelResolver.appendItemLayers` 取 `itemStack.get(DataComponents.ITEM_MODEL)`，非 null 则 `this.modelGetter.apply(id).update(state, stack, this, ctx, level, entity, seed)` | [补丁 :18102](../../../refer/diff/43-44.patch#L18102) |

`ItemModels.bootstrap()` 注册的 **7 种类型**：`minecraft:model` / `minecraft:range_dispatch` / `minecraft:special` / `minecraft:composite` / `minecraft:bundle/selected_item` / `minecraft:select` / `minecraft:condition`。

> **关键**：`items/` 是**按文件路径取 id** 的（`items/diamond_sword.json` ⇒ id `minecraft:diamond_sword`），`Unbaked::type` 只决定内层模型怎么烘焙；`items/` 里不需要写物品 id。这也意味着**一个物品只能有一个入口文件**，作者无法用两个文件叠加。

---

## 2. 1385 个入口的实测分布

按 `model.type` 计数（对 24w45a 全量 `items/*.json` 解析 JSON 后 `Counter`）：

| `model.type` | 数量 | 结构要点 |
| :--- | ---: | :--- |
| `minecraft:model` | **1266** | 其中 1164 个只有 `model`（+可选 `tints`）；**102 个带 `tints` 数组** |
| `minecraft:special` | 59 | 有状态的方块实体/BEWLR 类物品（箱子、潜影盒、床、旗帜、告示牌、盾、三叉戟、头盔类） |
| `minecraft:select` | 47 | 按 `trim_material`（25 节点）、`display_context`（19）、`block_state`（3）、`charge_type`（1）选子模型 |
| `minecraft:condition` | 10 | 顶层 10 个物品：`using_item`（bow/crossbow/shield/goat_horn）、`broken`（elytra）、`xmas`（chest/trapped_chest）、`has_component`（compass/wolf_armor）、`fishing_rod/cast`（fishing_rod） |
| `minecraft:range_dispatch` | 3 | `clock`（`minecraft:time`）、`recovery_compass`（`minecraft:compass`）、`brush`（`minecraft:use_cycle`） |

> 递归展开后（含所有子模型）还有 `minecraft:composite` 17 个与 `minecraft:bundle/selected_item` 17 个，以及 `range_dispatch` 的 `crossbow/pull`、`use_duration`、`use_cycle` 分支 —— 它们都嵌在其它类型节点里，不是顶层入口。

`minecraft:model` 的两种形态（实样，已从 JAR 原样取出）：

```json
// items/cow_spawn_egg.json —— 带 tints（继承 spawn egg 的双色）
{"model":{"type":"minecraft:model","model":"minecraft:item/template_spawn_egg",
          "tints":[{"type":"minecraft:constant","value":-12306906},
                   {"type":"minecraft:constant","value":-6184543}]}}

// items/potion.json —— tints 由 potion 颜色源提供
{"model":{"type":"minecraft:model","model":"minecraft:item/potion",
          "tints":[{"type":"minecraft:potion","default":-13083194}]}}
```

**`items/chest.json` 的真实内容**（condition 用 `xmas` 而非 `has_component`，且 `special` 的 `model` 里有 `texture` 字段）：

```json
{"model":{"type":"minecraft:condition","property":"minecraft:xmas",
  "on_false":{"type":"minecraft:special","base":"minecraft:item/chest",
              "model":{"type":"minecraft:chest","texture":"minecraft:normal"}},
  "on_true": {"type":"minecraft:special","base":"minecraft:item/chest",
              "model":{"type":"minecraft:chest","texture":"minecraft:christmas"}}}}
```

**`items/beehive.json`** —— `select` 的属性值是 `minecraft:block_state`，具体方块属性名放在另一个字段 `block_state_property` 里：

```json
{"model":{"type":"minecraft:select","property":"minecraft:block_state",
  "block_state_property":"honey_level",
  "cases":[{"when":"5","model":{"type":"minecraft:model","model":"minecraft:block/beehive_honey"}}],
  "fallback":{"type":"minecraft:model","model":"minecraft:block/beehive_empty"}}}
```

**`items/elytra.json`** —— `condition` 指向的正是 §6.1 那个改名后的模型：

```json
{"model":{"type":"minecraft:condition","property":"minecraft:broken",
  "on_false":{"type":"minecraft:model","model":"minecraft:item/elytra"},
  "on_true": {"type":"minecraft:model","model":"minecraft:item/elytra_broken"}}}
```

**`tints` 是 `ItemColors` 的 JSON 化替身。** 补丁删掉 `color/ItemColor.java` 与 `color/ItemColors.java`，新增 `color/item/{ItemTintSource,ItemTintSources,Constant,Dye,Firework,GrassColorSource,MapColor,Potion,...}` 共 12 个类。旧包里**不存在** `tints` 字段，所以这条变化对旧包是**纯新增能力**，不需要迁移（也不会因为旧包而失效）。

---

## 3. `models/item/` 的规模变化与三分类

| 指标 | 24w44a | 24w45a |
| :--- | ---: | ---: |
| `models/item/*.json` | 1868 | **1076** |
| 删除 | — | **816** |
| 新增 | — | **24** |
| 保留 | — | 1052（= 1868 − 816） |

**被删的 816 个按「随包表 `item-entrypoints-44.txt` 里有没有对应行」分三桶**：

| 桶 | 数量 | 特征 | 后果 |
| :--- | ---: | :--- | :--- |
| ① 有表项且为**纯 `minecraft:model`** | **679** | 表里给的路径是 `block/*`（方块物品的薄包装），如 `acacia_button`→`block/acacia_button_inventory`、`acacia_log`→`block/acacia_log`、`ancient_debris`→`block/ancient_debris` | 新入口直连 `block/*`，**作者的 `models/item/<id>.json` 失去消费者** ⇒ C 类 |
| ② 有表项且为 `-` | **116** | 表里标 `-`（tint/special/select 类），且新入口**不再引用 `minecraft:item/<id>`** | 同样失去消费者 ⇒ C 类，但**无法自动推断**新入口 |
| ③ **表里无此行** | **21** | `bee_nest_empty`、`bee_nest_honey`、`beehive_empty`、`beehive_honey`、`broken_elytra` + **16 个 `*_<mat>_<piece>_<mat>_darker_trim`** | 前两个与 16 个 trim 是**纯改名**（可做）；4 个 bee 模型有歧义（见 §6） |

679/679 在 24w44a 都有同名 `models/item/*.json` 对应物——即表里**没有一条是「新版本新增物品」**，全部是旧包可能已覆写的入口（`set(table_ids) - 44a_models_item == ∅`）。

**「新入口是否自引用 `minecraft:item/<id>`」是判断死文件的硬指标**（扫全部 1385 个 `items/*.json` 的 `minecraft:item/` 引用集合，共 1065 个不同 id）：

| 分类 | 数量 | 含义 |
| :--- | ---: | :--- |
| 221 条 `-` 条目中 **self-ref** | **105** | 新入口仍引用 `minecraft:item/<id>`（`black_bed`、`black_bundle`、`black_shulker_box`、`bow`、`potion`…）⇒ **作者模型继续生效，不需迁移** |
| 221 条 `-` 条目中 **非 self-ref** | **116** | 新入口改指 `block/*` 或模板（`acacia_leaves`、`allay_spawn_egg`、`bee_nest`、`beehive`、`birch_leaves`、`black_banner`…）⇒ 作者模型**死** |
| 679 条纯行中 self-ref | **0** | 全部被 `block/*` 取代 |

**116 条非 self-ref 的新入口类型细分**（决定「能否从旧模型反推」）：

| 新入口类型 | 数量 | 新入口指向 | 旧 `models/item/<id>.json` 的键 | 能否反推 |
| :--- | ---: | :--- | :--- | :--- |
| `minecraft:model` + `tints` | **89** | 81 个 `item/template_spawn_egg` + 7 个 `block/*_leaves` + 1 个 `block/grass_block` | 只有 `parent`（薄包装） | **不能**：`tints` 的 `minecraft:constant` 颜色值是原版代码常量，旧模型里没有对应字段 |
| `minecraft:special` | **22** | 16 个 `item/template_banner` + 6 个 `item/template_skull` | 只有 `parent`（薄包装） | **不能**：`special` 的 `model.type`（`banner` 带 `color`、`head` 带 `kind`）是原版枚举 |
| `select` / `range_dispatch` / `condition` | **5** | `bee_nest`/`beehive`（`select` + `block_state`）、`clock`（`range_dispatch` + `time`）、`recovery_compass`（`range_dispatch` + `compass`）、`compass`（`condition` + `has_component`） | 带 `overrides` + `parent` + `textures` | **部分**：`clock`/`compass` 的 `time`/`angle` 阈值能从 `overrides` 推出，但目标模型名与 `tints` 推不出 |

> 这条细分解释了「116 条为什么只警告」。**111 条（89 + 22）的旧文件只有 `parent` 一个键**，是原版自己生成的薄包装：作者覆写这种文件时能改的也只有 `parent`（换个几何）或加 `textures`；而新入口的 `tints`/`special.model` 是原版代码里的常量，旧模型里没有任何对应字段。所以这 111 条**不是实现偷懒，是信息不在源文件里**。真正可判可迁的只有 5 条带 `overrides` 的（§6.2 仍建议只诊断）。

**全部 1076 个 `models/item` 里只有 11 个不被任何 `items/*.json` 直接引用**（8 保留 + 3 新增），全部是**被别的 `models/item` 沿 `parent` 链引用的父模型/模板**，不是物品入口：`generated`（916 处引用）、`handheld`（43）、`template_music_disc`（19）、`template_bundle_open_front`/`template_bundle_open_back`（各 17）、`template_shulker_box`（17）、`template_bed`（16）、`template_chest`（3，`models/item/{chest,trapped_chest,ender_chest}.json`）、`amethyst_bud`（3，三个大小的紫水晶簇）、`handheld_rod`（4）、`handheld_mace`（1）。

---

## 4. `overrides` 从「解析」退化为「被忽略」

这是本边界**最隐蔽**的一条：不会报错、不会进日志。

补丁 [`:12660` 附近](../../../refer/diff/43-44.patch#L12660) 对 `BlockModel.Deserializer` 的改动：

- 删 `getOverrides(JsonDeserializationContext, JsonObject)`、`getRootModel()`、`getTransforms()`、`getTransform(ItemDisplayContext)`、`parseTextureLocationOrReference`、`isTextureReference`、`getTextureMap`；
- 新增 `private Data getTextureMap(JsonObject)`，直接 `return TextureSlots.parseTextureMap(jsonObject2, TextureAtlas.LOCATION_BLOCKS)`，无 `textures` 时返回 `Data.EMPTY`；
- 构造改 `new BlockModel(resourceLocation, list, data, boolean_, guiLight, itemTransforms)`；
- 配套删除：`ItemOverride`、`BakedOverrides`、`ItemPropertyFunction`、`ItemProperties`、`ClampedItemPropertyFunction`、`CompassItemPropertyFunction`、`ItemModelShaper`、`ItemModel`（含 `BakedModelWithOverrides extends DelegateBakedModel`）。

**`BlockModel.Deserializer` 是手写 Gson 反序列化器，未知键不报错**。所以旧包里 `"overrides": [...]` 会被安静丢弃：

- 包**不会**加载失败；
- 日志**不会**出现任何提示；
- 只是模型变体（弓的 pulling、`custom_model_data` 皮肤、损坏的鞘翅、指南针角度…）全部退回基础模型。

**正因如此不能靠「新版会报错」兜底**，必须在转换期主动转写。

---

## 5. 随包表 `item-entrypoints-44.txt` 与 JAR 的 1385/1385 对账

表位置：[src/main/resources/viarp/migrations/intermediate/item-entrypoints-44.txt](../../../src/main/resources/viarp/migrations/intermediate/item-entrypoints-44.txt)，**1390 行 = 5 行注释 + 1385 条数据**。首行注释钉住来源：`24w45a` ZIP 的 sha1 `4db71417912fdd7be8aed0792bc09dc70e505ff5`。

格式：`<物品 id>\t<单一原版几何 id>`，`-` 表示「有额外语义，不能自动替换」。

**对账结果（实测）**：

| 检查项 | 结果 |
| :--- | :--- |
| 表内 id 集合 vs 24w45a `items/` 文件名集合 | **完全相等**（无缺、无多） |
| 表内 1385 个 id 在 24w44a 是否都有 `models/item` 对应物 | **是，1385/1385**（⇒ 无「新版本新增物品」混入） |
| 表标纯 `minecraft:model` 的条目 vs JAR 实测 | 1164 个 = 纯 model；102 个带 `tints` |
| 表标 `-` 的条目数 | **221** = 102（tints）+ 119（`special/select/condition/range_dispatch`） |
| 归一化（补 `minecraft:` 前缀）后逐条比对 | **1385/1385 全部一致** |

> 表中非 `-` 的路径写的是去掉命名空间的 `block/...` / `item/...`，而 JAR 里是 `minecraft:block/...`；补前缀后 1385 条全部对上。**这张表是 JAR 语义的忠实投影，可直接作为迁移依据。**

---

## 6. 纯改名与歧义项

### 6.1 可安全改名（内容逐字节相同）

| 旧 | 新 | 证据 |
| :--- | :--- | :--- |
| `models/item/broken_elytra.json` | `models/item/elytra_broken.json` | **PNG 逐字节相同（sha1 相同，197 B）**；模型 JSON 只有 `layer0` 从 `item/broken_elytra` 改成 `minecraft:item/elytra_broken`（等价，不是逐字节相同）；`broken_elytra` 在 24w45a 全库 **0 命中** | 可做（改名 + 改 `layer0` 指向） |
| 16 个 `models/item/<mat>_<piece>_<mat>_darker_trim.json` | `<mat>_<piece>_<mat>_trim.json` | **16/16** 内容归一化后全等；两侧 `layer1` 都是 `minecraft:trims/items/<piece>_trim_<mat>_darker`（只改文件名，不改贴图）；旧名全库 0 命中 |

**16 个 trim 的精确清单**（注意 golden 的内层材质是 `gold` 而非 `golden`）：

- `diamond_{boots,chestplate,helmet,leggings}_diamond_darker_trim.json` → `..._diamond_trim.json`
- `iron_{boots,chestplate,helmet,leggings}_iron_darker_trim.json` → `..._iron_trim.json`
- `netherite_{boots,chestplate,helmet,leggings}_netherite_darker_trim.json` → `..._netherite_trim.json`
- `golden_{boots,chestplate,helmet,leggings}_gold_darker_trim.json` → `..._gold_trim.json`

> 这些文件是**原版自己生成的逐材质逐部位 trim 模型**，作者几乎只会在「自定义纹饰贴图」场景下覆写。但它们是**可以零风险改名**的（内容全等、旧名 0 引用），不迁就是纯粹的功能损失。

### 6.2 有歧义、建议只诊断

`models/item/{bee_nest,beehive}_{empty,honey}.json` 4 个：24w44a 里 `models/item/beehive_empty.json` 与 `models/block/beehive_empty.json` **内容全等**。新入口 `items/beehive.json` 用 `select`(`honey_level`) 指向 `block/beehive_empty`/`block/beehive_honey`，而 `blockstates/beehive.json` **也指向同一批 `block/*` 文件**。若把作者的 `item/beehive_empty` 改名成 `block/beehive_empty`，就会把「只改物品栏图标」的意图升级成「改整块方块皮肤」。**风险大于收益**。

---

## 7. 与项目实现的对照

实现：[src/main/java/top/syshub/viarp/convert/intermediate/ItemEntrypointUpgrade.java](../../../src/main/java/top/syshub/viarp/convert/intermediate/ItemEntrypointUpgrade.java)（192 行）与 [ClassicItemPredicates.java](../../../src/main/java/top/syshub/viarp/convert/intermediate/ClassicItemPredicates.java)（183 行）。

| 行为 | 实现 | 评价 |
| :--- | :--- | :--- |
| 遍历 `assets/*/models/item/*.json`，生成同命名空间 `assets/*/items/<id>.json` | `apply()` 主循环 | **已实现** |
| 产物固定 `{"model":{"type":"minecraft:model","model":"minecraft:item/<id>"}}` | `modelEntry("minecraft:item/" + item)` | **正确**：作者那份 `models/item/<id>.json` 仍在包里，重指自己才能保住 `display`/几何覆写；若改写成表里的 `block/*` 就把作者的设计丢了 |
| 作者已有 `items/<id>.json` 时跳过 | `workspace.isPresent(occupied, output)` + `occupied.add(fold(output))` | **正确**（不解析、不覆盖） |
| 非 `minecraft` 命名空间一律跳过 | `!UpgradeWorkspace.VANILLA.equals(assetRoot)` 分支，仅在有 `overrides` 时 warn | **正确的设计选择**：旧格式里 `assets/<ns>/models/item/*.json` 只是被别的模型按路径引用，没有「对应哪个物品」的信息，凭空造入口就是伪造（红线 12） |
| 表里查不到（变体/辅助模型） | `vanillaModel == null` ⇒ warn + skip | 正确 |
| `-` 条目 | warn + skip（**不生成**） | 保守但**会过度告警**：221 条里 105 条其实无需迁移（见 §3） |
| `bow`/`fishing_rod` 谓词 | `ClassicItemPredicates`：`pulling`→`condition(using_item)`+`range_dispatch(use_duration)`，`cast`→`condition(fishing_rod/cast)` | 已实现，覆盖面窄（`crossbow` 缺失） |
| `custom_model_data` | `customModelDataDispatch`：倒序遍历、`threshold` 用 `BigDecimal(Float.toString(v))` 往返同一 float、丢「永不命中」的死项 | 实现质量高（见 §8） |
| `overrides` 里的其它谓词（`damage`、`damaged`、`time`、`compass`、`angle`…） | 无 | **缺口**（无法机械转写，宜诊断） |

### 7.1 一个容易误判的交互：`bow` 无 `overrides` 时

`ClassicItemPredicates.convert` 在 `overrides` 为空时返回 `model(minecraft:item/bow)`，于是生成的 `items/bow.json` 是纯 `model` 入口，**会覆盖原版 `items/bow.json` 的 `condition`+`range_dispatch`**，导致拉弓三态消失。

判定：如果作者确实删掉了 `pulling` 覆写，这就是作者意图；但如果作者只换了 `layer0` 贴图、`overrides` 恰好写在原版那份文件里被包内副本继承，就会产生回归。当前实现只看包内 `models/item/bow.json` 是否自带 `overrides`，**属可接受但值得记录的行为**（README §5 第 5 条）。

---

## 8. `customModelDataDispatch` 的三个实现细节（值得保留的资产）

1. **倒序遍历**：旧 `BakedOverrides` 的匹配语义是「先命中先返回」，而 `range_dispatch` 的 `entries` 也是顺序求值。倒序构造 + 保留「后写覆盖前写」的顺序，才能让高频阈值优先，与旧行为一致。
2. **丢弃永不命中的死项**：若某项阈值 `>= laterMinimum`（即上一项已能覆盖），它在旧语义里也永远不会被选中，删掉可减少 `entries` 长度、避免新版按顺序求值时行为漂移。
3. **阈值往返保真**：`new BigDecimal(Float.toString(value)).stripTrailingZeros()`（scale<0 时 `setScale(0)`）。`range_dispatch` 的阈值在 codec 里是 float，若直接写 `0.1` 这类十进制字面量，JSON→float→JSON 可能变成 `0.10000000149011612`；用 `Float.toString` 的规范十进制串写回，才能保证往返同一 float。

---

## 9. 缺口与建议

| # | 缺口 | 规模 | 建议 |
| :--- | :--- | ---: | :--- |
| 1 | 116 条「新入口不再引用 `minecraft:item/<id>`」的 `-` 条目 | 116 | 现状只会警告。**无法自动迁移**（需要知道 tint/special 渲染器），保持诊断即可，但建议把警告文案改成「此物品的新版入口已不再引用你的模型，已失效」以区分「需手工定义」与「已死」 |
| 2 | `broken_elytra` 与 16 个 `_darker_trim` 纯改名 | 17 | **可安全实现**：16 个 trim 内容逐字节全等（已实证）；`broken_elytra` 需同时改 `layer0` 指向与贴图文件名（PNG 逐字节相同）。检测到旧文件名且新文件名不存在时改名即可 |
| 3 | 4 个 bee 模型 | 4 | **建议不做**，只诊断（§6.2） |
| 4 | `crossbow` 的 `pulling`/`charged`/`firework` 覆写 | — | `crossbow` 在表里是 `-`（`item-entrypoints-44.txt:317`），所以作者的 `overrides` **会**命中 `-` 分支的通用警告「requires special handling」，不是完全静默；但文案没有指出「你的 `pulling`/`charged`/`firework` 谓词已经失效」。建议把 `supports` 扩到 `crossbow` 复用同一套 `condition`+`range_dispatch` 转写（`crossbow/pull`、`crossbow/charged`、`charge_type` 三个新属性都在 44 注册），或至少给专用警告 |
| 5 | `overrides` 的其它谓词（`damage`/`damaged`/`time`/`compass`/`angle`/`custom_model_data` 之外） | — | 可映射到 `condition`/`range_dispatch` 的一批（`damage`→`range_dispatch(damage)`、`damaged`→`condition(damaged)`），但阈值语义需逐个核对；建议先诊断 |
| 6 | `-` 分支对 105 条「无需迁移」的过度告警 | 105 | 可用「新入口是否 self-ref」这一硬指标筛掉，静默跳过 |
| 7 | 43→44 无单元测试 | — | 建议补 `IntermediateFormat44UpgradeTest`：纯 model 生成、`-` 跳过、自定义 ns 跳过、已有入口不覆盖、`custom_model_data` 阈值往返、`bow` 三态 |
