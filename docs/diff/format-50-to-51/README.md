# Format 50 → 51 源码级变更分析（25w05a → 25w06a）

> 依据 `refer/diff/50-51.patch`：30 文件 = 29 修改 + 1 新增（`ColdChickenModel.java`）、0 删除，62 hunk，+526/−353。
> 版本锚点：`ReportEnvironment.java` 补丁 :820-821 「25w05a」→「25w06a」。
> 快照比对：25w05a 客户端 JAR sha1 `5bc08371cd4da86bcd5afd12bea91c890a3c63bb`（28,652,475 B，`{resource 50, data 65}`，world 4310）→ 25w06a sha1 `fa74b7a5065b02c94955fbd2690a3a6000c9a3dc`（28,696,840 B，`{resource 51, data 66}`，world 4313）。format 51 首发于 25w06a（25w05a 仍是 50）。

## 核心结论

1. **鸡纹理由 1 张拆成 3 张**：`textures/entity/chicken.png` 被删除，改为 `textures/entity/chicken/{temperate,cold,warm}_chicken.png`。旧图与新 temperate 图逐像素完全相同（64×32，0 像素差异）⇒ 旧图应**挪**到 temperate 路径；cold/warm 是新变体（**增**，红线 12 不创建）。
2. **后处理顶点着色器的 `Position` 语义从像素坐标改成 [0,1] 单位四边形**：`PostPass`（补丁 :1142）与 `LightTexture`（:1110）改用 `RenderSystem.getQuadVertices()`，原版 6 个 `shaders/post/*.vsh` 全部同步改写（`Position.xy * OutSize`、`texCoord = Position.xy`）。旧覆写仍能编译，但会把整图压进左下角 ⇒ **改**；只有精确匹配旧表达式才可安全改写，其余只能告警。
3. **世界边框改用新核心程序 `rendertype_world_border`**（补丁 :866、:1156、:1179-1206、:1248 起）：新 `json/vsh/fsh` 三件套 + `RenderType.worldBorder()` 单例 + VBO 缓存。原 `position_tex` 仍被 `CubeMap` 使用，没有退役文件 ⇒ **增**，无需迁移。
4. 其余是新增内容与引擎内部重构：仙人掌花/干草/蓝棕蛋的 blockstate、模型、贴图与 15 个语言键；`wildflowers.png` 原版美术更新（路径不变）；`Inventory.selected`→`getSelectedSlot()`、调试 3D 准星、Tracy、`VertexBuffer` 化等纯 Java 改动。
5. 项目已实现 `case 51`：`moveTexturePairs` 把鸡纹理挪到 temperate、`Shader51Upgrades` 精确改写旧后处理 .vsh 并对其余告警；「增/内部重构」仍由 pass-through 覆盖。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，30 个文件按目录互斥分组：

| 分组 | 数量 | 文件 |
|---|---|---|
| `renderer/`（含 `entity/`、`item/`） | 15 | CloudRenderer、CompiledShaderProgram、CoreShaders、CubeMap、GameRenderer、ItemBlockRenderTypes、LevelRenderer、LightTexture、PostPass、RenderStateShard、RenderType、WorldBorderRenderer、entity/ChickenRenderer、entity/state/ChickenRenderState、item/properties/conditional/IsSelected |
| `model/` | 4 | ChickenModel、ColdChickenModel（新增）、geom/LayerDefinitions、geom/ModelLayers |
| `gui/` | 3 | Gui、components/DebugScreenOverlay、screens/inventory/BookEditScreen |
| `data/models/` | 2 | BlockModelGenerators、ItemModelGenerators |
| `multiplayer/` | 2 | ClientPacketListener、MultiPlayerGameMode |
| 根与 `main/` | 4 | Minecraft、MouseHandler、main/Main、multiplayer/chat/report/ReportEnvironment |

合计 15+4+3+2+2+4 = 30。

### 1.1 快照与资产差分

用两个官方客户端 JAR 逐文件比对 `assets/**`（sha1）：

