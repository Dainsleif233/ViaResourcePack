# 云着色器回退（62 → 63）

## 1 背景：61 的展开

- 60（25w19a）的 `rendertype_clouds.vsh`：每面 4 个顶点、用 `gl_InstanceID` 取云面数据，`CloudRenderer` 走非索引绘制。
- 61（25w20a）改成每面 6 个顶点、`gl_VertexID`，`CloudRenderer` 去掉索引缓冲与实例化，改为 `draw(0, 6 * quadCount)`（见 [format-60-to-61](../format-60-to-61/README.md)）。
- 62（25w21a）的该文件与 61 **逐字节相同**（2612 B）。

## 2 63 的变化

- 着色器 2612 → 2385 B，顶点表 36 → 24 项，`main()` 恢复 4 顶点索引：

```glsl
void main() {
    int quadVertex = gl_VertexID % 4;
    int index = (gl_VertexID / 4) * 3;

    // ...
    vec3 faceVertex = vertices[(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)];
```

- `CloudRenderer`（补丁 :2905-2990）恢复索引绘制：

```java
AutoStorageIndexBuffer autoStorageIndexBuffer = RenderSystem.getSequentialBuffer(Mode.QUADS);
GpuBuffer gpuBuffer = autoStorageIndexBuffer.getBuffer(6 * this.quadCount);
// ...
renderPass.setIndexBuffer(gpuBuffer, autoStorageIndexBuffer.type());
// ...
renderPass.drawIndexed(0, 0, 6 * this.quadCount, 1);
```

  同时删掉 `if (bl) { setPipeline(CLOUDS_DEPTH_ONLY); draw(0, 6 * this.quadCount); }` 的深度预通道；`RenderPipelines.CLOUDS_DEPTH_ONLY` 一并删除（补丁 :3359-3370）。
- 60 与 63 的着色器只差两行（`gl_InstanceID * 3` → `gl_VertexID % 4` + `(gl_VertexID / 4) * 3`）；63 在 index 行后多一个空行。

## 3 失效模式

- 6 顶点形式在 63 上按 `gl_VertexID % 6` 取面内顶点，而 `gl_VertexID` 现在来自索引缓冲，取值是每个 quad 的索引（0..3 的循环），不再是 0..5。
- 外侧面的顶点序列仍落在 6 项组的前 4 项里，平面四边形可能仍被画出；但内侧面用 `5 - quadVertex` 翻转，与 63 的 `3 - quadVertex` 选到不同对角线。
- 一旦索引缓冲模式不是 0..3 循环（内部实现，不是契约），面片直接错位/破面。
- 结论：不能把「碰巧还能画」当作兼容。

## 4 迁移口径

- 输入是 61 迁移产物（见 [Shader61Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader61Upgrades.java)）：36 项顶点表、`% 6`/`/ 6`、`direction * 6`、`5 - quadVertex`。
- 已在 `Shader63Upgrades.migrateClouds` 实现：只在全部结构精确匹配时改写（匹配条件见 README §5.1）；已是 63 形式 → 不动；不匹配 → 告警保留，不猜。

## 5 测试

- `IntermediateFormat63UpgradeTest`：60 形式经 61、63 两个节点往返后顶点表与原文一致；已适配的 63 形式不动；顶点表里出现非 `[v0,v1,v2,v2,v3,v0]` 的分组时告警保留。
- 没有做与 `c_1.21.6-pre1` 原版逐行比对（index 行后的空行是纯排版差异）。
