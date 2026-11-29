# 模型烘焙重写、随机数管线与方块状态解析

> 依据源码补丁：[1.12.2@mcp..1.13@mcp.patch](../../../refer/diff/1.12.2@mcp..1.13@mcp.patch)
> 核心涉及文件：
> - 模型四边形提取接口：`net/minecraft/client/renderer/block/model/IBakedModel.java`（补丁行号 `61299–61317`）
> - 简单烘焙模型实现与构建器：`net/minecraft/client/renderer/block/model/SimpleBakedModel.java`（补丁行号 `63634–63715`）
> - 分段多部件模型：`net/minecraft/client/renderer/block/model/MultipartBakedModel.java`（补丁行号 `63519–63633`）
> - 核心模型烘焙器：`net/minecraft/client/renderer/block/model/ModelBakery.java`（补丁行号 `61649–62938`）
> - 模型资源定位符：`net/minecraft/client/renderer/block/model/ModelResourceLocation.java`（补丁行号 `63400–63448`）
> - 方块元件几何体：`net/minecraft/client/renderer/block/model/BlockPart.java`（补丁行号 `60928–61055`）
> - 方块模型管线中心：`net/minecraft/client/renderer/BlockModelShapes.java`（补丁行号 `49282–49687`）

---

## 一、 `IBakedModel.getQuads` 接口参数签名重构

在 1.12.2 中，`IBakedModel` 提取烘焙四边形顶点列表（`BakedQuad`）的方法签名如下：
```java
// 1.12.2 IBakedModel.java
List<BakedQuad> getQuads(@Nullable IBlockState iBlockState, @Nullable EnumFacing enumFacing, long l);
```
第三个参数为一个标量长整型数字（代表方块的世界坐标哈希）。

而在 1.13 补丁中（行 `61299–61317`），Mojang 对渲染管线底层进行了面向对象的重构：
```java
// 1.13 IBakedModel.java
List<BakedQuad> getQuads(@Nullable IBlockState iBlockState, @Nullable EnumFacing enumFacing, Random random);
```
- **核心变化**：参数从硬编码的 `long l` 演进为传入一个受控的随机数生成器实例 `Random random`；
- **构建器装配细节（`SimpleBakedModel.Builder`，行 `63634–63715`）**：
  ```java
  public Builder(IBlockState iBlockState, IBakedModel iBakedModel, TextureAtlasSprite textureAtlasSprite, Random random, long l) {
     this(iBakedModel.isAmbientOcclusion(), iBakedModel.isGui3d(), iBakedModel.getItemCameraTransforms(), iBakedModel.getOverrides());
     this.builderTexture = iBakedModel.getParticleTexture();

     for (EnumFacing enumFacing : EnumFacing.values()) {
        random.setSeed(l); // 对每个面重设确定性种子
        for (BakedQuad bakedQuad : iBakedModel.getQuads(iBlockState, enumFacing, random)) {
           this.addFaceQuad(enumFacing, new BakedQuadRetextured(bakedQuad, textureAtlasSprite));
        }
     }

     random.setSeed(l);
     for (BakedQuad bakedQuad2 : iBakedModel.getQuads(iBlockState, null, random)) {
        this.addGeneralQuad(new BakedQuadRetextured(bakedQuad2, textureAtlasSprite));
     }
  }
  ```
- **渲染优势**：渲染引擎在烘焙或绘制具有随机纹理旋转、UV 抖动或变体随机平铺的方块（如草方块、沙砾、石块等）时，能够基于方块位置种子生成完全确定且无规律重复的自然随机效果。

---

## 二、 `ModelBakery.java` 扁平化彻底重写

在 1.12.2 中，由于方块与物品大量依赖元数据附加值，`ModelBakery` 充斥着极其臃肿繁琐的映射逻辑（如 `loadItemModels`、`registerVariantNames`、`variantNames`、`itemLocations` 等多层嵌套哈希表），用来处理 `wool:14` 到 `red_wool` 的非标准映射。

在 1.13 扁平化后，Mojang 将 `ModelBakery.java`（行 `61649–62938`）中的历史包袱**整段彻底删除**，重构为极其纯粹的 1:1 注册机制：

### 1. 统一 1:1 注册循环

```java
// 遍历 Block 注册表，直接为每个有效状态获取状态模型
for (Block block : Block.REGISTRY) {
   block.getStateContainer().getValidStates().forEach(
      iBlockState -> this.getUnbakedModel(map, BlockModelShapes.getModelLocation(iBlockState))
   );
}

// 遍历 Item 注册表，每个物品统一映射为 <namespace>:item/<path>#inventory
for (ResourceLocation resourceLocation : Item.REGISTRY.getKeys()) {
   this.getUnbakedModel(map, new ModelResourceLocation(resourceLocation, "inventory"));
}
```

### 2. 状态与物品模型的直取加载（`loadBlockstate`）

