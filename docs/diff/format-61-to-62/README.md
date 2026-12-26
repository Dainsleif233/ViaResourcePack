# Format 61 → 62 源码级变更分析（25w20a → 25w21a）

> 依据 `refer/diff/61-62.patch`：86 文件 = 74 修改 + 10 新增 + 2 删除，243 hunk，+2183/−1744。
> 版本锚点：`net/minecraft/client/multiplayer/chat/report/ReportEnvironment.java` 补丁 :2737-2738「25w20a」→「25w21a」。
> 快照比对：25w20a 客户端 JAR sha1 `a6e694c5c5468b2aa7fbd86b20496428d9248dd8`（29,479,639 B，`{resource 61, data 77}`，world 4428）→ 25w21a sha1 `cc1841deb726892f1e1be6fd59f870eba4ba5761`（29,493,022 B，`{resource 62, data 78}`，world 4429）；两个 sha1/size 与官方 version manifest 一致。

## 核心结论

1. **本节点没有任何资源包可见的契约变化**。补丁 86 个文件全部位于 `net/minecraft/client/**`，是区块网格/半透明重排、实体模型动画烘焙、声音播放结果、对话框访问抽象、字体字形深度处理与 GUI 渲染状态的内部重构；没有一个改动改变资源文件的路径、字段或加载语义。
2. 资产差分：条目 9728 → 9728，**新增 0 / 删除 0 / 变更 4**（`lang/deprecated.json`、`lang/en_us.json`、`texts/credits.json`、`textures/environment/clouds.png`）。补丁的新增/删除行里也没有出现任何 `textures/`、`shaders/`、`models/`、`fonts/`、`.png`、`.ogg`、`.json` 资源路径字符串。
3. `lang/en_us.json` 7372 → 7380 键（+8 / −0），另有 4 个改值；新增键全是新内容文案（mco、lead/saddle 等字幕）→ 红线 12 不补齐。`deprecated.json` 只是工具元数据里 `removed` 列表多了 2 个 `subtitles.entity.leash_knot.*` 键。`credits.json` 是制作名单更新。`clouds.png` 画布仍为 256×256，是原版美术重绘（24175/65536 像素不同）。
4. **当前实现没有 `case 62`**，`IntermediatePackUpgrades` 走 `default` 原样通过；`PackFormatHistory.FORMATS` 含 62。由于本节点没有迁移项，pass-through 就是完整实现，见 §4/§5。
5. 注意：`docs/research/migration-gaps.md:87` 的 62 行（`entity/leashknot/break1..3`→`unleash1..3` 等）与 25w20a→25w21a 的证据不符，见 §5。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，86 个文件按目录互斥分组：

