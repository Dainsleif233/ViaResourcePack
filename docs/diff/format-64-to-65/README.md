# Format 64 → 65.0 源码级变更分析（1.21.8 → 25w31a）

> 依据 `refer/diff/64-65.0.patch`（24767 行、430 文件：359 个修改 + 63 个新增 + 8 个删除、1101 hunk、+9283/−4527，全部位于 `net/minecraft/client/`）。
> 版本锚点：`ReportEnvironment.java` 补丁 `:11953-11985`（`getClientVersion()` 由字面量 `“1.21.8”` 改为 `SharedConstants.getCurrentVersion().id()`）。
> 快照：`build/stage/vrp65/c_1.21.8.jar`（sha1 `a19d9badbea944a4369fd0059e53bf7286597576`、29,525,242 B、`pack_version {resource 64, data 81}`、world 4440、protocol 772、`build_time` 2025-07-17T12:00:57Z）与同目录 `c_25w31a.jar`（sha1 `998d0e6b83cc23a67c0bf3021f469619c1009c30`、30,017,769 B、`{resource 65.0, data 82.0}`、world 4534、protocol 1073742084、`build_time` 2025-07-29T11:26:21Z）。
> 资产比对：`assets/minecraft` 9732 → 10023 条目：新增 298 / 删除 7 / 变更 33（逐文件 sha1；脚本 `build/stage/vrp65/assetdiff.py`，报告 `assets-diff.json`，解包目录 `a64`/`a65`）。

## 核心结论

