# Format 51 → 52 源码级变更分析（25w06a → 25w07a）

本文档基于反混淆源码补丁 [refer/diff/51-52.patch](../../../refer/diff/51-52.patch)（**143 个客户端类文件**：111 改 + 15 新增 + 17 删除，共 **19530 行** diff、**463** 个 hunk、**+5561 / −7653**），结合 `25w06a` / `25w07a` 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量 sha1 比对与逐字节实测，梳理资源包格式从 **Format 51** 跃迁至 **Format 52** 的全部变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `25w06a` → `25w07a` 为锚点确认（[补丁 :8267-8272](../../../refer/diff/51-52.patch#L8267-L8272)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 51, data 66}` 与 `{resource 52, data 67}`（`world_version` `4313` → `4315`）。**Format 52 的首发快照就是 25w07a**（[refer/pack-version-changes.txt:48](../../../refer/pack-version-changes.txt#L48)）。*

**核心结论**

1. **本批四条边界里最大的一条（19530 行，是 51→52 之前三条之和的 3.2 倍）**，但资源包可见的变化高度集中在两项：**着色器/后处理管线去 JSON 化** 与 **`post_effect` 的 pass 从 `program` 拆成 `vertex_shader` + `fragment_shader`**。
2. **`shaders/core/` 与 `shaders/post/` 的 `.json` 全部删除，共 66 个文件**：core 124→67（删 57 个 `.json`，此后只剩 `.vsh`/`.fsh`）、post 24→15（删 9 个 `.json`）。原因是 `ShaderManager.prepare()` 的 `listResources("shaders", rl -> isProgram(rl) || isShader(rl))` 改成 `listResources("shaders", ShaderManager::isShader)`，并删掉了 `loadProgram` 与 `PROGRAM_ID_CONVERTER`（[补丁 :12387-12450](../../../refer/diff/51-52.patch#L12387-L12450)）——**`.json` 已无任何装载入口**，是典型的「无法消费即删」。
3. **`post_effect/*.json` 的 pass schema 换了，且改动是破坏性的**：`Pass` 从 `(programId, inputs, outputTarget, uniforms)` 变 `(vertexShaderId, fragmentShaderId, inputs, outputTarget, uniforms)`，`program` 一个必填字段拆成 `vertex_shader` + `fragment_shader` 两个必填字段；`Uniform` 从 `(name, values)` 变 `(name, type, values)`，`type` 必填、`values` 降为可选（[补丁 :9214-9257](../../../refer/diff/51-52.patch#L9214-L9257)）。**旧文件必然解析失败**。
4. **渲染管线定义从资源迁进代码常量**：`CoreShaders.java` 整类删除，新增 `RenderPipelines.java`（含 `pipeline/sky`、`pipeline/end_sky`、`pipeline/stars`、`pipeline/panorama` 与 `POST_PROCESSING_SNIPPET`）（[补丁 :8720-8733、:9394-9519](../../../refer/diff/51-52.patch#L8720-L8733)）。作者自建的 core 程序**不再有 JSON 定义可覆写**，只能通过 `.vsh`/`.fsh` 文件本身介入。
5. **`blockstates` 的 19 个文件改写是字段等价，零迁移**：逐份实测全是「删掉等于默认值的冗余字段」——11 个 trapdoor 删 `"y": 0`、6 个方块删 `"uvlock": false`（及 `y: 0`）、`pink_petals`/`wildflowers`/`leaf_litter` 删首档的 `flower_amount`/`segment_amount` 条件。codec 侧的字段名与缺省值**一个没变**（`Quadrant.CODEC.optionalFieldOf("y", Quadrant.R0)`、`Codec.BOOL.optionalFieldOf("uvlock", false)`，[补丁 :14862-14871](../../../refer/diff/51-52.patch#L14862-L14871)），全库 1106 份 blockstates 的 `y` 取值从 `{0,90,180,270}` 收窄到 `{90,180,270}`——这是 datagen 去掉默认值的全局行为。
6. **项目侧已有部分实现，但覆盖不全**：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L138-L143) 的 `case 52` 调用 `PostEffectUpgrades.apply` 与 `warnAssets`。`PostEffectUpgrades` 在 52 边界**只为 `invert.json` 与 `entity_outline.json` 建了已核对的 PassRule**，`creeper.json` 的规则只在 57 边界生效；**`blur.json`、`spider.json`、`transparency.json` 在任何边界都抛 `UnsupportedEffect`**，只 warn 保留原文件。
7. **66 个被删的 `.json` 目前没有任何清理实现**：项目的 `warnAssets(52, ..., "/shaders/core/", "/shaders/post/")` 只 warn 第一个命中项，**不删文件**。旧包里残留的这些 `.json` 已无装载入口（纯影子文件，不会导致加载失败），但也不会有任何效果。

---

## 1. 版本与格式跃迁事实（143 个文件全览）

按职责把补丁的 **143** 个文件划分为互斥的 **7 组**（`28 + 23 + 14 + 23 + 30 + 10 + 15 = 143`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 方块模型体系 | 28 | `renderer/block/**`：删 `BlockStateGenerator` / `Condition` / `Selector` / `Variant` / `VariantProperties` / `VariantProperty` / `BlockFaceUV` / `UnbakedBlockStateModel` / `BakedModel` / `DelegateBakedModel` / `ModelResourceLocation` / `SimpleBakedModel` / `AndCondition` / `OrCondition`；新增 `BlockModelDefinitionGenerator` / `ConditionBuilder` / `PropertyValueList` / `VariantMutator` / `CombinedCondition` / `BlockStateModel` / `SimpleModelWrapper` / `SimpleUnbakedGeometry` / `BlockStateDefinitions` / `ModelRenderProperties` / `QuadCollection` / `ResolvedModel` / `UnbakedGeometry` | 无（内部模型体系重写，`blockstates`/`models` 的 JSON 字段不变） |
| 资源与模型加载 | 23 | `resources/model/**`：`ModelBakery`、`ModelManager`、`ModelDiscovery`、`BlockStateModelLoader`、`MultiPartModel`、`WeightedVariants` 等随新体系改写 | 无 |
| 数据生成器 | 14 | `data/models/**`：`BlockModelGenerators`、`ItemModelGenerators`、`ModelProvider`、`blockstates/**` 生成器类跟进改名 | 无（只改生成代码，产物字段不变） |
| 渲染器核心 | 23 | 删 `CoreShaders` / `ShaderProgram` / `ShaderProgramConfig`；新增 `RenderPipelines` / `DepthTestFunction`；`ShaderManager`、`PostChain`、`PostChainConfig`、`PostPass`、`RenderType`、`RenderStateShard` 等 | **有**（见 §2.1 / §2.2 / §2.3） |
| 实体 / 贴图 / 物品渲染 | 30 | `renderer/entity/**`（12）、`renderer/texture/**`（11）、`renderer/item/**`（7） | 无（`CubeMap` 改用 `RenderType.panorama`，见 §2.4） |
| GUI | 10 | `gui/font/**`（5）、`gui/screens/**`（3）、`gui/GuiGraphics`、`gui/components/**` | 无 |
| 其它 | 15 | `Minecraft`、`Options`、`Screenshot`、`main/Main`、`multiplayer/**`（5）、`player/LocalPlayer`、`particle/**`（2）、`model/**`（3） | 无 |

> 注意：本补丁只覆盖 `net/minecraft/client/**`。**`post_effect` 的 schema 定义在 `PostChainConfig`（补丁内），但 `post_effect/*.json` 的实际内容要对 JAR 实测**——本文的所有 schema 判定都以 `c_25w06a.jar` 与 `c_25w07a.jar` 逐份读出的 JSON 为准。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w06a（format 51） | 25w07a（format 52） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `fa74b7a5065b02c94955fbd2690a3a6000c9a3dc` | `1077e46be47132c81e235d925c6f90881f319a0f` |
| 客户端 JAR 大小 | 28696840 B | 28697309 B |
| `version.json` 的 `pack_version` | `resource 51` / `data 66`（`world_version` 4313） | `resource 52` / `data 67`（`world_version` 4315） |
| JAR 内 `assets/` 条目数 | 9485 | **9419** |
| `assets/` 新增 / 删除 / 变更 | — | **+0 / −66 / 改 32** |
| `shaders/core/` | 124 文件（57 个 `.json` + `.vsh`/`.fsh`） | **67 文件，`.json` 归零** |
| `shaders/post/` | 24 文件（9 个 `.json` + 15 个 `.vsh`/`.fsh`） | **15 文件，`.json` 归零** |
| `shaders/include/` | 4（`fog`/`light`/`matrix`/`projection.glsl`） | 4（未变） |
| `post_effect/` | 6 文件（`blur`/`creeper`/`entity_outline`/`invert`/`spider`/`transparency`） | 6（同名，**全部改内容**） |
| `lang/en_us.json` 键数 | 7134 | 7134（**+0 / −0 / 改 0**） |

> 关键：这是本批唯一一个 **`assets/` 条目净减少**的边界（−66）。它和 48→49 的「文件数不变、内容全换」正好相反——**这次是实打实的删除，而且删的全是 `.json` 程序定义**。判定必须回答「删掉之后旧包里的同名文件还有没有人读」，答案是「没有」（见 §2.1）。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 删除 57（core） | `shaders/core/` 下全部 `.json`：`blit_screen`、`lightmap`、`particle`、`position`、`position_color`、`position_color_lightmap`、`position_color_tex_lightmap`、`position_tex`、`position_tex_color` 与全套 `rendertype_*` | 程序定义进 `RenderPipelines` 代码常量；见 §2.1 |
| 删除 9（post） | `shaders/post/{bits,blit,box_blur,color_convolve,entity_outline,entity_outline_box_blur,invert,spider,transparency}.json` | 链定义并入 `post_effect/*.json` 的 pass；见 §2.2 |
| 变更 6（post_effect） | `post_effect/{blur,creeper,entity_outline,invert,spider,transparency}.json` | `program` 拆成 `vertex_shader` + `fragment_shader`；`uniform` 补 `type`；见 §2.2 |
| 变更 19（blockstates） | `acacia_trapdoor`、`bamboo_fence`、`bamboo_fence_gate`、`bamboo_trapdoor`、`birch_trapdoor`、`brown_mushroom_block`、`cherry_trapdoor`、`chiseled_bookshelf`、`crimson_trapdoor`、`jungle_trapdoor`、`leaf_litter`、`mangrove_trapdoor`、`mushroom_stem`、`pale_oak_trapdoor`、`pink_petals`、`red_mushroom_block`、`spruce_trapdoor`、`warped_trapdoor`、`wildflowers` | 删等于默认值的冗余字段；**字段等价，零迁移**（见 §2.5） |
| 变更 5（shader 源码） | `shaders/core/rendertype_end_portal.{vsh,fsh}`、`shaders/post/{bits,box_blur,color_convolve}.fsh` | 见 §2.3 |
| 变更 2（贴图） | `textures/entity/cow/{brown,red}_mooshroom.png` | 64×64 纯像素更新（`5364feed12` → `f59383ca44`），与 49→50 的尺寸变化不同 |

---

## 2. 变更分类与红线 12 判定

§2.1–§2.3 属 **A 类（跨命名空间解析结构变化 / 装载入口消失）**：`shaders/` 与 `post_effect/` 的解析规则由 Java 侧 codec 与 `listResources` 谓词决定，对所有命名空间一视同仁。§2.5 的 `blockstates` 属 **B 类**（原版内容自身的冗余字段清理），必须钉死 `assets/minecraft/` 精确路径。

### 2.1 A 类（无法消费即删）：`shaders/core/*.json` 与 `shaders/post/*.json`

| 层 | 25w06a（format 51） | 25w07a（format 52） |
| :--- | :--- | :--- |
| 扫描谓词 | `resourceManager.listResources("shaders", rl -> isProgram(rl) \|\| isShader(rl))` | `resourceManager.listResources("shaders", ShaderManager::isShader)` |
| `isProgram` | `PROGRAM_ID_CONVERTER`（`FileToIdConverter.json("shaders")`）匹配 | **方法删除** |
| `isShader` | `Type.byLocation(rl) != null \|\| rl.getPath().endsWith(".glsl")` | **不变** |
| 程序定义来源 | 从资源包读 `shaders/<id>.json` → `ShaderProgramConfig` | `RenderPipelines` 里的 `RenderPipeline` 常量（代码内） |
| `loadProgram` | 存在，加载并解析 `ShaderProgramConfig` | **整方法删除**（[补丁 :12420-12450](../../../refer/diff/51-52.patch#L12420-L12450)） |
| 失败信息 | `"#Failed to parse shader config at {}"` | 该分支随 `loadProgram` 一起消失 |

**判定：无法消费即删。** 52 的 `ShaderManager.prepare()` 只收 `.vsh`/`.fsh`/`.glsl`，`shaders/**/*.json` **没有任何装载入口**。旧包里残留的这些文件既不会被读、也不会导致加载失败，是纯影子文件——按项目口径应当在迁移时**删除并逐条警告由原版接管**。作者的视觉意图（自定义 uniform 默认值、blend 设置）已无处安放，只能通过改写 `.vsh`/`.fsh` 实现。

### 2.2 A 类（破坏性 schema）：`post_effect/*.json` 的 pass 拆分与 uniform 类型

| 字段 | 25w06a（format 51） | 25w07a（format 52） |
| :--- | :--- | :--- |
| `Pass` record | `(ResourceLocation programId, List<Input> inputs, ResourceLocation outputTarget, List<Uniform> uniforms)` | `(ResourceLocation vertexShaderId, ResourceLocation fragmentShaderId, List<Input> inputs, ResourceLocation outputTarget, List<Uniform> uniforms)` |
| pass 的着色器字段 | `ResourceLocation.CODEC.fieldOf("program")`（**必填一个**） | `fieldOf("vertex_shader")` + `fieldOf("fragment_shader")`（**必填两个**） |
| `Uniform` record | `(String name, List<Float> values)` | `(String name, String type, Optional<List<Float>> values)` |
| uniform 的类型 | 无 | `Codec.STRING.fieldOf("type")`（**必填**），`Type.CODEC.byName(...)` 解析 |
| uniform 的值 | `Codec.FLOAT.sizeLimitedListOf(4)`（必填） | `optionalFieldOf("values")`（**可选**） |
| `PostChain.load` | 4 参（含 `ShaderManager`） | 5 参，增加 `ResourceLocation` |

六份原版 `post_effect` 的逐份实测：

| 文件 | pass 数 | `program` 拆分结果 | uniform 变化 | 项目 `PostEffectUpgrades` 是否覆盖 |
| :--- | :--- | :--- | :--- | :--- |
| `invert.json` | 2 | `invert` → `blit` + `invert`；`blit` → `blit` + `blit` | `InverseAmount` 补 `float`；`blit` pass 新增 `ColorModulate` `vec4` 默认 `[1,1,1,1]` | **已核对**（52） |
| `entity_outline.json` | 4 | `entity_outline` → `sobel` + `entity_sobel`；`entity_outline_box_blur` 两遍 → `blur` + `entity_outline_box_blur`；`blit` → `blit` + `blit` | `BlurDir` 补 `vec2`；`blit` 新增 `ColorModulate` | **已核对**（52） |
| `creeper.json` | 2 | `color_convolve` → `sobel` + `color_convolve`；`bits` → `sobel` + `bits` | `RedMatrix`/`GreenMatrix`/`BlueMatrix` 补 `vec3`；`Resolution`/`MosaicSize` 补 `float` | **只在 57 边界核对**，52 抛 `UnsupportedEffect` |
| `blur.json` | 6 | `box_blur` → `blur` + `box_blur` | `BlurDir` 补 `vec2`，新增 `Radius` `float`；旧 `RadiusMultiplier` 消失 | **无规则**（抛 `UnsupportedEffect`） |
| `spider.json` | 5 | `spider` → `rotscale` + `spiderclip` | 补 `InRotation` `float` 默认 0；`blit` 新增 `ColorModulate` | **无规则**（抛 `UnsupportedEffect`） |
| `transparency.json` | 1 | `transparency` → 拆成顶点+片元 | 补 `type` | **无规则**（抛 `UnsupportedEffect`） |

**判定：旧文件必然解析失败，但失败是「静默」的。** `PostChain` 的解析失败仍被调用方 `catch` 成日志（`"Failed to parse post chain at {}"`、`"Failed to load post chain: {}"`），**不阻断资源包加载**，只是该后处理效果不生效。按项目口径属「仍有消费者、只是语义需重写」⇒ **保留并提示**，不能删——`post_effect/` 目录本身在 52 依然被 `POST_CHAIN_ID_CONVERTER = FileToIdConverter.json("post_effect")` 消费。

### 2.3 A 类（契约变化）：5 个 shader 源文件

| 文件 | 变化 | 影响 |
| :--- | :--- | :--- |
| `shaders/core/rendertype_end_portal.vsh` | 新增 `#moj_import <minecraft:fog.glsl>`、`uniform int FogShape;`、`out float vertexDistance;` 与 `vertexDistance = fog_distance(Position, FogShape);` | 末地传送门开始受雾影响 |
| `shaders/core/rendertype_end_portal.fsh` | 新增 `fog.glsl` import 与 `FogStart`/`FogEnd`/`FogColor`；`uniform int EndPortalLayers` 删除、改用常量 `PORTAL_LAYERS`；末行改 `fragColor = linear_fog(vec4(color, 1.0), vertexDistance, FogStart, FogEnd, FogColor);` | 覆写者若引用 `EndPortalLayers` 会编译失败 |
| `shaders/post/bits.fsh` | `uniform float Saturation;` → `const float Saturation = 1.5;` | uniform 被固化为常量 |
| `shaders/post/box_blur.fsh` | 删 `uniform float RadiusMultiplier;`，`round(Radius * RadiusMultiplier)` → `round(Radius)` | 对应 `blur.json` 删掉 `RadiusMultiplier` |
| `shaders/post/color_convolve.fsh` | 删 `Gray`/`Offset`/`ColorScale`/`Saturation` 四个 uniform，改 `const vec3 Gray` 与 `const float Saturation = 1.8`，并删掉 `OutColor = (OutColor * ColorScale) + Offset;` | 对应 `creeper.json` 只保留三个矩阵 uniform |

**判定：语义需重写，保留并提示。** 这 5 个文件在 52 仍被正常编译（`.vsh`/`.fsh` 的装载入口没变），但**引用被删 uniform 的作者覆写会编译失败**，而不引用它们的覆写则行为不变。

### 2.4 零影响：`CoreShaders` 删除与 `RenderPipelines` 新增

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `CoreShaders.java` 整类删除 | [补丁 :8720-8733](../../../refer/diff/51-52.patch#L8720-L8733) | 它只是「程序 id → `ShaderProgram`」的常量表；程序定义改由 `RenderPipelines` 提供，`.vsh`/`.fsh` 的路径规则不变 |
| `RenderPipelines.java` 新增（含 `pipeline/sky`、`end_sky`、`stars`、`panorama`、`POST_PROCESSING_SNIPPET`） | [补丁 :9394-9519](../../../refer/diff/51-52.patch#L9394-L9519) | 代码内常量，没有对应的资源文件路径 |
| `preloadForStartup` 从 `CoreShaders.*` 改 `RenderPipelines.GUI` / `GUI_OVERLAY` / `GUI_TEXTURED_OVERLAY` | [补丁 :8869-8873](../../../refer/diff/51-52.patch#L8869-L8873) | 预加载清单改用新常量，加载的仍是同名 `.vsh`/`.fsh` |
| `ShaderManager.SHADER_INCLUDE_PATH` 由 `public` 改 `private` | [补丁 :12372-12374](../../../refer/diff/51-52.patch#L12372-L12374) | 值仍是 `"shaders/include/"`，include 路径规则不变 |
| `CubeMap` 改用 `RenderType.panorama`、`LevelRenderer` 的 `renderDarkDisc()` 去参 | [补丁 :10094-10102、:9004-9005](../../../refer/diff/51-52.patch#L10094-L10102) | 纯 Java 侧调用点改写；全景图的文件路径规则（`<base>_0.png` … `_5.png`）未变 |

### 2.5 B 类（字段等价，零迁移）：19 个 `blockstates`

| 组 | 文件数 | 删除的字段 | 说明 |
| :--- | :--- | :--- | :--- |
| 活板门 | 11 | `apply` 里的 `"y": 0` | `y` 的 codec 缺省值就是 `Quadrant.R0`（[补丁 :14862-14871](../../../refer/diff/51-52.patch#L14862-L14871)）；全库 1106 份 blockstates 的 `y` 取值从 `{0,90,180,270}` 收窄到 `{90,180,270}` |
| 栅栏 / 蘑菇块 / 书架 | 6 | `"uvlock": false`（部分另删 `y: 0`） | `uvlock` 的缺省值就是 `false`；`uvlock: true` 全部保留 |
| 花床 / 落叶层 | 3 | `when` 里首档 `"flower_amount": "1\|2\|3\|4"` / `"segment_amount": "1\|2\|3\|4"` | 三份各 16 个 multipart 条目，只有前 4 条（四向 facing + 首档）删掉数量条件；`"2\|3\|4"`、`"3\|4"`、`"4"` 等其余档**全部保留** |

`BlockModelDefinition` 与 `Variant` 的 codec 在本次**同步重写**（`record BlockModelDefinition(Map<String, MultiVariant> variants, Optional<Definition> multiPart)`、`record Variant(ResourceLocation modelLocation, SimpleModelState modelState, int weight)`），但字段名与缺省值一个没变：`variants` 仍 `optionalFieldOf("variants", Map.of())`、`multipart` 仍 `optionalFieldOf("multipart")`、`model` 仍 `fieldOf("model")`、`weight` 仍 `optionalFieldOf("weight", 1)`、`when` 仍 `optionalFieldOf("when")`、`apply` 仍 `fieldOf("apply")`（[补丁 :13750-13761、:14798-14803、:15428-15434](../../../refer/diff/51-52.patch#L13750-L13761)）。`KeyValueCondition.Terms.CODEC` 仍是 `Codec.withAlternative(Codec.STRING, LEGACY_REPRESENTATION_CODEC)`，**旧版的数字/布尔写法依旧被接受**。

**判定：字段等价，零迁移。** 19 个文件的差异只是原版 datagen 不再显式写出等于默认值的字段；旧包覆写在新 codec 下解析结果与匹配结果**完全相同**。**不要为这些差异写改写规则**——那会改动作者文件却改变不了任何呈现。

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [shader-pipeline-migration.md](shader-pipeline-migration.md) | 57 + 9 个 `.json` 的逐份清单、`ShaderManager` 装载入口前后对照、六份 `post_effect` 的 pass 逐份拆解表、`PostEffectUpgrades` 的 PassRule 与拒绝条件、为什么 blur/spider/transparency 必须 warn 而非强改 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `shaders/core/*.json`（57 份）删除 | 是（无法消费即删） | `warnAssets(52, ..., "/shaders/core/")` 只 warn 第一条命中，**不删** | **缺口**：文件已无装载入口，残留不会导致加载失败但也不产生效果；按「无法消费即删」应删除并逐条警告 |
| `shaders/post/*.json`（9 份）删除 | 是（无法消费即删） | 同上（`"/shaders/post/"` 前缀） | **缺口**：同上 |
| `post_effect/invert.json` 的 `program` 拆分 | 是 | **已实现**：`PostEffectUpgrades` 的 `INVERT` + `BLIT` 两条 PassRule，重写 `vertex_shader`/`fragment_shader`、补 `ColorModulate` 默认值 | **已实现**（`PostEffectUpgrades.migrate`，[PostEffectUpgrades.java:106-121](../../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L106-L121)） |
| `post_effect/entity_outline.json` 的 `program` 拆分 | 是 | **已实现**：`SOBEL` + `OUTLINE_BLUR` + `BLIT` 三条 PassRule，external target 为 `minecraft:entity_outline` | **已实现** |
| `post_effect/blur.json` | 是 | 无 PassRule ⇒ 抛 `UnsupportedEffect`，warn 保留原文件 | **缺口**：旧文件在 52 解析失败、该后处理效果静默失效；按「保留并提示」当前行为的**方向正确**（不删、不改错），但没有任何自动等价 |
| `post_effect/spider.json` | 是 | 同上 | **缺口**：同上 |
| `post_effect/transparency.json` | 是 | 同上 | **缺口**：同上 |
| `post_effect/creeper.json` | 是 | 规则只在 `boundary == 57` 生效，52 边界抛 `UnsupportedEffect` | **缺口（已知）**：需要为 52 边界补 `COLOR` + `BITS` 两条规则的准入判断 |
| 5 个 shader 源文件（端传送门雾化、四个 uniform 固化） | 是（语义需重写） | 无 | **缺口**：引用被删 uniform 的作者覆写会编译失败 |
| 19 个 `blockstates` 冗余字段删除 | 否 | — | **pass-through 即完整**（字段等价，实测 + codec 双向印证） |
| `CoreShaders` 删除 / `RenderPipelines` 新增 / `SHADER_INCLUDE_PATH` 降级可见性 | 否 | — | pass-through 正确 |
| `textures/entity/cow/{brown,red}_mooshroom.png` 像素更新 | 否 | — | **pass-through 即完整**（作者覆写整份顶替） |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L138-L143) 的 `case 52` 先调 `PostEffectUpgrades.apply(entered, workspace)`，再 `warnAssets(workspace, 52, "vanilla migrated to rendering pipeline; custom shaders must check separate shader fields and includes", "/shaders/core/", "/shaders/post/")`。`PostEffectUpgrades.apply` 的准入是 `entered.minor() != 0 || (boundary != 52 && boundary != 57)`（[PostEffectUpgrades.java:41-43](../../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L41-L43)），只扫 `assets/[^/]+/post_effect/.+\.json`，属 A 类跨命名空间。

测试：`src/test/java/top/syshub/viarp/convert/` 下共 30 个测试类，**没有 `IntermediateFormat52UpgradeTest`**。`PostEffectUpgrades` 的 invert / entity_outline 两条路径目前**没有单元测试覆盖**，这是本边界最该补的一块。

### 4.1 `PostEffectUpgrades` 的覆盖边界（逐条核实）

| 分派条件 | 目标文件 | PassRule 序列 | external target | 是否在 52 生效 |
| :--- | :--- | :--- | :--- | :--- |
| `EFFECTS + "invert.json"` | `assets/minecraft/post_effect/invert.json` | `INVERT` + `BLIT` | `minecraft:main` | **是** |
| `EFFECTS + "entity_outline.json"` | `assets/minecraft/post_effect/entity_outline.json` | `SOBEL` + `OUTLINE_BLUR` + `BLIT` | `minecraft:entity_outline` | **是** |
| `boundary == 57 && EFFECTS + "creeper.json"` | `assets/minecraft/post_effect/creeper.json` | `COLOR` + `BITS` | `minecraft:main` | **否**（仅 57） |
| 其它一切 | — | — | — | 抛 `UnsupportedEffect("no verified vanilla pass graph at this boundary")` |

拒绝条件（全部 `UnsupportedEffect` + `workspace.warn(... + "; retaining original file")`，保留原文件）：

| 条件 | 行号 |
| :--- | :--- |
| `pack.mcmeta` 含 `filter` 或读不出 ⇒ 任何需迁移的 effect 直接拒 | `:60-63`、`:77-79` |
| effect 出现 `targets`/`passes` 之外的键 | `:122-125` |
| targets 不是「空对象」的 fullscreen target、id 重复、或等于 external | `:136-139` |
| inputs 不是恰好 1 个、`sampler_name != "In"`、引用未就绪 target、`use_depth_buffer` 为 true | `:185-198` |
| pass 用到了包内自带的 shader / program / include | `:151-156` |
| 最后一个 pass 不写回 external target | `:159-161` |
| shader 对未核对，或 pass 混用两种 schema | `:182` |
| uniform 名/宽度/类型不符或重复 | `:211-221` |
| 52 边界缺省值无法由 `Slot.vanillaDefault` 补齐 | `:226-228` |

### 4.2 为什么 blur / spider / transparency 不能强改

这三份的 PassRule 里**没有对应的条目**，所以必然落到 `:120` 抛 `UnsupportedEffect`。这不是遗漏，而是设计上的保守：

1. `blur.json` 的旧 schema 里有 `RadiusMultiplier`，52 把它拆成独立的 `Radius` uniform 并让第 3/4/5/6 个 pass **不再带 `values`**——要正确迁移必须知道每个 pass 在旧版实际用了什么乘数，而那只存在于原版旧的 box_blur 实现里，不在 JSON 中。
2. `spider.json` 的旧 `spider` 程序在 52 拆成 `rotscale` + `spiderclip`，并**新增**了 `InRotation` uniform（默认 0）。旧的单程序语义无法从 JSON 推出等价的两段式写法。
3. `transparency.json` 的 pass 只有 1 个，但其 shader 拆分后没有已核对的原版闭包可依据。

强改的后果是**画面错但加载成功**——比保留原文件（该效果静默失效、其余画面正常）更糟。所以当前实现「抛异常 + warn + 保留原文件」是正确方向，缺口在于「没有替代方案」，而不是「逻辑写错了」。

### 4.3 66 个被删 `.json` 的清理缺口

`warnAssets` 的行为（[IntermediatePackUpgrades.java:736-750](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L736-L750)）是：遍历 `workspace.files()`，用 `MigrationTables.assetPath(file)` 抹掉 `assets/<ns>/` 前缀，pattern 以 `/` 结尾时判 `("/" + path).startsWith(pattern)`，**命中第一条就 `warn` 并 return**。

也就是说，一个同时在 `shaders/core/` 与 `shaders/post/` 下都有 `.json` 的旧包，只会收到**一条**警告，而且文件一个都不会被删。按「无法消费即删」的口径，这里缺的是：

1. 遍历 `assets/<ns>/shaders/core/*.json` 与 `assets/<ns>/shaders/post/*.json`，逐个删除并各发一条 `warn`（而不是整体只报第一条）。
2. 删除的依据必须写进警告文本：这些文件在 52 已无装载入口。

---

## 5. 观察项

1. **「净删除 66 个文件」是四种边界里最干净的一种缺口形态**：文件数变化本身就能触发审查，不像 48→49 的「改内容不改文件数」需要逐字节验证。但它的**后果反而是最轻的**——残留文件不会导致加载失败，只是纯粹无效。这说明「变化大」和「风险高」在本项目里几乎不相关，**判定必须按后果分级，不能按 diff 规模分级**。
2. **同一次重构里，「装载入口消失」与「schema 破坏」要分开处置**：`shaders/**/*.json` 是前者（删掉即可，反正没人读），`post_effect/*.json` 是后者（必须保留 + 重写，因为目录还在被消费）。两类文件都在同一个边界、同一批 diff 里，处置却完全相反。**判断依据只有一个：目标版本还有没有代码去读这个路径。**
3. **原版用「datagen 不再写默认值」制造了大量假差异**：19 个 blockstates 的改写量看起来不小，实测全是消去 `y: 0` / `uvlock: false` / 首档条件。这类变化的识别方法很固定——**看 codec 里的 `optionalFieldOf` 缺省值是否等于被删掉的值**，等则零影响。全库 `y` 取值集合从 `{0,90,180,270}` 收窄到 `{90,180,270}` 是这条判断的旁证：如果真是语义变化，不可能整个原版资产整齐地只掉这一个值。
4. **「有核对图」是这个项目里最有价值的一类资产**：`PostEffectUpgrades` 只对 invert / entity_outline（以及 57 的 creeper）建规则，靠的不是通用推断，而是**逐 pass 核对过原版闭包**。其余三份宁可抛异常也不猜。这条纪律应当显式写进贡献指南：**没有核对图的迁移规则，宁可不写。**
5. **`creeper.json` 的规则挂在 57 而不是 52 是个待确认点**：补丁里 creeper 的 `program` 在 52 就已经拆分了（`color_convolve` + `bits` 都变成了 `sobel` 顶点 + 自身片元），但项目只在 `boundary == 57` 时才允许这两条规则生效。如果 52 的 creeper 拆分形态与 57 完全一致，这里可以放开；如果 57 又改了一次（例如 include 依赖变化），则当前写法正确。**这一点需要 lead 用 52 与 57 的实际 `creeper.json` 对齐后再定。**
