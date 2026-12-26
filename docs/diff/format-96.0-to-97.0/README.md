# 格式 96.0 → 97.0（26.3-snapshot-8 → 26.3-snapshot-10）

> **证据基准**
> - 源码补丁：`refer/diff/96.0-97.0.patch`，4882 行、112 个文件（108 改 + 3 增 + 1 删）、223 个 hunk、+1442/−1211；全部位于 `net/minecraft/client/**`，不含任何 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR（官方 version manifest，sha1 已核对）：26.3-snapshot-8 `dd75cb26bf71099ae196080606dbaaf6eb77d59a`（41,115,757 字节）、26.3-snapshot-9 `4815359f45cf77c9042296d98acb22a95df6a58a`（41,156,766 字节）、26.3-snapshot-10 `b36eac90fae6cce3c83c5cb42e11d3ea8cd04f19`（41,340,550 字节）。三者 `version.json` 的 `pack_version`：snapshot-8 = resource 96.0 / data 116.0，snapshot-9 = resource 96.0 / data 117.0，snapshot-10 = resource 97.0 / data 118.0；版本锚定不是推断。
> - `assets/` 全量差分（逐条目 sha1）：snapshot-8 → snapshot-9 只有 6 个文件内容变化；snapshot-9 → snapshot-10 新增 21、删除 12、内容变化 8；96.0 → 97.0 合计 11594 → 11603 个文件（新增 21、删除 12、内容变化 12）。
> - 官方变更说明：`docs/research/resource-pack-versions/05.md:758`（97.0，只提到主菜单全景图）。

## 核心结论

1. **97.0 唯一的资源包契约变化是 5 组探宝地图物品改名**：`ocean_explorer_map` → `ocean_monument_map`、`woodland_explorer_map` → `woodland_mansion_map`、`trial_explorer_map` → `buried_trial_chambers_map`、`jungle_explorer_map` → `jungle_pyramid_map`、`swamp_explorer_map` → `swamp_hut_map`。每组的 items 入口、item 模型、贴图与语言键一起挪动；其中 `jungle_temple_map` → `jungle_pyramid_map`、`trial_chamber_map` → `buried_trial_chambers_map` 两组贴图也改了名，另外三组沿用既有贴图。
2. **新增内容不迁移**：9 个 Realms 界面文件（`gui/realms/{friends,minigames,private_server}.png`、`gui/sprites/widget/realms_button{,_disabled,_highlighted}.png` 及 3 个 `.mcmeta`）。
3. **其余资产变化是美术、文案与模型 display 数值**：`lang/en_us.json` 整体 +157 键 / 0 删 / 21 改值；`lang/deprecated.json` 的 removed/renamed 映射更新；`straw_bed_{head,foot}.json` 与 3 个 shelf 模型的 display 位移；`clouds.vsh` 只是把顶点常量表换成 packed 位运算（接口不变）。
4. **当前实现已覆盖 5 组地图改名**：`ModernPackUpgrades` 的 97.0 分支调用 `migrateExplorerMaps(workspace, MAP_RENAMES_97)`，5 组全部登记；单测 `ModernFormat97UpgradeTest` 覆盖完整改名、同贴图组、目标冲突与无地图资源四种情况。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `96.0` → `97.0`（26.3-snapshot-8 → 26.3-snapshot-10） |
| 资源 / 数据格式 | resource 96.0 → 97.0；data 116.0 → 118.0（snapshot-9 是 resource 96.0 / data 117.0 的中间态） |
| 补丁规模 | 112 文件 / 223 hunk / +1442−1211 |
| 文件分组 | renderer 79、gui 14、model 7、resources 4、multiplayer 3、根 1（`Minecraft`）、sounds 1、server 1、particle 1、data 1 |
| 新增 | `gui/components/RealmsButton.java`、`renderer/DynamicGpuDataStorageMapped.java`、`renderer/DynamicGpuDataStorageNonMapped.java` |
| 删除 | `gui/font/providers/FreeTypeButNotCrashing.java`（TrueType 提供器的内部 FFM 包装，被 `FreeType.FT_New_Memory_Face` 取代，不是字体 JSON 的提供器类型） |

JAR 条目数 32659 → 32791（assets 11594 → 11603、data 9846 → 9875、class/other 11219 → 11313）。

