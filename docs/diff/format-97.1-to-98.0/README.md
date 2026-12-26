# 97.1 → 98.0：26.3 Pre-Release 1 → 26.4 Snapshot 1

本目录是对 `refer/diff/97.1-98.0.patch` 的源码级分析：这个节点改变了哪些资源包契约、旧包会怎样坏、当前实现够不够。版本边界不靠补丁里的版本串（本补丁没有 ReportEnvironment），而是以两个客户端 JAR 内的 `version.json` 为准：

- 97.1 = 26.3 Pre-Release 1：`pack_version` resource 97.1 / data 119.0，world 5017，protocol 1073742157；客户端 JAR sha1 `32cf188ffc8c6a4143e74b1dcc689267566d73fb`（41,470,782 B）。
- 98.0 = 26.4 Snapshot 1：resource 98.0 / data 122.0，world 5119，protocol 1073742163；客户端 JAR sha1 `99dea8ec5ae3c5adc7d246061a90960e7d8441c3`（41,549,885 B）。

补丁规模：2587 行、75 个文件（73 改 + 2 增）、159 个 hunk、+709/−326，全部在 `net/minecraft/client/`。

## 核心结论

1. **唯一影响旧资源包的契约变化是 OIT 着色器 ABI**：Java 注入的宏从 `OIT_WAVELET_RANK` / `OIT_COEFF_COUNT` / `OIT_COEFF_ATTACHMENT_COUNT` 改为 `OIT_NUMBER_OF_DEPTH_BINS` / `OIT_TRANSMITTANCE_TARGET_COUNT`，include 内部从「小波系数累积」改为「深度分箱」，采样 uniform 从 `Coeff0`/`Coeff1` 改名为 `Bins0`/`Bins1`。按旧 ABI 写的包内覆写要么引用未定义宏而编译失败，要么静默读不到 uniform。详见 [oit-and-shader-includes.md](oit-and-shader-includes.md)。
2. **其余 27 个资产变化都不需要迁移**：17 个 include 加了 `#ifndef` 防重入守卫（其中 4 个另有 OIT 语义改动）；`gui`/`position_tex_color` 四个核心着色器把内联 uniform 块换成 include（成员与顺序不变）；`post/bits.fsh` 的马赛克量化改写；两个稻草床模型删掉 `gui_light`（98.0 的 `CuboidModel$Deserializer` 仍读取该字段）；`snow_height2` 增加一个底面元素；语言键 +3；沙漠神殿地图 1 个像素重绘。
3. **Java 侧没有资源包路径、字段或 Schema 变化**：主体是把 renderpearl 的 `RenderPipeline`/`VertexFormat` 搬到 blaze3d、把服务端资源包下载队列从 `net.minecraft.server.packs` 搬到 `client.resources.server` 并新增缓存清理、`ServerAddress` 支持 `?query` 与 `user@` 前缀、染料颜色改用 `ColorCollection`。

## 1. 补丁在改什么

| 分组 | 文件数 | 代表文件 | 改动 |
| --- | --- | --- | --- |
| renderer | 39 | `LevelRenderer`、`RenderPipelines`、`ShaderManager`、`PostChain`、`EquipmentLayerRenderer`、`AbstractSignRenderer`、`PathfindingRenderer` | OIT 深度分箱（宏、uniform 名、算法）；`RenderPipeline`/`VertexFormat` 从 renderpearl 迁到 blaze3d；OIT 透射目标数固定为 2；装备层渲染返回下一个 order；狼甲裂纹用返回的 order；调试路径渲染显示 stuck countdown |
| gui | 14 | `GuiGraphicsExtractor`、`NowPlayingToast`、`AbstractSignEditScreen`、`LoomScreen`、字体类 | 主要是 import 迁移；告示牌/织布机/音乐提示改用 `ColorCollection` 取色 |
| resources | 8 | `ItemModelGenerator`、`DownloadCacheCleaner`（新）、`DownloadQueue`（新）、`DownloadedPackSource`、`RidingEntitySoundInstance` | 服务端资源包下载队列迁到 `client.resources.server` 并加缓存目录清理（最多保留 20 个文件、写 `log.json`）；物品生成模型的侧面 UV 收缩 0.1 → 0.01、侧面按连续段合并、正反面 z 内缩 0.01；骑乘音效带 ridingSoundId |
| multiplayer | 7 | `ServerAddress`、`ServerStatusPinger`、`ClientPacketListener`、`ClientLevel` | `ServerAddress` 携带 `QueryProperties`（`host?query`、`user@host`）；连接改传 `ServerConnectionDetails`；`ClientLevel` 去掉 biomeZoomSeed |
| particle | 2 | `FireworkParticles`、`SingleQuadParticle` | 默认烟花色改用 `FireworkExplosion.DEFAULT_COLOR_TINTS`；import 迁移 |
| player | 1 | `LocalPlayer` | 骑乘音效 id；`addDeltaMovement` |
| color | 1 | `ColorLerper` | 染料颜色改用 `ColorCollection` |
| 根 | 3 | `Minecraft`、`Options`、`PreferredGraphicsApi` | Vulkan 后端默认尝试顺序与上一次启动异常的处理删除；登录时发送 `ModListPayload` |

