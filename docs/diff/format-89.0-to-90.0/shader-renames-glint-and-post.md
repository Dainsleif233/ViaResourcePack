# 改名、光效合并、采样外抽与被删的透明后处理

本文件记录 90.0 里除 OIT 主体之外、会影响旧资源包覆写的资源语义变化。OIT 本身的契约见
[oit-translucency.md](oit-translucency.md)。

## 1. 着色器改名（挪）

| 旧路径 | 新路径 | 内容 |
|--------|--------|------|
| `shaders/core/rendertype_clouds.vsh` | `shaders/core/clouds.vsh` | 逐字节相同（2,385 B） |
| `shaders/core/rendertype_clouds.fsh` | `shaders/core/clouds.fsh` | 259 → 626 B，接入 OIT |
| `shaders/core/rendertype_world_border.vsh` | `shaders/core/world_border.vsh` | 逐字节相同（325 B） |
| `shaders/core/rendertype_world_border.fsh` | `shaders/core/world_border.fsh` | 284 → 624 B，接入 OIT |

`RenderPipelines` 里的 `withVertexShader("core/rendertype_clouds")` 等已改为 `core/clouds` /
`core/world_border`，旧路径不再被任何管线引用。旧包里的同名文件是死文件，应搬到新路径（红线 13「挪」）；
目标已存在时删旧、不覆盖。

## 2. 被删的透明后处理

- `post_effect/transparency.json`（2,822 B）
- `shaders/post/transparency.fsh`（2,176 B）

90.0 的透明合成改由 OIT 的 `oit_composite.fsh`（新，946 B）完成，这两个文件没有消费者。值得注意的是
85.0 的 `Shader85Upgrades` 曾为反向 Z 调整过 `post/transparency.fsh` 的图层排序比较，所以旧包里的这份文件可能
已经被本项目改写过；90.0 起它无论如何都应删除（红线 13「删」），保留只会形成影子覆写。

## 3. 附目光效合并进 entity/item 着色器

89.0 的光效是独立的 RenderType（`GLINT`、`ENTITY_GLINT`、`ARMOR_ENTITY_GLINT`、
`GLINT_TRANSLUCENT`），用独立的 `core/glint* Shot` 程序绘制。90.0 把光效并进 `entity`/`item` 着色器的
`GLINT` 变体：

- vsh：新增 `#ifdef GLINT out vec2 texCoordGlint;`；`item.vsh` 在 `GLINT_SPECIAL` 下读新的顶点属性
  `in vec2 UV3`（新的 `DefaultVertexFormat.ENTITY_GLINT_SPECIAL`），`texCoordGlint` 经 `TextureMat` 变换；
- fsh：新增 `uniform sampler2D GlintSampler;`、`in vec2 texCoordGlint;`，颜色处理为
  `vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint); color.rgb += glintColor.rgb * glintColor.rgb;`
  （对应旧的 `BlendFunction.GLINT`），并在需要时 `color.a = max(color.a, GlintAlpha);`。

配套的 Java 侧：`RenderPipelines` 新增 `GLINT_SNIPPET`/`GLINT_SPECIAL_SNIPPET` 以及
`ARMOR_CUTOUT_NO_CULL_GLINT`、`ENTITY_SOLID_GLINT`、`ITEM_CUTOUT_GLINT(_SPECIAL)`、
`ITEM_TRANSLUCENT_GLINT(_SPECIAL)` 与 `OIT_ITEM_GLINT(_SPECIAL)`；`RenderTypes` 里旧的独立光效类型被
`PATTERNED_SHIELD_GLINT`、`TRIMMED_ARMOR_GLINT` 等取代；`BakedQuad.MaterialInfo` 增加
`itemGlintRenderType`/`itemGlintSpecialRenderType`，`Sheets` 为每个图集准备光效 RenderType。

旧包覆写的 `entity`/`item` 着色器不认识 `GLINT`，光效就不会被画出来（只是外观差异，不会编译失败）。
迁移需要成对处理 vsh 与 fsh，详见 [README.md](README.md) §6 的 P2。

## 4. 采样函数外抽

89.0 的 `terrain.fsh` 内联定义 `sampleNearest`（两个重载）与 `sampleRGSS`；90.0 把它们原样搬到新的
`include/texture_sampling.glsl`，`terrain.fsh` 改为 `#moj_import <minecraft:texture_sampling.glsl>`。
函数体逐字未变。旧包覆写的 `terrain.fsh` 自带这些定义，仍然自足；迁移时不要额外引入该 include，否则重复定义。
若包同时覆写了 `include/texture_sampling.glsl`（新文件），属于「增」，不在本节点处理。

## 5. 其他资产

- 新增 `textures/block/destroy_oit_stage_0..9.png`（10 张）：OIT 下的方块破坏叠加层，
  `ModelBakery.DESTROY_TYPES_OIT` 使用。属「增」，旧包不提供时用原版默认。
- 新增 `textures/block/shelf_mushroom_particle.png`，`shelf_mushroom` 的模型/物品定义与 4 张贴图同步调整
  （元素改名、UV 重排、display 变换、美术更新）。属原版自身的内容调整，旧包覆写按作者意图保留。
- `lang/en_us.json` +3 键、改 1 条：全是 OIT 开关与说明，不是资源语义。

## 6. 迁移判定

- **必须做**：§1 的改名、§2 的删除。
- **应做**：§3 的 OIT 骨架（与 [oit-translucency.md](oit-translucency.md) 同一套注入）；光效合并优先级较低。
- **不做**：§4 的 include（旧文件自足）、§5 的新增与美术更新。
