# 主菜单标题 Logo、彩蛋贴图与副标题居中重构

---

## 1. 源码变更背景与事实（`LogoRenderer.java`）

在 Minecraft 快照 **23w14a** 中，Mojang 对客户端主菜单标题图标（`LogoRenderer.java`）进行了自游戏发布十余年以来最彻底的重构。补丁原文位于 `refer/diff/23w13a@mojmap..23w14a@mojmap.patch:283`。

### 1.1 常量与纹理引用演变

```diff
--- a/net/minecraft/client/gui/components/LogoRenderer.java
+++ b/net/minecraft/client/gui/components/LogoRenderer.java
@@ -8,10 +8,18 @@
  public class LogoRenderer extends GuiComponent {
     public static final ResourceLocation MINECRAFT_LOGO = new ResourceLocation("textures/gui/title/minecraft.png");
+   public static final ResourceLocation EASTER_EGG_LOGO = new ResourceLocation("textures/gui/title/minceraft.png");
     public static final ResourceLocation MINECRAFT_EDITION = new ResourceLocation("textures/gui/title/edition.png");
-   public static final int LOGO_WIDTH = 274;
+   public static final int LOGO_WIDTH = 256;
     public static final int LOGO_HEIGHT = 44;
+   private static final int LOGO_TEXTURE_WIDTH = 256;
+   private static final int LOGO_TEXTURE_HEIGHT = 64;
+   private static final int EDITION_WIDTH = 128;
+   private static final int EDITION_HEIGHT = 14;
+   private static final int EDITION_TEXTURE_WIDTH = 128;
+   private static final int EDITION_TEXTURE_HEIGHT = 16;
     public static final int DEFAULT_HEIGHT_OFFSET = 30;
+   private static final int EDITION_LOGO_OVERLAP = 7;
     private final boolean showEasterEgg = RandomSource.create().nextFloat() < 1.0E-4;
```

核心变化包括：
1. **屏幕显示宽度（`LOGO_WIDTH`）由 274px 收敛至 256px**；
2. **纹理规格规范为标准 4:1 比例（256×64）**，彻底废弃了以往的 256×256 正方形两段切片纹理；
3. **新增独立的彩蛋纹理引用**：`EASTER_EGG_LOGO` 指向 `textures/gui/title/minceraft.png`；
4. **副标题常量化**：定义了 `EDITION_WIDTH = 128`、`EDITION_HEIGHT = 14`、`EDITION_TEXTURE_WIDTH = 128`、`EDITION_TEXTURE_HEIGHT = 16`，并引入重叠像素深度 `EDITION_LOGO_OVERLAP = 7`。

---

## 2. 渲染流程对比与解构

### 2.1 主 Logo 与彩蛋渲染（`renderLogo`）

```diff
@@ -24,26 +32,14 @@
     public void renderLogo(PoseStack poseStack, int i, float f, int j) {
-      RenderSystem.setShaderTexture(0, MINECRAFT_LOGO);
+      RenderSystem.setShaderTexture(0, this.showEasterEgg ? EASTER_EGG_LOGO : MINECRAFT_LOGO);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, this.keepLogoThroughFade ? 1.0F : f);
-      int k = i / 2 - 137;
-      if (this.showEasterEgg) {
-         blitOutlineBlack(k, j, (integer, integer2) -> {
-            blit(poseStack, integer, integer2, 0, 0, 99, 44);
-            blit(poseStack, integer + 99, integer2, 129, 0, 27, 44);
-            blit(poseStack, integer + 99 + 26, integer2, 126, 0, 3, 44);
-            blit(poseStack, integer + 99 + 26 + 3, integer2, 99, 0, 26, 44);
-            blit(poseStack, integer + 155, integer2, 0, 45, 155, 44);
-         });
-      } else {
-         blitOutlineBlack(k, j, (integer, integer2) -> {
-            blit(poseStack, integer, integer2, 0, 0, 155, 44);
-            blit(poseStack, integer + 155, integer2, 0, 45, 155, 44);
-         });
-      }
-
+      int k = i / 2 - 128;
+      blit(poseStack, k, j, 0.0F, 0.0F, 256, 44, 256, 64);
        RenderSystem.setShaderTexture(0, MINECRAFT_EDITION);
-      blit(poseStack, k + 88, j + 37, 0.0F, 0.0F, 98, 14, 128, 16);
+      int l = i / 2 - 64;
+      int m = j + 44 - 7;
+      blit(poseStack, l, m, 0.0F, 0.0F, 128, 14, 128, 16);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
     }
```

#### 机制变化详细解构：
1. **主 Logo 绘制**：
   - **旧版（Format 13 及以前）**：
     - 基准坐标 `k = i / 2 - 137`；
     - 分两次通过 `blitOutlineBlack` 绘制：前半截 `(0, 0, 155, 44)` 在 `k`；后半截 `(0, 45, 155, 44)` 在 `k + 155`（实际显示有效区域为 155 + 119 = 274px）；
   - **新版（Format 14+）**：
     - 基准坐标 `k = i / 2 - 128`；
     - 单次调用 `blit(poseStack, k, j, 0.0F, 0.0F, 256, 44, 256, 64)`，直接从 256×64 纹理中抽取 256×44 像素绘制；同时移除了硬编码的黑色轮廓调用 `blitOutlineBlack`。

