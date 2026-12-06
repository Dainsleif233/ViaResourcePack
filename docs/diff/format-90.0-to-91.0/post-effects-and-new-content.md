# 后处理重构与 91.0 新增内容

## 1. 后处理系统重构

补丁（`GameRenderer.java` 1796-、`ShaderManager.java` 2514-、`Minecraft.java`、`LevelRenderer.java`）把「单个 postEffectId」改成「效果列表」：

- `GameRenderer` 新增 `requestedPostEffects` / `appliedPostEffects` / `failedPostEffects` 三张表，以及常驻的
  `public static Identifier END_OF_FRAME_POST_EFFECT = Identifier.withDefaultNamespace("end_of_frame")`。
- 每帧重建请求列表：`end_of_frame` 永远第一个；随后是玩家通过 `/posteffect`（`ClientboundPostEffectsPacket` → `LocalPlayer.setActivePostEffects`）获得的效果；最后是旁观实体效果（`creeper`/`spider`/`invert`，由原来的 `setPostEffect` 改名而来）。
- `ShaderManager.loadPostChain` 对不存在的 id 从抛 `CompilationException("Could not find post chain with id: ...")` 改为返回 `null` 并告警（`end_of_frame` 例外，静默）；失败的效果记入 `failedPostEffects`，资源重载时通过 `GameRenderer.createReloadListener()` 清空。
- 新增 `ShaderManager.getAvailablePostEffects()` / `ClientSuggestionProvider.getAvailablePostEffects()`，供命令补全。
- F3 调试项 `post_effect` 改名为 `post_effects`（`DebugScreenEntries`），显示所有已应用效果。

**对资源包的影响**：`post_effect` JSON 的路径、字段与加载方式都没有变化（`PostChainConfig` 不在补丁里）。`end_of_frame` 是一个新的扩展点：**原版并不提供这个文件**（JAR 差分里没有新增 `post_effect/end_of_frame.json`），任何资源包只要定义了它，就会在所有其它效果之前被应用，且 `/posteffect` 无法禁用；多个包同时定义时取最后一个。这是新增能力，按红线 12 不迁移、也不需要迁移。

## 2. 新增内容（红线 12：不补齐）

JAR 差分（26.3-snapshot-2 → 26.3-snapshot-3）新增 71 个文件，全部属于新内容：

| 内容 | 资源 |
|------|------|
| cushion 实体 | `textures/entity/cushion/<16 色>_cushion.png`（`CushionRenderer` 用 `textures/entity/cushion/ + color.getName() + "_cushion.png"`，缺省 `white_cushion.png`）、`CushionModel`（`LayerDefinition.create(mesh, 64, 64)`，一个 `texOffs(0, 0).addBox(-31, -4, -1, 16, 4, 16, new CubeDeformation(-0.005F))`）、`ModelLayers.CUSHION` |
| cushion 物品 | `items/<color>_cushion.json` 16、`models/item/<color>_cushion.json` 16、`textures/item/<color>_cushion.png` 16 |
| straw bed | `blockstates/straw_bed.json`、`models/block/straw_bed_{head,foot}.json`、`textures/block/straw_bed.png`、`straw_bed_particle.png`、`straw_bed_head.json`（动画边车）、`items/straw_bed.json` |
| 语言 | `en_us.json` 新增 47 键（cushion/straw bed/posteffect 命令/mount.sit 等），0 删除，11 个值只是文案调整 |

## 3. light 物品：既有模型的「删」

`items/light.json` 从单一 `minecraft:item/light` 模型改成按 `minecraft:block_state` 的 `level` 属性选择 `item/light_00..15`（fallback `item/light_15`）。`item/light_00..15` 模型在 90.0 就已存在；91.0 删除的是：

- `assets/minecraft/models/item/light.json`（`parent: item/generated` + `layer0: item/light`）
- `assets/minecraft/textures/item/light.png`

在 90.0 的 JAR 里，这两个文件只被彼此和 `items/light.json` 引用；91.0 的 JAR 里已无任何引用。

**迁移判定**：包内若覆写了这两个文件，91.0 之后没有消费者（红线 13「删」）。单张贴图无法等价拆成 16 个等级的贴图，不能猜测复制到 `light_00..15`（那会覆盖原版的亮度分级）。但删除前必须确认包内没有其它模型/物品定义仍引用 `minecraft:item/light`（作者可能自带 `items/light.json` 覆写），有引用则保留。当前实现未处理，方案见 [README.md](README.md) §4.2 的 P1。

## 4. 当前实现

| 项 | 现状 |
|----|------|
| `end_of_frame` / 后处理列表 | 无需迁移（JSON 格式未变） |
| cushion / straw bed / 语言键 | 无需迁移（红线 12） |
| `item/light` 无消费者清理 | **未实现** |
