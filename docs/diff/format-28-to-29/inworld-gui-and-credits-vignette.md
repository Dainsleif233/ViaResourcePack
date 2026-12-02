# Format 28 → 29 子文档：Inworld 菜单拆分、`credits_vignette` 与 GUI 重构（24w11a）

本文档整理 [`refer/diff/28-29.patch`](../../../refer/diff/28-29.patch) 中涉及 GUI 背景路由、终末之诗暗角独立与控件布局重构的 **26 个客户端类文件**（第 1 组 15 文件 + 第 2 组 11 文件），并记录 `1.20.3` / `1.20.5` JAR 的 SHA-256 逐字节对比结果。

---

## 1. 世界内 / 世界外背景与分隔线分离（15 文件）

### 1.1 `Screen` 与 `AbstractSelectionList` 的 `level == null` 分支

- [`Screen.java`](../../../refer/diff/28-29.patch#L482-L518)：
  - 从 `CreateWorldScreen` 接管 `HEADER_SEPARATOR`、`FOOTER_SEPARATOR`，并新增三枚世界内常量：
    - `INWORLD_MENU_BACKGROUND = textures/gui/inworld_menu_background.png`
    - `INWORLD_HEADER_SEPARATOR = textures/gui/inworld_header_separator.png`
    - `INWORLD_FOOTER_SEPARATOR = textures/gui/inworld_footer_separator.png`
  - `renderMenuBackground`（[:506-509](../../../refer/diff/28-29.patch#L506-L509)）改为根据 `this.minecraft.level == null` 选择 `MENU_BACKGROUND` 或 `INWORLD_MENU_BACKGROUND`；并将 `renderMenuBackgroundTexture` 扩展为接收显式 `ResourceLocation` 与 `uOffset`/`vOffset`（供 `WinScreen` 随滚动卷动）。
  - 删除 `PANORAMA_OVERLAY` 与 `hideWidgets`（前者移交 `PanoramaRenderer`）。
- [`AbstractSelectionList.java`](../../../refer/diff/28-29.patch#L94-L130)：
  - 新增 `INWORLD_MENU_LIST_BACKGROUND = textures/gui/inworld_menu_list_background.png`。
  - `renderListSeparators`（[:103-112](../../../refer/diff/28-29.patch#L103-L112)）与 `renderListBackground`（[:114-130](../../../refer/diff/28-29.patch#L114-L130)）同样在 `this.minecraft.level != null` 时改读 `INWORLD_HEADER_SEPARATOR`、`INWORLD_FOOTER_SEPARATOR` 与 `INWORLD_MENU_LIST_BACKGROUND`。

### 1.2 方块编辑屏退回透明黑底（解除模糊与背景图影响）

格式 `28` 中与游戏世界关联紧密的四个方块编辑界面曾因直接继承 `Screen.renderBackground()` 而触发菜单模糊与泥土/背景纹理；格式 `29` 统一覆写为 `this.renderTransparentBackground(guiGraphics)`：

- [`AbstractCommandBlockEditScreen.java`](../../../refer/diff/28-29.patch#L872-L875)
- [`AbstractSignEditScreen.java`](../../../refer/diff/28-29.patch#L883-L886)（涵盖普通告示牌与悬挂式告示牌编辑界面）
- [`JigsawBlockEditScreen.java`](../../../refer/diff/28-29.patch#L899-L902)
- [`StructureBlockEditScreen.java`](../../../refer/diff/28-29.patch#L913-L916)

### 1.3 `WinScreen`、`CreateWorldScreen`、`Tab` 与全景渲染组件

| 类与补丁位置 | 变化明细 |
| :--- | :--- |
| [`WinScreen.java`](../../../refer/diff/28-29.patch#L720-L739) | `VIGNETTE_LOCATION` 从 `textures/misc/vignette.png` 迁至 **`textures/misc/credits_vignette.png`**（不改变 `Gui.renderVignette` 对 `vignette.png` 的消费）；另覆写 `renderMenuBackground` 在 `!this.poem` 的制作人员名单模式下以 `this.scroll * 0.5F` 垂直滚动绘制 `Screen.MENU_BACKGROUND` |
| [`CreateWorldScreen.java`](../../../refer/diff/28-29.patch#L949-L968) | 移除 `HEADER_SEPARATOR` / `FOOTER_SEPARATOR` 常量转移至 `Screen`，新增 **`TAB_HEADER_BACKGROUND = textures/gui/tab_header_background.png`**，并在 `renderMenuBackground` 顶部（`0..this.layout.getHeaderHeight()`）以 `16×16` 平铺绘制 |
| [`AbstractWidget.java`](../../../refer/diff/28-29.patch#L146-L148) / [`TabButton.java`](../../../refer/diff/28-29.patch#L336-L338) / [`TabNavigationBar.java`](../../../refer/diff/28-29.patch#L355-L374) | `renderMenuBackground` 辅助方法从 `AbstractWidget` 移至 `TabButton` 并显式传入 `Screen.MENU_BACKGROUND`；`TabNavigationBar` 改用 `Screen.HEADER_SEPARATOR` |
| [`PanoramaRenderer.java`](../../../refer/diff/28-29.patch#L1322-L1349) / [`TitleScreen.java`](../../../refer/diff/28-29.patch#L602-L691) / [`AccessibilityOnboardingScreen.java`](../../../refer/diff/28-29.patch#L380-L384) | `PANORAMA_OVERLAY`（`textures/gui/title/background/panorama_overlay.png`）与 `enableBlend` 绘制并入 `PanoramaRenderer.render(GuiGraphics, width, height, alpha, partialTick)`，移除旧两参/单参重载；`TitleScreen` 将淡入时长调整为 `FADE_IN_TIME = 2000.0F`，先绘全景再绘组件与 Logo |
| [`LogoRenderer.java`](../../../refer/diff/28-29.patch#L165-L175) | 在 `MINECRAFT_LOGO` / `EASTER_EGG_LOGO` / `MINECRAFT_EDITION` 绘制前后补齐 `RenderSystem.enableBlend()` / `disableBlend()` |

---

## 2. `1.20.3` vs `1.20.5` 客户端 JAR 资产与哈希实证

直接比对本地 `1.20.3` 与 `1.20.5` `minecraft-client.jar` 的条目哈希、像素与边车元数据：

| 资源路径（`assets/minecraft/`） | `1.20.3` 状态 | `1.20.5` SHA-256 与规格 | 同源对比结论 |
| :--- | :--- | :--- | :--- |
| `textures/misc/vignette.png` | `1EBFDB9E...`（7037 B，`256×256`） | `1EBFDB9E...`（7037 B，`256×256`） | 旧有路径保留给游戏 HUD |
| `textures/misc/credits_vignette.png` | 不存在 | `1EBFDB9E...`（7037 B，`256×256`） | **与 `vignette.png` 逐字节完全一致**（包括 `.png.mcmeta` 中的 `{"texture":{"blur":true}}`） |
| `textures/gui/menu_background.png` | 不存在 | `3B44F6DD...`（96 B，`16×16` `alpha=64`） | 与 `inworld_menu_background.png` **逐字节完全一致** |
| `textures/gui/inworld_menu_background.png` | 不存在 | `3B44F6DD...`（96 B，`16×16` `alpha=64`） | 同上 |
| `textures/gui/menu_list_background.png` | 不存在 | `F37467F0...`（96 B，`16×16` `alpha=112`） | 与 `inworld_menu_list_background.png` **逐字节完全一致** |
| `textures/gui/inworld_menu_list_background.png` | 不存在 | `F37467F0...`（96 B，`16×16` `alpha=112`） | 同上 |
| `textures/gui/header_separator.png` | 存在（137 B，`32×2`） | `31E331CF...`（107 B，`32×2`） | 与 `inworld_header_separator.png` **逐字节完全一致** |
| `textures/gui/inworld_header_separator.png` | 不存在 | `31E331CF...`（107 B，`32×2`） | 同上 |
| `textures/gui/footer_separator.png` | 存在（117 B，`32×2`） | `D094E814...`（101 B，`32×2`） | 与 `inworld_footer_separator.png` **逐字节完全一致** |
| `textures/gui/inworld_footer_separator.png` | 不存在 | `D094E814...`（101 B，`32×2`） | 同上 |
| `textures/gui/tab_header_background.png` | 不存在 | 99 B，`16×16` 全透明 `alpha=[0..0]` | 格式 29 纯新增贴图，无旧替代路径 |

---

## 3. `OptionsList`、视频设置与 UI 交互杂项（11 文件）

以下修改全部为客户端组件重构或微调，**不涉及资源包资产路径或 JSON/语言键变更**：

- [`OptionsList.java`](../../../refer/diff/28-29.patch#L177-L320)：拆出 `OptionsList.OptionEntry` 继承 `Entry`，使基类 `Entry` 直接接收通用 `List<AbstractWidget>`（`addSmall(List<AbstractWidget>)` / `addSmall(AbstractWidget, AbstractWidget)`），`getMouseOver` 返回 `Optional<GuiEventListener>`；
- [`SkinCustomizationScreen.java`](../../../refer/diff/28-29.patch#L533-L590) 与 [`ControlsScreen.java`](../../../refer/diff/28-29.patch#L797-L863)：由 `GridLayout` 迁入 `OptionsList` + `repositionElements()` 自适应；
- [`VideoSettingsScreen.java`](../../../refer/diff/28-29.patch#L694-L714)：在视频设置数组末尾追加已有选项 `options.menuBackgroundBlurriness()`，并移除 `onClose()` 冗余的 `options.save()`（由父类 `OptionsSubScreen` 统一保存）；[`MouseSettingsScreen.java`](../../../refer/diff/28-29.patch#L453-L468) 同删冗余 `onClose()` 覆写；[`LanguageSelectScreen.java`](../../../refer/diff/28-29.patch#L387-L452) 将 `DONE` 按钮统一至 `onDone()`、将回车确认移至列表项 `Entry.keyPressed`；
- [`EditGameRulesScreen.java`](../../../refer/diff/28-29.patch#L970-L1036)：保存 `ruleList` 引用并在 `repositionElements` 同步更新尺寸、文字颜色改用有符号 ARGB 字面量 `-1` / `-65536`；
- [`StatsScreen.java`](../../../refer/diff/28-29.patch#L740-L796) & [`TelemetryInfoScreen.java`](../../../refer/diff/28-29.patch#L922-L941)：统计列表行高 `11 → 14` 并在 `onStatsUpdated()` 先切列表再设焦点，灰字配色调亮为 `-4539718`（浅灰）提升模糊背景下的可读性；
- [`KeyboardHandler.java`](../../../refer/diff/28-29.patch#L1-L46) & [`Minecraft.java`](../../../refer/diff/28-29.patch#L47-L58)：调整非输入焦点时热键检查，并在旧屏幕为 `null` 时进入新屏幕重置 `InputType.NONE`。
