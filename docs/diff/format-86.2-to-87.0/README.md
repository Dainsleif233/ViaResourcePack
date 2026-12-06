# Format 86.2 → 87.0 源码级变更分析（26.2-snapshot-6 → 26.2-snapshot-7）

> 补丁：refer/diff/86.2-87.0.patch，11,594 行、143 文件（102 修改 + 36 新增 + 5 删除）、326 hunk、+7270/−1307，全部位于 net/minecraft/client/**。
> 版本锚点：补丁内没有 ReportEnvironment 版本串（唯一的出现是第 64 行的 import），边界由客户端 JAR 内 version.json 确认。
> 快照：26.2-snapshot-6 sha1 7926cea1792ec1065f006056dbd29d842a58c827（38,861,430 B）→ 26.2-snapshot-7 sha1 8a35666eb5c6d625dd90662bdb7259ec67aaf26f（39,242,021 B），见 build/stage/vrp87/。
> 资产比对：assets 10,767 → 10,967 条目（+249 / −49 / 52 改，全部在 minecraft 命名空间）。

**核心结论**

1. 真正需要迁移的只有告示牌：87.0 把告示牌与悬挂式告示牌从「方块实体渲染器 + 实体贴图 + signs 图集」改成「普通方块模型 + 方块贴图」，并移除 signs 图集、24 个旧方块模型、24 张实体贴图，以及 standing_sign / hanging_sign 两个特殊模型类型（官方日志 05.md:541-558）。
2. 旧实体贴图与新的三组贴图可以逐像素等价转换。当前 `EntitySheetUpgrades.signs()` 的切片映射经实测与 87.0 原版生成的 `block/<wood>_sign.png`、`block/<wood>_hanging_sign.png`、`gui/signs/<wood>.png` 完全一致（oak / birch / warped 三种木头、0 个差异像素）。
3. 其余资产变化都是新增内容（friends 界面、暂停菜单图标、music_disc_bounce），按红线 12 不处理；语言文件只增键与改值。
4. 当前实现覆盖贴图切片、signs 图集删除、旧 blockstate / 旧方块模型 / 已删特殊模型类型的清理，并有 87.0 单测（见 §4）。

## 1 版本跃迁与文件分组

| 项目 | 内容 |
|------|------|
| 左端 | 86.2 = 26.2-snapshot-5 → 26.2-snapshot-6；本边界左端为 26.2-snapshot-6，version.json {resource 86.2, data 105.0}，world 4890，protocol 1073742136，build 2026-05-05T12:48:58+00:00 |
| 右端 | 87.0 = 26.2-snapshot-7 → 26.2-snapshot-8；本边界右端为 26.2-snapshot-7，{87.0, 105.1}，world 4891，protocol 1073742137，build 2026-05-12T12:22:21+00:00 |
| 版本映射 | [resource-pack-versions/README.md:118](../../research/resource-pack-versions/README.md)（87.0 = 26.2-snapshot-7 → 26.2-snapshot-8） |
| 官方日志 | [resource-pack-versions/05.md:541](../../research/resource-pack-versions/05.md)（87.0 节，:545-558） |
| 源码补丁 | refer/diff/86.2-87.0.patch（参见文首） |
| 客户端 JAR | 见文首快照行；解包于 build/stage/vrp87/x/{26.2-snapshot-6,26.2-snapshot-7} |
| 资产差分 | build/stage/vrp87/assets-diff.json |

143 个文件的 Java 分组（全部在 net/minecraft/client/）：

- gui/screens 27、gui/components 21、multiplayer/p2p 11、resources/model 7、gui/layouts 6；
- renderer/block 6、renderer/blockentity 4、renderer/special 4、data/models 3、gui/render 3、network/webrtc 3、renderer/texture 3；
- model/geom 2、renderer/rendertype 2、resources/language 2，以及 Minecraft、Options、KeyboardHandler、particle、player、server、telemetry、data/Main 等各 1。

新增 36 个文件里绝大多数属于好友/P2P 功能（PresenceSharing、FriendsButton、friends 包、p2p 包、webrtc 包、P2PTelemetryEvent）；没有新增资源加载类。删除 5 个：GuiSignRenderer、GuiSignRenderState、HangingSignSpecialRenderer、StandingSignSpecialRenderer、ShareToLanScreen（最后一个被 MultiplayerOptionsScreen 取代）。

## 2 变更分类与红线 12–14 判定

### 2.1 A 类：告示牌改用方块模型（旧包既有内容，必须迁移）

旧版（86.2）的告示牌由方块实体渲染器绘制：牌体、柱子、链条来自 ModelLayers 里的实体模型，贴图来自 `textures/entity/signs/<wood>.png` 与 `hanging/<wood>.png`，经 `minecraft:signs` 图集加载；方块模型本身只有一个 particle 贴图（`models/block/oak_sign.json` = `{"textures":{"particle":"minecraft:block/oak_planks"}}`），48 个 blockstate 全部是单一变体 `""`。

87.0 改成普通方块模型：

- 新增 182 个方块模型：14 个共享模板（`sign_rot_{0..3}`、`hanging_sign_rot_{0..3}`、`attached_hanging_sign_rot_{0..3}`、`wall_sign`、`wall_hanging_sign`）+ 12 种木头各 14 个（`<wood>_sign_rot_{0..3}`、`<wood>_hanging_sign_{attached_,}rot_{0..3}`、`<wood>_wall_sign`、`<wood>_wall_hanging_sign`）。
- 新增 24 张方块贴图 `textures/block/<wood>_{sign,hanging_sign}.png`（32×32）与 12 张编辑界面贴图 `textures/gui/signs/<wood>.png`（24×26）。
- 48 个 blockstate 重写为带 `rotation`（站立/悬挂）或 `facing`（墙上）的变体；悬挂告示牌另有 `attached`。
- 删除 signs 图集：`atlases/signs.json`、Sheets 的 SIGN_SHEET / SIGN_MAPPER / SIGN_TEXTURES / getSignSprite / HANGING_SIGN_MAPPER / HANGING_SIGN_SPRITES（补丁 :9402-9463）、AtlasManager 的 `AtlasIds.SIGNS` 配置（:10993-11000）。
- 删除 24 张实体贴图、24 个旧方块模型与两个特殊渲染器；`SpecialModelRenderers` 不再注册 standing_sign / hanging_sign（:10399），`items/*_sign.json` 本身没有变化（86.2 与 87.0 相同，都是普通 `minecraft:model`）。
- 方块实体渲染器现在只画文字（AbstractSignRenderer :9804 删除 getSignModel / getSignSprite / submitSign）。
- 编辑界面不再用 3D 模型，而是直接 blit 24×26 贴图（SignEditScreen :4834-4870；GuiSignRenderer / GuiSignRenderState 删除）。

结论：这是「旧包既有内容的定义方式发生变化」，按红线 12 必须迁移，不能只告警。

### 2.2 B 类：新增内容（红线 12，不处理）

- friends 界面贴图 25 张（`textures/gui/sprites/friends/**`）、暂停菜单图标 3 张、`music_disc_bounce`（items / models/item / textures/item 三个文件）。
- lang/en_us.json 7,951 → 8,089 键（+138 / −0 / 3 改：`options.graphicsApi.tooltip`、`options.multiplayer.title`、`options.needsRestart`），deprecated.json 的 removed 数组大量增加（friends、P2P、ShareToLan 相关）。
- texts/credits.json 与 texts/splashes.txt 的文案改动。

### 2.3 C 类：纯 Java 重构

渲染提交管线、模型烘焙（MaterialBaker 从接口改为带缓存的抽象类、ModelManager 拆分 block/item 两种 baker）、TextureAtlas 的 GPU 资源生命周期、I18n 去掉 setLanguage/exists、BlockStateModel 一族接口收窄、GuiItemAtlas、以及好友/P2P/WebRTC 整套新功能。它们不改变资源包 JSON 的 schema，也不改变资源路径（详见 [java-and-ui-refactors.md](java-and-ui-refactors.md)）。

## 3 子文档索引

| 文档 | 内容 |
|------|------|
| [sign-models-and-textures.md](sign-models-and-textures.md) | 告示牌从实体渲染到方块模型的完整取证、贴图对应关系、旧包后果、迁移规则与缺口、测试清单 |
| [java-and-ui-refactors.md](java-and-ui-refactors.md) | 143 个 Java 文件的分组说明：告示牌渲染器、好友/P2P、模型烘焙与图集、语言 API |

## 4 迁移实现对比与完善方案

| 项目 | 原版 87.0 | 当前实现 | 结论 |
|------|-----------|----------|------|
| 实体贴图 → 方块贴图 + GUI 贴图 | 重新生成 | `EntitySheetUpgrades.signs()` 切片，映射实测逐像素一致 | 已实现 |
| signs 图集 | 删除 | `removeRemovedAtlas(workspace, "87.0", "signs")` | 已实现 |
| 旧 blockstate 覆写 | 全部重写 | `removeOldSignState`：旧单变体且引用已删模型时删除并告警，其余形态保留并告警 | 已实现 |
| 旧方块模型覆写 | 24 个删除 | `removeDeadSignModel`：无任何文件引用时删除并告警 | 已实现 |
| 特殊模型类型 standing_sign / hanging_sign | 删除 | `removeRemovedSignItems`：含该类型的物品定义删除并告警 | 已实现 |
| 单测 | — | `ModernFormat87UpgradeTest`（12 个用例） | 已实现 |

### 4.1 已实现的部分

`ModernPackUpgrades.java:110` 的 `((major == 86 && minor <= 1) || (major == 87 && minor == 0))` 分支调用 `EntitySheetUpgrades.apply`；87.0 时执行 `new Migration(workspace, "87.0").signs()` 与 `removeRemovedAtlas(workspace, "87.0", "signs")`（EntitySheetUpgrades.java:83-86）。切片规则：

- 只处理原版 12 种木头；源文件必须是 64 宽、32 高的整数缩放 PNG。
- 有 `.mcmeta`（含动画）、路径拼写冲突或目标已存在时保留源文件并告警，不覆盖作者内容。
- 包内 `atlases/signs.json` 若不是原版 directory 形态，则放弃切片并告警。
- 不支持的其他命名空间/额外贴图由 `warnExtensions` 告警。

### 4.2 已补上的清理规则与理由

1. **旧 blockstate 覆写**：`removeOldSignState(wood, suffix)` 处理 `blockstates/<wood>_{sign,wall_sign,hanging_sign,wall_hanging_sign}.json`。当所有变体键都不含 `=`（87.0 之前的单默认变体）且引用了已删除的 `block/<wood>_{sign,hanging_sign}` 时，删除并告警，让原版新的 rotation / attached / facing 变体生效。旧模型没有牌体几何，留着只会让告示牌除文字外不可见，且旧属性组合与新状态机不匹配。混合形态或自定义模型仍在引用旧模型时保留并告警（`cannot be rewritten equivalently`）；不引用旧模型的文件视为作者已适配，静默不动。
2. **旧方块模型覆写**：`removeDeadSignModel` 在 1 之后检查当前树；只要还有任何 JSON 文本引用该模型（例如 `"parent": "minecraft:block/oak_sign"`）就保留。无引用者删除并告警（沿用 86.0 的 `removeDeadBedModel` 做法）。
3. **物品定义的特殊类型**：`removeRemovedSignItems` 扫描 `items/*.json` 任意嵌套层级的 `type`；出现 `standing_sign` / `hanging_sign`（可带 `minecraft:` 前缀）即删除该覆写并告警。原版物品定义两版完全相同，删除后恢复原版模型；在 87.0 保留下来的话会因类型注销而解码失败（沿用 86.0 的 `removeRemovedBedItem`）。
4. **源实体贴图保留**：切片只生成新贴图，不删除作者的 `textures/entity/signs/**` 源图，与 86.0 的床转换口径一致。signs 图集已删除，源图不再被加载，不会形成遮蔽；作者素材保留可逆性。
5. **单测**：`ModernFormat87UpgradeTest` 覆盖贴图切片（block / gui / hanging，含 COPY 与 FLIP_Y 片段逐像素断言）、图集删除、旧 blockstate 与死模型删除、非旧形态保留并告警、仍被引用的模型保留、已删特殊类型的物品定义删除、普通物品模型保留、目标已存在、动画元数据、其他命名空间与幂等。

### 4.3 明确不处理的部分

- friends 界面、暂停菜单图标、music_disc_bounce 等 87.0 新增素材（红线 12）。
- 语言文件的新增键与改值：语言键由原版提供，旧包不需要迁移。
- 纯 Java 重构与新的 P2P/好友功能。

## 5 验证

- 资产差分：`python` 逐文件 sha1 比对两个 JAR 的 assets 树（build/stage/vrp87/assets-diff.json）。
- 贴图映射：用与 `EntitySheetUpgrades` 相同的 tile 表在 26.2-snapshot-6 的原版贴图上重排，和 26.2-snapshot-7 的原版产物比较，oak / birch / warped 的 block、gui、hanging 全部 0 差异像素。
- 当前实现：`./gradlew test --tests 'top.syshub.viarp.convert.ModernFormat87UpgradeTest'` 的 12 个用例全部通过；`./gradlew checkArchitecture` 通过。
