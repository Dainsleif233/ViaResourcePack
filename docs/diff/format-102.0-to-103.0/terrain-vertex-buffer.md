# terrain 顶点接口：属性 → texel buffer 解码

> 证据：26.4-snapshot-7 与 26.4-snapshot-8 客户端 JAR 中的 `assets/minecraft/shaders/core/terrain.vsh`、`terrain.fsh`、`include/chunksection.glsl`、`include/sample_lightmap.glsl`；`refer/diff/102.0-103.0.patch` 中 `RenderPipelines.java`（补丁 :4608 起）、`BindGroupLayouts.java`（:2826）、`ChunkSectionsToRender.java`、`DynamicGpuData.java`、`TerrainRenderPipelineVariant.java`、`ChunkSectionLayer.java`、`SectionCompiler.java`（:3987）。JAR 解包在 `build/stage/vrp103/`。

## 1. 102.0 的旧接口

`core/terrain.vsh`（48 行）直接声明顶点属性：

```
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) in ivec3 ChunkPosition;
layout(location = 5) in float ChunkVisibility;
#endif
```

管线侧（`RenderPipelines.terrain`）绑定 `withVertexBinding(0, DefaultVertexFormat.BLOCK)`，多绘制时再 `withVertexBinding(1, DefaultVertexFormat.CHUNK_DATA_INSTANCED)`。`chunksection.glsl` 的 UBO 只有 `ivec3 ChunkPosition; float ChunkVisibility;`。

## 2. 103.0 的新接口

`core/terrain.vsh`（101 行）不再声明任何常规顶点属性，改为从 texel buffer 读取：

```
#ifdef MULTIDRAW_TERRAIN
layout(location = 0) in ivec3 ChunkPosition;
layout(location = 1) in float ChunkVisibility;
layout(location = 2) in ivec2 BufferStartOffsets;
#endif
uniform usamplerBuffer TerrainVertexBuffer;

vec3 unpackPosition(int packed) {
    return vec3((packed & 0xFF) - 7, ((packed >> 8) & 0xFF) - 7, ((packed >> 16) & 0xFF) - 7) / 15.0f;
}
vec4 unpackUnorm(uint packed) {
    return vec4((packed & 0xFFu), ((packed >> 8u) & 0xFFu), ((packed >> 16u) & 0xFFu), ((packed >> 24u) & 0xFFu)) / 255.0f;
}
struct VertexData { vec3 position; vec4 color; vec2 UV0; vec2 UV2; };
VertexData decodeVertex(usamplerBuffer vertexBuffer, ivec2 vertexBufferOffsets, int vertexID) { ... }
```

`main` 的第一行变成 `VertexData vertexData = decodeVertex(TerrainVertexBuffer, BufferStartOffsets, gl_VertexIndex);`，之后 `Position`→`vertexData.position`、`Color`→`vertexData.color`、`UV0`→`vertexData.UV0`、`UV2`→`vertexData.UV2`。

解码函数的关键逻辑（逐字）：

- `int faceID = vertexID >> 2; int cornerID = vertexID & 3;`
- `int startOffset = vertexBufferOffsets.x + faceID * PER_FACE_INCREMENT;`
- `int bakedQuadIndex = ((int(colorPacked) << 8) & 0xFF00) | ((posPacked >> 24) & 0xFF);`
- `uint brightnessUint = (brightnessPacked >> (8u * uint(cornerID))) & 0xFFu;`
- `int bakedQuadBufferIndex = vertexBufferOffsets.y + (bakedQuadIndex * PER_BAKED_FACE_INCREMENT) + cornerID * PER_BAKED_FACE_VERTEX_INCREMENT;`
- `vec2 UV2 = unpackUnorm(lightCoordUint).xy;`（光照片元已归一化到 0..1）

## 3. 布局常量

