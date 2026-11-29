# 资源包格式 2 → 3 源码变更总览（1.10.2 → 16w32a）

> 依据源码补丁：[1.10.2@feather..16w32a@feather.patch](../../../refer/diff/1.10.2@feather..16w32a@feather.patch)（全补丁共 110 个改动文件，1,507 行代码变动；其中客户端 110 个文件，新增 1 个完整类 `LegacyResourcePack`）。
>
> 官方更新日志仅有一句简短概述：「所有文件名使用小写字母」，源码补丁表明此次更新除了确立资源全小写命名规范外，还首次在客户端引入了格式降级适配器 `LegacyResourcePack`、将默认语言代码全面小写化（`en_US` → `en_us`）、对僵尸/骷髅/马/守卫者等变种实体渲染器与实体类进行全面解耦拆分、将全客户端物品判空重构为 `ItemStack.EMPTY`，并完成了旁观者模式文本的全翻译键化。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [文件名小写化规范与 LegacyResourcePack 机制](lowercasing-and-legacy-pack.md) | 路径全小写强制规范、`LegacyResourcePack` 动态大写修复机制（`fixLocation` 与 `swg_de` 特例）、语言代码小写化（`LanguageManager`）、`pack.mcmeta` 语言段与模组 `case 3` 对照 |
| [实体渲染器架构拆分与实体解耦](entity-renderers-and-split.md) | 实体变种面向对象解耦（僵尸/尸壳/僵尸村民、骷髅/凋灵骷髅/流浪者、守卫者/远古守卫者、马/驴/骡/僵尸马/骷髅马）、专职渲染器独立注册、贴图路径常量下沉与 `HorseModel` 重构 |
| [UI 本地化、物品空值重构与杂项模型调整](ui-and-items-refactor.md) | 旁观者菜单文本全翻译化（`TranslatableText`）、`ItemStack.EMPTY` 革命性重构对各 GUI 界面的影响、网络握手版本 301 与方块模型微调（`Blocks.AIR`、`STRUCTURE_VOID`） |

---

## 一、格式号升版判定（`2 → 3`）

客户端在 5 个关键位置将兼容的 `pack_format` 硬编码从 `2` 改为 `3`：

| 源码文件（补丁行号） | 改动位置 | 影响 |
| --- | --- | --- |
| `client/resource/pack/ResourcePacks.java` (`4110–4128`) | 加载已保存选中列表：`unopenedPack.getFormat() == 2` → `== 3`；新增 `constructPack(File)` 对 `format == 2` 包包一层 `LegacyResourcePack` | format 2 旧包在重启时若未写入 `incompatibleResourcePacks` 不再自动以原生方式启用，而是走旧版兼容代理 |
| `client/gui/screen/menu/resourcepacks/ResourcePackEntry.java` (`1495–1535`) | 条目背景告警标红 `p != 2` → `p != 3`；过旧/过新提示阈值 `< 2` / `> 2` → `< 3` / `> 3`；移入选中区二次确认 `p == 2` → `p == 3` | format 2 资源包在列表中被标记为「Made for an older version of Minecraft」红色警示并要求用户点击确认 |
| `client/gui/screen/menu/resourcepacks/ResourcePacksScreen.java` (`1536–1546`) | 保存已选列表时 `unopenedPack.getFormat() != 2` → `!= 3` | 强行启用 format 2 旧包后会被记入 `options.txt` 的 `incompatibleResourcePacks` |
| `client/gui/screen/menu/resourcepacks/ServerResourcePackEntry.java` (`1547–1557`) | 服务器资源包默认格式方法 `a()`：`return 2;` → `return 3;` | 服务器推送资源包默认声明为格式 3 |
| `client/resource/pack/LegacyResourcePack.java` (`4050–4109`) | 新增包装类，捕获 `format == 2` 的资源包，拦截 `getResource`/`hasResource` 并改写语言文件路径 | 原版仅针对 format 2 提供语言文件名大写回退，其余大写资源一概不兜底 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有破坏性/重要改动 |
| --- | --- | --- |
| 所有文件名使用小写字母 | 原版规范所有资源路径为全小写；`LanguageManager` 默认语言从 `"en_US"` 变为 `"en_us"`；客户端新增 `LegacyResourcePack` 将旧包的 `lang/*.lang` 下划线后国家码转回大写查询 | 原版**仅对语言文件**做了旧包运行时回退，若 format 2 旧包在纹理、模型、声音中使用了大写字母（如 `Textures/Blocks/Stone.png`），在大小写敏感系统（Linux/Mac）上将**直接丢失纹理（紫黑格）** |
| （日志未提及的实体渲染重构） | 拆分 `ZombieRenderer`、`SkeletonRenderer`、`HorseRenderer`、`GuardianRenderer`；新增 `HuskRenderer`、`ZombieVillagerRenderer`、`WitherSkeletonRenderer`、`StrayRenderer`、`SpecialHorseRenderer`、`ElderGuardianRenderer` | 实体从原本单一实体类 + 内部枚举/NBT 判断（如 `HorseType`, `SkeletonType`, `ZombieType`）彻底重构为独立实体类与独立实体 ID；`HorseModel` 彻底解耦 `HorseType`，改用 `ChestedHorseEntity` 与 `hasChest()` |
| （日志未提及的物品判空重构） | 全客户端界面与渲染层彻底废除 `itemStack == null`，全面改用 `ItemStack.EMPTY` 与 `!itemStack.isEmpty()`（涵盖 `CreativeInventoryScreen`、`InventoryMenuScreen`、`AnvilScreen` 等 10 余个屏幕） | 物品槽拖拽、快捷栏动画与提示框逻辑全面适配非空常量对象，为后续数据驱动物品系统奠基 |
| （日志未提及的旁观者文本本地化） | 旁观者菜单分类与翻页按钮（`RootCategory`, `SpectatorMenu`, `TeleportToPlayerCategory`, `TeleportToTeamCategory`）由硬编码英文 `LiteralText` 全部改用 `TranslatableText` | 资源包可通过 `assets/minecraft/lang/*.lang` 对 `spectatorMenu.previous_page`、`spectatorMenu.teleport` 等键提供翻译 |

