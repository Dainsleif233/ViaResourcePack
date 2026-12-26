# Format 76.0 → 77.0：26.1-snapshot-1 → 26.1-snapshot-2

> 证据基准
> - 源码补丁：[refer/diff/76.0-77.0.patch](../../../refer/diff/76.0-77.0.patch)：4447 行、94 个文件（73 改 + 18 新增 + 3 删除）、150 个 hunk、约 +2357/−615，全部位于 `net/minecraft/client/`。
> - 版本锚：[refer/pack-version-changes.md](../../../refer/pack-version-changes.md) 的 `:87`（`76.0->77.0: 26.1-snapshot-1->26.1-snapshot-2`）与 `:206` 的对照表；补丁内没有版本字面量（未修改 ReportEnvironment 之类）。
> - 官方资源清单：[docs/research/resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 77.0 段（`:34-226`）。
> - 资产差分：本轮没有 26.1-snapshot-1/2 的客户端 JAR，未逐文件比对 `assets/`；纹理改名/移动的证据是 05.md 与补丁中的字符串字面量（见 §1.1）。

## 核心结论

1. 本节点对资源包可见的变化几乎只有原版实体纹理的「挪」：05.md 记录 48 条重命名 + 28 条移动，补丁里有 57 条旧路径被替换（47 条与 05.md 完全一致，差异见 §1.1）。
2. 新增的幼年生物纹理（`xx_baby.png`）与幼年模型层是 26.1 的新内容，红线 12：不迁移、不补齐、不伪造。
3. 兔子纹理例外：成人兔子模型被重建（画布 64×32 → 64×64，盒体 UV 布局不同），旧纹理改名后会被错误采样；按红线 13「改不了就删」删除旧文件，不写新路径。
4. 猫/鸡/狼的成人画布仍是 64×32，补丁里可见的 texOffs 盒体与旧类一致；蝙蝠、熊猫、海龟、狐狸、羊驼、盔甲架等被改名实体的模型没有改动，属纯移动。
5. 声音只新增幼年猫/猪/狼事件，没有改名或删除；没有 JSON Schema 字段变化；除实体贴图外唯一的路径变化是 `entity/enchanting_table_book` → `entity/enchantment/enchanting_table_book`。
6. 当前实现没有 77.0 分支，也没有任何实体纹理改名设施 → 本节点完全缺失（§4）。

## 1 文件分组

补丁 94 个文件全部是客户端源码，没有 `assets/` 或 `data/`：

| 分组 | 数量 | 代表文件 | 资源包语义 |
| --- | --- | --- | --- |
| `renderer/` | 54 | 各实体 Renderer、layer、blockentity、debug、LevelRenderer | 主要是贴图路径常量改名/移动；其余为渲染状态化的内部重构 |
| `model/` | 29 | 猫/鸡/狼/兔/羊/猪/牛的成人/幼年模型拆分，QuadrupedModel、LayerDefinitions、ModelLayers | 成人画布基本不变；兔子成人模型重建 |
| `gui/` | 4 | Screen、EnchantmentScreen、DebugScreenOverlay、DebugEntryPosition | EnchantmentScreen 的书贴图移到 `entity/enchantment/` |
| `multiplayer/` | 3 | ClientChunkCache、ClientLevel、ClientPacketListener | 无 |
| `animation/` | 2 | RabbitAnimation、BabyRabbitAnimation | 无（动画定义，纯代码） |
| `resources/` | 1 | ModelBakery | banner/shield 基础贴图路径移动 |
| `color/` | 1 | BlockTintCache | 无 |

### 1.1 映射来源对照

| 来源 | 条数 | 说明 |
| --- | --- | --- |
| 补丁与 05.md 都有的旧路径 | 47 | 直接可信 |
| 仅 05.md | 29 | 猫变体 10、鸡 3、牛 3、猪 3、铜傀儡 6、蛙 2、箭矢 2（旧名拼写不同） |
| 仅补丁 | 10 | 兔子 8（不迁移）、箭矢 2（新名与 05.md 一致） |
| 并集 | 86 | 去掉箭矢的拼写重复后约 84 条 |

猫变体、铜傀儡、蛙、鸡/牛/猪的冷暖变体在补丁里没有字面量，因为路径由变体注册表在运行时拼出；05.md 从完整资产清单得到它们，迁移时按 05.md 的名字处理即可。

## 2 红线判定

| 变化 | 类型 | 判定 |
| --- | --- | --- |
| 实体纹理改名/移动到子目录（旧包已有内容） | 挪 | 迁移：旧路径 → 新路径 |
| 兔子纹理 | 改（模型布局重建） | 无法等价迁移 → 删除旧文件（红线 13） |
| 新增幼年纹理、幼年模型层 | 增 | 不处理（红线 12） |
| 声音事件新增（幼年猫/猪/狼） | 增 | 不处理 |
| 模型类拆分、渲染状态化、ClientLevel 等 | 内部实现 | 无资源包语义 |

## 3 子文档索引

| 子文档 | 内容 |
| --- | --- |
| [entity-texture-moves.md](entity-texture-moves.md) | 84 条映射的完整表格、来源差异、兔子判定、与 50/51/53 改名链的关系 |
| [models-and-baby-layers.md](models-and-baby-layers.md) | 模型类拆分、成人/幼年画布尺寸、兔子 UV 前后对照、羊毛层、QuadrupedModel |
| [renderer-and-internals.md](renderer-and-internals.md) | 非路径改动：GUI 叙述、blockentity 渲染状态、layer、ClientLevel、LevelRenderer 等 |

## 4 迁移实现对比与完善方案

### 4.1 落地状态

| 检查项 | 现状 |
| --- | --- |
| 77.0 分支 | 已有：`ModernPackUpgrades.java:92-93` → `EntityTextureMoves77Upgrade.apply(workspace)` |
| 映射表 | `core/src/main/resources/viarp/migrations/modern/format-77-entity-textures.tsv`，76 条；旧名是 50/51/53 迁移之后的路径（temperate_pig、temperate_cow、temperate_chicken、sheep_wool） |
| 兔子 | `EntityTextureMoves77Upgrade` 删除 8 个旧贴图及其 `.mcmeta`，并用 `warnFormat(77, ...)` 说明成人模型重建、旧图像素无法映射；不写 `rabbit_*.png` |
| 目标已存在 | 保留目标文件、删除旧文件与边车，不告警（红线 13 的「挪」） |
| 自定义命名空间 | 不处理：表里只有原版实体路径 |
| 动画边车 | `.png.mcmeta` 随贴图一起移动 |
| 测试 | `core/src/test/java/top/syshub/viarp/convert/ModernFormat77UpgradeTest.java`：7 个用例（移动 + 边车、05.md 独有的猫变体、嵌套子目录、目标已存在、兔子删除、自定义命名空间、无来源时静默） |
| 验证 | `JAVA_HOME=D:/Environments/Java/zulu25 ./gradlew test --tests 'top.syshub.viarp.convert.ModernFormat77UpgradeTest' checkArchitecture` 通过（7 tests，exit 0） |

### 4.2 剩余项

| 优先级 | 事项 | 状态 |
| --- | --- | --- |
| P1 | 用 26.1-snapshot-1/2 客户端 JAR 核对完整资产集合（尤其猫变体、铜傀儡、蛙这些运行时拼路径的条目） | 待做：本轮没有 JAR |
| P1 | 表内旧名使用 50/51/53 迁移后的名字 | 已完成 |
| P2 | 实现后把文档改成落地状态并更新 migration-gaps.md | 已完成 |
| P2 | 其余测试 | 已随代码提交 |

## 5 观察项

- 05.md 的「48 重命名 + 28 移动」与补丁的 57 条旧路径不是同一口径：前者是资产清单，后者只是源码里出现的字面量；两者的并集才接近完整。
- 代码里 RabbitRenderer 只是把常量换到新名字，看起来像普通改名，但模型同时被重建；只看常量会得出错误结论，必须结合模型代码（见 [models-and-baby-layers.md](models-and-baby-layers.md)）。
- 05.md 的箭矢旧名写作 `spectral`/`tipped`，76.0 的实际路径是 `spectral_arrow`/`tipped_arrow`（SpectralArrowRenderer.java、TippableArrowRenderer.java）。
- 「移除了 Programmer Art 资源包中的兔子纹理」是内置资源包的内容变化，不由本模组处理。
- 幼年纹理都是新增文件，不要把 `xxx_baby.png` 当成旧纹理的改名目标。
