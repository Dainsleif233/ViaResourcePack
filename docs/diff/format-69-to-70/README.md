# Format 69.0 → 70.0 源码级变更分析（1.21.10 → 25w41a）

> 依据 `refer/diff/69.0-70.0.patch`（17382 行、262 文件：245 个修改 + 13 个新增 + 4 个删除、830 hunk、+4841/−4196，全部位于 `net/minecraft/client/`）。
> 版本锚点：本补丁未改动 `ReportEnvironment.java`，也没有任何版本串；69.0 / 70.0 的格式号取自两份客户端快照的 `version.json`（格式映射见 [resource-pack-versions/README.md](../../research/resource-pack-versions/README.md)）。
> 快照：`build/stage/vrp70/c_1.21.10.jar`（sha1 `d3bdf582a7fa723ce199f3665588dcfe6bf9aca8`、30,592,168 B、`{resource 69.0, data 88.0}`、world 4556、`build_time` 2025-10-07T09:14:11Z）与同目录 `c_25w41a.jar`（sha1 `506f7c3162e0e19f4fd915268374379f35ea2591`、30,837,432 B、`{resource 70.0, data 89.0}`、world 4653、`build_time` 2025-10-09T13:38:14Z）。
> 资产比对：`assets/minecraft` 10157 → 10250 条目：新增 98 / 删除 5 / 变更 16（逐文件 sha1；脚本 `build/stage/vrp70/assetdiff.py`，报告 `assets-diff.json`）。

## 核心结论

1. **70.0 新增的 Schema 字段都是可选的**：`.mcmeta` 的 `texture.darkened_cutout_mipmap`（默认 `false`）与 `items/*.json` 的 `swap_animation_scale`（默认 `1.0`）。旧定义照常解析，属于红线 13 的「增」，不迁移。
2. **真正改动旧资源语义的只有三处**：天体纹理拆成 `celestials` 图集、GUI 效果背景由两张合并为一张 nine_slice（另加新的 ambient 图）、`LineWidth` 由 uniform 块成员改为顶点属性。
3. **项目已实现天体迁移，且与新版逐字节等价**：`sun`/`end_flash` 新旧逐字节相同；8 张 32×32 月相与旧 128×64 图按 `i%4`/`i/4` 切开后逐像素相同，顺序与 `MoonPhase` 枚举一致。
4. **效果背景已迁移**：`effect_background_large/small.png` 在 70.0 已无消费者；`small` 与新 `effect_background.png` 逐字节相同，`Gui70Upgrades` 把它复制到新路径并补 nine_slice 边车；`large` 没有等价目标，只告警保留。
5. **LineWidth 已迁移**：`LineWidth` 接口变化会让覆写旧 `dynamictransforms.glsl` 或旧 `rendertype_lines.vsh` 的包在加载时编译失败（`ShaderManager` 抛 `RuntimeException`）；`Shader70Upgrades` 删掉旧 include 的块成员，并给使用而未声明 `LineWidth` 的 lines vsh 补 `in float LineWidth;`。
6. **其余都是「增」或不迁移的视觉变化**：98 个新增条目（nautilus、spear、铜器、新图集、新 GUI 精灵、叶子 `darkened_cutout_mipmap` 边车）、`horse_zombie.png` 重绘、云着色器 alpha 0.8 → 1.0；按红线 12–13 不补齐、不迁移。
7. **语言文件无需迁移**：`en_us` 7583 → 7688 键（+105 / −0 / 改 0）。
8. **三处语义变化都已处置**：`ModernPackUpgrades` 的 70.0 分支依次调用 `AliasFiles`、`CelestialMoonUpgrade`、`Gui70Upgrades`、`Shader70Upgrades`；测试见 `ModernFormat70UpgradeTest`（13 用例），台账见 `docs/research/migration-gaps.md` 的 70 行。

## 1. 版本跃迁与文件分组

70.0 首发于 25w41a（2025-10-09）；69.0 的最后发行版是 1.21.10，本补丁即从 1.21.10 到 25w41a。70.1 对应 25w42a，不在本补丁范围。

