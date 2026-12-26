# 资源包格式 1 → 2 源码变更总览（1.8.9 → 1.9）

> 依据源码补丁：[1.8.9@mcp..1.9@mcp.patch](../../../refer/diff/1.8.9@mcp..1.9@mcp.patch)（全补丁共 478 个改动文件，62,477 行代码变动；全部位于客户端与核心渲染/GUI/音频模块，采用官方标准 MCP 映射名称）。
>
> 官方更新日志概括为「更改了模型系统（如加入物品标签谓词、加入 Multipart、更改显示标签）」，源码补丁表明此次改版远不止上述三项，还涵盖了资源包格式从 1 升至 2 的判定逻辑、默认命名空间修复、自动 UV 修正、各视角基准变换重构、Boss 血条独立为 `bars.png`、HUD 双持与攻击指示器、音效系统底层重构（移除 `category`、新增 `subtitle`、事件名全面现代化），以及鞘翅、潜影贝、盾牌、药箭等全套新资产。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [模型 JSON、显示变换与渲染基准重定](models-and-display.md) | `ResourceLocation` 默认命名空间、父子 `elements` 共存与覆盖、自动 UV 修复、`ItemCameraTransforms`（`display` 标签）9 大视角枚举、左右手四元数旋转与 `ItemRenderer` / 实体手持层基准变换重构 |
| [物品标签谓词与动态覆写（Overrides）](item-predicates.md) | `ItemOverrideList` / `ItemOverride` 机制、末行优先倒序遍历与 `>=` 阈值匹配算法、全部 9 个内置谓词（含 1.9 新增 `cooldown`）、取代 `ClockSprite` / `CompassSprite` 与钟表 64 帧 / 指南针 32 帧动态帧模型 |
| [方块状态、Multipart 组合与变体机制](blockstates-and-multipart.md) | `ModelBlockDefinition` 多包叠加规则（`multipart` 覆盖清空 `variants`）、`MultiPart` / `Selector` / `Condition` 语法全集、`WeightedBakedModel` 下沉、`BlockFire` 属性重构（移除 `flip`/`alt`/`upper`，引入 `up`） |
| [贴图路径、GUI/HUD、新增/移除资源与声音系统重构](assets-ui-and-misc.md) | 箭纹理迁移至 `projectiles/arrow.png`；Boss 血条独立为 `bars.png`（`GuiBossOverlay`）；HUD 双持副手框与攻击指示器（`widgets.png` / `icons.png`）；声音系统彻底重构（`SoundCategory` 扩至 10 类、`sounds.json` 移除 `category` 增 `subtitle`、事件名全重构）；无障碍字幕（`GuiSubtitleOverlay`）；鞘翅、潜影贝、盾牌与 4 类新粒子 |

---

## 一、格式号升版判定（`1 → 2`）

客户端在 4 个关键位置将兼容的 `pack_format` 从 `1` 改为 `2`：

| 源码文件 | 改动位置 | 影响 |
| --- | --- | --- |
| `client/resources/ResourcePackRepository.java` | 加载已选列表：`entry.getPackFormat() == 1` → `== 2` | 未写入 `incompatibleResourcePacks` 的 format 1 旧包重启后不再自动启用 |
| `client/resources/ResourcePackListEntryFound.java` | 资源包条目格式方法：返回 `this.resourcePackEntry.getPackFormat()` | 获取当前资源包在 `pack.mcmeta` 中声明的格式版本号 |
| `client/gui/GuiScreenResourcePacks.java` | 保存已选列表时：`entry.getPackFormat() != 1` → `!= 2` | 强行启用旧包后会记入 `options.txt` 的 `incompatibleResourcePacks` |
| `client/resources/data/PackMetadataSection.java` | `pack_format` 属性存储与解析 | 资源包元数据模型字段，不匹配 2 时触发红色警告与二次确认弹窗 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有的破坏性/重大架构改动 |
| --- | --- | --- |
| **加入物品标签谓词** | 新增 `ItemOverrideList`、`ItemOverride`、`IItemPropertyGetter`；为 `Item` 及其子类注册 9 个内置谓词（`damaged`, `damage`, `lefthanded`, `cooldown`, `pull`, `pulling`, `cast`, `time`, `angle`）；删除硬编码钟表/指南针精灵 | 模型反序列化时若声明 `overrides`，`ItemOverrideList` 采用**倒序遍历**实现「末行优先」；匹配判断严格执行 `apply >= threshold`；旧版无 `elements` 的 `builtin/clock` 根模型在 1.9 彻底失效 |
| **加入 Multipart** | `ModelBlockDefinition` 支持 `multipart` 数组与 `variants` 映射共存；新增 `Multipart`、`Selector`、`Condition`；新增 `MultipartBakedModel` | **多包叠加优先级断层**：高层资源包若包含 `multipart`，会直接执行 `this.mapVariants.clear()` 清空所有底层包的 `variants`；方块状态 JSON 必须包含二者之一，否则直接抛出 `JsonParseException`；`BlockFire` 废弃 `flip`/`alt`/`upper` 并新增 `up` |
| **更改显示标签** | `ItemCameraTransforms` 将 `thirdperson`/`firstperson` 拆分为 `thirdperson_righthand`/`thirdperson_lefthand`/`firstperson_righthand`/`firstperson_lefthand`；新增 `GROUND` 与 `FIXED` 视角；引入内蕴四元数旋转 | **旧键直接丢弃**：1.9 的反序列化器**完全不再读取** `thirdperson` 与 `firstperson`，旧模型若不改名在 1.9 会被视为空变换而回退默认；同时各渲染器删除了大量硬编码缩放（如 `0.5F` / `2.0F` / GUI `40.0F`） |
| **音效系统全面重构** | `SoundCategory` 移出客户端并扩充至 10 个类别；`sounds.json` 彻底删除条目级 `"category"` 字段，新增可选 `"subtitle"` 本地化键；引入 `SoundEvent.REGISTRY`；新增 `GuiSubtitleOverlay` 无障碍字幕 | 全局音效事件名称全面现代化重命名（由 1.8 的 `mob.*`、`gui.*`、`game.*`、`step.*` 重组为 `entity.*`、`ui.*`、`block.*`、`item.*`）；旧版事件键在 1.9 无法被事件注册表识别 |
| **GUI 与 HUD 视觉革新** | Boss 血条从 `icons.png` 迁往独立的 `bars.png`（`GuiBossOverlay`）；HUD 增加攻击冷却指示器与副手槽（`widgets.png` / `icons.png`）；药水效果浮动展示于屏幕右上角（复用 `inventory.png`） | Boss 血条由单一红条重构为 7 种颜色 × 5 种分段样式；快捷栏副手框根据主手偏好动态布局于左右两侧 |
| **新增核心游戏资产** | 新增箭纹理路径 `textures/entity/projectiles/arrow.png` 与 `tipped_arrow.png`；新增鞘翅（`LayerElytra`）、潜影贝（`RenderShulker`）、盾牌（`shield_base.png`）；新增 4 类粒子（龙息、末地烛、伤害、横扫） | 箭纹理路径是直接导致旧箭白模的破坏性变更；旧包缺失新实体/粒子贴图时由原版默认资源兜底 |

