# Format 22 → 24：服务器传输、界面焦点重构与实体缩放细节

本文档记录 [`refer/diff/22-24.patch`](../../../refer/diff/22-24.patch) 中除 5 个纯字体栈类外的全部客户端代码改动（共 68 个类文件，其中 `Minecraft.java` 同时涉及字体销毁、跨服断连与杂项，`InventoryScreen.java` 同时涉及配方书按键焦点与实体缩放预览），核对它们对旧资源包兼容及 `ViaResourcePack` 拦截适配层的影响。经逐文件审计，**这些改动全部属于纯新增网络协议或客户端内部逻辑/渲染数学重构，无旧资源包资产路径或 Schema 迁移职责**。

---

## 1. 服务器传输（Server Transfer）与 Cookie 协议（14 个文件）

`24w03a` 正式引入跨服传输与持久化 Cookie 机制（对应数据包格式 28 / 游戏机制新增）：

| 类与补丁位置 | 核心变化 | 对资源包与模组的影响 |
| :--- | :--- | :--- |
| [`TransferState.java`](../../../refer/diff/22-24.patch#L2034-L2045)（**新增**） | 新记录 `TransferState(Map<ResourceLocation, byte[]> cookies)` | 无 |
| [`CommonListenerCookie.java`](../../../refer/diff/22-24.patch#L1927-L1951) | 新增 `Map<ResourceLocation, byte[]> serverCookies` 字段 | 无 |
| [`ClientCommonPacketListenerImpl.java`](../../../refer/diff/22-24.patch#L1289-L1395) | 新增 `keepResourcePacks`、`serverCookies`；实现 `handleRequestCookie`、`handleStoreCookie` 与 `handleTransfer`（断连并提示 `"disconnect.transfer"` 后传入 `TransferState` 连向目标服） | 跨服传输时置 `keepResourcePacks = true`，保留已加载的服务器包；不会绕过 [`DownloadedPackSourceMixin`](../../../adapters/shared/server/loadRequestedPacks/src/main/java/top/syshub/viarp/adapter/mixin/server/DownloadedPackSourceMixin.java) |
| [`Minecraft.java`](../../../refer/diff/22-24.patch#L78-L98) | 新增 `disconnect(Screen, boolean keepResourcePacks)` 重载，仅当 `!bl` 时调用 `clearDownloadedResourcePacks()` | 已转换并加载的服务器包在跨服期间继续沿用，后续新推送/弹出包仍正常走 `loadRequestedPacks` |
| [`ConnectScreen.java`](../../../refer/diff/22-24.patch#L683-L776) | `startConnecting` 与 `connect` 增加 `@Nullable TransferState` 参数；传输时标题用 `CommonComponents.TRANSFER_CONNECT_FAILED` 并置状态 `"connect.transferring"`；传入 `LoginProtocols.SERVERBOUND/CLIENTBOUND` 与 `transferState != null` 标志 | `"connect.transferring"`、`"connect.failed.transfer"`、`"disconnect.transfer"` 均属新增翻译键（红线 12 不补齐）；`configureForServerControl` 对话框/授权策略调用不变 |
| [`ClientHandshakePacketListenerImpl.java`](../../../refer/diff/22-24.patch#L1454-L1602) | 接收 `TransferState` 初始化 `cookies` 与 `wasTransferredTo`；实现 `handleRequestCookie`；`handleHello` 按 `shouldAuthenticate()` 判断是否联网验证；切换 `ConfigurationProtocols` | 无 |
| [`ClientConfigurationPacketListenerImpl.java`](../../../refer/diff/22-24.patch#L1396-L1453) | `handleConfigurationFinished` 改用 `setupInboundProtocol(GameProtocols.CLIENTBOUND.bind(...))` 与 `setupOutboundProtocol(GameProtocols.SERVERBOUND.bind(...))`；日志读 `customPacketPayload.type().id()` | 无 |
| [`ClientPacketListener.java`](../../../refer/diff/22-24.patch#L1676-L1926) | `handleConfigurationStart` 切用 `ConfigurationProtocols`；`enforcesSecureChat` 改由 `ClientboundLoginPacket` 下发；`refreshTagDependentData()` 增加 `AbstractFurnaceBlockEntity.invalidateCache()`；`ClientboundAwardStatsPacket` / `CooldownPacket` / `NumberFormat` / `ClientboundPongResponsePacket`（移入 `network.protocol.ping`）适配 | 无 |
| [`ServerData.java`](../../../refer/diff/22-24.patch#L1974-L2007)、[`PingDebugMonitor.java`](../../../refer/diff/22-24.patch#L1952-L1973)、[`ServerStatusPinger.java`](../../../refer/diff/22-24.patch#L2008-L2033)、[`JoinMultiplayerScreen.java`](../../../refer/diff/22-24.patch#L1060-L1071)、[`QuickPlay.java`](../../../refer/diff/22-24.patch#L2058-L2078)、[`DebugQueryHandler.java`](../../../refer/diff/22-24.patch#L1-L28) | 移除 `ServerData.enforcesSecureChat`；适配 `ping` 包名与 record 访问器、`ServerboundStatusRequestPacket.INSTANCE`、`ConnectScreen.startConnecting` 新参数、`RealmsClient.listRealms()` 及 Query 包类名后缀 | 无 |

---

## 2. UI 初始焦点、Tooltip 延迟、HUD 分层与列表死常量（30 个文件，含 `Minecraft.java` / `InventoryScreen.java` / `ReportEnvironment.java`）

### 2.1 `Screen.setInitialFocus()` 统一重构（17 个文件）

- [`Screen.java`](../../../refer/diff/22-24.patch#L842-L877)：新增 `protected void setInitialFocus()`（仅在 `minecraft.getLastInputType().isKeyboard()` 时通过 `TabNavigation(true)` 自动聚焦），在 `init(Minecraft, int, int)` 与 `rebuildWidgets()` 末统一调用。
- 14 个屏幕子类把原本在 `init()` 中手写的 `this.setInitialFocus(...)` 迁入覆写的 `setInitialFocus()`（或留空），`TabButton` 同步改判 `isHoveredOrFocused()`：
  - `AccessibilityOnboardingScreen`（`L624-668`）、`ChatScreen`（`L669-682`）、`DirectJoinServerScreen`（`L777-796`）、`EditServerScreen`（`L797-816`）、`AbstractCommandBlockEditScreen`（`L878-900`）、`AnvilScreen`（`L913-930`）、`CraftingScreen`（`L931-957`）、`InventoryScreen`（`L958-1014`）、`JigsawBlockEditScreen`（`L1015-1033`）、`StructureBlockEditScreen`（`L1046-1059`）、`TelemetryInfoScreen`（`L1169-1191`）、`CreateWorldScreen`（`L1192-1205`，空实现跳过默认聚焦）、`EditWorldScreen`（`L1206-1252`）、`SelectWorldScreen`（`L1253-1266`）、`TabButton`（`L243-254`）。
- 按键分发修正：`CraftingScreen` 与 `InventoryScreen` 补上 `keyPressed` / `charTyped` 优先转发给 `recipeBookComponent`；[`AbstractFurnaceScreen.java`](../../../refer/diff/22-24.patch#L901-L912) 将 `recipeBookComponent.keyPressed` 命中时的返回值从 `false` 改为 `true`。

### 2.2 Tooltip 持有器与延迟改用 `Duration`（4 个文件）

- [`WidgetTooltipHolder.java`](../../../refer/diff/22-24.patch#L324-L395)（**新增**）与 [`Tooltip.java`](../../../refer/diff/22-24.patch#L255-L323)：将计时状态（`displayStartTime` / `wasDisplayed` / `Duration delay`）与定位逻辑 `refreshTooltipForNextRenderPass` 从 `Tooltip` 抽离到 `WidgetTooltipHolder`，使 `Tooltip` 只承载消息与旁白文本。
- [`AbstractWidget.java`](../../../refer/diff/22-24.patch#L181-L242)：字段改持 `final WidgetTooltipHolder tooltip`，`setTooltipDelay` 参数由 `int` 改为 `Duration`。
- [`PlayerEntry.java`](../../../refer/diff/22-24.patch#L1122-L1168)：`TOOLTIP_DELAY` 由 `10`（误当 tick 的 10 毫秒）修正为 `Duration.ofMillis(500L)`。

### 2.3 HUD 分层、列表死常量与杂项（9 个文件）

- [`Gui.java`](../../../refer/diff/22-24.patch#L123-L180)：`renderExperienceLevel(GuiGraphics, float)` 从 `renderHotbarAndDecorations` 抽成独立 `LayeredDraw` 渲染层并提取 `isExperienceBarVisible()`；字体颜色 `8453920`、描边位置 `(guiHeight - 35)` 与纹理读取均未改变。
- [`ServerSelectionList.java`](../../../refer/diff/22-24.patch#L1072-L1121) 与 [`WorldSelectionList.java`](../../../refer/diff/22-24.patch#L1267-L1277)：删去未使用的 `ICON_MISSING = new ResourceLocation("textures/misc/unknown_server.png")`。经 `1.20.5` `FaviconTexture`（`fmi`）字节码核实，`textures/misc/unknown_server.png` 仍由 `FaviconTexture` 在缺失服务器图标时读取并存在于 `1.20.5` JAR 中，**未废弃**；同时 `ServerSelectionList` 在 `INITIAL`/`PINGING` 状态赋 `PING_1_SPRITE` 并为 `statusIcon` 与 `statusIconTooltip` 补空检查。
- [`MenuScreens.java`](../../../refer/diff/22-24.patch#L817-L841)：`create` 移除 `@Nullable MenuType` 空检查。
- [`MouseHandler.java`](../../../refer/diff/22-24.patch#L99-L110)：仅当 `accumulatedDX != 0.0 || accumulatedDY != 0.0` 时触发 `screen.mouseMoved`。
- [`Realms32BitWarningStatus.java`](../../../refer/diff/22-24.patch#L111-L122)：`listWorlds()` → `listRealms()`。
- [`ClientLevel.java`](../../../refer/diff/22-24.patch#L1603-L1675)：`ClientLevelData` 用 `BlockPos spawnPos` 替代分散的 `xSpawn/ySpawn/zSpawn`。
- [`Minecraft.java`](../../../refer/diff/22-24.patch#L48-L65)：F3 性能行 `" vsync"` 尾随补空格 `" vsync "`；单人进服改用 `StoringChunkProgressListener.createFromGameruleRadius`。
- [`ReportEnvironment.java`](../../../refer/diff/22-24.patch#L2046-L2057)：`getClientVersion()` 内嵌版本串由 `"23w51b"` 改为 `"24w03a"`。

---

## 3. 实体 `scale` 属性渲染适配与狼甲/犰狳清理（26 个文件）

### 3.1 `LivingEntityRenderer.setupRotations` 新增 `scale` 与视角修正（20 个文件）

| 类与补丁位置 | 核心变化 |
| :--- | :--- |
| [`LivingEntityRenderer.java`](../../../refer/diff/22-24.patch#L2344-L2481) | 将 `poseStack.scale(scale, scale, scale)` 从 `render()` 开头移至睡姿 `Pose.SLEEPING` 偏移之后；`setupRotations(..., float scale)` 增加第 6 参数；倒置实体翻转平移改为 `(bbHeight + 0.1F) / scale`；新增 `k = Mth.wrapDegrees(k)` 规范头身偏航差值 |
| 13 个子类同步覆写签名（加 `float i`）：<br>`ArmorStandRenderer`（`L2192-2210`）、`CatRenderer`（`L2211-2238`）、`CodRenderer`（`L2239-2256`）、`FoxRenderer`（`L2302-2320`）、`IronGolemRenderer`（`L2321-2343`）、`PandaRenderer`（`L2482-2591`）、`PhantomRenderer`（`L2592-2605`）、`PufferfishRenderer`（`L2606-2619`）、`SalmonRenderer`（`L2620-2647`）、`ShulkerRenderer`（`L2648-2664`，顺手合并 `rotateAround`）、`SquidRenderer`（`L2665-2686`）、`TropicalFishRenderer`（`L2709-2726`）、`PlayerRenderer`（`L2781-2836`） | 同步 `setupRotations(..., float i)` 方法描述符与 `super.setupRotations(..., i)` 调用，未改贴图或模型 UV |
| [`DrownedRenderer.java`](../../../refer/diff/22-24.patch#L2257-L2280) | 除新签名外，水中仰泳枢轴从 `drowned.getBbHeight() / 2.0F` 除回实体缩放 `i` |
| [`StriderRenderer.java`](../../../refer/diff/22-24.patch#L2687-L2708) | 新增 `scale(Strider, PoseStack, float)` 改调 `strider.getAgeScale()` |
| [`EntityRenderer.java`](../../../refer/diff/22-24.patch#L2281-L2301) | `renderNameTag` 改调 `entity.getAttachments().getNullable(EntityAttachment.NAME_TAG, ...)` |
| [`InventoryScreen.java`](../../../refer/diff/22-24.patch#L958-L1014) & [`SmithingScreen.java`](../../../refer/diff/22-24.patch#L1034-L1045) | 界面预览实体按 `livingEntity.getScale()` 缩放平移与基准大小（`int i` → `float h`） |
| [`ScreenEffectRenderer.java`](../../../refer/diff/22-24.patch#L2161-L2172) | 方块内窒息视线偏移乘 `player.getScale()` |

### 3.2 狼甲 / 项圈渲染层、犰狳死代码与射线/指南针逻辑（6 个文件）

- [`WolfArmorLayer.java`](../../../refer/diff/22-24.patch#L2727-L2754) & [`WolfCollarLayer.java`](../../../refer/diff/22-24.patch#L2755-L2780)：由 `renderColoredCutoutModel(...)` 改为 `RenderType.entityCutoutNoCull(...)` + `renderToBuffer(..., OverlayTexture.NO_OVERLAY, ...)`（去除受击红闪覆盖）。两者读图路径（`((AnimalArmorItem)Items.WOLF_ARMOR).getTexture()` 与 `WOLF_COLLAR_LOCATION`）在 `24w03a` 均未变化（可染色狼甲与破损裂纹纹理改于后续 `24w09a` 即 Format 28 引入）。
- [`ArmadilloModel.java`](../../../refer/diff/22-24.patch#L1278-L1288) & [`ArmadilloRenderer.java`](../../../refer/diff/22-24.patch#L2173-L2191)：移除未使用的 `MAX_HEAD_ROTATION_EXTENT` 常量与空的 `setupRotations` 覆写。
- [`GameRenderer.java`](../../../refer/diff/22-24.patch#L2079-L2160)：抽取 `pick(Entity, double, double, float)` 与 `filterHitResult(...)`，分别按 `player.blockInteractionRange()` 和 `player.entityInteractionRange()` 过滤交互目标。
- [`CompassItemPropertyFunction.java`](../../../refer/diff/22-24.patch#L2837-L2848)：仅当 `player.level().tickRateManager().runsNormally()` 时推进指针摆动模拟。
