# core 着色器与资源侧变化（Format 35）

## 1. 一句话结论

本边界的 core 侧只有四件事：`ChunkOffset` 改名 `ModelOffset`（**静默错位**）、`rendertype_clouds` 三件套整体重写（**旧覆写不再成立**）、`blit_screen` 的 sampler 改名（与 post 链同一件事）、`lightmap` 纯新增（**红线 12 不补齐**）。资源侧另有 bundle 死文件与一枚孤儿边车。

## 2. `ChunkOffset` → `ModelOffset`（A 类，静默错位）

### 2.1 源码证据

| 位置 | 1.21.1 | 24w33a |
| :--- | :--- | :--- |
| `ShaderInstance` 字段 | `public final Uniform CHUNK_OFFSET;` | `public final Uniform MODEL_OFFSET;`（[补丁 :30410](../../../refer/diff/34-35.patch#L30410)） |
| 取值 | `this.CHUNK_OFFSET = this.getUniform("ChunkOffset");` | `this.MODEL_OFFSET = this.getUniform("ModelOffset");`（[补丁 :30418-30419](../../../refer/diff/34-35.patch#L30418-L30419)） |
| 区块设置点 | `LevelRenderer` 的 `Uniform uniform = shaderInstance.CHUNK_OFFSET;` | 同位置改 `MODEL_OFFSET`（[补丁 :26337-26338](../../../refer/diff/34-35.patch#L26337-L26338)） |
| 云设置点 | 无 | `CloudRenderer` 新增 `if (shaderInstance.MODEL_OFFSET != null) { shaderInstance.MODEL_OFFSET.set(-f, g, -h); }`（[补丁 :22732-22733](../../../refer/diff/34-35.patch#L22732-L22733)） |

### 2.2 字节码级唯一性

全类常量池精确 token 扫描（正则 `token(?![A-Za-z0-9_])`）：

| 版本 | 含 `ChunkOffset` 的类 | 含 `ModelOffset` 的类 |
| :--- | :--- | :--- |
| 1.21.1 | 只有 `gfn.class`（`ShaderInstance`） | 0 |
| 24w33a | 0 | 只有 `ghk.class`（`ShaderInstance`） |

**两版各恰好一处**，说明没有第三条引用路径 —— 这个 uniform 只由 `ShaderInstance` 自己从 JSON 里取，只由 `LevelRenderer`/`CloudRenderer` 设置。

### 2.3 涉及的资产文件

| 版本 | 带该 uniform 的 core JSON |
| :--- | :--- |
| 1.21.1（`ChunkOffset`） | `rendertype_solid`、`rendertype_translucent`、`rendertype_tripwire`、`rendertype_cutout_mipped`、`rendertype_cutout`（5 套，各 `.json` + `.vsh`） |
| 24w33a（`ModelOffset`） | 上述 5 套 + `rendertype_clouds`（6 套，各 `.json` + `.vsh`） |

`.vsh` 里的形态是：`uniform vec3 ChunkOffset;` 声明 + `vec3 pos = Position + ChunkOffset;`（或等价写法）使用。改名必须**声明与使用处同时改**，只改 `.json` 的 uniform 名会让 GLSL 里的旧名变成未赋值的常量。

### 2.4 失效后果与判定

**后果**：新版 `getUniform("ModelOffset")` 在旧 `.json` 里找不到 `ModelOffset`，返回 null 或未赋值 uniform ⇒ 引擎设置的 `(-f, g, -h)` 区块偏移永远到不了 shader ⇒ **所有方块叠在原点渲染**。不报错、不崩、能进游戏，只是画面全错。

**判定：可自动改名**，作用域严格限定为上述 5 套原版 core 的 `.json` + `.vsh`。作者自己新增的 core 程序若也用 `ChunkOffset`，名字同样是旧的，但**不能盲目全库替换** —— 只有原版这 5 套的语义是确定的（一处声明 + 一处使用），自定义程序可能把它当普通变量另作他用。

## 3. `rendertype_clouds` 三件套重写（A 类，旧覆写不再成立）

### 3.1 逐行差异

| 文件 | 1.21.1 | 24w33a |
| :--- | :--- | :--- |
| `.json` | `samplers:[{name:Sampler0}]`；uniforms: ModelViewMat/ProjMat/ColorModulator/FogStart/FogEnd/FogColor/FogShape | `samplers:[]`；在 ProjMat 后插入 `{name:ModelOffset, type:float, count:3, values:[0,0,0]}`，其余不变 |
| `.vsh` | `in vec3 Position; in vec2 UV0; in vec4 Color; in vec3 Normal;` → `vec4 pos = ModelViewMat * vec4(Position,1.0); gl_Position = ProjMat * pos; texCoord0 = UV0; vertexDistance = fog_distance(pos.xyz, FogShape); vertexColor = Color;` | 只剩 `in vec3 Position; in vec4 Color;` + `uniform vec3 ModelOffset; uniform vec4 ColorModulator;` → `vec3 pos = Position + ModelOffset; gl_Position = ProjMat * ModelViewMat * vec4(pos,1.0); vertexDistance = fog_distance(pos, FogShape); vertexColor = Color * ColorModulator;`（**删 out texCoord0**） |
| `.fsh` | `uniform sampler2D Sampler0; uniform vec4 ColorModulator; in vec2 texCoord0;` → `vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator; if (color.a < 0.1) discard; fragColor = linear_fog(color, ...)` | 这三项全删，main 只剩 `fragColor = linear_fog(vertexColor, vertexDistance, FogStart, FogEnd, FogColor);` |

### 3.2 驱动它的引擎改动

| 位置 | 改动 |
| :--- | :--- |
| `GameRenderer` 云预加载 | 顶点格式从 `DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL` 改为 `POSITION_COLOR`（[补丁 :23457-23458](../../../refer/diff/34-35.patch#L23457-L23458)） |
| `RenderType` 的 CLOUDS | 删除 `.setTextureState(new TextureStateShard(LevelRenderer.CLOUDS_LOCATION, false, false))`（[补丁 :30286](../../../refer/diff/34-35.patch#L30286)） |
| 纹理常量搬家 | `LevelRenderer.CLOUDS_LOCATION` 删除（[补丁 :24937](../../../refer/diff/34-35.patch#L24937)）→ 新增 `CloudRenderer.TEXTURE_LOCATION = Identifier.withDefaultNamespace("textures/environment/clouds.png")`（[补丁 :22571](../../../refer/diff/34-35.patch#L22571)） |
| 新渲染器 | 新增 `CloudRenderer` 整个类（[补丁 :22539 起](../../../refer/diff/34-35.patch#L22539)），读 `clouds.png` 逐像素打包云格 |

### 3.3 判定

**删 + 告知，不改写。** 旧覆写在新版会遇到两类硬失败之一：

1. `.vsh` 声明了 `in vec2 UV0;` / `in vec3 Normal;` —— 新顶点格式 `POSITION_COLOR` **没有这些属性**，属性按名绑定失败 ⇒ 链接/编译失败；
2. 即使编译通过，`.fsh` 采样的 `Sampler0` 在新 `RenderType` 里**不再绑定任何纹理**（TextureStateShard 已删）⇒ 采样到空纹理 ⇒ 云变成纯色块或全黑。

**不能自动改写成新全文**的理由：新 `.vsh` 的语义是「顶点位置按格偏移、颜色带上 ColorModulator」，而作者的定制云（例如画成贴图云）在新管线里已无输入通道 —— 不是换几行 GLSL 就能等价。

## 4. `lightmap` 新增（红线 12：不补齐、不伪造）

### 4.1 资产

| 文件 | 内容 |
| :--- | :--- |
| `core/lightmap.json` | `vertex: "blit_screen"`、`fragment: "lightmap"`、`samplers: []`、9 个 uniform：`AmbientLightFactor` 1.0、`SkyFactor` 1.0、`BlockFactor` 1.0、`UseBrightLightmap`（int 0）、`SkyLightColor`（count 3，[1,1,1]）、`NightVisionFactor` 0.0、`DarknessScale` 0.0、`DarkenWorldFactor` 0.0、`BrightnessFactor` 1.0 |
| `core/lightmap.fsh` | `get_brightness(level)` 用的曲线 `level / (4.0 - 3.0 * level)`；`notGamma(x) = 1 - (1-x)^4`；`main` 按 `texCoord.x/y` 算 block/sky brightness，`UseBrightLightmap` 分支、`SkyLightColor` 叠加、`DarkenWorldFactor`/`NightVisionFactor`/`DarknessScale` 依次作用 |

### 4.2 引擎侧

| 项 | 内容 |
| :--- | :--- |
| `LightTexture` | 从 CPU `NativeImage` 逐像素生成改为 GPU 着色器：`this.shader = new ShaderInstance(resourceProvider, "lightmap", DefaultVertexFormat.BLIT_SCREEN);`（[补丁 :28367](../../../refer/diff/34-35.patch#L28367)） |
| 加载失败 | `LOGGER.error("Failed to load lightmap shader", iOException)` 并置 shader = null（不抛） |
| 触发点 | `GameRenderer` 新增 `this.lightTexture.loadShader(resourceProvider);`（[补丁 :23466](../../../refer/diff/34-35.patch#L23466)） |

### 4.3 判定

**不迁移。** 旧包不可能有 `core/lightmap.json`（1.21.1 的 JAR 里没有这个文件），这是新增特性；作者若真的写了同名文件，那是针对新特性的新工作，不属于「旧包既有内容的定义变更」。红线 12：不猜测、不补齐、不伪造。

## 5. `blit_screen` sampler 改名

只是 `DiffuseSampler` → `InSampler`（`.json` 的 `samplers[].name` + `.fsh` 的 `uniform sampler2D` 与 `texture()` 调用），与 §post 链同一件事。**24w33a 仍在消费它**：`ggl.class`（`GameRenderer`）常量池含 `blit_screen`、`"could not preload blit shader"`、`"Blit shader already preloaded"`。

顺带一提，`position_tex_color.fsh` 的 alpha 阈值从 `color.a < 0.1` 收紧为 `color.a == 0.0` —— 这是原版自己为了「避免半透明边缘被丢弃」做的调整，作者覆写的同一文件若沿用旧阈值，会在边缘出现细边，但**不影响加载**，属观感差异，交作者自行决定。

## 6. 资源侧死文件（B 类）

### 6.1 bundle

| 文件 | 1.21.1 消费者 | 24w33a | 处置 |
| :--- | :--- | :--- | :--- |
| `models/item/bundle_filled.json` | `models/item/bundle.json` 的 `overrides[{predicate:{filled:0.0000001}}]` | 无（原版删掉整段 `overrides`） | 删 |
| `textures/item/bundle_filled.png` | 上面那个模型 | 无 | 删 |
| `textures/gui/sprites/container/bundle/background.png` + `.mcmeta` | `ClientBundleTooltip` 的 `BackgroundSprite`（`fql.class` 常量池含 `container/bundle/background`） | 无（`fsa.class` 只有 `container/bundle/bundle_progressbar_border`） | 删 |
| `.../blocked_slot.png` | `ClientBundleTooltip.Texture.BLOCKED_SLOT`（`fql$a.class`） | 无（枚举项删除） | 删 |
| `.../slot.png` | `ClientBundleTooltip.Texture.SLOT` | 无 | 删 |

> `filled` 谓词本身**没被删除**（24w33a 的 `gvp.class`/`ItemProperties` 常量池仍有 `filled`），只是原版不再在自己的 `bundle.json` 里用它。所以**不能**把 `items/*.json` 里用到 `filled` 的自定义定义删掉 —— 那是活的谓词。

### 6.2 附魔光效孤儿边车

| 版本 | `textures/misc/` 下的相关文件 |
| :--- | :--- |
| 1.21.1 | `enchanted_item_glint.png.mcmeta`（**主图不存在** —— 主图早在 1.20.x 就拆成 `enchanted_glint_item.png` / `enchanted_glint_entity.png`，两张真图都没有边车） |
| 24w33a | 删 `enchanted_item_glint.png.mcmeta`；新增 `enchanted_glint_item.png.mcmeta` 与 `enchanted_glint_entity.png.mcmeta`（内容均为 `{"texture":{"blur":true}}`）；另新增 `nausea.png.mcmeta`（同 blur） |

全类常量池扫描 `enchanted_item_glint` 两版**均 0 命中** —— 这是纯资源侧的变化，没有任何 Java 引用。孤儿边车（有 `.mcmeta` 没有主图）在原版加载器里本来就不会被枚举（`FallbackResourceManager` 只遍历真实文件），删掉它不影响任何东西，但留着会误导作者以为 `blur` 还在生效。

## 7. `lang/deprecated.json`（零迁移）

| 项 | 内容 |
| :--- | :--- |
| 新增文件 | `assets/minecraft/lang/deprecated.json`，`{"removed": [225 条], "renamed": {32 条}}` |
| removed 里的键 | 例如 `item.minecraft.creeper_banner_pattern.desc`、`upgrade.minecraft.netherite_upgrade` —— 这些键在 1.21.1 与 24w33a 的 `en_us.json` 里**都仍然存在** |
| renamed 里的键 | 形如 `item.minecraft.dune_armor_trim_smithing_template.new -> item.minecraft.dune_armor_trim_smithing_template`（25 条锻造模板/旗帜图案）、`gui.abuseReport.reason.generic -> ...i_want_to_report_them`（2 条）、`lanServer`/`multiplayer`/`selectWorld` 5 条 |
| 读取方 | 24w33a 的 `tz.class`（`DeprecatedTranslationsInfo` 的 record），由 `ClientLanguage` 调 `DeprecatedTranslationsInfo.loadFromDefaultResource().applyToMap(map);`（[补丁 :48848](../../../refer/diff/34-35.patch#L48848)） |
| 加载源 | 26.4 源码 DeprecatedTranslationsInfo.java:62 `loadFromDefaultResource()` 读 `/assets/minecraft/lang/deprecated.json` 走 `Language.class.getResourceAsStream` —— **客户端 classpath**，不是资源包 |
| applyToMap 行为 | 先按 `removed` 从 map 里删，再对每个 `renamed` 做 `translations.remove(fromKey)` → 非 null 则 `put(toKey, value)`，null 则 `LOGGER.warn("Missing translation key for rename: {}")` 并删掉 `toKey` |

**判定：不迁移。** 旧包 lang 里的死键不会被新版报错，`*.new` 后缀键由客户端自己折算。这与 18/21/22/24/33 节点里「资源包 lang 死键迁值删除」是**两种不同的事**：那些是原版语言文件本身的键被重新定义（资源包覆写的旧键会盖掉新键语义），而 `deprecated.json` 是客户端内置的兼容垫片，资源包层不该复制一份。

## 8. 26.4 交叉验证

| 项 | 26.4 现状 |
| :--- | :--- |
| `ChunkOffset` | 全树 0 命中，`ModelOffset` 仍在 |
| `rendertype_clouds` | 云改用 `RenderPipelines.clouds(...)`；`CloudRenderer.TEXTURE_LOCATION` 仍读 `textures/environment/clouds.png` 逐像素打包 |
| `lightmap` | 仍是 GPU shader（`core/lightmap` 程序） |
| post 链 | 已迁到 `shaders/post_effect/`，`Pass` 无 `name`、改 `vertex_shader`/`fragment_shader`，`targets` 值增 `persistent`/`clear_color` |
| `lang/deprecated.json` | `DeprecatedTranslationsInfo.loadFromDefaultResource()` 仍在 `ClientLanguage.loadFrom` 末尾 |
| `enchanted_item_glint` | 0 命中 |

换言之，本边界的四项处置（uniform 改名、云程序删除、post 链删除、死文件删除）到 26.4 都不会「复活」，删掉是安全的。

## 9. 项目落地（已实现）

五处处置全部落在 [IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L108-L112) 的 `case 35`：

| 处置项 | 实现位置 | 做法 |
| :--- | :--- | :--- |
| post 链 schema 重写 | `Shader35Upgrades.deleteLegacyPostChains` | 只扫 `assets/minecraft/shaders/post/*.json`；`isLegacyPostChain` 命中「`targets` 是数组」或「pass 带 `intarget`/`outtarget`/`auxtargets`」即删 |
| program sampler 改名 | `Shader35Upgrades.renameProgramSamplers` | 白名单 10 个原版 stem（bits/blit/box_blur/color_convolve/entity_outline/entity_outline_box_blur/entity_sobel/invert/spider/spiderclip）+ transparency 特例；`.json` 与 `.fsh` 两份都改，整词匹配 |
| `ChunkOffset` → `ModelOffset` | `Shader35Upgrades.renameChunkOffset` | 白名单 5 个 core stem（solid/translucent/cutout/cutout_mipped/tripwire），`.json` 与 `.vsh` 两份 |
| `rendertype_clouds` 整体重写 | `Shader35Upgrades.deleteRetiredCloudProgram` | 删 `.json`/`.vsh`/`.fsh`，警告点明新契约只吃 `POSITION_COLOR`、不再绑定 `clouds.png` |
| bundle 与光效死文件 | `IntermediatePackUpgrades.removeRetiredBundleAndGlint35` | 7 条相对路径逐个 `deleteVanillaFile`（`fold` 折叠精确比对，只认 `assets/minecraft/` 原版路径） |

命名空间纪律：`Shader35Upgrades` 所有入口都以 `UpgradeWorkspace.fold(CORE)` 前缀比对，自定义命名空间的 `shaders/**` 一个字节都不读、不改、不告警；`removeRetiredBundleAndGlint35` 走 `deleteVanillaFile` 的折叠精确匹配，自定义命名空间下同名相对路径不会被误删。

`filled` 谓词按 §6.1 的提醒保留 —— 实现只删 `bundle_filled` 那两个原版文件，不碰 `items/*.json` 里引用 `filled` 的自定义定义。
