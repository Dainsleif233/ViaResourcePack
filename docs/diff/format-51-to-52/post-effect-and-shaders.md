# 后处理与着色器：51 → 52

## 1. `post_effect` schema

`PostChainConfig`（补丁 `:9192` 起）在 52 被重写为 record codec：

| 对象 | 51 | 52 |
|---|---|---|
| pass | `program`（ResourceLocation，必填）、`inputs`、`uniforms`、`output`（必填） | `vertex_shader`（必填）、`fragment_shader`（必填）、`inputs`、`uniforms`、`output`（必填） |
| input | `sampler_name`、`target`、`bilinear`、`use_depth_buffer` | 同名字段不变 |
| uniform | `{name, values}`：`values` 是 `List<Float>` | `{name, type, values}`：`type` 是必填字符串（`float`/`vec2`/`vec3`/`vec4`…），`values` 变为 `Optional<List<Float>>`，仍最多 4 个 float |
| target | `targets` 映射：名字 → 目标参数 | 不变 |

- 52 的 pass 缺少 `vertex_shader`/`fragment_shader` 时整份 `post_effect` 解析失败；uniform 缺少 `type` 同样失败。
- `PostChain`（补丁 `:9092`）为每个 pass 建 `RenderPipeline`（location 为 `<post_effect id>/<序号>`），对每个 input 自动加 `<name>Sampler` 采样器和 `<name>Size` 的 `vec2` uniform，再按 `post_effect` 声明的 `name`/`type` 建 uniform。`type` 不认识时 `Type.CODEC.byName(...)` 返回 null，随后 `Objects.requireNonNull` 抛异常（不是告警）。
- `PostPass`（补丁 `:9261`）：只有 `values` 存在时才 `setFromConfig`；旧的 `restoreDefaultUniforms` 被删除 ⇒ 不写 `values` 的 uniform 不会获得默认值（保持 pipeline 初始值）。
- `ShaderManager`（补丁 `:12347`）：`PROGRAM_ID_CONVERTER` 删除，`Configs` 变为 `(shaderSources, postChains)`，`ShaderProgramConfig`（`:12669`）整个类删除。它不再读取 `shaders/**.json`。

## 2. 原版 6 个 `post_effect` 的改写

52 的 9 个被删 `shaders/post/*.json` 与新 shader 对一一对应（旧 program 文件里原本就写着 `vertex` / `fragment`）：

| 旧 program（52 删除） | 新 `vertex_shader` | 新 `fragment_shader` | 原版使用者 |
|---|---|---|---|
| `post/blit` | `post/blit` | `post/blit` | invert、entity_outline、spider、transparency 的末 pass |
| `post/invert` | `post/blit` | `post/invert` | invert |
| `post/entity_outline` | `post/sobel` | `post/entity_sobel` | entity_outline |
| `post/entity_outline_box_blur` | `post/blur` | `post/entity_outline_box_blur` | entity_outline |
| `post/box_blur` | `post/blur` | `post/box_blur` | blur、spider |
| `post/spider` | `post/rotscale` | `post/spiderclip` | spider |
| `post/color_convolve` | `post/sobel` | `post/color_convolve` | creeper |
| `post/bits` | `post/sobel` | `post/bits` | creeper |
| `post/transparency` | `post/screenquad` | `post/transparency` | transparency |

逐文件变化：

- **invert**：2 个 pass。`program post/invert` → `blit`/`invert`，`InverseAmount` 补 `type: float`；`program post/blit` → `blit`/`blit`，新增 `ColorModulate: vec4 [1,1,1,1]`。
- **entity_outline**：4 个 pass。`sobel`/`entity_sobel`、`blur`/`entity_outline_box_blur`（两次，`BlurDir` 补 `vec2`）、末 pass `blit`/`blit` + `ColorModulate`。
- **blur**：6 个 pass 全部 `post/box_blur` → `blur`/`box_blur`。`BlurDir` 补 `vec2`；新增 `Radius`（`float`，多数 pass 不写值）；旧 `BlurDir` 元素里的多余字段 `RadiusMultiplier` 被删（第 5 个 pass 没有 `Radius`）。
- **spider**：`box_blur` → `blur`/`box_blur`（`BlurDir` 补 `vec2`，`Radius` 补 `float`，值为 15/15/7/7）；`post/spider` → `rotscale`/`spiderclip`，`InScale`/`InOffset`/`Scissor`/`Vignette` 补 `vec2`/`vec4`，`InRotation` 在缺少的 pass 中补 `float`；末 pass `blit`/`blit` + `ColorModulate`。
- **creeper**：`color_convolve` 与 `bits` 都以 `post/sobel` 作 vertex；`RedMatrix`/`GreenMatrix`/`BlueMatrix` 补 `vec3`，`Resolution`/`MosaicSize` 补 `float`。
- **transparency**：`post/transparency` → `screenquad`/`transparency`；末 pass `blit`/`blit` + `ColorModulate`。

配套的 shader 源调整（5 个文件）：

