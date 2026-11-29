# 扁平化重构、格式号升级与数据包配方剥离

> 依据源码补丁：[1.12.2@mcp..1.13@mcp.patch](../../../refer/diff/1.12.2@mcp..1.13@mcp.patch)
> 核心涉及文件：
> - 格式升版判定：`net/minecraft/client/Minecraft.java`（补丁行号 `2837–2846`）
> - 官方旧版包装适配器：`net/minecraft/client/resources/LegacyResourcePackWrapper.java`（新增类，补丁行号 `85882–86881`）
> - 旧适配器废除：`net/minecraft/client/resources/LegacyV2Adapter.java`（**已彻底删除**，补丁行号 `86882–86953`）
> - 服务端资源包加载：`net/minecraft/client/resources/DownloadingPackFinder.java`（补丁行号 `85091–85349`）
> - 语言读取引擎：`net/minecraft/client/resources/Locale.java`（补丁行号 `86954–87069`）
> - 语言管理器：`net/minecraft/client/resources/LanguageManager.java`（补丁行号 `85816–85881`）
> - 资源条目与列表项：`net/minecraft/client/resources/ResourcePackInfoClient.java`（`87206–87294`）、`ResourcePackListEntryFound.java`（`87527–87749`）

---

## 一、 格式号升版与客户端兼容性判定机制

在 1.13 源码中，客户端在初始化主资源包仓库（`ResourcePackList`）时，正式确立了格式 **4** 的兼容基准线：

### 1. `Minecraft.java` 中的核心分流拦截（行 `2837–2846`）

```java
this.resourcePackRepository = new ResourcePackList<>((string, bl, supplier, iResourcePack, packMetadataSection, priority) -> {
   Supplier<IResourcePack> supplier2;
   if (packMetadataSection.getPackFormat() < 4) {
      supplier2 = () -> new LegacyResourcePackWrapper((IResourcePack)supplier.get(), LegacyResourcePackWrapper.NEW_TO_LEGACY_MAP);
   } else {
      supplier2 = supplier;
   }

   return new ResourcePackInfoClient(string, bl, supplier2, iResourcePack, packMetadataSection, priority);
});
```

- 当旧资源包声明的 `pack_format < 4`（即格式 1、2、3）时，客户端不再直接挂载该资源包实例，而是用全新的 `LegacyResourcePackWrapper` 将其包裹；
- 只有声明为 `pack_format >= 4` 的资源包，才被视为符合 1.13 原生规范的原生包。

### 2. `PackCompatibility` 枚举与界面标红（行 `85342`、`87579–87608`）

1.13 彻底移除了旧版在 GUI 类中对比数字大小的代码（如 `p != 3`），重构为强类型的 `PackCompatibility` 枚举：
- `PackCompatibility.func_198969_a(format)`：
  - `format < 4` 判定为 `TOO_OLD`（过旧）；
  - `format > 4` 判定为 `TOO_NEW`（过新）；
  - `format == 4` 判定为 `COMPATIBLE`。
- 在 `ResourcePackListEntryFound.java` 中，当 `!packCompatibility.func_198968_a()` 时，界面将条目底色绘制为红色警告条，并提示「此资源包为旧版本制作，可能无法正常工作」。

---

## 二、 千行 `LegacyResourcePackWrapper` 深度剖析与致命局限

为了兼容格式 1–3 的旧资源包，Mojang 在 1.13 中**彻底删除了 1.11 引入的 `LegacyV2Adapter.java`**，转而新建了一个代码长达近千行的降级代理类：`LegacyResourcePackWrapper.java`（行 `85882–86881`）。

### 1. 核心结构：`NEW_TO_LEGACY_MAP`

