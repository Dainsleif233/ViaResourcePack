# UI、Brigadier 命令补全与系统健壮性重构

> 依据源码补丁：[17w47b@feather..17w48a@feather.patch](../../../refer/diff/17w47b@feather..17w48a@feather.patch)
> 核心涉及文件：
> - 命令系统与聊天交互：
>   - `net/minecraft/client/command/ClientSuggestionProvider.java`（补丁行号 `29–73`）
>   - `net/minecraft/client/gui/screen/game/ChatScreen.java`（补丁行号 `337–400`）
>   - `net/minecraft/client/gui/widget/TextFieldWidget.java`（补丁行号 `598–626`）
> - 容器界面与搜索缓存：
>   - `net/minecraft/client/gui/screen/game/inventory/CreativeInventoryScreen.java`（补丁行号 `437–456`）
>   - `net/minecraft/client/search/ReloadableIdSearchTree.java`（补丁行号 `1257–1265`）
>   - `net/minecraft/client/gui/screen/game/inventory/AnvilScreen.java`（补丁行号 `413–436`）
> - 存档版本与世界选择列表：
>   - `net/minecraft/client/gui/screen/menu/world/WorldSelectionEntry.java`（补丁行号 `500–530`）
>   - `net/minecraft/client/HotbarManager.java`（补丁行号 `83–91`）
> - 实体模型与音频引擎健壮性：
>   - `net/minecraft/client/render/model/entity/ParrotModel.java`（补丁行号 `918–974`）
>   - `net/minecraft/client/sound/system/SoundEngine.java`（补丁行号 `1266–1307`）

---

## 一、 Brigadier 命令系统客户端深度集成

在 1.13 中，Mojang 引入了基于 DAG 语法树的现代化命令引擎——**Brigadier**。在快照 `17w48a` 中，客户端命令建议提供器（`ClientSuggestionProvider`）与聊天输入框（`ChatScreen`）完成了底层对齐。

### 1. 视线准星命中坐标智能补全（`ClientSuggestionProvider.java:59–73`）

在玩家输入涉及空间坐标参数的命令（如 `/setblock`、`teleport`、`fill`）时，客户端新增了自动感知准星射向目标位置的补全逻辑：

```java
   public Collection<String> a(boolean bl) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.crosshairTarget == null) {
         return Collections.singleton("~ ~ ~"); // 准星未命中任何物体时回退波浪号相对坐标
      } else if (bl) {
         Vec3d vec3d = minecraft.crosshairTarget.facePos;
         // 针对高精度浮点参数（如实体传送），格式化输出精确到两位小数的命中点绝对坐标
         return Collections.singleton(String.format("%.2f %.2f %.2f", new Object[]{vec3d.x, vec3d.y, vec3d.z}));
      } else {
         BlockPos blockPos = minecraft.crosshairTarget.getPos();
         // 针对方块参数，输出命中方块的整型三维世界坐标
         return Collections.singleton(blockPos.getX() + " " + blockPos.getY() + " " + blockPos.getZ());
      }
   }
```

#### 意义：
客户端不再需要玩家手动按下 F3 查看并记忆坐标，输入命令时即可由客户端建议器直接把准星所指方块或实体的空间坐标注入候选项，极大降低了 1.13 新命令系统的使用门槛。

### 2. 异步命令 Tab 补全协议包交互（`ChatScreen.java`，补丁行号 `337–400`）
彻底移除了旧版在客户端本地遍历字符串前缀的简陋匹配，重构为异步双向网络协议：
1. 玩家在聊天框键入字符时，触发 `CommandSuggestionsC2SPacket` 向服务端上报当前光标偏移与命令文本；
2. 服务端利用完整的服务端 Brigadier 节点树进行权限校验与上下文解析，返回合法的候选分支；
3. 客户端 `ChatScreen` 在收到服务端响应后动态渲染浮动补全列表，实现了客户端与服务端命令权限的绝对一致。

---

## 二、 容器界面、搜索缓存与世界版本管理

### 1. 创造模式搜索树清空机制（`CreativeInventoryScreen.java` 与 `ReloadableIdSearchTree.java`）
在旧版中，创造模式物品栏的搜索树在切换标签页时仅执行追加或局部刷新，导致不同标签页之间的搜索索引发生交叉污染，甚至在密集切换时内存占用只增不减。

