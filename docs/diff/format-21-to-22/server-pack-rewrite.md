# Format 21 → 22：服务器资源包与世界捆绑包体系重写

本文档详细记录 [`refer/diff/21-22.patch`](../../../refer/diff/21-22.patch) 对客户端服务器资源包、下载队列、世界自带 `resources.zip` 与多包栈生命周期的整体重构（共 13 个新增/删除/修改类，占补丁逾半篇幅），以及它与 `ViaResourcePack` 自身拦截器架构的直接对应关系。

---

## 1. 架构更替总览（`client.resources.DownloadedPackSource` → `client.resources.server.*`）

1. **旧类删除**：[`net/minecraft/client/resources/DownloadedPackSource.java`](../../../refer/diff/21-22.patch#L997-L1243)（242 行整体移除）。
   - 旧模式：`server-resource-packs/` 目录下按 URL SHA-1 存单包（最多保留 10 个），同一时刻仅维持单个 `"server"` ID 的 `Pack`，通过 `ProgressScreen` 阻塞弹窗下载、`clearServerPack()` 清空。
2. **新包体系（6 个新文件，`L1244-2097`）**：
   - [`DownloadedPackSource.java`](../../../refer/diff/21-22.patch#L1244-L1629)：包装 `DownloadQueue`（根目录改为 `path.resolve("downloads")`，见 `Minecraft.java:76`）与 `ServerPackManager`；通过 `createRepositorySource()` 接入 `PackRepository`；
   - [`ServerPackManager.java`](../../../refer/diff/21-22.patch#L1692-L2084)：基于 `UUID` 管理多资源包队列，跟踪 `PackPromptStatus`（`PENDING`/`ALLOWED`/`DECLINED`）、`PackDownloadStatus`、`ActivationStatus` 与 `RemovalReason`，并在每次 `tick()` 后触发批量重载或失败回滚；
   - [`PackReloadConfig.java`](../../../refer/diff/21-22.patch#L1667-L1691)：定义 `Callbacks`（`onSuccess`、`onFailure(boolean)`、`packsToLoad()`）及记录 **`IdAndPath(UUID id, Path path)`**；
   - [`PackDownloader.java`](../../../refer/diff/21-22.patch#L1630-L1645)：批量下载接口 `download(Map<UUID, DownloadRequest>, Consumer<BatchResult>)`；
   - [`PackLoadFeedback.java`](../../../refer/diff/21-22.patch#L1646-L1666)：定义 6 态结果反馈（`ACCEPTED`、`DECLINED`、`APPLIED`、`DISCARDED`、`DOWNLOAD_FAILED`、`ACTIVATION_FAILED`）；
   - [`package-info.java`](../../../refer/diff/21-22.patch#L2085-L2097)：包级非空注解声明。

---

## 2. 网络协议、弹窗交互与世界加载调用链

| 类与补丁位置 | 核心变化 |
| :--- | :--- |
| `ClientCommonPacketListenerImpl.java` (`L756-878`) | 旧 `handleResourcePack(ClientboundResourcePackPacket)` 拆分为 `handleResourcePackPush(ClientboundResourcePackPushPacket)`（带 `UUID`）与 `handleResourcePackPop(ClientboundResourcePackPopPacket)`（按 `UUID` 弹出或 `popAll()`）；`ConfirmScreen` 不再阻塞直接下载，而是先 `pushPack` 再根据玩家选择调 `allowServerPacks()` / `rejectServerPacks()`；上行 `ServerboundResourcePackPacket` 携带对应 `UUID` 并新增 `INVALID_URL` / `DISCARDED` / `FAILED_RELOAD` 状态 |
| `ConnectScreen.java` (`L573-616`) | 建连取得 `Connection` 时调用 `downloadedPackSource.configureForServerControl(connection, convertPackStatus(...))` 初始化本轮会话的服务器包授权策略 |
| `Minecraft.java` (`L43-171`) | 构造改用 `downloads` 目录；`clearResourcePacksOnError` 调 `onRecovery()`，重载失败调 `onRecoveryFailure()`，重载成功调 `onReloadSuccess()`；新增 `clearDownloadedResourcePacks()`，在主动断连前替代旧 `clearServerPack()` 执行 `cleanupAfterDisconnect()` + `runAllTasks()` |
| `ClientConfigurationPacketListenerImpl.java` (`L879-900`) | 覆写 `onDisconnect`，确保 Configuration 阶段断线也清理已推入的服务器包 |
| `WorldOpenFlows.java` (`L679-755`) | 定义固定 `WORLD_PACK_ID = 640a6a92-b6cb-48a0-b391-831586500359`，`loadBundledResourcePack` 切入 `configureForLocalWorld()` + `waitForPackFeedback` + `pushLocalPack`，取消/回滚时改用 `downloadedPackSource.popAll()` |
| `ClientHandshakePacketListenerImpl.java` (`L901-928`) | 登录认证线程池从 `HttpUtil.DOWNLOAD_EXECUTOR` 切为 `Util.ioPool()` |

---

## 3. UI 与语言资产影响 vs ViaResourcePack 适配器对应

1. **Toast 进度提示与新增语言键**：
   - `DownloadedPackSource.createDownloadNotifier`（`L1337-1389`）使用非阻塞 `SystemToast` 显示进度并自动隐藏（`SystemToast.forceHide`），替换旧版 `ProgressScreen` 阻塞页；
   - `1.20.3` `en_us.json` 实证新增：`download.pack.title`、`download.pack.progress.percent`、`download.pack.progress.bytes`、`download.pack.failed`（另见 `selectWorld.resource_load` = `"Preparing Resources..."`）；均为纯新增键，**对旧资源包无迁移要求**。
2. **对 ViaResourcePack 自身拦截点的意义（非资源转换规则）**：
   - 本次重写的 [`DownloadedPackSource.loadRequestedPacks(List<IdAndPath>)`](../../../refer/diff/21-22.patch#L1455-L1474) 恰好就是 [`DownloadedPackSourceMixin`](../../../adapters/shared/server/loadRequestedPacks/src/main/java/top/syshub/viarp/adapter/mixin/server/DownloadedPackSourceMixin.java)（`1.20.3–26.3` 家族共用）的注入目标；
   - 由于从本版本（格式 22）起 `DownloadQueue` 内部按内容哈希缓存下载结果，ViaResourcePack 从 `1.20.3` 起不再需要旧版 `ServerPackShortcut` 下载去重注入（红线 9）。
