# special 渲染器的姿态搬移与新字段

83.0 把多个 special 渲染器里硬编码的 `PoseStack` 姿态删掉，改为由物品模型 JSON 的 `transformation` 字段提供；原版的物品模型由数据生成器重新生成。下表是补丁里的证据汇总，数值以 83.0 的生成器为准。

> 下表数值已在 26.1-snapshot-10/11 客户端 JAR 上核对（§1.2 的资产差分）：内容变化的 67 个原版物品模型恰好是 shield/trident/conduit/头/铜傀儡雕像/旗帜/床/潜影盒，`chest`、`standing_sign`、`hanging_sign`、`decorated_pot` 的物品模型没有变化。
>
> `Transformation` 在补丁里的调用位置语义是 `(translation, left_rotation, scale, right_rotation)`，例如 `new Transformation(null, null, new Vector3f(1,-1,-1), null)` 是 scale `(1,-1,-1)`、`new Transformation(new Vector3f(0.5,0.5,0.5), null, null, null)` 是 translation `(0.5,0.5,0.5)`。

## 0 总表

| special 类型 | 82.0 渲染器里被删除的姿态 | 83.0 原版物品模型里的等价 `transformation` | 新字段（默认值） | 当前实现 |
| --- | --- | --- | --- | --- |
| `shield` | `scale(1,-1,-1)` | `scale(1,-1,-1)`（放在 `condition` 上） | 无 | **已迁移** |
| `trident` | `scale(1,-1,-1)` | `scale(1,-1,-1)`（放在 `condition` 上） | 无 | **已迁移** |
| `conduit` | `translate(0.5,0.5,0.5)` | `translation(0.5,0.5,0.5)` | 无 | **已迁移** |
| `head` / `player_head` | `translate(0.5,0,0.5)` + `scale(-1,-1,1)` | `translation(0.5,0,0.5)` + `left_rotation rotationX(π)` | 无 | **已迁移** |
| `copper_golem_statue` | `translate(0.5,1.5,0.5)` + `scale(-1,-1,1)` | STANDING：`translation(0.5,1.5,0.5)` + `scale(1,-1,-1)`；SITTING 分支不加 | 无 | **已迁移**（只加 standing） |
| `banner` | `translate(0.5,0,0.5)` + `scale(0.6666667,-0.6666667,-0.6666667)` | `freeTransformations(0)`，角度 0 时同上 | `attachment`（`ground`） | **已迁移** |
| `bed` | 整张床：head + foot（foot 再 `translate(0,0,-1)`） | `composite`：head = `BedRenderer.modelTransform(SOUTH)`，foot = `translate(0,0,-1)` 复合 head | `part`（**必填**） | **已迁移**（改写为 composite；无法安全拆分时补 `part: head` 并告警） |
| `shulker_box` | `translate(0.5,0.5,0.5)`·`scale(0.9995)`·方向旋转·`scale(1,-1,-1)`·`translate(0,-1,0)` | `ShulkerBoxRenderer.modelTransform(orientation)`，orientation 默认 `up` | `orientation` **移除** | **已迁移**（up/缺省；其它方向告警并保留字段） |
| `chest` | 无 | 无 | `chest_type`（`single`） | 不处理（正确） |
| `standing_sign` | 无（只有 `getExtents` 里有 `applyInHandTransforms`） | 无 | `attachement`（`ground`，原版拼写） | 不处理（姿态未变） |
| `hanging_sign` | 无（只有 `getExtents` 里有 `translateBase`+`scale`） | 无 | `attachment`（`ceiling_middle`） | 不处理（姿态未变） |
| `decorated_pot` | 无 | 无（生成器传 `Optional.empty()`） | 无 | 不处理（正确） |
| `bell` / `book` | 新类型，82.0 不存在 | — | `book`：`open_angle`、`page1`、`page2` | 不处理（正确） |

## 1 已迁移的三种