`assets/` 差分分类（snapshot-9 → snapshot-10，即 97.0 自身的变化）：

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `items/**` | 5 | 5 | 0 |
| `models/item/**` | 5 | 5 | 0 |
| `textures/item/**` | 2 | 2 | 0 |
| `textures/gui/realms/**` | 3 | 0 | 0 |
| `textures/gui/sprites/widget/**` | 3（+3 `.mcmeta`） | 0 | 0 |
| `models/block/**` | 0 | 0 | 2 |
| `shaders/core/clouds.vsh` | 0 | 0 | 1 |
| `textures/entity/equipment/llama_body/black.png` | 0 | 0 | 1 |
| `textures/gui/hanging_signs/poplar.png` | 0 | 0 | 1 |
| `textures/gui/sprites/icon/trial_available.png` | 0 | 0 | 1 |
| `lang/**` | 0 | 0 | 2 |

snapshot-8 → snapshot-9 的 6 个内容变化文件（`lang/en_us.json`、`lang/deprecated.json`、`models/block/shelf_mushroom_stage{0,1}.json`、`models/block/template_shelf_inventory.json`、`textures/block/poplar_hanging_sign.png`）已在 [format-95.0-to-96.0](../format-95.0-to-96.0/README.md) 记录；本文按 96.0 → 97.0 整个节点汇总。

## 2. 地图物品改名

| 旧物品 ID | 新物品 ID | 模型 | 贴图 | 贴图改名 |
|-----------|-----------|------|------|----------|
| `ocean_explorer_map` | `ocean_monument_map` | `item/ocean_explorer_map` → `item/ocean_monument_map` | `item/ocean_monument_map`（不变） | 否 |
| `woodland_explorer_map` | `woodland_mansion_map` | `item/woodland_explorer_map` → `item/woodland_mansion_map` | `item/woodland_mansion_map`（不变） | 否 |
| `trial_explorer_map` | `buried_trial_chambers_map` | `item/trial_explorer_map` → `item/buried_trial_chambers_map` | `item/trial_chamber_map` → `item/buried_trial_chambers_map` | 是 |
| `jungle_explorer_map` | `jungle_pyramid_map` | `item/jungle_explorer_map` → `item/jungle_pyramid_map` | `item/jungle_temple_map` → `item/jungle_pyramid_map` | 是 |
| `swamp_explorer_map` | `swamp_hut_map` | `item/swamp_explorer_map` → `item/swamp_hut_map` | `item/swamp_hut_map`（不变） | 否 |

旧包可能覆写的四类文件：`items/<旧>.json`（模型入口）、`models/item/<旧>.json`（`item/generated` + `layer0`）、`textures/item/<旧贴图>.png`（含 `.mcmeta`）、语言键 `item.minecraft.<旧>`。新物品 ID 在 97.0 才有消费者，旧 ID 已从物品注册表删除。

语言键的去向不同：`item.minecraft.<旧>` 与 `filled_map.explorer_*` 都进了 `deprecated.json` 的 `removed`（无替代键），`deprecated` 层不会把它们重定向到新键；而 `gamerule.doDaylightCycle` 这类在 `renamed` 里，由原版自动重定向。所以 `item.minecraft.*` 需要迁移复制，`filled_map.*` 没有目标键可复制。`en_us.json` 里旧键文本仍保留，但已无消费者。

## 3. 其余资产变化的迁移判定

- **Realms 界面新增（增）**：不处理（红线 12）。旧包没有这些 sprite，原版默认资源兜底。
- **美术变化（改）**：`llama_body/black.png`、`hanging_signs/poplar.png`、`gui/sprites/icon/trial_available.png`（尺寸不变）与 snapshot-9 的 `poplar_hanging_sign.png`。路径与尺寸不变，旧覆写仍是完整有效文件，不迁移。
- **模型 display 数值（改）**：`straw_bed_{head,foot}.json` 的 ground 位移 `-2` → `-3`，`shelf_mushroom_stage{0,1}.json` 与 `template_shelf_inventory.json`（新增 ground 条目）同理。不是字段、路径或 Schema 的定义变化，包覆写的是作者自己的 display，不迁移。
- **语言文件（增 / 改）**：`en_us.json` +157 键、0 删、21 改值；`deprecated.json` 的 `removed`（423 键）与 `renamed`（148 键）由 `DeprecatedTranslationsInfo` 读取，旧键的兼容由原版承担。不迁移。
- **`shaders/core/clouds.vsh`（改，内部实现）**：删掉 `vertices` 常量表（保留为注释），换成 `packedX/packedY/packedZ` 位掩码与 `vertex(int)` 函数；uniform、输入属性、输出与雾距离计算都没变。包内的旧覆写是自包含文件，仍能编译且几何等价，不迁移。

## 4. 红线判定汇总

