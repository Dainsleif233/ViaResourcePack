# 原版旧适配层剥离与对勾图标搬迁（Format 9 → 11）

在 1.19.2（Format 9）至 22w42a（Format 11）期间，客户端资源加载机制发生了重要变革：Mojang **彻底移除了维持数个大版本的向下兼容适配器**（`LegacyPackResourcesAdapter` 与 `PackResourcesAdapterV4`），同时规范化了聊天举报界面对勾图标的资源归属命名空间。

---

## 1. 原版旧适配层剥离（-1,296 行代码删除）

### 1.1 历史背景与适配层机制
在 Minecraft 1.13（The Flattening）与 1.14（Village & Pillage）相继推行资源包路径大重构时，为了让玩家能够加载旧版资源包，原版客户端在 `ClientPackSource` 中引入了动态兼容包装器：
- **`LegacyPackResourcesAdapter.java`**（-941 行）：在运行时拦截资源读取，将 1.12 及更早的路径（如 `textures/blocks/*.png`、`textures/items/*.png` 等）映射为 1.13+ 的扁平化路径；
- **`PackResourcesAdapterV4.java`**（-355 行）：
  1. 动态双箱切分：拦截对 `textures/entity/chest/normal_left.png`、`normal_right.png`、`trapped_left.png`、`trapped_right.png` 等请求，通过 `Pair(ChestType.LEFT, ...)` 从旧版的单张大图 `normal_double.png` 动态裁剪生成左右半箱；
  2. 盾牌与旗帜动态缝合：通过 `fixPattern` 逻辑，将基础贴图（`shield_base.png`、`banner_base.png`）与图元模式动态合成；
  3. 铁傀儡路径重映射：将 `textures/entity/iron_golem.png` 映射至 `textures/entity/iron_golem/iron_golem.png`。

### 1.2 22w42a 源码删除事实
在 `refer/diff/1.19.2@mojmap..22w42a@mojmap.patch` 中，这两个历史门面被完全物理删除：
```diff
--- a/net/minecraft/client/resources/LegacyPackResourcesAdapter.java
+++ /dev/null
@@ -1,941 +0,0 @@
-public class LegacyPackResourcesAdapter implements PackResources {
-   public static final Map<ResourceLocation, ResourceLocation> V3 = ...

--- a/net/minecraft/client/resources/PackResourcesAdapterV4.java
+++ /dev/null
@@ -1,355 +0,0 @@
-public class PackResourcesAdapterV4 implements PackResources {
-   private static final Map<String, Pair<ChestType, ResourceLocation>> CHESTS = ...
```

### 1.3 破坏性影响与 ViaResourcePack 诊断应对
由于游戏本体不再在运行时托底代办：
- **旧资源包直接在 1.19.3+ 运行**：若旧包仍停留在 Format 3 或 Format 4，方块/物品将全部丢失，箱子与盾牌将显示为紫黑缺失材质；
- **ViaResourcePack 升包职责**：ViaResourcePack 是离线工作副本直接重构文件，在升至 Format 4 时已完成扁平化与贴图移动。但对于双箱贴图：由于箱子左右切分属于图像生成而非定义搬迁，为严守**红线 12**（不伪造/合成新贴图），ViaResourcePack 在进入格式 11 节点时显式检查并发出警告：
  ```java
  // ClassicPackUpgrades.java
  private static void warnOldEntityLayouts(UpgradeWorkspace workspace, int edge) throws IOException {
      for (String variant : new String[] {"normal", "trapped", "christmas"}) {
          String chest = VANILLA + "textures/entity/chest/" + variant;
          if (workspace.hasFile(chest + "_double.png")
                  && (!workspace.hasFile(chest + "_left.png") || !workspace.hasFile(chest + "_right.png"))) {
              workspace.warnFormat(edge, chest + "_double.png", "原版不再从旧双箱图生成缺少的左右纹理");
          }
      }
  }
  ```

---

## 2. 对勾图标搬迁（Checkmark Texture Relocation）

### 2.1 源码差异事实
在 1.19.1 引入聊天举报选择列表界面（`ChatSelectionScreen.java`）时，客户端临时引用了 Realms 模块内的对勾贴图。在 22w42a 中，该贴图被正规化并迁移入 `minecraft` 原版命名空间：
```diff
diff --git a/net/minecraft/client/gui/screens/reporting/ChatSelectionScreen.java b/net/minecraft/client/gui/screens/reporting/ChatSelectionScreen.java
--- a/net/minecraft/client/gui/screens/reporting/ChatSelectionScreen.java
+++ b/net/minecraft/client/gui/screens/reporting/ChatSelectionScreen.java
@@ -296,7 +297,7 @@
       public class MessageEntry extends ChatSelectionScreen.ChatSelectionList.Entry {
-         private static final ResourceLocation CHECKMARK_TEXTURE = new ResourceLocation("realms", "textures/gui/realms/checkmark.png");
+         private static final ResourceLocation CHECKMARK_TEXTURE = new ResourceLocation("minecraft", "textures/gui/checkmark.png");
          private static final int CHECKMARK_WIDTH = 9;
          private static final int CHECKMARK_HEIGHT = 8;
```

### 2.2 影响分析与 ViaResourcePack 迁移
- **影响**：如果旧资源包在 `assets/realms/textures/gui/realms/checkmark.png` 提供了自定义的高清对勾，在 1.19.3+ 的聊天举报界面将无法被读取，只能回退为原版默认贴图。
- **ViaResourcePack 迁移实现**：
  在 `ClassicPackUpgrades.java` 格式 11 节点中调用安全复制：
  ```java
  case 11:
      warnOldEntityLayouts(workspace, 11);
      copyTexture(workspace, 11, REALMS_CHECKMARK, GUI_CHECKMARK);
      break;
  ```
  其中常量定义为：
  - `REALMS_CHECKMARK = "assets/realms/textures/gui/realms/checkmark.png"`
  - `GUI_CHECKMARK = "assets/minecraft/textures/gui/checkmark.png"`
  通过 `copyTexture` 保留旧路径以兼容旧版，同时安全写入新路径（若新路径已存在则跳过不覆盖）。