262 个文件：245 个修改 + 13 个新增 + 4 个删除。以下路径省略公共前缀 `net/minecraft/client/`：

| 分组 | 数量 | 覆盖 |
|---|---|---|
| 渲染器 | 134 | `renderer/**`：管线与 RenderType、纹理/图集、方块与物品模型、实体渲染器与图层、UI 渲染、着色器管理、调试 gizmo |
| GUI | 69 | `gui/**`：屏幕与控件、字体、HUD、图形选项控件（`GraphicsPreset`、`ResettableOptionWidget`） |
| 模型 | 17 | `model/**`：`HumanoidModel`、`NautilusModel`、`NautilusArmorModel`、`NautilusSaddleModel`、`SpearAnimations`、`AnimationUtils`、`LayerDefinitions` 等 |
| 资源与图集 | 8 | `resources/**`、`AtlasManager`、`SpriteContents`、`SpriteResourceLoader`、`TextureAtlas`、`MipmapGenerator` |
| 数据生成 | 6 | `data/**`：`AtlasProvider`、`EquipmentAssetProvider`、`models/**` |
| 输入 | 6 | `input/**`：`KeyboardHandler`、`MouseHandler`、`KeyMapping` 等 |
| 多人 | 5 | `multiplayer/**`：`ClientPacketListener` 等 |
| 粒子 | 3 | `FireworkParticles`、`ItemPickupParticleGroup`、`SingleQuadParticle` |
| 根 | 9 | `Camera`、`GraphicsPreset`、`GraphicsStatus`（删除）、`KeyMapping`、`KeyboardHandler`、`Minecraft`、`MouseHandler`、`OptionInstance`、`Options` |
| 其他 | 5 | `animation/definitions/NautilusAnimation`、`player/LocalPlayer`、`quickplay/QuickPlay`、`server/IntegratedServer`、`sounds/SoundEngine` |
| **合计** | **262** | |

### 1.1 快照与资产差分

`assets/minecraft` 10157 → 10250（新增 98 / 删除 5 / 变更 16）：

- **新增 98**：`atlases/celestials.json` 1、`items` 14（nautilus 护甲与 spear 等）、`models/item` 22、`shaders/core/debug_point.vsh` 1、`textures/block` 边车 13（12 种树叶 + `mangrove_roots_side/top`）、`textures/entity/equipment` 6、`textures/entity/nautilus` 3、`textures/environment/celestial` 10（sun、end_flash、8 张月相）、`textures/gui/sprites/container/inventory` 4（两张 PNG + 两个 `.mcmeta`）、`container/slot` 2、`textures/item` 21、`textures/mob_effect` 1。
- **删除 5**：`textures/environment/{sun,end_flash,moon_phases}.png`、`textures/gui/sprites/container/inventory/effect_background_{large,small}.png`。
- **变更 16**：`equipment/{copper,diamond,gold,iron,netherite,saddle}.json` 6、`lang/{en_us,deprecated}.json` 2、`shaders/core/{gui.vsh,gui.fsh,position_tex_color.vsh,position_tex_color.fsh,rendertype_clouds.vsh,rendertype_lines.vsh}` 6、`shaders/include/dynamictransforms.glsl` 1、`textures/entity/horse/horse_zombie.png` 1。
- **语言**：`en_us` 7583 → 7688 键（+105 / −0 / 改 0）；`deprecated.json` 的 `removed` 300 → 332、`renamed` 47 → 49。

## 2. 变更分类与红线 12–14 判定

### 2.1 天体纹理 → celestials 图集：C 类拆分，已迁移

