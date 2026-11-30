# Format 16 → 17 源码级变更分析（23w31a → 23w32a 快照周期）

本文档基于反混淆源码补丁 `refer/diff/23w31a@mojmap..23w32a@mojmap.patch`（包含 51 个修改类文件，+478 / -325 行变更），系统梳理 Minecraft 资源包格式从 **Format 16**（23w31a 快照）跃迁至 **Format 17**（23w32a 快照）的核心定义变化、**九宫格精灵（NineSlice）元数据 Schema 边框宽松化与交叉校验**、**文本输入框与通用滚动条材质化（Widget Sprites）**、**滑杆手柄高度动态化**，以及客户端渲染修正与数据包（Data Pack）格式演进。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 快照 23w31a（Format 16，首个引入 GUI Sprite 架构的快照版本）；
  - **目标基准**：Minecraft 快照 23w32a（Format 17，2023 年 8 月发布的 1.20.2 开发周期快照）。
- **版本声明与核心特征**：
  - **资源包版本升至 17**：`SharedConstants.getCurrentVersion().getPackVersion(PackType.CLIENT_RESOURCES)` 返回 17；
  - **九宫格元数据 Schema 边框宽松化（Relaxed Border Constraints）**：`GuiSpriteScaling.NineSlice.Border` 边框数值由强制正整数（`POSITIVE_INT`，> 0）放宽为非负整数（`NON_NEGATIVE_INT`，>= 0），正式允许单向边框（如仅有左右或仅有上下边框）以及零边框配置；
  - **新增九宫格物理交叉校验（Validation）**：解码时强制校验 `border.left + border.right < width` 与 `border.top + border.bottom < height`，防止九宫格中间无有效拉伸/平铺核心区；
  - **文本框与滚动条材质化（New Widget Sprites）**：
    - 输入框 `EditBox` 废弃代码硬编码 `guiGraphics.fill(...)` 绘制黑底与边框，改用九宫格精灵 `widget/text_field` 与 `widget/text_field_highlighted`；
    - 滚动容器 `AbstractScrollWidget` 与通用列表 `AbstractSelectionList` 废弃代码硬编码滚动条与边框绘制，改用 `widget/scroller` 与 `widget/text_field`；
  - **滑杆手柄高度动态化（Dynamic Slider Handle Height）**：`AbstractSliderButton` 手柄渲染高度由固定的 20 像素改为读取组件实际高度 `this.getHeight()`，配合宽 8 像素的九宫格自适应手柄精灵；
  - **底层图形与组件渲染 Bug 修复**：`GuiGraphics` 增加针对零宽/零高区域的跳过保护；`blitTiledSprite` 重构为双重 `for` 循环并校验平铺步长必须为正；修复 HUD 心形/护甲半值与全值判定渲染错位的偶数/奇数倒置 Bug；
  - **数据包同步跃迁至 Format 17**：实体与世界存储中的状态效果（Mob Effect）完全废弃数字 ID，重构为命名空间字符串（如 `minecraft:mining_fatigue`）。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**），本次变更分类判定如下：

### 2.1 B 类：素材拆分与定义变更（需介入迁移与兼容适配）

1. **滑杆手柄（`slider_handle`）尺寸与九宫格自适应**：
   - **历史定义（Format 16）**：23w31a 初版切片中 `slider_handle` 为 200×20 像素的大图（带固定 3px 边框的拉伸精灵）。
   - **新版定义（Format 17+）**：`AbstractSliderButton` 改为通过 `guiGraphics.blitSprite(this.getHandleSprite(), ..., 8, this.getHeight())` 渲染，要求手柄精灵裁剪为 8×20 像素的紧凑 Sprite，并通过九宫格元数据（`border: {"left":2,"top":2,"right":2,"bottom":3}`）自适应各种高度。
   - **ViaResourcePack 应对**：严格按逐级节点执行，由 `ClassicPackUpgrades` 与 `ClassicWidgetDetails` 联动实现：
     - 进入格式 16 时，由 `ClassicWidgetDetails.apply` 按 16 规范提取 200×20 宽手柄（`border: 3`）；
     - 随后进入格式 17 时，由 `ClassicWidgetDetails.compactSliderHandles` 将 200×20 宽手柄裁切拼接为 8×20 紧凑手柄，并更新为 17 的九宫格元数据。
