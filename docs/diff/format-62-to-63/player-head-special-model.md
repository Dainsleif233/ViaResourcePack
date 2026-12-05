# 玩家头 special 模型拆分（62 → 63）

## 1 资源侧

`assets/minecraft/items/player_head.json`（174 → 157 B）：

```json
// 62（25w21a）
{
  "model": {
    "type": "minecraft:special",
    "base": "minecraft:item/template_skull",
    "model": {
      "type": "minecraft:head",
      "kind": "player"
    }
  }
}
```

```json
// 63（1.21.6-pre1）
{
  "model": {
    "type": "minecraft:special",
    "base": "minecraft:item/template_skull",
    "model": {
      "type": "minecraft:player_head"
    }
  }
}
```

其余 `items/*_head.json`（骷髅、凋灵骷髅、僵尸、苦力怕、龙、猪灵）没有变化，仍是 `head` + `kind`。

## 2 代码侧

- `SpecialModelRenderers`（补丁 :4557-4590）：`PLAYER_HEAD`/`PLAYER_WALL_HEAD` 从 `SkullSpecialRenderer.Unbaked(Types.PLAYER)` 改为 `PlayerHeadSpecialRenderer.Unbaked()`；`ID_MAPPER` 保留 `head`，新增 `player_head`。
- 新增 `PlayerHeadSpecialRenderer`（补丁 :4264-4381）：
  - `extractArgument` 读 `DataComponents.PROFILE`，`pollResolve()` 后调 `skinManager.getInsecureSkin(gameProfile, null)`，按 `ResolvableProfile` 缓存 `PlayerHeadRenderInfo`；
  - `render` 用 `SkullBlockRenderer.getPlayerSkinRenderType(...)`（`entityTranslucent`）；
  - `Unbaked.MAP_CODEC` 是无字段的 `MapCodec.unit`。
- `SkullSpecialRenderer`（补丁 :4451-4533）改为 `NoDataSpecialModelRenderer`：
  - 不再读 `PROFILE`，`RenderType` 在 bake 时一次性固定；
  - `getRenderType(Type, ResolvableProfile)` 拆成 `getSkullRenderType(Type, ResourceLocation)` 与 `getPlayerSkinRenderType(ResourceLocation)`（补丁 :3633-3662）。
- `SkinManager.getInsecureSkin(GameProfile, PlayerSkin)` 新重载（补丁 :4650-4669）。
- `ItemModelResolver.fixupSkullProfile`（异步补全未解析的 profile）删除（补丁 :3916-3940）。

## 3 语义差异

- 旧 JSON 仍能解码（`head` codec 未删），但玩家头不再从 `profile` 取皮肤：`SkullSpecialRenderer` 是无数据渲染器，bake 时固定的 `RenderType` 只能来自 `SKIN_BY_TYPE`/默认值。
- 自定义贴图：`head` codec 仍有 `texture`/`texture_override`，`player_head` 没有；带自定义贴图的玩家头保持 `head` 更合适。
- profile 的异步解析与回填被移除，客户端改在 `PlayerHeadSpecialRenderer` 里按需取。

## 4 迁移口径

- 已由 `ItemModel63Upgrades` 实现：只改 `items/*.json` 中恰好是 `{"type":"minecraft:head","kind":"player"}` 两个字段的节点，改写为 `{"type":"minecraft:player_head"}`。
- `kind` 为其他值、带 `texture`/`animation`、或结构不匹配 → 保持原样并告警。
- 扫描全部命名空间（special 类型 id 是全局解析的，与 46 的属性 id 同理）。

## 5 测试

- `IntermediateFormat63UpgradeTest`：旧 `player_head.json` → 新形式；新形式不动；`kind:"skeleton"` 不动；带 `texture` 的玩家头只告警；自定义命名空间同样迁移。
