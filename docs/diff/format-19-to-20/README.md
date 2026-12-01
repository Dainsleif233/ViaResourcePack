# Format 19 → 20 源码级变更分析（23w42a → 23w43a 快照）

本文档基于反混淆源码补丁 [`refer/diff/19-20.patch`](../../../refer/diff/19-20.patch)（**27 个客户端类文件**：26 个修改文件 + 1 个新增文件 `BatAnimation.java`，共 **1778 行** diff，全部位于 `net/minecraft/client/**`），系统梳理 Minecraft 资源包格式从 **Format 19**（快照 23w42a）跃迁至 **Format 20**（快照 23w43a，1.20.3 开发周期）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

补丁内 `ReportEnvironment.getClientVersion()` 的内嵌版本串由 `"23w42a"` 改为 `"23w43a"`，确认本补丁精确覆盖 `19 → 20` 这一个快照边界。

**核心结论**：
1. 本边界唯一影响既有资源包的资产定义变更是 **蝙蝠（`BatModel`）整体重做**：贴图路径保持 `assets/minecraft/textures/entity/bat.png` 不变，但贴图尺寸与 UV 坐标系从 **64×64** 重排为 **32×32**；
2. 复选框（`Checkbox`）虽将控件框绘制尺寸由 `20×height` 改为 `17×17`，但 4 张 `widget/checkbox*.png` 精灵与无 `.mcmeta` 状态在 `1.20.2` 与 `1.20.3` 客户端 JAR 中逐字节一致，**不构成资产定义变更**；
3. 其余改动全部属于 `TickRateManager`（`/tick` 命令）客户端门控、新方块渲染层登记、调试绘制辅助及新建模/新功能界面语言键增量，按红线 12 无需做旧包迁移。
4. **迁移实现评估**：主干逻辑已在 `IntermediatePackUpgrades` `case 20`（`deleteBatTextures`）实现并有单元测试覆盖；对照仓库后续确立的「B 类内容变更只处理原版精确路径」及边车规范复审后，早期实现的 **3 处边界瑕疵已全部收敛**（前缀全命名空间扫描、孤儿 sidecar 静默删除、大小写变体漏判，见 §4），文档原有统计/键名错误亦已随完整 patch 审校一并修正。

---

## 1. 版本与格式跃迁事实（27 个文件全览）

- **版本锚点**：`ReportEnvironment` `"23w42a"` → `"23w43a"`（`refer/diff/19-20.patch:1195-1206`）。
- **主线新特性——`TickRateManager` 与 `/tick` 命令客户端同步与门控**（9 个直接相关类）：
  - `Timer`：构造注入 `FloatUnaryOperator targetMsptProvider`，`tickDelta` 按动态目标 MSPT 换算；
  - `Minecraft`：接入 `getTickTargetMillis`，`tick()` 推进 `level.tickRateManager().tick()`，并以 `runsNormally()` 门控 `textureManager.tick()`、`level.animateTick(...)` 与 `particleEngine.tick()`；
  - `ClientLevel`：新增 `tickRateManager` 实例与 getter，以 `runsNormally()` 门控 `tickTime()`、以 `!isEntityFrozen(entity)` 门控实体 tick；
  - `ClientPacketListener`：新增 `handleTickingState` 与 `handleTickingStep` 接收服务端 tick 状态同步；
  - `GameRenderer` / `LevelRenderer`：`tick` 字段重命名为 `confusionAnimationTick`（保持自增）；雨雪、Boss 压暗、图腾动画、`LevelRenderer.ticks` 与渲染插值全线受 `runsNormally()` / `isEntityFrozen()` 门控（冻结时采用 `g = 1.0F` 取代 `partialTick` `f`）；
  - `DebugScreenOverlay` / `TpsDebugChart`：F3 第二行追加 `(frozen - stepping)` / `(frozen)` / `(sprinting)` 状态标识与 `%.1f/%s ms` 显示，TPS 图表顶线与阈值按动态 MSPT 自适应；
  - `MinecartSoundInstance` / `IntegratedServer`：矿车音效递增受 `runsNormally()` 门控；`IntegratedServer` 覆写 `isPaused()`。
- **蝙蝠模型与动画重做**（4 个类）：
  - 新增 `BatAnimation`（`BAT_RESTING`、`BAT_FLYING` 关键帧动画）；
  - `BatModel` 改为 `RenderType::entityCutout`，引入 `root` 节点与 `feet` 部件（`PartNames.FEET`），网格与 UV 从 `64×64` 彻底重构为 `32×32`；
  - `BatRenderer` 删除 `scale(0.35F)` 与 `setupRotations` 悬停代码（缩放与姿态改由模型和关键帧动画承载），`BAT_LOCATION` 保持不变。
- **复选框组件重构与调用方迁移**（4 个类）：
  - `Checkbox` 删除旧构造器（及 `showLabel` 控制参数），改用 `Checkbox.builder(Component, Font)` 与 `OnValueChange` 回调，方块框改为 `boxSize(font) = 17`（`9 + 8`）的 `17×17` 缩放绘制；
  - `BackupConfirmScreen`、`WarningScreen`、`TelemetryInfoScreen` 同步切换至 Builder API。
