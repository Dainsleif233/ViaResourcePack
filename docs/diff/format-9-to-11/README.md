# Format 9 → 11 源码级变更分析（1.19.2 → 22w42a / 1.19.3 快照）

本文档基于反混淆源码补丁 `refer/diff/1.19.2@mojmap..22w42a@mojmap.patch`（包含 179 个修改类文件，+18,372 / -12,284 行变更），系统梳理 Minecraft 资源包格式从 **Format 9** 跃迁至 **Format 11** 的底层架构调整、资源定位搬迁与废弃层清理。

---

## 1. 格式版本与跳号事实

- **版本定义**：
  - **起始基准**：Minecraft 1.19.2（Format 9，荒野更新稳定小修版本）；
  - **目标基准**：Minecraft 快照 22w42a（Format 11，1.19.3 系列首个公开开发快照，声明 `"resource": 11, "data": 10`）。
- **关于跳过格式 10 的事实**：
  - 在 Minecraft 1.19 发布周期中，格式 10 仅作为数据包（Data Pack）的格式编号（`"data": 10`），**客户端资源包格式 10 从未正式发行**。
  - 22w42a 中资源包格式直接由 9 递增到 11（参见 [PackFormatHistory.java](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java) 与 [docs/research/classic-pack-formats.md](../../research/classic-pack-formats.md)）。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**），本次变更剖析如下：

### 2.1 B 类：破坏性移除与资源定位变更（需介入迁移与诊断）

1. **原版内置旧包兼容适配层全面剥离**：
   - 彻底移除了原版沿用数年的兼容门面 `LegacyPackResourcesAdapter.java`（-941 行）与 `PackResourcesAdapterV4.java`（-355 行）。
   - **影响**：游戏客户端彻底不再代为执行 1.12 扁平化重映射、双箱贴图（`normal_double.png`）动态裁剪为左右箱、以及盾牌/旗帜图元动态缝合。
   - **ViaResourcePack 应对**：由离线转换管线承接迁移；若旧包仍持有未拆分的双箱贴图，在格式 11 节点触发 `warnOldEntityLayouts` 警告诊断。
2. **对勾图标（Checkmark）资源路径规范化**：
   - 聊天举报选择界面将对勾图标从 Realms 命名空间（`realms:textures/gui/realms/checkmark.png`）正式搬迁至 Minecraft 主命名空间（`minecraft:textures/gui/checkmark.png`）。
   - **ViaResourcePack 应对**：通过 `copyTexture` 将旧包可能存在的 Realms 对勾图标复制至原版命名空间，安全不覆盖已有资源。

### 2.2 A 类：内部引擎重构与纯增量扩展（遵循红线 12 无需后向补全）

1. **贴图图集与加载管道重构（SpriteLoader / AtlasSet）**：
   - 引入 `SpriteLoader` 与 `SpriteContents`，解耦贴图元数据读取与缝合；在 `ModelManager` 中硬编码 `VANILLA_ATLASES` 映射（为后续格式 12 引入 JSON 图集配置奠定基础）。
2. **资源路径定位器标准化（FileToIdConverter）**：
   - 全面引入 `FileToIdConverter` 替代易错的手写路径切分与拼接（如粒子 `particles/*.json`、字体 `font/*.json`）。
3. **创造模式物品栏重构（CreativeModeTabs）**：
   - 彻底重构创造模式物品栏分类标签页，引入 `CreativeModeTabs` 注册类与 `FeatureFlagSet` 实验性特性开关。
4. **1.20 实验性新特性加入**：
   - 引入骆驼（Camel）模型及关键帧动画（`CamelAnimation.java`，+559 行）、悬挂式告示牌（Hanging Sign）贴图与渲染器。属于新版本增量特性，由游戏原版兜底。
5. **客户端网络与服务端资源包下载分离**：
   - 将服务端资源包的下载、哈希校验逻辑从 `ClientPackSource` 抽离至独立的 `DownloadedPackSource`（+240 行）。
6. **聊天预览功能（Chat Preview）彻底移除**：
   - 移除 1.19.0~1.19.2 期间引入的聊天预览相关类（`ClientChatPreview.java`，`ChatPreviewRequests.java`）。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [legacy-adapters-removal-and-checkmark.md](legacy-adapters-removal-and-checkmark.md) | 原版旧适配层移除的深远影响、双箱贴图警告原因、对勾图标路径搬迁与 `copyTexture` 实现 | `LegacyPackResourcesAdapter.java`、`PackResourcesAdapterV4.java`、`ChatSelectionScreen.java` |
| [sprite-loader-and-creative-inventory.md](sprite-loader-and-creative-inventory.md) | 贴图图集管道重构（`SpriteLoader` / `AtlasSet`）、`FileToIdConverter`、创造模式物品栏及骆驼/悬挂告示牌新特性 | `SpriteLoader.java`、`ModelManager.java`、`CreativeModeInventoryScreen.java`、`CamelAnimation.java` |
