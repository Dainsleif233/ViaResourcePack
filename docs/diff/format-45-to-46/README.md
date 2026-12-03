# Format 45 → 46 源码级变更分析（24w46a → 1.21.4-pre1）

本文档基于反混淆源码补丁 [refer/diff/45-46.patch](../../../refer/diff/45-46.patch)（**49 个客户端类文件**：6 新增 + 41 修改 + 2 删除；共 **1725 行** diff、**93** 个 hunk、**+584 / −259**），结合 24w46a / 1.21.4-pre1 两个官方客户端 JAR 的 `version.json` 与 `assets/` 条目全量比对，梳理资源包格式从 **Format 45**（24w46a）跃迁至 **Format 46**（1.21.4-pre1 起）的变化。

*版本锚点：[45-46.patch:403-404](../../../refer/diff/45-46.patch#L403-L404) 的 `ReportEnvironment` 中 `stringBuilder.append("24w45a")` → `stringBuilder.append("1.21.4-pre1")`。注意锚点串落后一个边界（写的是 24w45a 而非 24w46a），这是原版自己的滞后，不能据此认为锚点指错了边界 —— 本边界的 `pack_version` 由 `{45,60}` 变 `{46,60}`。*

**核心结论**

1. **本边界 `assets/` 零增删**（9380 → 9380，+0 / −0 / ~4），只有 **4 个文件内容变化**：`items/clock.json`、`items/compass.json`、`lang/deprecated.json`、`lang/en_us.json`。这是「结构改写密集、资产条目不变」的典型边界 —— 所有变化都发生在**定义写法**而非文件布局上。
2. **`minecraft:holder_type` 被补丁删除，改名 `minecraft:context_entity_type`**（[补丁 :973-1007](../../../refer/diff/45-46.patch#L973-L1007) 删，[:938](../../../refer/diff/45-46.patch#L938) 新增），并新增 `minecraft:context_dimension`（[:903](../../../refer/diff/45-46.patch#L903)）。`ContextEntityType` 的 `get` 与旧 `HolderType` **逐字相同**（`livingEntity.getType().builtInRegistryHolder().key()`），是纯改名 + 维度拆分。
3. **实测旧名在原版资产里 0 处使用**：24w46a、1.21.4-pre1、1.21.4 三个 JAR 的 `assets/minecraft` 下 grep `holder_type` 全部 0 命中 —— 这个名字只在 44→45 补丁里新增过、45→46 又删掉，**原版从未真正消费它**。对原版零影响；对第三方包若照抄 24w45a 的写法则会失效。
4. **`range_dispatch` 的 `time` 属性被重写**：`numeric/Time.java`（[补丁 :817](../../../refer/diff/45-46.patch#L817)）移除 `natural_only`、新增必填 `source`（`random` / `daytime` / `moon_phase`）。旧包只要用了 `{"type":"minecraft:time"}`（**连字段都不写也算**，因为旧 `natural_only` 有缺省值 `true`），在新版都会因**缺必填 `source` 而整份定义解码失败** —— 这是本边界唯一的硬破坏，且触发面覆盖**所有**用了该属性的旧定义。
5. **`items/clock.json` 与 `items/compass.json` 的顶层结构从 `range_dispatch` 改写为 `select`**：`clock.json` 464 → 937 行，`compass.json` 485 → 733 行，且 `compass.json` 新增 `"target": "none"` 分支（对应 `CompassAngleState.CompassTarget` 新增的 `NONE("none")`，[补丁 :780-816](../../../refer/diff/45-46.patch#L780-L816)）。
6. **`ItemStackModelLoader` 被删、改由 `ClientItemInfoLoader` 承担**（[补丁 :1451](../../../refer/diff/45-46.patch#L1451) 删 / [:1348](../../../refer/diff/45-46.patch#L1348) 增）。二者都遍历 `FileToIdConverter.json("items")` 解析 `ClientItem.CODEC`，日志文案一字不差，只是类名换、结果包成 `LoadedClientInfos(Map<ResourceLocation, ClientItem> contents)`。**`items/` 语义不变**，纯重命名。
7. **`minecraft:view_entity` 是新增谓词**（[补丁 :749](../../../refer/diff/45-46.patch#L749)），`minecraft:empty` 是新增模型类型（[:646](../../../refer/diff/45-46.patch#L646)），`minecraft:team` 是新增 tint（[:199](../../../refer/diff/45-46.patch#L199)）—— 全部属红线 12 纯新增，不迁移。
8. **`LocalTime` 的属性在内部重构但 JSON 字段名不变**（[补丁 :1008-1092](../../../refer/diff/45-46.patch#L1008-L1092)）：改写为 `record Data(String format, String localeId, Optional<TimeZone> timeZone)` + `DATA_MAP_CODEC.flatXmap`，`pattern` / `locale` / `time_zone` 三个字段名逐一保留；新增的只是「构造时试跑一次 `simpleDateFormat.format(new Date())`，非法格式报 `Invalid time format '<fmt>': <msg>`」的早期校验。

---

## 1. 版本与格式跃迁事实（49 个文件全览）

按职责把补丁的 **49** 个文件划分为互斥的 **7 组**（`25 + 10 + 5 + 4 + 3 + 1 + 1 = 49`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 渲染器 | 25 | `renderer/**`：`item/{BlockModelWrapper, ClientItem, EmptyModel(新), ItemModelResolver, ItemModels}`、`item/properties/{conditional, numeric, select}` 九项、`special/SkullSpecialRenderer`、`texture/*` 六项、`ItemInHandRenderer`、`RenderStateShard`、`chunk/SectionRenderDispatcher`、`entity/EntityRenderDispatcher` | **有**（见 §2.1 / §2.2） |
| 物品着色 | 10 | `color/item/*` 一整套：`Constant`、`CustomModelDataSource`、`Dye`、`Firework`、`GrassColorSource`、`ItemTintSource`、`ItemTintSources`、`MapColor`、`Potion`、`TeamColor` | **有**（tint 框架为新增，见 §2.4） |
| 界面 | 5 | `gui/BundleMouseActions`、`components/AbstractSliderButton`、`font/FontTexture`、`font/providers/BitmapProvider`、`screens/reporting/ChatSelectionScreen` | 无 |
| 资源装载 | 4 | `resources/model/{ClientItemInfoLoader(新), ItemStackModelLoader(删), ModelBakery, ModelManager}` | 无（纯重命名 + 流程调整，见 §2.6） |
| 数据生成 | 3 | `data/models/{ItemModelGenerators, ModelProvider}`、`models/model/ItemModelUtils` | 无（生成器侧） |
| 多人 | 1 | `multiplayer/chat/report/ReportEnvironment`（版本锚点在此） | 无 |
| 播放器 | 1 | `player/LocalPlayer` | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 24w46a（format 45） | 1.21.4-pre1（format 46） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `9e9dfb043846a9f40986e6504333e6a81d45ff9b` | `bf810de3190f639944b40a1c8990ffc41f6d5006` |
| 客户端 JAR 大小 | 28308596 B | 28329810 B |
| `version.json` 的 `pack_version` | `resource 45` / `data 60` | `resource 46` / `data 60` |
| JAR 内 `assets/` 条目数 | 9380 | 9380 |
| `assets/` 新增 / 删除 / 变更 | — | **0 / 0 / 4** |
| `assets/minecraft/items/` 文件数 | 1385 | 1385 |
| 首个正式版（同格式） | — | 1.21.4（`{46,61}`，assets 仍 9380） |

> 关键：**1.21.4-pre1 与 1.21.4 同属 Format 46**（`assets` 零变化，只有 `data` 从 60 涨到 61）。资源包迁移的 46 节点应当对齐 **1.21.4**，预发布版只改数据侧。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 变更（`items/`） | `clock.json`（464 → 937 行） | `range_dispatch` + `time` 结构 → `select` + `local_time`/**`time` 分支，见 §2.1 |
| 变更（`items/`） | `compass.json`（485 → 733 行） | 同上，另加 `"target": "none"`，见 §2.1 |
| 变更（`lang/`） | `deprecated.json` | 客户端 classpath，不从资源包读 |
| 变更（`lang/`） | `en_us.json` | 新增 `view_entity` / `context_*` 等提示串，纯文案 |

没有任何 `.png`、`.mcmeta`、`blockstates/`、`models/` 的增删。本边界的迁移问题**全部落在 `items/*.json` 的 predicate / model type 名字上**。

---

## 2. 变更分类与红线 12 判定

> **分类口径**：**A 类** = 跨命名空间解析结构变更（codec / 注册表 / 判别器层面，任何命名空间的同名定义都受同一条约束，迁移规则可扫全命名空间）；**B 类** = 原版内容自身的资产或消费者变更（必须钉死 `assets/minecraft/` 精确路径，自定义命名空间不读不改）；**C 类** = 静默失效（旧素材被新路径取代，文件还在但已无消费者，按「无法消费即删」处置）。

### 2.1 A 类：`range_dispatch` 的 `time` 属性重写（跨命名空间，硬破坏）

| 项 | 24w46a（format 45） | 1.21.4-pre1（format 46） |
| :--- | :--- | :--- |
| `minecraft:time` 的字段 | `natural_only`（可选布尔） | `natural_only` **移除**；新增 `source`（必填，枚举 `random` / `daytime` / `moon_phase`） |
| 旧写法后果 | 合法 | **缺必填 `source` → 整份 `items/<item>.json` 解码失败** |
| 语义对照 | `natural_only` 缺省 `true`：**自然维度**取 `getTimeOfDay`、**非自然维度**（下界/末地）取 `random`；显式 `false`：任何维度都取 `getTimeOfDay` | `source` 单一枚举值，**没有「按维度切换」的等价物**；`"daytime"` 对应 `natural_only:false`，`natural_only:true` 需拆成 `select(context_dimension)` + 两个分支 |

**判定：A 类硬破坏。** 这是本边界唯一「写了就坏」的条目，且 `natural_only` 在旧版是**常见写法**（原版自己 24w46a 的 `clock.json` 就在用），不是边缘特性。迁移时**不能**简单把 `natural_only` 换成 `source` 的一个值：只有 `natural_only:false` 与 `source:"daytime"` 严格等价；缺省（等价 `true`）是**按维度分流**的语义，新版没有单一枚举能表达，只能改写成 `select` + `context_dimension` 双分支（自然维度 `daytime` / 非自然维度 `random`），或退化为近似值并告警。

### 2.2 A 类：`holder_type` 改名 `context_entity_type`（纯改名，可精确映射）

| 项 | 24w46a（format 45） | 1.21.4-pre1（format 46） |
| :--- | :--- | :--- |
| 属性名 | `minecraft:holder_type` | `minecraft:context_entity_type` |
| 实现 | [HolderType.java:973-1007 删除](../../../refer/diff/45-46.patch#L973-L1007)（30 行） | [ContextEntityType.java:938 新增](../../../refer/diff/45-46.patch#L938) |
| `get` 表达式 | `livingEntity.getType().builtInRegistryHolder().key()` | **逐字相同** |
| 新增兄弟属性 | 无 | `minecraft:context_dimension`（[补丁 :903](../../../refer/diff/45-46.patch#L903)），`get` 返回 `clientLevel.dimension()` |
| 原版是否用过旧名 | **否**（24w46a 的 `assets/minecraft` 下 0 处） | — |

**判定：A 类，可一对一等价改写。** 因为 `get` 表达式逐字相同，这条改名在语义上**零损失**，可以安全自动迁移。原版自己都没用过旧名，说明它是 24w45a 引入后立刻废弃的实验性属性。

### 2.3 A 类：`clock.json` / `compass.json` 的结构改写（原版内部调整，不迁旧包）

`clock.json` 从 `range_dispatch`（`property: "time"` + `entries` 的 `threshold`）改成 `select`（`property: "local_time"` + `cases` 的 `when`），`compass.json` 改成 `select`（`context_dimension`）并新增 `"target":"none"` 分支。

**判定：这是原版对自己两个物品定义的重写，不是格式规范变化** —— 旧包若是照抄 24w46a 的 `clock.json`（既有可能，因为它是官方文件），迁移后仍能正常解码：`range_dispatch` + `time` 在 46 仍然受支持，只是 `natural_only` 字段没了（见 §2.1）。所以本条按 §2.1 处理即可，**不额外生成 select 结构**。

### 2.4 A 类（纯新增，红线 12 不迁移）

| 新增项 | 位置 | 为什么旧包不需要 |
| :--- | :--- | :--- |
| `minecraft:view_entity` 谓词 | [补丁 :749](../../../refer/diff/45-46.patch#L749) | 新谓词名，旧 `items/*.json` 不可能写 |
| `minecraft:empty` 模型类型 | [补丁 :646](../../../refer/diff/45-46.patch#L646) | 新 `type` |
| `minecraft:team` tint、`Constant` / `Dye` / `Firework` / `MapColor` / `Potion` 等 `ItemTintSource` 子类型 | [补丁 :1-241](../../../refer/diff/45-46.patch#L1-L241) | 整套 tint 框架是新结构，旧包用 `overrides` 而非 tint |
| `minecraft:context_dimension` | [补丁 :903](../../../refer/diff/45-46.patch#L903) | 新属性名 |
| `CompassAngleState` 的 `NONE("none")` 分支 | [补丁 :780-816](../../../refer/diff/45-46.patch#L780-L816) | 新枚举值，旧包不会写 `"target":"none"` |
| `ClientItem` 的可选 `properties.hand_animation_on_swap` | [补丁 :617-645](../../../refer/diff/45-46.patch#L617-L645) | 新可选字段，缺省行为不变 |

### 2.5 B 类：本边界没有失去消费者的旧资产 —— 该组为空

`assets/` 零增删，没有任何文件被删或失去消费者。

### 2.6 零影响

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `ItemStackModelLoader` → `ClientItemInfoLoader` | [补丁 :1348 / :1451](../../../refer/diff/45-46.patch#L1348-L1451) | 同遍历 `items/`、同 `ClientItem.CODEC`、同日志文案，纯类名替换 |
| `LocalTime` 内部改 `Data` record | [补丁 :1008-1092](../../../refer/diff/45-46.patch#L1008-L1092) | `pattern` / `locale` / `time_zone` 字段名不变，新增的只是早期格式校验 |
| `SkullSpecialRenderer` 再改 | [补丁 :1105](../../../refer/diff/45-46.patch#L1105) | 仍走 `textures/entity/<path>` 与 44→45 确立的约定一致 |
| `AbstractTexture` / `OverlayTexture` / `ReloadableTexture` / `SpriteContents` / `TextureAtlas` / `TextureManager` | [补丁 :1167-1347](../../../refer/diff/45-46.patch#L1167-L1347) | 纹理生命周期实现，路径与图集装配规则不变 |
| `ItemModelResolver` / `ItemModels` / `BlockModelWrapper` / `ModelBakery` / `ModelManager` | [补丁 :605-738](../../../refer/diff/45-46.patch#L605-L738) / [:1556](../../../refer/diff/45-46.patch#L1556) / [:1635](../../../refer/diff/45-46.patch#L1635) | 烘焙流程内部调整，`items/` 与 `models/` 的查找路径不变 |
| `data/models/{ItemModelGenerators, ModelProvider}`、`ItemModelUtils` | [补丁 :242-328](../../../refer/diff/45-46.patch#L242-L328) | 数据生成器侧代码，产物才是资源包内容 |
| `gui/*`、`font/*`、`ChatSelectionScreen`、`LocalPlayer` 等 | 补丁余项 | 界面与客户端逻辑 |

---

## 3. 子文档索引

本边界没有需要单独展开的子主题，全部内容收在本文件的 §1 与 §2：变更面只有一处资源包可见语义，其余文件为引擎重构或新内容，逐条判定已在 §2 的表格里给出。

## 4. 迁移实现对比与结论

| 变更项 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `range_dispatch` 的 `time.natural_only` 被移除、`source` 变必填 | **是**（A 类硬破坏，缺 `source` 整份定义失败） | 无。[IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L121-L137) 的 switch 只有 `case 44`（:121-126）/ `case 47`（:127-130）/ `case 48`（:131-137），**没有 `case 45`、也没有 `case 46`**，两个节点均 pass-through | **缺口** |
| `minecraft:holder_type` → `minecraft:context_entity_type` | 是（可精确映射，`get` 逐字相同） | 无 | **缺口（可精确修复）** |
| `clock.json` / `compass.json` 改 `select` | 否（旧 `range_dispatch` 写法在 46 仍合法） | — | 正确不处理，按 §2.1 处理 `time` 即可 |
| `minecraft:view_entity` / `empty` / `team` / `context_dimension` / `target:none` / `hand_animation_on_swap` | 否（红线 12 纯新增） | — | 正确不处理 |
| `ItemStackModelLoader` → `ClientItemInfoLoader` | 否（纯重命名） | — | 零影响，pass-through 即完整 |
| `LocalTime` 内部重构 | 否（字段名不变） | — | 零影响，pass-through 即完整 |
| 纹理链与烘焙流程调整 | 否 | — | pass-through 正确 |

### 4.1 缺口细节：两条 A 类变更都没有规则

当前 46 节点完全 pass-through（switch 里没有 `case 46`）。而本边界的两条变更都在**旧包合法写法**的范围内：

- `natural_only` 在原版 24w46a 的 `clock.json` 里就在用，第三方包抄它的概率极高；更要紧的是它**有缺省值 `true`**，所以连「没写过这个字段」的旧包也会中招 —— 只要 `type` 是 `minecraft:time` 就必定缺 `source`，整份 `items/<item>.json` 失效（回退 missing model，时钟变紫黑方块），且不报加载错误。
- `holder_type` 虽然原版没用过，但 24w45a 的补丁刚把它加进 `SelectItemModelProperties`，任何按 24w45a 源码写包的作者都可能用到；改名后旧名在 `byNameCodec` 处直接解码失败，同样整份定义作废。

按「无法消费即删」口径：`time` 的 `natural_only` **不能无损自动改写** —— 缺省语义是按维度分流，正确做法是生成 `select` + `context_dimension` 的 `daytime`/`random` 双分支（结构等价），或至少补 `source: "daytime"` 并告警「非自然维度行为已变」；`holder_type` 则应当**直接改名**（无损）。两者都不需要删文件，只需要改写 `items/*.json` 内的属性 —— 这与 [ItemEntrypointUpgrade](../../../src/main/java/top/syshub/viarp/convert/intermediate/ItemEntrypointUpgrade.java) 现有的「只做入口重写、不碰内部谓词」边界正交，需要新的规则类。

---

## 5. 观察项

1. **`assets` 零增删却有硬破坏**：这是「条目数不变、语义变坏」的典型，说明**不能只靠 `assets` 差分判断某个边界是否零影响**，必须读补丁里的 codec / `ID_MAPPER` 注册表差异。
2. **`ReportEnvironment` 锚点滞后一个边界**：45-46 补丁里的串是 `24w45a` → `1.21.4-pre1`，跳过了 24w46a。写文档时若拿补丁的旧串当「上界」会错判成 44→46。正确做法是两个 JAR 的 `pack_version` 对照。
3. **`holder_type` 是「引入即废弃」的短命属性**：44→45 加、45→46 删，原版资产从未使用。这类属性的迁移价值低但成本也低（纯字符串替换），值得做。
4. **1.21.4-pre1 与 1.21.4 同格式**：迁移的对齐点应当是正式版 1.21.4（`{46,61}`），预发布版只动数据侧，不必单独建节点。
5. **`local_time` 在本边界获得早期格式校验**（非法 `pattern` 在构造期就报错，而不是等到首次求值），这会让原本「静默显示默认值」的错误包变成「整份定义解码失败」—— 迁移时若遇到可疑 `pattern`，值得主动验证。
