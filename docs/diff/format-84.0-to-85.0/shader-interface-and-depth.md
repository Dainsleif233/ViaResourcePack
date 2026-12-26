# 着色器接口拆分与反向深度（85.0）

## 1. core/item.vsh 与 item.fsh 的跨阶段接口

84.0（26.1-pre-1）：

- item.vsh 声明 in Position / Color / UV0 / UV1 / UV2 / Normal 与 uniform Sampler2，输出 sphericalVertexDistance、cylindricalVertexDistance、vertexColor、texCoord0；关键是 `vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color) * sample_lightmap(Sampler2, UV2);`，光照贴图被折进 vertexColor。UV1 已声明但未使用。
- item.fsh 只有 in vertexColor、texCoord0，`color *= vertexColor * ColorModulator;`。

85.0（26.2-snapshot-1）：

- item.vsh 新增 `uniform sampler2D Sampler1;` 与 `out vec4 lightMapColor; out vec4 overlayColor;`，并把那行拆成：
  - `vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);`
  - `lightMapColor = sample_lightmap(Sampler2, UV2);`
  - `overlayColor = texelFetch(Sampler1, UV1, 0);`
- item.fsh 新增 in lightMapColor、in overlayColor，并在 `color *= vertexColor * ColorModulator;` 之后补 `color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a); color *= lightMapColor;`。

### 1.1 失败矩阵

着色器按程序成对链接（同一个 id 的 .vsh + .fsh），包只替换其中一侧时另一侧仍是原版文件：

| 包内 item.vsh | 包内 item.fsh | 结果 |
| --- | --- | --- |
| 旧接口 | 无（原版新版） | **链接失败**：片元读 lightMapColor / overlayColor，顶点不写。item 管线是 required pipeline，整次重载失败 |
| 无（原版新版） | 旧接口 | 链接成功（多余顶点输出无副作用），但 vertexColor 不再含光照贴图、也没有 overlay，物品不受光照、缺少 overlay 层 |
| 旧接口 | 旧接口 | 自洽，链接成功，保持旧观感（光照贴图折进 vertexColor、无 overlay） |
| 新接口 | 新接口或无 | 正常 |

### 1.2 required pipeline 的证据（26.2-snapshot-1 JAR）

- RenderPipelines.getStaticPipelines() 的实现是 PIPELINES_BY_LOCATION.values()（javap），即所有 register() 过的静态管线；ITEM_CUTOUT 与 ITEM_TRANSLUCENT 都是 public static final。
- ShaderManager 的常量池含字符串 `Failed to load required shader programs:\n - ` 与内部类 ShaderManager$CompilationException；ShaderManager.reload 只把 getStaticPipelines() 作为 required 集合。
- 因此链接失败不是 warn 后继续，而是重载抛 CompilationException。

## 2. entity.vsh

- 84：无条件 `#moj_import <minecraft:light.glsl>`。
- 85：改为 `#if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)` 包住。
- 旧包覆盖（无条件 import）仍然编译：light.glsl 在 85 仍存在。无需迁移。

## 3. rendertype_crumbling.vsh

- 85 删除 `in vec3 Normal;`。
- BLOCK 顶点格式仍提供 Normal；旧覆盖多声明一个未使用属性无害。无需迁移。

## 4. shaders/post/transparency.fsh

- 85 只改一行：`while (jj > 0 && depth_layers[jj] > depth_layers[ii])` → `<`。
- 原因见第 5 节：深度缓冲改为反向 Z 后，「更远」的深度值更小，升序排列必须翻转。
- 旧包覆盖会编译成功但图层排序颠倒（improved transparency 的合成顺序错误），属于 B 类可机械修复项：包内该文件含旧比较时改成新比较。

## 5. 反向深度（引擎层）

- Projection.java：`float near = this.zFar; float far = this.zNear;` 后再传给 setPerspective / setOrtho。
- RenderPipelines：几乎每条管线的 DepthStencilState 从 LESS_THAN_OR_EQUAL 改为 GREATER_THAN_OR_EQUAL，深度范围参数同时取反（-1/-10 → 1/10）。
- 对资源包：深度状态属于代码而不是数据，包无法改它；只有直接采样深度纹理（如 transparency）或写 gl_FragDepth 的自定义着色器会受影响。前者可修复，后者无法可靠检测，只记录、不迁移。

## 6. 迁移方案（已实现）

实现位于 core/src/main/java/top/syshub/viarp/convert/modern/Shader85Upgrades.java（由 ModernPackUpgrades 的 85 分支调用）。

1. **item 对（A）**：migrateItemPair 读取包内实际生效的一对（作者文件或原版）。
   - 两侧同类（都旧或都新）：不动。
   - 一侧旧一侧新：旧 .vsh 含原版表达式时按 85 形式改写并补 out 声明与 Sampler1（未声明 UV1 时 overlayColor 写 vec4(1.0)）；旧 .fsh 含 `color *= vertexColor * ColorModulator;` 时在其后插入 overlay mix 与 lightMapColor 乘法。
   - 顶点侧模式不匹配：删除旧 .vsh 并告警（否则链接失败会中止重载）。片元侧模式不匹配：保留 .fsh 并告警（不会链接失败，只是缺光照，删除会连带丢掉作者的自定义效果）。
2. **transparency（B）**：flipTransparencySort 把旧比较翻转为 `<`。
3. **entity.vsh / rendertype_crumbling.vsh**：无动作（有证据的排除）。
4. **反向 Z**：无动作，记录为观察项。

## 7. 测试（已实现）

core/src/test/java/top/syshub/viarp/convert/ModernFormat85UpgradeTest.java：

- migratesItemVertexStageWhenFragmentIsNew：旧 item.vsh + 无 item.fsh → vsh 被迁移为 85 接口并补 Sampler1 与两个 out。
- keepsConsistentOldItemPair：旧 item.vsh + 旧 item.fsh → 两文件都不动、无告警。
- migratesItemFragmentStageWhenVertexIsNew：旧 item.fsh 单独存在 → 补 in 声明、overlay mix 与 lightMapColor 乘法。
- deletesItemVertexStageWhenLightingCannotBeSplit：顶点算式无法拆分 → 删除并告警。
- flipsTransparencyDepthSort：旧比较 → 翻转。
- keepsCustomNamespaceTextStages：自定义命名空间文本阶段不动。
- deletesLegacyTextVariantsInVanillaNamespace：六个文本变体的 .vsh/.fsh 全部删除并告警。
- leavesPackWithoutShaderOverridesQuiet：无覆写 → 无 85 告警。
