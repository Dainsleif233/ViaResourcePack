# Format 87.0 → 88.0 源码级变更分析（26.2-snapshot-8 → 26.2-pre-1）

**结论先行**

88.0 在版本表里被记成「仅提升格式号」（[resource-pack-versions/05.md:560](../../research/resource-pack-versions/05.md)），但 JAR 差分有真实的资源包语义变化。原版把 16 个 sign/bed **模板模型**统一加上 `template_` 前缀（`block/sign_rot_0` → `block/template_sign_rot_0` 等），把 purpur/quartz pillar 的侧面贴图从 `purpur_pillar.png` 拆成 `purpur_pillar_side.png`，删除了随 P2P 好友联机一起下线的 `friends/multiplayer/{invite,join_request}.png`，并给幼年硫磺立方新增两张 `*_small.png`。

当前实现在 `ModernPackUpgrades` 的 88.0 分支已处理三类改动：pillar 侧面贴图别名与模型纹理引用改写、16 个模板模型改名（含全命名空间 `parent` 引用）以及两个 friends GUI sprite 的删除；`ModernFormat88UpgradeTest` 覆盖 6 个用例。细节见 [template-model-renames.md](template-model-renames.md) 与 [textures-and-gui-sprites.md](textures-and-gui-sprites.md)。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 87.0 = 26.2-snapshot-8（version.json build_time 2026-05-19T15:17:12Z），pack_version resource 87.0 / data 106.0，world 4893 |
| 右端 | 88.0 = 26.2-pre-1（build_time 2026-05-26T13:46:27Z），resource 88.0 / data 106.1，world 4894 |
| 版本映射 | [resource-pack-versions/05.md:541](../../research/resource-pack-versions/05.md)（87.0）、[:560](../../research/resource-pack-versions/05.md)（88.0）；[README:118-119](../README.md) 记两个版本的日期 |
| 源码补丁 | refer/diff/87.0-88.0.patch：5,514 行，62 文件 = 45 改 + 1 增 + 16 删，145 hunk，+353 / −3794，全部在 net/minecraft/client/**；没有 ReportEnvironment 版本串锚点，边界由 JAR 内 version.json 确认 |
| 客户端 JAR | 26.2-snapshot-8 sha1 0bcaab1cb9c287ee8003f1c5e84fc11d05ff5ce0，39,303,480 B；26.2-pre-1 sha1 67586894144e15616f9caed13f9661734f12d9bd，39,168,188 B |
| JAR 差分 | assets/minecraft 11,173 → 11,173 条目（新增 21 / 删除 20 个文件 + 1 个空目录 / 变更 206） |

## 2. 补丁在改什么

62 个文件全部在 net/minecraft/client/**：

- **整块删除 16 个文件**：好友联机的 P2P/WebRTC 实现整体下线——`multiplayer/p2p/*`（FriendJoinHandler、P2PManager、RtcHandshakeHandler、SignalingErrorMapper、SignalingException、SignalingMessage、client/JsonRpcClient、JsonRpcException、SignalingServiceClient、package-info ×2）、`network/webrtc/*`（RtcChannel、RtcHandshake、package-info）、`gui/screens/P2PConnectScreen`、`telemetry/events/P2PTelemetryEvent`。`PresenceHandler`（−168）、`FriendsTab`、`TitleScreen`、`IntegratedServer`、`IntegratedPlayerList` 等同步收缩；`Options` 删掉 `skipFriendsListPromo`。
- **新增 1 个文件**：`model/monster/slime/SmallSulfurCubeModel.java`（+30），`ModelLayers` +2、`LayerDefinitions` +3。
- **friends GUI 重构**：`PlayerSkin` → `ResolvableProfile`（`PlayerFaceExtractor` 新增按 profile 取皮肤的重载），`FriendToast` 的 10 个 show* 方法收缩成 4 个并新增 `SkinToastEmitter`。
- **幼年硫磺立方**：`SulfurCubeRenderer` 在 `state.isBaby` 时换 `smallModel` 与 `sulfur_cube_outer_small.png`，`SulfurCubeInnerLayer` 同步换 `sulfur_cube_inner_small.png`；成年个体路径不变。
- **PostChain**：pipeline 构建后立刻 `precompilePipeline(pipeline)`，无效就抛 `CompilationException("Failed to compile post processing pipeline ...")`（补丁 :4959-4962）。
- **Panorama**：`shouldSpin` 从参数收进字段（`startSpin`/`holdSpin`），资源路径不变。
- **ThrownTridentRenderer**：只为剔除盒 `inflate(1.5)`，纯性能。
- 其余为遥测、服务端与 GUI 布局的纯 Java 改动。

补丁里的资源路径字面量变化只有三处：`AddFriendWidget` 的图标 `icon/draft_report` → `friends/send_request`；`FriendEntry` 删掉 `friends/multiplayer/invite`、`join_request`、`friends/accept`、`friends/reject` 四个 sprite 常量（accept/reject 文件仍在 JAR，被其它界面继续使用）；硫磺立方的两张 `*_small.png`。

## 3. 资源层面的实际变化

### 3.1 16 个 sign/bed 模板模型改名

`ModelTemplates.create()` 的模板名统一加 `template_` 前缀（`ModelTemplates.java` +16/−16），生成器随之输出新路径并删除旧路径。16 对文件内容逐字节相同，200 个材质化模型只改 `parent`。完整清单、逐字节核实与迁移方案见 [template-model-renames.md](template-model-renames.md)。

### 3.2 pillar 侧面贴图

`purpur_pillar.png` / `quartz_pillar.png` 被拆成 `*_side.png`。旧模型里 `end` 早已是 `*_top`，单张旧图只供侧面使用，因此改名是等价迁移；`BlockModelGenerators` 从 `COLUMN_ALT` 改为 `COLUMN` 并新增 `Variant.PILLAR` 与 `pillar(Block)` 生成器。详见 [textures-and-gui-sprites.md](textures-and-gui-sprites.md)。

### 3.3 GUI sprite、硫磺贴图与语言文件

- `friends/multiplayer/invite.png`、`join_request.png` 随 P2P 删除失去引用；新增 `friends/send_request.png`。
- `sulfur_cube_outer_small.png`、`sulfur_cube_inner_small.png` 是幼年个体的新贴图，原图仍在。
- `lang/en_us.json` 8,104 → 8,111 键（+7 / −0 / 1 改），**没有删除**；`lang/deprecated.json` 的 removed 列表 358 → 378、renamed 列表 145 → 146。旧包的语言键不受影响，无需迁移。

## 4. 分类与红线

- **挪**：16 个模板模型（旧路径无消费者）；pillar 两张侧面贴图。
- **改**：任意命名空间里以旧模板为 `parent` 的模型引用（A 类跨命名空间解析）；模型里的 pillar 纹理键。
- **删**：`friends/multiplayer/{invite,join_request}.png`（GUI sprite 由代码按 id 引用，id 已删）。先例是 35.0 删 bundle 的 GUI sprite；86.1 的「贴图不删」针对按路径引用的实体贴图。
- **增**：`sulfur_cube_*_small.png`、`friends/send_request.png`，红线 12 不补齐。
- **自定义命名空间**：模板文件与贴图只处理 `assets/minecraft/`；`parent` 引用改写可以扫全命名空间（与 22 的 grass 引用先例一致）。

## 5. 迁移对比

| 变化 | 语义 | 当前实现 | 结论 |
|------|------|----------|------|
| 16 个模板模型改名 | 挪 + 改引用 | 88.0 分支 `Aliases.file` + `models` 映射 | 已实现 |
| 200 个材质化模型改 parent | 改引用 | 同一张映射经 `rewriteModelReferences` | 已实现 |
| pillar 贴图拆 `*_side` | 挪 + 改引用 | `AliasFiles.texture` + `rewriteModelReferences` | 已实现 |
| friends/multiplayer 两个 sprite | 删 | `removeRetiredGuiSprites88` | 已实现 |
| sulfur_cube `*_small.png` | 增 | 无 | 不迁（红线 12） |
| 语言键增删 | 增 | 无 | 不需要 |
| PostChain 提前编译 | 引擎行为 | 无 | 不需要（观察项） |

## 6. 结论与完善方案

### 6.1 已实现

- **模板模型改名**：88.0 分支把 16 项 `block/<old>` → `block/template_<old>` 映射交给 `Aliases.file` 复制，再把同一张映射传给 `rewriteModelReferences`，全命名空间的 `parent` 一起改写；目标已存在时告警并保留源（红线 13）。
- **pillar 侧面贴图**：「复制别名 + 改写模型纹理引用」，`.mcmeta` 作为一个冲突单元一起复制；目标已被占用时保留源并告警，不覆盖作者文件。
- **friends sprite**：`removeRetiredGuiSprites88` 按大小写折叠精确匹配删除 `friends/multiplayer/{invite,join_request}.png` 并告警；`accept`/`reject` 不动。
- **测试**：`ModernFormat88UpgradeTest` 6 个用例覆盖模板改名与 parent 改写、自定义命名空间引用、目标已存在、pillar 贴图与边车、friends sprite 删除与保留、无覆写时安静。

### 6.2 保留的边界

- 别名是复制而不是移动：旧模板/旧贴图文件保留，`blockstates` 等未被改写的引用仍能按旧 id 解析。
- 目标已存在时不覆盖、不改写引用，只告警。
- 幼年硫磺立方贴图与 `PostChain` 行为不在迁移范围。

### 6.3 不建议做的事

- 不为幼年硫磺立方生成 `*_small.png`（红线 12：新路径属新内容，作者从未提供过）。
- 不把 89.0 的 `template_farmland` 处理提前到 88.0（红线 14）。
- 不改语言键（88.0 没有删除任何键）。
