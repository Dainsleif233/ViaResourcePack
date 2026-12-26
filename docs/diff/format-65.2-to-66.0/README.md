# Format 65.2 → 66.0 源码级变更分析（25w33a → 25w34a）

> 依据 `refer/diff/65.2-66.0.patch`：232 文件 = 217 修改 + 12 新增 + 3 删除，652 hunk，+4821/−2989（补丁 14770 行），全部位于 `net/minecraft/client/**`。
> 版本锚点：本补丁不含 `ReportEnvironment` 一类版本字符串行；格式与快照的对应来自 [resource-pack-versions/README.md](../../research/resource-pack-versions/README.md) 的表格（`65.2` = 25w33a，`66.0` = 25w34a → 25w34b），并由两端 `version.json` 证实：25w33a `{resource 65.2, data 83.1}` → 25w34a `{resource 66.0, data 84.0}`。
> 快照比对：25w33a 客户端 JAR sha1 `7ea8455dd98248a23868bde948d9aeddd0d6f7fa`（30,183,099 B）→ 25w34a sha1 `19ced525ac65ecca8b501681095637d0043d6776`（30,232,630 B）；两个 sha1/size 与官方 version manifest 一致。

## 核心结论

1. **本节点没有任何资源包可见的契约变化**：`assets/**` 10160 条 → 10160 条，**新增 0 / 删除 0 / 变更 3**，3 个变更都是原版内容自身的更新（见 §1.1），路径与 Schema 不变。
2. 补丁主体是客户端内部重构：submit node 渲染体系（`SubmitNodeCollector` / `SubmitNodeCollection` / `SubmitNodeStorage` / `OrderedSubmitNodeCollector`）、special/feature/blockentity/entity 渲染器、字体字形管线（`BakeableGlyph` → `EffectGlyph` / `BakedSheetGlyph`，`GlyphStitcher` → `UnbakedGlyph.Stitcher`）、`PlayerSkinRenderCache` 玩家皮肤缓存、铜傀儡雕像、Code of Conduct 界面、`ToggleKeyMapping` 状态恢复等。全补丁唯一的 Codec 变化是 `LoggedChatMessage` 的聊天记录 profile codec（`ExtraCodecs.GAME_PROFILE` → `AUTHLIB_GAME_PROFILE`），与资源包无关。
3. 整个客户端 JAR 27369 条目对 27402：`class` 9691 → 9724（+2385 新增 / −2352 删除 / 6680 变更，混淆类名重排所致），`assets/**` 10160 对 10160（0 / 0 / 3），`data/**` 7512 对 7512（其中 1208 条字节变化，随 data 83.1 → 84.0），其余 6 条（`META-INF` 3 个签名文件 + `version.json`）。
4. **当前实现没有 66.0 分支**：`ModernPackUpgrades.apply` 的 if/else 链按 (major, minor) 只处理 65.0、70.0、71.0、73.0、83.0、86–87、88.0、89.0、91.0、94.0、95.0、96.0、97.0 等节点，66.0 落空即原样通过；`PackFormatHistory.FORMATS` 含 66。本节点无需迁移，pass-through 即完整实现，见 §4 / §5。
5. 维基 [04.md](../../research/resource-pack-versions/04.md) 的 66.0 条目记录两项：pack.mcmeta 最低支持包版本 16 → 15（客户端接受阈值，位于非 client 类，本客户端补丁不含）与主菜单全景图更新（原版美术，路径不变）。两者都不构成资源包内容契约变化，不需要迁移；边界快照对里没有全景图变化，说明该更新落在 25w34a → 25w34b 之间。

## 1 版本跃迁与文件分组

按 `net/minecraft/client/` 下目录分组（前 14 组，其余 40 个文件合并为「其余」）：

| 分组 | 文件数 | +/− | 内容 |
|---|---|---|---|
| `gui/screens/` | 38 | +1353/−887 | 新增 Code of Conduct 界面、对话框、世界选择与包选择界面等 |
| `renderer/entity/` | 57 | +312/−276 | 实体渲染器改用 submit 体系、玩家皮肤缓存 |
| `renderer/blockentity/` | 29 | +644/−382 | 方块实体渲染器同上 |
| `gui/font/` | 15 | +595/−380 | 字形管线重构（`EffectGlyph`、`BakedSheetGlyph`、`TextRenderable`） |
| `gui/components/` | 13 | +411/−178 | 控件与 Tab/选项列表 |
| `renderer/feature/` | 13 | +239/−146 | 新增 `ModelFeatureRenderer`、`ModelPartFeatureRenderer`，删除 `EntityModelFeatureRenderer` |
| `renderer/special/` | 15 | +91/−138 | special 模型渲染器改为 submit |
| `renderer/SubmitNodeCollection.java` | 1 | +319/−0 | 新增 |
| `renderer/SubmitNodeStorage.java` | 1 | +85/−188 | 提交节点存储重写 |
| `renderer/PlayerSkinRenderCache.java` | 1 | +104/−0 | 新增，玩家皮肤渲染缓存 |
| `renderer/OrderedSubmitNodeCollector.java` | 1 | +100/−0 | 新增 |
| `Minecraft.java` | 1 | +63/−50 | Services 重构、皮肤缓存注入 |
| `gui/render/` | 6 | +47/−62 | GUI 渲染管线 |
| `gui/Font.java` | 1 | +53/−51 | 字体接口 |
| 其余 | 40 | +405/−251 | `KeyMapping` / `ToggleKeyMapping`、`LightTexture`、`MapRenderer`、`SkinManager`、`renderer/debug/` 等 |

