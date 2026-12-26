# 86.1 → 86.2：26.2-snapshot-4 → 26.2-snapshot-5

**结论先行**

86.2 的资源侧变化只有新增：间歇泉粒子（`geyser`、`geyser_base`、`geyser_plume`、`geyser_poof`）的定义与
24 张 16×16 粒子贴图，外加语言文件 +2 键、2 个显示名改值。没有任何既有资源被改名、删除或改变解释方式；补丁
本身是纯渲染管线重构（feature 渲染框架、SubmitNode 流程、GUI 缓冲）。旧资源包在 86.2 不需要迁移，当前实现
没有 86.2 分支是正确的。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 86.1 = 26.2-snapshot-4，`version.json` 为 resource 86.1 / data 103.0，world_version 4887，protocol 1073742134，build 2026-04-21T12:04:09Z |
| 右端 | 86.2 = 26.2-snapshot-5，`version.json` 为 resource 86.2 / data 104.0，world_version 4889，protocol 1073742135，build 2026-04-28T12:39:42Z |
| 版本映射 | [resource-pack-versions/05.md:500](../../research/resource-pack-versions/05.md)（86.1）、[:512](../../research/resource-pack-versions/05.md)（86.2）、[modern-pack-formats.md:108](../../research/modern-pack-formats.md) |
| 源码补丁 | `refer/diff/86.1-86.2.patch`：6,185 行，100 文件 = 86 改 + 14 增 + 0 删，239 hunk，+2,099/−1,706，全部 `net/minecraft/client/**`（无 ReportEnvironment 版本串锚点，边界由 JAR 内 `version.json` 的 `pack_version` 确认） |
| 客户端 JAR | 26.2-snapshot-4 sha1 `08ff2a0b68a3eda26cb73abafe87cd8c9b5a838f`，38,734,894 B；26.2-snapshot-5 sha1 `8187962186f213385952b4f14b4f0235f532a99b`，38,795,919 B（与官方 manifest 一致） |
| JAR 差分 | 条目 30,090 → 30,154；assets 10,740 → 10,767（+27 / −0 / 2 改）；class +44 / −16 / 784 改；data/ +9 / 3,226 改 |

## 2. 补丁在改什么

100 个 Java 文件全部在 `net/minecraft/client/**`：

- 主要分组：`renderer` 30、`renderer/feature`（含 `phase`、`submit`）26、`gui/screens` 17、`gui/components` 6、
  client 根 5、`particle` 5、`gui/render` 3、`multiplayer` 2，其余 `color`、`gui` 根、`gui/spectator`、
  `player`、`server`、`sounds` 各 1。
- 新增 14：`renderer/feature/{FeatureRenderer,FeatureRendererMap,FeatureRendererType,RenderTypeFeatureRenderer}.java`、
  `feature/phase/{FeatureRenderPhase,SimpleFeatureRenderPhase,TranslucentFeatureRenderPhase,package-info}.java`、
  `feature/submit/BatchableSubmit.java`、`rendertype/PreparedRenderType.java`、
  `particle/{GeyserBaseParticle,GeyserEruptionParticle,GeyserPlumeParticle}.java`。
- 主题：
  - **feature 渲染框架重构**（本轮体积主体）：提交节点改为按 `FeatureRendererType` 分组、按 `FeatureRenderPhase`
    排序；`MultiBufferSource`（−110 行）与 `OutlineBufferSource`（−91 行）被删除，`RenderBuffers` 改用
    `StagedVertexBuffer`；`GuiRenderer`、`GuiItemAtlas`、`PictureInPictureRenderer` 各自持有
    `SubmitNodeStorage`。属渲染内部结构，不读资源包。
  - **绘制路径**：`RenderType.drawFromBuffer` 移入新 `PreparedRenderType`；`RenderSetup.getTextures` 改为
    `prepareTextures`，仍绑定 `Sampler1`（overlay）/`Sampler2`（lightmap）与各 `TextureBinding`，绑定名未变；
    `LayeringTransform` 的修饰器参数从 `Matrix4fStack` 改为 `Matrix4f`。
  - **触摸模式移除**：`Options` 删 `options.touchscreen`，`MouseHandler` 删 `clickDepth`，
    `AbstractContainerScreen` 删拖拽/回弹（`SnapbackData`、`draggingItem`、`clickedSlot`、`quickdrop` 等 −144 行）。
  - **改名**：`Attributes.NAMEPLATE_DISTANCE` → `NAME_TAG_DISTANCE`、`extractNameplates` → `extractNameTags`，
    语言值 `Nameplate Distance` → `Name Tag Distance`。
  - **粒子**：`ParticleResources` 注册 4 个新粒子类型，对应 3 个新粒子类。
  - 其他：`TeamColor` 改用 `Optional<TeamColor>`、多处 Java 21 pattern matching 与 switch 表达式现代化、
    `SoundEngine`/`RidingEntitySoundInstance` 等。

