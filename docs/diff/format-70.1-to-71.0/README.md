# Format 70.1 → 71.0 源码级变更分析（25w42a → 25w43a）

> 依据 `refer/diff/70.1-71.0.patch`（6863 行、170 文件：160 个修改 + 8 个新增 + 2 个删除、344 hunk、+1731/−1752，全部位于 `net/minecraft/client/`）。
> 版本锚点：本补丁未改动 `ReportEnvironment.java`（70.1 与 71.0 都是快照，版本串已在 65.0 的补丁里改为 `SharedConstants.getCurrentVersion().id()`），格式号取自两份客户端快照的 `version.json`（格式映射见 [resource-pack-versions/README.md](../../research/resource-pack-versions/README.md)）。
> 快照：`build/stage/vrp71/c_25w42a.jar`（sha1 `69479469a0c1ed7cd80ea45ed6c36aa07fc36001`、30,909,155 B、`{resource 70.1, data 90.0}`、world 4654、`build_time` 2025-10-14T12:45:04Z）与同目录 `c_25w43a.jar`（sha1 `be2ec6160a466eb16ae9ce9ee7261622f4efdd06`、30,918,445 B、`{resource 71.0, data 91.0}`、world 4655、`build_time` 2025-10-21T11:35:29Z）。
> 资产比对：`assets/minecraft` 10250 → 10280 条目：新增 30 / 删除 0 / 变更 22（逐文件 sha1；报告 `build/stage/vrp71/assets-diff.json`）。

## 核心结论

1. **71.0 唯一影响资源包的 Schema 变化是纹理元数据**：`texture.darkened_cutout_mipmap`（布尔，默认 `false`）被 `texture.mipmap_strategy`（枚举 `auto`/`mean`/`cutout`/`strict_cutout`/`dark_cutout`，默认 `auto`）取代。旧字段被 codec 静默忽略，旧 `true` 的变暗效果随之丢失 ⇒ 红线 13 的「改」，需要迁移。
2. **映射关系**：`darkened_cutout_mipmap: true` 与 `mipmap_strategy: "dark_cutout"` 完全等价（同一个 `darkenedAlphaBlend`）；`false` 最接近 `auto`（透明→`cutout`、不透明→`mean`），但 `cutout` 的 alpha 阈值由 0.3 改为 0.2，且改为从原始纹理按块取样，属原版自身的行为调整，无法精确复原。
3. **项目已实现该迁移并有测试**：`ModernPackUpgrades` 的 71.0 分支（[ModernPackUpgrades.java:80-81](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L80-L81)）调用 `migrateMipmapMetadata`（[:124-169](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L124-L169)）：`true`→`dark_cutout`、`false`→`auto`（静默，与原版默认一致）、非法新旧值清除并告警、冲突时保留新字段；[ModernFormat71UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat71UpgradeTest.java) 覆盖 10 个用例。
4. **已补齐**：非法 `mipmap_strategy` 会被清除并告警（71.0 里非法枚举会让整张精灵被丢弃，见 §4.3），旧字段无论是否冲突都会删除，并有 `ModernFormat71UpgradeTest` 的 10 个用例覆盖。
5. **其余 169 个文件都是渲染管线与运行时重构**（`RenderType`/`RenderStateShard` 拆到 `renderer/rendertype` 包、Mipmap 采样改进、动态纹理在所有 MipMap 等级显示、信标与红石粉支持透明像素），不改变任何资源包 JSON Schema：全补丁只有 1 处 `Codec` 字段变化，即 `TextureMetadataSection`。
6. **语言文件无需迁移**：`en_us` 7695 → 7696 键（+1 / −0 / 改 23，基本都是调试快捷键名首字母大写）。

## 1. 版本跃迁与文件分组

