# 字体系统架构全盘重构：Unihex 点阵、引用提供器与拓扑解析

---

## 1. 源码变更背景与事实

在 Minecraft 快照 **23w17a** 中，Mojang 对客户端字体子系统（`net.minecraft.client.gui.font`）进行了自 1.13 字体格式化以来的最大规模重构。沿用十余年的经典位图 Unicode 字体读取器 `LegacyUnicodeBitmapsProvider.java` 被物理彻底删除（补丁原文位于 `refer/diff/23w16a@mojmap..23w17a@mojmap.patch:1179`，纯删除 302 行），由基于 GNU Unifont 规范的十六进制点阵提供器 `UnihexProvider.java`（+528 行）与基于 DAG 的字体引用提供器 `ProviderReferenceBuilder.java`（+31 行）全面接管。

### 1.1 核心枚举与架构映射演进

`GlyphProviderBuilderType.java` 明确展示了提供器类型的更替：

```diff
--- a/net/minecraft/client/gui/font/providers/GlyphProviderBuilderType.java
+++ b/net/minecraft/client/gui/font/providers/GlyphProviderBuilderType.java
@@ -12,7 +12,8 @@
    BITMAP("bitmap", Builder::fromJson),
    TTF("ttf", TrueTypeGlyphProviderBuilder::fromJson),
    SPACE("space", SpaceProvider::builderFromJson),
-   LEGACY_UNICODE("legacy_unicode", net.minecraft.client.gui.font.providers.LegacyUnicodeBitmapsProvider.Builder::fromJson);
+   UNIHEX("unihex", net.minecraft.client.gui.font.providers.UnihexProvider.Builder::fromJson),
+   REFERENCE("reference", ProviderReferenceBuilder::fromJson);
```

---

## 2. 新旧字体系统核心机制解构

### 2.1 经典 Unicode 字体机制（Format 14 及以前）

- **数据构成**：
  - 256 张 `unicode_page_XX.png` 图片，每张尺寸严格为 256×256，排列为 16×16 网格（每个字符占 16×16 像素格子）；
  - 单一二进制文件 `glyph_sizes.bin`，长度恰好为 65536 字节（对应 BMP 平面 65536 个基本码点）。每个字节的高 4 位表示左侧裁剪留白（`left`），低 4 位表示右侧裁剪留白（`right`），字符显示宽度由 `(right - left) / 2 + 1` 决定；
- **渲染与解析缺陷**：
  - 读取器以灰度/透明度阈值二值化像素点阵，但由于依赖散装 PNG，纹理体积庞大（数百张切片图），解压和装载时间极长；
  - 缺乏统一字体引用机制，不同语言字库无法按需插拔。

### 2.2 Unihex 字体机制（Format 15 / 23w17a+）

- **文件格式**：
  - 基于 GNU Unifont 标准 `.hex` 文件格式（或打包为 `.zip` 容器以节省空间并加速流式读取）；
  - 每行代表一个码点的点阵，格式为 `<4位或5位十六进制码点>:<十六进制点阵数据>`；
  - 高度固定为 16 像素：
    - **半宽字符（8px 宽）**：每行由 16 个字节组成（32 个十六进制字符），每字节的 8 位对应一行的 8 个像素点；
    - **全宽字符（16px 宽）**：每行由 32 个字节组成（64 个十六进制字符），每两字节的 16 位对应一行的 16 个像素点；
    - 同时也支持 24px（96 字符）与 32px（128 字符）宽度的超宽字形点阵；
- **字宽覆盖结构（`size_overrides`）**：
  - 由 `UnihexProvider.java` 中的 `SizeOverride` 记录集定义，替代以往的 `glyph_sizes.bin`：
    ```json
    {
      "type": "unihex",
      "hex_file": "minecraft:font/include/unifont.zip",
      "size_overrides": [
        {
          "from": "\u0000",
          "to": "\u007f",
          "left": 0,
          "right": 7
        }
      ]
    }
    ```
  - **重要边界限制**：`UnihexProvider` 的编解码器在校验时要求 `from <= to`；在特定版本的严格反序列化时，若区间仅包含单一字符（`from == to`），部分序列化框架会拒绝或报错，通常需扩大区间至相邻未定义字符或正确构造闭区间。

### 2.3 引用提供器与拓扑依赖排序（`FontManager.java`）

