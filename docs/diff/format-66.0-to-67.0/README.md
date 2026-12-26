# Format 66.0 → 67.0 源码级变更分析（25w34b → 25w35a）

> 依据 `refer/diff/66.0-67.0.patch`（3263 行、93 个文件 = 90 个修改 + 3 个新增、+782/−461）。
> 版本锚点：本补丁不含 `ReportEnvironment` 的版本串改动，边界由补丁文件名（`66.0-67.0`）与两个客户端 JAR 内的 `version.json` 共同确认。
> 快照（`build/stage/vrp67/`）：`c_25w34a.jar`（sha1 `19ced525ac65ecca8b501681095637d0043d6776`、30,232,630 B、`pack_version {resource 66.0, data 84.0}`、world 4539、protocol 1073742087、`build_time` 2025-08-19T12:06:42Z）、`c_25w34b.jar`（sha1 `f5f3b6aa26ad6790868d8506b071c6d6dad8d302`、30,233,203 B、`{66.0, 84.0}`、world 4540、protocol 1073742088、2025-08-19T14:59:22Z）与 `c_25w35a.jar`（sha1 `7a568fdd55454ef89f621562caf6c35e242c58c6`、30,393,356 B、`{67.0, 85.0}`、world 4542、protocol 1073742089、2025-08-26T11:48:11Z）。
> 资产比对：25w34a 与 25w34b 的 `assets/` 逐条目 sha1 完全一致，所以边界取 25w34b → 25w35a。assets 条目 10160 → 10160：新增 6 / 删除 6 / 变更 102，全部在 `assets/minecraft`，其他命名空间 0 处（脚本 `build/stage/vrp67/assetdiff.py`，报告 `assets-diff-34b-35a.json`）。

## 核心结论

1. **67.0 唯一需要迁移的资源定义变化是 `chain` → `iron_chain` 的改名**：6 组资产路径整体改名，两张纹理逐字节相同，4 个 JSON 只把内部引用同步改为 `iron_chain`；`BlockModelGenerators` 同时把 `Items.CHAIN` 改为 `Items.IRON_CHAIN`（补丁 `:122-129`）。详见 [chain-rename.md](chain-rename.md)。
2. **chain 改名已实现迁移**：`ModernPackUpgrades.apply` 的 67.0 分支调用 `migrateChainRename`（[ModernPackUpgrades.java:51-52](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L51-L52)），把 6 组旧路径整体挪到 `iron_chain` 并改写 minecraft 命名空间内的精确引用，目标已存在时删旧保新。分析时该分支缺失，旧包的 chain 覆写会在 67 上全部失效；实现与测试见第 4 节。
3. **其余变更资产都不需要迁移**：91 个 shelf 模型只是新增/改写 `particle` 纹理槽（shelf 是 65.0 新增内容，红线 12）；8 张铜箱子实体纹理同尺寸重绘；`lightmap.fsh` 只改原版实现，`LightmapInfo` UBO 布局不变；语言文件只增键与改值。
4. **93 个 Java 文件没有资源包 JSON schema 的字段增删**：字体 `PlayerGlyphProvider`、光标、`BookModel` record 化、`CopperGolemModel` 几何、特殊物品渲染器提交 API、玩家皮肤下载等全是内部重构。详见 [java-and-render-refactors.md](java-and-render-refactors.md)。

## 1. 版本跃迁与文件分组

