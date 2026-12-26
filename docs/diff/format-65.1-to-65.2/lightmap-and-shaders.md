# lightmap uniform 契约与着色器差异（65.1 → 65.2）

本文是 [README.md](README.md) 的子文档，记录 `shaders/core/lightmap.fsh` 与 `shaders/post/transparency.fsh` 在本边界的变化、对旧包覆写的影响、可实现的重写规则与测试清单。

## 1. 65.1 的 LightmapInfo

`assets/minecraft/shaders/core/lightmap.fsh`（2217 B）声明：

```glsl
layout(std140) uniform LightmapInfo {
    float AmbientLightFactor;
    float SkyFactor;
    float BlockFactor;
    int UseBrightLightmap;
    float NightVisionFactor;
    float DarknessScale;
    float DarkenWorldFactor;
    float BrightnessFactor;
    vec3 SkyLightColor;
} lightmapInfo;
```

`LightTexture` 按同一顺序写 uniform（std140 共 48 B）：

| 偏移 | 字段 | 来源 |
|---|---|---|
| 0 | `AmbientLightFactor` | `dimensionType().ambientLight()` |
| 4 | `SkyFactor` | 天空亮度（天空闪白时为 1，否则 `skyDarken * 0.95 + 0.05`） |
| 8 | `BlockFactor` | `blockLightRedFlicker + 1.5` |
| 12 | `UseBrightLightmap` | `effects().forceBrightLightmap() ? 1 : 0` |
| 16 | `NightVisionFactor` | 夜视强度 |
| 20 | `DarknessScale` | 黑暗效果系数 |
| 24 | `DarkenWorldFactor` | `renderer.getDarkenWorldAmount(f)` |
| 28 | `BrightnessFactor` | `max(0, gamma - j)` |
| 32 | `SkyLightColor` | `(g, g, 1) 与白色的 0.35 插值` |

着色器侧有三处消费它：`get_brightness` 把亮度曲线与 `AmbientLightFactor` 混合；`main` 用 `UseBrightLightmap` 在「亮光照」与常规路径间二选一；末尾的黑暗 clamp 只在 `UseBrightLightmap == 0` 时执行。

## 2. 65.2 的差异

结构体（2016 B）：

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

- 删除 `int UseBrightLightmap;`（4 B）。
- 末尾新增 `vec3 AmbientColor;`（std140 下 16 B，总长 48 → 64）。

`LightTexture` 同步：删掉 `putInt(...)`，在最后一个 `putVec3` 之前写入新的 `putVec3`。语义上 `SkyLightColor` 保持旧值（常规维度仍是 `(g, g, 1)` 的插值），新字段 `AmbientColor` 平时是白色、末地维度是 `(0.99, 1.12, 1.0)`，末地闪光时 `SkyLightColor` 改为 `(0.9, 0.2, 1.0)`。

函数体：

```glsl
// 65.1
float get_brightness(float level) {
    float curved_level = level / (4.0 - 3.0 * level);
    return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);
}
// 65.2
float get_brightness(float level) {
    return level / (4.0 - 3.0 * level);
}
```

```glsl
// 65.1
if (lightmapInfo.UseBrightLightmap != 0) {
    color = mix(color, vec3(0.99, 1.12, 1.0), 0.25);
    color = clamp(color, 0.0, 1.0);
} else {
    color += lightmapInfo.SkyLightColor * sky_brightness;
    color = mix(color, vec3(0.75), 0.04);
    vec3 darkened_color = color * vec3(0.7, 0.6, 0.6);
    color = mix(color, darkened_color, lightmapInfo.DarkenWorldFactor);
}
// 65.2
color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);
color = clamp(color, 0.0, 1.0);

color += lightmapInfo.SkyLightColor * sky_brightness;
color = mix(color, vec3(0.75), 0.04);
vec3 darkened_color = color * vec3(0.7, 0.6, 0.6);
color = mix(color, darkened_color, lightmapInfo.DarkenWorldFactor);
```

```glsl
// 65.1
if (lightmapInfo.UseBrightLightmap == 0) {
    color = clamp(color - vec3(lightmapInfo.DarknessScale), 0.0, 1.0);
}
// 65.2
color = clamp(color - vec3(lightmapInfo.DarknessScale), 0.0, 1.0);
```

Java 侧的 `DimensionSpecialEffects` 把 `forceBrightLightmap` 字段换成 `hasEndFlashes`（末地 `true`、下界 `false`；两维的 `constantAmbientLight` 不变），也就是「末地整片提亮」改成了「末地闪光状态 + 环境色」。

## 3. 旧包覆写的后果

旧着色器仍然能编译、能链接：它声明的 uniform 块是 48 B，而新缓冲有 64 B，GL 只要求绑定的范围不小于块大小。但字段会错位：

- `UseBrightLightmap` 读到 `NightVisionFactor` 的位模式；
- `NightVisionFactor` 读到 `DarknessScale`，`DarknessScale` 读到 `DarkenWorldFactor`，`DarkenWorldFactor` 读到 `BrightnessFactor`，`BrightnessFactor` 读到对齐填充（恒 0）；
- `SkyLightColor` 恰好仍在偏移 32，仍正确；新的 `AmbientColor` 完全不被消费。

可见后果：亮度/伽马设置失效（`BrightnessFactor` 恒 0），黑暗与夜视效果互相串位，开启夜视时会误走「亮光照」分支并跳过末尾的黑暗 clamp；末地的闪光环境色丢失。不会崩溃，只是画面长期不对。

