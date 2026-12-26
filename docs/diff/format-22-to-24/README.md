# Format 22 → 24 源码级变更分析（23w51b → 24w03a）

本文档基于反混淆源码补丁 [`refer/diff/22-24.patch`](../../../refer/diff/22-24.patch)（**73 个客户端类文件**：70 个修改文件 + 3 个新增文件，0 个删除文件，共 **2848 行** diff，全部位于 `net/minecraft/client/**`），结合本地 `1.20.3` / `1.20.5` / `26.1` 客户端 JAR 字节码与资产实证，系统梳理 Minecraft 资源包格式从 **Format 22**（`1.20.3-pre1` – `23w51b`）跃迁至 **Format 24**（`24w03a` – `24w04a`）的客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

补丁内 `ReportEnvironment.getClientVersion()` 的内嵌版本串由 `"23w51b"` 改为 `"24w03a"`（`refer/diff/22-24.patch:2046-2057`），确证本补丁精确覆盖 `22 → 24` 这一个快照跃迁边界（`23` 从未作为已发行客户端资源包格式出现；`23w51a` 中的 `27` 属于数据包格式）。

**补丁范围说明**：[`refer/diff/22-24.patch`](../../../refer/diff/22-24.patch) 仅导出 `net/minecraft/client/**` 目录的差异，因此两项跨包联动变更未直接落在补丁文本中，本文档已通过原版 JAR 字节码与 [truetype-font-boundary.md](../../research/truetype-font-boundary.md) 补齐交叉取证：
1. `com/mojang/blaze3d/font/TrueTypeGlyphProvider.java` 与 `SheetGlyphInfo.java`（与本补丁 `net/minecraft/client/gui/font/**` 成对迁移）；
2. `net/minecraft/world/item/Items.java`（`Items.SCUTE` → `Items.TURTLE_SCUTE`）及 `DataFixers`（`Rename scute item to turtle_scute`）。

**核心结论**：
1. **TrueType 字体渲染后端替换（`STB` → `FreeType`）**：`TrueTypeGlyphProviderDefinition` 与 `FreeTypeUtil` 将 TTF 加载从 `lwjgl-stb` 改为 `lwjgl-freetype`，消除双重 `shift`、改为名义 EM 缩放、基线固定为顶线下 7 像素并强化 `TrueType` 格式与 Unicode charmap 校验；同补丁的 `BitmapProvider` / `FontTexture` / `BakedGlyph` 将 `- 3.0F` 迁至 `SheetGlyphInfo.getTop()`（`7.0F - getBearingTop()`），经 `1.20.3`/`1.20.5` 字节码验证对 `BitmapProvider` 与 `UnihexProvider` 数学完全等价、无视觉改变。
2. **`minecraft:scute` → `minecraft:turtle_scute` 物品改名与语言键死键迁移**：资产路径 `textures/item/scute.png[.mcmeta]`、`models/item/scute.json` 改名为 `turtle_scute.*`，注册名变更使显示名读取键从 `item.minecraft.scute` 切为新增键 `item.minecraft.turtle_scute`（`1.20.5` 与 `26.1` 中 `en_us.json` 仍残留死键 `item.minecraft.scute`，`26.1` `deprecated.json` 已明确将其列入 `removed`）。
3. **客户端协议与渲染重构（无旧包定义变更）**：补丁绝大部分篇幅为 **服务器传输与 Cookie 协议**（`TransferState`、`ClientboundTransferPacket`、`keepResourcePacks` 跨服保留已下载资源包）、**界面焦点与 Tooltip 重构**（`Screen.setInitialFocus()`、`WidgetTooltipHolder`、`Gui.renderExperienceLevel` 分层、`ServerSelectionList` 去除冗余 `ICON_MISSING`）以及 **实体 `scale` 属性渲染支持**（`LivingEntityRenderer` 及 15 个实体渲染器传递 `scale`、`WolfArmorLayer`/`WolfCollarLayer` 改用无受击覆层绘制）。
4. **迁移实现对比**：
   - `PackFormatHistory`、`renameVanillaResource(workspace, 24, "scute", "turtle_scute", false)`（含双兼容包防冲突删旧保新）与 `inspectTrueTypeProviders`（全命名空间 TTF 诊断警告）**均已实现**；
   - **存在 1 处 C 类静默失效缺口**：[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L70-L74) 的 `case 24` **未迁移语言键 `item.minecraft.scute` → `item.minecraft.turtle_scute`**（与已补齐的 `case 22` `block.minecraft.grass → block.minecraft.short_grass` 完全同构）；
   - **存在 1 处测试覆盖空白**：[`IntermediateFormat24UpgradeTest`](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat24UpgradeTest.java) 仅覆盖了 `scute` 改名，尚无任何单元测试覆盖 `inspectTrueTypeProviders` 的 `case 24` TTF 诊断逻辑。

