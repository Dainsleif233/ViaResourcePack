# Format 65.0 → 65.1 源码级变更分析（25w31a → 25w32a）

> 依据 `refer/diff/65.0-65.1.patch`（2561 行、78 文件：76 个修改 + 1 个新增 + 1 个删除、174 hunk、+576/−360，全部位于 `net/minecraft/client/`）。
> 版本锚点：本补丁未改动 `ReportEnvironment.java`；65.1 由两份快照的 `version.json` 确认（`pack_version.resource_minor` 由 0 变 1）。
> 快照：`build/stage/vrp65/c_25w31a.jar`（sha1 `998d0e6b83cc23a67c0bf3021f469619c1009c30`、30,017,769 B、`pack_version {resource 65.0, data 82.0}`、world 4534、`build_time` 2025-07-29T11:26:21Z）与同目录 `c_25w32a.jar`（sha1 `b651f5d4749fa3439a7766d1615472ec9c1f2a06`、30,145,039 B、`{resource 65.1, data 83.0}`、world 4536、`build_time` 2025-08-05T12:18:21Z）。
> 资产比对：`assets/minecraft` 10023 → 10159 条目：新增 136 / 删除 0 / 变更 9（逐文件 sha1；脚本 `build/stage/vrp65/assetdiff.py`，报告 `assets-diff-65.1.json`）。

## 核心结论

1. **65.1 没有任何资源包定义结构变化**：全补丁 grep `Codec`/`fieldOf` 各 0 命中，`dispatch` 只命中数据生成的 `MultiVariantGenerator.dispatch`；模型、blockstates、`items`、图集、字体 provider、`.mcmeta` 段与 `sounds.json` 的 schema 全部不变。
2. **资产侧只有「增」与等价重构**：136 个新增条目全是铜器内容（红线 12 不补齐）；9 个变更 = 8 个原版模型改用新模板 + 1 张铜傀儡贴图重绘 + 语言文件（+25 键 / −0 键 / 3 个值）。
3. **`chain.json` / `iron_bars_*.json` 改为 parent 新模板是语义等价重构**：`template_chain` 的 elements 与旧 `chain.json` 逐字相同（模板内 `particle`/`all` 都指向 `#texture`），`template_bars_*` 与旧 `iron_bars_*` 逐字相同，纹理槽名仍是 `#all`/`#bars`/`#edge`；作者模型 parent 到这些原版模型时，自定义纹理仍按同名槽覆盖。
4. **字体管线重构不改 `font/*.json`**：`GlyphInfo` 改为 `GlyphInfo.Stitched`、新增 `AtlasGlyphProvider`（图集精灵字形，属新特性）、`FontManager` 改用 `FontDescription`；`GlyphProviderDefinition` 与 `FileToIdConverter.json("font")` 未变。
5. **`AtlasIds` 换包、`AtlasManager` 双索引都是内部变化**：13 个图集 id 不变，新的异常文案（`Invalid atlas id: `、`Invalid atlas texture id: `）只影响内部调用。
6. **项目无需迁移**：`PackFormatHistory` 已含 `65.1`，`ModernPackUpgrades.apply` 的 65 分支只处理 `65.0`（`PostEffect65Upgrades`），65.1 不进入任何分支即 pass-through，已完整。

## 1. 版本跃迁与文件分组

65.1 对应 25w32a（2025-08-05），与 65.0 同属 65 major；`version.json` 的 `pack_version.resource_minor` 由 0 变 1。

