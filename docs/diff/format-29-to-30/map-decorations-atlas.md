# 地图装饰图标：从单张大图到 map_decorations 图集

本文件是 [README.md](README.md) §2.1 的展开取证，覆盖格式 29（24w11a）→ 格式 30（24w12a）之间的**唯一资源包语义变更**：地图装饰图标（player 箭头、旗帜、村庄/神庙标记等）从 `textures/map/map_icons.png` 一张 16 列大图，改为 `textures/map/decorations/<name>.png` 一组独立精灵，由新的 `map_decorations` 图集收集。

---

## 1. 引擎侧改动

### 1.1 旧实现：字节索引 + 16 列 UV 算式

24w11a 及之前，`MapRenderer` 自带纹理常量与渲染类型：

~~~java
private static final ResourceLocation MAP_ICONS_LOCATION = new ResourceLocation("textures/map/map_icons.png");
static final RenderType MAP_ICONS = RenderType.text(MAP_ICONS_LOCATION);
~~~

（[补丁 :354-355](../../../refer/diff/29-30.patch#L354-L355)，这两行在 24w12a 被整段删除）

绘制每个装饰时，它用 `MapDecoration.getImage()` 返回的 `byte` 当**图集内序号**，再换算成 16 列网格的 UV：

~~~java
byte b = mapDecoration.getImage();
float g = (b % 16 + 0) / 16.0F;
float h = (b / 16 + 0) / 16.0F;
float m = (b % 16 + 1) / 16.0F;
float n = (b / 16 + 1) / 16.0F;
~~~

即「第 b 格 = 第 (b/16) 行、第 (b%16) 列」，整张图 128×128、16 列 × 8 行、每格 8×8。

### 1.2 新实现：TextureAtlasSprite

24w12a 起 `MapRenderer` 不再持有任何纹理路径，改为从 `MapDecorationTextureManager` 取精灵：

~~~java
TextureAtlasSprite textureAtlasSprite = MapRenderer.this.decorationTextures.get(mapDecoration);
...
multiBufferSource.getBuffer(RenderType.text(textureAtlasSprite.atlasLocation()));
// UV 直接用 sprite.getU0() / getV0() / getU1() / getV1()
~~~

（[补丁 :369-395](../../../refer/diff/29-30.patch#L369-L395)）

新增的 [MapDecorationTextureManager](../../../refer/diff/29-30.patch#L634-L654) 是一个 `TextureAtlasHolder`：

~~~java
public class MapDecorationTextureManager extends TextureAtlasHolder {
    public MapDecorationTextureManager(TextureManager textureManager) {
        super(textureManager,
              new ResourceLocation("textures/atlas/map_decorations.png"),
              new ResourceLocation("map_decorations"));
    }

    public TextureAtlasSprite get(MapDecoration mapDecoration) {
        return this.getSprite(mapDecoration.getSpriteLocation());
    }
}
~~~

`MapDecoration.getSpriteLocation()` 返回 `type.value().assetId()`——也就是说**精灵 id 由数据侧注册表决定，不再由图像字节决定**。`GameRenderer` 构造 `new MapRenderer(minecraft.getTextureManager(), minecraft.getMapDecorationTextures())`（[补丁 :557-558](../../../refer/diff/29-30.patch#L557-L558)），`Minecraft` 负责注册与关闭这个监听器（[补丁 :36-37](../../../refer/diff/29-30.patch#L36-L37)）。

---

## 2. 为什么旧包只需产出精灵文件

`MapDecorationTextureManager` 的第二个构造参数是图集**定义 id**（`map_decorations`），不是路径。该定义由原版 jar 自带：`assets/minecraft/atlases/map_decorations.json`，1.20.5 实测内容为

~~~json
{
    "sources": [
        { "type": "directory", "source": "map/decorations", "prefix": "" }
    ]
}
~~~

目录源意味着**图集会扫描 `assets/minecraft/textures/map/decorations/` 下所有 PNG**，并以 `<文件名>` 作为精灵名注册。于是：

- 旧包只要在该目录下写出 `<name>.png`，无需任何图集配置即可被原版吸收；
- 迁移实现**不应该**写 `atlases/map_decorations.json`（作者写了反而会覆盖原版目录源，把后续版本新增的装饰一起挡掉）；
- 精灵名必须与 `MapDecorationTypes` 注册的 asset id 逐字一致，否则图集里找不到精灵、`getSprite` 抛错。

这套机制一直沿用到 26.4：`AtlasProvider.java` 的 `noPrefixMapper("map/decorations")`、`AtlasManager.java` 的 `KNOWN_ATLASES` 含 `MAP_DECORATIONS_SHEET`、`Sheets.java` 的 `MAP_DECORATIONS_SHEET = textures/atlas/map_decorations.png`。

---

## 3. 坐标表与命名

旧大图的 34 格按「先左到右、再上到下」排列，与 `MapDecorationTypes` 的注册顺序一致，但**注册名与 asset id 未必同名**：

| 序号 | 旧大图格子 | 注册名 | asset id（= 文件名） |
| ---: | :--- | :--- | :--- |
| 0 | (0,0) | `player` | `player` |
| 1 | (1,0) | `frame` | `frame` |
| 2 | (2,0) | `red_marker` | `red_marker` |
| 3 | (3,0) | `blue_marker` | `blue_marker` |
| 4 | (4,0) | `target_x` | `target_x` |
| 5 | (5,0) | `target_point` | `target_point` |
| 6 | (6,0) | `player_off_map` | `player_off_map` |
| 7 | (7,0) | `player_off_limits` | `player_off_limits` |
| 8 | (8,0) | `mansion` | `woodland_mansion` |
| 9 | (9,0) | `monument` | `ocean_monument` |
| 10–25 | (10,0)…(9,1) | `white_banner` … `black_banner` | 同名（16 张旗帜） |
| 26 | (10,1) | `red_x` | `red_x` |
| 27 | (11,1) | `village_desert` | `desert_village` |
| 28 | (12,1) | `village_plains` | `plains_village` |
| 29 | (13,1) | `village_savanna` | `savanna_village` |
| 30 | (14,1) | `village_snowy` | `snowy_village` |
| 31 | (15,1) | `village_taiga` | `taiga_village` |
| 32 | (0,2) | `jungle_temple` | `jungle_temple` |
| 33 | (1,2) | `swamp_hut` | `swamp_hut` |

> 迁移实现必须用**右列**（asset id / 文件名），不能用注册名——这也是 Mojang Slicer 1.20.5 的做法。

项目实现：[splitMapIcons](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L150-L164) 的 34 项名称数组，坐标 `i % 16 * 8` / `i / 16 * 8`，尺寸 8×8，通过 [GuiAtlasUpgrade.writeSprites](../../../core/src/main/java/top/syshub/viarp/convert/classic/GuiAtlasUpgrade.java#L119-L164) 以 `edge = 128` 切图。

---

## 4. 三路独立验证

### 4.1 Mojang 官方 Slicer

`refer/slicer`（git `cc3ef7e`）的 `1.20.5/src/main/java/com/mojang/slicer/Main.java:16-64` 只保留了一个任务 `mapDecoration(String path, int index)`：

~~~java
new Box(x * 8, y * 8, 8, 8, 128, 128)
~~~

其中 `x = index % 16`、`y = index / 16`，输出 `assets/minecraft/textures/map/decorations/<name>.png`，共 34 项（`player` = 0 … `swamp_hut` = 33）。1.20.2 分支里没有 `mapDecoration`（那时还是单图），26.2 分支已改成 beds/signs 任务——说明这次拆分是 1.20.5（24w12a）专属的一次性动作。

Slicer 的名单与项目 `splitMapIcons` 的数组**逐条相同**，坐标算式也相同；Slicer 全仓 grep `trial_chambers` 无命中，印证它只处理旧图里存在的 34 格。

### 4.2 双版本 JAR 对照

| JAR | `textures/map/` | `textures/map/decorations/` | `atlases/map_decorations.json` |
| :--- | :--- | :--- | :--- |
| 1.20.3 | `map_background.png`、`map_background_checkerboard.png`、`map_icons.png`（128×128，856 B，无 `.mcmeta`） | 不存在 | 不存在（atlases 共 13 个） |
| 1.20.5 | 只剩两个 background | **35 张 PNG，全部 8×8** | 存在（atlases 共 14 个） |

1.20.5 的 35 张 = 旧图 34 格 + `trial_chambers.png`。

### 4.3 逐像素比对

以 1.20.3 的 `map_icons.png` 为源，按 `span = 8`、`x = i%16*8`、`y = i/16*8` 裁 34 格，与 1.20.5 对应文件名逐像素比较：

~~~text
matched 34 of 34, bad: []
~~~

**0 像素差**。坐标表、顺序、命名映射三项同时被验证——实现正确。

---

## 5. 第 35 张 trial_chambers.png 为什么不能生成

- 旧 `map_icons.png` 的第 34 格（`i=34`，即第二行第二格，起点 (16,16)，8×8）**非透明像素 0 个**——旧版本该位置是空白占位；
- `trial_chambers.png` 有 45 个非透明像素（试炼密室标记，24w12a 随试炼密室一起加入）。

一个全透明格子无法派生出一张有内容的图。任何「补齐」都只能是凭空画图，直接违反红线 12（不为新版本新增内容合成素材）。旧包缺少这张时，游戏回退到原版 jar 里的同名精灵——作者没覆写就自然是原版，正是期望行为。

---

## 6. 消费链的死透确认

旧路径 `textures/map/map_icons.png` 在 24w12a 之后**没有任何读取点**：

| 版本 | 证据 |
| :--- | :--- |
| 1.20.5 JAR | `textures/map/map_icons.png` 已从 jar 中删除（`unzip -l` 无匹配） |
| 26.4-pre-3 源码（git `ad229544e`） | 全树 grep `map_icons` → **0 命中**（exit=1）；`MapRenderer.java:28-32` 只用 `atlasManager.getAtlasOrThrow(AtlasIds.MAP_DECORATIONS)`，`:89` 用 `decorationSprites.getSprite(decoration.getSpriteLocation())` |
| `refer/diff/28-29.patch`、`refer/diff/30-31.patch` | grep `MapDecoration` / `map_icons` 均无匹配 → 该拆分只发生在本边界 |

结论：迁移到格式 30 之后，工作副本里的 `textures/map/map_icons.png` 属于死文件，按项目「无法消费即删」口径必须删除并留痕。原版从未为它提供 `.mcmeta`，作者自加的边车在主图删除后失去挂载对象，同样按死文件处理。

**当前实现**：`splitMapIcons` 切图后 `deleteFile(source)`；若存在 `source + ".mcmeta"`，也一并 `deleteFile` 并单独留一条警告，另有一条说明切图结果（[:162-190](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L162-L190)）。与 classic 侧 `deleteMigratedGuiSheets`「只在切齐时删」不同，格式 30 是该大图的唯一消费者，删掉后再无节点需要它，所以尺寸不可切的失败分支同样删。详见 [README.md §4.1](README.md#41-旧图处置已按无法消费即删落地)。

---

## 7. 精灵名冲突与 .mcmeta 的处理边界

`writeSprites` 收到 `occupied = workspace.foldedFiles()`，因此**作者已经自己写了某个 `map/decorations/<name>.png`** 时不会覆盖，只补齐缺失的那些（`hasFile` 折叠大小写判断）。这条对自定义包很关键：作者若已按新格式手工拆好，迁移不该改写成品。

### 7.1 边车为什么不构成拒绝理由

`writeSprites` 默认对「源图带 `.mcmeta`」直接 `return false`（[GuiAtlasUpgrade.java:150-155](../../../core/src/main/java/top/syshub/viarp/convert/classic/GuiAtlasUpgrade.java#L150-L155)），那是给 16/18 的 GUI 图集准备的：那边产出的精灵会走 `SpriteContents` 的图集路径，而图集路径在 1.20.3 也不读 `TextureMetadataSection`、在 26.4 只取 `mipmapStrategy`/`alphaCutoffBias`，所以边车字段本来就下发不到独立精灵。

`map_icons.png` 更彻底——它在源版本连图集路径都不走：

| 证据 | 结果 |
| :--- | :--- |
| 1.20.3 JAR `unzip -l` | `textures/map/map_icons.png` **无** `.mcmeta`（1.14.4、1.20.5 同样没有） |
| 1.20.3 `geg`（SimpleTexture）`javap -c` | 引用 `ggj`（TextureMetadataSection）3 次，引用 `gfx`（AnimationMetadataSection）**0 次** |
| 1.20.3 `geh`（SpriteContents）`javap -c` | 引用 `ggj` **0 次** |

`MapRenderer` 在 1.20.3 走的是 `RenderType.text` → `TextureManager`(`geo`) → `SimpleTexture`(`geg`)，也就是普通贴图路径，只认 `texture` 段。作者若给它写 `animation`，源版本从未读取过。因此格式 30 显式传 `splitDespiteSidecar = true`（[GuiAtlasUpgrade.java:134-136](../../../core/src/main/java/top/syshub/viarp/convert/classic/GuiAtlasUpgrade.java#L134-L136)），照常切图；16/18 保持默认 `false`。

### 7.2 善后顺序

1. 切图（作者已有的精灵不覆盖）→ `deleteFile(source)`，警告「已拆分为 34 张精灵，MapRenderer 已不读旧图」；
2. 若存在作者自加的主图边车 → 主图已删、边车再无所依附，一并删除并单独留痕：`had no per-sprite equivalent ... it lost its texture when the sheet was removed, so it was removed as well`；
3. 解图失败（尺寸不是 128 的整数倍）→ 不切、删源图、给出「请手工拆分」的可操作提示。

旧路径在格式 30+ 已无消费方，留着的唯一效果是让作者误以为它还在生效；作者只要保留原始包，随时可以按新布局手工重做。相应地，警告文案里「retaining legacy PNG and sidecar」那句也一并删掉了。
