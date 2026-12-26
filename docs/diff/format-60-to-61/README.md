# Format 60 → 61 源码级变更分析（25w19a → 25w20a）

> 依据 `refer/diff/60-61.patch`：76 文件 = 49 修改 + 25 新增 + 2 删除，+2268/−913。
> 版本锚点：`ReportEnvironment.java` 补丁 :4242-4253「25w19a」→「25w20a」。
> 快照比对：25w19a 客户端 JAR sha1 `2b50bc6b71e02f68d5dfa7f1bfb07b84f28b8cc2`（29,335,804 B，`{resource 60, data 76}`，world 4427）→ 25w20a sha1 `a6e694c5c5468b2aa7fbd86b20496428d9248dd8`（29,479,639 B，`{resource 61, data 77}`，world 4428）。

## 核心结论

1. **唯一会静默破坏作者资源的变更是 core 着色器契约**（6 个文件，全部为「改」）：
   - `entity.vsh` 的 lightmap 采样加了 `#ifndef EMISSIVE` 守卫；
   - `rendertype_clouds.vsh` 由「每面 4 顶点 + 实例化」改为「每面 6 顶点 + 顶点索引」；
   - `rendertype_crumbling.{vsh,fsh}` 与 `rendertype_translucent_moving_block.{vsh,fsh}` 补上雾。
2. 这三类变更都不会让旧覆写编译失败，而是静默画错（读取未绑定 sampler / 顶点错位 / 无雾），只能靠迁移或告警发现。
3. 资产差分：条目 9718 → 9728，**新增 10 / 删除 0 / 变更 11**。新增 10 全是新内容（`music_disc_tears` 3 件 + 5 个 GUI 精灵 + 2 个边车）→ 红线 12 不补齐。
4. 变更 11 = 6 个着色器 + `lang/en_us.json`（+92 键）+ `texts/{credits.json,splashes.txt}` + 2 张 pale_oak 船贴图（画布不变的美术微调）。除着色器外均无需迁移。
5. **当前实现已由 `case 61` → `Shader61Upgrades` 补齐**（`entity.vsh` 守卫、云顶点表展开、两个雾阶段），并有 `IntermediateFormat61UpgradeTest`；判定细节与保护条件见 §4/§5。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，76 个文件按目录互斥分组：

| 分组 | 数量 | +/− | 内容 |
|---|---|---|---|
| `gui/` | 49 | +1806/−765 | 对话框框架（21 个文件，含 10 个新 screen 与 body/input/submit 处理器）、字体文本提取重构（`Font`/`BakedGlyph`/`GlyphRenderTypes`/`GuiRenderer`，删除 `TextRenderState`）、`NowPlayingToast`、各界面与小控件 |
| `renderer/` | 9 | +65/−81 | `RenderPipelines`（EMISSIVE snippet）、`GameRenderer`/`LevelRenderer`（雾上移）、`FogRenderer`、`AtmosphericFogEnvironment`（雨雾起点 −400→−160、天空光阈值 8）、`CloudRenderer`（去实例化）、`MapRenderer`、`ScreenEffectRenderer`、`SheepRenderState` |
| `sounds/` | 4 | +110/−30 | `MusicFrequency` 选项、Now Playing toast、`MusicInfo` 访问器、`SoundEngine` |
| 根（`client/`） | 4 | +50/−13 | `ClientBootstrap`、`KeyboardHandler`、`Minecraft`、`Options`（`musicFrequency`/`showNowPlayingToast`） |
| `multiplayer/` | 4 | +155/−22 | `ClientCommonPacketListenerImpl`、`ClientPacketListener`、`ClientSuggestionProvider`、`ReportEnvironment` |
| `resources/` | 2 | +5/−0 | `sounds/SoundInstance`、`sounds/AbstractSoundInstance`（`event()` 访问器） |
| `quickplay/` | 1 | +1/−2 | `QuickPlay` |
| `player/` | 1 | +7/−0 | `LocalPlayer` |
| `data/` | 1 | +1/−0 | `models/ItemModelGenerators`（`music_disc_tears`） |
| `color/` | 1 | +68/−0 | `ColorLerper`（新增，染料颜色插值） |

合计 49+9+4+4+4+2+1+1+1+1 = 76，+2268/−913。

### 1.1 快照与资产差分

用两个官方客户端 JAR 对 `assets/**` 逐条目 sha1 比对：

- 条目 9718 → 9728：**新增 10 / 删除 0 / 变更 11**。
- 新增 10（全部是 25w20a 的新内容）：
  - `items/music_disc_tears.json`（98 B）、`models/item/music_disc_tears.json`（121 B）、`textures/item/music_disc_tears.png`（16×16）；
  - `textures/gui/sprites/dialog/warning_button{,_disabled,_highlighted}.png`（均 20×20）；
  - `textures/gui/sprites/icon/music_notes.png`（16×128 = 8 帧 16×16）+ `.mcmeta`（每帧 `time:2`）；
  - `textures/gui/sprites/toast/now_playing.png`（160×32）+ `.mcmeta`（`nine_slice`，border 4）。
