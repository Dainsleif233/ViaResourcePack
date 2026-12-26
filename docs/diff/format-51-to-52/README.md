# Format 51 → 52 源码级变更分析（25w06a → 25w07a）

> 依据 `refer/diff/51-52.patch`（19529 行、143 文件全部为修改、463 hunk、+5561/−7653，全部位于 `net/minecraft/client/**`）。
> 版本锚点：`ReportEnvironment.java` 补丁 `:8271-8272`（客户端版本串 `"25w06a"` → `"25w07a"`）。
> 快照：`C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/c_25w06a.jar`（`pack_version {resource 51, data 66}`、world 4313、protocol 1073742057、`build_time` 2025-02-05）与同目录 `c_25w07a.jar`（`{resource 52, data 67}`、world 4315、protocol 1073742058、`build_time` 2025-02-13）。
> 资产比对：`assets/minecraft` 9484 → 9418 条目：新增 0 / 删除 66 / 变更 32（逐文件 sha1；解包目录 `C:/Users/Dainsleif/AppData/Local/Temp/vrp52/a51`、`a52`，差分 `assets_diff.txt`）。

## 核心结论

1. **本边界的主线是渲染管线重构**：核心着色器从 JSON 程序定义改为代码构建（`RenderPipelines` +738/−0；`RenderType` +256/−706；`RenderStateShard` +7/−349），原版删除了 57 个 `shaders/core/*.json` 与 9 个 `shaders/post/*.json`（合计 66，正好等于资产差分的全部删除）。`ShaderManager` 不再读取 `shaders/**.json`，只读 `.vsh`/`.fsh`/`.glsl` 源与 `post_effect/*.json`。
2. **唯一需要迁移的资源 schema 是 `post_effect/*.json`**：每个 pass 的 `program` 单字段被拆成必填的 `vertex_shader` + `fragment_shader`；`uniforms` 数组元素从 `{name, values}` 变为 `{name, type, values?}`，`type` 必填、`values` 可选（仍最多 4 个 float）。旧 JSON 在 52 因缺必填字段无法解析。
3. **`blockstates` / 方块模型 / 物品模型 JSON 没有破坏性变化**：`Variant`、`BlockModelDefinition`、`KeyValueCondition`、`BlockElementFace`、`ItemTransform` 都改成了 codec / record，但字段名与取值兼容旧写法（`x`/`y`/`rotation` 改为只接受 0/90/180/270 的 `Quadrant`，`weight` 要求 ≥1）；缺失 `uv` 仍按 `FaceBakery.defaultFaceUV` 的面默认值计算（公式与旧 `uvsByFace` 一致）。19 个变更的原版 blockstate 只删除了冗余默认值（`y:0`、`uvlock:false`、重复的 `when` 条件），属性集合无增删。
4. **`shaders/core/*.json` 与 `shaders/post/*.json` 在 52 已无任何消费者** ⇒ 按红线 13 的「删」删除；实现只删原版命名空间 `assets/minecraft/` 下的文件，其他命名空间保持不动（与格式 29 的既有口径一致）。
5. 2 个原版纹理（`brown_mooshroom.png`、`red_mooshroom.png`）被重新绘制，尺寸仍 64×64、UV 布局不变 ⇒ 旧包覆写仍能正确采样，无需迁移。
6. **实现**：`case 52` 调用 `PostEffectUpgrades.apply` + `PostEffectUpgrades.removeDeadPrograms`。9 个原版后处理程序全部有已核对的映射，6 个原版后处理（以及只使用这些程序的包内后处理）逐 pass 迁移；未知程序、包内自有 shader/程序覆盖、开放目标图仍保留原文件并告警。单元测试为 `IntermediateFormat52UpgradeTest`（12 个用例）。
7. 143 个 Java 文件全部是客户端内部重构（模型发现 / 烘焙并行化、纹理与字体的 GPU 上传 API、数据生成器、GUI、实体渲染类型改名），不改变除 `post_effect` 外的资源读取 schema。

## 1. 版本跃迁与文件分组