## 1.1 资产差分

两个 JAR 的 `assets/` 条目 11604 → 11604：新增 0、删除 0、变更 28。

| 资产 | 变化 | 处置 |
| --- | --- | --- |
| `shaders/include/*.glsl`（17 个） | 都加了 `#ifndef MINECRAFT_*_GLSL` 防重入守卫；`oit_common`、`oit_add_transmittance`、`oit_sample`、`oit` 另有语义改动 | 见子文档；只有 OIT 契约需要迁移 |
| `shaders/core/gui.vsh/.fsh`、`position_tex_color.vsh/.fsh` | 内联的 `DynamicTransforms`/`Projection` 块改为 `#include <minecraft:...>`；成员与顺序不变 | 不迁移 |
| `shaders/post/bits.fsh` | 马赛克取样从 `fract` 改为 `floor` 量化，色度计算改写 | 不迁移（无契约变化） |
| `models/block/snow_height2.json` | 新增一个 `from`/`to` 反转的底面元素，带 `shade_direction_override: "down"` | 不迁移（原版内容） |
| `models/block/straw_bed_foot.json`、`straw_bed_head.json` | 删除 `"gui_light": "front"` | 不迁移（字段仍被读取） |
| `lang/en_us.json` | 8559 → 8562 键：+3（`multiplayer.disconnect.rejected`、`narration.tab_navigation.mac.usage`、`options.graphicsApi.vulkanNonExperimental`），4 条文案改写 | 不迁移（增） |
| `lang/deprecated.json` | `removed` +2（`options.graphicsApi.tooltip.vulkan`、`options.graphicsApi.vulkan`），`renamed` +6（`command.compute.result.*`） | 不迁移 |
| `textures/item/desert_pyramid_map.png` | 16×16 调色板图，1 个像素变化 | 不迁移（原版美术） |

## 2. 分类与红线

| 变化 | 类别 | 处置 | 依据 |
| --- | --- | --- | --- |
| OIT 宏/uniform/算法重写 | 改（ABI 重写） | 能等价改的改（`OIT_NUMBER_OF_DEPTH_BINS` 声明），不能等价改的删除旧覆写并说明 | 红线 13、15 |
| include 防重入守卫 | 零影响 | 不处理 | 红线 12 |
| 核心着色器内联块 → include | 零影响（成员集合、顺序、std140 布局不变） | 不处理 | 红线 12 |
| `post/bits.fsh` 算法 | 零影响（包覆写仍是自己的实现） | 不处理 | 红线 12 |
| 稻草床删 `gui_light` | 零影响（98.0 仍读取该字段） | 不处理 | 红线 12 |
| `snow_height2` 新元素 | 原版内容变化 | 不处理，交原版默认 | 红线 12 |
| 语言键、地图贴图 | 增 / 原版美术 | 不处理 | 红线 12 |
| Java 重构（renderpearl→blaze3d、下载队列、ServerAddress、ColorCollection） | 零影响 | 不处理 | 红线 12 |

## 3. 子文档索引

- [oit-and-shader-includes.md](oit-and-shader-includes.md)：OIT 宏/uniform/算法的前后契约、旧覆写的失败模式、逐文件迁移判定，以及 include 守卫、核心着色器 include 化与 `bits.fsh` 的说明。

## 4. 当前实现对比