| 常量 | 来源 | 值 |
|------|------|----|
| `TERRAIN_VERTEX_TEXEL_FORMAT` | `BindGroupLayouts` | `GpuFormat.RGBA32_UINT` |
| `PER_FACE_INCREMENT` | `vertexFaceSize / texelSize` | 32 / 16 = 2 |
| `PER_BAKED_FACE_INCREMENT` | `vertexBakedFaceSize / texelSize` | 128 / 16 = 8 |
| `PER_BAKED_FACE_VERTEX_INCREMENT` | `vertexBakedFaceSize / 4 / texelSize` | 128 / 4 / 16 = 2 |
| `vertexFaceSize` / `vertexBakedFaceSize` | `TerrainRenderPipelineVariant` | 32 / 128（三个变体相同） |

`TerrainRenderPipelineVariant` 的 record 增加最后两个分量，`ChunkSectionLayer.vertexFormat()` 被 `vertexBufferFaceSize()` / `vertexBufferBakedFaceSize()` 取代。

## 4. UBO 与绘制绑定

- `include/chunksection.glsl`：`struct ChunkSection { ivec3 ChunkPosition; float ChunkVisibility; ivec2 BufferStartOffsets; };`（9 → 10 行）。
- `DynamicGpuData`：`CHUNK_SECTION_UBO_SIZE = Std140SizeCalculator().putIVec3().putFloat().putIVec2()`；`record ChunkSectionInfo(int x, int y, int z, float visibility, int bufferStartOffset, int bakedBufferOffset)`。
- `ChunkSectionsToRender`：多绘制时 `renderPass.setVertexBuffer(0, this.chunkSectionInfos)`（原来是 binding 1）；顶点数据改为 `renderPass.setUniform("TerrainVertexBuffer", indirectDraw.vertexBuffer)` 与 `setUniform("TerrainVertexBuffer", drawGroup.vertexBuffer)`（原来是 `setVertexBuffer(0, ...)`）。`DrawSeparate` 的 `Map<ChunkSectionLayer, List<Draw<GpuBufferSlice[]>>>` 变成 `List<DrawSeparateDrawGroup>`。
- `BindGroupLayouts.TERRAIN_INFO` 增加 `withUniform("TerrainVertexBuffer", UniformType.TEXEL_BUFFER, TERRAIN_VERTEX_TEXEL_FORMAT)`。

## 5. 光照 include 的连带变化

`include/sample_lightmap.glsl`（8 → 14 行）：

```
// This is used for lightmap stored in terrain vertex format which is in RG8_UNORM
vec4 sample_lightmap(sampler2D lightMap, vec2 uv) {
    return texture(lightMap, clamp(uv + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}
// This is used for lightmap stored anything other than terrain, which is in RG16_SINT
vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return sample_lightmap(lightMap, (uv / 255.0));
}
```

102.0 的 `ivec2` 版本是 `texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, ...))`：既改了除数（256→255），也改成委托给 `vec2` 重载。`sample_lightmap` 在 103.0 被 7 个顶点阶段包含：`core/block.vsh`、`core/entity.vsh`、`core/item.vsh`、`core/particle.vsh`、`core/rendertype_leash.vsh`、`core/terrain.vsh`、`core/text.vsh`。

## 6. 失败模式与波及面