- **其余界面、渲染注册与代码清理**（10 个类）：
  - `JigsawBlockEditScreen`：新增 `selectionPriorityEdit` 与 `placementPriorityEdit` 两个优先级输入框、重排 `jointButton` 与按钮行高、改用静态 `Component` 常量；
  - `TelemetryEventWidget` / `TelemetryInfoScreen`：禁用遥测条目改为灰色保留显示而非移除，`telemetryOptInExtra` 改为底部复选框；
  - `CrafterScreen`：以 `switch (clickType)` 统一 `PICKUP` / `SWAP` 对禁用空槽位的切换并抽取 `updateSlotState`；
  - `ItemBlockRenderTypes`：为 24 个新铜系列方块登记 `RenderType.cutout()`；
  - `DebugRenderer` / `RaidDebugRenderer` / `VillageSectionsDebugRenderer`：提取 `renderFilledUnitCube` 并改用 `AABB.encapsulatingFullBlocks`；
  - `ArrowLayer`：适配 `new Arrow(..., ItemStack.EMPTY)` 构造签名。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类（针对原版命名空间的贴图组织重排）：蝙蝠贴图 64×64 → 32×32

- **源码证据**：`BatModel.createBodyLayer()` 由 `LayerDefinition.create(meshDefinition, 64, 64)` 改为 `32, 32`，全部部位尺寸与 `texOffs` 重新排布，并新增 `feet` 部件（`refer/diff/19-20.patch:984-1030`）；`BatRenderer.BAT_LOCATION` 未变更（`textures/entity/bat.png`）。
- **本地客户端 JAR 实证**：
  - `1.20.2` 客户端 JAR：`assets/minecraft/textures/entity/bat.png` 为 **64×64**，**586 B**（SHA-256 前缀 `67165848fe83`）；
  - `1.20.3` 客户端 JAR：`assets/minecraft/textures/entity/bat.png` 为 **32×32**，**349 B**（SHA-256 前缀 `e3281349dd9e`）；两代均无 `.mcmeta`。
- **迁移影响**：旧包为 `64×64` UV 坐标绘制的原版覆盖贴图在格式 20+ 客户端必然取样错位花屏，且各部位像素布局和新增 `feet` 属于美术重绘，无法通过确定性图像裁剪/重采样机械转换。

### 2.2 「渲染布局变化 ≠ 定义变更」：复选框（Checkbox）

- **源码证据**：`Checkbox.renderWidget` 由 `blitSprite(sprite, getX(), getY(), 20, this.height)` 改为 `blitSprite(sprite, getX(), getY(), 17, 17)`（`refer/diff/19-20.patch:297-302`），精灵常量名不变。
- **本地客户端 JAR 实证**：`1.20.2` 与 `1.20.3` 中全部 4 张复选框精灵（`checkbox.png` `268 B`、`checkbox_highlighted.png` `273 B`、`checkbox_selected.png` `289 B`、`checkbox_selected_highlighted.png` `285 B`）均保持 **20×20**、**SHA-256 逐字节一致**、均**无** `.mcmeta`。
- **判定**：资源包侧资产规范零变更；客户端在渲染阶段由 `blitSprite` 对相同 `20×20` 精灵做 `17×17` 拉伸缩放。`ClassicWidgetDetails` 在格式 16 生成的 `20×20` 精灵在格式 20+ 完全兼容，无需额外迁移。

### 2.3 纯增量与引擎内部改动（无需资源包迁移）

- **新特性新语言键（共 6 个，仅新增、无改名）**：
  - `JigsawBlockEditScreen`：新增 4 个键——`jigsaw_block.selection_priority`、`jigsaw_block.selection_priority.tooltip`、`jigsaw_block.placement_priority`、`jigsaw_block.placement_priority.tooltip`（已在 `1.20.3` `en_us.json` 核实存在、`1.20.2` 不存在）；
  - `TelemetryEventWidget` / `TelemetryInfoScreen`：新增 2 个键——`telemetry.event.optional.disabled`、`telemetry_info.opt_in.description`（已在 `1.20.3` `en_us.json` 核实存在、`1.20.2` 不存在）。
