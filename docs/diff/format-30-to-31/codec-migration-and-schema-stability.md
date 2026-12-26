# Codec → MapCodec 迁移与资源包 schema 稳定性

本文档是 [format-30-to-31](README.md) 的子文档，逐组核对 `24w13a`（格式 31）对资源包**定义解析层**的改造：全部是 Java 侧 `Codec` → `MapCodec` 的装配方式迁移，以及 `ExtraCodecs` 静态工具方法下沉为 `Codec` 实例方法。结论先行：

> **没有任何一个 JSON 字段名、字段类型或嵌套层级发生变化。旧包（格式 ≤ 30）的 `atlases/*.json`、`*.png.mcmeta` 的 `{"gui":{"scaling":{...}}}`、`font/*.json`、`pack.mcmeta` 的 `language` 段，在格式 31 下逐字节兼容。**

本边界涉及解析层的文件共 **17 个**，按被解析的资源类别分 5 组。

---

## 1. 图集定义（`atlases/*.json`）

### 1.1 类型容器的改动

[补丁 :1604-1615](../../../refer/diff/30-31.patch#L1604-L1615) 把 sprite source 的类型记录从「持有一个 `Codec`」改成「持有一个 `MapCodec`」：

```diff
-public record SpriteSourceType(Codec<? extends SpriteSource> codec) {
+public record SpriteSourceType(MapCodec<? extends SpriteSource> codec) {
```

[补丁 :1616-1636](../../../refer/diff/30-31.patch#L1616-L1636) 的 `SpriteSources` 里，注册签名同步改为 `register(String, MapCodec<? extends SpriteSource>)`。**但真正决定磁盘格式的两行一行没动**：

```java
// SpriteSources，24w13a 现状（补丁 :1628-1629 的上下文行，未加未删）
public static Codec<SpriteSource> CODEC = TYPE_CODEC.dispatch(SpriteSource::type, SpriteSourceType::codec);
public static Codec<List<SpriteSource>> FILE_CODEC = CODEC.listOf().fieldOf("sources").codec();
```

`FILE_CODEC` 决定了 `atlases/xxx.json` 的顶层形状：`{"sources": [ {...}, {...} ]}`。这一行在补丁里是**上下文行**（未加未删），说明格式完全保持。到 `26.4` 时 `CODEC` 又演化成注册表分发（`SpriteSources.java:24` 为 `BuiltInClientRegistries.SPRITE_SOURCE_TYPE.byNameCodec().dispatch(SpriteSource::codec, c -> c)`），`FILE_CODEC`（`:25`）仍逐字相同——`sources` 数组 + `type` 判别器的形状从 24w13a 一路延续到现代。

### 1.2 五个内置 source 的 Codec 装配

| source 类型 | 文件 | 起始行 | 改动 |
| :--- | :--- | :--- | :--- |
| `minecraft:single` | `sources/SingleFile.java` | [补丁 :1678](../../../refer/diff/30-31.patch#L1678) | `RecordCodecBuilder.create` → `RecordCodecBuilder.mapCodec` |
| `minecraft:directory` | `sources/DirectoryLister.java` | [补丁 :1638](../../../refer/diff/30-31.patch#L1638) | 同上 |
| `minecraft:filter` | `sources/SourceFilter.java` | [补丁 :1699](../../../refer/diff/30-31.patch#L1699) | 同上 |
| `minecraft:unstitch` | `sources/Unstitcher.java` | [补丁 :1719](../../../refer/diff/30-31.patch#L1719) | 同上 |
| `minecraft:paletted_permutations` | `sources/PalettedPermutations.java` | [补丁 :1658](../../../refer/diff/30-31.patch#L1658) | 同上 |

`RecordCodecBuilder.create(instance -> instance.group(...).apply(instance, Ctor))` 与 `RecordCodecBuilder.mapCodec(...)` 组装出的**字段集合完全相同**——`group(...)` 里的每一个 `fieldOf/fetch/optionalFieldOf` 都没被改写。以 `DirectoryLister` 为例，字段名与顺序在两个版本里都是：

```java
// DirectoryLister.MAP_CODEC（26.4 现状，与 24w13a 的字段面一致）
Codec.STRING.fieldOf("source").forGetter(DirectoryLister::sourcePath)
Codec.STRING.fieldOf("prefix").forGetter(DirectoryLister::idPrefix)
```

⇒ 旧包的 `{"type":"minecraft:directory","source":"block","prefix":"block/"}` 在格式 31 下解析结果一字不差。

### 1.3 解析失败的处理：日志级别提升，但依然不中止

[补丁 :1583-1602](../../../refer/diff/30-31.patch#L1583-L1602) 的 `SpriteSourceList` 有两处非结构性改动：

```diff
-FILE_CODEC.parse(dynamic).getOrThrow(false, LOGGER::error)
+FILE_CODEC.parse(dynamic).getOrThrow()
```

`getOrThrow(false, Consumer)` 是不抛出版本（失败返回空），新的无参 `getOrThrow()` 会抛。**但调用点仍包在 catch 里**，异常被接住后只做日志：

```diff
-    LOGGER.warn("Failed to parse atlas definition {} in pack {}", ...);
+    LOGGER.error("Failed to parse atlas definition {} in pack {}", ...);
```

即：单个图集定义损坏 ⇒ 该图集不生效 + 一条 error 日志，**整包仍正常加载**。级别从 warn 提到 error 属于可见性调整，不改变行为语义。（历史对照：格式 30 之前这条链的容错已经有据可查，见 [migration-gaps](../../research/migration-gaps.md)。）

---

## 2. GUI sprite 缩放（`*.png.mcmeta` 的 `gui.scaling`）

### 2.1 两组记录的类型收窄

[补丁 :1776-1788](../../../refer/diff/30-31.patch#L1776-L1788) 与 [补丁 :1792-1880](../../../refer/diff/30-31.patch#L1792-L1880)：

- `GuiMetadataSection` 的字段读取从 `ExtraCodecs.strictOptionalField(GuiSpriteScaling.CODEC, "scaling", DEFAULT)` 改为 `GuiSpriteScaling.CODEC.optionalFieldOf("scaling", DEFAULT)`；
- `GuiSpriteScaling` 内部 NineSlice / Tile 的 `CODEC` 从 `RecordCodecBuilder.create` 改为 `RecordCodecBuilder.mapCodec`，Stretch 改为 `MapCodec.unit`，`Border` 的 `xmap` 改为 `xmap(Either::unwrap, ...)`；
- 枚举 `GuiSpriteScaling.Type`（`StringRepresentable`）持有的 codec 字段从 `Codec<? extends GuiSpriteScaling>` 改为 `MapCodec<? extends GuiSpriteScaling>`（补丁 :1792-1880，`:112` 与原 `:106`）；`GuiSpriteScaling.CODEC = Type.CODEC.dispatch(GuiSpriteScaling::type, Type::codec)` 这一行未改。

### 2.2 字段面未变

`26.4` 的 `src/net/minecraft/client/resources/metadata/gui/GuiMetadataSection.java` 仍是：

```java
public static final Codec<GuiMetadataSection> CODEC = RecordCodecBuilder.create(
    instance -> instance.group(
        GuiSpriteScaling.CODEC.optionalFieldOf("scaling", GuiSpriteScaling.DEFAULT)
            .forGetter(GuiMetadataSection::scaling)
    ).apply(instance, GuiMetadataSection::new)
);
public static final MetadataSectionType<GuiMetadataSection> TYPE = new MetadataSectionType<>("gui", CODEC);
```

⇒ `.png.mcmeta` 的形状仍是 `{"gui": {"scaling": {...}}}`，`scaling` 的 `type` 取值仍是 `stretch` / `tile` / `nine_slice`，字段（`width`/`height`/`border` 等）一个没动。旧包的九宫格/平铺定义继续生效。

> 这一条对 ViaResourcePack 直接相关：格式 16 的 GUI 图集切片、格式 30 的地图装饰切片都会写 `.mcmeta`（含 `gui.scaling` 与 `nine_slice`）。格式 31 的解析层改动不改变这些产物的合法性。

---

## 3. 字体定义（`font/*.json`）

### 3.1 `GlyphProviderDefinition` 的 `dispatchMap`

[补丁 :542-566](../../../refer/diff/30-31.patch#L542-L566)：

```diff
-MAP_CODEC = GlyphProviderType.CODEC.dispatchMap(GlyphProviderDefinition::type,
-        glyphProviderType -> glyphProviderType.mapCodec().codec());
+MAP_CODEC = GlyphProviderType.CODEC.dispatchMap(GlyphProviderDefinition::type,
+        GlyphProviderType::mapCodec);
```

`dispatchMap` 本身**早就存在**（格式 30 及更早就在用它），这次只是把 lambda 换成方法引用——因为 provider 类型的 `mapCodec()` 现在直接返回 `MapCodec` 而不再需要 `.codec()` 转换。同样的改动出现在 `Conditional` 的 filter 读取：

```diff
-ExtraCodecs.strictOptionalField(Filter.CODEC, "filter", Filter.ALWAYS_PASS)
+Filter.CODEC.optionalFieldOf("filter", Filter.ALWAYS_PASS)
```

`filter` 是**格式 26 引入**的字段（见 [format-25-to-26](../format-25-to-26/README.md)），取值仍是 `{"uniform": true}` / `{"jp": false}` 这类对象，缺省仍等价于 `ALWAYS_PASS`。字段名与嵌套未变。

### 3.2 三种 provider 的具体改动

| provider | 文件 | 起始行 | 改动 |
| :--- | :--- | :--- | :--- |
| `bitmap` | `providers/BitmapProvider.java` | [补丁 :498](../../../refer/diff/30-31.patch#L498) | 外层与内层 `ExtraCodecs.validate(X, f)` → `X.validate(f)`；字段 `file`/`height`/`ascent`/`chars` 未变 |
| `ttf` | `providers/TrueTypeGlyphProviderDefinition.java` | [补丁 :567](../../../refer/diff/30-31.patch#L567) | 仅 `ExtraCodecs.withAlternative` → `Codec.withAlternative`（`file`/`size`/`oversample`/`shift`/`skip` 全未动） |
| `unihex` | `providers/UnihexProvider.java` | [补丁 :587](../../../refer/diff/30-31.patch#L587) | `ExtraCodecs.validate(RAW_CODEC, ...)` → `RAW_CODEC.validate(...)` |

`FontManager`（[补丁 :482-497](../../../refer/diff/30-31.patch#L482-L497)）只是把 `Util.getOrThrow(CODEC.parse(json), JsonParseException::new)` 换成 `CODEC.parse(json).getOrThrow(JsonParseException::new)`，解析失败仍抛 `JsonParseException` 并被上层记日志。

⇒ **旧包的 `font/default.json` 等定义在格式 31 下逐字节兼容**。这与格式 24→26 的结论一致（那时 TrueType 后端从 STB 换成 FreeType，是引擎内部变化、定义字段未变）。

---

## 4. `pack.mcmeta` 的 `language` 段

[补丁 :1881-1895](../../../refer/diff/30-31.patch#L1881-L1895) 的 `LanguageMetadataSection`：

```diff
-private static final Codec<String> LANGUAGE_CODE_CODEC = ExtraCodecs.sizeLimitedString(1, 16);
+private static final Codec<String> LANGUAGE_CODE_CODEC = Codec.string(1, 16);
```

`sizeLimitedString(min, max)` 与 `string(min, max)` 的约束语义等价（长度上限 16），只是后者在格式 31 起成为标准入口。**`pack.mcmeta` 的 `language` 段结构完全不变**：

```json
{
  "pack": { "pack_format": 31, "description": "..." },
  "language": { "en_us": { "name": "English (US)", "region": "US", "bidirectional": false } }
}
```

⇒ 旧包的 `pack.mcmeta` 不需要任何改写。

---

## 5. 聊天记录（非资源包，一并归档）

`LoggedChatEvent` / `LoggedChatMessage`（[补丁 :1037-1097](../../../refer/diff/30-31.patch#L1037-L1097)）的编解码从 `Codec` 改为 `MapCodec`，字段名（`message`/`signature`/`timestamp` 等）未变。这类文件写在存档目录（`logs/chat/`）里，**不参与资源包加载链**，列出只为完整性。

---

## 6. 为什么这次迁移对旧包零风险

迁移矩阵汇总：

| 资源类别 | 定义文件 | 容器类型改动 | 字段面 |
| :--- | :--- | :--- | :--- |
| 图集 | `atlases/*.json` | `Codec` → `MapCodec`（类型记录 + 5 个内置 source） | **未变**（`sources` 数组 + `type` 判别器） |
| GUI 缩放 | `*.png.mcmeta` | `Codec` → `MapCodec`（NineSlice / Tile / Stretch） | **未变**（`gui.scaling.type/width/height/border`） |
| 字体 | `font/*.json` | `dispatchMap` 的 lambda → 方法引用；`validate`/`withAlternative` 换实例方法 | **未变**（`providers` 数组 + 各自 `type` 字段） |
| 语言元数据 | `pack.mcmeta` | `sizeLimitedString` → `Codec.string` | **未变**（`language.<code>.name/region/bidirectional`） |
| 聊天记录 | 存档 `logs/chat/` | `Codec` → `MapCodec` | **未变**（非资源包） |

三条通用理由：

1. **`MapCodec` 是 `Codec` 的「字段集合」视图**，`RecordCodecBuilder.mapCodec` 与 `.create` 共用同一个 `group(...)` 定义；字段名、默认值、可选性都由 `group` 里的 `fieldOf/optionalFieldOf/strictOptionalField` 决定，这次一个都没改。
2. **序列化方向没有被改动**：补丁只碰解析侧（decode）的装配，没有动任何 `xmap` 的正向映射常量（唯一被改的 `xmap` 是 `Border` 的 `Either::unwrap`，等价重写）。
3. **容错口径未收紧**：`SpriteSourceList` 的日志级别从 warn 提到 error，但仍包在 `catch` 里；`FontManager` 仍抛 `JsonParseException` 并由上层记录；没有把任何一种「解析失败」升级成「整包拒绝」。

### 唯一需要留意的风险面（不构成本项目迁移项）

如果某个旧包依赖了 **`ExtraCodecs` 时代的行为差异**（例如依赖 `getOrThrow(false, ...)` 的静默失败语义去做「故意让图集失效」的技巧），在格式 31 之后仍然安全——因为外层 `catch` 还在。真正会变的行为只有日志级别（warn → error），这只影响作者排查问题的观感，不影响加载结果。

---

## 7. 结论

- 格式 31 的解析层改动是**内部装配重构**，资源包 JSON 的 schema 逐字节不变；
- ViaResourcePack 因此**不需要**为 Codec → MapCodec 写任何迁移逻辑，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L59-L63) 没有 `case 31` 属于正确实现（总述见 [README §4.1](README.md)）；
- 本项目自己产出的 `.mcmeta`（格式 16 / 30 的图集切片）在格式 31 下继续合法，无需为新格式调整写入侧的 `gui.scaling` 结构。
