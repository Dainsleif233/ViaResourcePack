# Format 30 → 31 源码级变更分析（24w12a → 24w13a）

本文档基于反混淆源码补丁 [refer/diff/30-31.patch](../../../refer/diff/30-31.patch)（**50 个客户端类文件**：48 个修改 + 2 个新增，共 **2050 行** diff、**135** 个 hunk、**585** 增 / **272** 删，新增文件为 `FlyStraightTowardsParticle.java` 与 `OminousItemSpawnerRenderer.java`，删除文件 **0** 个，全部位于 `net/minecraft/client/**`），结合 `24w12a` / `24w13a` 两个官方客户端快照的 **asset index 全量比对**（`3858` → `3887` 个对象）与本地 `26.4` 反编译源码消费链核对，梳理资源包格式从 **Format 30**（`24w12a`）跃迁至 **Format 31**（`24w13a` 起）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `24w12a` → `24w13a` 为锚点确认（[补丁 :1105-1106](../../../refer/diff/30-31.patch#L1105-L1106)）。本边界只跨 `24w13a` 一个快照，格式链上 30 → 31 相邻、无跳号。*

**核心结论**

1. **本边界唯一触及资源包定义结构的变化，是两个原版 blockstate 新增了 `ominous` 状态维度，且旧写法仍然合法**：`blockstates/trial_spawner.json` 的 6 个 variant 键全部变为以 `ominous=false,` 为前缀、并新增 6 个 `ominous=true,` 变体（6 → 12）；`blockstates/vault.json` 的 16 个键同样加前缀、并新增 16 个 `ominous=true,` 变体（16 → 32）。驱动原因是 `24w13a` 给 `TrialSpawnerBlock` / `VaultBlock` 新增了 `BooleanProperty OMINOUS`（默认 `false`，`26.4` 的 `TrialSpawnerBlock.java:31,35,40` 与 `VaultBlock.java:43,47,74` 仍在用同一属性）。**旧包的 variant 键在语义上是新键集合的超集匹配**（`VariantSelector.predicate` 只对写出来的属性做 `equals` 约束），既不报错也不失配，因此**不需要也不应该迁移**。详见 [ominous-content-and-blockstates.md](ominous-content-and-blockstates.md)。
2. **Codec → MapCodec 的全面迁移没有改变任何 JSON 文本结构**：图集 `sources`（`SpriteSourceType` / `SpriteSources` / 5 个内置 source）、GUI sprite 缩放（`GuiMetadataSection` / `GuiSpriteScaling`）、字形提供器（`GlyphProviderDefinition` / `BitmapProvider` / `TrueTypeGlyphProviderDefinition` / `UnihexProvider` / `FontManager`）、`pack.mcmeta` 的 `language` 段（`LanguageMetadataSection`）、聊天记录（`LoggedChatEvent` / `LoggedChatMessage`）全部只是把 `Codec` 换成 `MapCodec`、把 `ExtraCodecs.validate/strictOptionalField/withAlternative` 换成对应的实例方法，**字段名、字段类型、嵌套层级一字未动**。旧包的定义文件逐字节兼容。详见 [codec-migration-and-schema-stability.md](codec-migration-and-schema-stability.md)。
3. **其余改动全部是 1.21 内容侧新增与纯 Java 重构，不产生任何迁移职责**：新增 53 个原版资源文件（`textures/block/vault_*_ominous.png` 8 张、`trial_spawner_*_ominous.png` 5 张、7 张 `mob_effect` 图标、`small_gust_0..6` 与 `trial_spawner_detection_ominous_0..4` 等）、6 份 `particles/*.json`、9 个 block/item 模型、14 个新声音事件（`sounds.json` 事件数 `1590 → 1604`、**移除 0 修改 0**）；代码侧新增 9 处粒子注册（其中 4 个是新写的 provider 内部类）、5 个世界事件码（2013 / 3018 / 3019 / 3020 / 3021）、`OminousItemSpawnerRenderer` 与 `MobEffectTextureManager` 的 `bad_omen_121` 分支。按红线 12，**新版本新增内容一律不补齐**。
4. **补丁里没有任何资源路径字面量被删除**：逐行扫描所有增删行里的字符串字面量，删除侧只有日志/选项文案（`"Error parsing option value "`、`"Failed to parse atlas definition {} in pack {}"`、`"Could not retrieve profile key pair"` 等）、`"24w12a"`、`"filter"`、`"scaling"`、`"inventory.hotbarInfo"` 与空串，**没有任何一个含 `/` 的资源路径**；新增侧只多出 `"24w13a"`、`"bad_omen_121"`、`"options.telemetry.disabled"`。这说明**格式 31 不存在「旧路径被新路径取代」的死文件**——没有需要按「无法消费即删」处理的旧素材。
5. **迁移实现对比：格式 31 的正确实现就是 pass-through（完整）**。节点 `31` 已收录进 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L59-L63) 没有 `case 31` ——这正是完整实现：本边界没有任何「旧包既有内容的定义方式发生变化」的项需要处理，dispatch 到该节点时工作副本原样通过、不增删不改任何文件（见 §4.1）。

