# Format 35 → 36 源码级变更分析（24w33a → 24w34a）

本文档基于反混淆源码补丁 [refer/diff/35-36.patch](../../../refer/diff/35-36.patch)（**91 个客户端类文件**：80 改 + 9 新增 + 2 删除，共 **7699 行** diff、**259** 个 hunk、**+2213 / −2874**），结合 `24w33a` / `24w34a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对、逐目录清单与逐文件字节比较、`.class` 常量池字符串扫描与 `javap` 反汇编，梳理资源包格式从 **Format 35**（`24w33a`）跃迁至 **Format 36**（`24w34a` 起）的客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w33a"` → `"24w34a"` 为锚点确认（[补丁 :776-777](../../../refer/diff/35-36.patch#L776-L777)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 35, data 49}` 与 `{resource 36, data 50}`（`world_version` `4058` → `4060`）。**Format 36 的首发快照就是 24w34a**（[refer/pack-version-changes.txt:32](../../../refer/pack-version-changes.txt#L32)）；同属 pack 36 的 `24w34a` → `24w35a` 变更见 [format-36-to-37/README.md](../format-36-to-37/README.md#附录-a24w34a--24w35a同-pack-36-内部)。*

**核心结论**

1. **这是着色器管线的一次整体重排，而不是字段微调**：`EffectInstance` / `ShaderInstance` 两个类整体删除（−448 / −533 行），新增 `ShaderManager`（+457）`CompiledShaderProgram`（+294）`CoreShaders`（+88）`ShaderDefines`（+100）`ShaderProgram`（+11）`ShaderProgramConfig`（+54），一切着色器资源都改为「ResourceManager 目录枚举 + `FileToIdConverter` 转 id」的装载方式（[补丁 :5648-5649](../../../refer/diff/35-36.patch#L5648-L5649)）。
2. **两个目录同时换位**：`assets/minecraft/shaders/program/*` 的 24 个文件原样搬到 `shaders/post/*`（文件名集合完全相同、14 个字节相同），后处理**链**从 `shaders/post/*.json` 搬到 `post_effect/*.json`（[补丁 :5649](../../../refer/diff/35-36.patch#L5649)）。⇒ 同一个路径 `shaders/post/<stem>.json` 在 35 是「链」、在 36 是「stage 配置」，**语义在同路径上翻转**。
3. **后处理链只是换了一种引用形式，schema 没变**：六条链（blur/creeper/entity_outline/invert/spider/transparency）新旧逐字段比对，`targets` / `inputs` / `output` / `uniforms` **全部相等**，唯一差异是每个 pass 的 `"name": "<stem>"` → `"program": "minecraft:post/<stem>"`（[补丁 :4046-4056](../../../refer/diff/35-36.patch#L4046-L4056)）。34→35 那次才是 schema 重写，本边界不是。
4. **`core/*.json` 的 `vertex`/`fragment` 从裸名改为资源位置，这是本边界最容易崩游戏的一条**：55 个共同 core JSON 全部被改写，其中 28 个指向 `minecraft:core/<同 stem>`、25 个被重定向到 4 个新的通用程序（`core/terrain` / `core/entity` / `core/glint` / `core/gui`）、2 个特例（`lightmap` 的 vertex 是 `core/blit_screen`，`rendertype_end_gateway` 两字段都是 `core/rendertype_end_portal`）。旧包覆写这些 JSON 时写的是裸名，36 会把它解析成 `minecraft:<stem>` 并去找 `shaders/<stem>.vsh`（**缺了 `core/`**），而 core 程序在 `apply()` 里全部预编译、失败即 `throw new RuntimeException("Failed to load required shader programs: ...")`（[补丁 :5861](../../../refer/diff/35-36.patch#L5861)）⇒ **资源重载直接崩**，不是静默失效。
5. **56 个 core 阶段文件被删，27 个 stem 的程序被合并进 4 个通用程序**：terrain 组合并了 5 个区块 stem、entity 组合并了 12 个实体 stem、glint 组 4、gui 组 4；原先硬编码在各 `.fsh` 里的差异（`color.a < 0.1`、overlay 混合、emissive）改由 `defines` 区分 —— 14 个 core JSON 新增 `defines` 块，`ALPHA_CUTOUT` 的值就是原来的阈值（`rendertype_cutout` 0.1、`rendertype_cutout_mipped` 0.5）。⇒ 覆写被合并 stem 的 `.vsh`/`.fsh` 在 36 里**没有任何程序会去编译它**（有文件、无消费者）。
6. **`#moj_import` 允许带命名空间，但裸名仍然可用**：新版 `applyImport` 先 `ResourceLocation.parse(string)` 再 `withPrefix("shaders/include/")`（[补丁 :5735](../../../refer/diff/35-36.patch#L5735)，`javap` 确认 `withPrefix` 只把前缀拼到 path 前、namespace 保持 `minecraft`），所以 `<fog.glsl>` 与 `<minecraft:fog.glsl>` 解析到同一个 `minecraft:shaders/include/fog.glsl`。⇒ 27 个保留路径的 core 阶段文件那一行改动是**规范化而非破坏性变更**，旧包覆写含裸名 import 的 GLSL 仍能编译。`shaders/include/` 的 4 个 `.glsl` 两版字节相同。
7. **死文件的判据在 36 第一次变成「有定义、无消费者」而不是「解析失败」**：旧 `shaders/program/**` 的 24 个文件在 36 仍会被 `ShaderManager.prepare` 扫到（`listResources("shaders", ...)` 只看后缀不看目录，`.json` 即 program），只是没有任何原版代码按 `program/<stem>` 取用它（34a 全部 `.class` 的字符串里 `"shaders/program/"` 0 命中）。⇒ 属可删可留的 B 类，当前项目选择留 + 告警。
8. **旧后处理链文件残留是「不崩但会吃掉原版 stage 配置」**：`entity_outline` / `invert` / `spider` / `transparency` 四个路径在 34a 被原版改写成 stage 配置；作者包里的同名旧链文件会占住这个 id，`loadProgram` 因缺必填 `vertex`/`fragment` 解析失败只记一条 error（[补丁 :5805](../../../refer/diff/35-36.patch#L5805)），但原版同名条目已被包优先级挤掉 ⇒ `post/<stem>` 程序缺失 ⇒ 依赖它的链在 `createPass` 抛 `"Shader '<id>' could not be loaded"`（[补丁 :3876](../../../refer/diff/35-36.patch#L3876)）。`transparency` 这一条会走到 `LevelRenderer.getTransparencyChain` 的 `emergencySaveAndCrash`（单包时，[补丁 :3110](../../../refer/diff/35-36.patch#L3110)）；`entity_outline` / `spider` 只让效果静默失效。
9. **迁移实现对比：只做了 invert 一条链的搬运（部分实现），其余五个缺口仍在**。节点 `36` 收录在 [PackFormatHistory.FORMATS](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)，[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L113-L117) 的 `case 36` 只调用 [OldPostEffectUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/OldPostEffectUpgrades.java)（把结构严格等于原版的 `invert` 链搬到 `post_effect/` 并把 `name` 改写成 `program`）与一条覆盖整个 `/shaders/` 的 `warnAssets` 提示；core JSON 命名空间化、被合并 stem 的覆写、残留链覆盖原版 stage 配置三项**没有任何自动处置**（§4、§5）。逐项对照与全量映射表见 [shader-pipeline-migration.md](shader-pipeline-migration.md)。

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
| 新增 6 | `post_effect/{blur,creeper,entity_outline,invert,spider,transparency}.json` | 六条后处理链的新家（§2.1） |
| 新增 8 | `shaders/core/{entity,glint,gui,terrain}.{vsh,fsh}` | 四对通用程序，合并 25 个 stem（§2.3） |
| 新增 20 | `shaders/post/` 下 `bits`、`blit`、`box_blur`、`color_convolve`、`entity_outline_box_blur`、`invert`、`spider`、`transparency` 的 `.json`（9）与配套 `.vsh`/`.fsh`（11：`blur.vsh`、`rotscale.vsh`、`screenquad.vsh`、`sobel.vsh`、`entity_sobel.fsh`、`spiderclip.fsh` 等） | 旧 `shaders/program/` 整体搬入（§2.4） |
| 删除 56 | `shaders/core/` 的 27 个 stem × `.vsh`+`.fsh`（`rendertype_{solid,cutout,cutout_mipped,translucent,tripwire,entity_*,eyes,glint*,gui*,armor_*,breeze_wind,energy_swirl,...}`） | 被 4 个通用程序取代（§2.3） |
| 删除 24 | `shaders/program/` 全部 `.json` + `.vsh`/`.fsh` | 目录整体消失（§2.4） |
| 删除 2 | `shaders/post/{blur.json,creeper.json}` | 旧链路径，34a 下**没有**同名 stage 配置接手 |
| 变更 82（core） | 55 个 `.json` + 27 个 stage（13 `.vsh` + 14 `.fsh`） | JSON 见 §2.2/§2.3，stage 只改 `#moj_import` 一行（§2.6） |
| 变更 4（post） | `shaders/post/{entity_outline,invert,spider,transparency}.json` | **同路径语义翻转**：链 → stage 配置（§2.1） |
| 变更 1（block 模型） | `models/block/template_torch.json` | 其它边界，只登记 |
| 变更 1（贴图） | `textures/entity/blaze.png` | 其它边界，只登记 |

---

## 2. 变更分类与红线 12 判定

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

**判定：B 类死文件，可删可留。** 与 34→35 的 bundle 死文件不同，这里的文件**不会解析失败**（它本来就是合法的 stage 配置形态），只是没人用。按「无法消费即删」的口径应删；按「宁留勿删」的口径留着也无害（会白占一次解析 + 一条平台无关的 program 注册）。当前项目选择保留 + 一条 `/shaders/` 告警。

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
| [shader-pipeline-migration.md](shader-pipeline-migration.md) | 55 个 core JSON 的逐条重定向表、14 个 `defines` 精确值、27 个被删 stem 清单与 30 个未变 stage 清单、六条链的逐 pass 对照、9 个 stage 配置的字段形态、`post_effect` 与 `shaders/post` 同名冲突矩阵、迁移判定与「不能机械改名」的理由、项目应在何处补代码 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 六条链 `shaders/post/*.json` → `post_effect/*.json` + `name` → `program` | 是（C 类） | `OldPostEffectUpgrades` 只搬 `invert` 一条 | **部分实现①** |
| 旧链残留占住原版 stage 配置（`transparency` 会崩） | 是（C 类，含崩溃路径） | 无（`entity_outline` 只 warn，`spider`/`transparency` 连 warn 都没有） | **缺口②** |
| `core/*.json` 的 `vertex`/`fragment` 加命名空间 | 是（A 类，**硬崩**） | 无 | **缺口③** |
| 27 个 core stem 合并进 `terrain`/`entity`/`glint`/`gui` + `defines` | 是（旧 stage 覆写成死文件） | 无 | **缺口④** |
| `shaders/program/**` 失去消费者 | 可选（B 类） | 保留 + 一条 `/shaders/` 告警 | **零影响 / pass-through 可接受⑤** |
| `#moj_import` 允许命名空间（裸名仍可用） | 否 | 不改（但 `warnAssets` 仍会报） | pass-through 正确⑥ |
| `shaders/include/*.glsl` 4 个未变 | 否 | 不改 | pass-through 正确 |
| 13 个区块/剔除引擎文件、52 个其它客户端文件 | 否 | 不改 | pass-through 正确 |
| `models/block/template_torch.json`、`textures/entity/blaze.png` | 不属本边界 | 不改 | 由对应边界判定 |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L113-L117) 的 `case 36`，依次调用 [OldPostEffectUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/OldPostEffectUpgrades.java)（219 行）与 `warnAssets(workspace, 36, "shader program and include structure changed; remaining files preserved, manual review required", "/shaders/")`。**本节点没有直接测试**：`src/test/java/top/syshub/viarp/convert/` 下无 `IntermediateFormat36UpgradeTest`（已有 34/35/37 的用例），`OldPostEffectUpgrades` 的行为只被 37 的间接用例覆盖。

### 4.1 ① `invert` 链搬运（已实现）

`OldPostEffectUpgrades.apply` 的全部拒绝条件都走「保留原文件 + 一条 warn」（[OldPostEffectUpgrades.java:216-218](../../../src/main/java/top/syshub/viarp/convert/intermediate/OldPostEffectUpgrades.java#L216-L218)）：

1. 存在旧 `shaders/post/entity_outline.json` 且含 `passes` ⇒ 只 warn（[L39-43](../../../src/main/java/top/syshub/viarp/convert/intermediate/OldPostEffectUpgrades.java#L39-L43)，理由是「旧 blend 状态无法忠实迁移，且原路径可能遮蔽 36 的 program」）；
2. 没有 `shaders/post/invert.json` ⇒ 直接返回；
3. 该文件已是新形态（不含 `passes` 且同时有 `vertex`+`fragment`）⇒ 返回；
4. 大小写折叠冲突、目标路径 `post_effect/invert.json`（含 `.mcmeta`）被占 ⇒ warn；
5. 包内自带 `shaders/post/invert.json.mcmeta`，或对旧依赖（`invert.json`/`blit.json`/`blit.vsh`/`blit.fsh`/`invert.fsh`，`shaders/program/`）与新依赖（`blit.json`/`blit.vsh`/`blit.fsh`/`invert.fsh`，`shaders/post/`）有任何覆写 ⇒ warn；
6. `pack.mcmeta` 带 `filter` 或读不出 ⇒ warn；
7. 结构校验：顶层只有 `targets`/`passes`、`targets` 只含一个 `swap`（或 `minecraft:swap`）空对象、`passes` 恰好 2 条；两条 pass 的 `name`/`input`/`output` 必须精确等于原版（`invert: main→swap`、`blit: swap→main`），input 只允许 `sampler_name`/`target`/`bilinear`/`use_depth_buffer`，`sampler_name` 必须是 `In`、后两者必须 false 或缺省；`InverseAmount` 单值且 ∈[0,1]、`ColorModulate` 四元全 1；
8. 通过后：`rewritePass` 删 `name`、写 `program: "minecraft:post/<program>"`、重排 uniforms（[L150-157](../../../src/main/java/top/syshub/viarp/convert/intermediate/OldPostEffectUpgrades.java#L150-L157)），`Json.write + "\n"` 后 `workspace.moveFiles(OLD_INVERT → NEW_INVERT)` 再写回。

**判定：已实现，且保守得合理。** 搬走而不是复制是关键 —— `moveFiles` 让旧路径 `shaders/post/invert.json` 空出来，原版新的 stage 配置才能生效；若只是复制，就会撞上 §2.1 的遮蔽问题。

### 4.2 ② 残留链文件（缺口）

`entity_outline` 走「只 warn 不搬」；`spider`、`transparency`、`blur`、`creeper` 四条**连 warn 都没有**（`apply` 只显式看 `invert` 与 `entity_outline` 两个路径，其余靠 `warnAssets` 那条覆盖 `/shaders/` 的通用告警）。按 §2.1，`spider`/`transparency` 的残留会遮蔽原版 stage 配置，前者让蜘蛛视角效果失效，后者在**单包 + Fablous 图形**下触发 `emergencySaveAndCrash`。

**为什么错**：35 的 `shaders/post/<stem>.json` 是链，36 的同名路径被当作 stage 配置解析；文件「还在、还合法、还解析不动」，正好落在「无法消费即删（或搬）」的口径里，而当前处置把它当成「作者自定义内容、不动为妙」。

**按口径应如何处置**：对 `entity_outline`/`spider`/`transparency` 三条，与 `invert` 同样做「结构等于原版 ⇒ 搬到 `post_effect/` 并把 `name` 改写 `program`」；`entity_outline_box_blur` 的 `blend`（36 已不再解析，是 §2.1 唯一的遗留混合声明）与 `spider` 的 `Time` uniform（36 不再注入）若不等于原版，则按「宁可保留效果、只告警差异」处理，但**必须让旧路径空出来**（搬或删），否则遮蔽一定发生。

### 4.3 ③ `core/*.json` 命名空间化（缺口）

36 的 `ShaderProgramConfig.vertex`/`fragment` 是 `ResourceLocation.CODEC`（[补丁 :6093](../../../refer/diff/35-36.patch#L6093)），旧包的裸名会被解析成 `minecraft:<stem>` 并去找 `shaders/<stem>.vsh` —— 路径少一层 `core/`，必然找不到；而 core 程序是**预编译清单**，找不到就 `RuntimeException` 崩重载（[补丁 :5851-5861](../../../refer/diff/35-36.patch#L5851-L5861)）。

**按口径应如何处置**：对 `assets/minecraft/shaders/core/*.json`，若 `vertex`/`fragment` 是不含 `:` 的裸名且该名等于所在 stem，就改成 `minecraft:core/<stem>`（纯路径前缀，语义等价，符合「定义方式变化」的自动适配）；若不等（作者写了别的程序名），改成 `minecraft:core/<该名>`。**但这一条只在 28 个未合并 stem 上成立**，被合并的 25 个 stem 需要 §4.4 的额外处理。

### 4.4 ④ 被合并 stem 的覆写（缺口，需人工确认）

27 个 stem 的 `.vsh`/`.fsh` 已删（25 个被合并 + `rendertype_entity_glint_direct`/`rendertype_entity_translucent_cull` 连 `.json` 一起删）。作者覆写这些 stem 时：

- 只覆写 `.json`：按 §4.3 加前缀后仍指向已删除的 stage 文件 ⇒ 仍崩；必须重定向到合并后的通用程序（`core/terrain` 等）并补 `defines`。
- 覆写 `.vsh`/`.fsh`：**没有任何程序会编译它**（新程序叫 `core/terrain` 等，只加载自己那对文件），属死文件。

**为什么不能自动做**：把 `rendertype_cutout` 重定向到 `core/terrain` 需要同时决定 `ALPHA_CUTOUT` 的取值（原版 0.1）与 `defines` 的其它开关，而作者的自定义 GLSL 可能依赖旧的 `uniform` 集合（`terrain` 只保留 `ModelViewMat`/`ProjMat`/`ColorModulator`/`Fog*`/`ModelOffset` 等固定名）。机械改写会得到「能加载、画面错」的结果，违反「等价呈现」原则。**建议**：对这类覆写保留 + 点名告警（现有 `warnAssets` 一条不够具体，应逐文件点名「该 stem 已被合并进 `core/terrain`，你的 `.vsh`/`.fsh` 不再被编译」）。

### 4.5 ⑤⑥ 其余（pass-through 正确，但告警口径可收紧）

`shaders/program/**` 属可删可留（§2.4），不改不算错；`#moj_import` 的命名空间化**不是破坏性变更**（§2.6），因此现在这条「`/shaders/` 下有任何文件就 warn 一次」的粗粒度提示，会把「只改了 import 一行的原版镜像类资源包」也报成需要人工复核。建议按 §4.2/§4.3/§4.4 分成三条具名告警，只有真正落进缺口的文件才提示。

---

## 5. 观察项

1. **「同路径语义翻转」是本边界最危险的一类变化**：`shaders/post/<stem>.json` 在 35 是链、在 36 是 stage 配置，文件名、目录、后缀全部没变。任何按「路径是否还存在」判断死活的迁移逻辑都会漏掉它；判据必须是「这个路径在新版本的**角色**是否变了」。
2. **本边界第一次出现「坏文件导致崩溃」而非「坏文件静默失效」**：core 程序预编译清单里任何一项失败都 `throw RuntimeException`（[补丁 :5861](../../../refer/diff/35-36.patch#L5861)），而 post 链失败只 `LOGGER.error` 返回 `null`（[补丁 :5996-6010](../../../refer/diff/35-36.patch#L5996-L6010)）。同一个 `.json` 目录下的两类文件，容错等级相反 —— 34→35 的处置经验（「解析失败会被吞」）不能照搬到本边界。
3. **「有定义、无消费者」第一次成为主要死文件形态**：`shaders/program/**` 仍被扫入、仍注册成 program，只是没人引用；被删 stem 的 `.vsh`/`.fsh` 覆写同理（文件被读进来当 GLSL 源，但它的 id 没有对应的程序去 `compileProgram`）。这类文件「不报错、不崩、也永远不生效」，比 34→35 的 bundle 死文件更难被用户察觉。
4. **命名空间前缀不是硬要求，别把规范化误判成迁移项**：`#moj_import` 的 `<fog.glsl>` 在 36 依然解析到 `minecraft:shaders/include/fog.glsl`（`withPrefix` 只拼 path），27 个 core stage 的改动是**无行为变化**的规范化。唯一的行为差异是：新版非相对 import 不再走 `FileUtil.normalizeResourcePath`，`<./x.glsl>` 这类冗余路径不再被折叠（极冷门，未列入迁移）。
5. **本边界与相邻边界的切分必须钉死**：后处理链在 36 仍叫 `name`/`shaders/post` 之外的东西只是路径搬家；到 52 节点才改成 `vertex_shader`/`fragment_shader` 字段名。36→37 只动装备与图集（[format-36-to-37/README.md](../format-36-to-37/README.md)），不碰着色器。三个节点不能合并处理。
6. **待复核（需 lead 决策）**：①`spider`/`transparency` 残留链的处置口径（搬 vs 删 vs 只 warn）——本文按「搬或删，不能让旧路径继续遮蔽」建议；②被合并 stem 的 `.vsh`/`.fsh` 覆写是否算「无法消费即删」；③§2.2 的崩溃链是代码级推断（`ResourceLocation.CODEC` 默认命名空间 + `Type.idConverter` 前缀 + 预编译 `RuntimeException` 三段都已 `javap`/补丁核实），**未在游戏内实测**。
