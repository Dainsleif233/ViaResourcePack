# 56 → 57 后处理链 UBO 化逐条对照

本文件是 [format-56-to-57](README.md) 的子文档，记录 25w15a → 25w16a 六条原版 `post_effect/*.json` 的逐 pass 块名、字段类型与旧新 JSON 形态对照，以及解码失败的确切位置。

## 1. schema 的形变

`PostChainConfig.Pass` 的 `uniforms` 字段从 `Uniform.CODEC.listOf()` 换成 `UNIFORM_BLOCKS_CODEC = Codec.unboundedMap(Codec.STRING, UniformValue.CODEC.listOf())`（[56-57.patch:7650](../../../refer/diff/56-57.patch#L7650)、[:7658](../../../refer/diff/56-57.patch#L7658)）：

| 层 | 56 形态 | 57 形态 |
| --- | --- | --- |
| 顶层容器 | 数组 `[…]`，per-pass 平铺 | 对象 `{"块名": […]}` |
| 条目字段 | `{name, type, values}`，`values` 是 float 数组 | `{name, type, value}`，标量裸值 / 向量数组 |
| 类型名 | `int / float / vec2 / vec3 / vec4 / ivec3 / matrix4x4` | 同名七种（`UniformValue.Type` 枚举） |
| 缺省 | `values` 可缺省 | `value` 为必需字段 |

删除的旧 record：`record Uniform(String name, String type, Optional<List<Float>> values)` 与它的 `setOnRenderPass(RenderPass)`（[:7667-7697](../../../refer/diff/56-57.patch#L7667-L7697)）。

## 2. 解码失败的确切位置

`ShaderManager` 解析 `post_effect` 的流程是 `JsonParser.parseReader()` → `Codec.parse(JsonOps.INSTANCE, json).getOrThrow(gtx.a)`（`gtx.a` 即 `PostChainConfig.CODEC`），失败时只 catch `IOException` 与 `com.google.gson.JsonParseException`，打一条 `Failed to parse post chain at {}` 后 **直接 return、跳过该条目**。

因此旧 JSON 的命运是确定的：**不崩、不报错弹窗、该链完全不生效**。这也解释了为什么本类问题在实机上表现为「后处理没效果」而不是「资源包加载失败」。

## 3. 六条链的逐 pass 对照

### 3.1 blur.json（6 pass，全 `BlurConfig`）

| pass | 56 | 57 |
| --- | --- | --- |
| 1–6 | `{"name":"BlurDir","type":"vec2","values":[1.0,0.0]}`（`Radius` 无 `values`，沿用默认） | `{"name":"BlurDir","type":"vec2","value":[1.0,0.0]}` 与 `{"name":"Radius","type":"float","value":0.0}` |

文件行数从 143 增到 162，原因只是 25w15a 里第 5、6 个 pass 的 `"}, {"` 挤在一行、25w16a 展开成多行，**不是内容增加**。

### 3.2 creeper.json（COLOR → BITS）

| pass | 块名 | 字段 |
| --- | --- | --- |
| 1 | `ColorConfig` | `RedMatrix = [0,0,0]`、`GreenMatrix = [0.3,0.59,0.11]`、`BlueMatrix = [0,0,0]`（均 vec3） |
| 2 | `BitsConfig` | `Resolution = 16.0`、`MosaicSize = 4.0`（标量裸值；56 里写作 `[16.0]` 这类单元素数组） |

### 3.3 entity_outline.json（SOBEL → OUTLINE_BLUR → OUTLINE_BLUR → BLIT）

| pass | 块名 | 字段 |
| --- | --- | --- |
| 1 | 无 `uniforms` 键 | 56 与 57 均无 |
| 2 | `BlurConfig` | `BlurDir` + **新增 `Radius = 2.0`** |
| 3 | `BlurConfig` | 同上 |
| 4 | `BlitConfig` | `ColorModulate = [1,1,1,1]` |

第 2、3 pass 的 `Radius` 在 56 里根本没有该条目，57 显式写出 2.0——这是**新增默认值**而非改名，重写时必须主动补上（项目在 [PostEffectUpgrades.java:242-245](../../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java#L242-L245) 里硬编码了这一步）。

### 3.4 invert.json（INVERT → BLIT）

| pass | 块名 | 字段 |
| --- | --- | --- |
| 1 | `InvertConfig` | `InverseAmount`：56 为 `[0.8]` 数组，57 为裸 `0.8` |
| 2 | `BlitConfig` | `ColorModulate` |

### 3.5 spider.json（4×BLUR → 2×(ROTSCALE + SPIDER) → BLIT，共 8 pass）

| pass | 块名 | 字段 |
| --- | --- | --- |
| 1–4 | `BlurConfig` | `BlurDir` |
| 5–8 | **同时两个块** | `RotScaleConfig`（`InScale`/`InOffset`/`InRotation`）与 `SpiderConfig`（`Scissor`/`Vignette`） |
| 末 | `BlitConfig` | `ColorModulate` |

**pass5~8 是本边界唯一需要「一个 pass 两个块」的形态。** 项目当前的 `rewritePass` 输出 `Collections.singletonMap(rule.block, output)`，结构上只能表达单块，这是 `spider.json` 无法用现有规则覆盖的根本原因，而不是白名单缺项。

### 3.6 transparency.json（BLIT）

pass1 无 `uniforms`，pass2 为 `BlitConfig`（`ColorModulate`）。形态最简单，扩多块输出后可一并覆盖。

## 4. 块名与 pipeline 声明的对应关系

块名必须与 `RenderPipeline` 里 `withUniform("块名", UniformType.UNIFORM_BUFFER)` 的声明逐字一致，否则 `glGetUniformBlockIndex` 返回 −1、**静默跳过绑定**（无日志）。本边界涉及的块名：

| 块名 | 声明处 | 字段来源 |
| --- | --- | --- |
| `SamplerInfo` | `createPass` 统一声明（[56-57.patch:7456](../../../refer/diff/56-57.patch#L7456)） | `PostPass` 的 `MappableRingBuffer`，取代旧 `OutSize` 与 `<Name>Size` |
| `BlurConfig` | `post/blur.vsh` | `BlurDir` / `Radius` |
| `InvertConfig` | `post/invert.fsh` | `InverseAmount` |
| `ColorConfig` | `post/color_convolve.fsh` | 三个 vec3 矩阵 |
| `BitsConfig` | `post/bits.fsh` | `Resolution` / `MosaicSize` |
| `BlitConfig` | `post/blit.fsh` | `ColorModulate` |
| `RotScaleConfig` | `post/rotscale.vsh` | `InScale` / `InOffset` / `InRotation` |
| `SpiderConfig` | `post/spiderclip.fsh` | `Scissor` / `Vignette` |

这些块名字符串在 25w16a 的 JAR 常量池里 **0 命中**——它们只存在于 GLSL 源码与 JSON 中，Java 侧不出现。因此核对方块名的唯一可靠办法是逐字节读 JAR 内的 `shaders/post/*.vsh|fsh`，不能靠类扫描。

## 5. box_blur 的唯一行为语义变化

`shaders/post/box_blur.fsh` 的半径计算在 57 变了：

- 56：`float actualRadius = round(Radius);`
- 57：`float actualRadius = Radius >= 0.5 ? round(Radius) : float(MenuBlurRadius);`，并新增 `#moj_import <minecraft:globals.glsl>`

即「未显式给半径」时不再恒为 0，而是跟随菜单模糊度设置。这是本边界 12 个 `shaders/post` 改动里**唯一一处改变渲染结果**的，其余全是 uniform 搬家。旧包若覆写 `box_blur.fsh`，在 57 会丢掉这条联动（仍能编译，因为 `Radius` 由 pipeline 以 UBO 提供、旧源码读不到就恒 0）。
