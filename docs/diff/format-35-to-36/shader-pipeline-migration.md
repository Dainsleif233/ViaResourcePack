# Format 35 → 36 着色器管线迁移对照表

本文是 [README.md](README.md) 的子文档，提供 Format 35（`24w33a`）→ Format 36（`24w34a`）着色器侧的**逐文件对照与迁移判定**。全部数值来自两个官方客户端 JAR 的字节级比对（`C:/Users/Dainsleif/AppData/Local/Temp/c_24w33a.jar` 与 `.../vrpjars/c_24w34a.jar`）与 [refer/diff/35-36.patch](../../../refer/diff/35-36.patch) 的源码核对；`30 个未改阶段文件`等结论均可用 `sha1` 复现。

## 1. 三个目录的角色重排

| 目录 | 35 的角色 | 36 的角色 | 文件数变化 |
| :--- | :--- | :--- | :--- |
| `shaders/program/` | 后处理 **stage 程序**定义（含 `blend` / `attributes`），由 `EffectInstance` 按名加载 | **目录消失**，同名文件整体搬进 `shaders/post/` | 24 → 0 |
| `shaders/post/` | 后处理**链**（`targets` + `passes`，pass 用 `name` 指向 program） | 后处理 **stage 配置**（`vertex`/`fragment`/`samplers`/`uniforms`，无 `blend`/`attributes`） | 6 → 24 |
| `post_effect/` | 不存在 | 后处理**链**（结构不变，pass 的 `name` → `program` 资源位置） | 0 → 6 |
| `shaders/core/` | 55 个 `json` + 27 个 stem 的阶段文件（`vertex`/`fragment` 是裸名） | 55 个 `json` + 29 个 stem 的阶段文件（`vertex`/`fragment` 是资源位置，新增 4 个通用程序） | 168 → 120 |
| `shaders/include/` | 4 个 `.glsl` | 4 个 `.glsl`（**字节未变**） | 4 → 4 |

```
35:  shaders/post/<stem>.json     = 链       → pass.name → shaders/program/<name>.json
     shaders/program/<name>.json = 程序定义（blend / attributes / vertex+裸名 / samplers / uniforms）

36:  post_effect/<stem>.json     = 链       → pass.program → shaders/post/<name>.json
     shaders/post/<name>.json    = 程序配置（vertex / fragment = 资源位置 / samplers / uniforms）
```

**这就是本边界最危险的一点**：`shaders/post/` 这个目录名两版都在用，但装的东西完全换了一种。按「路径还在不在」判断死活的逻辑一定漏判。

## 2. `shaders/core/*.json` 全 55 条对照

