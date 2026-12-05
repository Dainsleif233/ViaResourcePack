# 牛与蘑菇牛：贴图空间、镜像腿与变体

> 对应补丁：`refer/diff/49-50.patch` 中的 `CowModel`（:171-218）、`ColdCowModel`（:118-170）、`WarmCowModel`（:221-265）、`LayerDefinitions`（:266-722）、`ModelLayers`（:723-743）、`CowRenderer`（:1605-1676）、`CowRenderState`（:1689-1702）。
> 具体贴图内容与变体路径需 JAR 复核（本工作区没有 25w04a / 25w05a 的客户端 JAR）。

## 1. 变更内容

`CowModel` 被拆成两层入口：

```java
public static LayerDefinition createBodyLayer() {
   MeshDefinition meshDefinition = createBaseCowModel();
   return LayerDefinition.create(meshDefinition, 64, 64);   // 旧：LayerDefinition.create(meshDefinition, 64, 32)
}

static MeshDefinition createBaseCowModel() { ... }          // 头、身、腿的完整基础网格
```

`WarmCowModel` 与 `ColdCowModel` 都 `extends CowModel`，各自 `createBodyLayer()` 先拿 `createBaseCowModel()`，再用 `addOrReplaceChild` 覆盖 `head`（暖牛）或 `head`+`body`（冷牛），最后同样声明 `64, 64`。配套的层注册：

- `ModelLayers` 新增 `COLD_COW`、`COLD_COW_BABY`、`WARM_COW`、`WARM_COW_BABY`（patch:723-743）。
- `LayerDefinitions` 中 `COW_BABY` 与 `MOOSHROOM_BABY` 从独立的 `layerDefinition15` 改为 `layerDefinition14.apply(CowModel.BABY_TRANSFORMER)`（patch:426-427、501-502），而 `COW` 与 `MOOSHROOM` 仍共用 `layerDefinition14`（patch:425、500）。

## 2. 贴图空间：64×32 → 64×64

### 2.1 机制

`LayerDefinition.create(mesh, textureWidth, textureHeight)` 只影响 UV 归一化：`CubeListBuilder` 里的 `texOffs(u, v)` 与盒子尺寸记的是 texel 坐标，烘焙时除以声明的贴图尺寸得到 `[0,1]` 坐标。运行时采样与 PNG 的实际像素尺寸无关。

因此当声明高度从 32 变成 64、而文件仍是 64×32 时：

```
旧：行 r 的归一化坐标 = r / 32
新：模型以为的归一化坐标 = v / 64   ⇒   落到 32 行图上的实际行 = (v / 64) * 32 = v / 2
```

即**每个 v 坐标的采样行减半**，整张图错位，并且 `v > 64` 才会被 clamp（旧版 `v > 32` 就被 clamp）。原来被压到最后一行的面（腿、身体下半部），现在会去采图中段的真实内容。

### 2.2 各部件 UV 范围

盒子 `w×h×d` 在贴图上的 v 跨度是 `2d + h`（上表面 d 行 + 侧面 h 行 + 下表面 d 行），u 跨度是 `2(w + d)`。

| 部件 | texOffs | 尺寸 w×h×d | v 范围 | 新模型 + 旧 64×32 图的采样行（= v/2） |
| --- | --- | --- | --- | --- |
| head | (0,0) | 8×8×6 | 0–20 | 0–10 |
| head 口鼻（新增） | (0,32) | 6×3×2 | 32–39 | 16–19（采到腿部区域） |
| body | (18,4) | 12×18×10 | 4–42 | 2–21 |
| body 背包盒 | (52,0) | 4×6×1 | 0–8 | 0–4 |
| 四条腿 | (0,16) | 4×12×4 | 16–36 | 8–18 |

u 方向的分母仍是 64，不受影响；只有 v 被压缩。注意连头部（v 0–20）都错位，所以旧牛贴图不是「只有新区域不对」，而是整头牛都采错。

### 2.3 画布扩展为什么是无损的

把 64×32 的内容贴到 64×64 透明画布的 (0,0)，每个既有 texel 的坐标不变，归一化坐标 `v/64` 与声明尺寸一致 ⇒ 所有既有面的采样恢复成 64×32 时代的精确值；新增区域为透明。

- `.mcmeta` 动画边车必须成对复制（与 format 47 的猪同一做法，见 [migration-gaps.md](../../research/migration-gaps.md) 的 format 47 行）。
- HD 贴图要按宽高比等比扩展（牛贴图是 2:1，128×64 → 128×128），不能一律硬写成 64×64。

## 3. 左腿镜像

