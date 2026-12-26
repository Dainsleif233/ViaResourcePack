# 着色器 uniform 契约（93.0 → 94.0）

本节点 `assets/minecraft/shaders/` 的变化集中在 uniform 块的布局：两个 include 重排成员，一个 include 被拆成两个块，另有 OIT 深度守卫与两个 post 着色器的修饰性改动。旧资源包只要覆写了这些文件（或内联了同名块），就会读到错位的数据。

## 1. 三个 include

### 1.1 dynamictransforms.glsl

93.0：

```glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};
```

94.0：

```glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};
```

std140 偏移：93.0 为 `ModelViewMat` 0、`ColorModulator` 64、`ModelOffset` 80、`TextureMat` 96；94.0 为 `ModelViewMat` 0、`TextureMat` 64、`ColorModulator` 128、`ModelOffset` 144。总大小都是 160 B。

写入方是 `DynamicGpuData.Transform.write`：`putMat4f(modelView).putMat4f(textureMatrix).putVec4(colorModulator).putVec3(modelOffset)`，`TRANSFORM_UBO_SIZE` 也按 `mat4 + mat4 + vec4 + vec3` 计算。旧声明下 `ColorModulator` 会读到 `TextureMat` 的前四列、`ModelOffset` 读到 `TextureMat` 的最后一列、`TextureMat` 读到颜色与偏移。

覆写点有两类：

- `shaders/include/dynamictransforms.glsl` 本身；
- 内联同名块而不 include 的四个 core 着色器：`core/gui.vsh`、`core/gui.fsh`、`core/position_tex_color.vsh`、`core/position_tex_color.fsh`（这四个文件本节点的资产差分也正是这一处改动）。

### 1.2 globals.glsl

93.0 的成员顺序：`ivec3 CameraBlockPos`、`vec3 CameraOffset`、`vec2 ScreenSize`、`float GlintAlpha`、`float GameTime`、`int MenuBlurRadius`、`int UseRgss`。

94.0 的成员顺序：`ivec3 CameraBlockPos`、`float GlintAlpha`、`vec3 CameraOffset`、`float GameTime`、`vec2 ScreenSize`、`int MenuBlurRadius`、`int UseRgss`。

`GlobalSettingsUniform.UBO_SIZE` 同步由 `putIVec3().putVec3().putVec2().putFloat().putFloat().putInt().putInt()` 改为 `putIVec3().putFloat().putVec3().putFloat().putVec2().putInt().putInt()`，写入顺序也一致。成员名没变，只变了顺序与对齐，所以旧声明的着色器仍然能编译，只是每个成员都读错位。

### 1.3 chunksection.glsl 与新的 terrainglobals.glsl

93.0 的 `chunksection.glsl`：

```glsl
layout(std140) uniform ChunkSection {
    mat4 ModelViewMat;
    float ChunkVisibility;
    ivec2 TextureSize;
    ivec3 ChunkPosition;
};
```

94.0 的 `chunksection.glsl`：

```glsl
layout(std140) uniform ChunkSection {
    ivec3 ChunkPosition;
    float ChunkVisibility;
};
```

94.0 新增的 `terrainglobals.glsl`：

```glsl
layout(std140) uniform TerrainUniform {
    mat4 ModelViewMat;
    ivec2 TextureSize;
};
```

`DynamicGpuData` 里的对应定义：

- `ChunkSectionInfo(int x, int y, int z, float visibility)`：`putIVec3(x, y, z).putFloat(visibility)`；`CHUNK_SECTION_UBO_SIZE = putIVec3().putFloat()`。
- `TerrainTransform(Matrix4fc modelView, int textureAtlasWidth, int textureAtlasHeight)`：`putMat4f(modelView).putIVec2(width, height)`；`TERRAIN_TRANSFORM_UBO_SIZE = putMat4f().putIVec2()`。

绑定名：`BindGroupLayouts.CHUNK_SECTION` 的 uniform 名仍是 `ChunkSection`，新块 `BindGroupLayouts.TERRAIN_INFO` 的 uniform 名是 `TerrainUniform`。

## 2. terrain 多绘制的数据流

`RenderPipelines`：

