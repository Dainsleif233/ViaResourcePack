# 模型与幼年层（格式 77.0）

> 证据：`refer/diff/76.0-77.0.patch` 中 `net/minecraft/client/model/` 的 29 个文件与 `animation/definitions` 的 2 个文件；官方资源清单 05.md 的 77.0 段（`:34-226`）。

## 1 模型类拆分

| 76.0 | 77.0 | 说明 |
| --- | --- | --- |
| FelineModel、CatModel、OcelotModel（3 个删除） | AbstractFelineModel + AdultFelineModel/BabyFelineModel、AdultCatModel/BabyCatModel、AdultOcelotModel/BabyOcelotModel | 猫/豹猫的成人与幼年拆成独立模型 |
| ChickenModel | AdultChickenModel + BabyChickenModel | ColdChickenModel 同步调整 |
| WolfModel | AdultWolfModel + BabyWolfModel | |
| RabbitModel | AdultRabbitModel + BabyRabbitModel | 新增 RabbitAnimation、BabyRabbitAnimation |
| （无） | BabyCowModel、BabyPigModel、BabySheepModel | 幼年独立模型 |

## 2 画布尺寸

| 模型 | 76.0 | 77.0 | 资源包影响 |
| --- | --- | --- | --- |
| 成人猫（AdultFelineModel） | 64×32 | 64×32 | 无 |
| 成人鸡（AdultChickenModel） | 64×32 | 64×32 | 无 |
| 成人狼（AdultWolfModel） | 64×32 | 64×32 | 无 |
| 成人兔（AdultRabbitModel） | 64×32 | **64×64** | 布局重建，旧纹理不兼容 |
| 幼年鸡（BabyChickenModel） | （旧为成人模型 + BabyModelTransform） | 16×16 | 新增内容，红线 12 |
| 幼年牛（BabyCowModel） | 同上 | 64×64 | 新增内容 |
| 幼年猫（BabyFelineModel） | 同上 | 32×32 | 新增内容 |
| 幼年猪（BabyPigModel） | 同上 | 32×32 | 新增内容 |
| 幼年兔（BabyRabbitModel） | 同上 | 32×32 | 新增内容 |
| 幼年羊（BabySheepModel） | 同上 | 64×32 | 新增内容 |
| 幼年狼（BabyWolfModel） | 同上 | 32×32 | 新增内容 |

76.0 的幼年生物没有独立贴图，是成人模型加 `BabyModelTransform` 缩放；77.0 起每个幼年有独立模型与独立贴图，这些都是新增内容。

## 3 兔子 UV 对照（为什么不能改名）

旧 `RabbitModel` 用一张 64×32 画布同时服务成人/幼年（`createBodyLayer(boolean baby)` + `BABY_TRANSFORMER`）；新 `AdultRabbitModel` 是 64×64 画布的重建模型。即使 texOffs 原点相同，盒体尺寸也不同，UV 展开区域随之改变：

| 部位 | 旧 RabbitModel | 新 AdultRabbitModel |
| --- | --- | --- |
| body | texOffs(0, 0)，盒体 6×5×10 | texOffs(0, 0)，盒体 8×6×10 |
| head | texOffs(32, 0)，盒体 5×4×5 | texOffs(0, 16)，盒体 5×5×5 |
| 前腿 | texOffs(8, 15)，2×7×2 | texOffs(36, 18)，2×4×2 |
| 后腿/haunch | texOffs(8, 24)，2×1×7 | texOffs(20, 24)，2×1×6 |

旧画布的像素在新布局下会被采样到错误的部位，因此 8 个兔子纹理按红线 13 删除旧文件（详见 [entity-texture-moves.md](entity-texture-moves.md)）。

## 4 羊毛层

- `SheepWoolLayer` 新增 `BABY_SHEEP_WOOL_LOCATION = textures/entity/sheep/sheep_wool_baby.png`，幼年偏移 1：新增贴图，红线 12 不处理。
- `SheepWoolUndercoatLayer` 不再给幼年渲染（只保留成年 model）：undercoat 贴图路径没有变化，旧的 `sheep_wool_undercoat.png` 仍被成年使用。

## 5 QuadrupedModel

`QuadrupedModel` 新增构造器重载 `QuadrupedModel(ModelPart root, Function<Identifier, RenderType> renderType)`，默认 `RenderTypes::entityCutoutNoCull`。没有 texOffs、盒体或画布变化。

## 6 ModelLayers / LayerDefinitions

`ModelLayers` 删除的是内部层 id（不是资源路径）：`COLD_CHICKEN_BABY`、`COLD_PIG_BABY`、`PIG_BABY_SADDLE`、`SHEEP_BABY_WOOL_UNDERCOAT`、`WOLF_BABY_ARMOR`。`LayerDefinitions` 只是把幼年层注册到新模型上。

## 7 资源包判定

- 幼年纹理、幼年模型层、羊毛幼年贴图：**增** → 不处理（红线 12）。
- 成人猫/鸡/狼画布与盒体不变：没有迁移动作。
- 成人兔子：**改** 且无法等价迁移 → 删除旧纹理（红线 13）。
