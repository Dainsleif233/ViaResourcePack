# GUI 布局引擎升级、快速游戏与渲染子系统演进

---

## 1. 快速启动游戏（Quick Play）子系统

在快照 **23w14a** 中，Minecraft 客户端正式引入了支持启动器直接跳转世界的「快速启动（Quick Play）」子系统。补丁原文见 `refer/diff/23w13a@mojmap..23w14a@mojmap.patch:809-1394`。

### 1.1 命令行参数与启动引导（`Main.java` & `GameConfig.java`）

```diff
--- a/net/minecraft/client/main/Main.java
+++ b/net/minecraft/client/main/Main.java
@@ -107,6 +114,10 @@
+      OptionSpec<File> optionSpec24 = optionParser.accepts("quickPlayPath").withRequiredArg().ofType(File.class);
+      OptionSpec<String> optionSpec25 = optionParser.accepts("quickPlaySingleplayer").withRequiredArg();
+      OptionSpec<String> optionSpec26 = optionParser.accepts("quickPlayMultiplayer").withRequiredArg();
+      OptionSpec<String> optionSpec27 = optionParser.accepts("quickPlayRealms").withRequiredArg();
```

通过解析启动参数封装为 `GameConfig.QuickPlayData` 记录类。在 `Minecraft.java:578` 启动流程中：
- 淘汰了旧有的 `gameConfig.server.hostname` 简单直连逻辑；
- 重构为 `setInitialScreen` 调度：若 `quickPlayData.isEnabled()`，则直接调用 `QuickPlay.connect(...)` 执行静默登录并跳转至指定单人世界、多人服务器或 Realms 领域；
- 通过新增的 `QuickPlayLog.java` 将历史会话以 JSON 格式持久化至磁盘，供启动器读取并呈现「继续上次游戏」功能。

**红线 12 判定**：纯客户端启动与网络会话管理机制，不涉及任何资源包资产。

---

## 2. GUI 布局框架与交互升级

### 2.1 断开连接界面采用 `FrameLayout` 现代布局（`DisconnectedScreen.java`）

补丁原文见 `patch:405`。在此之前，界面的多行提示信息与返回按钮均采用手工计算文本总高并在固定公式下绝对定位：

```diff
--- a/net/minecraft/client/gui/screens/DisconnectedScreen.java
+++ b/net/minecraft/client/gui/screens/DisconnectedScreen.java
@@ -21,12 +22,14 @@
+   private final LinearLayout layout = LinearLayout.vertical().spacing(10);
@@ -37,13 +40,24 @@
-   this.message = MultiLineLabel.create(this.font, this.reason, this.width - 50);
-   this.textHeight = this.message.getLineCount() * 9;
-   this.addRenderableWidget(Button.builder(...).bounds(this.width / 2 - 100, Math.min(...), 200, 20).build());
+   this.layout.defaultCellSetting().alignHorizontallyCenter();
+   this.layout.addChild(new StringWidget(this.title, this.font));
+   this.layout.addChild(new MultiLineTextWidget(this.reason, this.font).setMaxWidth(this.width - 50).setCentered(true));
+   this.layout.addChild(Button.builder(this.buttonText, button -> this.minecraft.setScreen(this.parent)).width(200).build());
+   this.layout.arrangeElements();
+   this.layout.visitWidgets(this::addRenderableWidget);
+   this.repositionElements();
@@ -51,0 +65,4 @@
+   protected void repositionElements() {
+      FrameLayout.centerInRectangle(this.layout, this.getRectangle());
+   }
```

- 全面改用 `LinearLayout.vertical().spacing(10)` 与 `FrameLayout.centerInRectangle`；
- 移除了 `render()` 中对 `drawCenteredString` 与 `message.renderCentered` 的底层调用，完全托付给 `visitWidgets` 与 `super.render`。

### 2.2 通用按键处理与滑块键盘导航

- **`CommonInputs.java:339`**：抽取通用的控件激活按键校验：
  ```java
  public class CommonInputs {
     public static boolean selected(int i) {
        return i == 257 || i == 32 || i == 335; // Enter, Space, Keypad Enter
     }
  }
  ```
  `AbstractButton.java:142` 将原硬编码 `keyPressed` 判定重构为 `CommonInputs.selected(i)`。
- **滑块键盘控制（`AbstractSliderButton.java:173`）**：
  在获得焦点后，允许通过键盘左右方向键（Key 262 / 263）平滑步进调节滑块值：
  ```java
  this.setValue(this.value + f / (this.width - 8));
  ```
- **输入框重构（`EditBox.java:233`）**：
  废弃了原繁琐的 `mouseClicked` 手工边界命中判定，接入规范的 `onClick(double d, double e)`；同时重写 `playDownSound` 抑制默认点击音效。

---

## 3. 告示牌文字渲染缩放解耦（`SignRenderer.java`）

补丁原文见 `patch:1547-1731`。告示牌系统重构了模型尺寸与文字尺寸的比例关系：

```diff
--- a/net/minecraft/client/renderer/blockentity/SignRenderer.java
+++ b/net/minecraft/client/renderer/blockentity/SignRenderer.java
@@ -42,7 +42,8 @@
-   private static final float SIZE = 0.6666667F;
+   private static final float RENDER_SCALE = 0.6666667F;
+   private static final Vec3 TEXT_OFFSET = new Vec3(0.0, 0.33333334F, 0.046666667F);
@@ -62,9 +63,17 @@
+   public float getSignModelRenderScale() { return 0.6666667F; }
+   public float getSignTextRenderScale() { return 0.6666667F; }
```

- **普通告示牌（`SignRenderer`）**：模型渲染缩放与文字渲染缩放均为 `0.6666667F`（2/3）；
- **悬挂式告示牌（`HangingSignRenderer`）**：
  - `getSignModelRenderScale()` 为 `1.0F`；
  - `getSignTextRenderScale()` 调整为 `0.9F`，使长文本在悬挂面板上的版面利用率更高；
  - 提取静态 `Vec3 TEXT_OFFSET` 替代每次动态创建对象。
- **资源影响**：木质纹理与实体材质（`Sheets.getSignMaterial`）保持完全一致，无资源变动。

---

## 4. 全景背景与生物模型微调

1. **主菜单全景背景俯仰角静态化（`PanoramaRenderer.java:1527`）**：
   ```diff
   - this.cubeMap.render(this.minecraft, Mth.sin(this.bob) * 5.0F + 25.0F, -this.spin, g);
   + this.cubeMap.render(this.minecraft, 10.0F, -this.spin, g);
   ```
   移除了随时间产生正弦上下起伏的视角波动，将视点固定在恒定的水平微倾角度 `10.0F`，使全景图背景更加平稳。全景图立方体 6 面的贴图组织完全未变。
2. **生物模型防 Z-fighting 几何形变微调**：
   - **`HorseModel.java:1030`**：马头鞍具 `head_saddle` 的形变量微调为 `new CubeDeformation(0.22F)`（原 0.2F），消除与马匹头部外层像素的穿插冲突；
   - **`SquidModel.java:1085`**：发光鱿鱼与普通鱿鱼的 `body` 增加 `CubeDeformation(0.02F)`，避免身体侧面与触手交界处闪烁；
   - **`OcelotModel.java:1053`**：豹猫后尾段 `tail2` 施加 `CubeDeformation(-0.02F)` 内缩，提升转折处视觉自然度。
   - **资源影响**：贴图网格、UV 映射与纹理尺寸完全不变，属于纯 Java 模型几何防穿插优化。
