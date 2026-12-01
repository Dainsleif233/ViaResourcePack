# Format 15 → 16 源码级变更分析（1.20.1 → 23w31a 快照周期）

本文档基于反混淆源码补丁 `refer/diff/1.20.1@mojmap..23w31a@mojmap.patch`（包含 251 个修改类文件，+10777 / -5785 行变更），系统梳理 Minecraft 资源包格式从 **Format 15**（1.20.1）跃迁至 **Format 16**（23w31a 快照）的核心定义变化、**GUI Sprite Atlas（界面精灵图集）切片体系与九宫格/平铺缩放元数据**的全面引入、村民交易界面容器底图重命名、资源包元数据 `supported_formats` 跨版本兼容声明，以及底层渲染与网络协议的重构。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 1.20.1 正式版（Format 15，提交 `3015bd18b21c5f345f0c9b294a687e7a17dd36c3`）；
  - **目标基准**：Minecraft 快照 23w31a（Format 16，提交 `10bf742e1a8fe3cabcfb8ee752279e05328075ee`，首个引入 GUI Sprite 架构的快照版本）。
- **版本声明与核心特征**：
  - **资源包版本升至 16**：`SharedConstants.getCurrentVersion().getPackVersion(PackType.CLIENT_RESOURCES)` 返回 16；
  - **全面瓦解经典 GUI 大图集**：沿用多年的 `widgets.png`、`icons.png`、`bars.png`、`toasts.png`、`tabs.png` 等整块纹理被拆分为位于 `assets/minecraft/textures/gui/sprites/` 下的 360 余个独立 Sprite；
  - **引入 GUI 精灵缩放元数据**：新增 `GuiMetadataSection` 与 `GuiSpriteScaling`，在 `<sprite>.png.mcmeta` 中支持 `stretch`（默认拉伸）、`tile`（网格平铺）与 `nine_slice`（九宫格边框保护拉伸）；
  - **引入 `supported_formats` 元数据**：`pack.mcmeta` 的根 `pack` 对象中正式支持 `supported_formats` 字段，允许资源包声明兼容的格式范围；
  - **村民交易界面容器重命名**：1.14 引入的 `textures/gui/container/villager2.png` 被重命名回经典路径 `textures/gui/container/villager.png`；
  - **对勾图标路径升级**：`textures/gui/checkmark.png` 迁移至 `textures/gui/sprites/icon/checkmark.png`；
  - **底层内核大改**：区块渲染系统物理重构为 `SectionRenderDispatcher`，网络层拆分出配置阶段（`ClientConfigurationPacketListenerImpl`）。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**），本次变更分类判定如下：

### 2.1 B 类：素材拆分与定义变更（需介入迁移与兼容适配）

