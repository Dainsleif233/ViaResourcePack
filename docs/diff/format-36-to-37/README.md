# Format 36 → 37 源码级变更分析（24w35a → 24w36a）

本文档基于反混淆源码补丁 [refer/diff/36-37.patch](../../../refer/diff/36-37.patch)（**93 个客户端类文件**：83 改 + 7 新增 + 3 删除，共 **5209 行** diff、**248** 个 hunk、**+1435 / −1316**），结合 `24w35a` / `24w36a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量比对、逐个 `.class` 常量池字符串扫描与 PNG 尺寸实测，梳理资源包格式从 **Format 36**（`24w34a` ～ `24w35a`）跃迁至 **Format 37**（`24w36a` 起）的客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w35a"` → `"24w36a"` 为锚点确认（[补丁 :1218-1221](../../../refer/diff/36-37.patch#L1218-L1221)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 36, data 51}` 与 `{resource 37, data 52}`（`world_version` `4062` → `4063`）。Format 37 的首发快照就是 24w36a。同 pack 36 内部的 24w34a → 24w35a 变更见 [附录 A](#附录-a24w34a--24w35a同-pack-36-内部)。*

**核心结论**

1. **本边界是装备贴图体系的整体换轨**：旧路径 `textures/models/armor/*`（15 张）、`textures/trims/models/armor/*`（36 张）、`textures/entity/horse/armor/*`（4 张）、`textures/entity/llama/decor/*`（17 张）、`textures/entity/elytra.png`（1 张）、`textures/entity/wolf/wolf_armor{,_overlay}.png`（2 张）共 **75 条** 在 24w36a 全部失去客户端消费者，改由 `assets/<ns>/models/equipment/<id>.json` 声明 `layers` + `assets/<ns>/textures/entity/equipment/<layerType>/<texture>.png` 提供贴图。
2. **A 类与 B 类必须分清**：装备模型 JSON 的加载目录是 `assets/<ns>/models/equipment`（[补丁 :4451](../../../refer/diff/36-37.patch#L4451) 的 `super(EquipmentModel.CODEC, "models/equipment")`），命名空间由 `SimpleJsonResourceReloadListener` 决定、可自定义 ⇒ 属**跨命名空间可解析结构（A 类）**；而全部旧贴图路径都被原版硬编码在 `assets/minecraft/` 内（`ctm$a`、`ctk$a`、`grv`、`grk`、`gsp` 五个类的常量池） ⇒ 属**原版内容变更（B 类）**，迁移只允许钉死 `assets/minecraft/`。
3. **旧贴图到新贴图全部是纯 rename，不需要任何切片**：盔甲层 64×32、马甲 64×64、羊驼装饰 128×64、狼甲 64×32、鞘翅 64×32、纹饰 64×32，源与目标逐张实测尺寸一致。
4. **`atlases/armor_trims.json` 是本边界唯一变更的定义文件**：`sources[0].textures` 的 36 项从 `trims/models/armor/<name>` 与 `<name>_leggings` 改为 `trims/entity/humanoid/<name>` 与 `trims/entity/humanoid_leggings/<name>`。旧包若覆写该图集，27–88 期间它指向的 sprite 已不存在 ⇒ **静默失效**；36 项是纯路径重写（`palette_key` 与 `permutations` 两版完全相同），37 节点应把覆写里的旧路径改写成新路径，而不是删除（见 §2.3）。
5. **项目实现已覆盖全部条目**：[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L406-L434) 的 `moveEquipmentTextures` 覆盖 7 材质 `layer_1/2`（海龟目标名为 `turtle_scute`）、皮革两张 overlay、鞘翅、狼甲两张、马甲 4 张与羊驼装饰 17 张；`rewriteArmorTrimsAtlas` 改写图集覆写；目标已存在时按红线 13「挪」删旧保新。
6. **新增的 tooltip 精灵与本边界同源但不同性质**：`textures/gui/sprites/tooltip/{background,frame}.png(+.mcmeta)` 是 24w36a 新增的原版 GUI 精灵，旧包不可能有同名文件，属红线 12 的「新内容」；同时 `GuiSpriteScaling.NineSlice` 新增可选字段 `stretch_inner`（[补丁 :4312](../../../refer/diff/36-37.patch#L4312)），旧 `.mcmeta` 不写该字段仍合法。
7. **物品模型侧的重写是纯 Java 收敛**：`BakedOverrides` 新增、`ItemOverrides` 删除、`ItemOverride` 改 record（[补丁 :2231](../../../refer/diff/36-37.patch#L2231)），但 `models/item/*.json` 的 `overrides` / `predicate` 字段语法一字未变 ⇒ **零资源语义影响**。
8. **语言层零变化**：`lang/en_us.json` 6880 → 6880 键（+0 / −0 / 改 0），`lang/deprecated.json` 2 → 2 键不变。

---

## 1. 版本与格式跃迁事实（93 个文件全览）

按职责把 [refer/diff/36-37.patch](../../../refer/diff/36-37.patch) 的 **93** 个文件划分为互斥的 **6 组**（`28 + 22 + 17 + 10 + 8 + 8 = 93`），路径前缀全部是 `net/minecraft/client/`：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 装备与实体渲染 | 28 | `renderer/entity/**` 的 18 个渲染器 + 9 个 `layers/**`（新增 `EquipmentLayerRenderer`/`WingsLayer`，删除 `ElytraLayer`）+ `model/{ArmorStandArmorModel,geom/ModelPart}` + `renderer/entity/state/LlamaRenderState` | **有**（装备贴图换轨，见 §2.1） |
| 模型烘焙与物品模型 | 22 | `resources/model/**` 12 个（新增 `EquipmentModelSet`/`ItemModel`/`DelegateBakedModel`）+ `renderer/block/model/**` 8 个（新增 `BakedOverrides`，删 `ItemOverrides`）+ `renderer/block/ModelBlockRenderer` + `renderer/item/ItemProperties` + `renderer/ItemModelShaper` | **有**（`models/equipment` 新入口，见 §2.2） |
| 界面 | 17 | `gui/screens/**` 13 个 + `gui/GuiGraphics` + `gui/components/**` 2 个 + `renderer/texture/TextureManager` | **有**（tooltip 精灵，见 §2.4） |
| 区块 / 着色器 / 后处理 | 10 | `renderer/{GameRenderer,LevelRenderer,Octree,PostChain,PostChainConfig,SectionOcclusionGraph,ShaderManager}` + `renderer/chunk/**` 2 个 + `renderer/debug/OctreeDebugRenderer` | 无 |
| 输入与协议 | 8 | `player/{ClientInput(新),Input(删),KeyboardInput,LocalPlayer}` + `multiplayer/{ClientPacketListener,MultiPlayerGameMode,ServerList}` + `multiplayer/chat/report/ReportEnvironment` | 无 |
| 客户端其它 | 8 | `Minecraft`、`resources/metadata/gui/GuiSpriteScaling`、`resources/server/DownloadedPackSource`、`sounds/SoundEngineExecutor`、`telemetry/TelemetryEventLog`、`tutorial/**` 3 个 | **有**（`stretch_inner`，见 §2.4） |

> 注意：**本补丁只覆盖 `net/minecraft/client/**` 一侧**。装备模型的共享侧类型（`EquipmentModel`、`LayerType`、`EquipmentModels`）在 `net/minecraft/world/item/equipment/` 与 `net/minecraft/resources/` 下，不在补丁里；本文对它们的结论来自 24w36a JAR 字节码（`ddf$c` / `ddf$d` 的常量与 `<clinit>` 字符串）。

### 1.1 两个快照的资产与版本比对

| 项目 | 24w35a（format 36） | 24w36a（format 37） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `23e08d90ceee1b4c8864946479a766e7074f449f` | `28ff7dc5f3a5e1759bfc4e05eab3590b23c30c6f` |
| 客户端 JAR 大小 | 27295368 B | 27363881 B |
| `version.json` 的 `pack_version` | `resource 36` / `data 51`（`world_version` 4062） | `resource 37` / `data 52`（`world_version` 4063） |
| JAR 内 `assets/` 条目数 | 8419 | 8449 |
| `assets/` 新增 / 删除 / 变更 | — | **105 / 75 / 1** |
| `shaders/core` JSON 数 | 55 | 55（**零变化**） |
| `shaders/post` 链数量 | 9 | 9（**零变化**） |
| `shaders/program` 文件数 | 0 | 0 |
| `models/equipment` 文件数 | 0 | 26 |
| `textures/entity/equipment` 文件数 | 0 | 39 |
| `textures/models/armor` 文件数 | 15 | 0 |
| `textures/trims/models/armor` / `textures/trims/entity` | 36 / 0 | 0 / 36 |

> 关键：本边界**只动装备与一条图集，不碰着色器**。着色器层自 24w35a 起结构稳定（55 core / 9 post / 0 program），这也解释了为什么项目的 `case 36` 只对 `/shaders/` 留警告而不做搬运。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 105（26） | `models/equipment/*.json`：`armadillo_scute`、`chainmail`、`diamond`、`elytra`、`gold`、`iron`、`leather`、`netherite`、`trader_llama`、`turtle_scute` + 16 色 `*_carpet` | 装备模型定义（§2.2） |
| 新增 105（39） | `textures/entity/equipment/**`：`humanoid` 8、`humanoid_leggings` 7、`horse_body` 4、`llama_body` 17、`wings/elytra` 1、`wolf_body` 2 | 装备贴图新家（§2.1） |
| 新增 105（36） | `textures/trims/entity/**`：`humanoid` 18 + `humanoid_leggings` 18（18 个纹样） | 纹饰贴图新家（§2.1） |
| 新增 105（4） | `textures/gui/sprites/tooltip/{background,frame}.png` + 各自 `.mcmeta` | 新增 GUI 精灵（§2.4，红线 12） |
| 删除 75（15） | `textures/models/armor/*`：6 材质 × `_layer_1/_layer_2` + `leather_layer_{1,2}_overlay` + `turtle_layer_1` | 旧盔甲层（§2.1） |
| 删除 75（36） | `textures/trims/models/armor/*` | 旧纹饰层（§2.1） |
| 删除 75（17） | `textures/entity/llama/decor/*`：16 色 + `trader_llama` | 旧羊驼装饰（§2.1） |
| 删除 75（4） | `textures/entity/horse/armor/horse_armor_{diamond,gold,iron,leather}.png` | 旧马甲（§2.1） |
| 删除 75（2） | `textures/entity/wolf/wolf_armor.png`、`wolf_armor_overlay.png` | 旧狼甲（`crackiness` 三张**保留**） |
| 删除 75（1） | `textures/entity/elytra.png` | 旧鞘翅 |
| 变更 1 | `atlases/armor_trims.json`（2839 B → 2947 B） | 图集来源列表改写（§2.3） |
| 语言 0 | `lang/en_us.json`、`lang/deprecated.json` | 键数与内容均无变化 |

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类：装备贴图路径整体换轨（75 条旧路径失去消费者）

旧消费者逐个实测（python `zipfile` 扫全部 `.class` 的字节串，24w35a）：

| 旧路径 | 24w35a 的唯一消费者 | 24w36a 是否还有消费者 |
| :--- | :--- | :--- |
| `textures/models/armor/` | `ctm$a.class`（`ArmorMaterial.Layer` 拼 `_layer_1/2`） | **无**（0 命中） |
| `textures/entity/horse/armor/horse_armor_` | `ctk$a.class`（前缀 + `BodyType.EQUESTRIAN`） | **无**（0 命中） |
| `textures/entity/llama/decor/` | `grv.class`（17 条完整字符串） | **无**（0 命中） |
| `textures/entity/elytra.png` | `grk.class`（`ElytraLayer.WINGS_LOCATION`） | **无**（0 命中） |
| `textures/entity/wolf/wolf_armor` | `ctk$a.class` + `gsp.class` | 只剩 **`gsp` 的 crackiness 三张**（路径未改） |
| `textures/trims/models/armor/` | 无硬编码（由图集 `armor_trims.json` 的 `sources` 间接引用） | **无**（只经图集，见 §2.3） |

新消费者只有一个类：24w36a 的 `ddf$c.class`（`EquipmentModel.Layer`）用字符串常量 `"textures/entity/equipment/"` + `".png"` 拼出 `textures/entity/equipment/<layerType>/<textureId>.png`，`<textureId>` 来自装备模型 JSON 的 `texture` 字段。

**判定：需要迁移（纯 rename，不切片）。** 尺寸实测逐条对齐：

| 旧路径 | 新路径 | 尺寸 |
| :--- | :--- | :--- |
| `textures/models/armor/<mat>_layer_1` | `textures/entity/equipment/humanoid/<mat>` | 64×32 → 64×32 |
| `textures/models/armor/<mat>_layer_2` | `textures/entity/equipment/humanoid_leggings/<mat>` | 64×32 → 64×32 |
| `..._layer_1_overlay` / `..._layer_2_overlay` | `humanoid/leather_overlay` / `humanoid_leggings/leather_overlay` | 64×32 → 64×32 |
| `textures/entity/horse/armor/horse_armor_<mat>` | `textures/entity/equipment/horse_body/<mat>` | 64×64 → 64×64 |
| `textures/entity/llama/decor/<color>` | `textures/entity/equipment/llama_body/<color>` | 128×64 → 128×64 |
| `textures/entity/wolf/wolf_armor{,_overlay}` | `wolf_body/armadillo_scute{,_overlay}` | 64×32 → 64×32 |
| `textures/entity/elytra` | `textures/entity/equipment/wings/elytra` | 64×32 → 64×32 |
| `textures/trims/models/armor/<name>{,_leggings}` | `textures/trims/entity/humanoid{,_leggings}/<name>` | 64×32 → 64×32 |

**两个必须钉死的细节**：

- **海龟头盔的目标名是 `turtle_scute` 而不是 `turtle`**。24w36a 的 `models/equipment/turtle_scute.json` 是 `{"layers":{"humanoid":[{"texture":"minecraft:turtle_scute"}]}}`，`humanoid/turtle_scute.png` 存在而 `humanoid/turtle.png` **不存在**；24w36a ～ 24w40a 五个版本该目录恒为 8 个文件，无 `turtle.png`。
- **`chainmail` 与 `netherite` 在 24w36a 自身的 JSON 是错的**：`chainmail.json` 写 `minecraft:chain`、`netherite.json` 写 `minecraft:diamond`，而 `humanoid/chain.png` 不存在、`humanoid/diamond.png` 是钻石的图。24w37a 才改成 `minecraft:chainmail` / `minecraft:netherite`（属 37→38 边界）。**因此迁移目标名必须按 37+ 的正确命名走**，不能因为 36 的 JSON 而把 `chainmail` 改写成 `chain`。这一条是「不能机械照抄当期原版数据」的反例。

### 2.2 A 类：`models/equipment/*.json` 成为新的定义入口（跨命名空间）

`EquipmentModelSet`（[补丁 :4446-4451](../../../refer/diff/36-37.patch#L4446-L4451)）继承 `SimpleJsonResourceReloadListener<EquipmentModel>`，构造器第二个参数是目录名 `"models/equipment"` ⇒ 扫描 `assets/<任意命名空间>/models/equipment/*.json`。这是**跨命名空间的可解析结构变化**（A 类）：旧包若在自定义命名空间里放同结构 JSON，37 起会被真正加载；原版自己的 26 份 JSON 只是默认数据。

两个 JSON 侧的语义点：

- `LayerType` 六个枚举常量的字符串（24w36a `ddf$d.<clinit>` 实测）：`humanoid`、`humanoid_leggings`、`wings`、`wolf_body`、`horse_body`、`llama_body`；层目录名直接取该字符串。
- `Layer` 是 record，三个字段：`texture`（必填 `ResourceLocation`）、`dyeable`（可选，内部只有一个可选 `color_when_undyed`）、`use_player_texture`（bool，默认 false）。顶层只有 `layers` 一个键（`Codec.unboundedMap`）。

**判定：pass-through 正确（本边界不搬运装备 JSON）。** 36 之前不存在 `models/equipment` 这一层，旧包不可能有合法内容需要「翻译」；把 `models/equipment/**` 原样保留才是正确行为。项目的 `rewriteModelReferences` 刻意排除 `models/equipment/**`（[IntermediatePackUpgrades.java:640](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L640) 的 `path.startsWith("models/") && !path.startsWith("models/equipment/")`），与这一判定一致。

### 2.3 A 类：`atlases/armor_trims.json` 的来源列表改写

| 项 | 24w35a | 24w36a |
| :--- | :--- | :--- |
| 顶层键 | 只有 `sources` | 只有 `sources`（**结构不变**） |
| `sources[0].type` | `paletted_permutations` | `paletted_permutations`（不变） |
| `sources[0].textures` | 36 项：`trims/models/armor/<name>`、`trims/models/armor/<name>_leggings` | 36 项：`trims/entity/humanoid/<name>`、`trims/entity/humanoid_leggings/<name>` |
| 文件大小 | 2839 B | 2947 B |

18 个纹样：`coast`、`sentry`、`dune`、`wild`、`ward`、`eye`、`vex`、`tide`、`snout`、`rib`、`spire`、`wayfinder`、`shaper`、`silence`、`raiser`、`host`、`flow`、`bolt`。

**判定：缺口（静默失效），处置应为路径改写。** 旧包若覆写 `atlases/armor_trims.json`（自定义纹饰来源、加自己的纹样），其 `textures` 列表在 37 起仍会被解析、图集照常构建，但里面列的 `trims/models/armor/*` 已经不存在 ⇒ **该纹样静默丢失，不报错、不阻断加载**。这正是「能加载、采样不到」的 A 类形态。36 项与文件名一一对应（`<name>` → `trims/entity/humanoid/<name>`，`<name>_leggings` → `trims/entity/humanoid_leggings/<name>`），与 §4.2 搬 PNG 的规则完全一致；`palette_key` 与 14 个 `permutations` 两版完全相同 ⇒ 改写能完整保留作者的自定义调色板与额外来源。删除只在作者原样复制旧原版文件时才等价；作者加过调色板/纹样就会全部丢失。按红线 13「改：根据变化更改；无法改才删」，37 节点应改写该覆写并保留结构。

> 与 89 节点的处置不冲突：项目在 [ModernPackUpgrades.migrateTrimPalettes](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L142-L149) 里到 89 才整文件删除（那时原版彻底取消该图集）。**两个节点位置不同、理由不同**，37 是「来源路径失效」，89 是「图集本身被取消」。

### 2.4 新增内容（红线 12，不迁移）

| 新增项 | 内容 | 为什么不迁移 |
| :--- | :--- | :--- |
| `textures/gui/sprites/tooltip/{background,frame}.png` | 各 100×100；`background` 128 B、border 9；`frame` 592 B、border 10 且 `stretch_inner: true` | 24w34a/24w35a 的 JAR 里 `textures/gui/sprites/tooltip/` **完全不存在**（只有 `data/.../tooltip_order.json`），旧包不可能有同名文件；原版 tooltip 底图从 `guiGraphics.fill` 硬编码颜色（-267386864 / 1347420415 / 1344798847）改成精灵绘制 |
| `textures/gui/sprites/tooltip/*.mcmeta` | `nine_slice width 100 height 100 border {9,10}` | 同上；`stretch_inner` 是新增可选字段（§2.4 末） |
| `models/equipment/**` 26 份 / `textures/entity/equipment/**` 39 张 / `textures/trims/entity/**` 36 张 | 原版默认装备定义与贴图 | 36 之前这些路径不存在，属新体系的原版默认数据，不是旧包既有内容的定义变更 |

**`GuiSpriteScaling.NineSlice` 的 `stretch_inner`（[补丁 :4312](../../../refer/diff/36-37.patch#L4312)）**：`Codec.BOOL.optionalFieldOf("stretch_inner", false)`，缺省 false。旧 `.mcmeta` 不写该字段完全合法，行为等同 36 之前（只拉伸边框、内部整块拉伸）⇒ **零迁移**。

**tooltip 渲染的旧入口全部消失**：`TooltipRenderUtil` 的 `renderFrameGradient` / `renderVerticalLine(Gradient)Optimized` / `renderHorizontalLine` / `renderRectangle` 5 个方法删除，改为两次 `blitSprite`（[补丁 :785-845](../../../refer/diff/36-37.patch#L785-L845)）。旧包从来没有办法通过资源路径影响 tooltip 底图（它是代码里 `fill` 出来的），所以这里也不存在「旧包覆写失效」的问题。

### 2.5 零影响

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `BakedOverrides` 新增 / `ItemOverrides` 删除 / `ItemOverride` 改 record | [补丁 :2050](../../../refer/diff/36-37.patch#L2050)、[:2231](../../../refer/diff/36-37.patch#L2231)、[:2226](../../../refer/diff/36-37.patch#L2226) | `models/item/*.json` 的 `overrides[{predicate,model}]` 语法一字未变，只是挂载点从 `BakedModel` 换到 `ItemModel` + `BakedOverrides` |
| `ModelDiscovery.INVENTORY_MODEL_PREFIX = "item/"` | [补丁 :4588](../../../refer/diff/36-37.patch#L4588) | `models/item/x.json` 仍是唯一物品模型入口；缺失只 `LOGGER.warn("Missing mandatory models: …")`，不崩 |
| `HumanoidArmorLayer` 改读 `Equippable.model()` | [补丁 :3897](../../../refer/diff/36-37.patch#L3897) | 段选择逻辑（`usesInnerModel` → `HUMANOID_LEGGINGS`/`HUMANOID`）与原版旧行为等价，只是资源来源从 `ArmorMaterial.layers()` 换成装备模型 |
| `CapeLayer.hasWings` → `hasLayer(ItemStack, LayerType)` | [补丁 :3508-3515](../../../refer/diff/36-37.patch#L3508-L3515) | 纯 Java 判定泛化；披风贴图仍走玩家皮肤，无资源路径 |
| `WingsLayer` 新增 / `ElytraLayer` 删除 | [补丁 :4044](../../../refer/diff/36-37.patch#L4044)、[:3571](../../../refer/diff/36-37.patch#L3571) | 旧的 `WINGS_LOCATION = textures/entity/elytra.png` 硬编码被删，改由装备模型 `wings` 层给路径；这是 §2.1 的一部分，不是独立迁移项 |
| 界面 17 个文件的 `blitSprite`/`guiGraphics` 调用点迁移 | `gui/**` | 调用点搬家，不新增/改名任何精灵路径 |
| 区块 / 着色器 / 后处理 10 个文件（`Octree`、`SectionOcclusionGraph`、`ShaderManager`、`PostChainConfig` 等） | `renderer/**` | 纯渲染管线内部重构，`shaders/core` 55 份、`shaders/post` 9 份内容零变化 |
| 输入 8 个文件（`Input` 删、`ClientInput` 新） | `player/**` + `multiplayer/**` | 与资源文件无关 |
| `Minecraft` / `DownloadedPackSource` / `SoundEngineExecutor` / `TelemetryEventLog` / `tutorial/**` | 各 1 | `DownloadedPackSource` 只是 `minecraft::tell` → `schedule`，不影响已下载包的判定 |

---

## 3. 子文档索引

本边界的资源语义只有一条主线（装备贴图换轨 + 一条图集改写），拆分子文档会让证据链断开，故**不设子文档**，全部内容收在本 README 内。

| 子文档 | 覆盖内容 |
| :--- | :--- |
| （无） | 装备贴图映射见 §2.1，装备模型 JSON 结构见 §2.2，图集改写见 §2.3，迁移对照见 §4 |

---

## 4. 迁移实现对比与结论

| 变化 | 影响 | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `models/armor/<mat>_layer_{1,2}` → `entity/equipment/humanoid{,_leggings}/<mat>` | B 类死路径（7 材质） | `moveEquipmentTextures` 的 `Arrays.asList("leather","chainmail","iron","gold","diamond","netherite","turtle")` 循环 | **已实现①** |
| `leather_layer_{1,2}_overlay` → `humanoid{,_leggings}/leather_overlay` | B 类死路径（2 张） | 同上，两条手写 pair | **已实现①** |
| `entity/elytra` → `entity/equipment/wings/elytra` | B 类死路径（1 张） | 同上 | **已实现①** |
| `entity/wolf/wolf_armor{,_overlay}` → `wolf_body/armadillo_scute{,_overlay}` | B 类死路径（2 张） | 同上 | **已实现①** |
| `trims/models/armor/*` → `trims/entity/humanoid{,_leggings}/*` | A 类结构（36 张，跨命名空间可解析） | `moveTrimTextures`（[IntermediatePackUpgrades.java:436-492](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L436-L492)） | **已实现②** |
| `models/armor/turtle_layer_1` → `humanoid/turtle_scute` | B 类死路径（1 张） | `moveEquipmentTextures` 把 `turtle` 的目标名映射为 `turtle_scute` | **已实现③** |
| `textures/entity/horse/armor/horse_armor_*.png`（4 张） | B 类死路径 | `HORSE_ARMOR_37` 循环搬到 `entity/equipment/horse_body/<mat>` | **已实现④** |
| `textures/entity/llama/decor/*.png`（17 张） | B 类死路径 | `LLAMA_DECOR_37` 循环搬到 `entity/equipment/llama_body/<name>` | **已实现⑤** |
| `atlases/armor_trims.json` 的 `sources[].textures` 改写 | A 类静默失效 | `rewriteArmorTrimsAtlas` 逐条改写并保留命名空间前缀（[IntermediatePackUpgrades.java:496-570](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L496-L570)） | **已实现⑥** |
| `models/equipment/*.json` 新入口 | 36 前不存在 | `rewriteModelReferences` 刻意不碰 `models/equipment/**` | pass-through 正确 |
| tooltip 精灵 4 条目 + `stretch_inner` | 新增内容 | — | 正确不处理（红线 12） |
| 物品模型 `overrides` 体系重写 | 零资源语义 | — | pass-through 正确 |
| 其余 60 余个 Java 文件 / 语言零变化 | 无 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L123-L125) 的 `case 37` 调用 `moveEquipmentTextures`，后者依次执行 `moveTexturePairs(workspace, 37, pairs, true)` → `moveTrimTextures(workspace)` → `rewriteArmorTrimsAtlas(workspace)` → `warnAssets(... "/textures/models/armor/")`（[:406-434](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L406-L434)）。

### 4.1 ① 盔甲层 / 皮革 overlay / 鞘翅 / 狼甲（已实现）

`moveEquipmentTextures` 构造 7 材质 × `_layer_1`（→ `entity/equipment/humanoid/<mat>`，`turtle` 为 `turtle_scute`）+ 6 材质 × `_layer_2`（→ `entity/equipment/humanoid_leggings/<mat>`，海龟无 leggings），再加手写 pair（两张皮革 overlay、鞘翅、狼甲两张）、两个名单常量（`HORSE_ARMOR_37`、`LLAMA_DECOR_37`），统一交给 `moveTexturePairs(..., true)`：目标处已有 `.png` 或 `.mcmeta` 时按红线 13「挪」删旧保新（走 `planTexturePair`），否则成对搬移；搬完后调 `rewriteModelReferences` 改写 `models/**` 里对旧贴图 id 的引用。命名空间钉死在 `UpgradeWorkspace.VANILLA`（= `assets/minecraft/`），符合 B 类纪律。

### 4.2 ② 纹饰贴图（已实现）

`moveTrimTextures` 用 `MigrationTables.assetPath(file)` 剥出相对路径，前缀匹配 `textures/trims/models/armor/`，把 `.png` 与 `.png.mcmeta` 一起收进 `trimStems`，按 `_leggings.png` 后缀分流到 `textures/trims/entity/humanoid_leggings/` 或 `textures/trims/entity/humanoid/`，并保留原命名空间前缀。目标处已有文件（或同一批里两个旧文件指向同一目标）时，按红线 13「挪」删除旧贴图与 sidecar 并告警，不覆盖作者的新文件。

测试覆盖见 [IntermediateFormat37UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java)：`movesVanillaAndCustomNamespaceArmorTrimTexturesIntoEntityLayerFolders`（[:22](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java#L22)）、`removesSourceTrimTextureWhenTargetAlreadyExists`（[:59](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java#L59)）、`renamesTheTurtleArmorLayerToTurtleScute`（[:74](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java#L74)）、`movesHorseArmorAndLlamaDecorIntoEquipmentFolders`（[:86](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java#L86)）、`removesSourceEquipmentTextureWhenTargetAlreadyExists`（[:102](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java#L102)）、`rewritesArmorTrimsAtlasEntriesToTheEntityFolders`（[:116](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java#L116)）、`leavesArmorTrimsAtlasAloneWhenItHasNoLegacyEntries`（[:141](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java#L141)）。

### 4.3 ③④⑤ 贴图缺口（已实现）

- **③ 海龟头盔**：`turtle_layer_1` 的目标名改为 `entity/equipment/humanoid/turtle_scute`（24w36a 的真实文件名；`humanoid/turtle.png` 没有任何消费者）。
- **④ 马甲**：`HORSE_ARMOR_37` = `leather/iron/gold/diamond`，逐张搬到 `entity/equipment/horse_body/<mat>`。
- **⑤ 羊驼装饰**：`LLAMA_DECOR_37` = 16 色 + `trader_llama`，逐张搬到 `entity/equipment/llama_body/<name>`；文件名与目标一一对应，尺寸同为 128×64。

### 4.4 ⑥ 图集覆写（已实现）

24w36a 的 `atlases/armor_trims.json` 只是把 `sources[0].textures` 的 36 条路径改写，schema 未变 ⇒ 旧覆写仍能解析、图集仍会构建，但列出的 sprite 已不存在；项目在 37 节点改写覆写里的旧路径。

- **`rewriteArmorTrimsAtlas`**：按大小写折叠定位 `assets/minecraft/atlases/armor_trims.json`，遍历 `sources[].textures`，把 `<ns>:?trims/models/armor/<name>[_leggings]` 改写为 `trims/entity/humanoid[_leggings]/<name>`，命名空间前缀原样保留（自定义命名空间的纹样文件同样被 `moveTrimTextures` 搬走，引用必须同步）。
- **37 的处置是「改」，不是「删」**：36 项与 §4.2 的搬移规则一一对应，两版 `palette_key` 与 `permutations` 完全相同 ⇒ 改写后作者的自定义调色板、额外来源继续生效。
- **与 89 节点不冲突**：37 是「来源路径失效」，89 是「图集本身被取消」；[ModernPackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java) 的 `migrateTrimPalettes` 到 89 才整文件删除。
---

## 5. 观察项

1. **本边界是「路径整体搬家」而非「定义方式改写」**：装备体系换了目录、换了 JSON 入口，但 PNG 一个像素都不用动。这类边界的迁移判定只需要一张路径映射表 + 尺寸核对，不需要切图——与 34→35 那种「契约整体换掉」的边界形成对照。
2. **不能机械照抄当期原版数据**：24w36a 自己的 `chainmail.json` / `netherite.json` 指向 `chain` / `diamond`，`humanoid/chain.png` 根本不存在。若迁移逻辑「读当期 JSON 的 texture 字段来定目标文件名」，就会把 `chainmail_layer_1` 搬到 `humanoid/chain.png`——比现在更糟。目标名必须按**材质语义**（`chainmail`、`netherite`、`turtle_scute`）而非当期 JSON 反查。
3. **`turtle` 的命名陷阱有两层**：既不是 `turtle`，也不是 `turtle_scute_layer_1` 这种机械拼接；正确值是 `turtle_scute`，而它恰好是 24 节点（1.20.5）把 `scute` 改名成 `turtle_scute` 的同一条命名线——两个节点的命名规则在这里交汇。
4. **`wolf_armor_crackiness_{low,medium,high}.png` 是「同批里唯一活下来的」**：它们同属 `WolfArmorLayer`，但不在 `24w36a` 的删除列表里（常量池实测 24w36a 的 `gtb.class` 仍持有三条路径）。迁移时若按「狼甲整套」粗暴搬运，会误伤这三张。
5. **纹饰图集是「定义文件该改、贴图只挪」的教科书案例**：旧贴图 `trims/models/armor/*` 按「挪」搬到 `trims/entity/humanoid[_leggings]/`（目标已有则删旧），而指向它们的 `atlases/armor_trims.json` 条目必须同步改写成新路径（见 §2.3/§4.4）。

---

## 附录 A：24w34a → 24w35a（同 pack 36 内部）

这两个快照的 `pack_version` 都是 `resource 36`（`data` 从 50 涨到 51），**不构成格式边**，单列在此以免与 §1.2 混淆。

| 项目 | 24w34a | 24w35a |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `f252db3368f588fa8c946dcbeed712bfe109e816` | `23e08d90ceee1b4c8864946479a766e7074f449f` |
| `pack_version` | `resource 36` / `data 50` | `resource 36` / `data 51` |
| JAR 内 `assets/` 条目数 | 8411 | 8419 |
| 新增 / 删除 / 变更 | — | **10 / 2 / 6** |

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 10 | `models/block/{bee_nest_empty,beehive_empty}.json`、`models/item/{bee_nest_empty,bee_nest_honey,beehive_empty,beehive_honey}.json`、`textures/gui/sprites/container/bundle/{bundle_progressbar_fill,bundle_progressbar_full}.png` + 各自 `.mcmeta` | 蜂巢拆分模型 + bundle 进度条精灵 |
| 删除 2 | `models/block/{bee_nest,beehive}.json` | 被 `*_empty` 取代 |
| 变更 6 | `blockstates/{bee_nest,beehive}.json`、`models/item/{bee_nest,beehive}.json`、`lang/{deprecated,en_us}.json` | 见下 |

实测内容（python `difflib` 逐行）：

- `blockstates/bee_nest.json` 的**全部 56 处变体**把 `"model": "minecraft:block/bee_nest"` 改成 `"minecraft:block/bee_nest_empty"`（`beehive` 同型）。
- `models/item/bee_nest.json` 从 `{"parent": "minecraft:block/bee_nest"}` 改为 `{"parent": "minecraft:block/bee_nest_empty", "overrides": [{"predicate": {"honey_level": 0}, "model": "item/bee_nest_empty"}, {"predicate": {"honey_level": 1}, "model": "item/bee_nest_honey"}]}`。
- `lang/en_us.json` 6876 → 6880 键（+4 / −0 / 改 1）。

**判定：pass-through 正确。** 这是**原版自己**把蜂巢/蜂箱拆成「空/有蜜」两套模型并改父链与变体指向，旧包若覆写 `blockstates/bee_nest.json` 或 `models/block/bee_nest.json`，其覆写仍然生效（路径未变），只是绕开了原版的新拆分；属原版内容重构，不是旧包定义方式的变更，无需迁移，也**不构成 format 36→37 的任何一条结论**。
