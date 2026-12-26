# Format 37 → 38 源码级变更分析（24w36a → 24w37a）

本文档基于反混淆源码补丁 [refer/diff/37-38.patch](../../../refer/diff/37-38.patch)（**59 个客户端类文件**：56 改 + 3 新增 + 0 删除，共 **3432 行** diff、**227** 个 hunk、**+759 / −539**），结合 `24w36a` / `24w37a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量 CRC 比对、`javap` 字节码核对与 26.4 源码，梳理资源包格式从 **Format 37**（`24w36a`）跃迁至 **Format 38**（`24w37a` 起）的客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 @"24w36a"@ → @"24w37a"@ 为锚点确认（[补丁 :2095-2096](../../../refer/diff/37-38.patch#L2095-L2096)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 37, data 52}` 与 `{resource 38, data 53}`（`world_version` `4063` → `4065`）。Format 38 的首发快照就是 24w37a。*

**核心结论**

1. **本边界唯一改变旧包既有文件定义的是 7 个 `shaders/core/*.json` 的 `uniforms` 追加**：`24w36a` 这 7 个文件全部缺 `FogColor`，其中 `rendertype_beacon_beam` 还缺 `FogShape`、`rendertype_entity_translucent_emissive` 两个都缺（[子文档 §1](shader-fog-uniforms.md#1-变更清单)）。JSON 是整份覆盖：旧包若覆写这些文件，38 起会缺声明 ⇒ `ShaderInstance` 的 `Uniform` 为 `null` ⇒ 不上传 ⇒ GLSL uniform 保持初始值 `0` ⇒ 雾色 alpha 为 0（完全无雾）且雾距按球面而非柱面计算。**不报错、不崩溃，属静默视觉错误。**
2. **真正被 stage 读取的只是一部分**：`FogColor` 被 `core/entity.fsh`（`breeze_wind` / `energy_swirl` / `entity_translucent_emissive` / `eyes`）与 `rendertype_beacon_beam.fsh` 读取；`FogShape` 被 `core/entity.vsh`（`entity_translucent_emissive` 在 36a 缺失，是真正的修复）与 `glint.vsh` / `rendertype_lightning.vsh`（36a 已有）读取。`armor_entity_glint` 与 `lightning` 追加的 `FogColor` 是惰性声明（它们的 stage 不读该 uniform）。
3. **`include/fog.glsl` 两版逐字节相同**，`linear_fog` / `linear_fog_fade` / `fog_distance` 三个函数一字未改；`shaders/core` 的 JSON 总数 55 → 55。变化只在 7 个 JSON 的 uniform 声明。
4. **其余资产变化都不是定义变更**：新增 8 个 GUI 精灵（`container/slot_highlight_{back,front}` 与 `container/bundle/slot_highlight_{back,front}`，均 24×24、`nine_slice` border 4）属红线 12 的新内容；`models/block/template_torch.json` 与 `template_redstone_torch.json` 只是给 `down` 面补 `cullface`（视觉等价）；`models/equipment/{chainmail,netherite}.json` 是原版数据修正（`chain` → `chainmail`、`diamond` → `netherite`）；`lang/en_us.json` 只有 3 处值修改，键数 6880 → 6880。
5. **59 个文件的其余部分全部是 Java 内部重构**：Profiler 静态化、Tracy 集成、执行器命名、世界创建 cookie、模型与图层、GUI/tooltip、reload 监听器签名。它们不改变任何资源包内文件的定义或消费者。
6. **项目实现**：`PackFormatHistory` 已含 38，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L126-L129) 的 `case 38` 调用 `Shader38Upgrades` 补齐这 7 个程序的雾 uniform；其余「不迁移」的判定都是正确行为（见 §4）。

---

## 1. 版本与格式跃迁事实（59 个文件全览）

