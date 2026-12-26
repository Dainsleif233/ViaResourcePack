# 格式 26：字体选项与 provider `filter` 系统（24w05b → 24w06a）

本文档是 [README](README.md) 核心结论 1 的展开：格式 26 的字体系统从「按字体 ID 整体重命名」迁移到「按选项过滤 provider」。涉及补丁文件：`Minecraft.java`、`Options.java`、`gui/font/FontManager.java`、`gui/font/FontSet.java`、`gui/font/providers/GlyphProviderDefinition.java`、`gui/font/FontOption.java`（新增）、`gui/screens/FontOptionsScreen.java`（新增）、`gui/screens/LanguageSelectScreen.java`。

## 1. 新增 `FontOption` 与 `Filter`（[补丁 :1289-1331](../../../refer/diff/25-26.patch#L1289-L1331)）

`FontOption` 是新枚举（`StringRepresentable`）：

| 枚举 | 序列化名 | 触发选项 |
| :--- | :--- | :--- |
| `UNIFORM` | `uniform` | 强制使用 Unicode 字体（`forceUnicodeFont`） |
| `JAPANESE_VARIANTS` | `jp` | 日语字形变体（新增 `japaneseGlyphVariants`，默认仅系统语言为日语时开启，[补丁 :57-88](../../../refer/diff/25-26.patch#L57-L88)） |

内嵌 `Filter(Map<FontOption, Boolean>)`：

- `CODEC = unboundedMap(FontOption, BOOL).xmap(...)`——JSON 形如 `{"uniform": true}` 或 `{"jp": false}`；只接受这两个键，未知键严格解码失败。
- `apply(Set<FontOption>)`：每一项都满足 `set.contains(key) == value` 才通过。
- `ALWAYS_PASS = Map.of()`——空 filter 恒通过（旧条目的等价语义）。
- `merge(other)`：`other` 的条目在底、`this` 的条目覆盖——字体引用（`reference`）链上**引用者的 filter 优先**（[补丁 :1213-1219](../../../refer/diff/25-26.patch#L1213-L1219)，`mergeFilters`）。

## 2. font JSON 结构：新增可选 `filter` 字段

`GlyphProviderDefinition`（[补丁 :1483-1498](../../../refer/diff/25-26.patch#L1483-L1498)）：

- `CODEC` 从普通 dispatch `Codec` 改为 `dispatchMap`（MAP_CODEC）——单个 provider 条目的 JSON **结构不变**；
- 新增 `record Conditional(GlyphProviderDefinition definition, Filter filter)`，`Conditional.CODEC` 用 `ExtraCodecs.strictOptionalField(Filter.CODEC, "filter", Filter.ALWAYS_PASS)`——`filter` 键可选，缺省恒通过；写了但解码失败则整包字体加载报错（strict 语义）；
- `FontDefinitionFile` 的 `providers` 字段相应变为 `Conditional.CODEC.listOf().fieldOf("providers")`。

旧包（格式 ≤ 25）合法的 `font/*.json` 均无 `filter` 键：

```json
{ "providers": [ { "type": "bitmap", "file": "minecraft:font/ascii.png", "height": 8, "ascent": 7, "chars": {} } ] }
```

在格式 26 解码为「每条 `Conditional` 携带 `ALWAYS_PASS`」——任何选项组合下都激活，**与旧版行为逐字节等价，无需迁移**。

新格式（可选写法）：

```json
{ "providers": [ { "type": "ttf", "file": "minecraft:font/example.ttf", "filter": { "uniform": true } } ] }
```

## 3. `default → uniform` 整体重命名机制废除

- **旧（≤ 格式 25）**：开启「强制 Unicode 字体」时 `Minecraft` 构造 `fontManager.setRenames(Map.of("default", "uniform"))`，把 `minecraft:default` 字体的实际读取重定向到 `minecraft:uniform`；旧包对 `font/default.json` 的覆写在该选项开启时**整体失效**（被 `uniform` 顶替）。
- **新（格式 26）**：`setRenames` / `getActualId` 删除；`Minecraft` 改调 `fontManager.updateOptions(this.options)`（[补丁 :16-29](../../../refer/diff/25-26.patch#L16-L29)）。原版 `default.json` 内的 Unicode provider 条目带 `filter`（如 `{"uniform": true}` / 对应变体），开启选项时只是**这些条目被过滤掉**，字体 ID 本身不变。
- **对旧资源包的影响**：覆写 `font/default.json` 的旧包在新版中：
  - 文件继续被读取（无 `filter` → `ALWAYS_PASS`），不会 404 或加载失败；
  - 强制 Unicode 开启时其 provider 依然生效（旧版会被 rename 隐藏）——行为差异对旧包是**可预测性改善**；
  - 不需要、也不应该为「追赶新机制」给旧包加 `filter`：加了反而改变语义（无 filter = 恒激活），违反「只迁移定义变更，不猜测新特性」。

## 4. 加载与热重载链路（引擎侧细节）

- `Options`：`forceUnicodeFont` 回调改调 `updateFontOptions()`；新增 `processDumpedOptions(OptionAccess)`（[补丁 :97-125](../../../refer/diff/25-26.patch#L97-L125)）把 26 个选项分组序列化（含新增 `japaneseGlyphVariants`），`dumpOptionsForReport` 改走排序的 `OptionAccess`。
- `FontManager`：`updateOptions(Options)`（[补丁 :1122-1128](../../../refer/diff/25-26.patch#L1122-L1128)）取 `getFontOptions(options)`（`forceUnicodeFont` → `UNIFORM`、`japaneseGlyphVariants` → `JAPANESE_VARIANTS`，[补丁 :1081-1092](../../../refer/diff/25-26.patch#L1081-L1092)）后对全部 `fontSets` 热重载；引用合并处按 §1 的 `merge` 规则让引用者 filter 覆盖被引用者；新增 `getFontSetCached` 单槽缓存。
- `FontSet`：`providers` 拆为 `allProviders(List<Conditional>)` + `activeProviders(List<GlyphProvider>)`，`selectProviders` 按 `filter.apply(set)` 过滤（[补丁 :1374-1417](../../../refer/diff/25-26.patch#L1374-L1417)）；`close()` 不再关闭 provider——provider 生命周期上收到 `FontManager`，支持选项切换时原位重建而不重载字体文件。
- 界面：`LanguageSelectScreen` 的强制 Unicode 按钮替换为「`options.font`」按钮，跳转新增的 `FontOptionsScreen` 字体设置子屏（强制 Unicode + 日语变体两个选项，[补丁 :1516-1532](../../../refer/diff/25-26.patch#L1516-L1532)）。界面文案由原版语言文件提供，旧包无需补键。

## 5. 迁移判定

| 场景 | 格式 26 表现 | 需要迁移？ |
| :--- | :--- | :--- |
| 旧包 `font/*.json` 无 `filter` | `ALWAYS_PASS`，任何选项下激活，与旧版一致 | 否 |
| 旧包覆写 `font/default.json` | 继续生效（含强制 Unicode 开启时，见 §3） | 否（行为差异是改善） |
| 旧包引用 `minecraft:uniform` 字体 | `uniform` 字体仍存在，未删除 | 否 |
| 新包使用 `filter` | 原版新能力，向下不兼容的严格解码仅发生在写了未知键时 | 不涉及（非旧包内容） |

结论：格式 26 的字体变更是「**新增可选扩展 + 原版内部机制重构**」，旧包合法内容零定义变更，[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java) 不设 `case 26` 处理是完整实现。
