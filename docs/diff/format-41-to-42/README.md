# Format 41 → 42 源码级变更分析（1.21.2-pre2 → 1.21.2-pre3）

> 依据：[refer/diff/41-42.patch](../../../refer/diff/41-42.patch)（4 文件、6 hunk、`+7/−6`，全部位于 `net/minecraft/client/**`）。
> 版本锚点：`ReportEnvironment.java` 补丁 :58-65，`"1.21.2-pre2"` → `"1.21.2-pre3"`。
> 快照比对：1.21.2-pre2 客户端 JAR sha1 `ddce56810f6776f29638f519c06f129fd3b74038`（27,838,346 B，`pack_version` resource 41 / data 57，world 4074）→ 1.21.2-pre3 `01fed581af41d3dab1fd08f6b1534e9f7b3fc05a`（27,842,479 B，resource 42 / data 57，world 4075）。

## 核心结论

1. **本边界只有一个资源变化，而且是纯新增**：`assets/` 从 8689 条到 8690 条，新增 `textures/gui/sprites/container/bundle/slot_background.png`，删除 0、内容变更 0。
2. **该精灵是新增的 GUI 精灵**：`ClientBundleTooltip` 新增常量 `SLOT_BACKGROUND_SPRITE`，在物品格子**未高亮**时绘制背景（高亮时仍用 `slot_highlight_back`/`slot_highlight_front`）。属新内容，红线 12 不补齐。
3. **另外两个文件与资源无关**：`SmithingScreen.hasRecipeError` 改为委托 `SmithingMenu.hasRecipeError()`；`ServerList.set` 用 `Objects.equals` 比较服务器名以避免空值 NPE。
4. **项目对 42 是 pass-through，且这就是完整实现**：`PackFormatHistory.FORMATS` 含 42，`IntermediatePackUpgrades` 的 switch 没有 `case 42`，落 `default: break`；本边界没有「删」「挪」「改到不可迁移」的对象。

## 1. 版本跃迁与文件分组

1.21.2-pre2 → 1.21.2-pre3，资源包格式 41 → 42，world_version 4074 → 4075。补丁覆盖 4 个文件，全部在 `net/minecraft/client/**`：

| 组 | 文件数 | 内容 |
|---|---|---|
| A 版本锚点 | 1 | `ReportEnvironment` |
| B 界面 | 2 | `SmithingScreen`、`ClientBundleTooltip` |
| C 多人服务器列表 | 1 | `ServerList` |

### 1.1 快照与资产差分

| 项 | 1.21.2-pre2 | 1.21.2-pre3 |
|---|---|---|
| `pack_version` | resource 41 / data 57 | resource 42 / data 57 |
| `world_version` | 4074 | 4075 |
| `assets/` 条目 | 8689 | 8690 |

资产差分：**新增 1、删除 0、内容变更 0**。

| 动作 | 路径 |
|---|---|
| 新增 | `assets/minecraft/textures/gui/sprites/container/bundle/slot_background.png` |

`shaders/`、`atlases/`、`font/`、`lang/`、`models/`、`blockstates/` 在两版之间零增删改。

## 2. 变更分类与处置判定（红线 12–14）

### 2.1 增：新 GUI 精灵，不迁移

`ClientBundleTooltip` 在渲染 bundle 提示框的每个物品格子时：

```java
if (bl) {
   guiGraphics.blitSprite(RenderType::guiTextured, SLOT_HIGHLIGHT_BACK_SPRITE, j, k, 24, 24);
} else {
   guiGraphics.blitSprite(RenderType::guiTextured, SLOT_BACKGROUND_SPRITE, j, k, 24, 24);
}
```

其中 `bl` 表示该格是否为高亮格。`slot_background.png` 是 1.21.2-pre3 才出现的精灵（1.21.2-pre1 与 pre2 的 JAR 中都没有），旧资源包不可能提供它。按红线 12/13「增：不处理，必要时用默认值」，项目不创建该文件，交由原版默认资源兜底。

### 2.2 改：锻造台错误提示改由菜单判定

`SmithingScreen.hasRecipeError` 原来自己检查 0/1/2 槽有物品且结果槽为空，现在直接返回 `((SmithingMenu)this.menu).hasRecipeError()`。纯 Java 逻辑归属调整，不涉及资源。

### 2.3 改：服务器列表空值安全

`ServerList.set` 把 `serverData2.name.equals(serverData.name)` 改为 `Objects.equals(serverData2.name, serverData.name)`，避免名字为 null 时抛 NPE。与资源包无关。

### 2.4 删 / 挪：无

本边界没有任何资源被删除或改名，也没有「目标处已有文件」的挪动场景。

## 3. 子文档索引

本边界只有 4 个文件、1 个新增精灵，全部内容已在上文 inline 说明，不再拆分子文档。

## 4. 迁移实现对比

| 变更 | 类别 | 判定 | 项目实现 |
|---|---|---|---|
| `container/bundle/slot_background.png` | 增 | 不迁移（红线 12） | pass-through |
| `SmithingScreen` 错误提示委托 | 引擎内部 | 无资源语义 | pass-through |
| `ServerList` 空值安全 | 引擎内部 | 无资源语义 | pass-through |
| 删除 / 改名资源 | 无 | 无需处置 | pass-through |

### 4.1 结论：pass-through 即完整实现

`PackFormatHistory`（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java`）的 `FORMATS` 已含 42；`IntermediatePackUpgrades`（`core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java`）的 switch 没有 `case 42`，落到 `default: break`。

本边界没有「删」、没有「挪」、也没有「改到不可迁移」的对象：唯一的资源变化是新增精灵，不需要旧包做任何动作。因此不实现 case 42 就是完整实现，`docs/research/migration-gaps.md` 也不新增 42 行。

## 5. 观察项

1. **补丁端点的选择**：42 在 `1.21.2-pre3` 首次出现，补丁比较的是紧邻的 pre2 → pre3；pre1 与 pre2 的 resource 版本都是 41，因此 41 的完整区间是 pre1 到 pre2。
2. **补丁里带 `/` 的字符串字面量只有 1 处**：新增的 `container/bundle/slot_background`。没有任何既有资源路径被改写。
3. **`bundle_progressbar_*` 与 `slot_highlight_*` 未变**：bundle 提示框的其他精灵路径与内容都保持原样，旧包覆写继续生效。
4. **复核方式**：`git apply --numstat refer/diff/41-42.patch` 核对文件数与增减行；用 `unzip -l` 对比两个客户端 JAR 的 `assets/` 条目即可复现「+1/−0/0 变更」。
