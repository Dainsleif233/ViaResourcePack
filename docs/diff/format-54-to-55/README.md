# Format 54 → 55 源码级变更分析（25w10a → 1.21.5-pre1）

本文档基于反混淆源码补丁 [refer/diff/54-55.patch](../../../refer/diff/54-55.patch)（**30 个客户端类文件**：27 改 + 3 新增 + 0 删除，共 **2130 行** diff、**90** 个 hunk、**+772 / −430**），结合 `25w10a` / `1.21.5-pre1` 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量 sha1 比对与 JSON 结构差分，梳理资源包格式从 **Format 54**（`25w10a`）跃迁至 **Format 55**（`1.21.5-pre1` ～ `1.21.5`）的全部客户端源码与资产变化。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"25w10a"` → `"1.21.5-pre1"` 为锚点确认（[补丁 :425-426](../../../refer/diff/54-55.patch#L425-L426)，文件 diff 起点 [补丁 :418](../../../refer/diff/54-55.patch#L418)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 54, data 70}` 与 `{resource 55, data 70}`（`world_version` `4319` → `4320`）。Format 55 覆盖 `1.21.5-pre1` 到 `1.21.5` 正式版；两者之间只有 `lang/en_us.json` 与 `textures/entity/cold_cow.png` 两个资产变更，不构成独立边界。*

**核心结论**

