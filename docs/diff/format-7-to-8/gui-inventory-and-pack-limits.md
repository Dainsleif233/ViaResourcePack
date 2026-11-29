# 物品栏药效自适应双布局与资源包体积上限放宽

> 依据源码补丁：[1.17.1@mojmap..1.18@mojmap.patch](../../../refer/diff/1.17.1@mojmap..1.18@mojmap.patch)（核心类：`EffectRenderingInventoryScreen.java`、`ClientPackSource.java`）。

在 Minecraft 1.18 中，资源包格式升为 **`8`**。虽然 1.18 在模型与方块定义上没有破坏性重构，但在客户端生存物品栏 GUI 交互与服务器资源包加载管线上进行了极具意义的人性化重塑。

---

## 一、物品栏药效自适应双布局（`EffectRenderingInventoryScreen`）

### 1. 废除十余年的粗暴“窗口左移”
在 1.17.1 及以前的 `EffectRenderingInventoryScreen.java` 中：
```java
// 1.17.1 旧代码
protected void checkEffectRendering() {
   if (this.minecraft.player.getActiveEffects().isEmpty()) {
      this.leftPos = (this.width - this.imageWidth) / 2;
      this.doRenderEffects = false;
   } else {
      this.leftPos = 160 + (this.width - this.imageWidth - 200) / 2;
      this.doRenderEffects = true;
   }
}
```
只要玩家受到任何药水效果（哪怕只有一个瞬间恢复或夜视），整个物品栏窗口就会突然向左猛烈平移 160 像素，导致鼠标点击位置突变、玩家视觉体验极差。

### 2. 1.18 全新的右侧自适应架构
1.18 彻底删除了 `checkEffectRendering` 方法与 `doRenderEffects` 标记，物品栏主体始终保持在屏幕正中心。
药水效果统一在物品栏右侧外沿渲染：
```java
// 1.18 新代码 (补丁行号 31–55)
public boolean canSeeEffects() {
   int i = this.leftPos + this.imageWidth + 2;
   int j = this.width - i;
   return j >= 32;
}

private void renderEffects(PoseStack poseStack, int i, int j) {
   int k = this.leftPos + this.imageWidth + 2;
   int l = this.width - k;
   Collection<MobEffectInstance> collection = this.minecraft.player.getActiveEffects();
   if (!collection.isEmpty() && l >= 32) {
      boolean bl = l >= 120; // 宽窄模式切换阈值：120 像素
      int m = 33;
      if (collection.size() > 5) {
         m = 132 / (collection.size() - 1);
      }
      ...
      this.renderBackgrounds(poseStack, k, m, iterable, bl);
      this.renderIcons(poseStack, k, m, iterable, bl);
      if (bl) {
         this.renderLabels(poseStack, k, m, iterable);
      } else if (i >= k && i <= k + 33) {
         // 窄屏模式下，鼠标悬浮在小图标上时通过 Tooltip 弹出详情
         List<Component> list = List.of(this.getEffectName(mobEffectInstance), new TextComponent(MobEffectUtil.formatDuration(mobEffectInstance, 1.0F)));
         this.renderTooltip(poseStack, list, Optional.empty(), i, j);
      }
   }
}
```

---

## 二、`inventory.png` 贴图切片变动与红线 12 判定

在 1.18 中，药效底板绘制方法 `renderBackgrounds` 引入了分支切片：

```java
// net/minecraft/client/gui/screens/inventory/EffectRenderingInventoryScreen.java
private void renderBackgrounds(PoseStack poseStack, int i, int j, Iterable<MobEffectInstance> iterable, boolean bl) {
   RenderSystem.setShaderTexture(0, INVENTORY_LOCATION);
   int k = this.topPos;

   for (MobEffectInstance mobEffectInstance : iterable) {
      RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
      if (bl) {
         // 宽版：切片从 (0, 166) 取 120x32（原版为 140x32，略有收窄）
         this.blit(poseStack, i, k, 0, 166, 120, 32);
      } else {
         // 窄版（紧凑）：切片从 (0, 198) 取 32x32 全新小底板
         this.blit(poseStack, i, k, 0, 198, 32, 32);
      }
      k += j;
   }
}
```

### 1. 贴图切片坐标对照表

| 底板模式 | 触发条件 | 切片源点 (u, v) | 切片尺寸 (w, h) | 呈现内容 |
| --- | --- | --- | --- | --- |
| **宽版常规底板** | 屏幕右侧可用宽度 $ge 120$ px | `(0, 166)` | 120 $	imes$ 32 | 药效图标 + 效果名称 + 倒计时剩余时长 |
| **紧凑窄版底板** | $32 le$ 右侧可用宽度 $< 120$ px | `(0, 198)` | 32 $	imes$ 32 | 仅展示药效图标；鼠标悬停触发悬浮提示窗 |

### 2. 红线 12 规范判定
- 旧格式（格式 1 – 7）资源包中，`textures/gui/container/inventory.png` 的 `(0, 198)` 区域通常是空白透明像素；
- 该修改属于 **A 类单纯新增贴图**，旧包既有界面槽位、玩家立绘、配方书按钮等定义方式完全未变；
- 当旧包在 1.18 中以窄屏模式运行时，紧凑小底板仅呈现为透明底色，图标与 Tooltip 交互完全正常，绝不引起游戏崩溃或严重视觉穿崩；
- ViaResourcePack 恪守红线 12 规范，在 `case 8` 中保持原样回退，绝不进行无据伪造。

---

## 三、服务器资源包上限放宽至 250 MB

在 `net/minecraft/client/resources/ClientPackSource.java`（补丁行号 52–125）中，官方将下载大小限制进行了飞跃式提升：

```java
- private static final int MAX_WEB_FILESIZE = 104857600; // 100 MB
+ private static final int MAX_PACK_SIZE_BYTES = 262144000; // 250 MB
```

### 工程与生态影响
1. **彻底打破 100MB 枷锁**：
   - 过去大型 RPG、小游戏或原版生存服务器为了不超出 100MB 限制，被迫对背景音乐（Ogg Vorbis）进行极度降质压缩，甚至牺牲 3D 道具模型质量；
   - 提升至 250MB 后，服务器能够轻松下发完整的原声音乐集、高保真音效库以及 128x / 256x 精致材质；
2. **下载管线哈希现代化**：
   - 废弃了 Apache Commons Codec 的 `DigestUtils.sha1Hex`，全面统一到 Google Guava 的 `Hashing.sha1()` 字节流哈希计算。
