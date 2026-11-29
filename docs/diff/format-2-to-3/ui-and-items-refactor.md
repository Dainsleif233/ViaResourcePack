# UI 本地化、物品空值重构与杂项模型调整

> 依据源码补丁：[1.10.2@mcp..1.11@mcp.patch](../../../refer/diff/1.10.2@mcp..1.11@mcp.patch)
> 核心涉及文件：
> - 旁观者菜单：`net/minecraft/client/gui/spectator/`（`BaseSpectatorGroup.java: 6069–6088`、`SpectatorMenu.java: 6089–6123`、`categories/TeleportToPlayer.java: 6124–6153`、`categories/TeleportToTeam.java: 6154–6201`）
> - 容器界面与渲染：`net/minecraft/client/gui/inventory/`（`GuiContainerCreative.java`、`GuiInventory.java`、`GuiAnvil.java`、`GuiMerchant.java`、`GuiScreenHorseInventory.java`、`GuiShulkerBox.java: 6028–6068` 等 90 余个 GUI 类）
> - 物品渲染：`net/minecraft/client/renderer/RenderItem.java`（`10108–10317`）
> - 模型烘焙与解析：`net/minecraft/client/renderer/block/model/ModelBakery.java`（`10357–10439`）、`BlockPart.java`（`10318–10337`）、`ModelResourceLocation.java`（`10440–10458`）
> - 粒子系统：`net/minecraft/client/particle/ParticleManager.java`（`8536–8640`）、`ParticleSpit.java`（新增类，`8791–8818`）、`ParticleTotem.java`（新增类，`8819–8851`）
> - 网络握手与客户端版本：`net/minecraft/client/Minecraft.java`（`19–669`）、`GuiConnecting.java`（`7256–7257`）、`ServerData.java`（`7497–7499`）、`ResourcePackRepository.java`（`14739–14740`）

---

## 一、 旁观者菜单文本全翻译化（I18n）

在 1.10.2 中，旁观者模式（Spectator Mode）的菜单项提示文本存在大量直接写死在 Java 代码中的英文硬编码（如 `"Press a number to select a player, or use the scroll wheel"`、`"Close menu"` 等），导致非英语玩家在旁观者模式下的菜单文字无法被翻译。

在 1.11 补丁中，Mojang 将这些硬编码字符串全面替换为标准的可翻译组件（`TextComponentTranslation`）：

| 源码文件（补丁行号） | 1.10.2 硬编码字符串 | 1.11 替换后的翻译键（I18n Key） | 语义说明 |
| --- | --- | --- | --- |
| `spectator/BaseSpectatorGroup.java` (`6077`) | `new TextComponentString("Press a number...")` | `new TextComponentTranslation("spectatorMenu.teleport.prompt")` | 提示玩家按数字键选择传送目标 |
| `spectator/SpectatorMenu.java` (`6097`) | `new TextComponentString("Close menu")` | `new TextComponentTranslation("spectatorMenu.close")` | 关闭旁观者菜单项 |
| `spectator/SpectatorMenu.java` (`6106`) | `new TextComponentString("Previous page")` | `new TextComponentTranslation("spectatorMenu.previous_page")` | 旁观者菜单上一页 |
| `spectator/SpectatorMenu.java` (`6115`) | `new TextComponentString("Next page")` | `new TextComponentTranslation("spectatorMenu.next_page")` | 旁观者菜单下一页 |
| `spectator/categories/TeleportToPlayer.java` (`6132`) | `new TextComponentString("Press a number...")` | `new TextComponentTranslation("spectatorMenu.teleport.prompt")` | 传送至玩家分类提示 |
| `spectator/categories/TeleportToTeam.java` (`6162`) | `new TextComponentString("Select a team...")` | `new TextComponentTranslation("spectatorMenu.team_teleport.prompt")` | 传送至队伍分类提示 |

**对资源包的影响**：
- 资源包若想自定义旁观者菜单的文本，在 1.11（格式 3）起只需在其语言文件（`assets/minecraft/lang/en_us.lang`、`zh_cn.lang`）中重写上述 `spectatorMenu.*` 键值即可生效。

---

## 二、 客户端全面重构：`ItemStack.EMPTY` 与 GUI 容器更新

在 Minecraft 历史代码中，空物品堆（Empty ItemStack）一直由 Java 原生引用 `null` 表示，这引发了极高频次的 `NullPointerException`，且在每一处 GUI 渲染、拖拽、合并操作中都充斥着冗余的 `stack != null` 防御性判空。

在 1.11 中，Mojang 引入了著名的 **Null Object 模式**，定义了全局单例 `ItemStack.EMPTY`，并将整个客户端界面与物品渲染彻底重构：

### 1. 90+ GUI 容器界面的全面判空改造

源码补丁展示，客户端几乎所有 GUI 类（包括创造模式背包、铁砧、附魔台、信标、潜影箱等）全部进行了重构：
- 将所有 `itemStack != null` 判定重构为 `!itemStack.isEmpty()`；
- 将所有返回 `null` 或传入 `null` 的槽位操作重构为 `ItemStack.EMPTY`；
- 将老旧的字段名 `fontRendererObj` 全局规范化简化为 `fontRenderer`。

### 2. 潜影箱容器界面（`GuiShulkerBox.java`）

1.11 新增了潜影箱专用的 GUI 界面类 `GuiShulkerBox.java`（补丁行号 `6028–6068`）：
- 引用专属贴图：`textures/gui/container/shulker_box.png`；
- 布局结构继承经典单箱设计，标题动态绘制为潜影箱或其染色名称。

### 3. `RenderItem.java` 物品渲染层的空安全

