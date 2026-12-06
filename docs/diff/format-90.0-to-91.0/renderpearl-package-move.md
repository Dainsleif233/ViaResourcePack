# blaze3d → renderpearl 包移动

## 1. 范围

补丁里约 100 个文件的改动只是把 GPU 抽象层的 import 从 `com.mojang.blaze3d.*` 换成 `com.mojang.renderpearl.api.*`：

| 旧包 | 新包 | 例子 |
|------|------|------|
| `com.mojang.blaze3d.GpuFormat` | `com.mojang.renderpearl.api.GpuFormat` | 图集、字体、后处理 |
| `com.mojang.blaze3d.buffers.*` | `com.mojang.renderpearl.api.buffers.*` | `GpuBuffer`、`GpuBufferSlice` |
| `com.mojang.blaze3d.pipeline.*` | `com.mojang.renderpearl.api.pipeline.*` | `RenderPipeline`、`BindGroupLayout`、`ColorTargetState`、`UniformType` |
| `com.mojang.blaze3d.textures.*` | `com.mojang.renderpearl.api.textures.*` | `GpuTexture`、`GpuTextureView`、`GpuSampler`、`FilterMode` |
| `com.mojang.blaze3d.systems.*`（部分） | `com.mojang.renderpearl.api.commands.*` / `device.*` | `CommandEncoder`、`RenderPass`、`GpuDevice` |
| `com.mojang.blaze3d.shaders.ShaderType` | `com.mojang.renderpearl.api.pipeline.ShaderType` | 着色器编译 |

这是**部分**移动：`com.mojang.blaze3d.vertex.VertexConsumer`、`platform.NativeImage`、`systems.RenderSystem`、`font.*`、`framegraph.*`、`resource.*`、`pipeline.RenderTarget`、`preprocessor.GlslPreprocessor` 等仍留在 blaze3d。

## 2. 如何确认它与资源包无关

- 按文件过滤掉 import 行后，绝大多数文件的剩余变化只是代码里的全限定名（如 `com.mojang.blaze3d.pipeline.RenderPipeline.Builder` → `com.mojang.renderpearl.api.pipeline.RenderPipeline.Builder`）。
- 全补丁的字符串字面量多重集差分没有出现任何资源路径的增删（唯一与资源有关的字面量是新增的 `textures/entity/cushion/`、`_cushion.png`、`textures/entity/cushion/white_cushion.png`，见 [post-effects-and-new-content.md](post-effects-and-new-content.md)）。
- 没有任何 JSON 字段读取、Codec 或 pack 目录常量被改动。
- 着色器源码层面的变化只有 OIT 两个文件（见 [oit-depth-bounds-shaders.md](oit-depth-bounds-shaders.md)），不是包移动带来的。

## 3. 同一补丁里的其它内部改动（均不需要迁移）

- `LevelRenderer`/实体描边：`doEntityOutline()` → `blitEntityOutline()`，新增 `currentFrameRendersEntityOutline`。
- `GuiGraphicsExtractor`：tooltip 增加 `extraSpaceAfterFirstLine` 参数（容器界面传 `true`、bundle tooltip 传 `false`）。
- `GuiRenderState`：调试矩形按窗口矩形裁剪。
- `QuadParticleFeatureRenderer`：按图层缓存 `AbstractTexture`，不再每次从 `TextureManager` 取。
- `RenderSystem.bindDefaultUniforms` 在 `CloudRenderer`、`WeatherEffectRenderer`、`WorldBorderRenderer`、`PreparedRenderType`、`QuadParticleFeatureRenderer` 等绘制路径补齐。
- `LevelEventHandler` 的药剂飞溅粒子重构成 `potionSplashParticles`；`ClientClockManager` 暴露接口；离线开发者模式的多处判断；F3 图表文案改为小写 `fps`/`tps`。

结论：包移动是内部 API 演进，不改变任何资源路径、JSON 模式或资源包布局，迁移逻辑不需要为它做任何事。
