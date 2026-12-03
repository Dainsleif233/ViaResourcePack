# Format 40 → 41 源码级变更分析（24w40a → 1.21.2-pre1）

本文档基于反混淆源码补丁 [refer/diff/40-41.patch](../../../refer/diff/40-41.patch)（**39 个客户端类文件**：全部为修改、无新增无删除，共 **1774** 行 diff、**114** 个 hunk、**+408 / −313**），结合 `24w40a` / `1.21.2-pre1` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对与逐类常量池精确 token 扫描，梳理资源包格式从 **Format 40**（`24w39a` ～ `24w40a`）跃迁至 **Format 41**（`1.21.2-pre1` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。改动全部落在 `net/minecraft/client/` 下：GUI 与配方书 20 个、渲染器 11 个、客户端杂项 4 个、多人游戏 3 个、粒子 1 个。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w40a"` → `"1.21.2-pre1"` 为锚点确认（[补丁 :1435-1436](../../../refer/diff/40-41.patch#L1435-L1436)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 40, data 56}` 与 `{resource 41, data 57}`（`world_version` `4072` → `4073`）。**Format 41 的首发版本就是 1.21.2-pre1**（[refer/pack-version-changes.txt:37](../../../refer/pack-version-changes.txt#L37)）。*

## 核心结论

