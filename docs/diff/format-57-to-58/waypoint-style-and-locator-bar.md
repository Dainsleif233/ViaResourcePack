# waypoint_style 与定位条圆点

## 1 新增资源类型：`waypoint_style/*.json`

### 1.1 加载路径

- `WaypointStyleManager extends SimpleJsonResourceReloadListener<WaypointStyle>`，`ASSET_LISTER = FileToIdConverter.json("waypoint_style")`（补丁 :3149）。
- 资源位置：`assets/<namespace>/waypoint_style/<path>.json`；键是 `ResourceKey<WaypointStyleAsset>`（`WaypointStyleAssets.ROOT_ID` + 文件 id）。
- 原版自带 `assets/minecraft/waypoint_style/default.json`：
  ```json
  {
    "sprites": [
      "minecraft:default_0",
      "minecraft:default_1",
      "minecraft:default_2",
      "minecraft:default_3"
    ]
  }
  ```

### 1.2 Codec

`WaypointStyle(int nearDistance, int farDistance, List<ResourceLocation> sprites, List<ResourceLocation> spriteLocations)`：

| 字段 | 类型 | 缺省 | 约束 |
|---|---|---|---|
| `near_distance` | int | 128 | 0–60000000 |
| `far_distance` | int | 332 | 0–60000000，必须严格大于 `near_distance` |
| `sprites` | 非空 ResourceLocation 列表 | 必填 | 构造时每项加前缀 `hud/locator_bar_dot/` |

- `sprite(distance)`：≤ near 取第一张，≥ far 取最后一张，中间按 `Mth.lerpInt` 取索引。
- 解析失败或找不到样式时，`WaypointStyleManager.get()` 回退 `MISSING = new WaypointStyle(0, 1, List.of(missingno))`。

### 1.3 判定

**增**：旧格式资源包不可能带这个类型；新版本新增的资源类型一律不补齐（红线 12）。作者的 `icon.style` 指向旧版本不存在的样式时，原版回退 default。

## 2 定位条圆点：7×7 单图 → 9×9 多档

### 2.1 旧实现（25w16a）

- `LOCATOR_BAR_DOT = hud/locator_bar_player`，`DOT_SIZE = 7`，`BAR_PADDING = 1`。
- 透明度由 `icon.alphaFade`（near/far 距离与 alpha）插值，再乘颜色：
  `blitSprite(GUI_TEXTURED, LOCATOR_BAR_DOT, k + m, i - 1, 7, 7, ARGB.color(alpha, color))`。

### 2.2 新实现（25w17a）

- `DOT_SIZE = 9`，`ARROW_LEFT = 1`，`LOCATOR_BAR_DOT` 常量删除。
- 每帧取 `WaypointStyle style = minecraft.getWaypointStyles().get(icon.style)`，`ResourceLocation sprite = style.sprite(distance)`。
- `blitSprite(GUI_TEXTURED, sprite, k + m, i - 2, 9, 9, color)`；箭头 `blitSprite(..., k + m + 1, i + o - 1, 7, 5)`（去掉 alpha 参数）。
- 水平偏移 `m = (int)(yaw * 173.0 / 2.0 / 60.0)`（旧为 174 与 `Mth.floor`）。

### 2.3 精灵清单（逐文件实测）

| 文件 | 25w16a | 25w17a |
|---|---|---|
| `hud/locator_bar_player.png` | 7×7，125 B | **不存在** |
| `hud/locator_bar_dot/default_0.png` | — | 9×9 |
| `hud/locator_bar_dot/default_1.png` | — | 9×9 |
| `hud/locator_bar_dot/default_2.png` | — | 9×9 |
| `hud/locator_bar_dot/default_3.png` | — | 9×9 |
| `hud/locator_bar_dot/bowtie.png` | — | 9×9（25w17a 常量池无引用） |
| `hud/locator_bar_background.png` | 12×5 | 12×5（未变） |
| `hud/locator_bar_arrow_up/down.png` | 14×5 + animation | 14×5 + animation（未变） |

### 2.4 旧图能不能迁移

不能等价迁移：

- 尺寸 7×7 → 9×9，绘制锚点也从 `i - 1` 变 `i - 2`。
- 旧图是单张，靠 alpha 渐隐表达远近；新图是 4 张按距离切换的离散档位，且档位由 `waypoint_style` JSON 决定。
- 由旧图推导 4 张新图属于重画，红线 12 禁止。

处置（已实现）：旧图在 25w17a 无消费者（常量池实测 25w16a 只有 `fxg.class`，25w17a 0 命中）。项目把它复制到 `hud/locator_bar_dot/locator_bar_player.png` 并写单精灵 `waypoint_style/default.json`，旧图保留；距离档位与 alpha 渐隐无法保留，`.mcmeta` 不复制。已有 `waypoint_style/default.json` 或目标精灵时不覆盖、只告警。
