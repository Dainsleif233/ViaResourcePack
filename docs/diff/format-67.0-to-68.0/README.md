# Format 67.0 → 68.0 源码级变更分析（25w35a → 25w36a）

> 依据 `refer/diff/67.0-68.0.patch`（20,940 行、301 文件：243 个修改 + 52 个新增 + 6 个删除、918 hunk、+6708/−4407，全部位于 `net/minecraft/client/`）。
> 版本锚点：本补丁没有改 `ReportEnvironment.java`，补丁内也不含任何版本号字面量，因此没有可引用的锚点；格式归属以 `refer/pack-version-changes.md:77`（`67.0->68.0: 25w35a->25w36a`）与 [04.md:84](../../research/resource-pack-versions/04.md) 为准。
> 资产复核：**已做**。从 Mojang 官方 version manifest 下载 25w35a、25w36a、25w36b 三个客户端 JAR，并逐个核对 sha1（25w35a `7a568fdd55454ef89f621562caf6c35e242c58c6`、25w36a `ae36ffc5291e78d5157346d4d6f275938baa9742`、25w36b `972af34ded92a5f6fa5b82c6a7a75119f38e864f`），按条目对 `assets/` 做全量比对。

## 核心结论

1. **本边界的 Java 补丁里没有任何资源包格式变化**：301 个文件全在 `net/minecraft/client/`；把补丁新增、删除两侧的字符串字面量各自去重后比较，`ns:path` 形式的资源 ID 集合完全相同，没有任何纹理／模型／字体／图集路径被改名或删除；补丁里也没有 JSON 字段读取的增删（`GsonHelper`／`JsonObject`／`Codec` 均无改动）。
2. **主线是粒子系统重构**：注册表与精灵集从 `ParticleEngine` 拆到新的 `ParticleResources`（[patch:12251-12637]），provider 改为构造期接收 `SpriteSet`，粒子按组批量上传（`ParticleGroup`／`QuadParticleGroup`／…）。`assets/<ns>/particles/<id>.json` 的加载路径（`FileToIdConverter.json("particles")`）与 schema（`{"textures": [...]}` → `ParticleDescription.fromJson`）都没有变，`MutableSpriteSet` 的取图公式逐字相同（旧 [patch:12109-12127] vs 新 [patch:12610-12637]）。
3. **第二个主题是 GUI／输入／Avatar 渲染的内部重构**（renderer 95、gui 83、input 7）：菜单改为提交节点与 record 事件，玩家渲染从 `PlayerRenderer`／`PlayerRenderState` 迁到 `AvatarRenderer`／`AvatarRenderState`，默认皮肤纹理路径不变（`textures/entity/player/{slim,wide}/<name>.png`，[patch:20734-20800]）。
4. **实体模型没有画布或 UV 布局变化**：全补丁没有 `LayerDefinition.create(...)` 的增删；`texOffs` 只改了盒体几何参数（6 删 6 增，UV 坐标不变），`LayerDefinitions.java` 也只给 husk 盔甲加了缩放（[patch:6793]）。
5. **68.0 的资源包语义变化只有着色器两项（JAR 已复核）**：原版删除了 `core/position_color_lightmap.{vsh,fsh}` 与 `core/position_color_tex_lightmap.{vsh,fsh}`，并把 `core/terrain.vsh` 的 `minecraft_sample_lightmap` 从纹素边界改为半纹素偏移（`uv / 256.0` → `(uv / 256.0) + 0.5 / 16.0`，见 [shaders-and-lightmap.md](shaders-and-lightmap.md#3-terrainvsh-的确切改动)）。前者在 25w35a 就已经没有入口（[04.md:100](../../research/resource-pack-versions/04.md) 称「未使用的着色器」），后者会改变覆盖该文件的包的 lightmap 采样。
6. **其余资产改动都不是迁移项**：25w35a → 25w36a 一共删除 4 个、新增 1 个、修改 28 个资产。除上述着色器外，新增的是 `textures/trims/color_palettes/copper_darker.png`，修改的是铜灯笼／铜火把／铜栏杆／铜火焰粒子贴图、8 个铜傀儡雕像 items、`atlases/{blocks,armor_trims}.json`、`lang/{en_us,deprecated}.json` 与 4 个 copper trim 模型，全部属新内容或原版美术更新（红线 12 不处理）。**25w36a → 25w36b 的 `assets/` 零变化**（1210 个改动全是 class 与 data）。
7. **当前实现已覆盖 68.0 的两项着色器变化**：`Shader68Upgrades` 删除 4 个无入口阶段并精确改写 `terrain.vsh` 的 lightmap 采样，单测 `ModernFormat68UpgradeTest` 覆盖；详见 §4。

## 1. 版本跃迁与文件分组

68.0 的格式区间是 25w36a → 25w36b（`refer/pack-version-changes.md:196`），本补丁是到达 68.0 的边界补丁（25w35a → 25w36a，`:77`）；25w36a → 25w36b 没有单独补丁，但 JAR 比对显示这一段没有资产变化。68.0 在 [04.md:84-102](../../research/resource-pack-versions/04.md) 记录的三类变化（视野外粒子剔除、粒子数据格式、着色器）里，只有着色器属于资源包。

301 个文件，以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| 渲染器 | 95 | `renderer/**`：方块实体渲染器与 render state、实体渲染、粒子上传、GUI 提交节点 |
| GUI | 83 | `gui/**`：各类 Screen、widget、输入组件 |
| 粒子 | 79 | `particle/**`：`ParticleResources`、`SpriteSet`、各 provider、粒子分组 |
| 模型 | 9 | `model/**`：Bell／CopperGolem／Guardian／Player／Cape／SpinAttack 模型、`LayerDefinitions`、`ModelPart`、`CubeDefinition` |
| 输入 | 7 | `input/**`：事件 record 与 `InputQuirks` |
| 多人 | 6 | `multiplayer/**`：`ClientPacketListener`、`ClientLevel`、`ServerData` 等 |
| 实体 | 4 | `entity/**`：`ClientAvatarEntity`／`ClientAvatarState`／`ClientMannequin` |
| 资源 | 3 | `resources/**`：`DefaultPlayerSkin`、`PlayerSkin`、`SkinManager` |
| 玩家 | 3 | `player/**`：`AbstractClientPlayer`、`LocalPlayer`、`RemotePlayer` |
| 动画 | 3 | `animation/**`：`AnimationChannel`、`Keyframe`、`KeyframeAnimation` |
| 声音 | 2 | `sounds/**`：`SoundEngine`、`SoundEngineExecutor` |
| 数据生成 | 1 | `data/models/BlockModelGenerators` |
| 根 | 6 | `KeyMapping`、`KeyboardHandler`、`Minecraft`、`MouseHandler`、`Options`、`ToggleKeyMapping` |

## 2. 变更分类与红线判定

| 变化 | 证据 | 红线判定 | 需要迁移 |
|---|---|---|---|
| 粒子注册表／精灵集拆到 `ParticleResources`，provider 构造期取 `SpriteSet` | [patch:11481-12637](particles-and-sprite-providers.md#1-particleengine-拆成-particleresources) | 不涉及旧包内容定义 | 否 |
| `assets/<ns>/particles/*.json` 的 schema 与加载路径 | [patch:12571-12610](particles-and-sprite-providers.md#2-粒子-json-的读取契约没变) | 无变化 | 否 |
| 粒子数据格式（`power`／`color`／`flash` 的 `color`） | [04.md:92-96](../../research/resource-pack-versions/04.md)、[patch:10284-10286] | 属 `ParticleOptions` 编解码（命令／网络／数据包），不是资源包 | 否 |
| 玩家视野外粒子不渲染 | [04.md:90](../../research/resource-pack-versions/04.md) | 渲染性能，与资源内容无关 | 否 |
| GUI／输入／方块实体渲染提交重构 | §1 分组、[gui-avatar-and-internals.md](gui-avatar-and-internals.md) | 内部重构，资源 ID 不变 | 否 |
| 玩家皮肤与 Avatar 渲染 | [patch:19803-20880](gui-avatar-and-internals.md#3-玩家皮肤与-avatar-渲染) | 纹理路径不变 | 否 |
| 实体模型盒体微调 | [patch:6793-6810](gui-avatar-and-internals.md#4-模型与-layerdefinitions) | 无画布／UV 变化 | 否 |
| 4 个 core 阶段被原版移除 | JAR 比对（§5 结论 5）、[04.md:100-101](../../research/resource-pack-versions/04.md) | 红线 13「删」：无消费者的资源删除 | **是（删除）** |
| `core/terrain.vsh` 的 lightmap UV 计算 | JAR 比对、[04.md:102](../../research/resource-pack-versions/04.md) | 红线 13「改」：旧表达式可精确等价改写 | **是（精确重写）** |
| 铜灯笼／铜火把／雕像／图集／语言等 28 个改动与 1 个新增 | JAR 比对 | 红线 12：新内容与原版美术更新 | 否 |

## 3. 子文档索引

| 文档 | 内容 |
|---|---|
| [particles-and-sprite-providers.md](particles-and-sprite-providers.md) | `ParticleEngine` → `ParticleResources` 的拆分、`SpriteSet`／provider 契约、粒子分组与上传、粒子 JSON 读取契约为何不变 |
| [shaders-and-lightmap.md](shaders-and-lightmap.md) | JAR 复核的 68.0 着色器资产变化、消费者分析、`terrain.vsh` 的确切改动与精确改写规则 |
| [gui-avatar-and-internals.md](gui-avatar-and-internals.md) | GUI／输入／多人／声音／动画的内部重构、玩家皮肤与 Avatar 渲染、模型盒体微调 |

## 4. 当前实现与完善方案

68.0 属于 `ModernPackUpgrades`（`ResourcePackUpgrader.java:57` 对 `major >= 65` 的节点统一分派到这里）。

### 4.1 现状核对

| 68.0 变化 | 当前处置 | 位置 | 判定 |
|---|---|---|---|
| `core/position_color_lightmap.{vsh,fsh}`、`core/position_color_tex_lightmap.{vsh,fsh}` 无消费者 | 存在才删，逐条告警 | [Shader68Upgrades.java:32-44](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader68Upgrades.java#L32-L44) | **已实现** |
| `core/terrain.vsh` 的 lightmap UV 半纹素偏移 | 精确改写旧表达式；已适配的不动，异形写法只告警 | [Shader68Upgrades.java:50-68](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader68Upgrades.java#L50-L68) | **已实现** |
| 粒子 JSON schema／路径 | 不需要处置 | [patch:12571-12610] | 已覆盖（无变化） |
| 粒子数据格式、视野外剔除、GUI／模型／皮肤、铜相关资产 | 不需要处置 | §2 | 已覆盖（无变化） |

`ModernPackUpgrades.apply` 现有的节点分支：65.0、68.0（`Shader68Upgrades`）、69.0、70.0、71.0、73.0、83.0、86.0／86.1／87.0、88.0、89.0、91.0、94.0、95.0、96.0、97.0；`ShaderBoundaryDiagnostics.inspect` 只对 85／93／96 调用，`warnUnsupportedExtensions` 在 65.0／69.0／75.0／84.0／88.0／97.1 调用。

`docs/research/migration-gaps.md` 的 68.0 行已记为「已实现」。

### 4.2 落地情况

| 动作 | 落点 | 状态 |
|---|---|---|
| 68.0 分支：删除原版命名空间下这 4 个阶段文件（存在才删，逐条告警，语义与 85／96 的「删掉让原版程序接管」一致） | `Shader68Upgrades.removeDeadStages`，由 [ModernPackUpgrades.java:66-67](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L66-L67) 的 68.0 分支调用 | 已落地 |
| 包内存在 `assets/minecraft/shaders/core/terrain.vsh` 时精确改写 `minecraft_sample_lightmap`：只替换完整旧表达式 `clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))` → `clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))`；已含新偏移视为已适配；其它写法只告警保留 | `Shader68Upgrades.migrateTerrainLightmap` | 已落地 |
| `ModernFormat68UpgradeTest`：4 个阶段被删且逐条告警；`terrain.vsh` 旧表达式被精确改写、已适配的不动、异形写法只告警；自定义命名空间不动；没有着色器时无变化 | [ModernFormat68UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat68UpgradeTest.java) | 已落地（6 用例） |
| 更新本 README §4 与 `docs/research/migration-gaps.md` 的 68.0 行 | 文档 | 已落地 |

验证命令：`JAVA_HOME=D:/Environments/Java/zulu25 ./gradlew test checkArchitecture`。

## 5. 观察项

1. **68.0 的格式区间与补丁区间不重合**：68.0 覆盖 25w36a → 25w36b（`refer/pack-version-changes.md:196`），可用的补丁是 25w35a → 25w36a（`:77`）。JAR 比对显示 25w36a → 25w36b 的 `assets/` 零变化，所以着色器证据不受这个错位影响。
2. **04.md 的 68.0 段并不穷尽资产变化**：JAR 比对还发现铜相关的贴图、items、图集、语言与 trim 模型改动。但这些是新增内容或原版美术更新（红线 12），不是旧包既有内容的定义变更，因此不影响迁移清单。
3. **粒子 provider 的构造期依赖**：`first()` 是新接口（[patch:13678-13687]），若某个粒子 JSON 的 `textures` 为空数组，`MutableSpriteSet.rebind` 不会被调用，使用 `first()` 的 provider 会在运行时失败；这与旧实现里空列表的失败方式一致，不是格式变化，但可作为贴图缺失诊断的补充线索。
4. **没有 66.0 → 67.0 的资料**：本目录索引在 65.2 → 66.0 之后直接跳到 67.0 → 68.0，缺口是既有的，不是本次遗漏。
