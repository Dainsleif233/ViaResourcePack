# 引擎侧重构：91.0 → 92.0

91.0 → 92.0 的 90 个 Java 文件里，除 OIT 着色器契约（见 [oit-shader-contract.md](oit-shader-contract.md)）之外没有改变任何资源文件的路径、字段或 schema。本文记录与资源加载沾边、需要判定「是否要迁移」的几组改动，以及判定依据。

## 1. MipmappedTexture 与 forcefield 贴图

92.0 新增 `net/minecraft/client/renderer/texture/MipmappedTexture.java`（60 行），并把 `ReloadableTexture.apply` 里的采样器设置抽成可覆写的 `protected void setSampler(TextureContents)`（补丁 :5088、:5095）；默认实现与原逻辑相同（`clamp ? CLAMP_TO_EDGE : REPEAT`，blur 决定 min/mag 线性或最近，mipmap = false）。

`MipmappedTexture` 覆写为：

- `loadContents`：仍走 `TextureContents.load(resourceManager, resourceId())`，即作者 PNG 与 `.mcmeta` 的 `texture.blur/clamp` 照样生效。
- `setSampler`：地址模式由 `clamp` 决定；`minFilter` 恒 `LINEAR`；`magFilter` 由 `blur` 决定；mipmap 打开。
- `doLoad`：`MipmapGenerator.generateMipLevels(..., MipmapStrategy.AUTO, ...)` 生成 mip，纹理格式 `RGBA8_UNORM`。
- `clampMipLevel`：`min(maxMipLevel, log2(min(min(width, height), lowestOneBit(width), lowestOneBit(height))))`，因此非 2 的幂尺寸也不会越界。

`WorldBorderRenderer` 在构造时注册 `new MipmappedTexture(FORCEFIELD_LOCATION, 4)`（补丁 :4452，常量 `FORCEFIELD_MIP_LEVEL = 4` 在 :4443）。贴图路径仍是 `textures/misc/forcefield.png`，作者覆写继续按原名生效；mip 是引擎在加载后生成的，资源包里没有任何文件需要改。同一补丁还给世界边界几何加了 0.01 的渲染偏移（记录的边界值不变），属于防 z-fighting 的引擎修正。

**判定：B 类引擎侧变化，无需迁移。**

## 2. 后处理对象化与深度一致性

- `GameRenderer.appliedPostEffects` 由 `List<Identifier>` 改为 `List<PostChain>`（补丁 :3354-3355）；`PostChain` 新增 `id` 字段与 `id()` 访问器（:4099）；调试读取处改为 `map(PostChain::id)`（:3379-3380）。
- `preparePostEffects()` 在 `renderLevel` 之前执行，`applyPostEffects()` 在之后执行。
- `hud3DTarget`（`D32_FLOAT`，:3346/:3363）承接 3D HUD 深度；有后处理时 `render3dHud` 用它的深度，并通过 `RenderPipelines.INTEGRATE_DEPTH` 合回主深度。
- `always_on_top_depth`（:3845）与 `depth_bounds_copy`（:3831）是新的内部渲染目标；`executeDepthBoundsCull()`（:4025-4039）用 `OIT_DEPTH_BOUNDS_CULL` 在深度边界阶段之后剔除。

这些改变的是渲染目标与管线组织，不读取资源包的新路径。本边界 `shaders/post/` 与 `post_effect/` 没有任何资产变化。

**判定：引擎内部，无需迁移。**

## 3. OIT 管线集合收敛

补丁 :4145 起删除 `OIT_OPAQUE_PARTS_THRESHOLD_SNIPPET`，并删除 8 个 `*_OPAQUE_PARTS` 管线（`ENTITY_TRANSLUCENT`、`ENTITY_TRANSLUCENT_EMISSIVE`、`ENTITY_TRANSLUCENT_CULL`、`BREEZE_WIND`、`EYES`、`ITEM_TRANSLUCENT`、`ITEM_TRANSLUCENT_GLINT`、`ITEM_TRANSLUCENT_GLINT_SPECIAL`）。`RenderSetup`、`PreparedRenderType`、`RenderType` 同步删除 `opaquePartsPipeline` 字段与 `bothSolidAndTranslucent()`，`hasBlending` 改为构造时缓存（:4834、:4845）。

