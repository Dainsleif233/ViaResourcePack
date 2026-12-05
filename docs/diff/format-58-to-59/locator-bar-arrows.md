# 定位条箭头：14×5 横向双帧 → 7×10 纵向双帧 + animation 边车

## 1 证据与版本

- 边界：资源包格式 58（25w17a）→ 59（25w18a），补丁 `refer/diff/58-59.patch`。
- 客户端快照：`C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/c_25w17a.jar` 与 `c_25w18a.jar`（`pack_version {resource 58/59, data 74/75}`）。
- 相关文件（都在 `assets/minecraft/textures/gui/` 下）：
  - `sprites/hud/locator_bar_arrow_up.png`（58：14×5 → 59：7×10）
  - `sprites/hud/locator_bar_arrow_up.png.mcmeta`
  - `sprites/hud/locator_bar_arrow_down.png`（58：14×5 → 59：7×10）
  - `sprites/hud/locator_bar_arrow_down.png.mcmeta`
- 两张图都是 8 位灰度 + alpha（PNG color type 4）。
- `sprites/hud/locator_bar_background.png.mcmeta` 只有空白差异（`"right" : 5` → `"right": 5`），与箭头无关。

## 2 旧实现（58 / 25w17a）

### 2.1 渲染器

`net/minecraft/client/gui/contextualbar/LocatorBarRenderer`（补丁上下文）：

```java
private static final Int2ObjectMap<ResourceLocation> LOCATOR_BAR_ARROWS = new Int2ObjectArrayMap(
   Map.of(1, ResourceLocation.withDefaultNamespace("hud/locator_bar_arrow_up"),
          -1, ResourceLocation.withDefaultNamespace("hud/locator_bar_arrow_down")));
private static final int ARROW_WIDTH = 7;
private static final int ARROW_HEIGHT = 5;
private static final int ARROW_LEFT = 1;
private static final int ARROW_ANIMATION_FRAMES = 2;
private static final int ARROW_ANIMATION_TICKS_SPEED = 14;
private static final int ARROW_ANIMATION_FRAME_TICK = 9;
private float arrowAnimationTicks;
...
this.arrowAnimationTicks = this.arrowAnimationTicks + deltaTracker.getGameTimeDeltaTicks();
int j = this.arrowAnimationTicks % 14.0F > 9.0F ? 7 : 0;
...
int n = trackedWaypoint.pitchDirectionToCamera(level, this.minecraft.gameRenderer);
if (n != 0) {
   int o = n < 0 ? 9 : -5;
   guiGraphics.blitSprite(RenderPipelines.GUI_TEXTURED, LOCATOR_BAR_ARROWS.get(n),
         14, 5, j, 0, k + m + 1, i + o - 1, 7, 5);
}
```

- 带显式纹理尺寸的重载把 u/v 按 **传入的 14×5** 归一化：`u=0` 取左半，`u=7` 取右半，`v=0`、高 5 取满高。与 PNG 实际分辨率无关（高清包也按「左半/右半」切）。
- 第二帧只显示 4 个 tick：`ticks % 14 > 9` 即 ticks 10–13；其余 10 个 tick 显示第一帧。
- 向下箭头 y 锚点 `i + 8`，向上 `i - 6`。

### 2.2 资产

`locator_bar_arrow_up.png` 与 `_down.png` 都是 14×5，边车：

```json
{
    "gui": {
        "scaling": {
            "type": "tile",
            "width": 14,
            "height": 5
        }
    }
}
```

## 3 新实现（59 / 25w18a）

### 3.1 渲染器

```java
private static final ResourceLocation LOCATOR_BAR_ARROW_UP = ResourceLocation.withDefaultNamespace("hud/locator_bar_arrow_up");
private static final ResourceLocation LOCATOR_BAR_ARROW_DOWN = ResourceLocation.withDefaultNamespace("hud/locator_bar_arrow_down");
private static final int ARROW_WIDTH = 7;
private static final int ARROW_HEIGHT = 5;
private static final int ARROW_LEFT = 1;
private static final int ARROW_PADDING = 1;

PitchDirection pitchDirection = trackedWaypoint.pitchDirectionToCamera(level, this.minecraft.gameRenderer);
if (pitchDirection != PitchDirection.NONE) {
   int m;
   ResourceLocation resourceLocation2;
   if (pitchDirection == PitchDirection.DOWN) {
      m = 6;
      resourceLocation2 = LOCATOR_BAR_ARROW_DOWN;
   } else {
      m = -6;
      resourceLocation2 = LOCATOR_BAR_ARROW_UP;
   }
   guiGraphics.blitSprite(RenderPipelines.GUI_TEXTURED, resourceLocation2, j + l + 1, i + m, 7, 5);
}
```

- 手写帧偏移与 tick 常量全部删除，改由精灵自带的动画系统播放；渲染器只画 7×5。
- 向下箭头 y 锚点由 `i + 8` 改为 `i + 6`（向上保持 `i - 6`）。

### 3.2 资产

`locator_bar_arrow_up.png` 与 `_down.png` 都是 7×10，边车：

```json
{
    "animation": {
        "frames": [
            { "index": 0, "time": 10 },
            { "index": 1, "time": 4 }
        ],
        "height": 5
    }
}
```

没有 `width`：帧宽默认取纹理宽度 7；`height: 5` 把 7×10 切成上下两帧。

## 4 逐像素与逐刻对照

### 4.1 像素