该类在静态块中通过不可变字典 `NEW_TO_LEGACY_MAP` 集中注册了数百条 1.13 新路径到 1.12.2 旧路径的对应关系：
```java
Builder<ResourceLocation, ResourceLocation> builder = ImmutableMap.builder();
builder.put(new ResourceLocation("textures/block/melon_stem.png"), new ResourceLocation("textures/block/pumpkin_stem.png"));
builder.put(new ResourceLocation("textures/block/anvil.png"), new ResourceLocation("textures/blocks/anvil_base.png"));
builder.put(new ResourceLocation("textures/block/anvil_top.png"), new ResourceLocation("textures/blocks/anvil_top_damaged_0.png"));
builder.put(new ResourceLocation("textures/block/chipped_anvil_top.png"), new ResourceLocation("textures/blocks/anvil_top_damaged_1.png"));
builder.put(new ResourceLocation("textures/block/damaged_anvil_top.png"), new ResourceLocation("textures/blocks/anvil_top_damaged_2.png"));
builder.put(new ResourceLocation("textures/block/beacon.png"), new ResourceLocation("textures/blocks/beacon.png"));
// ... 下接数百条方块与物品贴图映射
builder.put(new ResourceLocation("textures/item/apple.png"), new ResourceLocation("textures/items/apple.png"));
builder.put(new ResourceLocation("textures/item/cooked_beef.png"), new ResourceLocation("textures/items/beef_cooked.png"));
// 构造函数中为每张贴图自动联动注册 .png.mcmeta 侧车映射
```

并在获取资源时调用 `toLegacyLocation(ResourceLocation)` 动态查询降级路径：
```java
@Override
public InputStream getResourceStream(ResourcePackType resourcePackType, ResourceLocation resourceLocation) throws IOException {
   return this.locationMap.getResourceStream(resourcePackType, this.toLegacyLocation(resourceLocation));
}
```

### 2. 原版官方适配器的致命局限

尽管 `LegacyResourcePackWrapper` 包含了上千行映射代码，但它依然存在极其致命的局限性：
1. **只管贴图，不救模型与状态**：
   该类**仅映射了其内置字典中写死的原版纹理路径**！如果旧资源包中自定义了方块状态（`blockstates/*.json`）或自定义模型（`models/block/*.json`、`models/item/*.json`），由于旧模型内部引用的依然是 `blocks/` 或 `items/`，或者引用了旧状态属性名，原版包装器完全不做任何 AST 语法解析与改写，导致自定义模型**大面积崩溃或变成紫黑丢失纹理**！
2. **`getAllResourceLocations` 返回空列表**：
   在实现资源遍历方法时，该类直接写死了 `return Collections.emptyList();`！这导致依赖目录枚举的高级资源加载流程（如命名空间资源枚举、部分模组资源探测）无法在包裹的旧包中查找到任何有效资源。
3. **完全无视语言文件**：
   它没有对语言文件路径或语法提供任何适配器。

---

## 三、 扁平化（The Flattening）资源体系颠覆

1.13 的扁平化更新彻底重构了资源存储的逻辑组织形态，对磁盘资源包产生三大颠覆：

### 1. 纹理顶级目录单数化强制规范

| 资源类别 | 1.12.2 旧路径前缀（格式 1–3） | 1.13 新路径前缀（格式 4） | 语义动机 |
| --- | --- | --- | --- |
| 方块纹理 | `assets/minecraft/textures/blocks/` | `assets/minecraft/textures/block/` | 规范为单数 `block` |
| 物品纹理 | `assets/minecraft/textures/items/` | `assets/minecraft/textures/item/` | 规范为单数 `item` |

### 2. 废除数值附加值（Metadata / Damage Values）与复合 ID 拆分

在 1.12.2 及以前，大量的同类方块和物品共享同一个数值 ID，仅靠 0–15 的附加值区分（例如 16 种颜色的羊毛、6 种不同木板、不同种类的染料与唱片）。

在 1.13 扁平化后，每个独立的变体都被赋予了唯一、明确的文本字符串 ID：

| 物品/方块实体 | 1.12.2 旧表示法（数值+附加值/复合贴图名） | 1.13 扁平化后独立资产路径 |
| --- | --- | --- |
| 红色羊毛 | `wool:14` → `textures/blocks/wool_colored_red.png` | `textures/block/red_wool.png` |
| 橡木木板 | `planks:0` → `textures/blocks/planks_oak.png` | `textures/block/oak_planks.png` |
| 红色染料 | `dye:1` → `textures/items/dye_powder_red.png` | `textures/item/red_dye.png` |
| 音乐唱片 13 | `record_13` → `textures/items/record_13.png` | `textures/item/music_disc_13.png` |
| 草方块顶面 | `textures/blocks/grass_top.png` | `textures/block/grass_block_top.png` |
| 损坏铁砧 | `textures/blocks/anvil_top_damaged_1.png` | `textures/block/chipped_anvil_top.png` |

