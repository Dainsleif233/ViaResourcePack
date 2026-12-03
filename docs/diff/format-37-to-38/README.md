# Format 37 → 38 源码级变更分析（24w36a → 24w37a）

本文档基于反混淆源码补丁 [refer/diff/37-38.patch](../../../refer/diff/37-38.patch)（**59 个客户端类文件**：56 改 + 3 新增 + 0 删除，共 **3433 行** diff、**227** 个 hunk、**+759 / −539**），结合 `24w36a` / `24w37a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量比对、逐文件 difflib 与 PNG 尺寸实测，梳理资源包格式从 **Format 37**（`24w36a`）跃迁至 **Format 38**（`24w37a` 起）的客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w36a"` → `"24w37a"` 为锚点确认（[补丁 :2095-2096](../../../refer/diff/37-38.patch#L2095-L2096)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 37, data 52}` 与 `{resource 38, data 53}`（`world_version` `4063` → `4065`）。Format 38 的首发快照就是 24w37a。*

**核心结论**

1. **本边界的资源侧只有 8 个新增文件、零删除、零改名**：`textures/gui/sprites/container/slot_highlight_{back,front}.png(+.mcmeta)` 与 `textures/gui/sprites/container/bundle/slot_highlight_{back,front}.png(+.mcmeta)`，全部 24×24，`.mcmeta` 统一为 `nine_slice width 24 height 24 border 4`。旧包不可能持有同名文件，属红线 12 的「新版本新增内容」。
2. **唯一对旧包既有文件构成定义变更的是 7 个 `shaders/core/*.json`**：`rendertype_armor_entity_glint`、`rendertype_beacon_beam`、`rendertype_breeze_wind`、`rendertype_energy_swirl`、`rendertype_entity_translucent_emissive`、`rendertype_eyes`、`rendertype_lightning` 各追加 `FogColor` / `FogShape` 的 uniform 声明，**没有任何改名、删除或字段语义变化**。
3. **这 7 项的性质是「静默观感偏差」而非加载失败**：`FogColor` / `FogShape` 是**逐 program 的 uniform 表项**，不在 `shaders/include/fog.glsl`（该文件 36a 与 37a 字节完全相同，仅含 `linear_fog` / `linear_fog_fade` / `fog_distance` 三个函数、零 uniform 声明）。旧包覆写的 core JSON 缺这两项时 GLSL 侧不会编译失败，只是雾色/雾形 uniform 不被上传。
4. **`models/equipment/chainmail.json` 与 `netherite.json` 的变更属原版自身修 bug，不是旧包需要跟进的格式变更**：24w36a 的 `chainmail` 指向 `minecraft:chain`（该贴图在 36a/37a 均**不存在**）、`netherite` 指向 `minecraft:diamond`（净下界合金复用钻石图层）；24w37a 改成 `minecraft:chainmail` / `minecraft:netherite`，两者贴图都在。旧包覆写同名 JSON 时本来就该写 `chainmail` / `netherite`。
5. **两个 torch 模板的变更属原版几何补充**：`template_torch.json` 的 `down` 面补上 `"cullface": "down"`，`template_redstone_torch.json` 新增一个 `down` 面（`uv [7,13,9,15]`、`cullface down`）。前者只是剔除优化，后者补的是原本缺失的底面 ⇒ 旧包覆写这两个模板不需要改写。
6. **GUI 相关代码变更不产生资源语义**：`TooltipRenderUtil` 的 `MARGIN` 由 8 改 9、内边距 `±16` 改 `±18` 是纯布局；粒子侧新增 `ParticleDefinition(ResourceLocation id, Optional<List<ResourceLocation>> sprites)` 让一个粒子可以声明多条 sprite，旧的单 sprite 写法仍然合法；`HorseArmorLayer` 把马甲的渲染通道从 `armorCutoutNoCull` 换成 `entityCutoutNoCull`，**不改任何贴图路径**。
7. **项目实现完全没有覆盖本边界**：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 的 `switch (entered.major())` 只有 `case 36` / `case 37` / `case 44` 等，**没有 `case 38`**（[:159](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L159) 落到 `default` 空分支）。
8. **结论：1 项缺口（低危），其余全部 pass-through 即完整**。空缺只影响「旧包覆写过这 7 个 core JSON」的场景，且后果是雾效参数不生效而不是资源包加载失败。

---

## 1. 版本与格式跃迁事实（59 个文件全览）

按职责把 [refer/diff/37-38.patch](../../../refer/diff/37-38.patch) 的 **59** 个文件划分为互斥的 **5 组**（`23 + 21 + 3 + 7 + 5 = 59`），路径前缀全部是 `net/minecraft/client/`：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 界面与 GUI | 23 | `gui/Gui`、`gui/GuiGraphics`、`gui/ItemSlotMouseAction`、`gui/BundleMouseActions`、`gui/components/**` 3 个、`gui/font/FontManager`、`gui/screens/**` 15 个（含 `tooltip/{ClientBundleTooltip,TooltipRenderUtil}` 与 `worldselection/**` 8 个，其中新增 `DataPackReloadCookie`/`InitialWorldCreationOptions`/`WorldCreationContextMapper`） | **有**（slot_highlight 精灵消费点、tooltip 边距） |
| 渲染器与模型 | 21 | `renderer/**` 17 个（`GameRenderer`、`LevelRenderer`、`LightTexture`、`SectionOcclusionGraph`、`GpuWarnlistManager`、`ItemInHandRenderer`、`chunk/SectionRenderDispatcher`、`texture/{HttpTexture,TextureManager}`、`entity/{ItemFrameRenderer,ItemRenderer}`、`entity/player/PlayerRenderer`、`entity/state/PlayerRenderState`、`entity/layers/{CapeLayer,Deadmau5EarsLayer,HorseArmorLayer,HumanoidArmorLayer}`）+ `model/**` 4 个（`HumanoidModel`、`PlayerModel`、`PlayerCapeModel`、`geom/ModelPart`） | **有**（马甲渲染通道，见 §2.5） |
| 资源与纹理管理 | 3 | `resources/SkinManager`、`resources/TextureAtlasHolder`、`resources/model/ModelManager` | 无（仅加载时序） |
| 多人 / 玩家 / 粒子 | 7 | `multiplayer/**` 4 个（`ClientLevel`、`ClientPacketListener`、`ClientHandshakePacketListenerImpl`、`chat/report/ReportEnvironment`）、`player/{LocalPlayer,RemotePlayer}`、`particle/ParticleEngine` | **有**（粒子多 sprite，见 §2.5） |
| 客户端其它 | 5 | `Minecraft`、`main/{Main,GameConfig}`、`server/IntegratedServer`、`sounds/SoundManager` | 无 |

> 注意：**本补丁只覆盖 `net/minecraft/client/**` 一侧**。`models/equipment/chainmail.json` 与 `netherite.json` 的变更在补丁里**没有任何对应源码行**（它们只是原版数据文件的修正），结论来自两个 JAR 的逐字节 difflib，见 §1.2 与 §2.3。

### 1.1 两个快照的资产与版本比对

| 项目 | 24w36a（format 37） | 24w37a（format 38） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `28ff7dc5f3a5e1759bfc4e05eab3590b23c30c6f` | `0b48c22e8ed722bcae66e25a03531409681e648b` |
| 客户端 JAR 大小 | 27363881 B | 27403978 B |
| `version.json` 的 `pack_version` | `resource 37` / `data 52`（`world_version` 4063） | `resource 38` / `data 53`（`world_version` 4065） |
| JAR 内 `assets/` 条目数 | 8449 | 8457 |
| `assets/` 新增 / 删除 / 变更 | — | **8 / 0 / 12** |
| `shaders/core` JSON 数 | 55 | 55（**数量不变，其中 7 个内容变更**） |
| `shaders/post` 链数量 | 9 | 9（**零变化**） |
| `shaders/program` 文件数 | 0 | 0 |
| `textures/gui/sprites/container` 条目数 | 0 | 8 |
| `models/equipment` 文件数 | 26 | 26（2 个内容变更） |
| `lang/en_us.json` 键数 | 6880 | 6880（+0 / −0 / 改 4） |

> 关键：本边界**不增加也不删除任何着色器文件**，只给 7 个已有 core JSON 追加 uniform 表项；这也是「旧包覆写仍然可加载」的根据。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 8（4） | `textures/gui/sprites/container/slot_highlight_{back,front}.png` | 24×24，通用容器槽位高亮（§2.2） |
| 新增 8（4） | `textures/gui/sprites/container/bundle/slot_highlight_{back,front}.png` + 上述 4 张各自的 `.mcmeta` | 24×24，收纳袋专用版本；`nine_slice width 24 height 24 border 4` |
| 变更 12（1） | `shaders/core/rendertype_armor_entity_glint.json` | 追加 `FogColor`（`float`，`count 4`）（§2.1） |
| 变更 12（1） | `shaders/core/rendertype_beacon_beam.json` | 追加 `FogShape`（`int`，`count 1`，值 `[0]`） |
| 变更 12（1） | `shaders/core/rendertype_breeze_wind.json` | 追加 `FogColor` |
| 变更 12（1） | `shaders/core/rendertype_energy_swirl.json` | 追加 `FogColor` |
| 变更 12（1） | `shaders/core/rendertype_eyes.json` | 追加 `FogColor` |
| 变更 12（1） | `shaders/core/rendertype_lightning.json` | 追加 `FogColor` |
| 变更 12（1） | `shaders/core/rendertype_entity_translucent_emissive.json` | **同时**追加 `FogColor` 与 `FogShape`（+3 / −1 行，`FogEnd` 处补逗号） |
| 变更 12（2） | `models/equipment/{chainmail,netherite}.json` | `chain` → `chainmail`、`diamond` → `netherite`（§2.3） |
| 变更 12（2） | `models/block/{template_torch,template_redstone_torch}.json` | `down` 面补 `cullface`；后者新增一个 `down` 面（§2.4） |
| 变更 12（1） | `lang/en_us.json` | 键数不变，4 个键改值（无资源语义） |

> 实测样例（24w37a 的 `shaders/core/rendertype_eyes.json` 全文口径）：`vertex` / `fragment` 都是 `minecraft:core/entity`，`defines.flags` = `[EMISSIVE, NO_OVERLAY, NO_CARDINAL_LIGHTING]`，`samplers` = `[Sampler0]`，`uniforms` 追加后为 `ModelViewMat / ProjMat / ColorModulator / FogStart / FogEnd / FogColor / FogShape`。**没有任何 `.vsh` / `.fsh` 内容随本边界改变。**

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类：7 个 core JSON 追加雾效 uniform（有资源语义，唯一需要判断的变更）

24w37a 给 7 个 `shaders/core/*.json` 的 `uniforms` 数组尾部追加了雾效 uniform：

| 文件 | 追加项 |
| :--- | :--- |
| `rendertype_armor_entity_glint.json` | `{ "name": "FogColor", "type": "float", "count": 4, "values": [ 0.0, 0.0, 0.0, 0.0 ] }` |
| `rendertype_beacon_beam.json` | `{ "name": "FogShape", "type": "int", "count": 1, "values": [ 0 ] }` |
| `rendertype_breeze_wind.json` | `FogColor` |
| `rendertype_energy_swirl.json` | `FogColor` |
| `rendertype_eyes.json` | `FogColor` |
| `rendertype_lightning.json` | `FogColor` |
| `rendertype_entity_translucent_emissive.json` | `FogColor` + `FogShape` |

这 7 个 JSON 是**定义文件**（描述 program 的顶点/片元入口、`defines`、`samplers`、`uniforms` 表），旧包完全可能整份覆写它们来定制发光、信标光束或眼睛的渲染。

**为什么缺声明不会崩**：`FogColor` / `FogShape` 只出现在 `uniforms` 数组里，而 `shaders/include/fog.glsl` 在 36a 与 37a **字节完全相同**（852 B），该文件只有 `linear_fog`、`linear_fog_fade`、`fog_distance` 三个函数，**不含任何 `uniform` 声明**。也就是说这两个名字不是 include 里的全局符号，缺了不会让 GLSL 编译失败，只会让引擎不去上传这两项 ⇒ 雾色恒 0（黑）、雾形恒 0。

**判定：这是 B 类定义变更（原版内容在 `assets/minecraft/` 内的组织方式变了），属缺口；但因为不阻断加载，优先级为低。**

### 2.2 红线 12：slot_highlight 精灵是新增内容

24w37a 新增的两套槽位高亮精灵由纯代码侧消费：

- `AbstractContainerScreen`：`SLOT_HIGHLIGHT_BACK_SPRITE = ResourceLocation.withDefaultNamespace("container/slot_highlight_back")` 与 `..._front`（[补丁 :1039-1040](../../../refer/diff/37-38.patch#L1039-L1040)），绘制调用 `guiGraphics.blitSprite(RenderType::guiTextured, SLOT_HIGHLIGHT_BACK_SPRITE, this.hoveredSlot.x - 4, this.hoveredSlot.y - 4, 24, 24)`（[:1076](../../../refer/diff/37-38.patch#L1076)）与 `guiTexturedOverlay` 版的 front（[:1082](../../../refer/diff/37-38.patch#L1082)）。
- 收纳袋：`"container/bundle/slot_highlight_back"` / `..._front`（[:1199-1200](../../../refer/diff/37-38.patch#L1199-L1200)），同样 24×24 绘制（[:1212](../../../refer/diff/37-38.patch#L1212)、[:1218](../../../refer/diff/37-38.patch#L1218)）。

**判定：属红线 12 的「新版本新增内容」，不迁移、不合成。** 旧包在 37 之前不可能有 `textures/gui/sprites/container/slot_highlight_*`（该目录 24w36a 完全不存在）。反过来说，若某个旧包**恰好**自己画过同名 sprite（例如从模组包抄来的素材），37 起它会被突然消费 —— 这属于「新入口自动生效」，**pass-through 即正确**，不需要任何迁移动作。

### 2.3 原版自身修正：`models/equipment/{chainmail,netherite}.json`

| 文件 | 24w36a | 24w37a | 贴图实际存在性 |
| :--- | :--- | :--- | :--- |
| `chainmail.json` | `{"texture":"minecraft:chain"}` | `{"texture":"minecraft:chainmail"}` | `humanoid/chain.png` **不存在**；`humanoid/chainmail.png` 存在 |
| `netherite.json` | `{"texture":"minecraft:diamond"}` | `{"texture":"minecraft:netherite"}` | `humanoid/netherite.png` 存在 |

24w36a 的 `chainmail` 指向一个根本不存在的贴图（渲染即紫黑格），`netherite` 则借用钻石图层 —— 这是 **24w36a 自身的缺陷**，24w37a 修好。

**判定：零资源语义影响（对旧包而言）。** 旧包覆写 `models/equipment/chainmail.json` 时写的是自己的材质 id，与这两次修正无关；本项目在 37 节点把 `models/armor/chainmail_layer_{1,2}` 迁到 `entity/equipment/humanoid{,_leggings}/chainmail` 的目标命名，对 37 与 38 都是正确的。

### 2.4 几何补充：两个 torch 模板

| 文件 | 24w36a → 24w37a 变化 |
| :--- | :--- |
| `models/block/template_torch.json` | `+1 / −1`：已有的 `down` 面补上 `"cullface": "down"` |
| `models/block/template_redstone_torch.json` | `+6 / −5`：新增 `down` 面 `{ "uv": [ 7, 13, 9, 15 ], "texture": "#torch", "cullface": "down" }` |
| `template_torch_wall.json` / `template_redstone_torch_wall.json` / `redstone_torch_off.json` / `comparator_on.json` | **本文节范围内无变化**（37a → 38a 才动，见 [format-38-to-39](../format-38-to-39/README.md)） |

`cullface: down` 只在方块下方有相邻不透明方块时剔除该面，是渲染层优化；补 `down` 面则让仰视时不再穿视。两者都不改变 `textures` 槽位名与 UV 语义 ⇒ 旧包覆写模板仍然有效。

**判定：pass-through 即完整。**

### 2.5 零影响（其余改动文件 / 除上述之外的资产变更）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `MARGIN` 8 → 9，内边距 `±16` → `±18` | `gui/screens/inventory/tooltip/TooltipRenderUtil.java`（[:1249](../../../refer/diff/37-38.patch#L1249)、[:1251-1254](../../../refer/diff/37-38.patch#L1251-L1254)） | 纯像素布局常量，不涉及任何资源路径 |
| `ParticleDefinition` 增加 `Optional<List<ResourceLocation>> sprites` | `particle/ParticleEngine.java`（[:2124](../../../refer/diff/37-38.patch#L2124)），缺 sprite 时 `LOGGER.warn("Missing particle sprites: {}", ...)`（[:2143](../../../refer/diff/37-38.patch#L2143)） | 新增「一个粒子用多条 sprite」的能力；旧 `particles/*.json` 的 `textures` 数组语义不变 |
| 马甲渲染通道 `armorCutoutNoCull` → `entityCutoutNoCull` | `renderer/entity/layers/HorseArmorLayer.java`（[:3026-3027](../../../refer/diff/37-38.patch#L3026-L3027)） | 只影响雾/光照与半透明排序，**贴图路径不变** |
| 鞘翅判定改为按装备模型图层 | `renderer/entity/layers/CapeLayer.java`（[:2980](../../../refer/diff/37-38.patch#L2980) 新增 `hasLayer(ItemStack, LayerType)`，[:2994](../../../refer/diff/37-38.patch#L2994) 用 `LayerType.WINGS` 判定） | 消费者从「物品 id 是 ELYTRA」改为「装备模型声明了 WINGS 图层」，路径仍由 `models/equipment/elytra.json` 决定 |
| `HumanoidArmorLayer` 改用 `copyPropertiesTo` | 同上（[:3089](../../../refer/diff/37-38.patch#L3089) 保留 `HUMANOID` / `HUMANOID_LEGGINGS` 判定） | 姿态同步方式变化，图层选择逻辑不变 |
| 世界创建流程拆分出 3 个新类 | `gui/screens/worldselection/**` | 与资源包无关 |
| `main/{Main,GameConfig}` 的参数解析重排 | `client/main/**` | 其中 `new File(file, "assets/")` 只是局部变量重编号，不是资源路径 |
| 其余 `gui/**`、`renderer/**`、`resources/**` 的 40 余个文件 | 见 §1 分组表 | 接口收敛、事件时序与 blit 调用点迁移，无路径或 schema 变更 |

---

## 3. 子文档索引

本边界的变更量不足以拆分子文档：资源侧只有 1 类定义文件变更（7 个 core JSON 的 uniform 追加）与 1 类新增精灵，其余均为 Java 侧收敛。着色器的通用结构请参阅 [format-34-to-35/shader-uniforms-and-textures.md](../format-34-to-35/shader-uniforms-and-textures.md)。

| 子文档 | 覆盖内容 |
| :--- | :--- |
| — | 本边界无子文档 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 7 个 `shaders/core/*.json` 追加 `FogColor` / `FogShape` | 是（B 类定义变更） | **无**（`IntermediatePackUpgrades` 无 `case 38`） | **缺口（低危）** |
| `slot_highlight_*` 4 图新增 | 否（红线 12） | 无需实现 | **零影响 / pass-through 即完整** |
| `models/equipment/{chainmail,netherite}.json` 修正 | 否（原版修 bug） | 无需实现 | **零影响 / pass-through 即完整** |
| 两个 torch 模板补 `down` 面 / `cullface` | 否（几何补充） | 无需实现 | **零影响 / pass-through 即完整** |
| `TooltipRenderUtil` 边距、粒子多 sprite、马甲通道 | 否 | 无需实现 | **零影响 / pass-through 即完整** |

### 4.1 关于「缺口（低危）」的具体形态

[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60) 的 `apply` 以 `case 36`（[:113](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L113)）、`case 37`（[:118](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L118)）、`case 44`（[:121](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L121)）等节点逐格推进，`case 38` 不存在，因此 38 节点**不做任何动作** —— 旧包里的 `shaders/core/rendertype_eyes.json` 等 7 个文件原样带到目标版本。

如果要补齐，合理形态是：在 `case 38` 里对 `/shaders/core/` 下的这 7 个已知文件名做「uniform 表补声明」的定点改写 —— 读 JSON，若 `uniforms` 数组里缺 `FogColor` / `FogShape` 就按原版同款形态追加；对无法解析或结构不符的文件保留原样并 `warnAssets`。**不建议**做通用的 uniform 合并（会把作者刻意精简的表单改坏）。

需要说明的是：**此项即便不补，也不会产生「资源包加载失败」**，只是旧包自定义的这 7 个着色器在雾天观感与原版不一致。因此在优先级上应低于任何会导致贴图丢失或紫黑格的缺口。

### 4.2 为什么其余项不需要实现

- `slot_highlight` 是 37 之前不存在的新路径，旧包没有可迁移的源文件（红线 12）。
- `models/equipment` 的两处修正是原版在**自己**的 36a 数据里写错了 id，与本项目在 37 节点做的 `models/armor/*` → `entity/equipment/*` 搬运互不影响。
- 两个 torch 模板只是补面与补剔除标记，旧包的父链继承关系不变。

---

## 5. 观察项

1. **7 个 core JSON 的 uniform 追加没有被测试覆盖**：`src/test/java/top/syshub/viarp/convert/` 下最新的 Intermediate 测试类是 [IntermediateFormat37UpgradeTest](../../../src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java)，**没有任何 38 节点用例**。若后续补 `case 38`，应同时加一个「缺 `FogColor` 的 core JSON 被补全、已含 `FogColor` 的文件不被重复追加」的用例。
2. **`FogShape` 的类型是 `int` 而非 `float`**：填写 `values` 时必须给整数 `[0]`，误写成 `[0.0]` 会让整个 JSON 解析失败 —— 这是补迁移时最容易踩的坑。
3. **`rendertype_entity_translucent_emissive.json` 是 +3 / −1 而不是 +2**：新增两项的同时给 `FogEnd` 补了一个逗号，逐行 diff 时容易被误判为「改了 `FogEnd`」。
4. **`HorseArmorLayer` 的通道变化不影响路径，但会影响观感**：`armorCutoutNoCull` → `entityCutoutNoCull` 让马甲开始受雾与光照影响，旧包若依赖「马甲永远全亮」的效果会看到差异；这不是资源定义变更，无法也不应通过迁移处理。
5. **`slot_highlight` 在 24w39a 被重画过一次**（同 pack 39 内部，`container/slot_highlight_back.png` 96 B → 107 B），路径不变，详见 [format-38-to-39](../format-38-to-39/README.md) 的附录。
