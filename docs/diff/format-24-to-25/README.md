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
   - `PackFormatHistory.FORMATS` 已包含节点 `25`；[`IntermediatePackUpgrades`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L78-L82) 的 `case 25` 通过 `warnAssets(..., "/shaders/")` 保留着色器原文件并发出统一人工复核警告，**符合「不自动猜测改写 GLSL」原则与红线 12**；
   - **待完善项**：目前尚无覆盖 `case 25` 的单元测试；`case 25` 源码注释误将 `24w05a` 写作 `24w04a`；`warnAssets` 仅在全包首个 `/shaders/` 命中时触发单条泛化警告，未区分任意命名空间自定义目录与受影响的 `minecraft:shaders/{core,include}/`（亦未单列云着色器改名或 `fog_distance` 签名提示）。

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
- **ABI 变更（无法机械修补）**：
  - `ShaderInstance` 移除 `IViewRotMat` 后，原版 16 组实体/附魔光效/文本/拴绳/闪电核心着色器改用直接传入的世界空间 `Position`，且 `include/fog.glsl` 的 `fog_distance` 去掉了第 1 个 `mat4 modelViewMat` 参数；`include/light.glsl` 中的 `minecraft_mix_light` 也移除了多余的 `normalize(lightDir0/1)`；
  - 若旧资源包覆写了这些核心 `.vsh` 并继续按 3 参数调用原版 `fog_distance(ModelViewMat, ...)`，或在其中假定 `IViewRotMat` 非零、光照方向经视图矩阵预乘，直接透传会导致 GLSL 编译报错或雾效/光照错误；但由于涉及自定义坐标空间与矩阵数学，模组不能自动重写任意 GLSL。
- **入口弃用与替换**：
  - `position_tex_color_normal`（原用于云渲染）被 `rendertype_clouds` 取代；`position_tex_lightmap_color` 与 `position_color_normal` 被移除；
  - 旧包覆写的 `position_tex_color_normal.*` 将在 `25+` 上对云渲染静默失效。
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
| **格式路由节点** | 节点 `24` | 节点 `25` | [`PackFormatHistory.FORMATS`](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 已收录 `25`，按节点进入 `case 25` | **已覆盖** |
| **着色器 uniform / `fog_distance` / 云入口变更** | `IViewRotMat`、3 参数 `fog_distance`、`position_tex_color_normal` 云渲染 | 移除 `IViewRotMat` 与 `"attributes"`、2 参数 `fog_distance`、新增 `rendertype_clouds` 并移除 `position_tex_{color_normal,lightmap_color}` | [`IntermediatePackUpgrades`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L78-L82) `case 25` 调用 `warnAssets(..., "/shaders/")` 原样保留并警告 | **策略正确（缺单测与细化观察）** |
| **宝库方块与 `vault_connection` 粒子** | 不存在 | `VaultRenderer`、`Blocks.VAULT`、`ParticleTypes.VAULT_CONNECTION` | 不干预，交由原版默认资源兜底 | **完整（遵从红线 12）** |
| **盔甲材料层 / `MapId` / `Hotbar` / `Matrix4fStack` / 调试图表** | 旧实现 | `ArmorMaterial.layers()`（路径不变）、`MapId`、`Hotbar.CODEC`、`Matrix4fStack`、`DebugSampleSubscriber` | 无资产路径、JSON 或语言键格式变更 | **完整（零定义变更）** |

### 对比审出的可改进细节（非功能错误）

1. **测试覆盖空白**：`src/test/java/top/syshub/viarp/convert/` 目前没有针对 `case 25` 的单元测试（例如验证含 `assets/minecraft/shaders/...` 时保留原文件并产出 `Format 25` 告警、不含着色器时无告警）。
2. **源码注释版本笔误**：[`IntermediatePackUpgrades.java:79`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L79) 注释写为 `// 24w04a 移除 IViewRotMat`（沿用了 [modern-pack-formats.md](../../research/modern-pack-formats.md#L42) 的标法），按 [02.md](../../research/resource-pack-versions/02.md#L27-L41) 与 [pack-version-changes.md](../../../refer/pack-version-changes.md#L151-L152) 实际对应快照为 **`24w05a`**（`24w04a` 仍为 Format 24）。
3. **诊断范围与粒度较粗**：`warnAssets(workspace, 25, ..., "/shaders/")` 会命中任意命名空间下的 `shaders/` 并在首个文件即返回单条泛化警告（同类现象见 `case 36` / `case 52`），未对 `assets/minecraft/shaders/` 收敛命名空间，也未针对已被替换的 `position_tex_color_normal`（改由 `rendertype_clouds` 接管）或 `fog_distance` 签名变化提供更细线索；且 [migration-gaps.md](../../research/migration-gaps.md#L19-L30) 的 B 类着色器表暂未补列 `25` 节点（仅列于 [9 个只警告节点表第 94 行](../../research/migration-gaps.md#L94)，且该行源码行号仍写作 `:71-75` 而非当前的 `#L78-L82`）。
