# 文件名小写化规范与 LegacyV2Adapter 机制

> 依据源码补丁：[1.10.2@mcp..1.11@mcp.patch](../../../refer/diff/1.10.2@mcp..1.11@mcp.patch)
> 核心涉及文件：
> - `net/minecraft/client/resources/LegacyV2Adapter.java`（新增类，补丁行号 `14547–14618`）
> - `net/minecraft/client/resources/ResourcePackRepository.java`（补丁行号 `14693–14870`）
> - `net/minecraft/client/resources/FolderResourcePack.java`（补丁行号 `14391–14468`）
> - `net/minecraft/client/resources/FileResourcePack.java`（补丁行号 `14371–14390`）
> - `net/minecraft/client/resources/DefaultResourcePack.java`（补丁行号 `14314–14350`）
> - `net/minecraft/client/resources/LanguageManager.java`（补丁行号 `14488–14546`）

---

## 一、 变革背景：为什么 Minecraft 必须强制全小写？

在 1.11 之前，Minecraft 对资源路径的大小写规范并不严格：
- Windows 系统底层文件系统（NTFS/FAT32）默认是**大小写不敏感（Case-Insensitive）**的，读取 `Stone.PNG` 与 `stone.png` 完全等价；
- Linux 与 macOS（部分分区）底层文件系统是**大小写严格敏感（Case-Sensitive）**的。

这导致了极其严重的跨平台兼容性分裂：许多创作者在 Windows 平台制作资源包，在模型 JSON 中引用了 `stone.png`，但实际贴图文件名为 `Stone.png`，在 Windows 上游玩完全正常；然而一旦分发给 Linux/macOS 玩家，或部署在 Linux 服务器上，游戏就会因找不到文件而报出紫黑丢失纹理错误。

为了从根源上彻底终结这一跨平台顽疾，Mojang 在 1.11（格式 3）做出了决定：**所有资源命名空间、路径和文件名强制规范为全小写（`Locale.ROOT`）**。

---

## 二、 源码实证：原版如何强制校验与防穿透

源码补丁展示了原版在 `FolderResourcePack`、`FileResourcePack` 以及 `DefaultResourcePack` 中构筑的严密防线：

### 1. `FolderResourcePack.validatePath`：利用规范路径挫败 Windows 大小写不敏感

在 `net/minecraft/client/resources/FolderResourcePack.java` 中，Mojang 新增了一个关键的静态校验方法：

```java
private static final boolean ON_WINDOWS = Util.getOSType() == EnumOS.WINDOWS;
private static final CharMatcher BACKSLASH_MATCHER = CharMatcher.is('\\');

protected static boolean validatePath(File file, String string) throws IOException {
   String string2 = file.getCanonicalPath();
   if (ON_WINDOWS) {
      string2 = BACKSLASH_MATCHER.replaceFrom(string2, '/');
   }

   return string2.endsWith(string);
}
```

**机制深度解析**：
- 当客户端按小写路径 `string`（例如 `assets/minecraft/textures/blocks/stone.png`）调用 `new File(this.resourcePackFile, string)` 时，在 Windows 下即使磁盘上的实际物理文件是 `assets/minecraft/textures/blocks/Stone.PNG`，`file.isFile()` 依然会返回 `true`！
- 但 `file.getCanonicalPath()` 会向操作系统内核查询该文件的**真实规范物理路径**（保留磁盘上的真实大小写形式，如 `.../Stone.PNG`）；
- 通过 `string2.endsWith(string)` 进行严格的尾部匹配断言，如果磁盘上的大小写与传入的全小写路径不匹配，该方法直接返回 `false`！
- 随后 `getFile(string)` 返回 `null`，`getInputStreamByName` 直接抛出 `ResourcePackFileNotFoundException`。
- **这标志着：即使在 Windows 平台上，原版 1.11 也通过规范路径反查强制实现了大小写敏感检查！**

此外，在 `DefaultResourcePack.java`（行 `14314–14350`）的 `getResourceStream` 中，原版甚至同样引入了 `FolderResourcePack.validatePath` 校验，确保内置 jar 内的资源也不得有任何大小写偏差。

### 2. `FileResourcePack`：Zip 包命名空间小写校验

在 `net/minecraft/client/resources/FileResourcePack.java`（行 `14371–14390`）中：

