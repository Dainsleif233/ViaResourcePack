# Format 71.0 → 72.0 源码级变更分析（25w43a → 25w44a）

> 依据 `refer/diff/71.0-72.0.patch`：650 文件 = 642 修改 + 4 新增 + 4 删除，1565 hunk，+3124/−3872（补丁 21339 行），全部位于 `net/minecraft/client/**`。
> 版本锚点：本补丁不含版本字符串行（`ReportEnvironment.java` 的改动只是 `@Nullable` 从 `javax.annotation` 迁到 `org.jspecify`）；格式与快照的对应来自 [resource-pack-versions/04.md](../../research/resource-pack-versions/04.md)（`71.0` = 25w43a，`72.0` = 25w44a），并由两端 `version.json` 证实：25w43a `{resource 71.0, data 91.0}` → 25w44a `{resource 72.0, data 92.0}`。
> 快照比对：25w43a 客户端 JAR sha1 `be2ec6160a466eb16ae9ce9ee7261622f4efdd06`（30,918,445 B）→ 25w44a sha1 `839501bddfec06cafdf010d8bb8619a57dcb4fd0`（30,983,807 B）；两个 sha1/size 与官方 version manifest 一致。

## 核心结论

1. **本节点有资源契约变化**：`assets/**` 10280 → 10298，**新增 18 / 删除 0 / 变更 7**。新增的是 `animate_sprite*` 三个核心阶段、`block.{vsh,fsh}`、`animation_sprite.glsl`/`chunksection.glsl` 两个 include、两个 `mipmap_strategy` mcmeta，以及新生物 `camel_husk`/`parched` 的贴图、模型、物品与刷怪蛋；变更的是 `terrain.{vsh,fsh}`、`globals.glsl`、`equipment/saddle.json`、`lang/en_us.json`、`lang/deprecated.json`、`zombie_horse_spawn_egg.png`。
2. **最关键的是 terrain 程序的 uniform 契约**：`DynamicTransforms` 被 `ChunkSection`（`ModelViewMat`/`ChunkVisibility`/`TextureSize`/`ChunkPosition`）取代，`Globals` 新增摄像机坐标。包内旧 `terrain.vsh`/`terrain.fsh` 覆写会读到未绑定的 uniform（0 或残留数据），地形不可见、错位或全黑，**必须迁移（可证明时改写，否则告警）**。
3. `include/globals.glsl` 在 UBO 块**开头**插入两个成员，按 std140 既有成员整体后移 32 字节；包内旧副本会把 `ScreenSize` 等读错位。
4. **GPU 精灵动画**：新增 `animate_sprite*` 管线与 `SpriteAnimationInfo` UBO，`SpriteTicker`/`Tickable` 被 `TickableTexture` 取代；`.mcmeta` 动画元数据格式未变，包内动画贴图照常工作（新阶段属「增」，不复制进旧包）。
5. **当前实现**：`ModernPackUpgrades` 没有 72.0 分支，pass-through；对 terrain/globals 覆写不完善，见 §4 / §5。

## 1 版本跃迁与文件分组

按 `net/minecraft/client/` 下目录分组：

