# 59 → 60 雾 API 重写逐条对照

本文件是 [format-59-to-60](README.md) 的子文档，记录 `shaders/include/fog.glsl` 在 25w18a → 25w19a 的完整形变，以及 36 个 `core` 着色器受影响的方式。

## 1. Fog UBO 的字段变化

| 字段 | 25w18a | 25w19a | 说明 |
| --- | --- | --- | --- |
| `FogColor` | vec4 | vec4 | 不变 |
| `FogShape` | **int** | — | 整型形状枚举被删 |
| `FogStart` | float | — | 拆成环境雾与渲染距离两组 |
| `FogEnd` | float | — | 同上 |
| `FogEnvironmentalStart` | — | float | 新增 |
| `FogEnvironmentalEnd` | — | float | 新增 |
| `FogRenderDistanceStart` | — | float | 新增 |
| `FogRenderDistanceEnd` | — | float | 新增 |
| `FogSkyEnd` | float | float | 不变 |
| `FogCloudsEnd` | float | float | 不变 |

同时删除两个全局常量：`const int FOG_SHAPE_SPHERE = 0;` 与 `const int FOG_SHAPE_CYLINDER = 1;`。

## 2. 函数对照

| 25w18a | 25w19a | 关系 |
| --- | --- | --- |
| `float linear_fog_fade(float vertexDistance, float fogStart, float fogEnd)` | `float linear_fog_value(float vertexDistance, float fogStart, float fogEnd)` | 纯改名，语义不变（返回 0..1） |
| `vec4 linear_fog(vec4 inColor, float vertexDistance, float fogStart, float fogEnd, vec4 fogColor)` | `vec4 apply_fog(vec4 inColor, float sphericalVertexDistance, float cylindricalVertexDistance, float fogEnvironmentalStart, float fogEnvironmentalEnd, float fogRenderDistanceStart, float fogRenderDistanceEnd, vec4 fogColor)` | **签名完全改写**：单距离 → 双距离，两组起止 → 四参数 |
| `float fog_distance(vec3 pos, int shape)` | `float fog_spherical_distance(vec3 pos)` / `float fog_cylindrical_distance(vec3 pos)` | 一个带形状参数的函数拆成两个专用函数 |
| — | `float total_fog_value(float spherical, float cylindrical, float envStart, float envEnd, float renderStart, float renderEnd)` | 新增，`max(linear_fog_value(spherical,…), linear_fog_value(cylindrical,…))` |

**`linear_fog`、`linear_fog_fade`、`fog_distance` 三个旧符号在 25w19a 完全不存在。** 这是本边界与 56→57 的关键差别：56→57 只是把 uniform 搬进 UBO，`linear_fog` 等函数一字未改；59→60 是函数层面的替换。

## 3. 36 个 core 着色器的改写模式

### 3.1 标准模式（绝大多数）

顶点着色器：

- `out float vertexDistance;` → `out float sphericalVertexDistance; out float cylindricalVertexDistance;`
- `vertexDistance = fog_distance(Position, FogShape);` → 两行：`sphericalVertexDistance = fog_spherical_distance(Position);` 与 `cylindricalVertexDistance = fog_cylindrical_distance(Position);`

片元着色器：

- `in float vertexDistance;` → 两个 in 变量
- `fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);` → `fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);`

部分文件（`terrain.vsh` 及若干 `rendertype_*`）先把位置读进局部变量 `pos` 再传，改写后形如 `fog_spherical_distance(pos)`。

### 3.2 四个特例

