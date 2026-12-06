# OIT 着色器契约：91.0 → 92.0

本文覆盖 92.0 对 OIT（order-independent transparency）着色器源的全部改动、旧包覆写时的失败模式，以及可落地的迁移方案。证据来自 26.3-snapshot-3 / 26.3-snapshot-4 两端客户端 JAR 的 `assets/minecraft/shaders/**` 差分；Java 侧接线引用 `refer/diff/91.0-92.0.patch` 的行号。

## 1. 参与文件与 import 关系

- `shaders/include/oit.glsl` 是入口：按宏 import `oit_common.glsl`；`OIT_TRANSMITTANCE` 或 `OIT_ACCUMULATE` 时 import `oit_depth_sample.glsl`；再按 `OIT_DEPTH_BOUNDS` / `OIT_TRANSMITTANCE` / 其他分别 import `oit_depth_bounds.glsl` / `oit_add_transmittance.glsl` / `oit_sample.glsl`。
- 15 个 OIT core 片元（block、clouds、entity、item、particle、position_color、rendertype_beacon_beam、rendertype_crumbling、rendertype_entity_shadow、rendertype_lightning、rendertype_lines、terrain、text、text_background、world_border）`#moj_import <minecraft:oit.glsl>`，并调用 `executeAlphaOnlyPhase(gl_FragCoord.z, color.a)` 与 `sampleColorForAccumulation(color)`。
- `core/oit_composite.fsh` 直接 import `oit.glsl` 并读 `DepthBoundsSampler`。
- 新增 `core/integrate_depth.fsh` 与 `core/oit_depth_bounds_cull.fsh`，由 Java 管线直接引用（补丁 :4274、:4293）。
- 所有文件都在 `assets/minecraft/` 下，作者可以整体覆写其中任何一个；include 解析走资源管理器，所以覆写会直接进入原版管线的编译。

## 2. 深度边界：1 参 → 2 参，w 通道记录不透明深度

91.0（`oit_depth_bounds.glsl`）：

```glsl
out vec4 fragColor;

void calculateDepthBounds(float deviceDepth) {
    float depth = deviceToLinearDepth(deviceDepth);
    fragColor = vec4(-depth, depth, deviceDepth, 0.0);
}
```

92.0：

```glsl
out vec4 fragColor;

void calculateDepthBounds(float fragmentDeviceDepth, float alpha) {
    float fragmentLinearDepth = deviceToLinearDepth(fragmentDeviceDepth);
    float opaqueFragmentDeviceDepth = alpha > OIT_FULLY_OPAQUE_ALPHA ? fragmentDeviceDepth : 0.0;
    fragColor = vec4(-fragmentLinearDepth, fragmentLinearDepth, fragmentDeviceDepth, opaqueFragmentDeviceDepth);
}
```

调用点（`oit.glsl` 的 `executeAlphaOnlyPhase`）从 `calculateDepthBounds(deviceDepth);` 改成 `calculateDepthBounds(deviceDepth, alpha);`。

91.0 用 `handleOpaquePartDiscards(alpha)` 把不透明部分直接 `discard` 出深度边界；92.0 改为把 alpha 传进去，由 w 通道记下不透明部分的最前设备深度，供 `oit_composite.fsh` 与新的 `oit_depth_bounds_cull.fsh` 使用。x/y 仍是最近/最远线性深度（x 取负）。

## 3. 深度采样：2 参 → 1 参，并按 10 格阈值分段

91.0：`normalizeDepth(float depth, float transmittance)` 读深度边界的 `.xy`，把 `linearDepth - closest` 线性映射到 `[0, 1 - 1/COEFF_COUNT]`。

92.0：`normalizeDepth(float fragmentDeviceDepth)` 读整个 `rgba`（r = 最近线性深度取负、g = 最远线性深度），把范围分成两段：

- 当 `(COEFF_COUNT - 2) / COEFF_COUNT * range` 不超过 10 格时，整个范围都按高精度线性映射。
- 否则前 10 格使用 `(COEFF_COUNT - 2) / COEFF_COUNT` 的系数精度，10 格之后只保留最后 2 个系数的低精度。

关键片段：

```glsl
const float OIT_HIGH_PRECISION_DEPTH_THRESHOLD = 10.0;
const int OIT_LOW_PRECISION_COEFF_COUNT = 2;

float range = max(furthestBoundLinearDepth - closestBoundLinearDepth, 0.0001);
float depthWithinBounds = clamp(fragmentLinearDepth - closestBoundLinearDepth, 0.0, range);
const float depthFractionWithHighPrecision = float(COEFF_COUNT - OIT_LOW_PRECISION_COEFF_COUNT) / float(COEFF_COUNT);
float depthWithHighPrecision = depthFractionWithHighPrecision * range;
```