- 条目 9459 → 9485：**新增 27 / 删除 1 / 变更 9**。
- 新增 27：3 个 blockstate（cactus_flower、short_dry_grass、tall_dry_grass）+ 5 个 `items/*.json` + 3 个 block 模型 + 5 个 item 模型 + 3 张 block 贴图 + 3 张鸡实体贴图 + 2 张蛋贴图 + `shaders/core/rendertype_world_border.{json,vsh,fsh}`。
- 删除 1：`textures/entity/chicken.png`。
- 变更 9：`lang/en_us.json`、`lang/deprecated.json`、6 个 `shaders/post/*.vsh`、`textures/item/wildflowers.png`。
- 语言：en_us 7119 → 7134 键（+15 / −0 / 改值 0）；deprecated.json 的 `removed` 244 → 245、`renamed` 40 → 42。新增键全是新内容（干草、仙人掌花、蓝棕蛋、鞍修饰符等），没有删键或改值。

## 2 变更分类与红线 12–14 判定

### 2.1 鸡纹理 1 → 3（挪 + 增）

- 旧：`textures/entity/chicken.png`，25w05a 由 `ChickenRenderer.CHICKEN_LOCATION` 引用（补丁 :1493 删除、:1525 删除返回值）。
- 新：`textures/entity/chicken/{temperate,cold,warm}_chicken.png`，由数据驱动的 `ChickenVariant.ModelAndTexture.asset().texturePath()` 选取；变体定义在数据包 `data/minecraft/chicken_variant/{temperate,cold,warm}.json`，默认是 temperate。
- 逐像素（PIL，RGBA）：旧图 vs temperate **完全相同**（64×32，0 像素差异）；vs cold 664 像素不同、vs warm 496 像素不同。
- 25w06a 的 class/json 常量池里已经 0 处引用旧路径（25w05a 只在 `gvi.class` 即 ChickenRenderer）。
- 判定：旧图**挪**到 `textures/entity/chicken/temperate_chicken.png`（目标已存在则删旧图，红线 13「挪」）；cold/warm 是新变体，属**增**，不创建。详见 [chicken-variant-textures.md](chicken-variant-textures.md)。

### 2.2 后处理顶点着色器 `Position` 语义（改）

- 引擎侧：`PostPass` 与 `LightTexture` 不再自己构造像素坐标四边形，改用共享的单位四边形 `RenderSystem.getQuadVertices()`。
- 资源侧：6 个 `shaders/post/*.vsh` 全部修改，模式统一：
  - `ProjMat * vec4(Position.xy, 0.0, 1.0)` → `ProjMat * vec4(Position.xy * OutSize, 0.0, 1.0)`
  - `texCoord = Position.xy / OutSize` → `texCoord = Position.xy`
- 影响：旧覆写仍能编译，但 `gl_Position` 只覆盖左下角 1 像素区域、`texCoord` 被缩小 `OutSize` 倍 ⇒ 整图压进左下角。不是加载失败，是静默错误。
- 判定：**改**。只在这两个旧表达式同时存在时精确改写；其它 `Position` 用法无法推断意图，只能告警。详见 [post-shader-position-space.md](post-shader-position-space.md)。

### 2.3 世界边框新核心程序（增）

- 新增 `shaders/core/rendertype_world_border.{json,vsh,fsh}`（POSITION_TEX，uniform 含 `TextureMat`、`ModelOffset`），注册 `CoreShaders.RENDERTYPE_WORLD_BORDER`，`RenderType.worldBorder()` 从两个 `createWorldBorder(boolean)` 变体合并成单例。
- 旧世界边框用 `position_tex`；该程序在 25w06a 仍被 `CubeMap` 使用（CubeMap 从 `POSITION_TEX_COLOR` 改为 `POSITION_TEX`），没有文件退役。
- 判定：**增**，红线 12 不创建；旧包覆写 `position_tex` 不再影响世界边框，但这不是被承诺的契约，无需迁移。

### 2.4 新方块/物品/贴图与语言键（增）

