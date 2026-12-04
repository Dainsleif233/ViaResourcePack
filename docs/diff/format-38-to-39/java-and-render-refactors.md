# Java 侧变更（format 38 → 39，24w37a → 24w38a）

补丁 [refer/diff/38-39.patch](../../../refer/diff/38-39.patch) 的 20 个文件全部位于 `net/minecraft/client/**`，没有一个涉及资源加载器、资源路径常量或资源 schema。下面按主题归类，并逐项说明为什么没有资源包语义。

## 1. 网络与连接（5 个文件）

补丁位置：`ClientCommonPacketListenerImpl` :663、`ClientConfigurationPacketListenerImpl` :697、`ClientHandshakePacketListenerImpl` :708、`ClientPacketListener` :743、`CommonListenerCookie` :773。

- `strictErrorHandling` 字段被整体删除：`CommonListenerCookie` 的记录组件少一项，`ClientCommonPacketListenerImpl` 删字段与赋值，两个子类同步删除构造实参。
- `onPacketError` 现在无条件断开连接（日志从 `"Failed to handle packet {}"` 改为 `"Failed to handle packet {}, disconnecting"`），不再由 `strictErrorHandling` 决定。
- `ClientboundGameProfilePacket` 改名为 `ClientboundLoginFinishedPacket`，`handleGameProfile` 改为 `handleLoginFinished`。

这些改动不读任何客户端资源。

## 2. 丢物品节流

- `LocalPlayer`（:807）：新增 `TickThrottler`（`new TickThrottler(20, 1280)`），在 `tick()` 推进，新增 `canDropItems()` 与 `getDropSpamThrottler()`。
- `MultiPlayerGameMode`（:784）：创造模式发送 `ServerboundSetCreativeModeSlotPacket` 后 `increment()`。
- `CreativeModeInventoryScreen`（:54）：用 `canDropItems()` 门控丢物品分支。

## 3. 创造物品栏

`CreativeModeInventoryScreen.slotClicked` 被整体重排：热栏判定改为 `Inventory.isHotbarSlot(slot.getContainerSlot()) && selectedTab.getType() != Type.INVENTORY`，破坏槽位同步改用 `this.minecraft.player.inventoryMenu.getSlot(k).set(ItemStack.EMPTY)`；`ClientPacketListener`（:743）在创造界面下补 `player.inventoryMenu.setRemoteSlot(i, itemStack)`。全部是容器状态同步，不涉及资源。

## 4. 配方书放大镜

`RecipeBookComponent`（:286）抽出 `getXOrigin()` / `getYOrigin()`，新增 `BORDER_WIDTH = 8` 与 `magnifierIconPlacement`（`ScreenRectangle`）；`mouseClicked` 里放大镜图标区域也算命中搜索框。只改变点击判定区域，不改任何纹理路径或布局资源。

## 5. 世界创建

- 新增 `CreateWorldCallback`（:392，`@FunctionalInterface`）。
- `CreateWorldScreen`（:411）：`openFresh` / `testWorld` 接受回调；构造器多一个参数；`confirmWorldCreation` 之前先构造 `LevelSettings` 与 `PrimaryLevelData`；`createNewWorld` 改为返回布尔值并拆出 `createWorldAndCleanup`；`createNewWorldDirectory` 静态化；`getTempDataPackDir` 改名 `getOrCreateTempDataPackDir`；`removeTempDataPackDir` 增加 `Files.exists` 检查。

这条链操作的是世界存档目录与数据包临时目录，不读写资源包内容。

## 6. 渲染基础设施

- `CloudRenderer`（:848）、`SkyRenderer`（:918）、`SectionRenderDispatcher`（:963）：`VertexBuffer.Usage.STATIC` → `BufferUsage.STATIC_WRITE`，是 Blaze3D 的枚举迁移。
- `RenderStateShard`（:874）：`OUTLINE_TARGET` 对 `entityOutlineTarget()` 增加空值保护，为空时回退主渲染目标。
- `RenderType`（:897）：`rendertype_text_intensity` 与 `rendertype_text_see_through` 的 `sortOnUpload` 参数由 `true` 改为 `false`。
- `EntityRenderer`（:989）：名牌 see-through 的第二次绘制改用 `LightTexture.lightCoordsWithEmission(i, 2)`。

这些改动不改变着色器程序名、不改变 `shaders/` 下任何文件、不改变图集或模型定义。`sortOnUpload` 只影响顶点上传排序；`lightCoordsWithEmission` 只影响光照坐标。

## 7. 其他

- `BundleMouseActions`（:1）与 `GuiGraphics`（:26）：`Items.BUNDLE` → `ItemTags.BUNDLES`。这是物品标签判定，属数据包标签，不是客户端资源文件。
- `ReportEnvironment`（:795）：版本锚点 `"24w37a"` → `"24w38a"`（:802-803）。

## 8. 结论

20 个文件没有任何一处读取、写入或重命名资源包内的文件，也没有改变任何资源定义的字段或结构。本边界的资源侧变化全部在 JAR 的 `assets/` 里（见 [block-models-and-bundles.md](block-models-and-bundles.md)），与这份源码补丁无直接对应关系。