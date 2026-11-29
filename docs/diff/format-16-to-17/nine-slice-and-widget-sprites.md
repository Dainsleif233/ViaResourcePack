# 九宫格精灵元数据演进与控件材质化（Format 16 → 17）

本文档详细记录 23w31a（Format 16）到 23w32a（Format 17）期间，Minecraft 客户端在 **九宫格缩放元数据 Schema（`GuiSpriteScaling.NineSlice`）**、**文本框与滚动条材质化（Widget Sprites）**、**滑杆手柄高度动态化** 以及 **`GuiGraphics` 底层精灵光栅化防御机制** 的源码级演进。

---

## 1. 九宫格元数据 Schema 边框宽松化与交叉合法性校验

### 1.1 边框数值放宽为非负整数（允许 0 边框）

在 23w31a 中，九宫格边框的 Codec 强制要求每个方向的边框必须大于 0：
```java
// 23w31a (Format 16)
ExtraCodecs.POSITIVE_INT.fieldOf("left").forGetter(GuiSpriteScaling.NineSlice.Border::left)
```
而在 23w32a 中，Mojang 将其放宽为非负整数：
```java
// 23w32a (Format 17)
private static final Codec<GuiSpriteScaling.NineSlice.Border> RECORD_CODEC = RecordCodecBuilder.create(
   instance -> instance.group(
         ExtraCodecs.NON_NEGATIVE_INT.fieldOf("left").forGetter(GuiSpriteScaling.NineSlice.Border::left),
         ExtraCodecs.NON_NEGATIVE_INT.fieldOf("top").forGetter(GuiSpriteScaling.NineSlice.Border::top),
         ExtraCodecs.NON_NEGATIVE_INT.fieldOf("right").forGetter(GuiSpriteScaling.NineSlice.Border::right),
         ExtraCodecs.NON_NEGATIVE_INT.fieldOf("bottom").forGetter(GuiSpriteScaling.NineSlice.Border::bottom)
      )
      .apply(instance, GuiSpriteScaling.NineSlice.Border::new)
);
```
**影响分析**：允许资源包作者定义仅在水平方向拉伸（top=0, bottom=0）或仅在垂直方向拉伸（left=0, right=0）的九宫格 Sprite。

### 1.2 引入物理交叉校验（Validation）

在放宽至 `>= 0` 的同时，为了防止资源包配置出“两侧边框相加超过或等于贴图本身尺寸”（导致无法提取中间拉伸块或产生负尺寸切片）的非法元数据，Mojang 增加了显式验证器：

```java
// 23w32a
public static final Codec<GuiSpriteScaling.NineSlice> CODEC = ExtraCodecs.validate(
   RecordCodecBuilder.create(...),
   GuiSpriteScaling.NineSlice::validate
);

private static DataResult<GuiSpriteScaling.NineSlice> validate(GuiSpriteScaling.NineSlice nineSlice) {
   GuiSpriteScaling.NineSlice.Border border = nineSlice.border();
   if (border.left() + border.right() >= nineSlice.width()) {
      return DataResult.error(
         () -> "Nine-sliced texture has no horizontal center slice: " + border.left() + " + " + border.right() + " >= " + nineSlice.width()
      );
   } else {
      return border.top() + border.bottom() >= nineSlice.height()
         ? DataResult.error(
            () -> "Nine-sliced texture has no vertical center slice: " + border.top() + " + " + border.bottom() + " >= " + nineSlice.height()
         )
         : DataResult.success(nineSlice);
   }
}
```

### 1.3 `GuiMetadataSection` 严格可选字段解码

在 `GuiMetadataSection.java` 中，解码 `scaling` 字段时改用 `ExtraCodecs.strictOptionalField`，提高对损坏或拼写错误元数据的容错与严格诊断能力。

---

## 2. 基础控件材质化（Widget Sprites）

### 2.1 文本输入框（`EditBox.java`）

- **23w31a 及历史版本**：
  输入框的背景与边框完全由代码绘制，没有任何纹理文件参与：
  ```java
  // 历史实现
  if (this.isBordered()) {
      int k = this.isFocused() ? -1 : -6250336;
      guiGraphics.fill(this.getX() - 1, this.getY() - 1, this.getX() + this.width + 1, this.getY() + this.height + 1, k);
      guiGraphics.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, -16777216);
  }
  ```
- **23w32a 实现**：
  引入成对的 `WidgetSprites`，使用九宫格精灵绘制：
  ```java
  private static final WidgetSprites SPRITES = new WidgetSprites(
     new ResourceLocation("widget/text_field"), new ResourceLocation("widget/text_field_highlighted")
  );
  ...
  if (this.isBordered()) {
     ResourceLocation resourceLocation = SPRITES.get(this.isActive(), this.isFocused());
     guiGraphics.blitSprite(resourceLocation, this.getX(), this.getY(), this.getWidth(), this.getHeight());
  }
  ```

