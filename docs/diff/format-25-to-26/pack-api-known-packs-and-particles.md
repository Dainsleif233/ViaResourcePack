# 格式 26：Pack API 重构、known packs 协议与粒子拆分（24w05b → 24w06a）

本文档是 [README](README.md) 核心结论 2 / 3 / 4 的展开。涉及补丁文件：`resources/ClientPackSource.java`、`resources/server/DownloadedPackSource.java`、`gui/screens/packs/PackSelectionModel.java`、`multiplayer/KnownPacksManager.java`（新增）、`multiplayer/TagCollector.java`（新增）、`multiplayer/ClientConfigurationPacketListenerImpl.java`、`multiplayer/ClientPacketListener.java`、`multiplayer/RegistryDataCollector.java`、`particle/GustSeedParticle.java`、`particle/ParticleEngine.java`、`EntityRenderers.java`、`WindChargeModel.java`、`WindChargeRenderer.java`、`ArmadilloAnimation.java`、`ArmadilloModel.java`、`DebugScreenOverlay.java`、`CreateWorldScreen.java`。

## 1. Pack API 签名重构（零文件格式变化）

- `ClientPackSource`（[补丁 :2096-2128](../../../refer/diff/25-26.patch#L2096-L2128)）：`Pack.readMetaAndCreate(id, name, fixed, ..., Position, source)` 改收 `Pack.readMetaAndCreate(PackLocationInfo, resources, type, PackSelectionConfig)`；原版包信息收口为 `VANILLA_PACK_INFO`（id `vanilla`、`BUILT_IN`、内嵌 `CORE_PACK_INFO`），选择配置为 `VANILLA_SELECTION_CONFIG(true, BOTTOM, false)` / `BUILT_IN_SELECTION_CONFIG(false, TOP, false)`，并带 `KnownPack.vanilla(id)` 供协议上报。
- `DownloadedPackSource`（[补丁 :2186](../../../refer/diff/25-26.patch#L2186)）：`Pack.readPackInfo` → `Pack.readPackMetadata(packLocationInfo, resourcesSupplier, i)`；`Pack.create(...)` → 直接 `new Pack(...)` 并传 `DOWNLOADED_PACK_SELECTION(true, TOP, true)`；`FileResourcesSupplier(path, false)` 去掉布尔参数；`Info` 更名 `Metadata`。
- `PackSelectionModel.toggleSelection`：插入顺序从调用点传 `identity` 改读 `Pack::selectionConfig`——**fixed / 插入位置 / 可移除性**三个决策从各调用点参数收口进 `Pack` 自身的 `PackSelectionConfig` 记录。

**资源包含义**：这组重构只改变客户端 Java 内部的包元数据传递方式；资源包 ZIP 的目录结构、`pack.mcmeta`、文件布局完全不变。本模组的三个拦截点（本地发现/下载替换 File/Path/List<IdAndPath>、选包确认后重载）均不读取这些签名，无适配需求。

## 2. Known packs 协议接入 registry 同步（引擎侧协议能力）

- `ClientConfigurationPacketListenerImpl.handleSelectKnownPacks`（新增，[补丁 :1643](../../../refer/diff/25-26.patch#L1643)）：配置阶段服务端下发已知包列表，客户端回应本机已装且可信的资源包（版本 + id），命中后服务端选择这些包参与 registry 数据提供；配套 `runWithResources(Function<ResourceProvider, T>)`。
- `KnownPacksManager`（新增）：经 `ServerPacksSource.createVanillaTrustedRepository` 建可信仓库，`knownPackToId` 映射，`trySelectingPacks` / `createResourceManager` 返回 `SERVER_DATA` 的 `MultiPackResourceManager`——**服务端数据资源**与客户端资源包是两条通道，不读取、不改动用户资源包。
- `RegistryDataCollector`：`collectGameRegistries` / `loadRegistries` 增加 `ResourceProvider` 参数，registry 加载可消费上述服务端资源。
- `TagCollector`（从 `RegistryDataCollector` 抽出，新增）：`updateTags(access, bl)` 拆分两档刷新——内置 tag 后刷 `AbstractFurnaceBlockEntity.invalidateCache` + `Blocks.rebuildCache`，通用 tag 后刷 `CreativeModeTabs.searchTab().rebuildSearchTree()`；`ClientPacketListener.handleLogin` 去掉旧 `refreshTagDependentData`，`handleUpdateTags` 改用 `TagCollector`。

**资源包含义**：known packs 让「客户端已装资源包」能作为服务端 registry 数据来源被服务端按 id 复用，属于联网协议能力扩展；本地资源包文件格式、加载入口与优先级规则不变。对本模组的影响为零：hook 仍只替换发现/下载的 File/Path/List，`PackSelection` 读 `options.txt` 的默认转换策略不受影响。

## 3. `gust_emitter` 粒子拆分（判定不迁移，理由留痕）

- `GustSeedParticle`：`Provider` 参数化为 `Provider(double scale, int lifetime, int tickDelayInBetween)`。
- `ParticleEngine` 注册（[补丁 :2009-2010](../../../refer/diff/25-26.patch#L2009-L2010)）：`GUST_EMITTER` 单注册消失，代之以

  | 新粒子类型 | 参数 |
  | :--- | :--- |
  | `minecraft:gust_emitter_large` | `(3.0, 7, 0)` |
  | `minecraft:gust_emitter_small` | `(1.0, 3, 2)` |

- **不迁移的三条依据**：
  1. **一对二拆分无等价映射**：旧 `particles/gust_emitter.json` 覆盖文件没有唯一的目标——`scale`/`lifetime`/`tickDelay` 三参数组合（以及两新类型的视觉语义差异）无法从旧文件机械推导；
  2. **红线 12**：两个新类型是 1.20.5 开发期新内容，为旧覆盖文件指定任意映射等于伪造素材；
  3. **不存在合法旧包内容**：`gust_emitter` 粒子类型仅存在于 `24w03a` – `24w05b` 快照窗口（格式 24–25），正式版资源包不可能合法携带其覆盖文件；即便快照期手工包带此文件，格式 26 下它只是死文件（粒子类型查不到，回退原版默认），**不阻断加载**。

遵「无法推出的内容保留并记录原因」：本节即留痕，[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 不做处理。

## 4. 内容与引擎杂项（不动资产）

- **犰狳动画**（`ArmadilloAnimation` / `ArmadilloModel`）：`ARMADILLO_BALL_JUMP` → `ARMADILLO_ROLL_UP`（0.5s 关键帧重做）、`ARMADILLO_BALL` → `ARMADILLO_PEEK`（2.5s）、新增 `ARMADILLO_ROLL_OUT`（1.5s，[补丁 :675](../../../refer/diff/25-26.patch#L675)）；`WALK` 改 Catmull-Rom 插值并新增 head 通道。全部为 `net/minecraft/client/animation/definitions` 内 **Java 代码动画定义**，不是资源包文件；动画状态机接线（`rollOutAnimationState` 等，[补丁 :1573](../../../refer/diff/25-26.patch#L1573)）同属代码侧。
- **风弹基类化**：`WindChargeModel` / `WindChargeRenderer` 从 `WindCharge` 泛化为 `AbstractWindCharge`（[补丁 :1586-1598](../../../refer/diff/25-26.patch#L1586-L1598)、[:2033-2061](../../../refer/diff/25-26.patch#L2033-L2061)），`EntityRenderers` 为 `BREEZE_WIND_CHARGE` 注册同一 renderer；纹理路径仍 `textures/entity/projectiles/wind_charge.png`，无资产变更。
- **杂项清理**：`DebugScreenOverlay` 两处迭代器循环改 for-each；`CreateWorldScreen` 的 `WorldPresets.fromSettings(dimensions())` 改收整个 `selectedDimensions()`（[补丁 :1559-1560](../../../refer/diff/25-26.patch#L1559-L1560)）；`ReportEnvironment` 版本串 `24w05b` → `24w06a`（本 patch 的版本锚点）。

## 5. 迁移判定汇总

| 差异项 | 处置 | 依据 |
| :--- | :--- | :--- |
| Pack API / 选包配置收口 | 不处理 | 零文件格式变化，拦截点不触及 |
| known packs / `TagCollector` | 不处理 | 服务端数据通道，不读用户资源包 |
| `gust_emitter` → `large`/`small` | 不迁移（留痕） | 一对二无法推导；快照窗口产物无正式版携带；死文件不阻断加载 |
| 犰狳动画 / 风弹 / 杂项 | 不处理 | Java 代码侧定义，纹理路径不变，遵从红线 12 |
