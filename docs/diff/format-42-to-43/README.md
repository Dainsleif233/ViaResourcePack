# Format 42 → 43 源码级变更分析（1.21.3 → 24w44a）

> 依据：`refer/diff/42-43.patch`（119 文件、319 hunk、+1960/−1349 行，全部位于 `net/minecraft/client/**`）与相邻两个客户端快照 1.21.3 / 24w44a 的 `assets/` 逐文件 sha1 比对。
> 版本锚点：`ReportEnvironment.java` 补丁 :3150-3157 把版本串 `"1.21.3"` 改成 `"24w44a"`；快照 `version.json`：1.21.3 `{resource 42, data 57}`（world 4082），24w44a `{resource 43, data 58}`（world 4174）。
> 口径：只处理 42 → 43 本身（红线 14）；处置只针对原版命名空间（红线 13）。

## 核心结论

1. **唯一的 GUI 资源路径重组**：25 个图标从 blocks 图集（`textures/item/*`）与 `textures/gui/sprites/container/{horse,loom}/*` 挪到 gui 图集 `textures/gui/sprites/container/slot/*`。其中 19 张 `item/empty_*` 与新图**逐字节相同**；3 张 horse 槽底**与 `container/slot.png` 逐像素相同**（不含图标）；3 张 loom 是「槽底裁 16×16 + 图标」的合并图。旧路径在 43 已无消费者。
2. **4 张既有 GUI 精灵新增 `nine_slice` 边车**（`advancements/box_obtained`、`box_unobtained`、`toast/system`、`toast/tutorial`）：42 的拉伸/手工分段语义在 43 变成九宫格，旧包只覆盖 PNG 时会继承原版 `.mcmeta`。
3. **`blockstates/creaking_heart.json` 属性改名**：`creaking=active|dormant|disabled` → `active=true|false`；旧键在新版是未知属性，变体匹配抛错后整块回退缺失模型。
4. **25 个盔甲物品模型的 `trim_type` 谓词整体除以 10**（0.1…1.0 → 0.01…0.1）并新增 resin 0.11；根因是 data 侧 `trim_material` 的 `item_model_index` 同步除以 10（`data/minecraft/trim_material/*.json`，quartz 0.1→0.01 … amethyst 1.0→0.1，resin 新增 0.11）。
5. 图集 `armor_trims.json` / `blocks.json` 只新增 resin 调色板置换；`lang/en_us.json` 29 增 1 删；新增的 119 个资产全部属于新内容（resin、eyeblossom、pale_oak 落叶粒子、无旧对应物的 slot 图标），按红线 12 不补齐。
6. 其余改动文件全部是 Java 引擎重构（后处理程序加载期预编译、粒子渲染类型记录化、横幅模型拆 standing/wall + flag、行挂牌模型按 attachment 拆分、音轨信息记录化等），不改变任何资源包定义结构。
7. **项目已补齐 43 的迁移**：`IntermediatePackUpgrades` 的 `case 43` 依次执行槽位贴图搬运、合并图拆分 / stretch 边车、`creaking_heart` 属性重写、`trim_type` 谓词缩放。第 1–4 项全部有实现，边界与残留见 §4。

## 1. 版本跃迁与文件分组

| 快照 | pack_version | world_version | 客户端 JAR sha1 | 大小 |
| --- | --- | --- | --- | --- |
| 1.21.3 | resource 42 / data 57 | 4082 | `6f67d19b4467240639cb2c368ffd4b94ba889705` | 27,844,259 B |
| 24w44a | resource 43 / data 58 | 4174 | `aee14fb6019ac3460574eaecdad3b66a96dfd6e6` | 27,894,481 B |

补丁共 119 文件 = **112 改 + 5 新增 + 2 删除**：

- 新增：`model/BannerModel.java`、`model/BannerFlagModel.java`、`model/VillagerLikeModel.java`、`particle/FallingLeavesParticle.java`、`sounds/MusicInfo.java`
- 删除：`model/VillagerHeadModel.java`、`particle/CherryParticle.java`

按目录互斥分组（合计 119）：