- 69.0：`SkyRenderer` 按固定路径读 `textures/environment/sun.png`、`moon_phases.png`、`end_flash.png`。
- 70.0：改为 `AtlasIds.CELESTIALS` 图集，新增 `atlases/celestials.json`（`directory` 源，扫描 `environment/celestial`）。
- 证据：旧三路径在 25w41a 常量池 0 命中；`sun` 32×32、`end_flash` 64×64 新旧逐字节相同；`moon_phases.png` 128×64 按 `i%4`/`i/4` 切成 8 块 32×32，与 8 张新精灵逐字节相同，顺序 full_moon、waning_gibbous、third_quarter、waning_crescent、new_moon、waxing_crescent、first_quarter、waxing_gibbous（`b8d5db91c` 的 `MoonPhase` 枚举 index 0..7 与此一致）。
- 判定：旧图是作者可合法覆写的既有素材，新版改变了它的组织形式（整图 → 图集精灵）⇒ 红线 12 要求完整迁移。项目已实现：`AliasFiles.texture` 复制 sun/end_flash，`CelestialMoonUpgrade` 拆分月相（见子文档）。

### 2.2 GUI 效果背景：旧图无消费者，已迁移

- 69.0：`container/inventory/effect_background_large.png`（120×32）与 `effect_background_small.png`（32×32）两张图。
- 70.0：两张都删除，改为单张 `effect_background.png`（32×32，nine_slice 32×32 border 4）与新的 `effect_background_ambient.png`（32×32，同 scaling）。
- 证据：新 `effect_background.png` 与旧 `small` 逐字节相同；旧两张图在 25w41a 常量池 0 命中；新 ambient 与两张旧图都不同。
- 判定：旧 `large` 没有等价目标（新版只有一张可缩放的 nine_slice），旧 `small` 与新图完全相同。旧图不再被消费 ⇒ 按红线 13 应「无消费者即删」；可迁移的部分是把作者覆写的 `small` 落到新路径并补 nine_slice 边车。项目已在 70 节点处置（`Gui70Upgrades`）：作者覆写的 `small` 落到 `effect_background.png` 并补 nine_slice 边车，`large` 只告警保留；`ClassicGuiSheets` 只在 classic 期拆分 GUI 图集时生成这两张旧图，没有后续迁移。

### 2.3 LineWidth：uniform 块成员 → 顶点属性：A 类接口变化，已迁移

- 69.0：`include/dynamictransforms.glsl` 的 `DynamicTransforms` 块最后是 `float LineWidth;`，`rendertype_lines.vsh` 通过 include 使用它；Java 侧 `DynamicTransforms.Transform` 记录含 `lineWidth` 字段并写入 UBO。
- 70.0：include 删除该成员；`rendertype_lines.vsh` 自己声明 `in float LineWidth;`；新增 `debug_point.vsh` 同样使用顶点属性；Java 侧删除 `Transform.lineWidth`，改用 `DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH`（线）与 `POSITION_COLOR_LINE_WIDTH`（点）并新增 `setLineWidth`。
- 硬崩路径（`ShaderManager` 会预编译所有静态管线，失败即 `throw new RuntimeException("Failed to load required shader programs:...")`，`b8d5db91c` 源码 :190）：
  1. 包覆写旧 `rendertype_lines.vsh`（用 include 的 `LineWidth`）+ 新版 include（无声明）→ 未声明标识符 → 编译失败；
  2. 包覆写旧 `dynamictransforms.glsl`（块内有 `float LineWidth;`）+ 新版 `rendertype_lines.vsh`（`in float LineWidth;`）→ 重复声明 → 编译失败。
- 启动期着色器（`gui.vsh/fsh`、`position_tex_color.vsh/fsh`）各自内联 UBO 拷贝，旧覆写多一个未使用成员，不影响编译与结果。
- 判定：这是旧包既有覆写在新版无法编译的接口变化，项目已用 `Shader70Upgrades` 处置：旧 include 删块成员、旧 lines vsh 补顶点属性，两者同时存在时按顺序处理。

### 2.4 新增内容与可选字段：增，不处理

