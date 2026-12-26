# 89.0 → 90.0：26.3-snapshot-1 → 26.3-snapshot-2

**结论先行**

90.0 是资源包侧的一次着色器契约大改：原版引入 **OIT（order-independent transparency，顺序无关透明）**，
把半透明几何改为「深度边界预通道 → 透射率累积 → 颜色累积 → 合成」的多阶段绘制，并把这一套写进
14 个 core 着色器（block、terrain、entity、item、particle、position_color、text、text_background、
beacon_beam、crumbling、entity_shadow、lightning、lines、clouds，外加 world_border）。同时：

- `rendertype_clouds` 改名为 `clouds`、`rendertype_world_border` 改名为 `world_border`（挪）；
- 删除 `post_effect/transparency.json` 与 `shaders/post/transparency.fsh`（旧的透明后处理链被 OIT 取代，删）；
- 附魔光效从独立图层改为 entity/item 着色器内的 `GLINT` 变体（改）；
- `terrain.fsh` 的采样函数抽到新的 `include/texture_sampling.glsl`（改）。

旧包覆写的这些着色器仍然能编译（改动基本是加法的），但在 OIT 打开时会画错、改名的着色器会变成死文件。
当前实现没有 90.0 分支，也没有 90.0 单测，migration-gaps 的 90.0 行仍是「缺」，因此**不完善**，需要新增
90.0 的分派与迁移类（方案见 §6）。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 89.0 = 26.3-snapshot-1，`version.json` 为 resource 89.0 / data 108.0，world_version 4998，protocol 1073742147，build 2026-06-23T11:54:59Z |
| 右端 | 90.0 = 26.3-snapshot-2，`version.json` 为 resource 90.0 / data 109.0，world_version 4999，protocol 1073742148，build 2026-06-30T12:43:26Z |
| 版本映射 | [resource-pack-versions/05.md:500](../../research/resource-pack-versions/05.md)、[modern-pack-formats.md](../../research/modern-pack-formats.md) |
| 源码补丁 | `refer/diff/89.0-90.0.patch`：7,925 行，139 文件 = 134 改 + 5 增 + 0 删，348 hunk，+2,859/−1,335，全部 `net/minecraft/client/**`（无 ReportEnvironment 版本串锚点，边界由 JAR 内 `version.json` 的 `pack_version` 确认） |
| 客户端 JAR | 26.3-snapshot-1 sha1 `f7dbd08cc7462705fc48dd687e64534811edbbf1`，40,356,678 B；26.3-snapshot-2 sha1 `647abf5c48ac9211f7fa26b137519880b36b20a8`，40,321,754 B（与官方 manifest 一致） |
| JAR 差分 | 条目 31,505 → 31,584；assets 11,309 → 11,326（+23 / −6 / 26 改）；class +47 / −24 / 950 改；data/ +46 / −7 / 1,602 改 |

## 2. 补丁在改什么

139 个 Java 文件全部在 `net/minecraft/client/**`：

- 主要分组：`renderer/entity` 35、`renderer` 22、`gui/screens` 14、`renderer/blockentity` 10、
  `renderer/special` 7、`gui/render` 6、`renderer/feature` 5、`renderer/rendertype` 5、`renderer/oit` 4、
  根 4、`gui/components` 4、`multiplayer` 4、`gui/narration` 3，其余 `particle`、`renderer/chunk`、
  `renderer/state`、`renderer/texture`、`resources/model` 各 2，`data`、`gui`、`model/monster`、
  `renderer/extract`、`renderer/gizmos`、`waypoints` 各 1。
- 新增 5：`renderer/oit/{OitPipelineSet,OitRenderPassProvider,OitStage,package-info}.java`、
  `gui/narration/NarrationTrigger.java`。
- 体积最大的文件：`RenderPipelines` +626/−139、`LevelRenderer` +247/−151、`RenderTypes` +260/−83、
  `SubmitNodeCollection` +173/−76、`LightningBoltRenderer` +142/−73、`FeatureRenderDispatcher` +105/−54、
  `WorldBorderRenderer` +78/−47、`WeatherEffectRenderer` +53/−43、`ChunkSectionsToRender` +44/−36、
  `OitPipelineSet`（新）77、`PreparedRenderType` +38/−32、`OitRenderPassProvider`（新）70、
  `CloudRenderer` +37/−31、`OrderedSubmitNodeCollector` +37/−27、`QuadParticleFeatureRenderer` +31/−30。