---

## 1. 版本与格式跃迁事实（73 个文件全览）

- **版本锚点**：`ReportEnvironment` `"23w51b"` → `"24w03a"`（`refer/diff/22-24.patch:2046-2057`）。
- **字体系统与 FreeType 接入**（6 文件：`5` 修改 + `1` 新增）：
  - 新增 `FreeTypeUtil.java`（管理 `FT_Init_FreeType` / `FT_Done_Library`、`26.6` 定点 `FT_Vector` 与错误描述）；`Minecraft.close()` 调用 `FreeTypeUtil.destroy()`；
  - `TrueTypeGlyphProviderDefinition.java` 从 `STBTTFontinfo`/`STBTruetype` 切换为 `FT_Face`/`FreeType`，增加 `FT_Get_Font_Format == "TrueType"` 与 `FT_Select_Charmap(FT_ENCODING_UNICODE)` 检查；
  - `FontTexture.java`、`BakedGlyph.java`、`BitmapProvider.java` 对齐 `SheetGlyphInfo` 新坐标系（`getBearingY/getUp/getDown` 与 `- 3.0F` → `getBearingTop/getTop/getBottom` 与 `7.0F - bearingTop`）。
- **服务器传输（Server Transfer）、Cookie 与网络协议栈**（14 文件，其中 `Minecraft.java` 亦涉及字体与杂项）：
  - 新增 `TransferState.java`（保存 `Map<ResourceLocation, byte[]> cookies`）；`CommonListenerCookie.java` 增持 `serverCookies`；
  - `ClientCommonPacketListenerImpl.java` 实现 `handleRequestCookie`、`handleStoreCookie` 与 `handleTransfer`（置 `keepResourcePacks = true`，断连后跳往目标服而不清理已下载服务器包）；`Minecraft.java` 重载 `disconnect(Screen, boolean)` 支持 `keepResourcePacks`；
  - `ConnectScreen.java`、`ClientHandshakePacketListenerImpl.java`、`ClientConfigurationPacketListenerImpl.java`、`JoinMultiplayerScreen.java`、`QuickPlay.java` 接入 `TransferState`、新协议绑定（`LoginProtocols` / `ConfigurationProtocols` / `GameProtocols`）及 `ClientboundHelloPacket.shouldAuthenticate()` 分支；
  - `ClientPacketListener.java`、`ServerData.java`、`PingDebugMonitor.java`、`ServerStatusPinger.java`、`DebugQueryHandler.java` 将 `enforcesSecureChat` 从 `ServerData` 移至登录包、迁移 `ping` 包路径与 `Optional<NumberFormat>`、`AbstractFurnaceBlockEntity.invalidateCache()` 及包名后缀规范化。
