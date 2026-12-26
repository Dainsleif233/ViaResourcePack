# Format 68.0 → 69.0 源码级变更分析（25w36a → 25w37a）

> 依据 `refer/diff/68.0-69.0.patch`：95 文件 = 88 修改 + 5 新增 + 2 删除，299 hunk，+2611/−1732（补丁 7393 行），全部位于 `net/minecraft/client/**`。
> 版本锚点：本补丁不含 `ReportEnvironment` 一类版本字符串行；格式与快照的对应来自 [resource-pack-versions/04.md](../../research/resource-pack-versions/04.md)（`68.0` = 25w36a，`69.0` = 25w37a），并由两端 `version.json` 证实：25w36a `{resource 68.0, data 86.0}` → 25w37a `{resource 69.0, data 87.0}`。
> 快照比对：25w36a 客户端 JAR sha1 `ae36ffc5291e78d5157346d4d6f275938baa9742`（30,487,507 B）→ 25w37a sha1 `2d091382632a915e9dd1690b658fe025bd4533bf`（30,558,960 B）；两个 sha1/size 与官方 version manifest 一致。

## 核心结论

1. **本节点没有需要改写包内内容的资源契约变化**：`assets/**` 10157 条 → 10157 条，**新增 0 / 删除 0 / 变更 89**。89 个变更里 85 个是原版着色器把 `#version 150` 提升到 `330`（其中 81 个只改这一行），其余是 `lang/en_us.json`、`lang/deprecated.json`、`texts/splashes.txt`、`textures/gui/container/villager.png` 的原版内容更新。
2. **GLSL 150 在 OpenGL 3.3 上下文仍然合法**（GLSL 1.50 自 OpenGL 3.2 起就是核心版本），原版只是跟随上下文升级统一改成 330。包内旧覆写（`#version 150`）照常编译，**不应**被机械改写成 330。
3. `include/light.glsl` 重构为 `minecraft_compute_light` + `minecraft_mix_light_separate`，但**旧的 `minecraft_mix_light` 入口保留**（改为委托新函数），旧包着色器的调用不受影响。
4. `entity.vsh`/`entity.fsh` 增加 `PER_FACE_LIGHTING` 分支（`vertexPerFaceColor[2]` 按 `gl_FrontFacing` 取面）；该 define 由管线注入，旧覆写不读它时只是退回旧光照，不会编译失败。
5. `RenderPipelines.CELESTIAL` 从 `core/position_tex_color` + `POSITION_TEX_COLOR` 改为 `core/position_tex` + `POSITION_TEX`：`position_tex_color` 阶段在本节点起可能已无消费者，但补丁只有这一处证据，不能证明零消费者，按项目惯例**只告警、不删除**。
6. **当前实现**：69.0 分支只做诊断（`Shader69Diagnostics`），不改写任何文件；连同 `warnUnsupportedExtensions` 的通用告警，本节点 pass-through 即正确实现，见 §4 / §5。

## 1 版本跃迁与文件分组

按 `net/minecraft/client/` 下目录分组：

| 分组 | 文件数 | +/− | 内容 |
|---|---|---|---|
| `renderer/` | 54 | +1619/−1384 | `RenderType`、`RenderPipelines`（PER_FACE_LIGHTING、CELESTIAL）、`RenderStateShard`、debug 渲染器改 submit 体系、feature/special/blockentity 渲染器 |
| `gui/` | 19 | +304/−40 | `GuiGraphics`、`GuiRenderer`、`TextureSetup`、新增 `TiledBlitRenderState`、各 Screen |
| 根 `client/` | 5 | +80/−48 | `Minecraft`、`Options`、`KeyMapping`、`ToggleKeyMapping`、`KeyboardHandler` |
| `multiplayer/` | 5 | +398/−138 | `ClientLevel`、`ClientPacketListener`、`MultiPlayerGameMode`、新增 `ClientDebugSubscriber`（替代 `DebugSampleSubscriber`） |
| `particle/` | 3 | +17/−19 | 粒子渲染 |
| `sounds/` | 3 | +136/−71 | `SoundEngine`、`WeighedSoundEvents`、新增 `SoundPreviewHandler` |
| `model/` | 2 | +3/−5 | `HumanoidModel`、`ModelPart` |
| `entity/` | 1 | +30/−12 | `ClientMannequin` |
| `profiling/` | 1 | +1/−4 | 采样器 |
| `resources/` | 1 | +20/−10 | `SkinManager` |
| `telemetry/` | 1 | +3/−1 | 遥测 |

新增 5 个文件：`gui/render/state/TiledBlitRenderState`、`multiplayer/ClientDebugSubscriber`、`renderer/debug/EntityBlockIntersectionDebugRenderer`、`renderer/debug/PoiDebugRenderer`、`sounds/SoundPreviewHandler`。删除 2 个：`multiplayer/DebugSampleSubscriber`、`renderer/debug/WorldGenAttemptRenderer`。

