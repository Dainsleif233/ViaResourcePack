# TTF `shift` 取值范围：31 → 32 的唯一资源包语义变化

本文件是 [format-31-to-32](README.md) 的子文档，专讲 `TrueTypeGlyphProviderDefinition.Shift.CODEC` 的边界从 `[-100, 100]` 放宽到 `[-512, 512]` 这件事：证据链（字节码 + 官方公告 + 本地源码）、`shift` 在目标版本的实际消费方式、越界后的确切后果，以及为什么这个方向的改动**不产生任何迁移职责**。

---

## 1. 变化的精确定位

[refer/diff/31-32.patch](../../../refer/diff/31-32.patch) 的全部相关改动只有一行（[补丁 :29-37](../../../refer/diff/31-32.patch#L29-L37)）：

| 项 | 格式 31（1.20.5-pre3） | 格式 32（1.20.5-pre4） |
| :--- | :--- | :--- |
| 源码 | `Codec.floatRange(-100.0F, 100.0F)` | `Codec.floatRange(-512.0F, 512.0F)` |
| 类型 | `.listOf()` → `Util.fixedSize(list, 2)` → `Shift(x, y)` | **完全相同** |
| 字段 | `file` / `size` / `oversample` / `shift` / `skip` | **一字未动** |
| 缺省值 | `size: 11.0`、`oversample: 1.0`、`shift: [0,0]`、`skip: ""` | **相同** |
| 有效 `shift` 范围 | 每个分量 `[-100, 100]` | 每个分量 `[-512, 512]` |

`Shift` 仍然是「两个 float 的定长列表」，JSON 形状 `"shift": [x, y]` 没有变化；变的只是**校验边界**。

---

## 2. 四代边界的字节码证据

反混淆补丁只能看到 31 → 32 这一次；为了判断「这次到底是收紧还是放宽」，需要把 1.20.5 开发周期内的三次改动都定位到具体 JAR。方法是从官方 `version_manifest_v2.json` 取各版本的 client JAR，按类文件里的特有字符串 `Font is not in TTF format, was ` 定位 `TrueTypeGlyphProviderDefinition`，再取其内部类 `Shift` 的 `javap -p -c` 输出：

| 版本 | `pack_version.resource` | TTF 定义类 | `<clinit>` 里的 `shift` 构造 | 有效范围 |
| :--- | :--- | :--- | :--- | :--- |
| `24w13a` / `1.20.5-pre1` | 31 | `fke` / 内部类 `fke$a` | `Codec.FLOAT.listOf().comapFlatMap(...)`（**无 `floatRange` 调用**） | 无显式边界 |
| `1.20.5-pre2` | 31 | `fkh` / `fkh$a` | `ldc -100.0f` / `ldc 100.0f` → `Codec.floatRange` | `[-100, 100]` |
| `1.20.5-pre3` | 31 | `fki` / `fki$a` | 同上（`ldc -100.0f` / `ldc 100.0f`） | `[-100, 100]` |
| **`1.20.5-pre4`** | **32** | `fkj` / `fkj$a` | `ldc -512.0f` / `ldc 512.0f` | **`[-512, 512]`** |

`fki$a` 与 `fkj$a` 反编译后除常量池索引与混淆短名外**逐条指令一致**（各 312 行 `javap` 输出，对齐后仅两处 `ldc` 浮点常量不同）——这就是本边界全部的语义差异。

`pack_version` 直接取自两个 JAR 内的 `version.json`：

| 版本 | `resource` | `data` | `world_version` | `build_time` |
| :--- | :--- | :--- | :--- | :--- |
| 1.20.5-pre3 | **31** | 41 | 3831 | 2024-04-16T11:54:32+00:00 |
| 1.20.5-pre4 | **32** | 41 | 3832 | 2024-04-17T11:52:58+00:00 |

---

## 3. `shift` 在目标版本怎么被消费（26.4 源码）

`src/net/minecraft/client/gui/font/providers/TrueTypeGlyphProviderDefinition.java:100` 定义：

    public static final Codec<Shift> CODEC = Codec.floatRange(-512.0f, 512.0f).listOf().comapFlatMap(...)

它被 `CODEC`（:47）以 `Shift.CODEC.optionalFieldOf("shift", Shift.NONE)` 引用，缺省即 `[0, 0]`。值最终传进 `src/com/mojang/blaze3d/font/TrueTypeGlyphProvider.java:51-64`：

    int pixelsPerEm = Math.round(size * oversample);            // :57
    FreeType.FT_Set_Pixel_Sizes(face, pixelsPerEm, pixelsPerEm); // :58
    float transformX = shiftX * oversample;                      // :59
    float transformY = -shiftY * oversample;                     // :60
    FT_Vector vector = FreeTypeUtil.setVector(..., transformX, transformY); // :63
    FreeType.FT_Set_Transform(face, null, vector);               // :64

三点结论：

1. `shift` 是**平移**，不是缩放：它不改变字形度量，只把整个字面框在 `FreeType` 的变换矩阵里整体挪位；
2. `shift` 的量纲会被 `oversample` 放大（`transformX = shiftX * oversample`），所以 `512` 的边界在 `oversample: 2` 时对应 1024 像素位移；
3. `y` 分量取负（`-shiftY`），因为屏幕坐标 y 向下。这不是本边界的变化，24w03a 换 `FreeType` 时就是这样。

---

## 4. 为什么「放宽」不产生迁移职责

### 4.1 集合是包含关系

设格式 31 的合法值集合为 `S31 = {s | -100 <= s.x <= 100 and -100 <= s.y <= 100}`，格式 32 为 `S32 = {s | -512 <= s.x <= 512 and -512 <= s.y <= 512}`。显然 `S31 是 S32 的真子集`。

迁移职责的定义（红线 12）是「旧包**既有内容**在新版本中**定义方式**发生变化时的等价适配」。这里：

- **在 31 合法的每一个包**：在 32 依然合法，文件一个字节都不用改 —— 迁移函数应当是恒等映射，也就是「不做」；
- **在 31 非法的包**：它本来就已经在 31 被拒了，不属于「旧版合法、新版需要适配」的情形。

### 4.2 一个具体反例：`shift: [0, 400]`

| 阶段 | 加载结果 |
| :--- | :--- |
| 格式 24（24w03a 起，`Codec.FLOAT` 无边界） | 合法，按 `[0, 400]` 平移 |
| 格式 31（1.20.5-pre3，`[-100,100]`） | **整份 `font/*.json` 被跳过**（日志 `Unable to load font ...`），回退到同名字体的其他来源 |
| 格式 32（1.20.5-pre4，`[-512,512]`） | 合法，按 `[0, 400]` 平移（与 24 一致） |

这类包正是「格式号跨过 31 时会被静默跳过」的受害者。它说明两件事：

1. **绝对不能在节点 31 上做钳制**（把 `400` 改成 `100`）：那是永久性改写，等到 32 恢复宽容时已经改坏了，且不可逆；
2. **节点 31 也不该「越界就删定义」**：同理，31 的严格只是中间版本的临时收紧，最终目标版本是宽容的。

项目当前在 31 与 32 上都不碰 `font/*.json`，因此从 30 一路升到 32 的包会**原样保留**作者的 `shift`，在最终版上正确加载 —— 这是正确行为。

---

## 5. 越界时的确切容错链（26.4 逐层核对）

| 层 | 位置 | 行为 |
| :--- | :--- | :--- |
| 单文件 | `gui/font/FontManager.java:241-265`（`loadResourceStack`，日志 :261） | 对**每份** `font/*.json` 单独 `try/catch`：`FontDefinitionFile.CODEC.parse(...).getOrThrow(JsonParseException::new)` 抛错 → `LOGGER.warn("Unable to load font '{}' in {} in resourcepack: '{}'")` → 跳过该文件 |
| 提供器 | `gui/font/FontManager.java:164-174`（`safeLoad`） | 单个 provider 加载抛异常 → `LOGGER.warn("Failed to load builder {}, rejecting")` → 只丢该 provider |
| 字体集 | `gui/font/FontManager.java:224-227`（抛错在 :226） | 只有当 `default` 字体**一个** provider 都没剩下时才 `throw new IllegalStateException("Default font failed to load")` |
| 读取兜底 | `gui/font/FontManager.java:275-277`（`getFontSetRaw`） | 未知字体 id 返回 `this.missingFontSet` |

关键点：**越界只会让「作者的那份字体定义」整段失效并回退原版，不会拒包、不会崩游戏**。这正是「不静默钳制」的依据——回退保留了原版外观，钳制则永久改变了作者的字形位置。

---

## 6. 与既有资料的口径对照

| 资料 | 说法 | 与本文的关系 |
| :--- | :--- | :--- |
| [resource-pack-versions/02.md](../../research/resource-pack-versions/02.md#L135-L141) | 「TTF 字形提供器中的 `shift` 现在被限制在 `[-512;512]`」 | 官方口径描述的是「加上了上限」；本区间的**实际方向**是从 pre3 的 `[-100,100]` 放宽，两者不冲突，但判断迁移职责必须以 pre3 → pre4 的方向为准 |
| [resource-pack-versions/02.md §1](../../research/resource-pack-versions/02.md#L9) | 24 / 26 / 32 三次调整 TTF：`shift` 不再双倍应用、EM 缩放、最后限死范围 | 与本文的四代边界表一致（24 是引擎换后端、32 是边界调整） |
| [migration-gaps.md](../../research/migration-gaps.md#L48) | 格式 32 行记为「缺（可钳制但需标注已改变观感）」 | **本文纠正该条**：31 → 32 是放宽，31 的合法集合是 32 的子集，不存在需要钳制的输入；真正需要留意的越界包在 31 就已经失效了，钳制反而会永久改坏它 |
| [truetype-font-boundary.md](../../research/truetype-font-boundary.md#L17) | 「格式 24 仍是两个 `Codec.FLOAT`，没有独立 shift 数值范围；1.20.5 正式公告里的 `[-512,512]` 是后来变化」 | 与本文的四代边界表一致，本文补上了 pre2/pre3 的 `[-100,100]` 这一代 |
| [format-22-to-24/README.md](../format-22-to-24/README.md) | 24 的 TTF 换后端零迁移职责、不告警 | 与本文立场一致：TTF 的两类变化（引擎内部、校验边界放宽）都不产生迁移动作 |
