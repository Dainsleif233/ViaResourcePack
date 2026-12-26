# 91.0 → 92.0：26.3-snapshot-3 → 26.3-snapshot-4

**结论先行**

本边界唯一的资源包定义契约变化是 OIT（order-independent transparency）着色器。`assets/minecraft` 从 11,395 个文件变成 11,397：新增 2 个 core 片元、删除 0、内容变化 16（6 个 OIT include、3 个 OIT core 片元（`entity.fsh`、`item.fsh`、`oit_composite.fsh`）、`lang/en_us.json`、`lang/deprecated.json`、1 个蘑菇架模型、4 张纯美术方块贴图）。92.0 删除了 `handleOpaquePartDiscards`，深度边界从「只写设备深度」变成「同时写 alpha 判定的不透明设备深度（w 通道）」，深度采样从 2 参改为 1 参并按 10 格阈值分段，吸收率公式与合成覆盖率阈值同步调整。

这些改动不是「效果略差」：92.0 的 `ShaderManager.apply` 会编译 `RenderPipelines.getStaticPipelines()` 返回的全部静态管线（OIT 管线也在其中），任何一个编译失败都会抛 `RuntimeException`（`Failed to load required shader programs`），整个资源重载失败。旧包只要覆写了上述任一 include 或 core 片元，就必须迁移或删除。

同一补丁里的 90 个 Java 文件则全部是引擎重构：OIT 管线集合收敛（删除 `*_OPAQUE_PARTS` 系列）、后处理对象化（`appliedPostEffects` 改为 `List<PostChain>`）、3D HUD 深度整合、`MipmappedTexture`（世界边界 forcefield 贴图）、输入法/调试界面/告示牌文本槽等。它们不改变任何资源文件的路径、字段或 schema。`lang/en_us.json` 从 8252 键变成 8259 键，删除 0 个键，语言文件无需迁移。

当前实现：`ModernPackUpgrades` 有 90.0、91.0 分支，没有 92 分支，92.0 目前是 pass-through；OIT 契约缺口尚未迁移（见 §4）。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 91.0 = 26.3-snapshot-3；客户端 JAR sha1 `50383a4ce84352142b77b10fff8122e3103db661`，40,572,975 B；pack_version resource 91.0 / data 110.0；build_time 2026-07-07T12:00:55Z |
| 右端 | 92.0 = 26.3-snapshot-4；客户端 JAR sha1 `0302cf8dc4ef09afd7d30ece7f64aa799efd5de4`，40,683,890 B；pack_version resource 92.0 / data 111.0；build_time 2026-07-16T13:57:25Z |
| 源码补丁 | `refer/diff/91.0-92.0.patch`：5,147 行，90 文件 = 85 改 + 4 增 + 1 删，310 hunk，+1,134/−963，全部在 `net/minecraft/client/**`；没有 `ReportEnvironment` 版本串锚点，边界由两端 JAR 内 `version.json` 确认 |
| JAR 差分 | assets/ 11,395 → 11,397（+2 / −0 / 16 改）；同一快照 data 侧还有 number_provider 等数据包内容变化，与资源包无关 |

## 2. 补丁在改什么（90 个 Java 文件）

按目录分组，文件互斥、合计 90：

| 组 | 文件数 | 内容 |
|----|--------|------|
| 渲染管线、OIT、后处理与纹理/几何 | 31 | `RenderPipelines`、`RenderType`、`RenderSetup`、`PreparedRenderType`、`RenderTypes`、`GameRenderer`、`LevelRenderer`、`LevelTargetBundle`、`LevelEventHandler`、`PostChain`、`DebugCrosshairRenderer`、`WorldBorderRenderer`、`SubmitNodeCollection`、`SubmitNodeStorage`、`OrderedSubmitNodeCollector`、`FeatureRenderDispatcher`、`ItemFeatureRenderer`、`ItemStackRenderState`、`CuboidItemModelWrapper`、`MissingItemModel`、`LevelExtractor`、`GameRenderState`、`CameraRenderState`、`LevelRenderState`、`GlobalSettingsUniform`、`AbstractSignRenderer`、`MipmappedTexture`（新）、`ReloadableTexture`、`GuiProfilerChartRenderState`、`PictureInPictureRenderState`、`ItemQuads`（新） |
| GUI、输入与调试界面 | 43 | `Gui`、`GuiGraphicsExtractor`、`Hud`、`Screen`、`WinScreen`、`ChatScreen`、各容器/GUI 屏、`EditBox`、`MultiLineEditBox`、`IMEPreeditOverlay`、`TextFieldHelper`、`KeyEvent`、`PreeditEvent`、`InputQuirks`、`InputWithModifiers`、`DebugScreenOverlay`、`DebugEntry*`、`DebugOptionsScreen`、`AbstractDebugChart`、`ProfilerPieChart`、`ContainerEventHandler`、`AbstractWidget`/`KeyBinds*` 等 |
| 粒子与实体模型 | 4 | `ParticleResources`、`EmissiveRisingParticle`（新）、`SoulParticle`（删）、`DrownedModel` |
| 多人、玩家与相机 | 6 | `ClientConfigurationPacketListenerImpl`、`ClientLevel`、`ClientPacketListener`、`MultiPlayerGameMode`、`LocalPlayer`、`Camera` |
| 客户端外壳与选项 | 6 | `KeyMapping`、`KeyboardHandler`、`Minecraft`、`MouseHandler`、`Options`、`ToggleKeyMapping` |
| 合计 | 90 | |

