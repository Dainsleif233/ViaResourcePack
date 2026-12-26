# 后处理与着色器：64 → 65

本文件是 [README.md](README.md) 的子文档，记录 25w31a（格式 65.0）对后处理管线与着色器接口的改动，以及旧资源包在新客户端上的后果和迁移方案。证据来自 `refer/diff/64-65.0.patch`、两个客户端 JAR 的 `assets` 逐文件比对，以及官方更新日志 [04.md:18-41](../../research/resource-pack-versions/04.md)。

## 1. 渲染路径的变化

| 项 | 1.21.8（64） | 25w31a（65） |
|---|---|---|
| `PostPass` 的几何 | `POSITION` 顶点格式的四边形顶点缓冲 + 索引缓冲 | 无顶点/索引缓冲 |
| 绘制调用 | `drawIndexed(0, 0, 6, 1)` | `renderPass.draw(0, 3)` |
| 管线 | `POST_PROCESSING_SNIPPET` 使用四边形格式，并声明 `Projection` uniform | `.withVertexFormat(DefaultVertexFormat.EMPTY, Mode.TRIANGLES)`，不再声明 `Projection` |
| 顶点着色器输入 | `in vec4 Position`、`ProjMat`（via `#moj_import <minecraft:projection.glsl>`） | 无顶点属性；用 `gl_VertexID` 生成全屏三角形 |

`PostPass` 的补丁同时删除了 `getQuadVertexBuffer()`、`getSequentialBuffer(Mode.QUADS)`、`setVertexBuffer`/`setIndexBuffer`，这正是旧顶点着色器失效的原因：`Position` 不再有缓冲供给，`ProjMat` 不再上传。

## 2. 新增的全屏三角形顶点着色器

`assets/minecraft/shaders/core/screenquad.vsh`（65 新增，全文）：

`glsl
#version 150

out vec2 texCoord;

void main() {
    vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    vec4 pos = vec4(uv * vec2(2, 2) + vec2(-1, -1), 0, 1);
    gl_Position = pos;
    texCoord = uv;
}
`

三个顶点（`gl_VertexID` 0/1/2）覆盖整个屏幕，`texCoord` 为 0..1。它不读取任何 uniform，也不依赖投影矩阵。

## 3. 原版 `post_effect` 的逐文件对照

6 个 `post_effect` JSON 全部被修改；所有被改的 pass 的 `vertex_shader` 都指向 `minecraft:core/screenquad`，`minecraft:post/rotscale` 是唯一保留的旧顶点着色器。

| 文件 | pass 数 | 64 引用的顶点着色器 | 65 的顶点着色器 |
|---|---|---|---|
| `post_effect/blur.json` | 6 | `post/blur` | `core/screenquad` |
| `post_effect/creeper.json` | 2 | `post/sobel` | `core/screenquad` |
| `post_effect/entity_outline.json` | 4 | `post/sobel`、`post/blur`、`post/blit` | `core/screenquad` |
| `post_effect/invert.json` | 2 | `post/blit` | `core/screenquad` |
| `post_effect/spider.json` | 10 | 4×`post/blur`、5×`post/rotscale`、1×`post/blit` | 4×`core/screenquad`、5×`post/rotscale`、1×`core/screenquad` |
| `post_effect/transparency.json` | 2 | `post/screenquad`、`post/blit` | `core/screenquad` |

## 4. 着色器源的变化

### 4.1 删除的顶点着色器（6 个）

- `shaders/core/blit_screen.vsh`
- `shaders/post/blit.vsh`
- `shaders/post/blur.vsh`
- `shaders/post/invert.vsh`
- `shaders/post/screenquad.vsh`
- `shaders/post/sobel.vsh`

### 4.2 64 的顶点着色器接口

