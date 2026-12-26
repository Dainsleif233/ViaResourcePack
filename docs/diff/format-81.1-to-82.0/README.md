# Format 81.1 → 82.0 源码级变更分析（26.1-snapshot-9 → 26.1-snapshot-10）

**结论先行**：`refer/diff/81.1-82.0.patch` 改了 109 个客户端 Java 文件（+1,985/−1,616），主体是一次方块模型光照与渲染管线的大重构；`assets/` 新增 5、删除 1、变更 17。真正影响资源包的只有着色器 include：`shaders/include/smooth_lighting.glsl` 改名为 `sample_lightmap.glsl`，函数 `minecraft_sample_lightmap` 改名为 `sample_lightmap`，且 10 个核心顶点着色器改为引用新 include。旧资源包里任何 `#moj_import <minecraft:smooth_lighting.glsl>` 的覆写都会因为 include 解析失败而编译失败；26.4 源码里核心程序全部属于 required pipeline，编译失败会在重载时抛 `RuntimeException`，属于 **A 类必须迁移**。项目当前没有 82.0 分支（直通），这是本节点唯一的缺口。另外 `rendertype_crumbling` 的 `texCoord2` 顶点输出被删除，覆写该片元且声明了 `in vec2 texCoord2` 的包会链接失败，也应一并处理。

## 1. 版本与证据

- 版本映射：`81.1` = 26.1-snapshot-8 / 9（仅提升格式号），`82.0` = 26.1-snapshot-10（2026-02-24 快照，[resource-pack-versions/05.md](../../research/resource-pack-versions/05.md)）。
- `version.json`：26.1 Snapshot 9 = `{resource 81.1, data 99.2}`，world 4777，protocol 1073742119，build 2026-02-18T10:12:05Z；26.1 Snapshot 10 = `{resource 82.0, data 99.3}`，world 4778，protocol 1073742120，build 2026-02-24T13:02:18Z。
- 客户端 JAR：26.1 Snapshot 9 `bc5376c13da8f70abbdf05f232dfa9eb80d4f0cb`（37,923,471 B），26.1 Snapshot 10 `70285c18b62ba311a18842ff54e282b75b88612f`（37,937,134 B，与官方 version manifest 一致）。
- 补丁 `refer/diff/81.1-82.0.patch`：6,627 行、109 个文件（98 改 + 8 增 + 3 删）、308 个 hunk、+1,985/−1,616，全部在 `net/minecraft/client/**`；没有 `ReportEnvironment` 版本串锚点，边界由 JAR 内 `version.json` 确认。
- 全量 `assets/minecraft` 比对（逐条目 sha1）：10,460 → 10,464；新增 5、删除 1、变更 17。

## 2. 补丁在改什么

| 分组 | 文件数 | 内容 |
| --- | --- | --- |
| `renderer` | 68 | 方块模型光照重构：新增 `BlockModelLighter`（719 行）、`BlockModelRenderState`、`BlockModelResolver`、`BlockStateModelSet`、`BlockQuadOutput`、`BlockAndTintGetter`，删除 `BakedQuadOutput`、`BlockModelShaper`、`ItemBlockRenderTypes`；`ModelBlockRenderer` 删 835 行；`RenderPipelines` 重排管线；`SectionCompiler`、`BlockFeatureRenderer`、区块与实体渲染同步 |
| `gui` | 14 | 调试界面（声音缓存条目）、告示牌编辑、创造模式物品栏、配方书、加载屏、Logo、世界创建 |
| `model` | 13 | 成年/幼年模型拆分（strider、zombie、piglin、villager、feline、rabbit、ghast）、`LayerDefinitions`、`ModelPart` |
| `particle` | 4 | 新粒子 `SimpleVerticalParticle`（金蒲公英的停止/恢复生长），`ParticleResources` 注册 |
| `sounds` | 3 | 只增加声音缓存调试统计（`SoundBufferLibrary.DebugOutput`），不涉及文件格式 |
| 根 `client` / `color` / `options` | 5 | `Minecraft`、`Options`、`KeyboardHandler`、`BlockColor(s)`、`BiomeColors` |
| `resources/model` | 1 | `ModelManager` |
| `multiplayer` | 1 | `ClientLevel` |

新增 8 个文件：`DebugEntrySoundCache`、`SimpleVerticalParticle`、`BlockAndTintGetter`、`BlockModelLighter`、`BlockModelRenderState`、`BlockModelResolver`、`BlockQuadOutput`、`BlockStateModelSet`；删除 3 个：`ItemBlockRenderTypes`、`BakedQuadOutput`、`BlockModelShaper`。

整个补丁里没有任何 Codec/JSON 反序列化改动，也没有资源路径字面量：这是运行时渲染与模型光照的重构，不改变资源文件的 Schema。

## 3. 资源层面的实际变化

