# 格式 102.0 → 103.0（26.4-snapshot-7 → 26.4-snapshot-8）

> **证据基准**
> - 源码补丁：`refer/diff/102.0-103.0.patch`，5,715 行、93 个文件（83 改 + 8 增 + 2 删）、267 个 hunk、+1,953/−1,173；全部位于 `net/minecraft/client/`，不含 `assets/`，着色器资产只能从客户端 JAR 复核。
> - 客户端 JAR：26.4-snapshot-7（sha1 `b9839ca72b634b2fbf3f59eda7938b6110cf08f0`，42,349,690 字节）与 26.4-snapshot-8（sha1 `20d822c927fd9b3246f72b5af93b1e4f8e410d74`，42,514,822 字节）；两者 `version.json` 的 `pack_version` 分别为 `{"resource_major":102,"resource_minor":0,"data_major":126,"data_minor":0}` 与 `{"resource_major":103,"resource_minor":0,"data_major":127,"data_minor":0}`，发布时间 2026-11-03T13:08:56Z → 2026-11-10T14:20:05Z。
> - `assets/` 全量差分（11,987 → 11,989 个文件）：新增 3、删除 1、内容变化 12，全部在 `minecraft` 命名空间。
> - 补丁中没有 `ReportEnvironment` 版本串锚点。
> - 复核产物在 `build/stage/vrp103/`（gitignored）：两个客户端 JAR、按文件拆开的补丁。

## 核心结论

1. **terrain 顶点接口整体重写**：顶点属性全部消失，改为 `uniform usamplerBuffer TerrainVertexBuffer`（`RGBA32_UINT` texel buffer）加 `gl_VertexIndex` 在顶点着色器里解码。每个面 32 字节、烘焙面 128 字节；`chunksection.glsl` 的 UBO 增加 `ivec2 BufferStartOffsets`；`sample_lightmap.glsl` 新增 `vec2`（RG8_UNORM）重载并把 `ivec2` 重载从 `/256` 改为 `/255`。terrain 管线是必须编译成功的管线，资源加载失败会直接抛出。
2. **OIT 从多次采样改为单渲染通道 5 个子通道**：`DepthBoundsSampler`、`AccumulateSampler`、`Bins0`..`Bins3` 由 `sampler2D` 变为带 `input_attachment_index` 的 `subpassInput`，`sampleTransmittance` 去掉像素坐标参数，`normalizeDepth` 改用 `subpassLoad`。`OitRenderPassProvider` 删除，OIT 渲染通道改由 `RenderPassLayouts` 静态定义、`LevelRenderer` 构建。`oit.glsl` 被 15 个 core 程序包含，波及面很大。
3. **水遮罩改为独立目标并写入真实深度**：`rendertype_water_mask.fsh` 的输出由 `vec4 ColorModulator` 改为 `float gl_FragCoord.z`，目标由 `COLOR_DEPTH` 改为 `R32_FLOAT` 的 `WATER_MASK` 布局（`BlendFunction.MAX`）。terrain 的半透明变体新增 `CHECK_WATER_MASK` 定义与 `WaterMaskSampler`，片元里丢弃比水更远的像素。`core/blit_depth.fsh` 从 JAR 删除，`core/blit_depth_bounds.fsh` 新增，`BLIT_DEPTH` 管线删除。
4. **纹理提供者系统重构（内部）**：`TextureManager` 改为按 `TextureProvider` 管理每个纹理的生命周期（`prepareState`/`createTexture`/`dumpContents`/`releaseTexture`），新增 `ExternalTextureProvider`、`Base64TextureProvider2d`、`VanillaTextureProvider2d`；`TextureContents.load` 的参数从 `ResourceManager` 放宽为 `ResourceProvider`。对资源包没有契约变化：读取的仍是同一资源栈、同一 `.mcmeta` 元数据；Mojang 标志从 102.0 起就只读原版包，103.0 只是把它改写成 `VanillaTextureProvider2d`。
5. **语言文件**：`en_us` 8,766 → 8,770 键（+8/−4/6 改），`deprecated.json` 的 `removed` 472 → 475、`renamed` 165 不变。删除的 4 个音乐唱片描述键没有改名目标，属于「写了也不生效」的死键，不需要迁移。
6. **其余 Java 文件大多是引擎内部重构**：注册表 bootstrap 由 `Registry` 改为 `WritableRegistry`、`RegistryAccess` 改为 `HolderLookup.Provider`、命令建议上下文拆类、工具提示定位、调试环境属性界面、`UVPair` 打包顺序修正、流体与模型光照改走新的顶点写入口等。全补丁新增/删除行的字符串字面量里没有任何资源路径（唯一一处 `textures/misc/unknown_pack.png` 只是从常量变成 `PackIcon` 的构造参数），本次审阅也没有发现资源 Schema 的字段增删。
7. **当前实现**：`Shader103Upgrades`（`convert/modern`，包私有 final）已实现本节点的 terrain、OIT、水遮罩与死文件四类迁移，并接线到 `ModernPackUpgrades` 的 103.0 分支；`ModernFormat103UpgradeTest` 17 个用例覆盖。每个节点只按自己的版本判定，模组整体支持面不在本文档讨论范围内。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `102.0` → `103.0`（`26.4-snapshot-7` → `26.4-snapshot-8`） |
| 数据版本 | `data_major` 126 → 127（同一快照周期，资源格式与数据格式各自升号） |
| 补丁规模 | 93 文件 / 267 hunk / +1,953−1,173（5,715 行） |
| 文件分组 | renderer 41、gui 30、multiplayer 8、particle 3、resources 3、model 2、根 4（`Camera`/`KeyboardHandler`/`Minecraft`/`Options`）、color 1、player 1 |
| 新增文件 | `Base64TextureProvider2d.java`、`ExternalTextureProvider.java`、`VanillaTextureProvider2d.java`、`DebugEntryEnvironmentAttribute.java`、`DebugLineWithColorSwatchRenderer.java`、`DebugEnvironmentAttributeOptionsScreen.java`、`EnvironmentAttributeDebugRenderer.java`、`ClientSuggestionContext.java` |
| 删除文件 | `ClientSuggestionProvider.java`、`OitRenderPassProvider.java` |
| 资源包可见的资产 | 12 个变化文件、3 个新增、1 个删除（见 §1.1） |