1. **本边界对本模组是纯 pass-through 边界：资源包零语义变化。** `assets/` 全量差分只有 3 条——新增 `textures/gui/sprites/hud/air_empty.png`、**删除 0 条**、变更 2 条（`lang/en_us.json`、`models/item/pale_hanging_moss.json`），且两条变更都不改变任何资源定义结构（见 §1.2）。这直接决定了 `IntermediatePackUpgrades` 不应对 40 做任何文件操作。
2. **`textures/misc/pumpkinblur.png` 既没有删也没有改名。** 它只在 `Gui` 的常量里从「带 `textures/` 前缀、带 `.png` 后缀的完整路径」变成**裸 sprite id** `misc/pumpkinblur`，渲染时由 [补丁 :554](../../../refer/diff/40-41.patch#L554) 的 `withPath(s -> "textures/" + s + ".png")` 拼回**同一个资源路径**。实测 37 个客户端 JAR 里该 PNG 与 `.mcmeta` 一个都没少，旧包覆盖继续生效。
3. **护目镜（南瓜头模糊）从「物品 tag 硬编码」改成「Equippable 数据驱动」**（[补丁 :541-559](../../../refer/diff/40-41.patch#L541-L559)）：旧逻辑读 `getArmor(3)` + `ItemTags.GAZE_DISGUISE_EQUIPMENT` 后直接画 `PUMPKIN_BLUR_LOCATION`；新逻辑遍历 `EquipmentSlot.values()`，取 `DataComponents.EQUIPPABLE`，`equippable.cameraOverlay()` 存在就按 `textures/<id>.png` 画。**但 `camera_overlay` 没有任何资源包侧定义文件**——它写在代码注册的 `Equippable` 记录里（`1.21.2-pre1` 的 `dft.class` 字段串 `slot;equipSound;model;cameraOverlay;allowedEntities;dispensable;swappable;damageOnHurt`，JSON 名 `camera_overlay`），资源包里既没有旧文件可迁、也没有新文件可写。
4. **`hud/air_empty.png` 是纯新增内容，按红线 12 不补齐。** 旧空气气泡循环内联在 `Gui` 里只用了 `hud/air` 与 `hud/air_bursting`；新代码把循环抽成 `renderAirBubbles`（[补丁 :589-638](../../../refer/diff/40-41.patch#L589-L638)）并新增「空气耗尽后的空泡」态。旧包既不会、也不该提供该贴图，由原版默认资源兜底。
5. **`hud/air_bursting` 的 sprite id 一个字都没改**，只是 Java 常量名从 `AIR_BURSTING_SPRITE` 改成 `AIR_POPPING_SPRITE`（[补丁 :503-504](../../../refer/diff/40-41.patch#L503-L504)）。作者若覆盖 `hud/air_bursting.png` 不受影响——这是本边界最容易误判为「改名」的陷阱。
6. **其余约 34 个文件不触碰任何 `assets/` 路径。** 6 个实体装备层的 `RenderType` 参数被收敛为硬编码 `armorCutoutNoCull`（[补丁 :1626](../../../refer/diff/40-41.patch#L1626)、[:1641](../../../refer/diff/40-41.patch#L1641)、[:1691](../../../refer/diff/40-41.patch#L1691)、[:1733](../../../refer/diff/40-41.patch#L1733)）、`CompiledShaderProgram`/`PostPass` 的 uniform 取值改为 `setFromConfig`（[补丁 :1480](../../../refer/diff/40-41.patch#L1480)、[:1537](../../../refer/diff/40-41.patch#L1537)、[:1567](../../../refer/diff/40-41.patch#L1567)、[:1593](../../../refer/diff/40-41.patch#L1593)），都是纯 Java 内部重构；**`shaders/**` 在本边界的资产差分里 0 条变化**，可作为「uniform 解析重构没有改变 JSON 契约」的实测证据。

---

## 1. 版本与格式跃迁事实（39 个文件全览）

按职责把 [refer/diff/40-41.patch](../../../refer/diff/40-41.patch) 的 **39** 个文件划分为互斥的 **8 组**（`1 + 8 + 2 + 1 + 15 + 3 + 8 + 1 = 39`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| HUD 与相机叠加 | 1 | `client/gui/Gui.java`：气泡 sprite 常量、护目镜分支、`renderAirBubbles` 抽取 | **唯一**资产消费变更，但路径不变 |
| 实体装备渲染层 | 8 | `renderer/entity/layers/{EquipmentLayerRenderer,HorseArmorLayer,HumanoidArmorLayer,LlamaDecorLayer,WingsLayer,WolfArmorLayer}`、`renderer/RenderType.java`、`renderer/GameRenderer.java`：`Function<ResourceLocation,RenderType>` 参数删除、统一 `armorCutoutNoCull` | 无（渲染层固化，贴图路径不变） |
| 着色器 uniform 解析 | 2 | `renderer/CompiledShaderProgram.java`、`renderer/PostPass.java`：`parseUniformNode` 不再手工展开 `values`，改 `uniform.setFromConfig` + 新增 `restoreDefaultUniforms` | 无（`shaders/**` 本边界 0 变更） |
| 物品属性注册 | 1 | `renderer/item/ItemProperties.java`：`Items.BUNDLE` 单条注册改为遍历 `BundleItem.getAllBundleItemColors()` | 无（新内容 16 色 bundle 的判定） |
| 配方书 GUI | 15 | `gui/screens/recipebook/**` 10 个 + `{BlastFurnace,Furnace,Smoker,Stonecutter}Screen` + `ClientRecipeBook` + `toasts/RecipeToast` | 无（布局/搜索树重构） |
| 字体内核 | 3 | `gui/Font.java`、`gui/font/glyphs/{BakedGlyph,EmptyGlyph}` | 无（字形度量，不读资源文件） |
| 客户端杂项 | 8 | `Minecraft`、`MouseHandler`、`KeyboardHandler`、`gui/screens/Screen`（`wrapScreenError` → `fillCrashDetails`）、`WorldOpenFlows`、`ClientPacketListener`、`SessionSearchTrees`、`particle/DustParticle` | 无（崩溃报告与输入重排） |
| 版本锚点 | 1 | `multiplayer/chat/report/ReportEnvironment.java` | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 24w40a（format 40） | 1.21.2-pre1（format 41） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `de5a7e4450b63ffa0a488f8e86f368f26e69aaeb` | `d34d3e0fd086462f47c3312e7ba68c78a4fe325e` |
| 客户端 JAR 大小 | 27813689 B | 27830824 B |
| `version.json` 的 `pack_version` | `resource 40` / `data 56`（`world_version` 4072） | `resource 41` / `data 57`（`world_version` 4073） |
| JAR 内 `assets/` 条目数 | 8687 | 8688 |
| `assets/` 新增 / 删除 / 变更 | — | **1 / 0 / 2** |

> 关键：本边界**没有删除任何一条资产**。「pack_format 升一级却什么都没删」是这套差分方法最容易漏判的形态——它意味着旧包的任何覆盖都还落在有效路径上。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 1 | `textures/gui/sprites/hud/air_empty.png` | 空气耗尽态的空泡 sprite，纯新增（红线 12 不补） |
| 删除 0 | — | 本边界无任何资产被移除 |
| 变更 2 | `lang/en_us.json`、`models/item/pale_hanging_moss.json` | 前者为原版文案；后者把 `layer0` 从 `block/pale_hanging_moss_tip` 改为 `block/pale_hanging_moss`，而**两张贴图在两版 JAR 里都存在**（实测 `24w40a` / `1.21.2-pre1` / `1.21.3` / `24w44a` 均为 `True`），属原版自己的模型微调，不是路径迁移 |

---

## 2. 变更分类与红线 12 判定

### 2.1 A 类（跨命名空间解析结构变更）：无

本边界不存在需要扫描「任意命名空间」才能判定的结构变更。唯一与 `assets/` 相关的两条代码改动（护目镜路径拼接、气泡 sprite 常量）都写死在 `ResourceLocation.withDefaultNamespace(...)` 上。

### 2.2 B 类（原版内容失去消费者）：无

| 候选 | 24w40a 消费者 | 1.21.2-pre1 消费者 | 判定 |
| :--- | :--- | :--- | :--- |
| `textures/misc/pumpkinblur.png` | `Gui.PUMPKIN_BLUR_LOCATION`（`fnk.class`） | `cxs.class` 常量 `misc/pumpkinblur` + `Gui` 运行时拼回 `textures/misc/pumpkinblur.png` | **仍然被消费**，不可删 |
| `textures/gui/sprites/hud/air.png` | `Gui.AIR_SPRITE` | `Gui.AIR_SPRITE`（未改） | 仍然被消费 |
| `textures/gui/sprites/hud/air_bursting.png` | `Gui.AIR_BURSTING_SPRITE` | `Gui.AIR_POPPING_SPRITE`（**同一字符串** `hud/air_bursting`） | 仍然被消费 |

**判定：本边界没有「无法消费」的旧资产。** 三个曾被怀疑的候选逐一实测：`pumpkinblur.png` 及其 `.mcmeta` 在 `24w40a`、`1.21.2-pre1`、`1.21.2-pre3`、`1.21.3`、`24w44a`、`24w46a`、`25w21a` **全部存在**；`hud/air_bursting` 的字符串在补丁里是「删一行加一行、内容相同」。

### 2.3 C 类（能加载但静默失效）：无

`gaze_disguise_equipment` 物品 tag 在 4 个实测版本里都还在（值仍为 `["minecraft:carved_pumpkin"]`），只是 `Gui` 不再读它。它是**数据包侧**的 tag，与资源包无关，且未失效。

### 2.4 零影响（其余 38 个文件 + 3 条资产）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 装备层 `RenderType` 参数删除、统一 `armorCutoutNoCull` | 6 个 `layers/*` + `RenderType` + `GameRenderer` | 渲染通道由引擎决定，`textures/entity/equipment/**` 路径与 `.png` 采样不变 |
| `parseUniformNode` 改 `setFromConfig`、新增 `restoreDefaultUniforms` | `CompiledShaderProgram`、`PostPass` | `shaders/**` 在本边界资产差分里 **0 条变更** ⇒ JSON `uniforms` 契约未变 |
| 16 色 bundle 注册 | `ItemProperties` | 新内容；`items/bundle` 的 `filled` 谓词对旧包无影响 |
| 配方书 15 个文件 | `recipebook/**` | 布局与搜索树，不读写 `assets/` |
| 字体 3 个文件 | `Font`、`BakedGlyph`、`EmptyGlyph` | 字形度量与 atlas 页选择，字体 provider JSON 未变 |
| `wrapScreenError` → `fillCrashDetails` | `Screen` + `Minecraft` | 崩溃报告分类 |
| `pale_hanging_moss.json` layer0 换图 | `models/item/pale_hanging_moss.json` | 原版模型自身微调；两张贴图都存在，作者覆盖该模型仍合法 |
| `lang/en_us.json` | 原版文案 | 新增/改动键属原版内容 |

---

## 3. 子文档索引

本边界没有需要单独展开的子主题，全部内容收在本文件的 §1 与 §2：变更面只有一处资源包可见语义，其余文件为引擎重构或新内容，逐条判定已在 §2 的表格里给出。

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `pumpkinblur` 从完整路径改裸 id | 否（拼回同一路径） | — | **零影响 / pass-through 即完整** |
| 护目镜改 `Equippable.cameraOverlay` 驱动 | 否（`camera_overlay` 在代码组件里，资源包无对应文件） | — | **零影响 / pass-through 即完整** |
| `hud/air_empty.png` 新增 | 否（红线 12） | — | **零影响 / pass-through 即完整** |
| 气泡渲染抽取 `renderAirBubbles` | 否（sprite id 未变） | — | **零影响 / pass-through 即完整** |
| 装备层 `RenderType` 固化 | 否（纯渲染层） | — | **零影响 / pass-through 即完整** |
| uniform 解析改 `setFromConfig` | 否（`shaders/**` 0 变更） | — | **零影响 / pass-through 即完整** |
| 其余约 34 文件 / 3 条资产 | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60) 的 `apply` 在 [:64](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64) 起 `switch (entered.major())`，case 列表里**没有 40**，落到 [:167](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L167) 的 `default`（「其余发布节点未确认本类能安全执行的迁移」）。节点 `40` 本身在 [PackFormatHistory.FORMATS](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 里已登记，属可达节点。

### 4.1 为什么 `case 40` 应当保持为空（而不是「暂未实现」）

本边界的成本收益是明确的：**唯一可能的动作是删除 `textures/misc/pumpkinblur.png`，而这个动作是错的。** 新版仍在读同一路径（[补丁 :554](../../../refer/diff/40-41.patch#L554) 的 `withPath` 拼接结果就是 `textures/misc/pumpkinblur.png`），删掉只会让作者的南瓜头模糊失效、且由原版默认贴图静默顶替——正是「无法消费即删」条款**不**适用的情形（有消费者、路径未变）。

同理，若为「完整性」在 40 节点加一条「警告 `textures/misc/pumpkinblur.png` 已迁移」的提示，会误导作者去改一个不需要改的文件。**因此 40 节点的正确实现就是没有实现**，`docs/research/migration-gaps.md` 也不应为它登记缺口项。

---

## 5. 观察项

1. **「常量改名」不等于「资源改名」，必须逐字比对字符串。** `AIR_BURSTING_SPRITE` → `AIR_POPPING_SPRITE` 是补丁里唯一看起来像 sprite 重命名的地方，实际字符串 `"hud/air_bursting"` 两侧完全相同。只看标识符 diff 会写出一个不存在的迁移规则。
2. **「完整路径常量消失」也不等于「资源被删」。** `PUMPKIN_BLUR_LOCATION` 的删除是重构的信号，不是资源退役的信号；判据必须是「新版最终拼出的路径集合里还有没有它」，而 `withPath(s -> "textures/" + s + ".png")` 的拼接结果必须手工算。
3. **常量池扫描要按「承载类」而不是「字符串是否存在」来判。** 1.21.2-pre1 里 `misc/pumpkinblur` 出现在 `cxs.class`（`Items` 的 Equippable 注册表），真正的渲染仍在 `Gui`（`fnp.class`）。若只 grep 到字符串就断定「Gui 改了」，会把消费方钉错。
4. **「资产新增 1 条」本身就是结论。** 本边界的 `reml = 0` 是零迁移判定的**直接证据**，比逐个类读代码更快也更可靠；建议所有边界先看 `reml`，再决定是否深挖。
5. **快照内部也会升格式号。** 1.21.2-pre1→pre2 仍是 pack 41（`+1 shaders/core/rendertype_armor_translucent.json`、`~2`），1.21.2-pre2→pre3 才升到 42。若按「首发快照 = 边界终点」的直觉写，会把 pre2 的 `generated.json` 改动错记到 41→42 里（详见 [format-41-to-42](../format-41-to-42/README.md) §1.3）。
