# Format 38 → 39 源码级变更分析（24w37a → 24w38a）

本文档基于反混淆源码补丁 [refer/diff/38-39.patch](../../../refer/diff/38-39.patch)（**20 个客户端类文件**：19 改 + 1 新增 + 0 删除，共 **1001 行** diff、**60** 个 hunk、**+259 / −189**），结合 `24w37a` / `24w38a` / `24w39a` 三个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目全量比对与逐文件 difflib，梳理资源包格式从 **Format 38**（`24w37a`）跃迁至 **Format 39**（`24w38a` 起）的客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：真格式边的版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w37a"` → `"24w38a"` 为锚点确认（[补丁 :802-803](../../../refer/diff/38-39.patch#L802-L803)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 38, data 53}` 与 `{resource 39, data 54}`（`world_version` `4065` → `4066`）。Format 39 的首发快照就是 24w38a。**同 pack 39 内部的 24w38a → 24w39a 变更不会提升 `pack_version`（仍为 `{resource 39, data 55}`），与真格式边性质不同，单独见 [附录 A](#附录-a24w38a--24w39a同-pack-39-内部)，不参与本边界的迁移判定。**

**核心结论**

1. **真格式边 38 → 39 在资源侧是「只增不删不改名」**：`assets/` 新增 **98** 条、删除 **0** 条，变更 **17** 条中 **2** 条是语言文件、**15** 条是方块模型的元素重排。**没有任何既有贴图或定义文件被改名或删除。**
2. **旧包的既有内容全部继续可解析** ⇒ 本边界**判定为零影响 / pass-through 即完整**，不需要任何迁移规则。
3. **新增 98 条里 96 条是红线 12 的新内容**：16 色收纳袋的三件套物品模型与对应贴图（16 × `{bundle,bundle_open_back,bundle_open_front}` = 48 个 `models/item/*.json` + 48 张 `textures/item/*.png`），外加 2 个免光照火把模板 `models/block/template_torch_unlit.json` 与 `template_torch_wall_unlit.json`。
4. **15 条模型重排是几何等价的**：把「1 个六面共用同一 `uv` 的元素」拆成「6 个单面元素、各面独立 `uv`」，包围盒不变，目的是配合 `"shade": false` 走免 AO / 免光照的 unlit 通路。旧包覆写 `template_redstone_torch` 仍然有效，视觉等价。
5. **`redstone_torch_off` / `redstone_wall_torch_off` 的父链换成了新的 unlit 模板**：这是「熄灭状态的火把改用免光照渲染」的信号，但它换的是**原版自己的**父链，旧包若覆写 `redstone_torch_off.json` 应自行决定是否跟进；不跟进只会保留旧的光照行为，不会坏图。
6. **本补丁没有任何资源路径字符串**：对 [38-39.patch](../../../refer/diff/38-39.patch) 全文 `grep` `textures/`、`sprite|blitSprite|Sprite`、`rendertype|shaders/` **均为 0 命中**；20 个文件全部是 GUI 流程、网络配置握手、渲染栈对象替换与区块调度。
7. **项目实现不需要覆盖本边界**：[IntermediatePackUpgrades](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 没有 `case 39`，而本边界的资源侧确实无需动作 ⇒ **零影响 / pass-through 即完整**，不是缺口。
8. **同 pack 39 内部（24w38a → 24w39a）另有 7 条变更**：`lang/{deprecated,en_us}.json`、`shaders/core/lightmap.fsh`（亮度量化）、4 张 `slot_highlight` PNG（其中仅 1 张真的重画）。这些是原版自身实现细节，旧包覆写同名文件仍然生效，同样属 pass-through，见附录 A。

---

## 1. 版本与格式跃迁事实（20 个文件全览）

按职责把 [refer/diff/38-39.patch](../../../refer/diff/38-39.patch) 的 **20** 个文件划分为互斥的 **4 组**（`6 + 7 + 5 + 2 = 20`），路径前缀全部是 `net/minecraft/client/`：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| GUI 与配方书 | 6 | `gui/BundleMouseActions`、`gui/GuiGraphics`、`gui/screens/inventory/CreativeModeInventoryScreen`、`gui/screens/recipebook/RecipeBookComponent`、`gui/screens/worldselection/{CreateWorldScreen,CreateWorldCallback(新)}` | 无 |
| 多人协议与连接 | 7 | `multiplayer/{ClientCommonPacketListenerImpl,ClientConfigurationPacketListenerImpl,ClientHandshakePacketListenerImpl,ClientPacketListener,CommonListenerCookie,MultiPlayerGameMode}` + `multiplayer/chat/report/ReportEnvironment` | 无 |
| 渲染栈与区块 | 5 | `renderer/{CloudRenderer,RenderStateShard,RenderType,SkyRenderer}` + `renderer/chunk/SectionRenderDispatcher` | 无 |
| 实体与玩家 | 2 | `renderer/entity/EntityRenderer`、`player/LocalPlayer` | 无 |

> 注意：**本补丁零资源路径字符串**。对一个只改 GUI/网络/渲染栈对象的补丁，这本身就是「资源语义为零」的直接证据 —— 详见 §2.4 的 `grep` 记录。

### 1.1 两个快照的资产与版本比对

| 项目 | 24w37a（format 38） | 24w38a（format 39） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `0b48c22e8ed722bcae66e25a03531409681e648b` | `1c9125a8dd01895780cac36de1d91d29c93600f9` |
| 客户端 JAR 大小 | 27403978 B | 27508265 B |
| `version.json` 的 `pack_version` | `resource 38` / `data 53`（`world_version` 4065） | `resource 39` / `data 54`（`world_version` 4066） |
| JAR 内 `assets/` 条目数 | 8457 | 8555 |
| `assets/` 新增 / 删除 / 变更 | — | **98 / 0 / 17** |
| `shaders/core` JSON 数 | 55 | 55（**零变化**） |
| `shaders/post` 链数量 | 9 | 9（**零变化**） |
| `shaders/program` 文件数 | 0 | 0 |
| `models/block/template_torch*` | 2（`template_torch` / `template_torch_wall`） | 4（新增 `_unlit` 两份） |
| `models/item/*bundle*` | 3 | 51（+48 色） |
| `lang/en_us.json` 键数 | 6880 | 6900（+20 / −0） |

> 关键：**零删除是本边界的核心事实**。JAR 全量比对里 `reml` 为空数组，意味着 38 里所有既有的贴图、模型、图集、着色器在 39 中全部仍然存在且同名。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 98（2） | `models/block/template_torch_unlit.json`、`models/block/template_torch_wall_unlit.json` | 免光照火把模板（§2.2） |
| 新增 98（48） | `models/item/<color>_bundle.json`、`<color>_bundle_open_back.json`、`<color>_bundle_open_front.json` | 16 色 × 3 件，红线 12（§2.3） |
| 新增 98（48） | `textures/item/<color>_bundle.png`、`<color>_bundle_open_back.png`、`<color>_bundle_open_front.png` | 同上，配套贴图 |
| 变更 17（2） | `lang/deprecated.json`、`lang/en_us.json` | 键数 6880 → 6900，无资源语义 |
| 变更 17（2） | `models/block/template_redstone_torch.json`（+43 / −7）、`template_redstone_torch_wall.json`（+49 / −8） | 元素重排（§2.1） |
| 变更 17（2） | `models/block/{redstone_torch_off,redstone_wall_torch_off}.json` | 父链改指向 `_unlit` 模板（§2.2） |
| 变更 17（11） | `models/block/{comparator_on,comparator_on_subtract,comparator_subtract,repeater_1tick_on,repeater_1tick_on_locked,repeater_2tick_on,repeater_2tick_on_locked,repeater_3tick_on,repeater_3tick_on_locked,repeater_4tick_on,repeater_4tick_on_locked}.json` | 同批元素重排（§2.1） |

> 16 色集合：`black` `blue` `brown` `cyan` `gray` `green` `light_blue` `light_gray` `lime` `magenta` `orange` `pink` `purple` `red` `white` `yellow`。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类（形式）：15 个方块模型的元素重排 —— 几何等价

`template_redstone_torch.json` 在 38 → 39 之间把尾部一个元素从「一个盒子、六面共用 `uv [6,5,7,6]`」改成「6 个单面元素、各面独立 `uv`」：

| 面 | `uv` | `from` → `to` |
| :--- | :--- | :--- |
| `up` | `[8,5,9,6]` | `[6.5,7.5,6.5]` → `[9.5,7.5,9.5]` |
| `down` | `[7,5,8,6]` | `[6.5,10.5,6.5]` → `[9.5,10.5,9.5]` |
| `south` | `[9,6,10,7]` | `[6.5,7.5,6.5]` → `[9.5,10.5,6.5]` |
| `west` | `[6,7,7,8]` | `[9.5,7.5,6.5]` → `[9.5,10.5,9.5]` |
| `north` | `[6,6,7,7]` | `[6.5,7.5,9.5]` → `[9.5,10.5,9.5]` |
| `east` | `[9,7,10,8]` | `[6.5,7.5,6.5]` → `[6.5,10.5,9.5]` |

六个元素全部带 `"shade": false`。`template_redstone_torch_wall.json` 做同样的 1 → 6 拆分，但每个元素额外带 `"rotation": { "origin": [ 0, 3.5, 8 ], "axis": "z", "angle": -22.5 }`，`uv` 全为 `[6,5,7,6]`。`comparator_*.json` 与 `repeater_*tick_on*.json` 是同一批处理（最多 `+96 / −24`）。

**为什么等价**：拆分前后包围盒完全一致，六个面的空间位置与朝向一一对应；区别只在于「六面共用一格 UV」变成「每面一格 UV」，从而可以给每面单独写 `shade: false`。这是为 unlit 通路做的准备，不是 UV 重新映射。

**判定：零影响 / pass-through 即完整。** 旧包覆写 `template_redstone_torch` 时抄的旧元素结构仍能正确渲染；旧包从原版父链继承时，39 的模板已换新，但它换的是原版自己的文件。

### 2.2 红线 12 + 新模板：`_unlit` 两份与两处父链切换

39 新增两个免光照模板：

| 文件 | 关键内容 |
| :--- | :--- |
| `models/block/template_torch_unlit.json` | `"ambientocclusion": false`，`textures.particle` = `"#torch"`，单元素 `from [7,0,7]` → `to [9,10,9]`，`down` 面 `{ "uv": [ 7, 13, 9, 15 ], "texture": "#torch", "cullface": "down" }` |
| `models/block/template_torch_wall_unlit.json` | 无 `cullface`，单元素 `from [-1,3.5,7]` → `to [1,13.5,9]`，`rotation` `origin [0,3.5,8]` / `axis z` / `angle -22.5` |

同时两处父链改向：

- `models/block/redstone_torch_off.json`：`"minecraft:block/template_redstone_torch"` → `"minecraft:block/template_torch_unlit"`
- `models/block/redstone_wall_torch_off.json`：`"minecraft:block/template_redstone_torch_wall"` → `"minecraft:block/template_torch_wall_unlit"`

**判定：两个模板属红线 12 的新增内容，不迁移。** 两处父链切换是原版对自己文件的重定向，旧包若**也**覆写了 `redstone_torch_off.json`，那份覆写仍然生效（只是仍按旧模板渲染、仍受光照）；旧包若**没有**覆写，则自动获得 39 的新行为。

### 2.3 红线 12：16 色收纳袋的 96 个新文件

24w38a 给收纳袋补上 16 种染色变体，每种 3 件物品模型 + 3 张贴图（`bundle` / `bundle_open_back` / `bundle_open_front`）。这些模型与贴图在 38 及更早版本中**完全不存在**，旧资源包不可能持有同名文件。

**判定：属红线 12 的「新版本新增内容」，不迁移、不合成。** 若旧包自己画过同名文件（例如仿制染色收纳袋），39 起它会被消费 —— pass-through 即正确。

### 2.4 零影响（其余 18 个文件 / 语言文件）

对 [38-39.patch](../../../refer/diff/38-39.patch) 全文执行 `grep -n` 的结果：`textures/`、`sprite|blitSprite|Sprite`、`rendertype|shaders/` **全部 0 命中**。

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| 收纳袋判定改用标签 | `gui/BundleMouseActions.java`（[:22](../../../refer/diff/38-39.patch#L22)：`-return slot.getItem().is(Items.BUNDLE);` → `+return slot.getItem().is(ItemTags.BUNDLES);`） | 改用物品标签，不涉及任何资源路径（染色收纳袋因此自动获得鼠标交互） |
| 新增 `CreateWorldCallback` 函数式接口 | `gui/screens/worldselection/CreateWorldCallback.java`（[:392](../../../refer/diff/38-39.patch#L392) 起，`:394` 的 `@@ -0,0 +1,14 @@`） | 世界创建流程的代码组织，与资源包无关 |
| `VertexBuffer` 构造参数换枚举 | `renderer/{CloudRenderer,SkyRenderer,RenderType}.java`（[:869-870](../../../refer/diff/38-39.patch#L869-L870)、`:940-941`、`:949-950`、`:958-959`、`:984-985` 五处 `new VertexBuffer(Usage.STATIC)` → `new VertexBuffer(BufferUsage.STATIC_WRITE)`） | 缓冲区用量枚举改名，纯 Java 侧 |
| 文本渲染栈状态重组 | `renderer/RenderType.java`（[:907](../../../refer/diff/38-39.patch#L907) 的 `RENDERTYPE_TEXT_INTENSITY_SHADER`、[:916](../../../refer/diff/38-39.patch#L916) 的 `RENDERTYPE_TEXT_SEE_THROUGH_SHADER` 的 `CompositeState` 组装） | 用户内置 `RenderStateShard` 的组装方式，不开放给资源包 |
| 网络配置握手拆分 | `multiplayer/{ClientConfigurationPacketListenerImpl,ClientCommonPacketListenerImpl,CommonListenerCookie}.java` | 与资源包无关 |
| 区块调度与实体渲染器接口 | `renderer/chunk/SectionRenderDispatcher.java`、`renderer/entity/EntityRenderer.java`、`player/LocalPlayer.java` | 接口收敛 |
| 语言文件 | `lang/{deprecated,en_us}.json`（6880 → 6900 键） | 新增键属新内容，旧包的语言覆写按键合并，不受影响 |

---

## 3. 子文档索引

本边界资源侧只有「新增内容 + 几何等价重排」，没有需要展开的子主题。

| 子文档 | 覆盖内容 |
| :--- | :--- |
| — | 本边界无子文档 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| 16 色收纳袋 96 个新文件 | 否（红线 12） | 无需实现 | **零影响 / pass-through 即完整** |
| 2 个 `_unlit` 模板新增 | 否（红线 12） | 无需实现 | **零影响 / pass-through 即完整** |
| 15 个方块模型元素重排 | 否（几何等价） | 无需实现 | **零影响 / pass-through 即完整** |
| 2 处父链改向 `_unlit` | 否（原版自身重定向） | 无需实现 | **零影响 / pass-through 即完整** |
| 语言文件 +20 键 | 否（新内容） | 无需实现 | **零影响 / pass-through 即完整** |

### 4.1 为什么「无 `case 39`」在这里是正确的而不是缺口

[IntermediatePackUpgrades.apply](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L60) 以 `case 36`、`case 37`、`case 44` 等节点逐格推进，**没有 `case 39`**。与本仓库其它边界的判定方式一致：缺 `case` 只有在「目标版本已无消费者 / 定义方式改变」时才构成缺口；本边界的资产差分是 98 增 / 0 删 / 0 改名，旧包的任何文件在 39 中都仍有同名对应物，**不存在需要重写或搬运的既有内容** ⇒ 无 `case 39` 即为完整实现。

### 4.2 判断依据的可靠性说明

- 「零删除」来自 JAR 全量条目比对（`reml` 数组为空），不是抽样。
- 「几何等价」来自逐元素 `difflib`：拆分前后包围盒逐字段相同，只有 `uv` 与 `shade` 变化。
- 「零资源路径字符串」来自对补丁全文的三组 `grep`，命中数为 0。

---

## 5. 观察项

1. **`shade: false` 的出现频率值得留意**：39 这一批 15 个模型全部给元素加了 `shade: false`，这是「免 AO/免光照」在模型层的开关。旧包若在自己的自定义模型里也写 `shade: false`，从 39 起语义不变（该字段古已有之），不必担心。
2. **`redstone_torch_off` 的父链切换会改变观感**：39 起熄灭的红石火把不再受环境光影响，看起来更「亮」。这不是资源定义变更，旧包无法也不需要通过迁移对抗。
3. **`template_torch_unlit.json` 的 `textures.particle` 写的是 `"#torch"`**：若旧包继承它，必须自己提供 `torch` 槽位，否则粒子贴图取不到。
4. **本边界没有任何 39 节点的单元测试**：`src/test/java/top/syshub/viarp/convert/` 下最新的 Intermediate 测试是 [IntermediateFormat37UpgradeTest](../../../src/test/java/top/syshub/viarp/convert/IntermediateFormat37UpgradeTest.java)。由于本边界无迁移动作，缺测试属可接受，但若未来引入 `case 39`，应先补用例。

---

## 附录 A：24w38a → 24w39a（同 pack 39 内部）

24w38a 与 24w39a 的 `pack_version` 都是 `{resource 39, data 54→55}`，**没有跨越 Format 39 → 40 的格式边**（Format 40 要到 24w40a 才出现）。这一格内的资产变化是「同 pack 内部打磨」，不参与任何迁移判定，列出备查：

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 新增 / 删除 | **0 / 0** | 8555 → 8555 条，条目数完全不变 |
| 变更 7（1） | `shaders/core/lightmap.fsh` | 见下 |
| 变更 7（1） | `textures/gui/sprites/container/slot_highlight_back.png` | 96 B → 107 B（重画） |
| 变更 7（2） | `textures/gui/sprites/container/{slot_highlight_front,bundle/slot_highlight_back,bundle/slot_highlight_front}.png` | 字节未变（仅被列入比对差异） |
| 变更 7（2） | `lang/deprecated.json`、`lang/en_us.json` | 6900 → 6916 键（+18 / −2） |

`lightmap.fsh` 的差异只有两行，都是把「连续插值」改成「16 级量化」：

```
-    float block_brightness = get_brightness(texCoord.x) * BlockFactor;
+    float block_brightness = get_brightness(floor(texCoord.x * 16) / 15) * BlockFactor;
```

（`sky_brightness` 那一行同型，`texCoord.y`；文件 2022 B → 2056 B。）

**判定：pass-through 即完整。** 这是原版对光照贴图采样精度的自身修正，不是 ABI 变更；旧包若覆写 `shaders/core/lightmap.fsh`，它的自定义实现照旧生效，无需迁移，也无法被「补齐」——那份文件的内容本来就由作者完全接管。

`slot_highlight` 的 4 张图只有 `container/slot_highlight_back.png` 真的重画（96 B → 107 B），路径未变 ⇒ 旧包不存在同名文件（37 才新增），无迁移影响。
