# 格式 100.2 → 101.0（26.4-snapshot-5 → 26.4-snapshot-6）

> **证据基准**
> - 源码补丁：`refer/diff/100.2-101.0.patch`，8,058 行、170 个文件（166 改 + 4 增 + 0 删）、539 个 hunk、+1515/−1216；全部位于 `net/minecraft/client/**`，不含任何 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR（官方 version manifest，sha1 与大小已核对）：26.4-snapshot-5 `dabe2b9759859995565e7d01c4a96d05043718ee`（42,066,245 字节）、26.4-snapshot-6 `8a97d5dafe80783525a2807b220527b65df724a5`（42,156,998 字节）。二者的 `version.json` 已不含 `pack_version` 字段，格式号以 `refer/pack-version-changes.md:118`（`100.2->101.0: 26.4-snapshot-5->26.4-snapshot-6`）为准。
> - `assets/` 全量差分（完整解包后逐文件比较）：11,694 → 11,712 个文件，**新增 19、删除 1、内容变化 1**。
> - 官方变更说明：`docs/research/resource-pack-versions/06.md:60`（称「仅提升格式号」；JAR 证据显示还删除了 `models/block/cube_top.json`，见 §7）。

## 核心结论

1. **101.0 删除了 `models/block/cube_top.json`**：这是本节点唯一失去的原版资源，也是唯一需要迁移的契约变化。100.2 中已没有任何原版模型引用它（唱片机在 100.1 已改用 `cube_bottom_top`），但第三方包仍可能以它为 parent；101.0 之后这种引用无法解析，模型会烘焙失败。
2. **它可以等价迁移**：`cube_top` 就是 `block/cube` 且 `down = #side`；`cube_bottom_top` 是同一几何且 `down = #bottom`。把引用者的 parent 改为 `minecraft:block/cube_bottom_top` 并补 `bottom = #side`，视觉与旧版完全一致，不需要猜测任何内容（**不要**改成 `cube_all`）。
3. **源码补丁是纯客户端内部重构**：渲染通道改为 `RenderPassLayouts` + 子通道（subpass）、GUI 管线收拢为 `GuiPipeline` 枚举、item/sprite/special-model/tint 等的 JSON 分发从 `LateBoundIdMapper` 改为客户端注册表、字体与天空/天气改用新的管线键。JSON 的类型名与字段全部不变，没有任何资源路径字面量被改名或删除。
4. **迁移已落地**：`ModernPackUpgrades` 的 101.0 分支调用 `migrateCubeTopTemplate`（`models` 里 parent 为 `block/cube_top` 的模型改写到 `cube_bottom_top` 并补 `bottom`），配套单测 `ModernFormat101UpgradeTest`；包自带 `cube_top.json` 时与 89.0 的旧模板一样整体保持原样。
5. 雪砖（新方块）与语言键属于「增」，按红线 12 不处理；`lang/en_us.json` 的 8 处只是文案改写，没有键改名或删除。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `100.2` → `101.0`（26.4-snapshot-5 → 26.4-snapshot-6） |
| 补丁规模 | 170 文件 / 539 hunk / +1515−1216 |
| 文件分组 | GUI 118、渲染 38、根 5（`Camera`、`ClientBootstrap`、`ComponentCollector`、`Minecraft`、`StringSplitter`）、核心注册表 2、多人 2、数据生成 2、声音 1、玩家 1、颜色 1 |
| 新增 | `gui/GuiPipeline.java`、`gui/components/Updatable.java`、`renderer/RenderPassLayouts.java`、`renderer/pipeline/variant/GuiRenderPipelineVariant.java` |
| 删除 | 无 |

## 2. 资源包可见的资产变化

### 2.1 删除：`models/block/cube_top.json`（删）

100.2 中该文件的内容（JAR）：

```json
{
    "parent": "block/cube",
    "textures": {
        "particle": "#side",
        "down": "#side",
        "up": "#top",
        "north": "#side",
        "east": "#side",
        "south": "#side",
        "west": "#side"
    }
}
```

