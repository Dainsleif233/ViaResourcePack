# 物品模型属性与特殊渲染器（format 44 → 45）

> 依据 `refer/diff/44-45.patch` 中 `client/renderer/item/properties/**`、`client/renderer/special/**`、`Sheets`、`SkullBlockRenderer`、`BlockRenderDispatcher`、`TextureSlots` 等文件，行号为补丁行号。结论与资产差分见 [README.md](README.md)。

## 1 `condition` 属性的增删

属性 id 在 `ConditionalItemModelProperties.ID_MAPPER` 里全局注册（补丁 :1531），任何命名空间的 `items/*.json` 都能引用：

| 属性 id | 45a | 46a | 说明 |
|---|---|---|---|
| `minecraft:xmas` | `IsXmas`（:1805 删除） | 删除 | 值在 codec 构造时算一次：`MapCodec.unit(IsXmas::new)`，无参构造 `this(ChestRenderer.xmasTextures())` |
| `minecraft:shift_down` | `IsShiftDown`（:1759 删除） | 删除 | `get` 返回 `Screen.hasShiftDown()` |
| `minecraft:extended_view` | 无 | `ExtendedView`（:1601） | `itemDisplayContext == ItemDisplayContext.GUI && Screen.hasShiftDown()` |
| `minecraft:keybind_down` | 无 | `IsKeybindDown`（:1703） | 必填 `keybind` 字段，值必须是已注册的 `KeyMapping` 名，否则 `Invalid keybind: <name>`；`get` 返回 `keybind.isDown()` |

条件属性的接口同时改了签名：`ConditionalItemModelProperty.get(...)` 增加 `ItemDisplayContext` 参数（:1546），所以 `extended_view` 才可能区分 GUI 与手持。

## 2 `xmas`：完全等价的改写

45a 的语义是 `ChestRenderer.xmasTextures()`，即「今天是 12-24、12-25 或 12-26」。26.4 的实现是 `src/net/minecraft/util/SpecialDates.java`：`CHRISTMAS_RANGE` 为这三个日期，`isExtendedChristmas() = CHRISTMAS_RANGE.contains(dayNow())`，`dayNow() = MonthDay.from(ZonedDateTime.now())`。

46a 原版自己的 `items/chest.json` 就是这么改的（资产差分里唯一两份定义变更之一）：

```json
{
  "model": {
    "type": "minecraft:select",
    "property": "minecraft:local_time",
    "pattern": "MM-dd",
    "cases": [ { "when": ["12-24", "12-25", "12-26"], "model": { "type": "minecraft:special", "base": "minecraft:item/chest", "model": { "type": "minecraft:chest", "texture": "christmas" } } } ],
    "fallback": { "type": "minecraft:special", "base": "minecraft:item/chest", "model": { "type": "minecraft:chest", "texture": "normal" } }
  }
}
```

- `local_time`（:1871）：`pattern` 必填，格式化为字符串；`locale` 缺省 `""`（根 locale），`time_zone` 可选（未知时区报 `Unknown timezone`）。不写 `time_zone` 时用 JVM 默认时区，与 `ZonedDateTime.now()` 同源。
- `select` 的 `when` 用 `nonEmptyList` 编码，单个字符串与数组都合法；`fallback` 对应原来的 `on_false`。
- 唯一差别是刷新时机：`IsXmas` 的值在资源加载时固定，`local_time` 每秒重算一次。跨过零点时新版会更早生效。

## 3 `shift_down`：没有完全等价物

| 写法 | 生效条件 | 与旧 `shift_down` 的关系 |
|---|---|---|
| 旧 `shift_down` | 任意上下文按下 Shift（GLFW 修饰键，左右 Shift 都算） | 基准 |
| `extended_view` | 只在 GUI 上下文（`ItemDisplayContext.GUI`）且按下 Shift | 仅在 GUI 内等价，世界中/手持时永远为 false |
| `keybind_down` + `keybind: "key.sneak"` | 跟随玩家的潜行按键绑定（默认左 Shift），任意上下文 | 默认绑定下接近旧语义，但重绑定后不同，且不再响应右 Shift |

所以 `shift_down` 只能按用途选一种近似，不能宣称等价。项目取 `keybind_down` + `keybind: "key.sneak"`（保住世界内按住 Shift 的行为，默认绑定下 GUI 也等价），并在逐文件告警里说明这是近似。

## 4 `select` 的新属性与 `has_component` 的 `ignore_default`

- `local_time`（:1871）与 `holder_type`（:1836，返回骑乘/持有实体的 `EntityType` key，无实体时为 `null`）注册在 `SelectItemModelProperties`（:1957）。
- `HasComponent`（:1648）从 record(type) 变为 record(type, boolean ignoreDefault)，codec 增加 `Codec.BOOL.optionalFieldOf("ignore_default", false)`，`get` 在 `ignoreDefault` 时改用 `itemStack.hasNonDefault(type)`。缺省 false 与原行为一致。
- 这些都是「增」：旧包不写字段就走缺省，红线 12 不补齐。

## 5 特殊渲染器（增）

- `special/head`（`SkullSpecialRenderer`，:2030）：新增可选 `texture`，值会拼成 `textures/entity/<值>.png`，覆盖原皮肤/类型贴图。
- 新增类型 `standing_sign` / `hanging_sign`（:1968、:2217）：字段 `wood_type` 必填、`texture` 可选；`Sheets.createSignMaterial` 给值加前缀 `entity/signs/`，`createHangingSignMaterial` 加 `entity/signs/hanging/`。
- `SpecialModelRenderers`（:2103）注册墙上的头与旗帜、所有站立的/悬挂的告示牌；`WITHER_SKELETON_SKULL` 的 `Types` 从 `SKELETON` 改为 `WITHER_SKELETON`。
- `BlockRenderDispatcher.renderSingleBlock` 不再按 `RenderShape` 分支，总是先画模型再调特殊渲染器：这是渲染路径统一，不改变资源文件。
- 旧包不写 `texture` 时走原来的贴图（`Optional.empty()`），逐字节兼容。

## 6 项目现状

`IntermediatePackUpgrades` 的 `case 45` 调用 `ItemModel45Upgrades.apply`：递归遍历全部命名空间的 `items/**/*.json`，`xmas` 改写为 `select`+`local_time`，`shift_down` 改写为 `keybind_down`(`key.sneak`)，并逐文件告警。单测见 `IntermediateFormat45UpgradeTest`。
