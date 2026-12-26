# Format 24 → 25 源码级变更分析（24w04a → 24w05a）

本文档基于反混淆源码补丁 [`refer/diff/24-25.patch`](../../../refer/diff/24-25.patch)（**61 个客户端类文件**：57 个修改文件 + 3 个新增文件 + 1 个删除文件，共 **3942 行** diff，全部位于 `net/minecraft/client/**`），结合本地 `1.20.3` / `1.20.5` 客户端 JAR 字节码与着色器资产实证，系统梳理 Minecraft 资源包格式从 **Format 24**（`24w03a` – `24w04a`）跃迁至 **Format 25**（`24w05a` – `24w05b`）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：本补丁仅覆盖 `net/minecraft/client/**` 目录，不包含位于 `net/minecraft/DetectedVersion` 的内嵌版本串更新；补丁中 `ShaderInstance` 移除 `IViewRotMat`、`GameRenderer` 引入 `rendertype_clouds`、`Blocks.VAULT` 与 `ParticleTypes.VAULT_CONNECTION` 首次登场等变更特征与 [format 25 变更记录](../../research/resource-pack-versions/02.md#L27-L41) 及 [版本对照表](../../../refer/pack-version-changes.md#L151-L152) 精确对应 `24w04a → 24w05a`（注：[现代格式目录](../../research/modern-pack-formats.md#L42) 将 `25.0` 提交 `361215e45` 标为 `24w04a`，与前述两份资料的 `24w05a` 存在纪年差异）。*

**核心结论**：
1. **核心着色器 ABI 与世界空间坐标系变更（B 类，影响自定义着色器包）**：
   - `ShaderInstance` 彻底移除 `uniform mat3 IViewRotMat` 及核心着色器 JSON 中的 `"attributes"` 解析列表（顶点属性位置改为直接按 `VertexFormat` 绑定）；
   - `GameRenderer.renderLevel` 取消 `RenderSystem.setInverseViewRotationMatrix`，将摄像机旋转矩阵直接作为世界 `ModelViewMat` 传入 `LevelRenderer`，实体与世界顶点 `Position` 改为相对于摄像机的世界空间坐标，`Lighting.setupLevel()` / `setupNetherLevel()` 不再将光照方向与视图矩阵预乘；配套的 `include/fog.glsl` 将 `fog_distance` 签名从 3 参数 `(mat4 modelViewMat, vec3 pos, int shape)` 改为 2 参数 `(vec3 pos, int shape)`；
   - `GameRenderer` 移除已停用的 `position_tex_color_normal` 与 `position_tex_lightmap_color`（同时 JAR 移除 `position_color_normal.*`），并将云渲染从 `position_tex_color_normal` 迁往专属着色器入口 `rendertype_clouds`（`RenderType.clouds()` / `cloudsDepthOnly()`）。
2. **纯新增 1.21 实验性内容（A 类，无需旧包迁移）**：新增**宝库（`Vault`）**方块实体渲染器 `VaultRenderer`、`ItemBlockRenderTypes` 注册 `Blocks.VAULT`、`LevelRenderer` 交互事件 `3015–3017` 以及 `FlyTowardsPositionParticle`（新增 `VaultConnectionProvider` 与 `Particle.LifetimeAlpha`；原有 `EnchantmentTableParticle` 迁入后保持 `enchant.json` / `nautilus.json` 不变）。
3. **纯客户端/数据结构重构（零资产路径变更）**：`RenderSystem.getModelViewStack()` 从 `PoseStack` 迁至 `JOML Matrix4fStack`、顶点提交改为 `Pose` 重载、`HumanoidArmorLayer` / `HorseArmorLayer` 改读 `ArmorMaterial.layers()` 与 `ItemTags.DYEABLE`（字节码确认路径仍为 `textures/models/armor/<name>_layer_{1,2}[_overlay].png`）、`MapId` 记录与 `Hotbar.CODEC` 序列化，以及远程 TPS 采样调试图表 `DebugSampleSubscriber` 等均不改变旧资源包读取格式。
4. **迁移实现对比**：
   - 格式节点 `25` 已接入 [`Shader25Upgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java)，遵循项目逐节点迁移设计（仅按 `24 → 25` 语义处理，不窥探或越权代管后续版本）并按「**能自动化的自动化、不能自动化的放弃并警告、会导致资源包加载失败的删除并警告**」三原则落地：
     - **自动化**：将无伴随阶段/过滤器/引用冲突的独立 `position_tex_color_normal.fsh` 迁往 `rendertype_clouds.fsh`，以及为 `20` 套新版去掉了 `normal` 输出的活跃原版核心 `.fsh` 自动剥离无用的 `in vec4 normal;` 声明。
     - **防加载失败删除（并告警）**：删除缺 2 参数 `fog_distance(vec3, int)` 的 `include/fog.glsl`、调用 3 参数 `fog_distance`（含本地 `#moj_import`）或编码语法损坏的活跃核心 `.vsh`/`.fsh`、以及引用被删阶段或已退场无源码阶段的活跃核心 `.json`，让格式 `25` 安全回退原版实现而不中断重载。
     - **放弃并警告**：其余无法机械改写的 `.vsh`、`include/light.glsl`、已退场原版程序，以及读取 `normal`、含宏或引用非原版顶点输入的 `.fsh`（格式 `25` 下 `ProgramManager.linkShader` 仅记日志不崩溃）均保留原件并输出诊断日志；非 `minecraft` 命名空间与后处理着色器保持不动且无误报。详见[精确快照与规则边界](../../research/format-25-shader-automation.md)。

---

## 1. 版本与格式跃迁事实（61 个文件全览）

按职责将 [`refer/diff/24-25.patch`](../../../refer/diff/24-25.patch) 的 61 个文件划分为互斥的 5 组（`5 + 22 + 8 + 16 + 10 = 61`）：

- **核心着色器与渲染管线核心**（5 文件修改）：
  - `ShaderInstance.java`、`GameRenderer.java`、`LevelRenderer.java`、`RenderStateShard.java`、`RenderType.java`；
  - 移除 `IViewRotMat` 与 JSON `"attributes"` 解析，移除 `position_tex_color_normal` / `position_tex_lightmap_color`，新增 `rendertype_clouds` 与 `RenderType.clouds()` / `cloudsDepthOnly()`，并将摄像机视图旋转抽离到 `ModelViewMat` 与 `Matrix4fStack`。
- **渲染矩阵栈与顶点提交 `PoseStack.Pose` 重构**（22 文件修改）：
  - `Minecraft.java`、`Gui.java`、`GuiGraphics.java`、`InventoryScreen.java`、`PlayerSkinWidget.java`、`CubeMap.java`、`ModelPart.java`、`BeaconRenderer.java`、`DisplayRenderer.java`、`BreezeDebugRenderer.java`、`DebugRenderer.java`、`PathfindingRenderer.java`、`ArrowRenderer.java`、`DragonFireballRenderer.java`、`EnderDragonRenderer.java`、`EntityRenderDispatcher.java`、`ExperienceOrbRenderer.java`、`FishingHookRenderer.java`、`GuardianRenderer.java`、`ItemRenderer.java`、`PaintingRenderer.java`、`BeeStingerLayer.java`；
  - 将 `RenderSystem.getModelViewStack()` 切为 `Matrix4fStack`，移除独立 `Matrix3f` 法线参数传递而改为 `vertex(Pose, ...)` / `normal(Pose, ...)`，并调整 `PlayerSkinWidget` 光照刷新位置。
- **宝库方块实体与粒子系统重构**（8 文件：`1` 新增 + `1` 删除 + `6` 修改）：
  - 新增 `VaultRenderer.java`、`FlyTowardsPositionParticle.java`，删除 `EnchantmentTableParticle.java`；修改 `BlockEntityRenderers.java`、`ItemBlockRenderTypes.java`、`ItemEntityRenderer.java`、`Particle.java`、`ParticleEngine.java`；
  - 抽取物品堆散落渲染 `ItemEntityRenderer.renderMultipleFromCount` 供 `VaultRenderer` 复用；以 `FlyTowardsPositionParticle`（含 `Particle.LifetimeAlpha`）统一替代 `EnchantmentTableParticle` 并接入 `ParticleTypes.VAULT_CONNECTION`。
- **数据组件（`MapId` / `ArmorMaterial` / `Hotbar`）与容器/编码适配**（16 文件修改）：
  - 地图记录化：`MapRenderer.java`、`CartographyTableScreen.java`、`ItemInHandRenderer.java`、`ItemFrameRenderer.java`、`ClientLevel.java`；
  - 盔甲层与染色标签：`ItemColors.java`、`HorseArmorLayer.java`、`HumanoidArmorLayer.java`；
  - 容器与物品栏序列化：`HorseInventoryScreen.java`、`LoomScreen.java`、`HotbarManager.java`、`Hotbar.java`、`CreativeModeInventoryScreen.java`、`KeyboardHandler.java`、`OptimizeWorldScreen.java`、`ClientCommonPacketListenerImpl.java`。
- **远程调试采样与网络协议杂项**（10 文件：`1` 新增 + `9` 修改）：
  - 新增 `DebugSampleSubscriber.java`；修改 `DebugScreenOverlay.java`、`AbstractDebugChart.java`、`BandwidthDebugChart.java`、`FpsDebugChart.java`、`PingDebugChart.java`、`TpsDebugChart.java`、`PingDebugMonitor.java`、`ClientPacketListener.java`、`IntegratedServer.java`；
  - 将 `SampleLogger` 拆为接口 `SampleStorage` 与 `LocalSampleLogger`，支持客户端开启 FPS/TPS 调试图表时向服务端订阅远程 tick 采样，并完成 `ClientPacketListener` 多项数据包 record 访问器与 `RegistryAccess` 传递改造。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类（着色器 ABI 与入口变更）：`IViewRotMat` / `fog_distance` / `rendertype_clouds`

结合 `1.20.3` 与 `1.20.5` 客户端 JAR 资产对比（[shaders-and-render-pipeline.md](shaders-and-render-pipeline.md#L1-L2)）：
- **ABI 变更（分区自动修复、防崩溃清理与不可机械修补保留）**：
  - `ShaderInstance` 移除 `IViewRotMat` 后，原版实体/附魔光效/文本/拴绳/闪电及区块几何核心着色器改用世界空间位置，且 `include/fog.glsl` 的 `fog_distance` 去掉第 1 个 `mat4 modelViewMat` 参数；`20` 套核心 `.vsh`/`.fsh` 同步去掉 `normal` varying；`include/light.glsl` 中的 `minecraft_mix_light` 移除多余的 `normalize(lightDir0/1)`；
  - 若旧资源包覆写核心 `.vsh`/`.fsh` 并调用 3 参数 `fog_distance(ModelViewMat, ...)` 且无本地/导入 3 参数定义，或保留缺少 2 参数 `fog_distance` 的 `include/fog.glsl`，在格式 `25` 上会因 GLSL 编译失败触发 `GameRenderer.reloadShaders` 异常并中止整包加载；因此转换器会删除此类阻断加载的覆写（含级联清理失效 `.json`）并警告，对未读取 `normal` 的 20 套 `.fsh` 自动剥离无用声明，其余无法机械推断矩阵/光照数学或读取已移除 `normal` 的着色器保留并警告（格式 `25` 下链接失败只打 warn 日志，不中止加载）。
- **入口弃用与替换**：
  - `position_tex_color_normal`（原用于云渲染）被 `rendertype_clouds` 取代；`position_tex_lightmap_color` 与 `position_color_normal` 被移除；
  - 原版从 `25` 起不再读取旧云入口。独立旧云片元在格式 `25` 下自动迁往 `rendertype_clouds.fsh`；已退场程序及整套自定义阶段保留并警告。
- **`attributes` 字段移除**：
  - `ShaderInstance` 不再解析 core shader JSON 的 `"attributes"` 数组（新版由 `VertexFormat` 自动绑定），仍保留 `"attributes"` 的旧核心着色器 JSON 不会导致解析异常，但该字段已失去作用（直到 Format 36 才随程序定义统一收口清理）。

### 2.2 A/C 类：纯新增特性与无资源定义变更的重构（无需迁移）

- **宝库方块与 `vault_connection` 粒子**：属于全新游戏内容，不存在格式 24 的旧资产映射。经 `1.20.3` / `1.20.5` JAR 核对，复用的 `particles/enchant.json` 与 `particles/nautilus.json` 内容逐字节未变。
- **`HumanoidArmorLayer` / `HorseArmorLayer`**：虽然 `getArmorLocation` 从 `HumanoidArmorLayer` 移除并改由 `ArmorMaterial.Layer.texture(boolean)` 提供，但 `1.20.5` `ArmorMaterial$Layer`（`csg$a`）字节码实测仍严格生成 `textures/models/armor/<name>_layer_<1|2><suffix>.png`，装备贴图目录迁往 `entity/equipment/` 发生于后续 Format 37（`24w36a`）。
- **`LoomScreen` / `MapId` / `Hotbar.CODEC` / `Matrix4fStack` / `DebugSampleSubscriber`**：均为代码侧渲染矩阵、NBT 数据组件化或调试遥测逻辑，与资源包文件及语言键无关。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 / 证据来源 |
| :--- | :--- | :--- |
| [shaders-and-render-pipeline.md](shaders-and-render-pipeline.md) | `ShaderInstance` / `GameRenderer` / `LevelRenderer` 着色器管线改动、`1.20.3` vs `1.20.5` GLSL/JSON 实证、`Matrix4fStack` 22 文件清单与 `case 25` 实现剖析 | `ShaderInstance.java`、`GameRenderer.java`、`LevelRenderer.java`、`RenderStateShard.java`、`RenderType.java`、`Minecraft.java` 等 27 类；`1.20.3`/`1.20.5` JAR |
| [vault-components-and-engine.md](vault-components-and-engine.md) | `VaultRenderer` 与 `FlyTowardsPositionParticle`、数据组件（`MapId`/`ArmorMaterial.layers()`/`Hotbar.CODEC`）与远程采样图表明细 | `VaultRenderer.java`、`FlyTowardsPositionParticle.java`、`EnchantmentTableParticle.java`（删）、`HumanoidArmorLayer.java`、`MapRenderer.java`、`DebugSampleSubscriber.java` 等 34 类 |

---

## 4. 迁移实现对比与观察项

| 差异项 | 格式 24 (`24w04a`) | 格式 25 (`24w05a`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `24` | 节点 `25` | [`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 已收录 `25`，按节点进入 `case 25` | **已覆盖** |
| **原版云着色器入口** | `position_tex_color_normal` | `rendertype_clouds`；原版云不再请求旧路径 | [`Shader25Upgrades.handleCloudFragment`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L412-L461) 新增目标 `.fsh`，删除未使用的 `in vec4 normal;`；旧阶段由 `deleteRetiredVanillaStages` 删除 | **自动迁移（仅 `24 → 25`）**：仅要求白名单接口、未读 `normal` 且无伴随文件/过滤器/引用冲突；不满足则删旧阶段并告警 |
| **20 套活跃核心 `.fsh` 去掉 `normal`** | 配对 VSH 输出 `normal` | 配对 VSH 删除 `out vec4 normal;` | [`Shader25Upgrades.handleActiveCoreFragments`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L283-L389) 在确认不读 `normal`、无过滤器和自定义 VSH 配对时自动剥离 `in vec4 normal;` | **已自动适配**：无法剥离或读取 `normal`/自定义输入的保留并警告 |
| **`fog.glsl` 与 3 参数 `fog_distance` 阻断** | 3 参数 `fog_distance(mat4, vec3, int)` | 2 参数 `fog_distance(vec3, int)` | [`Shader25Upgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L157-L281) 删除缺 2 参数签名的 `fog.glsl`、含直接/本地导入 3 参数调用或损坏的活跃 `.vsh`/`.fsh` 及失效/级联 `.json` | **已防加载失败并告警**：消除 `GameRenderer.reloadShaders` 中止，让安全片元继续回退到原版顶点/雾实现 |
| **其余 `.vsh` / `light.glsl` / `IViewRotMat`** | `IViewRotMat`、归一化光照方向与旧世界空间 `Position` | 移除该 uniform 与预乘变换，位置改为相机相对世界空间 | 不机械重写坐标或光照数学，保留原文件并由 [`warnRetainedShaders`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L518-L542) 诊断警告 | **未自动迁移（保留+警告）**：两类文件仍有原版消费者（`light.glsl` 被活跃程序导入、`.vsh` 是作者自己的活跃程序），删掉会让原版实现接管却改变画面，只能提示作者按新坐标契约重写 |
| **核心程序 JSON `"attributes"`** | 读取数组；字段存在时才按 `VertexFormat` 绑定 | 不再读取，直接按 `VertexFormat` 绑定 | 保留旧 JSON 字段（若引用被删阶段或退役无源码阶段则删除失效 `.json`） | **无须仅为删除字段而迁移** |
| **无原版替代入口的程序** | `position_color_normal`、`position_tex_lightmap_color` | 原版移除这两套资源 | [`deleteRetiredVanillaStages`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L486-L507) 删除 `.json`/`.vsh`/`.fsh` 并警告 | **已按「无法消费即删」处理**：25 起没有管线入口，留着既不会被加载、也不会恢复画面 |
| **宝库方块与 `vault_connection` 粒子** | 不存在 | `VaultRenderer`、`Blocks.VAULT`、`ParticleTypes.VAULT_CONNECTION` | 不干预，交由原版默认资源兜底 | **完整（遵从红线 12）** |
| **盔甲材料层 / `MapId` / `Hotbar` / `Matrix4fStack` / 调试图表** | 旧实现 | `ArmorMaterial.layers()`（路径不变）、`MapId`、`Hotbar.CODEC`、`Matrix4fStack`、`DebugSampleSubscriber` | 无资产路径、JSON 或语言键格式变更 | **完整（零定义变更）** |

### 已覆盖与剩余验证

- [整包迁移回归](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat25UpgradeTest.java)（19 项单测）覆盖云片元迁移（含 tint/alpha/CRLF/overlay 保留与跨节点调用）、20 套核心 `.fsh` 的 `normal` 剥离、`fog.glsl`/`.vsh`（含 `rendertype_entity_glint.vsh`）/本地 `#moj_import`/级联 `.json` 的防加载失败删除、三套退役阶段 `.json`/`.vsh`/`.fsh` 的删除、读 `normal` 及自定义输入片元的删除告警、`light.glsl` 与受影响 `.vsh` 的保留告警、冲突拒绝及命名空间隔离。
- [`ModernDeadResourceCleanupTest`](../../../core/src/test/java/top/syshub/viarp/convert/ModernDeadResourceCleanupTest.java)（5 项单测）覆盖 85.0 旧文本变体、93.0 `#moj_import`、95.0 `map_color` tint、96.0 `text_background` 与 86.1/87.0/89.0 退役图集的删除行为，并断言无关文件与自定义命名空间不被误删。

- 运行时仍需用精确源快照与目标正式版对照普通云、精细云及精细云深度预通道，以及被删不兼容 `.vsh` 回退到原版顶点后的实机画面；转换器只检查当前包，无法验证客户端整个加载栈的资源依赖。
