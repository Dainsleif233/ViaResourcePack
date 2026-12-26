# 格式 90.0 → 91.0（26.3-snapshot-2 → 26.3-snapshot-3）

> **证据基准**
> - 源码补丁：`refer/diff/90.0-91.0.patch`，3820 行、122 个文件、242 个 hunk、+922/−591；全部位于 `net/minecraft/client/`，不含 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR：26.3-snapshot-2（sha1 `647abf5c48ac9211f7fa26b137519880b36b20a8`，40,321,754 字节）与 26.3-snapshot-3（sha1 `50383a4ce84352142b77b10fff8122e3103db661`，40,572,975 字节）；两者 `version.json` 的 `pack_version.resource_major` 分别为 90 与 91（`resource_minor` 均 0），版本锚定不是推断。
> - `assets/` 全量差分（11326 → 11395 个文件）：新增 71、删除 2、内容变化 91。
> - 官方变更说明：`docs/research/resource-pack-versions/05.md:656-677`（91.0 段：哥特语、`shade_direction_override`、`end_of_frame` 后处理）。
> - 复核脚本与解包产物在 `build/viarp-91-evidence/`（gitignored）：`acquire.js`、`compare.js`、两个 JAR 的 `assets/` 解包目录。

## 核心结论

1. **唯一的模型 JSON 模式变化**：`elements[].shade`（boolean）被 `elements[].shade_direction_override`（方向名字符串）取代（`CuboidModelElement.java`，补丁 3628-3698）。JAR 中 80 个原版模型同步改写：75 个 `"shade": false` → `"shade_direction_override": "up"`、`mossy_carpet_side` 删掉显式的 `"shade": true`、`flowerbed_1..4` 另加了 `"north"`（美术微调，不是机械规则）。91.0 的 JAR 里已不存在任何 `shade` 字段。
2. **补丁的主体是内部 API 包移动**：`com.mojang.blaze3d.*` → `com.mojang.renderpearl.api.*`（约 100 个文件只是 import 更换），对资源包语义没有影响，见 [renderpearl-package-move.md](renderpearl-package-move.md)。
3. **后处理系统重构为「效果列表」**：`GameRenderer` 维护 requested/applied/failed 三张效果表，新增常驻的 `minecraft:end_of_frame` 效果；`ShaderManager` 对不存在的 post chain 从抛异常改为返回 `null` 并告警。`post_effect` JSON 的路径与 schema 未变，见 [post-effects-and-new-content.md](post-effects-and-new-content.md)。
4. **OIT depth bounds 的着色器契约在 91.0 就已经变了**：`BindGroupLayouts` 增加 `DepthBoundsSampler`、深度边界目标 `RG32_FLOAT` → `RGBA32_FLOAT`、`include/oit_depth_bounds.glsl` 输出 `vec2` → `vec4`、`core/oit_composite.fsh` 读 `.b` 写 `gl_FragDepth`。05.md 把 `oit_depth_bounds_cull.fsh` 记在 92.0，但 91.0 已经是这套机制的接线，见 [oit-depth-bounds-shaders.md](oit-depth-bounds-shaders.md)。
5. **新增内容按红线 12 一律不补齐**：cushion 实体（16 色实体贴图、`CushionModel` 64×64、物品与模型）、straw bed、`end_of_frame` 后处理、47 个新语言键。
6. **唯一的「既有资源消失」**是 `models/item/light.json` 与 `textures/item/light.png`：`items/light.json` 改成按 `level` 选择 `item/light_00..15`（这些模型 90.0 就已存在），旧的单贴图模型不再有消费者。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `90.0` → `91.0`（`26.3-snapshot-2` → `26.3-snapshot-3`） |
| 补丁规模 | 122 文件 / 242 hunk / +922−591 |
| 文件分组（按目录） | renderer 61、gui 32、resources 7、根 6、multiplayer 5、model 4、data 2、particle 2、player 1、server 1、sounds 1 |
| 根目录文件 | `ClientBootstrap`、`ClientClockManager`、`GraphicsPreset`、`Minecraft`、`PreferredGraphicsApi`、`Screenshot` |

`assets/` 差分的分类计数：

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `models/**` | 18 | 1 | 80 |
| `items/**` | 17 | 0 | 1 |
| `blockstates/**` | 1 | 0 | 0 |
| `textures/entity/**` | 16 | 0 | 0 |
| `textures/item/**` | 16 | 1 | 1 |
| `textures/block/**` | 3 | 0 | 2 |
| `textures/gui/**` | 0 | 0 | 2 |
| `lang/**` | 0 | 0 | 2 |
| `shaders/**` | 0 | 0 | 2 |
| `texts/**` | 0 | 0 | 1 |

## 2. 变更分类与红线判定

以下判定针对原版命名空间，规则来自 AGENTS.md 红线 12–15。

