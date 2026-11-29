# 资源包格式 6 → 7 源码变更总览（1.16.5 → 1.17）

> 依据源码补丁：[1.16.5@mojmap..1.17@mojmap.patch](../../../refer/diff/1.16.5@mojmap..1.17@mojmap.patch)（全补丁共 710 个改动文件，新增 22,541 行代码，删除 12,751 行代码；全部采用官方 Mojang 映射体系）。
>
> Minecraft 1.17「洞穴与山崖 第一部分（Caves & Cliffs Part I）」不仅引入了大量新生物与地下地貌，在底层技术与资源包体系上也迈出了里程碑式的步伐。在此版本中，资源包格式版本正式从 6 跃升为 **`7`**。
> 官方源码补丁揭示了此次跨代更新的核心特征：
> 1. **格式版本号彻底解耦与强类型化**：首次在 `version.json` 中将资源包格式（`resource`）与数据包格式（`data`）拆分为独立声明；客户端引入 `PackType.CLIENT_RESOURCES` 与 `PackCompatibility.forMetadata`，强类型隔离资源包版本评估；
> 2. **草径（Grass Path）全面更名为土径（Dirt Path）**：为了支持多种地面类型（如灰化土、菌丝、菌岩）均能被铲成小径，官方将 `grass_path` 链路全盘重构为 `dirt_path`，涵盖方块状态、方块模型、材质贴图与本地化翻译键；
> 3. **实体贴图路径规范化与历史 UV 修复**：普通鱿鱼贴图路径从根目录 `textures/entity/squid.png` 迁入子目录 `textures/entity/squid/squid.png`；同时修复了经典生物溺尸（Drowned）手臂贴图左右镜像颠倒的历史 Bug；
> 4. **Core Shaders 核心着色器时代开启**：游戏运行最低图形基准提升至 **OpenGL 3.2 Core Profile**；在 `assets/minecraft/shaders/core/` 目录下引入了完整的 JSON 核心着色器体系，由 `ShaderInstance.java` 集中管理数十种图层渲染器，废除了最后一批固定管线图形调用；
> 5. **实体几何模型系统全面声明化（Model Layers Revolution）**：彻底推翻了以往在实体模型构造器中硬编码部件的旧做法，引入 `LayerDefinitions.java`、`ModelLayers.java` 与 `EntityModelSet` 声明式拓扑架构，实体渲染器改用 `EntityRendererProvider.Context` 统一烘焙注入。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [土径全链路重构与实体贴图路径规范化](dirt-path-and-entity-textures.md) | 草径到土径（`dirt_path`）方块状态、模型、贴图与语言文件全量重构；鱿鱼贴图迁入子目录（`squid/squid.png`）与发光鱿鱼（`glow_squid.png`）；溺尸（Drowned）手臂镜像 UV 历史修复对旧包的翻转影响 |
| [Core Shaders 核心着色器体系与 OpenGL 3.2 跃升](core-shaders-and-opengl-core-profile.md) | OpenGL 3.2 Core Profile 硬件基准的确立、`ShaderInstance.java` 与 `GameRenderer.java` 核心着色器生命周期、`shaders/core/` JSON 描述符与渲染图层映射（`rendertype_solid`、`position_color` 等）、资源包自定义着色器的官方规范 |
| [实体几何层级革命与渲染器解耦重构](model-layers-and-entity-renderer-refactor.md) | `LayerDefinitions`、`ModelLayers` 与 `EntityModelSet` 声明式架构、从命令式构造到 `MeshDefinition`/`PartDefinition` 拓扑树、`EntityRendererProvider.Context` 依赖注入与统一烘焙机制、新生物模型（美西螈、山羊）与红线 12 遵循 |

---

## 一、格式号升版判定（`6 → 7`）

在 1.17 中，资源包格式判定正式由单一整数演变为带类型限定的复合逻辑：

