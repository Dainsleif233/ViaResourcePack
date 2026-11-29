# Format 12 → 13 源码级变更分析（23w07a → 1.19.4-pre1 / 1.19.4 快照周期）

本文档基于反混淆源码补丁 `refer/diff/23w07a@mojmap..1.19.4-pre1@mojmap.patch`（包含 146 个修改类文件，+1,179 / -1,036 行变更），系统梳理 Minecraft 资源包格式从 **Format 12** 跃迁至 **Format 13** 的核心定义变化、附魔光效贴图拆分、GUI 控件九宫格化与分离贴图、内置高对比度资源包以及渲染管线深度管理重构。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 快照 23w07a（Format 12，1.19.4 开发周期内格式 12 的最后一个快照）；
  - **目标基准**：Minecraft 预发布版 1.19.4-pre1（Format 13，正式声明 `pack_format: 13`，奠定 1.19.4 正式版全周期的资源包格式基准）。
- **版本声明特征**：
  - 1.19.4-pre1 正式将资源包版本递增为 13。
  - 伴随格式升号，原版重构了附魔光效贴图体系（实体与物品光效贴图彻底解耦拆分）、引入了多项独立的 GUI 界面纹理（独立滑块贴图、标签页按钮贴图与分割线）、新增内置高对比度无障碍资源包，并在底层图形渲染层彻底淘汰了旧有的 `blitOffset` 静态偏移行程，全面过渡到基于 `PoseStack` 的局部矩阵深度控制。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**），本次变更分类判定如下：

### 2.1 B 类：素材拆分与定义变更（需介入迁移与兼容适配）

1. **附魔光效（Enchantment Glint）贴图拆分**：
   - 历史上经典的单一附魔光效纹理 `textures/misc/enchanted_item_glint.png` 在 Format 13 中被彻底废弃，原版将其按渲染管线用途拆分为两张独立纹理：
     - `textures/misc/enchanted_glint_entity.png`（专供盔甲架、穿戴盔甲与生物实体光效使用）；
     - `textures/misc/enchanted_glint_item.png`（专供手持物品、GUI 槽位物品与掉落物光效使用）。
   - **ViaResourcePack 应对**：这是典型的「旧包既有素材被新版拆分为多个等价定义」的场景。若旧资源包中自定义了 `textures/misc/enchanted_item_glint.png`，转换器应在升至格式 13 节点时，自动将其派生复制为 `enchanted_glint_entity.png` 和 `enchanted_glint_item.png`，确保旧包自定义附魔光效在新版中对实体与物品双端无损生效。
2. **GUI 控件九宫格与分离贴图**：
   - 滑块（Slider）贴图从原有的通用 `textures/gui/widgets.png` 抽离，使用全新独立的九宫格纹理 `textures/gui/slider.png`（尺寸 200×20，边框 4px）。
   - 新世界创建界面（`CreateWorldScreen`）与顶部标签栏（`TabNavigationBar`）引入独立纹理：`textures/gui/light_dirt_background.png`（32×32 浅色泥土背景）、`textures/gui/tab_button.png`（130×24 顶部标签按钮）、`textures/gui/header_separator.png`（32×2 顶栏分割线）与 `textures/gui/footer_separator.png`（32×2 底栏分割线）。
   - **ViaResourcePack 应对**：旧资源包未曾包含此类新界面组件的独立素材，严格遵循红线 12，不猜测、不伪造新素材，交由原版默认资源自然回退兜底。

### 2.2 A 类：纯增量新内容与渲染引擎重构（遵循红线 12 无需后向补全）

1. **内置高对比度无障碍资源包（High Contrast Pack）**：
   - 客户端新增内置资源包 `high_contrast`，并在无障碍设置（`AccessibilityOptionsScreen`）中提供直接开关。
   - **红线 12 判定**：属于客户端纯增量功能与原版内置包，不属于外部旧资源包格式变更范畴。
2. **渲染管线深度管理淘汰 `blitOffset`**：
   - `ItemRenderer` 与 `GuiComponent` 中历史遗留的 `blitOffset` 浮点偏移字段全量移除；
   - 界面与物品渲染方法参数全部重构为显式传递 `PoseStack poseStack`，通过局部矩阵 `poseStack.translate(0, 0, z)` 精准管理 Z 轴深度层级。
3. **`GuiComponent.innerBlit` 四边形几何绘制纠偏**：
   - 修复了自早期版本遗留下来的 5 顶点闭合线冗余：在 `Mode.QUADS` 模式下将多余的第 5 个闭合顶点移除，规范为严格的 4 顶点图元，提升了渲染管线规范性。
4. **生物模型微调**：
   - `CamelModel`：幼年骆驼整体缩放比例从不对称的 `(0.45454544, 0.41322312, 0.45454544)` 重整为等比 `(0.45, 0.45, 0.45)`，Y 轴位置微调；
   - `SnifferModel`：头部（`head`）新增独立的 X 轴俯仰与 Y 轴偏航骨骼跟随旋转逻辑。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [glint-and-high-contrast.md](glint-and-high-contrast.md) | 附魔光效贴图拆分机制、RenderType 渲染管线分流、图集编解码更新与内置高对比度资源包体系 | `ItemRenderer.java`、`RenderType.java`、`SpriteSources.java`、`ClientPackSource.java`、`Options.java` |
| [gui-system-and-item-rendering.md](gui-system-and-item-rendering.md) | GUI 控件解耦与分离纹理（slider/tab_button/separators）、ItemRenderer 与 GuiComponent 深度体系重构、四边形绘制纠偏与生物模型微调 | `AbstractButton.java`、`AbstractSliderButton.java`、`TabButton.java`、`CreateWorldScreen.java`、`GuiComponent.java`、`CamelModel.java` |
