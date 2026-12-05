# GUI 与渲染管线重构（零资源影响）

本边界的 81 个补丁文件里，除 waypoint_style 与天空/星星程序外，其余都是 Java 侧重构。逐项核对过：补丁新增/删除的字符串字面量中带 `/` 的只有 `core/position`、`core/sky`、`core/stars`、`hud/locator_bar_player`、`hud/locator_bar_dot/`` 五处，没有其它资源路径。

## 1 GUI 层（52 个文件）

| 变化 | 例子 |
|---|---|
| 控件/标签页 API | `AbstractWidget`、`TabButton`、`TabManager`、`TabNavigationBar`、`GridLayoutTab` |
| 提示框渲染改为 GuiGraphics 驱动 | `setTooltipForNextRenderPass` → `guiGraphics.setTooltipForNextFrame(...)`；`renderDeferredTooltip()` |
| 模糊背景改为 GUI 渲染层 | `Screen.renderBlurredBackground(guiGraphics)` 判 `getMenuBackgroundBlurriness() >= 1.0` 后调 `guiGraphics.blurBeforeThisStratum()`，`GameRenderer.processBlurEffect` 不再自行判阈值 |
| 控件绘制/滚动/输入 | `AbstractSelectionList`、`CommandSuggestions`、`EditBox`、`ImageWidget`、`LogoRenderer` |
| 各界面适配 | 背包/熔炉/书/合成/附魔/商人/铁砧/切石机/统计/进度/多人列表等 |
| 字体纹理 | `FontTexture` 的 `createTexture` 增加 usage flag 参数（7） |

## 2 渲染层（21 个文件）

| 变化 | 例子 |
|---|---|
| `RenderPass` 标签供应商化 | `createRenderPass(() -> "...", ...)`：`SkyRenderer`、`WorldBorderRenderer`、`CubeMap`、`LevelRenderer`、`RenderType`、`PostPass`、`LightTexture` |
| 索引绘制新签名 | `drawIndexed(0, 6)` → `drawIndexed(0, 0, 6, 1)`；`CubeMap` 为 `drawIndexed(0, 6 * n, 6, 1)` |
| UBO 尺寸用 `Std140SizeCalculator` | `FogRenderer.FOG_UBO_SIZE`、`DynamicUniforms.TRANSFORM_UBO_SIZE`、`GlobalSettingsUniform.UBO_SIZE`、`LightTexture.LIGHTMAP_UBO_SIZE`、`CloudRenderer.UBO_SIZE`、`PostPass.UBO_SIZE_PER_SAMPLER` |
| `MappableRingBuffer` 接受标签供应商 | `new MappableRingBuffer(() -> "...", ...)` |
| GPU 纹理 usage flag | `createTexture(..., 5/7/12, ...)`：`DynamicTexture`、`ReloadableTexture`、`TextureAtlas`、`FontTexture`、`LightTexture` |
| 云渲染距离可配置 | 新选项 `Options.cloudRange()`；`CloudRenderer` 按距离动态分配 UTB；`GameRenderer.getDepthFar()` 用它 |
| 投影矩阵缓冲 | `CachedOrthoProjectionMatrixBuffer`、`CachedPerspectiveProjectionMatrixBuffer`、`PerspectiveProjectionMatrixBuffer` 用 `RenderSystem.PROJECTION_MATRIX_UBO_SIZE` |
| GUI 渲染收尾 | `GameRenderer` 删除 `guiRenderer.render(fogBuffer)` 与 `clearDepthTexture` |

## 3 其余

- `Camera` 实现 `TrackedWaypoint.Camera`（`yaw()`、`position()`），供定位条按相机计算角度。
- `Options` 新增 `cloudRange`；`VideoSettingsScreen` 传入该选项。
- `Minecraft` 初始化 `WaypointStyleManager`；`data/Main` 注册 `WaypointStyleProvider`。
- `ReportEnvironment` 只是版本字符串锚点。

## 4 判定

全部为零资源影响的引擎重构：没有资源路径改名、没有字段/结构变化、没有文件失去消费者（定位条圆点除外，见 [waypoint-style-and-locator-bar.md](waypoint-style-and-locator-bar.md)）。不需要迁移。
