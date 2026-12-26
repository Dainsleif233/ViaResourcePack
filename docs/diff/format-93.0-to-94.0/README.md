# 格式 93.0 → 94.0 源码级变更分析

> 边界：`93.0` = 26.3-snapshot-5，`94.0` = 26.3-snapshot-6（[modern-pack-formats.md](../../research/modern-pack-formats.md)）。
> 证据：`refer/diff/93.0-94.0.patch`，并用两端客户端 JAR 逐条目复核 `assets/`、`post_effect/` 与 class 集合。

## 0. 结论先行

本节点只有两类真正会打破旧资源包的内容契约：

1. **着色器 uniform 块重排与拆分**：`DynamicTransforms` 的 `TextureMat` 提前到 `ColorModulator` 之前，`Globals` 的成员整体重排，`ChunkSection` 拆成「位置 + 可见度」并新增 `TerrainUniform`（`ModelViewMat` + `TextureSize`）。
2. **装备 trim 覆盖的 schema 变更**：`equipment/*.json` 的 `trim_palette_replacements`（调色板映射）被 `trim_overrides`（按材质或图案谓词匹配的有序覆盖列表）取代。

当前实现：装备与着色器两部分都已实现（`ModernPackUpgrades.migrateEquipmentTrimOverrides` 与 `Shader94Upgrades`，挂在 94.0 分支），并有 `ModernFormat94UpgradeTest` 覆盖。详见 §5、§6。

## 1. 边界与证据

| 项目 | 93.0（26.3-snapshot-5） | 94.0（26.3-snapshot-6） |
| --- | --- | --- |
| 客户端 JAR sha1 | `0cda4b16710f5b42e532b20ed9b8965c105e77a8` | `29d988294f7cefb55e0f8e089462c41de0b5e957` |
| 客户端 JAR 大小 | 40,715,483 B | 40,837,309 B |
| `pack_version` | `{ "resource": 93.0, "data": 112.0 }` | `{ "resource": 94.0, "data": 113.0 }` |
| `world_version` | 5004 | 5005 |
| `protocol_version` | 1073742151 | 1073742152 |
| `build_time` | 2026-07-21T11:43:39Z | 2026-07-28T12:23:41Z |
| `assets/` 条目 | 11,397 | 11,398 |
| class 条目 | 10,532 | 10,564 |

补丁本身：**46 个文件**（37 修改 + 4 新增 + 5 删除）、124 个 hunk、`+1,913 / −1,069` 行，全部在 `net/minecraft/client/`。

> 注意：`pack_version` 在客户端 JAR 内的 `version.json`，piston-meta 的版本 JSON 不含它；格式号一律以 JAR 内为准。

## 2. 补丁在改什么

| 主题 | 代表文件（+ / −） | 摘要 |
| --- | --- | --- |
| 地形多绘制 | `LevelRenderer` 205/69、`ChunkSectionsToRender` 144/29、`DynamicGpuData` 150/0（新）、`DynamicGpuDataStorage` 264/0（新）、`DynamicUniforms` 0/83（删）、`DynamicUniformStorage` 0/152（删）、`RenderPipelines` 60/2、`ChunkSectionLayer` 8/6 | 区块渲染改走间接绘制命令；`ChunkSection` UBO 缩成位置 + 可见度，`ModelViewMat`/`TextureSize` 移到新的 `TerrainUniform`；新增 `MULTIDRAW_TERRAIN` 管线与对应顶点属性 |
| 世界/多人选项合并 | `gui/screens/WorldOptionsScreen` 598/0（新）、`MultiplayerOptionsScreen` 0/289（删）、`options/WorldOptionsScreen` 0/146（删）、`DifficultyButtons` 0/77（删）、`VideoSettingsScreen` 55/52、`OptionsScreen` 4/24 | 游戏内选项与世界选项合并成一个屏幕：难度、游戏模式、允许命令、游戏规则、限制、多人范围、LAN 端口、访客命令权限 |
| 集成服务器权限 | `IntegratedServer` 48/46 | `publishServer(scope, allowCommands, port)`；`guestCommandAccess`；按权限重算玩家游戏模式与权限 |
| 输入 / IME / 快捷键 | `IMEPreeditOverlay` 81/0、`IMECandidatesEvent` 30/0（新）、`KeyboardHandler` 27/5、`Options` 14/0、`InputQuirks` 6/0、`InputWithModifiers` 0/7 | IME 候选词渲染；数字键改用 `getNumericKeyValue()`；新增 `quitShortcuts`；线框模式可用性检查 |
| 社交 presence | `PresenceHandler` 43/18 | 关服时上报离线状态，并记录失败 |
| 装备 trim | `EquipmentClientInfo` 54/8、`EquipmentLayerRenderer` 34/6、`EquipmentAssetProvider` 6/5、`EquipmentAssetManager` 2/1 | `trim_palette_replacements` → `trim_overrides` |
| 渲染零碎 | `StagedVertexBuffer` 2/1、`SubmitNodeCollection` 5/4、`MovingBlockFeatureRenderer` 10/3、`GlobalSettingsUniform` 3/3 | 顶点缓冲回收时机、移动方块强制半透明、全局 uniform 重排 |

