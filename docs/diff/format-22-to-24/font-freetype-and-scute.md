# Format 22 → 24：FreeType 字体迁移与 `scute → turtle_scute` 资产对比

本文档记录 [`refer/diff/22-24.patch`](../../../refer/diff/22-24.patch) 中与资源包直接相关的两项实质变化：客户端字体栈从 `STB` 迁移至 `FreeType`（6 个客户端类 + `com.mojang.blaze3d.font` 配对验证），以及跨包配对的 `scute → turtle_scute` 物品改名与语言键取证，并对照剖析 [`IntermediatePackUpgrades`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L70-L74) 的 `case 24` 实现现状。

---

## 1. 字体后端与坐标重构（`STB` → `FreeType`）

### 1.1 补丁文件清单（`refer/diff/22-24.patch`）

| 类与补丁位置 | 核心变化 |
| :--- | :--- |
| [`FreeTypeUtil.java`](../../../refer/diff/22-24.patch#L457-L527)（**新增**） | 惰性初始化全局 `FT_Library`（`getLibrary()`）、`FT_Done_Library` 释放函数 `destroy()`、错误码转译 `checkError` / `describeError`，以及将像素位移乘 `64` 四舍五入为 FreeType `26.6` 定点向量的 `setVector(FT_Vector, float, float)` 与读回辅助 `x(FT_Vector)` |
| [`Minecraft.java`](../../../refer/diff/22-24.patch#L40-L46)（`L40-46`） | 客户端关闭序列 `close()` 在关闭纹理与资源管理器后调用 `FreeTypeUtil.destroy()` |
| [`TrueTypeGlyphProviderDefinition.java`](../../../refer/diff/22-24.patch#L528-L623) | 将 `STBTTFontinfo` / `STBTruetype.stbtt_InitFont` 替换为 `FT_Face` / `FreeType.FT_New_Memory_Face`；新增严格前置校验：`!"TrueType".equals(FreeType.FT_Get_Font_Format(fT_Face))` 直接抛 `"Font is not in TTF format, was ..."`，并强制执行 `FT_Select_Charmap(fT_Face, FreeType.FT_ENCODING_UNICODE)` |
| [`BitmapProvider.java`](../../../refer/diff/22-24.patch#L443-L456) | `SheetGlyphInfo` 实现覆写方法从 `getBearingY()` 改名 `getBearingTop()`，返回值从 `SheetGlyphInfo.super.getBearingY() + 7.0F - Glyph.this.ascent` 简化为 `Glyph.this.ascent` |
| [`FontTexture.java`](../../../refer/diff/22-24.patch#L396-L409) | 构建 `BakedGlyph` 时将 `sheetGlyphInfo.getUp()` / `getDown()` 改调 `getTop()` / `getBottom()` |
| [`BakedGlyph.java`](../../../refer/diff/22-24.patch#L410-L442) | `render(...)` 移除局部变量 `m = 3` 及对 `this.up` / `this.down` 减去的 `3.0F` 偏移（斜体剪切 `0.25F * this.up` 与 `0.25F * this.down` 同步使用已调整后的 `up`/`down`） |

### 1.2 `1.20.3` vs `1.20.5` `SheetGlyphInfo` 字节码交叉取证（非 TTF 提供器数学等价）

由于 `com/mojang/blaze3d/font/SheetGlyphInfo.java` 与 `TrueTypeGlyphProvider.java` 位于 `com.mojang.blaze3d` 包（不在 `net/minecraft/client/**` 补丁内），通过 `javap -c -p` 直接核对 `1.20.3`（`eof`）与 `1.20.5`（`eyd`）客户端 JAR 字节码，确认三类主要字体 Provider 的纵向坐标计算如下：

| 提供器 | `1.20.3` (`Format 22`) 计算路径 | `1.20.5` (`Format 24`) 计算路径 | 是否等价 |
| :--- | :--- | :--- | :--- |
| **`BitmapProvider`** | `getBearingY()` = `3.0F + 7.0F - ascent` = `10.0F - ascent`；`getUp()` = `getBearingY()`；`BakedGlyph.render()` = `up - 3.0F` = **`7.0F - ascent`** | `getBearingTop()` = `ascent`；`SheetGlyphInfo.getTop()` = `7.0F - getBearingTop()` = **`7.0F - ascent`**；`BakedGlyph.render()` 直接用 `this.up` | **位级等价**（含斜体剪切 `0.25F * (7 - ascent)`） |
| **`UnihexProvider`** | 继承默认 `getBearingY() = 3.0F`；`BakedGlyph.render()` = `3.0F - 3.0F` = **`0.0F`** | 继承默认 `getBearingTop() = 7.0F`；`getTop()` = `7.0F - 7.0F` = **`0.0F`** | **位级等价** |
| **`TrueTypeGlyphProvider`** | `STB` 后端：按 `hhea` 升降部缩放、`shift` 被双倍应用、经 `BakedGlyph` `- 3.0F` 后得可变基准 | `FreeType` 后端：按名义 EM（`round(size * oversample)`）缩放、`shift` 只用一次、基线固定 `7 - bitmap_top / oversample` | **不等价（且有不可无损还原反例）** |

同时核实 `1.20.5` `GlyphProviderType`（`fki`）使用 `StringRepresentable.fromEnum` 编码枚举字面量 `"bitmap"`、`"ttf"`、`"space"`、`"unihex"`、`"reference"`（不带 `minecraft:` 前缀，因此代码精确匹配 `"ttf"` 完全正确）。关于 TTF 度量公式及反例推导详见 [truetype-font-boundary.md](../../research/truetype-font-boundary.md)。

### 1.3 `ViaResourcePack` 当前实现核查（`inspectTrueTypeProviders`）

[`IntermediatePackUpgrades.inspectTrueTypeProviders`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L591-L635) 在 `case 24` 执行：
- 遍历全命名空间下所有 `assets/<ns>/font/*.json`（含 `font/include/*.json` 等子路径）；
- 遇 `"type": "ttf"` 的 provider 时发出诊断警告，包含 JSON 路径与 `providers[i]` 索引、规范化后的 `file` 资源 ID（或 `invalid resource ID`）、`size`（缺省 `11`）、`oversample`（缺省 `1`）与 `shift`（缺省 `[0,0]`）；
- 遵循 [truetype-font-boundary.md](../../research/truetype-font-boundary.md) 决策：**不改写 JSON 字段、不修改字库、不删除或重排 provider**；
- **待补充项**：[`IntermediateFormat24UpgradeTest`](../../../src/test/java/top/syshub/viarp/convert/IntermediateFormat24UpgradeTest.java) 目前尚未为 `inspectTrueTypeProviders` 编写单元测试。

---

## 2. `scute` → `turtle_scute` 物品改名与语言键取证

### 2.1 跨包证据（`1.20.3` / `1.20.5` / `26.1` JAR 实证）

`Items.SCUTE` 更名为 `Items.TURTLE_SCUTE` 发生在 `24w03a`（提交 `07a9fef3a`，[modern-pack-formats.md](../../research/modern-pack-formats.md#L178)），因定义类 `net.minecraft.world.item.Items` 位于 `net.minecraft.world` 而不在 `net/minecraft/client/**` 补丁内。在本地客户端 JAR 对比结果如下：

| 类别 | `1.20.3`（Format 22） | `1.20.5`（Format 32） | `26.1`（Format 84.0） |
| :--- | :--- | :--- | :--- |
| **纹理** | `assets/minecraft/textures/item/scute.png` | `assets/minecraft/textures/item/turtle_scute.png`（同时保留新项 `armadillo_scute.png`） | `assets/minecraft/textures/item/turtle_scute.png` |
| **物品模型** | `assets/minecraft/models/item/scute.json`（`layer0: minecraft:item/scute`） | `assets/minecraft/models/item/turtle_scute.json`（`layer0: minecraft:item/turtle_scute`） | `assets/minecraft/models/item/turtle_scute.json`（外加 `items/turtle_scute.json`） |
| **DataFixer / 注册** | `minecraft:scute` | `DataFixers`：`Rename scute item to turtle_scute`；`Items` 常量仅存 `turtle_scute` 与 `armadillo_scute` | 同左 |
| **`en_us.json` 键** | `"item.minecraft.scute": "Scute"` | `"item.minecraft.scute": "Scute"`（死键残留）<br>`"item.minecraft.turtle_scute": "Turtle Scute"`（新增，实际消费） | 同 `1.20.5`，且 **`deprecated.json` `removed` 列表正式登记 `"item.minecraft.scute"`**（与 `"block.minecraft.grass"` 同列） |

*注：同时确认 `23w51b`（Format 22）中已存在 `ArmadilloModel` / `ArmadilloRenderer` / `WolfArmorLayer`，`armadillo_scute` 的独立资产与 `item.minecraft.scute` 迁移无关。*

### 2.2 `ViaResourcePack` `case 24` 实现对比与缺口

1. **已完备部分（资产文件与模型引用）**：
   - `case 24` 调用 `renameVanillaResource(workspace, 24, "scute", "turtle_scute", false)`（[`IntermediatePackUpgrades.java#L70-L74`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L70-L74) 与 [`L151-L214`](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L151-L214)）：
     - 迁移 `assets/minecraft/textures/item/scute.png`（含成对 `.mcmeta`）→ `turtle_scute.png[.mcmeta]`；
     - 迁移 `assets/minecraft/models/item/scute.json` → `turtle_scute.json`；
     - 全命名空间扫描 `models/*.json`（不含 `models/equipment/`）与 `blockstates/*.json`，改写 `parent`、`textures[*]`、`overrides[*].model`、`elements[*].faces.*.texture` 等字段中的 `item/scute` / `minecraft:item/scute` 引用；
     - 双兼容包（目标 `turtle_scute.*` 已存在）时保护现代目标、成对删除旧文件并输出 warning，已由 [`IntermediateFormat24UpgradeTest`](../../../src/test/java/top/syshub/viarp/convert/IntermediateFormat24UpgradeTest.java) 的 2 个用例锁定。
2. **缺失部分（C 类静默失效）**：
   - **未迁移语言键 `item.minecraft.scute` → `item.minecraft.turtle_scute`**：对比相邻的 `case 22`（`renameVanillaResource(workspace, 22, "grass", "short_grass", true); migrateShortGrassLanguageKey22(workspace);`），`case 24` 漏掉了对应的语言键迁移；
   - **影响**：格式 `<= 22` 的资源包若在 `lang/*.json` 中自定义了 `"item.minecraft.scute"`（如自定义汉化、材质包专属命名），升到 `24+` 后游戏读取 `item.minecraft.turtle_scute`，作者翻译将静默失效并回退原版默认值；
   - **建议修复口径**：与 `case 22` 完全对齐——通过 `editLanguageJsons` 遍历全包 `assets/*/lang/*.json`，若存在 `item.minecraft.scute` 则删除该死键并在 `item.minecraft.turtle_scute` 缺失时写入原值（新键已存在则仅删旧键）。
