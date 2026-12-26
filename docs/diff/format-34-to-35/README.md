# Format 34 → 35 源码级变更分析（1.21.1 → 24w33a）

本文档基于反混淆源码补丁 [refer/diff/34-35.patch](../../../refer/diff/34-35.patch)（**684 个客户端类文件**：515 改 + 145 新增 + 24 删除，共 **50647 行** diff、**1768** 个 hunk、**+17480 / −13405**），结合 `1.21.1` / `24w33a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对、逐类常量池精确 token 扫描与 `javap` 反汇编，梳理资源包格式从 **Format 34**（`24w21a` ～ `1.21.1`）跃迁至 **Format 35**（`24w33a` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"1.21.1"` → `"24w33a"` 为锚点确认（[补丁 :21974-21982](../../../refer/diff/34-35.patch#L21974-L21982)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 34, data 48}` 与 `{resource 35, data 49}`（`world_version` `3955` → `4058`）。**Format 35 的首发快照就是 24w33a**（[refer/pack-version-changes.txt:31](../../../refer/pack-version-changes.txt#L31)）。

**核心结论**

1. **这是本项目至今为止着色器层改动最集中的边界**：`shaders/post/*.json` 的整份 schema 被重写（旧 `targets` 数组 + `intarget/outtarget/auxtargets` → 新 `targets` 对象 + `inputs/output`），`ShaderInstance` 的 `ChunkOffset` uniform 改名为 `ModelOffset`，`rendertype_clouds` 三件套整体重写，`blit_screen` 的 sampler 改名，并新增一个 `lightmap` 核心程序。
2. **post 链是 C 类死文件，必须删**：旧 schema 在新 `PostChainConfig.CODEC` 下**必然解析失败**（`targets` 要 `Codec.unboundedMap` 而旧文件是数组；旧 pass 缺必填 `output`）。解析失败被 `GameRenderer` / `LevelRenderer` 的 `catch` 吞掉，只让该后处理效果失效、不阻断资源包加载——正是「无法消费」的标准形态。
3. **sampler 改名是「能加载、采样不到」的 A 类静默错误**：`PostPass` 现在按 `input.samplerName() + "Sampler"` 绑定 sampler，原版 program 的 GLSL 与 JSON 已同步从 `DiffuseSampler` 改成 `InSampler`（transparency 是 `MainSampler`/`MainDepthSampler`）。作者覆写若沿用旧名，新版绑不上，整条后处理黑屏或失效。
4. **`ChunkOffset` → `ModelOffset` 是静默错位**：`ShaderInstance` 改成 `getUniform("ModelOffset")`，旧覆写的 `.json` 声明了旧名、`.vsh` 读旧名，新引擎取不到值 ⇒ uniform 恒为 0 ⇒ **区块叠在原点渲染**。这是能编译、能加载、画面全错的典型。
5. **`rendertype_clouds` 三件套被整体重写，旧覆写不再成立**：顶点格式从 `POSITION_TEX_COLOR_NORMAL` 降为 `POSITION_COLOR`，`RenderType` 不再绑定 `textures/environment/clouds.png`，`.vsh` 删掉 `UV0`/`Normal` 输入、`.fsh` 删掉 `Sampler0` 采样——旧覆写要么编译失败，要么采样到空纹理。
6. **`lightmap` 是纯新增**（`core/lightmap.json` + `core/lightmap.fsh`）：光照贴图从 CPU 逐像素生成改为 GPU 着色器。旧包不可能有同名文件，属新特性，按红线 12 不补齐、不伪造。
7. **bundle 与附魔光效有两处 B 类死文件**：`models/item/bundle_filled.json`、`textures/item/bundle_filled.png`、`textures/gui/sprites/container/bundle/{background,blocked_slot,slot}.png` 与 `background.png.mcmeta` 在 24w33a 全部失去消费者（字符串级 0 命中）；`textures/misc/enchanted_item_glint.png.mcmeta` 是**孤儿边车**（主图早在 1.20.x 就改名，24w33a 删掉它、给两张真图补边车）。
8. **语言层零迁移**：新增 `lang/deprecated.json` 由**客户端 classpath 硬编码加载**（`DeprecatedTranslationsInfo.loadFromDefaultResource()`），不从资源包读取，旧包 lang 里的死键不阻断加载，`*.new` 后缀重命名也由客户端自己消化。
9. **迁移实现对比：5 项缺口已全部补齐**。节点 `35` 收录在 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L108-L112) 的 `case 35` 调用 [Shader35Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader35Upgrades.java)（post 链删除 + program/core 改名 + 云程序删除）与 `removeRetiredBundleAndGlint35`（bundle 与光效死文件），11 个用例见 [IntermediateFormat35UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat35UpgradeTest.java)。逐项对照见 §4。

