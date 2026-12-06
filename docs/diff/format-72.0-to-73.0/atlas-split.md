# 图集拆分：blocks 与 items

73.0 把原先的方块/物品纹理图集拆成两个：`textures/atlas/blocks.png`（保留 mipmap）与新的 `textures/atlas/items.png`（无 mipmap）。图集定义是 `assets/<ns>/atlases/<atlas>.json`，由资源栈逐文件覆盖；旧包自带的 `atlases/blocks.json` 仍然生效，`atlases/items.json` 在旧包里不存在，因此由原版提供。

## 1. 新图集的注册

- `TextureAtlas.LOCATION_ITEMS = Identifier.withDefaultNamespace("textures/atlas/items.png")`（`renderer/texture/TextureAtlas.java`）。
- `AtlasManager` 的图集配置新增：

```java
new AtlasManager.AtlasConfig(TextureAtlas.LOCATION_BLOCKS, AtlasIds.BLOCKS, true),
new AtlasManager.AtlasConfig(TextureAtlas.LOCATION_ITEMS, AtlasIds.ITEMS, false),
```

`AtlasConfig` 的定义是 `record AtlasConfig(Identifier textureId, Identifier definitionLocation, boolean createMipmaps, Set<MetadataSectionType<?>> additionalMetadata)`，第三个参数即 `createMipmaps`：blocks 生成 mipmap，items 不生成。

`AtlasIds` 本补丁未改：`AtlasIds.ITEMS` 在 72.0 已存在，本节点第一次把它接到 items 图集。

## 2. blocks 图集失去的源

`renderer/Sheets.java`：

- `ITEMS_MAPPER = new MaterialMapper(TextureAtlas.LOCATION_ITEMS, "item")`（原为 `LOCATION_BLOCKS`）。
- `TRANSLUCENT_ITEM_CULL_BLOCK_SHEET` 拆成 `TRANSLUCENT_BLOCK_ITEM_SHEET`（blocks）与 `TRANSLUCENT_ITEM_SHEET`（items）；`translucentItemSheet()` 返回 items 版本，新增 `translucentBlockItemSheet()`。

数据生成器 `data/AtlasProvider.java`：

- `blocksList()` 移除 `forMapper(Sheets.ITEMS_MAPPER)`；
- 新增 `itemsList() = forMapper(Sheets.ITEMS_MAPPER) + PalettedPermutations(...)`（盔甲纹饰图案），并 `storeAtlas(cachedOutput, AtlasIds.ITEMS, itemsList())`；
- 纹饰的 `PalettedPermutations` 从 blocks 图集挪到 items 图集。

因此原版生成的 `atlases/blocks.json` 不再含 `textures/item/`，`atlases/items.json` 含它。

## 3. 纹理解析：BLOCK_OR_ITEM

`renderer/block/model/TextureSlots.java`：`parseTextureMap(JsonObject)` 去掉图集参数，`parseEntry` 用 `new Material(ModelManager.BLOCK_OR_ITEM, identifier)`。

`resources/model/ModelManager.java` 新增 `BLOCK_OR_ITEM = Identifier.withDefaultNamespace("block_or_item")`，`SpriteGetter.get` 的解析顺序（伪代码）：

```java
Identifier atlas = material.atlasLocation();
if (atlas == BLOCK_OR_ITEM || atlas == items)  sprite = itemsPreparations.getSprite(material.texture());
if (atlas == BLOCK_OR_ITEM || atlas == blocks) sprite = blocksPreparations.getSprite(material.texture());
...
return atlas == items ? itemMissing : blockMissing;
```

`renderer/block/model/BlockModel.java` 不再给 `parseTextureMap` 传 `LOCATION_BLOCKS`，所以方块模型也按「先 items、后 blocks」解析。

## 4. 物品模型的渲染类型与硬失败

`renderer/item/BlockModelWrapper.java` 烘焙后按 quad 的 sprite 图集决定渲染类型：

```java
static Function<ItemStack, RenderType> detectRenderType(List<BakedQuad> list) {
   Identifier atlas = list.get(0).sprite().atlasLocation();
   for (each quad) if (quad.sprite().atlasLocation() != atlas)
      throw new IllegalStateException("Multiple atlases used in model, expected " + atlas + ", but also got " + other);
   if (atlas == LOCATION_ITEMS)  return ITEM_RENDER_TYPE_GETTER;
   if (atlas == LOCATION_BLOCKS) return BLOCK_RENDER_TYPE_GETTER;
   throw new IllegalArgumentException("Atlas " + atlas + " can't be usef for item models");
}
```

`ItemBlockRenderTypes.getRenderType(ItemStack)` 被删除：物品的渲染类型不再由物品决定，而由模型 quad 所在图集决定。除 items/blocks 之外的图集（例如自定义图集）会让物品模型直接抛 `IllegalArgumentException`。

## 5. 粒子

- `particle/SingleQuadParticle.java` 新增 `Layer ITEMS = new Layer(true, TextureAtlas.LOCATION_ITEMS, RenderPipelines.TRANSLUCENT_PARTICLE)`；`TERRAIN` 仍是 blocks。
- `particle/BlockMarker.java` 与 `particle/BreakingItemParticle.java`：`sprite.atlasLocation() == LOCATION_BLOCKS ? Layer.TERRAIN : Layer.ITEMS`。
- `BreakingItemParticle` 的缺失贴图从 blocks 改为 `AtlasIds.ITEMS`。

## 6. 旧包场景矩阵

| 场景 | 73.0 行为 | 证据 | 需迁移 |
| --- | --- | --- | --- |
| 物品模型只用 `textures/item/` | 从 items 图集取，正常 | `ITEMS_MAPPER`、`BLOCK_OR_ITEM` | 否 |
| 物品模型混用 `item/` 与 `block/` | 烘焙时抛 `IllegalStateException` | `detectRenderType` | 是，只能作者改模型或拆图 |
| 物品模型全用 `textures/block/` | 从 blocks 图集取，用 block 渲染类型 | `detectRenderType` | 否 |
| 物品模型用 `entity/` 或自定义目录，且图集里有该源 | 从 blocks 图集取 | `BLOCK_OR_ITEM` 回退 blocks；`BLOCK_ENTITIES_MAPPER` 把 `entity` 拼进 blocks | 否 |
| 物品模型用自定义目录，图集里没有 | missing sprite（物品模型取 `itemMissing`） | `SpriteGetter` 返回值 | 诊断 |
| 方块模型引用 `textures/item/` | sprite 来自 items 图集，方块 RenderType 仍绑 blocks 图集 → 推断错位 | `ModelManager` + `RenderTypes` | 诊断（需游戏内验证） |
| 旧包自带 `atlases/blocks.json`（仍含 `item` 目录） | blocks 图集重复拼接 item 贴图，无功能影响 | `AtlasManager` 读包内定义 | 否（只浪费） |
| 旧包自带 `blocks.json` 并删掉原版源 | 对应贴图 missing，属作者意图 | 原版行为 | 否 |
| 高清物品贴图 | items 图集无 mipmap，观感变化 | `AtlasConfig(..., false)` | 不可迁移 |

## 7. 为什么不能自动迁移

- 图集 JSON 是作者的消费者声明：自动删掉或改写某个源，会让依赖它的贴图变成 missing，无法保证等价。
- 跨图集的物品模型只能改模型（拆成两个模型/两个物品）或拆图（改像素与 UV），都不是机械改名能做对的。
- 方块模型引用 item 贴图的修复要么复制贴图并改路径（改作者内容），要么改原版渲染类型（不可能）。

因此 73.0 的合理处置是「诊断 + 文档」，而不是改资源。
