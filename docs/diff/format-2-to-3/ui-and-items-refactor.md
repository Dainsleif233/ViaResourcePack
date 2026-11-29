# UI 本地化、物品空值重构与杂项模型调整

> 依据源码补丁：[1.10.2@feather..16w32a@feather.patch](../../../refer/diff/1.10.2@feather..16w32a@feather.patch)
> 核心涉及文件：
> - 旁观者菜单：`net/minecraft/client/gui/spectator/`（`RootCategory.java`, `SpectatorMenu.java`, `TeleportToPlayerCategory.java`, `TeleportToTeamCategory.java`, `PlayerMenuItem.java`）
> - 容器界面：`net/minecraft/client/gui/screen/game/inventory/`（`InventoryMenuScreen.java`, `CreativeInventoryScreen.java`, `AnvilScreen.java`, `VillagerScreen.java`, `HorseScreen.java`）
> - 物品渲染与实体展示：`net/minecraft/client/render/entity/`（`ItemRenderer.java`, `ItemEntityRenderer.java`, `ItemFrameRenderer.java`）与 `ItemInHandRenderer.java`
> - 模型与方块状态：`net/minecraft/client/render/model/block/ModelBakery.java`、`net/minecraft/client/resource/model/BlockModelShaper.java`
> - 协议与版本标识：`net/minecraft/client/gui/screen/menu/multiplayer/ConnectScreen.java`、`ServerListEntry.java`、`ResourcePacks.java` 等

---

## 一、 旁观者模式菜单全文本地化（`TranslatableText`）

在 1.10.2 及更早版本中，旁观者模式（Spectator Mode）的快捷交互菜单中大量使用硬编码英文字符串（`LiteralText`），导致非英语语言环境下旁观者界面的提示与按钮无法被翻译。

在快照 `16w32a` 中，Mojang 对旁观者菜单进行了彻底的国际化改造，将所有硬编码英文字符串替换为标准的 `TranslatableText` 翻译键，使资源包可以通过 `assets/minecraft/lang/*.lang`（1.11+ 小写化规范后）完全定制和翻译旁观者交互文本。

### 1. 旁观者菜单翻译键变更对照表

| 源码类文件 | 原版 1.10.2 硬编码字面量（`LiteralText`） | 16w32a 规范化翻译键（`TranslatableText`） | 语义与显示位置 |
| --- | --- | --- | --- |
| `RootCategory.java` | `"Press a key to select a command, and again to use it."` | `spectatorMenu.root.prompt` | 根菜单顶部操作提示语 |
| `SpectatorMenu.java` | `"Close menu"` | `spectatorMenu.close` | 关闭菜单选项的悬浮/提示文本 |
| `SpectatorMenu.java` | `"Previous Page"` | `spectatorMenu.previous_page` | 翻页按钮（上一页）提示文本 |
| `SpectatorMenu.java` | `"Next Page"` | `spectatorMenu.next_page` | 翻页按钮（下一页）提示文本 |
| `TeleportToPlayerCategory.java` | `"Select a player to teleport to"` | `spectatorMenu.teleport.prompt` | 传送至玩家子菜单的顶部提示语 |
| `TeleportToPlayerCategory.java` | `"Teleport to player"` | `spectatorMenu.teleport` | 根菜单中「传送至玩家」分类选项标题 |
| `TeleportToTeamCategory.java` | `"Select a team to teleport to"` | `spectatorMenu.team_teleport.prompt` | 传送至队伍子菜单的顶部提示语 |
| `TeleportToTeamCategory.java` | `"Teleport to team member"` | `spectatorMenu.team_teleport` | 根菜单中「传送至队伍成员」分类选项标题 |

### 2. 源码改动实证（以 `SpectatorMenu.java` 为例）

```java
// 翻页菜单项的文本呈现方法（由混淆签名 H_() 调整为 G_()）
public Text G_() {
    return this.slot < 0
        ? new TranslatableText("spectatorMenu.previous_page")
        : new TranslatableText("spectatorMenu.next_page");
}

// 关闭菜单项的文本呈现方法
public Text G_() {
    return new TranslatableText("spectatorMenu.close");
}
```

