# Format 65.1 → 65.2 源码级变更分析（25w32a → 25w33a）

> 依据 `refer/diff/65.1-65.2.patch`（3197 行、71 文件：62 个修改 + 9 个新增、198 hunk、+1066/−393，全部位于 `net/minecraft/client/`；本补丁只收 Java 类，资产变化另用两个客户端 JAR 逐条比对）。
> 版本锚点：本补丁不含 `ReportEnvironment` 的版本串；格式与版本的对应见 [modern-pack-formats.md](../../research/modern-pack-formats.md)（65.1 = 25w32a、65.2 = 25w33a），并由两端 `version.json` 证实：25w32a `{resource 65.1, data 83.0}`（world 4536、protocol 1073742085、`build_time` 2025-08-05T12:18:21Z）→ 25w33a `{resource 65.2, data 83.1}`（world 4538、protocol 1073742086、`build_time` 2025-08-12T11:42:22Z）。
> 快照：`C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/c_25w32a.jar`（sha1 `b651f5d4749fa3439a7766d1615472ec9c1f2a06`、30,145,039 B）与同目录 `c_25w33a.jar`（sha1 `7ea8455dd98248a23868bde948d9aeddd0d6f7fa`、30,183,099 B），两者与官方 version manifest 一致。
> 资产比对：`assets/` 10159 → 10160 条目：新增 1 / 删除 0 / 变更 41（逐文件 sha1）。

## 核心结论

1. **唯一需要迁移的素材接口是 lightmap 着色器的 uniform 契约**：`LightTexture` 的 uniform 写入删掉一个 `int`、末尾增加一个 `vec3`，`shaders/core/lightmap.fsh` 同步删掉 `int UseBrightLightmap`、在 `vec3 SkyLightColor` 之后加 `vec3 AmbientColor`，并把两处 `UseBrightLightmap` 分支折进常规路径。旧包覆写的 `lightmap.fsh` 从第 4 个标量起整体错位，必须迁移。详见 [lightmap-and-shaders.md](lightmap-and-shaders.md)。
2. **新增 `on_shelf` 物品展示上下文**：`ItemDisplayContext.ON_SHELF`、`ItemTransforms.fixedFromBottom`、`ResolvedModel` 的 `findTopTransform(ON_SHELF)`；书架渲染由 `FIXED` 改为 `ON_SHELF`，并新增 `ALIGN_ITEMS_TO_BOTTOM` 与包围盒对齐。原版 11 个模型补了 `display.on_shelf`、2 个 `items/*.json` 的展示上下文选择列表加入 `on_shelf`。属「增」，不补齐；但书架不再读 `display.fixed`。详见 [item-display-and-shelf.md](item-display-and-shelf.md)。
3. **末地闪光改用新纹理** `textures/environment/end_flash.png`（新增 1341 B），由 `EndFlashState` 驱动、`LightTexture` 传入 `AmbientColor`：属「增」，旧包不可能已有该文件，不迁移。详见 [waypoint-style-and-end-flash.md](waypoint-style-and-end-flash.md)。
4. **41 个变更资产里只有 4 张铜灯笼是真正的美术更新**：25 张纹理的画布尺寸全部不变；其余 21 张（15 张狼、橡木书架、定位条背景、音符图标、两个刷怪蛋、铜火焰粒子）解码后逐像素相同，只是调色板、位深或压缩重编码。
5. **语言文件只增键**（7515 → 7522，+7），全部是新特性文案（`block.minecraft.copper_wall_torch` 补名、命令确认两条、聊天草稿两条、`subtitles.weather.end_flash`），属「增」。
6. **`WaypointStyle` 校验收紧、精灵插值语义变化**：JSON schema 未变，但空 `sprites` 与非正 `near_distance` 现在被拒，多图标样式的显示精灵与旧版不同；属代码侧行为，无法迁移，只记录。
7. **当前实现完全没有 65.2 分支**：`ModernPackUpgrades.apply` 只处理 `65.0`（`PostEffect65Upgrades`），65.2 的 lightmap 契约变化未处理 → 不完善。完善方案见 §5。

## 1. 版本跃迁与文件分组

65.1 对应 25w32a（2025-08-05），65.2 对应 25w33a（2025-08-12），同属 65 major（`pack_version.resource_minor` 由 1 变 2）。补丁只覆盖 `net/minecraft/client/`。

