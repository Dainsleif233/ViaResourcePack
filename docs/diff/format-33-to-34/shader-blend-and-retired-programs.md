# 核心着色器 `blend` 移除、三个程序退役与 `blit_screen` 契约重写

> 所属边界：[33 → 34](README.md)（24w20a → 24w21a）。本篇覆盖 format 34 唯一的实质资源包语义变更：着色器。

## 1. 事实清单

| 项 | 24w20a | 24w21a |
| :--- | :--- | :--- |
| `assets/minecraft/shaders/` 文件数 | 209 | 200 |
| `core/*.json` 带 `blend` | **59 个（全部）** | **0 个** |
| 那 59 个的 blend 值 | 全部相同：`{"func":"add","srcrgb":"srcalpha","dstrgb":"1-srcalpha"}` | — |
| 退役的 core 程序 | `position_color_tex`、`rendertype_armor_glint`、`rendertype_glint_direct` | 三者在 JAR 内**整体消失**（各 `.json`/`.vsh`/`.fsh`，共 9 文件） |
| `core/blit_screen.json` | `blend` + `samplers[DiffuseSampler]` + `uniforms[ModelViewMat, ProjMat, ColorModulator]` | 只剩 `samplers`，`uniforms` 为 `[]` |
| `core/blit_screen.vsh` / `.fsh` | 像素坐标 + 矩阵 + UV/Color 属性 + `vertexColor*ColorModulator` | 0..1 归一化坐标 + 只读 Position，片元直接采样 |
| `shaders/program/*.json` 的 `blend` | 由 `EffectInstance` 解析 | **仍然解析**（`gej.class` 常量池仍在） |

## 2. `blend` 的解析链被整段删除

### 2.1 源码证据

