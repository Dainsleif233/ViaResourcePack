# Format 19 → 20：`TickRateManager`、渲染门控与其余客户端改动

本文档收录 [`refer/diff/19-20.patch`](../../../refer/diff/19-20.patch) 除蝙蝠与复选框之外的全部客户端类改动明细，并逐一核对是否涉及资源包资产读取或格式协议变化。

---

## 1. `TickRateManager` 与 `/tick` 命令客户端联动（纯引擎逻辑）

| 类与补丁行号 | 核心源码变化 | 资产影响 |
| :--- | :--- | :--- |
| `Timer.java` (`L78-105`) | 构造增加 `FloatUnaryOperator targetMsptProvider`；`advanceTime` 中 `tickDelta` 除以 `targetMsptProvider.apply(msPerTick)`，支持非 20 TPS 的插值基准 | 无 |
| `Minecraft.java` (`L1-77`) | `timer` 注入 `this::getTickTargetMillis`（`runsNormally()` 时取 `max(f, tickRateManager.millisecondsPerTick())`）；`tick()` 驱动 `level.tickRateManager().tick()`，并用 `runsNormally()` 门控 `textureManager.tick()`、`level.animateTick(...)` 与 `particleEngine.tick()` | 无（动态贴图随 `/tick freeze` 暂停属运行期游戏语义，不改资源格式） |
| `ClientLevel.java` (`L1089-1148`) | 持有并覆写返回 `TickRateManager`；`tick()` 用 `runsNormally()` 门控 `tickTime()`；实体遍历用 `!tickRateManager.isEntityFrozen(entity)` 门控 | 无 |
| `ClientPacketListener.java` (`L1149-1194`) | 新增 `handleTickingState`（处理 `ClientboundTickingStatePacket`，同步 tickRate 与 frozen）与 `handleTickingStep`（处理 `ClientboundTickingStepPacket`，设置 step 计数） | 无 |
| `GameRenderer.java` (`L1207-1324`) | `tick` 改名 `confusionAnimationTick`（无条件自增）；雨雪 tick、Boss 血条压暗、图腾激活计时移入 `runsNormally()` 分支；`render()` 计算 `g = runsNormally() ? f : 1.0F` 驱动 `postEffect`、眩晕叠加层、图腾动画及 GUI；`camera.setup()` 对被冻结相机实体传入 `1.0F` | 无 |
| `LevelRenderer.java` (`L1373-1648`) | 计算 `g = runsNormally() ? f : 1.0F`，统一用于 `setShaderGameTime`、雾色、天空/雾、方块实体、轮廓后处理、粒子、云、天气与透明通道；实体渲染对被冻结实体取 `k = isEntityFrozen(entity) ? g : f`；`tick()` 中仅 `runsNormally()` 时递增破坏进度计时器 `this.ticks` | 无 |
| `MinecartSoundInstance.java` (`L1752-1763`) | 仅在 `f >= 0.01F && minecart.level().tickRateManager().runsNormally()` 时提升音调/音量，冻结时进入衰减支路 | 无 |
| `IntegratedServer.java` (`L1764-1778`) | 新增 `@Override public boolean isPaused()` | 无 |

---

## 2. 调试图表与辅助渲染（纯引擎与硬编码调试文本）

- **`DebugScreenOverlay.java`**（`L370-478`）：
  - 构造 `TpsDebugChart` 时传入 `() -> minecraft.level.tickRateManager().millisecondsPerTick()`；
  - 读取 `TickRateManager` 与服务端 `ServerTickRateManager.isSprinting()`，在 F3 第二行服务端/客户端信息后追加硬编码状态标签 `" (frozen - stepping)"`、`" (frozen)"` 或 `" (sprinting)"`，并在集成端改为显示 `Integrated server @ %.1f/%s ms%s`（改调 `integratedServer.getCurrentSmoothedTickTime()`，sprint 时目标 MSPT 显示 `"-"`）；
- **`TpsDebugChart.java`**（`L479-528`）：
  - 移除静态常量 `CHART_TOP_VALUE = 50` 与固定 `"20 TPS"`，改为从 `msptSupplier` 动态计算 `%.1f TPS` 标签文本、柱高比例及绿/黄/红阈值（`0` / `f/2` / `f`）；