1. **65.0 是 `major.minor` 格式号的起点**：`pack.mcmeta` 由 `pack_format`/`supported_formats` 改为必选的 `min_format`/`max_format`，`overlays.entries` 的 `formats` 同样被 `min_format`/`max_format` 取代（官方更新日志 [04.md:7](../../research/resource-pack-versions/04.md)、[04.md:24-36](../../research/resource-pack-versions/04.md)）。本项目 [PackMetadata.java:19-20](../../../core/src/main/java/top/syshub/viarp/pack/PackMetadata.java#L19-L20) 已按代际解析，[PackMetadata.java:229-245](../../../core/src/main/java/top/syshub/viarp/pack/PackMetadata.java#L229-L245) 对 65 以上输出 `min_format`/`max_format`，所以这一项不需要 `ModernPackUpgrades` 再迁移。
2. **本边界唯一需要迁移的素材接口是后处理顶点着色器**：`PostPass` 不再绑定顶点/索引缓冲，改为 `draw(0, 3)` 三个顶点；`RenderPipelines.POST_PROCESSING_SNIPPET` 的顶点格式变成 `EMPTY`、模式 `TRIANGLES`、不再提供 `Projection` uniform。`core/screenquad.vsh` 用 `gl_VertexID` 生成坐标；6 个顶点着色器删除；6 个原版 `post_effect` JSON 的 `vertex_shader` 全部改写为 `minecraft:core/screenquad`；7 个片段/顶点着色器改为自己计算原先由顶点着色器提供的 varying；`post/rotscale.vsh` 保留但重写。详见 [post-effect-and-shaders.md](post-effect-and-shaders.md)。
3. **迁移已实现**：`ModernPackUpgrades` 的 65.0 分支调用 `PostEffect65Upgrades`（[ModernPackUpgrades.java:49-51](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L49-L51)、[PostEffect65Upgrades.java:47-56](../../../core/src/main/java/top/syshub/viarp/convert/modern/PostEffect65Upgrades.java#L47-L56)）：把 `post_effect` 中对已删原版顶点着色器的引用改写为 `minecraft:core/screenquad`，删除 `minecraft` 命名空间下无消费者的阶段覆写，并报告仍声明旧接口的保留覆写。详见 [post-effect-and-shaders.md](post-effect-and-shaders.md) 第 6 节。
4. **其余资产变化都不需要迁移**：298 个新增资产是铜器时代的新方块/物品/纹理（红线 12「增：不处理」）；16 张染料纹理只是重绘；避雷针模型改为引用新模板但模型 ID 不变；语言文件只增键/改值；`textures/misc/white.png` 被删除（原版两版都不再按名字引用它，包内仍可能有自引用）。
5. **430 个 Java 文件里没有资源包 JSON schema 的字段增删**：图集/纹理管理器合并为 `AtlasManager`、字体烘焙改为 `GlyphStitcher`、实体渲染改为提交节点、GUI 渲染状态记录化等都是内部重构；`post_effect`、`atlases`、`blockstates`、`items`、`sounds.json`、字体 provider 的 Codec 未变。详见 [java-and-texture-refactors.md](java-and-texture-refactors.md)。

## 1. 版本跃迁与文件分组

格式 64 对应 1.21.7-rc2 → 1.21.8（2025-06-26，仅提升格式号），65.0 对应 25w31a（2025-07-29），见 [resource-pack-versions/README.md:88-89](../../research/resource-pack-versions/README.md#L88-L89)。65.1（25w32a）没有任何资源包定义变化（只有铜器新资产与内部重构，见 [format-65.0-to-65.1/README.md](../format-65.0-to-65.1/README.md)），65.2（25w33a）同属 65 major；本项目按节点逐个进入、无迁移动作。

430 个文件：359 个修改 + 63 个新增 + 8 个删除。以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| 渲染器 | 218 | `renderer/**`：实体渲染器与提交节点、纹理/图集、模型、后处理、调试渲染 |
| GUI | 117 | `gui/**`：调试屏幕与条目、渲染状态、字体、组件、各类界面 |
| 模型 | 45 | `model/**`：`LayerDefinitions`（516 行）、`CopperGolemModel`（新增）、`HumanoidArmorModel`（删除）等 |
| 资源与图集 | 12 | `resources/**`：`AtlasManager`（新增 178 行）、`MaterialSet`、`ClientPackSource`、`SpriteResourceLoader`、四个图集管理器删除 |
| 多人 | 10 | `multiplayer/**` |
| 数据生成 | 4 | `data/**` |
| 粒子 | 4 | `particle/**` |
| 动画 | 3 | `animation/definitions/CopperGolemAnimation`（新增 1357 行）等 |
| 声音 | 2 | `sounds/**` |
| 主入口与服务器 | 4 | `Minecraft`、`main/**`、`server/**` |
| 其他顶层 | 11 | `Options`、`OptionInstance`、`KeyMapping`、`KeyboardHandler`、`MouseHandler`、`User`、`GameNarrator`、`ToggleKeyMapping`、`player/**`、`profiling/**` |
| **合计** | **430** | |

按改动量排序的前几名：`animation/definitions/CopperGolemAnimation`（1357，新增）、`gui/components/DebugScreenOverlay`（706）、`model/geom/LayerDefinitions`（516）、`renderer/entity/EntityRenderDispatcher`（324）、`gui/screens/debug/DebugOptionsScreen`（317，新增）、`renderer/SubmitNodeStorage`（295，新增）、`model/CopperGolemModel`（294，新增）、`renderer/entity/EnderDragonRenderer`（219）、`Minecraft`（209）、`gui/components/debug/DebugScreenEntryList`（195，新增）。

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐条目 sha1 比对（两个 JAR 中所有资产改动都在 `assets/minecraft/`，其他命名空间 0 处）：

- `assets/minecraft` 9732 → 10023：**新增 298、删除 7、变更 33**。
- 删除 7：`shaders/core/blit_screen.vsh`、`shaders/post/{blit,blur,invert,screenquad,sobel}.vsh`、`textures/misc/white.png`。
- 新增 298：`blockstates` 35、`equipment` 1（`copper.json`）、`items` 47、`models` 164、`shaders` 1（`core/screenquad.vsh`）、`textures` 50。
- 变更 33：`lang/en_us.json`、`lang/deprecated.json`；`models/block/{lightning_rod,lightning_rod_on}.json`；`post_effect/{blur,creeper,entity_outline,invert,spider,transparency}.json`；`shaders/post/{bits,box_blur,color_convolve,entity_outline_box_blur,entity_sobel,invert}.fsh` 与 `shaders/post/rotscale.vsh`；`textures/item/` 的 16 张染料纹理。

## 2. 变更分类与红线 12–14 判定

### 2.1 A 类「改」：后处理顶点着色器接口（需迁移）

- 64：后处理 pass 用 `POSITION` 顶点格式的四边形顶点缓冲，顶点着色器用 `ProjMat` 与 `Position` 算 `gl_Position`，并输出 `texCoord`；`post/blur.vsh` 另输出 `sampleStep`、`post/sobel.vsh` 输出 `oneTexel`、`post/invert.vsh` 在顶点阶段做缩放与 y 翻转。
- 65：`PostPass` 删掉 `getQuadVertexBuffer()`/`getSequentialBuffer(Mode.QUADS)` 与 `setVertexBuffer`/`setIndexBuffer`，最后 `drawIndexed(0, 0, 6, 1)` 改为 `draw(0, 3)`；`POST_PROCESSING_SNIPPET` 为 `EMPTY` + `TRIANGLES` 且不再声明 `Projection` uniform。旧顶点着色器引用的 `Position` 属性没有任何顶点缓冲供给，`ProjMat` 也不再上传。
- 原版因此删除 6 个 vsh、改写 6 个 @@post_effect@@、重写 `rotscale.vsh` 并让 7 个 fsh 自算 varying。旧包覆写的 JSON 引用已删文件时效果无法加载。
- 迁移规则、边界情况与测试见 [post-effect-and-shaders.md](post-effect-and-shaders.md) 第 5 节。

### 2.2 B 类「增」：铜器时代内容（不处理）

298 个新增资产全部是 25w31a 新内容：`*_shelf`、`copper_chest`、`copper_golem_statue`、铜工具/盔甲/马铠/刷怪蛋、氧化与打蜡避雷针、`equipment/copper.json`、`core/screenquad.vsh` 等。旧包不可能已有这些文件，红线 12「增：不处理」，由原版默认资源兜底。

### 2.3 B 类「无需迁移」：删除、重绘与内部重组

- `textures/misc/white.png` 删除：1.21.8 与 25w31a 的类文件中都没有 `misc/white` 的字符串引用；包内覆写可能被包自己的模型/JSON 引用，所以不建议直接删除，只提示。
- 16 张染料纹理：尺寸不变、纯重绘，旧覆写仍按原 UV 采样。
- `models/block/{lightning_rod,lightning_rod_on}.json`：改为 `parent: minecraft:block/template_lightning_rod`（模板为新增）；模型 ID 与方块状态引用不变，作者覆写仍生效。
- `lang/en_us.json`、`lang/deprecated.json`：只增键与少量改值（如 `options.showSubtitles` → `“Closed Captions”`），属「增」。
- `pack.mcmeta` 的代际切换见 2.4。

### 2.4 C 类：pack.mcmeta 的代际切换（已由元数据层处理）

65.0 起 `pack_format` 可选、`supported_formats` 删除、`min_format`/`max_format` 必选，单整数等价于 minor 0，最大值的单整数等价于 `0x7fffffff`（[04.md:24-36](../../research/resource-pack-versions/04.md)）。`ClientPackSource` 与 `DownloadedPackSource` 的补丁只是改用 `PackMetadataSection.CLIENT_TYPE`、`minorRange()` 与带 `PackType` 的 `Pack.readPackMetadata(...)`。

本项目的 [PackMetadata.java](../../../core/src/main/java/top/syshub/viarp/pack/PackMetadata.java) 已经同时解析两代声明（`pack_format`/`supported_formats` 与 `min_format`/`max_format`），并在写出目标元数据时按目标是否大于 64 选择旧整数或 `[major, minor]` 数组；overlays 在物化后整体移除。这是 `ResourcePackUpgrader` 收尾时统一写的，不经过 `ModernPackUpgrades`，所以本边界不需要新的迁移代码。

### 2.5 D 类：Java 内部重构

图集与纹理管理器合并、字体烘焙接口、实体渲染提交节点、GUI 渲染状态、调试屏幕条目、模型类、粒子与动画等只改变 Java 实现；除 2.1 的着色器接口外没有读取包内 JSON 的 schema 变化。详见 [java-and-texture-refactors.md](java-and-texture-refactors.md)。

## 3. 子文档索引

| 子文档 | 覆盖内容 |
|---|---|
| [post-effect-and-shaders.md](post-effect-and-shaders.md) | 64/65 后处理管线的逐项对照、6 个原版 `post_effect` 的引用映射、7 个 fsh 与 rotscale.vsh 的接口变化、旧包各种覆写组合的后果、`ShaderManager` 的失败路径、迁移规则与边界情况、测试清单、红线判定 |
| [java-and-texture-refactors.md](java-and-texture-refactors.md) | 430 个文件的分组、`AtlasManager` 与图集/纹理重构、`SpriteContents`/`SpriteResourceLoader`、字体、渲染提交、声音、调试选项序列化、模型与粒子等内部变化，以及与资源格式的关系结论 |

## 4. 迁移实现对比与完善方案

| 变更项 | 65 原版 | 当前实现 | 判定 |
|---|---|---|---|
| `pack.mcmeta` 的 `min_format`/`max_format` | 65 起必选 | `PackMetadata` 双代解析、按目标写出 | 已实现（元数据层） |
| `post_effect` 引用已删 vsh | 6 个 vsh 删除 | `PostEffect65Upgrades.rewriteVertexShaders` | 已实现 |
| 覆写已删 vsh | 无消费者 | `PostEffect65Upgrades.removeDeadStages` | 已实现 |
| 保留的 post vsh/fsh 覆写 | 接口变化 | `PostEffect65Upgrades.warnLegacyStages` + 全局提示 | 已实现（只告警） |
| `textures/misc/white.png` 删除 | 原版无引用 | 无 | 可选（建议只告警） |
| 298 个新增资产、语言、染料、避雷针模型 | 增/视觉 | 无 | 正确 |
| 430 个 Java 文件 | 内部重构 | 无 | 正确 |

### 4.1 已完善的部分

`pack.mcmeta` 的代际读写已经落在 `PackMetadata`，`ResourcePackUpgrader.upgrade` 最后统一写回目标格式；overlays 先物化再移除。65.0 不需要重复实现。

### 4.2 已实现：后处理着色器

`ModernPackUpgrades.apply` 的 65.0 分支调用 [PostEffect65Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/PostEffect65Upgrades.java)（与 `ShaderBoundaryDiagnostics` 并列）：

1. **重写引用**：扫描 `assets/<ns>/post_effect/**/*.json`（所有命名空间），把 pass 的 `vertex_shader` 从 `minecraft:post/{blur,sobel,blit,invert,screenquad}` 或 `minecraft:core/blit_screen` 改成 `minecraft:core/screenquad`，每个文件告警一次。`post/rotscale` 保留。
2. **删除死阶段**：删除 `assets/minecraft/shaders/` 下 65 已删除的 6 个 vsh 覆写并告警；自定义命名空间里的同名文件不动。
3. **告警保留的覆写**：对仍存在的 `shaders/post/*.vsh` 与 `*.fsh`，若声明了旧接口（顶点属性 `Position`/导入 `projection.glsl`，或片段输入 `sampleStep`/`oneTexel`），告警说明会链接失败或几何退化；不自动删除（无法排除作者已自行适配）。
4. 保留现有的 `warnUnsupportedExtensions` 全局提示。

具体规则、消息与测试见 [post-effect-and-shaders.md](post-effect-and-shaders.md) 第 6、8 节。

### 4.3 明确不处理的部分

- 铜器时代新资产、语言键、染料重绘、避雷针模板：红线 12。
- `textures/misc/white.png`：可能被包内自有引用消费，只提示不删除。
- 所有 Java 内部重构：不改变包内资源格式。

### 4.4 验证清单

- `./gradlew test checkArchitecture` 已通过。
- `ModernFormat65UpgradeTest`（6 个用例）：引用重写（含重复 pass）、`rotscale` 与自定义着色器引用保留、已适配包幂等、坏 JSON 保留并告警、原版 vsh 覆写删除、自定义命名空间同名文件保留、fsh/rotscale 旧接口告警。
