# 幼体模型、幼体装备与新增纹理

本节点新增的 31 个资源文件全部是幼体内容，配套的 Java 改动也是「把成年模型拆成成年/幼体两套」。对资源包而言这是**「增」**：成年纹理路径一个没改，幼体改读新的纹理路径。

## 1. 模型拆分

- **村民**：`VillagerModel` 删去 `BABY_TRANSFORMER`（`MeshTransformer.scaling(0.5F)`），新增 `model/npc/BabyVillagerModel`。`VillagerRenderer` 不再靠缩放复用成年纹理，而是 `state.isBaby ? VILLAGER_BABY_LOCATION : VILLAGER_BASE_LOCATION`，职业层也用 `BabyVillagerModel(VILLAGER_BABY_NO_HAT)`。
- **僵尸村民**：`ZombieVillagerModel` 增加幼体变体 `BabyZombieVillagerModel`，并新增 `createBabyArmorMeshSet(...)`。
- **僵尸/溺尸/尸壳**：`BabyZombieModel`、`BabyDrownedModel`。
- **猪灵**：抽出 `AbstractPiglinModel`，再拆成 `AdultPiglinModel`/`BabyPiglinModel` 与 `AdultZombifiedPiglinModel`/`BabyZombifiedPiglinModel`；`ModelLayers.PIGLIN_BABY`、`ZOMBIFIED_PIGLIN_BABY` 在 `LayerDefinitions` 注册。
- **动物**：`BabyAxolotlModel`、`BabyDonkeyModel`、`BabyPigModel`、`BabyTurtleModel` + `AdultTurtleModel`（`TurtleModel` 变成共用的基类）、`BabyWolfModel`，`AbstractEquineModel` 同步调整。
- **人形盔甲**：`HumanoidModel` 把盔甲部件集合按槽位抽成 `ADULT_ARMOR_PARTS_PER_SLOT` 与 `BABY_ARMOR_PARTS_PER_SLOT`（幼体的腿用 `waist`、脚用 `left_foot`/`right_foot`），新增 `createBabyArmorMeshSet(inner, outer, armOffset)` 与 `createBabyArmorMesh`。

## 2. 幼体装备定义

- `EquipmentClientInfo.LayerType` 新增 `HUMANOID_BABY("humanoid_baby")`；`equipment/*.json`（chainmail、copper、diamond、gold、iron、leather、netherite、turtle_scute）都补了 `humanoid_baby` 层，`leather` 有两层（底色 + overlay）。
- 对应纹理目录是 `textures/entity/equipment/humanoid_baby/`：chainmail、copper、diamond、gold、iron、leather、leather_overlay、netherite、turtle_scute 共 9 张。
- 成年人的 `humanoid`/`humanoid_leggings` 定义保持不变。

## 3. 新增的 31 张纹理

| 分组 | 数量 | 路径 |
| --- | --- | --- |
| 幼体盔甲 | 9 | `entity/equipment/humanoid_baby/{chainmail,copper,diamond,gold,iron,leather,leather_overlay,netherite,turtle_scute}.png` |
| 猪灵 | 2 | `entity/piglin/{piglin_baby,zombified_piglin_baby}.png` |
| 村民 | 8 | `entity/villager/baby/{desert,jungle,plains,savanna,snow,swamp,taiga}.png` + `entity/villager/villager_baby.png` |
| 僵尸 | 4 | `entity/zombie/{zombie_baby,husk_baby,drowned_baby,drowned_outer_layer_baby}.png` |
| 僵尸村民 | 8 | `entity/zombie_villager/baby/{desert,jungle,plains,savanna,snow,swamp,taiga}.png` + `entity/zombie_villager/zombie_villager_baby.png` |

删除数为 0。另有 9 张幼体/实体贴图被原版更新（cat_british_shorthair_baby、donkey_baby、mule_baby、pig_temperate_baby、turtle_baby、wolf_tame_baby、zombie_villager/type/plains 等，画布尺寸均不变，完整列表见 [shaders-and-textures.md](shaders-and-textures.md) §3）。

## 4. 对旧包的影响

- 成年生物的纹理路径没有变化，旧包的自定义成年外观继续生效。
- 幼体改读新的纹理路径（例如 `villager_baby.png`、`piglin_baby.png`、`humanoid_baby/*`）。旧包只有成年纹理，幼体会显示原版的新纹理。
- 按红线 12，这是「新版本新增的内容」：不复制、不缩放、不伪造幼体纹理。若作者自己想要幼体外观，应在 81.0 的包里直接提供这些路径。
- 装备定义同理：旧包覆写的 `equipment/iron.json` 没有 `humanoid_baby` 层时，幼体不会穿上该包定义的盔甲，这是作者文件覆盖原版的自然结果，不做合并。
