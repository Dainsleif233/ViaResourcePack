# Java 侧重构（75.0 → 76.0）

补丁 182 个文件全部在 `net/minecraft/client/**`。这里只记录对资源契约或后续迁移判断有意义的点；纯内部改名从略。

## 1. 光照贴图渲染路径

- **删除** `LightTexture`（186 行），**新增**四个类：
  - `Lightmap`：创建 16×16 的 RGBA8 光照贴图纹理与 `MappableRingBuffer` UBO（std140，6 个 float + 4 个 vec3），用 `RenderPipelines.LIGHTMAP` 绘制全屏三角形（`draw(0, 3)`），每帧 `rotate()` 环形缓冲。静态 `getBrightness(DimensionType, level)`：`v = level / 15`，`curved = v / (4 - 3v)`，`Mth.lerp(dimensionType.ambientLight(), curved, 1.0F)`。
  - `LightmapRenderStateExtractor`：`tick()` 更新方块光闪烁并置 `needsUpdate`；`extract()` 从相机的 `attributeProbe` 读取 `EnvironmentAttributes` 的 `BLOCK_LIGHT_TINT`、`SKY_LIGHT_FACTOR`、`SKY_LIGHT_COLOR`、`AMBIENT_LIGHT_COLOR`、`NIGHT_VISION_COLOR`，把末地闪光强度叠进 `skyFactor`，按 gamma 与 `darknessEffectScale` 选项算 `brightness`/`darknessEffectScale`，夜视强度取 `GameRenderer.getNightVisionScale` 或潮涌能量下的水下视力，最后取 `getBossOverlayWorldDarkening`。
  - `LightmapRenderState`：`needsUpdate`、`blockFactor`、`blockLightTint`、`skyFactor`、`skyLightColor`、`ambientColor`、`brightness`、`darknessEffectScale`、`nightVisionEffectIntensity`、`nightVisionColor`、`bossOverlayWorldDarkening`。
  - `UiLightmap`：1×1 的 `DynamicTexture`，像素填 `-1`（不透明白），配 `GameRenderer.useUiLightmap` 供界面渲染。
- `GameRenderer`：`darkenWorldAmount`/`darkenWorldAmountO` 更名为 `bossOverlayWorldDarkening`/`bossOverlayWorldDarkeningO`；`lightTexture` 字段换成上述四个对象；`close()` 逐个释放，`tick()` 调 `lightmapRenderStateExtractor.tick()`。
- `RenderSetup`：`Sampler2` 由 `gameRenderer.lightTexture().getTextureView()` 改为 `gameRenderer.lightmap()`，仍是 clamp-to-edge + LINEAR。

## 2. 调试界面

- `DebugEntryLookingAtBlock` 与 `DebugEntryLookingAtFluid`（各 67 行）删除，合并为 `DebugEntryLookingAt`（159 行），另新增 `DebugEntryLookingAtEntityTags`（28 行）；`DebugScreenOverlay` 52/18。
- `Options` 新增 `keyDebugLightmapTexture`；`KeyboardHandler` 在按键匹配时调用 `getDebugOverlay().toggleLightmapTexture()`。对应语言键 `key.debug.lightmapTexture`（"Lightmap Texture"）。

## 3. GUI 滚动区域与输入

- `AbstractScrollArea`：新增 `ScrollbarSettings` 记录（滚动条宽度、滚动速率、最小高度 32），`scrollbarVisible()` → `scrollable()`，滚动条宽度不再硬编码 6。
- `ScrollableLayout`：新增 `ReserveStrategy` 枚举（`BOTH`/`RIGHT` 等）、可配置滚动条间距与 `minHeight`。
- `MultiLineEditBox`：用 `AbstractScrollArea.defaultSettings(9.0 / 2.0)` 取代 `scrollRate()` 覆写。
- `EditBox`：删除基于 `Predicate<String>` 的过滤器 API（`setFilter` 及两处校验）。
- `GridLayout`：内部 `CellInhabitant` 改为 `ChildContainer`。
- `ContainerEventHandler`：方向键导航改用 `getBorderForArrowNavigation` 与 `ArrowNavigation.previousFocus`；`setFocused(false)` 会清空焦点。
- `Tooltip`：增加 `Optional<TooltipComponent>` 与样式 `Identifier`，新增工厂方法。
- 随之调整的还有 `AbstractContainerScreen`（68/51）、`CreativeModeInventoryScreen`（19/21）、`AbstractTextAreaWidget`（20/5）等。

## 4. 粒子光坐标

`particle` 包 22 个文件把 `getLightColor(float)` 改名为 `getLightCoords(float)`，改用原版 `LightCoordsUtil`。例如 `FlyTowardsPositionParticle`：发光时 `return LightCoordsUtil.withBlock(super.getLightCoords(a), 15)`；否则按生命周期四次方曲线 `LightCoordsUtil.addSmoothBlockEmission(super.getLightCoords(a), brightness)`。`QuadParticleRenderState` 14/14。

## 5. 窗口与渲染后端

- `VirtualScreen`（26 行）删除；`Minecraft`（64/53）改为直接 `new Window(..., GpuBackend[]{new GlBackend()}, shader 查找函数, new GpuDebugOptions(...))`，不再调用 `RenderSystem.initRenderer`。
- tick 循环新增 `RenderSystem.pollEvents()`，并删除原来的 `gpuAsync` 段（`RenderSystem.executePendingTasks` 与渲染计时段）。

## 6. 其余

- `renderer/block`：`ModelBlockRenderer` 33/54、`LiquidBlockRenderer` 28/33。
- `renderer`：`LevelEventHandler` 12/21、`LevelRenderer` 10/15、`AbstractEndPortalRenderer` 10/10、`DynamicTexture`（`NativeImage` 字段不再可空）。
- `sounds`：`SoundBufferLibrary` 11/11；`server`：`MinecraftServer` 3/10；`resources/language`：`Language` 1/2。
- `renderer/item/properties/select/ContextEntityType`：`owner.getType().builtInRegistryHolder().key()` → `owner.typeHolder().unwrapKey().orElse(null)`。
- GUI 元素渲染：书籍界面、玩家皮肤、物品提交等处把 light 参数由 `15728880` 改为 `0`，与白色 `UiLightmap` 配套。

## 7. 对资源包的影响

本补丁没有新增或删除任何资源文件，也没有改变资源读取路径、模型/方块状态/物品定义的 schema。对资源包作者唯一可见的契约变化是第 1 节的光照贴图 UBO 与 `lightmap.fsh`（见 [lightmap-and-shaders.md](lightmap-and-shaders.md)）。