### 2.2 滚动容器与列表（`AbstractScrollWidget.java` / `AbstractSelectionList.java`）

- **23w31a 及历史版本**：
  - 边框同样使用 `fill` 绘制黑色矩形与灰色边框；
  - 滚动条滑块使用 `fill` 绘制双色凸起矩形（颜色 `-8355712` 与 `-4144960`）。
- **23w32a 实现**：
  - 边框复用 `widget/text_field` 与 `widget/text_field_highlighted`；
  - 滚动条滑块改用独立九宫格精灵 `widget/scroller`：
    ```java
    private static final ResourceLocation SCROLLER_SPRITE = new ResourceLocation("widget/scroller");
    ...
    guiGraphics.blitSprite(SCROLLER_SPRITE, j, k, 8, i);
    ```

### 2.3 红线 12 判定与兜底机制

- **事实依据**：
  在 1.20.1 以及所有旧版客户端资源包中，文本输入框与通用滚动条**从来没有**纹理资产存在，Mojang 官方 Slicer（1.20.2/1.20.5/26.2）中也**从未定义**从旧大图切分 `text_field` 或 `scroller` 的规则。
- **红线 12 约束**：
  “只迁移旧包既有内容的定义变更，不管新版本新加内容……新版本新增的特性、方块、物品、实体贴图、GUI 槽位或分段效果一律不猜测、不补齐、不伪造，交由游戏原版默认资源兜底。”
- **结论**：
  旧包在 Format 16 与 17+ 下运行，这些新增控件贴图自然由 Minecraft 客户端内置的默认材质兜底绘制，ViaResourcePack 绝对不能凭空生成伪造的黑色/灰色方块图片。

---

## 3. 滑杆手柄高度动态化（`AbstractSliderButton.java`）

### 3.1 渲染代码变更

在 23w31a 中，滑杆手柄的绘制高度是写死为 20 像素的：
```java
// 23w31a
guiGraphics.blitSprite(this.getHandleSprite(), this.getX() + (int)(this.value * (this.width - 8)), this.getY(), 8, 20);
```
而在 23w32a 中，手柄高度改为动态读取组件实际高度：
```java
// 23w32a
guiGraphics.blitSprite(this.getHandleSprite(), this.getX() + (int)(this.value * (this.width - 8)), this.getY(), 8, this.getHeight());
```

### 3.2 资源包切片适配与 ViaResourcePack 实现

- 当目标格式为 **Format 16** 时，手柄保留 200×20 像素的宽手柄切片；
- 当目标格式为 **Format 17+** 时，手柄需切为 8×20 像素的紧凑手柄（`COMPACT_HANDLES`），并附带九宫格元数据：
  ```json
  {
    "gui": {
      "scaling": {
        "type": "nine_slice",
        "width": 8,
        "height": 20,
        "border": {"left": 2, "top": 2, "right": 2, "bottom": 3}
      }
    }
  }
  ```
- **ViaResourcePack 实现代码对照**（`ClassicWidgetDetails.java`）：
  ```java
  public static void apply(UpgradeWorkspace workspace, boolean compactSliderHandles) throws IOException {
      Sprite[] sliders = compactSliderHandles ? COMPACT_HANDLES : WIDE_HANDLES;
      apply(workspace, new Sheet(SLIDER, 256, 256, TRACKS[0], TRACKS[1], sliders[0], sliders[1]));
  }
  ```
  `ResourcePackUpgrader.java` 中通过 `target.major() >= 17` 判定传入 `compactSliderHandles`，完美实现了跨越 16 与 17 分界的精确适配！

---

## 4. `GuiGraphics.java` 渲染防护与算法修正

1. **零宽/零高区域跳过防御**：
   在 `blitSprite` 的两个底层重载中增加了 `if (p != 0 && q != 0)` 与 `if (l != 0 && m != 0)` 拦截，避免空矩形产生无效渲染提交或引起矩阵奇异。
2. **`blitTiledSprite` 重构**：
   - 将原版脆弱的 `while` 循环重构为清晰的嵌套 `for` 循环；
   - 增加平铺步长合法性校验：若 `p <= 0 || q <= 0` 则直接抛出 `IllegalArgumentException("Tiled sprite texture size must be positive, got " + p + "x" + q)`。
3. **`blitSprite` 非 stretch 分支参数修复**：
   修复了 23w31a 中将 `textureAtlasSprite` 错误调用为 `resourceLocation` 重载的方法分派 Bug。
