# HUD 混合状态变更与纯 Java 重构

本文件是 [README.md](README.md) §2.2 / §2.4 的展开取证，覆盖 24w11a → 24w12a 补丁中**不涉及任何资源文件路径**的两类改动：`Gui` / `BossHealthOverlay` 的混合状态显式化，以及 GUI 交互修正与 `ItemProperties`/`ItemOverrides`/`CatRenderer`/`FrogRenderer` 的纯 Java 重构。

结论先行：**本文件描述的 9 个文件全部不需要迁移动作**。前者只改变同一张贴图的呈现方式，后者只改 Java 方法与几何常量。这里逐条记录判定依据，避免后续边界复查时反复重推。

---

## 1. HUD 混合状态：同一张贴图，不同呈现

### 1.1 改动内容

24w12a 给 HUD 的血条、食物、护甲、氧气、跳跃条、经验条全部补上了显式混合开关，并把绘制逻辑从 `Gui.renderPlayerHealth` 里抽成独立方法：

| 元素 | 补丁位置 | 新增的混合包裹 |
| :--- | :--- | :--- |
| 跳跃条（jump bar） | [补丁 :75-83](../../../refer/diff/29-30.patch#L75-L83) | `RenderSystem.enableBlend()` / `disableBlend()` 夹住 `blitSprite` |
| 经验条 | [补丁 :91-97](../../../refer/diff/29-30.patch#L91-L97) | 同上 |
| 生命 / 护甲 / 食物 / 氧气整体 | [补丁 :224-260](../../../refer/diff/29-30.patch#L224-L260) | `renderHeart` 内包裹（[:267-271](../../../refer/diff/29-30.patch#L267-L271)） |
| `renderArmor`（新方法） | [补丁 :224](../../../refer/diff/29-30.patch#L224) 起 | 内部沿用同一混合状态 |
| `renderFood`（新方法） | [补丁 :273-308](../../../refer/diff/29-30.patch#L273-L308) | 内部沿用同一混合状态 |
| 载具血量 | [补丁 :311-333](../../../refer/diff/29-30.patch#L311-L333) | `for` → `while` + `enableBlend`（:319）/ `disableBlend`（:333） |
| Boss 血条 | [补丁 :406-414](../../../refer/diff/29-30.patch#L406-L414) | `enableBlend` 从 overlay 的 `if` 内提到 `drawBar` 首行，`disableBlend` 移到末尾 |

### 1.2 对资源包的影响

改动**没有引入任何新路径、新尺寸或新九宫格元数据**。玩家贴图仍是：

- `textures/gui/sprites/hud/heart/*.png`（含 `container`、`blinking` 变体）
- `textures/gui/sprites/hud/food_*.png`
- `textures/gui/sprites/hud/armor_*.png`
- `textures/gui/sprites/hud/air*.png`
- `textures/gui/sprites/hud/jump_bar_*.png`、`experience_bar_*.png`
- `textures/gui/sprites/boss_bar/*.png`

（1.20.3 与 1.20.5 的 `textures/gui/sprites/hud/` 均为 75 条，本补丁没有增删任何一个文件）

**唯一变化是渲染状态**：此前这些 sprite 在这些路径上以不透明方式绘制，贴图里的半透明像素被当作不透明色落屏；24w12a 起它们真正参与 alpha 混合。后果是**同一张旧贴图在格式 30 客户端上可能看起来更淡/更透**。

这属于观感变化而非定义变化：

- 作者若接受新观感 → 什么都不用做；
- 作者若想保持旧观感 → 只能重画贴图（把半透明像素改成不透明，或反之），这是创作行为；
- 自动化迁移既没有可推导的目标（不知道作者想要哪种观感），也不该替作者决定 → **不做任何文件操作**。

判定依据：红线 12 的迁移职责是「旧包既有内容在新版本中的**定义方式**（路径、字段、Schema、贴图组织）发生变化时的等价适配」。此处定义方式未变，只有消费端的渲染状态变了，不属于迁移项。

### 1.3 为什么不能「顺手把半透明像素拍平」

一种看似聪明但错误的想法是：检测到半透明像素就把 alpha 强制成 255，让新客户端上的呈现等于旧客户端。这不可行：

1. 无法区分「作者故意画的半透明高光」与「作者以为会被当作不透明色处理的像素」——两者的字节完全相同；
2. 混合状态是**逐 draw call** 决定的，同一个 sprite 在不同 UI 场景下可能处于不同状态；
3. 拍平会永久破坏贴图，作者后续想在新版上用真半透明就得重画。

因此保持文件原样是唯一正确解。

---

## 2. GUI 交互与布局修正（零资源包影响）

| 文件 | 变化 | 判定 |
| :--- | :--- | :--- |
| `ChatComponent` | `getMessageLineIndexAt` 去掉 `!this.minecraft.options.hideGui &&` 前置判断（[补丁 :421-428](../../../refer/diff/29-30.patch#L421-L428)） | 纯逻辑修正。`hideGui` 时聊天本就不可交互，去掉该判断不改变任何贴图或语言键 |
| `TransferableSelectionList` | 高亮区右边界 `k + l - 3` → `k + l - 3 - (this.parent.scrollbarVisible() ? 7 : 0)`（[补丁 :433-441](../../../refer/diff/29-30.patch#L433-L441)） | 纯几何。滚动条可见时避免高亮压到滚动条，不涉及新贴图 |
| `ExperimentsScreen` | `selectWorld.experiments.info` 提为静态常量 `INFO`（[补丁 :495](../../../refer/diff/29-30.patch#L495)）、`repositionElements` 位置前移、新增 `getNarrationMessage()`（[补丁 :520-521](../../../refer/diff/29-30.patch#L520-L521)） | 语言键未变、未新增按键。屏幕布局由代码算，资源包无从覆写 |
| `Gui` 稀有度取色 | `getRarity().color` → `getRarity().color()`（[补丁 :105-106](../../../refer/diff/29-30.patch#L105-L106)） | 记录组件字段改访问器，零影响 |
| `Minecraft` | `MapDecorationTextureManager` 注册顺序调整、`close()`、getter | 见 [map-decorations-atlas.md](map-decorations-atlas.md) |

`ExperimentsScreen` 的 `INFO` 常量值得单独说一句：它把原本每次 `init` 都重新 `Component.translatable("selectWorld.experiments.info").withStyle(ChatFormatting.RED)` 的写法改成静态常量复用。**语言键字符串一个字符都没改**，所以旧包对该键的翻译继续生效。

---

## 3. 纯 Java 重构

### 3.1 ItemProperties / ItemOverrides：参数由 Item 改为 ItemStack

~~~java
// 24w11a
public static ItemPropertyFunction getProperty(Item item, ResourceLocation resourceLocation)

// 24w12a
public static ItemPropertyFunction getProperty(ItemStack itemStack, ResourceLocation resourceLocation)
~~~

（[补丁 :611-633](../../../refer/diff/29-30.patch#L611-L633)）

方法体内两处取值随之调整：

- `item.getMaxDamage()` → `itemStack.getMaxDamage()`（语义相同，`ItemStack` 转调 `Item`）
- `PROPERTIES.get(item)` → `PROPERTIES.get(itemStack.getItem())`（查表键仍是 `Item`）

`ItemOverrides` 侧删掉 `import net.minecraft.world.item.Item` 与 `Item item = itemStack.getItem();`，调用改为直接传 `itemStack`（[补丁 :565-584](../../../refer/diff/29-30.patch#L565-L584)）。

**对资源包零影响**：`ItemProperties` 的 `PROPERTIES` 表里登记的谓词名（`custom_model_data`、`trim_type`、`angle`、`firework`、`level` 等）与取值逻辑完全未变；`item/*.json` 的 `overrides` 结构也未变。

### 3.2 CatRenderer / FrogRenderer：方法改名与 Holder 拆包

~~~java
// CatRenderer（补丁 :595-596）
- return cat.getResourceLocation();
+ return cat.getTextureId();

// FrogRenderer（补丁 :607-608）
- return frog.getVariant().texture();
+ return frog.getVariant().value().texture();
~~~

两处都是 Java 侧的方法名/包装调整：`Cat` 把「资源位置」语义改名成「纹理 id」；`Frog` 的变体从直接持有变成 `Holder` 包装，取值多一层 `value()`。

**纹理路径本身未动**。这一点用两个 JAR 的目录清单直接核对过：

~~~text
1.20.3  textures/entity/cat/  → 16 条
1.20.5  textures/entity/cat/  → 16 条   (diff 无差异)
1.20.3  textures/entity/frog/ → 16 条
1.20.5  textures/entity/frog/ → 16 条   (diff 无差异)
~~~

因此旧包对猫/青蛙贴图的覆写继续有效，不需要改名或搬迁。

---

## 4. 复查要点

1. 本文件所有条目都**不产生迁移动作**，故没有对应测试；若将来有人把「HUD 混合」误判成需要处理的项，先回到 §1.3 看那三条不可行理由。
2. `ItemProperties` 的签名变化不影响 `item/*.json` 的 Schema，但如果未来某个边界真的改了谓词名，那才是需要处理的情形（可参考格式 28 的 `custom_model_data` 记录）。
3. `CatRenderer`/`FrogRenderer` 的改名提醒：**方法名变化 ≠ 路径变化**。判定始终以「目标版本的读取路径集合」为准，而不是以 Java 方法名为准。