对资源包制作者的影响：
- 在 1.11（格式 3）资源包中，汉化包或定制资源包可直接在 `assets/minecraft/lang/zh_cn.lang` 中提供对应翻译：
  ```properties
  spectatorMenu.root.prompt=按下按键选择命令，再次按下使用命令。
  spectatorMenu.close=关闭菜单
  spectatorMenu.previous_page=上一页
  spectatorMenu.next_page=下一页
  spectatorMenu.teleport.prompt=选择要传送到的玩家
  spectatorMenu.teleport=传送到玩家
  spectatorMenu.team_teleport.prompt=选择要传送到的队伍
  spectatorMenu.team_teleport=传送到队伍成员
  ```

---

## 二、 `ItemStack.EMPTY` 架构性重构与客户端界面适配

在 Minecraft 历史代码中，物品堆（`ItemStack`）的“空”状态长期由 Java 原生 `null` 表示。这导致在客户端渲染、鼠标拖拽、合成槽位交互以及提示框渲染中，四处充斥着脆弱的 `itemStack != null` 检查，极易引发空指针异常（`NullPointerException`）。

`16w32a` 启动了 Minecraft 历史上最具影响力的架构重构之一：**全面引入 `ItemStack.EMPTY` 单例对象**，彻底废除 `null` 作为空物品堆的用法。

### 1. 核心范式演进

| 操作维度 | 1.10.2（旧范式） | 16w32a（新范式） |
| --- | --- | --- |
| 空物品表示 | `null` | `ItemStack.EMPTY` |
| 空状态判断 | `itemStack == null` / `itemStack.size == 0` | `itemStack.isEmpty()` |
| 存在性判断 | `itemStack != null` | `!itemStack.isEmpty()` |
| 数量清零行为 | 数量减至 0 后往往置为 `null` | 内部自动标记为 `EMPTY` 或保持非空不可变单例 |
| 容器槽位初始化 | 默认为 `null` | 统一赋初值 `ItemStack.EMPTY` |

### 2. 客户端主要界面的具体受影响点

#### (1) `InventoryMenuScreen.java`（通用容器与玩家背包界面）
- **字段默认值**：
  ```java
  // 补丁 1347-1358 行：彻底告别 null
  private ItemStack touchDraggedItem = ItemStack.EMPTY;
  private ItemStack touchDropReturningItem = ItemStack.EMPTY;
  private ItemStack shiftClickedItem = ItemStack.EMPTY;
  ```
- **光标物品获取与渲染**：
  从原本的 `itemStack = this.touchDraggedItem == null ? playerInventory.getCursorItem() : this.touchDraggedItem;` 与 `if (itemStack != null)` 判定，改为统一的 `!itemStack.isEmpty()`。
- **槽位渲染与双击拾取**：
  双击合并同类物品时，检查槽位物品是否与光标物品匹配不再允许 `null` 穿透，而是通过 `!itemStack.isEmpty()` 保护。

#### (2) `CreativeInventoryScreen.java`（创造模式物品栏）
- **丢弃物品**：
  在屏幕外点击丢弃物品后，原本执行 `playerInventory.setCursorItem(null);`，改为 `playerInventory.setCursorItem(ItemStack.EMPTY);`。
- **清空背包按键**：
  清空槽位发送网络包时，原本调用 `addItemToCreativeMenu(null, k)`，改为 `addItemToCreativeMenu(ItemStack.EMPTY, k)`。
- **搜索与列表容器**：
  引入 `DefaultedList<ItemStack>`，空项使用 `ItemStack.EMPTY` 填充，避免旧版中数组 `null` 导致的遍历越界或空指针。

