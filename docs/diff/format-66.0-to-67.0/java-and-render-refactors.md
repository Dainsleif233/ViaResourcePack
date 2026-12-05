# Java 与渲染重构（66.0 → 67.0）

本补丁共 93 个文件：90 个修改 + 3 个新增（`gui/font/PlainTextRenderable.java` 31 行、`gui/font/PlayerGlyphProvider.java` 122 行、`gui/font/SingleSpriteSource.java` 17 行），无删除，全部位于 `net/minecraft/client/`。分组统计见 [README.md](README.md#1-版本跃迁与文件分组)。

**总体结论**：全补丁 0 处 `fieldOf`/`Codec<`，没有任何资源包 JSON 的字段增删或 schema 变化；下面这些类都不在文件列表中：`AtlasManager`、`SpriteResourceLoader`、`ItemModel`、`BlockStateModelLoader`、`BlockModelDefinition`、`PostChain`/`PostPass`、字体 provider（`BitmapProvider`、`UnihexProvider`、`TrueTypeGlyphProvider` 等）。

## 1. 字体

- 新增 `gui/font/PlayerGlyphProvider.java`（122 行，补丁 `:823` 起）：为 `FontDescription.PlayerSprite` 提供 8×8 的玩家头像字形（头与帽子层，UV 为 64×64 皮肤上的 `8,8` 与 `40,8`），实例实现新的 `PlainTextRenderable`。
- 新增 `gui/font/PlainTextRenderable.java`（31 行）与 `gui/font/SingleSpriteSource.java`（17 行）：后者是原来嵌在 `AtlasGlyphProvider` 里的单精灵来源，被提取成独立 record。
- `FontManager`：构造器增加 `PlayerSkinRenderCache` 参数，并在 `FontDescription` 分派里增加 `PlayerSprite` 分支（补丁 `:746` 附近）。
- `AtlasGlyphProvider.Instance` 改为实现 `PlainTextRenderable`；`BakedSheetGlyph`/`FontTexture` 去掉可空的 `textureView`（现在总是有纹理）。

结论：字体 provider 的 JSON schema 未变，旧的字体定义文件不需要迁移。

## 2. GUI 与光标

- `GuiGraphics`：新增 `pendingCursor`/`requestCursor`/`applyCursor`，渲染带 click event 的 style 悬停时请求 `POINTING_HAND` 光标。
- `Options`：新增 `allowCursorChanges`，写入 `options.txt`，不是资源包配置。
- 其他界面文件（`SocialInteractionsPlayerList` 70 行、`ServerSelectionList` 53 行、`EditBox`、`AbstractScrollArea` 等）是内部状态与方法签名的重构，不改变界面资源路径。

## 3. 模型

- `BookModel.State` 由可变类改为 record。
- `CopperGolemModel`（116 行改动）：几何、UV 与 `CubeDeformation` 调整，并实现 `HeadedModel`。
- `HeadedModel` 新增默认方法 `translateToHead`。

这些是实体/物品模型类，不改变资源包模型 JSON 的结构。

## 4. 渲染器与皮肤

- 特殊物品渲染器（`ShieldSpecialRenderer`、`SkullSpecialRenderer`、`TridentSpecialRenderer`、`PlayerHeadSpecialRenderer`）改用新的 `submitModelPart` 重载；`SubmitNode`/`OrderedSubmitNodeCollector` 接口随之调整。
- `LightTexture.java:38`：`END_FLASH_SKY_LIGHT_COLOR` 由 `(0.9, 0.2, 1.0)` 改为 `(0.9, 0.5, 1.0)`，只是末地天空闪光的颜色常量（与 `lightmap.fsh` 的色调映射改动是两回事）。
- 皮肤链路：`SkinTextureDownloader` 改为实例化对象并注入 proxy、`TextureManager`、`Executor`；`SkinManager` 构造器接收它；`PlayerSkinRenderCache`、`DefaultPlayerSkin` 同步调整；`GameProfile.getId()` 改为 `id()`。

## 5. 调试与其他

- `DebugScreenEntryList`：读取调试配置失败时保存默认配置。该配置在 options 目录，不是资源包 JSON。
- `Minecraft`、`LocalPlayer`、`ItemPickupParticle`、`IntegratedPlayerList`、`IntegratedServer` 等为常规内部重构。

## 6. 与资源格式的关系

67.0 的资源相关实际变化只有 `data/models` 的 shelf `particle` 槽与 `chain` 改名（见 [README.md](README.md#2-变更分类与红线-1214-判定)）；本文件列出的 Java 变化都不影响旧资源包的定义方式，不需要迁移。