- 主题：
  - **OIT 管线与阶段机**（新增 `renderer/oit` 包）：每个半透明 `RenderType` 通过
    `RenderSetup.setOitPipelines(OitPipelineSet)` 关联三个 OIT 变体（depth bounds、transmittance、
    accumulate）；`RenderSetup` 另有 `setOpaquePartsPipeline` 与 `withForcedSolidModelPhase`。
  - **OIT 开关**：只在 `improvedTransparency` 打开、非线框、且正在渲染世界（`RenderSystem.isRenderingLevel`，
    全景图除外）时使用；`GraphicsPreset.FANCY` 现在无条件把它设为开（此前 macOS 除外），
    `Options` 的默认值仍是 false，并新增调试开关 `key.debug.improvedTransparency`。
  - **管线表重写**：`RenderPipelines` 增加 OIT 片段（`OIT_SNIPPET`、`OIT_DEPTH_BOUNDS_SNIPPET`、
    `OIT_TRANSMITTANCE_SNIPPET`、`OIT_ACCUMULATE_SNIPPET`）与一整套 `OitPipelineSet`
    （`OIT_TERRAIN`、`OIT_TRANSLUCENT_BLOCK`、`OIT_ENTITY`、`OIT_ITEM`、`OIT_TEXT`、`OIT_CLOUDS` 等）；
    `MATRICES_PROJECTION` 绑定组拆分为 `PROJECTION` + `DYNAMIC_TRANSFORMS`。
  - **附目光效合并进 entity/item 着色器**：新增 `GLINT` / `GLINT_SPECIAL` 定义与 `GlintSampler`，
    `entity/item` 的 vsh/fsh 直接采样并叠加光效；旧的独立 `GLINT`、`ENTITY_GLINT`、`ARMOR_ENTITY_GLINT`、
    `GLINT_TRANSLUCENT` RenderType 被重命名/合并（`PATTERNED_SHIELD_GLINT`、`TRIMMED_ARMOR_GLINT`）。
  - 渲染器/区块/GUI 的配套重构：`LevelRenderer` 的 OIT 目标与合成、`ChunkSectionsToRender` 的 OIT 阶段、
    `SubmitNodeCollection` 的排序阶段、`CloudRenderer`、`WorldBorderRenderer`、`LightningBoltRenderer`、
    各 blockentity/special 渲染器改用新的 RenderType 名。
  - `ModelBakery` 新增 `DESTROY_TYPES_OIT`（`block/destroy_oit_stage_0..9`），`BakedQuad.MaterialInfo`
    多了 `itemGlintRenderType` 与 `itemGlintSpecialRenderType`。

## 3. 资产差分

逐条目 sha1 比对两个客户端 JAR 的 `assets/`，再对变更项做内容对比：

- **新增 23**：
  - `shaders/core/clouds.fsh`（626 B）、`clouds.vsh`（2,385 B）、`oit_composite.fsh`（946 B）、
    `world_border.fsh`（624 B）、`world_border.vsh`（325 B）；
  - `shaders/include/oit.glsl`（1,172 B）、`oit_add_transmittance.glsl`（1,379 B）、`oit_common.glsl`（467 B）、
    `oit_depth_bounds.glsl`（159 B）、`oit_depth_sample.glsl`（510 B）、`oit_sample.glsl`（3,165 B）、
    `texture_sampling.glsl`（2,579 B）；
  - `textures/block/destroy_oit_stage_0..9.png`（10 张，100–182 B）、`textures/block/shelf_mushroom_particle.png`（200 B）。
- **删除 6**：`post_effect/transparency.json`（2,822 B）、`shaders/core/rendertype_clouds.fsh`（259 B）、
  `rendertype_clouds.vsh`（2,385 B）、`rendertype_world_border.fsh`（284 B）、`rendertype_world_border.vsh`（325 B）、
  `shaders/post/transparency.fsh`（2,176 B）。
