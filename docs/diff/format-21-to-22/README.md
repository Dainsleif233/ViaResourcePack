# Format 21 → 22 源码级变更分析（23w46a → 1.20.3-pre1）

本文档基于反混淆源码补丁 [`refer/diff/21-22.patch`](../../../refer/diff/21-22.patch)（**27 个客户端类文件**：20 个修改文件 + 6 个新增文件 + 1 个删除文件，共 **2097 行** diff，全部位于 `net/minecraft/client/**`），系统梳理 Minecraft 资源包格式从 **Format 21**（23w45a–23w46a）跃迁至 **Format 22**（`1.20.3-pre1`）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

补丁内 `ReportEnvironment.getClientVersion()` 的内嵌版本串由 `"23w46a"` 改为 `"1.20.3-pre1"`，确证本补丁精确覆盖 `21 → 22` 这一个格式节点。

**核心结论**：
1. 本边界唯一的**旧资源包内容定义变更**是 **`minecraft:grass` → `minecraft:short_grass`**：`BlockColors`、`ItemColors` 与 `ItemBlockRenderTypes` 中的 `Blocks.GRASS` 全部更名为 `Blocks.SHORT_GRASS`，对应方块状态、模型、贴图由 `grass` 迁至 `short_grass`；`1.20.3` 新增语言键 `block.minecraft.short_grass`，同时仍保留 `block.minecraft.grass`（至 `26.1` 依然并存）。
2. 本补丁体量最大（超过 1100 行）的架构重构是 **服务器资源包与世界捆绑包系统重写**：删除旧 `client.resources.DownloadedPackSource`，新建 `client.resources.server.*` 多包下载/队列/哈希缓存体系；它不改变旧资源包内容格式，但构成了 `ViaResourcePack` 自身 **1.20.3+ 服务端适配层（`loadRequestedPacks`）与 1.14.4–1.20.2 旧链路（`ServerPackShortcut`）的源码分水岭**。
3. 其余改动为 `SystemToast.SystemToastId` 类重构、`EditBox` 文本与代理对边界修复、`EnergySwirlLayer` 回退 20→21 签名变更、`Minecraft` 断连与暂停帧清理等纯客户端内部演进，无资源包资产影响。
4. **迁移实现对比**：`PackFormatHistory` 已包含 `22` 节点，[`IntermediatePackUpgrades`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L63) `case 22` 通过 `renameVanillaResource(workspace, 22, "grass", "short_grass", true)` 覆盖了主干路径与引用搬迁；但对照本仓库规范仍存在 **2 处真实代码/规则缺陷与 1 处测试空白**（见 §4）：缺少 `block.minecraft.grass → block.minecraft.short_grass` 语言键拆键派生、源/目标并存时直接抛 `IOException` 中止整包转换、以及全仓没有格式 22 单元测试。

---

## 1. 版本与格式跃迁事实（27 个文件全览）

- **版本锚点**：`ReportEnvironment` `"23w46a"` → `"1.20.3-pre1"`（`refer/diff/21-22.patch:950-961`）。
- **`Blocks.GRASS` → `Blocks.SHORT_GRASS`**（3 个客户端渲染/着色注册类）：
  - `BlockColors.java`、`ItemColors.java`、`ItemBlockRenderTypes.java` 将 `Blocks.GRASS` 替换为 `Blocks.SHORT_GRASS`。
- **服务器包 / 世界捆绑包管线重写**（1 删 + 6 新增 + 6 调用方改造，共 13 个文件）：
  - 删除 `net/minecraft/client/resources/DownloadedPackSource.java`；
  - 新增 `net/minecraft/client/resources/server/`：`DownloadedPackSource`、`ServerPackManager`、`PackReloadConfig`、`PackDownloader`、`PackLoadFeedback`、`package-info`；
  - 改造调用方：`Minecraft`、`WorldOpenFlows`、`ClientCommonPacketListenerImpl`、`ClientConfigurationPacketListenerImpl`、`ConnectScreen`、`ClientHandshakePacketListenerImpl`（`HttpUtil.DOWNLOAD_EXECUTOR` → `Util.ioPool()`）。