---

## 1. 版本与格式跃迁事实（50 个文件分组全览）

按职责将 [refer/diff/30-31.patch](../../../refer/diff/30-31.patch) 的 **50** 个文件划分为互斥的 **4 组**（`17 + 9 + 11 + 13 = 50`）：

- **资源包定义的解析层：Codec → MapCodec 迁移**（17 文件，全部为修改）
  - 图集：`SpriteSourceList`、`SpriteSourceType`、`SpriteSources`、`sources/DirectoryLister`、`sources/PalettedPermutations`、`sources/SingleFile`、`sources/SourceFilter`、`sources/Unstitcher`（8）
  - GUI sprite 元数据：`GuiMetadataSection`、`GuiSpriteScaling`（2）
  - 字体：`FontManager`、`providers/BitmapProvider`、`providers/GlyphProviderDefinition`、`providers/TrueTypeGlyphProviderDefinition`、`providers/UnihexProvider`（5）
  - 其它：`LanguageMetadataSection`（`pack.mcmeta` 的 `language` 段）、`WeightedBakedModel`（record 访问器 `getData` → `data`）（2）
- **1.21 内容侧：粒子、实体渲染与状态效果图标**（9 文件，2 新增 + 7 修改）
  - 粒子：`BreakingItemParticle`（+`CobwebProvider`）、`FlyStraightTowardsParticle`（**新增**，79 行）、`GustParticle`（+`SmallProvider`）、`ParticleEngine`（6 处注册）、`TerrainParticle`（抽 `createTerrainParticle` + `DustPillarProvider`）
  - 渲染：`LevelRenderer`（+5 个事件码，`TrialSpawner` 粒子调用签名扩展）、`EntityRenderers`、`OminousItemSpawnerRenderer`（**新增**，45 行）
  - 状态效果：`MobEffectTextureManager`
- **会话状态、聊天记录与遥测**（11 文件，全部为修改）
  - 聊天：`ChatComponent`（`storeState`/`restoreState`）、`GuiMessage`、`ClientPacketListener`、`CommonListenerCookie`、`ClientConfigurationPacketListenerImpl`、`ClientHandshakePacketListenerImpl`、`LoggedChatEvent`、`LoggedChatMessage`
  - 账号：`AccountProfileKeyPairManager`（改非阻塞）
  - 遥测：`TelemetryEventType`、`TelemetryPropertyMap`
- **GUI 交互、选项与版本锚点**（13 文件，全部为修改）
  - `Minecraft`、`Options`、`OptionInstance`、`GuiGraphics`、`OptionsScreen`、`Screen`、`VideoSettingsScreen`、`CreativeModeInventoryScreen`、`ConfirmExperimentalFeaturesScreen`、`CreateWorldScreen`、`HotbarManager`、`Hotbar`、`ReportEnvironment`

### 1.1 快照资产的全量比对口径

`24w12a` / `24w13a` 的官方客户端 JAR 里 **不内嵌真实资源**（只有 `assets/.mcassetsroot` 一个占位文件），因此资产差异必须以两个快照各自的 asset index 为准：

| 项目 | 24w12a（format 30） | 24w13a（format 31） |
| :--- | :--- | :--- |
| asset index id | `15` | `16` |
| index 对象总数 | `3858` | `3887`（**+29**） |
| `assets/minecraft` 文件数 | `8378` | `8431`（**+53**，移除 **0**） |
| 内容变更文件 | — | `11` 个（2 个 blockstate + 1 个 `lang` + 8 张 vault 贴图） |
| `sounds.json` 事件数 | `1590` | `1604`（新增 14、移除 0、修改 0） |
| `pack_version` | `resource 30` / `data 36`（`world_version` 3824） | `resource 31` / `data 37`（`world_version` 3826） |

