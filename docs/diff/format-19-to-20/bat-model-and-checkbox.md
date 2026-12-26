# Format 19 → 20：蝙蝠模型重做与复选框渲染取证

本文档对照 [`refer/diff/19-20.patch`](../../../refer/diff/19-20.patch) 中涉及实体模型和 UI 精灵的两处核心变更，给出源码行号、资产实证与 `ViaResourcePack` 处置分析。

---

## 1. 蝙蝠模型整体重做（23w43a）

### 1.1 源码证据

- **新增动画类**：[`BatAnimation.java`](../../../refer/diff/19-20.patch#L106-L242) 新增 132 行静态关键帧动画 `BAT_RESTING`（长度 `0.5F` 循环，设定 `head` / `body` / `feet` / `right_wing` / `right_wing_tip` / `left_wing` / `left_wing_tip` 的悬垂姿态）与 `BAT_FLYING`（`0.5F` 循环，驱动头部俯仰、身体上下位移及翅膀/翼尖扇动角度）。
- **骨骼名称**：[`PartNames.java`](../../../refer/diff/19-20.patch#L1078-L1088) 新增 `public static final String FEET = "feet";`。
- **模型重构**：[`BatModel.java`](../../../refer/diff/19-20.patch#L945-L1077)：
  - 构造器改调用 `super(RenderType::entityCutout)`；
  - 骨骼层级从根直挂 `head`/`body` 改为挂在 `root`（`PartPose.offset(0.0F, 16.0F, 0.0F)`）下，并在 `body` 下新增 `feet`；
  - `setupAnim` 移除所有手算三角函数角度代码，改为 `this.root().getAllParts().forEach(ModelPart::resetPose)` 后驱动 `BAT_FLYING` / `BAT_RESTING`（倒挂时额外调用 `applyHeadRotation`）；
  - `createBodyLayer()` 将 `LayerDefinition.create(meshDefinition, 64, 64)` 改为 **`(meshDefinition, 32, 32)`**，全部几何盒体尺寸与纹理偏移重排：

| 部件 | 格式 19（`64×64`） | 格式 20（`32×32`） | 补丁位置 |
| :--- | :--- | :--- | :--- |
| `body` | `texOffs(0, 16)` `6×12×6` + `texOffs(0, 34)` `10×6×1` | `texOffs(0, 0)` `3×5×2` | `L991 / L1001` |
| `head` | `texOffs(0, 0)` `6×6×6` | `texOffs(0, 7)` `4×3×2` | `L988 / L997` |
| `right_ear` / `left_ear` | `texOffs(24, 0)` `3×4×1`（左耳镜像） | `texOffs(1, 15)` / `texOffs(8, 15)` `3×5×0` | `L993-995 / L1003-1004` |
| `right_wing` / `left_wing` | `texOffs(42, 0)` `10×16×1`（左翼镜像） | `texOffs(12, 0)` / `texOffs(12, 7)` `2×7×0` | `L1006 / L1016-1019` |
| `right_wing_tip` / `left_wing_tip` | `texOffs(24, 16)` `8×12×1`（左翼尖镜像） | `texOffs(16, 0)` / `texOffs(16, 8)` `6×8×0` | `L1011-1014 / L1021-1024` |
| `feet`（新增） | 无 | `texOffs(16, 16)` `3×2×0`（`PartPose.offset(-1.5F, 7.0F, 0.0F)`） | `L1026` |

- **渲染器简化**：[`BatRenderer.java`](../../../refer/diff/19-20.patch#L1698-L1731) 删除 `scale(0.35F, 0.35F, 0.35F)` 与 `setupRotations` 悬停/位移逻辑（比例直接烘焙进新几何体）；常量 `BAT_LOCATION`（`textures/entity/bat.png`）未被修改。

### 1.2 本地客户端 JAR 资产对照

对比本地 `1.20.2` 与 `1.20.3` merged 客户端 JAR：

| 资源路径 | 1.20.2（旧布局） | 1.20.3（23w43a+ 新布局） | 边车 `.mcmeta` |
| :--- | :--- | :--- | :--- |
| `assets/minecraft/textures/entity/bat.png` | `64×64`，`586 B`，SHA-256 `67165848fe83...` | `32×32`，`349 B`，SHA-256 `e3281349dd9e...` | 均无 |

结论：原版在同一 `ResourceLocation` 上彻底重绘了贴图几何与 UV 分区；旧包自定义 `bat.png` 在格式 20+ 上采样全部错位，属于红线 12 的 **B 类（原版命名空间贴图组织变更）**。

### 1.3 迁移判定与当前实现审查

- **像素重排边界**：旧版像素画与新版 32×32 UV 分区及新增 `feet` 不存在 1:1 矩形块对应，无法以算法无损重排；删掉原版命名空间旧贴图并警告、交由原版默认贴图兜底，是符合红线 12 与本项目“无用旧资产删除”约定的方案。
- **当前代码实现**：[`IntermediatePackUpgrades.deleteBatTextures`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L617-L648) 在 `case 20` 执行，已按 `9137069` 与 `ee69617` 确立的 B 类规范收敛：
  - **原版精确路径**：对完整路径 `assets/minecraft/textures/entity/bat.png`（及 `.mcmeta`）做大小写折叠后的精确比对——只认 minecraft 命名空间，不扫自定义命名空间、不误命中子目录；自定义贴图保留且不产生越界警告（`keepsCustomNamespaceBatTextureWithoutWarning`）。
  - **边车与大小写**：PNG 或孤儿 sidecar（PNG 已缺失的残留）任一存在即发一条迁移警告后成对删除，不再静默（`deletesOrphanBatSidecarWithWarning`）；大小写变体（如 `assets/minecraft/textures/entity/Bat.png`）在大小写不敏感文件系统上同样挡住原版读取，按原版路径一并处理（`deletesCaseVariantVanillaBatPathAsVanilla`）。
  - **保守前提（策略边界，维持）**：新旧 64×64 布局同分辨率无法从分辨率唯一区分，声明 `from < 20` 的包统一删除原版命名空间旧贴图并交由默认资源兜底。

---

## 2. 复选框（Checkbox）重构：纯渲染尺寸缩放 ≠ 资产定义变更

### 2.1 源码证据

[`Checkbox.java`](../../../refer/diff/19-20.patch#L243-L369)：
- 删除原公共构造器 `Checkbox(int, int, int, int, Component, boolean[, boolean])`（移除 `showLabel` 开关，始终显示文本）；
- 新增包级构造与 `Checkbox.builder(Component, Font)`（支持 `pos`、`onValueChange`、`selected(boolean)`、`selected(OptionInstance<Boolean>)`、`tooltip`、`build`）以及 `OnValueChange` 接口；
- 新增布局常量 `SPACING = 4`、`BOX_PADDING = 8`、`boxSize(Font) = 9 + 8 = 17`；控件宽高固定为 `(17 + 4 + font.width(message), 17)`；
- `renderWidget` 绘制逻辑从 `blitSprite(resourceLocation, getX(), getY(), 20, this.height)` 改为 `blitSprite(resourceLocation, getX(), getY(), k, k)`（即 `17×17`），标签文本左移至 `getX() + 17 + 4` 且按 `height` 垂直居中；
- 调用方 [`BackupConfirmScreen.java`](../../../refer/diff/19-20.patch#L529-L540)、[`WarningScreen.java`](../../../refer/diff/19-20.patch#L769-L780) 与 [`TelemetryInfoScreen.java`](../../../refer/diff/19-20.patch#L929-L934) 同步迁至 Builder。
- 精灵常量 `CHECKBOX_SPRITE`（`widget/checkbox`）、`CHECKBOX_HIGHLIGHTED_SPRITE`（`widget/checkbox_highlighted`）及对应选中态精灵 ID 不变。

### 2.2 本地客户端 JAR 资产对照

在 `1.20.2` 与 `1.20.3` 客户端 JAR 中逐一比对 `assets/minecraft/textures/gui/sprites/widget/` 下全部 4 张复选框精灵：

| 精灵文件 | 1.20.2 尺寸 / 字节 / SHA-256 前缀 | 1.20.3 尺寸 / 字节 / SHA-256 前缀 | `.mcmeta` |
| :--- | :--- | :--- | :--- |
| `checkbox.png` | `20×20` / `268 B` / `c5e3b1c1df7b` | `20×20` / `268 B` / `c5e3b1c1df7b`（完全一致） | 无 |
| `checkbox_highlighted.png` | `20×20` / `273 B` / `9347518e236d` | `20×20` / `273 B` / `9347518e236d`（完全一致） | 无 |
| `checkbox_selected.png` | `20×20` / `289 B` / `b41fa09a9086` | `20×20` / `289 B` / `b41fa09a9086`（完全一致） | 无 |
| `checkbox_selected_highlighted.png` | `20×20` / `285 B` / `43a0ced476b3` | `20×20` / `285 B` / `43a0ced476b3`（完全一致） | 无 |

### 2.3 迁移判定

4 张精灵图的文件路径、像素尺寸、内容字节与无 `.mcmeta` 缩放状态（默认 stretch）在格式 19 与 20 之间**完全不变**。只是客户端 `blitSprite` 目标盒从 `20×height` 缩放为 `17×17`，原版内置纹理同样如此缩放。`ClassicWidgetDetails` 在格式 16 从旧 `gui/checkbox.png` 切出的 4 张 `20×20` 精灵在格式 20+ 完全正常，无需在格式 20 再做任何二次切分或缩放。
