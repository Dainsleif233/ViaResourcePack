# 扁平化重构、格式号升级与数据包配方剥离

> 依据源码补丁：[17w47b@feather..17w48a@feather.patch](../../../refer/diff/17w47b@feather..17w48a@feather.patch)
> 核心涉及文件：
> - 格式升版：`net/minecraft/client/resource/pack/repository/ClientPackSource.java`（补丁行号 `1247–1256`）
> - 配方与数据包重构：
>   - `net/minecraft/client/crafting/ClientRecipeBook.java`（补丁行号 `181–226`）
>   - `net/minecraft/client/RecipeCollection.java`（补丁行号 `136–180`）
>   - `net/minecraft/client/gui/widget/RecipeBookTabButton.java`（补丁行号 `568–585`）
>   - `net/minecraft/client/network/handler/ClientPlayNetworkHandler.java`（补丁行号 `627–710`）
>   - `net/minecraft/client/ClientPlayerInteractionManager.java`（补丁行号 `1–28`）
>   - `net/minecraft/client/Minecraft.java`（补丁行号 `92–135`）
>   - `net/minecraft/client/world/ClientWorld.java`（补丁行号 `1308–1324`）

---

## 一、 扁平化（The Flattening）变革全景与格式号升版实证

在 Minecraft 1.12.2（资源包格式 3）及更早版本中，整个游戏严重依赖「数值型 ID（0–255 方块，256+ 物品）+ 4 位元数据（Metadata / Data Value / 附加值）」架构：
- 羊毛（`minecraft:wool`）依赖 0–15 附加值代表 16 种颜色；
- 原木（`minecraft:log`）依赖附加值区分橡木、云杉、白桦、丛林木以及朝向；
- 贴图目录混杂着复数与单数历史遗留（`textures/blocks/`、`textures/items/`，但实体又是单数 `textures/entity/`）；
- 语言文件采用源自 Java 属性文件的等号语法（`.lang`）；
- 配方系统在 1.12 首次 JSON 化时被仓促塞入了资源包目录（`assets/minecraft/recipes/`）。

为了彻底打破 256 方块数字 ID 的技术天花板，Mojang 在 1.13（快照 `17w47a`）启动了 Minecraft 历史上最大规模的底层系统重构——**扁平化（The Flattening）**。

### 1. 格式号升版实证（`ClientPackSource.java:74–80`，补丁行号 `1247–1256`）

在客户端向服务端发起网络资源包下载或向中央服务器拉取清单时，`ClientPackSource` 构造专属 HTTP 请求头：

```java
   private Map<String, String> getUserAgentProperties() {
      Map<String, String> map = Maps.newHashMap();
      map.put("X-Minecraft-Username", Minecraft.getInstance().getSession().getUsername());
      map.put("X-Minecraft-UUID", Minecraft.getInstance().getSession().getUuid());
-     map.put("X-Minecraft-Version", "17w47b");
-     map.put("X-Minecraft-Pack-Format", String.valueOf(3));
-     map.put("User-Agent", "Minecraft Java/17w47b");
+     map.put("X-Minecraft-Version", "17w48a");
+     map.put("X-Minecraft-Pack-Format", String.valueOf(4));
+     map.put("User-Agent", "Minecraft Java/17w48a");
      return map;
   }
```

#### 关键源码历史背景：
- `17w47a` 引入了扁平化的绝大部分底层破坏性重构，但官方失误未修改格式号，导致大量 1.12 旧包被当作合法包加载并发生毁灭性崩溃；
- `17w48a` 正式修正了这一失误，将 `pack_format` 从 `3` 升至 **`4`**，成为 1.13 全套扁平化体系的正式法定格式版本号。

---

## 二、 资源路径规范重构：单数化与命名空间独立

### 1. 纹理路径单数化规范
在格式 4 中，Mojang 统一了资源文件夹命名规范，将长久以来的复数目录名全面改为单数：
- `assets/minecraft/textures/blocks/` → **`assets/minecraft/textures/block/`**
- `assets/minecraft/textures/items/` → **`assets/minecraft/textures/item/`**