当加载 `inventory` 变体时，代码直接拼接单数化的 `item/` 目录：
```java
if (Objects.equals(modelResourceLocation.getVariant(), "inventory")) {
   ResourceLocation resourceLocation2 = new ResourceLocation(resourceLocation.getNamespace(), "item/" + resourceLocation.getPath());
   ModelBlock modelBlock = this.loadModel(resourceLocation2);
   this.putModel(modelResourceLocation, modelBlock);
   this.unbakedModels.put(resourceLocation2, modelBlock);
} else {
   // 普通方块状态直接寻找 assets/<namespace>/blockstates/<block_id>.json
   ResourceLocation resourceLocation3 = new ResourceLocation(resourceLocation.getNamespace(), "blockstates/" + resourceLocation.getPath() + ".json");
   // ...
}
```
不再需要任何硬编码字典或补丁表，所有模型文件的默认命名空间和相对路径与游戏内的注册名 100% 镜像对齐。

### 3. 内置纹理常量单数化

`ModelBakery` 中注册的缝合图集常量全面替换为单数命名：
```java
public static final ResourceLocation LOCATION_FIRE_0 = new ResourceLocation("block/fire_0");
public static final ResourceLocation LOCATION_FIRE_1 = new ResourceLocation("block/fire_1");
public static final ResourceLocation LOCATION_LAVA_FLOW = new ResourceLocation("block/lava_flow");
public static final ResourceLocation LOCATION_WATER_FLOW = new ResourceLocation("block/water_flow");
public static final ResourceLocation LOCATION_WATER_OVERLAY = new ResourceLocation("block/water_overlay");
public static final ResourceLocation LOCATION_DESTROY_STAGE_0 = new ResourceLocation("block/destroy_stage_0");
// ... 装备空槽贴图：
new ResourceLocation("item/empty_armor_slot_helmet"),
new ResourceLocation("item/empty_armor_slot_chestplate"),
new ResourceLocation("item/empty_armor_slot_leggings"),
new ResourceLocation("item/empty_armor_slot_boots"),
new ResourceLocation("item/empty_armor_slot_shield")
```

---

## 三、 方块状态解析（`parseVariantKey`）强类型化

在 1.13 中，方块状态文件（`blockstates/*.json`）的键解析从原本的模糊字符串匹配重构为直接面向方块 `StateContainer` 属性定义的强类型绑定：

```java
private static Predicate<IBlockState> parseVariantKey(StateContainer<Block, IBlockState> stateContainer, String string) {
   Map<IProperty<?>, Comparable<?>> map = Maps.newHashMap();

   for (String string2 : SPLITTER_COMMA.split(string)) {
      Iterator<String> iterator = EQUALS_SPLITTER.split(string2).iterator();
      if (iterator.hasNext()) {
         String string3 = (String)iterator.next();
         IProperty<?> iProperty = stateContainer.getProperty(string3);
         if (iProperty != null && iterator.hasNext()) {
            String string4 = (String)iterator.next();
            Comparable<?> comparable = parseValue((IProperty<Comparable<?>>)iProperty, string4);
            if (comparable == null) {
               throw new RuntimeException("Unknown value: '" + string4 + "' for blockstate property: '" + string3 + "' " + iProperty.getAllowedValues());
            }
            map.put(iProperty, comparable);
         } else if (!string3.isEmpty()) {
            throw new RuntimeException("Unknown blockstate property: '" + string3 + "'");
         }
      }
   }
   // ...
}
```

- 若资源包中的方块状态声明了不存在的属性名（如遗留旧属性），直接抛出 `Unknown blockstate property` 运行时异常；
- 若声明了非法属性值，直接抛出 `Unknown value` 异常；
- 这一改动强制要求旧资源包的方块状态必须完全适配 1.13 的属性定义，无法靠旧版本的容错机制混过去。

---

## 四、 未烘焙模型体系抽象（`IUnbakedModel` 诞生）

在 1.12.2 中，模型从 JSON 加载到烘焙成 quads 的流程与 `ModelBlock` 强耦合。
1.13 首次引入了 **`IUnbakedModel`** 顶层抽象接口：
- 将未烘焙模型（包含状态依赖、材质占位符、多部件选择器）与最终上传至 GPU 显存的烘焙模型（`IBakedModel`）彻底解耦；
- `ModelBlock`、`VariantList` 与 `Multipart` 均实现了 `IUnbakedModel`；
- 模型烘焙统一调用：
  ```java
  IBakedModel iBakedModel = iUnbakedModel.bake(this::getUnbakedModel, this.textureMap::getSprite, ModelRotation.X0_Y0, false);
  ```

---

## 五、 与 ViaResourcePack 转换规则的边界关联

1. **状态定义的完整重写（`ClassicBlockStates.apply`）**：
   - 1.13 的 `parseVariantKey` 极其严苛，不接受任何旧属性名。ViaResourcePack 深入解析旧状态文件，将复合附加值拆解为独立方块状态，并将被重命名的属性键值映射为合法属性，确保不会触发 `Unknown blockstate property`。
2. **模型 JSON 内部引用的物理更新（`ClassicAssetRewriter.rewriteAssets`）**：
   - 将 `models/**/*.json` 中引用的 `blocks/` 全部重写为 `block/`，`items/` 重写为 `item/`，并将扁平化前后的数百种材质 ID 对应替换，使模型能够顺利通过 `ModelBakery` 的材质图集依赖解析。
