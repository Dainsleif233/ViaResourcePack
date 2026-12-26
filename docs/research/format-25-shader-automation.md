# 资源包格式 24 → 25：哪些着色器可以自动迁移？

**可以做白名单迁移，不宜通扫 GLSL。** 优先迁移只覆盖原版云片元阶段、且改动仍在原版接口内的旧包；它能恢复原本会被新版静默忽略的覆写。只删核心 JSON 的 `attributes` 虽然安全，却不会修复旧包。依赖旧坐标、光照或自定义阶段接口的程序，要按已知入口成组迁移，不能只改变量名。

## 证据边界

[Mojang 24w05a 公告](https://www.minecraft.net/en-us/article/minecraft-snapshot-24w05a)明确标为资源包格式 25。按[官方版本清单](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json)所指版本描述中的 SHA-1 与大小核验 [24w04a 客户端](https://piston-data.mojang.com/v1/objects/e4dfef131b1d43bde9386105503bdbd3d000341f/client.jar) 和 [24w05a 客户端](https://piston-data.mojang.com/v1/objects/314fbbdb6a7872889d7b8cc673bd43c2d64604b1/client.jar)，内置 `version.json` 的资源格式分别为 24 和 25。下文只将这对相邻快照的 Java 与资产差异归到本步，不把 [1.20.3 → 1.20.5 的跨度比较](../diff/format-24-to-25/shaders-and-render-pipeline.md)归为一次快照。

## 哪些能做，哪些要连同引擎契约一起做

| 变化 | 自动化边界 |
| --- | --- |
| 核心程序 JSON 的 `attributes` | [`ShaderInstance`](../../refer/diff/24-25.patch#L2692-L2756)不再读取该数组，改为始终按引擎的 `VertexFormat` 绑定。可精确删已知 core JSON 的此字段，但保留它也不会导致新版原版读取失败；删除不能修复顶点属性不匹配。不要波及仍单独解析 `attributes` 的 `shaders/program` 后处理 `EffectInstance`。 |
| 程序入口与命名空间 | 九个旧资产移除：`core/{position_color_normal,position_tex_lightmap_color,position_tex_color_normal}.{json,vsh,fsh}`；只新增 `core/rendertype_clouds.{json,vsh,fsh}`。[注册变更](../../refer/diff/24-25.patch#L1763-L1793)与[云深度/颜色两路绘制](../../refer/diff/24-25.patch#L2400-L2445)证实只有 `position_tex_color_normal` 有原版云接替入口。另两个旧入口没有原版接替，不编造映射。原版按固定 ID 经 `ShaderInstance` 取 `shaders/core/<id>.json`，再按 JSON 的阶段 ID 取 `.vsh/.fsh`；无命名空间的这些 ID 归 `minecraft`，不是遍历 `assets/*/shaders/`。自定义阶段/包含文件以能否沿实际引用到达为准，其他命名空间及模组加载器不套用原版白名单。 |
| 云程序结构 | [旧 JSON](https://raw.githubusercontent.com/misode/mcmeta/24w04a-assets/assets/minecraft/shaders/core/position_tex_color_normal.json)与[新 JSON](https://raw.githubusercontent.com/misode/mcmeta/24w05a-assets/assets/minecraft/shaders/core/rendertype_clouds.json)只差 `attributes` 及 `vertex`/`fragment` 的 ID（包括 `blend`、`samplers`、`uniforms` 在内的其余内容等义）。这里和下文的 mcmeta 链接是便于逐行阅读的镜像。两端云程序仍用 GLSL 150 与 `#moj_import`，不涉及归档方案里的导入方言改写。已知同名阶段引用可结构化改写，但仅改文件名/JSON 仍会遗留旧 VSH 语义与阶段接口。 |
| `IViewRotMat`、雾、光照、varying | 引擎[去掉反向视图旋转 uniform](../../refer/diff/24-25.patch#L2787-L2793)，[调整相机旋转、世界 ModelView 栈及光照调用](../../refer/diff/24-25.patch#L2119-L2138)。[旧 fog](https://raw.githubusercontent.com/misode/mcmeta/24w04a-assets/assets/minecraft/shaders/include/fog.glsl)在 helper 内用矩阵变换位置（柱形雾分别变换水平/竖直向量）；[新 fog](https://raw.githubusercontent.com/misode/mcmeta/24w05a-assets/assets/minecraft/shaders/include/fog.glsl)直接对输入计算 `length(pos)` 或 `max(length(pos.xz), abs(pos.y))`。不能机械删第一个参数，也不能把新的 `Position` 一律乘 `ModelViewMat`：[云 VSH](https://raw.githubusercontent.com/misode/mcmeta/24w05a-assets/assets/minecraft/shaders/core/rendertype_clouds.vsh)以 `pos = ModelViewMat * vec4(Position, 1.0)` 共供投影与雾，[entity solid](https://raw.githubusercontent.com/misode/mcmeta/24w05a-assets/assets/minecraft/shaders/core/rendertype_entity_solid.vsh)改为 `fog_distance(Position, FogShape)`（实体位置现在已是相机相对世界空间），[区块 solid](https://raw.githubusercontent.com/misode/mcmeta/24w05a-assets/assets/minecraft/shaders/core/rendertype_solid.vsh)使用 `Position + ChunkOffset`。世界光向不再预乘视图，原版 [light include](https://raw.githubusercontent.com/misode/mcmeta/24w05a-assets/assets/minecraft/shaders/include/light.glsl)删除对两路光向的归一化；这不等于任意自定义光向/法线算法都可删除归一化。升级自定义 VSH 时应联查 JSON uniform、顶点输入/投影、所有 fog 和光照实参空间、include 实现与 FSH varying；用不到的 varying 才可移除，跨阶段接口须匹配。 |

命名空间和后处理读取另与本地 Minecraft 参考树 `361215e4527d5908a1f497b8f9ed5701430f6562` 的 `ShaderInstance.java:112–155,185–205`、`ResourceLocation.java:56,74–75,102–111`、`EffectInstance.java:73–75,97–117,130–139` 交叉核对；该快照身份以上述发行 JAR 为准。

## 已落地的三类处理规则

实现集中在 [`Shader25Upgrades`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java)（由 [`IntermediatePackUpgrades` `case 25`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L79-L82) 调用，`case 25` 只按格式 `24 → 25` 语义处理当前工作区，不跨节点窥探或替代后续版本步骤）：

1. **自动适配可机械迁移的片元着色器**：
   - **独立原版旧云片元（`position_tex_color_normal.fsh` → `rendertype_clouds.fsh`）**：[`handleCloudFragment`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L412-L461) 读取有效源视图 `assets/minecraft/shaders/core/position_tex_color_normal.fsh`。在仅含 `#version 150`、可选 `#moj_import <fog.glsl>`、原版云接口集合（`texCoord0`/`vertexDistance`/`vertexColor`/`normal` 与标准云 uniform）且不读取 `normal`、不含宏或被拦截符号的前提下，去掉未使用的 `in vec4 normal;` 声明并保留作者主体、注释与换行，写入 `assets/minecraft/shaders/core/rendertype_clouds.fsh`。旧 `position_tex_color_normal` 阶段不论迁移成功与否都由 `deleteRetiredVanillaStages` 删除——25 的原版云只经 `rendertype_clouds` 入口绘制，旧阶段已无消费者，留着只是影子覆写。若旧/新云配套文件或 `include/fog.glsl` 已占用、包内另行引用了 `rendertype_clouds.fsh`、或根元数据含 `filter`，则不产出新文件、删除旧阶段并告警。
   - **20 个去除了 `normal` 输出的活跃原版核心片元**：[`handleActiveCoreFragments`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L283-L389) 检查 [`FSH_DROP_NORMAL_STEMS`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L83-L91) 所列 20 套核心 `.fsh`（实体系列、`solid`/`cutout*`/`translucent*`/`crumbling`/`tripwire`）。若包内未用 `filter`、未保留自定义配对 `.vsh`、未引入自定义或包内覆写 include、不含宏指令且仅出现孤立的 `in vec4 normal;` 声明，则精准剥离该行声明；若源码本已不含 `normal`，直接视作兼容保留，不发误报。
2. **删除（并告警）会导致格式 25 资源包加载失败的阻断覆写**：
   - 核验 `1.20.5` `GameRenderer.reloadShaders`、`Program.compileShaderInternal` 与 `ShaderInstance` 字节码可见：着色器编译失败（`GL_COMPILE_STATUS == 0`）或缺失已引用阶段会抛异常中止全包重载，而 `ProgramManager.linkShader` 在链接失败（`GL_LINK_STATUS == 0`）时仅记录 `LOGGER.warn`，不会中止格式 `25` 加载。
   - [`handleFogInclude`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L157-L170)：包内 `assets/minecraft/shaders/include/fog.glsl` 无法安全读取、含未闭合块注释/空字节，或缺少 2 参数签名 `fog_distance(vec3, int)` 时删除并告警，交由原版 `fog.glsl` 接管。
   - [`validateActiveProgramJsonsAgainstRetiredStages`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L204-L222)：在 59 项活跃核心程序（[`ACTIVE_CORE_PROGRAMS`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L48-L66)）中，若 `core/<active>.json` 引用已在格式 25 移除的原版阶段（`position_color_normal`/`position_tex_color_normal`/`position_tex_lightmap_color`）且包内未自带该阶段源码，删除失效 `.json` 覆写并告警。
   - [`handleActiveVertexShaders`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L233-L256) 与 [`handleActiveCoreFragments`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L291-L304)：检查所有活跃核心 `.vsh`/`.fsh`（含其本地 `#moj_import`）；若源码不可读、语法损坏（未闭合块注释/空字节）或调用 3 参数 `fog_distance(...)` 且未自带/导入 3 参数定义，则删除该着色器并告警，同时级联删除指向被删自定义阶段的活跃核心 `.json`（注意 `include/fog.glsl` 若已具备合法 2 参数实现则保留）。
3. **无法自动适配时删除或保留，一律附警告**：
   - [`deleteRetiredVanillaStages`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L486-L507)：`position_color_normal`、`position_tex_color_normal`、`position_tex_lightmap_color` 三套退役程序在格式 `25` 已无任何原版入口（云改走 `rendertype_clouds`，另两套没有接替者），其 `.json`/`.vsh`/`.fsh` 存在即删除并告警。
   - 片元侧：实际读取 `normal`、含宏、受 `filter` 阻断，或因原配 `.vsh` 被删而带非原版输入的活跃核心 `.fsh`，同样删除并告警，让原版片元接管。
   - [`warnRetainedShaders`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L518-L542)：仍有原版消费者、只是语义约定变了的文件保留并警告——`include/light.glsl`（光照方向不再预乘视图矩阵、`minecraft_mix_light` 不再归一化），以及仍留存的 39 套原版已改 `.vsh` 或含 `IViewRotMat`/`minecraft_mix_light`/`fog_distance`/`normal` 的活跃自定义 `.vsh`（坐标空间与雾参数契约都变了，机械改写会算错）。
   - **隔离范围**：非 `minecraft` 命名空间着色器及 `shaders/program/` 后处理着色器不做改写，也不发格式 25 误报。[升级调度](../../core/src/main/java/top/syshub/viarp/convert/ResourcePackUpgrader.java#L38-L59)在运行节点前已投影源 overlay；整个客户端多包栈的可见资源不在单包转换器的观测范围内。

## 格式 25 原版云对照背景

- 对照 [Mojang 官方清单](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json)及版本描述 SHA-1，格式 `24` 与格式 `25` 的云核心着色器均采用 `POSITION_TEX_COLOR_NORMAL`，片元只差未用的 `in vec4 normal;` 声明。`ViaResourcePack` 遵循逐节点迁移架构：`case 25` 只负责将 `24` 的可迁移云片元按格式 `25` 语义升级至 `rendertype_clouds.fsh`，后续格式的云再变更由对应后续版本节点自行处理。

## 验证与限制

[整包回归](../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat25UpgradeTest.java)（19 项单测）覆盖云片元迁移（含 tint/alpha、源 overlay、CRLF 与跨后续节点升级）、20 套核心 `.fsh` 的 `normal` 剥离、不兼容 `fog.glsl` 与 `.vsh`（含 `rendertype_entity_glint.vsh` 与本地 `#moj_import` 传递调用 3 参数 `fog_distance`）及级联 `.json` 删除、三套退役阶段 `.json`/`.vsh`/`.fsh` 的删除、读 `normal` 及自定义输入片元的删除告警、`light.glsl`/受影响 `.vsh` 的保留告警、冲突拒绝与命名空间隔离。运行期整包栈叠加与游戏内 GLSL 渲染等价仍需结合客户端实测验证。

[归档版 LegacyItemShaderUpgrade](archive-legacy-item-shader-upgrade.md#L85-L159)是另一组受限 ABI（`88.0 ≤ source < 93.0` 的原版 `item.vsh` → `97.1`）。可借鉴词法白名单、局部编辑和拒绝测试，不复用其路径或 GLSL 规则。
