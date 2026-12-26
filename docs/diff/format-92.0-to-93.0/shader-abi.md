# 着色器 ABI：`#include`、显式位置与 `#version`

## 1. 证据与范围

- 补丁：`refer/diff/92.0-93.0.patch`（42 文件、106 hunk、+817/−432，全部在 `net/minecraft/client/`）。
- 资产：26.3-snapshot-4 → 26.3-snapshot-5 的 `assets/minecraft/shaders` 逐文件 sha1 比对，88 个着色器变化（`core` 64、`post` 9、`include` 15），无新增、无删除（`build/stage/vrp93/assets-diff.json`、`shaders.diff`）。
- 官方说明：`docs/research/resource-pack-versions/05.md:691-700`（93.0 段）与卷首综述 `:15`。
- 客户端 JAR：`build/stage/vrp93/c_26.3-snapshot-4.jar` 与 `c_26.3-snapshot-5.jar`（sha1 见 README）。

## 2. 包含机制：`#moj_import` → `#include`

93.0 起所有后端都用 ShaderC 编译，包含由 ShaderC 的 `#include` 处理，而不是 Minecraft 自己的预处理器（05.md:696-697）。

补丁中的直接证据（`ShaderManager.java`，`refer/diff/92.0-93.0.patch:1565-1731`）：

- `:1572` 删除 `import com.mojang.blaze3d.preprocessor.GlslPreprocessor;`。
- `:1629` 删除 `GlslPreprocessor preprocessor = createPreprocessor(files, location);`，着色器源码改为原样放入 `ShaderSourceKey`。
- `:1660-1726` 删除整个 `createPreprocessor`（含 `#moj_import` 的展开、重复导入去重、相对路径 `FileUtil.normalizeResourcePath` 与 `#error` 回退）。
- `:1603-1604` `SHADER_INCLUDE_PATH = "shaders/include/"` 由 private 改为 public，说明包含解析仍以该目录为根。
- `:1730-1731` `ShaderSourceKey(Identifier id, ShaderType type)` 的 `type` 改为可空；`ShaderManager.loadShader` 现在对 `shaders/` 下所有文件调用（不再要求 `ShaderType.byLocation` 非空），`type == null` 时 `id` 就是文件位置本身。`GameRenderer.preloadUiShader` 相应改为 `type != null ? type.idConverter().idToFile(id) : id`。

对资源包的含义：`assets/<ns>/shaders/include/*.glsl` 仍是包含文件，但包内旧文件里的 `#moj_import` 不会再被任何代码展开，ShaderC 会以 `invalid directive: moj_import` 拒绝（05.md:15 引用的实测错误）。

## 3. 显式位置与匹配规则

05.md:698-700 的规则：

- 着色器的输入输出必须在源码中写明位置。
- 顶点输入的名称仍必须与预期的名称匹配。
- 顶点输出与片元输入的匹配只看位置，名字被忽略。

资产侧统计（`shaders.diff`）：新增 290 条 `layout(location = N)`、73 条 `#extension GL_ARB_separate_shader_objects : require`，没有删除任何 `layout`。`core/block` 的例子：

```glsl
// 92.0（core/block.vsh）
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

// 93.0（core/block.vsh）
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;
```

`core/block.fsh` 用相同的 0–3 接收这些 varying；`core/entity.vsh` 的顶点输入是 Position 0、Color 1、UV0 2、UV1 3、UV2 4、Normal 5，说明位置由各管线自己的顶点格式顺序决定，而不是固定的全局顺序。

`#extension GL_ARB_separate_shader_objects : require` 只加在阶段文件上（73 个），include 文件一个都没有：`#version 330` 下给 varying 写显式位置需要该扩展，而 include 文本是在宿主阶段的扩展声明之后展开的。

## 4. include 文件去掉 `#version`

- 92.0：16 个 `shaders/include/*.glsl` 中 13 个以 `#version 330` 开头。
- 93.0：16 个全部没有 `#version`。

`#include` 是文本展开，展开后的 `#version` 不在文件首行，按 GLSL 规则非法。包内 include 覆写如果保留 `#version`，所有包含它的程序都会失败；这是当前实现完全没有处理的失败面。

## 5. 其它接口变化

| 变化 | 证据 |
|------|------|
| `gl_VertexID` → `gl_VertexIndex` | 5 个文件 7 处：`core/animate_sprite.vsh`、`core/clouds.vsh`、`core/rendertype_lines.vsh`、`core/screenquad.vsh`、`post/rotscale.vsh` |
| `B3D_DEPTH_IS_ZERO_TO_ONE` → `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE` | `include/oit_common.glsl`；92.0 的全部着色器里该宏只出现 1 次，93.0 为 `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE` |
| `toAbsorbance` 防止 `log(0)` | `include/oit_common.glsl`：`clamp(-log(transmittance), 0, 4.0)` → `clamp(-log(max(transmittance, 0.0001)), 0, 4.0)` |
| 去掉重复导入 | `core/rendertype_end_portal.vsh` 在 92.0 重复 `#moj_import <minecraft:projection.glsl>`，93.0 只剩一次（也是 `#moj_import` 151 → `#include` 150 的原因） |

05.md 还提到新增 `RENDERPEARL_INSTANCE_INDEX_INCLUDES_BASE_INSTANCE`，用于说明 `gl_InstanceIndex` 采用 Vulkan 还是 OpenGL 语义；原版着色器没有使用它。

