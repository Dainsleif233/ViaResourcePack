# Format 38 → 39 源码级变更分析（24w37a → 24w38a）

> 数据来源：补丁 [refer/diff/38-39.patch](../../../refer/diff/38-39.patch)，以及同机实测的 24w37a / 24w38a 客户端 JAR（`c_24w37a.jar`、`c_24w38a.jar`）。
> 版本锚点：`ReportEnvironment.java` 的补丁 :802-803 把客户端版本串从 `"24w37a"` 改为 `"24w38a"`。

## 核心结论

1. **本边界没有任何资源包定义结构变化**：20 个补丁文件全部位于 `net/minecraft/client/**`，没有着色器、图集、模型或语言的 schema 变更；`shaders/` 148 个文件、`shaders/core/*.json` 55 个、`atlases/` 14 个在两版之间完全一致。
2. **资产增量 +98、删除 0、变更 17**。增量全部是「增」：16 色收纳袋的 48 个 item 模型与 48 张贴图、2 个未点亮火把模板、20 个语言键 → 红线 12 不处理。
3. **唯一有旧包可观察语义差异的「改」是红石火把的 lit/unlit 模板拆分**：`redstone_torch_off.json` 与 `redstone_wall_torch_off.json` 的 `parent` 从 `template_redstone_torch(_wall)` 改指新的 `template_torch_unlit` / `template_torch_wall_unlit`。旧 parent 仍存在，不会加载失败；差异只是 `shade:false`（全亮）与受光照着色。
4. **中继器/比较器的发光面重构是几何等价的**：把 `from`/`to` 按轴归一化后逐面比对，13 个含发光几何的模型的平面坐标全部相同；差异只有 UV（旧版六面共用同一 1×1 纹素 `[6,5,7,6]`，新版每面取展开立方体网的不同 1×1 纹素）与面标签的相对平面交换。
5. **没有任何文件被删除**，也没有任何旧引用变成死引用：`template_redstone_torch` 在 39 仍被 lit 模型 `redstone_torch.json` / `redstone_wall_torch.json` 引用。
6. **项目对 39 只需一处「改」**：`case 39` 把两个未点亮红石火把模型的 `parent` 指向新的 unlit 模板；其余变化按红线 12–14 无需迁移（`pack.mcmeta` 格式号本身由通用逻辑处理）。

## 1. 版本与格式跃迁事实

### 1.1 两个快照的资产与版本比对

| 项 | 24w37a | 24w38a |
|---|---|---|
| 客户端 JAR sha1 | `0b48c22e8ed722bcae66e25a03531409681e648b` | `1c9125a8dd01895780cac36de1d91d29c93600f9` |
| 客户端 JAR 大小 | 27,403,978 B | 27,508,265 B |
| `version.json` 的 `pack_version` | `{"resource": 38, "data": 53}` | `{"resource": 39, "data": 54}` |
| `world_version` | 4065 | 4066 |
| `assets/` 条目数 | 8457 | 8555 |
| `shaders/` 文件数 | 148 | 148 |
| `shaders/core/*.json` | 55 | 55 |
| `atlases/` 定义数 | 14 | 14 |
| `textures/` 文件数 | 3186 | 3234 |

### 1.2 `assets/` 逐条差分明细

| 类别 | 数量 | 明细 |
|---|---|---|
| 新增 | 98 | `models/item/` 48、`textures/item/` 48、`models/block/` 2（`template_torch_unlit.json`、`template_torch_wall_unlit.json`） |
| 删除 | 0 | — |
| 变更 | 17 | `lang/en_us.json`、`lang/deprecated.json`、15 个 `models/block/*.json` |

- 16 色收纳袋的 48 个 item 模型形如 `{"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/black_bundle"}}`，与既有的 `models/item/bundle.json` 结构一致；`bundle.json` 与 `textures/item/bundle.png` 本身仍在、未被删改。
- `lang/en_us.json` 6880 → 6900 键：新增 20（16 个 `item.minecraft.<color>_bundle` 与 4 个 `mco.*`），删除 0，修改 0。
- `lang/deprecated.json` 只有 `removed` 清单的一条内容变化，属原版自身的旧键映射表。

