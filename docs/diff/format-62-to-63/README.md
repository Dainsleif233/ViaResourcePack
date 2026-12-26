# Format 62 → 63 源码级变更分析（25w21a → 1.21.6-pre1）

> 依据 `refer/diff/62-63.patch`：86 文件 = 73 修改 + 7 新增 + 6 删除，+1648/−887，全部位于 `net/minecraft/client/**`。
> 版本锚点：`ReportEnvironment.java` 补丁 :2869-2877「25w21a」→「1.21.6-pre1」。
> 快照比对：25w21a 客户端 JAR sha1 `cc1841deb726892f1e1be6fd59f870eba4ba5761`（29,493,022 B，`{resource 62, data 78}`，world 4429）→ 1.21.6-pre1 sha1 `d4eb1d0c95d32b74b5c0341453249e09806c544e`（29,508,341 B，`{resource 63, data 79}`，world 4430）。

## 核心结论

1. **真正影响资源包契约的变更只有两处**：
   - `core/rendertype_clouds.vsh` **回退**：63 把 61 引入的「每面 6 顶点 + `gl_VertexID`」改回「每面 4 顶点 + 索引绘制」，`CloudRenderer` 恢复 QUADS 顺序索引缓冲并删除 `CLOUDS_DEPTH_ONLY` 管线；
   - `items/player_head.json` 的 special 模型类型由 `{"type":"head","kind":"player"}` 改为 `{"type":"player_head"}`，玩家头从 `SkullSpecialRenderer` 拆成新的 `PlayerHeadSpecialRenderer`。
2. 资产差分：条目 9728 → 9728，**新增 0 / 删除 0 / 变更 4**（上述两个文件 + `lang/en_us.json` + `models/block/lectern.json`）。
3. `lang` +6 键、lectern 模型新增 `display.gui`、`items/*.json` 新增可选字段 `oversized_in_gui` 都是「增」→ 红线 12 不补齐。
4. 其余 Java 变化（GuiRenderer/PIP 物品渲染、对话框框架、区块渲染分层、`SpecialModelRenderer.getExtents`、`ModelPart.getExtentsForGui`、`SkinManager` 重载等）不改变资源包路径、字段或图像契约。
5. **当前实现没有 `case 63`**，且 `migration-gaps` 的 63 行原判「无需迁移」只证明了旧 JSON 仍可解码，没有覆盖渲染语义，也漏掉了云着色器回退 ⇒ 不完善，方案见 §5。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，86 个文件按目录互斥分组（含新增/删除）：

| 分组 | 数量 | +/− | 内容 |
|---|---|---|---|
| `gui/` | 38 | +933/−567 | 对话框框架重构（`dialog/` 20 个文件：删除 `submit/` 处理器与 `package-info`、`Simple/MultiActionInputForm` 两个 screen 改为通用 `DialogControlSet`/`InputFormControlSet`，新增 `WaitingForResponseScreen`）、物品 PIP 渲染（`GuiRenderer`、新增 `OversizedItemRenderer`/`OversizedItemRenderState`、`PictureInPictureRenderer`、`GuiItemRenderState`）、`Font`/`MultiLineLabel`/`MultiLineTextWidget`、`ConfirmScreen`/`PauseScreen`/`Screen`、`BookViewScreen`/`LecternScreen`、`AbstractWidget` |
| `renderer/` | 34 | +619/−280 | `CloudRenderer`（恢复索引绘制）、`RenderPipelines`（删 `CLOUDS_DEPTH_ONLY`）、`LevelRenderer` + `chunk/`（新增 `ChunkSectionLayerGroup`/`ChunkSectionsToRender`，改 `SectionRenderDispatcher`）、物品特殊渲染器（新增 `PlayerHeadSpecialRenderer`，`SkullSpecialRenderer` 改为无数据，`SpecialModelRenderer.getExtents`，各 `special/` 与 `blockentity/` 渲染器补 extents）、`item/`（`ClientItem` 增 `oversized_in_gui`、`ItemModelResolver`、`ItemStackRenderState` 缓存包围盒、`SpecialModelWrapper`）、`RenderType`（scissor）、`WorldBorderRenderer`、`SkullBlockRenderer` |
| 根（`client/`） | 3 | +34/−13 | `ClientBootstrap`、`Minecraft`、`Options` |
| `multiplayer/` | 5 | +30/−21 | `ClientCommonPacketListenerImpl`（对话框状态）、`ClientConfigurationPacketListenerImpl`、`ClientLevel`、`ClientPacketListener`、`chat/report/ReportEnvironment`（版本锚点） |
| `model/` | 2 | +15/−1 | `SnifferModel`、`geom/ModelPart`（`getExtentsForGui`） |
| `data/` | 1 | +9/−2 | `models/BlockModelGenerators`（数据生成，含 lectern 的 gui display） |
| `resources/` | 1 | +6/−1 | `SkinManager`（`getInsecureSkin` 重载） |
| `player/` | 2 | +2/−2 | `AbstractClientPlayer`、`LocalPlayer` |

合计 38+34+3+5+2+1+1+2 = 86，+1648/−887。