- `ShieldSpecialRenderer.DEFAULT_TRANSFORMATION`（补丁 `:16359`）= `new Transformation(null, null, new Vector3f(1,-1,-1), null)`。
- `TridentSpecialRenderer.DEFAULT_TRANSFORMATION`（`:16889`）相同。
- `ConduitRenderer.DEFAULT_TRANSFORMATION`（`:12161`）= `new Transformation(new Vector3f(0.5,0.5,0.5), null, null, null)`。
- 生成器：`ItemModelGenerators` 把 shield/trident 的变换挂在 `condition` 上（`:1309`、`:1319`），conduit 挂在 `special` 上（`:1244`）。
- 当前实现把它直接写在 `special` 叶子上；因为组合是 `compose(祖先, 自己)`，视觉结果相同。

## 2 头骨与玩家头

- 旧渲染（删除行）：`poseStack.translate(0.5, 0.0, 0.5); poseStack.scale(-1.0F, -1.0F, 1.0F);`
- 83.0 生成器（`BlockModelGenerators`，补丁 `:932-934`）：

  ```java
  private static final Transformation SKULL_TRANSFORM = new Transformation(
     new Vector3f(0.5F, 0.0F, 0.5F), new Quaternionf().rotationX((float) Math.PI), null, null
  );
  ```

  即 translation `(0.5,0,0.5)`、left_rotation 绕 X 轴 180°、scale 缺省。`player_head` 与 `head`/`skull` 都用它（`:294-301`）。
- 迁移：给 `head`/`player_head`/`skull` 的 `special` 叶子写 translation `[0.5,0,0.5]` + left_rotation `[1,0,0,0]`（绕 X 轴 180°；JAR 里是 `[1.0,0.0,0.0,-0.0]`）。

## 3 铜傀儡雕像

- 旧渲染（删除行）：`translate(0.5,1.5,0.5)` + `scale(-1,-1,1)`。
- 83.0 生成器（补丁 `:1171`）只给 STANDING 姿态加：

  ```java
  new Transformation(new Vector3f(0.5F, 1.5F, 0.5F), null, new Vector3f(1.0F, -1.0F, -1.0F), null)
  ```

  `select` 的其它姿态分支（SITTING 等）不加变换。
- 迁移：只对默认/STANDING 分支写；对姿态 `select` 的其它分支保持不动。当前实现按叶子判断 `pose`，只给 `standing`（或缺省）加变换。

## 4 旗帜

- `BannerRenderer` 新增 `MODEL_SCALE = (0.6666667,-0.6666667,-0.6666667)`、`MODEL_TRANSLATION = (0.5,0,0.5)`，以及
  `modelTransformation(angle) = Transformation(MODEL_TRANSLATION, rotationY(-angle), MODEL_SCALE, null)`。
- 物品模型生成器用 `BannerRenderer.TRANSFORMATIONS.freeTransformations(0)`（补丁 `:1186`），角度 0 即 translation `(0.5,0,0.5)` + scale `(0.6666667,-0.6666667,-0.6666667)`。
- `attachment` 可选，默认 `ground`，与旧物品渲染一致，不需要写。

## 5 床（唯一会加载失败的）

- `BedSpecialRenderer.Unbaked`（补丁 `:15802`）：`BedPart.CODEC.fieldOf("part")`，**没有默认值**。82.0 的 `{"type":"minecraft:bed","texture":...}` 在 83.0 无法解码，条目烘焙失败后回退到 missing 模型。
- 旧渲染一次画两半：`submitPiece(headModel, SOUTH, translateZ=false)` + `submitPiece(footModel, SOUTH, translateZ=true)`，姿态为
  `translate(0, 0.5625, translateZ ? -1 : 0) · rotateX(90) · translate(0.5,0.5,0.5) · rotateZ(180 + direction.toYRot()) · translate(-0.5,-0.5,-0.5)`。