| 资产 / 契约变化 | 类别 | 判定 |
|------------------|------|------|
| 5 组地图物品改名（items 入口 + 模型 + 贴图 + 语言键） | 挪 | **已迁移**（`migrateExplorerMaps`）：旧路径复制到新路径、模型/物品引用与语言键同步；目标已存在时保留源并告警 |
| Realms GUI 9 个文件 | 增 | 不处理（红线 12） |
| 4 张美术贴图 | 改（美术） | 不迁移：路径与尺寸不变 |
| straw bed / shelf 模型 display | 改（数值） | 不迁移：不是定义变化 |
| `en_us.json` / `deprecated.json` | 增 / 改（文案） | 不迁移：原版按键合并，旧键兼容由 deprecated 层处理 |
| `clouds.vsh` 顶点表重构 | 改（内部实现） | 不迁移：着色器接口不变 |
| 数据包（data 116 → 118，密度函数/材质规则重构） | 数据侧 | 不在本模组范围：只转换资源包 |

## 5. 当前实现分析与完善方案

### 5.1 现状核对

| 变化 | 当前实现 | 位置 | 状态 |
|------|----------|------|------|
| 5 组地图改名 | `migrateExplorerMaps(workspace, MAP_RENAMES_97)` | `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:38-44`（表）、`:166-167`（`major == 97 && minor == 0` 分支）、`:477`（方法） | 已实现；单测 `ModernFormat97UpgradeTest` |
| `clouds.vsh` | 无 | — | 无需动作 |
| Realms GUI / 美术 / 模型 display | 无 | — | 按红线 12 不处理 |
| `textures/item/<旧>.png` 冲突 | `AliasFiles` 告警并保留源 | `ModernPackUpgrades.java:927-970` | 已覆盖 |
| 97.1 的 `core/blit_depth.fsh` | 无 | — | 下一节点；红线 14 不做超前适配 |

`migrateExplorerMaps` 的行为：`AliasFiles` 复制（不是移动）旧文件到新路径；贴图改名只有在目标未被占用时才登记 sprite 别名，随后 `rewriteModelReferences` 改写所有模型 `textures`/`elements.faces.texture` 与物品定义的 `model`/`base` 引用；模型改名只要没有冲突就登记（即使包里没有旧模型文件），因此只覆写 `items/<旧>.json` 的包也会把模型 id 改到新路径；`lang` 只在目标键不存在时复制 `item.minecraft.*`。

### 5.2 完善方案

**P1（已落地）：地图改名单测 `ModernFormat97UpgradeTest`**

1. 完整改名（`jungle_explorer_map` → `jungle_pyramid_map`）：`items/<旧>.json` + `models/item/<旧>.json`（`layer0` 指向旧贴图）+ `textures/item/<旧贴图>.png` 与 `.mcmeta` + `lang/en_us.json` 的 `item.minecraft.<旧>` → 断言新路径全部存在、`layer0` 已改写为新贴图、语言键已复制。
2. 同贴图组（`ocean_explorer_map`）：只迁移 items 入口与模型，贴图不动，模型引用改到新模型。
3. 冲突组：目标模型已存在时保留源文件、告警、目标内容不变。
4. 无地图资源时不产生任何改动。

**P2：文档与索引**

- 本文档、`docs/diff/README.md` 的 `96.0 → 97.0` 索引行、`docs/research/migration-gaps.md` 的 97 行。

### 5.3 证据前置

- 改名表来自双端 JAR 的 `items/*_map.json`、`models/item/*_map.json` 与贴图增删（snapshot-9 → snapshot-10 逐条目 sha1），不是从物品 ID 推测。
- 语言键去向来自 97.0 的 `lang/deprecated.json`（`removed` 是列表、`renamed` 是映射）与 `net/minecraft/locale/DeprecatedTranslationsInfo.class` 读取 `/assets/minecraft/lang/deprecated.json` 的证据。

## 6. 观察项

1. **地图改名是复制而不是移动**：`AliasFiles` 保留旧路径。97.0 之后旧 ID 在原版无消费者，按红线 13 本可删除；但自定义命名空间里可能有未被 `rewriteModelReferences` 识别的引用，删除会破坏它们。96.0 与 97.0 共用该行为，建议保持现状。
2. **`filled_map.*` 不迁移**：旧键在 `deprecated.json` 的 `removed` 里，没有新键可对应，原版也不再读取。
3. **官方说明与资产证据不一致**：05.md 的 97.0 条目只提到主菜单全景图，但双端 JAR 的 panorama 资产逐字节相同；这条说明对资源包没有可迁移的内容。
4. **snapshot-9 属于 96.0 格式**：它的 6 个资产变化已在 95→96 文档记录，本文只在汇总表中带过。
5. **97.1 是下一个节点**：`core/blit_depth.fsh` 等变化留给 97.1 节点，本文不做任何超前适配。
