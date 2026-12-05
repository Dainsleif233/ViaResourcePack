# Format 58 → 59 源码级变更分析（25w17a → 25w18a）

> 依据 `refer/diff/58-59.patch`（6187 行、148 文件：146 个修改 + 2 个新增、373 hunk、+1092/−1390，全部位于 `net/minecraft/client/**`）。
> 版本锚点：`ReportEnvironment.java` 补丁 `:5923-5931`（客户端版本串 `"25w17a"` → `"25w18a"`）。
> 快照：`C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/c_25w17a.jar`（sha1 `213e49c5ad5361ba89e4e35529fb36ec46617fc3`、`pack_version {resource 58, data 74}`、world 4425、protocol 1073742071、`build_time` 2025-04-22T12:48:34Z）与同目录 `c_25w18a.jar`（sha1 `d3dd4330832a796188a99c032bd0bdc6f18034c2`、`{resource 59, data 75}`、world 4426、protocol 1073742072、`build_time` 2025-04-29T12:18:03Z）。
> 资产比对：`assets/minecraft` 9717 → 9718 条目：新增 1 / 删除 0 / 变更 7（逐文件 sha1；解包目录 `/tmp/vrp59/a58`、`/tmp/vrp59/a59`，与 `C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/intermediate_asset_diff.json` 的 `25w17a->25w18a` 段一致）。

## 核心结论

1. **本边界唯一需要迁移的资源变化是定位条箭头精灵**：`hud/locator_bar_arrow_{up,down}.png` 由 14×5 横向双帧 + `gui.scaling`（tile 14×5）边车，改为 7×10 纵向双帧 + `animation` 边车（`{index:0,time:10}`、`{index:1,time:4}`、`height:5`）。逐像素实测：新图上半 = 旧图左半、下半 = 旧图右半（up/down 两张都成立，且两帧彼此不同）；`10/4` 与旧渲染器 `ticks % 14 > 9 ? 7 : 0` 逐刻等价（旧代码第二帧只显示 4 个 tick，新元数据同为 4）。
2. **当前实现：已迁移**。`IntermediatePackUpgrades` 的 `case 59` 调用 `migrateLocatorBarArrows59` 与 `normalizeStrictJson59`。旧包覆写 14×5 PNG 并继承新边车时，帧数 =（14/14）×（5/5）= 1，第二帧被 `Invalid frame index` 剔除、帧表只剩 1 项 → `SpriteContents` 返回 `null`，动画整体作废（精灵保留为静态 14×5，绘制左上 7×5 即第一帧，并打印一条警告）；覆写旧 `gui.scaling` 边车则根本没有 `animation` 段，同样静态且无动画。旧图右半（第二帧）在 59 不再有任何消费者。
3. **JSON 解析收紧（策略项，不是资源定义 schema 变化）**：`ShaderManager`（`post_effect`）、`SpriteSourceList`（`atlases`）、`BlockStateModelLoader`（`blockstates`）、`ClientItemInfoLoader`（`items`）由 `JsonParser.parseReader`（lenient）改为 `StrictJsonParser.parse`。59 的 `StrictJsonParser` 等价于 `new JsonReader(reader)` + `setStrictness(Strictness.STRICT)` + 解析后要求 `peek() == END_DOCUMENT`（`bbe.class` 字节码实测）。含注释、尾逗号、单引号、未加引号的键或 UTF-8 BOM 的旧包 JSON 在 59 会被拒；JSON 规范化迁移见 §4.2。
4. **字体：纯放宽，无需迁移**。`UnihexProvider.Definition` 的 `size_overrides` 由必填改为 `optionalFieldOf("size_overrides", List.of())`。
5. **`waypoint_style/bowtie.json` 是新增内容**（`WaypointStyleProvider` 数据生成器新增 `WaypointStyleAssets.BOWTIE`），属「增」，红线 12 不补齐；`waypoint_style` 的 Codec 本身未变。
6. **语言文件**：`en_us.json` 7272 → 7280 键（+8、无删除、2 个值改写），`deprecated.json` 的 `removed`/`renamed` 各 +1。整份覆写 `en_us.json` 的旧包会缺少新键，但这是「增」，不处理。
7. 其余 140+ 个文件是 GUI 渲染状态重构（删除 depth tree、改为提交到当前层，PiP 渲染状态记录化）、字体颜色处理简化、书籍界面重写、网络与声音内部调整，不改变资源读取 schema。

## 1. 版本跃迁与文件分组

