# 着色器与后处理管线的去 JSON 化（Format 51 → 52）

## 1. 一句话结论

25w07a 把**程序定义与链定义全部搬进 Java 代码**：`shaders/core/` 的 57 个 `.json` 与 `shaders/post/` 的 9 个 `.json` 被删，装载入口只剩 `.vsh`/`.fsh`/`.glsl`；同时 `post_effect/*.json` 的 pass 从单个 `program` 拆成 `vertex_shader` + `fragment_shader`，uniform 补上必填的 `type`。**前者是「无法消费即删」，后者是「保留并重写」——同一个边界里两种相反的处置。**

## 2. 装载入口：`ShaderManager` 前后对照

| 项 | 25w06a（format 51） | 25w07a（format 52） |
| :--- | :--- | :--- |
| 扫描 | `resourceManager.listResources("shaders", rl -> isProgram(rl) || isShader(rl))` | `resourceManager.listResources("shaders", ShaderManager::isShader)` |
| 程序 id 转换 | `FileToIdConverter.json("shaders")`（`PROGRAM_ID_CONVERTER`） | **删除** |
| 链 id 转换 | `FileToIdConverter.json("post_effect")`（`POST_CHAIN_ID_CONVERTER`） | **保留，未变** |
| `isProgram` | 存在 | **删除** |
| `isShader` | `Type.byLocation(rl) != null || rl.getPath().endsWith(".glsl")` | **完全一致，未变** |
| `loadProgram` | 存在，解析 `ShaderProgramConfig` | **整方法删除** |
| include 路径 | `public static final String SHADER_INCLUDE_PATH = "shaders/include/"` | 改为 `private`，**值不变** |

结论：`shaders/**/*.json` 在 52 **没有任何代码会去读**。这些文件既不会导致加载失败，也不会产生任何效果——删掉是对旧包最干净的处理。

### 2.1 被删的 57 个 core `.json`

`blit_screen`、`lightmap`、`particle`、`position`、`position_color`、`position_color_lightmap`、`position_color_tex_lightmap`、`position_tex`、`position_tex_color`，以及全套 `rendertype_*`（`rendertype_armor_cutout_no_cull`、`rendertype_clouds`、`rendertype_crumbling`、`rendertype_cutout`、`rendertype_cutout_mipped`、`rendertype_end_gateway`、`rendertype_end_portal`、`rendertype_energy_swirl`、`rendertype_entity_*`、`rendertype_glint`、`rendertype_gui`、`rendertype_lightning`、`rendertype_lines`、`rendertype_outline`、`rendertype_solid`、`rendertype_text`、`rendertype_translucent`、`rendertype_tripwire`、`rendertype_water_mask`、`rendertype_world_border` 等）。

### 2.2 被删的 9 个 post `.json`

`bits`、`blit`、`box_blur`、`color_convolve`、`entity_outline`、`entity_outline_box_blur`、`invert`、`spider`、`transparency`。对应的 15 个 `.vsh`/`.fsh` **全部保留**。

## 3. `post_effect` 的 schema：pass 拆分与 uniform 类型

| record | 51 | 52 |
| :--- | :--- | :--- |
| `PostChainConfig.Pass` | `(ResourceLocation programId, List<Input> inputs, ResourceLocation outputTarget, List<Uniform> uniforms)` | `(ResourceLocation vertexShaderId, ResourceLocation fragmentShaderId, List<Input> inputs, ResourceLocation outputTarget, List<Uniform> uniforms)` |
| pass 的 shader 字段 | `fieldOf("program")` | `fieldOf("vertex_shader")` + `fieldOf("fragment_shader")`（都必填） |
| `PostChainConfig.Uniform` | `(String name, List<Float> values)` | `(String name, String type, Optional<List<Float>> values)` |
| uniform `type` | 不存在 | `Codec.STRING.fieldOf("type")` 必填 |
| uniform `values` | `Codec.FLOAT.sizeLimitedListOf(4)` 必填 | `optionalFieldOf("values")` |
| `PostChain.load` | 4 参 | 5 参（增加 `ResourceLocation`） |
| `createPass` | 直接构 `PostPass` | 先 `RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)`，按 input 加 sampler 与 `${sampler}Size` 的 VEC2 uniform，再按 uniform 的 `type` 加 uniform |

### 3.1 六份原版 `post_effect` 的逐份实测

| 文件 | pass | `program` 拆成 | uniform 变化 |
| :--- | :--- | :--- | :--- |
| `invert.json` | 2 | `invert` → `blit` + `invert`；`blit` → `blit` + `blit` | `InverseAmount` 补 `float`；末 pass 新增 `ColorModulate` `vec4` = `[1,1,1,1]` |
| `entity_outline.json` | 4 | `entity_outline` → `sobel` + `entity_sobel`；`entity_outline_box_blur` 两遍 → `blur` + `entity_outline_box_blur`；`blit` → `blit` + `blit` | `BlurDir` 补 `vec2`；末 pass 新增 `ColorModulate` |
| `creeper.json` | 2 | `color_convolve` → `sobel` + `color_convolve`；`bits` → `sobel` + `bits` | 三个矩阵补 `vec3`；`Resolution` / `MosaicSize` 补 `float` |
| `blur.json` | 6 | `box_blur` → `blur` + `box_blur`（6 个 pass 全部） | `BlurDir` 补 `vec2`，**新增 `Radius` `float`**；旧的 `RadiusMultiplier` 均匀量消失，第 3–6 pass 不再带 `values` |
| `spider.json` | 5 | `spider` → `rotscale` + `spiderclip` | 新增 `InRotation` `float` 默认 0；末 pass 新增 `ColorModulate` |
| `transparency.json` | 1 | `transparency` → 顶点+片元两字段 | 补 `type` |

