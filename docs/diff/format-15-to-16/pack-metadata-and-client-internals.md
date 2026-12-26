# Format 15 → 16 资源包元数据、符号链接安全与客户端内核演进

本文档基于 `refer/diff/1.20.1@mojmap..23w31a@mojmap.patch` 补丁，梳理快照 23w31a 在资源包元数据声明（`supported_formats`）、文件系统符号链接（Symlink）安全防护，以及客户端渲染引擎与网络层协议的核心变动。

---

## 1. 资源包元数据重构：`supported_formats` 引入

在 Format 16（23w31a）之前，`pack.mcmeta` 中的格式声明仅支持单一整数 `pack_format`。当客户端版本升级时，即使资源包内容完全兼容，也会被客户端标记为“不兼容（红色警告）”。

从 23w31a 开始，Mojang 正式引入了跨版本兼容声明字段 **`supported_formats`**：

### 1.1 Schema 规范

在 `pack.mcmeta` 的根 `pack` 对象中新增可选字段 `supported_formats`，支持三种声明形态：

1. **单整数**：
   ```json
   {
     "pack": {
       "pack_format": 16,
       "supported_formats": 16,
       "description": "Example pack"
     }
   }
   ```
2. **双元素整型数组（闭区间）**：
   ```json
   {
     "pack": {
       "pack_format": 16,
       "supported_formats": [15, 18],
       "description": "Compatible from 15 to 18"
     }
   }
   ```
3. **区间对象声明**：
   ```json
   {
     "pack": {
       "pack_format": 16,
       "supported_formats": {
         "min_inclusive": 15,
         "max_inclusive": 18
       },
       "description": "Compatible from 15 to 18"
     }
   }
   ```

### 1.2 客户端读取逻辑与回退保护

- `Pack.readPackInfo(String id, ResourcesSupplier supplier, int currentPackVersion)` 在 23w31a 中新增参数传入当前客户端资源包版本号（见 `DownloadedPackSource.java:225` 与 `ClientPackSource.java:27`）。
- 若声明的 `supported_formats` 范围不包含当前的 `pack_format`，原版客户端会记录警告并回退为使用单整数 `pack_format` 进行判断。

### 1.3 ViaResourcePack 实现对比