`oit_sample.glsl` 与 `oit_add_transmittance.glsl` 的调用同时从 `normalizeDepth(gl_FragCoord.z, transmittance)` 改为 `normalizeDepth(gl_FragCoord.z)`：新的映射不再需要透射率参数。

## 4. 吸收率与合成覆盖率

`oit_common.glsl` 新增：

```glsl
const float OIT_FULLY_OPAQUE_ALPHA = 0.99;
const float OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE = 0.02;
```

`toAbsorbance` 由：

```glsl
return max(-log(max(transmittance, 0.00001)), -0.1);
```

改为：

```glsl
return clamp(-log(transmittance), 0, 4.0);
```

旧式在 t 很小时把吸收率夹到 0.00001 并允许 −0.1 的负值、没有上界；新式允许 t = 0（−log(0) → +∞ 被夹到 4.0），并把结果限制在 `[0, 4]`，保证小波重建稳定。

`oit_composite.fsh` 的覆盖率：

```glsl
// 91.0
float coverage = 1.0 - sampledTransmittance;
// 92.0
float coverage = 1.0 - (sampledTransmittance < OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE ? 0.0 : sampledTransmittance);
```

透射率低于 2% 的像素视为完全不透明，避免重建误差在近不透明处留下 2% 的缝隙。`gl_FragDepth` 只是提取成局部变量 `closestBoundDeviceDepth`，取值仍是深度边界的 `.b`，无行为变化。

## 5. `handleOpaquePartDiscards` 的删除

91.0 在 `oit.glsl` 定义：

```glsl
void handleOpaquePartDiscards(float alpha) {
    #ifdef OIT
    if (alpha > OIT_OPAQUE_PARTS_THRESHOLD) {
        discard;
    }
    #elif defined(OIT_OPAQUE_PARTS_THRESHOLD)
    if (alpha <= OIT_OPAQUE_PARTS_THRESHOLD) {
        discard;
    }
    #endif
}
```

它只被 `core/entity.fsh` 与 `core/item.fsh` 各调用一次（两个 JAR 全树核对）。92.0 删除函数与两处调用，同时 Java 侧删除了 `OIT_OPAQUE_PARTS_THRESHOLD` 定义和 8 个 `*_OPAQUE_PARTS` 管线（补丁 :4145 起）。

## 6. 新增片元与管线

`core/integrate_depth.fsh`：

```glsl
uniform sampler2D InSampler;

void main() {
    float depth = texelFetch(InSampler, ivec2(gl_FragCoord.xy), 0).r;
    if (depth == 0.0) {
        discard;
    }
    gl_FragDepth = depth;
}
```

`core/oit_depth_bounds_cull.fsh`：import `oit_common.glsl`，读 `DepthBoundsSampler` 的 rgba，输出 `vec4(closestBoundLinearDepthNegated, min(furthestBoundLinearDepth, opaqueOitLinearDepth), closestBoundDeviceDepth, opaqueOitDeviceDepth)`，并把 `gl_FragDepth` 设为不透明设备深度。

Java 侧：`RenderPipelines.OIT_DEPTH_BOUNDS_CULL`（补丁 :4274，RGBA32_FLOAT 颜色附件、绑定 `DEPTH_BOUNDS_SAMPLER` 与 `PROJECTION`）与 `RenderPipelines.INTEGRATE_DEPTH`（:4293，绑定 `IN_SAMPLER`、写深度）。`LevelRenderer.executeDepthBoundsCull()` 先把深度边界拷到 `depth_bounds_copy`，再用新管线剔除（:4025-4039）。

这两个文件是原版新增内容：按红线 12，项目不创建、不补齐。

## 7. 失败模式：整包重载失败，而不是效果变差

92.0 的 `ShaderManager.apply` 字节码：

```text
new HashSet(RenderPipelines.getStaticPipelines());   // 全部静态管线
for (RenderPipeline p : set) { if (cache.get(p) == null) failures.add(p.getLocation()); }
if (!failures.isEmpty()) throw new RuntimeException("Failed to load required shader programs\n - " + joined);
```

- `RenderPipelines.register(RenderPipeline)` 把每个管线放进 `PIPELINES_BY_LOCATION`，`register(OitPipelineSet)` 还把深度边界/透射率/累积三个管线放进去；`getStaticPipelines()` 返回该 map 的全部值。
- 因此任何一个 OIT include 或 OIT core 片元编译失败，都会让 OIT 管线进入失败列表，抛 `RuntimeException`。
- 这不是「OIT 效果消失」，而是资源重载整体失败。旧包覆写 OIT 着色器时不能「保留并告警」了事。

