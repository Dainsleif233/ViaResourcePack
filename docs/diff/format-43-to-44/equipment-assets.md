# `equipment/`：从 `models/equipment/` 平移的 26 个装备定义

上级文档：[format-43-to-44/README.md](README.md)。本文件只谈**装备定义**这条边界：`assets/*/models/equipment/*.json` → `assets/*/equipment/*.json` 的 26/26 逐字节证据、`EquipmentClientInfo.CODEC` 逐字段冻结、`LayerType` 六枚举与纹理路径不变、消费者从 `EquipmentModelSet` 换成 `EquipmentAssetManager`，以及项目 `moveEquipmentDefinitions` 的校验口径为什么如此保守。

证据来源：`24w44a`（sha1 `aee14fb6…`）与 `24w45a`（sha1 `4db71417…`）两个客户端 JAR 的 zipfile 全量遍历、逐文件字节比对；[refer/diff/43-44.patch](../../../refer/diff/43-44.patch) 的 `EquipmentAssetManager`/`EquipmentModelSet`/`EquipmentClientInfo` 段。

---

## 1. 一句话结论

**这是一次纯路径平移**：26 个文件全部从 `models/equipment/` 搬到 `equipment/`，**内容一个字节都没变**（26 identical / 0 content-diff）。schema、`LayerType` 枚举、纹理路径、甚至错误信息都原样保留，只有**加载器的资源目录常量**与**消费者类**换了。

---

## 2. 逐字节证据

用 `zipfile` 逐条读两侧同名文件做等值比较：

| 检查 | 结果 |
| :--- | :--- |
| 24w44a `assets/minecraft/models/equipment/*.json` | **26** 个 |
| 24w45a `assets/minecraft/equipment/*.json` | **26** 个 |
| 24w44a `assets/minecraft/equipment/` | **0** 个（该目录不存在） |
| 24w45a `assets/minecraft/models/equipment/` | **0** 个（目录已消失） |
| 名字集合是否完全相同 | **是**（26/26 同名） |
| `A.read(name) == B.read(name)` 逐字节比较 | **26 identical，0 content-diff** |

样例（24w45a `assets/minecraft/equipment/iron.json`）：

```json
{
  "layers": {
    "horse_body": [{"texture": "minecraft:iron"}],
    "humanoid": [{"texture": "minecraft:iron"}],
    "humanoid_leggings": [{"texture": "minecraft:iron"}]
  }
}
```

**纹理侧同样零变化**：`textures/entity/equipment/` 两版都是 **39 个文件**，条目 sha1 全等。也就是说 `equipment/iron.json` 里 `"texture": "minecraft:iron"` 解析出的 `assets/minecraft/textures/entity/equipment/humanoid/iron.png` 在 43 和 44 **是同一个文件**。

---

## 3. schema：逐字段冻结