补丁里没有版本字符串锚点，也没有新增/删除任何资源路径引用（新增行中唯一的资源路径是既有的 `textures/environment/end_sky.png`）。

### 1.1 快照与资产差分

用两个官方客户端 JAR 逐条目（CRC32 + 大小）比对：

- 总条目 27579 → 27621；`assets/**` 10157 对 10157；`data/**` 7513 对 7513；`class` 9903 → 9945（+2381 / −2339 / 6171 变更，混淆重排）。
- `assets/**`：**新增 0 / 删除 0 / 变更 89**：
  - `shaders/core/**` 69 个：66 个只改 `#version 150` → `#version 330`；`entity.vsh`、`entity.fsh`、`lightmap.fsh` 另有内容变化。
  - `shaders/include/**` 6 个：5 个只改版本行；`light.glsl`（528 → 813 B）有内容变化。
  - `shaders/post/**` 10 个：全部只改版本行（字节大小不变）。
  - `lang/en_us.json`（479680 → 479847 B）：键 7568 → 7574，新增 11（`advMode.notEnabled.spawner`、`gamerule.commandBlocksEnabled`、`gamerule.spawnerBlocksEnabled`、`gui.packSelection.search`、7 个 `key.category.minecraft.*`），删除 5（`gamerule.enableCommandBlocks`、`mco.configure.world.commandBlocks`、`mco.configure.world.spawnMonsters`、`mco.configure.world.spawn_toggle.message`、`mco.configure.world.spawn_toggle.message.npc`），改值 15（多为标点/语法修正，如 `test.error.*`、`commands.data.modify.*`）。
  - `lang/deprecated.json`（15849 → 16427 B）：`removed` 列表 278 → 283，追加的正是上面删除的 5 个键。
  - `texts/splashes.txt`（9321 → 9321 B）：450 行中 1 行改为「Now on OpenGL 3.3 core profile!」（原为 3.2）。
  - `textures/gui/container/villager.png`（525 → 525 B）：512×256 不变，102/131072 像素不同，bbox (215,32)–(240,58)；维基记录为「结果栏向上移动了一个像素」。
- `data/**` 7513 → 7513：1205 条字节变化（结构 NBT 等，属数据侧，随 data 86.0 → 87.0）。
- 其余 4 条变更：`META-INF/{MANIFEST.MF,MOJANGCS.RSA,MOJANGCS.SF}`、`version.json`。

## 2 资源契约逐项对比

| 变化 | 证据 | 类 | 旧包覆写会怎样 | 需要迁移 |
|---|---|---|---|---|
| 85 个着色器 `#version 150` → `330` | core 69 + include 6 + post 10；81 个仅此一行 | 原版源文件同步升级 | GLSL 150 在 3.3 上下文合法，照常编译 | 否 |
| `light.glsl` 重构 | `minecraft_mix_light` 保留并委托 `minecraft_compute_light`/`minecraft_mix_light_separate` | 向后兼容的 API 扩展 | 旧调用仍可解析 | 否 |
| `entity.vsh`/`entity.fsh` 加 `PER_FACE_LIGHTING` | 管线 `withShaderDefine("PER_FACE_LIGHTING")` | 新增可选分支 | 不读该 define 时走旧 `vertexColor` 路径 | 否 |
| `lightmap.fsh` 去掉 `clamp(color, 0.0, 1.0)` | 1 行删除 | 原版行为微调 | 覆写仍编译；不改也与新语义无关 | 否 |
| CELESTIAL 管线换用 `core/position_tex` + `POSITION_TEX` | `RenderPipelines` 一处 hunk | 消费方变化 | `position_tex_color` 覆写可能从此无人读取（不能证明零消费者） | 否（可选告警） |
| `villager.png` 像素调整 | 512×256 不变 | 原版美术 | 包覆写仍按原路径生效，只是作者自己的版本 | 否 |
| `splashes.txt` 1 行 | OpenGL 版本号 | 原版文案 | 同上 | 否 |
| `en_us`/`deprecated` | +11/−5/改 15 | 原版文案（增/改） | 红线 12/13：不处理，交由原版默认 | 否 |
| `data/**` 1205 条 | 结构 NBT | 数据侧 | 资源包不消费 | 否 |
| 95 个 client Java 文件 | 内部重构 | 内部 | 不改变资源路径、字段或 Schema | 否 |

### 2.1 为什么不需要改写 `#version`