按职责把 [refer/diff/37-38.patch](../../../refer/diff/37-38.patch) 的 **59** 个文件划分为互斥的 **5 组**（`23 + 17 + 7 + 5 + 7 = 59`），路径前缀全部是 `net/minecraft/client/`：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 界面与提示 | 23 | `gui/`**：`Gui`、`GuiGraphics`、`BundleMouseActions`、`ItemSlotMouseAction`、`components/{BossHealthOverlay,ChatComponent,DebugScreenOverlay}`、`font/FontManager`、`screens/`** 15（含 `worldselection/`** 8：新增 `DataPackReloadCookie`/`InitialWorldCreationOptions`/`WorldCreationContextMapper`） | **有**（新精灵的消费者，无定义变更，见 §2.2） |
| 渲染与区块 | 17 | `renderer/`**：`GameRenderer`、`GpuWarnlistManager`、`ItemInHandRenderer`、`LevelRenderer`、`LightTexture`、`SectionOcclusionGraph`、`chunk/SectionRenderDispatcher`、`entity/{ItemFrameRenderer,ItemRenderer}`、`entity/layers/{CapeLayer,Deadmau5EarsLayer,HorseArmorLayer,HumanoidArmorLayer}`、`entity/player/PlayerRenderer`、`entity/state/PlayerRenderState`、`texture/{HttpTexture,TextureManager}` | 无 |
| 模型与实体层 | 7 | `model/{HumanoidModel,PlayerCapeModel,PlayerModel,geom/ModelPart}`、`player/{LocalPlayer,RemotePlayer}`、`particle/ParticleEngine` | 无 |
| 资源加载与服务器 | 5 | `resources/{SkinManager,TextureAtlasHolder,model/ModelManager}`、`sounds/SoundManager`、`server/IntegratedServer` | 无（reload 签名与 profiler 变化） |
| 客户端核心与世界 | 7 | `Minecraft`、`main/{GameConfig,Main}`、`multiplayer/{ClientHandshakePacketListenerImpl,ClientLevel,ClientPacketListener}`、`multiplayer/chat/report/ReportEnvironment` | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 24w36a（format 37） | 24w37a（format 38） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `28ff7dc5f3a5e1759bfc4e05eab3590b23c30c6f` | `0b48c22e8ed722bcae66e25a03531409681e648b` |
| 客户端 JAR 大小 | 27363881 B | 27403978 B |
| `version.json` 的 `pack_version` | `resource 37` / `data 52`（`world_version` 4063） | `resource 38` / `data 53`（`world_version` 4065） |
| JAR 内 `assets/` 条目数 | 8449 | 8457 |
| `assets/` 新增 / 删除 / 变更 | — | **8 / 0 / 12** |
| `shaders/core` 的 JSON 数 | 55 | 55（**零变化**） |
| `lang/en_us.json` 键数 | 6880 | 6880（**零增删**） |

> 关键：本边界**没有任何资源被删除或改名**（删除 0），也**没有新增资源目录约定**。唯一新增的 8 个条目是 GUI 精灵。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 4 | `textures/gui/sprites/container/slot_highlight_{back,front}.png` + 各自 `.mcmeta` | 槽位高亮（§2.2） |
| 新增 4 | `textures/gui/sprites/container/bundle/slot_highlight_{back,front}.png` + 各自 `.mcmeta` | 收纳袋 tooltip 高亮（§2.2） |
| 删除 0 | — | 无死文件 |
| 变更 1 | `lang/en_us.json` | 3 处值修改，键数不变（§2.5） |
| 变更 2 | `models/block/template_torch.json`、`template_redstone_torch.json` | `down` 面补 `cullface`（§2.3） |
| 变更 2 | `models/equipment/chainmail.json`、`netherite.json` | 贴图 id 修正（§2.4） |
| 变更 7 | `shaders/core/{rendertype_armor_entity_glint,rendertype_beacon_beam,rendertype_breeze_wind,rendertype_energy_swirl,rendertype_entity_translucent_emissive,rendertype_eyes,rendertype_lightning}.json` | 追加 `FogColor` / `FogShape`（§2.1） |

---

## 2. 变更分类与红线 12–14 判定

### 2.1 B 类：7 个 core 着色器定义的雾 uniform 补齐（唯一需要迁移的项）

这 7 个文件都在 `assets/minecraft/shaders/core/` 下，是**原版命名空间**的定义文件（B 类），迁移必须钉死精确路径，不得碰自定义命名空间。

| 文件 | 24w36a 的 `Fog*` uniforms | 24w37a 追加 |
| :--- | :--- | :--- |
| `rendertype_armor_entity_glint` | `FogStart, FogEnd, FogShape` | `FogColor` |
| `rendertype_beacon_beam` | `FogStart, FogEnd, FogColor` | `FogShape` |
| `rendertype_breeze_wind` | `FogStart, FogEnd, FogShape` | `FogColor` |
| `rendertype_energy_swirl` | `FogStart, FogEnd, FogShape` | `FogColor` |
| `rendertype_entity_translucent_emissive` | `FogStart, FogEnd` | `FogColor`、`FogShape` |
| `rendertype_eyes` | `FogStart, FogEnd, FogShape` | `FogColor` |
| `rendertype_lightning` | `FogStart, FogEnd, FogShape` | `FogColor` |

