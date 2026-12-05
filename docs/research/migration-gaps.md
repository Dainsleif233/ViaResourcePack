# 内置迁移的缺口清单：B 类排除项与 C 类静默失效

本文是工作清单，不是实现承诺。口径与 [资源包格式变更史](resource-pack-versions/README.md) 一致：资源包格式已到 **104.0**（26.4-pre-1），
但模组的支持上限是 **97.1**（`PackFormatHistory.LAST_CLIENT_TARGET`），可达节点共 104 个；98.0–104.0 这 9 个节点已登记却不可达，单列一节说明。
节点是否已有分支以 `ClassicPackUpgrades` / `IntermediatePackUpgrades` / `ModernPackUpgrades` 的实际 `case` 与条件为准。

- **B 类**：已确认「不能靠机械改名搬过去」的类别——着色器 ABI、硬编码渲染器、字体内核、渲染通道归属。旧包能加载，但覆盖不再生效或语义已变。
- **C 类**：能加载、不报错，但旧素材被新路径/新名字彻底取代的缺口。这类是最该补的，因为用户看不到任何错误提示。

现状标记：`缺` 无任何规则；`部分` 有诊断但无迁移；`可做` 前置条件已核清、可安全实现；`不可做` 需要重画或重写素材，不应自动处理。

---

## B 类：着色器与后处理管线

旧包里的 `shaders/core/**`、`shaders/post/**` 不会因为格式号升高而失效——它们只在被原版同名入口引用时才生效。所以这里的缺口不是「加载失败」，而是「作者的着色器覆盖了已改名/已移除的程序，于是静默不生效」。

处置口径是「无法消费即删」：目标版本已经没有对应管线入口、或残留会让资源包加载失败的旧文件，一律从工作副本删除并逐条警告，由原版程序接管；仍有原版消费者、只是语义需要重写的（如 `light.glsl` 的光照方向约定、写 `IViewRotMat` 的自定义 `.vsh`）保留并提示作者人工处理。93.0 的接口 ABI（`#moj_import` 与缺 `location`）是唯一会硬失败的一类，历史曾由 `LegacyItemShaderUpgrade` 实验处理（已归档至 [archive-legacy-item-shader-upgrade.md](archive-legacy-item-shader-upgrade.md)），现在按「无法编译即删」处理。

