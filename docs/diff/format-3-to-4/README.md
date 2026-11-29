# 资源包格式 3 → 4 源码变更总览（1.12.2 → 1.13）

> 依据源码补丁：[1.12.2@mcp..1.13@mcp.patch](../../../refer/diff/1.12.2@mcp..1.13@mcp.patch)（全补丁共 723 个改动文件，92,837 行代码变动；新增 175 个类，删除 122 个类；全部采用官方 MCP 映射体系）。
>
> Minecraft 1.13「水域更新（Update Aquatic）」伴随了游戏有史以来最彻底的底层代码重构——**「扁平化（The Flattening）」**。资源包格式从 3 正式跃升为 **4**（涵盖 1.13 – 1.14.4）。
> 完整源码补丁揭示了此次跨代更新对客户端资源系统的颠覆性改变：
> 1. **格式升级与兼容适配器重构**：客户端彻底删除旧的 `LegacyV2Adapter`，引入庞达千行的 `LegacyResourcePackWrapper`（内置 `NEW_TO_LEGACY_MAP` 字典），对 `pack_format < 4` 的旧包进行运行时纹理路径降级；引入 `PackCompatibility` 枚举强校验；
> 2. **纹理与模型扁平化**：彻底废除数字 ID 与元数据（Metadata / Data Values），每个方块和物品获得独立命名空间 ID；纹理目录强制单数化（`textures/blocks/` → `textures/block/`，`textures/items/` → `textures/item/`）；`ModelBakery` 废除数百行旧物品映射逻辑，实行 1:1 直接绑定；
> 3. **语言系统格式革命**：彻底废除使用多年的 `.lang`（`key=value` 属性表），全面转向标准 JSON 格式（`lang/%s.json`），`Locale.java` 转向 GSON 解析；原版运行时不兼容旧 `.lang` 文件；
> 4. **配方与数据包剥离**：配方系统（Recipes）由资源包（`assets/`）彻底剥离并移入数据包（`data/`），客户端通过网络数据包动态同步（`RecipeBookClient`）；
> 5. **模型渲染与随机种子传播**：`IBakedModel.getQuads` 接口参数升级，增加 `Random random` 传递方块空间随机种子；解耦 `IUnbakedModel`；
> 6. **命令、流体与音效系统升级**：全面集成 Mojang Brigadier 命令调度与智能补全（`GuiChat`）；流体系统引入 `BlockFluidRenderer` 与生物群系水色；音效事件大量重命名。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [扁平化重构、格式号升级与数据包配方剥离](flattening-and-pack-format.md) | `Minecraft.java` 格式判定与 `PackCompatibility` 枚举、千行 `LegacyResourcePackWrapper` 机制与局限性、纹理目录单数化（`block/` 与 `item/`）、数字附加值全面废除、语言文件彻底转向 JSON（`.lang` → `.json`）、配方系统彻底剥离至数据包（Data Pack）及客户端动态加载架构 |
| [模型烘焙重写、随机数管线与方块状态解析](model-rendering-and-random-seed.md) | `IBakedModel.getQuads(..., Random random)` 接口重构、`ModelBakery` 架构完全重写（1:1 独立模型与状态映射、移除数百行遗留物品变体表）、内置纹理单数化、方块状态 `parseVariantKey` 强类型校验、`IUnbakedModel` 抽象解耦 |
| [UI 交互、Brigadier 命令补全、流体渲染与音效重构](ui-commands-and-sound-refactor.md) | Brigadier 命令系统客户端深度适配（`GuiChat` 浮动补全）、`BlockFluidRenderer` 与生物群系水色、音效事件扁平化与 `SoundHandler` / `SoundManager` 防护、粒子工厂体系（鹦鹉螺/海豚粒子）、鹦鹉模型 `ON_SHOULDER` 状态防穿模 |

---

## 一、格式号升版判定（`3 → 4`）

在 1.13 中，客户端在资源包管理器的核心构造流程中明确将格式兼容阈值划定在 **`4`**：