- **UI 初始焦点、Tooltip 延迟重构与 HUD/列表杂项**（30 文件，含跨分类共用的 `Minecraft.java`、`InventoryScreen.java` 与 `ReportEnvironment.java`）：
  - `Screen.java` 抽取 `setInitialFocus()`（在 `init(Minecraft, int, int)` 与 `rebuildWidgets()` 末自动调用，默认按键盘导航聚焦首组件），14 个子类覆写同步调整（`AccessibilityOnboardingScreen`、`ChatScreen`、`DirectJoinServerScreen`、`EditServerScreen`、`AbstractCommandBlockEditScreen`、`AnvilScreen`、`CraftingScreen`、`InventoryScreen`、`JigsawBlockEditScreen`、`StructureBlockEditScreen`、`TelemetryInfoScreen`、`CreateWorldScreen`、`EditWorldScreen`、`SelectWorldScreen`）；`TabButton.java` 改判 `isHoveredOrFocused()`；`CraftingScreen`/`InventoryScreen` 转发配方书 `keyPressed`/`charTyped`，`AbstractFurnaceScreen.keyPressed` 修正返回值 `false → true`；
  - 新增 `WidgetTooltipHolder.java`，从 `Tooltip.java` 剥离延迟与状态跟踪并改用 `Duration`；`AbstractWidget.java`、`PlayerEntry.java` 适配并将社交界面悬停延迟从误写的 `10ms` 修为 `Duration.ofMillis(500L)`；
  - `Gui.java` 将经验等级绘制拆入独立 `LayeredDraw` 层 `renderExperienceLevel` 并抽取 `isExperienceBarVisible()`；
  - `ServerSelectionList.java` 与 `WorldSelectionList.java` 删除未使用的 `ICON_MISSING`（`"textures/misc/unknown_server.png"` 仍由 `FaviconTexture` 使用）；`ServerSelectionList` 为 `INITIAL`/`PINGING` 显式赋 `PING_1_SPRITE` 并为 `statusIcon` 与 `statusIconTooltip` 补空指针保护；
  - `MenuScreens.java` 去除非空 `menuType` 的冗余空分支；`MouseHandler.java` 在鼠标位移为 `0` 时跳过 `mouseMoved`；`Realms32BitWarningStatus.java` 与 `QuickPlay.java` 调 `listRealms()`；`ClientLevel.java` 将 `xSpawn/ySpawn/zSpawn` 合为 `BlockPos spawnPos`；`Minecraft.java` 调整 F3 `" vsync "` 空格与 `StoringChunkProgressListener.createFromGameruleRadius`。
- **实体 `scale` 属性渲染与杂项实体层清理**（26 文件修改，含跨分类共用的 `InventoryScreen.java`）：
  - `LivingEntityRenderer.java`、`EntityRenderer.java`、`InventoryScreen.java`、`SmithingScreen.java`、`ScreenEffectRenderer.java` 及 15 个实体渲染器（`ArmorStandRenderer`、`CatRenderer`、`CodRenderer`、`DrownedRenderer`、`FoxRenderer`、`IronGolemRenderer`、`PandaRenderer`、`PhantomRenderer`、`PufferfishRenderer`、`SalmonRenderer`、`ShulkerRenderer`、`SquidRenderer`、`StriderRenderer`、`TropicalFishRenderer`、`PlayerRenderer`）：为 `setupRotations` 统一增加 `float scale` 参数，将实体缩放延后至睡姿偏移之后，并修正倒置实体、溺尸游泳枢轴、幼年炽足兽、物品栏实体预览与窒息眼位偏移，同步对转头偏航差值补 `Mth.wrapDegrees(k)`；
  - `WolfArmorLayer.java`、`WolfCollarLayer.java`、`ArmadilloModel.java`、`ArmadilloRenderer.java`：狼甲与狼项圈改用 `RenderType.entityCutoutNoCull` + `renderToBuffer(..., NO_OVERLAY, ...)`（去除受击红闪覆盖层），清理 `Armadillo*` 死常量与空覆写；
  - `GameRenderer.java` 重构 `pick()` 按 `blockInteractionRange()` 与 `entityInteractionRange()` 分别过滤；`CompassItemPropertyFunction.java` 增加 `tickRateManager().runsNormally()` 检查。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类（原版命名空间内容改名与语言键迁值）：`scute` → `turtle_scute`

- **资产路径与 JSON 引用**（跨包配对 `Items.SCUTE` → `Items.TURTLE_SCUTE`，本地 `1.20.3` vs `1.20.5` JAR 逐条目比对）：
  - `assets/minecraft/textures/item/scute.png`（及可选 `.mcmeta`）→ `assets/minecraft/textures/item/turtle_scute.png`
  - `assets/minecraft/models/item/scute.json` → `assets/minecraft/models/item/turtle_scute.json`（内部 `"layer0": "minecraft:item/scute"` → `"minecraft:item/turtle_scute"`）
  - 仅改旧海龟鳞甲，与 `23w51a` 起新增的 `armadillo_scute` 无关。
