# 纹理元数据：`darkened_cutout_mipmap` → `mipmap_strategy`

> 依据 `refer/diff/70.1-71.0.patch`；快照 `build/stage/vrp71/c_25w42a.jar`（70.1）与 `c_25w43a.jar`（71.0）。官方更新日志见 [resource-pack-versions/04.md:157](../../research/resource-pack-versions/04.md#L157) 的 71.0 节「纹理」。

## 1. 证据

| 位置 | 内容 |
|---|---|
| `refer/diff/70.1-71.0.patch:6757-6779` | `TextureMetadataSection` 的 record 成员与 `CODEC` 字段改名 |
| `:6483-6520` | 新增 `MipmapStrategy` 枚举（5 个值） |
| `:6374-6480` | `MipmapGenerator`：新增按策略分派的 mipmap 生成与采样 |
| `:6577-6608` | `SpriteContents`：字段 `darkenedCutoutMipmap` → `mipmapStrategy`，构造器默认 `AUTO` |
| `:6683-6694` | `SpriteResourceLoader`：从 metadata 取 `mipmapStrategy`，缺省 `AUTO` |
| `build/stage/vrp71/assets-diff.json` | 13 个边车变更、30 个新增边车 |

## 2. 新旧定义

| 版本 | record | codec |
|---|---|---|
| 70.1 | `TextureMetadataSection(boolean blur, boolean clamp, boolean darkenedCutoutMipmap)` | `optionalFieldOf("darkened_cutout_mipmap", false)` |
| 71.0 | `TextureMetadataSection(boolean blur, boolean clamp, MipmapStrategy mipmapStrategy)` | `optionalFieldOf("mipmap_strategy", MipmapStrategy.AUTO)` |

`blur` 与 `clamp` 不变。旧字段在新版被当作未知字段忽略（不报错），效果静默丢失。

## 3. 枚举语义

`MipmapStrategy implements StringRepresentable`，序列化名：`auto`、`mean`、`cutout`、`strict_cutout`、`dark_cutout`。

| 值 | 71.0 的算法 | 70.1 的对应行为 |
|---|---|---|
| `auto` | 等级 0 有完全透明像素 → `cutout`，否则 `mean` | 无字段时的分支选择结果最接近 |
| `mean` | 上一 MipMap 等级的 4 像素做 `ARGB.meanLinear` | 不透明纹理的旧行为 |
| `cutout` | 从**等级 0 原图**按 `l×l` 块（`l = 1 << 等级`）做 alpha 混合，阈值 0.2 | 透明纹理的旧行为，但旧阈值 0.3、只取上一等级的 4 像素 |
| `strict_cutout` | 同 `cutout`，阈值 0.6（高等级时几乎完全透明） | 旧版没有 |
| `dark_cutout` | `darkenedAlphaBlend`（上一等级 4 像素，算法未变） | `darkened_cutout_mipmap: true`，**完全一致** |

另外 `MipmapGenerator` 的 `solidify` 条件由「等级数为 1 且有透明像素且非 darkened」改为「等级数为 1 且策略为 `cutout`/`strict_cutout`」，与旧行为在 `true`/`false`/无字段三种情况下逐一对应一致。

## 4. 逐文件对照

70.1 中恰好 13 个纹理边车使用 `darkened_cutout_mipmap`，全部为 `true`；71.0 中全部改为 `"dark_cutout"`：

`textures/block/{acacia,azalea,birch,cherry,dark_oak,flowering_azalea,jungle,mangrove_leaves,mangrove_roots_side,mangrove_roots_top,oak,pale_oak,spruce}.png.mcmeta`

71.0 新增 30 个边车（旧包不存在，红线 12）：

- `strict_cutout`（25）：allium、amethyst_cluster、azure_bluet、blue_orchid、brown_mushroom、cactus_flower、closed_eyeblossom、cornflower、crimson_fungus、dandelion、large_amethyst_bud、lily_of_the_valley、medium_amethyst_bud、open_eyeblossom、orange_tulip、oxeye_daisy、pink_tulip、poppy、red_mushroom、red_tulip、small_amethyst_bud、torchflower、warped_fungus、white_tulip、wither_rose。
- `mean`（5）：glass、redstone_dust_dot、redstone_dust_line0、redstone_dust_line1、redstone_dust_overlay。

## 5. 旧包后果

- 带 `darkened_cutout_mipmap: true`：字段被忽略 → `auto` → 变暗效果丢失，cutout 纹理在高 MipMap 等级边缘/内部会明显变亮。
- 带 `false`：字段被忽略 → `auto`，分支选择相同，但 alpha 阈值 0.3 → 0.2、采样来源不同，视觉可能略有差异。
- 没有边车：默认由旧「false」变为 `auto`，同样有阈值与采样的行为变化；这是原版自身的默认变化，不属于旧包既有内容。
- 旧包若已经写了 `mipmap_strategy`（70.1 忽略它）：71.0 会真正生效；值非法时整张精灵被丢弃（见 §7 的边界情况）。

## 6. 迁移规则（已实现）

位置：[ModernPackUpgrades.java:80-81](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L80-L81) 的 71.0 分支 → `migrateMipmapMetadata`（[:124-169](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L124-L169)）。

适用对象：`assets/<任意命名空间>/textures/**/*.png.mcmeta`。纹理元数据与命名空间无关，属于格式级（解析器）迁移，因此不限制在原版命名空间。

| 输入 | 输出 | 告警 |
|---|---|---|
| `darkened_cutout_mipmap: true` | `mipmap_strategy: "dark_cutout"`，删除旧字段 | 无 |
| `darkened_cutout_mipmap: false` | `mipmap_strategy: "auto"`，删除旧字段 | 无（`auto` 就是 71.0 的默认值） |
| 旧值不是布尔 | 删除旧字段，不写新字段 | 有 |
| 已有 `mipmap_strategy` 且同值 | 删除旧字段 | 无 |
| 已有 `mipmap_strategy` 且不同值 | 删除旧字段，保留新字段（新版以新字段为准） | 有 |
| 已有 `mipmap_strategy` 但不是合法枚举名 | 删除该字段（回到 `auto`） | 有 |
| `texture` 不是对象 / 没有 mipmap 字段 | 不动 | 无 |
| JSON 无法安全解析 | 不动（保留原文） | 有（由 `UpgradeWorkspace.readObject` 报告） |

`blur`、`clamp`、`animation` 等其他段保持原值；输出为规范化 JSON 加换行。重复执行幂等。

## 7. 测试清单

已由 [ModernFormat71UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat71UpgradeTest.java) 覆盖（10 个用例，全部通过）：

1. `true` → `dark_cutout`，`blur`/`clamp`/`animation` 保留（`mapsDarkenedCutoutTrueToDarkCutout`）。
2. `false` → `auto`，且不产生 71.0 告警（`mapsExplicitFalseToAutoQuietly`）。
3. 非布尔旧值 → 删除并告警（`dropsInvalidLegacyValueWithWarning`）。
4. 新旧字段冲突 → 保留新值并告警（`keepsExistingStrategyWhenConflicting`）。
5. 新旧字段同值 → 删除旧字段（`removesLegacyWhenStrategyMatches`）。
6. 非法 `mipmap_strategy` → 删除并告警（`removesInvalidStrategy`）。
7. 非 `textures/` 路径 / 非 `.png.mcmeta` / 无 mipmap 字段的文件不动（`leavesUnrelatedFilesAlone`）。
8. 自定义命名空间同样迁移（`migratesOtherNamespaces`）。
9. 幂等：迁移后的文件再次运行不变（`isIdempotent`）。
10. 非法 JSON → 保留原文并告警（`retainsUnreadableJson`）。

## 8. 红线判定

- 红线 12：`.mcmeta` 是旧包既有、可合法覆写的内容；新版只改变了同一字段的定义方式，旧值 `true` 的效果完全消失 ⇒ 必须等价迁移。
- 红线 13：属于「改」——根据变化更改；可改（`true` 有精确等价物 `dark_cutout`），因此不删除。
- 红线 14：只处理 70.1 → 71.0 这一个边界，不预判 72.0 之后的图集/动画变化。