143 个文件全部是修改，没有新增或删除源文件；以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| 模型与图集加载 | 23 | `resources/model/**`：`ModelDiscovery`、`ModelBakery`、`ModelManager`、`ResolvedModel`、`BlockStateModelLoader`、`BlockStateDefinitions`、`BlockModelRotation`、`QuadCollection`、`SimpleBakedModel`、`WeightedBakedModel`、`MultiPartBakedModel`、`MissingBlockModel`、`ModelGroupCollector` 等 |
| 方块 / 物品模型与烘焙 | 35 | `renderer/block/model/**`（含 `multipart`）、`renderer/item/**`、`renderer/block/{BlockModelShaper,BlockRenderDispatcher,LiquidBlockRenderer,ModelBlockRenderer}` |
| 渲染管线、着色器与后处理 | 21 | `renderer/{RenderPipelines,RenderType,RenderStateShard,ShaderManager,ShaderProgram,ShaderProgramConfig,ShaderDefines,CompiledShaderProgram,CoreShaders,PostChain,PostChainConfig,PostPass,GameRenderer,LightTexture,LevelRenderer,SkyRenderer,CloudRenderer,WorldBorderRenderer,CubeMap,DepthTestFunction,ItemInHandRenderer}` |
| 纹理与精灵上传 | 13 | `renderer/texture/**`、`resources/MapTextureManager`、`renderer/blockentity/VaultRenderer` |
| 字体 | 5 | `gui/font/{FontSet,FontTexture,glyphs/SpecialGlyphs,providers/BitmapProvider,providers/UnihexProvider}` |
| 数据生成器 | 14 | `data/models/**`（`BlockModelGenerators`、`ModelProvider`、`blockstates/**`） |
| 实体渲染、粒子、玩家与网络 | 23 | `model/{ArmorStandModel,ArmorStandArmorModel,ColdCowModel}`、`renderer/entity/**`、`particle/**`、`player/LocalPlayer`、`multiplayer/**` |
| GUI 与入口 | 9 | `gui/{GuiGraphics,components/DebugScreenOverlay,screens/FaviconTexture,screens/inventory/TestInstanceBlockEditScreen,screens/packs/PackSelectionScreen}`、`Minecraft`、`Options`、`Screenshot`、`main/Main` |
| **合计** | **143** | |

按改动量排序的前几名：`data/models/BlockModelGenerators`（4802 行，+1659/−3143）、`renderer/RenderType`（962 行，+256/−706）、`renderer/RenderPipelines`（738 行，+738/−0）、`renderer/RenderStateShard`（356 行，+7/−349）、`data/models/blockstates/PropertyDispatch`（277 行，+91/−186）、`resources/model/ModelDiscovery`（258 行，+209/−49）、`resources/model/ModelManager`（212 行）、`renderer/block/model/FaceBakery`（211 行）、`resources/model/BlockStateModelLoader`（183 行）、`renderer/block/model/BlockModelDefinition`（182 行，+40/−142）。

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐文件 sha1 比对：

- `assets/minecraft` 9484 → 9418：**新增 0、删除 66、变更 32**。
- 删除 66：
  - 57 个 `shaders/core/*.json`（核心程序定义，如 `position_tex.json`、`rendertype_solid.json`、`rendertype_text.json`）；
  - 9 个 `shaders/post/*.json`：`bits`、`blit`、`box_blur`、`color_convolve`、`entity_outline`、`entity_outline_box_blur`、`invert`、`spider`、`transparency`。
- 变更 32：
  - 19 个 `blockstates/*.json`：`acacia/bamboo/birch/cherry/crimson/jungle/mangrove/pale_oak/spruce/warped_trapdoor`、`bamboo_fence`、`bamboo_fence_gate`、`brown/red_mushroom_block`、`mushroom_stem`、`chiseled_bookshelf`、`leaf_litter`、`pink_petals`、`wildflowers`；
  - 6 个 `post_effect/*.json`：`blur`、`creeper`、`entity_outline`、`invert`、`spider`、`transparency`；
  - 5 个 shader 源：`shaders/core/rendertype_end_portal.{vsh,fsh}`、`shaders/post/{bits,box_blur,color_convolve}.fsh`；
  - 2 个纹理：`textures/entity/cow/brown_mooshroom.png`、`red_mooshroom.png`。
- `atlases/`、`font/`、`models/`、`items/`、`lang/`、`particles/` 均无变化。

## 2. 变更分类与红线 12–14 判定

### 2.1 A 类「改」：`post_effect` pass schema（需迁移）

- 51：`passes[]` 的每个 pass 是 `{program, inputs, output, uniforms}`；`program` 指向 `shaders/post/<name>.json`，该程序文件再声明 `vertex` / `fragment` / `samplers` / `uniforms`（含 `type`、`count`、默认值）。
- 52：`program` 字段消失，pass 直接声明必填的 `vertex_shader` 与 `fragment_shader`；`shaders/post/*.json` 不再被读取。`uniforms[]` 的元素必须带 `type`（`float`/`vec2`/`vec3`/`vec4`…），`values` 变为可选。
- 旧包中的 `post_effect/*.json` 在 52 缺 `vertex_shader`/`fragment_shader`、uniform 缺 `type` ⇒ 解析失败。迁移必须逐 pass 建立「旧 program → 新 shader 对」并补齐 uniform 类型；原版 6 个后处理的对应关系已逐个核对。详见 [post-effect-and-shaders.md](post-effect-and-shaders.md)。

### 2.2 A 类「删」：无消费者的 shader 程序 JSON

- `shaders/core/*.json` 与 `shaders/post/*.json` 在 52 没有任何读取者（`ShaderManager` 只加载 shader 源与 `post_effect`）。
- 红线 13「删：无消费者的资源删除」⇒ 包内的旧覆盖应删除；同名的 `.vsh`/`.fsh` 源仍被使用，不能删。实现已删除 `assets/minecraft` 下的这两类 JSON（每条留 `removed dead file` 告警），其他命名空间不改。

### 2.3 B 类「无可见变化」：blockstate 冗余默认值与 mooshroom 重绘