---

## 三、1.8.9 → 1.9 完整周期与 ViaResourcePack `case 2` 实现对照

ViaResourcePack 的格式 `2` 迁移目标面向 **1.9 – 1.10.2**（详见 [classic-pack-formats.md](../../research/classic-pack-formats.md) 与 [ClassicPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java)）。比对 1.8.9 → 1.9 完整源码 diff 与 ViaResourcePack 现行实现的对照如下：

| 变更项 | 1.9 正式版行为 | ViaResourcePack `case 2` 实现状态 | 架构设计考量 |
| --- | --- | --- | --- |
| **箭纹理路径搬迁** | `RenderArrow` / `RenderTippedArrow` 统一从 `textures/entity/projectiles/arrow.png` 加载 | **已完整实现**（`upgradeArrowTextures`） | 自动将 `textures/entity/arrow.png` 搬迁至新目录，新文件已存在时安全保留并警告 |
| **Boss 血条切片** | `GuiBossOverlay` 从 `textures/gui/bars.png` 加载 7 色 × 5 分段血条 | **已完整实现**（`ClassicBossBarUpgrade`） | 从旧 `icons.png`（y=74..84）自动提取背景与满条，切片生成符合 1.9 规范的 256×256 `bars.png`，支持高清自适应缩放 |
| **钟表 / 指南针动态帧条** | 彻底移除硬编码精灵，改由模型 `overrides`（`time` / `angle`）索引独立帧模型 | **已完整实现**（`ClassicClockTextures`） | 自动将纵向钟表 64 帧条、指南针 32 帧条切片为独立帧纹理，并自动生成 65/33 项 `overrides` 根模型与帧模型 |
| **显示标签 `display` 迁移** | 废弃 `thirdperson` / `firstperson`，仅反序列化 `*_righthand` 与 `*_lefthand` | **已完整实现**（`upgradeModels`） | 自动将旧视角键名改写为 `*_righthand`，在缺少左手或存在基准差异时发出告警，不破坏几何定义 |
| **生成类父模型继承搬迁** | `builtin/generated` 搬迁至 `item/generated`（及 `item/handheld` 等） | **已完整实现**（`upgradeModels`） | 自动更新旧 `parent` 引用链，包内已覆盖该父模型时保守保留 |
| **火方块状态清理** | `BlockFire` 移除 `flip`/`alt`/`upper`，引入布尔型 `up` | **已完整实现**（`ClassicFireBlockUpgrade`） | 自动清理 `blockstates/fire.json` 中的旧废弃属性，并将 `upper=1/0` 映射为 `up=true/false` |
| **音效事件现代化重命名** | `SoundEvent.REGISTRY` 全面启用规范化键名（`ui.button.click` 等） | **已完整实现**（`ClassicSoundUpgrades.migrateEvents`） | 依据 [format-2-sound-events.tsv](../../../core/src/main/resources/viarp/migrations/classic/format-2-sound-events.tsv) 自动改写，同时保留旧键防止跨包引用断裂 |
| **1.6 早期音频池遗留兼容** | 规范音效文件存放于 `sounds/` 目录下 | **已完整实现**（`ClassicSoundUpgrades.migrateLegacyFiles`） | 将遗留的 `sound/`、`records/`、`music/` 自动移动至 `sounds/` |
| **HUD 副手槽、攻击指示器与新实体贴图** | `widgets.png` 新增副手框，新增鞘翅/潜影贝/盾牌/药箭贴图 | **保持原样（原版兜底）** | 严格遵循红线 12：新版本新增的特性、槽位与实体不凭空伪造，缺失时由游戏原版默认资源自然兜底 |
