# 78.1 → 79.0：26.1-snapshot-4 → 26.1-snapshot-5

**结论先行**：`assets/` 只有 16 个新增、1 个删除与 11 个变更。删除的是 `textures/gui/demo_background.png`（`DemoIntroScreen` 在 79.0 被删除，唯一消费者消失），旧包里的同名覆盖因此成为死资源，属红线 13 的「删」；其余是金蒲公英与新幼年生物贴图、美术更新、语言键与 8 个 core 顶点着色器的 lightmap 采样微调。当前实现 `Gui79Upgrades` 只清理 `demo_background.png`，其余按红线 12/13 不迁移。

## 1. 版本与证据

- 版本映射：`78.1` = 26.1-snapshot-4，`79.0` = 26.1-snapshot-5（[05.md](../research/resource-pack-versions/05.md:228)、[05.md](../research/resource-pack-versions/05.md:264)）。
- `version.json`：26.1-snapshot-4 = `{resource 78.1, data 97.1}`；26.1-snapshot-5 = `{resource 79.0, data 98.0}`。
- 客户端 JAR（sha1 与官方 version manifest 一致）：26.1-snapshot-4 `b21782e8a4d5ad265254824f7a7031a7017ee754`（37,388,222 B）；26.1-snapshot-5 `4c938df4f6ce3138ab38b488f3add8693918a7a0`（37,474,887 B）。
- 补丁 `refer/diff/78.1-79.0.patch`：2,974 行，45 个文件（34 改 + 9 增 + 2 删），100 个 hunk，+1,615/−489，全部在 `net/minecraft/client/**`。
- 全量 JAR 比对：条目 28,950 → 29,024；`assets/` 10,387 → 10,402（+16 / −1 / 11 改）；`data/` +68 / −25 / 1,222 改；`.class` +37 / −21 / 420 改；其余 4 条（`META-INF` 3 + `version.json`）。

## 2. 补丁在改什么

| 分组 | 文件数 | 内容 |
| --- | --- | --- |
| `model/animal` + `animation/definitions` + `model/geom` | 11 | 幼年 axolotl/dolphin/squid/turtle 模型拆成 `Adult*`/`Baby*`（新增 6 个文件），新增 `BabyAxolotlAnimation`（806 行）；`AxolotlModel` 删除 |
| `gui/screens` | 9 | `DemoIntroScreen` 删除（演示界面改为通用 `PopupScreen` + `popup/background` 精灵）；`WorldOptionsScreen`、`DifficultyButtons`（新）、`HasGamemasterPermissionReaction`（新）、`AbstractGameRulesScreen` 等 |
| `gui/render` + `gui/components` + `GuiGraphics` | 10 | GUI 渲染管线与弹窗重构 |
| `renderer/entity` | 7 | 幼年生物渲染器改为按年龄选模型/贴图（`AxolotlRenderer` 用 `axolotl_%s_baby.png`、`DolphinRenderer`、`GlowSquidRenderer`、`SquidRenderer`、`TurtleRenderer`），`AxolotlRenderState` |
| `renderer` 根 | 4 | `RenderPipelines`、`LevelRenderer`、`ItemBlockRenderTypes`、`FeatureRenderDispatcher` |
| `multiplayer/ClientPacketListener` / `player/LocalPlayer` / `particle/GlowParticle` / `data/models/BlockModelGenerators` / `Minecraft` | 5 | 内部逻辑与数据生成 |

## 3. 资源层面的实际变化

### 3.1 删除：`demo_background.png`

`DemoIntroScreen` 是它唯一的消费者，79.0 删除该类并把演示界面改成通用弹窗（`popup/background` 精灵在 79.0 之前就存在）。`atlases/gui.json` 的目录源是 `gui/sprites`，所以 `textures/gui/demo_background.png` 从来不会进入图集；旧包的覆盖在新版只会成为永不加载的死文件。

### 3.2 变更：8 个 core 顶点着色器的 lightmap 采样

`entity.vsh`、`rendertype_entity_decal.vsh`、`rendertype_item_entity_translucent_cull.vsh`、`rendertype_leash.vsh`、`rendertype_text.vsh`、`rendertype_text_background.vsh`、`rendertype_text_intensity.vsh`、`rendertype_translucent_moving_block.vsh` 各有一行相同改动（每个文件 −6 字节）：

```glsl
-lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);
+lightMapColor = texture(Sampler2, UV2 / 16);
```

