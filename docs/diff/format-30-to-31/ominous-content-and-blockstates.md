# blockstate 的 `ominous` 维度：格式 31 唯一的定义结构变化

本文档是 [format-30-to-31](README.md) 的子文档，专门取证 `24w13a`（格式 31）给 `trial_spawner` 与 `vault` 两个方块新增的 `ominous` 状态维度，并给出「旧包不需要迁移、也不会因此损坏」的完整证据链；同时列出该快照新增的 1.21 内容清单，逐项说明按红线 12 为什么不补齐。

---

## 1. 两个 blockstate 的键位对照

### 1.1 `blockstates/trial_spawner.json`：6 → 12

格式 30（`24w12a`）的 6 个键只由 `trial_spawner_state` 一个属性构成：

```text
trial_spawner_state=inactive
trial_spawner_state=active
trial_spawner_state=waiting_for_players
trial_spawner_state=waiting_for_reward_ejection
trial_spawner_state=ejecting_reward
trial_spawner_state=cooldown
```

格式 31（`24w13a`）的 12 个键 = 原 6 个各加 `ominous=false,` 前缀 + 新增 6 个 `ominous=true,` 变体：

```text
ominous=false,trial_spawner_state=inactive
ominous=false,trial_spawner_state=active
ominous=false,trial_spawner_state=waiting_for_players
ominous=false,trial_spawner_state=waiting_for_reward_ejection
ominous=false,trial_spawner_state=ejecting_reward
ominous=false,trial_spawner_state=cooldown
ominous=true,trial_spawner_state=inactive
ominous=true,trial_spawner_state=active
ominous=true,trial_spawner_state=waiting_for_players
ominous=true,trial_spawner_state=waiting_for_reward_ejection
ominous=true,trial_spawner_state=ejecting_reward
ominous=true,trial_spawner_state=cooldown
```

### 1.2 `blockstates/vault.json`：16 → 32

格式 30 是 `facing`（4）× `vault_state`（4）的 16 个键；格式 31 在其上再乘 `ominous`（2）得到 32 个键，写法与上面同构（原 16 键加 `ominous=false,` 前缀，另加 16 个 `ominous=true,` 变体）。

| 属性 | 取值 | 来源 |
| :--- | :--- | :--- |
| `facing` | `east` / `north` / `south` / `west` | 格式 30 已有 |
| `vault_state` | `active` / `ejecting` / `inactive` / `unlocking` | 格式 30 已有 |
| `ominous` | `false` / `true` | **格式 31 新增**（`BooleanProperty`，默认 `false`） |

### 1.3 驱动原因在方块类里

`24w13a` 给这两个方块类加了同一个属性字段（`26.4` 源码仍在用，未改名未移除）：

- `src/net/minecraft/world/level/block/TrialSpawnerBlock.java:31,35,40` —— `public static final BooleanProperty OMINOUS = BlockStateProperties.OMINOUS;`，`createBlockStateDefinition` 里注册，默认值 `false`；
- `src/net/minecraft/world/level/block/VaultBlock.java:43,47,74` —— 同名同义。

blockstate 的键位因此从「只约束既有属性」变成「既有属性 + 一个可选的 `ominous`」。**注意这是原版自己的定义文件发生了变化，不是解析器规则变化**：解析器从格式 30 起就能处理任意 `key=value` 组合（逗号分隔、每段一个属性），多一个属性名对它来说毫无新意。

---

## 2. 为什么旧包不需要迁移：`VariantSelector` 的超集匹配语义

### 2.1 匹配器只约束「写出来的」属性

`src/net/minecraft/client/renderer/block/dispatch/VariantSelector.java` 的 `predicate` 是整条链的核心：

1. 用 `COMMA_SPLITTER` 把 `key` 按 `,` 切成若干段；
2. 每段用 `EQUAL_SPLITTER`（`limit 2`）切成属性名与取值；
3. `stateDefinition.getProperty(propertyName)` 取属性定义，取不到就抛 `RuntimeException("Unknown blockstate property: '" + propertyName + "'")`；
4. 取到后用 `property.getValue(propertyValue)` 解析取值，解析不了抛 `RuntimeException("Unknown value: '" + propertyValue + "' for blockstate property: '" + propertyName + "' " + property.getPossibleValues())`；
5. 返回的 `Predicate<BlockState>` **只遍历写出来的那几张 map**，对每个写出的属性做 `equals` 比较，**没写出来的属性完全不参与匹配**。

