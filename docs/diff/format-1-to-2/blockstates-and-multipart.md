# 1 → 2：方块状态、`Multipart` 组合与变体机制变更

> 依据源码补丁：[1.8.9@mcp..1.9@mcp.patch](../../../refer/diff/1.8.9@mcp..1.9@mcp.patch)
> 核心涉及文件：
> - 方块状态反序列化与多包合并：
>   - `net/minecraft/client/renderer/block/model/ModelBlockDefinition.java`（方块状态定义总成）
>   - `net/minecraft/client/renderer/block/model/Variant.java` 与 `VariantList.java`（传统静态变体）
>   - `net/minecraft/client/renderer/block/model/multipart/Multipart.java`（组合模型总成）
>   - `net/minecraft/client/renderer/block/model/multipart/Selector.java`（条件选择器）
>   - `net/minecraft/client/renderer/block/model/multipart/Condition.java`（条件解析树）
> - 烘焙与状态变体渲染：
>   - `net/minecraft/client/renderer/block/model/MultipartBakedModel.java`（多部分运行时烘焙模型）
>   - `net/minecraft/client/renderer/block/model/WeightedBakedModel.java`（权重变体下沉）
>   - `net/minecraft/block/BlockFire.java`（火方块状态属性革新）

---

## 一、 `ModelBlockDefinition` 多包叠加与清空规则

在 1.8.9 中，方块状态文件（`blockstates/*.json`）仅支持 `"variants"` 字典映射，由状态属性组合字符串（如 `"facing=north,half=top"`）直接指向单一模型或随机变体数组。

在 1.9 中，新增了与 `"variants"` 同级的 `"multipart"` 数组字段。为了保证语法严格性，反序列化器强制要求必须包含二者之一：
```java
if (!map.isEmpty() || multipart != null && !multipart.getVariants().isEmpty()) {
   return new ModelBlockDefinition(map, multipart);
} else {
   throw new JsonParseException("Neither 'variants' nor 'multipart' found");
}
```

### 关键破坏性细节：多资源包叠加时的清空机制
比对多资源包按优先级合并方块状态定义时的源码（`ModelBlockDefinition(List<ModelBlockDefinition>)`）：
```java
for (ModelBlockDefinition modelBlockDefinition2 : list) {
   if (modelBlockDefinition2.hasMultipartData()) {
      this.mapVariants.clear(); // 关键陷阱：高优先级包包含 multipart 会直接清空所有低优先级包的 variants！
      modelBlockDefinition = modelBlockDefinition2;
   }
   this.mapVariants.putAll(modelBlockDefinition2.mapVariants);
}
```
- 若底层包（如原版或基础包）为某方块配置了 `variants`，而上层覆盖包使用了 `multipart`，底层包的全部 `variants` 将被**瞬间完全清除**；
- 反之，若上层包只定义了 `variants`，则底层包的 `multipart` 依然保留，但同名变体会优先被 `variants` 压制。

---

## 二、 `MultiPart`、`Selector` 与 `Condition` 语法全集

1.9 引入的 `multipart` 彻底改变了复杂连接方块（栅栏、玻璃板、铁栏杆、红石线、火）的模型爆炸问题，允许方块根据世界环境动态拼装几何体。

### 1. `Selector` 组合结构
`multipart` 为一个 JSON 数组，每个元素包含可选的条件 `"when"` 与必须执行的模型变体 `"apply"`：
```json
{
  "multipart": [
    { "apply": { "model": "fence_post" }},
    { 
      "when": { "north": "true" },
      "apply": { "model": "fence_side", "uvlock": true }
    }
  ]
}
```
若缺省 `"when"`，该 `apply` 的模型属于无条件必定装配的底座（如栅栏中心立柱）。

### 2. `"when"` 条件语法与布尔逻辑
`Condition` 解析器支持以下三种逻辑范式：
- **单属性匹配（`SinglePropertyCondition`）**：
  `"when": { "north": "true" }` 或多属性同时成立的隐式 AND：`"when": { "north": "true", "east": "true" }`；
  支持竖线 `|` 管道符表示 OR 候选：`"when": { "facing": "north|south" }`；
- **显式 `"OR"` 逻辑（`OrCondition`）**：
  ```json
  "when": {
    "OR": [
      { "north": "true" },
      { "east": "true" }
    ]
  }
  ```
- **显式 `"AND"` 逻辑（`AndCondition`）**：显式多组条件链式求与。

### 3. `MultipartBakedModel` 运行时行为
在方块分块网格构建时，`MultipartBakedModel` 遍历所有通过谓词测试的子模型，将其生成的 `BakedQuad` 聚合在一起，不再受传统单模型 16×16×16 的尺寸限制。

---

## 三、 `WeightedBakedModel` 下沉与随机变体选项移除

在 1.8.9 中，游戏设置包含选项 `allowBlockAlternatives`（方块变体），若玩家关闭该选项，即使方块状态中配置了带权重的随机模型数组，游戏也仅强制渲染第 0 个默认模型。

在 1.9 中：
1. **原版彻底删除了 `allowBlockAlternatives` 设置选项**；
2. 权重随机模型（`WeightedBakedModel`）成为引擎底层强制生效的基础设施，不再允许用户关闭；
3. `Variant` 解析器增加了对权重（`weight`，默认 1）与旋转角度（`x`/`y` 必须为 0/90/180/270）的严格范围检查。

---

## 四、 核心方块状态变动：火方块（`BlockFire`）属性重构

在 1.8.9 中，火方块的方块状态定义（`blockstates/fire.json`）充斥着大量遗留历史的无用属性：
- `flip`：早期的翻转贴图标记；
- `alt`：早期的变体标记；
- `upper`：数值 `0` 或 `1`，代表火是否向上蔓延。

在 1.9 中，`BlockFire` 彻底重构为 `Multipart` 架构，并完成了属性集的彻底清洗：
1. 废除 `flip`、`alt`、`upper` 属性；
2. 引入布尔型属性 `up=true/false`（代表上方是否有火苗）；
3. 任何声明了旧属性的 1.8.9 格式 1 `fire.json` 在 1.9 加载时均会抛出未知属性异常。

---

## 五、 ViaResourcePack `case 2` 的工程实现

针对上述方块状态变动，模组在 [ClassicFireBlockUpgrade.java](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicFireBlockUpgrade.java) 中实现了全自动的方块状态清洗：
```java
// 自动清洗旧版 fire.json 的变体键
for (String key : variants.keySet()) {
    // 移除废弃属性 flip、alt
    // 将旧版 upper=1 转换为 up=true，upper=0 转换为 up=false
}
```
使得带有旧版定制火焰材质的资源包能够无缝在 1.9+ 的新版状态机中正常渲染，无需作者手动重写整个 `multipart` 复杂的拼装配置。
