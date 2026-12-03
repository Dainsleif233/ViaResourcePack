# Format 56 → 57 源码级变更分析（25w15a → 25w16a）

本边界共 150 个客户端类文件：139 个修改 + 9 个新增 + 2 个删除，9631 行 diff、518 个 hunk、+2682 / −1583。资源包侧 `assets/` 条目 9704 → 9708（新增 4、删除 0、变更 87），其中 79 条变更落在着色器源码上。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串为锚点确认（[refer/diff/56-57.patch:5278](../../../refer/diff/56-57.patch#L5278)），下同。*

## 核心结论

1. **本边界是 post 链 uniform 体系的断点**：`post_effect/*.json` 的 `uniforms` 由 per-pass 数组改为「UBO 块名 → 条目数组」的对象，条目字段 `values` 改名为 `value`（[PostChainConfig.java:7650](../../../refer/diff/56-57.patch#L7650)、[:7658](../../../refer/diff/56-57.patch#L7658)、[UniformValue.java:8617](../../../refer/diff/56-57.patch#L8617)）。旧 schema 在 57 的 `PostChainConfig.CODEC` 下**必然解析失败**，异常被 `ShaderManager` 吞掉、只让该链失效 ⇒ 旧链属 C 类死文件，需重写或回退原版。
2. **`shaders/include` 从「散装 uniform 头文件」变成「UBO 块声明头文件」**：新增 `dynamictransforms.glsl`、`globals.glsl`，`fog.glsl` / `light.glsl` / `projection.glsl` 改为 `layout(std140) uniform` 块。旧包若覆写这三个 include（只含旧散装 uniform），原版 core 着色器引用的 `Fog`/`Projection`/`Lighting` 块就失去声明 ⇒ **GLSL 编译失败** ⇒ 该 RenderPipeline 被替换为 invalid 哨兵、对应 RenderType 整类不渲染（硬失败，日志有 `Couldn't compile` 行）。
3. **`shaders/core` 64 个文件改为 `#moj_import`，旧覆写的下场分两类**：33 个文件既 `#moj_import` 了某个 include、又自声明了该 include 在 57 里变成 UBO 成员的**同名变量**（如 `uniform int FogShape`、`uniform float FogStart`、`uniform mat4 ProjMat`），include 展开后构成「块成员 + 同名全局 uniform」重定义 ⇒ **GLSL 编译失败 ⇒ 该 RenderType 整类不渲染**（硬失败）；另 30 个只声明 `ModelViewMat`/`ProjMat`/`ColorModulator` 等却**不 import** 对应 include，无重定义、能编译但取不到值 ⇒ **静默失效**；剩下 4 个（`blit_screen.vsh`/`.fsh`、`lightmap.fsh`、`rendertype_entity_alpha.fsh`）本就不声明这些名字且在 57 逐字节未变，覆写它们完全无影响。另有一条独立硬失败路径：`minecraft_sample_lightmap()` 从 `light.glsl` 移入了 `terrain.vsh` 内联，旧 `terrain.vsh` 覆写会因找不到该函数而编译失败。判据与逐文件清单见 §2.4。
4. `shaders/post` 12 个文件改写，其中 `box_blur.fsh` 的 `Radius` 语义变为「`Radius >= 0.5` 用 `Radius`，否则用 `MenuBlurRadius`」——**本边界唯一的行为语义变化**，其余全是 uniform 打包搬家。
5. 项目已在 [IntermediatePackUpgrades.java:152-154](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L152-L154) 挂 `case 57` → [PostEffectUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java)，覆盖 `invert` / `entity_outline` / `creeper` 三条原版链；`blur` / `spider` / `transparency` 三条**未覆盖**，其中 `spider` 是唯一「一个 pass 两个 UBO 块」的形态，现有单块输出结构无法表达。
6. `textures/entity/ghast/happy_ghast_ropes.png` 与 `renderer/entity/layers/RopesLayer.java` 是**新增内容**（快乐恶魂绳索层），按红线 12 不迁移、不补齐。

---

## 1. 版本与格式跃迁事实（150 个文件全览）

| 组 | 文件数 | 内容 | 资源包影响 |
| --- | --- | --- | --- |
| `gui/screens` | 45 | 各功能界面重排，多数为布局常量与控件位置 | 无 |
| `gui/components` | 28 | 列表/按钮/编辑框组件内部实现 | 无 |
| `renderer/*`（根） | 25 | 渲染管线 UBO 化、雾参数、云渲染、后处理装配 | 见 §2.2 / §2.4 |
| `gui/render` | 22 | GUI 渲染状态与元素缓冲 | 无 |
| `renderer/entity` | 6 | 新增绳索层 `RopesLayer`，实体渲染调用点调整 | 新增贴图，见 §2.5 |
| `client/*` | 3 | 客户端主循环与资源重载 | 无 |
| `gui/contextualbar` | 3 | 快捷栏语境提示 | 无 |
| `client/model` | 3 | 模型烘焙 | 无 |
| `client/multiplayer` | 3 | 会话与玩家列表 | 无 |
| `renderer/texture` | 3 | 纹理抽象与图集装配 | 见 §2.2 |
| `gui/*`（根） | 2 | 图标与工具栏 | 无 |
| `renderer/block` | 2 | 方块实体/方块渲染 | 无 |
| `renderer/item` | 2 | 物品渲染 | 无 |
| `gui/font` | 1 | 字形图集 | 无 |
| `client/player` | 1 | 本地玩家输入 | 无 |
| `renderer/chunk` | 1 | 区块层构建 | 无 |
| **合计** | **150** | 139 改 + 9 新增 + 2 删除 | — |

新增 9 个：`CachedOrthoProjectionMatrixBuffer`、`CachedPerspectiveProjectionMatrixBuffer`、`DynamicUniformStorage`、`DynamicUniforms`、`GlobalSettingsUniform`、`MappableRingBuffer`、`PerspectiveProjectionMatrixBuffer`、`UniformValue`、`renderer/entity/layers/RopesLayer`。删除 2 个：`client/gui/render/GuiLayer.java`、`client/renderer/FogParameters.java`。

> 本补丁只覆盖 `net/minecraft/client/**` 一侧——150 个文件路径前缀全部是 `net/minecraft/client/`。服务端与资源包格式声明侧的改动不在本补丁内，因此本边界的资源包语义完全由客户端渲染栈的 UBO 化决定。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w15a（格式 56） | 25w16a（格式 57） |
| --- | --- | --- |
| JAR sha1 | `a12b375db4d067af9653557e7e3c8a61fa1016c5` | `46b06a1758054ab1a50f7f3047772db7c2e5a9d7` |
| JAR 大小 | 29132986 字节 | 29180578 字节 |
| pack_version | resource 56 / data 72 | resource 57 / data 73 |
| world_version | 4422 | 4423 |
| assets 条目数 | 9704 | 9708 |
| 新增 / 删除 / 变更 | — | +4 / −0 / ~87 |
| `shaders/core` | 67 | 68 |
| `shaders/post` | 15 | 15 |
| `shaders/program` | 0（该目录已不存在） | 0（该目录已不存在） |
| build_time | 2025-04-08T12:14:00+00:00 | 2025-04-15T11:59:03+00:00 |

`shaders/program` 在 25w15a 与 25w16a **两个快照里都不存在**（0 个文件），早已并入 `shaders/post`；本边界不涉及旧程序清单的迁移。

### 1.2 assets/ 逐条差分明细

| 类别 | 条目 | 说明 |
| --- | --- | --- |
| 新增·着色器 | `shaders/core/panorama.fsh` | 全景片元着色器首次出现在 57 的 core 目录（对应 59→60 的 samplerCube 改造） |
| 新增·着色器 | `shaders/include/dynamictransforms.glsl` | 全新 UBO 块：`ModelViewMat`、`ColorModulator`、`ModelOffset`、`TextureMat`、`LineWidth` |
| 新增·着色器 | `shaders/include/globals.glsl` | 全新 UBO 块：`ScreenSize`、`GlintAlpha`、`GameTime`、`MenuBlurRadius` |
| 新增·贴图 | `textures/entity/ghast/happy_ghast_ropes.png` | 快乐恶魂绳索层贴图，纯新增内容 |
| 变更·后处理 | `post_effect/{blur,creeper,entity_outline,invert,spider,transparency}.json` | 6 条链的 `uniforms` 全部改为 UBO 块对象，见 §2.1 |
| 变更·着色器 | `shaders/include/{fog,light,projection}.glsl` | 三个头文件改为 `layout(std140) uniform` 块 |
| 变更·着色器 | `shaders/core/` 64 个 | `entity`、`glint`、`gui`、`lightmap`、`particle`、`position*`、`rendertype_*`、`terrain` 全套 `.vsh`+`.fsh` 改为 `#moj_import` |
| 变更·着色器 | `shaders/post/` 12 个 | `bits.fsh`、`blit.fsh`、`blit.vsh`、`blur.vsh`、`box_blur.fsh`、`color_convolve.fsh`、`invert.fsh`、`invert.vsh`、`rotscale.vsh`、`screenquad.vsh`、`sobel.vsh`、`spiderclip.fsh` |
| 变更·非着色器 | `lang/en_us.json` | 普通文案增删，旧包覆写行为不变 |
| 变更·非着色器 | `models/block/dried_ghast.json` | 方块模型定义，旧包不引用即无关 |

子目录计数：`shaders/core` 67 → 68（改 64、增 1、删 0）；`shaders/include` 4 → 6（改 3、增 2）；`shaders/post` 15 → 15（改 12、增删 0）。

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类：无法消费的旧定义

| 条目 | 旧形态（56） | 新形态（57） | 后果 |
| --- | --- | --- | --- |
| `post_effect/*.json` 的 `uniforms` | 数组 `[{name,type,values:[…]}]`，per-pass 平铺 | 对象 `{"块名":[{name,type,value:…}]}` | 新 `CODEC` 解码失败，整条链被跳过 |

实测四条对照：`invert.json` 在 25w15a 是 `[{"name":"InverseAmount","type":"float","values":[0.8]}]`，在 25w16a 是 `{"InvertConfig":[{"name":"InverseAmount","type":"float","value":0.8}]}`；`creeper.json` 的 pass1 是 `ColorConfig`（`RedMatrix`/`GreenMatrix`/`BlueMatrix` 各 vec3）、pass2 是 `BitsConfig`（`Resolution` 16.0、`MosaicSize` 4.0，标量写成裸数字）；`entity_outline.json` 的 pass2/pass3 是 `BlurConfig` 且**新增 `Radius` 2.0**、pass4 是 `BlitConfig`；`spider.json` 的 pass5~8 **同一 pass 内同时出现 `RotScaleConfig` 与 `SpiderConfig` 两个块**。`targets`/`inputs`/`output`/`vertex_shader`/`fragment_shader` 五个字段两版**一字未变**。

**判定：C 类。** 旧 schema 的 `uniforms` 在新版无法解码，`ShaderManager` 捕获 `JsonParseException` 后只打一条 `Failed to parse post chain at {}` 就跳过该条目——包能加载、游戏不崩，但这条后处理彻底失效且无替代。处置口径是「重写为 UBO 形态，重写不出来就删除并告知」，因此本项目把可静态推导的三条原版链就地重写（§4.1），其余三条留作缺口（§4.2）。

### 2.2 A 类：跨命名空间解析的结构变更

`post_effect/` 是**按命名空间各自解析**的资源目录（任何 `assets/<ns>/post_effect/*.json` 都走同一个 `PostChainConfig.CODEC`），因此这条变更不能只钉 `assets/minecraft/`，必须扫全命名空间。项目的扫描正则正是 `assets/[^/]+/post_effect/.+\.json`（[PostEffectUpgrades.java:51](../../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L51)）。

| 变更 | 作用域 | 判定依据 |
| --- | --- | --- |
| `uniforms` 数组 → UBO 块对象映射 | 所有命名空间的 `post_effect/*.json` | `PostChainConfig.Pass.CODEC` 的 `uniforms` 字段由 `Uniform.CODEC.listOf()` 换成 `UNIFORM_BLOCKS_CODEC` |
| 单条 uniform 的 `values` → `value` | 同上 | `UniformValue.Type.valueCodec = codec.fieldOf("value")`，字段名硬编码 |
| 类型名仍是 `int/float/vec2/vec3/vec4/ivec3/matrix4x4` | 同上 | `UniformValue.Type` 七个枚举值的字符串名与旧版一致，所以「type 能过、值读不到」 |

**判定：A 类，需扫全命名空间。** 类型名兼容而字段名不兼容这一点很关键：解码失败发生在 `value` 字段缺失上，而不是类型不认识，因此任何“看起来只差一个字段”的旧文件都会整份被丢弃，不做部分回退。

### 2.3 A 类：着色器源码的 import 化（同一套解析规则）

`shaders/core` 与 `shaders/post` 的源码由 `ShaderManager` 用同一套 `#moj_import` 展开器读取，块名到 UBO 的绑定由 `RenderPipeline` 的 `withUniform(…, UNIFORM_BUFFER)` 声明决定（[RenderPipelines.java:7954](../../../refer/diff/56-57.patch#L7954)）。三处 `SNIPPET` 的重组是本边界的语义核心：

| Snippet | 56 | 57 |
| --- | --- | --- |
| 矩阵 | `ModelViewMat`/`ProjMat` 逐项 uniform | `MATRICES_PROJECTION_SNIPPET`：`DynamicTransforms` + `Projection` 两个 UBO |
| 雾 | `FOG_NO_COLOR_SNIPPET` / `FOG_SNIPPET` 两套散装 float | 合并为单个 `FOG_SNIPPET`：`Fog` UBO |
| 全局 | 无 | 新增 `GLOBALS_SNIPPET`：`Globals` UBO |
| 光照 | `Light0_Direction`/`Light1_Direction` 两个 vec3 | `Lighting` UBO |

`PostPass` 侧则用 `SamplerInfo` UBO 取代旧的 `OutSize` 与逐输入的 `<Name>Size` uniform：`infoUbo = MappableRingBuffer(name + " SamplerInfo", 130, (inputs + 1) * 8)`，先写目标宽高、再逐输入写纹理宽高（[PostPass.java:7802](../../../refer/diff/56-57.patch#L7802)），渲染时 `setUniform("SamplerInfo", infoUbo.currentBuffer())`（[:7847](../../../refer/diff/56-57.patch#L7847)）。

### 2.4 B 类：原版着色器资源的覆写契约变了

以下三组文件在 `assets/minecraft/` 下被旧包覆写时，语义在 57 变了。它们都**钉死 `assets/minecraft/` 精确路径**，不扫自定义命名空间（自定义命名空间的同名文件不是原版文件的替代品）。

`shaders/core` 的覆写**不是一律静默失效**，取决于旧文件有没有 import 那个 include。判据：57 把 `FogColor`/`FogStart`/`FogEnd`/`FogShape`/`FogSkyEnd`/`FogCloudsEnd`、`Light0_Direction`/`Light1_Direction`、`ProjMat` 从「pipeline 下发的散装 uniform」搬进了 `layout(std140) uniform` 块。若旧 `.vsh`/`.fsh` 既 `#moj_import` 了该 include、又自己写了同名 `uniform`，展开后就是「块成员声明 + 同名全局 uniform 声明」同处一个 translation unit ⇒ GLSL 重定义错误 ⇒ 编译失败。

| 覆写对象 | 57 之后会发生什么 | 类型 |
| --- | --- | --- |
| `shaders/include/{fog,light,projection}.glsl` | 旧内容缺 `Fog`/`Lighting`/`Projection` 块声明，引用它们的原版 core 着色器**编译失败** | 硬失败 |
| `shaders/core` 中「import 了对应 include + 自声明同名成员」的 33 个文件 | 块成员重定义 ⇒ 编译失败 ⇒ 该 pipeline 换 invalid 哨兵 | 硬失败 |
| `shaders/core` 中「只自声明 `ModelViewMat`/`ProjMat`/`ColorModulator`/`TextureMat`/`ModelOffset` 但不 import」的 30 个文件 | 编译通过，但 pipeline 只发 UBO、不再发同名散装 uniform ⇒ 值恒 0 | 静默失效 |
| `blit_screen.vsh`/`.fsh`、`lightmap.fsh`、`rendertype_entity_alpha.fsh` | 57 逐字节未变，覆写多少就是多少，无契约变化 | 零影响 |
| `shaders/post/*.fsh` / `*.vsh` | 15 个 post 着色器**一个都不 import include**（实测 `imports=[]`），因此无重定义；但旧的 `OutSize`/`InSize` 已并入 `SamplerInfo` UBO、各自散装 uniform 也进了块 ⇒ 值取不到 | 静默失效 |

硬失败 33 个（逐文件实测，方括号内是与新块重名的成员）：`entity.fsh`[FogColor,FogStart,FogEnd]、`entity.vsh`[FogShape,Light0_Direction,Light1_Direction]、`glint.fsh`[FogStart,FogEnd]、`glint.vsh`[FogShape]、`particle.fsh`、`particle.vsh`、`position.fsh`、`position.vsh`、`rendertype_beacon_beam.fsh`、`rendertype_clouds.fsh`、`rendertype_clouds.vsh`、`rendertype_end_portal.fsh`、`rendertype_end_portal.vsh`[FogShape,ProjMat]、`rendertype_entity_decal.fsh`、`rendertype_entity_decal.vsh`、`rendertype_entity_shadow.fsh`、`rendertype_entity_shadow.vsh`、`rendertype_item_entity_translucent_cull.fsh`、`rendertype_item_entity_translucent_cull.vsh`、`rendertype_leash.fsh`、`rendertype_leash.vsh`、`rendertype_lightning.fsh`、`rendertype_lightning.vsh`、`rendertype_lines.fsh`、`rendertype_lines.vsh`、`rendertype_text.fsh`、`rendertype_text.vsh`、`rendertype_text_background.fsh`、`rendertype_text_background.vsh`、`rendertype_text_intensity.fsh`、`rendertype_text_intensity.vsh`、`terrain.fsh`、`terrain.vsh`。规律很干净：**所有 import `fog.glsl` 且自声明 `uniform int FogShape` 的 `.vsh`，以及所有 import `fog.glsl` 且自声明 `FogStart`/`FogEnd`/`FogColor` 的 `.fsh`**。

静默失效 30 个（均只自声明、不 import）：`gui`、`position_color`、`position_color_lightmap`、`position_color_tex_lightmap`、`position_tex`、`position_tex_color`、`rendertype_beacon_beam.vsh`、`rendertype_crumbling`、`rendertype_entity_alpha.vsh`、`rendertype_outline`、`rendertype_text_background_see_through`、`rendertype_text_intensity_see_through`、`rendertype_text_see_through`、`rendertype_translucent_moving_block`、`rendertype_water_mask`、`rendertype_world_border` 的 `.vsh`+`.fsh`。其余 4 个（`blit_screen.vsh`/`.fsh`、`lightmap.fsh`、`rendertype_entity_alpha.fsh`）既不声明这些名字，也在 57 逐字节未变，覆写无影响。三者相加 33 + 30 + 4 = 67，与 25w15a 的 core 文件总数一致。

「重定义 ⇒ 编译失败」这一环是**规范级推断**：GLSL 1.50 规定未命名 uniform 块的成员进入全局变量命名空间，因此同一编译单元里再写一个同名 `uniform` 声明属于重复声明，编译器按 redefinition 报错。本机没有 GLSL 编译器，这一环没有实机验证（见 §5 第 5 条），但即便退一步假设某些实现选择「块成员静默遮蔽全局 uniform」而非报错，结论也不变——那个全局 `uniform` 仍然拿不到 pipeline 下发的值，只是从硬失败退化为静默失效。因此**处置口径（删除覆写让原版接管）在两种情形下都成立**。

还有**第二条独立的硬失败路径**：`minecraft_sample_lightmap()` 在 57 从 `include/light.glsl` 移进了 `core/terrain.vsh` 内联（25w16a 的 `light.glsl` 只剩两个 `#define` 与 `minecraft_mix_light`）。旧包只覆写 `terrain.vsh`、沿用旧写法靠 import 拿该函数、却没覆写 `light.glsl` 时，新版 include 已无此函数 ⇒ 未定义函数 ⇒ 同样编译失败。

失败路径已用字节码核对（25w16a 混淆名）：单个 shader 编译失败走 `glGetShaderi(COMPILE_STATUS)` → 记 `Couldn't compile {} shader ({}): {}` → 返回哨兵对象、**不抛异常**；组装 program 时 `glLinkProgram` 失败记 `Couldn't compile program for pipeline {}: {}`，随后用 invalid 哨兵建 `CompiledRenderPipeline`，`isValid()` 恒 false。也就是说**着色器坏了不会崩游戏，而是那一类 RenderType 整体不画**。UBO 绑定失败更安静：`glGetUniformBlockIndex` 返回 −1 时直接跳过绑定、连日志都没有。

**判定：B 类，钉 `assets/minecraft/`。** 处置口径沿用 25 节点的先例（[Shader25Upgrades.java](../../../src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java) 里「先检查会导致重载失败的 `include/fog.glsl`，必要时删除让原版接管」）：这类覆写在目标版本**已无合法内容可写**，应删除并逐条告知由原版接管。本边界暂未实现（§4.3）。

### 2.5 零影响

| 条目 | 判定 |
| --- | --- |
| `textures/entity/ghast/happy_ghast_ropes.png` | 新增内容（红线 12），旧包不可能引用，不迁移 |
| `renderer/entity/layers/RopesLayer`（Java） | 新增渲染层，无资源包面 |
| `lang/en_us.json` | 普通文案增删，旧包覆写时覆盖的是自己的键集，行为不变 |
| `models/block/dried_ghast.json` | 原版方块模型，旧包不覆写即无关；覆写则按旧内容渲染，语义未变 |
| 9 个新增 Java 类 / 2 个删除 Java 类 | 纯客户端实现，无资源包路径变化 |

**判定：零影响。** 以上均不产生「旧包既有内容在新版换了定义」的情形。

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| --- | --- |
| [post-effect-ubo-schema.md](post-effect-ubo-schema.md) | 6 条原版 post 链的逐 pass 块名、字段、旧新 JSON 对照与解码失败路径 |
| [../format-34-to-35/README.md](../format-34-to-35/README.md) | 上一次 post 链 schema 重写的同型分析（35 边界），可对照处置口径 |
| [../format-34-to-35/shader-uniforms-and-textures.md](../format-34-to-35/shader-uniforms-and-textures.md) | uniform/sampler 命名的历史改名表 |
| [../../research/migration-gaps.md](../../research/migration-gaps.md) | 缺口总表（本边界对应行见该文件 B/C 表） |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| --- | --- | --- | --- |
| `post_effect` 的 `uniforms` 数组 → UBO 块对象 | 是（A 类，扫全命名空间） | [PostEffectUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L41-L45) 仅处理 boundary 52/57 | **已实现①** |
| `post_effect/invert.json`（INVERT + BLIT 两 pass） | 是 | 白名单规则重写，块名 `InvertConfig` / `BlitConfig` | **已实现①** |
| `post_effect/entity_outline.json`（SOBEL + OUTLINE_BLUR + BLIT 三 pass） | 是 | 白名单规则重写，`BlurConfig` 额外补 `Radius = 2` | **已实现①** |
| `post_effect/creeper.json`（COLOR + BITS 两 pass） | 是 | 仅 boundary 57 生效，块名 `ColorConfig` / `BitsConfig` | **已实现①** |
| `post_effect/blur.json`（6 pass 全 `BlurConfig`） | 是 | 无 | **缺口②** |
| `post_effect/spider.json`（8 pass，含双块 pass） | 是 | 无 | **缺口②** |
| `post_effect/transparency.json`（BLIT） | 是 | 无 | **缺口②** |
| `shaders/include/{fog,light,projection}.glsl` 覆写 | 是（B 类） | 无 | **缺口③** |
| `shaders/core` 中 import 了 include 又自声明同名成员（33 个） | 是（B 类，硬失败） | 无 | **缺口③** |
| `shaders/core` 中只自声明、不 import（30 个） | 是（B 类，静默失效） | 无 | **缺口③** |
| `shaders/post/*.fsh` 覆写（`OutSize`/`InSize` 消失） | 是（B 类） | 无 | **缺口③** |
| `textures/entity/ghast/happy_ghast_ropes.png` 等新增内容 | 否 | — | 新增内容，不迁移 |
| `lang/en_us.json`、`models/block/dried_ghast.json` | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades.java:152-154](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L152-L154) `case 57: PostEffectUpgrades.apply(entered, workspace);`。

### 4.1 ① post_effect schema 重写（已实现）

[PostEffectUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java) 对每个 `assets/<ns>/post_effect/*.json` 先判 `needsMigration`：`legacy |= pass.containsKey("program") || (boundary == 57 && pass.get("uniforms") instanceof List)`。命中后只接受**可静态证明的原版 pass 图**：

- 效果级字段只允许 `targets` 与 `passes`，出现其它键一律放弃（`:122`）；
- `targets` 必须互不相同、都是空的全屏目标（`:126-139`）；
- pass 链必须单 `In` 输入、target 图闭合、最后一个 pass 写回 `external`（`:140-161`）；
- `vertex_shader`/`fragment_shader` 必须落在白名单（`post/blur|blit|sobel|invert|entity_sobel|entity_outline_box_blur|color_convolve|bits`），且 boundary 57 的 pass 必须**恰好**含 `vertex_shader/fragment_shader/inputs/output/uniforms` 五键（`:164-183`）；
- 若包内自带 `shaders/post/<rule>.vsh|fsh` 或 boundary 57 的 `shaders/include/projection.glsl`，整条放弃——此时 pass 的语义由包内着色器决定，静态推导不成立（`:151-156`）。

重写时每条 uniform 的 `type` 必须与槽位推导类型**严格相等**（`:218`），输出结构是 `pass.put("uniforms", Collections.singletonMap(rule.block, output))`（`:246`），标量写裸值、宽度 > 1 写数组（`:252-262`）。块名白名单与 JAR 内 GLSL 实测**逐条一致**：`BlitConfig`、`InvertConfig`、`BlurConfig`、`ColorConfig`、`BitsConfig`。

### 4.2 ② 未覆盖的三条原版链（缺口）

`blur.json`（6 个 pass，全部 `BlurConfig`）、`transparency.json`（BLIT）、`spider.json`（8 个 pass）会走到 `UnsupportedEffect("no verified vanilla pass graph at this boundary")`（`:119-121`），被 `apply` 捕获后按「保留 + 警告」处理。这不算静默丢包，但也没有完成迁移。

按目标版本的实际消费者行为看，这三条链在 57 全部需要 UBO 化，其中 `spider.json` 有两点结构性障碍：

1. **双块 pass**：pass5~8 同时携带 `RotScaleConfig`（`InScale`/`InOffset`/`InRotation`）与 `SpiderConfig`（`Scissor`/`Vignette`），而 `rewritePass` 的输出是 `singletonMap(rule.block, output)`，一个 pass 只能落一个块名；
2. `blur.json` 的 `Radius` 在 25w15a **没有 values 字段**（沿用默认），25w16a 变成显式 `0.0`——重写器必须先补默认值再写 `value`。

因此这三条要么扩展规则结构为「块名 → 条目列表」的多块输出，要么按 C 类删除并告知作者该后处理需自行改写。**处置建议**：`blur` 与 `transparency` 结构简单，扩多块输出后可一次覆盖；`spider` 需要双块输出能力，与前者同一处改造即可。

### 4.3 ③ 着色器覆写没有任何迁移（缺口）

`case 57` 只调 `PostEffectUpgrades.apply`，没有扫描 `shaders/`。旧包覆写三种情形在 57 的后果分别是：`include/*.glsl` → 编译失败整类不渲染；`core/*.vsh|fsh` → 若 import 且自声明同名成员则编译失败（33 个）、否则静默取不到值（30 个）；`post/*.fsh` → 静默取不到值（`OutSize`/`InSize` 已并入 `SamplerInfo`）。也就是说**其中 33 个 core 文件属于「目标版本已无合法内容可写」，必须删；另 30 个 core 与 15 个 post 文件是「能加载但画面错」，处置同样建议删除让原版接管，但判定强度低于前者**。

处置建议（与 25 节点的既有口径一致，不新增判定标准）：对 `assets/minecraft/shaders/include/{fog,light,projection}.glsl` 与引用新 UBO 的 `core/*`、`post/*` 覆写，删除并逐条警告「由原版接管」；对仅在自定义命名空间里的同名文件不动。是否删除取决于「删除后画面是否只剩原版行为」——本边界的答案是肯定的（旧覆写内容在新版必然拿不到正确值），这一点需要在实现时用双端素材再核一次。

---

## 5. 观察项

1. **UBO 化把「missing uniform 是日志」变成了「missing uniform 是沉默」**：56 里 `glGetUniformLocation` 返回 −1 会打一条 warn（`{} shader program does not use utb {} defined in the pipeline`），57 里 `glGetUniformBlockIndex` 返回 −1 是直接跳过绑定、连 warn 都没有。因此 57 之后的着色器缺口**不能靠看日志发现**，只能靠通读源码判定。
2. **解码失败与编译失败的分层要分清楚**：`post_effect` 的坏 JSON 被 `ShaderManager` 的 `catch (JsonParseException)` 吃掉、只失去一条链；着色器源码坏掉却会把整个 pipeline 换成 invalid 哨兵。同样是「旧文件不兼容」，一个是单点失效、一个是整类不渲染，处置优先级不同（后者必须删）。
3. **块名只存在于 GLSL 与 JSON 里**：`InvertConfig`/`BlurConfig`/`SpiderConfig`/`RotScaleConfig` 这些字符串在 25w16a 的 JAR 常量池里 **0 命中**，无法用类名/字符串扫描核对，只能逐字节比对 JAR 内的 GLSL 文本。这决定了本边界的白名单必须来自源码对照，不能来自运行时探测。
4. **单 shader 编译失败不抛异常**：25w16a 的 `glCompileShader` 失败路径返回哨兵对象并在上层被替换为 invalid 程序，游戏继续跑。所以「旧包覆写导致编译失败」在用户侧的表现是**画面缺一块**而不是崩溃或报错弹窗，文档里不应写成「会导致客户端报错」。
5. **本机无 GLSL 编译器**（`glslangValidator`/`glslc`/`spirv-val` 均不存在），本边界的编译失败结论来自**文本级差异 + 字节码级失败路径**两条证据链，不是实机编译验证；若要升级为实测结论，需要在有 GL 上下文的环境里导入 25w16a 客户端并观察 `Couldn't compile` 日志。
