# 格式 99.0 → 100.0 差异文档

99.0 = 26.4-snapshot-2，100.0 = 26.4-snapshot-3（`refer/pack-version-changes.md`:115）。

> **证据基准**
> - 源码补丁：`refer/diff/99.0-100.0.patch`，13 195 行、223 个文件（全部位于 `net/minecraft/client/`：184 改 + 31 新增 + 8 删除）、546 个 hunk、+4 664/−3 069。补丁里没有任何版本字面量，版本归属取自 `refer/pack-version-changes.md`:115 与 `docs/research/resource-pack-versions/06.md`:37。
> - 官方变更说明：`docs/research/resource-pack-versions/06.md`:37-45（100.0）只列了两项：新增 `minecraft:freezing` 粒子、移除 `minecraft:item_snowball` 粒子。
> - 客户端 JAR（官方 version manifest）：26.4-snapshot-2 sha1 `57390e151851510972714846a752c6b8307f7fae`（41,582,220 字节，`version.json` 的 `pack_version`：resource 99.0 / data 122.1）、26.4-snapshot-3 sha1 `96611d3cbefeae43527552fd008a7031b6f46e71`（41,918,883 字节，resource 100.0 / data 123.0）。按 zip 条目 CRC-32 全量比对 `assets/`：10 646 → 10 696 条，**新增 58、删除 8、更改 13**。

## 核心结论

1. **官方 100.0 的两项变更都在粒子**：新增 `minecraft:freezing`、移除 `minecraft:item_snowball`（`06.md`:41-45）。原版从未提供过 `particles/item_snowball.json`，JAR 差分里也没有任何 `item_snowball` 资产被删；真正受影响的是**包里自己写的** `assets/minecraft/particles/item_snowball.json`——粒子类型不存在后它没有任何消费者。
2. **未列入官方清单、但确实发生的资产变化：9 个 `shaders/core/*.fsh`** 把雾计算移到 OIT 累积之前，并删掉 OIT 专用的预乘 `fogColor` 局部变量。`apply_fog(...)` 的参数表与 `FogColor` uniform 未变，旧覆写仍然能编译链接（详见 [shaders-and-fog-order.md](shaders-and-fog-order.md)）。
3. **社交交互界面被拆成 Friends / Player Interactions / Player Options 三套界面**（105 个 gui 文件），连带从原版资产里删掉 8 个 GUI 精灵（4 个 png + 4 个 `.mcmeta`）、新增 16 个。删除的 png 与新增的 png 内容都不同，**不是改名**（详见 [gui-sprites-and-friends-refactor.md](gui-sprites-and-friends-refactor.md)）。
4. **`en_us.json` 8564 → 8651 键：只增 87 键、不删键**（`gui.socialInteractions.*` 仍在，`gui.friends.*` / `gui.player_interactions.*` / `gui.player_options.*` 新增）。语言键不属于结构迁移。
5. **实体与模型：新增内容，既有画布零变化。** 新生物 frostbite（`frostbite.png` / `frostbite_baby.png` / `frostbite_outer_layer.png`）、新方块 icicle / ice_crystal、新物品 ice_ball。`LayerDefinitions` 只新增 frostbite 条目；`DrownedModel` 改用共享的 `HumanoidModel.createBodyLayerWithCustomLeftArmsAndLegs`，画布仍是 64×64。
6. **贴图管线内部重构**：删除 `AbstractTexture`、`CubeMapTexture`、`Dumpable`、`DynamicTexture`、`MipmappedTexture`、`ReloadableTexture`、`SimpleTexture`、`TickableTexture` 八个类，改由 `TextureResources` 承载；`AtlasManager` 新增 `tick()`（推进图集动画帧）与 `dumpAllSprites()`。资源路径与 JSON Schema 不变。
7. **迁移已落地**：`ModernPackUpgrades` 的 100.0 分支（`removeRetiredResources100`）删除无消费者的 4 个 GUI 精灵、`friends/loading.png.mcmeta` 与 `particles/item_snowball.json`，存在才删并告警；`friends/button*.png.mcmeta` 保留（对应 png 仍被使用）。9 个 core `.fsh` 的旧覆写仍可链接，不迁移（§4）。

## 1. 版本跃迁与文件分组

