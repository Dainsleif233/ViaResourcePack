# 60 → 61 core 着色器契约对照

本页记录 25w19a → 25w20a 中 6 个 `assets/minecraft/shaders/core/*` 的旧/新内容、驱动它们的 Java 变化、旧覆写的失效模式与可迁移性。差异来自两个官方客户端 JAR 的逐行对照；补丁行号指 `refer/diff/60-61.patch`。

相邻边界的前提：60（25w19a）刚把 `include/fog.glsl` 全量重写为 `apply_fog` + `Fog` UBO（见 [migration-gaps](../research/migration-gaps.md) 的 60 行）。61 的补雾迁移必须建立在包内 `fog.glsl` 已是新 API 之上，否则插入的 `apply_fog` 无法编译。

## 1 `entity.vsh`：EMISSIVE 守卫

旧（25w19a）：

```glsl
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);
#endif
    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);
    overlayColor = texelFetch(Sampler1, UV1, 0);
```

新（25w20a）：

```glsl
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);
#endif
#ifndef EMISSIVE
    lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);
#endif
    overlayColor = texelFetch(Sampler1, UV1, 0);
```

驱动（`RenderPipelines.java`，补丁 :4607-4635）：

- 新增 `ENTITY_EMISSIVE_SNIPPET`：以 `MATRICES_FOG_LIGHT_DIR_SNIPPET` 为基础，`core/entity` 的顶点/片元着色器，只声明 `Sampler0`，并带 `withShaderDefine("EMISSIVE")`。
- `ENTITY_TRANSLUCENT_EMISSIVE` 由 `builder(ENTITY_SNIPPET)` 改为 `builder(ENTITY_EMISSIVE_SNIPPET)`，并删掉自己的 `withShaderDefine("EMISSIVE")`。
- `ENTITY_SNIPPET` 含 `Sampler2`，`ENTITY_EMISSIVE_SNIPPET` 不含。

失效模式：旧覆写在 EMISSIVE 管线里仍然 `texelFetch(Sampler2, ...)`，但该管线没有绑定 `Sampler2` → 未定义结果（驱动相关，常见为 0，即 `lightMapColor` 全黑）。`entity.fsh` 本来就有 `#ifndef EMISSIVE color *= lightMapColor; #endif`，不需要改。

可迁移性：**能**。精确插入守卫即可。前提：该赋值恰好一次，且文件中没有其他 `lightMapColor`/`Sampler2` 使用（声明与 `out` 除外）。

## 2 `rendertype_clouds.vsh`：顶点契约

驱动（`CloudRenderer.java`，补丁 :4298-4358）：

- `instanceCount` → `quadCount`（= `mappedView.data().position() / 3`）。
- 删除索引缓冲 `this.indices.getBuffer(6)` 与 `setIndexBuffer`。
- `drawIndexed(0, 0, 6, this.instanceCount)` → `draw(0, 6 * this.quadCount)`。

即：每个 quad 现在是 6 个非索引顶点，`gl_VertexID` ∈ [0,6)；旧版是每 quad 4 顶点 + 实例，`gl_InstanceID` 是 quad 序号、`gl_VertexID` ∈ [0,4)。

旧关键行：

```glsl
    int index = gl_InstanceID * 3;
...
    vec3 faceVertex = vertices[(direction * 4) + (isInsideFace ? 3 - gl_VertexID : gl_VertexID)];
```

新关键行：

```glsl
    int quadVertex = gl_VertexID % 6;
    int index = (gl_VertexID / 6) * 3;
...
    vec3 faceVertex = vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)];
```

顶点数组 24 → 36：每个方向的 4 个顶点 `[v0,v1,v2,v3]` 展开为 `[v0,v1,v2,v2,v3,v0]`。例如 bottom 面 `(1,0,0),(1,0,1),(0,0,1),(0,0,0)` → `(1,0,0),(1,0,1),(0,0,1),(0,0,1),(0,0,0),(1,0,0)`。`faceColors` 仍是每方向 1 条，不变。

失效模式：旧覆写把 6 个顶点当 4 个用，`faceVertex` 取错、面片错位；`gl_InstanceID` 恒 0，所有 quad 读同一组 `CloudFaces` 数据。

可迁移性：**有条件能**。当两条旧表达式各恰好一次、且 `vertices` 恰好 24 条时，可机械改写；展开规则与具体坐标值无关，作者改过的坐标也能保留。

## 3 雾：`rendertype_crumbling` 与 `rendertype_translucent_moving_block`

驱动：`GameRenderer` 接管 `FogRenderer`（补丁 :4359-4462），`LevelRenderer` 删除雾逻辑（:4463-4579），`RenderSystem.setShaderFog(...)` 全局绑定；`FogRenderer` 的空缓冲初值由 0 改为 `Float.MAX_VALUE`（:4693-4706）。

`rendertype_crumbling.vsh`：

```diff
 #version 150
 
+#moj_import <minecraft:fog.glsl>
 #moj_import <minecraft:dynamictransforms.glsl>
 #moj_import <minecraft:projection.glsl>
@@
 in vec2 UV2;
 in vec3 Normal;
 
+out float sphericalVertexDistance;
+out float cylindricalVertexDistance;
 out vec4 vertexColor;
@@
 void main() {
     gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
 
+    sphericalVertexDistance = fog_spherical_distance(Position);
+    cylindricalVertexDistance = fog_cylindrical_distance(Position);
     vertexColor = Color;
```

`rendertype_crumbling.fsh`：

```diff
 #version 150
 
+#moj_import <minecraft:fog.glsl>
 #moj_import <minecraft:dynamictransforms.glsl>
@@
 uniform sampler2D Sampler0;
 
+in float sphericalVertexDistance;
+in float cylindricalVertexDistance;
 in vec4 vertexColor;
@@
-    fragColor = color * ColorModulator;
+    color = color * ColorModulator;
+    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
```

`rendertype_translucent_moving_block.vsh` / `.fsh` 是同一种插入：`fog.glsl` 导入、两个 `out`/`in float`、`gl_Position` 后两行 distance；片元把 `fragColor = color * ColorModulator;` 换成 `color = color * ColorModulator;` + `apply_fog(...)`。

失效模式：仍然编译、仍然渲染，只是没有雾（雾天、水下、远处物体不融合）。

可迁移性：**有条件能**。完全匹配旧结构且 `fog.glsl` 提供 `apply_fog` 时可精确插入；否则告警保留。

## 4 汇总

| 文件 | 旧契约 | 新契约 | 旧覆写后果 | 可迁移性 |
|---|---|---|---|---|
| `entity.vsh` | 总是采样 lightmap | `EMISSIVE` 时不采样 | 未绑定 sampler，通常全黑 | 能（精确插守卫） |
| `rendertype_clouds.vsh` | 4 顶点/面 + 实例 | 6 顶点/面 + 顶点索引 | 面片错位、所有 quad 读同一数据 | 有条件能 |
| `rendertype_crumbling.{vsh,fsh}` | 无雾 | 有雾 | 无雾（视觉差异） | 有条件能 |
| `rendertype_translucent_moving_block.{vsh,fsh}` | 无雾 | 有雾 | 无雾（视觉差异） | 有条件能 |

这 6 个阶段的迁移已实现于 [Shader61Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader61Upgrades.java)（`case 61`），由 [IntermediateFormat61UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat61UpgradeTest.java) 覆盖；结构不可证明时只告警保留。
