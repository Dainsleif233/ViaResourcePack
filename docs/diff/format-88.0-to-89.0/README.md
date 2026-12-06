# 88.0 → 89.0：26.2-pre-1 → 26.3-snapshot-1

**结论先行**

89.0 的资源层有两件事：①纹饰调色板从「`armor_trims` 图集 + `paletted_permutations`」改成运行期 Palette 系统——
17 张 `textures/trims/color_palettes/*.png` 原样挪到 `textures/palettes/`，`atlases/armor_trims.json` 删除，
trim 实体层贴图补 `{"palette": {"base_palette": ...}}` 边车；②新增杨木整套方块、羊毛台阶/楼梯、落叶粒子和红灌木（增）。
另有 `template_farmland` 被 `template_cube_bottom_top_indented` 取代的小型模型重构。

当前实现（`ModernPackUpgrades` 的 89.0 分支 → `migrateTrimPalettes`）覆盖了调色板
主链路：旧调色板复制到新路径、图集引用改写、`armor_trims` 图集删除、trim 实体层补基准调色板边车；
`template_farmland` 的 parent 重构由同分支的 `migrateIndentedTemplate` 处理。结论：**两处均已完善**。

## 1. 版本与证据

| 项目 | 内容 |
|------|------|
| 左端 | 88.0 = 26.2-pre-1，`version.json` 为 resource 88.0 / data 106.1 |
| 右端 | 89.0 = 26.3-snapshot-1，`version.json` 为 resource 89.0 / data 108.0 |
| 版本映射 | [resource-pack-versions/05.md:560](../../research/resource-pack-versions/05.md)（88.0）、[:566](../../research/resource-pack-versions/05.md)（89.0） |
| 源码补丁 | `refer/diff/88.0-89.0.patch`：3,768 行，67 文件 = 54 改 + 12 增 + 1 删，196 hunk，+1,307/−700 |
| 客户端 JAR | 26.2-pre-1 sha1 `67586894144e15616f9caed13f9661734f12d9bd`，39,168,188 B；26.3-snapshot-1 sha1 `f7dbd08cc7462705fc48dd687e64534811edbbf1`，40,356,678 B（与官方 manifest 一致） |
| JAR 差分 | 条目 30,448 → 31,505；assets 10,968 → 11,309（+360 / −19 / 13 改）；data +918 / −259 / 1,322 改；class +143 / −86 / 1,127 改 |

## 2. 补丁在改什么

67 个 Java 文件全部在 `net/minecraft/client/**`：

- 主要分组：`renderer/entity` 8、`resources/model` 6、`resources/palette` 5、`renderer/texture` 5、
  `data/models` 5、`resources/sounds` 4、`gui/screens` 4、`renderer/blockentity` 3、
  `model/geom` 2、`gui/font` 2、client 根 2，其余单文件。
- 新增：`Palette`、`PaletteMapping`、`PaletteMappingCache`、`PalettedTextureManager`（`resources/palette`）、
  `PaletteMetadataSection`（`resources/metadata/texture`）、`DynamicAtlasTree`、`DynamicAtlasTreeSlot`、
  `UvMapping`（`renderer/texture`）、`FallingParticle`、`UnderLiquidAmbientSoundInstance`、
  `UnderLiquidSubSound`、`UnderwaterAmbientSoundInstances`。
- 删除：`resources/sounds/UnderwaterAmbientSoundInstances.java`（被新类取代）。
- 调色板机制：`PaletteMetadataSection` 是 `MetadataSectionType("palette", ...)`，字段 `base_palette`；
  `PalettedTextureManager` 在运行期把基准调色板与材质调色板组合，`PalettedPermutations` 只保留图集来源语义。
  `ClientPackSource` 改为 `pushLayer()` + `ResourcesSupplier`，是包栈重构。
- 其余是渲染与声音重构，不涉及资源格式。

## 3. 资源层面的实际变化（客户端 JAR 差分）

### 3.1 纹饰调色板：图集 + 置换 → 运行期 Palette

- 删除 `assets/minecraft/atlases/armor_trims.json`。
- 删除 17 张 `textures/trims/color_palettes/*.png`（16 个材质 + `trim_palette`），
  新增 17 张 `textures/palettes/trim/*.png` 与 `textures/palettes/trim_base.png`。逐字节核对
  （`amethyst`、`trim_palette`→`trim_base`、`netherite_darker` 的 sha1 完全相同）：这是纯路径挪动。