| 分组 | 文件数 | 代表文件与内容 |
| --- | --- | --- |
| `gui` | 105 | 界面拆分（`FriendsButton`、`PlayerFaceWidget`、`PlayerSkinWidget`、`TabNavigationBar`、`ScaledWidgetSprites`）、`Gui` / `Hud` / `GuiGraphicsExtractor`、abuse report 草稿、调试条目（`DebugEntryChunkLoadStatus` / `DebugEntryChunkSectionStatus` / `DebugEntryLightmapTexture`） |
| `renderer` | 58 | 贴图管线（新增 `TextureResources`、改 `TextureAtlas` / `TextureManager` / `Stitcher` / `SkinTextureDownloader`，删 8 个旧类）、实体渲染器（`FrostbiteRenderer`、`FrostbiteOuterLayer`、`CreeperRenderer`、`EnchantTableRenderer` 等）、`LevelRenderer` / `PostChain` / `PostPass` / `SkyRenderer` / `WeatherEffectRenderer` |
| `particle` | 14 | 新增 `FreezingParticle`；`ParticleResources` 注册变化；若干粒子构造器改用精灵集 |
| `model` | 13 | `HumanoidModel`、`FrostbiteModel`、`BabyFrostbiteModel`、`DrownedModel`、`LayerDefinitions`、`ModelLayers`、`EndermanModel` |
| `resources` | 9 | `AtlasManager`、`PalettedTextureManager`、`ItemTransform`、`MapTextureManager`、5 个声音实例 |
| 根 | 7 | `Camera`、`KeyboardHandler`、`Minecraft`、`MouseHandler`、`OptionInstance`、`Options`、新增 `PresenceSharing` |
| `multiplayer` | 6 | `ClientLevel`、`MultiPlayerGameMode`、`ChunkBatchSizeCalculator`、举报相关（`ChatReport` / `Report` / `ReportingContext`） |
| `sounds` | 4 | `SoundEngine`、`MusicManager`、`SoundPreviewHandler`、`ChunkedSampleByteBuf` |
| `data` | 3 | `BlockModelGenerators`、`ItemModelGenerators`、`ModelTemplates`（新增 `ICICLE` / `ICICLE_BASE` 模板） |
| `player` | 2 | `FirstPersonHandsAndItems`、`LocalPlayer` |
| `animation` | 1 | `KeyframeAnimation` |
| `color` | 1 | `ColorLerper` |

### 1.1 资产差分（JAR 复核，assets/ 全量）

**删除 8 个**（全部在 `textures/gui/sprites/` 下）：

- `friends/button.png.mcmeta`、`friends/button_disabled.png.mcmeta`、`friends/button_highlighted.png.mcmeta`（对应的 png 仍在）
- `friends/loading.png`、`friends/loading.png.mcmeta`
- `friends/remove.png`
- `pause_menu/social_interactions.png`
- `toast/social_interactions.png`

**新增 58 个**（按家族）：

| 家族 | 数量 | 内容 |
| --- | --- | --- |
| icicle / ice_crystal / ice_ball / frostbite 资源 | 34 | blockstates 2、items 4、方块模型 13、物品模型 4、方块贴图 7、物品贴图 4 |
| 粒子与效果 | 8 | `particles/freezing.json`、`particle/freezing_0..5.png`（6）、`mob_effect/freezing.png` |
| GUI 精灵 | 16 | friends 12（含 `background_light`、`presence_*`、`profile*`、`sort_*`、`tab*`）、`pause_menu/feedback`、`pause_menu/other_players`、`widget/loading.png` 及其动画边车 |

**更改 13 个**：

| 路径 | 变化 |
| --- | --- |
| `lang/en_us.json` | 547,774 → 553,846 字节，8564 → 8651 键（0 删、87 增） |
| `lang/deprecated.json` | 30,143 → 32,508 字节 |
| `shaders/core/block.fsh`、`entity.fsh`、`item.fsh`、`particle.fsh`、`rendertype_beacon_beam.fsh`、`rendertype_crumbling.fsh`、`rendertype_entity_shadow.fsh`、`rendertype_lines.fsh`、`text.fsh` | 雾/OIT 顺序调整（见 [shaders-and-fog-order.md](shaders-and-fog-order.md)） |
| `textures/gui/sprites/friends/background.png`、`friends/friends.png` | 美术更新（173 → 173、219 → 166 字节） |

## 2. 变更分类与红线判定

| 类别 | 证据 | 红线判定 |
| --- | --- | --- |
| **增**（新内容） | `freezing` 粒子的描述/贴图/效果图标、icicle / ice_crystal / ice_ball / frostbite 的模型与贴图、16 个界面精灵 | 红线 12：不猜测、不补齐。旧包不可能有这些内容，忽略 |
| **删**（原版 GUI 精灵） | 8 个删除路径（§1.1） | 红线 13「删」：包里有就删（含同名边车）；`friends/button*.png.mcmeta` 例外，见 [gui-sprites-and-friends-refactor.md](gui-sprites-and-friends-refactor.md) |
| **删**（粒子类型） | `ParticleTypes.ITEM_SNOWBALL` 移除、`ParticleResources` 注销 `SnowballProvider`（补丁 :10357） | `assets/minecraft/particles/item_snowball.json` 已无消费者，包里有就删 |
| **改**（着色器） | 9 个 core `.fsh` 的雾/OIT 顺序 | 旧覆写仍可编译链接 → 不迁移，只记录 |
| **改**（美术/文案） | 两个语言文件、2 个 friends png | 覆写仍按原路径生效，不处理 |
| **挪** | 无：删除的 png 与新增的 png sha1 均不同 | 不适用 |

