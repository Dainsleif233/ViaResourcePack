# post 链 schema 重写（Format 35）

## 1. 一句话结论

`shaders/post/*.json` 在 24w33a 从「临时 target 数组 + intarget/outtarget/auxtargets」改为「与 FrameGraph 对齐的 inputs/output 对象模型」，**旧文件在新 Codec 下必然解析失败**；失败被调用方 `catch` 掉，只让该后处理效果失效、不阻断资源包加载。因此这类文件属「无法消费」，按项目口径删除并留痕。

## 2. 解析层：`PostChain.parseXxxNode` 被 record Codec 取代

1.21.1 的 `PostChain` 手写三段解析（全部在本次补丁中删除）：

| 方法 | 处理 | 结果 |
| :--- | :--- | :--- |
| `parseTargetNode(JsonElement)` | 字符串 → `addTempTarget(name)` 满屏；对象 → `name` + 可选 `width`/`height`，重名抛 `" is already defined"` | `Map<String, Target>` |
| `parsePassNode(JsonObject)` | `name` / `intarget` / `outtarget` 必填，`use_linear_filter` 可选，`auxtargets` 每项 `{name, id}`，`id` 以 `:depth` 结尾则取深度附件 | `PostPass` |
| `parseUniformNode(JsonArray)` | 数组里每一项是一个 `{name, values}` | 逐个 `list.add` |

