# 格式 95.0 → 96.0（26.3-snapshot-7 → 26.3-snapshot-8）

> **证据基准**
> - 源码补丁：`refer/diff/95.0-96.0.patch`，4811 行、60 个文件（53 改 + 5 增 + 2 删）、189 个 hunk、+1718/−1341；全部位于 `net/minecraft/client/**`，不含任何 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR（官方 version manifest）：26.3-snapshot-7 sha1 `16169fc68cc553b82f495bb2896bde6170aa51a7`（41,010,320 字节）、26.3-snapshot-8 sha1 `dd75cb26bf71099ae196080606dbaaf6eb77d59a`（41,115,757 字节）、26.3-snapshot-9 sha1 `4815359f45cf77c9042296d98acb22a95df6a58a`（41,156,766 字节）。三者 `version.json` 的 `pack_version` 分别是 resource 95.0 / data 115.0、96.0 / 116.0、96.0 / 117.0，版本锚定不是推断。
> - `assets/` 全量差分：snapshot-7 → snapshot-8：11593 → 11594 个文件（新增 12、删除 11、内容变化 6）；snapshot-8 → snapshot-9：文件数不变，内容变化 6（资源格式仍是 96.0，data 116.0 → 117.0）。
> - 官方变更说明：`docs/research/resource-pack-versions/05.md:749`（96.0）。

## 核心结论

1. **96.0 唯一的资源包契约变化在着色器**：`RenderPipelines` 删除了 `TEXT_BACKGROUND` / `OIT_TEXT_BACKGROUND` / `TEXT_BACKGROUND_SEE_THROUGH` / `OIT_TEXT_BACKGROUND_SEE_THROUGH` 四条管线与 `core/text_background` 阶段（补丁 :2835-2900），`RenderTypes` 同步删除 `textBackground()` / `textBackgroundSeeThrough()`（补丁 :4473-4500）；文字背景改由字形效果绘制（`Font.prepareBackground`，补丁 :105）。包内的 `shaders/core/text_background.{vsh,fsh}` 已无任何入口。
2. **terrain 的块可见度 varying 改了契约**（JAR 复核 `core/terrain.vsh` / `terrain.fsh`）：只在 `MULTIDRAW_TERRAIN` 下声明的 `flat out/in float ChunkVisibility` 改为始终声明的 smooth `chunkVisibility`，值从「原样拷贝实例属性」改为「按顶点到相机距离在 16–32 格之间淡入」。旧阶段与新阶段混用会链接失败（详见 [terrain-multidraw-varying.md](terrain-multidraw-varying.md)）。
3. **OIT 内部宏 `OIT_FORCE_ZERO_DEPTH` 被删除**（补丁 :2878/:2898/:2913，JAR `include/oit_common.glsl`），旧覆写里的 `#ifdef` 在新版自然为假，正好走到新实现的同一分支，不需要迁移。
4. **`include/oit_sample.glsl` 修正了平均吸收率的计算顺序**（用夹紧后的 `depth` 而不是原始 `originalDepth`），可精确改写（P1），不匹配则说明是作者自己的算法，保持不动。
5. **三套探宝地图物品改名**（items 入口、item 模型、贴图、语言键）：`ancient_city_map` → `buried_ancient_city_map`、`mineshaft_map` → `buried_mineshaft_map`、`abandoned_campsite_map` → `abandoned_camp_map`。
6. **其余资产变化是美术、文案与新元数据**：`textures/map/decorations/woodland_mansion.png` 重绘、3 个落叶贴图新增 `.png.mcmeta`（`mipmap_strategy: dark_cutout`）、`en_us.json` 的键增删改，以及 snapshot-9 里 3 个 shelf 模型的 display 数值与 `poplar_hanging_sign.png` 的美术变化（详见 [assets-and-lang.md](assets-and-lang.md)）。
7. **当前实现**：地图改名（`migrateExplorerMaps(MAP_RENAMES_96)`）、text_background 删除（`ShaderBoundaryDiagnostics.removeDeadCoreStages`）、terrain varying 契约与 oit_sample 顺序修正（`Shader96Upgrades`）均已实现；测试为 `ModernFormat96UpgradeTest`（6 用例）与 `ModernDeadResourceCleanupTest`。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `95.0` → `96.0`（26.3-snapshot-7 → 26.3-snapshot-8） |
| 资源 / 数据格式 | resource 95.0 → 96.0；data 115.0 → 116.0（snapshot-9 再升 data 117.0，资源仍是 96.0） |
| 补丁规模 | 60 文件 / 189 hunk / +1718−1341 |
| 文件分组 | renderer 40、gui 6、player 4、multiplayer 3、根 3（`Camera`、`KeyboardHandler`、`Minecraft`）、resources 2、server 1、data 1 |
| 新增 | `player/FirstPersonHandsAndItems.java`、`player/ItemActivation.java`、`renderer/FirstPersonHandsAndItemsRenderer.java`、`renderer/state/level/FirstPersonHandsAndItemsRenderState.java`、`renderer/state/level/PlayerRenderState.java` |
| 删除 | `renderer/ItemInHandRenderer.java`、`renderer/feature/NameTagFeatureRenderer.java` |

