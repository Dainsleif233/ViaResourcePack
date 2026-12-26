# 物品模型 schema：holder_type 改名、time 的 source 必填与 local_time 校验

> 锚点均指 `refer/diff/45-46.patch`。物品模型入口是 `assets/<namespace>/items/<id>.json`，由 `FileToIdConverter.json("items")` 列出、`ClientItem.CODEC` 解析。

## 1. holder_type → context_entity_type

- 补丁 `:938-972` 新增 `ContextEntityType`，`:973-1007` 删除 `HolderType`，`:1100-1102` 换掉注册 id：`ID_MAPPER.put(ResourceLocation.withDefaultNamespace("holder_type"), HolderType.TYPE)` → `"context_entity_type"`。
- 两个实现的 `get` 逐字节相同：`livingEntity == null ? null : livingEntity.getType().builtInRegistryHolder().key()`，`TYPE` 也都是 `Type.create(MapCodec.unit(...), ResourceKey.codec(Registries.ENTITY_TYPE))`。**这是纯改名，没有任何语义变化。**
- JSON 形态（`select` 属性，字段名 `property`、`cases`、`fallback`，与 `items/clock.json` 的 `context_dimension` 同构）：

  ```json
  { "type": "minecraft:select", "property": "minecraft:holder_type",
    "cases": [ { "when": "minecraft:player", "model": { ... } } ],
    "fallback": { ... } }
  ```

- 失败链：`SelectItemModelProperties.ID_MAPPER.codec(ResourceLocation.CODEC).dispatch(...)` 遇到未知 id 直接返回错误 → `ClientItem.CODEC` 整份失败 → `ClientItemInfoLoader` 打印 `Couldn't parse item model '{}' from pack '{}': {}` 并跳过 → 该物品回退 `missing` 模型（不是仅丢一个分支）。
- 迁移：递归遍历 `items/**/*.json`，只把值为 `minecraft:holder_type`（或裸名 `holder_type`，`ResourceLocation` 默认补 `minecraft:`）的 `property` 字段改成 `minecraft:context_entity_type`；case 键与模型树不动。

## 2. time：natural_only → source

- 补丁 `:817-936`。旧 codec（`:832-833` 前后）：

  `wobble` 可选，默认 `true`；`natural_only` 可选，默认 `true`。

  新 codec：`wobble` 保留；`Time.TimeSource.CODEC.fieldOf("source")` **必填**，枚举 `random` / `daytime` / `moon_phase`（`:866-900`，`moon_phase` 在 `:881`）。

- 旧语义（被删的 `calculate`）：

  ```java
  if (this.naturalOnly && !clientLevel.dimensionType().natural()) f = randomSource.nextFloat();
  else f = clientLevel.getTimeOfDay(1.0F);
  ```

  新语义：`source` 直接决定（`random` → 随机、`daytime` → `getTimeOfDay`、`moon_phase` → `getMoonPhase() / 8.0F`）。

- 等价关系：

| 旧写法 | 旧行为 | 精确等价的新写法 |
|--------|--------|------------------|
| `natural_only: false` | 永远 `daytime` | `source: "daytime"` |
| `natural_only: true` 或缺省 | 自然维度 → `daytime`；其他维度 → `random` | 无单值等价：需按维度分流 |

- 原版自己的做法（`items/clock.json`）：24w46a 是 `{"type":"range_dispatch","property":"minecraft:time","scale":64.0,"entries":[65 项]}`；1.21.4-pre1 改成 `select` + `property: minecraft:context_dimension`，`case minecraft:overworld` 里是同一份 entries 且 `source: "daytime"`，`fallback` 是同一份 entries 且 `source: "random"`。也就是说原版自己也只区分 overworld，而不是 `dimensionType().natural()`。
- 可行性：`natural_only: false` 可以直接补 `source`；其余情况要把含该 `property` 的 `range_dispatch` 节点整体复制两份（entries 可能很大，原版时钟 65 项），包一层 `select/context_dimension`，`scale`/`wobble` 两份都保留。只补 `daytime` 会改变下界/末地的时钟行为，只补 `random` 会改变主世界。
- 注意：`natural_only` 字段本身不会报错（MapCodec 忽略未知字段），失败原因是缺少必填的 `source`。

## 3. local_time：pattern 现在必须能格式化

- 补丁 `:1008-1092`。旧实现把 `pattern/locale/time_zone` 直接构造成 `SimpleDateFormat` 并放进 `Type.create(...)`；新实现改成 `DATA_MAP_CODEC.flatXmap(LocalTime::create, ...)`，`create` 里先 `simpleDateFormat.format(new Date())`，异常时返回 `DataResult.error("Invalid time format ...")`（`:1078`）。
- 后果：旧包中「能构造但不能格式化」的 pattern 从「模型照常加载」变成整份 `items/*.json` 失败。
- 迁移：无法猜测作者意图，不能自动修复；只能在 `case 46` 里检测 `local_time` 的 pattern 并逐文件告警。

## 4. items 顶层与 special 的新增字段（增）

| 位置 | 字段 | 默认 | 锚点 |
|------|------|------|------|
| `items/*.json` 顶层 | `hand_animation_on_swap` | `true` | `:617-650`（`:641`） |
| `special/head` 模型 | `animation`（float） | `0.0` | `:1105-1166`（`:1147`） |

`ClientItem` 由 `record(Unbaked model)` 变为 `record(Unbaked model, Properties properties)`；`Properties.DEFAULT = new Properties(true)`，非默认值才进 `ModelBakery` 的 `itemProperties`。

## 5. 新增属性与类型（增，红线 12 不补齐）

| 类型 | id / 值 | 锚点 |
|------|---------|------|
| select 属性 | `context_dimension` | `:903-937`、`:1102` |
| select 属性 | `context_entity_type`（改名，见 §1） | `:938-972` |
| condition 属性 | `view_entity` | `:746` |
| 物品模型类型 | `empty` | `:735` |
| tint 源 | `team` | `:146` |
| 时间源 | `moon_phase` | `:881` |
| 指南针目标 | `none` | `:795` |

## 6. 失败语义汇总

`ClientItemInfoLoader`（`:1348-1450`）对每个 `items/*.json`：解析失败只记 `LOGGER.error` 并丢弃该条目；不阻断资源包加载，也不影响其他物品。因此「缺迁移」的表现是**静默丢模型**（missing 模型），不是崩溃。

## 7. 项目落地（已实现）

`IntermediatePackUpgrades` 的 `case 46` 调用 `ItemModel46Upgrades.apply`（[ItemModel46Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/ItemModel46Upgrades.java)）：

| 变更 | 做法 | 告警 |
|------|------|------|
| `holder_type` → `context_entity_type` | 递归改写 `property`，保留命名空间写法（裸名改写为 `minecraft:context_entity_type`） | 每次改名一条 |
| `time` 的 `source` | `natural_only=false` → `source: daytime`；否则复制节点并包 `select/context_dimension`（overworld → `daytime`，fallback → `random`）；已有 `source` 只删 `natural_only` | 每次包装一条 |
| `local_time` 的 `pattern` | 用 `SimpleDateFormat` 试格式化一次，失败只告警 | 失败时一条 |

- 扫描范围：全部命名空间的 `items/**/*.json`（属性 id 是全局注册表），`models/item` 等其它目录不动。
- 递归覆盖 `model`/`fallback`/`on_true`/`on_false`/`cases[].model` 等任意嵌套位置。
- 测试：[IntermediateFormat46UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat46UpgradeTest.java)。
