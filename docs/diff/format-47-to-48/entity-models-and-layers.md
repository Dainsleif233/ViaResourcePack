# 鞍具模型拆分与图层注册（format 47 → 48）

> 依据 `refer/diff/47-48.patch» 中的模型、图层定义、模型构建器与实体渲染器，行号为补丁行号。纹理侧的迁移见 [saddle-equipment-and-textures.md](saddle-equipment-and-textures.md)，总体结论见 [README.md](README.md)。

## 1 鞍具模型从体表模型拆出

- `AbstractEquineModel»（:492-581）删除了 `SADDLE»、`LEFT_SADDLE_MOUTH»、`LEFT_SADDLE_LINE»、`RIGHT_SADDLE_MOUTH»、`RIGHT_SADDLE_LINE»、`HEAD_SADDLE»、`MOUTH_SADDLE_WRAP» 常量、对应部件与 `saddleParts»/`ridingParts» 字段。体表模型只剩身体与头部。
- 新增 `EquineSaddleModel»（:840-919），继承 `AbstractEquineModel<EquineRenderState>»：
  - `createSaddleLayer(boolean bl)» = `createFullScaleSaddleLayer(bl).apply(bl ? BABY_TRANSFORMER : MeshTransformer.IDENTITY)»。
  - `createFullScaleSaddleLayer(boolean bl)»：网格取 `bl ? createFullScaleBabyMesh(CubeDeformation.NONE) : createBodyMesh(CubeDeformation.NONE)»；`saddle» 用 `texOffs(26, 0)» 与 `addBox(-5, -8, -9, 10, 9, 9, new CubeDeformation(0.5F))»；`left/right_saddle_mouth» 用 `texOffs(29, 5)» 与 1×2×2；`left/right_saddle_line» 用 `texOffs(32, 2)»、0×3×16 且 `PartPose.rotation(-π/6, 0, 0)»；`head_saddle» 用 `texOffs(1, 1)»、6×5×6、deform 0.22；`mouth_saddle_wrap» 用 `texOffs(19, 0)»、4×5×2、deform 0.2；`LayerDefinition.create(meshDefinition, 64, 64)»。
  - `setupAnim» 里 `ridingParts»（左右 `saddle_line»）的 `visible» 等于 `equineRenderState.isRidden»。
- 新增 `CamelSaddleModel»（:707-785），继承 `CamelModel»：`createSaddleLayer()» 复用 `createBodyMesh()»，最终 `LayerDefinition.create(meshDefinition, 128, 128)»；鞍具盒 `texOffs(74,64)» 9×5×11、`(92,114)» 7×3×11、`(0,89)» 15×12×27（deform 0.05）；缰绳 `reins» 与 `bridle» 也在该层，`reins.visible = camelRenderState.isRidden»。
- `DonkeyModel»（:786-839）：新增 `DONKEY_TRANSFORMER»；`createBodyLayer(float)» 改为 `createBodyMesh → DONKEY_TRANSFORMER → scaling(f)»，`createBabyLayer(float)» 追加 `BABY_TRANSFORMER»；新增 `createSaddleLayer(float f, boolean bl)» = `EquineSaddleModel.createFullScaleSaddleLayer(bl).apply(DONKEY_TRANSFORMER).apply(bl ? BABY_TRANSFORMER : IDENTITY).apply(MeshTransformer.scaling(f))»。
- `PigModel»（:920-933）：删除 `createSaddleLayer(CubeDeformation)»（旧的 64×32 鞍具画布）。`PIG_SADDLE» 改用 `createBodyLayer(new CubeDeformation(0.5F))»（64×64），见 §2。

## 2 ModelLayers 与 LayerDefinitions

`ModelLayers»（:1495-1553）新增 8 对图层，全部以 `"saddle"» 为第二个参数：

| 图层 | register 参数 |
|---|---|
| `CAMEL_SADDLE» / `CAMEL_BABY_SADDLE» | `camel» / `camel_baby» |
| `DONKEY_SADDLE» / `DONKEY_BABY_SADDLE» | `donkey» / `donkey_baby» |
| `HORSE_SADDLE» / `HORSE_BABY_SADDLE» | `horse» / `horse_baby» |
| `MULE_SADDLE» / `MULE_BABY_SADDLE» | `mule» / `mule_baby» |
| `SKELETON_HORSE_SADDLE» / `SKELETON_HORSE_BABY_SADDLE» | `skeleton_horse» / `skeleton_horse_baby» |
| `ZOMBIE_HORSE_SADDLE» / `ZOMBIE_HORSE_BABY_SADDLE» | `zombie_horse» / `zombie_horse_baby» |
| `PIG_SADDLE» / `PIG_BABY_SADDLE» | `pig» / `pig_baby» |
| `STRIDER_SADDLE» / `STRIDER_BABY_SADDLE» | `strider» / `strider_baby» |

