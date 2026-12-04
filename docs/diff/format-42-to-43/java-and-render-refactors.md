# Java 侧与渲染重构

> 依据：`refer/diff/42-43.patch` 逐 hunk 阅读；分组见 `git apply --numstat`（119 文件 = 112 改 + 5 新增 + 2 删除）。本文只记有资源包含义或影响资源加载路径的条目，其余引擎内部重构列在末尾。

## 1. 与资源加载 / 资源包语义相关的改动

### 1.1 ShaderManager 与后处理链

- `ShaderManager.apply` 现在把 `configs.postChains` 里每个 `Pass` 的 program 也加入预编译列表（此前只编译 core program 与 include）。
- 新增 `tryTriggerRecovery`：编译失败时 `recoveryHandler` 只触发一次（由 `CompilationCache.triggeredRecovery` 记账）。
- `PostChain.createPass` 直接用 `pass.program()`，错误信息改用 `pass.programId()`。

对资源包：`post_effect/*.json` 里引用的 program 若不存在或编译失败，现在会更早、更明确地报错并触发一次恢复，而不是静默跳过。文件格式本身没有变化。

### 1.2 GuiGraphics 的精灵缩放与裁剪

- `enableScissor` 改用 `ScreenRectangle.transformAxisAligned(pose)`，在带变换的 pose 下裁剪区域仍然正确。
- `blitSprite` 对非 `Stretch` 缩放（即 `NineSlice`）改为 `enableScissor` + `blitSprite(resourceLocation, m-k, n-l, i, j, -1)`，不再走整图拉伸；一处九宫格参数由 `n` 改 `o`。
- 新增 `drawWordWrap(..., boolean shadow)`。

对资源包：这就是 `.mcmeta` 里 `gui.scaling` 真正生效的消费端。42 时代码对所有缩放都做整图拉伸，43 起按 `GuiSpriteScaling` 分派；作者若只覆盖 PNG 而没写边车，原版边车的 `nine_slice` 会作用到作者的整图上（见 `gui-slot-sprites-and-scaling.md`）。

### 1.3 粒子渲染类型改成 record

`ParticleRenderType` 由接口改为 `record(String name, @Nullable RenderType renderType)`：

| 常量 | 43 的 renderType |
| --- | --- |
| `TERRAIN_SHEET` | `translucentParticle(blocks)` |
| `PARTICLE_SHEET_OPAQUE` | `opaqueParticle` |
| `PARTICLE_SHEET_TRANSLUCENT` | `translucentParticle` |
| `CUSTOM` / `NO_RENDER` | `null` |

`RenderType` 同时新增 `opaqueParticle`、`translucentParticle`、`weather`、`sky`、`endSky`、`sunriseSunset`、`stars`、`celestial`、`blockScreenEffect`、`fireScreenEffect`、`worldBorder` 等工厂。

对资源包：粒子贴图仍走 `particles/*.json` 与图集，路径未变；这是渲染层重组。

### 1.4 屏幕效果与天空渲染

- `ScreenEffectRenderer`：`renderTex`/`renderWater`/`renderFire` 改用 `MultiBufferSource` + `RenderType.blockScreenEffect`/`fireScreenEffect`，去掉对 `RenderSystem` 状态机的直接操作。
- `SkyRenderer`：改为 `MultiBufferSource`/`VertexBuffer` 重写，`END_SKY_LOCATION` 由 private 改 public；`WorldBorderRenderer.FORCEFIELD_LOCATION` 同样改 public。

对资源包：`textures/environment/end_sky.png`、`textures/misc/{water_underwater,underwater,pumpkinblur,vignette}.png` 等路径不变，只是绘制方式变了。

### 1.5 模型层与实体模型

- `HangingSignRenderer`：`ModelLayers.createHangingSignModelName(woodType, AttachmentType)` 生成 `hanging_sign/<wood>/<wall|ceiling|ceiling_middle>`；`HangingSignModel` 拆成 `enum AttachmentType` + `record ModelKey`，`LayerDefinition` 按 attachment 生成。
- Banner：新增 `BannerModel` 与 `BannerFlagModel`，`ModelLayers.BANNER` 拆成 `STANDING_BANNER` / `WALL_BANNER`（各带 flag 子层）。
- `ModelLayers` 新增 `STRIDER_BABY`、`VILLAGER_BABY`；`VillagerHeadModel` 删除、新增 `VillagerLikeModel`；`RabbitModel`/`FelineModel`/`VillagerModel`/`WitchModel`/`ZombieVillagerModel` 适配幼年模型。

对资源包：这些都是模型几何，贴图路径不变（`textures/entity/{hanging_sign,signs,strider,villager}` 等）。若作者依赖旧模型贴图的 UV 排布，属于作者侧问题，非格式变化。

### 1.6 音乐与音效

`Music → MusicInfo`（新 record，含 `volume`）：`MusicManager` 新增 `currentGain` 与 `fadePlaying` 做淡入淡出，`SoundEngine`/`SoundManager` 增加 `setVolume`。

对资源包：`sounds.json` 与 `sounds/*.ogg` 的结构不变。

### 1.7 其余资源相关

- `Minecraft`：pick block 逻辑搬进 `gameMode.handlePickItemFromBlock/FromEntity`（对 `HitResult` 做 switch）；`reloadResourcePacks(...).thenRunAsync(..., this)` 保证回调在主线程；`TutorialToast` 构造多传 `font`。
- `DownloadedPackSource.updateToast` 改 `minecraft.execute(...)` 切回主线程。
- `Font`/`BakedGlyph`：字形批处理重构（35 增 28 删 / 69 增 20 删）。
- `CreakingAnimation`：新的关键帧格式解析。

## 2. 纯内部重构（零资源包语义）

`AdvancementWidget`（九宫格绘制）、`CreateFlatWorldScreen`、`ParticleEngine`、`TutorialToast`、`DisplayRenderer`、`WeatherEffectRenderer`、`ClientLevel`、`ClientPacketListener`、`PlayerInfo`、`LocalPlayer`、`RemotePlayer`、`tutorial/*` 5 个文件、`ServerSelectionList`/`ObjectSelectionList`/`ScreenRectangle`（`transformAxisAligned`）等。

## 3. 小结

本边界没有任何 Java 侧的「资源包格式」变化：路径、JSON schema、图集来源都没有被 Java 改动改变。真正需要迁移的 6 项全部来自 assets 侧的路径挪动、边车新增与 blockstate/谓词键变化，已在 `README.md` 与另两篇子文档中逐项判定。
