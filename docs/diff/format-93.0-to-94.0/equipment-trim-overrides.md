# 装备 trim 覆盖（93.0 → 94.0）

## 1. 旧格式与新格式

93.0 的 `equipment/diamond.json`（省略 `layers`）：

```json
{
  "trim_palette_replacements": {
    "minecraft:trim/diamond": "minecraft:trim/diamond_darker"
  }
}
```

94.0：

```json
{
  "trim_overrides": [
    {
      "palette": "minecraft:trim/diamond_darker",
      "when": {
        "material": "minecraft:diamond"
      }
    }
  ]
}
```

本节点有 5 个原版文件做了这个替换：`equipment/{copper,diamond,gold,iron,netherite}.json`。

## 2. 语义

### 2.1 旧语义

渲染 trim 时，`EquipmentLayerRenderer.TrimTextureKey` 取：

- `baseTexture` = trim 图案的 `assetId` 加层前缀（`trims/entity/...`）；
- `paletteId` = trim 材质的 `paletteId()`，再用 `trimPaletteReplacements.getOrDefault(paletteId, paletteId)` 替换。

也就是说旧 map 的键是**调色板 id**（不是材质 id），值也是调色板 id。

### 2.2 新语义

`EquipmentClientInfo` 的第二个字段变成 `List<TrimOverride> trimOverrides`：

```java
public record TrimOverride(TrimPredicate predicate, Optional<Identifier> textureId, Optional<Identifier> paletteId)
public record TrimPredicate(Optional<ResourceKey<TrimMaterial>> material, Optional<ResourceKey<TrimPattern>> pattern)
```

codec 校验：

- `TrimOverride` 必须至少给 `texture` 或 `palette` 之一；
- `TrimPredicate` 必须至少给 `material` 或 `pattern` 之一。

`TrimTextureKey.getOrPrepareTexture` 的顺序：

1. `textureId` = 图案 `assetId`，`paletteId` = 材质 `paletteId`；
2. 按列表顺序找第一个 `predicate.matches(trim)` 的覆盖：`textureId = override.textureId().orElse(textureId)`，`paletteId = override.paletteId().orElse(null)`，然后 `break`；
3. `paletteId == null` 时用无调色板的纹理（`createTextureWithNoPalette`），否则 `palettedTextures.getOrPrepare(baseTexture, paletteId)`。

`matches` 的判定：`material` 为空或不匹配时看 `pattern`，两者都给了就必须同时匹配（`trim.material().is(key)` 与 `trim.pattern().is(key)`）。

`Builder.replaceTrimPalette(ResourceKey<TrimMaterial> fromMaterial, Identifier toPaletteId)` 生成的就是 `{ "when": { "material": ... }, "palette": ... }`。

`new EquipmentClientInfo(Map.of(), List.of())` 是 `EquipmentAssetManager.MISSING`，`EquipmentAssetProvider` 改用 `TrimMaterials` 的资源键。

## 3. 迁移等价性

旧键是调色板 id，新谓词只能匹配材质或图案，所以精确转换需要一个「调色板 id → 材质」的映射。

- 原版约定是 `minecraft:trim/<material>`，5 个改动文件都符合（例如键 `minecraft:trim/diamond` 对应材质 `diamond`、值 `minecraft:trim/diamond_darker`）。
- 自定义调色板（作者自己的 trim 材质或改过的调色板 id）无法从路径推断材质，也就无法表达成新谓词；这种情况只能告警保留。
- 新格式还允许只给 `texture`（不给 `palette`）的覆盖，这是 94.0 的新能力，属于「增」，不伪造。

## 4. 当前实现（工作区未提交）

[ModernPackUpgrades.java](../../../core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java)：

- `:153-154`：`else if (major == 94 && minor == 0) { migrateEquipmentTrimOverrides(workspace); }`；
- `:28-29`：`TRIM_MATERIALS` = amethyst、copper、diamond、emerald、gold、iron、lapis、netherite、quartz、redstone、resin；
- `:346-387`：遍历 `assets/*/equipment/*.json`（不限命名空间）；没有旧字段就跳过；已有 `trim_overrides` 或旧字段不是对象则告警保留；逐项要求键路径是 `trim/<material>`、材质在原版列表内且不重复、值是资源位置，然后写 `{ "when": { "material": "minecraft:<material>" }, "palette": <旧值> }`；任一项失败则整份保留并告警。

不足：

- 一个坏条目会让整份文件放弃迁移（好的条目也不生效）；
- 材质表是硬编码的路径约定，作者自定义调色板永远无法迁移；
- 没有 94 的单测。

## 5. 建议

1. 把「整份回退」改成「能转的条目照转、坏条目逐个告警」，转完后删掉旧字段（94.0 的 codec 本来就忽略它）。
2. 补 `ModernFormat94UpgradeTest`：成功转换、已有 `trim_overrides` 冲突、未知材质、值不是资源位置、非 minecraft 命名空间。