## 3. 资产差分

`assets/` 条目 11,397 → 11,398：**新增 1、删除 0、变更 22**。

新增：`shaders/include/terrainglobals.glsl`（`TerrainUniform { mat4 ModelViewMat; ivec2 TextureSize; }`）。

| 类别 | 文件 | 说明 |
| --- | --- | --- |
| 着色器 include | `chunksection.glsl`、`dynamictransforms.glsl`、`globals.glsl`、`oit_add_transmittance.glsl`、`oit_sample.glsl` | 见 [shader-uniform-contracts.md](shader-uniform-contracts.md) |
| 着色器 core | `gui.vsh`、`gui.fsh`、`position_tex_color.vsh`、`position_tex_color.fsh`、`terrain.vsh`、`terrain.fsh` | 前四个只是内联 `DynamicTransforms` 块重排；terrain 两个接入 `terrainglobals` 与 `MULTIDRAW_TERRAIN` |
| 着色器 post | `bits.fsh`、`spiderclip.fsh` | `bits.fsh` 只是给唯一输出补 `layout(location = 0)`；`spiderclip.fsh` 的 `scaledCoord` 输入从 location 2 改为 1 |
| 装备 | `equipment/{copper,diamond,gold,iron,netherite}.json` | `trim_palette_replacements` → `trim_overrides`，见 [equipment-trim-overrides.md](equipment-trim-overrides.md) |
| 语言 | `lang/en_us.json`（8,260 → 8,272 键，+12）、`lang/deprecated.json`（`removed` 391 → 394） | 新增 12 个键全是 `options.quitShortcuts*` 与 `options.worldOptions.*`；deprecated 新增 `menu.multiplayerOptions.title`、`options.multiplayer.title`、`menu.multiplayerOptions.otherPlayers.header` |
| 纹理 | `textures/block/straw_bed.png`（64×64，1,039 → 1,040 B）、`textures/entity/skeleton/parched.png`（64×64，1,483 → 1,425 B） | 画布不变的美术更新 |

模型、物品定义、方块状态、字体、音效与 `post_effect/*.json` 本节点零变化。

## 4. 分类与红线

### 4.1 A 类：旧包覆写会静默失效，必须迁移

| 契约 | 旧包覆写点 | 为什么失效 |
| --- | --- | --- |
| `DynamicTransforms` 成员顺序 | `shaders/include/dynamictransforms.glsl`，以及内联该块的 `core/gui.{vsh,fsh}`、`core/position_tex_color.{vsh,fsh}` | Java 侧按新顺序写 UBO；旧声明把 `ColorModulator` 读成 `TextureMat` 的列、把 `ModelOffset` 读成颜色、把 `TextureMat` 读成偏移 |
| `Globals` 成员顺序 | `shaders/include/globals.glsl` | `CameraOffset`、`ScreenSize`、`GlintAlpha`、`GameTime` 全部错位 |
| `ChunkSection` 拆分 | `shaders/include/chunksection.glsl`、`core/terrain.{vsh,fsh}` | UBO 只剩 `ChunkPosition`（12 B）与 `ChunkVisibility`（4 B）；旧的 `ModelViewMat`/`TextureSize` 会读到位置与可见度 |
| OIT 深度写入 | `shaders/include/oit_sample.glsl`、`oit_add_transmittance.glsl` | 94.0 的编译器在需要显式深度不变性的设备上注入 `RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE`；旧 include 没有 `gl_FragDepth` 守卫时 OIT 复合的深度采样错误 |

