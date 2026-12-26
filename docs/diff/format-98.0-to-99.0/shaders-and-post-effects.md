# 着色器与后处理：98.0 → 99.0

本节点资源包可见的变化全部集中在 `assets/minecraft/shaders/` 与 `assets/minecraft/post_effect/`。证据来自 `refer/diff/98.0-99.0.patch` 的 Java 侧改动，以及两个客户端 JAR 的逐文件比对（`build/stage/vrp99/assets-diff.json`）。

## 1. 变化总览

| 文件 | 98.0（26.4-snapshot-1） | 99.0（26.4-snapshot-2） |
|------|------------------------|------------------------|
| `shaders/core/screenquad.vsh` | 存在，全屏四边形，`z = 0` | **删除** |
| `shaders/core/screentriangle.vsh` | 不存在 | **新增**，全屏三角形，按深度约定取 `z = 0.0` 或 `-1.0` |
| `shaders/include/fullscreen_triangle.glsl` | 不存在 | **新增** |
| `shaders/core/sky_occluder.vsh/.fsh` | 不存在 | **新增** |
| `shaders/core/blit_clouds.fsh` | 不存在 | **新增** |
| `shaders/core/clouds.fsh` | 含 OIT 分支 | 移除 OIT |
| `shaders/core/terrain.fsh` | 旧雾算法 | 新增 `IMPROVED_FOG` 背景采样 |
| `shaders/include/oit.glsl` | `addTransmittance(1.0 - alpha)` | `addTransmittance(1.0 - alpha, deviceDepth)` |
| `shaders/include/oit_add_transmittance.glsl` | 1 参定义 | 2 参定义 |
| `shaders/include/oit_sample.glsl` | 1 参 `sampleColorForAccumulation` | 2 参定义 + 1 参重载 |
| `post_effect/{blur,creeper,entity_outline,invert,spider}.json` | `vertex_shader: minecraft:core/screenquad` | `vertex_shader: minecraft:core/screentriangle` |

后处理 JSON 中一共 19 处引用改名：`blur` 6、`creeper` 2、`entity_outline` 4、`invert` 2、`spider` 5。`transparency.json` 在两版都不引用 `screenquad`，没有变化。

## 2. `screenquad` → `screentriangle`

98.0 的 `core/screenquad.vsh` 全文：

```glsl
#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) out vec2 texCoord;

void main() {
    vec2 uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    vec4 pos = vec4(uv * vec2(2, 2) + vec2(-1, -1), 0, 1);

    gl_Position = pos;
    texCoord = uv;
}
```

99.0 的 `core/screentriangle.vsh` 全文：

```glsl
#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fullscreen_triangle.glsl>

layout(location = 0) out vec2 texCoord;

void main() {
    vec2 position = fullscreen_triangle_position();
    #ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    float z = 0.0;
    #else
    float z = -1.0;
    #endif
    gl_Position = vec4(position, z, 1.0);
    texCoord = position * 0.5 + 0.5;
}
```

- 两者都只依赖 `gl_VertexIndex`，不读取顶点属性；后处理 pass 的顶点格式仍是空格式。
- `texCoord` 等价：旧版 `uv` 与新版 `position * 0.5 + 0.5` 对同一个 `gl_VertexIndex` 给出相同值。
- 唯一实质差异是深度：旧版固定 `z = 0`；新版在 `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE` 定义时取 `0.0`，否则取 `-1.0`（OpenGL 的远平面）。后处理 pass 不做深度测试时两者等价。
- 官方说明（`docs/research/resource-pack-versions/06.md:31-33`）：「将 `screenquad.vsh` 重命名为 `screentriangle.vsh`，该着色器在之前已改为表示一个三角形，此次重命名仅为与其实际功能匹配。」

`RenderPipelines` 中所有 `withVertexShader("core/screenquad")` 都改成了 `"core/screentriangle"`（补丁 `:5460-5547`），99.0 的 `RenderPipelines.class` 常量池里只剩 `core/screentriangle`。

## 3. `fullscreen_triangle.glsl`

```glsl
vec2 fullscreen_triangle_position() {
    return vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2) * 2.0 - 1.0;
}
```

这是新 include，供 `screentriangle.vsh` 与 `sky_occluder.vsh` 共用。

## 4. `sky_occluder`

新增 `core/sky_occluder.vsh` 与 `core/sky_occluder.fsh`，以及管线 `pipeline/sky_occluder`、`sky_occluder_with_depth_attachment`（补丁 `:5157-5158`、`:5381-5384`）与 bind group `SkyOccluderInfo`（`:4194`，类型 `UNIFORM_BUFFER`）。

`sky_occluder.vsh`：

