# Format 21 → 22：`grass → short_grass` 重命名与客户端 UI / 渲染杂项

本文档记录 [`refer/diff/21-22.patch`](../../../refer/diff/21-22.patch) 中 `Blocks.GRASS` 更名相关的客户端引用、资产及语言键对比，并列出 `SystemToast`、`EditBox`、`EnergySwirlLayer` 等非服务器包类改动明细。

---

## 1. `Blocks.GRASS` → `Blocks.SHORT_GRASS`（唯一资源包定义变更）

### 1.1 源码证据

补丁内共有 3 个客户端注册类将 `Blocks.GRASS` 替换为 `Blocks.SHORT_GRASS`（使注册 ID 由 `minecraft:grass` 变为 `minecraft:short_grass`，消除长期以来与 `minecraft:grass_block` 草方块的命名混淆）：

| 类与补丁位置 | 原代码 | 新代码 |
| :--- | :--- | :--- |
| `BlockColors.java` (`L193-204`) | `Blocks.GRASS` 登记草地生态群系着色 | `Blocks.SHORT_GRASS` |
| `ItemColors.java` (`L205-216`) | `Blocks.GRASS` 转发方块颜色回调 | `Blocks.SHORT_GRASS` |
| `ItemBlockRenderTypes.java` (`L962-973`) | `Blocks.GRASS` 登记 `RenderType.cutout()` | `Blocks.SHORT_GRASS` |

### 1.2 本地 `1.20.2` vs `1.20.3` 客户端 JAR 资产实证

对比两代 JAR 中所有含 `grass` 的 `assets/` 条目，**唯一增删改的文件对仅以下 4 项**（`grass_block`、`tall_grass`、`seagrass`、`tall_seagrass` 均未改动）：

| 类型 | 1.20.2 路径与内容 | 1.20.3 路径与内容 |
| :--- | :--- | :--- |
| 方块状态 | `assets/minecraft/blockstates/grass.json`（引用 `minecraft:block/grass`） | `assets/minecraft/blockstates/short_grass.json`（引用 `minecraft:block/short_grass`） |
| 方块模型 | `assets/minecraft/models/block/grass.json`（`parent: minecraft:block/tinted_cross`, `cross: minecraft:block/grass`） | `assets/minecraft/models/block/short_grass.json`（`cross: minecraft:block/short_grass`） |
| 物品模型 | `assets/minecraft/models/item/grass.json`（`parent: minecraft:item/generated`, `layer0: minecraft:block/grass`） | `assets/minecraft/models/item/short_grass.json`（`layer0: minecraft:block/short_grass`） |
| 纹理 | `assets/minecraft/textures/block/grass.png` | `assets/minecraft/textures/block/short_grass.png` |

`en_us.json` 核实（跨至 `26.1` JAR 均如此）：
- `block.minecraft.grass` = `"Grass"`（`1.20.2`、`1.20.3`、`26.1` 均保留；注意这只是原版语言文件的历史残留——注册名改后已无任何代码读取该键，属于死键）；
- `block.minecraft.short_grass` = `"Short Grass"`（`1.20.2` 为 `None`，自 `1.20.3` 起新增，供 `Blocks.SHORT_GRASS` 显示名称读取）。

### 1.3 `IntermediatePackUpgrades` `case 22` 实现剖析

[`IntermediatePackUpgrades.java`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L65-L69) 的 `case 22` 由 [`renameVanillaResource(workspace, 22, "grass", "short_grass", true)`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L151-L174) 与 [`migrateShortGrassLanguageKey22`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L689-L702) 两部分组成：
- **资产改名与引用改写**：
  - 将 `assets/minecraft/textures/{item,block}/grass.png`（含可选 `.mcmeta`）、`models/{item,block}/grass.json` 与 `blockstates/grass.json` 改名为 `short_grass.*`；
  - 遍历全包 `assets/<ns>/models/*.json`（不含 `models/equipment/`）与 `assets/<ns>/blockstates/*.json`，重写 `parent`、`textures[*]`、`overrides[*].model`、`elements[*].faces.*.texture`、`variants.*.model` 与 `multipart[*].apply.model` 中匹配 `"item/grass"` / `"block/grass"`（及带 `"minecraft:"` 前缀形式）的引用。
