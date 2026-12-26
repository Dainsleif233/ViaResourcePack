# Format 24 → 25：核心着色器 ABI 与渲染矩阵管线重构

本文档详细记录 [`refer/diff/24-25.patch`](../../../refer/diff/24-25.patch) 中涉及核心着色器（Core Shaders）、光照与雾计算坐标系以及 `Matrix4fStack` / `PoseStack.Pose` 矩阵管线重构的 **27 个客户端类文件**（5 个着色器与管线核心类 + 22 个矩阵栈/顶点调用重构类），并结合本地 `1.20.3` 与 `1.20.5` JAR 中的 GLSL / JSON 源码对照剖析 [`IntermediatePackUpgrades`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L78-L82) 的 `case 25` 实现。

---

## 1. 着色器 ABI 与云渲染入口变更（5 个核心类）

### 1.1 补丁文件与源码变更

| 类与补丁位置 | 核心变化 |
| :--- | :--- |
| [`ShaderInstance.java`](../../../refer/diff/24-25.patch#L2671-L2793) | 1. 删除 `attributes` / `attributeNames` 字段及对 core shader JSON `"attributes"` 数组的解析循环；绑定顶点属性时直接遍历 `vertexFormat.getElementAttributeNames()`；<br>2. 删除 `public final Uniform INVERSE_VIEW_ROTATION_MATRIX` 与 `this.getUniform("IViewRotMat")` 查找。 |
| [`GameRenderer.java`](../../../refer/diff/24-25.patch#L1730-L1987) | 1. 删除核心着色器加载项 `position_tex_color_normal`（`getPositionTexColorNormalShader()`）与 `position_tex_lightmap_color`（`getPositionTexLightmapColorShader()`）；<br>2. 新增 `rendertype_clouds`（`getRendertypeCloudsShader()`，顶点格式 `DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL`）；<br>3. `renderLevel`（已去掉 `PoseStack` 参数）删除 `RenderSystem.setInverseViewRotationMatrix(matrix3f)`，直接构造摄像机旋转矩阵 `matrix4f2` 传给 `LevelRenderer`；`getProjectionMatrix` 改用纯 `Matrix4f`；`renderItemInHand` 移除 `ScreenEffectRenderer.renderScreenEffect` 之后多余的 `bobHurt`/`bobView` 调用。 |
| [`LevelRenderer.java`](../../../refer/diff/24-25.patch#L2030-L2576) | 1. `CLOUDS_LOCATION` 改为 `protected`；`renderClouds` 取消手写 `RenderSystem` 状态与 `getPositionTexColorNormalShader`，改用 `RenderType.cloudsDepthOnly()` 与 `RenderType.clouds()`（绑定 `rendertype_clouds`）；<br>2. `Lighting.setupLevel()` 与 `Lighting.setupNetherLevel()` 取消传入视图矩阵参数，不再预先将光照方向与视图矩阵相乘；<br>3. `renderLevel` 把 `matrix4f`（摄像机旋转）推入 `RenderSystem.getModelViewStack()`，世界几何渲染统一接收 `(matrix4f, matrix4f2)`；`SheetedDecalTextureGenerator` 与线框辅助方法改传 `Pose`；新增宝库/试炼刷怪笼 `levelEvent` 分支 `3015–3017`（见 [vault-components-and-engine.md](vault-components-and-engine.md)）。 |
| [`RenderStateShard.java`](../../../refer/diff/24-25.patch#L2577-L2624) | 新增 `RENDERTYPE_CLOUDS_SHADER`（指向 `GameRenderer::getRendertypeCloudsShader`）；`VIEW_OFFSET_Z_LAYERING` 改用 `Matrix4fStack` 推栈缩放。 |
| [`RenderType.java`](../../../refer/diff/24-25.patch#L2625-L2670) | 新增 `CLOUDS` 与 `CLOUDS_DEPTH_ONLY` 静态字段及 `clouds()` / `cloudsDepthOnly()`（内部 `createClouds(boolean)` 绑定 `RENDERTYPE_CLOUDS_SHADER` 与 `LevelRenderer.CLOUDS_LOCATION`）。 |

### 1.2 `1.20.3` vs `1.20.5` JAR 着色器资产实证

对比 `1.20.3` 与 `1.20.5` 客户端 JAR 中的 `assets/minecraft/shaders/`，与本组代码修改直接对应的内置资产变化如下：

1. **核心着色器增删**：
   - **删除（3 套）**：`shaders/core/position_color_normal.{json,vsh,fsh}`、`shaders/core/position_tex_color_normal.{json,vsh,fsh}`、`shaders/core/position_tex_lightmap_color.{json,vsh,fsh}`；
   - **新增（1 套）**：`shaders/core/rendertype_clouds.{json,vsh,fsh}`（原云渲染由 `position_tex_color_normal` 承担；新版 JSON 已不再写 `"attributes"` 字段）。
2. **`include/fog.glsl` 函数签名破坏性变更**：
   - `1.20.3`：`float fog_distance(mat4 modelViewMat, vec3 pos, int shape)`（在着色器内用 `modelViewMat * vec4(pos, 1.0)` 计算）；
   - `1.20.5`：**`float fog_distance(vec3 pos, int shape)`**（去掉 `mat4 modelViewMat`，直接取 `length(pos)` / `max(length(pos.xz), abs(pos.y))`）。
3. **`include/light.glsl` 轻微精简**：
   - `minecraft_mix_light(vec3 lightDir0, vec3 lightDir1, vec3 normal, vec4 color)` 移除了函数体前两行 `lightDir0 = normalize(lightDir0); lightDir1 = normalize(lightDir1);`。
4. **核心顶点与片元着色器同步调整**：
   - 原版引用 `IViewRotMat` 的核心着色器（`rendertype_entity_*` 系列、`rendertype_eyes`、`rendertype_glint*` 系列、`rendertype_item_entity_translucent_cull`、`rendertype_leash`、`rendertype_lightning`、`rendertype_text*` 系列等）全部删去 `uniform mat3 IViewRotMat;`，并将 `fog_distance(ModelViewMat, IViewRotMat * Position, FogShape)` 改为 `fog_distance(Position, FogShape)`；
   - 区块与其余核心 `.vsh`（如 `particle`、`position`、`rendertype_solid`、`rendertype_cutout*`、`rendertype_translucent*`、`rendertype_tripwire`、`rendertype_breeze_wind`、`rendertype_lines` 等，共计 39 组 `.vsh` 有格式 25 变动）同步调整 `fog_distance(pos, FogShape)` / 世界空间输入；其中 20 套实体、方块几何等原版 `.vsh` 同步移除不再输出的 `out vec4 normal;`，对应 `.fsh` 同步移除未使用的 `in vec4 normal;`。

---

## 2. 渲染矩阵栈与顶点提交 `PoseStack.Pose` 重构（22 个文件）

除上述 5 个管线核心类外，补丁还把 `RenderSystem.getModelViewStack()` 的类型由 `PoseStack` 迁为 JOML `Matrix4fStack`，并在 `VertexConsumer` 与渲染器辅助方法间直接传递 `PoseStack.Pose`（替代拆出 `Matrix4f` + `Matrix3f`）：

| 类别 | 补丁文件与位置 | 核心变化 |
| :--- | :--- | :--- |
| **全局模型视图栈 `Matrix4fStack`** | [`Minecraft.java`](../../../refer/diff/24-25.patch#L75-L153)、[`Gui.java`](../../../refer/diff/24-25.patch#L166-L210)、[`CubeMap.java`](../../../refer/diff/24-25.patch#L1658-L1729) | `RenderSystem.getModelViewStack()` 改调 `pushMatrix()` / `popMatrix()` / `translation()` / `rotateX()` / `rotateY()`；`Minecraft.java` 同步传 `this.level.registryAccess()` 给 `addCustomNbtData` 并改调 `gameRenderer.renderLevel(1.0F, 0L)` |
| **GUI 缩放与皮肤控件光照** | [`GuiGraphics.java`](../../../refer/diff/24-25.patch#L211-L223)、[`InventoryScreen.java`](../../../refer/diff/24-25.patch#L721-L740)、[`PlayerSkinWidget.java`](../../../refer/diff/24-25.patch#L348-L395) | 省去 `new Matrix4f().scaling(...)` 临时矩阵改为直接 `pose().scale(...)`；`PlayerSkinWidget` 将 `flush()` 与 `Lighting.setupForEntityInInventory(Axis.XP.rotationDegrees(this.rotationX))` 移至外层 `renderWidget` 围绕 `this.model.render(...)` 调用 |
| **模型与方块实体 `Pose` 简化** | [`ModelPart.java`](../../../refer/diff/24-25.patch#L805-L847)、[`BeaconRenderer.java`](../../../refer/diff/24-25.patch#L2794-L2857)、[`DisplayRenderer.java`](../../../refer/diff/24-25.patch#L3050-L3062) | `ModelPart.Cube.compile` 复用单个 `Vector3f` 并调 `pose.transformNormal` / `matrix4f.transformPosition`；`BeaconRenderer` 改传 `Pose`；`DisplayRenderer` 直接 `poseStack.mulPose(transformation.getMatrix())` |
| **实体、物块物品、附着层与调试渲染器 `Pose` 简化** | [`ArrowRenderer.java`](../../../refer/diff/24-25.patch#L2987-L3049)、[`DragonFireballRenderer.java`](../../../refer/diff/24-25.patch#L3063-L3106)、[`EnderDragonRenderer.java`](../../../refer/diff/24-25.patch#L3107-L3166)、[`EntityRenderDispatcher.java`](../../../refer/diff/24-25.patch#L3167-L3214)、[`ExperienceOrbRenderer.java`](../../../refer/diff/24-25.patch#L3215-L3259)、[`FishingHookRenderer.java`](../../../refer/diff/24-25.patch#L3260-L3315)、[`GuardianRenderer.java`](../../../refer/diff/24-25.patch#L3316-L3381)、[`ItemRenderer.java`](../../../refer/diff/24-25.patch#L3596-L3635)、[`PaintingRenderer.java`](../../../refer/diff/24-25.patch#L3636-L3726)、[`BeeStingerLayer.java`](../../../refer/diff/24-25.patch#L3727-L3768)、[`BreezeDebugRenderer.java`](../../../refer/diff/24-25.patch#L2941-L2954)、[`DebugRenderer.java`](../../../refer/diff/24-25.patch#L2955-L2974)、[`PathfindingRenderer.java`](../../../refer/diff/24-25.patch#L2975-L2986) | 全部删除临时 `Matrix4f`/`Matrix3f` 拆包，直接调用 `vertexConsumer.vertex(pose, ...)` 与 `.normal(pose, ...)`（`ItemRenderer` 用 `poseStack.last().copy()` 取代局部 `pushPose/popPose`）；不涉及任何贴图、模型 UV 或资产路径改动 |

---

## 3. `ViaResourcePack` 格式 25 的迁移边界

[格式 25 分支](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/IntermediatePackUpgrades.java#L79-L82)只负责按格式 `24 → 25` 语义调用 [`Shader25Upgrades.apply(workspace)`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L127-L154)（不检查或越权代管后续版本）：

1. **自动迁移与安全清理**：
   - **独立旧云 `.fsh`**：[`handleCloudFragment`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L412-L461) 验证 `position_tex_color_normal.fsh` 的指令与接口并确认 `normal` 未被实际读取、无配套文件/过滤器/引用冲突后，移除未使用的 `in vec4 normal;`，不覆盖写入 `rendertype_clouds.fsh`，同时保留旧文件与作者主体代码。
   - **20 套活跃核心 `.fsh`**：[`handleActiveCoreFragments`](../../../core/src/main/java/top/syshub/viarp/convert/intermediate/Shader25Upgrades.java#L306-L363) 针对新版顶点着色器删去 `out vec4 normal;` 的 `FSH_DROP_NORMAL_STEMS`，在无 `filter`、无同包配对自定义 `.vsh`、无自定义/覆写 include、无宏且仅存在孤立 `in vec4 normal;` 声明时，精确移除该声明，使仅调整色彩/贴图逻辑的片元继续在格式 `25` 上干净编译链接。
2. **删除（并告警）会导致格式 25 资源包加载失败的阻断文件**：
   - 删除缺少 2 参数 `fog_distance(vec3, int)` 签名的 `include/fog.glsl`；
   - 删除引用已退场无源码阶段（`position_color_normal` / `position_tex_color_normal` / `position_tex_lightmap_color`）的活跃核心 `.json`；
   - 删除自身或本地 `#moj_import` 调用 3 参数 `fog_distance`（且无本地/导入 3 参数定义）或编码语法损坏的活跃核心 `.vsh`/`.fsh`，并级联删除指向被删自定义阶段的活跃核心 `.json`。
3. **放弃自动改写并保留（附警告）**：
   - 保留 `include/light.glsl`、已退场原版程序、其余无法机械转换坐标/光照矩阵的 `.vsh`，以及实际读取 `normal`、含宏、受 `filter` 阻断或声明非原版输入的片元并输出详细原因警告（格式 `25` 中 `ProgramManager.linkShader` 只输出日志，不会阻止资源包加载）。
   - 非 `minecraft` 命名空间及 `shaders/program/` 后处理着色器不做改动，也不为无关自定义命名空间发格式 25 的泛化警告。详见[适用范围和验证证据](../../research/format-25-shader-automation.md)。
