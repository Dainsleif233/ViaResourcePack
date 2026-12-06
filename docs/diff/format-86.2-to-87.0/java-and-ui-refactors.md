# Java 与资源加载侧的重构（86.2 → 87.0）

本文只记录与资源包加载、模型烘焙、图集和界面渲染相关的部分；好友/P2P 功能只作分组说明。

## 1 文件分组

143 个 Java 文件全部在 net/minecraft/client/**（102 改 + 36 增 + 5 删）：

| 分组 | 数量 | 性质 |
|------|------|------|
| gui/screens | 27 | 好友/P2P 界面、MultiplayerOptionsScreen、SignEditScreen、PauseScreen 等 |
| gui/components | 21 | FriendsButton、PlayerFaceWidget、MenuTabBar、FriendToast、SpriteIconButton、TabNavigationBar 等 |
| multiplayer/p2p | 11 | 新增 P2P 信令、WebRTC 握手与客户端 |
| resources/model | 7 | MaterialBaker、ModelManager、ModelBakery、SimpleModelWrapper、几何体 |
| gui/layouts | 6 | 菜单布局调整 |
| renderer/block | 6 | BlockStateModel 一族接口收窄 |
| renderer/blockentity | 4 | 告示牌渲染器只画文字 |
| renderer/special | 4 | 删除 standing/hanging sign 特殊渲染器 |
| data/models | 3 | BlockModelGenerators / ItemModelGenerators / ModelTemplates 的数据生成 |
| gui/render | 3 | GuiSignRenderer 删除、GuiItemAtlas |
| network/webrtc | 3 | 新增 |
| renderer/texture | 3 | TextureAtlas、AbstractTexture、SpriteContents |
| model/geom | 2 | 告示牌模型层删除 |
| renderer/rendertype | 2 | PreparedRenderType、RenderTypes |
| resources/language | 2 | I18n、LanguageManager |

## 2 告示牌（详见 [sign-models-and-textures.md](sign-models-and-textures.md)）

- `StandingSignRenderer` / `HangingSignRenderer` / `AbstractSignRenderer` 删除模型与精灵相关代码，只保留文字渲染。
- `ModelLayers`、`LayerDefinitions` 删除告示牌模型层。
- `SpecialModelRenderers` 注销 standing_sign / hanging_sign；`StandingSignSpecialRenderer`、`HangingSignSpecialRenderer`、`GuiSignRenderer`、`GuiSignRenderState` 删除。
- `SignEditScreen` 改为 blit `textures/gui/signs/<wood>.png`。
- `BlockModelGenerators` 生成 182 个告示牌方块模型与对应的 blockstate 分派。

## 3 模型烘焙与图集（内部重构）

- `MaterialBaker` 从接口改为抽象类：内部缓存 `ConcurrentHashMap<Material, Baked>`，统一收集缺失贴图/缺失引用并在 `logMissingTextures()` 里输出 `"Missing textures in model {}:\n{}"`、`"Missing texture references in model {}:\n{}"`；`bakeForAtlas(Material, Preparations)` 供子类复用。
- `ModelManager` 拆成 `CombinedBlockItemMaterialBaker`（方块 + 物品图集）与 `BlockOnlyMaterialBaker`（只查方块图集，用于 `FluidStateModelSet.bake`），并分别记录缺失贴图。
- `TextureAtlas` 把 `close()` 拆成 `releaseTextures()` 与资源释放；动画精灵的 UBO 只在有动画精灵时创建；`draw(0, 6)` 改为 `draw(6, 1, 0, 0)` 并补 `RenderSystem.bindDefaultUniforms`。`AbstractTexture`、`SpriteContents` 只有小改动。
- `BlockStateModel`、`BlockStateModelPart`、`SingleVariant`、`WeightedVariants`、`MultiPartModel` 的接口签名收窄（收集部件时传入更少的上下文），不改变 blockstate JSON 的 schema。
- `GuiItemAtlas`、`GuiRenderer`、`PreparedRenderType`、`RenderTypes` 是渲染管线内部调整。

结论：这些改动都不改变资源包的路径、JSON 字段或贴图组织方式，旧包不需要为它们做迁移。

## 4 语言 API

- `I18n` 删除 `setLanguage` 与 `exists`，直接读 `Language.getInstance()`；`LanguageManager` 随之少一行。语言文件格式（`assets/<ns>/lang/<code>.json`）不变。

## 5 好友 / P2P / WebRTC（新功能）

- 新增 `PresenceSharing`、friends 界面（`FriendsOverlayScreen`、`FriendsTab`、`PendingTab`、`FriendEntry`、`AddFriendWidget` 等）、`MultiplayerOptionsScreen`（取代 `ShareToLanScreen`）、`P2PConnectScreen`、`p2p` 信令包与 `network/webrtc` 握手。
- 配套资源都是新增：25 张 friends 界面贴图、暂停菜单图标、相关语言键。
- 与资源包格式无关；旧包没有这些内容，按红线 12 不处理。

## 6 其他

- `texts/splashes.txt`、`texts/credits.json` 的文案变化不涉及迁移。
- 官方日志提到主菜单全景图更新，但本边界的资产差分里没有任何 panorama 文件变化（可能落在别的快照边界）。
