# GUI 控件解耦、渲染深度重构与模型微调（Format 12 → 13）

在 Format 13（23w07a → 1.19.4-pre1）的源码演进中，Mojang 对客户端 GUI 组件架构与底层渲染管线进行了一次深度的现代化重构：彻底淘汰了沿用自 Beta/Release 早期以来的 `blitOffset` 深度模型，将滑块与标签页贴图独立化，纠正了四边形图元绘制的冗余顶点，并对骆驼与嗅探兽模型进行了骨骼微调。

---

## 1. GUI 控件解耦与分离纹理资产

### 1.1 滑块按钮独立贴图（slider.png）
在 Format 12 及更早版本中，滑块背景与滑块手柄（Handle）均挤在 `textures/gui/widgets.png` 内部（与普通按钮共用图集）。
在 1.19.4-pre1（补丁行 997-1045）中，`AbstractSliderButton` 被重构为使用独立的九宫格贴图：

```diff
diff --git a/net/minecraft/client/gui/components/AbstractSliderButton.java b/net/minecraft/client/gui/components/AbstractSliderButton.java
--- a/net/minecraft/client/gui/components/AbstractSliderButton.java
+++ b/net/minecraft/client/gui/components/AbstractSliderButton.java
@@ -14,6 +14,10 @@
 public abstract class AbstractSliderButton extends AbstractWidget {
+   private static final ResourceLocation SLIDER_LOCATION = new ResourceLocation("textures/gui/slider.png");
+   protected static final int TEXTURE_WIDTH = 200;
+   protected static final int TEXTURE_HEIGHT = 20;
+   protected static final int TEXTURE_BORDER = 4;
+   protected static final int TEXT_MARGIN = 2;
```

- **贴图规格**：`textures/gui/slider.png` 总宽高为 200×20（滑块槽）以及滑块手柄；九宫格拉伸边框为 4 像素；
- **渲染下沉**：渲染逻辑直接使用 `blitNineSliced(poseStack, getX(), getY(), getWidth(), getHeight(), 4, 200, 20, 0, getTextureY())` 进行高保真九宫格自适应缩放。

### 1.2 标签栏导航与分离界面背景
伴随全新「新世界创建界面」（`CreateWorldScreen`）与通用「标签导航栏」（`TabNavigationBar`）的引入，游戏新增了数项专用 UI 素材（补丁行 1612-1700、1827-1950 与 4758-4850）：

| 纹理路径 | 声明位置 | 规格与特征 | 用途 |
| :--- | :--- | :--- | :--- |
| `textures/gui/slider.png` | `AbstractSliderButton.java` | 200×20, 4px border | 所有游戏设置项中的数值滑块与手柄 |
| `textures/gui/tab_button.png` | `TabButton.java` | 130×24, 2px border | 顶部 Tab 标签按钮（如创建世界「游戏/世界/更多」标签） |
| `textures/gui/light_dirt_background.png` | `GuiComponent.java` / `CreateWorldScreen.java` | 32×32 平铺泥土 | 创建世界菜单的专用浅色泥土平铺背景 |
| `textures/gui/header_separator.png` | `CreateWorldScreen.java` | 32×2 平铺线条 | 顶部标签导航栏下边缘阴影分割线 |
| `textures/gui/footer_separator.png` | `CreateWorldScreen.java` | 32×2 平铺线条 | 菜单底部操作按钮栏上边缘阴影分割线 |

### 1.3 按钮滚动文字机制（Scrolling String）
在 `AbstractButton.java`（补丁行 865-920）与 `AbstractWidget.java` 中：
- 按钮绘制逻辑从基类 `AbstractWidget` 彻底下沉至具体的 `AbstractButton`，基类不再持有硬编码的 `WIDGETS_LOCATION` 与 46 像素 Y 偏移；
- 引入了 `renderScrollingString` 算法：当按钮内的本地化文本宽度超过按钮可用空间（`getWidth() - 4`）时，自动启动基于正弦波平滑往返的跑马灯滚动显示，消除了长文本截断或挤压的视觉缺陷。

---

## 2. 渲染引擎 `blitOffset` 彻底淘汰与深度重构

### 2.1 ItemRenderer 全量强制 PoseStack
在旧版渲染管线中，GUI 物品渲染依赖于 `ItemRenderer.blitOffset` 浮点成员变量，通过在外部反复加减 50.0F 或 200.0F 来控制图层遮挡，极易因异常中断导致深度状态污染。
在 1.19.4-pre1（补丁行 5870-6050）中：

```diff
diff --git a/net/minecraft/client/renderer/entity/ItemRenderer.java b/net/minecraft/client/renderer/entity/ItemRenderer.java
--- a/net/minecraft/client/renderer/entity/ItemRenderer.java
+++ b/net/minecraft/client/renderer/entity/ItemRenderer.java
-   public float blitOffset;
...
-   public void renderAndDecorateItem(ItemStack itemStack, int i, int j, int k) {
+   public void renderAndDecorateItem(PoseStack poseStack, ItemStack itemStack, int i, int j, int k) {
```