148 个文件：146 个修改 + 2 个新增（`gui/render/state/ScreenArea.java` 9 行、`gui/screens/inventory/BookSignScreen.java` 100 行，后者由 `BookEditScreen` 拆出）。以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| GUI 屏幕 | 72 | `gui/screens/**`：`inventory/BookEditScreen`（751 行，最大单文件）、`BookSignScreen`（新增）、`TitleScreen`、`Screen`、各类容器界面、`advancements/**`、`recipebook/**`、`reporting/**`、`worldselection/**`、`packs/TransferableSelectionList` |
| GUI 组件与控件 | 32 | `gui/components/**`：`EditBox`、`MultiLineEditBox`、`MultilineTextField`、`CommandSuggestions`、`DebugScreenOverlay`、toasts、debugchart、`PopupScreen`、`TabButton` 等 |
| GUI 渲染状态与 PiP | 17 | `gui/render/**`：`GuiRenderer`、`GuiRenderState`、`state/**`（含新增 `ScreenArea`）、`pip/**` |
| GUI 顶层与定位条 | 8 | `gui/{Gui,GuiGraphics,Font}`、`gui/contextualbar/**`（含 `LocatorBarRenderer`）、`gui/navigation/ScreenRectangle` |
| GUI 字体 | 2 | `gui/font/glyphs/BakedGlyph`、`gui/font/providers/UnihexProvider` |
| 多人、网络与聊天上报 | 4 | `multiplayer/{AccountProfileKeyPairManager,ClientHandshakePacketListenerImpl,ClientPacketListener}`、`multiplayer/chat/report/ReportEnvironment` |
| 渲染器 | 5 | `renderer/{GpuWarnlistManager,ShaderManager}`、`renderer/blockentity/TrialSpawnerRenderer`、`renderer/debug/LightDebugRenderer`、`renderer/texture/atlas/SpriteSourceList` |
| 资源加载 | 2 | `resources/model/{BlockStateModelLoader,ClientItemInfoLoader}` |
| 声音 | 1 | `sounds/SoundManager` |
| 数据生成 | 1 | `data/models/WaypointStyleProvider` |
| 其他客户端入口 | 4 | `KeyboardHandler`、`Options`、`PeriodicNotificationManager`、`server/IntegratedPlayerList` |
| **合计** | **148** | |

按改动量排序的前几名：`gui/screens/inventory/BookEditScreen`（751 行）、`gui/Gui`（236）、`gui/components/EditBox`（199）、`gui/render/state/GuiRenderState`（187）、`gui/components/MultiLineEditBox`（177）、`gui/GuiGraphics`（149）、`gui/screens/inventory/BookSignScreen`（105，新增文件 100 行 + 头部）、`gui/components/MultilineTextField`（103）、`gui/screens/TitleScreen`（100）、`gui/contextualbar/LocatorBarRenderer`（95）、`gui/screens/inventory/BookViewScreen`（94）、`gui/Font`（87）。

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐文件 sha1 比对：

- `assets/minecraft` 9717 → 9718：**新增 1、删除 0、变更 7**。
- 新增 1：`waypoint_style/bowtie.json`。
- 变更 7：
  - `lang/en_us.json`、`lang/deprecated.json`；
  - `textures/gui/sprites/hud/locator_bar_arrow_up.png` 与 `.png.mcmeta`、`locator_bar_arrow_down.png` 与 `.png.mcmeta`；
  - `textures/gui/sprites/hud/locator_bar_background.png.mcmeta`（只有空白差异：`"right" : 5` → `"right": 5`）。
- `atlases/`、`font/`、`models/`、`items/`、`shaders/`、`textures/entity/` 均无变化。

## 2. 变更分类与红线 12–14 判定

### 2.1 A 类「改」：定位条箭头精灵（需迁移）

- 58：`LocatorBarRenderer` 手写双帧动画：`ARROW_ANIMATION_FRAMES = 2`、`ARROW_ANIMATION_TICKS_SPEED = 14`、`ARROW_ANIMATION_FRAME_TICK = 9`，每刻累加 `deltaTracker.getGameTimeDeltaTicks()`，用 `ticks % 14 > 9 ? 7 : 0` 作为 u 偏移，调用带显式纹理尺寸（14×5）的 `blitSprite` 重载绘制 7×5；PNG 14×5，边车是 `gui.scaling`（`type: tile`、14×5）。
- 59：常量改成 `ARROW_WIDTH = 7`、`ARROW_HEIGHT = 5`、`ARROW_PADDING = 1`，`pitchDirectionToCamera` 返回 `PitchDirection` 枚举，调用不带纹理尺寸的短重载；PNG 7×10，边车是 `animation`（`height: 5`，两帧 10/4）。
- 旧包覆写 14×5 图时，第二帧没有消费者，动画也不再由代码驱动 ⇒ 必须重排为纵向双帧并给出动画元数据。详见 [locator-bar-arrows.md](locator-bar-arrows.md)。

