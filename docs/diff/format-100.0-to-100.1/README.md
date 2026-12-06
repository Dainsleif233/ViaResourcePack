# 格式 100.0 → 100.1（26.4-snapshot-3 → 26.4-snapshot-4）

> **证据基准**
> - 源码补丁：`refer/diff/100.0-100.1.patch`，4,567 行、73 个文件（68 改 + 4 增 + 1 删）、179 个 hunk、+1288/−1296；全部位于 `net/minecraft/client/**`，不含任何 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR（官方 version manifest，sha1 与大小已核对）：26.4-snapshot-3 `96611d3cbefeae43527552fd008a7031b6f46e71`（41,918,883 字节）、26.4-snapshot-4 `ac783fa45b137dd545c7ffb76bbd595ea85fda0a`（41,947,724 字节）。二者 `version.json` 的 `pack_version`：100.0 = resource 100.0 / data 123.0（world 5122），100.1 = resource 100.1 / data 124.0（world 5124）；版本锚定不是推断。
> - `assets/` 全量差分（逐条目 sha1）：11660 → 11671 个文件，**新增 11、删除 0、内容变化 4**。
> - 官方变更说明：`docs/research/resource-pack-versions/06.md:48`（100.1，称「仅提升格式号」；下面的 JAR 证据显示还有新增方块与音乐盒模型调整，但没有需要迁移的契约变化）。

## 核心结论

1. **100.1 没有资源包迁移需求**：没有任何路径改名或删除，没有字段/Schema 变化，也没有旧文件失去消费者。当前实现的 100.1 节点是 pass-through（`ModernPackUpgrades` 没有 `major == 100 && minor == 1` 分支），这是正确的。
2. **资产变化只有「增」与「改」**：新增脆弱冰方块（brittle_ice）的 blockstate、物品定义、4 个方块模型、4 张贴图与音乐盒底面贴图；内容变化的是音乐盒模型（`cube_top` → `cube_bottom_top`）、音乐盒侧面/顶面贴图与 `lang/en_us.json`。按红线 12/13 均不迁移。
3. **源码补丁是客户端内部重构**：抽出客户端注册表（`BuiltInClientRegistries` / `ClientRegistries`），重写粒子提供器与声音实例的解析，删除 `gui/font/TextFieldHelper`（并入 `EditBox`），并调整若干 GUI/输入类。没有改变资源包文件的读取格式。
4. **数据包 data 123 → 124 不在本模组范围**（只转换资源包）。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `100.0` → `100.1`（26.4-snapshot-3 → 26.4-snapshot-4） |
| 资源 / 数据格式 | resource 100.0 → 100.1；data 123.0 → 124.0 |
| 补丁规模 | 73 文件 / 179 hunk / +1288−1296 |
| 文件分组 | GUI 37、渲染 10、声音 6、资源/声音 4、多人 3、客户端注册表 3、粒子 2、输入 2、根 4（`Camera`、`ClientBootstrap`、`Minecraft`、`MouseHandler`）、玩家 1、数据生成 1 |
| 新增 | `core/registries/{BuiltInClientRegistries,ClientRegistries,package-info}.java`、`gui/screens/inventory/JukeboxScreen.java` |
| 删除 | `gui/font/TextFieldHelper.java`（文本编辑逻辑并入 `gui/components/EditBox`） |

JAR 条目数 33274 → 33313：assets 11660 → 11671、data 10103 → 10116（+14 −1 ~1605）、class 11504 → 11519（+25 −10 ~446）；`META-INF` 签名与 `version.json` 之外没有其他变化。

## 2. 资源包可见的资产变化

### 2.1 新增（红线 12：不处理）

| 路径 | 数量 |
|------|-----:|
| `blockstates/brittle_ice.json`、`items/brittle_ice.json` | 2 |
| `models/block/brittle_ice_{0,1,2,3}.json` | 4 |
| `textures/block/brittle_ice_{0,1,2,3}.png` | 4 |
| `textures/block/jukebox_bottom.png` | 1 |

脆弱冰是 100.1 新增的方块，旧包不可能包含它；音乐盒底面贴图是配合模型改动新增的纹理变量目标。

### 2.2 内容变化（红线 13：改，但不迁移）

