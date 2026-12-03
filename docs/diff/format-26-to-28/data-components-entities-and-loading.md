# Format 26 → 28 子文档：数据组件化、实体/物品渲染、世界加载与语言键（24w07a → 24w09a）

本文档覆盖 [`refer/diff/26-28.patch`](../../../refer/diff/26-28.patch) 中除 GUI 背景与布局之外的全部 **56** 个客户端文件（第 3–7 组：`9 + 17 + 11 + 10 + 9`），说明物品堆 NBT 向 `DataComponents` 迁移、`ARGB32` 颜色重构、`Bogged` / 狼盔甲新内容、世界加载拆分及语言键变动对旧资源包的实际影响。

---

## 1. 物品属性与染色：NBT → `DataComponents` 与 `ARGB32` 等价重构（9 文件）

### 1.1 `ItemProperties`（五项物品谓词数据源替换）

[`ItemProperties.java`](../../../refer/diff/26-28.patch#L7676-L7809) 移除了全部 `CompoundTag` / `Tag` 读取，改为读取对应物品组件；资源包模型 JSON 中 `overrides` 的 `predicate` 键名与浮点语义完全不变：

- `custom_model_data`（[:7730-7734](../../../refer/diff/26-28.patch#L7730-L7734)）：从 `tag.getInt("CustomModelData")` 改为 `DataComponents.CUSTOM_MODEL_DATA`（默认 `CustomModelData.DEFAULT` 返回 `0` 强转 `float`）；
- `trim_type`（[:7714-7729](../../../refer/diff/26-28.patch#L7714-L7729)，以 `1.20.5` `ItemModelGenerators.TRIM_TYPE_PREDICATE_ID` 字节码实测确认为 `"trim_type"`）：改为直接读取 `DataComponents.TRIM` 中的 `trim.material().value().itemModelIndex()`（缺失返回 `Float.NEGATIVE_INFINITY`，不再需要世界 `RegistryAccess` 查找）；
- `compass` `angle`（[:7742-7745](../../../refer/diff/26-28.patch#L7742-L7745)）：改读 `DataComponents.LODESTONE_TARGET` 内的 `pos()`；
- `crossbow` `firework`（[:7771-7774](../../../refer/diff/26-28.patch#L7771-L7774)）：改为读取 `DataComponents.CHARGED_PROJECTILES` 检查是否含 `Items.FIREWORK_ROCKET`；
- `light` `level`（[:7782-7798](../../../refer/diff/26-28.patch#L7782-L7798)）：改读 `DataComponents.BLOCK_STATE`（`BlockItemStateProperties.get(LightBlock.LEVEL)`）除以 `16.0F`。

### 1.2 颜色打包、`ItemRenderer`、`FogRenderer`、`FireworkParticles` 与 `SoundManager`

- [`BlockColors.java`](../../../refer/diff/26-28.patch#L176-L208)：改用 `FastColor.ARGB32.color(...)` 与带满 Alpha 的有符号整型字面量（如 `14731036` → `-2046180` = `0xFFE0C684`、`2129968` → `-14647248`、`7455580` → `-9321636`），RGB 通道值完全一致。
- [`ItemColors.java`](../../../refer/diff/26-28.patch#L209-L329)：皮革装备、`FIREWORK_STAR`（`DataComponents.FIREWORK_EXPLOSION`）、药水/药箭（合并 `Items.TIPPED_ARROW` 至 `DataComponents.POTION_CONTENTS`）、染色地图（`DataComponents.MAP_COLOR`）全部迁往组件并通过 `ARGB32.opaque` 保持不透明 alpha；新增 `Items.WOLF_ARMOR` 在 `tintIndex == 1` 的染色注册（默认 `0` 透明不染色，属 1.20.5 新物品）。
- [`ItemRenderer.java`](../../../refer/diff/26-28.patch#L7308-L7334) / [`ModelBlockRenderer.java`](../../../refer/diff/26-28.patch#L7079-L7099)：顶点批量提交 `vertexConsumer.putBulkData(...)` 新增显式 `float alpha` 参数（方块调用传 `1.0F`，物品传递 `ARGB32.alpha(k) / 255.0F`）。
- [`ItemFrameRenderer.java`](../../../refer/diff/26-28.patch#L7288-L7307)：`hasCustomHoverName()` → `has(DataComponents.CUSTOM_NAME)`，渲染展示名条件不变。
- [`FogRenderer.java`](../../../refer/diff/26-28.patch#L6850-L6861)：`MobEffects.FIRE_RESISTANCE` 下的熔岩雾远边界由 `3.0F` 放宽至 `5.0F`（引擎参数，非资源文件）。
- [`FireworkParticles.java`](../../../refer/diff/26-28.patch#L6314-L6626)：烟花爆炸粒子从 `CompoundTag` / `ListTag` 改收 `List<FireworkExplosion>`，内部字段 `flicker` 重命名为 `twinkle`（并配合 `ClientLevel.createFireworks` 空列表走 `POOF` 粒子），不改变粒子 JSON 或纹理定义。
- [`SoundManager.java`](../../../refer/diff/26-28.patch#L7859-L7878)：`Component` 反序列化适配器补充 `RegistryAccess.EMPTY` 参数，`sounds.json` 格式不变。

---

## 2. 实体模型与新实体渲染层（17 文件）

- **1.20.5 新实体资产（红线 12 范畴，不补齐）**：
  - [`BoggedModel.java`](../../../refer/diff/26-28.patch#L6055-L6121)（新增）、[`LayerDefinitions.java`](../../../refer/diff/26-28.patch#L6145-L6164)、[`PartNames.java`](../../../refer/diff/26-28.patch#L6165-L6174)、[`SkeletonModel.java`](../../../refer/diff/26-28.patch#L6122-L6144) 与泛型化的 `SkeletonRenderer` / `BoggedRenderer` / `StrayRenderer` / `WitherSkeletonRenderer`（[:7257-7287](../../../refer/diff/26-28.patch#L7257-L7287)、[:7335-7377](../../../refer/diff/26-28.patch#L7335-L7377)、[:7378-7402](../../../refer/diff/26-28.patch#L7378-L7402)、[:7403-7431](../../../refer/diff/26-28.patch#L7403-L7431)）：抽出 `SkeletonModel.createDefaultSkeletonMesh` 供复用，Bogged 在 `64×32` 网格上追加随剪菇隐藏的 `mushrooms` 子部件（搭配新增的 `bogged.png` / `bogged_overlay.png`）。既有骷髅/流浪者/凋灵骷髅纹理与模型层级不变。
  - [`WolfArmorLayer.java`](../../../refer/diff/26-28.patch#L7586-L7675) 与 [`IronGolemCrackinessLayer.java`](../../../refer/diff/26-28.patch#L7548-L7585)：狼盔甲增加支持染色的 `animalArmorItem.getOverlayTexture()` 与按 `Crackiness.WOLF_ARMOR` 绘制的 `textures/entity/wolf/wolf_armor_crackiness_{low,medium,high}.png`；`Crackiness.Level` 枚举由实体层迁往 `world.entity.Crackiness`，铁傀儡既有 3 档裂纹路径与逻辑不变。
- **既有实体的组件与代码清理**：
  - [`HorseArmorLayer.java`](../../../refer/diff/26-28.patch#L7470-L7501) / [`HumanoidArmorLayer.java`](../../../refer/diff/26-28.patch#L7502-L7547)：分别改用 `DyedItemColor.getOrDefault(itemStack, -6265536)` 与 `itemStack.get(DataComponents.TRIM)`，贴图路径完全不变。
  - [`CustomHeadLayer.java`](../../../refer/diff/26-28.patch#L7432-L7469) / [`BlockEntityWithoutLevelRenderer.java`](../../../refer/diff/26-28.patch#L6700-L6795)：头颅与盾牌分别改读 `DataComponents.PROFILE`（支持异步 `ResolvableProfile.resolve()`）、`DataComponents.BANNER_PATTERNS` 与 `DataComponents.BASE_COLOR`；[`BannerRenderer.java`](../../../refer/diff/26-28.patch#L7100-L7179) 与 [`DecoratedPotRenderer.java`](../../../refer/diff/26-28.patch#L7180-L7244) 改接 `BannerPatternLayers` / `PotDecorations`，图集与贴图路径不变。
  - [`AnimationDefinition.java`](../../../refer/diff/26-28.patch#L153-L175)：`Lists.newArrayList()` 替换为 `new ArrayList()`，纯代码清理。

---

## 3. 容器、书本、快捷栏与网络杂项（`11 + 9 = 20` 文件）

- **书本与容器 UI 组件化**：
  - [`BookEditScreen`](../../../refer/diff/26-28.patch#L3677-L3779)、[`BookViewScreen`](../../../refer/diff/26-28.patch#L3780-L3960)、[`LecternScreen`](../../../refer/diff/26-28.patch#L4042-L4060)：改为读写 `DataComponents.WRITABLE_BOOK_CONTENT` / `DataComponents.WRITTEN_BOOK_CONTENT`（`BookAccess` 从接口收口为记录包装，[`BookAccess.fromItem`](../../../refer/diff/26-28.patch#L3947-L3958) 对未知物品返回 `null`），背景改调 `renderTransparentBackground`，`textures/gui/book.png` 绘制坐标不变；
  - `AbstractContainerScreen` / `AnvilScreen` / `CartographyTableScreen` / `CreativeModeInventoryScreen` / `LoomScreen` / `ClientBundleTooltip` / `ClientTooltipComponent` / `Hotbar`（`ItemStack.OPTIONAL_CODEC`）全部切换为组件 API，不涉及容器背景或精灵图路径变动。
- **网络、方块实体拷贝与杂项**：
  - [`Minecraft.addCustomNbtData`](../../../refer/diff/26-28.patch#L63-L85)：Ctrl+中键复制方块实体改为 `blockEntity.removeComponentsFromTag` + `applyComponents` + `DataComponents.LORE`；
  - `ClientLevel`、`ClientPacketListener`、`ItemInHandRenderer`、`ClientChunkCache`、`ClientConfigurationPacketListenerImpl`、`ClientHandshakePacketListenerImpl`、`SectionRenderDispatcher` 与 `ReportEnvironment`（版本锚点 `24w07a → 24w09a`）均为包重排或数据组件签名适配。

---

## 4. 世界加载、拦截点对照与语言键变化（10 文件）

- **世界加载与低磁盘警告**：[`WorldOpenFlows`](../../../refer/diff/26-28.patch#L5744-L5969) 与 `QuickPlay` / `GameConfig` 将 `checkForBackupAndLoad` 拆分为 `openWorld` / `openWorldLoadLevelData` / `openWorldCheckVersionCompatibility` / `openWorldLoadLevelStem` / `openWorldCheckWorldStemCompatibility` / `openWorldLoadBundledResourcePack` / `openWorldCheckDiskSpace` / `openWorldDoLoad`；其中 [`loadBundledResourcePack`](../../../refer/diff/26-28.patch#L5955-L5965) 对世界内 `resources.zip`（`LevelResource.MAP_RESOURCE_FILE`）推送至 `DownloadedPackSource` 的调用完全未变，本模组服务器包/本地包/菜单确认重载三个拦截点不受影响。[`IntegratedServer`](../../../refer/diff/26-28.patch#L7810-L7858) 与 [`SystemToast`](../../../refer/diff/26-28.patch#L1130-L1192) 接入低磁盘与区块读写失败通知。
- **语言键变动明细（均属纯新增键或未消费标题键统一，不破坏旧包）**：
  - 新增背景模糊设置键：`options.accessibility.menu_background_blurriness`、`options.accessibility.menu_background_blurriness.tooltip`（[`Options.java`](../../../refer/diff/26-28.patch#L116-L125)）；
  - 新增系统提示与低磁盘警告键：`chunk.toast.lowDiskSpace`、`chunk.toast.lowDiskSpace.description`、`chunk.toast.loadFailure`、`chunk.toast.saveFailure`、`chunk.toast.checkLog`（[`SystemToast.java`](../../../refer/diff/26-28.patch#L1157-L1176)）；`selectWorld.warning.lowDiskSpace.title`、`selectWorld.warning.lowDiskSpace.description`（[`WorldOpenFlows.java`](../../../refer/diff/26-28.patch#L5940-L5941)）；
  - 统一 `ExperimentsScreen` 构造标题：[`ExperimentsScreen.java`](../../../refer/diff/26-28.patch#L5685-L5703) 移除原本只传给 `super(...)` 而未在顶栏展示的 `experiments_screen.title`，改为统一使用既有的 `selectWorld.experiments`。
