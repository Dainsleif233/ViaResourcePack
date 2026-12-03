# Format 53 → 54 源码级变更分析（25w09b → 25w10a）

本文档基于反混淆源码补丁 [refer/diff/53-54.patch](../../../refer/diff/53-54.patch)（**8 个客户端类文件**：8 改 + 0 新增 + 0 删除，共 **139 行** diff、**11** 个 hunk、**+18 / −15**），结合 `25w09b` / `25w10a` 两个官方客户端 JAR 的 `version.json`、`assets/` 条目全量 sha1 比对与 PNG 逐字节/逐像素比对，梳理资源包格式从 **Format 53**（`25w08a` ～ `25w09b`）跃迁至 **Format 54**（`25w10a` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"25w09b"` → `"25w10a"` 为锚点确认（[补丁 :43-44](../../../refer/diff/53-54.patch#L43-L44)，文件 diff 起点 [补丁 :36](../../../refer/diff/53-54.patch#L36)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 53, data 69}` 与 `{resource 54, data 70}`（`world_version` `4318` → `4319`）。**Format 53 横跨 25w08a 与 25w09b 两个快照**，所以本边界的基准是 pack 号变化点 25w09b → 25w10a。*

**核心结论**

1. **本边界只有一条资源包语义变更，且是纯改名**：`textures/misc/enchanted_glint_entity.png` → `enchanted_glint_armor.png`。53 时该贴图**同时**被附魔盔甲光效与物品光效复用；54 把两者拆开——盔甲改读新名 `enchanted_glint_armor.png`，物品改读一直存在的 `enchanted_glint_item.png`（[补丁 :134-136](../../../refer/diff/53-54.patch#L134-L136)）。
2. **是纯改名而非重画，实测可证**：两个 JAR 里 `enchanted_glint_entity.png` 与 `enchanted_glint_armor.png` **逐字节完全相同**（sha256 前缀 `591205347810d37b`，6984 字节、128×128、117 色、PNG 颜色类型 3 调色板），两份 `.png.mcmeta` 也逐字节相同（`{"texture":{"blur":true}}`）。⇒ 直接改名即可，不存在重采样或 UV 问题。
3. **项目已实现且实现方式正确**：`case 54` → `moveTexturePairs(workspace, 54, {{"misc/enchanted_glint_entity","misc/enchanted_glint_armor"}})`，成对搬动 PNG 与 `.mcmeta`，并在目标被占用时抛冲突，不静默覆盖作者资源。
4. **配套的渲染状态拆分不影响资源包**：`ENTITY_GLINT_TEXTURING` 的缩放参数由 `0.16F` 改为 `0.5F`（继续服务物品），新增 `ARMOR_ENTITY_GLINT_TEXTURING = ...setupGlintTexturing(0.16F)` 给盔甲用（[补丁 :98-101](../../../refer/diff/53-54.patch#L98-L101)）。这是引擎侧的 UV 缩放常量，不是资源包可配置项。
5. **剩余 6 个类文件改动全部与资源包无关**：`CowModel` 的幼年形变参数与牛角/前腿偏移、`CubeMap` 的索引缓冲数量（6 → 36）、`LightTexture` / `PostPass` 的 `getQuadVertexBuffer` 去掉名称供应商、`RenderStateShard` 的方法引用化（`() -> RenderSystem.resetTextureMatrix()` → `RenderSystem::resetTextureMatrix`）。
6. **`post_effect/blur.json` 的字节变更不是 schema 变更**：实测两个 JSON 结构差异仅一处 —— 第 5 个 pass 少写了 `Radius` uniform（旧版确实没有该 uniform 条目，新版补齐），纯原版内容修正，旧包若整体覆写 `blur` 链也不受影响（schema 自 52 起未变）。

---

## 1. 版本与格式跃迁事实（8 个文件全览）

按职责把 [refer/diff/53-54.patch](../../../refer/diff/53-54.patch) 的 **8** 个文件划分为互斥的 **3 组**（`1 + 1 + 6 = 8`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 附魔光效贴图与渲染状态 | 3 | `renderer/entity/ItemRenderer.java`（常量改名）、`renderer/RenderStateShard.java`（拆出 armor texturing）、`renderer/RenderType.java`（两个 CompositeState 换 texture/texturing） | **有**（见 §2） |
| 实体模型几何 | 1 | `model/CowModel.java`：`BABY_TRANSFORMER` 由 `(false, 10.0F, 4.0F, Set.of("head"))` 改 `(false, 8.0F, 6.0F, Set.of("head"))`；`right_horn`/`left_horn` 的 z 由 `-4.0F` 改 `-5.0F`；`right_front_leg`/`left_front_leg` 的 z 由 `-6.0F` 改 `-5.0F` | 无（模型内部几何，贴图 UV 不变） |
| 渲染管线与版本锚点 | 4 | `renderer/CubeMap.java`（`getBuffer(6)`→`getBuffer(36)`）、`renderer/LightTexture.java` 与 `renderer/PostPass.java`（`getQuadVertexBuffer(Supplier)`→`getQuadVertexBuffer()`）、`report/ReportEnvironment.java`（版本串） | 无 |

> 补丁只覆盖 `net/minecraft/client/**`（8 个文件前缀全部是 `net/minecraft/client/`）。本边界**没有任何新增或删除的类**，是纯修订型快照。

### 1.1 两个快照的资产与版本比对

| 项目 | 25w09b（format 53） | 25w10a（format 54） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `16f8aa72c49cbe0ac8e79d54438bf7c36fba0e9b` | `77fd403d0e8e091571f914891ec359db196a4252` |
| 客户端 JAR 大小 | 28902702 B | 28912878 B |
| `version.json` 的 `pack_version` | `resource 53` / `data 69`（`world_version` 4318） | `resource 54` / `data 70`（`world_version` 4319） |
| JAR 条目总数 | 25910 | 25919 |
| JAR 内 `assets/` 条目数 | 9581 | 9581（**数量不变**） |
| `assets/` 新增 / 删除 / 变更 | — | **2 / 2 / 11** |
| `textures/misc/` 里的光效贴图 | `enchanted_glint_entity.png`、`enchanted_glint_item.png`（各带 `.mcmeta`） | `enchanted_glint_armor.png`、`enchanted_glint_item.png`（各带 `.mcmeta`） |
| `shaders/` / `post_effect/` 清单 | 86 / 6 | 86 / 6（**无增删**，只有 `post_effect/blur.json` 内容微调） |
| `atlases/` 清单 | 14 个 | 14 个（无增删改） |

> 关键：**资产总数零变化、只有一对文件换名**。本边界若只统计「文件数」会得出「没有变化」的错误结论；必须按路径级 sha1 比对才能看到 `entity` → `armor` 这一对。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 2 | `textures/misc/enchanted_glint_armor.png`、`textures/misc/enchanted_glint_armor.png.mcmeta` | 与旧 `enchanted_glint_entity` 的两个文件**逐字节相同**，见 §2.1 |
| 删除 2 | `textures/misc/enchanted_glint_entity.png`、`textures/misc/enchanted_glint_entity.png.mcmeta` | 同上 |
| 变更 5（`textures/block/`） | `test_block_accept.png`、`test_block_fail.png`、`test_block_log.png`、`test_block_start.png`、`test_instance_block.png` | 原版自测方块贴图，纯像素更新，无外部消费者 |
| 变更 4（`textures/entity/`） | `brown_mooshroom.png`、`red_mooshroom.png`、`temperate_cow.png`、`sheep_wool.png` | 尺寸全同，仅像素微调（见 §2.2 实测） |
| 变更 1（`post_effect/`） | `post_effect/blur.json` | 第 5 个 pass 补上 `Radius` uniform，schema 未变（见 §2.3） |
| 变更 1（`lang/`） | `lang/en_us.json` | 原版文案 |

---

## 2. 变更分类与红线 12 判定

### 2.1 A 类：`enchanted_glint_entity` → `enchanted_glint_armor`（纯改名，逐字节相同）

| 层 | 25w09b（53） | 25w10a（54） |
| :--- | :--- | :--- |
| 常量 | `ItemRenderer.ENCHANTED_GLINT_ENTITY = "textures/misc/enchanted_glint_entity.png"` | `ItemRenderer.ENCHANTED_GLINT_ARMOR = "textures/misc/enchanted_glint_armor.png"`（[补丁 :134-136](../../../refer/diff/53-54.patch#L134-L136)） |
| 盔甲光效 | `RenderType.armorEntityGlint` 用 `ENCHANTED_GLINT_ENTITY` + `ENTITY_GLINT_TEXTURING` | 用 `ENCHANTED_GLINT_ARMOR` + 新增的 `ARMOR_ENTITY_GLINT_TEXTURING`（[补丁 :111-114](../../../refer/diff/53-54.patch#L111-L114)） |
| 物品光效 | `RenderType.glint` 用 `ENCHANTED_GLINT_ENTITY` + `ENTITY_GLINT_TEXTURING` | 用 `ENCHANTED_GLINT_ITEM` + `ENTITY_GLINT_TEXTURING`（[补丁 :122-123](../../../refer/diff/53-54.patch#L122-L123)） |
| UV 缩放 | `setupGlintTexturing(0.16F)` | 物品 `ENTITY_GLINT_TEXTURING` 改 `0.5F`；盔甲 `ARMOR_ENTITY_GLINT_TEXTURING` 保持 `0.16F`（[补丁 :92-101](../../../refer/diff/53-54.patch#L92-L101)） |

贴图实测（python `zipfile`）：

| 文件 | 25w09b | 25w10a | 结论 |
| :--- | :--- | :--- | :--- |
| `enchanted_glint_entity.png` | 6984 B、128×128、117 色、颜色类型 3 | 不存在 | — |
| `enchanted_glint_armor.png` | 不存在 | 6984 B、128×128、117 色、颜色类型 3 | **字节完全相同**（`x == y` 为 True） |
| `enchanted_glint_item.png` | 12310 B、128×128、301 色、颜色类型 2 | 同上（**字节一致**） | 未变 |
| 两份 `.mcmeta` | `{\n  "texture": {\n    "blur": true\n  }\n}\n` | 同内容 | **逐字节相同** |

**判定：需要迁移（A 类纯改名 ⇒ 自动改名，PNG 与边车成对搬动）。**

不迁移的后果：`RenderType.armorEntityGlint` 只读 `textures/misc/enchanted_glint_armor.png`，作者的 `enchanted_glint_entity.png` 在 54 起**既不被盔甲读、也不被物品读**（物品已改读 `enchanted_glint_item.png`）——文件在、无消费者，盔甲光效回退到原版美术。属静默失效。

> 一个容易混淆的点：53 时这张图**同时**服务盔甲与物品，所以旧包里覆写它的人可能只想改其中一种。54 拆分后，把它整体改名给 `armor` 是唯一合理选择——因为 53 的 `armorEntityGlint` 是主要消费场景，且 `enchanted_glint_item.png` 一直独立存在。若作者本意是改物品光效，正确做法是改 `enchanted_glint_item.png`，这在 53 就已如此，改名不会破坏它。

### 2.2 C 类排除：4 张 entity 贴图的像素微调

| 文件 | 尺寸 53 → 54 | 像素是否相同 | 色数 |
| :--- | :--- | :--- | :--- |
| `textures/entity/cow/temperate_cow.png` | 64×64 → 64×64 | 否 | 29 → 34 |
| `textures/entity/cow/red_mooshroom.png` | 64×64 → 64×64 | 否 | 27 → 27 |
| `textures/entity/cow/brown_mooshroom.png` | 64×64 → 64×64 | 否 | — |
| `textures/entity/sheep/sheep_wool.png` | 64×32 → 64×32 | 否 | 6 → 6 |

**判定：无需迁移。** 尺寸全同、路径全同，只有像素内容变化（原版美术微调）；旧包覆写同名文件在新版自然覆盖，不存在任何定义变更。同理 `test_block_*.png` 与 `lang/en_us.json`。

### 2.3 `post_effect/blur.json`：原版内容补齐，非 schema 变更

用 `json.loads` 做结构比对，两版 `passes` 数量都是 6，**唯一差异**在第 5 个 pass 的 `uniforms`：

```text
旧（25w09b）: [{"name":"BlurDir","type":"vec2","values":[1.0,0.0]}]
新（25w10a）: [{"name":"BlurDir","type":"vec2","values":[1.0,0.0]}, {"name":"Radius","type":"float"}]
```

`targets` 仍是 `{"swap": {}}`，pass 仍用 `vertex_shader`/`fragment_shader`/`inputs`/`output` 的 52 时代 schema。

**判定：无需迁移。** 这是原版把漏写的 `Radius` uniform 补上，不改变字段名或结构；旧包若整体覆写 `blur` 链，其自洽性在 54 依然成立（schema 自 52 起未变，52/57 节点的 `PostEffectUpgrades` 已覆盖该 schema）。

### 2.4 零影响项

- `CowModel`：幼年形变、牛角与前腿的局部坐标。**贴图 UV 未动**，作者覆写 `temperate_cow.png` 不受影响。
- `CubeMap`：`AutoStorageIndexBuffer.getBuffer(6)` → `getBuffer(36)`（立方体 6 面 × 6 索引）。纯绘制索引数量修正。
- `LightTexture` / `PostPass`：`RenderSystem.getQuadVertexBuffer(() -> "…")` → 无参 `getQuadVertexBuffer()`。调试命名参数被移除。
- `RenderStateShard`：`() -> RenderSystem.resetTextureMatrix()` → `RenderSystem::resetTextureMatrix`，纯方法引用化，行为相同。

---

## 3. 子文档索引

本边界只有一条资源包语义变更，全部内容已在 §2.1 覆盖，不另设子文档。

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `textures/misc/enchanted_glint_entity` → `enchanted_glint_armor`（PNG + `.mcmeta` 成对） | 是（A 类纯改名） | `IntermediatePackUpgrades` `case 54` → `moveTexturePairs` | **已实现①** |
| 物品光效改读 `enchanted_glint_item.png` | 否（该文件 53 就存在且未被改名） | — | pass-through 正确 |
| `ENTITY_GLINT_TEXTURING` 缩放 0.16 → 0.5、新增 armor texturing | 否（引擎常量） | — | pass-through 正确 |
| `CowModel` 几何、`CubeMap` 索引、`getQuadVertexBuffer` 去参 | 否 | — | pass-through 正确 |
| 4 张 entity 贴图 + 5 张 test_block 贴图像素更新 | 否（尺寸路径全同） | — | pass-through 正确 |
| `post_effect/blur.json` 补 `Radius` | 否（schema 未变） | — | pass-through 正确 |

实现入口：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L147-L151) 的 `case 54`。测试：`src/test/java/top/syshub/viarp/convert/` 下**没有** `IntermediateFormat54UpgradeTest`（本边界无回归测试，见 §5 第 3 条）。

### 4.1 ① `moveTexturePairs` 的行为与边界（已实现）

`case 54` 的调用（[IntermediatePackUpgrades.java:147-151](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L147-L151)）：

```java
case 54:
    moveTexturePairs(workspace, 54, new String[][] {
            { "misc/enchanted_glint_entity", "misc/enchanted_glint_armor" }
    });
    break;
```

`moveTexturePairs`（[IntermediatePackUpgrades.java:361-371](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L361-L371)）→ `addTexturePair`（[:373-389](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L373-L389)）：

1. `from = assets/minecraft/textures/misc/enchanted_glint_entity.png`，`to = …/enchanted_glint_armor.png`。
2. 两张都不存在 ⇒ 返回（作者没覆写光效）。
3. **交叉占用检查**：若「只有 PNG 没有 mcmeta」而目标 `.mcmeta` 已被占用，或「只有 mcmeta 没有 PNG」而目标 PNG 已被占用 ⇒ 抛 `IOException("Pack migration texture/sidecar collision: …")`。这避免了把作者的旧边车拼到自选的新 PNG 上（动画/滤波规格可能完全不同）。
4. 否则把 `from → to` 与 `from.mcmeta → to.mcmeta` 成对放进 moves，由 `workspace.moveFiles` 一次搬完（批量移动本身会拒绝同名冲突）。
5. 随后 `rewriteModelReferences(workspace, 54, emptyMap(), names)`（[:630-651](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L630-L651)）：只遍历 `assets/` 下的 `.json`，且只处理 `models/**`（排除 `models/equipment/`）。**因为 54 的 models 映射为空，`blockstates/` 分支不会启用**；纹理映射会改写 `models/**` 的 `parent`、`textures.*`、`elements[].faces[].texture`。

> 注意第 5 步的实际覆盖范围：光效贴图是 `RenderType` 的硬编码常量，**不经任何模型 JSON 引用**，所以改写模型引用对本项实质是空操作。真正需要改名的只有文件本身，而 `enchanted_glint_entity` 这个名字在 53 的任何 `assets/minecraft/models/**` 里都不会出现（它是 `ItemRenderer` 的常量，不是模型 `textures` 槽的值）。这一点值得复用时留意：`moveTexturePairs` 的引用改写是为 37/48 那类「模型确实引用了贴图路径」的场景设计的，54 复用它只是借用成对搬动能力。

---

## 5. 观察项

1. **「两版文件数相同、只有一对换名」是本边界最容易被漏判的形态**：`assets/` 总数 9581 → 9581，如果只看总量或只看 `textures/misc` 的目录计数（都是 4 个文件），会完全错过 `entity`→`armor` 这一对。必须按路径级 sha1 差分。
2. **`enchanted_glint_entity` 在 53 是「一图两用」，54 拆成「一图一用」**：这个语义细节决定改名方向——把旧图整体搬给 `armor` 是正确的，因为 `item` 分支在 53 就已存在独立文件 `enchanted_glint_item.png`，不存在「把作者物品光效搬到盔甲槽」的误伤。若将来出现「一图三用」的拆分，必须逐个确认消费场景再决定复制还是改名。
3. **本边界没有测试覆盖**：`case 54` 的 `moveTexturePairs` 与 `addTexturePair` 的交叉占用抛错分支（`Pack migration texture/sidecar collision`）没有回归用例，属于「改坏了不会被 CI 发现」的状态。
4. **`post_effect` 在本边界首次出现内容变更但 schema 不变**：52 节点（`25w07a`）已把 post 链换成 `vertex_shader`/`fragment_shader` 的独立字段，本边界只是原版补一个 `Radius` uniform。**不能因为文件内容变了就触发 52 的 `PostEffectUpgrades`**——那条规则判断的是 schema 形状，不是内容。
