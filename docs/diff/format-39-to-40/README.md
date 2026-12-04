# Format 39 → 40 源码级变更分析（24w39a → 24w40a）

> 依据：[refer/diff/39-40.patch](../../../refer/diff/39-40.patch)（68 文件、180 hunk、`+1625/−851`，全部位于 `net/minecraft/client/**`）。
> 版本锚点：`ReportEnvironment.java` 补丁 :3539-3540，`"24w39a"` → `"24w40a"`。
> 快照比对：24w39a 客户端 JAR sha1 `e7d80731fe16c07a14cb324229f9316746c01812`（27,526,208 B，`pack_version` resource 39 / data 55，world 4069）→ 24w40a `de5a7e4450b63ffa0a488f8e86f368f26e69aaeb`（27,813,689 B，resource 40 / data 56，world 4072）。

## 核心结论

1. **本边界没有任何既有资源的定义变更**：JAR 内 `assets/` 从 8555 条到 8687 条，新增 132、删除 0，内容变更只有 `lang/en_us.json` 与 `lang/deprecated.json` 两个语言文件。
2. **语言文件是纯增量**：`en_us.json` 6916 → 6967 键（新增 51、删除 0、9 个值微调）；`deprecated.json` 的 `removed` 列表 230 → 232（新增 `entity.minecraft.boat`、`entity.minecraft.chest_boat`）。没有键改名，旧包的语言覆写不需要迁移。
3. **着色器、图集、字体定义、方块模型等既有目录零变更**：`shaders/` 0 变更、`atlases/` 0 变更；`textures/` 只新增 32 张，无删除、无修改。
4. **132 个新文件全部是新内容**：pale oak 全套（24 blockstate + 51 block model + 24 item model + 20 block 贴图 + 5 item 贴图）、creaking（模型/渲染器/动画/2 张贴图）、pale oak 船与箱船、pale moss、hanging sign GUI 贴图、`particles/trail.json`。按红线 12 不补齐。
5. **Java 侧 68 个文件（58 改 + 7 新增 + 3 删除）全是引擎重构**：字体颜色改为 ARGB 打包、配方书改用 `RecipeDisplay`/`SlotDisplay`、`WardenEmissiveLayer` 泛化为 `LivingEntityEmissiveLayer`、creaking 与 pale oak 新实体渲染、新增高对比度方块轮廓选项。
6. **项目对 40 是 pass-through，且这就是完整实现**：`PackFormatHistory.FORMATS` 含 40，`IntermediatePackUpgrades` 的 switch 没有 `case 40`，落 `default: break`；本边界没有「删」「挪」「改到不可迁移」的对象。

## 1. 版本跃迁与文件分组

24w39a → 24w40a，资源包格式 39 → 40，world_version 4069 → 4072。补丁覆盖 68 个文件，全部在 `net/minecraft/client/**`，按主题互斥分组：

| 组 | 文件数 | 内容 |
|---|---|---|
| A 配方书与配方数据 | 24 | `ClientRecipeBook`、`RecipeBookCategories`（删）到 `SearchRecipeBookCategory`（新）的整套重构 |
| B 字体管线 | 4 | `Font`、`FontSet`、`BakedGlyph`、`EmptyGlyph` |
| C 新实体、动画与粒子 | 15 | creaking 的模型/渲染器/动画/状态、warden 发光层泛化、trail 与 block_crumble 粒子 |
| D 渲染与 GUI 基础设施 | 14 | `RenderType`、`LevelRenderer`、`MapRenderer`、`GuiGraphics`、`BlockModel`、`MissingBlockModel` 等 |
| E 设置与无障碍 | 2 | `Options` 与 `AccessibilityOptionsScreen` |
| F 网络、世界创建与版本锚点 | 9 | `ClientPacketListener`、`LocalPlayer`、`ClientLevel`、`ReportEnvironment` 等 |

合计 24 + 4 + 15 + 14 + 2 + 9 = 68，与 `git apply --numstat` 的文件数一致。

各组要点：

