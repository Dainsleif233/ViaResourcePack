# Format 44 → 45 源码级变更分析（24w45a → 24w46a）

> 依据 `refer/diff/44-45.patch`（83 文件 = 64 改 + 11 新增 + 8 删除、153 hunk、+1329/−1251），路径全部位于 `net/minecraft/client/`。本补丁没有改动 `ReportEnvironment` 的版本串，版本锚点取自两个客户端 JAR 的 `version.json`。
> 快照比对：24w45a 客户端 JAR sha1 `4db71417912fdd7be8aed0792bc09dc70e505ff5`（28,300,237 B，`pack_version` {resource 44, data 59}，world 4177）；24w46a sha1 `9e9dfb043846a9f40986e6504333e6a81d45ff9b`（28,308,596 B，{resource 45, data 60}，world 4178）。

## 核心结论

1. **format 45 的两处资源包语义变化都发生在「解析器重写」而不是路径搬迁**：元数据 section（`animation`/`texture`/`gui`/`language`/`villager`）从手写 Gson Serializer 改为 Codec + `MetadataSectionType`；物品模型 `condition` 的 `xmas`、`shift_down` 两个属性 id 被删除。
2. **元数据的 section 名与字段名完全不变**，唯一兼容断点是数值校验收紧：`width`/`height` 显式写 `-1`（45a 合法的「未知」哨兵）现在被 `POSITIVE_INT` 拒绝，整段 `animation` 解析失败。
3. **`xmas` 有完全等价的新写法**（`select` + `local_time`），原版自己的 `items/chest.json` 就是这么改的；**`shift_down` 没有完全等价物**（`extended_view` 只在 GUI 上下文等价）。
4. 新增 `extended_view`、`keybind_down`、`local_time`、`holder_type` 四个属性与 `has_component` 的 `ignore_default` 字段，以及 `standing_sign`/`hanging_sign` 特殊渲染器、`special/head` 的可选 `texture`：属「增」，旧包不写这些字段照常解析。
5. 纹理加载管线重构（`ReloadableTexture`/`TextureContents`/`TextureManager.registerAndLoad`）只改 Java 侧的加载结构，不改任何资源文件的格式。
6. 资产侧只有 `items/chest.json`、`items/trapped_chest.json` 与 `lang/deprecated.json` 是定义变更；其余为贴图重绘与一个新增的 `nine_slice` 边车。`lang/en_us.json` 本边界未变。
7. 项目已补 `case 45`：`.mcmeta` 的 `animation`/`villager` 修成新 codec 能接受的形状，`xmas` 改写为 `select`+`local_time`，`shift_down` 改写为 `keybind_down`(`key.sneak`)（近似，逐文件告警），见 §4。

## 1 版本跃迁与文件分组

83 个文件按目录互斥分组（合计 83）：

| 分组 | 文件数 | 内容 |
|---|---|---|
| 纹理加载与元数据 | 30 | `renderer/texture/` 14、`resources/metadata/` 10、`resources/` 3、`CubeMap`、`FontTexture`、`GuiSpriteManager` |
| 物品模型与特殊渲染 | 33 | `item/properties/` 18、`special/` 4、`blockentity/` 4、`Sheets`、`BlockRenderDispatcher`、`TextureSlots`、`AbstractSignEditScreen`、数据生成器 2 |
| GUI 与配方书 | 7 | `Gui`、`BundleMouseActions`、`LoadingOverlay`、`TitleScreen`、配方书 3 |
| 其余 Java | 13 | `KeyMapping`、`Minecraft`、`ShaderManager`、`LevelRenderer`、`ItemInHandRenderer`、`LocalPlayer`、`PlayerInfo`、实体渲染器 4、`PartDefinition`、`VillagerProfessionLayer` |

11 个新增文件：`ReloadableTexture`、`SkinTextureDownloader`、`TextureContents`、`ExtendedView`、`IsKeybindDown`、`HolderType`、`LocalTime`、`HangingSignSpecialRenderer`、`StandingSignSpecialRenderer`、`VillagerMetadataSection`、`AnimationFrame`（后两者是改名/重写，旧文件同批删除）。
8 个删除文件：`HttpTexture`、`PreloadedTexture`、`AnimationMetadataSectionSerializer`、`TextureMetadataSectionSerializer`、`VillagerMetaDataSection`、`VillagerMetadataSectionSerializer`、`IsShiftDown`、`IsXmas`。

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐文件 sha1 比对（脚本 `C:/Users/Dainsleif/AppData/Local/Temp/ad445.py`）：

