# 着色器 lightmap include 改名与 texCoord2 契约

81.1 → 82.0 唯一会打断旧资源包的变化。结论：include 路径与函数名改名属于 A 类必须迁移；`rendertype_crumbling` 的 `texCoord2` 输入需要按配对情况处理。

## 1. include 改名（逐字证据）

`assets/minecraft/shaders/include/smooth_lighting.glsl`（81.1，整个文件）：

```glsl
#version 330

vec4 minecraft_sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}
```

`assets/minecraft/shaders/include/sample_lightmap.glsl`（82.0）：

```glsl
#version 330

vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}
```

两个文件只有函数名不同，采样数学完全相同。旧文件在 82.0 被删除，不再被任何原版着色器引用。

## 2. 受影响的核对着色器

| 文件 | 81.1 | 82.0 |
| --- | --- | --- |
| `core/block.vsh` | import `smooth_lighting` + `minecraft_sample_lightmap` | import `sample_lightmap` + `sample_lightmap`（数学不变） |
| `core/particle.vsh` | 同上 | 同上 |
| `core/terrain.vsh` | 同上 | 同上 |
| `core/entity.vsh` | 手写 `textureSize` + `texture(Sampler2, vec2(UV2 / 16) / texSize)` | import + `sample_lightmap(Sampler2, UV2)` |
| `core/item.vsh` | 同上 | 同上 |
| `core/rendertype_leash.vsh` | 同上 | 同上 |
| `core/rendertype_text.vsh` | 同上 | 同上 |
| `core/rendertype_text_background.vsh` | 同上 | 同上 |
| `core/rendertype_text_intensity.vsh` | 同上 | 同上 |
| `core/rendertype_translucent_moving_block.vsh` | 同上 | 同上 |
| `core/rendertype_crumbling.vsh` | `out vec2 texCoord2;` + `texCoord2 = UV2;` | 删除 |
| `core/rendertype_crumbling.fsh` | `in vec2 texCoord2;`（正文未使用） | 删除 |

## 3. 采样数学差异

光图表是 16×16，`UV2` 是 0–240 的 16 的倍数。

- 旧写法（entity/item/leash/text/text_background/text_intensity/translucent_moving_block）：`texture(Sampler2, vec2(UV2 / 16) / texSize)` = `UV2 / 256`，正好落在纹素边界。
- 新写法：`clamp(UV2 / 256 + 0.5 / 16, 0.5 / 16, 15.5 / 16)`，偏移半个纹素并钳制，落在纹素中心。

这是采样精度修正，不是契约变化：旧包抄走的 `textureSize` 写法在 82.0 仍然合法编译，只是保持旧采样。

## 4. `texCoord2` 契约

82.0 的 `rendertype_crumbling.vsh` 不再输出 `texCoord2`，`fsh` 也不再声明它。逐字对照 81.1 的片元正文可以确认 `texCoord2` 只被声明、从未被使用。

- 包只覆写 `.fsh`（从 81.1 抄来，带 `in vec2 texCoord2;`）而没有配对的 `.vsh`：片元输入没有顶点输出。
- 包同时覆写 `.vsh`（带 `out vec2 texCoord2`）：两者自洽，不需要迁移。

注：GLSL 规范要求活动片元输入有对应的顶点输出；若驱动容忍，`texCoord2` 的值也是未定义的。稳妥做法是按「无配对输出时删除未使用的声明」处理。

## 5. 失败模式（26.4 源码）

- `src/com/mojang/blaze3d/pipeline/GlslCompiler.java:45`：缺失的 include 生成 `createError("not found")`；`:54` 从 `ShaderSource.getInclude` 取值。
- include 解析失败会让 shaderc 编译失败，核心程序因此编译失败。
- `src/net/minecraft/client/renderer/ShaderManager.java:97-99`：required pipeline = `RenderPipelines.staticPipelinesToPrecompile()` + `dynamicPipelinesToPrecompile()`，即所有核心程序。
- 同文件 `:216-219`：任一 required pipeline 失败即 `throw new RuntimeException("Failed to load required shader programs: ...")`。

所以旧包覆写的 `block.vsh`/`particle.vsh`/`terrain.vsh` 只要还写着旧 import，82.0 的资源重载就会整体失败。

## 6. 迁移判定

| 情形 | 判定 | 处置 |
| --- | --- | --- |
| 任意命名空间的 `shaders/**/*.{vsh,fsh,glsl}` 含 `#moj_import <minecraft:smooth_lighting.glsl>`（或引号写法） | 改 | 改为 `<minecraft:sample_lightmap.glsl>` |
| 同一文件含整词 `minecraft_sample_lightmap` | 改 | 改为 `sample_lightmap`（按词边界，避免误伤 `mysample_lightmap` 之类） |
| 包自带 `include/smooth_lighting.glsl`，且同目录没有 `sample_lightmap.glsl` | 挪 | 改名（内容已按上两行改名，保留作者额外函数） |
| 包自带两者 | 删 | 旧文件已无消费者，删除（红线 13「挪」：目标处已有文件即作者已适配） |
| `core/rendertype_crumbling.fsh` 声明 `in vec2 texCoord2;` 且包没有含 `out vec2 texCoord2` 的配对 `.vsh`，正文也不使用 | 改 | 删除声明 |
| 同上但正文使用 `texCoord2` | 告警 | 无法安全改写，保留并说明 |
| 包自带配对 `.vsh`（`out vec2 texCoord2`） | 不动 | 两者自洽 |

命名空间纪律：改写的是对 `minecraft:` include 的引用，与文件自身命名空间无关，所以自定义命名空间下的着色器文件也要改；包自有的 `<mypack:...>` include 与同名文件不动。

## 7. 不迁移项

| 项 | 原因 |
| --- | --- |
| 光照采样数学 | 旧写法仍可编译，只是采样偏移不同（B 类） |
| `textures/block/cactus_*.png.mcmeta` | 原版给自己的纹理新增元数据（红线 13「增」） |
| `particles/pause_mob_growth.json`、`reset_mob_growth.json` | 新粒子（红线 12 不补齐） |
| 实体贴图美术变化 | B 类，无法从旧图推导新图 |

## 8. 落地记录

- `Shader82Upgrades.apply(workspace)`，由 `ModernPackUpgrades` 的 `case 82.0` 调用（80.0 分支之后）。
- `rewriteReferences`：`workspace.files()` 中所有 `assets/*/shaders/**` 的 `.vsh`/`.fsh`/`.glsl`；只对含旧 include id 或旧函数名的文件 `readText`/`writeText`。
  - 命名空间判据是 `folded.startsWith("assets/") && folded.contains("/shaders/")`，不是 `assets/minecraft/shaders/`：首版用了后者，自定义命名空间的用例失败，已修正。
  - 函数名用词边界正则替换，`mysample_lightmap`、`minecraft_sample_lightmap_extra` 不受影响。
- `migratePackInclude`：目标不存在 → `moveFiles`；目标已存在 → `deleteFile` + 告警。
- `stripUnmatchedTexCoord2`：有配对 `out vec2 texCoord2` 的 `.vsh` 时跳过；正文使用 `texCoord2` 时告警；否则删除声明行。
- 单测 [ModernFormat82UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat82UpgradeTest.java) 11 用例：两种 import 写法、词边界、自带 include 改名、共存删旧、`texCoord2` 删除/保留/告警、自定义命名空间改写、作者自有 include 不动、无覆写保持安静。
