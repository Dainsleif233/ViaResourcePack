# Format 33 → 34 源码级变更分析（24w20a → 24w21a）

本文档基于反混淆源码补丁 [refer/diff/33-34.patch](../../../refer/diff/33-34.patch)（**331 个客户端类文件**：328 改 + 3 新增 + 0 删除，共 **12309 行** diff、**606** 个 hunk、**+3006 / −2931**），结合 `24w20a` / `24w21a` 两个官方客户端 JAR 的 `version.json`、JAR 内 `assets/` 条目逐条比对、以及逐类常量池精确 token 扫描与 `javap` 反汇编，梳理资源包格式从 **Format 33**（`24w18a` ～ `24w20a`）跃迁至 **Format 34**（`24w21a` 起）的全部客户端源码与资产变化，并对照 `ViaResourcePack` 当前实现评估迁移完整性。

*注：版本跃迁以补丁内 `ReportEnvironment.java` 的上报版本串 `"24w20a"` → `"24w21a"` 为锚点确认（[补丁 :3830-3831](../../../refer/diff/33-34.patch#L3830-L3831)）；两个 JAR 内 `version.json` 的 `pack_version` 分别为 `{resource 33, data 44}` 与 `{resource 34, data 45}`（`world_version` `3944` → `3946`）。**Format 34 的首发快照就是 24w21a**，中间的 24w18a / 24w19a / 24w20a 都是格式 33。*

**核心结论**

1. **本边界唯一实质的资源包语义变更落在着色器上，而且分三条**：`shaders/core/*.json` 的 `blend` 区块从 24w21a 起**彻底不再被解析**（原版 59 个 core JSON 全部删掉该字段，`ShaderInstance` 的常量池里 `blend/func/srcrgb/dstrgb/srcalpha` **归零**），混合状态改由 `RenderType.CompositeState` 驱动；三个 core 程序整体退役；`blit_screen` 的顶点契约被重写。
2. **`blend` 是「静默失效的字段」，不是「失效的文件」**：JSON 解析按名取已知字段，多余的键不报错，旧包覆写的 core JSON 照常加载、照常编译，只是那一块混合配置被忽略。正确处置是**保留文件 + 告知**，不能按「无法消费即删」删文件。
3. **三个 core 程序退役（C 类死文件）**：`position_color_tex`、`rendertype_armor_glint`、`rendertype_glint_direct` 的 `.json`/`.vsh`/`.fsh` 共 9 个文件在 24w21a 全部消失；**全类常量池精确 token 扫描在 24w21a 是 0 命中**——包内同名覆写从此没有任何装载入口（GameRenderer 的预加载清单里已经没有它们）。这是「无法消费」的标准形态。
4. **`blit_screen` 是唯一「仍被消费但语义已变」的程序**：24w21a 的 `GameRenderer` 仍预加载它（字段 `blitShader`，预加载失败会抛异常），`PostPass` 仍读它做全屏 blit，但顶点输入从「**屏幕像素坐标 + 正交矩阵 + UV/Color 属性**」改成「**0..1 归一化坐标 + 无矩阵 + 只有 Position**」，引擎也不再灌 `ModelViewMat/ProjMat/ColorModulator`。旧覆写在新版会把全屏 blit 画错（不是崩溃），属「能加载、渲染错误」。
5. **`ResourceLocation` 全量 API 改名是零资源语义变更**：补丁内 `new ResourceLocation(` 删除 **788** 处、`withDefaultNamespace` 出现 **780** 处；路径类字符串字面量**只有 1 条**被移除（`GUI_CREATIVE_TAB_PREFIX` 常量，改由页签枚举自带 `ResourceLocation`，实际路径一个字符都没变），**新增 0 条**。
6. **资产侧目录结构零变化**：JAR 内 `assets/` 条目 **8457 → 8448**，新增 0 / 删除 9（全是上面那三个着色器程序）/ 变更 59（58 个 shader + `lang/en_us.json`）。`textures/`、`models/`、`blockstates/`、`font/`、`particles/`、`atlases/` **零增删**。
7. **迁移实现对比：三条缺口已全部补齐**。节点 `34` 收录在 [PackFormatHistory.FORMATS](../../../core/src/main/java/top/syshub/viarp/convert/PackFormatHistory.java#L19-L24)，[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L104-L107) 的 `case 34` 调用 [Shader34Upgrades.apply](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader34Upgrades.java#L26-L30)。逐项对照见 §4。
8. **`shaders/program/*.json`（后处理）的 blend 仍在解析**：24w21a 里带 blend 解析的只剩 `EffectInstance`（`gej.class`），两条链在 24w21a 分道。**不能把 core 的结论推广到 program**——后处理程序 JSON 的 `blend` 依然是活的。

---

## 1. 版本与格式跃迁事实（331 个文件全览）

按职责把 [refer/diff/33-34.patch](../../../refer/diff/33-34.patch) 的 **331** 个文件划分为互斥的 **12 组**（`131 + 64 + 33 + 25 + 19 + 13 + 12 + 10 + 8 + 7 + 5 + 4 = 331`）：

| 组 | 文件数 | 内容 | 资源包影响 |
| :--- | :--- | :--- | :--- |
| 实体渲染器 | 131 | `renderer/entity/**`：几乎全是 `new ResourceLocation("textures/entity/…")` → `withDefaultNamespace` 的一增一删 | 无（路径逐字不变） |
| 界面屏幕 | 64 | `gui/screens/**`：创造模式背包页签、配方面板、多人游戏（新增 `ServerLinksScreen`）、调试屏幕等 | 无 |
| 其余渲染器 | 33 | `ShaderInstance`、`RenderType`、`RenderStateShard`、`GameRenderer`、`PostPass`、`PostChain`、`EffectInstance`、`Sheets`、`CubeMap`、`LevelRenderer` 等 | **有**（见 §2） |
| 模型 | 25 | `client/model/**` + `BlockModel`/`ItemOverride`/`Variant` + `ModelBakery`/`ModelManager` | 无（JSON 结构不变） |
| 界面组件 | 19 | `gui/components/**`（按钮、滚动、Toast、玩家列表） | 无 |
| 资源管理器 | 13 | `ClientPackSource`、`SplashManager`、`SkinManager`、颜色重载、`MapDecorationTextureManager`、`MobEffectTextureManager`、`PaintingTextureManager`、`SoundEventRegistrationSerializer` 等 | 无（仅构造方式改名） |
| 方块实体渲染器 | 12 | `renderer/blockentity/**`（告示牌、床、箱子、信标…） | 无 |
| 其它界面 | 10 | `Gui`、`GuiGraphics`、`GuiSpriteManager`、`MapRenderer`、字体字形 | 无 |
| 顶层杂项 | 8 | `Camera`、`Minecraft`、`Options`、`MouseHandler`、`LocalPlayer`、`IntegratedServer`、`SoundManager`、`GuiMessageTag` | 无 |
| 多人游戏 | 7 | 包监听器、握手、服务器列表 ping、`ReportEnvironment` | 无 |
| 粒子 | 5 | `ParticleEngine`、`ParticleDescription`、`ParticleRenderType` 等 | 无（`particles/*.json` 结构不变） |
| 区块编译 | 4 | 新增 `SectionCompiler`（从 `LevelRenderer` 内联类拆出） | 无 |

### 1.1 两个快照的资产与版本比对

| 项目 | 24w20a（format 33） | 24w21a（format 34） |
| :--- | :--- | :--- |
| 客户端 JAR sha1 | `114be228b9168caeb28769a716c6f78d5aba7588` | `e01724ca24f6ad9e0f4669ab63d08a7a23e82be2` |
| 客户端 JAR 大小 | 26770351 B | 26796803 B |
| `version.json` 的 `pack_version` | `resource 33` / `data 44`（`world_version` 3944） | `resource 34` / `data 45`（`world_version` 3946） |
| asset index | id `17`、sha1 `6f45ea82…`、449757 字节 | **同一个 index**（id 17、sha1 相同、object 数 `3913 → 3913`） |
| JAR 内 `assets/` 条目数 | 8457 | 8448 |
| `assets/` 新增 / 删除 / 变更 | — | **0 / 9 / 59** |

> 关键：24w21a **没有发布新的 asset index**，两版 index 逐条 CRC 完全相同。这与 32→33 边界（迁移项只在 index 里）恰好相反——**本边界的全部差异集中在客户端 JAR 内的 `assets/` 目录**，asset index 差分在这里给不出任何信号。两条取证路线必须都跑，缺一不可。

### 1.2 `assets/` 逐条差分明细

| 类别 | 条目 | 说明 |
| :--- | :--- | :--- |
| 删除 9 | `shaders/core/{position_color_tex,rendertype_armor_glint,rendertype_glint_direct}.{json,vsh,fsh}` | 三个程序整体退役，见 §2.2 |
| 变更 58（着色器） | 56 个 `core/*.json` + `blit_screen.vsh` + `blit_screen.fsh` | 55 个 JSON 恰等于「删掉 `blend` 键」；`blit_screen.json` 另删了整段 `uniforms`；`blit_screen` 两个阶段被重写，见 §2.3 |
| 变更 1（语言） | `lang/en_us.json` | 键 6835 → 6870：**新增 35、删除 0、变更 4**，全是新内容或 Realms 文案，见 §2.4 |

---

## 2. 变更分类与红线 12 判定

### 2.1 B 类：核心着色器 `blend` 区块失去消费者（字段级静默失效）

| 层 | 24w20a | 24w21a |
| :--- | :--- | :--- |
| 资产 | **59 个** `core/*.json` 全部带 `blend`，且值完全相同：`{"func":"add","srcrgb":"srcalpha","dstrgb":"1-srcalpha"}` | **0 个**带 `blend` |
| 代码 | `private final BlendMode blend;`、`this.blend = parseBlendNode(GsonHelper.getAsJsonObject(jsonObject, "blend", null));`、`this.blend.apply();`（[补丁 :6580](../../../refer/diff/33-34.patch#L6580) / [:6597](../../../refer/diff/33-34.patch#L6597) / [:6698](../../../refer/diff/33-34.patch#L6698)） | 字段、解析、`parseBlendNode(JsonObject)` 整方法（[补丁 :6633-6689](../../../refer/diff/33-34.patch#L6633-L6689)）、`apply` 里的调用全部删除 |
| 字节码 | `get.class`（ShaderInstance）常量池含 `blend/func/srcrgb/dstrgb/srcalpha/dstalpha` | `gfh.class` 同名字符串**全 0 命中** |

**判定：不删文件，仅告知。** 三条支撑：

1. **解析层是「按名取已知字段」**：`ShaderInstance` 用 `GsonHelper.getAsJsonObject(jsonObject, "blend", null)` 主动取键，键没了就不取；反过来包里**多出**这个键也不会被读到。Gson 路线不开启未知字段拒绝，所以旧包覆写的 core JSON **照常加载、照常编译**，不存在「导致资源包加载失败」的路径。
2. **默认值与原版渲染类型的透明度状态一致**：原版 59 个 core JSON 的 blend 值**完全相同**，说明这个字段在原版里从来不是「每个程序各自的配置」，而是全局兜底；24w21a 把它交给 `RenderType.CompositeState` 后，标准渲染类型的混合结果与原值一致。旧包如果只是原样抄了原版 JSON，**行为不变**。
3. **只有自定义 blend 才真的改变了观感**：作者若写成非默认值，24w21a 起这块配置不再生效，混合回到渲染类型的透明度状态——这是「静默失效」而不是「加载失败」，需要**提示但保留**。

### 2.2 C 类：三个核心着色器程序整体退役（死文件）

| 退役程序 | 24w20a 的消费方 | 24w21a 的消费方 | 24w21a 的同类程序 |
| :--- | :--- | :--- | :--- |
| `position_color_tex` | `GameRenderer``gdy.class`（预加载 + `getPositionColorTexShader()`） | **无**（常量池精确 token 0 命中） | `position_tex_color`（顶点属性声明顺序互换，语义等价） |
| `rendertype_armor_glint` | 同上 | **无** | `rendertype_armor_entity_glint`（`.vsh`/`.fsh` **逐字节相同**） |
| `rendertype_glint_direct` | 同上 | **无** | `rendertype_glint`（`.vsh`/`.fsh` **逐字节相同**） |

驱动源码：`RenderStateShard` 删掉三个着色器状态常量（[补丁 :6232-6254](../../../refer/diff/33-34.patch#L6232-L6254)）；`RenderType` 删掉 `ARMOR_GLINT` / `GLINT_DIRECT` 两个 RenderType 与 `armorGlint()` / `glintDirect()` 工厂（[补丁 :6279-6344](../../../refer/diff/33-34.patch#L6279-L6344)）；`GameRenderer` 删静态字段、getter 与预加载项（[补丁 :4401](../../../refer/diff/33-34.patch#L4401) / [:4542-4544](../../../refer/diff/33-34.patch#L4542-L4544)）；`ItemRenderer` 把 `getArmorFoilBuffer` 从 4 参收成 3 参、删 `getCompassFoilBufferDirect`，两种附魔光效分别并到 `armorEntityGlint()` / `entityGlintDirect()`（[补丁 :10057-10088](../../../refer/diff/33-34.patch#L10057-L10088)）；调用方 `ElytraLayer` 同步（[补丁 :11124-11128](../../../refer/diff/33-34.patch#L11124-L11128)）。

**判定：需要迁移（删文件 + 逐条留痕）。** 退役后的名字在 24w21a **没有任何装载入口**（`ShaderInstance` 只由 `GameRenderer` 的固定预加载清单实例化，清单里已经没有它们），包内同名 `.json`/`.vsh`/`.fsh` 只是影子覆写，按「无法消费即删」删掉、回退原版同名资源。

**不自动改名到后继程序**：虽然 `rendertype_armor_glint` 与 `rendertype_armor_entity_glint` 的阶段文本逐字节相同，但后者在 24w21a 是**活的、有自己的消费方集合**（原先走 armor glint 的那一路和原先走 armor entity glint 的那一路被合并到同一个程序上）。把作者的旧文件搬过去，等于让他的定制**扩用到原本没瞄准的绘制路径**——那是语义扩张，不是等价迁移。同理 `position_color_tex` → `position_tex_color`（后者本来就活着）与 `rendertype_glint_direct` → `rendertype_glint`（后者本来就活着）。删掉 + 在警告里点名后继程序，由作者自己决定搬不搬。

### 2.3 B 类：`blit_screen` 顶点契约重写（可加载、渲染错误）

| 层 | 24w20a | 24w21a |
| :--- | :--- | :--- |
| `.json` | `blend` + `samplers[DiffuseSampler]` + `uniforms[ModelViewMat, ProjMat, ColorModulator]` | 只剩 `samplers[DiffuseSampler]`，`uniforms` 为空数组 |
| `.vsh` | `in vec3 Position; in vec2 UV; in vec4 Color;` + `gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);` + `texCoord = UV;` | `in vec3 Position;` + `screenPos = Position.xy * 2.0 - 1.0; gl_Position = vec4(screenPos, 1.0, 1.0); texCoord = Position.xy;` |
| `.fsh` | `texture(DiffuseSampler, texCoord) * vertexColor * ColorModulator` | `texture(DiffuseSampler, texCoord)` |
| 消费方 | `PostPass`（`eza.class` 的私有 blit 方法）：`setOrtho(0, w, h, 0, 1000, 3000)` + `RenderSystem.setProjectionMatrix` → 顶点 `(0,h,0) (w,h,0) (w,0,0) (0,0,0)` 带真实像素坐标 + UV + 白 Color | `ezp.class` 同一方法：`Objects.requireNonNull(…, "Blit shader not loaded")` → 顶点 **`(0,0,0) (1,0,0) (1,1,0) (0,1,0)`**（只有 Position），**无 setOrtho、无 setProjectionMatrix** |

**判定：需要迁移（删文件 + 留痕）。** 旧 `.vsh` 在新版会把 0..1 的 Position 当屏幕像素坐标、再乘一个已经不再设置的矩阵；旧 `.fsh` 还会乘上不再被赋值的 `vertexColor` 与 `ColorModulator`。结果是**全屏 blit 画歪或整屏变黑**——不是崩溃，但把原本正确的画面弄坏。删掉后由原版 `blit_screen` 接管，画面恢复正确；作者要改就必须按新契约重写（警告里点明：Position 已是 0..1，无矩阵、无 UV/Color 属性）。

**不自动改写**：`.vsh` 可以机械替换成新版全文，但作者 `.fsh` 的定制体往往引用 `vertexColor` / `ColorModulator`，机械删掉这两行会让 GLSL 编译失败；而 blit 程序编译失败会连带整条后处理链（`blur`、`entity_outline` 等）在建造阶段抛错。与其猜作者意图，不如删掉回退原版并明确告知。

### 2.4 其余零影响（328 个文件 / 50 个资产变更）

| 变化 | 位置 | 为什么不影响资源包 |
| :--- | :--- | :--- |
| `ResourceLocation` 构造方式全量改名 | 788 处 `new ResourceLocation(x)` → `withDefaultNamespace(x)`（默认命名空间）/ `parse(x)`（可能带命名空间）/ `fromNamespaceAndPath` | 路径字符串逐字不变；唯一被移除的路径字面量是 `GUI_CREATIVE_TAB_PREFIX`（[补丁 :2080](../../../refer/diff/33-34.patch#L2080)），改由页签枚举自带 `ResourceLocation`（[补丁 :2097](../../../refer/diff/33-34.patch#L2097)），实际拼出的路径与原来一致 |
| HUD 精灵常量 | `Gui.java` 的 `hud/crosshair`、`hud/hotbar*`、`hud/heart/*`（[补丁 :415-467](../../../refer/diff/33-34.patch#L415-L467)） | 只换构造方式，`assets/minecraft/textures/gui/sprites/hud/**` 一个文件没动 |
| `GuiGraphics.innerBlit` | 顶点格式 `POSITION_COLOR_TEX` → `POSITION_TEX_COLOR`、着色器 getter 换成 `getPositionTexColorShader`（[补丁 :686-706](../../../refer/diff/33-34.patch#L686-L706)） | 属性**按名字绑定**，自定义 vsh 里 `in vec2 UV0;` / `in vec4 Color;` 的声明顺序无关 |
| `attributes` 字段 | 两版 `ShaderInstance` 常量池都**不含** `attributes`；24w20a 只有 `position_color_tex.json` 写了它 | 早已不读，本边界只是随退役程序一起消失，无需处置 |
| 图集常量 | `Sheets` 的 `textures/atlas/{shulker_boxes,beds,banner_patterns,shield_patterns,signs,chest,armor_trims,decorated_pot}.png`（[补丁 :6771-6783](../../../refer/diff/33-34.patch#L6771-L6783)）、`GuiSpriteManager` 的 `textures/atlas/gui.png` + `gui`（[补丁 :715](../../../refer/diff/33-34.patch#L715)）、`MapDecorationTextureManager`（[补丁 :12008](../../../refer/diff/33-34.patch#L12008)） | 全部只换构造方式，图集 id 与源目录名不变 |
| `ModelBakery` | `block/fire_0`、`block/destroy_stage_N`、`textures/` 前缀（[补丁 :12086-12094](../../../refer/diff/33-34.patch#L12086-L12094)） | 材质名与拼接规则不变 |
| `sounds.json` 解析 | `SoundEventRegistrationSerializer` 里名称由 `String` 改 `ResourceLocation`（[补丁 :12198](../../../refer/diff/33-34.patch#L12198)） | JSON 结构不变；原版所有声音路径都不含 `:`，解析结果与旧的默认命名空间等价 |
| `particles/*.json` | `ParticleDescription` 的 `ResourceLocation::new` → `::parse`（[补丁 :3864](../../../refer/diff/33-34.patch#L3864)） | 同上，结构与字符串不变 |
| `items/*.json` 谓词 | `ItemOverride` / `BlockModel` / `Variant` 的资源键改 `parse` | 谓词名（`damaged`、`custom_model_data`…）与 `minecraft:` 缺省语义都不变 |
| `lang/en_us.json` | 6835 → 6870 键：新增 35（`jukebox_song.minecraft.*` 20 条、`menu.server_links`、`gui.report_to_server`…）、删除 0、变更 4（全是 `mco.*` / Realms 文案大小写） | 新增属新内容（红线 12 不补齐）；变更项与旧包覆写无交集 |
| 后处理程序 `program/*.json` 的 blend | `EffectInstance` 两版都仍解析 `blend/func/srcrgb`（`gdv.class` → `gej.class`） | **两条链分道**：core 的 blend 死了，program 的还活着 |
| 顶点提交 API 迁移 | `vertex()/uv()/color()/endVertex()` → `addVertex()/setUv()/setWhiteAlpha()` + `BufferUploader.drawWithShader`（`PostPass`、`GuiGraphics`、`MapRenderer`、`CubeMap`、`LevelRenderer` 等） | 纯引擎内部 API 重写，行为等价 |
| 其它 | `Camera`、`Options`、`ServerLinksScreen`、`SectionCompiler`（新增）、`SectionRenderDispatcher`、多人游戏包监听重构、字体字形对象池、`MultiBufferSource` 内部类拆分 | 不读写资源文件 |

---

## 3. 子文档索引

| 子文档 | 覆盖内容 |
| :--- | :--- |
| [shader-blend-and-retired-programs.md](shader-blend-and-retired-programs.md) | `blend` 解析链删除的源码/字节码/常量池证据、`EffectInstance` 的分道、三个退役程序的消费者归零实证与后继程序逐字节对照、`blit_screen` 消费链（字节码级）与顶点契约差异、26.4 源码交叉验证、迁移判定与拒绝自动改名的理由 |
| [resource-location-api-and-zero-asset-change.md](resource-location-api-and-zero-asset-change.md) | `ResourceLocation` 改名统计、路径字面量增删差分、`assets/` 与 asset index 双路差分、`lang/en_us.json` 精确差分、其余 328 个文件的零影响分类 |

---

## 4. 迁移实现对比与结论

| 变化 | 需要迁移？ | 项目实现 | 结论 |
| :--- | :--- | :--- | :--- |
| `core/*.json` 的 `blend` 不再解析 | 告知（**不删文件**） | `warnIgnoredBlend`：带 `blend` 且值≠原版默认才告警 | **已实现** |
| `position_color_tex` 退役（3 文件） | 是（C 类死文件 ⇒ 删） | `deleteRetiredCorePrograms` 删 + 点名后继 `position_tex_color` | **已实现** |
| `rendertype_armor_glint` 退役（3 文件） | 是（同上） | 同上，后继 `rendertype_armor_entity_glint` | **已实现** |
| `rendertype_glint_direct` 退役（3 文件） | 是（同上） | 同上，后继 `rendertype_glint` | **已实现** |
| `blit_screen` 顶点契约重写（3 文件） | 是（能加载但渲染错误 ⇒ 删 + 告知新契约） | `deleteRetiredBlitScreen` 删 + 警告新契约 | **已实现** |
| `program/*.json` 的 blend 仍解析 | 否 | 不扫 `shaders/program/` | 正确（两条链分道，不能一刀切） |
| `ResourceLocation` 全量 API 改名 | 否（路径字面量零变化） | — | pass-through 正确 |
| 其余 328 个文件 / 50 个资产变更 | 否 | — | pass-through 正确 |

实现入口：[IntermediatePackUpgrades](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L104-L107) 的 `case 34` 调 [Shader34Upgrades.apply](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader34Upgrades.java#L26-L30)，内部三步：`deleteRetiredCorePrograms` → `deleteRetiredBlitScreen` → `warnIgnoredBlend`。三处处置都只碰 `assets/minecraft/shaders/core/`（`UpgradeWorkspace.fold` 前缀比对，大小写不敏感），自定义命名空间不读、不改、不报。测试见 [IntermediateFormat34UpgradeTest](../../../core/src/test/java/top/syshub/viarp/convert/IntermediateFormat34UpgradeTest.java)。

### 4.1 ① `blend` 字段的失效告知（已实现）

`warnIgnoredBlend` 扫 `assets/minecraft/shaders/core/*.json`，带 `blend` 时按 24w20a `parseBlendNode` 的语义还原**实际生效的组合**再与原版默认值比较：`func` 缺省等价 `add`，`srcalpha`/`dstalpha` 缺省时继承 RGB 通道，因此显式写出 `{"func":"add","srcrgb":"srcalpha","dstrgb":"1-srcalpha","srcalpha":"srcalpha","dstalpha":"1-srcalpha"}` 也判为默认——原版 59 个 core JSON 用的正是这一组，且该行为仍由标准渲染类型的透明度状态复现，告警只会制造噪音。

非默认值（含 `blend` 不是对象这类畸形值）才告警，**文件一律保留**：多余字段不阻断加载，这是「失效的字段」不是「失效的文件」，不能按「无法消费即删」处理。

### 4.2 ② 三个退役程序的死文件清理（已实现）

`RETIRED_PROGRAMS` 三对「退役 stem → 后继 stem」，命中 `assets/minecraft/shaders/core/<stem>.{json,vsh,fsh}` 的每个文件逐个 `deleteFile` 并单独留痕，警告说明「预加载入口已删、文件再也打不开」以及后继名。**不自动改名到后继**：后继在 24w21a 活着且有自己的消费方集合（`rendertype_armor_glint` 与 `rendertype_armor_entity_glint` 的 `.vsh`/`.fsh` 逐字节相同、`rendertype_glint_direct` 与 `rendertype_glint` 亦然），搬过去等同把这套定制扩到后继的全部消费方，属语义扩张。

**与格式 25 的边界**：这三个 stem 仍在 [Shader25Upgrades.ACTIVE_CORE_PROGRAMS](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L48-L66) 里，在格式 25 是**正确的**（24w05a 时期它们是活程序，还要参与「活跃 .vsh 语义已变则保留并提示」的判定）。格式 34 自己独立判断，不改 25 的常量表——同一次转换里 25 节点先跑、34 节点后跑，25 提示过的文件会被 34 删掉，警告历史仍完整。

### 4.3 ③ `blit_screen` 的死契约清理（已实现）

`deleteRetiredBlitScreen` 删 `blit_screen.{json,vsh,fsh}` 并留痕，警告写明新契约：顶点 Position 已是 0..1 归一化坐标、不再有 `ModelViewMat`/`ProjMat`，也不再提供 UV 与 Color 属性；要定制必须按新契约重写，否则画面会被画坏。**不自动改写**的理由见 [shader-blend-and-retired-programs.md](shader-blend-and-retired-programs.md) §4.4：作者 `.fsh` 的定制体普遍引用 `vertexColor`/`ColorModulator`，机械删会让 GLSL 编译失败，而 `blit_screen` 编译失败会连带整条后处理链。

> 三处处置都不触碰非 `minecraft` 命名空间：原版的着色器入口全部走 `ResourceLocation.withDefaultNamespace("shaders/core/" + name + ".json")`（[补丁 :6589](../../../refer/diff/33-34.patch#L6589) / [:6616](../../../refer/diff/33-34.patch#L6616)），`assets/<其它命名空间>/shaders/**` 本来就没有任何装载入口，既不该被改、也不该被误报。

---

## 5. 观察项

1. **这是第二次「补丁几乎全是 API 改名」的边界，但迁移项仍然存在**：30→31（不祥维度）、31→32（`Shift.CODEC`）之后，本边界 331 个文件里 **788 处只是换 `ResourceLocation` 的构造方式**，看上去像纯重构；真正的迁移项（`blend` 字段、三个退役程序、`blit_screen`）必须先做 JAR 内 `assets/` 差分、再做常量池精确 token 扫描才能确认。**「补丁眼看起来干净」永远不是「无迁移」的证据。**
2. **asset index 差分在本边界完全失效**：24w21a 没有发新 index（两版 index sha1 相同、objects 都是 3913）。32→33 是「补丁干净、index 有料」，本边界是「补丁有料、index 干净」——两条取证路线必须都跑。
3. **退役判定要用「24w21a 里还有没有装载入口」，而不是「还有没有字符串引用」**：`ShaderInstance` 只由 `GameRenderer` 的固定预加载清单实例化，清单条目删了，包内同名文件就再也不会被打开。`blit_screen` 则相反——预加载还在、`PostPass` 还在读，只是契约变了。**「有没有消费者」与「消费者是否还认旧契约」是两道不同的判据**，分别对应「删文件 + 告知」与「删文件 + 告知新契约」。
4. **`blit_screen` 的预加载不是静默失败**：`GameRenderer` 的预加载方法在字段非空时抛 `"Blit shader already preloaded"`、构造异常包成 `"could not preload blit shader"` 再抛。包内 `blit_screen.json` 若语法损坏会**直接抛异常**，比其它程序更脆弱——这也是「删掉回退原版」更安全的另一个理由。
5. **26.4 已经走得更远**：`blit_screen` 只剩片元角色（`RenderPipelines` 的 `ENTITY_OUTLINE_BLIT` / `TRACY_BLIT` / `BLIT_SKY` 三条都用 `core/screentriangle` 做顶点阶段），三个退役 stem 在 26.4 源码里全树 grep 为 0。本边界把它们删掉不会给后续节点留下负担。
6. **`SoundEventRegistrationSerializer` 的 `String` → `ResourceLocation` 值得记住**：这是「JSON 结构不变、但字段语义从裸字符串变成带命名空间的标识符」的典型。原版声音路径不含冒号所以等价；若将来某个边界真的引入带 `:` 的路径，同样的改动就会变成需要迁移的死键问题。