- **新方块渲染层**：`ItemBlockRenderTypes` 新增 **24** 个新铜系列方块的 `RenderType.cutout()` 登记——**8** 个 `COPPER_TRAPDOOR` 变体、**8** 个 `COPPER_DOOR` 变体与 **8** 个 `COPPER_GRATE` 变体（含各自氧化 4 阶 × 涂蜡/未涂蜡）。
- **纯引擎逻辑**：`TickRateManager` 客户端同步/门控、F3 硬编码状态文本（`(frozen)` / `(frozen - stepping)` / `(sprinting)`）与 TPS 动态刻度、`CrafterScreen` 快捷键交互、`DebugRenderer` 辅助方法、`ArrowLayer` 签名调整、`IntegratedServer.isPaused()`。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [bat-model-and-checkbox.md](bat-model-and-checkbox.md) | 蝙蝠模型/动画重构、新旧 `texOffs` 对照与 `bat.png` 资产验证；复选框 API / 绘制盒变更与 4 张精灵一致性核验 | `BatModel.java`、`BatAnimation.java`、`BatRenderer.java`、`PartNames.java`、`Checkbox.java`、`BackupConfirmScreen.java`、`WarningScreen.java` |
| [tick-rate-manager-and-engine.md](tick-rate-manager-and-engine.md) | `TickRateManager` 全链路门控与 partial tick 冻结、24 个铜方块 `cutout` 登记、拼图方块 4 个新键与遥测/合成台/调试杂项 | `Minecraft.java`、`Timer.java`、`ClientLevel.java`、`ClientPacketListener.java`、`GameRenderer.java`、`LevelRenderer.java`、`DebugScreenOverlay.java`、`TpsDebugChart.java`、`ItemBlockRenderTypes.java`、`JigsawBlockEditScreen.java`、`Telemetry*`、`CrafterScreen.java`、`DebugRenderer*`、`ArrowLayer.java`、`MinecartSoundInstance.java`、`IntegratedServer.java`、`ReportEnvironment.java` |

---

## 4. 迁移实现完整性对照与边界缺陷

| 差异项 | 23w42a (19) | 23w43a (20) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `19` | 节点 `20` | `PackFormatHistory.FORMATS` 收录 `19 20`，`ResourcePackUpgrader` 严格逐级进入 `IntermediatePackUpgrades` `case 20` | **已实现** |
| **蝙蝠贴图 UV 重排** | `entity/bat.png` 64×64 | `entity/bat.png` 32×32（全几何重排） | `IntermediatePackUpgrades.deleteBatTextures` 按原版精确路径（大小写折叠比对）删除 `assets/minecraft/textures/entity/bat.png`（及 `.mcmeta`，含孤儿 sidecar）并发迁移警告，自定义命名空间不动不警告，交原版兜底 | **完整（B 类已收敛）** |
| **复选框精灵渲染** | `20×20` 无 mcmeta | `17×17` 绘制；4 张 PNG 与元数据一致 | 不修改资源；格式 16 切出的 4 张 `20×20` 精灵继续可用 | **完整（零定义变更）** |
| **`/tick` 与渲染门控** | 无 | `TickRateManager` 全套 | 引擎内部逻辑，无资源包资产影响 | **无需迁移** |
| **铜系列 `cutout` 渲染层** | 无这 24 个新方块 | 8 活板门 + 8 门 + 8 格栅共 24 个 | 纯新增方块渲染层注册 | **无需迁移** |
| **拼图/遥测新语言键** | 不存在 | 4 个 `jigsaw_block.*` + 2 个 `telemetry*` | 纯新增键，遵循红线 12 不伪造，由原版语言文件兜底 | **完整（遵从红线 12）** |

### `IntermediatePackUpgrades.deleteBatTextures` 的 3 处历史边界缺陷（已全部收敛）

对照本仓库在 `9137069`（Format 14 `invite_icon.png`）与 `ee69617`（Classic B 类收敛）确立的规范复审，早期实现存在的以下未收敛点已在现行实现中修复：

1. **前缀未精确匹配且越界对自定义命名空间发警告（已修复）**：
   - 早期实现用 `relative.endsWith("textures/entity/bat.png")` 全命名空间扫描，既可能误匹配更深子目录，又会对自定义命名空间（`assets/custom_mod/textures/entity/bat.png`）触发与原版模型变更无关的“manual repaint required”警告。
   - 现行实现改为对完整路径 `assets/minecraft/textures/entity/bat.png`（含 `.mcmeta`）做大小写折叠后的精确比对：只认原版 minecraft 命名空间路径，不扫自定义命名空间、不误命中子目录；自定义贴图保留且不产生任何警告（`keepsCustomNamespaceBatTextureWithoutWarning`）。
2. **孤儿 `.mcmeta` 静默删除与路径大小写区分问题（已修复）**：
   - 早期实现仅 PNG 命中时发警告，孤儿 sidecar（PNG 已缺失的残留）会被静默删除。
   - 现行实现 PNG 或 sidecar 任一存在即发一条迁移警告（指向实际存在的主文件）后成对删除（`deletesOrphanBatSidecarWithWarning`）；大小写变体（如 `assets/minecraft/textures/entity/Bat.png`）经折叠比对按原版路径处理，不再落入“自定义保留”分支（`deletesCaseVariantVanillaBatPathAsVanilla`）。
3. **无条件清理假设的已知前提（策略边界，维持不变）**：
   - 凡声明格式 `from < 20` 且经由格式 20 的包，无论包内 `assets/minecraft/textures/entity/bat.png` 分辨率如何都会删除兜底；由于旧格式 `64×64`（1× 旧布局）与新格式 `64×64`（2× 新布局）同尺寸而无法从分辨率唯一区分，此保守前提在工程上是合理的。