70.1 首发于 25w42a（2025-10-14），71.0 首发于 25w43a（2025-10-21），见 [resource-pack-versions/04.md:151](../../research/resource-pack-versions/04.md#L151) 与 [:157](../../research/resource-pack-versions/04.md#L157)。70.1 是 70.0 的补丁版本，本补丁即 25w42a → 25w43a。

170 个文件：160 个修改 + 8 个新增 + 2 个删除。以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| 渲染器 | 111 | `renderer/**`：RenderType/RenderStateShard 拆包、管线与 pass、纹理与 Mipmap、实体/方块/物品渲染、调试渲染 |
| 模型 | 26 | `model/**`：猪灵、悦灵、蝙蝠、蜜蜂、书架、箱子、铜傀儡像、人形、玩家、盾牌、潜影盒、长矛动画等实体模型 |
| GUI | 17 | `gui/**`：字体字形提供器、屏幕、HUD、调试选项、容器界面 |
| 资源 | 5 | `resources/**`：`SplashManager`、`I18n`、`TextureMetadataSection`、`Material`、`ModelBakery` |
| 多人 | 4 | `multiplayer/**` |
| 粒子 | 2 | `particle/**` |
| 其他 | 6 | `telemetry/TelemetryLogManager`、`server/IntegratedServer`、`player/LocalPlayer`、`data/models/model/ItemModelUtils`、`KeyboardHandler` |

新增 8 个文件：`renderer/rendertype/{RenderType,RenderTypes,RenderSetup,OutputTarget,LayeringTransform,TextureTransform,package-info}.java` 与 `renderer/texture/MipmapStrategy.java`。删除 2 个：`renderer/RenderType.java`、`renderer/RenderStateShard.java`。

### 1.1 快照与资产差分

`assets/minecraft` 10250 → 10280（新增 30 / 删除 0 / 变更 22），其他命名空间 0 变化：

- **新增 30**：全部是纹理边车 `.mcmeta`，即原版给既有纹理补的 mipmap 策略声明——25 个 `strict_cutout`（allium、amethyst_cluster、azure_bluet、blue_orchid、brown_mushroom、cactus_flower、closed_eyeblossom、cornflower、crimson_fungus、dandelion、large_amethyst_bud、lily_of_the_valley、medium_amethyst_bud、open_eyeblossom、orange_tulip、oxeye_daisy、pink_tulip、poppy、red_mushroom、red_tulip、small_amethyst_bud、torchflower、warped_fungus、white_tulip、wither_rose）与 5 个 `mean`（glass、redstone_dust_dot、redstone_dust_line0、redstone_dust_line1、redstone_dust_overlay）。
- **变更 22**：`lang/en_us.json`、`models/item/spear_in_hand.json`、13 个树叶/树根 `.mcmeta`（acacia、azalea、birch、cherry、dark_oak、flowering_azalea、jungle、mangrove_leaves、mangrove_roots_side、mangrove_roots_top、oak、pale_oak、spruce，全部由 `darkened_cutout_mipmap: true` 改为 `mipmap_strategy: "dark_cutout"`）、7 张 `textures/item/*_spear_in_hand.png`。
- **语言**：`en_us` 7695 → 7696 键（+1 / −0 / 改 23）；`deprecated.json` 无增删。

## 2. 变更分类与红线 12–14 判定

### 2.1 纹理元数据 `darkened_cutout_mipmap` → `mipmap_strategy`：A 类「改」，已迁移

- 70.1：`TextureMetadataSection(boolean blur, boolean clamp, boolean darkenedCutoutMipmap)`，codec 为 `optionalFieldOf("darkened_cutout_mipmap", false)`。
- 71.0：第三个成员改为 `MipmapStrategy`，codec 为 `optionalFieldOf("mipmap_strategy", MipmapStrategy.AUTO)`。
- 证据：`refer/diff/70.1-71.0.patch:6757-6779`（`TextureMetadataSection`）、`:6483-6520`（新增枚举）、`:6374-6480`（`MipmapGenerator`）、`:6577-6608`（`SpriteContents`）、`:6683-6694`（`SpriteResourceLoader`）。
- 判定：`.mcmeta` 是旧包作者可合法覆写的既有内容，新版改变了同一字段的定义方式；旧 `true` 在新版完全失效 ⇒ 红线 12 要求等价迁移，红线 13 归为「改」。细节、枚举语义与逐文件对照见 [mipmap-strategy.md](mipmap-strategy.md)。

### 2.2 原版新增的 30 个纹理边车：B 类「增」，不处理

原版给玻璃、红石粉、花朵等纹理补的 `mipmap_strategy` 声明属于新版本新增内容（红线 12）：旧包没有这些文件，不补齐、不伪造。旧包若覆写了同名 PNG 而没有边车，走 71.0 的默认值 `auto`，见 §2.1 的说明。

### 2.3 语言文件：不迁移

`en_us` 只增键（`subtitles.item.underwater_saddle.equip`）与改值（`debug.entry.overlay`、全部 `key.debug.*` 首字母大写、`mco.configure.world.name.validation.whitespace` 追加提示），没有删除键；`deprecated.json` 无增删。语言文件随原版版本走，不迁移。

### 2.4 `spear_in_hand` 模型与 7 张长矛纹理：红线 12，不处理

`models/item/spear_in_hand.json` 只改 `display` 变换（第一人称 `translation` `[1.13,0,1.13]`→`[3.13,2,0.13]`；第三人称 `[0,-1,2]`→`[0,2,2]`、`scale` 1.5→1.7），并重绘 7 张 `*_spear_in_hand.png`。长矛是 70.0 新增内容，旧包不可能有合法定义，不迁移。

### 2.5 渲染管线与运行时行为：不涉及资源包 Schema

`RenderType`/`RenderStateShard` 拆分为 `renderer/rendertype` 包、`MipmapGenerator` 的采样改进、动态纹理在所有 MipMap 等级显示、信标与红石粉支持透明像素等，都是 Java 运行时行为。全补丁只有 1 处 `Codec` 字段变化（§2.1），字体、模型、图集、blockstate、item 等加载器的 JSON 结构都没有变。详见 [java-and-render-refactors.md](java-and-render-refactors.md)。

## 3. 子文档索引

| 文档 | 内容 |
|---|---|
| [mipmap-strategy.md](mipmap-strategy.md) | 纹理元数据字段改名：新旧定义、枚举语义、逐文件对照、旧包后果、迁移规则、边界情况、测试清单、红线判定 |
| [java-and-render-refactors.md](java-and-render-refactors.md) | 170 个文件的分组、RenderType 拆包、纹理/图集管线的运行时改动、字体与网络等杂项、与资源包格式的关系 |

## 4. 迁移实现对比与完善方案

| 变更 | 当前实现 | 结论 |
|---|---|---|
| `texture.darkened_cutout_mipmap` → `mipmap_strategy` | [ModernPackUpgrades.java:80-81](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L80-L81) → `migrateMipmapMetadata`（[:124-169](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L124-L169)） | 已实现并测试（[ModernFormat71UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat71UpgradeTest.java)，10 用例） |
| 原版新增的 30 个 `.mcmeta` | 不处理 | 符合红线 12 |
| 语言文件 | 不处理 | 无需迁移 |
| `spear_in_hand` 模型与纹理 | 不处理 | 符合红线 12 |
| 渲染管线重构 | 无需处理 | 无 Schema 变化 |

### 4.1 已实现的规则

`migrateMipmapMetadata` 遍历工作树，对 `assets/<任意命名空间>/textures/**/*.png.mcmeta`：

1. 读取 JSON 对象；`texture` 不是对象时跳过。
2. 已有 `mipmap_strategy` 但不是 5 个合法枚举名之一：删除并告警（非法值会让整张精灵被丢弃，见 §4.3）。
3. 有 `darkened_cutout_mipmap`：总是删除旧字段；布尔值时 `true` → `"dark_cutout"`、`false` → `"auto"`（即 71.0 的默认值，不告警）；非布尔值告警丢弃。
4. 已有合法 `mipmap_strategy` 且与映射结果不同：告警，保留新字段（新版以新字段为准）。
5. `blur`、`clamp`、`animation` 等其他段原样保留；只有确实改动时才写回（规范化 JSON + 换行），重复执行幂等。

不限命名空间是正确的：`TextureMetadataSection` 对所有命名空间的纹理一视同仁，这是格式级（解析器）迁移，不是原版命名空间的资源改名。

### 4.2 缺口

- **台账**：`docs/research/migration-gaps.md` 目前没有 71 行（共享文件，由维护者补）。
- 测试、非法值校验、冲突时删除旧字段三项已随本次改动补齐，见 [ModernFormat71UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat71UpgradeTest.java)。

### 4.3 边界情况

- `.mcmeta` 中 `mipmap_strategy` 非法（或 JSON 类型错误）→ 该纹理 metadata 解析抛异常 → `SpriteResourceLoader` 记录 `"Unable to parse metadata from {}"` 并返回 null → 精灵不加载、显示缺失纹理（已用 25w43a 的 `igl.class` 字节码核实：`try { metadata... } catch (Exception) { LOGGER.error(...); return null; }`）。
- `.mcmeta` 本身不是合法 JSON → `UpgradeWorkspace.readObject` 告警并返回 null，迁移跳过、原文不动。
- 非 `.png.mcmeta`、不在 `textures/` 下的文件不受影响。
- 重复执行幂等：迁移后旧字段不存在，第二次跳过。