### 4.2 B 类：schema 迁移

`equipment/*.json` 的 `trim_palette_replacements` → `trim_overrides`。旧字段在 94.0 的 codec 里已不存在（未知字段被忽略），不迁移就等于静默丢失作者自定义的 trim 调色板。

### 4.3 C 类：不迁移（增 / 纯修饰 / 等价 / 美术更新）

- `shaders/include/terrainglobals.glsl` 是新文件（**增**，红线 13）：旧包里不可能存在，不伪造。
- `post/bits.fsh` 的 `layout(location = 0)` 只是显式写出默认值，接口不变。
- `post/spiderclip.fsh` 的 location 2 → 1：`post/rotscale.vsh` 在两个版本都只在 location 0/1 输出 `texCoord`/`scaledCoord`，旧覆写在 93.0 读到的本来就是未定义输入；改成 1 会**改变**旧包外观，为保持等价不迁移。
- 语言新键（红线 12）与两张纹理的美术更新（画布、UV 均不变）都不需要迁移。

## 5. 实现对比

### 5.1 装备 trim

[ModernPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java) 的 `major == 94 && minor == 0` 分支调用 `migrateEquipmentTrimOverrides(workspace)`：

- 遍历 `assets/*/equipment/*.json`（不限命名空间），没有 `trim_palette_replacements` 就跳过；
- 已有 `trim_overrides` 或旧字段不是对象 → 告警保留；
- 逐项把键 `minecraft:trim/<material>` 的 `<material>` 与 `TRIM_MATERIALS`（11 个原版材质）比对，写 `{ "when": { "material": "minecraft:<material>" }, "palette": <旧值> }`；
- 任一项不满足（材质未知、重复、值不是资源位置）→ 整份保留并告警。

不足：一个坏条目会让整份文件放弃迁移；材质表依赖「原版调色板 id 恰好是 `trim/<material>`」这一路径约定，自定义调色板无法表达。

### 5.2 着色器：Shader94Upgrades

[Shader94Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader94Upgrades.java) 只处理 `assets/minecraft/shaders/` 下的 `.vsh`/`.fsh`/`.glsl`：

- `uniform DynamicTransforms {` 与 `uniform Globals {`：按 94.0 的成员顺序重排（include 与内联块同一套逻辑），保留声明前的注释、缩进与行尾；已是新顺序则静默跳过；成员集合不是 93.0 的集合则告警保留。
- `uniform ChunkSection {`：由 93.0 的四个成员改成 `ivec3 ChunkPosition; float ChunkVisibility;`；改完后仍从该块取 `ModelViewMat`/`TextureSize` 的其它着色器会收到告警（terrain 已改接 `terrainglobals`）。
- `core/terrain.vsh`/`terrain.fsh`：在 chunksection include 前插入 `#include <minecraft:terrainglobals.glsl>`（已有则不重复），把 include 包进 `#ifndef MULTIDRAW_TERRAIN`，并在 `#ifdef MULTIDRAW_TERRAIN` 下补 `location = 4/5` 的顶点属性、`flat out/in float ChunkVisibility` 与 main 末尾的 `ChunkVisibility = InChunkVisibility;`；文件已含 `MULTIDRAW_TERRAIN` 视为已适配，缺少可定位的 in/out/main 锚点时告警保留。
- `include/oit_add_transmittance.glsl`、`oit_sample.glsl`：在大括号配对得到的函数末尾或 `sampleTransmittance` 调用前插入 `#ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE` / `gl_FragDepth = gl_FragCoord.z;` / `#endif`；已含守卫则跳过，找不到锚点则告警保留。