`Sampler2` 仍是 `sampler2D`，没有 uniform 增删，`LightTexture` 也不在本补丁内。另一个同时使用光照图的 include（`smooth_lighting.glsl`，两端相同）把同一个 `UV2` 按 16×16 光照图归一化：`texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)))`，即 `UV2 ∈ [0,255]`、光照贴图 16×16，`texelFetch(Sampler2, UV2 / 16, 0)` 恰好取到 `(block, sky)` 对应的纹素。新行把同一坐标当归一化 uv 且没有半纹素偏移：在 `[0,15]` 内是插值/错位，超过 1 后全部 clamp 到边缘。旧覆盖保留 `texelFetch` 仍是合法 GLSL、照常编译（不影响加载），只是渲染结果与新原版不同。按红线 13「改」的原则，`Shader79Upgrades` 跟随原版把这一行改写成 `texture(Sampler2, UV2 / 16)`（允许空白差异），作者改过的采样表达式保持原样。

### 3.3 新增与美术更新

- 新增 16 个资产：金蒲公英的 `blockstates`/`items`/`models`/`textures/block/golden_dandelion.png` 共 7 个；幼年 axolotl 5 个变体、`dolphin_baby`、`glow_squid_baby`、`squid_baby`、`turtle_baby` 贴图共 9 个。
- 变更的美术：`entity/chicken/chicken_warm_baby.png`（8/256 像素）、`entity/rabbit/rabbit_brown_baby.png`（40/1024 像素）。
- `lang/en_us.json`：7,809 → 7,822 键，+13 / −0 / 改值 0（金蒲公英方块与两种字幕、幼年鸡与幼年马字幕）。

### 3.4 数据侧

`data/` +68 / −25 / 1,222 改，属数据包侧，与资源包迁移无关。

## 4. 迁移对比

| 资源变化 | 迁移语义 | 当前实现 | 结论 |
| --- | --- | --- | --- |
| `textures/gui/demo_background.png` 删除 | 删：唯一消费者（`DemoIntroScreen`）在 79.0 消失，旧包覆盖成为死资源（红线 13） | `Gui79Upgrades` 删除并告警 | **已实现** |
| 8 个 core vsh 的 `texelFetch` → `texture` | 改：跟随原版改写 lightmap 采样表达式，作者自定义的采样不动 | `Shader79Upgrades` 改写，成功时静默 | **已实现** |
| 金蒲公英、幼年生物贴图、语言键、字幕 | 增 | 无 | 不迁 |
| 幼年鸡/兔贴图美术更新 | 改（美术不可迁移） | 无 | 不迁 |
| 幼年模型/动画拆分、GUI 重构、粒子不透明 | 内部代码 | 无 | 不迁 |

当前代码位置：

- `PackFormatHistory.FORMATS` 含 79（[core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java)）。
- `ModernPackUpgrades.apply` 的 `79.0` 分支调用 `Gui79Upgrades`（删除 `textures/gui/demo_background.png` 与其伴随 `.mcmeta`，并记录原因）和 `Shader79Upgrades`（改写 core vsh 的原版 lightmap 采样行）；单测 `ModernFormat79UpgradeTest`。
- [migration-gaps.md](../research/migration-gaps.md) 已登记 79.0 行为「缺」。

## 5. 结论与完善方案

**结论**：79.0 没有解析契约或路径映射变化；唯一可执行的迁移（删除失去消费者的 `demo_background.png`）已在 `Gui79Upgrades` 实现。

**P1（已实现）**：`ModernPackUpgrades` 的 `79.0` 分支调用 `Gui79Upgrades.apply(workspace)`：

1. 存在 `assets/minecraft/textures/gui/demo_background.png` 时删除它，并删除同名 `.mcmeta`（若有）。
2. 告警说明：原版 79.0 删除了 `DemoIntroScreen`，演示界面改用 `popup/background` 精灵，旧图没有消费者（红线 13 的删除原因记录）。
3. 只处理 `assets/minecraft/` 命名空间；其它 GUI 贴图不动。
4. 4 个单元测试覆盖：删除两个文件、保留其它 GUI 贴图、文件不存在时无动作、自定义命名空间不动。

**光照采样行（已实现）**：红线 13 没有「保留原样」的选项——改得动就改，改不动就删。8 个 core vsh 的旧行 `texelFetch(Sampler2, UV2 / 16, 0)` 与新行 `texture(Sampler2, UV2 / 16)` 不等价（§3.2），但原版自己在 79.0 做了这个改动，所以跟随原版是唯一可证明的「改」：`Shader79Upgrades` 只在表达式确实是原版那一行（允许空白差异）时替换，作者自定义的采样保持原样。保留旧行不影响加载（仍是合法 GLSL），只是渲染与新原版不同；删掉整个文件又会连带丢掉作者对同一文件的其他改动，因此选择改写而不是删除。

**不迁移清单**（红线 12/13）：金蒲公英与新幼年生物贴图、语言键、字幕、幼年鸡/兔美术更新、幼年模型与动画、GUI 渲染重构。
