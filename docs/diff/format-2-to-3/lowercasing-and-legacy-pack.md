# 文件名小写化规范与 LegacyResourcePack 机制

> 依据源码补丁：[1.10.2@feather..16w32a@feather.patch](../../../refer/diff/1.10.2@feather..16w32a@feather.patch)
> 核心涉及文件：
> - `net/minecraft/client/resource/pack/LegacyResourcePack.java`（新增类，补丁行号 `4050–4109`）
> - `net/minecraft/client/resource/pack/ResourcePacks.java`（补丁行号 `4107–4128`）
> - `net/minecraft/client/resource/language/LanguageManager.java`（补丁行号 `3985–4005`）

---

## 一、 变革背景：为什么 Minecraft 必须强制全小写？

在 1.11（快照 `16w32a`）之前，Minecraft 对资源路径的大小写规范并不严格：
- Windows 操作系统的 NTFS / FAT 文件系统默认是**大小写不敏感（Case-Insensitive）**的，`Stone.png`、`stone.png`、`STONE.PNG` 能命中同一个磁盘文件；
- 但 Linux（ext4 等）与 macOS（APFS/HFS+ 区分大小写配置）是**大小写严格敏感（Case-Sensitive）**的。
- 许多在 Windows 上制作的资源包使用了大写字母（如 `Textures/Blocks/`、`Cobblestone.png`、`models/item/DiamondSword.json`），在 Windows 上运行正常，一旦部署到 Linux 服务器或被 Mac/Linux 玩家加载，便会出现大量的 `FileNotFoundException`，贴图丢失变为紫黑网格，模型丢失变为默认紫黑块。
- 同时，语言文件普遍沿用 ISO 标准命名 `zh_CN.lang`、`en_US.lang`、`de_DE.lang`，其中语言代号小写、国家/地区代号大写。

为了在跨平台、多操作系统以及未来的网络资源分发中确立绝对一致的资源寻址标准，Mojang 在 `16w32a` 启动了**资源全小写化革命**，将资源格式版本号从 `2` 提升至 `3`，并在规范中规定**所有资源路径、文件名和标识符必须使用全小写字符**。

---

## 二、 原版应对旧包的运行时设计：`LegacyResourcePack`

面对存量的数以万计的 format 2 旧资源包，原版并未要求必须升级才能进入游戏，而是在客户端引入了装饰者模式的包装类：`LegacyResourcePack`。

### 1. 拦截与包装时机（`ResourcePacks.java:4110–4128`）

在 `ResourcePacks.java` 构建资源包实例的工厂方法 `constructPack(File file)` 中，原版加入了对元数据格式号的探测：

```java
private ResourcePack constructPack(File file) {
    ResourcePack resourcePack;
    if (file.isDirectory()) {
        resourcePack = new DirectoryResourcePack(file);
    } else {
        resourcePack = new ZippedResourcePack(file);
    }

    try {
        ResourcePackMetadata resourcePackMetadata = resourcePack.getMetadataSection(this.metadataSerializers, "pack");
        // 关键分支：检测到 pack_format == 2 时，使用 LegacyResourcePack 进行包裹
        if (resourcePackMetadata != null && resourcePackMetadata.getFormat() == 2) {
            return new LegacyResourcePack(resourcePack);
        }
    } catch (Exception var4) {
    }

    return resourcePack;
}
```

### 2. 核心补丁逻辑：`fixLocation`（`LegacyResourcePack.java:4077–4092`）

`LegacyResourcePack` 实现了标准的 `ResourcePack` 接口，但在向底层委托 `getResource`（方法 `a`）与 `hasResource`（方法 `b`）时，对传入的 `Identifier` 注入了 `fixLocation` 修正函数：

```java
private Identifier fixLocation(Identifier identifier) {
    String string = identifier.getPath();
    // 仅拦截语言文件：以 lang/ 开头、以 .lang 结尾，且排除特殊的施瓦本语 swg_de.lang
    if (!"lang/swg_de.lang".equals(string) && string.startsWith("lang/") && string.endsWith(".lang")) {
        int i = string.indexOf(95); // 寻找下划线 '_'
        if (i != -1) {
            // 将下划线之后的地区代号部分转回大写！
            // 例：lang/zh_cn.lang -> lang/zh_CN.lang；lang/en_us.lang -> lang/en_US.lang
            final String string2 = string.substring(0, i + 1)
                    + string.substring(i + 1, string.indexOf(46, i)).toUpperCase()
                    + ".lang";
            return new Identifier(identifier.getNamespace(), "") {
                public String a() {
                    return string2;
                }
            };
        }
    }

    return identifier;
}
```

#### 关键源码细节：
1. **为什么排除 `"lang/swg_de.lang"`？**
   - 绝大多数语言代码格式均为 `xx_YY`（如中文 `zh_CN`、美式英语 `en_US`、德语 `de_DE`），下划线后为 2 位大写国家代码；
   - 只有德国施瓦本语（Swabian German）在游戏内的官方代码为 `swg_de`，其下划线后原本就是小写 `de`。若盲目将其转为大写 `swg_DE` 反而会导致在旧包中寻址失败，因此原版源码硬编码排除了这一特例。
