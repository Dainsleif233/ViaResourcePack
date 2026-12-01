# Format 19 → 20：蝙蝠模型重做与复选框渲染取证

本卷补丁 `refer/diff/19-20.patch` 中两个需要重点取证的界面/模型变更。结论：蝙蝠是真实的
「贴图组织重排」定义变更（警告迁移）；复选框是纯渲染布局变化（零定义变更）。

## 1. 蝙蝠模型整体重做（23w43a）

### 1.1 代码层证据

- `BatModel.createBodyLayer`：`LayerDefinition.create(meshDefinition, 64, 64)` →
  `LayerDefinition.create(meshDefinition, 32, 32)`——**UV 纹理坐标系从 64×64 缩为 32×32**；
- 几何全部重做（texOffs 为新旧对照的关键差异）：

| 部件 | 旧（64×64） | 新（32×32） |
| :--- | :--- | :--- |
| body | `texOffs(0, 16)` 6×12×6 + `texOffs(0, 34)` 10×6×1 | `texOffs(0, 0)` 3×5×2 |
| head | `texOffs(0, 0)` 6×6×6 | `texOffs(0, 7)` 4×3×2 |
| right_ear / left_ear | `texOffs(24, 0)` 3×4×1 | `texOffs(1, 15)` / `texOffs(8, 15)` 3×5×0 |
| right_wing / left_wing | `texOffs(42, 0)` 10×16×1 | `texOffs(12, 0)` / `texOffs(12, 7)` 2×7×0 |
| right_wing_tip / left_wing_tip | `texOffs(24, 16)` 8×12×1 | `texOffs(16, 0)` / `texOffs(16, 8)` 6×8×0 |
| feet（新增部件） | — | `texOffs(16, 16)` 3×2×0 |

- 层级变化：旧模型 head/body 挂在根上；新模型引入 `root`（`PartPose.offset(0, 16, 0)`），
  body/head 挂在 root 下，feet 挂在 body 下；`PartNames` 新增 `FEET = "feet"`；
- 动画：`setupAnim` 改为重置姿势后 `animate(bat.flyAnimationState, BatAnimation.BAT_FLYING, ...)`
  / `animate(bat.restAnimationState, BatAnimation.BAT_RESTING, ...)`（resting 额外
  `applyHeadRotation`）；`BatAnimation.java` 为新文件（132 行关键帧定义）；
  `Bat` 实体新增 `flyAnimationState` / `restAnimationState`（实体类在本补丁范围外）；
- 渲染：`BatModel` 构造改 `super(RenderType::entityCutout)`；`BatRenderer` 删除
  `scale(0.35F)` 与 `setupRotations` 悬停上下摆动代码（比例烘焙进新几何）；
  `BAT_LOCATION` 贴图常量**未被补丁触碰**——路径仍为 `textures/entity/bat.png`。

### 1.2 资产层取证（misode/mcmeta 对照）

`assets/minecraft/textures/entity/bat.png`：

| 版本 | 尺寸 | 字节 |
| :--- | :--- | :--- |
| 1.20.2 / 23w42a | 64×64 | 586 |
| 23w43a / 23w45a / 1.20.3 / 1.20.4 | 32×32 | 349 |

即原版贴图在本快照**同路径重绘并缩小**。为旧 64×64 UV 布局绘制的资源包自定义贴图在
20+ 客户端取样坐标全部错位（渲染花屏），构成红线 12 的「贴图组织变更」。

### 1.3 迁移判定与实现

- **能力边界**：像素画按新 UV 布局重排属于美术重绘，不存在可计算的机械变换；
- **迁移处置**（`IntermediatePackUpgrades` `case 20` → `deleteBatTextures`）：
  - **minecraft 命名空间**：`textures/entity/bat.png`（及 `.mcmeta` 边车）**直接删除并警告**——
    旧 64×64 布局贴图在新版取样必然错位，已无使用价值；删除后由原版 32×32 默认资源兜底，
    符合「旧资源在新版已无用则删除」的项目约定；
  - **自定义命名空间**：同路径文件**保留并警告**——读取方可能是未跟进重排的模组模型，
    无法确认其无用；
  - 警告文案：`vanilla re-laid the bat model texture to 32x32 with new UVs; removed the
    incompatible old texture, vanilla default applies until it is repainted`。
- 单元测试 `IntermediateFormat20UpgradeTest`：删除+警告+边车清理、无贴图时静默、
  自定义命名空间保留+警告。

## 2. 复选框（Checkbox）重构：渲染布局 ≠ 定义变更

### 2.1 代码层证据

- API：删除 `Checkbox(int, int, int, int, Component, boolean[, boolean])` 公共构造器，
  改 `Checkbox.builder(Component, Font)` Builder（`pos` / `selected(boolean | OptionInstance<Boolean>)`
  / `tooltip` / `onValueChange` / `build`），新增 `OnValueChange` 回调接口（含 NOP）；
  调用方 `BackupConfirmScreen` / `WarningScreen` / `TelemetryInfoScreen` 同步适配；
- 渲染：`boxSize(font) = 9 + 8 = 17`，绘制从
  `blitSprite(sprite, getX(), getY(), 20, this.height)` 改为
  `blitSprite(sprite, getX(), getY(), k, k)`（17×17），选中文字位置改 `x + 17 + 4` 并垂直居中；
- 精灵常量不变：`CHECKBOX_SPRITE` = `widget/checkbox`、
  `CHECKBOX_HIGHLIGHTED_SPRITE` = `widget/checkbox_highlighted`。

### 2.2 资产层取证（misode/mcmeta 对照）

`assets/minecraft/textures/gui/sprites/widget/checkbox.png`：

| 版本 | 尺寸 | 字节 | mcmeta |
| :--- | :--- | :--- | :--- |
| 1.20.2 / 23w42a / 23w43a / 23w45a / 1.20.3 | 20×20 | 268（逐字节一致） | 均不存在（404，无九宫格声明） |

### 2.3 判定

精灵文件、路径与缩放声明两代完全一致，客户端只是把 20×20 精灵绘制进 17×17 的盒（blit 缩放），
原版自身贴图同样被缩放。**不构成资源包资产定义变更**，无需迁移；
`ClassicWidgetDetails` 在格式 16 从旧版 `gui/checkbox.png` 大图切出的 20×20 精灵
（`checkbox` / `checkbox_highlighted` / `checkbox_selected` / `checkbox_selected_highlighted`）
在新客户端渲染管线下依然正确。