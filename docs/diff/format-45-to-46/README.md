# Format 45 → 46 源码级变更分析（24w46a → 1.21.4-pre1）

> 依据 `refer/diff/45-46.patch`（1724 行、49 文件 = 42 改 + 5 新增 + 2 删除、93 hunk、+584/−259，全部位于 `net/minecraft/client/**`）。
> 版本锚点：`ReportEnvironment.java` 补丁 `:404`（客户端版本串 `"24w45a"` → `"1.21.4-pre1"`）。
> 快照比对：24w46a 客户端 JAR `9e9dfb043846a9f40986e6504333e6a81d45ff9b`（28,308,596 B，`pack_version {resource 45, data 60}`，world 4178）→ 1.21.4-pre1 `bf810de3190f639944b40a1c8990ffc41f6d5006`（28,329,810 B，`{resource 46, data 60}`，world 4179）；JAR 位于 `C:/Users/Dainsleif/AppData/Local/Temp/vrpjars/`。
> 资产比对：9380 → 9380 条目（`assets/minecraft` 9379），新增 0 / 删除 0 / 变更 4。

## 核心结论

1. **本边界没有资源路径增删**：补丁的新增行与删除行里没有任何含 `/` 的字符串字面量，资产索引也没有文件增删。资源包可见的变化全部集中在 `items/*.json` 的 schema 与纹理/模型加载的内部实现。
2. **两处会让旧包整份物品模型解码失败**：`select` 的 `holder_type` 改名 `context_entity_type`；`time` 删除 `natural_only`、新增必填 `source`。未知属性 id 与缺失必填字段都会让 `ClientItem.CODEC` 整份解析失败（`ClientItemInfoLoader` 记 error 后跳过该模型）。
3. `local_time` 的 `pattern` 从「构造即接受」变成「必须成功格式化一次」，非法 pattern 同样整份失败。
4. **原版自己完成了等价迁移**：`items/clock.json` 由 `range_dispatch(time)` 改为 `select(context_dimension)` 包住同一份 entries（overworld → `source: daytime`，fallback → `random`）；`items/compass.json` 的 `on_false` 同样包一层（overworld → `target: spawn`，fallback → 新增的 `none`）。
5. 其余属「增」：`context_dimension`、`view_entity`、`empty` 模型类型、`team` tint、`moon_phase` 时间源、`compass.target=none`、`special/head` 的 `animation`、items 顶层的 `hand_animation_on_swap`。红线 12 不补齐。
6. 纹理、字体与模型加载是内部重构：`AbstractTexture` 缓存 wrap/filter 并新增 `setClamp`、`TextureAtlas` 调整过滤时机、`ItemStackModelLoader` 换成 `ClientItemInfoLoader`、`ClientItem` 多出 `properties`。
7. 唯一的失败语义变化在纹理注册：`TextureManager.registerAndLoad` 新增 `loadContentsSafe`，坏纹理改为记 error 并回退 missing 纹理，不再整次崩溃（CrashReport 标题 `Registering texture` → `Uploading texture`）。
8. **项目实现已补齐**：`case 46` 调用 `ItemModel46Upgrades`，递归迁移全部命名空间的 `items/**/*.json`：改名 `holder_type`、为 `time` 补 `source`（必要时包 `select/context_dimension`）、对无法格式化的 `local_time` pattern 告警。第 2、3 条不再整份失效。

## 1. 版本跃迁与文件分组

| 分组 | 文件 | 数量 |
|------|------|------|
| 物品模型属性与 tint | `client/color/item/**` 10 + `client/renderer/item/**` 14 | 24 |
| 纹理、字体与图集 | `client/renderer/texture/**` 6 + `client/gui/font/**` 2 | 8 |
| 模型加载 | `client/resources/model/**` | 4 |
| 渲染器、UI 与玩家 | `ItemInHandRenderer`、`RenderStateShard`、`SectionRenderDispatcher`、`EntityRenderDispatcher`、`SkullSpecialRenderer`、`BundleMouseActions`、`AbstractSliderButton`、`ChatSelectionScreen`、`LocalPlayer` | 9 |
| 数据生成与版本锚点 | `client/data/models/**` 3 + `ReportEnvironment` 1 | 4 |
| **合计** | | **49** |

### 1.1 快照与资产差分

- `pack_version`：resource 45 → 46，data 60 → 60（本边界只动客户端资源）。
- 变更 4 个文件：`items/clock.json`、`items/compass.json`、`lang/en_us.json`、`lang/deprecated.json`。
- `lang/en_us.json`：键数 7000 → 7000（新增 0、删除 0），仅 `item.op_block_warning.line2` 的值由 `Placing this item might lead to command execution` 改为 `Use of this item might lead to command execution`。
- `lang/deprecated.json`：`removed` 241 不变；`renamed` 新增 3 条（`item.op_block_warning.line1/2/3` → `item.op_warning.line1/2/3`）。
- `shaders/`、`textures/`、`font/`、`atlases/`、`blockstates/`、`models/`、`particles/` 零变化。