- **`models/block/jukebox.json`**：parent 从 `minecraft:block/cube_top` 改为 `minecraft:block/cube_bottom_top`，`textures` 增加 `bottom: minecraft:block/jukebox_bottom`。`cube_top` 在 100.1 的 JAR 中仍然存在，旧包覆写该模型时 parent 依然可以解析，不会加载失败；模型是作者自包含的定义，补上 `bottom` 等于替作者新增内容（红线 12），所以不迁移。
- **`textures/block/jukebox_side.png`、`jukebox_top.png`**：同路径美术更新（尺寸不变）。按一贯做法不迁移美术。
- **`lang/en_us.json`**：键 8651 → 8657（+6、−0），4 个值修正文案（`%s fps` → `%s FPS` 等）。没有删除键，不需要迁移。

## 3. 源码变化对资源包的影响

| 区域 | 变化 | 资源包影响 |
|------|------|------------|
| `core/registries` | 新增客户端注册表：方块实体渲染器、调试屏幕条目、实体渲染器、菜单界面、粒子提供器 | 无：代码侧注册表，不来自数据文件 |
| `particle/ParticleResources` | 粒子提供器改为按 `ResourceKey` 注册；`particles/*.json` 仍按 `textures` 列表读取 | 无：JSON 结构未变 |
| `resources/sounds/*` | `SoundInstance` 的解析改为 `resolveAndSelectSound`；`SoundEventRegistration.getSubtitle()` 返回 `Component` | 无：`sounds.json` 的 `subtitle` 仍是字符串 |
| `renderer/block/FluidStateModelSet` | 去掉 `FLOWING_WATER`/`FLOWING_LAVA` 的别名条目 | 无：内部 map 查找 |
| `gui/screens/packs/*` | `PackSelectionScreen` 改用 `ContentValidationException`；重写鼠标处理 | 无：包选择界面交互 |
| `gui/font/TextFieldHelper` | 删除，编辑逻辑并入 `EditBox` | 无 |
| `data/models/BlockModelGenerators` | 生成 brittle_ice 与 `CUBE_BOTTOM_TOP` 音乐盒模型 | 无：数据生成器，解释了 §2 的资产 |

## 4. 红线判定汇总

| 变化 | 类别 | 判定 |
|------|------|------|
| brittle_ice 方块与音乐盒底面贴图 | 增 | 不处理（红线 12） |
| 音乐盒模型 parent / `bottom` 变量 | 改（模型内容） | 不迁移：旧 parent 仍存在，补变量等于伪造新增内容 |
| 音乐盒侧面/顶面贴图 | 改（美术） | 不迁移 |
| `lang/en_us.json` | 增 / 改（文案） | 不迁移：没有删除键 |
| 数据包 data 123 → 124 | 数据侧 | 不在本模组范围 |

## 5. 当前实现分析

| 项 | 现状 | 状态 |
|----|------|------|
| 100.1 迁移分支 | `ModernPackUpgrades` 没有 `major == 100 && minor == 1` 分支，走 pass-through | 正确：没有需要迁移的变化 |
| 格式目录 | `PackFormatHistory.FORMATS` 含 `100.1` | 已登记 |
| 转换上限 | `LAST_CLIENT_TARGET = PackFormat.of(97, 1)`（HEAD） | 高于 97.1 的目标当前会被 `route` 拒绝；这是整体的支持面上限，不是 100.1 特有的缺口。上限提高后 100.1 无需任何代码改动 |
| 着色器边界诊断 | `ShaderBoundaryDiagnostics.inspect` 只检查 85 / 96 | 100.1 没有着色器变化，无需新增检查 |
| 差异文档 | 本文档与 `docs/diff/README.md` 的索引行 | 本轮补齐 |

## 6. 完善方案

- **P0 / P1：无**。100.1 不需要迁移规则，也不需要新增测试（没有代码路径）。
- **P2：文档**。本文档 + `docs/diff/README.md` 的 `100.0 → 100.1` 索引行。
- 若要继续推进 100.1 之后的节点，需要先决定是否把 `LAST_CLIENT_TARGET` 推到 26.4；那是整体支持面决策，不属于本节点。

## 7. 观察项

1. **官方说明与 JAR 证据不完全一致**：06.md 说 100.1「仅提升格式号」，但 JAR 里新增了脆弱冰并改了音乐盒模型/贴图；这些都不需要迁移，结论不变。
2. **音乐盒的 `cube_top` 已无原版消费者**：100.1 里没有任何模型再引用它，但文件仍在。按红线 14 不为未来版本预判；如果将来原版删除该模板，再由那个节点处理。
3. **data 124.0 的 1605 个数据文件变化**不在本模组范围。
