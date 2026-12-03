# Format 59 → 60 源码级变更分析（25w18a → 25w19a）

本边界共 68 个客户端类文件：52 个修改 + 14 个新增 + 2 个删除，3620 行 diff、165 个 hunk、+1325 / −787。资源包侧 `assets/` 条目 9718 → 9718（新增 1、删除 1、变更 38），其中 37 条落在着色器上——**这是本批四个边界里着色器语义改动最大的一处**：`include/fog.glsl` 的整套雾函数 API 被替换，36 个 `core` 着色器跟着改写。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串为锚点确认（[refer/diff/59-60.patch:1217](../../../refer/diff/59-60.patch#L1217)），下同。*

## 核心结论

1. **`include/fog.glsl` 的三个旧函数全部消失**：`linear_fog`、`linear_fog_fade`、`fog_distance` 被换成 `linear_fog_value`、`total_fog_value`、`apply_fog`、`fog_spherical_distance`、`fog_cylindrical_distance`；`Fog` UBO 去掉 `int FogShape` 与两个 `FOG_SHAPE_*` 常量，改为 `FogEnvironmentalStart/End` + `FogRenderDistanceStart/End`。旧包覆写 `fog.glsl` 会让 36 个原版 core 着色器**编译失败**（硬失败）。
2. **36 个 `core` 着色器把单个 `vertexDistance` 拆成 `sphericalVertexDistance` + `cylindricalVertexDistance`**：顶点侧改调 `fog_spherical_distance` / `fog_cylindrical_distance`，片元侧改调 `apply_fog`。旧包覆写这些 `.vsh`/`.fsh` 同样是**硬失败**——25w18a 的 35 个雾相关 core 文件**全部 `#moj_import <minecraft:fog.glsl>` 且自己一条 fog uniform 都不声明**（实测 0 个例外），覆写后展开的是 60 的新 include，里面已没有 `linear_fog` / `linear_fog_fade` / `fog_distance` / `FogShape` / `FogStart` / `FogEnd` ⇒ 未定义标识符 ⇒ 编译失败、该类 RenderType 不渲染。真正「静默」的只有一种畸形组合：作者**同时**覆写了 `fog.glsl` 与 core 文件（旧 API 与旧 include 自洽、能编译），但此时原版那 35 个 core 着色器全部编译失败。
3. **全景从「六张独立纹理 + 4-pass 抖动」改为单张 GPU 立方体贴图**（新增 `CubeMapTexture`，[59-60.patch:3382](../../../refer/diff/59-60.patch#L3382)）。**但原版文件名不变，仍是 `panorama_0.png … panorama_5.png`** —— `CubeMapTexture` 用 `SUFFIXES = {"_1.png","_3.png","_5.png","_4.png","_0.png","_2.png"}` 把这些文件按 GL 立方体贴图的面序（+X,−X,+Y,−Y,+Z,−Z）重排到 6 个层，读的还是同一批文件。**旧包不需要任何文件名迁移，「面序重排」不是缺口。**
4. **`atlases/mob_effects.json` 被删除并并入 `atlases/gui.json`**：图集源新增 `DirectoryLister("mob_effect", "mob_effect/")`，状态效果精灵改从 GUI 图集的 `mob_effect/` 前缀取（[AtlasProvider.java:289](../../../refer/diff/59-60.patch#L289)）。旧包覆写 `mob_effects.json` 属**无消费者死文件**（25w19a 常量池 `textures/atlas/mob_effects` **0 命中**）。
5. 项目 `case 60` 已挂两项：`PanoramaCubeMapUpgrade.upgrade`（六面正方形化）与 `migrateMobEffectsAtlas`（图集合并）。前者与 JAR 事实一致（**已实现**），后者在 GUI 图集已存在时按「保留双方 + 警告」处理（**部分**）。
6. `core/panorama.fsh` 的 `Sampler0` 从 `sampler2D` 改为 `samplerCube`、新增 `panorama.vsh`（[59-60.patch:2347](../../../refer/diff/59-60.patch#L2347) 的 `withVertexShader("core/panorama")`）。旧包覆写 `panorama.fsh` 的 `sampler2D` 写法在 60 直接不兼容（硬失败）。

---

## 1. 版本与格式跃迁事实（68 个文件全览）

| 组 | 文件数 | 内容 | 资源包影响 |
| --- | --- | --- | --- |
| `renderer/*`（根） | 13 | 旧 `FogRenderer` 删除、渲染管线重排、后处理装配 | 见 §2.2 |
| `renderer/fog` | 13 | 全新雾系统：`FogData` + 新 `FogRenderer` + 10 个环境子类 | 雾着色器 API 全换 |
| `gui/screens` | 9 | 界面重排 | 无 |
| `renderer/texture` | 7 | 新增 `CubeMapTexture`，图集装配调整 | 见 §2.1 / §2.4 |
| `gui/font` | 5 | 字形图集 | 无 |
| `client/*` | 3 | 客户端主循环、全景截图调用 | 见 §2.4 |
| `gui/render` | 3 | GUI 渲染状态 | 无 |
| `client/multiplayer` | 3 | 会话 | 无 |
| `gui/*`（根） | 2 | 图标 | 无 |
| `client/main` | 2 | 主入口 | 无 |
| `client/resources` | 2 | `MobEffectTextureManager` 删除、`AtlasIds` 收缩 | 见 §2.1 |
| `client/data` | 1 | 资源提供器 | 见 §2.1 |
| `gui/components` | 1 | 组件 | 无 |
| `client/quickplay` | 1 | 快速进入 | 无 |
| `renderer/blockentity` | 1 | 方块实体渲染 | 无 |
| `renderer/entity` | 1 | 实体渲染 | 无 |
| `renderer/item` | 1 | 物品渲染 | 无 |
| **合计** | **68** | 52 改 + 14 新增 + 2 删除 | — |

新增 14 个：`renderer/fog/{FogData,FogRenderer,package-info}.java`、`renderer/fog/environment/{AirBased,Atmospheric,Blindness,Darkness,DimensionOrBoss,Lava,MobEffect,PowderedSnow,Water,FogEnvironment}.java`、`renderer/texture/CubeMapTexture.java`。删除 2 个：`client/renderer/FogRenderer.java`（旧位置）、`client/resources/MobEffectTextureManager.java`。

> 本补丁只覆盖 `net/minecraft/client/**` 一侧——68 个文件路径前缀全部是 `net/minecraft/client/`。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w18a（格式 59） | 25w19a（格式 60） |
| --- | --- | --- |
| JAR sha1 | `d3dd4330832a796188a99c032bd0bdc6f18034c2` | `2b50bc6b71e02f68d5dfa7f1bfb07b84f28b8cc2` |
| JAR 大小 | 29315330 字节 | 29335804 字节 |
| pack_version | resource 59 / data 75 | resource 60 / data 76 |
| world_version | 4426 | 4427 |
| assets 条目数 | 9718 | 9718 |
| 新增 / 删除 / 变更 | — | +1 / −1 / ~38 |
| `shaders/core` | 72 | 73 |
| `shaders/post` | 15 | 15 |
| `shaders/program` | 0（目录不存在） | 0（目录不存在） |
| 图集定义文件数 | 14 | 13 |
| build_time | 2025-04-29T12:18:03+00:00 | 2025-05-06T12:54:38+00:00 |

### 1.2 assets/ 逐条差分明细

| 类别 | 条目 | 说明 |
| --- | --- | --- |
| 新增·着色器 | `shaders/core/panorama.vsh` | 立方体贴图专用顶点着色器，`in vec3 Position` → `out vec3 texCoord0` |
| 删除·图集 | `atlases/mob_effects.json` | 内容并入 `atlases/gui.json`，25w19a 常量池 0 命中 |
| 变更·图集 | `atlases/gui.json` | 源从 1 个（`gui/sprites`, prefix 空）变 2 个（新增 `mob_effect`, prefix `mob_effect/`） |
| 变更·着色器 | `shaders/include/fog.glsl` | 函数签名与 `Fog` 块字段全量重写，见 §2.2 |
| 变更·着色器 | `shaders/core/` 36 个 | `position`、`terrain`、`entity`、`glint`、`sky`、`stars`、`particle*`、`rendertype_*`、`lightmap`、`panorama.fsh` 全套改调新雾 API |
| 变更·非着色器 | 其余 1 条 | 图集与着色器之外的条目（见下方子目录计数） |

子目录计数：`shaders/core` 72 → 73（改 36、增 1、删 0）；`shaders/include` 6 → 6（改 1）；`shaders/post` 15 → 15（改 0）；`atlases` 14 → 13（删 1、改 1）。

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类：无法消费的旧定义

| 条目 | 旧形态（59） | 新形态（60） | 后果 |
| --- | --- | --- | --- |
| `atlases/mob_effects.json` | 独立图集定义，单源 `DirectoryLister("mob_effect", "")` | 文件删除，源并入 `atlases/gui.json`（prefix `mob_effect/`） | 旧文件不再被注册表读取 |

证据链：`AtlasIds.MOB_EFFECTS` 常量被删除（[59-60.patch:3616](../../../refer/diff/59-60.patch#L3616)）、`AtlasProvider` 删掉对应的 `storeAtlas` 调用（[:302](../../../refer/diff/59-60.patch#L302)）、`MobEffectTextureManager` 整文件删除（[:3585](../../../refer/diff/59-60.patch#L3585)）；25w19a 全类常量池里 `textures/atlas/mob_effects` **0 命中**（25w18a 为 1）。`Gui.java` 的取图路径改成 `withPrefix("mob_effect/")`（[:349](../../../refer/diff/59-60.patch#L349)）。

**判定：C 类。** 旧包里自带 `atlases/mob_effects.json` 在 60 完全不被读——原版注册表里已经没有这个图集 id。处置口径是「删除并警告由原版 GUI 图集接管」。注意**不能直接把旧文件改名成 gui.json**：那会覆盖掉原版的 GUI 图集定义（原版 gui.json 还带 `gui/sprites` 源），导致 GUI 精灵全丢。正确的合并是「把旧 mob_effects 的源按 `mob_effect/` 前缀追加进已有的 gui.json」——这正是项目 `migrateMobEffectsAtlas` 在做的事（§4.2），而它在目标文件已存在时选择保留双方而非覆盖，是保守但正确的取舍。

### 2.2 B 类：原版着色器资源的覆写契约变了（钉 `assets/minecraft/`）

| 覆写对象 | 59 形态 | 60 形态 | 旧包覆写后会发生什么 |
| --- | --- | --- | --- |
| `shaders/include/fog.glsl` | `Fog{FogColor, FogShape, FogStart, FogEnd, FogSkyEnd, FogCloudsEnd}` + `linear_fog`/`linear_fog_fade`/`fog_distance` | `Fog{FogColor, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogSkyEnd, FogCloudsEnd}` + `apply_fog`/`total_fog_value`/`linear_fog_value`/`fog_spherical_distance`/`fog_cylindrical_distance` | 原版 36 个 core 着色器调用新函数却找不到声明 ⇒ **编译失败，整类 RenderType 不渲染** |
| `shaders/core/*.vsh|fsh` 中的 35 个雾相关文件（覆写单个文件） | `#moj_import <minecraft:fog.glsl>` 后调用 `linear_fog`/`linear_fog_fade`/`fog_distance`，字段 `FogStart`/`FogEnd`/`FogShape` 由 include 提供 | include 已是新 API，旧函数名全部消失 | 旧文件展开新 include 后**找不到函数与字段 ⇒ 编译失败 ⇒ 整类不渲染**（硬失败）；只有作者**连 `fog.glsl` 一起覆写**才自洽，但那时原版 35 个 core 全灭 |
| `shaders/core/panorama.fsh` | `uniform sampler2D Sampler0; in vec2 texCoord0;` | `uniform samplerCube Sampler0; in vec3 texCoord0;`，并新增 `panorama.vsh` | 旧 `sampler2D` 与新的 `POSITION` 顶点格式不配套 ⇒ **编译或链接失败** |

失败路径与 56→57 同源：单 shader 编译失败只记 `Couldn't compile {} shader` 并返回哨兵，pipeline 组装失败后换成 invalid 程序、`isValid()` 恒 false，游戏继续跑。**用户侧表现是画面缺一块而不是崩溃。**

**判定：B 类，钉 `assets/minecraft`。** 处置口径沿用 25 节点的既有做法（「删掉会导致重载失败的 `include/fog.glsl`，让原版接管」）：这是本批唯一一个「旧覆写内容在新版本已无合法内容可写」且**改写成新 API 就属于替作者重写渲染逻辑**的边界——雾函数的调用点、参数顺序、语义（球面/柱面双距离）都是新的，机械替换不可能等价。因此应删除并逐条告知。

### 2.3 A 类：「图集合并」这一解析结构变更

`atlases/*.json` 是按命名空间各自解析的图集定义（A 类，需扫全命名空间），但本边界真正变的是**原版自己给的状态效果精灵挪进了 GUI 图集**，自定义命名空间里的图集定义不受影响。

| 变更 | 作用域 | 判定 |
| --- | --- | --- |
| `mob_effect/` 前缀源并入 GUI 图集 | `assets/minecraft/atlases/gui.json` | 只影响原版路径；自定义命名空间可继续用 `textures/mob_effect/*` 命名的精灵，只是不再有独立图集 |
| 图集 id `minecraft:mob_effects` 注销 | 所有引用该 id 的包内定义 | `AtlasIds.MOB_EFFECTS` 常量已删，旧 id 无处注册 |

**判定：A 类，钉 `assets/minecraft`。** 旧包若在自定义命名空间里写过 `atlases/mob_effects.json`，在 60 会因图集 id 不存在而整份失效——这一情形与 §2.1 同类，但路径在别处，扫描时不能只看 `minecraft` 命名空间。

### 2.4 零影响 / 新增内容

| 条目 | 判定 |
| --- | --- |
| `panorama_0..5.png` 的文件名与路径 | **无变化**——`CubeMapTexture` 仍读同一批文件，只是层序按 `SUFFIXES` 重排 |
| `shaders/core/panorama.vsh` | 新增内容（红线 12），旧包无对应文件 |
| `renderer/fog/*` 13 个新类 | 纯 Java 实现，无资源包面 |
| `MobEffectTextureManager` 删除 | Java 侧实现删除，纹理路径改由 GUI 图集解析 |

**判定：零影响。** 特别强调第一行：**这是本边界最容易误判的一条**。`CubeMapTexture.SUFFIXES` 的顺序 `{"_1","_3","_5","_4","_0","_2"}` 看起来像乱序，实际是 GL 立方体贴图六个面的约定顺序（+X, −X, +Y, −Y, +Z, −Z）。旧包的 `panorama_0.png` 一直是「+X 面」，在新版仍被读作第 0 层、仍是 +X 面。**任何「重排 panorama_0..5 文件名」的迁移都是错的**——它会把立方体的六个面接错，而且完全无法从文件名判断哪张图对应哪个方向。

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| --- | --- |
| [fog-api-rewrite.md](fog-api-rewrite.md) | 新旧雾函数逐条签名对照、36 个 core 着色器的改法与四个特例 |
| [cube-map-and-atlas.md](cube-map-and-atlas.md) | 立方体贴图面序推导、全景截图链路、mob_effect 图集合并的两种情形 |
| [../format-58-to-59/README.md](../format-58-to-59/README.md) | 上一边界：定位条精灵动画化，零迁移 |
| [../../research/migration-gaps.md](../../research/migration-gaps.md) | 缺口总表 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| --- | --- | --- | --- |
| `panorama_0..5.png` 六面须同尺寸正方形 | 是（消费侧新契约） | [PanoramaCubeMapUpgrade.upgrade](../../../src/main/java/top/syshub/viarp/convert/intermediate/PanoramaCubeMapUpgrade.java) | **已实现①** |
| panorama 文件名 / 面序重排 | 否 | — | 正确不处理 |
| `atlases/mob_effects.json` 并入 GUI 图集 | 是（C 类） | [migrateMobEffectsAtlas](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L565-L599) | **已实现②** |
| 合并时 GUI 图集已存在 | 是 | 保留双方 + 警告 | **部分③** |
| `include/fog.glsl` 覆写 | 是（B 类，硬失败） | 无 | **缺口④** |
| `core/*.vsh|fsh` 覆写（35 个雾相关文件，旧 API） | 是（B 类，硬失败） | 无 | **缺口④** |
| `core/panorama.fsh` 覆写（`sampler2D`） | 是（B 类，硬失败） | 无 | **缺口④** |
| `shaders/core/panorama.vsh`、`renderer/fog/*` | 否 | — | 新增内容，不迁移 |

当前实现入口：[IntermediatePackUpgrades.java:155-158](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L155-L158) 的 `case 60: PanoramaCubeMapUpgrade.upgrade(workspace); migrateMobEffectsAtlas(workspace);`。

### 4.1 ① 全景六面正方形化（已实现）

[PanoramaCubeMapUpgrade](../../../src/main/java/top/syshub/viarp/convert/intermediate/PanoramaCubeMapUpgrade.java)（163 行）只做一件事：**把六个面统一成同尺寸正方形**，完全不动文件名。

- `FACE_PREFIX = "assets/minecraft/textures/gui/title/background/panorama_"`、`FACE_COUNT = 6`（`:19-20`）；
- 任一缺失即保留并警告 `incomplete panorama faces (found/6)`，**不从别的包或原版推断补面**（`:50-52`）——这条严格遵守红线 12；
- 尺寸不一致保留并警告（`:55-73`）；
- **本来就正方形（`width == height`）直接 return**（`:74-76`），不重采样、不碰文件；
- 任一面带 `.mcmeta` 保留并警告 `has custom sidecar, legacy sampling semantics not inferred`（`:77-82`）；
- 否则 `side = Math.max(width, height)`，逐面 `UpgradePng.atlas(faces[i], 1, 1)` → 校验 8-bit sRGB → 最近邻 `resample` → 六面全部成功后才统一 `Files.move(…, REPLACE_EXISTING)`。

为什么必须正方形：`CubeMapTexture` 先把 `panorama_1.png` 的宽带入 `NativeImage(i, j * 6)`，再逐面 `copyRect` 到 `k*j` 的纵向偏移；任一面宽高与基准不符就抛 `IOException("Image dimensions of cubemap '…' sides do not match: part 0 is WxH, but part …")`。所以「六面同尺寸」是硬前提，而「正方形」来自立方体贴图六个面必须等面积。项目的判定与 JAR 事实完全吻合。

### 4.2 ② mob_effect 图集合并（已实现）

[migrateMobEffectsAtlas](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L565-L599) 的流程：`old = assets/minecraft/atlases/mob_effects.json`，不存在即直接 return；逐源调 `migrateMobEffectsSource`（`:601-628`）：

- `directory` / `minecraft:directory`：要求恰好 3 个字段、`source` 是合法资源路径、`prefix` 是字符串，然后 `prefix → "mob_effect/" + prefix`；
- `single` / `minecraft:single`：要求字段数与 `sprite` 的存在与否匹配，然后**在命名空间分隔符之后插入** `mob_effect/`（保留 namespace，不写死 `minecraft:`）；
- 其它 `type` 一律返回 null ⇒ 整体放弃迁移并保留原文件。

任一条源不可迁移就**不做部分迁移**，保留原文件并警告「only directory and single atlas sources are supported; preserving original without applying legacy filter rules to GUI」——这是正确的取舍：半份图集定义比不迁移更糟。

### 4.3 ③ 目标 GUI 图集已存在时保留双方（部分）

当包内**同时**有 `atlases/mob_effects.json` 与 `atlases/gui.json` 时，实现选择警告「status effects merged into GUI atlas; explicit GUI definition already exists, preserving both files for manual merging」并**不合并**。后果是：旧的 `mob_effects.json` 在 60 无消费者（图集 id 已注销），这份定义事实上失效，只是没被删除。

这是「部分」而不是「缺口」的理由：合并两份图集定义需要判断用户自定义 gui.json 是否已经手工包含了 `mob_effect/` 源（若已包含，再插一次会产生重复源），而重复源在原版里是否有害没有定论。保守做法是保留双方 + 明确告诉用户要手工合并。若将来要补齐，判据可以是「gui.json 里是否已有 `source == "mob_effect"` 的源」。

### 4.4 ④ 着色器覆写没有任何迁移（缺口）

`case 60` 只处理全景与图集，不扫 `shaders/`。三类覆写在 60 的后果见 §2.2，**全部是硬失败**（编译不过、整类不渲染）：`include/fog.glsl` 覆写让原版 35 个 core 找不到新 API；`core/*.vsh|fsh` 中的 35 个雾相关文件覆写后展开的新 include 里没有它们调用的旧函数；`core/panorama.fsh` 覆写的 `sampler2D` 与新顶点格式不配套。

处置建议：对 `assets/minecraft/shaders/include/fog.glsl` 与覆写的 `core/panorama.fsh` 删除并警告「由原版接管」（前者让原版新 API 生效，后者让新版立方体贴图着色器生效）；对其余 35 个引用旧雾 API 的 `core` 覆写，情况更糟：它们会**编译失败**，而编译失败在这些文件上等同于「该类画面完全消失」（比保留旧文件还差，因为旧文件本身不渲染任何东西）。所以处置方向同样是删除让原版接管；区别只在于——**删除前应逐条告诉作者「你的着色器需要按 60 的新雾 API 重写」**，而不是静默删掉。删除会让作者的画面定制完全消失，这一点无法避免：60 的雾 API 与 59 之间不存在机械等价映射（见 [fog-api-rewrite.md](fog-api-rewrite.md) §5）。

---

## 5. 观察项

1. **函数签名全换比改名危险得多**：56→57 是把 uniform 搬进 UBO（名字还在），59→60 是把 `linear_fog` 这类函数换成另一套 API（名字都不在）。前者的静默失效只发生在「自声明但不 import」的一族，后者对雾相关文件**一律是编译失败**——因为 25w18a 的 35 个雾相关 core 文件没有一个是「自带声明」的，全部靠 import 拿。判定 B 类时要把「符号还存在吗」和「符号从哪来」一起问。
2. **「顺序看起来乱」的常量要先查约定再下结论**：`SUFFIXES = {"_1","_3","_5","_4","_0","_2"}` 是 GL 立方体贴图的 +X,−X,+Y,−Y,+Z,−Z 面序，不是编译器/作者的随机排列。如果按「排序不对」去做重排迁移，会把六个面接错，而且是**静默错**（不崩、只是天空错乱）。核对方式：读 `CubeMapTexture` 的 `copyRect(…, k*j, …)` 层索引与 `glTexImage` 的 6 层写入顺序。
3. **文件被删除 ≠ 内容被删除**：`mob_effects.json` 的文件没了，但它的图集源被搬进 `gui.json`。判定 C 类时不能只看「这个文件不见了」，要追到「它的内容去哪了」——否则会把「合并」误写成「移除」。
4. **图集合并的两种情形必须分开处理**：包内只有 `mob_effects.json` 时可安全生成 `gui.json`；已有 `gui.json` 时盲目覆盖会丢掉 GUI 精灵。这与 30 节点切图、34 节点删着色器一样，都是「目标文件已存在」的经典分支。
5. **本边界的多边形证据链**：`core` 36 个文件的改动无法靠抽样确认，必须按文件逐条比对（本次用 JAR 逐字节 diff 得到 36 这个数，与 `asset_detail` 的统计一致）。写这类大规模机械改写时，**先确认改写模式（正则级）+ 再列出特例（4 个）**，比逐个文件描述更可靠。