```java
String string2 = (String)list.get(1);
if (string2.equals(string2.toLowerCase(Locale.ROOT))) {
   set.add(string2);
} else {
   this.logNameNotLowercase(string2);
}
```

遍历 ZipEntry 时，提取命名空间（`assets/<namespace>/`），若不等于全小写，直接记录告警 `ResourcePack: ignored non-lowercase namespace: {} in {}` 并拒绝将其作为合法资源域注册。

---

## 三、 `LegacyV2Adapter` 的机制与局限性

为了让大量声明为格式 2（`pack_format: 2`）的旧资源包不至于在 1.11 瞬间完全崩溃，客户端在 `ResourcePackRepository` 中引入了向下兼容适配器：

### 1. 拦截注入点：`ResourcePackRepository.java`（行 `14741–14760`）

```java
private IResourcePack getResourcePack(File file) {
   IResourcePack iResourcePack;
   if (file.isDirectory()) {
      iResourcePack = new FolderResourcePack(file);
   } else {
      iResourcePack = new FileResourcePack(file);
   }

   try {
      PackMetadataSection packMetadataSection = iResourcePack.getPackMetadata(this.rprMetadataSerializer, "pack");
      if (packMetadataSection != null && packMetadataSection.getPackFormat() == 2) {
         return new LegacyV2Adapter(iResourcePack);
      }
   } catch (Exception var4) {
   }

   return iResourcePack;
}
```

### 2. 核心实现：`LegacyV2Adapter.java`（行 `14547–14618`）

```java
package net.minecraft.client.resources;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.resources.data.MetadataSerializer;
import net.minecraft.util.ResourceLocation;

public class LegacyV2Adapter implements IResourcePack {
   private final IResourcePack pack;

   public LegacyV2Adapter(IResourcePack iResourcePack) {
      this.pack = iResourcePack;
   }

   @Override
   public InputStream getInputStream(ResourceLocation resourceLocation) throws IOException {
      return this.pack.getInputStream(this.fudgePath(resourceLocation));
   }

   private ResourceLocation fudgePath(ResourceLocation resourceLocation) {
      String string = resourceLocation.getResourcePath();
      if (!"lang/swg_de.lang".equals(string) && string.startsWith("lang/") && string.endsWith(".lang")) {
         int i = string.indexOf(95); // 查找下划线 '_'
         if (i != -1) {
            // 将下划线后、扩展名前的国家/地区码转回大写
            final String string2 = string.substring(0, i + 1) + string.substring(i + 1, string.indexOf(46, i)).toUpperCase() + ".lang";
            return new ResourceLocation(resourceLocation.getResourceDomain(), "") {
               @Override
               public String getResourcePath() {
                  return string2;
               }
            };
         }
      }

      return resourceLocation;
   }

   @Override
   public boolean resourceExists(ResourceLocation resourceLocation) {
      return this.pack.resourceExists(this.fudgePath(resourceLocation));
   }

   @Override
   public Set<String> getResourceDomains() {
      return this.pack.getResourceDomains();
   }

   @Nullable
   @Override
   public <T extends IMetadataSection> T getPackMetadata(MetadataSerializer metadataSerializer, String string) throws IOException {
      return this.pack.getPackMetadata(metadataSerializer, string);
   }

   @Override
   public BufferedImage getPackImage() throws IOException {
      return this.pack.getPackImage();
   }

   @Override
   public String getPackName() {
      return this.pack.getPackName();
   }
}
```

### 3. `fudgePath` 关键细节剖析

1. **仅针对语言文件**：
   `fudgePath` 仅匹配 `string.startsWith("lang/") && string.endsWith(".lang")`。如果资源是贴图、模型或声音，它直接返回原路径，**不做任何大小写回退**！
2. **下划线后大写化**：
   在 1.10.2 及以前，语言文件名格式为 `语言代码_国家代码.lang`（如 `en_US.lang`、`zh_CN.lang`）。1.11 引擎向资源包请求的是小写 `lang/en_us.lang`，当旧包被 `LegacyV2Adapter` 包装后，会将查询路径动态改写为 `lang/en_US.lang`，从而成功命中旧包中的大写语言文件。
