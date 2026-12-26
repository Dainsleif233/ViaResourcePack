# 格式 100.1 → 100.2（26.4-snapshot-4 → 26.4-snapshot-5）

> **证据基准**
> - 源码补丁：`refer/diff/100.1-100.2.patch`，13,931 行、294 个文件（279 修改 + 13 新增 + 2 删除）、837 个 hunk、+3440/−2943；全部位于 `net/minecraft/client/`，不含 `assets/`，资源层变化只能从客户端 JAR 复核。
> - 客户端 JAR（官方 version manifest，sha1 已核对）：26.4-snapshot-4 `ac783fa45b137dd545c7ffb76bbd595ea85fda0a`（41,947,724 字节）、26.4-snapshot-5 `dabe2b9759859995565e7d01c4a96d05043718ee`（42,066,245 字节）。`version.json`：100.1 = resource 100.1 / data 124.0、world 5124、protocol 1073742166、build 2026-10-13T12:03:38Z；100.2 = resource 100.2 / data 125.0、world 5125、protocol 1073742167、build 2026-10-20T12:13:02Z。
> - `assets/` 全量差分（逐条目 sha1）：11671 → 11694 个文件，新增 25、删除 2、内容变化 15，全部在 `minecraft` 命名空间。
> - 官方变更说明：`docs/research/resource-pack-versions/06.md:54`（100.2 段，称「仅提升格式号」）。
> - 复核产物在 `build/stage/vrp100/`（gitignored）：`assets-diff.json`、`version.json`、两个 JAR 的解包目录 `x/f1001`、`x/f1002` 与下载/解包/差分脚本。

## 核心结论

1. **官方日志说「仅提升格式号」，但 JAR 差分里有三类资源包可见变化**：冰锥模型模板改名、`core/text` 着色器宏改名、`core/particle.vsh` 补 OIT guard。三者都只影响「旧包覆写了原版文件」的情形。
2. **冰锥模板改名**：`models/block/icicle.json` → `template_icicle.json`、`icicle_base.json` → `template_icicle_base.json`；10 个 `icicle_down_*` 模型的 `parent` 同步改写；`blockstates/icicle.json` 的 attached-up 变体由 `z: 180` 改为 `x: 180` 并给 down 变体加 `uvlock`。旧包若覆写了这两个模板或引用了旧 id，100.2 里会变成悬空 parent（模型加载失败）。
3. **文本着色器宏改名**：`core/text.vsh`/`text.fsh` 里的 `IS_GUI`/`IS_SEE_THROUGH` 被 `AFFECTED_BY_FOG_AND_LIGHT` 取代。旧包覆写若保留旧条件，GUI 与 see-through 文本会走「世界文本」分支，声明管线没有提供的 `UV2`、`Sampler2` 与雾 uniform。
4. **粒子顶点阶段的 OIT guard**：`particle.vsh` 新增 `#ifndef OIT_ALPHA_ONLY` 包裹 `Sampler2` 与 lightmap 采样。原因是 100.2 的 OIT depth-bounds/transmittance 管线不再绑定 `SAMPLER2`（100.1 的 `OIT_PARTICLE_SNIPPET` 绑定的是 `SAMPLER0_SAMPLER2`）。
5. **新增内容**：25 个新资产全部属于「冰砖」系列（`packed_ice_bricks`、`chiseled_packed_ice`、台阶/楼梯/墙的 blockstate、物品定义、方块模型与两张贴图）以及两个模型模板。按红线 12 不处理。
6. **语言只有新增**：`en_us.json` 8657 → 8667 键（+10，无删除、无改值）；新增键对应冰砖方块、一个进度、`options.preferDXGIPresent.*` 与 `subtitles.block.ice.ambient`。
7. **全补丁 0 处 `Codec` 字段增删**：模型 element、blockstate、字体、声音、图集、后处理等资源包 JSON schema 均未变化。
8. **源码侧是大规模内部重构**：`RenderPipelines` 从 `renderer/` 移到 `renderer/pipeline/` 并改写为「静态管线 + 动态 variant 缓存」，GUI 188 个文件改成 `extractRenderState(GuiGraphicsExtractor)`（鼠标坐标改由 `GuiGraphicsExtractor.mouseX()` 提供）。
9. **100.2 的迁移已实现**：`ModernPackUpgrades` 的 `major == 100 && minor == 2` 分支调用 `migrateIcicleTemplates` 与 `Shader100Upgrades.apply`；100.1 仍是直通。`docs/research/migration-gaps.md:169` 仍把 100.2 记为「仅提升格式号 → 无需迁移」（共享台账不在本任务范围内），但按 JAR 取证，覆写了冰锥模板或文本/粒子着色器的旧包需要迁移（见 §4）。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `100.1` → `100.2`（26.4-snapshot-4 → 26.4-snapshot-5） |
| 资源 / 数据格式 | resource 100.1 → 100.2；data 124.0 → 125.0 |
| 补丁规模 | 294 文件 / 837 hunk / +3440−2943 |
| 文件分组（按目录） | `gui` 188、`renderer` 62、`multiplayer` 10、根目录 8（`ComponentCollector`、`GameNarrator`、`KeyMapping`、`Minecraft`、`OptionInstance`、`Options`、`PeriodicNotificationManager`、`StringSplitter`）、`resources` 5、`model` 4、`particle` 4、`sounds` 4、`data` 3、`server` 2、`animation` 1、`player` 1、`searchtree` 1、`telemetry` 1 |
| 新增 Java 文件 | 13：`renderer/pipeline/RenderPipelines.java`、`renderer/pipeline/package-info.java` 与 `renderer/pipeline/variant/{Block,DebugPrimitive,Entity,Item,Line,Particle,RenderPipelineVariant,Terrain,Text,VariantValuesList,package-info}` |
| 删除 Java 文件 | 2：`renderer/RenderPipelines.java`（移到 `renderer/pipeline/`）、`renderer/oit/OitPipelineSet.java` |
| 资源包可见的资产 | 2 个模型模板、10 个冰锥模型、1 个 blockstate、3 个 core 着色器、语言文件、25 个新资产 |

