# 图集、方块模型拒绝与流体渲染

> 依据：`refer/diff/73.0-74.0.patch` 的 `SimpleModelWrapper.java`（:3937-3986）、`AtlasManager.java`（:5472-5526）、`AtlasProvider.java`（:206-219）、`ModelBakery.java`（:5564-5710）、`LiquidBlockRenderer.java`（:2986-3160）、`BlockRenderDispatcher.java`（:2920-2985）、`ItemBlockRenderTypes.java`（:2742-2752）、`RenderPipelines.java`（:2888-2903）、`RenderTypes.java`（:4924-4950）。双端 JAR 的 `atlases/blocks.json` 与 `models/item/decorated_pot.json` 已逐一读取。

## 1. 非 blocks 图集精灵导致整个方块模型被拒绝

`SimpleModelWrapper.bake` 的返回类型从 `SimpleModelWrapper` 改为 `BlockModelPart`。烘焙几何后遍历 `quadCollection.getAll()`：

```java
for (BakedQuad quad : quads) {
    TextureAtlasSprite sprite = quad.sprite();
    if (!sprite.atlasLocation().equals(TextureAtlas.LOCATION_BLOCKS)) {
        forbidden.put(sprite.atlasLocation(), sprite.contents().name());
    }
}
if (forbidden != null) {
    LOGGER.warn("Rejecting block model {}, since it contains sprites from outside of supported atlas: {}", id, forbidden);
    return modelBaker.missingBlockModelPart();
}
```

- 不是异常，也不会中止资源装载：只打印 warning，并把该模型替换成 missing model。
- 73.0 起方块模型的纹理解析走 `BLOCK_OR_ITEM`（见 [format-72.0-to-73.0/README.md](../format-72.0-to-73.0/README.md)），所以引用 `item/...` 的方块模型会拿到 items 图集的精灵。73.0 的后果是「贴图错位」；74.0 变成「整个模型不渲染」。
- 可以自动化：把 `textures/item/<path>.png` 复制到 `textures/block/<path>.png`（含边车），再把模型里的 `item/<path>` 改成 `block/<path>`。前置条件是模型由 blockstate 可达、不被物品模型入口可达、且目标路径为空；否则只告警。项目已在 74 节点实现（`BlockModelAtlasUpgrade`，9 个用例见 `ModernFormat74UpgradeTest`）。
- 配套改动：`ModelBakery.MissingModels` 增加 `blockPart` 字段（补丁 :5620-5662），`ModelBaker` 增加 `missingBlockModelPart()` 与 `parts()`（`PartCache`，:5702-5710）。

## 2. 跨图集重复精灵告警

`AtlasManager.updateSpriteMaps`（补丁 :5509-5526）在 `joinAndUpload` 之后建立 `texture → sprite` 的映射：

```java
map.putIfAbsent(material.texture(), sprite);  // 跳过 MissingTextureAtlasSprite
if (previous != null) {
    LOGGER.warn("Duplicate sprite {} from atlas {}, already defined in atlas {}. This will be rejected in a future version", ...);
}
```

同一张贴图被两个图集收录时打印一行 warning，**74.0 仍然照常工作**；文案里的「future version」是前瞻提示。作者若覆写多个 `atlases/*.json` 把同一贴图注册进多个图集，就会看到这条日志。

## 3. decorated_pot 图集的重复注册清理

| 证据 | 内容 |
| --- | --- |
| `AtlasProvider`（补丁 :210-218） | blocks 图集来源列表删掉 `forMaterial(Sheets.DECORATED_POT_SIDE)`；同时把 `BELL_RESOURCE_LOCATION` 改名 `BELL_TEXTURE`、`BOOK_LOCATION` 改名 `BOOK_TEXTURE`（值不变） |
| 25w46a 的 `atlases/blocks.json` | 只少了 `single: minecraft:entity/decorated_pot/decorated_pot_side`，其余来源不变 |
| 25w46a 的 `atlases/decorated_pot.json` | 仍以目录源收录 `entity/decorated_pot`，贴图文件仍存在 |
| 消费者 | `Sheets` 与 `DecoratedPotRenderer` 的常量池仍引用该路径 |

