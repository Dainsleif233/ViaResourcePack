# Format 57 → 58 源码级变更分析（25w16a → 25w17a）

> 依据 `refer/diff/57-58.patch`：81 文件 = 78 修改 + 3 新增（`WaypointStyle.java`、`WaypointStyleManager.java`、`WaypointStyleProvider.java`）、0 删除，182 hunk，+868/−435。
> 版本锚点：`ReportEnvironment.java` 补丁 :2288-2290「25w16a」→「25w17a」。
> 快照比对：25w16a 客户端 JAR sha1 `46b06a1758054ab1a50f7f3047772db7c2e5a9d7`（29,180,578 B，`{resource 57, data 73}`，world 4423）→ 25w17a sha1 `213e49c5ad5361ba89e4e35529fb36ec46617fc3`（29,229,358 B，`{resource 58, data 74}`，world 4425）。format 58 首发于 25w17a（25w16a 仍是 57）。

## 核心结论

1. **新增 `waypoint_style/*.json` 资源类型**（增）：`WaypointStyleManager` 用 `FileToIdConverter.json("waypoint_style")` 读取，Codec 为 `near_distance`（默认 128）、`far_distance`（默认 332）与必填非空 `sprites`；sprite id 会被加上 `hud/locator_bar_dot/` 前缀。原版新增 `waypoint_style/default.json`（4 个 default 精灵）。旧包不可能有这个类型，红线 12 不创建。
2. **定位条圆点由 1 张 7×7 改为按距离取 4 张 9×9 + 1 张 bowtie**（改/增）：`locator_bar_player.png`（7×7，125 B）从原版删除，`LocatorBarRenderer` 不再有 `LOCATOR_BAR_DOT` 常量；25w17a 全 JAR 常量池 0 命中（25w16a 只有 `fxg.class`）。旧的按距离 alpha 渐隐改成 `WaypointStyle.sprite(distance)` 选图，圆点尺寸 7→9、水平取整与箭头偏移同步调整。新精灵是原版新增美术，不能由旧 7×7 图推导。
3. **天空与星星从 `position` 程序拆出独立程序**（改 + 增）：`RenderPipelines.SKY` 由 `core/position` + `FOG_IS_SKY` define 改为 `core/sky`；`STARS` 由 `core/position`（含雾）改为 `core/stars` + `MATRICES_PROJECTION_SNIPPET`（无雾）。`position.vsh/fsh` 删除 `#ifdef FOG_IS_SKY` 分支，25w17a 里 `core/position` 只剩 `pipeline/dragon_rays_depth` 一个消费者。旧覆写仍可编译（define 不再设置，走 `#else` 分支），但不再影响天空/星星。
4. **其余全是引擎内部重构**：GUI 控件/标签页/提示框 API、`drawIndexed` 新签名、纹理 usage flag、UBO 尺寸用 `Std140SizeCalculator`、云渲染距离选项、模糊后处理不再在 `GameRenderer` 判阈值等。无资源路径变化。
5. 语言键：en_us 7238 → 7272（+37 / −3 / 改值 5）。删除的是 `commands.waypoint.modify.fade`、`gamerule.useLocatorBar` 与 `gamerule.useLocatorBar.description`；新增 `commands.waypoint.modify.style`、`gamerule.locatorBar`、`gamerule.locatorBar.description` 等。旧键失去消费者只会显示原版文案，不报错。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，81 个文件按目录互斥分组：

| 分组 | 数量 | 内容 |
|---|---|---|
| `gui/` | 52 | 控件、标签页、各界面、字体纹理、GUI 渲染管线 |
| `renderer/` | 21 | `RenderPipelines/RenderType/GameRenderer/SkyRenderer/CloudRenderer/FogRenderer/PostPass/LightTexture/TextureAtlas/dynamic uniforms` 等 |
| 根（`client/`） | 3 | `Camera`、`Minecraft`、`Options` |
| `resources/` | 2 | `WaypointStyle`（新增）、`WaypointStyleManager`（新增） |
| `data/` | 2 | `Main`、`WaypointStyleProvider`（新增） |
| `multiplayer/` | 1 | `chat/report/ReportEnvironment` |

合计 52+21+3+2+2+1 = 81。

### 1.1 快照与资产差分

用两个官方客户端 JAR 逐文件比对 `assets/**`（sha1）：

- 条目 9708 → 9717：**新增 10 / 删除 1 / 变更 4**。
- 新增 10 = `shaders/core/{sky,stars}.{vsh,fsh}`（4）+ `textures/gui/sprites/hud/locator_bar_dot/{bowtie,default_0,default_1,default_2,default_3}.png`（5，全部 9×9）+ `waypoint_style/default.json`（1）。
- 删除 1 = `textures/gui/sprites/hud/locator_bar_player.png`（7×7，125 B）。
- 变更 4 = `lang/en_us.json`、`lang/deprecated.json`、`shaders/core/position.vsh`、`shaders/core/position.fsh`。
- 未变的定位条资产：`locator_bar_background.png`（12×5）与 `locator_bar_arrow_up/down.png`（14×5，带 animation 边车）。
- 语言：en_us 7238 → 7272 键；deprecated.json 只有记录变化。