- 83.0 生成器（补丁 `:1213-1217`）：

  ```java
  Transformation headTransformation = BedRenderer.modelTransform(Direction.SOUTH);
  Unbaked headPart = ItemModelUtils.specialModel(baseModel, headTransformation, new BedSpecialRenderer.Unbaked(dyeColor, BedPart.HEAD));
  Transformation footTransformation = new Transformation(new Vector3f(0.0F, 0.0F, -1.0F), null, null, null).compose(headTransformation);
  Unbaked footPart = ItemModelUtils.specialModel(baseModel, footTransformation, new BedSpecialRenderer.Unbaked(dyeColor, BedPart.FOOT));
  this.itemModelOutput.accept(bedItem, ItemModelUtils.composite(headPart, footPart));
  ```

  其中 `BedRenderer.modelTransform(direction)` = `translate(0,0.5625,0) · rotateX(90) · rotateAround(rotateZ(180 + direction.toYRot()), 0.5,0.5,0.5)`。
- 迁移配方：把 bed 叶子替换为 `composite`，两个子叶子都保留原来的 `base`/`texture`，分别写 `part: head` / `part: foot` 与对应变换。
- JAR 实测（26.1-snapshot-11 的 `red_bed.json`）：head = translation `[0.99999994,0.5625,0.99999994]` + left_rotation `[0,-0.70710677,0.70710677,0]`（绕轴 `(0,-√2/2,√2/2)` 180°）+ scale ≈ 1；foot = 同旋转同 scale、translation `[0.99999994,0.5625,-5.9604645E-8]`。与生成器矩阵的分解一致（浮点误差来自矩阵分解）。
- 如果结构不能安全替换（例如 bed 叶子在 `select` 里且带有额外字段），至少补 `part: head` 让它能加载，并告警说明只渲染半张床。

## 6 潜影盒

- `orientation` 从 `ShulkerBoxSpecialRenderer.Unbaked` 移除（补丁 `:16446-16450`；旧字段 `Direction.CODEC.optionalFieldOf("orientation", Direction.UP)`）。未知字段被 codec 忽略，不会报错，但姿态丢失。
- 旧渲染姿态 = `translate(0.5,0.5,0.5) · scale(0.9995) · direction.getRotation() · scale(1,-1,-1) · translate(0,-1,0)`。
- 83.0 生成器给物品模型写 `ShulkerBoxRenderer.modelTransform(orientation)`（`:1118`、`:6770-6777`）。
- 对默认 `up`：JAR 实测 translation `[0.5,1.4995,0.5]` + left_rotation `[1,0,0,0]`（绕 X 180°）+ scale `[0.9995,0.9995,0.9995]`；与 `diag(0.9995,-0.9995,-0.9995)` 是同一个矩阵。
- 对其它方向：矩阵里含 `direction.getRotation()`，没有 JAR 实测值可对照；当前实现只核实了 `up`，其它方向保留 `orientation` 字段并告警，不猜测姿态。
- 迁移：`orientation` 缺失或为 `up` 时写 UP 变换并删掉字段；其它方向保持原样并告警。

## 7 标志与告示牌（不需要迁移）

- `StandingSignSpecialRenderer.submit` 在 82.0 里就只调用 `SignRenderer.submitSpecial(...)`，没有任何姿态；被删除的 `SignRenderer.applyInHandTransforms(poseStack)` 只出现在 `getExtents`。
- `HangingSignSpecialRenderer` 同理：被删除的 `translateBase(poseStack, 0.0F)`、`scale(1,-1,-1)` 只在 `getExtents`。
- `attachment` 字段（`standing_sign` 拼作 `attachement`）只用于选择模型层，默认值与旧行为一致。
- 结论：当前实现对这两种类型不处理也不告警（红线 15：没有未完成的迁移就不要告警）。

## 8 其它

- `chest`：`chest_type` 可选、默认 `single`（补丁 `:16020`）；旧物品模型没有该字段，默认值就是旧行为。
- `decorated_pot`：生成器显式传 `Optional.empty()`，没有变换。
- `bell`、`book`：83.0 新增的 special 类型；`book` 有 `open_angle`、`page1`、`page2`。旧包不可能引用，红线 12 不处理。
