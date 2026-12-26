# Format 21 → 22 源码级变更分析（23w46a → 1.20.3-pre1）

本文档基于反混淆源码补丁 [`refer/diff/21-22.patch`](../../../refer/diff/21-22.patch)（**27 个客户端类文件**：20 个修改文件 + 6 个新增文件 + 1 个删除文件，共 **2097 行** diff，全部位于 `net/minecraft/client/**`），系统梳理 Minecraft 资源包格式从 **Format 21**（23w45a–23w46a）跃迁至 **Format 22**（`1.20.3-pre1`）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

补丁内 `ReportEnvironment.getClientVersion()` 的内嵌版本串由 `"23w46a"` 改为 `"1.20.3-pre1"`，确证本补丁精确覆盖 `21 → 22` 这一个格式节点。

**核心结论**：
1. 本边界唯一的**旧资源包内容定义变更**是 **`minecraft:grass` → `minecraft:short_grass`**：`BlockColors`、`ItemColors` 与 `ItemBlockRenderTypes` 中的 `Blocks.GRASS` 全部更名为 `Blocks.SHORT_GRASS`，对应方块状态、模型、贴图由 `grass` 迁至 `short_grass`；`1.20.3` 新增语言键 `block.minecraft.short_grass`，同时仍保留 `block.minecraft.grass`（至 `26.1` 依然并存）。
2. 本补丁体量最大（超过 1100 行）的架构重构是 **服务器资源包与世界捆绑包系统重写**：删除旧 `client.resources.DownloadedPackSource`，新建 `client.resources.server.*` 多包下载/队列/哈希缓存体系；它不改变旧资源包内容格式，但构成了 `ViaResourcePack` 自身 **1.20.3+ 服务端适配层（`loadRequestedPacks`）与 1.14.4–1.20.2 旧链路（`ServerPackShortcut`）的源码分水岭**。
3. 其余改动为 `SystemToast.SystemToastId` 类重构、`EditBox` 文本与代理对边界修复、`EnergySwirlLayer` 回退 20→21 签名变更、`Minecraft` 断连与暂停帧清理等纯客户端内部演进，无资源包资产影响。
4. **迁移实现对比**：`PackFormatHistory` 已包含 `22` 节点，[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L65-L69) `case 22` 通过 `renameVanillaResource(workspace, 22, "grass", "short_grass", true)` 覆盖主干路径与引用搬迁；初版文档审出的 3 项待完善点（语言键迁移、双兼容包冲突中止、测试空白）**均已实现闭环**，实现口径见 §4。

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
  - `block.minecraft.grass`（`"Grass"`）：在 `1.20.2`、`1.20.3` 乃至 `26.1` 中均**依然保留**（注意：这只是原版语言文件的历史残留，注册名变更后已无任何代码读取该键）；
  - `block.minecraft.short_grass`（`"Short Grass"`）：`1.20.2` 不存在，自 `1.20.3` 起新增并作为 `Blocks.SHORT_GRASS` 的显示名称键；
  - 迁移口径：与格式 18 `options.language` 的既有行为一致，按**死键迁值删除**处理——旧键值迁入新键（新键已存在则只删旧键），且只作用于**原版命名空间**语言文件（自定义命名空间不属于本次原版方块改名，原样保留 + 含旧键时警告留痕）。最初文档建议的「保留旧键 + 派生新键」已修正：保留一个无消费方的死键对呈现毫无贡献，仅造成死键堆积。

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
| **`grass` 资产路径与模型/状态引用** | `grass.json` / `grass.png` | `short_grass.json` / `short_grass.png` | `renameVanillaResource(workspace, 22, "grass", "short_grass", true)` 经 `planFile` / `planTexturePair` 规划移动四类文件与可选 `item/grass.png`（含 sidecar）并改写模型/状态引用；目标被占用时保新删旧 | **完整（含双兼容包处理，原缺陷 ② 已修复）** |
| **`grass` 翻译键** | `block.minecraft.grass` | 保留 `block.minecraft.grass`，方块改读新增键 `block.minecraft.short_grass` | `migrateShortGrassLanguageKey22` 经共享 `migrateVanillaDeadLanguageKey` 在原版命名空间语言文件内将旧键值迁入新键并删除旧键（死键迁值删除；自定义命名空间原样保留 + 含旧键时警告留痕） | **完整（原缺口 ① 已实现；范围已按原版/自定义命名空间分层收敛）** |
| **服务器包 / 下载缓存重写** | 旧 `server-resource-packs/` | `downloads/` + `ServerPackManager` + `loadRequestedPacks(List<IdAndPath>)` | `1.20.3+` 适配器已切换为 `DownloadedPackSourceMixin` 拦截 `loadRequestedPacks`，无需资产转换 | **完整（适配层已对应重构）** |
| **Toast / EditBox / EnergySwirlLayer** | 旧实现 | 类重构 / 代理对修复 / 签名回退 | 引擎内部，无资产影响 | **无需迁移** |

### 初版审出的 3 项待完善点（已全部闭环）

1. **缺口 ① — 语言键迁移**（已实现，口径修正为死键迁值删除）：
   - `case 22` 新增 [`migrateShortGrassLanguageKey22`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L690-L694)，经共享 [`migrateVanillaDeadLanguageKey`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L696-L716) 在原版命名空间（`assets/minecraft/lang/*.json`，大小写折叠比对前缀）内做死键迁值删除：`block.minecraft.grass` 存在则迁值到 `block.minecraft.short_grass`（新键已存在则只删旧键）；自定义命名空间语言文件保留原样，含旧键时警告留痕。与初版建议的「保留旧键 + 派生」不同——原版保留旧键只是 `en_us.json` 残留，格式 22 起无任何消费方，迁值删除与保留派生对显示效果等价，且不会在包内堆积死键。
2. **缺陷 ② — 双兼容包冲突中止整包转换**（已修复，保新删旧）：
   - [`renameVanillaResource`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L151-L174) 重写为 `planFile` / `planTexturePair` 规划：目标空闲才进入 `moveFiles`；目标被包内同名现代资源占用（含大小写折叠）时删除无用旧文件并记录 warning，不再抛 `IOException` 中止升级；
   - 贴图 PNG 与 `.mcmeta` sidecar **成对同命运**：任一目标被占用则成对删除，不把旧 sidecar 移植到占位目标 PNG 上（动画/滤波规格无法确认一致）；引用改写不受删除影响，统一指向新资源 ID（命中包内现代文件或原版默认资源兜底）；
   - 共用 [`renameVanillaResource`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L151-L174) 的 `case 24` `scute → turtle_scute` 同步受益。
3. **空白 ③ — 单元测试**（已补齐）：
   - [`IntermediateFormat22UpgradeTest`](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat22UpgradeTest.java)：3 用例覆盖「全量改名 + 引用改写 + 死键迁移」「双兼容包保新删旧 + 陈旧引用改写」「自定义命名空间资产不触碰但跨命名空间引用改写生效（语言键迁移仅原版命名空间，自定义语言文件保留旧键并警告）」；
   - [`IntermediateFormat24UpgradeTest`](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat24UpgradeTest.java)：2 用例锁定共享路径——`scute` 双并存不冲突删旧保新、目标空闲正常改名。
