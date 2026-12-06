# 渲染器重构与其它内部改动

本节点 412 个文件里除物品模型字段（[item-model-transformation.md](item-model-transformation.md)、[special-renderers.md](special-renderers.md)）以外的改动。结论先行：**没有资源路径、图集、着色器文件、字体/声音/语言 Schema 的变化**，都是 Java 侧的类型搬移与管线重构。

## 1 包拆分与类型搬移

补丁里被改写的 `package` 声明（按出现次数）：

| 新包 | 数量 | 来源 |
| --- | --- | --- |
| `net.minecraft.client.renderer.state.level` | 12 | `renderer/state`（关卡级渲染状态） |
| `net.minecraft.client.renderer.state.gui` | 11 | `renderer/state` / `gui/render/state` |
| `net.minecraft.client.renderer.state.gui.pip` | 9 | `gui/render/state/pip` |
| `net.minecraft.client.resources.model.cuboid` | 11 | `resources/model`（立方体几何、面、元素、ItemModelGenerator、ItemTransform） |
| `net.minecraft.client.resources.model.sprite` | 7 | `resources/model`（AtlasManager、Material、MaterialBaker、SpriteGetter、SpriteId、TextureSlots） |
| `net.minecraft.client.resources.model.geometry` | 4 | `resources/model`（BakedQuad、QuadCollection、UnbakedGeometry） |
| `net.minecraft.client.renderer.block.dispatch` + `.multipart` + `.properties` + `.properties.select` + `.properties.conditional` | 11+6+3+3 | `renderer/block/model` 及其子包 |

这些都是同一 JVM 类型换包，资源包不可见；文件路径（`assets/...`）与 JSON Schema 不变。

## 2 GUI 渲染

- `gui/render/GuiRenderer`、`GuiRenderState`、`render/state/*`、`render/pip/*`（旗帜、书、实体、告示牌、皮肤、超大物品等 picture-in-picture 渲染器）：把 GUI 绘制改成「收集 render state → 统一提交」。
- `GuiGraphics`/`Gui`：blit、文本、物品的提交路径随之调整。
- `RenderPipelines`/`RenderType`：GUI 相关管线重组（部分管线的 depth 设置调整）。
- 字符串字面量差分里没有任何 `textures/` 路径变化；GUI 贴图 ID 不变。

## 3 方块模型管线

- `BlockModel` 从具体类变成接口；新增 `SpecialBlockModelWrapper`、`BlockStateModelWrapper`、`CompositeBlockModel`、`ConditionalBlockModel`（补丁 `:9276`、`:9318`、`:9359` 的 record 带 `Optional<Transformation>`）。
- 方块状态的旋转/变换改用 `Transformation` 表达（`BlockModelRotation`）。
- **没有新的方块模型 JSON 字段**：`"transformation"` 的 6 次出现全在物品模型 codec；粒子/图集/纹理槽的读取不变。

## 4 粒子

- `SingleQuadParticle.Layer` 新增 `ITEMS`。
- `BreakingItemParticle`、`BlockMarker` 根据 `sprite.atlasLocation() == TextureAtlas.LOCATION_BLOCKS` 选择 `TERRAIN` 或 `ITEMS` 层。
- `ParticleEngine` 的贴图/描述加载拆到 `ParticleResources`。
- 粒子定义 JSON（`particles/*.json`）的字段与纹理列表格式不变。

## 5 实体模型

- `model/animal/{armadillo,equine,goat,panda}`、`model/object/book/BookModel`、`model/object/statue/CopperGolemStatueModel`、`LayerDefinitions`：盒体坐标与部件调整。
- 补丁里 `LayerDefinition.create` 的变化只有类改名（`AbstractEquineModel` → `BabyHorseModel`，`:4263-4264`）与一处不变的 `64×32`（`:12900` → `:13199`）⇒ **没有贴图画布尺寸变化**。

## 6 数据生成器

- `data/models/BlockModelGenerators`、`ItemModelGenerators`、`ItemModelUtils`、`ModelTemplates`：生成上述 `transformation` 与新 special 字段；这是姿态数值的权威来源。
- `data/AtlasProvider`：图集内容微调，不改变资源包侧的图集定义路径。

## 7 无资源包语义的其它改动

- `Camera`、`FramerateLimiter`、`Minecraft`、`Options`、`ClientPacketListener`：内部 API 调整。
- `color/`（4 个文件）：方块/草色 tint 的接口调整。
- 语言键：`lang/en_us.json` 与 `lang/deprecated.json` 在 JAR 里都变了（大量内部键重命名/删除，另有 `selectWorld.backupRequiredTooltip` 的引用在 `refer/diff/82.0-83.0.patch:3515` 被删除）；语言键不是资源包定义变更，旧包里的同名键只是没人使用，无需迁移。
