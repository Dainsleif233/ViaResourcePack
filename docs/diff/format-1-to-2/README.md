# 资源包格式 1 → 2 源码变更总览（1.8.8 → 15w31a）

> 依据源码补丁：[1.8.8@feather..15w31a@feather.patch](../../../refer/diff/1.8.8@feather..15w31a@feather.patch)（全补丁共 634 个改动文件，54,906 行；其中 `net/minecraft/client/` 186 个文件、`net/minecraft/resource/` 1 个文件）。
>
> 官方更新日志概括为「更改了模型系统（如加入物品标签谓词、加入 Multipart、更改显示标签）」，源码补丁表明此次改版远不止上述三项，还包含默认命名空间修复、JSON 严格解析、自动 UV 修正、物品渲染全局基准缩放重定、HUD/背包/Boss 血条纹理重构以及多类新旧实体的模型与贴图调整。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [模型 JSON、显示变换与渲染基准重定](models-and-display.md) | `Identifier` 默认命名空间、父子 `elements` 共存与覆盖、自动 UV 修复、`display` 左右手标签与四元数旋转、`ItemRenderer` / `ItemInHandRenderer` / 实体手持层基准变换重构 |
| [物品标签谓词与动态覆写（Overrides）](item-predicates.md) | `ItemProperty` / `ItemOverrides` 机制、末行优先与 `>=` 匹配规则、`lefthanded` / `damaged` / `damage` / `pull` / `pulling` / `cast` / `time` / `angle` 精确公式与 `15w31a` 快照怪癖、取代 `ClockSprite` / `CompassSprite` 与硬编码模型切换 |
| [方块状态、Multipart 组合与变体机制](blockstates-and-multipart.md) | `BlockModelDefinition` 多包混合/覆盖优先级、`MultiPart` / `Selector` / `Condition` 语法全集、`WeightedBakedModel` 下沉与移除 `allowBlockAlternatives`、`StateDefinition` `[a-z0-9_]+` 校验、具体方块状态变化（火、墙、栅栏、玻璃板等） |
| [贴图路径、GUI/HUD、新增/移除资源与声音现状](assets-ui-and-misc.md) | `arrow.png` 目录迁移、龙首/潜影贝/末地折跃门/结构方块/粒子、Boss 血条与状态图标与双持槽 GUI/HUD 变更、药水与箭拆分及翻译键、移除 Super Secret Settings 与 Twitch、声音系统现状（`15w31a` vs 1.9） |

---

## 一、格式号升版判定（`1 → 2`）

客户端在 4 个位置将兼容的 `pack_format` 硬编码从 `1` 改为 `2`：

| 源码文件（补丁行号） | 改动位置 | 影响 |
| --- | --- | --- |
| `client/resource/pack/ResourcePacks.java` (`19790–19801`) | 加载已保存选中列表：`unopenedPack.getFormat() == 1` → `== 2` | 未写入 `incompatibleResourcePacks` 的 format 1 旧包重启后不再自动启用 |
| `client/gui/screen/menu/resourcepacks/DefaultResourcePackEntry.java` (`10491–10502`) | 默认内置资源包版本方法 `a()`：`return 1;` → `return 2;` | 默认包声明为格式 2 |
| `client/gui/screen/menu/resourcepacks/ResourcePackEntry.java` (`10503–10539`) | 条目背景告警标红 `p != 1` → `p != 2`；过旧/过新提示阈值 `< 1` / `> 1` → `< 2` / `> 2`；点击移入已选区确认框 `o != 1` / `o > 1` → `o != 2` / `o > 2` | format 1 资源包首次出现「Made for an older version of Minecraft」红色警示与二次确认弹窗 |
| `client/gui/screen/menu/resourcepacks/ResourcePacksScreen.java` (`10540–10551`) | 保存已选列表时 `unopenedPack.getFormat() != 1` → `!= 2` | 强行启用旧包后会写入 `options.txt` 的 `incompatibleResourcePacks` |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有破坏性/重要改动 |
| --- | --- | --- |
| 加入物品标签谓词 | 新增 `ItemProperty`、`ItemOverride`、`ItemOverrides`；为 `Item` / `BowItem` / `FishingRodItem` / `ClockItem` / `CompassItem` 注册 8 个内置谓词；删除 `ClockSprite` / `CompassSprite` / `builtin/clock` / `builtin/compass` | **所有**通过原版模型解析器加载的 `display`、无 `elements` 根模型现在可合法存在；`FishingRodItem.cast` 在 `15w31a` 无持有者或非玩家时误判为 `1.0F`；`BowItem.pull` 未做 `[0, 1]` 截断 |
| 加入 Multipart | `BlockModelDefinition` 支持 `multipart` 数组与 `variants` 共存；新增 `MultiPart`、`Selector`、`Condition`、`SinglePropertyCondition`、`AndChainedCondition`、`OrChainedCondition`、`MultiPartBakedModel` | 高层包含 `multipart` 会清空低层 `variants`；同状态若在 `variants` 定义则压过 `multipart`；强制开启 `WeightedBakedModel` 并删除选项 `allowBlockAlternatives`；`StateDefinition` 增加 `^[a-z0-9_]+$` 强制正则校验；`FireBlock` 移除 `flip`/`alt`/`upper` 并新增 `up` |
| 更改显示标签 | `ModelTransformations` 将 `thirdperson`/`firstperson` 拆分为 `thirdperson_righthand`/`thirdperson_lefthand`/`firstperson_righthand`/`firstperson_lefthand`；左手轴向镜像；改用 `Quaternion` | **不仅是重命名字段**：`ItemRenderer`、`ItemInHandRenderer`、`ItemEntityRenderer`、`BlockEntityItemRenderer`、`ItemInHandLayer` 同步删除了大量 1.8 硬编码缩放（`0.5F` / `2.0F` / GUI `40.0F` / `64.0F`）与旋转，且旋转顺序由 `Y→X→Z` 改为内蕴四元数 |
| （日志未展开的资源改动） | 见[贴图、GUI 与杂项分卷](assets-ui-and-misc.md) | 箭纹理路径变为 `textures/entity/projectiles/arrow.png`；Boss 血条从 `icons.png` 迁往 `bars.png`；HUD 状态效果借用 `inventory.png`；快捷栏新增副手框（`widgets.png`）且创造模式物品栏坐标重排；模型默认命名空间由 `null` 修正为 `"minecraft"`；隐含 `uv` 的 `WEST`/`EAST`/`DOWN`/`NORTH` 生成规则修改 |

