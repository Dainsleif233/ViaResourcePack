# 资源包格式 5 → 6 源码变更总览（1.15.2 → 1.16.2）

> 依据源码补丁：[1.15.2@mojmap..1.16.2@mojmap.patch](../../../refer/diff/1.15.2@mojmap..1.16.2@mojmap.patch)（全补丁共 429 个改动文件，新增 17,727 行代码，删除 11,200 行代码；全部采用官方 Mojang 映射体系）。
>
> 在 Minecraft 1.16「下界更新（Nether Update）」初期（1.16 – 1.16.1），资源包格式版本依然延续为 5；直到 **1.16.2**（快照 1.16.2-rc1，修复 MC-197275 时），官方正式宣布将资源包格式版本跃升为 **`6`**（涵盖 1.16.2 – 1.16.5）。
> 官方源码补丁揭示了从 1.15.2 到 1.16.2 期间资源与客户端架构的多项核心演进：
> 1. **墙方块状态与模型语法重构（Wall Blockstates Overhaul）**：为了支持墙体之间以及墙与完整方块之间的无缝平齐连接，四向连接属性从旧版的简单布尔值（`true` / `false`）重构为三态枚举（`none` / `low` / `tall`）；旧资源包中的 `*_wall.json` 若不升级，在 1.16.2+ 将直接报错缺少变体状态；
> 2. **选包界面与资源包架构全面重写**：彻底废弃旧的 `ResourcePackList.java` 与 `ResourcePackSelectScreen.java`，引入双栏拖拽选包架构（`PackSelectionScreen` 与 `PackSelectionModel`），支持外部 ZIP 拖放安装；抽象出 `PackResources` 接口与 `PackSource` 来源标记，将原先的适配器类规范重命名为 `LegacyPackResourcesAdapter` 与 `PackResourcesAdapterV4`；
> 3. **原版程序员材质独立内建化（Programmer Art Pack）**：在 `ClientPackSource` 中通过 `createProgrammerArtPack` 将 1.14 以前的经典像素材质作为内置资源包独立分发并提供运行时切换能力；
> 4. **物品属性函数集中注册表（ItemProperties）**：新增 `ItemProperties.java`（+315 行），将分散在各处、用于驱动模型重载谓词（Overrides）的属性函数（指南针、时钟、弓、弩、盾牌、钓鱼竿等）统一收拢注册；
> 5. **文本与字体排版引擎升级**：新增 `StringSplitter.java`（+440 行），引入 `FormattedCharSequence` 与 `FormattedText`，重构 `Font.java`，实现复杂的双向文本（Bidi / RTL）与格式化智能断行；
> 6. **Fabulous（极佳）分层半透明渲染与 GPU 硬件检测**：引入 `shaders/post/transparency.json` 支持极致平滑的分层半透明混合；新增 `GpuWarnlistManager.java` 读取 `gpu_warnlist.json` 进行显卡兼容性检测；
> 7. **下界生物模型与经典实体演进**：引入猪灵、炽足兽、疣猪兽等全套模型；经典僵尸猪人（`PigZombie`）被僵尸猪灵（`ZombifiedPiglin`）全面取代。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [墙方块状态重构与多部分并集语法](wall-blockstates-and-multipart.md) | 墙体四向属性由布尔到 `none/low/tall` 枚举的彻底转变、`multipart` 中 `when` 条件的 `low|tall` 并集语法支持、`variants` 笛卡尔积变体拆分算法、为什么 `up` 依然保留为布尔值、无缝平齐墙体渲染原理 |
| [选包界面全面重写与资源包架构解耦](pack-selection-and-resources-refactor.md) | `PackSelectionScreen` 与 `PackSelectionModel` 双栏模型、拖拽文件直接安装机制、`Pack` 接口到 `PackResources` 的架构演变、`PackSource` 来源分类体系、内建程序员材质包（`createProgrammerArtPack`）机制 |
| [物品属性注册表、字体排版与极佳渲染](item-properties-font-and-fabulous.md) | `ItemProperties.java` 集中注册表与模型 Overrides 谓词、`StringSplitter` 与 `Font` 文本排版引擎（Bidi / RTL）、Fabulous（极佳）半透明着色器（`transparency.json`）、GPU 黑名单（`GpuWarnlistManager`）、僵尸猪人至僵尸猪灵演进与红线 12 判定 |

---

## 一、格式号升版判定（`5 → 6`）

在 1.16.2 中，资源包版本正式升为 **`6`**：