2. **九宫格元数据兼容性保证**：
   - **格式演进**：17 允许 0 边框并增加物理交叉约束。
   - **ViaResourcePack 应对**：模组在格式 16 与 17+ 下生成的所有九宫格元数据（按钮、滑杆、页签、收纳袋等）均严格满足 `left + right < width` 与 `top + bottom < height`，在 Format 16 与 17 下天然双向兼容。

### 2.2 A 类：纯增量新内容与渲染引擎重构（遵循红线 12 无需后向补全）

1. **输入框底图与滚动条（`widget/text_field` / `widget/scroller`）**：
   - **历史事实**：1.20.1（Format 15）及之前所有旧版资源包中**从未存在**过这些纹理，全由原版客户端通过 OpenGL `fill` 矩形填充黑色底色和灰色边框；Mojang 官方 Slicer 中也**没有任何**从旧大图切出这些纹理的规则。
   - **红线 12 判定**：此类属于新版本新增引入的 GUI 槽位与部件纹理，**一律不猜测、不补齐、不伪造，交由游戏原版默认资源兜底**。
2. **数据包状态效果 ID 重构**：
   - 属于 Data Pack 范畴，资源包不包含生物状态效果定义。
3. **网络指标监控图表体系（`SampleLogger` / `DebugChart`）**：
   - 纯客户端 F3 调试覆盖层性能采样与折线图渲染，无资源包素材。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [nine-slice-and-widget-sprites.md](nine-slice-and-widget-sprites.md) | `GuiSpriteScaling.NineSlice` 边框宽松化与交叉校验、`widget/text_field` 与 `widget/scroller` 材质化、`AbstractSliderButton` 滑杆手柄高度动态化、`GuiGraphics` 零尺寸保护与渲染重构 | `GuiSpriteScaling.java`、`GuiMetadataSection.java`、`EditBox.java`、`AbstractScrollWidget.java`、`AbstractSelectionList.java`、`AbstractSliderButton.java`、`GuiGraphics.java` |
| [client-internals-and-datapack.md](client-internals-and-datapack.md) | 数据包 Format 17 状态效果字符串 ID 重构、网络性能图表体系（F3+2）、心形/护甲渲染顺序 Bug 修复与熔炉/Boss条进度绘制微调 | `Gui.java`、`BossHealthOverlay.java`、`AbstractFurnaceScreen.java`、`SampleLogger.java`、`PingDebugMonitor.java`、`DebugScreenOverlay.java` |

---

## 4. 迁移实现对比与总结

| 特性 / 差异项 | 23w31a (格式 16) | 23w32a (格式 17) | ViaResourcePack 当前实现 | 状态与评估 |
| :--- | :--- | :--- | :--- | :---: |
| **滑杆手柄尺寸与九宫格** | 200×20 宽手柄，固定高度绘制 | 8×20 紧凑手柄，动态 `getHeight()` 九宫格自适应 | 格式 16 切 200×20 宽手柄，格式 17 由 `compactSliderHandles` 逐级转为 8×20 + border 2,2,2,3 | **完整实现** |
| **九宫格元数据校验** | 边框必须为正整数（> 0） | 边框允许为非负整数（>= 0），严格校验中间拉伸区存在 | 模组生成的九宫格元数据严格满足物理拉伸区约束，完全符合新旧两端规范 | **完整实现** |
| **输入框底图与滚动条** | 代码硬编码 `fill(...)` 矩形填充 | 引入 `widget/text_field` 与 `widget/scroller` 精灵 | 旧包无此素材，Slicer 无对应切片，严格依据红线 12 默认回退原版资源 | **完整实现 (遵从红线 12)** |
| **格式路由识别** | 路由支持跃迁到 16 | 路由支持跃迁到 17 | `PackFormatHistory.FORMATS` 包含 16 与 17，支持平滑跃迁 | **完整实现** |
| **数据包状态效果 ID** | 数字 ID（如 4） | 命名空间字符串 ID（`minecraft:mining_fatigue`） | 属于服务端数据包范畴，客户端资源包模组不介入 | **设计上安全隔离** |