### 1.1 资产差分

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `models/block/template_icicle*` | 2 | 0 | 0 |
| `models/block/icicle{, _base}.json` | 0 | 2 | 0 |
| `models/block/icicle_down_*` | 0 | 0 | 10（只改 `parent`） |
| `blockstates/icicle.json` | 0 | 0 | 1（attached-up 的 `z: 180` → `x: 180`，down 加 `uvlock`） |
| `shaders/core/{text.vsh,text.fsh,particle.vsh}` | 0 | 0 | 3 |
| `lang/en_us.json` | 0 | 0 | 1（8657 → 8667 键） |
| 冰砖系列（blockstates/items/models/textures） | 23 | 0 | 0 |

## 2. 变更分类与红线判定

| 资产变化 | 类别 | 判定 |
|----------|------|------|
| `block/icicle` → `block/template_icicle`、`block/icicle_base` → `block/template_icicle_base`（含 10 个 parent 引用） | 挪（路径改名） | **必须迁移**：包内引用旧 id 的模型会因 parent 不存在而加载失败；包内覆写的旧模板文件变成无消费者文件 |
| `blockstates/icicle.json` 的 `z: 180` → `x: 180` + `uvlock` | 改（原版视觉修正） | 不迁移：blockstate schema 未变，旧覆写仍能正常解析；这是原版对自己模型朝向的修正，包内覆写是作者的显示选择，机械改写会覆盖它 |
| 模板内容 `shade: false` → `shade_direction_override: "up"`、base 模板 down 面删除显式 `uv` | 改（原版内容） | 不迁移：`shade` 字段在 100.2 的 codec 中仍然合法（本补丁没有改 `BlockElement`）；包覆写模板时按「挪」保留原内容即可 |
| `core/text` 的 `IS_GUI`/`IS_SEE_THROUGH` → `AFFECTED_BY_FOG_AND_LIGHT` | 改（着色器接口） | **必须迁移**：旧条件在 100.2 恒为「世界文本」，GUI/see-through 文本会声明并使用管线未提供的属性与 uniform |
| `core/particle.vsh` 增加 `OIT_ALPHA_ONLY` guard | 改（管线绑定） | **迁移**：可精确匹配旧原版结构时补同款 guard；OIT depth-bounds/transmittance 不再绑定 `Sampler2` |
| 冰砖系列 25 个新资产 | 增 | 不处理（红线 12） |
| `lang/en_us.json` +10 键 | 增 | 不处理 |
| `RenderPipelines` 移动与动态化、`OitPipelineSet` 删除、GUI 重构、`Maps`→`HashMap` 清理 | 内部重构 | 与资源包 JSON 无关（0 处 `Codec` 字段变化） |

## 3. 子文档索引

