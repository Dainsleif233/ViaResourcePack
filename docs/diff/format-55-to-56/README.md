# Format 55 → 56（1.21.5 → 25w15a）源码级变更分析

> 证据基准：`refer/diff/55-56.patch`（11891 行；219 个文件 = 179 改 + 39 新增 + 1 删除；630 个 hunk；+4060/−1843），全部路径位于 `net/minecraft/client/`。补丁内 `ReportEnvironment` 的版本串由 `"1.21.5"` 改为 `"25w15a"`（patch:9844-9856），与 [pack-version-changes.md](../../../refer/pack-version-changes.md):63 的 `55->56: 1.21.5->25w15a` 一致；`55` 覆盖 1.21.5-pre1 到 1.21.5。
> 官方变更清单见 [03.md](../../research/resource-pack-versions/03.md):513-524（`56 · 25w15a`）。
> 本工作区没有 1.21.5 / 25w15a 的客户端 JAR，因此没有 assets 索引差分与逐文件 sha1 对比；凡涉及具体贴图内容或具体资源路径的结论一律标「需 JAR 复核」。
> 判定口径是 AGENTS.md 的红线 12–14，只针对 55 → 56 这一个节点。

## 核心结论

1. **既有资源路径、贴图画布、模型/字体 JSON Schema 均无变化。** 全补丁没有删除或改名任何既有 `ResourceLocation`；唯一被「移动」的是 HUD 经验条/跳跃条的 5 个 sprite 常量（从 `Gui.java` 搬进新的 contextualbar 渲染器，ID 不变，patch:4193-4282）。补丁里仅有的两处 `LayerDefinition.create(meshDefinition, 64, 64)` 都属于新增的快乐恶魂模型（patch:9429、9521），既有实体贴图没有尺寸变化。
2. **唯一有资源包语义的已知变化是 `sounds.json` 的事件键改名**：`block.sand.wind` → `block.dry_grass.ambient`（03.md:523）。55-56 补丁只含客户端源码、不含 `SoundEvents`，无法从补丁核对；受影响的只是覆盖了 `sounds.json` 的包，迁移方式是把旧键改名（新键已存在则删旧键）。
3. **四足动物腿部的镜像变化是渲染层变化，贴图上无法等价修复**：`QuadrupedModel.createBodyMesh` 新增两个镜像开关（patch:9547-9581），猪改为镜像左腿（9543）、羊改为镜像右腿（9589）、狼改为镜像右侧腿（9601）。画布与 UV 布局不变 ⇒ 不迁移，只在文档记录。
4. **GUI 渲染架构重构纯属内部**：新增 `gui/render/` 包（`GuiRenderer` + render state + 画中画渲染器），`GuiGraphics.blit` 改为提交 render state，`RenderType` 去掉 `TriState` 模糊参数、纹理过滤改由 `AbstractTexture.setUseMipmaps` 承担，`LayeredDraw` 被删除。所有 sprite ID 不变，RenderPipeline 只是内部枚举换名。
5. **快乐恶魂、干枯恶魂、harness 全是新增内容**（红线 12 不补齐）：新模型、新渲染器、新实体贴图 `entity/ghast/happy_ghast*.png`、新装备层、新方块与物品模型、新音效事件。
6. **当前实现：已实现 `sounds.json` 事件改名。** `IntermediatePackUpgrades` 的 `case 56` 调用 `ClassicSoundUpgrades.migrateEvents(workspace, 56)`，映射表 `core/src/main/resources/viarp/migrations/classic/format-56-sound-events.tsv` 只有 `block.sand.wind → block.dry_grass.ambient`；测试 `IntermediateFormat56UpgradeTest` 覆盖改名、目标键已存在、自定义命名空间与 OGG 不动。事件名目前只有 03.md 这一份证据，双端 JAR 复核尚未做。

## 1. 版本跃迁与文件分组

### 1.1 版本与格式节点

- `55` = 1.21.5-pre1 → 1.21.5（1.21.5 正式版仍属 55）；`56` = 25w15a（pack-version-changes.md:63、:181-182）。
- `pack.mcmeta` 的 `pack_format` 由 55 升到 56 由原版 `SharedConstants` 决定；补丁只含 client，所以只能看到 `ClientPackSource`/`DownloadedPackSource` 调用 API 改名的结果（patch:11721-11778），看不到数字本身。
- 这个节点跨过 1.21.5 之后到 25w15a 的全部快照（25w14a 的快乐恶魂等新内容也在其中），不是单纯 25w15a 一天的改动。

### 1.2 文件分组

