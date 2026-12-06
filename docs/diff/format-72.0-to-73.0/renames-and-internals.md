# 改名与内部重构

## 1. Identifier 大改名

本补丁的主体是 Mojang 把 `ResourceLocation` 改名为 `Identifier`（包仍是 `net.minecraft.resources`），以及一批配套改名：

- `ResourceLocationSearchTree` → `IdentifierSearchTree`（新文件，旧文件删除）；
- `net.minecraft.Util` → `net.minecraft.util.Util`，`net.minecraft.FileUtil` → `net.minecraft.util.FileUtil`；
- `SoundInstance.getLocation()` → `getIdentifier()`，`AbstractSoundInstance` 的字段 `location` → `identifier`；
- `PostChain.MAIN_TARGET_ID`、`TextureAtlas.LOCATION_*`、各类 `*_LOCATION` 常量的类型全部跟着换，但字符串值不变。

这些改名不改变任何资源路径或 JSON 结构。

## 2. 字符串字面量全集差分

方法：抽出补丁中每个文件的增/删行里的全部字符串字面量，做多重集差分。资源路径、`sounds.json` 事件键、着色器文件名、JSON 字段名在 Java 代码里都是字面量，因此这一步能一次覆盖它们。

净差结果：

- 只被移除：`textures/entity/nautilus/zombie_nautilus.png`；调试串 `Local Difficulty: %.2f // %.2f (Day %d)`。
- 只被新增：`textures/atlas/items.png`；调试串 `Local Difficulty: %.2f // %.2f`。
- 其余全部成对相同。

结论：没有声音事件键、着色器路径、`pack.mcmeta` 字段或模型/字体 JSON 字段名的变化；GUI 的贴图字面量（如 `hud/experience_bar_background`）也没有变化。

## 3. 天空与维度渲染

- 删除 `renderer/DimensionSpecialEffects.java`；`SkyRenderState` 的 `skyType` 改为 `skybox`（`DimensionType.Skybox`），`timeOfDay` 拆成 `moonAngle`/`starAngle`；
- `SkyRenderer.extractRenderState` 改用 `camera.attributeProbe()` 读取 `EnvironmentAttributes.SUN_ANGLE`/`MOON_ANGLE`/`STAR_ANGLE`（角度转弧度）；
- `renderSkyDisc(float, float, float)` 改为 `renderSkyDisc(int)`，用 `ARGB.vector4fFromARGB32`。

这是数据包维度类型与环境属性驱动的重构，不属资源包（与 55 → 56 的云高迁移同类）。

## 4. GUI、字体、渲染管线、音效

- GUI：`GuiGraphics.blit` 改为传 `RenderPipeline`；`Font.drawInBatch` 返回 `void` 并新增 `extractTextRenderState`；`GlyphRenderTypes` 跟着调整。
- 渲染管线：`RenderType`/`RenderTypes` 的纹理绑定增加 `MOVING_BLOCK_SAMPLER` 参数，`RenderSetup`/`RenderPass` 重排；`AbstractTexture`/`ReloadableTexture`/`SpriteContents` 的 sampler 查询多一个 boolean。
- 音效：`SoundManager` 构造不再收 `MusicManager`；`SoundEngine` 的 `refreshCategoryVolume`/`updateCategoryVolume(SoundSource, float)` 重排；`MusicManager.MusicFrequency` 选项删除；`SimpleSoundInstance.forMusic(SoundEvent)` 去掉音量参数。
- 其它：`LightTexture.getTarget` → `getTexture`；`Camera` 第三人称距离改读 `Attributes.CAMERA_DISTANCE`；`MapRenderer.WIDTH/HEIGHT` 改 `public`；`Options` 用 `dataVersion().version()`；`NarratorStatus` 新增 `shouldNarrateSystemOrChat()`；`KeyboardHandler` 的 `debugFeedback` → `debugFeedbackFormatted`；新增 `ClientWaypointManager`（定位条）。

## 5. 结论

除图集拆分（[atlas-split.md](atlas-split.md)）与僵尸鹦鹉螺贴图常量（[entity-and-panorama.md](entity-and-panorama.md)）外，本节点对旧资源包零语义变化；527 个文件里绝大多数只是改名。
