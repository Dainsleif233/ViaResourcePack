# Format 40 → 41 源码级变更分析（24w40a → 1.21.2-pre1）

> 依据：[refer/diff/40-41.patch](../../../refer/diff/40-41.patch)（39 文件、114 hunk、`+408/−313`，全部位于 `net/minecraft/client/**`）。
> 版本锚点：`ReportEnvironment.java` 补丁 :1431-1436，`"24w40a"` → `"1.21.2-pre1"`。
> 快照比对：24w40a 客户端 JAR sha1 `de5a7e4450b63ffa0a488f8e86f368f26e69aaeb`（27,813,689 B，`pack_version` resource 40 / data 56，world 4072）→ 1.21.2-pre1 `d34d3e0fd086462f47c3312e7ba68c78a4fe325e`（27,830,824 B，resource 41 / data 57，world 4073）。

## 核心结论

1. **本边界几乎没有资源语义变化**：JAR 内 `assets/` 从 8687 条到 8688 条，只新增 1 张 GUI 精灵，没有删除、没有改名；内容变更只有 2 个文件（`lang/en_us.json` 与 `models/item/pale_hanging_moss.json`）。
2. **语言文件是纯增量**：`en_us.json` 6967 → 6969 键（新增 2、删除 0、改值 0），`deprecated.json` 的 `removed`/`renamed` 长度都没变 ⇒ 旧包的语言覆写不需要迁移。
3. **唯一新增贴图是 `textures/gui/sprites/hud/air_empty.png`**：HUD 空气泡重做引入的新精灵，属新内容，红线 12 不补齐。
4. **39 个 Java 文件都是引擎重构**：字体渲染改为先收集 `GlyphInstance` 再统一 flush、配方书改用 `RecipeDisplay` / `ContextMap`、装备渲染把 `RenderType` 参数收敛到 `EquipmentLayerRenderer` 内部、着色器 uniform 增加配置缓存并在后处理结束后恢复默认值、崩溃报告改为 `Screen.fillCrashDetails`、输入处理与内存回收重排。
5. **唯一与资源路径相关的改动是南瓜模糊遮罩**：硬编码常量 `PUMPKIN_BLUR_LOCATION` 被删除，改从 `equippable.cameraOverlay()` 取路径并拼 `"textures/" + path + ".png"`；原版 `Items.CARVED_PUMPKIN` 的值是 `misc/pumpkinblur`，解析结果仍是 `textures/misc/pumpkinblur.png` ⇒ 旧包覆写继续生效。
6. **项目对 41 是 pass-through，且这就是完整实现**：`PackFormatHistory.FORMATS` 含 41，`IntermediatePackUpgrades` 的 switch 没有 `case 41`，落 `default: break`；本边界没有「删」「挪」「改到不可迁移」的对象。

## 1. 版本跃迁与文件分组

24w40a → 1.21.2-pre1，资源包格式 40 → 41，world_version 4072 → 4073。补丁覆盖 39 个文件，全部在 `net/minecraft/client/**`，按主题互斥分组：

| 组 | 文件数 | 内容 |
|---|---|---|
| A 版本锚点 | 1 | `ReportEnvironment` |
| B HUD / 字体 / 屏幕与输入 | 9 | `Gui`、`Font`、`BakedGlyph`、`EmptyGlyph`、`Screen`、`MouseHandler`、`KeyboardHandler`、`Minecraft`、`WorldOpenFlows` |
| C 配方书与容器界面 | 17 | `ClientRecipeBook`、`SearchRecipeBookCategory`、`RecipeBookComponent`、`OverlayRecipeComponent`、`CraftingRecipeBookComponent`、`FurnaceRecipeBookComponent`、`GhostSlots`、`RecipeBookPage`、`RecipeToast`、`RecipeButton`、`RecipeBookTabButton`、`SessionSearchTrees`、`ClientPacketListener`、`StonecutterScreen`、`FurnaceScreen`、`BlastFurnaceScreen`、`SmokerScreen` |
| D 着色器与渲染 | 4 | `PostPass`、`CompiledShaderProgram`、`GameRenderer`、`RenderType` |
| E 装备层渲染 | 6 | `EquipmentLayerRenderer`、`HumanoidArmorLayer`、`HorseArmorLayer`、`LlamaDecorLayer`、`WolfArmorLayer`、`WingsLayer` |
| F 物品与粒子 | 2 | `ItemProperties`、`DustParticle` |

分组互斥，合计 1 + 9 + 17 + 4 + 6 + 2 = 39。

### 1.1 快照与资产差分

| 项 | 24w40a | 1.21.2-pre1 |
|---|---|---|
| `pack_version` | resource 40 / data 56 | resource 41 / data 57 |
| `world_version` | 4072 | 4073 |
| `assets/` 条目 | 8687 | 8688 |

资产差分：**新增 1、删除 0、内容变更 2**。

| 动作 | 路径 |
|---|---|
| 新增 | `assets/minecraft/textures/gui/sprites/hud/air_empty.png` |
| 变更 | `assets/minecraft/lang/en_us.json` |
| 变更 | `assets/minecraft/models/item/pale_hanging_moss.json` |

