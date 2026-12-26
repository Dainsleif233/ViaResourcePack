# 7 个 core 着色器定义追加雾 uniform（Format 37 → 38）

本边界**唯一改变旧包既有文件定义**的变化：`assets/minecraft/shaders/core/` 下 7 个 JSON 的 `uniforms` 数组追加 `FogColor` / `FogShape`。证据来自 `24w36a` / `24w37a` 两个官方 JAR 的逐文件比对、`javap` 字节码与 `include/fog.glsl` 的逐字节比较。

## 1. 变更清单

| 文件 | 24w36a 的 `Fog*` uniforms | 24w37a 的 `Fog*` uniforms | 追加 |
| :--- | :--- | :--- | :--- |
| `rendertype_armor_entity_glint` | `FogStart, FogEnd, FogShape` | `FogStart, FogEnd, FogColor, FogShape` | `FogColor` |
| `rendertype_beacon_beam` | `FogStart, FogEnd, FogColor` | `FogStart, FogEnd, FogShape, FogColor` | `FogShape` |
| `rendertype_breeze_wind` | `FogStart, FogEnd, FogShape` | `FogStart, FogEnd, FogColor, FogShape` | `FogColor` |
| `rendertype_energy_swirl` | `FogStart, FogEnd, FogShape` | `FogStart, FogEnd, FogColor, FogShape` | `FogColor` |
| `rendertype_entity_translucent_emissive` | `FogStart, FogEnd` | `FogStart, FogEnd, FogColor, FogShape` | `FogColor`、`FogShape` |
| `rendertype_eyes` | `FogStart, FogEnd, FogShape` | `FogStart, FogEnd, FogColor, FogShape` | `FogColor` |
| `rendertype_lightning` | `FogStart, FogEnd, FogShape` | `FogStart, FogEnd, FogColor, FogShape` | `FogColor` |

追加条目的原版取值：

- `{ "name": "FogColor", "type": "float", "count": 4, "values": [ 0.0, 0.0, 0.0, 0.0 ] }`
- `{ "name": "FogShape", "type": "int", "count": 1, "values": [ 0 ] }`

`shaders/core` 的 JSON 总数 55 → 55，没有文件增删。

## 2. 哪些 stage 真正读这些 uniform

| 程序 | vertex | fragment | 谁读 `FogColor` | 谁读 `FogShape` |
| :--- | :--- | :--- | :--- | :--- |
| `rendertype_armor_entity_glint` | `minecraft:core/glint` | `minecraft:core/glint` | 无（`glint.fsh` 只用 `linear_fog_fade`） | `glint.vsh`（36a 已有） |
| `rendertype_beacon_beam` | 自身 `.vsh` | 自身 `.fsh` | `rendertype_beacon_beam.fsh` | 无（自身 `.vsh` 不读；追加的 `FogShape` 是惰性声明） |
| `rendertype_breeze_wind` | `minecraft:core/entity` | `minecraft:core/entity` | `entity.fsh` | `entity.vsh`（36a 已有） |
| `rendertype_energy_swirl` | `minecraft:core/entity` | `minecraft:core/entity` | `entity.fsh` | `entity.vsh`（36a 已有） |
| `rendertype_entity_translucent_emissive` | `minecraft:core/entity` | `minecraft:core/entity` | `entity.fsh` | `entity.vsh`（**36a 缺失，是真正的修复**） |
| `rendertype_eyes` | `minecraft:core/entity` | `minecraft:core/entity` | `entity.fsh` | `entity.vsh`（36a 已有） |
| `rendertype_lightning` | 自身 `.vsh` | 自身 `.fsh` | 无（`.fsh` 只用 `linear_fog_fade`） | `rendertype_lightning.vsh`（36a 已有） |

要点：`core/entity.vsh` 里是 `vertexDistance = fog_distance(Position, FogShape);`，`core/entity.fsh` 里是 `fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);`。所以「是否真的影响画面」取决于程序引用的 stage，而不是文件名。

## 3. 缺失声明时的运行时行为

- `ShaderInstance` 的字段：`i = FogStart`、`j = FogEnd`、`k = FogColor`、`l = FogShape`（37a 的 `ghq.class`，36a 对应 `ghf.class`）。
- `setDefaultUniforms` 对 `FogColor` / `FogShape` 取值前有 `ifnull` 空检查，对 `FogStart` / `FogEnd` 没有。JSON 未声明 ⇒ `getUniform` 返回 `null` ⇒ 跳过上传 ⇒ **GLSL uniform 保持初始值 0**。
- `linear_fog` 的混合系数是 `fogValue * fogColor.a`，`FogColor` 全 0 ⇒ 系数恒 0 ⇒ 完全无雾。
- `fog_distance(pos, shape)`：`shape == 0` 用 `length(pos)`（球面），否则用 `max(length(pos.xz), abs(pos.y))`（柱面）。缺声明 ⇒ 恒为球面。
- 不崩溃：uniform 的上传只依赖 GLSL 里是否声明，而 stage 是同一份；缺失的只是 JSON 侧的声明与上传。

## 4. `include/fog.glsl` 两版相同

`24w36a` 与 `24w37a` 的 `assets/minecraft/shaders/include/fog.glsl` **逐字节相同**，三个函数一字未改：

```glsl
vec4 linear_fog(vec4 inColor, float vertexDistance, float fogStart, float fogEnd, vec4 fogColor)
float linear_fog_fade(float vertexDistance, float fogStart, float fogEnd)
float fog_distance(vec3 pos, int shape)
```

因此变化完全在 JSON 的 uniform 声明，不在 GLSL 语义。

## 5. 迁移判定与设计

**判定：需要迁移（红线 13 的「改」）。**

- 分类：B 类（`assets/minecraft/` 下的原版定义）。只处理这 7 个精确文件名，自定义命名空间的 `shaders/` 不读不改。
- 做法：若 JSON 的 `uniforms` 数组里已有同名条目，保留作者的值；缺失时追加原版默认条目。不新建文件，不改写 `vertex` / `fragment` / `samplers` / `defines`。
- 边界情况：文件不存在 → 跳过；JSON 解析失败 → 沿用现有 `readObject` 的告警并保留原文；`uniforms` 缺失或不是数组 → 告警并保留（这种 JSON 本来也无法被 `ShaderInstance` 正常消费）。
- 为什么是「改」而不是「增」：这是旧包**已经存在**的文件在新版本中的定义内容变化，不是新版本新增的资源。
- 项目实现：`IntermediatePackUpgrades` 的 `case 38` → `Shader38Upgrades`（只匹配这 7 个路径；缺则追加、有则保留；写回时告警）。

## 6. 验证（已实现）

- 单测：[IntermediateFormat38UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat38UpgradeTest.java) 的 7 个用例：缺声明时追加且原有条目顺序与值不变；作者已有的 `FogColor` 自定义值不被覆盖；自定义命名空间同名文件不动；坏 JSON 保留并告警；`uniforms` 缺失或非数组时告警。
- 端到端：把 24w36a 的原版 7 个 JSON 放进测试包升级到 38，与 24w37a JAR 的同名文件逐字段比对。