判据：`vertex`/`fragment` 由 `Codec.STRING`（裸名）改成 `ResourceLocation.CODEC`（[补丁 :6093](../../../refer/diff/35-36.patch#L6093)），裸名经 `ResourceLocation.parse` 补上默认命名空间 `minecraft`（`javap` 实测 `alc.b(String)` 直接 `new alc("minecraft", s)`）。

| `stem.json` | 旧 `vertex` / `fragment`（35） | 新 `vertex` / `fragment`（36） | 指向 | 新增 `defines` |
| :--- | :--- | :--- | :--- | :--- |
| `blit_screen.json` | `blit_screen` / `blit_screen` | `minecraft:core/blit_screen` / `minecraft:core/blit_screen` | 同 stem | — |
| `lightmap.json` | `blit_screen` / `lightmap` | `minecraft:core/blit_screen` / `minecraft:core/lightmap` | 特例 | — |
| `particle.json` | `particle` / `particle` | `minecraft:core/particle` / `minecraft:core/particle` | 同 stem | — |
| `position.json` | `position` / `position` | `minecraft:core/position` / `minecraft:core/position` | 同 stem | — |
| `position_color.json` | `position_color` / `position_color` | `minecraft:core/position_color` / `minecraft:core/position_color` | 同 stem | — |
| `position_color_lightmap.json` | `position_color_lightmap` / `position_color_lightmap` | `minecraft:core/position_color_lightmap` / `minecraft:core/position_color_lightmap` | 同 stem | — |
| `position_color_tex_lightmap.json` | `position_color_tex_lightmap` / `position_color_tex_lightmap` | `minecraft:core/position_color_tex_lightmap` / `minecraft:core/position_color_tex_lightmap` | 同 stem | — |
| `position_tex.json` | `position_tex` / `position_tex` | `minecraft:core/position_tex` / `minecraft:core/position_tex` | 同 stem | — |
| `position_tex_color.json` | `position_tex_color` / `position_tex_color` | `minecraft:core/position_tex_color` / `minecraft:core/position_tex_color` | 同 stem | — |
| `rendertype_armor_cutout_no_cull.json` | `rendertype_armor_cutout_no_cull` / `rendertype_armor_cutout_no_cull` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} + flags[`NO_OVERLAY`] |
| `rendertype_armor_entity_glint.json` | `rendertype_armor_entity_glint` / `rendertype_armor_entity_glint` | `minecraft:core/glint` / `minecraft:core/glint` | → `glint` | — |
| `rendertype_beacon_beam.json` | `rendertype_beacon_beam` / `rendertype_beacon_beam` | `minecraft:core/rendertype_beacon_beam` / `minecraft:core/rendertype_beacon_beam` | 同 stem | — |
| `rendertype_breeze_wind.json` | `rendertype_breeze_wind` / `rendertype_breeze_wind` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} + flags[`APPLY_TEXTURE_MATRIX`,`NO_CARDINAL_LIGHTING`,`NO_OVERLAY`] |
| `rendertype_clouds.json` | `rendertype_clouds` / `rendertype_clouds` | `minecraft:core/rendertype_clouds` / `minecraft:core/rendertype_clouds` | 同 stem | — |
| `rendertype_crumbling.json` | `rendertype_crumbling` / `rendertype_crumbling` | `minecraft:core/rendertype_crumbling` / `minecraft:core/rendertype_crumbling` | 同 stem | — |
| `rendertype_cutout.json` | `rendertype_cutout` / `rendertype_cutout` | `minecraft:core/terrain` / `minecraft:core/terrain` | → `terrain` | values{`ALPHA_CUTOUT`=`0.1`} |
| `rendertype_cutout_mipped.json` | `rendertype_cutout_mipped` / `rendertype_cutout_mipped` | `minecraft:core/terrain` / `minecraft:core/terrain` | → `terrain` | values{`ALPHA_CUTOUT`=`0.5`} |
| `rendertype_end_gateway.json` | `rendertype_end_portal` / `rendertype_end_portal` | `minecraft:core/rendertype_end_portal` / `minecraft:core/rendertype_end_portal` | 特例 | — |
| `rendertype_end_portal.json` | `rendertype_end_portal` / `rendertype_end_portal` | `minecraft:core/rendertype_end_portal` / `minecraft:core/rendertype_end_portal` | 同 stem | — |
| `rendertype_energy_swirl.json` | `rendertype_energy_swirl` / `rendertype_energy_swirl` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} + flags[`APPLY_TEXTURE_MATRIX`,`NO_CARDINAL_LIGHTING`,`NO_OVERLAY`,`EMISSIVE`] |
| `rendertype_entity_alpha.json` | `rendertype_entity_alpha` / `rendertype_entity_alpha` | `minecraft:core/rendertype_entity_alpha` / `minecraft:core/rendertype_entity_alpha` | 同 stem | — |
| `rendertype_entity_cutout.json` | `rendertype_entity_cutout` / `rendertype_entity_cutout` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} |
| `rendertype_entity_cutout_no_cull.json` | `rendertype_entity_cutout_no_cull` / `rendertype_entity_cutout_no_cull` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} |
| `rendertype_entity_cutout_no_cull_z_offset.json` | `rendertype_entity_cutout_no_cull_z_offset` / `rendertype_entity_cutout_no_cull_z_offset` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} |
| `rendertype_entity_decal.json` | `rendertype_entity_decal` / `rendertype_entity_decal` | `minecraft:core/rendertype_entity_decal` / `minecraft:core/rendertype_entity_decal` | 同 stem | — |
| `rendertype_entity_glint.json` | `rendertype_entity_glint` / `rendertype_entity_glint` | `minecraft:core/glint` / `minecraft:core/glint` | → `glint` | — |
| `rendertype_entity_no_outline.json` | `rendertype_entity_no_outline` / `rendertype_entity_no_outline` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | flags[`NO_OVERLAY`] |
| `rendertype_entity_shadow.json` | `rendertype_entity_shadow` / `rendertype_entity_shadow` | `minecraft:core/rendertype_entity_shadow` / `minecraft:core/rendertype_entity_shadow` | 同 stem | — |
| `rendertype_entity_smooth_cutout.json` | `rendertype_entity_smooth_cutout` / `rendertype_entity_smooth_cutout` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} |
| `rendertype_entity_solid.json` | `rendertype_entity_solid` / `rendertype_entity_solid` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | — |
| `rendertype_entity_translucent.json` | `rendertype_entity_translucent` / `rendertype_entity_translucent` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} |
| `rendertype_entity_translucent_emissive.json` | `rendertype_entity_translucent_emissive` / `rendertype_entity_translucent_emissive` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | values{`ALPHA_CUTOUT`=`0.1`} + flags[`EMISSIVE`] |
| `rendertype_eyes.json` | `rendertype_eyes` / `rendertype_eyes` | `minecraft:core/entity` / `minecraft:core/entity` | → `entity` | flags[`EMISSIVE`,`NO_OVERLAY`,`NO_CARDINAL_LIGHTING`] |
| `rendertype_glint.json` | `rendertype_glint` / `rendertype_glint` | `minecraft:core/glint` / `minecraft:core/glint` | → `glint` | — |
| `rendertype_glint_translucent.json` | `rendertype_glint_translucent` / `rendertype_glint_translucent` | `minecraft:core/glint` / `minecraft:core/glint` | → `glint` | — |
| `rendertype_gui.json` | `rendertype_gui` / `rendertype_gui` | `minecraft:core/gui` / `minecraft:core/gui` | → `gui` | — |
| `rendertype_gui_ghost_recipe_overlay.json` | `rendertype_gui_ghost_recipe_overlay` / `rendertype_gui_ghost_recipe_overlay` | `minecraft:core/gui` / `minecraft:core/gui` | → `gui` | — |
| `rendertype_gui_overlay.json` | `rendertype_gui_overlay` / `rendertype_gui_overlay` | `minecraft:core/gui` / `minecraft:core/gui` | → `gui` | — |
| `rendertype_gui_text_highlight.json` | `rendertype_gui_text_highlight` / `rendertype_gui_text_highlight` | `minecraft:core/gui` / `minecraft:core/gui` | → `gui` | — |
| `rendertype_item_entity_translucent_cull.json` | `rendertype_item_entity_translucent_cull` / `rendertype_item_entity_translucent_cull` | `minecraft:core/rendertype_item_entity_translucent_cull` / `minecraft:core/rendertype_item_entity_translucent_cull` | 同 stem | — |
| `rendertype_leash.json` | `rendertype_leash` / `rendertype_leash` | `minecraft:core/rendertype_leash` / `minecraft:core/rendertype_leash` | 同 stem | — |
| `rendertype_lightning.json` | `rendertype_lightning` / `rendertype_lightning` | `minecraft:core/rendertype_lightning` / `minecraft:core/rendertype_lightning` | 同 stem | — |
| `rendertype_lines.json` | `rendertype_lines` / `rendertype_lines` | `minecraft:core/rendertype_lines` / `minecraft:core/rendertype_lines` | 同 stem | — |
| `rendertype_outline.json` | `rendertype_outline` / `rendertype_outline` | `minecraft:core/rendertype_outline` / `minecraft:core/rendertype_outline` | 同 stem | — |
| `rendertype_solid.json` | `rendertype_solid` / `rendertype_solid` | `minecraft:core/terrain` / `minecraft:core/terrain` | → `terrain` | — |
| `rendertype_text.json` | `rendertype_text` / `rendertype_text` | `minecraft:core/rendertype_text` / `minecraft:core/rendertype_text` | 同 stem | — |
| `rendertype_text_background.json` | `rendertype_text_background` / `rendertype_text_background` | `minecraft:core/rendertype_text_background` / `minecraft:core/rendertype_text_background` | 同 stem | — |
| `rendertype_text_background_see_through.json` | `rendertype_text_background_see_through` / `rendertype_text_background_see_through` | `minecraft:core/rendertype_text_background_see_through` / `minecraft:core/rendertype_text_background_see_through` | 同 stem | — |
| `rendertype_text_intensity.json` | `rendertype_text_intensity` / `rendertype_text_intensity` | `minecraft:core/rendertype_text_intensity` / `minecraft:core/rendertype_text_intensity` | 同 stem | — |
| `rendertype_text_intensity_see_through.json` | `rendertype_text_intensity_see_through` / `rendertype_text_intensity_see_through` | `minecraft:core/rendertype_text_intensity_see_through` / `minecraft:core/rendertype_text_intensity_see_through` | 同 stem | — |
| `rendertype_text_see_through.json` | `rendertype_text_see_through` / `rendertype_text_see_through` | `minecraft:core/rendertype_text_see_through` / `minecraft:core/rendertype_text_see_through` | 同 stem | — |
| `rendertype_translucent.json` | `rendertype_translucent` / `rendertype_translucent` | `minecraft:core/terrain` / `minecraft:core/terrain` | → `terrain` | — |
| `rendertype_translucent_moving_block.json` | `rendertype_translucent_moving_block` / `rendertype_translucent_moving_block` | `minecraft:core/rendertype_translucent_moving_block` / `minecraft:core/rendertype_translucent_moving_block` | 同 stem | — |
| `rendertype_tripwire.json` | `rendertype_tripwire` / `rendertype_tripwire` | `minecraft:core/terrain` / `minecraft:core/terrain` | → `terrain` | values{`ALPHA_CUTOUT`=`0.1`} |
| `rendertype_water_mask.json` | `rendertype_water_mask` / `rendertype_water_mask` | `minecraft:core/rendertype_water_mask` / `minecraft:core/rendertype_water_mask` | 同 stem | — |

