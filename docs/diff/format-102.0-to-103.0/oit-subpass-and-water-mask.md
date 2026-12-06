# OIT 子通道与水遮罩

> 证据：26.4-snapshot-7 / 26.4-snapshot-8 客户端 JAR 的 `assets/minecraft/shaders/`；`refer/diff/102.0-103.0.patch` 的 `RenderPassLayouts.java`（:3412）、`BindGroupLayouts.java`（:2826）、`RenderPipelines.java`（:4608）、`OitStage.java`（:4592）、`OitRenderPassProvider.java`（:4481，整文件删除）、`LevelRenderer.java`（:2921）、`RenderTypes.java`、`LevelTargetBundle.java`、`FeatureRenderDispatcher.java`。26.4 源码 `/d/Code/jsucraft/MC`（git `ad229544e`）。

## 1. OIT 通道结构

102.0 是三个独立渲染通道，各自一份布局：

| 布局 | 附件 |
|------|------|
| `OIT_DEPTH_BOUNDS` | `RGBA32_FLOAT` + `D32_FLOAT` |
| `OIT_TRANSMITTANCE` | `RGBA16_FLOAT` ×2 + `D32_FLOAT` |
| `OIT_ACCUMULATE` | `RGBA16_FLOAT` + `D32_FLOAT` |

`OitStage.subpass()` 返回 `RenderPassLayouts.<布局>.subpass(0)`。

103.0 合成单个渲染通道 `OIT`，五个子通道按顺序共享附件：

| 子通道 | 输入附件 | 颜色附件 | 深度附件 |
|--------|----------|----------|----------|
| Depth Bounds | — | depthBounds（`RGBA32_FLOAT`） | mainDepth（`D32_FLOAT`） |
| Depth Bounds Cull | depthBounds | depthBoundsCull（`RGBA32_FLOAT`） | mainDepth |
| Transmittance | depthBoundsCull | transmittance（`RGBA16_FLOAT` ×2） | mainDepth |
| Accumulate | depthBoundsCull、null、transmittance ×2 | accumulate（`RGBA16_FLOAT`） | mainDepth |
| Composite | depthBoundsCull、accumulate、transmittance ×2 | mainColor（`RGBA8_UNORM`） | mainDepth |

`RenderPassLayouts` 的静态块在 :3412 起的补丁里逐字定义了这些附件与子通道，并导出 `OIT_DEPTH_BOUNDS_SUBPASS`、`OIT_DEPTH_BOUNDS_CULL_SUBPASS`、`OIT_TRANSMITTANCE_SUBPASS`、`OIT_ACCUMULATE_SUBPASS`、`OIT_COMPOSITE_SUBPASS`。`OitRenderPassProvider`（106 行）整文件删除，通道构建移入 `LevelRenderer`。

## 2. uniform 的类型与名字

| 着色器名 | 102.0 | 103.0 | 输入附件索引 |
|----------|-------|-------|--------------|
| `DepthBoundsSampler` | `sampler2D` | `subpassInput` | 0 |
| `AccumulateSampler` | `Sampler0`（`sampler2D`） | `subpassInput` | 1 |
| `Bins0` | `sampler2D` | `subpassInput` | 2 |
| `Bins1` | `sampler2D` | `subpassInput` | 3 |
| `Bins2` | `sampler2D` | `subpassInput` | 4 |
| `Bins3` | `sampler2D` | `subpassInput` | 5 |

`BindGroupLayouts` 同步：`DEPTH_BOUNDS_SAMPLER` 改为 `INPUT_ATTACHMENT`；`OIT_COEFFS_DEPTH_BOUNDS_SAMPLER` 与 `ACCUMULATE_OIT_COEFFS_DEPTH_BOUNDS_SAMPLER` 的成员全部是输入附件；`SAMPLER0_OIT_COEFFS_DEPTH_BOUNDS_SAMPLER` 与 `SAMPLER0_SAMPLER2_OIT_COEFFS_DEPTH_BOUNDS_SAMPLER` 删除。

## 3. 四个 OIT 着色器的精确变化

### 3.1 `include/oit_sample.glsl`（79 行不变）

- uniform 声明改为 `layout (input_attachment_index = N) uniform subpassInput ...`（N 见上表）。
- `float sampleTransmittance(ivec2 pos, float depth, float currentTransmittance)` → `float sampleTransmittance(float depth, float currentTransmittance)`。
- 函数体里 `texelFetch(BinsN, pos, 0)` → `subpassLoad(BinsN)`。
- 尾部调用 `sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(deviceDepth), transmittance)` → `sampleTransmittance(normalizeDepth(deviceDepth), transmittance)`。

### 3.2 `include/oit_depth_sample.glsl`（31 行不变）

- `uniform sampler2D DepthBoundsSampler;` → `layout (input_attachment_index = 0) uniform subpassInput DepthBoundsSampler;`。
- `normalizeDepth` 内 `vec4 depthBoundsSample = texelFetch(DepthBoundsSampler, ivec2(gl_FragCoord.xy), 0);` → `... = subpassLoad(DepthBoundsSampler);`。
- `normalizeDepth` 的分段精度算法本身在 103.0 没有变化。

