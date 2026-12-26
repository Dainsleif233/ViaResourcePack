# Format 83.0 → 84.0 源码级变更分析（26.1-snapshot-11 → 26.1-pre-1）

> 补丁：`refer/diff/83.0-84.0.patch`（18,630 行、316 文件、973 hunk、+4694/−4510，全部位于 `net/minecraft/client/`）
> 版本锚点：客户端 JAR 内 `version.json`（84.0 = `26.1-pre-1 → 26.1.2`；本补丁没有 ReportEnvironment 版本串）
> 快照：`26.1-snapshot-11`（83.0）→ `26.1-pre-1`（84.0），见 §1.1
> 资产比对：`assets/` 10,465 → 10,463 条目（新增 0 / 删除 2 / 变更 37）

## 核心结论

1. **唯一需要迁移的变化是着色器删除**：84.0 去掉 `core/rendertype_translucent_moving_block` 的 `.vsh`/`.fsh`，
   移动方块半透明渲染改用 `core/block` 管线。旧包覆写这两个文件（含伴随 `.mcmeta`）在 84.0 没有消费者，
   属于红线 13 的「删」。
2. `minecraft:end_cube` 是 84.0 新增的特殊物品模型类型（`effect`：`portal`/`gateway`），属于红线 12 的「增」，
   不猜测、不补齐。
3. 其余资产变化都是原版自身的数据/美术调整，没有迁移语义：铜傀儡雕像物品模型把 `transformation` 从
   `special` 叶子移到上层 `select`（Codec 两端都仍接受该字段，旧包无需改）、28 张幼年狼/僵尸猪灵贴图重绘、
   `en_us` 新增 1 个键。全景图在官方日志里提到，但本边界的资产比对中没有变化（路径不变，旧包覆写照常生效）。
4. 316 个 Java 文件的改动是内部重构（GUI 提取器拆分、流体渲染器重写、物品渲染器搬家、模型四元组表示调整等），
   **整个补丁只有 1 处 Codec 字段变化**（`end_cube` 的 `effect`），没有资源包 JSON schema 的增删。
5. 迁移已实现：`ModernPackUpgrades.apply` 的 84.0 分支调用 `Shader84Upgrades`，删除 `assets/minecraft/` 下
   无消费者的 `rendertype_translucent_moving_block` 阶段（与作者自己的 `core/block` 阶段逐字节相同时保持安静），
   自定义命名空间不动；包内 JSON 仍引用该 id 时保留文件并告警。

## 1 版本跃迁与文件分组

83.0 最后出现在 `26.1-snapshot-11`，84.0 从 `26.1-pre-1` 开始并一直适用到 `26.1.2`。补丁按客户端源码分类：

| 分组 | 文件数 | 说明 |
|------|--------|------|
| `gui/screens`、`gui/components` | 101 + 58 | `GuiGraphics` 拆成 `GuiGraphics` + `GuiGraphicsExtractor`，屏幕的 `render*` 改名为 `extract*` |
| `renderer/entity`、`renderer/special` | 27 + 19 | 实体/特殊模型渲染器改用新的提交接口（去掉 `ItemDisplayContext`），箱子资源结构重做 |
| `renderer/block`、`renderer/blockentity` | 18 + 19 | 流体渲染器重写（`FluidRenderer`/`FluidModel`/`FluidStateModelSet`），`BlockRenderDispatcher` 删除 |
| `resources/model` | 9 | 模型烘焙几何表示：`BakedQuad.SpriteInfo` → `MaterialInfo`，`QuadCollection` 缓存材质标志 |
| `renderer/feature` | 6 | `ItemRenderer` 并入 `ItemFeatureRenderer` |
| `gui/font`、`gui/spectator`、`gui/contextualbar`、`gui/render` | 5 + 5 + 4 + 4 | 字体 API 改用 `Matrix4fc`，其余是 GUI 提取器适配 |
| `data/models` | 2 | 数据生成器：`transformation` 上移到 `select` |
| 其余 | 各 1–2 | `Minecraft`、`Camera`、`KeyboardHandler`、`MouseHandler`、`OptionInstance`、`ClientClockManager`、`IntegratedServer` 等 |

新增 9 个文件：`GuiGraphicsExtractor`、`PlayerFaceExtractor`、`HasDifficultyReaction`、`MultiblockChestResources`、
`FluidModel`、`FluidRenderer`、`FluidStateModelSet`、`ConduitRenderState`、`EndCubeSpecialRenderer`。
删除 6 个：`GuiGraphics`、`PlayerFaceRenderer`、`BlockRenderDispatcher`、`LiquidBlockRenderer`、
`CondiutRenderState`（拼写错误，改为 `ConduitRenderState`）、`ItemRenderer`。

