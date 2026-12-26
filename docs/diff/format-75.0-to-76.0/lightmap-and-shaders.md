# 光照贴图契约与着色器变更（75.0 → 76.0）

## 1. LightmapInfo：std140 布局

75.0 的 `lightmap.fsh`：

```glsl
layout(std140) uniform LightmapInfo {
    float AmbientLightFactor;
    float SkyFactor;
    float BlockFactor;
    float NightVisionFactor;
    float DarknessScale;
    float DarkenWorldFactor;
    float BrightnessFactor;
    vec3 SkyLightColor;
    vec3 AmbientColor;
} lightmapInfo;
```

76.0：

```glsl
layout(std140) uniform LightmapInfo {
    float SkyFactor;
    float BlockFactor;
    float NightVisionFactor;
    float DarknessScale;
    float BossOverlayWorldDarkeningFactor;
    float BrightnessFactor;
    vec3 BlockLightTint;
    vec3 SkyLightColor;
    vec3 AmbientColor;
    vec3 NightVisionColor;
} lightmapInfo;
```

std140 偏移（vec3 按 16 字节对齐）：

| 偏移 | 75.0 成员 | 76.0 成员 |
| --- | --- | --- |
| 0 | AmbientLightFactor | SkyFactor |
| 4 | SkyFactor | BlockFactor |
| 8 | BlockFactor | NightVisionFactor |
| 12 | NightVisionFactor | DarknessScale |
| 16 | DarknessScale | BossOverlayWorldDarkeningFactor |
| 20 | DarkenWorldFactor | BrightnessFactor |
| 24 | BrightnessFactor | （填充） |
| 32 | SkyLightColor | BlockLightTint |
| 48 | AmbientColor | SkyLightColor |
| 64 | — | AmbientColor |
| 80 | — | NightVisionColor |
| 块大小 | 60 | 92 |

Java 侧 `Lightmap` 在 `update(LightmapRenderState)` 里按新顺序写：`skyFactor, blockFactor, nightVisionEffectIntensity, darknessEffectScale, bossOverlayWorldDarkening, brightness, blockLightTint, skyLightColor, ambientColor, nightVisionColor`（`Std140Builder`，结构与上表一致）。

## 2. 旧覆写会怎样

旧 `lightmap.fsh` 的 9 个成员名都是它自己块里声明的，编译不会失败；最大读取落在偏移 48 + 12 = 60，小于新缓冲的 92 字节，也不会越界。但每个成员读到的是别人的数据：

| 旧成员 | 实际读到 |
| --- | --- |
| AmbientLightFactor | SkyFactor |
| SkyFactor | BlockFactor |
| BlockFactor | NightVisionFactor |
| NightVisionFactor | DarknessScale |
| DarknessScale | BossOverlayWorldDarkeningFactor |
| DarkenWorldFactor | BrightnessFactor |
| BrightnessFactor | 填充 0 |
| SkyLightColor | BlockLightTint |
| AmbientColor | SkyLightColor |

结果是亮度、夜视、黑暗效果全部错位，天空光颜色变成方块光染色，而游戏不会给出任何提示。

## 3. main() 的语义重写

75.0 的算法：方块光按暖色三次曲线生成基色 → 与 `AmbientColor` 按 `AmbientLightFactor` 混合 → 叠加天空光 → 一次 0.75 去饱和 → 仅在 `AmbientLightFactor == 0` 时按 `DarkenWorldFactor` 压暗、按 `DarknessScale` 相减 → clamp → `notGamma` 混合 → 再次 0.75 去饱和。夜视是在最后按最大分量把颜色归一化后混合。

76.0 的算法：

1. `block_level`/`sky_level` 仍由 `texCoord` 求出，`get_brightness(level) * BlockFactor/SkyFactor` 不变；
2. `color = max(AmbientColor, NightVisionColor * NightVisionFactor)`，取代基色与两种后处理；
3. 叠加 `SkyLightColor * sky_brightness`；
4. 方块光改为 `mix(BlockLightTint, vec3(1.0), 0.9 * parabolicMixFactor(block_level)) * block_brightness`，新增 `parabolicMixFactor(level) = (2 * level - 1)^2`；
5. `color = mix(color, color * vec3(0.7, 0.6, 0.6), BossOverlayWorldDarkeningFactor)`，压暗不再受环境光条件限制；
6. `color -= vec3(DarknessScale)`，同样无条件；
7. clamp → `mix(color, notGamma(color), BrightnessFactor)`，末尾不再去饱和。

对应 Java 侧：`AmbientLightFactor` 的职责并入了 `AmbientColor`（由 `EnvironmentAttributes.AMBIENT_LIGHT_COLOR` 提供），`DarkenWorldFactor` 更名为 `BossOverlayWorldDarkeningFactor`（`GameRenderer.getBossOverlayWorldDarkening`），并新增 `BlockLightTint`、`NightVisionColor`（`BLOCK_LIGHT_TINT`、`NIGHT_VISION_COLOR` 属性）与 `SkyLightFactor/SkyLightColor`。

## 4. 其余 8 个着色器

- **entity.vsh / entity.fsh**：给 `Sampler1`、`overlayColor` 包上 `#ifndef NO_OVERLAY`（`lightMapColor` 的 `#ifndef EMISSIVE` 在 61 已有）。宏只是条件编译，旧覆写没有这些守卫也照样编译。
- **particle.vsh / terrain.vsh**：`#moj_import <minecraft:smooth_lighting.glsl>`，把 `texelFetch(Sampler2, UV2 / 16, 0)` / 本地 `minecraft_sample_lightmap` 换成 include 里的 `texture(lightMap, clamp(uv / 256.0 + 0.5 / 16.0, ...))`。旧覆写自带定义，仍自足。
- **rendertype_crumbling.vsh、rendertype_entity_alpha.vsh、rendertype_item_entity_translucent_cull.vsh**：`UV1`/`UV2` 由 `vec2` 改为 `ivec2`。旧声明与整数属性之间按 GL 规则隐式转换，不会链接失败。
- **rendertype_text_background.fsh**：删除 `in vec2 texCoord0;`。对应的 vsh 在 75.0 与 76.0 都不输出该值，fragment 输入没有匹配输出时 GL 允许链接，删除只是清理。
- **smooth_lighting.glsl**：新文件，旧包不可能覆写它。

## 5. 迁移判定

只有 `lightmap.fsh` 需要迁移。可行的最小做法是「结构与原版一致才整份替换」：只对 75.0 原版的 9 成员块 + 原版正文生效，替换为 76.0 原版内容；作者改动过的一律告警保留。这样既修复了静默错位，又不会把作者的定制改坏或猜错。

已实现于 `core/src/main/java/top/syshub/viarp/convert/modern/Lightmap76Upgrades.java`（`ModernPackUpgrades` 的 `76.0` 分支）：比较时去掉行注释、空行并压缩空白，因此只改注释或缩进的旧文件也会被正确替换；成功时不告警（红线 15）。