| 文件 | 声明与输出 |
|---|---|
| `post/blur.vsh` | `in vec4 Position`、`ProjMat`；`out texCoord`；`out sampleStep = (1 / InSize) * BlurDir` |
| `post/sobel.vsh` | 同上；`out oneTexel = 1 / InSize` |
| `post/invert.vsh` | 同上；在顶点阶段做 `sizeRatio` 缩放与 y 翻转 |
| `post/blit.vsh`、`post/screenquad.vsh` | 同上；只输出 `texCoord` |
| `core/blit_screen.vsh` | `in vec3 Position`；`Position.xy * 2 - 1` |

### 4.3 65 的调整

`@post/rotscale.vsh` 保留但被重写：删除 `projection.glsl` 导入与 `in vec4 Position`，改用 `gl_VertexID` 的 uv 公式，`gl_Position = pos`、`texCoord = uv`，旋转/缩放计算不变。

6 个片段着色器把原先由顶点着色器提供的 varying 改在片段阶段计算：

| 文件 | 删除 | 新增 |
|---|---|---|
| `post/box_blur.fsh` | `in vec2 sampleStep` | `SamplerInfo`/`BlurConfig` UBO；`vec2 oneTexel = 1.0 / InSize; vec2 sampleStep = oneTexel * BlurDir;` |
| `post/entity_outline_box_blur.fsh` | `in vec2 sampleStep` | 同上 |
| `post/bits.fsh` | `in vec2 oneTexel` | `oneTexel = 1.0 / InSize;` |
| `post/color_convolve.fsh` | `in vec2 oneTexel` | 同上 |
| `post/entity_sobel.fsh` | `in vec2 oneTexel` | `SamplerInfo` UBO；`oneTexel = 1.0 / InSize;` |
| `post/invert.fsh` | — | `SamplerInfo` UBO；`vec2 sizeRatio = OutSize / InSize;`（当前未使用） |

65 剩下的 `shaders/post` 文件：`bits`、`blit`、`box_blur`、`color_convolve`、`entity_outline_box_blur`、`entity_sobel`、`invert`、`spiderclip`、`transparency` 的 `.fsh`，以及 `rotscale.vsh`。

## 5. 旧包在 65 客户端上的后果

| 包内内容 | 65 上的结果 | 依据 |
|---|---|---|
| `post_effect/*.json` 的 `vertex_shader` 仍指向已删的 `post/{blur,sobel,blit,invert,screenquad}` 或 `core/blit_screen` | 着色器源找不到，整条后处理链加载失败并被禁用（效果不生效，日志报错） | `ShaderManager` 字符串：`“Failed to load shader source at {}”`、`“Failed to load required shader programs:”`（RuntimeException）、`“Failed to parse post chain at {}”`、`“Failed to load post chain: {}”` + `Optional.empty()` |
| 覆写了已删的 6 个 vsh | 影子文件，无消费者 | `ShaderManager` 只按 JSON 引用加载 |
| 覆写了保留的 fsh，且仍声明 `in vec2 sampleStep` / `in vec2 oneTexel` | 与 `core/screenquad` 链接失败（顶点阶段不再输出该 varying） | 4.3 的对照 |
| 覆写了旧的 `post/rotscale.vsh`（读 `Position`/`ProjMat`） | 无顶点属性、无投影 uniform，几何退化 | 4.3 |
| 只覆写 fsh、JSON 用原版的 | JSON 已指向 `core/screenquad`，若 fsh 接口与新输入匹配则正常 | 4.3 |
| 覆写 `post_effect` JSON，但 `vertex_shader` 已是 `core/screenquad`（作者提前适配） | 正常，不应再改 | 幂等要求 |

## 6. 迁移规则（已实现）

目标：让旧包的后处理在 65 上与 64 等价，同时不误伤已适配或自定义的包。

