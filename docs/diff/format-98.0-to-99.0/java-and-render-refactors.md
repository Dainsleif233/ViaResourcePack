# Java 与渲染重构：98.0 → 99.0

`refer/diff/98.0-99.0.patch` 共 130 个文件，全部位于 `net/minecraft/client/`，其中 121 个修改、9 个新增、0 个删除。本节点没有任何资源包 JSON schema 的字段增删：全补丁 0 处 `fieldOf(` 或 `Codec<` 命中（`ConfigCodec` 也一样）。

## 1. 文件分组

| 目录 | 文件数 | 主要内容 |
|------|-------:|----------|
| `gui/` | 79 | 调试界面重构（`DebugFact` 体系）、选项卡、各设置/多人游戏界面 |
| `renderer/` | 24 | `RenderPipelines`、`ShaderManager`、`PostPass`、`OitRenderPassProvider`、`LevelTargetBundle`、`BindGroupLayouts`、纹理上传 |
| `model/` | 13 | `LayerDefinitions`、`MeshTransformer`、新增 `ArmorStandModelTransformer`、`BabyModelTransform` |
| `multiplayer/` | 3 | 多人游戏界面与 P2P 相关代码 |
| `sounds/` | 2 | `SoundEngine`、`SoundManager` 的调试信息改为填 `DebugFact` |
| `resources/` | 1 | `PalettedTextureManager` 上传路径 |
| `player/` | 1 | 玩家皮肤/渲染相关 |
| `input/` | 1 | `KeyboardHandler` |
| 根目录 | 6 | `Camera`、`KeyMapping`、`Minecraft`、`MouseHandler`、`Options`、`Screenshot` |

新增 9 个文件：

- `gui/components/debug/DebugColumn.java`、`DebugCustomRenderer.java`、`DebugFact.java`、`DebugFacts.java`、`DebugGroup.java`、`DebugGroupContents.java`、`DebugGroups.java`
- `model/ArmorStandModelTransformer.java`、`model/BabyModelTransform.java`

## 2. 与资源包相关的部分

### 2.1 `ShaderManager` 的着色器类型判定

```diff
+private static final ShaderType[] SHADER_TYPES = ShaderType.values();
 ...
-ShaderType type = ShaderType.byLocation(location);
+ShaderType type = shaderTypeByLocation(location);
 ...
-ResourceLocation id = location.withPath(p -> p.substring("shaders/".length(), p.length() - type.getExtension().length()));
+ResourceLocation id = new FileToIdConverter("shaders", type.getExtension()).fileToId(location);
 ...
+private static ShaderType shaderTypeByLocation(ResourceLocation location) {
+    for (ShaderType type : SHADER_TYPES) {
+        if (location.getPath().endsWith(type.getExtension())) {
+            return type;
+        }
+    }
+    return null;
+}
```

判定从「按目录前缀」变成「按扩展名后缀」（`.vsh` / `.fsh` / `.glsl`）。对资源包的影响：包内任何以 `.vsh` 结尾的文件都会按顶点着色器加载，id 由相对路径推导；同名 id 的原版文件被包内文件覆盖。`SHADER_INCLUDE_PATH` 改为 `public`，供 include 解析使用。

### 2.2 `PostPass` 不再申请深度附件

```diff
-import java.util.OptionalDouble;
 ...
-renderPass = RenderPass.createRenderPass(label, outputTarget.getColorTextureView(), Optional.of(depthTextureView));
+renderPass = RenderPass.createRenderPass(label, outputTarget.getColorTextureView(), Optional.empty());
```

后处理 pass 只有颜色附件；依赖 `gl_FragDepth` 的后处理需要自己写深度（`blit_clouds` 就是显式 `gl_FragDepth = cloudDepth`）。

### 2.3 `LevelTargetBundle` 增加天空与云目标

```diff
+public ResourceHandle<RenderTarget> sky;
+public ResourceHandle<RenderTarget> clouds;
-public ResourceHandle<RenderTarget> oitCloudDepth;
 ...
 public void clear() {
+    this.sky = null;
+    this.clouds = null;
-    this.oitCloudDepth = null;
 }
```