- `darkened_cutout_mipmap`：13 个叶子/树根边车写入 `{"texture":{"darkened_cutout_mipmap":true}}`；`TextureMetadataSection` 新增 `Codec.BOOL.optionalFieldOf(..., false)`；`SpriteResourceLoader` 读取后传给 `SpriteContents`。旧包边车缺该字段 → 默认 false，不迁移；作者只覆写贴图、不覆写边车时，原版新边车自动生效。
- `swap_animation_scale`：`ClientItem.Properties` 新增 `Codec.FLOAT.optionalFieldOf(..., 1.0F)`；旧 `items` 定义缺省 1.0，不迁移。
- `equipment/*.json`：只新增层（copper/diamond/gold/iron/netherite 的 `nautilus_body`，`saddle` 的 `nautilus_saddle`/`mule_saddle`），旧定义不变。
- 其余新增：nautilus/spear 的物品、模型、贴图与装备层，`breath_of_the_nautilus` 效果图标，`container/slot` 精灵，`atlases/celestials.json`（原版注册的新图集），`debug_point.vsh`。按红线 12 不补齐。

### 2.5 其余内部重构：零资源包语义

- `FaceBakery` / `BlockElementRotation`：rescale 折进旋转矩阵；对轴对齐旋转与旧实现等价，模型 JSON schema 不变。
- `MipmapGenerator`、`TextureSetup`/`GpuSampler`、`TextureAtlas`（sampler 改为 `getClampToEdge(NEAREST)`）、`FontTexture`、`AtlasManager`、`SpriteContents`、`ReloadableTexture`：内部 GPU/图集实现，输入仍是 PNG + 边车。
- `Variant` 改用 `OctahedralGroup.fromXYAngles`；`Options`/`GraphicsPreset` 重构并删除 `GraphicsStatus`；命中框调试改为 gizmo（新增 `DrawableGizmoPrimitives` 等）；`HumanoidModel`/`AnimationUtils`/`LayerDefinitions` 等为新实体与装备层扩展。
- `ClientItem`/`ItemModelResolver`：只新增属性字段，`items/*.json` 的既有 schema 不变。

### 2.6 视觉变化：B 类，不迁移

- `horse_zombie.png` 64×64 重绘（2213 个像素不同）。
- `rendertype_clouds.vsh` 各面 alpha 0.8 → 1.0：云略不透明；作者覆写旧版云顶点着色器会保留旧值，属视觉差异，不阻断加载。

## 3. 子文档索引

| 子文档 | 内容 |
|---|---|
| [celestial-and-gui-sprites.md](celestial-and-gui-sprites.md) | 天体拆分与图集、GUI 效果背景合并、边车与迁移方案 |
| [shader-and-render-refactors.md](shader-and-render-refactors.md) | `LineWidth` 接口变化、云 alpha、其余着色器与渲染重构 |

## 4. 迁移实现对比与完善方案

| 变更项 | 70.0 原版行为 | 项目实现 | 判定 |
|---|---|---|---|
| 天体 sun/end_flash 路径 | 旧路径删除，改读 celestials 图集 | `AliasFiles.texture` 复制到 `environment/celestial/` | 已实现（来源保留） |
| 月相整图 → 8 张精灵 | `moon_phases.png` 删除 | `CelestialMoonUpgrade` 拆 8 张 | 已实现（逐像素一致） |
| celestials 图集 | 新增 `directory` 源 | 无需处理（原版注册） | 正确 |
| `effect_background_large/small` | 两张删除，合并为 nine_slice + ambient | `Gui70Upgrades`：`small` 复制 + 边车，`large` 告警 | 已实现 |
| `LineWidth` uniform → 顶点属性 | include 删成员、lines 加属性 | `Shader70Upgrades`：删块成员、补属性 | 已实现 |
| `darkened_cutout_mipmap` | 可选新字段，默认 false | 无 | 正确（增，不迁移） |
| `swap_animation_scale` | 可选新字段，默认 1.0 | 无 | 正确（增，不迁移） |
| `equipment/*` 新层 | 增 | 无 | 正确（增，不迁移） |
| 新物品/实体/贴图/图集 | 增 | 无 | 正确（红线 12） |
| `horse_zombie` 重绘、云 alpha | 视觉变化 | 无 | 正确（B 类） |
| 语言 +105 键 | 增 | 无 | 正确 |

### 4.1 已实现：天体迁移

