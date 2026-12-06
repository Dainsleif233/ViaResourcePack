# OIT depth bounds：91.0 的管线与着色器契约变化

## 1. 补丁证据

| 文件 | 变化 | 补丁位置 |
|------|------|----------|
| `renderer/BindGroupLayouts.java` | `SAMPLER0_OIT_COEFFS` 改名 `SAMPLER0_OIT_COEFFS_DEPTH_BOUNDS_SAMPLER`，布局增加 `.withSampler("DepthBoundsSampler")`（在 `Sampler0` 之前） | 1632- |
| `renderer/RenderPipelines.java` | `OIT_DEPTH_BOUNDS_SNIPPET` 的颜色目标 `GpuFormat.RG32_FLOAT` → `RGBA32_FLOAT`；`oit_composite` 管线改用新布局，并加 `.withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true))`（始终通过、写深度） | 2464- |
| `renderer/LevelRenderer.java` | 深度边界目标的 `TextureProperties` 从 `RG32_FLOAT` 改为 `RGBA32_FLOAT` | 10378- |

`OitPipelineSet`、`OitRenderPassProvider` 只有 import 变化。

## 2. JAR 证据（26.3-snapshot-2 → 26.3-snapshot-3）

`assets/minecraft/shaders/include/oit_depth_bounds.glsl`：

```diff
-out vec2 fragColor;
+out vec4 fragColor;

 void calculateDepthBounds(float deviceDepth) {
     float depth = deviceToLinearDepth(deviceDepth);
-    fragColor = vec2(-depth, depth);
+    fragColor = vec4(-depth, depth, deviceDepth, 0.0);
 }
```

`assets/minecraft/shaders/core/oit_composite.fsh`：

```diff
 uniform sampler2D Sampler0;
+uniform sampler2D DepthBoundsSampler;
...
-    vec4 accumulatedColor = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);
+    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);
+    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);
...
+    gl_FragDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;
```

含义：深度边界通道把线性深度对写进 `rg`、把设备深度写进 `b`；合成阶段再把设备深度写回深度缓冲，配合 `ALWAYS_PASS` + 写深度，保证后续绘制拿到正确的深度。

05.md 把 `oit_depth_bounds_cull.fsh` 与 `OIT_ALWAYS_WRITE_DEPTH` 记在 92.0（`05.md:683-689`），但 91.0 已经是这套机制的接线：92.0 只是新增了独立的 cull 阶段和宏。

## 3. 对资源包的影响

资源包若覆写了这两个文件（90.0 时代的旧内容）：

- `oit_depth_bounds.glsl` 的 `out vec2 fragColor` 写进 `RGBA32_FLOAT` 目标：`b` 通道没有定义；
- `oit_composite.fsh` 没有 `DepthBoundsSampler`，也不写 `gl_FragDepth`：合成阶段写入的是 `gl_FragCoord.z`，而管线现在是 `ALWAYS_PASS` + 写深度。

两者都不一定导致加载失败，但会破坏深度边界机制甚至写坏深度缓冲。按红线 13「改」：能精确改写就改，不能就删（回退原版着色器）。

## 4. 当前实现与方案

当前 **未实现**（没有 `Shader91Upgrades`）。建议 P2：

```
Shader91Upgrades.apply(workspace):
  对 shaders/include/oit_depth_bounds.glsl（所有命名空间）：
    若含 "out vec2 fragColor" 且含 "fragColor = vec2(-depth, depth)" →
      改写为 "out vec4 fragColor" 与 "fragColor = vec4(-depth, depth, deviceDepth, 0.0)"，静默；
    若已经含 vec4/deviceDepth → 不动；
    其它写法 → 告警保留。
  对 shaders/core/oit_composite.fsh：
    若缺 "uniform sampler2D DepthBoundsSampler" 且能找到 texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0) →
      补 uniform，并在 main 末尾补 gl_FragDepth 写回；
    无法精确识别 → 删除并告警。
```

测试：旧 include 被精确改写、已新版不动、异形告警；旧 composite 被补齐、已新版不动。
