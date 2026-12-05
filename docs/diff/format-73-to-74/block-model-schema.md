# 方块模型 Schema：rotation 欧拉角与 variant z 旋转

> 依据：`refer/diff/73.0-74.0.patch` 的 `BlockElement.java`（:3292-3435）、`BlockElementRotation.java`（:3437-3529）、`Variant.java`（:4066-4129）、`VariantMutator.java`（:4131-4138）。双端 JAR 中 2,390 个原版方块模型逐个数过：欧拉旋转 0 处、单轴旋转 267 处；blockstate 中没有 `z` 字段。

## 1. 元素 rotation 的解析

旧解析器（25w45a）只认 `axis`+`angle`：

- `origin` 乘 0.0625 后交给 `BlockElementRotation`；
- `angle` 绝对值超过 45 直接抛 `JsonParseException("Invalid rotation " + f + " found, only values in [-45,45] range allowed")`。

新解析器（25w46a，补丁 :3353-3395）：

| 输入 | 行为 |
| --- | --- |
| 没有 `rotation` | 返回 `null` |
| 有 `axis` 或 `angle` | 走旧路径：`getAxis` + `GsonHelper.getAsFloat("angle")`，**不再校验 45°** |
| 没有 `axis`/`angle`，但有 `x`/`y`/`z` 任一 | 读三个可选浮点（缺省 0）构造 `EulerXYZRotation` |
| 两者都没有 | 抛 `"Missing rotation value, expected either 'axis' and 'angle' or 'x', 'y' and 'z'"` |

因此同时写了两套字段时旧字段优先。`from`/`to` 的边界值仍为 [-16, 32]（未变），只是错误文本从固定的 `'from'`/`'to'` 改为按字段名拼接（补丁 :3402-3430）。

## 2. BlockElementRotation 的重构

旧 record：`(Vector3fc origin, Axis axis, float angle, boolean rescale, Matrix4fc transform)`。
新 record：`(Vector3fc origin, RotationValue value, boolean rescale, Matrix4fc transform)`，其中 `RotationValue` 是只有一个 `transformation()` 方法的接口：

- `EulerXYZRotation(x, y, z)`：`new Matrix4f().rotationZYX(z, y, x)`（度转弧度）。`rotationZYX` 的参数顺序是 Z、Y、X，即先绕 Z、再绕 Y、最后绕 X，等价于矩阵 `Rz * Ry * Rx`。
- `SingleAxisRotation(axis, angle)`：角度为 0 时返回单位矩阵，否则绕轴正方向旋转。

`computeTransform`（:3461-3469）先取 `value.transformation()`，当 `rescale` 为真且矩阵非单位矩阵时再乘 `computeRescale`：

```java
for each axis A: dir = matrix.transformDirection(A.unit); scale[A] = 1 / max(|dir.x|, |dir.y|, |dir.z|)
```

旧公式只对单轴旋转生效：`h = 1/cos(|angle|)`，绕 X 时缩放 `(1, h, h)`，绕 Y 时 `(h, 1, h)`，绕 Z 时 `(h, h, 1)`。

**旧包等价性**：对于旧的合法范围（绝对值 ≤ 45°），`cos ≥ sin`，新公式的最大分量恒为 `cos`，结果与旧公式完全相同；只有原本被拒绝的大于 45° 的单轴角度才会出现差异。多轴欧拉旋转是旧包不可能写出的新组合。

## 3. blockstate variant 的 z 旋转

`Variant.SimpleModelState` 从 `(Quadrant x, Quadrant y, boolean uvLock)` 变为 `(Quadrant x, Quadrant y, Quadrant z, boolean uvLock)`：

- `MAP_CODEC` 增加 `Quadrant.CODEC.optionalFieldOf("z", Quadrant.R0)`（补丁 :4097）；
- `asModelState()` 从 `BlockModelRotation.get(OctahedralGroup.fromXYAngles(x, y))` 改为 `BlockModelRotation.get(Quadrant.fromXYZAngles(x, y, z))`（:4105-4108）；
- `Variant.withZRot`（:4080-4082）与 `VariantMutator.Z_ROT`（:4138）补上 mutator 入口。

**组合顺序**：在 26.1 的 `com.mojang.math` 库字节码上核对，`Quadrant.fromXYAngles(x, y)` 是 `rotationY.compose(rotationX)`，`Quadrant.fromXYZAngles(x, y, z)` 是 `rotationZ.compose(rotationY.compose(rotationX))`。所以 `z = R0` 时新公式退化为旧公式，已有的 x/y 组合语义不变。`com.mojang.math` 不随客户端 JAR 分发，25w46a 的库版本无法直接反编译，这一条是跨版本库证据而非 25w46a 本体的反编译。

## 4. 红线判定

| 变更 | 红线 12（只迁移既有内容的定义变更） | 红线 13（增删改挪） | 结论 |
| --- | --- | --- | --- |
| `rotation` 接受 x/y/z | 新增字段，不是既有内容定义变化 | **增**：不处理，旧字段优先 | 不迁移 |
| 取消 45° 限制 | 旧包原本非法的写法现在合法 | 放宽，不涉及文件改写 | 不迁移 |
| variant `z` | 新增可选字段，缺省 R0 | **增**：不处理 | 不迁移 |

## 5. 项目实现

`PackFormatHistory` 的 `FORMATS` 含 74，`ModernPackUpgrades` 没有 74 分支 ⇒ pass-through。74.0 的这两项都只是新增能力，旧包无需改写；项目也不需要为它们生成任何文件。