- **语言键实证**（`1.20.3` / `1.20.5` / `26.1` `en_us.json` 与 `26.1` `deprecated.json`）：
  - `1.20.3`：`item.minecraft.scute` = `"Scute"`；`item.minecraft.turtle_scute` 不存在；
  - `1.20.5` & `26.1`：`item.minecraft.turtle_scute` = `"Turtle Scute"`（`Items.TURTLE_SCUTE` 读取）；`item.minecraft.scute` 在 `en_us.json` 中仅作为历史残留保留，字节码全文检索确认 `1.20.5` 没有任何类读取 `item.minecraft.scute`（`DataFixers` 显式写明 `Rename scute item to turtle_scute`），且 `26.1` `deprecated.json` 的 `removed` 列表已将 `item.minecraft.scute` 与 `block.minecraft.grass` 并列标为废弃键；
  - 与格式 22 `block.minecraft.grass → block.minecraft.short_grass` 共用同一处理（共享 `IntermediatePackUpgrades.migrateVanillaDeadLanguageKey`）：原版命名空间（`assets/minecraft/lang/*.json`，大小写折叠比对前缀）按 **死键迁值删除**（新键已存在只删旧键）；自定义命名空间语言文件不属于本次原版改名的定义变更，**保留原样 + 含旧键时逐文件警告留痕**（其 `item.minecraft.scute` 覆写自 24 起失效，交作者取舍）。

### 2.2 A 类（不分命名空间的字体解析引擎变更，不改写不诊断）：`TTF` (`STB` → `FreeType`)

- **为什么不自动改写**：详见专项研究 [truetype-font-boundary.md](../../research/truetype-font-boundary.md)——字体资产与 JSON 跨包引用、`shift` 双倍与整数栅格取整、`EM` vs `hhea` 缩放、固定基线 `7` 以及无法用目标参数无损表示的字形反例决定不能靠静态公式自动改写 `ttf` provider；
- **为什么不诊断（告警）**：`ttf` provider 的定义字段（`file`/`size`/`oversample`/`shift`）在格式 24 仍合法解析，文件字节零变化——没有定义变更就没有告警对象，光栅化差异发生在引擎内部，静态侧无信息可补充；早期 `case 24` 曾对 `ttf` provider 逐文件告警，已裁决删除（`inspectTrueTypeProviders` 移除），`font/*.json` 原样保留；
- **为什么其他字体 Provider 无需迁移**：经 `1.20.3` / `1.20.5` 字节码核对，`BitmapProvider` 与 `UnihexProvider` 的纵向坐标在 `SheetGlyphInfo` + `BakedGlyph` 重构前后精确抵消（`10 - ascent - 3 == 7 - ascent`、`3 - 3 == 7 - 7 == 0`），无任何格式或显示变更。

### 2.3 A/C 类（纯新增协议 / 新键与内部代码重构，无需迁移）

- **服务器传输 / Cookie 新翻译键**：`1.20.5` 新增 `connect.transferring`、`connect.failed.transfer`、`disconnect.transfer`、`multiplayer.disconnect.transfers_disabled`、`commands.transfer.*` 等纯新增键，遵循红线 12 不补齐；`keepResourcePacks = true` 跨服保留已加载包与 [`DownloadedPackSourceMixin`](../../../adapters/shared/server/loadRequestedPacks/src/main/java/top/syshub/viarp/adapter/mixin/server/DownloadedPackSourceMixin.java) 拦截点兼容。
- **UI 焦点 / Tooltip / `Gui.renderExperienceLevel` / 实体 `scale` / `Wolf*Layer`**：纯客户端代码逻辑或无资源路径变更。`ServerSelectionList` / `WorldSelectionList` 删去的 `ICON_MISSING` 仍保留在 `FaviconTexture` 中，`textures/misc/unknown_server.png` 在 `1.20.5` 中依然有效。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 / 证据来源 |
| :--- | :--- | :--- |
| [font-freetype-and-scute.md](font-freetype-and-scute.md) | `STB → FreeType` 接入与 `SheetGlyphInfo` 坐标抵消字节码验证、`scute → turtle_scute` 资产及语言死键取证、`ViaResourcePack` `case 24` 现状剖析 | `FreeTypeUtil.java`、`TrueTypeGlyphProviderDefinition.java`、`BitmapProvider.java`、`FontTexture.java`、`BakedGlyph.java`、`Minecraft.java`；`1.20.3`/`1.20.5`/`26.1` JAR |
| [transfer-ui-and-entity-scaling.md](transfer-ui-and-entity-scaling.md) | 服务器传输与 Cookie 协议全链、跨服包保留对适配层影响、`Screen.setInitialFocus` / `WidgetTooltipHolder` / `Gui` / 列表死常量、实体 `scale` 渲染与狼甲层清理明细 | `TransferState.java`、`Client*PacketListenerImpl.java`、`ConnectScreen.java`、`Screen.java` 及 14 子类、`WidgetTooltipHolder.java`、`Tooltip.java`、`Gui.java`、`ServerSelectionList.java`、`LivingEntityRenderer.java` 及 15 渲染器、`Wolf*Layer.java`、`GameRenderer.java`、`ReportEnvironment.java` 等 |

