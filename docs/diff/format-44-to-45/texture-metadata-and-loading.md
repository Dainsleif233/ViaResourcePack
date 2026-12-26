# 元数据 section 与纹理加载（format 44 → 45）

> 依据 `refer/diff/44-45.patch` 中 `client/resources/metadata/**`、`client/renderer/texture/**`、`client/resources/**` 三组文件，行号为补丁行号。快照、资产差分与结论见 [README.md](README.md)。

## 1 五个 section 的 codec 对照

`.mcmeta` 的 section 名由 `MetadataSectionType` 的 `name` 决定，46a 把五个 section 全部改成 `MetadataSectionType` + Codec：

| section | 45a 的解析器 | 46a 的解析器 | 字段与缺省 | 兼容性 |
|---|---|---|---|---|
| `animation` | `AnimationMetadataSectionSerializer` | `AnimationMetadataSection.TYPE`（`new MetadataSectionType<>("animation", CODEC)`，:3770） | `frames` 可选、`width`/`height` 可选、`frametime` 缺省 1、`interpolate` 缺省 false | 有断点（§2.1、§2.3） |
| `texture` | `TextureMetadataSectionSerializer` | `TextureMetadataSection.TYPE`（:4070） | `blur`/`clamp` 缺省 false | 字段一致，失败后果变了（§3） |
| `gui` | `MetadataSectionType.fromCodec` | `new MetadataSectionType<>`（同 codec） | `scaling` 缺省 `stretch` | 无变化 |
| `language` | 同上 | 同上 | `languages` | 无变化 |
| `villager` | `VillagerMetadataSectionSerializer` + `Hat.getByName` | `VillagerMetadataSection.TYPE`，`Hat.CODEC = StringRepresentable.fromEnum` | `hat` 缺省 `none` | 有断点（§2.2） |

`gui` 与 `language` 只是把 `MetadataSectionType.fromCodec(name, codec)` 换成等价的构造器调用，codec 与字段没有变化。

## 2 三条兼容断点

### 2.1 `width`/`height` 显式写 `-1`

45a 的序列化器（补丁 :3822 附近，已删除）把 `-1` 当作「未知」哨兵并显式放行：

```java
int k = GsonHelper.getAsInt(jsonObject, "width", -1);
int j = GsonHelper.getAsInt(jsonObject, "height", -1);
if (k != -1) { Validate.inclusiveBetween(1L, 2147483647L, k, "Invalid width"); }
if (j != -1) { Validate.inclusiveBetween(1L, 2147483647L, j, "Invalid height"); }
```

46a 的 codec 只接受正整数，`-1` 直接解析失败：

```java
ExtraCodecs.POSITIVE_INT.optionalFieldOf("width").forGetter(AnimationMetadataSection::frameWidth),
ExtraCodecs.POSITIVE_INT.optionalFieldOf("height").forGetter(AnimationMetadataSection::frameHeight),
```

**删字段是数学等价的**。`calculateFrameSize` 的分支逐一对应（`i`/`j` 为图片宽高）：

| 输入 | 45a | 46a（删掉 `-1` 字段后） |
|---|---|---|
| width、height 都有值 | `(width, height)` | 同 |
| 只有 width | `(width, j)` | 同 |
| 只有 height | `(i, height)` | 同 |
| 都没有 | `(min(i, j), min(i, j))` | 同 |

45a 的 `-1` 分支与新版的 `Optional.empty()` 分支是同一条路径，所以「值等于 `-1` 时删字段」不改变任何帧尺寸。`frametime` 的校验在两边都拒绝 0 与负数，没有差异。

### 2.2 `villager` 的 `hat` 非法值

45a：`Hat.getByName(GsonHelper.getAsString(jsonObject, "hat", "none"))`，而 `getByName` 是 `BY_NAME.getOrDefault(string, NONE)` —— 任意未知字符串都静默变 `none`。
46a：`Hat.CODEC = StringRepresentable.fromEnum(...)`，未知字符串解析失败。

缺省（不写 `hat`）两边都是 `none`；类型错误（写成数字）两边都失败。

### 2.3 `frames` 里的非法元素

45a 的 `getFrame` 对既不是数字也不是对象的元素返回 `null`，调用方跳过该帧；负数帧索引也会先被收下，到 `SpriteContents.createAnimatedTexture` 才告警并丢弃。
46a 的 `frames` 是 `AnimationFrame.CODEC.listOf()`，而 `AnimationFrame.CODEC = Codec.either(NON_NEGATIVE_INT, FULL_CODEC)`：`null`/数组/布尔元素与负数索引都让整段 `animation` 解析失败。

`time` 字段两边等价：45a 用 `-1` 哨兵再 `getTime(defaultFrameTime)`，46a 用 `Optional<Integer>` 再 `timeOr(defaultFrameTime)`。

## 3 失败路径：45a 与 46a 的后果不同

