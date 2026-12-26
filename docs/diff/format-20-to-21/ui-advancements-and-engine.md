# Format 20 → 21：`CommonButtons` 拆键、进度系统与界面/引擎改动

本文档梳理 [`refer/diff/20-21.patch`](../../../refer/diff/20-21.patch) 中除旋风人/试炼刷怪笼实验性内容外的全部 11 个界面、交互与引擎修改类，重点验证其中的翻译键拆分与枚举重构。

---

## 1. `CommonButtons.accessibility` 语言键拆分（重点）

### 1.1 源码证据

[`CommonButtons.java`](../../../refer/diff/20-21.patch#L277-L291)：

```java
   public static SpriteIconButton accessibility(int i, OnPress onPress, boolean bl) {
-      return SpriteIconButton.builder(Component.translatable("options.accessibility"), onPress, bl)
-         .width(i)
-         .sprite(new ResourceLocation("icon/accessibility"), 15, 15)
-         .build();
+      Component component = bl ? Component.translatable("options.accessibility") : Component.translatable("accessibility.onboarding.accessibility.button");
+      return SpriteIconButton.builder(component, onPress, bl).width(i).sprite(new ResourceLocation("icon/accessibility"), 15, 15).build();
   }
```

### 1.2 调用方与语言资产核实

对照本地 `1.20.2` 反编译源码及 `1.20.2` / `1.20.3` 客户端 JAR `en_us.json`：

- `SpriteIconButton.builder(Component, OnPress, boolean iconOnly)` 的第 3 个布尔参数 `bl` 表示 `iconOnly`：
  - `bl == true`（`1.20.2` `TitleScreen.java:141` 对应的 `CommonButtons.accessibility(20, ..., true)`）：仅显示图标按钮，继续读取 `options.accessibility`；
  - `bl == false`（`AccessibilityOnboardingScreen.java:68` 的 `CommonButtons.accessibility(150, ..., false)`）：首次启动引导界面的宽文本按钮，在格式 20 之前读取 `options.accessibility`，自格式 21（23w45a）起改为读取新键 **`accessibility.onboarding.accessibility.button`**；
  - `OptionsScreen.java:47` 的 `ACCESSIBILITY` 常量亦仍读取 `options.accessibility`。
- `en_us.json` 对照结果：
  - `options.accessibility`：`1.20.2` 与 `1.20.3` 均为 `"Accessibility Settings..."`；
  - `accessibility.onboarding.accessibility.button`：`1.20.2` 为 `None`（不存在），`1.20.3` 为 `"Accessibility Settings..."`。

### 1.3 迁移判定与当前状态对比

- 属于与格式 18 `options.language → options.language.title` 完全同构的**拆键派生**：
  - `options.accessibility` 仍有两个活跃消费方，**绝对不能删除**；
  - 旧包若在语言文件里自定义过 `options.accessibility`（或格式 18 从 `options.accessibility.title` 迁来的值），升级到格式 21 后在 `AccessibilityOnboardingScreen` 上会因缺少新键而回退原版默认值。
- **项目现状**：[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L40-L114) 当前没有 `case 21`（直接落入 `default`）。若要与 `c3e05f4` 对 `options.language` 的处理保持严格一致，可在 `case 21` 中当存在 `options.accessibility` 且不存在 `accessibility.onboarding.accessibility.button` 时派生新键并保留原键。

---

## 2. 进度类型重构（`FrameType` → `AdvancementType`）

| 类与补丁位置 | 核心变化 | 资产影响 |
| :--- | :--- | :--- |
| `AdvancementToast.java` (`L292-333`) | `FrameType` 改 `AdvancementType`，`displayInfo.getFrame()` 改 `getType()`；颜色 `16746751` / `16776960` 与坐标 `30, 7` / `30, 18` / `30, 11` 及音效 `UI_TOAST_CHALLENGE_COMPLETE` 全不变 | 无 |
| `AdvancementTab.java` (`L334-353`) | `this.display.getBackground()` 返回值由可空改为 `Optional<ResourceLocation>`，改用 `.orElse(TextureManager.INTENTIONAL_MISSING_TEXTURE)`；裁切 `234×113` 不变 | 无 |
| `AdvancementWidget.java` (`L354-383`) | `getFrame()` 改 `getType()`，其余精灵尺寸（`26×26`、`200×26`）与布局完全不变 | 无 |
| `AdvancementWidgetType.java` (`L384-405`) | `frameSprite(FrameType)` 改 `frameSprite(AdvancementType)`，分支返回值 `taskFrameSprite` / `challengeFrameSprite` / `goalFrameSprite` 与 `boxSprite` 不变 | 无 |

**判定**：纯数据包/代码层枚举重命名与可空 API 整理，进度 UI 精灵图 ID 与位置无任何变更。

---

## 3. 其余 UI 与引擎杂项改动

| 类与补丁位置 | 核心变化 | 资产影响 |
| :--- | :--- | :--- |
| `KeyboardHandler.java` (`L1-11`) | 按 `Ctrl+B` 切换复述员开关后追加 `this.minecraft.options.save();` 持久化到 `options.txt` | 无 |
| `GuiGraphics.java` (`L259-276`) & `AbstractContainerScreen.java` (`L406-423`) | `GuiGraphics` 新增带随机种子参数 `k` 的 `renderFakeItem(ItemStack, i, j, k)`；容器槽位绘制遇到 `slot.isFake()` 时转调 `renderFakeItem`，使假槽位（例如合成器预留/配方预览槽场景）中的随机纹理/物品渲染稳定 | 无（模型与物品纹理规则不变） |
| `JigsawBlockEditScreen.java` (`L424-443`) | 移除常量 `MAX_LEVELS = 7`，将深度滑杆插值上界由 `Mth.clampedLerp(0.0, 7.0, this.value)` 扩至 `20.0` | 无（`jigsaw_block.levels` 语言键与布局不变） |
| `EnergySwirlLayer.java` (`L1778-1800`) | 抽取 `protected float yOffset(float f)`（默认 `f * 0.01F`），构造 `RenderType.energySwirl` 时改调 `this.getTextureLocation(entity)`（与父类 `RenderLayer.getTextureLocation(T)` 对齐） | 无（苦力怕/凋灵能量护盾贴图路径与逻辑不变） |
| `ReportEnvironment.java` (`L795-806`) | `getClientVersion()` 内嵌版本字符串 `"23w44a"` → `"23w45a"` | 版本标定 |