| 位置 | 现状 |
| --- | --- |
| `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java`（98.0 分支） | `major == 98 && minor == 0` → `Shader98Upgrades.apply(workspace)`（97.0 之后）。 |
| `core/src/main/java/top/syshub/viarp/convert/modern/Shader98Upgrades.java` | 只扫 `assets/minecraft/shaders/**` 的 `.vsh/.fsh/.glsl`：删掉重复的 `OIT_NUMBER_OF_DEPTH_BINS` 声明；引用旧系数 ABI 的覆写整份删除并告警。 |
| `core/src/test/java/top/syshub/viarp/convert/ModernFormat98UpgradeTest.java` | 11 例：声明删除（`const`/`#define`）、自定义箱数告警、旧 include 删除、新形式保留、只用宏的文件保留、空覆写删除、注释不算、自定义命名空间不动、CRLF 保留。 |
| `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:15` | `LAST_CLIENT_TARGET = PackFormat.of(97, 1)` 未改：运行时仍以 97.1 为上限，98.0 规则在支持范围前移时生效。`PackFormatHistoryTest` 明确断言 `route(97.1, 98)` 抛错，提升上限属运行时支持范围决定。 |
| `docs/research/migration-gaps.md`（98.0 行） | 已改为「已实现（…Shader98Upgrades…）」。 |

### 4.1 结论

**已完善。** `Shader98Upgrades` 处理 98.0 的 OIT ABI：`oit_common.glsl` 里的 `OIT_NUMBER_OF_DEPTH_BINS` 声明（`const int` 或 `#define`，取值等价于 8 时静默，其它值告警）被删除，作者其余内容与 CRLF 原样保留；仍引用 `OIT_WAVELET_RANK`/`OIT_COEFF_COUNT`/`OIT_COEFF_ATTACHMENT_COUNT`/`Coeff0..3` 的覆写在去注释后判定为旧 ABI，整份删除并告警（算法已改为深度分箱，无法等价改名）；已经是 `Bins0..3`/`OIT_TRANSMITTANCE_TARGET_COUNT` 的覆写、只使用 `OIT_NUMBER_OF_DEPTH_BINS` 的文件、以及只改了 `oit.glsl` 分支顺序或深度边界库的覆写都不动。注释里的旧宏名不算使用。

## 5. 实现与验证

- **P0（已完成）**：`Shader98Upgrades.apply`（`convert/modern/`）挂在 `ModernPackUpgrades` 的 98.0 分支。判定先去掉 `//` 与 `/* */` 注释；`OIT_NUMBER_OF_DEPTH_BINS` 声明按行删除（保留其它行与行尾风格）；删完若仍有旧标识符或文件只剩空白，则整份删除并告警。
- **P1（已完成）**：`ModernFormat98UpgradeTest` 11 例全过。97.1 是当前运行时上限，测试直接调用 `ModernPackUpgrades.apply(PackFormat.of(98, 0), workspace)` 而不经过 `ResourcePackUpgrader`。
- **真实素材对照**：用 97.1 客户端 JAR 里的 `oit_common`、`oit_add_transmittance`、`oit_sample`、`oit_depth_sample`、`oit.glsl` 跑过一遍（临时测试，已删除）：`oit_common` 只少声明那一行、其余逐字节不变；`oit_add_transmittance` 与 `oit_sample` 被删除并告警；`oit_depth_sample` 与 `oit.glsl` 保留。
- **P2（已完成）**：本目录文档与 `docs/research/migration-gaps.md` 已同步。`LAST_CLIENT_TARGET` 未提升：那是运行时支持范围的决定，`PackFormatHistoryTest` 也固定了当前上限。
- **验证**：`./gradlew test checkArchitecture` 通过（checkArchitecture 扫描 176 个 class 文件）。

## 6. 观察

- `shaders/include/terrainglobals.glsl` 的守卫写成了 `#ifndef MINECRAFT_TERRAINGLOBLAS_GLSL`（少一个 G）而 `#define` 是 `MINECRAFT_TERRAINGLOBALS_GLSL`：守卫实际无效。这是原版笔误，不影响包，也不该由迁移去「修」。
- `OIT_NUMBER_OF_DEPTH_BINS` 在 97.1 是 include 里的 `const int`，在 98.0 是 Java 注入的宏：包内任何对它的再声明在 98.0 都会展开成 `const int 8 = ...` 而编译失败，所以迁移必须按「声明」而不是按某一行精确文本匹配。
- 98.0 的资产差分是纯「改」而没有增删，说明这个节点没有引入新资源路径；OIT 之外的变化都可以用「原版内容/注释级」解释。