在 `net/minecraft/client/renderer/RenderItem.java`（行 `10108–10317`）中：
- `renderModel(IBakedModel, int)` 内部默认调用改为传入 `ItemStack.EMPTY`；
- `renderItem(ItemStack, IBakedModel)` 从 `if (itemStack != null)` 改为 `if (!itemStack.isEmpty())`；
- `renderQuads` 中的着色染色判定从 `boolean bl = i == -1 && itemStack != null;` 重构为 `boolean bl = i == -1 && !itemStack.isEmpty();`。

---

## 三、 模型烘焙与图集依赖微调

### 1. `ModelBakery.java`：16 色潜影箱顶面图集依赖（行 `10357–10439`）

在 1.11 之前，`ModelBakery` 维护了特殊的缝合纹理列表（如护甲槽位占位符）。1.11 在此列表中新增了 16 种颜色的潜影箱顶面贴图依赖：

```java
new ResourceLocation("items/empty_armor_slot_shield"),
new ResourceLocation("blocks/shulker_top_white"),
new ResourceLocation("blocks/shulker_top_orange"),
new ResourceLocation("blocks/shulker_top_magenta"),
new ResourceLocation("blocks/shulker_top_light_blue"),
new ResourceLocation("blocks/shulker_top_yellow"),
new ResourceLocation("blocks/shulker_top_lime"),
new ResourceLocation("blocks/shulker_top_pink"),
new ResourceLocation("blocks/shulker_top_gray"),
new ResourceLocation("blocks/shulker_top_silver"),
new ResourceLocation("blocks/shulker_top_cyan"),
new ResourceLocation("blocks/shulker_top_purple"),
new ResourceLocation("blocks/shulker_top_blue"),
new ResourceLocation("blocks/shulker_top_brown"),
new ResourceLocation("blocks/shulker_top_green"),
new ResourceLocation("blocks/shulker_top_red"),
new ResourceLocation("blocks/shulker_top_black")
```

这确保了潜影箱顶面贴图必定被缝合进方块贴图图集（`blocks` atlas），供潜影箱方块模型与破坏粒子使用。

### 2. `ModelBakery`：显式绑定空气方块空变体

```java
this.itemVariants.put(Item.byBlock(Blocks.AIR), Collections.emptyList());
```
- **改动原因**：在引入 `ItemStack.EMPTY` 后，空物品的底层 `Item` 关联的是 `Blocks.AIR`。为了防止模型烘焙器在初始化物品模型映射（`itemVariants`）时尝试寻找 `air.json` 导致控制台报出缺失模型警告，原版显式为空气方块绑定了空列表。

### 3. 模型 JSON 解析强制全小写

在 `BlockPart.java`（行 `10318–10337`）与 `ModelResourceLocation.java`（行 `10440–10458`）中：
- 方块模型旋转轴解析：`Axis.byName(string.toLowerCase(Locale.ROOT))`；
- 模型变体标识符解析：`this.variant = StringUtils.isEmpty(...) ? "normal" : strings[2].toLowerCase(Locale.ROOT)`。
再次印证了原版从字符串解析层面全面拥抱 `Locale.ROOT` 小写化的设计意志。

---

## 四、 粒子系统扩展（Particle）

在 1.11 补丁中（行 `8536–8851`），粒子系统新增了两种粒子类型及其专职工厂与粒子类：
1. **羊驼唾沫粒子（`EnumParticleTypes.SPIT`）**：
   - 新增类 `ParticleSpit.java`（继承自 `ParticleExplosion`）；
   - 具有受重力影响的抛物线下沉轨迹（`particleGravity = 0.5F`）。
2. **不死图腾粒子（`EnumParticleTypes.TOTEM`）**：
   - 新增类 `ParticleTotem.java`（继承自 `ParticleSimpleAnimated`）；
   - 触发时产生金绿色和深绿色的四散扩散粒子效果。

---

## 五、 网络协议跃迁与客户端版本号

在 1.11 正式版发布时，网络数据包格式发生演进，网络协议版本号从 1.10.2 的 `210` 跃升至 **`315`**：

| 源码位置（补丁行号） | 补丁代码 | 语义说明 |
| --- | --- | --- |
| `Minecraft.java` (`433–434`) | `new C00Handshake(315, ...)` | 局域网广播连接握手携带协议号 `315` |
| `GuiConnecting.java` (`7256–7257`) | `new C00Handshake(315, ...)` | 多人联机登录握手携带协议号 `315` |
| `ServerData.java` (`7497–7499`) | `public int version = 315;` | 默认服务器协议版本号设为 `315` |
| `ServerListEntryNormal.java` (`4476–4477`) | `this.server.version > 315` / `< 315` | 服务器列表中版本兼容性检测阈值更新为 `315` |
| `ResourcePackRepository.java` (`14739–14740`) | `map.put("X-Minecraft-Version", "1.11");` | 客户端向远程下载服务器资源包时，HTTP 请求头携带版本字符串更新为 `"1.11"` |

---

## 六、 与 ViaResourcePack 转换规则的边界关联

1. **翻译键本地化**：
   - 旁观者菜单新增的 `spectatorMenu.*` 属于原版新增翻译项。
   - 按照 AGENTS.md 红线 12：模组**绝不**为旧资源包凭空伪造这些新翻译键，旧包缺失这些键时自动由原版默认语言文件回退兜底。
2. **`ItemStack.EMPTY` 与模型**：
   - 空物品重构纯属客户端运行期内存与协议逻辑，不改变磁盘资源包中模型 JSON 的结构。
   - 资源包中不需要、也不应提供 `air.json`。
3. **文件名小写化是 format 3 转换的核心使命**：
   - `ModelBakery` 与模型解析严格依赖全小写命名。资源包中所有的 GUI 贴图、模型 JSON 路径必须保持全小写，这完全由模组的 `ClassicPackUpgrades.lowercaseAssets` 统一处理。
