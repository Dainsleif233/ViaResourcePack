# 1 → 2：模型 JSON、显示变换与渲染基准重定

本分卷覆盖模型解析、`Identifier` 命名空间、方块元素自动 UV、`display` 标签拆分、左右手四元数旋转以及原版各物品/实体渲染器的基准变换重定。

---

## 一、`Identifier` 默认命名空间修复

- 源码：`net/minecraft/resource/Identifier.java:46703–46714`（`splitIdentifier(String)`）

```diff
-      String[] strings = new String[]{null, string};
+      String[] strings = new String[]{"minecraft", string};
```

当资源 ID 字符串中不包含冒号 `:` 时，`splitIdentifier` 直接将数组第 0 位初始化为 `"minecraft"`，不再先置 `null` 再依赖构造器后续兜底。

---

## 二、`BlockModel` JSON 解析与继承规则放宽

- 源码：`net/minecraft/util/JsonUtils.java:48835–48870`、`net/minecraft/client/resource/model/BlockModel.java:18305–18490`、`net/minecraft/client/render/model/block/ModelBakery.java:16801–16815, 16848–16857`

### 1. 使用 `JsonUtils.fromJson` 统一反序列化
`JsonUtils` 新增：
- `fromJson(Gson, Reader, Class<T>)`：调用 `gson.getAdapter(class_).fromJson(reader)`，将 `IOException` 统一包装为 `JsonParseException` 抛出。
- `BlockModel.fromJson(Reader)` 由 `GSON.fromJson(reader, BlockModel.class)` 改用 `JsonUtils.fromJson(GSON, reader, BlockModel.class)`（`BlockModel.java:18349–18352`）。

### 2. 移除 `parent` 与 `elements` 的互斥检查（允许二者共存或同时缺省）
`1.8.8` 的 `BlockModel.Serializer.deserialize` 严格要求每个模型必须**二选一**：
```java
// 1.8.8（已删，BlockModel.java:18452–18460）
if (bl2 && bl) throw new JsonParseException("BlockModel requires either elements or parent, found neither");
if (!bl && !bl2) throw new JsonParseException("BlockModel requires either elements or parent, found both");
```
`15w31a` 完全删除上述两项校验，并在 `BlockModel` 内部调整为：
1. 允许同时指定 `"parent"` 与 `"elements"`：例如方块或物品模型可以继承父模型的 `display` / `textures`，同时定义自己的 `elements`。
2. `getElements()` 规则反转（`BlockModel.java:18386–18389`）：
   ```diff
   -      return this.hasParent() ? this.parent.getElements() : this.elements;
   +      return this.elements.isEmpty() && this.hasParent() ? this.parent.getElements() : this.elements;
   ```
   即：**自身非空 `elements` 会覆盖（而非叠加或被覆盖）父模型的 `elements`**；只有自身无 `elements` 时才沿 `parent` 继承。
3. 允许同时省略 `parent` 与 `elements`（如只带 `display` / `textures` / `overrides` 的中间模型或顶层模板，如新版 `item/generated` 所依赖的根模板结构）。`identifier` 在 `parent` 为空串时置 `null`（`BlockModel.java:18473`）。

> [!NOTE]
> 在 `ModelBakery.bakeWeightedModel`（`16769–16770`）与 `ModelBakery.bakeItemModels`（`16805–16806`）中新增前置检查：最终解析到的有效 `blockModel.getElements().isEmpty()` 为真时，会跳过烘焙并记录 `"Missing elements for: "` 警告（注意内置标记 `GENERATION_MARKER` 与 `BLOCK_ENTITY_MARKER` 在静态 JSON 网格 `MARKER_MODEL_MESH` 中自带一个 dummy `down` 面元，因此可通过此检查）。

### 3. 模型 JSON 新增 `"overrides"` 字段
- `BlockModel.GSON` 注册 `ItemOverride.Serializer`（`18337`），反序列化可选数组 `"overrides"`（`18477–18486`），并提供 `getOverrideModels()`、`getOverrides()` 与 `getItemOverrides()`。详情见 [item-predicates.md](item-predicates.md)。
- `ItemModelGenerator` 在由贴图生成立体物品模型时，也将原模型的 `overrides` 传给新生成的 `BlockModel`（`ItemModelGenerator.java:16336`）。

---

## 三、`BlockElement` 缺省自动 UV 生成修复

- 源码：`net/minecraft/client/resource/model/BlockElement.java:18269–18304`（`getTextureCoords(Direction)`）

当立方体某个面省略 `"uv"` 字段时，客户端会根据 `from` / `to` 坐标自动生成 4 元 UV `[u1, v1, u2, v2]`。`1.8.8 → 15w31a` 对各方向的分支作了彻底改写：

