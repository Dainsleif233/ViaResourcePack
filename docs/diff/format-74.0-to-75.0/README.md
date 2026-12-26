# 74.0 → 75.0：25w46a → 1.21.11-pre1

**结论先行**：`assets/` 无删除，只有 2 个新增与 23 个变更，且全部是美术更新、新增可选字段或调参；唯一会破坏旧资源包的是 `shaders/include/globals.glsl` 在块尾追加 `int UseRgss;` 后，新的原版 `terrain.fsh` 会引用它——旧 `globals.glsl` 覆盖副本缺少该成员时 terrain 程序无法编译。已实现：`75.0` 分支用 `Shader75Upgrades` 在块内严格匹配 74.0 六成员时追加 `int UseRgss;`（默认 0），否则告警保留。

## 1. 版本与证据

- 版本映射：`74.0` = 25w46a，`75.0` = 1.21.11-pre1 → 1.21.11（[04.md](../research/resource-pack-versions/04.md) 的 `74.0` 与 `75.0` 小节）。`75.0` 覆盖整条 1.21.11 正式线，本补丁只覆盖 `25w46a → 1.21.11-pre1` 的入口快照，后续 pre2 到正式版的变更不在此文档范围内。
- `version.json`：25w46a = `{resource 74.0, data 93.1}`；1.21.11-pre1 = `{resource 75.0, data 94.0}`。
- 客户端 JAR（sha1 与官方 version manifest 一致）：25w46a `b26ec81736baeeb35b4585110ef3b5bf1178c3cf`（31,089,212 B）；1.21.11-pre1 `e9b472f991278db704df8ce3eb803af57f26ed07`（31,148,308 B）。
- 补丁 `refer/diff/74.0-75.0.patch`：26,695 行，577 个文件（263 改 + 193 增 + 121 删），679 个 hunk，+11,043/−10,380，全部在 `net/minecraft/client/**`。
- 全量 JAR 比对：条目 28,055 → 28,162；`assets/` 10,306 → 10,308（+2 / −0 / 23 改）；`data/` 1,213 改；`.class` +2,198 / −2,093 / 5,545 改；其余 4 条（`META-INF` 3 + `version.json`）。

## 2. 补丁在改什么

| 分组 | 文件数 | +/− | 内容 |
| --- | --- | --- | --- |
| `model` | 315 | +10,193/−9,778 | 纯包重组：扁平的 `net/minecraft/client/model/*.java` 重排为 `ambient/`、`animal/<kind>/`、`effects/`、`monster/`、`npc/`、`object/`、`player/` 子包，192 个新文件（含 `package-info`）、121 个旧文件删除，无资源契约影响 |
| `renderer` | 196 | +496/−472 | 最大是 `MipmapGenerator` 重写（164 行），其余为 `GameRenderer`、`SpriteLoader`、`SimpleUnbakedGeometry`、`FaceBakery`、`LevelRenderer`、`GlobalSettingsUniform`、`SpriteContents`、`TropicalFishRenderer` 等小改 |
| `gui` | 19 | +79/−31 | 界面与对话框重构 |
| `particle` | 25 | +53/−57 | 粒子渲染改用 submit node |
| 根 `client` | 6 | +91/−9 | `Options` 新增 `textureFiltering` 选项、`GraphicsPreset` 预设、新枚举 `TextureFilteringMethod`（NONE/RGSS/ANISOTROPIC），`Camera`/`MouseHandler`/`Minecraft` 小改 |
| `resources` | 7 | +21/−9 | `TextureMetadataSection` 新增 `alpha_cutoff_bias`（默认 0.0）、`BlockModelRotation` 只加 `toString`、声音类跟随实体包重排 |
| `multiplayer` / `player` / `entity` / `data` | 3 / 2 / 2 / 2 | 小改 | 内部重构与包移动 |

## 3. 资源层面的实际变化

### 3.1 着色器：Globals 块尾追加 UseRgss

`globals.glsl`（186 → 203 B）只在块尾加一行：

```glsl
layout(std140) uniform Globals {
    ivec3 CameraBlockPos;
    vec3 CameraOffset;
    vec2 ScreenSize;
    float GlintAlpha;
    float GameTime;
    int MenuBlurRadius;
    int UseRgss;          // 75.0 新增
};
```

