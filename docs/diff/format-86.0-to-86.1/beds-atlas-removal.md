# beds 图集的撤销（86.0 → 86.1）

86.0 把床从实体渲染改成普通方块模型，86.1 再把 beds 图集整个撤销。本文记录引擎侧的三处注册点、为什么包内图集定义
属于「删」而不是「改」，以及项目实现与边界。

## 1. 引擎侧改动

| 位置 | 补丁行 | 删除内容 |
|------|--------|----------|
| net/minecraft/client/data/AtlasProvider.java | :50 | this.storeAtlas(cache, AtlasIds.BEDS, simpleMapper(Sheets.BED_MAPPER)) |
| net/minecraft/client/renderer/Sheets.java | :776、:784、:792、:804、:811-812 | BED_SHEET（textures/atlas/beds.png）、BED_MAPPER（new SpriteMapper(BED_SHEET, "entity/bed")）、BED_TEXTURES、getBedSprite、colorToResourceSprite、createBedSprite |
| net/minecraft/client/resources/model/sprite/AtlasManager.java | :3676 | new AtlasManager.AtlasConfig(Sheets.BED_SHEET, AtlasIds.BEDS, false) |

AtlasProvider 是图集来源清单，AtlasManager 是运行时注册表；两处都删掉之后 minecraft:beds 不再被请求。
补丁里被删的字符串字面量也只有这两个：textures/atlas/beds.png 与 entity/bed，没有新增任何资源路径。

## 2. 为什么是「删」

图集定义按注册 id 加载：AtlasManager 只为自己配置数组里的 id 读 assets/<ns>/atlases/<id>.json
（26.4 源码 AtlasManager.java:164 只 loadAndStitch KNOWN_ATLASES 里的 12 个）。86.1 的配置里已没有 beds，
包内 atlases/beds.json 永远不会被解析，留着只会误导作者。这与 87.0 的 signs、89.0 的 armor_trims 是同一类处置。

## 3. 贴图与旧精灵

- textures/entity/bed/<color>.png 在 86.0 已从原版 JAR 删除；包内覆写自 86.1 起也没有原版消费者。
- 86.0 节点已经把包内床单切成 textures/block/<color>_bed_{head,foot}_*，那些方块贴图仍被 86.0 起的新床模型消费。
- 源实体床单不删：贴图不是定义文件，作者的模型、自定义图集或模组仍可能按路径引用（项目口径见
  [migration-gaps](../../research/migration-gaps.md)）。

## 4. 项目实现

- EntitySheetUpgrades.apply 的 major == 86 && minor == 1 分支调用 removeRemovedAtlas(workspace, "86.1", "beds")
  （[EntitySheetUpgrades.java:99-100](../../../core/src/main/java/top/syshub/viarp/convert/modern/EntitySheetUpgrades.java#L99-L100)）；
  ModernPackUpgrades 的 (major == 86 && minor <= 1) 分派把 86.0 / 86.1 交给它
  （[ModernPackUpgrades.java:110-111](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L110-L111)）。
- removeRemovedAtlas
  （[EntitySheetUpgrades.java:114](../../../core/src/main/java/top/syshub/viarp/convert/modern/EntitySheetUpgrades.java#L114)）
  只处理 assets/minecraft/atlases/<id>.json：存在即 deleteFile 并告警「vanilla no longer registers this atlas,
  so the definition can never be consumed. Block models now sample the per-block textures instead.」
- 测试：[ModernDeadResourceCleanupTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernDeadResourceCleanupTest.java)
  的 removesAtlasesThatVanillaNoLongerRegisters（86.0 → 86.1 时删 beds.json，保留仍在注册的 blocks.json）。

## 5. 边界与观察项

- 自定义命名空间：assets/mypack/atlases/beds.json 不动。原版不请求该 id，但模组可能注册，按「其他命名空间
  一般不改」保留。
- 86.0 的切片以 vanillaAtlasSources("beds", ...) 为前提：包内 atlases/beds.json 不是标准 directory 来源时，
  86.0 节点只告警不切片，86.1 再把该文件删掉。这是 86.0 节点当时的决定，86.1 不回头补（红线 14），
  作者需要自行提供切好的方块贴图。
