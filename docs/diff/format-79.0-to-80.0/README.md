# Format 79 → 80 源码级变更分析（26.1-snapshot-5 → 26.1-snapshot-6）

**结论先行**：`refer/diff/79.0-80.0.patch` 改了 99 个客户端 Java 文件（17 个新增），但资源侧只有一个主题：**着色器程序重组**。官方删除了 3 套 `core` 程序（`rendertype_item_entity_translucent_cull`、`rendertype_entity_alpha`、`rendertype_entity_decal`），新增 `core/item`（物品渲染从 `core/entity` 拆出），并让 `core/entity` 用 `DISSOLVE` 宏接管前两套的效果；`core/block.vsh` 只是把本地复制的 `minecraft_sample_lightmap` 换成 `smooth_lighting.glsl` 的现成实现。其余全部是幼年生物模型/动画/纹理等新内容（红线 12 的「增」）与内部渲染重构。当前 `ModernPackUpgrades` 没有 80.0 分支，79→80 直通：**实现不完整**，有 6 个死阶段文件、1 个可挪的旧物品阶段对和 1 个 `DISSOLVE` 契约需要处理。

## 1. 版本与证据

- 版本映射：`79.0` = 26.1 Snapshot 5（2026-01-27），`80.0` = 26.1 Snapshot 6（2026-02-03），见 [resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 `### 79.0` / `### 80.0` 小节。
- `version.json`：26.1 Snapshot 5 = `{resource 79.0, data 98.0}`，world 4770，protocol 1073742115；26.1 Snapshot 6 = `{resource 80.0, data 99.0}`，world 4774，protocol 1073742116。
- 客户端 JAR（sha1 与官方 version manifest 一致）：26.1 Snapshot 5 `4c938df4f6ce3138ab38b488f3add8693918a7a0`（37,474,887 B）；26.1 Snapshot 6 `c9028621e9dccd9b162d33b5188db8518299b792`（37,678,623 B）。
- 补丁 `refer/diff/79.0-80.0.patch`：7,531 行、99 个文件（82 改 + 17 增 + 0 删）、233 个 hunk、+3,962/−1,230，全部在 `net/minecraft/client/**`。`ReportEnvironment` 的版本串没有改动（补丁 :52 只是调用），边界由 JAR 内 `version.json` 确认。
- 全量 `assets/minecraft` 比对（逐条目 sha1）：10,401 → 10,415；新增 20、删除 6、变更 6。`shaders/` 文件数 94 → 90。

## 2. 补丁在改什么

| 分组 | 文件数 | 内容 |
| --- | --- | --- |
| `renderer` | 42 | 着色器程序重组（`RenderPipelines`、`RenderTypes`、`Sheets`、`RenderBuffers`、`ItemBlockRenderTypes`）；末影龙 `entityDecal`/`dragonExplosionAlpha` 改为 `entityCutoutDissolve`；大量 `entityCutoutNoCull` → `entityCutout` 访问器改名；幼年生物渲染器；GUI 物品动态图集 |
| `model` 与动画 | 33 | 幼年生物模型拆成 `Adult*`/`Baby*` 并新增 3 个动画定义（17 个新增文件里的 14 个）；`EntityModel`/`HumanoidModel`/`QuadrupedModel` 的默认 RenderType 改名 |
| `gui` | 13 | 新增 `DynamicAtlasAllocator`、`GuiItemAtlas`（GUI 物品渲染改为动态图集），`GuiRenderer` 接入 `endFrame`；世界选择/备份/修复界面 |
| 根 `client` 与 data | 7 | `ClientClockManager`、`Minecraft` 时钟；`EquipmentAssetProvider`（数据生成器） |
| `multiplayer` | 2 | `ClientLevel`/`ClientPacketListener` 时钟同步 |
| `server` | 2 | `IntegratedServer`/`IntegratedPlayerList` 时钟同步 |

新增的 17 个文件：`BabyArmadilloAnimation`、`CamelBabyAnimation`、`FoxBabyAnimation`、`DynamicAtlasAllocator`、`GuiItemAtlas`、`FileFixerProgressScreen`、`AdultArmadilloModel`、`BabyArmadilloModel`、`AdultBeeModel`、`BabyBeeModel`、`AdultCamelModel`、`BabyCamelModel`、`AdultFoxModel`、`BabyFoxModel`、`BabyGoatModel`、`BabyLlamaModel`、`BabyPolarBearModel`。

## 3. 资源层面的实际变化

### 3.1 着色器程序重组（唯一需要迁移的部分）

| 旧程序 | 新程序 | 阶段文件变化 |
| --- | --- | --- |
| `core/rendertype_item_entity_translucent_cull` | `core/item`（物品）+ `core/entity`（实体，`ENTITY_TRANSLUCENT_CULL`） | 删 `.vsh`/`.fsh`，增 `core/item.vsh`/`.fsh` |
| `core/rendertype_entity_alpha` | `core/entity` + `DISSOLVE` 宏 | 删 `.vsh`/`.fsh` |
| `core/rendertype_entity_decal` | `core/entity` + `DISSOLVE` 宏 | 删 `.vsh`/`.fsh` |

同时变更：`core/entity.fsh` 增加 `DISSOLVE` 分支（采样 `DissolveMaskSampler`），`core/block.vsh` 改为 `#moj_import <minecraft:smooth_lighting.glsl>` 并删掉本地复制的 `minecraft_sample_lightmap`。逐文件的 GLSL 证据、迁移判定与实现建议见 [shader-program-split.md](shader-program-split.md)。

### 3.2 纹理与装备资源

| 类别 | 数量 | 说明 |
| --- | --- | --- |
| 新增幼年实体纹理 | 17 | `armadillo_baby`、`polarbear_baby`、`bee_*_baby`（4）、`camel_baby`、`fox_*_baby`（4）、`goat_baby`、`llama_*_baby`（4）、`equipment/llama_body/trader_llama_baby` |
| 新增装备定义 | 1 | `equipment/trader_llama_baby.json` |
| 变更 | 3 | `chicken_{cold,temperate,warm}_baby.png` 美术微调（画布不变） |

全部属于红线 12 的「增」（新版本给幼年生物新增的内容）或纯美术变更，不补齐、不迁移。

### 3.3 语言

`lang/en_us.json`：7,822 → 7,845 键（+23 / −0 / ~0）。新增的全部是世界升级/备份相关文本（`selectWorld.*`、`upgradeWorld.*`）。按红线 12 不迁移；没有删除的键。

## 4. 分类与红线

- **A 必须迁移**：无（没有路径、字段或 Schema 变化）。
- **B 契约变化（可改可删）**：着色器程序重组。旧阶段文件在 80.0 已无程序入口，属「删」；`item_entity_translucent_cull` 的阶段对与 `core/item` 契约兼容，属「挪」；覆写 `entity.fsh` 的包缺少 `DISSOLVE` 分支，属「改」。
- **C 死文件**：6 个阶段文件（3 套程序 × `.vsh`/`.fsh`）。
- **增**：17 张幼年纹理、装备定义、23 个语言键、`core/item` 两个新阶段文件。
- **只考虑当前节点**（红线 14）：本节点只处理 79.0 → 80.0；`core/item` 在 81.0 之后的进一步拆分由后面的节点负责。

## 5. 子文档

- [shader-program-split.md](shader-program-split.md)：三个旧程序与新程序的对应关系、GLSL 逐文件对比、`DISSOLVE` 契约、每个旧文件的删/挪/改判定、实现建议与测试建议。

## 6. 当前实现对比

| 项 | 位置 | 现状 |
| --- | --- | --- |
| 格式节点声明 | `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22` | `80` 已在 `FORMATS` 中，可解析 |
| 迁移分派 | `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:92` | `case 80.0` → `Shader80Upgrades.apply` |
| 着色器升级类 | `core/src/main/java/top/syshub/viarp/convert/modern/Shader80Upgrades.java` | 已实现：删 6 个死阶段、挪物品阶段对、注入 `DISSOLVE` |
| 单元测试 | `core/src/test/java/top/syshub/viarp/convert/ModernFormat80UpgradeTest.java` | 9 个用例 |
| 缺口记录 | `docs/research/migration-gaps.md` | 80.0 行状态为「已实现」 |
| 差异文档 | `docs/diff/` | 本目录 |

### 6.1 结论

**已完整实现。** 79→80 的三类契约变化都有对应处理：无消费者阶段删除并说明后继契约、物品阶段迁移到 `core/item`、`entity.fsh` 的 `DISSOLVE` 分支在能精确匹配时注入。旧包覆写不会再静默失效。

## 7. 实现记录

### P0：`Shader80Upgrades`（已实现）

`case 80.0` 调用 `Shader80Upgrades.apply(workspace)`，三步：

1. **删**：`core/rendertype_entity_alpha.{vsh,fsh}`、`core/rendertype_entity_decal.{vsh,fsh}` 存在即删除并告警，点名后继 `core/entity` 的 `DISSOLVE` 契约。
2. **挪**：`core/rendertype_item_entity_translucent_cull.{vsh,fsh}` → `core/item.{vsh,fsh}`。目标已存在（作者提前适配）则删旧并告警；`.fsh` 单独存在时删掉唯一且未被使用的 `in vec2 texCoord1;` 声明后落位（`core/item.vsh` 不再输出它，保留会链接失败），若该变量在别处被使用则删旧并告警。
3. **改**：覆写的 `core/entity.fsh` 若不含 `DISSOLVE` 且精确包含 79.0 的 `PER_FACE_LIGHTING` 片段与唯一的 `uniform sampler2D Sampler0;`，替换为 `faceVertexColor` + `DISSOLVE` 块并补 `uniform sampler2D DissolveMaskSampler;`；已含 `DISSOLVE` 的视为已适配；无法精确匹配的告警保留。
4. **不动**：`core/block.vsh`。旧覆写自带 `minecraft_sample_lightmap` 定义，仍可独立编译；`smooth_lighting.glsl` 在 79.0 就已经被 `particle.vsh`/`terrain.vsh` 引用，新 import 不引入新的失败类别。

成功迁移保持安静（红线 15），只有删文件、目标冲突或无法匹配时才告警。

### P1：测试（已实现）

`ModernFormat80UpgradeTest` 9 个用例：6 个死阶段被删并告警；旧物品阶段对整体挪到 `core/item`；目标已存在时只删旧；`.fsh` 单独存在时删声明后落位；`.fsh` 使用 `texCoord1` 时删旧并告警；`entity.fsh` 旧片段被改写出新块且无告警；已改写的 `entity.fsh` 只告警；自定义命名空间不读不改；没有着色器覆写时保持安静。

### 验证

`JAVA_HOME=D:/Environments/Java/zulu25 ./gradlew test checkArchitecture validateAdapterMatrix` → BUILD SUCCESSFUL，73 个测试类 / 536 个用例 / 0 失败，`checkArchitecture` 153 个 class 文件 PASSED，8 个版本族矩阵全过。
