# Format 70.0 → 70.1 源码级变更分析（25w41a → 25w42a）

> 依据 `refer/diff/70.0-70.1.patch`（5887 行、100 文件：93 个修改 + 5 个新增 + 2 个删除、298 hunk、+1709/−1199，全部位于 `net/minecraft/client/`）。
> 版本锚点：本补丁未改动 `ReportEnvironment.java`，也没有任何版本串；70.0 / 70.1 的格式号取自两份客户端快照的 `version.json`（格式映射见 [resource-pack-versions/README.md](../../research/resource-pack-versions/README.md)）。
> 快照：`C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/c_25w41a.jar`（sha1 `506f7c3162e0e19f4fd915268374379f35ea2591`、30,837,432 B、`{resource 70.0, data 89.0}`、world 4653、`build_time` 2025-10-09T13:38:14Z）与同目录 `c_25w42a.jar`（sha1 `69479469a0c1ed7cd80ea45ed6c36aa07fc36001`、30,909,155 B、`{resource 70.1, data 90.0}`、world 4654、`build_time` 2025-10-14T12:45:04Z）。
> 资产比对：`assets/` 10250 → 10250 条目：新增 0 / 删除 0 / 变更 13（逐文件 sha1，再按 PNG 解码逐像素复核）。

## 核心结论

1. **资源条目没有增删**：`assets/` 10250 → 10250，13 个变更 = `lang/en_us.json` + 12 张铜箱贴图；没有任何路径改名、删除或新增。
2. **铜箱贴图只是美术重绘**：12 张全部保持 64×64 画布与路径，逐像素有真实改色（其中 2 张另把全透明像素的 RGB 归零）。包内覆写仍然有效，属于红线 13 的「改（美术）」→ 不迁移。
3. **语言文件是「增」与文本修正**：7688 → 7695 键（+7 / −0 / 改 2），新增的是聊天队列提示与 Realms 备份类型名，改的是两条 `subtitles.*` 的拼写（`Nauilus` → `Nautilus`）。
4. **Java 侧的大改动之一是文本渲染管线重写**：`ActiveTextCollector`、`TextAlignment`、`ActiveArea`/`EmptyArea` 取代了各控件里的零散绘制与命中测试；不涉及任何资源包 JSON 字段。
5. **另一大改动是把生物群系字段搬到 `EnvironmentAttributes`**：雾色/水雾、云高与不透明度、背景音乐、环境音改由世界属性系统提供；这是世界/数据包数据，不是资源包定义。
6. **颜色数学从 pow2.2 近似改为精确 sRGB**：`MipmapGenerator` 删除 `POW22` 表，`ARGB.lerp` 在两处改为 `ARGB.srgbLerp`；只是渲染结果更准，资源格式不变。
7. **因此 70.1 对资源包没有可迁移的定义变化**：`ModernPackUpgrades` 不需要 `70.1` 分支；70.0 已实现的三项迁移（天体图集、GUI 效果背景、`LineWidth`）在 70.1 中没有任何相关资产再变。

## 1. 版本跃迁与文件分组

70.0 首发于 25w41a（2025-10-09），70.1 首发于 25w42a（2025-10-14），两者都是快照；本补丁即 25w41a → 25w42a。以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| `gui/screens` | 28 | `ChatScreen`、`DeathScreen`、`DemoIntroScreen`、`Screen`、`TitleScreen`、`BackupConfirmScreen` 等；`inventory/` 的 `BookEditScreen`、`BookViewScreen`、`LecternScreen`、`MerchantScreen`、`BeaconScreen`、`PageButton`；`worldselection/`、`reporting/`、`packs/TransferableSelectionList` |
| `gui/components` | 24 | `ChatComponent`、`AbstractWidget`、`AbstractButton`、`AbstractStringWidget`、`StringWidget`、`MultiLineLabel`、`MultiLineTextWidget`、`SplashRenderer`、`SpriteIconButton`、`TabButton` 等 |
| `gui/font` | 10 | `FontSet`、`AtlasGlyphProvider`、`PlayerGlyphProvider`、`PlainTextRenderable`、`TextRenderable`、新增 `ActiveArea`/`EmptyArea`、`glyphs/` 的 `BakedGlyph`/`BakedSheetGlyph`/`EmptyGlyph` |
| `renderer` | 10 | `GameRenderer`、`LevelRenderer`、`RenderPipelines`、`DimensionSpecialEffects`、`texture/MipmapGenerator`、`texture/SpriteContents`、`texture/OverlayTexture`、`fog/environment/AirBasedFogEnvironment`、`fog/environment/WaterFogEnvironment`、`debug/LightDebugRenderer` |
| `gui` 根 | 5 | 新增 `ActiveTextCollector`、新增 `TextAlignment`、`Font`、`GuiGraphics`、`Gui` |
| `resources` | 5 | `SplashManager`、`sounds/BiomeAmbientSoundsHandler`、`sounds/RidingMinecartSoundInstance`、新增 `sounds/RidingEntitySoundInstance`、删除 `sounds/RidingHappyGhastSoundInstance` |
| 根 | 4 | `Minecraft`、`Camera`、`GuiMessage`、`StringSplitter` |
| `gui/render` | 4 | `GuiRenderer`、`state/ColoredRectangleRenderState`、`state/GlyphRenderState`、`state/GuiTextRenderState` |
| `multiplayer` | 3 | `ClientLevel`、`ClientPacketListener`、`MultiPlayerGameMode` |
| `sounds` | 2 | `MusicManager`、删除 `MusicInfo` |
| `color` | 1 | `ColorLerper` |
| `data` | 1 | `data/Main` |
| `gui/navigation` | 1 | `ScreenRectangle` |
| `particle` | 1 | `FlyStraightTowardsParticle` |
| `player` | 1 | `LocalPlayer` |
| **合计** | **100** | 93 改 + 5 增 + 2 删 |