78 个文件：76 个修改 + 1 个新增（`gui/font/AtlasGlyphProvider.java`）+ 1 个删除（`resources/model/AtlasIds.java`）。以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| 根 | 5 | `Camera`、`KeyMapping`、`Minecraft`、`Options`、`ToggleKeyMapping` |
| GUI | 30 | 字体 8（`Font` 与 `font/**`，含新增 `AtlasGlyphProvider`）、GUI 基础与调试 6、渲染状态 2、界面 14（`screens/**`，含 11 个 `inventory`） |
| 渲染器 | 24 | `renderer/**`：`GameRenderer`、`RenderType`、`LevelRenderer`、`MapRenderer` 等顶层 5，实体渲染器与图层 15，渲染状态 2 |
| 数据生成 | 6 | `data/**`：`AtlasProvider`、`BlockModelGenerators`、`models/model/**` 4 |
| 多人 | 4 | `ClientPacketListener`、`LevelLoadTracker`、`chat/{ChatListener,ChatTrustLevel}` |
| 资源与图集 | 3 | `resources/model/AtlasIds`（删除）、`AtlasManager`、`ModelManager` |
| 主入口 | 2 | `main/{GameConfig,Main}` |
| 粒子 | 2 | `BreakingItemParticle`、`ParticleEngine` |
| 模型 | 1 | `HumanoidModel` |
| 玩家 | 1 | `RemotePlayer` |
| **合计** | **78** | |

### 1.1 快照与资产差分

`assets/minecraft` 10023 → 10159（新增 136 / 删除 0 / 变更 9）：

- **新增 136**：`blockstates` 26、`models/block` 45、`textures/block` 17（含 4 个铜灯笼 `.mcmeta`）、`items` 25、`models/item` 13、`textures/item` 8、`particles/copper_fire_flame.json` 与 `textures/particle` 各 1。全部是铜栅栏、铜链、铜灯笼、铜火把及其氧化/打蜡变体。
- **变更 9**：`lang/en_us.json`、`models/block/chain.json`、6 个 `models/block/iron_bars_*.json`（`cap`、`cap_alt`、`post`、`post_ends`、`side`、`side_alt`）、`textures/entity/copper_golem/oxidized_copper_golem.png`。
- **语言**：`en_us` 7490 → 7515 键（+25 / −0 / 改 3）。改值的是 `block.minecraft.chain`（`Chain` → `Iron Chain`）、`debug.entry.currently.inF3`、`debug.options.help`；新增键全部是 `block.minecraft.copper_*`。没有删除键。

## 2. 变更分类与红线 12–14 判定

### 2.1 资产新增：增，不处理

136 个铜器条目是新方块、物品、模型、贴图与粒子。按红线 12–13 的「增」，项目不创建、不补齐，缺失时由原版默认资源兜底。

### 2.2 原版模型改用模板：等价重构，不迁移

以 `chain.json` 与 `iron_bars_side.json` 为例：

```json
// 65.0：模型自带 elements
{ "parent": "block/block",
  "textures": { "particle": "block/chain", "all": "block/chain" },
  "elements": [ ... "texture": "#all" ... ] }

// 65.1：只提供槽位，几何搬进模板
{ "parent": "minecraft:block/template_chain",
  "textures": { "texture": "minecraft:block/chain" } }
```

- `template_chain` 的 elements 与旧 `chain.json` 逐字相同，模板内 `particle` 与 `all` 都指向 `#texture`，所以默认外观不变。
- `template_bars_*` 的 elements 与对应旧 `iron_bars_*` 逐字相同；`iron_bars_side.json` 仍提供 `#bars` 与 `#edge`，模板的 `particle` 指向 `#bars`。
- 作者的模型以这些原版模型为 parent 时，自定义纹理按同名槽（`all`/`bars`/`edge`）覆盖，模板只是新增了一层默认值 ⇒ 不需要迁移。

### 2.3 字体管线：不改 `font/*.json`

- `GlyphInfo` 改为 `GlyphInfo.Stitched`，涉及 `AllMissingGlyphProvider`、`BitmapProvider.Glyph`、`UnihexProvider.Glyph`、`SpecialGlyphs`、`FontSet` 与 `Font`。
- 新增 `AtlasGlyphProvider`：从图集精灵生成字形，供新的 `FontDescription.AtlasSprite` 使用，属新特性。
- `FontManager` 构造改为 `(TextureManager, AtlasManager)`，字体 id 由 `FontDescription`（`Resource`/`AtlasSprite`）表示。
- `font/*.json` 的 `GlyphProviderDefinition` 没有改动，`FileToIdConverter.json("font")` 也没有改动 ⇒ 旧包的字体定义逐字兼容。

