# Format 78 → 78.1 源码级变更分析（26.1-snapshot-3 → 26.1-snapshot-4）

**结论先行**：`refer/diff/78.0-78.1.patch` 改了 31 个客户端 Java 文件（30 改 + 1 增），`assets/` 从 10,372 个条目变为 10,387 个：新增 15、删除 0、变更 5。全补丁没有任何资源包加载器的 Schema 变化（0 处 `Codec` 字段变更）：15 个新纹理是幼年马、驴、骡的实体纹理，4 张变更纹理只是原版重绘（仍是 16×16），语言文件只多 1 个键，9 个幼马音效事件由代码注册。Java 侧是幼年马模型与渲染器重写、实体 feature 渲染拆成 solid / translucent 两遍、粒子渲染状态与目标重整、水遮罩混合。这些要么是「增」，要么是渲染内部重构，按红线 12 不迁移。当前 `ModernPackUpgrades` 没有 78.1（也没有 78.0）分支，直通就是这个节点的完整实现。

## 1. 版本与证据

- 版本映射：`78.0` = 26.1 Snapshot 3，`78.1` = 26.1 Snapshot 4（[resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 78.0 / 78.1 节）。README 说明这类只跳次要号的版本变更往往来自 JAR 内资源替换而非格式调整（[README.md](../../research/resource-pack-versions/README.md) 的「已知偏差」）。
- `version.json`：26.1 Snapshot 3 = `{resource 78.0, data 97.0}`，world 4767，protocol 1073742113，build 2026-01-13T12:46:17Z；26.1 Snapshot 4 = `{resource 78.1, data 97.1}`，world 4768，protocol 1073742114，build 2026-01-20T14:14:21Z。
- 客户端 JAR（sha1 与官方 version manifest 一致）：26.1 Snapshot 3 `7d4a5d1026cbd2fec3db1c801cf9d25e0e558285`（37,362,626 B）；26.1 Snapshot 4 `b21782e8a4d5ad265254824f7a7031a7017ee754`（37,388,222 B）。
- 补丁 `refer/diff/78.0-78.1.patch`：1,858 行、31 个文件（30 改 + 1 增，无删除）、81 个 hunk、+632/−402，全部在 `net/minecraft/client/**`；`ReportEnvironment` 未改，没有版本串锚点，边界由 JAR 内 `version.json` 确认。
- 全量 `assets/` 比对（逐条目 sha1）：10,372 → 10,387；新增 15、删除 0、变更 5；全部在 `minecraft` 命名空间。

## 2. 补丁在改什么

| 分组 | 文件数 | +/− | 内容 |
| --- | --- | --- | --- |
| `model`（equine + geom） | 6 | +130/−64 | 新增 `BabyDonkeyModel`；`AbstractEquineModel.createBabyMesh` 改成自有 UV 的幼马网格；`DonkeyModel`/`EquineSaddleModel` 删除幼马相关层；`LayerDefinitions`/`ModelLayers` 删除幼马鞍、幼马盔甲层 |
| `renderer/feature` | 12 | +293/−126 | 每个 feature renderer 拆成 `renderSolid` / `renderTranslucent`，`FeatureRenderDispatcher` 分两遍派发并单独清理提交节点 |
| `renderer/entity` | 5 | +118/−109 | `HorseRenderer`/`DonkeyRenderer`/`UndeadHorseRenderer` 改用纹理集合与幼年变体；`HorseMarkingLayer`；`EntityRenderers` 注册 |
| `renderer`（根） | 6 | +88/−101 | `LevelRenderer` 把粒子提取挪到提取阶段并新增粒子渲染目标；`QuadParticleRenderState`/`SubmitNodeCollector` 的 `prepare` 增加 translucent 参数与 `isEmpty`；`RenderType.hasBlending`；`RenderPipelines` 水遮罩加 `BlendFunction.TRANSLUCENT` |
| `data` + `multiplayer` | 2 | +3/−2 | `Main`（数据生成器）；`ClientLevel` 的末地闪光改用默认时钟时间 |

新增 1 个文件：`model/animal/equine/BabyDonkeyModel.java`（83 行）；无删除。

## 3. 资源层面的实际变化

### 3.1 资产差分

新增 15 个纹理（全部是 78.0 不存在的幼年实体纹理）：

```text
textures/entity/horse/donkey_baby.png
textures/entity/horse/horse_black_baby.png
textures/entity/horse/horse_brown_baby.png
textures/entity/horse/horse_chestnut_baby.png
textures/entity/horse/horse_creamy_baby.png
textures/entity/horse/horse_darkbrown_baby.png
textures/entity/horse/horse_gray_baby.png
textures/entity/horse/horse_markings_blackdots_baby.png
textures/entity/horse/horse_markings_white_baby.png
textures/entity/horse/horse_markings_whitedots_baby.png
textures/entity/horse/horse_markings_whitefield_baby.png
textures/entity/horse/horse_skeleton_baby.png
textures/entity/horse/horse_white_baby.png
textures/entity/horse/horse_zombie_baby.png
textures/entity/horse/mule_baby.png
```

与官方更新日志 78.1 的「实体纹理」列表一致（[05.md](../../research/resource-pack-versions/05.md)）。旧包不可能包含这些文件，属于「增」，红线 12 不处理。

### 3.2 变更的 5 个文件

| 文件 | 变化 | 迁移判定 |
| --- | --- | --- |
| `lang/en_us.json` | 7,808 → 7,809 个键：新增 `test.error.sequence.minimum_tick`，无删除、无改值 | 语言文件是原版的，不是包内内容；无需迁移 |
| `textures/block/stripped_spruce_log_top.png` | 16×16 不变，60 个像素重绘 | 同尺寸重绘，旧覆写仍按同一 UV 采样，无需迁移 |
| `textures/entity/chicken/chicken_cold_baby.png` | 16×16 不变，4 个像素重绘 | 同上 |
| `textures/entity/chicken/chicken_temperate_baby.png` | 16×16 不变，4 个像素重绘 | 同上 |
| `textures/entity/chicken/chicken_warm_baby.png` | 16×16 不变，31 个像素重绘 | 同上 |

### 3.3 声音事件

更新日志列了 9 个幼马事件（`entity.baby_horse.ambient/hurt/death/angry/eat/fall/land/step/breathe`）。两个快照的 `assets/` 里都没有 `sounds.json`，声音事件由代码注册；对资源包而言这是新版新增的事件，属于「增」。

### 3.4 Java 侧

详见 [baby-equine-models.md](baby-equine-models.md) 与 [render-and-pipeline-refactors.md](render-and-pipeline-refactors.md)。没有任何文件涉及资源包加载、模型 JSON、图集、字体、着色器程序或 pack.mcmeta 的解析。

## 4. 分类与红线

- **A 类（旧包既有内容、定义方式变化，需要迁移）**：无。
- **B 类（新版新增内容）**：15 个幼年实体纹理、9 个幼马音效事件、1 个语言键。红线 12：不猜测、不补齐、不伪造。
- **C 类（原版内容重绘）**：4 张 16×16 纹理。尺寸与路径不变，旧包的覆写仍然合法且按原 UV 采样；红线 13 的「改」只针对加载会失败或语义被替换的情况，这里不需要也不应该删除作者的覆写。
- **D 类（内部重构）**：feature 渲染分遍、粒子目标、水遮罩混合、末地闪光时钟、幼马模型与渲染器。对资源包没有可见影响。
- 红线 14：本文只处理 78.0 → 78.1 这一个节点。78.0 的绊线渲染组问题属于上一个节点，见 [format-77.0-to-78.0/README.md](../format-77.0-to-78.0/README.md)，不在本节点处理。

## 5. 子文档

| 文档 | 内容 |
| --- | --- |
| [baby-equine-models.md](baby-equine-models.md) | 幼年马/驴/骡的模型、层定义、渲染器、纹理与音效，以及为什么不需要迁移 |
| [render-and-pipeline-refactors.md](render-and-pipeline-refactors.md) | feature 渲染分遍、粒子渲染状态与目标、`RenderType`/`RenderPipelines`、末地闪光、数据生成器 |

## 6. 当前实现对比

| 项 | 现状 | 结论 |
| --- | --- | --- |
| `ModernPackUpgrades` 的 78.1 分支 | 没有（[ModernPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java) 的分派在 76.0 之后直接到 83.0，77/78/78.1/79 均为直通） | 本节点无需迁移，直通即完整 |
| 格式节点表 | `PackFormatHistory` 的节点串包含 `78 78.1`（[PackFormatHistory.java](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java)） | 已能路由到 78.1 |
| 单元测试 | 没有 78/78.1 测试 | 没有迁移逻辑就没有可测的分支；不建议为直通节点加空测试 |
| 迁移台账 | `migration-gaps.md` 只有 78.0 行（绊线），没有 78.1 行 | 与本节点一致：没有需要记录的缺口 |

### 6.1 结论

对 78.0 → 78.1 而言，当前实现（不迁移）就是完整实现：没有旧包既有内容的定义变更，只有新版新增素材、原版重绘和内部渲染重构。

## 7. 完善方案

无需代码改动。若将来要验证直通行为，已有的通用升级测试（`ResourcePackUpgrader` 的路由测试）已经覆盖「节点无分支时原样通过」，不必为 78.1 单独新增。