71 个文件：62 个修改 + 9 个新增。以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| GUI | 33 | `gui/**`：`ChatScreen`、`ChatComponent`、`MultiLineLabel`/`MultiLineTextWidget`、`EditBox`、`GuiGraphics`、各界面与 2 个包级 `package-info` |
| 渲染器 | 17 | `renderer/**`：`SubmitNodeStorage`、`ShelfRenderer`、`EndFlashState`（新增）、`SkyRenderer`、`LevelRenderer`、`GameRenderer`、`LightTexture`、`EntityModelFeatureRenderer` 等 |
| 多人 | 8 | `multiplayer/**`：`ClientPacketListener`、`ClientCommonPacketListenerImpl`、`ClientExplosionTracker`（新增）、`CommonListenerCookie`、`TransferState` 等 |
| 根 | 3 | `Minecraft`、`Options`、`KeyboardHandler` |
| 资源 | 3 | `resources/**`：`WaypointStyle`、`sounds/DirectionalSoundInstance`（新增）、`model/ResolvedModel` |
| 数据生成 | 2 | `data/models/{BlockModelGenerators,ItemModelGenerators}` |
| 模型 | 1 | `model/CopperGolemModel` |
| 玩家 | 1 | `player/LocalPlayer` |
| 声音 | 1 | `sounds/SoundEngineExecutor` |
| 其他 | 2 | `color/package-info`、`waypoints/package-info`（均新增） |
| **合计** | **71** | |

按改动量排序：`ChatScreen`（+82/−31）、`ChatComponent`（+68）、`ClientPacketListener`（+65/−39）、`EndFlashState`（+59，新增）、`ClientExplosionTracker`（+58，新增）、`LocatorBarRenderer`（+48/−40）、`BlockDecorationLayer`（+45，新增）、`ClientLevel`（+39）、`DirectionalSoundInstance`（+34，新增）、`MultiLineLabel`（+32/−79）。

### 1.1 快照与资产差分

两个 JAR 的 `assets/` 逐条目 sha1 比对（全命名空间，10159 → 10160）：

- **新增 1**：`textures/environment/end_flash.png`（1341 B）。
- **删除 0**。
- **变更 41**：
  - 着色器 2：`shaders/core/lightmap.fsh`（2217 → 2016 B）、`shaders/post/transparency.fsh`（2167 → 2176 B）。
  - 模型 11：`models/block/{block,custom_fence_inventory,fence_inventory,template_anvil,template_shelf_inventory,wall_inventory}.json`、`models/item/{dragon_head,shield,template_bed,template_copper_golem_statue,template_skull}.json`（全部只新增 `display.on_shelf` 一段）。
  - 物品定义 2：`items/{spyglass,trident}.json`（展示上下文选择列表加入 `on_shelf`）。
  - 语言 1：`lang/en_us.json`。
  - 纹理 25：狼 15、铜灯笼 4、`block/oak_shelf.png`、`gui/sprites/hud/locator_bar_background.png`、`gui/sprites/icon/music_notes.png`、`item/{blaze_spawn_egg,copper_golem_spawn_egg}.png`、`particle/copper_fire_flame.png`。

25 张纹理的画布尺寸全部不变；解码成 RGBA 后只有 4 张铜灯笼（16×48，各约 610 个像素）有可见变化，其余 21 张逐像素相同（忽略全透明像素的 RGB），只是调色板、位深或压缩重编码。

## 2. 变更分类与红线 12–14 判定

### 2.1 A 类「改」：lightmap uniform 契约（需迁移）

- 65.1：`LightmapInfo` 为 8 个标量 + `vec3 SkyLightColor`（std140 共 48 B），第 4 个字段是 `int UseBrightLightmap`；着色器用它选择「亮光照」分支并跳过末尾的黑暗 clamp。
- 65.2：删掉该 `int`，末尾追加 `vec3 AmbientColor`（std140 共 64 B）；`get_brightness` 不再混入 `AmbientLightFactor`，改为在 `main` 里按 `AmbientColor` 混合，末地维度因此把 `AmbientColor` 设为 `(0.99, 1.12, 1.0)`（平时为白色）。
- 旧包覆写的 `lightmap.fsh` 仍能编译（声明的块 48 B ≤ 缓冲 64 B），但 `UseBrightLightmap` 读到的是 `NightVisionFactor` 的位模式，之后所有字段整体错位 4 B，画面会长期走「亮光照」分支。
- 迁移规则、边界与测试见 [lightmap-and-shaders.md](lightmap-and-shaders.md) §4–§6。