## 6. 旧包的失败方式

1. **含 `#moj_import` 的阶段或 include**：`invalid directive: moj_import`。
2. **没有 `layout(location)` 的 `in`/`out`**：`SPIR-V requires location`（05.md:15）。
3. **include 覆写带 `#version`**：被包含后 `#version` 不在首行。
4. **使用 `gl_VertexID`**：新方言只提供 `gl_VertexIndex`。

ShaderManager 里保留的错误文本是 `Failed to load required shader programs:`（必选程序加载失败会抛异常），`Failed to load shader source at `（读取失败）。也就是说失败不是「效果变差」，而是重载失败。

## 7. 当前实现

`Shader93Upgrades`（`core/src/main/java/top/syshub/viarp/convert/modern/Shader93Upgrades.java`），由 `ModernPackUpgrades` 的 93.0 分支调用；`ShaderBoundaryDiagnostics` 不再处理 93.0。

- **所有命名空间**：`#moj_import` → `#include`；`.glsl` include 删除 `#version`；`gl_VertexID` → `gl_VertexIndex`；`B3D_DEPTH_IS_ZERO_TO_ONE` → `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE`。这些是语义等价的纯语法变化，成功时保持安静。
- **`assets/minecraft/shaders/` 的原版阶段**：按 93.0 接口表给缺失的 `in`/`out` 补 `layout(location = N)`（已有位置不覆盖），并在 `#version` 之后补 `#extension GL_ARB_separate_shader_objects : require`（已有则不重复）。
- **接口表**：73 个阶段、289 条声明，从 93.0 客户端 JAR 生成后作为字符串常量嵌入 core（纯数据，不引用 MC 类）。
- **未知声明名**：从位置 8 起按声明顺序分配（原版最大位置是 7），并告警要求核对配对阶段。
- **自定义阶段**（不在接口表）：保留文件并告警，不猜位置；没有 `#version` 的阶段同样保留并告警。
- **预算**：512 文件 / 32 MiB，超出时追加「部分未迁移」告警；文件保持 CRLF/LF 原样。

仍无法自动迁移的情况：自定义阶段或声明的接口语义未知；一行跨多行的声明不会被识别；包内 include 与阶段引用的配对只在同名同序时成立。

## 8. 迁移规则与边界情况

已实现的规则：

1. **纯机械**：`#moj_import` → `#include`（尖括号与引号形式保持）、include 文件删 `#version`、`B3D_DEPTH_IS_ZERO_TO_ONE` → `RENDERPEARL_DEPTH_IS_ZERO_TO_ONE`、`gl_VertexID` → `gl_VertexIndex`。
2. **需要接口表**：给 `in`/`out` 补 `layout(location = N)`，并补 `#extension GL_ARB_separate_shader_objects : require`。92.0 与 93.0 的 74 个阶段/include 声明名与顺序完全一致，所以「按名字取位置」对原版路径是确定的。
3. **无法确定**：自定义阶段路径、声明名不在表里、只覆写了一个阶段而另一个阶段的接口未知。前两类保留文件并告警。

边界情况：

- 只覆写 `.vsh` 或只覆写 `.fsh` 时，另一阶段来自原版；位置表按被覆写的那个阶段自身路径取。
- 包内已有 `#extension GL_ARB_separate_shader_objects` 时不会重复添加。
- 包内已有位置声明时保留作者的选择，即使与接口表不同。
- `#ifdef` 两个分支里同名的声明共享同一个位置。
- 未知声明名与配对阶段的同名声明只有同名同序时才会对齐，因此需要作者核对。
- 自定义命名空间只做语法改名，不补位置；自定义阶段可能被包自己的 `post_effect` JSON 引用，因此不删除。
- 幂等：已符合 93.0 约定的文件不再被改动。

## 9. 测试清单

`ModernFormat93UpgradeTest`（8 个用例，全部通过）：

- `rewritesImportsAndDropsVersionFromIncludes`：`#moj_import` → `#include`，include 的 `#version` 删除，阶段保留自己的 `#version`。
- `addsLocationsFromTheVanillaInterface`：`core/block.vsh` 的 in/out 按接口表补全，扩展只出现一次且在 `#version` 之后。
- `keepsInterpolationQualifiers`：`flat in vec4 vertexColor;` → `layout(location = 2) flat in vec4 vertexColor;`。
- `keepsLocationsAndExtensionTheAuthorAlreadyDeclared`：已有位置与扩展不被覆盖。
- `renamesLegacyBuiltinsAndMacros`：`gl_VertexID`、`B3D_DEPTH_IS_ZERO_TO_ONE` 改名。
- `warnsAboutCustomStagesWithoutLocations`：自定义阶段保留并告警。
- `rewritesSyntaxInOtherNamespacesWithoutGuessingLocations`：其他命名空间只做语法改名。
- `isIdempotent`：第二次升级不再改动、不再告警。

## 10. 红线判定

- **红线 12**：只处理旧包已有的着色器覆写，不补齐新版本新增的着色器或定义。
- **红线 13**：改不了的文件删除并说明原因；目标已存在时保留目标；自定义命名空间一般不动。
- **红线 14**：只在 93.0 节点处理，不预判 94.0 之后的着色器变化。
- **红线 15**：纯机械变化应迁移而不是只告警；确实无法确定接口时才删除并告警。