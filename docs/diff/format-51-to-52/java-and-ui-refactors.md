# Java 内部重构：51 → 52

143 个文件全部位于 `net/minecraft/client/`，全部是修改。以下路径省略公共前缀 `net/minecraft/client/`，分组互斥（23 + 35 + 21 + 13 + 5 + 14 + 23 + 9 = 143）。

## 1. 模型与图集加载（23）

`resources/model/`：`BakedModel`、`BlockModelRotation`、`BlockStateDefinitions`、`BlockStateModelLoader`、`DelegateBakedModel`、`MissingBlockModel`、`ModelBaker`、`ModelBakery`、`ModelDebugName`、`ModelDiscovery`、`ModelGroupCollector`、`ModelManager`、`ModelResourceLocation`、`ModelState`、`MultiPartBakedModel`、`QuadCollection`、`ResolvableModel`、`ResolvedModel`、`SimpleBakedModel`、`SpriteGetter`、`UnbakedGeometry`、`UnbakedModel`、`WeightedBakedModel`。

要点：`ModelDiscovery` 的「发现模型依赖」与 `ModelBakery`/`ModelManager` 的烘焙改为并行；`ResolvedModel`（新文件 +131）与 `QuadCollection`（+122）承载解析后的模型和四边形集合；`SimpleBakedModel` 删除 179 行、`DelegateBakedModel` 删除 48 行。资源路径、`items/*.json` 与模型 JSON 的 codec 不变。

## 2. 方块 / 物品模型与烘焙（35）

- `renderer/block/model/`：`BakedQuad`、`BlockElement`、`BlockElementFace`、`BlockFaceUV`、`BlockModel`、`BlockModelDefinition`、`BlockStateModel`、`FaceBakery`、`ItemModelGenerator`、`ItemTransform`、`MultiVariant`、`SimpleModelWrapper`、`SimpleUnbakedGeometry`、`TextureSlots`、`UnbakedBlockStateModel`、`Variant`、`VariantMutator`、`multipart/{AndCondition,CombinedCondition,Condition,KeyValueCondition,MultiPart,OrCondition,Selector}`。
- `renderer/item/`：`BlockModelWrapper`、`ItemModel`、`ItemModelResolver`、`ItemStackRenderState`、`MissingItemModel`、`ModelRenderProperties`、`SpecialModelWrapper`。
- `renderer/block/`：`BlockModelShaper`、`BlockRenderDispatcher`、`LiquidBlockRenderer`、`ModelBlockRenderer`。

要点：`BlockModel`/`BlockElementFace`/`MultiVariant`/`Variant` 的 codec 重写见 [block-models-and-blockstates.md](block-models-and-blockstates.md)；`BakedModel` 在渲染侧被 `BlockStateModel` / `BlockStateModel` 系列接口取代，实体与方块渲染器随之改名。

## 3. 渲染管线、着色器与后处理（21）

`renderer/`：`CompiledShaderProgram`、`CoreShaders`、`DepthTestFunction`、`GameRenderer`、`LightTexture`、`PostChain`、`PostChainConfig`、`PostPass`、`RenderPipelines`、`RenderStateShard`、`RenderType`、`ShaderDefines`、`ShaderManager`、`ShaderProgram`、`ShaderProgramConfig`、`SkyRenderer`、`WorldBorderRenderer`、`CloudRenderer`、`ItemInHandRenderer`、`LevelRenderer`、`CubeMap`。

要点：

- `RenderPipelines` 新增 738 行：所有核心渲染管线改为代码构建；`CoreShaders`（−90）与 `ShaderProgramConfig`（−54）被删除，`ShaderManager` 不再读取 `shaders/**.json`。
- `RenderType` 从「按名字查 shader / 状态组合」改为持有 `RenderPipeline`（+256/−706）；`RenderStateShard` 同步大幅收敛（+7/−349）。
- `PostChain`/`PostChainConfig`/`PostPass` 的 schema 与装配变化见 [post-effect-and-shaders.md](post-effect-and-shaders.md)。

## 4. 纹理与精灵上传（13）

`renderer/texture/`：`AbstractTexture`、`DynamicTexture`、`OverlayTexture`、`ReloadableTexture`、`SkinTextureDownloader`、`SpriteContents`、`SpriteLoader`、`SpriteTicker`、`TextureAtlas`、`TextureAtlasSprite`、`TextureManager`；另有 `resources/MapTextureManager`、`renderer/blockentity/VaultRenderer`。

要点：上传接口统一为 `GpuTexture`（`gpuTexture.write(...)`），`SpriteLoader` 的 stitch 算法与图集配置不变；`BitmapProvider`/`UnihexProvider` 只改上传调用，provider JSON 码不变。

## 5. 数据生成器（14）

`data/models/`：`BlockModelGenerators`、`ModelProvider`；`data/models/blockstates/`：`BlockModelDefinitionGenerator`、`BlockStateGenerator`、`Condition`、`ConditionBuilder`、`MultiPartGenerator`、`MultiVariantGenerator`、`PropertyDispatch`、`PropertyValueList`、`Selector`、`Variant`、`VariantProperties`、`VariantProperty`。

要点：这是开发者侧的数据生成代码，不参与客户端读取资源包。`BlockModelGenerators`（+1659/−3143）与 `PropertyDispatch`（+91/−186）的改动最大，配合新的 `MultiVariant`/`Quadrant` API。

## 6. 字体、实体渲染、粒子、玩家与网络、GUI、入口（5 + 23 + 9）

- 字体（5）：`gui/font/{FontSet,FontTexture,glyphs/SpecialGlyphs,providers/BitmapProvider,providers/UnihexProvider}`：仅 GPU 上传 API 调整。
- 实体渲染、粒子、玩家与网络（23）：
  - `model/`：`ArmorStandModel`、`ArmorStandArmorModel`、`ColdCowModel`；
  - `particle/`：`BreakingItemParticle`、`FireflyParticle`；
  - `player/LocalPlayer`；
  - `renderer/entity/`：`AbstractMinecartRenderer`、`ItemEntityRenderer`、`ItemFrameRenderer`、`ItemRenderer`、`LivingEntityRenderer`、`SheepRenderer`、`layers/{MushroomCowMushroomLayer,SheepWoolLayer,SnowGolemHeadLayer}`、`player/PlayerRenderer`、`state/{ArmedEntityRenderState,HoldingEntityRenderState}`；
  - `multiplayer/`：`ClientChunkCache`、`ClientPacketListener`、`ServerData`、`chat/ChatListener`、`chat/report/ReportEnvironment`（版本锚点）。
- GUI 与入口（9）：`gui/{GuiGraphics,components/DebugScreenOverlay,screens/FaviconTexture,screens/inventory/TestInstanceBlockEditScreen,screens/packs/PackSelectionScreen}`、`Minecraft`、`Options`、`Screenshot`、`main/Main`。

## 7. 结论

除 `post_effect` 的 schema 外，52 没有改变资源包的读取格式：模型、blockstate、图集、字体 provider、物品模型都保持原有路径与 JSON 字段。143 个 Java 文件的重构是渲染管线代码化与模型加载并行化的结果，对资源包迁移不需要额外规则。
