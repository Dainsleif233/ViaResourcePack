# Pig 纹理画布与实体渲染器重构

## 1. `pig.png`：64×32 → 64×64

- 逐像素比对：241 个差异像素，**可见差异 0**（所有差异像素 alpha 为 0）；新增的下半区（y=32..63）全部透明。
- 原因：`PigModel.createBodyLayer` 现在返回 `LayerDefinition.create(mesh, 64, 64)`；`createSaddleLayer` 仍是 64×32。`LayerDefinitions` 中 `PIG` / `PIG_BABY` 用 `createBodyLayer`，`PIG_SADDLE` 用 `createSaddleLayer`。
- 新增 `ColdPigModel`（继承 `PigModel`）：在 `createBasePigModel` 基础上把 `body` 换成 `texOffs(28, 8)` 的 10×16×8 盒与 `texOffs(28, 32)` 的 0.5 膨胀 overlay，`PartPose.offsetAndRotation(0, 11, 2, π/2, 0, 0)`，返回 64×64。
- `ModelLayers` 新增 `cold_pig`、`cold_pig_baby`。
- `PigRenderer` 从 `AgeableMobRenderer` 改为 `MobRenderer`，按 `PigRenderState.variant` 的 `ModelType` 选 `AdultAndBabyModelPair`；纹理取 `variant.fullTexture()`。`PigRenderState.variant` 为 47 新增。
- 资产：`pig.png`、`cold_pig.png`、`warm_pig.png` 都是 64×64。

**对旧包的含义**：普通 `PigModel` 的 UV 坐标没有变化，旧 64×32 纹理在 64×64 画布下按旧坐标采样仍然正确；cold pig 使用自己的模型和纹理。因此旧包不迁移也不会出现错误采样。47 节点的 `expandPigTextureCanvas`（[IntermediatePackUpgrades.java:976-996](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L976-L996)）现在把 2:1 的无动画 `pig.png` 无损补齐为正方形透明画布（HD 等比例，如 128×64 → 128×128），原有像素不动；这不是正确性要求。

> 说明：无法从客户端 JAR 验证 `PigVariant` → 纹理的具体绑定（变体定义是数据侧 JSON，客户端 JAR 只有 assets）；「cold pig 用 `cold_pig.png`」由类名与 `fullTexture()` 渲染路径推断。

## 2. 马与熊猫渲染器

- `HorseRenderer`、`PandaRenderer`、`HorseMarkingLayer` 把 `Util.make(new EnumMap<>(...))` 改成 `Maps.newEnumMap(Map.of(...))`。
- 所有纹理路径字符串未变：`textures/entity/horse/horse_*.png`、`textures/entity/horse/horse_markings_*.png`、`textures/entity/panda/*.png`。
- `HorseMarkingLayer` 的 `Markings.NONE` 从 `null` 改为哨兵 `ResourceLocation.withDefaultNamespace("invisible")`，渲染判断相应改为 `resourceLocation != INVISIBLE_TEXTURE`。该值只用于同一静态实例的身份比较，`NONE` 时不会渲染，也不会去加载并不存在的 `textures/invisible.png`。

## 3. 其余实体渲染改动

- `AbstractBoatRenderer`：水下时不再按气泡角度旋转。
- `FrogRenderer`：`isSwimming = frog.isInWater()`（不再含气泡判断）。
- `ItemRenderer`：索引判断补上 `i >= 0`。
- `LivingEntityRenderer`：披风显示判断改为模式匹配写法。
- `GameRenderer`：传送门 / 反胃的旋转效果改由 `LocalPlayer.portalEffectIntensity` 与 `getEffectBlendFactor` 驱动（常量 `PORTAL_SPINNING_SPEED = 20.0F`、`NAUSEA_SPINNING_SPEED = 7.0F`）。

这些改动都不读取新的资源路径。
