# 物品模型的 `transformation` 字段

## 1 字段定义

83.0 给六种物品模型类型加了同一个可选字段：

```java
Transformation.EXTENDED_CODEC.optionalFieldOf("transformation")
```

位置（补丁行号）：

| 类型 ID | 类 | 补丁 |
| --- | --- | --- |
| `minecraft:model` | `CuboidItemModelWrapper.Unbaked(Identifier model, Optional<Transformation> transformation, List<ItemTintSource> tints)` | `:15069` |
| `minecraft:special` | `SpecialModelWrapper.Unbaked(Identifier base, Optional<Transformation> transformation, SpecialModelRenderer.Unbaked<?> specialModel)` | `:15652` |
| `minecraft:condition` | `ConditionalItemModel.Unbaked` | `:15462` |
| `minecraft:select` | `SelectItemModel.Unbaked` | `:15540` |
| `minecraft:range_dispatch` | `RangeSelectItemModel.Unbaked` | `:14902` |
| `minecraft:composite` | `CompositeModel.Unbaked(List<ItemModel.Unbaked> models, Optional<Transformation> transformation)` | `:14847` |

字段是可选的：没有写就是单位矩阵，82.0 的 JSON 全部继续有效（唯一的例外是床，见 [special-renderers.md](special-renderers.md)）。

JSON 写法支持两种（05.md `:403-445`）：矩阵（16 个数字的列表）或分解结构（`translation` / `left_rotation` / `scale` / `right_rotation`）。26.1-snapshot-11 的原版 JSON 用的是分解结构，并且四个字段全部写出（单位四元数、scale、translation），即使是恒等值。

## 2 组合与应用顺序

- 每个 `Unbaked.bake(context, transformation)` 都接收祖先传下来的矩阵；有子节点的类型先算
  `Matrix4fc childTransform = Transformation.compose(transformation, this.transformation)`，再把自己的子节点按 `childTransform` 烘焙（`CompositeModel`、`ConditionalItemModel`、`SelectItemModel`、`RangeSelectItemModel`）。
- `SpecialModelWrapper` 与 `CuboidItemModelWrapper` 把 `compose(祖先, 自己)` 存进渲染状态（`layer.setLocalTransform(...)`）。
- 实际绘制时（`ItemStackRenderState.LayerRenderState.applyTransform`，补丁 `:221-243`）先应用烘焙模型 `display` 里的 `ItemTransform`，再 `localPose.mulPose(this.localTransform)`。也就是说 `transformation` 在物品渲染变换**之后**，与旧 special 渲染器里 `poseStack.pushPose()` 之后做的那串姿态处于同一位置。
- `MissingItemModel` 也带变换（`withTransform`）：某个条目烘焙失败时，交给 missing 模型的矩阵仍是组合后的值，不会丢掉祖先的变换。
- 05.md 注明：带子节点的类型（`range_dispatch`、`composite`、`select`、`condition`）的变换由子节点组合而来，`minecraft:bundle/selected_item` 例外。

## 3 对资源包的含义

- 旧包覆写了原版物品模型（`items/*.json`）时，82.0 里由 special 渲染器硬编码的姿态在 83.0 被原版搬进了同文件的 `transformation`。旧覆写没有这个字段，姿态就会丢；需要按 [special-renderers.md](special-renderers.md) 的等价值补上。JAR 差分确认受影响的原版文件正好是 67 个物品模型（README §1.2）。
- 旧包自己写的 `transformation`（82.0 不存在这个字段）只可能来自模组或未来版本，不属本节点。
- 字段对所有命名空间生效，但迁移只处理原版命名空间（红线 13）；自定义 special 渲染器 ID 不推测。

## 4 当前实现

`SpecialItemTransforms`（`core/src/main/java/top/syshub/viarp/convert/modern/SpecialItemTransforms.java`）：

- 只扫描 `items/*.json`，递归 `special`/`condition`/`select`/`range_dispatch`/`composite` 子树，并记录「祖先是否已有 transformation」。
- `shield`/`trident`/`conduit`：在无祖先变换、且 `special` 节点恰为 `base`+`type`+`model`、renderer 恰为 `type` 时，直接写 `transformation`。
- 其它类型按 §0 总表迁移或不动（详见 [special-renderers.md](special-renderers.md)）。
