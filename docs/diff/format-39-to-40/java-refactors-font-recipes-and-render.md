# Java 侧重构：字体、配方书、发光层与渲染（format 39 → 40）

补丁 [refer/diff/39-40.patch](../../../refer/diff/39-40.patch) 的 68 个文件全部位于 `net/minecraft/client/**`。本文档按主题归类，并逐项说明为什么没有资源包语义。

## 1. 字体管线（4 文件）

`Font.java`（:593）、`FontSet.java`（:1002）、`BakedGlyph.java`（:1040）、`EmptyGlyph.java`（:1120）。

- `StringRenderOutput` 的 4 个 float 颜色分量（`r/g/b/a`）换成两个 `int`：`color` 与 `backgroundColor`；`ARGB.scaleRGB` 与 `ARGB.color` 复现原来的乘法与位移。
- `BakedGlyph.render` 与 `renderEffect` 改为 `setColor(int)`；`Effect` 记录一个打包颜色而不是 4 个 float。
- 新增背景色分支：仅当 `backgroundColor != 0` 时在文字下方画一个 `Effect`，默认路径与旧版一致。
- `FontSet` 把 `this::computeGlyphInfo`、`this::computeBakedGlyph` 缓存为 `IntFunction` 字段，避免每次调用新建方法引用。

不涉及 `font/*.json`、字体 provider 字段或字形贴图：`assets/minecraft/font/` 在 24w40a 中零变更。

## 2. 配方书与配方数据（24 文件）

`ClientRecipeBook`（:1）、`RecipeBookCategories`（:243，删除）、`RecipeToast`（:921）、`AbstractFurnaceScreen`（:1131）、`AbstractRecipeBookScreen`（:1158）、`BlastFurnaceScreen`（:1179）、`FurnaceScreen`（:1211）、`SmokerScreen`（:1244）、`StonecutterScreen`（:1274）、`CraftingRecipeBookComponent`（:1374）、`FurnaceRecipeBookComponent`（:1492）、`GhostSlots`（:1590）、`OverlayRecipeComponent`（:1628）、`RecipeBookComponent`（:1827）、`RecipeBookPage`（:2054）、`RecipeBookTabButton`（:2185）、`RecipeButton`（:2270）、`RecipeCollection`（:2401）、`RecipeShownListener`（:2551，删除）、`RecipeUpdateListener`（:2564）、`SearchRecipeBookCategory`（:2578，新增）、`ClientRecipeContainer`（:3332，新增）、`MultiPlayerGameMode`（:3380）、`SessionSearchTrees`（:3476）。

- 客户端不再持有 `RecipeHolder`，改用 `RecipeDisplay`、`SlotDisplay`、`RecipeDisplayId`；服务端只下发展示数据。
- `RecipeBookCategories` 与 `RecipeShownListener` 被删除，分类改由 `SearchRecipeBookCategory` 与各屏幕内联的 `RecipeBookComponent.TabInfo` 表达。
- 熔炉类屏幕（`FurnaceScreen`、`BlastFurnaceScreen`、`SmokerScreen`）各自新增 `TABS` 常量；`FurnaceRecipeBookComponent` 构造器多收一个 `List<TabInfo>`。
- `MultiPlayerGameMode.handlePlaceRecipe` 的参数从 `RecipeHolder<?>` 改为 `RecipeDisplayId`。

配方是数据包内容，不是客户端资源；`textures/gui/recipe_book.png` 与配方书相关语言键在 24w40a 中都没有变化。

## 3. 发光层泛化（3 文件）

`WardenRenderer`（:4072）、`LivingEntityEmissiveLayer`（:4144，新增）、`WardenEmissiveLayer`（:4221，删除），另有 `WardenModel`（:2738）的取部件方法改为接收渲染状态。

新层多一个 `Function<ResourceLocation, RenderType>` 参数，warden 的五层都传 `RenderType::entityTranslucentEmissive`。五个贴图常量一个没变，`getTendrilsLayerModelParts()` 等方法只是多一个参数。

## 4. 渲染与 GUI 基础设施（14 文件）

`RenderType`（:3851）、`LevelRenderer`（:3787）、`MapRenderer`（:3830）、`ItemBlockRenderTypes`（:3735）、`BlockModel`（:3910）、`MissingBlockModel`（:4303）、`GuiGraphics`（:790）、`AbstractSelectionList`（:864）、`BundleMouseActions`（:554）、`DebugRenderer`（:3939）、`ShapeRenderer`（:3887）、`EntityRenderer`（:4011）、`ItemRenderer`（:4060）、`Gui`（:770）。

- `RenderType` 新增 `secondaryBlockOutline` 与 `RenderTypes` 中的对应实现；`LevelRenderer` 在高对比度选项开启时多画一层轮廓，主轮廓颜色改为半透明黑。
- `MapRenderer`：地图装饰名称的绘制模式从 `DisplayMode.NORMAL` 改为 `SEE_THROUGH`。
- `BlockModel` / `MissingBlockModel`：缺失贴图材质抽成 `MISSING_MATERIAL` 常量，回退路径 `minecraft:missingno` 不变。
- `ItemBlockRenderTypes`：只新增 pale oak 系列的登记。
- `GuiGraphics`、`AbstractSelectionList`、`BundleMouseActions`、`Gui`：物品数量/耐久条绘制的封装修正、`getRowWidth` 等方法可见性调整、收纳袋选中项切换、南瓜模糊改用 `ItemTags.GAZE_DISGUISE_EQUIPMENT`。

没有新增或改写任何 `RenderType` 名称对应的着色器文件：`shaders/` 在 24w40a 中零变更。

## 5. 设置与网络（11 文件）

`Options`（:210）与 `AccessibilityOptionsScreen`（:1361）：新增 `highContrastBlockOutline`（默认 `false`）。

`ClientCommonPacketListenerImpl`（:2824）在崩溃报告里补 `Is Local`；`ClientHandshakePacketListenerImpl`（:2835）、`ClientPacketListener`（:2877）、`ClientSuggestionProvider`（:3365）、`RegistryDataCollector`（:3403）、`ClientLevel`（:2846）、`LocalPlayer`（:3662）、`WorldCreationUiState`（:2610）为接口调整与预设编辑；`ReportEnvironment`（:3532）只是版本锚点 `"24w39a"` → `"24w40a"`。

## 6. 结论

68 个文件没有任何一处读取、写入或重命名资源包内的既有文件，也没有改变任何资源定义的字段或结构。本边界的资源侧变化只有新增内容与语言文件增量，见 [new-content-pale-oak-creaking-and-particles.md](new-content-pale-oak-creaking-and-particles.md)。
