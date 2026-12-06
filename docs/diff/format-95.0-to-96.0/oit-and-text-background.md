# text_background 退役、OIT 宏与采样顺序（95.0 → 96.0）

## 1. `core/text_background` 阶段退役

### 1.1 源码证据（`refer/diff/95.0-96.0.patch`）

| 位置 | 变化 |
|------|------|
| `gui/Font.java:80`（补丁 :105） | 新增 `prepareBackground(float x0, float y0, float x1, float y1, int color)`，返回 `this.provider.effect().createEffect(...)` 的 `TextRenderable`：背景改由字形效果绘制 |
| `renderer/RenderPipelines.java`（补丁 :2835-2900） | 删除 `TEXT_BACKGROUND_SNIPPET` 与 `TEXT_BACKGROUND`、`OIT_TEXT_BACKGROUND`、`TEXT_BACKGROUND_SEE_THROUGH`、`OIT_TEXT_BACKGROUND_SEE_THROUGH` 四条管线；同时删除 `OIT_TEXT_SEE_THROUGH`、`OIT_TEXT_GRAYSCALE_SEE_THROUGH` |
| `renderer/rendertype/RenderTypes.java`（补丁 :4470-4523） | 删除 `TEXT_BACKGROUND`、`TEXT_BACKGROUND_SEE_THROUGH` 两个 `RenderType` 与 `textBackground()` / `textBackgroundSeeThrough()` 访问器 |
| `renderer/feature/TextFeatureRenderer.java`（补丁 :3645-3681） | 删除 `TEXT_BACKGROUND_OFFSET = -0.01F` 与 `RenderTypes.textBackground...` 的绘制分支，改调 `font.prepareBackground(...)`（补丁 :4386） |

### 1.2 资产证据（JAR 差分）

- `assets/minecraft/shaders/core/text_background.vsh` 与 `text_background.fsh` 在 snapshot-7 存在、snapshot-8 删除。
- 没有新增同名文件；`core/text.vsh` / `text.fsh` 的内容在两版之间不变（`diff -q` 相同），`IS_SEE_THROUGH` / `IS_GRAYSCALE` 仍由 text 管线使用。

### 1.3 判定与现状

- 红线 13「删」：目标版本没有消费者，删除包内阶段（含伴随文件），让原版 `core/text` 接管。
- 已实现：`ShaderBoundaryDiagnostics.removeDeadCoreStages(96, workspace)` 删除 `assets/minecraft/shaders/core/text_background.vsh/.fsh` 并告警。调用点在 `ModernPackUpgrades` 的 `minor == 0 && (major == 85 || major == 96)`。
- 测试：`ModernDeadResourceCleanupTest.removesTextBackgroundStageDrawnByGlyphEffectsInFormat96`。

## 2. `OIT_FORCE_ZERO_DEPTH`

### 2.1 变化

- 源码：`RenderPipelines` 里三处 `withShaderDefine("OIT_FORCE_ZERO_DEPTH")` 全部随对应的 see-through OIT 管线删除（补丁 :2878、:2898、:2913）。
- 资产：`shaders/include/oit_common.glsl` 的 `deviceToLinearDepth` 去掉条件分支：

```glsl
-    float result;
-    #ifdef OIT_FORCE_ZERO_DEPTH
-    result = 0.0;
-    #else
-    result = ProjMat[3][2] / (deviceDepth + ProjMat[2][2]);
-    #endif
-    return result;
+    return ProjMat[3][2] / (deviceDepth + ProjMat[2][2]);
```

- snapshot-7 里只有 `oit_common.glsl` 引用该宏；snapshot-8 里没有任何资产再引用它。

### 2.2 判定

不迁移。旧覆写的 `#ifdef OIT_FORCE_ZERO_DEPTH` 在新版自然为假，正好执行 `#else` 分支——也就是新版唯一的分支。只有当包自己在文件里 `#define OIT_FORCE_ZERO_DEPTH` 时行为才与以前不同，而那是作者自己的宏，不是原版契约。

## 3. `include/oit_sample.glsl` 的平均吸收率顺序

### 3.1 变化（JAR 实测）

```glsl
-    float currentAverageAbsorbanceContribution = currentAbsorbance * (1 - originalDepth);
-    averageAbsorbance -= currentAverageAbsorbanceContribution;
-
     float depthMeasuredInBins = originalDepth * (OIT_NUMBER_OF_DEPTH_BINS - 1);
 
     float depth = depthMeasuredInBins / OIT_NUMBER_OF_DEPTH_BINS;
 
+    float currentAverageAbsorbanceContribution = currentAbsorbance * (1 - depth);
+    averageAbsorbance -= currentAverageAbsorbanceContribution;
```

### 3.2 判定与方案（P1）

- 红线 13「改」：能精确改写就改写。
- 旧块与新块都是确定的四/五行文本：匹配到旧块时按同缩进替换；匹配不到说明作者已经改过这段算法，保持不动，也不告警（旧写法仍能编译，只是权重略有偏差）。
- 注意 95.0 的 `Shader95Upgrades` 会先删除 95 之前的 `oit_sample.glsl` 覆写，所以走到 96.0 的只可能是按 95.0 之后写的文件，旧块模板正是 95.0 的形态。

## 4. 证据来源

- 补丁：`refer/diff/95.0-96.0.patch`（行号见上表）。
- JAR：`build/viarp-96-evidence/26.3-snapshot-{7,8}.jar`（sha1 见 [README.md](README.md) 的证据基准）。
- 官方说明：`docs/research/resource-pack-versions/05.md:749-756`。
