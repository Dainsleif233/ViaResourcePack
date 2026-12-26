# chain → iron_chain 改名（66.0 → 67.0）

## 1. 证据

- **资产差分**：25w34b → 25w35a 的 `assets/minecraft` 删除 6 个条目、新增 6 个条目，其余 102 个变更为无关文件。脚本 `build/stage/vrp67/assetdiff.py`，报告 `assets-diff-34b-35a.json`。
  - 删除：`blockstates/chain.json`、`items/chain.json`、`models/block/chain.json`、`models/item/chain.json`、`textures/block/chain.png`、`textures/item/chain.png`
  - 新增：上述 6 个路径把 `chain` 换成 `iron_chain`
- **纹理逐字节相同**（两个 JAR 内解出后比对 sha1）：
  - `textures/block/chain.png` = `textures/block/iron_chain.png` = `03f84f1399a9032257a0c84ee5d242a4d7a3906d`
  - `textures/item/chain.png` = `textures/item/iron_chain.png` = `4f76859d3eb150b761666a5502b975451a8e0758`
- **4 个 JSON 只改引用**（25w34b 与 25w35a 的 JAR 内文件逐行 diff）：
  - `blockstates/chain.json`：`axis=x`、`axis=y`、`axis=z` 三个 variant 的 `"model": "minecraft:block/chain"` → `"minecraft:block/iron_chain"`（`x`/`y` 等旋转字段不变）。
  - `items/chain.json`：`"model": "minecraft:item/chain"` → `"minecraft:item/iron_chain"`（`type` 仍为 `minecraft:model`）。
  - `models/block/chain.json`：parent 仍为 `minecraft:block/template_chain`，`"texture": "minecraft:block/chain"` → `"minecraft:block/iron_chain"`。
  - `models/item/chain.json`：parent 仍为 `minecraft:item/generated`，`"layer0": "minecraft:item/chain"` → `"minecraft:item/iron_chain"`。
- **Java 侧同步改名**：`refer/diff/66.0-67.0.patch:122-129`（`BlockModelGenerators`）里 `registerSimpleFlatItemModel(Items.CHAIN)` 改为 `Items.IRON_CHAIN`（实际改动在 `:126-127`）；下一行的 `Items.COPPER_CHAIN` 未变。
- **语言**：`en_us` 中 `block.minecraft.chain` 的值由 `Iron Chain` 改为 `Chain`，并新增 `block.minecraft.iron_chain` = `Iron Chain`。
- **全量引用扫描**：66 的全部 assets 中只有上面 4 个 JSON 引用 `block/chain` 或 `item/chain`，因此这次改名在原版资源内部是自洽的。

## 2. 67 中的资源形态

| 66 路径 | 67 路径 | 内容 |
|---|---|---|
| `blockstates/chain.json` | `blockstates/iron_chain.json` | 三个 axis variant，model 指向 `block/iron_chain` |
| `items/chain.json` | `items/iron_chain.json` | `minecraft:model`，model 指向 `item/iron_chain` |
| `models/block/chain.json` | `models/block/iron_chain.json` | parent `block/template_chain`，texture 指向 `block/iron_chain` |
| `models/item/chain.json` | `models/item/iron_chain.json` | parent `item/generated`，layer0 指向 `item/iron_chain` |
| `textures/block/chain.png` | `textures/block/iron_chain.png` | 字节完全相同 |
| `textures/item/chain.png` | `textures/item/iron_chain.png` | 字节完全相同 |

67 中 `minecraft:chain` 方块与物品不再存在（Java 侧改为 `IRON_CHAIN`），`minecraft:iron_chain` 使用上述资源。

## 3. 旧包覆写的后果

旧包按 66 及更早的路径覆写时，67 里已经没有对应的原版消费者：

| 覆写 | 67 中的后果 |
|---|---|
| `assets/minecraft/blockstates/chain.json` | 没有 `minecraft:chain` 方块，整份定义无消费者，静默失效（不报错） |
| `assets/minecraft/items/chain.json` | 没有 `minecraft:chain` 物品，静默失效 |
| `assets/minecraft/models/block/chain.json` | 文件仍可加载，但原版 blockstate 不再引用；只有包内自定义模型引用时才有可见效果 |
| `assets/minecraft/models/item/chain.json` | 同上 |
| `assets/minecraft/textures/block/chain.png` | 无原版引用；包内模型若引用旧 id 仍可显示 |
| `assets/minecraft/textures/item/chain.png` | 同上 |