`terrain.fsh`（1,467 → 3,376 B）：新增 `#moj_import <minecraft:globals.glsl>`；`sampleNearest` 拆成带导数参数的重载；新增 `sampleRGSS`（旋转网格超采样，按 mip 层混合）；主函数改为 `(UseRgss == 1 ? sampleRGSS(...) : sampleNearest(...)) * vertexColor`。

`UseRgss` 只被 `terrain.fsh` 与 `globals.glsl` 引用（对 1.21.11-pre1 全部 assets 文本搜索确认）。Globals 的缓冲区写入方不在 `net/minecraft/client` 补丁范围内（与 72.0 的 `CameraBlockPos` 相同），布局无法从补丁直接读出；但 74.0 的 `globals.glsl` 恰好是 6 个成员，75.0 只在块尾追加一个 `int`，既有成员的 std140 偏移不变。

### 3.2 纹理元数据：alpha_cutoff_bias 与 mipmap 重写

- `TextureMetadataSection` 的 codec 新增 `Codec.FLOAT.optionalFieldOf("alpha_cutoff_bias", 0.0F)`；原版 `kelp.png.mcmeta`、`kelp_plant.png.mcmeta` 从 `{"animation":{"frametime":2}}` 变为再加 `"texture":{"alpha_cutoff_bias":0.1}`（44 → 93 B）。
- `MipmapGenerator` 重写：`ALPHA_CUTOFF` 0.2 → 0.5、`STRICT_ALPHA_CUTOFF` 0.6 → 0.3，新增基于 alpha 覆盖率的 mipmap 生成（`alphaTestCoverage` / `scaleAlphaToCoverage`），`DARK_CUTOUT` 也走 cutout 路径，`alpha_cutoff_bias` 参与覆盖率缩放。
- `MipmapStrategy` 枚举本身未改（两端 class CRC 相同），71.0 迁移时校验的 5 个枚举名仍然有效。
- `SpriteLoader`：各向异性只在 `textureFiltering == ANISOTROPIC` 时启用；`Options` 的 `maxAnisotropy` 范围由 0..3 收窄为 1..3。

### 3.3 皮革马铠拆分

`equipment/leather.json` 的 `horse_body` 层新增 `leather_overlay`（与 `humanoid` 一致）；`models/item/leather_horse_armor.json` 新增 `layer1`；新增 `textures/entity/equipment/horse_body/leather_overlay.png` 与 `textures/item/leather_horse_armor_overlay.png`；`horse_body/leather.png`（811 → 384 B，1,212/4,096 像素不同）与 `item/leather_horse_armor.png`（197 → 132 B，45/256 像素不同）改为底层。

### 3.4 长矛与美术更新

- `items/{wooden,stone,iron,golden,diamond,netherite,copper}_spear.json`：唯一变化是 `swap_animation_scale` 1.9 → 1.95（每个文件 1 字节）。
- 实体贴图更新：`entity/horse/horse_zombie.png`（10 像素）、`entity/equipment/zombie_horse_saddle/saddle.png`（75 像素）、`entity/nautilus/{nautilus,nautilus_baby,zombie_nautilus,zombie_nautilus_coral}.png`（132 / 317 / 132 / 132 像素）。

### 3.5 语言与文本

- `lang/en_us.json`：7,747 → 7,767 键，+20 / −0 / 改值 1：新增 `options.textureFiltering*` 6 键与鹦鹉螺/僵尸鹦鹉螺 14 条字幕；`options.maxAnisotropy.tooltip` 改写。
- `texts/splashes.txt`：451 → 452 行，新增 `Music by Hyper Potions!`。

### 3.6 数据侧

`data/` 1,213 个条目变化（结构 NBT），属数据包侧，与资源包迁移无关。

## 4. 迁移对比

