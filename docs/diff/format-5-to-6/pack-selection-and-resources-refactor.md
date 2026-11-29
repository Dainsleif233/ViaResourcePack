# 选包界面全面重写与资源包架构解耦

> 依据源码补丁：[1.15.2@mojmap..1.16.2@mojmap.patch](../../../refer/diff/1.15.2@mojmap..1.16.2@mojmap.patch)（核心类：`PackSelectionScreen.java`、`PackSelectionModel.java`、`PackResources.java`、`PackSource.java`、`ClientPackSource.java`）。

在 1.15.2 及以前，客户端的资源包选择界面（`ResourcePackSelectScreen`）沿用了旧时代的单列垂直堆叠设计，底层交互逻辑高度硬编码在 UI 组件中，且无法与数据包（Data Pack）共享代码。
在 1.16.2 补丁中，Mojang 对整个资源包体系的 UI 层与底层读取层进行了一次**彻底解耦与现代重写**。

---

## 一、全新的双栏拖拽选包界面（`PackSelectionScreen`）

### 1. 废除旧 UI 组件
官方补丁彻底删除了多个遗留类：
- `net/minecraft/client/gui/screens/resourcepacks/ResourcePackSelectScreen.java`（彻底删除）
- `net/minecraft/client/gui/screens/resourcepacks/lists/ResourcePackList.java`（彻底删除）
- `net/minecraft/client/gui/screens/resourcepacks/lists/AvailableResourcePackList.java`（彻底删除）
- `net/minecraft/client/gui/screens/resourcepacks/lists/SelectedResourcePackList.java`（彻底删除）

### 2. 新增现代化双栏组件
取而代之的是一套全新的模块化选包架构：
- **`PackSelectionScreen.java`**（补丁新增 338 行）：主视图窗口，左栏为“可用资源包（Available）”，右栏为“已选资源包（Selected）”；
- **`TransferableSelectionList.java`**：可相互转移条目的双向选择列表组件，支持悬浮指示、上下箭头调整加载优先级；
- **`PackSelectionModel.java`**（补丁新增 244 行）：纯数据驱动的模型层（Presentation Model），解耦了渲染视图与数据流；同时作为单人世界创建界面的数据包选择底座。

### 3. 文件直接拖放安装（`onFilesDrop`）
1.16.2 在选包界面首次集成了操作系统层面的文件拖放 API：
```java
// net/minecraft/client/gui/screens/packs/PackSelectionScreen.java
@Override
public void onFilesDrop(List<Path> list) {
   List<Path> list2 = extractPackFiles(list);
   if (!list2.isEmpty()) {
      this.copyPacks(list2);
      this.reload();
   }
}
```
玩家可以直接将一个或多个资源包 `.zip` 文件从 Windows 资源管理器或 macOS Finder 拖放进游戏窗口，客户端自动将其复制到 `resourcepacks/` 目录并触发列表热刷新。

---

## 二、资源包底层架构解耦：从 `Pack` 到 `PackResources`

在 1.15 中，代表底层物理读取（如 ZIP、目录）的接口直接命名为 `net.minecraft.server.packs.Pack`，既负责读取文件，又承载了界面描述和状态，职责混乱。
1.16.2 进行了清晰的职责分工：

### 1. 接口与实现重命名
- 底层资源流读取接口重命名为 **`PackResources`**；
- 物理读取实现类相应重命名为 `FilePackResources`（ZIP 包）与 `FolderPackResources`（解压文件夹）；
- 前序格式的兼容包装器同步重命名：
  - `LegacyResourcePackAdapter` $ightarrow$ **`LegacyPackResourcesAdapter`**
  - `PackAdapterV4` $ightarrow$ **`PackResourcesAdapterV4`**

### 2. 统一的高阶容器 `Pack`
废除了旧的 `UnopenedResourcePack`，将其统一合并为具备完整元数据生命周期的 `net.minecraft.server.packs.repository.Pack`：
```java
public class Pack implements AutoCloseable {
   private final String id;
   private final Supplier<PackResources> supplier;
   private final Component title;
   private final Component description;
   private final PackCompatibility compatibility;
   private final Position defaultPosition;
   private final boolean required;
   private final boolean fixedPosition;
   private final PackSource packSource;
   ...
}
```

### 3. 引入资源包来源分类（`PackSource`）
为了区分不同来源的资源包并控制其在界面中的操作权限（如某些系统包不允许玩家禁用或下移），1.16.2 引入了 `PackSource` 装饰器：
- `PackSource.DEFAULT`：用户存放在 `resourcepacks/` 目录下的普通包；
- `PackSource.BUILT_IN`：核心 jar 默认原版资源（Vanilla）；
- `PackSource.WORLD`：单人世界内嵌包；
- `PackSource.SERVER`：多人服务器下载的专用资源包。

---

## 三、内建程序员材质包（`Programmer Art`）机制

1.14 更新了大量纹理，当时官方将旧材质打包为“程序员材质（Programmer Art）”。在 1.14 – 1.15 中，程序员材质的处理较为混乱。
在 1.16.2 的 `ClientPackSource.java` 中，官方确立了标准的内建包加载流：

```java
// net/minecraft/client/resources/ClientPackSource.java (补丁行号 42448–42460)
@Nullable
private Pack createProgrammerArtPack(PackConstructor packConstructor) {
   Pack pack = null;
   File file = this.assetIndex.getFile(new ResourceLocation("resourcepacks/programmer_art.zip"));
   if (file != null && file.isFile()) {
      pack = createProgrammerArtPack(packConstructor, () -> createProgrammerArtZipPack(file));
   }
   if (pack == null && SharedConstants.IS_RUNNING_IN_IDE) {
      File file2 = this.assetIndex.getRootFile("../resourcepacks/programmer_art");
      if (file2 != null && file2.isDirectory()) {
         pack = createProgrammerArtPack(packConstructor, () -> createProgrammerArtDirPack(file2));
      }
   }
   return pack;
}
```
- 客户端启动时通过 `AssetIndex` 检查是否存在 `resourcepacks/programmer_art.zip`；
- 若存在，将其作为独立的可插拔 `Pack` 加入仓库；
- 玩家可以在选包界面随时勾选启用，将其覆盖在默认材质之上。

---

## 四、双层适配器在 1.16.2 的延续

尽管 1.16.2 将格式升级至 6，但通过核对 `Minecraft.java`（补丁行号 2196–2225）可以证实：
**原版依然保留了对格式 3 及格式 4 旧包的向下兼容包装器**：
```java
private static Pack createClientPackAdapter(...) {
   int i = packMetadataSection.getPackFormat();
   Supplier<PackResources> supplier2 = supplier;
   if (i <= 3) {
      supplier2 = adaptV3(supplier2); // 套用 LegacyPackResourcesAdapter
   }
   if (i <= 4) {
      supplier2 = adaptV4(supplier2); // 套用 PackResourcesAdapterV4（箱子/铁傀儡/潮涌核心）
   }
   return new Pack(string, bl, supplier2, packResources, packMetadataSection, position, packSource);
}
```
这表明原版对于格式 5 的资源包并未引入新的运行时图像修复适配器（因为格式 5 升至 6 的主要破坏在于方块状态 JSON 格式，无法通过简单的贴图拦截解决），这正是 ViaResourcePack 必须提供 `ClassicWallUpgrade` 的关键原因。