- **`DebugRenderer.java`、`RaidDebugRenderer.java`、`VillageSectionsDebugRenderer.java`**（`L1649-1697`）：
  - 提取 `DebugRenderer.renderFilledUnitCube(...)`，`renderFilledBox` 改用 `AABB.encapsulatingFullBlocks(blockPos, blockPos2)`；袭击与村庄调试渲染改用新助手；
- **`ArrowLayer.java`**（`L1732-1751`）：
  - 构造插在身上的箭实体的调用改为 `new Arrow(entity.level(), entity.getX(), entity.getY(), entity.getZ(), ItemStack.EMPTY)`；
- **`ReportEnvironment.java`**（`L1195-1206`）：
  - 内嵌版本字符串 `"23w42a"` → `"23w43a"`。

以上全部为硬编码调试文本或内部 API，不牵涉资源包任何资产或语言键。

---

## 3. 新方块渲染层、界面与语言键增量（红线 12 A 类纯增量）

1. **`ItemBlockRenderTypes.java`**（`L1325-1372`）：
   - 向 `RenderType.cutout()`（`renderType3`）映射表追加 **24 个**新铜系列方块注册项：
     - **8** 个铜活板门：`COPPER_TRAPDOOR`、`EXPOSED_COPPER_TRAPDOOR`、`WEATHERED_COPPER_TRAPDOOR`、`OXIDIZED_COPPER_TRAPDOOR` 及对应 `WAXED_*`；
     - **8** 个铜门：`COPPER_DOOR`、`EXPOSED_COPPER_DOOR`、`WEATHERED_COPPER_DOOR`、`OXIDIZED_COPPER_DOOR` 及对应 `WAXED_*`；
     - **8** 个铜格栅：`COPPER_GRATE`、`EXPOSED_COPPER_GRATE`、`WEATHERED_COPPER_GRATE`、`OXIDIZED_COPPER_GRATE` 及对应 `WAXED_*`。
   - **判定**：全部为新版实验性新增方块及其代码侧渲染层绑定，旧资源包不存在对应贴图，交由原版默认资源。

2. **`JigsawBlockEditScreen.java`**（`L614-768`）：
   - 新增两个 3 位整数输入框 `selectionPriorityEdit` 与 `placementPriorityEdit`，并在 `sendToServer`（`parseAsInt`）与 `resize` 中同步读写；
   - 新增 4 个翻译键常量（均在 `1.20.3` `en_us.json` 确认新增、`1.20.2` 不存在）：
     - `jigsaw_block.selection_priority`
     - `jigsaw_block.selection_priority.tooltip`
     - `jigsaw_block.placement_priority`
     - `jigsaw_block.placement_priority.tooltip`
   - 复用静态常量 `POOL_LABEL` / `NAME_LABEL` / `TARGET_LABEL` / `FINAL_STATE_LABEL` 替代内联 `Component.translatable`，将 `jointButton` 缩小为 `width/2 + 54, 160`（宽 `100`）以让位给优先级栏，底部按钮由 `y=180` 下移到 `y=185`；
   - **判定**：纯新增字段与新语言键，无旧键改名迁移职责。

3. **`TelemetryEventWidget.java` & `TelemetryInfoScreen.java`**（`L781-944`）：
   - `TelemetryEventWidget`：移除 `if (!bl) list.removeIf(TelemetryEventType::isOptIn)`，改为以 `ChatFormatting.GRAY` 置灰显示被禁用的可选遥测事件及其属性，并引入新键 `telemetry.event.optional.disabled`；
   - `TelemetryInfoScreen`：原 `createTelemetryButton`（`OptionInstance.createButton`）替换为复选框 `createTelemetryCheckbox`（使用新键 `telemetry_info.opt_in.description`），将“隐私声明 / 提供反馈”排在上栏，“开启可选遥测复选框 / 打开数据文件夹 / 完成”移至 `createLowerSection()`；
   - **判定**：纯新增两个翻译键，无旧键改名，原键 `telemetry.event.optional`、`telemetry.event.required` 等继续保留有效。

4. **`CrafterScreen.java`**（`L541-613`）：
   - `slotClicked` 改为按 `ClickType`（`PICKUP` / `SWAP`）分派：空禁用槽在快捷栏 `SWAP` 换入非空物品时也可切换启用；抽取 `enableSlot` / `disableSlot` / `updateSlotState` 并沿用既有的 `UI_BUTTON_CLICK` 音效与 `1.0F / 0.75F` 音高；精灵 `container/crafter/disabled_slot` 与相关资源路径零改动。