### 1.3 补丁的 20 个文件分组

| 分组 | 数量 | 文件 |
|---|---|---|
| 界面与交互 | 5 | `BundleMouseActions`、`GuiGraphics`、`CreativeModeInventoryScreen`、`RecipeBookComponent`、`MultiPlayerGameMode` |
| 世界创建 | 2 | `CreateWorldCallback`（新增）、`CreateWorldScreen` |
| 网络与连接 | 5 | `ClientCommonPacketListenerImpl`、`ClientConfigurationPacketListenerImpl`、`ClientHandshakePacketListenerImpl`、`ClientPacketListener`、`CommonListenerCookie` |
| 玩家与渲染 | 7 | `LocalPlayer`、`CloudRenderer`、`RenderStateShard`、`RenderType`、`SkyRenderer`、`SectionRenderDispatcher`、`EntityRenderer` |
| 版本锚点 | 1 | `ReportEnvironment` |

补丁规模：1000 行、20 个文件（19 改 + 1 新增 + 0 删除）、60 个 hunk、`+259/−189`。

## 2. 变更分类与红线 12–14 判定

### 2.1 增：16 色收纳袋（红线 12，不处理）

48 个 item 模型、48 张 `textures/item/*_bundle*.png` 与 16 个语言键都是新内容。旧包不可能含有它们，也不需要适配；原版默认资源兜底。

### 2.2 改：红石火把的 lit/unlit 模板拆分（B 类，精确原版路径）

- `template_redstone_torch.json`：2 → 7 个元素。火把主体的元素不变（仍带 `shade:false`）；原来的单个六面发光盒 `[9.5,7.5,6.5] → [6.5,10.5,9.5]`（六面统一 UV `[6,5,7,6]`）被拆成 6 张单面 quad，UV 分别为 up `[8,5,9,6]`、down `[7,5,8,6]`、south `[9,6,10,7]`、west `[6,7,7,8]`、north `[6,6,7,7]`、east `[9,7,10,8]`。
- `template_redstone_torch_wall.json`：同样的 2 → 7 拆分。
- 新增 `template_torch_unlit.json` / `template_torch_wall_unlit.json`：只有火把主体，**没有 `shade:false`**。
- `redstone_torch_off.json`：`parent` `minecraft:block/template_redstone_torch` → `minecraft:block/template_torch_unlit`。
- `redstone_wall_torch_off.json`：`parent` `minecraft:block/template_redstone_torch_wall` → `minecraft:block/template_torch_wall_unlit`。

38 的引用关系：`template_redstone_torch` 被 lit 与 unlit 共 4 个模型引用；39 只剩 lit 的 2 个。语义变化是**未点亮的红石火把从全亮改为正常受光照着色**。

### 2.3 改：中继器/比较器的发光面重构（等价重构，不迁移）

| 文件 | 元素数 38 → 39 |
|---|---|
| `comparator_on` | 6 → 16 |
| `comparator_on_subtract` | 7 → 22 |
| `comparator_subtract` | 5 → 10 |
| `repeater_{1..4}tick_on` | 5 → 15（各） |
| `repeater_{1..4}tick_on_locked` | 4 → 9（各） |

把 `from`/`to` 按轴归一化后逐个比对 `#lit` 面的平面坐标（轴、平面值、两个方向的范围）：13 个含发光几何的模型全部相等（`comparator_on` 12 面、`comparator_on_subtract` 18 面、`comparator_subtract` 6 面、8 个 repeater 各 6 或 12 面、两个火把模板各 6 面），即发光盒的空间位置没有变化。差异只有两点：UV 由六面共用同一 1×1 纹素 `[6,5,7,6]` 改为每面取展开立方体网的不同 1×1 纹素；同一平面上的面标签被交换（例如 `y=4.5` 由 `down` 变 `up`），即四边形法线方向翻转。这是原版对发光渲染的细化，不是定义结构变更；旧包覆写这些模型仍然合法可用。

