# GUI、渲染器与其余 Java（format 44 → 45）

> 依据 `refer/diff/44-45.patch` 中除元数据与物品模型两组以外的文件，行号为补丁行号。这些改动都不改变资源文件的读取方式，记录在此是为了说明「为什么不需要迁移」。快照与结论见 [README.md](README.md)。

## 1 GUI 与配方书

- `Gui`：空氧气泡延迟 `EMPTY_AIR_BUBBLE_DELAY_DURATION` 4 → 1，`getEmptyBubbleDelayDuration` 同步由 `i != 0 && bl ? 4 : 0` 改为 `? 1 : 0`。纯视觉节奏。
- `BundleMouseActions`（`client/gui/`）：鼠标动作增加 `ClickType.PICKUP` 分支（整捆拿起）。
- 配方书：`RecipeButton.collection` 初始化为 `RecipeCollection.EMPTY`，新增 `allRecipesHaveSameResultDisplay` 字段与同名静态判断（逐个 `ItemStack.isSameItemSameComponents` 比较展示结果）；分支条件从 `this.collection.hasSingleResultItem() && this.hasMultipleRecipes()` 改为 `this.hasMultipleRecipes() && this.allRecipesHaveSameResultDisplay`。`OverlayRecipeComponent` 同步。
- `AbstractSignEditScreen` 改用 `AbstractSignRenderer.getDarkColor`。

## 2 告示牌渲染器抽取

新增 `AbstractSignRenderer`（补丁 :789，128 行），`SignRenderer`（:1085）与 `HangingSignRenderer`（:969）改为继承它，共享 `renderInHand`、`getDarkColor` 与模型创建。纯重构，贴图路径不变。

## 3 实体渲染器

- `CreakingRenderer`：阴影半径 0.7 → 0.6；`creaking instanceof CreakingTransient && deathAnimationState.isStarted()` 改为 `creaking.isTearingDown()`；`creakingTransient.hasGlowingEyes()` 改为 `creaking.hasGlowingEyes()`。`EntityRenderers` 不再注册 `CREAKING_TRANSIENT`。
- `AbstractSkeletonRenderer` 新增 `getArmPose`（持弓且主手时 `ArmPose.BOW_AND_ARROW`），`SkeletonRenderer` 删除同名方法。
- `VillagerProfessionLayer` 的 `hat` 解析断点见 [texture-metadata-and-loading.md](texture-metadata-and-loading.md) §3。

## 4 玩家与皮肤

- `SkinManager` 不再持有 `TextureManager`：`skinCache` 的值类型从 `CompletableFuture<PlayerSkin>` 改为 `CompletableFuture<Optional<PlayerSkin>>`，失败时 `handle` 记 `Failed to load texture for profile{}` 并返回 `Optional.empty()`；`PlayerInfo` 同步。
- `HttpTexture` 删除，下载与注册拆到 `SkinTextureDownloader`（见 [texture-metadata-and-loading.md](texture-metadata-and-loading.md) §5）。
- `LocalPlayer`：疾跑抑制条件 `this.isUsingItem() && !this.isPassenger()` 增加 `&& !this.isUnderWater()`；`isFallFlying() || isPassenger()` 改为 `isFallFlying() || isPassenger() && !this.isRidingCamel()`，新增 `isRidingCamel()`。

## 5 其余工具类

- `KeyMapping.get(String)`：静态查 `ALL` 表，供 `keybind_down` 的 codec 校验使用。
- `ShaderManager`：预编译列表 `List` → `Set`（同一程序被多个后处理链引用时只编译一次）。
- `LevelRenderer`：`viewArea.repositionCamera` 改用 `gameRenderer.getMainCamera()` 的相机实体（原来取 `getCameraEntity()`）。
- `ItemInHandRenderer`：抽出手臂挥动 `swingArm`，`BUNDLE` 分支复用。
- `TextureSlots`：同名 `value`/`reference` 互相删除（后写的胜），修掉同一槽位同时存在两种定义时的覆盖顺序问题。
- `PartDefinition` 改用 `Stream.toList()`。

## 6 是否需要迁移

全部为 Java 内部行为，没有路径、字段或边车的定义变更，因此红线 13/14 下不产生迁移规则。项目 `IntermediatePackUpgrades` 也没有 `case 45`，与这一判断一致。
