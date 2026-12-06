# 85.0 → 86.0：26.2-snapshot-1 → 26.2-snapshot-3

**结论先行**

86.0 的资源层变化只有一件事：床不再由实体渲染器绘制，改成普通方块模型和常规物品模型。原版删除了 16 张
`textures/entity/bed/<color>.png` 实体贴图，拆成 114 张方块贴图（每色 7 张 + 2 张全色共享），删除了特殊模型类型
`minecraft:bed`、占位模型 `models/block/bed.json`、17 个 `models/item/*_bed.json` 与 `template_bed.json`，
并把 16 张 `blockstates/*_bed.json` 从单变体重写成 `facing × part` 的 8 变体。

当前实现（`ModernPackUpgrades` 的 86.0 分支 → `EntitySheetUpgrades.beds()`）先清理失效的床资源，再做贴图切片：
含已删除 `minecraft:bed` 类型的 `items/*_bed.json`、仍是旧单变体结构的 `blockstates/*_bed.json`，以及不再被任何
文件引用的 `models/{block/bed,item/*_bed,item/template_bed}.json` 都删除并告警；16 张实体床单按面切成方块贴图。
共享面只能从 `black.png` 取出的限制保留告警。单测 `ModernFormat86UpgradeTest` 覆盖 6 个分支。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 85.0 = 26.2-snapshot-1，`version.json` 为 resource 85.0 / data 101.2 |
| 右端 | 86.0 = 26.2-snapshot-3，`version.json` 为 resource 86.0 / data 102.0 |
| 版本映射 | [resource-pack-versions/05.md:475](../../research/resource-pack-versions/05.md)（85.0）、[:492](../../research/resource-pack-versions/05.md)（86.0） |
| 源码补丁 | `refer/diff/85.0-86.0.patch`：11,090 行，124 文件 = 113 改 + 8 增 + 3 删，483 hunk，+3,342/−2,935 |
| 客户端 JAR | 26.2-snapshot-1 sha1 `9bbe51129f60dd895f2a143c3eacc22ca148ba81`，38,525,833 B；26.2-snapshot-3 sha1 `b2fc8a4c04fc5984fe408aba387e316a8784d79b`，38,726,312 B（与官方 manifest 一致） |
| JAR 差分 | 条目 29,889 → 30,086；assets 10,602 → 10,741（+173 / −34 / 40 改）；data +10 / −2 / 1,439 改；class +243 / −193 / 1,029 改 |

## 2. 补丁在改什么

124 个 Java 文件全部在 `net/minecraft/client/**`：

- 主要分组：`renderer/entity` 11、`gui/render` 8、`renderer/blockentity` 7、client 根 7、`renderer/debug` 6、
  `gui/screens` 6、`renderer/{state,rendertype,feature,chunk,block}` 各 5、`data/models` 5、`renderer/special` 3、
  `gui/components` 3、`renderer/extract` 2、`model/geom` 2，其余是渲染器、粒子、多人、主类的单文件改动。
- 删除：`renderer/blockentity/BedRenderer.java`、`renderer/special/BedSpecialRenderer.java`、
  `renderer/chunk/CompileTaskDynamicQueue.java`。
- 新增：`RotatingSectionStorage`、`SectionUpdateTracker`、`BindGroupLayouts`、`StagedVertexBuffer`、
  `chunk/SectionTaskDynamicQueue`、`extract/LevelExtractor`（含 `package-info`）、`state/level/SectionUpdateRenderState`，
  属于 GPU 缓冲与区块提交队列的重构。
- 床的实现变化：`BlockModelGenerators.createBed` 改为生成常规方块模型（按 `facing`、`BedPart` 做 8 个
  `select` 变体）；`ModelTemplates` 新增 `BED_HEAD`（UP/EAST/WEST）与 `BED_FOOT`（UP/EAST/WEST/SOUTH）；
  `TextureMapping.bed(block, part)` 按 `<block>_<part>_up|east|west|south` 取方块纹理；
  `BedSpecialRenderer.Unbaked`、`ModelLayers.BED_HEAD/BED_FOOT` 随 `BedRenderer` 一起删除。
- 其余是渲染管线重构，不涉及资源加载器。

## 3. 资源层面的实际变化（客户端 JAR 差分）

### 3.1 床：实体贴图 → 方块贴图

- 删除 16 张 `assets/minecraft/textures/entity/bed/<color>.png`（64×64 实体展开图）。
- 新增 114 张 `assets/minecraft/textures/block/` 贴图（16×16）：每个颜色 7 张
  `<color>_bed_head_{up,east,west}.png` 与 `<color>_bed_foot_{up,east,west,south}.png`，
  外加 2 张全色共享的 `bed_down.png`、`bed_head_north.png`。
- 新增 35 个模型：`block/bed_head.json`、`block/bed_foot.json`、`block/template_bed.json`
  与 32 个 `block/<color>_bed_{head,foot}.json`（parent 上面两个模板，只填 `#up/#east/#west`，foot 多 `#south`）。
  `bed_head.json` 的 `north` 面引用共享的 `block/bed_head_north`，两个模板的 `down` 面引用共享的 `block/bed_down`。
