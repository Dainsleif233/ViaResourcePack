# Format 47 → 48 源码级变更分析（25w02a → 25w03a）

> 依据 `refer/diff/47-48.patch`（57 文件 = 45 改 + 8 新增 + 4 删除、110 hunk、+1435/−767），路径全部位于 `net/minecraft/client/`。`ReportEnvironment` 的客户端版本串由 `25w02a` 改为 `25w03a`（补丁 :1670-1681），与 JAR 的 `version.json` 一致。
> 快照比对：25w02a 客户端 JAR sha1 `5dc770c10d3769f9f3437a2bd7029b10b9c0d780`（28,433,347 B，`pack_version` {resource 47, data 62}，world 4298）；25w03a sha1 `9acca901e3564a91250b941cd2c55a55d0b71bca`（28,534,222 B，{resource 48, data 63}，world 4304）。

## 核心结论

1. **本边界的资源包语义变化集中在鞍具**：鞍从「实体模型内置的一层，直接画实体合图或独立鞍图」改为「`EquipmentSlot.SADDLE` 物品的 `equippable` 组件 → 装备 asset → `EquipmentClientInfo` 层定义 → 独立装备纹理」。`SaddleLayer` 与 `SaddleableRenderState` 删除，新增 `SimpleEquipmentLayer`；`EquipmentClientInfo.LayerType` 新增 8 个鞍具层（:3155-3174）。
2. **纹理路径迁到 `textures/entity/equipment/<层名>/<纹理名>.png`**：原版新增 8 张鞍具纹理与 `equipment/saddle.json`，并删除 `textures/entity/{pig/pig_saddle,strider/strider_saddle}.png`。
3. **炽足兽鞍图是纯移动**（64×128，sha1 前后相同 `fa6bb526d4c0f8c30c4c209a0b805b5a234e5938`）；**猪鞍图是扩画布**（64×32 → 64×64，130 个非透明像素坐标与 RGBA 全同，包围盒 x 28–63、y 19–29，旧图第 30–31 行全透明）。
4. **马、驴、骡、骷髅马、僵尸马、骆驼的鞍具原本画在体表合图里**，48 把它们拆进独立的 `EquineSaddleModel`/`CamelSaddleModel`（:707-785、:840-919）。自定义体表图的鞍具像素要按 UV 掩膜抽到新鞍具纹理，不能整图复制；掩膜与逐像素证据见 [mount-texture-evidence.md](../../research/mount-texture-evidence.md)。
5. **体表纹理的 12 处变更（`camel/camel.png` 与 11 张 `horse/*.png`）是原版重绘**：路径不变、体表 UV 不变，旧包覆盖不需要迁移（原版删掉的是不再被采样的旧鞍具/填充像素）。
6. **`equipment/saddle.json` 是新增内容**（8 个层都指向 `minecraft:saddle`），按红线 12 不生成、不补齐；作者已自带时保留（§4）。
7. **测试方块（`test_block`/`test_instance_block`）与测试 GUI 是新增内容**：`blockstates/`、`items/`、`models/block/`、`textures/block/` 各若干，语言键 +93；旧包不受影响。
8. 其余为 Java 内部重构：模型构建器（`MeshDefinition.apply`、`MeshTransformer.IDENTITY`、`PartDefinition.clearChild` 语义收紧）、`BeaconRenderer` 泛型化、`StructureBlockRenderer` → `BlockEntityWithBoundingBoxRenderer`、村民 `Holder` 化、`SelectItemModelProperty` codec 抽取、热带鱼 `variant` → `pattern` 改名。没有资源文件格式变化。
9. 项目已含 `case 48`（`moveTexturePairs` + `MountSaddleUpgrades`），实现对照见 §4。

## 1 版本跃迁与文件分组

57 个文件按目录互斥分组（合计 57）：

| 分组 | 文件数 | 内容 |
|---|---:|---|
| 实体模型与图层 | 14 | `model/` 8（含新增 `CamelSaddleModel`、`EquineSaddleModel`）、`model/geom/` 3（`LayerDefinitions`、`ModelLayers`、`PartNames`）、`model/geom/builders/` 3（`MeshDefinition`、`MeshTransformer`、`PartDefinition`） |
| 实体渲染器、图层与渲染状态 | 23 | `renderer/entity/` 9、`layers/` 5（含新增 `SimpleEquipmentLayer`，删除 `SaddleLayer`、`HorseArmorLayer`）、`state/` 9（含删除 `SaddleableRenderState`） |
| 方块实体渲染与 GUI | 10 | `blockentity/` 5（含新增 `BlockEntityWithBoundingBoxRenderer`、`TestInstanceRenderer`，删除 `StructureBlockRenderer`）、`gui/` 5（含新增 `TestBlockEditScreen`、`TestInstanceBlockEditScreen`） |
| 物品模型与数据生成 | 6 | `data/models/` 2、`resources/model/EquipmentClientInfo`、`renderer/item/properties/select/` 3（含新增 `ComponentContents`） |
| 其余 Java | 4 | `ClientLevel`、`ClientPacketListener`、`ReportEnvironment`、`LocalPlayer` |

