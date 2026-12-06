# 16 个 sign/bed 模板模型改名

## 1. 原版做了什么

`ModelTemplates` 的 16 个 sign/bed 模板统一加 `template_` 前缀（补丁 `ModelTemplates.java` +16/−16），`BlockModelGenerators` 随之写出新路径、删掉旧路径；材质化模型（每种木材的 sign、每种颜色的 bed）由生成器重写 `parent` 指向新模板。这是纯改名：模板内容、几何、纹理键都没有变化。

| 旧 id | 新 id |
|-------|-------|
| `block/sign_rot_0` … `_3` | `block/template_sign_rot_0` … `_3` |
| `block/wall_sign` | `block/template_wall_sign` |
| `block/hanging_sign_rot_0` … `_3` | `block/template_hanging_sign_rot_0` … `_3` |
| `block/attached_hanging_sign_rot_0` … `_3` | `block/template_attached_hanging_sign_rot_0` … `_3` |
| `block/wall_hanging_sign` | `block/template_wall_hanging_sign` |
| `block/bed_head` | `block/template_bed_head` |
| `block/bed_foot` | `block/template_bed_foot` |

## 2. 逐字节核实

- 16 对新旧文件逐个 `json.loads` 比较：内容完全相同（包括 `parent`、`elements`、`textures`、`ambientocclusion`）。例如 `sign_rot_0.json` 与 `template_sign_rot_0.json` 的 `parent` 都是 `block/block`，`bed_head.json` 与 `template_bed_head.json` 的 `parent` 都是 `block/template_bed`。
- 204 个变更模型里 200 个只改 `parent`：12 种木材 × 14 个 sign 变体 = 168，16 种颜色 × 2 个 bed = 32。其余键（`textures` 等）逐键相同，例如 `oak_sign_rot_0.json` 从 `minecraft:block/sign_rot_0` 改成 `minecraft:block/template_sign_rot_0`，`textures` 不变。
- 新 JAR 全量扫描 `assets/minecraft/**/*.json`：旧模板 id 的引用为 0，原版改名是彻底的。

## 3. 为什么必须迁移

- 包内若覆盖了旧模板（`assets/minecraft/models/block/sign_rot_0.json`），88.0 后没有任何原版模型再引用它，覆写变成死文件。
- 更严重的是 `parent` 引用：包内任意命名空间的模型只要写着 `"parent": "minecraft:block/sign_rot_0"`，88.0 后父模型不存在，该模型加载失败并显示为 missing model（不崩游戏，但画面坏掉）。材质化模型路径本身没变（`oak_sign_rot_0.json` 仍在），作者的覆盖仍生效，唯独 `parent` 需要跟着改。
- 旧模板 id 只在包自带旧模板文件时才能解析；这个文件正是我们要挪走的对象，因此引用改写与文件挪动必须一起做。

## 4. 迁移方案

- **挪**：`models/block/<old>.json` → `models/block/template_<old>.json`。目标已存在说明作者提前做了适配，按红线 13 不再保留旧文件；当前 `AliasFiles.file` 的语义是告警并保留源文件（与 pillar 贴图一致），实现时沿用同一套语义即可，差异只在告警文案。
- **改引用**：把同一张映射交给 `rewriteModelReferences` 的 `models` 参数，`rewriteGeometry` 会改写所有命名空间 geometry 的 `parent` 字段，`items/*.json` 的 `model`/`base` 节点也会覆盖。
- **命名空间**：模板文件只在 `assets/minecraft/` 下挪；`parent` 引用按 A 类跨命名空间解析处理，自定义命名空间的模型也一起改写（与 22 的 grass 引用先例一致）。
- **不覆盖目标**：目标已有文件时不写、只告警，作者的适配优先。

## 5. 当前实现（已完整）

`ModernPackUpgrades` 的 88.0 分支：

```java
} else if (major == 88 && minor == 0) {
    AliasFiles aliases = new AliasFiles(workspace);
    Map<String, String> sprites = new LinkedHashMap<String, String>();
    for (String oldId : Arrays.asList("block/quartz_pillar", "block/purpur_pillar")) {
        addTextureAlias(aliases, sprites, oldId, oldId + "_side");
    }
    Map<String, String> models = new LinkedHashMap<String, String>();
    for (String oldId : RETIRED_TEMPLATE_MODELS_88) {
        String newId = "block/template_" + oldId.substring("block/".length());
        if (aliases.file(VANILLA + "models/" + oldId + ".json", VANILLA + "models/" + newId + ".json")) {
            models.put(oldId, newId);
        }
    }
    rewriteModelReferences(workspace, sprites, models);
    removeRetiredGuiSprites88(workspace);
}
```

16 个模板全部处理，`ModernFormat88UpgradeTest` 覆盖这条路径。

## 6. 实现说明（已完成）

1. `RETIRED_TEMPLATE_MODELS_88` 列出 16 个旧 id（`block/sign_rot_0..3`、`wall_sign`、`hanging_sign_rot_0..3`、`attached_hanging_sign_rot_0..3`、`wall_hanging_sign`、`bed_head`、`bed_foot`）。
2. 逐个 `aliases.file(...)`：成功才写入 `models` 映射并改写引用；目标已占用时告警并保留源文件，旧 id 仍可解析，因此不改写引用（与 pillar 的 `addTextureAlias` 门控一致）。
3. `rewriteModelReferences(workspace, sprites, models)` 同时处理贴图与模型两张映射。
4. 测试：`ModernFormat88UpgradeTest` 覆盖旧模板改名与 parent 改写、自定义命名空间 parent 改写、目标已存在（引用不变 + 告警）、无覆写时安静。
