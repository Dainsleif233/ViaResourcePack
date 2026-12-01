# Format 19 → 20 源码级变更分析（23w42a → 23w43a 快照）

本文档基于反混淆源码补丁 `refer/diff/19-20.patch`（27 个修改类文件、约 1780 行 diff，全部位于
`net/minecraft/client/**`），系统梳理 Minecraft 资源包格式从 **Format 19**（快照 23w42a）跃迁至
**Format 20**（快照 23w43a，1.20.3 开发周期）的核心定义变化，并按项目红线 12 逐项判定迁移职责。
补丁内 `ReportEnvironment` 的内嵌版本串由 `"23w42a"` 改为 `"23w43a"`，证明本补丁精确覆盖
19 → 20 这一个快照边界。

**核心结论**：本边界包含**一条真实的资产定义变更**——蝙蝠模型整体重做，贴图 UV 布局从
**64×64 重排为 32×32**（贴图路径 `entity/bat.png` 不变），自定义旧布局贴图无法机械重排，项目
以格式 20 的**迁移警告**处理；其余全部为引擎内部重构（主线新特性 `TickRateManager` / `/tick`
命令）与纯新增内容，无迁移职责。复选框组件虽重构了渲染布局（绘制盒 20×height → 17×17），
但取证确认精灵资产与元数据**两代完全一致**，不构成定义变更。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 快照 23w42a（Format 19）；
  - **目标基准**：Minecraft 快照 23w43a（Format 20，1.20.3 开发周期首个升号快照）。
- **主线新特性——`TickRateManager` 与 `/tick` 命令**（客户端侧证据）：
  - `Timer` 增加 `FloatUnaryOperator targetMsptProvider`，`tickDelta` 除以动态 MSPT；
  - `ClientLevel` 新增 `tickRateManager()` 并以 `isEntityFrozen` 门控实体 tick；
  - `ClientPacketListener` 新增 `handleTickingState` / `handleTickingStep`
    （`ClientboundTickingStatePacket` / `ClientboundTickingStepPacket`）；
  - `GameRenderer` / `LevelRenderer` 全线以 `runsNormally()` 门控雨雪、Boss 血条压暗、粒子、
    云、天气与后处理链，被冻结实体的 partial tick 一律取 `1.0F`。
- **蝙蝠模型整体重做**：新增 `BatAnimation`（BAT_RESTING / BAT_FLYING 关键帧）、
  `BatModel` 换用动画状态机 + `RenderType::entityCutout`，几何与 UV 全新；
  `BatRenderer` 删除 `scale(0.35F)` 与悬停摆动代码（烘焙进新模型）。
- **复选框组件重构**：`Checkbox` 改 `Checkbox.builder(Component, Font)` Builder API，
  绘制盒由 `20×height` 改为 `boxSize(font) = 17×17`。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类：贴图组织重排（需介入迁移：保留原文件并发出迁移警告）

1. **蝙蝠贴图 UV 布局 64×64 → 32×32**（`BatModel.createBodyLayer` 的
   `LayerDefinition.create(meshDefinition, 64, 64)` → `32, 32`）：
   - **取证**（misode/mcmeta 资产对照）：`textures/entity/bat.png` 在 1.20.2 / 23w42a 为
     **64×64**（586 字节），自 23w43a 起为 **32×32**（349 字节）；
   - **影响**：贴图路径不变，但 UV 坐标系整体重排——为旧 64×64 布局绘制的自定义
     `entity/bat.png` 在 20+ 下取样坐标错位，渲染花屏；
   - **迁移处置**：像素画内容重排无法机械推导（不属于任何可计算的图像变换）。
     `IntermediatePackUpgrades` `case 20`（`deleteBatTextures`）按「旧资源在新版已无用则删除」
     的项目约定处理：**minecraft 命名空间的旧贴图（含 `.mcmeta` 边车）直接删除并发出警告**——
     旧 64×64 布局贴图在新版必然取样错位，已无使用价值，删除后由原版 32×32 默认资源兜底；
     **自定义命名空间保留并警告**（读取方可能是未跟进重排的模组模型，无法确认无用）。
   - 单元测试：`IntermediateFormat20UpgradeTest`（删除+警告+边车清理、无贴图时静默、
     自定义命名空间保留+警告）。

### 2.2 「渲染布局变化 ≠ 定义变更」：复选框（Checkbox）取证判定

- 代码层：绘制盒从 `blitSprite(sprite, x, y, 20, this.height)` 改为
  `blitSprite(sprite, getX(), getY(), 17, 17)`（`boxSize(font) = 9 + 8 = 17`），文字与布局随动；