`assets/` 差分分类（snapshot-7 → snapshot-8）：

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `items/**` | 3 | 3 | 0 |
| `models/item/**` | 3 | 3 | 0 |
| `textures/item/**` | 3 | 3 | 0 |
| `textures/block/**` | 3（`.png.mcmeta`） | 0 | 0 |
| `textures/map/decorations/**` | 0 | 0 | 1 |
| `shaders/**` | 0 | 2 | 4 |
| `lang/**` | 0 | 0 | 1 |

snapshot-8 → snapshot-9 只有 6 个文件的内容变化：`lang/en_us.json`、`lang/deprecated.json`、`models/block/shelf_mushroom_stage0.json`、`models/block/shelf_mushroom_stage1.json`、`models/block/template_shelf_inventory.json`、`textures/block/poplar_hanging_sign.png`。

## 2. 变更分类与红线判定

以下判定针对原版命名空间，规则来自 AGENTS.md 红线 12–15。

| 资产 / 契约变化 | 类别 | 判定 |
|------------------|------|------|
| `core/text_background.{vsh,fsh}`、4 条管线与 2 个渲染类型删除 | 删 | **已迁移**：删除包内阶段并告警，回退原版（背景改由字形效果绘制） |
| `OIT_FORCE_ZERO_DEPTH` 宏删除 | 改（内部宏） | **不迁移**：旧 include 的 `#ifdef` 在新版为假，与新实现走同一分支 |
| `include/oit_sample.glsl` 平均吸收率计算顺序 | 改（数值修正） | **可精确改写**（P1）；不匹配即作者自定义，保持不动 |
| `core/terrain.vsh` / `terrain.fsh` 的 varying 改名、去 `flat`、加距离淡入 | 改（着色器接口） | **必须迁移**（P0）：`flat`/smooth 限定符或缺失输出都会链接失败 |
| 三套地图物品改名（items 入口 + 模型 + 贴图 + 语言键） | 挪 | **已迁移**（`migrateExplorerMaps`）：复制到新路径并改写模型引用；目标已存在时保留目标并告警 |
| 落叶 `.png.mcmeta` 新增 | 增 | 不处理（红线 12）：不补新元数据，默认策略照常生效 |
| `woodland_mansion.png`、`poplar_hanging_sign.png` 重绘 | 改（美术） | 不迁移：路径与尺寸不变，旧覆写仍是完整有效文件 |
| `en_us.json` / `deprecated.json` 键增删改 | 增 / 改（文案） | 不处理：语言文件按键合并，旧键不影响加载 |
| shelf 模型 display 数值 | 改（数值） | 不迁移：不是字段、路径或 Schema 的定义变化 |
| `ClientLanguage` 逐命名空间抛 `EmptyTranslationsException` | 加载器回归 | 不迁移：96.0 起改为「只要有一个命名空间有译文即可」，停在 95.0 的客户端无法预知玩家语言 |

## 3. 子文档索引

| 子文档 | 内容 |
|--------|------|
| [terrain-multidraw-varying.md](terrain-multidraw-varying.md) | terrain 顶点/片元阶段的块可见度 varying 契约、旧包会怎样坏、精确改写设计 |
| [oit-and-text-background.md](oit-and-text-background.md) | text_background 管线/阶段退役、`OIT_FORCE_ZERO_DEPTH`、`oit_sample.glsl` 顺序修正 |
| [assets-and-lang.md](assets-and-lang.md) | JAR 资产差分全表、地图改名、落叶元数据、美术与语言键、shelf 模型数值 |

## 4. 当前实现分析与完善方案

### 4.1 现状核对

