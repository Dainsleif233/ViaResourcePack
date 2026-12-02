# Format 24 → 25：宝库、数据组件化与远程调试采样

本文档记录 [`refer/diff/24-25.patch`](../../../refer/diff/24-25.patch) 中除核心着色器与矩阵栈重整外的其余 **34 个客户端类文件**（宝库方块实体与粒子系统 8 文件、数据组件与容器/编码适配 16 文件、远程调试采样与网络协议杂项 10 文件）。经逐项核对，`1.20.3` 与 `1.20.5` JAR 字节码确认这些改动均为纯新增实验特性或纯代码侧数据重构，对旧资源包无迁移要求。

---

## 1. 宝库（Vault）渲染器与粒子系统整合（8 个文件）

| 类与补丁位置 | 核心变化 | 资产与迁移影响 |
| :--- | :--- | :--- |
| [`VaultRenderer.java`](../../../refer/diff/24-25.patch#L2868-L2940)（**新增**） | 渲染宝库方块的展示物品旋转（调 `ItemEntityRenderer.renderMultipleFromCount`） | 纯新增 1.21 实验方块实体；配套 `blockstates/vault.json`、`models/block/*vault*`、`textures/block/vault_*` 均为新增资产（红线 12 不干预） |
| [`BlockEntityRenderers.java`](../../../refer/diff/24-25.patch#L2858-L2867) | 注册 `BlockEntityType.VAULT → VaultRenderer::new` | 无 |
| [`ItemBlockRenderTypes.java`](../../../refer/diff/24-25.patch#L1988-L1998) | 为 `Blocks.VAULT` 注册 `RenderType.cutout()` | 无 |
| [`ItemEntityRenderer.java`](../../../refer/diff/24-25.patch#L3382-L3545) | 抽取 `getSeedForItemStack`、`getRenderedAmount`（`@VisibleForTesting`）与双重载 `renderMultipleFromCount`，供 `VaultRenderer` 复用 | 渲染逻辑等效抽取，无物品模型/贴图变化 |
| [`EnchantmentTableParticle.java`](../../../refer/diff/24-25.patch#L1197-L1304)（**删除**） & [`FlyTowardsPositionParticle.java`](../../../refer/diff/24-25.patch#L1305-L1450)（**新增**） | 用通用 `FlyTowardsPositionParticle` 替代原 `EnchantmentTableParticle`，支持可选全亮（`isGlowing`）与 `LifetimeAlpha`；内部挂入 `EnchantProvider`、`NautilusProvider` 与新增的 `VaultConnectionProvider`（透明渐变、1.5 倍缩放、亮度 240） | `1.20.3` 与 `1.20.5` JAR 核实 `assets/minecraft/particles/enchant.json` 与 `nautilus.json` 内容逐字节相同；`EnchantProvider` / `NautilusProvider` 使用默认 `ALWAYS_OPAQUE` 与旧物理/尺寸，显示不变；`vault_connection.json` 与贴图均为纯新增 |
| [`Particle.java`](../../../refer/diff/24-25.patch#L1451-L1475) | 新增记录 `Particle.LifetimeAlpha(startAlpha, endAlpha, startAtNormalizedAge, endAtNormalizedAge)` | 无 |
| [`ParticleEngine.java`](../../../refer/diff/24-25.patch#L1476-L1549) | `ParticleTypes.ENCHANT` 切至 `FlyTowardsPositionParticle.EnchantProvider`，新增 `ParticleTypes.VAULT_CONNECTION → VaultConnectionProvider`；`render()` 移除 `PoseStack` 与 `BufferSource` 参数 | 无 |

---

## 2. `MapId`、盔甲材料层、快捷栏序列化与容器适配（16 个文件）

### 2.1 `MapId` 记录与 `MapDecoration.name()` 可选化（5 个文件）

- [`MapRenderer.java`](../../../refer/diff/24-25.patch#L224-L269)、[`CartographyTableScreen.java`](../../../refer/diff/24-25.patch#L573-L658)、[`ItemInHandRenderer.java`](../../../refer/diff/24-25.patch#L1999-L2029)、[`ItemFrameRenderer.java`](../../../refer/diff/24-25.patch#L3546-L3595)、[`ClientLevel.java`](../../../refer/diff/24-25.patch#L869-L931)：
  - 地图标识由裸 `int` / `"map_<id>"` / `OptionalInt` 统一替换为 `MapId` 记录（对应 `MapItemSavedData` 缓存键）；`MapDecoration.name()` 改为 `Optional<Component>`；
  - 对资源包中的 `map/map_background.png`、`map/map_icons.png`、制图台精灵（`SCALED_MAP_SPRITE`、`DUPLICATED_MAP_SPRITE`、`LOCKED_SPRITE`）均无路径或坐标改动。

### 2.2 盔甲材料层与可染色标签化（3 个文件）

- [`ItemColors.java`](../../../refer/diff/24-25.patch#L154-L165)：`DyeableLeatherItem.getColor(itemStack)` 静态工具取代接口强转。
- [`HorseArmorLayer.java`](../../../refer/diff/24-25.patch#L3769-L3807)：`horse.getArmor()` → `horse.getBodyArmorItem()`；`AnimalArmorItem.Type.EQUESTRIAN` → `BodyType.EQUESTRIAN`；`DyeableAnimalArmorItem` 实例判断改为 `itemStack.is(ItemTags.DYEABLE)`。
- [`HumanoidArmorLayer.java`](../../../refer/diff/24-25.patch#L3808-L3911)：移除基于 `ArmorItem.getMaterial().getName()` 拼接的 `getArmorLocation(...)` 及 `DyeableArmorItem` 特判，改为遍历 `armorMaterial.layers()` 按 `layer.dyeable()` 着色并读取 `layer.texture(usesInnerModel)`；`renderTrim` 改接 `Holder<ArmorMaterial>`。
  - **`1.20.5` 字节码取证**：检查 `1.20.5` JAR 中 `ArmorMaterial$Layer`（`csg$a`）与 `ArmorMaterials`（`csh`），确认 `layer.texture(bl)` 的模板仍为 **`"textures/models/armor/<name>_layer_<1|2><suffix>.png"`**（原版各盔甲材质路径与 `1.20.3` 完全一致；盔甲贴图迁至 `textures/entity/equipment/` 发生于后续 Format 37 / `24w36a`）。

### 2.3 容器微调、创意快捷栏 `Codec` 与组件传参（8 个文件）

- [`HorseInventoryScreen.java`](../../../refer/diff/24-25.patch#L709-L720)：`this.horse.canWearArmor()` 改名 `canWearBodyArmor()`；槽位精灵不变。
- [`LoomScreen.java`](../../../refer/diff/24-25.patch#L741-L757)：织布机预览旗帜将 `scale(24, -24, 1)` + `translate(0.5, 0.5, 0.5)` + `scale(2/3, -2/3, -2/3)` 重写为 `scale(24, 24, 1)` + `translate(0.5, -0.5, 0.5)` + `scale(2/3, 2/3, -2/3)`（两处负 Y 缩放抵消，消除面法线翻转），最终变换矩阵与图案贴图读取不变。
- [`Hotbar.java`](../../../refer/diff/24-25.patch#L1550-L1657)、[`HotbarManager.java`](../../../refer/diff/24-25.patch#L1-L42)、[`CreativeModeInventoryScreen.java`](../../../refer/diff/24-25.patch#L659-L708)：本地已保存快捷栏从 `ForwardingList<ItemStack>` + `ListTag` 改用 `Hotbar.CODEC`（`Codec.PASSTHROUGH` + `RegistryOps<Tag>`）；新增 `load(Provider)` / `storeFrom(Inventory, RegistryAccess)`。
- [`KeyboardHandler.java`](../../../refer/diff/24-25.patch#L43-L74)、[`OptimizeWorldScreen.java`](../../../refer/diff/24-25.patch#L758-L804)、[`ClientCommonPacketListenerImpl.java`](../../../refer/diff/24-25.patch#L848-L868)：向 `BlockEntity.saveWithoutMetadata` / `WorldUpgrader` 传递 `RegistryAccess`；适配 `ClientboundResourcePackPushPacket.prompt()`（`Optional`）与 `ClientboundDisconnectPacket.reason()`。

---

## 3. 远程调试采样订阅与网络协议细节（10 个文件）

| 类与补丁位置 | 核心变化 |
| :--- | :--- |
| [`DebugSampleSubscriber.java`](../../../refer/diff/24-25.patch#L1135-L1173)（**新增**） | 客户端开启 FPS/TPS 调试图表（`showFpsCharts()`）时每 `5000ms` 自动发送 `ServerboundDebugSampleSubscriptionPacket(RemoteDebugSampleType.TICK_TIME)` |
| [`DebugScreenOverlay.java`](../../../refer/diff/24-25.patch#L270-L347)、[`AbstractDebugChart.java`](../../../refer/diff/24-25.patch#L396-L455)、[`BandwidthDebugChart.java`](../../../refer/diff/24-25.patch#L456-L478)、[`FpsDebugChart.java`](../../../refer/diff/24-25.patch#L479-L501)、[`PingDebugChart.java`](../../../refer/diff/24-25.patch#L502-L524)、[`TpsDebugChart.java`](../../../refer/diff/24-25.patch#L525-L572)、[`PingDebugMonitor.java`](../../../refer/diff/24-25.patch#L1174-L1196)、[`IntegratedServer.java`](../../../refer/diff/24-25.patch#L3912-L3942) | `SampleLogger` 替换为 `SampleStorage`（图表接口）与 `LocalSampleLogger`（环形缓冲实现）；`DebugScreenOverlay` 新增 `remoteSupportingLoggers` 与 `logRemoteSample(long[], RemoteDebugSampleType)`，当 `tickTimeLogger.size() > 0` 时多人联机同样可绘 TPS 图表；`IntegratedServer` 覆写 `isTickTimeLoggingEnabled() -> true` |
| [`ClientPacketListener.java`](../../../refer/diff/24-25.patch#L932-L1134) | 持有 `DebugSampleSubscriber` 并新增 `handleDebugSample`；`RecipeManager` 构造传入 `this.registryAccess`；`BlockEntity.load` 传 `registryAccess`；`handleSetEquipment` 缩小到 `instanceof LivingEntity`；`MapId` 与多个 `Clientbound*Packet`（`ServerData`、`ActionBar`、`Title`、`Subtitle`、`TabList`、`CommandSuggestions`、`PlayerCombatKill`、`SetScore`）改用 record 访问器或 `Optional` 解包 |

上述改动不涉及任何纹理、模型、声音事件或翻译键定义变更（无资源包迁移需求）。