1. **terrain 是必须编译成功的管线**：`RenderPipelines.terrain` 由 `precompiledVariant` 注册（26.4 源码 `RenderPipelines.java:125-126`），`ShaderManager` 在必需管线编译失败时抛 `RuntimeException("Failed to load required shader programs:\n ...")`（26.4 源码 `src/net/minecraft/client/renderer/ShaderManager.java:211`），整个资源重载失败，客户端退回默认资源。
2. **旧 `terrain.vsh` 覆写**：声明的 `Position`/`Color`/`UV0`/`UV2` 在 103.0 的管线里没有对应的顶点绑定。缺少活动顶点输入时到底是管线创建失败还是静默读零，未在 26.4 运行环境实测（未知）；两种都不安全，因此不保留。
3. **旧 `chunksection.glsl` 覆写**：新 `terrain.vsh` 引用 `BufferStartOffsets`，字段缺失直接编译失败。
4. **旧 `sample_lightmap.glsl` 覆写**：只有 `ivec2` 重载时，新 `terrain.vsh` 的 `sample_lightmap(Sampler2, vec2)` 调用编译失败；同时 `block`/`entity`/`item` 等 6 个阶段仍用 `ivec2`，补重载不会破坏它们。
5. **交叉污染**：包内 include 覆写会与原版新 shader 组合。只改 `terrain.vsh` 而不管 include、或只改 include 而不管 `terrain.vsh` 都可能留下失败组合，所以迁移必须按「文件集合」一致性检查（见 §7）。

## 7. 迁移判定

| 文件 | 条件 | 处置 |
|------|------|------|
| `shaders/core/terrain.vsh` | 内容与 102.0 原版逐字相同 | 删除（覆写本来就没有任何作用，删掉即恢复 103.0 原版行为） |
| `shaders/core/terrain.vsh` | 有作者修改，但属性引用只出现在 `main` 内、且只用到四个已知属性 | 注入 `VertexData` 解码：替换属性声明块为解码函数 + `VertexData vertexData = decodeVertex(...)`，再把整词 `Position`/`Color`/`UV0`/`UV2` 替换为字段访问；保留作者其余代码 |
| `shaders/core/terrain.vsh` | 声明了自定义属性、或属性名被用于非顶点语义（如结构体字段同名）、或含无法解析的宏 | 删除并告警（改不了就删，terrain 失败会中止重载） |
| `shaders/core/terrain.fsh` | 任意 | 不改：新旧 fsh 的 varying 接口相同，旧 fsh 仍可链接；只缺 `CHECK_WATER_MASK` 的水遮罩丢弃（视觉差异，见水遮罩子文档），保留并提示即可 |
| `shaders/include/chunksection.glsl` | struct 中存在 `ChunkPosition`、`ChunkVisibility` 且顺序相同，只缺 `BufferStartOffsets` | 在 struct 末尾补 `ivec2 BufferStartOffsets;` |
| `shaders/include/chunksection.glsl` | struct 字段顺序不同或有额外字段 | 删除并告警（std140 布局必须与 Java 侧一致，无法安全重排） |
| `shaders/include/sample_lightmap.glsl` | 缺 `vec2` 重载 | 追加原版 `vec2` 重载（只加不删，作者已有重载保持不变） |
| `shaders/include/sample_lightmap.glsl` | `ivec2` 版本与 102.0 原版逐字相同 | 同步为 103.0 的 `/255.0` 委托版本 |
| `shaders/include/sample_lightmap.glsl` | `ivec2` 版本已被作者改写 | 保留，仅补 `vec2` 重载并告警说明原版光照归一化已变成 /255 |
| 自定义命名空间 `assets/<ns>/shaders/` | 任意 | 不读、不改、不告警（红线 13；它只影响该包自己的程序，不影响原版管线） |

## 8. 测试清单（`ModernFormat103UpgradeTest`）

1. `deletesTerrainVertexStageThatOnlyRepeatsTheOldVanillaText`
2. `injectsVertexDecodingIntoAnEditedTerrainVertexStage`
3. `deletesTerrainVertexStageThatDeclaresUnknownAttributes`
4. `addsBufferStartOffsetsToTheChunkSectionInclude`
5. `deletesChunkSectionIncludeWhoseFieldOrderDiffers`
6. `addsTheVec2SampleLightmapOverload`
7. `keepsCustomIvec2LightmapAndWarnsAboutTheNormalisationChange`
8. `keepsAnOldTerrainFragmentStageWithAHint`
9. `leavesCustomNamespaceShadersAlone`
10. `leavesPackWithoutShaderOverridesQuiet`
