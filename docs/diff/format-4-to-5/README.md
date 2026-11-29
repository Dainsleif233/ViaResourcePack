# 资源包格式 4 → 5 源码变更总览（1.14.4 → 1.15）

> 依据源码补丁：[1.14.4@mojmap..1.15@mojmap.patch](../../../refer/diff/1.14.4@mojmap..1.15@mojmap.patch)（全补丁共 534 个改动文件，新增 19,791 行代码，删除 18,668 行代码；全部采用官方 Mojang 映射体系）。
>
> Minecraft 1.15「嗡嗡蜂群（Buzzy Bees）」主要聚焦于性能优化、错误修复以及底层渲染架构的全面重构。在此版本中，资源包格式版本从 4 正式跃升为 **5**。
> 官方源码补丁揭示了此次跨代更新的核心特征：
> 1. **格式升级与适配器分层**：客户端重构资源包仓库构造器，引入 `createClientPackAdapter`，若格式 `<= 3` 则层叠包裹 `LegacyResourcePackAdapter`，若格式 `<= 4` 则层叠包裹全新增的 **`PackAdapterV4`**；只有 `pack_format >= 5` 才原生直连加载；
> 2. **箱子纹理切分与像素重排**：彻底废弃沿用多年的双箱一体贴图（`*_double.png`），拆分为独立的左箱（`*_left.png`）与右箱（`*_right.png`）；单箱与双箱均进行了 UV 面像素重构，原版通过 `PackAdapterV4` 的像素切片与翻转算法对旧包进行动态修补；
> 3. **图集与材质体系革新（Sheets & Material）**：新建 `Sheets.java` 与 `Material.java`，将原本作为独立贴图绑定的床、箱子、告示牌、潜影贝、旗帜图案、盾牌图案全部整合进专用的纹理图集（Texture Atlas），大幅合并 Draw Call；
> 4. **实体纹理路径与破损层（Crackiness）**：铁傀儡纹理从 `textures/entity/iron_golem.png` 迁入子目录 `textures/entity/iron_golem/iron_golem.png`，并新增 3 级裂纹覆盖层（`iron_golem_crackiness_*`）；末影龙材质清理未使用的脏像素区域；潮涌核心眼睛贴图放大为 2x；
> 5. **Blaze3D 现代渲染管线革命**：全面废弃旧的 OpenGL 即时模式（Immediate Mode）矩阵操作，全面转向 **`PoseStack`**（矩阵变换栈）、**`RenderType`**（强类型渲染图层与渲染状态分片）以及 **`MultiBufferSource`** / **`VertexConsumer`** 顶点批处理管线；
> 6. **命令补全与调试渲染解耦**：将聊天与命令方块的 Brigadier 命令补全组件解耦为独立的 `CommandSuggestions.java`；新增蜂群与蜂巢调试渲染器（`BeeDebugRenderer`）。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [格式 4 适配器与实体纹理像素级重排](pack-adapter-and-entity-textures.md) | `createClientPackAdapter` 判定与多层包装架构、`PackAdapterV4` 源码全解、箱子贴图（单箱/双箱）像素切片与 UV 映射算法、铁傀儡路径重命名与裂纹图层、潮涌核心眼睛贴图放大与风环废弃、盾牌与旗帜图案 Alpha 通道合成算法、末影龙脏像素清理、附魔光效材质屏蔽 |
| [图集革新：Sheets 与 Material 架构体系](atlas-sheets-and-material-system.md) | `Sheets.java` 材质图集全景（床、箱子、潜影贝、告示牌、旗帜、盾牌）、`Material.java` 纹理标识与 Sprite 绑定原理、实体贴图从独立文件绑定转向图集缝合的底层动因、为什么旧版双箱在图集化后必须物理拆分 |
| [Blaze3D 现代渲染管线与模型渲染重构](blaze3d-render-pipeline.md) | OpenGL 即时模式的终结、`PoseStack` 矩阵栈体系、`RenderType` 与 `RenderStateShard` 状态抽象、`MultiBufferSource` 批量绘制流水线、`EntityRenderer` / `LivingEntityRenderer` / `ModelPart` 分层渲染签名升级、`CommandSuggestions` 独立组件与 UI 渲染适配 |

---

## 一、格式号升版判定（`4 → 5`）

在 1.15 中，客户端在初始化资源包仓库时，重写了资源包适配逻辑：