`shaders/`、`atlases/`、`font/`、`particles/`、`blockstates/` 在两版之间零增删改。

## 2. 变更分类与处置判定（红线 12–14）

### 2.1 增：新内容，不迁移

| 新增 | 说明 |
|---|---|
| `textures/gui/sprites/hud/air_empty.png` | HUD 空气泡重做后「空泡」状态使用的精灵（`Gui.AIR_EMPTY_SPRITE`） |
| `gamerule.disablePlayerMovementCheck` | 新游戏规则名称 |
| `subtitles.ui.hud.bubble_pop` | 气泡破裂字幕 |

按红线 12/13「增：不处理，必要时用默认值」，项目不创建这些文件与键，交由原版默认资源兜底。

### 2.2 改：语言文件纯增量

`en_us.json` 6967 → 6969 键：新增 2 个键、删除 0、改值 0；`deprecated.json` 的 `removed` 232 条、`renamed` 34 条都与上一版完全相同。**没有任何键被改名或移除**，旧包的语言覆写仍然命中同一个键，无需迁移。

### 2.3 改：`pale_hanging_moss` 物品模型

| 版本 | `models/item/pale_hanging_moss.json` 的 `layer0` |
|---|---|
| 24w40a | `minecraft:block/pale_hanging_moss_tip` |
| 1.21.2-pre1 | `minecraft:block/pale_hanging_moss` |

这只是一份原版模型文件的内容改写：`textures/block/pale_hanging_moss_tip.png` 在两个版本中都存在，并且仍被 `models/block/pale_hanging_moss_tip.json` 与 `blockstates/pale_hanging_moss.json` 引用，**没有失去消费者**。旧包若覆写了这份物品模型，覆写照常生效；若只覆写 tip 贴图，物品栏图标不再显示它但方块仍会用到，也不构成死文件。判定：不改。

### 2.4 改：南瓜模糊遮罩改为数据驱动（路径未变）

`Gui.java` 删除了 `PUMPKIN_BLUR_LOCATION = "textures/misc/pumpkinblur.png"` 常量，改为遍历 `EquipmentSlot.values()`：

```java
Equippable equippable = (Equippable)itemStack.get(DataComponents.EQUIPPABLE);
if (equippable != null && equippable.slot() == equipmentSlot && equippable.cameraOverlay().isPresent()) {
   this.renderTextureOverlay(guiGraphics, ((ResourceLocation)equippable.cameraOverlay().get()).withPath(string -> "textures/" + string + ".png"), 1.0F);
}
```

原版 `Items.CARVED_PUMPKIN`（26.4 源码 `src/net/minecraft/world/item/Items.java:520`）把 `camera_overlay` 设为 `misc/pumpkinblur`，拼接后仍是 `textures/misc/pumpkinblur.png`；该贴图（含 `.mcmeta`）在 1.21.2-pre1 中仍存在且内容未变。**旧包覆写继续生效，无需迁移。** 附带语义变化：旧逻辑只检查头盔槽的 `ItemTags.GAZE_DISGUISE_EQUIPMENT`，新逻辑对每个装备槽分别渲染，多个 `camera_overlay` 可以叠加。

### 2.5 引擎内部重构（零资源语义）

| 文件 | 变化 |
|---|---|
| `Font` / `BakedGlyph` / `EmptyGlyph` | `StringRenderOutput` 先收集 `GlyphInstance`（record：x、y、color、glyph、style、boldOffset），`finish(float)` 时统一取 buffer 并 flush；`Effect` 变 record；`renderChar` 移到 `BakedGlyph` |
| `Screen` / `MouseHandler` / `KeyboardHandler` / `Minecraft` | 静态 `Screen.wrapScreenError` 删除，改为实例方法 `fillCrashDetails(CrashReport)`，各输入入口内联 try/catch 并补齐 Key/Mouse 细节；`charTyped` 改按代理对拆分 |
| `Minecraft` / `WorldOpenFlows` | `MemoryReserve.release()` 提前，删除 `System.gc()`；`fillReport` 包 try/catch |
| `ClientRecipeBook` / `ClientPacketListener` / `SessionSearchTrees` | `BasicRecipeBookCategory` → `RecipeBookCategory` / `ExtendedRecipeBookCategory`；新增 `clear()` 供 `replace` 标志使用；`ResolutionContext` → `ContextMap` / `SlotDisplayContext` |
| 配方书与容器界面（17 个文件） | 配方书界面改用 `RecipeBookCategories` 常量与 `RecipeDisplay`；`StonecutterScreen` 用 `ContextMap`；熔炉/高炉/烟熏炉的 `TABS` 常量同步 |
| `ItemProperties` | `filled` 谓词从只注册 `Items.BUNDLE` 改为遍历 `BundleItem.getAllBundleItemColors()`；**谓词键名 `filled` 不变** |
| `DustParticle` | `getColor()` 现在返回 `Vector3f`（字段访问不变） |
| `Gui` | 空气泡逻辑抽成 `renderAirBubbles` / `getAirBubbleYLine` / `getCurrentAirSupplyBubble` / `getEmptyBubbleDelayDuration` / `playAirBubblePoppedSound`；`AIR_BURSTING_SPRITE` 改名 `AIR_POPPING_SPRITE`（**值仍是 `hud/air_bursting`**） |

