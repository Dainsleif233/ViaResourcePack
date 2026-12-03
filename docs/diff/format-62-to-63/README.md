# Format 62 → 63 源码级变更分析（25w21a → 1.21.6-pre1）

本文档基于反混淆源码补丁 [refer/diff/62-63.patch](../../../refer/diff/62-63.patch)（**86 个客户端类文件**：73 改 + 7 新增 + 6 删除，共 **4669 行** diff、**221** 个 hunk、**+1648 / −887**），结合 `25w21a` / `1.21.6-pre1` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对与 JSON/GLSL 逐行 diff，梳理资源包格式从 **Format 62**（`25w21a`）跃迁至 **Format 63**（`1.21.6-pre1` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"25w21a"` → `"1.21.6-pre1"` 为锚点确认（[补丁 :2876-2877](../../../refer/diff/62-63.patch#L2876-L2877)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 62, data 78}` 与 `{resource 63, data 79}`（`world_version` `4429` → `4430`）。边界的版本对照见 [refer/pack-version-changes.txt:59](../../../refer/pack-version-changes.txt#L59)。*

**核心结论**

1. **本边界对资源包是零语义变化：pass-through 即完整实现。** `assets/` 全量 9728 → 9728 条，**0 新增、0 删除、4 修改**，且 4 条全部是原版自身内容的调整。
2. **`items/player_head.json` 是「原版物品定义迁移」，不是「资源包契约收紧」**：内层 special 类型从通用的 `{"type":"minecraft:head","kind":"player"}` 换成专用的 `{"type":"minecraft:player_head"}`，但 [SpecialModelRenderers](../../../refer/diff/62-63.patch#L4580-L4581) 里 `head` 这个 ID **被保留**、`player_head` 是**新增**，所以旧写法（包括旧包若抄过 25w21a 的 `items/player_head.json`）仍然可以解码。
3. **玩家头贴图的路径与 RenderType 都没变**：新渲染器走 `SkullBlockRenderer.getPlayerSkinRenderType(playerSkin.texture())` → `RenderType.entityTranslucent(...)`（[补丁 :3656](../../../refer/diff/62-63.patch#L3656)、[:4361](../../../refer/diff/62-63.patch#L4361)），仍是玩家皮肤 PNG 的 `entityTranslucent`。变的只是「哪个类解析 JSON、哪个类负责渲染」。
4. **`models/block/lectern.json` 只多了一个 `display.gui` 块**：`{"rotation":[30,225,0],"translation":[0,0,0],"scale":[0.6,0.6,0.6]}`。`parent`、`textures`、三个 `elements` 与所有 `uv`/`cullface`/`rotation` **逐字未变**（25w21a 与 1.21.6-pre1 全文比对）。这是原版给讲台物品补 GUI 视角，不是模型几何或贴图引用变更。
5. **`shaders/core/rendertype_clouds.vsh` 把 60→61 引入的 6 顶点/面回退成 4 顶点/面**（2612 → 2385 字节）：`gl_VertexID % 6` → `% 4`、`(gl_VertexID / 6) * 3` → `(gl_VertexID / 4) * 3`、索引基从 `direction * 6` 改回 `direction * 4`，并删掉每面 2 个重复顶点。**这是快照间的往返，不是新契约**：25w19a 本来就是 4 顶点，1.21.6-pre1 又回到 4 顶点。
6. **`CloudRenderer` 恢复了自动索引缓冲**：新增 `RenderSystem.getSequentialBuffer(Mode.QUADS)` + `drawIndexed(0, 0, 6 * this.quadCount, 1)`（[补丁 :2919-2939](../../../refer/diff/62-63.patch#L2919-L2939)），并删掉 `CLOUDS_DEPTH_ONLY` 这条独立 pipeline（[补丁 :3366](../../../refer/diff/62-63.patch#L3366)）。云贴图路径 `textures/environment/clouds.png` 与 256×256 规格仍未变（该文件在本边界**没有 diff**）。
7. **补丁的另一主题是「oversized item 渲染 + 对话框控件收敛」**：新增 `gui/render/pip/OversizedItemRenderer`、`gui/render/state/pip/OversizedItemRenderState`，`GuiItemRenderState` 增 `oversizedItemBounds`/`isOversizedInGui()`；对话框侧新增 `DialogControlSet`、`WaitingForResponseScreen` 并删掉 `InputFormControlSet`、`MultiActionInputFormDialogScreen`、`SimpleInputFormDialogScreen`、`SubmitMethodHandler(s)`。这些全是界面/渲染代码，与资源包的交集为零。
8. **迁移实现侧：节点 `63` 同样没有 `case`，走 `default` 空分支**（[IntermediatePackUpgrades.java:159-161](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159-L161)），与本边界「不需要任何文件改写」一致。

---

## 1. 版本与格式跃迁事实（86 个文件全览）

按职责把 [refer/diff/62-63.patch](../../../refer/diff/62-63.patch) 的 **86** 个文件划分为互斥的 **13 组**（`20 + 14 + 8 + 7 + 6 + 6 + 5 + 4 + 3 + 3 + 3 + 6 + 1 = 86`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 对话框 | 20 | `gui/screens/dialog/**`：新增 `DialogControlSet`、`WaitingForResponseScreen`；删 `InputFormControlSet`、`MultiActionInputFormDialogScreen`、`SimpleInputFormDialogScreen`、`submit/SubmitMethodHandler(s)` | 无 |
| special 渲染器 | 14 | `renderer/special/**`：新增 `PlayerHeadSpecialRenderer`，`SpecialModelRenderer` 接口增 `getExtents`，13 个 special renderer 全部补实现 | 无（见 §2.2） |
| 其它屏幕 | 8 | `BookViewScreen`、`ConnectScreen`、`ConfirmScreen`、`ConfirmLinkScreen`、`DeathScreen`、`LecternScreen`、`PauseScreen`、`Screen` | 无（`LecternScreen` 消费新增的 `display.gui`，见 §2.3） |
| 方块实体渲染 | 7 | `SkullBlockRenderer`（重构 RenderType 解析）、`SignRenderer`、`BannerRenderer`、`BedRenderer`、`DecoratedPotRenderer`、`HangingSignRenderer`、`ShulkerBoxRenderer` | 无 |
| 界面渲染 | 6 | `GuiRenderer`、`GuiItemRenderState`、`OversizedItemRenderer`（新增）、`OversizedItemRenderState`（新增）、`PictureInPictureRenderer`/`PictureInPictureRenderState` | 无 |
| 渲染根目录 | 6 | `CloudRenderer`、`LevelRenderer`、`RenderPipelines`、`RenderType`、`ItemEntityRenderer`、`WorldBorderRenderer` | 无（见 §2.4） |
| 网络与世界 | 5 | `ClientPacketListener`、`ClientCommonPacketListenerImpl`、`ClientConfigurationPacketListenerImpl`、`ClientLevel`、`ReportEnvironment` | 无（后者是版本锚点） |
| 物品模型解析 | 4 | `ClientItem`、`ItemModelResolver`、`ItemStackRenderState`、`SpecialModelWrapper` | 无（解析器侧，见 §2.2） |
| 区块渲染 | 3 | `ChunkSectionLayerGroup`（新增）、`ChunkSectionsToRender`（新增）、`SectionRenderDispatcher` | 无 |
| 界面组件 | 3 | `AbstractWidget`、`MultiLineLabel`、`MultiLineTextWidget` | 无 |
| 模型 | 3 | `BlockModelGenerators`、`ModelPart`、`SnifferModel` | 无 |
| 客户端其它 | 6 | `Minecraft`、`Options`、`ClientBootstrap`、`LocalPlayer`、`AbstractClientPlayer`、`SkinManager` | 无（皮肤查询链，见 §2.2） |
| 其余 | 1 | `Font` | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 25w21a（format 62） | 1.21.6-pre1（format 63） |
| :--- | :--- | :--- |
| `version.json` `pack_version` | `{resource 62, data 78}` | `{resource 63, data 79}` |
| `world_version` | `4429` | `4430` |
| 客户端 JAR 字节数 | 29493022 | 29508341 |
| JAR 整体 sha1 | `cc1841deb726892f1e1be6fd59f870eba4ba5761` | `d4eb1d0c95d32b74b5c0341453249e09806c544e` |
| `assets/` 条目数 | 9728 | 9728（+0 / −0 / 改 **4**） |
| `lang/en_us.json` 键数 | 7380 | 7386 |
| `assets/minecraft/atlases/*.json` | 13 | 13（同集、同名、逐字节相同） |
| `assets/minecraft/shaders/` 条目 | 94（`*.json` **0**） | 94（`*.json` **0**） |

### 1.2 `assets/` 逐条差分明细（全 4 条）

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 物品定义 | `items/player_head.json` | 174 → 157 字节。`"model": {"type":"minecraft:special","base":"minecraft:item/template_skull","model":{"type":"minecraft:head","kind":"player"}}` → 内层改为 `{"type":"minecraft:player_head"}`。`base` 与 `template_skull` 父链未变 |
| 方块模型 | `models/block/lectern.json` | 2316 → 2464 字节。**只在 `display` 里新增 `"gui": {"rotation":[30,225,0],"translation":[0,0,0],"scale":[0.6,0.6,0.6]}`**；`firstperson_righthand`（`rotation [0,135,0]`、`scale 0.4`）、`parent`、6 条 `textures`、3 个 `elements`（含 `0.0125/-22.5°` 的斜面板）全部逐字未变 |
| 着色器 | `shaders/core/rendertype_clouds.vsh` | 2612 → 2385 字节。顶点表从 6 面 × 6 顶点回退为 6 面 × 4 顶点；`int quadVertex = gl_VertexID % 6; int index = (gl_VertexID / 6) * 3;` → `% 4` / `/ 4 * 3`；索引 `vertices[(direction * 6) + (isInsideFace ? 5 - quadVertex : quadVertex)]` → `[(direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex)]` |
| 语言 | `lang/en_us.json` | 7380 → 7386 键，**+6 / −0 / 改 0**：`commands.datapack.create.invalid_full_name`、`gui.waitingForResponse.button.inactive`（`Back (%ss)`）、`gui.waitingForResponse.title`（`Waiting for Server`）、`key.quickActions`（`Quick Actions`）、`menu.quick_actions`（`Quick Actions...`）、`menu.quick_actions.title` |

---

## 2. 变更分类与红线 12 判定

### 2.1 新增语言键（红线 12，不迁移）

6 个新键对应「等待服务器响应」屏幕与「快捷操作」按键/菜单，是 1.21.6 新引入的界面元素。旧包不可能提供这些键；缺失时回落到原版 `en_us.json`（或对应语言文件），不产生加载错误。

**判定：新增内容，不迁移。**

### 2.2 `items/player_head.json` 与玩家头渲染器：定义重构，且**旧写法仍被保留**

| 层 | 25w21a | 1.21.6-pre1 |
| :--- | :--- | :--- |
| 物品 JSON 内层 | `{"type":"minecraft:head","kind":"player"}` | `{"type":"minecraft:player_head"}` |
| ID→codec 注册表 | `head` → `SkullSpecialRenderer.Unbaked.MAP_CODEC` | `head` **保留**（[补丁 :4580](../../../refer/diff/62-63.patch#L4580)），**新增** `player_head` → `PlayerHeadSpecialRenderer.Unbaked.MAP_CODEC`（[补丁 :4581](../../../refer/diff/62-63.patch#L4581)） |
| 原版 `PLAYER_HEAD`/`PLAYER_WALL_HEAD` 绑定 | `new SkullSpecialRenderer.Unbaked(Types.PLAYER)` | `new PlayerHeadSpecialRenderer.Unbaked()`（[补丁 :4564-4573](../../../refer/diff/62-63.patch#L4564-L4573)） |
| 皮肤纹理解析 | 三参 `SkullBlockRenderer.getRenderType(Type, ResolvableProfile, ResourceLocation)` | 拆成 `getRenderType(Type, ResolvableProfile)`（玩家皮肤走 profile）+ `getSkullRenderType(Type, ResourceLocation)`（非玩家走 `SKIN_BY_TYPE`）+ `getPlayerSkinRenderType(ResourceLocation)`（[补丁 :3652/:3656](../../../refer/diff/62-63.patch#L3652-L3656)） |
| 玩家头最终 RenderType | `entityTranslucent(皮肤 png)` | **同左**（[补丁 :4361](../../../refer/diff/62-63.patch#L4361)） |
| special renderer 的 GUI 尺寸 | 接口无此能力 | 新增 `getExtents(Set<Vector3f> set)`（[补丁 :4552](../../../refer/diff/62-63.patch#L4552)），供 oversized item 判定 |

**判定：零影响。** 三条依据：

1. **旧 JSON 写法没有被废弃**：`head` + `kind` 仍在 `ID_MAPPER` 里，旧包（或旧数据包）用的 `{"type":"head","kind":"player"}` 继续按 `SkullSpecialRenderer` 解码。新增的 `player_head` 只是原版自己改用的更专用通道。
2. **纹理路径未变**：玩家头始终是「皮肤 PNG 路径 + `entityTranslucent`」，与 `textures/entity/**` 下的任何固定路径无关（皮肤来自 profile，不是资源包里的某个文件名）。`SKIN_BY_TYPE` 的 6 条映射（`creeper`/`dragon`/`piglin`/`skeleton`/`wither_skeleton`/`zombie`）在两版**逐条相同**，也确认了这次没有动头颅贴图表。
3. **`items/*.json` 是 1.21.4 才引入的新体系**，属 Format 44+ 的迁移范围；本边界只改了一个具体物品的 special 类型字符串，没有引入新的字段语义。

### 2.3 `models/block/lectern.json` 新增 `display.gui`

| 字段 | 25w21a | 1.21.6-pre1 |
| :--- | :--- | :--- |
| `parent` | `block/block` | 同左 |
| `display.firstperson_righthand` | `rotation [0,135,0]`、`translation [0,0,0]`、`scale [0.4,0.4,0.4]` | 同左 |
| `display.gui` | **不存在** | `rotation [30,225,0]`、`translation [0,0,0]`、`scale [0.6,0.6,0.6]` |
| `textures`（6 条） | `particle/bottom/base/front/sides/top` | 同左 |
| `elements`（3 个） | 底座 `[0,0,0]→[16,2,16]`、书柱 `[4,2,4]→[12,15,12]`、斜面板 `[0.0125,12,3]→[15.9875,16,16]`（`-22.5°`、`axis x`、`origin [8,8,8]`） | 同左 |

全 JAR 旁证：25w21a 的 2242 个 `models/block/*.json` 里只有 10 个带 `display.gui`，1.21.6-pre1 是 11 个，**唯一差异就是 lectern**。

**判定：零影响（原版内容补齐，红线 12）。** 若旧包覆写了 `models/block/lectern.json` 而没有 `display.gui`，它在新版 GUI 里就按默认（无变换）呈现——这是**作者自己那份模型的完整定义**，原版改自己的模型不改变旧模型的解释方式。本项目不去给旧包补 `gui` 块：那属于「为新版本新增的表现形式凭空合成素材」，违反红线 12。

### 2.4 `rendertype_clouds.vsh` 的 4 → 6 → 4 往返与云渲染恢复索引缓冲

| 版本 | `rendertype_clouds.vsh` | 顶点组织 | 索引推导 |
| :--- | :--- | :--- | :--- |
| 25w19a（Format 60） | 2344 字节 | 6 面 × **4** 顶点 | `int index = gl_InstanceID * 3;` |
| 25w20a / 25w21a（Format 61–62） | 2612 字节 | 6 面 × **6** 顶点（每面 2 个重复） | `gl_VertexID % 6` / `(gl_VertexID / 6) * 3` |
| **1.21.6-pre1 / 1.21.7-rc2（Format 63–64）** | **2385 字节** | **6 面 × 4 顶点** | `gl_VertexID % 4` / `(gl_VertexID / 4) * 3` |

配套 Java 侧：`CloudRenderer` 重新引入 `AutoStorageIndexBuffer`（`RenderSystem.getSequentialBuffer(Mode.QUADS)`）与 `renderPass.setIndexBuffer(gpuBuffer, autoStorageIndexBuffer.type())`，绘制改回 `drawIndexed(0, 0, 6 * this.quadCount, 1)`（[补丁 :2919-2939](../../../refer/diff/62-63.patch#L2919-L2939)）；同时删掉 `RenderPipelines.CLOUDS_DEPTH_ONLY`（[补丁 :3366](../../../refer/diff/62-63.patch#L3366)），云单元遍历改成菱形展开并抽出 `tryBuildCell(...)`。

**判定：零影响。** 这是 60→61 那次「去索引缓冲 / 6 顶点展开」的**回退**：顶点数变回 4、索引回到顺序缓冲。对资源包而言：

- `textures/environment/clouds.png` 在本边界**没有 diff**（仍是 25w21a 的 256×256 grayscale，见 [61 → 62 §2.2](../format-61-to-62/README.md)）；
- `CloudInfo`/`CloudFaces`/`faceColors` 的 uniform 名与语义未变；
- 该程序没有 `.json` 定义文件（`shaders/` 下 `*.json` 数仍为 0），pipeline 常量在 Java 侧。

因而「旧包覆写的 clouds 着色器」的失效判据与之前完全一致：**只看 pipeline/顶点格式/uniform 契约**，而这三者在本边界都没变。

### 2.5 B 类候选核查：有没有旧文件失去消费者？

| 候选 | 结论 |
| :--- | :--- |
| 6 个被删的类（`InputFormControlSet`、`MultiActionInputFormDialogScreen`、`SimpleInputFormDialogScreen`、`SubmitMethodHandler`、`SubmitMethodHandlers`、`submit/package-info`） | 不是资源文件 |
| `CLOUDS_DEPTH_ONLY` pipeline | 不是资源文件（pipeline 定义在 Java 常量里） |
| `items/player_head.json` | 原版自己更新了；`head` codec 保留，旧写法不死 |
| `models/block/lectern.json` | 只增字段，未删字段 |
| `lang/en_us.json` | 0 删除 |

**判定：无 B 类死文件，无需删除任何旧包文件。**

### 2.6 `ClientItem.Properties` 新增可选字段 `oversized_in_gui`（新字段，不改旧值）

oversized item 渲染需要在 `items/*.json` 的 `model` 里能声明「这个物品在 GUI 里按超大件处理」。该开关是**新增的可选字段**，默认 `false`：

```text
- public record Properties(boolean handAnimationOnSwap)
+ public record Properties(boolean handAnimationOnSwap, boolean oversizedInGui)
+ Codec.BOOL.optionalFieldOf("oversized_in_gui", false).forGetter(ClientItem.Properties::oversizedInGui)
```

（`refer/diff/62-63.patch` 的 `ClientItem.java` hunk。）

实测：1.21.6-pre1 与 25w21a 的 `assets/minecraft/items/*.json` 各有 1415 个文件，**两版都无一个使用 `oversized_in_gui`**。换言之这是给（未来的）数据驱动物品与自定义包留的入口，原版自身在本边界尚未启用。

**判定：零影响（新增可选字段，缺省 `false`）。** 旧包的 `items/*.json` 不写该字段时按 `false` 解析，行为与本边界之前完全一致；不需要、也不应该由迁移逻辑补写。

### 2.7 零影响（其余全部 Java 侧改动）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| oversized item 渲染（新 2 类 + 多处调用） | `gui/render/pip/**`、`GuiItemRenderState` | 决定「GUI 里过大的物品怎么画」，不读任何资源文件 |
| 对话框控件收敛（删 5 类、增 2 类） | `gui/screens/dialog/**` | 服务器下发的 Dialog 数据结构在数据侧，不在资源包 |
| `SpecialModelRenderer.getExtents` 新增 | `renderer/special/**` | 为 oversized 判定提供包围盒；special 模型仍按 `models/**`/`items/**` 现有语义解析 |
| `SignRenderer.RENDER_SCALE` 由 private 改 public、新增 `applyInHandTransforms` | `renderer/blockentity/SignRenderer` | 只改可见性与手持变换；告示牌模型/贴图路径未变 |
| `Font.splitIgnoringLanguage` 新增 | `gui/Font` | 文本换行策略；不影响 `font/*.json` 与位图图集 |
| `ChunkSectionLayerGroup` / `ChunkSectionsToRender` 新增 | `renderer/chunk/**` | 渲染分组容器；`blockstates/`/`models/` 语义未变 |
| `SkinManager`、`AbstractClientPlayer`、`LocalPlayer` 调整 | `client/**`、`player/**` | 皮肤查询与缓存；玩家头纹理来自 profile 而非资源包固定路径 |

---

## 3. 子文档索引

**本边界不设子文档。** 理由：资源侧 4 条变更已由 §1.2 逐条 + §2.1/§2.2/§2.3/§2.4 分节讲透，且每一节都能指回补丁行号；补丁的其余 82 个文件在 §2.6 归并为「渲染/界面代码，与 `assets/**` 无交集」。

跨边界线索有两条，归属其它文档：

- `rendertype_clouds.vsh` 的完整三态（4 → 6 → 4）：本文件 §2.4 给出终态，起点见 [60 → 61 §2.2](../format-60-to-61/README.md)。
- Format 63 期内还有一次**不换格式号**的快照推进（`1.21.6-pre1` → `1.21.7-rc1`，资源格式仍是 63，`data` 从 79 到 80），其资产变化（+4 新增、2 修改）**不属于本边界**，见 [63 → 64 附录](../format-63-to-64/README.md)。

---

## 4. 迁移实现对比与结论

节点 `63` 在 [PackFormatHistory.FORMATS](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 内，由 [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L47-L56) 逐节点推进后交 [IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L64)。

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `items/player_head.json` special 类型改名 | 否（旧 `head`+kind 保留可解码） | 节点 `63` 无 `case`；项目不改写 `items/*.json` 的 special 类型 | 零影响/pass-through 即完整 |
| 玩家头渲染器重构（`PlayerHeadSpecialRenderer`） | 否 | 无 `case` | 零影响/pass-through 即完整 |
| `models/block/lectern.json` 新增 `display.gui` | 否（红线 12，不给旧模型补新表现形式） | 无 `case`；不给旧包补 `display` 块 | 零影响/pass-through 即完整 |
| `rendertype_clouds.vsh` 回退为 4 顶点/面 | 否 | 无 `case`；着色器覆写仍由 `case 52` 的 `warnAssets` 一次性提示 | 零影响/pass-through 即完整 |
| `CloudRenderer` 恢复索引缓冲、删 `CLOUDS_DEPTH_ONLY` | 否 | 无 `case` | 零影响/pass-through 即完整 |
| `lang/en_us.json` +6 键 | 否 | 无 `case`；`editLanguageJsons` 未被调用 | 零影响/pass-through 即完整 |
| `items/*.json` 新增可选字段 `oversized_in_gui`（默认 `false`，两版原版 1415 个文件都未使用） | 否（缺省即旧行为） | 无 `case`；不补写该字段 | 零影响/pass-through 即完整 |
| oversized item / 对话框控件体系改动 | 否 | 无 `case` | 零影响/pass-through 即完整 |
| `pack.mcmeta` 的 `pack_format` 62 → 63 | **是** | [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L62-L66) 路线结束后统一写回目标格式 | 已实现（框架统一改写，非节点级 `case`） |

### 4.1 为什么「`head` codec 被保留」是本边界最值得记录的细节

如果 1.21.6-pre1 删掉了 `head` 这个 ID、只留 `player_head`，那么任何覆写过 `items/player_head.json` 的旧包（以及使用 `{"type":"head","kind":...}` 的其他头颅定义）都会在**解析阶段**失败。实际并非如此：[补丁 :4580](../../../refer/diff/62-63.patch#L4580) 是上下文行（未删），[补丁 :4581](../../../refer/diff/62-63.patch#L4581) 是新增行。这个「保留旧 ID + 新增专用 ID」的写法，使本边界从「可能的 C 类解析失败」降级为「纯粹的渲染器实现替换」，也是判定「零影响」而不是「需要迁移 `items/*.json`」的直接证据。

---

## 5. 观察项

1. **`display.gui` 在 lectern 上是「原版补齐」，不是「新版强制」**。`models/block/*.json` 若缺 `display.gui`，客户端会用默认（无变换）在 GUI 里画，不会报错。因此旧包覆写的 lectern 模型**不会失效**，只是物品栏里的呈现与新版原版不同。这是红线 12 明确不处理的情形。
2. **云着色器的 4 → 6 → 4 往返说明「GLSL 文本不可作为契约锚点」**。同一份 `rendertype_clouds.vsh` 在三个相邻格式里出现两种顶点组织，且与资源包可见行为无关。本项目对自定义着色器的判定始终锚定在「`.json` 是否存在 + pipeline/顶点格式/uniform 名是否变」，这个边界再次验证了该策略。
3. **`CLOUDS_DEPTH_ONLY` pipeline 被删**。这意味着任何「覆写该 pipeline 定义」的设想都不成立——资源包里根本没有 pipeline 定义文件（`shaders/*.json` 数始终为 0），所以这条删除对资源包完全不可见。
4. **Format 63 期内还有一次快照推进**（`1.21.6-pre1` → `1.21.7-rc1`，资源格式仍是 63、`data` 79→80，`world_version` 4430→4436），它带来 4 个新增资产与 2 个修改，但**不构成格式边**，本项目不会为它单独触发节点。相关资产清单见 [63 → 64 附录](../format-63-to-64/README.md)。
5. **`sounds.json` 与 `.ogg` 不在客户端 JAR 内**（六个快照的 `assets/minecraft/sounds/` 条目数都是 0），本边界涉及的声音类改动（`SoundEngine` 等）只能从源码推断。此处没有声音路径结论需要判定。