- 删除 `models/block/bed.json`（85.0 内容只有 `particle`，是特殊渲染的占位）、
  `models/item/<color>_bed.json` ×16 与 `models/item/template_bed.json`。
- 改写 16 张 `blockstates/<color>_bed.json`：85.0 是 76 B 的单变体 `{"": {"model": "minecraft:block/bed"}}`；
  86.0 是约 800 B 的 8 变体（`facing=east|north|south|west` × `part=foot|head`，各带 `y` 旋转）。
- 改写 16 个 `items/<color>_bed.json`（约 1.5 KB → 约 710 B）：85.0 是 composite 的两个 `minecraft:special`
  叶子（`{"type": "minecraft:bed", "part": "head|foot", "texture": "<color>"}` + 烘焙变换）；
  86.0 是 composite 的两个 `minecraft:model` 叶子，分别指向 `block/<color>_bed_head` 与
  `block/<color>_bed_foot`（foot 带 `translation [0,0,1]`）。

### 3.2 其余资源

- 新增方块 `sulfur_spike`：24 个文件（blockstates、items 各 1，`models/block` 10，`models/item` 1，
  `textures/block` 10，`textures/item` 1）。
- 7 张 `textures/block/` 贴图美术更新：`chiseled_cinnabar`、`chiseled_sulfur`、`cinnabar`、
  `cinnabar_bricks`、`polished_cinnabar`、`polished_sulfur`、`sulfur_bricks`。
- `lang/en_us.json`：7,937 → 7,938 键，新增 `block.minecraft.sulfur_spike`；另修正
  `gamerule.lavaSourceConversion.description` 与 `block.minecraft.polished_sulfur` 两条文案。
- 无图集、着色器、字体或音效变化。

## 4. 迁移对比

| 变化 | 语义 | 当前实现 | 结论 |
|------|------|----------|------|
| `textures/entity/bed/<color>.png` → `textures/block/<color>_bed_{head,foot}_*.png` | 挪 + 改（实体长方体展开改成模型正交面切片） | `EntitySheetUpgrades.beds()`（`ModernPackUpgrades` 的 86.0 分支） | **已实现**：只写目标不存在的新图；共享面 `bed_down`/`bed_head_north` 只从 `black.png` 取并告警；切片本身无单测 |
| `items/<color>_bed.json` 里的 `minecraft:bed` 特殊模型类型被删除 | 改（类型已不存在，旧 JSON 无法解析） | `EntitySheetUpgrades.removeRemovedBedItem` | **已实现**：含该类型的定义删除并告警；无法等价拆成 head/foot，恢复原版 |
| `blockstates/<color>_bed.json` 重写成 8 变体，`models/block/bed.json` 被删除 | 改 | `EntitySheetUpgrades.removeOldBedState` | **已实现**：不是 `facing × part` 结构的覆盖删除并告警 |
| `models/item/<color>_bed.json`、`models/item/template_bed.json`、`models/block/bed.json` 删除 | 删（无消费者） | `EntitySheetUpgrades.removeDeadBedModel` | **已实现**：扫描全包 JSON 引用，无引用才删除并告警 |
| `atlases/beds.json` 删除 | 删 | `removeRemovedAtlas`（86.1 分支） | **已实现**（86.1） |
| `sulfur_spike` 新方块、7 张贴图美术更新、语言文件 | 增 / 改 | 无 | **不迁**（红线 12） |

## 5. 结论与完善方案

### 5.1 已完善

- 86.0 的贴图切片：把 16 张实体床单按面拆成方块贴图，目标已存在时不覆盖。
- 86.0 的失效资源清理：含 `minecraft:bed` 类型的物品模型、旧结构的床方块状态、无引用的床模型都删除并告警；
  已是新结构（`facing × part` 变体、普通 `model` 叶子）的覆盖保留。
- 86.1 的 `atlases/beds.json` 删除。
- 单测 `ModernFormat86UpgradeTest`：特殊类型删除、已适配保留、旧状态删除、新状态保留、无引用模型删除、
  仍被引用模型保留，共 6 个用例。

### 5.2 保留的限制

- 共享床面：`bed_down`、`bed_head_north` 全色共享，只能从 `black.png` 切出；其他颜色若在原版里本就相同，
  无等价位置可映射。现有告警已说明。
- 贴图切片本身没有单测；分面 UV 表是手工推导的，若要更强的保证可以再加逐像素用例。
- 旧 `textures/entity/bed/<color>.png` 不删除：86.0 时 `beds` 图集仍注册、旧图无消费者但也不会导致加载失败。

### 5.3 不建议做的事

- 不为 86.1 的图集删除提前到 86.0 处理（红线 14）。
- 不把旧特殊模型/旧方块状态猜测着拆成 head/foot 变体（红线 12：不猜测）。
- 不补齐 `sulfur_spike` 或 7 张美术更新（红线 12）。
- 不删除旧 `textures/entity/bed/<color>.png`：86.0 时 `beds` 图集仍注册、旧图无消费者但也不会导致加载失败，
  删除与否属于策略选择，留给 86.1 的图集删除节点一并考虑。