### 2.6 着色器与渲染

| 文件 | 变化 |
|---|---|
| `CompiledShaderProgram` | 新增 `uniformConfigs` 缓存与 `getUniformConfig(String)`；`parseUniformNode` 不再手工展开 `values`，改调 `Uniform.setFromConfig` |
| `PostPass` | 删除 `storeUniform`，改用 `setFromConfig`；每个 pass 结束后调用新增的 `restoreDefaultUniforms()`，把被 pass 覆盖且与 shader 配置不同的 uniform 恢复为配置值 |
| `GameRenderer` | 正交投影 near/far `1000..21000` 时平移从 `-11000` 改 `-10000`，GUI pose 再 `translate(0,0,-1000)` |
| `RenderType` | `armorEntityGlint` 去掉 `ITEM_ENTITY_TARGET` 输出状态 |

**`shaders/**` 目录零增删改**：uniform 定义的 JSON 字段（`name`/`type`/`count`/`values`）没有变化，上述改动只影响运行期取值与来源。

### 2.7 删 / 挪：无

本边界没有任何资源被删除或改名，也没有「目标处已有文件」的挪动场景。按红线 13 无事可做。

## 3. 子文档索引

| 文档 | 覆盖 |
|---|---|
| [gui-hud-font-and-input.md](gui-hud-font-and-input.md) | `Gui` 空气泡与南瓜遮罩、字体批处理、崩溃报告 API、输入处理、内存回收 |
| [shader-render-and-equipment.md](shader-render-and-equipment.md) | 着色器 uniform 配置、后处理默认值恢复、投影深度、装备层渲染、物品谓词、粒子 |
| [recipe-book-and-screens.md](recipe-book-and-screens.md) | 配方书数据模型、搜索树、容器界面与配方书组件 |

## 4. 迁移实现对比

| 变更 | 类别 | 判定 | 项目实现 |
|---|---|---|---|
| `hud/air_empty.png` 新精灵 | 增 | 不迁移（红线 12） | pass-through |
| 2 个新语言键 | 增 | 不迁移 | pass-through |
| `en_us.json` 键集变化 | 改 | 纯增量、无改名 ⇒ 无需迁移 | pass-through |
| `models/item/pale_hanging_moss.json` | 改 | tip 贴图仍有方块消费者 ⇒ 无需迁移 | pass-through |
| 南瓜模糊改 `camera_overlay` | 改 | 解析路径不变 ⇒ 无需迁移 | pass-through |
| 着色器 uniform 配置缓存 / 后处理默认值恢复 | 引擎内部 | JSON 字段不变 | pass-through |
| 字体批处理 | 引擎内部 | `font/*.json` 不变 | pass-through |
| 配方书 `RecipeDisplay` / `ContextMap` | 引擎内部 | 无资源定义变化 | pass-through |
| 装备层 `RenderType` 收敛 | 引擎内部 | 无资源定义变化 | pass-through |
| 删除 / 改名资源 | 无 | 无需处置 | pass-through |

### 4.1 结论：pass-through 即完整实现

`PackFormatHistory`（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java`）的 `FORMATS` 已含 41；`IntermediatePackUpgrades`（`core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java`）的 switch 没有 `case 41`，落到 `default: break`。

本边界没有「删」（零删除）、没有「挪」（零改名）、也没有「改到不可迁移」的对象：唯一的内容变更（语言键增量、物品模型 layer0）都不需要旧包做任何动作。因此不实现 case 41 就是完整实现，`docs/research/migration-gaps.md` 也不新增 41 行。

## 5. 观察项

1. **边界性质**：41 的首发版本是预发布 `1.21.2-pre1`，不是快照；24w40a 的 resource 版本是 40。
2. **补丁里带 `/` 的字符串字面量共 5 处**：`hud/air_bursting`（常量更名，值不变）、新 `hud/air_empty`、被删除的 `textures/misc/pumpkinblur.png` 常量、以及动态拼接 `"textures/" + cameraOverlay + ".png"`。**没有任何既有资源路径被改写。**
3. **装备渲染的 RenderType 统一**：`EquipmentLayerRenderer` 内部固定使用 `RenderType.armorCutoutNoCull`，马/羊驼/狼装备原来传的是 `entityCutoutNoCull`。这是渲染行为变化，不改变资源定义或路径。
4. **`hud/air_bursting` 仍然存在**：常量改名 `AIR_BURSTING_SPRITE` → `AIR_POPPING_SPRITE` 不影响贴图路径，旧包覆写继续生效。
5. **复核方式**：`git apply --numstat refer/diff/40-41.patch` 核对文件数与增减行；用 `unzip -l` 对比两个客户端 JAR 的 `assets/` 条目即可复现「+1/−0/2 变更」。
