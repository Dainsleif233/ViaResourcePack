# Format 50 → 51 源码级变更分析（25w05a → 25w06a）

本文档基于反混淆源码补丁 [refer/diff/50-51.patch](../../../refer/diff/50-51.patch)（**30 个客户端类文件**：29 改 + 1 新增 + 0 删除，共 **1564 行** diff、**62** 个 hunk、**+526 / −353**），结合 `25w05a` / `25w06a` 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量 sha1 比对与逐字节实测，梳理资源包格式从 **Format 50** 跃迁至 **Format 51** 的全部变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `25w05a` → `25w06a` 为锚点确认（[补丁 :816-821](../../../refer/diff/50-51.patch#L816-L821)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 50, data 65}` 与 `{resource 51, data 66}`（`world_version` `4310` → `4313`）。**Format 51 的首发快照就是 25w06a**（[refer/pack-version-changes.txt:47](../../../refer/pack-version-changes.txt#L47)）。*

**核心结论**

1. **本边界唯一的资源包语义是鸡的贴图改名，而且它是安全的**：`ChickenRenderer` 删掉 `CHICKEN_LOCATION = textures/entity/chicken.png`，改为读 `chickenRenderState.variant.modelAndTexture().asset().texturePath()`（[补丁 :1493、:1525-1526](../../../refer/diff/50-51.patch#L1493-L1526)）。`textures/entity/chicken.png`（64×32，`0a830137e1fa`，366 B）与新的 `textures/entity/chicken/temperate_chicken.png` **sha1 与字节数完全相同** ⇒ **纯路径改名，可做**。
2. **`shaders/post/` 的 6 个 `.vsh` 全部改了顶点坐标空间**：`ProjMat * vec4(Position.xy, 0.0, 1.0)` 变成 `ProjMat * vec4(Position.xy * OutSize, 0.0, 1.0)`、`texCoord = Position.xy / OutSize;` 变成 `texCoord = Position.xy;`。原因是 Java 侧 `PostPass` 把「手工拼 4 个顶点」换成 `RenderSystem.getQuadVertices()` 的单位四边形（[补丁 :69-78](../../../refer/diff/50-51.patch#L69-L78)）——**顶点从像素坐标换成 [0,1] 归一化坐标，语义等价**，作者覆写这些 `.vsh` 时必须按新契约写。
3. **同一次改动也落在 `LightTexture` 与 `CubeMap` 上**（同样的 `BufferBuilder` → `VertexBuffer.getQuadVertices()`），但这两个类用的是内建 `blit_screen` / `position_tex_color` 程序，没有对应的 `shaders/post/*.vsh` 文件，所以与资源包无关。
4. **新增一个 core 着色器 `rendertype_world_border`**：`assets/minecraft/shaders/core/rendertype_world_border.{json,vsh,fsh}` 三件套新增，`CoreShaders` 加常量（[补丁 :866](../../../refer/diff/50-51.patch#L866)），`RenderStateShard` 加 `ShaderStateShard`（[补丁 :235-238](../../../refer/diff/50-51.patch#L235-L238)）。这是世界边界从「按需 `createWorldBorder(boolean)`」改为「固定两条 `RenderType` + 缓存顶点缓冲」的产物——**属新内容，不迁移**。
5. **新方块与新物品全部属于新内容**：`cactus_flower`、`short_dry_grass`、`tall_dry_grass` 三个方块（各带 blockstate / item / model / 贴图），`blue_egg`、`brown_egg` 两个物品——按红线 12 一律不补齐、不伪造。
6. **`textures/item/wildflowers.png` 是纯像素更新**（16×16，`7d75bff5bd` → `40d701749d`），同名的 `textures/block/wildflowers.png` 全程未变；**不吃覆写、无需迁移**。
7. **项目侧没有 51 分支**：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64-L162) 无 `case 51`，走 `default`。鸡的改名**完全没有实现**（`entity/chicken` 在 `src/main/java` 全库 0 命中）⇒ **一条可直接补的可做缺口**。

---

## 1. 版本与格式跃迁事实（30 个文件全览）

按职责把补丁的 **30** 个文件划分为互斥的 **6 组**（`12 + 4 + 2 + 3 + 6 + 3 = 30`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 渲染器核心 | 12 | `renderer/{CloudRenderer,CompiledShaderProgram,CoreShaders,CubeMap,GameRenderer,ItemBlockRenderTypes,LevelRenderer,LightTexture,PostPass,RenderStateShard,RenderType,WorldBorderRenderer}` | **有**（6 个 `shaders/post/*.vsh` 契约变，见 §2.2） |
| 模型与层定义 | 4 | `model/ChickenModel`、新增 `model/ColdChickenModel`、`model/geom/{LayerDefinitions,ModelLayers}` | 无（几何契约不变，见 §2.3） |
| 实体渲染器 | 2 | `renderer/entity/ChickenRenderer`、`renderer/entity/state/ChickenRenderState` | **有**（贴图路径来源改写，见 §2.1） |
| 网络与多人 | 3 | `multiplayer/{ClientPacketListener,MultiPlayerGameMode,chat/report/ReportEnvironment}` | 无 |
| GUI 与主循环 | 6 | `gui/Gui`、`gui/components/DebugScreenOverlay`、`gui/screens/inventory/BookEditScreen`、`Minecraft`、`MouseHandler`、`main/Main` | 无 |
| 数据生成与物品属性 | 3 | `data/models/{BlockModelGenerators,ItemModelGenerators}`、`renderer/item/properties/conditional/IsSelected` | 无（只生成新方块的模型，见 §2.4） |

> 注意：本补丁只覆盖 `net/minecraft/client/**`。**数据包侧**（`chicken_variant/*.json` 的 `asset_id`）不在补丁内，但对资源包的影响由它决定——本文判定以 JAR 内 `data/minecraft/chicken_variant/*.json` 实测为准。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w05a（format 50） | 25w06a（format 51） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `5bc08371cd4da86bcd5afd12bea91c890a3c63bb` | `fa74b7a5065b02c94955fbd2690a3a6000c9a3dc` |
| 客户端 JAR 大小 | 28652475 B | 28696840 B |
| `version.json` 的 `pack_version` | `resource 50` / `data 65`（`world_version` 4310） | `resource 51` / `data 66`（`world_version` 4313） |
| JAR 内 `assets/` 条目数 | 9459 | 9485 |
| `assets/` 新增 / 删除 / 变更 | — | **+27 / −1 / 改 9** |
| `shaders/core/` | **121** 文件（其中 56 个 `.json`） | **124** 文件（其中 57 个 `.json`，新增 `rendertype_world_border` 三件套） |
| `shaders/post/` | 24 文件 | 24 文件（6 个 `.vsh` 内容改，文件数不变） |
| 鸡的贴图 | `textures/entity/chicken.png`（64×32） | 删；新增 `textures/entity/chicken/{cold,temperate,warm}_chicken.png` |

> 关键：`shaders/core/` 在 51 **仍有 57 个 `.json`**，本例还新加了一份 `rendertype_world_border.json`（新程序定义）——这和 51→52 把 57 个 `.json` 全删是两回事。判定「core 的 json 还能不能用」必须逐边界看，不能用一次结论覆盖两个边界。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 27 | `blockstates/{cactus_flower,short_dry_grass,tall_dry_grass}.json`（3）、`items/{blue_egg,brown_egg,cactus_flower,short_dry_grass,tall_dry_grass}.json`（5）、`models/block/*`（3）、`models/item/*`（5）、`shaders/core/rendertype_world_border.{json,vsh,fsh}`（3）、`textures/block/*`（3）、`textures/entity/chicken/{cold,temperate,warm}_chicken.png`（3）、`textures/item/{blue_egg,brown_egg}.png`（2） | 三个新方块、两个新物品、一个新 core 程序属新内容（红线 12）；鸡的三张变体图属**原版内容的重组**（见 §2.1） |
| 删除 1 | `textures/entity/chicken.png` | 被 `chicken/temperate_chicken.png` 取代，**字节完全相同** |
| 变更 9 | `lang/{en_us,deprecated}.json`、`shaders/post/{blit,blur,invert,rotscale,screenquad,sobel}.vsh`（6）、`textures/item/wildflowers.png` | 语言 +15 键；6 个 `.vsh` 是顶点契约变化（见 §2.2）；wildflowers 是纯像素更新 |

---

## 2. 变更分类与红线 12 判定

本边界属 **A 类（跨命名空间解析结构变化）** 的是 `shaders/post/*.vsh` 的顶点坐标契约：它不改变 JSON schema，但改变 GLSL 里 `Position` 的取值空间，作者覆写任何一份 `post/*.vsh`（含自定义命名空间的 `post_effect` 链所引用的）都会受同一条 Java 侧契约约束。鸡的贴图改名属 **B 类**，必须钉死 `assets/minecraft/` 精确路径。

### 2.1 A 类：鸡的贴图路径改由变体数据决定（B 类处置、A 类机制）

| 层 | 25w05a（format 50） | 25w06a（format 51） |
| :--- | :--- | :--- |
| 渲染器 | `private static final ResourceLocation CHICKEN_LOCATION = ResourceLocation.withDefaultNamespace("textures/entity/chicken.png");` 加 `getTextureLocation(...) { return CHICKEN_LOCATION; }` | 常量删除；改为 `return chickenRenderState.variant == null ? MissingTextureAtlasSprite.getLocation() : chickenRenderState.variant.modelAndTexture().asset().texturePath();` |
| 渲染状态 | 复用既有 `ChickenRenderState`（无变体字段） | `extractRenderState` 新增 `chickenRenderState.variant = chicken.getVariant().value();` |
| 数据源 | 无（纯 Java 常量） | `data/minecraft/chicken_variant/{cold,temperate,warm}.json` 的 `asset_id` |
| 模型分派 | `AgeableMobRenderer` 固定 Adult/Baby 两套 | `MobRenderer` 加 `Map<ModelType, AdultAndBabyModelPair<ChickenModel>>`，`ModelType.COLD` 走新增的 `ColdChickenModel` |

**判定：机制是 A 类，处置是 B 类。** 贴图路径现在是数据决定的，但可观测的事实只有「文件路径变了」，而且新路径下的图**与旧图逐字节相同**：

| 项 | 结论 |
| :--- | :--- |
| 旧路径 | `assets/minecraft/textures/entity/chicken.png`（64×32，sha1 `0a830137e1fa`，366 B） |
| 新路径 | `assets/minecraft/textures/entity/chicken/temperate_chicken.png`（64×32，**同 sha1**、同字节数） |
| 判定 | **纯路径改名，可直接搬迁（可做）** |

### 2.2 A 类：`shaders/post/*.vsh` 的顶点坐标从像素空间改为单位四边形

六个 `.vsh` 的差异完全一致（逐行实测）：

| 行 | 25w05a | 25w06a |
| :--- | :--- | :--- |
| 顶点变换 | `vec4 outPos = ProjMat * vec4(Position.xy, 0.0, 1.0);` | `vec4 outPos = ProjMat * vec4(Position.xy * OutSize, 0.0, 1.0);` |
| 纹理坐标 | `texCoord = Position.xy / OutSize;` | `texCoord = Position.xy;` |

对照 Java 侧（[补丁 :69-78](../../../refer/diff/50-51.patch#L69-L78)）：

```text
- BufferBuilder bufferBuilder = Tesselator.getInstance().begin(Mode.QUADS, DefaultVertexFormat.POSITION);
- bufferBuilder.addVertex(0.0F, 0.0F, 500.0F);            // 像素坐标 0..width、0..height
- bufferBuilder.addVertex(renderTarget.width, 0.0F, 500.0F);
- ...
- BufferUploader.drawWithShader(bufferBuilder.buildOrThrow());
+ VertexBuffer vertexBuffer = RenderSystem.getQuadVertices();   // 单位四边形，Position ∈ [0,1]
+ vertexBuffer.bind();
+ vertexBuffer.drawWithShader(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
+ VertexBuffer.unbind();
```

**判定：语义等价，但作者覆写必须改。** 旧 `.vsh` 拿到新环境下会把 `Position.xy`（此时是 [0,1]）直接当像素坐标用，`texCoord = Position.xy / OutSize` 会把整张贴图挤到屏幕左上不足一个像素的位置——**画面全错但不会报错**。反过来，原版 51 的 `.vsh` 在 50 上会画出放大的错误图形。两类文件互不兼容，且都**不阻断加载**，属静默失效。

### 2.3 零影响：鸡的模型几何未变

`ChickenModel.createBodyLayer()` 的 `LayerDefinition.create(meshDefinition, 64, 32)` 在 25w06a **保持不变**（对比 49→50 的牛：那里从 `64, 32` 改成 `64, 64`）。新增的 `ColdChickenModel` 是给寒冷变体的**新模型**，与温带鸡的 UV 无关。这就是鸡可以安全改名、而牛不行的根本差别。

### 2.4 零影响与新内容：其余资产

| 变化 | 位置 | 判定 |
| :--- | :--- | :--- |
| `cactus_flower` / `short_dry_grass` / `tall_dry_grass` 三个方块（blockstate / item / model / 贴图） | 25w06a 新增 | **新内容，不迁移**（红线 12） |
| `blue_egg` / `brown_egg` 两个物品（item 定义 + `textures/item/*.png`） | 25w06a 新增 | **新内容，不迁移**（红线 12） |
| `shaders/core/rendertype_world_border.{json,vsh,fsh}` + `CoreShaders` 常量 + `RenderStateShard` 项 | [补丁 :866](../../../refer/diff/50-51.patch#L866)、[:235-238](../../../refer/diff/50-51.patch#L235-L238) | **新内容，不迁移**：`WorldBorderRenderer` 从两条 `createWorldBorder(boolean)` 改为固定 `RenderType` + 缓存顶点缓冲 |
| `textures/item/wildflowers.png` 16×16 像素更新 | `7d75bff5bd` → `40d701749d` | 无资源包语义（原版自家贴图更新） |
| `textures/block/wildflowers.png` | 全程 `091e4843d3` 未变 | 无 |
| `lang/en_us.json` | 7119 → 7134 键（+15 / −0 / 改 0） | 纯新增键 |
| `LightTexture` / `CubeMap` 的 `BufferBuilder` → `VertexBuffer` | [补丁 :103-110](../../../refer/diff/50-51.patch#L103-L110) | 用的是内建程序，没有对应的 `shaders/post/*.vsh`，与资源包无关 |
| `CompiledShaderProgram` 新增 `MODEL_OFFSET` uniform 上传 | [补丁 :254-262](../../../refer/diff/50-51.patch#L254-L262) | 只对声明了该 uniform 的程序生效，旧包不声明则走 null 判断跳过 |

---

## 3. 子文档索引

本边界不建子文档：资源语义集中在 §2.1（鸡改名）与 §2.2（`.vsh` 顶点契约）两节。

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `textures/entity/chicken.png` → `chicken/temperate_chicken.png` | **是（B 类，字节相同）** | 无 | **缺口**：旧包覆写留在旧路径，25w06a 起 0 个消费者，鸡退回原版默认皮（作者画的鸡皮静默消失，`variant == null` 时显示缺失贴图） |
| `shaders/post/*.vsh` 的 `Position` 从像素坐标改 [0,1] | **是（A 类，语义需重写）** | 无 | **缺口**：作者覆写的这 6 个 `.vsh` 在新环境下把整张贴图压到左上角，画面全错且不报错；按「仍有消费者只是语义需重写」应**保留并提示**，不能删 |
| `shaders/core/rendertype_world_border.*` 新增 | 否（新内容） | — | 红线 12：不补齐、不伪造 |
| `cactus_flower` / `short_dry_grass` / `tall_dry_grass` / `blue_egg` / `brown_egg` | 否（新内容） | — | 红线 12：不补齐、不伪造 |
| `textures/item/wildflowers.png` 像素更新 | 否 | — | **pass-through 即完整**（作者覆写会整份顶替，与旧值无关） |
| 鸡模型几何（`64, 32` 不变） | 否 | — | **pass-through 即完整** |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64-L162) 的 `switch` **没有 `case 51`**，51 边界整体走 `default` 空操作。

测试：`src/test/java/top/syshub/viarp/convert/` 下共 30 个测试类，**没有 `IntermediateFormat51UpgradeTest`**。补 §4 第一行时必须同步新建，断言 `textures/entity/chicken.png` 被搬到 `chicken/temperate_chicken.png` 且**字节不变**。

命名空间纪律：第一行只钉 `assets/minecraft/textures/entity/chicken.png` 一个精确路径——鸡是原版实体，作者自定义命名空间下的同名文件不构成覆写、没有消费者。第二行是 A 类：`shaders/post/*.vsh` 的契约对所有引用这些文件的后处理链生效，所以诊断要按「文件是否存在于 `assets/<ns>/shaders/post/`」扫，而不是只扫 `minecraft`。

### 4.1 为什么鸡可做、牛不可做（跨边界对照）

| 项 | 猪（49→50） | 牛（49→50） | **鸡（50→51）** |
| :--- | :--- | :--- | :--- |
| 新旧图字节 | 相同 | 不同 | **相同** |
| 尺寸 | 64×64 不变 | 64×32 → 64×64 | **64×32 不变** |
| 模型 `LayerDefinition` | 不变 | `64,32` → `64,64` | **不变** |
| 结论 | 可做 | 不可自动处理 | **可做** |

三只动物在相邻两个边界里给出了三种组合，说明「改名」这个动作是否安全**只取决于新路径下那张图能不能直接顶替旧图**，与边界编号、与是不是「数据驱动」都无关。

---

## 5. 观察项

1. **`shaders/post/*.vsh` 的失效是静默的**：坐标空间换了，但 GLSL 编译通过、链加载成功、只是画出来是错的。这类变化**不能靠加载日志发现**，只能靠「新旧 `.vsh` 文本是否一致」这种静态比对。项目若要做诊断，应当对 `assets/*/shaders/post/*.vsh` 逐个比对关键行（`ProjMat * vec4(Position.xy` 与 `texCoord = Position.xy`），而不是等玩家反馈画面异常。
2. **同一次 Java 侧重构可能同时打到「无资源包影响」和「有资源包影响」两处**：本边界的 `BufferBuilder` → `VertexBuffer` 同时改了 `PostPass`（有对应 `.vsh`，有影响）与 `LightTexture` / `CubeMap`（用内建程序，无影响）。**判定必须落到「这个程序有没有可被覆写的 `.vsh` 文件」这一层**，不能按「改了几处顶点上传」计数。
3. **`shaders/core/` 在 51 仍在新增 `.json`**：本边界新增了 `rendertype_world_border.json`，而 51→52 立刻把全部 57 个 `.json` 删掉。**相邻两个边界的结论可以完全相反**，文档不能把「core 的 json」写成一条跨边界的通则。
4. **鸡的 `ColdChickenModel` 与牛的三套模型是同一套「变体模型分派」机制的延伸**：从 49→50 引入（牛）到 50→51 扩展（鸡），原版在逐步把所有农场动物的贴图与模型都搬进变体数据。**这类「逐个实体迁移」的变化会连续出现在多个边界上，规则粒度必须细到单实体。**