## 3. 资源包语义变更

### 3.1 C 类：OIT 着色器契约（必须处理）

| 文件 | 91.0 | 92.0 | 旧包覆写的后果 |
|------|------|------|------------------|
| `shaders/include/oit.glsl` | 定义 `handleOpaquePartDiscards(float)`；alpha-only 阶段调用 `calculateDepthBounds(deviceDepth)` | 删除该函数；改为 `calculateDepthBounds(deviceDepth, alpha)` | 旧 `oit.glsl` + 新 `oit_depth_bounds.glsl`：1 参调用对 2 参定义 → 编译失败 |
| `shaders/include/oit_depth_bounds.glsl` | `calculateDepthBounds(float deviceDepth)`，`fragColor.w = 0.0` | `calculateDepthBounds(float fragmentDeviceDepth, float alpha)`，`w = alpha > 0.99 ? deviceDepth : 0.0` | 旧定义 + 新 `oit.glsl`：2 参调用对 1 参定义 → 编译失败 |
| `shaders/include/oit_depth_sample.glsl` | `normalizeDepth(float depth, float transmittance)`，从 `.xy` 取边界 | `normalizeDepth(float fragmentDeviceDepth)`，从 `rgba` 取边界并按 10 格阈值分段 | 旧定义 + 新 `oit_sample.glsl`/`oit_add_transmittance.glsl`：1 参调用对 2 参定义 → 编译失败 |
| `shaders/include/oit_sample.glsl`、`oit_add_transmittance.glsl` | 调用 `normalizeDepth(gl_FragCoord.z, transmittance)` | 调用 `normalizeDepth(gl_FragCoord.z)` | 旧调用 + 新 `oit_depth_sample.glsl`：2 参调用对 1 参定义 → 编译失败 |
| `shaders/include/oit_common.glsl` | `toAbsorbance = max(-log(max(t, 0.00001)), -0.1)`；无 `OIT_FULLY_OPAQUE_*` 常量 | `clamp(-log(t), 0, 4.0)`；新增 `OIT_FULLY_OPAQUE_ALPHA = 0.99`、`OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE = 0.02` | 旧 `oit_common` + 新 `oit_depth_bounds`/`oit_composite`：缺常量 → 编译失败 |
| `shaders/core/entity.fsh`、`item.fsh` | 各调用一次 `handleOpaquePartDiscards(color.a);` | 调用已删除 | 旧片元 + 新 `oit.glsl`：函数未定义 → 编译失败 |
| `shaders/core/oit_composite.fsh` | `coverage = 1.0 - sampledTransmittance` | 用 `OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE` 阈值判断 | 可编译；效果差异 |
| `shaders/core/integrate_depth.fsh`（新） | — | 新片元：把 `InSampler` 的深度写回 `gl_FragDepth`（3D HUD 深度合回） | 原版新增，红线 12 不补齐 |
| `shaders/core/oit_depth_bounds_cull.fsh`（新） | — | 新片元：读深度边界拷贝，输出最近边界与不透明深度 | 原版新增，红线 12 不补齐 |

详细逐段对照、失败模式与迁移算法见 [oit-shader-contract.md](oit-shader-contract.md)。

### 3.2 B 类：forcefield 贴图的 mipmap

`WorldBorderRenderer` 在构造时注册 `new MipmappedTexture(FORCEFIELD_LOCATION, 4)`（补丁 :4452）。贴图路径仍是 `textures/misc/forcefield.png`，作者覆写继续生效；mip 由引擎在加载后生成，`.mcmeta` 的 `blur`/`clamp` 仍经 `TextureContents` 读取。这是引擎侧采样方式变化，没有资源文件需要迁移。

