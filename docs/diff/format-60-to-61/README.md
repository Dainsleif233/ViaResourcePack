# Format 60 → 61 源码级变更分析（25w19a → 25w20a）

本文档基于反混淆源码补丁 [refer/diff/60-61.patch](../../../refer/diff/60-61.patch)（**76 个客户端类文件**：49 改 + 25 新增 + 2 删除，共 **5073 行** diff、**207** 个 hunk、**+2268 / −913**），结合 `25w19a` / `25w20a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对与 PNG chunk 级解析，梳理资源包格式从 **Format 60**（`25w18a` ～ `25w19a`）跃迁至 **Format 61**（仅 `25w20a` 这一个快照）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"25w19a"` → `"25w20a"` 为锚点确认（[补丁 :4249-4250](../../../refer/diff/60-61.patch#L4249-L4250)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 60, data 76}` 与 `{resource 61, data 77}`（`world_version` `4427` → `4428`）。边界的版本对照见 [refer/pack-version-changes.txt:57](../../../refer/pack-version-changes.txt#L57)。*

**核心结论**

1. **本边界对资源包是零语义变化：pass-through 即完整实现。** `assets/` 全量 9718 → 9728 条，10 新增、0 删除、11 修改；其中 10 个新增全部是**本版本新引入的内容**（新唱片 `music_disc_tears`、对话框警告按钮三态、音乐图标与「正在播放」Toast），按红线 12 一律「新增内容，不迁移」。
2. **11 个修改项里没有任何一处是「旧包既有内容的定义方式」变更**：6 个是原版自己的 GLSL 源码更新，3 个是语言/公告文本，2 个是原版贴图的调色板微调（尺寸、编码、UV 布局全不变）。
3. **`shaders/core/` 在本边界第一次出现「只改 GLSL、不新增 `.json`」的形态**：整个 `assets/minecraft/shaders/` 下 `*.json` 数量为 **0**（94 个条目全是 `.vsh`/`.fsh`/`.glsl`），着色器契约（pipeline、顶点格式、uniform 名）自 Format 52 起全部在 Java 侧 [RenderPipelines](../../../refer/diff/60-61.patch#L4614-L4635) 常量里定义。因此这 6 个文件的改动**不可能**构成资源包侧的 Schema 变更。
4. **`entity.vsh` 的改动只是为「自发光实体跳过 lightmap 采样」让路**：把 `lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);` 包进 `#ifndef EMISSIVE`（25w20a 第 35/36/37 行），对应 Java 侧新增 `ENTITY_EMISSIVE_SNIPPET` 片段并给 `ENTITY_TRANSLUCENT_EMISSIVE` 换基（[补丁 :4614-4632](../../../refer/diff/60-61.patch#L4614-L4632)）。顶点格式仍是 `NEW_ENTITY` + `Mode.QUADS`，`Sampler0`/`Sampler2` 绑定名未变。
5. **`rendertype_clouds.vsh` 的 6 顶点/面形态只是两版之间的临时态，不是稳定契约**：同文件在 Format 61 内（25w20a、25w21a）都是 6 面 × 6 顶点，到 Format 63（1.21.6-pre1）又回退成 6 面 × 4 顶点，详见 [61 → 62](../format-61-to-62/README.md) 与 [62 → 63](../format-62-to-63/README.md)。任何「照抄新版 clouds 着色器」的迁移思路都会被这次往返推翻。
6. **雾计算从 `LevelRenderer` 搬到 `GameRenderer`**（`FogRenderer` 实例化在 [补丁 :4390](../../../refer/diff/60-61.patch#L4390) 新增、[:4479](../../../refer/diff/60-61.patch#L4479) 删除、[:4574](../../../refer/diff/60-61.patch#L4574) 删除 `return this.fogRenderer;`），并由此在 `rendertype_crumbling` / `rendertype_translucent_moving_block` 两套程序里接上 `apply_fog`。这是**渲染管线接线**，不读写任何资源包文件。
7. **补丁的真实主题是「对话框（Dialog）系统」**：25 个新增类里 20 个在 `gui/screens/dialog/**`，配套新增 `ItemDisplayWidget`、`ScrollableLayout`、`NowPlayingToast`、`ColorLerper`；`ServerLinksScreen` 被 `ServerLinksDialogScreen` 取代、`TextRenderState` 被 `GlyphEffectRenderState` 体系吸收。这些全是界面代码，与资源包唯一交集就是那 7 个新增 GUI 精灵。
8. **迁移实现侧：节点 `61` 在 [IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159-L161) 里没有 `case`，走 `default` 空分支**；这是本边界「不需要任何文件改写」的正确表达，而不是遗漏（`pack.mcmeta` 的格式号由 [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L62-L66) 在路线走完后统一重写为目标格式）。

---

## 1. 版本与格式跃迁事实（76 个文件全览）

按职责把 [refer/diff/60-61.patch](../../../refer/diff/60-61.patch) 的 **76** 个文件划分为互斥的 **12 组**（`20 + 10 + 9 + 6 + 2 + 2 + 2 + 7 + 1 + 6 + 4 + 7 = 76`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 对话框屏幕 | 20 | `gui/screens/dialog/**`：`DialogScreen`、5 个具体 `*DialogScreen`、`DialogScreens`、body/input/submit 三套 handler 注册表 + 4 个 `package-info` | 无（纯 Java） |
| 其它屏幕 | 10 | `BookViewScreen`、`DeathScreen`、`PauseScreen`、`ExperimentsScreen`、`WinScreen`、`Screen`、`ServerLinksScreen`（删）等 | 无 |
| 界面组件 | 9 | `ItemDisplayWidget`（新增）、`ScrollableLayout`（新增）、`NowPlayingToast`（新增）、`Toast`/`ToastManager`、`CommandSuggestions`、3 个按钮 | 无（新组件消费新增精灵，见 §2.1） |
| 界面渲染 | 6 | `GlyphEffectRenderState`（新增）、`GlyphRenderState`、`GuiRenderState`、`GuiRenderer`、`GuiTextRenderState`、`TextRenderState`（删） | 无 |
| 字体 | 2 | `BakedGlyph`、`GlyphRenderTypes` | 无（字号/图集 JSON 未变） |
| 其余界面 | 2 | `Font`、`GuiGraphics` | 无 |
| 雾 | 2 | `AtmosphericFogEnvironment`、`FogRenderer` | 无 |
| 渲染根目录 | 7 | `CloudRenderer`、`GameRenderer`、`LevelRenderer`、`MapRenderer`、`RenderPipelines`、`ScreenEffectRenderer`、`SheepRenderState` | 无（管线接线，见 §2.2） |
| 数据生成 | 1 | `ItemModelGenerators` | 无（生成器不在资源包运行时路径） |
| 声音 | 6 | `SoundEngine`、`SoundManager`、`SoundInstance`、`AbstractSoundInstance`、`MusicInfo`、`MusicManager` | 无（曲目名改由 lang 提供，见 §2.4） |
| 网络与世界 | 4 | `ClientPacketListener`、`ClientCommonPacketListenerImpl`、`ClientSuggestionProvider`、`ReportEnvironment` | 无（后者是版本锚点） |
| 客户端其它 | 7 | `Minecraft`、`Options`、`LocalPlayer`、`ClientBootstrap`、`KeyboardHandler`、`QuickPlay`、`ColorLerper`（新增） | 无 |

> 注意：本补丁同样**只覆盖 `net/minecraft/client/**` 一侧**。对话框的数据侧（`net/minecraft/server/dialog/**`、`Dialog`/`DialogAction` codec）不在补丁里，但那是**服务器下发的运行时数据**，与资源包无关，无需交叉验证。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w19a（format 60） | 25w20a（format 61） |
| :--- | :--- | :--- |
| `version.json` `pack_version` | `{resource 60, data 76}` | `{resource 61, data 77}` |
| `world_version` | `4427` | `4428` |
| 客户端 JAR 字节数 | 29335804 | 29479639 |
| JAR 整体 sha1 | `2b50bc6b71e02f68d5dfa7f1bfb07b84f28b8cc2` | `a6e694c5c5468b2aa7fbd86b20496428d9248dd8` |
| `assets/` 条目数 | 9718 | 9728（+10 / −0 / 改 11） |
| `assets/minecraft/atlases/*.json` | 13 | 13（同集、同名、内容逐字节相同） |
| `assets/minecraft/shaders/` 条目 | 94（`core/` 73，`*.json` **0**） | 94（`core/` 73，`*.json` **0**） |

### 1.2 `assets/` 逐条差分明细

**新增 10 条（全部是新版本新内容）**

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 唱片 | `items/music_disc_tears.json`、`models/item/music_disc_tears.json`、`textures/item/music_disc_tears.png` | 新物品三件套；旧包不可能存在同名文件 |
| 对话框精灵 | `textures/gui/sprites/dialog/warning_button.png`、`warning_button_disabled.png`、`warning_button_highlighted.png` | 三态按钮，由 `atlases/gui.json` 的 `directory` 源（`source: gui/sprites`）自动收录 |
| 图标精灵 | `textures/gui/sprites/icon/music_notes.png` + `.png.mcmeta` | 同上，目录源收录 |
| Toast 精灵 | `textures/gui/sprites/toast/now_playing.png` + `.png.mcmeta` | 同上，目录源收录 |

**修改 11 条**

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 语言 | `lang/en_us.json` | 7280 → 7372 键，**+92 / −0 / 改 0**。`music.*` 65 键（`music.game.*` 61 键）是本边界把曲目显示名从 Java 硬编码搬进语言文件；其余为 `menu.custom_options*` 3、`menu.custom_screen_info.*` 5、`commands.dialog.{show,clear}.*` 4、`multiplayer.confirm_command.*` 3、`item.minecraft.music_disc_tears{,.desc}` 2、`jukebox_song.minecraft.tears` 1 等 |
| 公告 | `texts/splashes.txt` | 446 → 450 行：删 `Minors welcome!`；改 `Pumpa kungen!` → `Pumpakungen!`、`10 years of Mining and Crafting!` → `15 years of Mining and Crafting!`；增 5 条（3 条作曲者署名 + `Flint and Steel!` + `Chicken Jockey!`） |
| 鸣谢 | `texts/credits.json` | 16 → 17 个 section（+2 −1：新增 `Development Partner - Sprung Studios Ltd` 与 `... Alumni`，删除 `Development Partner - CSI Interfusion Inc`），另含大量人员增删与排序；文件 186992 → 209417 字节 |
| 着色器 | `shaders/core/entity.vsh` | 43 → 45 行；唯一变更是给 `lightMapColor` 采样套 `#ifndef EMISSIVE`（见 §2.2） |
| 着色器 | `shaders/core/rendertype_clouds.vsh` | 2344 → 2612 字节；顶点常量表 6 面 × 4 → 6 面 × 6，索引改由 `gl_VertexID` 推导（见 §2.2） |
| 着色器 | `shaders/core/rendertype_crumbling.{fsh,vsh}` | 接 `apply_fog`：`.fsh` 19 → 23 行、`.vsh` 22 → 27 行 |
| 着色器 | `shaders/core/rendertype_translucent_moving_block.{fsh,vsh}` | 同上，`.fsh` 16 → 20 行、`.vsh` 22 → 27 行 |
| 贴图 | `textures/item/pale_oak_boat.png`、`pale_oak_chest_boat.png` | 均为 16×16、bit depth 8、color type 3（palette），**文件字节数不变**（215 / 260 字节），仅调色板少数颜色微调 |

---

## 2. 变更分类与红线 12 判定

### 2.1 新增内容（红线 12，不迁移）

10 个新增条目全部是「25w20a 才存在的原版内容」：新唱片、对话框警告按钮、音乐图标、正在播放 Toast。旧资源包在逻辑上不可能包含它们，也不存在「旧包的文件在新版失去定义」的情况。

**判定：新增内容，不迁移。** 旧包不提供这些路径时由原版 `assets/minecraft/` 兜底；旧包若**恰好**自己造了同名路径（例如把自定义图放在 `gui/sprites/icon/music_notes.png`），那属于作者主动覆写新内容，本项目不做任何猜测性合并。

### 2.2 原版 GLSL 源码更新（6 个文件，非 Schema 变更）

| 文件 | 变更 | 配套 Java 改动 |
| :--- | :--- | :--- |
| `entity.vsh` | `lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);` 外包 `#ifndef EMISSIVE` / `#endif` | 新增 [ENTITY_EMISSIVE_SNIPPET（补丁 :4614）](../../../refer/diff/60-61.patch#L4614)，`ENTITY_TRANSLUCENT_EMISSIVE` 改基并删掉自身的 `.withShaderDefine("EMISSIVE")`（[补丁 :4629-4632](../../../refer/diff/60-61.patch#L4629-L4632)） |
| `rendertype_clouds.vsh` | 6 面 × 4 顶点 → 6 面 × 6 顶点；`gl_InstanceID * 3` → `gl_VertexID % 6` / `(gl_VertexID / 6) * 3` | `CloudRenderer` 由「6 索引 × N 实例 `drawIndexed`」改为「6 顶点 × N 四边形 `draw`」（[补丁 :4349-4355](../../../refer/diff/60-61.patch#L4349-L4355)） |
| `rendertype_crumbling.fsh` | 新增 `#moj_import <minecraft:fog.glsl>`、两个 `in float` 距离；`fragColor = color * ColorModulator;` → 先算 `color` 再 `apply_fog(...)` | 雾 buffer 移交给 `GameRenderer`（[补丁 :4390](../../../refer/diff/60-61.patch#L4390)） |
| `rendertype_crumbling.vsh` | 新增 fog import、两个 `out float` 距离与 `fog_spherical_distance`/`fog_cylindrical_distance` 赋值 | 同上 |
| `rendertype_translucent_moving_block.fsh` | 同 `rendertype_crumbling.fsh` | 同上 |
| `rendertype_translucent_moving_block.vsh` | 同 `rendertype_crumbling.vsh` | 同上 |

**判定：零影响。** 判定依据不是「看起来像内部改动」，而是三条可核验事实：

1. `assets/minecraft/shaders/` 下 `*.json` 数量在两个快照里都是 **0** —— 本边界没有任何 `core/*.json` 参与，也没有新增/删除 program 定义文件。
2. 顶点格式未变：`entity` 系列仍是 `DefaultVertexFormat.NEW_ENTITY` + `Mode.QUADS`（[补丁 :4612/:4618](../../../refer/diff/60-61.patch#L4618)）；`clouds` 系列的 pipeline 仍是 `CLOUDS_SNIPPET`（该行在补丁里是上下文行，未被修改）。
3. uniform / sampler 绑定名未变：`CloudInfo`（`CloudColor`/`CloudOffset`/`CellSize`）、`CloudFaces`、`faceColors`、`Sampler0`/`Sampler2` 在两版逐字相同。

因此旧包对这些程序的**.vsh/.fsh 覆写**要么整体替换（作者自己承担）、要么不覆写；**不存在「按旧 Schema 写、新版读不懂」的中间态**。项目自 Format 52 起对自定义着色器采取「只警告不翻译」策略（`case 52` 的 `warnAssets(..., "/shaders/core/", "/shaders/post/")`，[IntermediatePackUpgrades.java:138-142](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L138-L142)），本边界没有引入需要升级该策略的新契约，无需追加警告。

### 2.3 B 类候选核查：有没有旧文件失去消费者？

对本边界逐项核对「目标版本是否还有消费者」：

| 候选 | 结论 |
| :--- | :--- |
| 2 个被删的 Java 类（`TextRenderState`、`ServerLinksScreen`） | 不是资源文件，`deleteVanillaFile` 一类逻辑不适用 |
| `gui/sprites/` 下的旧精灵 | `atlases/gui.json` 的 `sources` 仍是「`gui/sprites` 目录源 + `mob_effect` 目录源」，没有改名或收窄，旧精灵继续被收录 |
| `textures/item/pale_oak_boat*.png` | 消费者路径未变（物品模型 `models/item/pale_oak_boat.json` 的 `layer0` 未动），只是像素重画 |
| `lang/en_us.json` 中消失的键 | 本边界**没有任何键被删除**（+92 / −0），不存在死键 |

**判定：无 B 类死文件，无需删除任何旧包文件。**

### 2.4 语言与文本：零迁移

- `lang/en_us.json` 是**纯新增**（92 键，0 删除）。旧包里这些键不存在，缺失只会回落到原版语言文件，不构成加载错误。
- `texts/splashes.txt`、`texts/credits.json` 是原版自身文案；资源包若覆写它们，新版语义不变（同路径、同格式、同消费方），不需要改写。
- 曲目名从 Java 硬编码搬到 `music.*` 语言键，**只影响原版语言文件**；旧包自定义的 `music.*` 键继续按 key 生效。

### 2.5 零影响（其余全部 Java 侧改动）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 对话框系统落地（20 个新类） | `gui/screens/dialog/**` | 屏幕与 handler 注册表，运行时消费服务器下发的 `Dialog` 数据；不读资源包 |
| `TextRenderState` → `GlyphEffectRenderState` | `gui/render/state/**` | 字形渲染状态对象重排；`font/*.json` 与位图图集格式未变 |
| 雾从 `LevelRenderer` 移到 `GameRenderer` | `renderer/` | 渲染循环内部所有权变更；`dimension_type` 的雾字段属数据包，不属资源包 |
| `CloudRenderer` 去索引缓冲 | `renderer/CloudRenderer.java` | 顶点数/实例数语义变更，云贴图路径 `textures/environment/clouds.png` 与 256×256 规格未变 |
| 地图渲染翻转（`scale(g,g,-1)` + `translate(0,0,0.1)`） | `renderer/MapRenderer.java` | 坐标系修正；`textures/map/*` 与地图装饰 atlas 未变 |
| 第一人称手持变换调整 | `renderer/ScreenEffectRenderer.java` | 变换常量调整；`models/item/*.json` 的 `display` 字段未被改写 |
| 羊颜色渐变改 `ColorLerper` | `renderer/entity/state/SheepRenderState.java` | 引入通用插值器；`textures/entity/sheep/*` 未变 |
| Profiler `push("level")` → `push("world")` | `Minecraft`/`LevelRenderer` | 调试字符串改名，无资源消费方 |
| 声音引擎重构（6 类） | `sounds/**` | 播放调度改动；`sounds.json` 与 `.ogg` 不在客户端 JAR 内（**本机无法逐字节核验**，见 §5） |

---

## 3. 子文档索引

**本边界不设子文档。** 理由：全部资源侧变化只有 21 条（10 新增 + 11 修改），且 6 个着色器文件的差异已在 §2.2 的表格里逐条落到「变了哪一行、为什么变、配套 Java 改动在哪」；再拆子文档只会把同一张表复制一遍，不产生新的可查信息。跨边界才有价值的对照（同一份 `rendertype_clouds.vsh` 的三态、同一份 `clouds.png` 的重画）分别归入 [61 → 62](../format-61-to-62/README.md) 与 [62 → 63](../format-62-to-63/README.md)。

---

## 4. 迁移实现对比与结论

当前实现入口：[ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L42-L66) 按 [PackFormatHistory.route](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L45-L52) 逐节点推进，节点 `61` 必然被走到（`FORMATS` 含 `... 60 61 62 63 64 ...`，[PackFormatHistory.java:19-24](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)），随后进入 [IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L64)。

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 10 个新增资产（唱片、对话框按钮、图标、Toast） | 否（红线 12） | 节点 `61` 无 `case`，不做任何路径生成 | 零影响/pass-through 即完整 |
| `shaders/core/` 6 个 GLSL 文件内容更新 | 否 | 节点 `61` 无 `case`；着色器覆写仍由 `case 52` 的一次性 `warnAssets` 统一提示 | 零影响/pass-through 即完整 |
| `entity.vsh` 的 `#ifndef EMISSIVE` | 否 | 同上 | 零影响/pass-through 即完整 |
| `rendertype_clouds.vsh` 6 顶点/面 | 否（且 Format 63 回退） | 同上 | 零影响/pass-through 即完整 |
| 雾接线（`apply_fog` 进两套 core 程序） | 否 | 同上 | 零影响/pass-through 即完整 |
| `pale_oak_boat` / `pale_oak_chest_boat` 调色板微调 | 否 | 无 `case`；这两个路径也不在 `moveTexturePairs` 的任何对照表里 | 零影响/pass-through 即完整 |
| `lang/en_us.json` +92 键、`texts/*` | 否 | 无 `case`；`editLanguageJsons` 未被调用 | 零影响/pass-through 即完整 |
| `pack.mcmeta` 的 `pack_format` 60 → 61 | **是**（格式号与 `supported_formats`） | [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L62-L66) 在路线走完后用 `migrated.withProjectedOverlays(target)` 一次性写回**目标**格式 | 已实现（框架统一改写，非节点级 `case`） |

### 4.1 为什么「没有 `case`」在这里是正确的

`default` 分支的注释是「其余发布节点未确认本类能安全执行的迁移；不是完整的语义覆盖声明」（[IntermediatePackUpgrades.java:159-161](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159-L161)）。对节点 `61` 而言，「不确认能安全执行的迁移」与「确认不需要任何迁移」在本边界**指向同一个空操作**，且后者有四条正面证据（§2.1 新增、§2.2 无 `.json` 契约、§2.3 无死文件、§2.4 无删键）。因此无需为节点 `61` 补一个空 `case`——补了也不会改变任何字节，反而会让「`case` 存在 = 有迁移动作」的既有约定失真。

### 4.2 与相邻边界的衔接

| 边界 | 迁移责任落在哪个节点 | 本边界的角色 |
| :--- | :--- | :--- |
| 59 → 60 | 节点 `60`（`PanoramaCubeMapUpgrade` + `migrateMobEffectsAtlas`，[IntermediatePackUpgrades.java:155-158](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L155-L158)） | — |
| **60 → 61** | **节点 `61`（无 `case`，空操作）** | **本文件** |
| 61 → 62 | 节点 `62`（无 `case`，空操作） | 见 [61 → 62](../format-61-to-62/README.md) |

> 注意：迁移责任**永远落在目标节点**上（`apply(entered, ...)` 的 `entered` 是本步到达的格式），所以 60→61 的资源变化由 `case 61` 负责，而不是 `case 60`。`case 60` 处理的是 59→60 这一跳。

---

## 5. 观察项

1. **旧包覆写 `atlases/gui.json` 会连带丢掉新增精灵**。原版 25w20a 的 `atlases/gui.json` 是「`gui/sprites` 目录源 + `mob_effect` 目录源」两行配置，新增的 `dialog/warning_button*`、`icon/music_notes`、`toast/now_playing` 因此被自动收录。若某个旧包用自己的 `gui.json` 换成显式 `single` 列表，新版精灵就不会进图集。这**不是本边界引入的问题**（目录源写法早已存在），且新增精灵属红线 12 的不迁移范围，故本项目不补 `case`；仅作为「作者覆写原版配置」的通用风险记录。
2. **`rendertype_clouds.vsh` 的 6 顶点形态只活了两个快照**。25w19a 是 4 顶点 + `gl_InstanceID`，25w20a/25w21a 是 6 顶点 + `gl_VertexID`，1.21.6-pre1 又回到 4 顶点。任何以「当前版本 GLSL 长什么样」为依据去推导资源包契约的做法，在这里都会得到前后矛盾的结论——这也是本项目把着色器判定锚定在 `*.json` 契约与 Java 侧 pipeline 常量、而不是 `.vsh` 文本上的原因。
3. **`sounds.json` 与 `.ogg` 不在客户端 JAR 内**：`assets/minecraft/sounds/` 在本机六个快照 JAR 里条目数都是 0（走独立 asset index 下载）。因此本边界声音侧的任何改动（`SoundEngine`/目录结构调整）**只能从源码推断，无法逐字节核验**；若后续需要判定 `.ogg` 改名，必须另取 asset index，不能依赖现有 JAR。
4. **`texts/credits.json` 的 209417 字节里绝大部分是人员名单重排**，与资源包无关；把它列进 §1.2 只是因为它是「有 diff 的资产文件」，不代表有迁移含义。
5. **本边界的 `+` 行数（2268）远大于 `−`（913）**，主要来自 25 个新增类；不要用行数规模推断资源侧影响——资源侧实际只有 21 条，且其中 18 条落在「新增」或「原版文案/美术」上。
