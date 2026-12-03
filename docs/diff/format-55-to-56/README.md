# Format 55 → 56 源码级变更分析（1.21.5 → 25w15a）

本文档基于反混淆源码补丁 [refer/diff/55-56.patch](../../../refer/diff/55-56.patch)（**219 个客户端类文件**：179 改 + 39 新增 + 1 删除，共 **11892 行** diff、**630** 个 hunk、**+4060 / −1843**），结合 `1.21.5` / `25w15a` 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量 sha1 比对与 **2608 张变更 PNG 的逐张解码像素比对**，梳理资源包格式从 **Format 55**（`1.21.5` ～ `1.21.5-pre1`）跃迁至 **Format 56**（`25w15a` 起）的全部客户端源码与资产变化。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"1.21.5"` → `"25w15a"` 为锚点确认（[补丁 :9851-9852](../../../refer/diff/55-56.patch#L9851-L9852)，文件 diff 起点 [补丁 :9844](../../../refer/diff/55-56.patch#L9844)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 55, data 71}` 与 `{resource 56, data 72}`（`world_version` `4325` → `4422`）。*

**核心结论**

1. **GUI 渲染整体换成「状态对象 + 统一提交」体系，但这是引擎内部重构，资源包的 JSON 契约没有变**：新增 `gui/render/` 包（`GuiRenderer`、`GuiRenderState`、`TextureSetup`、`GuiLayer` + 7 个 `pip` 渲染器）与 `gui/render/state/` 包（`BlitRenderState`、`GuiTextRenderState`、`GuiItemRenderState` 等 8 个 + 6 个 `state/pip`），`GuiGraphics` 的 `PoseStack` 换成 `Matrix3x2fStack`、`BufferSource` 换成 `GuiRenderState`（[补丁 :1592](../../../refer/diff/55-56.patch#L1592)）。**玩家侧的 `blit`/`blitSprite`/`NineSlice` 语义与 `gui/` sprite 元数据 schema 全部保持**（`GuiSpriteScaling` 的 `NineSlice`/`Stretch` 判定代码原样保留，只是参数由 `RenderType` 换成 `RenderPipeline`）。
2. **`texture.blur` 的消费者在本边界被移除，但 `texture` 段仍在 schema 内**：`AbstractTexture` 删掉 `protected boolean defaultBlur` 与 `setFilter(TriState, boolean)`，`ReloadableTexture` 不再记录 `defaultBlur`，`RenderStateShard.TextureStateShard` 的构造器由 `(ResourceLocation, TriState, boolean)` 收窄为 `(ResourceLocation, boolean)`（[补丁 :10531-10614](../../../refer/diff/55-56.patch#L10531-L10614)、[:11618-11670](../../../refer/diff/55-56.patch#L11618-L11670)）。但 `textures/**/*.png.mcmeta` 的 `{"texture":{"blur":…,"clamp":…}}` 解析类在两版 JAR 里都存在（1.21.5 的 `hmn.class`、25w15a 的 `hoo.class`，字段含 `blur;clamp`）。⇒ **\"blur 不再驱动过滤\"，不是\"blur 被拒解析\"**（见 §2.2 与 §5 第 2 条）。
3. **4 个 title 边车被删是本边界唯一的资产删除，且不是\"定义变更\"**：`textures/gui/title/` 下的 `edition.png.mcmeta`、`minceraft.png.mcmeta`、`minecraft.png.mcmeta`、`realms.png.mcmeta`（内容全部是 `{"texture":{"blur":true}}`）在 25w15a 消失，四张 PNG 本体仍在。对应 `LogoRenderer` 改用 `RenderPipelines.GUI_TEXTURED` 管线 + `GuiLayer.TITLE_SCREEN_JAVA_EDITION` 图层（[补丁 :3249-3272](../../../refer/diff/55-56.patch#L3249-L3272)）。旧包覆写这 4 份边车在 56 起无消费者（见 §2.3）。
4. **「2608 张贴图重新编码」经逐张像素验证后不是格式迁移**：用 `zipfile` + `PIL` 对 `assets/minecraft/textures/` 全量比对 1.21.5 → 25w15a，结果是 **changed 2608 / 像素完全一致 2057 / 像素不同 549 / 尺寸不同 2**。即 **78.9% 的「变更」只是 PNG 编码器重写**（解码后 RGBA 逐字节相同），剩下 549 张是原版美术微调（尺寸全同），仅 `entity/ghast/ghast.png` 与 `ghast_shooting.png` 从 64×32 放大到 128×64。**没有任何一张是「旧包写法失效」的定义变更**（见 §2.4）。
5. **`locator_bar` 系列是纯新增（红线 12）**：`textures/gui/sprites/hud/locator_bar_{background,player,arrow_up,arrow_down}.png` + 3 份 `.mcmeta`（`nine_slice` 12×5 / `tile` 14×5 两种 scaling），由新增的 `LocatorBarRenderer` 消费（[补丁 :4282-4385](../../../refer/diff/55-56.patch#L4282-L4385)）。52 及更早的包不可能提供这些精灵。
6. **`happy_ghast` / `dried_ghast` / 16 色 `harness` 全部是新增内容**：127 条新增资产里，28 张 `dried_ghast_hydration_*`、18 张 `textures/entity/equipment/happy_ghast_body/*_harness.png`、16+16 份 item/harness 定义与贴图、2 张 `entity/ghast/happy_ghast*.png`、1 张 `happy_ghast_spawn_egg.png` 全是新方块的配套资源。按红线 12 一律不迁移。
7. **项目对本边界零实现，是正确的**：`IntermediatePackUpgrades` 没有 `case 56`，55→56 落到 `default`。与「补丁无资源包定义变更、资产变更全部是新增或编码重写」的事实一致。

---

## 1. 版本与格式跃迁事实（219 个文件全览）

按职责把 [refer/diff/55-56.patch](../../../refer/diff/55-56.patch) 的 **219** 个文件划分为互斥的 **8 组**（`41 + 68 + 38 + 3 + 30 + 10 + 6 + 23 = 219`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| GUI 渲染新体系 | 41 | `gui/render/**`（29：`GuiRenderer` 546 行、`GuiRenderState`、`TextureSetup`、`GuiLayer` 枚举 40 层、`pip/` 7 个 + 2 个 `package-info`、`state/` 8 个 + `state/pip/` 7 个）、`gui/contextualbar/**`（4 个新增）、`gui/font/**`（3：`Font` 改 `TextRenderState` 抽取、`FontTexture` 给 `BakedGlyph` 传 `GpuTexture`、`BakedGlyph` 改字段）、`gui/` 其它（5：`GuiGraphics` 最大改动 1090 行、`LayeredDraw` 删除、`Gui`、`GuiMessageTag` 等） | **有**（`GuiGraphics` 重写，但 sprite 契约不变，见 §2.1） |
| GUI 屏幕 | 68 | `gui/screens/**`：`AbstractContainerScreen`、全部容器 GUI、`TitleScreen`、`WinScreen`、`AdvancementsScreen`、配方书、`SocialInteractionsScreen` 等 | 无（改用新 API，资源路径不变） |
| GUI 组件 | 38 | `gui/components/**`：`LogoRenderer`、`AbstractButton`、`EditBox`、`toasts/**`、`debugchart/**`、`PlayerTabOverlay`、`SubtitleOverlay` 等 | **有**（`LogoRenderer` 与 4 个 title 边车删除相关，见 §2.3） |
| 旁观者菜单 | 3 | `gui/spectator/**`：`SpectatorMenu`、`TeleportToPlayerMenuCategory`、`TeleportToTeamMenuCategory` | 无 |
| 渲染器与纹理 | 30 | `renderer/**`（26：`GameRenderer`、`LevelRenderer`、`RenderPipelines`、`RenderType`、`RenderStateShard`、`ScreenEffectRenderer`、`SkyRenderer`、`MapRenderer`、`item/**` 9 个等）+ `renderer/texture/**`（4：`AbstractTexture`、`ReloadableTexture`、`TextureAtlasSprite`、`SkinTextureDownloader`） | **有**（`texture.blur` 消费点移除，见 §2.2） |
| 客户端模型 | 10 | `model/GhastModel`、`HappyGhastModel`（新增）、`HappyGhastHarnessModel`（新增）、`PigModel`、`QuadrupedModel`、`SheepModel`、`WolfModel`、`geom/LayerDefinitions`、`ModelLayers`、`PartNames` | 无（模型几何，贴图 UV 由原版决定） |
| 数据生成器 | 6 | `data/models/BlockModelGenerators`、`EquipmentAssetProvider`、`ItemModelGenerators`、`model/ModelTemplates`、`TextureMapping`、`TextureSlot`：为 `dried_ghast` / `happy_ghast` / `harness` 产出新资产 | 无（`runData` 侧，产出即 §2.5 的新增资产） |
| 客户端其它 | 23 | `Camera`、`Minecraft`、`Options`、`GameNarrator`、`KeyboardHandler`、`NarratorStatus`、`main/Main`、`particle/FireflyParticle`、`player/LocalPlayer`、`server/IntegratedServer`、`telemetry/ClientTelemetryManager`、`waypoints/ClientWaypointManager`（新增）、`multiplayer/**`（6）、`resources/**`（4，含 `EquipmentClientInfo.HAPPY_GHAST_BODY`、`RidingHappyGhastSoundInstance`） | 无 |

> 补丁只覆盖 `net/minecraft/client/**`（219 个文件路径前缀全部是 `net/minecraft/client/`）。**唯一删除的类是 `gui/LayeredDraw.java`**（[补丁 :2682](../../../refer/diff/55-56.patch#L2682)）。

### 1.1 两个快照的资产与版本比对

| 项目 | 1.21.5（format 55） | 25w15a（format 56） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `b88808bbb3da8d9f453694b5d8f74a3396f1a533` | `a12b375db4d067af9653557e7e3c8a61fa1016c5` |
| 客户端 JAR 大小 | 28984409 B | 29132986 B |
| `version.json` 的 `pack_version` | `resource 55` / `data 71`（`world_version` 4325） | `resource 56` / `data 72`（`world_version` 4422） |
| JAR 条目总数 | 25955 | 26243 |
| JAR 内 `assets/` 条目数 | 9581 | 9704 |
| `assets/` 新增 / 删除 / 变更 | — | **127 / 4 / 2610** |
| `textures/` 变更张数 | — | 2608（其中**像素完全一致 2057**，像素不同 549，尺寸不同 2） |
| `shaders/` 清单与内容 | 86 个 | 86 个（**零差异**：无增删、内容 sha1 全同） |
| `post_effect/` 清单与内容 | 6 个 | 6 个（**零差异**） |
| `atlases/` 清单与内容 | 14 个 | 14 个（**零差异**） |
| `lang/` | — | `en_us.json` 与 `deprecated.json` 变更 |

> 关键：**2634 条资产变化里只有 4 条删除和 127 条新增是「真正的集合变化」**，2610 条「变更」中 2608 条是贴图（2057 条纯编码重写），2 条是 `lang/*.json`。判定必须建立在像素级证据上，而不是「变更数」。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 28（`textures/block/`） | `dried_ghast_hydration_{0,1,2,3}_{bottom,east,north,south,tentacles,top,west}.png` | 新方块 `dried_ghast` 的 4 个水合等级 × 7 个面，见 §2.5 |
| 新增 18（`textures/entity/`） | `equipment/happy_ghast_body/{16 色}_harness.png` + `ghast/happy_ghast.png`、`happy_ghast_baby.png` | 新坐骑与挽具，见 §2.5 |
| 新增 17（`models/item/`） | `{16 色}_harness.json` + `happy_ghast_spawn_egg.json` | 同上 |
| 新增 17（`textures/item/`） | `{16 色}_harness.png` + `happy_ghast_spawn_egg.png` | 同上 |
| 新增 16（`equipment/`） | `{16 色}_harness.json` | 挽具装备资产定义，见 §2.5 |
| 新增 16（`items/`） | `{16 色}_harness.json` + `dried_ghast.json` + `happy_ghast_spawn_egg.json` | 同上 |
| 新增 7（`textures/gui/`） | `sprites/hud/locator_bar_background.png(.mcmeta)`、`locator_bar_player.png`、`locator_bar_arrow_up.png(.mcmeta)`、`locator_bar_arrow_down.png(.mcmeta)` | 见 §2.5 |
| 新增 5（`models/block/`） | `dried_ghast.json` + `dried_ghast_hydration_{0..3}.json` | 见 §2.5 |
| 新增 1（`blockstates/`） | `dried_ghast.json` | 见 §2.5 |
| 删除 4 | `textures/gui/title/{edition,minceraft,minecraft,realms}.png.mcmeta` | 见 §2.3 |
| 变更 2608（`textures/`） | `block` 847、`item` 561、`entity` 419、`gui` 410、`particle` 213、`trims` 39、`mob_effect` 37、`map` 35、`painting` 29、`misc` 11、`environment` 5、`font/nonlatin_european.png` 1、`colormap/grass.png` 1 | 见 §2.4（2057 纯编码 / 549 像素微调 / 2 尺寸变化） |
| 变更 2（`lang/`） | `en_us.json`、`deprecated.json` | `deprecated.json` 由客户端 classpath 加载，不从资源包读取 |

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类（仅诊断）：GUI 渲染状态体系重构

| 层 | 1.21.5（55） | 25w15a（56） |
| :--- | :--- | :--- |
| 图形上下文 | `GuiGraphics` 持有 `PoseStack` + `MultiBufferSource.BufferSource`，逐次 `blit` 立即提交 | `GuiGraphics` 持有 `Matrix3x2fStack` + `GuiRenderState`，每个元素生成 `GuiElementRenderState` 后由 `GuiRenderer` 排序合批 |
| 深度 | `MAX_GUI_Z = 10000F` / `MIN_GUI_Z = -10000F`，调用方自管 z | `START_DEPTH = 0F` / `DEPTH_STEP = 0.01F`，按 `GuiLayer` 栈自动分层 |
| 管线句柄 | `Function<ResourceLocation, RenderType>`（如 `RenderType::guiTextured`） | `RenderPipeline`（如 `RenderPipelines.GUI_TEXTURED`） |
| sprite 缩放 | `GuiSpriteScaling` 的 `NineSlice`/`Stretch` 判定 | **同一套 `GuiSpriteScaling`**，只是 `blitNineSlicedSprite` 的首参换成 `RenderPipeline`（[补丁 :2068-2070](../../../refer/diff/55-56.patch#L2068-L2070)） |
| 3D 物品/实体 | 各屏幕自己 `BufferSource.getBuffer` | 统一走 `pip/` 的 `PictureInPictureRenderer`（旗帜、书、实体、图表、告示牌、皮肤 7 种） |

**判定：资源包侧零影响（pass-through 正确），但有一个需要记住的副作用。** 作者覆写的 `textures/gui/sprites/**` 与 `.png.mcmeta` 里的 `gui.scaling`（`nine_slice` / `tile` / `stretch`）在 56 **仍然按原语义生效**——判定代码 `GuiGraphics.blitSprite` 的 `instanceof NineSlice` 分支原样保留，只是内部改用 `RenderPipeline`。真正变化的是**元素提交时机**（不再立即绘制），这会影响「同帧内多次绘制之间的状态依赖」这种极少数自定义行为，但与资源文件格式无关。

### 2.2 A 类（仅诊断）：`texture.blur` 的消费者移除

| 层 | 1.21.5（55） | 25w15a（56） |
| :--- | :--- | :--- |
| `AbstractTexture` | 有 `protected boolean defaultBlur`；`setFilter(TriState triState, boolean bl)` 内部 `triState.toBoolean(this.defaultBlur)` | 字段与该方法**删除**；新增 `setUseMipmaps(boolean)`（[补丁 :11618-11650](../../../refer/diff/55-56.patch#L11618-L11650)） |
| `ReloadableTexture.apply` | `this.defaultBlur = textureContents.blur();` 后 `doLoad(nativeImage, bl2, bl)` | 删掉赋值行，其余不变（[补丁 :11660-11670](../../../refer/diff/55-56.patch#L11660-L11670)） |
| `RenderStateShard.TextureStateShard` | 构造器 `(ResourceLocation, TriState, boolean)`，`toString` 打印 `blur=` | 构造器 `(ResourceLocation, boolean)`，`toString` 只剩 `mipmap=`；`MultiTextureStateShard.Entry` 由 `(id, blur, mipmap)` 收窄为 `(id, mipmap)`（[补丁 :10531-10614](../../../refer/diff/55-56.patch#L10531-L10614)） |
| 调用点 | `abstractTexture.setFilter(entry.blur, entry.mipmap)` | `abstractTexture.setUseMipmaps(entry.mipmap)`（不再传 blur） |
| `.mcmeta` 解析 | `hmn.class`：`blur;clamp` 两布尔 + record Codec | `hoo.class`：**同样的 `blur;clamp` 两布尔 + 同样的 Codec 形状** |

**判定：资源包侧零影响（pass-through 正确）。** 关键证据是**解析类没有跟着消失**：25w15a 的 `hoo.class` 与 1.21.5 的 `hmn.class` 常量池完全同形（`blur;clamp`、`(Z)Ljava/lang/Boolean;`、`(Ljava/lang/Boolean;Ljava/lang/Boolean;)L<cls>;`、`BOOL`），说明 `{"texture":{"blur":…,"clamp":…}}` **仍被解析**，只是 `blur` 不再被 `setFilter` 读取。

> **待 lead 复核的措辞**：严格说这不是「边车失去消费者」而是「边车的一个字段失去效果」。`clamp` 仍通过 `apply → doLoad(…, bl)` 生效，`mipmap` 走 `setUseMipmaps`，只有 `blur` 变成无副作用字段。因此**不应删除**作者的 `.png.mcmeta`（删掉会连带丢掉 `clamp` 与 `animation` 段），也不是需要迁移的定义变更。

### 2.3 B 类：4 个 title 边车被删（唯一的资产删除）

| 项目 | 1.21.5 | 25w15a |
| :--- | :--- | :--- |
| `gui/title/edition.png.mcmeta` | `{"texture":{"blur":true}}` | **不存在** |
| `gui/title/minceraft.png.mcmeta` | 同上 | **不存在** |
| `gui/title/minecraft.png.mcmeta` | 同上 | **不存在** |
| `gui/title/realms.png.mcmeta` | 同上 | **不存在** |
| 四张 PNG 本体 | 存在 | 全部仍在（`edition` 512×64、`minceraft` 1024×256、`minecraft` 1024×256、`realms` 512×256） |
| PNG 内容 | — | `minecraft`/`minceraft`/`realms` **逐字节未变**；只有 `edition.png` 像素有改动 |
| 消费代码 | `LogoRenderer` 用 `RenderType::guiTextured` | `LogoRenderer` 用 `RenderPipelines.GUI_TEXTURED`，JAVA EDITION 小标外面套 `pushGuiLayer(GuiLayer.TITLE_SCREEN_JAVA_EDITION)` / `popGuiLayer()`（[补丁 :3249-3272](../../../refer/diff/55-56.patch#L3249-L3272)） |

**判定：需要诊断、不需要迁移。** 这 4 份边车的内容只有 `blur: true`，而 `blur` 在 56 已无消费者（§2.2）。原版删掉它们是因为「不再需要用边车开模糊」——模糊改由图层/管线决定。

旧包若覆写这 4 份边车，在 56 起是**孤儿边车**（挂载对象仍存在，但内容不生效）。按「无法消费即删」口径的边界在这里要谨慎：**边车的挂载对象（PNG）还在，所以它不是"无挂载对象"的孤儿，而是"字段无效果"**。删掉它不会造成任何视觉差异（因为 `blur` 本来就没效果了），但也不必要——保留同样无害。**本项目选择不处理（pass-through）是正确的**：真正需要删除的孤儿边车是像 `bad_omen_121`（33 节点，PNG 被删）那种，本项不属于。

### 2.4 决定性证据：2608 张贴图重新编码 ≠ 格式迁移

**方法**：用 python `zipfile` 取两个 JAR 里 `assets/minecraft/textures/` 前缀下的全部同名 `.png`，先比字节，字节不同则用 `PIL` 解码为 RGBA 后逐像素比对。

| 分类 | 数量 | 占比 | 含义 |
| :--- | :--- | :--- | :--- |
| 字节不同、**解码后 RGBA 逐字节相同**、尺寸相同 | **2057** | 78.9% | **纯 PNG 编码器重写**（压缩参数/滤镜策略变化），内容零变化 |
| 像素内容不同、尺寸相同 | 549 | 21.0% | 原版美术微调（重绘/调色），不是定义变更 |
| 尺寸不同 | 2 | 0.1% | `entity/ghast/ghast.png` 与 `ghast_shooting.png`：64×32 → 128×64 |

**抽样量化**（`differing / 总像素`、`maxdelta` = 单通道最大差值）：

| 文件 | 尺寸 | 差异像素 | maxdelta | 判定 |
| :--- | :--- | :--- | :--- | :--- |
| `textures/block/allium.png` | 16×16（256） | 24 | 253 | 像素微调 |
| `textures/block/candle.png` | 16×16（256） | 234 | 255 | 像素微调 |
| `textures/gui/sprites/advancements/box_obtained.png` | 200×26（5200） | 1210 | 255 | 像素微调 |
| `textures/item/apple.png` | 16×16（256） | **0** | 0 | **纯编码重写** |
| `textures/entity/banner/base.png` | 64×64（4096） | **0** | 0 | **纯编码重写** |
| `textures/particle/glitter_0.png` | 8×8（64） | **0** | 0 | **纯编码重写** |

549 张像素差异的目录分布（前 20）：`item` 77、`block` 52、`entity/banner` 39、`entity/shield` 39、`particle` 31、`gui/sprites/advancements` 28、`entity/wolf` 25、`entity/shulker` 18、`mob_effect` 18、`entity/bed` 16、`entity` 14、`entity/equipment/llama_body` 14、`entity/cat` 12、`gui/sprites/server_list` 11、`gui/sprites/hud/heart` 10、`entity/villager/profession` 9、`gui/sprites/icon` 9、`entity/boat` 8、`entity/zombie_villager/profession` 8、`gui/sprites/boss_bar` 8。注意这些**分散在 20+ 个互不相关的子目录**，进一步排除「某类贴图发生了系统性格式迁移」的可能。

**判定：不是格式迁移，无需任何处理。** 三条独立理由：

1. **2057 张（78.9%）内容完全没变**，只是 PNG 文件的字节变了。如果这是格式迁移，不可能有近八成「迁移」的结果与原文逐像素相同。
2. **549 张的变化是逐像素的局部美术调整**（`allium` 只改了 24/256 像素、`box_obtained` 改了 1210/5200），分布跨 20+ 个无关子目录，符合「原版美术批量过了一遍画笔」，不符合「某个 schema 变了导致所有该类贴图重排」。
3. **仅 2 张尺寸变化**，且都在 `entity/ghast/`——这是 `happy_ghast` 上线时把恶魂贴图分辨率翻倍（64×32 → 128×64）；字节码实证 `GhastModel.createBodyLayer()` 的 `LayerDefinition.create(mesh, 64, 32)` 两版完全相同，即**模型 UV 空间未变**，旧包覆写的 64×32 图仍按原布局正常渲染。实测「旧图 2× 最近邻放大」与「新图」有 3232/8192 像素不同，说明新图是**重新绘制**的高分辨率稿，不是机械放大。

> 若按「文件 sha1 变了就认为需要迁移」，将得出「2608 张贴图都要重编码」的荒谬结论——这既无技术依据（PNG 字节不是资源包契约），也会让项目对每个版本都产生海量假阳性。

### 2.5 红线 12：新增内容，一律不迁移

| 新增族 | 资产 | 说明 |
| :--- | :--- | :--- |
| `dried_ghast` 方块 | `blockstates/dried_ghast.json`、5 个 `models/block/dried_ghast*.json`、28 张 `textures/block/dried_ghast_hydration_*`、`items/dried_ghast.json` | 新方块，4 个水合等级（`DriedGhastBlock.HYDRATION_LEVEL`）× 7 个面（含新增的 `tentacles` 纹理槽，[补丁 :545](../../../refer/diff/55-56.patch#L545)） |
| `happy_ghast` 坐骑 | `textures/entity/ghast/happy_ghast.png`（128×128）、`happy_ghast_baby.png`（64×64）、`models/model/HappyGhastModel`、`HappyGhastRenderer`、`items/models/textures` 各一套 spawn egg | 新生物 |
| 16 色挽具 | `equipment/{16}_harness.json`、`items/{16}_harness.json`、`models/item/{16}_harness.json`、`textures/item/{16}_harness.png`、`textures/entity/equipment/happy_ghast_body/{16}_harness.png` | 新增 `EquipmentClientInfo.LayerType.HAPPY_GHAST_BODY`（[补丁 :11735](../../../refer/diff/55-56.patch#L11735)） |
| `locator_bar` | 4 张 PNG + 3 份 `.mcmeta` | 新增 HUD 元素，见下 |

**`locator_bar` 的消费方式（用于确认它确实是新增而非改名）**：`LocatorBarRenderer` 的常量是 [补丁 :4302-4305](../../../refer/diff/55-56.patch#L4302-L4305)：

```java
private static final ResourceLocation LOCATOR_BAR_BACKGROUND = ResourceLocation.withDefaultNamespace("hud/locator_bar_background");
private static final ResourceLocation LOCATOR_BAR_DOT = ResourceLocation.withDefaultNamespace("hud/locator_bar_player");
// Map.of(1, "hud/locator_bar_arrow_up", -1, "hud/locator_bar_arrow_down")
```

这些 ID **不含 `textures/gui/sprites/` 前缀、也不含 `.png`**，因为 `atlases/gui.json` 用 `{"type":"minecraft:directory","prefix":"","source":"gui/sprites"}` 收录整个目录（该 atlas 在 25w07a 就已存在且三版内容一致，实测无变化）。

三份 `.mcmeta` 是**新增精灵自带的缩放元数据**，不是旧边车的改名：

```json
// locator_bar_arrow_up/down.png.mcmeta
{"gui":{"scaling":{"type":"tile","width":14,"height":5}}}

// locator_bar_background.png.mcmeta
{"gui":{"scaling":{"type":"nine_slice","width":12,"height":5,
  "border":{"left":5,"right":5,"top":1,"bottom":1}}}}
```

**判定：新增内容，不迁移（红线 12）。** 55 及更早的包不可能提供这些精灵，缺失时由原版兜底。

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [texture-bytes-not-format.md](texture-bytes-not-format.md) | 2608 张 PNG 的完整方法学与全量统计、2057/549/2 三类划分的判据、抽样像素差表、目录分布、ghast 两张尺寸变化的二次验证（2× 最近邻重采样假设被否）、以及「为什么 PNG 字节不是资源包契约」的论证 |
| [gui-render-and-blur.md](gui-render-and-blur.md) | `GuiGraphics`/`GuiRenderer`/`GuiRenderState` 的新体系逐层对照、`GuiLayer` 40 个枚举值、`TextureSetup` 的三种组合、`texture.blur` 消费链的完整拆除路径（`AbstractTexture` → `ReloadableTexture` → `RenderStateShard` → 各调用点）与 `hoo.class`/`hmn.class` 的 Codec 同形证据、4 个 title 边车删除的前因后果 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| GUI 渲染状态体系重构（`GuiRenderState` 等 41 文件） | 否（sprite 契约与 `gui.scaling` schema 不变） | — | pass-through 正确 |
| `texture.blur` 消费点移除 | 否（字段仍解析，只是无效果；删边车会误伤 `clamp`/`animation`） | — | pass-through 正确 |
| 4 个 `gui/title/*.png.mcmeta` 删除 | 否（孤儿字段，非孤儿边车；PNG 本体仍在） | — | pass-through 正确 |
| 2608 张贴图重编码（2057 纯编码 / 549 微调 / 2 尺寸变化） | 否（78.9% 内容零变化；其余为原版美术） | — | pass-through 正确 |
| `locator_bar` 系列（7 文件） | 否（新特性，红线 12） | — | 正确不处理 |
| `dried_ghast` / `happy_ghast` / 16 色 `harness` | 否（新内容，红线 12） | — | 正确不处理 |
| 其余 `gui/screens`、`model`、`multiplayer` 等约 120 文件 | 否 | — | pass-through 正确 |

**当前实现**：[IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L163) 没有 `case 56`，55→56 落到 `default` 分支（[:159-162](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159-L162)），工作副本原样输出、只提升 `pack_format`。**这与本边界的取证结论一致。** 测试目录下无 `IntermediateFormat55UpgradeTest` / `IntermediateFormat56UpgradeTest`（零实现边界通常不配测试，见 §5 第 4 条）。

### 4.1 为什么本边界不该照搬 52/57 的 `PostEffectUpgrades`

`case 52` 与 `case 57` 都调用 `PostEffectUpgrades` 并 `warnAssets("/shaders/core/", "/shaders/post/")`，因为它们各自伴随 post 链 schema 变更。本边界实测 `shaders/` 86 个文件与 `post_effect/` 6 个文件**清单与内容全部零差异**（sha1 逐个比对），若在这里也调用一次 `PostEffectUpgrades`，只会产出「检查了一遍、什么都没变」的空转与噪音警告。

### 4.2 为什么 `texture.blur` 不该按「死字段」删边车

对比 33 节点的 `bad_omen_121.png.mcmeta`：那里 PNG 被删、边车成了**无挂载对象**的孤儿，删边车是清理。本边界的 4 份 title 边车加上全库其余 6 份 `blur:true` 边车（`misc/{enchanted_glint_armor,enchanted_glint_item,nausea,credits_vignette,pumpkinblur,vignette}.png.mcmeta`），**挂载对象全部还在**，边车里的 `texture` 段只是其中一个字段失效。删掉它们的唯一后果是丢掉可能存在的 `clamp` 与非标准字段，属负收益。

---

## 5. 观察项

1. **本边界是本批最容易误判的一档，因为「变更数」极具误导性**：`assets/` 变更 2610 条、删除 4 条、新增 127 条，规模远超其余三个边界；但逐条查证后，**没有一条是旧包写法失效**。根因是 `assets/` 差分用的是 sha1，而 PNG 的 sha1 对编码参数极度敏感。**做任何格式边界判定前，必须先区分「字节变了」与「内容变了」。**
2. **`texture.blur` 的处置需要 lead 拍板措辞**：现有证据支持「仍解析、无效果」，不支持「失去消费者 / 应删除」。若 `docs/research/migration-gaps.md` 要记这一项，建议写成「56 起 `texture.blur` 不再驱动纹理过滤（`clamp`/`mipmap`/`animation` 仍生效），边车保留」，而不是「边车无消费者，需删除」。
3. **`GuiRenderState` 体系与 54→55 的实体渲染状态重构是同一轮工作的两段，但只有本段触及资源语义**（title 边车与 blur 字段）。两者不可合并判定：54→55 完全零 `assets/` 变更，55→56 有 4 条删除与 127 条新增。
4. **本边界零实现，因此也没有回归测试**：这在「确认零影响」前提下可以接受，但意味着如果未来有人改动 `moveTexturePairs` 或 `PostEffectUpgrades` 的触发条件，`case 56` 的缺席不会被任何测试保护。建议在 `PackFormatHistory` 的覆盖率文档里显式登记「55→56 为已确认零迁移节点」，避免后人误以为遗漏。
5. **`ghast.png` 的尺寸翻倍不构成迁移需求，但值得记录**：它是本边界唯一一张「尺寸变了」的旧路径贴图。字节码实证两版的 `createBodyLayer()` 都调用 `LayerDefinition.create(mesh, 64, 32)`（`bipush 64` / `bipush 32`，见 [texture-bytes-not-format.md](texture-bytes-not-format.md) §5.3），**模型 UV 空间未变、只把美术稿提到 2× 分辨率**。由于模型 UV 按 `LayerDefinition` 声明的尺寸归一化，作者覆写的 64×32 图仍按原布局正常渲染（分辨率低于原版新稿，但不偏移）。⇒ **与 50 节点（猪牛 64×32→64×64 且 UV 重排、实测像素错位）性质不同，本项不需要也无法自动迁移，pass-through 正确**。
