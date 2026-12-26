# 84.0 着色器与渲染管线

## 1 证据

- 官方更新日志 [05.md](../../research/resource-pack-versions/05.md)：84.0 条目「着色器和后处理管线」——
  「移除了着色器 `core/rendertype_translucent_moving_block`，以支持 `core/block`。」
- 补丁 `refer/diff/83.0-84.0.patch`：
  - `:13341-13343` 删除 `RenderPipelines` 里的
    ```
    -         .withLocation("pipeline/translucent_moving_block")
    -         .withVertexShader("core/rendertype_translucent_moving_block")
    -         .withFragmentShader("core/rendertype_translucent_moving_block")
    ```
  - `:17228-17237` 把 `RenderTypes` 的 `translucent_moving_block` 从独立管线改为
    `createMovingBlockSetup(RenderPipelines.TRANSLUCENT_BLOCK, true)`。
- 资产比对（26.1-snapshot-11 → 26.1-pre-1）：`assets/minecraft/shaders/core/rendertype_translucent_moving_block.fsh`
  与 `.vsh` 被删除，是本边界唯一的资产删除。
- 对补丁增删行提取 `"core/..."`、`"pipeline/..."`、`"post/..."` 字面量做多重集差：
  删除集合 = `core/rendertype_translucent_moving_block`（两次，vsh/fsh）、`pipeline/translucent_moving_block`；
  新增集合 = `pipeline/translucent_block`、`pipeline/banner_pattern`。
- 两个快照的 `assets/` 中都没有任何 JSON 引用 `translucent_moving_block`（`grep -rl` 无结果），它只由 Java 管线引用。

## 2 84.0 的管线形态

| 83.0 | 84.0 |
|------|------|
| `pipeline/translucent_moving_block` + `core/rendertype_translucent_moving_block` 顶点/片段着色器 | `pipeline/translucent_block`（`core/block`），移动方块的 RenderType 用 `createMovingBlockSetup(TRANSLUCENT_BLOCK, true)` 包装 |

因此 84.0 起 `core/rendertype_translucent_moving_block` 不再是有效的核心着色器 id：
- 覆写它的文件没有消费者；
- 任何 `post_effect`/`core` JSON 引用它都会加载失败。

## 3 旧包后果

| 旧包内容 | 84.0 行为 |
|----------|-----------|
| `shaders/core/rendertype_translucent_moving_block.vsh` 覆写 | 无消费者，影子文件 |
| `shaders/core/rendertype_translucent_moving_block.fsh` 覆写 | 同上 |
| 其他伴随文件 | 不作处理（着色器阶段没有 `.mcmeta` 语义） |
| 包内 JSON 引用该 id | 引用的着色器不存在，加载失败 |

## 4 迁移规则（已实现）

实现：`Shader84Upgrades`（`core/src/main/java/top/syshub/viarp/convert/modern/Shader84Upgrades.java`），
由 `ModernPackUpgrades.apply` 的 84.0 分支调用。

1. 只处理 `assets/minecraft/`：
   - 删除 `shaders/core/rendertype_translucent_moving_block.vsh`、`.fsh`。
   - 删除时告警，说明原版移动方块半透明管线已改用 `core/block`，旧阶段无消费者；
     若该阶段与作者自己的 `core/block` 对应阶段逐字节相同，删除不丢效果，保持安静。
2. `assets/<其他命名空间>/` 一律不动（红线 13 只针对原版命名空间）。
3. 如果包内 `post_effect`/`core` JSON 仍引用 `minecraft:core/rendertype_translucent_moving_block`，
   额外告警说明该引用在 84.0 已无对应着色器，无法等价修复；不猜测替代 id。
4. 其他 `shaders/` 文件不动；既有的 `warnUnsupportedExtensions` 继续对仍然留下的自定义着色器/后处理与
   OptiFine 等扩展资产提示「无法自动校验」，与 65.0 的做法一致（被删掉的旧阶段不会再触发它）。
5. **不能把覆写改名成 `core/block`**：84.0 的 `core/block` 是原版已有、且被所有半透明方块渲染共用的程序。
   - 83.0 的两个程序接口不同：`rendertype_translucent_moving_block.vsh` 直接用 `Position`（另声明未使用的 `in vec3 Normal`），
     `block.vsh` 用 `Position + ModelOffset`；`block.fsh` 还有 `ALPHA_CUTOUT` 的 discard，移动方块版本没有。
   - 改名会把只针对移动方块的效果扩大到全部半透明方块，并覆盖原版 `core/block`（若包里已有自己的 `core/block`，还会互相冲突）。
   - 按红线 13「挪」：目标处已有文件，删旧的、保留目标。
   - 唯一的无损细化：若包里的移动方块覆写与它自己的 `core/block` 覆写逐字节相同，删除不会丢任何效果，可保持安静；
     否则删除并告警。

## 5 边界情况

- 只有 `.vsh` 或只有 `.fsh`：各自独立判断，存在即删。
- 文件名大小写不同：不处理（资源路径区分大小写）。
- 自定义命名空间的同名文件：保留。
- 包内同时覆写 `core/block`：保留（84.0 仍存在该着色器）。
- 无法读取/解析的 JSON：保留并告警，不删除。

## 6 测试清单

`ModernFormat84UpgradeTest`（7 用例）：

- `removesStagesRemovedFromVanilla`：`.vsh` 与 `.fsh` 都被删除，各有告警。
- `removesQuietlyWhenIdenticalToAuthorsBlockStage`：与作者自己的 `core/block` 阶段相同时静默删除，`core/block` 保留。
- `warnsAndKeepsBlockStageWhenItDiffers`：不同时删除旧阶段并告警，`core/block` 原样保留。
- `keepsStagesInOtherNamespaces`：`assets/mypack/...` 不动、不告警。
- `isQuietWhenNothingWasOverridden`：没有该文件时不告警。
- `warnsWhenPackJsonStillReferencesRemovedStage`：引用所在 JSON 保留并告警。
- `isIdempotent`：再次升级无变化、无告警。

## 7 红线判定

- 红线 12：这是旧包既有内容的消费者被删除，不是新版新增内容，属于迁移范围。
- 红线 13（删）：无消费者的资源（含伴随 `.mcmeta`）删除，避免冲突/遮蔽。
- 红线 14：只处理 84.0 这一个节点，不看后续版本。
- 红线 15：删除是真正完成迁移；只有无法等价修复的引用才告警，不把告警当迁移。