这一变动直接导致所有声明格式 3 的旧资源包在 1.13 客户端上**找不到任何方块和物品贴图**，全游戏直接呈现紫黑丢失网格。

### 2. 标识符独立化（去数字化）
所有原本依赖数字 ID 和 metadata 的方块被全量拆分为具有独立命名的方块和物品：
- `wool_colored_red.png` → `red_wool.png`
- `planks_oak.png` → `oak_planks.png`
- `grass_top.png` → `grass_block_top.png`
- `dye_powder_red.png` → `red_dye.png`（并在 1.14 进一步统一为 `red_dye`）

同时，模型 JSON 的 `parent` 引用也由 `block/cube_all` 等新单数路径接管，旧格式 3 的 `blocks/cube_all` 引用链彻底断裂。

---

## 三、 语言文件彻底革命：从 `.lang` 到 `.json`

在 1.12.2 及更早版本中，语言文件为键值等号文本文件（`assets/minecraft/lang/zh_cn.lang`）：
```properties
# 1.12 旧版语法
item.apple.name=苹果
tile.dirt.default.name=泥土
```

在 1.13（格式 4）中，原版彻底废除了旧 `.lang` 读取器，改用标准 JSON 字典（`assets/minecraft/lang/zh_cn.json`），并全面规范化翻译键前缀：
```json
{
  "item.minecraft.apple": "苹果",
  "block.minecraft.dirt": "泥土"
}
```

#### 源码破坏性后果：
1. 原版客户端在 1.13+ 完全不再扫描 `.lang` 后缀文件；旧包若未经转换，其包含的全部自定义翻译将被**完全忽略**；
2. 翻译键名不仅增加了 `minecraft.` 命名空间层级，而且方块前缀统一由 `tile.` 改为 `block.`，物品统一由 `item.<name>.name` 改为 `item.minecraft.<name>`。

---

## 四、 配方系统（Recipes）由资源包彻底剥离入数据包（Data Pack）

在 1.12（格式 3）中，Mojang 曾尝试将合成配方作为 JSON 存放在资源包中（`assets/minecraft/recipes/*.json`）。但配方属于影响游戏玩法与服务端逻辑的核心数据，将其放入纯客户端的美术资源包中导致了严重的客户端与服务端状态不一致。

在快照 `17w48a` 中，客户端配方体系进行了彻底的解耦重构，正式确立了**「配方属于数据包（Data Pack），由服务端向客户端动态下发」**的网络体系。

### 1. `ClientRecipeBook.java` 解耦静态单例（补丁行号 `181–226`）

在旧版中，`ClientRecipeBook` 在类加载阶段通过静态代码块扫描全局注册表：
```java
// 17w47b 旧版：静态初始化，强行从 CraftingManager.REGISTRY 读取硬编码配方
-  public static final Map<CreativeModeTab, List<RecipeCollection>> COLLECTIONS_BY_TAB = Maps.newHashMap();
-  public static final List<RecipeCollection> COLLECTIONS = Lists.newArrayList();
-  static {
-     for (Recipe recipe : CraftingManager.REGISTRY) { ... }
-  }
```

在 `17w48a` 中，彻底废除了静态注册表依赖，重构为构造注入动态 `CraftingManager`：
```java
// 17w48a 新版：改为动态实例，由世界/网络连接持有
+  private final CraftingManager manager;
+  private final Map<CreativeModeTab, List<RecipeCollection>> COLLECTIONS_BY_TAB = Maps.newHashMap();
+  private final List<RecipeCollection> COLLECTIONS = Lists.newArrayList();
+
+  public ClientRecipeBook(CraftingManager craftingManager) {
+     this.manager = craftingManager;
+  }
+
+  public void reload() {
+     this.COLLECTIONS.clear();
+     this.COLLECTIONS_BY_TAB.clear();
+     for (Recipe recipe : this.manager.getRecipes()) { ... }
+  }
```