| 组 | 文件数 | 代表 |
| --- | --- | --- |
| `client/renderer/**` | 41 | RenderType、SkyRenderer、ScreenEffectRenderer、BannerRenderer、HangingSignRenderer、ShaderManager、PostChain |
| `client/gui/**` | 31 | GuiGraphics、HorseInventoryScreen、LoomScreen、SmithingScreen、AdvancementWidget、Font、BakedGlyph |
| `client/model/**` | 16 | ModelLayers、BannerModel（新）、BannerFlagModel（新）、RabbitModel、FelineModel |
| `client/particle/**` | 9 | ParticleRenderType、ParticleEngine、FallingLeavesParticle（新）、CherryParticle（删） |
| `client/multiplayer/**` | 7 | ClientLevel、ClientPacketListener、PlayerInfo |
| `client/tutorial/**` | 5 | 教程步骤改 `ClientLevel` |
| `client/sounds/**` | 4 | MusicManager、MusicInfo（新）、SoundEngine、SoundManager |
| `client/player/**` | 3 | LocalPlayer、RemotePlayer |
| `client/resources/**` | 1 | DownloadedPackSource |
| `client/animation/**` | 1 | CreakingAnimation |
| `client/Minecraft.java` | 1 | Minecraft |

### 1.1 快照与资产差分

`assets/` 条目 8690 → 8784：**+119 / −25 / 44 变更**。

新增 119 的分类：

| 类别 | 数量 | 说明 |
| --- | --- | --- |
| `textures/gui/sprites/container/slot/*.png` | 27 | 25 张有旧对应物，`brewing_fuel`、`potion` 为纯新增 |
| `models/item/*` | 35 | 25 个 `*_resin_trim` + 10 个 resin 物品模型 |
| `models/block/*` | 19 | resin / eyeblossom（含两个 emissive 模板） |
| `blockstates/*` | 11 | resin 方块与 eyeblossom |
| `textures/block/*` | 7 | resin 与 eyeblossom |
| `textures/particle/pale_oak_{0..11}.png` + `particles/pale_oak_leaves.json` | 13 | 新落叶粒子 |
| `*.png.mcmeta` | 4 | box_obtained、box_unobtained、toast/system、toast/tutorial 的 `nine_slice` 边车 |
| `textures/item/{resin_brick,resin_clump}.png` + `textures/trims/color_palettes/resin.png` | 3 | resin 物品与调色板 |

删除 25 全部是槽位贴图（6 张 `container/{horse,loom}/*_slot` + 19 张 `textures/item/empty_*`）。44 个变更里 25 个盔甲物品模型、2 个图集、2 个语言、1 个 blockstate、14 个纯美术或常量可见性变化（bricks 系列、pale_oak 告示牌与物品图标、magmacube、brewing_stand、toast/system 等）。

## 2. 变更分类与红线 12–14 判定

### 2.1 A 类：GUI 槽位图标路径重组（挪）

详见 [gui-slot-sprites-and-scaling.md](gui-slot-sprites-and-scaling.md)。19 张图标逐字节相同，属纯挪；3 张 horse 槽底与通用槽底逐像素相同、3 张 loom 是槽底⊕图标的合并图，需要拆分或删除。旧路径无消费者，留着不会导致加载失败，但作者的图标会静默消失、退回原版。

### 2.2 A 类：`creaking_heart` 属性改名（改）

`blockstates/creaking_heart.json` 的变体键由 `axis=x,creaking=active` 一类改为 `active=true,axis=x`。旧包里覆盖该文件的作者会用旧属性名；`VariantSelector` 对未知属性/未知值抛错，`BlockStateModelDispatcher` 捕获后记日志并回退缺失模型（方块变紫黑，包仍能加载）。映射关系由原版模型分配给出：`active` 与 `dormant` 都指向激活模型 ⇒ `true`；`disabled` 指向未激活模型 ⇒ `false`。属性本身是 common 侧方块代码，不在本客户端补丁里，只能从资产差分取证。

### 2.3 B 类：`trim_type` 谓词缩放（改）

25 个 `models/item/*{_boots,_chestplate,_helmet,_leggings}.json` 与 `turtle_helmet.json` 的 `overrides[].predicate.trim_type` 从 0.1…1.0 变为 0.01…0.1，并新增 `resin` 0.11。根因在 data 侧（`trim_material` 的 `item_model_index`），但后果落在 assets：作者在物品模型里硬编码的旧阈值会匹配到错误的纹饰。整体除以 10 保序，可等价改写。

### 2.4 B 类：GUI 精灵新增 `nine_slice` 边车（改）

详见 [gui-slot-sprites-and-scaling.md](gui-slot-sprites-and-scaling.md)。`box_obtained`/`box_unobtained`（200×26，border 10）、`toast/system`（PNG 160×32→160×64，border 左右 17/4、上下 30/4）、`toast/tutorial`（160×32，border 3）在 43 起按九宫格绘制；42 是拉伸或手工分段。旧包覆盖 PNG 而不提供 `.mcmeta` 时会继承原版九宫格。

### 2.5 C 类：只增不迁

