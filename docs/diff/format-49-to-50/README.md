# Format 49 → 50 源码级变更分析（25w04a → 25w05a）

> 证据基准：`refer/diff/49-50.patch`（1702 行；44 个文件 = 40 改 + 4 新增、0 删除；93 个 hunk；+510/−253），全部路径位于 `net/minecraft/client/`。补丁内 `ReportEnvironment` 的版本串由 `25w04a` 改为 `25w05a`（patch:795-803），与 `refer/pack-version-changes.md:57` 的 `49->50: 25w04a->25w05a` 一致。
> 本工作区没有 25w04a / 25w05a 的客户端 JAR（`~/.gradle/caches/fabric-loom` 只有 1.14.4 / 1.16 / 1.19.3 / 1.19.4 / 1.20.2 / 1.20.3 / 1.20.5 / 26.1），所以本文没有 assets 索引差分和逐文件 sha1 对比；凡涉及具体贴图内容或具体资源路径的结论一律标「需 JAR 复核」。
> 判定口径是 [AGENTS.md](../../../AGENTS.md) 的红线 12–14，且只针对 `49 → 50` 这一个节点（红线 14）。

## 核心结论

1. **本节点没有任何资源解析规则的收紧或放宽。** 44 个文件全是客户端 Java 代码（模型几何、渲染器接口、新方块/粒子、游戏逻辑），不存在像 `45`（24w46a，`.mcmeta` 改严格 Codec ⇒ 坏字段从忽略变成整次重载失败）那样「旧包突然加载失败」的变化。
2. **对资源包真正有感的只有牛/蘑菇牛的贴图空间。** `CowModel.createBodyLayer()` 的 `LayerDefinition.create(meshDefinition, 64, 32)` 改为 `(meshDefinition, 64, 64)`（patch:171-218），而 `MOOSHROOM` 仍与 `COW` 共用这一层（patch:425、500）。旧包里的 64×32 牛贴图在新模型下按 64×64 归一化采样 ⇒ 每个 v 坐标的采样行减半，整张图错位（不只是新增区域）。
3. **左腿 UV 改为镜像。** `left_hind_leg` / `left_front_leg` 改用带 `.mirror()` 的 builder，右腿仍非镜像（patch:207-215）。左右腿共用同一块 UV 区域，这一项在贴图上无法等价修复。
4. **牛的贴图改为按变体分派。** `CowRenderer` 删掉 `COW_LOCATION = textures/entity/cow/cow.png`，改读 `cowRenderState.variant.modelAndTexture().asset().texturePath()`（patch:1605-1676）。具体变体路径由 `CowVariant` 的资产定义给出，不在本补丁内，需 JAR 复核。
5. **其余全部是新增内容或纯 Java 行为**：`BUSH` / `FIREFLY_BUSH` 方块、`FIREFLY` 粒子、WARM/COLD 牛模型与层、幼年牛变换器、方块实体渲染器接口新增相机位置参数、信标光束按距离放大、疾跑判定重写等。按红线 12（增不处理）与「无资源包语义」处置。
6. **当前实现：`case 50` 已补齐。** `IntermediatePackUpgrades` 的 `case 50` 调用 `migratePigAndCowVariants50`：先扩牛/哞菇画布（`expandCowTextureCanvas50`），再成对改名 `pig`→`temperate_pig`、`cow`→`temperate_cow` 并改写模型引用。

## 1. 版本跃迁与文件分组

### 1.1 快照与资产差分

- 版本锚：49 = 25w04a、50 = 25w05a（`refer/pack-version-changes.md:57`、`:175-176`；补丁内 `ReportEnvironment` 也写作 `25w05a`）。
- 本机没有这两个快照的客户端 JAR，因此没有 assets 索引差分，也没有逐文件 sha1 对比。
- 补丁覆盖的是客户端源码而不是资源，所以下文结论都以「源码读哪条资源、怎么读」为证据，而不是「资源文件本身变了什么」。

### 1.2 文件分组

