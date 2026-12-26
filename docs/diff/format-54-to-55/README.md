# Format 54 → 55 源码级变更分析（25w10a → 1.21.5-pre1）

> 依据 `refer/diff/54-55.patch`：30 文件 = 27 修改 + 3 新增、0 删除，90 hunk，+772/−430。
> 版本锚点：`ReportEnvironment.java` 补丁 :425-426 「25w10a」→「1.21.5-pre1」。
> 快照比对：25w10a 客户端 JAR sha1 `77fd403d0e8e091571f914891ec359db196a4252`（28,912,878 B，`{resource 54, data 70}`，world 4319，protocol 1073742062）→ 1.21.5-pre1 sha1 `8b708817d1997e46bcdd03bdf106533d05ff1bfa`（28,982,760 B，`{resource 55, data 70}`，world 4320，protocol 1073742063）。format 55 首发于 1.21.5-pre1（25w10a 仍是 54）；data 格式保持 70。

## 核心结论

1. **本节点没有任何资源包 schema、路径或资源类型变化**：补丁全部位于 `net/minecraft/client/**` 的 Java 代码，运行时资源加载器/反序列化器（`BlockModel.Deserializer`、`BlockStateModelLoader`、`ModelBakery`、`TextureAtlas`、字体/音效加载器）一个都没改。两个快照的 `assets/**` 条目数相同（各 9581），**新增 0 / 删除 0 / 变更 5**。
2. **5 个变更资产全部是原版内部调整**：`blockstates/leaf_litter.json` 的 multipart 条件收紧、`models/block/template_leaf_litter_{2,4}.json` 的几何与 UV 修正、`lang/en_us.json` 新增 1 个断线消息键、`textures/entity/cow/cold_cow.png` 美术更新。没有一个是「旧路径不再被消费」或「旧字段不再合法」。⇒ **零迁移，pass-through 即完整**（红线 12：新版本自己的修正不补齐）。
3. **leaf_litter 的变化来自原版数据生成器**：`BlockModelGenerators.createSegmentedBlock` 改为接收条件构造器，leaf litter 四个模型的条件变成 `term(SEGMENT_AMOUNT, 1)`/`(2,3)`/`(3)`/`(4)`。`segment_amount` 属性本身、multipart schema 与文件路径都不变，旧包覆写该文件仍然合法、仍被消费，只是保留旧版叠加行为，不会加载失败。
4. **cold_cow.png** 两端都是 64×64，逐像素 **100 / 4096 不同（约 2.4%）**，路径不变；旧包覆写仍然生效。
5. 其余是纯引擎重构：`ModelBlockRenderer` 静态化与存储结构重构、GPU 缓冲区提前获取、hitbox 调试渲染搬进 `EntityRenderState`、聊天消息全局序号校验、容器点击改用 `HashedStack` 等，均不读资源包。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，30 个文件按目录互斥分组：

| 分组 | 数量 | 文件 |
|---|---|---|
| `renderer/`（不含 `entity/`） | 12 | CloudRenderer、CubeMap、LevelRenderer、LightTexture、PostPass、RenderType、SkyRenderer、ViewArea、WorldBorderRenderer、block/BlockRenderDispatcher、block/ModelBlockRenderer、chunk/SectionRenderDispatcher |
| `renderer/entity/`（含 `layers/`、`state/`） | 11 | EnderDragonRenderer、EntityRenderDispatcher、EntityRenderer、ItemFrameRenderer、LivingEntityRenderer、layers/MushroomCowMushroomLayer、layers/SnowGolemHeadLayer、state/EntityRenderState、state/HitboxRenderState（新增）、state/HitboxesRenderState（新增）、state/ServerHitboxesRenderState（新增） |
| `multiplayer/`（含 `chat/report/`） | 4 | ClientConfigurationPacketListenerImpl、ClientPacketListener、MultiPlayerGameMode、chat/report/ReportEnvironment |
| `data/models/` | 1 | BlockModelGenerators |
| `gui/` | 1 | DebugScreenOverlay |
| 根 | 1 | Minecraft |

合计 12+11+4+1+1+1 = 30。

### 1.1 快照与资产差分

用两个官方客户端 JAR 逐文件比对 `assets/**`（解压后按内容哈希比对）：

- 条目 9581 → 9581：**新增 0 / 删除 0 / 变更 5**。
- 变更 5 个，全部是原版内部资源：
  1. `assets/minecraft/blockstates/leaf_litter.json`：model1 的 `when` 加 `segment_amount: "1"`；model2 从 `"2|3|4"` 收窄为 `"2|3"`；model3 从 `"3|4"` 收窄为 `"3"`（model4 仍是 `"4"`）。即从「model1 无条件、2 覆盖 2–4、3 覆盖 3–4」改为各层只在自己的段数区间出现。
  2. `assets/minecraft/models/block/template_leaf_litter_2.json`：`from` `[0, 0.25, 8]` → `[0, 0.25, 0]`；`up` 的 `uv` `[0, 8, 8, 16]` → `[0, 0, 8, 16]`；`down` 的 `uv` `[0, 16, 8, 8]` → `[0, 16, 8, 0]`。
  3. `assets/minecraft/models/block/template_leaf_litter_4.json`：`from` `[8, 0.25, 0]` / `to` `[16, 0.25, 8]` → `from` `[0, 0.25, 0]` / `to` `[16, 0.25, 16]`；`up` 的 `uv` `[8, 0, 16, 8]` → `[0, 0, 16, 16]`；`down` 的 `uv` `[8, 8, 16, 0]` → `[0, 16, 16, 0]`。
  4. `assets/minecraft/lang/en_us.json`：7160 → 7161 键，新增 `multiplayer.disconnect.bad_chat_index` = `"Received missed or reordered chat message from server"`，无删除、无改值。
  5. `assets/minecraft/textures/entity/cow/cold_cow.png`：两端都是 64×64 8-bit colormap PNG，100 个像素不同（PIL RGBA 逐像素）。

