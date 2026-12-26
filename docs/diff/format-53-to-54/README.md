# Format 53 → 54 源码级变更分析（25w09b → 25w10a）

> 依据 `refer/diff/53-54.patch`：8 文件 = 8 修改（全部 `net/minecraft/client/**`），0 新增、0 删除，+18/−15。
> 版本锚点：`ReportEnvironment.java` 补丁 :43-44「25w09b」→「25w10a」。
> 快照比对：25w09b 客户端 JAR sha1 `16f8aa72c49cbe0ac8e79d54438bf7c36fba0e9b`（28,902,702 B，`{resource 53, data 69}`，world 4318）→ 25w10a sha1 `77fd403d0e8e091571f914891ec359db196a4252`（28,912,878 B，`{resource 54, data 70}`，world 4319）。format 53 在 25w08a 就已生效，25w09b 仍是 53；54 首发于 25w10a。

## 核心结论

1. **唯一资源语义变化是光效贴图改名**：`textures/misc/enchanted_glint_entity.png` → `enchanted_glint_armor.png`（含 `.mcmeta`）。新旧 PNG 与两份边车**逐字节相同**（PNG sha1 `fb31ac130cc8a5c09bfe6fbb0ac3987c2805ebd6`，6984 B；`.mcmeta` 都是 `{"texture":{"blur":true}}`）⇒ **挪**（红线 13）。
2. **光效路由被拆分**：53 时物品光效与盔甲光效都用 `ENCHANTED_GLINT_ENTITY`；54 起盔甲光效用改名后的 armor 图（新 `ARMOR_ENTITY_GLINT_TEXTURING`，缩放仍 0.16），物品光效改用早已存在的 `enchanted_glint_item.png`，且 `ENTITY_GLINT_TEXTURING` 的缩放由 0.16 改为 0.5。
3. `post_effect/blur.json` 第 5 个 pass 补上 `Radius` float uniform（原版修正）：旧覆写缺它时行为与 53 完全一致，**不会加载失败**。
4. 牛模型几何微调（角/前腿 z 偏移、幼体变换参数）并同步补画三张牛贴图的 21 个可见像素；`sheep_wool.png` 提亮 19 像素；5 张测试方块贴图整体重绘；语言 +7 键。全部**路径、画布尺寸与 UV 布局不变**，作者覆写仍然有效，无需迁移。
5. 项目已实现第 1 条（`case 54`）；第 2 条物品侧的美术分流与第 3 条未处理，但两者都不是加载失败项。冲突策略与红线 13 不完全一致，见 §4。

## 1 版本跃迁与文件分组

补丁全部位于 `net/minecraft/client/**`，按目录互斥分组：

| 分组 | 数量 | 文件（numstat +/−） |
|---|---|---|
| `model/` | 1 | CowModel（5/5） |
| `renderer/`（含 `entity/`） | 6 | CubeMap（1/1）、LightTexture（1/1）、PostPass（1/1）、RenderStateShard（5/2）、RenderType（3/3）、entity/ItemRenderer（1/1） |
| `multiplayer/chat/report/` | 1 | ReportEnvironment（1/1） |

合计 1+6+1 = 8 个文件，+18/−15。

补丁内定位（行号为 `refer/diff/53-54.patch` 行号）：

| 文件 | 补丁行 | 要点 |
|---|---|---|
| CowModel | :1-35 | 幼体变换 `BabyModelTransform(false, 10.0F, 4.0F, Set.of("head"))` → `(false, 8.0F, 6.0F, ...)`；角 `-4.0F` → `-5.0F`；前腿 `-6.0F` → `-5.0F` |
| ReportEnvironment | :36-47 | 版本串 25w09b → 25w10a |
| CubeMap | :48-59 | 索引缓冲 `getBuffer(6)` → `getBuffer(36)` |
| LightTexture | :60-71 | `getQuadVertexBuffer(() -> "Light texture vertex buffer")` → `getQuadVertexBuffer()` |
| PostPass | :72-83 | `getQuadVertexBuffer(() -> "Post pass vertex buffer")` → `getQuadVertexBuffer()` |
| RenderStateShard | :84-103 | `ENTITY_GLINT_TEXTURING` 0.16→0.5；新增 `ARMOR_ENTITY_GLINT_TEXTURING`（0.16）；lambda 改方法引用 |
| RenderType | :104-126 | 盔甲光效：entity 图 + entity texturing → armor 图 + armor texturing；物品光效：entity 图 → item 图 |
| ItemRenderer | :127-137 | 常量 `ENCHANTED_GLINT_ENTITY` 改名 `ENCHANTED_GLINT_ARMOR` |

