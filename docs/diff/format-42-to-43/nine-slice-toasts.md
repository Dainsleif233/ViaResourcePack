# Nine-slice 浮层与成就底图（1.21.3 → 24w44a）

本文是 [format-42-to-43](../README.md) 的子文档，讲本边界里**路径不变但加载契约变了**的那一组：4 个新增的 `nine_slice` sidecar，以及配套的 `SystemToast` / `TutorialToast` / `AdvancementWidget` 排版改写。其中 `toast/system.png` 是**全边界唯一的 C 类缺口**（能加载、静默失效）。

## 核心结论

1. **4 个 sidecar 里只有一个改变了实际加载契约：`toast/system.png`。** PNG 尺寸同时从 **160×32 变成 160×64**，border `{left:17, top:30, right:4, bottom:4}`。旧包的 160×32 覆写会按 160×64 的切片边界采样 → 错位。
2. **其余 3 个 sidecar 的 PNG 字节未变**（`toast/tutorial.png` 仍 160×32、`box_obtained.png` / `box_unobtained.png` 仍 200×26），只是补上了缩放声明。旧包不提供 `.mcmeta` 时原版 sidecar 照常生效，**不构成缺口**。
3. **`SystemToast` 删掉了九宫格手工拼贴。** 旧版 `renderBackgroundRow` 把 160×32 的背景分左 4 / 中 152 / 右 4 三段采样后 `blit` 三次；新版单次 `blitSprite(BACKGROUND_SPRITE, 0, 0, this.width(), this.height())` 交给 nine_slice 完成。
4. **`TutorialToast` 与 `AdvancementWidget` 是同一次改造的另两处**：都从「固定尺寸单段绘制」改成「可变高度 + 多行文本」，因此更需要 sidecar 提供几何边界。
5. **红线 12 判定：这 4 个 sidecar 都不补。** 它们是原版 GUI 的系统性缩放改造，不是旧包既有内容在新版定义方式的变化。**需要处置的只有「旧包已经覆写了 `toast/system.png`」这一种 C 类情况。**

## 1. 4 个 sidecar 的完整内容

```json
// assets/minecraft/textures/gui/sprites/toast/system.png.mcmeta
{"gui":{"scaling":{"type":"nine_slice","width":160,"height":64,
  "border":{"left":17,"top":30,"right":4,"bottom":4}}}}
```

```json
// assets/minecraft/textures/gui/sprites/toast/tutorial.png.mcmeta
{"gui":{"scaling":{"type":"nine_slice","width":160,"height":32,"border":3}}}
```

```json
// assets/minecraft/textures/gui/sprites/advancements/box_obtained.png.mcmeta
// 与 box_unobtained.png.mcmeta 内容相同
{"gui":{"scaling":{"type":"nine_slice","width":200,"height":26,"border":10}}}
```

| sidecar | `width`×`height` | `border` | PNG 尺寸变化 | 是否 C 类 |
| :--- | :--- | :--- | :--- | :--- |
| `toast/system.png.mcmeta` | 160×64 | `{17, 30, 4, 4}` | **160×32 → 160×64**（147 B → 169 B） | **是** |
| `toast/tutorial.png.mcmeta` | 160×32 | `3`（四边同值） | 无（字节未变） | 否 |
| `advancements/box_obtained.png.mcmeta` | 200×26 | `10` | 无（字节未变） | 否 |
| `advancements/box_unobtained.png.mcmeta` | 200×26 | `10` | 无（字节未变） | 否 |

> `nine_slice` 的普及度也印证这是一次系统性改造：1.21.3 的 gui `.mcmeta` 共 34 个（28 个已经是 `nine_slice`，6 个还没写 `type`），24w44a 变成 38 个（32 个 `nine_slice`）。本边界新增的 4 个正是把这批「无 type」与「硬编码九宫格」的浮层统一收编。

## 2. `toast/system.png`：唯一的 C 类项

### 2.1 旧实现（1.21.3）

`SystemToast.renderBackgroundRow` 把背景当**固定 160×32** 的三段横向拼接：

```java
// 1.21.3  SystemToast（补丁 :1002-1009 被删除的九行）
guiGraphics.blit(BACKGROUND_SPRITE, i, j, 0, 0, 4, 32);        // 左 4px
guiGraphics.blit(BACKGROUND_SPRITE, i + 4, j, 4, 0, w - 8, 32); // 中段拉伸
guiGraphics.blit(BACKGROUND_SPRITE, i + w - 4, j, 156, 0, 4, 32); // 右 4px
```

尺寸完全硬编码：宽 160、高 32、左右各 4px 边框。**任何 160×32 的覆写都能正确显示。**

### 2.2 新实现（24w44a）

```java
// 24w44a  SystemToast（补丁 :985）
guiGraphics.blitSprite(RenderType::guiTextured, BACKGROUND_SPRITE, 0, 0,
    this.width(), this.height());
```

单次调用，几何全交给 sidecar：宽 160 / 高 64 / 上边框 30 / 下边框 4。**背景图从「两行文字高」拉高到「四行文字高」，上边框占了近一半。**

### 2.3 后果

| 旧包做法 | 新版行为 | 判定 |
| :--- | :--- | :--- |
| 不覆写 `toast/system.png` | 原版 160×64 图 + 原版 sidecar，正常 | 无影响 |
| 覆写 160×32 的 `toast/system.png`，不带 `.mcmeta` | 用旧包的 160×32 图，但 sidecar 仍来自原版（声明 160×64），按 160×64 的边界做九宫格切片 | **错位 / 越界采样**，UI 花屏 |
| 覆写 160×32 的 `toast/system.png` + 自带 `.mcmeta`（旧式无 `nine_slice`） | 旧 sidecar 胜出，退化为「按旧规则缩放」，可能反而正确 | 需逐包复核 |

