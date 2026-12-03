# `ResourceLocation` API 全量改名与资产零变化

> 所属边界：[33 → 34](README.md)（24w20a → 24w21a）。本篇覆盖补丁里除着色器之外的 **328 个文件**与 **50 个资产变更**，结论是：**资源包的目录结构、路径拼写、JSON 结构一处没变**。

## 1. `ResourceLocation` 构造方式的三分改造

24w21a 把 `new ResourceLocation(String)` 这个「默认命名空间 + 不做校验」的构造器拆成了三个语义明确的入口：

| 新入口 | 语义 | 用在哪 |
| :--- | :--- | :--- |
| `ResourceLocation.withDefaultNamespace(String path)` | 拼成 `minecraft:path`，不接受带 `:` 的字符串 | 原版内部所有写死路径的常量 |
| `ResourceLocation.parse(String str)` | 解析可能带命名空间的字符串，非法格式抛 `ResourceLocationException` | 从 JSON / 数据包读出来的字符串（`sounds.json`、`particles/*.json`、模型引用、`item overrides` 等） |
| `ResourceLocation.fromNamespaceAndPath(String ns, String path)` | 显式两段拼接 | 命名空间与路径分开持有处（`sounds.json` 加载、语言文件加载） |

**统计（全补丁）**：`new ResourceLocation(` 删除 **788** 处，`withDefaultNamespace` 新增 **780** 处。

## 2. 路径字面量增删差分：只掉了一条，而且路径没变

把补丁里所有「含 `/` 或以资源后缀结尾」的字符串字面量做增删差分：

| 项 | 数量 |
| :--- | :--- |
| 新增唯一字面量 | 737 |
| 删除唯一字面量 | 737 |
| 只在「删除」侧出现的 | **1** |
| 只在「新增」侧出现的 | **0** |

