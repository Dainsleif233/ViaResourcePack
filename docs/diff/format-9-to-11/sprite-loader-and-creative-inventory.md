# 图集加载器重构、资源定位器与新特性（Format 9 → 11）

在 1.19.2（Format 9）至 22w42a（Format 11）期间，Minecraft 客户端对其最庞大的图形管道核心——**贴图图集加载器（TextureAtlas / SpriteLoader）**以及**创造模式物品栏系统（CreativeModeTabs）**进行了深层次现代化重构。

---

## 1. 贴图图集与加载管道重构（SpriteLoader 与 AtlasSet）

### 1.1 解耦旧 TextureAtlas 单体架构
在 1.19.2 之前，`TextureAtlas.java` 既负责持有 OpenGL 贴图 ID，又负责扫描磁盘上的 PNG 纹理、解析 `*.png.mcmeta` 动画节并执行缝合（Stitcher）。
在 22w42a 中，Mojang 将其拆解为清晰的异步数据流：
- **`SpriteLoader.java`**（+223 行新类）：专注于纹理加载与缝合准备，接收图片数据生成 `SpriteLoader.Preparations`；
- **`SpriteContents.java`**（+319 行新类）：承载具体切片的 NativeImage 像素数据、尺寸信息与动画帧，解耦了 GPU 上传与 CPU 预处理；
- **`AtlasSet.java`**（移动至 `net.minecraft.client.resources.model.AtlasSet`，+93 行）：统筹管理多个命名空间图集并提供异步加载调度 `scheduleLoad`。

### 1.2 ModelManager 中的硬编码 VANILLA_ATLASES
在 22w42a 中，`ModelManager.java` 将原版标准图集硬编码收敛为静态映射表：
```java
private static final Map<ResourceLocation, ResourceLister> VANILLA_ATLASES = Map.of(
    Sheets.BANNER_SHEET, (ResourceLister)resourceManager -> {
        Map<ResourceLocation, Resource> map = new HashMap();
        SpriteLoader.addSprite(resourceManager, ModelBakery.BANNER_BASE.texture(), map::put);
        SpriteLoader.listSprites(resourceManager, "entity/banner", map::put);
        return map;
    },
    Sheets.BED_SHEET, (ResourceLister)resourceManager -> SpriteLoader.listSprites(resourceManager, "entity/bed"),
    Sheets.CHEST_SHEET, (ResourceLister)resourceManager -> SpriteLoader.listSprites(resourceManager, "entity/chest"),
    Sheets.SHIELD_SHEET, (ResourceLister)resourceManager -> {
        Map<ResourceLocation, Resource> map = new HashMap();
        SpriteLoader.addSprite(resourceManager, ModelBakery.SHIELD_BASE.texture(), map::put);
        SpriteLoader.addSprite(resourceManager, ModelBakery.NO_PATTERN_SHIELD.texture(), map::put);
        SpriteLoader.listSprites(resourceManager, "entity/shield", map::put);
        return map;
    },
    Sheets.SIGN_SHEET, (ResourceLister)resourceManager -> SpriteLoader.listSprites(resourceManager, "entity/signs"),
    Sheets.SHULKER_SHEET, (ResourceLister)resourceManager -> SpriteLoader.listSprites(resourceManager, "entity/shulker"),
    TextureAtlas.LOCATION_BLOCKS, (ResourceLister)resourceManager -> {
        Map<ResourceLocation, Resource> map = new HashMap();
        SpriteLoader.listSprites(resourceManager, "block", map::put);
        SpriteLoader.listSprites(resourceManager, "item", map::put);
        SpriteLoader.listSprites(resourceManager, "entity/conduit", map::put);
        SpriteLoader.addSprite(resourceManager, BellRenderer.BELL_RESOURCE_LOCATION.texture(), map::put);
        SpriteLoader.addSprite(resourceManager, EnchantTableRenderer.BOOK_LOCATION.texture(), map::put);
        return map;
    },
    Sheets.HANGING_SIGN_SHEET, (ResourceLister)resourceManager -> SpriteLoader.listSprites(resourceManager, "entity/signs/hanging")
);
```

