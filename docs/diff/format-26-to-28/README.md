# Format 26 → 28 源码级变更分析（24w07a → 24w09a）

本文档基于反混淆源码补丁 [`refer/diff/26-28.patch`](../../../refer/diff/26-28.patch)（**132 个客户端类文件**：128 个修改 + 2 个新增 + 2 个删除，共 **7879 行** diff，全部位于 `net/minecraft/client/**`），结合本地 `1.20.3` / `1.20.5` 客户端 JAR 资产与字节码实证，系统梳理 Minecraft 资源包格式从 **Format 26**（`24w06a` – `24w07a`）跃迁至 **Format 28**（`24w09a` 起）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `24w07a` → `24w09a` 为锚点确认（[补丁 :6309-6310](../../../refer/diff/26-28.patch#L6309-L6310)）。本边界实际横跨 `24w08a` + `24w09a` 两个快照；资源包格式 `27` 从未随任何发行版发布（`24w08a` 仍为 26，`24w09a` 直接升至 28），故格式链上 26 → 28 相邻。*

**核心结论**：
1. **GUI 背景系统重构（本 patch 唯一资源包语义变化，B 类消费者变更：判定不迁移并留痕）**：`Screen.renderDirtBackground` 体系整体退役——`textures/gui/options_background.png` 与 `textures/gui/light_dirt_background.png`（`16×16` 不透明 `alpha=255` 平铺贴图）的**全部原版消费者被移除**，替换为「`renderPanorama`（全景）+ `renderBlurredBackground`（`shaders/post/blur.json` 独立 `PostChain`，强度 = 新选项 `menuBackgroundBlurriness`）+ `renderMenuBackground`（新纹理 `textures/gui/menu_background.png`，`16×16` 均匀 `rgba(0,0,0,64)` 半透明叠加）」三层结构；列表背景改用 `textures/gui/menu_list_background.png`（`16×16` 均匀 `rgba(0,0,0,112)`），滚动条底槽新增 `widget/scroller_background`（`6×32` nine-slice）。旧包对两个退役纹理的覆写成为**无消费死文件，不阻断加载**；新纹理与旧泥土纹理在渲染混合模式及功能上不等价，不能机械迁移。详见 [gui-background-system.md](gui-background-system.md)。
2. **物品模型属性全面 DataComponents 化（零资源包文件格式变化）**：[`ItemProperties`](../../../refer/diff/26-28.patch#L7677-L7809) 中 `custom_model_data` / `trim_type`（`ItemModelGenerators.TRIM_TYPE_PREDICATE_ID`） / `compass`（`angle`） / `crossbow`（`firework`） / `light`（`level`）五项判定全部从 ItemStack NBT 改读 `DataComponents`（`CUSTOM_MODEL_DATA` / `TRIM` / `LODESTONE_TARGET` / `CHARGED_PROJECTILES` / `BLOCK_STATE`）——**资源包模型 overrides/predicates 键名与数值语义不变**，变化位于存档/物品栈内部编码，旧包 `assets/*/models/**` 无需修改。
3. **实体模型、染色组件化与渲染层（零既有资产路径破坏）**：`ItemColors` / `BlockColors` 改读数据组件并统一 `FastColor.ARGB32` 打包（颜色计算逐值等价）；`ItemRenderer` / `ModelBlockRenderer` 的 `putBulkData` 传递 alpha 通道；`FireworkParticles`、`BannerRenderer`、`DecoratedPotRenderer`、`CustomHeadLayer`、`HorseArmorLayer`、`HumanoidArmorLayer`、`Hotbar`、`BookEditScreen` / `BookViewScreen` 等全部迁往组件 API；`WolfArmorLayer`（染色 overlay + `wolf_armor_crackiness_{low,medium,high}.png`）与 `BoggedModel`（`MUSHROOMS` 部件）属 1.20.5 新增实体内容，遵从红线 12 不补齐。详见 [data-components-entities-and-loading.md](data-components-entities-and-loading.md)。
4. **`WorldOpenFlows` 与 `PackSelectionScreen` 重构（拦截点契约不变）**：`WorldOpenFlows` 将 `checkForBackupAndLoad` 拆分为 `openWorld*` 流程并增加低磁盘检查，但 [`loadBundledResourcePack`](../../../refer/diff/26-28.patch#L5955-L5965)（地图包加载）逻辑未变；`PackSelectionScreen` 迁往 `HeaderAndFooterLayout` 且 `PackSelectionModel` 未改动——本模组本地包/服务器包/重载确认三个注入点不受影响。
5. **迁移实现对比**：格式节点 `26`、`28` 已按序收录进 [`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20)（`... 25 26 28 29 ...`），[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L78-L85) 无 `case 26` / `case 28`。经本 patch 全量核对，26 → 28 **不存在可机械安全迁移的资源包定义变更**，保持 pass-through 即完整实现。

---

## 1. 版本与格式跃迁事实（132 个文件分组全览）

按职责将 [`refer/diff/26-28.patch`](../../../refer/diff/26-28.patch) 的 **132** 个文件划分为互斥的 **7 组**（`21 + 55 + 9 + 17 + 11 + 10 + 9 = 132`）：

- **GUI 背景与模糊系统重构**（21 文件：`1` 删除 + `1` 新增 + `19` 修改）：
  - `OptionInstance`、`Options`、`GuiGraphics`、`AbstractSelectionList`、`AbstractWidget`、`TabButton`、`TabNavigationBar`、`AccessibilityOnboardingScreen`、`AccessibilityOptionsScreen`、`GenericDirtMessageScreen`（删）、`GenericMessageScreen`（增）、`ReceivingLevelScreen`、`Screen`、`TitleScreen`、`WinScreen`、`CreateWorldScreen`、`EffectInstance`、`GameRenderer`、`PanoramaRenderer`、`PostChain`、`PostPass`；
  - 废除 `renderDirtBackground` 与 `BACKGROUND_LOCATION` / `LIGHT_DIRT_BACKGROUND`，改用全景 + `blur.json` 独立模糊实例 + `menu_background` / `menu_list_background` + `scroller_background`（详见 [gui-background-system.md](gui-background-system.md)）。
- **HeaderAndFooterLayout 等 GUI 布局与控件**（55 文件：`1` 删除 + `54` 修改）：
  - `HeaderAndFooterLayout`（默认顶底栏高度 `36 → 33`、新增 `addTitleHeader` / `getContentHeight`）、`Gui`、`StatsScreen` / `StatsUpdateListener`（删）、`PackSelectionScreen` / `TransferableSelectionList`、`LanguageSelectScreen`、`VideoSettingsScreen`、`ControlsScreen` / `KeyBindsList` / `KeyBindsScreen`、`ChatSelectionScreen` / `ReportReasonSelectionScreen` / `SocialInteractionsScreen` / `TelemetryInfoScreen`、`EditBox` / `MultiLineEditBox` / `FocusableTextWidget` / `OptionsList` / `SpriteIconButton` 及仅删除 `renderDirtBackground` 覆写的各子屏面。
- **物品属性、染色与材质渲染**（9 文件修改）：
  - `ItemProperties`、`ItemColors`、`BlockColors`、`ItemRenderer`、`ItemFrameRenderer`、`ModelBlockRenderer`、`FogRenderer`（`fire_resistance` 熔岩雾终点 `3.0F → 5.0F`）、`FireworkParticles`、`SoundManager`（`SerializerAdapter(RegistryAccess.EMPTY)`）。
- **实体模型与新实体渲染层**（17 文件：`1` 新增 + `16` 修改）：
  - `BoggedModel`（增）、`SkeletonModel`、`LayerDefinitions`、`PartNames`（`MUSHROOMS`）、`BoggedRenderer`、`SkeletonRenderer`、`StrayRenderer`、`WitherSkeletonRenderer`（泛型化）、`WolfArmorLayer`、`HorseArmorLayer`、`HumanoidArmorLayer`、`CustomHeadLayer`、`IronGolemCrackinessLayer`、`BannerRenderer`、`DecoratedPotRenderer`、`BlockEntityWithoutLevelRenderer`、`AnimationDefinition`。
- **容器/书本/快捷栏数据组件化**（11 文件修改）：
  - `AbstractContainerScreen`、`AnvilScreen`、`BookEditScreen`、`BookViewScreen`、`CartographyTableScreen`、`CreativeModeInventoryScreen`、`LecternScreen`、`LoomScreen`、`ClientBundleTooltip`、`ClientTooltipComponent`、`Hotbar`。
- **世界加载、Toast 与快速游玩**（10 文件修改）：
  - `WorldOpenFlows`、`WorldSelectionList`、`ConfirmExperimentalFeaturesScreen`、`EditGameRulesScreen`、`EditWorldScreen`、`ExperimentsScreen`、`SystemToast`、`QuickPlay`、`GameConfig`、`IntegratedServer`。
- **网络协议与杂项清理**（9 文件修改）：
  - `Minecraft`、`ClientChunkCache`、`ClientConfigurationPacketListenerImpl`、`ClientHandshakePacketListenerImpl`、`ClientLevel`、`ClientPacketListener`、`ReportEnvironment`、`ItemInHandRenderer`、`SectionRenderDispatcher`。

---

## 2. 变更分类与红线 12 判定

### 2.1 GUI 背景纹理退役与新叠层引入：B 类消费者变更，判定不迁移（理由留痕）

完整消费链与纹理实证见 [gui-background-system.md](gui-background-system.md)，关键判定如下：

- **旧纹理成为死文件**：`options_background.png`（[Screen 的 `BACKGROUND_LOCATION` 删除](../../../refer/diff/26-28.patch#L2262)）与 `light_dirt_background.png`（[CreateWorldScreen 的 `LIGHT_DIRT_BACKGROUND` 删除](../../../refer/diff/26-28.patch#L5448)）在本边界内消费者清零。旧包保留它们既**不会导致加载报错，也不会触发贴图损坏**，游戏自动按新版渲染链显示原版默认背景。
- **实测像素与渲染语义不等价**：对照 `1.20.3` 与 `1.20.5` JAR 原版资产：
  - `1.20.3` `options_background.png` 与 `light_dirt_background.png` 均为 **`16×16` 不透明纹理（`alpha=[255..255]`）**，旧渲染路径分别在代码中以 `setColor(0.25F, ...)`（Screen）、`setColor(0.125F, ...)`（列表）、动态系数（WinScreen）或 `(1.0F, ...)`（CreateWorldScreen）单独充当全屏/列表底图；
  - `1.20.5` `menu_background.png` 为 **`16×16` 均匀 `rgba(0,0,0,64)`（25% 透明度）**，`menu_list_background.png` 为 **`16×16` 均匀 `rgba(0,0,0,112)`（44% 透明度）**，均以 `RenderSystem.enableBlend()` 直接叠加于模糊全景或世界画面之上（无 `setColor` 压暗）；
  - 若机械将旧泥土纹理拷贝至新路径，会以不透明 4 倍/8 倍亮度纹理盖死新版全景模糊层，甚至影响游戏内暂停菜单与标题文字可读性；若人为压暗或合成透明通道，则违背红线 12「只迁移定义变更，不凭空合成或伪造内容」。
- **内置恢复方式**：新版原版已在内置 `programmer_art` 包中提供对应泥土风格背景，属于用户可选途径，转换器无需干预。
- **既有共享路径保持兼容**：`header_separator.png`（`32×2`）、`footer_separator.png`（`32×2`）与 `widget/tab*.png`（`130×24`）仅改变官方默认像素透明度并配合 `enableBlend()` 绘制，路径与尺寸契约不变；`shaders/post/blur.json` 路径及 `PostChain` JSON 结构不变（`GameRenderer.processBlurEffect` 经 `safeGetUniform("Alpha")` 安全传参，缺省退化为空操作；`blur → box_blur` 更名发生于格式 `29`）。

### 2.2 物品模型属性组件化：资源包契约不变（无需迁移）

`ItemProperties` 五处 NBT → `DataComponents` 改判（[`ItemProperties.java`](../../../refer/diff/26-28.patch#L7677-L7809)）汇总：

| 属性谓词 | 旧判定源（≤ 格式 26） | 新判定源（格式 28） | 资源包侧契约 |
| :--- | :--- | :--- | :--- |
| `minecraft:custom_model_data` | `tag.CustomModelData`（`int`） | `DataComponents.CUSTOM_MODEL_DATA` | `custom_model_data` 键名与浮点返回值不变 |
| `minecraft:trim_type` | `ItemTags.TRIMMABLE_ARMOR` + `ArmorTrim.getTrim`（无世界时回退 `0.0F`） | `DataComponents.TRIM`（`ItemModelGenerators.TRIM_TYPE_PREDICATE_ID`） | 谓词键名 `trim_type`（1.20.5 字节码实证）不变 |
| `minecraft:compass`（`angle`） | 磁石位置 NBT | `DataComponents.LODESTONE_TARGET` | `angle` 键名与指向计算不变 |
| `minecraft:crossbow`（`firework`） | 装填状态 + 烟花火箭检查 | `DataComponents.CHARGED_PROJECTILES` | `firework` 键名不变 |
| `minecraft:light`（`level`） | `BlockStateTag` NBT 字符串解析 | `DataComponents.BLOCK_STATE`（`BlockItemStateProperties`） | `level` 键名与 `0..1` 映射不变 |

全部改判均发生在存档/运行时物品数据读取层，资源包模型 JSON 零变更。

### 2.3 染色、渲染引擎、世界加载与纯新内容

- **渲染与染色组件化**：`ItemColors` / `BlockColors`（NBT 读组件、`FastColor.ARGB32` 打包与既有颜色等价）、`ItemRenderer` / `ModelBlockRenderer`（`putBulkData` 新增 alpha 传参）、`FireworkParticles`、`CustomHeadLayer`、`BannerRenderer`、`DecoratedPotRenderer`、`Hotbar`、`SoundManager` 均不改变资源路径或 JSON 定义（详见 [data-components-entities-and-loading.md](data-components-entities-and-loading.md)）。
- **1.20.5 纯新内容（红线 12）**：狼盔甲染色 overlay 与 3 档裂纹纹理、`BoggedModel`（`MUSHROOMS` 部件）及新增语言键（`options.accessibility.menu_background_blurriness` 及其 `.tooltip`、`chunk.toast.*`、`selectWorld.warning.lowDiskSpace.*`）为纯新增内容，由原版默认资源兜底；`ExperimentsScreen` 仅将原未在屏幕呈现的构造标题 `experiments_screen.title` 统一为既有的 `selectWorld.experiments`。
- **加载与拦截点稳定性**：`WorldOpenFlows.loadBundledResourcePack` 仅方法移位，与本模组 3 项包发现/下载/确认重载注入点无关。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件组 |
| :--- | :--- | :--- |
| [gui-background-system.md](gui-background-system.md) | `renderDirtBackground` 退役全链、`1.20.3` vs `1.20.5` GUI PNG 实证、`menu_background` / `menu_list_background` / `scroller_background`、`blurEffect` 与 `HeaderAndFooterLayout` 重构 | 第 1 组（21 文件）+ 第 2 组（55 文件） |
| [data-components-entities-and-loading.md](data-components-entities-and-loading.md) | `ItemProperties`（`trim_type` 等）与染色组件化、`WolfArmorLayer` / `BoggedModel` / 骷髅系泛型化、书本/容器/快捷栏、`WorldOpenFlows` 与语言键变化 | 第 3–7 组（`9 + 17 + 11 + 10 + 9 = 56` 文件） |

---

## 4. 迁移实现对比与观察项

| 差异项 | 格式 26 (`24w07a`) | 格式 28 (`24w09a`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `26` | 节点 `28`（`27` 未发行） | [`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 已收录 `26`、`28`；无 `case 26` / `case 28` | **已覆盖（pass-through）**：经全量核对无可机械执行规则，保持直通即完整 |
| **`options_background.png` / `light_dirt_background.png`** | `16×16` 不透明贴图，多屏消费 | 消费者清零（死文件） | 无处理（[`texture-paths.tsv:290`](../../../core/src/main/resources/viarp/migrations/legacy/texture-paths.tsv#L290) 仅属格式 1→3 的路径迁移） | **不迁移（判定留痕）**：死文件不报错；强制映射到半透明新叠层属伪造内容（§2.1） |
| **`menu_background.png` / `menu_list_background.png` / `widget/scroller_background`** | 不存在 | 新增 `rgba(0,0,0,64)` / `rgba(0,0,0,112)` 叠层与 `6×32` 滚动条底槽 | 无处理 | **完整（遵从红线 12）**：新版本新增内容，交由原版默认资源兜底 |
| **`header_separator` / `footer_separator` / `widget/tab*`** | `32×2`（`alpha=255`）/ `130×24` | 路径不变，改为半透明像素并配合 `enableBlend` | 无处理 | **完整（无需迁移）**：旧包覆写继续生效 |
| **`shaders/post/blur.json`** | 仅 `EFFECTS`（视频菜单循环） | 新增 `GameRenderer.blurEffect` 菜单模糊实例 | 无处理 | **完整（无需迁移）**：路径与 JSON 解析不变（`box_blur` 改名在格式 29） |
| **物品属性谓词（`trim_type` 等）与渲染/染色组件化** | NBT 判定 | `DataComponents` / `ARGB32` 判定，键名与数值等价 | 无处理 | **完整（零资产定义变更）** |
| **`WorldOpenFlows` / `PackSelectionScreen`** | `checkForBackupAndLoad` / 手动定位 | 拆分 `openWorld*`、`HeaderAndFooterLayout` | 拦截点只换 File/Path/List，不包装 `PackResources` | **完整（拦截点不受影响）** |
| **狼盔甲 / `Bogged` / 新增语言键** | 不存在 | 新模型、新纹理与新提示键 | 无处理 | **完整（遵从红线 12）**：不猜测不补齐 |
