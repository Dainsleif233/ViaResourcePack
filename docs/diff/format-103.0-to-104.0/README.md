# 格式 103.0 → 104.0

26.4 Snapshot 8 → 26.4 Snapshot 9，补丁 [refer/diff/103.0-104.0.patch](../../../refer/diff/103.0-104.0.patch)。

## 引言

本文件记录 103.0 → 104.0 的资源包可见变化，并对照当前实现给出迁移判定。补丁共 6,330 行、64 个文件（58 改 + 5 新增 + 1 删除）、251 个 hunk、+2,504/−1,209，全部位于 `net/minecraft/client/`。补丁没有 `ReportEnvironment` 之类的版本串锚点，版本边界由两端客户端 JAR 内的 `version.json` 确认：

| 格式 | 快照 | version.json | world | protocol | build_time | 客户端 JAR |
| --- | --- | --- | --- | --- | --- | --- |
| 103.0 | 26.4 Snapshot 8 | resource 103.0 / data 127.0 | 5128 | 1073742170 | 2026-11-10T14:17:55Z | `build/stage/vrp104/c_26.4-snapshot-8.jar`，sha1 `20d822c927fd9b3246f72b5af93b1e4f8e410d74`，42,514,822 B |
| 104.0 | 26.4 Snapshot 9 | resource 104.0 / data 128.0 | 5129 | 1073742171 | 2026-11-17T12:56:37Z | `build/stage/vrp104/c_26.4-snapshot-9.jar`，sha1 `fa80c90020e1060cf2cfb79dde9f148fef01114f`，42,620,504 B |

26.4 Snapshot 10 的 `version.json` 仍是 resource 104.0（world 5130、protocol 1073742172），且它的 assets 与 Snapshot 9 逐条目相同（11,786 条，0 增 0 删 0 改），所以 Snapshot 8 → 9 的差分覆盖本节点的全部资源内容。

## 核心结论

1. **terrain 顶点着色器换了解码方式**：`bakedQuadIndex` 不再从 `packedData1` 的 color/pos 位切片得出，而是直接读第二个纹素的 `.y`（`packedData2.y`）。旧覆写会算错烘焙四边形索引，UV 与顶点偏移全部错位。
2. **terrain 片元着色器的云雾采样改为条件编译**：`CloudsSampler` / `CloudsDepthSampler` 的声明与采样只在 `CLOUDS_IN_FOG` 宏下存在；旧覆写在未定义该宏时声明并采样了不会被绑定的 sampler。
3. **语言键可替换性收紧**：`ClientLanguage` 拒绝非原版资源包提供的、以 `menu.custom_options` 或 `menu.custom_screen_info` 开头的键；包内覆写写了也不生效。
4. 其余变化都是「增」或「改」：新增 2 个 GUI 精灵与 2 个 `.mcmeta`、32 个语言键、`improvedFog` 选项与新的按键绑定；3 张 spectator GUI 精灵是画布不变的美术更新；`deprecated.json` 只是原版维护的废弃清单。
5. 配方书/创造模式物品栏的标签页被重构成通用的 `ItemTabButton` + `TabNavigationBar`，但沿用的 sprite id 没有变（`recipe_book/tab`、`recipe_book/tab_selected`、`container/creative_inventory/tab_<row>_<selected>_<index>`），因此对资源包没有路径影响。
6. 当前实现已补齐 104.0：`ModernPackUpgrades` 的 104.0 分支调用 `Lang104Upgrades` 与 `Shader104Upgrades`，并有 `ModernFormat104UpgradeTest`。本节点调查时这三处都没有实现。

## 1. 补丁结构

