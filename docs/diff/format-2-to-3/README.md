# 资源包格式 2 → 3 源码变更总览（1.10.2 → 1.11）

> 依据源码补丁：[1.10.2@mcp..1.11@mcp.patch](../../../refer/diff/1.10.2@mcp..1.11@mcp.patch)（全补丁共 267 个改动文件，15,076 行代码变动；采用官方 MCP 映射体系，客户端新增 27 个类，删除 1 个类）。
>
> 官方更新日志对资源包变更仅有一句简短概述：「所有文件名使用小写字母」，但完整源码补丁表明，格式 2 到 3（Minecraft 1.10.2 到 1.11 正式版）在客户端底层发生了一系列极其深远的变化：
> 1. 确立了全路径、资源域和命名空间的全小写强约束规范，在客户端首次引入了格式降级适配器 `LegacyV2Adapter`，并在 `FolderResourcePack` 中通过规范路径（`getCanonicalPath`）对 Windows 文件系统的大小写不敏感实施了严格校验；
> 2. 默认语言代码彻底全小写化（`en_US` → `en_us`）；
> 3. 对僵尸、骷髅、马、守卫者等变种实体渲染器与实体类进行全面解耦拆分（新增 `RenderHusk`、`RenderStray`、`RenderWitherSkeleton`、`RenderElderGuardian`、`RenderAbstractHorse` 等），并引入了全新的刌民系列（`RenderEvoker`、`RenderVindicator`、`RenderVex`、`RenderEvokerFangs`）、羊驼（`RenderLlama`、`RenderLlamaSpit`、`LayerLlamaDecor`）以及潜影箱（`TileEntityShulkerBoxRenderer`、`GuiShulkerBox`）；
> 4. 潜影贝贴图机制大改：废弃了 1.9 引入的单张 `textures/entity/shulker/endergolem.png`，全面转向 16 色独立的 `textures/entity/shulker/shulker_<color>.png` 数组；
> 5. 客户端全界面进行革命性的物品判空重构（`null` → `ItemStack.EMPTY`），重构了 90 多个 GUI 容器与渲染类；
> 6. 旁观者模式菜单文本全翻译键化（`spectatorMenu.*`），网络协议版本从 `210` 升至 `315`。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [文件名小写化规范与 LegacyV2Adapter 机制](lowercasing-and-legacy-pack.md) | 路径全小写强制规范、`LegacyV2Adapter` 运行时大写语言兼容（`fudgePath` 与 `swg_de` 特例）、`FolderResourcePack.validatePath` 大小写防穿透机制、语言代码小写化（`LanguageManager`）、`pack.mcmeta` 语言段与模组 `case 3` 对照 |
| [实体渲染器架构拆分与实体解耦](entity-renderers-and-split.md) | 变种实体面向对象解耦（僵尸/尸壳/僵尸村民、骷髅/流浪者/凋灵骷髅、守卫者/远古守卫者、马/驴/骡/僵尸马/骷髅马）、1.11 新生物引入（唤魔者/卫道士/恼鬼/羊驼）、潜影贝 16 色贴图重构（替代 `endergolem.png`）与潜影箱方块实体渲染器 |
| [UI 本地化、物品空值重构与杂项模型调整](ui-and-items-refactor.md) | 旁观者菜单文本全翻译化（`spectatorMenu.*`）、全客户端 `ItemStack.EMPTY` 重构对 90+ GUI 容器界面的影响、`ModelBakery` 注册 16 色潜影箱顶面图集与空气变体规避、网络协议 315 与客户端版本号 1.11、新粒子（`SPIT`、`TOTEM`） |

---

## 一、格式号升版判定（`2 → 3`）

客户端在 5 个关键位置将兼容的 `pack_format` 硬编码从 `2` 改为 `3`：

