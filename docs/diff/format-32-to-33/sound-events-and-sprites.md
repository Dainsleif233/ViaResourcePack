# 声音事件、OGG 文件与状态效果精灵（Format 32 → 33）

本文档是 [README.md](README.md) 的子文档，逐条固化 Format 32（1.20.6）→ 33（24w18a）在**声音注册键**、**OGG 物理文件**与 **mob_effect 图集精灵**上的变化证据。所有结论都来自三个可复核的来源：反混淆补丁 [refer/diff/32-33.patch](../../../refer/diff/32-33.patch)、`1.20.6` / `24w18a` 官方客户端 JAR、两个快照的 **asset index**（`sounds.json` 与 `sounds/**/*.ogg` 只在 index 里，客户端 JAR 内不含）。

---

## 1. 为什么必须先做 asset index 差分

32→33 的补丁只有 **1 个**含 `/` 的字符串字面量：`"https://aka.ms/MinecraftJavaAccessibility"`（[补丁 :444](../../../refer/diff/32-33.patch#L444) 删除侧与 [补丁 :2163](../../../refer/diff/32-33.patch#L2163) 新增侧，即 `AccessibilityOptionsScreen` 搬迁对里各一次）。也就是说 patch 里**没有任何资源路径**，若只看 patch 会得出「本边界零迁移项」的错误结论。

声音与字体资源确实不在客户端 JAR 里：

| 检查 | 结果 |
| :--- | :--- |
| `zipfile.ZipFile("c_1.20.6.jar").namelist()` 里 `assets/minecraft/sounds.json` | **不存在** |
| 同上，`c_24w18a.jar` | **不存在** |
| `assets/minecraft/` 顶层**文件**（两版相同） | 只有 `gpu_warnlist.json` 与 `regional_compliancies.json`；其余顶层条目都是目录（`atlases`/`blockstates`/`font`/`lang`/`models`/`particles`/`shaders`/`texts`/`textures`） |
| 全量资产位置 | asset index（id `16` → `17`），blob 从 `https://resources.download.minecraft.net/<hash[0:2]>/<hash>` 取 |

因此本文的全部结论都建立在 index 差分上：**index 对象 3887 → 3913**，新增 34 / 删除 8 / 同路径变更 17。

---

## 2. OGG 文件的纯改名（7 对，sha1 完全相同）

脚本按 hash 配对 index 对象，得到 7 对「旧路径消失、新路径出现、内容哈希不变」的文件：

| 旧路径（1.20.6） | 新路径（24w18a） | sha1 | 大小 |
| :--- | :--- | :--- | :--- |
| `sounds/block/copper_bulb/turn_on.ogg` | `sounds/block/copper_bulb/toggle.ogg` | 相同 | 5489 B |
| `sounds/block/trial_spawner/ambient_charged1.ogg` | `sounds/block/trial_spawner/ambient_ominous1.ogg` | 相同 | 35499 B |
| `sounds/block/trial_spawner/ambient_charged2.ogg` | `sounds/block/trial_spawner/ambient_ominous2.ogg` | 相同 | 37790 B |
| `sounds/block/trial_spawner/ambient_charged3.ogg` | `sounds/block/trial_spawner/ambient_ominous3.ogg` | 相同 | 39315 B |
| `sounds/block/trial_spawner/ambient_charged4.ogg` | `sounds/block/trial_spawner/ambient_ominous4.ogg` | 相同 | 45438 B |
| `sounds/block/trial_spawner/ambient_charged5.ogg` | `sounds/block/trial_spawner/ambient_ominous5.ogg` | 相同 | 34169 B |
| `sounds/block/trial_spawner/charge_activate.ogg` | `sounds/block/trial_spawner/ominous_activate.ogg` | 相同 | 32009 B |

**这 7 对是纯改名**：字节完全一致，作者对旧文件的任何音质/裁剪改动原样搬到新名即可，不需要重新编码。

另有 **1 个删除且无对应目标**：

| 删除 | 大小 | 为什么没有目标 |
| :--- | :--- | :--- |
| `sounds/block/copper_bulb/turn_off.ogg` | 6059 B | 关闭音改为复用 `toggle.ogg` 并加 `pitch 0.75`；旧 turn_off 的音频内容与 toggle **不同**，不是改名 |

---

## 3. `sounds.json` 的事件键差分

### 3.1 总数与增删

| 项 | 1.20.6 | 24w18a |
| :--- | :--- | :--- |
| 事件数 | 1604 | 1613 |
| 删除 | — | **2**：`block.trial_spawner.ambient_charged`、`block.trial_spawner.charge_activate` |
| 新增 | — | **11**：`block.spawner.{break,hit,place,step}`、`block.trial_spawner.ambient_ominous`、`block.trial_spawner.ominous_activate`、`block.vault.reject_rewarded_player`、`item.bundle.insert_fail`、`music_disc.{creator,creator_music_box,precipice}` |
| 变更 | — | 17（曲库扩充、`ambient.cave` 加 `cave18..23`、活塞音改对象形式等） |

### 3.2 两条删除键与新键的对照（唯一需要迁移的死键）

```json
// 1.20.6
"block.trial_spawner.ambient_charged": {
  "sounds": ["block/trial_spawner/ambient_charged1", … "ambient_charged5"],
  "subtitle": "subtitles.block.trial_spawner.ambient_charged"
}
"block.trial_spawner.charge_activate": {
  "sounds": ["block/trial_spawner/charge_activate"],
  "subtitle": "subtitles.block.trial_spawner.charge_activate"
}

// 24w18a
"block.trial_spawner.ambient_ominous": {
  "sounds": ["block/trial_spawner/ambient_ominous1", … "ambient_ominous5"],
  "subtitle": "subtitles.block.trial_spawner.ambient_ominous"
}
"block.trial_spawner.ominous_activate": {
  "sounds": ["block/trial_spawner/ominous_activate"],
  "subtitle": "subtitles.block.trial_spawner.ominous_activate"
}
```

**注意「旧键的 sounds 列表与新键不是逐字节相同」**：新键引用的是 `ambient_ominous1..5` 而非 `ambient_charged1..5`，subtitle 键也换成了 `subtitles.block.trial_spawner.ambient_ominous`。所以迁移不能靠「把旧键的整块 JSON 复制到新键」——必须**同时**改写 sounds 里的文件引用（或者干脆用新键的原版定义、仅保留作者覆盖的音量/音高参数）。

### 3.3 语言文件不需要动

`en_us.json` 从 6770 键增长到 6832（新增 62、删除 0、变更 1）。新键 `subtitles.block.trial_spawner.ambient_ominous` 与 `subtitles.block.trial_spawner.ominous_activate` 是**新增**，而旧的 `subtitles.block.trial_spawner.ambient_charged` 与 `charge_activate` **仍然保留在 lang 里**。语言键是「未被引用则永不显示」的惰性资源，保留不构成兼容破坏 ⇒ 格式 33 不需要对 `lang/*.json` 做死键迁移（这与格式 22/24 的方块/物品 displayName 死键不同：那些是被注册 ID 驱动的活跃键）。

---

## 4. 缺失时的运行时表现（26.4 核对）

判断「死键是静音还是崩溃」，决定了迁移的优先级与文案。

| 层 | 位置 | 行为 |
| :--- | :--- | :--- |
| 启动登记 | `26.4 client/sounds/SoundEngine.java:104-112` | `reload()` 遍历所有内置 `SoundEvent`，若 `soundManager.getSoundEvent(loc) == null` 则 `LOGGER.warn("Missing sound for event: {}", id)` 并加入 `alreadyHadWarning`——**只警告不抛错** |
| 运行时播放 | `26.4 client/sounds/SoundEngine.java:352-361` | `resolveAndSelectSound` 失败（事件注册为空）时 `LOGGER.warn("Unable to play unknown or empty soundEvent: {}")` 并返回 `PlayResult.NOT_STARTED` |
| 文件缺失 | `26.4 client/sounds/SoundBufferLibrary.java:32-46` | `resourceManager.open(location)` 抛 `IOException` → 包成 `CompletionException` 交给 future；`SoundEngine` 的 `thenAccept` 不执行，该次播放静默失败 |
| 结论 | — | **静音，不崩溃、不阻断资源包加载** |

这与「删除致加载失败的文件」是两回事：声音死键在目标版本**永远不被注册**，所以不会引发任何解析异常。它的危害是「作者自定义的试炼刷怪笼音效在 33 之后完全听不到」。

---

## 5. `bad_omen_121` → `bad_omen` 的精灵合并

### 5.1 资产侧

| 文件 | 1.20.6 | 24w18a |
| :--- | :--- | :--- |
| `textures/mob_effect/bad_omen.png` | 275 B（旧正式图） | **220 B**（= 旧 `bad_omen_121.png` 的字节） |
| `textures/mob_effect/bad_omen_121.png` | 220 B（实验性图） | **不存在** |
| 目录总数 | 40 张 | 39 张 |

CRC 校验：24w18a 的 `bad_omen.png` 与 1.20.6 的 `bad_omen_121.png` 同为 Crc32 `0x9035b880`、220 字节 ⇒ 实验性美术被**直接提升为正式美术**，旧的 275 B 图退役。

### 5.2 代码侧

[补丁 :4781-4813](../../../refer/diff/32-33.patch#L4781-L4813) 的 `MobEffectTextureManager.get(Holder<MobEffect>)` 删掉了整段：

```java
// 删除前（1.20.6）
if (holder == MobEffects.BAD_OMEN) {
   ClientLevel clientLevel = Minecraft.getInstance().level;
   if (clientLevel != null && clientLevel.enabledFeatures().contains(FeatureFlags.UPDATE_1_21)) {
      return this.getSprite(new ResourceLocation("bad_omen_121"));
   }
}
return this.getSprite(holder.unwrapKey().map(ResourceKey::location).orElseGet(MissingTextureAtlasSprite::getLocation));

// 删除后（24w18a）
return this.getSprite(holder.unwrapKey().map(ResourceKey::location).orElseGet(MissingTextureAtlasSprite::getLocation));
```

**语义**：格式 32 里「实验性开关 ON」是读 `bad_omen_121.png` 的**唯一**条件；24w18a 起该分叉消失，`bad_omen.png` 成为唯一读取目标。这与资产侧「把 121 的字节写进 bad_omen」精确对应。

### 5.3 26.4 的消费链已彻底换人

| 项 | 26.4 现状 |
| :--- | :--- |
| `grep -rn 'bad_omen_121' src` | **0 命中** |
| `MobEffectTextureManager` 类 | **已不存在** |
| 精灵名来源 | `client/gui/Hud.java:500`：`effect.unwrapKey().map(ResourceKey::identifier).map(id -> id.withPrefix("mob_effect/"))` |
| 图集扫描 | `client/data/AtlasProvider.java:71`：`new DirectoryLister("mob_effect", "mob_effect/")` |

也就是说 mob_effect 图集是**目录扫描**（不是显式列表），所以残留的 `bad_omen_121.png` 会变成一个「存在于图集、但没有任何代码引用它」的精灵——不阻断加载、不影响其他精灵，只是永不显示。这一点决定了它的处置口径：它是**死文件**，应按项目口径删除并留痕，而不是当噪音保留。

---

## 6. 事件码与其它声音相关改动（零资源包影响）

| 改动 | 位置 | 说明 |
| :--- | :--- | :--- |
| 删事件码 `1003`（`ENDER_EYE_LAUNCH`） | [补丁 :4549-4558](../../../refer/diff/32-33.patch#L4549-L4558) | 末影之眼发射粒子不再由事件码分发 |
| 新增 `1051`（`WIND_CHARGE_THROW`） | [补丁 :4559-4573](../../../refer/diff/32-33.patch#L4559-L4573) | 有漏 `break` 贯穿到 `2010` 的上游写法，与资源包无关 |
| `2010`（`WHITE_SMOKE`）移位 | [补丁 :4574-4582](../../../refer/diff/32-33.patch#L4574-L4582) | 从 2890 段移到 2703 段，仅代码组织 |

---

## 7. 项目落地方式（已实现）

| 需求 | 落地位置 | 实际做法 |
| :--- | :--- | :--- |
| 事件键改名删除 | [format-33-sound-events.tsv](../../../core/src/main/resources/viarp/migrations/classic/format-33-sound-events.tsv) + `ClassicSoundUpgrades.migrateEvents(workspace, 33, moves)` | 新增两行映射；只有 `minecraft` 命名空间里自己的键被改名（旧键值搬到新键、删旧键；新键已存在则只删旧键，不覆盖作者写法） |
| OGG 文件改名 | [format-33-sound-files.tsv](../../../core/src/main/resources/viarp/migrations/classic/format-33-sound-files.tsv) + `migrateSoundFiles(workspace, 33, moves)` | 7 对纯改名；`migrateLegacyFiles` 里硬编码格式 2 的路径表逻辑被抽成按格式泛化的 `migrateSoundFiles`，只有格式 2 保留 `sound/records/music` 前缀的「无映射」警告 |
| 引用侧同步 | `migrateEvents` 的新 `fileAliases` 参数 + `stripSoundPath` | `sounds` 数组元素是 `sounds/<path>.ogg` 的资源路径（26.4 `Sound.SOUND_LISTER` / `getPath()`），只移文件不改引用会指向不存在的文件；只改写原版命名空间的非事件路径 |
| 无目标死文件删除 | `workspace.deleteFile` + `warnFormat` | `turn_off.ogg` 删除并把它在 `sounds` 数组里的引用改指 `toggle.ogg`（24w18a 用 toggle + pitch 0.75） |
| 精灵改名合并 | `IntermediatePackUpgrades.mergeBadOmen121` | `UpgradeWorkspace.fold` 精确比对两条原版全路径，四状态处理并带上 `.mcmeta`；不是「1 对 2 拆分」，所以走 `moveFiles` 而不是 `planTexturePair` |

**两个口径提醒**（来自本仓库既有约定）：

1. 事件键迁移**只对 `minecraft` 命名空间**做改名删除；自定义命名空间 `sounds.json` 里的同名键是作者自己的事件，不动。但其中 `type:"event"` 且指向 `minecraft:block.trial_spawner.ambient_charged` 的**引用**必须改写（否则同样静音），这正是 `reference()` 里「跨命名空间引用改写」分支的职责。
2. `turn_off.ogg` 与 `bad_omen_121.png` 属于「目标版本无消费者」的死文件，按 [migration-gaps.md](../../research/migration-gaps.md) 已确立的「无法消费即删」口径处理：删除 + 逐条警告，不留影子文件。
