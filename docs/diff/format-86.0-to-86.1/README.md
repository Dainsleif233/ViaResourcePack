# 86.0 → 86.1：26.2-snapshot-3 → 26.2-snapshot-4

**结论先行**

86.1 的资源包定义变化只有一件事：原版撤销了 beds 图集。Sheets 删除 BED_SHEET、BED_MAPPER、BED_TEXTURES、
getBedSprite、colorToResourceSprite、createBedSprite（补丁 :776-812），AtlasProvider 删除 AtlasIds.BEDS 的图集条目
（:50），AtlasManager 删除 AtlasIds.BEDS 的配置（:3676），客户端 JAR 随之删除 assets/minecraft/atlases/beds.json。
其余 assets 变化只有 lang/en_us.json（7,938 → 7,947 键，+9 / −0 / 0 改）与
textures/entity/sulfur_cube/sulfur_cube_outer.png（128×128 同尺寸，555 → 579 B 的纯美术调整）。补丁其余 43 个文件是
渲染提交管线重构、Font API、姓名牌距离属性与 GUI 裁剪的纯 Java 改动，不读资源文件。

当前实现已在 86.1 节点删除包内 assets/minecraft/atlases/beds.json 并告警（EntitySheetUpgrades.removeRemovedAtlas），
ModernDeadResourceCleanupTest.removesAtlasesThatVanillaNoLongerRegisters 覆盖该边界。结论：**已完整实现**，无需代码改动。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 86.0 = 26.2-snapshot-3（2026-04-14），version.json 为 resource 86.0 / data 102.0，world 4886 |
| 右端 | 86.1 = 26.2-snapshot-4（2026-04-21），resource 86.1 / data 103.0，world 4887 |
| 版本映射 | [resource-pack-versions/05.md:492](../../research/resource-pack-versions/05.md)（86.0）、[:500](../../research/resource-pack-versions/05.md)（86.1） |
| 源码补丁 | refer/diff/86.0-86.1.patch：3,712 行，46 文件 = 36 改 + 8 增 + 2 删，全部在 net/minecraft/client/**；没有 ReportEnvironment 版本串锚点，边界由 JAR 内 version.json 确认 |
| 客户端 JAR | 26.2-snapshot-3 sha1 b2fc8a4c04fc5984fe408aba387e316a8784d79b，38,726,312 B；26.2-snapshot-4 sha1 08ff2a0b68a3eda26cb73abafe87cd8c9b5a838f，38,734,894 B |
| JAR 差分 | assets/minecraft 10,740 → 10,739（+0 / −1 / 2 改）；data/minecraft 1,224 文件变化（数据包，与资源包无关） |

## 2. 补丁在改什么

46 个 Java 文件全部在 net/minecraft/client/**：

- 删除 2：renderer/feature/BlockFeatureRenderer.java、renderer/feature/ParticleFeatureRenderer.java。
- 新增 8：BlockModelFeatureRenderer、FeatureFrameContext、GizmoFeatureRenderer、MovingBlockFeatureRenderer、
  QuadParticleFeatureRenderer、feature/submit/{SubmitNode,TranslucentSubmit,package-info}。
- 渲染提交重构：SubmitNode 记录从 SubmitNodeStorage 搬到各 feature renderer；新增 FeatureFrameContext(options,
  font, blockStateModelSet, blockColors, textureManager, atlasManager, lightmap, bufferSource, outlineBufferSource)；
  DrawableGizmoPrimitives.render 改为 submit；crumblingBufferSource 并入 bufferSource；LevelRenderer 新增
  submitFeatures 并前移、addLateDebugPass 改为 addAlwaysOnTopPass。
- gui/Font：删除全部 drawInBatch* 与 drawInBatch8xOutline，改为 prepareText / prepare8xTextOutline 返回 PreparedText。
- 姓名牌：EntityRenderer 抽出 extractNameplates，距离改用 Attributes.NAMEPLATE_DISTANCE / BELOW_NAME_DISTANCE
  （对应新增的 attribute.name.* 语言键）。
- 杂项：Camera 睡觉偏移 0.3F → 0.15F；GuiGraphicsExtractor.ScissorStack 与 AbstractSelectionList.enableScissor
  收窄并 clamp；ItemInHandRenderer.synchronizeVisibleHandItems；ModelManager 的 thenApplyAsync → thenApply；
  遥测新增 GRAPHICS_CAPABILITIES。
- **唯一的资源路径字面量变化**：删除 textures/atlas/beds.png 与 entity/bed（都在 Sheets），没有新增任何含 / 的字符串字面量。

## 3. 资源层面的实际变化

### 3.1 beds 图集撤销

- 客户端 JAR 删除 assets/minecraft/atlases/beds.json，它是这次差分里唯一的资源文件删除。
- 引擎侧三处注册点同时删除（见 [beds-atlas-removal.md](beds-atlas-removal.md)）：图集纹理 Sheets.BED_SHEET、
  精灵映射 Sheets.BED_MAPPER（源目录 entity/bed）与 AtlasManager 的 AtlasIds.BEDS 配置。原版不再请求
  minecraft:beds 这个图集 id，图集定义文件就不会被解析。
- 自 86.0 起床已改成普通方块模型，渲染读的是 textures/block/<color>_bed_*；textures/entity/bed/* 在 86.0 与 86.1
  两个 JAR 里都不存在（原版在 86.0 已删），包内覆写从此失去原版消费者。

### 3.2 其余 assets 与 data

- lang/en_us.json 7,938 → 7,947 键：新增 9（attribute.name.below_name_distance、attribute.name.nameplate_distance、
  subtitles.item.bucket.fill_sulfur_cube 与 6 条遥测键），删除 0、修改 0；语言文件数 2 → 2，没有新语言文件。
- textures/entity/sulfur_cube/sulfur_cube_outer.png：128×128 → 128×128（尺寸不变），555 → 579 B，纯美术调整。
- data/minecraft 的 1,224 处变化（结构 NBT、战利品表、数据包 pack.mcmeta）属于数据包，不在资源包迁移范围。

## 4. 分类与红线

- **删（C 类死文件）**：包内 assets/minecraft/atlases/beds.json。图集 id 不再注册，文件永远不会被读取；
  保留只会让作者误以为图集还在生效（红线 13「删」）。
- **改**：无。
- **挪**：无。
- **增**：无（新增语言键与遥测字段属新内容，红线 12 不补齐）。
- **美术变化**：sulfur_cube_outer.png 路径与尺寸都没变，作者的覆写仍然生效，只是画的是旧画风；
  这不是定义变化，不迁移也不删除（红线 12）。
- **贴图不删**：textures/entity/bed/*.png 在 86.1 后没有原版消费者，但贴图不是定义文件，作者的模型、
  自定义图集或模组仍可能按路径引用；项目一贯只删定义文件（见 [migration-gaps](../../research/migration-gaps.md)）。
- **自定义命名空间**：removeRemovedAtlas 只碰 assets/minecraft/atlases/，其他命名空间不动。

## 5. 迁移对比

| 变化 | 语义 | 当前实现 | 结论 |
|------|------|----------|------|
| atlases/beds.json 删除、AtlasIds.BEDS 不再注册 | 删（无消费者） | EntitySheetUpgrades.removeRemovedAtlas（86.1 分支，ModernPackUpgrades 的 86 分派） | **已实现**：删除并告警；ModernDeadResourceCleanupTest 覆盖 |
| textures/entity/bed/*.png 失去原版消费者 | 删（无消费者） | 不处理 | **不删**：贴图不是定义文件，作者内容可能按路径引用 |
| lang/en_us.json +9 键 | 增 | 无 | **不迁**（红线 12） |
| sulfur_cube_outer.png 美术调整 | 改（非定义变化） | 无 | **不迁** |
| 渲染提交管线、Font API、姓名牌属性、GUI 裁剪 | 纯 Java 重构 | 无 | **不需要** |

## 6. 结论与完善方案

### 6.1 已完善

- 86.1 唯一的资源定义变化（beds 图集撤销）已删除并告警；同一 helper 也服务 87.0 的 signs 图集与 89.0 的
  armor_trims 图集，测试一并断言。
- 自定义命名空间不受影响。

### 6.2 可选改进

- ModernDeadResourceCleanupTest.removesAtlasesThatVanillaNoLongerRegisters 目前只断言 beds.json 不存在，
  没有断言 86.1 的告警文案（89.0 的 armor_trims 有）。可选：补一条
  warnings.anyMatch(w -> w.contains("86.1: removed assets/minecraft/atlases/beds.json"))。不补也不影响正确性。

### 6.3 不建议做的事

- 不把 86.1 的图集删除提前到 86.0（红线 14）。
- 不删除 textures/entity/bed/*.png（作者内容，可能被自定义模型或图集引用）。
- 不为 sulfur_cube_outer.png 或新增语言键制造迁移项（红线 12）。
