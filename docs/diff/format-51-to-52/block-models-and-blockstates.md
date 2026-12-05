# 方块状态与模型：51 → 52

## 1. 原版 blockstate 资产

19 个 `blockstates/*.json` 变更。核对方法是逐文件解析后比较 `variants` 的键集合与 multipart `when` 的属性集合，结果全部是 **removed [] / added []**：

- `acacia/bamboo/birch/cherry/crimson/jungle/mangrove/pale_oak/spruce/warped_trapdoor`：删除冗余的 `y: 0`（以及个别 `uvlock: false`）。
- `bamboo_fence`、`bamboo_fence_gate`、`brown_mushroom_block`、`red_mushroom_block`、`mushroom_stem`、`chiseled_bookshelf`：删除冗余默认值。
- `pink_petals`：`when` 中重复的 `flower_amount: "1|2|3|4"` 条件被去掉（属性在其他选择器中仍存在）。
- `leaf_litter`、`wildflowers`：同样只精简条件；52 的 `leaf_litter.json` 仍有 12 处 `segment_amount`。

结论：没有属性被删除或改名，旧包对这些文件的覆盖仍能正常解析；不需要迁移。

## 2. blockstate codec

- `BlockModelDefinition`（补丁 `:13693` 起）改为 codec：仍接受 `variants`（字符串 → `MultiVariant`）或 `multipart`；两者都没有时报 `Neither 'variants' nor 'multipart' found`。
- `Variant`（`:14770` 起）改为 record `Variant(ResourceLocation modelLocation, Variant.SimpleModelState modelState, int weight)`；`SimpleModelState` 是 record `(Quadrant x, Quadrant y, boolean uvLock)`。JSON 字段仍是 `model`/`x`/`y`/`uvlock`/`weight`：`x`、`y` 默认 0，`uvlock` 默认 false，`weight` 用 `ExtraCodecs.POSITIVE_INT`（≥1）且默认 1。
- `MultiVariant.CODEC` = `ExtraCodecs.nonEmptyList(ExtraCodecs.compactListCodec(Variant.CODEC))`：JSON 形状仍是变体数组。
- `Quadrant` 只接受 0/90/180/270；旧版若写了其他角度（或 `weight: 0`）在 52 会被拒绝，属于非原版写法。
- `KeyValueCondition`（`:15070` 起）改为按属性名映射的 map，属性值接受字符串，并兼容 JSON int/bool（`Codec.either(Codec.INT, Codec.BOOL)`）⇒ 比 51 更宽松，不是破坏性变化。

## 3. 方块模型 codec

- `BlockModel`：`parent`/`textures`/`elements`/`gui_light`/`ambientocclusion`/`display` 字段不变；`elements` 变为可选。
- `BlockElement` 改为 record；原来的 `fillUvs` 逻辑移到 `FaceBakery.defaultFaceUV`，公式与旧 `uvsByFace` 完全一致 ⇒ **缺失 `uv` 的面仍按默认值计算**。
- `BlockElementFace`（`:13331` 起）改为 record `(cullForDirection, tintIndex, texture, @Nullable UVs uvs, Quadrant rotation)`；`UVs` 是 record `(minU, minV, maxU, maxV)`。JSON 字段仍是 `texture`/`cullface`/`tintindex`/`uv`/`rotation`（rotation 默认 0，只接受 0/90/180/270）。
- `BlockFaceUV` 整个类删除（93 行）。
- `BlockModelRotation` 改为基于 `Quadrant` 的枚举表；`ModelState` 接口改为 `transformation()` / `faceTransformation(Direction)` / `inverseFaceTransformation(Direction)`，uvlock 由 `BlockModelRotation.WithUvLock` 实现；JSON 字段不变。
- multipart 的 `Selector`/`Condition` 重写为 codec，JSON 字段（`when`/`apply`、AND/OR 对象）不变。

## 4. 物品模型与显示变换

- `ItemTransform`（`:14462` 起）改为 record `(rotation, translation, scale)`；`apply(boolean, Pose)` 现在在末尾统一 `translate(-0.5, -0.5, -0.5)`（`NO_TRANSFORM` 也如此），旋转/缩放/镜像语义被重写。JSON 字段不变，这是内部坐标约定的变化，对所有模型一致应用。
- `renderer/item` 的 `BlockModelWrapper`、`ModelRenderProperties`、`ItemModel`、`ItemModelResolver`、`ItemStackRenderState`、`MissingItemModel`、`SpecialModelWrapper` 重构：烘焙后的物品模型直接持有 quads、extents 与渲染属性；显示变换仍取 `ItemTransforms.getTransform(ItemDisplayContext)`。资源路径与 JSON 码不变。
- `ModelDiscovery`（`:18034` 起，+209/−49）改为 `ModelWrapper`/`ResolvedModel` 的并行解析并检测循环依赖；`ModelBakery`、`ModelManager` 同步改为并行烘焙。`items/*.json` 与模型文件的路径/JSON 码未变。

## 5. 运行时加载失败语义

`BlockStateModelLoader`（`:17411` 起）仍按包栈读取 `blockstates/<id>.json`：

- 单文件解析失败：记录 `Failed to load blockstate definition {} from pack {}` 并跳过该文件。
- 解析成功后实例化失败：记录 `Failed to load blockstate definition {}` 并**丢弃整份定义**。
- 变体引用的模型缺失：仍记录 `Missing model for variant`。
- `LoadedModels` 改为 `Map<BlockState, Unbaked>`。

这意味着只要一个变体键引用了不存在的属性，整份 blockstate 覆盖就失效——52 没有属性删除，因此旧包不受影响。

## 6. 红线判定

- 19 个原版 blockstate 的变更纯属冗余默认值清理：不改、不删、不补。
- 模型/物品模型/blockstate codec 的变化对旧包都是向后兼容的（除 `weight: 0`、非 90° 倍数旋转这类非原版写法）：不迁移。
- 缺失 `uv` 的默认计算、`ItemTransform` 的坐标约定都由原版统一处理：包内内容不需要改。