| 分组 | 文件数 | 文件 | 资源包可见性 |
| --- | --- | --- | --- |
| 牛模型与变体 | 7 | `CowModel`、`WarmCowModel`（新）、`ColdCowModel`（新）、`CowRenderState`（新）、`CowRenderer`、`LayerDefinitions`、`ModelLayers` | **有**：贴图空间 64×32→64×64、左腿镜像、变体路径 |
| 新方块与新粒子 | 5 | `BlockColors`、`BlockModelGenerators`、`FireflyParticle`（新）、`ParticleEngine`、`ItemBlockRenderTypes` | 只有新增内容（红线 12） |
| 方块实体渲染器接口 | 24 | `BlockEntityRenderer`、`BlockEntityRenderDispatcher`、`BeaconRenderer` 与 21 个具体渲染器 | 无（纯 Java 接口与几何） |
| 其他 | 8 | `LocalPlayer`、`ClientPacketListener`、`ClientLevel`、`HorseInventoryScreen`、`TestInstanceBlockEditScreen`、`OptimizeWorldScreen`、`ReportEnvironment`、`ZombifiedPiglinRenderer` | 无（游戏逻辑/GUI/网络/版本串） |

## 2. 变更分类与红线判定

### 2.1 旧包既有内容的定义变更（红线 13「改」）

| 变更 | 证据 | 判定 |
| --- | --- | --- |
| 牛/蘑菇牛模型声明的贴图空间 64×32 → 64×64 | patch:171-218（`LayerDefinition.create(meshDefinition, 64, 64)`）、patch:425/500（`MOOSHROOM` 仍用同一层） | 定义变更：可迁移。画布扩展到 64×64 对既有像素无损（UV 归一化分母恢复为 64），详见 [cow-model-and-variants.md](cow-model-and-variants.md) §2 |
| 左腿 UV 改为镜像 | patch:207-215 | 定义变更：**不可等价迁移**（左右腿共用 UV 区域） |
| `CowRenderer` 删除固定贴图常量，改按 `CowVariant` 资产取路径 | patch:1605-1676 | 定义变更：旧 `cow.png` 失去消费者；目标路径需 JAR 复核 |
| head 新增口鼻盒 `texOffs(0, 32)` | patch:198-199 | 新增内容（红线 12「增」）：不处理 |

### 2.2 新增内容（红线 12「增」：不处理）

- `BUSH` / `FIREFLY_BUSH` 方块、草色 tint、cross 模型与物品模型、cutout 渲染层（patch:1-34、1058-1076）。
- `FIREFLY` 粒子及注册（patch:804-896）。
- `COLD_COW` / `WARM_COW` 及其 `_BABY` 层与模型（patch:118-265、416-417、611-612、725-743）。
- 幼年牛/蘑菇牛改用 `CowModel.BABY_TRANSFORMER`（patch:426-427、501-502）。

### 2.3 纯 Java 行为（无资源包语义）

方块实体渲染器接口新增 `Vec3` 相机位置参数（24 个文件）、信标光束按距离放大与视距 256→`Integer.MAX_VALUE`、玩家疾跑判定重写、队伍选项改枚举、马/驴物品栏、测试实例尺寸 clamp、世界优化屏幕参数、`ClientLevel.playPlayerSound`、僵尸猪灵外层盔甲层索引修正。逐条见 [misc-java.md](misc-java.md)。

## 3. 子文档索引

| 文档 | 覆盖内容 |
| --- | --- |
| [cow-model-and-variants.md](cow-model-and-variants.md) | `CowModel` 重构、64×64 UV 空间、镜像腿、新口鼻盒、WARM/COLD 模型、`CowRenderer`/`CowRenderState`、蘑菇牛共用层、迁移选项与需复核项 |
| [block-entity-renderers.md](block-entity-renderers.md) | `BlockEntityRenderer#render` 新增 `Vec3`、调度器传参、22 个渲染器的签名同步、`BeaconRenderer` 的光束半径/高度/视距变化 |
| [new-blocks-and-particles.md](new-blocks-and-particles.md) | `BUSH`/`FIREFLY_BUSH` 的 tint/模型/渲染层、`FireflyParticle` 的行为参数与注册 |
| [misc-java.md](misc-java.md) | 疾跑判定、队伍选项枚举、`playPlayerSound`、马/驴 GUI、测试实例尺寸、世界优化、版本串、僵尸猪灵盔甲层 |

## 4. 迁移实现对比与结论

### 4.1 节点是否被认识

