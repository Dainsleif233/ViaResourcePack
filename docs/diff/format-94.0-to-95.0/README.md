# 格式 94.0 → 95.0（26.3-snapshot-6 → 26.3-snapshot-7）

> **证据基准**
> - 源码补丁：`refer/diff/94.0-95.0.patch`，2026 行、50 个文件（48 改 + 1 增 + 1 删）、139 个 hunk、+410/−334；全部位于 `net/minecraft/client/**`，不含任何 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR：26.3-snapshot-6（sha1 `29d988294f7cefb55e0f8e089462c41de0b5e957`，40,837,309 字节）与 26.3-snapshot-7（sha1 `16169fc68cc553b82f495bb2896bde6170aa51a7`，41,010,320 字节），均与官方 version manifest 一致；两者 `version.json` 的 `pack_version` 分别为 `94.0`（data `113.0`）与 `95.0`（data `115.0`），版本锚定不是推断。
> - `assets/` 全量差分（11398 → 11593 个文件）：新增 197、删除 2、内容变化 22。
> - 官方变更说明：`docs/research/resource-pack-versions/05.md:706`（94.0）与 `:734`（95.0）。

## 核心结论

1. **物品着色源少了一项**：`ItemTintSources` 删掉 `minecraft:map_color`（补丁 :238，`MapColor.java` 整个删除）。带该条目的 `items/*.json` 会因未知 tint 类型整份解码失败，该物品连默认模型都拿不到。
2. **OIT 着色器的 ABI 被重写**：`RenderPipelines` 把注入的宏改名为 `OIT_WAVELET_RANK` / `OIT_COEFF_COUNT` / `OIT_COEFF_ATTACHMENT_COUNT`（补丁 :1404-1409）；`shaders/include/oit*.glsl` 的内部算法同时从小波累积改为深度分箱，`oit_composite.fsh` 的 `sampleTransmittance` 第三参数从 `0` 改为 `1.0`。包内旧覆写要么引用已不存在的宏而编译失败，要么语义静默错误。
3. **地图物品的 markings 层退役**：删 `textures/item/filled_map_markings.png`，`models/item/filled_map.json` 去掉 `layer1`，`items/filled_map.json` 去掉两条 tints；同时新增 16 套按结构的地图物品模型与贴图（`items/<structure>_map.json`、`models/item/<structure>_map.json`、`textures/item/<structure>_map.png`）。
4. **其余都是新增、美术与文案**：16 色混凝土台阶/楼梯（blockstates 32、items 32、block 模型 80）、语言 +91 键/4 个值调整、11 张同尺寸贴图重绘、`items/straw_bed.json` 两个 translation 数值微调、`textures/block/straw_bed_head.json` 这个从未被当作纹理加载的模型 JSON 被清理。
5. **当前实现已覆盖三条**：95.0 分支现在调用 `replaceLegacyMapTints`（tint 原位替换，保留下标）、`Shader95Upgrades.apply`（删除旧 OIT 覆写）与 `removeDeadMapMarkings`（清理 markings 贴图与悬空层）。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `94.0` → `95.0`（26.3-snapshot-6 → 26.3-snapshot-7） |
| 资源 / 数据格式 | resource 94.0 → 95.0；data 113.0 → 115.0 |
| 补丁规模 | 50 文件 / 139 hunk / +410−334 |
| 文件分组 | renderer 21、gui 9、model 6、resources 3、根 2、color/item 2、data/models 2、multiplayer 2、player 2、input 1 |
| 唯一新增 | `resources/language/EmptyTranslationsException.java` |
| 唯一删除 | `color/item/MapColor.java` |

`assets/` 差分的分类计数：

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `blockstates/**` | 32 | 0 | 0 |
| `items/**` | 48 | 0 | 2 |
| `models/block/**` | 80 | 0 | 0 |
| `models/item/**` | 16 | 0 | 1 |
| `textures/item/**` | 16 | 1 | 2 |
| `textures/map/decorations/**` | 5 | 0 | 3 |
| `textures/particle/**` | 0 | 0 | 6 |
| `textures/block/**` | 0 | 1 | 0 |
| `lang/**` | 0 | 0 | 2 |
| `shaders/**` | 0 | 0 | 6 |

新增的 197 个资产全部是新内容：混凝土台阶/楼梯的 blockstates、items 与 block 模型，16 套结构地图的 items、item 模型与贴图，以及 5 张地图装饰贴图。删除的 2 个是 `textures/block/straw_bed_head.json`（一个放错目录、从来不会被加载的模型 JSON）与 `textures/item/filled_map_markings.png`。

## 2. 变更分类与红线判定

以下判定针对原版命名空间，规则来自 AGENTS.md 红线 12–15。

