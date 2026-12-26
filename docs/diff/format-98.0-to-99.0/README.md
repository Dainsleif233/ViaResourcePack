# 格式 98.0 → 99.0（26.4-snapshot-1 → 26.4-snapshot-2）

> **证据基准**
> - 源码补丁：`refer/diff/98.0-99.0.patch`，6647 行、130 个文件、+1951/−1417；全部位于 `net/minecraft/client/`，不含 `assets/`，资源层变化从客户端 JAR 复核。
> - 客户端 JAR：26.4-snapshot-1（sha1 `99dea8ec5ae3c5adc7d246061a90960e7d8441c3`，41,549,885 字节）与 26.4-snapshot-2（sha1 `57390e151851510972714846a752c6b8307f7fae`，41,582,220 字节）；`version.json` 的 pack 版本 `{resource 98.0, data 122.0}` → `{99.0, 122.1}`，`world_version` 5119 → 5120，`protocol_version` 1073742163 → 1073742164，`build_time` 2026-09-22T13:36:35Z → 2026-09-29T11:30:27Z。
> - `assets/` 全量差分（11604 → 11608 个文件）：新增 5、删除 1、内容变化 12，全部在 `minecraft` 命名空间。
> - 官方变更说明：`docs/research/resource-pack-versions/06.md:25-34`（99.0 段）。
> - 复核产物在 `build/stage/vrp99/`（gitignored）：`assets-diff.json`、两个 JAR 的解包目录 `x/f980`、`x/f990` 与下载/解包/差分脚本。

## 核心结论

1. **`core/screenquad.vsh` 被 `core/screentriangle.vsh` 取代**：旧文件删除、新文件加入，原版 19 个后处理 pass 的 `vertex_shader` 引用全部改名（blur 6、creeper 2、entity_outline 4、invert 2、spider 5）。这是本节点唯一影响旧包既有引用的改名。
2. **新增三件套**：`core/blit_clouds.fsh`、`core/sky_occluder.vsh/.fsh`、`include/fullscreen_triangle.glsl`。它们是新内容（红线 12），旧包不可能引用。
3. **`clouds.fsh` 移除 OIT 支持**：不再包含 `oit.glsl`，也不再调用 `sampleColorForAccumulation` / `executeAlphaOnlyPhase`。
4. **`terrain.fsh` 增加 `IMPROVED_FOG` 路径**：在同一个宏下新增 `SkySampler`、`CloudsSampler`、`CloudsDepthSampler` 与新的雾混合算法。
5. **OIT include 的深度参数化**：`addTransmittance(float)` → `addTransmittance(float, float deviceDepth)`；`sampleColorForAccumulation(vec4)` → `(vec4, float deviceDepth)`，并保留一个 1 参重载。旧包若覆写这些 include 或直接调用它们，会因参数个数不匹配而编译失败。
6. **99.0 的迁移已实现**（`Shader99Upgrades`），98.0 边界没有单独迁移；`PackFormatHistory.LAST_CLIENT_TARGET = 97.1`（`core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:15`），`route` 在 `:48` 拒绝超过它的目标：98.0–104.0 已登记但不可达。详见 §4。
7. 全补丁没有 `Codec` 字段增删：非着色器的资源包 JSON schema 不变；语言只有值变化与新增键。

## 1. 版本跃迁与文件分组

| 事实 | 值 |
|------|----|
| 格式节点 | `98.0` → `99.0`（`26.4-snapshot-1` → `26.4-snapshot-2`） |
| 补丁规模 | 130 文件 / +1951−1417 |
| 文件分组（按目录） | `gui` 79、`renderer` 24、`model` 13、`multiplayer` 3、`sounds` 2、`resources` 1、`player` 1、`input` 1、根目录 6（`Camera`、`KeyMapping`、`Minecraft`、`MouseHandler`、`Options`、`Screenshot`） |
| 新增 Java 文件 | 9：`gui/components/debug/{DebugColumn,DebugCustomRenderer,DebugFact,DebugFacts,DebugGroup,DebugGroupContents,DebugGroups}.java`、`model/{ArmorStandModelTransformer,BabyModelTransform}.java` |
| 删除 Java 文件 | 无 |
| 资源包可见的资产 | 15 个着色器、2 个后处理目录、2 个语言文件 |

