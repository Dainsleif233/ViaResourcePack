# 格式 101.0 → 102.0（26.4-snapshot-6 → 26.4-snapshot-7）

> **证据基准**
> - 源码补丁：`refer/diff/101.0-102.0.patch`，6,171 行、75 个文件（68 改 + 7 增 + 0 删）、239 个 hunk、+2313/−1417；全部位于 `net/minecraft/client/**`，不含任何 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR（官方 version manifest，sha1 与大小已核对）：26.4-snapshot-6 `8a97d5dafe80783525a2807b220527b65df724a5`（42,156,998 字节）、26.4-snapshot-7 `b9839ca72b634b2fbf3f59eda7938b6110cf08f0`（42,349,690 字节）。版本映射见 `docs/research/resource-pack-versions/06.md:60`（101.0）与 `:66`（102.0）。
> - `assets/` 全量差分（逐条目 sha1）：11712 → 11780 个文件，**新增 83、删除 15、内容变化 6**。
> - 官方变更说明：`docs/research/resource-pack-versions/06.md:66-72`（只提到主菜单全景图）；下面的 JAR 证据显示还有冰锥模型/贴图改名与 `text.fsh` 的 OIT 顺序调整。

## 核心结论

1. **102.0 有一个必须迁移的路径改名：冰锥（icicle）的 10 个方块模型与 5 张交叉贴图去掉了 `down` 段，`attached` 变体的模型名还调整了词序**（`icicle_down_frustum_base` → `icicle_base_frustum`）。原版 `blockstates/icicle.json` 同步改写了引用，旧路径在 102.0 已无消费者。
2. **`shaders/core/text.fsh` 的 OIT 累加被移到雾计算之后**：旧版在两个宏都定义时会调用两次 `sampleColorForAccumulation`，新版只调用一次。旧覆写仍能编译，但会重复累加。
3. **其余资产变化只有「增」与「改」**：方解石家族方块、音乐唱片 `flurry`、音乐盒侧面与霜冻僵尸贴图的美术更新、语言新增 94 个键（无删除）。按红线 12/13 不迁移。
4. **102.0 节点已补齐**：`ModernPackUpgrades` 的 102.0 分支执行 `migrateIcicleRename`（冰锥模型/贴图改名并改写引用）与 `Shader102Upgrades`（`text.fsh` 的 OIT 顺序），单测 `ModernFormat102UpgradeTest` 覆盖。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `101.0` → `102.0`（26.4-snapshot-6 → 26.4-snapshot-7） |
| 补丁规模 | 75 文件 / 239 hunk / +2313−1417 |
| 文件分组 | GUI 55、模型 3、渲染 2、粒子 2、多人 2、数据生成 2、声音 1、资源 1、玩家 1、输入 1、根 5（`Minecraft`、`MouseHandler`、`KeyboardHandler`、`InputType`、`PreferredGraphicsApi`） |
| 新增 | 7 个 Java 文件（GUI 槽位/按钮组件拆分、Realms 上传、渲染管线等） |

JAR 条目数 33502 → 33690：assets 11712 → 11780、data 10170 → 10250（+83 −3 ~1561，数据包不在本模组范围）、class/other 11620 → 11660。

## 2. 资源包可见的资产变化

### 2.1 冰锥改名（挪）

| 旧模型 | 新模型 |
|--------|--------|
| `icicle_down_base` | `icicle_base` |
| `icicle_down_frustum` | `icicle_frustum` |
| `icicle_down_middle` | `icicle_middle` |
| `icicle_down_tip` | `icicle_tip` |
| `icicle_down_tip_merge` | `icicle_tip_merge` |
| `icicle_down_base_base` | `icicle_base_base` |
| `icicle_down_frustum_base` | `icicle_base_frustum` |
| `icicle_down_middle_base` | `icicle_base_middle` |
| `icicle_down_tip_base` | `icicle_base_tip` |
| `icicle_down_tip_merge_base` | `icicle_base_tip_merge` |