- 资产层取证（misode/mcmeta）：`textures/gui/sprites/widget/checkbox.png` 在
  1.20.2 / 23w42a / 23w43a / 23w45a / 1.20.3 **全部为 20×20、268 字节（逐字节一致）**，
  且两代均**无** `.mcmeta`（无九宫格缩放声明）；
- **判定**：精灵文件、路径与缩放声明零变化，客户端只是把 20×20 精灵绘制进更小的 17×17 盒
  （blit 时缩放），原版自身贴图同样被缩放——不构成资源包资产定义变更，无需迁移。
  `ClassicWidgetDetails` 在格式 16 产出的 20×20 复选框精灵依然正确。
- `Checkbox.builder` API 重构、`BackupConfirmScreen` / `WarningScreen` / `TelemetryInfoScreen`
  调用方适配均为纯代码演进。

### 2.3 A/C 类：纯增量与引擎内部（无需迁移）

- **A 类纯增量**：拼图方块界面 `placement_priority` 编辑框与新语言键
  `jigsaw_block.placement_priority[_tooltip]`（数据包特性）；遥测界面新键
  `telemetry.event.optional.disabled`、`telemetry_info.opt_in.description`；
- **C 类引擎内部**：`TickRateManager` 全家桶、`ItemBlockRenderTypes` 为 9 个铜格栅变体登记
  cutout 渲染层、`TpsDebugChart` 动态 TPS、`MinecartSoundInstance` 音调更新门控、
  `IntegratedServer.isPaused()`、`ArrowLayer` 构造参数（`ItemStack.EMPTY`）、
  `DebugRenderer.renderFilledUnitCube` 助手等。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [bat-model-and-checkbox.md](bat-model-and-checkbox.md) | 蝙蝠模型重做与新旧 UV 布局对照、`bat.png` 64×64 → 32×32 取证、复选框 17×17 绘制盒与精灵资产一致性取证 | `BatModel.java`、`BatAnimation.java`、`BatRenderer.java`、`PartNames.java`、`Checkbox.java` |
| [tick-rate-manager-and-engine.md](tick-rate-manager-and-engine.md) | `TickRateManager` / `/tick` 命令客户端实现、渲染门控与 partial tick 冻结、铜格栅渲染层与调试渲染杂项 | `Timer.java`、`Minecraft.java`、`ClientLevel.java`、`ClientPacketListener.java`、`GameRenderer.java`、`LevelRenderer.java`、`ItemBlockRenderTypes.java` |

---

## 4. 迁移实现对比与总结

| 特性 / 差异项 | 23w42a (格式 19) | 23w43a (格式 20) | ViaResourcePack 当前实现 | 状态与评估 |
| :--- | :--- | :--- | :--- | :---: |
| **蝙蝠贴图 UV 布局** | `entity/bat.png` 64×64 布局 | 32×32 全新 UV 布局（路径不变） | `case 20` 删除 minecraft 命名空间旧贴图（原版默认兜底）并警告；自定义命名空间保留+警告 | **完整实现 (删除迁移)** |
| **复选框精灵与缩放** | `widget/checkbox.png` 20×20，无 mcmeta | 绘制盒 17×17；资产与元数据两代逐字节一致 | 无定义变更，无需迁移；格式 16 产物依然正确 | **完整实现 (零定义变更)** |
| **`/tick` 命令与实体冻结** | 不存在 | `TickRateManager` + 同步协议包 + 渲染门控 | 引擎内部，无资产影响 | **设计上安全隔离** |
| **铜格栅渲染层** | 不存在 | 9 个变体登记 cutout | 新方块注册表层，引擎内部 | **设计上安全隔离** |
| **拼图/遥测新语言键** | 不存在 | `jigsaw_block.placement_priority[_tooltip]` 等 | 纯新增键，无改名迁移点 | **完整实现 (遵从红线 12)** |
| **格式路由识别** | 路由支持 19 | 路由支持 20 | `PackFormatHistory.FORMATS` 含 `19 20 21`，严格逐级分发；`case 20` 已注册蝙蝠警告 | **完整实现** |

**结论**：格式 19 → 20 是 1.20.3 快照期的首个边界。唯一需要介入的迁移点是蝙蝠贴图 UV 重排——
由于像素画重排不可机械推导，项目按「删除无用旧贴图（原版默认资源兜底）+ 警告」实现
（`case 20`），复选框经资产取证判定为零定义变更。项目对本边界的迁移**已经完整**。