# OIT 深度分箱与着色器 include

本文件说明 97.1 → 98.0 里唯一影响资源包契约的部分：OIT（顺序无关透明）的着色器 ABI 重写；顺带记录同一节点里 include 守卫、核心着色器 include 化与 `bits.fsh` 的变化。

## 1. 契约对照

Java 侧（`RenderPipelines.OIT_SNIPPET` 与 `LevelRenderer`）注入的宏：

| 97.1 | 98.0 |
| --- | --- |
| `OIT_WAVELET_RANK = 2` | 删除 |
| `OIT_COEFF_COUNT = 8`（`Math.powExact(2, 3)`） | 删除 |
| `OIT_COEFF_ATTACHMENT_COUNT = 2`（`OIT_TRANSMITTANCE_TARGET_COUNT`） | `OIT_TRANSMITTANCE_TARGET_COUNT = 2` |
| `OIT_NUMBER_OF_DEPTH_BINS` 是 `oit_common.glsl` 里的 `const int`（= `OIT_COEFF_COUNT`） | `OIT_NUMBER_OF_DEPTH_BINS = 8`，由 Java 注入 |

Java 绑定的采样 uniform：

| 97.1 | 98.0 |
| --- | --- |
| `Coeff0`、`Coeff1`（透射率目标视图） | `Bins0`、`Bins1` |
| `DepthBoundsSampler` | `DepthBoundsSampler`（不变） |

透射目标数量前后都是 2，颜色附件格式仍是 `RGBA16_FLOAT` + 加法混合，渲染目标的 layout 没有变；变的是宏名、uniform 名与系数的含义。

## 2. 逐文件差异

### oit_common.glsl

97.1 末尾：

```glsl
// The number of depth bins is the same number as the number of coefficients.
// ...（解释小波树与深度分箱关系的注释）...
const int OIT_NUMBER_OF_DEPTH_BINS = OIT_COEFF_COUNT;
```

98.0 删掉整段注释与这一行（常量改由 Java 注入），其余（`toAbsorbance`、`toTransmittance`、`normalizeDepth`、两个不透明阈值）不变。

### oit_add_transmittance.glsl

97.1：输出是 `layout(location = 0) out vec4 coeff[OIT_COEFF_ATTACHMENT_COUNT];`，算法把每个片元的吸收率写进小波树：先算平均吸收率，再按 `OIT_WAVELET_RANK` 层从叶子向根累加差分系数，最后把 8 个系数摊到 2 个附件。

98.0：输出是 `layout(location = 0) out vec4 bins[OIT_TRANSMITTANCE_TARGET_COUNT];`，算法改为直接写深度分箱：

```glsl
float depthBinIndexF = normalizeDepth(gl_FragCoord.z) * float(OIT_NUMBER_OF_DEPTH_BINS - 1);
int depthBinIndex = int(floor(depthBinIndexF));
float absorbanceInThisBin = absorbance * (1.0 - fract(depthBinIndexF));
for (int attachmentIndex = 0; attachmentIndex < OIT_TRANSMITTANCE_TARGET_COUNT; attachmentIndex++) {
    for (int i = 0; i < 4; i++) {
        int outputDepthBinIndex = attachmentIndex * 4 + i;
        bins[attachmentIndex][i] = outputDepthBinIndex > depthBinIndex
            ? absorbance
            : (outputDepthBinIndex == depthBinIndex ? absorbanceInThisBin : 0.0);
    }
}
```

即：片元所在箱之后的箱记满吸收率，所在箱按箱内深度比例记，之前的箱记 0。

### oit_sample.glsl

97.1：声明 `uniform sampler2D Coeff0; #if OIT_COEFF_COUNT > 4 uniform sampler2D Coeff1; ...`，`sampleAbsorbance` 从根的平均吸收率开始，再沿小波树按 `OIT_WAVELET_RANK` 层减去当前片元贡献、累加差分系数，最后在 A/B 两个箱之间插值。

98.0：声明改为 `uniform sampler2D Bins0; #if OIT_TRANSMITTANCE_TARGET_COUNT > 1 uniform sampler2D Bins1; ...`，采样直接读箱：

```glsl
float totalAbsorbance = bins[OIT_NUMBER_OF_DEPTH_BINS - 1];
float depthWithinBin = fract(depthMeasuredInBins);
float sampleB = bins[indexB] - currentAbsorbance * (1.0 - depthWithinBin);
float sampleA = shouldSampleA ? bins[indexA] : 0.0;
return mix(sampleA, sampleB, lerpAlpha);
```

### oit.glsl