- **Toast / 输入框 / 渲染杂项重构**（10 个文件）：
  - `SystemToast`：`SystemToastIds` 枚举重命名为普通类 `SystemToastId` 并支持 `forceHide()`；同步更新 `GameNarrator`、`Minecraft`、`PeriodicNotificationManager`、`EditWorldScreen`、`ClientPacketListener`；
  - `EditBox`：抽取 `deleteCharsToPos`、修复 `insertText` 截断代理对（`isHighSurrogate`）、简化 `nextFocusPath`/`isMouseOver`、`canConsumeInput` 改判 `isActive()`；同步清理 `KeyboardHandler`、`AnvilScreen`、`SelectWorldScreen`；
  - `EnergySwirlLayer`：回退 `20-21.patch` 的 `yOffset` 与 `getTextureLocation(entity)` 签名改动，恢复 `getTextureLocation()` 与 `m * 0.01F % 1.0F`。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类（原版命名空间内容改名与语言键拆键）：`grass` → `short_grass`

- **资产路径对照**（`1.20.2` vs `1.20.3` 客户端 JAR 逐条目比对）：
  - `assets/minecraft/blockstates/grass.json` → `short_grass.json`
  - `assets/minecraft/models/block/grass.json` → `short_grass.json`
  - `assets/minecraft/models/item/grass.json` → `short_grass.json`
  - `assets/minecraft/textures/block/grass.png` → `short_grass.png`
  - JSON 内部引用同步从 `"minecraft:block/grass"` 改为 `"minecraft:block/short_grass"`（`models/item/grass.json` 原样引用纹理槽 `"layer0": "minecraft:block/grass"`，不指向独立的 `textures/item/grass.png`）。
- **语言键实证**（`1.20.2` / `1.20.3` / `26.1` `en_us.json`）：
  - `block.minecraft.grass`（`"Grass"`）：在 `1.20.2`、`1.20.3` 乃至 `26.1` 中均**依然保留**（不能作为死键删除）；
  - `block.minecraft.short_grass`（`"Short Grass"`）：`1.20.2` 不存在，自 `1.20.3` 起新增并作为 `Blocks.SHORT_GRASS` 的显示名称键；
  - 属于与格式 18 `options.language`、格式 21 `options.accessibility` 完全同构的**拆键派生**：应保留 `block.minecraft.grass`，并在 `block.minecraft.short_grass` 不存在时复制旧值过去。

### 2.2 A/C 类：客户端下载缓存与内部重构（无需旧资源包资产迁移）

- **服务器包与下载队列**：仅将缓存落盘与卸载流程从旧 `server-resource-packs/` 改为 `downloads/`（按 `DownloadQueue` / SHA-1 管理），新增下载进度条 Toast 语言键 `download.pack.title`、`download.pack.progress.percent`、`download.pack.progress.bytes`、`download.pack.failed`。旧包不包含这些新增键，无需补全。
- **Toast / EditBox / EnergySwirlLayer**：纯客户端代码重构，与资源包内容无关。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [grass-rename-and-misc.md](grass-rename-and-misc.md) | `grass → short_grass` 代码/JAR 资产/语言键核对、`SystemToastId`/`EditBox`/`EnergySwirlLayer` 等杂项重构明细 | `BlockColors.java`、`ItemColors.java`、`ItemBlockRenderTypes.java`、`SystemToast.java`、`GameNarrator.java`、`PeriodicNotificationManager.java`、`EditBox.java`、`KeyboardHandler.java`、`AnvilScreen.java`、`EditWorldScreen.java`、`SelectWorldScreen.java`、`EnergySwirlLayer.java`、`ReportEnvironment.java` |
| [server-pack-rewrite.md](server-pack-rewrite.md) | 服务器资源包与世界捆绑包体系重写细节（`server/` 6 新类 + 旧类删除 + 协议/连接调用链），及对模组 1.20.3+ 适配器 Hook 的对照说明 | `resources/DownloadedPackSource.java`（删）、`resources/server/*.java`（6 新类）、`Minecraft.java`、`WorldOpenFlows.java`、`ClientCommonPacketListenerImpl.java`、`ClientConfigurationPacketListenerImpl.java`、`ClientHandshakePacketListenerImpl.java`、`ConnectScreen.java`、`ClientPacketListener.java` |