---

## 4. 迁移实现对比与已发现缺口

| 差异项 | 格式 22 (`23w51b`) | 格式 24 (`24w03a`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `22` | 节点 `24`（跳过未发行 `23`） | [`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 已收录 `22 24` 并由 `PackFormatHistoryTest` 锁定跳过 `23` | **已覆盖** |
| **`scute` 资产路径与模型引用** | `textures/item/scute.png`、`models/item/scute.json` | `turtle_scute.png`、`turtle_scute.json` | `case 24` 调用 `renameVanillaResource(workspace, 24, "scute", "turtle_scute", false)` 完成改名、引用改写与双兼容包保新删旧 | **完整（已有 2 项单测）** |
| **`scute` 物品翻译键** | `item.minecraft.scute` | 死键残留 `item.minecraft.scute`，物品改读 `item.minecraft.turtle_scute` | `case 24` `migrateScuteLanguageKey24`：经共享 `migrateVanillaDeadLanguageKey` 在 `assets/minecraft/lang/*.json` 死键迁值删除（新键已存在只删旧键）；自定义命名空间语言文件保留原样并警告留痕 | **已补齐（与格式 22 对齐为原版命名空间死键迁值删除，新增 3 项单测）** |
| **TrueType 字体换后端 (`FreeType`)** | `STB`（双 `shift`、`hhea` 缩放、非统一基线） | `FreeType`（单 `shift`、EM 缩放、基线 `7`、严格 TTF/Unicode 校验） | 无迁移职责：定义字段在 24 仍合法解析，`font/*.json` 原样保留；引擎内部差异无法从定义逆推，不告警（早期 `inspectTrueTypeProviders` 诊断已裁决删除） | **完整（C 类静默保留）** |
| **Bitmap / Unihex 字体坐标重构** | `getBearingY` + `BakedGlyph` `-3.0F` | `getBearingTop` + `7.0F - bearingTop` | 字节码确认数学等价，不介入 | **完整（零定义变更）** |
| **服务器传输 / Cookie / `keepResourcePacks`** | 无跨服传输协议 | `TransferState` + 断连保留服务器包 | 无需内容迁移；`DownloadedPackSourceMixin` 保持兼容 | **完整（纯新增协议）** |
| **UI 焦点 / Tooltip / `Gui` / 实体 `scale` / `Wolf*Layer`** | 旧实现 | 代码侧交互与渲染重构 | 无资产格式或路径变化 | **完整（零定义变更）** |

### 待完善项清单（对比审出）

1. **缺口 ①（已补齐） — `item.minecraft.scute` → `item.minecraft.turtle_scute` 语言键迁移**：
   - 格式 24 起原版物品注册 ID 从 `minecraft:scute` 改为 `minecraft:turtle_scute`，`Items.TURTLE_SCUTE` 改读 `item.minecraft.turtle_scute`；而格式 `<= 22` 资源包自定义的 `item.minecraft.scute` 在 `24+` 不会再生效，会静默回退原版默认值；
   - 已实现 `migrateScuteLanguageKey24`，与格式 22 `migrateShortGrassLanguageKey22` 共用新的 `migrateVanillaDeadLanguageKey`：`assets/minecraft/lang/*.json`（大小写折叠比对前缀）按死键迁值删除，`item.minecraft.turtle_scute` 已存在则只删旧键；自定义命名空间语言文件保留原样，含旧键时逐文件警告留痕。
   - 单测覆盖：`migratesVanillaScuteLanguageKey`（迁值删除）/ `deletesVanillaOldKeyWhenModernKeyExists`（只删旧键）/ `retainsCustomNamespaceScuteKeyWithWarning`（保留 + 警告）。
2. **测试空白 ② — `inspectTrueTypeProviders` 单元测试（已随诊断删除而撤销）**：
   - 初版建议为字体诊断补齐单测；后经裁决 `font/*.json` 零字节变化、无定义变更即无告警对象，`inspectTrueTypeProviders` 已从 `case 24` 移除，该项不再适用。
