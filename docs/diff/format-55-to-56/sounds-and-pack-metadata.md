# 声音、包元数据与杂项：55 → 56

## 1. `sounds.json` 的事件键改名（本节点唯一的资源包语义变化）

03.md:523 记录 25w15a：声音事件 `block.sand.wind` → `block.dry_grass.ambient`。

- **资源包侧的含义**：`sounds.json` 以事件 ID 为键。覆盖了 `assets/minecraft/sounds.json` 的包如果还写旧键，该条目在 56 之后不再被请求（死条目），而新事件回退原版声音。OGG 文件本身不需要改名。
- **补丁无法核对**：55-56 补丁只含 `net/minecraft/client/`，`SoundEvents`（`net/minecraft/sounds/SoundEvents.java`）不在其中 ⇒ 事件改名需在双端 JAR 核实。
- **迁移路径**：仓库已有 `ClassicSoundUpgrades.migrateEvents(workspace, edge, soundFiles)`（`core/src/main/java/top/syshub/viarp/convert/classic/ClassicSoundUpgrades.java:77-102`），按 `/viarp/migrations/classic/format-<edge>-sound-events.tsv` 对 `minecraft` 命名空间的事件键改名（目标已存在则删旧键），格式 33 已用过（`IntermediatePackUpgrades.java:262-284`）。56 只需 `case 56` 调用 + 一张 `format-56-sound-events.tsv`：
  ```tsv
  block.sand.wind	block.dry_grass.ambient
  ```
- 自定义命名空间的 `sounds.json` 不参与（红线 13）。
- 已落地：`IntermediatePackUpgrades` 的 `case 56` + `format-56-sound-events.tsv` + `IntermediateFormat56UpgradeTest`。两个事件名仍需用双端 JAR 复核。

## 2. 包元数据与包来源

- `pack.mcmeta` 的 `pack_format` 由 55 升到 56；数字由原版 `SharedConstants` 决定，补丁只含 client，看不到数字本身。
- `ClientPackSource`（patch:11721-11735）与 `DownloadedPackSource`（patch:11748-11778）只是跟随 `SharedConstants` 的 API 改名（`getPackVersion`→`packVersion`、`getName`→`name`、`getId`→`id`），不改变包格式或读取逻辑。
- `ServerData`（patch:9783-9797）同样只是 `protocolVersion()`/`name()` 之类的访问器改名。

## 3. 其它可观察变化

| 变化 | 证据 | 是否资源包 |
| --- | --- | --- |
| firefly 粒子寿命 `PARTICLE_MIN_LIFETIME` 36→200、`MAX_LIFETIME` 180→300，`nextIntBetweenInclusive(200, 300)` | patch:9856-9879、03.md:519 | 否：粒子定义与贴图不受影响 |
| 云高从 `DimensionSpecialEffects` 移到 `dimension_type`（`this.level.dimensionType().cloudHeight()`） | patch:9934-10005、patch:10398 | 否：数据包字段 |
| `LightTexture.getTarget`→`getTexture`、`MapRenderer.WIDTH/HEIGHT` 改 public | patch:10406-10432 | 否 |
| `Camera` 第三人称距离改读 `Attributes.CAMERA_DISTANCE` | patch:1-36 | 否 |
| `Options` 打印 `dataVersion().version()`；`Minecraft`/`NarratorStatus`/`GameNarrator`/`Main` 的 API 与版本串改名 | patch:308-389、9322-9334 | 否 |
| `ClientWaypointManager`（新文件）与 waypoint 数据包处理 | patch:9681-9783、11848-11891 | 否：新数据包功能 |
| `KeyboardHandler` 调试反馈 `debugFeedback`→`debugFeedbackFormatted` | patch:107-308 | 否 |
| `EquipmentClientInfo` 新增 `HAPPY_GHAST_BODY` | patch:11735-11748 | 新增内容（红线 12） |

## 4. 结论

| 项 | 能否迁移 | 当前实现 | 建议 |
| --- | --- | --- | --- |
| `sounds.json` 的 `block.sand.wind` → `block.dry_grass.ambient` | 可（仅覆盖 `sounds.json` 的包） | 已实现（`case 56` + `format-56-sound-events.tsv`） | 待双端 JAR 复核事件名 |
| 包来源/元数据 API 改名 | 不需要 | - | - |
| firefly、云高、waypoint 等 | 不需要 | - | - |
