# 新增内容：pale oak、creaking 与粒子（format 39 → 40）

本文档覆盖 24w39a → 24w40a 的资产侧变化。全部数据来自两个客户端 JAR 的逐条比对（`assets/` 8555 → 8687，新增 132、删除 0、变更 2）。

## 1. 总览

| 类别 | 新增 | 删除 | 修改 |
|---|---|---|---|
| `blockstates/` | 24 | 0 | 0 |
| `models/block/` | 51 | 0 | 0 |
| `models/item/` | 24 | 0 | 0 |
| `textures/block/` | 20 | 0 | 0 |
| `textures/entity/` | 6 | 0 | 0 |
| `textures/gui/` | 1 | 0 | 0 |
| `textures/item/` | 5 | 0 | 0 |
| `particles/` | 1 | 0 | 0 |
| `lang/` | 0 | 0 | 2 |

没有任何既有文件被删除或改写（语言文件除外），因此不存在「无法消费即删」或「挪」的对象。

## 2. pale oak 方块与物品

新木种 pale oak 带来完整的一套定义：24 个 blockstate、51 个方块模型、24 个物品模型、20 张方块贴图、5 张物品贴图，另有 `pale_moss_block`、`pale_moss_carpet`、`pale_hanging_moss` 与 `creaking_heart` 的方块定义。

- `ItemBlockRenderTypes`（补丁 :3735）为 `PALE_OAK_LEAVES`、`PALE_OAK_SAPLING`、`PALE_OAK_TRAPDOOR`、`PALE_OAK_DOOR`、`POTTED_PALE_OAK_SAPLING`、`PALE_MOSS_CARPET`、`PALE_HANGING_MOSS` 登记镂空/半透明渲染层。
- `ModelLayers`（:2793）与 `EntityRenderers`（:4032）新增 `boat/pale_oak`、`chest_boat/pale_oak` 两个模型层与对应实体渲染器，贴图为 `textures/entity/boat/pale_oak.png` 与 `textures/entity/chest_boat/pale_oak.png`。
- `textures/entity/signs/pale_oak.png`、`textures/entity/signs/hanging/pale_oak.png` 与 `textures/gui/hanging_signs/pale_oak.png` 是告示牌与悬挂牌的新贴图。

这些都是原版新增内容。按红线 12 与红线 13 的「增」，项目不创建、不补齐；旧包没有这些文件，原版默认资源会兜底。

## 3. creaking 实体

新增生物 creaking，同时带来新的渲染路径：

- `CreakingRenderer`（补丁 :3968）持有两条贴图路径：`textures/entity/creaking/creaking.png` 与 `textures/entity/creaking/creaking_eyes.png`；眼睛用 `LivingEntityEmissiveLayer` 以 `RenderType::eyes` 绘制。
- `CreakingModel`（:2631）与 `CreakingAnimation`（:314）是新的模型与动画定义；`PartNames`（:2813）新增 `upper_body`。
- `CreakingRenderState`（:4288）承载攻击、无敌、激活状态。

## 4. 粒子

- `ParticleTypes.TRAIL` 与 `TrailParticle`（补丁 :3596）：粒子沿轨迹插值飞向目标点，`particles/trail.json` 只引用既有的 `minecraft:generic_0` 精灵，没有新增粒子贴图。
- `ParticleTypes.BLOCK_CRUMBLE` 复用 `TerrainParticle.CrumblingProvider`（:3571）：它按方块贴图取纹理，不需要 `particles/*.json` 定义。
- `ParticleEngine`（:3544）注册这两个 provider；既有粒子的注册一行未改。

## 5. 迁移判定

全部为「增」，红线 12 / 13 判定不处理：不猜测、不补齐、不伪造。项目当前对 40 是 pass-through，与该判定一致。
