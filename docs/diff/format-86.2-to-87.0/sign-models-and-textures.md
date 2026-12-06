# 告示牌：从实体渲染到方块模型（86.2 → 87.0）

## 1 边界与证据

- 边界：86.2 = 26.2-snapshot-5 → 26.2-snapshot-6，87.0 = 26.2-snapshot-7 → 26.2-snapshot-8；本文取 26.2-snapshot-6 与 26.2-snapshot-7 的客户端 JAR 做差分（build/stage/vrp87/）。
- 补丁：refer/diff/86.2-87.0.patch。方块模型生成器在 :515-810，编辑界面在 :4834-4870，Sheets 在 :9402-9463，内置模型在 :9575，方块实体渲染器在 :9804-10222，特殊渲染器在 :10308-10489，图集配置在 :10993-11000。
- 官方日志：[resource-pack-versions/05.md:541](../../research/resource-pack-versions/05.md)（87.0 节）。

## 2 86.2 的告示牌渲染

- 牌体、柱子、链条、横梁由方块实体渲染器绘制：`StandingSignRenderer` / `HangingSignRenderer` 从 `ModelLayers` 取实体模型（`ModelLayers.createSignModelName` / `createHangingSignModelName`），`AbstractSignRenderer.submitSign` 用 `SpriteId` + `SpriteGetter` 提交模型。
- 贴图来源：`textures/entity/signs/<wood>.png`（站立/墙上）与 `textures/entity/signs/hanging/<wood>.png`（悬挂），两张都是 64×32。
- 贴图通过 `minecraft:signs` 图集加载：`atlases/signs.json` 只有一个 directory 源（前缀 `entity/signs/`，源目录 `entity/signs`），Sheets 里的 `SIGN_SHEET`、`SIGN_MAPPER`、`HANGING_SIGN_MAPPER` 与 `getSignSprite` / `getHangingSignSprite` 负责取精灵。
- 方块模型只是一个空壳：`models/block/oak_sign.json` 只有 `{"textures": {"particle": "minecraft:block/oak_planks"}}`，没有 elements；48 个 `blockstates/*_sign.json` 全部是单一变体 `{"": {"model": "minecraft:block/<wood>_sign"}}`（12 种木头 × 站立/墙上/悬挂/墙上悬挂）。
- 编辑界面同样画 3D 模型：`SignEditScreen.extractSignBackground` 调 `GuiGraphicsExtractor.sign(signModel, ...)`，由 `GuiSignRenderer`（PIP）用同一张实体贴图渲染。
- `items/*_sign.json` 是普通 `{"model": {"type": "minecraft:model", "model": "minecraft:item/oak_sign"}}`，两版完全相同。

## 3 87.0 的告示牌渲染

- 方块模型承担牌体：`BlockModelGenerators` 的 `createSign` / `createHangingSign` 生成 182 个模型（共享模板 14 个 + 12 种木头各 14 个），模板带 `TextureSlot.ALL` 与 `TextureSlot.PARTICLE`；`<wood>_sign_rot_N` 之类的模型 `"textures": {"all": "minecraft:block/<wood>_sign", "particle": "minecraft:block/<wood>_planks"}`。
- 48 个 blockstate 改为按属性分派：站立告示牌 `rotation=0..15`（每 4 个复用 4 个模型，再按 y 旋转 0/90/180/270），悬挂告示牌 `attached=false|true` × `rotation`（32 个变体），墙上告示牌 `facing` 4 个变体。
- 贴图改为 `textures/block/<wood>_{sign,hanging_sign}.png`（32×32）；编辑界面改为 blit `textures/gui/signs/<wood>.png`（24×26），路径由 `SignEditScreen` 用 `woodType.name()` 拼出，`gui/signs` **不在** GUI 图集里，是按 Identifier 直接加载的独立贴图。
- 图集撤销：`atlases/signs.json` 从 JAR 删除，`Sheets` 的 sign 相关字段与方法删除，`AtlasManager` 删除 `AtlasIds.SIGNS` 配置。
- 方块实体渲染器只画文字：`AbstractSignRenderer` 删除 `getSignModel`、`getSignSprite`、`submitSign` 与 `woodType` 字段；`HangingSignRenderer` / `StandingSignRenderer` 删除各自的模型表与 `createSignModel`；`ModelLayers`、`LayerDefinitions` 删除告示牌模型层。
- 特殊模型类型 `minecraft:standing_sign` / `minecraft:hanging_sign` 删除：`SpecialModelRenderers` 不再注册，`StandingSignSpecialRenderer`、`HangingSignSpecialRenderer`、`GuiSignRenderer`、`GuiSignRenderState` 删除。
- `models/block/<wood>_{sign,hanging_sign}.json` 24 个旧模型删除；`items/*_sign.json` 不变。

## 4 贴图对应关系

| 86.2 源 | 尺寸 | 87.0 目标 | 尺寸 |
|---------|------|-----------|------|
| `textures/entity/signs/<wood>.png` | 64×32 | `textures/block/<wood>_sign.png` | 32×32 |
| 同上 | | `textures/gui/signs/<wood>.png` | 24×26 |
| `textures/entity/signs/hanging/<wood>.png` | 64×32 | `textures/block/<wood>_hanging_sign.png` | 32×32 |