- 100.2 的全部 `assets/` 中没有任何文件引用 `cube_top`（全文搜索为 0 处）：它已经不是任何原版模型的 parent。
- 101.0 中文件不存在；源码侧对应 `ModelTemplates.CUBE_TOP` 与 `TexturedModel.CUBE_TOP` 被删除（数据生成器不再产出）。
- 对包的影响：
  - 包覆写该文件时是自包含的：只要包内仍有模型以它为 parent，101.0 依旧能解析；
  - 包内模型以 `minecraft:block/cube_top` 为 parent 而没有自带该文件时，101.0 无法解析 parent，模型烘焙失败。

### 2.2 新增（红线 12：不处理）

19 个文件，全部是雪砖方块：`blockstates/snow_bricks.json` 与 `snow_brick_{slab,stairs,wall}.json`、`items/` 下同名 4 个、`models/block/` 下 11 个模型、`textures/block/snow_bricks.png`。旧包不可能包含 101.0 才新增的内容。

### 2.3 `lang/en_us.json`（增 / 改，不迁移）

键 8,667 → 8,672（新增 5、删除 0、改写 8）：

- 新增：`block.minecraft.snow_brick_{slab,stairs,wall}`、`block.minecraft.snow_bricks`、`subtitles.block.ice_crystal.ambient`。
- 改写（仅文案，键不变）：`gui.abuseReport.discard.draft.overwrite`、`gui.abuseReport.draft.restart`、`gui.player_options.unfriend.confirm`、`mco.selectServer.joinCode`（含 `.hint`、`.title`）、`multiplayer.other_players.not_available`、`options.hideMatchedNames.tooltip`。
- 没有键被删除或改名 ⇒ 不需要迁移。

## 3. 源码变化对资源包的影响

| 区域 | 变化 | 资源包影响 |
|------|------|------------|
| `core/registries`、`ClientBootstrap` | item model type、tint source、select/conditional/range-select 属性、special model renderer、sprite source 的 JSON 分发从各自的 `LateBoundIdMapper` 改为 `BuiltInClientRegistries` 的 `Registry.byNameCodec()`；`ClientBootstrap` 不再逐个调用 bootstrap | 无：注册名（`single`/`directory`/`filter`/`unstitch`/`paletted_permutations` 及各 item model type）逐一保留，字符串字面量多重集差分证实 |
| `renderer/RenderPassLayouts`（新）、`OitStage`/`OitRenderPassProvider`、`PostChain`/`PostPass`、`ShaderManager`、`GameRenderer`、`LevelRenderer` | 渲染通道描述改为具名布局 + 子通道，管线缓存键加入 subpass | 无：代码侧图形 API，`shaders/` 文件与 include 名未变 |
| `gui/GuiPipeline`（新）、`GuiRenderer`、`renderer/state/gui/**`、全部界面类 | GUI 管线收拢为枚举，渲染状态提交化，`RenderPipelines.GUI_*` 常量移除 | 无：sprite 路径、图集与渲染类型名未变 |
| `gui/font/**` | `GlyphRenderTypes.guiPipeline()` 的返回类型从 `RenderPipeline` 改为 `GuiPipeline` | 无：字体 JSON 的 provider 类型未变 |
| `renderer/SkyRenderer`、`WeatherEffectRenderer`、`Panorama`、`CloudRenderer`、`Lightmap`、`WorldBorderRenderer` | 去掉 `withDepthAttachment` 参数，改用通道布局/管线变体 | 无 |
| `data/models/model/ModelTemplates`、`TexturedModel` | 删除 `CUBE_TOP` | 解释了 §2.1 的资产删除；数据生成器 API |
| `sounds/MusicManager` | `NOT_STARTED` 时隐藏 now-playing toast | 无：`sounds.json` 未变 |
| `Camera` | 雾类型改由流体定义的 `getFogType()` 决定 | 无：数据包 fluid 定义，不是资源包 |
| `StringSplitter`、`ComponentCollector` | `headByWidth` 增加 65,536 段上限、集合复用 | 无：与资源包无关的内部改动 |

## 4. 红线判定汇总

| 变化 | 类别 | 判定 |
|------|------|------|
| `block/cube_top` 删除，包内模型以它为 parent | 删 | **需迁移**：parent 改为 `cube_bottom_top` 并补 `bottom = #side`（等价变换） |
| 包自带 `models/block/cube_top.json` | 删 | 保留：包内副本仍能解析，作者可能改过几何/贴图，资源包叠加时其它包也可能引用它。与 89.0 对 `template_farmland` 的处理一致 |
| 雪砖方块与贴图 | 增 | 不处理（红线 12） |
| `lang/en_us.json` | 增 / 改 | 不迁移：没有键改名或删除 |
| 渲染管线、注册表、GUI 渲染状态重构 | 代码内部 | 不迁移 |