```glsl
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:fullscreen_triangle.glsl>

layout(location = 0) out vec3 viewDirection;

const float NEAR_PLANE_DEPTH = 1.0;
const float FAR_PLANE_DEPTH = 0.0;

vec3 unproject(mat4 inverseProjection, vec4 position) {
    vec4 unprojected = inverseProjection * position;
    return unprojected.xyz / unprojected.w;
}

void main() {
    vec2 position = fullscreen_triangle_position();

    gl_Position = vec4(position, NEAR_PLANE_DEPTH, 1.0);

    mat4 inverseProjection = inverse(ProjMat);
    // Sample at 2 depths and get a difference to get rid of the translation component of the projection matrix caused by view bobbing.
    viewDirection = unproject(inverseProjection, vec4(position, FAR_PLANE_DEPTH, 1.0)) - unproject(inverseProjection, vec4(position, NEAR_PLANE_DEPTH, 1.0));
}
```

`sky_occluder.fsh`：

```glsl
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

layout(std140) uniform SkyOccluderInfo {
    float OcclusionStartAngle;
    float OcclusionEndAngle;
};

layout(location = 0) in vec3 viewDirection;

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 worldDirection = normalize(transpose(mat3(ModelViewMat)) * viewDirection);
    float fragmentAngle = degrees(asin(clamp(worldDirection.y, -1.0, 1.0)));
    float alpha = smoothstep(OcclusionStartAngle, OcclusionEndAngle, fragmentAngle);
    fragColor = vec4(ColorModulator.rgb, alpha);
}
```

## 5. `blit_clouds`

新增 `core/blit_clouds.fsh` 与 OIT 管线 `blit_clouds`（补丁 `:5135-5136`、`:5524`），bind group 为 `InSampler` + `InDepthSampler`（`BindGroupLayouts.IN_SAMPLER_IN_DEPTH_SAMPLER`）。

```glsl
#include <minecraft:oit.glsl>

uniform sampler2D InSampler;
uniform sampler2D InDepthSampler;

layout(location = 0) in vec2 texCoord;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color, float deviceDepth) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color, deviceDepth);
    #endif
    return color;
}

void main() {
    ivec2 pixelCoords = ivec2(gl_FragCoord.xy);
    vec4 color = texelFetch(InSampler, pixelCoords, 0);
    if (color.a <= 0.0) {
        discard;
    }

    color.rgb /= color.a;

    float cloudDepth = texelFetch(InDepthSampler, pixelCoords, 0).r;
    gl_FragDepth = cloudDepth;

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(cloudDepth, color.a);
    #else
    fragColor = calculateFinalColor(color, cloudDepth);
    #endif
}
```

它正是 `sampleColorForAccumulation` 2 参版本的第一个原版调用者，这也是旧包覆写 `oit_sample.glsl` 会破坏原版编译的原因（§8）。

## 6. `clouds.fsh` 移除 OIT

```diff
-#include <minecraft:oit.glsl>
 ...
-#ifndef OIT_ALPHA_ONLY
 layout(location = 0) out vec4 fragColor;
-#endif
-
-vec4 calculateFinalColor(vec4 color) {
-    #ifdef OIT_ACCUMULATE
-    color = sampleColorForAccumulation(color);
-    #endif
-    return color;
-}
 
 void main() {
     vec4 color = vertexColor;
-    #ifndef OIT_DEPTH_BOUNDS
     color.a *= 1.0f - linear_fog_value(vertexDistance, 0, FogCloudsEnd);
-    #endif
-
-    #ifdef OIT_ALPHA_ONLY
-    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
-    #else
-    fragColor = calculateFinalColor(color);
-    #endif
+    fragColor = color;
 }
```

云的 OIT 由新的 `blit_clouds` pass 接管（`CloudRenderer` 与 `LevelTargetBundle` 的 `sky`/`clouds` 目标，见 [java-and-render-refactors.md](java-and-render-refactors.md)）。

## 7. `terrain.fsh` 的 `IMPROVED_FOG`