66.0 覆盖 25w34a → 25w34b（2025-08-19，两次快照同一格式号），67.0 对应 25w35a（2025-08-26），见 [resource-pack-versions/README.md:93](../../research/resource-pack-versions/README.md#L93)。官方更新日志 67.0 一节只写「语言：加入了哈利奇那语（Halychian）」（[04.md:76-80](../../research/resource-pack-versions/04.md#L76-L80)），没有提到 chain 改名、shelf 或铜箱子纹理。

93 个文件 = 90 个修改 + 3 个新增（字体包 `gui/font/PlainTextRenderable.java` 31 行、`PlayerGlyphProvider.java` 122 行、`SingleSpriteSource.java` 17 行），无删除；路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| GUI | 46 | `gui/**`：字体、组件、各类界面、渲染状态、快捷栏 |
| 渲染器 | 28 | `renderer/**`：提交节点、特殊渲染器、方块实体渲染器、实体层、皮肤渲染缓存、纹理下载 |
| 多人 | 6 | `multiplayer/**` |
| 模型 | 3 | `model/**`：`CopperGolemModel`、`BookModel`、`HeadedModel` |
| 数据生成 | 2 | `data/models/BlockModelGenerators`、`data/models/model/ModelTemplates` |
| 资源 | 2 | `resources/DefaultPlayerSkin`、`resources/SkinManager` |
| 服务器 | 2 | `server/**` |
| 主入口 | 1 | `Minecraft` |
| 选项 | 1 | `Options` |
| 粒子 | 1 | `particle/ItemPickupParticle` |
| 玩家 | 1 | `player/LocalPlayer` |
| **合计** | **93** | |

按改动量排序的前几名：`model/CopperGolemModel`（116）、`renderer/PlayerSkinRenderCache`（72）、`gui/screens/social/SocialInteractionsPlayerList`（70）、`gui/screens/multiplayer/ServerSelectionList`（53）、`gui/GuiGraphics`（46）、`renderer/texture/SkinTextureDownloader`（43）、`gui/font/AtlasGlyphProvider`（37）、`renderer/entity/layers/BlockDecorationLayer`（33）、`data/models/BlockModelGenerators`（32）、`player/LocalPlayer`（31）。

### 1.1 快照与资产差分

- `25w34a` 与 `25w34b` 的 `assets/` 逐条目 sha1 完全一致，66.0 内部没有资产歧义，边界取 `25w34b → 25w35a`。
- 删除 6：`blockstates/chain.json`、`items/chain.json`、`models/block/chain.json`、`models/item/chain.json`、`textures/block/chain.png`、`textures/item/chain.png`。
- 新增 6：上述 6 个路径换成 `iron_chain`。
- 变更 102：`models/block/*_shelf*.json` 91 个（含 7 个 `template_shelf_*`）、`lang/{en_us,deprecated}.json`、`shaders/core/lightmap.fsh`、`textures/entity/chest/copper_{,exposed_,oxidized_,weathered_}{left,right}.png` 8 张。

## 2. 变更分类与红线 12–14 判定

### 2.1 A 类「挪」：chain → iron_chain（需要迁移）

- 66：`blockstates/chain.json` 引用 `minecraft:block/chain`；`items/chain.json` 引用 `minecraft:item/chain`；`models/block/chain.json`（parent `template_chain`，纹理 `block/chain`）；`models/item/chain.json`（parent `item/generated`，`layer0` 为 `item/chain`）；纹理 `block/chain.png`、`item/chain.png`。
- 67：同样 6 个文件全部改名为 `iron_chain`，JSON 内的引用同步改名；两张纹理与旧文件逐字节相同（`block/chain.png` = `block/iron_chain.png`，sha1 `03f84f1399a9032257a0c84ee5d242a4d7a3906d`；`item/chain.png` = `item/iron_chain.png`，sha1 `4f76859d3eb150b761666a5502b975451a8e0758`）。
- 方块/物品 ID 随之改名：`BlockModelGenerators` 的 `registerSimpleFlatItemModel(Items.CHAIN)` 改为 `Items.IRON_CHAIN`（补丁 `:122-129`）；`en_us` 中 `block.minecraft.chain` 的值由 `Iron Chain` 改为 `Chain`，并新增 `block.minecraft.iron_chain: Iron Chain`。
- 旧包覆写这些文件时，67 中已没有 `minecraft:chain` 方块/物品，覆写成为无消费者的文件，作者对链条的自定义外观完全丢失（`iron_chain` 回落到原版默认资源）。
- 红线 13「挪」：改名并同步修改引用；目标处已有文件则删旧保新、不得覆盖。迁移规则见 [chain-rename.md](chain-rename.md)。

### 2.2 B 类「增/改」：shelf particle、铜箱子纹理、语言（不处理）

- 91 个 shelf 模型：`template_shelf_body.json` 的 `"particle": "#all"` 改为 `"#particle"`；7 个 `template_shelf_*` 模板与 12 种木头的 shelf 模型都随纹理槽调整而变更（木头模型新增 `particle`，指向对应的去皮原木，如 `stripped_oak_log`、`stripped_crimson_stem`、`stripped_bamboo_block`）。`BlockModelGenerators.createShelf` 现在接收方块与去皮原木两个参数，`ModelTemplates` 的 7 个 shelf 模板增加 `TextureSlot.PARTICLE`（补丁 `:109-121`、`:131-158`、`:162-185`）。shelf 是 65.0 新增内容，旧包不可能合法拥有，红线 12「增：不处理」。
- 8 张 `textures/entity/chest/copper_*_{left,right}.png`：尺寸仍是 64×64，只是重绘（如 `copper_left.png` 792 → 783 字节）。铜箱子是 65.0 新增内容，红线 12。
- `lang/en_us.json` 7534 → 7553（+19 / −0 / 改 2：`block.minecraft.chain`、`debug.options.search`）；`lang/deprecated.json` 的 `removed` 追加 7 个 `commands.profile_fetch.*`，`renamed` 不变。属「增」，不处理。

### 2.3 C 类：lightmap.fsh 的实现调整（不需要迁移）

`shaders/core/lightmap.fsh` 是唯一的着色器变更：`notGamma` 由逐分量改成按最大分量缩放；`DarkenWorldFactor` 与 `DarknessScale` 两段被 `AmbientLightFactor == 0.0` 包住；`clamp` 移到末尾。`LightmapInfo` UBO 的成员与顺序两版完全相同（`AmbientLightFactor` 在 66 已存在），所以旧包覆写的 `lightmap.fsh` 仍能编译、uniform 接口不变，只是不含 67 的色调映射调整。这是原版实现的视觉调整，不是定义变化，不迁移（与 47 的猪纹理、51→52 的 mooshroom 重绘同类）。

### 2.4 D 类：Java 内部重构

93 个文件中没有 Codec/字段级变化（本补丁 0 处 `fieldOf`）：字体新增 `PlayerGlyphProvider`（对应新的 `FontDescription.PlayerSprite` 类型）、GUI 光标请求、`BookModel.State` record 化、`CopperGolemModel` 几何调整、特殊物品渲染器改用 `submitModelPart`、皮肤下载器实例化等。详见 [java-and-render-refactors.md](java-and-render-refactors.md)。

## 3. 子文档索引

| 子文档 | 覆盖内容 |
|---|---|
| [chain-rename.md](chain-rename.md) | chain → iron_chain 的逐文件证据、67 中的资源形态、旧包覆写的后果、迁移规则与边界情况、测试清单、红线判定 |
| [java-and-render-refactors.md](java-and-render-refactors.md) | 93 个文件的分组、字体与 `PlayerGlyphProvider`、GUI 光标、模型 record 化与几何、特殊渲染器提交 API、皮肤下载重构、`lightmap` 与语言，以及与资源格式的关系结论 |

## 4. 迁移实现对比与完善方案

| 变更项 | 67 原版 | 当前实现 | 判定 |
|---|---|---|---|
| `chain` 的 6 组资产改名 | 改名 | `migrateChainRename`：整体挪到 `iron_chain`，目标已存在时删旧保新 | **已实现** |
| JSON 内 `minecraft:block/chain`、`minecraft:item/chain` 引用 | 同步改名 | `rewriteChainReferences`：只改 minecraft 命名空间内的精确 ID | **已实现** |
| `block.minecraft.chain` 语言键 | 旧键保留（值改为 `Chain`）并新增 `iron_chain` 键 | 无 | 可选（见 4.2） |
| shelf 的 `particle` 槽 | 新增 | 无 | 正确（红线 12） |
| 铜箱子纹理重绘 | 视觉 | 无 | 正确 |
| `lightmap.fsh` | 内部逻辑 | 无 | 正确 |
| 93 个 Java 文件 | 内部重构 | 无 | 正确 |

### 4.1 当前状态

已实现：`ModernPackUpgrades.apply` 的 67.0 分支调用 `migrateChainRename`（[ModernPackUpgrades.java:51-52](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L51-L52)）与 `rewriteChainReferences`；`PackFormatHistory` 的节点表（[PackFormatHistory.java:22](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L22)）包含 67，路线会经过 67。分析时该分支不存在，67 落入无分支的空档。

### 4.2 67.0 的 chain 改名（已落地）

1. **分派**：在 `ModernPackUpgrades.apply` 增加 `else if (major == 67 && minor == 0) { migrateChainRename(workspace); }`，位置在 65.0 与 70.0 之间。
2. **改名**（红线 13「挪」）：
   - 6 组路径：`blockstates/chain.json`、`items/chain.json`、`models/block/chain.json`、`models/item/chain.json`、`textures/block/chain.png`、`textures/item/chain.png` → 同名 `iron_chain`；PNG 的 `.mcmeta` 侧车成对处理。
   - 源存在、目标不存在：移动（`workspace.moveFiles` 批量处理，避免大小写/相互占位问题）。
   - 源存在、目标已存在：删除源并告警（作者已提前适配，不得覆盖目标）。
3. **引用改写**：扫描 `assets/minecraft/**/*.json`，把精确引用 `minecraft:block/chain` → `minecraft:block/iron_chain`、`minecraft:item/chain` → `minecraft:item/iron_chain`（词边界，排除 `copper_chain`、`chain_command_block`、`chainmail`、`template_chain`）；可选同时处理无命名空间的 `block/chain`、`item/chain`。只改 `assets/minecraft`（与 47 的 creaking_heart 修正一致），自定义命名空间不动。
4. **语言（可选）**：目标键不存在时把 `block.minecraft.chain` 复制为 `block.minecraft.iron_chain`；67 仍保留旧键，所以不删旧键（与 96/97 的 `migrateExplorerMaps` 语言处理一致）。
5. **测试**：新增 `ModernFormat67UpgradeTest`（7 个用例），覆盖改名与引用改写、目标已存在时删旧保新、自定义命名空间不动、`copper_chain`/`chain_command_block`/`chainmail` 不受影响、无 chain 文件时无操作、幂等、坏 JSON 保留并告警。
6. **验证**：`./gradlew test --tests 'top.syshub.viarp.convert.ModernFormat67UpgradeTest'` 全部通过，`./gradlew checkArchitecture` 通过。

实现位置：`ModernPackUpgrades.migrateChainRename`、`planChainMove`（PNG 与 `.mcmeta` 作为一个冲突单元）、`rewriteChainReferences`/`rewriteChainIds`/`chainReplacement`（只匹配精确 ID）。语言键复制未实现，旧键在 67 仍然存在，不影响功能。

具体证据与边界情况见 [chain-rename.md](chain-rename.md)。

### 4.3 明确不处理的部分

- shelf 的 `particle` 槽、铜箱子纹理、语言新增键：红线 12（65.0 新增内容 / 纯增键）。
- `lightmap.fsh`：UBO 接口不变，旧覆写仍有效，只是不含新色调映射。
- 93 个 Java 文件：不改变包内资源格式。
- `block.minecraft.chain` 旧键本身：67 仍然存在，只做可选的目标键复制。

### 4.4 验证清单

- `ModernFormat67UpgradeTest` 的 7 个用例全部通过。
- `./gradlew checkArchitecture` 通过。
- 语言键未改：67 仍保留 `block.minecraft.chain`，复制目标键只是可选项。