### 2.1 三条读法

1. **28 条「同 stem」**：只把裸名换成 `minecraft:core/<同名>`，语义完全等价。作者覆写这类 JSON 只需补前缀，阶段文件仍在原位（§4 的「未改」清单）。
2. **25 条「→ 某个通用程序」**：`terrain` 5 条、`entity` 12 条、`glint` 4 条、`gui` 4 条。这些 stem 自己的阶段文件已删，JSON 改指一个共享程序并靠 `defines` 区分行为。
3. **2 条特例**：`lightmap` 原本就是「`blit_screen` 顶点 + `lightmap` 片元」的组合；`rendertype_end_gateway` 原本就指向 `rendertype_end_portal` 的程序。两者都只是加前缀，`rendertype_end_gateway.json` 在 36 里仍存在但**自己没有阶段文件**（和 35 一样）。

### 2.2 `defines` 的语义映射（14 条）

`ShaderDefines` 是 `record(Map<String, String> values, Set<String> flags)`（[补丁 :4980](../../../refer/diff/35-36.patch#L4980)），生成 `#define k v` / `#define k` 指令。`ALPHA_CUTOUT` 的值是**字符串**（`"0.1"` / `"0.5"`），因为 `values` 的 value 类型是 `String`。

| 旧 stem | 阈值来源（35 的 `.fsh` 硬编码） | 36 的 `defines` |
| :--- | :--- | :--- |
| `rendertype_cutout` | `if (color.a < 0.1) discard;` | `ALPHA_CUTOUT=0.1` |
| `rendertype_cutout_mipped` | `if (color.a < 0.5) discard;` | `ALPHA_CUTOUT=0.5` |
| `rendertype_tripwire` | `if (color.a < 0.1) discard;` | `ALPHA_CUTOUT=0.1` |
| `rendertype_solid` / `rendertype_translucent` | 无 `discard`（两份 `.fsh` 字节相同） | 无 `defines`（走 `#ifdef` 的缺席分支） |
| 其余 9 条 entity/glint/gui | 各自的 overlay / emissive / 顶点矩阵分支写死在 `.fsh`/`.vsh` 里 | `NO_OVERLAY` / `EMISSIVE` / `NO_CARDINAL_LIGHTING` / `APPLY_TEXTURE_MATRIX` 四个 flag |

`entity.fsh` 与 `rendertype_entity_cutout.fsh` 的完整 diff（`difflib`，仅列增删行）：

```diff
-#moj_import <fog.glsl>
+#moj_import <minecraft:fog.glsl>
-    if (color.a < 0.1) {
+#ifdef ALPHA_CUTOUT
+    if (color.a < ALPHA_CUTOUT) {
-    }
+#endif
     color *= vertexColor * ColorModulator;
+#ifndef NO_OVERLAY
     color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
+#endif
+#ifndef EMISSIVE
     color *= lightMapColor;
+#endif
```

`entity.vsh` 相对 `rendertype_entity_solid.vsh` 新增 `uniform mat4 TextureMat;`、`#ifdef NO_CARDINAL_LIGHTING`（走 `vertexColor = Color;` 跳过 `minecraft_mix_light`）、`#ifdef APPLY_TEXTURE_MATRIX`（`texCoord0 = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;`）。**唯一保留的 `blend` 声明的反例**：`shaders/post/entity_outline_box_blur.json` 仍带 `{"func":"add","srcrgb":"one","dstrgb":"zero"}` —— 36 的 `ShaderProgramConfig.CODEC` 里没有 `blend` 字段，多余字段被忽略（与 34→35 时 `core/*.json` 的 `blend` 同命运）。

```json
{"func": "add", "srcrgb": "one", "dstrgb": "zero"}
```

## 3. 四个通用程序的合并来源（实测）

| 新程序 | 旧 stem 数 | 旧阶段文件是否本来就相同 | 新文件相对旧文件的差异 |
| :--- | :--- | :--- | :--- |
| `gui` | 4 | 是（4 个 `.vsh` 同为 `417314dd`，4 个 `.fsh` 同为 `3c5d325c`） | **零差异**（新文件的 sha1 与旧文件完全相同） |
| `glint` | 4 | 是（`.vsh` 同为 `919dfcd6`，`.fsh` 同为 `d3f3ae6d`） | 仅 `#moj_import` 加命名空间 |
| `terrain` | 5 | `.vsh` 相同（`752a2d4a`）；`.fsh` 分 3 档（`2591a8aa` / `273855c1` / `030ec6bf`） | `.vsh` 仅 `#moj_import`；`.fsh` 加 `#ifdef ALPHA_CUTOUT` 守卫 |
| `entity` | 12 | **否**（12 个 `.vsh` 有 7 种哈希，12 个 `.fsh` 也有 7 种） | 真正合并：`#moj_import` + `TextureMat` + 4 个守卫 |

结论：`gui`/`glint` 是「本来就同文件、只是拆成 4 个名字」的纯合并；`terrain` 的差异全部落在阈值上；只有 `entity` 是真正的「多分支合并」，因此也只有它需要 4 个 flag。

## 4. `shaders/core/` 阶段文件三张清单

### 4.1 保留且内容未变（30 个文件 / 15 个 stem）

`blit_screen`、`lightmap`（只有 `.fsh`）、`position_color`、`position_color_lightmap`、`position_color_tex_lightmap`、`position_tex`、`position_tex_color`、`rendertype_crumbling`、`rendertype_entity_alpha`、`rendertype_outline`、`rendertype_text_background_see_through`、`rendertype_text_intensity_see_through`、`rendertype_text_see_through`、`rendertype_translucent_moving_block`、`rendertype_water_mask`。

> **这些 stem 的覆写在 36 里仍然照常编译生效**，因为它们的 `core/<stem>.json` 只是加了命名空间前缀、程序 id 没变、阶段文件路径也没变。

### 4.2 保留但内容被改（27 个文件 / 14 个 stem，改动只有 `#moj_import` 那一行）

`.vsh`：`particle`、`position`、`rendertype_clouds`、`rendertype_end_portal`、`rendertype_entity_decal`、`rendertype_entity_shadow`、`rendertype_item_entity_translucent_cull`、`rendertype_leash`、`rendertype_lightning`、`rendertype_lines`、`rendertype_text`、`rendertype_text_background`、`rendertype_text_intensity`（13 个）；
`.fsh`：上述 13 个 + `rendertype_beacon_beam`（14 个）。

**逐文件 `difflib` 核对：27 个文件里没有任何一处非 `#moj_import` 的差异**（脚本判定 `nonimport = 0`）。改动形态统一为 `-#moj_import <fog.glsl>` / `+#moj_import <minecraft:fog.glsl>`（部分 `.vsh` 同时含 `light.glsl`）。

### 4.3 被删（27 个 stem / 54 个文件）

`rendertype_{solid,cutout,cutout_mipped,translucent,tripwire}`（→ terrain）、`rendertype_{armor_cutout_no_cull,breeze_wind,energy_swirl,entity_cutout,entity_cutout_no_cull,entity_cutout_no_cull_z_offset,entity_no_outline,entity_smooth_cutout,entity_solid,entity_translucent,entity_translucent_emissive,eyes}`（→ entity）、`rendertype_{glint,entity_glint,glint_translucent,armor_entity_glint}`（→ glint）、`rendertype_{gui,gui_overlay,gui_text_highlight,gui_ghost_recipe_overlay}`（→ gui），共 25 个；再加 `rendertype_entity_glint_direct`、`rendertype_entity_translucent_cull` 两个**连 `.json` 一起删**的 stem（无后继）。

### 4.4 新增（4 个 stem / 8 个文件）

`shaders/core/{entity,glint,gui,terrain}.{vsh,fsh}`。**原版新增内容，按红线 12 不补齐**：旧包不可能有这 8 个文件，项目不创建它们，也不为它们合成 GLSL；作者的 `core/*.json` 只需被改指到这几个共享程序并由 `mergeDefines` 补 `defines`（§8 的 ②）。

## 5. 旧 `shaders/program/*.json` → 新 `shaders/post/*.json`（9 条）

| 文件 | 旧 `vertex` / `fragment` | 新 `vertex` / `fragment` | 消失字段 | `uniforms` 差异 | `samplers` |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `bits.json` | `sobel` / `bits` | `minecraft:post/sobel` / `minecraft:post/bits` | `blend` + `attributes` | 相同 | 相同 |
| `blit.json` | `blit` / `blit` | `minecraft:post/blit` / `minecraft:post/blit` | `blend` + `attributes` | 相同 | 相同 |
| `box_blur.json` | `blur` / `box_blur` | `minecraft:post/blur` / `minecraft:post/box_blur` | `blend` + `attributes` | 相同 | 相同 |
| `color_convolve.json` | `sobel` / `color_convolve` | `minecraft:post/sobel` / `minecraft:post/color_convolve` | `blend` + `attributes` | 相同 | 相同 |
| `entity_outline.json` | `sobel` / `entity_sobel` | `minecraft:post/sobel` / `minecraft:post/entity_sobel` | `blend` + `attributes` | 相同 | 相同 |
| `entity_outline_box_blur.json` | `blur` / `entity_outline_box_blur` | `minecraft:post/blur` / `minecraft:post/entity_outline_box_blur` | `attributes`（`blend` 保留） | 相同 | 相同 |
| `invert.json` | `blit` / `invert` | `minecraft:post/blit` / `minecraft:post/invert` | `blend` + `attributes` | 相同 | 相同 |
| `spider.json` | `rotscale` / `spiderclip` | `minecraft:post/rotscale` / `minecraft:post/spiderclip` | `blend` + `attributes` | **去掉 `Time`** | 相同 |
| `transparency.json` | `screenquad` / `transparency` | `minecraft:post/screenquad` / `minecraft:post/transparency` | `blend` + `attributes` | 相同 | 相同（12 个） |

两个必须记住的细节：

- `attributes` 恒为 `["Position"]`，与新版 `PostChain.createPass` 用的 `DefaultVertexFormat.POSITION` 等价，所以删掉不丢信息；`blend` 在 36 无对应字段，是**被忽略**而非被翻译。
- `Time` 只出现在 `spider.json`，且 `rotscale.vsh` 里的 `uniform float Time;` 同步删除（`difflib` 只有这一行差异，其余 15 个阶段文件与旧版**逐字节相同**）。36 的 `PostPass.addToFrame` 不再向 uniform 注入 `Time`（[补丁 :4136](../../../refer/diff/35-36.patch#L4136) 只设 `OutSize` 与链级 uniform），`OrderedRender` 侧也无 `Time` 来源 —— 34a 全部 shader 资源里 `"Time"` 字符串 **0 命中**。

## 6. 六条链的逐 pass 结构（`post_effect/*.json`）

| 链 | targets | pass 数 | pass 的 `program` 序列 | 关键 uniform |
| :--- | :--- | :--- | :--- | :--- |
| `blur` | `swap` | 6 | `box_blur` ×6 | `BlurDir` 交替 `[1,0]` / `[0,1]`，`bilinear:true` |
| `creeper` | `swap` | 2 | `color_convolve`、`bits` | `RedMatrix`/`GreenMatrix`/`BlueMatrix`；`Resolution`/`MosaicSize` |
| `entity_outline` | `swap` | 4 | `entity_outline`、`entity_outline_box_blur` ×2、`blit` | `BlurDir` `[1,0]`/`[0,1]` |
| `invert` | `swap` | 2 | `invert`、`blit` | `InverseAmount` `[0.8]` |
| `spider` | `large_blur`/`small_blur`/`temp`/`swap` | 10 | `box_blur` ×4、`spider` ×5、`blit` | `Radius` 15/7；`InScale`/`InOffset`/`InRotation`/`Scissor`/`Vignette`；`ColorModulate` `[1,0.8,0.8,1]` |
| `transparency` | `final` | 2 | `transparency`、`blit` | 12 个 sampler（6 组 color/depth，Depth 组 `use_depth_buffer:true`） |

**逐 pass 逐字段比对结论**（`inputs` / `output` / `uniforms` 三个字段）：六条链全部 `True`，即「只有 `name` → `program` 一处变化」。唯一的结构差异是 `entity_outline`、`invert`、`transparency` 三条链里有几个 pass **本来就没有 `uniforms` 键**，新文件同样没有 —— 不是被删掉。

## 7. 同名路径冲突矩阵（`shaders/post/<stem>.json`）

| stem | 35 里是什么 | 36 里同名路径是什么 | 36 的链在哪 | 旧包覆写的后果 |
| :--- | :--- | :--- | :--- | :--- |
| `blur` | 链（6 pass） | **不存在**（已删） | `post_effect/blur.json` | 留下一份解析失败的 stage 配置，只打一条 error，**无害** |
| `creeper` | 链（2 pass） | **不存在**（已删） | `post_effect/creeper.json` | 同上，**无害** |
| `entity_outline` | 链（4 pass） | stage 配置（`sobel` + `entity_sobel`） | `post_effect/entity_outline.json` | 顶掉原版 stage 配置 ⇒ `post/entity_outline` 程序缺失 ⇒ 轮廓链加载失败（`entity_outline` 效果静默失效） |
| `invert` | 链（2 pass） | stage 配置（`blit` + `invert`） | `post_effect/invert.json` | 同上；项目已用 `migratePostChains` 把它搬走 |
| `spider` | 链（10 pass） | stage 配置（`rotscale` + `spiderclip`） | `post_effect/spider.json` | 同上 ⇒ 蜘蛛视角效果失效 |
| `transparency` | 链（2 pass） | stage 配置（`screenquad` + `transparency`） | `post_effect/transparency.json` | 同上；单包 + Fabulous 时走 `emergencySaveAndCrash` |

> 机制说明：`ShaderManager.prepare` 用 `resourceManager.listResources("shaders", isProgram || isShader)` 收文件（[补丁 :5661-5676](../../../refer/diff/35-36.patch#L5661-L5676)），`isProgram` 只判 `.json` 后缀（[补丁 :5838](../../../refer/diff/35-36.patch#L5838)），所以 `shaders/post/<stem>.json` 一律被当 program 解析。作者的旧链文件缺必填 `vertex`/`fragment`，在 `ShaderProgramConfig.CODEC` 上抛 `JsonParseException`，被 [补丁 :5805](../../../refer/diff/35-36.patch#L5805) 的 `catch` 吞成一条 error 日志，该 id 不写入 `programs` map —— 而 `ResourceManager` 已按包优先级合并，原版同名文件不会被列为第二候选。

## 8. 迁移判定与代码落点

| # | 变更 | 判定 | 项目实现 | 落点 |
| :--- | :--- | :--- | :--- | :--- |
| ① | `core/*.json` 的 `vertex`/`fragment` 加命名空间 | **已实现（会崩重载）** | 裸名 ⇒ `minecraft:core/<stem>`；已是资源位置则保持 | [rewriteCoreProgramIds:84](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L84) |
| ② | 25 个 stem 合并进 4 个共享程序 + 14 个 JSON 的 `defines` | **已实现** | stem 命中合并表 ⇒ 重定向到 `minecraft:core/<family>` 并由 `mergeDefines` 补 `ALPHA_CUTOUT`/`flags`（作者已声明的不覆盖） | 同 ①，`mergeDefines` |
| ③ | 六条链 `shaders/post/*.json` → `post_effect/*.json` + `name`→`program` | **已实现** | 六条全覆盖；pass 的 `name` 原位换成 `program: "<ns>:post/<stem>"`，其余字段不动 | [migratePostChains:135](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L135) |
| ④ | `entity_outline`/`spider`/`transparency` 等同名冲突 | **已实现** | 目标空闲 ⇒ `moveFiles` 搬走；目标被占 ⇒ 删旧文件 + 具名告警点名被抢的 `minecraft:post/<stem>` | 同 ③ |
| ⑤ | `shaders/program/**` 失去消费者、路径被原版重新占用 | **已实现** | 整体搬到 `shaders/post/`（14 个字节相同），冲突则删 + 告警 | [moveProgramDirectory:184](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L184) |
| ⑥ | `shaders/post/*.json` 的 stage 配置换形态 | **已实现** | `vertex`/`fragment` 加 `minecraft:post/` 前缀、删 `attributes`、删 `blend`（`entity_outline_box_blur` 例外） | [rewriteStageProgramIds:221](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L221) |
| ⑦ | 两个 core 定义整体消失 | **已实现** | `rendertype_entity_glint_direct`、`rendertype_entity_translucent_cull` 的 `.json`/`.vsh`/`.fsh` 全删 + 告警 | [deleteRetiredCoreDefinitions:415](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L415) |
| ⑧ | 27 个 stem 的阶段文件被删 | **已实现** | 按引用闭包反推：全包 `shaders/**/*.json` 引用到的阶段文件才留，其余删；命中合并表的点名 `core/<family>` | [deleteDeadCoreStages:432](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L432) |
| ⑨ | `#moj_import` 加命名空间 | **pass-through 正确** | 不改（裸名等价），且不再为此发任何告警 | 不改 |

### 8.1 为什么「只补前缀」不够，必须重定向到共享程序

补前缀只对 §2.1 的「28 条同 stem」成立。对 25 条「→ 通用程序」，即使把作者的 `rendertype_cutout.json` 改成 `minecraft:core/rendertype_cutout`，`Type.idConverter().idToFile` 仍会去找 `shaders/core/rendertype_cutout.vsh` —— 而该文件在 34a 已删除，`preloadShader` 的 `getResourceOrThrow` 直接失败，`apply()` 汇总后 `throw new RuntimeException("Failed to load required shader programs: ...")`（[补丁 :5861](../../../refer/diff/35-36.patch#L5861)），**重载崩**。

必须把 JSON 重定向到共享程序并补 `defines`：

```json
{
  "vertex": "minecraft:core/terrain",
  "fragment": "minecraft:core/terrain",
  "samplers": [{"name": "Sampler0"}, {"name": "Sampler2"}],
  "uniforms": [ ... 原样 ... ],
  "defines": {"values": {"ALPHA_CUTOUT": "0.1"}}
}
```

这一步之所以能自动化，是因为 `defines` 的取值**由目标版本自己给出**：24w34a 的 55 个 core JSON 就是「共享程序 + 这组 defines」的写法，逐键复核 55/55 一致（`ALPHA_CUTOUT` 取原版阈值：`rendertype_cutout` 0.1、`rendertype_cutout_mipped` **0.5**；`flags` 取原版集合）。`mergeDefines` 只在作者未声明该键时补，作者自己写的一律保留。

至于作者的自定义 GLSL：**只覆写 `.json` 的情形**改完就能正确加载并生效（`.json` 里的 `samplers`/`uniforms` 原样保留，多余的 uniform 会被 `glGetUniformLocation` 返回 -1 静默跳过）；**同时覆写 `.vsh`/`.fsh` 的情形**，那些阶段文件在 36 没有任何程序会编译（共享程序只加载 `core/entity` 等自己那对），由 §8.3 的死文件分支删除并点名告知。两个分支都不产生「能加载、画面错」的中间态。

### 8.2 为什么 ③④ 必须「搬走」而不是「复制」

`migratePostChains` 用 `workspace.moveFiles(OLD → NEW)` 再写回（[Shader36Upgrades.java:135](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader36Upgrades.java#L135)）。若改成复制，旧路径仍在 ⇒ 按 §7 仍然遮蔽原版 stage 配置 ⇒ 等于没修。同理 `spider`/`transparency` 也必须搬或删，不能只写新文件。

这条口径取代了 34→35 遗留的 `OldPostEffectUpgrades`（219 行，只处理 `invert`，其余六条靠一条覆盖 `/shaders/` 的泛化告警）。旧实现有七个「宁可保留」的拒绝条件（`pack.mcmeta` 带 `filter`、目标被占、依赖被覆写、结构不等于原版……），任一命中就退化成「保留原文件 + warn」，而这七种情形里的每一种都必然导致遮蔽。**结构本就不需要校验**：六条链的 `targets`/`inputs`/`output`/`uniforms` 在 35 与 36 逐字段相等，唯一变化是 pass 的键名。

### 8.3 为什么死文件判据是「引用闭包」而不是「stem 名单」

34a 删了 27 个 stem 的阶段文件（25 个被合并 + 2 个整体退役），但**只加命名空间的 30 个 stem 里也有 3 个被删**：`lightmap.vsh`（它的 `lightmap.json` 把 vertex 指向 `blit_screen`）、`rendertype_end_gateway.vsh` / `.fsh`（它的 JSON 两字段都写着 `rendertype_end_portal`，35 里就是这个形态）。按「stem 是否在合并表」判死活会漏掉这 3 个 —— 它们会被判活并保留，而新程序根本不加载它们。

`deleteDeadCoreStages` 因此先扫**全包**（不只 `assets/minecraft/`，因为作者可以在自己的命名空间里定义 core 程序）所有 `shaders/**/*.json`，收集 `vertex`/`fragment`/`passes[].program` 引用到的阶段文件名，再把 `shaders/core/` 下没被任何引用命中的 `.vsh`/`.fsh` 删除。命中合并表时告警文案点名 `minecraft:core/<family>`（告诉作者「你的 cutout 片元现在归 terrain 管」），否则说明该程序已退役。

这个判据偏保守：作者若在 JSON 里引用了别的名字（`vertex: "minecraft:core/xxx"`），那个 `.vsh` 会被判活并保留 —— 保守方向安全（留着最多不生效，误删会让能用的覆写消失）。
