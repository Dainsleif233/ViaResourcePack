# 81.0 → 81.1：幼年实体模型与纹理

## 1 证据

- 新增纹理 13 张，全部在 `assets/minecraft/textures/entity/`：`hoglin/hoglin_baby.png`、`hoglin/zoglin_baby.png`、`panda/{panda_baby,lazy_panda_baby,worried_panda_baby,playful_panda_baby,brown_panda_baby,weak_panda_baby,aggressive_panda_baby}.png`、`sniffer/snifflet.png`、`strider/{strider_baby,strider_cold_baby}.png`。
- 模型文件（`refer/diff/81.0-81.1.patch`）：`model/animal/panda/BabyPandaModel.java`（新增 46 行，`extends PandaModel`）、`PandaModel.java`（−5，删除 `BABY_TRANSFORMER`）；`model/monster/hoglin/BabyHoglinModel.java`（新增 69 行，`extends HoglinModel`）、`HoglinModel.java`（+7/−31，删除 `createBabyLayer`）；`model/monster/strider/{AdultStriderModel.java（新增 100 行）, BabyStriderModel.java（新增 48 行）}`、`StriderModel.java`（+8/−100）；`model/animal/sniffer/SniffletModel.java`（新增 85 行，`extends SnifferModel`）、`SnifferModel.java`（−7，删除 `BABY_TRANSFORMER`）；`model/animal/fox/BabyFoxModel.java`（+4/−3，UV 调整）。
- `model/geom/LayerDefinitions.java`（+13/−7）把基于 transformer 的幼年层换成独立模型：`ModelLayers.PANDA_BABY` = `BabyPandaModel.createBodyLayer()`（原来 `pandaBodyLayer.apply(PandaModel.BABY_TRANSFORMER)`）、`SNIFFER_BABY` = `SniffletModel.createBodyLayer()`、`STRIDER_BABY` = `BabyStriderModel.createBodyLayer()`、`HOGLIN_BABY` = `BabyHoglinModel.createBodyLayer()`。
- `model/geom/ModelLayers.java`（−1）：删除 `STRIDER_BABY_SADDLE`。
- 渲染器：`PandaRenderer.java`（+20，新增 `BABY_TEXTURES` 按 `Gene` 选择，`state.isBaby` 时用它）；`StriderRenderer.java`（+13，幼年与幼年寒冷纹理，鞍层对幼年传 `null` 模型）；`HoglinRenderer`/`ZoglinRenderer`/`AbstractHoglinRenderer`（幼年纹理选择，`AbstractHoglinRenderer` 用 `new BabyHoglinModel(...)` 烘焙幼年层）；`SnifferRenderer`（`state.isBaby` 时用 `snifflet.png`）。

## 2 81.1 的形态

| 实体 | 81.0 | 81.1 |
| --- | --- | --- |
| 熊猫 | `PANDA_BABY` 层由成人几何套 `BABY_TRANSFORMER`，贴图始终是成人变体 | `BabyPandaModel` 几何 + 7 张幼年变体贴图，按 Gene 选择 |
| Hoglin / Zoglin | `HoglinModel.createBabyLayer()` | 独立 `BabyHoglinModel`，幼年贴图 |
| 炽足兽 | `StriderModel` 兼作成人/幼年，幼年有鞍层 | `AdultStriderModel`/`BabyStriderModel` 拆分，幼年无鞍层 |
| 嗅探兽幼体 | 复用 `SnifferModel` + `BABY_TRANSFORMER` | `SniffletModel` + `snifflet.png` |
| 狐狸幼体 | 成人 UV 变换 | `BabyFoxModel` 自有 UV |

## 3 旧包后果

这些纹理在 81.0 中不存在，旧包不可能合法覆写它们；模型几何是 Java 代码，资源包无法覆盖。所以旧包在 81.1 中的表现与 81.0 相同，没有需要迁移的既有内容。

## 4 迁移规则

不处理（红线 12）：新增实体纹理交由原版默认资源兜底。

## 5 测试清单

无（不涉及迁移代码）。

## 6 红线判定

- 红线 12：只迁移旧包既有内容的定义变更；新增纹理不处理 ✓
- 红线 13 增：不处理 ✓
- 红线 14：只考虑当前节点，与 82.0 无关 ✓