| 区域 | 文件数 | 文件 |
| --- | --- | --- |
| `gui/screens/` | 24 | `AbstractRecipeBookScreen`、`CreativeModeInventoryScreen`、`InventoryScreen`、`RecipeBookComponent`、`RecipeBookPage`、`RecipeBookTabButton`（删）、`RecipeButton`、`OverlayRecipeComponent`、`GhostSlots`、`MerchantScreen`、`ConfirmScreen`、`DeathScreen`、`InputControlHandlers`、`FriendsTab`、`PendingTab`、`JoinMultiplayerScreen`、`ServerSelectionList`、`VideoSettingsScreen`、`EntityPortraitWidget`、`PlayerInteractionsTab`、`PresenceHandler`、`SelectWorldScreen`、`WorldSelectionList`、`AbstractContainerScreen` |
| `gui/components/` | 12 | `ItemTabButton`（新）、`AbstractContainerWidget`、`CycleButton`、`MultiLineEditBox`、`ScrollableLayout`、`Tooltip`、`SlotWidget`、`DebugScreenEntries`、`tabs/{GridLayoutTab,MenuTabBar,Tab,TabNavigationBar}` |
| `gui/` 根 | 1 | `Hud` |
| `multiplayer/` | 3 + 4 | `AccountProfileKeyPairManager`、`ClientHandshakePacketListenerImpl`、`ClientPacketListener`；`signaling/{JsonRpcClient,JsonRpcException,SignalingClient}`（新）+ `package-info`（新） |
| `particle/` | 4 | `BubbleColumnUpParticle`、`DripParticle`、`WaterCurrentDownParticle`、`WhiteAshParticle` |
| `renderer/` | 8 | `BindGroupLayouts`、`LevelEventHandler`、`LevelRenderer`、`chunk/{ChunkSectionLayer,ChunkSectionsToRender}`、`pipeline/RenderPipelines`、`state/OptionsRenderState`、`texture/TextureManager` |
| `resources/language/` | 1 | `ClientLanguage` |
| `server/` | 1 | `IntegratedServer` |
| 根 | 6 | `Camera`、`GraphicsPreset`、`KeyboardHandler`、`Minecraft`、`Options`、`PreferredGraphicsApi` |

## 1.1 资产差分

逐条目 sha1 比较两端 JAR 的 `assets/`：**11,782 → 11,786**，新增 4、删除 0、变更 7。

新增：

| 路径 | 内容 |
| --- | --- |
| `textures/block/ice_crystal.png.mcmeta` | `{"texture":{"mipmap_strategy":"strict_cutout"}}` |
| `textures/gui/title/mojangstudios.png.mcmeta` | `{"texture":{"clamp":true}}` |
| `textures/gui/sprites/recipe_book/slot_highlight_back.png` | 25×25 |
| `textures/gui/sprites/recipe_book/slot_highlight_front.png` | 25×25 |

变更：

| 路径 | 变化 |
| --- | --- |
| `shaders/core/terrain.vsh` | 3,899 → 3,892 B：`bakedQuadIndex` 改读 `packedData2.y`，`lightCoord23` 改读 `packedData2.r` |
| `shaders/core/terrain.fsh` | 3,310 → 3,405 B：云雾 sampler 与采样包进 `#ifdef CLOUDS_IN_FOG` |
| `lang/en_us.json` | 562,001 → 564,667 B：8,770 → 8,801 键（+32 / −1 / 改 39） |
| `lang/deprecated.json` | 33,065 → 33,154 B：`removed` / `renamed` 清单内容变动 |
| `textures/gui/sprites/spectator/close.png` | 16×16 → 16×16，183/256 像素不同 |
| `textures/gui/sprites/spectator/teleport_to_player.png` | 16×16 → 16×16，175/256 像素不同 |
| `textures/gui/sprites/spectator/teleport_to_team.png` | 16×16 → 16×16，129/256 像素不同 |

语言键：新增 32 个（`container.creative_inventory`、`gui.recipebook.{filter,moreRecipes.keyboard,search_box,tab.all}`、`key.repeatRecipeOrTrade`、`menu.custom_screen_info.input.tooltip`、`narration.creative_item*`、`narration.recipe*`、`narration.slot.usage.*.destroy`、`narration.tab_navigation.*`、`narrator.position.tab.*`、`options.improvedFog*`、`options.improvedTransparency.oitWithCloudsInFog.tooltip`、`recipe_book_category.minecraft.*`、`upgradeWorld.progress.type.regions`）；删除 1 个（`upgradeWorld.progress.type.region`，改名成 `regions`）；修改 39 个（多数是文案润色与占位符加引号，例如 `command.trailing_data`、`commands.scoreboard.*`、`subtitles.entity.generic.*`）。

## 2. 分类与红线

### A. 资源语义变化（需要迁移）