- 19 个 blockstate：逐文件对比 `variants` 键集合与 multipart `when` 条件，属性集合 removed/added 均为空；只是删掉 `y:0`、`uvlock:false`、重复的条件项。旧包覆盖不受影响。
- 2 个 mooshroom 纹理：64×64 不变，差异像素是原版重绘（含透明像素被填色），不是尺寸或 UV 布局变化；旧包覆写仍按原 UV 采样，无需迁移。
- 红线 12：这些都是原版资产的内部调整，不涉及旧包内容的定义变化，不补也不删。

### 2.4 C 类：Java 内部重构（零资源格式变化）

模型发现与烘焙、渲染管线与着色器、纹理与字体上传、数据生成器、GUI、实体渲染等改动都只改变 Java 实现；除 `post_effect` 外没有读取资源文件的 schema 变化。详见 [java-and-ui-refactors.md](java-and-ui-refactors.md)。

## 3. 子文档索引

| 子文档 | 覆盖内容 |
|---|---|
| [post-effect-and-shaders.md](post-effect-and-shaders.md) | `post_effect` 新旧 schema、6 个原版后处理的逐 pass 对照、shader 程序 JSON 与 shader 源的去向、`ShaderManager`/`PostChain`/`PostPass` 装配、`PostEffectUpgrades` 迁移规则与限制 |
| [block-models-and-blockstates.md](block-models-and-blockstates.md) | 19 个 blockstate 的冗余默认值、`Variant`/`MultiVariant`/`BlockModelDefinition`/`KeyValueCondition` codec、`BlockElementFace`/`FaceBakery`/`BlockModelRotation`/`ItemTransform`、`BlockStateModelLoader` 的失败语义、红线判定 |
| [java-and-ui-refactors.md](java-and-ui-refactors.md) | 143 个文件的完整分组、模型发现与并行烘焙、渲染管线代码化、纹理与字体 GPU 上传、数据生成器、GUI / 实体渲染 / 网络杂项 |

## 4. 迁移实现对比

| 变更项 | 52 原版资产 | 当前实现 | 判定 |
|---|---|---|---|
| `post_effect` pass `program` → `vertex_shader` + `fragment_shader` | 6 个原版后处理全部改写 | `PostEffectUpgrades.migrate52`（[PostEffectUpgrades.java:136-213](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L136-L213)）按 9 个原版程序的内置表逐 pass 映射；目标图必须闭合、输入必须已写入 | **已实现** |
| uniform 元素补 `type` | 所有 pass | `rewrite52Uniforms`（[同文件:215-288](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L215-L288)）：类型来自程序表，缺失值按旧 program 默认值补；`box_blur` 的 `RadiusMultiplier` 折算进 `Radius`；原文件已带 `type` 的混合 schema 仍拒绝 | **已实现** |
| `shaders/core/*.json`（57 个） | 删除 | `removeDeadPrograms`（[同文件:84-95](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L84-L95)）删除 `assets/minecraft/shaders/core/*.json` 并逐条告警 | **已实现**（只限原版命名空间） |
| `shaders/post/*.json`（9 个） | 删除 | 同上，删除 `assets/minecraft/shaders/post/*.json` | **已实现**（只限原版命名空间） |
| 19 个 blockstate 冗余默认值 | 无行为变化 | 不处理 | 正确 |
| mooshroom 纹理重绘 | 尺寸/布局不变 | 不处理 | 正确 |
| 5 个 shader 源与管线 Java 重构 | 内部重构 | 不涉及包内资源格式 | 正确 |
| `case 52` 单元测试 | — | `IntermediateFormat52UpgradeTest`（[文件](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat52UpgradeTest.java)）12 个用例 | **已实现** |

结论：`case 52`（[IntermediatePackUpgrades.java:226-231](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L226-L231)）现在覆盖 52 的全部已知资源变化：后处理逐 pass 迁移、旧 shader 程序 JSON 清理。无法核对的部分（未知程序、包内覆盖 shader、开放目标图）保守保留；保留的后处理在 52 解析失败后由原版效果兜底，不会导致游戏崩溃。

## 5. 观察项

1. `post_effect` 的旧 pass 在 52 是**解析失败**而非静默忽略：缺必填字段的整份后处理定义不会被加载，玩家看到的将是原版效果。实现覆盖 9 个原版程序；使用自定义程序的包内后处理仍保留原文件并告警。
2. 旧 program JSON 同时保存了 pass 的 `vertex`/`fragment` 与 uniform 类型，是通用迁移最完整的资料来源；但 52 已删除原版文件，包内覆盖又无法确认 uniform 集合，因此实现选择内置程序表，并在包内覆盖相关 shader/程序时放弃迁移。
3. 删除口径已明确：只删 `assets/minecraft/shaders/{core,post}/*.json`；其他命名空间按红线 13 保持不动。
4. `PostEffectUpgrades` 同时服务 52 与 57 两个边界（`entered.minor() == 0`）；两条路径已分开（`migrate52*` / `migrate57*`），57 的规则未改，但本仓库没有 57 的单元测试。
