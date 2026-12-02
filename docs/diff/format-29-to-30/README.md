# Format 29 → 30 源码级变更分析（24w11a → 24w12a）

本文档基于反混淆源码补丁 [refer/diff/29-30.patch](../../../refer/diff/29-30.patch)（**14 个客户端类文件**：13 个修改 + 1 个新增，共 **654 行** diff、**35** 个 hunk，全部位于 `net/minecraft/client/**`），结合本地 `1.20.3` / `1.20.5` 客户端 JAR 资产、逐像素切图验证与 Mojang 官方 Slicer 仓库，梳理资源包格式从 **Format 29**（`24w11a`）跃迁至 **Format 30**（`24w12a` 起）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `24w11a` → `24w12a` 为锚点确认（[补丁 :545-546](../../../refer/diff/29-30.patch#L545-L546)）。本边界只跨 `24w12a` 一个快照，格式链上 29 → 30 相邻、无跳号。*

**核心结论**

1. **地图装饰图标由单张大图拆为独立图集（本 patch 唯一资源包语义变化，C 类可机械迁移）**：`MapRenderer` 删除了 `MAP_ICONS_LOCATION = textures/map/map_icons.png` 与配套 `RenderType MAP_ICONS`（[补丁 :354-355](../../../refer/diff/29-30.patch#L354-L355)），改由新增的 [MapDecorationTextureManager](../../../refer/diff/29-30.patch#L634-L654)（`TextureAtlasHolder` 子类，图集 `textures/atlas/map_decorations.png`、id `map_decorations`）按 `MapDecoration.getSpriteLocation()` 取 `TextureAtlasSprite`；顶点 UV 从原来的 `(b % 16) / 16` 列算式改为 `sprite.getU0()/getV0()/getU1()/getV1()`（[补丁 :369-395](../../../refer/diff/29-30.patch#L369-L395)）。旧 `textures/map/map_icons.png` 自 `24w12a` 起**没有任何消费方**。详见 [map-decorations-atlas.md](map-decorations-atlas.md)。
2. **HUD 绘制改为显式混合（资源包可见的呈现变化，无文件路径变化）**：`Gui` 为跳跃条、经验条、生命/护甲/食物/氧气图标统一加上 `RenderSystem.enableBlend()` / `disableBlend()` 包裹（[补丁 :75-97](../../../refer/diff/29-30.patch#L75-L97)、[:190-260](../../../refer/diff/29-30.patch#L190-L260)、[:267-308](../../../refer/diff/29-30.patch#L267-L308)），`BossHealthOverlay.drawBar` 把 `enableBlend` 提到条件外（[补丁 :399-416](../../../refer/diff/29-30.patch#L399-L416)）。这些 sprite 里原本被当作不透明绘制的半透明像素从此真正参与 alpha 混合——**同一张贴图会呈现不同效果**，但路径、尺寸、九宫格元数据全部未变，不需要也不应该改文件。详见 [hud-blending-and-java-refactors.md](hud-blending-and-java-refactors.md)。
3. **GUI 交互与布局修正（零资源包影响）**：`ChatComponent.getMessageLineIndexAt` 去掉多余的 `!options.hideGui` 判断（[补丁 :421-428](../../../refer/diff/29-30.patch#L421-L428)）；`TransferableSelectionList` 在滚动条可见时把不兼容高亮区右移收窄 7px（[补丁 :433-441](../../../refer/diff/29-30.patch#L433-L441)）；`ExperimentsScreen` 把 `selectWorld.experiments.info` 常量化（[补丁 :495](../../../refer/diff/29-30.patch#L495)）并补 `getNarrationMessage`（[补丁 :520-521](../../../refer/diff/29-30.patch#L520-L521)）；`Gui` 把血条/食物/护甲/氧气绘制抽成独立方法（随机抖动、行数、位置算法逐值等价搬移）。
4. **纯 Java 重构（零资源包影响）**：`ItemProperties.getProperty` 参数由 `Item` 改为 `ItemStack`（内部仍取 `itemStack.getItem()`，[补丁 :611-633](../../../refer/diff/29-30.patch#L611-L633)），`ItemOverrides` 相应改调用；`CatRenderer` 的 `cat.getResourceLocation()` → `cat.getTextureId()`（[补丁 :595-596](../../../refer/diff/29-30.patch#L595-L596)）、`FrogRenderer` 的 `frog.getVariant().texture()` → `frog.getVariant().value().texture()`（[补丁 :607-608](../../../refer/diff/29-30.patch#L607-L608)）——两者都是 Holder 包装/方法改名，**纹理路径原地不动**（已用两个 JAR 的 `textures/entity/{cat,frog}/` 条目清单比对，各 16 条、完全一致）。
5. **迁移实现对比**：格式节点 `30` 已收录进 [PackFormatHistory.FORMATS](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L21)，[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L95-L97) 的 `case 30` → [splitMapIcons](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L150-L164) 已实现 34 张精灵的切图，坐标表与 Mojang Slicer 1.20.5 逐条一致，切图结果经 1.20.3 → 1.20.5 JAR 逐像素验证 **34/34 完全一致**。**但存在 2 处实质缺口**：旧 `map_icons.png` 迁移成功后从不删除（违反「无法消费即删」口径），以及源图带 `.mcmeta` 时整包切图被放弃且旧图也不删——后者会让作者的地图图标彻底消失（既没切出新图，旧图又已无消费方）。

---

## 1. 版本与格式跃迁事实（14 个文件分组全览）

按职责将 [refer/diff/29-30.patch](../../../refer/diff/29-30.patch) 的 **14** 个文件划分为互斥的 **4 组**（`4 + 2 + 3 + 5 = 14`）：

- **地图装饰图集拆分**（4 文件：`1` 新增 + `3` 修改）
  - `MapDecorationTextureManager`（增，`TextureAtlasHolder` → `textures/atlas/map_decorations.png` + `map_decorations`）、`MapRenderer`（删 `MAP_ICONS_LOCATION` / `RenderType MAP_ICONS`，改读 sprite UV）、`GameRenderer`（`new MapRenderer(textureManager, minecraft.getMapDecorationTextures())`，[补丁 :557-558](../../../refer/diff/29-30.patch#L557-L558)）、`Minecraft`（注册/关闭 `MapDecorationTextureManager` 监听器并暴露 getter，[补丁 :36-37](../../../refer/diff/29-30.patch#L36-L37)）。
- **HUD 混合与绘制拆分**（2 文件）
  - `Gui`（8 hunk：跳跃条/经验条/生命/护甲/食物/氧气/载具血量全部加混合包裹，并抽出 `renderArmor` / `renderFood`）、`BossHealthOverlay`（`enableBlend` 提到 overlay 判断之外）。
- **GUI 交互杂项**（3 文件）
  - `ChatComponent`、`TransferableSelectionList`、`ExperimentsScreen`。
- **纯 Java 重构与版本锚点**（5 文件）
  - `ItemProperties`、`ItemOverrides`、`CatRenderer`、`FrogRenderer`、`ReportEnvironment`。

### 1.1 图集来源：为什么切图后不需要写 atlases/map_decorations.json

`MapDecorationTextureManager` 的构造把图集**纹理**与**定义 id** 分开传入：

~~~java
super(textureManager,
      new ResourceLocation("textures/atlas/map_decorations.png"),
      new ResourceLocation("map_decorations"));
~~~

定义 `map_decorations` 由原版 jar 自带的 `assets/minecraft/atlases/map_decorations.json` 提供（`1.20.5` 实测内容）：

~~~json
{
    "sources": [
        { "type": "directory", "source": "map/decorations", "prefix": "" }
    ]
}
~~~

即**目录源扫描 `textures/map/decorations/`**，精灵 id 为 `minecraft:<文件名>`。因此旧包只需要在该目录下生成 `<name>.png`，就会被原版图集自动吸进去，无需（也不应）覆写图集定义。`26.4` 源码仍在用同一机制：`AtlasProvider.java` 的 `noPrefixMapper("map/decorations")`、`AtlasManager.java` 的 `KNOWN_ATLASES` 与 `Sheets.java` 的 `MAP_DECORATIONS_SHEET`。

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类可机械迁移的 1 对 34 拆分（1.20.3 / 1.20.5 JAR 逐像素实证）

| 项目 | 格式 29 及之前 | 格式 30 起 | 实证 |
| :--- | :--- | :--- | :--- |
| 纹理入口 | `textures/map/map_icons.png`（128×128，856 B，无 `.mcmeta`） | `textures/map/decorations/<name>.png`（34 张，各 8×8） | 1.20.3 JAR 只有前者；1.20.5 JAR 只有后者，`map_icons.png` 已不存在 |
| 定位方式 | `MapRenderer` 用 `byte b = decoration.getImage()` 算 `(b%16)/16` 列 UV | `TextureAtlasSprite` 的 `getU0/V0/U1/V1` | [补丁 :373-395](../../../refer/diff/29-30.patch#L373-L395) |
| 精灵命名 | 无（顺序索引） | `MapDecorationType.assetId()`，如 `mansion → woodland_mansion`、`village_desert → desert_village` | `26.4` 的 `MapDecorationTypes` 注册表逐条可查 |
| 坐标算法 | 16 列网格、每格 8×8 | 同左（切图即坐标表） | 项目 [splitMapIcons](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L150-L164) 与 Slicer `1.20.5 Main.java:16-64` 逐条相同 |

**逐像素验证**：以 1.20.3 的 `map_icons.png` 按 `span = 8`、`x = i%16*8`、`y = i/16*8` 裁切 34 格，与 1.20.5 `textures/map/decorations/*.png` 全量比对——**34/34 完全一致（0 像素差）**，确认坐标表与顺序无误。

**判定：可安全自动切图**。源图未被同包精灵名占用时非覆盖派生，符合红线 12「旧包既有内容按新版定义方式重组必须完整迁移」。

### 2.2 B 类「同一贴图不同呈现」：HUD 混合状态变更，不迁移

`Gui` 与 `BossHealthOverlay` 的改动把原本隐式依赖的混合状态改为显式开关。对资源包作者的实际影响是：**旧包里带半透明像素的血条/食物/护甲/氧气/经验条贴图，在格式 30 起会以真正的 alpha 混合绘制**（此前这些路径在不透明状态下绘制，半透明像素被当作不透明色处理）。

这条不构成可迁移项：路径、尺寸、九宫格元数据全未变，`+0` 个新文件；作者若想维持旧观感只能重画贴图，而「重画」不在自动化职责内（红线 12 只覆盖定义方式变更，不覆盖观感偏好）。故**不做任何文件操作**，仅在文档留痕。

### 2.3 A 类纯新增：第 35 张 trial_chambers.png

1.20.5 的 `textures/map/decorations/` 有 **35** 张，比旧大图的 34 格多出一张 `trial_chambers.png`（`24w12a` 同期为试炼密室新增的地图装饰）。旧 `map_icons.png` 的第 34 格（`i=34`，第二行第二格）实测**完全透明（0 个非透明像素）**，且 `trial_chambers.png` 有 45 个非透明像素——**旧图里根本不存在这张图案，无法派生**。

**判定：不补齐**（红线 12）。`splitMapIcons` 的 34 项名单是正确边界；目标版本缺这张时由原版默认资源兜底。

### 2.4 零资源包影响的引擎重构

| 文件 | 变化 | 对资源包 |
| :--- | :--- | :--- |
| `ItemProperties` / `ItemOverrides` | `getProperty(Item, ...)` → `getProperty(ItemStack, ...)`，内部仍 `itemStack.getItem()`，`custom_model_data` 等谓词键与取值语义不变 | 无 |
| `CatRenderer` / `FrogRenderer` | `getResourceLocation()` → `getTextureId()`；`getVariant().texture()` → `getVariant().value().texture()` | 无（两 JAR 的 `textures/entity/{cat,frog}/` 各 16 条完全一致） |
| `ChatComponent` | 去掉 `!options.hideGui` 判断 | 无 |
| `TransferableSelectionList` | 滚动条可见时高亮区右边界收窄 7px | 无（纯几何） |
| `ExperimentsScreen` | `INFO` 常量化、`repositionElements` 移位、补 `getNarrationMessage` | 无（语言键 `selectWorld.experiments.info` 未变） |
| `Minecraft` | `MapDecorationTextureManager` 注册顺序调整 + `close()` + getter | 无 |

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁文件 |
| :--- | :--- | :--- |
| [map-decorations-atlas.md](map-decorations-atlas.md) | 1 对 34 切图的全链路取证：`MapRenderer` UV 改写、`MapDecorationTextureManager`、图集定义与目录源、Slicer 对照表、两版 JAR 逐像素验证、`trial_chambers` 不可派生证明、`26.4` 消费链与旧路径的死透确认 | MapRenderer、MapDecorationTextureManager、GameRenderer、Minecraft |
| [hud-blending-and-java-refactors.md](hud-blending-and-java-refactors.md) | HUD 7 类图标的混合包裹与 `renderArmor` / `renderFood` 抽方法的逐值等价核对、`BossHealthOverlay`、`ChatComponent`、`TransferableSelectionList`、`ExperimentsScreen`，以及 `ItemProperties` / `ItemOverrides` / `Cat` / `Frog` 的纯 Java 重构 | Gui、BossHealthOverlay、ChatComponent、TransferableSelectionList、ExperimentsScreen、ItemProperties、ItemOverrides、CatRenderer、FrogRenderer |

---

## 4. 迁移实现对比与缺口清单

| 差异项 | 格式 29 (`24w11a`) | 格式 30 (`24w12a`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `29` | 节点 `30` | [PackFormatHistory.FORMATS](../../../src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L21) 已含 `30`；[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L95-L97) 已有 `case 30` | **已实现** |
| **map_icons.png → 34 张 map/decorations/*.png** | 单张 128×128 大图 + 16 列 UV | 34 张 8×8 独立精灵 + `map_decorations` 图集 | [splitMapIcons](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L150-L164) 经 [GuiAtlasUpgrade.writeSprites](../../../src/main/java/top/syshub/viarp/convert/classic/GuiAtlasUpgrade.java#L119-L164) 非覆盖切图；坐标表与 Slicer 一致、逐像素 34/34 验证 | **已实现**（切图正确） |
| **旧 map_icons.png 的处置** | 唯一消费方 | 无任何消费方（`26.4` 全树 `map_icons` 零命中） | `splitMapIcons` 迁移后**从不调用 `deleteFile`**，旧 PNG 与 `.mcmeta` 原样留在包里 | **缺口①**：违反「无法消费即删」口径，与 classic 侧 [deleteMigratedGuiSheets](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java#L500-L511) 的既有做法不一致 |
| **源图带 .mcmeta** | 允许（动画/滤波边车） | 34 张精灵各自独立 | [writeSprites](../../../src/main/java/top/syshub/viarp/convert/classic/GuiAtlasUpgrade.java#L135-L138) 遇源 `.mcmeta` 直接返回 `false`，只打发一条「retaining legacy PNG and sidecar」警告，**一张精灵都不切**，旧图同样不删 | **缺口②**：此时作者的地图图标彻底消失——既没有新精灵，旧大图也已无消费方；警告文案还声称「保留旧 PNG」，与「目标版本已不读它」矛盾 |
| **图集定义 atlases/map_decorations.json** | 不存在 | 原版自带目录源 | 不需要写（见 §1.1） | **完整** |
| **trial_chambers 等新增装饰** | 不存在（旧图该格全透明） | 35 张中的第 35 张 | 不在 34 项名单内 | **完整（遵从红线 12）**：不可派生，不补齐 |
| **HUD 混合包裹 / renderArmor、renderFood 抽方法 / BossHealthOverlay** | 隐式不透明绘制 | 显式 `enableBlend` | 无处理 | **完整（无需迁移）**：路径与元数据未变，见 §2.2 |
| **ItemProperties / ItemOverrides / CatRenderer / FrogRenderer / ChatComponent / TransferableSelectionList / ExperimentsScreen** | — | 方法签名与 GUI 几何修正 | 无处理 | **完整（无需迁移）** |
| **单元测试** | — | — | `src/test/java/top/syshub/viarp/convert/` 下**无任何** `map_icons` / `decorations` 覆盖 | **缺口③**：切图规则（含坐标、非覆盖、`.mcmeta` 分支）无回归保护 |

### 4.1 缺口①：旧图不删

`splitMapIcons` 的返回值被丢弃，`writeSprites` 的契约写明「`true` = 全部产出精灵已保证存在，调用方可以删除源图」（[GuiAtlasUpgrade.java:119](../../../src/main/java/top/syshub/viarp/convert/classic/GuiAtlasUpgrade.java#L119)），classic 侧正是据此在 `case 16` 调 `deleteMigratedGuiSheets`。`case 30` 没接这条约定，于是切图成功后旧大图仍留在工作副本里。

**影响**：`textures/map/map_icons.png` 自 `24w12a` 起已无任何读取点（`26.4` 全树 grep `map_icons` 零命中，`1.20.5` JAR 里该文件本身都已不存在），留下它不会立刻坏画面，但违反项目既定的死文件口径，也会让后续排查误以为该路径仍有效。

### 4.2 缺口②：源图带 .mcmeta 时双重丢失

`GuiAtlasUpgrade.writeSprites` 在发现 `map_icons.png.mcmeta` 存在时直接 `return false`（[:135-138](../../../src/main/java/top/syshub/viarp/convert/classic/GuiAtlasUpgrade.java#L135-L138)），理由是「图集级边车语义无法无损映射到 34 张独立精灵」——这个**拒绝**本身是对的（动画帧或 `clamp`/`blur` 无法逐精灵表达），但后果与文案都需要修正：

- 34 张精灵一张都不会生成；
- 旧 `map_icons.png` 在格式 30+ 不再被读取；
- 结果是作者自定义的地图图标**完全失效**，且没有任何可用的替代路径；
- 警告文案「retaining legacy PNG and sidecar」暗示旧文件仍在服役，与事实相反。

合理处置：切图成功才删源图；`.mcmeta` 阻断时**保留**源图与边车（此时它是唯一可能被第三方模组或作者模型按路径引用的东西），但把文案改成明确说明「目标版本不再读取该路径，精灵未生成，需作者手工拆分」——即「保留」是保留给人看，不是保留给引擎用。

### 4.3 缺口③：无单元测试

`IntermediateFormat29UpgradeTest` 只覆盖 29；30 的切图、非覆盖、`.mcmeta` 三个分支均无测试。切图涉及像素坐标表与 `UpgradePng.scaledSheet` 的倍数缩放约定（`width % 128 == 0 && height == width / 128 * 128`，见 [UpgradePng.java:39-41](../../../src/main/java/top/syshub/viarp/convert/UpgradePng.java#L39-L41)），高清图（256×256、512×512）的 `scale` 分支尤其值得固定下来。

---

## 5. 观察项（不构成本边界迁移项）

1. **`map_background.png` 未受影响**：1.20.3 与 1.20.5 的 `textures/map/` 都只有 `map_background.png` 与 `map_background_checkerboard.png`，本 patch 未触及。
2. **`26.4` 的 `MapDecorationType` 已扩到 40 项**（`trial_chambers`、`abandoned_camp`、`ancient_city`、`desert_pyramid`、`mineshaft`、`warm_ocean_ruins`），全部为格式 30 之后的新增内容，不属于本边界，也不应由 30 节点补齐。
3. **`ocean_ruin_warm` 的 asset id 是 `warm_ocean_ruins`**（注册名与文件名不一致），这类映射只能由原版注册表决定；切图只负责把旧大图的 34 格按旧字节序摆到正确位置，不参与新 id 命名。
4. **补丁统计**：654 行 / 35 hunk / 14 文件；最大文件是 `Gui.java`（8 hunk）与 `Minecraft.java`（5 hunk），全部为注册顺序与绘制拆分。
