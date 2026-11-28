# 1 → 2：方块状态、`Multipart` 组合与变体机制变更

`15w31a` 为 `assets/<ns>/blockstates/*.json` 引入了与 `variants` 并列的 `multipart` 结构，彻底重组了方块模型的烘焙签名、随机变体挑选路径，并加强了对方块属性与 JSON 定义的格式校验。

---

## 一、`BlockModelDefinition` 与多包叠加/混合规则

- 源码：`net/minecraft/client/resource/model/BlockModelDefinition.java:18491–18783`、`BlockModelDefinitions.java:18784–18834`、`ModelBakery.java:16440–16475, 16607–16634, 16717–16751`

### 1. JSON 顶层结构
一个方块状态定义文件现在可以包含：
- `"variants"`：属性状态字符串映射至单个 `Variant` 或 `Variant[]`（`MultiVariant`）。
- `"multipart"`：`Selector` 对象数组（`MultiPart`）。
- **允许二者同时存在**；但必须至少其一非空，否则 `BlockModelDefinition.Serializer.deserialize` 抛出：`JsonParseException("Neither 'variants' nor 'multipart' found")`（`BlockModelDefinition.java:18672–18677`）。

### 2. 多资源包叠加规则（`BlockModelDefinition(List<BlockModelDefinition>)`）
- 源码：`BlockModelDefinition.java:18544–18561`

```java
BlockModelDefinition blockModelDefinition = null;
for (BlockModelDefinition blockModelDefinition2 : list) {
   if (blockModelDefinition2.hasMultiPart()) {
      this.variants.clear();
      blockModelDefinition = blockModelDefinition2;
   }
   this.variants.putAll(blockModelDefinition2.variants);
}
if (blockModelDefinition != null) {
   this.multiPart = blockModelDefinition.multiPart;
}
```

多包从低优先级向高优先级合并时：
1. 若某高优先级包提供了带 `"multipart"` 的定义，会**先 `this.variants.clear()` 清空所有低优先级包累计的 `variants`**，再写入本包自身的 `variants` 并接管 `multiPart`。
2. 反之，如果低层包有 `multipart`、高层包只有 `variants`，代码**没有**把 `this.multiPart` 设为当前层清除（因为 `blockModelDefinition` 仍记录前面带 `multipart` 的对象），此时高层追加的 `variants` 会在 `ModelBakery.bakeBlockModels`（`16746`）中以单状态覆盖方式生效。

### 3. `variants` 与 `multipart` 在 `ModelBakery` 中的优先级
- 源码：`ModelBakery.loadModelDefinitions`（`16440–16475`）与 `ModelBakery.bakeBlockModels`（`16717–16751`）
- 同一方块的 `BlockModelDefinition` 会按 `BlockState` 注册表关联全部合法 `ModelIdentifier`：
  - 若某状态的 `variant` 字符串能在 `variants` 中查到，写入 `this.variants`；查不到时仅在 `!blockModelDefinition.hasMultiPart()` 时才报 `"Unable to load variant: ..."` 警告。
  - 在 `bakeBlockModels` 阶段：先烘焙并注册全部 `this.variants`，再构建 `MultiPartBakedModel`，最后仅在 **`!blockModelDefinition.hasVariant(modelIdentifier2.getVariant())`** 时才将 `MultiPartBakedModel` 赋给该状态（`16746–16748`）。因此，**显式写在 `"variants"` 中的状态键始终优先于 `"multipart"`**。

---

## 二、`MultiPart`、`Selector` 与 `Condition` 语法全集

- 源码：`MultiPart.java:19285–19372`、`Selector.java:19464–19576`、`Condition.java:18874–18906`、`AndChainedCondition.java:18240–18268`、`OrChainedCondition.java:19435–19463`、`SinglePropertyCondition.java:19577–19653`

