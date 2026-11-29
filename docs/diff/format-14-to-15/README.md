# Format 14 → 15 源码级变更分析（23w16a → 23w17a 快照周期）

本文档基于反混淆源码补丁 `refer/diff/23w16a@mojmap..23w17a@mojmap.patch`（包含 61 个修改类文件，+1139 / -879 行变更），系统梳理 Minecraft 资源包格式从 **Format 14** 跃迁至 **Format 15** 的核心定义变化、字体渲染子系统全盘重构（`legacy_unicode` 废弃与 `unihex` / `reference` 引入）、演职员名单与终末之诗（`WinScreen`）数据结构突变，以及客户端渲染底座的架构调整。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 快照 23w16a（Format 14，1.20 开发中期的稳定格式基准）；
  - **目标基准**：Minecraft 快照 23w17a（Format 15，正式将客户端资源包格式提升至 `pack_format: 15`，确立 1.20 字体新体系）。
- **版本声明特征**：
  - 快照 23w17a 正式宣告废弃沿用十余年的经典位图 Unicode 字体格式（`legacy_unicode`），改用 GNU Unifont HEX 格式的全新提供器 `unihex`；
  - 引入 `reference` 字体引用架构与基于 DAG 有向无环图的拓扑排序依赖解析器；
  - 终末之诗演职员名单（`texts/credits.json`）顶层层级重构，在章节与职位间新增 `disciplines` 领域数组；
  - 客户端全局重构将 `Entity.level` 公共字段封装为 `Entity.level()` 访问方法（引发 40 余个类的代码调用变更）。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**），本次变更分类判定如下：

### 2.1 B 类：素材拆分与定义变更（需介入迁移与兼容适配）

1. **经典 Unicode 字体废弃与 Unihex 架构替换（`legacy_unicode` → `unihex`）**：
   - **历史定义**：采用 256 张 `unicode_page_XX.png`（256×256）网格切片图与 65536 字节的二进制间距表 `glyph_sizes.bin`（每字节高 4 位为 left，低 4 位为 right）；在 `font/*.json` 中声明为 `"type": "legacy_unicode"`。
   - **新版定义**：`LegacyUnicodeBitmapsProvider.java` 被物理彻底删除，客户端完全不再识别 `legacy_unicode` 字段；新增 `UnihexProvider.java`，原生解析 GNU Unifont 16 进制字符点阵（支持 `.zip` 容器或单个 `.hex`），并通过 `size_overrides` 结构精细覆盖字宽。
   - **ViaResourcePack 应对**：由 `ClassicUnicodeFonts.java` 实现了高保真还原算法：
     - 从旧材质包的 `unicode_page_XX.png` 提取二值单色点阵并打包为确定性时间戳（0L）的 ZIP 归档 `viarp:font/migration/legacy_unicode/...glyphs.zip`；
     - 读取 `glyph_sizes.bin` 并合并相邻连续相同间距的码点区间，生成目标格式合法的 `size_overrides`（规避 1.20+ 解码器对 `from == to` 单点区间的拒绝）；
     - 将 `legacy_unicode` 提供器原地改写为 `unihex` 并指向合成的 hex 文件；
     - 针对无显式 font JSON 但包含裸 `glyph_sizes.bin` 或 `unicode_page_*.png` 的旧包，合成并写入 `assets/minecraft/font/include/unifont.json` 兜底。
2. **终末之诗演职员名单层级变更（`texts/credits.json`）**：
   - **历史定义**：章节对象直接挂载职位名单数组：`"titles": [ { "title": "...", "names": [...] } ]`。
   - **新版定义**：`WinScreen.java:198` 变更为：`jsonObject.getAsJsonArray("disciplines")`，要求在章节与职位间嵌套一层 `disciplines` 对象，格式为 `[ { "discipline": "...", "titles": [...] } ]`。若旧包提供旧格式 `credits.json`，在新版反序列化时将直接抛出 `NullPointerException` 导致黑屏或无法正常播放名单。
   - **ViaResourcePack 现状与对比**：当前在 `ClassicPackUpgrades.java` 中通过 `workspace.warnFormatFile(15, VANILLA + "texts/credits.json", ...)` 发出诊断告警。由于新版允许 `discipline` 字段为空字符串 `""` 且不绘制任何额外黄色标题或空行，将旧版 `titles` 自动包装进 `{"discipline": "", "titles": ...}` 在技术上完全可保真迁移，避免游戏崩溃。

### 2.2 A 类：纯增量新内容与渲染引擎重构（遵循红线 12 无需后向补全）

1. **字体依赖拓扑排序与 `reference` 提供器引入**：
   - `FontManager.java` 改为实现 `PreparableReloadListener`，引入 `DependencySorter` 处理 font 间的依赖图；`ProviderReferenceBuilder.java` 引入 `"type": "reference"` 提供器允许引用其他字体定义。属于新版资源包的高阶扩展特性，旧包无需使用。
2. **`CodepointMap` 结构与字体渲染管线抽离**：
   - `CodepointMap.java` 替代 `Int2ObjectMap` 进行码点索引加速；`GlyphRenderTypes.java` 集中管理正常、透视与多边形偏移渲染层。属于内部性能优化。
3. **终末之诗键盘反向回滚（Up 方向键）**：
   - `WinScreen.java:84` 监听 GLFW 265（上方向键）将 `direction` 置为 `-1`，实现名单向上倒带。纯交互逻辑。
4. **客户端全局 `level` 字段方法化封装**：
   - 全局将 `player.level`、`localPlayer.level` 改写为 `player.level()`、`localPlayer.level()`，涉及 40 余个渲染器和实体类，无资源格式变动。
5. **安全认证异常类重命名**：
   - `SkinManager.java` 捕获 `InsecurePublicKeyException` 替代 `InsecureTextureException`。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [font-system-and-unihex.md](font-system-and-unihex.md) | `legacy_unicode` 废弃、`UnihexProvider` 点阵规范、`size_overrides` 区间计算、`reference` 引用与 ViaResourcePack 还原迁移实现分析 | `FontManager.java`、`LegacyUnicodeBitmapsProvider.java`、`UnihexProvider.java`、`ClassicUnicodeFonts.java` |
| [credits-and-winscreen.md](credits-and-winscreen.md) | `WinScreen.java` 演职员名单 `disciplines` 层级重构、NPE 崩溃风险、反向滚动机制与迁移完整性评估 | `WinScreen.java`、`ClassicPackUpgrades.java` |