8 个新增文件：`TestBlockEditScreen`、`TestInstanceBlockEditScreen`、`CamelSaddleModel`、`EquineSaddleModel`、`BlockEntityWithBoundingBoxRenderer`、`TestInstanceRenderer`、`SimpleEquipmentLayer`、`ComponentContents`。
4 个删除文件：`StructureBlockRenderer`、`HorseArmorLayer`、`SaddleLayer`、`SaddleableRenderState`。

### 1.1 快照与资产差分

对两个客户端 JAR 的 `assets/` 逐文件 sha1 比对（脚本 `C:/Users/Dainsleif/AppData/Local/Temp/ad4748.py`）：

- 条目 9421 → 9442：**新增 23、删除 2、变更 13**。
- 新增 23：`blockstates/test_block.json`、`blockstates/test_instance_block.json`、`equipment/saddle.json`、`items/test_block.json`、`items/test_instance_block.json`、`models/block/test_block_{accept,fail,log,start}.json`、`models/block/test_instance_block.json`、`textures/block/test_block_{accept,fail,log,start}.png`、`textures/block/test_instance_block.png`、`textures/entity/equipment/{camel_saddle,donkey_saddle,horse_saddle,mule_saddle,pig_saddle,skeleton_horse_saddle,strider_saddle,zombie_horse_saddle}/saddle.png`。
- 删除 2：`textures/entity/pig/pig_saddle.png`、`textures/entity/strider/strider_saddle.png`。
- 变更 13：`lang/en_us.json`、`textures/entity/camel/camel.png`、`textures/entity/horse/{donkey,horse_black,horse_brown,horse_chestnut,horse_creamy,horse_darkbrown,horse_gray,horse_skeleton,horse_white,horse_zombie,mule}.png`。
- `lang/en_us.json`：7003 → 7096 键（新增 93、删除 0、修改 0），全部是测试方块/测试命令键（`block.minecraft.test_block`、`commands.test.*`、`test_block.*`、`test_instance.*`、`test.error.*` 等）。

## 2 变更分类与红线判定

### 2.1 A 类：鞍具纹理的来源与路径迁移（需迁移）

- 47 的 `SaddleLayer`（:2648-2690）用 `RenderType.entityCutoutNoCull(textureLocation)` 直接画实体模型，纹理是硬编码路径；马/骆驼等的鞍具部件则直接长在体表模型里，纹理由体表图承载。
- 48 的 `SimpleEquipmentLayer`（:2691-2755）从渲染状态的 `ItemStack` 取 `DataComponents.EQUIPPABLE`，`assetId()` 非空时按 `LayerType` 交给 `EquipmentRenderer` 画。渲染状态字段由 `boolean isSaddled` 改成 `ItemStack saddle = ItemStack.EMPTY`（:2874-2965），由 `getItemBySlot(EquipmentSlot.SADDLE).copy()` 填充。
- 原版装备 asset（`EquipmentAssetProvider` :72-93）把 8 个 `*_SADDLE` 层都指向 `minecraft:saddle`；对应文件是 `textures/entity/equipment/<层名>/saddle.png`。旧包的独立鞍图与新路径一一对应，属于「挪」。
- 体表合图里的鞍具像素属于「改」：48 用专用鞍具模型按同一 UV 采样，必须把旧图对应区域抽到新鞍图；体表本身仍被体表模型采样，原样保留。

### 2.2 A 类：鞍具层的模型拆分（决定鞍图 UV）

- `AbstractEquineModel`（:492-581）删除鞍具与缰绳部件；新 `EquineSaddleModel` 基于同一体表网格加回这些部件（:840-919）。`CamelModel` → `CamelSaddleModel`（:594-785）同理，缰绳仍在 `isRidden` 时可见。
- 因此新旧鞍图的 UV 布局一致（同一网格、同一 `texOffs`），但**新鞍图是独立文件**，体表图不再被鞍具层采样。

### 2.3 增：装备 asset、LayerType、测试方块与 GUI（红线 12，不处理）

- `equipment/saddle.json` 与 8 个 `LayerType`、8 张原版鞍具纹理：旧包不写时原版默认兜底。
- `test_block`/`test_instance_block` 的 blockstate、模型、物品模型、纹理、语言键与两个编辑界面：新方块的新内容，旧包无对应文件。
- `PartNames.UPPER_MOUTH`、`MeshTransformer.IDENTITY` 等新 API：无资源侧表现。

### 2.4 改：体表纹理重绘（不迁移）

`camel/camel.png` 与 11 张 `horse/*.png` 只是原版把旧鞍具/填充像素从体表图里删掉；体表模型采样的 UV 与旧版可见 RGBA 一致（[mount-texture-evidence.md](../../research/mount-texture-evidence.md)）。旧包覆盖继续有效，不需要改。

### 2.5 零影响：模型构建器、渲染器与其余 Java

