# Format 28 → 29 源码级变更分析（24w10a → 24w11a）

本文档基于反混淆源码补丁 [`refer/diff/28-29.patch`](../../../refer/diff/28-29.patch)（**34 个客户端类文件**：34 个修改文件 + 0 个新增文件 + 0 个删除文件，共 **1489 行** diff，全部位于 `net/minecraft/client/**`），结合本地 `1.20.3` / `1.20.5` 客户端 JAR 资产、SHA-256 与 Shader JSON/GLSL 实证，系统梳理 Minecraft 资源包格式从 **Format 28**（`24w09a` – `24w10a`）跃迁至 **Format 29**（`24w11a`）的全部客户端源码变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `24w10a` → `24w11a` 为锚点确认（[补丁 :1055-1056](../../../refer/diff/28-29.patch#L1055-L1056)）。*

**核心结论**：
1. **终末之诗暗角纹理拆分（C 类 1 对 2 无损拆分，已实现）**：[`WinScreen`](../../../refer/diff/28-29.patch#L722-L723) 将 `VIGNETTE_LOCATION` 从 `textures/misc/vignette.png` 改为 `textures/misc/credits_vignette.png`，而游戏内 HUD（`Gui.renderVignette`）继续读取 `vignette.png`。`1.20.5` JAR 实测两者 PNG 字节与 `.png.mcmeta`（`blur: true`）**逐字节一致**（SHA-256 `1EBFDB9E...`，7037 B），渲染混合与尺寸调用完全相同。已在 [`IntermediatePackUpgrades` `case 29`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L90-L94) 实现非覆盖 1 对 2 复制（含边车 `.mcmeta`）。
2. **世界内 / 世界外 GUI 背景与分隔线拆分（C 类 1 对 2 无损拆分，已实现）**：[`Screen`](../../../refer/diff/28-29.patch#L486-L509) 与 [`AbstractSelectionList`](../../../refer/diff/28-29.patch#L96-L129) 按 `minecraft.level == null` 拆出四枚 `inworld_*` 资产：`inworld_menu_background.png`、`inworld_menu_list_background.png`、`inworld_header_separator.png`、`inworld_footer_separator.png`（同时四个方块编辑屏改调 `renderTransparentBackground` 以免误用模糊与泥土）。`1.20.5` JAR 实测这四枚 `inworld_*` 纹理与各自非 `inworld` 原版文件**逐字节一致**。[`IntermediatePackUpgrades` `case 29`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L90-L94) 已补齐这 4 组纹理及边车的非覆盖派生复制，详见 [inworld-gui-and-credits-vignette.md](inworld-gui-and-credits-vignette.md)。
3. **后处理管线重构与 `blur → box_blur`（B 类着色器语义变更：不可机械改名；已补故障防护与警告）**：[`GameRenderer`](../../../refer/diff/28-29.patch#L1163-L1261) 移除 `EFFECTS` 数组（24 项）与 `cycleEffect()`，`1.20.5` JAR 移除 20 套未用 `shaders/post/*.json` 与 46 项 `shaders/program/*`（包含 `blur.json`、`blur.fsh`），新增 `blur.vsh`（改传 `sampleStep`）、`box_blur.{json,fsh}` 与 `entity_outline_box_blur.{json,fsh}`；[`PostChain`](../../../refer/diff/28-29.patch#L1360-L1460) 新增向后兼容的可选字段 `use_linear_filter`（缺省 `false → GL_NEAREST`）；菜单模糊 `uniform` 由 `"Alpha"` 改为 `"Radius"`（`blurriness * 10.0F >= 1.0F`）。由于顶点 stage 从 `sobel.vsh`（`oneTexel`）变为 `blur.vsh`（`sampleStep`）且 `box_blur` 依赖线性采样与 `RadiusMultiplier`，不能机械改名；[`PostEffect29Upgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffect29Upgrades.java) 已实现全量清理：**删除**因引用已移除原版程序（含缺失 `program/blur` / 阶段）而必败的激活 `post/*.json` 覆写（恢复原版回退），并**删除**格式 29 起已无任何消费方的死文件——退役 `EFFECTS` 的 20 套 `post/*.json`、21 项退役 `program/*.json` 及对应 `.vsh`/`.fsh`（程序被存活后处理链复用时保留）。每一处删除都留一条 `Format 29` 警告说明原版为何停止消费，不把无消费文件继续留在包里。详见 [post-effects-and-particles.md](post-effects-and-particles.md)。
4. **粒子合流与纯新增/重构内容（无需迁移）**：`ParticleTypes.AMBIENT_ENTITY_EFFECT` 合并进 `ENTITY_EFFECT`（`SpellParticle.MobEffectProvider` 改用 `ColorParticleOption` 传 alpha，原版 `particles/*.json` 逐字节未变）；`CreateWorldScreen` 新增完全透明的 `tab_header_background.png`（16×16 `alpha=0`）；`PanoramaRenderer` 收纳 `PANORAMA_OVERLAY`、`VideoSettingsScreen` 增加模糊滑块、`SkinCustomizationScreen` / `ControlsScreen` 迁往 `OptionsList` 等均无既有资产路径破坏。
5. **迁移完整性评估（已完成）**：[`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 与 [`IntermediatePackUpgrades` `case 29`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L90-L94) 均已就位——已实证可无损迁移的 5 组 C 类路径拆分、导致加载失败的激活后处理故障防护，以及 B 类 `blur` / `EFFECTS` 死文件的删除清理均已落地并由单元测试覆盖。

---

## 1. 版本与格式跃迁事实（34 个文件分组全览）

按职责将 [`refer/diff/28-29.patch`](../../../refer/diff/28-29.patch) 的 **34** 个修改文件划分为互斥的 **4 组**（`15 + 11 + 4 + 4 = 34`）：

- **Inworld 菜单拆分、`credits_vignette` 与全景叠加**（15 文件修改）：
  - `Screen`、`AbstractSelectionList`、`AbstractWidget`、`TabButton`、`TabNavigationBar`、`CreateWorldScreen`、`WinScreen`、`TitleScreen`、`AccessibilityOnboardingScreen`、`PanoramaRenderer`、`LogoRenderer`、`AbstractCommandBlockEditScreen`、`AbstractSignEditScreen`、`JigsawBlockEditScreen`、`StructureBlockEditScreen`；
  - 将世界内外菜单背景与列表底纹/分隔线拆分为 `menu_*` vs `inworld_*`，四个方块编辑屏改用透明黑底，`WinScreen` 独立读取 `credits_vignette.png` 并补回滚动 `MENU_BACKGROUND`，`PanoramaRenderer` 接管 `PANORAMA_OVERLAY`，`CreateWorldScreen` 新增 `TAB_HEADER_BACKGROUND`（详见 [inworld-gui-and-credits-vignette.md](inworld-gui-and-credits-vignette.md)）。
- **`OptionsList` 扩充、设置项同步与 GUI 文本/交互调整**（11 文件修改）：
  - `OptionsList`（抽取 `OptionEntry` 抽象、支持 `List<AbstractWidget>`）、`SkinCustomizationScreen`、`ControlsScreen`（从 `GridLayout` 迁入 `OptionsList`）、`VideoSettingsScreen`（补充 `menuBackgroundBlurriness()`）、`LanguageSelectScreen` / `MouseSettingsScreen`（去冗余 `options.save()`，回车选中移入 `Entry.keyPressed`）、`EditGameRulesScreen`、`StatsScreen`（行高 `11→14`、灰字 `-8355712 → -4539718`）、`TelemetryInfoScreen`、`KeyboardHandler`（Ctrl+B 朗读判定顺序调整）、`Minecraft`（`setScreen` 重置 `InputType.NONE`）。
- **后处理着色器精简、线性采样与手持光照修复**（4 文件修改）：
  - `GameRenderer`、`PostChain`、`PostPass`、`Gui`；
  - 移除 `EFFECTS` 数组及 `cycleEffect()`，菜单模糊改为 `"Radius"`（`h >= 1.0F`），`PostChain`/`PostPass` 新增可选 `"use_linear_filter"`，`renderItemInHand` 重置模型视图矩阵栈以修正世界空间持物着色，`renderSavingIndicator` 由 `Gui` 图层移交 `GameRenderer.render` 直接调用（详见 [post-effects-and-particles.md](post-effects-and-particles.md)）。
- **粒子通道合并与杂项清理**（4 文件修改）：
  - `ParticleEngine`、`SpellParticle`（移除 `AmbientMobProvider`，`MobProvider` → `MobEffectProvider(ColorParticleOption)`）、`BeeModel`（删未使用局部 `float f`）、`ReportEnvironment`（版本串锚点 `24w10a → 24w11a`）。

---

## 2. 变更分类与红线 12 判定

### 2.1 C 类可机械迁移的 1 对 2 路径拆分（`1.20.3` / `1.20.5` JAR 实证）

| 旧路径（`assets/minecraft/textures/`） | 格式 28 及之前消费方 | 格式 29 起拆分出的新路径 | JAR SHA-256 核对（`1.20.5`） | 迁移可行性（红线 12） |
| :--- | :--- | :--- | :--- | :--- |
| `misc/vignette.png`（含 `.mcmeta`） | 游戏内 HUD + 终末之诗 `WinScreen` | `misc/credits_vignette.png`（含 `.mcmeta`）专供 `WinScreen` | PNG 与 `.mcmeta` 均**逐字节一致**（7037 B，`blur: true`） | **可安全自动复制**（保留原件 + 不覆盖目标；含边车 `.mcmeta`） |
| `gui/menu_background.png` | 世界外 + 世界内所有继承 `Screen` 的菜单 | `gui/inworld_menu_background.png` 专供世界内（`level != null`） | **逐字节一致**（96 B，`16×16 rgba(0,0,0,64)`） | **可安全自动复制**（针对格式 28 已自定义的半透明背景保持一致） |
| `gui/menu_list_background.png` | 世界外 + 世界内所有列表 | `gui/inworld_menu_list_background.png` 专供世界内列表 | **逐字节一致**（96 B，`16×16 rgba(0,0,0,112)`） | **可安全自动复制**（同上） |
| `gui/header_separator.png` | 格式 13+ 世界外 + 世界内列表/Tab 顶线 | `gui/inworld_header_separator.png` 专供世界内列表 | **逐字节一致**（107 B，`32×2`） | **可安全自动复制**（同上） |
| `gui/footer_separator.png` | 格式 13+ 世界外 + 世界内列表/页脚底线 | `gui/inworld_footer_separator.png` 专供世界内列表 | **逐字节一致**（101 B，`32×2`） | **可安全自动复制**（同上） |

*注：与格式 22/24 一致，上述拆分均仅在目标路径（含 `.mcmeta`）未被同包占用时非覆盖派生，且仅限原版 `minecraft` 命名空间。*

### 2.2 B 类后处理着色器变更（不能机械迁移）

- **程序接口改变（`blur` → `box_blur` / `entity_outline_box_blur`）**：旧 `shaders/program/blur.json` 使用 `"vertex": "sobel"`（输出 `oneTexel`）与单步采样，且 `1.20.5` JAR 已**彻底删除 `shaders/program/blur.json` 与 `blur.fsh`**，改为新增输出 `sampleStep` 的 `shaders/program/blur.vsh` 供 `box_blur.fsh`（支持 `RadiusMultiplier` 与 2 倍步进线性滤波）与 `entity_outline_box_blur.fsh` 使用。直接改名会导致编译/渲染错误（红线 12 禁止猜测重写任意 GLSL）。
- **`PostChain` 失效风险**：若旧包仅覆写 `shaders/post/blur.json` 或 `shaders/post/entity_outline.json` 而指向已被原版移除的 `"name": "blur"`（且未自带 `shaders/program/blur.*`），在格式 29+ 客户端加载时会因缺少程序 JSON 打印 warning 并导致菜单模糊 / 发光轮廓失灵（不致全包加载崩溃，但属于应警告/评估处理的破损覆写）。
- **已退役 `EFFECTS`**：20 套 `shaders/post/*.json` 与 44 项专属 `program/*` 随 `GameRenderer.EFFECTS` 移除而停止加载（`creeper`、`spider`、`invert`、`entity_outline`、`blur`、`transparency` 六套后处理管线仍保留），旧包遗留的对应 `EFFECTS` 文件成为无消费死文件——`PostEffect29Upgrades` 直接删除这些死文件（含退役程序及其 `.vsh`/`.fsh`）并逐条警告留痕，而非继续保留。

### 2.3 A 类纯新增与无定义变更的引擎重构（无需迁移）

- `textures/gui/tab_header_background.png`：`16×16` 全透明新增贴图（仅作新标签页顶栏占位，旧包无需补齐）。
- `ambient_entity_effect` 并入 `entity_effect`：[`ParticleEngine`](../../../refer/diff/28-29.patch#L1077-L1087) 与 [`SpellParticle`](../../../refer/diff/28-29.patch#L1106-L1147) 移除 `AMBIENT_ENTITY_EFFECT` 改用 `ColorParticleOption` 传 alpha（`0.15F`），但 `particles/entity_effect.json` 与 `ambient_entity_effect.json` 内容均为 `effect_7..effect_0` 且 `ParticleDefinition` JSON 格式未变；若旧包仅改 `ambient_entity_effect.json` 的贴图列表，与普通 `entity_effect.json` 共用入口无法合并而不影响普通药水粒子，故保持不迁移。
- 四个方块编辑屏透明化、控件布局重排、`renderItemInHand` 模型视图栈修正及语言键零变动：全部为 Java 引擎内部修复，对资源包完全透明。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件组 |
| :--- | :--- | :--- |
| [inworld-gui-and-credits-vignette.md](inworld-gui-and-credits-vignette.md) | `inworld_*` 4 组背景/分隔线拆分、`WinScreen` `credits_vignette` 独立、4 方块编辑屏去模糊、`1.20.5` JAR 哈希实证及 11 文件 `OptionsList`/UI 重构 | 第 1 组（15 文件）+ 第 2 组（11 文件） |
| [post-effects-and-particles.md](post-effects-and-particles.md) | `GameRenderer.EFFECTS`（24 项）移除清单、`blur → box_blur`/`entity_outline_box_blur`、`use_linear_filter`、`renderItemInHand` 修复与 `SpellParticle` 合流 | 第 3 组（4 文件）+ 第 4 组（4 文件） |

---

## 4. 迁移实现对比与缺口清单

| 差异项 | 格式 28 (`24w10a`) | 格式 29 (`24w11a`) | ViaResourcePack 当前实现 | 评估 |
| :--- | :--- | :--- | :--- | :--- |
| **格式路由节点** | 节点 `28` | 节点 `29` | [`PackFormatHistory.FORMATS`](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L20) 已收录 `29`；[`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L90-L94) 已新增 `case 29` | **已实现并覆盖专有规则** |
| **`vignette.png` → `credits_vignette.png`** | 共用 `textures/misc/vignette.png` | `WinScreen` 改用 `credits_vignette.png`（逐字节等价拆分） | `splitCreditsVignetteAndInworldGui29` 非覆盖复制（含 `.mcmeta`）并保留原件 | **已实现**（不覆盖已有目标，不混用侧车） |
| **`inworld_*` 背景与分隔线拆分（4 组）** | 世界内外共用 `menu_*` / `header_separator` / `footer_separator` | 世界内改读 `inworld_*`（4 组均为逐字节等价拆分） | `splitCreditsVignetteAndInworldGui29` 将 4 组纹理及边车非覆盖复制至对应 `inworld_*` | **已实现** |
| **`blur` → `box_blur` / `entity_outline_box_blur`** | `blur.json` / `blur.fsh` + `sobel.vsh` | 删旧 `blur.{json,fsh}`，新增 `blur.vsh` 与 `box_blur*` | [`PostEffect29Upgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/PostEffect29Upgrades.java) 删除引用已删原版程序而必败的激活 `post/*.json`，并删除孤立 `program/blur.*` 与退役 `EFFECTS` 死文件及无引用退役阶段，逐条警告（[`migration-gaps.md:21`](../../research/migration-gaps.md#L21) 已记为「部分」） | **B 类不可机械改名；无消费文件已删除** |
| **`use_linear_filter` & `EFFECTS` 移除** | 24 项后处理列表、最近邻采样 | 新增可选 `use_linear_filter`（默认 `false`）、移除 20 套 `post/*.json` | 可选字段无需迁移（缺省即旧行为）；死文件由 `PostEffect29Upgrades` 删除 | **已实现**：可选字段向后兼容，无消费文件一律删除并警告 |
| **`tab_header_background.png` 新增** | 不存在 | `CreateWorldScreen` 顶栏 `16×16` 透明底图 | 无处理 | **完整（遵从红线 12）**：纯新增内容不补齐 |
| **`AMBIENT_ENTITY_EFFECT` 合并进 `ENTITY_EFFECT`** | 独立粒子类型与 `MobProvider` | `ColorParticleOption` 传 alpha，`particles/entity_effect.json` 不变 | 无处理 | **完整**：定义格式不变，无法为旧自定义 `ambient_entity_effect.json` 伪造分叉规则 |
| **`OptionsList` / 方块编辑屏去模糊 / `renderItemInHand` / `LogoRenderer` 等** | 旧布局与视图矩阵逻辑 | 4 编辑屏改透明黑底、布局/渲染修复 | 无资产定义变化 | **完整（无需迁移）** |
