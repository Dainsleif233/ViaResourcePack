# 实体几何层级革命与渲染器解耦重构

> 依据源码补丁：[1.16.5@mojmap..1.17@mojmap.patch](../../../refer/diff/1.16.5@mojmap..1.17@mojmap.patch)（核心类：`LayerDefinitions.java`、`ModelLayers.java`、`EntityModelSet.java`、`EntityRenderers.java`、`ModelPart.java`）。

Minecraft 1.17 对实体模型的构建与管理体系进行了一次颠覆性的工程化重构——**实体模型层级革命（Entity Model Layers Revolution）**。这次重构彻底废除了自 Alpha 时代沿用十余年的“模型类直接硬编码顶点部件”的旧设计，建立了完全声明化、模块化的模型图层系统。

---

## 一、旧模型体系的技术痛点（1.16.5 及以前）

在 1.16.5 及以前，每个实体模型类（如 `ZombieModel`、`CreeperModel`、`HorseModel`）在其构造函数中直接通过 `new ModelPart(this, ...)` 分配各个肢体并计算 UV：
```java
// 1.16.5 旧代码写法
public DrownedModel(float f, float g, int i, int j) {
   super(f, g, i, j);
   this.rightArm = new ModelPart(this, 32, 48);
   this.rightArm.addBox(-3.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F, f);
   ...
}
```

### 致命弊端
1. **紧密耦合与内存泄漏**：模型持有渲染器引用，几何数据分散在数十个不同类的构造方法中；
2. **无法统一烘焙与资源重载**：资源包切换时，实体模型必须逐个重新反射重建，极难复用拓扑结构；
3. **模组修改极其困难**：第三方模组或资源包若想微调某个生物的肢体尺寸，必须继承或字节码注入整个模型类。

---

## 二、1.17 声明式模型图层架构

1.17 引入了一套高度规范化的几何定义与烘焙系统：

### 1. 全局图层标识符（`ModelLayers.java`）
新增 `net.minecraft.client.model.geom.ModelLayers.java`（+205 行代码），为所有原版实体及其变体定义强类型标识符 `ModelLayerLocation`：
```java
public class ModelLayers {
   public static final ModelLayerLocation ZOMBIE = register("zombie");
   public static final ModelLayerLocation DROWNED = register("drowned");
   public static final ModelLayerLocation DROWNED_OUTER_LAYER = register("drowned", "outer");
   public static final ModelLayerLocation SQUID = register("squid");
   public static final ModelLayerLocation GLOW_SQUID = register("glow_squid");
   public static final ModelLayerLocation AXOLOTL = register("axolotl");
   ...
}
```

### 2. 声明式几何网格定义（`LayerDefinitions.java`）
新增 `net.minecraft.client.model.geom.LayerDefinitions.java`（+292 行代码），集中声明所有图层的几何拓扑结构（树形装配）：
- 采用 **`MeshDefinition`**（网格定义）定义骨骼树的根节点；
- 采用 **`PartDefinition`** 声明子肢体、立方体尺寸（`addBox`）、UV 偏移（`texOffs`）与旋转锚点（`PartPose`）；
- 最终输出不可变的 **`LayerDefinition`**。

示例：溺尸模型的声明式构建（补丁行号 22–32）：
```java
public static LayerDefinition createBodyLayer(CubeDeformation cubeDeformation) {
   MeshDefinition meshDefinition = HumanoidModel.createMesh(cubeDeformation, 0.0F);
   PartDefinition partDefinition = meshDefinition.getRoot();
   partDefinition.addOrReplaceChild(
      "left_arm",
      CubeListBuilder.create().texOffs(32, 48).addBox(-1.0F, -2.0F, -2.0F, 4.0F, 12.0F, 4.0F, cubeDeformation),
      PartPose.offset(5.0F, 2.0F, 0.0F)
   );
   ...
   return LayerDefinition.create(meshDefinition, 64, 64);
}
```

### 3. 统一模型集合与烘焙中心（`EntityModelSet`）
- 在游戏启动或客户端资源包重载时，`EntityModelSet` 读取所有已注册的 `LayerDefinition`；
- 统一将声明式定义“烘焙（Bake）”为运行时的轻量级 `ModelPart` 树；
- 实体模型对象只需接收一个根 `ModelPart` 即可完成初始化。

---

## 三、实体渲染器提供者（`EntityRendererProvider.Context`）

配合模型系统的升级，所有实体渲染器的工厂签名在 1.17 全面改写为依赖注入形式：
```java
public interface EntityRendererProvider<T extends Entity> {
   EntityRenderer<T> create(EntityRendererProvider.Context context);

   public static class Context {
      private final EntityRenderDispatcher entityRenderDispatcher;
      private final ItemRenderer itemRenderer;
      private final ResourceManager resourceManager;
      private final EntityModelSet modelSet;
      private final Font font;

      public ModelPart bakeLayer(ModelLayerLocation modelLayerLocation) {
         return this.modelSet.bakeLayer(modelLayerLocation);
      }
   }
}
```
渲染器不再自己直接 `new Model()`，而是调用 `context.bakeLayer(ModelLayers.XXX)` 获取预先烘焙好的模型部件。这一重构使得模型完全脱离了 OpenGL 上下文，实现了极高的纯净性与可测试性。

---

## 四、新生物模型与红线 12 遵循

1.17 引入了洞穴与山崖第一部分的新生物：
- **美西螈（`AxolotlModel`，+280 行）**：包含全身 6 组活动腮与游动手足动画；
- **发光鱿鱼（`GlowSquid`）**：复用重构后的鱿鱼图层几何与专属发光图层；
- **山羊（`GoatModel`）**：独立角撞击与跳跃动画骨骼。

> **红线 12 核心遵循**：
> 美西螈、山羊等新实体完全属于 1.17 新版本引入的内容，旧格式资源包并不包含这些生物的模型或贴图；
> 升级器严格恪守“只迁移旧包既有内容的定义变更”，新生物完全由游戏核心 jar 的默认资源提供，绝不凭空为旧包合成不存在的素材。