测试：[ModernFormat94UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat94UpgradeTest.java) 9 个用例（include 重排、内联块与 CRLF、未知成员告警、ChunkSection 改写、terrain 迁移、无法识别的 terrain 告警、OIT 注入、已适配 OIT、自定义命名空间），全部通过；`./gradlew checkArchitecture` 通过。

## 6. 完善方案与落地

P0 与 P1 已落地（`Shader94Upgrades` + `ModernFormat94UpgradeTest`），P2 保持可选。

### P0（已落地）：`Shader94Upgrades`（挂在 94.0 分支）

逐文件精确处理；已是新形式 → 静默跳过；结构不认识 → 告警保留（红线 15）：

1. `shaders/include/dynamictransforms.glsl`：块内 4 个成员重排为 `ModelViewMat, TextureMat, ColorModulator, ModelOffset`。
2. `shaders/include/globals.glsl`：重排为 `CameraBlockPos, GlintAlpha, CameraOffset, GameTime, ScreenSize, MenuBlurRadius, UseRgss`。
3. `shaders/core/gui.vsh`、`gui.fsh`、`position_tex_color.vsh`、`position_tex_color.fsh`：同上，处理内联块。
4. `shaders/include/chunksection.glsl`：改成 `{ ivec3 ChunkPosition; float ChunkVisibility; }`。
5. `shaders/core/terrain.vsh`、`terrain.fsh`：加 `#include <minecraft:terrainglobals.glsl>`；把 `chunksection` 的 include 包进 `#ifndef MULTIDRAW_TERRAIN`；补 `MULTIDRAW_TERRAIN` 的顶点属性、`ChunkVisibility` 输出/输入与赋值（逐行对齐 §7 与 [shader-uniform-contracts.md](shader-uniform-contracts.md)）。正文结构与 93.0 原版差异过大 → 告警保留。
6. `shaders/include/oit_sample.glsl`、`oit_add_transmittance.glsl`：插入 `#ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE` / `gl_FragDepth = gl_FragCoord.z;` / `#endif`。

### P1（已落地）：测试

`ModernFormat94UpgradeTest` 11 个用例：include 重排与 CRLF、内联块、未知成员告警、ChunkSection 改写、terrain 迁移、无法识别的 terrain 告警、OIT 注入、已适配 OIT、自定义命名空间、装备成功转换、装备冲突/未知材质保留。

### P2：可选

- 装备迁移改成「能转的条目照转、坏条目只告警」，而不是整份回退；
- 不建议为 `post/bits.fsh`、`post/spiderclip.fsh` 做迁移（见 §4.3）。

## 7. 观察

- `ChunkSection` UBO 由 `putMat4f().putFloat().putIVec2().putIVec3()`（std140 对齐后 96 B）缩成 `putIVec3().putFloat()`（16 B）；`TerrainUniform` 是 `putMat4f().putIVec2()`。两者都由 `DynamicGpuData` 里的 `Std140SizeCalculator` 计算。
- 是否启用多绘制取决于设备：`maxDrawIndirectDrawCount() > 0 && nonZeroFirstInstance()`。不启用时仍走 `DrawSeparate`（逐 draw 的 `drawMultipleIndexed`），但 `ChunkSection` 的内容与 `TerrainUniform` 的绑定是两条路径共用的，所以旧 terrain 着色器在两条路径上都会错位。
- 94.0 的客户端 JAR 已内嵌 `com.mojang.renderpearl` 的 class（93.0 没有）；`GlslCompiler` 按 `HintsAndWorkarounds.isExplicitDepthRequired()` 注入宏，这不是 pipeline define。

## 8. 子文档

- [shader-uniform-contracts.md](shader-uniform-contracts.md)：三个 include 的新旧全文、terrain 多绘制的数据流、OIT 守卫、post 着色器。
- [equipment-trim-overrides.md](equipment-trim-overrides.md)：trim 覆盖的 codec、渲染查找顺序与迁移等价性。
- [gui-and-options.md](gui-and-options.md)：世界/多人选项合并、权限、presence、IME 与输入杂项（对资源包无影响，仅作记录）。