| 分组 | 数量 | +/− | 内容 |
|---|---|---|---|
| `gui/` | 34 | +456/−258 | 对话框框架（15 个 dialog 文件 + body/input 处理器 + submit 处理器、新增 `DialogConnectionAccess`）、字体字形重写（`Font`/`BakedGlyph`/`EmptyGlyph`、`GlyphRenderState`/`GlyphEffectRenderState`、`GuiRenderer`/`GuiRenderState`）、toast（`NowPlayingToast`/`Toast`/`ToastManager`）、`PauseScreen`/`Screen`/`StatsScreen`/`BookViewScreen`/`ChatComponent`/`AbstractTextAreaWidget`/`ItemDisplayWidget`、新增 `LoadingTab`、`PictureInPictureRenderer` |
| `renderer/` | 25 | +1178/−1138 | 区块网格与半透明重排：新增 `chunk/ChunkSectionLayer`、`CompiledSectionMesh`、`RenderSectionRegion`、`SectionBuffers`、`SectionCopy`、`SectionMesh`、`TranslucencyPointOfView`，删除 `chunk/RenderChunk`、`RenderChunkRegion`；`RenderType` 收缩、`ItemBlockRenderTypes` 改用 `ChunkSectionLayer`、`RenderBuffers`、`GameRenderer`/`LevelRenderer`、`SectionOcclusionGraph`、4 个方块实体渲染器、`ChunkCullingDebugRenderer` |
| `model/` | 10 | +162/−80 | `ModelPart.getAllParts()` 改返回 `List` 并新增 `createPartLookup()`/`addAllChildren`；`Model` 删除 `getAnyDescendantWithName` 与 `animate`/`animateWalk`/`applyStatic`；9 个实体模型（Armadillo、Bat、Breeze、Camel、Creaking、Frog、Sniffer、Warden 等）改用烘焙后的 `KeyframeAnimation` |
| `multiplayer/` | 5 | +139/−30 | `DialogConnectionAccess` 在 `ClientPacketListener`/`ClientCommonPacketListenerImpl`/`ClientConfigurationPacketListenerImpl` 落地；命令发送确认窗口改为传入目标 `Screen`；`serverLinks()` 访问器上移；`ReportEnvironment` 版本锚点 |
| `animation/` | 4 | +96/−125 | 新增 `KeyframeAnimation`（构造时把骨骼通道解析成 `ModelPart` 引用）；`AnimationDefinition.bake`；`KeyframeAnimations.animate` 删除；`WardenAnimation` 调整通道 |
| 根（`client/`） | 3 | +10/−5 | `Minecraft`（`MusicManager` 先于 `SoundManager` 构造）、`Options`（`getFinalSoundSourceVolume`）、`GameNarrator` |
| `sounds/` | 3 | +137/−105 | `SoundEngine.PlayResult`（STARTED/STARTED_SILENTLY/NOT_STARTED）、分类音量改为按最终音量计算、`MusicManager` 的 Now Playing toast |
| `profiling/` | 1 | +3/−1 | `ClientMetricsSamplersProvider` |
| `resources/` | 1 | +2/−2 | `sounds/SimpleSoundInstance.forMusic(soundEvent, volume)` |

合计 34+25+10+5+4+3+3+1+1 = 86，+2183/−1744。

### 1.1 快照与资产差分

用两个官方客户端 JAR 对 `assets/**` 逐条目 sha1 比对：

- 条目 9728 → 9728：**新增 0 / 删除 0 / 变更 4**。
- 变更 4：

| 资源 | 变化 |
|---|---|
| `lang/deprecated.json` | `removed` 列表末尾追加 `subtitles.entity.leash_knot.break`、`subtitles.entity.leash_knot.place` |
| `lang/en_us.json` | 键 7372 → 7380（+8 / −0），改值 4 |
| `texts/credits.json` | 209417 → 209459 B，制作名单更新 |
| `textures/environment/clouds.png` | 4610 → 3976 B；画布仍 256×256；24175/65536 像素不同 |

`en_us` 的 4 个改值全是文案修正：

- `menu.custom_screen_info.contents`：`pesonal` → `personal`，`by using button below` → `by using the button below`；
- `music.game.mice_on_venus`：`C418 - Mice On Venus` → `C418 - Mice on Venus`；
- `music.game.oxygene`：`C418 - Oxygene` → `C418 - Oxygène`；
- `music.game.swamp.labyrinthine`：`Lena Raine - Labryinthine` → `Lena Raine - Labyrinthine`。

`en_us` 新增 8 键：`mco.configure.world.loading`、`mco.play.button.realm.closed`、
`subtitles.item.horse_armor.unequip`、`subtitles.item.lead.break`、`subtitles.item.lead.tied`、
`subtitles.item.lead.untied`、`subtitles.item.llama_carpet.unequip`、`subtitles.item.saddle.unequip`。

其余 `data/**` 与 `.class` 的变化（每快照高比例重排混淆名）不在资源包范围。

### 1.2 引擎内部重构摘要