### 1.1 快照与资产差分

用两个官方客户端 JAR 对 `assets/**` 逐条目 sha1 比对：

- 条目 9728 → 9728：**新增 0 / 删除 0 / 变更 4**。

| 资源 | 字节 | 变化 |
|---|---|---|
| `items/player_head.json` | 174 → 157 | special 模型 `head`+`kind:"player"` → `player_head` |
| `models/block/lectern.json` | 2316 → 2464 | 新增 `display.gui`（`rotation [30,225,0]`、`scale 0.6`） |
| `lang/en_us.json` | 467203 → 467525 | 键 7380 → 7386（+6/−0） |
| `shaders/core/rendertype_clouds.vsh` | 2612 → 2385 | 顶点表 36 → 24，索引回退 |

- 新增的 6 个 lang 键：`commands.datapack.create.invalid_full_name`、`gui.waitingForResponse.title`、`gui.waitingForResponse.button.inactive`、`key.quickActions`、`menu.quick_actions`、`menu.quick_actions.title`。
- lectern 的 `display.gui` 是原版给 GUI 内方块模型补的展示参数；作者覆写该模型时若自带 `display` 会整体覆盖，无需迁移。
- 其余 `data/**` 与 `.class` 变化不在资源包范围。

### 1.2 云着色器回退

见 [shader-clouds-revert.md](shader-clouds-revert.md)。摘要：62 的 `rendertype_clouds.vsh` 与 61 逐字节相同（都是 6 顶点形式）；63 改回 4 顶点形式，同时 `CloudRenderer` 从 `draw(0, 6 * quadCount)` 恢复为「QUADS 顺序索引缓冲 + `drawIndexed(0, 0, 6 * quadCount, 1)`」，并删掉 `RenderPipelines.CLOUDS_DEPTH_ONLY` 与深度预通道。61 的迁移产物因此在 63 不再是当前契约。

### 1.3 玩家头特殊模型拆分

见 [player-head-special-model.md](player-head-special-model.md)。摘要：`ID_MAPPER` 保留 `head` 并新增 `player_head`；`PLAYER_HEAD`/`PLAYER_WALL_HEAD` 改绑 `PlayerHeadSpecialRenderer`；`SkullSpecialRenderer` 变成 `NoDataSpecialModelRenderer`，在 bake 时固定 `RenderType`；玩家皮肤改由 `PlayerHeadSpecialRenderer.extractArgument` 按 `profile` 逐物品解析并缓存；`ItemModelResolver.fixupSkullProfile` 的异步补全被删除。

## 2 变更分类与红线 12–14 判定

| 变化 | 类 | 红线判定 | 需要迁移 |
|---|---|---|---|
| `rendertype_clouds.vsh` 回退（+ `CloudRenderer` 索引绘制） | 改（回归） | 旧包在 61 已被改写成 6 顶点形式，63 的合法契约又是 4 顶点形式，属于「旧包既有内容在新版的定义方式变了」 | 是（§5.1） |
| `items/player_head.json` 的 special 类型 | 改 | 同上：旧的 `head`+`kind:player` 仍然可解析，但不再读取玩家皮肤 | 是（§5.2） |
| `lang/en_us.json` +6 键 | 增 | 新版本新加内容，不猜测不补齐 | 否（红线 12） |
| lectern 模型 `display.gui` | 增 | 同上 | 否 |
| `items/*.json` 的 `oversized_in_gui` | 增（可选，默认 `false`） | 同上 | 否 |
| 其余 Java 重构 | 内部 | 无资源路径/字段变化 | 否 |

## 3 子文档索引

- [shader-clouds-revert.md](shader-clouds-revert.md)：62/63 的着色器与绘制调用对照、失效模式、可精确改写的条件。
- [player-head-special-model.md](player-head-special-model.md)：special 类型拆分、渲染器行为差异、JSON 迁移口径。

## 4 迁移实现对比

`PackFormatHistory.FORMATS` 含 63；`ResourcePackUpgrader.java:54-58` 把 major < 65 的节点交给 `IntermediatePackUpgrades`；`case 63` 调用 `Shader63Upgrades.apply` 与 `ItemModel63Upgrades.apply`（见 §5）。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| 云着色器回退 | 改 | 能（61 迁移的精确逆变换） | 已实现（`Shader63Upgrades`） |
| `player_head` special 类型 | 改 | 能（JSON 字段改写） | 已实现（`ItemModel63Upgrades`） |
| lang / lectern / `oversized_in_gui` | 增 | 不需要 | 无需迁移 |

其他相关代码：

- `Shader61Upgrades.java:113` 的 `migrateClouds` 会在进入 61 时把 4 顶点形式改写成 6 顶点形式（`CLOUD_INDEX`/`CLOUD_ARRAY`/`CLOUD_VERTEX` 精确匹配），63 没有反向步骤。
- `modern/SpecialItemTransforms.java:115` 的 `player_head` 分支只服务于 83.0 的 `transformation` 补全，与 63 的类型拆分无关。
- `src/test/java` 下没有 63 的测试。

### 4.1 结论

