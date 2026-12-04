# GUI 槽位贴图重组与九宫格边车

> 依据：`refer/diff/42-43.patch` 的 `HorseInventoryScreen`（:1786-1832）、`LoomScreen`（:1833-1857）、`SmithingScreen`（:1858-1873）、`GuiGraphics`（:828-874）、`AdvancementWidget`；以及 1.21.3 / 24w44a 客户端 JAR 的 `assets/` sha1 比对与 `PIL` 逐像素核对。

## 1. 槽位图标：25 个路径重定向

24w44a 把容器界面里的「空槽图标」从两类旧位置统一收到 `textures/gui/sprites/container/slot/*`：

| 旧路径（1.21.3） | 新路径（24w44a） | 尺寸 | 关系 |
| --- | --- | --- | --- |
| `textures/item/empty_armor_slot_{boots,chestplate,helmet,leggings,shield}.png` | `container/slot/<同名>.png` | 16×16 → 16×16 | 逐字节相同（5/5） |
| `textures/item/empty_slot_{amethyst_shard,axe,diamond,emerald,hoe,ingot,lapis_lazuli,pickaxe,quartz,redstone_dust,shovel,sword,smithing_template_armor_trim,smithing_template_netherite_upgrade}.png` | `container/slot/<同名>.png` | 16×16 → 16×16 | 逐字节相同（14/14） |
| `textures/gui/sprites/container/horse/{armor_slot,llama_armor_slot,saddle_slot}.png` | `container/slot/{horse_armor,llama_armor,saddle}.png` | 18×18 → 16×16 | 旧图 = `container/slot.png`（18×18）逐像素；新图只有图标 |
| `textures/gui/sprites/container/loom/{banner_slot,dye_slot,pattern_slot}.png` | `container/slot/{banner,dye,banner_pattern}.png` | 16×16 → 16×16 | 旧图 = `slot.png.crop(1,1,17,17)` ⊕ 新图标 |

补充事实：

- `container/slot.png` 两版完全相同（18×18）；新图标用的槽底是它的 `crop(1,1,17,17)` 16×16 区域。
- loom 三张的图标可从旧图**无损提取**：把旧图逐像素与槽底比较，不同的像素就是图标；提取结果与原版新图 **0/256 像素差异**。
- horse 三张在 1.21.3 里与槽底完全相同（不含图标），所以「horse_armor/llama_armor/saddle 图标」是 43 的新增内容，旧包没有可迁移的像素。
- `container/slot/{brewing_fuel,potion}.png` 是纯新增图标，无旧对应物。

### 1.1 Java 侧证据

- `HorseInventoryScreen`：三个旧常量删除，改为 `SLOT_SPRITE = "container/slot"` 并由 `drawSlot(...)` 以 18×18 绘制；`Llama` 分支消失。
- `LoomScreen`：`BANNER_SLOT_SPRITE`、`DYE_SLOT_SPRITE`、`PATTERN_SLOT_SPRITE` 改名到新路径。
- `SmithingScreen`：两个 `item/empty_slot_smithing_template_*` 常量改成 `container/slot/smithing_template_*`。
- `AbstractContainerScreen`/`InventoryScreen` 一行里的 `item/empty_*` 常量在 43 一并换成 `container/slot/*`（`cyv.class` → `cym.class` 常量池实测）。

### 1.2 旧路径还有消费者吗

没有。1.21.3 的 `cyv.class`（`InventoryScreen`）等类持有的 `item/empty_*` 字符串在 24w44a 常量池全部消失，`textures/item/empty_*` 也整体删除。旧包若继续提供这些文件，它们只会成为 gui 图集之外的孤立 PNG，不阻断加载，但对应的槽位会显示原版新图标。

### 1.3 迁移判定

| 项 | 判定 | 理由 |
| --- | --- | --- |
| 19 张同字节图标 | 挪 | 目标已存在时删旧（红线 13「挪」） |
| 3 张 horse 槽底 | 删（无可迁像素） | 旧文件与 `container/slot.png` 逐像素相同、不含图标；43 的 `HorseInventoryScreen` 自己用 `container/slot` 以 18×18 画底纹，所以删旧不丢外观 |
| 3 张 loom 合并图 | 拆后挪 | 提取图标像素写入新路径；槽底由原版 `slot.png` 负责 |
| `.mcmeta` 伴生 | 一并处置 | 目标已有边车则删旧边车 |

### 1.4 项目落地（已实现）

`case 43` 先调 `moveTexturePairs(workspace, 43, SLOT_SPRITE_MOVES_43, true)` 搬运 19 张同字节图标（含 `.mcmeta`，目标已存在则删旧），再由 `GuiSlotSpriteUpgrades.apply` 处理 6 张合并图：

- 只接受 16×16 或 18×18；18×18 时取 `(1,1)` 起的 16×16 区域。
- 槽底参照优先取包内 `container/slot.png` 的同一区域，没有才退回 `(139,139,139,255)` 纯色。
- 与槽底逐像素相同 ⇒ 删旧图 + 告警（只有槽底，没有图标）。
- 目标已存在 ⇒ 删旧图 + 告警（作者提前适配）。
- 否则把与槽底不同的像素写成目标图标 + 告警（标注 best effort）。

## 2. 四个 GUI 精灵新增 `nine_slice` 边车

| 精灵 | 1.21.3 | 24w44a | 边车内容 |
| --- | --- | --- | --- |
| `advancements/box_obtained` | 200×26，无边车 | 同尺寸 PNG + `.mcmeta` | `nine_slice` width 200 height 26 border 10 |
| `advancements/box_unobtained` | 200×26，无边车 | 同尺寸 PNG + `.mcmeta` | 同上 |
| `toast/system` | 160×32，无边车 | 160×64 + `.mcmeta` | `nine_slice` width 160 height 64 border（左 17、上 30、右 4、下 4） |
| `toast/tutorial` | 160×32，无边车 | 同尺寸 PNG + `.mcmeta` | `nine_slice` width 160 height 32 border 3 |

`GuiGraphics` 与 `AdvancementWidget` 在 43 改为按 `GuiSpriteScaling` 分派：`Stretch` 走旧的整图拉伸，其余（`NineSlice`）走 `enableScissor` + 定位 `blitSprite`。`toast/system` 的 PNG 还从 160×32 扩到 160×64，`SystemToast` 删掉三段拼贴改为单次 `blitSprite`。

旧包若只覆盖 PNG、不带 `.mcmeta`，会继承原版边车：九宫格按新图的尺寸/边框切，而作者的图可能是旧的 160×32 布局 ⇒ 错位，但不报错。若作者自带 `.mcmeta`，其 `gui.scaling` 字段被原样解析。

**迁移判定**：部分。能在作者覆盖了 PNG 且没有边车时补 `{"gui":{"scaling":{"type":"stretch"}}}` 恢复 42 的拉伸；但 `toast/system` 在 42 是代码里的三段拼贴，stretch 只能近似，无法完全复现。

**项目落地（已实现）**：`GuiSlotSpriteUpgrades.restoreStretchScaling` 对 `advancements/box_obtained`、`advancements/box_unobtained`、`toast/system`、`toast/tutorial` 四张精灵，在「包里有 PNG 且没有 `.mcmeta`」时写 `{"gui":{"scaling":{"type":"stretch"}}}` 并告警；`toast/system` 的告警额外说明 42 是三段拼贴、stretch 只是近似。作者自带 `.mcmeta` 时不覆盖。