- **区块网格与半透明**：`ChunkSectionLayer` 成为新枚举（SOLID 4194304 / CUTOUT_MIPPED 4194304 / CUTOUT 786432 / TRANSLUCENT 786432 / TRIPWIRE 1536），把区块渲染层从 `RenderType` 拆出；`RenderType` 删除 `translucent()`、`chunkBufferLayers()` 与抽象 `getRenderTarget()`/`getRenderPipeline()`；`RenderBuffers`、`ItemBlockRenderTypes` 改用 `ChunkSectionLayer`。
- **模型动画**：`KeyframeAnimation.bake(modelPart, definition)` 在构造时用 `ModelPart.createPartLookup()` 解析骨骼名并缓存 `ModelPart` 引用，`apply`/`applyWalk`/`applyStatic` 取代 `Model.animate`/`animateWalk`/`applyStatic`；找不到骨骼时抛 `IllegalArgumentException("Cannot animate " + name + ", which does not exist in model")`。
- **声音**：`SoundEngine.play` 返回 `PlayResult`，主音量不再写成 listener gain，音乐音量由 `Options.getFinalSoundSourceVolume` 计算；`SimpleSoundInstance.forMusic` 接收音量参数。
- **对话框**：`DialogConnectionAccess` 把游戏阶段与配置阶段的命令/断开/自定义动作差异抽象出来。
- **字体**：`BakedGlyph.renderChar`/`renderEffect` 增加布尔深度标志并重写阴影/粗体绘制；`Font` 的 `ScreenRectangle` 从 `floor(right)+1` 改为 `ceil(right)`。

## 2 变更分类与红线 12–14 判定

| 变化 | 类 | 红线判定 | 需要迁移 |
|---|---|---|---|
| 86 个 Java 文件的渲染/动画/声音/对话框/字体重构 | 内部 | 不改变资源文件的路径、字段或加载语义，不涉及旧包既有内容的定义变更 | 否 |
| `lang/en_us.json` +8 键 | 增 | 新版本新加内容，不猜测、不补齐 | 否（红线 12） |
| `lang/en_us.json` 4 个改值 | 改 | 原版语言文件文案修正，不是结构契约；作者覆写照常生效 | 否 |
| `lang/deprecated.json` 2 个键 | 工具元数据 | 不参与运行时资源加载 | 否 |
| `texts/credits.json` | 改 | 不是资源包契约，作者覆写照常生效 | 否 |
| `textures/environment/clouds.png` | 改 | 画布、路径、引用不变，只是原版美术重绘 | 否 |

## 3 子文档索引

本节点只有单一文档，没有子文档。

## 4 迁移实现对比

- `PackFormatHistory.FORMATS` 含 62（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:21`）。
- `IntermediatePackUpgrades` 的 switch 没有 `case 62`，落到 `default: break`（原样通过；见 `core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java` 的 `default` 分支）。
- `src/test` 没有 62 的测试；本页建立前 `docs/diff/README.md` 也没有 61→62 行。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| 引擎内部重构（区块层、动画烘焙、声音、对话框、字体） | 内部 | 不需要 | pass-through（无需 case） |
| lang 新增 8 键 / 4 个改值 / deprecated / credits | 增/改 | 不需要 | 无需迁移 |
| `clouds.png` 重绘 | 改 | 不需要（画布与路径不变） | 无需迁移 |

### 4.1 结论：完善

本节点没有需要迁移的资源契约变化，pass-through 是正确且完整的实现；不存在旧包作者资源被静默破坏的场景，因此也没有告警缺口。

## 5 完善方案

- **P0（必做）**：无代码改动，不需要 `case 62`，也不需要 62 的单测。
- **P1（建议，文档一致性）**：修正 `docs/research/migration-gaps.md:87` 的 62 行。当前它声称 62 = 25w21a 发生 `entity/leashknot/break1..3`→`unleash1..3`、`place1..3`→`leash1..3`，但：`61-62.patch` 里 grep 不到 leash/unleash 相关改动；两端 JAR 的 assets 没有 ogg 增删（也没有 leashknot 音效文件）；`en_us` 只是新增 `subtitles.item.lead.*`，`deprecated.json` 把 `subtitles.entity.leash_knot.break/place` 列入 `removed`。若该映射确有其事，应挂到真正发生音效重命名的格式节点。该行属于其他会话正在编辑的共享文件，本页只记录证据，未直接改动。
- **P2（可选）**：在 `docs/diff/README.md` 登记 `61 → 62` 索引行（本页完成后已登记）；未来如需回归保护，可加一条通用「未处理节点原样通过」的测试，而不是 62 专属规则。
