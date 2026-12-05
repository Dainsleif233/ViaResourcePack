# Format 59 → 60 源码级变更分析（25w18a → 25w19a）

> 依据 `refer/diff/59-60.patch`：68 文件 = 52 修改 + 14 新增 + 2 删除（`renderer/FogRenderer.java`、`resources/MobEffectTextureManager.java`），165 hunk，+1195/−729，全部位于 `net/minecraft/client/**`（不含 `assets/**`、字体与着色器源码，因此 GLSL 与声音事件的变化无法从补丁直接核对）。
> 版本锚点：`ReportEnvironment.java` 补丁 :1217-1229「25w18a」→「25w19a」；format 60 首发于 25w19a（`docs/research/resource-pack-versions/03.md:648`）。
> 快照比对：本机没有 25w18a / 25w19a 客户端 JAR，**未做资产差分**。资源包侧变化以 `docs/research/resource-pack-versions/03.md:648-674`（官方变更日志的 JAR 资产清单汇总）为准，并用补丁里的 Java 实现交叉验证；标注「待 JAR 复核」的条目需要拿到双端 JAR 后确认。

## 核心结论

1. **全景图改为立方体贴图，六面必须同为正方形且尺寸一致**（改）：`Screen` 的静态 `CubeMap`/`PanoramaRenderer` 移到 `GameRenderer`，六面 `panorama_{0..5}.png` 由六张独立 2D 纹理改为一张 6 层立方体贴图（`CubeMapTexture extends ReloadableTexture`，补丁 :3395-3488）。六面宽高只要有一个不一致，整张纹理就抛 `IOException` 加载失败（:3422）；不是正方形不报错，但立方体贴图按 UV 0..1 采样整个面，旧的非正方形图会被拉伸。原版全景截图固定渲染 4096×4096 再 4 倍降采样输出 1024×1024（:116-119、:157-158），可旁证原版资产是正方形。
2. **状态效果图集删除，精灵并入 GUI 图集**（挪 + 删）：`AtlasIds.MOB_EFFECTS` 与 `MobEffectTextureManager`（整个文件删除，:3584-3587）消失；GUI 图集的 vanilla 源是 `gui/sprites`（无前缀）+ `mob_effect`（前缀 `mob_effect/`，补丁 :47-55、:289、:349）；`Gui.getMobEffectSprite` 按 `id.withPrefix("mob_effect/")` 查 GUI 图集（:340-346、:977）。**`textures/mob_effect/*.png` 的文件路径本身不变**，只覆盖贴图的包无需改动；自带 `atlases/mob_effects.json` 的包才需要把这套定义并进 `atlases/gui.json`。
3. **雾 Uniform 块与 `include/fog.glsl` 全量重写**（改）：Fog UBO 从 `vec4 + int(FogShape) + 4×float` 变为 `vec4 + 6×float`（新 `FogData`：`environmentalStart`、`renderDistanceStart`、`environmentalEnd`、`renderDistanceEnd`、`skyEnd`、`cloudEnd`）；`FogStart/FogEnd` 改名为 `FogRenderDistanceStart/FogRenderDistanceEnd`，新增 `FogEnvironmentalStart/FogEnvironmentalEnd`，删除 `FogShape`；GLSL 侧 `linear_fog`/`linear_fog_fade`/`fog_distance` 消失，新增 `apply_fog`/`total_fog_value`/`linear_fog_value`/`fog_spherical_distance`/`fog_cylindrical_distance`（03.md:652-674）。52 起只删程序 JSON，着色器源码仍会被读取，覆写 `fog.glsl` 或调用旧 API 的阶段文件会编译失败。
4. **声音事件 `block.dried_ghast.hit` 移除**（删，03.md:648-650）：旧包 `sounds.json` 里该事件失去消费者；指向它的 OGG 若无人再引用也应删除。
5. **其余全部是引擎内部重构**：`GpuTexture`→`GpuTextureView` 的大范围机械替换、`Screenshot` 降采样参数、QuickPlay/GameConfig/Main 重构、`ClientLevel.voidDarknessOnsetRange`、`ClientPacketListener` 的 `isInterpolating` 取反修正、`KeyboardHandler` 的 summon 不再剥 `Dimension`、调试准星缩放 0.007→0.01 等。无资源路径或 Schema 变化。
6. **当前实现**：全景图正方形化与状态效果图集迁移两项已实现；雾/着色器与声音事件两项未处理。已实现的两项各有边界缺口（全景图遇 `.mcmeta` 直接放弃、旧 `mob_effects.json` 不删除、`gui.json` 冲突只告警），且格式 60 没有任何单元测试。见 §4。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，68 个文件按目录互斥分组：

