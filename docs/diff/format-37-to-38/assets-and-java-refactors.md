# 资产与 Java 侧变更（Format 37 → 38）

本边界除 7 个 core 着色器 JSON 外，资产侧只有新增 GUI 精灵、两处模板微调、两处装备模型数据修正与语言值修改；Java 侧 59 个文件全部是内部重构。逐条证据来自 `24w36a` / `24w37a` JAR 的 `assets/` 全量 CRC 比对与 [refer/diff/37-38.patch](../../../refer/diff/37-38.patch)。

## 1. 新增的 8 个 GUI 精灵

| 路径 | 尺寸 | 缩放声明 | 消费者 |
| :--- | :--- | :--- | :--- |
| `textures/gui/sprites/container/slot_highlight_back.png` + `.mcmeta` | 24×24 | `nine_slice`，`width/height` 24、`border` 4 | `AbstractContainerScreen` 槽位高亮 |
| `textures/gui/sprites/container/slot_highlight_front.png` + `.mcmeta` | 24×24 | 同上 | 同上 |
| `textures/gui/sprites/container/bundle/slot_highlight_back.png` + `.mcmeta` | 24×24 | 同上 | `ClientBundleTooltip` |
| `textures/gui/sprites/container/bundle/slot_highlight_front.png` + `.mcmeta` | 24×24 | 同上 | 同上 |

[补丁 :1032](../../../refer/diff/37-38.patch#L1032) 起，`AbstractContainerScreen` 的槽位高亮由 `fillGradient` 改为 `blitSprite` 这两个精灵；[补丁 :1184](../../../refer/diff/37-38.patch#L1184) 起 `ClientBundleTooltip` 用 `container/bundle/` 版本。

**判定：不处理（红线 12）。** 旧包不可能有同名文件，属新版本新增内容，由原版默认资源兜底。

## 2. 火把模板的 `cullface`

- `models/block/template_torch.json`：`down` 面移到数组末尾并加 `{"cullface":"down"}`。
- `models/block/template_redstone_torch.json`：新增 `down` 面 `{"uv":[7,13,9,15],"texture":"#torch","cullface":"down"}`。

**判定：不需迁移。** `cullface` 只决定「面被相邻方块遮挡时是否提交」，不改变可见像素。

## 3. 装备模型贴图 id 修正

| 文件 | 24w36a | 24w37a |
| :--- | :--- | :--- |
| `models/equipment/chainmail.json` | `minecraft:chain` | `minecraft:chainmail` |
| `models/equipment/netherite.json` | `minecraft:diamond` | `minecraft:netherite` |

解析方式是 EquipmentClientInfo.java:160（26.4）：

```java
return this.textureId.withPath(path -> "textures/entity/equipment/" + type.getSerializedName() + "/" + path + ".png");
```

即 `chain` 会找 `humanoid/chain.png`（不存在），`diamond` 会找 `humanoid/diamond.png`（钻石甲的图）。

**判定：不需迁移。** 这是原版数据修正而非定义变更；`chain` / `diamond` 是合法的任意贴图 id，作者可能自建同名贴图；旧值本身不是「能在旧版正常运行」的内容。

## 4. 语言文件

`lang/en_us.json` 键数 6880 → 6880，只有 3 处值修改：

- `container.beehive.bees` / `container.beehive.honey`：`%s/%s` → `%s / %s`
- `gamerule.minecartMaxSpeed.description`：句末加句号
- `options.rotateWithMinecart.tooltip`：措辞调整

**判定：不需迁移。** 无键增删，旧包覆写仍然命中。

## 5. Java 侧变更分组

| 主题 | 主要文件 | 说明 |
| :--- | :--- | :--- |
| Profiler 静态化 | `Minecraft`、`GameRenderer`、`LevelRenderer`、`LightTexture`、`SectionOcclusionGraph`、`GpuWarnlistManager`、`ParticleEngine`、`SoundManager` | `minecraft.getProfiler()` → `Profiler.get()`；push/pop → `Zone` try-with-resources |
| Tracy | `Main`、`Minecraft`、`GameConfig` | `--tracy` / `--tracyNoImages`、`TracyFrameCapture` |
| 执行器命名 | `Minecraft`（`resourceLoad`）、`SkinManager`（`unpackSkinTextures`）、`HttpTexture`（`downloadTexture`）、`SectionRenderDispatcher` | 线程名，无资源语义 |
| 世界创建 | `CreateWorldScreen`、`WorldCreationContext`、`PresetEditor`、`WorldCreationUiState`、`WorldOpenFlows` + 新增 `DataPackReloadCookie`、`InitialWorldCreationOptions`、`WorldCreationContextMapper` | 数据包重载 cookie 化 |
| 模型与图层 | `HumanoidModel`、`PlayerModel`、`PlayerCapeModel`、`ModelPart`、`HumanoidArmorLayer`、`HorseArmorLayer`、`CapeLayer`、`Deadmau5EarsLayer`、`PlayerRenderer`、`PlayerRenderState` | `copyPropertiesTo` 取代 `setupAnim`；披风几何微调；马甲 `RenderType` 改 `entityCutoutNoCull` |
| GUI / tooltip | `Gui`、`GuiGraphics`、`BundleMouseActions`、`ItemSlotMouseAction`、`AbstractContainerScreen`、`CreativeModeInventoryScreen`、`ClientBundleTooltip`、`TooltipRenderUtil` | `renderTooltip` 新增 `TOOLTIP_STYLE` 参数；`MARGIN` 8 → 9 |
| 物品 / 组件 | `ItemRenderer`、`ItemFrameRenderer`、`ItemInHandRenderer`、`ClientPacketListener`、`LocalPlayer`、`BookEditScreen` | `Items.FILLED_MAP` → `DataComponents.MAP_ID` 等 |
| reload 监听器 | `TextureAtlasHolder`、`ModelManager`、`TextureManager`、`FontManager`、`ParticleEngine` | `PreparableReloadListener` 去掉 `ProfilerFiller` 参数 |

## 6. 为什么这些都没有资源包定义变更

- JAR 比对里 **删除 0**：没有任何旧资源路径失去消费者，也就不存在「无法消费即删」的对象。
- 没有新增或改变「资源从哪读」的路径约定：唯一新增的精灵由 Java 常量引用。
- 没有 Schema / 字段语义变化：模板与装备模型只是值调整；语言文件键集不变。
- `SoundManager` 的 `sounds.json` 加载仍是遍历各命名空间的 `sounds.json`，只有 profiler 写法变化。

