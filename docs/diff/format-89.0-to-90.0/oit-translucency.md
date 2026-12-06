# OIT：90.0 的着色器契约

90.0 把半透明绘制从「按深度排序后直接混合」改为 **OIT（order-independent transparency）**：先做深度边界
预通道，再累积透射率与颜色，最后合成。原版的 14 个 core 着色器为此改写了 main 的结构。本文件记录契约本身，
以及旧包覆写会怎样。

## 1. 阶段机

`RenderSetup` 通过 `setOitPipelines(OitPipelineSet)` 为一个半透明 `RenderType` 关联三个管线变体，
`OitPipelineSet` 是 `(depthBoundsPipeline, transmittancePipeline, accumulatePipeline)` 的记录，
按 `OitStage`（`DEPTH_BOUNDS`、`TRANSMITTANCE`、`ACCUMULATE`）取用。三个变体都由同一个着色器程序
加不同的宏定义编译而来（`OitPipelineSet.Builder` 在 `RenderPipelines` 的片段上追加）。

是否走 OIT 由 `RenderSetup`/`RenderType` 判定：只有 `improvedTransparency` 打开、非线框、
且 `RenderSystem.isRenderingLevel`（全景图除外）时才使用 OIT 变体。`Options.improvedTransparency` 默认
false，「画质：极佳」预设会打开它，另有调试键 `key.debug.improvedTransparency`。

## 2. 定义与附件

`RenderPipelines` 中的常量（`LevelRenderer`）：

- `OIT_WAVELET_RANK = 2`、`OIT_COEFFICIENT_COUNT = 2^3 = 8`、`OIT_TRANSMITTANCE_TARGET_COUNT = 8 / 4 = 2`。

`OIT_SNIPPET` 追加的宏：

| 宏 | 值 | 作用 |
|----|----|------|
| `OIT_OPAQUE_PARTS_THRESHOLD` | `0.995` | 区分不透明像素与半透明像素的 alpha 阈值 |
| `OIT` | 1 | 打开 `oit.glsl` 的主体 |
| `WAVELET_RANK` | `2` | 小波层级 |
| `COEFF_COUNT` | `8` | 每像素的小波系数个数 |
| `COEFF_ATTACHMENT_COUNT` | `2` | 透射率目标数（`COEFF_COUNT / 4`） |

三个阶段的变体再追加：

- **depth bounds**：`OIT_ALPHA_ONLY`、`OIT_DEPTH_BOUNDS`；颜色附件 `RG32_FLOAT`、混合 `MAX`、
  深度测试 `GREATER_THAN_OR_EQUAL`；绑定 `GLOBALS` + `PROJECTION`。
- **transmittance**：`OIT_ALPHA_ONLY`、`OIT_TRANSMITTANCE`；`COEFF_ATTACHMENT_COUNT` 个 `RGBA16_FLOAT`
  加法附件；绑定 `GLOBALS` + `PROJECTION` + `DEPTH_BOUNDS_SAMPLER` + `Coeff0..1`。
- **accumulate**：`OIT_ACCUMULATE`；一个 `RGBA16_FLOAT` 加法附件；绑定 `PROJECTION` +
  `OIT_COEFFS_DEPTH_BOUNDS_SAMPLER`。

## 3. 着色器契约

`#moj_import <minecraft:oit.glsl>` 在 `OIT` 下按阶段引入：

- `oit_common.glsl`：`deviceToLinearDepth(deviceDepth)`（尊重 `B3D_DEPTH_IS_ZERO_TO_ONE` 与
  `OIT_FORCE_ZERO_DEPTH`）、`toAbsorbance(transmittance)`；
- `OIT_TRANSMITTANCE`/`OIT_ACCUMULATE` 时再引入 `oit_depth_sample.glsl`（`normalizeDepth`）；
- `OIT_DEPTH_BOUNDS` → `oit_depth_bounds.glsl`（`calculateDepthBounds`，写 `vec2 fragColor`）；
  `OIT_TRANSMITTANCE` → `oit_add_transmittance.glsl`（`addTransmittance`，写 `coeff[COEFF_ATTACHMENT_COUNT]`）；
  其余 → `oit_sample.glsl`（`sampleTransmittance`、`OIT_ACCUMULATE` 下的 `sampleColorForAccumulation`）。

`oit.glsl` 自身另提供：

- `handleOpaquePartDiscards(alpha)`：`OIT` 下丢弃 alpha 大于阈值的像素；只有
  `OIT_OPAQUE_PARTS_THRESHOLD` 时丢弃 alpha 小于等于阈值的像素（用于「不透明部分」变体）；