## 4. `PostEffectUpgrades` 的覆盖范围与拒绝条件

### 4.1 三条已核对的 PassRule 分派

| 分派条件 | PassRule 序列 | external target | 52 是否生效 |
| :--- | :--- | :--- | :--- |
| `EFFECTS + "invert.json"` | `INVERT` + `BLIT` | `minecraft:main` | **是** |
| `EFFECTS + "entity_outline.json"` | `SOBEL` + `OUTLINE_BLUR` + `BLIT` | `minecraft:entity_outline` | **是** |
| `boundary == 57 && EFFECTS + "creeper.json"` | `COLOR` + `BITS` | `minecraft:main` | 否（仅 57） |
| 其它一切 | — | — | 抛 `UnsupportedEffect`，warn 后保留原文件 |

### 4.2 六条 PassRule 的字段约束

| 常量 | program | vertex | fragment | config block | uniform 槽位 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `BLIT` | `blit` | `blit` | `blit` | `BlitConfig` | `ColorModulate` 宽 4，默认 `1,1,1,1` |
| `INVERT` | `invert` | `blit` | `invert` | `InvertConfig` | `InverseAmount` 宽 1，默认 0 |
| `SOBEL` | `entity_outline` | `sobel` | `entity_sobel` | 空 | 无 |
| `OUTLINE_BLUR` | `entity_outline_box_blur` | `blur` | `entity_outline_box_blur` | `BlurConfig` | `BlurDir` 宽 2，默认 `1,1` |
| `COLOR` | 无 | `sobel` | `color_convolve` | `ColorConfig` | `RedMatrix` / `GreenMatrix` / `BlueMatrix` 各宽 3 |
| `BITS` | 无 | `sobel` | `bits` | `BitsConfig` | `Resolution` / `MosaicSize` 各宽 1 |

uniform 的 `type` 由宽度推导：宽 1 是 `float`，宽 N 是 `vecN`。52 边界缺省值必须由 `Slot.vanillaDefault` 补齐，否则抛 `UnsupportedEffect`。

### 4.3 全部拒绝条件

| 条件 | 后果 |
| :--- | :--- |
| `pack.mcmeta` 含 `filter` 或读不出 | 所有需迁移的 effect 一律拒绝 |
| effect 出现 `targets`/`passes` 之外的键 | 拒绝 |
| targets 不是空对象形式的 fullscreen target、id 重复、或等于 external | 拒绝 |
| inputs 不恰好 1 个 / `sampler_name != "In"` / 引用未就绪 target / `use_depth_buffer` 为 true | 拒绝 |
| pass 用到包内自带的 shader、program 或 include | 拒绝 |
| 最后一个 pass 不写回 external target | 拒绝 |
| shader 对未核对，或 pass 混用两种 schema | 拒绝 |
| uniform 名/宽度/类型不符或重复 | 拒绝 |

所有拒绝都是 `UnsupportedEffect` + `workspace.warn(... + "; retaining original file")`，**原文件保留**。

## 5. 为什么 blur / spider / transparency 必须 warn 而不是强改

| 文件 | 强改的障碍 |
| :--- | :--- |
| `blur.json` | 旧 schema 的 `RadiusMultiplier` 被拆成独立的 `Radius`，且第 3–6 pass 不再带 `values`；每个 pass 在旧版实际用多少乘数只存在于旧 `box_blur` 实现里，JSON 里读不出来 |
| `spider.json` | 旧的单程序 `spider` 拆成 `rotscale` + `spiderclip`，并新增 `InRotation`（默认 0）；两段式的等价写法无法从旧 JSON 推出 |
| `transparency.json` | 拆成顶点+片元后没有已核对的原版闭包可依据 |

强改的后果是**画面错但加载成功**，比保留原文件（该效果静默失效、其余画面正常）更糟。所以「抛异常 + warn + 保留」是本项目既有纪律（对照 `Shader34Upgrades` / `Shader35Upgrades` 的同型注释）。

## 6. 待确认点：`creeper.json` 的规则为什么挂在 57

52 的 `creeper.json` 已经把 `color_convolve` 与 `bits` 都拆成 `sobel` 顶点 + 自身片元，形态上与 `COLOR` + `BITS` 两条规则吻合。但项目只在 `boundary == 57` 时才允许这两条规则生效。

两种可能：

1. 52 与 57 的 creeper 拆分形态完全一致 ⇒ 52 可以放开，当前写法是保守过头。
2. 57 又改了一次（例如 include 依赖或 config block 字段变化）⇒ 当前写法正确。

**需要用 52 与 57 的实际 `creeper.json` 对齐后才能定。** 在确认之前不应改动这段分派条件。

## 7. 观察项

1. **同一个边界里可以同时存在「删」与「留」**：`shaders/**/*.json` 要删（无装载入口），`post_effect/*.json` 要留（目录还在被 `POST_CHAIN_ID_CONVERTER` 消费）。判据只有一条——**目标版本还有没有代码去读这个路径**。
2. **`isProgram` 的删除是最硬的证据**：不是「原版不再推荐写 JSON」，而是把读 JSON 的代码整段删掉了。文档里凡是写「已无装载入口」的地方，都应该能指到这种「方法被删」级别的证据。
3. **`values` 从必填降为可选是 schema 放宽，不是收紧**：真正破坏兼容的是 `program` 拆成两个必填字段、以及 uniform 的 `type` 变成必填。判断 schema 变化的破坏性，要看**有没有新增必填字段**，而不是看字段总数。