- 图集 `armor_trims.json`、`blocks.json`：只新增 `permutations.resin`（纯新增，红线 12）。
- 语言：`en_us` 29 增 1 删（`subtitles.entity.creaking.angry` 删除）；`deprecated.json` 的 `removed` 232 → 238。旧包覆盖语言文件不会因此失效。
- resin / eyeblossom / pale_oak 粒子的方块、物品、贴图、blockstate、模型：全部是新内容。

### 2.6 零影响：Java 引擎重构

详见 [java-and-render-refactors.md](java-and-render-refactors.md)。

## 3. 子文档索引

| 文档 | 主题 |
| --- | --- |
| [gui-slot-sprites-and-scaling.md](gui-slot-sprites-and-scaling.md) | 25 个槽位贴图的路径重组、像素关系与 `nine_slice` 边车 |
| [armor-trims-blockstates-and-atlases.md](armor-trims-blockstates-and-atlases.md) | `trim_type` 缩放、`creaking_heart` 属性、图集与语言 |
| [java-and-render-refactors.md](java-and-render-refactors.md) | 渲染、模型、粒子、音轨等纯 Java 重构 |

## 4. 迁移实现对比与结论

| 变更 | 能否迁移 | 如何实现 | 项目现状 |
| --- | --- | --- | --- |
| 19 张 `item/empty_*` 图标 | 能（无损） | 挪到 `container/slot/*`（含 `.mcmeta`）；目标已存在则删旧（红线 13） | 已实现：`SLOT_SPRITE_MOVES_43` + `moveTexturePairs(..., true)` |
| 3 张 horse 槽底 | 部分（粒度丢失） | 旧文件 ≡ `container/slot.png`；43 的槽底仍取该文件 ⇒ 可挪到 `container/slot.png` 保留外观但扩散到全部槽位；目标已存在则删旧 + 告警 | 已实现（取舍见 §4.2）：只保留图标像素，纯槽底旧图直接删 |
| 3 张 loom 合并图 | 能（拆） | 旧 = `slot.png.crop(1,1,17,17)` ⊕ 图标；提取与槽底不同的像素写入 `container/slot/{banner,dye,banner_pattern}`（原版三张可 0 像素重建） | 已实现：`GuiSlotSpriteUpgrades.splitComposite` |
| 4 个 `nine_slice` 边车 | 部分 | 包覆盖 PNG 且无 `.mcmeta` 时写 `{"gui":{"scaling":{"type":"stretch"}}}` 恢复 42 的拉伸语义；42 的 toast/advancement 分段拼贴无法完全复现 | 已实现（部分）：`restoreStretchScaling` |
| `creaking_heart` 属性 | 能 | 重写 `variants` 键与 `multipart` 的 `when`：`active`/`dormant` → `true`，`disabled` → `false` | 已实现：`rewriteCreakingHeartProperties43` |
| `trim_type` 谓词 | 能 | `overrides[].predicate.trim_type` 除以 10（保序） | 已实现：`scaleTrimTypePredicates43` |

### 4.1 结论

43 的资源包语义变化集中在 GUI 槽位贴图与元数据，另有两条容易漏掉的 schema 级变化（blockstate 属性、物品模型谓词）。6 项均已实现；没有一项会导致资源包加载失败，未处理时的后果都是「旧包仍能加载但画面静默退化」。

### 4.2 槽位合并图的拆分边界

- 43 的槽底是纯色（`container/slot.png` 内部 16×16 全为 `(139,139,139,255)`），所以「旧图里与槽底不同的像素」就是图标；实现优先拿包内 `container/slot.png` 的同一区域做参照，没有才退回纯色。
- horse 槽底本身不含图标：旧图与槽底逐像素相同就只删旧图，不把 18×18 槽底写进 `container/slot.png`（那会覆盖原版槽底、扩散到全部槽位）。
- 目标 `container/slot/<icon>.png` 已存在 ⇒ 视为作者提前适配，只删旧图并告警（红线 13「挪」）。
- 只认 16×16 / 18×18 两种尺寸；缩放过的合并图不猜，删旧图并告警。
- `toast/system` 在 42 是代码里的三段拼贴，`stretch` 只能近似，无法完全复现九宫格的圆角与边框。

## 5. 观察项

1. `container/horse/chest_slots.png` 在 1.21.3 仍有消费者，且 43 也保留，不能按目录整删。
2. `container/slot.png` 两版逐字节相同（18×18），是判断 horse 槽底归属的关键。
3. `textures/entity/signs/hanging/pale_oak.png` 的变更只是美术；行挂牌的 `ModelLayers` 名字改为 `hanging_sign/<wood>/<attachment>`，是模型层而非资源路径。
4. `ShaderManager` 起改为把后处理链的 pass 程序一并预编译：后处理程序编译失败会更早触发恢复流程，但 JSON 结构未变。