### 1.1 快照与资产差分

用两个官方客户端 JAR 对 `assets/**` 逐条目 sha1 比对：

- 条目 9581 → 9581：**新增 2 / 删除 2 / 变更 11**。
- 新增 2：`textures/misc/enchanted_glint_armor.png`（6984 B）、`enchanted_glint_armor.png.mcmeta`（40 B）。
- 删除 2：`textures/misc/enchanted_glint_entity.png`（6984 B）、`enchanted_glint_entity.png.mcmeta`（40 B）；与新增逐字节相同。
- 变更 11：

| 资源 | 字节 | 变化 |
|---|---|---|
| `lang/en_us.json` | 452,667 → 453,175 | 键 7153 → 7160（+7 / −0 / 改值 0）：`block.minecraft.tnt.disabled`、`gamerule.tntExplodes`、`snbt.parser.expected_number_or_boolean`、`snbt.parser.expected_string_uuid`、`snbt.parser.infinity_not_allowed`、`snbt.parser.invalid_codepoint`、`snbt.parser.no_such_operation` |
| `post_effect/blur.json` | 3,949 → 4,056 | 第 5 个 pass（output `swap`）的 uniforms 追加 `{"name":"Radius","type":"float"}`；其余 5 个 pass 本来就有 |
| `textures/block/test_block_accept.png` | 620 → 253 | 16×16 整体重绘（255 像素变） |
| `textures/block/test_block_fail.png` | 748 → 253 | 16×16 整体重绘（256 像素变） |
| `textures/block/test_block_log.png` | 698 → 253 | 16×16 整体重绘（256 像素变） |
| `textures/block/test_block_start.png` | 755 → 260 | 16×16 整体重绘（256 像素变） |
| `textures/block/test_instance_block.png` | 645 → 244 | 16×16 整体重绘（256 像素变） |
| `textures/entity/cow/brown_mooshroom.png` | 828 → 829 | 64×64，21 个可见像素变化 |
| `textures/entity/cow/red_mooshroom.png` | 859 → 861 | 64×64，21 个可见像素变化 |
| `textures/entity/cow/temperate_cow.png` | 868 → 933 | 64×64，21 个可见像素变化 + 193 个 `alpha=0` 的 RGB 残值 |
| `textures/entity/sheep/sheep_wool.png` | 417 → 414 | 64×32，19 个可见像素提亮 |

- 三张牛贴图的 21 个可见差异位于**同一组坐标**，bbox 都是 x 0–15、y 16–36（角与前腿区域），与 CowModel 的几何移动对应；画布仍 64×64。
- `sheep_wool.png` 的 19 个差异 bbox 为 x 28–55、y 11–29，全部是把灰阶调亮（如 `(212,212,212)` → `(255,255,255)`），画布仍 64×32。
- `data/**`（结构 NBT 内嵌 DataVersion、tags 等）与全部 `.class` 也大量变化，属数据包和混淆重排，不在资源包迁移范围。

## 2 变更分类与红线 12–14 判定

### 2.1 光效贴图改名（挪）

- 53 时 `ItemRenderer.ENCHANTED_GLINT_ENTITY` 同时被盔甲实体光效和物品光效的 `RenderType` 引用；54 把常量改名为 `ENCHANTED_GLINT_ARMOR` 并只给盔甲用，物品改用 `ENCHANTED_GLINT_ITEM`。
- 新旧文件字节相同 ⇒ 按红线 13「挪」：目标处已有文件时删旧、不得覆盖。
- 历史背景：格式 13 曾把 `misc/enchanted_item_glint.png` 复制成 ``enchanted_glint_{item,entity}.png``（[ClassicPackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java):525-541），格式 35 删掉了失去挂载对象的 `enchanted_item_glint.png.mcmeta`（[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java):1527-1529）。

### 2.2 光效路由与 UV 缩放（改）

- 盔甲光效：贴图 armor，texturing 换成 `ARMOR_ENTITY_GLINT_TEXTURING`（`setupGlintTexturing(0.16F)`，与旧值相同）。
- 物品光效：贴图 item，texturing 仍是 `ENTITY_GLINT_TEXTURING` 但缩放 0.16 → 0.5。
- 这是代码层的贴图选择与 UV 缩放，不是资源字段；覆写的贴图本身不需要改。53 时只有 entity 图的包，在 54 后物品光效会失去作者美术；迁移把旧 entity 图复制到 item 路径（item 已有作者图时保留）。

### 2.3 `post_effect/blur.json`（改，非破坏）

