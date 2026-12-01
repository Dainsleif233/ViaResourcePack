# Format 18 → 19：客户端引擎内部重构（红线 12 C 类）

本卷补丁 `refer/diff/18-19.patch` 中所有「引擎内部重构」的取证明细。这些改动不读取、不解析、
不重新组织任何资源包资产，属于原版客户端内部实现演进，与资源包迁移职责完全隔离。

## 1. 渲染缓冲尺寸与 RenderType 清理

- `RenderType` 缓冲尺寸大改：`BIG` 2097152 → 4194304；`MEDIUM` 常量删除（原 262144，
  相关层升至 786432）；`SMALL` 131072 → 1536；全部 entity 层 256 → 1536；
  `translucent` 与 `translucent_moving_block` 2097152 → 786432；`tripwire` 262144 → 1536；
- 删除 `RenderType.TRANSLUCENT_NO_CRUMBLING` 与 `translucentNoCrumbling()`，
  `GameRenderer` 同步删除 `rendertype_translucent_no_crumbling` shader 注册
  （原版核心 shader 文件随之从版本资源中移除）。自定义资源包覆盖该 shader 的极端场景
  属于「原版删除的自有未用文件」，不产生破坏面；且 shader 迁移本就不在本模组职责内；
- `OutlineBufferSource` 缓冲 256 → 1536。
- **无资产影响**：缓冲大小是客户端内存管理，资源包侧无对应定义。

## 2. 区块渲染内存池

- 新增 `SectionBufferBuilderPool`：按 `maxMemory * 0.3` 与总缓冲需求定容的共享池；
- `SectionBufferBuilderPack` 改为实现 `AutoCloseable`；`RenderBuffers` 按
  `Runtime.availableProcessors()`（64 位取全量，否则 `min(n, 4)`）构建缓冲集；
- `SectionRenderDispatcher` 改为注入 `RenderBuffers` 并增加 `closed` 防护。
- **无资产影响**。

## 3. 崩溃与生命周期流程重构

- `Minecraft`：新增 `emergencySaveAndCrash`、`crash(Minecraft, File, CrashReport)`；
  `RenderBuffers` 构建失败（`OutOfMemoryError`）改为 TinyFileDialogs 弹窗 +
  `SilentInitException`；`doWorldLoad` 去掉 levelName 字符串参数，改用
  `levelStorageAccess.getLevelId()`；`SystemReport` 增加 Render Distance / Launcher name 行；
- `SoundEngine`：新增 `emergencyShutdown`；
- `Main`：bootstrap 阶段 try/catch；`Util.shutdownExecutors` 收尾；
- `ClientLevel`：crash report detail 新增 "Tracked entity count"。
- **无资产影响**。

## 4. 皮肤加载（authlib）重构

- `SkinManager` 改用 authlib `MinecraftSessionService.unpackTextures` /
  `getPackedTextures`；新增 `SignatureState`；缓存键改为 `CacheKey(UUID, Property)`；
  删除 `TextureInfo` 与 `getTextureProperty`。
- **无资产影响**：玩家皮肤仍走 `assets/<ns>/textures/entity/player/<variant>/<name>.png`
  既有约定，补丁未触碰该路径约定。

## 5. 屏幕回调与静态助手

- `ConfirmLinkScreen`：新增静态助手 `confirmLink(screen, url)` /
  `confirmLinkNow(screen, url)`，全站替换原先各屏幕自行拼接回调的写法
  （`TelemetryInfoScreen` 等随之简化）；
- `NoticeWithLinkScreen` / `BackupConfirmScreen`：回调签名改 `Runnable`；
- `DatapackLoadFailureScreen`：双回调 `cancel` / `safeMode`（`Runnable`），
  屏幕返回目标由 `GUI_TO_TITLE` 改为 `GUI_BACK`；
- `AccountProfileKeyPairManager`：异常消息改 "Missing public key"。
- **无资产影响**。

## 6. 世界加载流程重构

- `WorldOpenFlows`：`loadWorldStem(Dynamic<?>, ...)` 与
  `LevelStorageSource.getLevelDataAndDimensions` 配套调整；`createFreshLevel` 增加
  screen 参数；不兼容/损坏世界的提示入口见
  [crafter-and-new-features.md](crafter-and-new-features.md) §5；
- `EditWorldScreen`：重构为 `LinearLayout`，新增
  `create(Minecraft, LevelStorageAccess, BooleanConsumer)` 工厂与
  `hasWorldData` / `getDataTag`；
- `SelectWorldScreen`：按钮状态刷新改 `updateButtonStatus(LevelSummary)`；
- `OptimizeWorldScreen`：改用 `PackRepository` 构造。
- **无资产影响**：以上均为客户端存档与屏幕流程，不触碰资源包声明或资产路径。

## 7. 渲染与杂项微调

- `UI_BUTTON_CLICK` 音效事件由 `Holder` 解引用 `.value()`（多处）；
  `ServerStatusPinger` / `ServerSelectionList` 文本样式由 `withStyle` 改
  `withColor(-65536)` 直接着色；
- `AbstractWidget` 新增 `getWidth` / `getHeight`；`AbstractSelectionList` 的
  `clickedHeader` 返回改 `boolean`（`StatsScreen` 同步）；
  `Button` 新增 `DEFAULT_SPACING = 8`；
- `LevelRenderer` 抽取 `shootParticles(level, pos, random, type)`；
  `TntRenderer` 改用 `primedTnt.getBlockState()`；
- `ClientPacketListener` 新增 `handleChatMessageError`；
  `ClientTelemetryManager` 改用 `getLauncherBrand()`；
- `ReportEnvironment` 内嵌报告版本串 `"23w41a"` → `"23w42a"`（本补丁覆盖至 23w42a 的直接证据）。
- **无资产影响**。

## 8. 结论

上述全部条目均为原版客户端内部实现演进：既不改写任何资源包资产的定义方式，也不新增旧包
需要跟随的资产路径或 Schema。按红线 12，这些改动不产生迁移职责；`IntermediatePackUpgrades`
对 `case 19` 保持 `default`（空）即为本边界的完整实现。