### 3.3 无资源语义的引擎重构

- OIT 管线集合收敛：删除 `OIT_OPAQUE_PARTS_THRESHOLD` 定义与 8 个 `*_OPAQUE_PARTS` 管线（补丁 :4145 起），`RenderSetup`/`PreparedRenderType`/`RenderType` 同步删除 `opaquePartsPipeline` 与 `bothSolidAndTranslucent()`。
- 后处理对象化：`appliedPostEffects` 改为 `List<PostChain>`（补丁 :3354-3355），`PostChain` 新增 `id` 字段；`preparePostEffects()` 移到 `renderLevel` 之前、`applyPostEffects()` 之后。
- 深度一致性：`hud3DTarget`（D32_FLOAT，补丁 :3346/:3363）、`always_on_top_depth`（:3845）、`depth_bounds_copy`（:3831）与 `executeDepthBoundsCull()`；`LevelRenderer.render` 去掉 `DeltaTracker`/`modelViewMatrix`，新增 `consistentDepthRequired`。
- 物品渲染：新增 `ItemQuads` record（all/solid/translucent），按 `materialInfo().itemRenderType().hasBlending()` 分组；`ItemStackRenderState`、`CuboidItemModelWrapper`、`MissingItemModel` 同步。
- 粒子：`SoulParticle` 删除，新增 `EmissiveRisingParticle`（`RisingParticle` 子类）；SOUL 的 Provider 改为 `EmissiveRisingParticle.Provider`，SCULK_SOUL 行文本不变但 `EmissiveProvider` 随之换类；粒子 id 与 sprite 集不变，`particles/*.json` 不变。
- 告示牌：`boolean isFrontText` 改为 `SignTextSlot.FRONT/BACK`；`textures/gui/signs/<wood>.png` 与 `textures/gui/hanging_signs/<wood>.png` 路径不变。
- 输入法、键位、调试界面、`DrownedModel` 手臂姿势、多人/客户端状态提取：纯 Java 内部重构。

### 3.4 零影响项

- `lang/en_us.json`：8252 → 8259 键，+7 / −0 / 32 改（纯语法与大小写润色）⇒ 没有删除键，旧包的语言键都还有消费方。
- `lang/deprecated.json`：只有 `removed` 数组变化，末尾多出 `options.rawMouseInput`；它由原版加载，不是资源包格式。
- `models/block/shelf_mushroom_stage0.json`：重新排版、textures 值改成全限定名、display 变换数值调整；没有 schema 变化。
- 4 张方块贴图（hay_block_side、poplar_door_top、poplar_hanging_sign、poplar_log_top）：纯美术。

## 4. 迁移实现对比与结论

### 4.1 当前实现

- `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:19-24` 的 `FORMATS` 已含 92。
- `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java` 有 90.0、91.0 与 92.0 分支（92.0 → `Shader92Upgrades.apply`）。
- 90.0 的 `Shader90Upgrades` 注入的 OIT 骨架在 92 仍有效：`executeAlphaOnlyPhase(float, float)` 与 `sampleColorForAccumulation(vec4)` 的签名本边界未变。
- 91.0 的 `Shader91Upgrades` 处理了深度边界目标 RGBA32、`oit_depth_bounds.glsl` 输出 vec4（w 写 0.0）与 `oit_composite.fsh` 读 `.b`；92 的 2 参 `calculateDepthBounds`、1 参 `normalizeDepth`、w 通道不透明深度、`handleOpaquePartDiscards` 删除、分段精度、吸收率/覆盖率阈值由 92.0 分支的 `Shader92Upgrades` 处理（见 §4.2）。

### 4.2 落地

| 92.0 变更 | 资源包侧影响 | 项目实现 | 结论 |
|-----------|--------------|----------|------|
| 深度边界 2 参 + w 通道 | 覆写 include 的旧包编译失败 | `Shader92Upgrades.migrateDepthBounds`；无法改写的删除并告警 | 已实现 |
| `normalizeDepth` 1 参 + 10 格分段 | 覆写 include 的旧包编译失败 | `migrateDepthSample` + `migrateDepthCallers` | 已实现 |
| 删除 `handleOpaquePartDiscards` | 覆写 entity/item 片元的旧包编译失败 | `removeOpaquePartDiscards` + 末尾自检 | 已实现 |
| `toAbsorbance`、合成覆盖率阈值 | 可编译，效果差异 | `migrateCommon` / `migrateComposite`；自定义公式保留并告警 | 已实现 |
| 新增 `integrate_depth.fsh`、`oit_depth_bounds_cull.fsh` | 无（原版新增） | 不创建 | 符合红线 12 |
| OIT 管线集合、后处理对象化、3D HUD 深度 | 无文件语义 | 引擎侧 | 无需迁移 |
| forcefield mipmap、粒子/告示牌/输入界面 | 无文件语义 | 引擎侧 | 无需迁移 |