| 面方向 | `1.8.8` 自动 UV | `15w31a` 自动 UV | 实际影响 |
| --- | --- | --- | --- |
| `DOWN` | 无 `break` 落入 `UP`：`[from.x, from.z, to.x, to.z]` | `[from.x, 16 - to.z, to.x, 16 - from.z]` | 修正底面与顶面重复、Z 方向反转问题 |
| `UP` | `[from.x, from.z, to.x, to.z]` | `[from.x, from.z, to.x, to.z]` | 不变 |
| `NORTH` | 无 `break` 落入 `SOUTH`：`[from.x, 16 - to.y, to.x, 16 - from.y]` | `[16 - to.x, 16 - to.y, 16 - from.x, 16 - from.y]`（并作为 `default`） | 修正北面 X 镜像反转；消除非法方向导致 NPE |
| `SOUTH` | `[from.x, 16 - to.y, to.x, 16 - from.y]` | `[from.x, 16 - to.y, to.x, 16 - from.y]` | 不变 |
| `WEST` | `[from.z, 16 - to.y, to.z, 16 - from.y]` | `[from.z, from.y, to.z, to.y]` | **Y 坐标改为正序 `[from.y, to.y]`**（不再做 `16 - y` 翻转！） |
| `EAST` | 无 `break` 直接掉进 `default` 抛出 `NullPointerException` | `[16 - to.z, from.y, 16 - from.z, to.y]` | 从必然崩溃改为可用，Y 坐标同样采用 `[from.y, to.y]` |

**包迁移意义**：格式 `1` 资源包如果存在省略 `"uv"` 的自定义 `elements` 模型，其 `DOWN` / `NORTH` / `WEST` 面的贴图对齐在 `2` 中会发生变化（尤其是 `WEST` 面的垂直方向翻正）。

---

## 四、`ModelTransformations`（`display` 标签）与四元数变换

- 源码：`net/minecraft/client/resource/model/ModelTransformations.java:19095–19284`、`BlockModel.java:18420–18446`

### 1. JSON 键名变更与左手回退

`ModelTransformations.Type` 枚举和 JSON 反序列化字段变化（`19234–19284`）：

| `1.8.8` JSON 键 / 枚举 | `15w31a` JSON 键 / 枚举 | 回退规则 |
| --- | --- | --- |
| `"thirdperson"` (`THIRD_PERSON`) | `"thirdperson_righthand"` (`THIRD_PERSON_RIGHT_HAND`) | 缺省为 `ModelTransformation.NONE` |
| — | `"thirdperson_lefthand"` (`THIRD_PERSON_LEFT_HAND`) | **若缺省或为 `NONE`，直接复用 `thirdperson_righthand`**（`19245–19247`） |
| `"firstperson"` (`FIRST_PERSON`) | `"firstperson_righthand"` (`FIRST_PERSON_RIGHT_HAND`) | 缺省为 `ModelTransformation.NONE` |
| — | `"firstperson_lefthand"` (`FIRST_PERSON_LEFT_HAND`) | **若缺省或为 `NONE`，直接复用 `firstperson_righthand`**（`19251–19253`） |
| `"head"` / `"gui"` / `"ground"` / `"fixed"` | 不变 | 不变 |

- **重要**：旧键 `"thirdperson"` 和 `"firstperson"` 在 `15w31a` **完全不再读取**。如果旧包未升级而只带旧键，手部视角变换会静默退化为空变换（`ModelTransformation.NONE`）。
- 若在 JSON 中显式写了 `"thirdperson_righthand"` 却未写 `"thirdperson_lefthand"`，加载器会用右手定义填充左手槽位，并在渲染左手时开启镜像标志 `bl = true`。
- 注意 `BlockModel.getTransformations()`（`18420–18446`）对 8 个 `Type` 分别沿 `parent` 链逐项向上查找；例如子模型只写 `thirdperson_lefthand`、父模型写 `thirdperson_righthand`，最终会各自从父/子取到不同节点。

### 2. 平移与旋转公式重定（镜像 + 四元数）

对比 `ModelTransformations.apply(ModelTransformation, boolean bl)` 的新旧矩阵顺序（`19170–19207`）：

```java
// 1.8.8（无左手镜像参数，按 Y → X → Z 顺次调 GlStateManager.rotatef）
GlStateManager.translatef(t.x + translateX, t.y + translateY, t.z + translateZ);
GlStateManager.rotatef(r.y + rotateY, 0.0F, 1.0F, 0.0F);
GlStateManager.rotatef(r.x + rotateX, 1.0F, 0.0F, 0.0F);
GlStateManager.rotatef(r.z + rotateZ, 0.0F, 0.0F, 1.0F);
GlStateManager.scalef(s.x + scaleX, s.y + scaleY, s.z + scaleZ);
```