## 2. 变更分类与红线 12–14 判定

### 2.1 物品模型 schema：改

| JSON 位置 | 45 的写法 | 46 的要求 | 旧包后果 | 处置 |
|-----------|-----------|-----------|----------|------|
| `select` 的 `property` | `minecraft:holder_type` | `minecraft:context_entity_type` | 整份模型解码失败 | 改（纯改名） |
| `range_dispatch` 的 `property: minecraft:time` | `natural_only`（可选，默认 `true`） | `source` 必填（`random`/`daytime`/`moon_phase`） | 整份模型解码失败 | 改（按维度分流需包 `select`） |
| `select` 的 `property: minecraft:local_time` | `pattern` 任意 | `pattern` 必须能格式化一次 | 整份模型解码失败 | 改不了 → 告警 |

### 2.2 纯新增：增（红线 12 不处理）

`context_dimension`、`context_entity_type`（新 id）、`view_entity`、`empty` 模型类型、`team` tint、`moon_phase` 时间源、`compass.target=none`、`special/head` 的 `animation`、items 顶层 `hand_animation_on_swap`。

### 2.3 引擎内部：零文件格式影响

纹理对象（`AbstractTexture`/`ReloadableTexture`/`OverlayTexture`/`TextureAtlas`/`SpriteContents`/`TextureManager`）、字体上传、模型加载器重构、tint 源签名、UI 与区块渲染。

### 2.4 语言文件

`en_us.json` 与 `deprecated.json` 属原版自身维护，作者覆盖只会遮蔽自己的键，不迁移。

## 3. 子文档索引

| 文档 | 覆盖 |
|------|------|
| [item-model-schema.md](item-model-schema.md) | `holder_type` 改名、`time.source` 必填、`local_time` 校验、新类型与失败语义 |
| [texture-and-model-loading.md](texture-and-model-loading.md) | 纹理对象与过滤/clamp、字体上传、`ClientItemInfoLoader` 与 `ClientItem.properties` |
| [java-and-ui-refactors.md](java-and-ui-refactors.md) | tint 源签名、手中物品交换动画、指南针语义、UI/玩家/区块渲染、数据生成器 |

## 4. 迁移实现对比与结论

| 变更 | 类别 | 项目实现 | 落点 |
|------|------|----------|------|
| `holder_type` → `context_entity_type` | 改 | 已实现 | `ItemModel46Upgrades.rewriteProperty` |
| `time` 的 `source` 必填 | 改 | 已实现 | `ItemModel46Upgrades.rewriteTime` |
| `local_time` 校验收紧 | 改不了 | 已实现（告警） | `ItemModel46Upgrades.checkLocalTime` |
| 新增类型/字段 | 增 | 不处理 | 红线 12 |
| 纹理与加载内部重构 | 引擎 | 无需 | — |

### 4.1 结论

- **已实现**：`IntermediatePackUpgrades` 的 `case 46` 调用 `ItemModel46Upgrades.apply`，递归遍历全部命名空间的 `items/**/*.json`（属性 id 是全局注册表，任何命名空间都能引用 `minecraft:holder_type`）。
- `holder_type`：`property` 的 `minecraft:holder_type`（含裸名）改为 `minecraft:context_entity_type`，`cases` 内容不动。
- `time`：`natural_only=false` → 补 `source: daytime`（精确等价）；缺省或 `true` → 把该 `range_dispatch` 节点复制两份并包一层 `select/context_dimension`（overworld → `daytime`，fallback → `random`），与原版 `clock.json` 同构；已有 `source` 时只删掉被忽略的 `natural_only`。
- `local_time`：用 `SimpleDateFormat`（与游戏同一实现）试格式化一次，失败则逐文件告警，文件保持原样（pattern 无法自动修复）。
- 测试：[IntermediateFormat46UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat46UpgradeTest.java)（10 用例：改名含裸名、`natural_only=false`、默认包装、已有 `source`、非法/合法 pattern、自定义命名空间、嵌套节点、普通模型不动）。

## 5. 观察项

1. `time` 的 `select` 方案对「自然维度但不是 overworld」的自定义维度不等价；原版自己也只按 overworld 判定。
2. `holder_type` 的 case 键是 `entity_type` registry key，改名不影响 case 内容。
3. `natural_only` 在新 codec 下被静默忽略（MapCodec 不拒绝未知字段），真正失败的是缺少 `source`。
4. `compass.target=spawn` 的取值逻辑同时改了（`CompassItem.getSpawnPosition` → `GlobalPos.of(dimension, getSharedSpawnPos)`），JSON 结构不变。
5. `TextureManager` 的宽容只覆盖 `registerAndLoad`；reload 路径未变。
6. `en_us` 只有 1 处值改动，`deprecated` 的 `renamed` +3 是原版语言簿记。
