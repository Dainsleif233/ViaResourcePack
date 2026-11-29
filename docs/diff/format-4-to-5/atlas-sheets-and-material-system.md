# 图集革新：Sheets 与 Material 架构体系

> 依据源码补丁：[1.14.4@mojmap..1.15@mojmap.patch](../../../refer/diff/1.14.4@mojmap..1.15@mojmap.patch)（核心类：`Sheets.java`、`Material.java`、`TextureAtlas.java`、`ModelBakery.java`）。

Minecraft 1.15 在渲染架构层面对纹理组织进行了一次重大重构——**从散装独立纹理绑定（bindTexture）全面转向预缝合图集与材质体系（Sheets & Material）**。这次重构正是导致箱子纹理必须拆分、潜影贝与床纹理加载方式改变的底层技术根源。

---

## 一、从即时绑定到图集预缝合

### 1. 1.14 及以前的散装纹理缺陷
在 1.14.4 之前，方块实体（BlockEntity）的渲染器（如 `TileEntityChestRenderer`、`TileEntityShulkerBoxRenderer`、`TileEntityBedRenderer`）均通过直接调用 `bindTexture(ResourceLocation)` 绑定独立 PNG 文件：
- 渲染一个普通箱子，OpenGL 切换一次纹理状态；
- 渲染一个陷阱箱，再切换一次；
- 渲染 16 种不同颜色的潜影贝或床，每次都需要重新绑定纹理，造成严重的 GPU 管线停顿（Pipeline Stall）和极高的 Draw Call 开销。

### 2. 1.15 `Sheets.java` 的诞生
1.15 新增了 `net.minecraft.client.renderer.Sheets` 类（补丁行号 31608–31790），集中管理 6 大专用实体图集：

```java
public class Sheets {
   public static final ResourceLocation SHULKER_SHEET = new ResourceLocation("textures/atlas/shulker_boxes.png");
   public static final ResourceLocation BED_SHEET = new ResourceLocation("textures/atlas/beds.png");
   public static final ResourceLocation BANNER_SHEET = new ResourceLocation("textures/atlas/banner_patterns.png");
   public static final ResourceLocation SHIELD_SHEET = new ResourceLocation("textures/atlas/shield_patterns.png");
   public static final ResourceLocation SIGN_SHEET = new ResourceLocation("textures/atlas/signs.png");
   public static final ResourceLocation CHEST_SHEET = new ResourceLocation("textures/atlas/chest.png");

   private static final RenderType SHULKER_BOX_SHEET_TYPE = RenderType.entityCutoutNoCull(SHULKER_SHEET);
   private static final RenderType BED_SHEET_TYPE = RenderType.entitySolid(BED_SHEET);
   private static final RenderType BANNER_SHEET_TYPE = RenderType.entityNoOutline(BANNER_SHEET);
   private static final RenderType SHIELD_SHEET_TYPE = RenderType.entityNoOutline(SHIELD_SHEET);
   private static final RenderType SIGN_SHEET_TYPE = RenderType.entityCutoutNoCull(SIGN_SHEET);
   private static final RenderType CHEST_SHEET_TYPE = RenderType.entityCutout(CHEST_SHEET);
   ...
}
```

所有的床贴图（16 种颜色）、潜影贝贴图（17 种）、木质告示牌贴图（6 种）、箱子贴图（单箱、左右半双箱、圣诞箱、末影箱）以及旗帜/盾牌图案，在游戏启动加载阶段被统一输入到图集构建器（`TextureAtlas`）中，预缝合成 6 张巨大的单一图集纹理。

---

## 二、`Material.java` 抽象设计

在 1.14 中，模型与渲染器只持有 `ResourceLocation`，直接指向某个具体的 `.png`。
而在 1.15 中，官方引入了 `net.minecraft.client.resources.model.Material`（补丁行号 55960–56025）：

```java
public class Material {
   private final ResourceLocation atlasLocation;
   private final ResourceLocation texture;
   @Nullable
   private RenderType renderType;

   public Material(ResourceLocation atlasLocation, ResourceLocation texture) {
      this.atlasLocation = atlasLocation;
      this.texture = texture;
   }

   public ResourceLocation atlasLocation() {
      return this.atlasLocation;
   }

   public ResourceLocation texture() {
      return this.texture;
   }

   public TextureAtlasSprite sprite() {
      return Minecraft.getInstance().getModelManager().getAtlas(this.atlasLocation()).getSprite(this.texture());
   }

   public RenderType renderType(Function<ResourceLocation, RenderType> function) {
      if (this.renderType == null) {
         this.renderType = (RenderType)function.apply(this.atlasLocation);
      }
      return this.renderType;
   }

   public VertexConsumer buffer(MultiBufferSource multiBufferSource, Function<ResourceLocation, RenderType> function) {
      return this.sprite().wrap(multiBufferSource.getBuffer(this.renderType(function)));
   }
}
```