**判定：需要迁移（「改」）。** 旧包覆写这些 JSON 时缺声明，目标版本的原版定义已经补齐；不改会静默失去雾效。细节、stage 读取矩阵与运行时证据见 [shader-fog-uniforms.md](shader-fog-uniforms.md)。

### 2.2 红线 12：新增的 8 个 GUI 精灵

4 个精灵（两份目录、各 back/front）都是 24×24、`nine_slice`（`width`/`height` 24、`border` 4）的 GUI 精灵：

| 精灵 | 消费者（[补丁 :1032](../../../refer/diff/37-38.patch#L1032) 起、[补丁 :1184](../../../refer/diff/37-38.patch#L1184) 起） |
| :--- | :--- |
| `container/slot_highlight_back`、`container/slot_highlight_front` | `AbstractContainerScreen` 的槽位高亮由 `fillGradient` 改为 `blitSprite` |
| `container/bundle/slot_highlight_back`、`container/bundle/slot_highlight_front` | `ClientBundleTooltip` 的收纳袋格子高亮 |

**判定：不处理（红线 12）。** 旧包不可能有同名文件，新精灵由原版默认资源兜底；项目不创建、不补齐。

### 2.3 B 类：火把模板的 `cullface`

- `template_torch.json`：`down` 面从数组中间移到末尾并加 `{"cullface":"down"}`。
- `template_redstone_torch.json`：新增 `down` 面 `{"uv":[7,13,9,15],"texture":"#torch","cullface":"down"}`。

**判定：不需迁移。** `cullface` 只影响「面被相邻方块遮挡时是否提交」，不改变可见像素；旧包覆写模板时少一个 `cullface` 只是多画一个本来就看不见的面。

### 2.4 B 类：装备模型贴图 id 的原版数据修正

- `models/equipment/chainmail.json`：`minecraft:chain` → `minecraft:chainmail`
- `models/equipment/netherite.json`：`minecraft:diamond` → `minecraft:netherite`

26.4 的解析是 EquipmentClientInfo.java:160 的 `textureId.withPath(path -> "textures/entity/equipment/" + type.getSerializedName() + "/" + path + ".png")`：旧值 `chain` 指向不存在的 `humanoid/chain.png`，`diamond` 指向的是钻石甲贴图。

**判定：不需迁移。** 理由有三：①这是原版**数据修正**，不是定义（路径/字段/Schema）变更；②`chain` / `diamond` 是合法的任意贴图 id，作者可能自建了同名贴图，自动改写会破坏其设计；③旧值本来就不是「能在旧版正常运行」的内容，不满足迁移前提。37 边界文档 §2.1 已把这条列为「不能机械照抄当期原版数据」的反例。

### 2.5 B 类：语言文件

`lang/en_us.json` 6880 → 6880 键，仅 3 处值修改：`container.beehive.bees` / `container.beehive.honey` 的 `%s/%s` → `%s / %s`、`gamerule.minecartMaxSpeed.description` 加句号、`options.rotateWithMinecart.tooltip` 措辞。

**判定：不需迁移。** 没有键增删，旧包的语言覆写仍然命中。

### 2.6 无资源语义：Java 内部重构

| 主题 | 涉及文件 | 说明 |
| :--- | :--- | :--- |
| Profiler 静态化 | `Minecraft`、`GameRenderer`、`LevelRenderer`、`LightTexture`、`SectionOcclusionGraph`、`GpuWarnlistManager`、`ParticleEngine`、`SoundManager` 等 | `minecraft.getProfiler()` → `Profiler.get()`，push/pop → `Zone` try-with-resources |
| Tracy 集成 | `Main`、`Minecraft`、`GameConfig` | 新增 `--tracy` / `--tracyNoImages` 与 `TracyFrameCapture` |
| 执行器命名 | `Minecraft`、`SkinManager`、`HttpTexture`、`SectionRenderDispatcher` | `resourceLoad`、`unpackSkinTextures`、`downloadTexture` |
| 世界创建 | `CreateWorldScreen`、`WorldCreationContext`、`PresetEditor`、`WorldCreationUiState`、`WorldOpenFlows` + 3 个新文件 | `DataPackReloadCookie` record、`InitialWorldCreationOptions` record、`WorldCreationContextMapper` 接口 |
| 模型与图层 | `HumanoidModel`、`PlayerModel`、`PlayerCapeModel`、`ModelPart`、`HumanoidArmorLayer`、`HorseArmorLayer`、`CapeLayer`、`Deadmau5EarsLayer`、`PlayerRenderer`、`PlayerRenderState` | `copyPropertiesTo` 取代 `setupAnim`；披风几何微调；马甲 `RenderType` 换为 `entityCutoutNoCull` |
| GUI / tooltip | `Gui`、`GuiGraphics`、`BundleMouseActions`、`ItemSlotMouseAction`、`AbstractContainerScreen`、`CreativeModeInventoryScreen`、`ClientBundleTooltip`、`TooltipRenderUtil` 等 | `renderTooltip` 新增 `TOOLTIP_STYLE` 参数；`MARGIN` 8 → 9；槽位高亮改用精灵 |
| 物品 / 组件 | `ItemRenderer`、`ItemFrameRenderer`、`ItemInHandRenderer`、`ClientPacketListener`、`LocalPlayer`、`BookEditScreen` | `Items.FILLED_MAP` → `DataComponents.MAP_ID` 等 |
| reload 监听器 | `TextureAtlasHolder`、`ModelManager`、`TextureManager`、`FontManager`、`ParticleEngine` | `PreparableReloadListener` 去掉 `ProfilerFiller` 参数 |

**判定：pass-through。** 这些都不改变资源包内文件的定义、路径或消费者。

---

## 3. 子文档索引

| 子文档 | 内容 |
| :--- | :--- |
| [shader-fog-uniforms.md](shader-fog-uniforms.md) | 7 个 core JSON 的 `FogColor`/`FogShape` 追加、stage 读取矩阵、缺失时的运行时行为、迁移设计与测试 |
| [assets-and-java-refactors.md](assets-and-java-refactors.md) | 8 个新 GUI 精灵、火把模板、装备模型、语言文件与 Java 侧变更分组 |

---

## 4. 迁移实现对比

| 变更 | 分类 | 判定 | 项目实现 |
| :--- | :--- | :--- | :--- |
| 7 个 `shaders/core/*.json` 补 `FogColor`/`FogShape` | B 类 | 需迁移（改） | 已实现：`case 38` → `Shader38Upgrades` |
| 8 个 GUI 精灵 | 新内容 | 不处理（红线 12） | 完整（不创建） |
| 火把模板 `cullface` | B 类 | 不需迁移 | 完整 |
| 装备模型贴图 id 修正 | B 类 | 不需迁移 | 完整 |
| 语言文件 3 处值修改 | B 类 | 不需迁移 | 完整 |
| Java 内部重构 | 无 | pass-through | 完整 |

### 4.1 已实现：7 个 core JSON 的雾 uniform

- 落点：[IntermediatePackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L126-L129) 的 `case 38` → [Shader38Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader38Upgrades.java)。
- 做法：只处理 `assets/minecraft/shaders/core/` 下这 7 个精确文件名（大小写折叠比对）。读取 `uniforms` 数组，缺 `FogColor` 则追加 `{"name":"FogColor","type":"float","count":4,"values":[0.0,0.0,0.0,0.0]}`、缺 `FogShape` 则追加 `{"name":"FogShape","type":"int","count":1,"values":[0]}`；已有条目与作者值一律保留；只有真正追加时才写回并告警。
- 边界：`uniforms` 缺失或不是数组时告警保留；坏 JSON 由 `readObject` 告警保留；自定义命名空间与其他 core 程序不读不改。
- 测试：[IntermediateFormat38UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat38UpgradeTest.java) 的 7 个用例覆盖追加与顺序、两个都缺、作者值保留、自定义命名空间与其他程序不动、坏 JSON、缺 `uniforms`、`uniforms` 非数组。

---

## 5. 观察项

1. `24w37a` 的 `world_version` 是 4065（跳过 4064），属内部版本号，不影响资源包。
2. 7 个 JSON 里 `armor_entity_glint` 与 `lightning` 追加的 `FogColor` 是惰性声明（对应 stage 不读），迁移时仍按原版补齐，以保持与原版逐字段一致。
3. `models/equipment` 的 `chain`/`netherite` 修正是 37 边界文档 §2.1 预告过的反例：36 的原版 JSON 自身是错的，迁移目标名必须按 37+ 的正确命名。
4. `TooltipRenderUtil.MARGIN` 8 → 9 是内部布局常量，不读任何资源。
5. 本边界没有删除任何资源，因此不存在「无法消费即删」的对象。