#### (3) `AnvilScreen.java`（铁砧命名与修复界面）
- 重命名输入框联动：
  ```java
  // 补丁 1245-1253 行
  public void a(InventoryMenu inventoryMenu, int i, ItemStack itemStack) {
      if (i == 0) {
          this.renameTextField.setText(itemStack.isEmpty() ? "" : itemStack.getHoverName());
          this.renameTextField.setEditable(!itemStack.isEmpty());
          if (!itemStack.isEmpty()) {
              this.sendRenameUpdates();
          }
      }
  }
  ```

#### (4) `VillagerScreen.java`（村民交易界面）
- 交易输入物品 1、输入物品 2（第二项可选）及输出物品的渲染、Tooltip 提示框，全部将 `itemStack2 != null` 替换为 `!itemStack2.isEmpty()`。

#### (5) `HorseScreen.java`（马匹界面）
- 界面箱子槽位与马铠槽位的背景贴图绘制逻辑重构：
  ```java
  // 1.10.2: if (this.horse.getType().hasArmor())
  // 16w32a:
  if (this.horse.hasArmorSlot()) {
      this.drawTexture(k + 7, l + 35, 0, this.backgroundHeight + 54, 18, 18);
  }
  ```
  不再依赖已废除的 `HorseType` 枚举，而是由 `horse.hasArmorSlot()` 动态决定是否渲染马铠槽背景。

### 3. 物品与第一人称渲染器调整

- **`ItemInHandRenderer.java`**：
  主手与副手持有物品初始字段由 `null` 变更为 `ItemStack.EMPTY`：
  ```java
  private ItemStack itemInMainHand = ItemStack.EMPTY;
  private ItemStack itemInOffHand = ItemStack.EMPTY;
  ```
  第一人称手部渲染 `renderHandInFirstPerson` 参数由 `@Nullable ItemStack itemStack` 规范化为非空 `ItemStack itemStack`，仅在 `!itemStack.isEmpty()` 时执行物品变换与网格提交。
- **`ItemRenderer.java`**：
  `render(BakedModel, int, ItemStack)` 的默认重载入参由 `null` 变为 `ItemStack.EMPTY`；`renderQuads` 中计算颜色遮罩（Tint Index）的条件改为 `boolean bl = i == -1 && !itemStack.isEmpty();`。
- **`ItemFrameRenderer.java`**：
  展示框中展示地图（`Items.FILLED_MAP`）或普通物品的判定从 `itemFrameEntity.getDisplayItem() != null` 改为 `!itemFrameEntity.getDisplayItem().isEmpty()`，展示框物品堆数量重置采用 `itemEntity.getItem().setSize(1)` 封装方法而非直接操作公有字段 `size`。

---

## 三、 方块与物品模型烘焙微调

补丁在模型系统中有两处关键的细节修复，为特殊方块和空气物品提供了明确的占位与规避策略：

### 1. `ModelBakery.java`：显式注册空气方块变体列表（行 `3603`）

```java
this.itemVariants.put(Items.SPLASH_POTION, Lists.newArrayList(new String[]{"bottle_splash"}));
this.itemVariants.put(Items.LINGERING_POTION, Lists.newArrayList(new String[]{"bottle_lingering"}));
// 新增：为空气方块显式绑定空列表
this.itemVariants.put(Item.byBlock(Blocks.AIR), Collections.emptyList());
this.itemVariants.put(Item.byBlock(Blocks.FENCE_GATE), Lists.newArrayList(new String[]{"oak_fence_gate"}));
```

- **改动原因**：在引入 `ItemStack.EMPTY` 后，空物品的底层 `Item` 实际关联的是 `Blocks.AIR`。为了防止模型烘焙器在初始化物品模型映射（`itemVariants`）时试图去加载 `air.json` 导致报出缺少模型定义警告，原版显式为 `Item.byBlock(Blocks.AIR)` 注册了 `Collections.emptyList()`。

### 2. `BlockModelShaper.java`：结构空位（`STRUCTURE_VOID`）忽略属性注册（行 `4043`）