结论：这是原版把重复注册从 blocks 图集删掉，贴图与消费者都还在，旧包覆写该贴图仍然生效。`models/item/decorated_pot.json` 的 `particle` 从 `entity/decorated_pot/decorated_pot_side` 改为 `block/terracotta` 也是原版模型自身调整。

## 4. 流体静止贴图改为固定材质

旧实现（25w45a）在资源重载时：

```java
lavaIcons[0] = blockModelShaper.getBlockModel(Blocks.LAVA.defaultBlockState()).particleIcon();
lavaIcons[1] = materialSet.get(ModelBakery.LAVA_FLOW);
waterIcons[0] = blockModelShaper.getBlockModel(Blocks.WATER.defaultBlockState()).particleIcon();
waterIcons[1] = materialSet.get(ModelBakery.WATER_FLOW);
waterOverlay = materialSet.get(ModelBakery.WATER_OVERLAY);
```

新实现（25w46a）：`ModelBakery` 新增 `LAVA_STILL`、`WATER_STILL` 两个 `Material`（补丁 :5598-5601），`LiquidBlockRenderer(MaterialSet)` 直接读取 `lavaStill`、`lavaFlowing`、`waterStill`、`waterFlowing`、`waterOverlay`；`BlockRenderDispatcher.onResourceManagerReload` 重建渲染器。

| 作者的做法 | 73.0 | 74.0 |
| --- | --- | --- |
| 覆写 `textures/block/water_still.png` / `lava_still.png` | 生效 | 生效 |
| 覆写水/岩浆方块模型的 `textures.particle` 为自定义图 | 影响流体静止面 | **不再影响**流体渲染 |
| 覆写 `block/water_flow`、`water_overlay` | 生效 | 生效 |

没有等价路径：引擎已写死精灵名，项目无法知道作者原来的 `particle` 是不是想当静止面用。可做的最多是一条诊断（见 README §4.2）。

## 5. 信标改为 cutout 渲染层

补丁 :2745-2752：`Blocks.BEACON` 从 `ChunkSectionLayer.TRANSLUCENT` 移到 `chunkSectionLayer2`（cutout 组，与 `FIREFLY_BUSH`、`CACTUS_FLOWER` 同组）。信标贴图的半透明像素会被 alpha 测试硬切。与 [78.0 的绊线](../../research/migration-gaps.md)同类：渲染通道由引擎决定，旧包无法通过改资源恢复混合，只能告警。

## 6. 线段渲染管线（不涉及资源）

`RenderPipelines.LINES` 去掉 `withDepthWrite(false)`，新增 `LINES_TRANSLUCENT`（保留关闭深度写入），`SECONDARY_BLOCK_OUTLINE` 增加 `BlendFunction.TRANSLUCENT`；`RenderTypes` 同步新增 `LINES_TRANSLUCENT`。这些是内置管线，资源包无法覆写，也不影响任何旧文件。

## 7. 红线判定与项目实现

| 变更 | 类型 | 红线 12 | 红线 13 | 项目实现 |
| --- | --- | --- | --- | --- |
| 非 blocks 精灵被拒绝 | B 类行为 | 旧包合法写法在新版失效 | 改：复制贴图并改写引用（有条件） | 已实现（`BlockModelAtlasUpgrade`） |
| 跨图集重复精灵告警 | B 类行为 | 不涉及既有内容 | - | pass-through |
| decorated_pot 图集清理 | 原版资产 | 不涉及旧包 | - | pass-through |
| 流体静止贴图固定 | B 类消费者 | 旧路径消失 | 改：无法改，只能告警 | pass-through；可选诊断 |
| 信标 cutout | B 类渲染 | 渲染通道变化 | 改：不可自动 | pass-through |

`PackFormatHistory` 含 74、`ModernPackUpgrades` 无 74 分支 ⇒ pass-through。上述 B 类项都无法等价自动迁移，pass-through 与项目红线一致。
