# 图集的命名空间化（Format 48 → 49）

## 1. 一句话结论

14 份 `atlases/*.json` 在 25w04a 全部被改写，但**没有任何结构变化**：`type` 的取值加 `minecraft:` 前缀、`ResourceLocation` 类型的目标值加命名空间、JSON 键序被重排；`armor_trims` 与 `blocks` 另外只动了 `paletted_permutations.textures` 的数组顺序。⇒ **旧包覆写的图集在新版仍解析得动，选出的精灵也完全一致，零迁移。**

## 2. 解析层：`SpriteSourceType` 被 `LateBoundIdMapper` 取代

48 的实现：

```text
private static final BiMap<ResourceLocation, SpriteSourceType> TYPES = HashBiMap.create();
public static final SpriteSourceType SINGLE_FILE = register("single", SingleFile.MAP_CODEC);
// ... DIRECTORY / FILTER / UNSTITCHER / PALETTED_PERMUTATIONS
private static final Codec<SpriteSourceType> TYPE_CODEC =
    ResourceLocation.CODEC.flatXmap(TYPES::get, TYPES.inverse()::get);
public static final Codec<SpriteSource> CODEC =
    TYPE_CODEC.dispatch(SpriteSource::type, SpriteSourceType::codec);
```

49 的实现（[补丁 :2262-2296](../../../refer/diff/48-49.patch#L2262-L2296)）：

```text
private static final LateBoundIdMapper<ResourceLocation, MapCodec<? extends SpriteSource>> ID_MAPPER =
    new LateBoundIdMapper<>();
public static final Codec<SpriteSource> CODEC =
    ID_MAPPER.codec(ResourceLocation.CODEC).dispatch(SpriteSource::codec, mapCodec -> mapCodec);
public static final Codec<List<SpriteSource>> FILE_CODEC = CODEC.listOf().fieldOf("sources").codec();

public static void bootstrap() {
    ID_MAPPER.put(ResourceLocation.withDefaultNamespace("single"), SingleFile.MAP_CODEC);
    // ... directory / filter / unstitch / paletted_permutations
}
```

两版的判别 **key codec 都是 `ResourceLocation.CODEC`**。这正是「旧文件仍合法」的根本原因：`ResourceLocation.CODEC` 对不带命名空间的字符串补默认命名空间，所以 `type: single` 在两个版本里都解出 `minecraft:single`。

### 2.1 唯一的实质差异：注册时机

| 项 | 48 | 49 |
| :--- | :--- | :--- |
| 注册载体 | `static final` 字段，类加载即完成 | `LateBoundIdMapper`，需 `bootstrap()` |
| 调用点 | 无 | `ClientBootstrap` 显式调用 `SpriteSources.bootstrap()`（[补丁 :13-16](../../../refer/diff/48-49.patch#L13-L16)） |
| 未调用时 | 不可能 | `type` 解码报未识别类型 |

这条差异对**资源包作者**不可见：模组改的是旧包的工作副本，运行时用的仍是原版 49+ 的 `ClientBootstrap`，`bootstrap()` 一定会被执行。

## 3. 资产层：14 份文件的归一化实测

方法：用 `zipfile` 直读 `c_25w03a.jar` 与 `c_25w04a.jar` 的 `assets/minecraft/atlases/*.json`，递归剥掉所有字符串的 `minecraft:` 前缀后按 key 逐层比较；对 `paletted_permutations.textures` 额外做「元素集合比较 + 排序后深度比较」。

| 结果 | 文件数 | 文件 |
| :--- | :--- | :--- |
| `sources` 元素与顺序都相同 | 12 | `banner_patterns`、`beds`、`chests`、`decorated_pot`、`gui`、`map_decorations`、`mob_effects`、`paintings`、`particles`、`shield_patterns`、`shulker_boxes`、`signs` |
| 仅 `textures` 数组顺序不同 | 2 | `armor_trims`、`blocks` |

### 3.1 三种差异形态

| 形态 | 例子 | 是否影响解析 |
| :--- | :--- | :--- |
| `type` 值加前缀 | `single` 变 `minecraft:single` | 否（key codec 是 `ResourceLocation.CODEC`） |
| `ResourceLocation` 值加前缀 | `block/stone` 变 `minecraft:block/stone` | 否（同理解出同一目标） |
| JSON 键序变化 | 从 `type, source, prefix` 排成 `type, prefix, source` | 否（JSON 对象无序） |

### 3.2 唯一需要解释的差异：`textures` 数组顺序

`armor_trims.json` 的 `paletted_permutations.textures` 从 `trims/entity/humanoid/coast` 开头变成 `.../sentry` 开头（36 项，集合相同）；`blocks.json` 的 4 项从 `leggings, chestplate, helmet, boots` 变成 `helmet, chestplate, leggings, boots`（集合相同）。

这两个数组是**输入贴图列表**，`PalettedPermutations` 会遍历它逐个按 `permutations` map 生成精灵。顺序只决定遍历次序，不决定任何精灵的名字或内容——**排序后两者深度相等**就是这一点的证明。

## 4. 为什么不能为「顺序不同」写规则

写过改写规则的代价与收益：

| 项 | 内容 |
| :--- | :--- |
| 收益 | 0：无论数组顺序如何，生成的精灵集合与内容完全一致 |
| 代价 | 需要改动作者文件（可能引入格式差异、破坏作者的手工排版）；需要额外测试覆盖；规则本身要随原版顺序变化维护 |

结论：**不写**。同理，也不该为 `type` 加前缀写规则——旧写法本来就合法。

## 5. 与项目实现的关系

`src/main/java` 里涉及 `atlases/*.json` 的代码全部在别的边界：

| 位置 | 处理 |
| :--- | :--- |
| [IntermediatePackUpgrades.java:566-567](../../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L566-L567) | 把 `atlases/mob_effects.json` 合并进 `atlases/gui.json`（既有逻辑，非本边界） |
| [EntitySheetUpgrades.java:107](../../../src/main/java/top/syshub/viarp/convert/modern/EntitySheetUpgrades.java#L107) | 构造 `atlases/<id>.json` 路径 |
| [ItemAtlasSplitDiagnostics.java:53-54](../../../src/main/java/top/syshub/viarp/convert/modern/ItemAtlasSplitDiagnostics.java#L53-L54) | 诊断 `atlases/blocks.json` 与 `atlases/items.json` |
| [ModernPackUpgrades.java:57](../../../src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L57) | 处理 `atlases/blocks.json`、`atlases/armor_trims.json` 与其它 `atlases/*.json` |

**没有任何 intermediate 代码改写图集的 `type` 或前缀字段**——这与 §1 的结论一致，且是正确的。

## 6. 观察项

1. **判断「codec 换了」是否影响兼容，只看 `dispatch` 的 key codec**：本例从 `flatXmap` 换到 `LateBoundIdMapper`，key codec 两版都是 `ResourceLocation.CODEC`，所以兼容；如果哪天换成 `Codec.STRING`（不做命名空间补全），旧写法就会解出不同的 key，那时才需要迁移。
2. **「数组顺序变化」在原版资产里通常是 datagen 的偶然产物**，不要当成语义变化。验证方法固定：排序后深度比较。
3. **信封式改写的字段顺序是 JSON 的无关属性**，任何基于文本 diff 的判定都会把它误报成变化——这就是为什么本文的结论必须靠解析后归一化比较，而不是 `diff`。