- **全面强制矩阵参数**：`renderAndDecorateItem`、`renderAndDecorateFakeItem`、`renderGuiItemDecorations` 全部新增 `PoseStack poseStack` 作为首参数；
- **纯矩阵深度变换**：
  ```java
  poseStack.pushPose();
  poseStack.translate(0.0F, 0.0F, 50 + (bakedModel.isGui3d() ? l : 0));
  this.renderGuiItem(poseStack, itemStack, i, j, bakedModel);
  poseStack.popPose();
  ```
  彻底杜绝了全局共享变量的并发与泄漏风险。

### 2.2 GuiComponent 静态化与四边形顶点纠偏
在 `GuiComponent.java`（补丁行 608-850）中：
1. **静态工具类转型**：
   - 彻底删除 `private int blitOffset` 字段及其 getter/setter；
   - `fill`、`fillGradient`、`blit`、`blitNineSliced` 等全部重构为无状态的 `public static` 纯函数。
2. **四边形绘制纠正（5 顶点去冗余）**：
   - 旧版 `innerBlit` 在 `bufferBuilder.begin(Mode.QUADS, DefaultVertexFormat.POSITION_TEX)` 模式下错误地提交了 5 个顶点（重复闭合首顶点）：
     ```diff
     - bufferBuilder.vertex(matrix4f, i, k, m).uv(f, h).endVertex();
     - bufferBuilder.vertex(matrix4f, i, l, m).uv(f, n).endVertex();
     - bufferBuilder.vertex(matrix4f, j, l, m).uv(g, n).endVertex();
     - bufferBuilder.vertex(matrix4f, j, k, m).uv(g, h).endVertex();
     - bufferBuilder.vertex(matrix4f, i, k, m).uv(f, h).endVertex();
     + bufferBuilder.vertex(matrix4f, i, k, m).uv(f, h).endVertex();
     + bufferBuilder.vertex(matrix4f, i, l, m).uv(f, n).endVertex();
     + bufferBuilder.vertex(matrix4f, j, l, m).uv(g, n).endVertex();
     + bufferBuilder.vertex(matrix4f, j, k, m).uv(g, h).endVertex();
     ```
   - 纠正后严格按 OpenGL Quad 规范提交 4 个顶点，消除了底层图元装配阶段的退化与无效负载。
3. **颜色解包标准化**：
   - 全面引入 `FastColor.ARGB32`（如 `ARGB32.alpha(n)`、`ARGB32.red(n)` 等），取代原有的手动移位与掩码运算。

---

## 3. 生物模型与粒子底层微调

### 3.1 幼年骆驼几何等比缩放（CamelModel.java 行 5049-5070）
23w07a 中幼年骆驼采用了不对称缩放矩阵，在 1.19.4-pre1 中修正为严格等比并重调高度锚点：
```diff
diff --git a/net/minecraft/client/model/CamelModel.java b/net/minecraft/client/model/CamelModel.java
--- a/net/minecraft/client/model/CamelModel.java
+++ b/net/minecraft/client/model/CamelModel.java
-         poseStack.scale(0.45454544F, 0.41322312F, 0.45454544F);
-         poseStack.translate(0.0F, 2.0625F, 0.0F);
+         poseStack.scale(0.45F, 0.45F, 0.45F);
+         poseStack.translate(0.0F, 1.834375F, 0.0F);
```
该变化仅影响网格渲染时的矩阵变换，骆驼贴图 UV 纹理坐标保持不变。

### 3.2 嗅探兽头部独立旋转骨骼（SnifferModel.java 行 5075-5110）
在 23w07a 引入嗅探兽（Sniffer）模型后，1.19.4-pre1 为其模型补充了头部骨骼捕捉：
```diff
diff --git a/net/minecraft/client/model/SnifferModel.java b/net/minecraft/client/model/SnifferModel.java
--- a/net/minecraft/client/model/SnifferModel.java
+++ b/net/minecraft/client/model/SnifferModel.java
+      this.head = this.root.getChild("bone").getChild("body").getChild("head");
...
+      this.head.xRot = j * (float) (Math.PI / 180.0);
+      this.head.yRot = i * (float) (Math.PI / 180.0);
```
使嗅探兽在行走或嗅探时能够根据玩家视线或移动方向自适应转动头部。

### 3.3 粒子物理方块坐标现代化
在 `BubbleParticle.java`、`DripParticle.java` 等 10 个粒子类中，将过时的 `new BlockPos(this.x, this.y, this.z)` 全面替换为 `BlockPos.containing(this.x, this.y, this.z)`，避免了额外的浮点转换对象开销。
