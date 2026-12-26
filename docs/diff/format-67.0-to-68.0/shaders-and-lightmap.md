# 着色器与 lightmap（68.0）

> 依据：25w35a／25w36a／25w36b 三个官方客户端 JAR（sha1 `7a568fdd…`／`ae36ffc5…`／`972af34d…`，从 Mojang version manifest 下载并核对）与 [04.md:98-102](../../research/resource-pack-versions/04.md)。补丁行号指 `refer/diff/67.0-68.0.patch`。

## 1. JAR 复核结果

三个 JAR 的 `assets/` 全量逐条目比对（sha1）：

| 区间 | 删除 | 新增 | 修改 |
|---|---|---|---|
| 25w35a → 25w36a | 4，全部是着色器阶段 | 1（`textures/trims/color_palettes/copper_darker.png`） | 28（含 `shaders/core/terrain.vsh`） |
| 25w36a → 25w36b | 0 | 0 | 0（1210 个改动全是 class 与 data） |

删除的正是：

```
assets/minecraft/shaders/core/position_color_lightmap.vsh
assets/minecraft/shaders/core/position_color_lightmap.fsh
assets/minecraft/shaders/core/position_color_tex_lightmap.vsh
assets/minecraft/shaders/core/position_color_tex_lightmap.fsh
```

着色器目录在这一区间没有任何新增，唯一被修改的着色器文件就是 `core/terrain.vsh`，且 25w36a 与 25w36b 的它逐字节相同。这证实 [04.md:100-102](../../research/resource-pack-versions/04.md) 的两条记录，并且说明 68.0 的着色器变化全部落在 25w35a → 25w36a 这一段。

## 2. 这 4 个阶段在 25w35a 已无消费者

[04.md:100](../../research/resource-pack-versions/04.md) 的原话是「移除了**未使用的**着色器」。JAR 里的旁证：

- 资源包格式 57 之后 `shaders/core/*.json` 已不存在，程序改由代码定义。把 25w35a 全部 class 文件中的 `core/*` 与 `pipeline/*` 字符串列出，只有 `core/position`、`core/position_color`、`core/position_tex_color`、`core/lightmap` 等，**没有** `position_color_lightmap` 或 `position_color_tex_lightmap` 的 stem。
- 也就是说，没有证据表明 25w35a 还有任何代码把它们装配成程序；这两套阶段自某个更早的节点起就已失去入口（这正是它们一直留在 JAR 里没被引用的原因）。
- 历史注记：`Shader25Upgrades` 在格式 25 时把这两套列为仍活跃的 core 程序并保留（[Shader25Upgrades.java:48-53](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L48-L53)），当时是正确的；到 25w35a 它们已无主。

结论：删除它们不会改变任何画面；对覆盖过它们的旧包，这些覆盖早已是静默无效的影写。但按红线 13 的「删」，「源版本合法存在、目标版本无消费者」的旧包资源仍应在 68.0 清理，避免继续留下影子覆写。

## 3. terrain.vsh 的确切改动

```diff
 vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {
-    return texture(lightMap, clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
+    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
 }
```

- clamp 边界没变，只是在 `uv / 256.0` 之后加了 `+ 0.5 / 16.0`：从纹素边界偏移到纹素中心（clamp 上下界 `0.5/16` 与 `15.5/16` 对应 16×16 的 lightmap 网格）。
- 影响面：整个 25w35a JAR 只有 `core/terrain.vsh` 含这个函数；只有覆盖该文件的包会受影响。半纹素偏移在光照明暗插值上通常很轻微，但属于旧包既有内容的定义变化。

## 4. 红线判定与精确改写规则

按红线 13 的「改」：能改就改。旧、新表达式都已取得，可以精确等价改写：

| 包内 `core/terrain.vsh` 的情况 | 处置 |
|---|---|
| 含完整旧表达式 `clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))` | 精确替换为 `clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))` |
| 已含 `+ 0.5 / 16.0` | 视为作者已适配，不动 |
| 有 `minecraft_sample_lightmap`，但表达式写法不同（空格、换行、宏、另一套 clamp 边界） | 保留并告警，请作者按目标版本核对 |
| 没有该函数 | 不动 |

不做模糊替换的原因：`uv / 256.0` 可能被作者改写成别的变量，或出现在其它采样里；只替换完整表达式才能保证不误伤。

## 5. 当前实现

| 68.0 变化 | 当前处置 | 位置 |
|---|---|---|
| 4 个无消费者阶段 | 保留，无告警 | `ModernPackUpgrades.apply` 没有 68.0 分支（[ModernPackUpgrades.java:45-96](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L45-L96)） |
| `terrain.vsh` 的 lightmap UV | 保留，无告警 | 同上 |

`ShaderBoundaryDiagnostics.inspect` 只在 85／93／96 被调用（[ModernPackUpgrades.java:84-86](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L84-L86)），其中 85／96 正是「目标版本无入口 → 删阶段并告警」的先例；精确改写可以照 `Shader51Upgrades` 的模式（旧表达式存在才改写，否则告警保留）。

## 6. 完善方案（摘要）

1. 68.0 分支删除这 4 个阶段（存在才删，逐条告警）。
2. `terrain.vsh` 按上表精确改写或告警。
3. 补 `ModernFormat68UpgradeTest` 并更新文档；详见 [README.md §4.2](README.md#42-完善方案)。

## 7. 观察项

1. **消费者判断的边界**：`core/*` 字符串清单只能证明没有字面量引用；理论上仍可能有「拼接」出来的 id，但 JAR 里既没有完整 stem，也没有 `_lightmap` 这样的拼接片段，所以这个可能性很低。04.md 的「未使用」表述与之一致。
2. **lightmap 的其它读取者**：本次 JAR 比对显示 68.0 只改了 `terrain.vsh`；其它程序（`lightmap.fsh` 等）在这一区间没有变化，但它们是否也采样 lightmap 不影响本节点的改写规则。
3. **后续节点**：76.0、80.0、90.0、92.0 等还会改 lightmap／着色器 ABI（见 [migration-gaps.md](../../research/migration-gaps.md)），本节点只处理 68.0 自己的变化（红线 14）。