### 1.1 资产差分

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `shaders/core/**` | 1（`blit_depth_bounds.fsh`） | 1（`blit_depth.fsh`） | 5（`oit_composite.fsh`、`oit_depth_bounds_cull.fsh`、`rendertype_water_mask.fsh`、`terrain.fsh`、`terrain.vsh`） |
| `shaders/include/**` | 0 | 0 | 4（`chunksection.glsl`、`oit_depth_sample.glsl`、`oit_sample.glsl`、`sample_lightmap.glsl`） |
| `lang/**` | 0 | 0 | 2（`en_us.json`、`deprecated.json`） |
| `textures/gui/sprites/friends/` | 2（`tab_focused.png` + `.mcmeta`） | 0 | 0 |
| 其他贴图 | 0 | 0 | 1（`textures/gui/realms/minigames.png`，纯美术） |

整个 `assets/minecraft` 净 +2：着色器一删一增相抵（`blit_depth.fsh` → `blit_depth_bounds.fsh`），净增的 2 个是 `friends/tab_focused.png` 与它的 `.mcmeta`；变化集中在 terrain 顶点接口、OIT 子通道与水遮罩三块。

## 2. 变更分类与红线判定

按 AGENTS.md 红线 12–15：只处理原版命名空间旧包既有内容的定义变更；增不处理、删无消费者、改不了就删、挪冲突删旧。

| 资产变化 | 类别 | 判定 |
|----------|------|------|
| `core/terrain.vsh` 改为 texel buffer 解码 | 改（着色器 ABI） | **必须迁移**：旧覆写声明 `Position`/`Color`/`UV0`/`UV2`，103.0 的管线不再提供这些顶点输入；terrain 是 required pipeline，失败会让整个资源重载抛异常（ShaderManager.java:211） |
| `include/chunksection.glsl` 增加 `BufferStartOffsets` | 改（UBO 结构） | **必须迁移**：旧覆写缺少字段时新 `terrain.vsh` 无法编译 |
| `include/sample_lightmap.glsl` 增加 `vec2` 重载 | 改（原版修正） | **必须处理**：包内旧覆写只有 `ivec2` 重载时，新 `terrain.vsh` 的 `vec2` 调用编译失败；补上缺失重载即可，不改变作者原有 `ivec2` 语义 |
| OIT 的 `oit_sample.glsl`/`oit_depth_sample.glsl`/`oit_composite.fsh`/`oit_depth_bounds_cull.fsh` 改子通道输入 | 改（着色器 ABI） | **必须迁移**：`sampler2D` + `texelFetch` 与 `subpassInput` + `subpassLoad` 不兼容；`sampleTransmittance` 的参数个数也变了 |
| `core/rendertype_water_mask.fsh` 输出 `float gl_FragCoord.z` | 改（着色器 ABI + 语义） | **改不了就删**：作者的自定义片元写的是颜色，无法推出等价深度；保留会向 `R32_FLOAT` 目标写颜色并被 terrain 当作深度比较，最坏是整片 terrain 消失，且目标格式不匹配的行为未知 |
| `core/blit_depth.fsh` 删除 | 删 | 无消费者（`BLIT_DEPTH` 管线删除），删除包内覆写 |
| `core/blit_depth_bounds.fsh` 新增 | 增 | 不处理，不创建（红线 12） |
| `friends/tab_focused.png` 新增 | 增 | 不处理；`tab_selected` 仍被 `WidgetSprites` 的第一个参数消费，不是改名 |
| `lang/en_us.json`、`lang/deprecated.json` | 增/改 | 不处理：删除的 4 个键没有改名目标 |
| `textures/gui/realms/minigames.png` | 改（美术） | 不处理 |
| Java：纹理提供者、OIT 通道、terrain 顶点构建、`WritableRegistry`、命令建议拆类、调试环境属性界面等 | 内部重构 | 与资源包格式无关，见 §2.1 |

