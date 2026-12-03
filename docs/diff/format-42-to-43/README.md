# Format 42 → 43 源码级变更分析（1.21.3 → 24w44a）

本文档基于反混淆源码补丁 [refer/diff/42-43.patch](../../../refer/diff/42-43.patch)（**119 个客户端类文件**：新增 **5**、删除 **2**、修改 **112**，共 **6517** 行 diff、**319** 个 hunk、**+1960 / −1349**），结合 `1.21.3` / `24w44a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对、逐类常量池精确 token 扫描与关键 PNG 的逐字节/逐像素重建验证，梳理资源包格式从 **Format 42** 跃迁至 **Format 43** 的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。改动分布：`renderer` 41、`gui` 31、`model` 16、`particle` 9、`multiplayer` 7、`tutorial` 5、`sounds` 4、`player` 3、`client` / `animation` / `resources` 各 1 —— 绝大多数是渲染管线与模型层重构，**真正动到资源路径的只有 GUI 槽位贴图这一条主线**。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"1.21.3"` → `"24w44a"` 为锚点确认（[补丁 :3154-3155](../../../refer/diff/42-43.patch#L3154-L3155)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 42, data 57}` 与 `{resource 43, data 58}`（`world_version` `4082` → `4174`）。Format 43 的首发版本即 24w44a（[refer/pack-version-changes.txt:39](../../../refer/pack-version-changes.txt#L39)）。*

## 核心结论

1. **本边界的资源语义实质只有一件事：GUI 槽位贴图从「槽底 + 图标合成的整图」改为「通用槽底 + 独立图标」，并整体从 `textures/item/` 挪进 `textures/gui/sprites/`。** 25 个被删除的资源全部是槽位贴图（19 个 `textures/item/empty_slot_*.png` / `empty_armor_slot_*.png` + 6 个 `textures/gui/sprites/container/{horse,loom}/*_slot.png`），对应新增的 27 张 `textures/gui/sprites/container/slot/*.png`。
2. **19 个 `item/empty_slot_*` 是纯路径搬家，字节完全相同。** 逐张 sha1 一对一比对 **19/19 全匹配、零失配**：`textures/item/empty_slot_helmet.png` 与 `textures/gui/sprites/container/slot/helmet.png` 就是同一份字节。这类资源必须迁移（复制到新路径即可），不迁移则旧包的自定义槽位图标在新版彻底不再被读取。
3. **6 个 horse/loom 槽位不是搬家，是「去掉槽底的重绘」，不能靠重命名等价。** 旧图 = 通用槽底 `container/slot.png` 合成新版 16×16 图标：horse 三张（18×18）在通用槽底上按 (1,1) 内缩合成，loom 三张（16×16）在槽底 `crop(1,1,17,17)` 上合成，**像素级 diff 均为 0**。这给出了无损恢复旧包的确定性公式，反过来「把新图标重命名成旧名」会丢掉槽底、显示为镂空。
4. **新增的 27 张槽位图里，2 张是红线 12 的新内容**：`brewing_fuel` 与 `potion` 在 1.21.3 的 `fuw.class`（BrewingStandScreen）里根本不存在对应 id（只有 `brewing_stand/{fuel_length,brew_progress,bubbles}`），属新版本新增槽位，不补不迁移。
5. **A 类结构变更：`Slot.getNoItemIcon()` 的返回类型从 `Pair<ResourceLocation, ResourceLocation>` 收敛为单个 `ResourceLocation`，且解析的 atlas 从 blocks 换成 gui。** [补丁 :1687-1695](../../../refer/diff/42-43.patch#L1687-L1695) 删掉 `getTextureAtlas(pair.getFirst()).apply(pair.getSecond())`，改直接 `blitSprite(RenderType::guiTextured, resourceLocation, i, j, 16, 16)`。后果：旧包把槽位图标放在 `textures/item/` 下（blocks atlas 的目录源之一）时，新版根本不会去 blocks atlas 找它——**这是本例唯一会让旧素材静默失效的机制**。
6. **4 个新增的 `nine_slice` sidecar 里只有一个改变了加载契约**：`toast/system.png` 的 PNG 尺寸同时从 160×32 变成 **160×64**（`SystemToast` 也从三段手工拼贴改为单次 `blitSprite`）。旧包若覆盖了 160×32 的 `toast/system.png`，新版按 160×64 的 nine_slice 边界采样会错位——**这是全边界唯一的 C 类（能加载但静默失效）项**。其余三张（`toast/tutorial.png`、`advancements/box_{obtained,unobtained}.png`）PNG 字节未变，只是补上了缩放声明。
7. **两个 atlas 的变化是纯新增 permutation**：`atlases/armor_trims.json` 与 `atlases/blocks.json` 都只在 `permutations` 里多一条 `"resin": "trims/color_palettes/resin"`，`textures` 源列表一字未改。旧包覆写的 atlas 若不带 `resin` 键，只是缺 resin 材质，不影响既有材质——红线 12，不补。
8. **项目当前完全没有这个边界的实现。** [IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60) 的 `switch` 在 [:64](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64) 起，case 列表为 18/20/21/22/24/25/29/30/33/34/35/36/37/44/47/48/52/53/54/57/60，**没有 42 也没有 43**，落到 [:167](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L167) 的 `default`。这是本组三个边界的**最大缺口**（40→41 与 41→42 是零影响，42→43 有 25 个失去消费者的资源没人处理）。

---

## 1. 版本与格式跃迁事实（119 个文件全览）

按职责把 119 个文件分成互斥的 13 组，各组文件数相加即总数：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| `inventory`（槽位与容器界面） | 8 | `AbstractContainerScreen`（`getNoItemIcon` 收敛）、`CreativeModeInventoryScreen`、`CyclingSlotBackground`、`HorseInventoryScreen`、`LoomScreen`、`SmithingScreen`、`InventoryScreen`、`EffectRenderingInventoryScreen` | **核心**：槽位贴图路径与取图方式全改 |
| `gui`（其余界面） | 20 | `BrewingStandScreen`、`AbstractRecipeBookScreen`、`CreativeModeTab` 等 | 低：仅 `BrewingStandScreen` 新增 2 个槽位 id |
| `entity`（实体渲染器） | 22 | `BannerRenderer`、`HangingSignRenderer`、`VillagerRenderer`、`StriderRenderer`、`HorseRenderer`、`WardenRenderer` 等 | 低：`ModelLayers` 拆分，贴图 id 不变 |
| `renderer`（渲染管线） | 19 | `RenderType`（+224 全新增工厂）、`RenderStateShard`（`PARTICLE_SHADER`/`OVERLAY_TRANSPARENCY`）、`ScreenEffectRenderer`、`SkyRenderer`、`WorldBorderRenderer`、`LevelRenderer` 等 | 中：批次方式改，贴图 id 不变 |
| `model`（模型定义与烘焙） | 16 | `ModelBakery`、`BlockModel`、`ItemModelGenerator`、`MultiPartModel` 等 | 低：`models/` 读取逻辑调整，格式未变 |
| `multiplayer`（网络/多人） | 11 | `ClientPacketListener`、`MultiPlayerGameMode`、`ClientLevel` 等 | 无 |
| `particle`（粒子） | 9 | `ParticleRenderType`（11/78）、`FallingLeavesParticle`（新增）、`CherryParticle`（删除）、`ParticleEngine` | 低：`particles/*.json` 契约未变 |
| `tutorial`（教程浮层） | 5 | `TutorialToast`、`Tutorial`、`TutorialStepInstance` 等 | 中：`toast/tutorial.png` 改 nine_slice |
| `sounds`（声音） | 4 | `MusicManager`、`MusicInfo`（新增）、`SoundEngine` 等 | 低：`sounds.json` 契约未变 |
| `toast`（提示浮层） | 2 | `SystemToast`、`ToastComponent` | 中：`toast/system.png` 尺寸与 nine_slice 改 |
| `advancements`（成就界面） | 1 | `AdvancementWidget`（55/36） | 中：`advancements/box_*.png` 改 nine_slice |
| `animation`（动画） | 1 | `CreakingAnimation`（293/92） | 无 |
| `client`（客户端入口） | 1 | `Minecraft`（36/84） | 无 |
| **合计** | **119** | 8+20+22+19+16+11+9+5+4+2+1+1+1 = 119 | — |

### 1.1 两个快照的资产与版本比对

| 项目 | 1.21.3（format 42） | 24w44a（format 43） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `6f67d19b4467240639cb2c368ffd4b94ba889705` | `aee14fb6019ac3460574eaecdad3b66a96dfd6e6` |
| 客户端 JAR 大小 | 27844259 B | 27894481 B |
| `version.json` 的 `pack_version` | `resource 42` / `data 57`（`world_version` 4082） | `resource 43` / `data 58`（`world_version` 4174） |
| JAR 内 `assets/` 条目数 | 8690 | 8784 |
| `assets/` 新增 / 删除 / 变更 | — | **119 / 25 / 44** |
| `assets/minecraft/atlases/` | 14 个 | 14 个（两个内容改） |
| `assets/minecraft/textures/gui/sprites/` 条目 | 438 | 463（+31 / −6） |

### 1.2 `assets/` 逐条差分明细

#### 1.2.1 删除 25 条（全部是槽位贴图，全部失去消费者）

| 类别 | 条数 | 路径 | 1.21.3 消费类 | 24w44a 状态 |
| :--- | :--- | :--- | :--- | :--- |
| 物品栏空格图标 | 14 | `textures/item/empty_slot_{amethyst_shard,axe,diamond,emerald,hoe,ingot,lapis_lazuli,pickaxe,quartz,redstone_dust,shovel,sword,smithing_template_armor_trim,smithing_template_netherite_upgrade}.png` | `cyv.class`（SmithingMenu 图标表）、`cty.class`（`empty_slot_lapis_lazuli`）、`fvz.class`（`empty_slot_smithing_template_*`） | **`item/empty_slot` 与 `item/empty` 全类 0 命中**，文件 0 个 |
| 护甲空格图标 | 5 | `textures/item/empty_armor_slot_{helmet,chestplate,leggings,boots,shield}.png` | `cyv.class` | 同上，全类 0 命中 |
| 马铠/羊驼装饰槽位 | 3 | `textures/gui/sprites/container/horse/{armor_slot,llama_armor_slot,saddle_slot}.png` | `fvn.class`（HorseInventoryScreen） | 改读 `container/slot/{horse_armor,llama_armor,saddle}` |
| 织布机槽位 | 3 | `textures/gui/sprites/container/loom/{banner_slot,dye_slot,pattern_slot}.png` | `fvs.class`（LoomScreen） | 改读 `container/slot/{banner,dye,banner_pattern}` |

#### 1.2.2 新增 119 条（按用途分）

| 类别 | 条数 | 说明 | 迁移相关？ |
| :--- | :--- | :--- | :--- |
| `textures/gui/sprites/container/slot/*.png` | **27** | 槽位纯图标，见 [gui-slot-sprites](gui-slot-sprites.md) | **是**（其中 19 张可字节级复制、6 张需合成、2 张是新内容） |
| `textures/gui/sprites/**/*.png.mcmeta` | **4** | `toast/system`、`toast/tutorial`、`advancements/box_{obtained,unobtained}` 的 nine_slice 声明 | 部分（`system` 是 C 类项，见 [nine-slice-toasts](nine-slice-toasts.md)） |
| `blockstates/*.json` | 11 | `resin_*`、`eyeblossom` 等新方块 | 否（红线 12） |
| `models/block/*.json` | 19 | 新方块模型 | 否（红线 12） |
| `models/item/*.json` | 35 | 含 24 个 `*_resin_trim` 盔甲纹饰模型 | 否（红线 12） |
| `textures/block/*.png` | 7 | 树脂方块类贴图 | 否（红线 12） |
| `textures/item/*.png` | 2 | 新物品 | 否（红线 12） |
| `textures/particle/*.png` | 12 | `pale_oak_leaves` 等 | 否（红线 12） |
| `textures/trims/color_palettes/resin.png` | 1 | 树脂纹饰调色板 | 否（红线 12） |
| `particles/pale_oak_leaves.json` | 1 | 新粒子定义 | 否（红线 12） |
| 小计 | 119 | — | — |

#### 1.2.3 变更 44 条

| 类别 | 条数 | 内容 | 迁移相关？ |
| :--- | :--- | :--- | :--- |
| `atlases/{armor_trims,blocks}.json` | 2 | 仅 `permutations` 加 `"resin"`，`textures` 源不变 | 否（纯新增，缺 resin 只是缺树脂色） |
| `models/item/*.json` | 25 | 24 个纹饰盔甲 + `turtle_helmet` 追加 `resin_trim` override | 否（红线 12 扩展） |
| `textures/block/*.png` | 6 | 既有方块贴图更新 | 否（原版素材更新） |
| `textures/entity/*.png` | 3 | 实体贴图更新 | 否 |
| `textures/item/*.png` | 3 | 物品贴图更新 | 否 |
| `textures/gui/{brewing_stand.png,system.png}` | 2 | **`system.png` 160×32 → 160×64**（唯一的加载契约变化） | **是**（C 类，见 §2.3） |
| `blockstates/creaking_heart.json` | 1 | 状态拆分 | 否 |
| `lang/{deprecated,en_us}.json` | 2 | 文案 | 否 |

#### 1.2.4 27 张新增槽位图的来源三分

| 来源 | 张数 | 可否自动迁移 |
| :--- | :--- | :--- |
| 旧 `textures/item/empty_*` 同字节搬家 | **19** | **可**：复制字节到新路径即可，19/19 sha1 相同 |
| 旧 `container/{horse,loom}/*_slot` 去底图重绘 | **6** | **反向可无损重建**：旧图 = 通用槽底 ⊗ 新图标（实测 diff 0/324、0/256） |
| 全新（`brewing_fuel`、`potion`） | **2** | 否：1.21.3 无对应 id，红线 12 |
| 合计 | 27 | — |

---

## 2. 变更分类与红线 12 判定

### 2.1 A 类（跨命名空间解析结构变更）

**`Slot.getNoItemIcon()` 的类型收敛是本边界唯一的 A 类变更**，它改变了「图标从哪里取」的解析结构：

| 项目 | 1.21.3 | 24w44a |
| :--- | :--- | :--- |
| 返回类型 | `Pair<ResourceLocation, ResourceLocation>`（atlas 位置 + sprite 名） | `ResourceLocation`（单个 sprite 名） |
| 取图方式 | `Minecraft.getInstance().getTextureAtlas(pair.getFirst()).apply(pair.getSecond())` 得到 `TextureAtlasSprite`，再 `blit(...)` | 直接 `guiGraphics.blitSprite(RenderType::guiTextured, resourceLocation, i, j, 16, 16)` |
| 隐含 atlas | 由 `Pair.getFirst()` 决定，通常是 `TextureAtlas.LOCATION_BLOCKS` | 固定走 **gui atlas**（`atlases/gui.json` 的 `directory: gui/sprites`） |
| 补丁位置 | — | [补丁 :1687-1695](../../../refer/diff/42-43.patch#L1687-L1695)，同时删除 `com.mojang.datafixers.util.Pair` 与 `TextureAtlasSprite` 导入 |

**判定：这是「解析结构变了」而非「路径变了」。** 旧包合法的做法是把自定义空格图标放进 `textures/item/`（blocks atlas 的目录源之一）并让 `getNoItemIcon` 返回 `(blocks, "item/empty_slot_helmet")`；新版 `getNoItemIcon` 只能返回单个 gui sprite 名，`textures/item/` 下的同名文件**不会再被任何代码读取**。因此必须判为 B 类删除（见 2.2），而不是「改个名字就行」。

命名空间方面：全部 id 由 `ResourceLocation.withDefaultNamespace(...)` 产生，硬编码 `minecraft`，不存在需要扫全命名空间的解析分支；本边界按 **B 类（钉死 `assets/minecraft/` 精确路径）** 处理。

### 2.2 B 类（原版内容失去消费者）：25 个

| # | 旧路径（`assets/minecraft/` 下） | 1.21.3 消费者 | 24w44a 是否有消费者 | 处置 |
| :--- | :--- | :--- | :--- | :--- |
| 1–14 | `textures/item/empty_slot_*.png`（14 个） | `cyv.class`、`cty.class`、`fvz.class` | **否**（`item/empty_slot` / `item/empty` 全类 0 命中） | 无法消费即删；同字节者可搬到 `textures/gui/sprites/container/slot/` 保住视觉效果 |
| 15–19 | `textures/item/empty_armor_slot_{helmet,chestplate,leggings,boots,shield}.png` | `cyv.class` | **否** | 同上 |
| 20–22 | `textures/gui/sprites/container/horse/{armor_slot,llama_armor_slot,saddle_slot}.png` | `fvn.class` | **否**（`fvg.class` 只剩 `chest_slots`） | 无法消费即删；可用「通用槽底 ⊗ 新图标」重建等价外观 |
| 23–25 | `textures/gui/sprites/container/loom/{banner_slot,dye_slot,pattern_slot}.png` | `fvs.class` | **否**（`fvl.class` 读新 id） | 同上 |

> 注意 `container/horse/chest_slots.png` **仍然存活**（24w44a 的 `fvg.class` 还在读 `container/horse/chest_slots`）。这是「同目录只删一部分」的典型陷阱：按目录整体删除会连带删掉仍有消费者的 `chest_slots`，必须按精确文件名逐条处理——正是 `deleteVanillaFile` 的设计前提。

### 2.3 C 类（能加载但静默失效）

| 项目 | 旧契约 | 新契约 | 后果 |
| :--- | :--- | :--- | :--- |
| `textures/gui/sprites/toast/system.png` | 160×32，`SystemToast.renderBackgroundRow` 手工三段拼贴（左 4 / 中 152 / 右 4） | **160×64** + `nine_slice` sidecar，border `{left:17, top:30, right:4, bottom:4}`，单次 `blitSprite` | 旧包覆盖的 160×32 图仍能加载，但按 160×64 的 nine_slice 边界采样 → 边框错位、内容拉伸。**需 sidecar 或删除** |

其余三个 sidecar（`toast/tutorial.png` 160×32 border 3、`advancements/box_obtained.png` / `box_unobtained.png` 200×26 border 10）的 PNG **字节未变**，只是补上了缩放声明：旧包若不提供 `.mcmeta`，原版 sidecar 仍然生效（覆盖只针对同名文件），因此**不构成缺口**；但若旧包自带 `.mcmeta` 且写了旧式 `gui.scaling`，则需按新 border 复核（见 [nine-slice-toasts](nine-slice-toasts.md)）。

### 2.4 零影响（其余约 90 个文件）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `RenderType` 新增 12 个工厂 + 11 个静态实例 | `RenderType.java` | 纹理仍走 `TextureStateShard(原 ResourceLocation)`，无新路径 |
| `END_SKY_LOCATION` / `FORCEFIELD_LOCATION` private→public | `SkyRenderer` / `WorldBorderRenderer` | 仅可见性放宽，值 `textures/environment/end_sky.png`、`textures/misc/forcefield.png` 不变 |
| 手写 `RenderSystem` 批次 → `blockScreenEffect`/`fireScreenEffect` | `ScreenEffectRenderer`（39/61） | `UNDERWATER_LOCATION = textures/misc/underwater.png` 不变 |
| `LOCATION_BLOCKS` 内联 | `TextureAtlas`（1/2） | `InventoryMenu.BLOCK_ATLAS` → 同值字面量 `textures/atlas/blocks.png` |
| `BANNER` → 四个 `*_BANNER*` ModelLayer | `BannerRenderer`、`LoomScreen` | 模型层拆分，`entity/banner/*.png` 路径不变 |
| 悬挂牌 `AttachmentType` 拆分 | `HangingSignRenderer` | 模型层，贴图不变 |
| `VillagerHeadModel` 删 / `VillagerLikeModel` 加 | `VillagerRenderer` | 模型层，`entity/villager/*.png` 不变 |
| `CreakingAnimation` 293/92、`Minecraft` 36/84、`Font`/`BakedGlyph` | 各处 | 纯客户端逻辑 |
| `CherryParticle` 删 / `FallingLeavesParticle` 加 | `particles/` | 新粒子，`particles/*.json` 契约未变 |
| `PostChain` 局部变量改名 | `PostChain`（:4244-4246） | `"textures/effect/" + id + ".png"` 拼法不变 |

---

## 3. 子文档索引

本边界的资产语义集中在两处，各自独立成篇：

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [gui-slot-sprites.md](gui-slot-sprites.md) | 槽位贴图的 25 删 27 增、19 张字节级对应、6 张「槽底 + 图标」合成公式与实测 diff、每个新 id 的 24w44a 消费类钉死、迁移方案与红线判定 |
| [nine-slice-toasts.md](nine-slice-toasts.md) | 4 个 `nine_slice` sidecar 的完整 JSON、`toast/system.png` 的尺寸契约变化、`SystemToast`/`TutorialToast`/`AdvancementWidget` 的排版改写、旧包覆写时的判定与处置 |

---

## 4. 迁移实现对比与结论

| 变化项 | 影响 | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 19 个 `textures/item/empty_*_slot_*.png` 失去消费者 | 旧包自定义空格图标消失 | 无 | **缺口** |
| 6 个 `container/{horse,loom}/*_slot.png` 失去消费者 | 马铠/羊驼/织布机槽位自定义外观消失 | 无 | **缺口** |
| 27 张 `container/slot/*.png` 新增 | 是否复制旧图过去 | 无 | **缺口** |
| `toast/system.png` 160×32 → 160×64 + nine_slice | 旧覆写错位（能加载、静默失效） | 无 | **缺口**（C 类） |
| `atlases/{armor_trims,blocks}.json` 加 resin permutation | 无（纯新增） | 无 | **零影响 / pass-through 即完整** |
| 11 blockstates / 19 models/block / 35 models/item / 7+2+12 贴图 / 1 particle / 1 trim palette | 无（红线 12 新内容） | 无 | **零影响 / pass-through 即完整** |
| `RenderType`/`SkyRenderer`/`ScreenEffectRenderer`/`TextureAtlas`/`BannerRenderer` 等渲染重构 | 无（贴图 id 不变） | 无 | **零影响 / pass-through 即完整** |
| 其余 UI/网络/动画/声音改动 | 无 | 无 | **零影响 / pass-through 即完整** |

### 4.1 缺口说明：为什么 `case 42` 与 `case 43` 都为空现在是错的

当前 `apply` 的 `switch (entered.major())`（[IntermediatePackUpgrades.java:64](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64)）没有 42/43，落到 [:167](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L167) 的 `default`（注释为「其余发布节点未确认本类能安全执行的迁移」）。但本边界与「未确认」的情形不同：25 个失去消费者的资源里 **19 个有字节完全相同的后继**，是确定性的机械搬迁，不需要任何推测。

按红线 12 与「无法消费即删」口径，正确的处置分三步：

1. **可等价搬迁的先搬**：`textures/item/empty_slot_X.png` → `textures/gui/sprites/container/slot/X.png`，19 对逐字节相同，用现成的 [`planTexturePair`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L337) / [`moveTexturePairs`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L361) 即可（PNG 与 `.mcmeta` 成对，目标被占用则成对删除并警告）。
2. **需要合成的按公式重建**：6 张 horse/loom 槽位用「通用槽底 `container/slot.png` ⊗ 新图标」重建（几何与 alpha 已实测 diff 0），属「源版本合法设计在新版组织方式变化」，红线 12 要求完整迁移。
3. **剩下的**：`brewing_fuel`/`potion` 不造（红线 12）；`toast/system.png` 的 160×32 覆写按 C 类处置（补 nine_slice sidecar 或删除并警告由原版接管）。

### 4.2 现成工具与先例

| 需求 | 可用方法 | 先例 |
| :--- | :--- | :--- |
| 旧→新贴图对搬迁（含 `.mcmeta` 成对、目占冲突删除） | [`planTexturePair` :337](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L337)、[`moveTexturePairs` :361](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L361)、[`addTexturePair` :373](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L373) | case 37 的 `moveEquipmentTextures`（[:391](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L391)） |
| 无法消费即删 + 逐条警告 | [`deleteVanillaFile` :949](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L949)（按 `UpgradeWorkspace.fold` 精确比对） | case 35 的 `removeRetiredBundleAndGlint35`（[:924](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L924)） |
| 目录级提示（不删除） | [`warnAssets` :736](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L736) | case 36/37/44 |
| 按像素合成新图 | 需新增（现有 `UpgradePng` 只有缩放/切片原语） | 无先例，属本边界的新能力 |

---

## 5. 观察项

1. **「一个贴图目录整体消失」不等于「目录里每个文件都消失」。** `container/horse/` 在 1.21.3 有 4 个 sprite，24w44a 只剩 `chest_slots` 一个。按目录删会把仍有消费者的文件一起干掉，而按文件精确删正好落进 `deleteVanillaFile` 的语义。**目录级规则在这个边界上是错的。**
2. **`sha1 相同` 是迁移规则的强证据，`sha1 不同` 不等于「无关」。** 19 张逐字节相同，说明原版只是搬家，迁移就是复制；6 张 sha1 不同，但像素级重建 diff 为 0，说明是「拆分重组」而非「重新设计」——两者都必须迁移，只是实现不同。**只看 sha1 会把后者误判成「原版新画的图，与我无关」。**
3. **同一批 27 张新图里可以同时存在三种性质。** 19 张搬家 + 6 张重组 + 2 张全新，它们在文件系统里长得一模一样（同一个目录、同样 16×16）。**判性质只能靠「旧版有没有对应消费方」，不能靠文件名或目录。**
4. **尺寸变化比路径变化更隐蔽。** `toast/system.png` 路径一字未改，但 160×32 → 160×64 加 nine_slice 边界，旧覆写仍能加载、仍会渲染，只是错位。这类 C 类缺口不会被「有没有报错」发现，只能靠逐字节比对 PNG 尺寸。
5. **`pack_format` 从 42 跳到 43，同时 `data` 从 57 跳到 58。** 本边界是少见的双版本号齐跳；资源包只看 `resource`，但写文档时若把 `data 57→58` 的变化混进来，会凭空多出一堆「数据包缺口」。
6. **零影响的文件数量与改动行数完全脱钩。** `RenderType` 一个人就 +224 行、`CreakingAnimation` 293/92、`SkyRenderer` 70/153，全部对资源包零影响；而真正要迁移的 27 张图，源码侧只对应 GUI 那几个文件的几十行。**按 diff 行数排序找缺口会南辕北辙。**