---

## 三、快照 `15w31a` 与 1.9 正式版 / ViaResourcePack `case 2` 的边界对照

ViaResourcePack 的格式 `2` 目标是面向正式版 **1.9 – 1.10.2**（详见 [classic-pack-formats.md](../../research/classic-pack-formats.md) 与 [ClassicPackUpgrades.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java)）。把本次 `1.8.8 → 15w31a` 源码 diff 与 ViaResourcePack 现有 `case 2` 规则逐项比对如下：

| 变更点 | `15w31a` 是否已包含 | ViaResourcePack `case 2` 当前处理情况 |
| --- | --- | --- |
| `builtin/generated` → `item/generated`（及钓竿 `item/handheld_rod`、钻石剑 `item/handheld`） | **是**（基准变换从硬编码下放到父模型，参见 `ItemRenderer` 与 `ItemInHandRenderer` 变更） | **已实现**（仅在原版父链未被包内覆盖时替换） |
| 弓 / 钓竿 `overrides` 自动补齐 | **是**（`BowItem` `pull`/`pulling`，`FishingRodItem` `cast`） | **已实现**（未显式声明 `overrides` 时为原版 `bow.json` / `fishing_rod.json` 补全；自定义包与钟表/指南针帧模型留待人工告警） |
| `clock` / `compass` 帧条拆分 | **是**（`15w31a` 删除了 `ClockSprite` / `CompassSprite`） | **已实现**（`ClassicClockTextures` 把原版布局 `clock.png` 拆成 64 帧、`compass.png` 拆成 32 帧，并保留旧图） |
| `display` 中 `firstperson`/`thirdperson` 迁移与基准警告 | **是**（`ModelTransformations` 重命名与左手回退规则已在 `15w31a` 确立） | **已实现保守改名 + 警告**（改写为 `*_righthand`，无独立 `*_lefthand` 与基准差异时发出格式 2 告警，不盲目重算几何常数） |
| 1.6 早期物理贴图别名（`fish_raw`/`fish_cooked`）与早期音频池迁移 | **前置兼容**（发生在 1.7 但同属 format 1） | **已实现**（`format-2-early-textures.tsv`、`ClassicSoundUpgrades.migrateLegacyFiles`） |
| 音效事件重命名（`gui.button.press` → `ui.button.click` 等 10 项） | **否**（`15w31a` 仍沿用 `1.8.8` 旧事件名，重命名发生在 1.9 后续快照） | **已实现**（面向 1.9 正式版基准的 `format-2-sound-events.tsv`） |
| `arrow.png` → `projectiles/arrow.png` | **是**（`ArrowRenderer` 在 `15w31a` 即已修改路径） | 截至本次整理 `ClassicPackUpgrades.apply`（`case 2`）**未覆盖实体纹理、GUI (`bars.png`/`widgets.png`/`inventory.png`)、方块 `FireBlock.up` 或 `BlockElement` 自动 UV 修复**；相关差异清单记录在 [assets-ui-and-misc.md](assets-ui-and-misc.md) |