## 2 变更分类与红线 12–14 判定

### 2.1 waypoint_style：新资源类型（增）

- `WaypointStyleManager extends SimpleJsonResourceReloadListener<WaypointStyle>`，`ASSET_LISTER = FileToIdConverter.json("waypoint_style")`（补丁 :3149）。
- `WaypointStyle` 是 record：`near_distance`（0–60000000，默认 128）、`far_distance`（默认 332，必须大于 near）、`sprites`（非空 ResourceLocation 列表）；构造时把每个 id 加上前缀 `hud/locator_bar_dot/`。解析失败时 `get()` 回退 `MISSING`（missingno 精灵）。
- 原版 `default.json` 只列 4 个 default 精灵；`bowtie` 在 25w17a 客户端常量池无引用（不在 default 里，可能留给数据包 JSON 或后续快照），同属新增美术。
- 判定：**增**。旧包没有该类型；红线 12 不补齐，也不改写作者的 `icon.style`。

### 2.2 定位条圆点：1 张 7×7 → 5 张 9×9（改 + 增）

- 57：`LOCATOR_BAR_DOT = hud/locator_bar_player`，`blitSprite(..., 7, 7, ARGB.color(alpha, color))`，alpha 由 `icon.alphaFade` 按距离插值。
- 58：`WaypointStyle style = minecraft.getWaypointStyles().get(icon.style)`，`style.sprite(distance)` 选图；`blitSprite(..., 9, 9, color)`；`DOT_SIZE = 9`；箭头改为无 alpha 参数、位置 +1。
- 旧 `locator_bar_player.png` 在 25w17a 无任何消费者（常量池实测）。它是 GUI 图集精灵，不是定义文件；按项目既有「贴图不删源图」口径保留并告警（见 [migration-gaps.md](../../research/migration-gaps.md) 的说明），删除与否见 §4.2。
- 判定：旧圆点**改**（不能等价：新圆点按距离切换 9×9 图，旧图 7×7 且靠 alpha 渐隐）；4 张新圆点属**增**。项目已实现**有损迁移**：旧图复制到 `hud/locator_bar_dot/` 并写单精灵 `waypoint_style/default.json`，距离档位与 alpha 渐隐无法保留。

### 2.3 天空/星星：position 拆分（改 + 增）

- 57：`SKY` 与 `STARS` 都用 `core/position`；`SKY` 额外带 `FOG_IS_SKY` define，`position.vsh/fsh` 里用 `#ifdef FOG_IS_SKY` 选 `FogSkyEnd`/圆柱距离。
- 58：`SKY` → `core/sky`（新增文件），`STARS` → `core/stars`（无雾）；`position.vsh/fsh` 只剩普通雾分支。`fog.glsl` 未变（仍声明 `FogSkyEnd`），所以旧覆写不会编译失败，只是 `FOG_IS_SKY` 永远不成立、天空/星星也不再吃 `position`。
- 25w17a 里 `core/position` 仅剩 `pipeline/dragon_rays_depth`（javap `guq.class`：偏移 3064 的 `withVertexShader("core/position")` 属于 `pipeline/dragon_rays_depth`）。作者覆写仍有消费者，不能按「无消费者」删除。
- 判定：作者覆写里的天空分支**改**；原版 `sky/stars` 程序属**增**。项目已实现：含 `FOG_IS_SKY` 的 `position` 阶段复制成 `sky` 阶段并在 `#version` 后补 `#define FOG_IS_SKY`；`stars` 的新管线不绑定雾 uniform，只告警不迁移。

### 2.4 零迁移项

| 变化 | 原因 |
|---|---|
| en_us 的 3 个删除键（`gamerule.useLocatorBar` 等） | 语言键，旧键失去消费者只回落原版文案，不报错 |
| `drawIndexed` 新签名、`MappableRingBuffer` 供应商化、`Std140SizeCalculator` UBO 尺寸 | 引擎内部 API |
| 纹理 usage flag（`createTexture(..., 5/7/12, ...)`） | GPU 纹理参数 |
| GUI 控件/标签页/提示框重构（52 个 gui 文件） | 界面代码，无资源路径 |
| `GameRenderer` 模糊阈值移出、`cloudRange` 新选项、`getDepthFar` | 引擎行为/选项 |
| `Camera/Minecraft/Options/Main` | 引擎与数据生成器 |

## 3 子文档索引