| 分组 | 文件数 | +/− | 内容 |
|---|---|---|---|
| `renderer/` | 250 | +1414/−1563 | 区块 `SectionMesh`/`SectionBuffers`/`ChunkSectionLayer` 重构、`DynamicUniforms`（新 ChunkSection UBO）、`LevelRenderer`、`RenderPipelines`（terrain/block/animate_sprite）、`RenderType`、迷雾环境合并、新实体渲染器 |
| `gui/` | 234 | +1119/−1470 | 标签页（新增 `tabs/LoadingTab`）、`SelectableEntry`、对话框、字体字形、toast |
| `multiplayer/` | 34 | +130/−223 | `ClientPacketListener`、`ClientLevel`、`ClientCommonPacketListenerImpl`、`ClientConfigurationPacketListenerImpl` 等 |
| `resources/` | 28 | +74/−147 | `ClientPackSource`、`ServerPackManager`、`DownloadedPackSource`、`SkinManager`、`LanguageManager`、`SplashManager`、`ClientItemInfoLoader`、`EquipmentClientInfo`、`ModelDiscovery`/`ResolvedModel`/`UnbakedModel`/`QuadCollection` |
| 根 `client/` | 17 | +136/−118 | `Minecraft`、`Options`（chunkFade、maxAnisotropy）、`KeyMapping`、`ToggleKeyMapping` |
| `color/` | 15 | +19/−32 | 方块/物品染色 |
| `model/` | 10 | +82/−29 | `ModelPart`、`ModelLayers`、`LayerDefinitions`、`CubeDefinition`、`BellModel`、`SkeletonModel` |
| `telemetry/` | 9 | +18/−33 | 遥测 |
| `sounds/` | 8 | +19/−33 | `SoundEngine`、`SoundManager`、`MusicManager`、`ChannelAccess`、`JOrbisAudioStream`、`SoundPreviewHandler` |
| `data/` | 8 | +17/−34 | 客户端数据生成器（`BlockModelGenerators`、`ItemModelGenerators`、`EquipmentAssetProvider`） |
| `tutorial/` | 7 | +15/−26 | 教程提示 |
| `particle/` | 6 | +19/−31 | `ParticleEngine`、`TerrainParticle` 等 |
| `server/` | 5 | +15/−25 | 局域网/集成服务器 |
| `player/` | 4 | +13/−28 | `LocalPlayer`、`AbstractClientPlayer` |
| `quickplay/` `main/` `entity/` | 各 3 | +6/−12、+7/−14、+9/−18 | 快速进入、`Main`/`GameConfig`、`ClientAvatarEntity`/`ClientMannequin` |
| `animation/` | 2 | +4/−12 | 动画 |
| `waypoints/` `searchtree/` `profiling/` `input/` | 各 1 | +2/−6 | 单文件 |

新增 4 个文件：`gui/components/SelectableEntry`、`renderer/entity/CamelHuskRenderer`、`renderer/entity/ParchedRenderer`、`renderer/texture/TickableTexture`。删除 4 个：`renderer/fog/environment/AirBasedFogEnvironment`、`renderer/fog/environment/DimensionOrBossFogEnvironment`、`renderer/texture/SpriteTicker`、`renderer/texture/Tickable`。

补丁里没有版本字符串锚点；新增行中出现的资源路径只有两张新生物贴图（`textures/entity/camel/camel_husk.png`、`textures/entity/skeleton/parched.png`）。

### 1.1 快照与资产差分

用两个官方客户端 JAR 逐条目（CRC32 + 大小）比对：

- 总条目 27953 → 27988；`assets/**` 10280 → 10298；`class` 新增 2859 / 删除 2846 / 变更 7181（混淆重排）；`data/**` 新增 4、变更 1280；其余 4 条变更（`META-INF/{MANIFEST.MF,MOJANGCS.RSA,MOJANGCS.SF}`、`version.json`）。
- `assets/**`：**新增 18 / 删除 0 / 变更 7**。

新增 18 条：

| 路径 | 作用 |
|---|---|
| `shaders/core/animate_sprite.vsh`、`animate_sprite_blit.fsh`、`animate_sprite_interpolate.fsh` | GPU 精灵动画阶段（`SpriteAnimationInfo` UBO，`gl_VertexID` 直接画到图集） |
| `shaders/include/animation_sprite.glsl` | `SpriteAnimationInfo { mat4 ProjectionMatrix; mat4 SpriteMatrix; float UPadding; float VPadding; int MipMapLevel; }` |
| `shaders/core/block.vsh`、`block.fsh` | 复制旧 terrain 阶段的方块程序（实体手持方块等），仍用 `DynamicTransforms` |
| `shaders/include/chunksection.glsl` | `ChunkSection { mat4 ModelViewMat; float ChunkVisibility; ivec2 TextureSize; ivec3 ChunkPosition; }` |
| `textures/block/nether_sprouts.png.mcmeta`、`sweet_berry_bush_stage0.png.mcmeta` | `{"texture":{"mipmap_strategy":"strict_cutout"}}`（不是动画） |
| `textures/entity/camel/camel_husk.png`、`textures/entity/equipment/camel_husk_saddle/saddle.png`、`textures/entity/skeleton/parched.png` | 新生物 camel_husk / parched 的实体贴图 |
| `textures/item/camel_husk_spawn_egg.png`、`parched_spawn_egg.png`、`items/*_spawn_egg.json`、`models/item/*_spawn_egg.json` | 新刷怪蛋物品 |