### 2.2 B 类「增」：on_shelf 展示上下文与末地闪光纹理

- `ItemDisplayContext.ON_SHELF` 是新上下文：`ItemTransforms` 第 9 个字段 `fixedFromBottom`、`ResolvedModel` 的 `findTopTransform(ON_SHELF)`、11 个原版模型与 2 个物品定义补 `on_shelf`。旧包不可能写过这个键，红线 12「增：不处理」。
- `textures/environment/end_flash.png` 是 25w33a 的新素材，旧包没有，同样不补齐。
- 细节见 [item-display-and-shelf.md](item-display-and-shelf.md) 与 [waypoint-style-and-end-flash.md](waypoint-style-and-end-flash.md)。

### 2.3 B 类「无需迁移」：美术更新、重编码与语言键

- 4 张铜灯笼纹理：画布 16×48 不变，只是原版重绘；旧覆写按原 UV 采样，不受影响。
- 21 张等价重编码的纹理：逐像素相同。
- `lang/en_us.json`：+7 键、无删除、无改值，属「增」。
- `post/transparency.fsh`：只是格式化并把数组改为定长初始化，sampler 与 uniform 接口不变，旧覆写仍可编译，无需迁移。

### 2.4 C 类：waypoint_style 运行时语义（只记录）

`WaypointStyle.validate` 与 `sprite(float)` 是代码逻辑，包内 JSON 结构未变，无法用迁移修复；作者覆写 `waypoint_style/*.json` 时可能遇到校验失败或图标选择变化，详见 [waypoint-style-and-end-flash.md](waypoint-style-and-end-flash.md)。

### 2.5 D 类：Java 内部重构

其余约 60 个 Java 文件是客户端内部重构：聊天草稿与聊天界面栈、提交节点半透明排序、`MultiLineLabel` 对齐参数化、`EditBox` 多格式化器、`GuiGraphics` 延迟描边、`DialogConnectionAccess` 上提、玩家列表记录、爆炸效果跟踪、`SubmitNodeStorage` 拆分、铜傀儡头顶方块、`package-info` 空标记等。除 2.1–2.4 列出的项外没有读取包内 JSON 的 schema 变化。

## 3. 子文档索引

| 子文档 | 覆盖内容 |
|---|---|
| [lightmap-and-shaders.md](lightmap-and-shaders.md) | `LightmapInfo` 的 65.1/65.2 对照、`LightTexture` 写入顺序、旧覆写的错位后果、可实现的重写规则、边界情况、测试清单、`post/transparency.fsh` 的判定 |
| [item-display-and-shelf.md](item-display-and-shelf.md) | `ON_SHELF` 的引入路径、书架渲染的前后对照、11 个模型与 2 个物品定义的具体变换、对旧覆写的影响、红线判定 |
| [waypoint-style-and-end-flash.md](waypoint-style-and-end-flash.md) | `WaypointStyle` 校验与插值、`LocatorBarRenderer`、末地闪光的状态机/纹理/lightmap 颜色、迁移判定 |

## 4. 迁移实现对比

| 变更项 | 65.2 原版 | 当前实现 | 判定 |
|---|---|---|---|
| `lightmap.fsh` 的 uniform 字段 | 删 `int`、加 `vec3 AmbientColor` | [Lightmap65Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/Lightmap65Upgrades.java)：删 `int`，在 `SkyLightColor` 之后插 `AmbientColor` | 已实现 |
| `lightmap.fsh` 的分支折叠 | 两处 `UseBrightLightmap` 分支并入常规路径 | 同文件：大括号配对折叠，保留常规分支原文 | 已实现 |
| `LightTexture` 的 uniform 写入 | `putInt` → `putVec3` | 与原版同步（非本项目职责） | 无需实现 |
| `post/transparency.fsh` | 仅格式化/数组初始化 | 无 | 正确（无需迁移） |
| `on_shelf` 展示上下文 | 新增 | 无 | 正确（红线 12） |
| 11 个模型、2 个物品定义的 `on_shelf` | 新增 | 无 | 正确（红线 12） |
| `end_flash.png` | 新增 | 无 | 正确（红线 12） |
| 25 张纹理、语言 +7 键 | 美术/重编码/新增文案 | 无 | 正确 |
| `waypoint_style` 运行时语义 | 代码逻辑 | 无 | 不可迁移（只记录） |
| 其余约 60 个 Java 文件 | 内部重构 | 无 | 正确 |

