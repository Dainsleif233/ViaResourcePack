# 资产、美术与语言键（95.0 → 96.0）

证据来自客户端 JAR 的 `assets/` 全量差分：26.3-snapshot-7 → snapshot-8（resource 95.0 → 96.0），以及 snapshot-8 → snapshot-9（resource 仍是 96.0，data 116.0 → 117.0）。sha1 与文件数见 [README.md](README.md) 的证据基准。

## 1. snapshot-7 → snapshot-8

### 1.1 清单

新增 12 个：

- `items/abandoned_camp_map.json`、`items/buried_ancient_city_map.json`、`items/buried_mineshaft_map.json`
- `models/item/abandoned_camp_map.json`、`models/item/buried_ancient_city_map.json`、`models/item/buried_mineshaft_map.json`
- `textures/item/abandoned_camp_map.png`、`buried_ancient_city_map.png`、`buried_mineshaft_map.png`
- `textures/block/{orange,red,yellow}_poplar_leaves.png.mcmeta`

删除 11 个：

- `items/{abandoned_campsite_map,ancient_city_map,mineshaft_map}.json`
- `models/item/{abandoned_campsite_map,ancient_city_map,mineshaft_map}.json`
- `textures/item/{abandoned_campsite_map,ancient_city_map,mineshaft_map}.png`
- `shaders/core/text_background.vsh`、`text_background.fsh`

内容变化 6 个：

- `shaders/core/terrain.vsh`、`terrain.fsh`（见 [terrain-multidraw-varying.md](terrain-multidraw-varying.md)）
- `shaders/include/oit_common.glsl`、`oit_sample.glsl`（见 [oit-and-text-background.md](oit-and-text-background.md)）
- `lang/en_us.json`
- `textures/map/decorations/woodland_mansion.png`

### 1.2 地图物品改名

| 旧 | 新 |
|----|----|
| `ancient_city_map` | `buried_ancient_city_map` |
| `mineshaft_map` | `buried_mineshaft_map` |
| `abandoned_campsite_map` | `abandoned_camp_map` |

items 入口、item 模型、贴图三处同步改名，语言键也改名：`item.minecraft.*` 三条，以及 `filled_map.*_abandoned_camp` → `filled_map.*_camp_map` 八条。

红线 13「挪」：当前实现 `migrateExplorerMaps(MAP_RENAMES_96)` 把旧文件复制到新路径、改写包内模型/物品定义里的引用，并在语言文件里补新键（目标键已存在时不覆盖）。

### 1.3 落叶元数据

`textures/block/{orange,red,yellow}_poplar_leaves.png.mcmeta` 是新增文件，内容 `{"texture": {"mipmap_strategy": "dark_cutout"}}`。红线 12「增」：不补，默认策略照常生效。

### 1.4 美术

`textures/map/decorations/woodland_mansion.png` 内容变化。路径与尺寸不变，旧覆写仍是完整有效文件，只是显示旧图标，不迁移。

### 1.5 语言

`lang/en_us.json`：新增 43 键、删除 11 键、5 个值变化。

- 删除的 11 键就是 §1.2 的旧地图键（snapshot-9 又作为 deprecated 键加回）。
- 新增里既有新地图键，也有 `mco.*` Realms 邀请码、`options.worldOptions.*` 等 GUI 文案。
- 5 个值变化是 `item.minecraft.{jungle,ocean,swamp,trial,woodland}_explorer_map` 的显示名。

判定：语言文件按键合并，旧键不影响加载；红线 12 不处理。

## 2. snapshot-8 → snapshot-9

无增删，6 个文件内容变化：

| 文件 | 变化 |
|------|------|
| `lang/en_us.json` | 新增 127 键、0 删除、7 个值变化；新增里包括把 §1.2 的旧地图键加回（deprecated）、大量 `key.keyboard.*` 新键、`mco.configure.world.{renderDistance,simulationDistance}` 等；值变化是 `commands.perf.started`、`commands.worldborder.set.grow` 与 5 个 `key.keyboard.*` 文案 |
| `lang/deprecated.json` | 把 `filled_map.*_abandoned_camp` 8 键、`item.minecraft.{abandoned_campsite_map,ancient_city_map,mineshaft_map}` 3 键列入 deprecated |
| `models/block/template_shelf_inventory.json` | 新增 `ground` 显示变换（rotation 0、translation `[0, 3, -1.375]`、scale 0.25） |
| `models/block/shelf_mushroom_stage0.json` | `ground` 的 translation 从 `[0, 3, 0]` 改为 `[0, 2.55, -1.35]` |
| `models/block/shelf_mushroom_stage1.json` | `ground` 的 translation 从 `[0, 3, 0]` 改为 `[0, 2.55, -1.35]` |
| `textures/block/poplar_hanging_sign.png` | 美术 |

判定：shelf 模型是同一路径下的 display 数值调整，不是字段/路径/Schema 的定义变化，旧覆写仍然合法，不迁移；语言与美术同 §1。

## 3. 与补丁的对应关系

- 补丁（源码）能解释的变化只有 text_background 的退役与 OIT 宏删除；地图改名、落叶元数据、语言与美术都只出现在资产层。
- 地图改名的 Java 侧证据是 `ItemStack` / 物品注册的改名，但补丁全部位于 `net/minecraft/client/**`，因此以 JAR 的资产路径与 `migrateExplorerMaps` 的既有规则为准。
