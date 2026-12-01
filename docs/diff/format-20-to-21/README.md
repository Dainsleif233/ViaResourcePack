# Format 20 → 21 源码级变更分析（23w44a → 23w45a 快照）

本文档基于反混淆源码补丁 [`refer/diff/20-21.patch`](../../../refer/diff/20-21.patch)（**41 个客户端类文件**：28 个修改文件 + 13 个新增文件，共 **1800 行** diff，全部位于 `net/minecraft/client/**`），系统梳理 Minecraft 资源包格式从 **Format 20**（覆盖 23w43a–23w44a）跃迁至 **Format 21**（快照 23w45a）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

补丁内 `ReportEnvironment.getClientVersion()` 的内嵌版本串由 `"23w44a"` 改为 `"23w45a"`，表明本补丁精确覆盖 `20 → 21` 快照切分边界（注：本地补丁仅包含上述 41 个客户端类变更，不涉及 `net/minecraft/client/gui/font/*` 类）。

**核心结论**：
1. 本补丁的绝大多数改动属于 **1.21 实验性内容增量**——**旋风人（`Breeze`）**、**风弹（`WindCharge`）**、**试炼刷怪笼（`TrialSpawner`）**、4 种配套粒子、核心着色器 `rendertype_breeze_wind` 与调试渲染器，以及**引擎/API 重构**（`FrameType` → `AdvancementType`、假槽位绘制、拼图方块深度上限 `7 → 20`、快捷键自动保存、粒子摄像机朝向模式等）；这些对既有旧包均无迁移职责（红线 12）。
2. 全补丁中**唯一涉及已有资产键消费变更**的是 [`CommonButtons.accessibility`](../../../refer/diff/20-21.patch#L277-L291)：当按钮不是仅图标模式（`bl == false`，用于 `AccessibilityOnboardingScreen`）时，读取的翻译键由 `options.accessibility` 改为新增键 **`accessibility.onboarding.accessibility.button`**；而 `bl == true`（`TitleScreen` 快捷按钮）与 `OptionsScreen` 仍保留读取 `options.accessibility`（**与格式 18 `options.language → options.language.title` 同属拆键派生：旧键仍存活不可删**）。
3. **迁移实现对比**：`PackFormatHistory.FORMATS` 已包含节点 `21`，`IntermediatePackUpgrades.apply` 当前对 `case 21` 落入 `default`（空实现）：
   - 对全部新增生物/方块/粒子/着色器与引擎内部重构，**完整（遵从红线 12 无需处理）**；
   - 对 `CommonButtons.accessibility` 的 `options.accessibility` → `accessibility.onboarding.accessibility.button` 拆键派生，当前未像格式 18 `options.language`（`c3e05f4`）那样做「保留旧键 + 无冲突派生新键」，属于一处**细微语言键迁移缺口**（视策略决定是否对齐格式 18 补齐 `case 21`）。

---

## 1. 版本与格式跃迁事实（41 个文件全览）

- **版本锚点**：`ReportEnvironment` `"23w44a"` → `"23w45a"`（`refer/diff/20-21.patch:795-806`）。
- **1.21 实验性试炼密室特性（客户端渲染、模型与粒子全量新增）**（28 个文件）：
  - **旋风人（`Breeze`）与风弹（`WindCharge`）**：新增 `BreezeAnimation`（`SHOOT`/`JUMP`/`SLIDE`）、`BreezeModel`（本体/双眼/风衣 3 层定义）、`WindChargeModel`、`BreezeRenderer`、`WindChargeRenderer`、`BreezeEyesLayer`、`BreezeWindLayer`、`BreezeDebugRenderer`；同步更新 `ModelLayers`、`LayerDefinitions`、`PartNames`、`EntityRenderers`、`DebugRenderer`；
  - **试炼刷怪笼（`TrialSpawner`）**：新增 `TrialSpawnerRenderer`，从 `SpawnerRenderer` 抽取共用静态方法 `renderEntityInSpawner`；`BlockEntityRenderers` 与 `ItemBlockRenderTypes`（`Blocks.TRIAL_SPAWNER` → `cutout`）完成注册；`LevelRenderer.levelEvent` 新增事件 `3010–3014`；
  - **粒子系统扩展**：新增 `GustParticle`、`GustDustParticle`、`GustSeedParticle`、`TrialSpawnerDetectionParticle`，`ParticleEngine` 注册 `GUST`/`GUST_EMITTER`/`GUST_DUST`/`TRIAL_SPAWNER_DETECTION`；`SingleQuadParticle` 抽取 `FacingCameraMode`（支持 `LOOKAT_Y` 竖轴朝向）；`HugeExplosionSeedParticle` 改用父类 `age`/`lifetime`；
  - **着色器与渲染管线**：`GameRenderer` 新增 `rendertype_breeze_wind` 核心着色器加载，`RenderStateShard` / `RenderType` 新增 `RENDERTYPE_BREEZE_WIND_SHADER`、`breezeEyes`、`breezeWind`，`EYES` 泛化为 `BiFunction<ResourceLocation, TransparencyStateShard, RenderType>`（外部 `eyes(loc)` 签名未变）；
  - **音频/网络联动**：`ClientLevel` 新增实体追踪局部音效 `playLocalSound(Entity, ...)`；`ClientPacketListener` 将爆炸数据包新字段（`blockInteraction`、大小爆炸粒子与音效）透传给 `Explosion`，并接收 `BreezeDebugPayload`。
- **界面、进度类型与编辑交互重构**（13 个文件）：
  - `CommonButtons.accessibility`：`bl == false` 时将 `"options.accessibility"` 改为 `"accessibility.onboarding.accessibility.button"`；
  - `AdvancementToast`、`AdvancementTab`、`AdvancementWidget`、`AdvancementWidgetType`：`FrameType` 重构为 `AdvancementType`（`getFrame()` → `getType()`），`display.getBackground()` 改为 `Optional`；相关图集、精灵名、颜色值、绘制坐标全部不变；
  - `GuiGraphics` & `AbstractContainerScreen`：新增 4 参数 `renderFakeItem(ItemStack, i, j, k)` 重载，假槽位（`slot.isFake()`）按假物品渲染；
  - `JigsawBlockEditScreen`：移除 `MAX_LEVELS = 7`，层数滑杆上限从 `7.0` 提至 `20.0`；
  - `KeyboardHandler`：`Ctrl+B` 切换复述员后立即调用 `options.save()`；
  - `EnergySwirlLayer`：抽取 `yOffset(float)`，并将内置纹理获取改调 `this.getTextureLocation(entity)`（与父类 `RenderLayer` 的实体参数签名对齐）。

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类语言键拆分：`CommonButtons.accessibility`（拆键派生）

| 消费方 | 调用方式（`1.20.2` 核实） | 格式 20 读键 | 格式 21 读键 | 判定 |
| :--- | :--- | :--- | :--- | :--- |
| `TitleScreen.java:141` | `CommonButtons.accessibility(20, ..., true)`（仅图标） | `options.accessibility` | `options.accessibility`（未变） | 旧键继续存活，**不可删除** |
| `OptionsScreen.java:47` | `ACCESSIBILITY = translatable("options.accessibility")` | `options.accessibility` | `options.accessibility`（未变） | 旧键继续存活，**不可删除** |
| `AccessibilityOnboardingScreen.java:68` | `CommonButtons.accessibility(150, ..., false)`（图标+文字） | `options.accessibility` | `accessibility.onboarding.accessibility.button`（新增） | **拆键派生**：旧语言包若自定义了 `options.accessibility`，在 `21+` 的引导界面的按键文案会回退原版默认值 |

- **本地 `1.20.2` / `1.20.3` `en_us.json` 核对**：
  - `options.accessibility`：两版均为 `"Accessibility Settings..."`；
  - `accessibility.onboarding.accessibility.button`：`1.20.2` 不存在，`1.20.3` 值为 `"Accessibility Settings..."`（原版英语文案完全一致）。
- 与格式 18 的 `options.language → options.language.title` 同构：只能**保留旧键**并在新键不存在时从 `options.accessibility` 复制派生。

### 2.2 A/C 类：纯新增实验性内容与引擎重构（无需迁移）

- **旋风人 / 风弹 / 试炼刷怪笼 / 粒子 / 着色器**：已在 `1.20.2` 与 `1.20.3` 客户端 JAR 核实，全部涉及的贴图、模型、粒子定义、着色器均为首次新增资源，无旧资产重命名或覆盖冲突；`RenderType.breezeWind` / `rendertype_breeze_wind` 为新实体专属着色器（注意自定义核心着色器包若仅覆盖既有着色器不受影响；若有硬编码假设也不在模组静态改写范围）。
- **进度框架类型（`AdvancementType`）与 `AbstractContainerScreen` / `JigsawBlockEditScreen` / `KeyboardHandler` / `EnergySwirlLayer`**：纯代码 API / 行为重构，不改动任何精灵路径、模型路径或 JSON Schema。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [breeze-windcharge-and-trial-spawner.md](breeze-windcharge-and-trial-spawner.md) | 旋风人、风弹、试炼刷怪笼、4 类风/探测粒子、`rendertype_breeze_wind` 着色器与调试渲染器清单，附 1.20.3 新增 JAR 资产核对 | `Breeze*.java`、`WindCharge*.java`、`TrialSpawnerRenderer.java`、`SpawnerRenderer.java`、`LayerDefinitions.java`、`ModelLayers.java`、`PartNames.java`、`Gust*.java`、`TrialSpawnerDetectionParticle.java`、`ParticleEngine.java`、`SingleQuadParticle.java`、`HugeExplosionSeedParticle.java`、`GameRenderer.java`、`RenderStateShard.java`、`RenderType.java`、`ItemBlockRenderTypes.java`、`LevelRenderer.java`、`BlockEntityRenderers.java`、`EntityRenderers.java`、`ClientLevel.java`、`ClientPacketListener.java`、`DebugRenderer.java` |
| [ui-advancements-and-engine.md](ui-advancements-and-engine.md) | `CommonButtons` 拆键调用点实证、`AdvancementType` 四文件重构、假槽位绘制、拼图滑杆上限 `7→20` 与杂项修改明细 | `CommonButtons.java`、`AdvancementToast.java`、`AdvancementTab.java`、`AdvancementWidget.java`、`AdvancementWidgetType.java`、`GuiGraphics.java`、`AbstractContainerScreen.java`、`JigsawBlockEditScreen.java`、`KeyboardHandler.java`、`EnergySwirlLayer.java`、`ReportEnvironment.java` |

---

## 4. 迁移实现完整性对照与评估

| 差异项 | 格式 20 (`23w44a`) | 格式 21 (`23w45a`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `20` | 节点 `21` | `PackFormatHistory.FORMATS` 已收录 `21`，`ResourcePackUpgrader` 按节点路由进入 `IntermediatePackUpgrades` | **已覆盖** |
| **旋风人 / 风弹 / 试炼刷怪笼 / 粒子 / 着色器** | 不存在 | 13 个新增客户端类 + 16 个关联改造类 + 38+ 新增内置资产 | 不干预，按红线 12 由原版默认资源兜底 | **完整（遵从红线 12）** |
| **进度框架重构与 UI 交互重构** | `FrameType`、深度上限 7 | `AdvancementType`、`Optional` 背景、假槽位、深度上限 20 | 零资产路径/Schema 变更，无需迁移 | **完整（零定义变更）** |
| **无障碍按钮拆键 `CommonButtons.accessibility`** | 全读 `options.accessibility` | 仅图标读 `options.accessibility`；引导界面的图文按钮改读 `accessibility.onboarding.accessibility.button` | `IntermediatePackUpgrades.apply` 当前无 `case 21`（落入 `default` 空分支） | **存在可选/对齐缺口**：若严格对齐格式 18 `c3e05f4` 的“保留旧键 + 派生新键”规则，应在 `case 21` 补充 `options.accessibility` → `accessibility.onboarding.accessibility.button` 的无删除派生 |
