# Format 11 → 12 源码级变更分析（22w44a → 22w45a / 1.19.3 快照）

本文档基于反混淆源码补丁 `refer/diff/22w44a@mojmap..22w45a@mojmap.patch`（包含 89 个修改类文件，+1,099 / -838 行变更），系统梳理 Minecraft 资源包格式从 **Format 11** 跃迁至 **Format 12** 的核心定义变化、恼鬼（Vex）模型重构、数据驱动图集（Atlas JSON）引入与 UI 控件调整。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 快照 22w44a（Format 11，1.19.3 开发周期的最后格式 11 快照）；
  - **目标基准**：Minecraft 快照 22w45a（Format 12，正式声明 `pack_format: 12`，后续覆盖 1.19.3 正式版全周期至 23w07a）。
- **版本声明特征**：
  - 22w45a 宣布资源包格式由 11 递增为 12。
  - 伴随格式升号，原版推出了恼鬼（Vex）模型悦灵化重做、新默认玩家皮肤扩展，以及贴图图集 JSON 配置文件（`assets/<namespace>/atlases/*.json`）。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**），本次变更分类判定如下：

### 2.1 B 类：破坏性布局重构与规范变更（需介入迁移与人工告警）

1. **图集配置数据驱动化（Atlas Configuration JSON）**：
   - 格式 12 正式确立了图集 JSON 配置文件（如 `assets/minecraft/atlases/blocks.json`）。原版默认仅扫描 `block/`、`item/`、`entity/conduit/` 等标准目录；自定义模型中若引用了非标目录纹理，必须在图集中显式注册，否则直接紫黑缺失。
   - **ViaResourcePack 应对**：在格式 12 节点调用 `upgradeAtlas`，自动静态分析包内所有自定义模型，将非标目录且确定存在的贴图提取为 `single` 规则写入 `atlases/blocks.json`，无需用户手动编写。
2. **恼鬼（Vex）模型与 UV 贴图重构**：
   - 恼鬼模型从人形基类（`HumanoidModel`，64×64 纹理）彻底重写为层级模型（`HierarchicalModel`，32×32 纹理），外观与骨骼向悦灵（Allay）看齐，旧贴图坐标彻底错位。
   - **ViaResourcePack 应对**：恼鬼模型与贴图属于游戏原版模型架构颠覆，旧包贴图按原样保留，遵循精简诊断准则，不再输出格式警告。
3. **创造模式标签页尺寸与贴图坐标微调**：
   - 创造模式物品栏每个标签页宽度从 28 像素缩窄至 26 像素（`TAB_WIDTH: 28 -> 26`），导致原有 `textures/gui/container/creative_inventory/tabs.png` 坐标排布出现偏差。
   - **ViaResourcePack 应对**：在格式 12 节点调用 `ClassicCreativeTabsUpgrade`，通过特征采样精准识别旧版 28 像素布局；以对称轴为基准裁切中心 2 像素，无损保留两侧外边框与高光，将每行 7 列标签页自适应重排至 26 像素新步长，彻底解决标签错位与撕裂，且全面适配高清倍率。

### 2.2 A 类：纯增量新内容与引擎重构（遵循红线 12 无需后向补全）

1. **默认玩家皮肤扩充**：
   - `DefaultPlayerSkin.java` 从旧版 Steve/Alex 扩增为 9 种默认形象（Makena, Efe, Noor, Kai, Ari, Sunny, Zuri, Steve, Alex），分 `wide` 与 `slim` 两种体型共 18 张新贴图。
   - **红线 12 判定**：旧资源包未声明过此类新皮肤，完全由游戏客户端原版资产兜底，无需后向合成。
2. **UI 控件工具提示（Tooltip）重构**：
   - 引入专用的 `Tooltip.java` 组件，并在 `AbstractWidget` 基类中统一 `setTooltip` 与无障碍阅读支持，属于内部代码重构，不改变任何资源包资产定义。
3. **注册表引用现代化**：
   - 客户端大量静态引用从 `Registry.*` 切换至 `BuiltInRegistries.*`，属于引擎底层代码整理。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [vex-and-player-skins.md](vex-and-player-skins.md) | 恼鬼模型重做与 32×32 UV 颠覆剖析、诊断告警机制、默认玩家皮肤扩增体系 | `VexModel.java`、`VexRenderer.java`、`DefaultPlayerSkin.java` |
| [atlas-system-and-creative-tabs.md](atlas-system-and-creative-tabs.md) | 数据驱动图集配置（Atlas JSON）、ViaResourcePack 自动补齐 `single` 图集规则、创造模式标签页 26px 调整与 Tooltip 系统 | `CreativeModeInventoryScreen.java`、`Tooltip.java`、`ClassicPackUpgrades.java` (`upgradeAtlas`) |
