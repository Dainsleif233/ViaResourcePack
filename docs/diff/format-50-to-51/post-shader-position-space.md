# 后处理顶点着色器的 Position 语义（format 50 → 51）

> 补丁依据：`refer/diff/50-51.patch` 的 `PostPass.java`（:1142）、`LightTexture.java`（:1110）。
> 资产依据：25w05a / 25w06a 客户端 JAR 中 6 个 `shaders/post/*.vsh` 的逐行 diff。

## 1 引擎侧变化

25w05a 的 `PostPass` 自己用 `Tesselator` 构造像素坐标四边形（顶点 0..width / 0..height），`LightTexture` 同理。25w06a 两者都改为绑定共享的单位四边形：

- `VertexBuffer vertexBuffer = RenderSystem.getQuadVertices();`
- `vertexBuffer.drawWithShader(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), RenderSystem.getShader());`

因此顶点属性 `Position` 从「像素坐标」变成「[0,1] 归一化坐标」。这是**顶点数据契约**的变化，不是某个 uniform 改名。

## 2 六个 .vsh 的逐行差异

25w06a 的 `shaders/post/` 下只有 6 个顶点着色器（blit、blur、invert、rotscale、screenquad、sobel），全部同时使用 `Position` 与 `OutSize`，且全部被修改。模式完全一致：

| 旧（25w05a） | 新（25w06a） |
|---|---|
| `vec4 outPos = ProjMat * vec4(Position.xy, 0.0, 1.0);` | `vec4 outPos = ProjMat * vec4(Position.xy * OutSize, 0.0, 1.0);` |
| `texCoord = Position.xy / OutSize;` | `texCoord = Position.xy;` |

其余行（`oneTexel`、`sampleStep`、`sizeRatio`、`Deg2Rad` 等）不变。对应的 `shaders/post/*.json` 没有变化。

## 3 对旧资源包的影响

旧包覆写这 6 个文件（或自带旧写法的自定义后处理 .vsh）时：

- 仍然能编译、能加载，**不会导致资源包加载失败**。
- 但 `gl_Position` 只有左下角 1 像素大小的一小块，`texCoord` 被缩小 `OutSize` 倍 ⇒ 画面整体压进左下角或采样错位，属于静默错误。

## 4 迁移判定（改）

可以精确改写的条件：文件里**同时**出现旧的两条表达式。此时把

1. `ProjMat * vec4(Position.xy, ...)` 中的 `Position.xy` 改为 `Position.xy * OutSize`；
2. `Position.xy / OutSize` 改为 `Position.xy`。

因为旧文件本来就用 `OutSize`，改写后的 `* OutSize` 一定有声明，不会引入编译失败。若文件只用其中一种写法、或把 `Position` 用在其它算式里（如 `Position.xy * 2.0 - 1.0`、`length(Position.xy)`），无法推断作者意图，只能告警并保留原文件。

范围：这是顶点数据契约（格式级 ABI）变化，不是原版内容变化，因此与 format 93 的 `#moj_import` 处置同口径，应扫描所有命名空间的 `shaders/post/*.vsh`，而不只是 `minecraft`。

## 5 为什么不能一刀切删旧文件

旧 .vsh 不是「无消费者」：目标版本仍会加载并编译它，只是结果错。删除它会让作者的后处理效果整体消失（回退原版），比画面错位更激进；因此首选精确改写，改不了再告警，而不是套用「无法消费即删」。

## 6 项目落地（已实现）

- 新增 `Shader51Upgrades`（`core/src/main/java/top/syshub/viarp/convert/intermediate/Shader51Upgrades.java`），扫描**所有命名空间**的 `shaders/post/*.vsh`：
  - 两条旧表达式（正则容忍空白：`ProjMat\s*\*\s*vec4\(\s*Position\.xy\s*,` 与 `Position\.xy\s*/\s*OutSize`）**同时存在**时，改写为 `ProjMat * vec4(Position.xy * OutSize,` 与 `Position.xy`，并逐文件告警。
  - 只出现其中一条时告警并保留原文件（无法证明作者意图）。
  - 都没有时不读不改不告警（已迁移或本来就不用像素空间）。
- 不限命名空间：这是顶点数据契约（格式级 ABI）变化，与 format 93 的 `#moj_import` 同口径；不像原版内容变化那样只钉 `minecraft`。
- 测试：`IntermediateFormat51UpgradeTest` 的 `rewritesLegacyPostShaderPositionSpace`、`rewritesLegacyPostShaderInACustomNamespace`、`warnsButKeepsAPartiallyLegacyPostShader`、`leavesAnAlreadyMigratedPostShaderAlone`、`leavesCoreVertexShadersAlone`。