| 资产 / 契约变化 | 类别 | 判定 |
|------------------|------|------|
| `ItemTintSources` 删除 `minecraft:map_color` | 改（枚举删除） | **必须迁移**：未知 tint 类型会让整份物品定义解码失败，不能保留 |
| OIT 宏改名、`oit*.glsl` 算法重写、`oit_composite.fsh` 参数语义变化 | 改（着色器 ABI） | **必须处置**：旧覆写引用未定义宏会编译失败，语义也已变化；无法等价改写就删除旧覆写让原版接管 |
| `filled_map_markings.png` 删除、`models/item/filled_map.json` 去 `layer1`、`items/filled_map.json` 清空 tints | 删 / 改 | 包内 markings 贴图失去消费者则删除；包内模型仍引用它却没自带贴图则去掉该层 |
| 16 套结构地图、混凝土台阶/楼梯、地图装饰贴图 | 增 | 红线 12：不补齐，交由原版默认资源 |
| `lang/en_us.json` +91 键、4 个值调整；`lang/deprecated.json` | 增 / 改 | 不处理：没有键被删除，旧包覆写仍然生效 |
| 11 张同尺寸贴图重绘（`filled_map`、`map`、3 张地图装饰、6 张间歇泉粒子） | 改（美术） | 不迁移：路径与尺寸都没变，覆写仍是完整有效文件 |
| `items/straw_bed.json` 两个 translation 数值微调 | 改（内容数值） | 不迁移：不是字段、路径或 Schema 的定义变化，作者的覆写仍然合法 |
| `textures/block/straw_bed_head.json` 删除 | 删 | 不处理：它位于 `textures/` 下，从来不会被当作模型或纹理加载 |
| `ClientLanguage` 逐命名空间抛 `EmptyTranslationsException` | 加载器回归 | 无法可靠迁移：取决于玩家当前语言，96.0 已修复；只记录 |

## 3. 当前实现

### 3.1 map_color tint（`ModernPackUpgrades.replaceLegacyMapTints`，已实现）

- 入口：`ModernPackUpgrades.java` 的 95.0 分支调用 `replaceLegacyMapTints`。
- 行为：遍历所有命名空间 `items/*.json`，沿 `model` / `condition` / `select` / `range_dispatch` / `composite` 子节点找到 `type: minecraft:model` 的节点，把 `tints` 里 `type: minecraft:map_color` 的条目**原位**替换为 `{"type":"minecraft:constant","value":-1}` 并告警，其余条目下标不变。
- 为什么是替换而不是删除：`tints` 按位置对应 `tintindex`（`docs/research/resource-pack-versions/03.md:168`：「首项应用于 tintindex 0，其次为 1，以此类推」）。白色常量是乘法中性色，对被替换项与删除视觉等价，又不会让后面的 tint 前移。
- 测试：`ModernDeadResourceCleanupTest.replacesMapColorTintInPlaceSoLaterTintIndicesStayStableInFormat95`（断言 `[map_color, dye]` 迁移后 `dye` 仍在下标 1）。

### 3.2 OIT 着色器（`Shader95Upgrades`，已实现）

- 行为：删除包内 `assets/minecraft/shaders/include/{oit,oit_common,oit_sample,oit_depth_sample,oit_add_transmittance}.glsl` 与 `assets/minecraft/shaders/core/oit_composite.fsh` 的旧覆写并告警，让原版新实现接管；`oit_depth_bounds.glsl` 在 95.0 未变，保留。
- 为什么不机械改名：`oit_sample.glsl`、`oit_add_transmittance.glsl` 里的 `COEFF_COUNT` / `WAVELET_RANK` / `COEFF_ATTACHMENT_COUNT` 由 Java 注入，95.0 起只提供 `OIT_` 前缀的新名字，旧 include 里的标识符未定义 → 编译失败；同时 `addTransmittance` 的参数语义取反、`oit_sample` 第三参数从 absorbance 改为 transmittance、`oit_common` 新增深度分箱常量，改名也会算错。算法已换，等价改写不可行。
- 测试：`ModernDeadResourceCleanupTest.removesOitOverridesWhoseCoefficientAbiWasRewrittenInFormat95`。

### 3.3 filled_map markings（`ModernPackUpgrades.removeDeadMapMarkings`，已实现）

- 行为：包内覆写了 `textures/item/filled_map_markings.png` 且没有任何包内 JSON 引用它 → 删除贴图与伴随 `.mcmeta` 并告警；包内 `models/item/filled_map.json` 的 `textures` 仍指向该贴图、而包没有自带贴图 → 去掉该条目并告警。包同时自带模型与该贴图时不覆盖作者内容。
- 引用判定是保守的：任意 `assets/**/*.json` 文本里出现 `filled_map_markings` 就视为仍被引用，读不了也当作被引用。
- 测试：`ModernDeadResourceCleanupTest.cleansFilledMapMarkingsAfterTheLayerRetiresInFormat95`（无引用删除 / 悬空层移除 / 作者自带两者保留）。

## 4. 方案与落地

1. **tint 下标**：已按「原位替换为白色常量」实现；没有改用条目的 `default`（只影响被替换项自身，且多数包未声明）。
2. **OIT 覆写**：已按第 3.2 节删除六个文件并告警。
3. **filled_map markings**：已按第 3.3 节实现。
4. **文档**：本文档、`docs/diff/README.md` 索引与 `docs/research/migration-gaps.md` 的 95 行同步。
5. **不做语言加载器回归**：95.0 的逐命名空间抛错已在 96.0 改回「只要有一个命名空间有译文即可」；停在 95.0 的客户端无法预知玩家语言，补空语言文件属于投机新增。

## 5. 结论

95.0 对资源包真正有约束力的变化只有三处：`map_color` tint 源删除、OIT 着色器 ABI 重写、filled_map markings 层退役。三条现在都已迁移：tint 原位换成中性常量保住了 `tintindex`，旧 OIT 覆写被删除交给原版，markings 的贴图与悬空层按引用关系清理。其余新增、美术与文案按红线 12 不处理。
