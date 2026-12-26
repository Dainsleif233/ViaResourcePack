# Format 56 → 57 源码级变更分析（25w15a → 25w16a）

> 依据 `refer/diff/56-57.patch`：150 文件 = 139 修改 + 9 新增 + 2 删除，518 hunk，+2682/−1583。
> 版本锚点：`ReportEnvironment.java` 补丁 :5285-5286 「25w15a」→「25w16a」。
> 快照比对：25w15a 客户端 JAR sha1 `a12b375db4d067af9653557e7e3c8a61fa1016c5`（29,132,986 B，`{resource 56, data 72}`，world 4422，protocol 1073742069）→ 25w16a sha1 `46b06a1758054ab1a50f7f3047772db7c2e5a9d7`（29,180,578 B，`{resource 57, data 73}`，world 4423，protocol 1073742070）。format 57 首发于 25w16a；data 格式同时 72 → 73。

## 核心结论

1. **本节点的资源包语义变化几乎全部集中在「渲染 uniform 的传递方式」**：post_effect JSON 的 `uniforms` 从条目列表改成「UBO 块名 → 条目列表」的对象，条目字段 `values` 改名 `value`；着色器源文件把散装的 `uniform` 声明收进 `layout(std140)` UBO。运行时资源加载器（模型、图集、字体、音效、pack.mcmeta）没有 schema 变化。
2. **6 个原版 post_effect JSON 全部改了 `uniforms`**（blur、creeper、entity_outline、invert、spider、transparency），`targets` 一个都没动。
3. 资产差分 9704 → 9708 条：**新增 4 / 删除 0 / 变更 87**。新增：`shaders/core/panorama.fsh`、`shaders/include/dynamictransforms.glsl`、`shaders/include/globals.glsl`、`textures/entity/ghast/happy_ghast_ropes.png`。变更 87 = 64 个 core 着色器 + 12 个 post 着色器 + 3 个 include（fog/light/projection）+ 6 个 post_effect + `lang/en_us.json` + `models/block/dried_ghast.json`。
4. 方块模型 element rotation 的 `angle` 从 5 个枚举值放宽到 `[-45,45]` 任意值（**单调放宽**，旧包仍然合法）。
5. 当前实现：`PackFormatHistory.FORMATS` 含 57，`IntermediatePackUpgrades` 有 `case 57` → `PostEffectUpgrades.apply`；57 分支覆盖全部 6 个原版 post_effect 文件（uniform 按 UBO 块重组、`values`→`value`、缺省成员补 0 并告警），支持 `spider` 的双块 pass、多输入、外部 target 与 `use_depth_buffer`。着色器源覆写只对 pass 用到的 post 程序和 `projection.glsl` 告警保留，core 着色器仍未处置。详见 §3。

## 1 版本跃迁与文件分组

补丁 150 个文件按目录互斥分组：

| 分组 | 数量 | 代表文件 / 内容 |
|---|---|---|
| `client/gui/` | 101 | GUI 渲染拆分为 `GuiRenderer` + 各类 RenderState / PictureInPictureRenderer / `GuiLayer` |
| `client/renderer/` | 39 | `PostChain`、`PostChainConfig`、`PostPass`、`UniformValue`（新增）、`ShaderManager`、`DynamicUniforms`（新增）、`DynamicUniformStorage`（新增）、`FogRenderer`、`block/model/BlockElement`、`block/model/FaceBakery`、`CachedOrthoProjectionMatrixBuffer` 等 |
| `client/model/` | 3 | `HappyGhastModel`、`geom/LayerDefinitions`、`geom/ModelLayers` |
| `client/multiplayer/` | 3 | `ClientPacketListener` 等（含锚点 `chat/report/ReportEnvironment`） |
| `client/player/` | 1 | `LocalPlayer` |
| 根 | 3 | `Minecraft`、`Options`、`Screenshot` |

合计 101 + 39 + 3 + 3 + 1 + 3 = 150。

### 1.1 快照与资产差分

两个官方客户端 JAR 的 `assets/**` 逐文件按内容哈希比对：

- 条目 9704 → 9708：**新增 4 / 删除 0 / 变更 87**。
- 新增 4 个：
  1. `shaders/core/panorama.fsh`：新的全景图核心着色器（`Globals` UBO）。
  2. `shaders/include/dynamictransforms.glsl`：`DynamicTransforms` UBO（mat4 ModelViewMat、vec4 ColorModulator、vec3 ModelOffset、mat4 TextureMat、float LineWidth；总大小 164 字节）。
  3. `shaders/include/globals.glsl`：`Globals` UBO（vec2 ScreenSize、float GlintAlpha、float GameTime、int MenuBlurRadius）。
  4. `textures/entity/ghast/happy_ghast_ropes.png`：快乐恶魂的绳索贴图。