patch:207-215：

```java
// 旧：四个腿共用一个非镜像 builder
CubeListBuilder cubeListBuilder = CubeListBuilder.create().texOffs(0, 16).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F);
partDefinition.addOrReplaceChild("right_hind_leg",  cubeListBuilder, ...);
partDefinition.addOrReplaceChild("left_hind_leg",   cubeListBuilder, ...);
partDefinition.addOrReplaceChild("right_front_leg", cubeListBuilder, ...);
partDefinition.addOrReplaceChild("left_front_leg",  cubeListBuilder, ...);

// 新：左腿镜像，右腿非镜像
CubeListBuilder cubeListBuilder  = CubeListBuilder.create().mirror().texOffs(0, 16).addBox(...);
CubeListBuilder cubeListBuilder2 = CubeListBuilder.create().texOffs(0, 16).addBox(...);
```

镜像会翻转该盒每个面的 u 方向。四条腿共用同一块 UV 区域 (0,16)，所以：

- 如果腿区在水平方向不对称，左腿会显示为右腿的镜像；
- **无法在贴图上修复**：翻转该区域会让右腿也一起翻转。只能告警让作者自查。

## 4. 新口鼻盒

基础 head 新增 `.texOffs(0, 32).addBox(-3.0F, 0.99F, -7.0F, 6.0F, 3.0F, 2.0F)`（patch:198-199），暖牛的 head 也带同一个盒子（patch:225-265），冷牛的口鼻用 `texOffs(8, 32)`（patch:122-170）。

- 在旧 64×32 包里这块区域不存在：扩展画布后为透明 ⇒ 口鼻不可见；不扩画布则会采到第 16–19 行的腿部内容。
- 按红线 12，这是新版本新增的内容，不补齐、不伪造。

## 5. 变体与贴图路径

`CowRenderer`（patch:1605-1676）从 `AgeableMobRenderer<Cow, LivingEntityRenderState, CowModel>` 改为 `MobRenderer<Cow, CowRenderState, CowModel>`：

- 删除 `private static final ResourceLocation COW_LOCATION = ResourceLocation.withDefaultNamespace("textures/entity/cow/cow.png")`。
- `models` 是 `Map<ModelType, AdultAndBabyModelPair<CowModel>>`，`ModelType.NORMAL` 用 `COW`/`COW_BABY`，`ModelType.WARM` 用 `WARM_COW`/`WARM_COW_BABY`，`ModelType.COLD` 用 `COLD_COW`/`COLD_COW_BABY`。
- `getTextureLocation(CowRenderState)` 返回 `cowRenderState.variant == null ? MissingTextureAtlasSprite.getLocation() : cowRenderState.variant.modelAndTexture().asset().texturePath()`。
- `extractRenderState` 写入 `cowRenderState.variant = cow.getVariant().value()`；`render` 在 variant 非空时先按变体/幼年换 `this.model` 再 `super.render`。
- `CowRenderState`（新）只是 `LivingEntityRenderState` 加一个 `@Nullable CowVariant variant`。

`CowVariant` 的资产路径字符串不在本补丁内，所以 50 时的 NORMAL/WARM/COLD 精确路径需 JAR 复核。已知的是：`CowRenderer` 不再引用旧常量 `textures/entity/cow/cow.png`；而 [resource-pack-versions/05.md](../../research/resource-pack-versions/05.md):129-133 显示 77.0 又把 `temperate_cow` → `cow_temperate`、`cold_cow` → `cow_cold`、`warm_cow` → `cow_warm`、`red_mooshroom`/`brown_mooshroom` → `mooshroom_red`/`mooshroom_brown`，说明 50 与 77.0 是两段链，50 时的目标名很可能是 `temperate_cow.png` 之类而不是 `cow_temperate.png`。

蘑菇牛：`MOOSHROOM` 与 `COW` 共用同一层（patch:500），所以它的贴图也被要求 64×64；但蘑菇牛渲染器不在本补丁内，50 时没有改名（改名在 77.0）。

## 6. 判定汇总

| 项目 | 判定 | 依据 |
| --- | --- | --- |
| 64×32 → 64×64 画布扩展 | **可做（无损）** | §2.1 的归一化公式；扩展后既有 texel 坐标不变 |
| 左腿镜像 | **不可做** | 左右腿共用 UV 区域 |
| 新口鼻盒、耳朵、角、WARM/COLD 模型 | 不处理 | 红线 12「增」 |
| 变体贴图路径改名 | **待 JAR 复核** | `CowVariant` 不在补丁内；77.0 还有一次改名 |