### 2. `RecipeCollection.java` 容器面向对象化（补丁行号 `136–180`）

由于配方不再具备固定的全局整型 ID，原本用于标记可合成状态的数字索引位图（`BitSet`）彻底失效，全量重构为基于对象引用的 `Set<Recipe>`：
```java
-  private final BitSet craftable = new BitSet();
-  private final BitSet fitting = new BitSet();
-  private final BitSet known = new BitSet();
+  private final Set<Recipe> craftable = new HashSet();
+  private final Set<Recipe> fitting = new HashSet();
+  private final Set<Recipe> known = new HashSet();
```

### 3. `ClientPlayNetworkHandler.java` 网络同步闭环（补丁行号 `627–710`）

客户端不再从本地资源包加载配方，而是在加入服务器或进入世界时，监听服务端推送的同步包并触发 `ClientRecipeBook.reload()`：
```java
public void onSynchronizeRecipes(SynchronizeRecipesS2CPacket packet) {
    this.craftingManager.clear();
    for (Recipe recipe : packet.getRecipes()) {
        this.craftingManager.addRecipe(recipe);
    }
    this.recipeBook.reload();
}
```

#### 架构结论：
- **资源包职责彻底收敛**：从格式 4 开始，`assets/` 目录下再无配方概念，配方全量移入世界数据包 `data/minecraft/recipes/`；
- 资源包中残存的旧 `assets/minecraft/recipes/` 将被原版完全无视。

---

## 五、 ViaResourcePack `case 4` 的工程实现方案

面向 1.13 扁平化的颠覆性改变，ViaResourcePack 在 [ClassicFlattenUpgrade.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicFlattenUpgrade.java) 中设计了精密的分阶段迁移流水线：

### 1. 纹理路径单数化与 TSV 映射（`unambiguousTextureMoves`）
- 读取自带的 [format-4-textures.tsv](../../../src/main/resources/viarp/migrations/classic/format-4-textures.tsv)（收录 508 条严格核验的一对一映射关系，如 `blocks/stone` → `block/stone`）；
- 特殊多源别名白名单（`FLAT_TEXTURE_EXCEPTIONS`）：
  - 针对草方块多面贴图（`grass_top → grass_block_top`、`grass_side → grass_block_side`）；
  - 针对红色染料与玫瑰红的历史合并（`dye_powder_red → red_dye`、`rose_red → red_dye`）；
- 未经原版依据核对的一对多模糊资产不冒充同名，严格保留原文件并打出 `warnFormat(4, ...)` 诊断。

### 2. 语言文件语法解析与重写（`convertLanguages`）
- 严密依赖 `case 3` 前置成果：校验语言文件名为规范的全小写 `locale.matches("[a-z0-9_]+")`；
- 逐行解析旧 `.lang` 文件的 `key=value` 语法（处理 `#` 注释与行尾空格）；
- 结合 [format-4-language.tsv](../../../src/main/resources/viarp/migrations/classic/format-4-language.tsv) 的 1,575 条键名映射表，将旧 `tile.` / `item.<name>.name` 重映射为规范命名空间键；
- 写出为标准的 UTF-8 JSON 字典，并自动清理旧 `.lang` 文件。

### 3. 旧配方目录安全防御
- 扫描到 `assets/minecraft/recipes/` 时，模组绝不违规将其私自转为世界数据包（遵循红线 3 与红线 12）；
- 记录明确的诊断日志：`warnFormat(4, file, "配方已迁入世界数据包；保留原文件，不转换为数据包")`，安全保留原文件。

### 4. 方块状态与模型补全（`ClassicBlockStates` 与 `ClassicModelOverrides`）
- 将多属性方块（木板、羊毛、床、门、高草）转换为扁平化后的独立方块模型；
- 对复杂的 `log.json` / `log2.json` 原木状态保留原文件并报警，避免破坏用户多向材质意图；
- 为未提供方块状态文件的旧包模型生成前置别名映射（如 `silver_wool → light_gray_wool`）。
