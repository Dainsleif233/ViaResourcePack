# Format 84.0 → 85.0 源码级变更分析（26.1-pre-1 → 26.2-snapshot-1）

**结论先行**：refer/diff/84.0-85.0.patch 改了 234 个客户端 Java 文件（211 改 + 17 增 + 6 删，+4,458/−4,261），主体是一次渲染管线重构：深度缓冲改为反向 Z（所有深度比较翻转）、六套文本着色器合并为 core/text 与 core/text_background、TextureFormat 全面改名为 GpuFormat。assets/ 新增 151、删除 12、变更 9。真正影响资源包的只有着色器：

- 六个文本变体（rendertype_text、_intensity、_see_through、_intensity_see_through、_background、_background_see_through）的阶段文件被删除，由 core/text 与 core/text_background 加 IS_GUI / IS_SEE_THROUGH / IS_GRAYSCALE 定义接管。旧程序是多对一映射（一个旧程序最多支撑 4 条管线），而且新管线每条都有不同的顶点格式，无法改名或等价改写。项目在 85 节点已删除包内这 12 个文件并告警。
- core/item.vsh 与 item.fsh 的跨阶段接口被拆开：光照贴图与 overlay 不再折进 vertexColor，而是新增 lightMapColor / overlayColor 两个 varying 与 Sampler1。只覆写 .vsh 的资源包会与新版 .fsh 链接失败，而 item 管线是 required pipeline，重载会直接失败。项目在 85 节点已按 §7 的方案处理：读取生效的一对，旧的一侧机械迁移，结构不匹配时删除顶点侧或告警保留片元侧。
- 其余（entity.vsh 条件 import、rendertype_crumbling.vsh 删除 Normal、transparency.fsh 排序方向翻转、反向 Z 本身）对旧包覆盖不会造成加载失败，但 transparency 排序在反向深度下会算错，属于可机械修复的 B 类。

## 1. 版本与证据