```java
this.registerModelProvider(
    Blocks.AIR,
    Blocks.BARRIER,
    Blocks.PORTAL,
    Blocks.END_PORTAL,
    Blocks.WATER,
    Blocks.FLOWING_WATER,
    Blocks.LAVA,
    Blocks.FLOWING_LAVA,
    Blocks.PISTON_EXTENSION,
    Blocks.PISTON_HEAD,
    Blocks.WALL_SIGN,
    Blocks.WALL_BANNER,
    Blocks.STANDING_BANNER,
    Blocks.END_GATEWAY,
    Blocks.STRUCTURE_VOID // 16w32a 新增
);
```

- **改动原因**：`STRUCTURE_VOID`（1.10 引入的结构空位方块）在 1.10.2 之前未被纳入 `BlockModelShaper` 的无渲染模型过滤集合，16w32a 将其显式列入忽略状态属性并使用内置空渲染的方块名单中，与屏障（`BARRIER`）、末地折跃门（`END_GATEWAY`）等保持一致。

---

## 四、 网络协议版本号跃迁与快照标识

快照 `16w32a` 伴随了实体系统与物品空值的大规模重构，网络数据包格式发生重大破坏性变更，因此网络协议版本号从 1.10.2 的 `210` 跃升至 `301`：

| 源码位置 | 补丁代码 | 语义 |
| --- | --- | --- |
| `Minecraft.java`（行 `219`） | `Display.setTitle("Minecraft 16w32a");` | 客户端窗口标题从 `"Minecraft 1.10.2"` 改为快照版本号 |
| `ConnectScreen.java`（行 `1450`） | `connection.send(new HandshakeC2SPacket(301, string, i, NetworkProtocol.LOGIN));` | 登录握手数据包中携带协议版本号 `301` |
| `MultiplayerServerListPinger.java`（行 `2010`） | `connection.send(new HandshakeC2SPacket(301, ..., NetworkProtocol.STATUS));` | 服务器列表 Ping 查询携带协议版本号 `301` |
| `ServerListEntryWidget.java`（行 `1997–1998`） | `entry.protocol > 301` / `entry.protocol < 301` | 服务器列表中版本过新/过旧提示阈值更新为 `301` |
| `ServerListEntry.java`（行 `2276–2279`） | `public int protocol = 301; public String version = "16w32a";` | 默认服务器实体协议号和版本字符串更新 |
| `ResourcePacks.java`（行 `4150`） | `map.put("X-Minecraft-Version", "16w32a");` | 向服务器请求下载资源包时，HTTP 请求头携带客户端版本号 |

---

## 五、 与 ViaResourcePack 转换规则的边界关联

通过对 UI 本地化、`ItemStack.EMPTY` 以及模型系统的源码审视，明确 ViaResourcePack 在 `format-2-to-3`（`case 3`）中的职责边界：

1. **翻译键本地化**：
   - 旁观者菜单新增的 `spectatorMenu.*` 属于**原版新增翻译项**。
   - 按照 AGENTS.md 红线 12（*只迁移旧包既有内容的定义变更，不管新版本新加内容*）：模组**绝不**为旧资源包无中生有地合成或伪造这些翻译键，旧包缺失这些键时自动由游戏内置的原版语言文件进行回退兜底。
2. **`ItemStack.EMPTY` 与模型**：
   - 空物品重构属于客户端运行时内存与协议逻辑，不改变磁盘资源包中物品模型 JSON（`models/item/*.json`）的存储结构。
   - `ModelBakery` 对 `Blocks.AIR` 的空列表绑定说明资源包中不需要、也不应提供 `air.json`，转换器无需为空气方块生成任何补丁模型。
3. **文件名小写化是 format 3 转换的核心**：
   - UI 界面与材质渲染在 16w32a 全面小写化。资源包中所有的 GUI 贴图（如 `textures/gui/container/creative_inventory/tab_inventory.png` 等）必须保持全小写路径，这与模组在 `ClassicPackUpgrades.lowercaseAssets` 中执行的物理重命名完全相符。
