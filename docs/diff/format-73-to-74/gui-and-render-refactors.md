# GUI、模型烘焙与其余内部重构

> 依据：`refer/diff/73.0-74.0.patch` 的 `gui/`（33 文件）、`model/`（5）、`resources/model/`（4）、`renderer/` 的 item/blockmodel 部分与根级文件。行号均为补丁行号。

## 1. GUI

| 变更 | 位置 | 说明 |
| --- | --- | --- |
| `AbstractContainerScreen` 新增 `SLOT_SPRITE = container/slot` 与抽象 `getSlotSpriteLocation()`/`getChestSlotsSpriteLocation()` | :1594-1596 | 通用槽位精灵早在 43 就存在；现在更多界面统一走它 |
| `AbstractMountInventoryScreen` 新增 `blit` 与抽象槽位方法 | :1060 起 | 坐骑类界面共用 |
| `HorseInventoryScreen` 实现 `CHEST_SLOTS_SPRITE`、`SLOT_SPRITE` | :1315 起 | 马鞍箱槽位 |
| 新增 `NautilusInventoryScreen` | :1579 起 | 读 `textures/gui/container/nautilus.png` 与 `container/slot/nautilus_armor_inventory.png`（两文件都是 74.0 新增的原版资产） |
| `AbstractButton.overrideRenderHighlightedSprite`、`CycleButton.SpriteSupplier`、`ImageButton` 构造重载、`StateSwitchingButton` 删除 sprites 字段 | components 7 文件 | 按钮精灵 API 重构 |
| `NowPlayingToast.renderToast(guiGraphics, font)` 改收字符串 | : | 与 `MusicToastDisplayState` 配套 |
| `AdvancementTabType`、`AbstractContainerScreen`、`CreativeModeInventoryScreen`、`LoomScreen`、`MerchantScreen`、`StonecutterScreen` 改用局部坐标变量 | screens | 纯重构，绘制结果不变 |
| `RecipeBookComponent` 新增抽象 `getFilterButtonTextures()`，`RecipeBookTabButton` 用 `selected` 代替 `isStateTriggered` | screens/recipebook | 纯重构 |
| `PackSelectionScreen` 把初始焦点移到 `setInitialFocus()` 覆写 | :1734-1753 | 搜索框为空时不再抢焦点 |

选项：`showNowPlayingToast` 布尔项改为 `musicToast` 枚举（新增 `MusicToastDisplayState`，:112 起；`Options`，:160 起），配置键从 `showNowPlayingToast` 变为 `musicToast`。这是客户端配置，不是资源包文件。

## 2. 模型烘焙内部重构

- `BakedQuad`（:3241 起）从 `int[] vertices` 改为 4 个 `Vector3fc position` + 4 个 packed UV `long`，并带 tintIndex/direction/sprite/shade/lightEmission。
- `FaceBakery`（:3531 起）重写：`PartCache.vector` 去重顶点、`UVPair.pack(sprite.getU, getV)`、`VertexInfo.select` 取代按面方向硬编码。
- `SimpleUnbakedGeometry`（:3989-4065）把 `bakeFace` 内联进循环；`ItemModelGenerator`（:3901-3934）去掉 `SpriteGetter` 重载。
- `ModelBaker` 新增 `missingBlockModelPart()` 与 `parts()`；`ModelBakery` 实现 `PartCacheImpl`（Guava `Interner`，:5702-5710）；`ModelManager.specialBlockModelRenderer()` 直接返回实例（:5712-5723）。
- `ModelBlockRenderer`（:3161-3240）改用 `bakedQuad.position(l)`；`BlockModelWrapper`（:4758-4806）、`MissingItemModel`、`SpecialModelWrapper`（:4872-4921，extents 改为 memoize）、`ItemStackRenderState`（:4808-4853）统一为 `Vector3fc[]`。
- `FaceInfo`（:2575-2729）从 int 常量改为 `Extent` 枚举 + record，方向映射改为 `EnumMap`。

这些都不改变模型 JSON 的字段或语义（Schema 变化只在 [block-model-schema.md](block-model-schema.md)）。

## 3. 渲染器与粒子

- `EntityRenderDispatcher`、`ItemInHandRenderer` 去掉 `ItemRenderer` 依赖；`BlockRenderDispatcher` 构造不再接收 special renderer 的 `Supplier`（详见 [atlas-and-fluid-rendering.md](atlas-and-fluid-rendering.md)）。
- `BlockMarker`、`BreakingItemParticle`、`TerrainParticle`（:2504 起）用 `sprite.atlasLocation().equals(...)` 判断，`TerrainParticle` 按图集选择渲染层。
- `RenderPipelines`、`RenderTypes`、`ItemBlockRenderTypes` 见上一子文档。
- `GpuWarnlistManager`（:2730 起）用 `StringBuilder.isEmpty()`。

## 4. 其它 Java

- `Minecraft`（:1 起）把 `perTickGizmos` 改为 `drainedLatestTickGizmos`；`IntegratedServer` 的 `processPacketsAndTick` 同步收集 gizmo。
- `MouseHandler`（:93 起）与 `MouseButtonEvent`/`MouseButtonInfo` 增加 `@MouseButton` 注解，注解保留策略从 SOURCE 改为 CLASS。
- `HumanoidModel`（:2166 起）的 `ArmPose` 增加 `affectsOffhandPose`；`SkeletonModel`（:2253 起）腿部立方体几何微调；`SpearAnimations`（:2284 起）角度 clamp 与缓动改写。
- `ClientLevel` 增加 `@UpdateFlags`；`ClientPacketListener`（:2401 起）用 `handleMountScreenOpen` 取代 `handleHorseScreenOpen`；`LocalPlayer`（:2537 起）删除 `USING_ITEM_SPEED_FACTOR`、跳跃时的飞行切换条件增加载具判断。
- `ModelPart.getExtentsForGui`、`UVPair` 改为 record 等几何 API 调整。

## 5. 对资源包的影响

除 [block-model-schema.md](block-model-schema.md) 与 [atlas-and-fluid-rendering.md](atlas-and-fluid-rendering.md) 记录的项外，本文件全部是引擎内部重构或新内容。鹦鹉螺界面与实体、音乐 toast 都是 74.0 的新增内容：按红线 12，项目不为它们生成或补齐任何素材，旧包缺文件时由原版默认资源兜底。
