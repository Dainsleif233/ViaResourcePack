# Format 13 → 14 源码级变更分析（23w13a → 23w14a 快照周期）

本文档基于反混淆源码补丁 `refer/diff/23w13a@mojmap..23w14a@mojmap.patch`（包含 36 个修改类文件，+401 / -271 行变更），系统梳理 Minecraft 资源包格式从 **Format 13** 跃迁至 **Format 14** 的核心定义变化、主菜单 Logo 贴图规格颠覆与彩蛋纹理解耦、副标题居中调整、GUI 布局框架升级以及快速游戏（Quick Play）子系统。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 快照 23w13a（Format 13，1.19.4 正式版及 1.20 早期开发周期所沿用的格式）；
  - **目标基准**：Minecraft 快照 23w14a（Format 14，正式将资源包版本递增至 `pack_format: 14`，奠定 1.20 资源包格式演化的重要节点）。
- **版本声明特征**：
  - 快照 23w14a 正式将客户端资源包格式提升至 14。
  - 核心驱动力为**主界面 Logo 渲染架构彻底重构**：打破了自 Alpha/Beta 时代沿用十余年的 256×256 纵向切片双半截拼接布局，改为标准 4:1 比例（256×64）单次完整绘制；将代码动态切片的 `minceraft.png` 彩蛋纹理独立为显式资产；将副标题 `edition.png` 改为水平严格居中；同时引入启动器快速启动游戏（Quick Play）机制，并重构断开连接界面的控件布局引擎。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**），本次变更分类判定如下：

### 2.1 B 类：素材拆分与定义变更（需介入迁移与兼容适配）

1. **主菜单标题 Logo 贴图规格重整（`minecraft.png`）**：
   - **历史定义**：采用 256×256 正方形贴图，前半截 `(0, 0, 155, 44)` 与后半截 `(0, 45, 155, 44)` 纵向堆叠，游戏运行时拼接出总宽 274px（中心位于 137px）的标题。
   - **新版定义**：`LogoRenderer.java` 将贴图改为 256×64（4:1 比例），单次绘制 256×44 区域，屏幕显示宽度收敛为 256px。
   - **ViaResourcePack 应对**：由 `ClassicLogoUpgrade` 实现无损拼合与对称自动裁切。拼合为 310s 完整图后，按新版中心对齐规则向左右各取 128s（对称裁切各 9s 溢出像素），自适应支持任意 256 整倍数高清材质包（如 512×128、1024×256、2048×512 等），严格保留 1:1 原生像素不重采样。若目标已为 4:1 比例则保留不改。
2. **Minceraft 彩蛋独立贴图（`minceraft.png`）**：
   - **历史定义**：历史上 Minecraft 从未定义独立的 `minceraft.png` 贴图文件，而是在 `LogoRenderer`（或早期 `GuiMainMenu`）中通过 5 次硬编码 `blit` 调用对 `minecraft.png` 进行字母交换与像素缝合。
   - **新版定义**：`LogoRenderer.java:283` 引入独立的 `ResourceLocation EASTER_EGG_LOGO = new ResourceLocation("textures/gui/title/minceraft.png")`。
   - **ViaResourcePack 应对**：旧包中不可能存在 `minceraft.png`。依据旧版客户端硬编码的精确切片坐标（`0..99`、`129..155`、`126..128`、`99..124`、`0..155`），使用旧包的 `minecraft.png` 像素自动提取拼合生成与旧版完全一致的 `minceraft.png`，确保旧材质包在新版偶发触发彩蛋时不会回退为原版默认生硬纹理。若包内已有自定义彩蛋贴图则保留不覆盖。
3. **副标题水平居中对齐（`edition.png`）**：
   - **历史定义**：旧版 `edition.png` 内容偏左放置（有效区域 98×14），由客户端代码硬编码偏移 `k + 88 = width / 2 - 49` 进行定位。
   - **新版定义**：`LogoRenderer.java` 改为严格屏幕居中 `width / 2 - 64`。
   - **ViaResourcePack 应对**：`ClassicLogoUpgrade` 检测 `edition.png` 有效像素边界，将其无损平移至 128s 宽度的中心对称位置，避免旧版左偏素材在新版居中渲染时严重偏左。若已居中则不重复处理。
4. **结束诗与鸣谢宽度同步调整（`WinScreen.java`）**：
   - 伴随主 Logo 宽度从 274px 变为 256px，`WinScreen.java:515` 将诗歌换行分割宽度从 274px 调整为 256px，居中偏移基准由 `(274 - width) / 2` 调整为 `(256 - width) / 2`。纯代码逻辑变更，不改变资产文件。

### 2.2 A 类：纯增量新内容与渲染引擎重构（遵循红线 12 无需后向补全）

1. **快速启动游戏子系统（Quick Play）**：
   - `QuickPlay.java`、`QuickPlayLog.java`、`GameConfig.java`、`Main.java` 引入命令行参数 `--quickPlayPath` 等，用于启动器直接进服进存档。属于客户端运行时能力，无资源包格式变化。
2. **断开连接界面采用 `FrameLayout` 布局引擎**：
   - `DisconnectedScreen.java:405` 重构为基于 `FrameLayout` 的声明式流式布局，淘汰了手算文本高度与绝对坐标偏移。属于纯客户端 GUI 内部逻辑。
3. **控件通用输入与键盘交互扩展**：
   - `CommonInputs.java:339` 抽取回车/空格键判定；`AbstractSliderButton.java:173` 增加左右方向键微调滑块数值。
4. **告示牌文字缩放与渲染偏移解耦**：
   - `SignRenderer.java:1597` 与 `HangingSignRenderer.java:1547` 将模型缩放比与文字缩放比分离（`getSignModelRenderScale` vs `getSignTextRenderScale`），调整固定文字空间位移向量。实体贴图与木纹资产定义完全不变。
5. **全景背景倾角固定**：
   - `PanoramaRenderer.java:1527` 将随时间微幅正弦波动的俯仰角固定为静态 `10.0F`。
6. **生物模型防 Z-fighting 几何微调**：
   - `HorseModel`、`SquidModel`、`OcelotModel` 调整微量 `CubeDeformation`（如 0.02F、-0.02F）消除共面撕裂；骨骼 UV 映射完全不变。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [title-screen-and-logo.md](title-screen-and-logo.md) | 主菜单 Logo 4:1 布局重塑、`minceraft.png` 彩蛋解耦与派生生成、`edition.png` 居中平移、WinScreen 256 宽对齐与 Realms 邀请图诊断 | `LogoRenderer.java`、`WinScreen.java`、`ClassicLogoUpgrade.java` |
| [gui-system-and-quickplay.md](gui-system-and-quickplay.md) | 快速游戏 Quick Play 架构、DisconnectedScreen FrameLayout 重塑、滑块键盘导航、告示牌缩放解耦与生物模型防撕裂 | `QuickPlay.java`、`DisconnectedScreen.java`、`AbstractSliderButton.java`、`SignRenderer.java`、`HorseModel.java` |