| 资源变化 | 迁移语义 | 当前实现 | 结论 |
| --- | --- | --- | --- |
| `globals.glsl` 块尾 +`int UseRgss;` | 属「增」，但新版原版 `terrain.fsh` 引用它：旧覆盖副本缺少声明时 terrain 程序编译失败（未声明标识符）。旧覆盖 shader 不用它，可用默认值 0（= 旧 `sampleNearest` 路径） | `75.0` 分支 → [`Shader75Upgrades`](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader75Upgrades.java)：严格匹配 74.0 六成员时追加，否则告警 | **已实现** |
| `terrain.fsh` 的 RGSS 分支 | 纯新增效果，旧覆写不启用它也合法 | 无 | 不迁 |
| `alpha_cutoff_bias` 元数据 | 可选新增字段，旧包没有时默认 0.0；71.0 的 mcmeta 重写只增删 `texture` 内已知键，未知字段原样保留 | 无 | 不迁 |
| 皮革马铠 overlay 图层与新贴图 | 新增，旧包不可能有；旧底层贴图仍被使用（美术已变，不可迁移） | 无 | 不迁 |
| 长矛 `swap_animation_scale` | 数值调参 | 无 | 不迁 |
| 鹦鹉螺声音事件 | 新增 | 无 | 不迁 |
| 模型包重组 / `MipmapGenerator` 重写 / 新视频选项 | 内部行为 | 无 | 不迁 |

当前代码位置：

- `PackFormatHistory.FORMATS` 含 75（[core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java)）。
- `ModernPackUpgrades.apply` 的 `75.0` 分支调用 `Shader75Upgrades.apply`（[core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java)）；`(major == 75 && minor == 0)` 另在 `warnUnsupportedExtensions` 的条件里保留。
- `warnUnsupportedExtensions`：包内有 `shaders/`/`post_effect/` 或 `optifine/`/`mcpatcher/`/`citresewn/` 时各发一条告警，不改写（[ModernPackUpgrades.java:631-646](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L631-L646)）。
- 测试：[core/src/test/java/top/syshub/viarp/convert/ModernFormat75UpgradeTest.java](../../../core/src/test/java/top/syshub/viarp/convert/ModernFormat75UpgradeTest.java) 6 个用例。

## 5. 结论与完善方案

**结论**：75.0 的资源契约几乎全是不破坏兼容的增量；唯一需要处理的是 Globals UBO 的 `UseRgss` 新成员，已由 `Shader75Upgrades` 补上。

**已实现（P0）**：`ModernPackUpgrades` 的 `75.0` 分支调用 `Shader75Upgrades.apply(workspace)`：

1. 不存在 `assets/minecraft/shaders/include/globals.glsl` → 结束（原版 include 自带 `UseRgss`）。
2. 块内已声明 `UseRgss` → 结束（偏移无法验证，不擅自改）。
3. 解析 `layout(std140) uniform Globals { ... };`，成员序列严格等于 74.0 的六个（`ivec3 CameraBlockPos; vec3 CameraOffset; vec2 ScreenSize; float GlintAlpha; float GameTime; int MenuBlurRadius;`）→ 在 `};` 前插入 `int UseRgss;`（默认 0 = 旧 `sampleNearest` 路径），迁移成功保持安静（红线 15）。
4. 其余情况（块缺失/未闭合/成员不同）→ 只告警，保留原文件。

可复用 [Shader72Upgrades](../../../core/src/main/java/top/syshub/viarp/convert/modern/Shader72Upgrades.java) 的 `BLOCK_START`/`BLOCK_END`/成员解析逻辑（建议抽成公共 helper）。72.0 已会先补 `CameraBlockPos`/`CameraOffset`，因此从 ≤72 升上来的包在 75.0 正好是六成员；直接声明 73/74 的包也是六成员。

**测试建议**（`ModernFormat75UpgradeTest`）：

- 74.0 原版 `globals.glsl` 副本 → 追加 `UseRgss`，其余成员与顺序不变；
- 已含 `UseRgss` → 不动；
- 自定义成员或未闭合块 → 只告警且文件不变；
- 无 `globals.glsl` → 不动。

**P1**：无。

**P2（可选，低价值）**：

- 包覆盖 `textures/entity/equipment/horse_body/leather.png` 或 `textures/item/leather_horse_armor.png` 时提示「75.0 已把皮革马铠拆成底色 + overlay，原贴图只作底层」，纯信息性。
- 包覆盖 `shaders/core/terrain.fsh` 且不含 RGSS 分支时提示新的纹理过滤选项不会生效（同样只是信息）。

**不迁移清单**（红线 12/13）：新增 overlay 贴图与图层、`alpha_cutoff_bias`、鹦鹉螺声音事件、`textureFiltering` 选项文本、长矛动画缩放、全部美术更新。