新增 12 个文件：`gui/font/TextRenderable`、`gui/font/glyphs/BakedSheetGlyph`、`gui/font/glyphs/EffectGlyph`、`gui/screens/multiplayer/CodeOfConductScreen`、`model/CopperGolemStatueModel`、`player/LocalPlayerResolver`、`renderer/OrderedSubmitNodeCollector`、`renderer/PlayerSkinRenderCache`、`renderer/SubmitNodeCollection`、`renderer/block/MovingBlockRenderState`、`renderer/feature/ModelFeatureRenderer`、`renderer/feature/ModelPartFeatureRenderer`。删除 3 个：`gui/font/glyphs/BakeableGlyph`、`gui/render/state/GlyphEffectRenderState`、`renderer/feature/EntityModelFeatureRenderer`。

### 1.1 快照与资产差分

用两个官方客户端 JAR 逐条目（CRC32 + 大小）比对：

- 总条目 27369 → 27402。
- `assets/**` 10160 → 10160：**新增 0 / 删除 0 / 变更 3**：
  - `assets/minecraft/lang/en_us.json`（476642 → 477520 B）：键 7522 → 7534，新增 12（`commands.profile_fetch.*` 7 个、`component.profile.dynamic`、`gui.stats.none_found`、`multiplayer.codeOfConduct.check`、`multiplayer.codeOfConduct.title`、`multiplayer.disconnect.code_of_conduct`），删除 0，改值 3（`commands.summon.failed.peaceful` 语法修正、`options.hideLightningFlashes` 与 `.tooltip` 文案改为「Sky Flashes」）。
  - `assets/minecraft/lang/deprecated.json`（14973 → 15065 B）：末尾追加 3 个废弃键（`mco.upload.select.world.subtitle`、`mco.upload.entry.id`、`selectWorld.world`）。
  - `assets/minecraft/models/item/template_copper_golem_statue.json`（990 → 1133 B）：显示变换的 translation/scale 调整，并新增 `head` 变换。
- `data/**` 7512 → 7512：1208 条字节变化（结构 NBT 等，属服务端/数据包内容，随 data 83.1 → 84.0）。
- `class` 9691 → 9724：+2385 / −2352 / 6680 变更（混淆重排与重构）。
- 其余 6 条：`META-INF/{MANIFEST.MF,MOJANGCS.RSA,MOJANGCS.SF}`、`version.json` 变更。

说明：`.class` 的字节变化不等于源码语义变化；对资源包而言，判定依据是 `assets/**` 的条目与内容。

## 2 变更分类与红线 12–14 判定

| 变化 | 类 | 红线判定 | 需要迁移 |
|---|---|---|---|
| `en_us.json` +12 键 / `deprecated.json` +3 键 | 原版内容 | 「增」：不处理，交由原版默认（红线 12/13） | 否 |
| `en_us.json` 3 处改值 | 原版内容 | 「改」：纯文案修正，不涉及资源定义 | 否 |
| `template_copper_golem_statue.json` 变换调整 + `head` | 原版内容 | 显示变换数值调整（改）+ 新变换（增）；旧包若覆盖该文件仍按原路径生效 | 否 |
| 232 个 client Java 文件 | 内部重构 | 不改变资源路径、字段或 Schema | 否 |
| `data/**` 1208 个 NBT | 数据侧 | 资源包不消费 | 否 |
| `class` / `META-INF` / `version.json` | 内部 | 不影响资源包契约 | 否 |

## 3 子文档索引

本节点只有单一文档，没有子文档。

## 4 迁移实现对比

- 分发：`ResourcePackUpgrader` 对 `major >= 65` 调用 `ModernPackUpgrades.apply`（`core/src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java:54-57`）。
- `ModernPackUpgrades.apply` 的 if/else 链从 `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:49` 开始，依次处理 65.0（后处理效果）、70.0（日月贴图别名 + `CelestialMoonUpgrade`）、71.0（mipmap 元数据）、73.0（图集拆分诊断）、83.0（special 物品变换）、86–87（实体图集）、88.0（柱子贴图别名）、89.0（纹饰调色板）、91.0（element shade）、94.0（装备纹饰 override）、95.0、96.0、97.0 等；**没有 66.0 分支**，落空即不做任何修改（原样通过）。
- `PackFormatHistory.FORMATS` 含 66（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22`）。
- 测试：`src/test` 有 `ModernFormat65UpgradeTest`、`ModernFormat83And89UpgradeTest`、`ModernDeadResourceCleanupTest`，没有 66 专属测试；本页建立前 `docs/diff/README.md` 也没有 65.2 → 66.0 行。

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| `assets/**` 3 个变更 | 原版内容更新 | 不需要 | pass-through |
| 232 个 client Java 文件 | 内部重构 | 不需要 | pass-through（无需分支） |

### 4.1 结论：完善

本节点没有任何需要迁移的资源契约变化，`ModernPackUpgrades` 对 66.0 不做处理是正确且完整的实现；不存在旧包作者资源被静默破坏的场景，因此也没有告警缺口。

## 5 完善方案

- **P0（必做）**：无代码改动，不需要 `ModernPackUpgrades` 的 66.0 分支，也不需要 66 的单测。
- **P1（文档）**：在 `docs/diff/README.md` 登记 `65.2 → 66.0` 索引行（本页完成后已登记）。
- **P2（可选）**：若要回归保护，可为「未处理节点原样通过」加通用测试（覆盖 66 等无数值规则节点），而不是 66 专属规则。
- 维基记录的 pack.mcmeta 最低版本与全景图更新不进入迁移规则：前者是客户端接受阈值，后者是原版美术；若将来全景图路径或 Schema 变化，由对应节点负责。
