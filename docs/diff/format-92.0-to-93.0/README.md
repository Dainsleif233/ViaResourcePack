# 格式 92.0 → 93.0（26.3-snapshot-4 → 26.3-snapshot-5）

> **证据基准**
> - 源码补丁：`refer/diff/92.0-93.0.patch`，2420 行、42 个文件、106 个 hunk、+817/−432；全部位于 `net/minecraft/client/`，不含 `assets/`，资产层的变化只能从客户端 JAR 复核。
> - 客户端 JAR：26.3-snapshot-4（sha1 `0302cf8dc4ef09afd7d30ece7f64aa799efd5de4`，40,683,890 字节）与 26.3-snapshot-5（sha1 `0cda4b16710f5b42e532b20ed9b8965c105e77a8`，40,715,483 字节）；两者 `version.json` 的 `pack_version` 分别为 `{"resource_major":92,"resource_minor":0,"data_major":111,"data_minor":0}` 与 `{"resource_major":93,"resource_minor":0,"data_major":112,"data_minor":0}`，`world_version` 5003 → 5004，`protocol_version` 1073742150 → 1073742151，`build_time` 2026-07-16T13:57:25Z → 2026-07-21T11:43:39Z。
> - `assets/` 全量差分（11397 → 11397 个文件）：新增 0、删除 0、内容变化 90，全部在 `minecraft` 命名空间（88 个着色器 + 2 个语言文件）。
> - 官方变更说明：`docs/research/resource-pack-versions/05.md:691-700`（93.0 段）。
> - 复核脚本与解包产物在 `build/stage/vrp93/`（gitignored）：`assets-diff.json`、`shaders.diff`、两个 JAR 的 `assets/` 解包目录与 `version.json`。

## 核心结论

1. **93.0 是着色器 ABI 的硬断裂点**：即使运行在 OpenGL 后端也改用 ShaderC 编译（05.md）；`#moj_import` 由 `#include` 取代，且 `ShaderManager` 删除了整个 GLSL 预处理器（`GlslPreprocessor`、`createPreprocessor`），`shaders/` 下的文件现在原样交给编译器的 include 机制。
2. **输入输出必须显式声明位置**：88 个变化着色器新增 290 条 `layout(location = N)`，顶点输出与片元输入只按位置匹配、名字被忽略（05.md）；顶点输入的名字仍必须与管线期望的名字一致。缺少位置会被 ShaderC 以 `SPIR-V requires location` 拒绝。
3. **include 文件不再带 `#version`**：92.0 的 16 个 include 中有 13 个以 `#version 330` 开头，93.0 为 0；`#include` 是文本展开，`#version` 不再是文件首行。
4. **其余着色器接口变化**：`gl_VertexID` → `gl_VertexIndex`（5 个文件 7 处）、`B3D_DEPTH_IS_ZERO_TO_ONE` → `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE`、`oit_common.glsl` 的 `toAbsorbance` 对透射率取 `max(transmittance, 0.0001)`、`rendertype_end_portal.vsh` 去掉重复的 projection 导入。
5. **语言只是观察项**：`en_us` 8259 → 8260（新增 `item.minecraft.firework_rocket.flight_duration`，`item.minecraft.firework_rocket.flight` 的值从 `Flight Duration: %s` 改为 `Flight Duration:`），`deprecated.json` 的 `removed` 追加同名旧键；没有键被删除。
6. **迁移已实现**：`Shader93Upgrades` 把 `#moj_import` 改写为 `#include`、删除 include 的 `#version`、改名 `gl_VertexID` 与 `B3D_*`，按原版 93.0 接口为 `assets/minecraft` 的阶段补全 `layout(location)` 与扩展声明，并按 93.0 的 UBO 契约把原版阶段的裸非不透明 uniform 迁入对应 `#include` 或原版内联 uniform 块。缺少位置且无法推导的 minecraft 阶段、无法归属的裸 uniform 会被删除并告警，由原版资源兜底；自定义命名空间不做 uniform 迁移。详见 §4 与 [shader-abi.md](shader-abi.md)。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `92.0` → `93.0`（`26.3-snapshot-4` → `26.3-snapshot-5`） |
| 补丁规模 | 42 文件 / 106 hunk / +817−432 |
| 文件分组（按目录） | renderer 22、model 10、multiplayer 5、gui 4、根 1（`SectionUpdateTracker`） |
| 资源包可见的资产 | 88 个着色器 + 2 个语言文件 |

