# 渲染器与内部重构（格式 77.0）

> 证据：`refer/diff/76.0-77.0.patch` 的字符串字面量多重集差分（旧侧 = 上下文 + 删除行，新侧 = 上下文 + 新增行）。除实体贴图路径、模型部件名和内部层 id 外，没有字符串字面量被新增、删除或改变。

## 1 GUI

- `Screen.java`：叙述输出重构（`USAGE_NARRATION` 改名为 `SCREEN_USAGE_NARRATION`，导航叙述改成 `else if` 分支）；翻译键 `narrator.screen.usage` 本身不变。
- `EnchantmentScreen.java`：`ENCHANTING_BOOK_LOCATION` 从 `textures/entity/enchanting_table_book.png` 移到 `textures/entity/enchantment/enchanting_table_book.png`，是补丁里唯一一个不属于实体渲染器的贴图路径变化。
- `DebugScreenOverlay.java`、`debug/DebugEntryPosition.java`：调试信息内部调整。

## 2 方块实体渲染器

`AbstractEndPortalRenderer`、`BeaconRenderer`、`EnchantTableRenderer`、`TheEndGatewayRenderer`：渲染状态化内部调整。它们引用的贴图路径改名记录在 [entity-texture-moves.md](entity-texture-moves.md)（end_portal、beacon_beam、end_gateway_beam 等）。

## 3 实体渲染器与 layer

- 40 个左右的实体 Renderer 只是把贴图常量换到新路径，没有逻辑语义变化。
- `WolfArmorLayer`、`CatCollarLayer`、`WolfCollarLayer`、`PhantomEyesLayer`、`SpiderEyesLayer`、`SpinAttackEffectLayer`、`TridentModel`、`SpearAnimations` 为内部调整，没有资源路径变化。

## 4 核心渲染与 multiplayer

`LevelRenderer`、`SectionOcclusionGraph`、`state/LevelRenderState`、`ClientChunkCache`、`ClientLevel`、`ClientPacketListener`、`color/BlockTintCache`：纯内部重构，没有资源包语义。

## 5 ModelBakery

`resources/model/ModelBakery.java`：banner/shield 基础贴图路径移动（`entity/banner_base` → `entity/banner/banner_base`、`entity/shield_base` → `entity/shield/shield_base`、`entity/shield_base_nopattern` → `entity/shield/shield_base_nopattern`），已计入映射表。

## 6 结论

补丁里没有 JSON Schema、atlas 定义或 pack.mcmeta 相关代码变化；对资源包而言只有实体贴图的「挪」和兔子的「改」。
