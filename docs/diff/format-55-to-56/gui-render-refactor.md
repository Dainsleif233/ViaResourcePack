# GUI 渲染架构重构：55 → 56

150 个 `client/gui/**` 文件被改，是本次补丁最大的一组。但它**不改变任何资源路径、sprite ID、字体 JSON 或模型 JSON Schema**，属于内部渲染架构重构，资源包侧不需要迁移。本文记录它改了什么，以及为什么对资源包无影响。

## 1. 新架构：立即绘制 → 提交 render state

- 新包 `net/minecraft/client/gui/render/`：
  - `GuiLayer`（patch:4632-4678）：38 个 HUD/界面层枚举（`HUD`、`PANORAMA`、`SCREEN`、`SCREEN_TOOLTIP`、`MOJANG_LOGO` 等），决定绘制顺序。
  - `GuiRenderer`（patch:4678-5229，+546 行）：收集 `GuiRenderState`、按层排序、分派到 `RenderPipeline` 与画中画渲染器。
  - `TextureSetup`（patch:5229-5259）：最多三个 `GpuTexture` 的记录（主纹理、叠加纹理、lightmap），不是对资源包中任何字段的表达。
  - `pip/*`（patch:5272-5695）：`GuiBannerResultRenderer`、`GuiBookModelRenderer`、`GuiEntityRenderer`、`GuiProfilerChartRenderer`、`GuiSignRenderer`、`GuiSkinRenderer`、`PictureInPictureRenderer` 基类。
  - `state/*`（patch:5708-6191）：`BlitRenderState`、`ColoredRectangleRenderState`、`GlyphRenderState`、`GuiElementRenderState`、`GuiItemRenderState`、`GuiRenderState`、`GuiTextRenderState`、`TextRenderState` 及各 pip state。
- `GuiGraphics`（patch:1592-2682，+452/−261）：`blit(...)` 等不再立即调用 `RenderSystem`，而是构造 render state 交给 `GuiRenderer`；新增 `pushGuiLayer`/`popGuiLayer`；`pose()` 的类型改为 `Matrix2D`，调用点由 `pushPose`/`popPose`/`translate(x,y,z)` 变成 `pushMatrix`/`popMatrix`/`translate(x,y)`。
- `Gui`（patch:908-1592，+189/−167）：删除 `LayeredDraw`（patch:2682-2728 整文件删除），HUD 分层改用 `GuiLayer`。
- `Font`（patch:556-908，+96/−68）：`drawInBatch` 返回 void，新增 `extractTextRenderState` 提交 `TextRenderState`；`EFFECT_DEPTH` 0.01→0.001、`SHADOW_DEPTH` 0.03→0.003。
- `BakedGlyph`（patch:4397-4586，+125/−8）：构造器新增 `@Nullable GpuTexture texture`，新增 `extractChar`/`extract` 提交 `GlyphRenderState`；`FontTexture`（patch:4386）传入 `this.texture`，`EmptyGlyph`（patch:4586-4598）传 `null`。

## 2. 纹理状态与 RenderType：去掉 TriState

- `RenderStateShard`（patch:10531-10614）：`TextureStateShard(ResourceLocation, TriState, boolean)` → `(ResourceLocation, boolean mipmap)`；`MultiTextureStateShard.Entry(id, mipmap)`；设置过滤时改调 `abstractTexture.setUseMipmaps(...)`。
- `RenderType`（patch:10614-11173，+48/−180）：所有 `TextureStateShard` 构造点同步去掉 `TriState`；不再 import `Gui`、`LoadingOverlay`、`TriState`。
- `RenderPipelines`（patch:10460-10531）：删除 `GUI_OVERLAY`、`GUI_GHOST_RECIPE_OVERLAY`、`GUI_TEXTURED_OVERLAY`，新增 `GUI_TEXTURED_PREMULTIPLIED_ALPHA`；若干 GUI 管线去掉 depth test / depth write。
- `AbstractTexture`（patch:11618-11660）：删除 `defaultBlur` 与 `setFilter(TriState, boolean)`，新增 `setUseMipmaps(boolean)`；`ReloadableTexture`（patch:11660-11671）不再保存 `defaultBlur`；`SkinTextureDownloader`（patch:11671-11685）改调 `dynamicTexture.setFilter(false, true)`；`SkyRenderer`（patch:11306-11326）与 `WorldBorderRenderer`（patch:11326-11346）把 `setFilter(TriState.FALSE, false)` 换成 `setUseMipmaps(false)`。

这些都是纹理对象的内部过滤状态：资源包里没有字段能表达它，也不读包内容。

## 3. HUD 重组与 sprite 常量搬家

`Gui` 里的经验条/跳跃条 sprite 常量原样搬进新的 contextualbar 渲染器（ID 完全不变）：

| sprite | 55 的位置 | 56 的位置 |
| --- | --- | --- |
| `hud/experience_bar_background`、`hud/experience_bar_progress` | `Gui` | `ExperienceBarRenderer`（patch:4193-4235） |
| `hud/jump_bar_background`、`hud/jump_bar_cooldown`、`hud/jump_bar_progress` | `Gui` | `JumpableVehicleBarRenderer`（patch:4235-4282） |
| `hud/locator_bar_background`、`hud/locator_bar_player`、`hud/locator_bar_arrow_up/down` | 55 已有（定位栏早已存在） | `LocatorBarRenderer`（patch:4282-4386） |

其余 GUI 文件是机械替换：`RenderType::guiTextured` → `RenderPipelines.GUI_TEXTURED`、`guiGraphics.pose().pushPose()` → `pushMatrix()`。例如：

- `LoomScreen`（patch:7964-8153）：旗帜预览从直接调用 `BannerRenderer.renderPatterns` 改为提交 `GuiBannerResultRenderState`（画中画），旗帜/盾牌底图 sprite 不变。
- `TransferableSelectionList`（patch:8680-8766）：改用 `pushGuiLayer`；资源包图标纹理不变。
- `PlayerFaceRenderer`（patch:3350-3384）：`pushGuiLayer(GuiLayer.SCREEN)`；皮肤纹理不变。
- `SpectatorGui`（patch:3940-3991）：pose → matrix。
- toasts、debugchart、各 screen：同上。

## 4. 对资源包的影响

**没有需要迁移的资源包内容。** 依据：

1. 全补丁的 `ResourceLocation` 字面量没有删除或改名既有资源；唯一「移动」的 5 个 HUD sprite ID 不变。
2. 补丁只含 Java，没有资源文件被新增、删除或改名。
3. `RenderPipeline` 只是内部枚举换名；shader 程序名与 `post_effect/` 链没有出现在补丁里（`assets` 不在补丁范围，需 JAR 复核）。
4. 字体与模型 JSON 的字段没有变化。

## 5. 结论

| 项 | 能否迁移 | 当前实现 | 说明 |
| --- | --- | --- | --- |
| GUI 渲染架构（render state、画中画、`GuiLayer`） | 不需要 | - | 内部 API |
| HUD sprite 常量搬家 | 不需要 | - | ID 不变 |
| 纹理过滤（`TriState` → mipmap） | 不需要 | - | 不读包内容 |
| `LayeredDraw` 删除 | 不需要 | - | 内部类 |