- **`terrain.vsh` 顶点解码**：`packedData1` 的 color/pos 高位不再携带烘焙四边形索引。包内覆写若保留 103.0 的位切片表达式，索引会变成 0 或垃圾值，所有面读取错误的 baked quad，表现为错位的 UV 与顶点偏移。可按行精确改写（见 [terrain-shaders.md](terrain-shaders.md)）。
- **`terrain.fsh` 云雾**：104.0 只在 `improvedFog` 且云雾目标存在时绑定 `CloudsSampler` / `CloudsDepthSampler` 并定义 `CLOUDS_IN_FOG`；旧覆写在 `IMPROVED_FOG` 下无条件声明并采样这两个 sampler。可精确改写（见 [terrain-shaders.md](terrain-shaders.md)）。
- **语言键**：以 `menu.custom_options` 或 `menu.custom_screen_info` 开头的键，非原版包的值会被 `ClientLanguage` 丢弃并记录日志。包内覆写没有恢复手段（见 [language-keys.md](language-keys.md)）。

### B. 增（不处理）

- 2 个 `.mcmeta`：`ice_crystal.png` 的 `strict_cutout` 与 `mojangstudios.png` 的 `clamp` 是原版给自己纹理补的元数据。包只覆写 PNG 时，原版 `.mcmeta` 仍会从资源栈生效；包自带 `.mcmeta` 时以包为准。
- 2 个 `recipe_book/slot_highlight_*` GUI 精灵：新 UI 的新素材。
- 32 个语言键、`improvedFog` 选项、`key.repeatRecipeOrTrade` 按键、`recipe_book_category.*` 数据驱动分类。
- `menu.custom_screen_info.input.tooltip`：原版自己新增的受保护键。

### C. 改（无法迁移或无需迁移）

- 3 张 spectator GUI 精灵：16×16 画布与用途不变，只是原版重画。包内覆写仍是合法的同尺寸精灵，保留即可（红线 13 的「改」只在无法等价呈现时才删除；画布与 UV 不变不属于此列）。
- 语言文案、`deprecated.json`、被改名的 `upgradeWorld.progress.type.region`：无消费者的旧键与原版元数据，不迁移（语言键不是资源文件，删键也不会改变显示）。

### D. 零影响（Java 侧行为）

- 配方书与创造模式物品栏的标签页重构、slot 高亮、搜索框、`ItemTabButton`。
- `Options.improvedFog`（默认开启）与 `GraphicsPreset`、`OptionsRenderState`。
- `SignalingClient` / `JsonRpcClient`：多人 Presence 的 JSON-RPC 客户端；`ClientHandshakePacketListenerImpl` 改为新的会话密钥交换。
- `Camera` 的雾检测、`Hud` 的气泡音效、粒子构造参数、`TextureManager` 的重载竞态修复、`IntegratedServer` 的 tick 收集器。

## 3. 子文档

| 子文档 | 内容 |
| --- | --- |
| [terrain-shaders.md](terrain-shaders.md) | terrain.vsh 顶点包与 terrain.fsh 云雾守卫：新旧代码、失效方式、可迁移性 |
| [language-keys.md](language-keys.md) | `ClientLanguage` 的不可替换前缀规则与包内键的处置 |
| [gui-and-client-runtime.md](gui-and-client-runtime.md) | 配方书/创造模式标签页、改进迷雾、signaling 与其它 Java 侧改动 |

## 4. 实现对比

| 资源语义 | 目标版本要求 | 当前实现 |
| --- | --- | --- |
| `terrain.vsh` | 旧位切片改写为 `packedData2.y` | 已实现：`Shader104Upgrades` 精确改写三行 |
| `terrain.fsh` | 云雾声明与采样包进 `CLOUDS_IN_FOG` | 已实现：`Shader104Upgrades` 加守卫 |
| 语言键 | 删除或至少报告被拒绝的键 | 已实现：`Lang104Upgrades` 删除并汇总告警 |
| 新增精灵/元数据/语言键 | 不处理 | 不处理（正确） |
| spectator 精灵 | 不处理 | 不处理（正确） |

代码位置：

