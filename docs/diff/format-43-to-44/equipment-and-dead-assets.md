# 装备定义目录、blockstate 与语言变化

## 1 equipment 目录移动

- 43a：`assets/minecraft/models/equipment/<asset>.json`，由 `EquipmentModelSet`（`super(EquipmentModel.CODEC, "models/equipment")`）装载。
- 44a：`assets/minecraft/equipment/<asset>.json`，由 `EquipmentAssetManager` 装载（`FileToIdConverter.json("equipment")`，补丁 :21517）；`EquipmentClientInfo.CODEC` 要求 `layers` 是非空 map，key 是 `LayerType`。
- 26 个文件，内容逐键相同（实测 chainmail、leather、iron、elytra、turtle_scute、trader_llama、red_carpet）⇒ 纯移动。
- 贴图路径不变：`EquipmentClientInfo.Layer` 把 texture id 解析为 `textures/entity/equipment/<layerType>/<path>.png`（补丁 :21642）。

项目实现：`moveEquipmentDefinitions`（`core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java:654-688`）只搬 root 仅含 `layers`、层类型属于 `humanoid`/`humanoid_leggings`/`wings`/`wolf_body`/`horse_body`/`llama_body`、每层只有 `texture`（可选布尔 `use_player_texture`、`dyeable`）的文件；其余告警保留。目标已存在时按红线 13「挪」处理：删旧文件并告警 `modern equipment definition already exists at ...; obsolete source removed`，保留作者已适配的目标文件，不再中止整包。

## 2 blockstate 与 block 模型

- `blockstates/end_gateway.json`：`block/end_portal` → 新增的 `block/end_gateway`。
- `blockstates/trapped_chest.json`：`block/chest` → 新增的 `block/trapped_chest`。
- 15 个 `models/block` 变更全部是美术/粒子/shade/UV 细节：`air` 加 `missingno` 粒子、`custom_fence_*` 加 particle、`flower_pot_cross_emissive` 加 `shade:false`、`resin_clump` 与 `sculk_vein` 的 north 面 UV 翻转、`template_chiseled_bookshelf_slot_*` 的 texture 改为 particle。
- 这些都只影响原版默认模型的外观；旧包覆写仍按原路径生效，无需迁移。

## 3 语言

- `lang/en_us.json`：7000 → 7000 键，0 增 0 删，7 个值改动（`subtitles.block.creaking_heart.hurt`、5 条 `subtitles.entity.creaking.*`、`subtitles.item.elytra.flying`）。
- `lang/deprecated.json`：removed 238 → 240，renamed 34 → 34。
- 旧包的语言键没有失效，无需迁移。

## 4 死文件判定

- 816 个被删的 `models/item` 全部不再被 45a 的 items 定义引用；旧包对它们的覆写在 44 之后没有消费者。
- `textures/item/broken_elytra.png` 被删，`elytra_broken.png` 新增（字节相同）。
- 没有任何 `models/block`、`blockstates`、`atlases`、`font`、`particles` 文件被删除。
