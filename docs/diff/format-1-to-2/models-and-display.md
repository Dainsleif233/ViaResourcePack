# 1 → 2：模型 JSON、显示变换与渲染基准重定

> 依据源码补丁：[1.8.9@mcp..1.9@mcp.patch](../../../refer/diff/1.8.9@mcp..1.9@mcp.patch)
> 核心涉及文件：
> - 模型解析与反序列化：
>   - `net/minecraft/util/ResourceLocation.java`（默认命名空间）
>   - `net/minecraft/client/renderer/block/model/ModelBlock.java`（JSON 模型定义）
>   - `net/minecraft/client/renderer/block/model/FaceBakery.java`（自动 UV 算法）
>   - `net/minecraft/client/renderer/block/model/ModelBakery.java`（模型加载与烘焙管线）
> - 显示变换与视角控制：
>   - `net/minecraft/client/renderer/block/model/ItemCameraTransforms.java`（`display` 标签与 9 大视角枚举）
>   - `net/minecraft/client/renderer/block/model/ItemTransformVec3f.java`（三维平移/旋转/缩放向量）
> - 物品与手持渲染器基准重定：
>   - `net/minecraft/client/renderer/RenderItem.java`（物品全局渲染器）
>   - `net/minecraft/client/renderer/ItemRenderer.java`（第一人称手持渲染器）
>   - `net/minecraft/client/renderer/entity/layers/LayerHeldItem.java`（第三人称手持盔甲层）

---

## 一、 `ResourceLocation` 默认命名空间规范化

在 1.8.9 中，`ResourceLocation` 在解析未带冒号 `:` 的字符串时，允许命名空间字段临时处于 `null` 状态，并在后续调用中依赖特定上下文填补。

在 1.9 中，`ResourceLocation.splitObjectName(String)` 确立了严格的规范化语义：
```java
// ResourceLocation.java:18–24
protected static String[] splitObjectName(String string) {
-  String[] strings = new String[]{null, string};
+  String[] strings = new String[]{"minecraft", string};
   int i = string.indexOf(58);
   if (i >= 0) {
      strings[1] = string.substring(i + 1, string.length());
      if (i > 1) {
         strings[0] = string.substring(0, i);
      }
   }
   return strings;
}
```
未显式指明命名空间的模型引用（如 `"parent": "item/generated"`）在构造时即被绝对绑定至 `"minecraft"` 域，彻底杜绝了空指针与跨域寻址歧义。

---

## 二、 `ModelBlock` JSON 解析放宽与继承规则重构

### 1. 统一由 `JsonUtils` 接入类型适配器
在 1.9 中，`ModelBlock.deserializeModel(Reader)` 彻底废弃了直接调用裸 `Gson.fromJson` 的做法，改用具有严格格式校验与异常捕获的 `JsonUtils.fromJson`。任何不符合 JSON 语法的语法错误（如缺少右括号、多余逗号）都会被立即包装为结构化的 `JsonParseException` 并附带文件定位信息。

### 2. 移除 `parent` 与 `elements` 的互斥断言
- **1.8.9 旧版规则**：`ModelBlock` 在反序列化完成后执行严格校验——若模型既包含 `"parent"` 又包含 `"elements"`，直接抛出 `JsonParseException("User-defined models cannot have both parent and elements")`；
- **1.9 新版规则**：**彻底删除了该互斥校验**。子模型允许在继承父模型属性（如 `textures`、`display`、`ambientocclusion`）的同时，显式定义自己专属的 `elements` 立方体网格。子模型的 `elements` 会在烘焙时覆盖父模型的几何体，极大地丰富了模型继承树的灵活性。

### 3. 模型 JSON 正式引入 `"overrides"` 数组
`ModelBlock` 的字段集合中新增了 `List<ItemOverride> overrides`，并配套注册了反序列化适配器，使得模型文件不仅能定义静态几何体，还能通过谓词条件动态调度子模型（详见 [item-predicates.md](item-predicates.md)）。