| 分组 | 数量 | 内容 |
| --- | --- | --- |
| `renderer/` | 36 | `CubeMap`、`PanoramaRenderer`、`texture/CubeMapTexture`（新增）、`fog/**`（`FogRenderer` 移包 + `FogData` + `environment/*`）、`texture/*`、`pip/*`、`RenderPipelines`、`RenderStateShard`、`RenderType`、`SkyRenderer`、`CloudRenderer`、`LightTexture`、`WorldBorderRenderer` 等 |
| `gui/` | 20 | `Gui`、`GuiGraphics`、`GuiRenderer`、`render/*`（render state 与 pip 渲染器）、`font/*`、`screens/*`、`components/DebugScreenOverlay`、`contextualbar/*`、`toasts/*` |
| 根（`client/`） | 3 | `KeyboardHandler`、`Minecraft`、`Screenshot` |
| `multiplayer/` | 3 | `ClientLevel`、`ClientPacketListener`、`chat/report/ReportEnvironment` |
| `main/` | 2 | `GameConfig`、`Main` |
| `resources/` | 2 | `MobEffectTextureManager`（删除）、`model/AtlasIds` |
| `data/` | 1 | `AtlasProvider` |
| `quickplay/` | 1 | `QuickPlay` |

合计 36+20+3+3+2+2+1+1 = 68。

### 1.1 快照与资产差分

本机没有 25w18a / 25w19a 客户端 JAR，无法做 `assets/**` 的逐文件比对。补丁里能核实的原版资产事实：

- 全景图基础 ID 为 `textures/gui/title/background/panorama`，六面用后缀 `_0.png` … `_5.png` 读取；立方体贴图的层顺序是 `{_1, _3, _5, _4, _0, _2}`（`CubeMapTexture` 的 `SUFFIXES`，补丁 :3396）。
- 全景图纹理元数据被硬编码为 `TextureMetadataSection(true, false)`（blur=true、clamp=false，:3453），**每面自己的 `.mcmeta` 不再被读取**。
- GUI 图集的两个 vanilla 目录源：`gui/sprites`（前缀空）与 `mob_effect`（前缀 `mob_effect/`）。
- `mob_effects` 图集 ID 被删除；全补丁没有其它资源字面量的增删（全景图基础 ID 只是从 `Screen` 静态字段移到 `GameRenderer` 实例，路径不变）。

## 2 变更分类与红线 12–14 判定

### 2.1 全景图六面：改（尺寸规范化）

- 红线 12：全景图是旧包**已有**的内容，新版本改变了它的组织规范（六面必须是同尺寸正方形），属于必须迁移的「定义变更」。
- 红线 13 改：能改就改。旧图按 UV 0..1 铺满整个面，因此最忠实的迁移是把每面**独立**缩放（x、y 各自映射到正方形边），而不是加透明边距（加边距会让 UV 0..1 包含边距、画面变小）。
- 红线 14：只对当前节点做正方形化，不考虑后续版本是否又改回非正方形。

### 2.2 状态效果图集：挪 + 删

- 红线 13 挪：图集定义从 `atlases/mob_effects.json` 挪到 `atlases/gui.json`；目标已存在时删旧、不覆盖。
- 红线 13 删：旧图集 ID 在 60 已不注册，`mob_effects.json` 成为无消费者资源。
- `textures/mob_effect/*.png` 的路径不变，不需要移动。

### 2.3 雾与着色器：改（改不了就删）

- 红线 13 改：`include/fog.glsl` 的旧契约被整份替换。包若覆写了它，要么改成新契约，要么删除覆写回退原版；阶段文件里调用旧 API 的代码无法机械等价改写时，删除该文件让原版兜底。
- 不再考虑程序 JSON：52 起 `PostEffectUpgrades.removeDeadPrograms` 已删除 `shaders/core|post/*.json`。

### 2.4 声音事件：删

- 红线 13 删：`block.dried_ghast.hit` 事件被移除，对应的定义与无人引用的 OGG 一起删除。

### 2.5 零迁移项

`GpuTexture`→`GpuTextureView`、截图降采样、QuickPlay、雾环境类的拆分本身（只影响 UBO 的上传值）、`ClientLevel` 虚空黑暗范围、`ClientPacketListener` 修正、`KeyboardHandler` summon、准星缩放、`AbstractSignRenderer` 颜色换算、`ItemRenderer.clearModelIdentity`、`LightTexture.getTextureView`：全部是客户端内部实现，不改变资源路径、资源 Schema 或包内文件语义。

## 3 子文档索引

| 文档 | 覆盖 | 结论 |
| --- | --- | --- |
| [panorama-cube-map.md](panorama-cube-map.md) | 全景图 2D 六面 → 立方体贴图、渲染管线、截图路径 | 需正方形化；当前实现基本正确，`.mcmeta` 分支需修 |
| [mob-effect-atlas.md](mob-effect-atlas.md) | `mob_effects` 图集删除、GUI 图集合并、`MobEffectTextureManager` 删除 | 需迁移图集定义；当前实现有覆盖原版 GUI 源的风险 |
| [fog-and-shaders.md](fog-and-shaders.md) | Fog UBO 布局、`fog.glsl` 重写、对覆写阶段的连锁影响 | 未实现；需先取 JAR 证据 |
| [sounds-and-misc.md](sounds-and-misc.md) | `block.dried_ghast.hit` 移除、其余内部重构清单 | 声音事件未实现；其余零迁移 |