---

## 四、 语言系统革命：`.lang` 到 `.json` 的语法突变

在 1.13 之前，Minecraft 语言文件一直采用类似 Java Properties 的键值对明文文件：`assets/minecraft/lang/<locale>.lang`，其语法是以等号 `=` 分隔。

而在 1.13 补丁中的 `net/minecraft/client/resources/Locale.java`（行 `86954–87069`）表明，**旧的 `.lang` 读取逻辑被整段彻底删除**：

```java
// 1.12.2 旧版代码
String string2 = String.format("lang/%s.lang", new Object[]{string});
// 通过 Splitter.on('=').limit(2) 逐行切分

// 1.13 新版代码
String string2 = String.format("lang/%s.json", new Object[]{string});
JsonElement jsonElement = (JsonElement)GSON.fromJson(new InputStreamReader(inputStream, StandardCharsets.UTF_8), JsonElement.class);
JsonObject jsonObject = JsonUtils.getJsonObject(jsonElement, "strings");
for (Entry<String, JsonElement> entry : jsonObject.entrySet()) {
   String string = PATTERN.matcher(JsonUtils.getString((JsonElement)entry.getValue(), (String)entry.getKey())).replaceAll("%$1s");
   this.properties.put(entry.getKey(), string);
}
```

### 严重后果：
1. 语言文件文件名后缀从 `.lang` 改为 `.json`；
2. 存储格式变更为标准的 JSON 键值对对象：`{ "item.minecraft.apple": "Apple", ... }`；
3. **官方的 `LegacyResourcePackWrapper` 完全没有提供从 `.lang` 到 `.json` 的运行时转换**！这意味着任何旧格式资源包中的本地化翻译文本在 1.13 客户端中都会被无条件忽略，彻底丢失所有的汉化和自定义文本。

---

## 五、 配方系统（Recipes）彻底剥离至数据包（Data Pack）

在 1.12 引入 JSON 配方时，许多开发者曾尝试将配方打包在资源包中；但在 1.13 中，Mojang 确立了严格的职责分离：
- **资源包（Resource Packs）**：仅且只能存放在 `assets/` 目录下，负责图形、模型、材质、声音和文本渲染；
- **数据包（Data Packs）**：存放在存档 `datapacks/` 或服务器中，统管 `data/` 下的配方（`recipes/`）、战利品表（`loot_tables/`）、函数（`functions/`）与进度（`advancements/`）。

客户端通过 `RecipeBookClient` 与网络数据包动态接收当前服务端启用的配方集合，彻底杜绝了客户端资源包随意篡改合成表导致的服务端与客户端不同步问题。

---

## 六、 与 ViaResourcePack 转换规则的边界关联

ViaResourcePack 在 `ClassicPackUpgrades.java` 的 `case 4` 中接入了强大的自动化迁移引擎：

1. **`ClassicBlockStates.apply`**：
   将旧版本复合布尔状态模型精准重写为 1.13 的独立方块状态 JSON；
2. **`ClassicFlattenUpgrade` 物理重命名与异常表**：
   依据 `format-4-textures.tsv` 与 `FLAT_TEXTURE_EXCEPTIONS`，将 `textures/blocks/` 与 `textures/items/` 物理重定位并重命名至 `block/` 与 `item/`，同时递归改写全部模型 JSON 中的纹理引用；
3. **全自动 `.lang` → `.json` 语法与键值转译**：
   加载 `format-4-language.tsv`，解析旧包中的等号键值对，应用 1.13 翻译键重命名表，自动转写为标准格式的 `assets/minecraft/lang/<locale>.json`，挽救了原版 `LegacyResourcePackWrapper` 无法加载旧版语言包的致命缺陷；
4. **`ClassicSoundUpgrades.migrateEvents(workspace, 4)`**：
   对 `sounds.json` 进行事件扁平化映射，确保音效引用完全匹配 1.13 引擎。