---

## 三、 `FaceBakery` 自动 UV 计算修复

在方块元素面定义（`faces`）中，若资源包作者省略了显式的 `"uv": [x1, y1, x2, y2]` 字段，客户端需要根据元素立方体的起始坐标（`from`）与终止坐标（`to`）自动计算 UV。

在 1.8.9 中，针对 `WEST`、`EAST`、`DOWN` 与 `NORTH` 面的缺省 UV 生成存在轴向对齐偏差，导致部分无 UV 声明的模型表面贴图发生拉伸或颠倒。

在 1.9 的 `FaceBakery.getFaceUV` 中，重新对齐了各面的空间投影算法：
```java
switch (enumFacing) {
   case DOWN:
      return new float[]{from.x, 16.0F - to.z, to.x, 16.0F - from.z};
   case UP:
      return new float[]{from.x, from.z, to.x, to.z};
   case NORTH:
      return new float[]{16.0F - to.x, 16.0F - to.y, 16.0F - from.x, 16.0F - from.y};
   case SOUTH:
      return new float[]{from.x, 16.0F - to.y, to.x, 16.0F - from.y};
   case WEST:
      return new float[]{from.z, 16.0F - to.y, to.z, 16.0F - from.y};
   case EAST:
      return new float[]{16.0F - to.z, 16.0F - to.y, 16.0F - from.z, 16.0F - from.y};
}
```

---

## 四、 `ItemCameraTransforms`（`display` 标签）与四元数变换体系

这是 1.9 模型系统对旧资源包**破坏性最强**的变动之一。

### 1. 反序列化器对旧键名的彻底废弃（`ItemCameraTransforms.Deserializer`）

比对 1.9 的反序列化实现源码：
```java
public ItemCameraTransforms deserialize(JsonElement jsonElement, ...) {
   JsonObject jsonObject = jsonElement.getAsJsonObject();
   // 仅反序列化带 _righthand 与 _lefthand 的专职键名！
   ItemTransformVec3f thirdperson_right = this.getTransform(..., jsonObject, "thirdperson_righthand");
   ItemTransformVec3f thirdperson_left  = this.getTransform(..., jsonObject, "thirdperson_lefthand");
   if (thirdperson_left == ItemTransformVec3f.DEFAULT) {
      thirdperson_left = thirdperson_right; // 左手缺省时自动回退右手！
   }

   ItemTransformVec3f firstperson_right = this.getTransform(..., jsonObject, "firstperson_righthand");
   ItemTransformVec3f firstperson_left  = this.getTransform(..., jsonObject, "firstperson_lefthand");
   if (firstperson_left == ItemTransformVec3f.DEFAULT) {
      firstperson_left = firstperson_right; // 左手缺省时自动回退右手！
   }

   ItemTransformVec3f head   = this.getTransform(..., jsonObject, "head");
   ItemTransformVec3f gui    = this.getTransform(..., jsonObject, "gui");
   ItemTransformVec3f ground = this.getTransform(..., jsonObject, "ground");
   ItemTransformVec3f fixed  = this.getTransform(..., jsonObject, "fixed");

   return new ItemCameraTransforms(thirdperson_left, thirdperson_right, 
                                   firstperson_left, firstperson_right, 
                                   head, gui, ground, fixed);
}
```

#### 源码破坏性实证：
- **旧键完全被无视**：反序列化器**彻底删除了对 `"thirdperson"` 与 `"firstperson"` 的读取**；
- 若 format 1 旧包未迁移该字段，1.9 客户端解析结果恒为 `ItemTransformVec3f.DEFAULT`（全 0 无偏移、无旋转、1.0 缩放）；
- 最终导致旧包定制的物品在第三人称手持与第一人称手持视角下**完全失去预期的握持角度**，穿模或悬空卡在视野中心。