- `TERRAIN_SNIPPET`：`LIT_BLOCKS_SNIPPET` + `PROJECTION` + `CHUNK_SECTION` + `TERRAIN_INFO`，`core/terrain` 顶点/片元。
- `MULTIDRAW_TERRAIN_SNIPPET`：`LIT_BLOCKS_SNIPPET` + `PROJECTION` + `TERRAIN_INFO`，`withVertexBinding(1, DefaultVertexFormat.CHUNK_DATA_INSTANCED)`，并 `withShaderDefine("MULTIDRAW_TERRAIN")`。
- 新管线：`SOLID_TERRAIN_MULTIDRAW`、`CUTOUT_TERRAIN_MULTIDRAW`（`ALPHA_CUTOUT` 0.5）、`TRANSLUCENT_TERRAIN_MULTIDRAW`（半透明混合，`ALPHA_CUTOUT` 0.1）、`WIREFRAME_MULTIDRAW`（optional）、`OIT_TERRAIN_MULTIDRAW`。
- `WIREFRAME` 与 `WIREFRAME_MULTIDRAW` 走 `registerOptional`；`ShaderManager` 只预载 `requiredPipelines()`，optional 失败仅告警。

`ChunkSectionLayer` 由 `(pipeline, bufferSize, translucent)` 变成 `(pipeline, multiDrawPipeline, bufferSize, translucent)`，读取用 `pipeline(boolean multiDraw)`。

`LevelRenderer`：

- `isChunkRenderingUsesMultiDraw = deviceLimits.maxDrawIndirectDrawCount() > 0 && deviceFeatures.nonZeroFirstInstance()`；据此选 `prepareChunkRendersIndirect` 或 `prepareChunkRenders`。
- 两条路径都先 `extractSectionDrawGroups` 生成 `ChunkSectionInfo` 列表与按层分组的 `ChunkDrawGroup`（顶点/索引缓冲切片 + `IndexedDraw(indexCount, instanceCount, firstIndex, baseVertex, baseInstance)`）。
- `prepareChunkRenders` 返回 `DrawSeparate`：每个 draw 带自己的 `ChunkSection` uniform 切片，用 `drawMultipleIndexed` 提交。
- `prepareChunkRendersIndirect` 返回 `DrawIndirect`：把每组的 `IndexedDraw` 写成 20 B 的间接命令缓冲（`writeChunkSectionCommands`），用 `drawIndexedIndirect` 提交，按 `maxDrawIndirectDrawCount` 分片；`ChunkSectionInfo` 走实例顶点缓冲（`writeChunkSectionsInstanced`，`setVertexBuffer(1, ...)`）。
- 两条路径都先写 `TerrainUniform`（`writeTerrainTransform(modelViewMatrix, atlasWidth, atlasHeight)`）。
- 半透明排序：`respectTranslucentOrder = !useImprovedTransparency`，为真时该层的 draw group 与组内 draw 都反向。

`ChunkSectionsToRender` 由 record 变成抽象类：`renderGroup(group, renderPass, sampler, atlas, renderWireframeTerrain)` 与 `renderOit(sampler, stage, params, atlas, lightmap)` 都先 `setUniform("TerrainUniform", terrainTransformUBO)` 与 `setUniform("Sampler0", atlas, sampler)`，再交给子类的 `render(...)` 选管线（`DrawSeparate` 用 `layer.pipeline(false)`，`DrawIndirect` 用 `layer.pipeline(true)`）。

结论：不管设备是否启用多绘制，`ChunkSection` 的内容与 `TerrainUniform` 的绑定都变了，所以旧 terrain 着色器在两条路径上都会错位。

## 3. terrain.vsh / terrain.fsh

93.0 的 `terrain.vsh` 只 include `fog`、`globals`、`chunksection`、`projection`、`sample_lightmap`，没有 `MULTIDRAW_TERRAIN` 分支：`ChunkPosition`、`ModelViewMat` 都来自 `ChunkSection`，`gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0)`。

94.0 的 `terrain.vsh`：

- include 改为 `fog`、`globals`、`projection`、`sample_lightmap`、`terrainglobals`，并把 `chunksection` 包进 `#ifndef MULTIDRAW_TERRAIN`；
- `#ifdef MULTIDRAW_TERRAIN` 时新增 `layout(location = 4) in ivec3 ChunkPosition;`、`layout(location = 5) in float InChunkVisibility;` 与 `layout(location = 4) flat out float ChunkVisibility;`；
- `main` 末尾在 `MULTIDRAW_TERRAIN` 下写 `ChunkVisibility = InChunkVisibility;`。

