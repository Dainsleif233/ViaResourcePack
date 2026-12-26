# 100.1 → 100.2：文本着色器宏与粒子 OIT guard

本边界资源包可见的着色器变化只有 3 个文件：`assets/minecraft/shaders/core/text.vsh`、`text.fsh`、`particle.vsh`。它们都不是「新增/删除阶段」，而是**原版着色器的条件宏与 uniform 声明方式变化**，只在旧包覆写了这些阶段时影响旧包。

## 1. 文本管线：100.1 的宏

100.1 的 `net/minecraft/client/renderer/RenderPipelines.java`（本边界删除）用两个互斥的宏区分文本用途：

| 100.1 管线 | 着色器定义 |
|------------|------------|
| 世界文本（`TEXT`、`TEXT_POLYGON_OFFSET` 与 OIT 变体） | 无 |
| GUI 文本（`GUI_TEXT`、`GUI_TEXT_GRAYSCALE`） | `IS_GUI`（灰度另加 `IS_GRAYSCALE`） |
| 透视文本（`TEXT_SEE_THROUGH`、`TEXT_GRAYSCALE_SEE_THROUGH`） | `IS_SEE_THROUGH`（灰度另加 `IS_GRAYSCALE`） |

`core/text.vsh` 在 100.1 用 `#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)` 包住 `UV2` 顶点属性、`Sampler2` uniform、雾相关的 varying 与 `sample_lightmap`；`core/text.fsh` 用同样的条件包住雾 varying、`apply_fog` 与对应的 include。也就是说：**只有世界文本需要光照图与雾**。

## 2. 文本管线：100.2 的宏

100.2 引入 `renderer/pipeline/variant/TextRenderPipelineVariant`（新文件），把文本管线拆成 8 个变体：

```
WORLD(true)  WORLD_GRAYSCALE(true)  WORLD_POLYGON_OFFSET(true)  WORLD_GRAYSCALE_POLYGON_OFFSET(true)
GUI(false)  GUI_GRAYSCALE(false)  WORLD_SEE_THROUGH(false)  WORLD_GRAYSCALE_SEE_THROUGH(false)
```

括号内是 `affectedByFogAndLight`。`RenderPipelines.text(TextParameters)`（`renderer/pipeline/RenderPipelines.java`）在 `affectedByFogAndLight()` 为真时才绑定 `FOG` 与 `SAMPLER2`、使用 `POSITION_TEX_LIGHTMAP_COLOR` 顶点格式并传 `AFFECTED_BY_FOG_AND_LIGHT`；否则使用 `POSITION_TEX_COLOR`。`IS_GRAYSCALE` 仍然保留。

100.2 的原版 `core/text.vsh`/`text.fsh` 已把所有旧条件替换为 `#ifdef AFFECTED_BY_FOG_AND_LIGHT`（`text.fsh` 第 30 行的顺序是 `#ifdef AFFECTED_BY_FOG_AND_LIGHT`，其余为 `#ifdef`）。

## 3. 精确等价关系

对 100.1 的三种用途，旧条件与新宏真值完全一致：

| 旧条件 | 世界 | GUI | 透视 | 新写法 |
|--------|:----:|:---:|:----:|--------|
| `#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)` | 真 | 假 | 假 | `#ifdef AFFECTED_BY_FOG_AND_LIGHT` |
| `#if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)` | 真 | 假 | 假 | `#ifdef AFFECTED_BY_FOG_AND_LIGHT` |
| `#if defined(IS_GUI) || defined(IS_SEE_THROUGH)` | 假 | 真 | 真 | `#ifndef AFFECTED_BY_FOG_AND_LIGHT` |
| `#if defined(IS_SEE_THROUGH) || defined(IS_GUI)` | 假 | 真 | 真 | `#ifndef AFFECTED_BY_FOG_AND_LIGHT` |

**不能精确等价**的是单独使用一个宏的条件，例如 `#ifdef IS_GUI`、`#ifndef IS_SEE_THROUGH`：100.2 的新宏把 GUI 与透视合并为「不受雾/光影响」，无法区分二者。这类写法只能保留原样并告警。

## 4. 旧包覆写的后果

旧包覆写 `core/text.vsh`/`text.fsh`（内容基于 100.1 原版）时，100.2 不再定义 `IS_GUI` 与 `IS_SEE_THROUGH`：