1. **核心公共 GUI 大图切片为独立 Sprite（`widgets.png`, `icons.png`, `bars.png` 等）**：
   - **历史定义**：界面元素集中在单张 256×256 纹理中，UI 逻辑以静态硬编码 UV 进行裁切渲染。
   - **新版定义**：通过 `assets/minecraft/atlases/gui.json` 组织，由 `GuiSpriteManager` 拼合至 `textures/atlas/gui.png`。`GuiGraphics.blitSprite(...)` 根据 sprite 自身元数据进行九宫格或拉伸绘制。
   - **ViaResourcePack 应对**：由 `GuiAtlasUpgrade`、`ClassicGuiSheets` 与 `ClassicWidgetDetails` 协同完成：
     - **`GuiAtlasUpgrade`**：提取 `widgets.png` 快捷栏与按钮（含九宫格），提取 `icons.png` 准星、攻击指示器、状态条及全套心形变体；
     - **`ClassicGuiSheets`**：提取全部 22 种 `boss_bar/*`、全部 24 态 `advancements/tab_*`、成就框（含带九宫格的 `title_box`）、信标按钮与创造模式物品栏页签；
     - **`ClassicWidgetDetails`**：提取锁定/解锁按钮、复选框、书本翻页按钮与自适应九宫格滑杆手柄；
     - **保护机制**：遇大小写别名或已有目标文件时安全跳过；不放大高清材质的九宫格逻辑数值；官方产出全部落位后删除 1.20.2 起不再读取的零引用大图（widgets/icons/checkbox/tab_button/slider/bars 等 12 张），仍被读取的底图（book.png、container/* 背景）保留。
2. **对勾图标路径迁移（`checkmark.png` → `icon/checkmark.png`）**：
   - **历史定义**：`assets/minecraft/textures/gui/checkmark.png`。
   - **新版定义**：`assets/minecraft/textures/gui/sprites/icon/checkmark.png`。
   - **ViaResourcePack 应对**：由 `ClassicPackUpgrades.copyTexture(workspace, 16, GUI_CHECKMARK, GUI_CHECKMARK_SPRITE)` 实现直接复制。
3. **村民交易界面底图重命名（`villager2.png` → `villager.png`）**：
   - **历史定义**：1.14~1.20.1 使用 `textures/gui/container/villager2.png`（512×256）。
   - **新版定义**：23w31a 将其重命名回 `textures/gui/container/villager.png`，并将子交互部件拆分至 `container/villager/*`。
   - **ViaResourcePack 应对**：由 `ClassicPackUpgrades.upgradeVillagerGui` 实现自动映射复制，遍历所有命名空间下的 `textures/gui/container/villager2.png` 并复制为 `villager.png`，连带复制 `.mcmeta` 侧车文件；若目标已存在则安全保护不覆盖并发出警告，保留旧路径保证双端与模组兼容。
4. **资源包元数据跨版本声明（`supported_formats`）**：
   - **历史定义**：仅支持单整数 `pack_format`。
   - **新版定义**：支持单整数、双整数数组 `[min, max]` 或 `{ "min_inclusive": min, "max_inclusive": max }`。
   - **ViaResourcePack 应对**：`PackMetadata.java` 完备支持格式 16 开始的整数范围解析与投射。
5. **细碎容器交互小部件切片（熔炉/酿造台/铁砧/织布机/村民等）**：
   - **历史定义**：作为已有素材直接绘制在各容器底图边缘（如 `furnace.png` 的火焰/箭头、`brewing_stand.png` 的气泡/燃料条等），通过硬编码静态 UV 采样。
   - **新版定义**：拆解为 `textures/gui/sprites/container/*` 下的独立 Sprite。
   - **红线 12 判定**：**此类小部件属于旧包既有素材，其定义方式（贴图组织）发生变化，完全属于红线 12 划定的合法迁移范畴**。此前未全部切片系由于工程优先级考量（优先攻克全局公共大图集），属于待逐步扩充的切片覆盖项，绝非“新版本新增内容交由原版兜底”。

### 2.2 A 类：纯增量新内容与渲染引擎重构（遵循红线 12 无需后向补全）

1. **符号链接安全校验（`DirectoryValidator` 与 `PackDetector`）**：
   - 原版用于拦截非法符号链接文件拖放的客户端安全逻辑，不属于资源包内容规范。
2. **玩家皮肤数据解耦（`PlayerSkin.java` Record）**：
   - 将皮肤、披风、鞘翅及模型模式封装为 Record，属于客户端实体属性内部重构。
3. **区块渲染管线重构（`SectionRenderDispatcher` / `SectionOcclusionGraph`）**：
   - 客户端区块批次渲染与视线遮挡算法重构，无资源格式变动。
4. **网络协议配置阶段划分（`ClientConfigurationPacketListenerImpl`）**：
   - 网络协议层拆分，无资源格式变动。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [gui-sprite-atlas-system.md](gui-sprite-atlas-system.md) | `GuiSpriteManager`、`GuiSpriteScaling`（九宫格/平铺）、`blitSprite` 架构、14 门类 Sprite 拆解全景、村民交易界面 `villager2.png` 重命名突变与现有切片实现完整性评估 | `GuiSpriteManager.java`、`GuiGraphics.java`、`GuiSpriteScaling.java`、`GuiAtlasUpgrade.java`、`ClassicGuiSheets.java`、`ClassicWidgetDetails.java` |
| [pack-metadata-and-client-internals.md](pack-metadata-and-client-internals.md) | `supported_formats` 声明规范与回退保护、符号链接安全校验（`DirectoryValidator`）、`PlayerSkin` Record 封装与渲染/网络底层重构分析 | `Pack.java`、`PackMetadata.java`、`PackDetector.java`、`PlayerSkin.java`、`SectionRenderDispatcher.java` |

---

## 4. 迁移实现对比与总结

| 特性 / 差异项 | 1.20.1 (格式 15) | 23w31a (格式 16) | ViaResourcePack 当前实现 | 状态与评估 |
| :--- | :--- | :--- | :--- | :---: |
| **HUD / 快捷栏 / 心形** | `widgets.png` / `icons.png` | `sprites/hud/*` | `GuiAtlasUpgrade` 逐像素切片 | **完整实现** |
| **基础控件与按钮** | `widgets.png` / `checkbox.png` 等 | `sprites/widget/*` | `GuiAtlasUpgrade` + `ClassicWidgetDetails`（含九宫格） | **完整实现** |
| **Boss 血条** | `bars.png` | `sprites/boss_bar/*` | `ClassicGuiSheets` 拆解全部 22 种血条 | **完整实现** |
| **成就界面** | `advancements/{widgets,tabs}.png` | `sprites/advancements/*` | `ClassicGuiSheets` 拆解全部 33 种框与页签 | **完整实现** |
| **信标 / 创造背包 / 马匹** | 各 `container/*.png` | `sprites/container/*` | `ClassicGuiSheets` 拆解对应已知槽位与页签 | **完整实现** |
| **对勾图标** | `gui/checkmark.png` | `sprites/icon/checkmark.png` | `ClassicPackUpgrades` 原样复制 | **完整实现** |
| **元数据范围声明** | 仅 `pack_format` 整数 | 支持 `supported_formats` | `PackMetadata` 原生解析与投影 | **完整实现** |
| **村民交易底图重命名** | `container/villager2.png` | `container/villager.png` | `ClassicPackUpgrades.upgradeVillagerGui` 自动映射与侧车复制 | **完整实现** |
| **次要容器与小部件** | 散落在各容器底图边缘 | `sprites/container/*` 等 | `ClassicGuiSheets` 完整实现熔炉、酿造台、铁砧、砂轮、锻造台、制图台、切石机、织布机、附魔台、原版背包、村民交易、收纳袋、模式切换器与统计图标等 62+ 个切片提取 | **完整实现** |
