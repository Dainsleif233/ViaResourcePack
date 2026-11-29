# Blaze3D 现代渲染管线与模型渲染重构

> 依据源码补丁：[1.14.4@mojmap..1.15@mojmap.patch](../../../refer/diff/1.14.4@mojmap..1.15@mojmap.patch)（核心类：`RenderType.java`、`RenderStateShard.java`、`PoseStack.java`、`MultiBufferSource.java`、`LivingEntityRenderer.java`、`ModelPart.java`、`ItemBlockRenderTypes.java`、`CommandSuggestions.java`）。

Minecraft 1.15「嗡嗡蜂群」虽然在游戏玩法上主要增加了蜜蜂与蜂箱，但在客户端技术架构上，它代表了 Minecraft 自 1.0 以来**最彻底的渲染底层现代化重构**。Mojang 正式终结了遗留十余年的 OpenGL 即时模式（Immediate Mode），引入了高度规范化的 Blaze3D 渲染图层与顶点批处理流水线。

---

## 一、即时模式的终结：`PoseStack` 矩阵栈体系

在 1.14.4 及以前，所有方块、实体、HUD、界面的平移、旋转与缩放均直接依赖 OpenGL 的底层状态机：
```java
// 1.14 旧渲染模式
GlStateManager.pushMatrix();
GlStateManager.translatef(x, y, z);
GlStateManager.rotatef(angle, rx, ry, rz);
// 绘制
GlStateManager.popMatrix();
```
这种模式会导致 CPU 频繁与 GPU 驱动进行同步，阻碍驱动执行异步命令优化，且极难在多线程环境下维护渲染状态。

### 1. 引入 `com.mojang.blaze3d.vertex.PoseStack`
1.15 引入了纯软件实现的矩阵栈 `PoseStack`（补丁中超过 300 个类改用 `PoseStack`）：
- 每个 `PoseStack` 维护一个包含模型视图矩阵（Matrix4f）与法线矩阵（Matrix3f）的 `Pose` 栈；
- 平移、旋转、缩放完全在 CPU 内存中以纯数学方式完成矩阵相乘；
- 矩阵变换结果随顶点数据（坐标与法线）直接打包写入顶点缓冲区，彻底脱离了对 OpenGL 矩阵栈的依赖。

---

## 二、`RenderType` 与 `RenderStateShard` 状态抽象

在 1.14 中，渲染状态的切换散落在各处（各种 `enableBlend`、`disableCull`、`depthFunc` 混杂在渲染循环中）。
1.15 新增了 `RenderType.java`（+797 行）与 `RenderStateShard.java`（+608 行），将渲染状态彻底强类型化与对象化：

```java
// 1.15 RenderType 抽象体系
public abstract class RenderType extends RenderStateShard {
   public static RenderType solid() { return SOLID; }
   public static RenderType cutout() { return CUTOUT; }
   public static RenderType cutoutMipped() { return CUTOUT_MIPPED; }
   public static RenderType translucent() { return TRANSLUCENT; }
   public static RenderType entitySolid(ResourceLocation texture) { ... }
   public static RenderType entityCutout(ResourceLocation texture) { ... }
   public static RenderType entityCutoutNoCull(ResourceLocation texture) { ... }
   public static RenderType entityTranslucent(ResourceLocation texture) { ... }
   public static RenderType entityNoOutline(ResourceLocation texture) { ... }
   public static RenderType glint() { return GLINT; }
   public static RenderType entityGlint() { return ENTITY_GLINT; }
   ...
}
```

### 核心机制
- **渲染状态分片（RenderStateShard）**：细分为 `TextureStateShard`、`TransparencyStateShard`、`DiffuseLightingStateShard`、`CullStateShard`、`DepthTestStateShard`、`WriteMaskStateShard` 等；
- **Draw Call 批合并**：只有当 `RenderType` 发生切换时，才会触发一次 OpenGL 状态更新与实际绘制提交；同一 `RenderType` 下的方块或实体会自动累积在同一个 `BufferBuilder` 中。

---

## 三、`MultiBufferSource` 批量绘制流水线

1.15 重构了整个渲染分发体系，核心接口为 `net.minecraft.client.renderer.MultiBufferSource`：

```java
public interface MultiBufferSource {
   VertexConsumer getBuffer(RenderType renderType);
}
```

