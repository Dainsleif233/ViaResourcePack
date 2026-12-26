# 80.0 → 81.0：26.1 Snapshot 6 → 26.1 Snapshot 7

**结论先行**：这是 26.1 快照线内的一次大重构（206 个 Java 文件、690 个 hunk），但资源契约的净变化很小：`assets/` 新增 31 个文件、删除 0 个、变更 143 个。其中真正影响旧资源包语义的只有两处：方块模型的渲染层来源从「按方块的硬编码表」改为「按贴图像素的透明度 + 模型里的 `force_translucent`」，以及 9 个 core 着色器把光照贴图采样从 `UV2 / 16` 归一化为 `vec2(UV2 / 16) / textureSize(Sampler2, 0)`。前者保留了字符串形式的纹理条目（`Material.CODEC` 是 either），旧包仍可正常解析；后者在光照贴图仍为 16×16 时与旧式等价，旧覆写无需改动。其余变更（31 个幼体/幼体盔甲纹理、装备定义的 `humanoid_baby` 层、语言新键、12 张美术更新贴图、图集 single 源清理）都属「增」或零影响。**`ModernPackUpgrades` 的 81.0 分支**实现了一处迁移：旧包覆写那 110 个被原版钉住的玻璃/玻璃板/染色玻璃/红石粉模型时，把面纹理补成带 `force_translucent: true` 的对象形式（`TranslucentModel81Upgrades`），细节见 §6、§7。

## 1. 版本与证据

- 版本映射：`80.0` = 26.1 Snapshot 6，`81.0` = 26.1 Snapshot 7（[modern-pack-formats.md](../research/modern-pack-formats.md)）。
- `version.json`（读自 JAR 内）：26.1-snapshot-6 = `{resource 80.0, data 99.0}`，world 4774，protocol 1073742116，java 25，build 2026-02-03T12:45:30Z；26.1-snapshot-7 = `{resource 81.0, data 99.1}`，world 4775，protocol 1073742117，build 2026-02-11T09:24:14Z。
- 客户端 JAR（sha1 与官方 version manifest 一致）：26.1-snapshot-6 `c9028621e9dccd9b162d33b5188db8518299b792`（37,678,623 B）；26.1-snapshot-7 `ada715d3943e7584f04aca8ec44f5d3cd767353a`（37,841,491 B）。
- 补丁 `refer/diff/80.0-81.0.patch`：206 个文件（173 改 + 23 增 + 10 删），690 个 hunk，+4,281/−3,313，全部在 `net/minecraft/client/**`；没有 `ReportEnvironment` 版本串锚点，边界由 JAR 内 `version.json` 确认。
- 全量 `assets/` 比对（逐条目 sha1）：10,416 → 10,447；新增 31、删除 0、变更 143。

## 2. 补丁在改什么

| 分组 | 文件数 | +/− | 内容 |
| --- | --- | --- | --- |
| `renderer`（根） | 22 | +603/−1,051 | 渲染层来源重构：`ItemBlockRenderTypes` 18/367（删去整张方块→层表）、`GameRenderer` 67/176、`Sheets` 89/81（`MaterialMapper`→`SpriteMapper`）、`MipmapGenerator` 8/14、`SpriteContents`/`TextureAtlasSprite` |
| `gui/screens` | 15 | +389/−119 | 新增 `RestrictionsScreen` 111/0、`SelectWorldScreen`、`FileFixerAbortedScreen`；`WorldOpenFlows` 75/30、`ChatScreen` 69/32 |
| `renderer/block` | 16 | +376/−252 | `ModelBlockRenderer` 70/98、`LiquidBlockRenderer` 44/60、`FaceBakery`、`BakedQuadOutput`（新） |
| `renderer/chunk` | 7 | +372/−357 | `SectionRenderDispatcher` 297/150、`CompiledSectionMesh` 28/131、`SectionDraw`（取代 `SectionBuffers`） |
| 根 `client` | 6 | +352/−253 | `Camera` 273/43（投影矩阵重构）、`Minecraft` 69/116 |
| `multiplayer/chat` | 7 | +334/−36 | `ChatAbilities` 89/0（新）、`ChatListener` 58/35、`GuiMessage`/`GuiMessageTag` 移到本包、`ChatRestriction`（新） |
| `model/monster` | 11 | +279/−60 | 猪灵/僵尸幼体模型拆分为 `Baby*` 与 `Adult*` |
| `gui/components` | 3 | +261/−148 | `ChatComponent` 153/107、`CommandSuggestions` 104/37 |
| `resources/model` | 15 | +195/−211 | `Material` 重建到 `renderer/block/model`、`MaterialSet` 删除、`SpriteId`/`SpriteGetter`/`QuadCollection`（新）、`ModelBakery` 50/47 |
| `renderer/blockentity` | 14 | +156/−189 | `MaterialSet`→`SpriteGetter`（`BannerRenderer` 32/57 等） |
| `data/models` | 5 | +153/−104 | `BlockModelGenerators` 76/43、`TextureMapping` 50/42、`ItemModelGenerators` |
| `renderer/entity` | 19 | +104/−104 | 幼体渲染器与装备层 |
| `model`（根） | 1 | +89/−16 | `HumanoidModel` 盔甲部件集按槽位化，新增幼体盔甲网格 |
| `renderer/special` | 8 | +74/−85 | 特殊模型渲染器改用 `SpriteGetter` |
| `model/animal` | 8 | +68/−45 | 幼体动物模型拆分 |
| `model/npc` | 2 | +67/−2 | 新增 `BabyVillagerModel` |
| `renderer/texture` | 3 | +62/−20 | `MipmapGenerator`、`SpriteContents`、`TextureAtlasSprite` |
| 其余 | 46 | +488/−441 | `renderer/feature`、`gui/render`、`model/geom`、`renderer/state`、`renderer/item`、`particle`、`multiplayer`、`sounds`、`profiling`、`server` 等 |

