# Java 与 UI 内部重构

本边界 74 个文件中的 Java 改动都不改变资源文件的读取 schema。以下按主题归类，证据均来自 `refer/diff/46-47.patch`。

## 1. 模型加载与图集

- `AtlasSet`、`ModelManager`：手写 stream/`Collectors.toMap` 改成 `Util.mapValues`（`ModelManager` 用 `CompletableFuture::join`）。
- `BlockStateModelLoader`：`Maps.transformValues` → `Util.mapValuesLazy`（惰性视图）。
- `MultiVariant`、`WeightedBakedModel`：`SimpleWeightedRandomList` → `WeightedList`（builder / `Weighted` 取值 API）。
- `MissingBlockModel`、`SimpleBakedModel`：`EnumMap` + 循环填充改成 `Util.makeEnumMap`。
- `BlockModelRotation`：手写 `OctahedralGroup` 旋转组合改成 `OctahedralGroup.fromAngles`。
- `Minecraft` 的环境音乐选择同步改用 `WeightedList.getRandom`。

⇒ blockstate / 模型 / 图集 JSON 的字段与语义未变。

## 2. 后处理

- `PostChainConfig.Pass.referencedTargets()` 现在把 `outputTarget` 也算作被引用目标（inputs 的引用并上 output）。
- `PostChain`：target 聚合改为 `passes().stream().flatMap(Pass::referencedTargets)`；`RenderTargetDescriptor` 构造多一个参数（传 0）。
- `PostPass`：不再对 render target 执行 `setClearColor` / `clear()`。
- `PostChainConfig` 只新增派生方法，没有 codec 字段变化；`post_effect` 资产未变。

## 3. 区块与渲染管线

- `SectionRenderDispatcher`：`RenderSection.origin` → `renderOrigin`，`sectionNode` 改为 volatile；取用方 `Octree`、`SectionOcclusionGraph`、`CompileTaskDynamicQueue`、`ChunkCullingDebugRenderer` 跟着改，坐标运算统一走 `SectionPos`（如 `SectionPos.sectionToBlockCoord(SectionPos.x(l))`、`SectionPos.of(vec3).center()`）。
- `LevelRenderer`：`RenderTargetDescriptor` 参数调整，实体轮廓 target 按 `shouldShowEntityOutlines()` 处理。
- `LightTexture`：暗效果混合因子改调 `LocalPlayer.getEffectBlendFactor(MobEffects.DARKNESS, f)`。
- `SupportBlockRenderer`：`move(int,int,int)` → `move(BlockPos)`；`LiquidBlockRenderer`：`Shapes.blockOccudes` → `Shapes.blockOccludes`（拼写修正）。
- `ItemBlockRenderTypes` 注册新方块 `WILDFLOWERS`、`LEAF_LITTER`；`ParticleEngine` 注册 `TINTED_LEAVES` → `FallingLeavesParticle.TintedLeavesProvider`；`FallingLeavesParticle` 新增该 provider；`BlockColors` 为新方块注册颜色。这些都是新内容。

## 4. GUI、聊天与提示

- `ClickEvent` / `HoverEvent` 从「枚举 + 值」改成 sealed interface / record 模式匹配：`OpenUrl`、`OpenFile`、`RunCommand`、`SuggestCommand`、`CopyToClipboard`、`ChangePage`、`ShowItem`、`ShowEntity`、`ShowText`。涉及 `Screen`、`GuiGraphics`、`DeathScreen`、`BookViewScreen`、`KeyboardHandler`、`Screenshot`、`Minecraft`。
- `Gui`：传送门与反胃 overlay 改用 `portalEffectIntensity` / `getEffectBlendFactor`。
- `AdvancementToast` / `Toast` / `ToastManager`：提示音改由 `Toast.getSoundEvent()` 提供，`ToastManager` 用集合对已播放事件去重。
- `DebugScreenOverlay`：`Maps.newEnumMap(Map.of(...))`、`getForceLoadedChunks`。
- `StructureBlockEditScreen`：新增 `structure_block.strict` 复选框（47 的新界面文本）。
- `ContainerEventHandler`：`mouseReleased` 改返回 `false`。
- `CreativeModeInventoryScreen`：玩家没有无限材料时切回 `InventoryScreen`。
- `AbstractContainerScreen`、`AnvilScreen`、`EnchantmentScreen`、`InventoryScreen`：`hasInfiniteItems` / `isCreative` / `instabuild` 统一改为 `player.hasInfiniteMaterials()`。
- `AccessibilityOnboardingScreen`：`Narrator.say(..., 1.0F)` 显式音量。

## 5. 玩家、输入与世界

- `LocalPlayer`：`spinningEffectIntensity` → `portalEffectIntensity`；`isControlledByLocalInstance` → `isLocalInstanceAuthoritative`；药水效果混合改走 `getEffectBlendFactor`。
- `ClientInput` / `KeyboardInput`：`leftImpulse` / `forwardImpulse` 改为 `moveVector`（`Vec2`）。
- `ClientPacketListener`：删除 `handleAddExperienceOrb` 等若干包处理调整。
- `ClientLevel`：新增 `getPushableEntities`；`MultiPlayerGameMode`：创造判断改由玩家能力驱动，`canAttackBlock` → `canDestroyBlock`。
- `RemotePlayer`：插值逻辑改用 `isInterpolating()` / `getInterpolation().interpolate()`。
- `ClientAdvancements`：加入 `shouldShowAdvancements()` 判断；`ClientCommonPacketListenerImpl`：`super.onPacketError(...)`。
- `ReportEnvironment`：版本锚点。

## 6. 入口与配置

- `Minecraft`：`startedCleanly` 的读取与全屏复位、`OpenFile`、`fpsPieProfiler` 构造参数。
- `Options`：`soundSourceVolumes` 改 `Util.makeEnumMap`，新增持久化字段 `startedCleanly`，`getFullscreenVideoModeString()`。
- `GameNarrator`：旁白音量乘 `SoundSource.VOICE × MASTER`。

**结论**：以上没有一处改变资源包文件的路径或 schema。