### 2.2 B 类「无需迁移」

- `unihex.size_overrides` 可选（放宽：旧包要么已经写了，要么本来就不合法）。
- `waypoint_style/bowtie.json` 新增内容（红线 12「增：不处理」）。
- `en_us.json` 新键与 `mco.*` 值改写、`deprecated.json` 的 removed/renamed 追加（同属「增」；语言文件不是资源定义 schema）。
- `locator_bar_background.png.mcmeta` 空白差异（无语义变化）。
- 字体、GUI、网络等内部重构（见 [java-and-render-refactors.md](java-and-render-refactors.md)）。

### 2.3 C 类：严格 JSON（已规范化）

- 59 起 `atlases/*.json`、`blockstates/*.json`、`items/*.json`、`post_effect/*.json` 走 `StrictJsonParser`（`Strictness.STRICT`，且必须消费完整文档）。
- 这不是资源定义 schema 的变化，而是解析器宽容度的变化：旧包里的注释、尾逗号、单引号、BOM 等宽松写法在 58 能加载，在 59 会让整份文件解析失败（失败语义沿用各加载器：blockstate 单文件失败只跳过该文件，见 51→52 文档；atlas/post_effect/item 各自记录错误并跳过）。
- 处置（m01036 指令）：不合严格就尝试重新序列化为严格 JSON，失败则删除，两者都告警。实现见 §4.2。

### 2.4 D 类：Java 内部重构

depth tree 删除与「提交到当前层」、PiP 渲染状态记录化、字体颜色处理、书籍界面拆分、`SoundManager` 的 Gson 适配器删除等只改变 Java 实现；除上面列出的加载器外没有读取资源文件的 schema 变化。

## 3. 子文档索引

| 子文档 | 覆盖内容 |
|---|---|
| [locator-bar-arrows.md](locator-bar-arrows.md) | 58/59 两版渲染器与边车、逐像素与逐刻对照、旧包覆写的全部后果、迁移规则与边界情况、测试清单、红线判定 |
| [java-and-render-refactors.md](java-and-render-refactors.md) | 148 文件的分组、depth tree 删除与提交到当前层、PiP 渲染状态、字体颜色处理与 `size_overrides`、`StrictJsonParser`、书籍界面重写、`SoundManager`、`WaypointStyleProvider` 与杂项 |

## 4. 迁移实现对比与完善方案

| 变更项 | 59 原版资产 | 当前实现 | 判定 |
|---|---|---|---|
| `locator_bar_arrow_{up,down}.png` 14×5 → 7×10 | 两张都重排 | `case 59` → `migrateLocatorBarArrow59` | 已实现 |
| 箭头 `.mcmeta` `gui.scaling` → `animation` | 两张都改写 | `migrateLocatorBarArrow59` 重写边车 | 已实现 |
| `unihex.size_overrides` 可选 | 放宽 | 不处理 | 正确 |
| `waypoint_style/bowtie.json` | 新增 | 不处理 | 正确 |
| `en_us`/`deprecated` 语言变化 | 新增/改值 | 不处理 | 正确 |
| 严格 JSON（4 类加载器） | 收紧 | `normalizeStrictJson59`：重序列化，失败删除，均告警 | 已实现 |
| GUI 渲染状态等 Java 重构 | 内部 | 不涉及包内资源格式 | 正确 |

### 4.1 箭头精灵的迁移（已实现）

`IntermediatePackUpgrades` 的 `case 59` 调用 `migrateLocatorBarArrows59(workspace)`（逐方向委托 `migrateLocatorBarArrow59`），只处理 `assets/minecraft/textures/gui/sprites/hud/locator_bar_arrow_{up,down}.png` 及其同名 `.mcmeta`：

1. PNG 不存在：不动（只覆写边车的罕见情况留给作者，避免写出与原版重复的 animation 影子覆写）。
2. `.mcmeta` 已有 `animation` 段：不动（作者已自行定义帧序列）。
3. PNG 宽度为奇数：不动并告警（无法在像素边界无损对半拆分）。
4. 其余：把图像按宽度对半拆成左/右两帧，纵向叠成 `(w/2) × (2h)`（上 = 左帧、下 = 右帧），像素原样搬运（不缩放、不插值）。
   - 边车已存在：删 `gui` 段（旧 `tile 14×5` 缩放对新的 7×5 绘制无意义），写入 `animation = {frames:[{index:0,time:10},{index:1,time:4}], height:h}`；其他段保留。
   - 边车不存在且 `h == 5`：不写边车（继承 59 原版 `height:5` 的 animation，逐刻等价）。
   - 边车不存在且 `h != 5`（高清包）：写入 `animation`、`height:h`，否则继承的 `height:5` 会把帧高算错。
