# 75.0 → 76.0：1.21.11-pre1 → 26.1 Snapshot 1

**结论先行**：`assets/` 只新增 1 个 include、变更 12 个文件，但其中 `shaders/core/lightmap.fsh` 的 uniform 契约被整体重写：成员数量、顺序和语义全变，`main()` 也全部重写；Java 侧把 `LightTexture` 拆成 `Lightmap` + `LightmapRenderStateExtractor` + `LightmapRenderState` + `UiLightmap`，按 std140 写入新的 92 字节 UBO。旧覆写副本仍能编译、也不会越界读，但每个成员都会读到错位的数据（静默变色），因此是必须迁移的 A 类。当前 `ModernPackUpgrades` 没有 76.0 分支，76.0 会落到无操作，属未迁移。

## 1. 版本与证据

- 版本映射：`75.0` = 1.21.11-pre1（覆盖 1.21.11 正式线），`76.0` = 26.1 Snapshot 1（[modern-pack-formats.md](../research/modern-pack-formats.md)）。
- `version.json`：1.21.11-pre1 = `{resource 75.0, data 94.0}`，world 4663，protocol 1073742103，build 2025-11-19T08:03:23Z；26.1 Snapshot 1 = `{resource 76.0, data 95.0}`，world 4764，protocol 1073742111，build 2025-12-16T12:41:11Z。
- 客户端 JAR（sha1 与官方 version manifest 一致）：1.21.11-pre1 `e9b472f991278db704df8ce3eb803af57f26ed07`（31,148,308 B）；26.1 Snapshot 1 `bd354bbd46835d7c7753e0b19c718777fb2386ba`（37,193,668 B）。
- 补丁 `refer/diff/75.0-76.0.patch`：182 个文件（172 改 + 6 增 + 4 删），406 个 hunk，+1,370/−1,313，全部在 `net/minecraft/client/**`；没有 `ReportEnvironment` 版本串锚点，边界由 JAR 内 `version.json` 确认。
- 全量 `assets/` 比对（逐条目 sha1）：10,308 → 10,309；新增 1、删除 0、变更 12。

## 2. 补丁在改什么

| 分组 | 文件数 | +/− | 内容 |
| --- | --- | --- | --- |
| `gui/screens` | 51 | +160/−280 | 容器界面滚动条与输入重构（`AbstractContainerScreen` 68/51、`CreativeModeInventoryScreen` 19/21）、书籍界面、测试实例界面 |
| `particle` | 22 | +56/−91 | `getLightColor` → `getLightCoords`，改用 `LightCoordsUtil` |
| `gui/components` | 21 | +457/−273 | 滚动区域与布局重构（`AbstractScrollArea` 60/15、`ScrollableLayout` 47/15、`EditBox` 17/30、`GridLayout` 22/24、`ContainerEventHandler` 21/9、`Tooltip` 23/4）、调试条目合并 |
| `renderer/entity` | 14 | +24/−25 | 实体渲染器小改 |
| `renderer` | 13 | +281/−282 | 光照贴图拆分：新增 `Lightmap`、`LightmapRenderStateExtractor`、`UiLightmap`，删除 `LightTexture`、`VirtualScreen`，`GameRenderer` 45/27 |
| `gui/render` | 9 | +12/−17 | 文字与字形渲染 |
| `renderer/blockentity` | 7 | +20/−25 | 方块实体渲染 |
| `multiplayer` | 6 | +32/−16 | 客户端包处理 |
| `gui`（根） | 4 | +38/−7 | `GuiGraphics` 31/0 |
| `renderer/feature` | 4 | +15/−13 | 特性渲染 |
| `renderer/block` | 3 | +65/−91 | `ModelBlockRenderer` 33/54、`LiquidBlockRenderer` 28/33 |
| `renderer/state` | 3 | +33/−15 | 新增 `LightmapRenderState` |
| `renderer/texture` | 3 | +11/−19 | `DynamicTexture`、`SpriteLoader` |
| `resources/model` | 3 | +15/−15 | 模型加载 |
| 根 `client` | 3 | +73/−55 | `Minecraft` 64/53（窗口与后端初始化）、`KeyboardHandler` 6/1（新调试键）、`Options` 3/1 |
| `data/models` | 2 | +8/−19 | 数据生成器 |
| `gui/layouts` | 2 | +24/−26 | `GridLayout` 等 |
| 其余 | 12 | +56/−44 | `resources`、`sounds`、`server`、`gui/navigation`、`model` 等 |

## 3. 资源层面的实际变化

### 3.1 着色器（新增 1、变更 9）

| 文件 | 75.0 | 76.0 | 变化 | 分类 |
| --- | --- | --- | --- | --- |
| `shaders/include/smooth_lighting.glsl` | — | 180 | 新增：`minecraft_sample_lightmap(sampler2D, ivec2)` | 增 |
| `shaders/core/lightmap.fsh` | 2,273 | 2,100 | uniform 块 9 → 10 成员、`main()` 全重写 | **A 必须迁移** |
| `shaders/core/entity.vsh` | 1,462 | 1,596 | `#ifndef NO_OVERLAY` 守卫 `Sampler1`/`overlayColor` | B 零影响 |
| `shaders/core/entity.fsh` | 1,061 | 1,114 | `#ifndef NO_OVERLAY` 守卫 `overlayColor` | B 零影响 |
| `shaders/core/particle.vsh` | 635 | 687 | 导入 `smooth_lighting`，改用 `minecraft_sample_lightmap` | B 零影响 |
| `shaders/core/terrain.vsh` | 917 | 795 | 删除本地 `minecraft_sample_lightmap`，改用 include | B 零影响 |
| `shaders/core/rendertype_crumbling.vsh` | 626 | 627 | `in vec2 UV2` → `in ivec2 UV2` | B 零影响 |
| `shaders/core/rendertype_entity_alpha.vsh` | 443 | 445 | `UV1`/`UV2` 改 `ivec2` | B 零影响 |
| `shaders/core/rendertype_item_entity_translucent_cull.vsh` | 847 | 848 | `UV1` 改 `ivec2` | B 零影响 |
| `shaders/core/rendertype_text_background.fsh` | 553 | 534 | 删除未被 vsh 提供的 `in vec2 texCoord0;` | B 零影响 |