### 1.1 资产差分

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `shaders/core/**` | 0 | 0 | 64 |
| `shaders/include/**` | 0 | 0 | 15 |
| `shaders/post/**` | 0 | 0 | 9 |
| `lang/**` | 0 | 0 | 2 |

`shaders/include` 共 16 个文件，唯一未变的是 `oit_depth_sample.glsl`；`core` 的 64 个阶段与 `post` 的 9 个阶段全部变化。

## 2. 变更分类与红线判定

| 资产变化 | 类别 | 判定 |
|----------|------|------|
| `#moj_import` → `#include`，`ShaderManager` 删除预处理器 | 改（着色器 ABI） | **必须迁移**：包内旧覆写保留 `#moj_import` 会以 `invalid directive: moj_import` 编译失败（05.md:15 引用的实测错误） |
| 290 条 `layout(location = N)` 与 73 条 `#extension GL_ARB_separate_shader_objects : require` | 改（着色器 ABI） | **必须迁移**：缺位置会以 `SPIR-V requires location` 失败；varying 的显式位置在 `#version 330` 下需要该扩展 |
| include 文件删除 `#version 330` | 改（着色器 ABI） | **必须迁移**：包内 include 覆写若保留 `#version`，所有包含它的程序都会失败 |
| 原版着色器的裸非不透明 uniform 迁入 uniform 块 | 改（着色器 ABI） | **必须迁移**：93.0 的 ShaderC 以 `'non-opaque uniforms outside a block' : not allowed when using GLSL for Vulkan` 拒绝，必选程序失败会导致 `ShaderManager.apply` 移除整个资源包；原版 93.0 只有 sampler 等不透明类型可以裸声明 |
| `gl_VertexID` → `gl_VertexIndex` | 改（内建变量） | 能改就改；只在 5 个原版阶段中出现 |
| `B3D_DEPTH_IS_ZERO_TO_ONE` → `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE` | 改（宏名） | 能改就改；原版只有 `oit_common.glsl` 使用 |
| `oit_common.glsl` 的 `toAbsorbance` 加 `max(…, 0.0001)`、`rendertype_end_portal.vsh` 去重复导入 | 改（实现细节） | 属于原版自身修正，不针对包内覆写做改写 |
| `lang/en_us.json`、`lang/deprecated.json` | 增/改 | 不处理：没有键被删除 |
| Java：绑定 API 更名（`bindTexture` → `setUniform`、`withSampler` → `withUniform`）、try-with-resources 展开、OIT 管线调整、僵尸/龙模型重构、网络包 record 访问器 | 内部重构 | 与资源包无关；全补丁没有 `Codec` 字段增删 |

## 3. 子文档索引

| 文档 | 内容 |
|------|------|
| [shader-abi.md](shader-abi.md) | `#include`、显式位置、include 的 `#version`、裸 uniform/UBO 迁移、`gl_VertexIndex`、旧包失败方式、当前实现与缺口、迁移规则与测试清单 |
| [java-and-render-refactors.md](java-and-render-refactors.md) | 42 个 Java 文件的分组、绑定 API 与 OIT 管线变化、模型与网络重构，以及为何与资源包格式无关 |

## 4. 迁移实现对比与完善方案

### 4.1 实现核对

