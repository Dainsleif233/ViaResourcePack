# Format 44 → 45 源码级变更分析（24w45a → 24w46a）

本文档基于反混淆源码补丁 [refer/diff/44-45.patch](../../../refer/diff/44-45.patch)（**83 个客户端类文件**：11 新增 + 64 修改 + 8 删除；共 **4132 行** diff、**153** 个 hunk、**+1329 / −1251**），结合 24w45a / 24w46a 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量比对与逐像素核对，梳理资源包格式从 **Format 44**（24w45a）跃迁至 **Format 45**（24w46a 起）的客户端源码与资产变化，并对照 ViaResourcePack 当前实现评估迁移完整性。

*注：本边界是 43 以后序列里**唯一没有 `ReportEnvironment` 版本串锚点**的一个 —— 补丁内 grep `24w45a` / `24w46a` 全部 0 命中。版本跃迁改用两个 JAR 的 `version.json` 确认：`pack_version` 由 `{resource 44, data 59}` 变为 `{resource 45, data 60}`。*

**核心结论**

1. **本边界唯一真正改变「物品模型定义方式」的是条件谓词表**：`minecraft:xmas` 与 `minecraft:shift_down` 被删除，新增 `minecraft:extended_view` 与 `minecraft:keybind_down`（补丁 [:1531-1545](../../../refer/diff/44-45.patch#L1531-L1545)）。旧包在 `items/*.json` 里写了被删的两个谓词，会让**该条物品定义整体解码失败并回退 missing model**（不阻断整包加载）。
2. **`extended_view` 不能等价替代 `shift_down`**：前者判定是 `return itemDisplayContext == ItemDisplayContext.GUI && Screen.hasShiftDown();`（补丁 [:1601-1623](../../../refer/diff/44-45.patch#L1601-L1623)），只在 GUI 上下文成立；旧 `shift_down` 在任何 `ItemDisplayContext` 下都成立（手持、掉落物、展示框）。这是「可近似、不可等同」的映射。
3. **`special/head` 新增可选 `texture` 字段**（补丁 [:2030-2102](../../../refer/diff/44-45.patch#L2030-L2102)），值语义是**去掉 `textures/entity/` 前缀、去掉 `.png` 的相对路径**（bake 时 `.map(resourceLocationx -> resourceLocationx.withPath(string -> "textures/entity/" + string + ".png"))`）。旧包不可能写过该字段，属纯新增；但它确立了后续一类「覆盖材质」的路径约定。
4. **新增 `standing_sign` / `hanging_sign` 两个 special 渲染器**（补丁 [:2217](../../../refer/diff/44-45.patch#L2217) 与 [:1968](../../../refer/diff/44-45.patch#L1968)），并把全部 WALL 变体补进 block→renderer 映射（补丁 [:2103-2216](../../../refer/diff/44-45.patch#L2103-L2216)）。其 `texture` 只做 `withPrefix("entity/signs/")`，不带 `textures/` 与 `.png`。属新增，红线 12 不迁移。
5. **`CubeMap` 从数组改列表纯属加载链重构，路径规则一字未改**：旧 `private final ResourceLocation[] images = new ResourceLocation[6];` + `this.images[i] = resourceLocation.withPath(resourceLocation.getPath() + "_" + i + ".png");` → 新 `private final List<ResourceLocation> sides;` + 同一条路径拼接的 `IntStream.range(0, 6)`；`preload(TextureManager, Executor)` 换成 `registerTextures(TextureManager)`（补丁 [:537-591](../../../refer/diff/44-45.patch#L537-L591)）。全景图六面仍是 `<path>_0.png` … `<path>_5.png`。
6. **`.mcmeta` 的 JSON 语法本边界零变化**：五个 metadata section（animation / texture / gui / language / villager）全部改成 `MapCodec` + `MetadataSectionType`，但字段名 `frames` / `width` / `height` / `frametime` / `interpolate` / `blur` / `clamp` / `hat` / `scaling` 逐一保持不变，帧的「纯数字形式」也仍被 `Codec.either(NON_NEGATIVE_INT, FULL_CODEC)` 接受（补丁 [:3720-4109](../../../refer/diff/44-45.patch#L3720-L4109)）。
7. **本边界没有 `textures/effect/` 相关变更**：24w34a–25w03a 全程该目录只有 `dither.png` 一个文件，补丁内 grep `textures/effect` / `effect/` 均 0 命中。
8. **24w46a 唯一新增的 GUI 精灵边车是 `slot_background.png.mcmeta`**（九宫格 `{"gui":{"scaling":{"type":"nine_slice","width":24,"height":24,"border":4}}}`），而 `slot_highlight_back/front.png.mcmeta` 在 24w45a 就已存在 —— 这是原版给**已有**精灵补边车，不是给旧包的新约定，旧包没有该文件也正常渲染。

---

## 1. 版本与格式跃迁事实（83 个文件全览）

按职责把补丁的 **83** 个文件划分为互斥的 **8 组**（53 + 13 + 10 + 2 + 2 + 1 + 1 + 1 = 83）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 渲染器 | 53 | `renderer/**`：`CubeMap`、`Sheets`、`ShaderManager`、`TextureSlots`、`TextureManager`/`TextureAtlas`/`SpriteLoader` 纹理链重构、`blockentity/Sign*` 三件套拆分、`special/*` 四个渲染器、`texture/*` 十三个类 | **有**（见 §2.1 / §2.2） |
| 资源 | 13 | `resources/**`：`SkinManager` 改吃 `TextureManager` 内部注入、`MapTextureManager`、`TextureAtlasHolder`、`metadata/{animation,gui,language,texture}` 五套 Codec 化 | **无**（JSON 字段名不变，见 §2.4） |
| 界面 | 10 | `gui/**`：`LoadingOverlay` / `TitleScreen` 的 `registerTextures` 静态化、`GuiSpriteManager` 改 `MetadataSectionType`、配方书三件套 | 无 |
| 客户端 | 2 | `client/Minecraft.java`、`KeyMapping.java`：`SkinManager` 构造签名与贴图注册时机 | 无 |
| 数据生成 | 2 | `data/models/BlockModelGenerators`、`ItemModelUtils`：新增 `local_time` / `holder_type` 谓词的原版用法 | 无（生成器侧） |
| 客户端模型 | 1 | `model/geom/builders/PartDefinition` | 无 |
| 多人 | 1 | `multiplayer/PlayerInfo` | 无 |
| 播放器 | 1 | `player/LocalPlayer` | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 24w45a（format 44） | 24w46a（format 45） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `4db71417912fdd7be8aed0792bc09dc70e505ff5` | `9e9dfb043846a9f40986e6504333e6a81d45ff9b` |
| 客户端 JAR 大小 | 28300237 B | 28308596 B |
| `version.json` 的 `pack_version` | `resource 44` / `data 59` | `resource 45` / `data 60` |
| JAR 内 `assets/` 条目数 | 9379 | 9380 |
| `assets/` 新增 / 删除 / 变更 | — | **1 / 0 / 25** |
| `assets/minecraft/items/` 文件数 | 1385 | 1385 |
| `textures/effect/` 条目数 | 1（`dither.png`） | 1（`dither.png`） |

> 关键：本边界**不是** `items/` 目录的引入点。实测 24w44a 的 `assets/minecraft/items/` 是 **0** 个文件，24w45a 才出现 **1385** 个 —— 也就是说 `items/` 入口属于 **Format 44（24w45a）**，本边界只是修改了其中 2 个文件的内容。把这件事记到 45 头上会导致整个 44 节点的判定错位。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 1 | `textures/gui/sprites/container/bundle/slot_background.png.mcmeta` | 原版给已有精灵补九宫格边车，见 §2.3 |
| 变更 2（`items/`） | `chest.json`、`trapped_chest.json` | `minecraft:xmas` → `minecraft:local_time` + `pattern: "MM-dd"` + cases `["12-24","12-25","12-26"]`，见 §2.1 |
| 变更 1（`lang/`） | `deprecated.json` | 客户端 classpath 资源，不从资源包读，零影响 |
| 变更 2（`textures/block/`） | `chiseled_resin_bricks.png`、`exposed_copper_bulb_lit_powered.png` | 纯像素更新 |
| 变更 3（`textures/gui/`） | `container/bundle/{slot_background,slot_highlight_back,slot_highlight_front}.png` | 24×24 尺寸不变，仅字节变化（111→113、96→114、96→114 B） |
| 变更 17（`textures/item/`） | `<color>_bundle_open_front.png` 等 | 纯像素更新 |

---

## 2. 变更分类与红线 12 判定

> **分类口径**：**A 类** = 跨命名空间解析结构变更（codec / 注册表 / 判别器层面，任何命名空间的同名定义都受同一条约束，迁移规则可扫全命名空间）；**B 类** = 原版内容自身的资产或消费者变更（必须钉死 `assets/minecraft/` 精确路径，自定义命名空间不读不改）；**C 类** = 静默失效（旧素材被新路径取代，文件还在但已无消费者，按「无法消费即删」处置）。

### 2.1 A 类：条件谓词表删两项、增两项（跨命名空间，写了就整条物品定义解码失败）

| 项 | 24w45a（format 44） | 24w46a（format 45） |
| :--- | :--- | :--- |
| 注册表 | `minecraft:xmas` → `IsXmas.MAP_CODEC`；`minecraft:shift_down` → `IsShiftDown.MAP_CODEC` | 两项删除；新增 `minecraft:extended_view` → `ExtendedView.MAP_CODEC`、`minecraft:keybind_down` → `IsKeybindDown.MAP_CODEC` |
| 旧 `IsXmas` 语义 | `record IsXmas(boolean value)`，构造时取 `ChestRenderer.xmasTextures()`，`MapCodec.unit(IsXmas::new)` | 无（由 `minecraft:local_time` + `pattern` 日期匹配替代） |
| 旧 `IsShiftDown` 语义 | `return Screen.hasShiftDown();`，任意 `ItemDisplayContext` 都成立 | 无（`extended_view` 只在 `ItemDisplayContext.GUI` 成立） |
| 新增 `keybind_down` | 无 | `record IsKeybindDown(KeyMapping keybind)`，`Codec.STRING` 解析，未知键报 `Invalid keybind: <name>` |
| 接口签名 | `boolean get(ItemStack, @Nullable ClientLevel, @Nullable LivingEntity, int)` | 增第 5 参 `ItemDisplayContext itemDisplayContext` |

**判定：A 类（跨命名空间解析结构变更）。** `items/*.json` 不只原版可写，任何命名空间都能写同结构文件，而 `ConditionalItemModelProperties.ID_MAPPER` 是全局 `byNameCodec` dispatch，删掉一个键就对**所有命名空间**的定义同时生效 —— 所以迁移规则可以扫全命名空间、不必钉死路径。 `ConditionalItemModelProperties` 的 `ID_MAPPER` 是 `byNameCodec` 的 dispatch，未知谓词名会让**整份 `items/<item>.json` 解码失败**，该物品回退 missing model —— 加载不报错、整包也不失败，属于最难发现的形态。

**为什么不能机械映射**：`shift_down` 的判定不区分显示上下文，而 `extended_view` 只在 `GUI` 成立；在手持 / 掉落物 / 展示框里把 `shift_down` 改写成 `extended_view` 会让原本生效的分支永不命中。`xmas` 更彻底 —— 它读的是 `ChestRenderer.xmasTextures()` 这个「客户端是否处于圣诞期」的全局布尔，新版改由 `local_time` 的日期模式在数据侧表达，两者的启用条件（系统时钟 vs 客户端硬编码判定）不同源。

### 2.2 A 类（纯新增，红线 12 不迁移）

| 新增项 | 位置 | 为什么旧包不需要 |
| :--- | :--- | :--- |
| `special/head` 的 `texture` 字段 | [补丁 :2030-2102](../../../refer/diff/44-45.patch#L2030-L2102) | 旧版 `Unbaked` 只有 `kind` 一个字段，作者不可能写过 |
| `minecraft:standing_sign` / `minecraft:hanging_sign` 渲染器 | [补丁 :1968](../../../refer/diff/44-45.patch#L1968) / [:2217](../../../refer/diff/44-45.patch#L2217) | 新类型，旧包模型里不存在这两个 `type` |
| 全部 WALL 变体（7 个墙头/墙骷髅、12 色墙旗、`WALL_SIGN` / `WALL_HANGING_SIGN`） | [补丁 :2103-2216](../../../refer/diff/44-45.patch#L2103-L2216) | 纯注册表补齐，旧版靠方块 state 复用同一渲染器 |
| `minecraft:local_time` / `minecraft:holder_type` 选择属性 | [补丁 :1957-1967](../../../refer/diff/44-45.patch#L1957-L1967) | 新属性名，旧包 `select` 的 `property` 里没有 |
| `WITHER_SKELETON_SKULL` 从 `Types.SKELETON` 改挂 `Types.WITHER_SKELETON` | [补丁 :2118-2119](../../../refer/diff/44-45.patch#L2118-L2119) | 渲染器内部类型归属，作者不参与 |

### 2.3 B 类：本边界没有失去消费者的旧资产 —— 该组为空

24w46a 的 `container/bundle/` 目录共 12 个文件，24w45a 是 11 个，**唯一新增是 `slot_background.png.mcmeta`，没有任何删除**。三个 PNG 的字节变化是原版自己重绘（尺寸恒为 24×24）。因此本边界不存在「旧文件在新版已无消费者」的条目。

### 2.4 零影响（其余 78 个类文件 + 22 个纯内容资产变更）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `CubeMap` 数组→列表、`preload`→`registerTextures` | [补丁 :537-591](../../../refer/diff/44-45.patch#L537-L591) | 六面路径拼接表达式一字未改，仍是 `<path>_0..5.png` |
| `Sheets` 的 `createSignMaterial` 重载 | [补丁 :712-738](../../../refer/diff/44-45.patch#L712-L738) | 旧调用点改为委托，`withPrefix("entity/signs/")` 与原字符串拼接结果相同 |
| `SkullSpecialRenderer` 默认贴图路径 | [补丁 :2090-2100](../../../refer/diff/44-45.patch#L2090-L2100) | `texture` 缺省时仍走原版 `textures/entity/<type>` 常量，既有路径不变 |
| 五套 metadata Codec 化 | [补丁 :3720-4109](../../../refer/diff/44-45.patch#L3720-L4109) | JSON 字段名与取值范围不变，仅解析实现从 `JsonObject` 换 `Codec` |
| `TextureSlots` 两行 `remove` | [补丁 :774-788](../../../refer/diff/44-45.patch#L774-L788) | 只修同一 slot 名在 `value` / `reference` 间切换时的残留，模型 `textures` 语义不变 |
| `SkinManager` 构造签名、`HttpTexture`→`SkinTextureDownloader`、`PreloadedTexture`→`ReloadableTexture`/`TextureContents` | [补丁 :2334](../../../refer/diff/44-45.patch#L2334) / [:2661](../../../refer/diff/44-45.patch#L2661) / [:3178](../../../refer/diff/44-45.patch#L3178) | 皮肤下载与预加载实现类替换，路径与文件格式不变 |
| `ShaderManager` 预加载列表改 `Set` | [补丁 :679-715](../../../refer/diff/44-45.patch#L679-L715) | 去重优化，`shaders/` 的装载入口与文件名不变 |
| `GuiSpriteManager` / `TextureAtlasHolder` 改 `MetadataSectionType` | [补丁 :126-141](../../../refer/diff/44-45.patch#L126-L141) / [:3691](../../../refer/diff/44-45.patch#L3691) | 图集元数据读取接口类型替换 |
| 三张 bundle PNG 重绘 | 资产差分 | 纯像素，非结构 |
| `lang/deprecated.json` | 资产差分 | 客户端 classpath 硬编码加载，不从资源包读 |

---

## 3. 子文档索引

本边界没有需要单独展开的子主题，全部内容收在本文件的 §1 与 §2：变更面只有一处资源包可见语义，其余文件为引擎重构或新内容，逐条判定已在 §2 的表格里给出。

## 4. 迁移实现对比与结论

| 变更项 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `minecraft:xmas` / `minecraft:shift_down` 被删 | 是（A 类：写了即整条定义失败） | 无。入口 [IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L121-L126) 只有 `case 44`，**没有 `case 45`**，45 节点整体 pass-through | **缺口** |
| `shift_down` 语义近似到 `extended_view` | 否（不可等同，硬改写会改坏手持分支） | — | 正确不处理 |
| `special/head` 新增 `texture` | 否（红线 12 纯新增） | — | 正确不处理 |
| `standing_sign` / `hanging_sign` 渲染器 + WALL 变体 | 否（红线 12） | — | 正确不处理 |
| `minecraft:local_time` / `minecraft:holder_type` | 否（红线 12） | — | 正确不处理 |
| `.mcmeta` 五套 Codec 化 | 否（字段名与取值不变） | — | 零影响，pass-through 即完整 |
| `CubeMap` / `Sheets` 重构 | 否（路径规则不变） | — | 零影响，pass-through 即完整 |
| `slot_background.png.mcmeta` 新增 | 否（原版给已有精灵补边车） | — | 正确不处理 |
| 其余 22 个内容资产与 78 个类文件 | 否 | — | pass-through 正确 |

当前实现入口见 [IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L121-L126)：`case 44` 做的是 `moveEquipmentDefinitions` + `ItemEntrypointUpgrade.apply` + OptiFine/CIT 告警，这三者都属于**上一个边界（43→44，`items/` 入口引入）**的收尾，与本边界的谓词表删除无关。[ItemEntrypointUpgrade](../../../src/main/java/top/syshub/viarp/convert/intermediate/ItemEntrypointUpgrade.java) 的迁移表只覆盖 `models/item/*.json` 的 `overrides` 转 `items/*.json`，不检查 `items/*.json` 内部的 `property` 名。

### 4.1 缺口细节：谓词删除没有任何处置

`xmas` / `shift_down` 在旧包里是**合法写法**（24w45a 的 `chest.json`、`trapped_chest.json` 自己就用了 `xmas`），因此按红线 12 的判定基准「源版本合法存在」，它们应当被适配，而不是当新特性忽略。当前没有任何规则扫描 `items/*.json` 的 `when` 节点，作者从 24w45a 抄来的谓词会安静地退化成 missing model。

可行的处置方向（按「无法消费即删」口径）：`xmas` 无从等价替代时删除该分支并告警；`shift_down` 若要保留，只能保留原分支结构并把谓词名原样留下 + 告警「新版无同名谓词，`extended_view` 仅 GUI 生效，需人工确认」。**不建议自动改写成 `extended_view`**，理由见 §2.1。

---

## 5. 观察项

1. **这是 43 以后唯一缺失 `ReportEnvironment` 锚点的边界**。以后凡是看到补丁内没有版本串的，必须回到两个 JAR 的 `version.json` 取 `pack_version`，不能凭相邻边界的字符串推断。
2. **`items/` 目录的归属极易记错**：24w44a 为 0 个文件、24w45a 为 1385 个，所以「引入 `items/` 入口」是 Format **44** 的事件；本边界只改其内容。任何把 `models/item` → `items/` 的迁移规则挂到 45 上的设计都会晚一个节点。
3. **同一 hunk 内的删+增不是两个独立变更**：`xmas` 的删除与 `local_time` 的新增出现在同一处，但两者是不同属性类型（conditional vs select），迁移判定必须分开，不能因为「有替代」就一起放过。
4. **本边界确立了两条「路径值不带前缀」的约定**：`special/head` 的 `texture`（相对 `textures/entity/`）与 sign 的 `texture`（相对 `textures/entity/signs/`）。后续玩家头颅沿用同一形状，检查旧包时应当把这个形状当作判据而不是特例。
5. **`TextureContents` / `ReloadableTexture` 的引入让「纹理是否参与图集」变成独立对象**，在本边界只影响加载时机（`preload` 未来 → `registerForNextReload` 立即注册），不改变任何资源路径；到更后面的 CubeMap 相关改动才需要重新评估。