94.0 的 `terrain.fsh`：

- include 加 `terrainglobals`，`chunksection` 同样包进 `#ifndef MULTIDRAW_TERRAIN`；
- `#ifdef MULTIDRAW_TERRAIN` 时新增 `layout(location = 4) flat in float ChunkVisibility;`；
- `TextureSize` 与 `ChunkVisibility` 的用法不变（名字相同，来源分别变成 `TerrainUniform` 与顶点插值）。

所以旧 terrain 着色器的迁移是：加 `terrainglobals` include、给 `chunksection` include 加守卫、补上 `MULTIDRAW_TERRAIN` 的属性与赋值。

## 4. OIT 深度守卫

`oit_sample.glsl` 在 `sampleColorForAccumulation` 里、`float sampledTransmittance = ...` 之前新增：

```glsl
#ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE
gl_FragDepth = gl_FragCoord.z;
#endif
```

`oit_add_transmittance.glsl` 在 `addTransmittance` 末尾（写 `coeff` 的循环之后）新增同样的三行。

这个宏不是 pipeline define：94.0 的 `com.mojang.renderpearl.frontend.shaders.GlslCompiler` 在 `HintsAndWorkarounds.isExplicitDepthRequired()` 为真时注入它（94.0 的客户端 JAR 已内嵌 `com.mojang.renderpearl` 的 class，93.0 没有）。旧 include 没有守卫时，在需要显式深度不变性的设备上 OIT 复合的深度采样会错。

## 5. post 着色器

- `post/bits.fsh`：`out vec4 fragColor;` → `layout(location = 0) out vec4 fragColor;`。只有一个输出时 location 默认就是 0，接口不变，不迁移。
- `post/spiderclip.fsh`：`layout(location = 2) in vec2 scaledCoord;` → `layout(location = 1) in vec2 scaledCoord;`。`post/rotscale.vsh`（两版未变）只输出 location 0 的 `texCoord` 与 location 1 的 `scaledCoord`，所以 93.0 的 location 2 本来就取不到值；把旧覆写改成 1 会改变旧包的外观，为保持等价不迁移。

## 6. 逐文件迁移判定

| 文件 | 判定 | 依据 |
| --- | --- | --- |
| `include/dynamictransforms.glsl` | 必须迁移（重排 4 个成员） | Java 写入顺序变了 |
| `include/globals.glsl` | 必须迁移（重排 7 个成员） | Java 写入顺序变了 |
| `core/gui.vsh`、`core/gui.fsh`、`core/position_tex_color.vsh`、`core/position_tex_color.fsh` | 必须迁移（内联块重排） | 同上 |
| `include/chunksection.glsl` | 必须迁移（改成 2 个成员） | UBO 内容变了 |
| `core/terrain.vsh`、`core/terrain.fsh` | 必须迁移（见 §3） | include 拆分 + 多绘制分支 |
| `include/oit_sample.glsl`、`include/oit_add_transmittance.glsl` | 必须迁移（插入守卫） | 显式深度不变性 |
| `include/terrainglobals.glsl` | 不迁移（新增文件，红线 13「增」） | 旧包不可能有 |
| `post/bits.fsh` | 不迁移 | 纯修饰 |
| `post/spiderclip.fsh` | 不迁移 | 改后反而改变旧外观 |

## 7. 实现

[Shader94Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader94Upgrades.java) 挂在 94.0 分支：`DynamicTransforms`/`Globals` 按新顺序重排（include 与内联块同一套成员解析，保留注释、缩进与行尾）、`ChunkSection` 改成两个成员、terrain 补 `terrainglobals` 并把 chunksection include 包进 `#ifndef MULTIDRAW_TERRAIN`（同时补实例属性与 `ChunkVisibility` 传递）、OIT 两个 include 插入显式深度守卫。已是新形式静默跳过；成员集合或正文结构不认识时告警保留（红线 15）。测试见 [ModernFormat94UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat94UpgradeTest.java)。