已认识：`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:20-26` 的 `FORMATS` 列表包含 `50`（同一行区间还含 49、51），`LAST_CLIENT_TARGET = 97.1`（同文件 :15）。所以 49 → 50 是一个可达的转换节点，不是跳号。

### 4.2 规则实现

`core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java` 的 `switch` 现有 case：33、34、35、36、37、38、39、43、44、45、47、48、49、50、51、52、53、54、57、60；`default` 注释为「其余发布节点未确认本类能安全执行的迁移」，直接 `break`。`case 50` 调用 `migratePigAndCowVariants50(workspace)`：`expandCowTextureCanvas50` 处理 `cow.png`、`red_mooshroom.png`、`brown_mooshroom.png`，随后 `moveTexturePairs(workspace, 50, ...)` 成对改名 `pig`→`temperate_pig`、`cow`→`temperate_cow`。

`firefly` 粒子与 `bush` / `firefly_bush` 方块没有资源包侧规则：粒子定义与图集精灵都是新增内容，按红线 12 不处理。

### 4.3 结论

| 缺口 | 可迁移性 | 当前实现 |
| --- | --- | --- |
| 牛/蘑菇牛 64×32 → 64×64 画布 | 可做：把内容贴 (0,0) 到 64×64 透明画布（HD 贴图按比例） | 已迁移；有 `.mcmeta` 时保留原尺寸并告警 |
| 左腿镜像 | 不可做（共用 UV 区域，改贴图会同时翻转右腿） | 不迁移，扩图时告警 |
| 变体贴图路径改名 | 目标名见 [resource-pack-versions/03.md](../../research/resource-pack-versions/03.md):444-446（`temperate_pig` / `temperate_cow`），JAR 未复核 | 已迁移（成对改名 + 模型引用改写） |
| 新口鼻盒/耳/角、WARM/COLD 模型 | 红线 12 不处理 | 不处理 |

结论：`case 50` 已实现画布扩展与变体改名；镜像腿无法在贴图上等价迁移，只在扩图时告警。动画贴图（`.mcmeta` 存在）保持原尺寸并告警，留给作者手工处理。`migration-gaps.md` 的 50 行仍由共享文件的维护者更新。

## 5. 观察项

1. **50 与 77.0 是两段改名链。** [resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 77.0 一节（:104-155）记录 `entity/cow/temperate_cow.png` → `entity/cow/cow_temperate.png`（:130）、`cold_cow` → `cow_cold`（:129）、`warm_cow` → `cow_warm`（:131）、`brown_mooshroom` → `mooshroom_brown`（:132）、`red_mooshroom` → `mooshroom_red`（:133）。而 [migration-gaps.md](../../research/migration-gaps.md) format 50 那一行把 77.0 的目标名（`cow_temperate`）直接记在 50 名下。50 当时的实际名字是 `temperate_cow.png`（[resource-pack-versions/03.md](../../research/resource-pack-versions/03.md):445 明确「将温带牛纹理`cow`重命名为`temperate_cow`」），77.0 再改成 `cow_temperate`；具体资源文件是否存在仍待 JAR 复核。
2. **蘑菇牛同样受影响。** `MOOSHROOM` 与 `COW` 共用一个 `LayerDefinition`（patch:500），所以 `textures/entity/cow/{red,brown}_mooshroom.png` 也被要求 64×64；但蘑菇牛渲染器不在本补丁内，路径没有变化（改名在 77.0）。
3. **WarmCowModel 替换整个 head 后不再含角。** patch:225-264 的 `addOrReplaceChild("head", ...)` 只重建了头、口鼻与耳朵，基础模型里以命名盒形式挂在 head 上的 `right_horn`/`left_horn` 被整块替换掉；ColdCowModel 则改为把角作为 head 的子部件重新添加（patch:122-170）。这是原版模型结构差异，不是资源包问题。
4. **需 JAR 复核清单**：(a) 50 时 NORMAL / WARM / COLD 变体的精确贴图路径（wiki 汇总只给出了 `temperate_pig` / `temperate_cow`，WARM / COLD 是新增文件）；(b) 官方 64×64 牛贴图与旧 64×32 贴图在重叠区的像素差异（决定「扩展画布」是否足够）；(c) 左腿镜像在官方贴图上是否肉眼可见（取决于腿区是否水平对称）。