- 只补了第 5 个 pass 的 `Radius` 声明。该 uniform 本来就没有 `values`（运行时注入），旧覆写缺它时的行为与 53 完全相同，不会编译或加载失败。
- 判定：可以不改；若追求与原版一致，可在精确匹配旧结构时补上，但这是对作者文件的额外改动，红线 13 并不强制。

### 2.4 牛模型几何与牛贴图（改，无需迁移）

- `CowModel` 只移动盒子位置（角 z −4→−5、前腿 z −6→−5）并调整幼体变换参数；`texOffs` 与盒子尺寸都没变 ⇒ 每个面的 UV 映射不变。
- 三张牛贴图的变化正是这些区域的原版补画；作者覆写的牛贴图仍按原 UV 采样，是否补画由作者决定。

### 2.5 羊羊毛与测试方块贴图（改，无需迁移）

- `sheep_wool.png`：画布、路径不变，只是原版提亮。
- 5 张测试方块贴图：16×16 画布与路径不变，整体重绘；它们是开发测试内容，作者覆写仍按路径生效。
- 判定：均无格式语义变化，迁移不应改动作者美术。

### 2.6 语言键（增）

- 7 个新键全是 TNT 游戏规则与 SNBT 解析器提示，旧包不存在这些键；红线 12 不补齐。

### 2.7 零迁移项

| 变化 | 原因 |
|---|---|
| `ReportEnvironment` 版本串 | 仅上报用的客户端版本 |
| `CubeMap` 索引 6→36 | 渲染实现修正（立方体 6 个面需要 36 个索引） |
| `LightTexture` / `PostPass` 的 `getQuadVertexBuffer()` | 纯 Java API 重载变化 |
| `RenderStateShard` lambda → 方法引用 | 等价重构 |

## 3 子文档索引

无子文档：本边界只有一个资源语义变化（光效改名），全部证据已在本页 §1.1 与 §2。

## 4 迁移实现对比

`PackFormatHistory.FORMATS` 已含 54；[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java):235-239 的 `case 54`：

```java
case 54:
    moveTexturePairs(workspace, 54, new String[][] {
            { "misc/enchanted_glint_entity", "misc/enchanted_glint_armor" }
    });
    break;
```

| 差异 | 类别 | 能否迁移 | 项目实现 |
|---|---|---|---|
| `enchanted_glint_entity` → `enchanted_glint_armor`（PNG + mcmeta） | 挪 | 能（字节相同） | 已实现：`moveTexturePairs` 成对移动 |
| 物品光效改用 `enchanted_glint_item.png` | 改 | 能 | 已实现：item 路径空闲时复制旧 entity 图（含 `.mcmeta`）；作者已有 item 图则保留 |
| `blur.json` 补 `Radius` | 改 | 可选 | 未处理（不破坏，旧行为一致） |
| 牛/羊/测试方块贴图美术更新 | 改 | 不需要 | 无需迁移 |
| 7 个语言键 | 增 | 不需要 | 无需迁移（红线 12） |

### 4.1 结论

- 唯一必需的资源迁移（光效改名）已实现，PNG 与 `.mcmeta` 成对处理。
- 冲突策略已按红线 13 改为 `discardOnCollision=true`：目标已有 armor 图（含 sidecar）时删除旧 entity 图并告警，不再抛 `Pack migration texture/sidecar collision` / `Pack migration path collision` 中止整包升级。
- 已补 [IntermediateFormat54UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat54UpgradeTest.java)（5 个用例：成对移动、目标占用时删旧、item 缺失时复制、item 已有作者图时保留、item 只有 sidecar 时不混合）。
- `docs/research/migration-gaps.md` 已补 54 行；此前光效改名只记在 48 行里（该行同时描述 `case 48` 与 `case 54`）。

## 5 观察项

1. 旧 entity 光效图在 53 同时服务物品与盔甲；54 拆分后迁移把旧图复制到 item（仅当 item 路径完全空闲），避免物品失去作者美术；作者已提供的 item 图不覆盖。UV 缩放 0.16→0.5 会让同一张图在物品上更密，属原版参数变化，迁移无法等价还原。
2. `blur.json` 的 `Radius` 是动态 uniform（无 `values`），旧覆写保持不变也不会失败；若以后统一处理 `post_effect` 的 `uniforms`，可顺手补。
3. format 53 横跨 25w08a 与 25w09b 两个快照，本文只按补丁基准 25w09b → 25w10a 比对；25w08a → 25w09b 之间的资源变化不在本边界范围。
4. 测试方块贴图是开发测试内容，整体重绘不构成迁移契约。