也就是说，作者对链条的自定义外观不会自动转移到 `iron_chain`，`iron_chain` 回落到原版默认资源。这正是需要迁移的原因。

## 4. 迁移规则（红线 13「挪」）

1. **命名空间**：只处理 `assets/minecraft/` 下的这 6 组路径（红线 13 只针对原版命名空间；与 format 47 的 creaking_heart 修正口径一致）。其他命名空间不动。
2. **改名**：源存在、目标不存在 → 移动；PNG 的 `.mcmeta` 侧车与 PNG 成对处理（只有侧车时也移动）。
3. **目标已存在**：说明作者已提前适配 → 删除源、保留目标，并告警；不得覆盖目标（红线 13）。
4. **引用同步改写**：在 `assets/minecraft/**/*.json` 内把精确引用 `minecraft:block/chain` → `minecraft:block/iron_chain`、`minecraft:item/chain` → `minecraft:item/iron_chain`（词边界匹配，排除 `copper_chain`、`chain_command_block`、`chainmail`、`template_chain`）；可选同时处理无命名空间的 `block/chain`、`item/chain`。
5. **语言（可选）**：目标键不存在时把 `block.minecraft.chain` 复制为 `block.minecraft.iron_chain`；67 仍保留旧键，所以不删旧键（与 96/97 的 `migrateExplorerMaps` 语言处理一致）。
6. **幂等**：第二次运行时没有 `chain` 文件，不产生任何改动。

关于「移动」还是「复制后保留来源」：现有 `ModernPackUpgrades` 的 `AliasFiles`（[ModernPackUpgrades.java:562](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L562)）在 96/97 的重命名里是复制并保留来源，以照顾包内不受管理的引用。但红线 13 明确要求「挪」，且 47 的 creaking_heart 已按「删旧保新」修正过，因此这里建议真正移动；若后续发现自定义命名空间引用旧 id 的情况需要照顾，再退回别名方案。

已实现：`ModernPackUpgrades.migrateChainRename`（67.0 分支）采用真正移动，冲突时删旧保新并告警；引用改写只覆盖 `assets/minecraft`。测试见 `ModernFormat67UpgradeTest`（7 个用例）。

## 5. 边界情况

- 包内同时有 `chain` 与 `iron_chain`：按第 4 节第 3 条删旧保新并告警。
- 只有 `chain.png.mcmeta` 没有 PNG：侧车单独移动。
- 坏 JSON（无法解析）：不改写，保留原文件并告警。
- `textures/block/chain_command_block*.png`、`copper_chain*.png`、`chainmail*.png`、`template_chain.json`：词边界不匹配，不受影响。
- 包内自定义模型引用 `minecraft:block/chain`：在 minecraft 命名空间内会被改写，继续指向新文件。
- overlays：升级前已物化到工作树，按最终工作树处理（与现有流程一致）。
- 包声明 67 或更高：路线从 67 之后开始，不经过 67 节点，不处理（正确，包已面向新格式）。

## 6. 测试清单

- 覆写 6 组旧路径 → 全部改名为 `iron_chain`，内容不变。
- 同时存在 `chain.json` 与 `iron_chain.json` → 保留 `iron_chain`、删除 `chain` 并告警。
- `blockstates/chain.json` 中的 `minecraft:block/chain` 被改写；`copper_chain`、`chain_command_block` 不被改写。
- 自定义命名空间 `assets/example/...` 中的 chain 文件与引用不动。
- 包里没有 chain 文件 → 无改动、无告警。
- 连续执行两次 → 第二次无改动（幂等）。
- 坏 JSON → 保留并告警。
- 语言键（若实现）：目标键不存在时复制，已存在时不覆盖。

## 7. 红线判定

- **12（只迁移旧包既有内容）**：只改名既有文件，不新增任何资源。
- **13（挪）**：改路径并同步改引用；目标已存在时删旧保新。
- **14（只管当前节点）**：只处理 66 → 67 的 chain 改名，不预判后续版本的链条资源。
