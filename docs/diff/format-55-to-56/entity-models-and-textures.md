# 实体模型与贴图：55 → 56

本节点既有实体的贴图**画布与 UV 布局零变化**。改动分三类：腿部镜像（既有内容，渲染层）、快乐恶魂（新增）、干枯恶魂与 harness（新增）。

## 1. 四足动物腿部镜像（既有内容，渲染层）

补丁把 `QuadrupedModel` 的腿网格抽成可镜像的形式：

- `QuadrupedModel.createBodyMesh(int i, CubeDeformation)` → `createBodyMesh(int i, boolean bl, boolean bl2, CubeDeformation)`（patch:9547-9581）。
- 新增 `createLegs(PartDefinition partDefinition, boolean bl, boolean bl2, int i, CubeDeformation cubeDeformation)`：
  - 右腿 `cubeListBuilder = CubeListBuilder.create().mirror(bl2).texOffs(0, 16)...`
  - 左腿 `cubeListBuilder2 = CubeListBuilder.create().mirror(bl).texOffs(0, 16)...`
- 即 `bl` 控制左腿镜像、`bl2` 控制右腿镜像。

调用点：

| 模型 | 55 之前 | 56 之后 | 效果 |
| --- | --- | --- | --- |
| `PigModel`（patch:9543） | `createBodyMesh(6, cubeDeformation)`，四腿都不镜像 | `createBodyMesh(6, true, false, cubeDeformation)` | 左腿（前/后）改为镜像 |
| `SheepModel`（patch:9589） | `createBodyMesh(12, CubeDeformation.NONE)` | `createBodyMesh(12, false, true, CubeDeformation.NONE)` | 右腿（前/后）改为镜像 |
| `WolfModel`（patch:9601） | `right_hind_leg`/`right_front_leg` 与左腿共用不镜像的 builder | 右侧两腿改用 `CubeListBuilder.create().mirror().texOffs(0, 18)...` | 右腿改为镜像 |

`mirror()` 只把该 cube 的采样区域水平翻转；UV 布局、贴图尺寸、模型 JSON 都不变，所以**贴图侧既看不出也无法修复**。这与格式 50 的牛（左腿改为镜像）是同一类渲染层变化，当时的结论同样是「不可做」。这里也不适用红线 13 的「改不了就删」：贴图本身没有被移动或删除，删除只会让作者的美术消失、由原版默认图兜底，并不能恢复镜像前的效果。

## 2. 快乐恶魂（新增，红线 12）

- `GhastModel`（patch:9334-9392）改用 `PartNames`（`BODY`/`INNER_BODY`/`GOGGLES`/`TENTACLE`），并把触须动画抽成静态方法供快乐恶魂复用；`PartNames`（patch:9646-9670）新增 `INNER_BODY`、`GOGGLES`、`HARNESS`、`tentacle(int)`。
- `HappyGhastModel`（patch:9445-9535）：新模型，画布 64×64（patch:9521），`MeshTransformer.scaling(4.0F)`。
- `HappyGhastHarnessModel`（patch:9392-9445）：`createHarnessLayer`，画布 64×64（patch:9429），harness 装备层。
- `HappyGhastRenderState`（patch:11416-11429）与 `HappyGhastRenderer`（patch:11357-11416）：使用新实体贴图 `entity/ghast/happy_ghast.png`、`happy_ghast_baby.png`（patch:11377-11378）。
- `ModelLayers`（patch:9632-9646）新增 `HAPPY_GHAST`、`HAPPY_GHAST_BABY`、`HAPPY_GHAST_HARNESS`、`HAPPY_GHAST_BABY_HARNESS`；`LayerDefinitions`（patch:9609-9632）注册。
- `EntityRenderers`（patch:11346-11357）注册 `HAPPY_GHAST`。
- `RidingHappyGhastSoundInstance`（patch:11778-11824）：骑乘音效 `HAPPY_GHAST_RIDING`，循环，音量随速度。

旧包不可能包含这些资源；原版 `entity/ghast/ghast.png` 仍然存在（普通恶魂继续用它），快乐恶魂走新路径，不会被旧包误覆盖。

## 3. 干枯恶魂方块与 harness 物品（新增，红线 12）

- `BlockModelGenerators`（patch:389-436）：`createDriedGhastBlock` 生成 hydration 0-3 的方块状态与模型。
- `ModelTemplates`（patch:502-523）新增 `DRIED_GHAST`；`TextureMapping`（patch:523-545）新增 `driedGhast`（particle/top/bottom/north/south/east/west/tentacles）；`TextureSlot`（patch:545-556）新增 `TENTACLES`。
- `ItemModelGenerators`（patch:457-502）：`generateWolfArmor` 改为通用的 `generateTwoLayerDyedItem`、16 个 harness 物品、快乐恶魂刷怪蛋。
- `EquipmentAssetProvider`（patch:436-457）为 harness 生成 `<dye>_harness` 装备层；`EquipmentClientInfo`（patch:11735-11748）新增 `HAPPY_GHAST_BODY("happy_ghast_body")`。

## 4. 贴图元数据与物品渲染身份（内部 API）

- `TextureAtlasSprite`（patch:11685-11721）新增 `animated` 字段（由 `AnimationMetadataSection` 是否存在决定）与 `isAnimated()`。
- `BlockModelWrapper`（patch:11429-11478）按 quad 的 sprite `isAnimated()` 标记 `ItemStackRenderState.animated`；`ItemStackRenderState`（patch:11522-11560）新增 `modelIdentityElements`（`appendModelIdentityElement`/`getModelIdentity`），`SpecialModelWrapper`（patch:11593-11618）把 special renderer 的参数加入 identity。
- 这些是物品渲染缓存身份的内部改进，模型 JSON Schema 没有变化，资源包作者无感知。

## 5. 结论

| 变更 | 对资源包 | 处置 |
| --- | --- | --- |
| 猪/羊/狼腿部镜像 | 贴图采样变化，无法在贴图上等价表达 | 不迁移，本文档记录 |
| 快乐恶魂、干枯恶魂、harness、新音效 | 新增内容 | 不处理（红线 12） |
| `TextureAtlasSprite.isAnimated`、物品 identity | 内部 API | 不处理 |
