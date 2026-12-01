# Format 18 → 19：Crafter 与新特性增量（红线 12 A 类）

本卷补丁 `refer/diff/18-19.patch` 中所有「新增内容」的取证明细。全部条目在格式 18 及更早版本
中不存在，旧资源包不可能引用；按红线 12 一律不猜测、不补齐、不伪造，交由原版默认资源兜底。

## 1. Crafter（合成器）全家桶

1.20.3 开发周期首个新增的大块功能（补丁窗口内进入实验→正式流程）：

- **容器贴图**：`CrafterScreen` 以 `textures/gui/container/crafter.png` 为背景贴图绘制 3×3
  合成网格；禁用槽位改用精灵常量 `DISABLED_SLOT_LOCATION_SPRITE` 以 `blitSprite` 绘制。
- **菜单注册**：`MenuScreens` 新增 `MenuType.CRAFTER_3x3` 的界面构造注册。
- **语言键**：`gui.togglable_slot`（槽位启用/禁用交互提示）。
- **音效**：`SoundEvents.CRAFTER_CRAFT` 与 `CRAFTER_FAIL`，声源类别 `SoundSource.BLOCKS`；
  经 `ClientPacketListener` 的客户端事件分支交由 `LevelRenderer` 以事件 1049/1050 播放。
- **槽位状态协议**：新增 `ServerboundContainerSlotStateChangedPacket`；
  `MultiPlayerGameMode` 新增 `handleSlotStateChanged`；`AbstractContainerScreen` 新增
  `handleSlotStateChanged` 并将 `renderSlot` 可见性放宽为 `protected`（供子类钩子）。
- **红线 12 判定**：贴图、精灵、音效、键全部为 19 窗口新增资产定义，不存在旧→新定义变更；
  旧包中不存在 `gui/container/crafter.png`（该文件此前从未存在），无需任何迁移。

## 2. 隐藏标语选项（`hideSplashTexts`）

- `Options` 新增 `OptionInstance`：`options.hideSplashTexts`（布尔选项）；
- `TitleScreen` 渲染标语（splash）处按该选项 gating；
- `AccessibilityOptionsScreen` 选项列表加入该条目；
- 语言键 `options.hideSplashTexts` 与 `options.hideSplashTexts.tooltip` 均为新增键（非改名）。
- **红线 12 判定**：纯新增选项；旧包语言文件不可能含该键，无需迁移。

## 3. 白烟粒子（`white_smoke`）

- 新增 `ParticleType` `WHITE_SMOKE`（`minecraft:white_smoke`）；
- 新增 `WhiteSmokeParticle`（继承 `BaseAshSmokeParticle`），在 `ParticleEngine` 的
  provider 注册表中登记；
- `LevelRenderer` 将试炼刷怪笼（Trial Spawner）等的粒子发射抽取为
  `shootParticles(level, pos, random, type)`，部分调用点从 `SMOKE` 改用 `WHITE_SMOKE`。
- **红线 12 判定**：纯新增粒子类型；无旧粒子改名或贴图路径变化。

## 4. 损坏世界恢复界面（`RecoverWorldDataScreen`）

- 新界面 `RecoverWorldDataScreen` 及语言键族 `recover_world.title` / `bug_tracker` /
  `restore` / `no_fallback` / `done.title` / `done.success` / `done.failed` /
  `issue.none` / `issue.missing_file` / `message` / `restoring` / `state_entry` /
  `state_entry_unknown`；
- `WorldOpenFlows` 新增 `checkForBackupAndLoad` 入口流程，`QuickPlay` 与
  `TitleScreen` 的 demo 世界加载改走该入口；
- `LevelSummary` 重构出 `primaryActionActive` / `canJoin`，`WorldSelectionList`
  的条目动作相应调整。
- **红线 12 判定**：纯新增界面与键族；不涉及任何资源包资产。

## 5. 世界选择相关的键使用（非改名）

- `WorldSelectionList` 新增 `INCOMPATIBLE_VERSION_TOOLTIP` 常量，使用
  `selectWorld.incompatible.tooltip` 并以 `withColor(-65536)` 红色渲染；
- `WorldOpenFlows` 的不兼容 `AlertScreen` 使用 `selectWorld.incompatible.title` /
  `selectWorld.incompatible.description`；
- `WorldOpenFlows` 的加载占位界面 `GenericDirtMessageScreen` 使用
  `selectWorld.data_read` / `selectWorld.resource_load`。
- **边界说明**：lang 文件不在客户端代码补丁范围内，无法据此判定这些键是否在 18 已存在；
  但无论「沿用既有键」还是「新增键」，都只是客户端对键的**使用**，不构成对资源包既有内容的
  定义变更，不产生迁移职责。