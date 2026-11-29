# 资源包格式 3 → 4 源码变更总览（17w47b → 17w48a）

> 依据源码补丁：[17w47b@feather..17w48a@feather.patch](../../../refer/diff/17w47b@feather..17w48a@feather.patch)（全补丁共 50 个改动文件，1,651 行代码变动；+370 / -225 行；全部位于客户端与通用核心模块）。
>
> 官方更新日志在快照 `17w48a` 中明记核心修正：「修正了 pack_format 为 3 而非 4 的问题（Fixed pack_format being 3 instead of 4）」，标志着历经「扁平化（The Flattening）」巨震后的 Minecraft 资源包格式正式跨入代号为 **4** 的全新纪元（涵盖 1.13 – 1.14.4）。

---

## 分卷导航

| 分卷 | 涵盖主题 |
| --- | --- |
| [扁平化重构、格式号升级与数据包配方剥离](flattening-and-pack-format.md) | `ClientPackSource` 格式号升版实证（`3 → 4`）、快照 `17w47a/b` 漏改格式号始末、纹理目录单数化（`blocks/ → block/`、`items/ → item/`）、ID 数字化废除、语言文件彻底转向 JSON（`.lang → .json`）、配方系统（Recipes）由资源包彻底剥离入数据包（Data Pack）及客户端动态加载架构（`ClientRecipeBook` / `RecipeCollection`） |
| [模型渲染管线与随机种子传播机制](model-rendering-and-random-seed.md) | `BakedModel.getQuads` 接口重大升级（增加 64 位位置随机种子 `long randomSeed`）、`BlockModelRenderer` 位置哈希计算（`MathHelper.hashCode(blockPos)`）与变体随机旋转、`ItemRenderer` 固定种子（`42L`）、`BasicBakedModel` / `MiningQuad` 破坏开采遮罩重构、模型加载与图集解析异常日志参数化（slf4j 风格 `{}`） |
| [UI、Brigadier 命令补全与系统健壮性重构](ui-commands-and-sound-refactor.md) | Brigadier 命令系统客户端深度适配、`ClientSuggestionProvider` 坐标提示（`~ ~ ~`、命中方块坐标、浮点坐标）、`ChatScreen` 异步补全协议包交互、创造模式搜索树清空（`searchTree.clear()`）、铁砧界面输入解耦、`WorldSelectionEntry` 版本不兼容警告与 `DataVersion: 1453`、鹦鹉模型 `ON_SHOULDER` 肩部状态、`SoundEngine` 未捕获异常处理与空指针防护 |

---

## 一、格式号升版判定（`3 → 4`）

客户端在网络资源包下载请求头中将声明的兼容资源包格式从 `3` 正式推进至 `4`：

| 源码文件（补丁行号） | 改动位置 | 核心变动与影响 |
| --- | --- | --- |
| `client/resource/pack/repository/ClientPackSource.java` (`1247–1256`) | `getUserAgentProperties()` 请求头封装 | `X-Minecraft-Version`: `"17w47b"` → `"17w48a"`<br>`X-Minecraft-Pack-Format`: `String.valueOf(3)` → `String.valueOf(4)`<br>`User-Agent`: `"Minecraft Java/17w47b"` → `"Minecraft Java/17w48a"` |

### 历史曲折：为什么说 `17w48a` 是格式 4 的真正定标点？
1. **`17w47a`（2017-11-22）**：Mojang 首次发布了「扁平化（The Flattening）」重构测试版，方块 ID、物品 ID、方块状态与纹理目录被彻底颠覆，所有旧资源包几乎瞬间破损。然而 Mojang 在这一里程碑快照中**遗漏了修改资源包版本号**，仍沿用 `pack_format = 3`；
2. **`17w48a`（2017-11-28）**：官方发布更新公告明确指出上一个快照漏改版本号，并在客户端底层（`ClientPackSource.java`）与资源规范中正式将 `pack_format` 提升为 **`4`**，使得客户端能正确识别不兼容的旧格式资源包并提示警告；
3. 本补丁记录了从 `17w47b` 到 `17w48a` 这次修复，是见证资源包格式号从 3 到 4 跃迁的权威第一手源码。

---

## 二、官方更新日志与源码补丁逐项核对