`MeshDefinition.apply`、`MeshTransformer.IDENTITY`、`PartDefinition.clearChild` 语义收紧（不存在的子部件改为抛 `IllegalArgumentException`，`BoggedModel` 随之改用 `addOrReplaceChild`）、`BeaconRenderer` 泛型化、`BlockEntityWithBoundingBoxRenderer` 取代 `StructureBlockRenderer`、村民 `Holder` 重构、`SelectItemModelProperty` 的 cases codec 抽取、热带鱼 `variant` → `pattern` 改名，以及 `ClientLevel`/`ClientPacketListener`/`LocalPlayer`/`HorseInventoryScreen`/`CreateWorldScreen`/`FittingMultiLineTextWidget` 等，都是 Java 内部行为，不改变资源文件读取方式。

## 3 子文档索引

| 文档 | 覆盖内容 |
|---|---|
| [saddle-equipment-and-textures.md](saddle-equipment-and-textures.md) | 鞍具层机制、`LayerType`、装备 asset 与纹理目录、原版资产差分、猪/炽足兽与合图抽取的迁移口径、失败路径 |
| [entity-models-and-layers.md](entity-models-and-layers.md) | 鞍具模型拆分、`ModelLayers`/`LayerDefinitions` 新层、模型构建器 API、渲染器接线与渲染状态字段 |
| [test-blocks-and-misc-java.md](test-blocks-and-misc-java.md) | 测试方块/测试实例方块的渲染器与界面、`BeaconRenderer`、村民 `Holder`、物品模型属性 codec、热带鱼改名、版本串 |

## 4 迁移实现对比与结论

项目侧现状：`PackFormatHistory.FORMATS` 已含 48；`IntermediatePackUpgrades.apply` 的 `case 48`（`IntermediatePackUpgrades.java:203-210`）依次调用 `migratePigSaddle`（猪鞍图补画布或挪路径）、`moveTexturePairs(..., true)`（炽足兽鞍图，冲突删旧）与 `MountSaddleUpgrades.apply`（从体表合图抽鞍具）。

| 变更 | 可迁移性 | 迁移方式 | 项目实现 |
|---|---|---|---|
| 炽足兽鞍图路径 | 可迁移（字节相同） | 挪到 `entity/equipment/strider_saddle/saddle.png` | 已实现（`moveTexturePairs`，含 `.mcmeta`） |
| 猪鞍图路径 | 可迁移（像素相同、画布扩大） | 挪到 `entity/equipment/pig_saddle/saddle.png` 并补成正方形 | 已实现（`migratePigSaddle`：2:1 旧图补画布，正方形连边车移动；目标已存在则删旧） |
| 8 种坐骑鞍具从体表拆出 | 可迁移（UV 掩膜） | 按 `saddleMask` 逐像素抽取 | 已实现（`MountSaddleUpgrades`：骆驼/驴/骡/骷髅马/僵尸马各一；普通马 7 张齐全且掩膜一致才合并） |
| `equipment/saddle.json` | 增，不需要 | 不生成 | 已按红线 12 不生成；作者自带时 `MountSaddleUpgrades` 跳过抽取 |
| 体表纹理重绘 | 不需要 | 保留旧图 | 无需处理 |
| 测试方块/GUI | 增，不需要 | 不处理 | 无需处理 |
| 模型构建器/渲染器重构 | 不需要 | 无资源格式变化 | 无需处理 |

### 4.1 结论

48 的资源侧断点只有鞍具：一条是「独立鞍图挪路径」，一条是「合图里的鞍具像素拆成独立纹理」。项目两条都实现了，且对合图抽取做了来源校验（整数倍正方形、RGBA8、掩膜逐像素一致、目标未占用、七色马必须齐全），不猜、不合成。猪鞍图会把 2:1 的旧画布补成正方形（48 的模型是 64×64），新旧路径冲突时按红线 13 删旧。`equipment/saddle.json` 属新增，按红线 12 留给原版默认。

## 5 观察项

1. 已处理：`moveTexturePairs(workspace, 48, …)` 现在传 `discardOnCollision=true`，新旧路径鞍图并存时走 `planTexturePair`，删除旧贴图（含 `.mcmeta`）并记录告警，不再让整包转换失败（红线 13「挪」）。
2. 已处理：`migratePigSaddle` 把 2:1 的旧猪鞍图补成正方形（内容保持左上、底部透明），已是正方形时连 `.mcmeta` 一起移动。48 的 `PIG_SADDLE` 模型是 64×64（`PigModel.createBodyLayer`；47 是 64×32 的 `createSaddleLayer`），不补画布会被纵向压扁一半。带 `animation` 边车的旧图无法安全扩画布，按红线 13 删除并告警。
3. `MountSaddleUpgrades` 只在至少一张来源图存在时运行；来源图可能来自不同资源包且互不覆盖，这里不模拟包优先级，普通马缺一色即整体跳过并告警。
4. `equipment/saddle.json` 若写未知层名，`LayerType.CODEC`（`StringRepresentable.fromEnum`）会拒绝；该 asset 加载失败的最终回退（missing asset / 空层）不在本补丁内，未验证。
5. `PartDefinition.clearChild` 现在对不存在的子部件抛异常；这是 Java 模型 API 的语义收紧，依赖旧约定的自定义模型代码可能因此在烘焙阶段失败，资源包侧没有迁移手段。