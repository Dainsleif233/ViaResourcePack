# 贴图、GUI sprite 与语言文件

## 1. pillar 侧面贴图（已实现）

旧 `purpur_pillar.json` / `quartz_pillar.json` 是 `cube_column`：`end` 用 `*_top`，`side` 用单张 `purpur_pillar.png` / `quartz_pillar.png`。88.0 后 `side` 改为 `*_side.png`，`end` 不变；horizontal 变体同样。也就是说旧单图**只服务侧面**，把它改名成 `*_side` 是等价迁移，不是把整柱拆成两张。

`BlockModelGenerators` 从 `COLUMN_ALT`/`COLUMN_HORIZONTAL_ALT` 改成 `COLUMN`/`COLUMN_HORIZONTAL`，并新增 `Variant.PILLAR` 与 `BlockFamilyProvider.pillar(Block)`（补丁 :155-156 删除旧调用，:164-173 新增 pillar()）。

当前实现（`ModernPackUpgrades` 88.0 分支）：

- `AliasFiles.texture` 复制 `purpur_pillar.png` → `purpur_pillar_side.png`、`quartz_pillar.png` → `quartz_pillar_side.png`，`.mcmeta` 作为同一个冲突单元一起复制；目标已占用时保留源文件并告警。
- `rewriteModelReferences(workspace, sprites, ...)` 改写所有命名空间 geometry 的 `textures` 值与 `items/*.json` 的引用。
- 测试：`ModernFormat88UpgradeTest` 覆盖带 `.mcmeta` 的复制与模型纹理引用改写。

## 2. friends GUI sprite（已实现：删）

- 旧 `FriendEntry` 用 `INVITE_SPRITE = friends/multiplayer/invite`、`JOIN_REQUEST_SPRITE = friends/multiplayer/join_request`；P2P 实现整块删除后这两个常量也没了。
- `friends/accept.png`、`friends/reject.png` 仍在 JAR 中，其它 friends 界面继续消费，**不能删**。
- 新增 `friends/send_request.png` 取代 `AddFriendWidget` 原来的 `icon/draft_report` 图标（`icon/draft_report` 文件仍在）。
- 处置：**删**（红线 13）。GUI sprite 由代码按 sprite id 引用，id 删除后文件不可能再被原版读取；先例是 35.0 删除 bundle 的 `gui/sprites/container/bundle/*`。86.1 记录的「贴图不删」针对按路径被模型、自定义图集或第三方模组引用的实体贴图，不适用于这里。
- 实现：88.0 分支的 `removeRetiredGuiSprites88` 按大小写折叠精确匹配删除两个 PNG 并告警（`textures/gui/sprites/friends/multiplayer/` 目录随之变空）。

## 3. 硫磺小立方贴图（不迁）

`sulfur_cube_outer_small.png`、`sulfur_cube_inner_small.png` 是幼年硫磺立方的新贴图；成年个体仍用 `sulfur_cube_outer.png` / `sulfur_cube_inner.png`。新路径属新内容，按红线 12 不补齐。副作用是作者对成年贴图的覆盖不再作用于幼年个体，但没有等价迁移手段（原版从未给幼年个体单独的旧路径）。

## 4. 语言文件（不需要迁移）

- `lang/en_us.json` 8,104 → 8,111 键：新增 7（`generator.minecraft.flat_all_dimensions`、5 条 small_sulfur_cube 字幕、`telemetry.property.server_session_id.title`），删除 0，修改 1（`options.sharePresence.limited.tooltip`）。
- `lang/deprecated.json`：removed 列表 358 → 378（P2P 相关键等），renamed 列表 145 → 146（`subtitles.entity.sulfur_cube.squish`）。
- 没有删除任何仍然有效的键，旧包语言文件无需迁移。

## 5. PostChain 提前编译（观察项）

```java
RenderPipeline pipeline = pipelineBuilder.build();
if (!RenderSystem.getDevice().precompilePipeline(pipeline).isValid()) {
   throw new CompilationException("Failed to compile post processing pipeline " + pipeline.getLocation());
}
```

以前后处理管线编译失败是惰性失败（在真正渲染时），88.0 起在 `PostChain` 构造期就抛 `CompilationException`。包内 `post_effect` 若引用无法编译的着色器，会在资源重载阶段直接失败。这是引擎行为变化，没有可静态迁移的动作（编译需要 GPU），保守做法是文档留痕，不做自动删除。

## 6. 汇总

| 变化 | 语义 | 当前实现 | 结论 |
|------|------|----------|------|
| pillar 侧面贴图 | 挪 + 改引用 | `AliasFiles.texture`（有测试） | 已实现 |
| friends/multiplayer 两个 sprite | 删 | `removeRetiredGuiSprites88` | 已实现 |
| sulfur `*_small.png` | 增 | 无 | 不迁 |
| 语言键 | 增 | 无 | 不需要 |
| PostChain 提前编译 | 引擎行为 | 无 | 观察项 |