变更 7 条：

- `shaders/core/terrain.vsh`：`#moj_import <minecraft:dynamictransforms.glsl>` → `globals.glsl` + `chunksection.glsl`；`vec3 pos = Position + ModelOffset;` → `vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;`。
- `shaders/core/terrain.fsh`：`dynamictransforms.glsl` → `chunksection.glsl`；新增 `sampleNearest()`；`texture(Sampler0, texCoord0) * vertexColor * ColorModulator` → `sampleNearest(Sampler0, texCoord0, 1.0f / TextureSize) * vertexColor`，并新增 `color = mix(FogColor * vec4(1, 1, 1, color.a), color, ChunkVisibility);`。
- `shaders/include/globals.glsl`：块首新增 `ivec3 CameraBlockPos;`、`vec3 CameraOffset;`。
- `equipment/saddle.json`（786 → 874 B）：新增 `camel_husk_saddle` 装备条目。
- `lang/en_us.json`：键 7696 → 7733，新增 37、删除 0、改值 0（如 `entity.minecraft.camel_husk`、`entity.minecraft.parched`、`item.minecraft.*_spawn_egg`、`options.chunkFade`、`options.maxAnisotropy`、`stat.minecraft.nautilus_one_cm`）。
- `lang/deprecated.json`：`removed` 列表 332 → 341（新废弃的 gamerule/选项键）。
- `textures/item/zombie_horse_spawn_egg.png`：16×16 不变，187/256 像素不同（原版美术更新）。

维基 72.0 条目还记录了「移除 `item.underwater_saddle.equip`」声音事件，但补丁和 `sounds.json` 都没有对应改动（`sounds.json` 字节完全一致，`en_us` 也没有删除该键），资源侧没有可迁移的证据。

## 2 资源契约逐项对比

| 变化 | 证据 | 类 | 旧包覆写会怎样 | 需要迁移 |
|---|---|---|---|---|
| terrain 程序 `DynamicTransforms` → `ChunkSection` + `Globals` | `RenderPipelines` 的 `TERRAIN_SNIPPET`、`LevelRenderer` 上传 `ChunkSection`、`chunksection.glsl` | 定义变更（改） | 旧 `terrain.vsh`/`fsh` 读未绑定 uniform：`ModelViewMat` 为 0 时地形不可见，`ModelOffset` 为 0 时所有区块叠在原点，`ColorModulator` 为 0 时全黑/透明 | **是** |
| `globals.glsl` 块首插入两个成员 | UBO 声明 | 定义变更（改） | 旧副本 std140 偏移错位，`ScreenSize` 等读错 | **是**（合并或告警） |
| 新增 `block.{vsh,fsh}` 程序 | `RenderPipelines.BLOCK_SNIPPET` | 增（新阶段）+ 消费面收窄 | 包内原没有该阶段；旧 terrain 覆写不再作用于手持方块 | 否（可选告警） |
| 新增 `animate_sprite*`、`animation_sprite.glsl` | 新管线 + `SpriteAnimationInfo` | 增 | 不处理 | 否 |
| `nether_sprouts`/`sweet_berry_bush_stage0` 新 mcmeta | `mipmap_strategy` | 增（原版内容） | 不处理 | 否 |
| `camel_husk`/`parched` 贴图、模型、刷怪蛋 | 新生物 | 增 | 不处理 | 否 |
| `equipment/saddle.json` 新增条目 | 1 个文件 | 增 | 若包覆写该文件则缺条目，交给默认值 | 否 |
| `en_us` / `deprecated` | +37 / −9 项 | 增/改（文案） | 不处理，交由原版默认 | 否 |
| `zombie_horse_spawn_egg.png` | 原版美术 | 改 | 不处理 | 否 |
| 声音事件移除 | 补丁无证据 | 代码/数据侧 | 资源侧无变化 | 否 |
| `data/**` | 新增 4、变更 1280 | 数据侧 | 资源包不消费 | 否 |