## 4. 迁移规则

已实现：[Lightmap65Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/Lightmap65Upgrades.java)，入口是 [ModernPackUpgrades.java:62](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L62) 的 `65.2` 分支。

只处理精确路径 `assets/minecraft/shaders/core/lightmap.fsh`；大小写不同的条目（原版按精确路径加载，本来就不会被使用）与其他着色器、自定义命名空间不读不写。

1. **幂等检查**：文件不含 `lightmapInfo.UseBrightLightmap` → 静默跳过（已适配或完全自定义）。
2. **uniform 块**：删除整行 `int UseBrightLightmap;`；要求 `vec3 SkyLightColor;` 是块内最后一个字段，再在它之后插入同缩进的 `vec3 AmbientColor;`。
3. **get_brightness**：把 `float curved_level = ...` 与 `return mix(curved_level, 1.0, lightmapInfo.AmbientLightFactor);` 两行换成 `return level / (4.0 - 3.0 * level);`。
4. **主分支**：用大括号配对定位 `if (lightmapInfo.UseBrightLightmap != 0) { A } else { B }`，输出
   ```glsl
   color = mix(color, lightmapInfo.AmbientColor, lightmapInfo.AmbientLightFactor);
   color = clamp(color, 0.0, 1.0);
   ```
   与一个空行，后接 `B` 去掉一层缩进的原文（保留作者在常规分支里的修改）。若 `A` 与原版 65.1 文本不同，改写成功后额外告警说明该分支被丢弃。
5. **末尾 clamp**：`if (lightmapInfo.UseBrightLightmap == 0) { C }` → 输出 `C` 并去掉一层缩进。
6. **复核**：改写后仍出现 `UseBrightLightmap` → 告警并保留文件（偏移仍会错位，留给作者决定），不猜测、不强行删除。

实现是原子的：任何一步的结构不匹配（缺字段、缺分支、大括号不成对、缩进不一致）都只告警、整份保留原文，并说明哪一步没匹配上；行尾（LF/CRLF）保持原样。

## 5. 边界情况与失败路径

| 情形 | 处置 |
|---|---|
| 包内文件与 65.1 原版逐字相同 | 规则 2–5 全部命中，得到与 65.2 原版语义等价的文件 |
| 作者只改了 `B` 段（常规路径） | 规则 4 保留 `B`，迁移成功 |
| 作者改了 `A` 段（亮光照路径） | 规则 4 丢弃 `A` 并告警（原版 65.2 也没有这条路径） |
| 作者改了 `get_brightness` 的结构 | 规则 3 不匹配 → 告警并整份保留原文 |
| 已适配 65.2 | 规则 1 静默跳过 |
| 作者删了某个 uniform 字段 | 结构不完整 → 告警保留，不尝试补字段名 |
| 只有 `UseBrightLightmap` 而没有标准分支 | 规则 4 不匹配 → 告警并整份保留原文 |
| 同时含 `UseBrightLightmap` 与 `AmbientColor`（半适配） | 告警保留，不再改动 |
| 非 `lightmap.fsh`（含别的命名空间、其他 core 着色器） | 不读不写 |
| 大小写不同（`Lightmap.fsh`） | 视为不会加载的文件，不处理 |

## 6. 测试清单

已由 `ModernFormat65MinorUpgradeTest`（8 例）覆盖：

1. 标准 65.1 文件 → 结构体 9 字段、无 `UseBrightLightmap`、两处分支被折叠、`get_brightness` 内联。
2. 作者改过 `B` 段 → `B` 的改动保留。
3. 作者改过 `A` 段 → `A` 被丢弃并告警。
4. 已适配的 65.2 文件 → 字节不变、无告警。
5. 无法识别的结构（没有 `LightmapInfo` 块）→ 告警、文件保留。
6. 同时含 `UseBrightLightmap` 与 `AmbientColor` → 告警、文件保留。
7. CRLF 文件 → 输出的行尾仍是 CRLF。
8. `assets/mypack/shaders/core/lightmap.fsh` → 不变。

另外用真实的 25w32a/25w33a `lightmap.fsh` 做过一次本地对照（依赖本地 JAR 快照，未入库）：输出与原版 65.2 逐字节相同。

## 7. post/transparency.fsh

2167 → 2176 B：把 `#define NUM_LAYERS 6` 与未初始化的数组换成定长初始化（`vec4 color_layers[6] = vec4[](vec4(0.0), ...)`、`float depth_layers[6] = float[](0, 0, 0, 0, 0, 0)`），并统一了空格。sampler 名（`MainSampler`、`MainDepthSampler`、`TranslucentSampler` 等）与逻辑都没有变化，旧覆写仍能编译运行 → **无需迁移**。

## 8. 红线判定

- **12（增）**：`AmbientColor` 是新增字段。但本边界的实质是「同一份既有文件在新版里的定义方式变了」，属于红线 13 的「改」，因此要迁移，而不是丢掉旧内容。
- **13（改）**：能精确改写就改写；改写不了时默认告警保留（与 `Shader61Upgrades` 的处理一致）。如果项目决定「宁可回落原版也不要错误画面」，可改为删除并告警——但那会丢掉作者的全部 lightmap 定制，需要单独决定。
- **14**：规则只覆盖 65.1 → 65.2，不处理 76.0 的另一次 lightmap 大改。
