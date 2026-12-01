# Format 19 → 20：TickRateManager 与引擎内部重构（红线 12 C 类）

本卷补丁 `refer/diff/19-20.patch` 的主线新特性 `/tick` 命令（`TickRateManager`）客户端实现
与其他引擎内部改动的取证明细。全部不读取、不解析、不重组任何资源包资产。

## 1. `TickRateManager` 与 `/tick` 命令（23w43a 新特性）

- `TickRateManager`（世界侧类，不在本客户端补丁内）承载 `millisecondsPerTick()` /
  `runsNormally()` / `isEntityFrozen(entity)` / `setTickRate` / `setFrozen` /
  `setFrozenTicksToRun`；
- `Timer`：构造增加 `FloatUnaryOperator targetMsptProvider`；`tickDelta` 计算改为
  除以 `targetMsptProvider.apply(msPerTick)`——游戏内插值跟随动态 tick 率；
- `Minecraft`：`timer` 改 `new Timer(20.0F, 0L, this::getTickTargetMillis)`
  （`runsNormally` 时取 `max(f, tickRateManager.millisecondsPerTick())`）；
  `tick()` 中先 `level.tickRateManager().tick()`，`textureManager.tick()` /
  `animateTick` / `particleEngine.tick()` 由 `runsNormally()` 门控；
- `ClientLevel`：override `tickRateManager()`；实体 tick 循环以
  `!this.tickRateManager.isEntityFrozen(entity)` 门控；
- `ClientPacketListener`：新增 `handleTickingState` / `handleTickingStep`，处理
  `ClientboundTickingStatePacket`（`setTickRate` / `setFrozen`）与
  `ClientboundTickingStepPacket`（`setFrozenTicksToRun`）——服务端 `/tick` 状态同步。

### 渲染侧冻结语义

- `GameRenderer`：字段 `tick` 改名 `confusionAnimationTick`；雨雪 tick、Boss 血条压暗、
  物品拾取动画由 `runsNormally()` 门控；全链 partial tick 计算出
  `g = runsNormally() ? f : 1.0F`，`postEffect.process(g)`、混淆overlay、HUD 渲染、
  相机 `camera.setup(..., isEntityFrozen(entity) ? 1.0F : f)` 均用之；
- `LevelRenderer`：`RenderSystem.setShaderGameTime(level.getGameTime(), g)`；
  雾/天空/云/天气/粒子/`entityEffect`/`transparencyChain` 全部以 `g` 驱动；
  被冻结实体 `renderEntity` 的 partial tick 用 `g`；方块实体渲染统一 `g`；
  `tick()` 仅 `runsNormally()` 时递增（方块破坏进度冻结）。

**无资产影响**：全部为客户端内插值与门控逻辑。

## 2. 调试与杂项

- `TpsDebugChart`：注入 `msptSupplier`，按动态 tick 率显示 `.1f TPS`
  （颜色阈值 `f/2` 与 `f`）；`DebugScreenOverlay` 集成服务端
  `getCurrentSmoothedTickTime`；
- `ItemBlockRenderTypes`：`COPPER_GRATE` 及氧化/涂蜡 9 个变体登记 cutout 渲染层
  （新方块，注册表/数据包范畴）；
- `DebugRenderer`：新增 `renderFilledUnitCube` 助手，
  `renderFilledBox` 改用 `AABB.encapsulatingFullBlocks`；
  `RaidDebugRenderer` / `VillageSectionsDebugRenderer` 改用新助手；
- `ArrowLayer.renderStuckItem`：构造插桩箭改 `new Arrow(level, x, y, z, ItemStack.EMPTY)`；
- `MinecartSoundInstance`：矿车音效音调/音量更新由 `runsNormally()` 门控（冻结时衰减）；
- `IntegratedServer`：新增 `isPaused()` override。

## 3. 界面与遥测增量（A 类新键）

- `JigsawBlockEditScreen`：新增 `placement_priority` 编辑框与提示
  （新语言键 `jigsaw_block.placement_priority` / `jigsaw_block.placement_priority_tooltip`；
  数据包 jigsaw 结构特性，资源包侧仅语言键）；
- `TelemetryEventWidget`：新键 `telemetry.event.optional.disabled`，
  禁用条目置灰；`TelemetryInfoScreen`：`options.telemetryOptInExtra()` 循环按钮改
  复选框（`telemetry_info.opt_in.description` 新键）+ 布局重构；
- `CrafterScreen`：`slotClicked` 重构（SWAP 支持空槽启用切换）、`updateSlotState` 抽取、
  槽位切换音效 pitch 1.0 / 0.75（上一卷 Crafter 功能的界面打磨）。

**判定**：语言键均为新增（非改名），旧包不可能持有；其余为引擎内部演进。按红线 12
无需迁移，`IntermediatePackUpgrades` 对 `case 20` 仅保留蝙蝠贴图警告。