---

## 1. 版本与格式跃迁事实（684 个文件全览）

按职责把 [refer/diff/34-35.patch](../../../refer/diff/34-35.patch) 的 **684** 个文件划分为互斥的 **8 组**（`92 + 173 + 126 + 16 + 68 + 93 + 46 + 70 = 684`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 实体渲染状态 | 92 | `renderer/entity/state/**`：45 个 `*RenderState` 新增 + 其余改造，渲染器与模型状态彻底解耦 | 无 |
| 实体渲染器 | 173 | `renderer/entity/**`：全面改为「渲染器 + 状态对象」两段式 | 无 |
| 客户端模型 | 126 | `client/model/**`：`Model` → `EntityModel`/`ModelPart` 体系重写，删 `HierarchicalModel` 等 9 个基类 | 无（`models/**` JSON 结构不变） |
| 方块模型加载 | 16 | `renderer/block/**`：新增 `UnbakedBlockStateModel` / `VariantSelector` 等 | 无（见 §2.5） |
| 渲染根目录 | 68 | `PostChain`、`PostChainConfig`（新增）、`PostPass`、`ShaderInstance`、`LevelTargetBundle`、`CloudRenderer`（新增）、`SkyRenderer`（新增）、`LightTexture`、`Renderer`、`SectionCompiler` 等 | **有**（见 §2） |
| 界面屏幕 | 93 | `gui/screens/**`：配方书删 `AbstractFurnaceRecipeBookComponent`/`Blasting`/`Smelting`/`Smoking`/`GhostRecipe` 并新增 `CraftingRecipeBookComponent`/`FurnaceRecipeBookComponent`/`GhostSlots`/`SlotSelectTime`，`LevelLoadingScreen` 进度条重写，`ExperimentsScreen` 等杂项 | 无 |
| 界面其它 | 46 | `gui/**`：`GuiGraphics`、`MapRenderer`（删）、`ToastComponent`（删）、`BundleMouseActions`（新增）、`ClientBundleTooltip`、`Gui` 等 | **有**（bundle 精灵，见 §2.4） |
| 客户端其它 | 70 | `client/**`：`LocalPlayer`、`Minecraft`、`Options`、`SoundManager`、`tutorial/BundleTutorial`（删）、`resources/language/ClientLanguage`、`particle/**` 改造等 | **有**（deprecated.json，见 §2.5） |