- 条目 9379 → 9380（`assets/minecraft` 9378 → 9379）：**新增 1、删除 0、变更 25**。
- 新增：`textures/gui/sprites/container/bundle/slot_background.png.mcmeta`（`gui.scaling` = `nine_slice`，width/height 24、border 4）。
- 变更 25：`items/chest.json`、`items/trapped_chest.json`、`lang/deprecated.json`（新增 `entity.minecraft.creaking_transient`）、`textures/block/chiseled_resin_bricks.png`、`textures/block/exposed_copper_bulb_lit_powered.png`、`textures/gui/sprites/container/bundle/{slot_background,slot_highlight_back,slot_highlight_front}.png`、17 张 `textures/item/*_bundle_open_front.png`。
- `lang/en_us.json` 未变（本边界没有语言键增删）。

## 2 变更分类与红线判定

### 2.1 A 类：元数据 section 改为 Codec（有兼容断点，需迁移）

- 五个 section 的**名字与字段名逐字不变**：`animation`（`frames`/`width`/`height`/`frametime`/`interpolate`）、`texture`（`blur`/`clamp`）、`gui`、`language`、`villager`（`hat`）。
- 断点一：`width`/`height` 从「`-1` 表示未知」改为 `ExtraCodecs.POSITIVE_INT` 可选字段。旧序列化器对 `-1` 显式放行，新 codec 直接拒绝。
- 断点二：`villager` 的 `hat` 从「非法值静默回退 `none`」改为 `StringRepresentable.fromEnum`（非法值报错）。
- 断点三：`frames` 数组里既非整数也非对象的元素，旧实现跳过该帧，新 codec 让整段失败。
- 解析在 `ResourceMetadata.getSection` 里**惰性**发生，失败用 `getOrThrow(JsonParseException::new)` 抛出：图集精灵被 `SpriteResourceLoader` 捕获后记 error 并丢弃该精灵；普通贴图由 `TextureContents.load` 直接抛出，而 `TextureManager.loadContents` 只捕获 `FileNotFoundException`，于是整次资源重载异常完成（45a 只记一条 warn 并继续用默认参数加载）。详见子文档 §3。
- 迁移可行：值等于 `-1` 时删字段（数学等价，见子文档 §2），非法 `hat`/帧元素同理可删。

### 2.2 A 类：物品模型 condition 属性 `xmas` / `shift_down` 移除（有兼容断点，需迁移）

- 属性 id 在 `ConditionalItemModelProperties.ID_MAPPER` 里全局注册（补丁 :1538、:1541 删，:1542、:1543 增 `extended_view`、`keybind_down`），任何命名空间的 `items/*.json` 都可能引用，不是原版专属路径。
- 失败模式：`ClientItemInfoLoader` 解码整份 `items/<id>.json` 失败时只记 `Couldn't parse item model ...`，该物品模型被丢弃 → 物品显示 missing model（不崩溃）。
- `xmas` → `select` + `local_time` 完全等价：46a 的 `items/chest.json` 用 `pattern` `MM-dd`、`when` `["12-24","12-25","12-26"]`、`fallback` 取代旧的 `on_true`/`on_false`；`SpecialDates.isExtendedChristmas()` 正是这三个日期的区间判断，`local_time` 不写 `time_zone` 时 ICU 取 JVM 默认时区，与 `ZonedDateTime.now()` 同源。
- `shift_down` 无完全等价物：旧值是 `Screen.hasShiftDown()`（不分上下文），`extended_view` 是 `itemDisplayContext == GUI && Screen.hasShiftDown()`，`keybind_down` 跟随玩家按键绑定（默认 `key.sneak`，且不含右 Shift）。详见子文档 §3。

### 2.3 C 类：纹理加载管线重构（零资源格式变化）

- 新增 `ReloadableTexture`（`loadContents` → `TextureContents`）、`TextureManager.registerAndLoad`/`registerForNextReload`；`PreloadedTexture`、`HttpTexture` 删除，皮肤下载迁入 `SkinTextureDownloader`；`SimpleTexture` 改为继承 `ReloadableTexture`；`TitleScreen.registerTextures` 取代 `preloadResources`，`CubeMap` 同理。
- `AbstractTexture.load(ResourceManager)` 抽象方法消失，`TextureAtlas`/`DynamicTexture`/`FontTexture` 的空实现一并删除。
- 资源包作者看不到任何路径、字段或边车语义变化；唯一可见差异是 `MapTextureManager` 改为显式 `ResourceLocation("map/" + i)`（路径字符串不变）。

### 2.4 增：新属性、新字段、新特殊渲染器（红线 12，不处理）

- 物品模型：`extended_view`、`keybind_down`（必填 `keybind`）、`select` 的 `local_time`（`pattern` 必填，`locale`/`time_zone` 可选）与 `holder_type`、`has_component` 的 `ignore_default`（缺省 false）。
- 特殊渲染器：`special/head` 新增可选 `texture`（缺省走原皮肤/类型贴图）；`standing_sign`/`hanging_sign` 新增（`wood_type` + 可选 `texture`）；墙上的头/旗帜改由 special 渲染器承载（`SpecialModelRenderers` 注册）。
- 旧包不写这些字段时走缺省值，逐字节兼容。