## 8. 迁移方案

只处理原版命名空间 `assets/minecraft/shaders/**`（`UpgradeWorkspace.fold` 前缀比对）；自定义命名空间不读、不改、不告警（红线 13）。core 片元只动 `entity.fsh`、`item.fsh` 的 `handleOpaquePartDiscards` 调用与 `oit_composite.fsh` 的覆盖率/深度写入，不创建新文件。

本节已落地在 92.0 分支的 `Shader92Upgrades`，测试见 `ModernFormat92UpgradeTest`。

### 8.1 精确改写（能等价迁移的必须迁移）

| 文件 | 匹配（容忍空白） | 替换 |
|------|------------------|------|
| `include/oit_common.glsl` | `return max(-log(max(transmittance, 0.00001)), -0.1);` | `return clamp(-log(transmittance), 0, 4.0);` |
| `include/oit_common.glsl` | 缺 `OIT_FULLY_OPAQUE_ALPHA` / `OIT_FULLY_OPAQUE_TOTAL_TRANSMITTANCE` | 在 `#moj_import <minecraft:projection.glsl>` 之后插入缺少的常量；没有该锚点则删除文件并告警 |
| `include/oit_depth_bounds.glsl` | 完整旧 1 参函数（正则匹配整个函数体） | 92 的 2 参函数 |
| `include/oit_depth_sample.glsl` | 完整旧 2 参 `normalizeDepth` | 92 的 1 参分段函数 |
| `include/oit.glsl` | `calculateDepthBounds(deviceDepth);`（且 `alpha` 在同一函数作用域内） | `calculateDepthBounds(deviceDepth, alpha);` |
| `include/oit_sample.glsl`、`include/oit_add_transmittance.glsl` | `normalizeDepth(gl_FragCoord.z, transmittance)` | `normalizeDepth(gl_FragCoord.z)` |
| `core/entity.fsh`、`core/item.fsh` | `handleOpaquePartDiscards(color.a);` 独立语句 | 删除整行；仍有其他形式的调用则删除文件并告警 |
| `core/oit_composite.fsh` | `float coverage = 1.0 - sampledTransmittance;` | 92 的阈值表达式 |

### 8.2 保留并告警（可编译，只是语义变化）

- 作者自定义的 `toAbsorbance` 公式（不是旧原版体）：保留，告警说明吸收率上界已改为 `[0, 4]`。
- 签名已正确但映射算法是作者自定义的 `normalizeDepth`：保留，告警说明 92 改为 10 格分段。
- 自定义 `oit_composite` 覆盖率：无法精确判断时保留，告警。

### 8.3 删除并告警（红线 13：改不了就删）

- 改写后仍保留旧 arity 的定义或调用：`normalizeDepth` 2 参定义、`calculateDepthBounds` 1 参定义、2 参 `normalizeDepth` 调用、1 参 `calculateDepthBounds` 调用。
- `oit.glsl` 里调用 `calculateDepthBounds` 但无法证明 `alpha` 在同一作用域。
- 自检不通过的任何 OIT include（删除后由原版接管）。
- 删除时逐条告警，说明原版文件已接管、作者的哪部分内容被放弃。

### 8.4 顺序与自检（已实现）

1. 先改 include（common → bounds/sample → 调用点 → oit.glsl），再改 core 片元，最后 composite。
2. 对包内仍然存在的每个 OIT include 做 arity 自检：`void calculateDepthBounds(` 必须是两个 `float` 参数；所有 `calculateDepthBounds(` 调用必须两个实参；`float normalizeDepth(` 必须一个参数；所有 `normalizeDepth(` 调用必须一个实参。
3. core 片元不得再出现 `handleOpaquePartDiscards(`。
4. 自检由 `Shader92Upgrades.verifyOitContract` 在全部改写之后执行一次（先剥离注释，避免把示例当代码）；失败的文件按 8.3 删除。
5. 全部成功时不发任何告警（红线 15）。

### 8.5 不做的事

- 不创建 `integrate_depth.fsh`、`oit_depth_bounds_cull.fsh`（红线 12）。
- 不重做 91.0 已完成的 RGBA32 目标、vec4 输出、composite 读 `.b`。
- 不修改 `post_effect/*.json`（本边界没有 schema 变化）。
- 不碰非 OIT 的 core 程序与 include。

## 9. 测试

已由 `ModernFormat92UpgradeTest` 的 8 个用例覆盖，逐条列表见 [README.md §4.4](README.md)。
