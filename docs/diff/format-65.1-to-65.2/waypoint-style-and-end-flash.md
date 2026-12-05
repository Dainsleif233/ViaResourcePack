# waypoint_style 与末地闪光（65.1 → 65.2）

本文是 [README.md](README.md) 的子文档，记录本边界里两条与资源包内容有关的运行期语义变化：`WaypointStyle` 与末地闪光。

## 1. WaypointStyle

`net/minecraft/client/resources/WaypointStyle.java`（+24/−6）：

- 新增常量 `ICON_LOCATION_PREFIX = "hud/locator_bar_dot/"`（`@VisibleForTesting`），值与原构造器里的前缀相同，只是抽出来。
- `validate()` 由 `private` 改为 `public`（`@VisibleForTesting`），并新增两条校验：
  - `sprites` 为空 → `Must have at least one sprite icon`；
  - `nearDistance <= 0` → `Near distance (N) must be greater than zero`；
  - 之后仍是原来的 `nearDistance >= farDistance` → `Far distance (F) cannot be closer or equal to near distance (N)`。
- `sprite(float f)` 的选图规则变化：

| 距离 | 65.1 | 65.2 |
|---|---|---|
| `f <= near` / `f < near` | 第一个 | 第一个（边界从 `<=` 改为 `<`） |
| `f >= far` | 最后一个 | 最后一个（不变） |
| 中间、只有 1 个图标 | `lerpInt(t, 0, 1)` | 第一个 |
| 中间、恰好 3 个图标 | `lerpInt(t, 0, 3)` | 第二个 |
| 中间、其他数量 | `lerpInt(t, 0, size)` | `lerpInt(t, 1, size - 1)` |

对包的影响：作者覆写 `assets/minecraft/waypoint_style/*.json` 时，空 `sprites` 或非正 `near_distance` 现在会被 codec 拒绝（旧版能加载），多图标样式的显示图标与旧版不同。JSON 结构没变，属代码侧行为，无法用迁移修复，只记录。

## 2. LocatorBarRenderer

`net/minecraft/client/gui/contextualbar/LocatorBarRenderer.java`（+48/−40）：

- `this.minecraft.cameraEntity` 改为 `this.minecraft.getCameraEntity()` 并判空（相机实体字段在 `Minecraft` 里改成私有 + `setCameraEntity`）。
- 偏转角、俯仰方向的计算改用 `TickRateManager` 与 `PartialTickSupplier`：实体被冻结时用不同的 partial tick。
- 显示边界由 `d <= -61` / `d > 60` 改为 `d <= -60` / `d > 60`。
- 图标水平偏移由 `(int)` 截断改为 `Mth.floor`。

这些都不改变包内文件。

## 3. 末地闪光

- **新纹理**：`textures/environment/end_flash.png`（1341 B，唯一新增资产），由 `SkyRenderer.END_LIGHT_LOCATION` 引用。
- **`EndFlashState`（新类）**：每 600 tick 用 `RandomSource.create(seed)` 生成一组参数——开始偏移 0–200 tick、持续 100–`min(380, 600 − offset)` tick、`xAngle` −60°–10°、`yAngle` −180°–180°；强度是正弦曲线，强度越过 0.1 时触发音效。
- **`SkyRenderer.renderEndFlash`**：在 `y = 100` 处画 60×100 的四边形，`RenderType.celestial(END_LIGHT_LOCATION)`，颜色为 `ARGB.color(intensity, -1)`。
- **`LevelRenderer`**：`SkyType.END` 时在 end sky 之后按强度 > 1e-5 绘制闪光。
- **`DimensionSpecialEffects`**：`forceBrightLightmap` 字段删除，换成 `hasEndFlashes`；`EndEffects` 由 `(END, true, false)` 变为 `(END, false, true)`（`constantAmbientLight` 仍为 false），`NetherEffects` 由 `(NONE, false, true)` 变为 `(NONE, true, false)`（`constantAmbientLight` 仍为 true）。
- **`LightTexture`**：`hasEndFlashes` 时 `SkyLightColor` 用 `(0.9, 0.2, 1.0)`、`AmbientColor` 用 `(0.99, 1.12, 1.0)`，亮度取 `EndFlashState.getIntensity(f)`；详见 [lightmap-and-shaders.md](lightmap-and-shaders.md)。
- **声音**：新增 `DirectionalSoundInstance`（按相机朝向定位、`Attenuation.NONE`），语言文件新增 `subtitles.weather.end_flash`。

## 4. 迁移判定

- `end_flash.png` 属红线 12「增」：旧包不可能已有这个文件，不补齐、不伪造。
- `waypoint_style` 的校验与插值是代码逻辑，包内 JSON 结构未变，不可迁移；只在文档与告警里记录。
- 末地维度不再「整片提亮」，改为闪光状态驱动；这属于原版行为变化，旧包没有可对应的资源定义。