`LayerDefinitions»（:962-1494）中的绑定：

- `layerDefinition9 = EquineSaddleModel.createSaddleLayer(false)»、`layerDefinition10 = ...(true)»；`meshTransformer3 = MeshTransformer.scaling(1.1F)»。`HORSE_SADDLE» 用 `layerDefinition9.apply(meshTransformer3)»，幼体用 `layerDefinition10.apply(meshTransformer3)»；`SKELETON_HORSE_*» 与 `ZOMBIE_HORSE_*» 用未缩放的 9/10。
- `DONKEY_SADDLE» 用 `DonkeyModel.createSaddleLayer(0.87F, false)»，`MULE_SADDLE» 用 `(0.92F, false)»，幼体对应传 `true»。
- `CAMEL_SADDLE» 用 `layerDefinition33»（`CamelSaddleModel.createSaddleLayer()»），幼体再 `apply(CamelModel.BABY_TRANSFORMER)»。
- `PIG_SADDLE» 用 `layerDefinition39»（`PigModel.createBodyLayer(new CubeDeformation(0.5F))»），幼体再 `apply(PigModel.BABY_TRANSFORMER)»。
- `STRIDER_SADDLE» 用 `layerDefinition25»，幼体再 `apply(StriderModel.BABY_TRANSFORMER)»。

## 3 模型构建器 API

- `MeshDefinition.apply(MeshTransformer)»（:1565-1576）新增，返回变换后的网格，供 `LayerDefinition.apply» 链式使用。
- `MeshTransformer.IDENTITY»（:1577-1588）新增恒等变换，替代「不用变换」的空分支写法。
- `PartDefinition.clearChild»（:1589-1605）语义收紧：旧实现无条件 `addOrReplaceChild(name, empty, PartPose.ZERO)»；新实现先 `children.get(name)»，为 `null» 时抛 `IllegalArgumentException("No child with name: " + name)»，否则用该子部件原有的 `partPose» 重建空部件。
- `PartNames.UPPER_MOUTH = "upper_mouth"»（:1554-1564）新增。
- 受 `clearChild» 影响，`BoggedModel»（:582-593）把 `clearChild("mushrooms")» 改成 `addOrReplaceChild("mushrooms", CubeListBuilder.create(), PartPose.ZERO)»；`PolarBearModel»（:934-961）把 `BABY_TRANSFORMER» 改为 private，`createBodyLayer(boolean bl)» 对幼体 `apply(BABY_TRANSFORMER)» 后再 `scaling(1.2F)»。

## 4 渲染器接线与渲染状态

| 渲染器 | 变化 |
|---|---|
| `HorseRenderer»（:2353-2399） | 删除 `HorseArmorLayer»，改挂两个 `SimpleEquipmentLayer»：`HORSE_BODY»（`bodyArmorItem» + `HorseModel»）与 `HORSE_SADDLE»（`saddle» + `EquineSaddleModel»） |
| `DonkeyRenderer»（:2218-2305） | 新增 `Type» 枚举（texture/model/babyModel/saddleLayer/saddleModel/babySaddleModel），按驴/骡分别绑定 |
| `UndeadHorseRenderer»（:2513-2601） | 同样改用 `Type» 枚举（骷髅马/僵尸马） |
| `CamelRenderer»（:2174-2217） | 新增 `CAMEL_SADDLE» 的 `SimpleEquipmentLayer»（成年/幼年 `CamelSaddleModel»） |
| `PigRenderer» / `StriderRenderer»（:2400-2484） | `SaddleLayer» 换成 `SimpleEquipmentLayer»，纹理参数删除 |
| `AbstractHorseRenderer»（:2154-2173） | `extractRenderState» 写入 `saddle = getItemBySlot(SADDLE).copy()» |
| `EntityRenderers»（:2306-2352） | 构造参数从纹理改为 `Type» 枚举 |

渲染状态（:2874-2965）：`CamelRenderState»、`EquineRenderState»、`PigRenderState»、`StriderRenderState» 的 `boolean isSaddled» 改为 `ItemStack saddle = ItemStack.EMPTY»；`SaddleableRenderState» 删除。

## 5 是否需要迁移

不需要。这些改动只改变 Java 侧的模型组织与图层注册，纹理路径仍由装备 asset（[saddle-equipment-and-textures.md](saddle-equipment-and-textures.md)）决定；`clearChild» 的语义收紧属于模型 API，资源包没有对应格式可迁移。