| 源码文件（补丁行号） | 改动位置 | 影响 |
| --- | --- | --- |
| `client/resources/ResourcePackRepository.java` (`14718–14732`) | 加载已保存选中列表：`entry.getPackFormat() == 2` → `== 3`；在 `getResourcePack(File)` 中若 `pack_format == 2` 则返回 `new LegacyV2Adapter(iResourcePack)` | format 2 旧包在重启时若未写入 `incompatibleResourcePacks` 不再自动以原生方式启用，而是走旧版兼容代理 |
| `client/resources/ResourcePackListEntry.java` (`14619–14680`) | 条目背景告警标红 `p != 2` → `p != 3`；过旧/过新提示阈值 `< 2` / `> 2` → `< 3` / `> 3`；移入选中区二次确认 `p == 2` → `p == 3` | format 2 资源包在列表中被标记为「Made for an older version of Minecraft」红色警示并要求用户点击确认 |
| `client/gui/GuiScreenResourcePacks.java` (`3692–3723`) | 保存已选列表时 `entry.getPackFormat() != 2` → `!= 3` | 强行启用 format 2 旧包后会被记入 `options.txt` 的 `incompatibleResourcePacks` |
| `client/resources/ResourcePackListEntryServer.java` (`14681–14692`) | 服务器资源包默认格式方法：`return 2;` → `return 3;` | 服务器推送资源包默认声明为格式 3 |
| `client/resources/LegacyV2Adapter.java` (`14547–14618`) | 新增包装类，捕获 `format == 2` 的资源包，拦截 `getInputStream`/`resourceExists` 并改写语言文件路径（国家代码大写转换） | 原版仅针对 format 2 提供语言文件名大写回退，其余大写资源一概不兜底 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有破坏性/重要改动 |
| --- | --- | --- |
| 所有文件名使用小写字母 | 原版规范所有资源路径为全小写；`LanguageManager` 默认语言从 `"en_US"` 变为 `"en_us"`；客户端新增 `LegacyV2Adapter` 将旧包的 `lang/*.lang` 下划线后国家码转回大写查询 | 原版**仅对语言文件**做了旧包运行时回退，若 format 2 旧包在纹理、模型、声音中使用了大写字母（如 `Textures/Blocks/Stone.png`），在大小写敏感系统（Linux/Mac）以及受 `validatePath` 校验的 Windows 上将**直接丢失纹理（紫黑格）或抛出异常** |
| （日志未提及的实体渲染重构） | 拆分 `RenderZombie`、`RenderSkeleton`、`RenderHorse`、`RenderGuardian`；新增 `RenderHusk`、`RenderZombieVillager`、`RenderWitherSkeleton`、`RenderStray`、`RenderAbstractHorse`、`RenderElderGuardian`；删除 `LayerSkeletonType`，新增 `LayerStrayClothing` | 实体从原本单一实体类 + 内部枚举/NBT 判断彻底重构为独立实体类与独立实体 ID；但旧变种纹理路径（如 `textures/entity/zombie/husk.png`）本身并未改变 |
| （日志未提及的潜影贝贴图大改） | `RenderShulker` 废弃单张 `textures/entity/shulker/endergolem.png`，改为 16 色独立纹理 `textures/entity/shulker/shulker_<color>.png`；新增 `TileEntityShulkerBoxRenderer` 复用此 16 色图组 | 若旧资源包自定义了 1.9 的 `endergolem.png`，在 1.11 默认不会被读取，紫黑格或回退为原版默认紫潜影贝 |
| （日志未提及的新生物与方块） | 新增唤魔者、卫道士、恼鬼、羊驼及其装饰层（`LayerLlamaDecor`，16 色地毯贴图）、潜影箱容器界面（`GuiShulkerBox`）与方块模型 | 属于纯粹的新增特性，不属于旧资产定义变更；旧资源包缺失时由原版默认材质自然兜底（红线 12） |
| （日志未提及的物品判空重构） | 全客户端界面与渲染层彻底废弃 `null`，改用 `ItemStack.EMPTY` 与 `stack.isEmpty()`，波及 90+ GUI 类 | 客户端底层重构，不破坏磁盘资源包的模型 JSON 格式；`ModelBakery` 显式注册 `Blocks.AIR` 的空变体避免报错 |
| （日志未提及的 UI 翻译键化） | 旁观者模式菜单原本写死在代码中的硬编码英文文本全部提取为翻译键（`spectatorMenu.close`、`spectatorMenu.teleport.prompt` 等） | 旧资源包的语言文件不会包含这些新键，游戏回退到原版自带语言文件 |

---

## 三、ViaResourcePack 项目迁移实现完整性评估

对照 AGENTS.md 约束与项目源码（`top.syshub.viarp.convert.classic.ClassicPackUpgrades` 中的 `case 3`）：

1. **小写化迁移（`lowercaseAssets`）——完整实现**：
   - 规则层对资源包内所有 `assets/` 路径执行扫描与合法性校验；
   - 采用 `UpgradeWorkspace.fold` 对文件名和目录执行确定性 ASCII 小写重命名，处理了重复条目与大小写折叠冲突；
   - `ClassicAssetRewriter.rewriteAssets` 递归重写了模型 parent、textures 字段、blockstates 中的 model 路径，确保 JSON 内部引用与物理文件名保持一致；
   - `lowerLanguageMetadata` 正确将 `pack.mcmeta` 中的语言声明键转为小写。
2. **实体贴图与变种拆分——符合红线 12 规范，无需额外路径变动**：
   - 源码证实：尸壳（`husk.png`）、流浪者（`stray.png`）、驴（`donkey.png`）等变种纹理路径在 1.10.2 和 1.11 之间**完全一致**，只是渲染器类分离，因此小写化后直接生效；
   - 新增的唤魔者、卫道士、羊驼、潜影箱等，严格遵循红线 12（*只迁移旧包既有内容的定义变更，不管新版本新加内容*），交由原版默认资源兜底，不合成假资产。
3. **潜影贝贴图迁移（`endergolem.png` → `shulker_purple.png`）——完整实现**：
   - 1.10.2 旧包中的 `textures/entity/shulker/endergolem.png` 在 1.11 原版中已被弃用，重命名为对应经典紫色的 `shulker_purple.png`；
   - 模组在 `case 3` 中已通过 `copyTexture` 实现了确定性迁移：当旧包提供 `endergolem.png` 且未提供 `shulker_purple.png` 时，自动复制生成 `shulker_purple.png`（含侧车 `.mcmeta`）并保留旧文件，使旧包的自定义潜影贝外观在 1.11+ 正常生效，同时保护跨版本向后兼容性。