- ViaResourcePack 的 [PackMetadata.java](file:///D:/Code/jsucraft/Mods/ViaResourcePack/core/src/main/java/top/syshub/viarp/pack/PackMetadata.java) 完备实现了 `supported_formats` 的各种复杂形态的解析：
  - `FIRST_LEGACY_RANGE = 16`，精准锚定了 23w31a 作为整型多版本范围的起始点；
  - 正确兼容整型数字、单元素/双元素数组，以及包含 `min_inclusive` / `max_inclusive` 键的对象；
  - 在升级重写 `pack.mcmeta` 时（`withProjectedOverlays`），能够将目标版本格式精确投射到元数据中，保持与原版规则一致。

---

## 2. 文件系统安全机制：符号链接（Symlink）校验

在 23w31a 中，Mojang 针对可能存在的文件遍历和符号链接攻击，强化了资源包和数据包解压与加载时的安全性检查：

### 2.1 源码变更核心

- **`DirectoryValidator.java`**：
  引入统一的目录安全校验器，集成到 `ClientPackSource` 与 `PackSelectionScreen`：
  ```diff
  --- a/net/minecraft/client/resources/ClientPackSource.java
  +++ b/net/minecraft/client/resources/ClientPackSource.java
  - public ClientPackSource(Path path) {
  -    super(PackType.CLIENT_RESOURCES, createVanillaPackSource(path), PACKS_DIR);
  + public ClientPackSource(Path path, DirectoryValidator directoryValidator) {
  +    super(PackType.CLIENT_RESOURCES, createVanillaPackSource(path), PACKS_DIR, directoryValidator);
  ```
- **`PackDetector.java`**：
  在 `PackSelectionScreen.java` 中，当玩家向资源包列表拖放文件或目录时，不再直接调用 `copyPacks`，而是先通过 `PackDetector` 递归探测并验证目标是否包含非法的外部符号链接引用。
- **界面替换**：
  删除了旧版独立的 `SymlinkWarningScreen.java`，统一替换为通用的链接提示弹窗 `NoticeWithLinkScreen.createPackSymlinkWarningScreen(...)`。

### 2.2 红线 12 判定
此项变更属于 Minecraft 客户端文件安全防护与 UI 交互逻辑，不影响资源包内部素材的结构定义，ViaResourcePack 无需干预。

---

## 3. 玩家皮肤管线封装：`PlayerSkin.java` Record

在 1.20.1 中，默认皮肤类型由内部类 `DefaultPlayerSkin.SkinType`（包含 `ResourceLocation texture` 与 `ModelType model`）表示。在 23w31a 中：

### 3.1 引入 `PlayerSkin.java`
新增顶层记录类 `PlayerSkin`：
```java
public record PlayerSkin(
   ResourceLocation texture,
   @Nullable ResourceLocation capeTexture,
   @Nullable ResourceLocation elytraTexture,
   PlayerSkin.Model model,
   boolean secure
) {
   public enum Model {
      SLIM("slim"),
      WIDE("default");
      ...
   }
}
```
将皮肤纹理、披风、鞘翅纹理、手臂粗细模型（纤细/经典宽手）以及安全签名验证标识封装为不可变 Record。

### 3.2 `SkinManager.java` 重构
- 缓存有效期由 `expireAfterAccess(15L, TimeUnit.SECONDS)` 升级为 `Duration.ofSeconds(15L)`；
- 引入静态解包方法 `SkinManager.TextureInfo.unpack(Map<Type, MinecraftProfileTexture> map, boolean bl)`，解耦会话验证逻辑。

### 3.3 红线 12 判定
皮肤管线属于客户端内部实体渲染与 Auth 认证网络流，不属于资源包文件结构，无需资源迁移。

---

## 4. 客户端底层架构演进（A 类变更）

在 23w31a 快照中，Mojang 还对客户端底层进行了两项重大重构：

### 4.1 区块渲染管线：`SectionRenderDispatcher` 与遮挡图系统
- **物理更名**：
  - `ChunkRenderDispatcher.java` 彻底重命名为 `SectionRenderDispatcher.java`（修改 +750 / -749 行）；
  - `ChunkBufferBuilderPack.java` 彻底重命名为 `SectionBufferBuilderPack.java`；
- **遮挡剔除优化**：
  - 新增 `SectionOcclusionGraph.java`（+431 行），全面重写视锥体与视线遮挡遍历图算法，显著提高大视距下的渲染帧率。

### 4.2 网络协议重构：配置阶段（Configuration Phase）引入
- 在此快照中，Mojang 为 1.20.2 的网络配置阶段打下底层基础：
  - 将庞大的 `ClientPacketListener.java` 拆解，抽离出通用连接层基类 `ClientCommonPacketListenerImpl.java`（+264 行）；
  - 新增全新的配置阶段监听器 `ClientConfigurationPacketListenerImpl.java`（+98 行）；
  - 引入网络分块传输批次控制数据包：`ClientboundChunkBatchStartPacket`、`ClientboundChunkBatchFinishedPacket` 与客户端回包 `ServerboundChunkBatchReceivedPacket`。

---

## 5. 总结与红线判定

| 变更项 | 涉及源码 | 变更类别 | 迁移职责判定 |
| :--- | :--- | :---: | :--- |
| **`supported_formats` 多版本兼容** | `Pack.java`、`PackMetadataSection.java` | **B 类** | **已完整实现**：ViaResourcePack `PackMetadata.java` 原生支持格式 16 声明 |
| **符号链接检查（`DirectoryValidator`）** | `PackDetector.java`、`PackSelectionScreen.java` | A 类 | 客户端环境防护，遵循红线 12 无需介入 |
| **玩家皮肤数据解耦（`PlayerSkin`）** | `PlayerSkin.java`、`SkinManager.java` | A 类 | 客户端实体属性重构，遵循红线 12 无需介入 |
| **区块渲染解耦（`SectionRenderDispatcher`）** | `SectionRenderDispatcher.java` 等 | A 类 | 底层渲染器代码重命名，遵循红线 12 无需介入 |
| **网络配置阶段与分块批次协议** | `ClientCommonPacketListenerImpl.java` 等 | A 类 | 网络包协议层，与资源包定义无关 |
