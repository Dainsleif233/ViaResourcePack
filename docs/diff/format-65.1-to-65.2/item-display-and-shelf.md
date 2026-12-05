# on_shelf 展示上下文与书架渲染（65.1 → 65.2）

本文是 [README.md](README.md) 的子文档，记录 65.2 新增的 `ON_SHELF` 物品展示上下文、书架渲染的改动，以及对旧包覆写的影响。

## 1. 新展示上下文 OnShelf

- `net/minecraft/client/renderer/block/model/ItemTransforms.java`：记录由 8 个分量扩到 9 个，新增 `ItemTransform fixedFromBottom`；`NO_TRANSFORMS` 相应多一个 `ItemTransform.NO_TRANSFORM`；`getTransform` 的 switch 增加 `case ON_SHELF -> this.fixedFromBottom;`；`fromJson` 对 `ItemDisplayContext.ON_SHELF` 也调用 `getTransform(...)`，因此模型 JSON 的新键是 `display.on_shelf`。
- `net/minecraft/client/resources/model/ResolvedModel.java`：解析模型链时对每个上下文取 `findTopTransform`，加入 `ItemDisplayContext.ON_SHELF`。
- `net/minecraft/client/data/models/ItemModelGenerators.java`：`createFlatModelDispatch` 的展示上下文列表由 `GUI, GROUND, FIXED` 扩为 `GUI, GROUND, FIXED, ON_SHELF`（只影响数据生成）。
- `ItemDisplayContext` 枚举本身不在本补丁内（补丁只含 `net/minecraft/client/` 的类），这里只能从上述消费方确认新常量叫 `ON_SHELF`、序列化名为 `on_shelf`。

## 2. 书架渲染

`net/minecraft/client/renderer/blockentity/ShelfRenderer.java`（+24/−19）：

| 方面 | 65.1 | 65.2 |
|---|---|---|
| 展示上下文 | `ItemDisplayContext.FIXED` | `ItemDisplayContext.ON_SHELF` |
| 渲染入口 | `ItemRenderer.renderUpwardsFrom`（先取包围盒，把物品抬到 `minY = 0` 之上） | `ItemRenderer.renderStatic` + 新增的 `ItemRenderer.getBoundingBox` |
| 朝向角 | `180.0F - direction.toYRot()`（水平） | `-direction.toYRot()` |
| 槽位偏移 | `Vec3((1 - k) * 0.3125, -0.25, 0.25)` | `Vec3((k - 1) * 0.3125, align ? -0.125 : 0.0, -0.25)` |
| 垂直对齐 | 恒定按包围盒上抬 | `ALIGN_ITEMS_TO_BOTTOM` 为真时固定 −0.125；否则按 `ON_SHELF` 包围盒垂直居中 |
| 物品归属 | `ItemOwner.custom(方块中心 + 偏移, 反方向, level)` | `ItemOwner.offsetFromOwner(shelfBlockEntity, 偏移旋转)` |

`ItemRenderer.renderUpwardsFrom` 被删除，`getBoundingBox(ItemStack, ItemDisplayContext, Level, ItemOwner, int)` 是新增的公开查询。

## 3. 原版模型与物品定义

11 个模型只新增一段 `display.on_shelf`（其余内容不变）：

| 文件 | rotation | translation | scale |
|---|---|---|---|
| `models/block/block.json` | `[0, 180, 0]` | `[0, 0, 0]` | `[1, 1, 1]` |
| `models/block/fence_inventory.json` | `[0, 90, 0]` | `[0, 0, 0]` | `[1, 1, 1]` |
| `models/block/custom_fence_inventory.json` | `[0, 90, 0]` | `[0, 0, 0]` | `[1, 1, 1]` |
| `models/block/wall_inventory.json` | `[0, 90, 0]` | `[0, 0, 0]` | `[1, 1, 1]` |
| `models/block/template_anvil.json` | `[0, 90, 0]` | `[0, 0, 0]` | `[1, 1, 1]` |
| `models/block/template_shelf_inventory.json` | `[0, 180, 0]` | `[0, 0, 4]` | `[1, 1, 1]` |
| `models/item/dragon_head.json` | `[0, 0, 0]` | `[0, 2, 0]` | `[1.25, 1.25, 1.25]` |
| `models/item/template_skull.json` | `[0, 0, 0]` | `[0, 8, 0]` | `[2, 2, 2]` |
| `models/item/template_copper_golem_statue.json` | `[0, 0, 180]` | `[0, 8, 0]` | `[1, 1, 1]` |
| `models/item/shield.json` | `[0, 0, 0]` | `[11, 18.5, 8.7]` | `[1.4, 1.4, 1.4]` |
| `models/item/template_bed.json` | `[90, 180, 0]` | `[0, 14.5, 2.5]` | `[0.9375, 0.9375, 0.9375]` |

另有 2 个物品定义（`items/spyglass.json`、`items/trident.json`）在按展示上下文分派的列表里把 `"fixed"` 改为 `"fixed", "on_shelf"`。

## 4. 对旧包覆写的影响

- **覆写了上述 11 个模型之一、但没有写 `on_shelf`**：书架会用 `NO_TRANSFORM` 渲染该物品，原版给的旋转/缩放/平移全部丢失。
- **覆写了 `items/spyglass.json` 或 `items/trident.json`**：选择列表里没有 `on_shelf`，会落到 fallback 分支。
- **作者自己的自定义模型**：65.1 与 65.2 都一样没有 `on_shelf`，只是 65.1 的书架读 `display.fixed`、65.2 读 `display.on_shelf`。作者过去为书架调过的 `fixed` 现在只在物品展示框等场合生效。
- `display.fixed` 不再被书架消费，这一点无法通过迁移恢复原观感：书架的位置、朝向、缩放与对齐逻辑同时都变了。

## 5. 迁移判定

- 红线 12「增」：`on_shelf` 是新键、新上下文，不补齐、不伪造。
- 不建议把 `display.fixed` 复制成 `display.on_shelf`：原版自己也只给 11 个模型显式写了 `on_shelf`（`item/generated` 等常见父模型并没有），机械复制会让旧包与原版行为不一致，而且 `fixed` 的语义（展示框里的固定姿态）与 `on_shelf` 的语义（书架槽位）不同。
- 可选的诊断（P2）：仅当包覆写的正是这 11 个模型之一且缺少 `on_shelf` 时告警，提示书架显示会退回无变换。默认不做，避免噪声。