补丁 [`:21642`](../../../refer/diff/43-44.patch#L21642) 附近的 `EquipmentClientInfo`：

| 结构 | 定义 | 43→44 是否变化 |
| :--- | :--- | :--- |
| 根 | `ExtraCodecs.nonEmptyMap(unboundedMap(LayerType.CODEC, nonEmptyList(Layer.CODEC.listOf()))).fieldOf("layers")`（`Codec` + `streamCodec` 各一份） | **否**（非空 map、值非空 list 的约束都在） |
| `LayerType` 枚举 | `humanoid` / `humanoid_leggings` / `wings` / `wolf_body` / `horse_body` / `llama_body` | **否**（六项一字不差） |
| `Layer` 字段 | `texture`（必填，`ResourceLocation`）、`dyeable`（可选）、`use_player_texture`（可选，默认 `false`） | **否** |
| `Dyeable` | 只有 `color_when_undyed`（`RGB_COLOR_CODEC.optionalFieldOf`） | **否** |
| 纹理路径 | `textureId.withPath(s -> "textures/entity/equipment/" + layerType.getSerializedName() + "/" + s + ".png")` | **否**（本边界只是把字符串拼接从多行写成 `withPath` 内联，语义相同） |

> **这是本边界最友好的一点**：作者写好的 `equipment/*.json` **内容和贴图都不用动**，只要把文件从 `models/equipment/` 挪到 `equipment/`。

---

## 4. 消费者替换

| 环节 | 24w44a | 24w45a | 补丁位置 |
| :--- | :--- | :--- | :--- |
| 加载器类 | `EquipmentModelSet extends SimpleJsonResourceReloadListener` | `EquipmentAssetManager extends SimpleJsonResourceReloadListener<EquipmentClientInfo>` | [:21667 删](../../../refer/diff/43-44.patch#L21667) / [:21502 增](../../../refer/diff/43-44.patch#L21502) |
| 资源目录常量 | `super(EquipmentModel.CODEC, "models/equipment")` | `private static final FileToIdConverter ASSET_LISTER = FileToIdConverter.json("equipment")` | 同上 |
| 键空间 | 字符串路径 | `ResourceKey.create(EquipmentAssets.ROOT_ID, entry.getKey())` | [:21502](../../../refer/diff/43-44.patch#L21502) |
| 缺失兜底 | `MISSING_MODEL` 常量 | 随类删除 | [:21667](../../../refer/diff/43-44.patch#L21667) |
| 取用 API | `getEquipmentModels()`，按 `ResourceLocation` 取 | `getEquipmentAssets()`，按 `ResourceKey<EquipmentAsset>` 取 | — |
| 调用方 | `CapeLayer`、`HumanoidArmorLayer` | 同两个类，改调新 API | renderer 组 |
| 旧数据结构 | `EquipmentModel` / `EquipmentModelSet.Model` | 由 `EquipmentClientInfo` + `EquipmentAssets` 取代 | — |

**结论**：这是**内部 API 替换**，对资源包**只表现为目录改名**。旧包里 `models/equipment/` 下的文件在 44 之后**完全没有消费者**——既不报错也不警告，装备渲染直接回退到「无自定义层」。

---

## 5. 项目实现：`moveEquipmentDefinitions`

实现：[IntermediatePackUpgrades.java](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 的 `moveEquipmentDefinitions(UpgradeWorkspace)`（:462-486）与 `compatibleEquipmentLayers(JsonObject)`（:488-519）、`rgb(JsonElement)`（:521-535）。由 `case 44` 首先调用。

### 5.1 流程

1. 遍历 `workspace.files()`，只取 `MigrationTables.assetPath(file)` 以 `models/equipment/` 开头且 `.json` 结尾的条目；
2. 解析 JSON，取 `root.get("layers")`：
   - **不是对象 ⇒ 静默 `continue`**（注释说明：该目录也可能被作者当作普通几何模型目录使用，此时不预判）；
   - 是对象 ⇒ 继续校验；
3. 校验两条：`root.size() == 1`（根对象只能有 `layers` 一个键）**且** `compatibleEquipmentLayers(layers)`；
   - 任一不满足 ⇒ `warn` `"cannot confirm equipment layers match target codec; preserving at original location"` 并**不移动**；
4. 通过 ⇒ 记录 `moves.put(file, assetRoot + relative.substring("models/".length()))`，即 `assets/<ns>/equipment/<path>.json`；
5. 循环结束后 `workspace.moveFiles(moves)` 一次性落盘。

### 5.2 `compatibleEquipmentLayers` 的校验口径（为什么这么严）

| 校验点 | 规则 | 理由 |
| :--- | :--- | :--- |
| `layers` 非空 | `size() > 0` | 新版 codec 是 `nonEmptyMap`，空 map 会解析失败 |
| 键名 | 必须 ∈ `{humanoid, humanoid_leggings, wings, wolf_body, horse_body, llama_body}` | 新版 `LayerType.CODEC` 是枚举，未知名会让整个文件解析失败 ⇒ **整件装备失效** |
| 每层值的类型 | 必须是**非空** `List` | codec 是 `nonEmptyList` |
| 每项 `texture` | 必须存在且通过 `MigrationTables.resourceId`（合法 `ResourceLocation`） | `texture` 是必填字段 |
| 额外字段白名单 | 只允许 `use_player_texture`（`Boolean`）与 `dyeable` | 新版 `Layer.CODEC` 只有这三个字段；多余字段**会被 codec 拒绝**（`RecordCodecBuilder` 默认不忽略未知键） |
| `dyeable` 内部 | 空对象，或 `size()==1` 且仅 `color_when_undyed` 且通过 `rgb()` | 只有这一个字段 |
| `rgb()` | 接受 `Integer`（范围 `Long`）或 3 元有限数字 `List` | `RGB_COLOR_CODEC` 的两种表示 |

> **这是本边界最值得肯定的一处实现**：它没有「看到 `layers` 就搬」，而是**完整复刻了 `EquipmentClientInfo.CODEC` 的接受条件**。因为 `RecordCodecBuilder` 对未知键是**拒绝**的，把一份「几乎对但多了一个字段」的文件搬过去，会让原本在 43 能正常渲染的装备在 44 **整件坏掉**。保守留原位 + 警告，比搬过去炸掉好。

### 5.3 `layers` 不是对象时静默跳过（设计选择）

补丁 [`:21667`](../../../refer/diff/43-44.patch#L21667) 删掉 `EquipmentModelSet` 后，`models/equipment/` 这个路径本身仍是合法资源路径（`models/` 下的任意 JSON 都能被当作模型按路径引用）。作者可能在该目录里放**普通几何模型**（例如 `models/equipment/foo.json` = `{"parent":"builtin/entity"}` 之类）。此时：
- 它不是装备定义，不该搬；
- 搬走反而破坏了作者的引用路径。

静默跳过是正确判断。但**代价**是：真正的装备定义如果真的写成「`layers` 不是对象」（例如 `"layers": []`），也会被静默跳过而不警告——建议可加一条「有 `layers` 键但不是对象」的警告。

---

## 6. 缺口与观察项

| # | 观察 | 判定 |
| :--- | :--- | :--- |
| 1 | **26/26 逐字节相同** | 平移是**唯一正确且充分**的迁移，无内容改写需求 |
| 2 | 纹理路径 `textures/entity/equipment/<layer_type>/<texture>.png` | **43→44 不变**，作者贴图无需动（`textures/entity/equipment/` 39 个文件两版零差异） |
| 3 | 旧文件在 44 无消费者、无报错、无警告 | 若项目不搬，作者装备**静默失效**；项目已覆盖 |
| 4 | `layers` 非对象静默跳过 | 可考虑补一条警告（低优先级） |
| 5 | 根对象多余键（如作者自定义 `"comment"`） | 现状 warn + 不搬。正确（新版 codec 会拒绝） |
| 6 | `wolf_body` / `llama_body` / `wings` 等非常见层的作者文件 | 只要键名合法就会搬，无需特判 |
| 7 | 无单元测试 | 建议补：26 个真实文件平移、多余键不搬、`dyeable` 三态、非法 `LayerType` 不搬 |