把 58 的图按 x 对半切（左 7×5、右 7×5），与 59 的图按 y 对半切（上 7×5、下 7×5）逐字节比较（含 alpha）：

| 文件 | 旧左半 = 新上半 | 旧右半 = 新下半 | 旧左半 = 旧右半 | 新上半 = 新下半 |
|---|---|---|---|---|
| `locator_bar_arrow_up.png` | 是 | 是 | 否 | 否 |
| `locator_bar_arrow_down.png` | 是 | 是 | 否 | 否 |

结论：59 的原版图就是把 58 的两帧**纵向叠起来**，像素完全一致；两帧本身并不相同（第二帧是箭头轮廓的收缩/偏移帧）。

### 4.2 时间

| ticks % 14 | 0–9 | 10–13 |
|---|---|---|
| 58 渲染器 | 帧 0（u=0） | 帧 1（u=7） |
| 59 边车 | 帧 0，`time:10` | 帧 1，`time:4` |

两者逐 tick 等价。58 用浮点累计的 `deltaTracker.getGameTimeDeltaTicks()`，59 的动画按整 tick 推进；在 20 tps 下没有差别。

## 5 旧包覆写在 59 的后果

### 5.1 只覆写 14×5 PNG（边车继承原版 animation）

- 帧宽默认取纹理宽度 14（元数据没有 `width`），帧高由边车 `height:5` 给出 ⇒ 帧数 =（14/14）×（5/5）= 1。
- 第二帧 `index:1` 越界，`SpriteContents` 构造时打印
  `Invalid frame index on sprite hud/locator_bar_arrow_up frame 1: 1` 并把该帧从帧表里移除；帧表只剩 1 项时返回 `null`，动画整体作废。
- 结果：精灵仍是静态 14×5，渲染器绘制左上 7×5（第一帧），没有第二帧动画，每个箭头还会多一条无效帧警告。

### 5.2 覆写 PNG + 旧 `gui.scaling` 边车

- 边车没有 `animation` 段，`SpriteContents` 直接跳过动画。
- `GuiSpriteScaling` 在 59 仍存在（本边界未改），tile 缩放仍可能参与 7×5 区域的绘制；但无论缩放如何，都只有左上 7×5 被采样，第二帧没有消费者。

### 5.3 覆写 PNG + 自带 `animation`

- 帧序列由作者定义。如果作者在 58 就写了 `width:7`/`height:5` 之类的分帧，59 会继续按同一份元数据播放；若其帧号针对 14×5 的横向布局，则只在作者自洽时正确。迁移不碰这种文件（无法判断作者意图）。

### 5.4 高清包（如 28×10）

- 58：按 14×5 归一化，左半/右半、满高。
- 59：不迁移时仍是 28×10，边车继承 `height:5` ⇒ 帧数 =（28/28）×（10/5）= 2，帧高 5；渲染器取左上 7×5，只看到第一帧的四分之一。
- 迁移后应为 14×20 + `height:10`，恢复「左右各半、全高」的语义。

### 5.5 只覆写边车（没有 PNG）

- 14×5 的旧 tile 缩放会作用到原版 7×10 动画精灵上。是否破坏动画取决于 scaling 分支；本方案不动它（避免写出与原版重复的 animation 影子覆写），只在文档记录。

### 5.6 证据：`SpriteContents` 的帧校验（`hnu.class` 字节码）

- 帧来源：`AnimationMetadataSection` 的帧表（`hpp.a()` 为 `Optional<List<hpo>>`）。
- 逐帧校验：`duration > 0` 与 `0 <= index < frameCount`，失败分别打印 `Invalid frame duration on sprite {} frame {}: {}`、`Invalid frame index on sprite {} frame {}: {}` 并把该帧移出列表。
- 校验后若 `frames.size() <= 1` 则返回 `null`（动画关闭）；否则还有 `Unused frames in sprite {}: {}` 的未使用帧提示。

## 6 迁移规则（已实现）

只处理 `assets/minecraft/textures/gui/sprites/hud/locator_bar_arrow_{up,down}.png` 及其同名 `.mcmeta`：

1. PNG 不存在：不动。
2. 边车已有 `animation`：不动。
3. 宽度为奇数：不动并告警。
4. 其余：左/右两半纵向叠成 `(w/2) × (2h)`，像素原样搬运。
   - 边车存在：删 `gui` 段，写 `animation`（`frames` 10/4、`height: h`），其他段保留。
   - 边车不存在且 `h == 5`：不新增边车（继承原版）。
   - 边车不存在且 `h != 5`：新增边车，`height: h`。
5. 每个改写文件留一条告警。

实现：`IntermediatePackUpgrades` 的 `case 59` → `migrateLocatorBarArrows59`（逐方向 `migrateLocatorBarArrow59`）；`IntermediateFormat59UpgradeTest` 覆盖上表情形，自定义命名空间的同名路径不动。

这样 14×5 的旧图得到与原版 59 完全相同的 7×10 + 10/4 动画；高清图得到比例一致的结果。

## 7 红线判定

- **红线 12（只迁移旧包既有内容的定义变化）**：箭头在 58 是合法的旧包内容，59 改变了它的组织方式（横向双帧 → 纵向双帧 + 元数据驱动），必须完整迁移；不涉及新版本新增内容。
- **红线 13（改）**：这是「改」，且可以在像素级无损完成，不需要删除。
- **红线 14（不为未来适配）**：只按 59 的 `height:5`/10/4 语义写，后续节点若再改由后续节点负责。