### 1.1 快照与资产差分

| 条目 | 25w41a | 25w42a | 变化 |
|---|---|---|---|
| `assets/` 条目总数 | 10250 | 10250 | 0 |
| 新增 | — | — | 0 |
| 删除 | — | — | 0 |
| 变更 | — | — | 13（`lang/en_us.json` + 12 张铜箱贴图） |

语言文件 `assets/minecraft/lang/en_us.json`（487154 → 487544 B，7688 → 7695 键，+7 / −0 / 改 2）：

- 新增 7 键：`chat.queue.tooltip`（`Click to display next message`）与 `mco.backup.entry.worldType.{adventureMap, experience, inspiration, minigame, normal, unknown}`。
- 修改 2 键：`subtitles.entity.baby_nautilus.eat`（`Baby Nauilus eats` → `Baby Nautilus eats`）、`subtitles.entity.nautilus.eat`（`Nauilus eats` → `Nautilus eats`）。
- 删除 0 键。

铜箱贴图 `assets/minecraft/textures/entity/chest/copper*.png`：12 张全部 64×64 → 64×64（画布不变），逐像素可见差异如下（另有 2 张把全透明像素的 RGB 从 (1,1,1,0) 归零，肉眼不可见）：

| 文件 | 可见像素差异 | 透明像素差异 |
|---|---|---|
| `copper.png` | 305 | 0 |
| `copper_exposed.png` | 228 | 0 |
| `copper_exposed_left.png` | 183 | 0 |
| `copper_exposed_right.png` | 164 | 0 |
| `copper_left.png` | 252 | 0 |
| `copper_oxidized.png` | 194 | 0 |
| `copper_oxidized_left.png` | 153 | 0 |
| `copper_oxidized_right.png` | 186 | 2554 |
| `copper_right.png` | 222 | 0 |
| `copper_weathered.png` | 279 | 0 |
| `copper_weathered_left.png` | 260 | 0 |
| `copper_weathered_right.png` | 222 | 2554 |

## 2. 分类与红线

| 变化 | 类别 | 处置 |
|---|---|---|
| `en_us` 新增 7 个键 | 增 | 不处理（红线 13「增」；包内语言文件缺新键时由原版回退） |
| `en_us` 2 条 `subtitles.*` 拼写修正 | 改（文本值） | 不处理；包内自带的旧文案仍能正常显示 |
| 12 张铜箱贴图重绘 | 改（美术） | 不处理；画布、路径、UV 不变，包覆写继续有效 |
| 文本/字体渲染管线重写 | 零影响 | 不处理 |
| `EnvironmentAttributes` 接管雾/云/音乐/环境音 | 数据侧（非资源包） | 不处理 |
| `MipmapGenerator` / `ARGB.srgbLerp` 颜色数学 | 零影响 | 不处理 |
| `MusicInfo` 删除、骑乘音效重构 | 零影响 | 不处理 |
| `RenderPipelines.LINES` 关闭深度写入 | 零影响 | 不处理 |

红线对照：本边界没有「删」的资源，也没有「挪」的路径；唯一的「增」是语言键，唯一的「改」是美术与文本值。按红线 12–14，资源包迁移不需要任何动作。

## 3. 子文档索引

- [text-and-font-refactor.md](text-and-font-refactor.md)：文本收集器、`TextAlignment`、`ActiveArea`/`EmptyArea`、控件 `visitLines` 改造与聊天队列展开。
- [environment-attributes-and-color.md](environment-attributes-and-color.md)：`EnvironmentAttributes` 接管的旧生物群系字段、sRGB 颜色数学、渲染与音效侧的配套修改。

## 4. 实现对比

| 位置 | 现状 |
|---|---|
| `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22` | `FORMATS` 已含 `70 70.1`，70.1 被当作独立节点 |
| `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:69-75` | 只有 `70.0` 分支（天体别名 + `CelestialMoonUpgrade` + `Gui70Upgrades` + `Shader70Upgrades`）；`70.1` 无分支，直通 |
| `core/src/test/java/top/syshub/viarp/convert/ModernFormat70UpgradeTest.java` | 只覆盖 70.0，没有 70.1 用例 |
| `docs/diff/format-69-to-70/README.md` | 已声明 70.1（25w42a）不在其补丁范围；本文补齐 |
| `docs/research/migration-gaps.md` | 原本没有 70 / 70.1 行；本次补 70.1 行 |

### 4.1 结论

当前实现对 70.1 是**完善**的：70.1 没有需要转换的资源包定义变化，直通就是正确行为。不应为了「覆盖」而新增空的 `70.1` 分支（红线 14：每个节点只处理当前节点的真实变化），也不需要为「什么都不做」写单测。

## 5. 观察项

1. 70.0 节点的两项迁移（GUI 效果背景两图合一、`LineWidth` uniform → 顶点属性）已由 `Gui70Upgrades` / `Shader70Upgrades` 实现，细节见 [format-69-to-70/README.md](../format-69-to-70/README.md)；它们不影响 70.1。
2. 铜箱贴图与 70.0 的 `horse_zombie.png` 同类：原版美术更新，包覆写按同一画布继续生效；只有画布或 UV 变化才需要迁移。
3. `MipmapGenerator` 的 sRGB 改动会影响所有纹理的 mipmap 结果，但它读取的是像素，不读资源包结构；71.0 的 `mipmap` 元数据迁移不受影响。
4. 数据包 `pack_version` 89.0 → 90.0 与资源包无关：本模组只转换资源包。