`ResourceMetadata.getSection` 在 46a 是惰性解析，失败用 `getOrThrow(JsonParseException::new)` 抛出（26.4 的实现见 `src/net/minecraft/server/packs/resources/ResourceMetadata.java:38-49`）。三个消费者的处理方式不一样：

| 消费者 | 45a 的行为 | 46a 的行为 |
|---|---|---|
| 图集精灵（`SpriteResourceLoader`） | `metadata` 读取包在 `catch (Exception)` 里 → `LOGGER.error("Unable to parse metadata from {}")` → 返回 `null`，该精灵变 missing | 同一层 catch 未改，仍然只是该精灵 missing |
| 普通贴图（`SimpleTexture` → `TextureContents`） | `TextureImage.load` 里 `catch (RuntimeException)` → `LOGGER.warn("Failed reading metadata of: {}")` → 元数据置空，贴图照常加载 | `TextureContents.load` 直接 `getSection(...).orElse(null)`，异常逸出；`TextureManager.loadContents` 只捕获 `FileNotFoundException` → 整个 reload future 异常完成；若走 `registerAndLoad` 则包成 `CrashReport "Registering texture"` → `ReportedException` |
| 村民帽子（`VillagerProfessionLayer.getHatData`） | 未知字符串静默 `none` | 未知字符串解析失败；`getHatData` 只捕获 `IOException`（26.4 `VillagerProfessionLayer.java:96-109`），`JsonParseException` 逸出渲染路径 |

也就是说，同一份坏 `.mcmeta`：45a 最多损失一个图集精灵或一段元数据；46a 在普通贴图上会让整次资源重载失败。26.4 的重载失败会走 `rollbackResourcePacks`（`src/net/minecraft/client/Minecraft.java:1011`），把出错的包回滚掉。

另一处行为差异（不是格式变化）：45a 对没有 `animation` section 的精灵用 `AnimationMetadataSection.EMPTY` 走动画路径，多帧图会被隐式当成动画；46a 只有 section 存在才建 `AnimatedTexture`，没有 section 一律静态。

## 4 可迁移性

- `animation` 只在图集精灵路径被读取（`SpriteResourceLoader` → `SpriteContents`）；普通贴图只读 `texture` section。所以 `width`/`height` 的迁移只对进图集的贴图有意义。
- `animation.width`/`height` 等于 `-1`：删字段（§2.1 的分支等价）。
- `villager.hat` 不是 `none`/`partial`/`full`：改写为 `none` 或删字段。
- `frames` 中的非法元素（`null`、数组、布尔、负数索引）：删该元素，与原版 45a 的「跳过」一致。
- `texture` 的 `blur`/`clamp` 没有可迁移的字段变化；唯一的新风险是「值类型写错时从告警变成重载失败」，这属于作者写错，不构成迁移规则。
- 项目实现：`Metadata45Upgrades`（`core/src/main/java/top/syshub/viarp/convert/intermediate/Metadata45Upgrades.java`）逐 `.mcmeta` 扫描全部命名空间，只修 `animation` 与 `villager`；规则是「新 codec 会拒绝的字段/元素就删回默认值」，因为它们在 46a 会让整次重载失败。

## 5 纹理加载管线重构（只改 Java）

- `TextureManager`（:3239）：`register` 不再加载贴图；新增 `registerAndLoad(location, ReloadableTexture)` 与 `registerForNextReload(location)`；missingno 的 `DynamicTexture` 在构造器里注册；`reload()` 把所有 `ReloadableTexture` 交给 `scheduleLoad`，屏障之后统一 `apply`。
- 新抽象 `ReloadableTexture`（`resourceId()`、`apply(TextureContents)`）与新 record `TextureContents(NativeImage image, @Nullable TextureMetadataSection metadata)`；`SimpleTexture` 改为继承它。
- `AbstractTexture.load(ResourceManager)` 抽象方法消失，`TextureAtlas`/`DynamicTexture`/`FontTexture` 的空实现一并删除。
- `HttpTexture`、`PreloadedTexture` 删除，皮肤下载迁入 `SkinTextureDownloader`；`TitleScreen.registerTextures` 取代 `preloadResources`，`LoadingOverlay.registerTextures`、`CubeMap.registerTextures` 同理。
- `MapTextureManager` 改为显式 `ResourceLocation("map/" + i)` 再 `register`：路径字符串不变。

资源包作者看不到任何路径、字段或边车语义的变化。

## 6 项目现状

`IntermediatePackUpgrades` 的 `case 45` 现在调用 `Metadata45Upgrades.apply`：扫描全部命名空间的 `.mcmeta`，把 `animation`/`villager` 修成 46a codec 能接受的形状并逐文件告警。单测见 `core/src/test/java/top/syshub/viarp/convert/IntermediateFormat45UpgradeTest.java`。其余 section（`texture`/`gui`/`language`）的 codec 未变，不处理。