### 1.1 资产差分

| 类别 | 新增 | 删除 | 内容变化 |
|------|-----:|-----:|---------:|
| `shaders/core/**` | 4（`blit_clouds.fsh`、`screentriangle.vsh`、`sky_occluder.vsh`、`sky_occluder.fsh`） | 1（`screenquad.vsh`） | 2（`clouds.fsh`、`terrain.fsh`） |
| `shaders/include/**` | 1（`fullscreen_triangle.glsl`） | 0 | 3（`oit.glsl`、`oit_add_transmittance.glsl`、`oit_sample.glsl`） |
| `post_effect/**` | 0 | 0 | 5（`blur`、`creeper`、`entity_outline`、`invert`、`spider`） |
| `lang/**` | 0 | 0 | 2 |

## 2. 变更分类与红线判定

| 资产变化 | 类别 | 判定 |
|----------|------|------|
| `post_effect/*.json` 的 `vertex_shader`：`core/screenquad` → `core/screentriangle` | 挪（引用改名） | **必须迁移**：包内后处理 JSON 引用的旧 id 在没有对应文件时无法解析，整条后处理链加载失败 |
| `shaders/core/screenquad.vsh` 被删除 | 删 | 包内覆写若无任何后处理引用它，就是无消费者资源 → 删除；若有引用则保留（见 [shaders-and-post-effects.md](shaders-and-post-effects.md) §7） |
| `blit_clouds.fsh`、`sky_occluder.vsh/.fsh`、`fullscreen_triangle.glsl` | 增 | 不处理（红线 12） |
| `clouds.fsh` 移除 OIT | 改（原版实现） | 旧包覆写仍能编译（1 参重载保留），不强制迁移；行为由原版新管线决定 |
| `terrain.fsh` 的 `IMPROVED_FOG` | 增（宏内新 uniform） | 不处理：新 uniform 只在宏定义时声明，旧覆写不声明也不会被使用 |
| `addTransmittance` 1 参 → 2 参 | 改（接口） | **必须迁移**：旧包覆写的 `oit.glsl` 调用 1 参会编译失败；旧包覆写的 `oit_add_transmittance.glsl` 定义 1 参会被原版 2 参调用拒绝 |
| `sampleColorForAccumulation` 增加 2 参版本 | 增 + 改 | 旧调用有 1 参重载兜底；但旧包覆写的 `oit_sample.glsl` 只定义 1 参，会让原版 `blit_clouds.fsh` 的 2 参调用失败 → 需要迁移 |
| `lang/en_us.json`（8562 → 8564 键，245 个值变化）、`lang/deprecated.json`（removed +3、renamed −2） | 增/改 | 观察项：没有删除 en_us 的键 |
| Java：`ShaderManager` 按扩展名识别着色器、`PostPass` 去掉深度附件、`LevelTargetBundle` 增加 sky/clouds 目标、调试界面重构、模型变换器、纹理上传 API | 内部重构 | 与资源包 JSON 无关；`ShaderManager` 的变化影响 id 解析（见子文档） |

## 3. 子文档索引

| 文档 | 内容 |
|------|------|
| [shaders-and-post-effects.md](shaders-and-post-effects.md) | `screenquad` → `screentriangle`、`fullscreen_triangle`、`sky_occluder`、`blit_clouds`、`clouds.fsh` 的 OIT 移除、`terrain.fsh` 的 `IMPROVED_FOG`、OIT include 的深度参数化、失败方式、迁移规则与测试清单 |
| [java-and-render-refactors.md](java-and-render-refactors.md) | 130 个 Java 文件的分组、`ShaderManager` 的 id 解析、渲染目标与 OIT pass、调试界面重构、模型变换器、纹理上传 API、声音调试，以及为何与资源包格式无关 |

## 4. 迁移实现对比与完善方案

### 4.1 现状核对