### 4.3 迁移方案（已落地）

新增 92.0 分支，由 `Shader92Upgrades` 处理 OIT 契约（只碰原版命名空间 `assets/minecraft/shaders/**`）：

1. **精确改写**（能等价迁移的必须迁移）：`normalizeDepth(<expr>, <expr>)` 丢弃第二参；`oit.glsl` 内 `calculateDepthBounds(deviceDepth)` 补 `alpha`；`oit_common.glsl` 的旧 `toAbsorbance` 函数体替换并把两个新常量补进文件；`oit_depth_bounds.glsl` 的旧 1 参函数体替换为 2 参版本；`oit_depth_sample.glsl` 的旧 2 参函数体替换为 1 参分段版本；`oit_composite.fsh` 的 coverage 表达式替换；`core/entity.fsh`、`item.fsh` 删除 `handleOpaquePartDiscards(...)` 调用行。
2. **保留并告警**：作者自定义的 `toAbsorbance` 公式等「仍可编译、只是效果不同」的内容。
3. **删除并告警**（红线 13）：改写后仍保留旧 arity 的定义/调用（2 参 `normalizeDepth`、1 参 `calculateDepthBounds`）、无法判断 alpha 上下文的 `oit.glsl`、以及自检不通过的其他 OIT include；删除后由原版文件接管，避免整包加载失败。
4. **自检**：所有包内 OIT include 的 `normalizeDepth`/`calculateDepthBounds` 定义与调用都必须符合 92 的 arity，core 片元不得再调用 `handleOpaquePartDiscards`；不通过的文件按第 3 条处理。
5. **不做**：不创建两个新 core 片元；不重做 91 已完成的 vec4/composite 迁移；自定义命名空间不读、不改、不告警。

具体替换表、顺序与边界见 [oit-shader-contract.md §8](oit-shader-contract.md)。实现见 [Shader92Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader92Upgrades.java)，测试见 [ModernFormat92UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat92UpgradeTest.java)。

### 4.4 测试（`ModernFormat92UpgradeTest`，8 个用例）

- `migratesTheWholeLegacyOitChain`：全套 91 版 OIT include + entity/item 片元 + composite → 全部满足契约且无 92 告警（成功迁移保持安静，红线 15）。
- `deletesAnOitIncludeThatCannotBeMigrated`：自定义 2 参 `normalizeDepth` → 删除 + 告警。
- `deletesCoreFragmentThatStillCallsTheRemovedFunction`：片元里残留旧调用 → 删除 + 告警。
- `deletesLeftoverOldArityCallsAnywhereInTheOitTree`：自检兜住任意文件的旧 arity 调用；注释里的示例不算。
- `keepsCustomAbsorbanceWithAWarning`：自定义 `toAbsorbance` 保留并告警，常量照样补齐。
- `leavesAdaptedOitShadersAlone`：已是 92 写法 → 不动、不告警。
- `leavesCustomNamespaceShadersAlone`：`assets/mypack/**` 不动、不告警。
- `leavesPackUntouchedWithoutShaderOverrides`：没有着色器覆写的包不产生 92 告警。

## 5. 观察项

1. `docs/research/migration-gaps.md` 的 92.0 行原先写着 `OIT_ALWAYS_WRITE_DEPTH`；两个 JAR 的全部类常量池和全部着色器源都 0 命中，已删除该说法并改为 OIT 契约描述。
2. 91.0 → 92.0 的源码补丁没有 `ReportEnvironment` 版本串锚点，版本边界只能由 JAR 内 `version.json` 与 sha1 锚定。
3. 91.0 的 OIT 接线与 92.0 的 `oit_depth_bounds_cull.fsh` 是连续演进：实施 92 时不要把 91 已落地的 RGBA32 目标、vec4 输出、composite 读 `.b` 再算一遍。
4. 92 的着色器源码不在 Java 补丁里，证据来自两端客户端 JAR 的 assets 差分与 shader 源文件本身。