## 5. 当前实现分析

| 项 | 现状 | 状态 |
|----|------|------|
| 101.0 迁移分支 | `ModernPackUpgrades` 的 `major == 101 && minor == 0` 分支调用 `migrateCubeTopTemplate` | 已实现 |
| `cube_top` 规则 | 改写 parent 并补 `bottom`（见 §6） | 已实现（单测 `ModernFormat101UpgradeTest`） |
| 包自带 `cube_top` 时 | 整体保持原样，不改写 parent | 已定（与 89.0 一致） |
| 格式目录 | `PackFormatHistory.FORMATS` 含 `101` | 已登记 |
| 转换上限 | `LAST_CLIENT_TARGET = PackFormat.of(97, 1)`（`PackFormatHistory.java:15`） | 高于 97.1 的目标被 `route` 拒绝（`:48`）；这是整体支持面上限，不是 101.0 特有的缺口 |
| 着色器边界诊断 | `ShaderBoundaryDiagnostics.inspect` 只检查 85 / 96 | 101.0 没有着色器变化，无需新增 |
| 差异文档 | `docs/diff/README.md` 已有 `100.2 → 101.0` 行；`migration-gaps.md` 的 101.0 行已更新 | 已修正 |

## 6. 落地情况

### P0：`cube_top` 模板迁移（已实现）

`ModernPackUpgrades` 的 101.0 分支调用 `migrateCubeTopTemplate`（仿照 89.0 的 `migrateIndentedTemplate`）：

1. 包自带 `models/block/cube_top.json` 时整体保持原样（parent 仍能解析，作者可能改过几何/贴图，资源包叠加时其它包也可能引用它）。
2. 否则对每个 `models/**/*.json`，当 `parent` 为 `block/cube_top`（含 `minecraft:` 前缀）时：
   - `parent` 改为 `minecraft:block/cube_bottom_top`；
   - `textures.bottom` 缺失时补 `#side`（本文件已有 `side` 字面量时直接复制其值，避免多跳解析；没有 `textures` 的模型会新建它）；
   - `bottom` 已存在且与 `side` 不等时保留作者的值并告警：`cube_top` 曾忽略 `bottom`，新模板会显示它。
3. 贴图与几何：两者都继承 `block/cube`，不需要改动任何贴图或元素。
4. `ModernFormat101UpgradeTest`（5 个用例）：parent 改写与 `bottom` 补齐（含无前缀 parent、无 `textures` 的模型）、包自带时保持、`bottom` 冲突告警、只在 101 节点生效、无引用时安静。

### P1：无

（本节点没有其它需要迁移的资源变化；着色器与注册表重构没有格式契约变化。）

### P2：文档（已完成）

本文档、`docs/diff/README.md` 的 `100.2 → 101.0` 索引行，以及 `docs/research/migration-gaps.md` 的 101.0 行。

## 7. 观察项

1. **官方说明与 JAR 证据不一致**：06.md 对 101.0 只写「仅提升格式号」，但 JAR 删除了 `cube_top.json`；`docs/research/modern-pack-formats.md:220` 的 S6 记录已指出这一点。雪砖与语言改动则与「无资源包相关条目」的说法不冲突（都属于「增」）。
2. **100.1 时已经埋下伏笔**：`format-100.0-to-100.1/README.md` 的观察项 2 写明「`cube_top` 已无原版消费者，但文件仍在；按红线 14 不为未来版本预判，如果将来原版删除该模板，再由那个节点处理」——101.0 就是那个节点。
3. **注册表化不改变 JSON 类型名**：字符串字面量多重集差分里只有内部管线名（`pipeline/gui_textured` 等）、注册表键名与 `cube_top` 变化；`single`/`directory`/`filter`/`unstitch`/`paletted_permutations` 等仍以相同名字注册。
4. **数据包 data 侧的变化不在本模组范围**（只转换资源包）。
5. **`LAST_CLIENT_TARGET = 97.1` 使 101.0 规则当前不可达**：测试需要像 100.0 那样直接构造 `UpgradeWorkspace` 并调用 `ModernPackUpgrades.apply(PackFormat.of(101, 0), workspace)`。