- `atlases/items.json`：`paletted_permutations` 的 `palette_key` 由 `minecraft:trims/color_palettes/trim_palette`
  改为 `minecraft:trim_base`，`permutations` 的各项改为 `minecraft:trim/<material>`。
- 新增 36 个 trim 实体层边车 `textures/trims/entity/{humanoid,humanoid_leggings}/<trim>.png.mcmeta`：
  `{"palette": {"base_palette": "trim_base"}}`。
- `equipment/*.json`（6 个）新增可选字段 `trim_palette_replacements`（默认空映射），
  取代纹饰材料里旧的 `override_armor_assets`。

### 3.2 其余资源

- 新增杨木一整套（方块状态、物品、模型、贴图、船/箱船、告示牌 GUI 贴图）、16 色羊毛台阶与楼梯、
  `red_shrub`、`shelf_mushroom`、3 个落叶粒子定义与 12 张粒子贴图。
- 删除 `models/block/template_farmland.json`；`farmland.json`、`farmland_moist.json`、`dirt_path.json`
  的 parent 改为新增的 `template_cube_bottom_top_indented`（几何相同，只是纹理变量
  `dirt`→`bottom/side`）。
- `lang/en_us.json`（+6,195 B）、`lang/deprecated.json`；2 张粒子贴图（`geyser_plume_05`、`noxious_gas_08`）美术微调。

## 4. 迁移对比

| 变化 | 语义 | 当前实现 | 结论 |
|------|------|----------|------|
| `atlases/armor_trims.json` 删除 | 删 | `migrateTrimPalettes` 删除并告警 | **已实现** |
| `textures/trims/color_palettes/*.png` → `textures/palettes/*` | 挪（字节相同） | `AliasFiles.texture` 复制到新路径 | **已实现**：旧文件保留（无消费者，不影响加载） |
| 图集里 `paletted_permutations` 的调色板引用 | 改 | `rewritePaletteSources` 按映射改写；已是新 ID 或自定义调色板时保留并告警 | **已实现** |
| trim 实体层需要 `palette.base_palette` | 增/改 | `ensureBasePalette` 为 `humanoid`、`humanoid_leggings` 层补边车 | **已实现** |
| `equipment/*.json` 新增 `trim_palette_replacements` | 增（有默认值） | 无（94.0 的 `migrateEquipmentTrimOverrides` 才把它转成 `trim_overrides`） | **按需**：默认值即可，见下 |
| `template_farmland` 删除，`farmland`/`dirt_path` 换 parent | 挪/改 | `migrateIndentedTemplate`：parent 改写为新模板，`dirt` 补成 `bottom`/`side`（保留 `dirt` 供 `particle` 引用）；包自带旧模板时不处理 | **已实现** |
| 杨木、羊毛台阶/楼梯、粒子、语言文件 | 增 | 无 | **不迁**（红线 12） |
| 粒子贴图美术 | 改 | 无 | **不迁** |

## 5. 结论与完善方案

### 5.1 已完善

- `armor_trims` 图集删除；旧调色板挪到 `textures/palettes/`；图集引用改写；trim 实体层基准调色板边车。
- `equipment` 的新字段有默认值，旧包不写也能加载。
- `template_farmland` 的 parent 已改写为 `template_cube_bottom_top_indented` 并补齐 `bottom`/`side`（几何与 UV 相同，观感不变）；
  包内自带旧模板时 parent 仍可解析，保持原样。

### 5.2 缺口与优先级

- **P3：旧调色板文件。** 复制后旧路径保留；`armor_trims` 图集已删，旧图不再被拼进任何图集，
  不影响加载，可留待后续节点一并清理。
- **P3：自定义调色板。** 旧 ID 不在映射表里、新路径也不存在时只告警；无法从旧 ID 推断作者意图。

### 5.3 不建议做的事

- 不为 `trim_palette_replacements` 伪造取值（红线 12：新字段用默认值）。
- 不补齐杨木/羊毛方块、粒子或语言文件（红线 12）。
- 不迁移粒子贴图的美术改动（红线 13：无法迁移的贴图直接不管，由原版兜底）。