3. **`swg_de.lang` 豁免特例**：
   代码特意排除了 `"lang/swg_de.lang"`（施瓦本德语，Swabian German），因为该语言代码在 Mojang 官方语言列表中本来就没有大写国家后缀，若盲目大写转成 `swg_DE.lang` 反而会导致找不到文件。

### 4. 原版适配器的致命局限

原版的 `LegacyV2Adapter` 仅仅解决了一件事：**旧包的语言文件在 1.11 不会因为国家码大写而失效**。
对于旧包中可能存在的大写纹理（如 `textures/blocks/Stone.png`）、大写模型（`models/item/Bow.json`）以及大写声音路径，原版**一概不提供回退**。由于 1.11 客户端通过全小写请求资源，并在 Windows 上增加了 `validatePath` 校验，旧包中所有非小写的非语言资源将**彻底丢失（紫黑格）或抛出异常**。

---

## 四、 `LanguageManager` 全小写化联动

在 `net/minecraft/client/resources/LanguageManager.java`（行 `14488–14546`）中：

```java
@Override
public void onResourceManagerReload(IResourceManager iResourceManager) {
   List<String> list = Lists.newArrayList(new String[]{"en_us"});
   if (!"en_us".equals(this.currentLanguage)) {
      list.add(this.currentLanguage);
   }
   // ...
}

public Language getCurrentLanguage() {
   String string = this.languageMap.containsKey(this.currentLanguage) ? this.currentLanguage : "en_us";
   return (Language)this.languageMap.get(string);
}
```

- 默认语言代码从硬编码的 `"en_US"` 全面改为小写 `"en_us"`；
- 所有语言包的查找链完全基于小写标识符展开。

---

## 五、 与 ViaResourcePack 转换实现的对照

ViaResourcePack 并没有采用原版那种仅在内存中针对语言文件做动态伪装的脆弱方式，而是在 `ClassicPackUpgrades.lowercaseAssets` 中执行了彻底的物理规范化迁移：

### 1. 物理重命名（`workspace.moveFiles`）

- 扫描资源包中所有 `assets/` 下的文件；
- 校验字符集合法性（`assets/[A-Za-z0-9_.-]+/[A-Za-z0-9/_.-]+`）；
- 使用 `UpgradeWorkspace.fold` 对文件名和目录执行确定性 ASCII 小写重命名，并捕获大小写冲突；
- 一次性将所有大写的贴图、模型、语言文件物理重命名为全小写，直接在源头满足 1.11 的 `FolderResourcePack.validatePath` 与 ZipEntry 校验。

### 2. JSON 内部引用级联重写（`ClassicAssetRewriter.rewriteAssets`）

原版的 `LegacyV2Adapter` 无法重写模型 JSON 内部的引用。ViaResourcePack 深入解析：
- `models/item/*.json` 与 `models/block/*.json` 中的 `parent` 与 `textures` 字典；
- `blockstates/*.json` 中的 `model` 属性；
将其引用的所有资源 ID 通过 `ClassicAssetRewriter.lowercaseId` 同步小写化，确保不会出现「磁盘文件已小写，但模型内部仍引用大写 ID 导致紫黑」的隐式断裂。

### 3. 元数据语言小写化（`lowerLanguageMetadata`）

检查 `pack.mcmeta` 中的 `language` 节点，将旧格式中声明的大写语言代码（如 `"en_US"`）递归小写化为 `"en_us"`，使 1.11 的 `LanguageManager` 能够顺利挂载自定义语言。

| 转换维度 | 原版 1.11 内置 `LegacyV2Adapter` | ViaResourcePack 转换实现 |
| --- | --- | --- |
| 物理文件与目录 | 不修改（保持原样） | 物理递归重命名为全小写（`workspace.moveFiles`） |
| Windows 路径校验 | 容易被 `validatePath` 拦截报错 | 彻底消除大小写不一致，完美通过 `validatePath` |
| 大写纹理/模型 | 无法生效（紫黑格） | 纹理、模型与声音全面小写适配 |
| 模型内部 ID 引用 | 无法处理 | 递归重写 JSON 内部引用（`rewriteAssets`） |
| 语言文件兼容 | 仅动态回退 `lang/*.lang` | 物理小写化并同步更新 `pack.mcmeta` 语言键 |
| 后续格式链支持 | 无法支持后续格式（1.13+） | 转换为标准格式 3，平滑支持后续的 3→4（扁平化）升级 |
