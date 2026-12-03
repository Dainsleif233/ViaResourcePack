# Format 58 → 59 源码级变更分析（25w17a → 25w18a）

本边界共 148 个客户端类文件：146 个修改 + 2 个新增 + 0 个删除，6188 行 diff、373 个 hunk、+1092 / −1390，是本批四个边界里类文件补丁体积最大的一个。但资源包侧 `assets/` 只动了 9717 → 9718（新增 1、删除 0、变更 7），且**着色器零变化**——这是一个「补丁很大、资源包面很窄」的边界。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串为锚点确认（[refer/diff/58-59.patch:5923](../../../refer/diff/58-59.patch#L5923)），下同。*

## 核心结论

1. **定位条箭头从「Java 手动切帧的 14×5 横向双帧图」改为「mcmeta 驱动的 7×10 纵向双帧图集」**：`locator_bar_arrow_up.png` 与 `locator_bar_arrow_down.png` 的像素布局、边车 schema 与动画驱动方式同时改变（[58-59.patch:2144](../../../refer/diff/58-59.patch#L2144) 的 `LocatorBarRenderer` 与 JAR 双版本实测）。**两版的两帧像素逐点相同**，所以这是一次**可无损等价迁移的重排**——位置从横向并排改成纵向堆叠，动画时序从 Java 常量（`ARROW_ANIMATION_FRAMES = 2`、`ARROW_ANIMATION_TICKS_SPEED = 14`、`ARROW_ANIMATION_FRAME_TICK = 9`）挪进 `.mcmeta`（`frames: [{index:0,time:10},{index:1,time:4}]`，时间完全相同）。
2. **旧包只覆写 png、不覆写 mcmeta 时会被新边车切成单帧并横向压扁**：新 `.mcmeta` 声明 `animation.height = 5`，套在旧 14×5 图上只能切出 1 帧（14×5），`index 1` 触发 `Invalid frame index on sprite {} frame {}: {}` 后被丢弃，最终把整张 14×5（含左右两帧）压进 7×5 的绘制矩形 ⇒ 画面出现两张被压扁的箭头叠加、无动画。
3. **这是本批唯一一个「消费侧尺寸没变、只有资源排布变」的边界**：58 的 `blitSprite(…, 14, 5, j, 0, x, y, 7, 5)` 与 59 的 `blitSprite(…, x, y, 7, 5)`（[58-59.patch:2216-2233](../../../refer/diff/58-59.patch#L2216-L2233)）绘制目标都是 `7×5`。变的是「哪块像素被当成一帧」——58 由 Java 传 `u = j ∈ {0, 7}` 挑左右半张，59 由图集动画按 `height:5` 纵向切帧。
4. **`waypoint_style/bowtie.json` 是 58 引入的新资源类型的第二个实例**（`{"near_distance":64,"sprites":[...]}`），纯新增内容（红线 12），旧包不可能存在 ⇒ 不迁移、不补齐。
5. **`locator_bar_background.png.mcmeta` 只有排版差异**（`"right" : 5` 多一个空格），`nine_slice` 12×5 + 边框 5/5/1/1 逐项相同 ⇒ 零影响。
6. 项目**没有 `case 59`**，`waypoint_style` / `locator_bar` 在全仓 `src/` 下 **0 处引用**。本边界因此留下一个**真实缺口**：箭头图集的等价重排尚未实现（§4.1，状态**可做**）。

---

## 1. 版本与格式跃迁事实（148 个文件全览）

| 组 | 文件数 | 内容 | 资源包影响 |
| --- | --- | --- | --- |
| `gui/screens` | 72 | 各功能界面重写与布局迁移，含新增 `BookSignScreen` | 无 |
| `gui/components` | 32 | 组件与滚动条实现 | 无 |
| `gui/render` | 17 | GUI 渲染状态、新增 `ScreenArea` | 无 |
| `gui/contextualbar` | 4 | 快捷栏语境提示，含定位条箭头改用内置动画 | 见 §2.3 |
| `client/multiplayer` | 4 | 会话与玩家列表 | 无 |
| `client/*` | 3 | 客户端主循环 | 无 |
| `gui/*`（根） | 3 | 图标与工具栏 | 无 |
| `gui/font` | 2 | 字形图集 | 无 |
| `renderer/*`（根） | 2 | 通用渲染 | 无 |
| `client/resources` | 2 | 资源重载 | 无 |
| `client/data` | 1 | 资源提供器 | 无 |
| `gui/navigation` | 1 | 界面导航 | 无 |
| `renderer/blockentity` | 1 | 方块实体渲染 | 无 |
| `renderer/debug` | 1 | 调试渲染 | 无 |
| `renderer/texture` | 1 | 纹理图集 | 无 |
| `client/server` | 1 | 服务器列表 | 无 |
| `client/sounds` | 1 | 声音事件处理 | 无 |
| **合计** | **148** | 146 改 + 2 新增 + 0 删除 | — |

新增 2 个：`client/gui/render/state/ScreenArea.java`、`client/gui/screens/inventory/BookSignScreen.java`。

> 本补丁只覆盖 `net/minecraft/client/**` 一侧——148 个文件路径前缀全部是 `net/minecraft/client/`。`gui/screens` 单组 72 个文件是补丁行数的主要来源，与资源包无关。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w17a（格式 58） | 25w18a（格式 59） |
| --- | --- | --- |
| JAR sha1 | `213e49c5ad5361ba89e4e35529fb36ec46617fc3` | `d3dd4330832a796188a99c032bd0bdc6f18034c2` |
| JAR 大小 | 29229358 字节 | 29315330 字节 |
| pack_version | resource 58 / data 74 | resource 59 / data 75 |
| world_version | 4425 | 4426 |
| assets 条目数 | 9717 | 9718 |
| 新增 / 删除 / 变更 | — | +1 / −0 / ~7 |
| `shaders/core` | 72 | 72 |
| `shaders/post` | 15 | 15 |
| `shaders/program` | 0（目录不存在） | 0（目录不存在） |
| build_time | 2025-04-22T12:48:34+00:00 | 2025-04-29T12:18:03+00:00 |

### 1.2 assets/ 逐条差分明细

| 类别 | 条目 | 说明 |
| --- | --- | --- |
| 新增·资源类型 | `waypoint_style/bowtie.json` | `{"near_distance":64,"sprites":["minecraft:bowtie","minecraft:default_0",…,"minecraft:default_3"]}` |
| 变更·精灵 | `textures/gui/sprites/hud/locator_bar_arrow_down.png` | **14×5 → 7×10**（4116 → 85 字节，原版图内容换代） |
| 变更·边车 | `…/locator_bar_arrow_down.png.mcmeta` | `gui.scaling.type=tile(14×5)` → `animation.frames=[{0,10},{1,4}], height:5` |
| 变更·精灵 | `textures/gui/sprites/hud/locator_bar_arrow_up.png` | **14×5 → 7×10**（4344 → 86 字节） |
| 变更·边车 | `…/locator_bar_arrow_up.png.mcmeta` | 同上 |
| 变更·边车 | `…/locator_bar_background.png.mcmeta` | 仅 `"right" : 5` 多一个空格，`nine_slice` 参数逐项相同 |
| 变更·非着色器 | `lang/en_us.json`、`lang/deprecated.json` | 文案增删 |

子目录计数：`shaders/core` 72 → 72（改 0）；`shaders/post` 15 → 15（改 0）；`shaders/include` 6 → 6（改 0）。**本边界无任何着色器源码变化。**

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类：无

本边界没有「旧文件彻底失去消费者」的情形。两个箭头 png 与其边车在 59 仍被 `LocatorBarRenderer` 消费，路径与命名都没变——变的是**图集内的帧排布与动画声明位置**。

### 2.2 A 类：新增资源实例

| 条目 | 判定依据 |
| --- | --- |
| `waypoint_style/bowtie.json` | 与 58 引入的 `default.json` 同类，由 `WaypointStyleManager` 通过 `FileToIdConverter.json("waypoint_style")` 装填 |

**判定：新增内容，不迁移（红线 12）。** 58 之前不存在 `waypoint_style/` 目录，旧包不可能持有它；缺失时 `WaypointStyleManager.get()` 返回 `MISSING`，由原版 `default.json` 兜底。

### 2.3 B 类：原版精灵的帧排布与动画声明搬家（钉 `assets/minecraft/` 精确路径）

| 覆写对象 | 58 形态 | 59 形态 |
| --- | --- | --- |
| `locator_bar_arrow_up.png` | 14×5，**左 7×5 = 帧 0，右 7×5 = 帧 1**（横向并排） | 7×10，**上 7×5 = 帧 0，下 7×5 = 帧 1**（纵向堆叠） |
| `locator_bar_arrow_up.png.mcmeta` | `{"gui":{"scaling":{"type":"tile","width":14,"height":5}}}` | `{"animation":{"frames":[{"index":0,"time":10},{"index":1,"time":4}],"height":5}}` |
| `locator_bar_arrow_down.png` 与边车 | 同上 | 同上 |
| 绘制调用 | `blitSprite(GUI_TEXTURED, arrow, 14, 5, j, 0, x, y, 7, 5)`，`j = arrowAnimationTicks % 14 > 9 ? 7 : 0` | `blitSprite(GUI_TEXTURED, arrow, x, y, 7, 5)`，由图集动画自行选帧 |
| 动画时序 | Java 常量：帧 0 显示 `0..9` 刻（10）、帧 1 显示 `10..13` 刻（4），周期 14 | mcmeta：`time: 10` 与 `time: 4`，周期 14 |

**关键实测（逐像素比对）**：把 58 的 14×5 按左/右半切开，与 59 的 7×10 按上/下半切开，两帧**逐点完全一致**（`old-horizontal-frame0 == new-vertical-frame0 : True`、`old-horizontal-frame1 == new-vertical-frame1 : True`）。所以这不是美术重画，是**同一组像素的重新排布**。

**判定：B 类，且可无损迁移（可做）。** 三个要点：

1. **旧包的合法设计是「两张 7×5 横向并排」**，因为 58 的 Java 正是在 `u = 0` 与 `u = 7` 两处裁剪同一个 14×5 图。所以「把 14×5 拆成左右两半、纵向堆成 7×10」对任意作者素材都是**保真变换**，不会读出作者没画过的像素。
2. **必须同时改边车**：只改 png 不改 mcmeta，新边车的 `height: 5` 会把 7×10 图切成 2 帧（正确），但缺 `frames` 的时间表就退回默认每帧 1 刻；只改 mcmeta 不改 png（旧 14×5），则图被切成 1 帧 14×5 且 `index 1` 越界——日志出现 `Invalid frame index on sprite {} frame {}: {}`，绘制时把含两帧的整图压进 7×5。
3. **动画时序可以直接照抄**：mcmeta 的 10/4 与 58 的 `% 14 > 9` 判定逐刻等价（0–9 共 10 刻显示帧 0，10–13 共 4 刻显示帧 1），不需要额外推导。

### 2.4 零影响

| 条目 | 判定 |
| --- | --- |
| `locator_bar_background.png.mcmeta` | 仅空格排版差异，`nine_slice` 的 width/height/border 四项逐项相同 |
| `waypoint_style/bowtie.json` | 新增内容（红线 12） |
| `lang/en_us.json`、`lang/deprecated.json` | 文案增删，旧包覆写行为不变 |
| 146 个 `gui/**` 类文件 | 纯客户端界面实现，无资源包路径变化 |

**判定：零影响。**

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| --- | --- |
| [locator-bar-arrow-frames.md](locator-bar-arrow-frames.md) | 箭头图集逐像素对照、两种失败形态的推演与迁移规则伪代码 |
| [../format-57-to-58/README.md](../format-57-to-58/README.md) | 上一边界：`waypoint_style` 类型引入、`locator_bar_player` 失去消费者 |
| [../format-59-to-60/README.md](../format-59-to-60/README.md) | 下一边界：雾 API 全量重写、图集合并、立方体贴图（箭头在本边界不再变化） |
| [../../research/migration-gaps.md](../../research/migration-gaps.md) | 缺口总表 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| --- | --- | --- | --- |
| 箭头 14×5 横向双帧 → 7×10 纵向双帧 | 是（等价重排，像素保真） | 无 | **缺口①（可做）** |
| 箭头边车 `tile(14×5)` → `animation(frames 10/4, height 5)` | 是（与时序逐刻等价） | 无 | **缺口①（可做）** |
| `locator_bar_background.png.mcmeta` 排版差异 | 否 | — | pass-through 正确 |
| `waypoint_style/bowtie.json` | 否 | — | 新增内容，不迁移 |
| `lang/*.json` | 否 | — | pass-through 正确 |
| 146 个 GUI 类文件 | 否 | — | 零影响 |

当前实现入口：**无**。[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 的 `apply` switch（[:60-163](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L163)）里没有 `case 59`。

### 4.1 ① 箭头图集等价重排（缺口，可做）

**目标版本的实际消费者行为**：59 的 `LocatorBarRenderer` 只用 `blitSprite(GUI_TEXTURED, LOCATOR_BAR_ARROW_UP|DOWN, x, y, 7, 5)` 一次性画出一个 7×5 精灵（[58-59.patch:2233](../../../refer/diff/58-59.patch#L2233)）；帧的选择交给图集动画，依据是边车里的 `animation.frames` 与 `height`。58 的 `LOCATOR_BAR_ARROWS` 映射表与 `ARROW_ANIMATION_*` 三个常量在本边界被删除，改为两个独立 `ResourceLocation` 常量。

**为何现在的旧包是错的**：

- 只覆写 png：新边车按 `height:5` 把 14×5 切成 1 帧，`index 1` 越界被丢弃（日志 `Invalid frame index on sprite`），整张含两帧的图被缩放绘制到 7×5 ⇒ 两个箭头挤在一起、无动画；
- png 与旧边车都覆写：`tile(14×5)` 让精灵始终保持 14×5 单帧，同样被压进 7×5 ⇒ 横向压扁、无动画。

**等价迁移的判据与做法**（对应红线 12 里「源版本合法设计」的前提：58 的合法设计就是两张 7×5 横向并排）：

1. 只处理 `assets/minecraft/textures/gui/sprites/hud/locator_bar_arrow_{up,down}.png`，两张都在才继续（缺一张时不动，避免只改一半）；
2. 图必须是 14×5 且 8-bit 可解析；否则保留并警告；
3. 新建 7×10 图：`(0..6, 0..4)` ← 原 `(0..6, 0..4)`，`(0..6, 5..9)` ← 原 `(7..13, 0..4)`，**逐像素原样搬运，不重采样**；
4. 边车写 `{"animation":{"frames":[{"index":0,"time":10},{"index":1,"time":4}],"height":5}}`；原边车若是 `tile(14×5)` 则整体替换，若是作者自定义 `animation`（已自行纵向切帧）则**不动**——那已经是新格式；
5. 全部成功后再替换原文件，失败整体回滚。

**注意 59 之后的 60 边界不再动这三张图**（25w18a 与 25w19a 的箭头 png 字节完全相同，85/86 字节），所以这条迁移只需在 59 节点做一次。

**为何判定为「可做」而非「缺」**：变换是确定性的、逐像素保真的、且源语义（横向并排）可以从 58 的 Java 代码直接证明；不存在需要猜测的美术意图。

---

## 5. 观察项

1. **「补丁体积」与「资源包语义」完全脱钩**：6188 行 diff、148 个文件是本批最大，资源包侧却只有两个箭头图与一个边车真正需要动手。判断边界重要性必须先看 `assets/` 差分，再看类文件 diff。
2. **贴图布局变化必须回读消费者代码才能判大小**：只看 png 尺寸 14×5 → 7×10 会以为「画布变了」，实际绘制目标一直是 7×5，变的是「帧怎么切」。反过来，只看 Java 会以为「动画逻辑挪进 mcmeta 所以无关资源包」——两半必须对齐才看得出这是可迁移的重排。
3. **逐像素比对是判定「可无损迁移」的分水岭**：本边界两帧完全一致 ⇒ 可以断言「同一组像素重排」，从而敢写迁移规则；若两帧不同（如美术重画），就只能诊断不能迁移。这条经验同样适用于 30 切图、50 猪牛 UV 那类判定。
4. **动画时序可以对账**：58 的 `ticks % 14 > 9 ? frame1 : frame0` 给出 10/4 的分配，与 59 边车的 `time: 10 / 4` 逐刻相同。遇到「动画搬家」类改动，先用取模表达式算出每帧刻数，再与 mcmeta 对照，能立刻排除「时序也变了」的伪缺口。
5. **同一组资源跨三个边界演化**（57→58 换名、58→59 图集化、59→60 不动），逐边界文档必须互相引用，否则读者会在相邻两页看到互相矛盾的结论。