- **A 配方书**（:1、:243、:921、:1131-:1274、:1374-:2610、:3332、:3380、:3476）：客户端改用 `RecipeDisplay` / `SlotDisplay` / `RecipeDisplayId`，不再持有 `RecipeHolder`。`RecipeBookCategories` 与 `RecipeShownListener` 被删除，`SearchRecipeBookCategory` 与 `ClientRecipeContainer` 新增，`FurnaceRecipeBookComponent` 改为接收 `List<TabInfo>`。
- **B 字体**（:593、:1002、:1040、:1120）：`StringRenderOutput` 用打包的 `int color` 与 `int backgroundColor` 取代 4 个 float 分量，新增背景色绘制；`FontSet` 把方法引用缓存成 `IntFunction`。
- **C 实体与粒子**（:314、:2631、:3968、:4288、:4072、:4144、:4221、:2738、:2765、:2793、:2813、:3544、:3571、:3596、:4032）：新增 creaking 实体（渲染器、模型、动画、渲染状态），`WardenEmissiveLayer` 被 `LivingEntityEmissiveLayer` 取代，新增 `ParticleTypes.TRAIL` 与 `BLOCK_CRUMBLE` 的 provider。
- **D 渲染与 GUI**（:790、:864、:554、:3735-:4060、:3910、:4303、:770）：`RenderType` 新增 `secondaryBlockOutline`，`LevelRenderer` 支持高对比度方块轮廓，地图装饰名称改用 `DisplayMode.SEE_THROUGH`，`BlockModel` 抽出 `MISSING_MATERIAL` 常量。
- **E 设置**（:210、:1361）：新增 `highContrastBlockOutline` 选项并挂到无障碍界面。
- **F 网络与其他**（:2824、:2835、:2846、:2877、:3365、:3403、:3532、:2610、:3662）：崩溃报告补充 `Is Local` 详情、世界创建预设编辑、本地玩家与客户端的配方/天空亮度接口调整、版本锚点。
## 2. 变更分类与红线 12–14 判定

### 2.1 新增内容（增）

JAR 内新增 132 条，全部是原版新内容，按红线 12 / 13 的「增」不处理：

| 类别 | 数量 | 例子 |
|---|---|---|
| `blockstates/` | 24 | `pale_oak_log.json`、`creaking_heart.json`、`pale_moss_carpet.json` |
| `models/block/` | 51 | `pale_oak_stairs.json`、`creaking_heart_active.json`、`mossy_carpet_side.json` |
| `models/item/` | 24 | `pale_oak_boat.json`、`creaking_spawn_egg.json` |
| `textures/block/` | 20 | `pale_oak_planks.png`、`creaking_heart.png` |
| `textures/entity/` | 6 | `creaking/creaking.png`、`creaking/creaking_eyes.png`、`boat/pale_oak.png`、`signs/pale_oak.png` |
| `textures/gui/` | 1 | `hanging_signs/pale_oak.png` |
| `textures/item/` | 5 | `pale_oak_sign.png`、`pale_oak_chest_boat.png` |
| `particles/` | 1 | `trail.json`（引用既有 `minecraft:generic_0`，不新增贴图） |

### 2.2 语言文件（增 + 值微调，不迁移）

- `en_us.json`：6916 → 6967 键，新增 51（pale oak 方块/物品名、creaking 相关字幕、`entity.minecraft.boat`、`entity.minecraft.chest_boat`、`options.accessibility.high_contrast_block_outline`、`dataPack.winter_drop.*`、`commands.rotate.success`），删除 0。
- 9 个值改动全部是 `entity.minecraft.*_chest_boat` 的 `With Chest` → `with Chest`（大小写）。
- `deprecated.json`：`removed` 230 → 232（新增 `entity.minecraft.boat`、`entity.minecraft.chest_boat`），`renamed` 34 → 34 不变。

没有键改名，也没有键被删除，旧包的语言覆写仍然生效，无需迁移。

### 2.3 字体颜色打包（改·等价重构）

`Font.StringRenderOutput` 的 `r/g/b/a` 四个 float 换成 `int color` 与 `int backgroundColor`，`BakedGlyph.render` 与 `renderEffect` 改用 `setColor(int)`；`ARGB.scaleRGB` 与 `ARGB.color` 完成原来的乘法与位移。新增的背景色分支只在 `backgroundColor != 0` 时绘制，默认路径与旧版等价。字形贴图、字体 provider 定义与 `font/*.json` 的任何字段都不受影响。

### 2.4 配方书数据模型（改·无资源语义）

整组 A 把客户端的 `RecipeHolder` 换成 `RecipeDisplay`/`SlotDisplay`/`RecipeDisplayId`，`RecipeBookCategories` 被 `SearchRecipeBookCategory` 与各屏幕内联的 `TabInfo` 取代。这是 Java 数据模型重构：`recipes` 与 `stats` 都是数据包内容，客户端资源包里的配方书贴图与语言键没有变化（`textures/gui/recipe_book.png` 等既有文件在 24w40a 中内容未变）。

### 2.5 Warden 发光层泛化（改·等价重构）