| 源码文件（补丁行号） | 改动位置 | 核心变动与影响 |
| --- | --- | --- |
| `client/Minecraft.java` (`2196–2225`) | `createClientPackAdapter` 接口参数重构 | 接收 `Supplier<PackResources>` 并输出统一的 `Pack` 对象；内部依然维持对旧格式的层级兼容：`i <= 3` 嵌套 `adaptV3`（`LegacyPackResourcesAdapter`），`i <= 4` 嵌套 `adaptV4`（`PackResourcesAdapterV4`） |
| `client/resources/ClientPackSource.java` (`42431–42460`) | 服务器包加载与程序员材质包构造 | 使用 `PackCompatibility.forFormat(packMetadataSection.getPackFormat())` 评估格式 6 兼容性；新增 `createProgrammerArtPack` 注册内建程序员材质包 |
| `client/gui/screens/packs/PackSelectionModel.java` (`21920–22160`) | **全新增类**（244 行） | 维护资源包的选中、未选中、移动、固定顶底及兼容性状态，通过 `PackCompatibility` 枚举触发非格式 6 的二次点击确认提示 |
| `client/gui/screens/packs/PackSelectionScreen.java` (`22450–22790`) | **全新增类**（338 行） | 取代旧的 `ResourcePackSelectScreen`，提供全新视觉的双栏拖拽选包体验与本地文件直接拖放安装 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方更新日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有的破坏性改动 |
| --- | --- | --- |
| **墙体模型与连接升级（MC-197275）** | 墙体四向属性由 `true`/`false` 变成 `none`/`low`/`tall`；支持无柱高墙和低墙的无缝过渡 | 旧资源包中的 `assets/minecraft/blockstates/*_wall.json` 依然声明 `north=true` 等旧布尔键，在 1.16.2 会导致原版模型加载器找不到匹配状态，引起方块状态缺失报错或墙体渲染错误 |
| **全新资源包选择界面** | 删除旧的单向列表组件，重写为左右双栏（`TransferableSelectionList`），支持拖拽重排序与直接将 ZIP 拖放进游戏窗口 | 资源包内部数据结构解耦为 `PackResources` 与 `PackSource`；旧的单层列表钩子与界面调用被彻底摧毁 |
| **程序员材质独立分发** | 游戏客户端内建 `resourcepacks/programmer_art.zip`，通过 `createProgrammerArtPack` 注入资源包列表 | 旧版原版材质不再混入核心 jar 默认资产，而是以独立的降级资源包形式与用户自定义资源包平级交互 |
| **物品模型属性谓词统一** | 新增 `ItemProperties.java` 静态注册表，集中管理所有原版物品模型动态谓词 | 废除了直接在 `Item` 类中内联注册谓词的方法，磁石指南针（`lodestone_tracker`）等新谓词全部走集中注册 |
| **Fabulous（极佳）画质** | 引入 `transparency.json` 深度分层着色器，解决云层、水面、半透明方块和手持道具的排序穿透问题 | 若资源包自定义后处理着色器（Post-processing shaders），需适配新增的半透明通道缓冲管线 |

---

## 三、ViaResourcePack 项目迁移实现完整性评估

对照 AGENTS.md 规范与项目源码（`top.syshub.viarp.convert.classic.ClassicPackUpgrades` 的 `case 6` 以及 `ClassicWallUpgrade.java`）：

1. **墙方块状态迁移（`ClassicWallUpgrade.apply`）——高保真实现**：
   - 自动扫描 `assets/minecraft/blockstates/*_wall.json`；
   - **`multipart` 语法迁移**：将 `when` 条件中的 `true` 智能重写为 `low|tall` 并集，将 `false` 重写为 `none`，严格保留 `up` 的布尔属性；
   - **`variants` 语法迁移**：针对 variants 键不支持 `|` 并集语法的限制，执行笛卡尔积展开，将包含旧布尔的变体拆分为逐条枚举变体组合（最大安全阈值 256 条），保证旧包自定义墙体在新版游戏引擎中完整生效；
   - 幂等性防护：对已是新版 `low`/`tall` 枚举的现代墙体文件保持原样，防止二次重复污染。
2. **格式号升版与资源包描述元数据——完整适配**：
   - 将 `pack.mcmeta` 的 `pack_format` 从 5 推进至 6，避免 1.16.2+ 客户端弹出红色不兼容警告或触发回退机制。
3. **下界新增生物、方块与道具——完全符合红线 12**：
   - 猪灵、炽足兽、下界黑石、下界合金等属于 1.16 新版新增内容，旧资源包并未声明过此类资产；
   - 转换器严格遵循定义变更准则，不进行凭空补齐或伪造，交由游戏原版默认资产兜底。