### 2. `TransformType` 扩展为 9 大视角枚举
1.9 将原本的 6 种视角重构为 9 种，精细化支持双持与场景展示：
- `NONE`：无变换；
- `THIRD_PERSON_LEFT_HAND`：第三人称左手手持；
- `THIRD_PERSON_RIGHT_HAND`：第三人称右手手持；
- `FIRST_PERSON_LEFT_HAND`：第一人称左手手持；
- `FIRST_PERSON_RIGHT_HAND`：第一人称右手手持；
- `HEAD`：戴在玩家头部；
- `GUI`：物品栏与界面槽位渲染；
- `GROUND`：作为掉落物在地面渲染（`RenderEntityItem`）；
- `FIXED`：展示在物品展示框内（`RenderItemFrame`）。

### 3. 左手轴向镜像与内蕴四元数旋转矩阵
在实际应用矩阵变换时，`applyTransformSide` 对左手实施了 X 轴向平移反转：
```java
public static void applyTransformSide(ItemTransformVec3f transform, boolean isLeftHand) {
   if (transform != ItemTransformVec3f.DEFAULT) {
      int sideFactor = isLeftHand ? -1 : 1;
      GlStateManager.translate(
         sideFactor * (offsetTranslateX + transform.translation.x),
         offsetTranslateY + transform.translation.y,
         offsetTranslateZ + transform.translation.z
      );
      // 欧拉角转内蕴四元数（Quaternion），杜绝万向节死锁
      Quaternion quaternion = makeQuaternion(
         transform.rotation.x + offsetRotationX,
         sideFactor * (transform.rotation.y + offsetRotationY),
         sideFactor * (transform.rotation.z + offsetRotationZ)
      );
      // 应用四元数旋转矩阵并执行各轴缩放...
   }
}
```

---

## 五、 各渲染器基准变换（Baseline Transform）全局重构

在 1.8.9 中，由于模型 `display` 系统尚不完善，原版在各大渲染器中硬编码了大量的缩放与旋转常量（如手持时缩放 `0.5F`、GUI 槽位放大 `40.0F` 等）。

在 1.9 中，原版将渲染控制权彻底下放给模型本身，全局移除了这些硬编码：
1. **`RenderItem.java`**：
   - 彻底移除了 1.8.9 中的硬编码 GUI 缩放比例，改为统一调用 `transformModel.applyTransform(ItemCameraTransforms.TransformType.GUI)`；
   - 掉落物渲染改由 `GROUND` 变换驱动，展示框改由 `FIXED` 变换驱动；
2. **`ItemRenderer.java`（第一人称手持）**：
   - 删除了第一人称绘制时的硬编码矩阵乘法，完全由 `FIRST_PERSON_RIGHT_HAND` / `LEFT_HAND` 驱动；
   - 原版内置的生成类父模型（如 `builtin/generated`、`builtin/compass`）被正式搬迁至 `assets/minecraft/models/item/generated.json` 与 `handheld.json`，基准变换被固化在父模型 JSON 的 `display` 块内。

---

## 六、 ViaResourcePack `case 2` 的工程实现

在 [ClassicPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java#L125-L165) 中，模组针对模型系统实施了全套自动化修复：
1. **显示标签改名**：
   扫描所有 `models/**/*.json`，检测到 `firstperson` 或 `thirdperson` 时，自动将其值安全迁移至对应的 `*_righthand`；
2. **左手缺省安全诊断**：
   若模型未提供独立的 `*_lefthand`，模组利用原版的右手回退特性，记录 `warnFormat(2, file, view + " 无独立左手变换；使用客户端右手回退，未推测镜像参数")`，绝不盲目反推修改几何数值；
3. **父模型路径平滑迁移**：
   将已废弃的 `builtin/generated` 自动重写为 `item/generated`（以及钓竿 `item/handheld_rod` 等），保全旧模型的继承链。
