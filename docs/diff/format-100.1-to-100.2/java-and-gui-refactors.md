# 100.1 → 100.2：Java 与 GUI 重构

本边界 294 个 Java 文件全部在 `net/minecraft/client/`，没有资源包 JSON 的 schema 变化（全补丁 0 处 `fieldOf(`）。与资源包真正相关的是渲染管线与文本/粒子管线的重构；其余是 GUI 与集合实现的清理。

## 1. 文件分组

| 组 | 文件数 | +/− | 内容 |
|----|-------:|-----|------|
| `gui` | 188 | +1004/−968 | 界面状态抽取签名统一、Friends/社交界面、配方书、成就、报告、包选择、控制设置等 |
| `renderer` | 62 | +2131/−1806 | `RenderPipelines` 移动并动态化、OIT 管线集合删除、着色器管理、后处理、粒子/实体/方块渲染器、纹理图集 |
| `multiplayer` | 10 | +101/−55 | `ClientLevel`、`ClientPacketListener`、`ServerList`、`ServerStatusPinger`、聊天等 |
| 根目录 | 8 | +80/−28 | `Minecraft`、`Options`、`OptionInstance`、`KeyMapping`、`GameNarrator`、`ComponentCollector`、`PeriodicNotificationManager`、`StringSplitter` |
| `resources` | 5 | +10/−9 | `ClientPackSource`、`LanguageManager`、`FormattedBidiReorder`、`CuboidModelElement`、`SoundEventRegistrationSerializer` |
| `model` | 4 | +9/−9 | `HumanoidModel`、`ModelLayers`、`CubeListBuilder`、`PartDefinition`（集合实现清理） |
| `particle` | 4 | +63/−24 | `ParticleEngine`、`ParticleResources`、`SingleQuadParticle`、`SpriteSet` |
| `sounds` | 4 | +19/−20 | `SoundManager`、`SoundEngine`、`SoundBufferLibrary`、`ChunkedSampleByteBuf` |
| `data` | 3 | +8/−9 | `BlockModelGenerators`、`ModelTemplates`、`TextureMapping`（冰锥模板改名） |
| `server` | 2 | +4/−5 | `IntegratedServer`、`LanServerDetection` |
| 其他 | 4 | +10/−11 | `animation/AnimationDefinition`、`player/LocalPlayer`、`searchtree/SuffixArray`、`telemetry/ClientTelemetryManager` |

## 2. 渲染管线重构

- `renderer/RenderPipelines.java` 删除，`renderer/pipeline/RenderPipelines.java` 新增（1219 行）。同时新增 9 个 `renderer/pipeline/variant/*` 变体类与 `VariantValuesList`。
- 管线从「静态字段 + 可选管线列表」改为「静态预编译集合 + 按参数动态生成并缓存」：`ShaderManager` 不再区分 required/optional（`PendingResults` 去掉 `optionalPipelines` 与 `compiledOptionalPipelines`），并新增 `PipelineCompilationContext`（`OptionsRenderState` + multidraw 能力）。
- `renderer/oit/OitPipelineSet.java` 删除；OIT 的 depth-bounds/transmittance/accumulate 由 `OIT_*` snippet 与各管线的 modifier 直接组合。
- `renderer/PostChain.java`：`POST_PROCESSING_SNIPPET` 换成 `GLOBALS_SNIPPET` + `PrimitiveTopology.TRIANGLES`，后处理 pass 的着色器接口不变。
- 与资源包相关的两个变体：
  - `TextRenderPipelineVariant`（8 个变体，`affectedByFogAndLight` 见 [shader-defines.md](shader-defines.md)）。
  - `ParticleRenderPipelineVariant`（`opaque`、`translucent`、`weather`；`supportsOit` 与 `cull` 由变体决定）。

## 3. GUI：`extractRenderState` 签名统一

188 个 GUI 文件的主要变化是把「渲染状态抽取」的鼠标坐标从方法参数移到 `GuiGraphicsExtractor`：

```java
- public final void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a)
+ public final void extractRenderState(final GuiGraphicsExtractor graphics)
```

`graphics.mouseX()` / `graphics.mouseY()` 取代参数；`AbstractWidget`、`AbstractContainerScreen`、各类 Screen 与组件同步调整。Friends/社交界面（`gui/screens/friends` 12 个文件、`social` 7 个）与配方书、成就、报告、包选择界面都在这一批里。

这与资源包无关：GUI 纹理仍然按 id 加载，没有路径或 meta 变化。

## 4. 字体、粒子、声音与资源类

- `gui/font/GlyphRenderTypes`：GUI 文本管线改为 `RenderPipelines.text(new TextParameters(TextRenderPipelineVariant.GUI, null))`；`FontSet` 只是 `Sets.newHashSet()` → `new HashSet()`。字体定义 JSON 与图集未变。
- `particle/SpriteSet` 增加 `size()`，`ParticleResources` 实现它；`ParticleEngine`、`SingleQuadParticle` 调整渲染路径。粒子定义 JSON 未变。
- `resources/sounds/SoundEventRegistrationSerializer`：Guava 集合换成 JDK 集合；`sounds.json` schema 未变。
- `resources/ClientPackSource`：`SharedConstants.IS_RUNNING_IN_IDE` → `DevUtil.IS_RUNNING_IN_IDE`；包发现逻辑不变。
- `resources/model/cuboid/CuboidModelElement`：`Maps.newEnumMap` → `new EnumMap`；模型 element 的 codec 未变。
- `resources/language/LanguageManager`、`FormattedBidiReorder`：集合与文本方向实现清理；语言文件格式未变。

## 5. 与资源包格式的关系

- 0 处 `Codec` 字段增删：`BlockElement`、`BlockModelDefinition`、`TextureMetadataSection`、`FontDefinition`、`SoundEventRegistration`、图集与后处理配置都没有 schema 变化。
- 资源层真正需要迁移的只有两处：冰锥模板改名（[icicle-templates.md](icicle-templates.md)）与文本/粒子着色器的宏变化（[shader-defines.md](shader-defines.md)）。
- 其余变化（GUI、管线缓存、集合实现）只在客户端内部生效，旧包无需改动。