只调整 `executeAlphaOnlyPhase` 的分支顺序：97.1 先判 `OIT_ADDITIVE`（直接 discard），再判 `OIT_DEPTH_BOUNDS`；98.0 先判 `OIT_DEPTH_BOUNDS`（alpha < 0.01 才 discard，然后写深度边界），再判 `OIT_ADDITIVE`（discard）。注释也从「不参与深度边界与透射率」改为「不参与透射率」。这不是编译契约，旧覆写仍然能编译，只是保留旧行为。

### oit_depth_bounds.glsl / oit_depth_sample.glsl

只有防重入守卫，无内容变化。

## 3. 旧覆写的失败模式

| 包内覆写 | 98.0 的结果 |
| --- | --- |
| 引用 `OIT_WAVELET_RANK`、`OIT_COEFF_COUNT`、`OIT_COEFF_ATTACHMENT_COUNT` | 宏未定义 → 着色器编译失败 |
| 声明 `uniform sampler2D Coeff0/Coeff1` | 能编译，但 Java 绑定的是 `Bins0/Bins1`，采样恒为 0 → OIT 结果错误且没有报错 |
| 声明 `out vec4 coeff[OIT_COEFF_ATTACHMENT_COUNT]` | `OIT_COEFF_ATTACHMENT_COUNT` 未定义 → 编译失败 |
| 自定义 `const int OIT_NUMBER_OF_DEPTH_BINS = ...` | 98.0 该名字是宏（8），声明会展开成 `const int 8 = ...` → 编译失败 |
| 只改 `oit.glsl` 分支顺序或 `oit_depth_bounds.glsl` | 正常编译，保留作者行为 |

## 4. 迁移判定

97.1 的原版着色器里，只有三个 include 引用旧契约（`oit_add_transmittance.glsl`、`oit_common.glsl`、`oit_sample.glsl`），98.0 的原版一个都不引用。因此：

- `oit_common.glsl`：删除 `OIT_NUMBER_OF_DEPTH_BINS` 的声明（`const int` 或 `#define`）。前后取值都是 8，删声明是等价迁移，保留作者其余改动，成功时不告警。删完仍有旧标识符 → 整份删除并告警。
- `oit_add_transmittance.glsl`、`oit_sample.glsl`：算法已重写（小波 ↔ 深度分箱），没有逐行等价改法。去掉注释后仍引用旧契约 → 删除覆写并告警，让原版接管；已经是新形式 → 保留。
- 其它 `shaders/**` 文件如果引用旧契约，同样删除并告警（编译不过的文件只会让管线失败）。
- 只引用仍存在名字的覆写不动。

判断前先去掉 `//` 行注释与块注释，避免注释里的 `OIT_COEFF_COUNT` 造成误删。

以上判定由 `Shader98Upgrades`（`core/src/main/java/top/syshub/viarp/convert/modern/`，挂在 `ModernPackUpgrades` 的 98.0 分支）实现：删声明时保留其它行与行尾风格，删完只剩空白的覆写也整份删除（空 include 会遮住原版函数）；单测在 `core/src/test/java/top/syshub/viarp/convert/ModernFormat98UpgradeTest.java`。

## 5. include 守卫与其它资产

- 17 个 `shaders/include/*.glsl` 都加了 `#ifndef MINECRAFT_*_GLSL / #define / #endif`。包覆写没有守卫也不受影响：include 图与 97.1 相同，不会因为 98.0 多了一次 include 而重复定义。
- `terrainglobals.glsl` 的守卫是 `#ifndef MINECRAFT_TERRAINGLOBLAS_GLSL`（少一个 G）配 `#define MINECRAFT_TERRAINGLOBALS_GLSL`：实际不生效。原版笔误，不迁移。
- `gui.vsh/.fsh` 与 `position_tex_color.vsh/.fsh` 把内联的 `DynamicTransforms`/`Projection` uniform 块换成 `#include`。两块成员、顺序、std140 布局与 97.1 完全相同；包覆写这些核心着色器时，旧的内联写法仍能编译，不需要迁移。
- `post/bits.fsh` 把马赛克取样从 `fract` 改为 `floor` 量化并重写色度计算。这是后处理算法调整，没有 uniform/接口变化；包覆写它时保留自己的实现即可。

## 6. 局限

- 只核对了两端客户端 JAR 的 `assets/` 内容与补丁中的 Java 源码，没有在运行时注入旧覆写验证编译失败的具体报错文本。
- OIT 在 98.0 的 Java 侧还有渲染目标数量从 `OIT_TRANSMITTANCE_TARGET_COUNT` 常量改为字面量 2 的清理；数值不变。