| 源码文件（补丁行号） | 改动位置 | 核心变动与影响 |
| --- | --- | --- |
| `client/Minecraft.java` (`630–642`) | `this.resourcePackRepository = new PackRepository<>(Minecraft::createClientPackAdapter);` | 替代 1.14 中单一的 `LegacyResourcePackAdapter` 判定，委托给多层工厂方法 |
| `client/Minecraft.java` (`1730–1755`) | `createClientPackAdapter` 方法实现 | 若 `i <= 3`，套用 `adaptV3`；若 `i <= 4`，套用 `adaptV4`（即 `PackAdapterV4`）；只有 `pack_format >= 5` 才完全直通原生 |
| `client/resources/PackAdapterV4.java` (`55274–55629`) | **全新增类**（350 行源码） | 专为格式 4 及更早资源包设计的运行时动态兼容层，拦截箱子、铁傀儡、潮涌核心、末影龙、旗帜与盾牌的纹理读取并实时进行内存像素重切 |
| `client/gui/screens/resourcepacks/lists/ResourcePackList.java` (`10810–10815`) | 资源包选择列表条目渲染 | 采用 `packMetadataSection.getPackFormat()` 配合当前版本格式 5 进行兼容性评估，不匹配时要求玩家二次确认 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方更新日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有的破坏性改动 |
| --- | --- | --- |
| **箱子材质与模型拆分** | 移除双箱材质，引入 `normal_left.png`、`normal_right.png` 等分半材质；所有箱子（普通、陷阱、圣诞、末影）UV 面像素排布均发生变化 | 单箱纹理不仅没有保持原样，其正面、背面、顶盖、底面像素均进行了翻转与平移重排；双箱若不拆分并重组像素，在 1.15+ 将完全错位呈花屏状态 |
| **铁傀儡裂纹与外观状态** | 引入 `IronGolemCrackinessLayer` 根据生命值渲染 3 种裂纹贴图 | 基础贴图路径从根目录 `textures/entity/iron_golem.png` 迁入二级目录 `textures/entity/iron_golem/iron_golem.png`，旧路径无法被 1.15 原生读取器加载 |
| **潮涌核心眼睛与风环调整** | 眼睛贴图（`open_eye.png`、`closed_eye.png`）分辨率由 `16x16`（或基准）强制要求为翻倍的 `2x` 画布；废除 `wind.png` 与 `wind_vertical.png` | 旧贴图若直接加载，在新的渲染模型上仅覆盖四分之一区域；`PackAdapterV4` 在运行时调用 `copyRect` 将旧眼睛贴图左上角复制到双倍尺寸画布 |
| **图集管理（Texture Sheets）** | `Sheets.java` 管理床、箱子、告示牌、潜影贝等实体图集，将纹理预缝合进 Atlas | 外部资源包若缺少必要 Sprite，将导致整张图集生成缺失标记或错位 |
| **Blaze3D 渲染系统重构** | 引入 `RenderType`、`PoseStack`、`MultiBufferSource`，废弃大量旧 OpenGL 直接调用 | 模型渲染接口全面改写，增加了矩阵栈与缓冲源参数，废弃了原有的无参或直接 OpenGL 上下文绑定 |
| **蜂群与蜜蜂新内容** | 增加蜜蜂实体与蜂巢/蜂箱方块全套材质与模型 | 遵循红线 12 规范：此类属于新版本新增内容，原版提供默认资产，不属于旧包定义变更范畴 |

---

## 三、ViaResourcePack 项目迁移实现完整性评估

对照 AGENTS.md 规范与项目源码（`top.syshub.viarp.convert.classic.ClassicPackUpgrades` 的 `case 5` 以及 `ClassicEntityTextures.java`）：

1. **铁傀儡路径重命名（`upgradeEntityTextures`）——完整实现**：
   - 自动将 `textures/entity/iron_golem.png` 迁移至 `textures/entity/iron_golem/iron_golem.png`；
   - 同步扫描并改写所有模型与材质引用。
2. **箱子像素重构与拆分（`ClassicEntityTextures.apply`）——高保真实现**：
   - `splitChest`：对 `normal_double.png`、`trapped_double.png`、`christmas_double.png` 依据 `LEFT` 与 `RIGHT` 矩阵进行像素级剪裁与翻转，精确输出符合 1.15 要求的 `*_left.png` 与 `*_right.png`；
   - `upgradeSingle`：对单箱（`normal.png`、`trapped.png`、`christmas.png`、`ender.png`）依据 `SINGLE` 矩阵重排面像素；
   - 算法与原版 `PackAdapterV4.fixLeftChest` / `fixRightChest` / `fixSingleChest` 完全一致。
3. **潮涌核心眼睛贴图放大——完整实现**：
   - `upgradeEye`：检测到旧版眼睛贴图后，自动创建 `2 * i x 2 * j` 的新画布并将原图像绘制至左上角，与 `PackAdapterV4.fixConduitEyeTexture` 行为严格一致。
4. **旗帜与盾牌图案处理——完整实现**：
   - `upgradePatterns`：根据原版算法处理图案图层的像素合成与 Alpha 转换。
5. **新增内容与红线 12 遵循——完全合规**：
   - 蜜蜂实体、蜂箱/蜂巢模型、铁傀儡破损裂纹等属于 1.15 新增资产，旧资源包中未包含这些资产，ViaResourcePack 严格遵循定义变更准则，交由原版默认资源兜底，不合成任何伪造纹理。
