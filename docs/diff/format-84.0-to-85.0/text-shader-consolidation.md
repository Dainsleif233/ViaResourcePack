# 文本着色器合并：六个变体 → core/text + core/text_background（85.0）

## 1. 证据

- 84.0（26.1-pre-1）JAR：shaders/core 下只有六个文本变体，共 12 个文件，没有 .json：
  - rendertype_text.{vsh,fsh}（677 / 584 B）
  - rendertype_text_intensity.{vsh,fsh}（677 / 589 B）
  - rendertype_text_see_through.{vsh,fsh}（319 / 318 B）
  - rendertype_text_intensity_see_through.{vsh,fsh}（319 / 323 B）
  - rendertype_text_background.{vsh,fsh}（623 / 534 B）
  - rendertype_text_background_see_through.{vsh,fsh}（265 / 239 B）
- 85.0（26.2-snapshot-1）JAR：只剩 text.{vsh,fsh}（933 / 1014 B）与 text_background.{vsh,fsh}（744 / 708 B）。
- 驱动补丁：[refer/diff/84.0-85.0.patch](../../../refer/diff/84.0-85.0.patch) 的 RenderPipelines 段（:13040-13280），以及 version 说明 [resource-pack-versions/05.md](../../research/resource-pack-versions/05.md) 的 85.0 节。

## 2. 逐管线映射

| 84 管线 | 84 程序 | 85 管线 | 85 程序与定义 |
| --- | --- | --- | --- |
| pipeline/text | rendertype_text | pipeline/text | core/text（世界文本，无定义） |
| pipeline/gui_text | rendertype_text | pipeline/gui_text | core/text + IS_GUI |
| pipeline/text_polygon_offset | rendertype_text | pipeline/text_polygon_offset | core/text（世界文本） |
| pipeline/text_intensity | rendertype_text_intensity | pipeline/text_grayscale | core/text + IS_GRAYSCALE |
| pipeline/gui_text_intensity | rendertype_text_intensity | pipeline/gui_text_grayscale | core/text + IS_GRAYSCALE |
| pipeline/text_intensity_see_through | rendertype_text_intensity_see_through | pipeline/text_grayscale_see_through | core/text + IS_GRAYSCALE + IS_SEE_THROUGH |
| pipeline/text_see_through | rendertype_text_see_through | pipeline/text_see_through | core/text + IS_SEE_THROUGH |
| pipeline/text_background | rendertype_text_background | pipeline/text_background | core/text_background |
| pipeline/text_background_see_through | rendertype_text_background_see_through | pipeline/text_background_see_through | core/text_background + IS_SEE_THROUGH |

一个旧程序最多支撑四条新管线（rendertype_text → text / gui_text / text_see_through / text_polygon_offset），反过来两条旧管线也会共用一个新程序（text 与 text_intensity 只靠 IS_GRAYSCALE 区分）。

## 3. 新程序如何用定义分叉

text.vsh：

- !IS_GUI && !IS_SEE_THROUGH 时才 import fog.glsl 与 sample_lightmap.glsl，才声明 in ivec2 UV2、uniform sampler2D Sampler2 与两个雾 varying；否则 vertexColor = Color（不乘光照贴图）。
- texCoord0 恒为 UV0。

text.fsh：

- IS_GRAYSCALE 时采样 .rrrr，否则采样 rgba（吸收旧 intensity 变体）。
- IS_SEE_THROUGH 时不乘 ColorModulator 做第一段乘法、不做雾、最后再乘一次 ColorModulator；IS_GUI 时不做雾；其余 apply_fog。

text_background.vsh / .fsh：

- IS_SEE_THROUGH 时不 import fog/sample_lightmap、不声明 UV2/Sampler2/雾 varying，片元直接输出 vertexColor；否则保留旧 background 的雾与光照贴图路径。

## 4. 为什么不能改名或等价改写

1. **多对一**：改名 rendertype_text → text 会让作者的自定义文本着色器同时作用于 GUI、透视与多边形偏移管线，语义被扩张。
2. **顶点格式不同**：85 的 GUI 文本管线用 POSITION_TEX_COLOR（没有 UV2），世界文本用 POSITION_TEX_LIGHTMAP_COLOR，透视文本用 POSITION_TEX_COLOR；旧 vsh 固定声明 UV2 与 Sampler2，在 GUI 管线上读到未绑定属性。
3. **定义不同**：IS_GUI / IS_SEE_THROUGH / IS_GRAYSCALE 是新程序内部的分支，旧代码没有对应宏，改名后不会按作者预期生效（例如 GUI 里仍应用雾）。
4. **intensity 与 background 不是同一个文件**：intensity 的 .rrrr 语义与 background 的无 Sampler0 语义在新程序里由不同定义/不同程序表达。

因此处置只能是删除旧阶段，让原版新程序接管（红线 13「改不了就删」）。

## 5. 项目现状

- core/src/main/java/top/syshub/viarp/convert/modern/ShaderBoundaryDiagnostics.java:52-73 的 removeDeadCoreStages：85 节点对 OLD_TEXT 六个名字逐个删 .vsh/.fsh（存在才删），每个文件一条告警「vanilla replaced the text shader variants with core/text (IS_GUI / IS_SEE_THROUGH / IS_GRAYSCALE); removed unreachable legacy stage so the vanilla program applies」。
- 路径是精确的 assets/minecraft/shaders/core/<名字><后缀>；自定义命名空间不动。
- 调用点：core/src/main/java/top/syshub/viarp/convert/modern/ModernPackUpgrades.java:131-132（minor == 0 且 major == 85/93/96）。

## 6. .json 与惰性文件

85 的 ShaderManager（26.2-snapshot-1 JAR，javap 常量池）只按 ShaderType 扩展名读取 shaders 下的 .vsh/.fsh 与 include/*.glsl，JSON 只用于 post_effect（FileToIdConverter.json("post_effect")）。84.0 与 85.0 的原版 JAR 里都没有任何 core JSON。因此包内残留的 core/rendertype_text.json 之类在 85 不被读取：既不造成加载失败，也不会遮蔽新程序。项目未删除它们，这是可接受的（若要严格贯彻「无消费者即删」可以补，但不是加载安全问题）。

唯一的理论风险是作者的自定义 post_effect 链直接引用旧程序 id（passes[].program = minecraft:core/rendertype_text）：删除阶段会让该链编译失败。这类引用极罕见，且与「旧程序已无原版消费者」的事实冲突，项目按删除处理并在告警里说明原因。

## 7. 测试（已实现）

core/src/test/java/top/syshub/viarp/convert/ModernFormat85UpgradeTest.java：

- deletesLegacyTextVariantsInVanillaNamespace：minecraft 命名空间下六个变体的 .vsh/.fsh 全部删除并告警。
- keepsCustomNamespaceTextStages：assets/mypack/shaders/core/rendertype_text.vsh 原样保留、不告警。
- leavesPackWithoutShaderOverridesQuiet：不覆盖任何着色器 → 无 85 告警。