- `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:215`：`major == 104 && minor == 0` 分支调用 `Lang104Upgrades` 与 `Shader104Upgrades`。
- `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22`：`FORMATS` 已登记 `104`，节点可被路由（运行时上限另由 `LAST_CLIENT_TARGET` 决定）。
- `core/src/test/java/top/syshub/viarp/convert/ModernFormat104UpgradeTest.java`：10 例覆盖着色器与语言键。

### 4.1 结论

**已完善。** 本节点唯一需要代码处理的三处（terrain.vsh、terrain.fsh、语言键）都已实现并有单测；其余变化按红线 12–14 确实不需要迁移。

## 5. 落地实现

### 5.1 `Shader104Upgrades`

`core/src/main/java/top/syshub/viarp/convert/modern/Shader104Upgrades.java:45`，只处理精确路径的 `assets/minecraft/shaders/core/terrain.vsh` 与 `terrain.fsh`（原版按精确路径加载，大小写不同不迁移）。

- **vsh**：按行匹配 103.0 的三行（`packedData1` 声明、旧 `bakedQuadIndex` 位切片、`lightCoord23` 的 `texelFetch`）。全部命中才从后往前改写：光照坐标改 `packedData2.r`、索引改 `int(packedData2.y)`、声明后插入 `packedData2` 并保留一个空行。已出现 `packedData2` 的文件静默跳过；仍残留旧解码行或只命中一部分时告警保留。
- **fsh**：云雾的两行 sampler 声明（必须相邻）与 `sampleBackgroundColor` 的四行采样体（含 `return mix(...)`，必须连续）都命中时，才在声明前与采样体前插入 `#ifdef CLOUDS_IN_FOG`，并在采样 `return` 后补 `#else` / `return skyColor;` / `#endif`。已同时含 `CLOUDS_IN_FOG` 与 `return skyColor;` 视为已适配；提到宏但结构不完整时告警保留。
- 保留原文件的行尾（LF/CRLF）与末尾换行；成功时不告警（红线 15）。

### 5.2 `Lang104Upgrades`

`core/src/main/java/top/syshub/viarp/convert/modern/Lang104Upgrades.java:26`：扫描 `assets/minecraft/lang/*.json`，删除以 `menu.custom_options` 或 `menu.custom_screen_info` 开头的键（与客户端一致的 `startsWith` 语义），按文件汇总告警说明：这些键只接受原版包的值，资源包覆写会被客户端拒绝，删除是为了不留下永不生效的条目。没有命中时静默且不改写文件；其他命名空间不处理（红线 13）；JSON 无法安全解析时保留原文件（`UpgradeWorkspace.readObject` 已告警）。

### 5.3 分派与测试

- `ModernPackUpgrades.java:215`：`major == 104 && minor == 0` 分支依次调用 `Lang104Upgrades` 与 `Shader104Upgrades`。
- `ModernFormat104UpgradeTest`：10 例。103.0 原版 vsh/fsh 迁移后与 104.0 原版逐字节相同；已适配不动；作者改过的 vsh 与半匹配的 fsh 保留并告警；CRLF 往返；受保护语言键删除（含 `menu.custom_options_extra` 这类前缀命中）并告警；无命中与其它命名空间不动；空工作区无告警。
- 97.1 是当前运行时上限，测试直接进入 104.0 节点；`./gradlew test checkArchitecture` 全绿。
- 本目录 §4 与 `docs/research/migration-gaps.md` 的 104.0 行已同步。

## 6. 观察

1. 补丁不含顶点格式的 Java 改动：顶点打包在客户端其它模块完成，本补丁只有读取端的着色器变化。判断「旧覆写是否失效」的依据是着色器读取的数据布局，而不是 Java 侧字段。
2. `terrain.fsh` 的守卫不是单纯的重排：未定义 `CLOUDS_IN_FOG` 时，104.0 的绑定组里没有这两个 sampler，旧覆写的采样属于未绑定读取。
3. `CLOUDS_IN_FOG` 只在 `improvedFog` 且云雾目标存在时定义；也就是说同一个包在不同画质设置下会走不同分支，迁移必须保留两个分支。
4. 语言键规则只对非原版包生效，转换后的包同样是「非原版」，所以包内覆写一定会被拒绝。
5. 新增的 `recipe_book/slot_highlight_*` 没有 `.mcmeta`，是普通 25×25 精灵，不需要 nine-slice 配置。