2. **为什么使用匿名内部类重写 `getPath()`？**
   - `Identifier` 的构造函数在内部会做规范化校验；为了直接返回已拼合好的含有大写字母的目标路径，源码直接创建了一个匿名 `Identifier` 子类，覆盖其获取路径的抽象方法。

---

## 三、 原版 `LegacyResourcePack` 的致命局限性

从源码实现可以看出，原版的向下兼容方案存在非常严重的**脆弱性与技术债**：

1. **原版只救了语言文件，其余大写资源完全不兜底！**
   - `fixLocation` 的 `if` 门控条件严格限定为 `lang/*.lang`；
   - 如果一个 1.9/1.10 旧资源包在纹理中包含了大写（例如 `textures/blocks/Stone.png` 或 `textures/items/Apple.png`），或者在模型 JSON 中包含了大写路径，16w32a 的原版客户端**根本不做任何修复**。在 Linux 或 macOS 运行环境下，这些材质将全部因大小写不匹配而丢失！
2. **模型 JSON 内部引用依然是破损的**：
   - 即使文件系统大小写不敏感，如果一个模型 JSON（`assets/minecraft/models/item/diamond_sword.json`）内部写着 `"layer0": "Items/Diamond_Sword"`，而模型加载器在 1.11 开始统一向资源管理器索取小写资源，引用链依然会发生断裂。
3. **运行时开销与后续版本废弃**：
   - 每次资源包查询都产生额外的字符串处理和对象分配；更关键的是，到了 1.13 扁平化重构时，原版彻底删除了 `LegacyResourcePack`，直接放弃了对 format 2 的容错。

---

## 四、 语言管理器的全小写重构（`LanguageManager.java`）

配合资源小写化，客户端的本地化中心 `LanguageManager` 同步修改了核心常量：

```java
// LanguageManager.java:50–54
public void a(ResourceManager resourceManager) {
-   List<String> list = Lists.newArrayList(new String[]{"en_US"});
-   if (!"en_US".equals(this.currentCode)) {
+   List<String> list = Lists.newArrayList(new String[]{"en_us"});
+   if (!"en_us".equals(this.currentCode)) {
        list.add(this.currentCode);
    }
    // ...
}

// LanguageManager.java:72–75
public Language getLanguage() {
-   String string = this.languages.containsKey(this.currentCode) ? this.currentCode : "en_US";
+   String string = this.languages.containsKey(this.currentCode) ? this.currentCode : "en_us";
    return (Language)this.languages.get(string);
}
```
客户端不仅不再请求 `en_US`，同时原版内置的全部 `.lang` 文件也全部重命名为小写。

---

## 五、 ViaResourcePack `case 3` 的工程实现方案

ViaResourcePack 没有采取原版那种“在内存中做局部只读拦截、不管其余文件”的残缺方案，而是在 [ClassicPackUpgrades.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicPackUpgrades.java) 中实现了**一次性深层物理全小写化重构**：

### 1. 物理文件全小写化（`lowercaseAssets`）
```java
// 扫描 assets/ 下所有文件
for (String file : files) {
    if (!file.startsWith("assets/")) continue;
    // 字符集安全校验：禁止奇偶特殊字符
    if (!file.matches("assets/[A-Za-z0-9_.-]+/[A-Za-z0-9/_.-]+")) {
        workspace.warnFormat(3, file, "目标资源 ID 不支持原路径中的字符；保留原文件");
        continue;
    }
    String target = UpgradeWorkspace.fold(file); // 转换为全小写
    if (!file.equals(target)) {
        changes.put(file, target);
    }
}
workspace.moveFiles(changes); // 执行物理重命名
```

### 2. JSON 内部引用深度改写（`ClassicAssetRewriter`）
改完物理文件名后，调用 AST 重写器遍历包内所有 JSON：
- **模型文件（`models/**/*.json`）**：
  - 改写 `textures` 贴图映射中的所有值：`ClassicAssetRewriter.lowercaseId`；
  - 改写 `parent` 继承父模型路径：转换为小写。
- **方块状态（`blockstates/*.json`）**：
  - 改写 `variants` 与 `multipart` 中指向的模型路径（`lowercaseStateModelId`）。

### 3. `pack.mcmeta` 语言元数据规范化（`lowerLanguageMetadata`）
解析 `pack.mcmeta` 中的 `language` 节点：
- 将自定义语言键（如 `"zh_CN": { ... }`）转换为小写（`"zh_cn"`）；
- 严格进行碰撞检测：若包内不慎同时声明了 `"zh_CN"` 与 `"zh_cn"`，抛出明确异常拒绝破坏性合并，确保元数据绝对健全。