- 版本映射：84.0 = 26.1-pre-1；85.0 = 26.2-snapshot-1（26.2-snapshot-2 同为 85.0，见 [resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 85.0 节）。
- version.json：26.1-pre-1 = {resource 84.0, data 101.0}，world 4780，build 2026-03-10T12:59:16Z；26.2-snapshot-1 = {resource 85.0, data 101.2}，world 4883，build 2026-04-07T11:51:21Z；26.2-snapshot-2 = {resource 85.0, data 101.2}，world 4884，build 2026-04-09T12:25:14Z。
- 客户端 JAR：26.1-pre-1 sha1 `a623b4ac667739eb36956494a3e7ce98ff4da095`（38,110,700 B）；26.2-snapshot-1 sha1 `9bbe51129f60dd895f2a143c3eacc22ca148ba81`（38,525,833 B）；26.2-snapshot-2 sha1 `9578fe329bdf486d5f99896749a5f85c94d93b6a`（38,539,097 B）。
- 补丁 refer/diff/84.0-85.0.patch：15,953 行、234 个文件、776 个 hunk、+4,458/−4,261，全部在 net/minecraft/client/**。
- 本补丁没有 ReportEnvironment 版本串锚点（该类在此补丁里只作为 import 与调用出现），边界由 JAR 内 version.json 确认。补丁的目标 JAR 无法在 26.2-snapshot-1 与 26.2-snapshot-2 之间进一步区分（两版都有全部新增/删除的类）；两者的 assets/minecraft 条目集合与内容除 lang/en_us.json 外逐条目相同（各 10,601 个文件），语言新增不参与迁移判定，本文的资源结论对两版都成立。
- 全量 assets/minecraft 比对（逐条目 sha1）：10,462 → 10,601；新增 151、删除 12、变更 9。

## 2. 补丁在改什么

| 分组 | 文件数 | 内容 |
| --- | --- | --- |
| gui | 113 | Hud 迁入 gui.hud、toastManager 移到 Gui、ContextualBar 家族拆成 ContextualBar / ExperienceBar / JumpableVehicleBar / LocatorBar（删 4 个旧 Renderer）、大量 Screen 与 GUI 渲染状态化改动 |
| renderer | 69 | RenderPipelines 反向深度（LESS_THAN_OR_EQUAL → GREATER_THAN_OR_EQUAL，DepthStencilState 的 near/far 同时取反）、文本管线合并、GpuFormat 改名；Projection 交换 near/far；GameRenderer 拆分；PostChainConfig 只调 permits 顺序；纹理与图集内部重构（AtlasManager.close、SpriteContents GpuFormat、TextureAtlas limits） |
| multiplayer | 11 | 连接、配置、聊天上报、LevelLoadTracker |
| model | 8 | 新 SulfurCubeModel、AbstractCubeMobRenderer、AnimationUtils、ModelPart 等 |
| particle | 5 | NoxiousGas / NoxiousGasCloud / SulfurBubble 粒子与 ParticleResources 注册 |
| resources | 5 | ModelManager 抽出 MaterialBakerImpl（行为不变）、SpriteId 删除 buffer 辅助方法、AtlasManager.close、ItemTransform 改用 Vector3fc |
| tutorial | 5 | 教程步骤拆分 |
| main | 2 | Main / GameConfig（图形 API 选择） |
| data | 2 | BlockModelGenerators / ItemModelGenerators（只为新方块与硫磺方块生成模型） |
| sounds | 1 | MusicManager 改用 Gui.toastManager |
| 根 client 与其他 | 13 | Minecraft、Options、GraphicsPreset、PreferredGraphicsApi、GameLoadCookie、Camera、MouseHandler、KeyboardHandler、GameNarrator、PeriodicNotificationManager、MultiPlayerGameMode、quickplay、color |

新增 17 个文件：GameLoadCookie、PreferredGraphicsApi、Hud（迁入 gui）、ContextualBar、ExperienceBar、JumpableVehicleBar、LocatorBar、SulfurCubeModel、NoxiousGasCloudParticle、NoxiousGasParticle、SulfurBubbleParticle、DebugCrosshairRenderer、AbstractCubeMobRenderer、SulfurCubeRenderer、SulfurCubeInnerLayer、SulfurCubeRenderState、ShapeOutlineFeatureRenderer。删除 6 个：ContextualBarRenderer、ExperienceBarRenderer、JumpableVehicleBarRenderer、LocatorBarRenderer、ShapeRenderer、ModelPartFeatureRenderer。

整个补丁没有任何资源 Schema / Codec 反序列化改动：唯一的资源路径字面量变化是着色器程序名（core/rendertype_text* → core/text、core/text_background）与新实体贴图 textures/entity/sulfur_cube/sulfur_cube_{inner,outer}.png。

## 3. 资源层面的实际变化

| 类别 | 数量 | 内容 |
| --- | --- | --- |
| 新增 | 151 | blockstates 27、items 29、models/block 63、models/item 2、particles 3、shaders/core 4（text.{vsh,fsh}、text_background.{vsh,fsh}）、textures/block 9、textures/item 2、textures/entity 2、textures/particle 10。全部是硫磺/朱砂方块与硫磺方块生物的新内容，或新着色器本身（红线 12/13 不处理） |
| 删除 | 12 | 六个文本变体的 .vsh/.fsh（每个变体各一对） |
| 变更 | 9 | shaders/core：entity.vsh、item.vsh、item.fsh、rendertype_crumbling.vsh；shaders/post/transparency.fsh；lang/en_us.json；texts/splashes.txt；textures/entity/hoglin/hoglin_baby.png、textures/entity/hoglin/zoglin_baby.png |

值得注意的是 85 的原版 JAR 里 shaders/core 下没有任何 .json（84 也没有）：现代着色器系统只按文件名读取 .vsh/.fsh 与 include/*.glsl，core JSON 在这个时代已经不被读取（26.2 的 ShaderManager 常量池里只有 post_effect 的 JSON 转换器，见子文档）。

## 4. 分类与红线

- **A 必须迁移**：包内六个旧文本变体的阶段（无消费者，已删）；包内 core/item.vsh 仍是旧接口（只写 vertexColor，没有 lightMapColor / overlayColor）而实际配对的 .fsh 是新版（原版或作者新版）时，程序链接失败，item 管线是 required pipeline，重载直接失败。
- **B 渲染行为（可机械修复或不可迁移）**：core/item.fsh 仍是旧接口（丢弃 lightmap 与 overlay，画面不对但不崩）；shaders/post/transparency.fsh 的排序方向（反向深度下升/降序相反）；反向 Z 本身（引擎层，无文件可改）。
- **C 死文件**：六个文本变体的阶段文件（已由 85 节点删除并告警）。
- **增**：硫磺/朱砂方块、硫磺方块生物、noxious gas 粒子、core/text 与 core/text_background 本身——不猜测、不补齐（红线 12/13）。
- **只考虑当前节点**（红线 14）：本节点只处理 84.0 → 85.0，不预判 86 之后的文本着色器变化。

## 5. 子文档

- [text-shader-consolidation.md](text-shader-consolidation.md)：六个文本变体合并为两个程序的逐管线映射、为什么不能改名或改写、项目现状与测试建议。
- [shader-interface-and-depth.md](shader-interface-and-depth.md)：item 跨阶段接口拆分（失败矩阵与 required pipeline 证据）、entity.vsh / rendertype_crumbling.vsh / transparency.fsh、反向 Z 的影响范围。

## 6. 当前实现对比

| 项 | 位置 | 现状 |
| --- | --- | --- |
| 格式节点声明 | core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22 | 85 已在 FORMATS 中，可解析 |
| 迁移分派 | core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:106-107、:131-132 | 85 分支调用 Shader85Upgrades.apply；minor == 0 且 major == 85/93/96 时另由 ShaderBoundaryDiagnostics.inspect 处理文本变体 |
| 文本变体删除 | core/src/main/java/top/syshub/viarp/convert/modern/ShaderBoundaryDiagnostics.java:52-73 | 已实现：assets/minecraft/shaders/core 下六个变体的 .vsh/.fsh 存在即删除并告警；自定义命名空间不动 |
| item 跨阶段接口 | core/src/main/java/top/syshub/viarp/convert/modern/Shader85Upgrades.java:57 | 已实现：读取生效的一对，一侧旧一侧新时机械迁移旧的一侧；顶点侧结构不匹配则删除，片元侧结构不匹配则告警保留 |
| transparency 排序 | core/src/main/java/top/syshub/viarp/convert/modern/Shader85Upgrades.java:143 | 已实现：旧比较 `depth_layers[jj] > depth_layers[ii]` 翻转为 `<` |
| 单元测试 | core/src/test/java/top/syshub/viarp/convert/ModernFormat85UpgradeTest.java | 已实现：8 个用例 |
| 缺口记录 | docs/research/migration-gaps.md 85 行 | 已更新为已实现 |

### 6.1 结论

**已完整实现。** 文本合并（A 类）已正确落地（删除而不是改名，理由见子文档）；item 跨阶段接口不再导致链接失败；transparency 排序已翻转；8 个用例覆盖全部分支。

## 7. 实现记录（原方案）

1. **① item 阶段接口（A）**：Shader85Upgrades.migrateItemPair 把 core/item.vsh 与 core/item.fsh 当作一对处理。
   - 读取包内实际生效的一对（作者文件或原版文件）：一侧缺失时按原版的新接口计。
   - 两侧接口一致（都是旧接口或都是新接口）：不动。旧对能正常链接，只是没有 overlay 与分离光照。
   - 一侧旧、一侧新：机械迁移旧的一侧。旧 .vsh 含原版表达式 `vertexColor = minecraft_mix_light(...) * sample_lightmap(Sampler2, UV2);` 时，改写为 85 的三行形式并补 `uniform sampler2D Sampler1;` 与两个 out 声明（未声明 UV1 时 overlayColor 写 vec4(1.0)）；旧 .fsh 含 `color *= vertexColor * ColorModulator;` 时，在其后补 overlay mix 与 lightMapColor 乘法。
   - 顶点侧模式不匹配（作者改过算式）时删除旧 .vsh 并告警，让原版对生效（否则链接失败会中止重载）。片元侧模式不匹配时保留 .fsh 并告警：它不会链接失败，删除反而会连带丢掉作者的自定义效果（红线 15 的「信息不足」例外）。
2. **② transparency 排序（B）**：Shader85Upgrades.flipTransparencySort 在包内 shaders/post/transparency.fsh 含旧比较 `depth_layers[jj] > depth_layers[ii]` 时改为 `<`（反向深度）。
3. **③ 测试**：ModernFormat85UpgradeTest 8 个用例：六个文本变体在 minecraft 命名空间被删且告警、自定义命名空间文本阶段不动、item 旧 vsh 被迁移、item 旧对被保留、item 旧 fsh 被迁移、不可拆的 vsh 被删除并告警、transparency 比较翻转、无覆写时无 85 告警。
4. **④ 观察项（不处理）**：core JSON 在 85 已不被读取，包内残留的 core/rendertype_text.json 等是惰性文件，不造成加载失败也不遮蔽任何程序，不在本节点删除；反向 Z 对写 gl_FragDepth 的自定义着色器没有可靠检测手段，只记录。