- **变更 26**：
  - 着色器 17：`block.{vsh,fsh}`、`entity.{vsh,fsh}`、`item.{vsh,fsh}`、`particle.fsh`、`position_color.fsh`、
    `rendertype_beacon_beam.fsh`、`rendertype_crumbling.fsh`、`rendertype_entity_shadow.fsh`、
    `rendertype_lightning.fsh`、`rendertype_lines.fsh`、`terrain.{vsh,fsh}`、`text.fsh`、`text_background.fsh`。
  - 模型/物品定义 3：`items/shelf_mushroom.json`（104 → 104 B，默认模型 stage1 → stage0）、
    `models/block/shelf_mushroom_stage0.json`（1,939 → 1,834 B）、`stage1.json`（1,910 → 1,890 B）：
    元素改名、UV 重排、`particle` 改指 `block/shelf_mushroom_particle`、display 变换调整。
  - 贴图 5：`block/poplar_door_top.png`（244 → 238 B）、`block/poplar_sign.png`（400 → 472 B）、
    `block/shelf_mushroom_stage0.png`（290 → 284 B）、`block/shelf_mushroom_stage1.png`（402 → 381 B）、
    `item/poplar_door.png`（164 → 166 B）——美术更新，画布尺寸不变。
  - 语言 1：`lang/en_us.json`（524,375 → 524,635 B），8,202 → 8,205 键：+3 =
    `debug.improvedTransparency.off`、`debug.improvedTransparency.on`、`key.debug.improvedTransparency`；
    改 1 = `options.improvedTransparency.tooltip` 的说明文字。

## 4. 分类与红线

- **增**（红线 12）：12 个新着色器/包含文件、10 张 `destroy_oit_stage_*`、`shelf_mushroom_particle.png`、
  3 个语言键。不处理，旧包不提供时由原版默认资源兜底。
- **改**：
  - 17 个 core 着色器：OIT 契约、GLINT 合并、采样函数外抽。旧包覆写要按 §6 适配；原版自己改过的
    贴图/模型（shelf mushroom、poplar）是美术与展示调整，旧包覆写按作者意图保留即可。
  - `lang/en_us.json`、5 张贴图：增/美术更新，不迁移。
- **删**：`post_effect/transparency.json` 与 `shaders/post/transparency.fsh` 在 90.0 已没有消费者
  （透明合成改由 `oit_composite.fsh` 完成），旧包里的同名覆写应删除（红线 13「删」）。
- **挪**：`rendertype_clouds` → `clouds`、`rendertype_world_border` → `world_border`
  （vsh 两端逐字节相同；fsh 增加了 OIT）。目标已存在时删旧、不覆盖（红线 13「挪」）。

## 5. 实现对比

| 项目 | 现状 |
|------|------|
| `PackFormatHistory` | [PackFormatHistory.java:23](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java) 的 FORMATS 已含 `90` |
| `ModernPackUpgrades` | [ModernPackUpgrades.java:143](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java) 的 `major == 90 && minor == 0` 分支调用 `Shader90Upgrades.apply(workspace)` |
| 90.0 迁移 | [Shader90Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader90Upgrades.java)：改名（目标占用则删旧并告警）、删除旧后处理链、给 15 个 core 片元着色器注入 OIT 骨架 |
| 90.0 单测 | [ModernFormat90UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat90UpgradeTest.java) 13 例：改名与目标冲突、删后处理、带雾/纯色注入、多分支、已适配不动、循环内赋值保留、带限定符输出保留、辅助函数写输出保留、CRLF、其他程序不动、自定义命名空间不动 |
| `migration-gaps` | [migration-gaps.md:34](../../research/migration-gaps.md) 的 90.0 行已标「已实现」 |

**结论：已实现。** 90.0 的三类既有资源变化（改名、被删的后处理、OIT 契约）均已迁移。
[format-89.0-to-90.0/oit-translucency.md](oit-translucency.md) 记录 OIT 的着色器契约，
[format-89.0-to-90.0/shader-renames-glint-and-post.md](shader-renames-glint-and-post.md) 记录改名、光效合并、
采样外抽与被删的后处理链。

## 6. 完善方案与落地情况

**已落地（P0 / P1 / P3）**

