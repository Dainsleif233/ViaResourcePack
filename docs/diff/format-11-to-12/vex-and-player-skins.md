# 恼鬼模型重做与默认玩家皮肤扩充（Format 11 → 12）

在 22w45a（Format 12）中，Mojang 对经典生物**恼鬼（Vex）**进行了自 1.11 引入以来的首次全面重构，同时为未设置自定义皮肤的玩家大幅丰富了默认形象库。

---

## 1. 恼鬼（Vex）模型与 UV 全量重构

### 1.1 源码差异事实
在 22w44a 及更早版本中，恼鬼本质上是一个缩小的粗糙人形生物（直接继承 `HumanoidModel<Vex>`，在渲染器中整体缩放 0.4 倍）。
在 22w45a（补丁行 3770-3940，4494-4530）中，Mojang 将其彻底改写为与 1.19 悦灵（Allay）相同架构的层级模型：

```diff
diff --git a/net/minecraft/client/model/VexModel.java b/net/minecraft/client/model/VexModel.java
--- a/net/minecraft/client/model/VexModel.java
+++ b/net/minecraft/client/model/VexModel.java
-public class VexModel extends HumanoidModel<Vex> {
+public class VexModel extends HierarchicalModel<Vex> implements ArmedModel {
...
-      return LayerDefinition.create(meshDefinition, 64, 64);
+      return LayerDefinition.create(meshDefinition, 32, 32);
```

```diff
diff --git a/net/minecraft/client/renderer/entity/VexRenderer.java b/net/minecraft/client/renderer/entity/VexRenderer.java
--- a/net/minecraft/client/renderer/entity/VexRenderer.java
+++ b/net/minecraft/client/renderer/entity/VexRenderer.java
-public class VexRenderer extends HumanoidMobRenderer<Vex, VexModel> {
+public class VexRenderer extends MobRenderer<Vex, VexModel> {
...
-   protected void scale(Vex vex, PoseStack poseStack, float f) {
-      poseStack.scale(0.4F, 0.4F, 0.4F);
-   }
```

### 1.2 关键变化细节
1. **纹理尺寸腰斩与 UV 错位**：
   - 贴图分辨率从原来的 **64×64** 减半至 **32×32**；
   - 头部、身体、双臂、双翼的网格坐标全部向悦灵看齐，且移除了旧双腿网格（人形双腿被删除，转为浮空单身躯）；
2. **动作逻辑（Animations）**：
   - 双翼扇动（`leftWing.yRot` / `rightWing.yRot`）增加了更平滑的摆动插值计算；
   - 手持武器（`ArmedModel`）改用手部局部矩阵旋转（`translateToHand`）与偏移缩放（0.55 倍）；
3. **渲染器清理**：
   - 模型部件本身采用了更小尺寸的骨骼定义，渲染器移除了硬编码的 `poseStack.scale(0.4F, 0.4F, 0.4F)`。

### 1.3 ViaResourcePack 处理策略与红线 12
- 旧版 64×64 贴图无法通过简单的拉伸或无损裁切完美贴合新版 32×32 的非人形拓扑结构；
- 严守**红线 12**，不通过算法凭空插值或伪造新贴图；
- 在 [ClassicPackUpgrades.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 中检测到旧包存在恼鬼贴图时输出人工复核告警：
  ```java
  workspace.warnFormatFile(12, VANILLA + "textures/entity/illager/vex.png", "旧恼鬼皮肤/模型布局需人工重排");
  ```

---

## 2. 默认玩家皮肤扩充（DefaultPlayerSkin）

### 2.1 源码差异事实
在 22w44a 及此前，默认玩家皮肤仅包含经典的 Steve（粗臂，4px）与 Alex（细臂，3px），通过 UUID 末位位运算分配（`(uUID.hashCode() & 1) == 1`）。
在 22w45a（补丁行 4561-4630）中，Mojang 将默认皮肤库扩增至 9 个角色（每个角色均有 Wide 与 Slim 两种模型，共 18 张皮肤贴图）：

```diff
diff --git a/net/minecraft/client/resources/DefaultPlayerSkin.java b/net/minecraft/client/resources/DefaultPlayerSkin.java
--- a/net/minecraft/client/resources/DefaultPlayerSkin.java
+++ b/net/minecraft/client/resources/DefaultPlayerSkin.java
-   private static final ResourceLocation STEVE_SKIN_LOCATION = new ResourceLocation("textures/entity/steve.png");
-   private static final ResourceLocation ALEX_SKIN_LOCATION = new ResourceLocation("textures/entity/alex.png");
+   private static final DefaultPlayerSkin.SkinType[] DEFAULT_SKINS = new DefaultPlayerSkin.SkinType[]{
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/alex.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/ari.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/efe.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/kai.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/makena.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/noor.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/steve.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/sunny.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/slim/zuri.png", DefaultPlayerSkin.ModelType.SLIM),
+      new DefaultPlayerSkin.SkinType("textures/entity/player/wide/alex.png", DefaultPlayerSkin.ModelType.WIDE),
...
+   private static DefaultPlayerSkin.SkinType getSkinType(UUID uUID) {
+      return DEFAULT_SKINS[Math.floorMod(uUID.hashCode(), DEFAULT_SKINS.length)];
+   }
```

### 2.2 影响分析与红线 12 判定
- **新资源组织**：原本位于 `textures/entity/steve.png` 与 `textures/entity/alex.png` 的路径被重构为更整洁的子目录架构（`textures/entity/player/slim/*.png` 与 `textures/entity/player/wide/*.png`）；
- **红线 12 判定**：由于旧资源包并未提供过此类新角色的材质，新增角色属于 A 类纯增量扩展特性，完全由客户端原版默认资源兜底，ViaResourcePack 无需合成或补齐。