- 12 种木头：oak、spruce、birch、jungle、acacia、dark_oak、mangrove、cherry、pale_oak、bamboo、crimson、warped。
- 新贴图是旧 64×32 表的子矩形重排（含翻转与半翻转），不是缩放；`EntitySheetUpgrades` 的 tile 表逐块描述「输出原点、源矩形、像素朝向」。
- 实测：把同样的 tile 表应用到 26.2-snapshot-6 的原版贴图，结果与 26.2-snapshot-7 的原版 `block/<wood>_sign.png`、`gui/signs/<wood>.png`、`block/<wood>_hanging_sign.png` 比较，oak / birch / warped 全部 0 个差异像素（1024 / 624 / 1024 像素全等）。

## 5 旧包后果

| 旧包内容 | 87.0 行为 |
|----------|-----------|
| 只覆写 `textures/entity/signs/**` | signs 图集不存在，贴图不再加载；方块显示原版新模型。作者的画作丢失，但不报错、不崩溃 |
| 覆写 `blockstates/*_sign.json`（旧单变体形态） | 不带属性的变体键作为默认变体匹配全部状态；旧模型只有 particle，没有牌体几何，告示牌除文字外不可见，旋转也不会跟随方块 |
| 覆写 `models/block/<wood>_{sign,hanging_sign}.json` | 87.0 没有任何文件引用它，成为死文件 |
| 物品定义使用 `standing_sign` / `hanging_sign` 特殊类型 | 类型已注销，物品模型解码失败并退回缺失模型（原版 items 定义没有用到这两个类型） |
| `.mcmeta`（含动画） | 无法确认帧与 UV，切片会保留源文件并告警 |

## 6 迁移规则（已实现）

`ModernPackUpgrades.java:110` 的 87.0 分支调用 `EntitySheetUpgrades.apply`：

1. `signDefinitions()`（先于贴图处理执行，与贴图是否存在无关）：
   - `removeOldSignState`：对 12 种木头 × 4 个 blockstate 路径，键都不含 `=` 且引用已删的 `block/<wood>_{sign,hanging_sign}` → 删除并告警；仍有旧模型引用但形态混合 → 保留并告警；无旧模型引用 → 静默不动。
   - `removeDeadSignModel`：`models/block/<wood>_{sign,hanging_sign}.json` 若存在且当前树中无任何 JSON 文本引用 → 删除并告警。
   - `removeRemovedSignItems`：`items/*.json` 任意嵌套 `type` 为 `standing_sign` / `hanging_sign` → 删除并告警。
2. `signs()` 的贴图部分：对 12 种木头，若包内存在 `textures/entity/signs/<wood>.png` 或 `hanging/<wood>.png`，按 64 宽整数缩放的 64×32 表读取，用 tile 表生成三组目标贴图。
3. 生成前检查：目标或其 `.mcmeta` 已存在、父路径与文件拼写冲突、源有 `.mcmeta` 或拼写冲突 → 保留并告警，不覆盖。
4. 包内 `atlases/signs.json` 若不是原版 directory 形态 → 不切片并告警（图集源可能替换或过滤精灵）。
5. `removeRemovedAtlas`：删除包内 `assets/minecraft/atlases/signs.json` 并告警，因为原版不再注册该图集。

## 7 缺口与边界情况

1. **源实体贴图保留**：切片成功后旧图仍在包里，不再被 signs 图集加载（图集已删除）；与 86.0 的床转换口径一致，保留作者原始素材。
2. **非 12 种木头**：模组/自定义 WoodType 的告示牌贴图会被 `warnExtensions` 告警并保留；新 GUI 路径按 `woodType.name()` 拼出，无法预知。
3. **自定义命名空间**：只处理 `assets/minecraft/`；其他命名空间的贴图、blockstate 与模型不动。
4. **仍在引用旧模型的混合形态 blockstate**：无法等价改写，保留并告警，由作者决定。
5. **坏 JSON**：`readObject` 告警并返回 null，原文件原样保留。

## 8 测试清单（已覆盖）

- 覆写实体贴图 → 生成三组目标贴图，尺寸正确。
- 已有目标贴图 → 不覆盖，告警。
- 源带 `.mcmeta` → 不切片，告警。
- 覆写 `atlases/signs.json` → 删除并告警。
- 旧 blockstate → 删除并告警；自定义模型 blockstate → 保留并告警。
- 无引用旧模型 → 删除；仍被引用 → 保留。
- 物品定义含已删特殊类型 → 删除并告警。
- 其他命名空间不受影响；重复运行幂等。

## 9 红线判定

- **A 类，必须迁移**：旧包既有的告示牌贴图/模型/状态定义在 87.0 换了组织形式，属于红线 12 明确要求的等价适配。
- **B 类，不处理**：friends 界面、暂停菜单图标、music_disc_bounce 等新增素材（红线 12）。
- **C 类**：渲染器与好友/P2P 的纯 Java 重构，不改变资源定义。
- 迁移只面向 87.0 这个节点（红线 14），不预判 88.0 及之后的变化。