### 1.1 快照与资产差分

| 项 | 26.1-snapshot-11（83.0） | 26.1-pre-1（84.0） |
|----|--------------------------|--------------------|
| `version.json` pack | resource 83.0 / data 100.0 | resource 84.0 / data 101.0 |
| world / protocol | 4779 / 1073742121 | 4780 / 1073742122 |
| build_time | 2026-03-03T13:00:30+00:00 | 2026-03-10T12:59:16+00:00 |
| 客户端 JAR SHA-1 | `632526298395b8483b608e9488d4787bfed9e3f6`（38,064,482 B） | `a623b4ac667739eb36956494a3e7ce98ff4da095`（38,110,700 B） |

解包后逐文件 SHA-1 比对（`build/stage/vrp84/x/`，报告 `build/stage/vrp84/assets-diff.json`）：
`assets/` 条目 10,465 → 10,463，新增 0 / 删除 2 / 变更 37，全部在 `assets/minecraft`，其他命名空间 0。

- 删除 2：`shaders/core/rendertype_translucent_moving_block.fsh`、`shaders/core/rendertype_translucent_moving_block.vsh`。
- 变更 37：`items/copper_golem_statue.json` 等 8 个铜傀儡雕像物品定义、`lang/en_us.json`、28 张幼年实体贴图
  （`entity/wolf/*_baby.png` 26 张、`entity/piglin/zombified_piglin_baby.png`、`entity/wolf/wolf_*_baby.png` 其余变体）。

官方更新日志 [05.md](../../research/resource-pack-versions/05.md) 对 84.0 的记载：
`minecraft:end_cube` 特殊模型类型、主菜单全景图更新、移除着色器 `core/rendertype_translucent_moving_block`。

## 2 变更分类与红线 12–15 判定

### 2.1 A 类：需要迁移（着色器删除）

- 证据：`refer/diff/83.0-84.0.patch:13341-13343` 删掉 `pipeline/translucent_moving_block` 的
  `withVertexShader("core/rendertype_translucent_moving_block")` 与对应片段着色器；
  `:17228-17237` 把 `translucent_moving_block` 的 RenderType 改为 `createMovingBlockSetup(RenderPipelines.TRANSLUCENT_BLOCK, true)`。
- 资产：两个快照的 `assets/` 里都没有任何 JSON 引用 `translucent_moving_block`，它只被 Java 管线引用。
- 旧包后果：覆写的 `.vsh`/`.fsh` 没有消费者，成为影子文件（不会报错，但也不生效）。
  由于原版核心着色器已不存在，包内 `post_effect`/`core` JSON 若仍引用该 id 本身就必然加载失败。
- 红线判定：「删」——无消费者的资源（含伴随 `.mcmeta`）删除，避免冲突/遮蔽。只处理原版命名空间。

### 2.2 B 类：新版本新增内容（红线 12，不处理）

- `EndCubeSpecialRenderer`（新增文件，75 行）：`Type` 枚举（`portal`/`gateway`）用
  `StringRepresentable.fromEnum`，`Unbaked` 的 `MapCodec` 只有必填字段 `effect`
  （`refer/diff/83.0-84.0.patch:17673`），在 `SpecialModelRenderers.ID_MAPPER` 注册为 `end_cube`
  （`:17871`）；内置方块模型在 `:13799-13801` 用它渲染末地传送门（`PORTAL`，带
  `TheEndPortalRenderer.TRANSFORMATION`）与末地折跃门（`GATEWAY`）。
- 这是新类型，旧包不可能已有作者内容，不迁移、不补齐。

### 2.3 C 类：原版数据与美术（无迁移语义）

- 铜傀儡雕像物品定义（8 个 `items/*_copper_golem_statue.json`）：`transformation` 从 `fallback` 的
  `special` 叶子移到外层 `select`（数据生成器 `refer/diff/83.0-84.0.patch:286-290`，`ItemModelUtils` 新增
  `select(Transformation, ...)` 重载 `:343-349`、`:383-388`）。全补丁唯一的 Codec 变化是 `end_cube` 的
  `effect`，`special` 与 `select` 两处仍接受 `transformation`，旧包（83.0 写法）继续有效，不需要迁移。
- 28 张幼年狼/僵尸猪灵贴图重绘：尺寸不变，只是美术更新；旧包覆写仍按相同路径/UV 采样。
- `lang/en_us.json`：7,880 → 7,881 键，只新增 `commands.time.rate`，没有删除或改值。

### 2.4 D 类：Java 内部重构（不涉及资源包数据）

