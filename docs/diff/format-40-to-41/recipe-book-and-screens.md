# 配方书、搜索树与容器界面

> 覆盖 `ClientRecipeBook`、`ClientPacketListener`、`SessionSearchTrees`、`SearchRecipeBookCategory`、`RecipeBookComponent`、`OverlayRecipeComponent`、`CraftingRecipeBookComponent`、`FurnaceRecipeBookComponent`、`GhostSlots`、`RecipeBookPage`、`RecipeToast`、`RecipeButton`、`RecipeBookTabButton`、`StonecutterScreen`、`FurnaceScreen`、`BlastFurnaceScreen`、`SmokerScreen`。结论：**零资源包定义变更**。

## 1. 两条类型替换

本组 17 个文件几乎全部是同一对类型重命名/拆分：

| 旧 | 新 |
|---|---|
| `SlotDisplay.ResolutionContext`（`ResolutionContext.forLevel(level)`） | `ContextMap`（`SlotDisplayContext.fromLevel(level)`） |
| `BasicRecipeBookCategory`（枚举常量） | `RecipeBookCategories`（常量表）与 `RecipeBookCategory` / `ExtendedRecipeBookCategory` 接口 |

`ResolutionContext` 是 `SlotDisplay` 的内部类，现在改为通用上下文容器 `ContextMap`，由 `SlotDisplayContext` 构造；调用点（`resolveForFirstStack`、`resolveForStacks`、`resultItems`）的语义不变，只是参数类型换了。

分类层次变成两层：`RecipeBookCategory` 是最细的分类，`ExtendedRecipeBookCategory` 是配方书标签/搜索页使用的聚合分类（`SearchRecipeBookCategory implements ExtendedRecipeBookCategory`），原来的 `BasicRecipeBookCategory` 枚举被 `RecipeBookCategories` 常量表取代。

## 2. 配方书数据模型

- `ClientRecipeBook`：`collectionsByTab` 的键从 `RecipeBookCategory` 改为 `ExtendedRecipeBookCategory`；`rebuildCollections` 与 `categorizeAndGroupRecipes` 改用 `RecipeBookCategory`；新增 `clear()` 清空 `known` 与 `highlight`。
- `ClientPacketListener.handleRecipeBookAdd`：当包的 `replace()` 为真时先调用 `clientRecipeBook.clear()` 再逐条加入。这是同步协议语义，与资源包无关。
- `SessionSearchTrees`：配方全文搜索用 `ContextMap` 解析结果物品。

## 3. 界面组件

| 文件 | 变化 |
|---|---|
| `RecipeBookComponent` | 抽象方法 `fillGhostRecipe(..., ContextMap)`；`TabInfo` record 的 `category` 改为 `ExtendedRecipeBookCategory`；标签页判断改用新接口 |
| `GhostSlots` | `setInput`/`setResult`/`setSlot` 的参数改为 `ContextMap` |
| `OverlayRecipeComponent` | `init` 与内部按钮构造/ `calculateIngredientsPositions` 全部改用 `ContextMap`，顺带把参数列表折行 |
| `CraftingRecipeBookComponent` / `FurnaceRecipeBookComponent` | `TabInfo` 常量改用 `RecipeBookCategories`；`fillGhostRecipe` 参数改为 `ContextMap` |
| `RecipeBookPage` / `RecipeButton` / `RecipeToast` / `StonecutterScreen` | 同上：`ResolutionContext` → `ContextMap` |
| `RecipeBookTabButton` | `getCategory()` 返回 `ExtendedRecipeBookCategory` |
| `FurnaceScreen` / `BlastFurnaceScreen` / `SmokerScreen` | `TABS` 常量由 `BasicRecipeBookCategory.*` 改为 `RecipeBookCategories.*` |

## 4. 资源包侧结论

配方书分类与配方内容在 1.21.2 已是数据包/服务端驱动（`RecipeDisplay`、`SlotDisplay`、`RecipeDisplayId`），客户端只负责展示。本组改动全部是客户端展示层的类型重构，**不涉及任何 `assets/` 路径、字段或 schema**，旧资源包无需迁移。
