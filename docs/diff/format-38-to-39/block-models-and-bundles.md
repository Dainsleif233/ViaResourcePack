# 方块模型与收纳袋（format 38 → 39，24w37a → 24w38a）

本边界没有着色器、图集或语言 schema 变化。资源侧的全部改动都集中在 `assets/minecraft/models/block/`、`models/item/`、`textures/item/` 与两个语言文件。

## 1. 红石火把：lit / unlit 模板拆分

### 1.1 38 的结构

`template_redstone_torch.json` 有 2 个元素：

| 元素 | 盒 | 面 | UV | shade |
|---|---|---|---|---|
| 0 火把主体 | `[7,0,7] → [9,10,9]` | 六面 `#torch` | 各面各自 | `false` |
| 1 发光盒 | `[9.5,7.5,6.5] → [6.5,10.5,9.5]` | 六面 `#torch` | 六面统一 `[6,5,7,6]` | `false` |

`template_redstone_torch` 被 4 个模型引用：`redstone_torch`（亮）、`redstone_torch_off`（灭）、`redstone_wall_torch`、`redstone_wall_torch_off`。亮灭共用同一模板，只换 `#torch` 贴图。

### 1.2 39 的结构

- `template_redstone_torch.json`：2 → 7 个元素。火把主体不变（仍 `shade:false`）；发光盒拆成 6 张单面 quad，每张 3×3，平面分别是 up `y=7.5`、down `y=4.5`、north `z=4.5`、south `z=1.5`、east `x=9.5`、west `x=6.5`，UV 依次为 `[8,5,9,6]`、`[7,5,8,6]`、`[6,6,7,7]`、`[9,6,10,7]`、`[9,7,10,8]`、`[6,7,7,8]`。
- `template_redstone_torch_wall.json`：同样的 2 → 7 拆分。
- 新增 `template_torch_unlit.json` / `template_torch_wall_unlit.json`：只有火把主体一个元素，**没有 `shade:false`**。
- `redstone_torch_off.json` 的 `parent`：`minecraft:block/template_redstone_torch` → `minecraft:block/template_torch_unlit`。
- `redstone_wall_torch_off.json` 的 `parent`：`minecraft:block/template_redstone_torch_wall` → `minecraft:block/template_torch_wall_unlit`。
- 39 的引用关系：`template_redstone_torch` 只剩 `redstone_torch` 与 `redstone_wall_torch` 两个亮模型引用。

### 1.3 语义差异：shade

`shade:false` 让面不参与环境光/方向光着色，等价于「全亮」。38 的灭红石火把与亮火把共用该模板，因此灭火把同样是全亮；39 把它改指不带 `shade:false` 的 unlit 模板，灭火把开始正常受光照。这是原版对「熄灭的火把不该自发光」的修正。

### 1.4 对旧包的影响

旧包若覆写了 `redstone_torch_off.json` / `redstone_wall_torch_off.json`：

- 旧 `parent` 在 39 仍然存在，不会出现缺失模型或加载失败。
- 旧包自身在 39 的呈现与它在 38 完全一致（仍是全亮），不属于回归；只是没有获得 39 的新着色行为。
- 若旧包同时覆写了 `template_redstone_torch`，39 中该模板只被亮模型使用，灭模型不再受影响。

### 1.5 迁移判定

按红线 13 的「改」，这是唯一可以机械迁移的项：在精确原版路径 `assets/minecraft/models/block/redstone_torch_off.json`（及 wall 版）上，若 `parent` 等于旧原版值，改写为新 unlit 模板即可。

- 不迁移也安全：没有死引用、没有加载失败，且旧包行为与 38 相同。
- 迁移的收益是让旧包与 39 的原版语义对齐。
- 已实现：`IntermediatePackUpgrades.case 39` → `migrateUnlitRedstoneTorchParents`，用折叠路径精确比对原版命名空间的这两个文件，仅在 `parent` 仍等于旧模板时写回新模板并告警；作者已改写、parent 不同、自定义命名空间、坏 JSON 都保持原样。

## 2. 中继器与比较器：发光面重写

### 2.1 元素数变化

| 文件 | 38 → 39 元素数 |
|---|---|
| `comparator_on` | 6 → 16 |
| `comparator_on_subtract` | 7 → 22 |
| `comparator_subtract` | 5 → 10 |
| `repeater_1tick_on` / `2tick` / `3tick` / `4tick` | 5 → 15（各） |
| `repeater_1tick_on_locked` / `2tick` / `3tick` / `4tick` | 4 → 9（各） |

### 2.2 平面逐一相同（已验证）

把每个元素的 `from`/`to` 按轴归一化后，`#lit` 面的平面坐标（轴、平面值、两个方向的范围）在 38 与 39 之间逐个比对：

- 13 个含发光几何的模型全部相等（`comparator_on` 12 面、`comparator_on_subtract` 18 面、`comparator_subtract` 6 面、8 个 repeater 各 6 或 12 面、两个火把模板各 6 面）。
- 结论：**发光盒的空间位置没有变化**。

### 2.3 差异：UV 与面标签

- UV：38 的六面统一取同一 1×1 纹素 `[6,5,7,6]`；39 的每个面取展开立方体网上的不同 1×1 纹素。
- 面标签：以 `repeater_1tick_on` 的第一个发光盒为例，平面 `y=4.5` 在 38 标为 `down`、在 39 标为 `up`；`z=1.5` 由 `north` 变 `south`；`x=6.5` 由 `west` 变 `east`。也就是说同一平面上的四边形法线方向被翻转。
- 这两点都是渲染层面的细化，不改变模型的元素边界，也不改变任何资源路径或字段名。

### 2.4 迁移判定

旧包覆写这些模型仍然合法可用（结构没变、引用没变）。按红线 13 属「改」中的等价重构，不需要迁移；项目不处理。

## 3. 16 色收纳袋

### 3.1 新增清单

- `models/item/<color>_bundle.json`、`<color>_bundle_open_back.json`、`<color>_bundle_open_front.json`：16 色 × 3 = 48 个，结构为 `{"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/<color>_bundle"}}`。
- `textures/item/<color>_bundle.png`、`<color>_bundle_open_back.png`、`<color>_bundle_open_front.png`：16 色 × 3 = 48 张。
- 既有的 `models/item/bundle.json` 与 `textures/item/bundle.png` 未被删改。

### 3.2 语言键

`lang/en_us.json` 新增 16 个 `item.minecraft.<color>_bundle` 与 4 个 `mco.*`，删除 0、修改 0。

### 3.3 迁移判定

全部是「增」。按红线 12 不处理：旧包不可能含有这些内容，也不需要适配。

## 4. 判定汇总

| 变更 | 类别 | 判定 |
|---|---|---|
| `redstone_torch_off` / `redstone_wall_torch_off` 的 `parent` | 改（B 类） | 可迁移；不迁移也安全（无死引用、无加载失败） |
| `template_redstone_torch(_wall)` 发光面拆分 | 改 | 等价重构，不迁移 |
| 中继器 / 比较器发光面 | 改 | 等价重构，不迁移 |
| 48 个收纳袋模型 + 48 张贴图 + 16 个语言键 | 增 | 不处理 |
| 2 个 unlit 模板 | 增 | 不处理 |