## 3. 子文档索引

| 子文档 | 内容 |
| --- | --- |
| [gui-sprites-and-friends-refactor.md](gui-sprites-and-friends-refactor.md) | 界面拆分、8 删 16 增的 GUI 精灵、`.mcmeta` 边车判定、语言键 |
| [shaders-and-fog-order.md](shaders-and-fog-order.md) | 9 个 `.fsh` 的统一改写、契约兼容性、是否迁移 |
| [particles-and-new-content.md](particles-and-new-content.md) | `item_snowball` 粒子类型移除、`freezing` 新增、frostbite/icicle 新内容、贴图管线内部重构 |

## 4. 迁移实现对比与结论

### 4.1 现状核对

| 检查项 | 当前实现 | 结论 |
| --- | --- | --- |
| 100.0 分派 | `ModernPackUpgrades` 的 `else if (major == 100 && minor == 0)`（`core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java`:180）调用 `removeRetiredResources100` | 已实现 |
| 粒子 JSON | `RETIRED_PARTICLE_DEFINITIONS_100` = `particles/item_snowball.json`，存在才删并告警 | 已实现 |
| 死 GUI 精灵 | `RETIRED_GUI_SPRITES_100` = 4 个 png + `friends/loading.png.mcmeta`，存在才删并告警；`friends/button*.png.mcmeta` 保留 | 已实现 |
| 着色器 | 100.0 没有对应的 `Shader*Upgrades`；9 个 `.fsh` 的旧覆写仍可链接 | 无需迁移 |
| 文档 | `docs/research/migration-gaps.md` 的 100.0 行 | 已更新为「已实现」并指向本文档 |
| 可达性 | `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java`:15 的 `LAST_CLIENT_TARGET = PackFormat.of(97, 1)`；`:24` 的 FORMATS 已列出 `98 99 100 100.1 100.2 101 102 103 104` | 100.0 已登记但当前不可达；规则先写好，等上限推进即可生效 |

### 4.2 落地情况

| 项 | 落地内容 | 依据 |
| --- | --- | --- |
| 删除已无消费者的原版 GUI 精灵 | `case 100` → `removeRetiredResources100(workspace, RETIRED_GUI_SPRITES_100, …)`：4 个 png（`friends/loading.png`、`friends/remove.png`、`pause_menu/social_interactions.png`、`toast/social_interactions.png`）与 `friends/loading.png.mcmeta`，存在才删并告警说明原版已移除；`friends/button*.png.mcmeta` 对应的 png 仍在用，保留 | JAR 差分；红线 13「删」 |
| 删除失效的粒子描述 | `removeRetiredResources100(workspace, RETIRED_PARTICLE_DEFINITIONS_100, …)`：`assets/minecraft/particles/item_snowball.json` 存在才删并告警 | `ParticleTypes.ITEM_SNOWBALL` 移除、`ParticleResources` 注销 |
| 测试 | `ModernFormat100UpgradeTest` 5 用例：删除与告警、仍在用的 GUI 边车保留、自定义命名空间不动、其它格式节点不生效、空包安静 | `./gradlew test` |
| 不迁移 | 9 个 `.fsh`、语言键、新增资产 | §2 |

由于 `LAST_CLIENT_TARGET` 仍是 97.1，100.0 的规则暂不可达；测试直接调用 `ModernPackUpgrades.apply(PackFormat.of(100, 0), workspace)`，等上限推进后自然走格式链。

## 5. 观察项

1. 官方 100.0 清单没有提 9 个 `.fsh` 的重排——补丁不含 `assets/`，这类变化只能靠 JAR 差分发现。
2. `friends/button*.png.mcmeta` 的九宫格参数（`nine_slice` 200×20、border 3）原样出现在新增的 `friends/tab.png.mcmeta` 里，说明这是布局职责转移而不是随意丢弃；因此只删 png 及其边车，不删按钮仍在使用的 `.mcmeta`。
3. `friends/loading.png`（`d3b787…`）≠ `widget/loading.png`（`b23de6…`）；`pause_menu/social_interactions.png` 与旧 `toast/social_interactions.png` 内容相同（`12d6a3…`），但都 ≠ `pause_menu/other_players.png`（`fb549c…`）。没有可确认的改名。
4. `AtlasManager` 新增 `tick()` 推进图集动画帧（补丁 :92-97），同时删除了 `TickableTexture` 等旧接口。
5. `en_us.json` 的 87 个新增键里，`gui.socialInteractions.*` 一个都没删：旧键只是不再被代码使用，包的旧语言覆写不会报错。