## 4 迁移实现对比

### 4.1 现状核对（迁移落地后）

| 60 的资源包侧变更 | 当前实现 | 判定 |
| --- | --- | --- |
| 全景图六面必须同尺寸正方形 | `PanoramaCubeMapUpgrade.upgrade` | 已实现；静态 `.mcmeta` 不再阻止正方形化（60 硬编码 blur/clamp），带 `animation` 的边车保留并告警 |
| 状态效果图集并入 GUI 图集 | `IntermediatePackUpgrades.migrateMobEffectsAtlas` | 已实现；合并进现有 `gui.json` 并去重，无 `gui.json` 时先写 60 的两个原版源，迁移后删除旧图集 |
| 雾 UBO / `fog.glsl` 重写 | `Shader60Upgrades` | 部分实现；旧契约的 `include/fog.glsl` 在没有其它源码引用时删除，阶段文件只告警；精确 API 重写仍需双端 JAR |
| `block.dried_ghast.hit` 移除 | `case 60` → `ClassicSoundUpgrades.migrateEvents(workspace, 60)` + `format-60-sound-events.tsv` | 已实现；目标列 `-` 表示移除，随后清理不再被任何保留事件引用的 OGG |
| 单元测试 | `IntermediateFormat60UpgradeTest`（14 用例） | 已实现 |

### 4.2 落地明细与剩余项

| 状态 | 项 | 位置 | 说明 |
| --- | --- | --- | --- |
| 已做 | 写出 `gui.json` 时保留原版 GUI 源 | `migrateMobEffectsAtlas` | 包提供 `gui.json` 时把迁移源追加去重进现有文件；没有 `gui.json` 时新文件先含 60 的两个原版源（`gui/sprites`、`mob_effect`）再列迁移源 |
| 已做 | 迁移成功后删除 `atlases/mob_effects.json` | 同上 | 60 已不注册该图集；源无法迁移或 `gui.json` 不可读时保留并告警 |
| 已做 | 全景图：静态 `.mcmeta` 不再阻止正方形化 | `PanoramaCubeMapUpgrade` | 60 的原版硬编码 blur/clamp、丢弃每面元数据；带 `animation` 的边车仍拦截（帧布局不能当单图重采样） |
| 已做 | 声音事件移除 + OGG 清理 | `ClassicSoundUpgrades` | 迁移表目标列 `-` 表示移除；随后删除只被该事件引用、不被任何保留事件引用的 OGG（含 event 类型的传递引用） |
| 已做 | 旧契约 `fog.glsl` 删除 + 阶段告警 | `Shader60Upgrades` | 只在没有任何其它源码引用旧 API 时删除；仍有引用时保留并告警，因为整套旧覆写可能自洽 |
| 待办 | 精确重写 fog 函数调用 / Fog 块 | `Shader60Upgrades` | 需 4.3 的双端 JAR 证据 |
| 待办 | 与格式 57 的 uniform 块缺口一起处理 | `Shader60Upgrades` / `PostEffectUpgrades` | 同一批阶段文件可能同时踩两个坑 |

### 4.3 证据前置

雾/着色器规则在写代码前需要：25w18a 与 25w19a 客户端 JAR 里的 `shaders/include/fog.glsl`、全部 import 它的 core 阶段文件（缺口表记 35 个），以及两版 `ShaderManager`/`GlslCompiler` 对 include 的解析行为。没有这份证据只能判断「会坏」，无法判断「怎么改」。

## 5 观察项

- 本边界补丁只有 Java 客户端源码，GLSL 与声音事件的全部结论来自 `03.md` 的 JAR 资产清单汇总，需要双端 JAR 复核。
- 全景图六面尺寸不一致时原版直接加载失败，迁移器不去猜公共尺寸是正确选择。
- 全景图纹理的静态 `.mcmeta` 在 60 被原版丢弃，保留边车文件不会有害；`animation` 边车仍会改变 PNG 的帧布局，因此继续拦截。
- `gui.json` 的目录源是「整个目录」，包只要不覆写 `gui.json`，新增/覆盖的 `textures/mob_effect/*.png` 就会自动进入 GUI 图集；这才是大多数包的真实情况。
- 52 之后程序 JSON 已删，雾相关的破坏全部落在 `.glsl/.vsh/.fsh` 源码上；格式 57 的 uniform 块缺口与 60 的 Fog 块改名叠加，同一批阶段文件可能同时踩两个坑。
- `case 60` 的测试已由 `IntermediateFormat60UpgradeTest` 覆盖（全景图、图集、着色器、声音 14 个用例）。