### 2.1 terrain 程序的 uniform 契约（必须处理）

旧版 `terrain.vsh` 从 `dynamictransforms.glsl` 取 `ModelViewMat`/`ModelOffset`，`terrain.fsh` 取 `ColorModulator`：

```glsl
// 71.0（25w43a）
#moj_import <minecraft:dynamictransforms.glsl>
...
vec3 pos = Position + ModelOffset;
gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
// fsh
vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
```

72.0 的 terrain 管线（`RenderPipelines`）只提供 `Projection` 与 `ChunkSection`，`LevelRenderer` 也改为 `uniformUploader.upload("ChunkSection", ...)`。`dynamictransforms.glsl` 本身没有变化（其它程序仍在用），所以旧覆写**仍能编译**，但 `DynamicTransforms` 块对本程序不再有数据：GL 里未绑定的 uniform 块读到 0（或残留的其它 UBO 数据）。新原版写法：

```glsl
#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:chunksection.glsl>
...
vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;
```

可证明的等价改写：仅当文件中没有其它 `DynamicTransforms` 成员使用（`ModelOffset`、`ColorModulator`、`TextureMat`）时，替换 import 并改写上述固定行；否则只能告警保留。

### 2.2 `globals.glsl` 的 std140 布局

```glsl
// 71.0
layout(std140) uniform Globals { vec2 ScreenSize; float GlintAlpha; float GameTime; int MenuBlurRadius; };
// 72.0
layout(std140) uniform Globals { ivec3 CameraBlockPos; vec3 CameraOffset; vec2 ScreenSize; float GlintAlpha; float GameTime; int MenuBlurRadius; };
```

`ivec3`/`vec3` 在 std140 下都是 16 字节对齐、占 16 字节，因此既有成员整体后移 32 字节。包内旧副本若被 GUI 程序使用（如 `gui.fsh` 读 `ScreenSize`），数值全部错位。写入端不在本补丁覆盖的 `net/minecraft/client` 范围内，布局结论由 GLSL 声明本身推导。

### 2.3 GPU 精灵动画与新增阶段

- `SpriteTicker`/`Tickable` 删除，新增 `TickableTexture`；图集动画从 CPU 每刻上传改为 GPU 用 `animate_sprite` 管线直接绘制到图集纹理，`SpriteAnimationInfo` 携带目标矩形与 mipmap 级别。
- `.mcmeta` 的 `animation` 元数据格式没有变化，包内自带动画贴图仍按原帧/插值数据被读取。
- `animate_sprite*` 是新阶段，旧包不可能有对应覆写，属「增」，不复制进包。

### 2.4 其他资产

- `block.{vsh,fsh}` 是新程序，内容就是旧版 terrain（`ModelOffset` + `ColorModulator`），用于实体手持方块等；旧 terrain 覆写不会再作用到这些绘制。
- `equipment/saddle.json`、`en_us`/`deprecated`、`zombie_horse_spawn_egg.png` 都是原版内容的新增/更新，按红线 12/13 不处理。
- `data/**`（新增 4、变更 1280）属数据侧，资源包不消费。

## 3 变更分类与红线 12–14 判定

| 变化 | 类 | 红线判定 | 需要迁移 |
|---|---|---|---|
| terrain 的 uniform 契约 | 原版源（定义变更） | 「改」：能改就改，改不了告警保留 | **是** |
| `globals.glsl` 新成员 | 原版源（定义变更） | 「改」：可证明时合并，否则告警 | **是** |
| `block.*` 新程序 / 消费面收窄 | 原版源 | 「增」：不处理；对手持方块的影响只能告警 | 否（告警） |
| `animate_sprite*`、`animation_sprite.glsl` | 原版源 | 「增」：不处理 | 否 |
| 两个 `mipmap_strategy` mcmeta | 原版内容 | 「增」：不处理 | 否 |
| 新生物贴图/模型/刷怪蛋 | 原版内容 | 「增」：不处理 | 否 |
| `saddle.json` 条目 | 原版数据 | 「增」：不处理 | 否 |
| 文案/美术更新 | 原版内容 | 「增/改」：不处理，交由原版默认 | 否 |
| `data/**` | 数据侧 | 不适用 | 否 |