| 文档 | 内容 |
|------|------|
| [icicle-templates.md](icicle-templates.md) | 冰锥模板改名、10 个 parent 引用、blockstate 朝向修正、模板内容变化、旧包后果、迁移规则与测试清单 |
| [shader-defines.md](shader-defines.md) | `core/text` 的宏改名（旧/新变体映射、精确等价关系）、`core/particle.vsh` 的 OIT guard（100.1/100.2 的绑定差异）、迁移规则与测试清单 |
| [java-and-gui-refactors.md](java-and-gui-refactors.md) | 294 个 Java 文件的分组、`RenderPipelines` 的动态 variant 重构、GUI 的 `extractRenderState` 签名变化、字体/粒子/声音/资源类变化，以及为何与资源包格式无关 |

## 4. 迁移实现对比与完善方案

### 4.1 现状核对

| 项 | 当前实现 | 结论 |
|----|----------|------|
| 100.1 / 100.2 分支 | `ModernPackUpgrades.java` 的 `major == 100 && minor == 2` 分支 | 已实现（100.1 为直通） |
| 冰锥模板引用 | `ModernPackUpgrades.migrateIcicleTemplates`（常量为 `ICICLE_TEMPLATE_RENAMES_100`） | 已实现 |
| `core/text` 宏 | `Shader100Upgrades.migrateTextStage` | 已实现 |
| `core/particle.vsh` | `Shader100Upgrades.migrateParticleStage` | 已实现 |
| 台账 | `docs/research/migration-gaps.md:169` 记 100.2「仅提升格式号 / 无需迁移」 | 与 JAR 证据不符（只对未覆写原版文件的包成立） |
| 可达性 | `PackFormatHistory.LAST_CLIENT_TARGET = PackFormat.of(97, 1)`（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:15`） | 100.2 当前不可达（`docs/research/migration-gaps.md:155-164`） |

### 4.2 迁移规则（已实现）

实现在 `core/src/main/java/top/syshub/viarp/convert/modern/Shader100Upgrades.java` 与 `ModernPackUpgrades.migrateIcicleTemplates`，单元测试为 `core/src/test/java/top/syshub/viarp/convert/ModernFormat100MinorUpgradeTest.java`（11 个用例）。规则：

1. **冰锥模板（原版命名空间）**：
   - 在所有 `assets/minecraft/**/*.json` 中把精确 id `minecraft:block/icicle` / `block/icicle` 改写为 `minecraft:block/template_icicle`，`block/icicle_base` 同理改写为 `block/template_icicle_base`（必须按完整 id 匹配，不能碰 `icicle_down_base` 等更长 id）。
   - 包内若存在 `models/block/icicle.json`：目标 `template_icicle.json` 不存在时移动过去；已存在时删除旧文件并告警（保留作者提前适配的新文件）。
   - `icicle_base.json` 同样处理。
2. **`core/text.vsh` / `text.fsh` 覆写**：
   - `#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)` → `#ifdef AFFECTED_BY_FOG_AND_LIGHT`；
   - `#if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)` → `#ifdef AFFECTED_BY_FOG_AND_LIGHT`；
   - `#if defined(IS_GUI) || defined(IS_SEE_THROUGH)`（及反序）→ `#ifndef AFFECTED_BY_FOG_AND_LIGHT`；
   - 单独使用 `IS_GUI` 或 `IS_SEE_THROUGH` 的条件无法精确等价（新宏把两者合并），保留原样并告警。
3. **`core/particle.vsh` 覆写**：未加 guard 时，用与 100.2 原版相同的结构包裹 `uniform sampler2D Sampler2;` 与 `vertexColor = Color * sample_lightmap(Sampler2, UV2);`（后者补 `#else vertexColor = Color;`）；无法精确匹配时保留并告警。
4. 只处理 `assets/minecraft/`；自定义命名空间的着色器没有原版消费者，不动。

### 4.3 明确不处理的部分

- 冰锥 blockstate 的朝向修正与模板内容（`shade_direction_override`、uv）变化：schema 未变，旧覆写仍合法。
- 冰砖系列新资产与语言新增键：红线 12。
- `RenderPipelines` / GUI / 字体等 Java 重构：不改变资源包文件格式。

### 4.4 验证

- `./gradlew test --tests 'top.syshub.viarp.convert.ModernFormat100MinorUpgradeTest'`：11 个用例全部通过。
- `./gradlew checkArchitecture`：通过（180 个 class 文件）。
- 完整 `./gradlew test` 时仅 `ModernFormat104UpgradeTest` 的 3 个用例失败（另一会话进行中的 104.0 地形着色器迁移），与本改动无关。
