# terrain 着色器：顶点解码与云雾守卫

## 1. 顶点解码（`terrain.vsh`）

`terrain.vsh` 的 `decodeVertex` 从 `TerrainVertexBuffer` 里按纹素读取压缩过的顶点数据。103.0 把「烘焙四边形索引」塞在第一个纹素的 color 与 position 高位里：

```glsl
uvec4 packedData1 = texelFetch(vertexBuffer, startOffset);
int posPacked = int(packedData1.x);
uint colorPacked = packedData1.y;
int bakedQuadIndex = ((int(colorPacked) << 8) & 0xFF00) | ((posPacked >> 24) & 0xFF);
...
uint lightCoord01 = packedData1.w;
uint lightCoord23 = texelFetch(vertexBuffer, startOffset + 1).r;
```

104.0 给第二个纹素分配了独立字段，索引直接读 `packedData2.y`：

```glsl
uvec4 packedData1 = texelFetch(vertexBuffer, startOffset);
uvec4 packedData2 = texelFetch(vertexBuffer, startOffset + 1);

int posPacked = int(packedData1.x);
uint colorPacked = packedData1.y;
int bakedQuadIndex = int(packedData2.y);
...
uint lightCoord01 = packedData1.w;
uint lightCoord23 = packedData2.r;
```

`bakedQuadIndex` 参与 `bakedQuadBufferIndex = vertexBufferOffsets.y + bakedQuadIndex * PER_BAKED_FACE_INCREMENT + cornerID * PER_BAKED_FACE_VERTEX_INCREMENT`，再从该位置取回 baked quad 的位置偏移与 UV。索引错了，面就会取到别的 baked quad：位置偏移与 UV 同时错位。

**旧覆写为什么失效**：104.0 的顶点写入方不再把索引放进 `colorPacked` 的高字节与 `posPacked` 的 bit 24–31。旧表达式读到的要么是全 0，要么是别的字段的残位，结果不再是「这个面的索引」。

**可迁移性**：可精确改写。三段代码都是固定文本，命中即等价（`lightCoord23` 一行只是把同一个纹素读取提前到变量里，语义相同）。

## 2. 云雾守卫（`terrain.fsh`）

103.0 在 `IMPROVED_FOG` 下无条件声明两个云雾 sampler，并在 `sampleBackgroundColor` 里采样：

```glsl
#ifdef IMPROVED_FOG
uniform sampler2D SkySampler;
uniform sampler2D CloudsSampler;
uniform sampler2D CloudsDepthSampler;
#endif
...
#ifdef IMPROVED_FOG
vec3 sampleBackgroundColor(ivec2 pixelCoords) {
    vec3 skyColor = texelFetch(SkySampler, pixelCoords, 0).rgb;
    vec4 cloudColor = texelFetch(CloudsSampler, pixelCoords, 0);
    float cloudDepth = texelFetch(CloudsDepthSampler, pixelCoords, 0).r;
    float cloudsBehind = step(cloudDepth, gl_FragCoord.z);
    return mix(skyColor, cloudColor.rgb / (cloudColor.a > 0.0 ? cloudColor.a : 1.0), cloudColor.a * cloudsBehind);
}
#endif
```

104.0 把云雾拆成独立宏 `CLOUDS_IN_FOG`（补丁 `refer/diff/103.0-104.0.patch:6045` 的 `RenderPipelines`）：

```glsl
#ifdef IMPROVED_FOG
uniform sampler2D SkySampler;
#ifdef CLOUDS_IN_FOG
uniform sampler2D CloudsSampler;
uniform sampler2D CloudsDepthSampler;
#endif
#endif
...
#ifdef IMPROVED_FOG
vec3 sampleBackgroundColor(ivec2 pixelCoords) {
    vec3 skyColor = texelFetch(SkySampler, pixelCoords, 0).rgb;
    #ifdef CLOUDS_IN_FOG
    vec4 cloudColor = texelFetch(CloudsSampler, pixelCoords, 0);
    float cloudDepth = texelFetch(CloudsDepthSampler, pixelCoords, 0).r;
    float cloudsBehind = step(cloudDepth, gl_FragCoord.z);
    return mix(skyColor, cloudColor.rgb / (cloudColor.a > 0.0 ? cloudColor.a : 1.0), cloudColor.a * cloudsBehind);
    #else
    return skyColor;
    #endif
}
#endif
```

Java 侧（`ChunkSectionsToRender.java`，补丁 :5941）：`ImprovedFogTextures.cloudsView` 变成可空；只有 `cloudsView != null` 时才设置 `CloudsSampler` / `CloudsDepthSampler` uniform 并定义 `CLOUDS_IN_FOG`。`LevelRenderer`（:5658）只在改进透明开启时传入云雾视图。`BindGroupLayouts`（:5606）把原来的 `SKY_CLOUDS_SAMPLER` 拆成 `SKY_SAMPLER` 与 `CLOUDS_SAMPLER`。

**旧覆写为什么失效**：未定义 `CLOUDS_IN_FOG` 时，管线绑定组里没有这两个 sampler，旧覆写的 `texelFetch` 读的是未绑定纹理；即使驱动返回 0，也依赖未定义行为。

**可迁移性**：可精确改写。两段（uniform 声明与函数体）都命中旧文本才改写；只命中一段说明作者改过，保留并告警。

## 3. 实现

已落地在 `core/src/main/java/top/syshub/viarp/convert/modern/Shader104Upgrades.java`：

- 只处理 `assets/minecraft/shaders/core/terrain.vsh` 与 `terrain.fsh` 的精确路径（原版按精确路径加载）。
- vsh：三行全部命中才改写（插入 `packedData2`、索引改 `int(packedData2.y)`、光照坐标改 `packedData2.r`）；已出现 `packedData2` 时静默跳过，半匹配告警保留。
- fsh：两段全部命中才加 `#ifdef CLOUDS_IN_FOG` / `#else return skyColor;` / `#endif`；已适配静默，提到宏但结构不完整时告警保留。
- 改写保持原文件的行尾与末尾换行；成功后不告警（红线 15）。
- 单测 `ModernFormat104UpgradeTest` 用 103.0 与 104.0 的原版文件做逐字节往返，并覆盖已适配、作者改动、半匹配与 CRLF。