- `executeAlphaOnlyPhase(deviceDepth, alpha)`：`OIT_ADDITIVE` 直接 discard（加法面不遮挡），
  `OIT_DEPTH_BOUNDS` 时 alpha < 0.01 丢弃并 `calculateDepthBounds`，`OIT_TRANSMITTANCE` 时 `addTransmittance`。

## 4. 各文件的改动形态

所有受影响文件的共同骨架：

```glsl
#moj_import <minecraft:oit.glsl>
...
#ifndef OIT_ALPHA_ONLY
out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif
    return apply_fog(color, ..., fogColor);
}

void main() {
    ... // 作者的颜色计算
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
```

差异点：

- `block`、`terrain`：vsh 在 `OIT_ALPHA_ONLY` 下不再声明/采样 `Sampler2`，`vertexColor = Color`；
  fsh 的雾色在 `OIT_ACCUMULATE` 下按 alpha 预乘。`terrain.fsh` 的 `sampleNearest`/`sampleRGSS` 抽到
  `include/texture_sampling.glsl`，并改为 `#moj_import`。
- `entity`、`item`：除 OIT 外还合并了 `GLINT`（见 [shader-renames-glint-and-post.md](shader-renames-glint-and-post.md)），
  并在分支前调用 `handleOpaquePartDiscards(color.a)`；vsh 在 `OIT_ALPHA_ONLY` 下不再处理 `Sampler1`/
  `Sampler2` 与雾坐标。
- `text`、`text_background`：把原本分散在 `IS_SEE_THROUGH`/`IS_GUI` 分支里的雾计算收进
  `calculateFinalColor`，alpha 阈值 `0.1` 保持不变。
- `rendertype_crumbling`：`OIT_DEPTH_BOUNDS` 下跳过 `ColorModulator`（边界阶段只需要 alpha）。
- `rendertype_beacon_beam`：删掉 `projection.glsl` 的导入，`fragmentDistance` 移进 `calculateFinalColor`。
- `clouds`、`world_border`：改名后的文件同样接入 OIT；`clouds` 在 `OIT_DEPTH_BOUNDS` 下不乘雾。
- `position_color`、`particle`、`lightning`、`lines`、`rendertype_entity_shadow`：只有骨架与雾色预乘。

## 5. 旧覆写在 OIT 下的行为

旧覆写（89.0 形态）不含 `oit.glsl`，也不认识这些宏，因此：

- 编译仍然通过：所有改动都是加法的，旧文件只声明自己的 `out vec4 fragColor`，多附件写入是合法的；
- depth bounds 阶段：旧着色器写的是颜色而不是深度边界，边界目标里是垃圾，后续 `normalizeDepth` 失真；
- transmittance 阶段：不写 `coeff` 附件，透射率恒为空，合成时覆盖率接近 0；
- accumulate 阶段：不做透射率加权，颜色被原样累加；
- 不透明部分：没有 `handleOpaquePartDiscards`，不透明像素会在普通通道和 OIT 通道各画一次。

结果是**打开「改进的透明度」时半透明画面错误**（可能消失、过亮或遮挡错乱），关闭时与 89.0 相同。
此外 `entity`/`item` 的 vsh 在 `OIT_ALPHA_ONLY` 下不再写 `lightMapColor`/`overlayColor`，
旧 fsh 在 alpha-only 阶段读取它们只会得到未定义值，不会链接失败（原版也依赖这一点：相关函数在
alpha-only 变体里不被调用）。

## 6. 迁移判定

- **可完美迁移**：包内文件与 89.0 原版逐字节相同（或归一化后相同）→ 整份替换为 90.0 原版。
- **可等价迁移**：文件形状可核实（`out vec4 fragColor;`、`main` 末尾唯一最终赋值、有 `color` 变量）→
  注入 OIT 骨架，保留作者的颜色表达式。
- **不可迁移**：多个 `fragColor` 赋值、早退、没有 `color` 变量、作者已改动 OIT 相关段落但未完成 →
  保留原文件并告警，说明 OIT 打开时半透明会画错、关闭时不受影响。

## 7. 局限

- OIT 在 90.0 之后还会继续变化（92.0 的 `oit_depth_bounds_cull.fsh`、98.0 的深度分箱、103.0 的子通道），
  本文只描述 90.0 的契约（红线 14）。
- 注入只能保证骨架与阶段调用正确；作者自定义的颜色表达式在 alpha-only 阶段的 alpha 是否等于原版语义，
  取决于作者如何组织 `color`。