## 3. 资产差分

逐条目 sha1 比对两个客户端 JAR 的 `assets/`，再对变更项做内容对比：

- **新增 27**：
  - `particles/geyser_base.json`（279 B）、`particles/geyser_plume.json`（287 B）、`particles/geyser_poof.json`（279 B），
    均为 `{"textures": ["minecraft:geyser_<fam>_01", …, "_08"]}`；`geyser`（喷发发射器）是 `NoRenderParticle`，没有贴图列表。
  - `textures/particle/geyser_{base,plume,poof}_01..08.png` 共 24 张，全部 16×16。
- **删除 0**。
- **变更 2**：
  - `lang/en_us.json` 505,989 → 506,141 B，7,947 → 7,949 键：+2 =
    `commands.team.option.color.clear.success`（"Cleared the color for team %s"）、
    `subtitles.block.potent_sulfur.geyser_eruption`（"Sulfur spring bursts"）；改 2 值 =
    `attribute.name.below_name_distance`、`attribute.name.nameplate_distance` 的显示名从 Nameplate 改成 Name Tag。
  - `lang/deprecated.json`：两个顶层列表（removed / renamed）的内容变动，不是资源语义。

## 4. 分类与红线

- **增**（红线 12）：3 个粒子定义、24 张粒子贴图、2 个语言键。不处理，旧包不提供时由原版默认资源兜底。
- **改**：没有。没有既有资源的定义、路径、尺寸或解释方式发生变化（官方 86.2 变更日志也只列了粒子与粒子数据格式）。
- **删 / 挪**：没有。

## 5. 实现对比

| 项目 | 现状 |
|------|------|
| `PackFormatHistory` | [PackFormatHistory.java:23](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java) 的 FORMATS 已含 `86.2` |
| `ModernPackUpgrades` | 86 分派是 `(major == 86 && minor <= 1) \|\| (major == 87 && minor == 0)` → `EntitySheetUpgrades.apply(entered, workspace)`；86.2 不进入任何分支 |
| 86.0 / 86.1 的既有迁移 | 86.0 床贴图切片、86.1/87.0 删除 beds/signs 图集，均在各自节点（[migration-gaps.md:134-135](../../research/migration-gaps.md)） |
| 86.2 单测 | 无（也没有需要测的迁移） |

**结论：完善。** 86.2 没有需要迁移的资源语义变化，86.2 落到默认分支、不做任何操作是正确行为；不需要新增分支。

## 6. 完善方案

- 不需要任何迁移代码。空分支没有意义，也不新增告警（红线 15）。
- 若日后核出 86.2 有资源语义变化，再补对应升级类与 `ModernFormat86UpgradeTest`。

## 7. 观察

- 粒子定义格式 `{"textures": [...]}` 未变；新粒子只是使用新贴图，旧包不涉及。
- `RenderSetup.prepareTextures` 的纹理绑定名（`Sampler1`/`Sampler2`/自定义 binding）与 86.1 相同，着色器契约未变；
  本轮没有任何 `.vsh`/`.fsh`/`.glsl` 资源被改动。
- `Options` 移除 `options.touchscreen` 是 `options.txt` 的键，不是资源包内容。
- 数据侧（`data/`，战利品表、村民交易等普遍缩小 20–26 字节）不在客户端资源包范围内。