`WardenEmissiveLayer` 删除，新增通用的 `LivingEntityEmissiveLayer`：多一个 `Function<ResourceLocation, RenderType>` 参数，`WardenRenderer` 的五层都传 `RenderType::entityTranslucentEmissive`，贴图常量（`BIOLUMINESCENT_LAYER_TEXTURE`、`PULSATING_SPOTS_TEXTURE_1/2`、`TEXTURE`、`HEART_TEXTURE`）一个没变，`WardenModel` 的取部件方法只多收一个 `WardenRenderState` 参数。

### 2.6 高对比度方块轮廓（增·新选项）

`Options` 新增 `highContrastBlockOutline`（默认 `false`），`AccessibilityOptionsScreen` 挂上入口，`LevelRenderer` 在开启时额外用 `RenderType.secondaryBlockOutline()` 画一层黑色轮廓，主轮廓颜色改为 `ARGB.color(102, -16777216)`。`RenderType` 新增 `secondaryBlockOutline` 常量与 `RenderTypes` 里的对应实现。这是新增行为，旧包不受影响。

### 2.7 零影响文件

`MapRenderer`（:3830）只把地图装饰名称的 `DisplayMode.NORMAL` 改成 `SEE_THROUGH`；`BlockModel`（:3910）与 `MissingBlockModel`（:4303）只是把缺失贴图材质抽成 `MISSING_MATERIAL` 常量；`BlockModel` 的缺失贴图回退路径 `minecraft:missingno` 未变。

## 3. 子文档索引

| 文档 | 内容 |
|---|---|
| [new-content-pale-oak-creaking-and-particles.md](new-content-pale-oak-creaking-and-particles.md) | 132 个新资源、creaking 与 pale oak 船、trail / block_crumble 粒子 |
| [java-refactors-font-recipes-and-render.md](java-refactors-font-recipes-and-render.md) | 字体、配方书、发光层、渲染与选项的逐项归类 |

## 4. 迁移实现对比

项目当前状态：`PackFormatHistory.FORMATS` 含 40；`IntermediatePackUpgrades.apply` 的 switch 有 `case 18/20/21/22/24/25/29/30/33/34/35/36/37/38/39`（及更高节点），**无 `case 40`**，落 `default: break`。

| 变更 | 类别 | 红线 12–14 判定 | 项目实现 |
|---|---|---|---|
| 132 个新增资源（pale oak、creaking、pale moss、trail） | 增 | 不处理 | 无需实现（pass-through） |
| 51 个新语言键 + 9 个值微调 + `deprecated.json` 2 条 | 增 / 改 | 不迁移 | 无需实现 |
| 字体颜色 ARGB 打包与背景色 | 改 | 等价重构 | 无需实现 |
| 配方书 `RecipeDisplay` 重构 | 改 | 无资源语义 | 无需实现 |
| `WardenEmissiveLayer` → `LivingEntityEmissiveLayer` | 改 | 等价重构 | 无需实现 |
| creaking / pale oak boat 实体注册 | 增 | 不处理 | 无需实现 |
| 高对比度方块轮廓选项 | 增 | 不处理 | 无需实现 |
| 其余 Java 重构（网络、世界创建、GUI 组件） | 无资源语义 | 不适用 | 无需实现 |

**结论**：本边界没有删除对象（没有任何资源失去消费者、没有引用变死、没有不可迁移的文件），也没有「挪」的对象。项目 pass-through 即完整实现。

## 5. 观察项

1. `Gui`（:770）把南瓜模糊的判定从 `Blocks.CARVED_PUMPKIN.asItem()` 换成 `ItemTags.GAZE_DISGUISE_EQUIPMENT`：这是数据标签，不是资源路径；`misc/pumpkinblur.png` 未变。
2. `ItemBlockRenderTypes`（:3735）只为 pale oak 系列新方块登记渲染层，既有方块的登记一行未改。
3. `ParticleEngine`（:3544）新增 `TRAIL` 与 `BLOCK_CRUMBLE` 两个 provider；`particles/trail.json` 只引用已有的 `minecraft:generic_0`；`BLOCK_CRUMBLE` 按方块贴图取纹理，不需要粒子定义文件。
4. `ModelLayers`（:2793）新增 `boat/pale_oak` 与 `chest_boat/pale_oak` 两个模型层；既有的 `boat/oak` 等 8 个木种登记未变。
5. 补丁里所有带 `/` 的字符串字面量只有 5 处：日志格式 `Unknown recipe category: {}/{}`、两个新模型层名、以及 `CreakingRenderer` 的两条新贴图路径。没有任何既有资源路径被改写。
