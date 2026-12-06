# 84.0 物品模型与特殊模型渲染器

## 1 `minecraft:end_cube`（新增类型，红线 12）

- 新文件 `net/minecraft/client/renderer/special/EndCubeSpecialRenderer.java`（+75 行）：
  - `Type` 枚举只有 `PORTAL`、`GATEWAY`，`CODEC = StringRepresentable.fromEnum(Type::values)`；
  - `Unbaked` record 的 `MapCodec` 只声明必填字段 `effect`
    （`refer/diff/83.0-84.0.patch:17673`）：
    `i -> i.group(EndCubeSpecialRenderer.Type.CODEC.fieldOf("effect").forGetter(EndCubeSpecialRenderer.Unbaked::effect))`。
- 注册：`SpecialModelRenderers.ID_MAPPER.put(Identifier.withDefaultNamespace("end_cube"), EndCubeSpecialRenderer.Unbaked.MAP_CODEC)`
  （`:17871`）。
- 使用：内置方块模型给 `Blocks.END_GATEWAY` 用 `Type.GATEWAY`，给 `Blocks.END_PORTAL` 用
  `Type.PORTAL` + `TheEndPortalRenderer.TRANSFORMATION`（`:13799-13801`）；`AbstractEndPortalRenderer`
  相应重构（83 行、2 hunk）。渲染效果与末地传送门/末地折跃门方块一致。

旧包不可能包含这个类型，属于「增」：不迁移、不补齐，交由原版默认。

## 2 铜傀儡雕像的 `transformation` 上移

- 资产：8 个 `items/{,exposed_,oxidized_,weathered_,waxed_...}copper_golem_statue.json` 变更。
  - 83.0：`transformation` 写在 `fallback` 的 `minecraft:special` 里（只有站姿生效）；
  - 84.0：`transformation` 移到外层 `minecraft:select`，对所有 `copper_golem_pose` 分支生效。
- 数据生成器同步改动：`refer/diff/83.0-84.0.patch:286-290`；`ItemModelUtils` 新增
  `select(Transformation, SelectItemModelProperty, fallback, cases)` 重载（`:343-349`、`:383-388`）。
- Codec 证据：整个补丁只有 1 处 `fieldOf`/`optionalFieldOf`/`Codec.` 变化（`end_cube` 的 `effect`），
  `minecraft:special` 与 `minecraft:select` 两处都仍接受 `transformation`。
- 结论：原版自己的数据整理，旧包（83.0 写法）在 84.0 仍然合法，不需要迁移。

## 3 箱子资源结构重做

- 新文件 `MultiblockChestResources<T>(T single, T left, T right)`，提供 `select(ChestType)` 与
  `map(Function)`。
- `ChestSpecialRenderer` 的常量从单个 `Identifier` 改为 `MultiblockChestResources<Identifier>`：
  `REGULAR`、`TRAPPED`、`CHRISTMAS`、`COPPER_UNAFFECTED`、`COPPER_EXPOSED`、`COPPER_WEATHERED`、
  `COPPER_OXIDIZED`、`ENDER_CHEST`；`Sheets` 通过 `CHEST_MAPPER::apply` 映射为 `SpriteId`。
- 精灵 id 字符串没有变化（`normal`、`normal_left`、`normal_right`、`trapped`、`christmas`、
  `copper`、`copper_exposed` …），本边界的资产比对也没有箱子贴图的增删改。
- 结论：纯 Java 内部整理，对资源包不可见。

## 4 特殊模型渲染器接口调整

- `SpecialModelRenderer`/`NoDataSpecialModelRenderer` 的 `submit` 去掉 `ItemDisplayContext` 参数，
  改用 `PoseStack`、`SubmitNodeCollector`、`SpriteGetter` 等新参数；
  `ChestSpecialRenderer` 的 `submitModel` 调用也随之简化。
- `PlayerHeadSpecialRenderer` 与新增的 `PlayerFaceExtractor` 配合（玩家头像渲染拆分）。
- 这些是 Java API 变化，不影响物品模型 JSON。

## 5 结论

| 变化 | 类型 | 迁移 |
|------|------|------|
| `end_cube` 新特殊模型类型 | 增 | 不处理 |
| 铜傀儡雕像 `transformation` 位置 | 原版数据整理（Codec 兼容） | 不处理 |
| 箱子资源结构 | 内部重构 | 不处理 |
| `submit` 接口 | Java API | 不处理 |
