# Format 81.0 → 81.1 源码级变更分析（26.1-snapshot-7 → 26.1-snapshot-8）

> 本节点基于 `refer/diff/81.0-81.1.patch`：3012 行、59 个文件（49 个修改 + 10 个新增）、163 个 hunk、+1029/−439，全部位于 `net/minecraft/client/`。补丁里没有 `ReportEnvironment` 版本串锚点，边界由两个客户端 JAR 的 `version.json` 确定：81.0 → 81.1。差分在 `build/stage/vrp81-1/` 下完成（`c_26.1-snapshot-7.jar` 与 `c_26.1-snapshot-8.jar`），资产比对见 [1.1](#11-快照与资产差分)。

## 核心结论

1. **81.1 是纯格式号节点**：官方更新日志写明「此版本仅提升格式号，26.1-snapshot-8 的官方变更列表中没有与资源包内容相关的条目」（[05.md:388-392](../../research/resource-pack-versions/05.md)）。补丁里没有任何 Codec、元数据段或资源加载器字段变化。
2. 资产差分 10,447 → 10,461 条目：新增 14、删除 0、变更 5，全部在 `assets/minecraft`。新增的全部是新内容（幼年实体纹理与 IME 预编辑 GUI sprite），按红线 12 不处理。
3. 变更的 5 个文件——两个盾牌物品模型的显示位移、马纹身纹理重绘、两份语言文件——都不改变资源包的读取方式。
4. **当前实现无需改动**：`ModernPackUpgrades` 没有 81/81.1 分支，`PackFormatHistory` 已含 `81 81.1`，路由直通即完整（见 §4）。

## 1 版本跃迁与文件分组

### 1.1 快照与资产差分

| 版本 | 格式 | 世界版本 | 协议 | 构建时间 | 客户端 JAR SHA-1 |
| --- | --- | --- | --- | --- | --- |
| 26.1-snapshot-7 | resource 81.0 / data 99.1 | 4775 | 1073742117 | 2026-02-11T09:24:14Z | `ada715d3943e7584f04aca8ec44f5d3cd767353a` |
| 26.1-snapshot-8 | resource 81.1 / data 99.2 | 4776 | 1073742118 | 2026-02-17T12:41:00Z | `e38aa7f30ef77d8614558108a607aac2a6a3dcd0` |
| 26.1-snapshot-9 | resource 81.1 / data 99.2 | 4777 | 1073742119 | 2026-02-18T10:12:05Z | `bc5376c13da8f70abbdf05f232dfa9eb80d4f0cb` |

81.1 从 26.1-snapshot-8 起生效，26.1-snapshot-9 仍是 81.1，所以 81.0 → 81.1 的边界取 snapshot-7 → snapshot-8。

`assets/` 逐条目 SHA-1 比对（10,447 → 10,461 条目）：

- 新增 14：`textures/entity/hoglin/hoglin_baby.png`、`hoglin/zoglin_baby.png`、7 张 `textures/entity/panda/*_panda_baby.png`（含 `panda_baby.png`）、`textures/entity/sniffer/snifflet.png`、`textures/entity/strider/strider_baby.png`、`strider_cold_baby.png`、`textures/gui/sprites/widget/preedit.png` 与其 `.mcmeta`。
- 删除 0。
- 变更 5：`lang/en_us.json`、`lang/deprecated.json`、`models/item/shield.json`、`models/item/shield_blocking.json`、`textures/entity/horse/horse_markings_blackdots.png`。
- 其他命名空间（`realms`、`high_contrast` 等）0 处变化。

### 1.2 补丁文件分组（59 个）

| 目录 / 族 | 文件数 | 代表 |
| --- | --- | --- |
| `gui/` | 21 | IME 预编辑 overlay、TextCursorUtils、EditBox/MultiLineEditBox、聊天与告示牌界面、调试内存条目 |
| `model/` | 12 | 幼年模型拆分（熊猫、hoglin、炽足兽、嗅探兽、狐狸）与 LayerDefinitions/ModelLayers |
| `renderer/` | 13 | 实体渲染器（幼年纹理选择）、EntityRenderer 名牌显示、GameRenderer、SectionRenderDispatcher |
| 根 `client/` | 5 | Minecraft、Options、Camera、DeltaTracker、KeyboardHandler |
| `sounds/` | 2 | SoundEngine、DeviceTracker（新增） |
| `input/` | 2 | PreeditEvent（新增）、CharacterEvent |
| 其他 | 4 | BlockModelGenerators、ClientAvatarEntity、AbstractClientPlayer、GameNarrator |

## 2 变更分类与红线 12–15 判定

### 2.1 A 类：资源包读取格式 / Schema 变化

无。全补丁 0 处 `fieldOf`/`Codec` 字段变化，模型、图集、字体、blockstate、item、声音、着色器与 `.mcmeta` 的 JSON 结构都没有改动。

### 2.2 B 类：原版素材变化（不迁移）

- `models/item/shield.json`、`shield_blocking.json`：只改 `firstperson_righthand.display.translation` 的 y（2 → 1.75、5 → 3.25），字段与结构不变。
- `textures/entity/horse/horse_markings_blackdots.png`：64×64 不变，内容重绘（1472 B → 386 B，大片像素改为透明）。旧包对它的覆写仍按原 UV 采样。
- `lang/en_us.json`（7872 → 7878 键：+6 键、无删除、无改值）与 `lang/deprecated.json`（removed 数组 +2 项）。语言键是原版内容，旧包的 `zh_cn` 等语言文件不受影响。

### 2.3 C 类：新增内容（红线 12，不处理）

13 张幼年实体纹理与 `textures/gui/sprites/widget/preedit.png`（配套 `.mcmeta` 是 `gui.scaling` 的 nine_slice：200×20、border 1）。旧包不可能引用这些 81.0 中不存在的资源。

### 2.4 D 类：Java 侧重构（与资源包无关）

IME 预编辑、帧计时拆分、声音设备跟踪、内存调试条目、MessageBox 替换 TinyFileDialogs、实体名牌下方分数显示等，见 [gui-input-and-refactors.md](gui-input-and-refactors.md)。

## 3 子文档索引

| 文档 | 内容 |
| --- | --- |
| [baby-entity-models.md](baby-entity-models.md) | 幼年熊猫/hoglin/炽足兽/嗅探兽/狐狸模型与纹理、ModelLayers/LayerDefinitions |
| [gui-input-and-refactors.md](gui-input-and-refactors.md) | IME 预编辑、文本光标工具、帧计时、声音设备、内存调试与其他重构 |

## 4 迁移实现对比与完善方案

| 迁移点 | 81.1 的变化 | 当前实现 | 结论 |
| --- | --- | --- | --- |
| `pack.mcmeta` | 无 | `PackMetadata` 已处理 `min_format`/`max_format` | 无需改动 |
| 纹理 `.mcmeta` | 无 | 71.0 的 mipmap 迁移已覆盖 | 无需改动 |
| 模型 / blockstate / item / 图集 / 字体 / 声音 / 着色器 | 无 | 各自节点 | 无需改动 |
| 幼年实体纹理 | 新增 13 张 | 不迁移（红线 12） | 保持 |
| 盾牌模型、马纹理、语言 | 原版素材微调 | 不迁移 | 保持 |

`ModernPackUpgrades.apply` 的分派（[ModernPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java)）在 80.0 之后直接进入 83.0，没有 81/81.1 分支；[PackFormatHistory.java](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java) 的发行节点串包含 `81 81.1`，所以 81.0 → 81.1 的升级会走路由但不做任何转换，这正是完整行为。

### 4.1 完善方案

无代码改动。81.1 没有资源包格式变化，直通即完整，也不需要新增测试。`docs/research/migration-gaps.md` 里的 81.0 行（图集纹理映射）属于 81.0 节点，与 81.1 无关。

### 4.2 边界情况

- 旧包声明 `pack_format: 81`（单整数 = 81.0）或多版本段，升级时会先被规范化到 81，再经过 81.1 节点；因为没有规则，产物不变。
- 81.1 才引入的 IME sprite 与幼年纹理属于新增内容，旧包没有引用，不处理。
- 26.1-snapshot-9 仍是 81.1，本节点的结论对整段 81.1 都成立。
