# 84.0 Java 与 GUI 重构

补丁 `refer/diff/83.0-84.0.patch`：316 文件（301 修改 + 9 新增 + 6 删除）、973 hunk、+4694/−4510，
全部在 `net/minecraft/client/`。以下是资源包相关的部分（其余是渲染管线内部整理）。

## 1 GUI 提取器拆分

- `gui/GuiGraphics.java` 删除（−1482），新增 `gui/GuiGraphicsExtractor.java`（+1479），
  屏幕代码的 `render*` 改名为 `extract*`（`Gui.java` 32 hunk、+106/−98；`gui/screens` 101 个文件、
  `gui/components` 58 个文件）。
- 纯 Java 结构变化：不读取任何新的资源文件，也不改变 GUI 贴图路径/sprite 名称。

## 2 物品渲染

- `renderer/entity/ItemRenderer.java` 删除（−107），逻辑并入 `renderer/feature/ItemFeatureRenderer.java`
  （+156/−58，2 hunk）。
- `ItemModel.submit` 去掉 `ItemDisplayContext` 参数；`SpriteId.wrap` 改用 `ItemFeatureRenderer.getFoilBuffer`。

## 3 方块与流体渲染

- `renderer/block/BlockRenderDispatcher.java` 删除（−84），由 `BlockModelResolver` 等承担。
- `renderer/block/LiquidBlockRenderer.java` 删除（−364），替换为新增的 `FluidRenderer.java`（+440）、
  `FluidModel.java`（+40）、`FluidStateModelSet.java`（+40）。流体模型仍来自资源包的
  `blockstates`/`models`，没有新格式。

## 4 模型几何表示

- `BakedQuad` 的 `SpriteInfo(sprite, layer, itemRenderType)` 改为
  `MaterialInfo(sprite, layer, itemRenderType, tintIndex, shade, lightEmission)`，
  `tintIndex`/`shade`/`lightEmission` 从 record 顶层收进材质信息；
  新增 `@MaterialFlags` 注解与常量 `FLAG_TRANSLUCENT = 1`、`FLAG_ANIMATED = 2`。
- `QuadCollection` 增加 `materialFlags` 惰性缓存、`computeMaterialFlags`、`hasMaterialFlag`。
- `SimpleModelWrapper` 去掉 `hasTranslucency` 字段，改为实现 `materialFlags()`。
- `ModelManager`/`ModelBakery`/`ModelBaker`/`FaceBakery`/`ItemModelGenerator` 等同步调整烘焙流程。

## 5 其他

- `gui/Font.java`：`Matrix4f` → `Matrix4fc`（只读矩阵，含 `GlyphVisitor.forMultiBufferSource`）。
- `gui/components/PlayerFaceRenderer` 删除，新增 `PlayerFaceExtractor`。
- `blockentity/state/CondiutRenderState` 拼写错误修正为 `ConduitRenderState`。
- `Camera`、`KeyboardHandler`、`MouseHandler`、`OptionInstance`、`ClientClockManager`、`IntegratedServer`
  各 1 个小改动。

## 6 资产侧

- 28 张幼年实体贴图重绘：`entity/wolf/*_baby.png`（26 张）与 `entity/piglin/zombified_piglin_baby.png`。
  尺寸不变，旧包覆写继续按同一路径/UV 生效。
- 8 个铜傀儡雕像 `items/*.json`（`transformation` 上移，见
  [item-models-and-special-renderers.md](item-models-and-special-renderers.md)）。
- `lang/en_us.json`：+1 键 `commands.time.rate`，无删除、无改值。

## 7 与资源格式的关系

- 全补丁唯一 Codec 字段变化是 `end_cube` 的 `effect`；没有加载器 JSON 结构的增删。
- 没有新的 `.mcmeta` 字段、图集来源、字体或声音注册格式变化。
- 因此除着色器删除外，84.0 对资源包是「直通」节点。