- 变更 87 个按目录：`shaders/core` 64/67（其余 3 个未变）、`shaders/post` 12/15、`shaders/include` 3/4、`post_effect` 6/6、`lang/en_us.json`、`models/block/dried_ghast.json`。
- `lang/en_us.json`：新增 1 键 `subtitles.item.shears.snip`，改值 1 键 `subtitles.block.dried_ghast.ambient`，删除 0。
- `models/block/dried_ghast.json`：west / east / south 若干面补上 `cullface`（既有字段，不改 UV 或几何数值）。
- `post_effect/*.json`：6 个文件都只改 `uniforms`，`targets`、`passes` 的着色器/输入/输出都不变。

## 2 变更分类与红线 12–14 判定

### 2.1 post_effect `uniforms` 结构（改）

56 的 schema：`uniforms` 是列表，元素为 `Uniform(String name, String type, Optional<List<Float>> values)`，即 `{name, type, values?}`。

57 的 schema：`uniforms` 是对象，`Map<String, List<UniformValue>>`（`UNIFORM_BLOCKS_CODEC = unboundedMap(STRING, UniformValue.CODEC.listOf())`），键是着色器里的 UBO 块名，元素为 `{name, type, value}`：

- `UniformValue` 是按 `type` 分派的 sealed 接口，`Type` 枚举：`int`、`ivec3`、`float`、`vec2`、`vec3`、`vec4`、`matrix4x4`；每个类型的 MapCodec 用 `fieldOf("value")` 编码，所以字段名从 `values` 变成 `value`。
- 块名来自着色器源码里的 `layout(std140) uniform <名> { ... }`。原版 post 程序用到的有：`BlurConfig`、`ColorConfig`、`BitsConfig`、`BlitConfig`、`InvertConfig`、`RotScaleConfig`、`SpiderConfig`，外加管线提供的 `SamplerInfo`。
- `PostPass` 不再为每个输入生成 `<sampler>Size` uniform，改为 `SamplerInfo` UBO（首个 vec2 是渲染目标尺寸，之后每个 sampler 一个 vec2）；`OutSize` 不再是独立 uniform；自定义 uniform 按 UBO 块上传。`PostChain` 改为 `AutoCloseable`，持久 target 由 `persistentTargets` 管理。

6 个原版文件的 pass → 块对应关系：

| 文件 | pass 着色器对 | UBO 块 |
|---|---|---|
| `post_effect/blur.json` | blur + box_blur（×6） | `BlurConfig` |
| `post_effect/creeper.json` | sobel + color_convolve；sobel + bits | `ColorConfig`；`BitsConfig` |
| `post_effect/entity_outline.json` | sobel + entity_sobel；blur + entity_outline_box_blur（×2）；blit + blit | `BlurConfig`；`BlitConfig` |
| `post_effect/invert.json` | blit + invert；blit + blit | `InvertConfig`；`BlitConfig` |
| `post_effect/spider.json` | blur + box_blur（×4）；rotscale + spiderclip（×5）；blit + blit | `BlurConfig`；`SpiderConfig`；`BlitConfig` |
| `post_effect/transparency.json` | screenquad + transparency；blit + blit | `BlitConfig` |

判定：**改**。旧包的 `uniforms` 列表在新版不合法，必须按块名重组、`values` → `value`。

### 2.2 `targets` 定义（新增可选字段，零迁移）

- `FixedSizedTarget(width, height)` 与 `FullScreenTarget()` 合并为 `InternalTarget(Optional<Integer> width, Optional<Integer> height, boolean persistent, int clearColor)`；`clear_color` 用 `ExtraCodecs.ARGB_COLOR_CODEC`，`persistent` 默认 false、`clear_color` 默认 0。
- 旧写法 `{}` 与 `{"width":w,"height":h}` 在新 codec 下仍然合法；`persistent` / `clear_color` 是新增字段，有默认值（红线 12 不补）。
- 6 个原版文件的 targets 都没改。

### 2.3 着色器源 UBO 化（改）

- 79 个着色器源文件受影响：64 core + 12 post + 3 include 改；新增 `panorama.fsh`、`dynamictransforms.glsl`、`globals.glsl`。
- 散装 uniform（`ModelViewMat`、`ProjMat`、`TextureMat`、`ColorModulator`、`ModelOffset`、`LineWidth`、`FogColor`/`FogShape`/`FogStart`/`FogEnd`、`ScreenSize`、`GlintAlpha`、`GameTime` 等）移入 UBO：`DynamicTransforms`、`Projection`、`Fog`（36 字节）、`Globals`、`SamplerInfo`、`Lighting`、`LightmapInfo`、`CloudInfo` 等。
- 旧包覆写这些 `.vsh`/`.fsh` 时：core 着色器若 `#moj_import` 了定义同名 UBO 成员的 include（例如 `fog.glsl` 现在在 `Fog` 块里定义 `FogShape`，而旧着色器自己还声明 `uniform int FogShape;`），会因重复声明**编译失败**；没有重复声明的旧 uniform 也不再被绑定，得到 0 值而**静默出错**。post 着色器的 `ProjMat`/`OutSize` 同理。
- 判定：**改**。任意 GLSL 不可靠全局替换，无法等价迁移时按红线 13 删除旧覆写、交还原版默认着色器；至少应告警。

