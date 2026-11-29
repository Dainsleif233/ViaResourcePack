# 资源包格式 8 → 9 源码变更总览（1.18.2 → 1.19）

> 依据源码补丁：[1.18.2@mojmap..1.19@mojmap.patch](../../../refer/diff/1.18.2@mojmap..1.19@mojmap.patch)（全补丁共 379 个改动文件，新增 11,162 行代码，删除 6,599 行代码；全部采用官方 Mojang 映射体系）。
>
> Minecraft 1.19「荒野更新（The Wild Update）」引入了深暗之域（Deep Dark）、监守者（Warden）、红树林沼泽以及全新生态生物。在此版本中，资源包格式版本正式从 8 跃升为 **`9`**（快照 22w11a 起升号，涵盖 1.19 – 1.19.2）。
> 官方源码补丁揭示了从 1.18.2 到 1.19 期间客户端资源包体系与渲染子系统的核心演进：
> 1. **`pack.mcmeta` 新增 `filter` 正则过滤元数据**：允许资源包在根元数据中声明 `filter.block` 规则列表，通过正则表达式（`namespace` 与 `path`）选择性屏蔽下层资源包（如更低优先级的材质包或原版核心资源）中的特定资产，实现真正的资源级排除能力；
> 2. **关键帧骨骼动画框架（Keyframe Animation Framework）**：在 `net.minecraft.client.animation` 下新建统一的骨骼关键帧动画引擎（`KeyframeAnimations.java`、`AnimationDefinition.java`），驱动监守者（Warden）高达 918 行的精细攻击/嗅探动画与青蛙（Frog）的高拟真运动；
> 3. **监守者（Warden）多层生物发光渲染管线**：为监守者引入独特的发光心脏（`warden_heart`）、脉动斑点（`warden_pulsating_spots`）与生物发光图层（`warden_bioluminescent_layer`），配合黑暗（Darkness）效果在 `FogRenderer.java` 中实现全屏脉动暗化；
> 4. **游戏选项系统彻底面向对象重构**：彻底删除使用了十余年的 `Option.java`（净删除 579 行代码），引入强类型、支持验证器与动态工具提示的 **`OptionInstance<T>`**（+425 行）；
> 5. **运输船（Chest Boat）独立纹理体系**：红树木船与全系木质运输船正式独立为 `textures/entity/chest_boat/` 专用命名空间；
> 6. **安全聊天与签名体系初始化**：引入公私钥对（`ProfileKeyPairManager`）与聊天预览（`ChatPreviewRequests`），为后续 1.19.1+ 聊天举报与签名奠定基础。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [元数据过滤器与客户端选项系统重构](pack-filter-and-options-refactor.md) | `pack.mcmeta` 的 `filter.block` 正则屏蔽语法全解、为什么 `filter` 属于 A 类单纯新增且无需向后移动、`OptionInstance<T>` 现代设置架构替换旧 `Option` 枚举、聊天签名与消息预览界面重构 |
| [关键帧骨骼动画体系与生物模型演进](keyframe-animations-and-entity-models.md) | 全新骨骼关键帧动画引擎架构（`AnimationDefinition`、`Keyframe`）、监守者（Warden）多层脉动与生物发光贴图、运输船（Chest Boat）专属纹理路径、恢复指南针模型谓词与红线 12 遵循 |

---

## 一、格式号升版判定（`8 → 9`）

在 1.19 中，资源包版本正式升为 **`9`**：

| 源码文件（补丁行号） | 改动位置 | 核心变动与影响 |
| --- | --- | --- |
| `client/resources/model/ModelBakery.java` (`29800–29950`) | 模型图集与谓词解析更新 | 增加对运输船、红树木变种、恢复指南针（`recovery_compass`）模型的注册与烘焙 |
| `client/OptionInstance.java` (`1400–1825`) | **全新增类**（425 行代码） | 统一接管全游戏选项实例（音频、视频、操控、可访问性），废除旧 `Option` |
| `client/animation/KeyframeAnimations.java` (`120–250`) | **全新增架构** | 统一管理生物动作通道与时间轴变换矩阵计算 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方更新日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有的破坏性改动 |
| --- | --- | --- |
| **资源包过滤器（Pack Filter）** | `pack.mcmeta` 支持可选的 `filter.block` 数组，声明正则屏蔽下层资产 | 这是一个纯新增可选语法，没有改变旧资源包内部已有材质或模型的任何定义，旧包完全向后兼容 |
| **监守者与深暗之域** | 引入全新实体模型 `WardenModel`、多张发光贴图与 918 行独立骨骼动画定义 | 监守者采用了不同于传统生物的复杂发光层着色器与脉动逻辑，不属于旧包既有内容定义变更 |
| **运输船（Chest Boat）** | 新增带箱子的船实体，拥有专属目录 `textures/entity/chest_boat/` | 箱子船没有直接拼合普通船材质，而是拥有独立的贴图文件；旧包若未提供箱子船贴图，原版自动加载内置默认材质 |
| **黑暗效果（Darkness Effect）** | `FogRenderer.java` 根据脉动因子计算迷雾衰减距离与屏幕暗度 | 该效果是游戏内置渲染器着色行为，无需在资源包中提供多余覆写 |
| **设置项重构** | `Option.java` 彻底废除，所有设置控件改为 `OptionInstance` | 破坏性改写了客户端 UI 设置界面类的调用方式，但不影响资源包本身的 assets 资产 |

---

## 三、ViaResourcePack 项目迁移实现完整性评估

对照 AGENTS.md 规范与项目源码（`top.syshub.viarp.convert.classic.ClassicPackUpgrades` 的 `case 9`）：

1. **`case 9` 的实现与红线 12 遵循**：
   - 源码记录：`// filter 是可选新增的元数据，属 A 类单纯新增；没有旧资源需要据此移动。`
   - **完全符合定义变更准则**：
     - `filter` 语法是 1.19 新增的可选高级特性，旧资源包并未声明过此类属性；
     - 旧资源包升级至格式 9 时，其既有模型、贴图、音频和方块状态在新版中**没有任何等价换名或定义方式破坏**；
     - 升级器严格遵循“不猜测、不伪造”原则，不为旧包凭空合成虚假的 `filter` 规则；
2. **格式号安全推进**：
   - 资源包元数据版本推进至 9，使旧包能在 1.19 客户端原生兼容加载，完全免除玩家界面的不兼容红色感叹号警示。
