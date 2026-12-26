# Format 77 → 78 源码级变更分析（26.1-snapshot-2 → 26.1-snapshot-3）

**结论先行**：`refer/diff/77.0-78.0.patch` 改了 48 个客户端 Java 文件，但 `assets/` 只有 1 个新增、13 个变更、0 个删除。唯一有资源包语义的是绊线（tripwire）：它从半透明的 `TRIPWIRE` 渲染组并入 `CUTOUT`，原版为此给 `textures/block/tripwire.png` 加了 `alpha_cutoff_bias: 0.1` 边车，并把 10 个绊线模型的 UV 从纹理 0–2 行改到 4–6 行（同一张 PNG 的半透明副本 → 不透明副本）。这是渲染管线与美术内容变更，不是资源包格式/结构变更：旧包里没有任何文件会因此加载失败，也没有可以等价改写的包内文件。当前 `ModernPackUpgrades` 没有 78.0 分支，78.0 直通；对这一个节点而言直通就是完整实现。

## 1. 版本与证据

- 版本映射：`77.0` = 26.1 Snapshot 2，`78.0` = 26.1 Snapshot 3（[resource-pack-versions/05.md](../../research/resource-pack-versions/05.md)）。
- `version.json`：26.1 Snapshot 2 = `{resource 77.0, data 96.0}`，world 4765，protocol 1073742112，build 2026-01-07T12:36:44Z；26.1 Snapshot 3 = `{resource 78.0, data 97.0}`，world 4767，protocol 1073742113，build 2026-01-13T12:46:17Z。
- 客户端 JAR（sha1 与官方 version manifest 一致）：26.1 Snapshot 2 `2443ba7d3c92457e00e75a4363a601461ebd3ed4`（37,283,304 B）；26.1 Snapshot 3 `7d4a5d1026cbd2fec3db1c801cf9d25e0e558285`（37,362,626 B）。
- 补丁 `refer/diff/77.0-78.0.patch`：2,902 行、48 个文件（41 改 + 6 增 + 1 删）、121 个 hunk、+1,083/−685，全部在 `net/minecraft/client/**`；`ReportEnvironment` 未改，没有版本串锚点，边界由 JAR 内 `version.json` 确认。
- 全量 `assets/minecraft` 比对（逐条目 sha1）：10,370 → 10,371；新增 1、删除 0、变更 13。

## 2. 补丁在改什么

| 分组 | 文件数 | +/− | 内容 |
| --- | --- | --- | --- |
| `gui` | 24 | +787/−462 | 游戏规则界面拆成 `AbstractGameRulesScreen` + `WorldCreationGameRulesScreen` / `InWorldGameRulesScreen`，新增世界选项屏 `WorldOptionsScreen`，`OptionsScreen` 增加 `inWorld` 参数；调试条目、物品渲染状态、Bundle 提示、对话框布局、无障碍引导页 |
| `renderer` | 15 | +125/−125 | 绊线渲染组移除（`ItemBlockRenderTypes`、`ChunkSectionLayer(Group)`、`RenderPipelines`、`RenderTypes`、`LevelRenderer`）；天气改为自有 `RenderPass`；十字准星新增 `LINES_DEPTH_BIAS`；精灵 mip 层级数修正；`ChestRenderer` 材质判定顺序；攻击手臂 render state |
| `multiplayer` | 4 | +64/−39 | `ClientClockManager` 接入、时间同步、游戏规则值包、攻击/交互包拆分 |
| 根 `client` | 2 | +96/−50 | 新增 `ClientClockManager`；`Minecraft` 的攻击逻辑与调试初始化 |
| `data/models` | 1 | +4/−2 | `BlockModelGenerators`（数据生成器） |
| `particle` | 1 | +6/−6 | `BreakingItemParticle` 改用 `ItemStackTemplate` |
| `server` | 1 | +1/−1 | `IntegratedServer` 时间同步方法改名 |

新增 6 个文件：`ClientClockManager`、`DebugEntryDayCount`、`InWorldGameRulesScreen`、`WorldOptionsScreen`、`AbstractGameRulesScreen`、`WorldCreationGameRulesScreen`；删除 1 个：`EditGameRulesScreen`。

## 3. 资源层面的实际变化

### 3.1 绊线与纹理边车

| 文件 | 77.0 | 78.0 | 变化 |
| --- | --- | --- | --- |
| `textures/block/tripwire.png` | 16×16 | 同字节 | 未变 |
| `textures/block/tripwire.png.mcmeta` | 不存在 | `{"texture":{"alpha_cutoff_bias":0.1}}` | 新增 |
| `models/block/tripwire_{n,ne,ns,nse,nsew}.json`、`tripwire_attached_*.json` | UV v 0–2 | UV v 4–6 | 10 个模型，仅 UV |

绊线方块在 77.0 用 `ChunkSectionLayer.TRIPWIRE`（`TRIPWIRE_TERRAIN`：`ALPHA_CUTOUT 0.1` + 半透明混合），在 78.0 用 `CUTOUT`。原版 PNG 上半部分是同一根线的两份副本：0–3 行 alpha 107，4–7 行 alpha 226，8–15 行全透明；模型因此改取不透明的那份，边车再把 cutoff 抬高 0.1。细节与包侧影响见 [tripwire-render-layer.md](tripwire-render-layer.md)。

