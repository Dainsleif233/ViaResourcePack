# GUI 与客户端运行时

本节点的大部分补丁行不在资源上：64 个文件里有 37 个属于 `gui/`，但没有改动任何被引用的 sprite id 或资源路径。本文记录这些改动为什么对资源包没有迁移动作。

## 1. 配方书与创造模式物品栏的标签页

- 新增 `gui/components/ItemTabButton.java`（补丁 :296）：通用的物品标签按钮，构造参数是 `Tab` + `WidgetSprites`，渲染时 `blitSprite(sprites.get(true, isSelected()))`。
- `RecipeBookComponent`（:2995）从 `GuiEventListener + Renderable + Updatable + NarratableEntry` 改为继承 `AbstractContainerWidget`，内部改用 `TabNavigationBar` / `TabManager`；`RecipeBookTabButton`（:4110，删除）的职责被 `ItemTabButton` 取代。`TAB_SPRITES` 仍是 `recipe_book/tab` 与 `recipe_book/tab_selected`，尺寸仍是 35×27。
- `CreativeModeInventoryScreen`（:1331）：原来 7 个硬编码的 `container/creative_inventory/tab_{top,bottom}_{unselected,selected}_N` 数组改为按行/序号拼出同名 id，sprite 集合不变。
- `RecipeBookPage`（:3798）：翻页按钮改为内部 `TurnPageButton`，尺寸仍是 12×17，sprite 仍是 `PAGE_{FORWARD,BACKWARD}_SPRITES`。
- `OverlayRecipeComponent`（:2496）：`recipe_book/{furnace,crafting}_overlay*` 的 `WidgetSprites` 从按钮类挪到这里，id 不变。
- `RecipeButton`（:4226）：新增 `recipe_book/slot_highlight_back` 与 `slot_highlight_front` 的绘制（本节点新增的两张 25×25 精灵）。
- `AbstractRecipeBookScreen`（:1158）：宽度判定、布局与按键处理重写；新增 `key.repeatRecipeOrTrade`（重复上一个配方/交易）。

对资源包的意义：**没有路径变化**。旧包覆写的 `recipe_book/tab*`、`container/creative_inventory/tab_*`、`recipe_book/*_overlay*` 仍被同一 id 引用；新增的两张精灵属于「增」，不处理。

## 2. 改进迷雾选项

- `Options`（:168）新增 `improvedFog`（`options.improvedFog`，默认 true）与 `keyRepeatRecipeOrTrade`；`GraphicsPreset`（:51）在快速/均衡/极致画质里分别设为 false/true/true。
- `OptionsRenderState`（:6168）多一个 `improvedFog` 字段；`ChunkSectionsToRender` / `RenderPipelines` 用它决定是否启用 `IMPROVED_FOG`，并用 `CLOUDS_IN_FOG` 进一步区分云雾。
- 这是玩家设置，不是资源包契约。它只影响 [terrain-shaders.md](terrain-shaders.md) 里那两个宏的组合方式。

## 3. 多人 Presence 与信令

- 新增 `multiplayer/signaling/{JsonRpcClient,JsonRpcException,SignalingClient,package-info}.java`（:4798–:5384）：基于 JSON-RPC 的 Presence 客户端，`Minecraft` 构造时创建并连接，`PresenceHandler` 接收状态更新。
- `ClientHandshakePacketListenerImpl`（:4641）改用 `SessionKeyExchange` / `PublicPeerInfo`，`AccountProfileKeyPairManager`（:4604）跟着调整。
- `ClientPacketListener`（:4785）与 `IntegratedServer`（:6287）是配套的协议与 tick 改动。

不涉及任何资源。

## 4. 其它

| 文件 | 改动 | 迁移意义 |
| --- | --- | --- |
| `Camera` | 雾检测改为检查近平面四角，并识别相机所在流体/细雪 | 无 |
| `Hud` | 气泡破裂音效由 `BUBBLE_POP` 改为 `HUD_BUBBLE_POP` | 无（音效事件不是资源路径） |
| `particle/*` | 气泡柱、滴水、水流、白灰粒子的构造参数与音效 | 无 |
| `TextureManager` | 修复重载时 `pendingReload` 的竞态 | 无 |
| `PreferredGraphicsApi` | `DEFAULT` 改为优先 Vulkan | 无 |
| `LevelEventHandler` / `LevelRenderer` | 音效与改进迷雾的云雾目标传递 | 无 |
| `KeyboardHandler` / `Minecraft` | `showOnlyReducedInfo()`、创造模式物品栏入口 | 无 |
| `Tooltip` / `SlotWidget` / `tabs/*` / `ConfirmScreen` 等 | GUI 布局与组件 API 重构 | 无 |

## 5. 分类

- **增**：两张 slot highlight 精灵、32 个语言键、`improvedFog` 选项、新按键。
- **改**：3 张 spectator 精灵（画布不变的美术更新，保留）。
- **零影响**：其余全部。
