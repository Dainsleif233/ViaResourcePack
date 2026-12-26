# 100.1 → 100.2：冰锥模型模板改名

## 1. 证据

- 源码补丁 `refer/diff/100.1-100.2.patch` 的 `ModelTemplates.java` 段（补丁行 :420-423）：

  ```java
  -   public static final ModelTemplate ICICLE = create("icicle", TextureSlot.CROSS);
  -   public static final ModelTemplate ICICLE_BASE = create("icicle_base", TextureSlot.CROSS, TextureSlot.TOP, TextureSlot.SIDE);
  +   public static final ModelTemplate ICICLE = create("template_icicle", TextureSlot.CROSS);
  +   public static final ModelTemplate ICICLE_BASE = create("template_icicle_base", TextureSlot.CROSS, TextureSlot.TOP, TextureSlot.SIDE);
  ```

- 客户端 JAR 的 `assets/` 差分：`models/block/icicle.json` 与 `models/block/icicle_base.json` 删除，`models/block/template_icicle.json` 与 `models/block/template_icicle_base.json` 新增；10 个 `icicle_down_*` 模型的内容变化只有 `parent` 一行。
- 100.1 中引用这两个模板的文件（`grep -rl 'block/icicle'` 的结果去掉 blockstate 自身的 `icicle_down_*` 引用后）：`icicle_down_base.json`、`icicle_down_base_base.json`、`icicle_down_frustum.json`、`icicle_down_frustum_base.json`、`icicle_down_middle.json`、`icicle_down_middle_base.json`、`icicle_down_tip.json`、`icicle_down_tip_base.json`、`icicle_down_tip_merge.json`、`icicle_down_tip_merge_base.json`。

## 2. 文件对照

| 100.1 | 100.2 | 说明 |
|-------|-------|------|
| `models/block/icicle.json` | `models/block/template_icicle.json` | 路径改名 |
| `models/block/icicle_base.json` | `models/block/template_icicle_base.json` | 路径改名 |
| 5 个 `icicle_down_*` 的 `"parent": "minecraft:block/icicle"` | `"parent": "minecraft:block/template_icicle"` | 引用改名 |
| 5 个 `icicle_down_*_base` 的 `"parent": "minecraft:block/icicle_base"` | `"parent": "minecraft:block/template_icicle_base"` | 引用改名 |
| `blockstates/icicle.json` | 同名文件 | 只改 attached 变体的旋转与 `uvlock` |

## 3. 模板内容变化

两个模板的内容同时被修订（不只是改名）：

- 两个 cross 元素：`"shade": false` → `"shade_direction_override": "up"`。
- `icicle_base` 的 `down` 面：删除显式 `"uv": [0, 16, 16, 0]`，改为默认推导。

`shade_direction_override` 在 100.1 已经存在（例如 `bamboo_large_leaves.json`），`BlockElement` 的 codec 在本边界**没有**任何字段增删（补丁中 0 处 `fieldOf(`），所以 `shade` 在 100.2 仍然合法。这些内容修订属于原版自己的模型调整，不构成旧包的解析失败。

## 4. blockstate 变化

`blockstates/icicle.json` 只改 `attached=true` 的变体：

- `vertical_direction=down`：模型不变，加 `"uvlock": true`。
- `vertical_direction=up`：`"z": 180` → `"x": 180`。

这是原版对贴图朝向的修正。旧包覆写该 blockstate 时，文件仍然完全合法（variant 的字段集合没有变化），只是保留旧朝向；因此**不迁移**：机械改写会覆盖作者对显示的选择，而且无法判断作者是否有意保留旧朝向。

## 5. 旧包覆写的后果

| 包内文件 | 100.2 的后果 |
|----------|--------------|
| `icicle_down_*.json`（parent 指向 `block/icicle`） | parent 不存在 → 该模型加载失败 → 对应 blockstate 变体显示为缺失模型 |
| `models/block/icicle.json` | 没有消费者（所有原版引用都改成了 `template_icicle`），成为影子文件 |
| `blockstates/icicle.json`（旧朝向） | 仍能解析；只是没有原版的朝向修正 |

## 6. 迁移规则（已实现）

实现在 `ModernPackUpgrades.migrateIcicleTemplates`（`core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java`）。只处理 `assets/minecraft/`：

1. **引用改写**：遍历包内所有 `*.json`，把完整 id `minecraft:block/icicle` → `minecraft:block/template_icicle`、`minecraft:block/icicle_base` → `minecraft:block/template_icicle_base`；无命名空间的 `block/icicle` / `block/icicle_base` 同样处理。必须按完整 id 边界匹配，不能改到 `block/icicle_down_base` 等更长 id。
2. **模板文件**：
   - `models/block/icicle.json`：目标 `models/block/template_icicle.json` 不在包内时移动过去；已在包内时删除旧文件并告警（目标处已有作者提前适配的内容，保留目标）。
   - `models/block/icicle_base.json`：同上，目标 `template_icicle_base.json`。
3. 改写后重新读取 JSON 并写回（`Json.write`），保留其余键与顺序。

## 7. 边界情况

- 包内同时存在新旧模板：删除旧文件并告警，不覆盖新文件。
- JSON 解析失败：保留原文件并告警（`UpgradeWorkspace.readObject` 已经这样处理）。
- 引用出现在非模型文件（blockstate、物品定义等）：同样按完整 id 改写。
- 自定义命名空间：不动。
- 包内只有 `icicle_down_*` 而没有模板：只改写 parent。
- 幂等：第二次运行没有旧 id 可改。

## 8. 测试清单（已覆盖）

以下用例位于 `core/src/test/java/top/syshub/viarp/convert/ModernFormat100MinorUpgradeTest.java` 并已通过：

- `rewritesIcicleTemplateReferences`：10 个 parent 全部改写。
- `keepsLongerIcicleIds`：`block/icicle_down_base` 不被误改。
- `movesTemplateFileWhenTargetMissing`。
- `deletesLegacyTemplateWhenTargetExists`：目标文件保留，旧文件删除并告警。
- `leavesBlockstateOrientationAlone`：`z: 180` 保持原样。
- `leavesOtherNamespacesAlone`。
- `isIdempotent`。

## 9. 红线判定

- **挪（路径改名）**：红线 13 的「挪」要求同步改路径与引用；目标已存在时删旧保新。因此这是必须迁移项，而不是「仅提升格式号」。
- 模板内容与 blockstate 朝向属于「改（原版内容/视觉修正）」，但旧覆写仍然合法，不强制迁移。
- 冰锥是 26.4 开发期新加入的内容（100.1 首次出现），但包内覆写属于「旧包既有内容」，仍按「挪」处理。