云的 OIT 从 `clouds.fsh` 的内部实现变成 `blit_clouds` pass 读取的两个离屏目标（颜色 + 深度）。

### 2.4 `BindGroupLayouts`

新增：

- `SKY_SAMPLER`：`SkySampler`
- `SKY_CLOUDS_SAMPLER`：`SkySampler`、`CloudsSampler`、`CloudsDepthSampler`
- `IN_SAMPLER_IN_DEPTH_SAMPLER`：`InSampler`、`InDepthSampler`
- `SKY_OCCLUDER_INFO`：`SkyOccluderInfo`（`UNIFORM_BUFFER`）

删除 `CLOUD_INFO_OIT_COEFFS_DEPTH_BOUNDS_SAMPLER`。

### 2.5 `OitRenderPassProvider`

`createRenderPass(stage, label, params, boolean shouldClearTargets)`：深度附件从 `OptionalDouble` 改为直接传 `params.depthTextureView`；清除色分别为 `LevelRenderer.DEPTH_BOUNDS_CLEAR_COLOR`（深度边界）与 `ZERO_CLEAR_COLOR`（透射率）。

### 2.6 纹理上传 API

`DynamicTexture`、`MipmappedTexture`、`ReloadableTexture`、`SpriteContents`、`PalettedTextureManager` 的 `createCommandEncoder().writeToTexture(...)` 统一改为 `NativeImage.writeToGpuTexture(encoder, texture, ...)`。对资源包无格式影响，只影响图集上传路径。

### 2.7 `RenderPipelines`

- 所有使用 `core/screenquad` 顶点着色器的管线改为 `core/screentriangle`。
- 新增 `OIT_BLIT_CLOUDS`（`core/screentriangle` + `core/blit_clouds`）与 `SKY_OCCLUDER`（`core/sky_occluder` 顶点 + 片元）。
- 新增 `IMPROVED_FOG_SNIPPET = RenderPipeline.builder().withShaderDefine("IMPROVED_FOG")`，并派生 `SOLID_TERRAIN_IMPROVED_FOG`、`CUTOUT_TERRAIN_IMPROVED_FOG`、`SOLID_TERRAIN_IMPROVED_FOG_MULTIDRAW`、`CUTOUT_TERRAIN_IMPROVED_FOG_MULTIDRAW`；accumulate 管线绑定 `SAMPLER2` 并带上该 snippet。

## 3. 其他重构（与资源包无关）

- **调试界面**：`DebugScreenOverlay` 与 `gui/components/tabs` 改用 `DebugFact` / `DebugGroup` / `DebugGroups` / `DebugColumn` / `DebugGroupContents` / `DebugCustomRenderer`；`SoundEngine.getChannelDebugString(DebugFact)`、`SoundManager.fillChannelDebug(DebugFact)` 改为填字段而不是返回字符串。
- **模型变换**：`MeshTransformer` 新增 `static scaled(float)` 与 `translating(float, float, float)`；`LayerDefinitions` 的 `ARMOR_STAND_SMALL` 改用 `ArmorStandModelTransformer.ARMOR_STAND_SMALL`、`ARMOR_STAND_SMALL_ARMOR` 改用 `ARMOR_STAND_SMALL_ARMOR`；新增 `BabyModelTransform`。
- **渲染类型**：`PreparedRenderType` record 去掉 `ScissorState` 字段与 `enableScissor` 调用，`RenderType.prepare` 不再构造 `ScissorState`。
- **其余**：`Camera`、`KeyMapping`、`Minecraft`、`MouseHandler`、`Options`、`Screenshot` 的常规调整；`KeyboardHandler` 输入处理。

## 4. 与 `docs/research/migration-gaps.md` 的对照

台账第 164 行把 99.0 记为「`screenquad` 是纯改名，但依赖的顶点格式已变，不宜机械改名」。本次取证的文件内容与 `RenderPipelines` 源码显示：两者都只使用 `gl_VertexIndex`，后处理 pass 的顶点格式仍是空格式，差异只有深度取值。因此改名本身是等价的；不迁移的唯一理由是「包内自带 `screenquad.vsh` 时它仍可被引用」。可按 [README.md](README.md) §4 的规则处理。