### 2.4 方块模型 rotation angle（单调放宽，零迁移）

- `BlockElement.getAngle`：原来只接受 -45 / -22.5 / 0 / 22.5 / 45，现在 `|angle| <= 45` 任意值，错误文本为 `"Invalid rotation " + f + " found, only values in [-45,45] range allowed"`；`FaceBakery` 的缩换算子改为按实际角度 cos 计算（22.5 / 45 时与旧算法等价）。
- 旧包只可能用旧枚举值 ⇒ 仍然合法；新角度是新能力，不为未来适配（红线 14）。

### 2.5 其他原版资产（增 / 改，零迁移）

- lang：新增 `subtitles.item.shears.snip`，改 `subtitles.block.dried_ghast.ambient` 的值。
- `models/block/dried_ghast.json`：补 `cullface`，面字段集合不变，旧覆写仍然合法。
- `happy_ghast_ropes.png`（新增贴图）+ `HappyGhastModel` 参数化 `CubeDeformation`、`LayerDefinitions`/`ModelLayers` 调整：新内容不补齐（红线 12），旧贴图路径不变。
- 其余 Java 改动（GUI 渲染拆分、投影矩阵缓冲、`FogRenderer` 等）是引擎内部实现，不读资源包。

## 3 迁移实现对比

`PackFormatHistory.FORMATS` 含 57（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:21`）；`IntermediatePackUpgrades` 的 `case 57` 只调用 `PostEffectUpgrades.apply(entered, workspace)`（`core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java:247-249`）。

`PostEffectUpgrades` 的 57 分支（`core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java`）：

- `PASSES_57` 把 (vertex_shader, fragment_shader) 映射到 UBO 块与成员顺序：`blur|box_blur`、`blur|entity_outline_box_blur` → `BlurConfig(BlurDir, Radius)`；`sobel|color_convolve` → `ColorConfig`；`sobel|bits` → `BitsConfig`；`sobel|entity_sobel` → 无块；`blit|blit` → `BlitConfig`；`blit|invert` → `InvertConfig`；`rotscale|spiderclip` → `RotScaleConfig` + `SpiderConfig` 两块；`screenquad|transparency` → 无块。
- 每个 pass 的旧 `uniforms` 列表按名字归块、按块成员顺序重排，`values` → `value`；旧文件没声明的块成员补 0（旧着色器的 GL 默认值），且只写旧文件真正声明过的块；声明了却没有 `values` 的成员同样补 0，并汇总告警 `uniform(s) without a value used the shader default 0: ...`。
- target 图校验：`targets` 接受 `{}` 或 `width`/`height` 正整数；内部 target 必须先写出再被读取，最后一个 pass 必须写回原版外部 target（`minecraft:main`、`minecraft:entity_outline` 等）；输入允许多个、sampler 名唯一、`bilinear`/`use_depth_buffer` 任意布尔。
- pass 用到的 post `.vsh`/`.fsh` 或 `include/projection.glsl` 被包覆写时，告警并保留原文件；未知着色器对同样保留。

测试：`IntermediateFormat57UpgradeTest`（9 个用例）覆盖分块、缺省值、双块、多输入、外部 target、未知着色器对、包自带 shader、开放 target 图与已迁移文件。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| post_effect `uniforms` 列表 → 块对象（6 文件） | 改 | 能：每个 pass 的块名与槽位可枚举 | 已实现：6 个原版文件的全部 pass |
| `values` 可省略（`Optional`）→ `value` 必填 | 改 | 需要着色器默认值，不能通用推断 | 补 0（旧着色器的 GL 默认值）并告警 |
| `targets` 新增 `persistent`/`clear_color` | 增 | 不需要 | 无需迁移（默认值）；旧 `{}` / `{width,height}` 仍合法 |
| 着色器源 UBO 化（64 core + 12 post + 3 include） | 改 | 不能通用迁移（任意 GLSL） | post 程序与 `projection.glsl` 覆写告警保留；core 着色器与其余 include 未处置 |
| 新增 `panorama.fsh`、2 个 include、happy_ghast_ropes.png | 增 | 不需要 | 无需迁移（红线 12） |
| rotation `angle` 放宽 | 增（单调） | 不需要 | 无需迁移 |
| lang 增键/改值、dried_ghast `cullface` | 增 / 改 | 不需要 | 无需迁移 |

### 3.1 结论

**post_effect 已完善，着色器源覆写仍不完善**。

1. post_effect：6 个原版文件都能迁移；`spider` 的双块 pass、`transparency` 的 12 输入与 `use_depth_buffer`、`entity_outline` 的外部 target 都有测试覆盖。无法可靠迁移的文件（未知着色器对、包自带 post shader）保守告警并保留。
2. 仍缺：core 着色器与 `include/{fog,light}.glsl` 的旧覆写在 57 下会编译失败或静默失效，当前既不迁移也不删除、也不告警。后续可按红线 13 删除（交还原版默认）或保留并告警。
