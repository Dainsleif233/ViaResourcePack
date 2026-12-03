# Format 41 → 42 源码级变更分析（1.21.2-pre2 → 1.21.2-pre3）

本文档基于反混淆源码补丁 [refer/diff/41-42.patch](../../../refer/diff/41-42.patch)（**4 个客户端类文件**：全部为修改，共 **66** 行 diff、**6** 个 hunk、**+7 / −6**），结合 `1.21.2-pre2` / `1.21.2-pre3` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 sha1 比对与逐类常量池精确 token 扫描，梳理资源包格式从 **Format 41** 跃迁至 **Format 42** 的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。这是本项目收录的**最小边界**：4 个文件里 2 个是纯逻辑、1 个是版本串、只剩 1 个碰资产。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"1.21.2-pre2"` → `"1.21.2-pre3"` 为锚点确认（[补丁 :62-63](../../../refer/diff/41-42.patch#L62-L63)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 41, data 57}` 与 `{resource 42, data 57}`（`world_version` `4074` → `4075`）。**Format 42 的首发版本就是 1.21.2-pre3**（[refer/pack-version-changes.txt:38](../../../refer/pack-version-changes.txt#L38)）。*

## 核心结论

1. **这是对旧包完全零语义影响的边界：唯一资产动作是新增 1 张 sprite，删除 0、变更 0。** `assets/` 全量差分只有 `textures/gui/sprites/container/bundle/slot_background.png`（24×24）一条新增，`reml` 与 `chgl` 都是空集。**没有任何旧资源在本边界失去消费者**，因此 pass-through 就是完整实现。
2. **唯一消费变更在 `ClientBundleTooltip`：新增一个槽位背景 sprite。** [补丁 :19-22](../../../refer/diff/41-42.patch#L19-L22) 加 `SLOT_BACKGROUND_SPRITE = ResourceLocation.withDefaultNamespace("container/bundle/slot_background")`，[:26-32](../../../refer/diff/41-42.patch#L26-L32) 把原先只画高亮背板的 `if (bl)` 补出 `else` 分支：高亮关闭时画 24×24 的槽位背景。这是 1.21.2 新增 bundle 预览 tooltip 的**补全**，不是旧 sprite 的改名。
3. **类常量池里的资源 id 集合一个都没变。** 1.21.2-pre2 与 1.21.2-pre3 的客户端类常量池资源路径集合都是 **1403** 条，`GONE` 与 `NEW` 均为空集。这是「零 B 类缺口」的字节码级证据：作者覆盖的任何 `textures/**` 在新版仍有同名消费方。
4. **另外两个文件与资产无关**：`SmithingScreen.hasRecipeError()` 从四行内联槽位判断改为委托 `SmithingMenu.hasRecipeError()`（[补丁 :7-12](../../../refer/diff/41-42.patch#L7-L12)）；`ServerList.set()` 把 `serverData2.name.equals(...)` 换成 `Objects.equals(...)`（[补丁 :50-51](../../../refer/diff/41-42.patch#L50-L51)）。都不读写资源文件。
5. **`bundle/slot_background.png` 属红线 12 的新增内容，不补齐。** 旧包不可能有这张图（1.21.1 的 bundle tooltip 是另一套 sprite），原版默认资源已提供，模组不应合成。
6. **必须说清快照内部关系：这是「快照内部升格式号」的边界。** 1.21.2-pre1→pre2 与 pre3→1.21.3 **都发生在 pack 41 / 42 内部**（pack 号不变），只有 pre2→pre3 这一步把 resource 从 41 抬到 42。若按「首发快照 = 边界终点」的直觉处理，会把 pre2 的 `models/item/generated.json` 改动错记到本边界（详见 §1.3）。

---

## 1. 版本与格式跃迁事实（4 个文件全览）

这 4 个文件无需分组，逐个列全（`+1/−4 + 3/−0 + 2/−1 + 1/−1 = +7/−6`）：

| 文件 | +/− | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| `client/gui/screens/inventory/tooltip/ClientBundleTooltip.java` | +3/−0 | 新增 `SLOT_BACKGROUND_SPRITE`，`if (bl)` 补 `else` 分支画 24×24 槽位背景 | **唯一**资产消费变更（新增 id，无旧 id 失效） |
| `client/gui/screens/inventory/SmithingScreen.java` | +1/−4 | `hasRecipeError()` 委托 `SmithingMenu.hasRecipeError()` | 无（纯逻辑） |
| `client/multiplayer/ServerList.java` | +2/−1 | `Objects.equals` 判空安全比较 | 无（纯逻辑） |
| `client/multiplayer/chat/report/ReportEnvironment.java` | +1/−1 | 版本串锚点 | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 1.21.2-pre2（format 41） | 1.21.2-pre3（format 42） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `ddce56810f6776f29638f519c06f129fd3b74038` | `01fed581af41d3dab1fd08f6b1534e9f7b3fc05a` |
| 客户端 JAR 大小 | 27838346 B | 27842479 B |
| `version.json` 的 `pack_version` | `resource 41` / `data 57`（`world_version` 4074） | `resource 42` / `data 57`（`world_version` 4075） |
| JAR 内 `assets/` 条目数 | 8689 | 8690 |
| `assets/` 新增 / 删除 / 变更 | — | **1 / 0 / 0** |
| 类常量池资源 id 条数 | 1403 | 1403（集合完全相同） |

> 关键：`reml = 0` 且 `chgl = 0` 是本边界最省力也最可靠的判定依据。**一个只剩新增、没有删除与变更的边界，不可能产生 B 类或 C 类缺口**——缺口的定义就是「旧素材失去消费者或语义被改」。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 1 | `textures/gui/sprites/container/bundle/slot_background.png`（24×24） | bundle 预览 tooltip 的槽位底图，`slot`/`slot_highlight_back`/`slot_highlight_front` 之外的新成员；红线 12 不补 |
| 删除 0 | — | 本边界无资产移除 |
| 变更 0 | — | 本边界无资产内容变化 |

### 1.3 快照内部关系（为什么本边界只有 4 个文件）

1.21.2 是**跨 4 个快照才升满两级格式号**的版本，本项目按 `pack_version` 声明切边界，于是 `41 → 42` 只切到最窄的那一刀：

| 相邻快照 | `pack_version` | `assets/` 差分 | 归属 |
| :--- | :--- | :--- | :--- |
| `24w40a` → `1.21.2-pre1` | **40 → 41** | +1（`hud/air_empty.png`）/ −0 / ~2 | 40→41 边界（见 [format-40-to-41](../format-40-to-41/README.md)） |
| `1.21.2-pre1` → `1.21.2-pre2` | 41 → 41（**同 pack**） | +1（`shaders/core/rendertype_armor_translucent.json`）/ −0 / ~2（`lang/en_us.json`、`models/item/generated.json` 加 `thirdperson_lefthand`/`firstperson_lefthand` 显示项） | 快照内部，不单独成边界 |
| `1.21.2-pre2` → `1.21.2-pre3` | **41 → 42** | +1（`container/bundle/slot_background.png`）/ −0 / ~0 | **本文档** |
| `1.21.2-pre3` → `1.21.3` | 42 → 42（**同 pack**） | +0 / −0 / ~1（`models/item/generated.json` **回滚**） | 快照内部，不单独成边界 |

**这个表有两个直接用途：**

- **不要为 1.21.2 拆四个边界。** 项目按 `PackFormatHistory.FORMATS` 的发行节点迁移，41 与 42 各点一次；pre1→pre2 与 pre3→1.21.3 的资产变化会被同一次迁移「顺带看见」，因而**不需要**单独的升级分支。
- **`rendertype_armor_translucent.json` 不要记到本边界。** 它出现在同 pack 的 pre1→pre2 里，按红线 12 是新程序、不补；把它写进 41→42 的变更清单会让读者以为 42 的格式号抬升由它引起。

另外，`models/item/generated.json` 的 `lefthand` 变体在 pre3 之后被**回滚**（1.21.3 的 sha1 与 `24w40a` 完全相同），说明它只是 `1.21.2` 快照期间的一次实验性改动，**不能当作 42 及以后版本的稳定契约**。任何「为 lefthand 生成等价模型」的迁移规则都会在 1.21.3 上产生错误结果，本模组因此不应基于它做任何推断。

---

## 2. 变更分类与红线 12 判定

### 2.1 A 类（跨命名空间解析结构变更）：无

补丁里唯一的 sprite id 是 `ResourceLocation.withDefaultNamespace("container/bundle/slot_background")`，命名空间写死 `minecraft`；不存在需要扫全命名空间的解析结构变化。

### 2.2 B 类（原版内容失去消费者）：无

| 候选 | 1.21.2-pre2 消费者 | 1.21.2-pre3 消费者 | 判定 |
| :--- | :--- | :--- | :--- |
| `container/bundle/slot.png` | `ClientBundleTooltip.Texture.SLOT` | 未改（本边界只加 `slot_background`，不动既有四条） | 仍被消费 |
| `container/bundle/slot_highlight_back.png` | `SLOT_HIGHLIGHT_BACK_SPRITE` | 未改（`if (bl)` 分支仍在画它） | 仍被消费 |
| `container/bundle/bundle_progressbar_{border,fill,full}.png` | 三个常量 | 未改 | 仍被消费 |

**判定：本边界没有任何「无法消费」的旧资产。** 判据不是「读代码确认」，而是 `reml = 0` + 常量池资源 id 集合 1403→1403 完全相等：没有任何字符串从代码里消失，也就不可能有 sprite 失去消费者。

### 2.3 C 类（能加载但静默失效）：无

`slot_background` 是**新增** id，旧包不提供它时由原版默认资源兜底，不存在「旧覆盖静默失效」。反过来，旧包若覆盖了 `container/bundle/` 目录下的既有四条，本边界一律不改名、不删除，继续生效。

### 2.4 零影响（其余 3 个文件）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `hasRecipeError()` 委托 | `SmithingScreen` | 判断逻辑下沉到 `SmithingMenu`，不读写 `assets/` |
| `Objects.equals` | `ServerList` | 服务器列表比较的判空安全，纯 Java |
| 版本串 | `ReportEnvironment` | 上报字符串 |

---

## 3. 子文档索引

本边界没有需要单独展开的子主题，全部内容收在本文件的 §1 与 §2：变更面只有一处资源包可见语义，其余文件为引擎重构或新内容，逐条判定已在 §2 的表格里给出。

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `container/bundle/slot_background.png` 新增 | 否（红线 12 新内容） | — | **零影响 / pass-through 即完整** |
| `ClientBundleTooltip` 新增 sprite id | 否（新增消费方，无旧 id 失效） | — | **零影响 / pass-through 即完整** |
| `SmithingScreen` / `ServerList` / 版本串 | 否 | — | pass-through 正确 |

当前实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60) 的 `apply` 在 [:64](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L64) 起 `switch (entered.major())`，case 列表里**没有 41**，落到 [:167](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L167) 的 `default`。节点 `41` 在 [PackFormatHistory.FORMATS](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 已登记，属可达节点。

### 4.1 为什么不建议给 `case 41` 加任何动作

本边界唯一「可写」的代码是「删/改 `container/bundle/*`」，而这三条判据都指向**不要动**：

- **有消费者**：`slot.png`、`slot_highlight_back.png`、三条 progressbar 在 1.21.2-pre3 的代码里逐个可查，不存在「无法消费」前提；
- **路径未变**：本边界没有任何 sprite 改名，删除只会让作者的 bundle tooltip 花屏（原版兜底贴图尺寸/分区不同）；
- **新增不补**：`slot_background.png` 是红线 12 明确排除的新内容，合成一张假图属于伪造原版素材。

与此对照，`docs/research/migration-gaps.md` 的既有条目都是「有具体文件失去消费者」或「有具体 ABI 改名」，本边界一条都不满足。**因此 41 节点保持无实现，是正确的完整实现，不应在缺口清单里登记。**

---

## 5. 观察项

1. **`pack_format` 的抬升幅度与资产变化量完全不成比例。** 66 行 diff、4 个文件、1 张新增 sprite 就能把 resource 从 41 抬到 42；反过来 40→41 的 39 文件 1774 行 diff 里也只有 1 张新增。**不能用补丁规模推断迁移工作量，也不能用「格式号升了」推断必然有缺口。**
2. **`reml = 0` 应当成为「零迁移」判定的第一道闸。** 缺口的定义是旧素材失去消费者；没有删除就没有失去。这条判据比逐类读代码快一个数量级，也比「读代码没看出问题」可靠。
3. **常量池资源 id 集合的「前后相等」比「有没有出现新字符串」更有信息量。** 本边界 1403→1403 且集合完全相等，直接排除了 B 类；若只统计「新增 id 1 个」，会漏掉「旧 id 是否同时消失」这一关键问题。
4. **同 pack 的快照改动会被迁移顺带覆盖，但也会污染边界归属。** 1.21.2-pre1→pre2 的 `rendertype_armor_translucent.json` 与 pre3→1.21.3 的 `generated.json` 回滚都在 41/42 内部；写文档时必须标注「不属本边界」，否则读者会把它们当成格式号抬升的原因。
5. **实验性改动会回滚，不能沉淀成迁移规则。** `models/item/generated.json` 的 lefthand 显示项在 pre2/pre3 出现、1.21.3 又退回与 `24w40a` 相同的 sha1。若当时据此生成迁移规则，发行版上就会输出错误模型——**「快照里出现过」不等于「发行版契约」**。
