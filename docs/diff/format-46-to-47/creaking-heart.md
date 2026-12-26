# Creaking Heart：`active` → `creaking_heart_state`

## 1. 方块状态对照

46 `assets/minecraft/blockstates/creaking_heart.json`（6 变体）：

| active | axis | 模型 | 旋转 |
|---|---|---|---|
| false | x | `block/creaking_heart_horizontal` | `x:90, y:90` |
| false | y | `block/creaking_heart` | – |
| false | z | `block/creaking_heart_horizontal` | `x:90` |
| true | x | `block/creaking_heart_active_horizontal` | `x:90, y:90` |
| true | y | `block/creaking_heart_active` | – |
| true | z | `block/creaking_heart_active_horizontal` | `x:90` |

47 共 9 变体：`creaking_heart_state` ∈ {`uprooted`, `dormant`, `awake`} × axis ∈ {x, y, z}。`uprooted` 使用普通模型（与 46 `active=false` 相同的模型和旋转），`awake` 使用 `_awake`，`dormant` 使用 `_dormant`。

## 2. 模型与纹理对照

| 46 | 47 | 关系 |
|---|---|---|
| `models/block/creaking_heart.json` / `creaking_heart_horizontal.json` | 同名 | 字节相同 |
| `models/block/creaking_heart_active.json` / `creaking_heart_active_horizontal.json` | `creaking_heart_awake.json` / `creaking_heart_awake_horizontal.json` | 仅 `textures.side` / `textures.end` 的引用不同 |
| `textures/block/creaking_heart_active.png` | `textures/block/creaking_heart_awake.png` | sha1 相同 `f5d6834ade4a5bff5c383629a9e85ead27e79dde` |
| `textures/block/creaking_heart_top_active.png` | `textures/block/creaking_heart_top_awake.png` | sha1 相同 `5aa2cb4e7399e4c37fe64d1020a8ee1c1184c5c7` |
| `textures/block/creaking_heart.png` / `creaking_heart_top.png` | 同名 | 字节相同（`4a7721b2…` / `6856dcdc…`） |
| – | `creaking_heart_dormant(.json/_horizontal.json)`、`creaking_heart_dormant.png`、`creaking_heart_top_dormant.png` | 47 新增 |

## 3. 语义对应（数据生成器证据）

`refer/diff/46-47.patch` 中 `BlockModelGenerators.createCreakingHeart` 的改写是直接证据：

- 46：`PropertyDispatch.properties(BlockStateProperties.AXIS, CreakingHeartBlock.ACTIVE)`；`active=false` 选普通模型，`active=true` 选带 `_active` 后缀的模型。
- 47：`PropertyDispatch.properties(BlockStateProperties.AXIS, CreakingHeartBlock.STATE)`；`UPROOTED` 选普通模型，`DORMANT` 选 `_dormant`，`AWAKE` 选 `_awake`。
- 新助手 `createCreakingHeartModel(provider, block, suffix)` 把 `SIDE` 设为 `block + suffix`、`END` 设为 `block + "_top" + suffix`。

因此：

- `active=true ≡ awake`：模型结构、纹理内容都相同，只是 ID 改名。
- `active=false ≡ uprooted`：模型相同。
- `dormant` 是 46 的布尔态无法区分出的新状态：46 的 `active=false` 在语义上同时覆盖「休眠但附着」与「被拔起」，47 才把它们拆开。
## 4. 实现

[IntermediatePackUpgrades.java:198-202](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L198-L202) 的 `case 47` 调用 [migrateCreakingHeart](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L769-L789) 与 [expandPigTextureCanvas](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L976-L996)；Creaking Heart 的状态改写由 [rewriteCreakingHeartState](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L794-L845) 完成。

1. 建立改名表：纹理 `block/creaking_heart_active → block/creaking_heart_awake`、`block/creaking_heart_top_active → block/creaking_heart_top_awake`；模型 `creaking_heart_active(_horizontal) → creaking_heart_awake(_horizontal)`。
2. 纹理经 `planTexturePair`、模型经 `planFile` 加入移动表：目标已存在时按「挪」的规则删除旧文件并告警，否则移动；随后 `workspace.moveFiles(moves)`。
3. `rewriteModelReferences(workspace, 47, models, textures)` 扫描全部 `models/*.json`（不含 `models/equipment/`）与 `blockstates/*.json`，重写 `parent`、`textures` 槽位、`overrides[].model`、`elements[].faces[].texture` 以及方块状态里的 `model` 引用。
4. `rewriteCreakingHeartState` 只处理原版命名空间的 `blockstates/creaking_heart.json`：变体键 `active=true → creaking_heart_state=awake`，`active=false` 生成 `uprooted` 与 `dormant` 两个键；multipart 的 `when`（字符串、`OR` / `AND` 对象）递归改写，`active=false` 用 `OR(uprooted,dormant)` 保留语义；作者已写的三态键或条件不覆盖。

## 5. 分析与判定

- **改名与状态改写正确**：46 的 `_active` 纹理与 47 的 `_awake` 字节相同，模型只差引用；`active=true` 等价 `awake`，`active=false` 的两个新状态沿用旧模型。
- **`dormant` 不新建模型或纹理**：旧包在 `active=false` 时对休眠与拔起使用同一模型，迁移后保持一致；原版 `dormant` 资产属「增」，按红线 12 不补。
- **作者已提前适配时保新**：目标文件或变体键已存在时，旧文件 / 旧键被丢弃，作者版本保留（红线 13 的「挪」）。
- **`pig.png`**：2:1 的无动画画布补齐为正方形透明画布，原有像素与 UV 采样不变；带 `.mcmeta` 的动画贴图跳过。
- 单元测试：[IntermediateFormat47UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat47UpgradeTest.java)。