24w33a 改成 [PostChainConfig（补丁 :29236）](../../../refer/diff/34-35.patch#L29236) 这个 `record`：

| record | 字段 | 关键约束 |
| :--- | :--- | :--- |
| `PostChainConfig` | `Map<ResourceLocation, InternalTarget> internalTargets` + `List<Pass> passes` | 两个键都是 `optionalFieldOf`：`"targets"` 缺省 `Map.of()`、`"passes"` 缺省 `List.of()` |
| `InternalTarget` | `FullScreenTarget`（`Codec.unit` ⇒ JSON `{}`）/ `FixedSizedTarget(width,height)` | `Codec.xor`；尺寸用 `ExtraCodecs.POSITIVE_INT` |
| `Pass` | `name` / `inputs` / `output` / `uniforms` | `output` 是 **必填** `fieldOf` —— 旧文件缺它必失败 |
| `Input` | `TextureInput(sampler_name, location, width, height, bilinear)` / `TargetInput(sampler_name, target, use_depth_buffer?, bilinear?)` | `Codec.xor`；`INPUTS_CODEC` 额外校验重名：`"Encountered repeated sampler name: "` |
| `Uniform` | `name` + `values`（`Codec.FLOAT.sizeLimitedListOf(4)`） | 最多 4 个 float |

## 3. 加载层：外部 target 校验与新容错

`PostChain` 的构造器私有化，入口换成：

| 项 | 内容 |
| :--- | :--- |
| 新入口 | `public static PostChain load(ResourceProvider, TextureManager, ResourceLocation, Set<ResourceLocation> allowedExternalTargets)`（[补丁 :28803](../../../refer/diff/34-35.patch#L28803)） |
| 解析 | `PostChainConfig.CODEC.parse(JsonOps.INSTANCE, jsonObject).getOrThrow(JsonSyntaxException::new)` |
| 外部 target 校验 | passes 引用的 target 减去 `internalTargets` = 外部集合，与白名单求差；非空则 `throw new ChainedJsonException("Referenced external targets are not available in this context: " + set3)`（[补丁 :28838](../../../refer/diff/34-35.patch#L28838)） |
| 主 target 常量 | `PostChain.MAIN_TARGET_ID = ResourceLocation.withDefaultNamespace("main")`（[补丁 :28776](../../../refer/diff/34-35.patch#L28776)） |
| 纹理型 input | 路径 `resourceLocation.withPath(p -> "textures/effect/" + p + ".png")`，不存在抛 `"Texture '" + id + "' does not exist"` |
| uniform 校验 | `createPass` 里取 `getEffect().getUniform(name)`，为 null 抛 `"Uniform '" + name + "' does not exist"` |

调用方白名单（四个消费点）：

| 调用点 | 允许的外部 target | 补丁行号 |
| :--- | :--- | :--- |
| `GameRenderer` 后处理 | `Set.of(PostChain.MAIN_TARGET_ID)` | [:23422](../../../refer/diff/34-35.patch#L23422) |
| `GameRenderer` 模糊 | `Set.of(PostChain.MAIN_TARGET_ID)` | [:23432](../../../refer/diff/34-35.patch#L23432) |
| `LevelRenderer` 实体描边 | `Set.of(LevelTargetBundle.MAIN_TARGET_ID, LevelTargetBundle.ENTITY_OUTLINE_TARGET_ID)` | [:25283](../../../refer/diff/34-35.patch#L25283) |
| `LevelRenderer` 半透明排序 | `LevelTargetBundle.SORTING_TARGETS`（main/translucent/item_entity/particles/weather/clouds） | [:25314](../../../refer/diff/34-35.patch#L25314) |

**容错等级**：四个调用点全部包 `catch (IOException)` → `"Failed to load shader: {}"` / `catch (JsonSyntaxException)` → `"Failed to parse shader: {}"`，失败只把 chain 置 null。⇒ **post 链解析失败不会让资源包加载失败**，只是该效果不生效。

## 4. 运行层：`PostPass` 的 Input 体系与后缀约定

旧的 `PostPass` 把 sampler 名写死：

- `process(float)` 里固定 `setSampler("DiffuseSampler", mainTarget)`、`safeGetUniform("InSize").set(w,h)`；
- `auxtargets` 每项按序号 `setSampler(auxName, ...)` + `safeGetUniform("AuxSize" + i)`；
- 自建 `setOrthoMatrix(0, w, h, 0, 1000, 3000)` 后喂真实像素坐标的 4 顶点。

24w33a 换成 [PostPass（补丁 :29374）](../../../refer/diff/34-35.patch#L29374) 的 Input 组合：

| 类 | bindTo 行为 |
| :--- | :--- |
| `TargetInput` | `renderTarget.setFilterMode(bilinear ? GL_LINEAR : GL_NEAREST)`；`effectInstance.setSampler(samplerName + "Sampler", depthBuffer ? getDepthTextureId : getColorTextureId)`；`safeGetUniform(samplerName + "Size").set(width, height)` |
| `TextureInput` | `setSampler(samplerName + "Sampler", texture::getId)` + `safeGetUniform(samplerName + "Size").set(width, height)` |
| 公共 | 只再设 `ProjMat`/`OutSize`/`Time`/`ScreenSize`；**`InSize` 与 `AuxSize<i>` 不再由 Java 侧赋值** —— 它们必须由 `sampler_name` 派生 |

这就是本边界最容易被漏掉的契约：**JSON 里写 `"sampler_name": "In"`，GLSL 里就必须是 `uniform sampler2D InSampler;`、尺寸是 `InSize`**。名字不对不会报错，只会采样到空纹理（引擎 `setSampler` 找不到该 uniform 时静默跳过）。

## 5. 六套原版 post 链逐条对照

| 链 | 1.21.1 | 24w33a |
| :--- | :--- | :--- |
| `blur` | `targets:["swap"]`；**6 个** `box_blur` pass 交替 main↔swap，`use_linear_filter:true`；uniforms 只有 `BlurDir`（第 3~6 个 pass 额外带 `RadiusMultiplier` 0.5/0.25） | `targets:{"swap":{}}`；同样 6 个 pass，每个 1 个 input `{sampler_name:"In", target:"minecraft:main"或"swap", bilinear:true}`；uniforms **一字未变**（`BlurDir` + 后 4 个 pass 的 `RadiusMultiplier`） |
| `creeper` | `targets:["swap"]`；`color_convolve`(main→swap) + `bits`(swap→main) | 同结构，改 inputs/output，`sampler_name:"In"`、无 bilinear |
| `invert` | `targets:["swap"]`；`invert`(main→swap, `InverseAmount` 0.8) + `blit`(swap→main) | 同语义改写 |
| `spider` | `targets:["largeBlur","smallBlur","temp","swap"]`（camelCase）；4 个 `box_blur`(Radius 15/15/7/7) + **5 个 `spider` pass**，每个带 `auxtargets:[{name:"BlurSampler", id:<largeBlur\|temp\|swap>}]` | `targets:{"large_blur":{},"small_blur":{},"temp":{},"swap":{}}`（snake_case）；5 个 `spider` pass 各 **2 个 input** `In`(取上一 pass 的输出) + `Blur`(取另一个 blur target) |
| `entity_outline` | `targets:["swap","final"]`；`entity_outline`(final→swap) + 两次 `entity_outline_box_blur`(BlurDir 1,0 / 0,1) + `blit`(swap→final) | input target 用**外部** `minecraft:entity_outline`；末 pass `blit` |
| `transparency` | `targets` 7 个（water/translucent/itemEntity/particles/clouds/weather/final）；单 pass `intarget:main` + 11 条 `auxtargets`（`DiffuseDepthSampler` = `minecraft:main:depth` …）；末 `blit`(final→main) | `targets` **只剩 `{final:{}}`（`water` 消失）**；单 pass 12 个 input：`Main/MainDepth/Translucent/TranslucentDepth/ItemEntity/ItemEntityDepth/Particles/ParticlesDepth/Clouds/CloudsDepth/Weather/WeatherDepth`（深度用 `use_depth_buffer:true`）；末 `blit` |

> `transparency` 的 `water` target 消失是本边界原版链自身的一次删减：新链不再单独给水面开 target，水面直接并入 `translucent`。作者的旧链若依赖 `water`，机械翻译后仍会缺 target。

## 6. program 侧同步改名（A 类）

`PostPass` 的绑定名变了，原版 program 也必须跟着改，实测清单：

| 文件 | 改名 |
| :--- | :--- |
| `program/{bits,blit,box_blur,color_convolve,entity_outline_box_blur,entity_sobel,invert,spiderclip}.fsh` | `uniform sampler2D DiffuseSampler` → `InSampler`（`spiderclip` 另保留 `BlurSampler`） |
| `program/transparency.fsh` | `DiffuseSampler`/`DiffuseDepthSampler` → `MainSampler`/`MainDepthSampler`，其余 `*Sampler`/`*DepthSampler` 不变 |
| 对应 `program/*.json` 的 `samplers[].name` | 同步改 |
| `program/*.json` 的 `blend`/`attributes`/`uniforms` | **一字未动**（`box_blur.json` 仍 `{"func":"add","srcrgb":"one","dstrgb":"zero"}`、`attributes:["Position"]`） |

特别注意：`bits.fsh`、`color_convolve.fsh`、`spiderclip.fsh` 里的 `InSize` **两版都有**，不需要改 —— 因为新链里 `sampler_name` 就是 `"In"`，引擎会自动生成 `InSize`。若把 `sampler_name` 写成别的名字，这三个 program 立刻拿不到尺寸。

## 7. 与后续节点的边界（不要合并处理）

| 节点 | 形态 |
| :--- | :--- |
| **35（本文）** | 目录仍 `shaders/post/*.json`；pass 键 `name/inputs/output/uniforms`；`targets` 值 `{}` 或 `{width,height}` |
| 36 | 目录迁到 `post_effect/`；pass 的 `name` 原位换成 `program`（见 [Shader36Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L135)） |
| 52 | 字段再改为独立 `vertex_shader`/`fragment_shader` |
| 26.4（现网） | `POST_CHAIN_ID_CONVERTER = FileToIdConverter.json("post_effect")`；`targets` 值增加 `persistent`/`clear_color`；`Pass` 不再有 `name`，改 `vertex_shader`/`fragment_shader` |

三个节点的判定条件互相排斥：本节点判定「是否新 schema」只能看 `inputs/output` 与 `targets` 形态，**不能**用 36/52 的字段判定，否则会把已经是本节点新形态的链误判为旧链、或在 36 节点之前就把它删掉。

## 8. 迁移判定

| 项 | 判定 | 理由 |
| :--- | :--- | :--- |
| 旧 schema 的 `shaders/post/*.json` | **删 + 警告** | 新 Codec 下必解析失败；删除后回退原版同名新链，效果恢复可用 |
| 已是新 schema 的同名文件 | 不动 | 作者已按新契约写好，照常生效 |
| program 的 `DiffuseSampler`/`DiffuseDepthSampler` | **可自动改名**（白名单） | 名字变了、语义位置没变；不改则黑屏 |
| 作者的 `auxtargets` 自定义 sampler | 不做 | 名字由作者定义，无对应表；且旧链已被删 |

**不自动把旧链翻译成新链**的理由（三条）：

1. **旧 `auxtargets[].name` 是完整 sampler 名，新 `sampler_name` 只是前缀** —— 翻译要同时改 JSON 和 GLSL，而 GLSL 是作者的定制体，无法保证改名后仍编译。
2. **旧 `use_linear_filter` 是链级开关，新 `bilinear` 是 input 级** —— 语义粒度不同，无法一一映射。
3. **原版链自身也变了**（`transparency` 的 target 从 7 收到 1、`water` 消失、`entity_outline` 的 `final` 换成外部 target `minecraft:entity_outline`）—— 作者的旧链即使翻译成功，其结构也已不再对应新版渲染目标集合。

## 9. 项目落地

[Shader35Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader35Upgrades.java) 的 `deleteLegacyPostChains` 只扫 `assets/minecraft/shaders/post/*.json`（`UpgradeWorkspace.fold` 前缀比对），判据是 `isLegacyPostChain`：「`targets` 是数组」或「任一 pass 带 `intarget`/`outtarget`/`auxtargets`」。命中即 `deleteFile` + 警告「旧键不再解析、该链再也加载不了，已删除以回退原版新链」。

> 判据**不能只看 `targets` 类型**：`targets` 在新 Codec 里是 `optionalFieldOf("targets", Map.of())`，作者省略它、只写 `{"passes":[...]}` 是合法的新写法，照删会误伤。这条已由 `acceptsNewSchemaThatOmitsTheTargetsField` 用例固定。

program 侧的 `DiffuseSampler`/`DiffuseDepthSampler` 改名同样落在 `Shader35Upgrades.renameProgramSamplers`，白名单钉死原版文件名的 `.json` 与 `.fsh` 两份，用整词匹配改，`InSize` 不动（它由 `sampler_name = "In"` 派生）。