## 4 迁移实现对比

- 分发：`ResourcePackUpgrader` 对 `major >= 65` 调用 `ModernPackUpgrades.apply`（`core/src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java:54-57`）。
- `ModernPackUpgrades.apply`（`core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:49` 起）的 `72.0` 分支调用 `Shader72Upgrades.apply`（`core/src/main/java/top/syshub/viarp/convert/modern/Shader72Upgrades.java`）；相邻节点的着色器规则在 `Shader68Upgrades`、`Shader69Diagnostics`、`Shader70Upgrades`、`ShaderBoundaryDiagnostics`，不覆盖本节点的 `ChunkSection`/`Globals` 契约。
- `PackFormatHistory.FORMATS` 含 72（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22`）。
- 测试：`core/src/test/java/top/syshub/viarp/convert/ModernFormat72UpgradeTest.java`，8 个用例（可改写的 vsh/fsh、其它成员用法告警、`Globals` 合并（成功不告警）与布局不符告警、已适配不告警、自定义命名空间不处理）。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| terrain 的 uniform 契约 | 改 | 能（固定行可证明时改写，其余告警） | 已实现：改写 import 与区块坐标行/颜色行，其它成员用法告警保留 |
| `globals.glsl` 新成员 | 改 | 可合并（块结构严格匹配时）或只能告警 | 已实现：严格是原版四成员时插入两行，否则告警 |
| `block.*` 消费面收窄 | 增/消费方变化 | 否（只能告警） | 未做（可选） |
| `animate_sprite*`、新 include | 增 | 不需要 | pass-through |
| 新生物贴图、模型、刷怪蛋、mcmeta | 增 | 不需要 | pass-through |
| `saddle.json`、文案、美术 | 增/改 | 不需要 | pass-through |
| `data/**` | 数据侧 | 不需要 | pass-through |

### 4.1 结论：完善

大部分资产是「增」，pass-through 正确；必须处理的两项（terrain 的 uniform 契约与 `globals.glsl` 的 std140 布局）已由 `Shader72Upgrades` 覆盖：可证明时等价改写，证据不足时告警并保留原文件。`block.*` 的消费面收窄只做说明，不改写。

## 5 完善方案

- **P0（已实现）**：`Shader72Upgrades`（`core/src/main/java/top/syshub/viarp/convert/modern/Shader72Upgrades.java`），在 `ModernPackUpgrades` 的 `(72, 0)` 分支接入：
  1. `shaders/core/terrain.vsh`：含 `#moj_import <minecraft:dynamictransforms.glsl>` 且存在固定行 `vec3 pos = Position + ModelOffset;`、没有其它 `ModelOffset`/`ColorModulator`/`TextureMat` 使用时，把 import 换成 `globals.glsl` + `chunksection.glsl` 并改写该行；否则告警保留。
  2. `shaders/core/terrain.fsh`：原版颜色行是唯一的 `ColorModulator` 使用时去掉它，并把 import 换成 `chunksection.glsl`；其它使用则告警保留。
  3. `shaders/include/globals.glsl`：块内严格是原版四成员时在块首插入 `ivec3 CameraBlockPos;`、`vec3 CameraOffset;`；已有其一或布局不同则告警（std140 偏移后移 32 字节）。
- **P1（已实现）**：`ModernFormat72UpgradeTest` 8 个用例；`docs/research/migration-gaps.md` 的 72 行与本文档实现状态已更新。
- **P2（不做）**：不给旧覆写补 `ChunkVisibility` 混合或 `sampleNearest`（新行为，红线 12/14），也不把新阶段复制进包；`block.*` 的消费面收窄只说明不改写。