| 文档 | 内容 |
|---|---|
| [waypoint-style-and-locator-bar.md](waypoint-style-and-locator-bar.md) | waypoint_style 的 Codec/加载路径、定位条圆点的新旧对比与精灵清单 |
| [shader-position-sky-stars.md](shader-position-sky-stars.md) | position 拆分前后的着色器源码、消费者清单、旧覆写的编译与语义分析 |
| [gui-and-render-refactors.md](gui-and-render-refactors.md) | GUI/渲染管线/纹理/云与雾等零资源影响的 Java 重构 |

## 4 迁移实现对比

项目 `PackFormatHistory.FORMATS` 已含 58；`IntermediatePackUpgrades.apply` 的 `case 58` 调用 `migrateLocatorBarDot58` 与 `migratePositionSky58`。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| `waypoint_style/*.json` 新类型 | 增 | 不需要（红线 12） | 无需迁移 |
| `locator_bar_player.png` 失去消费者 | 改（图集精灵） | 不能等价，可做有损迁移 | 已实现①：复制为 `hud/locator_bar_dot/locator_bar_player.png` + 单精灵 `waypoint_style/default.json`，丢距离档位与渐隐 |
| `position.vsh/fsh` 的 `FOG_IS_SKY` 分支失效 | 改 | 分支可带进 sky，stars 不可 | 已实现②：含 `FOG_IS_SKY` 时生成 `sky.vsh/fsh`（补 define）；stars 只告警 |
| `sky/stars` 新程序 | 增 | 不需要（红线 12） | 无需迁移 |
| 语言键、GUI/渲染重构 | 零 | 不需要 | 无需迁移 |

### 4.1 结论

诊断之外还要把作者的内容带过去：`case 58` 现在调用 `migrateLocatorBarDot58` 与 `migratePositionSky58`，两条都是有损但保留作者素材的迁移，不新建任何原版美术。

### 4.2 已实现的迁移

1. `migrateLocatorBarDot58`：
   - 旧 `hud/locator_bar_player.png` 存在、且包内没有 `waypoint_style/default.json` 与目标精灵时：复制到 `hud/locator_bar_dot/locator_bar_player.png`，并写 `waypoint_style/default.json`（`{"sprites":["minecraft:locator_bar_player"]}`）。
   - 旧图保留（贴图不删源图）；`.mcmeta` 不复制并告警（新精灵尺寸不同，旧帧信息可能对不上）。
   - 已自带 `waypoint_style/default.json` 或目标精灵时视为提前适配，不覆盖，只告警。
   - 已知损失：始终一张图（没有距离档位）、没有 alpha 渐隐、7×7 被绘制成 9×9。
2. `migratePositionSky58`：
   - `position.vsh/fsh` 含 `FOG_IS_SKY` 且目标 `sky.<stage>` 不存在时：原文复制为 `sky.<stage>`，并在 `#version` 行后插入 `#define FOG_IS_SKY`，让作者的天空分支继续成立。
   - 不含 `FOG_IS_SKY` 时只告警（该覆写不再影响天空/星星，仍被 `dragon_rays_depth` 使用）。
   - `stars` 不迁移：新管线用 `MATRICES_PROJECTION_SNIPPET`，不绑定雾 uniform，照搬会拿到 0 值雾把星星涂黑。
   - 已自带 `sky.<stage>` 时不覆盖。
3. 测试：`IntermediateFormat58UpgradeTest` 7 用例（复制圆点并写样式、作者样式优先、天空分支复制并插 define、无分支只告警、已有 sky 不覆盖、自定义命名空间不动、无覆写不创建）。
4. 校验：`./gradlew test checkArchitecture validateAdapterMatrix` 通过（389 tests / 0 failures，checkArchitecture PASSED，8 族矩阵 PASSED）。
5. 旧圆点仍保留：GUI 精灵可能被第三方模组按路径复用；要按红线 13 删除只需把复制改成移动并删旧图。

## 5 观察项

1. `waypoint_style` 的 `spriteLocations` 是 `sprites` 加前缀后的派生列表；作者写 `default_0` 与写 `hud/locator_bar_dot/default_0` 都会落到同一路径（前缀只加一次）。
2. 定位条箭头仍是 14×5 双帧 + animation，58 只改了绘制偏移与去掉 alpha 参数，箭头资源本身没变。
3. `fog.glsl` 在两版逐字节相同，`FogSkyEnd` 仍被声明；因此旧 `position` 覆写即使引用它也能编译。
4. 25w17a 的 `position` 程序只剩 `dragon_rays_depth` 一个消费者，后续版本若删除该管线，旧覆写才会真正无消费者。
5. 本次边界没有新增或删除任何核心程序 JSON（这个版本区间的原版 JAR 本来就不带 `shaders/core/*.json`）。
