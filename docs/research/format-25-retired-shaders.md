# 格式 24 → 25：两个退役核心着色器能否自动清理？

**对 24w05a 的原版有效资源栈，可以有条件地清理精确白名单；不能仅按文件名对任意资源包删除。** 先前说「未使用」应区分「未被绘制选用」和「从未加载」：`position_tex_lightmap_color` 在 24w04a 会被加载，`position_color_normal` 则没有找到原版 Java 加载入口。两者在 24w05a 都没有原版接替入口，不应改名或迁移为其他程序。

## 双端查证

| 原版入口 | 24w04a（资源格式 24） | 24w05a（资源格式 25） |
| --- | --- | --- |
| `core/position_tex_lightmap_color` | `GameRenderer.reloadShaders` 注册并构造 `ShaderInstance`（`fvm.b(Lase;)V`，字节码偏移 334 加载 ID），读取自身 JSON，并按其 `vertex`、`fragment` 加载同名阶段。注册回调写入 `fvm.Y:Lfwh;`，`getPositionTexLightmapColorShader`（`fvm.y()Lfwh;`）读取该字段；全客户端没有对这个 getter 的方法引用或方法句柄，也没有其他字段引用。即有重载消费者、未见绘制消费者。 | 三个文件、注册、字段、getter 均移除；无保留的原版 Java/JSON/GLSL 引用。 |
| `core/position_color_normal` | 三个资产存在，只有自己的 JSON 引用同名顶点/片元阶段；无程序 ID 字符串、注册或同名 getter，资产存在不代表会加载。 | 三个文件移除；无保留的原版 Java/JSON/GLSL 引用。 |

**不要误伤仍存在的程序。** 两端的 `rendertype_lines` 都加载自身的阶段；`RenderType.LINES` 和 `LINE_STRIP` 共用它（另有 `GLX` 直接选用）。它用到仍存在的 `DefaultVertexFormat.POSITION_COLOR_NORMAL`，但该顶点格式不是 `position_color_normal` 程序。`position_color_tex_lightmap` 也仍独立注册、拥有自己的阶段和 `POSITION_COLOR_TEX_LIGHTMAP` 格式；不能与词序不同的 `position_tex_lightmap_color` 混同。独立对照：旧 `position_tex_color_normal` 的 getter 确有 `LevelRenderer` 云绘制方法引用；新版改由 `RenderStateShard` 引用 `getRendertypeCloudsShader`。这才是有明确接替入口的退役程序，不在本清理白名单内。

## 自动清理的边界

- 仅在跨入 25 的迁移节点上考虑，且只操作转换工作副本中九条精确路径：`assets/minecraft/shaders/core/{position_tex_lightmap_color,position_color_normal,position_tex_color_normal}.{json,vsh,fsh}`（[`deleteRetiredVanillaStages`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L486-L507)）。不要按名称词序、通配前缀、顶点格式、其他命名空间或 `shaders/program` 同名文件推断，也不改原包、不合成替代品。本次证据仅到 24w05a，不覆盖之后的目标版本。`position_tex_color_normal` 的云绘制在 25 改走 `rendertype_clouds`，同样无消费者。
- 以目标实际可见资源依赖为准：应用 overlay、包优先级与过滤后，检查保留核心 program JSON 的 `vertex`/`fragment`、阶段递归 `#moj_import`（含相对导入）、以及任何已知的额外加载入口。只有待删 JSON 指向同组阶段的内部边不应阻止成组删除；任何外部入边都保留其依赖。原版后处理按 `shaders/program/` 解析，不能仅凭同名就当作对 `core/` 的边。指向退役阶段的活跃核心 `.json` 由 [`validateActiveProgramJsonsAgainstRetiredStages`](../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L204-L222) 一并删除，级联的活跃 `.vsh`/`.fsh` 同样删除并告警。
- 只看单包无法排除另一叠加包中的核心 JSON/导入、更高优先级的资源、更改加载方式的模组，或解析/可见性不完整。这是转换器不提供「猜测性改名」的原因，不是保留死文件的理由：这三套程序在 25 的原版管线里已无任何入口，留在工作副本里既不会被加载，也不会恢复画面，只会让作者误以为自己仍在生效，因此统一删除并逐条警告。仍可能被其他叠加包引用的场景不在单包转换器的可观测范围，由作者按警告自行处理。参见[现有格式 25 迁移验证](format-25-shader-automation.md#已落地的最小规则)的观测范围。

## 证据与复核

从 [Mojang 版本清单](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json)核验版本描述，再对 [24w04a client.jar](https://piston-data.mojang.com/v1/objects/e4dfef131b1d43bde9386105503bdbd3d000341f/client.jar) / [client mappings](https://piston-data.mojang.com/v1/objects/67f7efb761682806f27d5504ab4185ecbda705ff/client.txt) 与 [24w05a client.jar](https://piston-data.mojang.com/v1/objects/314fbbdb6a7872889d7b8cc673bd43c2d64604b1/client.jar) / [client mappings](https://piston-data.mojang.com/v1/objects/f73510891fb691fe15918eeb2917594b787d9677/client.txt) 核对大小、SHA-1（下载时可用 Mojang 的 `launcher.mojang.com` 同路径）。`python -B -` 内存检查：`hashlib.sha1`、`ZipFile.testzip()`、内置 `version.json`；逐个检查 **7,903 → 7,954** 个 class 的字符串和常量池字段/方法/方法句柄（按映射匹配 owner/name/descriptor，不跨版本复用混淆名），再读命中字节码。两端 `ShaderInstance` 构造引用均仅见于 `GameRenderer`；按名查表的 `GameRenderer.getShader(String)` 都没有客户端方法引用，不是按目录自动注册程序。

遍历全部 shader 资产（**276 → 270**）；`json.loads` 解析所有 shader JSON（**115 → 113**：core 61 → 59、program 28 → 28、post 26 → 26），查 `vertex`/`fragment` 和两端各 76 条后处理 `passes[].name`。共享 JSON 的阶段 ID 均未改变，只有退役程序自己的旧 JSON 提及这两个 ID；另查所有 shader 资产原文以覆盖导入文本。路径差集为三组旧三件套移除、仅云三件套新增，没有其他 shader 文件增删。另以 `git -C D:/Code/jsucraft/MC grep -n -E 'getPositionTexLightmapColorShader|positionTexLightmapColorShader|position_tex_lightmap_color|position_color_normal|POSITION_COLOR_NORMAL|position_color_tex_lightmap' <rev> -- client` 复核本地参考树 `71aae6f39c28dbd08813153e510167426f65bb44` / `361215e4527d5908a1f497b8f9ed5701430f6562`；快照身份以官方 JAR 为准。结论是原版静态证据，不是游戏运行或模组包栈实测。