只有 `lightmap.fsh` 会破坏旧覆写：其余文件要么只增加宏守卫（未定义的宏不参与编译），要么把原版内部函数搬进 include（旧副本自带定义，仍自足），要么是整数/浮点属性声明（驱动按 GL 规则隐式转换），要么删掉一个本来就没有对应顶点输出的 fragment 输入（GL 允许链接）。详见 [lightmap-and-shaders.md](lightmap-and-shaders.md)。

### 3.2 语言与文本

- `lang/en_us.json`：7,767 → 7,773 键（+6 / −0 / ~1）。新增 `commands.swing.failed.notliving`、`commands.swing.success.multiple`、`commands.swing.success.single`、`gamerule.minecraft.universal_anger.description`、`key.debug.lightmapTexture`、`test.error.expected_block_present`；修改 `options.cutoutLeaves.tooltip`（措辞）。按红线 12 属「增/文本改」，不迁移。
- `lang/deprecated.json`：两个顶层列表（`removed` 等）内容变动，是原版自己维护的弃用键清单，不迁移。
- `texts/splashes.txt`：`Java 16 + 1 + 4 = 21!` → `Java 16 + 1 + 4 * 2 = 25!`。纯文本，包内覆写仍有效，不迁移。

### 3.3 纹理、模型、物品定义

无变化：本次新增/删除的纹理为 0，`models/`、`items/`、`blockstates/`、`equipment/`、`post_effect/` 均未改。

## 4. 分类与红线

- **A 必须迁移**：`shaders/core/lightmap.fsh`。旧的 `LightmapInfo` 成员布局与新的 UBO 写入顺序不一致，且 `main()` 的每段表达式都换了。
- **B 零影响**：其余 8 个着色器、新增 include、语言文件、`deprecated.json`、`splashes.txt`。
- **C 不可迁移**：无。
- 只考虑当前节点（红线 14）：65.2 的 lightmap 迁移、75.0 的 `globals.glsl` 迁移各自只处理自己的边界；76.0 只处理本节点，77.0 及以后不预判。

## 5. 子文档

- [lightmap-and-shaders.md](lightmap-and-shaders.md)：std140 契约表、旧着色器读取的错位映射、`main()` 的语义重写、其余 8 个着色器的判定。
- [render-and-gui-refactor.md](render-and-gui-refactor.md)：光照贴图类的拆分、调试界面、GUI 滚动区域、粒子光坐标、窗口后端等 Java 侧重构。

## 6. 当前实现对比

| 项 | 位置 | 现状 |
| --- | --- | --- |
| 格式节点声明 | `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22` | `76` 已在 `FORMATS` 中，可解析 |
| 迁移分派 | `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java` | 有 76.0 分支（`Lightmap76Upgrades.apply`），紧跟 75.0 |
| 单元测试 | `core/src/test/java/top/syshub/viarp/convert/` | `ModernFormat76UpgradeTest`（7 例） |
| 缺口记录 | `docs/research/migration-gaps.md:31` | 76.0 行状态为「已实现」 |
| 差异文档 | `docs/diff/` | 本目录（新增） |

### 6.1 结论

已完善。`Lightmap76Upgrades` 只处理精确路径的 `lightmap.fsh`：去注释、空白归一后与原版 75.0 一致时整份替换为原版 76.0（保留 LF/CRLF），成功后静默；已是 76.0 形式时幂等跳过；作者改过的文件原样保留并告警，说明 uniform 布局已变、整份未迁移。

## 7. 完善方案（已实现）

**P0：新增 `Lightmap76Upgrades`（`convert/modern`），在 `ModernPackUpgrades` 加 `major == 76 && minor == 0` 分支**

1. 只处理精确路径 `assets/minecraft/shaders/core/lightmap.fsh`（逐条比较路径，大小写不同不处理，因为原版按精确路径加载）。
2. 幂等：块内已含 `vec3 NightVisionColor;` 时静默跳过。
3. 若 `LightmapInfo` 块严格是 75.0 的 9 个成员，且其余正文（去注释、归一化空白后）与 75.0 原版一致 → 整份替换为 76.0 原版内容（保留原文件的 LF/CRLF）。
4. 否则告警保留：`lightmap.fsh differs from the 75.0 vanilla body; the LightmapInfo layout changed ...`。告警只在确实无法等价迁移时出现（红线 15），并说明保留了整份文件。不做逐成员翻译——`main()` 的每段都换了（环境光混合被 `max` 取代、夜视从按最大分量归一化改为颜色相乘、新增方块光染色与 Boss 遮罩压暗、黑暗效果改为无条件相减、两次 0.75 去饱和被删除），任何半自动改写都无法保证作者意图。

**P1：测试** `ModernFormat76UpgradeTest`：旧原版整份 → 被替换；作者改过的旧文件 → 原样保留并告警；已是新形式 → 不动；CRLF 保留；非 `minecraft` 命名空间 → 不动；没有该文件 → 无操作。

**P2（不建议做）**：为 `entity` 系列着色器的 `NO_OVERLAY` 守卫加诊断。旧覆写仍可编译，是否读取未绑定的 `Sampler1` 取决于渲染管线，无法从补丁静态判定，硬编码猜测反而会误报。
