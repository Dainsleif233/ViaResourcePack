# Format 18 → 19 源码级变更分析（1.20.2 → 23w40a–23w42a 快照窗）

本文档基于反混淆源码补丁 `refer/diff/18-19.patch`（52 个修改类文件、约 4100 行 diff，全部位于
`net/minecraft/client/**`），系统梳理 Minecraft 资源包格式从 **Format 18**（1.20.2 正式版）跃迁至
**Format 19**（1.20.3 开发周期快照窗 23w40a–23w42a）的全部客户端变更，并按项目红线 12 逐项判定
迁移职责。补丁内 `ReportEnvironment` 的内嵌字符串由 `"23w41a"` 改为 `"23w42a"`，证明本补丁
至少覆盖至 23w42a，即格式 19 对应的快照窗。

**核心结论先行：本边界对既有资源包资产是「零定义变更」边界。** 52 个文件的改动全部属于两类：

1. **新特性新增（A 类，原版兜底）**：Crafter 全家桶、`options.hideSplashTexts` 选项、
   `minecraft:white_smoke` 粒子、损坏世界恢复界面（`RecoverWorldDataScreen`）及其语言键族；
2. **引擎内部重构（C 类，无资产影响）**：渲染缓冲尺寸与内存池、崩溃流程、皮肤加载（authlib）、
   屏幕回调签名、世界加载流程等。

既无路径改名，也无精灵大图重切、模型格式变化、`sounds.json` 事件改名或 `.mcmeta` 规范变化。
因此 `IntermediatePackUpgrades` 的 `case 19` 落入 `default`（空实现）是红线 12 下的正确实现，
项目对本边界的迁移**已经完整**。

---

## 1. 版本与格式跃迁事实

- **版本基准**：
  - **起始基准**：Minecraft 1.20.2 正式版（Format 18，GUI Sprite 架构与 8×20 滑杆手柄已定型）；
  - **目标基准**：Minecraft 1.20.3 开发周期快照窗 23w40a–23w42a（Format 19）。
- **格式声明**：`SharedConstants` 资源包格式升至 19；数据包格式同步进入 1.20.3 快照期
  （本补丁全部为客户端文件，数据包侧不在补丁范围）。
- **资产定义零变化**：补丁中不存在任何 `textures/`、`models/`、`sounds/`、`lang/`、
  `atlases/`、`shaders/` 资源读取路径或解析 Schema 的改动；`SoundEngine`/`SoundManager`
  的 diff 均为播放与生命周期管理重构（如 `emergencyShutdown`），无事件改名或音频组织变化；
  `PackSelectionScreen` 的 diff 为界面刷新细节，不改变 `pack.mcmeta` 解析。

---

## 2. 变更分类与红线 12 判定

依据项目红线 12（**严格限定迁移职责为「旧包既有素材在新版定义方式的变更」，不猜测、不伪造新版增量**）：

### 2.1 A 类：纯增量新内容（遵循红线 12 无需后向补全，交由原版默认资源兜底）

| 新增项 | 内容 | 判定依据 |
| :--- | :--- | :--- |
| **Crafter（合成器）** | `textures/gui/container/crafter.png` 容器贴图、`CrafterScreen`（禁用槽位精灵 + `gui.togglable_slot` 键）、`MenuType.CRAFTER_3x3` 注册、`SoundEvents.CRAFTER_CRAFT`/`CRAFTER_FAIL`（`SoundSource.BLOCKS`，经 `LevelRenderer` 客户端事件 1049/1050 播放） | 全部为 19 窗口内首次出现；格式 18 及更早的旧包不可能引用 |
| **隐藏标语选项** | `options.hideSplashTexts` + `options.hideSplashTexts.tooltip`（`Options` 新增 `OptionInstance`，`TitleScreen` 渲染处生效，加入 `AccessibilityOptionsScreen`） | 纯新增选项与键，无改名 |
| **白烟粒子** | `minecraft:white_smoke` 粒子类型 + `WhiteSmokeParticle`（继承 `BaseAshSmokeParticle`），注册进 `ParticleEngine`，试炼刷怪笼等改用 | 纯新增粒子 |
| **损坏世界恢复界面** | `RecoverWorldDataScreen` 与 `recover_world.*` 键族；`WorldOpenFlows.checkForBackupAndLoad` 流程；`LevelSummary.primaryActionActive`/`canJoin` 重构 | 纯新增界面；旧包无对应资产 |
| **不兼容世界提示** | `WorldSelectionList` 的 `INCOMPATIBLE_VERSION_TOOLTIP`（`selectWorld.incompatible.tooltip`，红色）、`WorldOpenFlows` 的不兼容 `AlertScreen`（`selectWorld.incompatible.title/description`） | 键本体不在客户端代码补丁范围（lang 文件不在补丁内），无论新旧键都是「使用/新增」，不构成改名迁移 |