| 源码文件（补丁行号） | 改动位置 | 核心变动与影响 |
| --- | --- | --- |
| `client/Minecraft.java` (`2502–2525`) | `createClientPackAdapter` 方法重构 | 创建 `Pack` 时显式传递 `PackType.CLIENT_RESOURCES` 参数，强类型限定仅用于客户端资源管理；对旧格式依然维持 `adaptV3` 与 `adaptV4` 管道兼容 |
| `client/resources/ClientPackSource.java` (`58205–58210`) | 资源包兼容性计算更新 | 替代旧的 `PackCompatibility.forFormat`，调用 `PackCompatibility.forMetadata(packMetadataSection, PackType.CLIENT_RESOURCES)` 强类型评估格式 7 兼容性 |
| `client/Minecraft.java` (`2534–2540`) | 新增 `getEntityModels()` 暴露接口 | 客户端向全局暴露 `EntityModelSet`，用于管理全新的声明式模型几何图层 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方更新日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有的破坏性改动 |
| --- | --- | --- |
| **草径重命名为土径（Dirt Path）** | 方块标识符与物品标识符由 `grass_path` 全面更新为 `dirt_path` | 旧资源包中的方块状态（`grass_path.json`）、模型与贴图（`grass_path_top.png` 等）在 1.17 不再被任何方块读取，导致土径显示为缺失紫黑格或默认原版材质 |
| **鱿鱼贴图整理与发光鱿鱼** | 鱿鱼贴图由根目录迁至 `textures/entity/squid/squid.png`，发光鱿鱼使用 `glow_squid.png` | 旧资源包中根目录的 `textures/entity/squid.png` 在正式版 1.17 原版中被完全忽略，鱿鱼退回原版默认贴图 |
| **溺尸手臂贴图镜像修复** | 重构 `DrownedModel.java`，将左手臂的 UV 坐标重绑定为正确的 `(32, 48)` | 修复了长达两年的官方 UV 镜像反转 Bug；导致专门针对旧版溺尸绘制的非对称手臂贴图在新版出现左右颠倒 |
| **图形引擎提升至 OpenGL 3.2** | 废弃固定渲染管线，引入 Core Shaders 体系，管理所有顶点与片段渲染 | 无法支持 OpenGL 3.2 Core Profile 的老旧显卡彻底无法运行游戏；资源包获得深度自定义核心着色器的能力 |
| **实体模型架构升级** | 废弃 `new ModelPart(this, ...)`，实体几何改用 `LayerDefinition` 集中注册与烘焙 | 彻底重写了所有实体模型的类层次结构，实体渲染器依赖 `EntityRendererProvider.Context` 注入 |

---

## 三、ViaResourcePack 项目迁移实现完整性评估

对照 AGENTS.md 规范与项目源码（`top.syshub.viarp.convert.classic.ClassicPackUpgrades` 的 `case 7` 以及 `renameDirtPath`）：

1. **土径全链路迁移（`renameDirtPath`）——完整实现**：
   - **方块状态迁移**：自动将 `blockstates/grass_path.json` 移动为 `dirt_path.json`；
   - **方块模型迁移**：自动将 `models/block/grass_path.json` 移动为 `dirt_path.json` 并递归改写其内部父模型与纹理键；
   - **贴图文件迁移**：自动重命名 `grass_path_top.png` 与 `grass_path_side.png` 为对应 `dirt_path_*`；
   - **本地化语言键迁移**：扫描 `lang/*.json`，自动将 `block.minecraft.grass_path` 键重命名为 `block.minecraft.dirt_path`。
2. **鱿鱼贴图路径双向兼容（`copyTexture`）——完整实现**：
   - 自动将 `textures/entity/squid.png` 拷贝至新路径 `textures/entity/squid/squid.png`；
   - 保留原路径及关联的 `.mcmeta`，确保新旧客户端均能无缝命中。
3. **溺尸手臂 UV 变化诊断警告——合规提示**：
   - 检测到旧包包含 `drowned.png` 或 `drowned_outer_layer.png` 时，触发格式诊断告警（`warnFormatFile`），提示作者新版手臂镜像 UV 已变更。
4. **洞穴更新新增内容与红线 12 遵循——完全合规**：
   - 美西螈、山羊、深板岩、铜块、粗金属、望远镜等属于 1.17 新增内容，旧资源包并未声明过此类资产；
   - 转换器严格遵循定义变更准则，交由原版默认资产兜底，不合成任何伪造资源。
