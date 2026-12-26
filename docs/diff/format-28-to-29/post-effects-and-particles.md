# Format 28 → 29 子文档：后处理管线、粒子通道与渲染杂项（24w11a）

本文档梳理 [`refer/diff/28-29.patch`](../../../refer/diff/28-29.patch) 中涉及后处理着色器管线、`PostChain` / `PostPass`、`SpellParticle` 与模型/视口杂项的 **8 个客户端类文件**（第 3 组 4 文件 + 第 4 组 4 文件），结合 `1.20.3` / `1.20.5` JAR 内实存 Shader 与粒子 JSON 说明其对旧资源包的实际影响。

---

## 1. 后处理管线移除与 `blur → box_blur`（4 文件）

### 1.1 `GameRenderer`：`EFFECTS` 数组废除与模糊半径重构

- **废除 `EFFECTS`（24 项）与 `cycleEffect()`**（[`GameRenderer.java`](../../../refer/diff/28-29.patch#L1163-L1262)）：
  - 原硬编码在 `GameRenderer.EFFECTS` 中、供历史「Super Secret Settings」与内部测试循环切换的 24 个后处理路径及相关状态字段 `EFFECT_NONE` / `effectIndex` 被删除；资源重载体改用固定调度的 `checkEntityPostEffect`（旁观苦力怕 `creeper.json`、蜘蛛 `spider.json`、末影人 `invert.json`）、`LevelRenderer` 的 `entity_outline.json`、`transparency.json` 与 `BLUR_LOCATION`（`shaders/post/blur.json`）。
  - 对应 `1.20.3` → `1.20.5` 客户端 JAR 中移除 **20** 个未被引用的 `shaders/post/*.json` 与 **44** 个配套 `shaders/program/*` 文件（`antialias`、`art`、`bits`、`blobs`、`blobs2`、`bumpy`、`color_convolve`、`deconverge`、`desaturate`、`flip`、`fxaa`、`green`、`notch`、`ntsc`、`outline`、`pencil`、`phosphor`、`scan_pincushion`、`sobel`、`wobble`；其中 `bits.{fsh,json}` 与 `color_convolve.{fsh,json}`、`sobel.vsh` 等仍因被 `creeper`/`spider`/`entity_outline` 引用而保留）。
- **菜单模糊 uniform 改名与阈值跳过**（[:1155](../../../refer/diff/28-29.patch#L1155)、[:1241-1251](../../../refer/diff/28-29.patch#L1241-L1251)）：
  - 新增 `MAX_BLUR_RADIUS = 10.0F`；`processBlurEffect(float)` 将模糊滑块 `menuBackgroundBlurriness` 换算为 `h = g * 10.0F`，当 **`h < 1.0F` 时直接跳过模糊绘制**；激活时传递 **`this.blurEffect.setUniform("Radius", h)`**，取代 Format 28 的 `"Alpha"` uniform。
- **其余管线修正**：
  - `renderItemInHand(camera, f, matrix4f)`（[:1270-1308](../../../refer/diff/28-29.patch#L1270-L1308)）：将摄像机旋转逆矩阵写入 `poseStack` 并将 `matrix4f` 推入 `RenderSystem.getModelViewStack()`，修复 Format 25 改为世界空间 `ModelViewMat` 后第一人称手持物品光照与雾方向错误；
  - `Gui.renderSavingIndicator` 移出 `Gui` 隐藏 HUD 图层栈（[`Gui.java`](../../../refer/diff/28-29.patch#L66-L77)），改由 `GameRenderer.render` 在 `bl2 && bl && level != null` 时直接绘制（[:1295-1297](../../../refer/diff/28-29.patch#L1295-L1297)）。

### 1.2 `PostChain` 与 `PostPass`：可选线性滤波 `use_linear_filter`

- [`PostChain.java`](../../../refer/diff/28-29.patch#L1356-L1461) 与 [`PostPass.java`](../../../refer/diff/28-29.patch#L1470-L1488)：
  - 解析后处理 `passes[]` 条目时读取 `GsonHelper.getAsBoolean(jsonObject, "use_linear_filter", false)`：缺省 `false` 时 `filterMode = 9728`（`GL_NEAREST`，与旧版完全一致），`true` 时设为 `9729`（`GL_LINEAR`），仅在相邻 Pass 过滤模式不同时切换 `RenderTarget.setFilterMode`，末尾恢复 `9728`。
  - **向后兼容性**：缺省为 `false` 保证未声明该字段的旧 `shaders/post/*.json` 解码语义完全保持原样。

### 1.3 `blur` → `box_blur` / `entity_outline_box_blur` JAR 契约对比

对比 `1.20.3` 与 `1.20.5` JAR 源码确认两套模糊程序的深层 ABI 变更：

| 文件位置（`assets/minecraft/shaders/`） | `1.20.3`（Format ≤ 28） | `1.20.5`（Format 29+） | 能否机械改名 |
| :--- | :--- | :--- | :--- |
| `program/blur.json` / `blur.fsh` | `"vertex": "sobel"`（输出 `oneTexel`），1 像素步进加权模糊，uniform 为 `BlurDir` / `Radius` | **两文件从原版彻底移除** | 不可直接保留或重命名 |
| `program/blur.vsh` | 不存在 | **新增**：仅输出 `sampleStep = (1.0 / InSize) * BlurDir` | 新版 `box_blur` 与 `entity_outline_box_blur` 共同顶点 stage |
| `program/box_blur.json` / `.fsh` | 不存在 | `"vertex": "blur"`；新增 `RadiusMultiplier`；按 2 步进采样 `sampleStep * a`（依赖 `GL_LINEAR`） | 旧 `blur.fsh` 使用 `oneTexel` 且步进假设最近邻，不能机械改为 `box_blur.fsh` |
| `program/entity_outline_box_blur.json` / `.fsh` | 实体轮廓共用 `blur`（`Radius = 2.0`） | 拆出专用程序，保留 `blurred.a` 并按 2 步进采样 `sampleStep` | 不可与 `blur` 互相替代 |
| `post/blur.json` & `post/entity_outline.json` | 引用 `"name": "blur"` | `blur.json` 改用 6-Pass `box_blur`（乘数 `1.0 / 0.5 / 0.25`）+ `use_linear_filter: true`；`entity_outline.json` 改用 2-Pass `entity_outline_box_blur` + `use_linear_filter: true` | 旧包仅覆写 `post/{blur,entity_outline}.json` 而未自带 `program/blur.*` 时，在 29+ 加载会报缺少 `program/blur.json` 警告并置空 |

### 1.4 死文件处置口径：`EFFECTS` 退役资产一律删除

格式 29 起，上述 20 套 `post/*.json`、21 项退役 `program/*.json` 及其无人复用的 `.vsh` / `.fsh` 在客户端已**没有任何消费方**——继续留在包里既不会被加载，也永远不会产生效果。[`PostEffect29Upgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffect29Upgrades.java) 按「下一版本无消费即删除」处理：

| 情形 | 处理 | 警告留痕 |
| :--- | :--- | :--- |
| 激活后处理（`ACTIVE_POST_EFFECTS` 6 套）引用已被原版删除的程序/阶段，且包内无自带程序 | 删除该 `post/*.json`，恢复原版回退（否则 `loadEffect` 失败后 `effectActive` 未置空，后续 `setUniform` 走 use-after-free） | 含程序名与「removed in format 29 … fails to load」 |
| 退役 `post/*.json`（`RETIRED_POST_EFFECTS` 20 套）不再被 `GameRenderer.EFFECTS` 加载 | 直接删除 | 含「vanilla stopped loading GameRenderer.EFFECTS post shader 'X' in format 29」 |
| 退役 `program/*.json`（`RETIRED_PROGRAMS` 21 项）且无存活后处理链引用 | 删除；`blur` 单独说明被 `box_blur` / `entity_outline_box_blur` 取代 | 含「removed dead file so vanilla fallback applies」 |
| 退役 `program/*.vsh` / `.fsh` 且不被存活程序引用 | 删除（`sobel.vsh` 因被 `bits` / `color_convolve` / `entity_outline` 复用而保留） | 含「vertex stage」/「fragment stage」 |
| 包内自带程序被存活后处理链引用（自洽覆写） | 保留，不改写 GLSL（红线 12） | 无 |
| 非 `minecraft` 命名空间下的 `shaders/post|program` | 不读不改 | 无 |

---

## 2. 粒子合流与模型版本锚点清理（4 文件）

- [`ParticleEngine.java`](../../../refer/diff/28-29.patch#L1060-L1090) & [`SpellParticle.java`](../../../refer/diff/28-29.patch#L1091-L1147)：
  - 移除 `ParticleTypes.AMBIENT_ENTITY_EFFECT` 与 `SpellParticle.AmbientMobProvider`（原固定 `setAlpha(0.15F)`）；`ParticleTypes.ENTITY_EFFECT` 的 `MobProvider` 改名为 `MobEffectProvider implements ParticleProvider<ColorParticleOption>`，直接从 `ColorParticleOption` 读取 RGBA（信标/隐身等环境药水粒子改由服务端下发低 alpha 的 `ColorParticleOption`）。
  - JAR 核对确认 `1.20.3` 与 `1.20.5` 中 `assets/minecraft/particles/entity_effect.json` 与 `ambient_entity_effect.json` 均为 `["minecraft:effect_7", ..., "minecraft:effect_0"]`；旧包若单独修改过 `ambient_entity_effect.json` 而未改 `entity_effect.json`，因新机制已取消独立粒子 ID 且无法在不影响普通药水效果的前提下合并两条路径，保留原件不报错即可。
- [`BeeModel.java`](../../../refer/diff/28-29.patch#L1037-L1047)：删除 `createBodyLayer()` 内未使用局部变量 `float f = 19.0F;`，模型网格不变。
- [`ReportEnvironment.java`](../../../refer/diff/28-29.patch#L1048-L1059)：客户端汇报版本串由 `"24w10a"` 更新为 `"24w11a"`。