### 2.2 C 类：引擎内部重构（无资源包资产影响）

详见 [client-internals.md](client-internals.md)：渲染缓冲尺寸大改与删除
`rendertype_translucent_no_crumbling`、`SectionBufferBuilderPool` 内存池、崩溃流程重构、
`SkinManager` authlib 重构、`ConfirmLinkScreen` 静态助手、屏幕回调 `Runnable` 化、
`WorldOpenFlows`/`EditWorldScreen`/`SelectWorldScreen` 重构、`UI_BUTTON_CLICK` Holder 解引用等。

---

## 3. 子文档索引

| 文档 | 重点内容 | 对应补丁主要文件 |
| :--- | :--- | :--- |
| [crafter-and-new-features.md](crafter-and-new-features.md) | Crafter 全家桶（贴图/界面/音效/槽位协议）、`hideSplashTexts` 选项、白烟粒子、损坏世界恢复界面与世界选择重构 | `CrafterScreen.java`、`MenuScreens.java`、`MultiPlayerGameMode.java`、`Options.java`、`TitleScreen.java`、`ParticleEngine.java`、`WhiteSmokeParticle.java`、`RecoverWorldDataScreen.java`、`WorldOpenFlows.java`、`WorldSelectionList.java` |
| [client-internals.md](client-internals.md) | `RenderType` 缓冲尺寸与 shader 删除、区块渲染内存池、崩溃流程、皮肤加载 authlib 重构、屏幕回调签名与静态助手、世界加载流程 | `RenderType.java`、`RenderBuffers.java`、`GameRenderer.java`、`SectionBufferBuilderPool.java`、`SectionRenderDispatcher.java`、`Minecraft.java`、`SkinManager.java`、`ConfirmLinkScreen.java`、`Main.java` |

---

## 4. 迁移实现对比与总结

| 特性 / 差异项 | 1.20.2 (格式 18) | 23w40a–23w42a (格式 19) | ViaResourcePack 当前实现 | 状态与评估 |
| :--- | :--- | :--- | :--- | :---: |
| **资源路径 / 贴图组织** | 18 规范 | 零变化 | 无需任何迁移规则 | **完整实现 (零定义变更)** |
| **Crafter 容器贴图与音效** | 不存在 | `gui/container/crafter.png`、`CRAFTER_CRAFT`/`CRAFTER_FAIL` | 旧包无此素材，严格依据红线 12 默认回退原版资源 | **完整实现 (遵从红线 12)** |
| **`hideSplashTexts` 选项与键** | 不存在 | 新增 `OptionInstance` + 两个语言键 | 纯新增键，无改名迁移点 | **完整实现 (遵从红线 12)** |
| **`white_smoke` 粒子** | 不存在 | 新增粒子类型与粒子类 | 纯新增，原版兜底 | **完整实现 (遵从红线 12)** |
| **损坏世界恢复界面** | 不存在 | `RecoverWorldDataScreen` + `recover_world.*` 键族 | 纯新增界面，原版兜底 | **完整实现 (遵从红线 12)** |
| **`rendertype_translucent_no_crumbling`** | 存在 | 删除（连同核心 shader 文件） | 原版删除自有未用文件；自定义覆盖场景无破坏面，shader 迁移亦非本模组职责 | **设计上安全隔离** |
| **渲染缓冲 / 崩溃 / 皮肤加载重构** | 旧实现 | 引擎内部重构 | 无资产影响 | **设计上安全隔离** |
| **格式路由识别** | 路由支持 18 | 路由支持 19（及快照期后续节点 20/21） | `PackFormatHistory.FORMATS` 包含 `19 20 21`，严格逐级分发；`IntermediatePackUpgrades` `case 19` 落 `default`（空） | **完整实现** |

**结论**：格式 18 → 19 是 1.20.3 快照期的「纯增量 + 引擎重构」边界，对旧资源包迁移零要求。
`IntermediatePackUpgrades.apply` 对 `case 19` 不注册任何规则（落入 `default`，其注释
「其余发布节点未确认本类能安全执行的迁移；不是完整的语义覆盖声明」与本判定一致），在红线 12
下为**正确且完整**的实现，无需补充任何迁移规则。本卷其余快照节点（20/21）需以对应窗口的源码
补丁另行取证。