### 2.4 改：语言文件（不迁移）

`lang/en_us.json` 只增键、不改不删；`lang/deprecated.json` 是原版自身的旧键映射清单。语言文件按 key 跨包合并，旧包缺新键时回退原版，无需迁移。

### 2.5 无资源语义：Java 侧

20 个文件里的其余改动（网络错误处理、丢物品节流、创造物品栏、配方书放大镜点击区、世界创建、`BufferUsage` 重命名、`OUTLINE_TARGET` 空值保护、`RenderType` 的 `sortOnUpload`、名牌的发光光照）都不改变任何资源路径、字段或 schema。详见 [java-and-render-refactors.md](java-and-render-refactors.md)。

## 3. 子文档索引

| 子文档 | 内容 |
|---|---|
| [block-models-and-bundles.md](block-models-and-bundles.md) | 红石火把 lit/unlit 拆分、中继器/比较器发光面、16 色收纳袋的证据与旧包影响 |
| [java-and-render-refactors.md](java-and-render-refactors.md) | 20 个 Java 文件的逐项归类与「无资源语义」论证 |

## 4. 迁移实现对比

项目当前状态：`PackFormatHistory.FORMATS` 含 39；`IntermediatePackUpgrades.apply` 的 switch 有 `case 18/20/21/22/24/25/29/30/33/35/36/37/38/39`（及更高节点）。`case 39` 调用 `migrateUnlitRedstoneTorchParents`。

| 变更 | 类别 | 红线 12–14 判定 | 项目实现 |
|---|---|---|---|
| 48 个收纳袋模型 + 48 张贴图 + 20 个语言键 | 增 | 不处理 | 无需实现（pass-through） |
| `template_torch_unlit` / `template_torch_wall_unlit` | 增 | 不处理 | 无需实现 |
| `redstone_torch_off` / `redstone_wall_torch_off` 的 `parent` 改写 | 改（B 类） | 可迁移 | **已实现**：`case 39` → `migrateUnlitRedstoneTorchParents` 只改原版命名空间的这两个精确路径，`parent` 仍是旧模板才写回并告警；作者已改写或自定义命名空间一律不动 |
| `template_redstone_torch(_wall)` 的发光面拆分 | 改 | 等价重构 | 无需实现 |
| 中继器/比较器发光面 | 改 | 等价重构 | 无需实现 |
| `lang/en_us.json` 增键、`deprecated.json` 清单 | 改 | 不迁移 | 无需实现 |
| 20 个 Java 文件 | 无资源语义 | 不适用 | 无需实现 |

**结论**：本边界没有删除对象（没有任何资源失去消费者、没有引用变死、没有不可迁移的文件），唯一的「改」是上面的 `parent` 改写，已由 `case 39` 实现。灭红石火把不迁移也能加载且不回归，迁移后才会贴合 39 的受光照语义。

## 5. 观察项

1. `RenderType` 的两处 `true → false` 是 `sortOnUpload` 参数（`rendertype_text_intensity` 与 `rendertype_text_see_through`），只影响上传排序，不改变着色器程序名、不改变资源定义。
2. `EntityRenderer` 的 `LightTexture.lightCoordsWithEmission(i, 2)` 只作用于名牌 see-through 的第二次绘制，与 §2.3 的发光面细化同属「发光渲染」主题，但两者都不读资源包定义。
3. 火把模板的 `shade:false` 差异是 39 唯一会让旧包覆写「看起来不一样」的点：旧包覆写 `redstone_torch_off.json` 时仍沿用全亮模板。
4. 本边界没有删除任何资源，因此不存在「无法消费即删」的对象。