| 项 | 实现 | 结论 |
|----|------|------|
| 含 `#moj_import` 的 `.vsh`/`.fsh`/`.glsl` | 已实现改写为 `#include`，保留文件 | 语义等价，成功时静默 |
| include 覆写里的 `#version` | 已实现删除 | 原版 93.0 自己也不再带 |
| `gl_VertexID`、`B3D_DEPTH_IS_ZERO_TO_ONE` | 已实现改名为 `gl_VertexIndex`、`RENDERPEARL_DEPTH_IS_ZERO_TO_ONE` | 语义等价 |
| 缺 `layout(location)` 的原版阶段 | 已实现：按名字从 93.0 接口表补全，已有位置不覆盖 | 73 个原版阶段 |
| `#extension GL_ARB_separate_shader_objects` | 已实现补在 `#version` 之后，已存在则不重复 | |
| 裸非不透明 uniform | 已实现：原版命名空间按 93.0 UBO 契约删裸声明并补 `#include` 或原版内联块；成功不告警 | 见 [shader-abi.md](shader-abi.md) §7 |
| 映射冲突或无法归属的裸 uniform | 已实现：删除该 minecraft 文件并告警（`Format 93 [file]`），说明 uniform 名与原因 | 由原版资源兜底，不生成非法/冲突着色器 |
| 自定义阶段（不在接口表） | 有缺位置声明时删除并告警，不猜位置 | ShaderC 要求显式位置，删除避免整包加载失败 |
| 未知声明名 | 从位置 8 起按声明顺序分配，并告警要求核对配对阶段 | |
| 没有 `#version` 且含 `in`/`out` 的阶段 | 删除并告警，不补位置 | 无法放置显式位置 |
| 命名空间范围 | 纯语法改名对所有命名空间执行；位置与 uniform/UBO 迁移只处理 `assets/minecraft` 命名空间的着色器 | 与红线 13 一致；自定义命名空间不迁移 uniform |
| 行为测试 | `ModernUpgrade91To96BehaviorTest`（35 个用例，其中 10 个覆盖 93.0） | 通过 |

实现位于 `core/src/main/java/top/syshub/viarp/convert/modern/Shader93Upgrades.java`，由 `ModernPackUpgrades.java` 的 93.0 分支调用；`ShaderBoundaryDiagnostics` 不再处理 93.0（只保留 85.0 与 96.0 的死阶段清理）。

### 4.2 迁移规则

1. 所有命名空间：`#moj_import` → `#include`（保留 `<...>` / `"..."` 形式）；`.glsl` include 删除 `#version`；`gl_VertexID` → `gl_VertexIndex`；`B3D_DEPTH_IS_ZERO_TO_ONE` → `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE`。
2. `assets/minecraft/shaders/` 的原版阶段：按名字从接口表补 `layout(location = N)`，在 `#version` 后补扩展声明。
3. 原版阶段的裸非不透明 uniform：按 93.0 原版 UBO 契约删除裸声明并补对应 `#include <minecraft:…>`；gui、lightmap、clouds 与 post 等原版用内联块定义的地方补原版同款内联块。已存在的 include/块不重复；sampler 等不透明类型保持不动。
4. 阶段同时需要 `ChunkSection` 与 `DynamicTransforms`（两个块都声明 `ModelViewMat`）、原版 UBO include 覆写自身，或声明 93.0 没有 UBO 的非不透明 uniform 时，删除该 minecraft 文件并告警，由原版资源兜底。
5. 接口表由 93.0 客户端 JAR 的 73 个阶段生成并作为常量嵌入 core；92.0 → 93.0 的 74 个阶段/include 声明名与顺序完全一致，所以按名字匹配是确定的。
6. 未知声明名从位置 8 起分配（原版最大位置是 7），避免与未出现的原版声明冲突；配对阶段必须同名同序才能对齐，因此告警要求作者核对。minecraft 命名空间里不在接口表且含未定位 `in`/`out` 的阶段会被删除并告警；自定义命名空间只做语法改名。
7. 已符合 93.0 约定的文件不再改动（幂等）；migrate 在删除文件后不再回写。

边界情况：只覆写一个阶段时，另一阶段来自原版，接口表按被覆写阶段自己的路径取；包内 include 被改写后引用它的阶段保持不变；CRLF 文件保持原有行尾。

### 4.3 明确不处理

- 语言键变化：没有删除。
- `oit_common.glsl` 的数值修正、`rendertype_end_portal.vsh` 的重复导入：原版自身实现，不迁移包内覆写。
- Java 内部重构：没有资源包 JSON schema 变化。
- 后续边界（94.0 起）的着色器变化：由各自节点负责。

### 4.4 验证

- `./gradlew test --tests '*ModernUpgrade91To96BehaviorTest'`（35 个用例全部通过，其中 10 个覆盖 93.0）
- `./gradlew test checkArchitecture validateAdapterMatrix`（全部通过；core 不得引用 `net/minecraft`，接口表是纯数据；9 个适配器族校验通过）
- 文档链接与标题锚点校验。