管线名是 Java 内部标识，资源包不引用它；本边界也没有删除任何着色器文件（assets 删除数为 0）。

**判定：引擎内部，无需迁移。**

## 4. 提交节点与物品四边形

新增 `ItemQuads` record（`all` / `solid` / `translucent`），按 `quad.materialInfo().itemRenderType().hasBlending()` 分组；`ItemStackRenderState.LayerRenderState` 的四边形容器由 `List<BakedQuad>` 改为 `ItemQuads`，`CuboidItemModelWrapper` 与 `MissingItemModel` 同步。

**判定：物品模型渲染内部的分组优化，不改变模型 JSON 或贴图路径，无需迁移。**

## 5. 粒子、告示牌、GUI、输入与调试

- **粒子**：`ParticleResources` 的 SOUL 注册从 `SoulParticle.Provider` 换成 `EmissiveRisingParticle.Provider`（补丁 :3106-3107）；SCULK_SOUL 那行文本不变，但它引用的 `EmissiveProvider` 随 `SoulParticle` 删除而归属新的 `EmissiveRisingParticle`（`RisingParticle` 子类）。粒子 id 与 sprite 集不变，`particles/*.json` 在本边界没有任何变化。
- **告示牌**：`boolean isFrontText` 改为 `SignTextSlot.FRONT/BACK`；`textures/gui/signs/<wood>.png` 与 `textures/gui/hanging_signs/<wood>.png` 的拼法不变。`AbstractSignRenderer` 另把固定四行的循环改为按 `formattedLines.length`。
- **GUI 与输入**：`Gui`、`Hud`、`WinScreen`、`Options`、`EditBox`、`MultiLineEditBox`、`IMEPreeditOverlay`、`KeyboardHandler`、`MouseHandler`、`KeyEvent`、`PreeditEvent`、`InputQuirks`、`InputWithModifiers`、`DebugScreenOverlay`、`DebugEntry*`、`DebugOptionsScreen` 等是输入法/键位/调试界面的重构；新增 `options.debugGuiScale` 等语言键属于新内容（红线 12，不补齐）。
- **实体模型**：`DrownedModel` 只是新增 `ArmPose.THROW_TRIDENT` 时手臂抬起的角度，不涉及模型 JSON 或贴图。
- **多人/玩家/相机**：`ClientLevel`、`ClientPacketListener`、`ClientConfigurationPacketListenerImpl`、`MultiPlayerGameMode`、`LocalPlayer`、`Camera` 是状态提取与网络处理重构。

## 6. 影响判定汇总

| 变化 | 资源包是否需要动作 | 依据 |
|------|--------------------|------|
| forcefield 改为 MipmappedTexture | 否 | 路径与 `.mcmeta` 读取方式不变，mip 由引擎生成 |
| 后处理对象化、3D HUD 深度、深度边界剔除 | 否 | 渲染目标与管线内部变化；`post_effect` JSON 无 schema 变化 |
| OIT `*_OPAQUE_PARTS` 管线删除 | 否 | 管线名不被资源包引用；无着色器文件删除 |
| `ItemQuads` 分组 | 否 | 物品模型渲染内部 |
| SOUL 粒子类替换 | 否 | 粒子 id 与 sprite 集不变，`particles/*.json` 不变 |
| `SignTextSlot` | 否 | GUI 贴图路径不变 |
| 输入法/键位/调试界面重构 | 否 | 无资源文件语义 |
| `lang/en_us.json` +7 / −0 / 32 改 | 否 | 没有删除键 |