| 分组 | 文件数 | 代表 |
| --- | --- | --- |
| `client/gui/**` | 150 | `GuiRenderer`、`GuiGraphics`、`Gui`、`Font`、`BakedGlyph`、contextualbar 渲染器、`pip/*`、`state/*` |
| `client/renderer/**` | 30 | `RenderType`、`RenderPipelines`、`RenderStateShard`、`AbstractTexture`、`item/*`（10）、`texture`（4）、`entity`（3） |
| `client/model/**` | 10 | `QuadrupedModel`、`PigModel`、`SheepModel`、`WolfModel`、`GhastModel`、`HappyGhastModel`、`HappyGhastHarnessModel`、`LayerDefinitions`、`ModelLayers`、`PartNames` |
| `client/multiplayer/**` | 6 | `ClientPacketListener`、`ServerData`、`ChatListener`、`BanReason`、`ReportEnvironment`、`ClientCommonPacketListenerImpl` |
| `client/data/models/**` | 6 | `BlockModelGenerators`、`ItemModelGenerators`、`EquipmentAssetProvider`、`ModelTemplates`、`TextureMapping`、`TextureSlot` |
| `client/resources/**` | 4 | `ClientPackSource`、`DownloadedPackSource`、`EquipmentClientInfo`、`RidingHappyGhastSoundInstance` |
| 其余 | 13 | `Camera`、`Minecraft`、`Options`、`KeyboardHandler`、`GameNarrator`、`NarratorStatus`、`GuiMessageTag`、`Main`、`FireflyParticle`、`LocalPlayer`、`IntegratedServer`、`ClientTelemetryManager`、`ClientWaypointManager` |

## 2. 变更分类与红线判定

### 2.1 旧包既有内容的定义变更（红线 13 的处理对象）

| 变更 | 证据 | 对资源包的影响 | 处置 |
| --- | --- | --- | --- |
| 声音事件 `block.sand.wind` → `block.dry_grass.ambient` | 03.md:523（补丁不含 `SoundEvents`，无法核对） | 覆盖 `sounds.json` 的包：旧键不再被请求，新事件回退原版 | 可迁移：`sounds.json` 里旧键改名；实现前需 JAR 复核 |
| 猪/羊/狼腿部镜像 | patch:9543、9589、9601、9564 | 渲染采样镜像；画布、UV、模型 JSON 不变 | 不迁移（贴图无法表达），文档记录 |
| firefly 粒子寿命 36/180 → 200/300 游戏刻 | patch:9856-9879、03.md:519 | 只是粒子存活更久；粒子定义与贴图不受影响 | 不迁移 |
| 云高从 `DimensionSpecialEffects` 移到 `dimension_type` | patch:9934-10005、10398 | 数据包字段，不属资源包 | 不迁移 |
| 字体 EFFECT/SHADOW 深度、纹理过滤 API、GUI 管线重构 | patch:556-908、10460-11173、11618-11685 | 渲染参数与内部 API，不读包 | 不迁移 |
| 版本/共享常量 API 改名 | patch:11721-11778、9783-9797 | 无资源语义 | 不迁移 |

### 2.2 新增内容（红线 12：不补齐）

- **快乐恶魂实体**：`HappyGhastModel`、`HappyGhastHarnessModel`、`HappyGhastRenderer`、`HappyGhastRenderState`、`ModelLayers` 新增 4 个层、`EntityRenderers` 注册、实体贴图 `entity/ghast/happy_ghast.png` / `happy_ghast_baby.png`（patch:11377-11378）、骑乘音效 `RidingHappyGhastSoundInstance`。
- **harness 装备**：`EquipmentClientInfo.HAPPY_GHAST_BODY("happy_ghast_body")`（patch:11735-11748）、`EquipmentAssetProvider` 生成 `<dye>_harness` 层（patch:436-457）、16 个 harness 物品 + 双层染色生成器（patch:457-502）。
- **干枯恶魂方块**：hydration 0-3 方块状态与模型（patch:389-436）、`ModelTemplates.DRIED_GHAST`、`TextureSlot.TENTACLES`、`TextureMapping.driedGhast`（patch:502-556）。
- locator bar 常量与刷怪蛋等原版新增资源。

旧包不会包含这些资源；作者若已自行提供，按原文件名照常生效，不需要也不应该由迁移补出来。

### 2.3 纯内部重构（无资源包语义）

- **GUI**：`LayeredDraw` 删除、`GuiLayer`/`GuiRenderer`/render state/画中画、`GuiGraphics` 的 pose→`Matrix2D` 与 blit→render state、`Font`/`BakedGlyph` 的文本提取。
- **纹理与管线**：`RenderType`/`RenderStateShard` 去 `TriState`、`AbstractTexture`/`ReloadableTexture`/`SkinTextureDownloader` 改用 mipmap 开关、`RenderPipelines` 的 GUI 管线增删。
- **物品模型渲染身份**：`ItemStackRenderState` 的 `animated` 与 `modelIdentityElements`（JSON Schema 不变）。
- **杂项**：`Camera` 改用 `Attributes.CAMERA_DISTANCE`、`Options`/`Minecraft`/`NarratorStatus`/`GameNarrator`/`Main` 的 API 与版本串改名、`KeyboardHandler` 调试反馈、`LocalPlayer`、`IntegratedServer`、`ChatListener`、`BanReason`、`ClientTelemetryManager`。