> 注意：**本补丁只覆盖 `net/minecraft/client/**` 一侧**（684 个文件的路径前缀全部是 `net/minecraft/client/`）。共享侧（`net/minecraft/locale/**`、`net/minecraft/server/packs/**` 等）的改动不在补丁里，涉及共享类时必须用 JAR 字节码或后续版本的官方源码交叉验证 —— §2.5 的 `DeprecatedTranslationsInfo` 就是这种情况：24w33a 的 `tz.class` 在 JAR 里存在，但补丁里没有它的源文件，只有 `ClientLanguage` 的调用点（[补丁 :48848](../../../refer/diff/34-35.patch#L48848)）。

### 1.1 两个快照的资产与版本比对

| 项目 | 1.21.1（format 34） | 24w33a（format 35） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `30c73b1c5da787909b2f73340419fdf13b9def88` | `376d3cee0b5043b11163dfac67f0a6197c3e97bc` |
| 客户端 JAR 大小 | 26836906 B | 27245042 B |
| `version.json` 的 `pack_version` | `resource 34` / `data 48`（`world_version` 3955） | `resource 35` / `data 49`（`world_version` 4058） |
| JAR 内 `assets/` 条目数 | 8448 | 8459 |
| `assets/` 新增 / 删除 / 变更 | — | **18 / 7 / 104** |
| `shaders/core` JSON 数 / 文件总数 | 56 / 166 | 57 / 168（唯一新增 `lightmap.{json,fsh}`） |
| `shaders/post` 链数量 | 6 | 6（同名同集，全部改写） |
| `shaders/program` 文件数 | 24 | 24（18 个变更，无增删） |

> 关键：本边界的 `assets/` 差分**几乎全部集中在着色器上**（16 core + 6 post + 18 program = 40 / 104），而且`「文件数量不变、内容/契约整体换掉」`是本边界最主要的形态 —— 只数文件增删会完全错过 post 链 schema 重写这一类变化。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 18 | `shaders/core/lightmap.{json,fsh}`、`lang/deprecated.json`、`models/block/template_redstone_torch(_wall).json`、`models/item/{bordure_indented_banner_pattern,field_masoned_banner_pattern,bundle_open_back,bundle_open_front}.json`、`textures/item/` 同名 4 张、`textures/gui/sprites/container/bundle/bundle_progressbar_border.png(+.mcmeta)`、`textures/misc/{enchanted_glint_entity,enchanted_glint_item,nausea}.png.mcmeta` | 见 §2.3 / §2.4 |
| 删除 7 | `models/item/bundle_filled.json`、`textures/item/bundle_filled.png`、`textures/gui/sprites/container/bundle/{background.png,background.png.mcmeta,blocked_slot.png,slot.png}`、`textures/misc/enchanted_item_glint.png.mcmeta` | 见 §2.4 |
| 变更 16（core） | `blit_screen.{json,fsh}`、`position_tex_color.fsh`、`rendertype_clouds.{json,vsh,fsh}`、`rendertype_{cutout,cutout_mipped,solid,translucent,tripwire}.{json,vsh}` | 见 §2.2 / §2.3 |
| 变更 6（post） | `blur`/`creeper`/`entity_outline`/`invert`/`spider`/`transparency` 的 `.json` | 见 §2.1 |
| 变更 18（program） | `bits.{fsh,json}`、`blit.{fsh,json}`、`box_blur.{fsh,json}`、`color_convolve.{fsh,json}`、`entity_outline.json`、`entity_outline_box_blur.{fsh,json}`、`entity_sobel.fsh`、`invert.{fsh,json}`、`spider.json`、`spiderclip.fsh`、`transparency.{fsh,json}` | 见 §2.2 |
| 变更 33（block 模型） | `comparator*`4、`repeater*`16、`template_torch(_wall)`、`redstone_torch*`4、`dragon_egg`、`flower_pot_cross`、`tinted_flower_pot_cross`、`scaffolding_unstable`、`small_dripleaf_*`、`template_vault` | 原版几何/父链重制，见 §2.5 |
| 变更 27（贴图） | `block/redstone_torch`、`entity/bee/bee_stinger`、`entity/fish/tropical_*`12、`entity/projectiles/*`3、`gui/sprites/container/loom/pattern_slot`、`item/bundle`、`item/*_banner_pattern`8 | 纯像素内容更新，非结构迁移 |
| 变更 2（item 模型） | `models/item/breeze_rod.json`（parent 改 `item/handheld`）、`models/item/bundle.json`（删 `overrides`、父链加 `minecraft:` 前缀） | 见 §2.4 / §2.5 |
| 变更 2（文案） | `lang/en_us.json`（6881 → 6876 键：+86 / −91 / 改 21）、`texts/credits.json` | 见 §2.5 |

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类：`shaders/post/*.json` 整份 schema 重写（旧文件必然解析失败）

| 层 | 1.21.1 | 24w33a |
| :--- | :--- | :--- |
| `targets` | 字符串数组 `["swap"]` / `["largeBlur",...]`，或 `{"name":..,"width":..,"height":..}` | `Codec.unboundedMap` 的对象：`{"swap": {}}`、`{"large_blur": {}, ...}`（空对象 = 满屏） |
| pass 键 | `name` / `intarget` / `outtarget` / `use_linear_filter` / `auxtargets[{name,id(可 :depth)}]` / `uniforms` | `name` / `inputs[{sampler_name,target,use_depth_buffer?,bilinear?}]` / `output` / `uniforms` |
| 命名 | `largeBlur` / `smallBlur` / `itemEntity`（camelCase） | `large_blur` / `small_blur` / `item_entity`（snake_case） |
| 解析 | `PostChain.parseTargetNode` / `parsePassNode` / `parseUniformNode` + `getTempTarget`/`addTempTarget`/`resize`/`setFilterMode` | 全删，改为 [PostChainConfig（补丁 :29236 新增）](../../../refer/diff/34-35.patch#L29236) 的 record `CODEC`；新增 `PostChain.load(..., Set<ResourceLocation> allowedExternalTargets)` |

**判定：需要迁移（删文件 + 逐条留痕）。** 旧的 `targets` 是 JSON 数组，新 Codec 要 `Codec.unboundedMap`（对象），解析**必定**失败；即使 `targets` 侥幸为空，旧 pass 也缺必填的 `output`。

**为什么只能删、不能自动翻译**：旧 `intarget/outtarget` 与新 `inputs/output` 之间不是一一对应 —— 旧 `auxtargets` 的 `name` 就是 GLSL 里的 sampler 变量名（如 `BlurSampler`），新 `sampler_name` 只写前缀（`Blur`），渲染时由引擎拼 `BlurSampler`；旧 `use_linear_filter` 是整条链的开关，新 `bilinear` 是**每个 input 独立**。更关键的是原版链自己也变了语义（`transparency` 从 7 个 target 收到 1 个、`water` target 整个消失、原版 pass 数从 2 涨到 12 个 input），作者的链即使机械翻译过去，重写的目标结构也不成立。

**容错实证**：`GameRenderer` 的 `PostChain.load` 包在 `catch (IOException) "Failed to load shader: {}"` / `catch (JsonSyntaxException) "Failed to parse shader: {}"` 里，`LevelRenderer` 同样 catch 后把 chain 置 `null`。⇒ **解析失败不阻断资源包加载**，只让该效果失效。

### 2.2 A 类：sampler 与 uniform 改名（能加载、采样不到）

| 变化 | 1.21.1 | 24w33a | 不改的后果 |
| :--- | :--- | :--- | :--- |
| post sampler 绑定名 | Java 侧固定 `setSampler("DiffuseSampler", ...)` + `InSize`/`AuxSize<i>` | `input.samplerName() + "Sampler"` 与 `+ "Size"` | 作者的 `DiffuseSampler` 拿不到纹理，后处理画面全黑/无效果 |
| core 区块 uniform | `ChunkOffset`（`ShaderInstance.CHUNK_OFFSET`） | `ModelOffset`（`MODEL_OFFSET`） | `getUniform("ModelOffset")` 取不到 ⇒ uniform 恒 0 ⇒ 区块叠在原点 |

**判定：可自动改名。** 两类都是「名字变了、语义位置没变」的纯重命名：

- 原版 9 个 program 的 `.fsh` 里 `uniform sampler2D DiffuseSampler;` → `InSampler`（`transparency` 是 `MainSampler`/`MainDepthSampler`），对应 `.json` 的 `samplers[].name` 同步；`blend`/`attributes`/`uniforms` 一字未动。
- 5 套区块 core（`solid`/`translucent`/`cutout`/`cutout_mipped`/`tripwire`）的 `.json` uniform 名 + `.vsh` 的 `uniform vec3 ChunkOffset;` 与使用处 `Position + ChunkOffset` → `ModelOffset`。

**但必须限定作用域**：只有原版列出的这些 program / core 才有确定的对应关系；作者自己新增的 sampler 不能猜。另外 `InSize` 这类尺寸 uniform 在新 schema 下由 `sampler_name` 派生（写 `In` 才有 `InSize`），原文里已经在用 `InSize` 的 program（`bits`、`color_convolve`、`spiderclip`）**GLSL 一行都不用改**。

### 2.3 A 类：`rendertype_clouds` 重写与 `lightmap` 新增

| 项 | 1.21.1 | 24w33a | 处置 |
| :--- | :--- | :--- | :--- |
| `rendertype_clouds.json` | `samplers:[{name:Sampler0}]` | `samplers:[]` + 新增 `ModelOffset` uniform | 旧覆写删（采样不到纹理） |
| `rendertype_clouds.vsh` | 读 `UV0`/`Normal`，输出 `texCoord0` | 只读 `Position`/`Color`，`pos = Position + ModelOffset`，`vertexColor = Color * ColorModulator` | 旧覆写删（顶点属性不存在 ⇒ 编译/链接失败） |
| `rendertype_clouds.fsh` | `texture(Sampler0, texCoord0) * vertexColor * ColorModulator` 后按 `color.a < 0.1` 丢弃 | 只剩 `fragColor = linear_fog(vertexColor, vertexDistance, FogStart, FogEnd, FogColor)` | 旧覆写删 |
| 顶点格式 | `DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL` | `POSITION_COLOR` | 引擎侧，无迁移动作 |
| `lightmap.json` / `lightmap.fsh` | **不存在** | 新增 9 个 uniform 的光照贴图程序 | 新特性，红线 12 不补齐 |

**判定：`rendertype_clouds` 删 + 告知；`lightmap` 不处理。** 云渲染从「采样 clouds.png 的公告板纹理」改成「按每格云高度打包顶点色、无纹理」，这是定义方式的变化，不是可机械改写的字段改名。作者若把云改成自己画的贴图云，新版已无对应入口。

### 2.4 B 类：bundle 与附魔光效的死文件

| 文件 | 1.21.1 的消费者 | 24w33a 的消费者 | 判定 |
| :--- | :--- | :--- | :--- |
| `models/item/bundle_filled.json` | `models/item/bundle.json` 的 `overrides[filled > 0]` | 无（原版删掉 overrides） | 删 |
| `textures/item/bundle_filled.png` | 上面那个模型 | 无 | 删 |
| `textures/gui/sprites/container/bundle/background.png`(+`.mcmeta`) | `ClientBundleTooltip.TEXTURE_BACKGROUND` | 无（字符串全类 0 命中，改用 `bundle_progressbar_border`） | 删 |
| `textures/gui/sprites/container/bundle/blocked_slot.png` | `ClientBundleTooltip.Texture.BLOCKED_SLOT` | 无（枚举项删除） | 删 |
| `textures/gui/sprites/container/bundle/slot.png` | `ClientBundleTooltip.Texture.SLOT` | 无（枚举项删除） | 删 |
| `textures/misc/enchanted_item_glint.png.mcmeta` | 无（主图 `enchanted_item_glint.png` 早在 1.20.x 就改名为 `enchanted_glint_item/entity.png`，这是**孤儿边车**） | 无（删掉，另给两张真图各补 `{"texture":{"blur":true}}`） | 删 |

**判定：删 + 逐条留痕。** 这些都是「路径还在代码里只是换了字符串」的反面 —— 完整类常量池扫描在 24w33a 对 `container/bundle/background`、`blocked_slot`、`slot`、`bundle_filled`、`enchanted_item_glint` **全部 0 命中**。

### 2.5 零影响（其余约 620 个文件 / 64 个非着色器资产变更）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 渲染器 + 状态对象两段式重写 | 92 个 `*RenderState` + 173 个渲染器 + 126 个模型类 | 纯 Java 侧解耦；`textures/entity/**` 路径与 `models/**` JSON 结构均未变 |
| `HierarchicalModel`/`ListModel` 等基类删除 | `client/model/**` 删 9 个类 | 模型 JSON 的 parent/元素语义不变 |
| `UnbakedBlockStateModel` / `VariantSelector` 新增 | `renderer/block/model/**` | blockstate JSON 的字段与匹配语义不变（本边界没有新增属性维度） |
| 火把模板拆分 | `models/block/template_redstone_torch(_wall).json` 新增、4 个 `redstone_torch*.json` 改 parent | 原版自己改父链；作者覆写 `template_torch` 仍影响普通火把，覆写 `redstone_torch` 则不受影响 |
| `models/item/breeze_rod.json` | parent `item/generated` → `item/handheld` | 原版内容调整 |
| 27 张贴图内容更新 | `entity/fish/tropical_*`、`entity/projectiles/*`、`item/*_banner_pattern` 等 | 纯像素，非结构 |
| `lang/en_us.json` | 6881 → 6876 键（+86 / −91 / 改 21） | 新增属新内容；删除的死键客户端自己忽略 |
| `lang/deprecated.json` 新增 | `{"removed":[225 条],"renamed":{32 条}}` | **classpath 加载**（`DeprecatedTranslationsInfo.loadFromDefaultResource()`，补丁 :48848），不从资源包读；旧包死键不会阻断 |
| `particles/*.json` | 两版**各 99 个、文件名与内容全集零差异**（补丁里新增的是粒子**类**，不是 JSON） | 结构未变，无需迁移 |
| 配方书组件合并 | 删 `AbstractFurnaceRecipeBookComponent` 等 4 类 | 不读写资源文件 |

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [post-chain-schema.md](post-chain-schema.md) | 旧/新 `PostChainConfig` 逐字段对照、`PostChain.load` 的外部 target 校验与容错路径、六套原版链逐条新旧 JSON、`PostPass` 的 `Input` 体系与 `Sampler`/`Size` 后缀语义、program 侧 sampler 改名清单、迁移判定与拒绝自动翻译的理由 |
| [shader-uniforms-and-textures.md](shader-uniforms-and-textures.md) | `ChunkOffset` → `ModelOffset` 的字节码级证据与失效后果、`rendertype_clouds` 三件套逐行差异、`lightmap` 新增程序与 9 个 uniform、`blit_screen` 改名、bundle 与附魔光效死文件、`lang/deprecated.json` 的加载链、26.4 源码交叉验证 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `shaders/post/*.json` 旧 schema | 是（C 类死文件 ⇒ 删 + 回退原版新链） | `Shader35Upgrades.deleteLegacyPostChains` | **已实现①** |
| program `DiffuseSampler` → `InSampler` | 是（A 类 ⇒ 自动改名） | `Shader35Upgrades.renameProgramSamplers` | **已实现②** |
| core `ChunkOffset` → `ModelOffset` | 是（A 类 ⇒ 自动改名） | `Shader35Upgrades.renameChunkOffset` | **已实现③** |
| `rendertype_clouds` 三件套重写 | 是（旧覆写编译失败/采样不到 ⇒ 删 + 告知） | `Shader35Upgrades.deleteRetiredCloudProgram` | **已实现④** |
| `lightmap` 新增 | 否（新特性，红线 12） | — | 正确不处理 |
| bundle 死文件（6 条路径） | 是（B 类 ⇒ 删） | `IntermediatePackUpgrades.removeRetiredBundleAndGlint35` | **已实现⑤** |
| `enchanted_item_glint.png.mcmeta` 孤儿边车 | 是（B 类 ⇒ 删） | 同上 | **已实现⑤** |
| `lang/deprecated.json` | 否（classpath 加载） | — | pass-through 正确 |
| 其余约 620 文件 / 64 个非着色器资产变更 | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L108-L112) 的 `case 35`，依次调用 [Shader35Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader35Upgrades.java) 与 `removeRetiredBundleAndGlint35`。测试见 [IntermediateFormat35UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat35UpgradeTest.java)（11 用例）。

全部处置只碰 `assets/minecraft/`：原版着色器入口一律走 `ResourceLocation.withDefaultNamespace(...)`，`assets/<其它命名空间>/shaders/**` 本来就没有装载入口，既不该被改、也不该被误报。

### 4.1 ① post 链 schema（已实现）

`Shader35Upgrades.deleteLegacyPostChains` 扫 `assets/minecraft/shaders/post/*.json`，命中旧 schema 就 `deleteFile` + 逐条警告「旧键不再解析、该链再也加载不了，已删除以回退原版新链」。**只碰 `assets/minecraft/`**（`UpgradeWorkspace.fold` 前缀比对），自定义命名空间不读不改不报。

判据是 `isLegacyPostChain`：`targets` 为数组，或任一 pass 出现 `intarget`/`outtarget`/`auxtargets`。**不能只看 `targets` 类型**——作者省略 `targets`、只写 `{"passes": [...]}` 在新 Codec 下是合法形状（`optionalFieldOf` 缺省空 map），照删会误伤。

### 4.2 ②③ program sampler 与 core uniform 改名（已实现）

两处都是白名单式精确改名，作用域钉死原版命名空间与原版文件名，改动用整词匹配（`(?<![A-Za-z0-9_])name(?![A-Za-z0-9_])`），`ChunkOffsetExtra` 这类相似标识符不受影响：

- program：`shaders/program/{bits,blit,box_blur,color_convolve,entity_outline,entity_outline_box_blur,entity_sobel,invert,spider,spiderclip}` 的 `.json` 与 `.fsh` 里 `DiffuseSampler` → `InSampler`；`transparency` 是 `DiffuseSampler`/`DiffuseDepthSampler` → `MainSampler`/`MainDepthSampler`（两条独立命名，不能统一改）。`InSize` 这类尺寸 uniform 由 `sampler_name` 派生，GLSL 不用动。
- core：`shaders/core/{rendertype_solid,rendertype_translucent,rendertype_cutout,rendertype_cutout_mipped,rendertype_tripwire}` 的 `.json` 与 `.vsh` 里 `ChunkOffset` → `ModelOffset`。

不改的后果都是**静默错误而非加载失败**，所以不能靠「新版会报错」兜底。实测印证：program 侧两版文件数与文件名完全一致，只有内容变了；JSON 里 `blend`/`attributes`/`uniforms` 一字未动，只有 `samplers[].name` 改。

### 4.3 ④ `rendertype_clouds` 与 ⑤ 死文件清理（已实现）

- `rendertype_clouds.{json,vsh,fsh}`：删 + 警告「顶点格式降为 `POSITION_COLOR`、云贴图不再绑定、片元只剩线性雾」。
- bundle 的 6 条路径（`models/item/bundle_filled.json`、`textures/item/bundle_filled.png`、`container/bundle/` 下的 `background.png` 与边车、`blocked_slot.png`、`slot.png`）+ `textures/misc/enchanted_item_glint.png.mcmeta`：`IntermediatePackUpgrades.removeRetiredBundleAndGlint35` 按完整原版路径折叠精确比对逐个删除并留痕。

---

## 5. 观察项

1. **本边界第一次出现「文件数不变、契约整体换掉」的迁移形态**：`shaders/post/*.json` 前后都是 6 个文件、`shaders/program` 前后都是 24 个文件，只按增删统计会得出「零变化」的错误结论。**必须先做内容级差分，再做效用（是否还解析得动）判定。**
2. **「解析失败」与「加载失败」不是一回事**：post 链解析失败被调用方 `catch` 掉、只让该效果失效；而 `blit_screen` 的预加载失败会**抛 `RuntimeException("could not preload blit shader")`**（该行为在 1.21.1 的 `ges.class` 与 24w33a 的 `ggl.class` 里都存在，本边界未改）。同样是着色器，容错等级不同，处置也就不能一刀切。
3. **`ChunkOffset` → `ModelOffset` 是「改名 + 静默失效」的教科书案例**：字段名改了、位置没变、不报错、画面全错。这类变化只能靠逐类常量池精确 token 扫描发现（1.21.1 只有 `gfn.class` 含 `ChunkOffset`，24w33a 只有 `ghk.class` 含 `ModelOffset`，**两版各恰好一处**）。
4. **`lang/deprecated.json` 确立了一条新惯例**：死键/改名的权威清单从此由客户端自己带（classpath 资源），资源包层不需要也不应该再复制一份迁移表。这与 18/21/22/24/33 节点里「资源包 lang 死键迁值删除」的旧做法形成对照 —— 那些是**原版语言文件本身**的键被重新定义，而 `deprecated.json` 是**客户端内置的兼容垫片**。
5. **26.4 已经把 post 链进一步移到 `post_effect/` 目录**：本边界（24w33a）仍在 `shaders/post/`，24w34a 起才换目录、52 节点再改 `vertex_shader/fragment_shader` 字段。**三个节点不能合并处理**，否则本边界的判定会被后续形态污染。