| 文件 | 25w18a | 25w19a | 备注 |
| --- | --- | --- | --- |
| `rendertype_clouds.fsh` | `color.a *= linear_fog_fade(vertexDistance, 0, FogCloudsEnd);` | `color.a *= 1.0f - linear_fog_value(vertexDistance, 0, FogCloudsEnd);` | **仍用单 `vertexDistance`**，未拆双距离 |
| `rendertype_clouds.vsh` | `vertexDistance = fog_distance(pos, FogShape);` | `vertexDistance = fog_spherical_distance(pos);` | 同上，只取球面距离 |
| `glint.fsh` | `float fade = linear_fog_fade(vertexDistance, FogStart, FogEnd) * GlintAlpha;` | `float fade = (1.0f - total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd)) * GlintAlpha;` | 唯一使用 `total_fog_value` 的 |
| `sky.fsh` | `fragColor = linear_fog(ColorModulator, vertexDistance, 0.0, FogSkyEnd, FogColor);` | `fragColor = apply_fog(ColorModulator, sphericalVertexDistance, cylindricalVertexDistance, 0.0, FogSkyEnd, FogSkyEnd, FogSkyEnd, FogColor);` | 环境雾与渲染距离两组都填 `FogSkyEnd` |
| `rendertype_lines.fsh` / `rendertype_leash.fsh` / `rendertype_lightning.fsh` | 单 `vertexDistance` | 两个参数都传 `fragmentDistance` 同值 | 线条类无球面/柱面区分 |
| `rendertype_beacon_beam.fsh` | 直接对 vec3 调 `linear_fog` | 先构造 `vec4(color, 1.0)` 再 `apply_fog` | 类型适配 |
| `rendertype_text*.fsh` | `vertexColor * ColorModulator * linear_fog_fade(…)` | `vertexColor * ColorModulator * (1.0f - total_fog_value(…))` | 与 glint 同型 |

## 4. 对旧包覆写的三类后果

| 覆写内容 | 25w19a 的结局 | 用户可见表现 |
| --- | --- | --- |
| `include/fog.glsl`（旧内容） | 原版 core 着色器引用 `apply_fog`/`fog_spherical_distance` 找不到声明 ⇒ 编译失败 ⇒ pipeline 换 invalid 哨兵 | 对应 RenderType 整类不渲染（地形/实体/天空等按覆写范围缺失） |
| `core/*.vsh|fsh` 中的 35 个雾相关文件（旧雾调用） | 这类文件**全部靠 `#moj_import <minecraft:fog.glsl>` 拿函数与字段**（25w18a 实测 35/35，自己一条 fog uniform 都不声明），展开的是 60 的新 include ⇒ `linear_fog`/`linear_fog_fade`/`fog_distance`/`FogShape`/`FogStart`/`FogEnd` 全部未定义 ⇒ **编译失败 ⇒ pipeline 换 invalid 哨兵** | 对应 RenderType 整类不渲染，不崩、不弹窗，只有日志 |
| `core/panorama.fsh`（`sampler2D`） | 新顶点格式 `DefaultVertexFormat.POSITION` 只提供 `Position`，旧 `in vec2 texCoord0` 无来源；且 sampler 类型与立方体贴图不匹配 | 全景画面缺失或全黑 |

## 5. 为什么机械替换无法救

乍看 `linear_fog(c, d, s, e, col)` → `apply_fog(c, d, d, s, e, s, e, col)` 像是可以机械展开的，但三处不同：

1. **双距离语义**：新 API 要求同时给球面距离与柱面距离，旧代码只算了一个。填同一个值在部分场景（线条、天空）恰好等价，在地形/云上不等价（新版用 `max()` 取两距离中更远者）。
2. **环境雾 vs 渲染距离雾**：新的四个参数是两组起止，旧的两个参数是一组。把 `FogStart/FogEnd` 同时填进两组在美术上不等价——旧版没有这个概念。
3. **`Fog` 块字段本身变了**：即使函数调用改对了，`Fog` 块里也没有 `FogStart`/`FogEnd` 这两个名字了。而旧文件是靠 `#moj_import` 从 include 里取这些字段的——include 一换，字段名直接消失，所以这一条在真实覆写里表现为**编译期未定义错误**而不是运行期取值失败。

因此对旧雾覆写的正确处理只有「删除让原版接管」或「明确告知需要作者按新 API 重写」，不存在自动等价迁移。