> 「错位」的具体表现形式（是贴图拉花、越界取到透明像素，还是加载期报一条 warning）**未做运行时实测**，属本组需 lead 复核的点之一；但三种表现都足以判定「旧覆写在新版不等价」。

### 2.4 判定

`toast/system.png` 是**唯一**同时满足「路径未变 + 加载契约变了 + 旧覆写仍能加载」的资产，因此按 C 类处理：**保留并警告**，或**删除并警告由原版接管**。不能静默放过——静默放过等于把一个肉眼可见的花屏留给用户。

## 3. 配套的排版改写

### 3.1 `SystemToast`

| 项 | 1.21.3 | 24w44a |
| :--- | :--- | :--- |
| 背景绘制 | `renderBackgroundRow` 三段 `blit` | 单次 `blitSprite` |
| 高度 | 硬编码 32 | sidecar 驱动（160×64） |

### 3.2 `TutorialToast`（补丁 :1093-1095）

| 项 | 1.21.3 | 24w44a |
| :--- | :--- | :--- |
| 构造签名 | 无 `Font` 参数 | `TutorialToast(Font font, Icons icons, Component component, @Nullable Component component2, boolean bl, int i)` |
| 文本布局 | 单行 | `font.split(component.copy().withColor(-11534256), 126)` + `font.split(component2, 126)` 拼成 `lines` |
| 内边距常量 | — | `PADDING_TOP = 7`、`PADDING_BOTTOM = 3`、`LINE_SPACING = 11`、`TEXT_LEFT = 30`、`TEXT_WIDTH = 126` |
| 高度计算 | 固定 | `height() = 7 + contentHeight() + 3`，`contentHeight() = Math.max(this.lines.size(), 2) * 11` |
| 进度条位置 | `PROGRESS_BAR_Y = 28` | `PROGRESS_BAR_MARGIN_BOTTOM = 4`（绘制为 `int m = i - 4`） |
| 背景贴图 | `toast/tutorial.png` 160×32 | 同名同字节，新增 `nine_slice` sidecar（border 3） |

### 3.3 `AdvancementWidget`（55/36）

| 项 | 1.21.3 | 24w44a |
| :--- | :--- | :--- |
| 标题 | 单行 `font.substrByWidth(...)` | 多行 `font.split(..., 163)` + 新增 `drawMultilineText` |
| 纵向位置 | `TITLE_Y = 9` | 拆成 `TITLE_PADDING_TOP = 9` 与 `TITLE_PADDING_BOTTOM = 8`（[补丁 :1496-1497](../../../refer/diff/42-43.patch#L1496-L1497)） |
| 最小宽度 | — | 新增 `TITLE_MIN_WIDTH = 80` |
| 描述颜色 | `-5592406` | `-16711936` |
| 底图 | `advancements/box_{obtained,unobtained}.png` 200×26 | 同名同字节，新增 `nine_slice` sidecar（border 10） |

这三处的共同模式：**几何从代码常量搬到 sidecar**。代码侧因此不再关心「160×32 还是 160×64」，但也因此**失去了对旧图尺寸的兼容**——这正是 C 类缺口的来源。

## 4. 红线 12 判定与处置

| 对象 | 判定 | 理由 |
| :--- | :--- | :--- |
| 4 个 `.mcmeta` sidecar 本身 | **不生成** | 原版既有内容在新版新增了缩放声明，但旧包从未定义过它们（1.21.3 无这些 sidecar），属新版本新增资源 |
| `toast/system.png` 的 160×64 新图 | **不生成** | 原版素材更新 |
| 旧包覆写的 160×32 `toast/system.png` | **需处置**（保留 + 警告，或删除 + 警告） | C 类：能加载但静默失效；按「无法消费即删」的同类口径应至少给出可见警告 |
| 旧包覆写的 `tutorial.png` / `box_*.png` | **不动** | PNG 字节未变，原版 sidecar 生效，行为等价 |

## 5. 观察项

1. **「路径没变」是最容易漏检的变更形态。** 资产差分里 `toast/system.png` 落在 `chgl`（内容变更）而不是 `addl`/`reml`，只看增删列表会把它当成「原版素材小更新」略过；真正要看的是 PNG 尺寸与 sidecar 的对应关系。
2. **`reml = 0` 不代表「零缺口」。** 本边界 25 个删除项全是槽位贴图，`toast/system.png` 一个都没删，却是唯一的 C 类缺口。**删除列表只能抓 B 类，C 类要从 `chgl` 里捞。**
3. **几何搬进 sidecar 后，代码侧的可读性换来了对旧图的不兼容。** 旧代码里的 `4 / 152 / 4` 虽然硬编码，但它同时是「160×32 契约」的一部分；搬到 sidecar 后契约变成 160×64，而**没有任何机制去校验旧覆写的实际尺寸**。这类改造在原版内部是净收益，对资源包兼容是净损失。
4. **同一个 sidecar 目录里可以混着「必须处置」和「完全不动」两种。** 4 个里只有 1 个有问题，另外 3 个的 PNG 字节完全相同、行为完全等价。按目录整体处理会制造 3 个假阳性警告。