1. `Shader90Upgrades` 挂在 `ModernPackUpgrades` 的 `major == 90 && minor == 0`（89.0 分支之后）：
   - **改名**：`core/rendertype_clouds.{vsh,fsh}` → `core/clouds.*`、`core/rendertype_world_border.{vsh,fsh}` →
     `core/world_border.*`；目标已存在则保留目标、删旧并告警（红线 13「挪」）。
   - **删除死资源**：`post_effect/transparency.json`、`shaders/post/transparency.fsh` 直接删除并说明原因
     （90.0 已无消费者，保留只会形成影子覆写）。
   - **OIT 注入**：对 15 个 core 片元着色器（`block`、`clouds`、`entity`、`item`、`particle`、
     `position_color`、`rendertype_beacon_beam`、`rendertype_crumbling`、`rendertype_entity_shadow`、
     `rendertype_lightning`、`rendertype_lines`、`terrain`、`text`、`text_background`、`world_border`）：
     - 已含 `OIT_ALPHA_ONLY` / `executeAlphaOnlyPhase` / `oit.glsl` import / `sampleColorForAccumulation`
       的，视为作者已适配，保持原样；
     - 否则在最后一个顶层 `#moj_import` 之后插入 `#moj_import <minecraft:oit.glsl>`，并把每一处最终
       `fragColor = <expr>;` 包成 `#ifdef OIT_ALPHA_ONLY executeAlphaOnlyPhase(gl_FragCoord.z, <expr>.a);`
       `#else`（`OIT_ACCUMULATE` 时先 `sampleColorForAccumulation`）`fragColor = <expr>; #endif`；
     - 最终表达式是 `apply_fog(color, ..., FogColor)` 时，累积分支改用按 alpha 预乘的雾色
       `vec4(FogColor.rgb * color.a, FogColor.a)`，与原版 `calculateFinalColor` 一致；
     - 形状不匹配（多个 `fragColor` 赋值、赋值在循环里、输出带 `layout` 等限定符、辅助函数写
       `fragColor`）时保留原文件并说明原因（红线 15：OIT 打开时半透明会画错，关闭时不受影响）。
   - `.vsh` 不改：原版对顶点阶段的改动只是 alpha-only 阶段跳过 lightmap/overlay 采样（性能），
     不影响 alpha；改 vsh 反而可能让作者 fsh 依赖的 varying 变成未定义。
2. `terrain.fsh` 不引入 `texture_sampling.glsl`（旧覆写自带 `sampleNearest`/`sampleRGSS`，重复定义会编译失败），
   只做 OIT 部分。
3. 单测 `ModernFormat90UpgradeTest` 13 例；全量 `./gradlew test` 626 例通过，`./gradlew checkArchitecture` 通过。

**未做（P2）**

4. `entity` / `item` 的光效合并（`GLINT` 变体）与 `handleOpaquePartDiscards` 调用没有迁移：光效丢失只是
   外观差异，且要两侧（vsh 的 `texCoordGlint`、fsh 的 `GlintSampler`）形状都核实才安全；旧覆写只覆盖一侧时
   原版另一侧仍然生效。

## 7. 观察

- OIT 只在 `improvedTransparency` 打开时启用；该项默认关闭，但「画质：极佳」预设会打开它，所以实际用户里并不罕见。
  关闭时旧着色器的表现与 89.0 相同。
- 注入结果是「内联块」而不是原版的 `calculateFinalColor` 函数，也与原版 90.0 逐行不同（原版还调用
  `handleOpaquePartDiscards`、对 `OIT_ADDITIVE` 做 clamp、合并了 GLINT），但 OIT 三阶段依赖的语义
  （alpha-only 阶段不写颜色、累积阶段按 alpha 预乘、雾色按 alpha 处理）一致。
- `B3D_DEPTH_IS_ZERO_TO_ONE`（migration-gaps 写作 `B3D_IS_ZERO_TO_ONE`）是 Blaze3D 的平台深度约定宏，
  由 `oit_common.glsl` 使用，不是资源包可控内容。
- `rendertype_clouds.vsh` 与 `clouds.vsh`、`rendertype_world_border.vsh` 与 `world_border.vsh` 逐字节相同，
  改名不改变顶点阶段。
- 90.0 之后 OIT 还会继续演进（92.0 加 `oit_depth_bounds_cull.fsh`、98.0 改深度分箱、103.0 改子通道），
  本节点只处理 90.0 的契约（红线 14）。