```diff
--- a/net/minecraft/client/gui/font/FontManager.java
+++ b/net/minecraft/client/gui/font/FontManager.java
@@ -47,7 +47,7 @@
-public class FontManager implements AutoCloseable {
+public class FontManager implements PreparableReloadListener, AutoCloseable {
```

- **引用解耦（`ProviderReferenceBuilder`）**：
  - 允许在字体配置中直接声明 `"type": "reference", "id": "minecraft:include/space"`，将公共字符集抽离为复用组件；
- **依赖拓扑排序（`DependencySorter`）**：
  - `FontManager` 统一在 `reload` 阶段使用 `DependencySorter` 构建字体间的 DAG 有向无环图，自动计算加载顺序，并在检测到循环引用或丢失依赖时记录错误回退。

### 2.4 码点索引与渲染类型隔离（`CodepointMap` & `GlyphRenderTypes`）

- **`CodepointMap.java`**（+112 行）：
  - 替代原有的 `it.unimi.dsi.fastutil.ints.Int2ObjectMap`，基于分块二维稀疏数组优化 BMP 与常用平面的码点索引查询，大幅降低高频文本渲染时的哈希冲突与装箱开销；
- **`GlyphRenderTypes.java`**（+29 行）：
  - 将原本分散在 `BakedGlyph` 中的渲染层参数解耦，统一提供 `select(Font.DisplayMode)` 策略，明确隔离正常绘制、透视绘制（`SEE_THROUGH`）与多边形偏移（`POLYGON_OFFSET`）图元类型。

---

## 3. ViaResourcePack 对照与迁移实现对比

### 3.1 既有实现：`ClassicUnicodeFonts.java` 深度还原

ViaResourcePack 在 `ClassicUnicodeFonts.java` 中构建了从旧版位图到新版 Unihex 的完整闭环转换器，核心流程如下：

1. **多重输入源感知**：
   - 支持显式在 `font/*.json` 中声明 `"type": "legacy_unicode"` 的字体配置；
   - 兼容历史遗留的“裸包”（未声明任何 font JSON，但直接在根层放置 `font/glyph_sizes.bin` 或 `textures/font/unicode_page_*.png`）。
2. **点阵提取与 HEX 编码**：
   - 逐页校验 256×256 的 `unicode_page_XX.png`，核验样本色深；
   - 读取 16×16 的字符切片，按照灰度/Alpha 状态抽取每行 16 像素点阵并紧凑压缩为十六进制字符（`appendHex`）；
   - 将点阵以时间戳 0L 的完全可复现方式打包为 `glyphs.hex` 并存入 `.zip` 归档。
3. **字宽表压缩与区间合并（`sizeOverrides`）**：
   - 读取 65536 字节的 `widths` 数组；
   - 对相邻且拥有相同 `left`/`right` 边界的码点进行动态连续区间合并（贪心算法连续合并）；
   - 针对单点区间（`low == high`），通过向未定义字形扩展（如 `high + 1`）优雅规避 1.20 解码器对 `from == to` 的边界拒绝。
4. **生成产物与回退保护**：
   - 将原 `font/*.json` 的 `legacy_unicode` 原地置换为 `unihex`；
   - 对裸输入包，合成并写入 `assets/minecraft/font/include/unifont.json` 并在原版 fallback 中激活；
   - 严格遵循内存与字形数量预算（`MAX_GLYPHS = 131072`，`MAX_FONT_JSON = 1MB`），防止超大恶意字体 DoS。

### 3.2 完整性评估结论

| 维度 | 原版 23w17a 需求 | ViaResourcePack 实现 | 判定 |
| :--- | :--- | :--- | :--- |
| **`legacy_unicode` 语法** | 彻底废除，遇旧格式报未知类型错误 | 完全改写为 `unihex`，移除旧字段 `sizes`/`template` | **完全覆盖** |
| **字形点阵还原度** | 需转换为标准 Unifont 点阵 | 像素级二值化抽取并生成合规 `glyphs.hex`，0 偏差 | **完全覆盖** |
| **字宽覆盖准确度** | 依赖 `size_overrides` 指定非默认间距 | 65536 字节完整反向聚合并规避 `from==to` 解码器坑点 | **完全覆盖** |
| **裸包字体兜底** | 原版直接忽略旧路径散装字形 | 自动探测并合成 fallback `unifont.json` 与 include 归档 | **超越原版容错** |
| **安全性与性能** | 资源包拒绝攻击防御 | 预算约束字形数、文件大小与父路径占用探测 | **生产级完备** |