```diff
 uniform sampler2D Sampler0;
+#ifdef IMPROVED_FOG
+uniform sampler2D SkySampler;
+uniform sampler2D CloudsSampler;
+uniform sampler2D CloudsDepthSampler;
+#endif
 ...
+const float ENVIRONMENTAL_BACKGROUND_BLEND_START = 0.9;
+
+#ifdef IMPROVED_FOG
+vec3 sampleBackgroundColor(ivec2 pixelCoords) {
+    vec3 skyColor = texelFetch(SkySampler, pixelCoords, 0).rgb;
+    vec4 cloudColor = texelFetch(CloudsSampler, pixelCoords, 0);
+    float cloudDepth = texelFetch(CloudsDepthSampler, pixelCoords, 0).r;
+    float cloudsBehind = step(cloudDepth, gl_FragCoord.z);
+    return mix(skyColor, cloudColor.rgb / (cloudColor.a > 0.0 ? cloudColor.a : 1.0), cloudColor.a * cloudsBehind);
+}
+#endif
+
+#ifndef OIT_ALPHA_ONLY
 vec4 calculateFinalColor(vec4 color) {
+    float environmentalValue = linear_fog_value(sphericalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd);
+    float renderDistanceValue = linear_fog_value(cylindricalVertexDistance, FogRenderDistanceStart, FogRenderDistanceEnd);
+    float environmentalBackgroundValue = smoothstep(ENVIRONMENTAL_BACKGROUND_BLEND_START, 1.0, environmentalValue);
+    float fogValue = max(environmentalValue, renderDistanceValue);
+    float backgroundFogValue = max(environmentalBackgroundValue, renderDistanceValue);
+    if (backgroundFogValue > 0.0 || chunkVisibility < 1.0) {
+        ...
+    } else {
+        color.rgb = mix(color.rgb, FogColor.rgb, fogValue);
+    }
     #ifdef OIT_ACCUMULATE
     color = sampleColorForAccumulation(color);
-    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
-    #else
-    vec4 fogColor = FogColor;
     #endif
-    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
+    return color;
 }
+#endif
 
 void main() {
     vec4 color = ... * vertexColor;
-    #ifndef OIT_ALPHA_ONLY
-    color = mix(FogColor * vec4(1, 1, 1, color.a), color, chunkVisibility);
-    #endif
     #ifdef ALPHA_CUTOUT
```

`IMPROVED_FOG` 是 `RenderPipelines` 新增的着色器宏（补丁 `:5086-5088` 的 `IMPROVED_FOG_SNIPPET`）。所有新增 uniform 都包在 `#ifdef IMPROVED_FOG` 内，旧包覆写不声明它们也不会被使用。

## 8. OIT include 的深度参数化

`oit.glsl`：

```diff
-    addTransmittance(1.0 - alpha);
+    addTransmittance(1.0 - alpha, deviceDepth);
```

`oit_add_transmittance.glsl`：

```diff
-void addTransmittance(float transmittance) {
+void addTransmittance(float transmittance, float deviceDepth) {
 ...
-    float depthBinIndexF = normalizeDepth(gl_FragCoord.z) * float(OIT_NUMBER_OF_DEPTH_BINS - 1);
+    float depthBinIndexF = normalizeDepth(deviceDepth) * float(OIT_NUMBER_OF_DEPTH_BINS - 1);
 ...
     #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE
-    gl_FragDepth = gl_FragCoord.z;
+    gl_FragDepth = deviceDepth;
     #endif
 }```

`oit_sample.glsl`：

```diff
-vec4 sampleColorForAccumulation(vec4 color) {
+vec4 sampleColorForAccumulation(vec4 color, float deviceDepth) {
 ...
-    gl_FragDepth = gl_FragCoord.z;
+    gl_FragDepth = deviceDepth;
-    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), transmittance);
+    float sampledTransmittance = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(deviceDepth), transmittance);
     return vec4(color.rgb * color.a, accumAlpha) * sampledTransmittance;
 }
+
+vec4 sampleColorForAccumulation(vec4 color) {
+    return sampleColorForAccumulation(color, gl_FragCoord.z);
+}
```

98.0 的原版着色器中，`addTransmittance` 的调用点只有 `oit.glsl:30`（加定义本身）；`sampleColorForAccumulation` 的 1 参调用点在 14 个 `core/*.fsh`（`block`、`clouds`、`entity`、`item`、`particle`、`position_color`、`rendertype_beacon_beam`、`rendertype_crumbling`、`rendertype_entity_shadow`、`rendertype_lightning`、`rendertype_lines`、`terrain`、`text`、`world_border`）与 `oit_sample.glsl` 自身。

## 9. 旧包后果与失败方式

- **后处理引用 `minecraft:core/screenquad` 但包内没有该文件**：99.0 的 `ShaderManager` 按扩展名加载 `shaders/**`，id 由路径推导；没有 `shaders/core/screenquad.vsh` 时该 id 不存在，后处理链解析失败，整条链被禁用并记录错误。
- **包内自带 `shaders/core/screenquad.vsh`**：该文件仍会被加载为 `minecraft:core/screenquad`（`ShaderManager.shaderTypeByLocation` 只看扩展名，补丁 `:195-206`），引用照常解析，旧着色器继续生效。
- **包内覆写 `oit.glsl`（98.0 版本）**：其中的 `addTransmittance(1.0 - alpha)` 在 99.0 只有 2 参定义 → 编译失败。
- **包内覆写 `oit_add_transmittance.glsl`（98.0 版本）**：原版 `oit.glsl` 用 2 参调用 1 参定义 → 编译失败。
- **包内覆写 `oit_sample.glsl`（98.0 版本）**：原版 `blit_clouds.fsh` 用 2 参调用，旧文件只有 1 参 → 编译失败。
- **包内着色器直接调用 `addTransmittance(x)`**：1 参 → 编译失败。
- **包内覆写 `clouds.fsh`（含 OIT）**：仍能编译（1 参重载存在），只是 OIT 分支在云的新管线上不再有意义。
- **包内覆写 `terrain.fsh`（旧版）**：仍能编译；新版 `IMPROVED_FOG` 的 uniform 不会被声明，也不会被使用。