| 变化 | 当前实现 | 位置 | 状态 |
|------|----------|------|------|
| `text_background.{vsh,fsh}` 删除 | `ShaderBoundaryDiagnostics.removeDeadCoreStages(96, workspace)` | `ModernPackUpgrades.java` 的 `minor == 0 && (major == 85 \|\| major == 96)` 调用；`ShaderBoundaryDiagnostics.java` | 已实现，测试 `ModernDeadResourceCleanupTest.removesTextBackgroundStageDrawnByGlyphEffectsInFormat96` |
| 三套地图改名 | `migrateExplorerMaps(workspace, MAP_RENAMES_96)` | `ModernPackUpgrades.java` 的 `major == 96 && minor == 0` 分支与 `MAP_RENAMES_96` | 已实现（旧文件复制而非移动，见 §5） |
| terrain varying 契约 | `Shader96Upgrades.migrateTerrainVertex` / `migrateTerrainFragment` | `Shader96Upgrades.java`，由 `case 96` 调用 | 已实现（P0） |
| `oit_sample.glsl` 顺序修正 | `Shader96Upgrades.reorderOitSampleAbsorbance` | 同上 | 已实现（P1） |
| `OIT_FORCE_ZERO_DEPTH` | 无需处理 | — | 无动作 |

96.0 的测试：`ModernFormat96UpgradeTest`（6 用例：terrain vsh/fsh 重写、已适配不动、无法识别时告警保留、oit_sample 重排、自定义算法不动、自定义命名空间不动）与 `ModernDeadResourceCleanupTest`（text_background）。地图改名仍没有单测。

### 4.2 完善方案

**P0 / P1：已落地（`Shader96Upgrades`，由 `case 96` 调用）**

- `core/terrain.vsh`：`replaceDeclaration` 把 `#ifdef MULTIDRAW_TERRAIN` 包裹的（或裸的）`layout(location = 4) flat out float ChunkVisibility;` 改为 `layout(location = 4) out float chunkVisibility;`；`layout(location = 5) in float InChunkVisibility;` 改为 `layout(location = 5) in float ChunkVisibility;`；main 里的旧拷贝块改为 `chunkFullyVisibleRange` / `dist = length(pos)` / `chunkVisibility = mix(...)` 三行。写回前要求文件自洽（无 `InChunkVisibility`、无 `flat out`、有 `out float chunkVisibility`、有 `chunkVisibility = mix(`、有 `vec3 pos`），否则告警保留。
- `core/terrain.fsh`：`flat in` 声明改为 `in float chunkVisibility`，随后把剩余的 `ChunkVisibility` 标识符全部改为 `chunkVisibility`；仍有 `flat in` 时告警保留。
- `include/oit_sample.glsl`：按缩进精确匹配「先算 contribution、再算 depth」的旧块并重排为「先 depth、后用 depth 算 contribution」；不匹配即作者自定义，不动也不告警。
- 测试：`ModernFormat96UpgradeTest` 6 用例（vsh/fsh 重写、已适配不动、非标准 `flat` 告警保留、oit_sample 重排、自定义算法不动、自定义命名空间不动），全绿。
- 属性名说明：顶点属性按 location 绑定，`InChunkVisibility` 改名不是链接失败的原因；真正会失败的是 varying 的 `flat`/smooth 限定符与缺失的生产者。

**P2：文档与索引（已落地）**

- 本文档、`docs/diff/README.md` 的 `95.0 → 96.0` 索引行、`docs/research/migration-gaps.md` 的 96 行。

### 4.3 证据前置

- terrain 的精确改写模板来自 JAR 实测文本（snapshot-7 与 snapshot-8 的 `core/terrain.vsh` / `terrain.fsh`），不是猜测。
- 旧 `oit_sample.glsl` 四行块与新版五行块同样来自 JAR 实测差分。

## 5. 观察项

1. **地图改名是复制而不是移动**：`AliasFiles` 把旧路径复制到新路径，旧文件留在包里。96.0 之后旧 ID 在原版已无消费者，按红线 13 本可删除；但自定义命名空间里可能有未被 `rewriteModelReferences` 识别的引用（非模型/物品定义的 JSON、或结构不标准的模型），删除会破坏它们。该行为 96.0 与 97.0 共用，建议保持现状，另行评估。
2. **语言键改名不迁移**：`filled_map.*_abandoned_camp` 等旧键在 snapshot-9 又作为 deprecated 键加回 `deprecated.json`，说明原版自己就保留了旧键；包覆写的旧键被合并后仍可被旧代码读取，不需要改名。
3. **snapshot-8 → snapshot-9 的 assets 变化不属于补丁范围**：补丁是 snapshot-7 → snapshot-8 的源码差分；后一段只有 JAR 证据（6 个内容变化文件），没有对应源码补丁。
4. **terrain 的淡入依赖 `pos`**：迁移只在 main 里已有 `vec3 pos`（94.0 形态）时可精确插入；找不到该变量时应保留并告警，而不是插入会编译失败的代码。
5. **`text_background` 删除已有测试**：`ModernDeadResourceCleanupTest` 同时覆盖 85.0 的六个文本变体与 96.0 的 text_background，边界判定在 `ShaderBoundaryDiagnostics` 内集中。