- 版本行是着色器源自身的声明，不是资源包 Schema；旧的 `150` 声明在 GL 3.3 下依然合法。
- 原版 include 也被同步改为 330，但 `#moj_import` 的导入处理会剥掉被导入文件的首行版本声明，不会出现两个 `#version`。
- 若包覆写的是 `include/light.glsl` 旧副本，新的 `entity.vsh` 在 `PER_FACE_LIGHTING` 下会调用 `minecraft_compute_light`/`minecraft_mix_light_separate`；旧副本没有这两个函数时该程序才可能编译失败。这是「包覆写原版 include」的窄场景，证据只能证明原版 include 的接口扩展，不能证明旧包一定覆写它，因此按项目惯例只告警、不改写。

## 3 变更分类与红线 12–14 判定

| 变化 | 类 | 红线判定 | 需要迁移 |
|---|---|---|---|
| 着色器版本行 150 → 330 | 原版源 | 不构成定义变更（150 仍合法） | 否 |
| `light.glsl` 新函数 | 原版源 | 「增」：不处理（旧入口仍在） | 否 |
| `PER_FACE_LIGHTING` | 原版源 | 「增」：不处理，默认行为即旧路径 | 否 |
| `position_tex_color` 消费方减少 | 原版源 | 「删」的候选：无消费者才删；证据不足时保留 | 否（告警） |
| `villager.png` / `splashes.txt` / `lang` | 原版内容 | 「增/改」：不处理，交由原版默认 | 否 |
| 内部 Java 重构 | 内部 | 不改变资源契约 | 否 |

## 4 迁移实现对比

- 分发：`ResourcePackUpgrader` 对 `major >= 65` 调用 `ModernPackUpgrades.apply`（`core/src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java:54-57`）。
- `ModernPackUpgrades.apply` 的 if/else 链从 `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:49` 开始，依次处理 65.0、70.0、71.0、73.0、83.0、86–87、88.0、89.0、91.0、94.0、95.0、96.0、97.0；**没有 69.0 分支**，落空即不做任何修改（原样通过）。
- 69.0 的处理：
  - `Shader69Diagnostics.inspect`（`core/src/main/java/top/syshub/viarp/convert/modern/Shader69Diagnostics.java`）：包内覆写 `assets/minecraft/shaders/core/position_tex_color.{vsh,fsh}` 时告警「CELESTIAL 已改用 core/position_tex，该覆写可能无人读取」；覆写 `assets/minecraft/shaders/include/light.glsl` 且不含 `minecraft_compute_light` 时告警「PER_FACE_LIGHTING 实体程序可能编译失败」。两处都只告警、保留原文件。
  - 通用告警 `warnUnsupportedExtensions`（`ModernPackUpgrades.java:483-498`）：包内存在 `shaders/`、`post_effect/` 时提示核对 uniform/渲染通道/接口，存在 `optifine/`、`mcpatcher/`、`citresewn/` 时提示核对模组支持。
- `PackFormatHistory.FORMATS` 含 69（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22`）。
- 测试：`src/test` 没有 69 专属测试；`docs/research/migration-gaps.md` 的 69 行记在「诊断型分支」表里（结论是纯挂警告，但「该节点本身无资源包可见变更」的措辞不准确：`assets/**` 有 89 处变更，只是都不需要迁移）。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| 85 个着色器版本行 | 原版源 | 不需要 | pass-through |
| `light.glsl` 接口扩展 | 原版源 | 不需要（旧入口保留） | pass-through |
| `PER_FACE_LIGHTING` | 原版源 | 不需要 | pass-through |
| `position_tex_color` 可能无消费者 | 原版源 | 只能告警（证据不足） | 已告警（`Shader69Diagnostics`，保留文件） |
| 美术/文案更新 | 原版内容 | 不需要 | pass-through |

### 4.1 结论：实现完善

本节点没有必须迁移的资源契约变化：旧包覆写在 69.0 客户端上仍能编译并保持原语义，`ModernPackUpgrades` 对 69.0 不改写任何文件是正确且完整的实现；可能失效的两类覆写（`position_tex_color` 与旧 `light.glsl`）已由 `Shader69Diagnostics` 告警覆盖，且都保留原文件。

## 5 完善方案

- **P0（必做）**：无。不需要版本行改写，也不需要对旧包文件做任何改写。
- **P1（文档）**：`docs/diff/README.md` 已登记 `68.0 → 69.0` 索引行；`migration-gaps.md` 的 69 行已更新为该节点只作着色器诊断告警。
- **P2（可选）**：`position_tex_color` 覆写与旧 `light.glsl` 副本的告警已实现（`Shader69Diagnostics`，保留文件）；若将来能证明零消费者，再考虑删除。
- 单测：`core/src/test/java/top/syshub/viarp/convert/ModernFormat69UpgradeTest.java` 覆盖两类告警、无覆写时不告警、已合并新函数的 `light.glsl` 不告警、自定义命名空间不处理。
- 维基 69.0 条目的三项（villager.png 像素、PER_FACE_LIGHTING、版本 330）都已在本页逐项核对：前两项是原版内容/新增分支，第三项不构成必须改动。