5. 每个改写的文件留一条迁移告警。

边界情况：

- 7×5（已单帧）：宽度为奇数 → 跳过。
- 7×10 或已经带 animation：跳过。
- 28×10 等高清偶数宽：同一规则得到 14×20、`height:10`，与旧渲染器「左右各半、全高」的语义一致。
- 旧图两帧恰好相同：仍按规则重排，不做「去动画」的特殊化（保留作者素材）。
- `.mcmeta` 存在而 PNG 不存在：跳过。

测试（`IntermediateFormat59UpgradeTest`，均已落地并通过）：

- 14×5 + 旧 `gui.scaling` 边车 → 7×10 + animation(10/4, height 5)，像素位置正确（左上/右下的像素逐一搬到上/下）。
- 14×5 无边车 → 7×10 且不新增边车。
- 28×10 无边车 → 14×20 + animation `height:10`。
- 7×5 → 不动。
- 已带 animation 的边车 → 完全不动。
- 自定义命名空间同名路径 → 不动（只处理 `assets/minecraft/`）。
- 奇数宽度 → 不动并告警。
- 坏边车 → 整对保留并告警。
- 向下箭头同样处理（参数化）。

### 4.2 严格 JSON 的迁移（已实现）

`case 59` 同时调用 `normalizeStrictJson59(workspace)`，扫描任意命名空间下的 `assets/<ns>/{post_effect,atlases,blockstates,items}/*.json`（`strictJsonFamily59` 只认这四个目录，`lang/` 等其他家族不动）：

1. 用项目自带的宽松 `Json` 解析（它接受 BOM、`//` 与 `/* */` 注释、尾逗号，与 Gson lenient 的交集一致；单引号/未加引号的键它也不接受，这类文件只能告警保留）。
2. 只在原文含宽松特征（BOM、注释、`,` 紧跟 `}`/`]`）时，用 `Json.write` 重新序列化为严格 JSON 并写回；键序由 `LinkedHashMap` 保持，重复键后者覆盖（与 Gson 一致）。
3. 宽松解析失败的文件直接删除并告警；超过 `Json.MAX_INPUT_CHARS` 的文件保留并告警。每个改写或删除的文件各留一条告警。
4. `Json` 为此新增了 `parseStrict`（RFC 8259：拒绝 BOM、注释、对象/数组尾逗号），`MAX_INPUT_CHARS` 改为 public 供迁移复用。

风险与取舍：

- core 不能依赖 Gson（红线 11），所以「严格性」只能靠项目自己的解析器加文本特征判断，无法百分百等价于 Gson STRICT。
- 重写会统一排版（缩进、数字表示），对作者文件是不可逆的风格改动；只在确有宽松特征时执行可把影响降到最低。
- 如果不做：这些文件在 59+ 加载失败，blockstate 只影响单个方块状态文件，atlas 失败影响对应图集，item/后处理失败影响对应条目；玩家会看到原版默认或缺失。

### 4.3 结论

本边界的迁移已全部落地：箭头精灵重排（无损、可测）与四类加载器 JSON 的严格化规范化（重序列化或删除，均告警）。其余变化无需迁移。

## 5. 观察项

1. 59 的箭头帧时间放在资源的 `animation` 边车里，而不是代码常量；以后改时长只需改资源。
2. 旧 `gui.scaling` 边车在新版本仍会被解析（`GuiSpriteScaling` 未变），所以「不迁移」不是「无效果」：它可能改变绘制，但不提供第二帧动画。
3. `Invalid frame index` 的后果是丢弃该帧而不是丢弃精灵；帧表 ≤1 时动画整体为 `null`（`SpriteContents` 构造字节码实测）。
4. 语言文件的新键不会影响旧包，除非作者整份覆写 `en_us.json`。
5. `waypoint_style` 的 bowtie 样式在 59 有了可用的 JSON，但 `hud/locator_bar_dot/bowtie.png` 早在 58 就存在（见 [format-57-to-58/waypoint-style-and-locator-bar.md](../format-57-to-58/waypoint-style-and-locator-bar.md)），本边界只是补上了数据文件。
6. [migration-gaps.md](../../research/migration-gaps.md) 中 59 的两行与本文件不一致处：字体行列出「Unifont 16.0.03、include/unifont_pua」，但本边界的客户端 JAR 资产差分里没有字体文件变化（这些内置字体数据可能不由该 JAR 提供），可观察到的代码变化只有 `size_overrides` 放宽；箭头行写「两帧完全相同」「丢弃精灵」，实测两帧不同，且丢弃的是动画而不是精灵。实现时应一并修正台账。