1. **本边界对资源包零语义影响，pass-through 即完整实现**：整份补丁 `grep -c 'assets/'` = **0**，没有任何 `.png`、`.mcmeta`、`atlases/*.json`、`blockstates/`、`models/` 或 `shaders/` 路径被新增、删除或改名。全部 30 个文件都是渲染管线与实体渲染状态的内部重构。
2. **补丁的主体是「碰撞箱渲染状态」的引入**：新增 `HitboxRenderState`、`HitboxesRenderState`、`ServerHitboxesRenderState` 三个类（[补丁 :2081](../../../refer/diff/54-55.patch#L2081)、[:2095](../../../refer/diff/54-55.patch#L2095)、[:2106](../../../refer/diff/54-55.patch#L2106)），把 F3+B 碰撞箱从即时绘制改成状态对象；`EnderDragonRenderer` 新增 `extractAdditionalHitboxes` 遍历 `getSubEntities()`（[补丁 :1392-1438](../../../refer/diff/54-55.patch#L1392-L1438)）。这套机制不读资源包。
3. **三处 `renderModel` 调用由实例方法改静态方法**：`ItemFrameRenderer`（[补丁 :1917](../../../refer/diff/54-55.patch#L1917)）、`MushroomCowMushroomLayer`（[补丁 :2000](../../../refer/diff/54-55.patch#L2000)）、`SnowGolemHeadLayer`（[补丁 :2026](../../../refer/diff/54-55.patch#L2026)）把 `this.blockRenderer.getModelRenderer().renderModel(...)` 改为 `ModelBlockRenderer.renderModel(...)`。这只是把渲染器实例从调用链里摘掉，方块模型的 JSON 语义、UV 与面剔除规则都没变。
4. **资产层只有 5 个文件变更，全部是原版自身的模型/贴图重做**：`blockstates/leaf_litter.json`、`models/block/template_leaf_litter_2.json`、`template_leaf_litter_4.json`、`lang/en_us.json`、`textures/entity/cold_cow.png`。其中 `leaf_litter` 的变化（`segment_amount` 谓词收窄 + 面 UV/坐标调整）是**原版方块自己的模型重做**，不是旧包需要跟随的定义变更（见 §2.2）。
5. **项目零实现是正确的**：`IntermediatePackUpgrades` 的 `switch` 里**没有 `case 55`**，54→55 落到 `default` 分支（注释「其余发布节点未确认本类能安全执行的迁移」）——与补丁无 `assets/` 变更的事实完全一致。加一个空 `case 55` 只是噪音，不加更诚实。

---

## 1. 版本与格式跃迁事实（30 个文件全览）

按职责把 [refer/diff/54-55.patch](../../../refer/diff/54-55.patch) 的 **30** 个文件划分为互斥的 **4 组**（`17 + 3 + 6 + 4 = 30`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 渲染器与渲染分派 | 17 | `renderer/LevelRenderer`、`ViewArea`、`SkyRenderer`、`CloudRenderer`、`WorldBorderRenderer`、`LightTexture`、`PostPass`、`CubeMap`、`RenderType`、`block/BlockRenderDispatcher`、`block/ModelBlockRenderer`、`chunk/SectionRenderDispatcher`、`entity/EntityRenderDispatcher`、`EntityRenderer`、`LivingEntityRenderer`、`ItemFrameRenderer`、`entity/state/EntityRenderState` | 无 |
| 碰撞箱渲染状态（新增） | 3 | `entity/state/HitboxRenderState.java`、`HitboxesRenderState.java`、`ServerHitboxesRenderState.java` | 无 |
| 实体渲染层与调试 | 6 | `entity/EnderDragonRenderer`、`entity/layers/MushroomCowMushroomLayer`、`SnowGolemHeadLayer`、`gui/components/DebugScreenOverlay`、`multiplayer/MultiPlayerGameMode`、`multiplayer/ClientConfigurationPacketListenerImpl` | 无 |
| 客户端主干与锚点 | 4 | `Minecraft`、`data/models/BlockModelGenerators`、`ClientPacketListener`、`report/ReportEnvironment` | 无（`BlockModelGenerators` 的改动是新增方块生成器方法的调用顺序，不产出资源包可见差异） |

> 补丁只覆盖 `net/minecraft/client/**`（30 个文件前缀全部是 `net/minecraft/client/`）。**新增 3 个类、删除 0 个**，是本批四个边界里唯一「只增不删」的一档。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w10a（format 54） | 1.21.5-pre1（format 55） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `77fd403d0e8e091571f914891ec359db196a4252` | `8b708817d1997e46bcdd03bdf106533d05ff1bfa` |
| 客户端 JAR 大小 | 28912878 B | 28982760 B |
| `version.json` 的 `pack_version` | `resource 54` / `data 70`（`world_version` 4319） | `resource 55` / `data 70`（`world_version` 4320） |
| JAR 条目总数 | 25919 | 25954 |
| JAR 内 `assets/` 条目数 | 9581 | 9581（**数量不变**） |
| `assets/` 新增 / 删除 / 变更 | — | **0 / 0 / 5** |
| `shaders/` 清单 | 86 个 | 86 个（**零差异**） |
| `post_effect/` 清单 | 6 个 | 6 个（**零差异**） |
| `atlases/` 清单 | 14 个 | 14 个（**零差异**） |
| `font/` 清单 | 与 55 相同 | 与 54 相同 |

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 | 无 | — |
| 删除 | 无 | — |
| 变更 2（`models/block/`） | `template_leaf_litter_2.json`、`template_leaf_litter_4.json` | 元素 `from`/`to` 与面 `uv` 调整，见 §2.2 |
| 变更 1（`blockstates/`） | `leaf_litter.json` | `segment_amount` 谓词收窄 + 为 1 的朝向补 variant，见 §2.2 |
| 变更 1（`textures/entity/`） | `cold_cow.png` | 纯像素微调，尺寸不变，无结构变更 |
| 变更 1（`lang/`） | `lang/en_us.json` | 原版文案 |

---

## 2. 变更分类与红线 12 判定

### 2.1 零影响：全部类文件改动

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 新增碰撞箱渲染状态 | `HitboxRenderState` / `HitboxesRenderState` / `ServerHitboxesRenderState` | 只承载 F3+B 调试框的坐标与颜色，不读任何资源 |
| 龙的多段碰撞箱 | `EnderDragonRenderer.extractAdditionalHitboxes` | 逐 `EnderDragonPart` 算 AABB，纯几何 |
| `renderModel` 静态化 | `ItemFrameRenderer` / `MushroomCowMushroomLayer` / `SnowGolemHeadLayer` | 方块模型 JSON 的字段、UV 与剔除规则未变，只是不再经 `BlockRenderDispatcher.getModelRenderer()` |
| `getQuadVertexBuffer` 去参 | `LightTexture` / `PostPass` | 调试标签参数移除，与 54 的同类改动同源 |
| `CubeMap` 索引数量 | `CubeMap` | `getBuffer(6)` → `getBuffer(36)`，绘制索引 |
| 渲染状态字段搬迁 | `LevelRenderer` / `ViewArea` / `EntityRenderDispatcher` / `EntityRenderer` / `LivingEntityRenderer` / `EntityRenderState` / `SkyRenderer` / `CloudRenderer` / `WorldBorderRenderer` / `SectionRenderDispatcher` | Java 侧状态对象重排，不涉及 `assets/` |
| 调试屏与游戏模式 | `DebugScreenOverlay` / `MultiPlayerGameMode` / `ClientConfigurationPacketListenerImpl` / `ClientPacketListener` / `Minecraft` | 客户端交互逻辑 |
| 模型生成器调用顺序 | `data/models/BlockModelGenerators` | 数据生成器（`runData`）侧，产出的 JSON 与 54 无差 |

**实测佐证**：对两个 JAR 的 `assets/minecraft/shaders/`、`post_effect/`、`atlases/`、`font/` 四个前缀做了清单与内容双重差分，结果为**全部零差异**（86/86、6/6、14/14、font 同集同内容）。

### 2.2 原版内容重做：`leaf_litter` 的模型与方块状态

| 文件 | 25w10a | 1.21.5-pre1 |
| :--- | :--- | :--- |
| `blockstates/leaf_litter.json` | 4 个朝向 × 4 段（`segment_amount` 取值 `1`/`2\|3\|4`/`3\|4` 等） | 4 个朝向各**新增**一条 `segment_amount: "1"`；原 `"2\|3\|4"` 收窄为 `"2\|3"`，原 `"3\|4"` 收窄为 `"3"` |
| `models/block/template_leaf_litter_2.json` | `from [0,0.25,8]` → `to [8,0.25,16]`；`up.uv [0,8,8,16]`、`down.uv [0,16,8,8]` | `from [0,0.25,0]` → `to [8,0.25,16]`；`up.uv [0,0,8,16]`、`down.uv [0,16,8,0]` |
| `models/block/template_leaf_litter_4.json` | `from [8,0.25,0]` → `to [16,0.25,8]`；`up.uv [8,0,16,8]`、`down.uv [8,8,16,0]` | `from [0,0.25,0]` → `to [16,0.25,16]`；`up.uv [0,0,16,16]`、`down.uv [0,16,16,0]` |

**判定：无需迁移。** 这是**原版叶子堆方块自己**的模型与状态重做（第 2/4 段模板从半张贴图改为整张贴图的局部取样），不是「旧资源包的定义方式变了」。旧包若完整覆写 `blockstates/leaf_litter.json` 或 `models/block/template_leaf_litter_*.json`，它会按作者的版本渲染（作者既然整体覆写，就接管了这套几何）；若只覆写 `textures/block/leaf_litter.png`，UV 由原版模板决定，作者无需跟随。两种情况都不存在「旧写法在新版失效」的情形。

> 判别依据：本边界的 `leaf_litter` 变化**只发生在原版自己的资产里**，且没有配套的「路径改名 / 字段改名 / 引用体系变化」。按红线 12，原版新增或重做内容一律不迁移。

### 2.3 其余资产

- `textures/entity/cold_cow.png`：像素微调，尺寸不变。原版美术。
- `lang/en_us.json`：原版文案。
- `1.21.5-pre1` → `1.21.5` 正式版：只有 `lang/en_us.json` 与 `textures/entity/cold_cow.png` 两个变更，同属原版内容，不构成独立边界。

---

## 3. 子文档索引

本边界对资源包零语义影响，全部判定已由 §1.2 与 §2 覆盖，不设子文档。

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 碰撞箱渲染状态新增（3 类） | 否（调试渲染，不读资源） | — | pass-through 正确 |
| `renderModel` 静态化（3 处） | 否（模型 JSON 语义不变） | — | pass-through 正确 |
| 渲染状态字段搬迁（17 类） | 否 | — | pass-through 正确 |
| `leaf_litter` 模型/状态重做 | 否（原版内容重做，红线 12） | — | pass-through 正确 |
| `cold_cow.png` / `lang/en_us.json` | 否（原版内容） | — | pass-through 正确 |

**当前实现**：[IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L163) 的 `switch (entered.major())` 只列到 `case 18 … case 60` 中的既有节点，**没有 `case 55`**；54→55 落到 `default` 分支（[:159-162](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159-L162)），即工作副本原样输出、只提升 `pack_format`。**这与补丁中 `assets/` 零变更的事实一致，是正确的零实现。**

### 4.1 为什么「不加空 case」比「加空 case」更好

判据来自代码里已有的惯例：这个 `switch` 的空分支只用于**已确认需要留痕的 A 类新增节点**（如 `case 24` 里 TTF 字体 STB→FreeType 的注释「是引擎内部变更…保留原样不告警」），而不是给每个跃迁都占位。`default` 分支的注释已经明确声明「其余发布节点未确认本类能安全执行的迁移；不是完整的语义覆盖声明」——本边界的实际情况是「已确认无需迁移」，与「未确认」不同，但两者的执行结果相同（不做任何改动）。

若将来要为它留痕，正确的做法是在 `case 55` 里写一条注释说明「无 `assets/` 变更，pass-through」，而不是调用任何迁移方法——但那是文档职责（本文），不是代码职责。当前不加 `case 55` 不构成缺口。

---

## 5. 观察项

1. **本边界是本批四个边界里唯一「补丁体积大但资源包影响为零」的一档**：2130 行、90 个 hunk、30 个文件，看上去是中等规模的改动，但 `grep -c 'assets/'` 为 **0**。体积与影响面完全脱钩，判定必须靠「补丁里是否出现资源路径」这一条硬探针，而不是靠 diff 行数或文件数猜测。
2. **`leaf_litter` 容易被误判为「需要迁移」**：它同时改动了 `blockstates/`、`models/block/` 与（在相邻的 55→56 边界）贴图，形态很像「定义变更」。区分点在于：**变化全部发生在原版自己的资产内部，没有路径改名、没有字段改名、没有引用体系变化**，旧包要么整体覆写（自行接管）、要么只覆写贴图（随原版 UV），两者都不会「写了但不生效」。这与 52→53 的 `leaf_litter`（彩色稿→灰稿 + 新增 `tintindex`，改变的是**颜色空间约定**）性质完全不同，不可混为一谈。
3. **本边界与 55→56 必须分开处理**：55→56 的 GUI 渲染状态重构（`GuiRenderState` 体系）与本边界的实体渲染状态重构是**同一轮重构的两个阶段**，但只有 55→56 涉及资源语义（title 边车删除、`texture.blur` 消费点移除）。把两个边界合并会导致本边界的「零影响」判定被后续形态污染。
4. **项目对本边界没有任何告警输出**：`default` 分支静默通过。这在「零影响」前提下是正确的——给不需要迁移的包发警告只会制造噪音。但如果将来发现本边界其实有遗漏项，由于没有任何诊断日志，排查会比较困难；建议在文档层（本文 §2）保留完整的探针结论，作为「曾经确认过」的证据。