| 源码文件（补丁行号） | 改动位置 | 核心变动与影响 |
| --- | --- | --- |
| `client/Minecraft.java` (`2837–2846`) | `this.resourcePackRepository = new ResourcePackList<>(...)` | 若 `packMetadataSection.getPackFormat() < 4`，使用 `LegacyResourcePackWrapper` 包装旧包并注入 `NEW_TO_LEGACY_MAP` 降级字典；只有 `pack_format >= 4` 才原生加载 |
| `client/resources/DownloadingPackFinder.java` (`85336–85346`) | 远端服务器资源包下载与包装 | 使用 `PackCompatibility.func_198969_a(format)` 计算兼容性，格式 `< 4` 判定为 `TOO_OLD`，`> 4` 为 `TOO_NEW`，`== 4` 为 `COMPATIBLE` |
| `client/resources/ResourcePackListEntryFound.java` (`87604–87608`) | 资源包选择列表渲染 | 若 `!packCompatibility.func_198968_a()`（非兼容格式 4），绘制红色背景警告并要求二次点击确认 |
| `client/resources/LegacyResourcePackWrapper.java` (`85882–86881`) | **全新增类**（近千行代码） | 针对格式 1、2、3 旧包提供上千条 1.13 新路径到 1.12.2 旧路径的运行时动态映射，彻底替代了旧的 `LegacyV2Adapter` |
| `client/resources/LegacyV2Adapter.java` (`86882–86953`) | **已彻底删除** | 1.11 引入的仅修饰大写语言文件的简单包装类被官方完全废除 |

---

## 二、官方更新日志与源码补丁逐项核对

| 官方更新日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有的破坏性改动 |
| --- | --- | --- |
| **扁平化（The Flattening）** | 彻底废除数字 Block ID、Item ID 与元数据（Damage / Metadata）；方块与物品拆分成数以百计的独立标识符；纹理目录变更为单数 `textures/block/` 与 `textures/item/` | 即使新旧材质内容完全一致，旧格式资源包中的文件名和引用路径如果不做批量重命名，在 1.13 依然无法被任何模型找到，直接显示为紫黑丢失纹理 |
| **语言文件改用 JSON 格式** | `Locale.java` 彻底移除基于 `=` 分隔的旧读取器，重构为 `GSON.fromJson` 解析 `lang/%s.json` | 官方的 `LegacyResourcePackWrapper` **未包含任何语言文件映射**！所有旧格式资源包中的 `.lang` 文件在 1.13 原版中被直接完全无视，无法生效 |
| **配方系统支持数据包** | 配方从 `assets/minecraft/recipes/` 彻底移除，改为在服务端/单人数据包 `data/minecraft/recipes/` 存放 JSON；客户端通过 `RecipeBookClient` 动态接收网络同步 | 资源包中存放配方文件的做法彻底终结，资源包仅负责视觉与听觉呈现 |
| **模型烘焙与渲染优化** | `IBakedModel.getQuads` 接口加入 `Random random` 空间随机种子参数；解耦 `IUnbakedModel` 接口与 `ModelBakery` | 破坏性改写了所有自定义烘焙模型的方法签名，支持基于方块世界位置的自然随机旋转变化 |
| **水域更新视觉效果** | `BlockFluidRenderer` 根据生物群系（`BiomeColorHelper`）动态计算水体颜色，纹理图集使用 `block/water_flow`、`water_still` 等 | 水体材质从单一着色变为受群系水色图强控制 |

---

## 三、ViaResourcePack 项目迁移实现完整性评估

对照 AGENTS.md 规范与项目源码（`top.syshub.viarp.convert.classic.ClassicPackUpgrades` 中的 `case 4`）：

1. **扁平化重写（`ClassicFlattenUpgrade.apply`）——完整实现**：
   - **方块状态迁移**：通过 `ClassicBlockStates.apply` 将旧版布尔变体与组合状态精确重构为 1.13 的单一状态文件；
   - **纹理目录与文件名迁移**：扫描 `textures/blocks/` 与 `textures/items/`，依据 `format-4-textures.tsv` 规则表以及 `FLAT_TEXTURE_EXCEPTIONS` 确定性移动到 `textures/block/` 与 `textures/item/`；
   - **模型 JSON 内部引用更新**：递归改写模型文件内部的 `parent` 与 `textures` 字段，确保引用路径与单数化新目录一致。
2. **语言文件从 `.lang` 到 `.json` 语法转换——超越原版**：
   - 原版 1.13 的 `LegacyResourcePackWrapper` 彻底抛弃了旧包的 `.lang` 语言文件；
   - ViaResourcePack 的 `ClassicFlattenUpgrade` 加载 `format-4-language.tsv`，解析旧版键值对并自动转录为合法的 `lang/*.json` 格式，同时将数千条重命名的翻译键自动迁移为 1.13 标准键名，实现了旧包本地化文字的完整保留。
3. **音效事件迁移（`ClassicSoundUpgrades.migrateEvents(workspace, 4)`）——完整实现**：
   - 对 `sounds.json` 内的事件键名执行版本 4 的扁平化重命名（如音效域规范化）。
4. **配方与数据包剥离——符合红线 12 规范**：
   - 客户端资源包中遗留的旧配方文件不属于 1.13+ 客户端资源体系，由原版数据包机制自然接管，转换器不作干预。
