# Java 侧重构：GUI、特殊渲染器、实体状态与数据生成

本边界的 276 个文件中，除物品模型与装备目录外全部是 Java 重构，不改变任何资源文件的路径或 schema。

## 1 GUI 滚动区抽取

- 新增 `AbstractScrollArea`（补丁 :9675 起）：滚动量、滚动条精灵 `widget/scroller`/`widget/scroller_background`、`mouseScrolled`/`mouseDragged`。
- `AbstractScrollWidget` 删除；`AbstractContainerWidget`、`AbstractTextAreaWidget`、`AbstractSelectionList`、`ObjectSelectionList`、`MultiLineEditBox`、`FittingMultiLineTextWidget` 等改为继承 `AbstractScrollArea`。
- 各屏幕（`CreateFlatWorldScreen`、`StatsScreen`、`GameModeSwitcherScreen`、`CreativeModeInventoryScreen`、`LoomScreen`、`KeyBindsList`、`TransferableSelectionList`、`ChatSelectionScreen`、`SocialInteractionsScreen`、`TelemetryEventWidget`、`WorldSelectionList` 等）只是跟随新基类调整。
- 资源侧零变化：`widget/scroller` 等精灵在 43a 已存在。

## 2 特殊渲染器

- 13 个新类在 `client/renderer/special/`：`BannerSpecialRenderer`、`BedSpecialRenderer`、`ChestSpecialRenderer`、`ConduitSpecialRenderer`、`DecoratedPotSpecialRenderer`、`ShieldSpecialRenderer`、`ShulkerBoxSpecialRenderer`、`SkullSpecialRenderer`、`TridentSpecialRenderer`、`NoDataSpecialModelRenderer`、`SpecialModelRenderer`、`SpecialModelRenderers`。
- items 定义以 `minecraft:special` 引用它们（45a 共 67 处、63 个物品）。
- 方块实体渲染器（`ChestRenderer`、`BedRenderer`、`ShulkerBoxRenderer`、`SkullBlockRenderer`、`BannerRenderer`、`DecoratedPotRenderer`、`VaultRenderer` 等）改为复用这些渲染器或改收 `EntityModelSet`。

## 3 实体 render state 与模型

- 22 个 `*RenderState` 文件、17 个 `layers` 文件、34 个实体渲染器文件：把装备/手持物品从直接渲染改为写入 render state，再由 `ItemStackRenderState` 统一渲染。
- `HumanoidModel`、`PlayerModel`、`DrownedModel`、`SkeletonModel`、`EntityModelSet` 跟随调整。
- `ItemStackRenderState` 取代 `BakedModel` 的 overrides 查询：`ItemModelResolver` 解析 items 定义，`ItemModel` 树在 `update` 时写入状态。

## 4 数据生成器与装载器

- `client/data/models/`：`ItemModelGenerators` 生成 items 定义，`EquipmentAssetProvider` 输出到 `equipment/`。
- `client/data/models/blockstates/` 10 个文件：blockstate 生成器改用 `Condition`/`Selector`/`VariantProperties` 的新模型。
- `client/resources/model/`：`ModelBakery`、`ModelDiscovery`、`ModelGroupCollector`、`SimpleBakedModel`、`SpriteGetter`、`ResolvableModel`、`ItemStackModelLoader`、`EquipmentAssetManager` 等重组；`BuiltInModel`、`SpecialModels`、`ItemModel`、`EquipmentModelSet` 删除。

## 5 其他

- `ClientBootstrap`、`Minecraft`、`Main`：资源与启动装配。
- `ClientChunkCache`、`ClientPacketListener`：网络/区块缓存。
- `BreakingItemParticle`：破坏粒子改用物品渲染状态。
- `LocalPlayer`、`BlockEntityWithoutLevelRenderer`（删除）、`ItemModelShaper`（删除）等零散调整。