- `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:70-77` 的 70.0 分支：
  `AliasFiles aliases = new AliasFiles(workspace); aliases.texture("environment/sun", "environment/celestial/sun"); aliases.texture("environment/end_flash", "environment/celestial/end_flash"); CelestialMoonUpgrade.apply(workspace); Gui70Upgrades.apply(workspace); Shader70Upgrades.apply(workspace);`
- `AliasFiles`（同文件 :562 的私有嵌套类）只复制、保留来源（注释：保留来源供不受管理的 shader/CIT 等引用使用；PNG 与侧车作为一个冲突单元），目标被占用时告警不改。
- `CelestialMoonUpgrade`：源 `assets/minecraft/textures/environment/moon_phases.png`；边车含 `animation` 时只警告不切，否则照常拆分（成功时静默，红线 15），并把去掉 `animation` 后的边车内容写到每张相位图旁；`UpgradePng.scaledSheet(128,64)`；8 张写 `environment/celestial/moon/<phase>.png`，目标图或边车已存在则跳过；不删源图。
- 结论：与 §2.1 的逐字节证据一致，天体迁移完整。

### 4.2 已实现：GUI 效果背景

- [Gui70Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/modern/Gui70Upgrades.java) 在 70.0 分支中处理原版命名空间的 `container/inventory/`：
  1. 作者覆写 `effect_background_small.png` 且新 `effect_background.png` 不存在 → 复制 PNG 到新路径（两者逐字节相同）；缺少边车且尺寸为 32×32 时写入 `{"gui":{"scaling":{"type":"nine_slice","width":32,"height":32,"border":4}}}`，并告警；尺寸不是 32×32 时只复制图片并告警。
  2. 新 `effect_background.png` 已存在 → 不覆盖，只告警（作者已提前适配）。
  3. 作者覆写 `effect_background_large.png` → 无等价目标，告警并保留（贴图不删口径），说明宽布局现在由 nine_slice 拉伸单图。
  4. 旧 `small` 的 `.mcmeta` 不复制，只告警：旧边车是纹理元数据（animation/blur/clamp），新边车是 GUI scaling，语义不同。
- 测试：`ModernFormat70UpgradeTest` 的 5 个效果背景用例。

### 4.3 已实现：LineWidth

- [Shader70Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader70Upgrades.java)：
  1. `assets/minecraft/shaders/include/dynamictransforms.glsl` 的 `DynamicTransforms` 块内含 `float LineWidth;` → 删除该行，保留其余成员，告警。
  2. `assets/minecraft/shaders/core/rendertype_lines.vsh` 引用 `LineWidth` 且既无 `in float LineWidth;` 也无任何 `float LineWidth;` 声明 → 在 `void main` 前插入 `in float LineWidth;`，告警。
  3. 已在自有块内声明 → 不插入，告警「引擎不再设置，线宽恒 0」。
  4. 注释里的 `LineWidth` 不算引用；自定义命名空间不读不改。
- 只处理原版命名空间：核心程序与 include 只从 `assets/minecraft` 解析。
- 测试：`ModernFormat70UpgradeTest` 的 8 个着色器用例。

### 4.4 完善方案汇总

| 缺口 | 方案 | 状态 |
|---|---|---|
| ① 效果背景 | `small` → `effect_background` + nine_slice 边车；`large` 告警 | 已实现（`Gui70Upgrades`） |
| ② LineWidth | include 删成员；lines vsh 补属性 | 已实现（`Shader70Upgrades`） |

## 5. 观察项

1. `CelestialMoonUpgrade` 保留 `moon_phases.png`，与 `AliasFiles` 保留来源一致，符合「贴图不删」的既有口径。
2. 快照取自 1.21.10（69.0 最后发行版）与 25w41a；未单独比对 25w37a 起点。
3. 70.1（25w42a）不在本补丁范围。
4. 月相带 `.mcmeta` 时：含 `animation` 仍拒绝拆分（只警告）；非动画边车已照常拆分，`texture` 等设置写到各相位图旁（见 §4.1）。
5. 新 `effect_background` 的 nine_slice 边车是原版文件；`Gui70Upgrades` 写入的常量与 25w41a 原版逐字段一致（`Metadata45Upgrades` 只修旧边车的字段，不改写 scaling）。
