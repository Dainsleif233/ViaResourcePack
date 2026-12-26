# Format 25 → 26 源码级变更分析（24w05b → 24w06a）

本文档基于反混淆源码补丁 [`refer/diff/25-26.patch`](../../../refer/diff/25-26.patch)（**26 个客户端类文件**：22 个修改文件 + 4 个新增文件 + 0 个删除文件，共 **2196 行** diff，全部位于 `net/minecraft/client/**`），系统梳理 Minecraft 资源包格式从 **Format 25**（`24w05a` – `24w05b`）跃迁至 **Format 26**（`24w06a` 起）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `24w05b` → `24w06a` 为锚点确认（[补丁 :2176](../../../refer/diff/25-26.patch#L2176)）。*

**核心结论**：
1. **字体系统重构（本 patch 核心，font/*.json 语义扩展但向后兼容，无需迁移）**：`forceUnicodeFont` 的「`minecraft:default` 整体重命名到 `minecraft:uniform`」机制（`FontManager.setRenames`）被废除，改为 **provider 级 `filter` 过滤**：font JSON 的 `providers` 列表条目新增可选 `filter` 对象（如 `{"uniform": true}` / `{"jp": false}`），以 `strictOptionalField` 解码且缺省 `Filter.ALWAYS_PASS`——不带 `filter` 的旧条目在任何选项组合下都激活，旧资源包 `font/*.json` 无需任何改动即保持原行为。同时新增 `japaneseGlyphVariants`（日语字形变体）选项与字体设置子屏。详见 [font-options-and-filters.md](font-options-and-filters.md)。
2. **粒子类型一对二拆分（A 类判定：不迁移，理由留痕）**：`minecraft:gust_emitter` 拆分为 `gust_emitter_large`（`Provider(3.0, 7, 0)`）与 `gust_emitter_small`（`Provider(1.0, 3, 2)`）（[补丁 :2009-2010](../../../refer/diff/25-26.patch#L2009-L2010)）。一对二且三参数（scale/lifetime/tickDelay）组合无法从旧单文件唯一推导，无法机械推导等价映射；且 `gust_emitter` 粒子类型仅存在于 `24w03a` – `24w05b` 快照窗口（格式 24–25），正式版资源包不可能合法携带其覆盖文件，判定不存在需要迁移的旧包内容。
3. **Pack API 与 known packs 协议（零资源包文件格式变化）**：`Pack.readMetaAndCreate` / `readPackMetadata` 改收 `PackLocationInfo` + `PackSelectionConfig` 记录，原版/内置/下载包的选择配置（fixed、插入位置、可移除性）收口为常量；客户端配置阶段新增 `handleSelectKnownPacks` 上报已知包，服务端选择后以 `SERVER_DATA` 资源参与 registry/tag 同步。均为引擎侧重构，不改变本地资源包文件格式，也不触及本模组的三个拦截点（本地路径 / 服务器路径 / 选包确认）。详见 [pack-api-known-packs-and-particles.md](pack-api-known-packs-and-particles.md)。
4. **纯内容与引擎杂项（红线 12 范畴）**：犰狳动画关键帧重做（纯 Java 代码动画定义）、`WindChargeModel` / `WindChargeRenderer` 基类化为 `AbstractWindCharge`（纹理路径仍 `textures/entity/projectiles/wind_charge.png`）、`GustSeedParticle.Provider` 参数化、`DebugScreenOverlay` 迭代器清理、`CreateWorldScreen` 签名调整——不动任何资产路径与文件格式。
5. **迁移实现对比**：格式节点 `26` 已收录进 [`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 路由链（`... 25 26 28 ...`），[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 无 `case 26`——按本项目逐节点设计，未经确认安全性的发布节点不做迁移（default 不动），而格式 26 经全量核对**没有任何需要迁移的资源包定义变更**，pass-through 即完整实现。

---

## 1. 版本与格式跃迁事实（26 个文件全览）

按职责将 [`refer/diff/25-26.patch`](../../../refer/diff/25-26.patch) 的 26 个文件划分为互斥的 4 组（`8 + 3 + 5 + 10 = 26`）：

- **字体系统重构**（8 文件：`2` 新增 + `6` 修改）：
  - `gui/font/FontOption.java`（新增）、`gui/screens/FontOptionsScreen.java`（新增）；
  - `Minecraft.java`、`Options.java`、`gui/font/FontManager.java`、`gui/font/FontSet.java`、`gui/font/providers/GlyphProviderDefinition.java`、`gui/screens/LanguageSelectScreen.java`；
  - 废除 `default→uniform` 整体重命名，引入 `FontOption`（`uniform` / `jp`）与 provider 级 `filter`（`Conditional` 包装 + `strictOptionalField("filter", ALWAYS_PASS)`），选项变化触发 `FontManager.updateOptions` 热重载，语言选择屏的强制 Unicode 字体按钮替换为字体设置子屏入口。
- **资源包 API 与选包模型**（3 文件修改）：
  - `resources/ClientPackSource.java`、`resources/server/DownloadedPackSource.java`、`gui/screens/packs/PackSelectionModel.java`；
  - `Pack` 构造/元数据读取签名重构为 `PackLocationInfo` + `PackSelectionConfig`，原版/内置/下载包选择配置收口为记录常量，选包界面插入顺序改读 `Pack::selectionConfig`。
- **Known packs 协议与 registry/tag 同步**（5 文件：`2` 新增 + `3` 修改）：
  - `multiplayer/KnownPacksManager.java`（新增）、`multiplayer/TagCollector.java`（新增）；
  - `multiplayer/ClientConfigurationPacketListenerImpl.java`、`multiplayer/ClientPacketListener.java`、`multiplayer/RegistryDataCollector.java`；
  - 配置阶段上报已知包并以服务端数据资源参与 registry 加载；tag 刷新拆分内置（熔炉缓存 / `Blocks.rebuildCache`）与通用（创造搜索树）两档。
- **内容与引擎杂项**（10 文件修改）：
  - `animation/definitions/ArmadilloAnimation.java`、`model/ArmadilloModel.java`（犰狳动画重做）；
  - `model/WindChargeModel.java`、`renderer/entity/WindChargeRenderer.java`、`renderer/entity/EntityRenderers.java`（风弹基类化 + `BREEZE_WIND_CHARGE` 注册）；
  - `particle/GustSeedParticle.java`、`particle/ParticleEngine.java`（粒子拆分与 Provider 参数化）；
  - `gui/components/DebugScreenOverlay.java`（迭代器清理）、`gui/screens/worldselection/CreateWorldScreen.java`（`fromSettings` 签名）、`multiplayer/chat/report/ReportEnvironment.java`（版本串 `24w05b` → `24w06a`）。

---

## 2. 变更分类与红线 12 判定

### 2.1 字体 `filter` 系统：格式定义扩展但向后兼容（无需迁移）

- font JSON 的 `providers` 列表从 `GlyphProviderDefinition` 直列变为 `GlyphProviderDefinition.Conditional`（definition + 可选 `filter`），`GlyphProviderDefinition.CODEC` 同时改用 `dispatchMap`（MAP_CODEC）——**JSON 结构不变**，新增的 `filter` 是可选字段且缺省 `ALWAYS_PASS`。
- 旧资源包（格式 ≤ 25）的任何合法 `font/*.json` 不含 `filter`，在新版解码为「无条件激活」，行为与旧版完全一致，不存在加载失败或静默丢字的可能——**属于「旧内容定义方式未变、新增可选扩展」**，按红线 12 不做任何迁移。
- 唯一的行为差异在原版机制侧：旧版开启强制 Unicode 字体时 `default` 被整体重命名到 `uniform`，旧包对 `font/default.json` 的覆写会被隐藏；新版无重命名，覆写继续生效且其无 `filter` 的 provider 始终激活——对旧包是可预测性改善，不构成迁移需求。

### 2.2 `gust_emitter` 粒子拆分：一对二，判定不迁移（理由留痕）

- `ParticleEngine` 注册处 `GUST_EMITTER` 消失，代之以 `GUST_EMITTER_LARGE(3.0, 7, 0)` 与 `GUST_EMITTER_SMALL(1.0, 3, 2)`。
- 若某包（理论上仅快照期手工制作）覆写了 `assets/<ns>/particles/gust_emitter.json`，该文件在格式 26 下成为死文件：游戏查不到该粒子类型，回退原版默认，**不阻断加载**。
- 不迁移的依据：(1) 一对二拆分，`scale`/`lifetime`/`tickDelayInBetween` 三参数组合无法从旧单文件唯一推导等价映射；(2) 两新类型的视觉语义不同（大风弹/小风弹），任意指定映射都会伪造内容，违反红线 12；(3) 该粒子类型只存活于 `24w03a` – `24w05b` 快照窗口，正式版资源包不可能合法携带覆盖文件，「不存在需要迁移的旧包内容」。遵照「无法推出的内容保留并记录原因」，本节即留痕。

### 2.3 纯引擎重构与内容更新（零资产定义变更）

- **Pack API / known packs / tag 同步**：见核心结论 3，文件格式与拦截点均不受影响。
- **犰狳动画**：`ARMADILLO_BALL_JUMP` → `ARMADILLO_ROLL_UP`、`ARMADILLO_BALL` → `ARMADILLO_PEEK`、新增 `ARMADILLO_ROLL_OUT`、`WALK` 改 Catmull-Rom 并新增 head 通道——全部是 `net/minecraft/client/animation/definitions` 内的 Java 代码动画定义，不是资源包文件。
- **风弹**：`WindChargeModel` / `WindChargeRenderer` 泛化为 `AbstractWindCharge`，`EntityRenderers` 为 `BREEZE_WIND_CHARGE` 注册同一 renderer；纹理仍 `textures/entity/projectiles/wind_charge.png`，无路径变更。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 / 证据来源 |
| :--- | :--- | :--- |
| [font-options-and-filters.md](font-options-and-filters.md) | `FontOption` / `Filter` / `Conditional` 编解码细节、`default→uniform` 重命名废除前后行为对照、旧包 JSON 兼容性判定 | `FontManager.java`、`FontSet.java`、`FontOption.java`（新）、`GlyphProviderDefinition.java`、`Options.java`、`FontOptionsScreen.java`（新）、`LanguageSelectScreen.java`、`Minecraft.java` |
| [pack-api-known-packs-and-particles.md](pack-api-known-packs-and-particles.md) | `PackLocationInfo` / `PackSelectionConfig` 签名重构、known packs 协议与 `TagCollector` 拆分、`gust_emitter` 拆分判定与杂项 | `ClientPackSource.java`、`DownloadedPackSource.java`、`PackSelectionModel.java`、`KnownPacksManager.java`（新）、`TagCollector.java`（新）、`ClientConfigurationPacketListenerImpl.java`、`ClientPacketListener.java`、`RegistryDataCollector.java`、`ParticleEngine.java`、`GustSeedParticle.java` 等 |

---

## 4. 迁移实现对比与观察项

| 差异项 | 格式 25 (`24w05b`) | 格式 26 (`24w06a`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `25` | 节点 `26` | [`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 已收录 `26`，路由链 `25 → 26` 直通；无 `case 26` | **已覆盖（pass-through）**：经 §2 全量核对无需迁移规则，default 不动即完整 |
| **font provider `filter`** | 无 `filter` 字段 | 条目可选 `filter` 对象，缺省 `ALWAYS_PASS` | 无代码处理（无 `case 26`） | **完整（无需迁移）**：缺省即旧行为，旧包 JSON 逐字兼容 |
| **强制 Unicode 字体机制** | `setRenames(default → uniform)` | 重命名废除，原版 provider 按选项过滤 | 无代码处理 | **完整（无需迁移）**；旧包 `default.json` 覆写在新版继续生效，行为差异对旧包是改善（见 [font-options-and-filters.md](font-options-and-filters.md)） |
| **`gust_emitter` 粒子覆盖** | `minecraft:gust_emitter` 单类型 | 拆为 `gust_emitter_large` / `gust_emitter_small` | 不干预 | **不迁移（判定留痕）**：一对二无法推导 + 快照窗口产物无正式版携带（§2.2） |
| **Pack API / known packs / tag 同步** | 旧签名 / 无协议 | `PackLocationInfo` + `PackSelectionConfig`；配置阶段 known packs 上报 | 不干预（本模组拦截点只换 File/Path/List） | **完整（零文件格式变化）** |
| **犰狳动画 / 风弹基类 / Provider 参数化** | 旧定义 | 代码侧重做，纹理路径不变 | 不干预，交由原版默认资源兜底 | **完整（遵从红线 12）** |

### 已覆盖与剩余验证

- 格式 26 无任何专有迁移规则是**判定结论而非遗漏**：本边界的全部资源包可见变化（font `filter` 可选扩展、粒子拆分、引擎重构）要么向后兼容，要么不构成「旧包既有内容的定义变更」。途经该节点的升级（如 22 → 28）中，`case 22` / `case 24` / `case 25` 的既有规则在各自节点照常执行，不受 26 影响。
- 观察项 1：font `Filter` 解码用 `unboundedMap(FontOption, BOOL)`，`FontOption` 仅收 `uniform` / `jp` 两个字符串；带未知键（如 `{"legacy": true}`）的 `filter` 会严格解码失败。这属于新格式特性，旧包不写 `filter` 即无风险。
- 观察项 2：`gust_emitter` 判定基于「该类型仅存在于 24w03a–24w05b 快照窗口」；若未来确认有正式版环境依赖该覆盖文件，可再评估，当前不做任何猜测性映射。
