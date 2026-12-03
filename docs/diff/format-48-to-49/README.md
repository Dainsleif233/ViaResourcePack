# Format 48 → 49 源码级变更分析（25w03a → 25w04a）

本文档基于反混淆源码补丁 [refer/diff/48-49.patch](../../../refer/diff/48-49.patch)（**71 个客户端类文件**：64 改 + 6 新增 + 1 删除，共 **2797 行** diff、**159** 个 hunk、**+864 / −440**），结合 `25w03a` / `25w04a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对与 14 份 `atlases/*.json` 的 JSON 归一化实测，梳理资源包格式从 **Format 48** 跃迁至 **Format 49** 的全部变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"25w03a"` → `"25w04a"` 为锚点确认（[补丁 :885-893](../../../refer/diff/48-49.patch#L885-L893)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 48, data 63}` 与 `{resource 49, data 64}`（`world_version` `4304` → `4308`）。**Format 49 的首发快照就是 25w04a**（[refer/pack-version-changes.txt:45](../../../refer/pack-version-changes.txt#L45)）。*

**核心结论**

1. **本边界的资源包语义只有一处，但它触及所有图集**：图集来源注册表从 `BiMap<ResourceLocation, SpriteSourceType>` + `SpriteSourceType.codec()` 换成 `LateBoundIdMapper` + `SpriteSource.MAP_CODEC`（[补丁 :2262-2296](../../../refer/diff/48-49.patch#L2262-L2296)），`type` 字段的取值从普通字符串变成带命名空间的 `ResourceLocation`。
2. **14 份 `atlases/*.json` 全部被改写，但实测是字段等价**：逐键归一化后 14/14 精确对齐；12 份连数组顺序都相同，`armor_trims.json` 与 `blocks.json` 仅 `paletted_permutations.textures` 的数组顺序不同（排序后深度相等）。⇒ **旧包覆写的图集仍解析得动、选出的精灵也一样**，差异只是资源定位改为带命名空间书写。
3. **旧包不写 `minecraft:` 前缀依然合法**：`ResourceLocation.CODEC` 对缺省命名空间的字符串自动补 `minecraft:`；48 时代的 `TYPE_CODEC` 同样基于 `ResourceLocation.CODEC`，所以本边界**不存在**「旧图集解析失败」这类缺口。
4. **`SpriteSourceType` 这个类型整体消失**，五个内置来源改在 `SpriteSources.bootstrap()` 里注册，且**必须在 `ClientBootstrap` 显式调用**（[补丁 :13-16](../../../refer/diff/48-49.patch#L13-L16)）：这是「注册表式 codec」的统一形态，迟到绑定没跑会让 `type` 直接解码失败。
5. **`AtlasProvider` 是新增的数据生成器，不是运行时消费者**（[补丁 :66-249](../../../refer/diff/48-49.patch#L66-L249)）：它把 14 份图集从硬编码搬成资源包内容，路径仍是 `atlases/<id>.json`；对作者的意义是「原版图集从此也是普通资源」，不是换路径。
6. **只有两个原版文件发生语义改名**：`blockstates/test_block.json` 的变体键 `test_block_mode=` → `mode=`、`items/test_block.json` 的 `block_state_property: test_block_mode` → `mode`。这是测试方块自己的属性名去掉方块名前缀，只有覆写了 `test_block` 的包会受影响。
7. **`items/crossbow.json` 的整份模型树重排（`condition` → `select`）不构成迁移义务**：原版把 `using_item` 条件换成 `charge_type` 选择；作者覆写是整份替换，旧的合法写法（`condition` / `on_true` / `on_false`）在新版仍由同一套 codec 接受。
8. **项目侧没有任何 49 分支**：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64-L162) 的 `switch` 只有 `case 48` 与 `case 52`，49 走 `default` 空操作。按本边界的实测结论，**pass-through 即完整实现**。

---

## 1. 版本与格式跃迁事实（71 个文件全览）

按职责把补丁的 **71** 个文件划分为互斥的 **6 组**（`19 + 18 + 11 + 8 + 9 + 6 = 71`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 物品模型属性 | 19 | `renderer/item/**`：`SelectItemModelProperty` 新增 `valueCodec()`，各属性引入 `VALUE_CODEC`；新增 `ComponentMatches`（`minecraft:component` 条件）与 `ItemModelPropertyTest` | 无（`items/*.json` 字段集不变） |
| 图集与贴图 | 18 | `renderer/texture/atlas/**`（`SpriteSource`、`SpriteSources`、五个来源实现，删 `SpriteSourceType`）、`renderer/MaterialMapper`（新增）、三个 `*TextureManager`、`Sheets`、`GuiSpriteManager` | **有**（见 §2.1 / §2.2） |
| 渲染器与实体 | 11 | `renderer/entity/{Cat,Frog,Pig}Renderer`、`EquipmentLayerRenderer`、`PlayerRenderer`、四个 `special/*Renderer`、`ItemInHandRenderer`、`ConduitRenderer` | 无（只换 `Material` 与 atlas 常量的来源） |
| 资源模型 | 8 | `resources/model/**`：新增 `AtlasIds`（14 常量）、`ClientItemInfoLoader`、`EquipmentClientInfo`、`ModelBakery`、`ModelManager` | 无 |
| 数据生成与屏幕 | 9 | `data/AtlasProvider`（新增）、`data/Main`、`data/models/ItemModelGenerators`、`gui/screens/**` 5 个 | 无（trim 贴图路径改写，见 §2.4） |
| 客户端其它 | 6 | `ClientBootstrap`（调 `SpriteSources.bootstrap()`）、`KeyboardHandler`、`multiplayer/{CacheSlot（新增）,ClientLevel,ClientPacketListener}`、`particle/**`、`player/**` | 无 |

> 注意：本补丁**只覆盖 `net/minecraft/client/**` 一侧**。`LateBoundIdMapper` 本身在共享侧，本页对 codec 语义的判断以补丁里 `SpriteSources.java` 的完整改写（[补丁 :2242-2297](../../../refer/diff/48-49.patch#L2242-L2297)）与 14 份资产的实测为准。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w03a（format 48） | 25w04a（format 49） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `9acca901e3564a91250b941cd2c55a55d0b71bca` | `6102118fc64fba5ac798225e1c3618c005e01a51` |
| 客户端 JAR 大小 | 28534222 B | 28606348 B |
| `version.json` 的 `pack_version` | `resource 48` / `data 63`（`world_version` 4304） | `resource 49` / `data 64`（`world_version` 4308） |
| JAR 内 `assets/` 条目数 | 9442 | 9442 |
| `assets/` 新增 / 删除 / 变更 | — | **0 / 0 / 19** |
| `atlases/*.json` 文件数 | 14 | 14（同名同集，全部改写） |
| `lang/en_us.json` 键数 | 7096 | 7109（+13 / −0 / 改 11） |

> 关键：本边界是**文件数一个不变、内容全换**的典型。只按增删统计会得出「零变化」的错误结论；真正的变化在 14 份图集的字段书写方式上，而它恰好是字段等价——这两个事实必须一起给出，否则会误判成「旧图集全部失效」。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 变更 14（图集） | `atlases/{armor_trims,banner_patterns,beds,blocks,chests,decorated_pot,gui,map_decorations,mob_effects,paintings,particles,shield_patterns,shulker_boxes,signs}.json` | `type` 加 `minecraft:` 前缀、值加命名空间、键序变化；见 §2.2 |
| 变更 1（blockstate） | `blockstates/test_block.json` | 变体键 `test_block_mode=` 改为 `mode=`（4 条），见 §2.3 |
| 变更 2（物品定义） | `items/test_block.json`（`block_state_property` 值去前缀）、`items/crossbow.json`（模型树 `condition` → `select`，原版自身重排） | 见 §2.3 / §2.4 |
| 变更 2（语言） | `lang/en_us.json`（+13 / 改 11）、`lang/deprecated.json` | 改的 11 条全是 `commands.test.*`、`structure_block.mode_info.*`、`test_instance_block.*` 的英文文案（`tests` → `test(s)` 等），新增键属新内容 |

---

## 2. 变更分类与红线 12 判定

图集变化属 **A 类（跨命名空间解析结构变化）**：`SpriteSources.CODEC` 的 `type` 判别器换了实现，所有图集文件（含自定义命名空间）都受同一条 codec 约束。测试方块的两个文件属 **B 类（原版内容自身的键改名）**，必须钉死 `assets/minecraft/` 精确路径。

### 2.1 A 类：图集来源注册表换成 `LateBoundIdMapper`

| 层 | 25w03a（format 48） | 25w04a（format 49） |
| :--- | :--- | :--- |
| 注册表 | `private static final BiMap<ResourceLocation, SpriteSourceType> TYPES = HashBiMap.create();` | `private static final LateBoundIdMapper<ResourceLocation, MapCodec<? extends SpriteSource>> ID_MAPPER = new LateBoundIdMapper<>();` |
| 内置来源 | 五个 `public static final SpriteSourceType` 常量（`SINGLE_FILE` / `DIRECTORY` / `FILTER` / `UNSTITCHER` / `PALETTED_PERMUTATIONS`） | 五个常量**全部删除**，改 `bootstrap()` 里五条 `ID_MAPPER.put(ResourceLocation.withDefaultNamespace(...), X.MAP_CODEC)` |
| 判别 codec | `TYPE_CODEC = ResourceLocation.CODEC.flatXmap(TYPES::get, TYPES.inverse()::get)`，再 `TYPE_CODEC.dispatch(SpriteSource::type, SpriteSourceType::codec)` | `CODEC = ID_MAPPER.codec(ResourceLocation.CODEC).dispatch(SpriteSource::codec, mapCodec -> mapCodec)` |
| 单个来源 | `SpriteSource.type()` 返回 `SpriteSourceType`，各实现持有 `public static final MapCodec` 与 `codec()` | `SpriteSource.codec()` 直接返回 `MapCodec<? extends SpriteSource>`，`SpriteSourceType` 删除 |
| 初始化 | 类加载即完成（静态常量） | **必须**调 `SpriteSources.bootstrap()`，由 `ClientBootstrap` 完成（[补丁 :13-16](../../../refer/diff/48-49.patch#L13-L16)） |

**判定：无需迁移（pass-through 正确）。** 两条 codec 都用 `ResourceLocation.CODEC` 解析 `type`，而它会给缺省命名空间的字符串补 `minecraft:`——48 时代合法的 `"type": "single"` 在 49 仍解出 `minecraft:single`。这次重写的实际影响是**注册时机**与**错误信息**（`Unknown type` 变成 dispatch 的未识别类型错误），不是 schema 兼容性。

### 2.2 A 类（实测字段等价）：14 份 `atlases/*.json`

用 `zipfile` 直读两个 JAR 的 14 份文件，去掉所有字符串的 `minecraft:` 前缀后逐键比较：

| 结果 | 文件数 | 文件 |
| :--- | :--- | :--- |
| `sources` 数组的元素**与顺序都相同** | 12 | `banner_patterns`、`beds`、`chests`、`decorated_pot`、`gui`、`map_decorations`、`mob_effects`、`paintings`、`particles`、`shield_patterns`、`shulker_boxes`、`signs` |
| 仅 `paletted_permutations.textures` 数组顺序不同，排序后深度相等 | 2 | `armor_trims`（首项 `trims/entity/humanoid/coast` 变 `.../sentry`）、`blocks`（`leggings,chestplate,helmet,boots` 变 `helmet,chestplate,leggings,boots`） |

差异只有三种形态：①`type` 值 `single` / `directory` / `filter` / `unstitch` / `paletted_permutations` 全部加 `minecraft:`；②`ResourceLocation` 类型的值（`resource`、`palette_key`、`textures[]`、`permutations` 的值）加前缀，而 `DirectoryLister` 的 `source` / `prefix` 仍是 `Codec.STRING`、实测**未加前缀**（[补丁 :2314-2319](../../../refer/diff/48-49.patch#L2314-L2319)）；③JSON 键序变化（`{"type","source","prefix"}` 变 `{"type","prefix","source"}`），不影响解析。

**判定：字段等价，零迁移。** `textures` 数组顺序对 `paletted_permutations` 无语义（它按 `permutations` map 逐项生成精灵，数组只决定遍历次序），而原版 49 自己的 `armor_trims.json` 就是新顺序。**不要为「顺序不同」写改写规则**——那会改动作者文件却改变不了任何画面。

### 2.3 B 类：测试方块的两个文件键改名

| 文件 | 25w03a | 25w04a | 消费者 |
| :--- | :--- | :--- | :--- |
| `assets/minecraft/blockstates/test_block.json` | 变体键 `test_block_mode=` + `accept` / `fail` / `log` / `start` | `mode=` + 同样的四个值 | `BlockModelDefinition` 的 `variants` map 键，必须与 `StateDefinition` 的属性名逐字相同 |
| `assets/minecraft/items/test_block.json` | `"block_state_property": "test_block_mode"` | `"block_state_property": "mode"` | `ItemBlockState` 属性按属性名查表 |

**判定：可做，但价值极低，建议只登记不实现。** 只有覆写了 `test_block`（游戏测试专用方块，1106 份 blockstate 里唯一的测试方块）的包会踩到；改名机械、语义一一对应。项目当前未实现，按「影响面约等于 0」不阻塞发布。

### 2.4 零影响：其余 60 余个 Java 文件与 3 份资产

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `items/crossbow.json` 模型树重排 | `condition(using_item)` 加 `on_true` / `on_false` 变为 `select(charge_type)` 加 `cases` / `fallback` | 原版**替换自己**的定义；作者覆写会整份接管，旧写法在新版仍由同一套 `ConditionalItemModel` / `SelectItemModel` codec 接受 |
| `SelectItemModelProperty` 加 `valueCodec()`、各属性引入 `VALUE_CODEC` | `renderer/item/properties/**` 19 文件 | 纯 Java 侧重构；`items/*.json` 的字段名与取值类型不变 |
| `ComponentMatches`（`minecraft:component`）新增 | [补丁 :1759-1797](../../../refer/diff/48-49.patch#L1759-L1797) | 新增条件类型，按红线 12 不补齐、不伪造 |
| `MaterialMapper`（10 个常量）新增 | [补丁 :1108-1144](../../../refer/diff/48-49.patch#L1108-L1144) | 把「图集 + 路径前缀」成对固化供 `Sheets` 复用，图集 id 与前缀都取自既有值 |
| `AtlasProvider` 数据生成器新增 | [补丁 :66-249](../../../refer/diff/48-49.patch#L66-L249) | 原版图集改由生成器产出，产物路径仍是 `atlases/<id>.json`；运行时仍走 `SpriteSources.FILE_CODEC` |
| `AtlasIds`（14 常量）新增 | [补丁 :2624-2647](../../../refer/diff/48-49.patch#L2624-L2647) | 把散落的 `ResourceLocation.withDefaultNamespace` 图集名收敛成常量；三处 manager 构造参数从字符串变常量，行为不变 |
| `CacheSlot` 新增 | [补丁 :724-881](../../../refer/diff/48-49.patch#L724-L881) | 纯 Java 侧对象生命周期工具 |
| `ItemModelGenerators` 的 trim 贴图路径 | 旧 `"trims/items/" + slot + "_trim_" + textureName` 变 `prefixForSlotTrim(slot)` 加 `assets().assetId(...)`（[补丁 :311-349](../../../refer/diff/48-49.patch#L311-L349)） | 这是**数据生成侧**：新版把「每个材质一张图」改为「基础 trim 图 + 调色板置换」，产物仍是 `textures/trims/items/*_trim.png`（两版 JAR 各 4 张、同名同集）；旧包覆写原路径继续生效 |
| `lang/en_us.json` 的 11 条文案改动 | `commands.test.*`、`structure_block.mode_info.*`、`test_instance_block.*` | 纯英文文案（`tests` 变 `test(s)`、`Missing` 变 `marker`），不涉及键名 |

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [atlases-namespace.md](atlases-namespace.md) | 14 份图集的归一化实测方法与逐份差异形态、`SpriteSources.CODEC` 新旧实现对照、为什么「旧包不写 `minecraft:` 仍合法」、以及「不要为数组顺序写规则」的理由 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `SpriteSources` 注册表改写（`type` 变 `ResourceLocation`） | 否 | — | **pass-through 即完整**（`ResourceLocation.CODEC` 自动补缺省命名空间） |
| 14 份 `atlases/*.json` 加前缀 / 键序变化 | 否 | — | **pass-through 即完整**（字段等价，实测 14/14） |
| `armor_trims` / `blocks` 的 `textures` 数组顺序 | 否 | — | **pass-through 即完整**（顺序无语义） |
| 新增 `ComponentMatches`、`CacheSlot`、`AtlasProvider`、`AtlasIds` | 否（新特性） | — | 红线 12：不补齐、不伪造 |
| `items/crossbow.json` 模型树重排 | 否（原版替换自身） | — | **pass-through 即完整**（旧写法仍被接受） |
| `blockstates/test_block.json` 与 `items/test_block.json` 键改名 | 是（可选，B 类） | 无 | **缺口（影响面约等于 0）**：覆写 `test_block` 的包变体键 `when` 对不上 `mode` 属性，该方块退回无模型 |
| `ItemModelGenerators` trim 路径生成 | 否 | — | **pass-through 即完整**（产物路径与文件集不变） |
| 其余 60 余个 Java 文件 | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L131-L137) 的 `case 48` 只处理马鞍贴图搬迁与 `MountSaddleUpgrades`（属 **47→48** 边界的内容，见 [format-47-to-48](../format-47-to-48/README.md)）；49 没有 `case`，走 `default` 空操作。

测试：`src/test/java/top/syshub/viarp/convert/` 下**没有** `IntermediateFormat48UpgradeTest` 或 `IntermediateFormat49UpgradeTest`（该目录现有 30 个测试类，最新只到 `IntermediateFormat37UpgradeTest`）。若采纳 §4 最后一条的 `test_block` 改名，必须新建 `IntermediateFormat49UpgradeTest`。

全部处置只碰 `assets/minecraft/`。图集是 A 类：作者自定义命名空间的 `assets/<ns>/atlases/*.json` 走同一条 codec，但**本边界没有任何迁移动作**，所以既不改也不报。

### 4.1 为什么「零迁移」是这一边界的正确结论

三步实测都指向同一结论：

1. **结构**：14/14 文件去掉前缀后逐键可比，没有字段增删。
2. **取值**：`type` 的合法集合仍是那 5 个，新实现把它们从「编译期常量」搬到「运行期注册」，名字一字未改。
3. **解析容错**：`ResourceLocation.CODEC` 从不带命名空间的字符串补默认命名空间，48 的写法在 49 仍解出同一个 `ResourceLocation`。

因此既不存在解析失败，也不存在解析出不同目标。**这一边界的正确交付是一份判定依据，而不是一段代码。**

---

## 5. 观察项

1. **「文件数不变 + 内容全换」不等于「必须迁移」**：34→35 的 post 链是文件名不变、schema 换掉，必然解析失败；48→49 的图集同样文件名不变、内容换掉，却因换了 codec 实现而字段等价。**判定必须落到「新 codec 是否还能解出同一语义」，不能停在 diff 有内容这一层。**
2. **注册表式重构会制造假警报**：`BiMap` 换 `LateBoundIdMapper` 在 diff 里是整段删除加整段新增（约 35 行），看起来像 schema 改写，实际只影响注册时机。**读 codec 时要看 `dispatch` 的 key codec 有没有变，那才是兼容性的分水岭。**
3. **原版改自己的模型树不是迁移义务**：`items/crossbow.json` 从 `condition` 换 `select` 属于原版换实现；作者覆写是整份替换，旧的合法写法只要 codec 还认就不需要动。**判断依据是「作者那份文件在新版还解不解得动」。**
4. **测试方块这类「几乎没人覆写」的文件值得单列，但不值得抢优先级**：它是 B 类里最干净的一种（一一对应、无语义歧义），随时可补，且不影响任何其它节点。
