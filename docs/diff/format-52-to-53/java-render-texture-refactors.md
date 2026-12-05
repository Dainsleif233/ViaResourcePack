# Java 与渲染重构（52 → 53）

> 本边界 24 个文件里除出生蛋/羊毛/落叶堆/干叶颜色外，其余都是引擎内部改动。逐项说明它们为什么不构成资源包语义变化。行号指 `refer/diff/52-53.patch`。

## 1 截图（Screenshot / GameRenderer / Minecraft）

- `Screenshot.takeScreenshot(RenderTarget)` 返回 `NativeImage` 的同步实现改为 `takeScreenshot(RenderTarget, Consumer<NativeImage>)`（:185）：用 `GpuBuffer`（`PIXEL_PACK`，`STATIC_READ`）承接 `GpuTexture.copyToBuffer`，再从 `ReadView` 逐像素读 int、ABGR 写回 `NativeImage`（:185 起，至 :217 的 getFile 之前）。失败时抛 `"Tried to capture screenshot of an incomplete framebuffer"`。
- `grab(...)` 改成 consumer 形式，保存仍走 `Util.ioPool()`（:122-126 入口）；`GameRenderer.takeAutoScreenshot` 同步改（:623-625）。
- `Minecraft.grabHugeScreenshot`（:47 起整段删除）与 `Screenshot` 的 TGA 分块写入器（构造函数、addRegion、saveRow、close 整段删除）一并移除：超大截图功能退役，F2 普通截图保留。
- 无资源路径、无 JSON 字段，旧包不受影响。

## 2 纹理与字体生命周期

- `AbstractTexture.getId()/releaseId()` 删除（:839-852），`close()` 现在自己关闭并置空 GPU 纹理（:860）；`TextureManager.releaseTexture` 不再调用 `releaseId`（:888）。
- `TextureAtlas.dumpContents` 与 `FontTexture.dumpContents` 改用 `GpuTexture` 与新的 `TextureUtil.writeAsPNG(...)` 签名（:523-524、:875-876）；这些只在调试转储时执行。
- `FontSet.resetTextures` 不再逐个 `close`，只清空列表（:495-508）。
- 无资源路径或资源定义变化。

## 3 渲染管线与游戏循环

- `RenderPipelines` 的 `outline` snippet 与 `POST_PROCESSING_SNIPPET` 增加 `.withDepthWrite(false)`（:645、:650）。
- `GameRenderer` 删除 `DEPTH_BUFFER_DEBUG` 常量与后处理前的 `disableBlend/disableDepthTest`（:606、:614-615）。
- `Minecraft` 的渲染 profiler 增加 `gpuAsync` 段并调用 `RenderSystem.executePendingTasks()`（:32-41）。
- 都是引擎内部状态，不涉及资源文件。

## 4 实体渲染

- 羊：`SheepWoolUndercoatLayer` 新增（:755 起）、`SheepRenderer` 注册（:669）、`SheepWoolLayer` 改读 wool（:718-750）、jeb 染色移入 `SheepRenderState`（:811-829）、`ModelLayers` 增加两层（:547-548）。资源侧判定见 [spawn-eggs-and-sheep.md](spawn-eggs-and-sheep.md) §2。
- 狼：`WolfRenderer` 只是 `net.minecraft.world.entity.animal.Wolf` → `...animal.wolf.Wolf` 的包移动（:681）。
- 装备：`EquipmentLayerRenderer` 不再先判 `ItemTags.DYEABLE`，直接 `DyedItemColor.getOrDefault(itemStack, 0)`（:700-701）；这是染色行为收敛，不涉及装备定义或贴图路径。
- `BlockColors/BiomeColors/ClientLevel` 的干叶色接线见 [leaf-litter-and-dry-foliage.md](leaf-litter-and-dry-foliage.md) §2-§3。

## 5 数据生成器（开发期工具）

- `ItemModelGenerators`：删除 `generateSpawnEgg`，81 个出生蛋改为 `generateFlatItem(..., ModelTemplates.FLAT_ITEM)`（:312-405）。
- `BlockModelGenerators`：落叶堆物品模型改用 `registerSimpleFlatItemModel(block.asItem())`（:300）。

这两处只影响 Mojang 自己的资源生成流程；客户端 JAR 的 `assets/**` 才是可迁移的事实来源（见 §1.1）。