贴图（逐字节相同，只是改名）：`icicle_down_{base,frustum,middle,tip,tip_merge}.png` → `icicle_{base,frustum,middle,tip,tip_merge}.png`；`icicle_side.png` / `icicle_top.png` 不变。

- `blockstates/icicle.json` 的 20 个变体引用同步改名（attached 变体用 `icicle_base_<thickness>`）。
- 模型内容除 `textures.cross` 的贴图 id 外不变（parent 与其余纹理变量保持一致）。
- 数据生成侧的证据：补丁 `:304-306` 把 `createWithSuffix(block, thicknessSuffix + "_base", ...)` 改成 `createWithSuffix(block, "_base" + thicknessSuffix, ...)`。
- 101.0 中引用 `icicle_down` 的资产只有 `blockstates/icicle.json` 与该 10 个模型；102.0 中为零。

### 2.2 `shaders/core/text.fsh`（改）

旧版 `calculateFinalColor`：先 `#ifdef OIT_ACCUMULATE` 累加一次，再在 `#ifdef AFFECTED_BY_FOG_AND_LIGHT` 内做雾计算后又累加一次。新版：先雾计算，再统一累加一次。

```glsl
// 102.0
vec4 calculateFinalColor(vec4 color) {
    #ifdef AFFECTED_BY_FOG_AND_LIGHT
    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
    #endif

    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    return color;
}
```

两个宏都定义时旧版重复累加；只覆写这一个文件的包在 102.0 仍可编译（函数与宏都还在），但混合结果错误。

### 2.3 语言（增 / 改）

- `en_us.json`：8672 → 8766 键，新增 94、删除 0（方解石家族 13、音乐唱片 `flurry` 3、其余为新方块/生物相关）。
- `deprecated.json`：`removed` 470 → 472（新增 `commands.effect.clear.specific.failed`、`commands.effect.give.failed`），`renamed` 161 → 165（4 个 `commands.effect.*.new` → 无后缀键）。没有资源包文件引用。

### 2.4 新增方块、唱片与美术

- 新增 83 个文件：方解石家族（13 blockstate、14 items、43 方块模型、6 贴图）、冰锥新模型/贴图、音乐唱片 `flurry`（items、item 模型、贴图）。
- 删除 15 个：10 个旧冰锥模型与 5 张旧贴图。
- 内容变化的美术：`textures/block/jukebox_side.png`（16×16）、`textures/entity/zombie/frostbite.png`（64×64），尺寸不变。

## 3. 源码变化对资源包的影响

| 区域 | 变化 | 资源包影响 |
|------|------|------------|
| `client/model`、`model/geom/builders` | `ArmorStandModelTransformer`、`CubeDefinition`、`PartDefinition` | 无：Java 侧模型构建器，不改变 JSON Schema |
| `client/data/models` | `BlockModelGenerators`、`ItemModelGenerators` | 无：数据生成器，解释了 §2 的资产 |
| `gui/screens/inventory`、`gui/components/inventory` | 槽位组件拆分（`SlotWidget`、`SlotGroup`、`IconRadioButton` 等） | 无：界面代码 |
| `client/sounds`、`client/resources/sounds` | `SoundPreviewHandler`、`SimpleSoundInstance` | 无：`sounds.json` 结构未变 |
| `client/particle` | `FallingParticle`、`ParticleEngine` | 无：`particles/*.json` 结构未变 |
| `com/mojang/renderpearl` | 渲染管线/深度模板状态 | 无：图形 API |
| `client/multiplayer`、`world/entity/**` | `VecDelta`、`PositionPath`、`LookControl` 重构 | 无：网络与实体插值 |

## 4. 红线判定汇总

