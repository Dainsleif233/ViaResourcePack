# items 入口体系与物品模型

## 1 旧体系与新体系

43a 及以前，物品模型是隐式的：`models/item/<id>.json` 按物品 id 命名，`ItemRenderer` 通过 `ItemModelShaper` 找到它，模型里的 `overrides` 由 `BakedOverrides` 在运行时按谓词选择，染色由 `ItemColors` 按 tint index 计算。

44a 起（24w45a）：

- `items/<id>.json` 是唯一入口，`ClientItem.CODEC` 解析 `model` 字段；`ItemStackModelLoader` 用 `FileToIdConverter.json("items")` 枚举全部命名空间（补丁 :21782）。
- `overrides` 不再解析（`ItemOverride`、`BakedOverrides` 删除，补丁 :12713）。
- tints 成为 items 定义中的 `ItemTintSource`（`BlockModelWrapper.Unbaked` 的 `tints` 字段，补丁 :17681），`ItemColors` 与 `ItemColor` 删除。
- `builtin/entity` 父模型与 `SpecialModels` 删除，特殊渲染改为 items 定义里的 `minecraft:special`（`SpecialModelRenderers`）。

## 2 44a 的 items 定义构成

1385 个条目。顶层 type 分布：

| 顶层 type | 条目数 |
|---|---|
| `minecraft:model` | 1266 |
| `minecraft:special` | 59 |
| `minecraft:select` | 47 |
| `minecraft:condition` | 10 |
| `minecraft:range_dispatch` | 3 |

递归统计所有 type 节点（含嵌套）：`model` 1844、`constant` 174、`special` 67、`dye` 50、`select` 48、`condition` 28、`shulker_box` 17、`composite` 17、`bundle/selected_item` 17、`bed` 16、`banner` 16、`range_dispatch` 7、`head` 7、`chest` 5、`grass` 5、`potion` 4、`shield` 2、`trident` 2、`conduit` 1、`firework` 1、`map_color` 1、`decorated_pot` 1。

tints 出现在 107 个物品上（151 处节点）；带 `special` 的物品 63 个。模型引用：`minecraft:item/*` 1157 次、`minecraft:block/*` 687 次。

## 3 随包入口表的一致性

`core/src/main/resources/viarp/migrations/intermediate/item-entrypoints-44.txt` 记录 1385 个物品的 44a 入口形状，221 个标为「-」。逐项核验：

- 119 个非纯 `model` 顶层条目**全部**是「-」；
- 151 处 tints 所在物品**全部**是「-」；
- 反向也成立：每个「-」条目都是非纯模型或带 tints，没有保守误标。

因此 `ItemEntrypointUpgrade` 用「非 - 才写 `items/<id>.json`」的规则不会覆盖任何带 condition/select/special/tint 的原版入口。

## 4 旧模型文件的去向

- `models/item`：1868（44a）→ 1076（45a）。删除 816、新增 24、变更 97。
- 45a 剩余的 1065 个被 items 定义引用；11 个未被 items 定义直接引用：模板 `generated`、`handheld`、`handheld_mace`、`handheld_rod`、`template_bed`、`template_bundle_open_back/front`、`template_chest`、`template_music_disc`、`template_shulker_box`，以及被 blockstate 间接引用的 `amethyst_bud`。
- 44a 中有 39 个模型带 `overrides`，11 个模型 parent 是 `builtin/entity`（`trident_throwing`、`chest`、`conduit`、`template_skull`、`template_banner`、`template_shulker_box`、`template_bed`、`shield`、`shield_blocking`、`decorated_pot`、`trident_in_hand`）。

## 5 旧包覆写的存活判定

对 221 个「-」条目检查 45a 入口是否仍引用 `minecraft:item/<id>`：

- 105 个仍自引用：作者模型继续被入口使用（虽然 overrides 失效）。
- 116 个不再自引用：作者模型成为死文件（例如全部 spawn_egg、banner、bed、shulker、树叶、`beehive`、`bee_nest`）。

## 6 elytra

43a 的 `models/item/elytra.json` 用 `overrides`（`broken: 1` → `item/broken_elytra`）。45a 改为 `items/elytra.json` 的 `condition`（`minecraft:broken`）指向新增 `models/item/elytra_broken.json`，贴图 `textures/item/broken_elytra.png` 改名为 `elytra_broken.png`（197 B 逐字节相同）。

## 7 项目落地（format 44）

`core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java:176-186` 的 `case 44` 依次调用：

| 变更 | 实现 |
|---|---|
| `items/<id>.json` 入口 | `ItemEntrypointUpgrade`：表内非「-」条目写 `model` 入口指向旧包模型；作者已写 `items/<id>.json` 时原样保留 |
| `custom_model_data` / 经典谓词 | 转写为 `range_dispatch` 或 `ClassicItemPredicates.convert`；其余谓词告警并列出谓词名 |
| equipment 目录移动 | `moveEquipmentDefinitions`：目标已存在时删旧保新并告警 |
| `builtin/entity` 父模型 | `stripBuiltinEntityParents`：删 `parent`，保留 `display`/`textures` |
| `broken_elytra` 贴图 | `renameVanillaResource(..., "broken_elytra", "elytra_broken", false)` |
| 16 个 `*_darker_trim` 模型 | `renameDarkerTrimModels`：改名为 `*_trim` 并同步 `overrides` 引用 |

测试：`core/src/test/java/top/syshub/viarp/convert/IntermediateFormat44UpgradeTest.java`（12 个用例）。
