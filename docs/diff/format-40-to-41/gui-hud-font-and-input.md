# HUD、字体、崩溃报告与输入处理

> 覆盖 `Gui`、`Font`、`BakedGlyph`、`EmptyGlyph`、`Screen`、`MouseHandler`、`KeyboardHandler`、`Minecraft`、`WorldOpenFlows`（9 个文件）。结论：**零资源包定义变更**。

## 1. HUD 空气泡重做

`Gui` 把原来内联在 `renderPlayerHealth` 的空气泡循环抽成独立方法，并引入新常量：

| 常量 | 值 |
|---|---|
| `NUM_AIR_BUBBLES` | 10 |
| `AIR_BUBBLE_SIZE` | 9 |
| `AIR_BUBBLE_SEPERATION` | 8 |
| `AIR_BUBBLE_POPPING_DURATION` | 2 |
| `EMPTY_AIR_BUBBLE_DELAY_DURATION` | 4 |

新增 `renderAirBubbles`、`getAirBubbleYLine`、`getCurrentAirSupplyBubble`、`getEmptyBubbleDelayDuration`、`playAirBubblePoppedSound`，并新增状态字段 `lastBubblePopSoundPlayed`。气泡现在分三种状态绘制：满泡 `AIR_SPRITE`（`hud/air`）、破裂中的 `AIR_POPPING_SPRITE`（`hud/air_bursting`，旧常量名 `AIR_BURSTING_SPRITE`）、空泡 `AIR_EMPTY_SPRITE`（`hud/air_empty`）。

**资源语义**：`hud/air_empty.png` 是本版新增的精灵（JAR 里唯一新增文件），属「增」，按红线 12 不补齐；`hud/air_bursting` 与 `hud/air` 路径未变。字幕 `subtitles.ui.hud.bubble_pop` 也是新键。

## 2. 南瓜模糊遮罩

旧代码：

```java
ItemStack itemStack = this.minecraft.player.getInventory().getArmor(3);
if (itemStack.is(ItemTags.GAZE_DISGUISE_EQUIPMENT)) {
   this.renderTextureOverlay(guiGraphics, PUMPKIN_BLUR_LOCATION, 1.0F);
}
```

新代码遍历全部装备槽，读 `DataComponents.EQUIPPABLE` 的 `cameraOverlay` 并以 `withPath(string -> "textures/" + string + ".png")` 解析。原版 `Items.CARVED_PUMPKIN`（26.4 源码 `src/net/minecraft/world/item/Items.java:520`）设置 `setCameraOverlay(Identifier.withDefaultNamespace("misc/pumpkinblur"))`，因此最终路径仍是 `textures/misc/pumpkinblur.png`，该文件在 1.21.2-pre1 中仍存在。判定：无需迁移（路径不变）；旧包的覆写继续生效。

## 3. 字体渲染批处理

`Font.StringRenderOutput` 不再在 `accept` 里立刻取 buffer 绘制，而是把每个字形记录为 `BakedGlyph.GlyphInstance`（record：`x`、`y`、`color`、`glyph`、`style`、`boldOffset`），在 `finish(float)` 里统一 flush；背景色与 `Effect` 也改到 `finish` 阶段绘制。`BakedGlyph.Effect` 由普通类改为 record，`BakedGlyph.render` 变为私有、新增 `renderChar(GlyphInstance, Matrix4f, VertexConsumer, int)` 处理粗体偏移，`EmptyGlyph` 覆写为 no-op。

**资源语义**：`font/*.json` 在两版之间零变化（provider 定义、filter、size/oversample 都不涉及），这是纯渲染路径重构。

## 4. 崩溃报告 API

`Screen.wrapScreenError(Runnable, String, String)` 被删除，替换为实例方法：

```java
public void fillCrashDetails(CrashReport crashReport) {
   CrashReportCategory crashReportCategory = crashReport.addCategory("Affected screen", 1);
   crashReportCategory.setDetail("Screen name", () -> this.getClass().getCanonicalName());
}
```

`KeyboardHandler`、`MouseHandler`、`Minecraft`（`tick`）各自内联 try/catch，并在崩溃报告里补充 Key / Scancode / Mods / Mouse 坐标等细节；`Minecraft.fillReport` 把系统信息收集包进 try/catch，失败只记日志。`charTyped` 改用 `Character.isBmpCodePoint` / `highSurrogate` / `lowSurrogate` 拆分代理对。

## 5. 内存回收

- `Minecraft.emergencySaveAndCrash` 在生成报告前调用 `MemoryReserve.release()`。
- `Minecraft.emergencySave` 与 `WorldOpenFlows` 的 OOM 分支删除 `System.gc()`。

## 6. 资源包侧结论

本组 9 个文件全部是 Java 侧行为与渲染重构，唯一新增资源是 `hud/air_empty.png`。旧资源包无需任何迁移动作。