### 2.5 零影响：GUI、配方书与其余 Java

空气泡延迟 4→1、`BundleMouseActions` 增加 `PICKUP`、配方书 `RecipeCollection.EMPTY` 与 `allRecipesHaveSameResultDisplay`、告示牌渲染器抽取 `AbstractSignRenderer`、`CreakingRenderer` 缩放 0.7→0.6、骷髅手臂姿势上移、`ShaderManager` 预编译列表改 Set、`LevelRenderer` 用相机实体定位、`LocalPlayer` 水下/骑骆驼判断、`KeyMapping.get(String)` 等，全部是 Java 内部行为，不改变任何资源文件的读取方式。

## 3 子文档索引

| 文档 | 覆盖内容 |
|---|---|
| [texture-metadata-and-loading.md](texture-metadata-and-loading.md) | 五个元数据 section 的 codec 对照、三条兼容断点的失败路径与可迁移性、纹理加载管线重构 |
| [item-model-properties-and-special-renderers.md](item-model-properties-and-special-renderers.md) | `condition` 属性增删、`xmas` 等价改写、`shift_down` 的两种近似、`select` 新属性、特殊渲染器与 `Sheets`/`SkullBlockRenderer` |
| [gui-and-misc-java.md](gui-and-misc-java.md) | GUI/配方书、告示牌渲染器抽取、实体渲染器、玩家与皮肤、其余工具类 |

## 4 迁移实现对比与结论

项目侧现状：`PackFormatHistory.FORMATS` 已含 45；`IntermediatePackUpgrades.apply` 的 `case 45` 调用 `Metadata45Upgrades.apply`（`.mcmeta`）与 `ItemModel45Upgrades.apply`（`items/**/*.json`）。两者都按「A 类：解析结构变更」扫描全部命名空间——元数据 section 与属性 id 都是全局解析，与命名空间无关。

| 变更 | 可迁移性 | 迁移方式 | 项目实现 |
|---|---|---|---|
| `animation` 的 `width`/`height` = `-1` | 可迁移（数学等价） | 值为 `-1` 时删字段 | 已实现（`Metadata45Upgrades.dropUnlessPositiveInt`；`-1` 与非正整数一律删字段） |
| `villager` 的 `hat` 非法值 | 可迁移 | 删字段或改写为 `none` | 已实现（`Metadata45Upgrades.sanitizeVillager`：非法值改写为 `none`） |
| `frames` 中的非法元素 | 可迁移 | 删该元素 | 已实现（`Metadata45Upgrades.sanitizeFrame`：`null`/数组/字符串/负数或非整数索引删元素，非法 `time` 只删该字段） |
| `condition: minecraft:xmas` | 完全等价 | 改写为 `select` + `local_time`（`pattern` `MM-dd`，三个日期，fallback = `on_false`） | 已实现（`ItemModel45Upgrades.rewriteXmas`） |
| `condition: minecraft:shift_down` | 无完全等价 | 需先定口径：`extended_view`（仅 GUI 等价）或 `keybind_down`（跟随绑定） | 已实现（近似：`keybind_down` + `keybind: key.sneak`，逐文件告警说明不是等价） |
| 新属性 / 新字段 / 新特殊渲染器 | 不需要 | 红线 12：不补齐，用默认值 | 无需处理 |
| 纹理加载管线重构 | 不需要 | 无资源文件格式变化 | 无需处理 |

### 4.1 结论

本边界的资源包语义变化集中在「解析器重写」：路径与字段名不动，断点全部来自**校验变严**与**属性 id 删除**。前者按「旧哨兵值 → 删字段」做等价迁移，`Metadata45Upgrades` 还把任何新 codec 会拒绝的字段修成默认值，避免 46a 的整次重载失败；后者里 `xmas` 用原版自己示范的等价改写，`shift_down` 没有等价物，项目取 `keybind_down`(`key.sneak`) 并逐文件告警说明这是近似（`extended_view` 只在 GUI 等价，会丢掉世界内按住 Shift 的行为）。

## 5 观察项

1. `items/chest.json` 的 `when` 在 46a 写成数组；45a 的 `select` 用 `nonEmptyList(compactListCodec(valueCodec))`，单个值与数组都接受，改写后无需再调格式。
2. `local_time` 依赖 ICU（`com.ibm.icu`）；结果每秒缓存一次，与 `SpecialDates` 的按天判断在语义上等价（同一时刻同一结果）。
3. `texture` section 的 `blur`/`clamp` 缺省值与旧序列化器一致（false），未知键仍被 RecordCodecBuilder 忽略。
4. `lang/deprecated.json` 由 classpath 的 `DeprecatedTranslationsInfo` 加载，本边界只多了一条废弃键，不影响资源包。
5. `ResourceMetadata.getSection` 是惰性解析：同一份 `.mcmeta` 里 `animation` 坏掉只影响图集精灵，`texture` 坏掉才影响普通贴图。