| 变化 | 类别 | 判定 |
|------|------|------|
| 冰锥模型与贴图改名、blockstate 引用 | 挪 | **已迁移**：旧路径在 102.0 无消费者；`migrateIcicleRename` 挪文件并改写引用 |
| `text.fsh` OIT 累加顺序 | 改（着色器逻辑） | **已迁移**：`Shader102Upgrades` 精确识别旧块后改写；自定义着色器保持原样 |
| 方解石家族、音乐唱片、音乐盒底面 | 增 | 不处理（红线 12） |
| 音乐盒侧面、霜冻僵尸贴图 | 改（美术） | 不迁移 |
| `lang/en_us.json`、`deprecated.json` | 增 / 改（文案） | 不迁移：en_us 无删除键，旧键由 deprecated 层兼容 |
| 数据包 data 124 → 125 | 数据侧 | 不在本模组范围 |

## 5. 当前实现分析与完善方案

### 5.1 现状核对

| 项 | 现状 | 状态 |
|----|------|------|
| 102.0 迁移分支 | `ModernPackUpgrades` 的 102.0 分支依次执行 `migrateIcicleRename` 与 `Shader102Upgrades.apply` | 已实现 |
| 冰锥旧模型/贴图 | 10 条完整 id 映射挪动模型与贴图（含 `.mcmeta`）并改写引用；目标已存在时删旧保新 | 已实现 |
| `text.fsh` | `Shader102Upgrades` 精确识别旧版双重累加片段后改写为雾后单次累加 | 已实现 |
| 格式目录 | `PackFormatHistory.FORMATS` 含 `102` | 已登记 |
| 转换上限 | `LAST_CLIENT_TARGET = PackFormat.of(97, 1)`（HEAD） | 高于 97.1 的目标被 `route` 拒绝；整体支持面上限，不是 102.0 特有 |
| 差异文档 | 本文档与索引行 | 已建立 |

### 5.2 已实现的迁移

**P0：冰锥改名（`ModernPackUpgrades` 的 102.0 分支 → `migrateIcicleRename`）**

1. 模型与贴图共用 10 条完整 id 映射（见 §2.1）；模型 `.json` 与贴图 `.png`（含 `.mcmeta` 侧车）逐个挪到新路径，目标已存在时删旧保新并告警（红线 13）。
2. 扫描 `assets/` 下全部 JSON，按精确 id 改写引用：只处理 `minecraft:` 或无前缀的 id，其他命名空间的 id 不动；blockstate 的 `model`、模型的 `parent`/`textures` 都走同一张表。精确匹配天然避开 `_base` 词序陷阱：`icicle_down_frustum_base` 只会命中 `icicle_base_frustum`。
3. 新增 `ModernFormat102UpgradeTest`（7 个用例）：完整改名（模型 + 贴图 + blockstate 引用）、目标冲突删旧保新、`_base` 前缀不串名、OIT 顺序改写、自定义着色器不动、只在 102 节点生效、无冰锥资源时不变。

**P1：`text.fsh` 的 OIT 顺序（`Shader102Upgrades`）**

只在文件包含旧版「先累加一次、雾后再累加一次」的精确片段时改写为雾后单次累加；改写后校验调用次数恰好减少匹配数，否则告警并保留原文件。不匹配的自定义着色器保持原样，不删除、不告警。

**P2：文档**。本文档、`docs/diff/README.md` 的 `101.0 → 102.0` 索引行与 `docs/research/migration-gaps.md` 的 102 行。

### 5.3 证据前置

- 改名表来自双端 JAR 的 `blockstates/icicle.json`、10 个模型文件与 5 张逐字节相同的贴图，不是从名字推测。
- `text.fsh` 的顺序来自双端文件原文 diff，宏与函数在 102.0 仍存在（可编译）。

## 6. 观察项

1. **官方说明与资产证据不一致**：06.md 对 102.0 只记录全景图更新，但 JAR 里还有冰锥改名与 `text.fsh` 调整；以 JAR 与补丁证据为准。
2. **`_base` 词序是这次改名的陷阱**：任何前缀式替换都会得到错误路径，必须用完整映射表。
3. **数据包 data 124 → 125**（1,561 个文件变化）不在本模组范围。