- **双兼容包（新旧并存）处理**（共享 `planFile` / `planTexturePair` 规划，`case 24` 的 `scute → turtle_scute` 同路径受益）：目标 `short_grass.*` 已被包内同名现代资源占用（含大小写折叠）时不再抛 `IOException` 中止整包升级，而是保护目标、删除无用旧 `grass.*` 并记录 warning；贴图 PNG 与 `.mcmeta` sidecar 成对同命运（任一目标占用则成对删，不把旧 sidecar 移植到占位目标 PNG 上——动画/滤波规格无法确认一致）。引用改写不受删除影响，仍统一指向新资源 ID（命中包内现代文件或原版默认资源兜底）。
- **语言键迁移（死键迁值删除）**：`block.minecraft.grass` → `block.minecraft.short_grass`，按格式 18 选项键的同款模式处理——旧键值迁入新键（新键已存在则只删旧键）。与本文档最初建议的「保留旧键 + 派生新键」不同：原版保留旧键只是 `en_us.json` 的历史残留，格式 22 起没有任何代码读取 `block.minecraft.grass`，保留旧键对呈现毫无贡献，按「无用即删」原则迁值后删除；两条路线对显示效果等价，删除避免了死键在包内长期堆积。

---

## 2. `SystemToastId` 重构与其余界面/引擎改动

| 类与补丁位置 | 核心变化 | 资产影响 |
| :--- | :--- | :--- |
| `SystemToast.java` (`L410-572`) | 内部枚举 `SystemToastIds` 重构为可实例化类 `SystemToastId`（支持自定义实例用于并行下载任务；移除未使用的 `TUTORIAL_HINT`）；新增 `forceHide()` 方法与 `forceHide(ToastComponent, SystemToastId)` 静态辅助；将 `if (this.messageLines == null)` 修为 `isEmpty()` | 无（渲染背景与字色不变） |
| `GameNarrator.java` (`L1-30`)、`Minecraft.java` (`L47-99`)、`PeriodicNotificationManager.java` (`L172-192`)、`EditWorldScreen.java` (`L629-655`)、`ClientPacketListener.java` (`L929-949`) | 随 `SystemToast.SystemToastIds` 同步更名为 `SystemToastId` | 无 |
| `EditBox.java` (`L217-409`) | 重构 `deleteChars` → `deleteCharsToPos(int)`；`insertText` 仅在 `k > 0` 时编辑，若截断落在 UTF-16 高代理字符前（`Character.isHighSurrogate`）则退一格避免半个代理对；`canConsumeInput` 从 `isVisible()` 改为 `isActive()`；移除多余覆写 `nextFocusPath` 与 `isMouseOver` | 无 |
| `KeyboardHandler.java` (`L31-42`)、`AnvilScreen.java` (`L617-628`)、`SelectWorldScreen.java` (`L656-678`) | 适配上述 `EditBox` 行为整理（`KeyboardHandler` 模式匹配、`AnvilScreen` 直接委托 `canConsumeInput`、`SelectWorldScreen` 删除冗余按键转发） | 无 |
| `Minecraft.java` (`L118-135`) | 修正 `pausePartialTick` 保存时机（`if (this.pause)` 误判修为 `if (bl3)`）；单人进服 `waitForServer` 等待条件加上 `\|\| this.overlay != null` | 无 |
| `EnergySwirlLayer.java` (`L974-996`) | 回退格式 21（`20-21.patch`）引入的 `yOffset(float)` 与 `getTextureLocation(entity)` 调用，恢复使用本类抽象方法 `this.getTextureLocation()` 与 `m * 0.01F % 1.0F` | 无 |
| `ReportEnvironment.java` (`L950-961`) | 内嵌客户端版本串 `"23w46a"` → `"1.20.3-pre1"` | 版本标定 |