### 核心机制
- **解耦物理文件与图集位置**：`Material` 记录了「该资产属于哪张图集（`atlasLocation`）」以及「在图集中的 Sprite 标识名（`texture`）」；
- **自动 UV 变换（Sprite Wrapping）**：调用 `material.buffer(multiBufferSource, ...)` 时，返回的 `VertexConsumer` 会自动将模型 UV 相对坐标（0.0 ~ 1.0）重新映射为 Sprite 在整张图集中的绝对 UV 范围，对上层渲染器完全透明；
- **批量合并渲染（Batching）**：同一种图集类型（如 `chestSheet()`）的所有箱子，顶点数据全部写入同一个连续缓冲区，最终只需调用一次 Draw Call 即可绘制视野内所有的箱子。

---

## 三、为什么旧版双箱在图集化后必须拆分？

这是 1.15 资源格式更新中最为致命的破坏性改动。很多开发者曾疑惑：**既然 1.14 的 `normal_double.png` 也能被原版渲染，为什么 1.15 非要拆分成 `normal_left.png` 和 `normal_right.png`？**

深入 1.15 补丁源码可以发现根本原因：

1. **图集 Sprite 的单图输入模型**：
   - `TextureAtlas` 的装箱算法（Stitcher）要求每一个输入的 Sprite 必须是独立的文件单元；
   - 在旧版中，左箱与右箱共用同一张 128x64 的图片，左箱取前半部分 UV，右箱取后半部分 UV；
2. **图集坐标映射的冲突**：
   - 纳入 `CHEST_SHEET` 图集后，如果仍将 128x64 整体作为单个 Sprite 缝合进图集，由于图集缝合位置和尺寸是动态变化的，模型的顶点着色器无法像以前一样简单通过 `U + 0.5` 偏移来裁切左箱或右箱，这会破坏 Sprite 的独立边界与 UV 归一化；
3. **模型分半独立渲染**：
   - 1.15 的箱子方块状态（`ChestType`）被明确分为 `SINGLE`、`LEFT`、`RIGHT`；
   - 左右箱作为两个独立的方块实体存在，分别使用独立的 `CHEST_LOCATION_LEFT` 与 `CHEST_LOCATION_RIGHT` 材质：
     ```java
     public static final Material CHEST_LOCATION_LEFT = chestMaterial("normal_left");
     public static final Material CHEST_LOCATION_RIGHT = chestMaterial("normal_right");
     ```
   - 若资源包未提供 `normal_left.png`，图集构建器在扫描 `Sheets.getAllMaterials` 时将直接因找不到该 Sprite 而生成丢失纹理（紫黑格）。

---

## 四、`Sheets.getAllMaterials` 静态收集机制

在 1.15 的启动管线中，`ModelBakery` 会调用 `Sheets.getAllMaterials(hashSet::add)`（补丁行号 56160），预先遍历收集游戏所需的所有 Sprite：

```java
public static void getAllMaterials(Consumer<Material> consumer) {
   consumer.accept(DEFAULT_SHULKER_TEXTURE_LOCATION);
   SHULKER_TEXTURE_LOCATION.forEach(consumer);

   for (BannerPattern bannerPattern : BannerPattern.values()) {
      consumer.accept(new Material(BANNER_SHEET, bannerPattern.location(true)));
      consumer.accept(new Material(SHIELD_SHEET, bannerPattern.location(false)));
   }

   SIGN_MATERIALS.values().forEach(consumer);

   for (Material material : BED_TEXTURES) {
      consumer.accept(material);
   }

   consumer.accept(CHEST_TRAP_LOCATION);
   consumer.accept(CHEST_TRAP_LOCATION_LEFT);
   consumer.accept(CHEST_TRAP_LOCATION_RIGHT);
   consumer.accept(CHEST_XMAS_LOCATION);
   consumer.accept(CHEST_XMAS_LOCATION_LEFT);
   consumer.accept(CHEST_XMAS_LOCATION_RIGHT);
   consumer.accept(CHEST_LOCATION);
   consumer.accept(CHEST_LOCATION_LEFT);
   consumer.accept(CHEST_LOCATION_RIGHT);
   consumer.accept(ENDER_CHEST_LOCATION);
}
```

这一机制确保了所有实体方块材质在图集烘焙阶段全量注册，彻底杜绝了运行期动态加载纹理导致的卡顿现象。
