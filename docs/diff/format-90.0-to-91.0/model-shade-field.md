# 模型元素的 shade 字段 → shade_direction_override

## 1. 字段变化

旧（90.0 及以前，`CuboidModelElement.Deserializer`）：

```json
{ "from": [0, 0, 0], "to": [16, 16, 16], "shade": false, "faces": { ... } }
```

- `shade` 是 boolean，默认 `true`；非 boolean 直接抛 `JsonParseException("Expected 'shade' to be a Boolean")`。

新（91.0 起）：

```json
{ "from": [0, 0, 0], "to": [16, 16, 16], "shade_direction_override": "up", "faces": { ... } }
```

- `shade_direction_override` 是可选的 `Direction` 名（`down`/`up`/`north`/`south`/`east`/`west`），默认 `null`。
- 值非法时抛 `JsonParseException("Unknown shade direction override: " + name)`。
- `shade` 字段被完全忽略（不再读取，也不再报错）。

## 2. 语义映射

`BlockModelLighter`（补丁 2763-2800）把原来的三元表达式收进 `getDirectionalBrightness`：

```java
Direction shadeDirectionOverride = quad.materialInfo().shadeDirectionOverride();
return shadeDirectionOverride != null
    ? cardinalLighting.byFace(shadeDirectionOverride)
    : cardinalLighting.byFace(actualDirection);
```

| 旧写法 | 旧行为 | 新写法 | 新行为 |
|--------|--------|--------|--------|
| 不写（默认） | `byFace(面朝向)` | 不写 | `byFace(面朝向)`（相同） |
| `"shade": true` | `byFace(面朝向)` | 不写 | 同上 |
| `"shade": false` | `cardinalLighting.up()` | `"shade_direction_override": "up"` | `byFace(UP)`（等于 `up()`） |

因此等价迁移只有两条：`shade: false` → `shade_direction_override: "up"`；`shade: true` → 删除该字段。

## 3. JAR 实证

26.3-snapshot-2 → 26.3-snapshot-3 的 `assets/minecraft/models/` 差分（脚本见 `build/viarp-91-evidence/`）：

| 变化 | 模型数 | 例子 |
|------|-------:|------|
| `shade: false` → `shade_direction_override: "up"` | 75 | `block/cross.json`、`block/template_torch.json`、`block/vine.json`、`block/ladder.json`、`block/crop.json` |
| 删除显式的 `shade: true` | 1 | `block/mossy_carpet_side.json` |
| 新增 `shade_direction_override: "north"` | 4 | `block/flowerbed_1..4.json` |

- 91.0 的 JAR 里已经没有任何模型含 `shade` 字段；`shade_direction_override` 只出现 `up` 与 `north`。
- `flowerbed_1..4` 的变化是纯新增（旧模型本来没有 `shade`），属于原版对该模型外观的再调校，不能当作迁移规则。

## 4. 当前实现

`core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java`：

- `:145-146`：`else if (major == 91 && minor == 0) { migrateElementShade(workspace); }`
- `:384-415` `migrateElementShade`：
  - 遍历 `models/**/*.json`（`isGeometry`，`:734-737`，所有命名空间）；
  - 逐个 `elements[]`：`shade` 为 boolean 且没有冲突的 `shade_direction_override` 时，删除 `shade`，`false` 则写入 `"up"`；
  - `shade` 非 boolean，或 `shade: false` 与已有的非 `up` override、或 `shade: true` 与任何 override 同时存在时，告警并原样保留（`"91.0: retained invalid/conflicting elements[].shade in " + file`）。

与 JAR 实证一致。缺口只有一个：**没有单元测试**（`core/src/test/java/top/syshub/viarp/convert/` 下没有 `ModernFormat91UpgradeTest`）。

## 5. 建议的测试用例

1. `shade: false` → 字段消失、出现 `shade_direction_override: "up"`；
2. `shade: true` → 字段消失、不出现 override；
3. `shade: false` + 已有 `up` → 不告警、保留 `up`；
4. `shade: false` + 已有 `north` → 告警、两者都保留；
5. `shade` 为字符串 → 告警、原样保留；
6. 没有 `elements` 的模型（如纯 parent 模型）不被改写、不产生空写回；
7. 自定义命名空间模型同样迁移（字段是加载器级契约，不是原版资源）。