index 层面新增的 29 个对象**全部是音频**：`block/cobweb/{break1..6,step1..6}`（12）、`block/trial_spawner/{about_to_spawn_item, ambient_charged1..5, charge_activate, spawn_item1..3, spawn_item_begin1..3}`（12）、`event/mob_effects/{bad_omen, raid_omen, trial_omen}`（3）、`item/ominous_bottle/dispose`（1）。

### 1.2 新增的 53 个 `assets/minecraft` 文件全清单

| 分类 | 数量 | 文件 |
| :--- | :--- | :--- |
| `models/block` | 7 | `trial_spawner_{active,ejecting_reward,inactive}_ominous.json`、`vault_{active,ejecting_reward,ominous,unlocking}_ominous.json` |
| `models/item` | 2 | `ominous_bottle.json`、`ominous_trial_key.json` |
| `particles` | 6 | `infested`、`ominous_spawning`、`raid_omen`、`small_gust`、`trial_omen`、`trial_spawner_detection_ominous` |
| `textures/block` | 13 | `trial_spawner_{side,top}_{active,inactive}_ominous.png` + `trial_spawner_top_ejecting_reward_ominous.png`（5）、`vault_{bottom,front_ejecting,front_off,front_on,side_off,side_on,top,top_ejecting}_ominous.png`（8） |
| `textures/item` | 2 | `ominous_bottle.png`、`ominous_trial_key.png` |
| `textures/mob_effect` | 7 | `bad_omen_121`、`infested`、`oozing`、`raid_omen`、`trial_omen`、`weaving`、`wind_charged` |
| `textures/particle` | 16 | `infested`、`ominous_spawning`、`raid_omen`、`trial_omen`（4）+ `small_gust_0..6`（7）+ `trial_spawner_detection_ominous_0..4`（5） |

---

## 2. 变更分类与红线 12 判定

### 2.1 唯一的资源包定义结构变化：blockstate 新增 `ominous` 维度（判定不迁移）

| 项目 | 格式 30（24w12a） | 格式 31（24w13a） | 旧包覆写后的后果 |
| :--- | :--- | :--- | :--- |
| `blockstates/trial_spawner.json` | 6 个键：`trial_spawner_state=X` | 12 个键：`ominous=false,trial_spawner_state=X` + `ominous=true,trial_spawner_state=X` | 旧键仍被解析，匹配 `ominous` 两种取值的**全部**状态 |
| `blockstates/vault.json` | 16 个键：`facing=F,vault_state=V` | 32 个键：`facing=F,ominous=false,vault_state=V` + `ominous=true,...` | 同上 |
| 方块状态定义 | 无 `ominous` 属性 | `TrialSpawnerBlock.OMINOUS` / `VaultBlock.OMINOUS`（`BooleanProperty`，默认 `false`） | 旧包不写该属性 → 不做约束 → 超集匹配 |

**为什么不需要迁移**：`VariantSelector.predicate`（`26.4` 的 `src/net/minecraft/client/renderer/block/dispatch/VariantSelector.java`）把键按 `,` 切开、按 `=` 限 2 段，逐个 `stateDefinition.getProperty(propertyName)` 查属性并比较取值；**没写出来的属性不参与匹配**。旧包的 `trial_spawner_state=active` 因此同时匹配 `ominous=false,trial_spawner_state=active` 与 `ominous=true,trial_spawner_state=active` 两个状态，作者原意（该状态的方块外观）完整保留，只是不会因 `ominous` 而切换模型——而 `ominous` 的模型本来就是 1.21 的新内容，按红线 12 不得凭空补齐。

**旧包不会因此加载失败**（三层容错，`26.4` 逐一核对）：

| 层 | 文件 | 行为 |
| :--- | :--- | :--- |
| 定义解析 | `resources/model/BlockStateModelLoader.java:65-81`（日志在 :79） | 单份定义解析失败只 `LOGGER.error("Failed to load blockstate definition {} from pack {}")` 并继续；:82-88 再兜一层 |
| 变体匹配 | `renderer/block/dispatch/BlockStateModelDispatcher.java:83-97`（`SimpleModelSelectors.instantiate`，日志在 :94） | 单个 variant 抛异常只 `LOGGER.warn("Exception loading blockstate definition: '{}' for variant: '{}'")`，只丢该变体 |
| 模型兜底 | `renderer/block/BlockStateModelSet.java:20-22` | `get(state)` 未命中返回 `missingModel`（紫黑格），不影响整包 |