### 1. `Selector` 结构
`multipart` 数组中的每一项是一个 `Selector` 对象：
```json
{
  "when": { ... },
  "apply": { "model": "oak_fence_side", "y": 90, "uvlock": true }
}
```
- `"apply"`：**必需**，使用与 `variants` 完全相同的 `MultiVariant` 反序列化器（可以是单个变体对象或非空变体数组，支持 `model`、`x`、`y`、`uvlock`、`weight`）。
- `"when"`：可选；省略时使用 `Condition.TRUE`（对所有方块状态恒匹配，`Selector.java:19550`）。

### 2. `"when"` 条件解析文法（`Selector.Serializer.deserializeConditionOrThrow`）
`when` 字段的值必须为 JSON 对象（`JsonUtils.getJsonObject`），按字段数和键名分派：

1. **空对象 `{}`**：直接抛出 `JsonParseException("No elements found in selector")`（`19555–19556`）。
2. **恰含 1 个键**：
   - 若键名为 `"OR"`：值必须为 `JsonArray`（`OrChainedCondition`），数组中每个元素再次递归调用 `deserializeConditionOrThrow` 解析为子 `Condition`，最终做逻辑或合并（`Predicates.or`）。
   - 若键名为 `"AND"`：值必须为 `JsonArray`（`AndChainedCondition`），数组中每个元素递归解析后做逻辑与合并（`Predicates.and`）。
   - 若为其他属性名：生成单个 `SinglePropertyCondition(key, value.getAsString())`（注意：`value` 是调用 `JsonElement.getAsString()` 读取，因此在 JSON 中布尔值/整数写成 `true` 或 `"true"` 在 Gson 中均可按字符串取回）。
3. **含多个键**：整个对象的所有键值对展开为 `SinglePropertyCondition` 列表，按 **隐式 `AND`** 组合（`AndChainedCondition`，`19568`）。
   - 注意：因为 `"OR"` / `"AND"` 仅在 `set.size() == 1` 时识别（`19559–19566`），所以把 `"OR"` 与普通属性名并列放在同一个 `when` 对象中不会被视作逻辑组，而是把 `"OR"` 当成一个普通方块属性名去 `StateDefinition.getProperty("OR")` 查询并报错！嵌套组合必须全部放进 `"AND": [...]` 或 `"OR": [...]` 内。

### 3. 属性值语法（`SinglePropertyCondition`）
- `SinglePropertyCondition.getPredicate(StateDefinition)`（`19606–19648`）：
  1. 在 `stateDefinition.getProperty(key)` 中查找属性，找不到抛出 `RuntimeException("... Definition: ... has no property: ...")`。
  2. 支持前置 `'!'` 取反（`string.charAt(0) == '!'`，剥去首字符后将整组匹配结果用 `Predicates.not(predicate)` 包裹）。
  3. 按竖线 `'|'` 切分多值（`Splitter.on('|').omitEmptyStrings()`，即逻辑 **OR**，如 `"north|south"`、`"!up|down"`）。切分结果为空（如 `""`、`"!"` 或 `"|"`）会抛出 `"has an empty value"`。
  4. 调用新增的 `Property.getValue(String)`（`Property.java:7560`，由 `BooleanProperty` / `EnumProperty` / `IntegerProperty` 各自实现，见 `7422–7541`）解析每个枚举/值字符串；任一项不识别立即抛出 `"has an unknown value"`。

> [!WARNING]
> 若写 `"!a|b"`，由于 `SinglePropertyCondition` 先检测首字符 `'!'` 再对剩余串按 `'|'` 拆分最后对整体 `Predicates.not(or(...))`，其语义是 **`NOT (val == a OR val == b)`**，即“既不是 `a` 也不是 `b`”；并不存在对单值分段取反的语义。

### 4. `MultiPartBakedModel` 运行时行为与静态属性坑点
- 源码：`net/minecraft/client/render/model/block/MultiPartBakedModel.java:16967–17079`
- **全局/外观属性仅继承自第 1 个 Selector**：
  ```java
  // MultiPartBakedModel(Map<Predicate<BlockState>, BakedModel>), 16998–17003
  BakedModel bakedModel = map.values().iterator().next();
  this.ambientOcclusion = bakedModel.useAmbientOcclusion();
  this.gui3d = bakedModel.isGui3d();
  this.particleIcon = bakedModel.getParticleIcon();
  this.transforms = bakedModel.getTransformations();
  this.overrides = bakedModel.getItemOverrides();
  ```
  - 无论当前 `BlockState` 实际命中哪些 `Selector`，环境光遮蔽（AO）、GUI 3D、破坏粒子贴图（`particleIcon`）、显示变换与物品覆写**始终取 `multipart` 数组第 0 个部件**的模型属性。`isCustomRenderer()` 固定返回 `false`。