### 4.1 结论

当前实现已完善：`ModernPackUpgrades.apply` 在 `65.0` 分支之后新增 `65.2` 分支（[ModernPackUpgrades.java:62](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L62)），由 `Lightmap65Upgrades` 重写旧包覆写的 `assets/minecraft/shaders/core/lightmap.fsh`，并由 `ModernFormat65MinorUpgradeTest` 覆盖。用真实的 25w32a/25w33a `lightmap.fsh` 做过本地对照：迁移结果与原版 65.2 逐字节相同。其余变更按红线 12–14 判定为无需迁移或不可迁移。

## 5. 完善方案与状态

**P0（已实现）**：lightmap 着色器迁移。

- 入口：[ModernPackUpgrades.java:62](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L62) 的 `major == 65 && minor == 2` 分支（在 `65.0` 分支之后）→ `Lightmap65Upgrades.apply`。
- 只处理精确路径 `assets/minecraft/shaders/core/lightmap.fsh`：大小写不同的条目原版本来就不会加载，不迁移；自定义命名空间也不动。
- 规则（与 [Lightmap65Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/Lightmap65Upgrades.java) 一致）：
  - 不含 `UseBrightLightmap` → 静默跳过（已适配或完全自定义）。
  - 已含 `AmbientColor` 但仍读 `UseBrightLightmap` → 告警保留（部分适配）。
  - uniform 块删 `int UseBrightLightmap;`；要求 `vec3 SkyLightColor;` 是最后一个字段，再在其后插 `vec3 AmbientColor;`。
  - `get_brightness` 的 `curved_level` 两行 → `return level / (4.0 - 3.0 * level);`。
  - 大括号配对定位 `if (UseBrightLightmap != 0) { A } else { B }`：丢掉 `A`，输出 `color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);`、`color = clamp(color, 0.0, 1.0);` 与空行，再接 `B` 去一层缩进的原文（保留作者的修改）；`A` 与原版不同时额外告警说明该分支被丢弃。
  - `if (UseBrightLightmap == 0) { C }` → `C` 去一层缩进。
  - 任一步结构不匹配、或改写后仍残留 `UseBrightLightmap` → 告警并原样保留（不写文件）；保留原文件行尾（LF/CRLF）。
- 测试：`ModernFormat65MinorUpgradeTest`（8 例：标准文件、作者改常规分支、作者改亮光照分支的告警、已适配、部分适配、无法识别、CRLF 行尾、自定义命名空间）。另外用真实的 25w32a/25w33a `lightmap.fsh` 做过本地对照（依赖本地 JAR 快照，未入库），输出与原版 65.2 逐字节相同。
- `./gradlew test checkArchitecture` 通过。

**P2（未做，不建议）**：当包覆写的模型是 65.2 新增了 `on_shelf` 的 11 个之一、且没有 `on_shelf` 时告警。不建议把 `display.fixed` 复制成 `on_shelf`：原版自己也只给这 11 个模型写了 `on_shelf`，机械复制会让旧包与原版行为不一致，`fixed` 还服务于物品展示框。

## 6. 观察项

1. [format-64-to-65/README.md:18](../format-64-to-65/README.md#L18) 曾写「65.1 与 65.2 …同属 65 major，本项目按节点逐个进入、无迁移动作」。该说法对 65.1 成立（见 [format-65.0-to-65.1](../format-65.0-to-65.1/README.md)），对 65.2 不成立：本边界的 `lightmap.fsh` uniform 契约确实变了。
2. 65.1 节点目前也没有任何迁移分支，本文只处理 65.2（红线 14：只考虑当前节点）。
3. 76.0 还有一次 lightmap 大改（`AmbientLightFactor` 并入 `AmbientColor`、`DarkenWorldFactor` 改名，见 [migration-gaps.md](../../research/migration-gaps.md)）。65.2 的规则只为 65.2 设计，不为 76.0 预判；但两者同属 lightmap uniform 迁移，可以先抽一个共享的「uniform 字段重排」小工具，再由各节点提供自己的具体变换。
4. 本补丁只含 Java 类：任何「资产侧没变」的结论都必须来自 JAR 比对，不能从补丁推断。