| 资产变化 | 类别 | 判定 |
|----------|------|------|
| cushion 实体/物品/模型/贴图（`textures/entity/cushion/<color>_cushion.png` 等）、straw bed、`end_of_frame` 后处理、47 个语言键 | 增 | 红线 12：不处理，交由原版默认资源 |
| `elements[].shade` → `shade_direction_override` | 改（Schema） | **必须迁移**：`shade: false` 的等价目标是 `shade_direction_override: "up"`，JAR 中 75 个模型就是原版自己这么改的 |
| `models/item/light.json`、`textures/item/light.png` 被删除，`items/light.json` 改指向 `item/light_00..15` | 改/删 | 红线 13「删」：包内旧覆写失去消费者；单贴图无法等价拆成 16 级，不能伪造 |
| `flowerbed_1..4` 加 `shade_direction_override: north` | 改（美术微调） | 不迁移：这是原版对具体模型的外观调校，不是字段语义的等价映射 |
| 5 张贴图内容变化（`poplar_door_top`、`sulfur_spike_up_tip_merge`、`tab_inventory`、`enchanting_table`、`poplar_hanging_sign`，尺寸均不变） | 改（美术） | 不迁移：覆写本身仍是完整有效文件 |
| `lang/en_us.json`：47 增、0 删、11 个值文案调整 | 增/改 | 不处理：没有键被删除 |
| `lang/deprecated.json`：`renamed` 的值从字符串变成对象 | 改 | 观察项：这是原版内部清单，不构成资源包契约 |
| `include/oit_depth_bounds.glsl`、`core/oit_composite.fsh` | 改（着色器契约） | 能精确改写就改，改不了就删并告警（红线 13「改」） |

## 3. 子文档索引

| 文档 | 内容 |
|------|------|
| [model-shade-field.md](model-shade-field.md) | `shade` → `shade_direction_override` 的字段语义、JAR 实证、当前实现与测试缺口 |
| [post-effects-and-new-content.md](post-effects-and-new-content.md) | 后处理系统重构、`end_of_frame`、cushion/straw bed/light 物品等新增内容 |
| [oit-depth-bounds-shaders.md](oit-depth-bounds-shaders.md) | OIT 深度边界管线的绑定布局、目标格式与两个着色器文件的精确变化 |
| [renderpearl-package-move.md](renderpearl-package-move.md) | `blaze3d` → `renderpearl` 包移动的范围与为何与资源包无关 |

## 4. 迁移实现对比与结论

### 4.1 现状核对

| 项 | 当前实现 | 位置 | 结论 |
|----|----------|------|------|
| `elements[].shade` → `shade_direction_override` | **已实现**：`false` → `"up"`、`true` 删字段、非法/冲突值告警保留 | `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:145-146`（`case 91`）→ `migrateElementShade`（`:384-415`），`isGeometry`（`:734-737`）覆盖所有命名空间的 `models/**/*.json` | 与 JAR 实证一致；**无单元测试** |
| `item/light` 无消费者清理 | **未实现** | — | 待定方案见 4.2 |
| OIT 深度边界着色器契约 | **未实现** | — | 待定方案见 4.2 |
| `end_of_frame` / 后处理列表 | 无需迁移 | — | JSON 路径与 schema 未变 |
| cushion / straw bed / 语言键 | 无需迁移（红线 12） | — | — |

### 4.2 完善方案

| 优先级 | 项 | 做法 |
|--------|----|------|
| P0 | `migrateElementShade` 的单测 | 新增 `ModernFormat91UpgradeTest`：`shade:false` → `up`、`shade:true` 删除、`shade:false` + 已有 `up` 不告警、`shade:false` + `north` 告警保留、非 boolean 告警、无 `elements` 的模型不动、自定义命名空间同样迁移 |
| P1 | `models/item/light.json` 与 `textures/item/light.png` | 仅当包内没有其它模型或物品定义引用它们时删除（含 `.png.mcmeta`）；仍被引用则保留。删除时给出原因告警，避免作者误以为自定义还在生效 |
| P2 | OIT 深度边界着色器 | `Shader91Upgrades`：`oit_depth_bounds.glsl` 的 `out vec2 fragColor` + `vec2(-depth, depth)` 精确改写为 `vec4(..., deviceDepth, 0.0)`；`oit_composite.fsh` 缺 `DepthBoundsSampler` 时补 uniform 与 `gl_FragDepth` 写回。无法精确识别时按红线 13 删除并告警，交由原版默认着色器 |

### 4.3 证据说明

- 字段语义与 JAR 实证都来自 26.3-snapshot-2/3 客户端 JAR 的 `assets/` 全量差分，脚本在 `build/viarp-91-evidence/`；补丁本身不含资产，不能单独证明资产变化。
- `shade_direction_override` 的六个合法方向由 `Direction.byName` 决定，JAR 中 91.0 只出现了 `up` 与 `north`。

## 5. 观察项

- 05.md 的 91.0 条目没有提到 light 物品的模型变更与 OIT 着色器契约变化；这两点是从 JAR 差分补出来的。
- 91.0 的 OIT 接线与 92.0 的 `oit_depth_bounds_cull.fsh` 是连续演进：做 92.0 时不要把 91.0 已经落地的部分再算一遍。
- 客户端 JAR 里只有 `en_us.json` 与 `deprecated.json` 两个语言文件，哥特语等其它语言由 assets index 提供，无法从客户端 JAR 复核。
- 大量美术与内部改动混在同一个补丁里，靠字符串字面量多重集差分才没有漏掉 `shade` 与 cushion 贴图这两处。