2. **Minceraft 彩蛋解耦**：
   - **旧版**：在代码中通过硬编码坐标缝合旧 `minecraft.png`：
     - `(0, 0, 99, 44)`：截取 "MINE"；
     - `(129, 0, 27, 44)`：从后半截截取 "C" 放置在 `x = 99`；
     - `(126, 0, 3, 44)`：截取 C 与 E 之间的衔接部分 3px 放置在 `x = 125`；
     - `(99, 0, 26, 44)`：截取 "E" 放置在 `x = 128`；
     - `(0, 45, 155, 44)`：拼接第二行后半截 "RAFT" 放置在 `x = 155`；
   - **新版**：完全不再从代码中切片拼装，而是直接切换材质绑定到 `EASTER_EGG_LOGO`（即 `minceraft.png`）。

3. **副标题（Edition）对齐方式由左偏改为严格居中**：
   - **旧版**：绘制在 `k + 88 = i / 2 - 137 + 88 = i / 2 - 49`，贴图有效宽度仅 98px，左侧对齐；
   - **新版**：坐标明确计算为 `int l = i / 2 - 64`（由于纹理宽 128px，`i / 2 - 64` 实现了完美的水平居中）；Y 轴位置通过 `m = j + 44 - 7` 统一由重叠高度参数控制。

---

## 3. 关联影响：通关鸣谢与结束诗对齐（`WinScreen.java`）

由于主标题标准宽度从 274px 收敛至 256px，游戏通关界面（`WinScreen.java:515`）同步调整了文字折行与居中偏移：

```diff
--- a/net/minecraft/client/gui/screens/WinScreen.java
+++ b/net/minecraft/client/gui/screens/WinScreen.java
@@ -207,7 +207,7 @@
     private void addPoemLines(String string) {
-      this.lines.addAll(this.minecraft.font.split(Component.literal(string), 274));
+      this.lines.addAll(this.minecraft.font.split(Component.literal(string), 256));
     }
@@ -246,7 +246,7 @@
     public void render(PoseStack poseStack, int i, int j, float f) {
-      int k = this.width / 2 - 137;
+      int k = this.width / 2 - 128;
@@ -265,7 +265,7 @@
              if (this.centeredLines.contains(n)) {
-               this.font.drawShadow(poseStack, formattedCharSequence, k + (274 - this.font.width(formattedCharSequence)) / 2, m, 16777215);
+               this.font.drawShadow(poseStack, formattedCharSequence, k + (256 - this.font.width(formattedCharSequence)) / 2, m, 16777215);
              } else {
                 this.font.drawShadow(poseStack, formattedCharSequence, k, m, 16777215);
              }
```

- 诗歌文本断行宽度由 274px 紧缩至 256px；
- 界面水平基准偏移由 `width / 2 - 137` 改为 `width / 2 - 128`；
- 居中文本计算基准同步由 274px 改为 256px。这表明 256px 成为 1.20 全局统一的居中组件基准宽度。

---

## 4. ViaResourcePack 迁移设计与实现对照

在 [ClassicLogoUpgrade.java](file:///D:/Code/jsucraft/Mods/ViaResourcePack/core/src/main/java/top/syshub/viarp/convert/classic/ClassicLogoUpgrade.java) 中，针对上述破坏性定义变更实现了完备的自动化迁移逻辑：

| 变更项 | 迁移实现算法与策略 | 边界防护与红线 12 合规性 |
| :--- | :--- | :--- |
| **`minecraft.png` 4:1 转换** | 1. 验证旧图尺寸必须为 256s×256s 正方形（支持任意 256 整倍数高清高清包，如 s=1,2,4,8）；<br>2. 提取 `(0, 0, 155s, 44s)` 与 `(0, 45s, 155s, 44s)`；<br>3. 横向拼合为 310s 完整图，求取有效内容边界 `minX..maxX`；<br>4. 计算几何中心 `center = (minX + maxX)/2`，向左右各扩展 128s，对称裁切各 9s 溢出像素，输出 256s×64s（4:1）贴图。 | **1:1 原生像素无重采样**：绝不缩放插值，保留像素质感；<br>**幂等保护**：若贴图已为 4:1 比例（`height == width / 4`），判定作者已适配新版，直接跳过不覆盖；<br>**格式异常回退**：非正方形尺寸记录诊断告警并保留旧图。 |
| **`minceraft.png` 彩蛋派生** | 若旧包内未提供 `minceraft.png`，复用旧版 `LogoRenderer` 的 5 段切片矩阵：<br>`(0, 0, 99s, 44s)` + `(129s, 0, 27s, 44s)` + `(126s, 0, 3s, 44s)` + `(99s, 0, 26s, 44s)` + `(0, 45s, 155s, 44s)`，以相同中心窗口裁切后写入独立文件。 | **消除回退瑕疵**：避免旧材质包在新版偶发触发彩蛋时突兀闪现原版默认材质；<br>**优先级守卫**：若包内已存在自定义彩蛋文件则予以保留。 |
| **`edition.png` 水平居中** | 1. 检验贴图符合 8:1 比例（128s×16s）；<br>2. 扫描有效像素区间 `[minX, maxX]`，计算其实际有效宽度 `activeW`；<br>3. 将有效内容无损平移至 `(128s - activeW) / 2` 处放置。 | **居中保护**：若检测到原图左右边距已基本对称（差值 ≤ 2s），判定作者已居中，不做重复偏移。 |
| **Realms 邀请图标** | `assets/realms/textures/gui/realms/invite_icon.png` 尺寸由旧 31×25 变为新 18×30。属于异构精灵图布局变更。 | 旧布局图在新版不再可用：`ClassicPackUpgrades.deleteRealmsInviteIcon` 删除旧贴图（含 `.mcmeta` 边卡）并发出警告，由原版 18×30 新图兜底，不强行缩放伪造。 |
