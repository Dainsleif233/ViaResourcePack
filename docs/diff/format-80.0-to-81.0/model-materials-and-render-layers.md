# 模型材质与渲染层：`Material`、`force_translucent` 与 `byTransparency`

## 1. 80.0 的旧结构

- `net/minecraft/client/resources/model/Material.java` 是 `Material(Identifier atlasLocation, Identifier texture)`，按「图集 + 纹理路径」标识一张精灵；`MaterialSet` 负责把 `Material` 解析成 `TextureAtlasSprite`，`Sheets` 里用一串 `MaterialMapper(sheet, prefix)` 定义各家族（`ITEMS_MAPPER`、`BLOCKS_MAPPER`、`BANNER_MAPPER`……）。
- 方块用哪个渲染层（SOLID/CUTOUT/TRANSLUCENT）由 `ItemBlockRenderTypes` 里约 380 行的 `Map<Block, ChunkSectionLayer>` 决定：树叶/草/花/火把/床/铁栏杆等一大批方块硬编码为 CUTOUT，水和冰等为 TRANSLUCENT，其余默认 SOLID；流体另有一张 `LAYER_BY_FLUID`。
- 模型 JSON 的 `textures` 值只能是字符串：`"all": "minecraft:block/stone"`。

## 2. 81.0 的新结构

- **标识**：`resources/model/SpriteId.java`（新）`SpriteId(Identifier sheet, Identifier path)`；`renderer/SpriteMapper.java`（新）`SpriteMapper(Identifier sheet, String prefix)`，`apply(path)` 返回 `SpriteId(sheet, path.withPrefix(prefix + "/"))`，`defaultNamespaceApply(path)` 是同义的简写。`MaterialMapper` 删除。
- **材质**：`renderer/block/model/Material.java`（新）`Material(Identifier sprite, boolean forceTranslucent)`：
  - `SIMPLE_CODEC = Identifier.CODEC.xmap(Material::new, Material::sprite)`；
  - `FULL_CODEC = {"sprite": <id>, "force_translucent": <bool，默认 false>}`；
  - `CODEC = Codec.either(SIMPLE_CODEC, FULL_CODEC)`，写出时 `forceTranslucent` 为真才用对象形式；
  - 内嵌 `Material.Baked(TextureAtlasSprite sprite, boolean forceTranslucent)`。
- **解析**：`renderer/block/model/TextureSlots.java` 的 `parseEntry(String slot, JsonElement value, Builder)`：字符串且以 `#` 开头仍是槽位引用；其余一律 `Material.CODEC.parse(JsonOps.INSTANCE, value)`。**字符串形式与旧版完全相同，对象形式是新增**。
- **贴图集**：`MaterialSet` 删除，换成 `SpriteGetter`；`MaterialBaker`（新）把材质烤成精灵。`BlockStateModel.particleIcon()` 改为 `particleMaterial()`（返回 `Material.Baked`），并新增 `hasTranslucency()`。
- **渲染层**：`ChunkSectionLayer.byTransparency(Transparency transparency)`——`hasTranslucent()` → TRANSLUCENT，否则 `hasTransparent()` → CUTOUT，否则 SOLID。`SpriteContents` 在构造时 `this.transparency = image.computeTransparency()`，并提供按子区域统计的 `computeTransparency(u0, v0, u1, v1)`；`TextureAtlasSprite.transparency()` 转发它。`SpriteInfo(TextureAtlasSprite sprite, ChunkSectionLayer layer, RenderType itemRenderType)` 把「精灵 + 层 + 物品渲染类型」绑在一起。
- **方块表删除**：`ItemBlockRenderTypes` 只剩流体表和几个工具方法：`getMovingBlockRenderType(ChunkSectionLayer)`、`getRenderType(ChunkSectionLayer)`、`getBlockModelRenderType(BlockStateModel)`（`model.hasTranslucency() ? translucentBlockSheet : cutoutBlockSheet`）、`getRenderLayer(FluidState)`、`forceOpaque(BlockState)`（`!cutoutLeaves && block instanceof LeavesBlock`）与 `setCutoutLeaves`。
- **图集**：`atlases/banner_patterns.json`、`atlases/shield_patterns.json` 删去冗余的 `single` 源（同一文件里的 `directory` 源仍收录这些精灵）；`Sheets` 的常量随之改名：`BANNER_BASE` 从 `entity/banner/base` 改为 `entity/banner/banner_base`，另加 `BANNER_PATTERN_BASE = entity/banner/base`，盾牌同理（`SHIELD_BASE`、`SHIELD_BASE_NO_PATTERN`、`SHIELD_PATTERN_BASE`）。物品侧新增 `CUTOUT_ITEM_SHEET`，`translucentItemSheet` 被 `translucentBlockItemSheet` 取代。

## 3. 旧包在 81.0 会发生什么

- **可解析性**：保留。字符串纹理条目照旧；没有任何资源路径改名或删除（全量 `assets/` 比对删除数为 0）；图集的 `directory` 源仍在，同名精灵仍会被收录。
- **渲染层**：从「方块表」改为「像素透明度 + `force_translucent`」。对旧包常见的组合：

| 旧包贴图 | 80.0 的层（按方块表） | 81.0 的层（按像素） | 结果 |
| --- | --- | --- | --- |
| 二值 alpha（有镂空） | CUTOUT | CUTOUT | 相同 |
| 有半透明像素 | CUTOUT 或 SOLID | TRANSLUCENT | 更正确，通常更好 |
| 全不透明 | CUTOUT（如树叶） | SOLID | 无可见差异（没有需要丢弃的像素） |
| 二值 alpha 且方块原为 TRANSLUCENT（玻璃、红石粉） | TRANSLUCENT | CUTOUT | 渲染阶段改变；二值 alpha 下颜色一致，差异只在深度写入与绘制顺序 |

- 原版自己给 110 个方块模型（玻璃、染色玻璃、玻璃板、红石粉）补了 `force_translucent`，等于承认「有些精灵必须走半透明阶段」。旧包若覆盖这些模型，用的是字符串条目，`forceTranslucent` 为 false，就拿不到这项保证。

## 4. 可迁移空间

- 新机制只提供了 `force_translucent`，没有反向的 `force_opaque`；因此「把旧包从 CUTOUT 改回 SOLID」不可迁移，但从 CUTOUT 改回 TRANSLUCENT 可以。
- 已实现（`TranslucentModel81Upgrades`）：只扫描原版钉住的那 110 个模型路径（`models/block/` 下的玻璃、玻璃板、16 色染色玻璃与玻璃板、8 个红石粉模型），把 `textures` 里除 `particle` 外的字符串条目改写为 `{"sprite": <原值>, "force_translucent": true}`。按模型路径而不是贴图名判断：渲染层取决于使用该模型的方块，作者换成自定义贴图时同样要钉；`particle` 不参与方块面渲染（原版也没钉它），`#` 槽位引用与已是对象形式的条目不动。
- 结论：本节点不需要迁移动作（红线 14：只看 80.0 → 81.0）。