| 官方日志提及项 | 源码实际对应的主要改动 | 易遗漏但源码实有的重要架构改动 |
| --- | --- | --- |
| **Fixed pack_format being 3 instead of 4** | `ClientPackSource.java` 将上报服务端的资源包格式改为 `4` | 确立了 1.13 扁平化架构对应的专属资源包版本标识，旧包强制标红提示过期 |
| **数据包与配方系统进一步完善** | `ClientRecipeBook` 不再静态初始化，改为持有 `CraftingManager` 动态实例并在连接服务端时 `reload()`；`RecipeCollection` 由 `BitSet` 索引改为面向对象的 `Set<Recipe>` | 配方（Recipes）从资源包（`assets/minecraft/recipes/`）彻底剥离，全面移入数据包（`data/minecraft/recipes/`）；客户端通过网络包动态下发配方，不再依赖客户端本地硬编码资产 |
| **模型渲染与光照增强** | `BakedModel.getQuads` 增加 `long randomSeed` 参数；`BlockModelRenderer` 计算方块空间哈希 `MathHelper.hashCode(blockPos)` 并作为种子传递给模型 | 改变了全部模型 Quad 拾取签名，支持基于方块世界坐标的高级变体旋转与随机平铺，物品渲染固定传递 `42L` |
| **命令系统集成与 Tab 自动补全** | `ClientSuggestionProvider` 新增坐标自动补全逻辑，支持根据准星射向目标补全绝对坐标与浮点坐标；`ChatScreen` 重构 Tab 补全协议交互 | 与 1.13 新引入的 Brigadier 命令树深度绑定，客户端建议提供器全面承接服务端的命令节点 |
| **（日志未提及的 UI 与健壮性修复）** | `CreativeInventoryScreen` 切换标签时清空搜索树缓存；`ParrotModel` 新增 `ON_SHOULDER` 姿态枚举；`SoundEngine` 挂载线程未捕获异常处理器并增加空指针防御 | 修复创造模式搜索树索引泄漏与切换污染；修复肩膀鹦鹉翅膀折叠与下肢错位；世界版本 `DataVersion` 升至 `1453` 并增加不兼容警告图标 |

---

## 三、快照 `17w48a` 与 1.13 正式版 / ViaResourcePack `case 4` 的工程对照

ViaResourcePack 面向 1.13 – 1.14.4（格式 4）的核心迁移逻辑位于 [ClassicFlattenUpgrade.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicFlattenUpgrade.java)、[ClassicBlockStates.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicBlockStates.java) 与 [ClassicModelOverrides.java](../../../src/main/java/top/syshub/viarp/convert/classic/ClassicModelOverrides.java) 中。比对源码实证与模组实现如下：

| 变更维度 | `17w48a` 源码实证行为 | ViaResourcePack `case 4` 处理方案 | 依据与设计考量 |
| --- | --- | --- | --- |
| **纹理路径单数化与命名重映射** | 原版规范全面转向 `textures/block/` 与 `textures/item/`；旧 `blocks/` 与 `items/` 废弃 | 读取 [format-4-textures.tsv](../../../src/main/resources/viarp/migrations/classic/format-4-textures.tsv)（508 条已验证一对一映射）执行单数化移动；未核对映射原样保留并报警 | 严格避免同名混淆，对多旧源合并（如草方块各面、红色染料与玫瑰红）设立 `FLAT_TEXTURE_EXCEPTIONS` 白名单精准分流 |
| **语言文件格式彻底革命（`.lang → .json`）** | 客户端不再加载旧属性语法 `.lang` 文件，全面要求 JSON 格式字典 | 调用 `convertLanguages` 解析旧 `.lang`，按 [format-4-language.tsv](../../../src/main/resources/viarp/migrations/classic/format-4-language.tsv)（1,575 条键名映射）改写并写出为规范的 `.json` 文件 | 模组在 `case 3` 中先确保了文件名小写化（`zh_cn.lang`），在 `case 4` 才能顺利完成 JSON 化并删除旧 `.lang`，实现版本链连续闭环 |
| **配方系统（Recipes）剥离** | 配方完全移出客户端资源包体系，转由服务端数据包下发，客户端仅保留网络同步与展示容器 | 扫描检测到 `assets/minecraft/recipes/` 时保留原文件，并记录 `warnFormat(4, file, "配方已迁入世界数据包；保留原文件，不转换为数据包")` | 严格遵循红线 12 与红线 3：模组仅负责客户端资源包适配，绝不越权生成世界存档数据包 |
| **方块状态与模型覆盖（Flattening）** | 方块 ID 彻底脱离数字与 metadata，多状态方块拆分为独立方块 | 调用 `ClassicBlockStates.apply` 处理羊毛、木板、高草、床、门等经典方块；调用 `ClassicModelOverrides.apply` 补全未提供状态的旧模型 | 针对 `log.json` / `log2.json` 等一对多复杂状态保留原文件并警告，杜绝破坏用户自定义模型意图 |