见 [java-and-gui-refactors.md](java-and-gui-refactors.md)。要点：`GuiGraphics` 拆分、流体渲染器重写、
`ItemRenderer` 并入 `ItemFeatureRenderer`、箱子资源改成 `MultiblockChestResources` 结构、
`BakedQuad` 材质信息合并。没有加载器 JSON 结构变化。

## 3 子文档索引

| 子文档 | 内容 |
|--------|------|
| [shaders-and-render-pipelines.md](shaders-and-render-pipelines.md) | 84.0 删掉的着色器与管线、旧包后果、迁移规则、测试 |
| [item-models-and-special-renderers.md](item-models-and-special-renderers.md) | `end_cube` 新类型、铜傀儡雕像 `transformation` 上移、箱子资源结构 |
| [java-and-gui-refactors.md](java-and-gui-refactors.md) | GUI 提取器拆分、流体/物品渲染、模型四元组、实体贴图 |

## 4 迁移实现对比与完善方案

| 变化 | 当前实现 | 结论 |
|------|----------|------|
| 删除 `core/rendertype_translucent_moving_block.{vsh,fsh}` | `ModernPackUpgrades.apply` 的 84.0 分支 → `Shader84Upgrades.apply` | **已实现**：删除无消费者阶段；与作者 `core/block` 阶段逐字节相同时静默，否则告警；引用该 id 的 JSON 保留并告警 |
| `end_cube` 新特殊模型类型 | 无处理 | 正确（红线 12） |
| 铜傀儡 `transformation` 上移、幼年贴图、`en_us` | 无处理 | 正确（无迁移语义） |
| Java 重构 | 无处理 | 正确 |

### 4.1 建议规则

1. 在 `ModernPackUpgrades.apply` 增加 `(major == 84 && minor == 0)` 分支，调用一个专门的删除器
   （可复用 `ShaderBoundaryDiagnostics` 的删除模式，或新增 `Shader84Upgrades`）：
   - 删除 `assets/minecraft/shaders/core/rendertype_translucent_moving_block.vsh` 与 `.fsh`
     （以及同名 `.mcmeta`，如存在），删除时 `warnFormat` 说明「原版移动方块半透明管线已改用 core/block」。
   - 只处理 `assets/minecraft/`；`assets/<其他命名空间>/` 一律不动。
2. 若包内 `post_effect`/`core` JSON 仍引用 `minecraft:core/rendertype_translucent_moving_block`，额外告警说明该引用在
   84.0 已无对应着色器（无法等价修复）；不猜测替代 id。
3. 不要在这个节点重复 `warnUnsupportedExtensions` 的泛化告警：能删的删掉，其余的按红线 15 保持安静。

### 4.2 实现与残留

- 实现：`core/src/main/java/top/syshub/viarp/convert/modern/Shader84Upgrades.java`（84.0 分支见
  `ModernPackUpgrades.java`），测试：`core/src/test/java/top/syshub/viarp/convert/ModernFormat84UpgradeTest.java`（7 用例）。
- `warnUnsupportedActions` 式的泛化告警（`warnUnsupportedExtensions`）仍在 84.0 执行：删除后若还留下其他自定义着色器/
  后处理或 OptiFine 等扩展资产，它继续提示「无法自动校验」，与 65.0 的做法一致；被删掉的旧阶段不会再触发它。
- [migration-gaps.md](../../research/migration-gaps.md) 第 84 行仍写「:113-117 同 65」，是共享台账里的过时记录，本任务不改动它。

### 4.3 明确不处理

- `minecraft:end_cube` 及其 `effect` 字段（增）。
- 全景图：本边界资产无变化；即使后续构建更新，路径 `textures/gui/title/background/panorama_{0..5}.png` 不变，旧包覆写仍然有效。
- 铜傀儡雕像物品定义的 `transformation` 位置、幼年实体贴图重绘、`en_us` 新键。
- 所有 Java 重构。

## 5 验证

- 资产差分：`build/stage/vrp84/assets-diff.json`（逐文件 SHA-1）。
- 补丁统计：`git apply --stat refer/diff/83.0-84.0.patch` 与逐块解析（316 文件、973 hunk）。
- Codec 变化：对整个补丁 grep `fieldOf`/`optionalFieldOf`/`Codec.`，唯一命中是 `EndCubeSpecialRenderer`（`:17673`）。
- 着色器/管线字面量：对补丁的增删行提取 `"core/..."`、`"pipeline/..."`、`"post/..."` 字面量做多重集差，
  删除集合只有 `core/rendertype_translucent_moving_block` 与 `pipeline/translucent_moving_block`，
  新增集合只有 `pipeline/translucent_block`、`pipeline/banner_pattern`。
