# 97.1 的着色器 include 加载与 OIT 深度边界

## 0. 一句话

97.1 把 include 的来源限定为 `shaders/include/*.glsl`，并把 OIT 的深度/颜色拷贝从渲染后端换成 blit 着色器。原版着色器文件的接口没有变化，旧资源包不需要迁移。

## 1. 证据来源

| 项目 | 内容 |
|------|------|
| 源码补丁 | [refer/diff/97.0-97.1.patch](../../../refer/diff/97.0-97.1.patch)：1,813 行，26 文件，101 hunk，+473/−399 |
| 客户端 JAR | 26.3-snapshot-10 `b36eac90fae6cce3c83c5cb42e11d3ea8cd04f19`（41,340,550 B）；26.3-pre-1 `32cf188ffc8c6a4143e74b1dcc689267566d73fb`（41,470,782 B） |
| 资产差分 | `assets/minecraft` 11,602 → 11,603：新增 `shaders/core/blit_depth.fsh`；变更 8（`lang/en_us.json`、`shaders/core/oit_depth_bounds_cull.fsh`、6 张纯美术贴图） |
| 版本说明 | [resource-pack-versions/05.md:766](../../research/resource-pack-versions/05.md)（97.1：「加入了 `core/blit_depth.fsh` 核心着色器，作为基于渲染后端复制深度纹理内容的方法的替代，基于渲染后端复制深度纹理内容的方法在某些设备上无法正常工作」） |
| 26.4 源码 | `GlslCompiler.processInclude` 在 MC 检出的 26.4 RC1 上核对（`src/com/mojang/blaze3d/pipeline/GlslCompiler.java:49-59`）；这不是 97.1 JAR 内的字节码，只用来确认解析端不拼前缀 |

## 2. include 的注册与解析

### 2.1 97.0 的注册方式