### 2.4 图集管理器与 `AtlasIds`

`AtlasIds` 从 `net/minecraft/client/resources/model` 移到 `net/minecraft/data`（本补丁只含客户端侧，旧类删除；`AtlasManager` 继续引用同名常量，13 个图集 id 与包内 `atlases/*.json` 都不受影响）。`AtlasManager` 同时维护「定义 id → 图集」与「纹理 id → 图集」两个索引，`getAtlasOrThrow` 与 `get(Material)` 的异常文案变化只影响内部调用；包内 `atlases/*.json` 的格式与语义不变。

### 2.5 其余 Java 重构：零资源包影响

GUI 的 `isInGameUi`/`renderBackground` 重构与 `GuiRenderState` 层级收敛、`EntityRenderer.finalizeRenderState`、`ItemRenderer` 的 `renderStatic`/`renderUpwardsFrom`、装备图层排序参数、铜器内容注册、`ParticleEngine` 注册 `COPPER_FIRE_FLAME`、`Options.sprintWindow`、`Main` 删除 `userProperties`/`profileProperties` 参数、`LevelLoadTracker` 关闭延迟等，都不改变包内资源的路径、字段或消费者。

## 3. 子文档索引

本边界无子文档，全部内容在本文档。

## 4. 迁移实现对比与完善方案

| 变更项 | 65.1 原版 | 当前实现 | 判定 |
|---|---|---|---|
| 资源包 JSON schema | 无变化 | 无 | 正确（无需迁移） |
| 136 个铜器新资产 | 增 | 不创建 | 正确（红线 12） |
| `chain.json` / `iron_bars_*.json` 模板化 | 等价重构 | 不处理 | 正确 |
| 字体、图集、GUI、渲染器重构 | 内部 | 不处理 | 正确 |
| `warnUnsupportedExtensions` / `ShaderBoundaryDiagnostics` | 只在 `minor == 0` 的节点运行 | [ModernPackUpgrades.java:88-95](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L88-L95) | 正确（65.1 不触发） |

### 4.1 结论

65.1 没有任何需要迁移的资源包定义变化：项目 [PackFormatHistory.java](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java) 已含 `65.1`，[ModernPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java) 只有 `65.0` 分支（[PostEffect65Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/PostEffect65Upgrades.java)），65.1 不进入任何分支即 pass-through。**当前实现是完善的，完善方案无需代码改动**；本轮只补充本文档、索引与两处过时描述（见第 5 节）。

## 5. 观察项

1. [format-64-to-65/README.md](../format-64-to-65/README.md) 原先把 65.1/65.2 概括为「只加粒子、纹理与声音事件」，与 65.1 实际的 78 个 Java 文件（字体、图集、GUI、渲染器）和铜器方块/物品资产不符；本轮已改为准确表述并指向本文档。
2. [migration-gaps.md](../../research/migration-gaps.md) 的 65 行原写「除 `warnUnsupportedExtensions` 外没有任何迁移」并引用旧行号；65.0 现在有 `PostEffect65Upgrades`，`warnUnsupportedExtensions` 也已移到 `ModernPackUpgrades.java:91-95`，本轮一并更正。
3. `PackFormatHistory.route` 返回严格高于源声明格式的节点（`RELEASED.subList(start + 1, end + 1)`），所以声明 `65.1` 的包第一步是 `65.2`，`65.0` 分支（含 `warnUnsupportedExtensions`）不会运行。这是按节点迁移的既有语义（红线 14），不是 65.1 引入的缺口；只是说明诊断提示只覆盖从更旧格式升上来的包。
4. 65.2（25w33a）不在本补丁范围，未核对。