## 10. 迁移规则（已实现）

实现位于 `core/src/main/java/top/syshub/viarp/convert/modern/Shader99Upgrades.java`，由 `ModernPackUpgrades` 的 99.0 分支调用；以下规则均已落地。

1. 所有命名空间的 `post_effect/*.json`：`vertex_shader` 为 `minecraft:core/screenquad` 时，
   - 包内存在 `assets/minecraft/shaders/core/screenquad.vsh` → 保持原样（作者的着色器仍是该 id 的提供者）；
   - 否则改写为 `minecraft:core/screentriangle`。
2. 包内 `assets/minecraft/shaders/core/screenquad.vsh`：若没有任何后处理 JSON 引用 `minecraft:core/screenquad`，删除并告警（原版已改名为 `screentriangle`）。
3. 所有命名空间的着色器文件：
   - 1 参 `addTransmittance(<expr>)` → `addTransmittance(<expr>, gl_FragCoord.z)`（与 98.0 的旧实现逐字等价：旧函数内部就是 `gl_FragCoord.z`）。
   - 覆写的 `include/oit_add_transmittance.glsl` 仍是 1 参定义 → 增加 `float deviceDepth` 参数，函数体内的 `gl_FragCoord.z` 改为 `deviceDepth`。
   - 覆写的 `include/oit_sample.glsl` 只有 1 参 `sampleColorForAccumulation` → 改为 2 参（内部 `gl_FragCoord.z` 改为 `deviceDepth`），并追加 1 参重载。
   - 无法识别的写法保留并告警。
4. `clouds.fsh`、`terrain.fsh` 的覆写不迁移。

## 11. 边界情况

- 后处理引用 `screenquad` 且包内同时自带该文件：不迁移（保留作者自定义）；若作者文件与 98.0 原版逐字节相同，可以只在作者文件没有被引用时才删除。
- 包内 `screenquad.vsh` 同时被自定义后处理与自定义管线引用：只按 JSON 文本引用统计，无法证明运行时不会被别处使用 → 保留并告警。
- `oit_add_transmittance.glsl` 已被作者改过（例如改了分箱算法）：只改签名与 `gl_FragCoord.z`，其余保持。
- `oit_sample.glsl` 已被作者改过：只改 1 参定义的签名并补重载；若文件里已经有 2 参版本，跳过。
- 其他命名空间：`addTransmittance` 调用照样改写；只对 `minecraft` 命名空间的原版 include 路径做主迁移。

## 12. 测试清单（`ModernFormat99UpgradeTest`，已通过）

- `rewritesScreenquadReferencesWhenTheOverrideIsMissing`：后处理引用 `screenquad` 且无自带文件 → 改写为 `screentriangle`。
- `keepsScreenquadReferencesWhenThePackProvidesTheStage`：后处理引用且自带 `screenquad.vsh` → 两处都不动。
- `removesTheScreenquadOverrideWhenNothingReferencesIt`：自带 `screenquad.vsh` 但无引用 → 删除并告警。
- `addsTheDepthArgumentToTransmittanceCalls`：`addTransmittance(x)` → `addTransmittance(x, gl_FragCoord.z)`。
- `keepsAuthorDefinedTransmittanceOverloads`：作者自定义的 1 参定义与其调用不动。
- `migratesTheTransmittanceInclude`：覆写 `oit_add_transmittance.glsl` 的 1 参定义 → 2 参且内部替换。
- `migratesTheSampleIncludeAndKeepsTheOverloadInsideTheGuard`：覆写 `oit_sample.glsl` 的 1 参定义 → 2 参 + 重载（留在同一个 `#ifdef` 内）。
- `rewritesCallsInOtherNamespaces`：其他命名空间的调用同样改写。
- `keepsAlreadyAdaptedIncludes`：已是 2 参的文件不再变化。
- `isIdempotent`：第二次升级不再变化。

## 13. 红线判定

- 新增的 `blit_clouds`、`sky_occluder`、`fullscreen_triangle`：新内容，不处理（红线 12）。
- `screenquad.vsh` 的删除与引用改名：旧包既有引用，属于「挪」；目标已存在时保留作者文件、删旧引用（红线 13）。
- OIT 参数：既有内容的接口变化，必须等价迁移（红线 13「改」）。
- `clouds.fsh`、`terrain.fsh`：原版实现变化，旧覆写仍可编译，不强制迁移。
- 告警只在确实无法等价改写时出现（红线 15）。