## 2 变更分类与红线 12–14 判定

### 2.1 leaf_litter 多方块条件与模型几何（零迁移）

- blockstate：`segment_amount` 属性的取值集合（1–4）与 multipart 结构都没变，只是每个 part 的 `when` 条件收紧；旧包的 `leaf_litter.json` 依旧能被 `BlockStateModelLoader` 解析。
- 模板模型：只改 `from`/`to` 与 `uv` 数值，字段集合与 schema 不变。
- 判定：**零迁移**。它不是「旧包既有内容在新版不再合法」，而是原版自己修掉多余的层叠加；若某个包刻意覆写了这个 blockstate 或模板模型，那正是作者自己的选择，迁移去改它反而会覆盖作者意图（红线 13 只处理原版命名空间的「改」，但这里旧写法不会导致加载失败或静默失效）。因此不在 `docs/research/migration-gaps.md` 登记新行。

### 2.2 cold_cow 贴图（零迁移）

路径不变，旧包覆写同名文件仍然生效；原版美术更新不需要迁移（与 50→51 的 `wildflowers.png` 同类）。

### 2.3 语言键（增）

`multiplayer.disconnect.bad_chat_index` 是新版本新增的断线消息键，旧包里不存在；**增**，红线 12 不补齐，交由原版语言文件兜底。

### 2.4 引擎重构（零迁移）

| 变化 | 涉及文件 | 原因 |
|---|---|---|
| `ModelBlockRenderer.renderModel` 变 static，新增 `CommonRenderStorage`/`AmbientOcclusionRenderStorage`、tint 缓存，`SizeInfo` 改索引枚举；调用方（ItemFrameRenderer、MushroomCowMushroomLayer、SnowGolemHeadLayer 等）改为静态调用 | ModelBlockRenderer、BlockRenderDispatcher、ItemFrameRenderer、MushroomCowMushroomLayer、SnowGolemHeadLayer | 渲染实现重构，不涉及模型 JSON schema |
| GPU 缓冲区在初始化时提前获取（`RenderSystem.getDevice()` 等） | Minecraft（退出时关闭 device）、DebugScreenOverlay、CloudRenderer、CubeMap、LevelRenderer、LightTexture、PostPass、RenderType、SkyRenderer、ViewArea、WorldBorderRenderer | 纯 GPU 资源生命周期 |
| hitbox 调试渲染改到渲染状态：`EntityRenderState` 新增 `entityType`、`hitboxesRenderState`、`serverHitboxesRenderState`、`fillCrashReportCategory`，新增三个 record；`EntityRenderer.extractHitboxes/extractAdditionalHitboxes`，LivingEntityRenderer 加眼睛高度 hitbox，EnderDragonRenderer 覆盖子实体 hitbox，EntityRenderDispatcher 按状态取渲染器 | EntityRenderState、HitboxRenderState、HitboxesRenderState、ServerHitboxesRenderState、EntityRenderer、EntityRenderDispatcher、LivingEntityRenderer、EnderDragonRenderer | 实体调试渲染重构 |
| 聊天全局序号校验与断连、`HashedStack`、`decoratedHashOpsGenerator`、`GameProtocols.Context`、容器包 getter 改名 | ClientPacketListener、ClientConfigurationPacketListenerImpl、MultiPlayerGameMode | 网络/聊天协议内部 |
| 共享顺序索引缓冲（`drawMultipleIndexed`）、`renderSection.reset()`、`SectionRenderDispatcher.reset` 变 public | LevelRenderer、ViewArea、SectionRenderDispatcher | 区块渲染缓冲复用 |
| 数据生成器条件构造器重构 | BlockModelGenerators | 只生成原版资源，见 2.1 |

### 2.5 零迁移项汇总

| 变化 | 原因 |
|---|---|
| `leaf_litter` blockstate 条件与模板几何 | 路径、属性、schema 不变，旧写法仍合法 |
| `cold_cow.png` 像素变化 | 路径不变，旧覆写仍生效 |
| `lang/en_us.json` 新增键 | 原版语言数据，旧包没有对应键 |
| 上述全部 Java 改动 | 引擎内部实现，不读资源包 |

## 3 迁移实现对比

项目 `PackFormatHistory.FORMATS` 已含 55（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:21`）；`IntermediatePackUpgrades.apply` 没有 `case 55`（最近的分支是 `case 54`），走 `default` ⇒ pass-through。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| leaf_litter blockstate 条件收紧 | 原版内部修正 | 不需要 | 无需迁移（pass-through 即完整） |
| template_leaf_litter_2/4 几何与 UV | 原版内部修正 | 不需要 | 无需迁移 |
| cold_cow.png 美术更新 | 零路径变化 | 不需要 | 无需迁移 |
| `multiplayer.disconnect.bad_chat_index` | 增 | 不需要 | 无需迁移（红线 12） |
| 全部 Java 重构 | 内部实现 | 不需要 | 无需迁移 |

### 3.1 结论

- 本节点没有任何资源包语义变化，pass-through 即完整；不需要新增 `case 55`，也不在 `migration-gaps.md` 登记缺口。
- 与 50→51 不同：51 有真正的「纹理 1→3」和「后处理顶点空间」两条语义变化；55 一条都没有。
- `cold_cow.png` 与 `leaf_litter` 的变化都属于原版资产自身的修订，若未来节点再次改动它们，仍按「路径不变则不动」的口径处理。