```java
// 15w31a（bl = 是否按左手镜像）
int i = bl ? -1 : 1;
GlStateManager.translatef(
   i * (translateX + modelTransformation.translation.x),
   translateY + modelTransformation.translation.y,
   translateZ + modelTransformation.translation.z
);
float f = rotateX + modelTransformation.rotation.x;
float g = rotateY + modelTransformation.rotation.y;
float h = rotateZ + modelTransformation.rotation.z;
if (bl) {
   g = -g;
   h = -h;
}
GlStateManager.multMatrix(makeRotationQuaternion(f, g, h));
GlStateManager.scalef(scaleX + modelTransformation.scale.x, scaleY + modelTransformation.scale.y, scaleZ + modelTransformation.scale.z);
```

其中 `makeRotationQuaternion(f, g, h)`（`19196–19207`）令半角 `x/2, y/2, z/2` 的正余弦为 `(l, m), (n, o), (p, q)`，构造：
`Quaternion(l*o*q + m*n*p,  m*n*q - l*o*p,  l*n*q + m*o*p,  m*o*q - l*n*p)`
对应欧拉角组合顺序 `R_x(f) * R_y(g) * R_z(h)` 的局部内蕴旋转（不同于 `1.8.8` 的 `R_y * R_x * R_z`），因此在三轴多于两个非零旋转分量同时存在时，即便数值完全照抄旧值，旋转结果也会不同。

当渲染左手物品时，`ItemInHandLayer`（`15851, 15878–15880`）和 `ItemInHandRenderer`（`12936`）均传 `bl = true`：
- X 轴平移取反（`i * translation.x`）；
- Y 轴、Z 轴旋转角取反（`g = -g; h = -h`），X 轴俯仰旋转不变；
- `scale` 三轴不取反。

---

## 五、各渲染器基准变换（Baseline Transform）全局重构

**为什么只把旧包的 `thirdperson`/`firstperson` 改名为 `*_righthand` 还不够？**
补丁实证表明，`15w31a` 同时把原本写死在 Java 渲染代码里的大批 `0.5F` / `2.0F` 缩放、模型中心偏移、GUI 默认视角旋转等「前置全局矩阵」移出渲染器、下放到 `item/generated` / `block/block` 等父模型 JSON 中：

