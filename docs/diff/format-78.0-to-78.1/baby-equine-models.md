# 幼年马、驴、骡：模型、渲染器与纹理

## 1. 补丁里改了什么

- **新增** `model/animal/equine/BabyDonkeyModel.java`（83 行）：驴和骡的幼年模型改为独立类，`LayerDefinitions` 的 `ModelLayers.DONKEY_BABY` 与 `MULE_BABY` 都改用它（`DonkeyModel.createBabyLayer(...)` 的调用被删除）。
- `AbstractEquineModel.createBabyMesh(CubeDeformation)` 不再用 `BABY_TRANSFORMER`（`BabyModelTransform` + `createFullScaleBabyMesh`）缩放成年网格，而是直接手写幼年网格，拥自己的 UV：身体 `texOffs(0, 13)`、尾巴 `(24, 34)`、四条腿 `(12, 46)/(0, 46)/(12, 34)/(0, 34)`、颈 `head_parts (30, 0)`、头 `(0, 0)`。常量 `BABY_TRANSFORMER` 与 `createFullScaleBabyMesh` 被删除。
- `ModelLayers` 删除了 7 个幼年层：`DONKEY_BABY_SADDLE`、`HORSE_BABY_ARMOR`、`HORSE_BABY_SADDLE`、`MULE_BABY_SADDLE`、`SKELETON_HORSE_BABY_SADDLE`、`UNDEAD_HORSE_BABY_ARMOR`、`ZOMBIE_HORSE_BABY_SADDLE`；`LayerDefinitions` 同步删除对应注册，`DonkeyModel`/`EquineSaddleModel` 去掉幼年鞍的网格方法。
- 渲染器：`HorseRenderer`（+36/−11）、`DonkeyRenderer`（+16/−43）、`UndeadHorseRenderer`（+20/−44）改为按「基础纹理 + 标记纹理」的集合持有成年与幼年两套纹理，`HorseMarkingLayer`（+23/−7）同步；`EntityRenderers`（+23/−4）的注册相应调整。

## 2. 纹理与音效

- 新增 15 个纹理（`assets/minecraft/textures/entity/horse/*_baby.png`，含 `donkey_baby`、`mule_baby`、13 个 `horse_*_baby`），见 [README §3.1](README.md#31-资产差分)。这些路径在 78.0 中不存在。
- 更新日志 78.1 列出的 9 个幼马音效事件（`entity.baby_horse.*`）由代码注册，资源包里没有 `sounds.json`。

## 3. 为什么不需要迁移

- 幼年纹理是**新版新增内容**：旧包（78.0 及以前）不可能合法地提供这些文件，红线 12 要求不猜测、不补齐、不伪造。
- 成年马、驴、骡的纹理路径与内容都没有变化（本次资产差分删除 0 个文件），旧包对成年纹理的覆写仍然生效。
- 幼年实体在 78.0 用的是成年网格缩放 + 成年纹理；78.1 换成自有 UV 的幼年网格与幼年纹理。旧包里没有「幼年纹理」这种东西可言，作者也无法提前适配；这是原版对新增内容的组织方式变化，不是旧包既有内容的定义变更。
- 幼年鞍、幼年盔甲的模型层被删除，但那是原版内部的 `ModelLayers` 注册，不涉及资源包文件。

## 4. 红线判定

- 红线 12：「增」→ 不处理，交由原版默认资源。
- 红线 13：没有可删可挪的旧文件；成年纹理未被替换。
- 红线 14：只分析 78.0 → 78.1，不预判后续快照。