## 3. 子文档索引

| 文档 | 内容 |
| --- | --- |
| [entity-models-and-textures.md](entity-models-and-textures.md) | 四足腿镜像、快乐恶魂与干枯恶魂、ModelLayers/LayerDefinitions/PartNames、`TextureAtlasSprite.isAnimated` |
| [gui-render-refactor.md](gui-render-refactor.md) | `gui/render/` 新架构、`GuiGraphics`/`Gui`/`Font`/`BakedGlyph`、`RenderType` 与纹理过滤、画中画、contextualbar |
| [sounds-and-pack-metadata.md](sounds-and-pack-metadata.md) | `sounds.json` 键改名与迁移路径、包元数据 API、firefly、云高、waypoint、版本串与杂项 |

## 4. 迁移实现对比与结论

### 4.1 节点与现有实现

- `IntermediatePackUpgrades` 的 switch 现有 `case` 为 18、20-22、24、25、29、30、33-39、43-46、47-54、56、57、60。
- `PackFormatHistory` 认识 56 这个节点（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:21` 的格式列表含 56），55 的包会走到 56；`case 56` 只做 `sounds.json` 事件改名，没有文件映射。
- `IntermediateFormat56UpgradeTest` 覆盖：原版 `sounds.json` 的旧键改名且事件内容保留、目标键已存在时删旧保新、自定义命名空间自己的键不动但指向原版声音事件的引用随改名、OGG 文件原地不动、没有 `sounds.json` 时包不变。

### 4.2 可迁移项分析：`sounds.json` 事件改名

仓库里已有现成基础：`ClassicSoundUpgrades.migrateEvents(UpgradeWorkspace, int edge, Map<String, String> soundFiles)`（`core/src/main/java/top/syshub/viarp/convert/classic/ClassicSoundUpgrades.java:77-102`）：

- 遍历 `assets/*/sounds.json`，对 `minecraft` 命名空间的事件键按 `/viarp/migrations/classic/format-<edge>-sound-events.tsv` 改名；
- 目标键已存在时**删旧键**（作者已提前适配），否则把事件对象挂到新键；
- 可选同时改写 `sounds` 数组里指向原版命名空间的 OGG 路径；
- 用项目自带的 `Json` 读写，不引 gson。

格式 33 就是用它落地的（`IntermediatePackUpgrades.java:262-284` `migrateOminousSounds33`，配套 `format-33-sound-events.tsv`）。56 的实现同样：

```java
case 56:
    // 25w15a：block.sand.wind 事件改名为 block.dry_grass.ambient。
    ClassicSoundUpgrades.migrateEvents(workspace, 56);
    break;
```

外加 `core/src/main/resources/viarp/migrations/classic/format-56-sound-events.tsv`：

```tsv
block.sand.wind	block.dry_grass.ambient
```

注意事项：
- 这是**事件 ID**改名，不是 OGG 文件改名，所以不需要 `format-56-sound-files.tsv`，也不需要传 `soundFiles`。
- 自定义命名空间的 `sounds.json` 不参与（`migrateEvents` 只对 `minecraft` 的键改名），符合红线 13「其他自定义命名空间一般不用改」。
- 03.md 是 wiki 汇总而非 JAR 复核；`block.sand.wind` 确实消失、`block.dry_grass.ambient` 确实存在这一点仍需在双端 JAR 的 `sounds.json`/`SoundEvents` 核实。

### 4.3 结论

| 变更 | 能否迁移 | 当前实现 | 建议 |
| --- | --- | --- | --- |
| `sounds.json` 的 `block.sand.wind` → `block.dry_grass.ambient` | 可（只影响覆盖 `sounds.json` 的包） | 已实现：`case 56` + `format-56-sound-events.tsv` + `IntermediateFormat56UpgradeTest` | 待双端 JAR 复核事件名
| 猪/羊/狼腿镜像 | 不可（贴图无法表达） | 不处理 | 保持不处理，本文档即记录 |
| 快乐恶魂/干枯恶魂/harness | 不处理（红线 12） | 不处理 | 无 |
| GUI 渲染架构、纹理过滤、firefly、云高 | 不需要（无资源语义） | 不处理 | 无 |

## 5. 观察项

- **补丁范围**：本补丁只含 `net/minecraft/client/`，`SoundEvents`（`net/minecraft/sounds`）、`assets/` 与 shader JSON 都不在其中 ⇒ 声音改名只能依据 03.md，需 JAR 复核；GUI 重构是否伴随 shader 程序改名同样需 JAR 复核。
- **GUI 架构还会继续变**：本节点 150 个 GUI 文件被改，后续节点（57、58…）可能仍在同一重构中；每个节点只判断自己的变化（红线 14）。
- **用户可感知的变化**：快乐恶魂、干枯恶魂、harness 是新内容；旧包若覆盖了恶魂贴图 `entity/ghast/ghast.png`，快乐恶魂用的是新路径，不会误用旧图。