- `rendertype_end_portal.vsh/.fsh`：引入 `fog.glsl`，增加 `FogShape`/`FogStart`/`FogEnd`/`FogColor` 与 `vertexDistance`，输出经 `linear_fog`；`EndPortalLayers` uniform 改为编译期常量 `PORTAL_LAYERS`。
- `post/bits.fsh`：`Saturation` uniform 改为常量 `1.5`。
- `post/box_blur.fsh`：删除 `RadiusMultiplier`，`actualRadius = round(Radius)`。
- `post/color_convolve.fsh`：删除 `Gray`/`Offset`/`ColorScale`/`Saturation` uniform，改为常量并去掉 offset/scale 运算。

## 3. 迁移规则与当前实现

`PostEffectUpgrades`（[PostEffectUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java)）同时处理 52 与 57，只在 `entered.minor() == 0` 时运行（[:52-56](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L52-L56)），扫描所有命名空间的 `assets/<ns>/post_effect/*.json`（[:59-64](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L59-L64)）：

1. `pack.mcmeta` 带 `filter` 或元数据不可读时，所有需要迁移的文件都放弃（[:70-73](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L70-L73)、[:111-114](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L111-L114)）。
2. `needsMigration`：52 只在某个 pass 仍含 `program` 时继续（[:122-134](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L122-L134)）；57 还包括旧式 `uniforms` 列表（[:386-401](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L386-L401)）。
3. 52 以 9 个原版程序为内置白名单（`blit`、`invert`、`box_blur`、`entity_outline`、`entity_outline_box_blur`、`spider`、`color_convolve`、`bits`、`transparency`，[程序表:290-316](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L290-L316)）；每个 pass 的 `program` 必须命中，未知程序抛 `UnsupportedEffect`，原文件保留并告警（[:136-213](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L136-L213)）。57 只接受 `creeper.json` 的 `COLOR`/`BITS` 两条规则（[:404-452](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L404-L452)）。
4. 结构前置条件（[:138-213](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L138-L213)）：effect 只能有 `targets`/`passes`；targets 只能是互不相同的空全屏目标；每个 pass 的字段集合必须恰好是旧 schema；input 的 `sampler_name` 不得重复，目标若为内部 target 必须已写入（外部 target 视为已就绪），且不得等于 output；目标图必须闭合，最后一个 pass 必须写外部 target。
5. 包内若覆盖了相关 `shaders/post/<vertex>.vsh`、`<fragment>.fsh` 或 `post/<program>.json`，放弃迁移（52：[:199-203](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L199-L203)；57 还检查 `include/projection.glsl`）。
6. uniform 重写（52：[:215-271](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L215-L271)）：每个旧 uniform 必须命中程序表的 `ProgramSlot`、宽度正确、无重复；原文件已经带 `type` 的条目仍拒绝；缺失的 `values` 用旧 program 的默认值补；`box_blur` 的 `RadiusMultiplier` 折算进 `Radius`（新 shader 只读 `Radius`）；新 shader 已删除的 `Gray`/`Offset`/`ColorScale`/`Saturation` 丢弃并告警；输出统一为 `{name, type, values}`。57 的写法是 `{block: [{name, type, value}]}`（[:483-522](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L483-L522)）。
7. 52 把 `program` 替换为 `minecraft:post/<vertex>` 与 `minecraft:post/<fragment>`（[:204-208](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L204-L208)）。
8. 迁移后 `removeDeadPrograms`（[:84-95](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L84-L95)）删除 `assets/minecraft/shaders/{core,post}/*.json` 并逐条告警；`.vsh`/`.fsh` 与自定义命名空间不动。`IntermediatePackUpgrades` 的 `case 52` 依次调用 `apply` 与 `removeDeadPrograms`（[IntermediatePackUpgrades.java:226-231](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L226-L231)）。

## 4. 可迁移范围与限制

- 52 的原版 program JSON 已被删除，迁移器只能内置程序表（[:290-316](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L290-L316)）；程序表来自 51 的 9 个 `shaders/post/*.json`（vertex/fragment、uniform 类型与默认值），并用 52 的 `post_effect` 与 shader 源核对。
- 自定义 `post_effect`：只支持引用上述 9 个原版程序、且目标图闭合的 pass；自定义程序一律告警保留。按红线 13，自定义命名空间一般不改；但 `post_effect` 是格式级 schema，所以不区分命名空间地读取，只迁移能核对的程序。
- 包内覆盖 shader 源或 program JSON 时无法确认 uniform 集合与类型，当前选择放弃而不是猜测。
- `RadiusMultiplier` 的处理与原版 52 不同：原版直接丢弃（部分 pass 因此没有写 `Radius`），迁移器把旧默认值或显式值折算进 `Radius`，以保持旧包外观。
- `shaders/core/*.json`、`shaders/post/*.json` 已无消费者，按红线 13 删除；只删 `assets/minecraft`，自定义命名空间保持原样。
- 测试：`IntermediateFormat52UpgradeTest`（[文件](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat52UpgradeTest.java)，12 个用例）覆盖 program 拆分、多输入、多采样器、`Radius` 折算、默认值补齐、拒绝路径与死文件清理。