- **云着色器**：经过 61 的包在 63 仍是 6 顶点形式。63 的索引缓冲模式是内部实现细节；若每个 quad 的索引值恰好是 0..3 的循环，6 顶点形式可能仍画出同一个平面四边形，但内侧面的翻转量是 `5 - quadVertex` 而不是 `3 - quadVertex`，选到的是另一条对角线；索引模式一旦不同就整体错位。这不是可以依赖的兼容性。
- **玩家头**：旧 JSON 仍能被 `head` codec 解码，但 `SkullSpecialRenderer` 现在是无数据渲染器，`RenderType` 在 bake 时固定，玩家皮肤已移到 `PlayerHeadSpecialRenderer`。因此覆写了 `items/player_head.json` 的包会得到默认/错误皮肤的玩家头，而不是 `profile` 对应的皮肤。
- `migration-gaps` 的 63 行写「无需迁移」，依据是「codec 保留 ⇒ 原语义解码」，这只证明了可解析，没有证明渲染等价，也漏掉了云着色器。
- 已按 §5 实现：`case 63` → `Shader63Upgrades` + `ItemModel63Upgrades`，测试 `IntermediateFormat63UpgradeTest`（8 例全过）。`migration-gaps` 的 63 行已同步改为已实现。

## 5 完善方案（已实现）

按优先级（P0 必做，P1 建议，P2 可选）。红线 12–14 下只处理「旧包既有内容」的定义变更，不碰新内容。

实现状态：`Shader63Upgrades` 与 `ItemModel63Upgrades` 已落在 `case 63`，以下条目保留当时的计划原文，偏差以代码为准：没有插入 63 原版 index 行后的空行（纯排版）；云测试用 60 形式经 61、63 两个节点往返，而不是与 `c_1.21.6-pre1` 逐行比对。

### 5.1 P0：`Shader63Upgrades` 把云着色器恢复为 63 形式

- 新建 `core/src/main/java/top/syshub/viarp/convert/intermediate/Shader63Upgrades.java`，在 `IntermediatePackUpgrades` 的 `case 63:` 调用。
- 只扫描 `assets/minecraft/shaders/core/rendertype_clouds.vsh`（与 61 一致：自定义命名空间没有装载入口）。
- 匹配（LF 归一化后逐行）：
  - 恰好一行 `int quadVertex = gl_VertexID % 6;`、一行 `int index = (gl_VertexID / 6) * 3;`；
  - 恰好一次 `vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)]`；
  - `const vec3[] vertices = vec3[](` 块内恰好 36 个 `vec3(...)` 条目，且每 6 个一组满足 `e[3] == e[2]`、`e[5] == e[0]`（即 61 展开的 `[v0,v1,v2,v2,v3,v0]`）。
- 改写：
  1. 每组 6 个删掉第 4、6 个（下标 3、5），36 → 24；
  2. `% 6` → `% 4`，`/ 6` → `/ 4`；
  3. `direction * 6` → `direction * 4`，`5 - quadVertex` → `3 - quadVertex`；
  4. ~~在 index 行后补一个空行~~（纯排版，未做）。
- 已是 63 形式（`% 4` 且 `direction * 4` 且 24 项）→ 不动；其他情况 → 告警保留。
- 告警文案建议：`format 63 draws clouds with 4 indexed vertices per face again; restored the vertex table from the format 61 expansion`。
- 测试 `IntermediateFormat63UpgradeTest`：60 形式经 61、63 两个节点往返后顶点表与原文一致；已适配的 63 形式不动；半匹配告警。

### 5.2 P1：`items/player_head.json` 的 special 类型

- 扫描 `assets/*/items/*.json`（至少 `assets/minecraft/items/player_head.json`），在 special 模型对象里找 `"type": "minecraft:head"` 且 `"kind": "player"` 的叶子。
- 改写为 `"type": "minecraft:player_head"` 并删除 `kind` 字段；`kind` 为其他值（skeleton、wither_skeleton…）的 `head` 保持原样。
- **带 `texture`/`texture_override` 的玩家头不要改**：`head` codec 仍支持自定义贴图，改写成 `player_head` 会丢掉它；只告警说明取舍。
- 用项目自带 `Json`/`JsonAccess` 解析改写（格式化会被规范化，资源包不关心排版）；解析失败 → 告警保留。
- 范围：所有命名空间都改（special 类型 id 是全局解析的，与 46 的属性 id 同理）；只改恰好 `type`+`kind` 两个字段的节点，带 `texture`/`animation` 的只告警。
- 测试：旧 `player_head.json` → 新形式；新形式不动；`head`+`kind:"skeleton"` 不动；带 texture 的玩家头只告警；坏 JSON 告警。

### 5.3 P2：登记与文档

- 本目录三份文档；`docs/diff/README.md` 加 `62 → 63` 行；`docs/research/migration-gaps.md` 修正 63 行。
- 提交信息：`feat(convert): 格式 63 回退云顶点表并迁移玩家头模型`。

### 5.4 验证

- 已验证：`./gradlew test checkArchitecture` 全部通过（checkArchitecture 扫描 143 个 class 文件，PASSED）。
