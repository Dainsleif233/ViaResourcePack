# Java 与纹理重构：64 → 65

本文件是 [README.md](README.md) 的子文档，记录 25w31a（格式 65.0）的 430 个 Java 文件里与资源包关系较远的内部改动，并说明为什么它们不构成新的资源格式迁移点。后处理与着色器的接口变化见 [post-effect-and-shaders.md](post-effect-and-shaders.md)。

## 1. 文件分组

430 个文件 = 359 修改 + 63 新增 + 8 删除，全部在 `net/minecraft/client/` 下（路径省略该前缀）：

| 分组 | 数量 | 主要文件 |
|---|---|---|
| 渲染器 | 218 | `renderer/entity/**`（各类渲染器改为提交节点）、`renderer/SubmitNodeStorage`（新增 295 行）、`renderer/EntityRenderDispatcher`（324 行）、`renderer/texture/**`、`renderer/PostChain`/`PostPass`、`renderer/debug/**` |
| GUI | 117 | `gui/components/DebugScreenOverlay`（706 行）、`gui/screens/debug/DebugOptionsScreen`（新增 317 行）、`gui/components/debug/DebugScreenEntryList`（新增 195 行）、`gui/render/state/**`、`gui/font/**`、`gui/screens/**` |
| 模型 | 45 | `model/geom/LayerDefinitions`（516 行）、`model/CopperGolemModel`（新增 294 行）、`model/HumanoidArmorModel`（删除）等 |
| 资源与图集 | 12 | `resources/AtlasManager`（新增 178 行）、`resources/MaterialSet`、`resources/ClientPackSource`、`resources/SpriteResourceLoader`、`resources/SpriteContents`、`resources/Material`、`resources/TextureAtlasHolder`（删除）、`resources/AtlasSet`（删除）等 |
| 多人 | 10 | `multiplayer/**` |
| 数据生成 | 4 | `data/**` |
| 粒子 | 4 | `particle/**` |
| 动画 | 3 | `animation/definitions/CopperGolemAnimation`（新增 1357 行）等 |
| 声音 | 2 | `sounds/SoundEventRegistrationSerializer` 等 |
| 主入口与服务器 | 4 | `Minecraft`（209 行）、`main/**`、`server/**` |
| 其他顶层 | 11 | `Options`、`OptionInstance`、`KeyMapping`、`KeyboardHandler`、`MouseHandler`、`User`、`GameNarrator`、`ToggleKeyMapping`、`player/**`、`profiling/**` |
| **合计** | **430** | |

## 2. 图集与纹理管理器

65.0 把原先分散的图集/纹理持有者合并为一个 `AtlasManager`（`resources/AtlasManager.java`，新增 178 行，实现 `MaterialSet`）：

- `KNOWN_ATLASES` 共 13 个；GUI 图集附加 `GuiMetadataSection.TYPE`；blocks 图集建 mipmap，particles 不建。
- 删除 `TextureAtlasHolder`、`AtlasSet`、`GuiSpriteManager`、`MapDecorationTextureManager`、`PaintingTextureManager`。
- `SpriteContents` 的构造签名改为 `(ResourceLocation, FrameSize, NativeImage, Optional<AnimationMetadataSection>, List<WithValue<?>>)`；`metadata()` 改为 `getAdditionalMetadata(MetadataSectionType<T>)`。
- `SpriteResourceLoader.create(Set<MetadataSectionType<?>>)` 改用 `getTypedSections`。
- `Material.sprite()` 删除，改为 `MaterialSet.get(material)`。

这些是 Java 侧的持有关系整理：图集定义文件（`atlases/*.json`）的 schema、纹理路径和 `.mcmeta` 的解析字段没有变化，旧包的图集配置仍然有效。

## 3. 字体

新增 `resources/GlyphSource`；`FontSet`、`FontManager`、`BitmapProvider`、`UnihexProvider` 的 `bake(Function)` 改为 `bake(GlyphStitcher).stitch(...)`。这是烘焙接口的重构；字体 provider 的 JSON 字段（含 `unihex` 的 `size_overrides`）没有在本边界增删。注意：`size_overrides` 变成可选是 58 → 59 的变化（[03.md:646](../../research/resource-pack-versions/03.md)），不属于 65，不要写进本边界的迁移。

## 4. 渲染提交节点

实体渲染器大量改为「收集提交节点」的形态：`SubmitNodeStorage`（新增）、`EntityRenderDispatcher`、`EnderDragonRenderer` 以及 `renderer/entity/**` 的 218 个文件。这影响渲染代码，不改变包内模型、纹理或 `.mcmeta` 的格式。

## 5. 模型、粒子与动画

- `LayerDefinitions` 516 行：新增铜傀儡与铜傀儡雕像的模型层，删除 `HumanoidArmorModel`。
- 新增 `CopperGolemModel`（294 行）与 `CopperGolemAnimation`（1357 行），属于铜器时代新内容。
- 粒子与动画定义只是跟随新实体的内部注册。

这些都不需要旧包迁移；新实体由原版默认资源提供。

## 6. 声音

`SoundEventRegistrationSerializer` 只把 `Validate.notNull(type2, "Invalid type", ...)` 换成 `Objects.requireNonNull(type2, "Invalid type")`。`sounds.json` 的 schema 不变，旧包的声音事件注册仍然有效。

## 7. 调试选项的序列化

`DebugScreenEntryList` 新增 `SerializedOptions` CODEC（195 行），并新增 `DebugOptionsScreen`、改动 `DebugScreenOverlay`。这些数据写入 `options.txt`，不是资源包内容。全补丁中 `fieldOf`/`Codec` 的命中只有这里的调试序列化与新增 `CopperGolemStatueSpecialRenderer` 的 `MAP_CODEC`。

## 8. pack.mcmeta 相关的 Java 侧

`ClientPackSource` 的补丁改用 `PackMetadataSection.CLIENT_TYPE` 与 `minorRange()`；`DownloadedPackSource` 改用 `Pack.readPackMetadata(..., packFormat, PackType.CLIENT_RESOURCES)`。这是 65 起 `min_format`/`max_format` 的读取方式，本项目的 `PackMetadata` 已按两代声明解析并在写出时选择旧整数或 `[major, minor]` 数组（见 [README.md](README.md) 第 2.4 节）。

## 9. 与资源格式的关系

- `post_effect`、`atlases`、`blockstates`、`items`、`sounds.json` 以及字体 provider 的 Codec 没有字段增删（后处理顶点接口的变化属于着色器源码层面，见另一份子文档）。
- 语言文件只增键、改值；`deprecated.json` 的 `removed` 追加 `narrator.loading.done`、`gamerule.spawnChunkRadius`、`gamerule.spawnChunkRadius.description`、`options.invertMouse`。
- 因此 65.0 从资源格式角度的迁移点只有后处理着色器接口与 `pack.mcmeta` 代际；其余都是内部重构。