- **Quads 拼接与局部随机变体偏移**：
  - 按 `LinkedHashMap` 定义顺序遍历全部 `Selector`，若 `predicate.apply(blockState)` 为真，通过 `Iterables.concat` 懒串联该子模型的 quads。
  - 每次循环都将局部 `BlockPos.Mutable` 的 X 坐标加 `+1`（`mutable.set(mutable.n() + 1, ...)`，`17015, 17034`），使同一个部件在多个 `Selector` 下嵌套使用 `WeightedBakedModel` 时能散列出不同的伪随机结果。

---

## 三、`MultiVariant` / `Variant` 校验与随机变体下沉

- 源码：`MultiVariant.java:19373–19434`、`Variant.java:19654–19769`、`WeightedBakedModel.java:17080–17172`、`BakedModel.java:16135–16164`、`BasicBakedModel.java:16165–16327`、`BlockRenderDispatcher.java:13213–13306`、`BlockModelRenderer.java:13045–13212`、`GameOptions.java:11757, 12043, 12077`

1. **禁止空变体数组**：`MultiVariant.Serializer` 对 `"variants"` 或 `"apply"` 中的空 JSON 数组 `[]` 抛出 `JsonParseException("Empty variant array")`（`19420–19422`）。
2. **权重必须 $\ge 1$**：`Variant.Serializer.deserializeWeight` 在 `weight < 1` 时抛出 `JsonParseException("Invalid weight " + i + " found, expected integer >= 1")`（`19762–19763`）。
3. **移除 `"交替方块"` 选项并强制按坐标挑选随机变体**：
   - `GameOptions`（`11757, 12043, 12077`）与 `VideoOptionsScreen`（`10480–10490`）删除 `allowBlockAlternatives` 字段、`options.txt` 读写、界面开关及 `Option.BLOCK_ALTERNATIVES`。
   - `BlockRenderDispatcher.getModel(BlockState, BlockPos)` 不再检查选项或自行 `((WeightedBakedModel)model).pick(...)`；而是由 `BakedModel.getQuads(BlockState, BlockPos[, Direction])` 统一接管坐标上下文。
   - `WeightedBakedModel`（`17105–17119`）在 `pick(BlockPos)` 中固定执行：
     `long l = blockPos == null ? 0L : MathHelper.hashCode(blockPos); return WeightedPicker.pick(this.entries, Math.abs((int)l >> 16) % this.totalWeight).model;`
     并且 `WeightedBakedModel.Builder` 排序器移除了原来的二次比较 `this.size()`，仅按权重降序排序（`17156–17157`）。
4. **`BakedModel` 返回集合类型变更**：`getQuads(...)` 由返回 `List<BakedQuad>` 改为 `Iterable<BakedQuad>`（为了配合 `MultiPartBakedModel` 的 `Iterables.concat`），`BasicBakedModel` 与 `BlockModelRenderer` 同步改用 `Iterable<BakedQuad>`（注：面向旧模组代码或资源行为影响主要是取消了 `allowBlockAlternatives` 开关与 `WeightedBakedModel` 进入 `MultiPart` 内部）。

---

## 四、`StateDefinition` 强正则校验与方块状态变动

### 1. 属性与枚举值正则校验
- 源码：`net/minecraft/block/state/StateDefinition.java:7274–7337`
- `StateDefinition` 构建时会用 `ImmutableSortedMap<String, Property>` 存属性，并强制执行 `NAME_PATTERN = Pattern.compile("^[a-z0-9_]+$")`：
  - 每个 `property.getName()` 必须匹配 `^[a-z0-9_]+$`。
  - 每个可选值的 `property.getName(value)`（对 `EnumProperty` 即 `getSerializedName()`）也必须匹配 `^[a-z0-9_]+$`。
  - 这保证了 `blockstates/*.json` 中的所有原版/标准状态属性键名与枚举名严格只由小写字母、数字和下划线构成，不会与标点分隔符（`,`、`=`、`|`、`!`）冲突。