> [!NOTE]
> 这一硬编码阶段是架构演进的过渡形态：在接下来的快照 22w45a（Format 12）中，Mojang 将上述映射进一步数据驱动化，开放为 `assets/<namespace>/atlases/*.json` 外部配置文件。

---

## 2. 资源定位器标准化：FileToIdConverter

在 1.19.2 及之前，客户端检索资源文件大量依赖手动字符串拼接与切片截取（如 `substring("font/".length(), ...)`），极其脆弱。
22w42a 正式引入了工具类 **`FileToIdConverter`**，在整个客户端资源体系普及：
- `FileToIdConverter FONT_DEFINITIONS = FileToIdConverter.json("font");`（扫描 `assets/<ns>/font/*.json` 并转换为 ID）；
- `FileToIdConverter PARTICLE_LISTER = FileToIdConverter.json("particles");`（扫描 `assets/<ns>/particles/*.json`）；
- `FileToIdConverter TEXTURE_ID_CONVERTER = new FileToIdConverter("textures", ".png");`；
- 配套支持 `ResourceLocation.withPrefix("textures/")` 与 `ResourceLocation.withPath(...)`。

---

## 3. 创造模式物品栏重构（CreativeModeTabs）

22w42a 对创造模式物品栏分类进行了全面翻新：
- **常数替换**：旧 `CreativeModeTab.TAB_BUILDING_BLOCKS`、`CreativeModeTab.TAB_INVENTORY` 等常量被拆离至 `net.minecraft.world.item.CreativeModeTabs`；
- **实验性开关联动**：构造函数引入 `FeatureFlagSet enabledFeatures`，物品栏标签页的显示与包含的物品直接受启用特性集（如 1.20 特性开关）控制；
- **分类标签重排**：将原有杂乱分类规整为：建筑方块、彩色方块、自然方块、功能方块、红石方块、工具与实用物品、战斗用品、食物与饮品、原材料、刷怪蛋、操作员实用工具（Operator Tab）。
- **红线 12 判定**：界面背景 `textures/gui/container/creative_inventory/tabs.png` 保持既有纹理坐标，旧包无破损，无需迁移。

---

## 4. 1.20 实验性特性与增量新内容

22w42a 作为 1.20 早期特性的首发测试版本，引入了：
1. **骆驼（Camel）**：
   - 动画定义：`net/minecraft/client/animation/definitions/CamelAnimation.java`（+559 行，涵盖 `WALK`、`SIT`、`SIT_UP`、`STAND_UP`、`DASH` 等复杂关键帧骨骼动画）；
   - 实体模型：`net/minecraft/client/model/CamelModel.java`（+175 行）；
   - 贴图路径：`textures/entity/camel/camel.png`。
2. **悬挂式告示牌（Hanging Signs）**：
   - 界面：`AbstractSignEditScreen.java`（+213 行基类抽离）、`HangingSignEditScreen.java`（+41 行）；
   - 渲染：`HangingSignRenderer.java`（+159 行）；
   - 贴图：`textures/gui/hanging_signs/<wood>.png` 与专用图集 `Sheets.HANGING_SIGN_SHEET`（`textures/atlas/hanging_signs.png`）。
3. **服务端资源包下载独立（DownloadedPackSource）**：
   - 从 `ClientPackSource` 中拆出独立的 `DownloadedPackSource.java`（+240 行），集中管理 SHA-1 校验、HTTP 下载线程池与缓存。
4. **聊天预览（Chat Preview）彻底移除**：
   - 删除了 1.19.0 引入的 `ClientChatPreview.java`（-114 行）与 `ChatPreviewRequests.java`（-96 行）。