- 删除 0。
- 变更 11：

| 资源 | 字节 | 变化 |
|---|---|---|
| `shaders/core/entity.vsh` | 1065 → 1089 | lightmap 采样加 `#ifndef EMISSIVE` |
| `shaders/core/rendertype_clouds.vsh` | 2344 → 2612 | 顶点 24 → 36，`gl_InstanceID` → `gl_VertexID` |
| `shaders/core/rendertype_crumbling.vsh` | 389 → 626 | 补雾 |
| `shaders/core/rendertype_crumbling.fsh` | 337 → 622 | 补雾 |
| `shaders/core/rendertype_translucent_moving_block.vsh` | 414 → 651 | 补雾 |
| `shaders/core/rendertype_translucent_moving_block.fsh` | 298 → 583 | 补雾 |
| `lang/en_us.json` | 460850 → 466763 | 键 7280 → 7372（+92 / −0） |
| `texts/credits.json` | 186992 → 209417 | 制作名单更新 |
| `texts/splashes.txt` | 9238 → 9321 | 标题标语更新 |
| `textures/item/pale_oak_boat.png` | 215 | 16×16，38 像素在两色间互换 |
| `textures/item/pale_oak_chest_boat.png` | 260 | 16×16，33 像素在两色间互换 |

- pale_oak 两张船贴图只是 `(250,239,238)` 与 `(231,227,225)` 两种颜色的重新分布，画布、路径与 alpha 不变 ⇒ 原版美术微调，作者覆写无需迁移。
- `lang` 的 92 个新键全是对话框命令、唱片与音乐、mco 等新内容的文案（增）。
- 其余 `data/**` 与 `.class` 的变化（每快照高比例重排混淆名）不在资源包范围。

### 1.2 core 着色器契约变化

详见子文档 [shader-contracts.md](shader-contracts.md)。摘要：

- `entity.vsh`：`ENTITY_TRANSLUCENT_EMISSIVE` 改用不含 `Sampler2` 的 `ENTITY_EMISSIVE_SNIPPET`（补丁 :4607-4635）。旧覆写仍在 EMISSIVE 管线上 `texelFetch(Sampler2, ...)` → 读取未绑定采样器。
- `rendertype_clouds.vsh`：`CloudRenderer` 去掉索引缓冲与实例化，改成 `draw(0, 6 * quadCount)`（补丁 :4298-4358）。旧覆写按「每 quad 4 顶点 + 实例序号」索引 → 面顶点整体错位。
- `rendertype_crumbling` / `rendertype_translucent_moving_block`：雾渲染从 `LevelRenderer` 移到 `GameRenderer` 并在整帧统一绑定（补丁 :4359-4462、:4463-4579、:4693-4739），这两个阶段改为真正应用雾。

## 2 变更分类与红线 12–14 判定

| 变化 | 类 | 红线判定 | 需要迁移 |
|---|---|---|---|
| 6 个 core 着色器 | 改 | 旧包既有内容在新版的定义方式变了（采样器/顶点契约/雾），必须等价适配 | 是（§5） |
| `music_disc_tears`、5 个 GUI 精灵与 2 个边车 | 增 | 新版本新加内容，不猜测、不补齐 | 否（红线 12） |
| `lang/en_us.json` +92 键 | 增 | 同上 | 否 |
| `credits.json` / `splashes.txt` | 改 | 不是资源包契约，作者覆写照常生效 | 否 |
| pale_oak 船贴图 | 改 | 画布与 UV 不变，只是原版美术更新 | 否 |
| 字体提取重构、对话框框架、音乐系统、雾上移等 Java 变化 | 内部 | 无资源路径/字段变化 | 否 |

## 3 子文档索引

- [shader-contracts.md](shader-contracts.md)：6 个着色器的 old/new 对照、失效模式、可精确改写的条件与边界。

## 4 迁移实现对比

`PackFormatHistory.FORMATS` 含 61，`IntermediatePackUpgrades` 的 `case 61` 调用 `Shader61Upgrades`：

- `ShaderBoundaryDiagnostics.inspect` 只处理 85/93/96，与本节点无关；
- `IntermediateFormat61UpgradeTest` 覆盖 7 个用例（entity 守卫/已有守卫/额外引用，clouds 展开/半匹配，雾补齐/旧 `fog.glsl` 阻塞）。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| `entity.vsh` 的 EMISSIVE 守卫 | 改 | 能（精确插入守卫） | 已实现（`case 61`） |
| `rendertype_clouds.vsh` 顶点契约 | 改 | 有条件能（结构精确匹配时） | 已实现（`case 61`） |
| crumbling / moving block 补雾 | 改 | 有条件能（并依赖 60 的 `fog.glsl`） | 已实现（`case 61`） |
| 新增精灵与唱片物品 | 增 | 不需要 | 无需迁移 |
| 船贴图 / lang / credits | 改/增 | 不需要 | 无需迁移 |

