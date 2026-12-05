# 纹理对象、字体上传与模型加载

> 锚点均指 `refer/diff/45-46.patch`。本文件覆盖 `client/renderer/texture/**`、`client/gui/font/**`、`client/resources/model/**` 与 `RenderStateShard`。

## 1. 纹理对象：过滤与 clamp 显式化

- `AbstractTexture`（`:1167-1268`）新增四个字段缓存 GL 状态：`wrapS/wrapT = 10497`（repeat）、`minFilter = 9986`、`magFilter = 9729`，并新增：
  - `setClamp(boolean)`（`:1185`）：clamp 时 `33071`，否则 `10497`，只在值变化时改纹理参数；
  - `setFilter(TriState, boolean)`：`triState.toBoolean(this.defaultBlur)` 后转调旧方法；
  - 旧 `setFilter(boolean, boolean)` 也改为「值变化才发 `texParameter`」；`getDefaultBlur()` 被删除。
- `ReloadableTexture.doLoad`（`:1269-1314`）：`setFilter(bl, false)` + `setClamp(bl2)`，然后 `upload(..., true)`。`bl/bl2` 仍来自 .mcmeta 的 `blur`/`clamp`。
- `OverlayTexture`（`:1245-1268`）：`setFilter(false, false)` + `setClamp(true)` + `upload(..., false)`。
- `SpriteContents.upload`：`NativeImage.upload` 丢掉 mipmap 参数（保留 close），mipmap 改由 `setFilter` 第二个参数控制。
- `TextureAtlas`（`:1290-1310`）：在 `prepare` 完成后 `setFilter(false, this.mipLevel > 1)`；旧的 `updateFilter(Preparations)`（`mipLevel > 0`）被删除。**注意阈值从 `> 0` 变成 `> 1`**：只有一层 mipmap 的图集不再启用 mipmap 过滤。
- 对资源包的净影响：.mcmeta 的 `blur`/`clamp` 语义不变；普通贴图的 mipmap 固定关闭（与旧参数一致），图集的 mipmap 阈值改变属引擎行为，作者无可迁移内容。

## 2. 纹理加载的失败语义

- `TextureManager`（`:1315-1347`）：`registerAndLoad` 改为 `reloadableTexture.apply(this.loadContentsSafe(resourceLocation, reloadableTexture))`。
  - `loadContentsSafe`（`:1336`）捕获 `Exception`，打印 `Failed to load texture {} into slot {}` 并返回 `TextureContents.createMissing()`。
  - `registerAndLoad` 外层 `catch (Throwable)` 的 CrashReport 标题由 `Registering texture` / `Resource location being registered` 改为 `Uploading texture` / `Uploaded texture`。
- 结论：**注册路径**上，坏纹理（含坏 .mcmeta）不再导致整次崩溃，而是记 error 后变成 missing 纹理。reload 路径不在本补丁内，未变。.mcmeta 的 Codec 严格化发生在格式 45，本边界只是让注册失败更宽容。

## 3. 字体

- `FontTexture`（`:358-368`）：构造时 `setFilter(false, false)`（`:365`）。
- `BitmapProvider`（`:369-380`）：`Glyph.image.upload(...)` 去掉一个布尔参数（mipmap，补丁 `:376-377`），与 `NativeImage.upload` 的签名变化同步。
- 字形图集与 .fnt/`font/*.json` 的文件格式没有变化。

## 4. 模型加载：ItemStackModelLoader → ClientItemInfoLoader

- `:1451-1500` 删除 `ItemStackModelLoader`，`:1348-1450` 新增 `ClientItemInfoLoader`：
  - 两者都用 `FileToIdConverter.json("items")` 列出 `items/*.json`；
  - 旧版解析成 `ItemModel.Unbaked`（`.map(ClientItem::model)`），新版解析成完整的 `ClientItem`（模型 + properties）；
  - 解析失败仍是 `LOGGER.error("Couldn't parse item model '{}' from pack '{}': {}")` 后丢弃该条目。
- `ClientItem`（`:617-650`）：`record(Unbaked model, Properties properties)`，`Properties.MAP_CODEC` 读取可选的 `hand_animation_on_swap`（默认 `true`）。
- `ModelBakery`（`:1500` 起）：字段 `unbakedItemStackModels` → `clientInfos`；烘焙时把非默认 properties 收进 `BakingResult.itemProperties`。`ModelManager` 新增 `getItemProperties(ResourceLocation)`，默认返回 `Properties.DEFAULT`；`ModelDiscovery` 用 `clientItem.model()` 注册根节点。
- 对资源包：`items/*.json` 的文件位置与 JSON 结构不变，只多了一个可选顶层字段。

## 5. RenderStateShard

- `:488-620` 附近：`MultiTextureStateShard` 用 `record Entry(ResourceLocation id, boolean blur, boolean mipmap)` 取代 Guava `Triple`（`:558`）；`TextureStateShard` 改用 `setFilter(TriState, bl)` 并 `setShaderTexture(0, abstractTexture.getId())`。
- 纯内部重构，无资源包定义变化。
