# 全景图：六面 2D 纹理 → 立方体贴图

## 1 旧实现（59 / 25w18a）

- `Screen` 持有静态 `CUBE_MAP = new CubeMap(...)` 与 `PANORAMA = new PanoramaRenderer(CUBE_MAP)`，`TitleScreen` 在初始化时调用 `CUBE_MAP.registerTextures(textureManager)`。
- 六面是六张独立的 2D 纹理，渲染顶点带 UV（顶点格式 `POSITION_TEX`），每个面用 `(0,0)-(1,1)` 铺满对应的四边形。
- 每面的 `.mcmeta`（blur/clamp）由纹理管理器按面各自读取。

## 2 新实现（60 / 25w19a）

- `CubeMap` 只持有基础 ID `textures/gui/title/background/panorama`（不再逐面持有纹理），并在构造时建立顶点/投影 UBO。
- `CubeMapTexture extends ReloadableTexture`（新增文件，补丁 :3395-3488）：
  - `SUFFIXES = {"_1.png", "_3.png", "_5.png", "_4.png", "_0.png", "_2.png"}`（:3396），六面逐一 `TextureContents.load(resourceManager, id.withSuffix(...))`。
  - 六面宽高必须**全部一致**，否则抛 `IOException`，消息形如 `Image dimensions of cubemap '<id>' sides do not match: part 0 is WxH, but part k is WxH`（:3422）⇒ 任一面缺失或尺寸不同都意味着整张纹理加载失败。
  - 元数据被硬编码为 `TextureMetadataSection(true, false)`（:3453）⇒ **每面的 `.mcmeta` 不再生效**。
  - 以 6 层 `RGBA8` 创建立方体贴图（:3478）。
- 所有权移动：`GameRenderer` 持有 `CubeMap` 与 `PanoramaRenderer`；`Minecraft` 启动时调用 `gameRenderer.getPanorama().registerTextures(textureManager)`；`Screen`/`TitleScreen` 不再持有或注册；`AccessibilityOnboardingScreen` 同步改成 `this.minecraft.gameRenderer.getPanorama().render(...)`。
- 渲染管线：`RenderPipelines.PANORAMA` 的顶点着色器由 `core/position_tex` 改为 `core/panorama`，顶点格式由 `POSITION_TEX` 改为 `POSITION`（:2347-2348）⇒ 立方体贴图按方向采样，不再需要 UV。
- 截图路径：`grabPanoramixScreenshot` 固定渲染 4096×4096，再由 `Screenshot.grab(..., 4, ...)` 4 倍降采样输出 1024×1024（:116-119、:157-158），旁证原版全景资产是正方形。

## 3 对资源包的含义

| 包内情况 | 60 的行为 | 需要迁移 |
| --- | --- | --- |
| 六面同尺寸正方形 | 正常 | 否 |
| 六面同尺寸非正方形 | 不报错，但按 UV 0..1 采样整个面 ⇒ 被拉伸 | 是：正方形化 |
| 六面尺寸不一致 | `IOException`，整张全景图加载失败 | 是，但无法判断公共尺寸时只能告警 |
| 缺面 | 同上（加载失败） | 告警 |
| 每面带 `.mcmeta` | 被忽略 | 否（保持原样即可） |
| 自定义 `shaders/core/panorama.*` | 顶点不再有 UV | 属着色器范畴，见 [fog-and-shaders.md](fog-and-shaders.md) |

## 4 当前实现分析

`core/src/main/java/top/syshub/viarp/convert/intermediate/PanoramaCubeMapUpgrade.java`（163 行，由 `IntermediatePackUpgrades.java:255` 的 `case 60` 调用）：

| 行为 | 判定 |
| --- | --- |
| 只看 `assets/minecraft/textures/gui/title/background/panorama_0..5.png`，并用 `entries.contains(name)` 精确拼写核对 | 正确（Windows 的 `Files.isRegularFile` 不区分大小写，不能依赖） |
| 六面齐全才处理；不足六面告警保留 | 正确：不猜缺失面 |
| 六面尺寸不一致时告警保留（列出 panorama_0 与首个不同面） | 正确：无法等价合成 |
| 已是正方形直接返回 | 正确 |
| **任一面有 `.mcmeta` 就告警并放弃** | **不合理**：60 的原版已丢弃每面元数据（见 §2），保留边车文件无害，不应拦截正方形化 |
| 非正方形时 `side = max(width, height)`，x/y 各自最近邻重采样 | 正确：旧版 UV 0..1 铺满整面，独立拉伸才能保持观感；按目标 texel 中心取源（`sample = (2*coordinate+1)*oldLength/(2*newLength)`） |
| 只处理 8-bit sRGB、三通道、非预乘的图 | 保守，正确（其它格式不擅自改写） |
| 先写临时目录，六面全部成功才整体替换 | 正确（不会留下半套新图） |
| 单元测试 | 无 |

## 5 完善方案

1. **P0**：去掉 `.mcmeta` 拦截。60 之后原版不再读取每面元数据，照常重采样即可；边车文件原样保留（若想彻底清理，可另给告警，但不要阻止迁移）。
2. **P1**：对尺寸不一致的六面，告警里列出**每一面**的尺寸，方便作者自己判断。
3. **P2**：补 `IntermediateFormat60UpgradeTest`：同尺寸非正方形（断言变为正方形且像素按比例映射）、六面异尺寸（不变 + 告警）、缺面（不变 + 告警）、带 `.mcmeta`（断言仍然正方形化）、已正方形（不变）。
4. 不建议改成「加透明边距」：那会让 UV 0..1 包含边距、画面整体变小，与旧观感不符。
