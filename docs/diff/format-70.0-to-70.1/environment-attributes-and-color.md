# 环境属性接管与颜色数学

本文件覆盖 `refer/diff/70.0-70.1.patch` 中 `renderer/`、`color/`、`sounds/` 与根目录文件的改动。结论先说：这些变化读的是世界/维度数据与像素，**不涉及资源包文件的定义**。

## 1. `EnvironmentAttributes` 接管生物群系字段

25w42a 把一批原先由 `Biome` / `DimensionType` / `DimensionSpecialEffects` 直接提供的环境值，改由世界属性系统（`net.minecraft.world.attribute.EnvironmentAttributes`、`EnvironmentAttributeSystem`，经 `Camera.attributeProbe()`、`ClientLevel.environmentAttributes()`）提供；`AmbientSounds`、`AmbientAdditionsSettings`、`BackgroundMusic` 记录类现在位于 `net.minecraft.world.attribute`。

| 旧来源 | 新来源 | 位置 |
|---|---|---|
| `Biome.getFogColor()`（经 `cubicBiomeSampler` 在相机处采样） | `EnvironmentAttributes.FOG_COLOR` | `fog/environment/AirBasedFogEnvironment` |
| 固定距离 96 × `HAS_CLOSER_WATER_FOG` 生物群系标签 | `EnvironmentAttributes.WATER_FOG_RADIUS` | `fog/environment/WaterFogEnvironment` |
| `Biome.getWaterFogColor()` | `EnvironmentAttributes.WATER_FOG_COLOR` | `fog/environment/WaterFogEnvironment` |
| `dimensionType().cloudHeight()` 与云状态 | `CLOUD_HEIGHT` / `CLOUD_OPACITY` | `renderer/LevelRenderer` |
| `Biome.getBackgroundMusic()` / `getBackgroundMusicVolume()` | `BACKGROUND_MUSIC` / `MUSIC_VOLUME` | `Minecraft.getSituationalMusic()` / `getMusicVolume()` |
| `Biome.getAmbientLoop()` / `getAmbientAdditions()` / `getAmbientMood()` | `AMBIENT_SOUNDS`（`AmbientSounds.loop/additions/mood`） | `resources/sounds/BiomeAmbientSoundsHandler` |
| `DimensionSpecialEffects.isFoggyAt(...)` | `EnvironmentAttributes.EXTRA_FOG` | `renderer/GameRenderer` |

配套的 Java 改动：

- `DimensionSpecialEffects` 删除抽象方法 `isFoggyAt`；`EndEffects.getBrightnessDependentFogColor` 不再把颜色乘以 0.15，直接返回 `vec3`。
- `BiomeAmbientSoundsHandler` 的循环音效改为以 `Holder<SoundEvent>` 为键。
- `Minecraft.getSituationalMusic()` 返回可空的 `Music`（原 `MusicInfo`），由 `BACKGROUND_MUSIC.select(创造飞行, 水下)` 选出曲目；音量取 `MUSIC_VOLUME`。`sounds/MusicInfo` 被删除，`MusicManager` 内联了原有的 `canReplace` 判断。

影响面：这些值来自世界/维度数据（数据包），资源包里没有对应文件，本模组的资源包迁移不涉及。

## 2. 颜色数学：pow2.2 近似 → 精确 sRGB

- `ARGB.lerp` → `ARGB.srgbLerp`：`color/ColorLerper`（染料循环色）与 `texture/SpriteContents`（动画帧插值，只影响 `interpolate: true` 的动画纹理）。
- `texture/MipmapGenerator`：删除 `POW22` 查找表与 `gammaBlend` / `getPow22` / `getInversePow22`；混合改用 `ARGB.meanLinear(o, p, q, r)`，累积与 alpha 混合分别用 `ARGB.srgbToLinearChannel` / `ARGB.linearToSrgbChannel`。两个阈值不变：`LINEAR_ALPHA_CUTOFF = 0.3F`、`ALPHA_CUTOUT_CUTOFF = 96`（alpha 低于 96 仍归零）。
- 等价写法替换：`ARGB.color(x, -1)` → `ARGB.white(x)`（`texture/OverlayTexture`、`GuiGraphics` 的 blitSprite、`LevelRenderer` 等），`ARGB.color(102, -16777216)` → `ARGB.black(102)`。

## 3. 渲染与音效侧配套

- `RenderPipelines.LINES` 增加 `.withDepthWrite(false)`（与线框类管线一致）。
- `LevelRenderer`：云改用属性值；gizmo 改为 `addTemporaryGizmos` 并把 `GizmoInstance.getAlphaMultiplier(long)` 的透明度乘子传给 `emit`；方块命中框颜色为 `ARGB.black(102)`。
- `GameRenderer`：雾的开关改用 `EXTRA_FOG`；新增 `SharedConstants.DEBUG_ACTIVE_TEXT_AREAS` 下的文本活动区域调试叠加（见 [text-and-font-refactor.md](text-and-font-refactor.md)）。
- `RidingHappyGhastSoundInstance` 删除，新增通用的 `RidingEntitySoundInstance(player, entity, underwaterSound, soundEvent, soundSource, volumeMin, volumeMax, volumeAmplifier)`，按 `getEntitySpeed()` 与 `Mth.clampedLerp` 计算音量。
- `SplashManager`：`texts/splashes.txt` 的每一行解析为 `Component`（`DEFAULT_STYLE = Style.EMPTY.withColor(-256)`），`SplashRenderer` 接收 `Component`。
- 铜箱贴图：12 张 `textures/entity/chest/copper*.png` 重绘，画布与路径不变（像素差异见 [README.md §1.1](README.md#11-快照与资产差分)）。

## 4. 对资源包的影响

无资源包格式变化：环境属性属于世界/数据包数据，sRGB 颜色数学是渲染内部，音效与 splashes 改动读的是原版数据。资源包里的旧覆写（贴图、着色器、音效文件）继续按原路径生效，不需要迁移。