## 3. 资源层面的实际变化

### 3.1 方块模型与材质（本次的核心语义变化）

- 纹理槽位值从「字符串」扩展为「字符串或对象」：`renderer/block/model/Material.java`（新）`Material(Identifier sprite, boolean forceTranslucent)`，`CODEC = Codec.either(SIMPLE_CODEC, FULL_CODEC)`，对象形式是 `{"sprite": "...", "force_translucent": true}`；`TextureSlots.parseEntry` 对非 `#` 引用一律走这个 codec。字符串形式完全保留，旧模型照常解析。
- 渲染层不再来自 `ItemBlockRenderTypes` 的方块表（整张表被删除），而是来自材质：`Material.Baked(sprite, forceTranslucent)` → `SpriteInfo(sprite, layer, itemRenderType)`，`layer = ChunkSectionLayer.byTransparency(sprite.transparency())`，其中 `SpriteContents.transparency = image.computeTransparency()`（按 PNG 像素：有半透明→TRANSLUCENT，有全透明→CUTOUT，否则 SOLID）。`force_translucent` 可把结果强制为 TRANSLUCENT。
- 原版给 110 个方块模型补了 `force_translucent`：玻璃、染色玻璃、玻璃板与红石粉（涉及 `block/glass`、`block/glass_pane_top`、16 色染色玻璃、`block/redstone_dust_*`）。
- `atlases/banner_patterns.json`、`atlases/shield_patterns.json`：删去 `single` 源（`entity/banner/banner_base`、`entity/shield/shield_base`/`shield_base_nopattern`）——这些精灵仍被同文件的 `directory` 源收录，只是不再重复声明；Java 侧常量同时改名为 `BANNER_BASE = entity/banner/banner_base`、`BANNER_PATTERN_BASE = entity/banner/base` 等。

### 3.2 着色器（变更 9，全部是 `.vsh`）

| 文件 | 80.0 | 81.0 | 变化 | 分类 |
| --- | --- | --- | --- | --- |
| `shaders/core/entity.vsh` | 1,590 | 1,651 | 光照贴图采样改为 `vec2(UV2 / 16) / textureSize(Sampler2, 0)` | B 零影响 |
| `shaders/core/item.vsh` | 761 | 822 | 同上 | B 零影响 |
| `shaders/core/rendertype_leash.vsh` | 597 | 658 | 同上 | B 零影响 |
| `shaders/core/rendertype_text.vsh` | 629 | 690 | 同上 | B 零影响 |
| `shaders/core/rendertype_text_background.vsh` | 575 | 636 | 同上 | B 零影响 |
| `shaders/core/rendertype_text_intensity.vsh` | 629 | 690 | 同上 | B 零影响 |
| `shaders/core/rendertype_translucent_moving_block.vsh` | 645 | 706 | 同上 | B 零影响 |
| `shaders/core/block.vsh` | 727 | 711 | 删去未使用的 `in vec3 Normal;` | B 零影响 |
| `shaders/core/terrain.vsh` | 795 | 779 | 同上 | B 零影响 |

