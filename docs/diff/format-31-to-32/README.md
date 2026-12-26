# Format 31 → 32 源码级变更分析（1.20.5-pre3 → 1.20.5-pre4）

本文档基于反混淆源码补丁 [refer/diff/31-32.patch](../../../refer/diff/31-32.patch)（**3 个客户端类文件**，全部为修改，共 **49 行** diff、**3** 个 hunk、**12** 增 / **4** 删，新增文件 **0** 个、删除文件 **0** 个，全部位于 `net/minecraft/client/**`），结合 `1.20.5-pre3` / `1.20.5-pre4` 两个官方客户端 JAR 的 `version.json`、asset index 与 `assets/` 条目全量比对，以及本地 `26.4` 反编译源码的字体消费链核对，梳理资源包格式从 **Format 31**（`24w13a` ～ `1.20.5-pre3`）跃迁至 **Format 32**（`1.20.5-pre4` 起）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `1.20.5-pre3` → `1.20.5-pre4` 为锚点确认（[补丁 :45-46](../../../refer/diff/31-32.patch#L45-L46)）；两个 JAR 内 `version.json` 的 `pack_version.resource` 分别为 `31` 与 `32`（`data` 均为 `41`，`world_version` `3831` → `3832`）。*

**核心结论**

1. **本边界唯一的资源包语义变化，是 TTF `shift` 的取值范围从 `[-100, 100]` 放宽到 `[-512, 512]`，方向是放宽而非收紧**：任何在 31 能正常加载的 `font/*.json` 在 32 仍然合法，旧包不可能因此失效。因此该节点**不需要任何迁移**——不需要钳制、不需要重写、也不需要告警。字节码证据与消费链见 [truetype-shift-range.md](truetype-shift-range.md)。
2. **资产零变化**：两个快照指向**同一份** asset index（id `16`、sha1 `71370b87…`、446764 字节、`totalSize` 661525706）；两个客户端 JAR 内 `assets/` 下各 **8432** 个条目，逐条 CRC 比对**新增 0 / 删除 0 / 内容变更 0**。本边界不存在任何新增资源、路径改名，也就不存在需要按「无法消费即删」处理的死文件。
3. **`OptionInstance` 的滑条整数映射改写是纯 GUI 数学修正**（`toSliderValue` / `fromSliderValue`）：它只改变滑条像素位置与整数选项值的对应关系（如 GUI 缩放档位落在滑条的哪一格），不读写任何资源文件，对资源包零影响。
4. **其余一个文件只是版本锚点**：`ReportEnvironment` 把上报串从 `1.20.5-pre3` 改成 `1.20.5-pre4`。
5. **迁移实现对比：格式 32 的正确实现就是 pass-through（完整）**。节点 `32` 已收录进 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L59-L63) 没有 `case 32` ——本边界没有任何「旧包既有内容的定义方式发生变化」的项需要处理，dispatch 到该节点时工作副本原样通过（见 §4.1）。

---

## 1. 版本与格式跃迁事实（3 个文件全览）

按职责把 [refer/diff/31-32.patch](../../../refer/diff/31-32.patch) 的 **3** 个文件划分为互斥的 **3 组**（`1 + 1 + 1 = 3`），每组恰好一个文件：