`ShaderManager.loadConfigs` 用 `isShader` 过滤 `shaders` 下的资源（[补丁 :1647-1648](../../../refer/diff/97.0-97.1.patch#L1647-L1648)）：

- `.vsh`/`.fsh`：由 `ShaderType.byLocation` 识别，键是 `(type.idConverter().fileToId(location), type)`；
- 其余任意 `.glsl`：也当作 include 读入，键是 `(location, null)`，即**完整资源路径**（`minecraft:shaders/include/fog.glsl`）。

### 2.2 97.1 的注册方式

`loadConfigs` 改为列出 `shaders` 下的全部资源（[补丁 :1575](../../../refer/diff/97.0-97.1.patch#L1575)），再分流（[补丁 :1581-1585](../../../refer/diff/97.0-97.1.patch#L1581-L1585)）：

- `ShaderType.byLocation(location) != null` → 着色器源码；
- 否则 `SHADER_INCLUDE_CONVERTER.matches(location)` → include。

`SHADER_INCLUDE_CONVERTER = new FileToIdConverter("shaders/include", ".glsl")`（[补丁 :1552-1553](../../../refer/diff/97.0-97.1.patch#L1552-L1553)），include 的键是 `fileToId(location).withSuffix(".glsl")`（[补丁 :1663-1665](../../../refer/diff/97.0-97.1.patch#L1663-L1665)）：`assets/minecraft/shaders/include/fog.glsl` → `minecraft:fog.glsl`。include 内容预先封装成 `CachedIncludeSource`，`Configs` 也从 `(shaderSources, postChains)` 变成 `(shaderSources, includeSources, postChains)`。

### 2.3 解析端

97.1 的 `GlslCompiler.processInclude` 直接 `Identifier.tryParse(requestedShader)` 再 `shaderSource.getInclude(id)`，**不拼任何前缀**。历史上 id 是以 `shaders/include/` 为基准的：格式 35→36 的文档记录了当时 `applyImport` 对 id 执行 `withPrefix("shaders/include/")`（见 [format-35-to-36](../format-35-to-36/README.md) §1 与 §2.6），所以 `#include <minecraft:fog.glsl>` 在两端都指向 `shaders/include/fog.glsl`。

### 2.4 判定：不迁移

- 能在 97.0 解析到的 include 本来就在 `shaders/include/` 下，97.1 仍然注册它们，只是键从完整路径变成 include 相对 id；
- 指到 `include/` 之外只能靠 `..`/`./` 冗余路径，而格式 36 起不再归一化，97.0 上这条路已经不通；
- 因此 97.0 上工作的包不会因为这次收窄而失效。`include/` 之外的 `.glsl` 在 97.0 就是无法被 import 的死文件，97.1 只是不再登记；它不会导致加载失败，属于作者自有文件，不删、不改、不告警。

自定义命名空间同理：`SHADER_INCLUDE_CONVERTER.matches` 对 `assets/<ns>/shaders/include/*.glsl` 一并成立，模组不需要区分命名空间，也不需要改动任何包内文件。

## 3. OIT 深度边界

### 3.1 97.0：渲染后端拷贝

- `OutputTarget` 暴露 MAIN/OUTLINE/TERRAIN_DEPTH/DEPTH_BOUNDS/TRANSMITTANCE/ACCUMULATE 等目标；
- `LevelRenderer` 用 `copyDepthFrom`/`copyColorFrom` 在目标之间复制：`oitCloudDepth.copyDepthFrom(mainTarget)`、`depthBoundsCopyTarget.copyColorFrom(depthBoundsTarget)`、`terrainTarget.copyDepthFrom(mainTarget)`；
- `OitRenderPassProvider.Parameters` 是不可变 record `(depthBoundsTargetView, accumulateTargetView, depthTextureView)`，transmittance 附件直接取 `OutputTarget.TRANSMITTANCE_TARGETS[i]`。

### 3.2 97.1：blit 管线

| 管线 | 顶点 | 片元 | 绑定组 | 深度状态 | 颜色目标 |
|------|------|------|--------|----------|----------|
| `BLIT_DEPTH_BOUNDS` | `core/screenquad` | `core/blit_screen` | `IN_SAMPLER` | 未声明 | RGBA32_FLOAT |
| `BLIT_DEPTH_DURING_DEPTH_BOUNDS` | `core/screenquad` | `core/blit_depth` | `IN_SAMPLER` | `ALWAYS_PASS`，写深度 | RGBA32_FLOAT |
| `BLIT_DEPTH` | `core/screenquad` | `core/blit_depth` | `IN_SAMPLER` | `ALWAYS_PASS`，写深度 | 无 |

新增原版片元 `core/blit_depth.fsh`（203 B）的全部内容：

```glsl
#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

void main() {
    gl_FragDepth = texture(InSampler, texCoord).r;
}
```

### 3.3 流程对比

| 场景 | 97.0 | 97.1 |
|------|------|------|
| 深度边界剔除 | depthBounds 颜色 → depthBoundsCopy；cull 程序读副本、写 depthBounds | `BLIT_DEPTH_BOUNDS` 把 depthBounds 颜色 blit 到 depthBoundsCulled；cull 程序读 `DepthBoundsSampler = depthBounds`、写 depthBoundsCulled（[补丁 :1359-1377](../../../refer/diff/97.0-97.1.patch#L1359-L1377)） |
| 水面遮罩 | `terrainTarget.copyDepthFrom(mainTarget)` | `BLIT_DEPTH` + `InSampler = mainTarget`（[补丁 :1390-1400](../../../refer/diff/97.0-97.1.patch#L1390-L1400)） |
| 云的深度边界 | `oitCloudDepth.copyDepthFrom(mainTarget)` 后渲染云 | `DEPTH_BOUNDS` 阶段先 `BLIT_DEPTH_DURING_DEPTH_BOUNDS`（`InSampler = mainDepthTextureView`）再渲染云（[补丁 :1054](../../../refer/diff/97.0-97.1.patch#L1054)） |
| 目标与参数 | `depthBoundsCopy`；`Parameters` record | `depthBoundsCulled`（[补丁 :1457-1458](../../../refer/diff/97.0-97.1.patch#L1457-L1458)）；`Parameters` 变为可变类，`setDepthBoundsTargetView` 在 cull 后切换视图（[补丁 :1742-1766](../../../refer/diff/97.0-97.1.patch#L1742-L1766)） |

### 3.4 对旧资源包的兼容性

- `core/oit_depth_bounds_cull.fsh`：两个 JAR 的逐行 diff 只有一处「删掉空行」，uniform（`DepthBoundsSampler`）、输入输出与 `gl_FragDepth` 全部不变 ⇒ 作者按格式 92 迁移过的覆写继续编译、继续正确。
- `core/blit_depth.fsh`：原版新增程序，红线 12 不创建、不补齐。
- `core/blit_screen.fsh`：本身未变，但 `BLIT_DEPTH_BOUNDS` 让它多了 OIT 深度边界这个消费者。作者覆写会同时作用于这里，项目没有安全的自动处置（共享程序，不能替作者改写，也不能另存原版内容），保留原文件。
- `core/screenquad.vsh`：未变，新管线沿用同一顶点阶段。
- 格式 92 的 OIT include 契约迁移（`Shader92Upgrades`）在本边界仍然有效：97.1 没有改动任何 `include/oit_*.glsl` 或 `oit.glsl`。

## 4. 位图字体

`BitmapProvider` 的 `NativeImage.read(Format.RGBA, resource)` 改为 `NativeImage.read(resource)`（[补丁 :336-337](../../../refer/diff/97.0-97.1.patch#L336-L337)）：PNG 按自身格式解码。26.4 RC1 的 `BitmapProvider.java:218` 保持同一写法，并在 `:156` 用 `image.format().components() > 1` 处理单通道图，说明新代码有意支持非 RGBA 字体图。

对资源包：非 RGBA 的字体图在旧行为下被强制展开成 RGBA，字形变成不透明方块，本来就不可用；没有可等价迁移的目标，不处理。普通带 alpha 的字体图仍是 RGBA，行为不变。

## 5. 复核要点

1. 若后续节点的 `oit_*.glsl` 或 `oit.glsl` 再变，用 `Shader92Upgrades` 的契约自检思路重新取证，不要只看文件名。
2. 不要因为本节点新增 `core/blit_depth.fsh` 就在转换器里创建它（红线 12）。
3. `core/blit_screen.fsh` 一旦在后续版本变化，要重新评估它同时服务 UI、后处理与 OIT 深度边界的三重身份。
4. include 的合法位置只有 `shaders/include/*.glsl`；如果将来又放宽，才需要重新评估死文件口径。
