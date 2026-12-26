# 天体图集与 GUI 效果背景

> 依据 `refer/diff/69.0-70.0.patch` 与 `build/stage/vrp70/` 下 1.21.10 / 25w41a 两份客户端 JAR 的逐文件比对；格式号见 [README.md](README.md)。

## 1. 天体纹理

### 1.1 69.0 的读取方式

`SkyRenderer` 直接按固定资源路径读取三张图：

- `textures/environment/sun.png`（32×32）
- `textures/environment/moon_phases.png`（128×64，4×2 共 8 格）
- `textures/environment/end_flash.png`（64×64）

作者覆写这三张图即可替换天体外观，因此它们是旧包中合法存在的既有素材。

### 1.2 70.0 的读取方式

- 新增 `AtlasIds.CELESTIALS` 与 `Sheets.CELESTIAL_SHEET`，图集纹理是 `textures/atlas/celestials.png`。
- 新增 `atlases/celestials.json`：

```json
{ "sources": [ { "type": "minecraft:directory", "prefix": "", "source": "environment/celestial" } ] }
```

- 目录源扫描 `environment/celestial`，于是作者的贴图放到 `textures/environment/celestial/...` 就会被收进图集。
- 三张旧图从原版资源中删除。

### 1.3 逐字节 / 逐像素验证

| 旧资源（1.21.10） | 新资源（25w41a） | 结果 |
|---|---|---|
| `environment/sun.png` 32×32 | `environment/celestial/sun.png` | 逐字节相同 |
| `environment/end_flash.png` 64×64 | `environment/celestial/end_flash.png` | 逐字节相同 |
| `environment/moon_phases.png` 128×64 | `environment/celestial/moon/*.png` 8 张 32×32 | 8/8 逐像素相同 |

月相按旧图的 `i%4`（列）/ `i/4`（行）切分，与 8 张新精灵一一对应：

| 索引 | 精灵名 | `MoonPhase` 枚举 |
|---|---|---|
| 0 | `full_moon` | `FULL_MOON(0)` |
| 1 | `waning_gibbous` | `WANING_GIBBOUS(1)` |
| 2 | `third_quarter` | `THIRD_QUARTER(2)` |
| 3 | `waning_crescent` | `WANING_CRESCENT(3)` |
| 4 | `new_moon` | `NEW_MOON(4)` |
| 5 | `waxing_crescent` | `WAXING_CRESCENT(5)` |
| 6 | `first_quarter` | `FIRST_QUARTER(6)` |
| 7 | `waxing_gibbous` | `WAXING_GIBBOUS(7)` |

枚举顺序取自 70.0 对应的源码参考 `b8d5db91c` 的 `client/net/minecraft/world/level/MoonPhase.java`，索引即旧图的格子序号。

旧三路径在 25w41a 的类常量池中 0 命中，说明新版只按图集读取。

### 1.4 项目实现

- `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:50-53`：`AliasFiles.texture("environment/sun", "environment/celestial/sun")`、`.../end_flash`、`CelestialMoonUpgrade.apply(workspace)`。
- `AliasFiles`（同文件 :562 的嵌套类）复制 PNG 与边车、保留来源；来源保留的注释说明是为了不受管理的 shader/CIT 等引用。
- `CelestialMoonUpgrade`：`UpgradePng.scaledSheet(128, 64)` 后按 `i%4`/`i/4` 写 8 张，目标已存在则跳过，不删源图。

结论：作者覆写三张旧图时，新版都能拿到等价的天体外观；保留旧图不影响加载。

### 1.5 边界

- 月相带 `.mcmeta` 时 `CelestialMoonUpgrade` 只警告、不拆分：带 animation 的 128×64 未必还是 4×2 布局，保守拒绝是合理的；若边车只是 blur/clamp，可以拆分后丢弃边车。
- `sun`/`end_flash` 的 `.mcmeta` 由 `AliasFiles` 作为冲突单元一并复制。

## 2. GUI 效果背景

### 2.1 69.0：两张图

- `textures/gui/sprites/container/inventory/effect_background_large.png`：120×32，142 B。
- `textures/gui/sprites/container/inventory/effect_background_small.png`：32×32，119 B。
- 两者都没有 `.mcmeta`（默认 stretch）。

### 2.2 70.0：一张 nine_slice + 新的 ambient

- 新增 `effect_background.png`：32×32，119 B，与旧 `small` 逐字节相同。
- 新增 `effect_background.png.mcmeta`：`{"gui":{"scaling":{"type":"nine_slice","width":32,"height":32,"border":4}}}`。
- 新增 `effect_background_ambient.png`：32×32，140 B，与两张旧图都不同；边车同上。
- 两张旧图删除，且在 25w41a 常量池 0 命中，已无消费者。

### 2.3 判定

- 旧 `small` 与新背景逐字节相同 ⇒ 可以无损迁移到新路径，并补上 nine_slice 边车（新版由 nine_slice 缩放）。
- 旧 `large` 120×32 没有等价目标：新版只有一张 32×32 的 nine_slice，宽布局靠拉伸中间区域。
- 旧图无消费者 ⇒ 红线 13 的「删」；项目已在 70 节点处置（`Gui70Upgrades`），见 §2.4。

### 2.4 项目落地（已实现）

1. 有 `small`、无新 `effect_background.png` → 复制 PNG 到新路径；无边车时写 nine_slice 边车；告警。
2. 只有 `large` → 告警说明无等价目标，保留（贴图不删口径）。
3. 两张都有 → 以 `small` 为准，`large` 告警。
4. 作者 `small` 不是 32×32 时不要写 nine_slice 边车，只复制并告警。

- 实现：[Gui70Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/modern/Gui70Upgrades.java)；尺寸不是 32×32 时不写边车，旧 `small` 的 `.mcmeta` 不复制只告警；测试见 [ModernFormat70UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat70UpgradeTest.java) 的 5 个效果背景用例。

## 3. 边车新字段：darkened_cutout_mipmap

- 70.0 给 13 个叶子/树根边车写入 `{"texture":{"darkened_cutout_mipmap":true}}`。
- `TextureMetadataSection` 新增可选字段（默认 `false`），`SpriteResourceLoader` 读出后传给 `SpriteContents`，影响 cutout 贴图的 mipmap 变暗。
- 旧包不写该字段 → 默认 false；作者只覆写贴图、不覆写边车时，原版新边车仍生效 ⇒ 属「增」，不迁移（红线 12–13）。