推论（本边界的全部结论都由它推出）：

| 旧包写法 | 对 `ominous=false` 状态 | 对 `ominous=true` 状态 |
| :--- | :--- | :--- |
| `trial_spawner_state=active` | 命中（其余属性不约束） | **同样命中** |
| `facing=north,vault_state=active` | 命中 | **同样命中** |

也就是说，旧包覆写的那张模型/贴图**在 `ominous` 两种取值下都会生效**。作者在 24w13a 之前不可能写出 `ominous` 约束（属性还不存在），「不区分」就是当时唯一合法的表达形式，语义上等价于「这个状态的方块外观就长这样，不因为 ominous 而变」。

### 2.2 与「补齐新内容」的界线

`ominous=true` 的模型（`trial_spawner_*_ominous.json` 等 7 个）是原版新画的**另一套素材**，旧包里不存在对应内容。旧包因为超集匹配，会让 `ominous=true` 状态也显示作者的老模型——这是「作者素材在全部子状态下生效」的必然结果，不是缺陷；强行给旧包合成 `ominous=true` 变体（例如把老贴图染色）就是伪造，明确违反红线 12。

---

## 3. 旧包不会因此加载失败：三层容错

即便作者写错了属性名或取值（例如从别处抄来 `ominous=yes`），后果也只是该变体被丢弃、回退原版，而不是整份定义或整包被拒。`26.4` 源码逐层核对：

| 层 | 位置 | 行为 |
| :--- | :--- | :--- |
| 定义解析 | `src/net/minecraft/client/resources/model/BlockStateModelLoader.java:65-81`（日志在 :79） | 单份 blockstate 解析失败只 `LOGGER.error("Failed to load blockstate definition {} from pack {}", ...)`，继续处理其它定义；外层 :82-88（日志在 :86）再兜一次 |
| 变体实例化 | `src/net/minecraft/client/renderer/block/dispatch/BlockStateModelDispatcher.java:83-97`（`SimpleModelSelectors.instantiate`，日志在 :94） | 每个 selector 单独 `try/catch`，失败只 `LOGGER.warn("Exception loading blockstate definition: '{}' for variant: '{}'", source.get(), selectorString)`，**只丢该变体** |
| 模型兜底 | `src/net/minecraft/client/renderer/block/BlockStateModelSet.java:20-22` | `get(state)` 返回 `modelByState.getOrDefault(state, this.missingModel)`，未命中落紫黑格 missing model |

另一条相关事实：方块 id 不在注册表里时只 `LOGGER.debug("Discovered unknown block state definition {}, ignoring")`（`BlockStateModelLoader.java:60`） —— 沉默忽略，不报错。这解释了为什么「1.20.3 老包带着 1.21 才有的 blockstate」在这条链上也不会炸。

---

## 4. 该快照新增的 1.21 内容清单与不补齐判定

### 4.1 资源文件（新增 53 个，删除 0 个）

| 分类 | 数量 | 明细 | 判定 |
| :--- | :--- | :--- | :--- |
| `models/block` | 7 | `trial_spawner_{active,ejecting_reward,inactive}_ominous.json`、`vault_{active,ejecting_reward,ominous,unlocking}_ominous.json` | 不补齐：新状态的模型 |
| `models/item` | 2 | `ominous_bottle.json`、`ominous_trial_key.json` | 不补齐：新物品 |
| `particles` | 6 | `infested`、`ominous_spawning`、`raid_omen`、`small_gust`、`trial_omen`、`trial_spawner_detection_ominous` | 不补齐：新粒子类型 |
| `textures/block` | 13 | `trial_spawner_{side,top}_{active,inactive}_ominous.png` 5 张 + `trial_spawner_top_ejecting_reward_ominous.png`；`vault_{bottom,front_ejecting,front_off,front_on,side_off,side_on,top,top_ejecting}_ominous.png` 8 张 | 不补齐 |
| `textures/item` | 2 | `ominous_bottle.png`、`ominous_trial_key.png` | 不补齐 |
| `textures/mob_effect` | 7 | `bad_omen_121`、`infested`、`oozing`、`raid_omen`、`trial_omen`、`weaving`、`wind_charged` | 不补齐：新状态效果图标 |
| `textures/particle` | 16 | `infested` / `ominous_spawning` / `raid_omen` / `trial_omen` 各 1 张；`small_gust_0..6` 7 张；`trial_spawner_detection_ominous_0..4` 5 张 | 不补齐 |

