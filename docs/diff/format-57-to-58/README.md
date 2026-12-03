# Format 57 → 58 源码级变更分析（25w16a → 25w17a）

本边界共 81 个客户端类文件：78 个修改 + 3 个新增 + 0 个删除，3167 行 diff、182 个 hunk、+868 / −435。资源包侧 `assets/` 条目 9708 → 9717（新增 10、删除 1、变更 4），核心是一套**全新的资源类型** `waypoint_style/` 与定位条精灵的整套换名。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串为锚点确认（[refer/diff/57-58.patch:2283](../../../refer/diff/57-58.patch#L2283)），下同。*

## 核心结论

1. **`waypoint_style/` 是 58 新增的资源类型，旧包不可能存在该目录**——它由 `WaypointStyleManager`（`FileToIdConverter.json("waypoint_style")`）独立装填，读取失败或缺失时回退 `MISSING` 常量。按红线 12 属**新增内容、不迁移**，不构成缺口。
2. **旧精灵 `hud/locator_bar_player.png` 在 58 彻底失去消费者**：25w16a 的 JAR 常量池里该字符串命中 1 个类，25w17a **0 命中**；`LocatorBarRenderer` 改为 `WaypointStyle.sprite(f)` 返回的 `hud/locator_bar_dot/*`。旧包覆写它属**无消费者死文件**，应删除并告知由原版接管（C 类）。
3. **57 引入的 `FOG_IS_SKY` 过渡宏在本边界被移除**：`core/position.vsh`/`.fsh` 里的 `#ifdef FOG_IS_SKY` 分支删掉，pipeline 也不再 `.withShaderDefine("FOG_IS_SKY")`。对旧包覆写的影响是**零**——旧源码里的 `#ifdef` 在宏未定义时本来就走 `#else` 分支，与 58 原版行为一致 ⇒ pass-through 正确。
4. `core/sky.{vsh,fsh}` 与 `core/stars.{vsh,fsh}` 是把原先复用 `core/position` 的天空/星空拆成专用程序，**新增内容**（红线 12），旧包无对应文件。
5. 项目**没有 `case 58`**（[IntermediatePackUpgrades.java:60-163](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L163) 的 switch 里 56/58/59 三个边界均无分支），`waypoint_style` 与 `locator_bar_dot` 在全仓 `src/` 下 **0 处引用**。本边界的判定是「唯一需要动手的是删除死精灵，其余全部新增内容」，见 §4。

---

## 1. 版本与格式跃迁事实（81 个文件全览）

| 组 | 文件数 | 内容 | 资源包影响 |
| --- | --- | --- | --- |
| `gui/screens` | 30 | 各界面重排与控件调整 | 无 |
| `renderer/*`（根） | 18 | 定位条渲染重写、天空/星空管线拆分、后处理装配微调 | 见 §2.1 / §2.3 |
| `gui/components` | 14 | 组件实现 | 无 |
| `gui/render` | 5 | GUI 渲染状态 | 无 |
| `client/*` | 3 | 客户端主循环、资源重载入口 | `waypointStyles` 监听器注册 |
| `renderer/texture` | 3 | 纹理与图集装配 | 无 |
| `client/data` | 2 | 模型与资源提供器（含新增 `WaypointStyleProvider`） | 新资源类型的写出端 |
| `client/resources` | 2 | `WaypointStyle` 与 `WaypointStyleManager` | 新资源类型的读取端 |
| `gui/*`（根） | 1 | 图标 | 无 |
| `gui/contextualbar` | 1 | 快捷栏语境提示 | 无 |
| `gui/font` | 1 | 字形图集 | 无 |
| `client/multiplayer` | 1 | 会话 | 无 |
| **合计** | **81** | 78 改 + 3 新增 + 0 删除 | — |

新增 3 个：`client/data/models/WaypointStyleProvider.java`、`client/resources/WaypointStyle.java`、`client/resources/WaypointStyleManager.java`。

> 本补丁只覆盖 `net/minecraft/client/**` 一侧——81 个文件路径前缀全部是 `net/minecraft/client/`。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w16a（格式 57） | 25w17a（格式 58） |
| --- | --- | --- |
| JAR sha1 | `46b06a1758054ab1a50f7f3047772db7c2e5a9d7` | `213e49c5ad5361ba89e4e35529fb36ec46617fc3` |
| JAR 大小 | 29180578 字节 | 29229358 字节 |
| pack_version | resource 57 / data 73 | resource 58 / data 74 |
| world_version | 4423 | 4425 |
| assets 条目数 | 9708 | 9717 |
| 新增 / 删除 / 变更 | — | +10 / −1 / ~4 |
| `shaders/core` | 68 | 72 |
| `shaders/post` | 15 | 15 |
| `shaders/program` | 0（目录不存在） | 0（目录不存在） |
| build_time | 2025-04-15T11:59:03+00:00 | 2025-04-22T12:48:34+00:00 |

### 1.2 assets/ 逐条差分明细

| 类别 | 条目 | 说明 |
| --- | --- | --- |
| 新增·资源类型 | `waypoint_style/default.json` | **全新资源类型目录**，内容 `{"sprites":["minecraft:default_0",…,"minecraft:default_3"]}` |
| 新增·精灵 | `textures/gui/sprites/hud/locator_bar_dot/{bowtie,default_0,default_1,default_2,default_3}.png` | 5 张 9×9 定位条圆点，供 `waypoint_style` 的 `sprites` 引用 |
| 删除·精灵 | `textures/gui/sprites/hud/locator_bar_player.png` | 旧 7×7 玩家圆点，58 起无消费者 |
| 新增·着色器 | `shaders/core/{sky,stars}.{vsh,fsh}` | 天空与星空从 `core/position` 拆出的专用程序 |
| 变更·着色器 | `shaders/core/position.vsh`、`position.fsh` | 仅删 `#ifdef FOG_IS_SKY` 过渡分支 |
| 变更·非着色器 | `lang/en_us.json`、`lang/deprecated.json` | 文案增删，旧包覆写行为不变 |

子目录计数：`shaders/core` 68 → 72（改 2、增 4、删 0）；`shaders/post` 15 → 15（零变化）；`shaders/include` 6 → 6（零变化）。

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类：无法消费的旧定义

| 条目 | 旧形态（57） | 新形态（58） | 后果 |
| --- | --- | --- | --- |
| `textures/gui/sprites/hud/locator_bar_player.png` | `LocatorBarRenderer` 里 `LOCATOR_BAR_DOT = ResourceLocation.withDefaultNamespace("hud/locator_bar_player")`，7×7 | 该字段被删除，改由 `WaypointStyle.sprite(f)` 返回 `hud/locator_bar_dot/*`，9×9 | 旧文件不再被任何类引用 |

**判定：C 类。** 证据是常量池扫描而非推测：`hud/locator_bar_player` 在 25w16a 命中 1 个类、在 25w17a **0 命中**；同版本的 `hud/locator_bar_dot` 命中 1 个类。所以旧包里这张图在 58 是彻底的死文件。处置口径是「删除并逐条警告由原版接管」——注意**不能改名成 `hud/locator_bar_dot/default_0.png`**：新精灵是 9×9 的四个朝向变体，旧图是 7×7 单张，改名属于伪造新语义（红线 12）。

### 2.2 A 类：新增的资源类型（不是迁移对象）

| 条目 | 判定依据 |
| --- | --- |
| `waypoint_style/` 目录 | `WaypointStyleManager` 用 `FileToIdConverter.json("waypoint_style")` 装填，58 之前该目录不被任何版本读取 |

`WaypointStyle` 的 CODEC 是 `record WaypointStyle(int nearDistance, int farDistance, List<ResourceLocation> sprites, List<ResourceLocation> spriteLocations)`，字段默认 `near_distance = 128`、`far_distance = 332`，`sprites` 走 `ExtraCodecs.nonEmptyList(ResourceLocation.CODEC.listOf()).fieldOf("sprites")`；构造时每个 sprite id 加前缀 `hud/locator_bar_dot/` 得到 `spriteLocations`。`validate()` 要求 `near < far`，否则报 `Far distance (…) cannot be closer or equal to near distance (…)`。

**判定：新增内容，不迁移。** 旧包没有 `waypoint_style/` 目录，谈不上「已有内容换定义」；缺失时 `WaypointStyleManager.get()` 返回 `MISSING`，游戏照常由原版 `default.json` 兜底。这一条**不应写进缺口表**。

### 2.3 B 类：原版着色器覆写契约的变化（本边界为「不变」）

以下文件在 `assets/minecraft/` 下被旧包覆写时，58 的语义**没有变**，但需要说明为什么：

| 覆写对象 | 57 | 58 | 影响 |
| --- | --- | --- | --- |
| `shaders/core/position.vsh` | 含 `#ifdef FOG_IS_SKY` 分支，SKY 管线通过 `withShaderDefine("FOG_IS_SKY")` 选分支 | 分支被删，SKY 改用独立程序 `core/sky` | 旧覆写里宏未定义时走 `#else`，与原版 58 行为一致 ⇒ 无影响 |
| `shaders/core/position.fsh` | 同上（`fogStart/fogEnd` 的选择） | 同上 | 无影响 |

关键点：`FOG_IS_SKY` 只能由 pipeline 定义，`RenderPipelines` 在 58 删掉了 `.withShaderDefine("FOG_IS_SKY")`（[57-58.patch:2928](../../../refer/diff/57-58.patch#L2928)）。旧包源码里的 `#ifdef` 因此恒为假、恒走 `#else`——也就是 57 的「普通分支」，与 58 唯一剩的代码路径逐字等价。

**判定：B 类但零影响，pass-through 即完整实现。** 这里不存在需要迁移的旧内容。

### 2.4 零影响

| 条目 | 判定 |
| --- | --- |
| `shaders/core/{sky,stars}.{vsh,fsh}` | 新增内容（红线 12），旧包无对应文件 |
| `lang/en_us.json`、`lang/deprecated.json` | 普通文案增删，旧包覆写时覆盖的是自己的键集 |
| `WaypointStyleProvider`（Java） | 数据生成端（datagen），无资源包路径变化 |

**判定：零影响。**

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| --- | --- |
| [../format-56-to-57/README.md](../format-56-to-57/README.md) | 上一边界：post 链 UBO 化与 include 重组，本边界的 `position` 改动是其收尾 |
| [../format-59-to-60/README.md](../format-59-to-60/README.md) | 下一边界：`waypoint_style` 已有消费者后的第二次精灵改名（`locator_bar_arrow_*` 动画化） |
| [../../research/migration-gaps.md](../../research/migration-gaps.md) | 缺口总表（本边界对应行见该文件 B/C 表） |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| --- | --- | --- | --- |
| `hud/locator_bar_player.png` 失去消费者 | 是（C 类） | 无 | **缺口①** |
| `waypoint_style/*.json` 新资源类型 | 否 | — | 新增内容，不迁移 |
| `hud/locator_bar_dot/*` 5 张新精灵 | 否 | — | 新增内容，不迁移 |
| `core/{sky,stars}` 新着色器 | 否 | — | 新增内容，不迁移 |
| `core/position` 删 `FOG_IS_SKY` 分支 | 否 | — | pass-through 正确 |
| `lang/*.json` | 否 | — | pass-through 正确 |

当前实现入口：本边界**没有专属入口**——[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 的 `apply` switch（[:60-163](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L163)）里只有 `case 18/20/21/22/24/25/29/30/33/34/35/36/37/44/47/48/52/53/54/57/60/default`，**没有 `case 58`**。

### 4.1 ① 定位条旧精灵未清理（缺口）

目标版本的实际消费者行为：`LocatorBarRenderer` 在 58 只读 `WaypointStyle.sprite(f)` → `hud/locator_bar_dot/*`，旧路径 `hud/locator_bar_player` 在 25w17a 全类常量池 **0 命中**。因此旧包里的这张图在 58 之后必然不被读取，留着只会让作者以为自己的定位条样式还生效。

按「无法消费即删」口径：这是**贴图**，而不是定义文件。按 migration-gaps.md 里既有的边界说明（「『无法消费即删』只针对定义文件……贴图不在此列」），删除贴图需要额外理由——这里的额外理由是：它是**原版自己提供的 GUI 精灵**，路径与命名都绑定在硬编码常量上（旧版 `LOCATOR_BAR_DOT` 字段），不像 `textures/entity/*` 那样可能被作者模型或第三方模组按路径引用。因此建议删除并警告，但**这条处置需要在实现前用双端素材确认一次**（见 §5.5）。

同时**不能**把它改名为 `hud/locator_bar_dot/default_*.png`：新精灵集是 4 个朝向变体 + 1 个 `bowtie`，全部 9×9，旧图 7×7 单张，改名即伪造新语义。

---

## 5. 观察项

1. **「新增资源类型」与「旧文件失去消费者」在同一边界出现时要分开判**：`waypoint_style` 是纯新增（红线 12 不补齐），`locator_bar_player.png` 是纯死文件（C 类要删）。把两者混成一条「定位条变了」的结论会同时犯两个错——要么去伪造新类型的资源，要么放着死文件不管。
2. **判断「是否还有人读」要看 JAR 常量池而不是看源码目录**：`hud/locator_bar_player` 在 25w16a → 25w17a 从 1 个类降到 0 个类，这是「失去消费者」最硬的证据；只看 `LocatorBarRenderer` 的 diff 只能看到「不再引用」，看不到「别处也不引用」。
3. **过渡宏的移除对旧覆写是零影响**：`#ifdef` 的语义是「宏没定义就走 else」，所以 pipeline 不再定义宏时，旧包源码会自动落到与原版一致的分支。判定这类改动要问的是「旧源码在宏未定义时走哪条路」，而不是「原版删了哪段」。
4. **同一张精灵在相隔两个边界里被改两次**（58 换名成 `hud/locator_bar_dot/*`，59 再把它动画化），说明成组资源（定位条 = 背景 + 箭头 + 圆点 + 样式定义）的改动会跨边界摊开，逐边界文档需要互相引用才不会漏。
5. **待复核**：本边界唯一要动手的 `locator_bar_player.png` 删除，与 migration-gaps.md 中「贴图不删」的既有口径存在张力。建议在实现前确认「旧版 `LOCATOR_BAR_DOT` 字段是否曾允许资源包以自定义路径替换」——若不涉及自定义路径，删原版精灵是安全的；若允许，则应改成保留并警告。