在 `17w48a` 中，`ReloadableIdSearchTree` 正式增加了 `clear()` 方法，并在创造模式界面切换标签时强制调用：
```java
// ReloadableIdSearchTree.java:49–52
public void clear() {
   this.contents.clear();
   this.ordered.clear();
}

// CreativeInventoryScreen.java:232–239
ReloadableIdSearchTree<ItemStack> reloadableIdSearchTree = this.minecraft.getSearchRegistry().get(SearchRegistry.CREATIVE_NAMES);
reloadableIdSearchTree.clear();
reloadableIdSearchTree.reload();
```
彻底杜绝了搜索候选项残留与历史对象堆积导致的内存泄漏。

### 2. 铁砧槽位监听解耦（`AnvilScreen.java`，补丁行号 `413–436`）
移除了旧版将输入框重命名与槽位物品刷新混在一起的脏检查，重构为针对第 0 号输入槽位（`slot.id == 0`）的专职变更拦截，只有当左侧源物品发生变化时才同步更新名字输入框文本与可编辑状态，提升了物品重命名时的交互流畅度。

### 3. 世界选择界面版本不兼容警告与 `DataVersion`（`WorldSelectionEntry.java`）
快照 `17w48a` 将内部数据结构版本号升级为 `DataVersion: 1453`（`HotbarManager.java:55`）。

在单人游戏世界选择列表界面（`WorldSelectionEntry`）中，源码增加了对旧版本存档和过新版本存档的强校验逻辑：
- 若世界存档的 `DataVersion` 高于当前游戏版本，在世界封面左上角绘制带叹号的不兼容红色警告图标；
- 悬停时通过 `warning_server_versions` 国际化翻译键弹出二次确认警告工具提示，防止玩家误入高版本存档造成区块数据不可逆损坏。

---

## 三、 实体模型与音频系统健壮性防护

### 1. 鹦鹉模型新增 `ON_SHOULDER` 姿态（`ParrotModel.java`，补丁行号 `918–974`）
在 1.12 引入鹦鹉时，站在玩家肩膀上的鹦鹉常因为复用普通站立或坐姿模型，导致翅膀和腿部经常发生非自然的穿模与抖动。

在 `17w48a` 中，`ParrotModel` 枚举扩充了专职状态：
```java
public enum State {
   FLYING,
   STANDING,
   SITTING,
   PARTY,
+  ON_SHOULDER;
}
```
当检测到鹦鹉骑乘在玩家肩膀上时（`livingEntity.hasVehicle()`），状态强制置为 `ON_SHOULDER`：
```java
if (this.state != ParrotModel.State.SITTING) {
   if (this.state == ParrotModel.State.PARTY) {
      // 播放派对跳舞摇摆动画...
   } else {
      if (this.state == ParrotModel.State.STANDING) {
         // 仅普通站立才计算腿部行走摆动！ON_SHOULDER 状态腿部保持静态对齐
         this.leftLeg.rotationX = this.leftLeg.rotationX + MathHelper.cos(f * 0.6662F) * 1.4F * g;
         this.rightLeg.rotationX = this.rightLeg.rotationX + MathHelper.cos(f * 0.6662F + (float) Math.PI) * 1.4F * g;
      }
      // ...
   }
}
```
确保了站在肩膀上的鹦鹉翅膀折叠贴合身体，双腿牢牢固定在玩家肩头，不再出现走动摇摆动画穿透玩家胸口的问题。

### 2. 音频加载线程与空指针防护（`SoundEngine.java`，补丁行号 `1266–1307`）
针对 SoundSystem 后台异步初始化时偶发的原生库崩溃或静默死亡，`SoundEngine` 实施了两项关键加固：
1. **未捕获异常捕获器**：在启动 `"Sound Library Loader"` 守护线程时，显式挂载异常捕获回调，避免声卡驱动异常时后台线程静默终止导致整个客户端音频彻底哑音：
   ```java
   thread.setUncaughtExceptionHandler((threadx, throwable) -> LOGGER.error(throwable));
   ```
2. **退出状态判空防御**：在 `isPlaying` 方法查询当前音源播放状态时，针对音源库字典可能为 `null` 的瞬态（如资源包重载或游戏静音切换瞬间）增加提前拦截：
   ```java
   HashMap<String, Source> hashMap = this.soundLibrary.getSources();
   if (hashMap == null) {
      return false; // 安全放行，不再抛出 NullPointerException
   }
   ```
