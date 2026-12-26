# Format 32 → 33 源码级变更分析（1.20.6 → 24w18a）

本文档基于反混淆源码补丁 [refer/diff/32-33.patch](../../../refer/diff/32-33.patch)（**79 个客户端类文件**：41 改 + 18 新增 + 20 删除，共 **5072 行** diff、**160** 个 hunk、**+1833 / −1944**），结合 `1.20.6` / `24w18a` 两个官方客户端 JAR 的 `version.json`、asset index 与 `assets/` 条目全量 CRC 比对、asset index 内 `sounds.json` 逐事件比对，以及本地 `26.4` 反编译源码（git `ad229544e`）的消费链核对，梳理资源包格式从 **Format 32**（`1.20.5-pre4` ～ `1.20.6`）跃迁至 **Format 33**（`24w18a` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"1.20.6"` → `"24w18a"` 为锚点确认（[补丁 :3968-3974](../../../refer/diff/32-33.patch#L3968-L3974)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 32, data 41}` 与 `{resource 33, data 42}`（`world_version` `3839` → `3940`）。*

**核心结论**

1. **「补丁零资源路径」第三次出现，但「迁移项只在资产里」是第一次**：`refer/diff/32-33.patch` 全文唯一含 `/` 的字符串字面量是 `"https://aka.ms/MinecraftJavaAccessibility"`（[补丁 :444](../../../refer/diff/32-33.patch#L444) / [补丁 :2163](../../../refer/diff/32-33.patch#L2163)，搬迁对两侧各一次）。30→31 与 31→32 同样是零资源路径，但那两个边界的迁移项要么写在补丁里（`blockstates/trial_spawner.json` 的 `ominous` 维度）、要么根本不存在（`Shift.CODEC` 只是放宽区间）；**本边界是第一次「补丁里零资源路径、而真实迁移项全部只存在于 asset index」**——两条，都在资产里。
2. **第一条：不祥试炼刷怪笼的声音事件改名（C 类，死键）**。`block.trial_spawner.ambient_charged` → `block.trial_spawner.ambient_ominous`、`block.trial_spawner.charge_activate` → `block.trial_spawner.ominous_activate`，连带 5+1 个 OGG 同名迁移（**逐字节相同**）。覆盖 `sounds.json` 的旧包在新版**没有任何注册方**，事件键成死键 ⇒ 需要迁移。
3. **第二条：铜灯音效文件合并（C 类，死文件）**。`sounds/block/copper_bulb/turn_on.ogg` 被并入新的 `toggle.ogg`（字节与旧 turn_on 完全相同），`turn_off.ogg` 直接删除（关闭音改由 `toggle.ogg` 配 `pitch 0.75` 播放）。**但事件键名 `block.copper_bulb.turn_on` / `turn_off` 都还在**，所以只有「包内自带该 OGG 文件」的旧包会踩到。
4. **第三条：`bad_omen_121` 实验性精灵并入正式 `bad_omen`（B 类，改名）**。资产侧 `textures/mob_effect/bad_omen_121.png` 删除，`bad_omen.png` 换成它的字节；代码侧 `MobEffectTextureManager` 删掉整个 `FeatureFlags.UPDATE_1_21` 特判。旧包覆盖的 `bad_omen.png` 在新版是**唯一**的读取目标，不再有「实验性开关ON时读另一个文件」的分叉。
5. **第四条：画（painting）变体改为数据驱动（B 类，data pack）**。`pack_format.data` 41 → 42，`data/minecraft/painting_variant/*.json` 由 0 个变成 50 个，每个带 `asset_id`；渲染器把 width/height 的单位从「16 像素方块数」改成「像素数」，**视觉等价**。`data/` 侧不在本模组处理范围（模组只处理 `assets/`），且 `assets/` 侧的旧 31 张画贴图字节一个都没变。
6. **补丁其余 75 个文件全是纯 Java**：选项界面整包搬到 `gui/screens/options/`（46 个文件里 34 个是搬迁的增删对）、会话级搜索树重构（`SessionSearchTrees` 取代 `SearchRegistry`）、粒子绘制收敛、事件码增删、各类方法签名带 `Player` 参数。**零资源文件格式影响**。
7. **迁移实现对比：格式 33 的三条缺口已全部补齐**。节点 `33` 收录在 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 的 `case 33` 现在做两件事：`migrateOminousSounds33`（两条事件改名 + 7 对 OGG 改名 + `turn_off.ogg` 删除，并同步 `sounds.json` 的 `sounds` 数组引用）与 `mergeBadOmen121`（`bad_omen_121.png` 并入 `bad_omen.png`，四状态含 `.mcmeta` 成对）。第 5 条（painting asset_id 语义）落在 `data/` 侧不属于本模组职责。逐项对照见 §4。

---

## 1. 版本与格式跃迁事实（79 个文件全览）

按职责把 [refer/diff/32-33.patch](../../../refer/diff/32-33.patch) 的 **79** 个文件划分为互斥的 **5 组**（`46 + 11 + 4 + 4 + 14 = 79`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 选项界面整包搬迁 | 46 | `gui/screens/*` → `gui/screens/options/*`（17 对增删）+ `SimpleOptionsSubScreen` 删除 + 引用方 `KeyboardHandler`/`PauseScreen`/`TitleScreen`/`OptionsList` 微调 | 无 |
| 会话级搜索树重构 | 11 | 删 `SearchRegistry`/`PlainTextSearchTree`/`RefreshableSearchTree`；`SearchTree` 变函数式接口；新增 `SessionSearchTrees`；`Minecraft` −65 行；`ClientPacketListener`/`TagCollector`/`LanguageManager` 接线 | 无 |
| 资源包语义 | 4 | `MobEffectTextureManager`、`PaintingTextureManager`、`PaintingRenderer`、`LevelRenderer` | **有**（见 §2） |
| 粒子与渲染杂项 | 4 | `SingleQuadParticle`、`ShriekParticle`、`VibrationSignalParticle`、`ArrowLayer` | 无 |
| 其余纯 Java | 14 | `LocalPlayer`(19 hunk)、`ItemProperties`、`ItemInHandRenderer`、`EnchantmentScreen`、`CreativeModeInventoryScreen`、`RecipeBookComponent`、`ReportEnvironment` 等 | 无 |

> 注：§2 的四条迁移项中，声音与精灵两条来自 asset index 差分（补丁只提供「代码侧不再特判 `bad_omen_121`」这一半证据），painting 一条来自补丁 + 资产比对，`LevelRenderer` 的事件码增删零影响。

### 1.1 两个快照的资产与版本比对

| 项目 | 1.20.6（format 32） | 24w18a（format 33） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `05b6f1c6b46a29d6ea82b4e0d42190e42402030f` | `96a3d9cf921ac4e9f804b595b27d2635e3b3e6` |
| 客户端 JAR 大小 | 26565641 B | 26742016 B |
| `version.json` 的 `pack_version` | `resource 32` / `data 41`（`world_version` 3839） | `resource 33` / `data 42`（`world_version` 3940） |
| asset index | id `16`、sha1 `71370b87…`、446764 字节、`totalSize` 661525706 | id `17`、sha1 `6f45ea82…`、449757 字节、`totalSize` 829115174 |
| index 内对象数 | 3887 | 3913 |
| JAR 内 `assets/` 条目数 | 8432 | 8457 |
| `assets/` 新增 / 删除 / 变更 | — | **26 / 1 / 2** |

### 1.2 `assets/` 逐条 CRC 差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 26 | `models/item/{music_disc_creator,music_disc_creator_music_box,music_disc_precipice}.json`（3）、`textures/item/` 同名 3 张 PNG、`textures/painting/` 20 张 | 全是**新内容**（红线 12：不补齐） |
| 删除 1 | `textures/mob_effect/bad_omen_121.png` | **本边界唯一被删除的资产**，见 §2.3 |
| 变更 2 | `lang/en_us.json`、`textures/mob_effect/bad_omen.png` | 前者新增 62 键（含 40 条画作者/标题），后者换成旧 `bad_omen_121.png` 的字节 |

### 1.3 asset index 的全量差分（`assets/` 之外的部分）

`assets/` 目录之外还有 `sounds/` 与 `font/`，它们只在 asset index 里（客户端 JAR 内**不包含** `assets/minecraft/sounds.json`，实测 `zipfile.namelist()` 为空）。index 全量差分结果为 **新增 34 / 删除 8 / 同路径变更 17**：

| 类别 | 条目 | 证据 |
| :--- | :--- | :--- |
| 纯改名（内容哈希相同） | `sounds/block/copper_bulb/turn_on.ogg` → `toggle.ogg`；`sounds/block/trial_spawner/ambient_charged1..5.ogg` → `ambient_ominous1..5.ogg`；`sounds/block/trial_spawner/charge_activate.ogg` → `ominous_activate.ogg` | 逐对 sha1 相同（见 [sound-events-and-sprites.md §2](sound-events-and-sprites.md)） |
| 删除无对应 | `sounds/block/copper_bulb/turn_off.ogg` | 关闭音改由 `toggle.ogg` + `pitch 0.75` 播放 |
| 新增无对应 | 27 条（`ambient/cave/cave20..23`、`block/spawner/{break1-4,step1-5}`、`vault/reject_rewarded_player`、`item/bundle/insert_fail`、`music/game/` 9 首、`records/` 3 首） | 全为新内容（红线 12） |
| 同路径变更 | `sounds.json`、`font/unifont.zip` 等 17 条 | `sounds.json` 的 11 增 2 删见 §2.1；`font/*` 是原版字体资源更新，不涉及格式 |

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类死键：不祥试炼刷怪笼声音事件改名

`sounds.json` 事件数 **1604 → 1613**（新增 11、删除 2、变更 17）。删除的两条正是改名的旧键：

| 旧事件键（1.20.6 存在，24w18a 不存在） | 新事件键（24w18a 新增） | sounds 列表 | OGG |
| :--- | :--- | :--- | :--- |
| `block.trial_spawner.ambient_charged` | `block.trial_spawner.ambient_ominous` | `block/trial_spawner/ambient_charged1..5` → `ambient_ominous1..5` | 5 对逐字节相同 |
| `block.trial_spawner.charge_activate` | `block.trial_spawner.ominous_activate` | `block/trial_spawner/charge_activate` → `ominous_activate` | 1 对逐字节相同 |

**判定需要迁移（C 类）**：24w18a 起原版 `sounds.json` 里这两个旧键**一个都不剩**，`26.4` 的 `SoundEvents.java:558` / `:560` 只注册 `block.trial_spawner.ominous_activate` 与 `block.trial_spawner.ambient_ominous`。若旧包自带一份 `sounds.json`（整文件替换原版），游戏启动时 `SoundEngine.reload()` 会对每个内置事件调 `getSoundEvent`，拿不到注册就 `LOGGER.warn("Missing sound for event: {}")` 并**静音**——不是崩溃，但试炼刷怪笼的不祥音效彻底消失。

这与格式 2/4 处理的同类问题结构一致（[ClassicSoundUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicSoundUpgrades.java) 用 `format-<edge>-sound-events.tsv` 做旧键→新键改名删除）。

### 2.2 C 类死文件：铜灯音效合并

| 项 | 1.20.6 | 24w18a | 后果 |
| :--- | :--- | :--- | :--- |
| `block/copper_bulb/turn_on.ogg` | 存在（5489 B） | **删除** | 事件键 `block.copper_bulb.turn_on` 仍注册，改指 `toggle.ogg` |
| `block/copper_bulb/turn_off.ogg` | 存在 | **删除** | 事件键 `block.copper_bulb.turn_off` 仍注册，改指 `toggle.ogg` + `pitch 0.75` |
| `block/copper_bulb/toggle.ogg` | 不存在 | **新增**（5489 B，与旧 `turn_on.ogg` 相同） | 唯一物理文件 |

**判定需要迁移（C 类）**：事件键名没变，所以「只覆盖 `sounds.json` 补充参数」的包不受影响；但**自带 OGG 文件**的包（音效替换包的标准做法）会指向新版本已不存在的路径。旧 `turn_on.ogg` 可无损改名为 `toggle.ogg`；旧 `turn_off.ogg` **没有**可无损映射的目标（`toggle.ogg` 已被 turn_on 的字节占用，两者在旧版是不同音频），按项目口径属「无法等价替代 = 删除并告警」，由原版 `toggle.ogg` + pitch 0.75 兜底。

### 2.3 B 类改名：`bad_omen_121` 实验性精灵并入 `bad_omen`

| 层 | 1.20.6 | 24w18a |
| :--- | :--- | :--- |
| 资产 | `bad_omen.png`(275 B) 与 `bad_omen_121.png`(220 B) 并存 | 只剩 `bad_omen.png`(220 B，**字节等于旧 bad_omen_121**) |
| 代码 | `get(holder)` 里 `if (holder == MobEffects.BAD_OMEN && level.enabledFeatures().contains(FeatureFlags.UPDATE_1_21))` → `getSprite(new ResourceLocation("bad_omen_121"))` | 整个特判删除，只剩按注册表 key 取精灵 |

**判定需要迁移（B 类，仅当旧包只覆盖 `bad_omen_121.png`）**：格式 32 里「实验性开关开」时读 `bad_omen_121.png`，关时读 `bad_omen.png`；格式 33 只用 `bad_omen.png`。所以旧包里只要**存在** `bad_omen.png`，作者美术在新版继续生效（这条不需要动）；而 `bad_omen_121.png` 在新版**永不被读取** —— 它是死文件。若包里只有 `bad_omen_121.png` 而没有 `bad_omen.png`，则该美术在 33 完全消失，需要把 121 的内容搬成 `bad_omen.png` 才能保住。

### 2.4 B 类：画变体数据驱动（`data` 侧）

`pack_format.data` 41 → 42。`data/minecraft/painting_variant/*.json` 从 **0 个**（1.20.6 只有 `tags/painting_variant/placeable.json` 的 26 个内置名字）变成 **50 个**（placeable tag 46 个 values，另 4 个 `earth/fire/water/wind` 不在 tag 内）。单个文件形如 `{"asset_id":"minecraft:backyard","height":4,"width":3}`，50 个文件的 `asset_id` 与文件名一一对应（脚本验证 mismatch 为空）。

配套的渲染改动是 [补丁 :4584-4760](../../../refer/diff/32-33.patch#L4584-L4760) 的 `PaintingRenderer`：删 `poseStack.scale(0.0625F,…)`、把 `int w = i/16` 改成 `double d = 1.0/i`、顶点 Z 常量 `±0.5F` → `±0.03125F`。这是**把 16 倍缩放吸收进坐标的等价重写**，26.4 的 `renderPainting` 仍是这套写法（`deltaU = 1.0/width`、`edgeHalfWidth = 0.03125f`），视觉不变。

**判定不迁移（红线 12 + 处理范围）**：①`assets/textures/painting/` 侧旧 31 张图**字节一个都没变**，两版 `atlases/paintings.json` 逐字节相同，旧包覆写的画贴图继续生效；②新增的 20 张属新内容，不补齐；③`data/` 侧（`painting_variant/*.json`）不属于本模组处理面——全仓库 `grep -rn '"data/' src/main/java` 为 0，工程只处理 `assets/`。

### 2.5 其余 75 个文件：零资源包影响

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 选项界面整包搬迁 | 17 对 `gui/screens/*` → `gui/screens/options/*` | 纯 Java 包路径；`SimpleOptionsSubScreen` 职责并入 `OptionsSubScreen` 也只在内存里 |
| 会话级搜索树重构 | 删 `SearchRegistry` 等 3 类，新增 `SessionSearchTrees` | 从「全局注册表 + 手动 refresh」改为「每连接异步 future」，不读写资源文件 |
| 粒子绘制收敛 | `SingleQuadParticle.renderRotatedQuad` 三重重载 | 顶点提交重构，行为等价 |
| 事件码增删 | `LevelRenderer`：删 1003、增 1051、2010 移位 | 数字常量，与资源包无关 |
| 方法签名带 `Player` | `ItemProperties`/`ItemInHandRenderer`/`AnimationUtils`：`getUseDuration(player)`、`getChargeDuration(stack, player)` | 物品模型谓词在目标版本由引擎提供，旧包里的 `item/*.json` 覆写不含方法调用 |
| `Tooltip` 语言缓存 | 新增 `splitWithLanguage` 字段 | 只影响语言切换后 tooltip 重切，不涉及包文件 |

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [sound-events-and-sprites.md](sound-events-and-sprites.md) | 声音事件/OGG 改名的逐条哈希证据、`sounds.json` 合并语义、`bad_omen_121` 精灵并入、缺失资源的运行时表现（26.4 的告警与静音路径） |
| [painting-variants-and-data-format.md](painting-variants-and-data-format.md) | `pack_format.data` 41→42、50 个 `painting_variant` 的定义与 tag 分布、`PaintingRenderer` 像素单位重写的等价性证明、`data/` 侧为什么不在本模组范围 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `block.trial_spawner.ambient_charged` → `ambient_ominous` | 是（C 类死键） | `case 33` → `ClassicSoundUpgrades.migrateEvents(workspace, 33, moves)` + `format-33-sound-events.tsv` | **已实现** |
| `block.trial_spawner.charge_activate` → `ominous_activate` | 是（C 类死键） | 同上 | **已实现** |
| 5+1 个 OGG 改名 | 是（C 类死文件，条件性） | `migrateSoundFiles(workspace, 33, moves)` + `format-33-sound-files.tsv`，并同步 `sounds.json` 的 `sounds` 数组引用 | **已实现** |
| `copper_bulb/turn_on.ogg` → `toggle.ogg` | 是（C 类，条件性） | 同上 | **已实现** |
| `copper_bulb/turn_off.ogg` 删除 | 是（无法等价替代 ⇒ 删） | `deleteFile` + 警告，遗留引用改指 `toggle.ogg` | **已实现** |
| `bad_omen_121.png` 并入 `bad_omen.png` | 是（B 类，条件性） | `mergeBadOmen121` 四状态处理（含 `.mcmeta` 成对） | **已实现** |
| `painting_variant/*.json` 数据驱动 | 否（`data` 侧，且资产零变化） | 不处理 `data/` | 正确（红线 12） |
| 其余 75 文件 | 否 | — | pass-through 正确 |

实现入口：[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 的 `case 33: migrateOminousSounds33(workspace); mergeBadOmen121(workspace); break;`；声音件复用 [ClassicSoundUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicSoundUpgrades.java)（为跨包复用把 `ClassicSoundUpgrades` 与 `migrateEvents` / `migrateSoundFiles` 提升为 `public`，并按格式泛化路径表）。

### 4.1 缺口 ①：声音事件改名（已实现）

复用格式 2/4 的成熟机制，新增表 [format-33-sound-events.tsv](../../../core/src/main/resources/viarp/migrations/classic/format-33-sound-events.tsv)：

```
block.trial_spawner.ambient_charged	block.trial_spawner.ambient_ominous
block.trial_spawner.charge_activate	block.trial_spawner.ominous_activate
```

命名空间口径由既有实现保证：只有 `minecraft` 命名空间的 `sounds.json` 里「自己的键」会被改名（旧键存在 → 值搬到新键 → 删旧键；新键已存在则只删旧键，**不反向覆盖作者写的新键值**）；其它命名空间的同名键是它自己的资源，一律不动，只改写其中指向原版事件的 `type:event` 引用。

`subtitles.block.trial_spawner.ambient_charged` / `charge_activate` 这两条语言键在 24w18a 的 `en_us.json` 里**仍然存在**，所以语言文件**不需要**迁移——不要顺手加死键清理。

### 4.2 缺口 ②：声音 OGG 文件改名/删除（已实现）

新增表 [format-33-sound-files.tsv](../../../core/src/main/resources/viarp/migrations/classic/format-33-sound-files.tsv)（7 对逐字节相同的纯改名），把 `migrateLegacyFiles` 里硬编码格式 2 的路径表逻辑抽成 `migrateSoundFiles(workspace, edge, paths)`——只有格式 2 保留「无映射的 `sound/records/music` 前缀」警告，33 不误报。

**引用侧必须跟改**（本边界新发现的实质缺陷）：26.4 的 `Sound` 里 `SOUND_LISTER = new FileToIdConverter("sounds", ".ogg")`、`getPath()` 返回 `idToFile(location)`，即 `sounds.json` 的 `sounds` 数组元素就是 `sounds/<path>.ogg` 的资源路径。只移文件不改引用，等于把声音指向不存在的文件（运行时静音 + "Missing sound for event"）。所以 `migrateEvents` 新增 `fileAliases` 参数，在 `reference` 里对原版命名空间的非事件路径一并改写；键值用 `stripSoundPath` 归一化成 `block/trial_spawner/ambient_ominous1` 这一形式（先 `MigrationTables.assetPath` 去 `assets/<ns>/`，再剥 `sounds/` 与 `.ogg`）。

`turn_off.ogg` 没有目标：按「无法消费即删」口径 `deleteFile` + 警告「24w18a 用 toggle.ogg + pitch 0.75 播放关闭音」，并把它在 `sounds` 数组里的引用改指 `toggle.ogg`。

### 4.3 缺口 ③：`bad_omen_121` 精灵（已实现）

条件性缺口：只有当旧包**只覆盖** `bad_omen_121.png`（没有 `bad_omen.png`）时，美术才会在 33 消失。`mergeBadOmen121` 用 `UpgradeWorkspace.fold` 对两条全路径做精确比对（B 类口径：只认 `assets/minecraft/textures/mob_effect/` 下的这两个文件名）：

| 包内状态 | 处理 |
| :--- | :--- |
| 只有 `bad_omen.png` | 不动（33 的唯一读取目标就是它） |
| 只有 `bad_omen_121.png` | 改名为 `bad_omen.png`（`.mcmeta` 一并改；目标边车已被作者占用则删旧边车并单独警告） |
| 两者都有 | 删除 `bad_omen_121.png`（含边车）+ 警告 |
| 都没有 | 不动 |

这不是「1 对 2 拆分」，没有可复用的 `planTexturePair`：新图是旧图字节的直接改名，所以走 `moveFiles`。

---

## 5. 观察项

1. **本边界证明「补丁 ≠ 全部迁移项」**：32→33 的补丁里一个资源路径都没有，两条真实迁移项全在 asset index 里。这是本项目第一次必须靠 asset index 差分才能发现迁移项（30→31 的迁移项在补丁的 blockstate 段，31→32 的 `Shift.CODEC` 在补丁里且只是放宽）。后续边界若遇到补丁只有纯 Java 改动，仍必须做 asset index 差分，不能因为「补丁干净」就判无迁移。
2. **`26.4` 已无 `MobEffectTextureManager` 类**：状态效果图标改由 `client/gui/Hud.java:500` 用 `id.withPrefix("mob_effect/")` 拼名 + `client/data/AtlasProvider.java:71` 的 `DirectoryLister("mob_effect", "mob_effect/")` 目录扫描。所以 33 之后的残留 `bad_omen_121.png` 会变成一个图集里存在但无人引用的精灵——不阻断加载，只是永不显示。
3. **`lang/en_us.json` 的 62 个新键里 40 个是画作者/标题**，与 `painting_variant` 数据驱动配套；旧包覆写的 `lang/` 不会因此失效（新增键本就该由原版兜底）。
4. **`data` 侧变化（`pack_format.data` 41→42）本模组不处理**：`assets/` 与 `data/` 是两套格式号，模组只探 `pack_version.resource`。若将来要覆盖 data pack，需要单独立项。
5. **`LevelRenderer` 的事件码 1051 有漏 `break` 的写法**（[补丁 :4559-4574](../../../refer/diff/32-33.patch#L4559-L4574)），属上游 bug，与资源包无关，仅记录。