**唯一的「变更」而非新增**：`blockstates/trial_spawner.json`、`blockstates/vault.json`（见 §1）、`lang/en_us.json`（新增 41 键 + 2 处文案改写）、8 张 `vault_*.png` 被重绘（美术更新，路径与尺寸不变，旧包覆写的同名贴图照样生效）。

### 4.2 代码侧新增（同样不产生迁移职责）

- **9 处新增粒子注册**（[补丁 :1232-1303](../../../refer/diff/30-31.patch#L1232-L1303)）：`SMALL_GUST` → `GustParticle.SmallProvider`（`scale 0.15F`，:1271）、`INFESTED` → `SpellParticle.Provider`（:1277）、`ITEM_COBWEB` → `BreakingItemParticle.CobwebProvider`（:1285）、`TRIAL_SPAWNER_DETECTED_PLAYER` / `_OMINOUS` → `TrialSpawnerDetectionParticle.Provider`（:1294-1295，原 `TRIAL_SPAWNER_DETECTION` 那一行被替换）、`DUST_PILLAR` → `TerrainParticle.DustPillarProvider`（:1297，叠加 `random.nextGaussian()/30.0` 的水平速度与 `nextInt(20)+20` 寿命）、`RAID_OMEN` / `TRIAL_OMEN` → `SpellParticle.Provider`（:1298-1299）、`OMINOUS_SPAWNING` → `FlyStraightTowardsParticle.OminousSpawnProvider`（:1300）。其中新写的 provider 内部类是 `SmallProvider` / `CobwebProvider` / `DustPillarProvider` / `OminousSpawnProvider` 共 4 个。
- **新增粒子类** `FlyStraightTowardsParticle`（[补丁 :1126-1209](../../../refer/diff/30-31.patch#L1126-L1209)，79 行）：直线飞行、`quadSize = 0.1F * (random.nextFloat() * 0.5F + 0.2F)`、`lifetime = (int)(Math.random() * 5.0) + 25`、`PARTICLE_SHEET_OPAQUE`、`getLightColor` 恒 240、颜色 `ARGB32.lerp(f, startColor, endColor)`。
- **5 个新世界事件码 + 5 处既有事件码的粒子参数扩展**（[补丁 :1384-1521](../../../refer/diff/30-31.patch#L1384-L1521)）：新增 `2013` 重击（`spawnSmashAttackParticles`，:1399）、`3018` 蜘蛛网放置（:1461）、`3019` / `3020` / `3021` 恶兆试炼刷怪箱的检测玩家 / 恶兆激活 / 生成物品（:1483-1521）；既有 `3011` / `3012` 的 `addSpawnParticles` 增加第 4 参数 `FlameParticle.decode(j).particleType`（:1409、:1418），`3013` 的 `addDetectPlayerParticles` 增加 `ParticleTypes.TRIAL_SPAWNER_DETECTED_PLAYER`（:1428），`3015` / `3016` 的激活/失活粒子按 `j == 0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.SOUL_FIRE_FLAME` 二选一（:1442、:1452）。
- **新增实体渲染器** `OminousItemSpawnerRenderer`（[补丁 :1533-1582](../../../refer/diff/30-31.patch#L1533-L1582)，45 行）：`getTextureLocation` 返回 `TextureAtlas.LOCATION_BLOCKS`（走方块图集，不引入新贴图路径），缩放按 `min(tickCount + g, 50) / 50`，绕 Y 轴按 `Mth.wrapDegrees(gameTime) * 40.0F` 旋转。
- **14 个新声音事件**（`sounds.json` 事件数 `1590 → 1604`，移除 0 / 修改 0）：`block.cobweb.{break,fall,hit,place,step}`、`block.trial_spawner.{about_to_spawn_item,ambient_charged,charge_activate,spawn_item,spawn_item_begin}`、`event.mob_effect.{bad_omen,raid_omen,trial_omen}`、`item.ominous_bottle.dispose`。

### 4.3 `trial_spawner_detection` 的「改名陷阱」：实际文件名没变

`ParticleEngine` 里的枚举常量从 `TRIAL_SPAWNER_DETECTION` 改成了 `TRIAL_SPAWNER_DETECTED_PLAYER` / `TRIAL_SPAWNER_DETECTED_PLAYER_OMINOUS`，看起来像是粒子资源要跟着改名。但 `26.4` 的 `src/net/minecraft/core/particles/ParticleTypes.java:157` 注册 id 仍是字符串 `trial_spawner_detection`：

```java
// 26.4，注册 id 与 Java 常量名不一致
public static final SimpleParticleType TRIAL_SPAWNER_DETECTED_PLAYER = register("trial_spawner_detection", false);
```

⇒ `particles/trial_spawner_detection.json` 这个**文件名没有变**，旧包对该文件的覆写继续生效，不需要任何迁移。反之，如果只看到 Java 常量改名就去做文件重命名，会直接把作者的粒子贴图变成孤儿文件。

---

## 5. `bad_omen_121`：快照期实验性精灵，不构成本边界的迁移项

[补丁 :1739-1772](../../../refer/diff/30-31.patch#L1739-L1772) 的 `MobEffectTextureManager` 新增了一个分支：

```java
if (holder == MobEffects.BAD_OMEN) {
    ClientLevel clientLevel = Minecraft.getInstance().level;
    if (clientLevel != null && clientLevel.enabledFeatures().contains(FeatureFlags.UPDATE_1_21)) {
        return this.getSprite(new ResourceLocation("bad_omen_121"));
    }
}

return this.getSprite((ResourceLocation)holder.unwrapKey().map(ResourceKey::location).orElseGet(MissingTextureAtlasSprite::getLocation));
```

即只有在 **1.21 实验性数据包开关打开**时，不祥之兆才取 `bad_omen_121` 这张新图标。取证结论：

| 事实 | 证据 |
| :--- | :--- |
| 旧图标 `bad_omen.png` 未被改动 | 两版 sha1 相同 `5cecbcfa0b3aff2c274fc6edfa165e4f4aeee904`（275 B） |
| `bad_omen_121.png` 是新增文件 | `220 B`，两版 asset index 比对可见 |
| 该精灵名在 26.4 已无消费方 | `26.4` 全树 grep `bad_omen_121` = **0 命中**；`MobEffectTextureManager` 这个类在 26.4 已不存在（状态效果图标改由 `gui/Hud.java:500` 用 `id.withPrefix("mob_effect/")` 拼名，图集由 `client/data/AtlasProvider.java:71` 的 `DirectoryLister("mob_effect", "mob_effect/")` 扫描） |

⇒ 这是快照期的一次实验性尝试，后续被回退。旧包覆写 `bad_omen.png` 在格式 31 仍然生效（开关关闭时唯一路径），**不需要、也不应该**为旧包合成 `bad_omen_121.png`。

---

## 6. 结论

1. 格式 31 唯一的定义结构变化，是原版自己的两个 blockstate 多了一个 `ominous` 维度；
2. 旧包的旧键在语义上是新键集合的超集匹配，作者视觉意图完整保留，**不需要迁移**；
3. 旧包不会因此加载失败（三层容错），最坏情况是某个变体被 warn 掉并回退原版；
4. 新增的 53 个资源、14 个音效、9 处粒子注册、5 个事件码全部是 1.21 新内容，按红线 12 不补齐；
5. 因此 [IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L59-L63) 没有 `case 31` 是**正确的完整实现**，理由总述见 [README §4.1](README.md)。
