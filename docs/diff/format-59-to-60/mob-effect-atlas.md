# 状态效果图集：`mob_effects` → GUI 图集

## 1 变化（补丁可核实）

- `AtlasProvider.guiSprites()` 现在是两个目录源：`new DirectoryLister("gui/sprites", "")` 与 `new DirectoryLister("mob_effect", "mob_effect/")`（补丁 :47-55）。
- `AtlasIds.MOB_EFFECTS` 被删除（`resources/model/AtlasIds.java`），原 `mob_effects` 图集不再注册。
- `MobEffectTextureManager` 整个文件删除（:3584-3587）。
- `Gui.getMobEffectSprite(Holder<MobEffect>)` 改为 `holder.unwrapKey().map(ResourceKey::location).map(id -> id.withPrefix("mob_effect/"))`，再从 GUI 图集取精灵（:340-346、:977）。`EffectsInInventory` 与 `BeaconScreen` 改用这个方法。

## 2 对资源包的含义

| 包内情况 | 60 的行为 | 需要迁移 |
| --- | --- | --- |
| 只覆盖 `textures/mob_effect/<effect>.png` | 文件路径不变，原版 `gui.json` 的 `mob_effect` 目录源会自动收录为 `mob_effect/<effect>` | 否 |
| 自带 `atlases/mob_effects.json` | 图集 ID 不再注册，文件不再被读取 | 是：把源并进 `atlases/gui.json` |
| 图集里引用了 `textures/mob_effect/` 之外的纹理 | 需要保留对应的 `single` 源（sprite 仍加 `mob_effect/` 前缀） | 是 |
| 自带 `atlases/gui.json` | 整文件覆盖原版 `gui.json` | 必须自己保留原版 GUI 源 |

关键点：`atlases/gui.json` 是按路径**整文件覆盖**的，不是与 jar 内文件合并。因此迁移后写出的 `gui.json` 若只包含从 `mob_effects.json` 搬来的源，原版 GUI 的所有精灵（控件、图标等）都会从图集里消失。

## 3 当前实现分析

`IntermediatePackUpgrades.migrateMobEffectsAtlas`（:1208-1242）与 `migrateMobEffectsSource`（:1244 起），由 `case 60` 调用：

| 场景 | 现状 | 判定 |
| --- | --- | --- |
| 没有 `atlases/mob_effects.json` | 不动作 | 正确 |
| 有，且包内没有 `gui.json` | 写一个只含迁移源的 `gui.json` | **有风险**：覆盖掉原版 GUI 图集源 |
| 有，且包内已有 `gui.json` | 只告警 `status effects merged into GUI atlas; explicit GUI definition already exists, preserving both files for manual merging`，不合并 | 不完整：红线 13 的「挪」应在目标处合并或删旧 |
| 源类型不支持 / 字段非法 | 告警并整体不写 | 保守，正确 |
| 迁移成功 | 旧 `mob_effects.json` **不删除** | 不符合红线 13「删」：该图集已无消费者 |
| 单元测试 | 无 | 缺 |

## 4 完善方案

1. **P0**：修正 `gui.json` 的合并语义。
   - 包内已有 `gui.json`：读出 `sources`，把迁移源按「JSON 值相等」去重后追加，再写回；不要只告警。
   - 包内没有 `gui.json`：新文件的 `sources` 必须先写 60 的两个 vanilla 源（`{"type":"directory","source":"gui/sprites","prefix":""}`、`{"type":"directory","source":"mob_effect","prefix":"mob_effect/"}`），再追加迁移源。这两个源是 60 节点原版 `gui.json` 的全集，按红线 14 只考虑当前节点。
2. **P0**：迁移成功后删除 `atlases/mob_effects.json`；迁移失败则保留并告警（不静默丢信息）。
3. **P1**：去重与冲突策略：同一 `source`+`prefix` 或同一 `sprite` 已存在时跳过并记录一条告警。
4. **P2**：补测试（无图集、目录源、单体源、gui.json 已存在时的合并、非法源、迁移后旧文件删除）。
