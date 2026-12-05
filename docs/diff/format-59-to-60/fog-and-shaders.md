# 雾：Fog Uniform 块与 `include/fog.glsl` 重写

## 1 Java 侧变化（补丁可核实）

- `net/minecraft/client/renderer/FogRenderer.java` 整个删除（补丁 :1585-1587），替换为 `renderer/fog/FogRenderer.java`、`fog/FogData.java`、`fog/environment/*`（AirBased、Atmospheric、Blindness、Darkness、DimensionOrBoss、Lava、MobEffect、PowderedSnow、Water 与 `FogEnvironment` 接口）以及 `package-info.java`。
- Fog UBO 布局变化：
  - 旧：`FogColor`（vec4）+ `FogShape`（int）+ 4 个 float（start、end、skyEnd、cloudEnd）。
  - 新：`FogColor`（vec4）+ 6 个 float，对应 `FogData` 的 `environmentalStart`、`renderDistanceStart`、`environmentalEnd`、`renderDistanceEnd`、`skyEnd`、`cloudEnd`（:1629、:1644-1648）。
- 渲染距离雾在环境雾之后固定写入：`renderDistanceStart = h - j`、`renderDistanceEnd = h`，其中 `h = 渲染距离×16`、`j = clamp(h/10, 4, 64)`。
- 雾的颜色/起止值由各环境类分别计算；这只是把旧逻辑拆开，不改变任何资源文件。

## 2 GLSL 侧（03.md:652-674，待 JAR 复核）

- Uniform 块：`FogStart` → `FogRenderDistanceStart`、`FogEnd` → `FogRenderDistanceEnd`，新增 `FogEnvironmentalStart`、`FogEnvironmentalEnd`，移除 `FogShape`。
- `include/fog.glsl` 全量重写：`linear_fog`、`linear_fog_fade`、`fog_distance` 消失；新增 `apply_fog`、`total_fog_value`、`linear_fog_value`、`fog_spherical_distance`、`fog_cylindrical_distance`。

注意：这份清单来自 `03.md` 的 JAR 资产清单汇总，不是源码；精确签名要在拿到 25w18a/25w19a 双端 JAR 后确认。

## 3 对资源包的含义

| 包内容 | 60 的行为 | 需要迁移 |
| --- | --- | --- |
| 没有 shaders | 无影响 | 否 |
| 覆写 `shaders/include/fog.glsl`，仍是旧契约 | 所有 import 它的阶段文件编译失败（新阶段调用新函数，文件里没有） | 是：删除覆写回退原版，或改写成新契约 |
| 覆写 `include/fog.glsl` 且已含新契约 | 正常 | 否 |
| 覆写 core 阶段文件并调用旧 fog API / 自声明旧 uniform | 编译失败 | 是：改或删 |
| 程序 JSON（`shaders/core|post/*.json`） | 52 起已被删除 | 否 |

## 4 当前实现：未处理

`case 60` 只做全景图与状态效果图集，没有任何雾/着色器处置。`docs/research/migration-gaps.md` 的格式 60 行已记录「缺」，并指出 `fog.glsl` 与依赖它的 35 个 core 阶段文件的覆写无任何处置：25w18a 时它们靠 `#moj_import` 取符号、零自声明，include 换 API 后覆写任一即编译失败。

## 5 既有先例与约束

- 52 起 `PostEffectUpgrades.removeDeadPrograms` 只删除 `shaders/core|post/*.json`；`.vsh/.fsh/.glsl` 源码仍会被读取（26.3 客户端仍有 `include/fog.glsl` 被 core 阶段 import，见 `docs/research/user-shader-recheck.md:46`）。
- 格式 57 的缺口：`include/{fog,light,projection}.glsl` 改为 `layout(std140) uniform` 块，core 阶段不再自声明 `ModelViewMat`/`ProjMat`/`ColorModulator`。60 的 Fog 块改名与它是叠加关系。
- `Shader25Upgrades`：删除缺 2 参数 `fog_distance` 的 `include/fog.glsl`、删除会阻断加载的活跃 `.vsh/.fsh` 并级联清理失效 `.json`。
- `Shader51Upgrades`：精确改写 post 顶点着色器。
- `LegacyItemShaderUpgrade`（:88-93 附近）已有 GLSL 词法分析器，`RESERVED` 里已含 `FogEnvironmentalStart`、`FogEnvironmentalEnd`、`FogRenderDistanceStart`、`FogRenderDistanceEnd`、`FogSkyEnd`、`FogCloudsEnd`、`fog_spherical_distance`、`fog_cylindrical_distance`、`apply_fog`、`linear_fog_value`。

## 6 完善方案

**P0 证据前置**：取 25w18a 与 25w19a 客户端 JAR 的 `shaders/include/fog.glsl` 与全部 import 它的阶段文件（缺口表记 35 个），确认新 API 的精确签名与旧调用点。没有这份证据只能判断「会坏」，不能判断「怎么改」。

**P1 规则草案**（新增 `Shader60Upgrades`，与 57 的 uniform 块缺口联合设计）：

1. `shaders/include/fog.glsl`：定义了旧 API 且不含新 API → 删除覆写（回退原版新实现）并告警；已含新 API → 保留；新旧混合 → 告警保留。
2. core 阶段文件：词法扫描对旧符号（`FogShape`、`FogStart`、`FogEnd`、`linear_fog`、`linear_fog_fade`、`fog_distance`）的引用。只引用旧符号、没有自定义函数/常量的纯旧原版拷贝 → 删除并告警；含自定义逻辑 → 告警保留，交由作者处理。
3. 不逐行改写雾数学：新旧算法的等价性无法从符号名证明。
4. 与格式 57 一起做：同一批阶段文件可能同时踩「自声明 uniform」与「旧 Fog 块成员」两个坑，两个节点各自删除会互相踩踏，应统一到同一套文件分类里。

**P2 测试**：最小 workspace（旧 `fog.glsl` + 一个 import 它的 `.vsh`）断言删除/保留/告警三类结果。