没有 `.fsh` 变化。详见 [shaders-and-textures.md](shaders-and-textures.md)。

### 3.3 纹理（新增 31、删除 0、变更 12）

新增 31 个全是幼体内容：`entity/equipment/humanoid_baby/` 9 张（chainmail、copper、diamond、gold、iron、leather、leather_overlay、netherite、turtle_scute），`entity/piglin/piglin_baby.png`、`zombified_piglin_baby.png`，`entity/villager/baby/` 7 张 + `villager_baby.png`，`entity/zombie/` 4 张（drowned_baby、drowned_outer_layer_baby、husk_baby、zombie_baby），`entity/zombie_villager/baby/` 7 张 + `zombie_villager_baby.png`。

变更 12 张（画布尺寸全部不变，纯美术更新）：`block/{crimson_roots_pot,frogspawn,pink_petals,respawn_anchor_top}.png`、`entity/cat/cat_british_shorthair_baby.png`、`entity/horse/{donkey_baby,mule_baby}.png`、`entity/pig/pig_temperate_baby.png`、`entity/turtle/turtle_baby.png`、`entity/wolf/wolf_tame_baby.png`、`entity/zombie_villager/type/plains.png`、`item/pink_petals.png`。

### 3.4 装备定义、语言与图集

- `equipment/*.json`（8 个）：新增 `humanoid_baby` 层（`EquipmentClientInfo.LayerType.HUMANOID_BABY`），成年人的 `humanoid`/`humanoid_leggings` 不变。属「增」。
- `lang/en_us.json`：7,845 → 7,872 键（+27 / −0 / ~4，4 处是拼写修正）。新增键集中在聊天限制（`chat_restriction.*`、`restrictions_screen.*`）、世界升级（`upgradeWorld.*`）与一个 `subtitles.entity.baby_horse.land`。`lang/deprecated.json` 的弃用清单变长。属「增/文本改」。
- 图集源文件见 3.1；`post_effect/`、`blockstates/`、`items/`、`sounds.json`、`font/` 均未改。

### 3.5 旗帜与盾牌底色层的精灵拆分

- 80.0：`BannerRenderer` 用 `entity/banner/base.png` 画旗帜骨架、旗面底色层和图案底图；盾牌的 `entity/shield/base.png` 在带图案时同样兼作底色层，并且始终是图案底图。
- 81.0：底色层改用 `entity/banner/banner_base.png` 与 `entity/shield/shield_base.png`（`Sheets.BANNER_BASE`/`SHIELD_BASE`），`base.png` 只留给图案底图（`BANNER_PATTERN_BASE`/`SHIELD_PATTERN_BASE`）。两个旧文件在 81.0 仍被收录、仍被使用。
- 旧包只覆写 `base.png` 时，底色层在 81.0 会换回原版贴图；`BannerBase81Upgrades` 把旧文件（含 `.mcmeta`）复制到新路径恢复 80.0 的呈现。`base.png` 仍有用，所以是复制而不是移动；目标已存在说明作者提前适配，两边都保留、不覆盖也不告警。

## 4. 分类与红线

- **A 必须迁移（已实现）**：
  - 旧包覆写了那 110 个被钉住的方块模型时的渲染层。80.0 的层来自方块表（玻璃/玻璃板/染色玻璃/红石粉都是 TRANSLUCENT），81.0 改为按像素推导后，二值 alpha 的贴图会落到 CUTOUT；原版靠 `force_translucent` 钉回原样，旧包的字符串条目拿不到这项保证。`TranslucentModel81Upgrades` 按模型路径补上对象形式。
  - 旧包覆写的 `entity/banner/base.png`、`entity/shield/base.png`：底色层的精灵在 81.0 换成了 `banner_base`/`shield_base`，旧覆写只作用于图案底图。`BannerBase81Upgrades` 复制到新路径。
- **B 零影响**：9 个着色器（光照贴图采样在 16×16 贴图上与旧式等价；`Normal` 属性本来就未被使用）、12 张美术贴图、图集 `single` 源清理、语言文件、装备定义的新层。
- **C 不可迁移**：无。
- **增（红线 12，不处理）**：31 张幼体/幼体盔甲纹理、`humanoid_baby` 装备层、`force_translucent` 对象形式（可选字段）、27 个语言新键。
- 只考虑当前节点（红线 14）：本节点只看 80.0 → 81.0；更早/更晚节点的迁移各自负责。