---

## 三、快照 `16w32a` 与 1.11 正式版 / ViaResourcePack `case 3` 的边界对照

ViaResourcePack 面向 1.11 – 1.12.2（格式 3）的核心逻辑位于 [ClassicPackUpgrades.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 的 `case 3` 分支。比对源码实证与模组实现如下：

| 变更点 | `16w32a` 源码实证行为 | ViaResourcePack `case 3` 处理方案 | 为什么模组比原版更彻底 |
| --- | --- | --- | --- |
| 资源文件名全小写化 | 原版仅引入 `LegacyResourcePack`，在运行时将小写语言请求转回大写去读旧包；**不修改**旧包物理文件，也**不兜底**非语言大写文件 | 调用 `lowercaseAssets(workspace)`：扫描 `assets/` 下所有文件，将所有大写文件名安全物理重命名为小写（`fold`） | 原版的 `LegacyResourcePack` 只是临时补丁且只救了语言文件；模组通过物理重命名彻底解决了 Linux/文件系统大小写敏感与跨代升级（升到 4/5/6+）的兼容断层 |
| 模型与方块状态内部引用同步 | 原版假定所有引用已经是小写（或靠不规范容错） | 调用 `ClassicAssetRewriter.rewriteAssets`：深入 JSON 内容，将 `models/**/*.json` 的 `textures` 贴图路径、`parent` 父级引用，以及 `blockstates/*.json` 中的模型 ID 全部同步改写为小写 | 若只改文件名不改模型 JSON 内部的引用路径，模型加载器解析大写引用时依然会报错或回退默认模型 |
| 语言元数据规范化 | 原版 `LanguageManager` 将默认语言改成 `en_us` | 调用 `lowerLanguageMetadata(workspace)`：解析 `pack.mcmeta` 中的 `language` 字段，将语言代码键转换为全小写并进行碰撞检测（重复则抛异常） | 防止旧包中的自定义语言定义与 1.11+ 客户端小写语言查询脱节 |
| 不支持字符的旧文件告警 | 原版在读取非法路径时由资源管理器记录错误 | 正则检查 `assets/[A-Za-z0-9_.-]+/[A-Za-z0-9/_.-]+`，非法字符保留原文件并打出 `warnFormat(3, ...)` 诊断 | 严格遵循不篡改未知意图资源的原则，安全保留 |