- GUI 文本与透视文本都会走「世界文本」分支：`core/text.vsh` 声明 `layout(location = 3) in ivec2 UV2`，但 GUI/透视管线的顶点格式是 `POSITION_TEX_COLOR`（没有 UV2，属性取默认值 0）；声明 `uniform sampler2D Sampler2`，但管线没有绑定 `SAMPLER2`；`core/text.fsh` 使用 `FogEnvironmentalStart` 等 uniform，但管线没有 `FOG` 绑定组。
- 结果不是「编译失败」而是**未定义行为**：采样未绑定的 `Sampler2`、用未设置的雾 uniform 计算 `apply_fog`，GUI 文本颜色可能被雾色污染或整体变暗。世界文本不受影响（旧条件与新宏都为真）。

## 5. 粒子的 OIT guard

100.1 的 `OIT_PARTICLE` / `OIT_WEATHER`（`OitPipelineSet.builder(...)` 基于 `OIT_PARTICLE_SNIPPET`）绑定 `BindGroupLayouts.SAMPLER0_SAMPLER2`，因此 OIT 的 depth-bounds、transmittance、accumulate 三个阶段都能采样 `Sampler2`，旧 `particle.vsh` 也就无条件声明并采样它。

100.2 的 `RenderPipelines.particle(ParticleParameters)`（`renderer/pipeline/RenderPipelines.java`）只把 `SAMPLER2` 绑到非 OIT 管线与 accumulate，depth-bounds/transmittance 使用 `OIT_ALPHA_ONLY` 且**没有** `SAMPLER2`。因此 100.2 的原版 `particle.vsh` 增加：

```glsl
#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler2;
#endif
...
#ifndef OIT_ALPHA_ONLY
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = Color;
#endif
```

旧包覆写若保留无 guard 的写法，在 OIT depth-bounds/transmittance 阶段会采样未绑定的 `Sampler2`（alpha 仍来自顶点色，但采样结果未定义，且可能触发 GL 校验错误）。

## 6. 迁移规则（已实现）

实现在 `Shader100Upgrades`（`core/src/main/java/top/syshub/viarp/convert/modern/Shader100Upgrades.java`）。

1. **文本着色器**（仅 `assets/minecraft/shaders/core/text.vsh`、`text.fsh`）：按 §3 的四个精确模式替换；单独宏条件保留并告警。
2. **粒子着色器**（仅 `assets/minecraft/shaders/core/particle.vsh`）：若 `uniform sampler2D Sampler2;` 未被 `#ifndef OIT_ALPHA_ONLY` 包裹，则包裹；若 `vertexColor = Color * sample_lightmap(Sampler2, UV2);` 未被 guard，则替换为带 `#else vertexColor = Color;` 的形式。已含 guard 的文件不动。
3. 只处理 `minecraft` 命名空间；自定义命名空间的同名文件没有原版消费者，不动。
4. 匹配不到旧原版结构时保留原文件并告警（写明「无法等价改写」）。

## 7. 边界情况

- 文件里同时出现多种写法：逐个模式独立替换，只统计实际替换次数。
- 已有 `#ifdef AFFECTED_BY_FOG_AND_LIGHT`：视为作者已适配，不再替换旧条件（若两者并存，仍替换旧条件并告警潜在冲突）。
- 文件不是 UTF-8 或读取失败：`UpgradeWorkspace.readText` 返回 `null`，保留并告警。
- 行尾：写入时沿用原文件内容，只替换文本片段，不重排行尾。

## 8. 测试清单（已覆盖）

以下用例位于 `core/src/test/java/top/syshub/viarp/convert/ModernFormat100MinorUpgradeTest.java` 并已通过：

- `rewritesLegacyTextConditions`：四个精确模式逐一断言。
- `keepsSingleMacroConditionsWithWarning`：`#ifdef IS_GUI` 原样保留并告警。
- `addsOitAlphaOnlyGuardToParticleStage`：声明与采样都被 guard。
- `keepsAlreadyGuardedParticleStage`：已有 guard 不重复包裹。
- `leavesOtherNamespacesAlone`：`assets/foo/shaders/core/text.vsh` 不动。
- `keepsUnreadableShader`：坏文件保留。
- `isIdempotent`：第二次运行无变化。

## 9. 红线判定

- **改（着色器接口）**：旧包覆写的文本着色器在 GUI/透视路径上引用了新管线不再提供的属性与 uniform，属于「旧包既有内容在新版无法正确呈现」，必须迁移（红线 12/13 的「改」）。
- **改（uniform 绑定）**：粒子 OIT guard 是同一类问题；能精确等价改写时必须真正改写，而不是只告警（红线 15）。
- 只处理原版命名空间（红线 13）。