## 5. 子文档

- [model-materials-and-render-layers.md](model-materials-and-render-layers.md)：`Material`/`SpriteId`/`SpriteMapper`、`force_translucent`、`byTransparency`、方块表删除、旧包的层判定差异与可迁移空间。
- [shaders-and-textures.md](shaders-and-textures.md)：9 个着色器的逐条判定、`textureSize` 归一化为何等价、`MipmapGenerator` 的线性平均、变更贴图清单。
- [entity-models-and-baby-content.md](entity-models-and-baby-content.md)：村民/僵尸/猪灵幼体模型的拆分、`humanoid_baby` 盔甲、31 张新纹理按渲染器分组。

## 6. 当前实现对比

| 项 | 位置 | 现状 |
| --- | --- | --- |
| 格式节点声明 | `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22` | `81` 在 `FORMATS` 中，可解析 |
| 迁移分派 | `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java` | 81.0 分支调用 `BannerBase81Upgrades.apply(workspace)` 与 `TranslucentModel81Upgrades.apply(workspace)`（80.0 之后） |
| 单元测试 | `core/src/test/java/top/syshub/viarp/convert/ModernFormat81UpgradeTest.java` | 10 例：玻璃模型、玻璃板与红石粉、作者已适配、`#` 槽位引用、非钉住模型、其他命名空间、无模型、旗帜底色复制、盾牌底色带侧车、已适配的底色不覆盖 |
| 缺口记录 | `docs/research/migration-gaps.md` | 81.0 行改为「已实现（case 81.0 → TranslucentModel81Upgrades，单测 ModernFormat81UpgradeTest）」 |
| 差异文档 | `docs/diff/` | 本目录（新增） |

### 6.1 结论

旧包的模型、着色器、纹理、装备定义在 81.0 下都能被原样读取，所以本节点没有「解析失败」型的迁移；唯一真正改变呈现的是方块渲染层的来源。原版自己承认这个变化需要钉住：它给 110 个模型补了 `force_translucent`。旧包覆写这些模型时写的是字符串条目，等价于没钉，于是玻璃、玻璃板、染色玻璃与红石粉会从半透明阶段掉到 cutout 阶段（排序、深度写入、mipmap 边缘的 alpha 测试都不同）。`TranslucentModel81Upgrades` 按模型路径把这 110 个位置补成对象形式，只钉面纹理、不钉 `particle`，与原版的处理一致。另一处是旗帜/盾牌底色层的精灵拆分：旧包覆写的 `base.png` 在 81.0 只剩图案底图的用途，`BannerBase81Upgrades` 把它复制到 `banner_base.png`/`shield_base.png`。其余资源（着色器、纹理、装备层、语言）仍无需动作。

## 7. 完善方案

**P0（已实现）**：`core/src/main/java/top/syshub/viarp/convert/modern/TranslucentModel81Upgrades.java` 与 `BannerBase81Upgrades.java`，在 `ModernPackUpgrades` 的 `major == 81 && minor == 0` 分支依次调用。只处理原版钉住的 110 个模型路径（玻璃、玻璃板、16 色染色玻璃与玻璃板、8 个红石粉模型，由颜色表、部件后缀与名单拼出，不靠贴图名），把 `textures` 里除 `particle` 外的字符串条目改写成 `{"sprite": <原值>, "force_translucent": true}`。已经是对象形式、`#` 槽位引用、其他模型路径与其他命名空间一律不动；无需告警（红线 15）。

**P1（已完成）**：`core/src/test/java/top/syshub/viarp/convert/ModernFormat81UpgradeTest.java` 覆盖：玻璃模型的 `all` 被钉住而 `particle` 保持字符串、染色玻璃板与红石粉的多个槽位、作者已写的对象形式原样保留、`#` 引用不被替换、非钉住模型不动、其他命名空间不动、无模型时无告警、旗帜底色被复制且旧文件保留、盾牌底色连同 `.mcmeta` 复制、目标已存在时不覆盖也不告警。

**不做**：`humanoid_baby` 装备层（增）、语言新键（增）、12 张美术贴图（原版美术）、9 个着色器（`textureSize` 归一化在 16×16 光照贴图上等价）。这些都不是旧包既有内容的定义变更。

**P3（已完成）**：`docs/research/migration-gaps.md` 的 81.0 行改为已实现。
