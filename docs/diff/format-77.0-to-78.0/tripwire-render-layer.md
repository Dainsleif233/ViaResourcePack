# 绊线渲染通道：TRIPWIRE → CUTOUT

77.0 → 78.0 唯一有资源包可见效果的改动。结论：渲染通道由引擎决定，包内没有可等价迁移的文件；原版新增的纹理边车也不会作用到资源包的 PNG。

## 1. 源码证据

以下都来自 [refer/diff/77.0-78.0.patch](../../../refer/diff/77.0-78.0.patch)：

| 位置 | 77.0 | 78.0 | 补丁行 |
| --- | --- | --- | --- |
| `ItemBlockRenderTypes` | `TRIPWIRE` 层 | `CUTOUT` 层 | :2350-2351 删、:2359 增 |
| `ItemBlockRenderTypes` 移动方块 | `RenderTypes.tripwireMovingBlock()` | 走通用分支 | :2367 |
| `ChunkSectionLayer` | `TRIPWIRE(RenderPipelines.TRIPWIRE_TERRAIN, 1536, true)` | 枚举项删除 | :2697 |
| `ChunkSectionLayerGroup` | `TRIPWIRE(ChunkSectionLayer.TRIPWIRE)` | 组删除 | :2710 |
| `ChunkSectionLayerGroup` 渲染目标 | `getWeatherTarget()` | 无此分支 | :2719 |
| `RenderPipelines` | `TRIPWIRE_BLOCK`、`TRIPWIRE_TERRAIN`（`ALPHA_CUTOUT 0.1` + `BlendFunction.TRANSLUCENT`） | 删除 | :2449-2461 |
| `RenderTypes` | `TRIPWIRE_MOVING_BLOCk` 与 `tripwireMovingBlock()` | 删除 | :2825-2833、:2852-2854 |
| `LevelRenderer` | 半透明之后单独渲染 `TRIPWIRE` 组 | 删除 | :2425 |

旧管线是 `TERRAIN_SNIPPET` + `ALPHA_CUTOUT 0.1` + 半透明混合；新路径使用 `CUTOUT` 层（不透明、alpha test）。绊线还复用了天气渲染目标，这也是同一补丁把天气改成自有 `RenderPass` 的一部分。

## 2. 纹理布局（JAR 实测）

`assets/minecraft/textures/block/tripwire.png` 在 77.0 与 78.0 逐字节相同，16×16：

| 行 | alpha | 说明 |
| --- | --- | --- |
| 0–3 | 107 | 同一根线的半透明副本 |
| 4–7 | 226 | 同一根线的不透明副本 |
| 8–15 | 0 | 空 |

行图案 0–3 与 4–7 完全相同（`..##...#..##..#.` 等四行重复），只是 alpha 不同。

## 3. 模型 UV

10 个模型（`tripwire_{n,ne,ns,nse,nsew}.json` 与 `tripwire_attached_*.json`）的 `down`/`up` 面 UV 从 `[16,0,0,2]` / `[0,0,16,2]` 改为 `[16,4,0,6]` / `[0,4,16,6]`，`rotation: 90` 不变。即从 0–3 行改取 4–7 行，配合 `CUTOUT` 得到不透明的线。

## 4. 边车与元数据解析顺序

78.0 新增 `textures/block/tripwire.png.mcmeta`：

```json
{ "texture": { "alpha_cutoff_bias": 0.1 } }
```

关键问题：资源包只覆写 `tripwire.png` 而不带 `.mcmeta` 时，原版这份新边车会不会生效？**不会。**

- 26.4 源码 `src/net/minecraft/server/packs/resources/FallbackResourceManager.java:178`（`listResources`，图集精灵走这条）：`metaResource.packIndex >= resource.packIndex` 才使用元数据。`packIndex` 越大优先级越高（`getResource` 从列表尾部往前找，见同文件 :81），原版包索引最低，所以原版 `.mcmeta` 不会作用到高优先级资源包的 PNG。
- 同文件 :118-122（`getResourceStack`）：元数据只在**提供该 PNG 的同一个包**里找。
- 因此旧包的 `tripwire.png` 若没有自带边车，`alpha_cutoff_bias` 为 0，实际 cutoff 比原版自己的纹理低 0.1。

这段机制是 26.4 源码的取证（补丁没有触碰 `FallbackResourceManager`）；行号属于 26.4，不是快照。

## 5. 为什么没有可迁移的包内文件

1. **混合模式**：半透明 → cutout 由渲染管线决定，资源包无法改写管线，也没有对应的 JSON 字段。
2. **模型 UV**：模型 JSON 的 Schema 没变，旧包覆写的模型仍能加载；改 UV 是原版美术内容变化，不是格式定义变化。
3. **纹理边车**：补上 `alpha_cutoff_bias` 只能恢复 cutoff，不能恢复混合；而且这是给旧包 PNG 新建文件，属于红线 13 的「增」，不处理。
4. **像素复制**：若作者只在 0–3 行画了线，把 0–3 行复制到 4–7 行可以「看起来一样」，但那是伪造作者没有画过的像素（红线 12）。
5. **删除**：`tripwire.png`、绊线模型、`terrain.fsh` 在 78.0 都仍有消费者，删除只会更差。

## 6. 分类

**B 类（渲染行为，不可迁移）**：包仍然加载、纹理仍然显示，只是半透明像素会被硬切。不需要告警（红线 15：模组没有操作资源包时保持安静）。