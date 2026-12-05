# 渲染管线重构与杂项 Java 改动

> 依据 `refer/diff/70.1-71.0.patch`（170 文件：160 修改 + 8 新增 + 2 删除、+1731/−1752）。本文只记录与资源包格式的关系，不逐条复述内部重构。

## 1. 文件分组

以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| 渲染器 | 111 | `renderer/**`：RenderType 拆包、管线、纹理与 Mipmap、实体/方块/物品渲染、调试渲染 |
| 模型 | 26 | `model/**`：实体模型几何（猪灵、悦灵、蝙蝠、蜜蜂、书架、箱子、铜傀儡像、人形、玩家、盾牌、潜影盒、长矛动画等） |
| GUI | 17 | `gui/**`：字体字形提供器、屏幕、HUD、调试选项、容器界面 |
| 资源 | 5 | `resources/**`：`SplashManager`、`I18n`、`TextureMetadataSection`、`Material`、`ModelBakery` |
| 多人 | 4 | `multiplayer/**` |
| 粒子 | 2 | `particle/**` |
| 其他 | 5 | `telemetry/TelemetryLogManager`、`server/IntegratedServer`、`player/LocalPlayer`、`data/models/model/ItemModelUtils`、`KeyboardHandler` |

## 2. RenderType 拆包（纯 Java API）

- 删除 `renderer/RenderType.java` 与 `renderer/RenderStateShard.java`。
- 新增 `renderer/rendertype/` 包：`RenderType`、`RenderTypes`、`RenderSetup`、`OutputTarget`、`LayeringTransform`、`TextureTransform`、`package-info`。
- 全补丁都是 import 与调用点的机械迁移（如 `RenderType::crumbling` → `RenderTypes::crumbling`），不涉及任何资源文件格式或路径。

## 3. 纹理与 Mipmap 管线的运行时改动

- `MipmapGenerator`：新增 `MipmapStrategy` 参数；`cutout`/`strict_cutout` 从等级 0 原图按 `l×l` 块采样，`mean`/`dark_cutout` 保持上一等级 4 像素；阈值常量拆成 `ALPHA_CUTOFF = 0.2` 与 `STRICT_ALPHA_CUTOFF = 0.6`（旧 `LINEAR_ALPHA_CUTOFF = 0.3`）。
- `SpriteContents`：删除 `MAX_ANIMATED_MIP_LEVELS = 2`，`upload` 不再以纹理 MipMap 等级数封顶 ⇒ 官方日志所说「方块的动态纹理再次在所有 MipMap 等级下动态显示」。
- `TextureContents` 的两个调用点（`LoadingOverlay`、`CubeMapTexture`）显式使用 `MipmapStrategy.MEAN`，与旧的 `darkenedCutoutMipmap = false` 行为对应。
- 信标与红石粉支持半透明纹理是渲染层改动（官方日志 71.0 节），没有新增资源字段。

## 4. 字体、语言与杂项

- `gui/font/`：`AtlasGlyphProvider`、`GlyphRenderTypes`、`PlayerGlyphProvider`、`TextRenderable`、`glyphs/BakedSheetGlyph`——都只是 RenderType 引用迁移，字体提供器的 JSON 结构未变。
- `I18n`：`String.format` 改用 `Locale.ROOT`（与资源包无关）。
- `SplashManager`：日期判断改用 `SpecialDates`/`MonthDay`，`splash.txt` 的读取方式不变。
- `TelemetryLogManager`：`LocalDate.now(Clock.systemDefaultZone())`。
- `IntegratedServer`：`isEpollEnabled()` 改名为 `useNativeTransport()`；`ConnectScreen` 改用 `EventLoopGroupHolder`。
- `AbstractContainerScreen`：一处返回值 `true` → `false`（内部交互逻辑）。

## 5. 与资源包格式的关系

整个补丁只有 1 处 `Codec` 字段变化，即 `TextureMetadataSection`（`darkened_cutout_mipmap` → `mipmap_strategy`，见 [mipmap-strategy.md](mipmap-strategy.md)）。blockstate、方块/物品模型、图集、字体、声音、着色器与后处理管线等加载器的 JSON 结构都没有变化，因此 71.0 除了纹理边车之外不需要任何迁移。