1. **重写顶点着色器引用**（所有命名空间）：扫描 `assets/<ns>/post_effect/**/*.json`。若 pass 的 `vertex_shader` 为 `minecraft:post/blur`、`minecraft:post/sobel`、`minecraft:post/blit`、`minecraft:post/invert`、`minecraft:post/screenquad` 或 `minecraft:core/blit_screen`，改为 `minecraft:core/screenquad`，每个文件告警一次。`minecraft:post/rotscale` 保留。非 `minecraft` 命名空间的着色器引用不动（自定义着色器由作者负责）。
2. **删除无消费者的原版顶点着色器覆写**（只 `minecraft` 命名空间）：`assets/minecraft/shaders/core/blit_screen.vsh` 与 `assets/minecraft/shaders/post/{blit,blur,invert,screenquad,sobel}.vsh` 直接删除并告警；`assets/<其他命名空间>/shaders/...` 的同名文件不动（红线 13 只针对原版命名空间）。
3. **告警保留的着色器覆写**：对仍存在的 `assets/minecraft/shaders/post/*.vsh` 与 `assets/minecraft/shaders/post/*.fsh`（包括 `rotscale.vsh`），若文本仍含旧接口（`in vec4 Position`、`projection.glsl`、`in vec2 sampleStep`、`in vec2 oneTexel`），告警说明可能链接失败或几何退化；不自动删除，因为无法区分作者是否已自行适配。
4. **坏 JSON**：保持宽松解析（本项目 `Json`），解析失败则保留原文件并告警，不删除。
5. **幂等**：已指向 `core/screenquad` 的 pass、已删除的 vsh 不产生第二次改动或告警。
6. 保持现有的 `warnUnsupportedExtensions` 全局提示（有 `shaders/` 或 `post_effect/` 时）。

实现位置：`ModernPackUpgrades.apply` 的 65.0 分支（[ModernPackUpgrades.java:49-51](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L49-L51)）调用 [PostEffect65Upgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/PostEffect65Upgrades.java)（`rewriteVertexShaders`、`removeDeadStages`、`warnLegacyStages`）。

## 7. 边界情况

- pass 数组为空或没有 `vertex_shader` 字段：跳过。
- 同一 JSON 的多个 pass 引用同一个已删 vsh：每个 pass 都改写，只告警一次。
- `vertex_shader` 为相对名（无命名空间）：Minecraft 资源位置默认 `minecraft` 命名空间，按 `minecraft:` 处理。
- JSON 里有 `fragment_shader` 指向已删的 fsh：不属于本边界（65 没删那些 fsh），不改。
- 包内 `shaders/post/rotscale.vsh` 已是新接口：不再告警。
- 包内 `post_effect` 引用自定义 `post/xxx`（非原版文件）：不改。
- 65 才有的 `core/screenquad.vsh` 被旧包覆写且内容为旧接口：告警（第 3 条规则覆盖 `post/*`，可扩展到 `core/*`）。

## 8. 测试清单

`ModernFormat65UpgradeTest`（`core/src/test/java/top/syshub/viarp/convert/ModernFormat65UpgradeTest.java`，6 个用例）已覆盖：

- 引用 `post/blur`、`post/sobel` 的 `post_effect` 被改写为 `core/screenquad` 并告警；同一文件多个 pass 各自改写；
- `post/rotscale` 与自定义着色器引用保留、文件不被重写、无告警。
- 已适配包（已是 `core/screenquad`）幂等、无告警。
- `assets/minecraft/shaders/post/blur.vsh` 与 `core/blit_screen.vsh` 覆写被删除并告警；`assets/mypack/shaders/post/blur.vsh` 保留。
- 坏 JSON 保留并告警。
- 旧接口 fsh/rotscale 产生告警、文件保留。
- 自定义命名空间 `assets/mypack/post_effect` 的引用重写由同一路径规则覆盖（`assets/[^/]+/post_effect/`），不额外区分命名空间。

## 9. 红线判定

- **红线 12**：65 新增的铜器时代资产不处理；本迁移只改旧包已有内容的定义方式（顶点着色器引用与死文件），符合。
- **红线 13**：删除已无消费者的原版 vsh（「删：无消费者的资源删除」）；引用被「改」为 `core/screenquad`；作者已自行适配时不覆盖。
- **红线 14**：只处理 65.0；65.1/65.2 的粒子、纹理、声音事件不在本节点。
