# Format 26 → 28 子文档：GUI 背景系统、模糊后处理与布局重构（24w09a）

本边界在资源包资产层唯一涉及路径/消费变化的部分集中在菜单与列表背景渲染：**旧版 `Screen.renderDirtBackground` 不透明泥土背景体系退役**，替换为「全景图 + 独立 `blur.json` 后处理模糊 + 半透明平铺叠层」三层结构；同时 `HeaderAndFooterLayout` 推向各设置/选择屏。本文档汇总 `21 + 55 = 76` 个 GUI 相关类文件的源码改动，并附 `1.20.3` 与 `1.20.5` JAR 实测资产对比作为判定依据。

---

## 1. 背景渲染链重构（21 个核心类）

### 1.1 `Screen`：背景渲染链与基类常量迁移

- [`Screen.java`](../../../refer/diff/26-28.patch#L2262-L2266)：删除 `BACKGROUND_LOCATION = textures/gui/options_background.png`；原 `TitleScreen` 中的 `CUBE_MAP`（`textures/gui/title/background/panorama`）、`PANORAMA` 与 `PANORAMA_OVERLAY`（`textures/gui/title/background/panorama_overlay.png`）上移至 `Screen` 基类，并新增 `MENU_BACKGROUND = textures/gui/menu_background.png`。
- [`renderBackground`](../../../refer/diff/26-28.patch#L2285-L2296)：不再区分世界内外使用 `renderTransparentBackground` vs `renderDirtBackground`，改为 `level == null` 时先 [`renderPanorama`](../../../refer/diff/26-28.patch#L2310-L2312)，再统一执行 [`renderBlurredBackground`](../../../refer/diff/26-28.patch#L2300-L2303)（调用 `gameRenderer.processBlurEffect(f)` 并重绑 `mainRenderTarget`）与 [`renderMenuBackground`](../../../refer/diff/26-28.patch#L2314-L2327)（开启 `RenderSystem.enableBlend()`，按 `32×32` 尺寸平铺 `MENU_BACKGROUND`）。
- [`renderDirtBackground` 整方法删除](../../../refer/diff/26-28.patch#L2305-L2309)；保留 `renderTransparentBackground` 给物品栏容器（`AbstractContainerScreen` / `BookViewScreen` / `BookEditScreen` / `LecternScreen`）继续使用半透明黑灰渐变。

### 1.2 列表与控件：`AbstractSelectionList` / `AbstractWidget` / 标签栏

- [`AbstractSelectionList.java`](../../../refer/diff/26-28.patch#L402-L403)：新增 `SCROLLER_BACKGROUND_SPRITE = widget/scroller_background` 与 `MENU_LIST_BACKGROUND = textures/gui/menu_list_background.png`。
- [`renderWidget`](../../../refer/diff/26-28.patch#L448-L512)：
  - 删去旧的 `setColor(0.125F, 0.125F, 0.125F, 1.0F)` + `Screen.BACKGROUND_LOCATION` 平铺及 `renderBackground` 开关（[`setRenderBackground` 移除](../../../refer/diff/26-28.patch#L419-L421)），改为调用 [`renderListBackground`](../../../refer/diff/26-28.patch#L525-L539)（开启 `enableBlend` 并随滚动偏移 `getBottom() + (int)getScrollAmount()` 平铺 `MENU_LIST_BACKGROUND`）；
  - 顶部/底部渐变遮罩改为 [`renderListSeparators`](../../../refer/diff/26-28.patch#L518-L523)（开启 `enableBlend` 后按 `32×2` 绘制 `CreateWorldScreen.HEADER_SEPARATOR` 与 `FOOTER_SEPARATOR`）；
  - 滚动条删除黑色 `fill` 底条，先绘制 [`SCROLLER_BACKGROUND_SPRITE` 再绘制 `SCROLLER_SPRITE`](../../../refer/diff/26-28.patch#L493-L508)。
- [`AbstractWidget.java`](../../../refer/diff/26-28.patch#L606-L608)：新增受保护实例方法 `renderMenuBackground(GuiGraphics, i, j, k, l)` 转发至 `Screen.renderMenuBackgroundTexture`。
- [`TabButton.java`](../../../refer/diff/26-28.patch#L1042-L1054)：绘制标签精灵图时开启 `RenderSystem.enableBlend()`；选中态补充调用 `this.renderMenuBackground(guiGraphics, x + 2, y + 2, right - 2, bottom)` 衔接下方菜单背景。
- [`TabNavigationBar.java`](../../../refer/diff/26-28.patch#L1101-L1129)：移除顶部 24px 纯黑 `fill` 背景，仅在标签按钮左右两侧开启 `enableBlend` 绘制 `CreateWorldScreen.HEADER_SEPARATOR`。

### 1.3 其余背景消费点改写（逐类定位）

| 类与补丁位置 | 变化明细 |
| :--- | :--- |
| [`CreateWorldScreen`](../../../refer/diff/26-28.patch#L5446-L5521) | 删除 `LIGHT_DIRT_BACKGROUND`（`light_dirt_background.png`）；将 `HEADER_SEPERATOR` / `FOOTER_SEPERATOR` 更正为 `HEADER_SEPARATOR` / `FOOTER_SEPARATOR`；用 `renderMenuBackground(guiGraphics, 0, this.layout.getHeaderHeight(), this.width, this.height)` 取代 `renderDirtBackground`；页脚分割线绘图开启 `enableBlend` |
| [`GenericDirtMessageScreen`](../../../refer/diff/26-28.patch#L1597-L1632) → [`GenericMessageScreen`](../../../refer/diff/26-28.patch#L1633-L1683) | 旧 `GenericDirtMessageScreen` 删除；新 `GenericMessageScreen` 采用 `FocusableTextWidget`（不透明黑底框 `0xFF000000`），并显式调用 `renderPanorama + renderBlurredBackground + renderMenuBackground`；同步更新 [`Minecraft`](../../../refer/diff/26-28.patch#L47-L57)、[`DeathScreen`](../../../refer/diff/26-28.patch#L1592-L1593)、[`PauseScreen`](../../../refer/diff/26-28.patch#L2169-L2170)、[`RecoverWorldDataScreen`](../../../refer/diff/26-28.patch#L2217-L2218)、[`CreateWorldScreen`](../../../refer/diff/26-28.patch#L5500-L5529)、[`WorldOpenFlows`](../../../refer/diff/26-28.patch#L5768-L5844)、[`WorldSelectionList`](../../../refer/diff/26-28.patch#L6027-L6028) 调用 |
| 删除 `renderDirtBackground` / `BACKGROUND_LOCATION` 覆写的 15 处屏面 | `CreateBuffetWorldScreen`（[:1517](../../../refer/diff/26-28.patch#L1517)）、`LanguageSelectScreen`（[:1765](../../../refer/diff/26-28.patch#L1765)）、`MouseSettingsScreen`（[:1874](../../../refer/diff/26-28.patch#L1874)）、`ReceivingLevelScreen`（[:2194](../../../refer/diff/26-28.patch#L2194)）、`SimpleOptionsSubScreen`（[:2408](../../../refer/diff/26-28.patch#L2408)）、`SoundOptionsScreen`（[:2546](../../../refer/diff/26-28.patch#L2546)）、`UnsupportedGraphicsWarningScreen`（[:2657](../../../refer/diff/26-28.patch#L2657)）、`VideoSettingsScreen`（[:2774](../../../refer/diff/26-28.patch#L2774)）、`StatsScreen`（[:3002](../../../refer/diff/26-28.patch#L3002)）、`KeyBindsScreen`（[:3642](../../../refer/diff/26-28.patch#L3642)）、`PackSelectionScreen`（[:4572](../../../refer/diff/26-28.patch#L4572)）、`ChatSelectionScreen`（[:4736](../../../refer/diff/26-28.patch#L4736)）、`ReportReasonSelectionScreen`（[:4881](../../../refer/diff/26-28.patch#L4881)）、`TelemetryInfoScreen`（[:5309](../../../refer/diff/26-28.patch#L5309)）、`ExperimentsScreen`（[:5731](../../../refer/diff/26-28.patch#L5731)）均回退基类 `renderBackground` |
| [`TitleScreen`](../../../refer/diff/26-28.patch#L2571-L2644) / [`AccessibilityOnboardingScreen`](../../../refer/diff/26-28.patch#L1361-L1366) / [`PanoramaRenderer`](../../../refer/diff/26-28.patch#L6971-L6984) | 共享基类 `PANORAMA` 与 `PanoramaRenderer.render(float)` 重载；`TitleScreen` 覆写 `renderBackground` 为仅调用 `renderPanorama`（保持标题页原有清晰全景与 Logo 淡入顺序） |
| [`WinScreen`](../../../refer/diff/26-28.patch#L2777-L2855) | 删去 `BACKGROUND_LOCATION` 按 `64×64` 平铺和基于滚动进度的灰度调色；`this.poem` 为真时通过 [`GuiGraphics.fillRenderType`](../../../refer/diff/26-28.patch#L357-L365) 绘制 `RenderType.endPortal()`，调整 `renderVignette` 时序，且 `isPauseScreen()` 改为 `false` |

---

## 2. 模糊选项与后处理管线接口

- [`Options`](../../../refer/diff/26-28.patch#L117-L149) / [`OptionInstance`](../../../refer/diff/26-28.patch#L88-L101) / [`AccessibilityOptionsScreen`](../../../refer/diff/26-28.patch#L1384-L1393)：新增 `menuBackgroundBlurriness`（`options.txt` 键名同名，默认值 `0.5`，无参 `OptionInstance.createButton(Options)` 重载宽度 `150`），写入辅助功能设置屏。
- [`GameRenderer`](../../../refer/diff/26-28.patch#L6868-L6949)：新增 `BLUR_LOCATION = shaders/post/blur.json` 与独立 `blurEffect` `PostChain`（在 `reloadShaders` 尾部调用 `loadBlurEffect()` 加载并在 `resize` 同步缩放；加载异常仅 `LOGGER.warn`，不抛出崩溃）。`processBlurEffect(float)` 调 `blurEffect.setUniform("Alpha", (float) menuBackgroundBlurriness)` 后于 `enableBlend` 下执行。
- [`EffectInstance`](../../../refer/diff/26-28.patch#L6796-L6849) / [`PostChain`](../../../refer/diff/26-28.patch#L6985-L7055) / [`PostPass`](../../../refer/diff/26-28.patch#L7056-L7078)：构造函数与 `getOrCreate` 参数类型从 `ResourceManager` 放宽为 `ResourceProvider`，`PostChain` 新增 `setUniform(String, float)` 遍历各 Pass 的 `safeGetUniform`（目标 uniform 不存在时回退 `DUMMY_UNIFORM`）。后处理 JSON 解析格式与加载路径不变；`blur` → `box_blur` 与 `use_linear_filter` 的结构变更发生于后续格式 `29`（`24w11a`）。

---

## 3. `1.20.3` vs `1.20.5` JAR 纹理实测对比

以下参数直接提取自本地 Gradle Loom 缓存 `1.20.3`（格式 `22`，与格式 `26` 同属旧背景架构）与 `1.20.5`（格式 `32`，含本边界全部背景纹理变化）`minecraft-client.jar`：

| 资产路径（`assets/minecraft/`） | `1.20.3` 实测 | `1.20.5` 实测 | 兼容性结论 |
| :--- | :--- | :--- | :--- |
| `textures/gui/options_background.png` | `16×16`，`alpha=[255..255]`，`px0=(185,133,92,255)` | 已移除 | 无原版消费者，留存不报错；不透明泥土不能直拷为半透明叠加层 |
| `textures/gui/light_dirt_background.png` | `16×16`，`alpha=[255..255]`，`px0=(55,40,27,255)` | 已移除 | 同上 |
| `textures/gui/menu_background.png` | 不存在 | `16×16`，`alpha=[64..64]`，`px0=(0,0,0,64)` | 纯新增半透明压暗叠加层（红线 12 不补齐） |
| `textures/gui/menu_list_background.png` | 不存在 | `16×16`，`alpha=[112..112]`，`px0=(0,0,0,112)` | 纯新增列表半透明叠加层（红线 12 不补齐） |
| `textures/gui/header_separator.png` / `footer_separator.png` | `32×2`，`alpha=[255..255]` | `32×2`，`alpha=[51..191]` | 路径与尺寸相同，源码配合开启 blend，旧包覆写继续生效 |
| `textures/gui/sprites/widget/scroller_background.png`（含 `.mcmeta`） | 不存在 | `6×32`，`alpha=[255..255]`，`nine_slice` `border=1` | 纯新增精灵图（红线 12 不补齐） |
| `textures/gui/sprites/widget/tab*.png`（4 枚） | `130×24`，`tab_selected` 实心背景 `alpha=255` | `130×24`，`tab` maxA=`219`、`tab_selected` maxA=`191` | 路径相同且 `TabButton` 开启 blend，旧包覆写继续生效 |

*注：[`docs/research/resource-pack-versions/02.md`](../../research/resource-pack-versions/02.md)「28 · 24w09a」同时记录移除了 7 枚 Realms 纹理（`changes` / `restore` 等）；客户端反混淆补丁不含 `com.mojang.realmsclient` 源码，旧包残余同样成为无消费死文件。*

---

## 4. `HeaderAndFooterLayout` 与 55 个 GUI 布局/控件文件

本组改动完全属于客户端 UI 排版与组件 API 清理，**零纹理路径、零模型与零渲染协议变更**：
- [`HeaderAndFooterLayout.java`](../../../refer/diff/26-28.patch#L1219-L1267)：默认页眉/页脚高度由 `36` 降为 `33`，新增 `getContentHeight()` 与 `addTitleHeader(Component, Font)`；
- [`OptionsList.java`](../../../refer/diff/26-28.patch#L847-L947)：构造改接 `OptionsSubScreen`，行宽 `400 → 310` 并按 `screen.width / 2 - 155` 动态对齐；
- [`FocusableTextWidget.java`](../../../refer/diff/26-28.patch#L727-L783)：支持可配置内边距并将边框填充底色由半透明 `1426063360` 改为不透明黑 `-16777216`（匹配新模糊背景对比度）；
- `StatsUpdateListener.java`（[删除](../../../refer/diff/26-28.patch#L3292-L3303)）并入 `StatsScreen`；`PackSelectionScreen` 与其余设置/报告/联机提示屏全部迁至 `HeaderAndFooterLayout` 与 `LinearLayout` 布局，[选包界面列表间距略调为 `±15px`](../../../refer/diff/26-28.patch#L4550-L4552)，选包逻辑 `PackSelectionModel` 与路径绑定保持不变。