### 3.3 `core/oit_composite.fsh`（33 → 32 行）

```
-uniform sampler2D Sampler0;
-uniform sampler2D DepthBoundsSampler;
+layout (input_attachment_index = 0) uniform subpassInput DepthBoundsSampler;
+layout (input_attachment_index = 1) uniform subpassInput AccumulateSampler;
...
-    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);
-    vec4 accumulatedColor = texelFetch(Sampler0, pixelCoords, 0);
+    vec4 accumulatedColor = subpassLoad(AccumulateSampler);
-    float sampledTransmittance = sampleTransmittance(pixelCoords, 100000.0f, 1.0);
+    float sampledTransmittance = sampleTransmittance(100000.0f, 1.0);
...
-    float closestBoundDeviceDepth = texelFetch(DepthBoundsSampler, pixelCoords, 0).b;
+    float closestBoundDeviceDepth = subpassLoad(DepthBoundsSampler).b;
```

`Sampler0` 这个名字被 `AccumulateSampler` 取代（管线绑定也由 `SAMPLER0_OIT_COEFFS_DEPTH_BOUNDS_SAMPLER` 改为 `ACCUMULATE_OIT_COEFFS_DEPTH_BOUNDS_SAMPLER`）。

### 3.4 `core/oit_depth_bounds_cull.fsh`（25 → 24 行）

```
-uniform sampler2D DepthBoundsSampler;
+layout (input_attachment_index = 0) uniform subpassInput DepthBoundsSampler;
...
-    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);
-    vec4 depthBounds = texelFetch(DepthBoundsSampler, pixelCoords, 0);
+    vec4 depthBounds = subpassLoad(DepthBoundsSampler);
```

### 3.5 波及面

`include/oit.glsl` 在 103.0 未变化，但它在 `#ifdef OIT` 里包含 `oit_sample.glsl`（composite 分支）、`oit_depth_sample.glsl`（transmittance/accumulate 分支）与 `oit_depth_bounds.glsl`（depth bounds 分支，103.0 未变）。`oit.glsl` 被 15 个 core 程序包含：`blit_clouds.fsh`、`block.fsh`、`entity.fsh`、`item.fsh`、`oit_composite.fsh`、`particle.fsh`、`position_color.fsh`、`rendertype_beacon_beam.fsh`、`rendertype_crumbling.fsh`、`rendertype_entity_shadow.fsh`、`rendertype_lightning.fsh`、`rendertype_lines.fsh`、`terrain.fsh`、`text.fsh`、`world_border.fsh`。

## 4. 水遮罩

### 4.1 102.0

- `RenderTypes.waterMask()` 按 `useImprovedTransparency()` 返回 `OIT_WATER_MASK` 或 `WATER_MASK`，两条动态管线都来自 `RenderPipelines.waterMask(WaterMaskParameters)`：非 OIT 用 `COLOR_DEPTH` 布局 + `BlendFunction.TRANSLUCENT`，OIT 用 `DEPTH_ONLY`。
- `core/rendertype_water_mask.fsh`（10 行）：包含 `dynamictransforms.glsl`，`layout(location = 0) out vec4 fragColor; fragColor = ColorModulator;`。
- `core/blit_depth.fsh` 存在，`BLIT_DEPTH` 管线用 `IN_SAMPLER` + `DEPTH_ONLY`。

### 4.2 103.0

- `RenderTypes` 只剩一个 `WATER_MASK`（`RenderPipelines.WATER_MASK` 静态管线），`waterMask()` 不再看 improved transparency。
- `RenderPipelines.WATER_MASK`：顶点与片元都用 `core/rendertype_water_mask`，`withVertexBinding(0, DefaultVertexFormat.POSITION)`，`QUADS`，`DepthStencilState.DEFAULT`，颜色目标 `new ColorTargetState(BlendFunction.MAX)`，布局 `RenderPassLayouts.WATER_MASK = RenderPassLayout.simple("Water Mask", GpuFormat.R32_FLOAT)`。
- `core/rendertype_water_mask.fsh`（8 行）：`layout(location = 0) out float fragColor; fragColor = gl_FragCoord.z;`（删掉了 `dynamictransforms.glsl` 包含）。
- `LevelTargetBundle` 的 `oitTerrainWithWaterPatchDepth` 改为 `waterMask`；`LevelRenderer` 为它创建内部目标、在 terrain 之前渲染，并给 terrain 绑定 `WaterMaskSampler`（最近邻采样）。
- `core/terrain.fsh` 新增（只对 `supportsOit()` 的半透明变体定义）：

```
#ifdef CHECK_WATER_MASK
uniform sampler2D WaterMaskSampler;
...
    float waterMaskDepth = texelFetch(WaterMaskSampler, ivec2(gl_FragCoord.xy), 0).r;
    if (gl_FragCoord.z <= waterMaskDepth) {
        discard;
    }
#endif
```

