# Java 与渲染重构：93.0

## 1. 范围

补丁 `refer/diff/92.0-93.0.patch` 的 42 个文件全部在 `net/minecraft/client/`，按目录分组：`renderer` 22、`model` 10、`multiplayer` 5、`gui` 4、根目录 1（`SectionUpdateTracker.java`）。

这些改动没有一处新增或删除资源包 JSON 的字段：全补丁 `fieldOf(` / `Codec<` 的命中数为 0。资源包层面唯一可见的变化在着色器与语言文件（见 [README.md](README.md) 与 [shader-abi.md](shader-abi.md)）。

## 2. 渲染与绑定 API

- **绑定布局更名**：`BindGroupLayouts`（补丁 `:816` 起）把 `withSampler("Sampler0")` 改为 `withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)`；`PostChain` 的 sampler 输入同样改用 `withUniform`。这是把「采样器」统一为「uniform 类型」的改名，不改变着色器里声明的名字。
- **绘制调用**：`PostPass`（`:1410`）的 `renderPass.bindTexture(...)` 改为 `renderPass.setUniform(...)`，并把原来的 try-with-resources 展开成显式 `try/finally`。
- **资源管理**：`GuiRenderer`、`CubeMap`、`GameRenderer`、`LevelRenderer`、`SkyRenderer`、`TextureAtlas`、`SpriteContents` 等处大量把 try-with-resources 改为显式 `try/finally`，目的是让某些资源在更晚的时点关闭，而不是在作用域结束时立即关闭。
- **OIT 管线**：`RenderPipelines`（`:1490`）中 `OIT_TRANSLUCENT_BLOCK` 改用 `GENERIC_BLOCKS_SNIPPET` 并在 accumulate 上绑定 `SAMPLER2`；`OIT_ITEM_GLINT` 把 `GLINT_SNIPPET` 移入 accumulate；新增 `LINES_TRANSLUCENT_NO_DEPTH_WRITE`；`SECONDARY_BLOCK_OUTLINE` 改为默认渲染状态并删除 `OIT_SECONDARY_BLOCK_OUTLINE`。

## 3. 模型与实体

- `AnimationUtils` 的僵尸手臂动画、`HumanoidModel`（94 行）、`DrownedModel`、`EnderDragonModel` 等被重构为更小的辅助方法或新的姿势计算方式。
- 这类重构只影响内置模型，不改变资源包中 `models/**` 的 JSON schema，也不改变实体贴图的 UV 约定。

## 4. 网络、界面与其它

- `ClientPacketListener` 大量改用 record 访问器，并对可能为空的字段显式处理 `Optional`。
- `FontManager` 增加 `anyGlyphs` / `nonFishyGlyphs` 的失效逻辑。
- `SectionUpdateTracker` 修复了 `sectionNode` 未赋值的缺陷。
- `SmithingScreen.updateForTopItem` 多传一个 `level` 参数。

## 5. 与资源包格式的关系

- 没有 `Codec` 字段增删，也没有加载器读取新字段：92.0 合法的资源包 JSON 在 93.0 仍然合法。
- 唯一会硬失败的是着色器 ABI（`#moj_import`、缺 `layout(location)`、include 的 `#version`、`gl_VertexID`），已在 [shader-abi.md](shader-abi.md) 展开。
- 语言文件只是观察项，没有键被删除。
