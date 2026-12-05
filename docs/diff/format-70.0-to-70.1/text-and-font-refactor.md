# 文本与字体渲染管线重写

本文件覆盖 `refer/diff/70.0-70.1.patch` 中 `gui/`、`gui/font/`、`gui/components/`、`gui/render/state/` 的文本相关改动（约 70 个文件）。结论先说：这是客户端 GUI 内部的绘制/命中测试重构，**不改变任何资源包文件的格式或路径**。

## 1. 新增的文本收集层

- **`ActiveTextCollector`**（`net/minecraft/client/gui/ActiveTextCollector.java`，新增 191 行）：文本不再直接画进 `GuiGraphics`，而是先交给收集器，由它记录「可命中的区域」。
  - 核心方法：`defaultParameters()` / `defaultParameters(Parameters)`、`accept(TextAlignment, int x, int y, Parameters, FormattedCharSequence)`、`acceptScrolling(Component, int centerX, int left, int right, int top, int bottom, Parameters)`，以及默认实现 `defaultScrollingHelper(...)`（文本超宽时按 `max(宽度 × 0.5, 3.0)` 秒周期正弦往返滚动并裁剪，否则居中截断）。
  - `record Parameters(Matrix3x2fc pose, float opacity, ScreenRectangle scissor)`，带 `withPose` / `withScale` / `withOpacity` / `withScissor`。
  - 静态 `findElementUnderCursor(GuiTextRenderState, float x, float y, Consumer<Style>)`：把鼠标坐标逆变换进文本位姿，遍历已准备文本的 `ActiveArea` / `EmptyArea`，命中矩形就把该区域的 `Style` 回调出去；配套 `isPointInRectangle(...)`。
  - 内部类 `ClickableStyleFinder implements ActiveTextCollector`：不真正绘制，只按给定鼠标坐标构造 `GuiTextRenderState` 并复用上面的命中逻辑，收集带 `clickEvent` 的样式，`result()` 返回。
- **`TextAlignment`**（`gui/TextAlignment.java`，新增）：`LEFT` / `CENTER` / `RIGHT` 枚举，`calculateLeft(int x, int width)`；默认 `calculateLeft(int centerX, Font, FormattedCharSequence)` 用 `font.width` 取宽度。取代了各控件里各自写的居中对齐算式。
- **`ActiveArea` / `EmptyArea`**（`gui/font/`，新增）：`ActiveArea` 是接口（`activeLeft/Top/Right/Bottom`、`style`）；`EmptyArea` 表示没有字形但占位的空白区域（前进宽度、高 7、行高 9、样式），让空格与不可见字符也能被悬停/点击。

## 2. `Font` 的变化

- `PreparedTextBuilder` 构造器多一个 `includeEmpty` 参数；新增 `emptyAreas` 列表与 `addEmptyGlyph`：当 `BakedGlyph.createGlyph` 返回 `null`（空白/不可见字符）且 `includeEmpty` 为真时，记录 `new EmptyArea(x, y, advance, 7.0F, 9.0F, style)`。
- `glyphs` 列表元素类型 `TextRenderable` → `TextRenderable.Styled`（携带样式与可命中区域）。
- `GlyphVisitor` 的 `acceptGlyph` / `acceptEffect` 从抽象方法变为 default 空实现，并新增 `default acceptEmptyArea(EmptyArea)`。
- `prepareText(...)` 增加 `boolean includeEmpty` 参数；删除 `NO_SHADOW` 常量与 `wordWrapHeight(String, int)`。

## 3. `GuiGraphics` 与控件改造

- `GuiGraphics`：构造器现在接收 `mouseX` / `mouseY`；新增 `hoveredTextStyle` / `clickableTextStyle` 字段，`renderDeferredElements` 统一渲染悬停提示并把可点击文本的光标设为手型；`renderComponentHoverEffect` 不再请求光标。
- 新增入口：`textRendererForWidget(AbstractWidget, HoveredTextEffects)`、`textRenderer()`、`textRenderer(HoveredTextEffects)`；`HoveredTextEffects` = `NONE` / `TOOLTIP_ONLY` / `TOOLTIP_AND_CURSOR`。
- `AbstractStringWidget`：新增 `abstract void visitLines(ActiveTextCollector)`、`setComponentClickHandler(Consumer<Style>)`；`renderWidget` 改为调用 `visitLines`，`onClick` 用 `ClickableStyleFinder` 找出被点的样式再回调。删除 `setColor` / `getColor`：颜色改由 `Component` 的样式决定（调用点改成 `.withColor(-2039584)` 之类）。
- `StringWidget`、`MultiLineTextWidget`、`MultiLineLabel`：`render(GuiGraphics, Align, ...)` → `visitLines(TextAlignment, ..., ActiveTextCollector)`；`MultiLineLabel.create` 的变体相应调整。
- `Screen`：删掉旧的悬停/点击辅助（−19 行）。
- `ChatComponent`（+260/−206）：新增 `DrawingGraphicsAccess`（封装 `GuiGraphics` + `Font`）；`GuiMessage.splitLines(Font, int)` 取代 `ComponentRenderUtils.wrapComponents`；聊天队列的展开改为自定义点击事件 id `internal/expand_chat_queue`（`QUEUE_EXPAND_ID`）加悬停提示 `chat.queue.tooltip`，点击时调用 `ChatListener.acceptNextDelayedMessage()`；`getTagIconLeft(Font)`。
- `SplashManager` / `SplashRenderer`：`texts/splashes.txt` 的每一行现在是带黄色样式（`-256`）的 `Component`，`SplashRenderer` 接收 `Component` 并按宽度滚动。
- 其余屏幕（`DeathScreen` 接收玩家以取死亡信息、`BookViewScreen` / `BookEditScreen`、`DialogBodyHandlers`、`TransferableSelectionList`、`ChatScreen` 等）都改为通过 `ActiveTextCollector` 输出文本。

## 4. 对资源包的影响

- 不读取任何资源包 JSON 字段；字体提供器（`assets/minecraft/font/*.json` 的 providers）、语言文件、纹理格式都没有变化，不需要迁移。
- 可见的渲染细节变化（空白区域的悬停/点击、手型光标时机、聊天队列的展开交互）是客户端行为，不是资源格式。