| 格式号 | 首发版本 | 变更 | 现状 |
| --- | --- | --- | --- |
| 29 | 24w11a | 后处理程序 `blur` 改名 `box_blur`；新增 `use_linear_filter`；移除 20 套 `EFFECTS` 后处理 | 已实现死文件清理（[`PostEffect29Upgrades`](../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffect29Upgrades.java) 删除引用已删原版程序的失效激活 `post/*.json`，并删除退役 `EFFECTS` 与无人引用的退役 `program/*` 及其阶段文件，逐条警告；自洽的自定义程序保留） |
| 34 | 24w21a | `core/*.json` 的 `blend` 区块不再解析（混合改由 RenderType 决定）；移除 `position_color_tex`、`rendertype_armor_glint`、`rendertype_glint_direct` 三个核心程序；`blit_screen` 顶点契约改为 0..1 归一化坐标 | **已实现**（[`Shader34Upgrades`](../../src/main/java/top/syshub/viarp/convert/intermediate/Shader34Upgrades.java)：三个退役程序与 `blit_screen` 的 `.json`/`.vsh`/`.fsh` 逐个删除并点名后继与新契约；`blend` 是「失效的字段」不是「失效的文件」，按 24w20a `parseBlendNode` 语义还原生效组合后**只对非默认值告警、文件保留**；`shaders/program/` 的 `blend` 仍活，不扫不改） |
| 35 | 24w33a | 后处理配置整份换 schema（`targets` 数组→对象、pass 的 `intarget`/`outtarget`/`auxtargets`→`inputs`/`output`）；program 的 `DiffuseSampler`→`InSampler`；`ChunkOffset`→`ModelOffset`；`rendertype_clouds` 三件套重写；新增 `lightmap` 核心着色器；bundle 五件套与 `enchanted_item_glint.png.mcmeta` 失去消费者 | **已实现**（`case 35` → [Shader35Upgrades](../../src/main/java/top/syshub/viarp/convert/intermediate/Shader35Upgrades.java) + `removeRetiredBundleAndGlint35`：post 链删除、program sampler 改名、`ChunkOffset`→`ModelOffset`、云程序删除、bundle/光效死文件删除。判定见 [format-34-to-35](../diff/format-34-to-35/README.md#4-迁移实现对比与结论)） |
| 36 | 24w34a | `EffectInstance`/`ShaderInstance` 整体删除；`shaders/program/*` 搬到 `shaders/post/*`、后处理链搬到 `post_effect/*.json`；`core/*.json` 的 `vertex`/`fragment` 由裸名改为资源位置；56 个 core 阶段文件删除、27 个 stem 合并进 `core/{terrain,entity,glint,gui}` 四个通用程序（差异改用 `defines`） | **已实现**（`case 36` → [Shader36Upgrades](../../src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java) 六步：core 程序 id 命名空间化 + 25 套合并补 `defines`、六条链搬 `post_effect/` 并改写 `program`、`shaders/program/**` 搬 `shaders/post/`、stage 配置 id 前缀化并剥 `attributes`/`blend`、两个退役 core 定义删除、按引用闭包删死阶段文件）。详见 [format-35-to-36](../diff/format-35-to-36/README.md) |
| 52 | 25w07a | `ShaderManager.prepare` 的 `listResources("shaders", isProgram \|\| isShader)` 收窄为 `::isShader`，`isProgram`/`loadProgram`/`PROGRAM_ID_CONVERTER` 整段删除 ⇒ `shaders/core` 57 个与 `shaders/post` 9 个 `.json` 失去消费者；`post_effect` 的 pass 由 `program` 拆成 `vertex_shader`+`fragment_shader`、`uniform` 新增必填 `type`、`values` 降为可选 | **部分实现**（`case 52` → [PostEffectUpgrades](../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffectUpgrades.java) 只对 `invert`/`entity_outline`/`creeper` 三条核对过 pass 图的链改写；`blur`/`spider`/`transparency` 抛 `UnsupportedEffect` 后 warn 并保留原文件，未按「无法消费即删」删除）。缺口：57+9 个已无消费者的 core/post JSON 未清理。 |
| 57 | 25w16a | `post_effect` 的 `uniforms` 由 per-pass 数组改为「UBO 块名 → 条目数组」且 `values`→`value`；`include/{fog,light,projection}.glsl` 改为 `layout(std140) uniform` 块，core 阶段文件不再自声明 `ModelViewMat`/`ProjMat`/`ColorModulator`；`minecraft_sample_lightmap` 从 `light.glsl` 移入 `terrain.vsh` | **部分实现**（`case 57` → `PostEffectUpgrades`：6 个原版 `post_effect` 都能迁移，uniform 按 UBO 块重组、`values`→`value`，支持双块 pass、多输入、外部 target 与 `use_depth_buffer`，缺省成员补 0 并告警；单测 `IntermediateFormat57UpgradeTest`）。缺口：旧包覆写 `shaders/core/*` 的 67 个文件里，33 个（既 `#moj_import` 又自声明同名块成员）与 `light.glsl` 相关路径会编译失败、整类 RenderType 不渲染，另有 30 个静默失效 —— 当前完全无处置。 |
| 60 | 25w19a | `include/fog.glsl` 全量重写：`linear_fog`/`linear_fog_fade`/`fog_distance` 三个 API 消失，`Fog` 块删 `FogShape` 改四个 `Fog*Start/End`，新增 `apply_fog`/`total_fog_value`/`linear_fog_value`/`fog_spherical_distance`/`fog_cylindrical_distance` | 部分（[format-59-to-60](../diff/format-59-to-60/README.md)：全景图正方形化〔静态边车不再拦截，animation 保留〕、状态效果图集并入 `gui.json`〔保留原版源、去重、删旧图集〕、`block.dried_ghast.hit` 移除与无引用 OGG 清理已实现，单测 `IntermediateFormat60UpgradeTest`；`Shader60Upgrades` 只删除无人引用的旧契约 `include/fog.glsl` 并对引用旧 fog API 的源码告警，精确 API 重写仍需双端 JAR 证据） |
| 61 | 25w20a | `core/entity.vsh` 的 lightmap 采样加 `#ifndef EMISSIVE`；`core/rendertype_clouds.vsh` 由 4 顶点/面 + `gl_InstanceID` 改为 6 顶点/面 + `gl_VertexID`；`rendertype_crumbling` 与 `rendertype_translucent_moving_block` 补雾 | 已实现（`case 61` → `Shader61Upgrades`，单测 `IntermediateFormat61UpgradeTest`） | 三者都是作者覆写会静默失效的着色器契约：entity 在 EMISSIVE 管线采样未绑定的 Sampler2；clouds 顶点索引整体错位（`CloudRenderer` 已改非索引 `draw(0, 6 * quadCount)`）；两套雾阶段少了 `apply_fog`（依赖 60 的 fog.glsl 重写）。新增 GUI 精灵与 `music_disc_tears` 属红线 12 不补齐；pale_oak 船贴图只是同画布美术微调。详见 [format-60-to-61](../diff/format-60-to-61/README.md) |
| 68.0 | 25w36a | 移除 `position_color_lightmap`、`position_color_tex_lightmap` 两套；`terrain.vsh` 的 lightmap UV 计算改动 | 已实现（[format-67.0-to-68.0](../diff/format-67.0-to-68.0/README.md)：25w35a/25w36a/25w36b JAR 已复核，`assets/` 只删了这 4 个阶段、只改了 `terrain.vsh`（`uv / 256.0` → `(uv / 256.0) + 0.5 / 16.0` 半纹素偏移），25w36a→25w36b 资产零变化，4 个阶段在 25w35a 已无程序入口。`case 68.0` → `Shader68Upgrades`：删除 4 个阶段并精确改写 `terrain.vsh`，异形写法只告警；单测 `ModernFormat68UpgradeTest`） |
| 76.0 | 26.1-snapshot-1 | `lightmap.fsh` 大改：`AmbientLightFactor` 并入 `AmbientColor`，`DarkenWorldFactor`→`BossOverlayWorldDarkeningFactor` | 缺 |
| 80.0 | 26.1-snapshot-6 | `rendertype_item_entity_translucent_cull`→`core/entity`；`rendertype_entity_alpha`/`rendertype_entity_decal` 改为 `DISSOLVE` 宏；物品渲染拆出 `core/item` | 缺 |
| 90.0 | 26.3-snapshot-2 | `rendertype_clouds`→`clouds`、`rendertype_world_border`→`world_border`；引入 `OIT`、`B3D_IS_ZERO_TO_ONE` 等定义 | 缺（97.1 的 `OIT_*` 变体曾由 `LegacyItemShaderUpgrade` 覆盖（已下线归档）） |
| 92.0 | 26.3-snapshot-4 | 新增 `oit_depth_bounds_cull.fsh`、`OIT_ALWAYS_WRITE_DEPTH` | 缺 |

核实方式：26.2 与 26.3 客户端 jar 中 `assets/minecraft/shaders/core/` 与 `shaders/post/` 的条目集合直接对比可确认改名与移除，例如 26.3 已无 `rendertype_clouds.vsh`、`rendertype_world_border.vsh`，只剩 `clouds.*` 与 `world_border.*`。
**为什么不自动改名**：程序名只是入口，顶点格式、uniform 块（`DynamicTransforms`/`ChunkSection`/`Fog`/`LightmapInfo` 的字段集）与管线绑定同时变了；改名后仍会链接失败或读到全零 uniform。改不了名的旧文件不留：目标版本已无该入口，留着只是影子覆写，`85`/`93`/`96` 三个节点已按此删除并警告。

### B 类：物品模型映射

| 格式号 | 首发版本 | 变更 | 现状 |
| --- | --- | --- | --- |
| 44 | 24w45a | 物品模型入口由 `models/item/<id>.json` 的隐式消费改为 `items/<id>.json` 显式定义（1385 个）；`overrides` 整套删除并由 `condition`/`select`/`range_dispatch` 取代 | 已实现（`ItemEntrypointUpgrade` 重建入口 + `bow`/`fishing_rod` 谓词 + `custom_model_data` 转写 + `moveEquipmentDefinitions` + `renameDarkerTrimModels` + `broken_elytra` 改名 + `stripBuiltinEntityParents`）。边界：116 条作者模型失去消费者（新入口不再自引用）只告警；4 个 bee 辅助模型无等价目标只告警；非 `custom_model_data` 谓词无法自动转写，告警会列出谓词名。详见 [format-43-to-44/README.md](../diff/format-43-to-44/README.md) |
| 45 | 24w46a | 元数据 section 改为 Codec（`animation` 的 `width`/`height` 不再接受 `-1`，`villager.hat` 与非法帧元素从静默回退改为报错；普通贴图的坏 `.mcmeta` 从一条 warn 变成整次资源重载失败）；移除 `condition` 的 `xmas`、`shift_down`；`special/head` 新增 `texture`；新增 `standing_sign`/`hanging_sign` 渲染器 | 已实现（`case 45` → `Metadata45Upgrades` 修 `animation`/`villager`：`-1` 与非正整数字段删字段、非法帧元素删元素、未知 `hat` 改写 `none`；`ItemModel45Upgrades` 把 `xmas` 改写为 `select`+`local_time`、`shift_down` 近似为 `keybind_down`(`key.sneak`) 并告警）。两者都扫描全部命名空间（section 与属性 id 是全局解析）。其余属「增」，红线 12 不补齐。详见 [format-44-to-45/README.md](../diff/format-44-to-45/README.md) |
| 46 | 1.21.4-pre1 | `select` 的 `holder_type` 改名 `context_entity_type`；`range_dispatch` 的 `time.natural_only` 移除、`source` 变为必填 | **已实现**（`case 46` → `ItemModel46Upgrades`：`holder_type` 改名 `context_entity_type`；`time` 的 `natural_only=false` 补 `source: daytime`，缺省/`true` 包一层 `select/context_dimension`（overworld → `daytime`，fallback → `random`）；`local_time` 的 `pattern` 用 `SimpleDateFormat` 试格式化，失败只告警）详见 [format-45-to-46/README.md](../diff/format-45-to-46/README.md) |
| 63 | 1.21.6-pre1 | `rendertype_clouds.vsh` 回退为每面 4 顶点 + 索引绘制（61 的 6 顶点展开作废）；`special` 新增 `player_head` 类型，`head` 不再从 `profile` 读玩家皮肤 | 已实现（`case 63` → `Shader63Upgrades` 精确逆变换 61 的展开、`ItemModel63Upgrades` 把无附加字段的 `head`+`kind:player` 改写为 `player_head`；单测 `IntermediateFormat63UpgradeTest`）。带 texture/animation 的玩家头只告警保留。详见 [format-62-to-63](../diff/format-62-to-63/README.md) |

### B 类：字体

| 格式号 | 首发版本 | 变更 | 现状 |
| --- | --- | --- | --- |
| 26 | 24w06a | 字形提供器新增可选 `filter` | 无需迁移（纯新增，旧包不受影响） |
| 32 | 1.20.5-pre4 | TTF 的 `shift` 校验边界从 `[-100, 100]` 放宽到 `[-512, 512]` | **无需迁移**（单调放宽：格式 31 的合法集合是 32 的真子集，31 能加载的 `font/*.json` 在 32 仍合法；31 就不合法的包不属于「旧版合法需适配」。`26.4` 的 `TrueTypeGlyphProviderDefinition.java:100` 仍是 `Codec.floatRange(-512F, 512F)`，消费在 `com/mojang/blaze3d/font/TrueTypeGlyphProvider.java:59-64` 的 `transformX = shiftX * oversample` + `FT_Set_Transform`。**不可钳制**：旧包在 31 只是整份定义被 `FontManager.loadResourceStack` 跳过、回退原版，钳制会把作者字形位置永久改坏且不可逆。详见 [format-31-to-32](../diff/format-31-to-32/truetype-shift-range.md)） |
| 59 | 25w18a | Unifont 16.0.03、新增 `include/unifont_pua`、`unihex.size_overrides` 可选 | 无需迁移（纯新增） |

### B 类：渲染行为（不可迁移）

| 格式号 | 首发版本 | 变更 | 现状 |
| --- | --- | --- | --- |
| 78.0 | 26.1-snapshot-3 | 绊线纹理改用 alpha cutout 渲染 | 不可做（同一个 PNG 的渲染通道由引擎决定，旧包的半透明像素会被硬切） |
| 81.0 | 26.1-snapshot-7 | `textures` 映射的非字符串条目被拒绝；对象形式新增 `force_translucent` | 部分可做（对象形式是新增，不需要改；只有把 sprite 写成非字符串的旧包会被拒） |

---

## C 类：静默失效（旧素材被新路径取代）

| 格式号 | 首发版本 | 缺口 | 现状 | 说明 |
| --- | --- | --- | --- | --- |
| 18.0 | 1.20.2-pre2 | 选项界面语言键重构 `options.accessibility.title`、`options.chat.title`、`options.language` | **已实现** | 源码对比 17→18 发现，选项主屏/欢迎界面的无障碍与聊天改用基础名，语言选择屏幕规范为 `.title`。已在 `IntermediatePackUpgrades.case 18` 实现无用旧键清理与新键重构；详见 [format-17-to-18-diff.md](format-17-to-18-diff.md) |
| 20.0 | 23w43a | 通用音乐文件名 `calm1..3`、`hal1..3`、`nuance1..2` 等改为曲名 | 缺 | 26.3 的 `sounds.json`（asset 对象 `e045ac22…`）`music.game` 只列曲名；旧包覆盖 `sounds.json` 后仍指向已不存在的 `music/game/calm1.ogg`，结果是无声 |
| 30 | 24w12a | 地图装饰图标由 `textures/map/map_icons.png` 单张大图拆为 `textures/map/decorations/<name>.png` 34 张独立精灵，本 patch 唯一资源包语义变化 | **已实现** | `IntermediatePackUpgrades.case 30` → `splitMapIcons` 按 16 列 8×8 切出 34 张精灵，坐标表与 Mojang Slicer 1.20.5 逐条一致、经 1.20.3→1.20.5 JAR 逐像素验证 34/34 完全一致；切图后旧大图删除，作者自加的主图边车随失去挂载对象一并删除（各自留痕），细节见下方诊断表 30 行 |
| 33 | 24w18a | 不祥试炼刷怪笼的激活/环境音效事件改名，`bad_omen_121` 精灵并入 `bad_omen` | **已实现** | 已用 asset index 全量差分复原（`id 16` → `id 17`，objects `3887` → `3913`）：事件键 `block.trial_spawner.ambient_charged` → `block.trial_spawner.ambient_ominous`、`block.trial_spawner.charge_activate` → `block.trial_spawner.ominous_activate`；配套 OGG 为 7 对**逐字节相同**的纯改名（`ambient_charged1..5`→`ambient_ominous1..5`、`charge_activate`→`ominous_activate`、`copper_bulb/turn_on`→`toggle`），另 `copper_bulb/turn_off.ogg` 无对应目标。精灵侧 `textures/mob_effect/bad_omen_121.png` 被删除，其字节被写进 `bad_omen.png`（Crc32 `0x9035b880`），对应补丁删掉 `MobEffectTextureManager` 里 `FeatureFlags.UPDATE_1_21` 的 `bad_omen_121` 特判。语言文件**不需迁移**（旧 subtitle 键在 24w18a 仍在，新键另加）。见下方诊断表 33 行 |
| 37 | 24w36a | 装备贴图整体换轨：`textures/models/armor/*`（15）与 `textures/trims/models/armor/*`（36）迁至 `textures/entity/equipment/<layer_type>/*`，`textures/entity/horse/armor/horse_armor_*.png`（4）→ `entity/equipment/horse_body/<mat>.png`，`textures/entity/llama/decor/*`（17）→ `entity/equipment/llama_body/*`，`textures/entity/elytra.png` → `entity/equipment/wings/elytra.png` | 已实现（`case 37` → `moveEquipmentTextures` + `rewriteArmorTrimsAtlas`）。海龟目标名 `turtle_scute`、马甲 4 张、羊驼装饰 17 张均已迁移；`atlases/armor_trims.json` 覆写的 `sources[].textures` 逐条改写为 `trims/entity/humanoid[_leggings]/*`（命名空间前缀保留；89.0 才整文件删除）；目标已存在时按红线 13「挪」删旧保新。详见 [format-36-to-37](../diff/format-36-to-37/README.md) |
| 38 | 24w37a | 7 个 `shaders/core/*.json` 的 `uniforms` 追加 `FogColor`/`FogShape`（`armor_entity_glint`、`beacon_beam`、`breeze_wind`、`energy_swirl`、`entity_translucent_emissive`、`eyes`、`lightning`；36a 全部缺 `FogColor`，其中 `beacon_beam` 缺 `FogShape`、`entity_translucent_emissive` 两个都缺） | 已实现 | `include/fog.glsl` 两版字节相同；`ShaderInstance.setDefaultUniforms` 对 `FogColor`/`FogShape` 有 `ifnull` 空检查 ⇒ 未声明时不上传、GLSL 保持 0 ⇒ `linear_fog` 的混合系数恒 0（完全无雾）、`fog_distance` 恒按球面。不崩溃，静默视觉错误。真正读它们的 stage：`core/entity.fsh`（breeze_wind/energy_swirl/entity_translucent_emissive/eyes）、`core/entity.vsh`（entity_translucent_emissive 36a 缺失）、`beacon_beam.fsh`、`glint.vsh`、`lightning.vsh`。`case 38` → `Shader38Upgrades` 只处理这 7 个精确路径：缺 `FogColor`/`FogShape` 时追加原版默认声明，已有条目与作者值保留，`uniforms` 缺失或非数组时告警保留，自定义命名空间不读不改；7 个用例见 `IntermediateFormat38UpgradeTest`。详见 [format-37-to-38](../diff/format-37-to-38/README.md) |
| 39 | 24w38a | 未点亮的红石火把改用受光照的 unlit 模板（`template_torch_unlit` / `template_torch_wall_unlit`） | **已实现** | `case 39` → `migrateUnlitRedstoneTorchParents`：只改原版命名空间的两个精确路径 `models/block/redstone_torch_off.json`、`redstone_wall_torch_off.json`，`parent` 仍是旧模板才写回并告警；旧 parent 仍存在，不迁移也不会加载失败、不回归。详见 [format-38-to-39/README.md](../diff/format-38-to-39/README.md)。 |
| 43 | 24w44a | 6 组资源包语义变化：容器槽位贴图挪到 `container/slot/*`（19 张 `item/empty_*` 与新图逐字节相同；horse/loom 6 张 = 通用槽底 ⊕ 图标）、`toast/system.png` 160×32→160×64 且新增 `nine_slice` 边车、`advancements/box_*` 与 `toast/tutorial` 新增 `nine_slice` 边车、`creaking_heart` blockstate 的 `creaking` 枚举改布尔 `active`、盔甲纹饰 `trim_type` 谓词整体除以 10、`armor_trims`/`blocks` 图集新增 resin permutation | 已实现 | `case 43` → `moveTexturePairs(SLOT_SPRITE_MOVES_43)` + `GuiSlotSpriteUpgrades.apply`（合并图拆分与 stretch 边车）+ `rewriteCreakingHeartProperties43` + `scaleTrimTypePredicates43`；只碰原版命名空间精确路径，resin 图集与 0.11 谓词属新增不补。详细证据见 [docs/diff/format-42-to-43/README.md](../diff/format-42-to-43/README.md) |
| 44 | 24w45a | `models/item/<id>.json` 的 `overrides` 与 `parent: builtin/entity` 不再被消费，且不报错、不进默认日志 | 已实现（部分告警） | `BlockModel.Deserializer` 是手写 Gson 反序列化器，未知键静默忽略；`ModelDiscovery.getUnreferencedModels()` 是 **DEBUG 级**。221 条 `-` 条目里 105 条仍 self-ref（作者模型继续生效）、116 条已不 self-ref（真死，项目告警）。`builtin/entity` 侧父链解析失败只 `warn` 后回退 `missingModel`，项目用 `stripBuiltinEntityParents` 删掉该父级并保留 `display`/`textures`，物品改由 items 定义的 special 渲染器绘制；详见 [format-43-to-44/README.md](../diff/format-43-to-44/README.md) |
| 47 | 25w02a | `textures/entity/pig/pig.png` 画布由 64×32 扩到 64×64（`PigModel` 的 `LayerDefinition.create(mesh, 64, 32)` → `(mesh, 64, 64)`） | 缺（可做） | 实测旧 64×32 贴到 64×64 左上角与官方图**可见像素 0 差异**（241 处差异全部是 `alpha=0` 的 RGB 残值）⇒ 可无损自动修复：新建 64×64 透明画布、内容贴 (0,0)、`.mcmeta` 成对。`case 47` 只做了 `migrateCreakingHeart`。 |
| 49 | 25w04a | 原版 `test_block` 的 BlockState 属性 `test_block_mode` 改名 `mode`（`blockstates/test_block.json` 的 variant 键与 `items/test_block.json` 的 `block_state_property`） | 已实现 | `case 49` → `TestBlock49Upgrades`：只碰原版命名空间的精确路径；variant 键、multipart 的 when 对象/字符串（含 `a=x|y` 简写）、物品模型树里的 `block_state_property` 同步改名，作者已提前适配的新键删旧保新。 |
| 50 | 25w05a | 温带猪/牛 `pig`→`pig_temperate`、`cow`→`cow_temperate`，尺寸 64×32→64×64 | 缺（画布可做） | 实测 1.20.1 的 `pig.png` 与 26.3 的 `pig_temperate.png`：重叠区 1274 个不透明像素中 241 个颜色不同；牛 1637 中 604 不同。**只改名会错位**。49→50 补丁（`CowModel`）显示 `LayerDefinition.create(mesh, 64, 32)`→`(mesh, 64, 64)` 且左腿改用 `.mirror()`：所有 v 坐标的采样行整体减半，把内容贴进 64×64 画布可无损恢复既有像素；镜像腿因左右腿共用同一 UV 区域不可做。另 [resource-pack-versions/05.md](resource-pack-versions/05.md):130 显示 77.0 还有一次 `temperate_cow`→`cow_temperate` 改名，50 时的目标名需 JAR 复核。详见 [format-49-to-50](../diff/format-49-to-50/README.md) |
| 51 | 25w06a | 鸡 `entity/chicken.png`→`entity/chicken/temperate_chicken.png` | 已实现 | 两者都是 64×32，实测逐像素 0 差异，纯路径挪动（目标已存在则删旧图）；`shaders/post/{blit,blur,invert,rotscale,screenquad,sobel}.vsh` 从像素空间改 `[0,1]` 单位四边形（`Position.xy*OutSize`、`texCoord = Position.xy`，`PostPass` 改用 `RenderSystem.getQuadVertices()`），旧 `.vsh` 不报错但把整图压进左下角。落地：`case 51` → `moveTexturePairs`（鸡纹理，仅原版命名空间）+ `Shader51Upgrades`（所有命名空间的 post/*.vsh，两条旧表达式同时存在才精确改写，否则告警保留）。详见 [format-50-to-51/README.md](../diff/format-50-to-51/README.md) |
| 53 | 25w07a | `textures/entity/sheep/sheep_fur.png` → `sheep_wool.png` + `sheep_wool_undercoat.png`；出生蛋 `template_spawn_egg` 与 `spawn_egg`/`spawn_egg_overlay` 删除、81 个 items 改扁平模型；落叶堆 item layer0 `block/leaf_litter`→`item/leaf_litter` | 已实现 | 羊：fur 与 wool 逐字节相同（64×32）⇒ 纯改名；undercoat 与 wool 2048 像素中 2042 不同（不透明交集 372、仅 undercoat 95、交集内 RGBA 相同 0）⇒ 独立新美术，红线 12 不生成。出生蛋：`SpawnEggUpgrades` 保留作者双层贴图与染色并重建 template/items 条目。落叶堆新 item 图与旧方块图逐字节相同，`copyLeafLitterItemTexture` 在作者未覆写物品模型/贴图时复制。`case 53` 依次 moveTexturePairs（sheep_fur→sheep_wool，目标占用则删旧）、copyLeafLitterItemTexture、SpawnEggUpgrades；单测 `IntermediateFormat53UpgradeTest`。`dry_foliage.png` 属新增、红线 12 不补齐。详见 [format-52-to-53/README.md](../diff/format-52-to-53/README.md) |
| 54 | 25w10a | `textures/misc/enchanted_glint_entity.png` → `enchanted_glint_armor.png`（含 `.mcmeta`）；盔甲光效改用它，物品光效改用早已存在的 `enchanted_glint_item.png`（UV 缩放 0.16→0.5） | 已实现 | 新旧 PNG 与两份 `.mcmeta` 逐字节相同（PNG sha1 `fb31ac130cc8a5c09bfe6fbb0ac3987c2805ebd6`）⇒ 纯改名；`case 54` → `moveTexturePairs` 成对移动。物品侧：item 路径空闲时把旧 entity 图复制过去，作者已有 item 图则保留；armor 目标已存在时删旧保新（`discardOnCollision=true`），有单测。`post_effect/blur.json` 第 5 个 pass 补 `Radius` 属原版修正，旧覆写不破坏。牛/羊/测试方块贴图只是原版美术更新（画布与 UV 不变），无需迁移。详见 [format-53-to-54](../diff/format-53-to-54/README.md) |
| 56 | 25w15a | 声音事件 `block.sand.wind`→`block.dry_grass.ambient` | 已实现 | 只影响覆盖 `sounds.json` 的包：`case 56` → `ClassicSoundUpgrades.migrateEvents`（目标键已存在则删旧键），映射表 `format-56-sound-events.tsv`，测试 `IntermediateFormat56UpgradeTest`。OGG 文件不改名。55→56 客户端补丁中既有资源路径/画布/模型 Schema 零变化（其余是快乐恶魂等新增内容与 GUI 渲染架构重构），详见 [format-55-to-56](../diff/format-55-to-56/README.md) |
| 58 | 25w17a | 新增 `waypoint_style/*.json` 资源类型；精灵 `gui/sprites/hud/locator_bar_player.png` 失去消费者；`position.vsh/fsh` 的 `FOG_IS_SKY` 分支失效（天空/星星挪到 `core/sky`、`core/stars`） | 已实现 | 新资源类型与新程序属红线 12 不补齐；`case 58` → `migrateLocatorBarDot58`（旧图复制为 `hud/locator_bar_dot/locator_bar_player.png` + 单精灵 `waypoint_style/default.json`，丢距离档位与渐隐）+ `migratePositionSky58`（含 `FOG_IS_SKY` 的 `position` 阶段复制为 `sky` 并补 define，`stars` 只告警）；测试 `IntermediateFormat58UpgradeTest` 7 用例；详见 [format-57-to-58/README.md](../diff/format-57-to-58/README.md) §4.2 |
| 59 | 25w18a | `gui/sprites/hud/locator_bar_arrow_up/down.png` 由 14×5 横向双帧改为 7×10 纵向双帧 + `animation` 边车（`{index:0,time:10}`/`{index:1,time:4}`，`height:5`） | 缺 | 逐像素实测两帧完全相同、`time:10/4` 与旧 `ticks % 14 > 9` 逐刻等价、绘制目标两版都是 7×5 ⇒ 可无损等价迁移（重排为纵向双帧 + 写边车）。只覆写 PNG 而不写边车会被当成单帧 7×10 精灵，`Invalid frame index` 后丢弃 |
| 62 | 25w21a | `entity/leashknot/break1..3`→`unleash1..3`、`place1..3`→`leash1..3` | 缺 | 26.3 资产索引里同时存在 `break.ogg`（无编号）与 `unleash1..3`/`leash1..3`；映射是逐位的 |
| 74.0 | 25w46a | 水/岩浆静止纹理硬编码为 `minecraft:block/water_still`、`lava_still` | 缺 | `FluidStateModelSet` 里写死；旧包只能覆盖这两个名，不是改名问题，属「无替代路径」 |
| 77.0 | 26.1-snapshot-2 | 48 条实体纹理改名 + 28 条移动 | 缺 | 最大缺口：`bat.png`→`bat/bat.png`、`cat/tabby.png`→`cat/cat_tabby.png`、`armorstand/wood.png`→`armorstand/armorstand.png` 等；26.2 起旧路径已全部不存在 |
| 79.0 | 26.1-snapshot-5 | `gui/demo_background.png` 移除，改用精灵图 `gui/sprites/popup/background.png` | 缺 | 26.3 只有后者（含 `.png.mcmeta`），旧文件不再被引用 |

### 归类修正（相对早前口头盘点）

- **8、9 归入 A 类（单纯新增）**：8 是 `inventory.png` 新增配方书展开时的窄版底板 `(0, 198)`；9 是可选的 `filter.block` 元数据。两者均为单纯新增内容，旧包无需迁移，缺失或缺省时自然回退，不产生兼容破坏。已移除 8 的多余警告，8 和 9 均作为 A 类空分支占位。
- **26、59 从 B 移出**：两者都只是新增可选字段或新增内置字体，旧包不会因此失效。
- **81 归入「部分可做」**：对象形式是新增；真正会拒包的是「sprite 写成非字符串」，属罕见写法。
- **50 与 51 必须分开**：鸡是纯改名，猪牛改了 UV 布局，不能同一套规则处理。

---

## 诊断型分支及处置记录

本表记录只诊断的分支，以及已从诊断补齐迁移或确认为无需迁移的节点。

| 节点 | 位置 | 实际行为 |
| --- | --- | --- |
| 6 | `ClassicPackUpgrades.java:97` → `ClassicWallUpgrade` | **已实现迁移**：`multipart` 的 `north/east/south/west` 里 `true`→`low|tall`、`false`→`none`，`up` 不动；`variants` 键不支持并集，旧布尔条件拆成 `low`/`tall` 两条变体。取值未知或结构不可解析时保留原文件并警告 |
| 8 | `:104-106` | **A 类空 case**，注释写明「inventory.png 新增窄布局药效底板，属 A 类单纯新增贴图；旧包缺失时自然回退，无需迁移」。已移除旧警告 |
| 9 | `:107-109` | **A 类空 case**，注释写明「filter 是可选新增的元数据，属 A 类单纯新增；没有旧资源需要据此移动」 |
| 14 | `:121-124` → `ClassicLogoUpgrade` | **已实现迁移**：主菜单 Logo 与副标题按原版中心对齐规则实现 1:1 无重采样对称自动裁切（左右各取一半宽度 128s）与高清倍率自适应，联动生成 Minceraft 彩蛋与 edition.png 居中；`assets/realms/textures/gui/realms/invite_icon.png` 旧 31×25 布局已失效，迁移时删除（含边车）并警告 |
| 25 | [核心着色器迁移与安全边界](../../src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java) | **仅处理 `24 → 25` 的三类分层**：自动移植独立原版云 `.fsh`（迁往 `rendertype_clouds.fsh`）并为 `20` 个未读 `normal` 的活跃原版核心 `.fsh` 剥离无用 `in vec4 normal;`；**仍有原版消费者、只是语义约定变了的 `.vsh` 与 `light.glsl` 保留并警告**；**25 起已无任何入口的 `position_color_normal`/`position_tex_color_normal`/`position_tex_lightmap_color` 三套退役阶段、读 `normal` 或带自定义 stage 输入的片元、会导致编译或查找阶段失败的 `fog.glsl`/活跃核心 `.vsh`/`.fsh`/失效 `.json` 一律删除并警告**。见[目标 ABI 证据](format-25-shader-automation.md) |
| 29 | `IntermediatePackUpgrades.java` `case 29` → [`PostEffect29Upgrades`](../../src/main/java/top/syshub/viarp/convert/intermediate/PostEffect29Upgrades.java) | **已实现 C 类拆分 + B 类死文件清理**：无损 1 对 2 非覆盖复制 `vignette → credits_vignette`（含 `.mcmeta`）与 4 组 `inworld_*` GUI 纹理；删除引用已删原版程序（如 `blur`）且包内未自带该程序的失效激活 `shaders/post/*.json` 并警告；退役 `EFFECTS` 的 20 套 `post/*.json`、21 项退役 `program/*.json` 与无引用的退役 `.vsh`/`.fsh` 一并删除并警告（`sobel.vsh` 等被存活程序复用者保留，自定义命名空间不动） |
| 30 | `IntermediatePackUpgrades.java` `case 30` → `splitMapIcons`（[:150-190](../../src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L150-L190)） | **已实现 C 类切图 + 死文件删除**：`textures/map/map_icons.png` 按 `i%16*8` / `i/16*8` / 8×8 切成 34 张 `textures/map/decorations/*.png`（坐标表与 Mojang Slicer 一致、1.20.3→1.20.5 逐像素 34/34 验证）；**切图后旧 PNG 删除并警告**（格式 30 是该大图的唯一消费者，删后无节点再需要它）。源图带 `.mcmeta` **不再拒绝切图**：该边车在原版三版包里都不存在，作者自加时 1.20.3 走 `SimpleTexture`(`geg`) 只认 `texture` 段、`animation` 恒为死字段（`javap` 引用 `AnimationMetadataSection` 0 次），格式 30 传 `splitDespiteSidecar = true` 照常切图，切完由图失挂载而一并删除并单独留痕。测试见 [IntermediateFormat30UpgradeTest](../../src/test/java/top/syshub/viarp/convert/IntermediateFormat30UpgradeTest.java) 5 用例 |
| 33 | `IntermediatePackUpgrades.java` `case 33` → `migrateOminousSounds33` + `mergeBadOmen121`（[表](../../src/main/resources/viarp/migrations/classic/format-33-sound-events.tsv)） | **已实现**：①两条事件键改名复用 `ClassicSoundUpgrades.migrateEvents(workspace, 33, moves)`，新增 `format-33-sound-events.tsv`；②7 对纯改名 OGG 走按格式泛化的 `migrateSoundFiles(workspace, 33, moves)` + `format-33-sound-files.tsv`，并**同步 `sounds.json` 的 `sounds` 数组引用**（`sounds` 数组元素就是 `sounds/<path>.ogg` 的资源路径，26.4 `Sound.SOUND_LISTER` / `getPath()`；只移文件不改引用会把声音指向不存在的文件）；③`turn_off.ogg` 无等价目标，删除 + 警告并把遗留引用改指 `toggle.ogg`（24w18a 用 toggle + pitch 0.75）；④`bad_omen_121.png` 用 `fold` 精确比对做四状态处理（只有 121 → 改名、两者都有 → 删 121、孤儿边车 → 删边车、都没有 → 不动），`.mcmeta` 成对。命名空间纪律：只有 `minecraft` 命名空间自己的键与文件被改，自定义命名空间只改指向原版事件的引用。测试见 [IntermediateFormat33UpgradeTest](../../src/test/java/top/syshub/viarp/convert/IntermediateFormat33UpgradeTest.java) 10 用例 |
| 34 | `IntermediatePackUpgrades.java` `case 34` → [`Shader34Upgrades`](../../src/main/java/top/syshub/viarp/convert/intermediate/Shader34Upgrades.java) | **已实现**：①`blend` 自 24w21a 起不再被 `ShaderInstance` 读取（两个 JAR 常量池 `blend/func/srcrgb/dstrgb/srcalpha/dstalpha` 从 `get.class` 全部消失），但**多余字段不阻断加载** ⇒ `warnIgnoredBlend` 按 24w20a `parseBlendNode` 语义还原生效组合（`func` 缺省 `add`、alpha 两键缺省继承 RGB），只有非默认值（含非对象畸形值）才告警，文件一律保留；②`position_color_tex`、`rendertype_armor_glint`、`rendertype_glint_direct` 在 24w21a 全类常量池精确 token 扫描 **0 命中**（预加载清单已删），`deleteRetiredCorePrograms` 删其 `.json`/`.vsh`/`.fsh` 并点名后继（`position_tex_color`/`rendertype_armor_entity_glint`/`rendertype_glint`），**不改名到后继**——后继有自己的消费方集合，搬过去属语义扩张；③`blit_screen` 仍被预加载与 `PostPass` 消费，但顶点输入改为「0..1 归一化 + 仅 Position、无矩阵/UV/Color」（`ezp.e(int,int,boolean)` 已无 `setOrtho`），`deleteRetiredBlitScreen` 删三件套 + 警告新契约，不自动改写（作者 `.fsh` 引用 `vertexColor`/`ColorModulator`，机械删会编译失败并连带整条后处理链）；④`shaders/program/*.json` 的 `blend` 仍由 `EffectInstance` 解析（24w21a `gej.class` 常量池仍在）⇒ 两条链分道，本节点不扫 `shaders/program/`。全部处置只碰 `assets/minecraft/shaders/core/`（`fold` 前缀比对），自定义命名空间不读不改不报。测试见 [IntermediateFormat34UpgradeTest](../../src/test/java/top/syshub/viarp/convert/IntermediateFormat34UpgradeTest.java) 7 用例。见 [format-33-to-34](../diff/format-33-to-34/README.md) |
| 48 | `IntermediatePackUpgrades.java` `case 48` / `case 54` → `migratePigSaddle` + `moveTexturePairs` + [MountSaddleUpgrades](../../src/main/java/top/syshub/viarp/convert/intermediate/MountSaddleUpgrades.java) | **已实现 A 类改名**：猪鞍图 `textures/entity/pig/pig_saddle.png` 先补成正方形再写到 `textures/entity/equipment/pig_saddle/saddle.png`（48 的 `PIG_SADDLE` 模型是 64×64；内容左上、底部透明，带 `animation` 边车无法安全扩画布时按红线 13 删除并告警），炽足兽鞍图纯移动到 `textures/entity/equipment/strider_saddle/saddle.png`，新旧路径并存时删旧；合图鞍具按掩膜逐像素抽取（掩膜内官方新图不透明数 horse/donkey/mule 244/244、camel 948/948）；`54` 的 `misc/enchanted_glint_entity.png` → `enchanted_glint_armor.png` 两 PNG 与两份 `.mcmeta` 逐字节相同，纯改名。`equipment/saddle.json` 只在作者已自带时跳过，不兜底生成（属新增内容，红线 12）。测试见 [IntermediateFormat48UpgradeTest](../../src/test/java/top/syshub/viarp/convert/IntermediateFormat48UpgradeTest.java) 8 用例 |
| 35 | `IntermediatePackUpgrades.java` `case 35` → [Shader35Upgrades](../../src/main/java/top/syshub/viarp/convert/intermediate/Shader35Upgrades.java) + `removeRetiredBundleAndGlint35` | **已实现**：①`shaders/post/*.json` 旧 schema（`targets` 数组、pass 带 `intarget`/`outtarget`/`auxtargets`）在新 `PostChainConfig.CODEC` 下必解析失败，失败被 `GameRenderer`/`LevelRenderer` 的 `catch` 吞掉只让效果失效 ⇒ 属「无法消费」，应删 + 回退原版新链；②program 的 `DiffuseSampler`（transparency 是 `DiffuseSampler`/`DiffuseDepthSampler`）→`InSampler`/`MainSampler`/`MainDepthSampler` 是 A 类可自动改名，不改则后处理采样不到、画面全黑；③`ChunkOffset`→`ModelOffset` 是 A 类可自动改名，不改则 `getUniform("ModelOffset")` 取不到、uniform 恒 0、区块叠在原点；④`rendertype_clouds` 三件套重写（顶点格式降为 `POSITION_COLOR`、不再绑 `clouds.png`），旧覆写编译失败或采样空纹理 ⇒ 删 + 告知；⑤bundle 五件套与 `enchanted_item_glint.png.mcmeta` 字符串级 0 命中 ⇒ 删。`lightmap` 属纯新增，按红线 12 不补齐。全部处置只碰 `assets/minecraft/`。见 [format-34-to-35](../diff/format-34-to-35/README.md) |
| 36 | `IntermediatePackUpgrades.java` `case 36` → [Shader36Upgrades](../../src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java) | **已实现**：①`core/*.json` 的 `vertex`/`fragment` 在 36 是 `ResourceLocation.CODEC`，旧包裸名解析成 `minecraft:<stem>` ⇒ 拼出 `shaders/<stem>.vsh`（缺 `core/`）⇒ `compileShader` 找不到源 ⇒ `apply()` 汇总抛 `Failed to load required shader programs` 崩重载；`rewriteCoreProgramIds` 改写成 `minecraft:core/<stem>`。②25 个 stem 被合并进 `terrain`/`entity`/`glint`/`gui`，其中 `rendertype_cutout_mipped` 的 `ALPHA_CUTOUT` 是 **0.5**（其余 0.1）⇒ 必须重定向到共享程序并由 `mergeDefines` 补 `defines.values`/`defines.flags`，作者已声明的不覆盖；55/55 与 24w34a 官方文件逐键相同。③六条链搬到 `post_effect/` 并把 pass 的 `name` 原位换成 `program: "<ns>:post/<stem>"`，其余字段一字不动（`targets`/`inputs`/`output`/`uniforms` 两版逐字段相等）；搬走而非复制，否则 `shaders/post/<stem>.json` 会遮蔽同名的原版 stage 配置，`transparency` 单包 + Fabulous 时走 `emergencySaveAndCrash`。④`shaders/program/**` 的 24 个文件与 36 的 `shaders/post/**` 是同一批（14 个字节相同，`rotscale.vsh` 少一行 `uniform float Time;`）⇒ 整体搬目录而不是删。⑤stage 配置的 `vertex`/`fragment` 加 `minecraft:post/` 前缀（否则同样崩），并剥掉 36 已不解析的 `attributes`/`blend`——`entity_outline_box_blur` 的 `blend` 是唯一例外（34a 仍保留 `one/zero`）。⑥`rendertype_entity_glint_direct`/`rendertype_entity_translucent_cull` 连定义一起消失，不在 `CoreShaders` 预编译清单里 ⇒ 删 `.json`/`.vsh`/`.fsh`。⑦死阶段文件按**引用闭包**判而不是按合并名单判：`lightmap.vsh`、`rendertype_end_gateway.vsh`/`.fsh` 不在合并名单里但同样被删（其 JSON 指向别的程序），按名单判会漏。全部处置只有**改/挪/删**三种动作，`Shader36Upgrades` 里 `writeNewText` 0 处（本节点不新建任何文件）：原版新增的 `core/{entity,glint,gui,terrain}` 8 个文件与 `post_effect/` 6 条链都属红线 12 不补齐，项目只搬作者自己的文件。全部处置只碰 `assets/minecraft/{shaders,post_effect}/`，自定义命名空间不读不改不报。测试见 [IntermediateFormat36UpgradeTest](../../src/test/java/top/syshub/viarp/convert/IntermediateFormat36UpgradeTest.java) 13 用例。见 [format-35-to-36](../diff/format-35-to-36/README.md) |
| 65 | `ModernPackUpgrades.java:47-49`、`:91-95` | 65.0 → [`PostEffect65Upgrades`](../../src/main/java/top/syshub/viarp/convert/modern/PostEffect65Upgrades.java)：把 `post_effect` 对已删原版顶点着色器的引用改写为 `minecraft:core/screenquad`，删除无消费者的阶段覆写，仍声明旧接口的覆写保留并告警；同一节点 `warnUnsupportedExtensions` 警告 `shaders/`、`post_effect/` 与 `optifine/`、`mcpatcher/`、`citresewn/` 资产。65.1 无资源包定义变化（见 [format-65.0-to-65.1](../diff/format-65.0-to-65.1/README.md)） |
| 65.2 | [`Lightmap65Upgrades`](../../src/main/java/top/syshub/viarp/convert/modern/Lightmap65Upgrades.java)（[`ModernPackUpgrades`](../../src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java#L62) 的 `65.2` 分支） | 重写旧包覆写的 `lightmap.fsh`：删 `int UseBrightLightmap`、末尾加 `vec3 AmbientColor`、内联 `get_brightness`、折叠两处 `UseBrightLightmap` 分支；结构不匹配时告警保留。详见 [format-65.1-to-65.2](../diff/format-65.1-to-65.2/README.md) |
| 69 | `ModernPackUpgrades.apply` → [`Shader69Diagnostics`](../../src/main/java/top/syshub/viarp/convert/modern/Shader69Diagnostics.java) | **只告警、不改写**：25w37a 把全部原版着色器版本行 150→330（OpenGL 3.3），GLSL 150 在 3.3 上下文仍合法，不改写；`CELESTIAL` 管线改用 `core/position_tex`（`POSITION_TEX`），包内 `position_tex_color.{vsh,fsh}` 覆写告警保留；包内 `include/light.glsl` 缺 `minecraft_compute_light` 时告警（`PER_FACE_LIGHTING` 实体程序可能编译失败）。测试见 [ModernFormat69UpgradeTest](../../src/test/java/top/syshub/viarp/convert/ModernFormat69UpgradeTest.java) 5 用例 |
| 73 | `:78-82` | 包内自带 `atlases/blocks.json` 时警告「retained custom blocks atlas; review item sprite sources for the separate items atlas」，再跑 `ItemAtlasSplitDiagnostics.inspect`：只报告能从包内推断的直接生成物品模型，上限 32 条，不改资源 |
| 75 | `:113-117` | 同 65 |
| 84 | `:113-117` | 同 65 |
| 85 | `ModernPackUpgrades` `minor == 0` → [`ShaderBoundaryDiagnostics`](../../src/main/java/top/syshub/viarp/convert/modern/ShaderBoundaryDiagnostics.java) `removeDeadCoreStages` | **已实现删除**：6 个旧文本变体（`rendertype_text`、`_intensity`、`_see_through`、`_intensity_see_through`、`_background`、`_background_see_through`）的 `.vsh`/`.fsh` 在 `assets/minecraft/` 下存在即删除并警告「原版文本变体已合并为 `core/text`，旧阶段不可达」；自定义命名空间不动 |
| 86.1 / 87.0 | [`EntitySheetUpgrades`](../../src/main/java/top/syshub/viarp/convert/modern/EntitySheetUpgrades.java) `removeRemovedAtlas` | **已实现删除**：原版不再注册 `beds`/`signs` 图集，包内 `atlases/beds.json`、`atlases/signs.json` 删除并警告；`atlases/blocks.json` 等仍在注册表的图集不受影响 |
| 89.0 | `ModernPackUpgrades.migrateTrimPalettes` | **已实现删除**：`atlases/armor_trims.json` 不再注册，删除并警告；`textures/trims/entity/**` 仍被装备纹饰定义消费，改为补 `palette.base_palette` 边车 |
| 93 | `ShaderBoundaryDiagnostics.removeUncompilableImports` | **已实现删除**：`assets/*/shaders/**` 下带 `#moj_import` 的 `.vsh`/`.fsh`/`.glsl` 在 ShaderC 下无法编译，删除并警告（首行号）；预算 `SCAN_FILES = 512`、`SCAN_BYTES = 32MiB`，超预算追加「部分未检查」警告 |
| 95 | `ModernPackUpgrades.removeLegacyMapTints` | **已实现删除**：遍历 `items/*.json` 的 model 节点，从 `tints` 数组移除 `type: minecraft:map_color` 条目并警告；未知 tint 类型会让整份物品定义解码失败，其余 tint 与原版回退继续生效 |
| 96 | `ShaderBoundaryDiagnostics.removeDeadCoreStages` + `migrateExplorerMaps(MAP_RENAMES_96)` | 真实迁移是 `migrateExplorerMaps`；`shaders/core/text_background.vsh/.fsh` 已无入口（背景改由字形效果绘制），删除并警告 |

格式 30 的 `.mcmeta` 分支值得单独记一笔：早先 `GuiAtlasUpgrade.writeSprites` 一旦发现源图带 `.mcmeta` 就整体放弃切图（那套理由来自 16/18 的 GUI 图集，那里的精灵走 `SpriteContents` 路径），对 `map_icons.png` 并不成立——原版从未给这张图配过边车，作者自加的那份在 1.20.3 走 `RenderType.text` → `SimpleTexture`(`geg`)，`javap` 显示只引用 `TextureMetadataSection`(`ggj`) 而引用 `AnimationMetadataSection`(`gfx`) 0 次，图集路径的 `SpriteContents`(`geh`) 也完全不引用 `ggj`。现在格式 30 传 `splitDespiteSidecar = true` 照常切图，切完旧大图与失去挂载的边车一并删除、各自留痕，既保住作者的自定义图标，又不会留下孤立死文件。

补充：`warnUnsupportedExtensions` 是**全局**判断，不是逐节点区分——同一个包在 65/69/75/84/88/97.1 六个节点上会各报一次同样的警告。这条保留：OptiFine/MCPatcher 资产由第三方模组消费，原版与模组都无法判断其是否失效。

「无法消费即删」只针对**定义文件**：图集 JSON、程序/阶段源码、物品定义里非法字段这类「由原版注册表或解码器直接决定要不要读」的文件，目标版本没有入口就一定不会被读，删掉不改变任何画面，留着只会骗人。**贴图不在此列**：`textures/entity/bed/*`、`textures/entity/signs/*`、`textures/environment/moon_phases.png` 虽然在目标版本里原版自己不再引用，但作者的模型、自定义图集或第三方模组仍可能按路径引用它们，删掉会真的坏画面，所以这些只切片、不删源图。

---

## 不可达格式：98.0 – 104.0（26.4 开发期）

当前最高资源包格式是 **104.0**（26.4-pre-1），但模组的上限写死在 `PackFormatHistory.java:15`：`static final PackFormat LAST_CLIENT_TARGET = PackFormat.of(97, 1);`，
`ResourcePackUpgrader.canUpgrade` 与 `PackFormatHistory.route` 都以它为止点。于是 98.0 之后的 9 个节点虽已登记在 `FORMATS`（:40-41 的 `98 99 100 100.1 100.2 101 102 103 104`）却不可达：
在 26.4 客户端上，模组会对任何旧包直接走「不转换」分支——用户看到的是「包没升级」，而不是报错。

| 格式号 | 首发版本 | 变更 | 对迁移的意义 |
| --- | --- | --- | --- |
| 98.0 | 26.4-snapshot-1 | OIT 从基于小波累积改为基于深度分箱；移除 `OIT_WAVELET_RANK`、`OIT_COEFF_COUNT`，新增 `OIT_NUMBER_OF_DEPTH_BINS`，`OIT_COEFF_ATTACHMENT_COUNT`→`OIT_TRANSMITTANCE_TARGET_COUNT` | 与 97.1 的 `OIT_*` 变体同源，属着色器 ABI；只能诊断 |
| 99.0 | 26.4-snapshot-2 | 新增 `blit_clouds.fsh`、`sky_occluder.vsh/.fsh`；`screenquad.vsh`→`screentriangle.vsh`；`clouds.fsh` 移除 OIT 支持 | `screenquad` 是纯改名，但依赖的顶点格式已变，不宜机械改名 |
| 100.0 | 26.4-snapshot-3 | 新增 `minecraft:freezing` 粒子、移除 `minecraft:item_snowball` | 粒子定义在数据包侧，资源包不受影响 |
| 100.1 | 26.4-snapshot-4 | 仅提升格式号 | 无需迁移 |
| 100.2 | 26.4-snapshot-5 | 仅提升格式号 | 无需迁移 |
| 101.0 | 26.4-snapshot-6 | 仅提升格式号 | 无需迁移 |
| 102.0 | 26.4-snapshot-7 | 更新主菜单全景图（原版素材） | 无需迁移 |
| 103.0 | 26.4-snapshot-8 | `terrain.vsh` 解码新顶点包；OIT 相关着色器改为依赖子通道（`oit_composite.fsh`、`oit_depth_bounds_cull.fsh`、`include/oit_depth_sample.glsl`、`include/oit_sample.glsl`）；水遮罩改渲染到独立目标，移除 `core/blit_depth.fsh` | 顶点格式再次变动，与 93.0 同类的硬失败风险 |
| 104.0 | 26.4-snapshot-9 → 26.4-pre-1 | `menu.custom_options*`、`menu.custom_screen_info*` 本地化键不再允许被资源包替换；`core/terrain.fsh` 支持独立迷雾显示设置 | 语言键属「写了也不生效」，且不可检测；terrain 属着色器 ABI |

结论：这 9 个节点里只有 100.1 / 100.2 / 101.0 / 102.0 是纯格式号或无资源包可见变更，其余全是着色器侧改动。
**要么把客户端支持面推到 26.4 并按 103.0 重做顶点接口，要么就维持 97.1 上限并在日志里明确「本客户端格式超出模组支持面，不做转换」。**

---

## 优先级建议

1. **77.0**：影响面最大（几乎全部实体贴图），且纯路径映射，前置条件是目标路径存在性检查 + 大小写/冲突处理，与现有 `AliasFiles`/`moveTexturePairs` 能力一致。
2. **51 / 62 / 56 / 33**：都是逐条映射，风险低。51 已用像素比对确认无 UV 变化。
3. **46 的 `holder_type`**：单条改名，但属于「不解码成功就整份模型失效」，收益明确。
4. **20.0**：需要先补出旧的曲名映射表（`calm1` 到底对应哪首），否则不能动。
5. **50.0 / 74.0 / 78.0**：只能诊断，不要尝试自动改素材。

任何一条落地时，都要按 [AGENTS.md](../../AGENTS.md) 的红线：改名表放 `viarp/migrations/` 下的 TSV，并在 `docs/DESIGN.md` §3.3 补研究索引。缓存键名已与模组版本号绑定，发版升级时自动隔离旧缓存。