### 4.1 结论：已补齐

补齐前，旧包若覆写了这 6 个阶段，61 之后会静默画错且没有告警：

- `entity.vsh` 在 EMISSIVE 管线（发光实体/物品）上采样未绑定的 `Sampler2`，结果依赖驱动，通常是全黑；
- `rendertype_clouds.vsh` 把 6 个顶点当 4 个用，云面片错位/破面；
- 两个雾阶段少了雾，远景物体会突兀。

现在 `Shader61Upgrades` 在结构可证明时精确改写并告警，不可证明时只告警保留；雾阶段还会先检查包内 `fog.glsl` 是否已是 60 之后的 API。

## 5 完善方案（已实现）

按优先级（P0 必做，P1 建议，P2 可选）；以下方案已随本页一起实现于 `Shader61Upgrades`，保留作为判定记录。

### 5.1 P0：`Shader61Upgrades` 处理 `entity.vsh`

- 新建 `core/src/main/java/top/syshub/viarp/convert/intermediate/Shader61Upgrades.java`，在 `IntermediatePackUpgrades` 的 `case 61:` 调用。
- 只扫描 `assets/minecraft/shaders/core/`（与 [Shader34Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader34Upgrades.java)、[Shader38Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader38Upgrades.java) 一致：自定义命名空间没有装载入口）。
- 匹配：文件里恰好一次 `lightMapColor = texelFetch(Sampler2, UV2 / 16, 0);`，且没有 `EMISSIVE` 宏（作者已处理）。
- 改写：在该行外包 `#ifndef EMISSIVE` / `#endif`（保持缩进）。
- 保护条件：`lightMapColor` 或 `Sampler2` 在声明与该赋值之外还有引用，或赋值出现多次 → 告警保留。
- 告警文案建议：`format 61 skips the lightmap fetch when EMISSIVE is defined; added the guard to the entity vertex shader`。
- 测试：`IntermediateFormat61UpgradeTest`：加守卫、已有守卫不动、自定义 shader 告警。

### 5.2 P1：`rendertype_clouds.vsh`

- 匹配：恰好一次 `int index = gl_InstanceID * 3;`、一次 `vertices[(direction * 4) + (isInsideFace ? 3 - gl_VertexID : gl_VertexID)]`，且 `vertices` 数组恰好 24 个 `vec3(...)` 条目。
- 改写：
  1. `vertices` 每组 4 个顶点 `[v0,v1,v2,v3]` → `[v0,v1,v2,v2,v3,v0]`（共 36 条，与具体坐标值无关，作者改过的坐标也能保留）；
  2. `int index = gl_InstanceID * 3;` → `int quadVertex = gl_VertexID % 6;` + `int index = (gl_VertexID / 6) * 3;`；
  3. `direction * 4` → `direction * 6`，`3 - gl_VertexID` → `5 - quadVertex`，行尾 `gl_VertexID` → `quadVertex`。
- 不匹配 → 告警保留（沿用 [Shader51Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader51Upgrades.java) 的「能证明意图才改」原则）。
- 测试：原版结构迁移后与 25w20a 原版逐行等价；半匹配告警。

### 5.3 P2：`rendertype_crumbling` / `rendertype_translucent_moving_block` 补雾

- 先检查包内是否覆写 `shaders/include/fog.glsl`：若它有旧版 `linear_fog` 而没有 `apply_fog`（60 的重写尚未迁移，见 migration-gaps 的 60 行），则告警保留，不能插入 `apply_fog`（会编译失败）。
- vsh：`#version 150` 后插 `#moj_import <minecraft:fog.glsl>`；在 `out vec4 vertexColor;` 前插两个 `out float`；`gl_Position = ...;` 后插两行 distance。
- fsh：导入 + `in float` 两行；`fragColor = color * ColorModulator;` → `color = color * ColorModulator;` + `fragColor = apply_fog(...)`。
- 只在完全匹配旧结构时改，否则告警。
- 测试：四文件各自迁移；旧 `fog.glsl` 时告警不改。

### 5.4 文档与登记

- 本 README + 子文档；`docs/diff/README.md` 加 `60 → 61` 行；`docs/research/migration-gaps.md` 加 61 行。
- 若实现，提交信息建议 `feat(convert): 格式 61 迁移 core 着色器契约`（未获提交指令前不提交）。

### 5.5 验证

- `./gradlew test`（新测试 + 全量）；`./gradlew checkArchitecture`（不涉及 MC 引用）。