唯一那条是 `textures/gui/container/creative_inventory/tab_`（[补丁 :2080](../../../refer/diff/33-34.patch#L2080)）：

```diff
-   private static final String GUI_CREATIVE_TAB_PREFIX = "textures/gui/container/creative_inventory/tab_";
...
-      guiGraphics.blit(new ResourceLocation("textures/gui/container/creative_inventory/tab_" + selectedTab.getBackgroundSuffix()), ...);
+      guiGraphics.blit(selectedTab.getBackgroundTexture(), ...);
```

（[补丁 :2097](../../../refer/diff/33-34.patch#L2097)）前缀常量被删掉，背景图改由页签枚举自带的 `ResourceLocation` 提供——**拼出来的路径与原来完全一致**，只是不再在调用点做字符串拼接。

代表性「只换构造方式」的位置：

| 文件 | 字面量 | 补丁行 |
| :--- | :--- | :--- |
| `Gui.java` | `hud/crosshair`、`hud/hotbar*`、`hud/heart/*`、`textures/misc/{vignette,pumpkinblur,spyglass_scope,powder_snow_outline}.png` | [:415-467](../../../refer/diff/33-34.patch#L415-L467) |
| `GuiSpriteManager.java` | `textures/atlas/gui.png` + 图集 id `gui` | [:715-716](../../../refer/diff/33-34.patch#L715-L716) |
| `Sheets.java` | `textures/atlas/{shulker_boxes,beds,banner_patterns,shield_patterns,signs,chest,armor_trims,decorated_pot}.png` | [:6771-6783](../../../refer/diff/33-34.patch#L6771-L6783) |
| `MapDecorationTextureManager.java` | `textures/atlas/map_decorations.png` + `map_decorations` | [:12008-12010](../../../refer/diff/33-34.patch#L12008-L12010) |
| `ModelBakery.java` | `block/fire_0`、`block/fire_1`、`block/lava_flow`、`block/water_flow`、`block/water_overlay`、`block/destroy_stage_N` | [:12086-12105](../../../refer/diff/33-34.patch#L12086-L12105) |
| `FoliageColorReloadListener.java` / `GrassColorReloadListener.java` | `textures/colormap/foliage.png` / `textures/colormap/grass.png` | [:11984-11997](../../../refer/diff/33-34.patch#L11984-L11997) |
| `SplashManager.java` | `texts/splashes.txt` | 同文件 |
| `PanoramaRenderer.java` | `textures/gui/title/background/panorama_overlay.png` | [:6129-6130](../../../refer/diff/33-34.patch#L6129-L6130) |
| `PostChain.java` | `textures/effect/<name>.png` | [:6141-6142](../../../refer/diff/33-34.patch#L6141-L6142) |
| `EffectInstance.java` | `shaders/program/<name>.json` 与 `shaders/program/<name>.<ext>` | [:4313](../../../refer/diff/33-34.patch#L4313) / [:4322](../../../refer/diff/33-34.patch#L4322) |
| `ItemRenderer.java` | `textures/misc/enchanted_glint_entity.png` / `..._item.png` | [:10022-10025](../../../refer/diff/33-34.patch#L10022-L10025) |
| 131 个 `renderer/entity/**` | `textures/entity/**` 全部 | 逐文件一增一删 |

## 3. 资产差分：JAR 内 `assets/` 与 asset index，两条路线结论相反

| 路线 | 24w20a → 24w21a | 是否有信号 |
| :--- | :--- | :--- |
| asset index | id `17` 不变、sha1 `6f45ea82…` 不变、objects `3913 → 3913`、逐条 CRC 全同 | **无任何信号**（24w21a 没发新 index） |
| JAR 内 `assets/` | 条目 `8457 → 8448`：新增 **0** / 删除 **9** / 变更 **59** | 全部信号都在这里 |

删除 9 = 三个退役 core 程序的 `.json`/`.vsh`/`.fsh`；变更 59 = 58 个 shader + `lang/en_us.json`。

按目录看：

| 目录 | 变化 |
| :--- | :--- |
| `textures/**` | **0 增 0 删 0 改** |
| `models/**`、`blockstates/**` | **0** |
| `font/**`、`particles/**`、`atlases/**` | **0** |
| `sounds/**`、`sounds.json` | **0** |
| `shaders/` | 删 9 / 改 58 |
| `lang/en_us.json` | 改 1 |

> 这与 32→33 边界恰好互补：32→33 是「补丁干净、index 有料」（7 个 OGG 重命名），本边界是「补丁有料、index 干净」。**两种差分都必须做，任一条缺失都会漏判。**

## 4. `lang/en_us.json` 精确差分

| 项 | 值 |
| :--- | :--- |
| sha1 | `bca639c35f8b…` → `f7a6681d950b…` |
| 大小 | 431400 → 433682 B |
| 键数 | 6835 → 6870 |
| 新增 / 删除 / 变更 | **35 / 0 / 4** |

新增 35 条全部是新内容：

- `jukebox_song.minecraft.*` 20 条（`5`、`11`、`13`、`blocks`、`cat`、`chirp`、`creator`、`creator_music_box`、`far`、`mall`、`mellohi`、`otherside`、`pigstep`、`precipice`、`relic`、`stal`、`strad`、`wait`、`ward`）；
- `argument.entity.selector.nearestEntity`、`gamerule.entitiesWithPassengersCanUsePortals`（含 `.description`）、`gui.fileDropFailure.title`（含 `.detail`）、`gui.open_report_dir`、`gui.report_to_server`、`known_server_link.report_bug`、`mco.compatibility.upgrade.friend.description`、`mco.onlinePlayers`、`menu.feedback`（含 `.title`）、`menu.server_links`（含 `.title`）、`options.realmsNotifications.tooltip`、`subtitles.block.vault.reject_rewarded_player`。

变更 4 条全是 Realms/MCO 文案：

| 键 | 变化 |
| :--- | :--- |
| `mco.compatibility.upgrade.title` | `"Do you really want to upgrade your world?"` → `"…upgrade this world?"` |
| `mco.compatibility.upgrade.description` | 同批改写 |
| `mco.configure.world.spawn_toggle.message` | 去 ALL CAPS |
| `mco.configure.world.spawn_toggle.message.npc` | 去 ALL CAPS |

**判定：无需迁移。** 新增属新内容（红线 12 不补齐，旧包缺键时原版 lang 兜底）；变更项集中在 Realms 界面文案，与资源包覆写无交集。

## 5. 其余 328 个文件的零影响分类

| 类别 | 数量 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 实体渲染器 `ResourceLocation` 改名 | 131 | 全部是 `new ResourceLocation("textures/entity/…")` → `withDefaultNamespace`，路径逐字不变 |
| 界面屏幕重构 | 64 | 绘制调用改写（`blit`/`innerBlit` 参数调整），不读写资源定义 |
| 模型层 `ResourceLocation::parse` | 25 | `BlockModel` / `ItemOverride` / `Variant` / `ModelBakery` / `ModelManager`：JSON 结构与谓词名不变；`minecraft:` 缺省语义不变 |
| 界面组件 | 19 | 纯控件绘制 |
| 资源管理器 | 13 | `ClientPackSource`（`resourcepacks` 目录）、`SkinManager`、`SplashManager`、颜色重载、三个 TextureManager 子类——只有构造方式改名 |
| 方块实体渲染器 | 12 | 纹理路径改名 |
| 其它界面 | 10 | `Gui` / `GuiGraphics` / `GuiSpriteManager` / `MapRenderer` / 字体字形对象池 |
| 顶层杂项 | 8 | `Camera`、`Minecraft`、`Options`、`MouseHandler`、`LocalPlayer`、`IntegratedServer`、`SoundManager`、`GuiMessageTag` |
| 多人游戏 | 7 | 包监听器/握手/ping/`ReportEnvironment`（版本锚点） |
| 粒子 | 5 | `ParticleDescription` 的 `ResourceLocation::parse`（[:3864](../../../refer/diff/33-34.patch#L3864)）、`ParticleEngine` 渲染循环改写；`particles/*.json` 结构不变 |
| 区块编译 | 4 | 新增 `SectionCompiler`（从 `LevelRenderer` 内联类拆出）+ `SectionRenderDispatcher` |

### 5.1 两个「结构不变但语义提升」的点

| 点 | 变化 | 影响 |
| :--- | :--- | :--- |
| `sounds.json` 名字 | `SoundEventRegistrationSerializer` 里声音名从 `String` 改成 `ResourceLocation`（[:12198](../../../refer/diff/33-34.patch#L12198)） | JSON 结构不变；原版所有声音路径不含 `:`，解析结果与旧的默认命名空间等价。**若将来引入带 `:` 的路径，同样的改动就会变成需要迁移的死键** |
| `items/*.json` 谓词键 | `ItemOverride.Deserializer` 里谓词键从裸字符串改成 `ResourceLocation` | 谓词名（`damaged`、`damage`、`custom_model_data`、`lefthanded`、`trim_type` 等）与缺省 `minecraft:` 语义都不变，旧包不受影响 |

### 5.2 顶点提交 API 迁移（引擎内部）

`vertex()/uv()/color()/endVertex()` 全量换成 `addVertex()/setUv()/setColor()/setLight()/setNormal()` + `BufferUploader.drawWithShader(bufferBuilder.buildOrThrow())`，涉及 `PostPass`、`GuiGraphics`、`MapRenderer`、`CubeMap`、`LevelRenderer`、`ItemInHandRenderer` 等。纯引擎内部改动，顶点数据语义等价。

另：`LevelRenderer` 的云顶点格式改成 `POSITION_TEX_COLOR_NORMAL`（[:5280](../../../refer/diff/33-34.patch#L5280)），与格式 25 引入的 `rendertype_clouds` 一脉相承，不涉及资源文件。

## 6. 结论

- **本边界没有任何纹理 / 模型 / 方块状态 / 字体 / 粒子 / 图集的路径变化**，asset index 也完全没动；
- 补丁里 788 处 `ResourceLocation` 改造属于纯 API 收敛，路径字面量零净增删；
- 唯一实质变化集中在着色器（见 [shader-blend-and-retired-programs.md](shader-blend-and-retired-programs.md)），且分三条互不相同：字段级静默失效（blend）、文件级死透（三个退役程序）、契约级重写（blit_screen）。