---

## 4. 迁移实现对比与已发现缺陷

| 差异项 | 格式 21 (`23w46a`) | 格式 22 (`1.20.3-pre1`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `21` | 节点 `22` | `PackFormatHistory.FORMATS` 已含 `22`，严格逐级进入 `case 22` | **已覆盖** |
| **`grass` 资产路径与模型/状态引用** | `grass.json` / `grass.png` | `short_grass.json` / `short_grass.png` | `renameVanillaResource(workspace, 22, "grass", "short_grass", true)` 移动四类文件与可选 `item/grass.png` 并改写模型/状态引用 | **主干已实现，存在冲突崩溃隐患（缺陷 ②）** |
| **`grass` 翻译键** | `block.minecraft.grass` | 保留 `block.minecraft.grass`，方块改读新增键 `block.minecraft.short_grass` | 当前未迁移 `lang/*.json` 中的 `block.minecraft.grass` | **缺失（缺口 ①）** |
| **服务器包 / 下载缓存重写** | 旧 `server-resource-packs/` | `downloads/` + `ServerPackManager` + `loadRequestedPacks(List<IdAndPath>)` | `1.20.3+` 适配器已切换为 `DownloadedPackSourceMixin` 拦截 `loadRequestedPacks`，无需资产转换 | **完整（适配层已对应重构）** |
| **Toast / EditBox / EnergySwirlLayer** | 旧实现 | 类重构 / 代理对修复 / 签名回退 | 引擎内部，无资产影响 | **无需迁移** |

### 当前 `case 22`（`renameVanillaResource`）的 3 项待完善点

1. **缺口 ① — 漏做 `block.minecraft.grass` → `block.minecraft.short_grass` 语言键拆键派生**：
   - 格式 22 起 `Blocks.SHORT_GRASS` 消费 `block.minecraft.short_grass`，但 `block.minecraft.grass` 在 `1.20.3`–`26.1` 仍保留；旧语言包（或经 Classic 4→7 迁移过来的包）若定制了 `block.minecraft.grass`，进入格式 22+ 后方块显示名称会静默回退原版 `"Short Grass"`。应按格式 18 / 21 同构方案在 `case 22` 中借助 `editLanguageJsons` 保留 `block.minecraft.grass` 并无冲突派生 `block.minecraft.short_grass`。
2. **缺陷 ② — 目标 `short_grass` 已存在或 sidecar 冲突时直接抛 `IOException` 中止整包转换**（[`IntermediatePackUpgrades.java#L145-L193`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L145-L193)）：
   - `renameVanillaResource` 把贴图/模型/blockstate 直接放进 `workspace.moveFiles(files)`，而 [`UpgradeWorkspace.moveFiles`](../../../src/main/java/top/syshub/viarp/convert/UpgradeWorkspace.java#L118-L122) 一旦遇到目标已存在（或仅大小写不同的占用、或 `addTexturePair` 检查 sidecar 单边占用）就会直接抛 `IOException("Pack migration path collision: ...")` 使整包迁移失败；
   - 若旧包已经同时携带了 `short_grass` 与历史兼容的 `grass`（如双版本混合包），按仓库 `17d10b4`/`d49aefb` 的既定原则应当**保护已存在的 `short_grass` 现代目标并清理无用旧 `grass.*`**（及配对 sidecar），而不是炸毁整包转换。*(同用 `renameVanillaResource` 的 `case 24` `scute → turtle_scute` 也共用此路径。)*
3. **空白 ③ — 尚无任何针对格式 22 的单元测试**：
   - 目前 `src/test/` 下不存在覆盖 `case 22` / `short_grass`（乃至 `renameVanillaResource`）的测试类，建议补建 `IntermediateFormat22UpgradeTest`。