### 3.2 着色器

`shaders/core/terrain.fsh` 只改了 `sampleNearest` 一个重载的参数名（`sampler` → `source`），函数签名、uniform/in 位置与 `main()` 都不变。旧包覆写仍能编译，无需迁移。

### 3.3 语言与文本

- `lang/en_us.json`：7,789 → 7,808 键（+19 / −0 / ~0）。新增的是 `commands.time.*`（时钟指令）、`editGamerule.inGame.*`、`gui.game_rule.search`、`options.worldOptions.*`。按红线 12 属「增」，不迁移。
- `lang/deprecated.json`：`removed` 列表新增 `commands.time.set`、`commands.time.query`。旧包里的这两个键仍会通过原版弃用映射翻译，不需要迁移。

### 3.4 其余 Java 侧变化（零文件格式影响）

- `SpriteContents`：动画帧上传的 mip 层级数由 `byMipLevel.length + 1` 改为 `byMipLevel.length`（数组越界修正），没有新增或改名任何 `.mcmeta` 字段。
- 天气渲染改为自有 `RenderPass`，仍绑定 `environment/rain.png`、`environment/snow.png`，路径不变。
- `GuiGraphics` / `GuiItemRenderState` / `AdvancementToast` / `Bundle*` 只是 `ItemStackTemplate` 化；`ChestRenderer` 只调整材质判定顺序；`RegistryDataCollector` 处理数据组件；`ItemBlockRenderTypes`、`ChunkSectionLayer(Group)`、`RenderPipelines`、`RenderTypes`、`LevelRenderer` 的改动全部围绕 §3.1 的绊线渲染组。

## 4. 分类与红线

- **A 必须迁移**：无。
- **B 渲染行为（不可迁移）**：绊线从半透明混合改为 alpha cutout。混合模式由渲染管线决定，资源包无法改写；唯一可动的是纹理边车（cutoff），见子文档 §4。
- **C 死文件**：无。没有任何原版文件在 78.0 失去消费者：`tripwire.png`、绊线模型、`terrain.fsh` 都仍在用。
- **增**：`tripwire.png.mcmeta` 与 19 个语言键都是原版给自己的内容新增的，按红线 13 不处理、不补齐。
- **只考虑当前节点**（红线 14）：本节点只处理 77.0 → 78.0；78.1 与之后的着色器/实体纹理变化由各自的节点负责。

## 5. 子文档

- [tripwire-render-layer.md](tripwire-render-layer.md)：渲染组删除的源码证据、纹理布局实测、模型 UV 变化、边车与元数据解析顺序（原版边车不会作用到资源包的 PNG）、以及为什么没有可自动迁移的包内文件。

## 6. 当前实现对比

| 项 | 位置 | 现状 |
| --- | --- | --- |
| 格式节点声明 | `core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java:22` | `78` 已在 `FORMATS` 中，可解析 |
| 迁移分派 | `core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:59` | `apply` 的 if 链有 73.0/74.0/75.0 等分支，**没有 76.0/77.0/78.0 分支**，78.0 直通 |
| 单元测试 | `core/src/test/java/top/syshub/viarp/convert/` | 没有 78 的测试（也没有需要测的迁移） |
| 缺口记录 | `docs/research/migration-gaps.md` | 78.0 行状态为「不可做」 |
| 差异文档 | `docs/diff/` | 本目录（新增） |

### 6.1 结论

**完善。** 78.0 没有改变任何资源包的路径、字段、Schema 或贴图组织：没有文件失去消费者，没有必须改名/挪动/删除的旧资源，也没有旧包覆写会编译失败的着色器契约。直通即完整实现，不需要新增分支，也不需要为了「有分支」而写一个空操作或诊断告警（红线 15：迁移成功保持安静，不能用告警代替迁移）。

## 7. 完善方案

**P0：无代码改动。** 建议保持直通，理由见 §6.1。

**不做（有证据的排除）**：

1. **不给绊线纹理补边车**：原版新增的 `alpha_cutoff_bias` 只补偿 cutoff，无法恢复半透明混合；而且它是原版给自己 PNG 加的元数据，给旧包 PNG 写同样边车属于「增」（红线 13 不处理），也无法证明作者的半透明像素就是为旧 cutoff 设计的。
2. **不把 0–3 行像素复制到 4–6 行**：这会把作者没有画过的不透明副本伪造出来（红线 12）。若作者只画了 0–3 行，新版模型采样 4–6 行会让线消失，但这是不可推断的意图，不能自动改写。
3. **不删旧包覆写**：`tripwire.png`、绊线模型、`terrain.fsh` 在 78.0 都仍有消费者，删除只会让画面更差。

**可选（仅当用户要求）**：在 78.0 节点对覆写 `textures/block/tripwire.png` 的包发一条诊断告警，说明混合模式已改、半透明像素会被硬切。按红线 15 这属于「模组没有操作资源包」的场景，默认不做。