| 位置 | 删除内容 |
| :--- | :--- |
| [补丁 :6580](../../../refer/diff/33-34.patch#L6580) | `private final BlendMode blend;` |
| [补丁 :6597](../../../refer/diff/33-34.patch#L6597) | `this.blend = parseBlendNode(GsonHelper.getAsJsonObject(jsonObject, "blend", null));` |
| [补丁 :6633-6689](../../../refer/diff/33-34.patch#L6633-L6689) | 整个 `public static BlendMode parseBlendNode(JsonObject jsonObject)`（含 `func` / `srcrgb` / `dstrgb` / `srcalpha` / `dstalpha` 五个键的解析与 `BlendMode.stringToBlendFunc/stringToBlendFactor` 调用） |
| [补丁 :6698](../../../refer/diff/33-34.patch#L6698) | `apply()` 里的 `this.blend.apply();` |

### 2.2 字节码佐证（两个 JAR 的常量池精确 token 扫描）

| 类 | 24w20a | 24w21a |
| :--- | :--- | :--- |
| `ShaderInstance` | `get.class` 含 `blend`、`func`、`srcrgb`、`dstrgb`、`srcalpha`、`dstalpha` | `gfh.class` **六个字符串全 0 命中** |
| `EffectInstance` | `gdv.class` 含同样六个 | `gej.class` **同样六个仍然在** |

24w21a 的 `gfh.class` 常量池里与着色器相关的字符串只剩：`shaders`、`shaders/core/`、`shaders/include/`、`vertex`、`fragment`、`samplers`、`uniforms`、`ModelViewMat`、`ProjMat`、`TextureMat`、`ScreenSize`、`ColorModulator`、`Light0_Direction`、`Light1_Direction`、`GlintAlpha`、`FogStart`、`FogEnd`、`FogColor`、`FogShape`、`LineWidth`、`GameTime`、`ChunkOffset`，以及两条错误文案（`Shader {} could not find sampler named {} in the specified shader program.` / `Shader {} could not find uniform named {} in the specified shader program.`）。

### 2.3 结论：字段级静默失效，不是文件级失效

`ShaderInstance` 的 JSON 读取是「按名取已知键」：

- 键存在 ⇒ 解析；键不存在 ⇒ 走默认；
- 包里**多出**一个已不被读取的键（`blend`）⇒ Gson 路线不会因为未知字段报错。

所以旧包覆写的 `core/*.json` 即使还写着 `blend`，**仍然会被正常打开、解析、编译、链接**，只是那块混合配置不再生效。24w21a 之后混合状态由 `RenderType.CompositeState` 的透明度状态决定。

这也解释了为什么原版要把 59 个程序的 blend **全部删掉**——它们本来就都是同一个值，属于全局兜底而非逐程序配置。

### 2.4 `program/*.json` 不能跟着删

`EffectInstance`（后处理程序）在 24w21a **仍然解析** `blend/func/srcrgb/dstrgb/srcalpha`。两条解析链在 24w21a 分道：

- `shaders/core/*.json` ⇒ `ShaderInstance` ⇒ blend 死；
- `shaders/program/*.json` ⇒ `EffectInstance` ⇒ blend 活。

任何「把 core 的结论推广到 program」的实现都会把仍然生效的后处理混合配置误判成死字段。

## 3. 三个核心程序退役

### 3.1 消费者归零实证

用精确 token 正则（`token(?![A-Za-z0-9_])`）扫描两个 JAR 全部 class 的常量池：

| 程序名 | 24w20a 出现于 | 24w21a 出现于 |
| :--- | :--- | :--- |
| `position_color_tex` | `gdy.class`（GameRenderer） | **无（0 命中）** |
| `rendertype_armor_glint` | `gdy.class` | **无** |
| `rendertype_glint_direct` | `gdy.class` | **无** |
| `position_tex_color`（对照，仍活） | `gdy.class` | `gem.class`（新 GameRenderer） |
| `rendertype_armor_entity_glint`（对照，仍活） | `gdy.class` | `gem.class` |
| `rendertype_glint`（对照，仍活） | `gdy.class` | `gem.class` |

`ShaderInstance` 的实例化入口只有 `GameRenderer` 的固定预加载清单（`preloadShader(resourceProvider, name, vertexFormat)` 系列）。清单里没有名字，包内同名文件就**永远打不开**——不是「解析失败」，是「没人去找它」。

### 3.2 驱动源码

| 改动 | 位置 |
| :--- | :--- |
| 删 `POSITION_COLOR_TEX_SHADER` / `RENDERTYPE_ARMOR_GLINT_SHADER` / `RENDERTYPE_GLINT_DIRECT_SHADER` 三个状态常量 | [补丁 :6232-6254](../../../refer/diff/33-34.patch#L6232-L6254) |
| 删 `ARMOR_GLINT` / `GLINT_DIRECT` 两个 RenderType 与 `armorGlint()` / `glintDirect()` 工厂 | [补丁 :6279-6344](../../../refer/diff/33-34.patch#L6279-L6344) |
| `GameRenderer` 删静态字段与 getter，预加载清单去掉两项 | [补丁 :4401](../../../refer/diff/33-34.patch#L4401) / [:4542-4544](../../../refer/diff/33-34.patch#L4542-L4544) |
| `LevelRenderer` 删两处 `endBatch(armorGlint()/glintDirect())` | [补丁 :4968](../../../refer/diff/33-34.patch#L4968) / [:4971](../../../refer/diff/33-34.patch#L4971) |
| `ItemRenderer`：`getArmorFoilBuffer` 4 参 → 3 参、删 `getCompassFoilBufferDirect` | [补丁 :10057-10088](../../../refer/diff/33-34.patch#L10057-L10088) |
| 调用方 `ElytraLayer` 同步 | [补丁 :11124-11128](../../../refer/diff/33-34.patch#L11124-L11128) |

### 3.3 后继程序逐个对照（为什么不改名搬过去）

| 退役 | 24w21a 里语义最近的后继 | 差异 | 能否等价搬迁 |
| :--- | :--- | :--- | :--- |
| `position_color_tex` | `position_tex_color` | `.vsh`/`.fsh` 仅属性声明与输出顺序互换（语义等价）；JSON 差 vertex/fragment ID 与 `attributes` 数组 | **否**：后继本就活着，改名等于把作者的定制扩用到原本没瞄准的 HUD 绘制路径 |
| `rendertype_armor_glint` | `rendertype_armor_entity_glint` | 阶段文本**逐字节相同**，JSON 仅差 ID | **否**：同上，两条绘制路径被合并到同一个程序，搬过去就污染了原本的 armor entity glint |
| `rendertype_glint_direct` | `rendertype_glint` | 阶段文本**逐字节相同**，JSON 仅差 ID | **否**：同上 |

补充：24w21a 的 5 个附魔光效程序（`rendertype_glint`、`rendertype_entity_glint`、`rendertype_armor_entity_glint`、`rendertype_entity_glint_direct`、`rendertype_glint_translucent`）的 `.vsh`/`.fsh` 全部逐字节相同——原版本来就用同一份阶段代码 + 不同的 RenderType 状态来区分效果。这意味着「阶段文本相同」根本不能当作「同一个程序」的证据。

**处置：删文件 + 警告点名后继，由作者决定搬不搬。**

## 4. `blit_screen`：唯一仍被消费但语义已变的程序

### 4.1 消费链（字节码级）

| 环节 | 24w20a | 24w21a |
| :--- | :--- | :--- |
| 预加载 | `GameRenderer`（`gdy.class`）`ldc "blit_screen"` + `putfield e:Lget;` | `GameRenderer`（`gem.class`）`ldc "blit_screen"` + `putfield e:Lgfh;` |
| 预加载失败 | 抛 `RuntimeException("could not preload blit shader")` | 同左；字段非空时另抛 `"Blit shader already preloaded"` |
| 实际使用 | `PostPass`（`eza.class`）私有 blit 方法：`getfield gdy.e:Lget;`（无空检查） | `PostPass`（`ezp.class`）同一方法：`getfield gem.e:Lgfh;` + `Objects.requireNonNull(…, "Blit shader not loaded")` |
| 送入的几何 | 4 顶点 `(0,h,0) (w,h,0) (w,0,0) (0,0,0)`，带 UV(0..1) 与白 Color（`sipush 255` ×4） | 4 顶点 `(0,0,0) (1,0,0) (1,1,0) (0,1,0)`，**只有 Position** |
| 投影 | `new Matrix4f().setOrtho(0, w, h, 0, 1000.0F, 3000.0F)` + `RenderSystem.setProjectionMatrix` | **无 setOrtho、无 setProjectionMatrix**（顶点已在 NDC 空间） |

第二消费方：`PostChain`（`fgi.class`）也持有 `(gem, e, ()V)` 的字段引用，用于缺省 blit。

### 4.2 三件套逐层对照

| 文件 | 24w20a | 24w21a |
| :--- | :--- | :--- |
| `core/blit_screen.json` | `{"blend":{…},"samplers":[{"name":"DiffuseSampler"}],"uniforms":[{"name":"ModelViewMat",…},{"name":"ProjMat",…},{"name":"ColorModulator",…}]}` | `{"samplers":[{"name":"DiffuseSampler"}],"uniforms":[]}` |
| `core/blit_screen.vsh` | `in vec3 Position; in vec2 UV; in vec4 Color; uniform mat4 ModelViewMat; uniform mat4 ProjMat; out vec2 texCoord; out vec4 vertexColor; void main(){ gl_Position = ProjMat * ModelViewMat * vec4(Position,1.0); texCoord = UV; vertexColor = Color; }` | `in vec3 Position; out vec2 texCoord; void main(){ vec2 screenPos = Position.xy * 2.0 - 1.0; gl_Position = vec4(screenPos.x, screenPos.y, 1.0, 1.0); texCoord = Position.xy; }` |
| `core/blit_screen.fsh` | `uniform sampler2D DiffuseSampler; uniform vec4 ColorModulator; in vec2 texCoord; in vec4 vertexColor; out vec4 fragColor; void main(){ vec4 color = texture(DiffuseSampler, texCoord) * vertexColor * ColorModulator; fragColor = color; }` | `uniform sampler2D DiffuseSampler; in vec2 texCoord; out vec4 fragColor; void main(){ fragColor = texture(DiffuseSampler, texCoord); }` |

顶点格式也随之从 `POSITION_COLOR_TEX`（或带 UV0 的旧格式）变成纯 `POSITION`（24w21a `gem.class` 预加载时传的是 `getstatic fba.a` 的 POSITION 格式）。

### 4.3 旧覆写在新版会发生什么

| 旧文件 | 新版行为 |
| :--- | :--- |
| 旧 `.vsh` | 把 0..1 的 Position 当屏幕像素坐标，再乘引擎**不再设置**的 `ModelViewMat` / `ProjMat`（uniform 值是未初始化的单位/零矩阵）⇒ 顶点落到屏幕外或全部堆在左下角，全屏 blit 只覆盖一小块或整屏变黑 |
| 旧 `.fsh` | 乘上不再被赋值的 `vertexColor`（顶点属性已不提供，默认 0 或未定义）与 `ColorModulator` ⇒ 画面变黑或完全透明 |
| 旧 `.json` | `blend` 被忽略（无害），但 `uniforms` 里那三个名字在新版引擎里根本不会被灌值 |

**不是崩溃，是渲染错误。** 这属于「能加载、但画面被弄坏」。

### 4.4 为什么不自动改写成新契约

1. **`.fsh` 的定制体普遍依赖 `vertexColor` / `ColorModulator`**：原版 fsh 就是靠这两个做颜色调制；机械删掉这两行会让作者的表达式引用不存在的符号，GLSL 编译直接失败。
2. **编译失败的代价不对称**：`blit_screen` 由 `GameRenderer` 预加载，失败抛 `RuntimeException("could not preload blit shader")`；后续版本里它又成为后处理链（`blur`、`entity_outline` 等）的公共 blit 通道。一旦编译失败，整条后处理链都会挂掉，比「画面画歪」严重得多。
3. **作者意图不可推导**：作者可能只是想调采样色彩，也可能想改采样坐标；强行套用原版新契约等于替他做了选择。

**处置：删文件 + 警告说明新契约（Position 已是 0..1、无矩阵、无 UV/Color 属性），回退原版。**

## 5. 26.4 源码交叉验证

| 结论 | 证据 |
| :--- | :--- |
| 三个退役 stem 在 26.4 全树不存在 | `grep -rn 'position_color_tex\|rendertype_armor_glint\|rendertype_glint_direct'` 结果为 0 |
| `blit_screen` 在 26.4 只剩片元角色 | `src/net/minecraft/client/renderer/pipeline/RenderPipelines.java:541` `ENTITY_OUTLINE_BLIT`、`:542` `TRACY_BLIT`、`:552` `BLIT_SKY` 三条都是 `withVertexShader("core/screentriangle")` + `withFragmentShader("core/blit_screen")` |
| 旧的 blend 解析在 26.4 彻底消失 | `grep -rn 'srcrgb\|dstrgb\|parseBlend'` 全树 0 命中；`ShaderInstance.java` 已不存在（只剩 `ShaderManager.java` + `pipeline/` 包） |
| 26.4 仍无条件加载所有 shader 文件 | `ShaderManager.loadConfigs` 用 `manager.listResources("shaders", id -> true)` 加载全部 `.vsh`/`.fsh` 与 `shaders/include/*.glsl`，只有 `compiledRequiredPipelines` 失败才抛异常 |

## 6. 迁移判定汇总

| 目标 | 判定 | 理由 | 落地 |
| :--- | :--- | :--- | :--- |
| `core/*.json` 的 `blend` | **保留文件，仅当值非默认时警告** | 多余字段不阻断加载；原版默认值行为等价；非默认值才真的失去配置 | `warnIgnoredBlend` |
| `position_color_tex`（3 文件） | **删除 + 警告** | 24w21a 无装载入口；后继活着、不可等价搬迁 | `deleteRetiredCorePrograms` |
| `rendertype_armor_glint`（3 文件） | **删除 + 警告** | 同上 | 同上 |
| `rendertype_glint_direct`（3 文件） | **删除 + 警告** | 同上 | 同上 |
| `blit_screen`（3 文件） | **删除 + 警告新契约** | 仍被预加载与 PostPass 消费，但旧契约在新版会画错；自动改写会导致编译失败 | `deleteRetiredBlitScreen` |
| `program/*.json` 的 `blend` | **不动** | 两条解析链分道，program 的 blend 仍活 | 不扫 `shaders/program/` |
| 非 `minecraft` 命名空间的 `shaders/**` | **不动不警告** | 原版装载入口全部走 `withDefaultNamespace`，自定义命名空间在那条链上本来就没有消费者 | `fold` 前缀比对只放行 `assets/minecraft/shaders/core/` |

## 7. 项目落地

[Shader34Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader34Upgrades.java) 是格式 34 的唯一入口，由 [IntermediatePackUpgrades 的 `case 34`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L104-L107) 调用，`apply` 三步：

1. `deleteRetiredCorePrograms`：`RETIRED_PROGRAMS` 三对「退役 stem → 后继 stem」，命中 `core/<stem>.{json,vsh,fsh}` 的每个文件**单独** `deleteFile` + 单独警告（警告里写清预加载入口已删、后继是谁、为什么不改名）。
2. `deleteRetiredBlitScreen`：`blit_screen.{json,vsh,fsh}` 删除 + 警告新契约（0..1 归一化 + 无矩阵 + 无 UV/Color）。
3. `warnIgnoredBlend`：只扫 `core/*.json`，`containsKey("blend")` 后按 `parseBlendNode` 语义还原生效组合（`func` 缺省 `add`；`srcalpha`/`dstalpha` 缺省继承 RGB），非默认值（含 `blend` 不是对象）才告警，**文件一律保留**。

为什么按「生效组合」而不是按字面比较：原版 59 个 core JSON 写的是三键形式，若作者显式补上 `srcalpha`/`dstalpha` 且值相同，字面比较会误报；而这两个键缺省时本来就继承 RGB，实际混合状态完全一样。

为什么 `blend` 不按「无法消费即删」处理：`ShaderInstance` 是按名取已知字段的 Gson 解析，多出来的 `blend` 键不参与反序列化、也不报错，文件照常加载编译——这是**失效的字段**，不是**失效的文件**。删掉它会让作者失去这段配置的原文（将来手动修也找不回来），而保留没有任何加载代价。