仙人掌花、矮干草、高干草、蓝蛋、棕蛋的 blockstate、`items/*.json`、模型、贴图，以及 3 种鸡变体贴图与 15 个语言键：全部是新版本新增内容，旧包里不存在，**不猜测、不补齐**（红线 12），交由原版兜底。

### 2.5 零迁移项

| 变化 | 原因 |
|---|---|
| `textures/item/wildflowers.png` 内容变化 | 路径不变，旧包覆写仍生效；原版美术更新不需要迁移 |
| `lang/en_us.json` 新增键、`deprecated.json` 记录 | 原版语言数据，旧包没有对应键 |
| `Inventory.selected`→`getSelectedSlot()/setSelectedSlot()`、`getSelected()`→`getSelectedItem()` | 纯 Java API 重构，不涉及资源路径或字段 |
| 调试 3D 准星、Tracy、`BufferUploader` 移除、`VertexBuffer` 化、CubeMap/LightTexture/PostPass 重构 | 引擎内部渲染实现 |
| `ChickenModel` 拆出 `createBaseChickenModel()`、`ColdChickenModel`、`ModelLayers.COLD_CHICKEN*` | 实体模型代码；对应贴图见 2.1 |

## 3 子文档索引

| 文档 | 内容 |
|---|---|
| [chicken-variant-textures.md](chicken-variant-textures.md) | 鸡纹理 1→3 的证据、消费链、迁移判定与命名 |
| [post-shader-position-space.md](post-shader-position-space.md) | 后处理 `Position` 语义变化、6 个 .vsh 的逐行差异、迁移边界 |

## 4 迁移实现对比

项目 `PackFormatHistory.FORMATS` 已含 51；`IntermediatePackUpgrades.apply` 的 `case 51` 先 `moveTexturePairs(..., true)` 再 `Shader51Upgrades.apply(workspace)`。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| 鸡纹理 `chicken.png`→`chicken/temperate_chicken.png` | 挪 | 能（逐像素相同） | 已实现（`moveTexturePairs`：目标空闲则挪，已存在则删旧图并告警） |
| `shaders/post/*.vsh` 的 `Position` 语义 | 改 | 部分（精确表达式可改，其余告警） | 已实现（`Shader51Upgrades`：两条旧表达式同时存在才改写，否则告警保留） |
| `rendertype_world_border` 新程序 | 增 | 不需要 | 无需迁移（pass-through 即完整） |
| 新方块/物品/贴图/语言键 | 增 | 不需要 | 无需迁移（红线 12） |
| `wildflowers.png`、语言值、Java 重构 | 零路径变化 | 不需要 | 无需迁移 |

### 4.1 结论

- 对「增」与「内部重构」：pass-through 即完整。
- 两条真正的资源包语义变化（鸡纹理挪动、后处理顶点着色器语义）已实现；测试 `IntermediateFormat51UpgradeTest` 覆盖 8 个用例（挪动、目标冲突、自定义命名空间、精确改写、部分旧写法告警、已迁移不动、core 不动）。
- 注意 `docs/research/migration-gaps.md:80` 此前把鸡纹理目标写成 `entity/chicken/chicken_temperate.png`，实际路径是 `textures/entity/chicken/temperate_chicken.png`（本文档更正）。

## 5 观察项

1. 后处理 `Position` 语义变化**不会导致加载失败**，所以不能用「无消费者即删」判据处置；要么精确改写，要么告警留原文件（旧文件仍然被消费，只是结果错误）。
2. `OutSize` 是后处理链的 standard uniform；只有当旧文件本来就用 `/ OutSize` 时，改写出的 `* OutSize` 才保证有声明、不会编译失败。
3. 世界边框的 `ModelOffset` uniform 与 `RenderSystem.setModelOffset` 是引擎配套变化；自定义核心程序如果声明了同名 uniform，会开始收到该值（新契约，不是退役）。
4. 鸡变体的 `ChickenRenderer` 在 `variant == null` 时使用 `MissingTextureAtlasSprite`；warm 变体复用普通模型，只有 cold 有独立 `ColdChickenModel`。
