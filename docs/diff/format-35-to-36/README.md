# Format 35 → 36 源码级变更分析（24w33a → 24w34a）

本文档基于反混淆源码补丁 [refer/diff/35-36.patch](../../../refer/diff/35-36.patch)（**91 个客户端类文件**：80 改 + 9 新增 + 2 删除，共 **7699 行** diff、**259** 个 hunk、**+2213 / −2874**），结合 `24w33a` / `24w34a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对、逐目录清单与逐文件字节比较、`.class` 常量池字符串扫描与 `javap` 反汇编，梳理资源包格式从 **Format 35**（`24w33a`）跃迁至 **Format 36**（`24w34a` 起）的客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w33a"` → `"24w34a"` 为锚点确认（[补丁 :776-777](../../../refer/diff/35-36.patch#L776-L777)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 35, data 49}` 与 `{resource 36, data 50}`（`world_version` `4058` → `4060`）。**Format 36 的首发快照就是 24w34a**（[refer/pack-version-changes.txt:32](../../../refer/pack-version-changes.txt#L32)）；同属 pack 36 的 `24w34a` → `24w35a` 变更见 [format-36-to-37/README.md](../format-36-to-37/README.md#附录-a24w34a--24w35a同-pack-36-内部)。*

**核心结论**

1. **这是着色器管线的一次整体重排，而不是字段微调**：`EffectInstance` / `ShaderInstance` 两个类整体删除（−448 / −533 行），新增 `ShaderManager`（+457）`CompiledShaderProgram`（+294）`CoreShaders`（+88）`ShaderDefines`（+100）`ShaderProgram`（+11）`ShaderProgramConfig`（+54），一切着色器资源都改为「ResourceManager 目录枚举 + `FileToIdConverter` 转 id」的装载方式（[补丁 :5648-5649](../../../refer/diff/35-36.patch#L5648-L5649)）。
2. **两个目录同时换位**：`assets/minecraft/shaders/program/*` 的 24 个文件原样搬到 `shaders/post/*`（文件名集合完全相同、14 个字节相同），后处理**链**从 `shaders/post/*.json` 搬到 `post_effect/*.json`（[补丁 :5649](../../../refer/diff/35-36.patch#L5649)）。⇒ 同一个路径 `shaders/post/<stem>.json` 在 35 是「链」、在 36 是「stage 配置」，**语义在同路径上翻转**。
3. **后处理链只是换了一种引用形式，schema 没变**：六条链（blur/creeper/entity_outline/invert/spider/transparency）新旧逐字段比对，`targets` / `inputs` / `output` / `uniforms` **全部相等**，唯一差异是每个 pass 的 `"name": "<stem>"` → `"program": "minecraft:post/<stem>"`（[补丁 :4046-4056](../../../refer/diff/35-36.patch#L4046-L4056)）。34→35 那次才是 schema 重写，本边界不是。
4. **`core/*.json` 的 `vertex`/`fragment` 从裸名改为资源位置，这是本边界最容易崩游戏的一条**：55 个共同 core JSON 全部被改写，其中 28 个指向 `minecraft:core/<同 stem>`、25 个被重定向到 4 个新的通用程序（`core/terrain` / `core/entity` / `core/glint` / `core/gui`）、2 个特例（`lightmap` 的 vertex 是 `core/blit_screen`，`rendertype_end_gateway` 两字段都是 `core/rendertype_end_portal`）。旧包覆写这些 JSON 时写的是裸名，36 会把它解析成 `minecraft:<stem>` 并去找 `shaders/<stem>.vsh`（**缺了 `core/`**），而 core 程序在 `apply()` 里全部预编译、失败即 `throw new RuntimeException("Failed to load required shader programs: ...")`（[补丁 :5861](../../../refer/diff/35-36.patch#L5861)）⇒ **资源重载直接崩**，不是静默失效。
5. **56 个 core 阶段文件被删，27 个 stem 的程序被合并进 4 个通用程序**：terrain 组合并了 5 个区块 stem、entity 组合并了 12 个实体 stem、glint 组 4、gui 组 4；原先硬编码在各 `.fsh` 里的差异（`color.a < 0.1`、overlay 混合、emissive）改由 `defines` 区分 —— 14 个 core JSON 新增 `defines` 块，`ALPHA_CUTOUT` 的值就是原来的阈值（`rendertype_cutout` 0.1、`rendertype_cutout_mipped` 0.5）。⇒ 覆写被合并 stem 的 `.vsh`/`.fsh` 在 36 里**没有任何程序会去编译它**（有文件、无消费者）。
6. **`#moj_import` 允许带命名空间，但裸名仍然可用**：新版 `applyImport` 先 `ResourceLocation.parse(string)` 再 `withPrefix("shaders/include/")`（[补丁 :5735](../../../refer/diff/35-36.patch#L5735)，`javap` 确认 `withPrefix` 只把前缀拼到 path 前、namespace 保持 `minecraft`），所以 `<fog.glsl>` 与 `<minecraft:fog.glsl>` 解析到同一个 `minecraft:shaders/include/fog.glsl`。⇒ 27 个保留路径的 core 阶段文件那一行改动是**规范化而非破坏性变更**，所以旧包覆写含裸名 import 的 GLSL 仍能编译 —— 这一条**不构成迁移项**，项目不加任何改写与告警。
7. **死文件的判据在 36 第一次变成「有定义、无消费者」而不是「解析失败」**：旧 `shaders/program/**` 的 24 个文件在 36 仍会被 `ShaderManager.prepare` 扫到（`listResources("shaders", ...)` 只看后缀不看目录，`.json` 即 program），只是没有任何原版代码按 `program/<stem>` 取用它（34a 全部 `.class` 的字符串里 `"shaders/program/"` 0 命中）。⇒ 属「有定义、无消费者」的死文件；项目按「无法消费即删」把整个目录搬到 `shaders/post/`（同名冲突则删除并告警），让原版 stage 配置不再被遮蔽。
8. **旧后处理链文件残留是「不崩但会吃掉原版 stage 配置」**：`entity_outline` / `invert` / `spider` / `transparency` 四个路径在 34a 被原版改写成 stage 配置；作者包里的同名旧链文件会占住这个 id，`loadProgram` 因缺必填 `vertex`/`fragment` 解析失败只记一条 error（[补丁 :5805](../../../refer/diff/35-36.patch#L5805)），但原版同名条目已被包优先级挤掉 ⇒ `post/<stem>` 程序缺失 ⇒ 依赖它的链在 `createPass` 抛 `"Shader '<id>' could not be loaded"`（[补丁 :3876](../../../refer/diff/35-36.patch#L3876)）。`transparency` 这一条会走到 `LevelRenderer.getTransparencyChain` 的 `emergencySaveAndCrash`（单包时，[补丁 :3110](../../../refer/diff/35-36.patch#L3110)）；`entity_outline` / `spider` 只让效果静默失效。
9. **迁移实现对比：八项缺口已全部补齐**。节点 `36` 收录在 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L113-L116) 的 `case 36` 只调用 [Shader36Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java)（542 行），六步依次完成：core 程序 id 命名空间化与 25 套合并 + `defines`、六条链搬到 `post_effect/` 并改写 `program`、`shaders/program/**` 搬进 `shaders/post/`、stage 配置 id 命名空间化、两个退役 core 定义与死 stage 删除。用真实 33a 全量 shader 树跑一遍 → 36，**55/55 core JSON 与 6/6 后处理链与 34a 官方文件逐键相同**。逐项对照与全量映射表见 [shader-pipeline-migration.md](shader-pipeline-migration.md)。

---

## 1. 版本与格式跃迁事实（91 个文件全览）

按职责把 [refer/diff/35-36.patch](../../../refer/diff/35-36.patch) 的 **91** 个文件划分为互斥的 **3 组**（`26 + 13 + 52 = 91`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 着色器管线 | 26 | `Minecraft`、`gui/components/DebugScreenOverlay`、`particle/ParticleRenderType`、`renderer/{CloudRenderer,CompiledShaderProgram,CoreShaders,CubeMap,EffectInstance,GameRenderer,LevelRenderer,LevelTargetBundle,LightTexture,PostChain,PostChainConfig,PostPass,RenderStateShard,RenderType,ScreenEffectRenderer,ShaderDefines,ShaderInstance,ShaderManager,ShaderProgram,ShaderProgramConfig,SkyRenderer,WeatherEffectRenderer,WorldBorderRenderer}` | **有**（§2.1 – §2.4） |
| 区块与剔除引擎 | 13 | `KeyboardHandler`、`multiplayer/ClientChunkCache`、`renderer/{Octree,SectionOcclusionGraph,ViewArea}`、`block/ModelBlockRenderer`、`block/model/BakedQuad`、`chunk/{CompileTaskDynamicQueue,RenderChunkRegion,SectionRenderDispatcher}`、`culling/Frustum`、`debug/{DebugRenderer,OctreeDebugRenderer}` | 无（§2.5） |
| 其余客户端 | 52 | `Options`、`GuiGraphics`、`components/AbstractWidget`、`screens/**`、`model/**`、`multiplayer/**`、`player/**`、`renderer/entity/**`（14 个渲染器 + `PlayerRenderer`）、`entity/state/**`、`item/ItemProperties`、`texture/TextureManager`、`resources/model/Material`、`resources/sounds/**` 等 | 无（§2.5） |

> 注意：**本补丁同样只覆盖 `net/minecraft/client/**` 一侧**（91 个文件的路径前缀全部是 `net/minecraft/client/`）。共享侧的 `ResourceLocation` / `FileToIdConverter` / `CompiledShader` / `GlslPreprocessor` 不在补丁里，涉及它们时本文一律用 34a JAR 的 `javap` 反汇编交叉验证（§2.6）。

### 1.1 两个快照的资产与版本比对

| 项目 | 24w33a（format 35） | 24w34a（format 36） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `376d3cee0b5043b11163dfac67f0a6197c3e97bc` | `f252db3368f588fa8c946dcbeed712bfe109e816` |
| 客户端 JAR 大小 | 27245042 B | 27253136 B |
| `version.json` 的 `pack_version` | `resource 35` / `data 49`（`world_version` 4058） | `resource 36` / `data 50`（`world_version` 4060） |
| JAR 内 `assets/` 条目数 | 8459 | 8411 |
| `assets/minecraft/` 条目数 | 8458 | 8410 |
| `assets/` 新增 / 删除 / 变更 | — | **34 / 82 / 88** |
| `shaders/` 文件总数 | 202 | 148 |
| `shaders/core` JSON 数 / 文件总数 | 57 / 168 | 55 / 120 |
| `shaders/post` 文件数 | 6（全是链） | 24（9 个 stage 配置 + 15 个 GLSL） |
| `shaders/program` 文件数 | 24 | **0**（目录消失） |
| `post_effect` 文件数 | 0（目录不存在） | 6（全是链） |
| `shaders/include` `.glsl` 数 | 4 | 4（字节相同） |
| `atlases` 文件数 | 14 | 14（无变化） |

> 关键：本边界的资产差分**几乎全部集中在着色器上**（新增 34 / 删除 82 / 变更 88 里，着色器占 34 / 82 / 86），非着色器变更只有 `models/block/template_torch.json` 与 `textures/entity/blaze.png` 两条（属其它边界，本组只登记不判定）。另一个必须先看内容再看增删的理由：`shaders/post` 前后都是「一批 `.json`」，从 6 个变 24 个，只数总数会得出「只是变多了」的错误结论 —— 实际是**目录换了角色**。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 6 | `post_effect/{blur,creeper,entity_outline,invert,spider,transparency}.json` | 六条后处理链的新家（§2.1）。原版新增，**项目不创建这些文件**，只把作者在 `shaders/post/` 的链**挪**过来 |
| 新增 8 | `shaders/core/{entity,glint,gui,terrain}.{vsh,fsh}` | 四对通用程序，合并 25 个 stem（§2.3）。**原版新增内容，红线 12 不补齐**：旧包不可能有这 8 个文件，项目的动作只是把作者的 JSON 指过去并补 `defines` |
| 新增 20 | `shaders/post/` 下 5 个 stage 配置 JSON（`bits`、`blit`、`box_blur`、`color_convolve`、`entity_outline_box_blur`）与 15 个 GLSL（`bits.fsh`、`blit.{vsh,fsh}`、`invert.{vsh,fsh}`、`blur.vsh`、`box_blur.fsh`、`color_convolve.fsh`、`entity_outline_box_blur.fsh`、`entity_sobel.fsh`、`rotscale.vsh`、`screenquad.vsh`、`sobel.vsh`、`spiderclip.fsh`、`transparency.fsh`） | **这 20 个全部是 33a `shaders/program/` 那 24 个文件里的成员，换了目录而已**（§2.4）；剩下 4 个 program JSON 落到的路径在 33a 已被同名后处理链占用，因此记在下面「变更 4（post）」而不是新增。换句话说这 20 条没有一条是新内容，全是同一批文件的路径位移 |
| 删除 56 | `shaders/core/` 的 54 个 stage 文件（27 个 stem × `.vsh`+`.fsh`）+ 2 个 JSON（`rendertype_entity_glint_direct`、`rendertype_entity_translucent_cull`，**连定义一起退役**） | 54 个阶段文件：25 个 stem 被 4 个通用程序取代（§2.3），2 个 stem 无后继；另 2 个 JSON 是无消费者的死定义 |
| 删除 24 | `shaders/program/` 全部 `.json` + `.vsh`/`.fsh` | 目录整体消失（§2.4） |
| 删除 2 | `shaders/post/{blur.json,creeper.json}` | 旧链路径，34a 下**没有**同名 stage 配置接手 |
| 变更 82（core） | 55 个 `.json` + 27 个 stage（13 `.vsh` + 14 `.fsh`） | JSON 见 §2.2/§2.3，stage 只改 `#moj_import` 一行（§2.6） |
| 变更 4（post） | `shaders/post/{entity_outline,invert,spider,transparency}.json` | **同路径语义翻转**：链 → stage 配置（§2.1） |
| 变更 1（block 模型） | `models/block/template_torch.json` | 其它边界，只登记 |
| 变更 1（贴图） | `textures/entity/blaze.png` | 其它边界，只登记 |

---

## 2. 变更分类与红线 12 判定

### 2.0 处置动作只有三种：改、挪、删（本节点不新建任何文件）

按 [AGENTS.md](../../../AGENTS.md#L100) 红线 12，迁移只对**旧包已有内容**做等价适配，原版新增内容一律不补齐。所以本节点的全部处置可以穷举成三张表以外的第四种动作只有「不动」，**没有任何一条是「新建文件」**：`grep writeNewText core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java` = **0**。下文出现的「原版新增」只作为差分事实登记，不构成迁移职责。

| 原版在 34a 的动作 | 条目数 | 作者包里对应的东西 | 项目处置 | 动作 |
| :--- | :--- | :--- | :--- | :--- |
| 新增 `shaders/core/{entity,glint,gui,terrain}.{vsh,fsh}` | 8 | 不存在（旧包不可能有） | 不创建；只把作者 `core/*.json` 的 `vertex`/`fragment` 指过去并补 `defines` | **不补** |
| 新增 `post_effect/<stem>.json` 六条链 | 6 | 作者的在 `shaders/post/<stem>.json` | 把作者的链搬过来（`moveFiles`），不复制、不新建 | **挪** |
| 新增 `shaders/post/` 20 个（= 33a `shaders/program/` 的成员换目录） | 20 | 作者的在 `shaders/program/` | 整目录搬到 `shaders/post/`；目标已被作者占用则删原文并告警 | **挪**（冲突时删） |
| 删除 `core/` 两个定义（`rendertype_entity_glint_direct`、`rendertype_entity_translucent_cull`） | 6（2 JSON + 4 stage，stage 已含在下一行的 54 里） | 作者的 `.json`/`.vsh`/`.fsh` 覆写 | 删除 + 告警（无程序、无消费者） | **删** |
| 删除 `core/` 27 个 stem 的阶段文件 | 54 | 作者的 `.vsh`/`.fsh` 覆写 | 引用闭包之外的一律删除 + 点名合并目标 | **删** |
| 删除 `shaders/program/` 整个目录 | 24 | 作者的同名 24 个文件 | **不删**：内容在 36 仍有效，搬到 `shaders/post/` 后继续被消费 | **挪** |
| 删除 `shaders/post/{blur,creeper}.json` 两条旧链 | 2 | 作者的链 | 链已搬到 `post_effect/`，旧路径随搬家自然消失 | **挪** |
| 变更 `core/` 55 个 JSON | 55 | 作者覆写的 JSON | 原位改写 `vertex`/`fragment` 并补 `defines` | **改** |
| 变更 `core/` 27 个 stage 的 `#moj_import` 行 | 27 | 作者覆写的 stage | 不动（裸名与带命名空间等价） | **不改** |
| 变更 `shaders/post/` 4 条链（同路径翻转为 stage 配置） | 4 | 作者的链 | 与「新增 `post_effect/`」同一次搬家，并改写 pass 的 `program` | **挪 + 改** |

两条容易被误判成「迁移职责」的地方，在这里一次说清：

1. **`shaders/post/{bits,blit,box_blur,color_convolve,entity_outline_box_blur}.json` 是 34a 才开始作为 stage 配置存在的路径**：33a 的 `shaders/post/` 只有 6 条链（`blur`、`creeper`、`entity_outline`、`invert`、`spider`、`transparency`），作者要自定义 stage 程序只能写在 `shaders/program/<name>.json`。所以这 5 个路径上**不存在「作者旧内容需要让路」**，作者真正持有的东西是 `shaders/program/` 下那一份 —— 由 `moveProgramDirectory` 搬过来。如果作者恰好在 33a 就往 `shaders/post/bits.json` 写了一条链（在那个版本里这个路径按链解析），它会被 `migratePostChains` 一起搬到 `post_effect/bits.json`，路径腾空后再轮到原版 stage 配置生效；两侧都由 `folded.contains` 兜底，真的两份都在时删作者那一份并告警。
2. **`core/` 的四个通用程序是原版新增内容**，红线 12 不补齐。项目**不创建** `entity.vsh` 等 8 个文件，也不保证作者自定义过的 GLSL 视觉效果等价：JSON 改指共享程序后用的是**原版 GLSL**，作者对 `.vsh`/`.fsh` 的改写走「删 + 点名」分支。

### 2.1 C 类：后处理链换目录，且旧路径在同一快照里被改作他用

| 层 | 24w33a（35） | 24w34a（36） |
| :--- | :--- | :--- |
| 链的目录 | `assets/minecraft/shaders/post/<stem>.json` | `assets/minecraft/post_effect/<stem>.json`（[补丁 :5649](../../../refer/diff/35-36.patch#L5649) `POST_CHAIN_ID_CONVERTER = FileToIdConverter.json("post_effect")`） |
| pass 的标识 | `"name": "box_blur"`（程序名，由 `EffectInstance` 按 `shaders/program/<name>.json` 去找） | `"program": "minecraft:post/box_blur"`（[补丁 :4047 / :4056](../../../refer/diff/35-36.patch#L4047)），直接是 stage 配置的资源位置 |
| 链的其余字段 | `targets` / `inputs` / `output` / `uniforms` | **一字未改**（六条链逐字段实测相等） |
| 同路径 `shaders/post/<stem>.json` | 链 | `entity_outline` / `invert` / `spider` / `transparency` 四个变成 **stage 配置**；`blur` / `creeper` 两个被删除 |

**判定：需要迁移（C 类，且是「同路径语义翻转」）。** 六条链的 JSON 结构没变，只有 pass 的 `name` 要改成 `program`、文件要搬到 `post_effect/`。**但只搬不改更糟**：旧链留在 `shaders/post/` 会被 `ShaderManager` 当成 stage 配置去解析（`isProgram` 只判 `.json` 结尾，[补丁 :5838](../../../refer/diff/35-36.patch#L5838)），因为缺必填的 `vertex`/`fragment` 而解析失败（[补丁 :5805](../../../refer/diff/35-36.patch#L5805) 只记 error），**却已经按包优先级顶掉了原版同名的 stage 配置** ⇒ 该 `post/<stem>` 程序缺失 ⇒ 依赖它的链 `createPass` 抛 `"Shader '<id>' could not be loaded"`（[补丁 :3876](../../../refer/diff/35-36.patch#L3876)）。

**唯一会崩游戏的是 `transparency`**：`LevelRenderer.getTransparencyChain` 在 `getPostChain` 返回 `null` 时，单包选择走 `graphicsMode().set(FANCY)` + `LOGGER.error(FATAL_MARKER)` + `emergencySaveAndCrash`（[补丁 :3110](../../../refer/diff/35-36.patch#L3110)）；`entity_outline` / `spider` 的失败被 `postChain2 != null` 守卫吞掉（[补丁 :3256](../../../refer/diff/35-36.patch#L3256)），只让效果静默失效。`blur` / `creeper` 两个旧路径在 34a 没有同名 stage 配置，残留文件只产生一条解析 error，**无害**。

### 2.2 A 类（硬失败）：`core/*.json` 的 `vertex`/`fragment` 必须写成资源位置

| 项 | 24w33a（35） | 24w34a（36） |
| :--- | :--- | :--- |
| 字段类型 | `Codec.STRING`（裸名，拼 `shaders/core/<name>.<ext>`） | `ResourceLocation.CODEC`（[补丁 :6093](../../../refer/diff/35-36.patch#L6093)） |
| 取值 | `"rendertype_text"` | `"minecraft:core/rendertype_text"` |
| 由谁拼路径 | `ShaderInstance.getOrCreate`：`"shaders/core/" + string + type.getExtension()`（[补丁 :5270](../../../refer/diff/35-36.patch#L5270)） | `Type.idConverter().idToFile(id)` = `id.withPath(p -> "shaders/" + p + ".vsh")`（`javap` 实测） |
| 缺失时 | `getResourceOrThrow` 抛 `IOException` | `compileShader` 抛 `"Could not find shader: "`（[补丁 :5958 附近](../../../refer/diff/35-36.patch#L5958)） |

**判定：需要迁移（A 类，可自动改写前缀）。** 旧包覆写的 `shaders/core/<stem>.json` 里 `vertex`/`fragment` 是裸名，36 把裸名解析成 `minecraft:<stem>`，再拼成 `shaders/<stem>.vsh`（**丢掉了 `core/` 这一层**）⇒ 文件不存在。因为 55 个 core 程序全部在 `CoreShaders.getProgramsToPreload()` 里预编译、失败即 `throw new RuntimeException("Failed to load required shader programs: ...")`（[补丁 :5851-5861](../../../refer/diff/35-36.patch#L5851-L5861)），后果是**资源重载崩溃**，而不是 34→35 那种「静默失效」。这一条与 34→35 的 post 链事故形态相反（那边解析失败被吞），处置必须区分。

### 2.3 A 类：27 个 core stem 合并进 4 个通用程序

| 新通用程序 | 收编的旧 stem | 判据 |
| :--- | :--- | :--- |
| `core/terrain` | `rendertype_{solid,cutout,cutout_mipped,translucent,tripwire}`（5） | `defines` 里 `ALPHA_CUTOUT` 取 0.1 / 0.5 区分 cutout 家族 |
| `core/entity` | `rendertype_{armor_cutout_no_cull,breeze_wind,energy_swirl,entity_cutout,entity_cutout_no_cull,entity_cutout_no_cull_z_offset,entity_no_outline,entity_smooth_cutout,entity_solid,entity_translucent,entity_translucent_emissive,eyes}`（12） | `ALPHA_CUTOUT` / `NO_OVERLAY` / `EMISSIVE` / `NO_CARDINAL_LIGHTING` / `APPLY_TEXTURE_MATRIX` 五个守卫 |
| `core/glint` | `rendertype_{glint,entity_glint,glint_translucent,armor_entity_glint}`（4） | 四个 stem 的 `.vsh`/`.fsh` 在 35 **本来就字节相同**，纯合并 |
| `core/gui` | `rendertype_{gui,gui_overlay,gui_text_highlight,gui_ghost_recipe_overlay}`（4） | 同上，旧 4 对阶段文件字节相同且与新文件**逐个 sha1 相同**（零改动合并） |

**证据**：5 个区块 stem 的 `.vsh` 在 35 就已全部相同（sha1 `752a2d4a`），差异只在 `.fsh`（`2591a8aa` / `273855c1` / `030ec6bf` 三档）；新 `terrain.fsh` 相对后者只多了 `#ifdef ALPHA_CUTOUT` + `if (color.a < ALPHA_CUTOUT) { discard; }` + `#endif`。`entity.vsh` 相对 `rendertype_entity_solid.vsh` 新增 `uniform mat4 TextureMat;`、`#ifdef NO_CARDINAL_LIGHTING`、`#ifdef APPLY_TEXTURE_MATRIX` 三个分支；`entity.fsh` 相对 `rendertype_entity_cutout.fsh` 把硬编码的 `0.1`、overlay 混合、`lightMapColor` 三项改成 `ALPHA_CUTOUT` / `NO_OVERLAY` / `EMISSIVE` 守卫。

**判定：部分需要迁移，且不能机械改名。** 27 个 stem 的阶段文件已删，作者覆写它们的 `.vsh`/`.fsh` 在 36 **有文件、无程序**（没有任何 code path 会编译 `core/rendertype_solid.vsh`）；把对应 JSON 的字段改指 `minecraft:core/rendertype_solid` 也**救不回来**（那个 stage 文件已经不存在，照样 `"Could not find shader"`）。要保住作者的意图，只能把 JSON 重定向到合并后的通用程序并补齐 `defines` —— 这已经超出「路径/字段等价改写」，属需要人工确认的语义迁移（§4.4）。

### 2.4 B 类：`shaders/program/**` 变成「有定义、无消费者」

| 项 | 24w33a（35） | 24w34a（36） |
| :--- | :--- | :--- |
| 目录 | `shaders/program/`（24 文件） | 目录消失，同名文件在 `shaders/post/` |
| 消费者 | `EffectInstance` 按 `"shaders/program/" + name + ".json"` 加载（[补丁 :1374 / :1396](../../../refer/diff/35-36.patch#L1374-L1396)） | `EffectInstance` 整类删除；34a 全部 `.class` 字符串里 `"shaders/program/"` **0 命中** |
| 是否仍被读取 | — | **是**：`listResources("shaders", isProgram)` 只看 `.json` 后缀，`shaders/program/x.json` 会被注册成 program `program/x` |
| 是否有人取用 | — | 否（没有任何 `core/program` id 被 `CoreShaders` 或 `post_effect` 链引用） |

**判定：B 类死文件，按「无法消费即删」处置。** 与 34→35 的 bundle 死文件不同，这里的文件**不会解析失败**（它本来就是合法的 stage 配置形态），只是没人用；但它们的**路径**在 36 被原版重新占用了（`shaders/post/<stem>.json` 现在是 stage 配置），留在原位会遮蔽原版文件。因此项目的处置不是「留 + 告警」也不是「删」，而是**整体搬到 `shaders/post/`**：原 33a 的 `shaders/program/**` 本就与 34a 的 `shaders/post/**` 是同一批文件（14 个字节相同、只有 `rotscale.vsh` 少一行 `uniform float Time;`），搬过去即以路径对齐的方式复活；搬移时目标已被作者占用（含 `.mcmeta`）的则删除原文并点名告警。见 §4.5 与 [Shader36Upgrades.moveProgramDirectory](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L184)。

### 2.5 零影响

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 四叉树剔除重写 | `Octree`（新增 +…）、`OctreeDebugRenderer`（新增）、`SectionOcclusionGraph`、`ViewArea`、`Frustum`、`RenderChunkRegion`、`ChunkCullingDebugRenderer`（[补丁 :3517](../../../refer/diff/35-36.patch#L3517)、[:7129](../../../refer/diff/35-36.patch#L7129)） | 纯 CPU 侧剔除结构，不读任何资源文件 |
| 区块编译调度 | `CompileTaskDynamicQueue`（新增）、`SectionRenderDispatcher`（[补丁 :6605](../../../refer/diff/35-36.patch#L6605)，[:6701](../../../refer/diff/35-36.patch#L6701)） | 只改任务调度，顶点格式与 `RenderType` 契约不变 |
| `TextureManager` 删 `bindForSetup`/`_bind` | [补丁 :7609](../../../refer/diff/35-36.patch#L7609) | 只是不再需要旧 `PostChain.TextureInput` 的绑定方式；`textures/effect/**` 路径与格式不变 |
| `Material.getFoilBufferDirect` → `getFoilBuffer` | [补丁 :7637](../../../refer/diff/35-36.patch#L7637) | Java 侧方法改名，`enchanted_glint_*.png` 的消费方式不变 |
| `ClientBundleTooltip` 槽位 8 → 12、`ItemProperties` cooldown 传 `itemStack`、`DebugScreenOverlay` 日志串改 `"Post: "` | `gui` / `item` / `debug` 三个类 | 前者是新增槽位（红线 12 不补齐），后两者纯 Java |
| 渲染状态对象、实体渲染器、模型类大面积改造（52 个文件） | `renderer/entity/**`、`model/**`、`player/**`、`multiplayer/**` | `textures/entity/**` 路径与 `models/**` JSON 结构均未变 |
| `models/block/template_torch.json`、`textures/entity/blaze.png` | `assets/` 的非着色器变更 | 属其它子代理边界，本组只登记 |

### 2.6 共享侧交叉验证（`javap`，34a JAR）

| 结论 | 证据 |
| :--- | :--- |
| `Type.idConverter()` = `FileToIdConverter("shaders", ".vsh"/".fsh")` | `fct$a.class` 的 `static{}` 里 `VERTEX("vertex",".vsh",35633)` / `FRAGMENT("fragment",".fsh",35632)`，`c()` 返回 `new akv("shaders", this.e)` |
| `idToFile` = `id.withPath(p -> prefix + p + suffix)` | `akv.class` 的 `a(alc)` |
| `ResourceLocation.parse` 无 `:` 时默认 `minecraft` | `alc.class`：`a(String)` → `a(String, ':')` → `indexOf < 0` 时走 `b(String)`，后者 `new alc("minecraft", ...)` |
| `withPrefix` 只把前缀拼到 **path** 前 | `alc.class` 的 `f(String)` = `e(prefix + this.i)`，`e(String)` 保持 namespace `h` 不变 ⇒ `<fog.glsl>` 与 `<minecraft:fog.glsl>` 同为 `minecraft:shaders/include/fog.glsl` |
| 34a 已无任何按字面路径取 post 链 / program 的代码 | 全 `.class` 字节串扫描：`"shaders/post/"` 0 命中、`"shaders/program/"` 0 命中（33a 分别是 `ggl.class`/`ggr.class` 与 `ggh.class`） |

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [shader-pipeline-migration.md](shader-pipeline-migration.md) | 55 个 core JSON 的逐条重定向表、14 个 `defines` 精确值、27 个被删 stem 清单与 30 个未变 stage 清单、六条链的逐 pass 对照、9 个 stage 配置的字段形态、`post_effect` 与 `shaders/post` 同名冲突矩阵、迁移判定与 `Shader36Upgrades` 的六步落点 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `core/*.json` 的 `vertex`/`fragment` 加命名空间 | 是（A 类，**硬崩**） | `Shader36Upgrades.rewriteCoreProgramIds` | **已实现①** |
| 27 个 core stem 合并进 `terrain`/`entity`/`glint`/`gui` + `defines` | 是（合并后必须同步重定向） | 同 `rewriteCoreProgramIds` + `mergeDefines` | **已实现②** |
| 六条链 `shaders/post/*.json` → `post_effect/*.json` + `name` → `program` | 是（C 类） | `Shader36Upgrades.migratePostChains`（六条全覆盖） | **已实现③** |
| 旧链残留占住原版 stage 配置（`transparency` 会崩） | 是（C 类，含崩溃路径） | `migratePostChains`：目标空闲则 `moveFiles` 搬走，被占则删除 + 具名告警 | **已实现④** |
| `shaders/program/**` 失去消费者、其路径被原版重新占用 | 是（B 类） | `Shader36Upgrades.moveProgramDirectory`：整体搬到 `shaders/post/` | **已实现⑤** |
| `shaders/post/*.json` 的 stage 配置 `vertex`/`fragment` 加 `minecraft:post/` 前缀、删 `attributes`/`blend` | 是（A 类，硬崩） | `Shader36Upgrades.rewriteStageProgramIds` | **已实现⑥** |
| `rendertype_entity_glint_direct`、`rendertype_entity_translucent_cull` 连定义一起被删 | 是（死文件） | `Shader36Upgrades.deleteRetiredCoreDefinitions` | **已实现⑦** |
| 被删 stem 的 `.vsh`/`.fsh` 覆写（有文件、无消费者） | 是（死文件） | `Shader36Upgrades.deleteDeadCoreStages`：按引用闭包反推，未被引用的阶段文件删除并点名合并目标 | **已实现⑧** |
| `#moj_import` 允许命名空间（裸名仍可用） | 否 | 不改（裸名等价，不加告警） | pass-through 正确 |
| 13 个区块/剔除引擎文件、52 个其它客户端文件 | 否 | 不改 | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L113-L116) 的 `case 36` 只做一件事 —— `Shader36Upgrades.apply(workspace)`。该类 542 行，`apply`（[Shader36Upgrades.java:39](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L39)）按固定顺序走六步，**顺序本身有语义**：

1. `rewriteCoreProgramIds`（[:84](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L84)）—— 改 core JSON 的程序 id 并补 `defines`；
2. `migratePostChains`（[:135](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L135)）—— 搬链、改 pass 的 `program`；
3. `moveProgramDirectory`（[:184](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L184)）—— `shaders/program/**` → `shaders/post/**`；
4. `rewriteStageProgramIds`（[:221](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L221)）—— stage 配置的程序 id 加 `minecraft:post/` 前缀、剥 `attributes`/`blend`；
5. `deleteRetiredCoreDefinitions`（[:415](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L415)）—— 两个整体消失的 core 定义；
6. `deleteDeadCoreStages`（[:432](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L432)）—— 引用闭包之外的核心阶段文件。

第 2、3 步必须先于第 4 步：`rewriteStageProgramIds` 只能看见 `shaders/post/` 下的文件，而 stage 配置是先由第 3 步搬进来的；第 6 步必须最后：它要读全量 `vertex`/`fragment`/`program` 引用才知道哪些阶段文件还活着。

**端到端验证**：把 24w33a 官方 JAR 里完整的 `assets/minecraft/shaders/`（202 个文件）与 `pack.mcmeta`（format 35）做成资源包跑一遍 36 节点，产物与 24w34a 官方 JAR 逐项比对 —— 55/55 core JSON 的 `vertex`/`fragment`/`defines` 逐键相同、6/6 后处理链语义相同、多余死文件 0；产物比官方少 8 个文件，正是 `entity`/`glint`/`gui`/`terrain` 四个新共享程序的 `.vsh`/`.fsh`（原版新增内容，按红线 12 不补齐）。

**本节点有直接测试**：[IntermediateFormat36UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat36UpgradeTest.java) 13 个用例覆盖 ①–⑧ 与三条不误伤（自定义命名空间、已是新形态、无覆写）。

### 4.1 ① ② core 程序 id 命名空间化与合并重定向（已实现）

36 的 `ShaderProgramConfig.vertex`/`fragment` 是 `ResourceLocation.CODEC`（[补丁 :6093](../../../refer/diff/35-36.patch#L6093)），旧包的裸名会被解析成 `minecraft:<stem>` 并去找 `shaders/<stem>.vsh` —— 路径少一层 `core/`，必然找不到；而 core 程序是**预编译清单**，找不到就 `RuntimeException` 崩重载（[补丁 :5851-5861](../../../refer/diff/35-36.patch#L5851-L5861)）。

`rewriteCoreProgramIds` 的做法：对 `assets/minecraft/shaders/core/*.json` 的 `vertex`/`fragment`，先剥掉命名空间与可能的 `core/` 前缀得到 stem，然后

- stem **不在** 25 项合并表内 ⇒ 原样写成 `minecraft:core/<stem>`（纯路径前缀，语义完全等价）；
- stem **在** 合并表内 ⇒ 写成 `minecraft:core/<共享程序>`（`terrain`/`entity`/`glint`/`gui`），并由 `mergeDefines` 补上 `defines`：`values.ALPHA_CUTOUT` 用原版阈值（`rendertype_cutout` 0.1、`rendertype_cutout_mipped` **0.5**），`flags` 用原版集合（`NO_OVERLAY`/`EMISSIVE`/`NO_CARDINAL_LIGHTING`/`APPLY_TEXTURE_MATRIX`）。**作者已声明的键一律不覆盖**，只补缺失的。

这一条之所以能做自动化，是因为「程序定义 = 共享程序 + defines」这个映射是**目标版本自己给出的**：24w34a 的 55 个 core JSON 就是按这套映射写的，逐键复核 55/55 一致。作者自写的 `samplers`/`uniforms` 原样保留 —— `ShaderProgramConfig` 对多余的 sampler/uniform 名字不报错（`glGetUniformLocation` 返回 -1 就跳过），所以不会因保留而崩。

### 4.2 ③ ④ 六条链搬家与同名遮蔽（已实现）

34a 起后处理链只从 `post_effect/` 读（`POST_CHAIN_ID_CONVERTER = FileToIdConverter.json("post_effect")`，[补丁 :5649](../../../refer/diff/35-36.patch#L5649)），而 `shaders/post/<stem>.json` 在同一版本被改用作 stage 配置。因此 `migratePostChains` 对 `shaders/post/` 与 `post_effect/` 下**任何含 `passes` 的 JSON** 都做同一件事：把每个 pass 的 `"name": "<stem>"` 原位换成 `"program": "<ns>:post/<stem>"`，其余键（`inputs`/`output`/`uniforms`/`targets`）一字不动。

搬家规则分三种情形：

| 情形 | 处置 | 为什么 |
| :--- | :--- | :--- |
| 链在 `shaders/post/`，`post_effect/` 同名文件（含 `.mcmeta`）空闲 | `moveFiles` 搬到 `post_effect/` 再写回 | 旧路径必须空出来，否则遮蔽原版 stage 配置 |
| 链在 `shaders/post/`，`post_effect/` 同名已被作者占用 | 删除旧路径文件 + 具名告警（点名会被抢走的 `minecraft:post/<stem>` id） | 两份都存在时无法判断谁是作者意图；留着旧的一份等于必然遮蔽 |
| 链本来就在 `post_effect/` | 只改写 pass 字段，不搬家 | 已是终态位置 |

对照 34→35 的旧实现（`OldPostEffectUpgrades` 只管 `invert`，其余靠一条覆盖整个 `/shaders/` 的泛化告警）—— 那条路子在 `invert` 上会被 `pack.mcmeta` 的 `filter`、目标路径被占、依赖文件被覆写等七个条件逐一拒绝，最终退化成「保留 + warn」，等于把遮蔽原样留给游戏。现在改为**无条件搬或删**：不判断结构是否等于原版（结构本来就没变，`targets`/`inputs`/`output`/`uniforms` 六条链两版逐字段相等），只判断路径归属。

唯一已知语义遗留：34a 的 `post/spider.json` 删掉了旧的 `Time` uniform（9 → 8 个），项目保留作者原有的 `uniforms` 数组不改 —— 多余 uniform 会被静默跳过（同 §4.1），效果不受影响。

### 4.3 ⑤ stage 程序目录搬家（已实现）

35 的 `shaders/program/**`（24 个文件）与 36 的 `shaders/post/**` 是**同一批文件**：14 个字节相同，只有 `rotscale.vsh` 少了一行 `uniform float Time;`。而 34a 全部 `.class` 的字符串里 `"shaders/program/"` **0 命中**，却仍会 `listResources("shaders", isProgram)` 把它们扫进来注册成 program —— 属「有定义、无消费者」。

`moveProgramDirectory` 把整个目录搬到 `shaders/post/`：目标空闲则 `moveFiles`，目标被作者占用则删除 `shaders/program/` 那一份并告警。搬而不是删，是因为这批文件的**内容在 36 仍然有效**（stage 配置形态没变），只是换了个目录名；删掉会让作者自定义的 stage 程序凭空消失。搬完由第 4 步统一补 `minecraft:post/` 前缀。

### 4.4 ⑥ stage 配置的 id 与字段清理（已实现）

`shaders/post/*.json` 里**不含 `passes`** 的文件即 stage 配置（`vertex`/`fragment`/`samplers`/`uniforms`）。`rewriteStageProgramIds` 做三件事：

1. `vertex`/`fragment` 加 `minecraft:post/` 前缀（裸名 ⇒ 资源位置，与 core 同理，不加必崩）；
2. 删 `attributes` —— 34a 的 `ShaderProgramConfig` 根本没有这个字段（[补丁 :6080-6134](../../../refer/diff/35-36.patch#L6080-L6134)），留着不报错但永远不生效；
3. 删 `blend` —— 36 起混合状态由 `RenderStateShard` 决定，`EffectInstance` 整类已删；**唯一例外**是 `entity_outline_box_blur`，34a 给它保留了 `one/zero` 的声明（它是唯一仍被 `RenderStateShard` 读取混合的文件），故按 stem 白名单跳过。

### 4.5 ⑦ ⑧ 死文件删除（已实现）

- `rendertype_entity_glint_direct`、`rendertype_entity_translucent_cull`：34a 连 `.json` 一起删了，它们的 id 不在 `CoreShaders` 的预编译清单里（[补丁 :1228-1315](../../../refer/diff/35-36.patch#L1228-L1315)），留着永远不会被编译 ⇒ `deleteRetiredCoreDefinitions` 删 `.json`/`.vsh`/`.fsh` 并告知「该程序已被整体移除」。
- 被合并 stem 的 `.vsh`/`.fsh`：`deleteDeadCoreStages` 先收集**全包**（不只 `assets/minecraft/`）所有 `shaders/**/*.json` 的 `vertex`/`fragment`/`passes[].program` 引用，得出「仍然活着的阶段文件名集合」，再把 `shaders/core/` 下未被任何引用命中的 `.vsh`/`.fsh` 删掉；若该 stem 命中合并表，告警文案直接点名 `minecraft:core/<family>`，否则说明「已退役」。

> **为什么按引用闭包而不是按黑名单**：34a 删了 27 个 stem 的阶段文件，但**只加命名空间的 30 个 stem 里也有 3 个**（`lightmap.vsh`、`rendertype_end_gateway.vsh`、`rendertype_end_gateway.fsh`）被删了 —— 因为 `lightmap.json` 的 vertex 指向 `blit_screen`、`rendertype_end_gateway.json` 两字段都指向 `rendertype_end_portal`。按「stem 名是否在合并表里」判死活会漏掉这 3 个；按引用闭包判则自动正确。代价是作者若在 `.json` 里写了别的名字（`vertex: "minecraft:core/xxx"`），该 `.vsh` 会被判活并保留 —— 保守方向正确。

全部处置只碰 `assets/minecraft/shaders/core/`、`assets/minecraft/shaders/post/`、`assets/minecraft/shaders/program/`、`assets/minecraft/post_effect/`（`fold` 前缀比对）；自定义命名空间（`assets/<other>/shaders/**`）不读不改不报。

---
## 5. 观察项

1. **「同路径语义翻转」是本边界最危险的一类变化**：`shaders/post/<stem>.json` 在 35 是链、在 36 是 stage 配置，文件名、目录、后缀全部没变。任何按「路径是否还存在」判断死活的迁移逻辑都会漏掉它；判据必须是「这个路径在新版本的**角色**是否变了」。
2. **本边界第一次出现「坏文件导致崩溃」而非「坏文件静默失效」**：core 程序预编译清单里任何一项失败都 `throw RuntimeException`（[补丁 :5861](../../../refer/diff/35-36.patch#L5861)），而 post 链失败只 `LOGGER.error` 返回 `null`（[补丁 :5996-6010](../../../refer/diff/35-36.patch#L5996-L6010)）。同一个 `.json` 目录下的两类文件，容错等级相反 —— 34→35 的处置经验（「解析失败会被吞」）不能照搬到本边界。
3. **「有定义、无消费者」第一次成为主要死文件形态**：`shaders/program/**` 仍被扫入、仍注册成 program，只是没人引用；被删 stem 的 `.vsh`/`.fsh` 覆写同理（文件被读进来当 GLSL 源，但它的 id 没有对应的程序去 `compileProgram`）。这类文件「不报错、不崩、也永远不生效」，比 34→35 的 bundle 死文件更难被用户察觉。
4. **命名空间前缀不是硬要求，别把规范化误判成迁移项**：`#moj_import` 的 `<fog.glsl>` 在 36 依然解析到 `minecraft:shaders/include/fog.glsl`（`withPrefix` 只拼 path），27 个 core stage 的改动是**无行为变化**的规范化。唯一的行为差异是：新版非相对 import 不再走 `FileUtil.normalizeResourcePath`，`<./x.glsl>` 这类冗余路径不再被折叠（极冷门，未列入迁移）。
5. **本边界与相邻边界的切分必须钉死**：后处理链在 36 仍叫 `name`/`shaders/post` 之外的东西只是路径搬家；到 52 节点才改成 `vertex_shader`/`fragment_shader` 字段名。36→37 只动装备与图集（[format-36-to-37/README.md](../format-36-to-37/README.md)），不碰着色器。三个节点不能合并处理。
6. **三条待复核已定案**：①`spider`/`transparency` 残留链一律「搬或删，不让旧路径继续遮蔽」——已落进 `migratePostChains`；②被合并 stem 的 `.vsh`/`.fsh` 覆写按「无法消费即删」处理，判据是引用闭包而非 stem 名单 —— 已落进 `deleteDeadCoreStages`；③§2.2 的崩溃链仍是代码级推断（`ResourceLocation.CODEC` 默认命名空间 + `Type.idConverter` 前缀 + 预编译 `RuntimeException` 三段都已 `javap`/补丁核实），**未在游戏内实测**，但处置方向（改写而非保留）在两种情形下都安全。