### 2.1 Java 侧分组

- **terrain 顶点管线（12 文件）**：`SectionCompiler`、`SectionRenderDispatcher`、`ChunkSectionLayer`、`ChunkSectionsToRender`、`DynamicGpuData`、`TerrainRenderPipelineVariant`、`RenderPipelines`、`BindGroupLayouts`、`LevelRenderer`、`LevelTargetBundle`、`FeatureRenderDispatcher`、`WorldBorderRenderer`。
- **OIT 与水遮罩（5 文件）**：`RenderPassLayouts`、`OitStage`、`OitRenderPassProvider`（删）、`RenderTypes`、`LevelRenderer`（`LevelRenderer` 与 `BindGroupLayouts` 同时出现在 terrain 与 OIT 两组：分组按主题，不构成互斥划分）。
- **纹理提供者（19 文件）**：`TextureManager`、`TextureProvider`、`TextureProvider2d`、`TextureProviderMipped2d`、`TextureContents`、`TextureAtlas`、`CubemapTextureProvider`、`FaviconTexture`、`FontTexture`、`LoadingOverlay`、`MapTextureManager`、`PalettedTextureManager`、`SkinManager`、`SkinTextureDownloader`、`PackSelectionScreen`、`TitleScreen`、`Base64TextureProvider2d`（新）、`ExternalTextureProvider`（新）、`VanillaTextureProvider2d`（新）。
- **注册表 bootstrap（12 文件）**：`MenuScreens`、`BlockEntityRenderers`、`EntityRenderers`、`SpecialModelRenderers`、`ItemModels`、`ConditionalItemModelProperties`、`RangeSelectItemModelProperties`、`SelectItemModelProperties`、`ItemTintSources`、`ParticleResources`、`DebugScreenEntries`、`SpriteSources`。
- **命令建议（9 文件）**：`CommandSuggestions`、`ClientSuggestionContext`（新）、`ClientSuggestionProvider`（删）、`ClientPacketListener`、`CommonListenerCookie`、`ClientCommonPacketListenerImpl`、`ClientConfigurationPacketListenerImpl`、`ClientHandshakePacketListenerImpl`、`SessionSearchTrees`。
- **调试界面（10 文件）**：`DebugEnvironmentAttributeOptionsScreen`（新）、`DebugOptionsScreen`、`DebugScreenOverlay`、`DebugEntryEnvironmentAttribute`（新）、`DebugLineWithColorSwatchRenderer`（新）、`EnvironmentAttributeDebugRenderer`（新）、`DebugRenderer`、`KeyboardHandler`、`Options`、`Minecraft`。
- **GUI/输入/模型杂项（其余）**：`Camera`、`Gui`、`Tooltip`、`WidgetTooltipHolder`、`SlotWidget`、`CrafterSlotWidget`、`AnvilScreen`、`LanguageSelectScreen`、`CreateBuffetWorldScreen`、`AbstractGameRulesScreen`、`PresetFlatWorldScreen`、`PresetEditor`、`OptimizeWorldScreen`、`CreativeModeInventoryScreen`、`Hotbar`、`PresenceHandler`、`PlayerEntry`、`ContainerEventHandler`、`BreezeModel`、`UVPair`、`FluidRenderer`、`BlockModelLighter`、`ModelBlockRenderer`、`FreezingParticle`、`ParticleEngine`。

## 3. 子文档索引

| 文档 | 内容 |
|------|------|
| [terrain-vertex-buffer.md](terrain-vertex-buffer.md) | terrain 顶点包的解码契约、`chunksection.glsl`/`sample_lightmap.glsl` 的连带变化、失败模式、逐个文件的迁移判定与测试清单 |
| [oit-subpass-and-water-mask.md](oit-subpass-and-water-mask.md) | OIT 子通道布局与附件索引、四个 OIT 着色器的精确改写、水遮罩独立目标、`blit_depth` 的删除、迁移判定与测试清单 |