即便作者手写过未知属性名（例如自己臆造 `ominous` 之外的新属性），后果也只是该 variant 被 warn 掉、回退原版，而非资源包被拒。

### 2.2 Codec → MapCodec 迁移：JSON 文本结构零变化

迁移矩阵与逐条字段证据见子文档 [codec-migration-and-schema-stability.md](codec-migration-and-schema-stability.md)。一句话结论：**这次迁移只动 Java 侧的 Codec 装配方式，序列化出来的 JSON 形状完全不变**，所以旧包的 `atlases/*.json`、`*.png.mcmeta` 的 `{"gui":{"scaling":{...}}}`、`font/*.json`、`pack.mcmeta` 的 `language` 段都逐字节兼容。

### 2.3 纯新增内容：一律不补齐（红线 12）

| 新增内容 | 位置 | 判定 |
| :--- | :--- | :--- |
| `ominous` 变体模型与贴图（7 + 13） | `models/block`、`textures/block` | 不补齐：旧包不存在这些定义，缺省回退原版 |
| `ominous_bottle` / `ominous_trial_key` | `models/item`、`textures/item` | 不补齐：新物品 |
| 6 份 `particles/*.json`（`small_gust`、`ominous_spawning`、`trial_spawner_detection_ominous` 等） | `particles` | 不补齐：新粒子类型；注意 `trial_spawner_detection.json` 的名字**没有变**（`26.4` 的 `ParticleTypes.java:157` 注册 id 仍是 `trial_spawner_detection`），所以旧包对该文件的自定义仍然生效 |
| 7 张 `mob_effect` 图标 | `textures/mob_effect` | 不补齐：新状态效果（`infested`/`oozing`/`raid_omen`/`trial_omen`/`weaving`/`wind_charged`） |
| `bad_omen_121.png` | `textures/mob_effect` | 不补齐：仅在 `FeatureFlags.UPDATE_1_21` 开启时由 `MobEffectTextureManager` 取用（[补丁 :1766](../../../refer/diff/30-31.patch#L1766)）；旧的 `bad_omen.png` 两版 sha1 相同（`5cecbcfa…`）、内容未变，旧包覆写照常生效 |
| 14 个新声音事件 | `sounds.json` | 不补齐：纯新增，移除 0 / 修改 0 |
| 9 处粒子注册、5 个世界事件码 | `ParticleEngine` / `LevelRenderer` | 不补齐：新粒子类型的渲染实现，与旧包的资源文件名无关 |
| `OminousItemSpawnerRenderer` | 新增 45 行 | 不补齐：新实体渲染器，取 `TextureAtlas.LOCATION_BLOCKS`（方块图集），不引入新贴图路径 |

### 2.4 零资源包影响的纯 Java 重构

| 文件 | 变化 | 对资源包 |
| :--- | :--- | :--- |
| `Options` / `VideoSettingsScreen` | guiScale 的 `resizeDisplay()` 副作用统一由 `Options.guiScale` 回调承担（[补丁 :660-707](../../../refer/diff/30-31.patch#L660-L707)），Ctrl 滚轮缩放的边界判定改为 `[min, max]` 闭区间 | 无（纯 GUI） |
| `OptionsScreen` | 遥测按钮在 `!allowsTelemetry()` 时禁用并挂 `options.telemetry.disabled` tooltip（[补丁 :610-621](../../../refer/diff/30-31.patch#L610-L621)） | 无（新增语言键，旧包不涉及） |
| `CreativeModeInventoryScreen` | `DataComponents.CUSTOM_NAME` → `DataComponents.ITEM_NAME`（[补丁 :708-719](../../../refer/diff/30-31.patch#L708-L719)） | 无（存档侧组件） |
| `Screen` / `GuiGraphics` | 叙述控件排序改 `stream().sorted(...).toList()`、tooltip 列表改可变集合 | 无 |
| `ChatComponent` / `GuiMessage` / `Client*PacketListener` / `CommonListenerCookie` | 拆出 `storeState()` / `restoreState(State)`，配置阶段交接聊天队列与已读状态 | 无（协议状态机） |
| `AccountProfileKeyPairManager` | 全链路改非阻塞（`Util.nonCriticalIoPool()`，失败返回 `null` 不抛） | 无 |
| `HotbarManager` / `Hotbar` / `Minecraft` / `OptionInstance` | `Util.getOrThrow` → `DataResult.getOrThrow`；`saveWithFullMetadata` → `saveCustomOnly`；非 MSA 走 `UserApiService.OFFLINE` | 无 |
| `ConfirmExperimentalFeaturesScreen` / `CreateWorldScreen` | 增加 `PackList` 字段并在 `repositionElements` 里 `updateSize` | 无（实验性开关确认屏的布局） |
| `LoggedChatEvent` / `LoggedChatMessage` / `Telemetry*` | CODEC 改 MapCodec；遥测事件与属性表扩容 | 无 |
| `WeightedBakedModel` | record 访问器 `getData()` → `data()` | 无（模型选择逻辑不变） |

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁文件 |
| :--- | :--- | :--- |
| [ominous-content-and-blockstates.md](ominous-content-and-blockstates.md) | `ominous` 状态维度的完整取证：两个 blockstate 的键位对照、`VariantSelector` 的超集匹配语义、三层容错、1.21 新增模型/贴图/粒子/音效清单与「不补齐」判定、`bad_omen_121` 的实验开关分支 | `TrialSpawnerBlock` / `VaultBlock` 相关资源 + `MobEffectTextureManager` + `LevelRenderer` + `ParticleEngine` |
| [codec-migration-and-schema-stability.md](codec-migration-and-schema-stability.md) | Codec → MapCodec 迁移的 5 组矩阵（图集 source / GUI scaling / 字形提供器 / `language` 段 / 聊天记录）、每组「字段名与嵌套结构未变」的逐条证据、旧包定义为何逐字节兼容、以及这次迁移暴露的唯一真实风险面 | `SpriteSources` 系列、`GuiSpriteScaling`、`GlyphProviderDefinition` 系列、`LanguageMetadataSection`、`LoggedChat*` |

---

## 4. 迁移实现对比与结论

| 差异项 | 格式 30（24w12a） | 格式 31（24w13a） | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `30` | 节点 `31` | [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 已含 `31` | **已实现** |
| **节点分支** | `case 30` → `splitMapIcons` | 无 `case 31` | [IntermediatePackUpgrades.apply](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L59-L63) 的 `switch (entered.major())` 落到 `default` 时不做任何事 | **完整（pass-through 即正确实现）**，论证见 §4.1 |
| **blockstate 新增 `ominous` 维度** | 6 / 16 个键 | 12 / 32 个键 | 无处理 | **完整（无需迁移）**：旧键是超集匹配、语义仍正确；`ominous` 的模型属新内容不补齐（§2.1 / §2.3） |
| **Codec → MapCodec（图集 / GUI scaling / 字体 / language / 聊天）** | `Codec` | `MapCodec` | 无处理 | **完整（无需迁移）**：JSON 文本结构未变，旧包定义逐字节兼容 |
| **新增 53 个原版资源 + 14 个声音事件** | 不存在 | 新增 | 无处理 | **完整（遵从红线 12）**：纯新增不补齐 |
| **旧路径死文件** | — | — | 无处理 | **完整（不存在）**：本 patch 未删除任何资源路径字面量（核心结论 4） |
| **单元测试** | — | — | 无新增用例 | **完整**：无新增迁移职责，`31` 的合法性由 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 收录保证，理由见 §4.2 |

### 4.1 为什么「没有 `case 31`」就是完整实现

迁移框架的职责边界是「旧包**既有内容**在新版本中**定义方式发生变化**时的等价适配」（红线 12）。逐条对照本边界的四类变化：

1. **旧包定义仍在原路径、仍是原结构**：blockstate 的旧 variant 键、`atlas` 的 `sources`、`.mcmeta` 的 `gui.scaling`、`font` 的 provider 定义、`pack.mcmeta` 的 `language` 段全部照旧解析——没有任何「定义方式变化」需要改写；
2. **超集匹配让旧定义自动覆盖新状态**：blockstate 少了 `ominous` 约束不是「写得不对」，而是「不区分」，这正是作者在 24w13a 之前唯一可能的表达；
3. **新增内容禁止补齐**：`ominous` 模型、`ominous_bottle`、6 类新粒子、7 个新状态效果图标全是 1.21 的内容，补齐即伪造；
4. **没有死文件**：补丁未删任何资源路径，所以也不存在「按无法消费即删」的清理对象。

四条同时成立 ⇒ 该节点对工作副本的正确操作是**什么都不做**。写一个空 `case 31: break;` 与不写它在行为上完全等价，因此保持 `switch` 的表面积（只登记真正有迁移职责的节点）更贴近实际语义，也避免读者误以为 31 有特殊规则。

### 4.2 为什么没有新增单元测试

单元测试的价值是固定「有分支的规则」。节点 31 没有任何分支，新增一个「升级到 31 后文件逐字节不变」的用例只是在测试 `for` 循环不写盘，收益为零。

`31` 的合法性由 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 收录保证（`knows` 只认这张表），路由相邻性由 [PackFormatHistoryTest](../../../core/src/test/java/top/syshub/viarp/convert/PackFormatHistoryTest.java) 的 `knowsReleasedAndRejectsSkippedFormats` / `routeFollowsOnlyReleasedFormatsUpwardAndStopsAtLastClientTarget` 所测的同一套机制保证——这两个用例覆盖的是「表驱动」的正确性，而不是逐个节点列举；因此无需为 31 单独补一个 pass-through 用例。

### 4.3 与前序节点无冲突

- 节点 `30`（`splitMapIcons`）产出的 `textures/map/decorations/*.png` 在 31 仍然被 `map_decorations` 目录源扫描（`26.4` 的 `AtlasProvider` 未变），不会被 31 的改动影响；
- 节点 `29`（`PostEffect29Upgrades`）删除的退役后处理在 31 没有回潮；
- 节点 `25` 的云片元迁移依赖的 `rendertype_clouds` 在 `24w13a` 仍存在（本 patch 未触及 `shaders/**` 任何文件）。

---

## 5. 观察项（不构成本边界迁移项）

1. **`lang/en_us.json` 的两处值变化只影响原版文案**：`advancements.adventure.under_lock_and_key.description`（`Use a Trial Key on a Vault` → `Unlock a Vault with a Trial Key`）与 `advancements.adventure.who_needs_rockets.description`（`...7 blocks` → `...8 blocks`）。旧包若覆写该语言文件，会连同这两条旧文案一起生效——这是「作者自己的翻译」而非缺陷，不做改写；新增的 41 个键属于新内容，不补齐。
2. **8 张 `vault` 贴图被重绘**（`vault_{bottom,front_ejecting,front_off,front_on,side_off,side_on,top,top_ejecting}.png`）：这是原版素材的美术更新，不是路径或布局变更；旧包覆写的同名贴图仍然生效，尺寸与 UV 未变。
3. **`trial_spawner_detection` 的注册名与文件名不一致**：`ParticleEngine` 里注册的枚举常量已改名为 `TRIAL_SPAWNER_DETECTED_PLAYER` / `TRIAL_SPAWNER_DETECTED_PLAYER_OMINOUS`，但 `26.4` 的 `ParticleTypes.java:157` 注册 id 仍是字符串 `trial_spawner_detection`，因此 `particles/trial_spawner_detection.json` 这个**文件名没有变**，旧包覆写继续生效。
4. **`MobEffectTextureManager` 在 `26.4` 已不存在**（`26.4` 源码树里 `gui/Hud.java:500` 用 `id.withPrefix("mob_effect/")` 直接拼精灵名，图集由 `client/data/AtlasProvider.java:71` 的 `DirectoryLister("mob_effect", "mob_effect/")` 扫描 `mob_effect` 目录）。`bad_omen_121` 因此只是一个快照期的实验性精灵，`1.20.5` 的 JAR 里仍带该 PNG，但已无消费方；不作为迁移项。
5. **补丁统计**：2050 行 / 135 个 hunk / 50 文件（48 改 + 2 增 + 0 删），`+585 / -272`。文件数最多的语义组是「资源包定义的解析层」17 个，但这些文件里的改动全部是机械的 Codec 装配改写（`create` → `mapCodec`、`ExtraCodecs.X` → `Codec.X`），没有任何字段增删——这也是本边界「只有解析实现变了、磁盘格式没变」的直观体现。