| 类别 | 文件 | 说明 |
| --- | --- | --- |
| 删除 | `shaders/include/smooth_lighting.glsl` | 改名为 `sample_lightmap.glsl`，内容逐字相同，只有函数名 `minecraft_sample_lightmap` → `sample_lightmap` |
| 新增 | `shaders/include/sample_lightmap.glsl` | 同上 |
| 变更 | `shaders/core/{block,particle,terrain}.vsh` | import 与函数调用改名（采样数学不变） |
| 变更 | `shaders/core/{entity,item,rendertype_leash,rendertype_text,rendertype_text_background,rendertype_text_intensity,rendertype_translucent_moving_block}.vsh` | 改为 import + `sample_lightmap`，同时把手写 `textureSize` 采样换成统一函数（多了半纹素偏移与 clamp） |
| 变更 | `shaders/core/rendertype_crumbling.{vsh,fsh}` | 删除 `texCoord2` 顶点输出与对应片元输入 |
| 新增 | `textures/block/cactus_{side,top}.png.mcmeta` | `alpha_cutoff_bias: 0.1`，原版给自己纹理的元数据（红线 13「增」） |
| 新增 | `particles/{pause,reset}_mob_growth.json` | 新粒子，纹理指向 `minecraft:glint`（红线 12/13「增」） |
| 变更 | `textures/entity/sniffer/snifflet.png`、`textures/entity/zombie/{drowned,drowned_outer_layer,husk,zombie}_baby.png` | 画布尺寸不变的美术改动（B 类） |

## 4. 分类与红线

- **A 必须迁移**：包内着色器对 `minecraft:smooth_lighting.glsl` 的 import 与 `minecraft_sample_lightmap` 调用；覆写 `rendertype_crumbling.fsh` 且声明 `in vec2 texCoord2`（无配对顶点输出时链接失败）。
- **B 渲染行为（不可迁移）**：实体贴图美术变化、光照采样半纹素偏移。
- **C 死文件**：包自带的 `shaders/include/smooth_lighting.glsl`（改名后无消费者）。
- **增**：仙人掌边车、两个新粒子、`sample_lightmap.glsl` 本身（红线 13 不处理）。
- **只考虑当前节点**（红线 14）：本节点只处理 81.1 → 82.0。

## 5. 子文档

- [shader-lightmap-include.md](shader-lightmap-include.md)：include 改名与函数改名的逐文件证据、采样数学差异、`texCoord2` 契约、失败模式（26.4 源码）、迁移方案与测试建议。

## 6. 当前实现对比

| 项 | 位置 | 现状 |
| --- | --- | --- |
| 格式节点声明 | `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22` | `82` 已在 `FORMATS` 中，可解析 |
| 迁移分派 | `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java` | `case 82.0` → `Shader82Upgrades.apply(workspace)`（80.0 分支之后） |
| 单元测试 | `core/src/test/java/top/syshub/viarp/convert/ModernFormat82UpgradeTest.java` | 11 个用例 |
| 缺口记录 | `docs/research/migration-gaps.md` | 82.0 行已补，状态「已实现」 |
| 差异文档 | `docs/diff/` | 本目录（新增） |

### 6.1 结论

**完善。** `Shader82Upgrades` 覆盖了本节点全部 A 类变更：include 与函数改名、包自带 include 的挪/删、`texCoord2` 声明清理。

## 7. 落地记录

`Shader82Upgrades.apply` 三步（`case 82.0` 调用）：

1. `rewriteReferences`：扫描**所有命名空间** `assets/*/shaders/**` 的 `.vsh`/`.fsh`/`.glsl`，把 `minecraft:smooth_lighting.glsl` 改为 `minecraft:sample_lightmap.glsl`（尖括号与引号两种 import 写法同一字符串替换），把整词 `minecraft_sample_lightmap` 改为 `sample_lightmap`（词边界正则，`mysample_lightmap` 不受影响）。
2. `migratePackInclude`：包自带 `include/smooth_lighting.glsl` 时，目标不存在则 `moveFiles` 改名；目标已存在则删除旧文件并告警（作者已提前适配）。
3. `stripUnmatchedTexCoord2`：覆写的 `rendertype_crumbling.fsh` 声明 `in vec2 texCoord2;`、包没有含 `out vec2 texCoord2` 的配对 `.vsh`、且正文不再使用它时删除声明；正文使用时告警保留。

单测 [ModernFormat82UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat82UpgradeTest.java) 11 用例；`./gradlew test checkArchitecture validateAdapterMatrix` 全绿（76 个测试类 / 558 用例 / 0 失败）。

**不做（有证据的排除）**：

1. 不迁移光照采样数学：旧包的 `textureSize` 写法仍然编译，半纹素偏移只是采样精度变化。
2. 不补仙人掌边车与新粒子（红线 13「增」）。
3. 不重画实体贴图（B 类美术变化）。