| 渲染场景与类 | `1.8.8` 硬编码前置矩阵（已删或已改） | `15w31a` 新基准 | 对旧格式 1 自定义 `display` 值的影响 |
| --- | --- | --- | --- |
| **通用物品烘焙体** `ItemRenderer.renderItem` (`14556–14572`) | 进分支前全局 **`scalef(0.5, 0.5, 0.5)`**；自定义渲染支路里再做 `rotatef(180, 0,1,0)` + `translatef(-0.5, -0.5, -0.5)` | 全局 `scalef(0.5)` **整体删除**（放大 2 倍！）；`translatef(-0.5, -0.5, -0.5)` 移至分支外统一执行；移除自定义渲染 `180°` Y 旋转 | 几乎所有依赖旧 `ItemRenderer` 的场景基准尺寸翻倍，自定义渲染（箱子/旗帜/头颅）水平朝向变化 180° |
| **自定义头颅物品** `BlockEntityItemRenderer` (`14043–14051`) | 对 `SkullRenderer` 先做 `translatef(-0.5, 0, -0.5)` 和 **`scalef(2.0, 2.0, 2.0)`** | 这两句**全部移除**，配合 `ItemRenderer` 去掉外层 `0.5F` 缩放重新配平 | 自定义替换 `skull_*.json` 的 `display` 缩放若为兼容旧 `2.0 * 0.5` 而调小/放大，需要重新核对 |
| **地面掉落物** `ItemEntityRenderer` (`14380–14382`) | 应用 `Type.GROUND` 之前额外 `scalef(0.5, 0.5, 0.5)` | 该 `scalef(0.5)` **删除**，直接 `bakedModel.getTransformations().apply(Type.GROUND)` | 与 `ItemRenderer` 去掉 `0.5F` 叠加后，地面掉落物实际基准变为旧版的 **4 倍**（由 `0.5 * 0.5 = 0.25` 变为 `1.0`，再由 `block.json` 的 `ground` 设 `0.25` 补回） |
| **GUI 槽位物品** `ItemRenderer.prepareGuiItemRender` (`14732–14749`) | `scalef(1, 1, -1)`、`scalef(0.5, 0.5, 0.5)`；3D 方块硬编码 `scalef(40)` + **`rotateX(210°)` + `rotateY(-135°)`**；2D 物品硬编码 `scalef(64)` + `rotateX(180°)` | 统一替换为 `scalef(1, -1, 1); scalef(16, 16, 16);`，不再硬编码视角旋转与 `40/64` 缩放 | **高度破坏性**：旧方块模型若未写 `"gui"` 变换，1.9 若没有新原版 `block.json` 提供的 `gui` 默认值或写了自定义 `"gui"` 值，在物品栏里会呈现正俯视平视且比例失常 |
| **实体第三人称手持** `ItemInHandRenderer.render` + `ItemRenderer.prepareInHand` + `ItemInHandLayer` (`12504–12516`, `14607–14624`, `15845–15883`) | 3D 物品在 `ItemInHandRenderer` 乘 **`scalef(2, 2, 2)`**；非 3D 物品在 `prepareInHand` 乘 **`scalef(2, 2, 2)`**；`ItemInHandLayer` 对 `BlockItem && renderType == 2` 做特判平移/旋转/`scalef(-0.375, -0.375, 0.375)` | **全部删除上述三套分支与 `2.0F` 缩放**；`ItemInHandLayer` 统一：`translateArm` → 潜行 Y+0.2 → `rotatef(-90°, 1,0,0)` → `rotatef(180°, 0,1,0)` → `translatef(±0.0625, 0.125, -0.625)` → `render(..., bl)` | 2D 与 3D 物品统一走实体手臂新局部坐标系，原本面向旧手臂坐标系和 `0.5*2.0` 的 `thirdperson` 参数全部偏移 |
| **第一人称手持** `ItemInHandRenderer.renderHandInFirstPerson` (`12768–12942`) | 通用态固定平移 `(0.56, -0.52, -0.72)` + `rotateY(45°)` + **`scalef(0.4, 0.4, 0.4)`**；挥臂/格挡/拉弓各自硬编码不同旋转偏置 | 拆出 `setupArmState`（平移 `(i*0.56, -0.52+f*-0.6, -0.72)`）与 `applyFirstPersonTransform`（移除 `scalef(0.4)` 并在末尾**追加 `rotatef(i*-45°, 0,1,0)`** 抵消初始 `45°`）；拉弓与剑格挡旋转常量整套重调（`BLOCK` 用 `-102.25° / 13.365° / 78.05°`；`BOW` 用 `-13.935° / 35.3° / -9.785°` 等），再传 `FIRST_PERSON_RIGHT_HAND` / `FIRST_PERSON_LEFT_HAND` | 旧 `firstperson` 数值没有乘以 `2.5x`（`0.4 -> 1.0`）且方向少抵消 45°，直接平移到 `firstperson_righthand` 会明显偏大且朝向倾斜 |
| **女巫手持物品层** `WitchItemInHandLayer` (`16017–16018`) | 传 `Type.THIRD_PERSON` | 改为 `Type.THIRD_PERSON_RIGHT_HAND` | 跟随 `thirdperson` 拆分 |
| **生物头部穿戴物品** `WornSkullLayer` (`16081–16112`) | `if (item instanceof BlockItem)` 才以 `Type.HEAD` 渲染头戴模型 | 改为 `if (!(item instanceof ArmorItem) || ((ArmorItem)item).getSlot() != EquipmentSlot.HEAD)`（同时处理 `Items.SKULL` 新增量） | 任何普通非头盔物品（如鱼、末地烛等带 `head` 显示标签的模型）通过指令戴到头上时现在都能渲染 |
| **展示框内物品** `ItemFrameRenderer` (`14444–14448`) | `scalef(0.5, 0.5, 0.5)`，对非 `isGui3d` 或 `SkullItem` 旋转 `180°`，调用 `Type.FIXED` | 保留 `0.5F` 缩放、非 3D/`SkullItem` `180°` 旋转和 `Type.FIXED`，但叠加 `ItemRenderer.renderItem` 移除自身 `0.5F` 的效果 | 展示框内的所有普通物品实际显示基准随 `ItemRenderer` 放大为 2 倍（由新 `fixed` 数值补偿） |
| **抛射物精灵** `ItemSpriteRenderer` (`14876–14881`) | `scalef(0.5, 0.5, 0.5)` + `Type.GROUND` | 自身 `0.5F` 未删，仅修复第三人称前视角 `cameraPitch` 乘 `-1`；但内层 `ItemRenderer.renderItem` 去掉了 `0.5F` | 末影珍珠/雪球/鸡蛋等投掷物实体的大小基准也受 `ItemRenderer` 影响 |

> [!IMPORTANT]
> 由于上述全局变换下沉，**格式 1 包中若自定义的物品/方块模型写了 `display` 区块，不存在纯代数“改名无损等价转换”**：除非把包内旧 `builtin/generated`、未覆盖的默认模型与 `display` 共同置于新基准下重新校对，否则只做字段改名必然与 1.8.8 视觉有所差异（这也是 ViaResourcePack 在 [classic-pack-formats.md](../../research/classic-pack-formats.md) 中对自定义 `display` 保留并告警的原因）。