## 4. 迁移实现对比与完善方案

### 4.1 已落地的实现

| 项 | 状态 |
|----|------|
| 节点处置 | 只按 102.0 → 103.0 判定 |
| `ModernPackUpgrades` 103.0 分支 | 已存在：`} else if (major == 103 && minor == 0) { Shader103Upgrades.apply(workspace); }` |
| 103.0 专属迁移类 | `core/src/main/java/top/syshub/viarp/convert/modern/Shader103Upgrades.java` |
| 103.0 单测 | `core/src/test/java/top/syshub/viarp/convert/ModernFormat103UpgradeTest.java`（17 用例） |
| 全量校验 | `./gradlew test checkArchitecture` 通过 |
| 结论 | 完善：terrain、OIT、水遮罩与死文件四类都按本节点完成迁移 |

### 4.2 落地方式

`Shader103Upgrades.apply` 固定顺序：`migrateTerrainVertex` → `migrateChunkSection` → `migrateSampleLightmap` → `migrateOit` → `migrateWaterMask` → `removeBlitDepth` → `verifyOitContract`（自检放最后，才能看到前面各步的最终产物）。

- **terrain**：`terrain.vsh` 与原版逐字相同（空白归一化比较）→ 静默删除；已含 `TerrainVertexBuffer` → 不动；否则注入原版解码函数并改写 `main`，认不出的属性/宏/同名声明 → 删除并告警。
- **chunksection / sample_lightmap**：字段顺序符合原版布局才插入 `BufferStartOffsets`，否则删除并告警；`ivec2` 光照函数是原版 `/256` 表达式才改成 `/255` 委托，作者自定义实现保留并告警。
- **OIT**：按子文档的附件索引表把四个文件改成 `subpassInput`/`subpassLoad`，`texelFetch` 只接受 mip 0 且坐标可解析为当前片元像素；改不动就删除并告警。自检最后剥注释回扫整棵 OIT 树，仍有旧形态即删除并告警。
- **水遮罩**：与原版逐字相同 → 静默删除（红线 15）；作者改过 → 删除并告警（颜色输出到深度输出不可推导）。`terrain.fsh` 不改：`CHECK_WATER_MASK` 属「增」，按红线 13 用目标格式默认值。
- **死文件**：`core/blit_depth.fsh` 无消费者，删除并告警。

端到端复核（102 的原版 shader 树跑 103，再与 103 JAR 对比）：`chunksection.glsl`、`oit_sample.glsl`、`oit_depth_sample.glsl` 逐字节相同；`terrain.vsh`、`rendertype_water_mask.fsh`、`blit_depth.fsh` 按预期删除；`blit_depth_bounds.fsh` 属原版新增，不创建。

### 4.3 判定顺序（每个文件都要走完）

1. 路径是否精确等于 `assets/minecraft/shaders/...`（`UpgradeWorkspace.fold` 大小写折叠后逐字相等）？不是则不动、不告警。
2. 文件在 103.0 是否还有消费者（管线、include 闭包）？没有则删。
3. 能否按子文档的精确模式改写？能则原位改写，成功保持安静（红线 15）。
4. 不能改写且残留会导致编译失败？删除并告警，说明原版接管了什么（红线 13「改不了就删」）。
5. 不能改写但不会失败（只是视觉差异）？保留并告警，说明差异。

## 5. 观察项

- terrain 顶点包的位域（`-7` 偏移、`/15`、`unpackUnorm`）是原版在 Java 侧打包、GLSL 侧解包的私有约定，不是资源包字段；解码函数整体来自原版，迁移时不应重新推导。
- `gl_VertexIndex` 在索引绘制中等于索引值而不是顶点序号；原版用索引缓冲间接绘制，说明索引值就是顶点 id（观察，不作为迁移依据）。
- `UVPair` 的 `pack`/`unpack` 把 U/V 互换是内部打包顺序修正，模型 JSON 的 UV 语义不变。
- `SlotWidget` 16 → 18、`CrafterSlotWidget` 的 blit 尺寸、`BreezeModel` 盒重排、`FreezingParticle` 的滚转角、`FriendsOverlayTabButton` 的 `tab_focused`：GUI/模型内部，不涉及资源包格式。
- `LoadingOverlay` 的 Mojang 标志在 102.0 就已经只读原版包，103.0 只是改成 `VanillaTextureProvider2d`，不构成新行为。
- 未知点：「旧 `terrain.vsh` 保留时，缺少顶点输入是管线创建失败还是静默读零」没有在 26.4 运行环境实测；两种结果都不安全，迁移按最坏情况设计（改写或删除，不保留）。