| 组 | 文件 | hunk | 性质 |
| :--- | :--- | :--- | :--- |
| 资源包定义的解析层 | `gui/font/providers/TrueTypeGlyphProviderDefinition.java` | 1（[补丁 :29-37](../../../refer/diff/31-32.patch#L29-L37)） | **本边界唯一的资源包语义变化**：`Shift.CODEC` 的 `floatRange` 边界放宽 |
| GUI 交互 | `OptionInstance.java` | 1（[补丁 :4-24](../../../refer/diff/31-32.patch#L4-L24)） | 滑条整数映射重写，零资源包影响 |
| 版本锚点 | `multiplayer/chat/report/ReportEnvironment.java` | 1（[补丁 :41-47](../../../refer/diff/31-32.patch#L41-L47)） | 版本串 `1.20.5-pre3` → `1.20.5-pre4` |

### 1.1 两个快照的资产与版本比对

| 项目 | 1.20.5-pre3（format 31） | 1.20.5-pre4（format 32） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `f13f221d1a3fa1392265f9d7354c16733166e432` | `65c8e74e25a8c2e566188baa9090c0febd07b054` |
| `version.json` 的 `pack_version` | `resource 31` / `data 41`（`world_version` 3831） | `resource 32` / `data 41`（`world_version` 3832） |
| asset index | id `16`、sha1 `71370b87…`、446764 字节 | **完全相同**（同 id、同 sha1、同 size、同 totalSize） |
| JAR 内 `assets/` 条目数 | 8432 | 8432（**逐条 CRC 相同**） |
| `assets/` 新增 / 删除 / 变更 | — | **0 / 0 / 0** |
| 新增 / 删除的类文件 | — | 0 / 0（改名的只有混淆短名，见 §5.1） |

两个快照的资产目录**逐字节一致**，因此本边界的全部差异都在 Java 侧。

### 1.2 `Shift.CODEC` 的四代边界（字节码实测）

`TrueTypeGlyphProviderDefinition.Shift` 的 `CODEC` 在 1.20.5 的开发周期里被改动过三次，只有最后一次落在本边界：

| 版本 | 格式 | 字节码里的构造 | 有效范围 |
| :--- | :--- | :--- | :--- |
| `24w13a` / 1.20.5-pre1 | 31 | `Codec.FLOAT.listOf().comapFlatMap(…)`（`javap` 的 `static {}` 里无 `floatRange` 调用） | 无显式边界 |
| 1.20.5-pre2 | 31 | `Codec.floatRange(-100.0F, 100.0F).listOf()…` | `[-100, 100]` |
| 1.20.5-pre3 | 31 | 与 pre2 相同（`ldc -100.0f` / `ldc 100.0f`） | `[-100, 100]` |
| **1.20.5-pre4** | **32** | `Codec.floatRange(-512.0F, 512.0F).listOf()…`（`ldc -512.0f` / `ldc 512.0f`） | **`[-512, 512]`** |

pre3 的类是 `fki$a.class`、pre4 是 `fkj$a.class`；两者反编译后除常量池索引与混淆名外**逐条指令一致**，只有两处 `ldc` 的浮点常量不同——这就是本边界全部的资源包语义差异。

---

## 2. 变更分类与红线 12 判定

### 2.1 唯一的资源包语义变化：`shift` 范围放宽（判定不迁移）

| 项目 | 格式 31（1.20.5-pre3） | 格式 32（1.20.5-pre4） | 旧包覆写后的后果 |
| :--- | :--- | :--- | :--- |
| `Shift.CODEC` 边界 | `[-100, 100]` | `[-512, 512]` | 31 合法的值在 32 **全部**合法 |
| 越界写法 | 该 `font/*.json` 整体被拒 | 只有超过 `512` 才被拒 | 旧包不会因为这次改动失去合法性 |
| 定义字段 | `file` / `size` / `oversample` / `shift` / `skip` | **一字未动** | 无需改写 |

**为什么不迁移**：这是一次**单调放宽**。集合关系是 `[-100,100] ⊂ [-512,512]`，31 的合法输入集合是 32 的子集，所以「31 能加载的包」在 32 也一定能加载；不会出现「旧包合法、新版本拒绝」的情形，也就没有需要适配的定义变更。详细的单调性论证与一个具体反例（`shift: [0, 400]` 的包）见 [truetype-shift-range.md §4](truetype-shift-range.md)。

### 2.2 越界被拒的确切后果（26.4 核对）

| 层 | 文件 | 行为 |
| :--- | :--- | :--- |
| 单文件解码 | `gui/font/FontManager.java:241-265`（日志在 :261） | `loadResourceStack` 对**每份** `font/*.json` 单独 try/catch：`FontDefinitionFile.CODEC.parse(…).getOrThrow(JsonParseException::new)` 抛错时只 `LOGGER.warn("Unable to load font '{}' in {} in resourcepack: '{}'")` 并跳过**该文件**，同名字体的其他来源（原版、低优先级包）继续堆叠 |
| 提供器装配 | `gui/font/FontManager.java:164-174`（`safeLoad`） | 单个 provider 加载失败只 `LOGGER.warn("Failed to load builder {}, rejecting")`，其余 provider 照常 |
| 默认字体兜底 | `gui/font/FontManager.java:224-227`（抛错在 :226） | 只有在 `default` 字体**完全没有**任何 provider 时才 `throw new IllegalStateException("Default font failed to load")`；单个包越界不会触发 |

也就是说，作者把 `shift` 写到 `[-512,-100)` 或 `(100,512]` 时，表现是「这份字体定义整段失效、回退到原版/其他包」，而不是资源包被拒或游戏崩溃。这一点决定了**即使出现越界也不该由我们静默钳制**——钳制会永久改变作者的字形位置，而回退只是保留原版外观。

### 2.3 `OptionInstance` 滑条映射：零资源包影响

[补丁 :4-24](../../../refer/diff/31-32.patch#L4-L24) 把 `toSliderValue` / `fromSliderValue` 从线性 `Mth.map` 改成「整数档位居中 + 两端对齐」：

| 变化 | 旧实现 | 新实现 | 影响面 |
| :--- | :--- | :--- | :--- |
| `toSliderValue` | `Mth.map(v, min, max, 0, 1)` | 等于 `min` 返回 `0.0`、等于 `max` 返回 `1.0`，其余 `Mth.map(v + 0.5, min, max + 1, 0, 1)` | 滑条像素位置（每个整数档位居中） |
| `fromSliderValue` | `Mth.floor(Mth.map(d, 0, 1, min, max))` | `d >= 1.0` 时取 `0.99999F`，再 `Mth.floor(Mth.map(d, 0, 1, min, max + 1))` | 拖动后落到哪个整数档位（两端可达） |

`26.4` 的 `OptionInstance.java:391-408` 仍是这套写法，说明它在 1.20.5 之后没有回退。它只作用于 `IntRange`（GUI 缩放、模拟距离、生物上限之类）的滑条，**不读写任何资源文件**，因此不构成本边界的迁移项。

### 2.4 `ReportEnvironment`：纯锚点

[补丁 :45-46](../../../refer/diff/31-32.patch#L45-L46) 把 `stringBuilder.append("1.20.5-pre3")` 改成 `"1.20.5-pre4"`。它是聊天举报环境串里的一行，与资源包格式无关，只用来确认本补丁的版本边界。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁文件 |
| :--- | :--- | :--- |
| [truetype-shift-range.md](truetype-shift-range.md) | `Shift.CODEC` 四代边界的字节码证据、`shift` 在 `26.4` 的实际消费（`transformX = shiftX * oversample` / `FT_Set_Transform`）、越界被逐文件跳过的容错链、单调性论证与「为什么放宽方向不产生迁移职责」、以及项目侧不该做钳制/告警的理由 | `gui/font/providers/TrueTypeGlyphProviderDefinition.java` |

---

## 4. 迁移实现对比与结论

| 差异项 | 格式 31（1.20.5-pre3） | 格式 32（1.20.5-pre4） | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `31` | 节点 `32` | [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 已含 `32` | **已实现** |
| **节点分支** | 无 `case 31` | 无 `case 32` | [IntermediatePackUpgrades.apply](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L59-L63) 落到 `default: break;`，不改任何文件 | **完整（pass-through 即正确实现）**，论证见 §4.1 |
| **TTF `shift` 范围放宽** | `[-100, 100]` | `[-512, 512]` | 不处理 `font/*.json` | **完整（无需迁移）**：单调放宽，31 的合法集合是 32 的子集（§2.1） |
| **越界的作者字体** | 整份定义被跳过 | 超过 `512` 才被跳过 | 不处理、不钳制 | **完整**：钳制会永久改变字形位置且不可逆；原版的逐文件跳过才是最保守行为（§2.2） |
| **资产变化 / 死文件** | — | — | 无处理 | **完整（不存在）**：asset index 同一份、`assets/` 条目逐条相同（核心结论 2） |
| **`OptionInstance` 滑条 / `ReportEnvironment` 锚点** | — | — | 无处理 | **完整**：与资源包定义无关 |
| **单元测试** | — | — | 无新增用例 | **完整**：无新增迁移职责，理由见 §4.2 |

### 4.1 为什么「没有 `case 32`」就是完整实现

迁移框架的职责边界是「旧包**既有内容**在新版本中**定义方式发生变化**时的等价适配」（红线 12）。逐条对照本边界的三类变化：

1. **字段与路径没有变化**：`Shift` 仍然是 `[float, float]` 的两元素列表，`file` / `size` / `oversample` / `skip` 的字段名、缺省值、类型全部照旧——这次只换了**校验边界**，没有换定义；
2. **校验边界是放宽**：合法集合变大，旧包定义在新版本里仍然合法，「不需要改写」正是正确结果；
3. **没有新内容需要补齐、也没有死文件**：`assets/` 逐条一致，既没有新增精灵/模型/音效，也没有路径被取代。

三条同时成立 ⇒ 该节点对工作副本的正确操作是**什么都不做**。写一个空 `case 32: break;` 与不写它在行为上完全等价，因此保持 `switch` 的表面积（只登记真正有迁移职责的节点）更贴近实际语义，也避免后来者误以为 32 有特殊规则。

### 4.2 为什么没有新增单元测试

单元测试的价值是固定「有分支的规则」。节点 32 没有任何分支，新增一个「升级到 32 后文件逐字节不变」的用例只是在测试 for 循环不写盘，收益为零。若将来真的需要一条护栏，更有意义的是在已有的格式 24 TTF 相关用例旁边断言「`font/*.json` 在 24 → 32 全链路后逐字节不变且不产生任何警告」——但那属于 24 节点（引擎换后端）的语义，不该记在 32 头上。

`32` 的合法性由 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 收录保证（`knows` 只认这张表），路由相邻性由 [PackFormatHistoryTest](../../../core/src/test/java/top/syshub/viarp/convert/PackFormatHistoryTest.java) 的表驱动用例保证，与 31 的处理方式一致。

### 4.3 与前序节点的关系：31 是本区间唯一的「中间更严」点

格式 32 的边界比 31 **更宽**，但比 24 更**窄**：格式 ≤ 24 的 TTF `shift` 没有任何数值边界，31 一度收紧到 `[-100, 100]`，32 又放宽到 `[-512, 512]`。因此存在一类真实包：`shift: [0, 400]` 的旧包在 24 合法、在 31 会被整份跳过、在 32 又恢复。

这对项目有直接含义：**我们只在目标版本是最终版时才落盘**。一个格式 30 的包路由到 32 会依次经过节点 31 与 32，而这两个节点都不碰 `font/*.json`，所以最终产物的 `shift` 仍是作者写的 `400`，在 32 上正常加载。反过来说，如果当初在节点 31 做过「钳制到 100」或「越界就删除定义」，这类包会被**永久改坏且不可逆**——这是本条边界最值得记住的结论。

---

## 5. 观察项（不构成本边界迁移项）

1. **混淆短名整体平移不代表新增/删除类**：pre3 与 pre4 的 JAR 条目名几乎全不同（如 TTF 定义类 `fki` → `fkj`），这是混淆重排；按类文件内容特征（magic + 关键字符串）对齐后可确认两端类集合规模一致（23398 / 23401 个条目，差额来自混淆重命名而非功能增删）。
2. **`shift` 的量纲随后被 `oversample` 放大**：`26.4` 的 `com/mojang/blaze3d/font/TrueTypeGlyphProvider.java:51-64` 里 `transformX = shiftX * oversample`、`transformY = -shiftY * oversample`，再交给 `FreeType.FT_Set_Transform`。所以 `512` 的上限在 `oversample: 2` 时对应 1024 像素位移——这是**容差**问题，不是语义问题，也不改变「放宽即无需迁移」的结论。
3. **`Codec.floatRange` 同时拒绝 NaN**：`NaN` 与任何边界比较都为 `false`，因此在 pre2 之后 `shift` 写 `NaN` 也会被拒。两个方向都是「更严」，与本次放宽无关。
4. **与既有资料一致**：[resource-pack-versions/02.md](../../research/resource-pack-versions/02.md) 记录格式 32 的官方说明是「TTF 字形提供器中的 `shift` 现在被限制在 `[-512;512]`」；从 24w13a 的无边界状态回看，这个措辞说的是「加上了上限」，而本区间的实际变化是从 pre3 的 `[-100,100]` **放宽**。两种说法不冲突，但讨论迁移职责时必须以 pre3 → pre4 的实际方向为准。同一个文件 §1 也记了 24 / 26 / 32 三次 TTF 调整的先后关系。
5. **补丁统计**：49 行 / 3 个 hunk / 3 文件（0 增 0 删），`+12 / -4`。文件数与改动量都是目前所有已建文档的边界里最小的一档——这与「31 → 32 只是预发布版的收尾调整」相符。