| 项 | 当前实现 | 结论 |
|----|----------|------|
| 99.0 迁移分支 | `ModernPackUpgrades` 的 `major == 99 && minor == 0` 分支调用 `Shader99Upgrades.apply` | 已实现 |
| 可达性 | `PackFormatHistory.LAST_CLIENT_TARGET = PackFormat.of(97, 1)`（`PackFormatHistory.java:15`），`route` 在 `:48` 拒绝更大的目标 | 98.0–104.0 不可达（`docs/research/migration-gaps.md:155-164`） |
| `post_effect` 的 `screenquad` 引用 | `Shader99Upgrades.rewritePostEffectVertexShaders`：包内没有 `screenquad.vsh` 时改写为 `screentriangle` | 已实现 |
| `screenquad.vsh` 覆写 | `Shader99Upgrades.removeUnusedScreenquadOverride`：没有后处理引用时删除并告警 | 已实现 |
| OIT include | `Shader99Upgrades` 迁移 1 参定义与调用；92/94/95/96 的既有迁移不受影响 | 已实现 |
| 单元测试 | `core/src/test/java/top/syshub/viarp/convert/modern/ModernFormat99UpgradeTest.java`（10 个用例） | 已实现 |

`docs/research/migration-gaps.md:164` 把 99.0 记为「`screenquad` 是纯改名，但依赖的顶点格式已变，不宜机械改名」。本次取证显示：99.0 的后处理顶点格式仍是空格式，`screenquad.vsh` 与 `screentriangle.vsh` 都只用 `gl_VertexIndex` 生成全屏覆盖，差别在深度约定（`z = 0.0` 或 `-1.0`）与 `texCoord` 推导；引用改名本身是安全的，真正的条件是包内是否自带同 id 的覆写文件（见子文档）。

### 4.2 迁移规则（已实现）

实现位于 `core/src/main/java/top/syshub/viarp/convert/modern/Shader99Upgrades.java`，由 `ModernPackUpgrades` 的 99.0 分支调用。

1. **后处理引用**（所有命名空间）：
   - 包内 `post_effect/*.json` 引用 `minecraft:core/screenquad`，且包内存在 `assets/minecraft/shaders/core/screenquad.vsh` → **保持原样**：`ShaderManager` 在 99.0 按扩展名加载着色器，包内文件的 id 仍然解析，作者的自定义被保留。
   - 引用但包内没有该文件 → 改写为 `minecraft:core/screentriangle`（原版提供）。
2. **无引用的 `screenquad.vsh` 覆写**：包内没有任何后处理引用它时删除，并告警说明原版已改名为 `screentriangle`。
3. **OIT 调用**（所有命名空间的 `.vsh/.fsh/.glsl`）：
   - `addTransmittance(<expr>)` 只有一个参数 → 改写为 `addTransmittance(<expr>, gl_FragCoord.z)`；这与 98.0 的旧实现完全等价（旧函数内部正是用 `gl_FragCoord.z`）。
   - 包内覆写 `include/oit_add_transmittance.glsl` 且仍是 1 参定义 → 增加 `float deviceDepth` 参数，并把函数体里的 `gl_FragCoord.z` 换成 `deviceDepth`。
   - 包内覆写 `include/oit_sample.glsl` 且只有 1 参 `sampleColorForAccumulation` → 把该定义改成 2 参（内部 `gl_FragCoord.z` 换成 `deviceDepth`），再追加 1 参重载 `vec4 sampleColorForAccumulation(vec4 color) { return sampleColorForAccumulation(color, gl_FragCoord.z); }`。
   - 无法识别的写法保留并告警。
4. **`clouds.fsh`、`terrain.fsh` 的覆写**：不迁移，保持原样（仍能编译）。
5. 只在 99.0 节点处理，不预判 100.0 之后的变化（红线 14）。

### 4.3 明确不处理

- 新增的 `blit_clouds`、`sky_occluder`、`fullscreen_triangle`：新内容（红线 12）。
- 语言：没有键被删除。
- Java 内部重构：无资源包 JSON schema 变化。

### 4.4 验证

- `./gradlew test --tests '*ModernFormat99UpgradeTest'`（10 个用例，已通过）
- `./gradlew test checkArchitecture`（core 不得引用 `net/minecraft`；已通过）
- 测试用 98.0 的原版 include 做 fixture：迁移后的 `addTransmittance` 调用与 99.0 原版一致。