### 2. 受 `15w31a` 直接影响的方块状态与模型索引

| 方块类（补丁行号） | 状态属性 / 形状 / 渲染变更 | 对资源包 `blockstates/*.json` 的影响 |
| --- | --- | --- |
| `FireBlock` (`3073–3171`) | 删除 **`flip`** (`BooleanProperty`)、**`alt`** (`BooleanProperty`)、**`upper`** (`IntegerProperty` `0..2`)；保留 `age`, `north`, `east`, `south`, `west` 并**新增 `up` (`BooleanProperty`)** | 格式 `1` 中的 `blockstates/fire.json` 若按 `flip/alt/upper` 定义全部失效，需切换为 `multipart` 或基于 `north/east/south/west/up/age` 的新属性集合 |
| `WallBlock` (`5901–5921`) | 仅变更 `up` 的计算逻辑：直线连接两个对边且无其他侧连接、并且正上方是空气时，`up` 为 `false`（隐藏中间立柱），否则 `true` | 属性名称与取值集合在 `15w31a` 中仍为 `variant, up, north, east, south, west`（全布尔），格式兼容不变但墙中段不再无故竖起立柱 |
| `PaneBlock` (`4118–4280`) | 无邻接连接时的默认孤立碰撞与渲染轮廓从整块 `1x1` 柱调整为十字柱心 `0.4375..0.5625` | 配合新的 `multipart` 十字心板玻璃板模型结构 |
| `FenceBlock` (`2921–3013`), `StainedGlassPaneBlock` (`5137–5198`), `AxisBlock` (`349–435`), `FenceGateBlock`, `AnvilBlock`, `ButtonBlock`, `ChestBlock` 等 | 大量方向性/对称性方块新增 `rotate(BlockState, Block.Rotation)` 与 `mirror(BlockState, Block.Mirror)`（供结构方块旋转）；部分方块将各自重复声明的 `FACING` 统一到 `HorizontalFacingBlock.FACING`；`HayBlock` 改为继承重构后的具体类 `AxisBlock` | 属性名和序列化值本身不变；结构方块内部保存 `BlockState` |
| `BlockModelShaper` (`18835–18873`) | 将 **`Blocks.END_GATEWAY`** 加入 `invisibleBlocks`（走 `EndGatewayRenderer` 特殊方块实体渲染，不读 `blockstates/end_gateway.json`） | `end_gateway` 方块实体渲染路径 |
| 新方块 `ChorusPlantBlock` (`1681–1812`) | 属性：`north`, `east`, `south`, `west`, `up`, `down`（6 个布尔连接属性） | 典型的 `multipart` 组合方块 |
| 新方块 `ChorusFlowerBlock` (`1436–1680`) | 属性：`age` (`0..5`) | 新增方块状态定义与模型 |
| 新方块 `BeetrootsBlock` (`614–666`) | 属性：`age` (`0..3`) | 新增方块状态定义与模型 |
| 新方块 `EndRodBlock` (`2674–2821`) | 属性：`facing`（`FacingBlock.FACING` 6 向），渲染层 `BlockLayer.CUTOUT` | 新增方块状态定义与模型 |
| 新方块 `GrassPathBlock` (`3336–3402`) | 无状态属性，固定 `15/16` 高度框（`0.9375F`） | 新增方块状态定义与模型（注册表 ID `grass_path`） |
| 新方块 `PurpurSlabBlock` (`4603–4687`) | 单半砖属性 `half` (`top`/`bottom`) + `variant` (`default`)；双半砖 `variant` (`default`) | 新增方块状态定义与模型 |
| 新方块 `StructureBlock` (`5369–5453`) | 属性：`mode`（`SAVE`, `LOAD`, `CORNER`, `DATA`） | 新增方块状态定义与模型 |
