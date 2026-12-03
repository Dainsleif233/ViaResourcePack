# Format 61 → 62 源码级变更分析（25w20a → 25w21a）

本文档基于反混淆源码补丁 [refer/diff/61-62.patch](../../../refer/diff/61-62.patch)（**86 个客户端类文件**：74 改 + 10 新增 + 2 删除，共 **6321 行** diff、**243** 个 hunk、**+2183 / −1744**），结合 `25w20a` / `25w21a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对与 PNG chunk 级解析，梳理资源包格式从 **Format 61**（`25w20a` 起）跃迁至 **Format 62**（`25w21a` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"25w20a"` → `"25w21a"` 为锚点确认（[补丁 :2737-2738](../../../refer/diff/61-62.patch#L2737-L2738)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 61, data 77}` 与 `{resource 62, data 78}`（`world_version` `4428` → `4429`）。边界的版本对照见 [refer/pack-version-changes.txt:58](../../../refer/pack-version-changes.txt#L58)。*

**核心结论**

1. **本边界对资源包是零语义变化：pass-through 即完整实现。** `assets/` 全量 9728 → 9728 条，**0 新增、0 删除、4 修改**——这 4 条里 3 条是原版语言/鸣谢文本，第 4 条是原版云贴图重画。
2. **唯一的贴图变更 `textures/environment/clouds.png` 是「重画 + 换编码」，不是规格变更**：两版都是 256×256、bit depth 1、2 色（全透明 + 不透明白），路径与消费者（`CloudRenderer`，全 JAR 唯一引用者）一对一稳定。旧包若覆写它，照旧整图替换，语义不变。
3. **补丁的真实主题是区块 Section 渲染体系重构**：`renderer/chunk/` 组 13 个文件，删 `RenderChunk` / `RenderChunkRegion`，新增 `SectionMesh` / `CompiledSectionMesh` / `RenderSectionRegion` / `SectionCopy` / `SectionBuffers` / `TranslucencyPointOfView` / `ChunkSectionLayer`（72 行枚举，[补丁 :4074-4145](../../../refer/diff/61-62.patch#L4074)）。这是纯粹的渲染侧对象重组，**没有动任何 `blockstates/`、`models/` 或 `atlases/` 的 Schema**。
4. **`ChunkSectionLayer` 把 `RenderType` 换成 `RenderPipeline + 纹理视图`，但绑定的仍是同一个方块图集**：`textureView()` 取 `TextureAtlas.LOCATION_BLOCKS`（即 `textures/atlas/blocks.png`），并按层调用 `setUseMipmaps`。方块图集路径、`atlases/blocks.json` 内容、`blockstates/` 语义全部未变。
5. **采样器绑定从「12 个位置循环」改成显式两条**：`renderPass.bindSampler("Sampler0", chunkSectionLayer.textureView())` 与 `bindSampler("Sampler2", lightTexture())`（[补丁 :3728-3729](../../../refer/diff/61-62.patch#L3728-L3729)）。`Sampler0`/`Sampler2` 的编号与语义与原版 GLSL 一致，**不构成资源包可见的名称变更**。
6. **语言层是「纯新增 8 键 + 修正 4 条文案」**：新增 `mco.*` 2 条与 6 条 `subtitles.item.*`（`lead.break`/`lead.tied`/`lead.untied`/`saddle.unequip`/`horse_armor.unequip`/`llama_carpet.unequip`）；修正 `menu.custom_screen_info.contents` 的拼写与措辞、3 条音乐曲名的拼写（`Mice on Venus`、`Oxygène`、`Labyrinthine`）。**没有任何键被删除**。
7. **`lang/deprecated.json` 的两条新增（`subtitles.entity.leash_knot.break`/`.place`）只是弃用登记**，该文件由客户端 **classpath 硬编码加载**（`DeprecatedTranslationsInfo.loadFromDefaultResource()`），不从资源包读，旧包的死键既不阻断加载也不被它清理。
8. **迁移实现侧：节点 `62` 在 [IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159-L161) 里同样没有 `case`，走 `default` 空分支**，与本边界「不需要任何文件改写」一致。

---

## 1. 版本与格式跃迁事实（86 个文件全览）

按职责把 [refer/diff/61-62.patch](../../../refer/diff/61-62.patch) 的 **86** 个文件划分为互斥的 **13 组**（`13 + 14 + 8 + 15 + 7 + 5 + 4 + 4 + 4 + 5 + 2 + 1 + 4 = 86`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 区块渲染 | 13 | `renderer/chunk/**`：删 `RenderChunk`/`RenderChunkRegion`，新增 `SectionMesh`/`CompiledSectionMesh`/`RenderSectionRegion`/`SectionCopy`/`SectionBuffers`/`ChunkSectionLayer`/`TranslucencyPointOfView` | 无（见 §2.3） |
| 模型与动画 | 14 | `model/**` + `animation/**`：`Model`/`ModelPart` 增 `visitExtents`，新增 `KeyframeAnimation`，`AnimationDefinition` 增 `bake(ModelPart)`，多个实体模型改烘焙 | 无（动画定义在 Java 代码里，不在资源包） |
| 渲染根目录 | 8 | `GameRenderer`、`LevelRenderer`、`ItemBlockRenderTypes`、`RenderType`、`RenderBuffers`、`SectionBufferBuilderPack`、`SectionOcclusionGraph`、`ChunkCullingDebugRenderer` | 无（`ItemBlockRenderTypes` 的方块→层映射表保留，只是类型从 `RenderType` 换 `ChunkSectionLayer`） |
| 对话框 | 15 | `gui/screens/dialog/**`：新增 `DialogConnectionAccess`，其余沿用 60→61 的类继续迭代 | 无 |
| 界面组件 | 7 | `LoadingTab`（新增）、`ChatComponent`、`AbstractTextAreaWidget`、`ItemDisplayWidget`、`NowPlayingToast`、`Toast`/`ToastManager` | 无 |
| 界面渲染 | 5 | `GuiRenderer`、`GuiRenderState`、`GlyphRenderState`、`GlyphEffectRenderState`、`PictureInPictureRenderer` | 无 |
| 其它屏幕 | 4 | `BookViewScreen`、`PauseScreen`、`Screen`、`StatsScreen` | 无 |
| 方块实体渲染 | 4 | `BeaconRenderer`、`BlockEntityRenderer`、`BlockEntityWithBoundingBoxRenderer`、`TestInstanceRenderer` | 无（改为接收 `ChunkSectionLayer` 参数，纹理路径未变） |
| 声音 | 4 | `SoundEngine`、`SoundManager`、`MusicManager`、`SimpleSoundInstance` | 无 |
| 网络与世界 | 5 | `ClientPacketListener`、`ClientCommonPacketListenerImpl`、`ClientConfigurationPacketListenerImpl`、`ClientLevel`、`ReportEnvironment` | 无（后者是版本锚点） |
| 字体 | 2 | `BakedGlyph`、`EmptyGlyph`（新增） | 无 |
| 其余界面 | 1 | `Font` | 无 |
| 客户端其它 | 4 | `ClientMetricsSamplersProvider`、`GameNarrator`、`Minecraft`、`Options` | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 25w20a（format 61） | 25w21a（format 62） |
| :--- | :--- | :--- |
| `version.json` `pack_version` | `{resource 61, data 77}` | `{resource 62, data 78}` |
| `world_version` | `4428` | `4429` |
| 客户端 JAR 字节数 | 29479639 | 29493022 |
| JAR 整体 sha1 | `a6e694c5c5468b2aa7fbd86b20496428d9248dd8` | `cc1841deb726892f1e1be6fd59f870eba4ba5761` |
| `assets/` 条目数 | 9728 | 9728（+0 / −0 / 改 **4**） |
| `lang/en_us.json` 键数 | 7372 | 7380 |
| `assets/minecraft/atlases/*.json` | 13 | 13（同集、同名、逐字节相同） |
| `assets/minecraft/shaders/` 条目 | 94（`*.json` **0**） | 94（`*.json` **0**） |

### 1.2 `assets/` 逐条差分明细（全 4 条）

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 语言 | `lang/en_us.json` | 7372 → 7380 键，**+8 / −0 / 改 4**。新增：`mco.configure.world.loading`、`mco.play.button.realm.closed`、`subtitles.item.horse_armor.unequip`、`subtitles.item.lead.break`、`subtitles.item.lead.tied`、`subtitles.item.lead.untied`、`subtitles.item.llama_carpet.unequip`、`subtitles.item.saddle.unequip`。修改：`menu.custom_screen_info.contents`（`pesonal` → `personal`、`disconnect from server by using button below` → `disconnect from the current server by using the button below`）、`music.game.mice_on_venus`（`Mice On Venus` → `Mice on Venus`）、`music.game.oxygene`（`Oxygene` → `Oxygène`）、`music.game.swamp.labyrinthine`（`Labryinthine` → `Labyrinthine`） |
| 弃用登记 | `lang/deprecated.json` | 14757 → 14839 字节。结构是 `{"removed":[...],"renamed":{...}}`，本边界只在 `removed` 数组的字母序位置插入 `subtitles.entity.leash_knot.break` 与 `subtitles.entity.leash_knot.place` 两条（前后邻居是 `subtitles.entity.camel.step_sand` 与 `subtitles.entity.drowned.step`） |
| 鸣谢 | `texts/credits.json` | 209417 → 209459 字节（+42）。音乐名单新增 `Amos Roddy`，并把 `Brand Strategist`（Astrid Segerlund）移到 `Brand Analyst`（Sofia Alm）之前 |
| 贴图 | `textures/environment/clouds.png` | 见 §2.2 —— **本边界唯一有画面的资产变更** |

---

## 2. 变更分类与红线 12 判定

### 2.1 语言与鸣谢（零迁移）

- `lang/en_us.json` 的 8 个新键全部是原版新内容（Realms 加载文案、6 条卸下装备字幕），旧包不可能有；4 处修改是原版自己的错别字/大小写/重音符号修正。
- **没有任何键被删除**，因此不存在「旧包依赖的键在新版消失」的问题。
- `lang/deprecated.json` 由 classpath 加载，不从资源包读；它列的 `removed` 只用于客户端把旧语言文件里的死键改写成 `.new` 侧车，不阻断加载。
- `texts/credits.json` 是纯名单重排。

**判定：零影响，pass-through 即完整。**

### 2.2 `textures/environment/clouds.png`：重画 + 换编码，规格未变

| 属性 | 25w20a | 25w21a |
| :--- | :--- | :--- |
| 尺寸 | 256 × 256 | 256 × 256 |
| bit depth | 1 | 1 |
| color type | 3（palette） | 0（grayscale） |
| PNG chunk | `IHDR 13 / PLTE 6 / tRNS 1 / IDAT 4522 / IEND 0` | `IHDR 13 / tRNS 2 / IDAT 3905 / IEND 0` |
| 文件字节 | 4610 | 3976 |
| 不透明像素 / 全透明像素 | 13356 / 52180 | 18103 / 47433 |
| 消费者 | `CloudRenderer`（JAR 内唯一含 `textures/environment/clouds.png` 字节串的类） | 同名同角色 |

**判定：零影响。** 判定依据：

1. **规格（256×256、1 bit、单通道/调色板 alpha）未变**，只是编码从 palette 换成 grayscale、图案被整体重画（从稀疏点状云变成成片连续云）。原版美术资源替换，不是资源包契约变更。
2. **路径与消费者一对一稳定**：全 JAR 逐类扫描 `textures/environment/clouds.png` 字节串，每个快照恰好 1 个类命中（`CloudRenderer`），签名与位置都没动过。
3. **补丁里 `grep clouds` 零命中**（`refer/diff/61-62.patch` 全文 0 次），说明这次换画**没有任何 Java 侧路径/契约改动**伴随。
4. 旧包若覆写此文件，客户端照旧整图替换、按 UV 平铺，视觉不同但**语义链完全一致**——这正是「旧版合法设计在新版仍然合法」的情形，不需要迁移。

### 2.3 区块 Section 渲染重构（本章节最关键，但对资源包零影响）

`renderer/chunk/` 的 13 个文件是本补丁最大的单一职责组。可核验的变化：

| 变化 | 证据 |
| :--- | :--- |
| 删 `RenderChunk` / `RenderChunkRegion`，新增 `SectionMesh` / `CompiledSectionMesh` / `RenderSectionRegion` | 补丁 `deleted file mode` 与 `new file mode` |
| 新增 `ChunkSectionLayer` 枚举（72 行，[补丁 :4074](../../../refer/diff/61-62.patch#L4074)） | 五个常量：`SOLID(RenderPipelines.SOLID, 4194304, true, false)`、`CUTOUT_MIPPED(...)`、`CUTOUT(...)`、`TRANSLUCENT(...)`、`TRIPWIRE(..., 1536, true, true)`；方法 `pipeline()/bufferSize()/label()/sortOnUpload()/textureView()` |
| 方块图集取用方式 | `textureView()` 取 `TextureAtlas.LOCATION_BLOCKS` 并 `abstractTexture.setUseMipmaps(this.useMipmaps)` |
| 采样器绑定简化 | [补丁 :3728-3729](../../../refer/diff/61-62.patch#L3728-L3729) 显式 `bindSampler("Sampler0", chunkSectionLayer.textureView())` + `bindSampler("Sampler2", lightTexture())`，取代原先 12 个位置的循环绑定 |
| 编译任务改为异步句柄 | `renderSection.rebuildSectionAsync(renderRegionCache)`（原为 `(this.sectionRenderDispatcher, renderRegionCache)`）；`renderSection.getSectionMesh() != CompiledSectionMesh.UNCOMPILED`（原 `renderSection.compiled.get() != CompiledSection.UNCOMPILED`） |
| 指标改名 | `MetricSampler.create("toBatchCount", ...)` → `"compileQueueSize"`（[补丁 :2749-2751](../../../refer/diff/61-62.patch#L2749-L2751)），并删 `SectionRenderDispatcher.toBatchCount` 字段与 getter（[:5161](../../../refer/diff/61-62.patch#L5161)、[:5180](../../../refer/diff/61-62.patch#L5180)、[:5242](../../../refer/diff/61-62.patch#L5242)） |

**判定：零影响。** 这一组改的全是「谁持有网格、谁编译、谁绑定纹理视图」，**没有任何一处读写资源包里的 JSON 或决定资源路径**：`blockstates/` 的 `variants`/`multipart` 语义未变，`models/block/*.json` 的 `textures`/`elements` 未变，`atlases/blocks.json` 未变，`ItemBlockRenderTypes` 的方块→渲染层映射表逐条保留（只是值的类型从 `RenderType` 换成 `ChunkSectionLayer`）。

### 2.4 B 类候选核查：有没有旧文件失去消费者？

| 候选 | 结论 |
| :--- | :--- |
| 2 个被删的类（`RenderChunk`、`RenderChunkRegion`） | 不是资源文件 |
| 方块图集相关文件 | `atlases/blocks.json` 未变；`textures/atlas/blocks.png` 是运行时烘焙产物，不在 JAR 里也从不被资源包提供 |
| `textures/environment/clouds.png` | 消费者仍是 `CloudRenderer`，路径未变 |
| `lang/en_us.json` 中的键 | 0 删除 |
| `lang/deprecated.json` | 只新增两条登记，不移除任何旧条目 |

**判定：无 B 类死文件，无需删除任何旧包文件。**

### 2.5 零影响（其余全部 Java 侧改动）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 模型基类增 `visitExtents` / `getModelBoundingBox` | `model/Model.java`、`ModelPart` | 用于 GUI 超大物品判定，不读模型 JSON |
| 新增 `KeyframeAnimation`，`AnimationDefinition.bake(ModelPart)` | `animation/**` | 实体动画定义在 Java 源码里（`AnimationDefinition.Builder`），资源包无对应文件 |
| `EmptyGlyph` 新增、`BakedGlyph` 调整 | `gui/font/**` | 字形对象内部表示；`font/*.json` 的 `providers` 语法未变 |
| `ItemBlockRenderTypes` 值类型改 `ChunkSectionLayer` | `renderer/` | 映射表内容逐条保留（截断/镂空/半透明方块集合不变） |
| `PictureInPictureRenderer` 泛型化 | `gui/render/**` | 画中画渲染基类，无资源读写 |
| `LoadingTab` 新增 | `gui/components/tabs/**` | 新 UI 组件，消费已有精灵 |
| `ClientConfigurationPacketListenerImpl` / `ClientLevel` 调整 | `multiplayer/**` | 连接与维度切换流程 |
| `SectionBufferBuilderPack` / `SectionOcclusionGraph` 重写 | `renderer/` | 缓冲池与遮挡图，纯内存结构 |
| `GameNarrator`、`Options`、`Minecraft` 调整 | `client/**` | 无资源路径变更 |

---

## 3. 子文档索引

**本边界不设子文档。** 理由：资源侧只有 4 条变更，§1.2 与 §2.1/§2.2 已经把每一条落到「变了什么、消费者是谁、为什么不迁移」；而补丁的大头（区块 Section 重构）已在 §2.3 用一张表把「改了哪些类、为什么对资源包零影响」讲完。真正的跨边界线索有两条，分别归属：

- `rendertype_clouds.vsh` 的 4 → 6 → 4 顶点往返：见 [60 → 61 §2.2](../format-60-to-61/README.md) 与 [62 → 63 §2.2](../format-62-to-63/README.md)。
- `clouds.png` 的图案演化（本边界重画）：在 [62 → 63](../format-62-to-63/README.md) 的观察项里作为「此后不再变」的终点被引用。

---

## 4. 迁移实现对比与结论

节点 `62` 在 `PackFormatHistory.FORMATS` 里（[PackFormatHistory.java:19-24](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)），由 [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L47-L56) 逐节点推进后交 [IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L64)。

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `textures/environment/clouds.png` 重画 + 换编码 | 否 | 节点 `62` 无 `case`；`moveTexturePairs` 的对照表不含此路径 | 零影响/pass-through 即完整 |
| `lang/en_us.json` +8 键 / 改 4 文案 | 否 | 无 `case`；`editLanguageJsons` 未被调用 | 零影响/pass-through 即完整 |
| `lang/deprecated.json` 新增 2 条登记 | 否 | 无 `case`；该文件由 classpath 加载，不从资源包读 | 零影响/pass-through 即完整 |
| `texts/credits.json` 名单重排 | 否 | 无 `case` | 零影响/pass-through 即完整 |
| 区块 Section 渲染重构（13 个类） | 否 | 无 `case` | 零影响/pass-through 即完整 |
| 模型 `visitExtents` / `KeyframeAnimation` | 否 | 无 `case` | 零影响/pass-through 即完整 |
| `pack.mcmeta` 的 `pack_format` 61 → 62 | **是** | [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L62-L66) 路线结束后统一写回目标格式 | 已实现（框架统一改写，非节点级 `case`） |

### 4.1 「无 case」的判定强度

与 [60 → 61](../format-60-to-61/README.md) 不同，本边界的「无迁移」有三条**更强**的证据：`assets/` 的 add/rem 计数都是 **0**（不存在新增内容，也不存在失去消费者的文件），唯一的内容变更 `clouds.png` 的消费者路径一对一稳定，语言的删除计数也是 **0**。因此节点 `62` 的空操作不是「尚未确认」，而是**已确认无需动作**。

---

## 5. 观察项

1. **`clouds.png` 从 palette 换成 grayscale 只是巧合**。同一批像素完全可以用 palette 表达；编码变化源于原版导出工具链，不是「新版要求某种 PNG 色彩类型」。因此**不能**据此推断资源包的 PNG 需要转编码——本项目对 PNG 的处理始终基于尺寸/UV/帧布局，而非色彩类型。
2. **这是四个连续边界里唯一有「画面可见」资产变更的边界**，但它的可见性恰恰证明了「可见 ≠ 需要迁移」：图案变了，路径/规格/消费者没变。
3. **`lang/deprecated.json` 的 `subtitles.entity.leash_knot.break`/`.place` 只是弃用登记**，与之对应的**声音事件 ID 改名**（`leashknot/break1..3` → `unleash1..3`、`place1..3` → `leash1..3`）在 [migration-gaps](../../research/migration-gaps.md) 里已作为 Format 62 的 C 类缺口登记。**本边界的补丁无法证明或否证该改名**：`refer/diff/61-62.patch` 里 `leashknot`/`unleash`/`leash1` 出现 **0 次**，而且 `.ogg` 与 `sounds.json` 都不在客户端 JAR 内（走独立 asset index）。该条目需要独立证据源，见 §5.4。
4. **`sounds.json` 与 `.ogg` 无法用本机 JAR 核验**：六个快照的 `assets/minecraft/sounds/` 条目数都是 0。任何声音路径类结论都必须另取 asset index；本文件不对声音改名作任何判定。
5. **区块渲染重构的「零影响」是结构性的，不是规模性的**：13 个文件、上千行 diff，但改动集合与资源包文件集合（`assets/**`）的交集为空。评估迁移完整性时，"diff 很大" 与 "需要迁移" 是两个独立维度——本边界是这两个维度分离得最干净的样本。