所有的模型绘制不再直接调用 `Tessellator.getInstance().draw()`，而是：
1. 向上游请求对应 `RenderType` 的顶点写入通道 `VertexConsumer`；
2. 将变换后的顶点坐标、颜色、UV、Overlay（破损/泛红）、Light（光照）按规范顺序流式写入缓冲区；
3. 由顶层的 `LevelRenderer` 或 `EntityRenderDispatcher` 在渲染阶段末尾调用 `bufferSource.endBatch(renderType)`，统一将数据提交给 GPU。

---

## 四、实体渲染器与模型分层签名全面升级

由于引入了 `PoseStack` 与 `MultiBufferSource`，1.15 的所有实体渲染类方法签名发生了彻底重构：

| 类与方法 | 1.14.4 签名 | 1.15 签名（新增参数） |
| --- | --- | --- |
| `EntityRenderer.render` | `(T, double, double, double, float, float)` | `(T, float, float, **PoseStack**, **MultiBufferSource**, **int packedLight**)` |
| `LivingEntityRenderer.render` | `(T, float, float, float, float, float, float)` | `(T, float, float, **PoseStack**, **MultiBufferSource**, **int packedLight**)` |
| `ModelPart.render` | `(float)` | `(**PoseStack**, **VertexConsumer**, **int packedLight**, **int packedOverlay**, float r, float g, float b, float a)` |
| `RenderLayer.render` | `(T, float, float, float, float, float, float, float)` | `(**PoseStack**, **MultiBufferSource**, **int packedLight**, T, float, float, float, float, float, float)` |

### 模型层级重构
`ModelPart.java`（补丁中 +191/-143 行）废除了内部的显示列表（Display List）编译机制，改为实时利用 `PoseStack` 进行四元数/欧拉角矩阵相乘，并向 `VertexConsumer` 输出四边形顶点。这为未来 1.17+ 的 JSON 几何模型自定义和复杂的骨骼动画奠定了架构基石。

---

## 五、UI 与命令交互重构（`CommandSuggestions` 独立组件）

在 1.14 中，Brigadier 命令补全悬浮窗的代码混杂在 `ChatScreen` 与 `AbstractCommandBlockEditScreen` 中。
1.15 新增了 `net.minecraft.client.gui.components.CommandSuggestions.java`（补丁行号 9340–9863，+524 行代码），将自动补全的全部逻辑、输入解析、联想下拉渲染和键盘上下导航完全封装为可复用的独立组件。

同时：
- `ChatScreen.java` 净削减 419 行代码；
- `AbstractCommandBlockEditScreen.java` 净削减 362 行代码；
- 资源包选择列表 `ResourcePackList.java`（补丁行号 10800–10850）在滚动条和渲染上也全面对齐了新管线的批渲染体系。

---

## 六、新特性渲染与红线 12 遵循

1.15 引入了嗡嗡蜂群相关的所有全新渲染器与模型：
- `BeeRenderer` 与 `BeeModel`：蜜蜂飞行、微小刺针、采集花粉与愤怒红眼状态渲染；
- `BeeDebugRenderer`（+370 行）：专门用于在开发环境中可视化蜜蜂的寻路网格、蜂巢坐标以及蜜蜂记忆黑板；
- `ItemBlockRenderTypes`（+278 行）：集中配置蜂巢（`beehive`）、蜂箱（`bee_nest`）以及蜂蜜块（`honey_block`）在 `RenderType.cutoutMipped()` 与 `translucent()` 中的图层分类。

> **红线 12 核心结论**：
> 1.15 的渲染架构升级虽然极其宏大，但它绝大部分是客户端引擎内部的渲染管线革新（即“引擎如何绘制”而非“资源如何定义”）；
> 对于资源包升级器（ViaResourcePack）而言，**必须精准区分“引擎渲染管线重构”与“资源文件定义格式变更”**：
> - 引擎底层的 `PoseStack`、`RenderType`、`MultiBufferSource` 由游戏自身适配，无需对资源包进行多余修改；
> - 真正属于资源包破坏性定义的变更（箱子贴图物理拆分、UV 面重排、铁傀儡路径重命名、潮涌核心眼睛倍率调整）已全部在 `ClassicPackUpgrades` 与 `ClassicEntityTextures` 中实现 100% 覆盖。
