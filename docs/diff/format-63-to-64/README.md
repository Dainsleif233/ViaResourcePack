# Format 63 → 64 源码级变更分析（1.21.7-rc1 → 1.21.7-rc2）

本文档基于反混淆源码补丁 [refer/diff/63-64.patch](../../../refer/diff/63-64.patch)（**1 个客户端类文件**：1 改、**0 新增、0 删除**，共 **12 行** diff、**1** 个 hunk、**+1 / −1**），结合 `1.21.7-rc1` / `1.21.7-rc2` 两个官方客户端 JAR 的 `version.json` 与 JAR 内 `assets/` 条目全量 sha1 比对，梳理资源包格式从 **Format 63**（`1.21.6-pre1` ～ `1.21.7-rc1`）跃迁至 **Format 64**（`1.21.7-rc2` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"1.21.7 Release Candidate 1"` → `"1.21.7 Release Candidate 2"` 为锚点确认（[补丁 :8-9](../../../refer/diff/63-64.patch#L8-L9)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 63, data 80}` 与 `{resource 64, data 81}`（`world_version` `4436` → `4437`）。边界的版本对照见 [refer/pack-version-changes.txt:60](../../../refer/pack-version-changes.txt#L60)。*

**核心结论**

1. **这是本项目全部格式边里补丁最小的一条：12 行、1 个文件、1 个 hunk、+1/−1，且唯一改动是上报版本串字符串。** 除 `ReportEnvironment.getClientVersion()` 里的 `"1.21.7 Release Candidate 1"` → `"1.21.7 Release Candidate 2"` 外，没有任何 Java 代码变动。
2. **`assets/` 零差异**：9732 → 9732 条，**新增 0、删除 0、修改 0**。逐条 sha1 全量比对的结果是空集，不是「差异很小」而是「完全没有差异」。
3. **本边界对资源包是零语义变化：pass-through 即完整实现。** 资源包只声明 `pack_format`，而格式号从 63 涨到 64 的原因与资源内容无关——它是 RC 阶段每次重新打包时随 `version.json` 一起递增的版本标记。
4. **补丁的真实主题是「RC2 报告版本串修复」**：`ReportEnvironment.getClientVersion()` 生成的是**崩溃/举报报告里记录的客户端版本**。RC1 的构建把它硬编码成 `Release Candidate 1`，RC2 重新打包时改成 `Release Candidate 2`，以保证玩家提交的报告能对上正确的构建号。
5. **迁移实现侧：节点 `64` 在 [IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159-L161) 里没有 `case`，走 `default` 空分支**，这是「不需要任何文件改写」的正确表达。
6. **注意区分「格式边」与「快照推进」**：`1.21.6-pre1`（resource 63 / data 79）到 `1.21.7-rc1`（resource **63** / data 80）之间**资源格式号没变**，却有 4 个新增资产与 2 个修改。那一段不属于本边界的补丁范围，但会真实影响旧包，见本文件附录 A。

---

## 1. 版本与格式跃迁事实（1 个文件全览）

补丁的**全部内容**是 1 个 hunk：

```text
diff --git a/net/minecraft/client/multiplayer/chat/report/ReportEnvironment.java b/...  (:1)
@@ -41,7 +41,7 @@                                                            (:4)
-      stringBuilder.append("1.21.7 Release Candidate 1");        (:8)
+      stringBuilder.append("1.21.7 Release Candidate 2");        (:9)
```

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 举报/崩溃报告 | 1 | `client/multiplayer/chat/report/ReportEnvironment.java` —— `getClientVersion()` 的版本串 | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 1.21.7-rc1（format 63） | 1.21.7-rc2（format 64） |
| :--- | :--- | :--- |
| `version.json` `pack_version` | `{resource 63, data 80}` | `{resource 64, data 81}` |
| `world_version` | `4436` | `4437` |
| 构建日期 | 2025-06-25 | 2025-06-26 |
| 客户端 JAR 字节数 | 29522539 | 29522966（+427 字节，全部来自 `version.json` 与类常量池里的新版本串） |
| JAR 整体 sha1 | `fe914f4f60698ca4e494af61b24a94ed1b341a63` | `815969764933fcd1a8ccb80308f05d0c965d8f06` |
| `assets/` 条目数 | 9732 | 9732（**+0 / −0 / 改 0**） |
| `lang/en_us.json` 键数 | 7392 | 7392（两份文件**逐字节相同**） |
| `assets/minecraft/atlases/*.json` | 13 | 13（同集、同名、逐字节相同） |
| `assets/minecraft/shaders/` 条目 | 94（`*.json` **0**） | 94（`*.json` **0**） |
| `textures/environment/clouds.png` | 256×256 grayscale | **逐字节相同** |

### 1.2 `assets/` 逐条差分明细

**空集。** 对两个 JAR 的 `assets/` 全量条目（9732 条）逐条计算 sha1，新增 0、删除 0、内容变化 0：

| 类别 | 条目数 | 结果 |
| :--- | :--- | :--- |
| `assets/**` 合计 | 9732 | 全部一致 |
| 其中 JSON（`blockstates`/`models`/`items`/`atlases`/`lang`/`font`/`particles`/`equipment`/`post_effect` 等） | 全量 | 全部一致 |
| 其中 PNG | 全量 | 全部一致 |
| 其中 GLSL（`shaders/**`） | 94 | 全部一致 |

> 数据侧（`data/`）有约 1205 个 `.nbt` 条目的字节变化，属结构性文件重存（`world_version` 递增导致区块/结构格式版本字段刷新），与资源包迁移完全无关，不列入本文档。

---

## 2. 变更分类与红线 12 判定

### 2.1 唯一的代码变更：上报版本串（零影响）

`ReportEnvironment.getClientVersion()` 返回的字符串会被写进崩溃报告与聊天举报附带的客户端信息。RC2 把它从 `Release Candidate 1` 改成 `Release Candidate 2`，**目的只是让报告能标识正确的构建**，不影响任何资源加载路径。

**判定：零影响。** 该字段不读任何资源文件，也不参与任何资源包格式判定。

### 2.2 `pack_format` 63 → 64 本身需要迁移（框架已实现）

资源包侧唯一需要改的是 `pack.mcmeta` 里的 `pack_format`：声明 63 的包在 1.21.7-rc2 上会被视为「为旧格式构建」。但这一步**不是节点级 `case` 的职责**：

- [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L47-L56) 按 [PackFormatHistory.route](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L45-L52) 逐节点推进；
- 全部节点走完后，用 `migrated.withProjectedOverlays(target)` 一次性写回**目标**格式（[ResourcePackUpgrader.java:62-66](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L62-L66)）。

因此节点 `64` 不需要（也不应该）单独处理 `pack.mcmeta`。

**判定：已实现（框架统一改写，非节点级 `case`）。**

### 2.3 B 类候选核查：有没有旧文件失去消费者？

**没有。** 目标版本（1.21.7-rc2）与源版本（1.21.7-rc1）的 `assets/` 逐字节相同，所有路径的消费者集合完全一致。这是四个边界里唯一**可以断言「零 B 类候选」而无需逐项列举**的一条——因为差集本身为空。

---

## 3. 子文档索引

**本边界不设子文档。** 补丁只有 12 行、1 个文件、1 处字符串替换，`assets/` 差集为空；全部结论已在本文件内讲完，拆子文档没有任何可承载的内容。

跨边界的相关线索：

- Format 63 期内的快照推进（`1.21.6-pre1` → `1.21.7-rc1`）：见本文件附录 A。
- Format 63 的格式边本身（`25w21a` → `1.21.6-pre1`）：见 [62 → 63](../format-62-to-63/README.md)。

---

## 4. 迁移实现对比与结论

节点 `64` 在 [PackFormatHistory.FORMATS](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24) 内（`... 62 63 64 65 65.1 ...`），由 [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L47-L56) 逐节点推进后交 [IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60-L64)。

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `ReportEnvironment.getClientVersion()` 版本串 | 否 | 节点 `64` 无 `case` | 零影响/pass-through 即完整 |
| `assets/**` 零差异（9732 条全等） | 否 | 无 `case` | 零影响/pass-through 即完整 |
| `pack.mcmeta` 的 `pack_format` 63 → 64 | **是** | [ResourcePackUpgrader](../../../src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L62-L66) 路线结束后统一写回目标格式 | 已实现（框架统一改写，非节点级 `case`） |

### 4.1 这个边界对「迁移完整性」的评估价值

它提供了一个**干净的对照组**：当 `pack_format` 递增而资源侧零变化时，一个正确的实现应当只做「改格式号」这一件事。本项目的节点 `64` 空操作 + 框架统一改写 `pack.mcmeta`，恰好就是这个最小行为；没有任何额外文件被删除、生成或改写。若某天这里出现「为了对齐新版而改动资源」的行为，反倒说明迁移逻辑越界了。

---

## 5. 观察项

1. **`pack_format` 63 → 64 不是「资源定义变更」而是「构建重新发布」**。RC1 与 RC2 之间没有内容更新，格式号却涨了——这说明 `pack_format` 与资源语义之间不是一一对应关系，不能用「格式号变了」去反推「有资源要迁移」。
2. **判断「是否需要迁移」的正确依据始终是 `assets/` 差集与消费者路径**，不是补丁规模也不是格式号。本边界两项都指向「无」。
3. **`data/` 侧约 1205 个 `.nbt` 变化是 `world_version` 递增的副产物**，不是资源包问题。本项目按红线和设计只处理资源侧（`assets/**`），数据包迁移不在职责内。
4. **`1.21.6-pre1` → `1.21.7-rc1` 的快照推进容易被误当作本边界内容**：那一段资源格式号仍是 63，却带来了新唱片与一张新画。若把它们记到 63→64 的账上，会得出「63→64 有 4 个新增资产」的错误结论——实际上 63→64 的 `assets/` 差集为空。见附录 A。

---

## 附录 A：Format 63 期内的快照推进（1.21.6-pre1 → 1.21.7-rc1）

> 这一段**不属于** 63 → 64 这条格式边（补丁 [63-64.patch](../../../refer/diff/63-64.patch) 不含它），但它发生在 Format 63 的有效期内，且确实带来资产变化，故单列说明，避免与正文混淆。

| 项目 | 1.21.6-pre1 | 1.21.7-rc1 |
| :--- | :--- | :--- |
| 资源格式 | 63 | **63**（未变） |
| 数据格式 | 79 | 80 |
| `world_version` | 4430 | 4436 |
| `assets/` 条目数 | 9728 | 9732（**+4 / −0 / 改 2**） |

**新增 4 条（全部是新版本新内容，红线 12 不迁移）**

| 类别 | 条目 |
| :--- | :--- |
| 新唱片 | `items/music_disc_lava_chicken.json`、`models/item/music_disc_lava_chicken.json`、`textures/item/music_disc_lava_chicken.png` |
| 新画 | `textures/painting/dennis.png` |

**修改 2 条**

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 语言 | `lang/en_us.json` | 7386 → 7392 键，纯新增 |
| 精灵边车 | `textures/gui/sprites/icon/music_notes.png.mcmeta` | 新唱片的图标复用同一主图，边车（`gui` 缩放参数）被调整 |

**判定：与 63 → 64 同结论——零语义变化，pass-through 即完整。** 新增条目属红线 12；`.mcmeta` 只调 GUI 缩放参数，不涉及图集收录或 Sprite 语义。由于资源格式号未变，本项目不会为这一段单独触发任何节点，也就不存在「漏迁移」的问题。