103.0 使用反向 Z（深度比较是 `GREATER_THAN_OR_EQUAL`），`gl_FragCoord.z` 越小越远，所以 `<=` 表示「比水更远就丢弃」，让水面之后的 terrain 不写进半透明通道。
- `core/blit_depth.fsh` 删除，`BLIT_DEPTH` 管线删除；新增 `core/blit_depth_bounds.fsh`，`BLIT_DEPTH_BOUNDS` 的片元从 `core/blit_screen` 改为 `core/blit_depth_bounds`（顶点仍是 `core/screentriangle`），绑定从 `IN_SAMPLER` 改为 `DEPTH_BOUNDS_SAMPLER`（输入附件）。
- `FeatureRenderDispatcher` 删除了 `this.executePhase(collection.waterMask, context, renderPass);` 一行。

## 5. 失败模式

1. **OIT 管线是必需的**：`OIT_COMPOSITE`、`OIT_DEPTH_BOUNDS_CULL`、`BLIT_DEPTH_BOUNDS` 都经 `RenderPipelines.precompiled` 注册，编译失败同样触发 `ShaderManager` 的 `RuntimeException`（26.4 源码 `src/net/minecraft/client/renderer/ShaderManager.java:211`），整个资源重载失败。
2. **旧 OIT include 覆写**：`sampler2D` + `texelFetch` 与 `subpassInput` + `subpassLoad` 不兼容；`sampleTransmittance` 三参变两参，旧调用直接编译失败。
3. **旧 `oit_composite.fsh` 覆写**：`Sampler0` 在新管线里不再是 `COMBINED_IMAGE_SAMPLER`（改为 `AccumulateSampler` 输入附件），`texelFetch` 与三参 `sampleTransmittance` 都失败。
4. **旧 `rendertype_water_mask.fsh` 覆写**：输出 `vec4` 对 `R32_FLOAT` 目标，是否被 ShaderC/管线拒绝未知；即使链接成功，写进去的是颜色而不是深度，terrain 会拿颜色当深度比较，半透明地形的可见性被随机化（最坏是整片消失）。语义上没有等价映射。
5. **旧 `blit_depth.fsh` 覆写**：103.0 没有任何管线引用 `core/blit_depth`，是死文件。

## 6. 迁移判定

| 文件 | 条件 | 处置 |
|------|------|------|
| `core/oit_composite.fsh` / `core/oit_depth_bounds_cull.fsh` / `include/oit_sample.glsl` / `include/oit_depth_sample.glsl` | 内容与 102.0 原版逐字相同 | 删除（恢复 103.0 原版，等价） |
| 同上 | 作者有修改，但 uniform 声明、`texelFetch` 调用与 `sampleTransmittance` 调用都匹配已知模式 | 原位改写：`sampler2D X` → `layout (input_attachment_index = N) uniform subpassInput X`；`texelFetch(X, <任意表达式>, 0)` → `subpassLoad(X)`；`sampleTransmittance(ivec2(gl_FragCoord.xy), a, b)` → `sampleTransmittance(a, b)` |
| 同上 | 出现未知 uniform、未知参数形式的 `texelFetch`/`sampleTransmittance`、或自定义 `normalizeDepth` 签名 | 删除并告警（OIT 失败会中止重载） |
| `core/rendertype_water_mask.fsh` | 内容与 102.0 原版逐字相同 | 删除（原版新语义接管） |
| `core/rendertype_water_mask.fsh` | 有作者修改 | 删除并告警：颜色到深度的映射不可推导 |
| `core/blit_depth.fsh` | 任意 | 删除（无消费者） |
| `core/blit_depth_bounds.fsh` | 任意 | 不动（原版新增，红线 12） |
| `core/terrain.fsh` | 有作者修改、缺 `CHECK_WATER_MASK` 块 | 不改，保留并提示：只是缺少水遮罩剔除，不会失败 |
| 自定义命名空间 | 任意 | 不读、不改、不告警 |
| `shaders/program/**` | 任意 | 不动：`program/*.json` 的 `blend` 仍由 `EffectInstance` 解析，与 core 分属不同链路 |

顺序：先改 include（`oit_sample`、`oit_depth_sample`），再改引用它们的 core 文件；最后统一做一次「旧 arity / 旧类型残留」自检（剥注释后扫描 `texelFetch(DepthBoundsSampler`、`texelFetch(Bins`、三参 `sampleTransmittance`），仍有残留就删除该文件并告警。这与 92.0 的 `Shader92Upgrades.verifyOitContract` 思路相同。

## 7. 测试清单（`ModernFormat103UpgradeTest`）

1. `migratesTheWholeOitClosureToSubpassInputs`
2. `deletesOitIncludeThatCannotBeRewritten`
3. `deletesCompositeThatStillFetchesSampler0`
4. `dropsThePixelCoordinateArgumentFromSampleTransmittance`
5. `deletesLegacyWaterMaskFragmentStage`
6. `keepsEditedTerrainFragmentStageWithAHint`
7. `deletesBlitDepthOverride`
8. `leavesProgramDirectoryBlendAlone`
9. `leavesCustomNamespaceShadersAlone`
10. `leavesPackUntouchedWithoutShaderOverrides`
